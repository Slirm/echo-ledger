package com.example.snapledger.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillType
import com.example.snapledger.data.formatCent
import com.example.snapledger.domain.LocalRegexParser
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val STATS_BILL_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

internal data class CategoryStat(
    val category: String,
    val totalCent: Long,
    val count: Int,
    val ratio: Float
)

internal data class BarBucket(
    val label: String,
    val amountCent: Long
)

internal data class PeriodExpenseSummary(
    val totalExpenseCent: Long,
    val totalIncomeCent: Long,
    val expenseCount: Int,
    val largestCent: Long,
    val avgPerActiveDayCent: Long,
    val stats: List<CategoryStat>,
    val trendBuckets: List<BarBucket>
)

internal fun computePeriodExpenseSummary(
    periodBills: List<Bill>,
    periodMode: Int,
    zone: ZoneId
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

    val trendBuckets = if (periodMode == 1) {
        val byMonth = expAndRef.groupBy { Instant.ofEpochMilli(it.occurredAt).atZone(zone).monthValue }
        (1..12).map { m ->
            val bucketBills = byMonth[m].orEmpty()
            val net = (bucketBills.filter { it.type == BillType.EXPENSE }.sumOf { it.amountCent } -
                bucketBills.filter { it.type == BillType.REFUND }.sumOf { it.amountCent }).coerceAtLeast(0L)
            BarBucket("${m}月", net)
        }
    } else {
        val byDay = expAndRef.groupBy { Instant.ofEpochMilli(it.occurredAt).atZone(zone).dayOfMonth }
        val days = byDay.keys.sorted()
        val window = if (days.isEmpty()) (1..7).toList() else {
            val maxDay = days.last().coerceAtLeast(7)
            ((maxDay - 6).coerceAtLeast(1)..maxDay).toList()
        }
        window.map { d ->
            val bucketBills = byDay[d].orEmpty()
            val net = (bucketBills.filter { it.type == BillType.EXPENSE }.sumOf { it.amountCent } -
                bucketBills.filter { it.type == BillType.REFUND }.sumOf { it.amountCent }).coerceAtLeast(0L)
            BarBucket("${d}日", net)
        }
    }

    return PeriodExpenseSummary(
        totalExpenseCent = totalExpenseCent,
        totalIncomeCent = totalIncomeCent,
        expenseCount = expenses.size,
        largestCent = largestCent,
        avgPerActiveDayCent = avgPerActiveDayCent,
        stats = stats,
        trendBuckets = trendBuckets
    )
}

