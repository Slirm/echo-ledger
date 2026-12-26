package com.example.snapledger.domain

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.PendingTask
import com.example.snapledger.notification.BillNotifier
import com.example.snapledger.worker.AiParseWorker

object BillPipeline {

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
        val ignoredKw = LocalRegexParser.matchIgnoreKeyword(
            rawText = rawText,
            keywords = settings.autoIgnoreKeywords,
            enabled = settings.enableAutoIgnore
        )
        if (ignoredKw != null) return null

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
        val ignoredKw = LocalRegexParser.matchIgnoreKeyword(
            rawText = rawText,
            keywords = settings.autoIgnoreKeywords,
            enabled = settings.enableAutoIgnore
        )
        if (ignoredKw != null) {
            Log.d("SnapLedgerIgnore", "Live screen ignored by keyword=$ignoredKw")
            return false
        }

        val db = SnapLedgerApp.db
        val bill = LiveScreenBillParser.parseLiveScreenBill(rawText, sourceApp, occurredAt, db::getMerchantRule)
            ?: return false
        val hasConcreteMerchant = bill.merchant.isNotBlank() &&
            bill.merchant != bill.payMethod &&
            bill.merchant != "自动记账" &&
            bill.merchant != "待 AI 精修"

        if (!hasConcreteMerchant && !allowGenericMerchant) {
            return false
        }

        if (hasConcreteMerchant || settings.apiKey.isBlank()) {
            val res = BillDeduplicator.upsert(db, bill)
            if (!res.exactDuplicate) {
                BillNotifier.showBillSaved(context, res.bill, res.merged)
            }
            return true
        }

        val draftRes = BillDeduplicator.upsert(db, bill.copy(isDraft = true))
        if (draftRes.exactDuplicate) return true
        db.enqueueTask(
            PendingTask(
                rawText = rawText,
                source = BillSource.ACCESSIBILITY,
                sourceApp = sourceApp,
                occurredAt = bill.occurredAt,
                draftBillId = draftRes.bill.id
            )
        )
        AiParseWorker.enqueue(context)
        return true
    }

    fun processNotificationText(
        context: Context,
        rawText: String,
        sourceApp: String,
        occurredAt: Long = System.currentTimeMillis()
    ): String {
        val settings = SnapLedgerApp.settings.current()
        val ignoredKw = LocalRegexParser.matchIgnoreKeyword(
            rawText = rawText,
            keywords = settings.autoIgnoreKeywords,
            enabled = settings.enableAutoIgnore
        )
        if (ignoredKw != null) {
            Log.d("SnapLedgerIgnore", "Notification ignored by keyword=$ignoredKw")
            return "命中忽略规则「$ignoredKw」，已跳过"
        }
        if (!LocalRegexParser.looksLikeBillText(rawText, fromScreenshot = false)) {
            return "未检测到账单特征，已忽略"
        }
        val db = SnapLedgerApp.db

        val localBill = LocalRegexParser.parseNotification(rawText, sourceApp, occurredAt, db::getMerchantRule)
        if (localBill != null && (settings.apiKey.isBlank() || localBill.merchant != localBill.payMethod)) {
            val res = BillDeduplicator.upsert(db, localBill)
            if (!res.exactDuplicate) {
                BillNotifier.showBillSaved(context, res.bill, res.merged)
            }
            return if (res.exactDuplicate) "检测到重复账单，已自动排重" else "已自动记账"
        }

        val draftId = localBill?.copy(isDraft = true)?.let { BillDeduplicator.upsert(db, it).bill.id }
        if (settings.apiKey.isNotBlank()) {
            db.enqueueTask(
                PendingTask(
                    rawText = rawText,
                    source = BillSource.NOTIFICATION,
                    sourceApp = sourceApp,
                    occurredAt = occurredAt,
                    draftBillId = draftId
                )
            )
            AiParseWorker.enqueue(context)
            return "已提交 AI 精析"
        } else if (localBill != null) {
            val res = BillDeduplicator.upsert(db, localBill)
            if (!res.exactDuplicate) {
                BillNotifier.showBillSaved(context, res.bill, res.merged)
            }
            return if (res.exactDuplicate) "检测到重复账单，已自动排重" else "已自动记账"
        }
        return "未识别到有效金额"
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
        if (ocrText.isBlank()) return "图片未识别到文字"
        val settings = SnapLedgerApp.settings.current()
        val ignoredKw = LocalRegexParser.matchIgnoreKeyword(
            rawText = ocrText,
            keywords = settings.autoIgnoreKeywords,
            enabled = settings.enableAutoIgnore
        )
        if (ignoredKw != null) {
            Log.d("SnapLedgerIgnore", "Image ignored by keyword=$ignoredKw")
            return "命中忽略规则「$ignoredKw」，已跳过"
        }
        if (!LocalRegexParser.looksLikeBillText(ocrText, fromScreenshot = source == BillSource.SCREENSHOT)) {
            return "未检测到账单特征，已静默忽略"
        }

        val db = SnapLedgerApp.db

        val draftBill = LocalRegexParser.parseFallbackDraft(ocrText, source, sourceAppHint, occurredAt, db::getMerchantRule)
        val hasConcreteLocalMerchant = draftBill != null &&
            draftBill.merchant.isNotBlank() &&
            draftBill.merchant != "待 AI 精修" &&
            draftBill.merchant != draftBill.payMethod

        // Pop up immediately whenever local structured parsing succeeded (or no cloud API key is configured)
        if (draftBill != null && (hasConcreteLocalMerchant || settings.apiKey.isBlank())) {
            val cleanMerchant = if (draftBill.merchant == "待 AI 精修") {
                draftBill.payMethod.ifBlank { "截图记账" }
            } else draftBill.merchant
            val cleanSummary = if (draftBill.summary.startsWith("离线草稿")) "本地 OCR 识别" else draftBill.summary
            val finalBill = draftBill.copy(
                merchant = cleanMerchant,
                summary = cleanSummary,
                isDraft = false
            )
            val res = BillDeduplicator.upsert(db, finalBill)
            Log.d(
                "SnapLedgerOCR",
                "Image bill parsed: amount=${finalBill.amountCent} merchant=${finalBill.merchant} -> saved=${res.bill.merchant} merged=${res.merged} exactDup=${res.exactDuplicate}"
            )
            if (!res.exactDuplicate) {
                BillNotifier.showBillSaved(context, res.bill, res.merged)
            }
            return if (res.exactDuplicate) "检测到同一笔账单，已自动排重" else "已通过本地 OCR 记账"
        }

        if (settings.apiKey.isBlank()) {
            return "未配置 API Key 且本地正则未提取到金额"
        }

        val draftId = draftBill?.let {
            val res = BillDeduplicator.upsert(db, it)
            if (res.exactDuplicate) return "检测到同一笔账单，已自动排重"
            res.bill.id
        }

        db.enqueueTask(
            PendingTask(
                rawText = ocrText,
                source = source,
                sourceApp = sourceAppHint,
                occurredAt = draftBill?.occurredAt ?: occurredAt,
                draftBillId = draftId
            )
        )
        AiParseWorker.enqueue(context)
        return "已提取文字并提交 AI 精析"
    }
}
