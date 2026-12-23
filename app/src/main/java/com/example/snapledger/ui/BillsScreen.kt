package com.example.snapledger.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.snapledger.collector.PaymentAccessibilityService
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.BillType
import com.example.snapledger.data.DEFAULT_CATEGORIES
import com.example.snapledger.data.formatCent
import com.example.snapledger.data.formatCentPlain
import com.example.snapledger.domain.LocalRegexParser
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM月dd日 E")
private val DAY_WITH_YEAR_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年MM月dd日 E")
internal val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal sealed interface BillListRow {
    data class DayHeader(val dayKey: String, val label: String, val dayExpenseCent: Long) : BillListRow
    data class BillItem(val bill: Bill, val isFirstInDay: Boolean, val isLastInDay: Boolean) : BillListRow
}

internal fun buildBillTimelineRows(bills: List<Bill>, zone: ZoneId): List<BillListRow> {
    val currentYear = LocalDate.now(zone).year
    val grouped = bills
        .sortedByDescending { it.occurredAt }
        .groupBy { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }
    return buildList {
        for ((date, list) in grouped) {
            val dayExpense = list.filter { it.type == BillType.EXPENSE }.sumOf { it.amountCent }
            val fmt = if (date.year == currentYear) DAY_FMT else DAY_WITH_YEAR_FMT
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

@Composable
fun BillsScreen(
    bills: List<Bill>,
    monthlyBudgetCent: Long,
    pendingCount: Int,
    onClickBudget: () -> Unit,
    onOpenSearch: () -> Unit,
    onEditBill: (Bill) -> Unit,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val hasAccessibility = remember(resumeTick) {
        PaymentAccessibilityService.isEnabled(context)
    }

    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val currentMonth = remember(today) { YearMonth.from(today) }

    val monthBills = remember(bills, currentMonth) {
        bills.filter {
            YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone)) == currentMonth
        }
    }
    val expenseCent = remember(monthBills) {
        monthBills.filter { it.type == BillType.EXPENSE }.sumOf { it.amountCent }
    }
    val refundCent = remember(monthBills) {
        monthBills.filter { it.type == BillType.REFUND }.sumOf { it.amountCent }
    }
    val netExpenseCent = (expenseCent - refundCent).coerceAtLeast(0L)
    val incomeCent = remember(monthBills) {
        monthBills.filter { it.type == BillType.INCOME }.sumOf { it.amountCent }
    }
    val budgetNetExpenseCent = remember(monthBills) {
        val bExp = monthBills.filter { it.includeInBudget && it.type == BillType.EXPENSE }.sumOf { it.amountCent }
        val bRef = monthBills.filter { it.includeInBudget && it.type == BillType.REFUND }.sumOf { it.amountCent }
        (bExp - bRef).coerceAtLeast(0L)
    }
    val monthBalanceCent = incomeCent - netExpenseCent
    val monthBudgetRemainCent = monthlyBudgetCent - budgetNetExpenseCent

    val todayStats = remember(monthBills, currentMonth, monthlyBudgetCent, today, budgetNetExpenseCent) {
        val todayBills = monthBills.filter {
            Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() == today
        }
        val todayExp = todayBills.filter { it.includeInBudget && it.type == BillType.EXPENSE }.sumOf { it.amountCent }
        val todayRef = todayBills.filter { it.includeInBudget && it.type == BillType.REFUND }.sumOf { it.amountCent }
        val todayNet = (todayExp - todayRef).coerceAtLeast(0L)

        val daysInMonth = currentMonth.lengthOfMonth()
        val remainingDaysInclToday = (daysInMonth - today.dayOfMonth + 1).coerceAtLeast(1)
        val spentBeforeToday = (budgetNetExpenseCent - todayNet).coerceAtLeast(0L)
        val dailyQuota = if (monthlyBudgetCent > 0L) {
            ((monthlyBudgetCent - spentBeforeToday) / remainingDaysInclToday).coerceAtLeast(0L)
        } else 0L
        val todayRemain = dailyQuota - todayNet
        Triple(dailyQuota, todayRemain, todayNet)
    }
    val dailyQuotaCent = todayStats.first
    val todayBudgetRemainCent = todayStats.second

    val rows = remember(monthBills, zone) {
        buildBillTimelineRows(monthBills, zone)
    }

    val listState = rememberLazyListState()

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(contentPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 6.dp,
                bottom = contentPadding.calculateBottomPadding() + 104.dp
            ),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
        item(key = "top_header", contentType = "top_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                        contentDescription = null,
                        tint = EmeraldTokens.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "默认账本",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                        fontWeight = FontWeight.Bold,
                        color = EmeraldTokens.TextPrimary
                    )
                }

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onOpenSearch),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "搜索账单",
                        tint = EmeraldTokens.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        item(key = "hero_charcoal", contentType = "hero") {
            CharcoalHeroCard(
                netExpenseCent = netExpenseCent,
                incomeCent = incomeCent,
                balanceCent = monthBalanceCent,
                monthlyBudgetCent = monthlyBudgetCent,
                pendingCount = pendingCount
            )
            Spacer(Modifier.height(12.dp))
        }

        item(key = "budget_dual", contentType = "budget_dual") {
            DualWhiteBudgetCards(
                monthlyBudgetCent = monthlyBudgetCent,
                monthBudgetRemainCent = monthBudgetRemainCent,
                dailyQuotaCent = dailyQuotaCent,
                todayBudgetRemainCent = todayBudgetRemainCent,
                onClickBudget = onClickBudget
            )
            Spacer(Modifier.height(8.dp))
        }

        if (!hasAccessibility) {
            item(key = "a11y_guide_banner", contentType = "guide") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 4.dp),
                    cornerRadius = 15.dp,
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "开启微信 / 支付宝自动记账（首选）",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldTokens.TextPrimary
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "开启无障碍服务后，转账与扫码支付无需手动截图即可自动入账",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldTokens.TextSecondary
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "去开启 ›",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldTokens.Emerald
                        )
                    }
                }
            }
        }

        if (rows.isEmpty()) {
            item(key = "empty_state", contentType = "empty") {
                Spacer(Modifier.height(8.dp))
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "本月暂无消费时间线。\n付款通知会自动入账，漏单时顺手截屏即可识别，或点击右下角 + 手动记一笔。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = EmeraldTokens.TextSecondary,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(
                items = rows,
                key = { row ->
                    when (row) {
                        is BillListRow.DayHeader -> "h_${row.dayKey}"
                        is BillListRow.BillItem -> "b_${row.bill.id}"
                    }
                },
                contentType = { row ->
                    when (row) {
                        is BillListRow.DayHeader -> "day_header"
                        is BillListRow.BillItem -> "bill_item"
                    }
                }
            ) { row ->
                when (row) {
                    is BillListRow.DayHeader -> TimelineDayHeader(row)
                    is BillListRow.BillItem -> TimelineBillRow(row, zone, onEditBill)
                }
            }
        }
        }

        ScrollToTopButton(
            listState = listState,
            bottomPadding = contentPadding.calculateBottomPadding() + 86.dp,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun CharcoalHeroCard(
    netExpenseCent: Long,
    incomeCent: Long,
    balanceCent: Long,
    monthlyBudgetCent: Long,
    pendingCount: Int
) {
    val usedRatio = if (monthlyBudgetCent > 0L) {
        (netExpenseCent.toFloat() / monthlyBudgetCent.toFloat()).coerceIn(0f, 1f)
    } else 0f

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        hero = true,
        cornerRadius = 22.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "本月支出",
                    style = MaterialTheme.typography.labelMedium,
                    color = EmeraldTokens.OnHeroSecondary
                )

                if (pendingCount > 0) {
                    Text(
                        text = "待精析 $pendingCount 笔",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldTokens.WarningAmber
                    )
                } else {
                    TickPaceBar(progress = usedRatio)
                }
            }

            Spacer(Modifier.height(4.dp))
            TabularAmountText(
                text = "¥${formatCent(netExpenseCent)}",
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 31.sp),
                color = EmeraldTokens.OnHeroPrimary,
                fontWeight = FontWeight.ExtraBold
            )

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "本月收入",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = EmeraldTokens.OnHeroSecondary
                    )
                    Spacer(Modifier.height(1.dp))
                    TabularAmountText(
                        text = "¥${formatCent(incomeCent)}",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                        color = EmeraldTokens.Mint,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "本月结余",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = EmeraldTokens.OnHeroSecondary
                    )
                    Spacer(Modifier.height(1.dp))
                    TabularAmountText(
                        text = "${if (balanceCent < 0) "-" else ""}¥${formatCent(kotlin.math.abs(balanceCent))}",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                        color = if (balanceCent >= 0) EmeraldTokens.OnHeroPrimary else Color(0xFFFCA5A5),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun DualWhiteBudgetCards(
    monthlyBudgetCent: Long,
    monthBudgetRemainCent: Long,
    dailyQuotaCent: Long,
    todayBudgetRemainCent: Long,
    onClickBudget: () -> Unit
) {
    val monthRatio = if (monthlyBudgetCent > 0L) {
        (monthBudgetRemainCent.toFloat() / monthlyBudgetCent.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val todayRatio = if (dailyQuotaCent > 0L) {
        (todayBudgetRemainCent.toFloat() / dailyQuotaCent.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val statusText = when {
        monthBudgetRemainCent < 0L -> "超支"
        monthRatio < 0.25f -> "偏紧"
        else -> "充足"
    }
    val statusColor = when {
        monthBudgetRemainCent < 0L -> EmeraldTokens.DangerCoral
        monthRatio < 0.25f -> EmeraldTokens.WarningAmber
        else -> EmeraldTokens.Emerald
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        GlassCard(
            modifier = Modifier.weight(1f),
            cornerRadius = 18.dp,
            onClick = onClickBudget
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "本月预算剩余",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = EmeraldTokens.TextSecondary
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(statusColor.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = statusColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                TabularAmountText(
                    text = "${if (monthBudgetRemainCent < 0) "-" else ""}¥${formatCent(kotlin.math.abs(monthBudgetRemainCent))}",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                    color = if (monthBudgetRemainCent >= 0) EmeraldTokens.TextPrimary else EmeraldTokens.DangerCoral,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                GlassProgressBar(
                    progress = monthRatio,
                    color = if (monthBudgetRemainCent >= 0) EmeraldTokens.AccentBlue else EmeraldTokens.DangerCoral,
                    height = 4.dp
                )
            }
        }

        GlassCard(
            modifier = Modifier.weight(1f),
            cornerRadius = 18.dp,
            onClick = onClickBudget
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(
                    text = "今日预算剩余",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = EmeraldTokens.TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                TabularAmountText(
                    text = "${if (todayBudgetRemainCent < 0) "-" else ""}¥${formatCent(kotlin.math.abs(todayBudgetRemainCent))}",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                    color = if (todayBudgetRemainCent >= 0) EmeraldTokens.TextPrimary else EmeraldTokens.DangerCoral,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                GlassProgressBar(
                    progress = todayRatio,
                    color = if (todayBudgetRemainCent >= 0) EmeraldTokens.AccentBlue else EmeraldTokens.DangerCoral,
                    height = 4.dp
                )
            }
        }
    }
}

@Composable
internal fun TimelineDayHeader(header: BillListRow.DayHeader) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 4.dp, start = 2.dp, end = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = header.label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = EmeraldTokens.TextPrimary
        )
        TabularAmountText(
            text = "支出 ¥${formatCent(header.dayExpenseCent)}",
            style = MaterialTheme.typography.labelMedium,
            color = EmeraldTokens.TextSecondary,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
internal fun TimelineBillRow(item: BillListRow.BillItem, zone: ZoneId, onClick: (Bill) -> Unit) {
    val bill = item.bill
    val timeStr = remember(bill.occurredAt) {
        Instant.ofEpochMilli(bill.occurredAt).atZone(zone).format(TIME_FMT)
    }
    val sign = if (bill.type == BillType.EXPENSE) "-" else "+"
    val amountColor = when (bill.type) {
        BillType.EXPENSE -> EmeraldTokens.TextPrimary
        BillType.INCOME -> EmeraldTokens.Emerald
        BillType.REFUND -> EmeraldTokens.AccentBlue
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .width(56.dp)
                .fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TabularAmountText(
                text = timeStr,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = EmeraldTokens.TextMuted,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.width(34.dp)
            )
            Box(
                modifier = Modifier
                    .width(20.dp)
                    .fillMaxHeight()
                    .drawBehind {
                        val lineX = size.width / 2f
                        val dotY = size.height / 2f
                        val dotRadius = 3.5.dp.toPx()
                        val gap = 6.dp.toPx()
                        val railColor = Color(0xFFDCE1EA)
                        if (!item.isFirstInDay) {
                            drawLine(railColor, Offset(lineX, 0f), Offset(lineX, dotY - gap), strokeWidth = 1.2.dp.toPx())
                        }
                        if (!item.isLastInDay) {
                            drawLine(railColor, Offset(lineX, dotY + gap), Offset(lineX, size.height), strokeWidth = 1.2.dp.toPx())
                        }
                        drawCircle(
                            color = Color(0xFFB5BECE),
                            radius = dotRadius,
                            center = Offset(lineX, dotY)
                        )
                    }
            )
        }

        GlassCard(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 3.5.dp),
            cornerRadius = 15.dp,
            onClick = { onClick(bill) }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CategoryIconBadge(category = bill.category, merchant = bill.merchant, size = 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = bill.merchant,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldTokens.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(1.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = listOfNotNull(
                                bill.category,
                                bill.payMethod.takeIf { it.isNotBlank() }
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = EmeraldTokens.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        val badgeText = when {
                            bill.isDraft -> "草稿"
                            bill.sourceApp.startsWith("recurring_") -> "定时"
                            else -> bill.source.label
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (bill.isDraft) EmeraldTokens.WarningAmber.copy(alpha = 0.14f) else EmeraldTokens.TagBg)
                                .padding(horizontal = 5.dp, vertical = 0.5.dp)
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = if (bill.isDraft) EmeraldTokens.WarningAmber else EmeraldTokens.TextSecondary
                            )
                        }
                        if (bill.type == BillType.EXPENSE && !bill.includeInBudget) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(EmeraldTokens.TagBg)
                                    .padding(horizontal = 5.dp, vertical = 0.5.dp)
                            ) {
                                Text(
                                    text = "不计预算",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                    color = EmeraldTokens.TextMuted
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                TabularAmountText(
                    text = "${sign}¥${formatCent(bill.amountCent)}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp),
                    color = amountColor,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BillEditDialog(
    initial: Bill?,
    onDismiss: () -> Unit,
    onSave: (Bill) -> Unit,
    onDelete: ((Long) -> Unit)? = null
) {
    var type by remember(initial) { mutableStateOf(initial?.type ?: BillType.EXPENSE) }
    var amountText by remember(initial) { mutableStateOf(initial?.let { formatCentPlain(it.amountCent) } ?: "") }
    var merchant by remember(initial) { mutableStateOf(initial?.merchant ?: "") }
    var summary by remember(initial) { mutableStateOf(initial?.summary ?: "") }
    var category by remember(initial) { mutableStateOf(initial?.category ?: "餐饮") }
    var payMethod by remember(initial) { mutableStateOf(initial?.payMethod ?: "微信支付") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = EmeraldTokens.DialogBg,
        title = { Text(if (initial == null) "手动记一笔" else "编辑账单", color = EmeraldTokens.TextPrimary) },
        text = {
            Column(
                modifier = Modifier
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (t in BillType.entries) {
                        FilterChip(
                            selected = type == t,
                            onClick = { type = t },
                            label = { Text(t.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; errorMsg = null },
                    label = { Text("金额（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text("商户 / 对象") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("摘要 / 备注") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = payMethod,
                    onValueChange = { payMethod = it },
                    label = { Text("支付方式") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("消费类型", style = MaterialTheme.typography.labelMedium, color = EmeraldTokens.TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val baseCats = com.example.snapledger.SnapLedgerApp.settings.current().categoriesForType(type)
                    val displayCats = if (category.isNotBlank() && category !in baseCats) baseCats + category else baseCats
                    for (cat in displayCats) {
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                if (errorMsg != null) {
                    Text(errorMsg!!, color = EmeraldTokens.DangerCoral, style = MaterialTheme.typography.bodySmall)
                }
                if (!initial?.rawText.isNullOrBlank()) {
                    HorizontalDivider(color = EmeraldTokens.Divider)
                    Text(
                        text = "原始识别文本：${initial!!.rawText.take(180)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldTokens.TextSecondary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cent = LocalRegexParser.yuanStringToCent(amountText)
                if (cent == null || cent <= 0L) {
                    errorMsg = "请输入大于 0 的有效金额"
                    return@TextButton
                }
                val saved = (initial ?: Bill(amountCent = cent, merchant = "", source = BillSource.MANUAL)).copy(
                    type = type,
                    amountCent = cent,
                    merchant = merchant.trim().ifEmpty { "手动记账" },
                    summary = summary.trim(),
                    category = category,
                    payMethod = payMethod.trim(),
                    isDraft = false
                )
                onSave(saved)
            }) {
                Text("保存", color = EmeraldTokens.TextPrimary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row {
                if (initial != null && onDelete != null) {
                    TextButton(onClick = { onDelete(initial.id) }) {
                        Text("删除", color = EmeraldTokens.DangerCoral)
                    }
                }
                TextButton(onClick = onDismiss) { Text("取消", color = EmeraldTokens.TextSecondary) }
            }
        }
    )
}
