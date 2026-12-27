package com.example.snapledger.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillType
import com.example.snapledger.data.FALLBACK_CATEGORY
import com.example.snapledger.data.formatCent
import com.example.snapledger.domain.BarBucket
import com.example.snapledger.domain.CategoryStat
import com.example.snapledger.domain.LocalRegexParser
import com.example.snapledger.domain.computePeriodExpenseSummary
import com.example.snapledger.domain.formatStatsPeriodPrefix
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

private val STATS_BILL_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

@Composable
fun StatsScreen(
    bills: List<Bill>,
    selectedMonth: YearMonth,
    onChangeMonth: (YearMonth) -> Unit,
    onEditBill: (Bill) -> Unit,
    contentPadding: PaddingValues
) {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember(zone) { LocalDate.now(zone) }
    val nowMonth = remember(today) { YearMonth.from(today) }

    // 0 = 按月, 1 = 按年
    var periodMode by rememberSaveable { mutableIntStateOf(0) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var expandedCategory by remember { mutableStateOf<String?>(null) }
    var showPeriodPicker by remember { mutableStateOf(false) }

    // Clamp if external state somehow points past current month
    val effectiveMonth = remember(selectedMonth, nowMonth) {
        if (selectedMonth.isAfter(nowMonth)) nowMonth else selectedMonth
    }
    LaunchedEffect(selectedMonth, nowMonth) {
        if (selectedMonth.isAfter(nowMonth)) {
            onChangeMonth(nowMonth)
        }
    }

    val monthsWithBills = remember(bills, zone) {
        bills.mapTo(HashSet()) { YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone)) }
    }
    val yearsWithBills = remember(monthsWithBills) {
        monthsWithBills.mapTo(HashSet()) { it.year }
    }

    val periodBills = remember(bills, effectiveMonth, periodMode, zone) {
        bills.filter {
            val zdt = Instant.ofEpochMilli(it.occurredAt).atZone(zone)
            if (periodMode == 0) YearMonth.from(zdt) == effectiveMonth
            else zdt.year == effectiveMonth.year
        }
    }
    val billsByCategory = remember(periodBills) {
        periodBills
            .filter { it.type == BillType.EXPENSE || it.type == BillType.REFUND }
            .sortedByDescending { it.occurredAt }
            .groupBy { it.category }
    }
    val summary = remember(periodBills, periodMode, zone, effectiveMonth, today) {
        computePeriodExpenseSummary(
            periodBills = periodBills,
            periodMode = periodMode,
            zone = zone,
            selectedMonth = effectiveMonth,
            today = today
        )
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

    val periodPrefix = remember(effectiveMonth, today.year, periodMode) {
        formatStatsPeriodPrefix(effectiveMonth, today.year, periodMode)
    }
    val canGoNext = if (periodMode == 0) {
        effectiveMonth.isBefore(nowMonth)
    } else {
        effectiveMonth.year < nowMonth.year
    }

    if (showPeriodPicker) {
        StatsPeriodPickerDialog(
            periodMode = periodMode,
            selectedMonth = effectiveMonth,
            nowMonth = nowMonth,
            monthsWithBills = monthsWithBills,
            yearsWithBills = yearsWithBills,
            onDismiss = { showPeriodPicker = false },
            onSelect = { target ->
                val clamped = if (target.isAfter(nowMonth)) nowMonth else target
                onChangeMonth(clamped)
                selectedCategory = null
                expandedCategory = null
                showPeriodPicker = false
            }
        )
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
        // Top clean period switcher: [按月 | 按年] + clickable date selector (no future dates)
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
                    PeriodToggleChip("按月", periodMode == 0) {
                        periodMode = 0
                        selectedCategory = null
                        expandedCategory = null
                    }
                    PeriodToggleChip("按年", periodMode == 1) {
                        periodMode = 1
                        selectedCategory = null
                        expandedCategory = null
                    }
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(EmeraldTokens.WhiteCard)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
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
                                val prev = if (periodMode == 0) effectiveMonth.minusMonths(1)
                                else effectiveMonth.minusYears(1)
                                onChangeMonth(prev)
                                selectedCategory = null
                                expandedCategory = null
                            }
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                    Text(
                        text = if (periodMode == 0) "${effectiveMonth.year}年${effectiveMonth.monthValue}月"
                        else "${effectiveMonth.year}年",
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldTokens.TextPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showPeriodPicker = true }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    Text(
                        text = "›",
                        color = if (canGoNext) EmeraldTokens.TextSecondary else EmeraldTokens.TextMuted.copy(alpha = 0.35f),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .then(
                                if (canGoNext) {
                                    Modifier.clickable {
                                        val next = if (periodMode == 0) effectiveMonth.plusMonths(1)
                                        else effectiveMonth.plusYears(1)
                                        val clamped = if (next.isAfter(nowMonth)) nowMonth else next
                                        onChangeMonth(clamped)
                                        selectedCategory = null
                                        expandedCategory = null
                                    }
                                } else Modifier
                            )
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // Overview + Segmented Donut Chart card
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
                                text = "${periodPrefix}总支出",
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

        // Trend card: Monthly -> full-month daily area line chart; Yearly -> 12-month bar chart
        item(key = "stats_trend_card", contentType = "trend") {
            GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (periodMode == 0) {
                        DailyTrendLineSection(
                            title = "${periodPrefix}每日支出趋势",
                            monthLabel = "${effectiveMonth.monthValue}月",
                            buckets = trendBuckets,
                            totalDaysInMonth = summary.trendTotalSlots,
                            avgRefCent = summary.trendAvgRefCent,
                            periodKey = effectiveMonth
                        )
                    } else {
                        YearlyTrendBarSection(
                            title = "${effectiveMonth.year}年月度支出趋势",
                            buckets = trendBuckets,
                            avgRefCent = summary.trendAvgRefCent,
                            yearKey = effectiveMonth.year
                        )
                    }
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
                val barColor = categoryAccentColor(item.category)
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
private fun StatsPeriodPickerDialog(
    periodMode: Int,
    selectedMonth: YearMonth,
    nowMonth: YearMonth,
    monthsWithBills: Set<YearMonth>,
    yearsWithBills: Set<Int>,
    onDismiss: () -> Unit,
    onSelect: (YearMonth) -> Unit
) {
    var pickerYear by remember(selectedMonth) { mutableIntStateOf(selectedMonth.year.coerceAtMost(nowMonth.year)) }

    if (periodMode == 0) {
        val canIncrementYear = pickerYear < nowMonth.year
        SnapDialog(
            title = "选择月份",
            onDismiss = onDismiss,
            headerAction = {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFFF3F5F9))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "‹",
                        color = EmeraldTokens.TextSecondary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { pickerYear -= 1 }
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                    Text(
                        text = "${pickerYear}年",
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldTokens.TextPrimary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    Text(
                        text = "›",
                        color = if (canIncrementYear) EmeraldTokens.TextSecondary else EmeraldTokens.TextMuted.copy(alpha = 0.35f),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .then(
                                if (canIncrementYear) Modifier.clickable { pickerYear += 1 }
                                else Modifier
                            )
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            },
            content = {
                for (rowIdx in 0 until 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (colIdx in 0 until 4) {
                            val m = rowIdx * 4 + colIdx + 1
                            val ym = YearMonth.of(pickerYear, m)
                            val isFuture = ym.isAfter(nowMonth)
                            val isSelected = ym == selectedMonth
                            val hasData = ym in monthsWithBills

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        when {
                                            isSelected -> EmeraldTokens.CharcoalTop
                                            isFuture -> Color(0xFFF8F9FB)
                                            else -> Color(0xFFF3F5F9)
                                        }
                                    )
                                    .then(
                                        if (!isFuture) Modifier.clickable { onSelect(ym) }
                                        else Modifier
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${m}月",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = when {
                                        isSelected -> Color.White
                                        isFuture -> EmeraldTokens.TextMuted.copy(alpha = 0.45f)
                                        else -> EmeraldTokens.TextPrimary
                                    }
                                )
                                if (hasData && !isFuture) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(end = 6.dp, bottom = 5.dp)
                                            .size(4.5.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSelected) Color.White.copy(alpha = 0.80f)
                                                else Color(0xFF3B82F6)
                                            )
                                    )
                                }
                            }
                        }
                    }
                    if (rowIdx < 2) Spacer(Modifier.height(8.dp))
                }
            },
            actions = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (selectedMonth != nowMonth) {
                        SnapDialogActionButton(
                            text = "回到${nowMonth.monthValue}月",
                            onClick = { onSelect(nowMonth) },
                            modifier = Modifier.weight(1f),
                            containerColor = EmeraldTokens.AccentBlue.copy(alpha = 0.12f),
                            contentColor = EmeraldTokens.AccentBlue
                        )
                    }
                    SnapDialogActionButton(
                        text = "取消",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        containerColor = EmeraldTokens.TagBg,
                        contentColor = EmeraldTokens.TextSecondary
                    )
                }
            }
        )
    } else {
        val minYear = minOf(
            yearsWithBills.minOrNull() ?: nowMonth.year,
            nowMonth.year - 5
        )
        val candidateYears = (nowMonth.year downTo minYear).toList()

        SnapDialog(
            title = "选择年份",
            onDismiss = onDismiss,
            content = {
                val rows = candidateYears.chunked(3)
                rows.forEachIndexed { rIdx, rowYears ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowYears.forEach { y ->
                            val isSelected = y == selectedMonth.year
                            val hasData = y in yearsWithBills
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (isSelected) EmeraldTokens.CharcoalTop else Color(0xFFF3F5F9)
                                    )
                                    .clickable {
                                        val targetMonth = if (y == nowMonth.year) {
                                            selectedMonth.monthValue.coerceAtMost(nowMonth.monthValue)
                                        } else {
                                            selectedMonth.monthValue
                                        }
                                        onSelect(YearMonth.of(y, targetMonth))
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${y}年",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else EmeraldTokens.TextPrimary
                                )
                                if (hasData) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(end = 7.dp, bottom = 6.dp)
                                            .size(4.5.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSelected) Color.White.copy(alpha = 0.80f)
                                                else Color(0xFF3B82F6)
                                            )
                                    )
                                }
                            }
                        }
                        repeat(3 - rowYears.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                    if (rIdx < rows.lastIndex) Spacer(Modifier.height(8.dp))
                }
            },
            actions = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (selectedMonth.year != nowMonth.year) {
                        SnapDialogActionButton(
                            text = "回到${nowMonth.year}年",
                            onClick = { onSelect(nowMonth) },
                            modifier = Modifier.weight(1f),
                            containerColor = EmeraldTokens.AccentBlue.copy(alpha = 0.12f),
                            contentColor = EmeraldTokens.AccentBlue
                        )
                    }
                    SnapDialogActionButton(
                        text = "取消",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        containerColor = EmeraldTokens.TagBg,
                        contentColor = EmeraldTokens.TextSecondary
                    )
                }
            }
        )
    }
}

