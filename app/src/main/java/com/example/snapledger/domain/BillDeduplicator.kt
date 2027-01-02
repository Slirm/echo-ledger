package com.example.snapledger.domain

import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.LedgerDb
import com.example.snapledger.data.isFallbackCategory
import kotlin.math.abs

enum class UpsertAction {
    INSERTED,
    ENRICHED,
    UNCHANGED
}

data class UpsertResult(
    val bill: Bill,
    val merged: Boolean,
    val exactDuplicate: Boolean = false,
    val action: UpsertAction = when {
        !merged -> UpsertAction.INSERTED
        exactDuplicate -> UpsertAction.UNCHANGED
        else -> UpsertAction.ENRICHED
    }
)

object BillDeduplicator {
    const val DEDUP_WINDOW_MS = 60_000L
    const val AUTO_CROSS_SOURCE_WINDOW_MS = 20_000L
    const val A11Y_SAME_SOURCE_WINDOW_MS = 15_000L
    const val DETAIL_ENRICH_WINDOW_MS = 180_000L

    /**
     * Pure merge decision:
     * - Exact same transaction/order ID with same bill type -> always deduplicate (even across days).
     *   Different type (e.g. full REFUND sharing original order ID) is kept separate.
     * - Screenshot / Share within ±60s of same amount & type -> merge unless both carry distinct concrete merchants.
     * - Accessibility + Accessibility within ±15s -> merge when merchant matches or either side is generic.
     * - Auto cross-source (Notification + Accessibility) within ±20s -> merge richer fields.
     * - Two distinct live Notifications (>3s apart, no matching txId) -> keep both.
     */
    fun mergeIfDuplicate(incoming: Bill, recentCandidates: List<Bill>): Bill? {
        val incomingTxId = LocalRegexParser.extractTransactionId(incoming.rawText)

        val target = recentCandidates.firstOrNull { existing ->
            val existingTxId = LocalRegexParser.extractTransactionId(existing.rawText)
            if (incomingTxId != null && existingTxId != null) {
                return@firstOrNull existing.type == incoming.type && incomingTxId == existingTxId
            }
            if (incomingTxId != null && existing.type == incoming.type && existing.rawText.contains(incomingTxId)) {
                return@firstOrNull true
            }
            val deltaMs = abs(existing.occurredAt - incoming.occurredAt)
            val eitherIsImageCapture = incoming.source == BillSource.SCREENSHOT ||
                incoming.source == BillSource.SHARE ||
                existing.source == BillSource.SCREENSHOT ||
                existing.source == BillSource.SHARE
            if (eitherIsImageCapture) {
                if (deltaMs > DEDUP_WINDOW_MS) return@firstOrNull false
                if (areClearlyDifferentConcreteMerchants(existing, incoming)) return@firstOrNull false
                return@firstOrNull true
            }
            if (existing.isDraft) {
                return@firstOrNull deltaMs <= DEDUP_WINDOW_MS
            }
            if (incoming.source == BillSource.ACCESSIBILITY && existing.source == BillSource.ACCESSIBILITY) {
                val sameOrGenericMerchant = incoming.merchant == existing.merchant ||
                    !isConcreteMerchant(incoming.merchant, incoming.payMethod) ||
                    !isConcreteMerchant(existing.merchant, existing.payMethod)
                return@firstOrNull sameOrGenericMerchant && deltaMs <= A11Y_SAME_SOURCE_WINDOW_MS
            }
            val sameNotificationChannel = existing.source == incoming.source &&
                existing.sourceApp == incoming.sourceApp
            if (sameNotificationChannel) {
                deltaMs <= 3_000L
            } else {
                deltaMs <= AUTO_CROSS_SOURCE_WINDOW_MS
            }
        } ?: return null

        return mergePair(target, incoming)
    }

