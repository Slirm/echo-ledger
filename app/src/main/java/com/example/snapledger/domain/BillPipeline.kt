package com.example.snapledger.domain

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.collector.PaymentAccessibilityService
import com.example.snapledger.data.AppSettings
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.LedgerDb
import com.example.snapledger.data.PendingTask
import com.example.snapledger.data.isFallbackCategory
import com.example.snapledger.notification.BillFloatingBanner
import com.example.snapledger.notification.BillNotifier
import com.example.snapledger.worker.AiParseWorker
import kotlinx.coroutines.delay

import kotlin.math.abs

sealed class ForegroundEnrichResult {
    data class Enriched(val bill: Bill) : ForegroundEnrichResult()
    data class Ignored(val keyword: String) : ForegroundEnrichResult()
    data object Unavailable : ForegroundEnrichResult()
}

object BillPipeline {
    private const val INSTANT_SCREENSHOT_WINDOW_MS = 5_000L
    private const val INSTANT_SCREENSHOT_INFLIGHT_TIMEOUT_MS = 4_000L

    @Volatile
    private var lastInstantScreenshotTriggerMs: Long = 0L

    @Volatile
    private var lastInstantScreenshotSuccessMs: Long = 0L

    @Volatile
    private var lastInstantScreenshotInFlight: Boolean = false

    @Volatile
    private var lastInstantScreenshotStartedWallMs: Long = 0L

    fun markInstantScreenshotStarted(triggerAtMs: Long) {
        lastInstantScreenshotTriggerMs = triggerAtMs
        lastInstantScreenshotSuccessMs = 0L
        lastInstantScreenshotInFlight = true
        lastInstantScreenshotStartedWallMs = System.currentTimeMillis()
    }

    fun markInstantScreenshotSucceeded(triggerAtMs: Long) {
        if (triggerAtMs == lastInstantScreenshotTriggerMs) {
            lastInstantScreenshotSuccessMs = triggerAtMs
            lastInstantScreenshotInFlight = false
        }
    }

    fun markInstantScreenshotFinished(triggerAtMs: Long) {
        if (triggerAtMs == lastInstantScreenshotTriggerMs) {
            lastInstantScreenshotInFlight = false
        }
    }

    fun wasInstantScreenshotAlreadyHandled(dateAddedSec: Long): Boolean {
        val triggerMs = lastInstantScreenshotTriggerMs
        val successMs = lastInstantScreenshotSuccessMs
        if (triggerMs <= 0L || successMs != triggerMs) return false
        return abs(dateAddedSec * 1000L - triggerMs) <= INSTANT_SCREENSHOT_WINDOW_MS
    }

    /**
     * Coordinates instant Accessibility screenshot capture with MediaStore's delayed flush observer:
     * skips immediately if already handled, or waits briefly while an in-flight instant capture finishes
     * so the same screenshot is never OCR'd twice concurrently.
     */
    suspend fun shouldSkipForInstantScreenshot(dateAddedSec: Long, maxWaitMs: Long = 1_500L): Boolean {
        if (wasInstantScreenshotAlreadyHandled(dateAddedSec)) return true
        val fileMs = dateAddedSec * 1000L
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (lastInstantScreenshotInFlight &&
            abs(fileMs - lastInstantScreenshotTriggerMs) <= INSTANT_SCREENSHOT_WINDOW_MS &&
            System.currentTimeMillis() - lastInstantScreenshotStartedWallMs <= INSTANT_SCREENSHOT_INFLIGHT_TIMEOUT_MS
        ) {
            if (wasInstantScreenshotAlreadyHandled(dateAddedSec)) return true
            if (System.currentTimeMillis() >= deadline) break
            delay(60L)
        }
        return wasInstantScreenshotAlreadyHandled(dateAddedSec)
    }

    private fun matchIgnored(rawText: String, settings: AppSettings): String? =
        LocalRegexParser.matchIgnoreKeyword(
            rawText = rawText,
            keywords = settings.autoIgnoreKeywords,
            enabled = settings.enableAutoIgnore
        )

