package com.example.snapledger.domain

import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIMELINE_DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM月dd日 E")
private val TIMELINE_DAY_WITH_YEAR_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年MM月dd日 E")

sealed interface BillListRow {
    data class DayHeader(val dayKey: String, val label: String, val dayExpenseCent: Long) : BillListRow
    data class BillItem(val bill: Bill, val isFirstInDay: Boolean, val isLastInDay: Boolean) : BillListRow
}

data class CategoryStat(
    val category: String,
    val totalCent: Long,
    val count: Int,
    val ratio: Float
)

data class BarBucket(
    val label: String,
    val amountCent: Long
)

data class PeriodExpenseSummary(
    val totalExpenseCent: Long,
    val totalIncomeCent: Long,
    val expenseCount: Int,
    val largestCent: Long,
    val avgPerActiveDayCent: Long,
    val trendAvgRefCent: Long,
    val trendTotalSlots: Int,
    val stats: List<CategoryStat>,
    val trendBuckets: List<BarBucket>
)

fun buildBillTimelineRows(bills: List<Bill>, zone: ZoneId): List<BillListRow> {
    val currentYear = LocalDate.now(zone).year
    val grouped = bills
        .sortedByDescending { it.occurredAt }
        .groupBy { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }
    return buildList {
        for ((date, list) in grouped) {
            val dayExp = list.filter { it.type == BillType.EXPENSE }.sumOf { it.amountCent }
            val dayRef = list.filter { it.type == BillType.REFUND }.sumOf { it.amountCent }
            val dayExpense = (dayExp - dayRef).coerceAtLeast(0L)
            val fmt = if (date.year == currentYear) TIMELINE_DAY_FMT else TIMELINE_DAY_WITH_YEAR_FMT
            add(BillListRow.DayHeader(date.toString(), date.format(fmt), dayExpense))
            list.forEachIndexed { idx, bill ->
                add(
                    BillListRow.BillItem(
                        bill = bill,
                        isFirstInDay = idx == 0,
                        isLastInDay = idx == list.lastIndex
                    )
                )
            }
        }
    }
}

fun computeHomeMonthRange(
    earliestBillMonth: YearMonth?,
    currentMonth: YearMonth,
    minLookbackMonths: Long = 0L,
    maxLookbackMonths: Long = 120L
): List<YearMonth> {
    val defaultEarliest = currentMonth.minusMonths(minLookbackMonths)
    val floorMonth = currentMonth.minusMonths(maxLookbackMonths)
    val candidate = if (earliestBillMonth != null && earliestBillMonth.isBefore(defaultEarliest)) {
        earliestBillMonth
    } else defaultEarliest
    val start = when {
        candidate.isBefore(floorMonth) -> floorMonth
        candidate.isAfter(currentMonth) -> currentMonth
        else -> candidate
    }
    return buildList {
        var cursor = start
        while (!cursor.isAfter(currentMonth)) {
            add(cursor)
            cursor = cursor.plusMonths(1)
        }
    }
}