    private fun areClearlyDifferentConcreteMerchants(first: Bill, second: Bill): Boolean {
        if (merchantSpecificity(first.merchant, first.payMethod) < 2 ||
            merchantSpecificity(second.merchant, second.payMethod) < 2
        ) {
            return false
        }
        val a = LocalRegexParser.stripTrailingAmountFromMerchant(first.merchant).trim()
        val b = LocalRegexParser.stripTrailingAmountFromMerchant(second.merchant).trim()
        if (a.isEmpty() || b.isEmpty()) return false
        return a != b && !a.contains(b, ignoreCase = true) && !b.contains(a, ignoreCase = true)
    }

    private fun mergePair(target: Bill, incoming: Bill): Bill {
        val targetSpec = merchantSpecificity(target.merchant, target.payMethod)
        val incomingSpec = merchantSpecificity(incoming.merchant, incoming.payMethod)
        val incomingMoreSpecific = incomingSpec > targetSpec
        val incomingCleansPollutedMerchant =
            LocalRegexParser.hasPollutedTrailingAmount(target.merchant) &&
                !LocalRegexParser.hasPollutedTrailingAmount(incoming.merchant) &&
                incomingSpec >= targetSpec &&
                incomingSpec > 0
        val incomingStrictlyRicher = incoming.source.richness > target.source.richness || target.isDraft
        val incomingUpgradesSameRichness = incoming.source.richness == target.source.richness &&
            incomingSpec > 0 &&
            (targetSpec == 0 ||
                incomingMoreSpecific ||
                incomingCleansPollutedMerchant ||
                (incomingSpec == targetSpec &&
                    incoming.merchant.length > target.merchant.length &&
                    incoming.merchant.startsWith(target.merchant)))
        val preferIncoming = incomingStrictlyRicher || incomingUpgradesSameRichness
        val preferDetailFields = preferIncoming || incomingMoreSpecific || incomingCleansPollutedMerchant

        val mergedMerchant = when {
            incomingMoreSpecific || incomingCleansPollutedMerchant -> incoming.merchant
            preferIncoming && incomingSpec >= targetSpec && incomingSpec > 0 -> incoming.merchant
            incomingSpec == targetSpec && incomingSpec > 0 &&
                incoming.merchant.length > target.merchant.length &&
                incoming.merchant.startsWith(target.merchant) -> incoming.merchant
            targetSpec > 0 -> target.merchant
            incoming.merchant.isNotBlank() -> incoming.merchant
            else -> target.merchant
        }
        val mergedSummary = when {
            preferDetailFields && isConcreteSummary(incoming.summary) && !incoming.isDraft ->
                if (isRedundantSummaryForMerchant(mergedMerchant, incoming.summary)) ""
                else incoming.summary
            isConcreteSummary(target.summary) ->
                if (isRedundantSummaryForMerchant(mergedMerchant, target.summary)) ""
                else target.summary
            incoming.summary.isNotBlank() && isConcreteSummary(incoming.summary) ->
                if (isRedundantSummaryForMerchant(mergedMerchant, incoming.summary)) ""
                else incoming.summary
            else -> ""
        }
        val mergedCategory = when {
            preferIncoming && !isFallbackCategory(incoming.category) -> incoming.category
            incomingMoreSpecific && (isFallbackCategory(target.category) || target.category == "购物") &&
                !isFallbackCategory(incoming.category) -> incoming.category
            !isFallbackCategory(target.category) -> target.category
            else -> incoming.category
        }
        val mergedPayMethod = mergePayMethod(target.payMethod, incoming.payMethod)
        val mergedSource = if (incoming.source.richness >= target.source.richness) incoming.source else target.source
        val preferIncomingTime = preferIncoming ||
            (incomingMoreSpecific && LocalRegexParser.extractTransactionId(incoming.rawText) != null)

        val mergedPlatformTag = target.platformTag.ifBlank { incoming.platformTag }

        return target.copy(
            merchant = mergedMerchant,
            summary = mergedSummary,
            category = mergedCategory,
            payMethod = mergedPayMethod,
            source = mergedSource,
            occurredAt = if (preferIncomingTime) incoming.occurredAt else target.occurredAt,
            rawText = if (preferDetailFields && incoming.rawText.isNotBlank()) incoming.rawText else target.rawText,
            isDraft = target.isDraft && incoming.isDraft,
            platformTag = mergedPlatformTag
        )
    }

