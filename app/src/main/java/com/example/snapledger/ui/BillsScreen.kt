package com.example.snapledger.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import kotlinx.coroutines.coroutineScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.snapledger.collector.PaymentAccessibilityService
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillType
import com.example.snapledger.data.formatCent
import com.example.snapledger.domain.LocalRegexParser
import kotlinx.coroutines.launch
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
            val dayExp = list.filter { it.type == BillType.EXPENSE }.sumOf { it.amountCent }
            val dayRef = list.filter { it.type == BillType.REFUND }.sumOf { it.amountCent }
            val dayExpense = (dayExp - dayRef).coerceAtLeast(0L)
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

internal fun computeHomeMonthRange(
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

@Composable
fun BillsScreen(
    bills: List<Bill>,
    monthlyBudgetCent: Long,
    pendingCount: Int,
    onClickBudget: () -> Unit,
    onOpenSearch: () -> Unit,
    onEditBill: (Bill) -> Unit,
    onDeleteBill: (Long) -> Unit = {},
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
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
    val today = remember(resumeTick) { LocalDate.now(zone) }
    val currentMonth = remember(today) { YearMonth.from(today) }

    // Single O(N) pass to bucket all bills by YearMonth; switching months is O(1) with zero flicker.
    val billsByMonth = remember(bills, zone) {
        bills.groupBy { YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone)) }
    }
    val months = remember(billsByMonth, currentMonth) {
        computeHomeMonthRange(
            earliestBillMonth = billsByMonth.keys.minOrNull(),
            currentMonth = currentMonth
        )
    }

    var activeMonthKey by rememberSaveable { mutableStateOf(currentMonth.toString()) }
    val initialMonth = remember(activeMonthKey) {
        runCatching { YearMonth.parse(activeMonthKey) }.getOrDefault(currentMonth)
    }
    val initialPage = remember(months, initialMonth) {
        val idx = months.indexOf(initialMonth)
        if (idx >= 0) idx else months.lastIndex
    }
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { months.size }
    )

    // Delete mode state: entered via long-press on any bill card; shakes once then settles.
    var isDeleteMode by remember { mutableStateOf(false) }
    var shakeTrigger by remember { mutableIntStateOf(0) }
    val shakeAnim = remember { Animatable(0f) }

    BackHandler(enabled = isDeleteMode) {
        isDeleteMode = false
    }
    LaunchedEffect(shakeTrigger) {
        if (shakeTrigger > 0) {
            shakeAnim.snapTo(0f)
            shakeAnim.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 320
                    0f at 0
                    -1.1f at 55
                    1.0f at 115
                    -0.65f at 175
                    0.4f at 235
                    0f at 320
                }
            )
        }
    }

    // Anchor pager on the same YearMonth if new older history expands the range on the left.
    LaunchedEffect(months) {
        val anchored = runCatching { YearMonth.parse(activeMonthKey) }.getOrDefault(currentMonth)
        val targetIdx = months.indexOf(anchored)
        if (targetIdx >= 0 && targetIdx != pagerState.currentPage && !pagerState.isScrollInProgress) {
            pagerState.scrollToPage(targetIdx)
        }
    }
    LaunchedEffect(pagerState.settledPage) {
        months.getOrNull(pagerState.settledPage)?.let {
            activeMonthKey = it.toString()
        }
    }

    val displayedMonth = months.getOrElse(pagerState.currentPage) { currentMonth }
    val displayedMonthBills = billsByMonth[displayedMonth].orEmpty()

    LaunchedEffect(isDeleteMode, displayedMonthBills.isEmpty()) {
        if (isDeleteMode && displayedMonthBills.isEmpty()) {
            isDeleteMode = false
        }
    }

    // Swipe right -> previous month, swipe left -> next month (anchored at currentMonth on the right).
    // Header lives inside each page's LazyColumn so the whole screen scrolls under the transparent status bar.
    // Locked during delete mode so horizontal item swipe-to-delete never fights month paging.
    HorizontalPager(
        state = pagerState,
        userScrollEnabled = !isDeleteMode,
        beyondViewportPageCount = 0,
        key = { index -> months[index].toString() },
        modifier = Modifier.fillMaxSize()
    ) { pageIndex ->
        val month = months[pageIndex]
        val monthBills = billsByMonth[month].orEmpty()
        MonthBillsPage(
            month = month,
            isCurrentMonth = month == currentMonth,
            isActivePage = pageIndex == pagerState.settledPage,
            today = today,
            zone = zone,
            monthBills = monthBills,
            monthlyBudgetCent = monthlyBudgetCent,
            pendingCount = pendingCount,
            hasAccessibility = hasAccessibility,
            isDeleteMode = isDeleteMode,
            shakeDeg = shakeAnim.value,
            onEnterDeleteMode = {
                if (!isDeleteMode) {
                    isDeleteMode = true
                    shakeTrigger++
                }
            },
            onExitDeleteMode = { isDeleteMode = false },
            onDeleteBill = onDeleteBill,
            onBackToCurrentMonth = {
                scope.launch {
                    pagerState.animateScrollToPage(months.lastIndex)
                }
            },
            onOpenSearch = onOpenSearch,
            onClickBudget = onClickBudget,
            onOpenAccessibility = {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
            onEditBill = onEditBill,
            topContentPadding = contentPadding.calculateTopPadding(),
            bottomContentPadding = contentPadding.calculateBottomPadding()
        )
    }
}

