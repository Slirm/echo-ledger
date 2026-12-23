package com.example.snapledger.domain

import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.LedgerDb
import kotlin.math.abs

data class UpsertResult(
    val bill: Bill,
    val merged: Boolean,
    val exactDuplicate: Boolean = false
)

object BillDeduplicator {
    const val DEDUP_WINDOW_MS = 120_000L

    /**
     * Pure merge decision:
     * - Exact same transaction/order ID -> always deduplicate (even across days or repeat screenshots).
     * - Screenshot / Share within ±120s of same amount & type -> deduplicate (prevents double-recording repeat screenshots).
     * - Cross-source (Notification + Screenshot) within ±120s -> merge richer fields.
     * - Two distinct live Notifications (>3s apart, no matching txId) -> keep both (e.g. buying two coffees back-to-back).
     */
    fun mergeIfDuplicate(incoming: Bill, recentCandidates: List<Bill>): Bill? {
        val incomingTxId = LocalRegexParser.extractTransactionId(incoming.rawText)

        val target = recentCandidates.firstOrNull { existing ->
            val existingTxId = LocalRegexParser.extractTransactionId(existing.rawText)
            if (incomingTxId != null && existingTxId != null) {
                return@firstOrNull incomingTxId == existingTxId
            }
            if (incomingTxId != null && existing.rawText.contains(incomingTxId)) {
                return@firstOrNull true
            }
            val eitherIsImageCapture = incoming.source == BillSource.SCREENSHOT ||
                incoming.source == BillSource.SHARE ||
                existing.source == BillSource.SCREENSHOT ||
                existing.source == BillSource.SHARE
            if (eitherIsImageCapture || existing.isDraft) {
                return@firstOrNull true
            }
            if (incoming.source == BillSource.ACCESSIBILITY && existing.source == BillSource.ACCESSIBILITY) {
                val sameOrGenericMerchant = incoming.merchant == existing.merchant ||
                    !isConcreteMerchant(incoming.merchant, incoming.payMethod) ||
                    !isConcreteMerchant(existing.merchant, existing.payMethod)
                return@firstOrNull sameOrGenericMerchant && abs(existing.occurredAt - incoming.occurredAt) <= 25_000L
            }
            val sameNotificationChannel = existing.source == incoming.source &&
                existing.sourceApp == incoming.sourceApp
            if (sameNotificationChannel) {
                abs(existing.occurredAt - incoming.occurredAt) <= 3_000L
            } else {
                true
            }
        } ?: return null

        return mergePair(target, incoming)
    }

    private fun mergePair(target: Bill, incoming: Bill): Bill {
        val incomingStrictlyRicher = incoming.source.richness > target.source.richness || target.isDraft
        val incomingUpgradesSameRichness = incoming.source.richness == target.source.richness &&
            isConcreteMerchant(incoming.merchant, incoming.payMethod) &&
            (!isConcreteMerchant(target.merchant, target.payMethod) ||
                (incoming.merchant.length > target.merchant.length && incoming.merchant.contains(target.merchant)))
        val preferIncoming = incomingStrictlyRicher || incomingUpgradesSameRichness

        val mergedMerchant = when {
            preferIncoming && isConcreteMerchant(incoming.merchant, incoming.payMethod) -> incoming.merchant
            isConcreteMerchant(target.merchant, target.payMethod) -> target.merchant
            incoming.merchant.isNotBlank() -> incoming.merchant
            else -> target.merchant
        }
        val mergedSummary = when {
            preferIncoming && isConcreteSummary(incoming.summary) && !incoming.isDraft -> incoming.summary
            isConcreteSummary(target.summary) -> target.summary
            incoming.summary.isNotBlank() -> incoming.summary
            else -> target.summary
        }
        val mergedCategory = when {
            preferIncoming && incoming.category != "其他" -> incoming.category
            target.category != "其他" -> target.category
            else -> incoming.category
        }
        val mergedPayMethod = mergePayMethod(target.payMethod, incoming.payMethod)
        val mergedSource = if (incoming.source.richness >= target.source.richness) incoming.source else target.source

        return target.copy(
            merchant = mergedMerchant,
            summary = mergedSummary,
            category = mergedCategory,
            payMethod = mergedPayMethod,
            source = mergedSource,
            occurredAt = if (preferIncoming) incoming.occurredAt else target.occurredAt,
            rawText = if (preferIncoming && incoming.rawText.isNotBlank()) incoming.rawText else target.rawText,
            isDraft = target.isDraft && incoming.isDraft
        )
    }

    private fun isConcreteMerchant(merchant: String, payMethod: String): Boolean =
        merchant.isNotBlank() && merchant != "未知商户" && merchant != "待 AI 精修" && merchant != payMethod

    private fun isConcreteSummary(summary: String): Boolean =
        summary.isNotBlank() && summary != "本地 OCR 识别" && !summary.startsWith("离线草稿")

    fun upsert(db: LedgerDb, incoming: Bill, replaceDraftId: Long? = null): UpsertResult {
        if (replaceDraftId != null) {
            val draft = db.getBill(replaceDraftId)
            if (draft != null) {
                val updated = draft.copy(
                    type = incoming.type,
                    amountCent = incoming.amountCent,
                    merchant = incoming.merchant,
                    summary = incoming.summary,
                    category = incoming.category,
                    payMethod = mergePayMethod(draft.payMethod, incoming.payMethod),
                    source = incoming.source,
                    occurredAt = incoming.occurredAt,
                    rawText = incoming.rawText.ifBlank { draft.rawText },
                    isDraft = false
                )
                db.updateBill(updated)
                return UpsertResult(updated, merged = true)
            }
        }

        // 1. Global transaction ID check across all bills (catches repeat screenshots across any time span)
        val incomingTxId = LocalRegexParser.extractTransactionId(incoming.rawText)
        if (incomingTxId != null) {
            val existingByTx = db.billsFlow.value.firstOrNull {
                it.amountCent == incoming.amountCent && it.rawText.contains(incomingTxId)
            }
            if (existingByTx != null) {
                val merged = mergePair(existingByTx, incoming)
                val unchanged = merged.merchant == existingByTx.merchant &&
                    merged.category == existingByTx.category &&
                    merged.amountCent == existingByTx.amountCent &&
                    !existingByTx.isDraft
                db.updateBill(merged)
                return UpsertResult(merged, merged = true, exactDuplicate = unchanged)
            }
        }

        // 2. Time-window ±120s check
        val candidates = db.findRecentByAmountAndType(
            amountCent = incoming.amountCent,
            type = incoming.type,
            fromMillis = incoming.occurredAt - DEDUP_WINDOW_MS,
            toMillis = incoming.occurredAt + DEDUP_WINDOW_MS
        )
        val merged = mergeIfDuplicate(incoming, candidates)
        return if (merged != null) {
            val existing = candidates.firstOrNull { it.id == merged.id }
            val unchanged = existing != null &&
                merged.merchant == existing.merchant &&
                merged.category == existing.category &&
                !existing.isDraft
            db.updateBill(merged)
            UpsertResult(merged, merged = true, exactDuplicate = unchanged)
        } else {
            val id = db.insertBill(incoming)
            UpsertResult(incoming.copy(id = id), merged = false)
        }
    }

    private fun mergePayMethod(first: String, second: String): String {
        val a = first.trim()
        val b = second.trim()
        if (a.isEmpty() || a == "银行卡/其他") return b
        if (b.isEmpty() || b == "银行卡/其他") return a
        if (a == b || a.contains(b)) return a
        if (b.contains(a)) return b
        return "$a($b)"
    }
}