    internal fun merchantSpecificity(merchant: String, payMethod: String): Int = when {
        LocalRegexParser.isGenericPaymentTitle(merchant, payMethod) -> 0
        LocalRegexParser.normalizePlatformName(merchant) != null -> 1
        else -> 2
    }

    private fun isConcreteMerchant(merchant: String, payMethod: String): Boolean =
        merchantSpecificity(merchant, payMethod) > 0

    private fun isRedundantSummaryForMerchant(merchant: String, summary: String): Boolean {
        val s = summary.trim()
        if (s.isEmpty() || !isConcreteSummary(s)) return true
        val clean = LocalRegexParser.stripLeadingPlatformPrefix(merchant).trim()
        return clean.length >= 2 && s.contains(clean, ignoreCase = true)
    }

    private fun isConcreteSummary(summary: String): Boolean =
        !LocalRegexParser.isNoiseSummary(summary)

    /**
     * Pure target selection for silent detail-page enrichment (never creates a new bill):
     * - Requires detailBill to have a strictly more specific merchant than the existing record.
     * - Never overwrites MANUAL bills or records with a different transaction ID.
     * - Prefers exact transaction ID match; otherwise requires an unambiguous single match
     *   within ±3 minutes of the detail bill's actual payment timestamp.
     */
    fun selectEnrichableTarget(detailBill: Bill, candidates: List<Bill>): Bill? {
        val detailSpec = merchantSpecificity(detailBill.merchant, detailBill.payMethod)
        if (detailSpec <= 0) return null

        val detailTxId = LocalRegexParser.extractTransactionId(detailBill.rawText)
        val detailHasPollutedAmount = LocalRegexParser.hasPollutedTrailingAmount(detailBill.merchant)
        val eligible = candidates.filter { existing ->
            if (existing.source == BillSource.MANUAL) return@filter false
            if (existing.amountCent != detailBill.amountCent || existing.type != detailBill.type) return@filter false
            val existingTxId = LocalRegexParser.extractTransactionId(existing.rawText)
            if (detailTxId != null && existingTxId != null && detailTxId != existingTxId) return@filter false
            val existingSpec = merchantSpecificity(existing.merchant, existing.payMethod)
            val cleansPolluted = !detailHasPollutedAmount &&
                LocalRegexParser.hasPollutedTrailingAmount(existing.merchant) &&
                detailSpec >= existingSpec
            existingSpec < detailSpec || cleansPolluted
        }
        if (eligible.isEmpty()) return null

        if (detailTxId != null) {
            val byTx = eligible.filter { it.rawText.contains(detailTxId) }
            if (byTx.size == 1) return byTx.first()
        }

        val inWindow = eligible.filter {
            abs(it.occurredAt - detailBill.occurredAt) <= DETAIL_ENRICH_WINDOW_MS
        }
        return inWindow.singleOrNull()
    }

    fun buildEnrichedBill(
        target: Bill,
        detailBill: Bill,
        ruleLookup: (String) -> String? = { null }
    ): Bill {
        val mergedSummary = when {
            isRedundantSummaryForMerchant(detailBill.merchant, target.summary) -> ""
            isConcreteSummary(detailBill.summary) && !isConcreteSummary(target.summary) ->
                if (isRedundantSummaryForMerchant(detailBill.merchant, detailBill.summary)) ""
                else detailBill.summary
            !isConcreteSummary(target.summary) -> ""
            else -> target.summary
        }
        val ruleCat = ruleLookup(detailBill.merchant)?.takeIf { it.isNotBlank() }
        val mergedCategory = when {
            ruleCat != null -> ruleCat
            (isFallbackCategory(target.category) || target.category == "购物") &&
                !isFallbackCategory(detailBill.category) -> detailBill.category
            else -> target.category
        }
        return target.copy(
            merchant = detailBill.merchant,
            summary = mergedSummary,
            category = mergedCategory,
            payMethod = mergePayMethod(target.payMethod, detailBill.payMethod),
            occurredAt = detailBill.occurredAt,
            rawText = detailBill.rawText.ifBlank { target.rawText },
            isDraft = false,
            platformTag = target.platformTag.ifBlank { detailBill.platformTag }
        )
    }