    private fun hasConcreteMerchant(bill: Bill): Boolean =
        bill.merchant.isNotBlank() &&
            bill.merchant != bill.payMethod &&
            bill.merchant != "自动记账" &&
            bill.merchant != "待 AI 精修"

    private fun saveImmediateAndNotify(context: Context, db: LedgerDb, bill: Bill): UpsertResult {
        val res = BillDeduplicator.upsert(db, bill)
        when (res.action) {
            UpsertAction.INSERTED -> BillNotifier.showBillSaved(context, res.bill, res.merged)
            // Silently refresh in place only if the same bill's banner is still on screen; never re-pop or buzz
            UpsertAction.ENRICHED -> PaymentAccessibilityService.updateFloatingBannerIfShowing(res.bill)
            UpsertAction.UNCHANGED -> Unit
        }
        return res
    }

    /**
     * Upserts optional draft and enqueues cloud AI parsing.
     * Returns false when the draft was already recorded as an exact duplicate.
     */
    private fun queueForAi(
        context: Context,
        db: LedgerDb,
        rawText: String,
        source: BillSource,
        sourceApp: String,
        occurredAt: Long,
        draftBill: Bill?
    ): Boolean {
        val draftId = if (draftBill != null) {
            val res = BillDeduplicator.upsert(db, draftBill.copy(isDraft = true))
            if (res.action == UpsertAction.UNCHANGED) return false
            res.bill.id
        } else null

        db.enqueueTask(
            PendingTask(
                rawText = rawText,
                source = source,
                sourceApp = sourceApp,
                occurredAt = draftBill?.occurredAt ?: occurredAt,
                draftBillId = draftId
            )
        )
        AiParseWorker.enqueue(context)
        return true
    }

    /**
     * Silently enriches an existing generic bill when the user views a single Alipay/WeChat
     * bill detail page. Never inserts a new bill and never triggers any floating banner/notification.
     */
    fun tryEnrichExistingFromDetailScreen(
        rawText: String,
        sourceApp: String,
        occurredAt: Long = System.currentTimeMillis()
    ): Bill? {
        val settings = SnapLedgerApp.settings.current()
        if (matchIgnored(rawText, settings) != null) return null

        val db = SnapLedgerApp.db
        val detailBill = LiveScreenBillParser.parseAccessibilityBillDetail(
            text = rawText,
            sourceApp = sourceApp,
            occurredAt = occurredAt,
            ruleLookup = db::getMerchantRule
        ) ?: return null

        return BillDeduplicator.enrichExistingFromDetail(db, detailBill, db::getMerchantRule)
    }

    fun processLiveScreenText(
        context: Context,
        rawText: String,
        sourceApp: String,
        occurredAt: Long = System.currentTimeMillis(),
        allowGenericMerchant: Boolean = true,
        allowMaskedCompletion: Boolean = false
    ): Boolean {
        val settings = SnapLedgerApp.settings.current()
        val ignoredKw = matchIgnored(rawText, settings)
        if (ignoredKw != null) {
            Log.d("SnapLedgerIgnore", "Live screen ignored by keyword=$ignoredKw")
            return false
        }

        val db = SnapLedgerApp.db
        val bill = LiveScreenBillParser.parseLiveScreenBill(
            text = rawText,
            sourceApp = sourceApp,
            occurredAt = occurredAt,
            ruleLookup = db::getMerchantRule,
            allowMaskedCompletion = allowMaskedCompletion
        ) ?: return false
        val concrete = hasConcreteMerchant(bill)
        if (!concrete && !allowGenericMerchant) return false

        if (concrete || settings.apiKey.isBlank()) {
            saveImmediateAndNotify(context, db, bill)
            return true
        }
        queueForAi(context, db, rawText, BillSource.ACCESSIBILITY, sourceApp, bill.occurredAt, bill)
        return true
    }