@Composable
private fun MonthBillsPage(
    month: YearMonth,
    isCurrentMonth: Boolean,
    isActivePage: Boolean,
    today: LocalDate,
    zone: ZoneId,
    monthBills: List<Bill>,
    monthlyBudgetCent: Long,
    pendingCount: Int,
    hasAccessibility: Boolean,
    isDeleteMode: Boolean,
    shakeDeg: Float,
    onEnterDeleteMode: () -> Unit,
    onExitDeleteMode: () -> Unit,
    onDeleteBill: (Long) -> Unit,
    onBackToCurrentMonth: () -> Unit,
    onOpenSearch: () -> Unit,
    onClickBudget: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onEditBill: (Bill) -> Unit,
    topContentPadding: androidx.compose.ui.unit.Dp,
    bottomContentPadding: androidx.compose.ui.unit.Dp
) {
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
    val expenseCount = remember(monthBills) {
        monthBills.count { it.type == BillType.EXPENSE }
    }
    val monthBalanceCent = incomeCent - netExpenseCent

    val budgetStats = remember(monthBills, month, isCurrentMonth, monthlyBudgetCent, today) {
        if (!isCurrentMonth) return@remember null
        val bExp = monthBills.filter { it.includeInBudget && it.type == BillType.EXPENSE }.sumOf { it.amountCent }
        val bRef = monthBills.filter { it.includeInBudget && it.type == BillType.REFUND }.sumOf { it.amountCent }
        val budgetNetExpenseCent = (bExp - bRef).coerceAtLeast(0L)
        val monthBudgetRemainCent = monthlyBudgetCent - budgetNetExpenseCent

        val todayBills = monthBills.filter {
            Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() == today
        }
        val todayExp = todayBills.filter { it.includeInBudget && it.type == BillType.EXPENSE }.sumOf { it.amountCent }
        val todayRef = todayBills.filter { it.includeInBudget && it.type == BillType.REFUND }.sumOf { it.amountCent }
        val todayNet = (todayExp - todayRef).coerceAtLeast(0L)

        val daysInMonth = month.lengthOfMonth()
        val remainingDaysInclToday = (daysInMonth - today.dayOfMonth + 1).coerceAtLeast(1)
        val spentBeforeToday = (budgetNetExpenseCent - todayNet).coerceAtLeast(0L)
        val dailyQuota = if (monthlyBudgetCent > 0L) {
            ((monthlyBudgetCent - spentBeforeToday) / remainingDaysInclToday).coerceAtLeast(0L)
        } else 0L
        val todayRemain = dailyQuota - todayNet
        Triple(monthBudgetRemainCent, dailyQuota, todayRemain)
    }

    val rows = remember(monthBills, zone) {
        buildBillTimelineRows(monthBills, zone)
    }
    val monthPrefix = if (isCurrentMonth) "本月" else "${month.monthValue}月"
    val listState = rememberLazyListState()

    // Reset scrolled position to top when leaving this month so switching months always starts at the top.
    LaunchedEffect(isActivePage) {
        if (!isActivePage && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
            listState.scrollToItem(0)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topContentPadding + 6.dp,
                bottom = bottomContentPadding + 104.dp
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
                    Text(
                        text = "${month.year}年${month.monthValue}月",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.Bold,
                        color = EmeraldTokens.TextPrimary
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AnimatedVisibility(
                            visible = !isCurrentMonth && !isDeleteMode,
                            enter = fadeIn(tween(150)),
                            exit = fadeOut(tween(120))
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(EmeraldTokens.WhiteCard)
                                    .clickable(onClick = onBackToCurrentMonth)
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "回本月",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = EmeraldTokens.TextPrimary
                                )
                            }
                        }

                        AnimatedContent(
                            targetState = isDeleteMode,
                            transitionSpec = {
                                fadeIn(tween(140)) togetherWith fadeOut(tween(110))
                            },
                            label = "home_top_action"
                        ) { deleting ->
                            if (deleting) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable(onClick = onExitDeleteMode)
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "完成",
                                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = EmeraldTokens.AccentBlue
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .clickable(onClick = onOpenSearch),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Search,
                                        contentDescription = "搜索账单",
                                        tint = EmeraldTokens.TextPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            item(key = "hero_charcoal", contentType = "hero") {
                CharcoalHeroCard(
                    monthPrefix = monthPrefix,
                    isCurrentMonth = isCurrentMonth,
                    expenseCount = expenseCount,
                    netExpenseCent = netExpenseCent,
                    incomeCent = incomeCent,
                    balanceCent = monthBalanceCent,
                    monthlyBudgetCent = monthlyBudgetCent,
                    pendingCount = if (isCurrentMonth) pendingCount else 0
                )
                Spacer(Modifier.height(if (isCurrentMonth) 12.dp else 6.dp))
            }

            if (isCurrentMonth && budgetStats != null) {
                item(key = "budget_dual", contentType = "budget_dual") {
                    DualWhiteBudgetCards(
                        monthlyBudgetCent = monthlyBudgetCent,
                        monthBudgetRemainCent = budgetStats.first,
                        dailyQuotaCent = budgetStats.second,
                        todayBudgetRemainCent = budgetStats.third,
                        onClickBudget = onClickBudget
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }

            if (isCurrentMonth && !hasAccessibility) {
                item(key = "a11y_guide_banner", contentType = "guide") {
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 4.dp),
                        cornerRadius = 15.dp,
                        onClick = onOpenAccessibility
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
                            text = if (isCurrentMonth) {
                                "本月暂无消费时间线。\n付款通知会自动入账，漏单时顺手截屏即可识别，或点击右下角 + 手动记一笔。"
                            } else {
                                "${month.year}年${month.monthValue}月暂无账单记录。"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = EmeraldTokens.TextSecondary,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = rows,
                    key = { _, row ->
                        when (row) {
                            is BillListRow.DayHeader -> "h_${row.dayKey}"
                            is BillListRow.BillItem -> "b_${row.bill.id}"
                        }
                    },
                    contentType = { _, row ->
                        when (row) {
                            is BillListRow.DayHeader -> "day_header"
                            is BillListRow.BillItem -> "bill_item"
                        }
                    }
                ) { idx, row ->
                    val itemAnimModifier = Modifier.animateItem(
                        fadeInSpec = null,
                        fadeOutSpec = null,
                        placementSpec = spring(
                            dampingRatio = 0.85f,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                    when (row) {
                        is BillListRow.DayHeader -> TimelineDayHeader(row, modifier = itemAnimModifier)
                        is BillListRow.BillItem -> TimelineBillRow(
                            item = row,
                            zone = zone,
                            onClick = onEditBill,
                            modifier = itemAnimModifier,
                            isDeleteMode = isDeleteMode,
                            shakeDeg = if (idx % 2 == 0) shakeDeg else -shakeDeg,
                            onLongPress = onEnterDeleteMode,
                            onDelete = onDeleteBill
                        )
                    }
                }
            }
        }

        ScrollToTopButton(
            listState = listState,
            bottomPadding = bottomContentPadding + 86.dp,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun CharcoalHeroCard(
    monthPrefix: String,
    isCurrentMonth: Boolean,
    expenseCount: Int,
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
                    text = "${monthPrefix}支出",
                    style = MaterialTheme.typography.labelMedium,
                    color = EmeraldTokens.OnHeroSecondary
                )

                when {
                    pendingCount > 0 -> Text(
                        text = "待精析 $pendingCount 笔",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldTokens.WarningAmber
                    )
                    isCurrentMonth -> TickPaceBar(progress = usedRatio)
                    else -> Text(
                        text = "共 $expenseCount 笔",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldTokens.OnHeroSecondary
                    )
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
                        text = "${monthPrefix}收入",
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
                        text = "${monthPrefix}结余",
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
internal fun TimelineDayHeader(
    header: BillListRow.DayHeader,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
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
internal fun TimelineBillRow(
    item: BillListRow.BillItem,
    zone: ZoneId,
    onClick: (Bill) -> Unit,
    modifier: Modifier = Modifier,
    isDeleteMode: Boolean = false,
    shakeDeg: Float = 0f,
    onLongPress: (() -> Unit)? = null,
    onDelete: ((Long) -> Unit)? = null
) {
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

    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val offsetX = remember(bill.id) { Animatable(0f) }
    val exitOffsetX = remember(bill.id) { Animatable(0f) }
    val exitAlpha = remember(bill.id) { Animatable(1f) }
    var rowWidthPx by remember(bill.id) { mutableFloatStateOf(0f) }
    var cardWidthPx by remember(bill.id) { mutableFloatStateOf(0f) }
    var armedForDelete by remember(bill.id) { mutableStateOf(false) }
    var isDeleting by remember(bill.id) { mutableStateOf(false) }
    val deleteThresholdPx = with(density) { 88.dp.toPx() }
    val maxSwipePx = maxOf(cardWidthPx, with(density) { 140.dp.toPx() })

    val latestIsDeleteMode by rememberUpdatedState(isDeleteMode)
    val latestOnLongPress by rememberUpdatedState(onLongPress)
    val latestOnDelete by rememberUpdatedState(onDelete)
    val latestThresholdPx by rememberUpdatedState(deleteThresholdPx)
    val latestMaxSwipePx by rememberUpdatedState(maxSwipePx)
    var suppressClickAfterLongPress by remember(bill.id) { mutableStateOf(false) }

    var pendingOffsetPx by remember(bill.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(isDeleteMode) {
        if (!isDeleteMode && !isDeleting && (offsetX.value != 0f || pendingOffsetPx != 0f)) {
            armedForDelete = false
            pendingOffsetPx = 0f
            offsetX.snapTo(0f)
        }
        if (!isDeleteMode) {
            suppressClickAfterLongPress = false
        }
    }

    fun triggerExitAndDelete() {
        val deleteAction = latestOnDelete ?: return
        if (isDeleting) return
        isDeleting = true
        armedForDelete = false
        scope.launch {
            val targetX = -(if (rowWidthPx > 0f) rowWidthPx + 64f else 1200f)
            coroutineScope {
                launch {
                    exitOffsetX.animateTo(
                        targetValue = targetX,
                        animationSpec = tween(durationMillis = 220, easing = FastOutLinearInEasing)
                    )
                }
                launch {
                    exitAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 190, easing = FastOutLinearInEasing)
                    )
                }
            }
            deleteAction(bill.id)
        }
    }

    fun applyHorizontalDelta(dx: Float) {
        if (isDeleting) return
        val target = (pendingOffsetPx + dx).coerceIn(-latestMaxSwipePx, 0f)
        pendingOffsetPx = target
        val crossed = -target >= latestThresholdPx
        if (crossed && !armedForDelete) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        armedForDelete = crossed
        scope.launch { offsetX.snapTo(target) }
    }

    fun settleDrag(completedNormally: Boolean) {
        if (isDeleting) return
        val finalOffset = pendingOffsetPx
        if (completedNormally && latestOnDelete != null && (armedForDelete || -finalOffset >= latestThresholdPx)) {
            triggerExitAndDelete()
        } else {
            armedForDelete = false
            pendingOffsetPx = 0f
            if (finalOffset != 0f || offsetX.value != 0f) {
                scope.launch {
                    offsetX.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = 0.72f,
                            stiffness = Spring.StiffnessMedium
                        )
                    )
                }
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .onSizeChanged { rowWidthPx = it.width.toFloat() }
            .graphicsLayer {
                translationX = exitOffsetX.value
                alpha = exitAlpha.value
            },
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

        Box(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 3.5.dp)
                .onSizeChanged { cardWidthPx = it.width.toFloat() }
                .then(
                    if (onLongPress != null && onDelete != null) {
                        // Single stable pointerInput keyed only by bill.id so entering delete mode on
                        // long-press never cancels the active pointer stream — allowing the user to
                        // keep dragging left in one continuous gesture to delete on release.
                        Modifier.pointerInput(bill.id) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                pendingOffsetPx = offsetX.value
                                if (latestIsDeleteMode) {
                                    var startedLeft = false
                                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                                        if (over < 0f || offsetX.value < 0f) {
                                            startedLeft = true
                                            change.consume()
                                            applyHorizontalDelta(over)
                                        }
                                    }
                                    if (drag != null && startedLeft) {
                                        val completed = horizontalDrag(drag.id) { change ->
                                            val dx = change.positionChange().x
                                            if (dx != 0f) {
                                                change.consume()
                                                applyHorizontalDelta(dx)
                                            }
                                        }
                                        settleDrag(completed)
                                    } else if (offsetX.value < 0f) {
                                        settleDrag(completedNormally = false)
                                    }
                                } else {
                                    val longPress = awaitLongPressOrCancellation(down.id)
                                    if (longPress != null) {
                                        suppressClickAfterLongPress = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        latestOnLongPress?.invoke()
                                        longPress.consume()
                                        val completed = horizontalDrag(longPress.id) { change ->
                                            val dx = change.positionChange().x
                                            if (dx != 0f) {
                                                change.consume()
                                                applyHorizontalDelta(dx)
                                            }
                                        }
                                        settleDrag(completed)
                                    }
                                }
                            }
                        }
                    } else Modifier
                )
        ) {
            // Revealed red "删除" background while dragging left in delete mode
            if (isDeleteMode && offsetX.value < -1f) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            if (armedForDelete) EmeraldTokens.DangerCoral
                            else EmeraldTokens.DangerCoral.copy(alpha = 0.78f)
                        ),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Text(
                        text = "删除",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(end = 22.dp)
                    )
                }
            }

            // Card body (shifts left with swipe, does one subtle shake when entering delete mode)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationX = offsetX.value
                        rotationZ = shakeDeg
                    }
            ) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 15.dp,
                    onClick = {
                        if (!latestIsDeleteMode && !suppressClickAfterLongPress) {
                            onClick(bill)
                        }
                        suppressClickAfterLongPress = false
                    }
                ) {
                    val displayMerchant = remember(bill.merchant) {
                        LocalRegexParser.stripLeadingPlatformPrefix(bill.merchant)
                    }
                    val orderPlatform = remember(
                        bill.id,
                        bill.platformTag,
                        bill.merchant,
                        bill.sourceApp,
                        bill.summary,
                        bill.rawText
                    ) {
                        LocalRegexParser.detectOrderPlatform(bill)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CategoryIconBadge(category = bill.category, merchant = displayMerchant, size = 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayMerchant,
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
                                if (orderPlatform != null) {
                                    PlatformTagPill(platform = orderPlatform)
                                }
                                if (bill.isDraft) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(EmeraldTokens.WarningAmber.copy(alpha = 0.14f))
                                            .padding(horizontal = 5.dp, vertical = 0.5.dp)
                                    ) {
                                        Text(
                                            text = "草稿",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                            color = EmeraldTokens.WarningAmber
                                        )
                                    }
                                } else if (bill.sourceApp.startsWith("recurring_")) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(EmeraldTokens.TagBg)
                                            .padding(horizontal = 5.dp, vertical = 0.5.dp)
                                    ) {
                                        Text(
                                            text = "定时",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                            color = EmeraldTokens.TextSecondary
                                        )
                                    }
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

                // Top-right minus badge (red circle + white dash); oversized tap target aligned inside bounds.
                androidx.compose.animation.AnimatedVisibility(
                    visible = isDeleteMode && onDelete != null && offsetX.value > -16f,
                    enter = fadeIn(tween(150)) + scaleIn(tween(180), initialScale = 0.55f),
                    exit = fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.55f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 10.dp, y = (-10).dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    triggerExitAndDelete()
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(EmeraldTokens.DangerCoral)
                                .border(1.5.dp, Color.White, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(9.dp)
                                    .height(2.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun platformTagColor(platform: String): Color = when (platform) {
    "美团" -> Color(0xFFF5A800)
    "饿了么" -> Color(0xFF0091FF)
    "淘宝" -> Color(0xFFFF6A00)
    "天猫" -> Color(0xFFE51937)
    "京东" -> Color(0xFFE1251B)
    "拼多多" -> Color(0xFFE02E24)
    "抖音" -> Color(0xFF22262E)
    else -> EmeraldTokens.CharcoalTop
}

@Composable
internal fun PlatformTagPill(platform: String) {
    val bgColor = platformTagColor(platform)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(3.5.dp))
            .background(bgColor)
            .padding(horizontal = 4.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = platform,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.5.sp,
                lineHeight = 10.sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            fontWeight = FontWeight.Medium,
            color = Color.White
        )
    }
}