@Composable
fun StatsScreen(
    bills: List<Bill>,
    selectedMonth: YearMonth,
    onChangeMonth: (YearMonth) -> Unit,
    onEditBill: (Bill) -> Unit,
    contentPadding: PaddingValues
) {
    val zone = remember { ZoneId.systemDefault() }
    // 0 = 按月, 1 = 按年
    var periodMode by rememberSaveable { mutableIntStateOf(0) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var expandedCategory by remember { mutableStateOf<String?>(null) }

    val periodBills = remember(bills, selectedMonth, periodMode) {
        bills.filter {
            val zdt = Instant.ofEpochMilli(it.occurredAt).atZone(zone)
            if (periodMode == 0) YearMonth.from(zdt) == selectedMonth
            else zdt.year == selectedMonth.year
        }
    }
    val billsByCategory = remember(periodBills) {
        periodBills
            .filter { it.type == BillType.EXPENSE || it.type == BillType.REFUND }
            .sortedByDescending { it.occurredAt }
            .groupBy { it.category }
    }
    val summary = remember(periodBills, periodMode, zone) {
        computePeriodExpenseSummary(periodBills, periodMode, zone)
    }
    val totalExpenseCent = summary.totalExpenseCent
    val totalIncomeCent = summary.totalIncomeCent
    val largestCent = summary.largestCent
    val avgPerActiveDayCent = summary.avgPerActiveDayCent
    val stats = summary.stats
    val trendBuckets = summary.trendBuckets

    val activeStat = remember(stats, selectedCategory) {
        stats.firstOrNull { it.category == selectedCategory }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .consumeWindowInsets(contentPadding),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 10.dp,
            bottom = contentPadding.calculateBottomPadding() + 104.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top clean period switcher: [月 | 年] + date selector
        item(key = "stats_period_bar", contentType = "period_bar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(EmeraldTokens.WhiteCard)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    PeriodToggleChip("按月", periodMode == 0) { periodMode = 0; selectedCategory = null; expandedCategory = null }
                    PeriodToggleChip("按年", periodMode == 1) { periodMode = 1; selectedCategory = null; expandedCategory = null }
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(EmeraldTokens.WhiteCard)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "‹",
                        color = EmeraldTokens.TextSecondary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                onChangeMonth(
                                    if (periodMode == 0) selectedMonth.minusMonths(1)
                                    else selectedMonth.minusYears(1)
                                )
                            }
                            .padding(horizontal = 8.dp)
                    )
                    Text(
                        text = if (periodMode == 0) "${selectedMonth.year}年${selectedMonth.monthValue}月"
                        else "${selectedMonth.year}年",
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldTokens.TextPrimary
                    )
                    Text(
                        text = "›",
                        color = EmeraldTokens.TextSecondary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                onChangeMonth(
                                    if (periodMode == 0) selectedMonth.plusMonths(1)
                                    else selectedMonth.plusYears(1)
                                )
                            }
                            .padding(horizontal = 8.dp)
                    )
                }
            }
        }

        // Overview + Segmented Donut Chart card (inspired by minimalist finance reference)
        item(key = "stats_donut_card", contentType = "donut") {
            GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 22.dp) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column {
                            Text(
                                text = if (periodMode == 0) "本月总支出" else "${selectedMonth.year}年总支出",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldTokens.TextSecondary
                            )
                            Spacer(Modifier.height(2.dp))
                            TabularAmountText(
                                text = "¥${formatCent(totalExpenseCent)}",
                                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp),
                                color = EmeraldTokens.TextPrimary,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("收入 ¥${formatCent(totalIncomeCent)}", style = MaterialTheme.typography.labelSmall, color = EmeraldTokens.Emerald)
                            Spacer(Modifier.height(2.dp))
                            Text("共 ${summary.expenseCount} 笔", style = MaterialTheme.typography.labelSmall, color = EmeraldTokens.TextSecondary)
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MiniStatCol("日均支出", "¥${formatCent(avgPerActiveDayCent)}")
                        MiniStatCol("单笔最高", "¥${formatCent(largestCent)}")
                        MiniStatCol("首要分类", stats.firstOrNull()?.category ?: "-")
                    }

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = EmeraldTokens.Divider)
                    Spacer(Modifier.height(10.dp))

                    if (stats.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("当前时间段暂无支出记录", color = EmeraldTokens.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                        }
                    } else {
                        SegmentedDonutChart(
                            stats = stats,
                            selectedCategory = selectedCategory,
                            onSelectCategory = { cat ->
                                selectedCategory = if (selectedCategory == cat) null else cat
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Clean bar trend card
        item(key = "stats_trend_card", contentType = "trend") {
            GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = if (periodMode == 0) "近期每日支出趋势" else "${selectedMonth.year}年月度支出趋势",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldTokens.TextPrimary
                    )
                    Spacer(Modifier.height(14.dp))
                    MinimalBarChart(
                        buckets = trendBuckets,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                    )
                }
            }
        }

        if (stats.isNotEmpty()) {
            item(key = "stats_list_title", contentType = "section_title") {
                Text(
                    text = "分类明细",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = EmeraldTokens.TextSecondary,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                )
            }

            itemsIndexed(
                items = stats,
                key = { _, item -> item.category },
                contentType = { _, _ -> "stat_row" }
            ) { index, item ->
                val isExpanded = expandedCategory == item.category
                val isSelected = activeStat?.category == item.category || isExpanded
                val barColor = if (index == 0) EmeraldTokens.CharcoalTop else categoryAccentColor(item.category)
                val categoryBills = billsByCategory[item.category].orEmpty()

                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isSelected) Color(0x0A282C36) else Color.Transparent)
                                .clickable {
                                    val next = if (isExpanded) null else item.category
                                    expandedCategory = next
                                    selectedCategory = next
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CategoryIconBadge(category = item.category, size = 34.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${item.category} · ${item.count} 笔",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = EmeraldTokens.TextPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    TabularAmountText(
                                        text = "¥${formatCent(item.totalCent)}  ${String.format(Locale.US, "%.1f%%", item.ratio * 100f)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = EmeraldTokens.TextPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                GlassProgressBar(progress = item.ratio, color = barColor, height = 4.dp)
                            }
                        }

                        AnimatedVisibility(
                            visible = isExpanded && categoryBills.isNotEmpty(),
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFFF8F9FB))
                            ) {
                                HorizontalDivider(color = EmeraldTokens.Divider)
                                categoryBills.forEachIndexed { billIdx, bill ->
                                    if (billIdx > 0) {
                                        HorizontalDivider(
                                            color = EmeraldTokens.Divider,
                                            modifier = Modifier.padding(horizontal = 14.dp)
                                        )
                                    }
                                    val timeStr = remember(bill.occurredAt, zone) {
                                        Instant.ofEpochMilli(bill.occurredAt).atZone(zone).format(STATS_BILL_TIME_FMT)
                                    }
                                    val isRefund = bill.type == BillType.REFUND
                                    val sign = if (isRefund) "+" else "-"
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onEditBill(bill) }
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val displayMerchant = LocalRegexParser.stripLeadingPlatformPrefix(bill.merchant)
                                        val orderPlatform = LocalRegexParser.detectOrderPlatform(bill)
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 12.dp)
                                        ) {
                                            Text(
                                                text = displayMerchant.ifBlank { bill.category },
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                                fontWeight = FontWeight.Medium,
                                                color = EmeraldTokens.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(Modifier.height(2.dp))
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Text(
                                                    text = buildString {
                                                        append(timeStr)
                                                        if (!LocalRegexParser.isNoiseSummary(bill.summary) &&
                                                            bill.summary != displayMerchant &&
                                                            bill.summary != bill.merchant
                                                        ) {
                                                            append(" · ")
                                                            append(bill.summary)
                                                        }
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = EmeraldTokens.TextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (orderPlatform != null) {
                                                    PlatformTagPill(platform = orderPlatform)
                                                }
                                            }
                                        }
                                        TabularAmountText(
                                            text = "${sign}¥${formatCent(bill.amountCent)}",
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                            color = if (isRefund) EmeraldTokens.AccentBlue else EmeraldTokens.TextPrimary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodToggleChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) EmeraldTokens.CharcoalTop else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else EmeraldTokens.TextSecondary
        )
    }
}