@Composable
private fun DailyTrendLineSection(
    title: String,
    monthLabel: String,
    buckets: List<BarBucket>,
    totalDaysInMonth: Int,
    avgRefCent: Long,
    periodKey: YearMonth
) {
    val axisSlots = totalDaysInMonth.coerceAtLeast(buckets.size).coerceAtLeast(1)
    val peakIndex = remember(buckets) {
        val maxVal = buckets.maxOfOrNull { it.amountCent } ?: 0L
        if (maxVal <= 0L) (buckets.size - 1).coerceAtLeast(0)
        else buckets.indexOfLast { it.amountCent == maxVal }.coerceAtLeast(0)
    }
    var selectedIdx by remember(periodKey, buckets.size) { mutableIntStateOf(peakIndex) }
    val safeIdx = selectedIdx.coerceIn(0, (buckets.size - 1).coerceAtLeast(0))
    val activeBucket = buckets.getOrNull(safeIdx)

    val maxVal = maxOf(
        buckets.maxOfOrNull { it.amountCent } ?: 0L,
        avgRefCent,
        1L
    )
    // Automatically switch to gentle soft-log compression when a single-day outlier (e.g. rent)
    // dwarfs daily spending, so normal days and the daily-average line stay clearly readable.
    val useSoftLogScale = avgRefCent > 0L && maxVal > avgRefCent * 3.5
    val logPivot = (avgRefCent * 0.55).coerceAtLeast(1_000.0)
    val logMax = kotlin.math.ln(1.0 + maxVal.toDouble() / logPivot).coerceAtLeast(1e-6)

    fun mapAmountToRatio(amountCent: Long): Float {
        if (amountCent <= 0L) return 0f
        return if (useSoftLogScale) {
            (kotlin.math.ln(1.0 + amountCent.toDouble() / logPivot) / logMax).toFloat().coerceIn(0f, 1f)
        } else {
            (amountCent.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = EmeraldTokens.TextPrimary
            )
            if (activeBucket != null) {
                TabularAmountText(
                    text = "${monthLabel}${activeBucket.label} · ¥${formatCent(activeBucket.amountCent)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = if (activeBucket.amountCent > 0L) Color(0xFF2563EB) else EmeraldTokens.TextMuted,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (avgRefCent > 0L) {
            Spacer(Modifier.height(4.dp))
            DashedAvgLegend(label = "日均", amountCent = avgRefCent)
        }

        Spacer(Modifier.height(6.dp))

        if (buckets.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("暂无支出趋势", style = MaterialTheme.typography.bodySmall, color = EmeraldTokens.TextMuted)
            }
            return
        }

        val lineBlue = Color(0xFF3B82F6)
        val areaTop = Color(0x2E3B82F6)
        val areaBottom = Color(0x003B82F6)
        val dashColor = Color(0xFFCBD5E1)
        val guideColor = Color(0xFFE2E8F0)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(90.dp)
                .pointerInput(buckets.size, axisSlots) {
                    detectTapGestures { offset ->
                        if (axisSlots > 1 && size.width > 0) {
                            val padX = 10.dp.toPx()
                            val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                            val frac = ((offset.x - padX) / usableW).coerceIn(0f, 1f)
                            selectedIdx = (frac * (axisSlots - 1)).roundToInt().coerceIn(0, buckets.size - 1)
                        }
                    }
                }
                .pointerInput(buckets.size, axisSlots) {
                    detectHorizontalDragGestures { change, _ ->
                        if (axisSlots > 1 && size.width > 0) {
                            val padX = 10.dp.toPx()
                            val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                            val frac = ((change.position.x - padX) / usableW).coerceIn(0f, 1f)
                            selectedIdx = (frac * (axisSlots - 1)).roundToInt().coerceIn(0, buckets.size - 1)
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val padX = 10.dp.toPx()
                val padTop = 8.dp.toPx()
                val padBottom = 6.dp.toPx()
                val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                val usableH = (size.height - padTop - padBottom).coerceAtLeast(1f)
                val baselineY = padTop + usableH

                // Bottom hairline spans the full month (1日 ~ 月底)
                drawLine(
                    color = Color(0xFFEDF1F7),
                    start = Offset(padX, baselineY),
                    end = Offset(padX + usableW, baselineY),
                    strokeWidth = 1.dp.toPx()
                )

                // Daily average dashed reference line spans the full month
                if (avgRefCent > 0L) {
                    val avgY = baselineY - mapAmountToRatio(avgRefCent) * usableH
                    drawLine(
                        color = dashColor,
                        start = Offset(padX, avgY),
                        end = Offset(padX + usableW, avgY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                }

                // Plot only up to buckets.size (stops at today for current month; future days stay blank)
                val points = buckets.mapIndexed { idx, bucket ->
                    val x = if (axisSlots == 1) padX + usableW / 2f
                    else padX + (idx.toFloat() / (axisSlots - 1).toFloat()) * usableW
                    val y = baselineY - mapAmountToRatio(bucket.amountCent) * usableH
                    Offset(x, y)
                }

                // Vertical selection guide line
                val selectedPt = points[safeIdx]
                drawLine(
                    color = guideColor,
                    start = Offset(selectedPt.x, padTop),
                    end = Offset(selectedPt.x, baselineY),
                    strokeWidth = 1.dp.toPx()
                )

                if (points.size >= 2) {
                    val linePath = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 1 until points.size) {
                            lineTo(points[i].x, points[i].y)
                        }
                    }
                    val fillPath = Path().apply {
                        addPath(linePath)
                        lineTo(points.last().x, baselineY)
                        lineTo(points.first().x, baselineY)
                        close()
                    }
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(areaTop, areaBottom),
                            startY = padTop,
                            endY = baselineY
                        )
                    )
                    drawPath(
                        path = linePath,
                        color = lineBlue,
                        style = Stroke(
                            width = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                // Selected day dot with soft halo
                drawCircle(
                    color = Color(0x333B82F6),
                    radius = 7.dp.toPx(),
                    center = selectedPt
                )
                drawCircle(
                    color = Color.White,
                    radius = 4.5.dp.toPx(),
                    center = selectedPt
                )
                drawCircle(
                    color = lineBlue,
                    radius = 3.dp.toPx(),
                    center = selectedPt
                )
            }
        }

        // Full-month sparse X-axis ticks (always 1日 ... 月底, e.g. 1日 6日 11日 16日 21日 26日 31日)
        val tickDays = remember(axisSlots) {
            when {
                axisSlots <= 1 -> listOf(1)
                axisSlots <= 7 -> (1..axisSlots).toList()
                else -> buildList {
                    var d = 1
                    while (d < axisSlots - 2) {
                        add(d)
                        d += 5
                    }
                    if (lastOrNull() != axisSlots) add(axisSlots)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            tickDays.forEach { dayNum ->
                val isSelectedTick = dayNum - 1 == safeIdx
                val isFutureTick = dayNum > buckets.size
                Text(
                    text = "${dayNum}日",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                    color = when {
                        isSelectedTick -> EmeraldTokens.TextPrimary
                        isFutureTick -> EmeraldTokens.TextMuted.copy(alpha = 0.55f)
                        else -> EmeraldTokens.TextMuted
                    },
                    fontWeight = if (isSelectedTick) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun YearlyTrendBarSection(
    title: String,
    buckets: List<BarBucket>,
    avgRefCent: Long,
    yearKey: Int
) {
    val peakIndex = remember(buckets) {
        val maxVal = buckets.maxOfOrNull { it.amountCent } ?: 0L
        if (maxVal <= 0L) 0 else buckets.indexOfFirst { it.amountCent == maxVal }.coerceAtLeast(0)
    }
    var selectedIdx by remember(yearKey) { mutableIntStateOf(peakIndex) }
    val safeIdx = selectedIdx.coerceIn(0, (buckets.size - 1).coerceAtLeast(0))
    val activeBucket = buckets.getOrNull(safeIdx)
    val maxVal = maxOf(buckets.maxOfOrNull { it.amountCent } ?: 0L, avgRefCent, 1L)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = EmeraldTokens.TextPrimary
            )
            if (activeBucket != null) {
                TabularAmountText(
                    text = "${activeBucket.label} · ¥${formatCent(activeBucket.amountCent)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = if (activeBucket.amountCent > 0L) Color(0xFF2563EB) else EmeraldTokens.TextMuted,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (avgRefCent > 0L) {
            Spacer(Modifier.height(4.dp))
            DashedAvgLegend(label = "月均", amountCent = avgRefCent)
        }

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(94.dp)
        ) {
            // Monthly average dashed line across the bar plot area (64dp tall)
            if (avgRefCent > 0L) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .align(Alignment.TopCenter)
                ) {
                    val frac = (avgRefCent.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                    val y = size.height - frac * 58.dp.toPx()
                    drawLine(
                        color = Color(0xFFCBD5E1),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom
            ) {
                buckets.forEachIndexed { idx, b ->
                    val fraction = (b.amountCent.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                    val isSelected = idx == safeIdx
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { selectedIdx = idx },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Box(
                            modifier = Modifier
                                .height(64.dp)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(12.dp)
                                    .height(((fraction * 58f).coerceAtLeast(if (b.amountCent > 0L) 6f else 3f)).dp)
                                    .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                                    .background(
                                        when {
                                            b.amountCent == 0L -> Color(0xFFECEFF4)
                                            isSelected -> Color(0xFF3B82F6)
                                            else -> Color(0xFFCBD5E1)
                                        }
                                    )
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = b.label.removeSuffix("月"),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                            color = if (isSelected) EmeraldTokens.TextPrimary else EmeraldTokens.TextMuted,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DashedAvgLegend(
    label: String,
    amountCent: Long
) {
    val formatted = if (amountCent < 100L) {
        formatCent(amountCent)
    } else {
        val wholeYuan = (amountCent + 50L) / 100L
        String.format(Locale.US, "%,d", wholeYuan)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Canvas(
            modifier = Modifier
                .width(18.dp)
                .height(6.dp)
        ) {
            val y = size.height / 2f
            val dashW = 4.dp.toPx()
            val gapW = 3.dp.toPx()
            val stroke = 1.4.dp.toPx()
            val color = Color(0xFF94A3B8)
            for (i in 0 until 3) {
                val startX = i * (dashW + gapW)
                drawLine(
                    color = color,
                    start = Offset(startX, y),
                    end = Offset(startX + dashW, y),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }
        }
        Text(
            text = "$label ¥$formatted",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontFeatureSettings = "tnum"),
            color = EmeraldTokens.TextMuted
        )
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
            top + CategoryStat(FALLBACK_CATEGORY, restCent, restCount, restRatio)
        }
    }
    val focusedStat = remember(displayStats, selectedCategory) {
        if (selectedCategory == null) null
        else displayStats.firstOrNull { it.category == selectedCategory }
    }
    val centerStat = focusedStat ?: displayStats.firstOrNull()
    val itemColors = remember(displayStats) {
        displayStats.map { item ->
            if (item.category == FALLBACK_CATEGORY) OtherSliceColor
            else categoryAccentColor(item.category)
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
                    text = "前五分类与其他",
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
