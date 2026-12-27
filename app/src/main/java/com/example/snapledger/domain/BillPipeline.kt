package com.example.snapledger.domain

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.data.AppSettings
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.LedgerDb
import com.example.snapledger.data.PendingTask
import com.example.snapledger.notification.BillNotifier
import com.example.snapledger.worker.AiParseWorker

import kotlin.math.abs

object BillPipeline {

    @Volatile
    private var lastInstantScreenshotTriggerMs: Long = 0L

    @Volatile
    private var lastInstantScreenshotSuccessMs: Long = 0L

    fun markInstantScreenshotStarted(triggerAtMs: Long) {
        lastInstantScreenshotTriggerMs = triggerAtMs
    }

    fun markInstantScreenshotSucceeded(triggerAtMs: Long) {
        if (triggerAtMs >= lastInstantScreenshotTriggerMs) {
            lastInstantScreenshotSuccessMs = triggerAtMs
        }
    }

    fun wasInstantScreenshotAlreadyHandled(dateAddedSec: Long): Boolean {
        val triggerMs = lastInstantScreenshotTriggerMs
        val successMs = lastInstantScreenshotSuccessMs
        if (triggerMs <= 0L || successMs < triggerMs) return false
        return abs(dateAddedSec * 1000L - triggerMs) <= 2_000L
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
        if (!res.exactDuplicate) {
            BillNotifier.showBillSaved(context, res.bill, res.merged)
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
            if (res.exactDuplicate) return false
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
        allowGenericMerchant: Boolean = true
    ): Boolean {
        val settings = SnapLedgerApp.settings.current()
        val ignoredKw = matchIgnored(rawText, settings)
        if (ignoredKw != null) {
            Log.d("SnapLedgerIgnore", "Live screen ignored by keyword=$ignoredKw")
            return false
        }

        val db = SnapLedgerApp.db
        val bill = LiveScreenBillParser.parseLiveScreenBill(rawText, sourceApp, occurredAt, db::getMerchantRule)
            ?: return false
        val concrete = hasConcreteMerchant(bill)
        if (!concrete && !allowGenericMerchant) return false

        if (concrete || settings.apiKey.isBlank()) {
            saveImmediateAndNotify(context, db, bill)
            return true
        }
        queueForAi(context, db, rawText, BillSource.ACCESSIBILITY, sourceApp, bill.occurredAt, bill)
        return true
    }

    fun processNotificationText(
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

        if (localBill != null && (settings.apiKey.isBlank() || hasConcreteMerchant(localBill))) {
            val res = saveImmediateAndNotify(context, db, localBill)
            return if (res.exactDuplicate) "检测到重复账单，已自动排重" else "已自动记账"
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
        if (!LocalRegexParser.looksLikeBillText(rawText, fromScreenshot = source == BillSource.SCREENSHOT)) {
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
                "Image bill parsed: amount=${finalBill.amountCent} merchant=${finalBill.merchant} -> saved=${res.bill.merchant} merged=${res.merged} exactDup=${res.exactDuplicate}"
            )
            val msg = if (res.exactDuplicate) "检测到同一笔账单，已自动排重" else "已通过本地 OCR 记账"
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
        val ocrText = runCatching { LocalOcrEngine.recognizeText(context, uri) }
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