@Composable
private fun MiniStatCol(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp), color = EmeraldTokens.TextSecondary)
        Spacer(Modifier.height(2.dp))
        TabularAmountText(value, MaterialTheme.typography.bodyMedium, EmeraldTokens.TextPrimary, FontWeight.SemiBold)
    }
}

// Vibrant, crisp fintech palette for clear category distinction on white cards
private val VibrantChartPalette = listOf(
    Color(0xFF4F7CFF), // 活力宝蓝
    Color(0xFF10B981), // 翡翠青绿
    Color(0xFFFF6B57), // 暖珊瑚红
    Color(0xFFF59E0B), // 明快琥珀
    Color(0xFF8B5CF6), // 优雅紫罗兰
    Color(0xFF06B6D4)  // 清透青蓝
)
private val OtherSliceColor = Color(0xFF94A3B8)

internal fun computeDonutVisualSweeps(
    ratios: List<Float>,
    minSweepDeg: Float = 10f
): List<Float> {
    if (ratios.isEmpty()) return emptyList()
    if (ratios.size == 1) return listOf(360f)

    val safeRatios = ratios.map { it.coerceAtLeast(0f) }
    val ratioSum = safeRatios.sum()
    val normalized = if (ratioSum > 0f) {
        safeRatios.map { it / ratioSum }
    } else {
        List(ratios.size) { 1f / ratios.size }
    }

    val effectiveMin = minSweepDeg.coerceAtMost(360f / ratios.size * 0.5f)
    val locked = BooleanArray(ratios.size)
    val sweeps = FloatArray(ratios.size) { normalized[it] * 360f }

    while (true) {
        var newlyLocked = false
        for (i in sweeps.indices) {
            if (!locked[i] && sweeps[i] < effectiveMin) {
                locked[i] = true
                sweeps[i] = effectiveMin
                newlyLocked = true
            }
        }
        if (!newlyLocked) break
        var lockedSum = 0f
        var unlockedRatioSum = 0f
        for (i in sweeps.indices) {
            if (locked[i]) lockedSum += sweeps[i] else unlockedRatioSum += normalized[i]
        }
        if (unlockedRatioSum <= 0f) break
        val remaining = (360f - lockedSum).coerceAtLeast(0f)
        for (i in sweeps.indices) {
            if (!locked[i]) {
                sweeps[i] = remaining * (normalized[i] / unlockedRatioSum)
            }
        }
    }
    return sweeps.toList()
}

internal data class SafeSliceGeometry(
    val cornerR: Float,
    val halfGapPx: Float,
    val outerSweep: Float,
    val innerSweep: Float,
    val pathInnerR: Float,
    val pathOuterR: Float
)

