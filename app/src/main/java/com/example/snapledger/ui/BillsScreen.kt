package com.example.snapledger.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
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
import com.example.snapledger.domain.BillListRow
import com.example.snapledger.domain.HomeExpenseSeries
import com.example.snapledger.domain.LocalRegexParser
import com.example.snapledger.domain.buildBillTimelineRows
import com.example.snapledger.domain.computeHomeExpenseSeries
import com.example.snapledger.domain.computeHomeMonthRange
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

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
    val appSettings by com.example.snapledger.SnapLedgerApp.settings.settingsFlow.collectAsState()
    val hideIncomeBalance = appSettings.hideIncomeBalance
    val onToggleHideIncomeBalance: () -> Unit = {
        val latest = com.example.snapledger.SnapLedgerApp.settings.current()
        com.example.snapledger.SnapLedgerApp.settings.save(
            latest.copy(hideIncomeBalance = !latest.hideIncomeBalance)
        )
    }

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
            hideIncomeBalance = hideIncomeBalance,
            onToggleHideIncomeBalance = onToggleHideIncomeBalance,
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
    hideIncomeBalance: Boolean,
    onToggleHideIncomeBalance: () -> Unit,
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

    val budgetRemainCent = remember(monthBills, isCurrentMonth, monthlyBudgetCent) {
        if (!isCurrentMonth || monthlyBudgetCent <= 0L) return@remember null
        val bExp = monthBills.filter { it.includeInBudget && it.type == BillType.EXPENSE }.sumOf { it.amountCent }
        val bRef = monthBills.filter { it.includeInBudget && it.type == BillType.REFUND }.sumOf { it.amountCent }
        monthlyBudgetCent - (bExp - bRef).coerceAtLeast(0L)
    }

    val expenseSeries = remember(monthBills, month, today, zone, monthlyBudgetCent) {
        computeHomeExpenseSeries(
            monthBills = monthBills,
            month = month,
            today = today,
            zone = zone,
            monthlyBudgetCent = monthlyBudgetCent
        )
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                val skyBottom = (size.height * 0.44f).coerceAtLeast(360.dp.toPx())
                drawRect(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xFFE1EEF9),
                            0.52f to Color(0xFFEEF4FB),
                            1.0f to EmeraldTokens.CanvasBg
                        ),
                        startY = 0f,
                        endY = skyBottom
                    )
                )
            }
    ) {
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
                        color = EmeraldTokens.CharcoalTop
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
                                    color = EmeraldTokens.CharcoalTop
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
                                        tint = EmeraldTokens.CharcoalTop,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            item(key = "hero_overview", contentType = "hero") {
                HomeExpenseHero(
                    monthPrefix = monthPrefix,
                    isCurrentMonth = isCurrentMonth,
                    isActivePage = isActivePage,
                    expenseCount = expenseCount,
                    netExpenseCent = netExpenseCent,
                    incomeCent = incomeCent,
                    balanceCent = monthBalanceCent,
                    monthlyBudgetCent = monthlyBudgetCent,
                    budgetRemainCent = budgetRemainCent,
                    hideIncomeBalance = hideIncomeBalance,
                    onToggleHideIncomeBalance = onToggleHideIncomeBalance,
                    series = expenseSeries,
                    pendingCount = if (isCurrentMonth) pendingCount else 0,
                    onClickBudget = onClickBudget
                )
                Spacer(Modifier.height(10.dp))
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
private fun HomeExpenseHero(
    monthPrefix: String,
    isCurrentMonth: Boolean,
    isActivePage: Boolean,
    expenseCount: Int,
    netExpenseCent: Long,
    incomeCent: Long,
    balanceCent: Long,
    monthlyBudgetCent: Long,
    budgetRemainCent: Long?,
    hideIncomeBalance: Boolean,
    onToggleHideIncomeBalance: () -> Unit,
    series: HomeExpenseSeries,
    pendingCount: Int,
    onClickBudget: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${monthPrefix}支出",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                color = EmeraldTokens.CharcoalTop
            )

            when {
                pendingCount > 0 -> Text(
                    text = "待精析 $pendingCount 笔",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldTokens.WarningAmber
                )
                !isCurrentMonth -> Text(
                    text = "共 $expenseCount 笔",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldTokens.TextMuted
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        TabularAmountText(
            text = "¥${formatCent(netExpenseCent)}",
            style = MaterialTheme.typography.headlineLarge.copy(
                fontSize = 36.sp,
                letterSpacing = (-0.5).sp
            ),
            color = EmeraldTokens.CharcoalTop,
            fontWeight = FontWeight.ExtraBold
        )

        Spacer(Modifier.height(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleHideIncomeBalance),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (hideIncomeBalance) AppIcons.VisibilityOff else AppIcons.Visibility,
                    contentDescription = if (hideIncomeBalance) "显示收入和结余" else "隐藏收入和结余",
                    tint = EmeraldTokens.TextMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
            TabularAmountText(
                text = if (hideIncomeBalance) "收入 ****" else "收入 ¥${formatCent(incomeCent)}",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                color = EmeraldTokens.Emerald,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "·",
                style = MaterialTheme.typography.labelMedium,
                color = EmeraldTokens.TextMuted
            )
            TabularAmountText(
                text = if (hideIncomeBalance) {
                    "结余 ****"
                } else {
                    "结余 ${if (balanceCent < 0) "-" else ""}¥${formatCent(kotlin.math.abs(balanceCent))}"
                },
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                color = when {
                    hideIncomeBalance -> EmeraldTokens.TextSecondary
                    balanceCent >= 0 -> EmeraldTokens.TextSecondary
                    else -> EmeraldTokens.DangerCoral
                },
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = if (isCurrentMonth) {
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onClickBudget)
                        .padding(horizontal = 2.dp, vertical = 2.dp)
                } else Modifier
            ) {
                Text(
                    text = if (isCurrentMonth) "本月剩余" else "${monthPrefix}累计",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = EmeraldTokens.TextMuted
                )

                if (isCurrentMonth && budgetRemainCent != null && monthlyBudgetCent > 0L) {
                    val remainRatio = (budgetRemainCent.toFloat() / monthlyBudgetCent.toFloat()).coerceIn(0f, 1f)
                    val statusColor = when {
                        budgetRemainCent < 0L -> EmeraldTokens.DangerCoral
                        remainRatio < 0.25f -> EmeraldTokens.WarningAmber
                        else -> EmeraldTokens.Emerald
                    }
                    TabularAmountText(
                        text = "${if (budgetRemainCent < 0L) "-" else ""}¥${formatCent(kotlin.math.abs(budgetRemainCent))}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        color = statusColor,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (isCurrentMonth) {
                val budgetText = if (series.dailyBudgetCent > 0L) {
                    "日均预算 ¥${formatCent(series.dailyBudgetCent)}"
                } else {
                    "设置月预算"
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onClickBudget)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    TabularAmountText(
                        text = budgetText,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        color = EmeraldTokens.TextSecondary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        CumulativeExpenseSparkline(
            series = series,
            isActivePage = isActivePage,
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
        )
    }
}

@Composable
private fun CumulativeExpenseSparkline(
    series: HomeExpenseSeries,
    isActivePage: Boolean,
    modifier: Modifier = Modifier
) {
    val drawProgress = remember { Animatable(0f) }
    val textMeasurer = rememberTextMeasurer()

    // Replays left-to-right on launch, tab return (re-composition), and month swipe settle.
    // Does not hook ON_RESUME so unlocking or returning from background won't re-flash.
    LaunchedEffect(isActivePage) {
        if (isActivePage) {
            drawProgress.snapTo(0f)
            drawProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing)
            )
        } else {
            drawProgress.snapTo(0f)
        }
    }

    val labelStyle = remember {
        TextStyle(
            fontSize = 10.5.sp,
            color = EmeraldTokens.TextMuted,
            fontFeatureSettings = "tnum"
        )
    }
    val lineColor = EmeraldTokens.AccentBlue
    val values = series.cumulativeDailyCent
    val totalDays = series.totalDaysInMonth.coerceAtLeast(2)
    val lastDay = series.lastActiveDay.coerceIn(1, totalDays)

    val majorDays = remember(totalDays) {
        listOf(1, 10, 20, totalDays)
    }

    Canvas(modifier = modifier) {
        val padX = 4.dp.toPx()
        val chartW = (size.width - padX * 2f).coerceAtLeast(1f)
        val topPad = 6.dp.toPx()
        val axisBottomPad = 24.dp.toPx()
        val baselineY = (size.height - axisBottomPad).coerceAtLeast(topPad + 1f)
        val plotH = (baselineY - topPad).coerceAtLeast(1f)
        val dayDenom = (totalDays - 1).toFloat()

        fun xForDay(day: Int): Float =
            padX + ((day - 1).coerceIn(0, totalDays - 1) / dayDenom) * chartW

        val baselineColor = Color(0x1C181B22)
        val minorTickColor = Color(0x14181B22)
        val majorTickColor = Color(0x30181B22)

        // Full-month ruler baseline and sparse major ticks (1日 / 10日 / 20日 / 月底).
        drawLine(
            color = baselineColor,
            start = Offset(padX, baselineY),
            end = Offset(padX + chartW, baselineY),
            strokeWidth = 0.8.dp.toPx()
        )
        val minorTickH = 3.dp.toPx()
        val majorTickH = 5.5.dp.toPx()
        for (d in 1..totalDays) {
            val x = xForDay(d)
            val isMajor = d in majorDays
            drawLine(
                color = if (isMajor) majorTickColor else minorTickColor,
                start = Offset(x, baselineY - if (isMajor) majorTickH else minorTickH),
                end = Offset(x, baselineY),
                strokeWidth = 0.8.dp.toPx()
            )
        }

        val maxVal = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
        val headroomMax = maxVal.toFloat() * 1.12f
        val linePath = Path()
        val fillPath = Path()

        fun yForValue(v: Long): Float =
            (baselineY - (v.toFloat() / headroomMax) * plotH).coerceIn(topPad, baselineY)

        val firstY = yForValue(values.firstOrNull() ?: 0L)
        linePath.moveTo(xForDay(1), firstY)
        fillPath.moveTo(xForDay(1), baselineY)
        fillPath.lineTo(xForDay(1), firstY)

        for (idx in 1 until values.size) {
            val day = idx + 1
            val x = xForDay(day)
            val y = yForValue(values[idx])
            linePath.lineTo(x, y)
            fillPath.lineTo(x, y)
        }
        val endX = xForDay(lastDay)
        fillPath.lineTo(endX, baselineY)
        fillPath.close()

        val progress = drawProgress.value
        if (progress > 0f && lastDay >= 1) {
            val clipRight = if (lastDay == 1) {
                padX + 2.dp.toPx() * progress
            } else {
                padX + (endX - padX) * progress
            }
            clipRect(left = 0f, top = 0f, right = clipRight, bottom = baselineY + 2.dp.toPx()) {
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            lineColor.copy(alpha = 0.22f),
                            lineColor.copy(alpha = 0.0f)
                        ),
                        startY = topPad,
                        endY = baselineY
                    )
                )
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
        }

        val labelTopY = baselineY + 7.dp.toPx()
        for (d in majorDays) {
            val measured = textMeasurer.measure("${d}日", style = labelStyle)
            val tickX = xForDay(d)
            val drawX = when (d) {
                1 -> padX
                totalDays -> (padX + chartW - measured.size.width).coerceAtLeast(padX)
                else -> (tickX - measured.size.width / 2f).coerceIn(padX, size.width - padX - measured.size.width)
            }
            drawText(measured, topLeft = Offset(drawX, labelTopY))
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