    @Synchronized
    fun enrichExistingFromDetail(
        db: LedgerDb,
        detailBill: Bill,
        ruleLookup: (String) -> String? = db::getMerchantRule
    ): Bill? {
        if (merchantSpecificity(detailBill.merchant, detailBill.payMethod) <= 0) return null

        val detailTxId = LocalRegexParser.extractTransactionId(detailBill.rawText)
        val candidates = buildList {
            if (detailTxId != null) {
                addAll(db.findByTxId(detailTxId, amountCent = detailBill.amountCent, type = detailBill.type))
            }
            val recent = db.findRecentByAmountAndType(
                amountCent = detailBill.amountCent,
                type = detailBill.type,
                fromMillis = detailBill.occurredAt - DETAIL_ENRICH_WINDOW_MS,
                toMillis = detailBill.occurredAt + DETAIL_ENRICH_WINDOW_MS
            )
            for (r in recent) {
                if (none { it.id == r.id }) add(r)
            }
        }

        val target = selectEnrichableTarget(detailBill, candidates) ?: return null
        val updated = buildEnrichedBill(target, detailBill, ruleLookup)
        if (updated == target) return null
        db.updateBill(updated)
        return updated
    }

    @Synchronized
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
                    isDraft = false,
                    platformTag = draft.platformTag.ifBlank { incoming.platformTag }
                )
                val wasDraft = draft.isDraft
                db.updateBill(updated)
                val action = when {
                    wasDraft -> UpsertAction.INSERTED
                    updated.merchant == draft.merchant &&
                        updated.category == draft.category &&
                        updated.payMethod == draft.payMethod &&
                        updated.amountCent == draft.amountCent -> UpsertAction.UNCHANGED
                    else -> UpsertAction.ENRICHED
                }
                return UpsertResult(updated, merged = true, exactDuplicate = action == UpsertAction.UNCHANGED, action = action)
            }
        }

        // 1. Global indexed transaction ID check across same type & amount (keeps full refunds distinct from expenses)
        val incomingTxId = LocalRegexParser.extractTransactionId(incoming.rawText)
        if (incomingTxId != null) {
            val existingByTx = db.findByTxId(
                incomingTxId,
                amountCent = incoming.amountCent,
                type = incoming.type
            ).firstOrNull()
            if (existingByTx != null) {
                val merged = mergePair(existingByTx, incoming)
                val unchanged = merged.merchant == existingByTx.merchant &&
                    merged.category == existingByTx.category &&
                    merged.payMethod == existingByTx.payMethod &&
                    merged.amountCent == existingByTx.amountCent &&
                    !existingByTx.isDraft
                db.updateBill(merged)
                return UpsertResult(
                    merged,
                    merged = true,
                    exactDuplicate = unchanged,
                    action = if (unchanged) UpsertAction.UNCHANGED else UpsertAction.ENRICHED
                )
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
                merged.payMethod == existing.payMethod &&
                !existing.isDraft
            db.updateBill(merged)
            UpsertResult(
                merged,
                merged = true,
                exactDuplicate = unchanged,
                action = if (unchanged) UpsertAction.UNCHANGED else UpsertAction.ENRICHED
            )
        } else {
            val id = db.insertBill(incoming)
            UpsertResult(incoming.copy(id = id), merged = false, exactDuplicate = false, action = UpsertAction.INSERTED)
        }
    }

    internal fun mergePayMethod(first: String, second: String): String {
        val a = first.trim()
        val b = second.trim()
        if (a.isEmpty() || a == "银行卡/其他") return b
        if (b.isEmpty() || b == "银行卡/其他") return a
        if (a == b || a.contains(b)) return a
        if (b.contains(a)) return b
        return "$a($b)"
    }
}