internal fun computeSafeSliceGeometry(
    innerR: Float,
    outerR: Float,
    rawSweep: Float,
    desiredCornerR: Float,
    desiredHalfGapPx: Float
): SafeSliceGeometry {
    val innerArcWidth = innerR * (rawSweep * (PI / 180.0)).toFloat()
    val halfGapPx = desiredHalfGapPx.coerceAtMost(innerArcWidth * 0.18f).coerceAtLeast(0f)
    val usableInnerWidth = (innerArcWidth - halfGapPx * 2f).coerceAtLeast(0f)
    val maxCornerR = minOf(usableInnerWidth * 0.36f, (outerR - innerR) * 0.35f)
    val cornerR = desiredCornerR.coerceAtMost(maxCornerR).coerceAtLeast(0f)
    val pathInnerR = innerR + cornerR
    val pathOuterR = outerR - cornerR
    val perpOffsetPx = halfGapPx + cornerR
    val outerPadDeg = (asin((perpOffsetPx / pathOuterR).coerceIn(0f, 0.99f)) * (180.0 / PI)).toFloat()
    val innerPadDeg = (asin((perpOffsetPx / pathInnerR).coerceIn(0f, 0.99f)) * (180.0 / PI)).toFloat()
    val outerSweep = (rawSweep - outerPadDeg * 2f).coerceAtLeast(0.1f)
    val innerSweep = (rawSweep - innerPadDeg * 2f).coerceAtLeast(0.1f)
    return SafeSliceGeometry(
        cornerR = cornerR,
        halfGapPx = halfGapPx,
        outerSweep = outerSweep,
        innerSweep = innerSweep,
        pathInnerR = pathInnerR,
        pathOuterR = pathOuterR
    )
}

private fun buildParallelGapSectorPath(
    cx: Float,
    cy: Float,
    startAngle: Float,
    rawSweep: Float,
    geom: SafeSliceGeometry
): Path {
    val outerRect = Rect(cx - geom.pathOuterR, cy - geom.pathOuterR, cx + geom.pathOuterR, cy + geom.pathOuterR)
    val innerRect = Rect(cx - geom.pathInnerR, cy - geom.pathInnerR, cx + geom.pathInnerR, cy + geom.pathInnerR)
    val midAngle = startAngle + rawSweep / 2f
    val outerStart = midAngle - geom.outerSweep / 2f
    val innerEnd = midAngle + geom.innerSweep / 2f
    return Path().apply {
        arcTo(outerRect, outerStart, geom.outerSweep, forceMoveTo = true)
        arcTo(innerRect, innerEnd, -geom.innerSweep, forceMoveTo = false)
        close()
    }
}