    internal fun mergeNotificationWithForeground(notifBill: Bill, fgBill: Bill): Bill {
        val mergedCategory = when {
            !isFallbackCategory(fgBill.category) && fgBill.category != "购物" -> fgBill.category
            !isFallbackCategory(notifBill.category) && notifBill.category != "购物" -> notifBill.category
            !isFallbackCategory(fgBill.category) -> fgBill.category
            else -> notifBill.category
        }
        return notifBill.copy(
            merchant = fgBill.merchant,
            summary = fgBill.summary.ifBlank { notifBill.summary },
            category = mergedCategory,
            payMethod = notifBill.payMethod.ifBlank { fgBill.payMethod },
            source = BillSource.ACCESSIBILITY,
            rawText = fgBill.rawText.ifBlank { notifBill.rawText },
            isDraft = false,
            platformTag = fgBill.platformTag.ifBlank { notifBill.platformTag }
        )
    }

    suspend fun processNotificationText(
        context: Context,
        rawText: String,
        sourceApp: String,
        occurredAt: Long = System.currentTimeMillis()
    ): String {
        val settings = SnapLedgerApp.settings.current()
        val ignoredKw = matchIgnored(rawText, settings)
        if (ignoredKw != null) {
            Log.d("SnapLedgerIgnore", "Notification ignored by keyword=$ignoredKw")
            return "命中忽略规则「$ignoredKw」，已跳过"
        }
        if (!LocalRegexParser.looksLikeBillText(rawText, fromScreenshot = false)) {
            return "未检测到账单特征，已忽略"
        }
        val db = SnapLedgerApp.db
        val localBill = LocalRegexParser.parseNotification(rawText, sourceApp, occurredAt, db::getMerchantRule)

        // For generic payment notifications (e.g. "微信支付" / "支付宝") while the user is actively viewing
        // that payment app, do a fast Accessibility-node lookup only (~10-30ms). If nodes are hidden,
        // skip slow OCR so the floating banner still pops up instantaneously.
        if (localBill != null &&
            !hasConcreteMerchant(localBill) &&
            sourceApp in PaymentAccessibilityService.MONITORED_PACKAGES
        ) {
            when (
                val fg = PaymentAccessibilityService.enrichGenericNotificationFromForeground(
                    expectedPkg = sourceApp,
                    expectedAmountCent = localBill.amountCent,
                    expectedType = localBill.type,
                    occurredAt = localBill.occurredAt
                )
            ) {
                is ForegroundEnrichResult.Ignored -> {
                    Log.d("SnapLedgerIgnore", "Notification ignored via foreground keyword=${fg.keyword}")
                    return "命中忽略规则「${fg.keyword}」，已跳过"
                }
                is ForegroundEnrichResult.Enriched -> {
                    val enrichedBill = mergeNotificationWithForeground(localBill, fg.bill)
                    val res = saveImmediateAndNotify(context, db, enrichedBill)
                    return when (res.action) {
                        UpsertAction.INSERTED -> "已自动记账"
                        UpsertAction.ENRICHED -> "已静默补全已有账单"
                        UpsertAction.UNCHANGED -> "检测到重复账单，已自动排重"
                    }
                }
                ForegroundEnrichResult.Unavailable -> Unit
            }
        }

        if (localBill != null && (settings.apiKey.isBlank() || hasConcreteMerchant(localBill))) {
            val res = saveImmediateAndNotify(context, db, localBill)
            return when (res.action) {
                UpsertAction.INSERTED -> "已自动记账"
                UpsertAction.ENRICHED -> "已静默补全已有账单"
                UpsertAction.UNCHANGED -> "检测到重复账单，已自动排重"
            }
        }
        if (settings.apiKey.isNotBlank()) {
            val queued = queueForAi(context, db, rawText, BillSource.NOTIFICATION, sourceApp, occurredAt, localBill)
            return if (queued) "已提交 AI 精析" else "检测到重复账单，已自动排重"
        }
        return "未识别到有效金额"
    }