fun computePeriodExpenseSummary(
    periodBills: List<Bill>,
    periodMode: Int,
    zone: ZoneId,
    selectedMonth: YearMonth? = null,
    today: LocalDate = LocalDate.now(zone)
): PeriodExpenseSummary {
    val expenses = periodBills.filter { it.type == BillType.EXPENSE }
    val refunds = periodBills.filter { it.type == BillType.REFUND }
    val expAndRef = periodBills.filter { it.type == BillType.EXPENSE || it.type == BillType.REFUND }

    val totalExpenseCent = (expenses.sumOf { it.amountCent } - refunds.sumOf { it.amountCent }).coerceAtLeast(0L)
    val totalIncomeCent = periodBills.filter { it.type == BillType.INCOME }.sumOf { it.amountCent }
    val largestCent = if (totalExpenseCent == 0L) 0L else expenses.maxOfOrNull { it.amountCent } ?: 0L
    val activeDays = expenses
        .map { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }
        .distinct()
        .size
        .coerceAtLeast(1)
    val avgPerActiveDayCent = if (totalExpenseCent == 0L) 0L else totalExpenseCent / activeDays

    val rawStats = expAndRef.groupBy { it.category }
        .mapNotNull { (cat, list) ->
            val catExp = list.filter { it.type == BillType.EXPENSE }.sumOf { it.amountCent }
            val catRef = list.filter { it.type == BillType.REFUND }.sumOf { it.amountCent }
            val net = (catExp - catRef).coerceAtLeast(0L)
            if (net <= 0L) null else Triple(cat, net, list.count { it.type == BillType.EXPENSE })
        }
        .sortedByDescending { it.second }
    val sliceDenominator = rawStats.sumOf { it.second }
    val stats = rawStats.map { (cat, net, count) ->
        CategoryStat(
            category = cat,
            totalCent = net,
            count = count,
            ratio = if (sliceDenominator > 0L) net.toFloat() / sliceDenominator.toFloat() else 0f
        )
    }

    val trendBuckets: List<BarBucket>
    val trendAvgRefCent: Long
    val trendTotalSlots: Int
    if (periodMode == 1) {
        val byMonth = expAndRef.groupBy { Instant.ofEpochMilli(it.occurredAt).atZone(zone).monthValue }
        trendBuckets = (1..12).map { m ->
            val bucketBills = byMonth[m].orEmpty()
            val net = (bucketBills.filter { it.type == BillType.EXPENSE }.sumOf { it.amountCent } -
                bucketBills.filter { it.type == BillType.REFUND }.sumOf { it.amountCent }).coerceAtLeast(0L)
            BarBucket("${m}月", net)
        }
        val activeMonths = trendBuckets.count { it.amountCent > 0L }.coerceAtLeast(1)
        trendAvgRefCent = if (totalExpenseCent == 0L) 0L else totalExpenseCent / activeMonths
        trendTotalSlots = 12
    } else {
        val byDay = expAndRef.groupBy { Instant.ofEpochMilli(it.occurredAt).atZone(zone).dayOfMonth }
        val targetMonth = selectedMonth
            ?: periodBills.firstOrNull()?.let { YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone)) }
            ?: YearMonth.from(today)
        val currentMonth = YearMonth.from(today)
        val totalDaysInMonth = targetMonth.lengthOfMonth()
        val maxRecordedDay = byDay.keys.maxOrNull() ?: 1
        val lastDay = when {
            targetMonth == currentMonth -> maxOf(today.dayOfMonth, maxRecordedDay).coerceAtMost(totalDaysInMonth)
            else -> totalDaysInMonth
        }.coerceAtLeast(1)

        trendBuckets = (1..lastDay).map { d ->
            val bucketBills = byDay[d].orEmpty()
            val net = (bucketBills.filter { it.type == BillType.EXPENSE }.sumOf { it.amountCent } -
                bucketBills.filter { it.type == BillType.REFUND }.sumOf { it.amountCent }).coerceAtLeast(0L)
            BarBucket("${d}日", net)
        }
        trendAvgRefCent = if (totalExpenseCent == 0L) 0L else totalExpenseCent / lastDay
        trendTotalSlots = totalDaysInMonth
    }

    return PeriodExpenseSummary(
        totalExpenseCent = totalExpenseCent,
        totalIncomeCent = totalIncomeCent,
        expenseCount = expenses.size,
        largestCent = largestCent,
        avgPerActiveDayCent = avgPerActiveDayCent,
        trendAvgRefCent = trendAvgRefCent,
        trendTotalSlots = trendTotalSlots,
        stats = stats,
        trendBuckets = trendBuckets
    )
}

data class HomeExpenseSeries(
    val cumulativeDailyCent: List<Long>,
    val totalDaysInMonth: Int,
    val lastActiveDay: Int,
    val dailyBudgetCent: Long
)

fun computeHomeExpenseSeries(
    monthBills: List<Bill>,
    month: YearMonth,
    today: LocalDate,
    zone: ZoneId,
    monthlyBudgetCent: Long
): HomeExpenseSeries {
    val totalDays = month.lengthOfMonth()
    val dailyDelta = LongArray(totalDays + 1)
    var maxRecordedDay = 1
    for (bill in monthBills) {
        if (bill.type != BillType.EXPENSE && bill.type != BillType.REFUND) continue
        val day = Instant.ofEpochMilli(bill.occurredAt).atZone(zone).dayOfMonth.coerceIn(1, totalDays)
        if (day > maxRecordedDay) maxRecordedDay = day
        dailyDelta[day] += if (bill.type == BillType.EXPENSE) bill.amountCent else -bill.amountCent
    }
    val currentMonth = YearMonth.from(today)
    val lastDay = when {
        month == currentMonth -> maxOf(today.dayOfMonth, maxRecordedDay).coerceAtMost(totalDays)
        month.isAfter(currentMonth) -> 1
        else -> totalDays
    }.coerceAtLeast(1)

    val cumulative = buildList(lastDay) {
        var running = 0L
        for (d in 1..lastDay) {
            running += dailyDelta[d]
            add(running.coerceAtLeast(0L))
        }
    }
    val dailyBudget = if (monthlyBudgetCent > 0L) monthlyBudgetCent / totalDays else 0L
    return HomeExpenseSeries(
        cumulativeDailyCent = cumulative,
        totalDaysInMonth = totalDays,
        lastActiveDay = lastDay,
        dailyBudgetCent = dailyBudget
    )
}

fun formatStatsPeriodPrefix(
    selectedMonth: YearMonth,
    nowYear: Int,
    periodMode: Int
): String = when {
    periodMode == 1 -> "${selectedMonth.year}年"
    selectedMonth.year == nowYear -> "${selectedMonth.monthValue}月"
    else -> "${selectedMonth.year % 100}年${selectedMonth.monthValue}月"
}