@Composable
private fun SegmentedDonutChart(
    stats: List<CategoryStat>,
    selectedCategory: String?,
    onSelectCategory: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // Top 5 categories + "其它" to keep height compact regardless of total categories
    val displayStats = remember(stats) {
        if (stats.size <= 5) stats
        else {
            val top = stats.take(5)
            val rest = stats.drop(5)
            val restCent = rest.sumOf { it.totalCent }
            val restRatio = rest.sumOf { it.ratio.toDouble() }.toFloat()
            val restCount = rest.sumOf { it.count }
            top + CategoryStat("其它", restCent, restCount, restRatio)
        }
    }
    val focusedStat = remember(displayStats, selectedCategory) {
        if (selectedCategory == null) null
        else displayStats.firstOrNull { it.category == selectedCategory }
    }
    // Center displays the clicked category, or defaults to the largest category
    val centerStat = focusedStat ?: displayStats.firstOrNull()
    val itemColors = remember(displayStats) {
        displayStats.mapIndexed { idx, item ->
            if (item.category == "其它") OtherSliceColor
            else VibrantChartPalette[idx % VibrantChartPalette.size]
        }
    }
    val visualSweeps = remember(displayStats) {
        computeDonutVisualSweeps(displayStats.map { it.ratio }, minSweepDeg = 10f)
    }
    val hasGap = displayStats.size > 1

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "支出结构",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = EmeraldTokens.TextPrimary
            )
            if (stats.size > 5) {
                Text(
                    text = "前五分类与其它",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = EmeraldTokens.TextMuted
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Left chunky donut with percentage labels inside slices
            Box(
                modifier = Modifier
                    .size(144.dp)
                    .pointerInput(displayStats, visualSweeps) {
                        detectTapGestures { offset ->
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val dx = offset.x - cx
                            val dy = offset.y - cy
                            val dist = hypot(dx, dy)
                            if (dist in (size.width * 0.20f)..(size.width * 0.52f)) {
                                var deg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
                                deg = ((deg - (-90f)) % 360f + 360f) % 360f
                                var acc = 0f
                                displayStats.forEachIndexed { idx, item ->
                                    val sweep = visualSweeps.getOrElse(idx) { item.ratio * 360f }
                                    if (deg >= acc && deg < acc + sweep) {
                                        onSelectCategory(item.category)
                                        return@detectTapGestures
                                    }
                                    acc += sweep
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val centerX = size.width / 2f
                    val centerY = size.height / 2f
                    val baseOuterR = 64.dp.toPx()
                    val baseThickness = 22.dp.toPx()
                    val focusOuterR = 68.dp.toPx()
                    val focusThickness = 25.dp.toPx()
                    val desiredCornerR = 3.0.dp.toPx()
                    val desiredHalfGapPx = if (hasGap) 1.2.dp.toPx() else 0f

                    var startAngle = -90f
                    displayStats.forEachIndexed { idx, item ->
                        val rawSweep = visualSweeps.getOrElse(idx) { item.ratio * 360f }
                        val isFocused = focusedStat?.category == item.category
                        val outerR = if (isFocused) focusOuterR else baseOuterR
                        val thickness = if (isFocused) focusThickness else baseThickness
                        val innerR = outerR - thickness
                        val sliceColor = itemColors[idx]

                        if (displayStats.size == 1) {
                            // Single 100% category: draw a seamless full 360° ring without seam notch
                            drawCircle(
                                color = sliceColor,
                                radius = (innerR + outerR) / 2f,
                                center = Offset(centerX, centerY),
                                style = Stroke(width = thickness)
                            )
                        } else {
                            val geom = computeSafeSliceGeometry(
                                innerR = innerR,
                                outerR = outerR,
                                rawSweep = rawSweep,
                                desiredCornerR = desiredCornerR,
                                desiredHalfGapPx = desiredHalfGapPx
                            )
                            val sectorPath = buildParallelGapSectorPath(
                                cx = centerX,
                                cy = centerY,
                                startAngle = startAngle,
                                rawSweep = rawSweep,
                                geom = geom
                            )
                            drawPath(path = sectorPath, color = sliceColor, style = Fill)
                            if (geom.cornerR > 0.25f) {
                                drawPath(
                                    path = sectorPath,
                                    color = sliceColor,
                                    style = Stroke(
                                        width = geom.cornerR * 2f,
                                        join = StrokeJoin.Round,
                                        cap = StrokeCap.Round
                                    )
                                )
                            }
                        }
                        startAngle += rawSweep
                    }
                }

                centerStat?.let { c ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = c.category,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = EmeraldTokens.TextSecondary
                        )
                        TabularAmountText(
                            text = "¥${formatCent(c.totalCent)}",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                            color = EmeraldTokens.TextPrimary,
                            fontWeight = FontWeight.ExtraBold
                        )
                        TabularAmountText(
                            text = "${String.format(Locale.US, "%.0f", c.ratio * 100f)}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = EmeraldTokens.TextMuted,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Right compact legend: top 5 + "其它" with amounts
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                displayStats.forEachIndexed { idx, item ->
                    val isFocused = focusedStat?.category == item.category
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isFocused) Color(0x0C181B22) else Color.Transparent)
                            .clickable { onSelectCategory(item.category) }
                            .padding(horizontal = 6.dp, vertical = 2.5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(itemColors[idx])
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = item.category,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isFocused) EmeraldTokens.TextPrimary else EmeraldTokens.TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        TabularAmountText(
                            text = "¥${formatCent(item.totalCent)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = if (isFocused) EmeraldTokens.TextPrimary else EmeraldTokens.TextSecondary,
                            fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalBarChart(
    buckets: List<BarBucket>,
    modifier: Modifier = Modifier
) {
    val maxVal = buckets.maxOfOrNull { it.amountCent }?.coerceAtLeast(1L) ?: 1L
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Bottom
    ) {
        for (b in buckets) {
            val fraction = (b.amountCent.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
            val isPeak = b.amountCent > 0L && b.amountCent == maxVal
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                Box(
                    modifier = Modifier
                        .height(78.dp)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .width(if (buckets.size > 8) 10.dp else 18.dp)
                            .height(((fraction * 72f).coerceAtLeast(if (b.amountCent > 0L) 6f else 3f)).dp)
                            .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                            .background(
                                when {
                                    b.amountCent == 0L -> Color(0xFFECEFF4)
                                    isPeak -> EmeraldTokens.CharcoalTop
                                    else -> Color(0xFFCBD5E1)
                                }
                            )
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = b.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = if (isPeak) EmeraldTokens.TextPrimary else EmeraldTokens.TextMuted,
                    maxLines = 1
                )
            }
        }
    }
}