    internal fun processCapturedScreenText(
        context: Context,
        rawText: String,
        source: BillSource,
        occurredAt: Long = System.currentTimeMillis(),
        sourceAppHint: String = "ocr",
        fallbackSummary: String = "本地 OCR 识别",
        requireConcreteMerchant: Boolean = false
    ): Pair<Boolean, String> {
        if (rawText.isBlank()) return false to "图片未识别到文字"
        val settings = SnapLedgerApp.settings.current()
        val ignoredKw = matchIgnored(rawText, settings)
        if (ignoredKw != null) {
            Log.d("SnapLedgerIgnore", "Image ignored by keyword=$ignoredKw")
            return true to "命中忽略规则「$ignoredKw」，已跳过"
        }
        val isMaskedQrScreenshot = source == BillSource.SCREENSHOT &&
            LiveScreenBillParser.isMaskedPayeeCompletionScreen(rawText)
        if (!isMaskedQrScreenshot && !LocalRegexParser.looksLikeBillText(rawText, fromScreenshot = source == BillSource.SCREENSHOT)) {
            Log.d(
                "SnapLedgerOCR",
                "Skipped non-bill ($source/$sourceAppHint): preview=[${rawText.replace('\n', ' ').take(90)}]"
            )
            return false to "未检测到账单特征，已静默忽略"
        }

        val db = SnapLedgerApp.db
        val draftBill = LocalRegexParser.parseFallbackDraft(rawText, source, sourceAppHint, occurredAt, db::getMerchantRule)
            ?: return false to "未提取到有效金额"

        val concrete = hasConcreteMerchant(draftBill)
        if (requireConcreteMerchant && !concrete) {
            return false to "商户不明确，等待截图 OCR 补全"
        }

        if (concrete || settings.apiKey.isBlank()) {
            val cleanMerchant = if (draftBill.merchant == "待 AI 精修") {
                draftBill.payMethod.ifBlank { "截图记账" }
            } else draftBill.merchant
            val cleanSummary = if (draftBill.summary.startsWith("离线草稿")) fallbackSummary else draftBill.summary
            val finalBill = draftBill.copy(
                merchant = cleanMerchant,
                summary = cleanSummary,
                isDraft = false
            )
            val res = saveImmediateAndNotify(context, db, finalBill)
            Log.d(
                "SnapLedgerOCR",
                "Image bill parsed: amount=${finalBill.amountCent} merchant=${finalBill.merchant} -> saved=${res.bill.merchant} action=${res.action} preview=[${rawText.replace('\n', ' ').take(90)}]"
            )
            val msg = when (res.action) {
                UpsertAction.INSERTED -> "已通过本地 OCR 记账"
                UpsertAction.ENRICHED -> "已静默补全已有账单"
                UpsertAction.UNCHANGED -> "检测到同一笔账单，已自动排重"
            }
            return true to msg
        }

        val queued = queueForAi(context, db, rawText, source, sourceAppHint, occurredAt, draftBill)
        val msg = if (queued) "已提取文字并提交 AI 精析" else "检测到同一笔账单，已自动排重"
        return true to msg
    }

    suspend fun processImageUri(
        context: Context,
        uri: Uri,
        source: BillSource,
        occurredAt: Long = System.currentTimeMillis(),
        sourceAppHint: String = "ocr"
    ): String {
        val overlayZone = if (source == BillSource.SCREENSHOT) {
            BillFloatingBanner.activeOverlayZone(occurredAt)
        } else null
        val ocrText = runCatching { LocalOcrEngine.recognizeText(context, uri, overlayZone) }
            .onFailure { Log.w("SnapLedgerOCR", "ML Kit OCR failed for $uri", it) }
            .getOrNull()
            .orEmpty()
        return processCapturedScreenText(
            context = context,
            rawText = ocrText,
            source = source,
            occurredAt = occurredAt,
            sourceAppHint = sourceAppHint
        ).second
    }
}
