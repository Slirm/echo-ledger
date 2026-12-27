package com.example.snapledger.domain

import android.content.Context
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.BillType
import com.example.snapledger.data.DailySubMode
import com.example.snapledger.data.RecurringBill
import com.example.snapledger.data.RecurringCycle
import com.example.snapledger.data.RecurringEndMode
import com.example.snapledger.notification.BillNotifier
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

object RecurringBillRunner {

    private const val MAX_LOOKBACK_DAYS = 90L

    /**
     * Pure schedule evaluator: returns all due dates in `[startDate .. min(today, endDate)]`
     * strictly after `lastAppliedDate` (never backfilling dates prior to `startDate`).
     */
    fun computeDueDates(
        rule: RecurringBill,
        today: LocalDate,
        existingDatesForRule: Set<LocalDate> = emptySet()
    ): List<LocalDate> {
        if (!rule.enabled || rule.amountCent <= 0L) return emptyList()

        val start = rule.startDate
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: today

        val lastDone: LocalDate? = rule.lastAppliedDate
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: rule.lastAppliedMonth
                .takeIf { it.isNotBlank() }
                ?.let { ymStr ->
                    runCatching {
                        val ym = YearMonth.parse(ymStr)
                        ym.atDay(rule.dayOfMonth.coerceIn(1, ym.lengthOfMonth()))
                    }.getOrNull()
                }

        val rawLower = if (lastDone != null) maxOf(start, lastDone.plusDays(1)) else start
        val lowerBound = maxOf(rawLower, today.minusDays(MAX_LOOKBACK_DAYS))

        val upperBound = if (rule.endMode == RecurringEndMode.ON_DATE && rule.endDate.isNotBlank()) {
            val end = runCatching { LocalDate.parse(rule.endDate) }.getOrNull()
            if (end != null) minOf(today, end) else today
        } else {
            today
        }

        if (lowerBound.isAfter(upperBound)) return emptyList()

        val due = mutableListOf<LocalDate>()
        var cursor = lowerBound
        while (!cursor.isAfter(upperBound)) {
            if (cursor !in existingDatesForRule && matchesSchedule(rule, cursor)) {
                due.add(cursor)
            }
            cursor = cursor.plusDays(1)
        }
        return due
    }

    fun matchesSchedule(rule: RecurringBill, date: LocalDate): Boolean = when (rule.cycle) {
        RecurringCycle.DAILY -> when (rule.dailyMode) {
            DailySubMode.EVERY_DAY -> true
            DailySubMode.WEEKDAYS -> date.dayOfWeek.value in 1..5
        }
        RecurringCycle.WEEKLY -> date.dayOfWeek.value == rule.dayOfWeek.coerceIn(1, 7)
        RecurringCycle.MONTHLY -> {
            val targetDay = rule.dayOfMonth.coerceIn(1, 31).coerceAtMost(date.lengthOfMonth())
            date.dayOfMonth == targetDay
        }
    }

    /**
     * Evaluates all enabled recurring rules and inserts due bills up to [today].
     * Respects each rule's [RecurringBill.startDate] and [RecurringBill.endMode].
     */
    @Synchronized
    fun runDue(context: Context, today: LocalDate = LocalDate.now()): Int {
        val settings = SnapLedgerApp.settings.current()
        if (settings.recurringBills.none { it.enabled }) return 0

        val zone = ZoneId.systemDefault()
        val nowMillis = System.currentTimeMillis()
        // Query SQLite directly so background WorkManager runs stay accurate even before UI flows warm up
        val existingByRuleTag: Map<String, Set<LocalDate>> = SnapLedgerApp.db.getAllBills()
            .asSequence()
            .filter { it.sourceApp.startsWith("recurring_") }
            .groupBy(
                keySelector = { it.sourceApp },
                valueTransform = { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }
            )
            .mapValues { (_, dates) -> dates.toSet() }

        var inserted = 0
        var settingsChanged = false
        var latestSavedBill: Bill? = null

        val updatedRules = settings.recurringBills.map { rawRule ->
            if (!rawRule.enabled || rawRule.amountCent <= 0L) {
                return@map rawRule
            }
            val rule = if (rawRule.startDate.isBlank()) {
                settingsChanged = true
                rawRule.copy(startDate = today.toString())
            } else {
                rawRule
            }

            val ruleTag = "recurring_${rule.id}"
            val alreadyRecordedDates = existingByRuleTag[ruleTag].orEmpty()
            val dueDates = computeDueDates(rule, today, alreadyRecordedDates)
            if (dueDates.isEmpty()) {
                return@map rule
            }

            val displayMerchant = rule.displayTitle()
            val scheduleSummary = "${rule.cycleSummaryText()} · 定时记账"
            val budgetFlag = if (rule.type == BillType.EXPENSE) rule.includeInBudget else true

            for (dueDate in dueDates) {
                val dueMillis = if (dueDate == today) {
                    nowMillis
                } else {
                    dueDate.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
                }
                val bill = Bill(
                    type = rule.type,
                    amountCent = rule.amountCent,
                    merchant = displayMerchant,
                    summary = scheduleSummary,
                    category = rule.category,
                    payMethod = rule.payMethod,
                    source = BillSource.MANUAL,
                    sourceApp = ruleTag,
                    occurredAt = dueMillis,
                    includeInBudget = budgetFlag
                )
                val newId = SnapLedgerApp.db.insertBill(bill)
                latestSavedBill = bill.copy(id = newId)
                inserted++
            }

            settingsChanged = true
            val lastDate = dueDates.last()
            rule.copy(
                lastAppliedDate = lastDate.toString(),
                lastAppliedMonth = YearMonth.from(lastDate).toString()
            )
        }

        if (settingsChanged) {
            SnapLedgerApp.settings.save(settings.copy(recurringBills = updatedRules))
        }
        latestSavedBill?.let { BillNotifier.showBillSaved(context, it, merged = false) }
        return inserted
    }
}
