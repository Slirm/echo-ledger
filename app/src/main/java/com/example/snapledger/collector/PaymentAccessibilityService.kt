package com.example.snapledger.collector

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.util.LruCache
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.BillType
import com.example.snapledger.domain.BillPipeline
import com.example.snapledger.domain.ForegroundEnrichResult
import com.example.snapledger.domain.LiveScreenBillParser
import com.example.snapledger.domain.LocalOcrEngine
import com.example.snapledger.domain.LocalRegexParser
import com.example.snapledger.notification.BillFloatingBanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs
import kotlin.math.min

class PaymentAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var banner: BillFloatingBanner? = null
    private var inspectJob: Job? = null
    private var liveOcrJob: Job? = null
    private var screenshotCaptureJob: Job? = null

    private data class CachedForegroundEnrichment(
        val pkg: String,
        val amountCent: Long,
        val type: BillType,
        val bill: Bill,
        val cachedAtMs: Long
    )

    private val notificationEnrichMutex = Mutex()

    @Volatile
    private var notificationEnrichInFlight: Boolean = false

    @Volatile
    private var recentForegroundEnrichment: CachedForegroundEnrichment? = null

    @Volatile
    private var paymentArmedUntilMs: Long = 0L

    @Volatile
    private var remittanceTransferArmedUntilMs: Long = 0L

    @Volatile
    private var lastAutoScreenshotAtMs: Long = 0L

    @Volatile
    private var lastInstantScreenshotAtMs: Long = 0L

    @Volatile
    private var screenshotOverlayLatched: Boolean = false

    @Volatile
    private var lastForegroundAppPkg: String = ""

    @Volatile
    private var lastWindowClass: String = ""

    @Volatile
    private var lastInspectFinishedAtMs: Long = 0L

    @Volatile
    private var rescanRequested: Boolean = false

    @Volatile
    private var pendingRescanPkg: String = ""

    @Volatile
    private var activeCapturedLiveSig: String? = null

    private val recentCapturedSignatures = LruCache<String, Long>(48)

    override fun onServiceConnected() {
        super.onServiceConnected()
        banner = BillFloatingBanner(this)
        activeInstance = this
        KeepAliveService.ensureRunning(this)
        appendDiagLog("服务已连接，仅在微信/支付宝/云闪付付款完成时自动记账")
    }

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        KeepAliveService.ensureRunning(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onInterrupt() {
        // Required override; no continuous feedback loop to interrupt
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        banner?.dismissImmediate()
        if (activeInstance === this) activeInstance = null
        appendDiagLog("无障碍服务已解绑")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        banner?.dismissImmediate()
        if (activeInstance === this) activeInstance = null
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return

        if (ev.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            if (!SnapLedgerApp.settings.current().enableScreenshotMonitor) return
            val hasOverlay = hasVisibleScreenshotOverlayWindow()
            if (hasOverlay && !screenshotOverlayLatched) {
                screenshotOverlayLatched = true
                triggerInstantScreenshotCapture(
                    reason = "windows",
                    triggerAtMs = System.currentTimeMillis(),
                    allowOcrTakeScreenshot = true
                )
            } else if (!hasOverlay && screenshotOverlayLatched) {
                screenshotOverlayLatched = false
            }
            return
        }

        val eventPkg = ev.packageName?.toString().orEmpty()
        val isWindowSwitch = ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isWindowSwitch && ev.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            return
        }

        val cls = ev.className?.toString().orEmpty()
        if (eventPkg != packageName && isScreenshotOverlayWindow(eventPkg, cls)) {
            if (SnapLedgerApp.settings.current().enableScreenshotMonitor &&
                (isWindowSwitch || !screenshotOverlayLatched)
            ) {
                screenshotOverlayLatched = true
                triggerInstantScreenshotCapture(
                    reason = "overlay",
                    triggerAtMs = System.currentTimeMillis(),
                    allowOcrTakeScreenshot = true
                )
            }
            return
        }

        if (eventPkg.isNotBlank() && !isSystemOverlayPackage(eventPkg)) {
            lastForegroundAppPkg = eventPkg
            if (screenshotOverlayLatched && System.currentTimeMillis() - lastInstantScreenshotAtMs >= 800L) {
                screenshotOverlayLatched = false
            }
        }
        if (eventPkg == packageName) return

        if (isWindowSwitch && !isSystemOverlayPackage(eventPkg)) {
            if (cls.isNotBlank() &&
                !cls.startsWith("android.widget.") &&
                !cls.startsWith("android.view.") &&
                !cls.startsWith("android.app.Dialog") &&
                !cls.startsWith("androidx.")
            ) {
                lastWindowClass = cls
            }
        }

        val resolvedPkg = if (isMonitoredPackage(eventPkg)) {
            eventPkg
        } else {
            runCatching { rootInActiveWindow?.packageName?.toString().orEmpty() }
                .getOrDefault("")
                .takeIf { isMonitoredPackage(it) }
                ?: return
        }

        val now = System.currentTimeMillis()
        if (isWindowSwitch) {
            rescanRequested = false
            pendingRescanPkg = resolvedPkg
            inspectJob?.cancel()
            inspectJob = serviceScope.launch {
                // Fast initial scan + staggered settle passes so async Alipay/WeChat
                // detail pages enrich within ~0.05s–0.85s without being starved by content events.
                delay(50L)
                runInspectPass(resolvedPkg, isWindowSwitch = true)
                delay(280L)
                runInspectPass(resolvedPkg, isWindowSwitch = false)
                delay(520L)
                runInspectPass(resolvedPkg, isWindowSwitch = false)
                flushPendingRescanIfNeeded()
            }
            return
        }

        // Throttle instead of cancel-looping debounce: never cancel an active scan on content
        // bursts; queue at most one follow-up pass so updates reflect within ~120ms–220ms.
        pendingRescanPkg = resolvedPkg
        if (inspectJob?.isActive == true) {
            rescanRequested = true
            return
        }
        val waitMs = (220L - (now - lastInspectFinishedAtMs)).coerceIn(60L, 220L)
        rescanRequested = false
        inspectJob = serviceScope.launch {
            delay(waitMs)
            runInspectPass(resolvedPkg, isWindowSwitch = false)
            flushPendingRescanIfNeeded()
        }
    }

    private fun isSystemOverlayPackage(pkg: String): Boolean =
        pkg == "com.android.systemui" ||
            pkg == "com.miui.screenshot" ||
            pkg.contains("screenshot", ignoreCase = true) ||
            pkg == "com.samsung.android.app.smartcapture" ||
            pkg.contains("inputmethod", ignoreCase = true) ||
            pkg.contains("keyboard", ignoreCase = true)

    private fun isScreenshotOverlayWindow(pkg: String, clsOrTitle: String): Boolean {
        if (pkg == packageName) return false
        if (clsOrTitle.contains("Edit", ignoreCase = true) ||
            clsOrTitle.contains("Setting", ignoreCase = true) ||
            clsOrTitle.contains("Gallery", ignoreCase = true)
        ) {
            return false
        }
        return pkg == "com.miui.screenshot" ||
            pkg.contains("screenshot", ignoreCase = true) ||
            pkg == "com.samsung.android.app.smartcapture" ||
            clsOrTitle.contains("Screenshot", ignoreCase = true)
    }

    private fun hasVisibleScreenshotOverlayWindow(): Boolean = runCatching {
        windows.any { win ->
            val title = win.title?.toString().orEmpty()
            val pkg = win.root?.packageName?.toString().orEmpty()
            isScreenshotOverlayWindow(pkg, title)
        }
    }.getOrDefault(false)

    private fun resolveUnderlyingAppPackage(): String {
        val fromWindows = runCatching {
            windows
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { it.layer }
                .mapNotNull { it.root?.packageName?.toString() }
                .firstOrNull { pkg -> pkg.isNotBlank() && !isSystemOverlayPackage(pkg) }
        }.getOrNull()
        return fromWindows ?: lastForegroundAppPkg
    }

    private fun isIgnoredScreenshotTarget(pkg: String): Boolean =
        pkg.isBlank() ||
            pkg == packageName ||
            pkg == "com.miui.home" ||
            pkg.contains("launcher", ignoreCase = true) ||
            pkg.contains("camera", ignoreCase = true)

    private fun triggerInstantScreenshotCapture(
        reason: String,
        triggerAtMs: Long,
        allowOcrTakeScreenshot: Boolean
    ) {
        if (!SnapLedgerApp.settings.current().enableScreenshotMonitor) return
        if (triggerAtMs - lastInstantScreenshotAtMs < 1_500L) return
        val targetPkg = resolveUnderlyingAppPackage()
        if (isIgnoredScreenshotTarget(targetPkg)) return

        lastInstantScreenshotAtMs = triggerAtMs
        BillPipeline.markInstantScreenshotStarted(triggerAtMs)
        screenshotCaptureJob?.cancel()
        screenshotCaptureJob = serviceScope.launch {
            var delegatedToDirectOcr = false
            try {
                val startNs = System.nanoTime()
                val (nodeText, nodeCount) = extractActiveScreenText(targetPkg)
                val canOcrFallback = allowOcrTakeScreenshot && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                if (nodeText.isNotBlank()) {
                    val (handled, msg) = BillPipeline.processCapturedScreenText(
                        context = applicationContext,
                        rawText = nodeText,
                        source = BillSource.SCREENSHOT,
                        occurredAt = triggerAtMs,
                        sourceAppHint = targetPkg,
                        fallbackSummary = "截屏即时识别",
                        requireConcreteMerchant = canOcrFallback
                    )
                    if (handled) {
                        BillPipeline.markInstantScreenshotSucceeded(triggerAtMs)
                        val costMs = (System.nanoTime() - startNs) / 1_000_000L
                        appendDiagLog("截屏秒级识别($reason/${costMs}ms/节点=$nodeCount): $targetPkg -> $msg")
                        return@launch
                    }
                }
                if (canOcrFallback) {
                    // Wait briefly for OEM screenshot flash animation to clear before direct OCR capture.
                    delay(260L)
                    delegatedToDirectOcr = true
                    captureScreenshotOcrDirect(targetPkg, triggerAtMs, reason)
                }
            } finally {
                if (!delegatedToDirectOcr) {
                    BillPipeline.markInstantScreenshotFinished(triggerAtMs)
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun captureScreenshotOcrDirect(
        targetPkg: String,
        triggerAtMs: Long,
        reason: String
    ) {
        val now = System.currentTimeMillis()
        val elapsed = now - lastAutoScreenshotAtMs
        if (elapsed < 1_150L) {
            delay(1_150L - elapsed)
        }
        lastAutoScreenshotAtMs = System.currentTimeMillis()

        var callbackRegistered = false
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val softBitmap = runCatching {
                            val hwBuffer = screenshot.hardwareBuffer
                            val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                            val copied = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                            hwBuffer.close()
                            hwBitmap?.recycle()
                            copied
                        }.getOrNull() ?: run {
                            BillPipeline.markInstantScreenshotFinished(triggerAtMs)
                            return
                        }

                        serviceScope.launch {
                            var ocrBitmap: Bitmap = softBitmap
                            val activeZone = BillFloatingBanner.activeOverlayZone(System.currentTimeMillis())
                                ?: BillFloatingBanner.activeOverlayZone(triggerAtMs)
                            var remainingZone = activeZone
                            try {
                                // Crop out SnapLedger's own top floating banner band without hiding or flickering the UI
                                if (activeZone != null && softBitmap.height >= 400) {
                                    val cropTopPx = (softBitmap.height * (activeZone.bottomRatio + 0.008f))
                                        .toInt()
                                        .coerceIn(0, (softBitmap.height * 0.36f).toInt())
                                    if (cropTopPx > 0 && softBitmap.height - cropTopPx >= 200) {
                                        val cropped = runCatching {
                                            Bitmap.createBitmap(
                                                softBitmap,
                                                0,
                                                cropTopPx,
                                                softBitmap.width,
                                                softBitmap.height - cropTopPx
                                            )
                                        }.getOrNull()
                                        if (cropped != null) {
                                            ocrBitmap = cropped
                                            remainingZone = null
                                        }
                                    }
                                }
                                val ocrText = runCatching {
                                    LocalOcrEngine.recognizeBitmap(ocrBitmap, remainingZone)
                                }.getOrDefault("")
                                val (handled, msg) = BillPipeline.processCapturedScreenText(
                                    context = applicationContext,
                                    rawText = ocrText,
                                    source = BillSource.SCREENSHOT,
                                    occurredAt = triggerAtMs,
                                    sourceAppHint = targetPkg
                                )
                                if (handled) {
                                    BillPipeline.markInstantScreenshotSucceeded(triggerAtMs)
                                    val costMs = System.currentTimeMillis() - triggerAtMs
                                    appendDiagLog("截屏直连OCR($reason/${costMs}ms): $targetPkg -> $msg")
                                }
                            } finally {
                                if (ocrBitmap !== softBitmap && !ocrBitmap.isRecycled) {
                                    ocrBitmap.recycle()
                                }
                                if (!softBitmap.isRecycled) {
                                    softBitmap.recycle()
                                }
                                BillPipeline.markInstantScreenshotFinished(triggerAtMs)
                            }
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        BillPipeline.markInstantScreenshotFinished(triggerAtMs)
                        Log.d("SnapLedgerA11y", "Instant screenshot OCR failed code=$errorCode")
                    }
                }
            )
            callbackRegistered = true
        } finally {
            if (!callbackRegistered) {
                BillPipeline.markInstantScreenshotFinished(triggerAtMs)
            }
        }
    }

    private suspend fun runInspectPass(pkg: String, isWindowSwitch: Boolean) {
        try {
            inspectActiveScreen(pkg, isWindowSwitch)
        } finally {
            lastInspectFinishedAtMs = System.currentTimeMillis()
        }
    }

    private suspend fun flushPendingRescanIfNeeded() {
        var guard = 0
        while (rescanRequested && guard < 2) {
            rescanRequested = false
            val targetPkg = pendingRescanPkg
            if (!isMonitoredPackage(targetPkg)) break
            delay(200L)
            runInspectPass(targetPkg, isWindowSwitch = false)
            guard++
        }
    }

    private suspend fun inspectActiveScreen(pkg: String, isWindowSwitch: Boolean) {
        val startNs = System.nanoTime()
        val now = System.currentTimeMillis()
        val (nodeText, nodeCount) = extractActiveScreenText(pkg)
        val extractMs = (System.nanoTime() - startNs) / 1_000_000L
        val winCls = lastWindowClass.substringAfterLast('.')

        if (LiveScreenBillParser.isWechatTransferCashierWindow(lastWindowClass)) {
            remittanceTransferArmedUntilMs = now + 45_000L
        }
        if (LiveScreenBillParser.hasCashierTriggerHint(nodeText, lastWindowClass)) {
            paymentArmedUntilMs = now + 45_000L
            activeCapturedLiveSig = null
            if (isWindowSwitch) {
                appendDiagLog("$pkg ($winCls) 检测到收银台，等待支付完成")
            }
        } else if (isWindowSwitch && LiveScreenBillParser.isNonPaymentWindow(lastWindowClass)) {
            paymentArmedUntilMs = 0L
            remittanceTransferArmedUntilMs = 0L
        }

        val isPaymentContext = now <= paymentArmedUntilMs ||
            LiveScreenBillParser.isDedicatedPaymentResultWindow(lastWindowClass)
        val isLiveResult = nodeText.isNotBlank() && (
            LiveScreenBillParser.isLivePaymentResultScreen(nodeText) ||
                (isPaymentContext && LiveScreenBillParser.isMaskedPayeeCompletionScreen(nodeText))
            )

        if (isLiveResult && isPaymentContext) {
            val sig = buildSignature(pkg, nodeText)
            if (sig == activeCapturedLiveSig) return
            val cooldownMs = effectiveCooldownMs(now)
            if (isRecentlyHandled(sig, now, cooldownMs)) return
            val curSettings = SnapLedgerApp.settings.current()
            val ignoredKw = LocalRegexParser.matchIgnoreKeyword(
                rawText = nodeText,
                keywords = curSettings.autoIgnoreKeywords,
                enabled = curSettings.enableAutoIgnore
            )
            if (ignoredKw != null) {
                markHandled(sig, now)
                paymentArmedUntilMs = 0L
                appendDiagLog("命中忽略规则「$ignoredKw」已跳过: $pkg ($winCls)")
                return
            }
            val savedDirectly = BillPipeline.processLiveScreenText(
                context = applicationContext,
                rawText = nodeText,
                sourceApp = pkg,
                occurredAt = now,
                allowGenericMerchant = true,
                allowMaskedCompletion = isPaymentContext
            )
            if (savedDirectly) {
                markHandled(sig, now)
                paymentArmedUntilMs = 0L
                remittanceTransferArmedUntilMs = 0L
                val amt = LocalRegexParser.extractAmountCent(nodeText) ?: 0L
                appendDiagLog("命中入账: $pkg ($winCls) 节点=$nodeCount 金额=${amt}分")
                return
            }
        } else {
            if (!isLiveResult && nodeCount > 0) {
                activeCapturedLiveSig = null
            }
            if (!isLiveResult && nodeText.isNotBlank() && LiveScreenBillParser.isSingleBillDetailScreen(nodeText)) {
                val txId = LocalRegexParser.extractTransactionId(nodeText).orEmpty()
                val amt = LocalRegexParser.extractAmountCent(nodeText) ?: 0L
                val prodHint = LocalRegexParser.extractProductSummary(nodeText).orEmpty().take(24)
                val detailSig = "detail|$pkg|$amt|$txId|$prodHint"
                if (!isRecentlyHandled(detailSig, now, 60_000L)) {
                    val enriched = BillPipeline.tryEnrichExistingFromDetailScreen(
                        rawText = nodeText,
                        sourceApp = pkg,
                        occurredAt = now
                    )
                    if (enriched != null) {
                        markHandled(detailSig, now, updateActiveLive = false)
                        appendDiagLog("详情静默补全(${extractMs}ms/节点=$nodeCount): -> ${enriched.merchant} (${enriched.amountCent}分)")
                    } else if (txId.isNotEmpty() && prodHint.isNotEmpty()) {
                        markHandled(detailSig, now, updateActiveLive = false)
                        appendDiagLog("详情无需补全(${extractMs}ms/节点=$nodeCount): amt=${amt}分 prod=$prodHint")
                    } else {
                        val parsedDetail = LiveScreenBillParser.parseAccessibilityBillDetail(
                            text = nodeText,
                            sourceApp = pkg,
                            occurredAt = now,
                            ruleLookup = { null }
                        )
                        val allLines = nodeText.lines()
                        val idx = allLines.indexOfFirst { it.contains("商品说明") || it.contains("商品名称") }
                        val ctx = if (idx >= 0) {
                            allLines.subList((idx - 1).coerceAtLeast(0), (idx + 3).coerceAtMost(allLines.size)).joinToString(" | ").take(120)
                        } else ""
                        appendDiagLog("详情未命中补全(${extractMs}ms/节点=$nodeCount): amt=${amt}分 parsed=${parsedDetail?.merchant ?: "null"} tx=${if (txId.isEmpty()) "无" else "有"} prod=${if (prodHint.isEmpty()) "无" else prodHint} ctx=[$ctx]")
                    }
                }
                return
            }
            if (isWindowSwitch && nodeCount == 0) {
                appendDiagLog("窗口无节点(${extractMs}ms): $pkg ($winCls)")
            } else if ((isWindowSwitch || nodeText.contains("账单详情")) && nodeCount > 0) {
                val preview = nodeText.lineSequence().take(4).joinToString(" / ").take(64)
                appendDiagLog("忽略非付款态(${extractMs}ms/switch=$isWindowSwitch): $pkg ($winCls) 节点=$nodeCount [$preview]")
            }
        }

        // Restrict automatic background OCR strictly to WeChat notification-less flows
        // (P2P transfer result, incoming transfer receipt, incoming red packet) when nodes are hidden.
        if (pkg == "com.tencent.mm" &&
            nodeText.isBlank() &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            isWechatAutoOcrWindow(now)
        ) {
            launchLiveOcrCapture(
                pkg = pkg,
                fallbackNodeText = null,
                delayMs = 80L
            )
        }
    }

    private fun isWechatAutoOcrWindow(nowMs: Long): Boolean =
        LiveScreenBillParser.isWechatReceivedResultWindow(lastWindowClass) ||
            (nowMs <= remittanceTransferArmedUntilMs &&
                LiveScreenBillParser.isWechatTransferResultWindow(lastWindowClass))

    @RequiresApi(Build.VERSION_CODES.R)
    private fun launchLiveOcrCapture(
        pkg: String,
        fallbackNodeText: String?,
        delayMs: Long
    ) {
        if (notificationEnrichInFlight) return
        if (liveOcrJob?.isActive == true) return
        liveOcrJob = serviceScope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (notificationEnrichInFlight) return@launch
            captureOcrAndProcess(pkg, fallbackNodeText = fallbackNodeText, retriesLeft = 2)
        }
    }

    private fun isScreenInteractiveAndUnlocked(): Boolean {
        val pm = getSystemService(PowerManager::class.java)
        if (pm != null && !pm.isInteractive) return false
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked) return false
        return true
    }

    private fun evaluateForegroundCandidate(
        rawText: String,
        expectedPkg: String,
        expectedAmountCent: Long,
        expectedType: BillType,
        occurredAt: Long
    ): ForegroundEnrichResult {
        if (rawText.isBlank()) return ForegroundEnrichResult.Unavailable
        val curSettings = SnapLedgerApp.settings.current()
        val ignoredKw = LocalRegexParser.matchIgnoreKeyword(
            rawText = rawText,
            keywords = curSettings.autoIgnoreKeywords,
            enabled = curSettings.enableAutoIgnore
        )
        if (ignoredKw != null) {
            return ForegroundEnrichResult.Ignored(ignoredKw)
        }
        val db = SnapLedgerApp.db
        val candidate = LiveScreenBillParser.parseForegroundEnrichmentBill(
            text = rawText,
            sourceApp = expectedPkg,
            expectedAmountCent = expectedAmountCent,
            expectedType = expectedType,
            occurredAt = occurredAt,
            ruleLookup = db::getMerchantRule
        ) ?: return ForegroundEnrichResult.Unavailable
        return ForegroundEnrichResult.Enriched(candidate)
    }

    private suspend fun enrichFromForegroundInternal(
        expectedPkg: String,
        expectedAmountCent: Long,
        expectedType: BillType,
        occurredAt: Long
    ): ForegroundEnrichResult {
        if (!isScreenInteractiveAndUnlocked()) return ForegroundEnrichResult.Unavailable
        if (resolveUnderlyingAppPackage() != expectedPkg) return ForegroundEnrichResult.Unavailable

        return notificationEnrichMutex.withLock {
            val now = System.currentTimeMillis()
            val cached = recentForegroundEnrichment
            if (cached != null &&
                cached.pkg == expectedPkg &&
                cached.amountCent == expectedAmountCent &&
                cached.type == expectedType &&
                now - cached.cachedAtMs <= 3_000L
            ) {
                return@withLock ForegroundEnrichResult.Enriched(cached.bill)
            }

            if (!isScreenInteractiveAndUnlocked() || resolveUnderlyingAppPackage() != expectedPkg) {
                return@withLock ForegroundEnrichResult.Unavailable
            }

            val startNs = System.nanoTime()
            notificationEnrichInFlight = true
            try {
                // Fast node-only lookup (~10-30ms). Never block notifications with slow OCR capture:
                // if the payment app hides Accessibility nodes, fall back immediately to instant banner.
                val (initialNodeText, _) = extractActiveScreenText(expectedPkg)
                when (
                    val nodeRes = evaluateForegroundCandidate(
                        rawText = initialNodeText,
                        expectedPkg = expectedPkg,
                        expectedAmountCent = expectedAmountCent,
                        expectedType = expectedType,
                        occurredAt = occurredAt
                    )
                ) {
                    is ForegroundEnrichResult.Ignored -> {
                        markHandled(buildSignature(expectedPkg, initialNodeText), System.currentTimeMillis())
                        paymentArmedUntilMs = 0L
                        appendDiagLog("通知协同节点命中忽略「${nodeRes.keyword}」: $expectedPkg")
                        nodeRes
                    }
                    is ForegroundEnrichResult.Enriched -> {
                        val ts = System.currentTimeMillis()
                        markHandled(buildSignature(expectedPkg, initialNodeText), ts)
                        paymentArmedUntilMs = 0L
                        recentForegroundEnrichment = CachedForegroundEnrichment(
                            expectedPkg, expectedAmountCent, expectedType, nodeRes.bill, ts
                        )
                        val costMs = (System.nanoTime() - startNs) / 1_000_000L
                        appendDiagLog("通知协同节点补全(${costMs}ms): $expectedPkg -> ${nodeRes.bill.merchant}")
                        nodeRes
                    }
                    ForegroundEnrichResult.Unavailable -> ForegroundEnrichResult.Unavailable
                }
            } finally {
                notificationEnrichInFlight = false
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun captureOcrAndProcess(
        pkg: String,
        fallbackNodeText: String?,
        retriesLeft: Int
    ) {
        val now = System.currentTimeMillis()
        val elapsed = now - lastAutoScreenshotAtMs
        if (elapsed < 1_150L) {
            delay(1_150L - elapsed)
        }
        val afterWait = System.currentTimeMillis()
        if (pkg != "com.tencent.mm" || !isWechatAutoOcrWindow(afterWait)) {
            return
        }
        lastAutoScreenshotAtMs = afterWait

        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val softBitmap = runCatching {
                        val hwBuffer = screenshot.hardwareBuffer
                        val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                        val copied = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                        hwBuffer.close()
                        hwBitmap?.recycle()
                        copied
                    }.getOrNull() ?: run {
                        handleFallbackIfNeeded(pkg, fallbackNodeText)
                        return
                    }

                    serviceScope.launch {
                        try {
                            val overlayZone = BillFloatingBanner.activeOverlayZone(System.currentTimeMillis())
                            val ocrText = runCatching { LocalOcrEngine.recognizeBitmap(softBitmap, overlayZone) }
                                .getOrDefault("")
                            val ts = System.currentTimeMillis()
                            val validOcrBill = ocrText.isNotBlank() &&
                                LiveScreenBillParser.isWechatNotificationlessScreen(ocrText)
                            if (validOcrBill) {
                                val ocrSig = buildSignature(pkg, ocrText)
                                val cd = effectiveCooldownMs(ts)
                                val curSettings = SnapLedgerApp.settings.current()
                                val ignoredKw = LocalRegexParser.matchIgnoreKeyword(
                                    rawText = ocrText,
                                    keywords = curSettings.autoIgnoreKeywords,
                                    enabled = curSettings.enableAutoIgnore
                                )
                                if (ignoredKw != null) {
                                    markHandled(ocrSig, ts)
                                    paymentArmedUntilMs = 0L
                                    remittanceTransferArmedUntilMs = 0L
                                    appendDiagLog("OCR命中忽略规则「$ignoredKw」已跳过: $pkg")
                                    return@launch
                                }
                                if (ocrSig != activeCapturedLiveSig && !isRecentlyHandled(ocrSig, ts, cd)) {
                                    val ok = BillPipeline.processLiveScreenText(
                                        context = applicationContext,
                                        rawText = ocrText,
                                        sourceApp = pkg,
                                        occurredAt = ts,
                                        allowGenericMerchant = true,
                                        allowMaskedCompletion = false
                                    )
                                    if (ok) {
                                        markHandled(ocrSig, ts)
                                        if (!fallbackNodeText.isNullOrBlank()) {
                                            markHandled(buildSignature(pkg, fallbackNodeText), ts)
                                        }
                                        paymentArmedUntilMs = 0L
                                        remittanceTransferArmedUntilMs = 0L
                                        val preview = ocrText.replace('\n', ' ').take(90)
                                        appendDiagLog("OCR补全入账: $pkg preview=[$preview]")
                                        return@launch
                                    }
                                }
                            } else if (ocrText.isNotBlank()) {
                                val winCls = lastWindowClass.substringAfterLast('.')
                                val preview = ocrText.replace('\n', ' ').take(90)
                                Log.d("SnapLedgerA11y", "OCR未命中结果页: $pkg ($winCls) preview=[$preview]")
                            }
                            handleFallbackIfNeeded(pkg, fallbackNodeText)
                        } finally {
                            if (!softBitmap.isRecycled) {
                                softBitmap.recycle()
                            }
                        }
                    }
                }

                override fun onFailure(errorCode: Int) {
                    Log.d("SnapLedgerA11y", "Auto takeScreenshot failed with code=$errorCode")
                    if (retriesLeft > 0 &&
                        (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ||
                            errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW)
                    ) {
                        val waitMs = if (errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) 280L else 1_150L
                        appendDiagLog("自动抓屏重试(code=$errorCode/剩$retriesLeft): $pkg")
                        liveOcrJob = serviceScope.launch {
                            delay(waitMs)
                            if (!notificationEnrichInFlight) {
                                captureOcrAndProcess(pkg, fallbackNodeText, retriesLeft = retriesLeft - 1)
                            }
                        }
                    } else {
                        handleFallbackIfNeeded(pkg, fallbackNodeText)
                    }
                }
            }
        )
    }

    private fun handleFallbackIfNeeded(pkg: String, fallbackNodeText: String?) {
        if (fallbackNodeText.isNullOrBlank()) return
        val ts = System.currentTimeMillis()
        val inPaymentContext = ts <= paymentArmedUntilMs ||
            LiveScreenBillParser.isDedicatedPaymentResultWindow(lastWindowClass)
        val validFallback = LiveScreenBillParser.isLivePaymentResultScreen(fallbackNodeText) ||
            (inPaymentContext && LiveScreenBillParser.isMaskedPayeeCompletionScreen(fallbackNodeText))
        if (!validFallback) return
        val sig = buildSignature(pkg, fallbackNodeText)
        if (sig == activeCapturedLiveSig || isRecentlyHandled(sig, ts, effectiveCooldownMs(ts))) return
        val ok = BillPipeline.processLiveScreenText(
            context = applicationContext,
            rawText = fallbackNodeText,
            sourceApp = pkg,
            occurredAt = ts,
            allowGenericMerchant = true,
            allowMaskedCompletion = inPaymentContext
        )
        if (ok) {
            markHandled(sig, ts)
            paymentArmedUntilMs = 0L
            appendDiagLog("兜底节点入账: $pkg")
        }
    }

    private fun effectiveCooldownMs(nowMs: Long): Long =
        if (nowMs <= paymentArmedUntilMs) 15_000L else 600_000L

    private fun isRecentlyHandled(sig: String, nowMs: Long, cooldownMs: Long): Boolean {
        val prev = synchronized(recentCapturedSignatures) { recentCapturedSignatures.get(sig) }
        return prev != null && nowMs - prev < cooldownMs
    }

    private fun markHandled(sig: String, nowMs: Long, updateActiveLive: Boolean = true) {
        if (updateActiveLive) {
            activeCapturedLiveSig = sig
        }
        synchronized(recentCapturedSignatures) {
            recentCapturedSignatures.put(sig, nowMs)
        }
    }

    private fun buildSignature(pkg: String, text: String): String =
        LiveScreenBillParser.extractLiveSignatureKey(text, pkg)

    private data class PositionedText(
        val text: String,
        val top: Int,
        val bottom: Int,
        val left: Int,
        val seq: Int
    ) {
        val centerY: Int get() = (top + bottom) / 2
        val height: Int get() = (bottom - top).coerceAtLeast(1)
    }

    /**
     * Traverses both Text and ContentDescription across the full hierarchy (including container
     * ViewGroups where WeChat Pay / Mini-Programs attach Desc labels), counting only non-empty
     * readable items toward the capture cap so deep wrapper trees never truncate early.
     */
    private fun extractActiveScreenText(expectedPkg: String): Pair<String, Int> {
        val items = ArrayList<PositionedText>(96)
        val roots = ArrayList<AccessibilityNodeInfo>(4)

        runCatching {
            val active = rootInActiveWindow
            if (active != null && (active.packageName?.toString() == expectedPkg || active.packageName == null)) {
                roots.add(active)
            }
            for (win in windows) {
                val r = win.root ?: continue
                if (r.packageName?.toString() == expectedPkg && roots.none { it == r }) {
                    roots.add(r)
                }
            }
        }

        if (roots.isEmpty()) return "" to 0

        val tmpRect = Rect()
        var totalVisited = 0
        var lastTop = 0
        var lastBottom = 24
        var seqCounter = 0

        fun addReadable(value: String, hasValidBounds: Boolean) {
            if (items.size >= 220) return
            val top: Int
            val bottom: Int
            val left: Int
            if (hasValidBounds) {
                top = tmpRect.top
                bottom = tmpRect.bottom
                left = tmpRect.left
                lastTop = top
                lastBottom = bottom
            } else {
                lastTop += 26
                lastBottom = lastTop + 24
                top = lastTop
                bottom = lastBottom
                left = 0
            }
            items.add(PositionedText(value, top, bottom, left, seqCounter++))
        }

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 38 || items.size >= 220 || totalVisited >= 1800) return
            totalVisited++

            val textVal = node.text?.toString()?.trim().orEmpty()
            val descVal = node.contentDescription?.toString()?.trim().orEmpty()
            if (textVal.isNotEmpty() || descVal.isNotEmpty()) {
                tmpRect.setEmpty()
                runCatching { node.getBoundsInScreen(tmpRect) }
                val validBounds = !tmpRect.isEmpty && tmpRect.bottom >= tmpRect.top
                if (textVal.isNotEmpty()) {
                    addReadable(textVal, validBounds)
                }
                if (descVal.isNotEmpty() && descVal != textVal && !textVal.contains(descVal)) {
                    addReadable(descVal, validBounds)
                }
            }

            val count = node.childCount
            for (i in 0 until count) {
                if (items.size >= 220 || totalVisited >= 1800) break
                val child = runCatching { node.getChild(i) }.getOrNull()
                if (child != null) {
                    traverse(child, depth + 1)
                }
            }
        }

        for (r in roots) {
            traverse(r, 0)
        }
        if (items.isEmpty()) return "" to 0

        items.sortWith(
            compareBy<PositionedText> { it.top }
                .thenBy { it.left }
                .thenBy { it.seq }
        )

        // Group horizontally aligned sibling nodes onto the same visual line.
        // In addition to centerY (single-line labels like "支付时间  2026..."), match top edges
        // so single-line row labels ("商品说明") stay paired with wrapped multi-line values
        // ("爷爷不泡茶...\nApp-...\n07") whose centerY sits much lower.
        val lines = ArrayList<MutableList<PositionedText>>()
        for (item in items) {
            val lastLine = lines.lastOrNull()
            if (lastLine == null) {
                lines.add(mutableListOf(item))
            } else {
                val anchor = lastLine.first()
                val minH = min(anchor.height, item.height)
                val centerTol = (minH * 0.55f).toInt().coerceAtLeast(18)
                val topTol = (minH * 0.45f).toInt().coerceAtLeast(18)
                val sameRowByCenter = abs(item.centerY - anchor.centerY) <= centerTol
                val sameRowByTop = abs(item.top - anchor.top) <= topTol
                if (sameRowByCenter || sameRowByTop) {
                    lastLine.add(item)
                } else {
                    lines.add(mutableListOf(item))
                }
            }
        }

        val joined = lines.joinToString("\n") { row ->
            row.sortedWith(compareBy<PositionedText> { it.left }.thenBy { it.seq })
                .map { it.text }
                .distinct()
                .joinToString("  ")
        }
        return joined to items.size
    }

    companion object {
        val MONITORED_PACKAGES = setOf(
            "com.tencent.mm",                  // 微信
            "com.eg.android.AlipayGphone",     // 支付宝
            "com.unionpay"                     // 云闪付
        )

        private fun isMonitoredPackage(pkg: String): Boolean =
            pkg.isNotBlank() && pkg in MONITORED_PACKAGES

        @Volatile
        private var activeInstance: PaymentAccessibilityService? = null

        private val diagLogs = ArrayDeque<String>(16)

        private fun appendDiagLog(msg: String) {
            Log.d("SnapLedgerA11y", msg)
            val time = java.time.LocalTime.now().withNano(0).toString()
            synchronized(diagLogs) {
                if (diagLogs.size >= 14) diagLogs.removeFirst()
                diagLogs.addLast("[$time] $msg")
            }
        }

        fun getRecentDiagnosticLogs(): List<String> = synchronized(diagLogs) {
            diagLogs.toList().asReversed()
        }

        fun triggerFromPendingMediaInsert(triggerAtMs: Long = System.currentTimeMillis()) {
            val inst = activeInstance ?: return
            inst.triggerInstantScreenshotCapture(
                reason = "media_pending",
                triggerAtMs = triggerAtMs,
                allowOcrTakeScreenshot = inst.hasVisibleScreenshotOverlayWindow()
            )
        }

        suspend fun enrichGenericNotificationFromForeground(
            expectedPkg: String,
            expectedAmountCent: Long,
            expectedType: BillType,
            occurredAt: Long
        ): ForegroundEnrichResult {
            val inst = activeInstance ?: return ForegroundEnrichResult.Unavailable
            return inst.enrichFromForegroundInternal(
                expectedPkg = expectedPkg,
                expectedAmountCent = expectedAmountCent,
                expectedType = expectedType,
                occurredAt = occurredAt
            )
        }

        fun showFloatingBanner(
            bill: com.example.snapledger.data.Bill,
            merged: Boolean
        ): Boolean = activeInstance?.banner?.show(bill, merged) == true

        fun updateFloatingBannerIfShowing(
            bill: com.example.snapledger.data.Bill
        ): Boolean = activeInstance?.banner?.updateIfShowing(bill) == true

        fun isEnabled(context: Context): Boolean {
            if (activeInstance != null) return true
            val expected = ComponentName(context, PaymentAccessibilityService::class.java)
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabledServices.split(':')
                .mapNotNull { ComponentName.unflattenFromString(it) }
                .any { it == expected }
        }
    }
}
