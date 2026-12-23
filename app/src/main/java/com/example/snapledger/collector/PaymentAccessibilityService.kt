package com.example.snapledger.collector

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.util.LruCache
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.domain.BillPipeline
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
import kotlin.math.abs
import kotlin.math.min

class PaymentAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var banner: BillFloatingBanner? = null
    private var inspectJob: Job? = null

    @Volatile
    private var paymentArmedUntilMs: Long = 0L

    @Volatile
    private var lastAutoScreenshotAtMs: Long = 0L

    @Volatile
    private var lastWindowClass: String = ""

    @Volatile
    private var firstPendingEventAtMs: Long = 0L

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
        val eventPkg = ev.packageName?.toString().orEmpty()
        if (eventPkg == packageName) return

        val isWindowSwitch = ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isWindowSwitch && ev.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            return
        }

        if (isWindowSwitch) {
            val cls = ev.className?.toString().orEmpty()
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
            firstPendingEventAtMs = now
            inspectJob?.cancel()
            inspectJob = serviceScope.launch {
                delay(260L)
                firstPendingEventAtMs = 0L
                inspectActiveScreen(resolvedPkg, isWindowSwitch = true)
                // Second settle pass for async WeChat/Alipay subview & Desc population
                delay(620L)
                inspectActiveScreen(resolvedPkg, isWindowSwitch = false)
            }
            return
        }

        // Anti-starvation throttle: coalesce content changes within 260ms, but force a scan
        // at least every 850ms so continuous WeChat payment animations never starve inspection.
        if (firstPendingEventAtMs == 0L) {
            firstPendingEventAtMs = now
        } else if (now - firstPendingEventAtMs >= 850L) {
            if (inspectJob?.isActive == true) return
            firstPendingEventAtMs = now
        }
        inspectJob?.cancel()
        inspectJob = serviceScope.launch {
            delay(260L)
            firstPendingEventAtMs = 0L
            inspectActiveScreen(resolvedPkg, isWindowSwitch = false)
        }
    }

    private suspend fun inspectActiveScreen(pkg: String, isWindowSwitch: Boolean) {
        val now = System.currentTimeMillis()
        val (nodeText, nodeCount) = extractActiveScreenText(pkg)
        val winCls = lastWindowClass.substringAfterLast('.')

        if (LocalRegexParser.hasCashierTriggerHint(nodeText, lastWindowClass)) {
            paymentArmedUntilMs = now + 45_000L
            activeCapturedLiveSig = null
            if (isWindowSwitch) {
                appendDiagLog("$pkg ($winCls) 检测到收银台，等待支付完成")
            }
        }

        val isPaymentContext = now <= paymentArmedUntilMs ||
            LocalRegexParser.isDedicatedPaymentResultWindow(lastWindowClass)
        val isLiveResult = nodeText.isNotBlank() && LocalRegexParser.isLivePaymentResultScreen(nodeText)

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
            val canTryOcrEnrich = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            val savedDirectly = BillPipeline.processLiveScreenText(
                context = applicationContext,
                rawText = nodeText,
                sourceApp = pkg,
                occurredAt = now,
                allowGenericMerchant = !canTryOcrEnrich
            )
            if (savedDirectly) {
                markHandled(sig, now)
                paymentArmedUntilMs = 0L
                val amt = LocalRegexParser.extractAmountCent(nodeText) ?: 0L
                appendDiagLog("命中入账: $pkg ($winCls) 节点=$nodeCount 金额=${amt}分")
                return
            }
            if (canTryOcrEnrich) {
                captureOcrAndProcess(pkg, fallbackNodeText = nodeText, allowRetry = true)
                return
            }
        } else {
            if (!isLiveResult && nodeCount > 0) {
                activeCapturedLiveSig = null
            }
            if (isWindowSwitch && nodeCount > 0) {
                val preview = nodeText.lineSequence().take(3).joinToString(" / ").take(48)
                appendDiagLog("忽略非付款态: $pkg ($winCls) 节点=$nodeCount [$preview]")
            }
        }

        if (isPaymentContext && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val hasCompletionCue = LocalRegexParser.hasPaymentCompletionHint(nodeText, lastWindowClass)
            val cashierJustTransitioned = isWindowSwitch && now <= paymentArmedUntilMs &&
                !LocalRegexParser.hasCashierTriggerHint(nodeText, "")
            if (hasCompletionCue || cashierJustTransitioned) {
                delay(300L)
                captureOcrAndProcess(pkg, fallbackNodeText = nodeText.takeIf { it.isNotBlank() }, allowRetry = true)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun captureOcrAndProcess(
        pkg: String,
        fallbackNodeText: String?,
        allowRetry: Boolean
    ) {
        val now = System.currentTimeMillis()
        val elapsed = now - lastAutoScreenshotAtMs
        if (elapsed < 1_150L) {
            delay(1_150L - elapsed)
        }
        lastAutoScreenshotAtMs = System.currentTimeMillis()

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
                            val ocrText = runCatching { LocalOcrEngine.recognizeBitmap(softBitmap) }
                                .getOrDefault("")
                            val ts = System.currentTimeMillis()
                            val validOcrBill = ocrText.isNotBlank() &&
                                LocalRegexParser.isLivePaymentResultScreen(ocrText)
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
                                    appendDiagLog("OCR命中忽略规则「$ignoredKw」已跳过: $pkg")
                                    return@launch
                                }
                                if (ocrSig != activeCapturedLiveSig && !isRecentlyHandled(ocrSig, ts, cd)) {
                                    val ok = BillPipeline.processLiveScreenText(
                                        context = applicationContext,
                                        rawText = ocrText,
                                        sourceApp = pkg,
                                        occurredAt = ts,
                                        allowGenericMerchant = true
                                    )
                                    if (ok) {
                                        markHandled(ocrSig, ts)
                                        if (!fallbackNodeText.isNullOrBlank()) {
                                            markHandled(buildSignature(pkg, fallbackNodeText), ts)
                                        }
                                        paymentArmedUntilMs = 0L
                                        appendDiagLog("OCR补全入账: $pkg")
                                        return@launch
                                    }
                                }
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
                    if (allowRetry && errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                        serviceScope.launch {
                            delay(1_150L)
                            captureOcrAndProcess(pkg, fallbackNodeText, allowRetry = false)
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
        if (!LocalRegexParser.isLivePaymentResultScreen(fallbackNodeText)) return
        val ts = System.currentTimeMillis()
        val sig = buildSignature(pkg, fallbackNodeText)
        if (sig == activeCapturedLiveSig || isRecentlyHandled(sig, ts, effectiveCooldownMs(ts))) return
        val ok = BillPipeline.processLiveScreenText(
            context = applicationContext,
            rawText = fallbackNodeText,
            sourceApp = pkg,
            occurredAt = ts,
            allowGenericMerchant = true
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

    private fun markHandled(sig: String, nowMs: Long) {
        activeCapturedLiveSig = sig
        synchronized(recentCapturedSignatures) {
            recentCapturedSignatures.put(sig, nowMs)
        }
    }

    private fun buildSignature(pkg: String, text: String): String =
        LocalRegexParser.extractLiveSignatureKey(text, pkg)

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

        // Group horizontally aligned sibling nodes (e.g. "支付时间  2026...", "¥  0.01") onto the same visual line
        val lines = ArrayList<MutableList<PositionedText>>()
        for (item in items) {
            val lastLine = lines.lastOrNull()
            if (lastLine == null) {
                lines.add(mutableListOf(item))
            } else {
                val anchor = lastLine.first()
                val tolerance = (min(anchor.height, item.height) * 0.55f).toInt().coerceAtLeast(18)
                if (abs(item.centerY - anchor.centerY) <= tolerance) {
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
            val time = java.time.LocalTime.now().withNano(0).toString()
            synchronized(diagLogs) {
                if (diagLogs.size >= 14) diagLogs.removeFirst()
                diagLogs.addLast("[$time] $msg")
            }
        }

        fun getRecentDiagnosticLogs(): List<String> = synchronized(diagLogs) {
            diagLogs.toList().asReversed()
        }

        fun showFloatingBanner(
            bill: com.example.snapledger.data.Bill,
            merged: Boolean
        ): Boolean = activeInstance?.banner?.show(bill, merged) == true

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
