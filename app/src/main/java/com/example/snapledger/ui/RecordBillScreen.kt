package com.example.snapledger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.BillType
import com.example.snapledger.data.DEFAULT_CATEGORIES
import com.example.snapledger.data.INCOME_CATEGORIES
import com.example.snapledger.data.ORDER_PLATFORM_OPTIONS
import com.example.snapledger.data.PLATFORM_TAG_NONE
import com.example.snapledger.data.formatCentPlain
import com.example.snapledger.domain.LocalRegexParser
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DATE_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM月dd日 HH:mm")
private val TIME_ONLY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun shouldAppendSummaryToNote(merchant: String, summary: String): Boolean {
    val s = summary.trim()
    val m = LocalRegexParser.stripLeadingPlatformPrefix(merchant).trim()
    if (s.isEmpty() || s == m || s == merchant.trim() || LocalRegexParser.isNoiseSummary(s)) return false
    if (m.length >= 2 && s.contains(m, ignoreCase = true)) return false
    return true
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordBillScreen(
    initial: Bill?,
    onClose: () -> Unit,
    onSave: (bill: Bill, keepOpen: Boolean) -> Unit,
    onDelete: ((Long) -> Unit)? = null,
    expenseCategories: List<String> = DEFAULT_CATEGORIES,
    incomeCategories: List<String> = INCOME_CATEGORIES
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val zone = remember { ZoneId.systemDefault() }

    var type by remember(initial) { mutableStateOf(initial?.type ?: BillType.EXPENSE) }
    var amountText by remember(initial) { mutableStateOf(initial?.let { formatCentPlain(it.amountCent) } ?: "") }
    var noteText by remember(initial) {
        val cleanInitialMerchant = initial?.merchant?.let { LocalRegexParser.stripLeadingPlatformPrefix(it) }.orEmpty()
        mutableStateOf(
            when {
                initial == null -> ""
                shouldAppendSummaryToNote(cleanInitialMerchant, initial.summary) -> "$cleanInitialMerchant ${initial.summary}"
                else -> cleanInitialMerchant
            }
        )
    }
    var category by remember(initial) { mutableStateOf(initial?.category ?: "交通") }
    var selectedPlatform by remember(initial) {
        mutableStateOf(initial?.let { LocalRegexParser.detectOrderPlatform(it) })
    }
    var occurredAt by remember(initial) {
        mutableLongStateOf(initial?.occurredAt ?: System.currentTimeMillis())
    }
    var showDatePicker by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Intercept system back gesture to return to previous screen instead of exiting app
    BackHandler {
        if (showDatePicker) {
            showDatePicker = false
        } else {
            keyboardController?.hide()
            onClose()
        }
    }

    LaunchedEffect(Unit) {
        delay(120)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    val dateTimeLabel = remember(occurredAt) {
        val zdt = Instant.ofEpochMilli(occurredAt).atZone(zone)
        val today = LocalDate.now(zone)
        when (zdt.toLocalDate()) {
            today -> "今天 ${zdt.format(TIME_ONLY_FMT)}"
            today.minusDays(1) -> "昨天 ${zdt.format(TIME_ONLY_FMT)}"
            else -> zdt.format(DATE_TIME_FMT)
        }
    }

    fun submit(keepOpen: Boolean) {
        val cent = LocalRegexParser.yuanStringToCent(amountText)
        if (cent == null || cent <= 0L) {
            errorMsg = "请输入大于 0 的金额"
            return
        }
        val cleanNote = noteText.trim()
        val finalMerchant = cleanNote.ifEmpty { category }
        val finalSummary = if (cleanNote.isNotEmpty() && cleanNote != finalMerchant) cleanNote else ""
        val finalPlatformTag = when {
            selectedPlatform != null -> selectedPlatform!!
            initial != null && LocalRegexParser.detectOrderPlatform(
                merchant = finalMerchant,
                sourceApp = initial.sourceApp,
                summary = finalSummary,
                rawText = initial.rawText
            ) != null -> PLATFORM_TAG_NONE
            else -> ""
        }
        val saved = (initial ?: Bill(amountCent = cent, merchant = finalMerchant, source = BillSource.MANUAL)).copy(
            type = type,
            amountCent = cent,
            merchant = finalMerchant,
            summary = finalSummary,
            category = category,
            payMethod = initial?.payMethod ?: "",
            occurredAt = occurredAt,
            isDraft = false,
            includeInBudget = initial?.includeInBudget ?: true,
            platformTag = finalPlatformTag
        )
        onSave(saved, keepOpen)
        if (keepOpen) {
            amountText = ""
            noteText = ""
            selectedPlatform = null
            errorMsg = null
            occurredAt = System.currentTimeMillis()
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        EmeraldBackdrop {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // Row 1: Top bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Icon(
                            imageVector = AppIcons.Close,
                            contentDescription = "关闭",
                            tint = EmeraldTokens.TextPrimary
                        )
                    }
                    Text(
                        text = if (initial == null) "记一笔" else "编辑账单",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldTokens.TextPrimary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                // Row 2: [支出 | 收入 | 其他] + [今天 HH:mm]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        TypeTabItem("支出", type == BillType.EXPENSE) { type = BillType.EXPENSE }
                        TypeTabItem("收入", type == BillType.INCOME) { type = BillType.INCOME }
                        TypeTabItem("其他", type == BillType.REFUND) { type = BillType.REFUND }
                    }

                    GlassCard(
                        cornerRadius = 18.dp,
                        onClick = {
                            keyboardController?.hide()
                            showDatePicker = true
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.CalendarToday,
                                contentDescription = "选择时间",
                                tint = EmeraldTokens.TextSecondary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = dateTimeLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = EmeraldTokens.TextPrimary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                // Middle content
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Amount + clean full-width note card (no payMethod chip)
                    GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "¥",
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = EmeraldTokens.TextPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (amountText.isEmpty()) {
                                        Text(
                                            text = "0.00",
                                            style = TextStyle(
                                                fontSize = 34.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = EmeraldTokens.TextMuted,
                                                fontFeatureSettings = "tnum"
                                            )
                                        )
                                    }
                                    BasicTextField(
                                        value = amountText,
                                        onValueChange = { raw ->
                                            val filtered = raw.filter { it.isDigit() || it == '.' }
                                            if (filtered.count { it == '.' } <= 1) {
                                                amountText = filtered
                                                errorMsg = null
                                            }
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(
                                            fontSize = 34.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = EmeraldTokens.TextPrimary,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        cursorBrush = SolidColor(EmeraldTokens.CharcoalTop),
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Decimal,
                                            imeAction = ImeAction.Done
                                        ),
                                        keyboardActions = KeyboardActions(onDone = { submit(keepOpen = false) }),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(focusRequester)
                                    )
                                }
                            }

                            if (errorMsg != null) {
                                Spacer(Modifier.height(4.dp))
                                Text(errorMsg!!, color = EmeraldTokens.DangerCoral, style = MaterialTheme.typography.labelSmall)
                            }

                            Spacer(Modifier.height(10.dp))
                            HorizontalDivider(color = EmeraldTokens.Divider)
                            Spacer(Modifier.height(10.dp))

                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (noteText.isEmpty()) {
                                    Text(
                                        text = "点击添加备注",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = EmeraldTokens.TextMuted
                                    )
                                }
                                BasicTextField(
                                    value = noteText,
                                    onValueChange = { noteText = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = EmeraldTokens.TextPrimary
                                    ),
                                    cursorBrush = SolidColor(EmeraldTokens.CharcoalTop),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // Dynamic category 5-column icon grid with soft translucent colored ring on selection
                    GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            val baseCats = if (type == BillType.INCOME) incomeCategories.ifEmpty { INCOME_CATEGORIES }
                            else expenseCategories.ifEmpty { DEFAULT_CATEGORIES }
                            val displayCats = if (category.isNotBlank() && category !in baseCats) baseCats + category else baseCats
                            val rows = displayCats.chunked(5)
                            for (rowCats in rows) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    for (cat in rowCats) {
                                        val selected = category == cat
                                        val accent = categoryAccentColor(cat)
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable { category = cat }
                                                .padding(vertical = 4.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(46.dp)
                                                    .clip(CircleShape)
                                                    .then(
                                                        if (selected) {
                                                            Modifier
                                                                .background(accent.copy(alpha = 0.08f))
                                                                .border(2.dp, accent.copy(alpha = 0.34f), CircleShape)
                                                        } else Modifier
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                CategoryIconBadge(category = cat, size = 38.dp)
                                            }
                                            Text(
                                                text = cat,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                color = if (selected) accent else EmeraldTokens.TextSecondary
                                            )
                                        }
                                    }
                                    repeat(5 - rowCats.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    // Single-select platform tag card (tap again or tap "清除" to clear)
                    GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "平台标签",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = EmeraldTokens.TextSecondary
                                )
                                if (selectedPlatform != null) {
                                    Text(
                                        text = "清除",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldTokens.TextMuted,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { selectedPlatform = null }
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val platformOptions = remember(selectedPlatform) {
                                    val cur = selectedPlatform
                                    if (cur != null && cur !in ORDER_PLATFORM_OPTIONS) {
                                        ORDER_PLATFORM_OPTIONS + cur
                                    } else ORDER_PLATFORM_OPTIONS
                                }
                                for (platform in platformOptions) {
                                    val selected = selectedPlatform == platform
                                    val activeBg = platformTagColor(platform)
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) activeBg else EmeraldTokens.TagBg)
                                            .clickable {
                                                selectedPlatform = if (selected) null else platform
                                            }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = platform,
                                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (selected) Color.White else EmeraldTokens.TextSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom action bar floating above system keyboard
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EmeraldTokens.CanvasBg)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (initial == null) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(EmeraldTokens.WhiteCard)
                                .clickable { submit(keepOpen = true) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "再记一笔",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldTokens.TextPrimary
                            )
                        }
                    } else if (onDelete != null) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(EmeraldTokens.DangerCoral.copy(alpha = 0.12f))
                                .clickable { onDelete(initial.id) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "删除",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldTokens.DangerCoral
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1.4f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(EmeraldTokens.CharcoalTop)
                            .clickable { submit(keepOpen = false) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "完成",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // Custom floating bottom wheel Date/Time Picker sheet
        if (showDatePicker) {
            WheelDateTimeSheet(
                initialMillis = occurredAt,
                zone = zone,
                onDismiss = { showDatePicker = false },
                onConfirm = { newMillis ->
                    occurredAt = newMillis
                    showDatePicker = false
                }
            )
        }
    }
}

@Composable
internal fun WheelDateTimeSheet(
    initialMillis: Long,
    zone: ZoneId,
    showTimeToggle: Boolean = true,
    sheetTitle: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val initZdt = remember(initialMillis) { Instant.ofEpochMilli(initialMillis).atZone(zone) }
    val years = remember { (2020..2035).toList() }
    val months = remember { (1..12).toList() }

    var selectedYear by remember { mutableIntStateOf(initZdt.year) }
    var selectedMonth by remember { mutableIntStateOf(initZdt.monthValue) }
    var selectedDay by remember { mutableIntStateOf(initZdt.dayOfMonth) }
    var selectedHour by remember { mutableIntStateOf(if (showTimeToggle) initZdt.hour else 9) }
    var selectedMinute by remember { mutableIntStateOf(if (showTimeToggle) initZdt.minute else 0) }
    var editingTime by remember { mutableStateOf(false) }

    BackHandler {
        if (showTimeToggle && editingTime) {
            editingTime = false
        } else {
            onDismiss()
        }
    }

    val maxDay = remember(selectedYear, selectedMonth) {
        YearMonth.of(selectedYear, selectedMonth).lengthOfMonth()
    }
    if (selectedDay > maxDay) selectedDay = maxDay
    val days = remember(maxDay) { (1..maxDay).toList() }
    val hours = remember { (0..23).toList() }
    val minutes = remember { (0..59).toList() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x55000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            cornerRadius = 28.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = sheetTitle ?: if (editingTime) "编辑时刻" else "编辑日期",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = EmeraldTokens.TextPrimary
                )

                Spacer(Modifier.height(14.dp))

                if (!editingTime) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        WheelColumn(
                            items = years,
                            selected = selectedYear,
                            unit = "年",
                            onSelect = { selectedYear = it },
                            modifier = Modifier.weight(1.1f)
                        )
                        WheelColumn(
                            items = months,
                            selected = selectedMonth,
                            unit = "月",
                            onSelect = { selectedMonth = it },
                            modifier = Modifier.weight(1f)
                        )
                        WheelColumn(
                            items = days,
                            selected = selectedDay,
                            unit = "日",
                            onSelect = { selectedDay = it },
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        WheelColumn(
                            items = hours,
                            selected = selectedHour,
                            unit = "时",
                            zeroPad = true,
                            onSelect = { selectedHour = it },
                            modifier = Modifier.weight(1f)
                        )
                        WheelColumn(
                            items = minutes,
                            selected = selectedMinute,
                            unit = "分",
                            zeroPad = true,
                            onSelect = { selectedMinute = it },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                if (showTimeToggle) {
                    HorizontalDivider(color = EmeraldTokens.Divider)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingTime = !editingTime }
                            .padding(vertical = 14.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (editingTime) "日期" else "时刻",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = EmeraldTokens.TextPrimary
                        )
                        Text(
                            text = if (editingTime) {
                                "${selectedYear}年${selectedMonth}月${selectedDay}日 ›"
                            } else {
                                String.format(Locale.US, "%02d:%02d ›", selectedHour, selectedMinute)
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            color = EmeraldTokens.TextSecondary
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                } else {
                    Spacer(Modifier.height(10.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(23.dp))
                            .background(EmeraldTokens.TagBg)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "取消",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = EmeraldTokens.TextPrimary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(23.dp))
                            .background(EmeraldTokens.AccentBlue)
                            .clickable {
                                val safeDay = selectedDay.coerceAtMost(YearMonth.of(selectedYear, selectedMonth).lengthOfMonth())
                                val millis = LocalDate.of(selectedYear, selectedMonth, safeDay)
                                    .atTime(selectedHour, selectedMinute)
                                    .atZone(zone)
                                    .toInstant()
                                    .toEpochMilli()
                                onConfirm(millis)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "确认",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WheelColumn(
    items: List<Int>,
    selected: Int,
    unit: String,
    zeroPad: Boolean = false,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val itemHeight = 42.dp
    val initialIdx = items.indexOf(selected).coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIdx)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)

    val centeredIndex by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val viewportCenter = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
            layout.visibleItemsInfo.minByOrNull { info ->
                kotlin.math.abs((info.offset + info.size / 2) - viewportCenter)
            }?.index ?: initialIdx
        }
    }

    LaunchedEffect(centeredIndex, items) {
        items.getOrNull(centeredIndex)?.let { value ->
            if (value != selected) onSelect(value)
        }
    }

    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(vertical = itemHeight),
        modifier = modifier.height(itemHeight * 3),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(
            count = items.size,
            key = { idx -> items[idx] },
            contentType = { "wheel_item" }
        ) { idx ->
            val value = items[idx]
            val isCenter = idx == centeredIndex
            val numStr = if (zeroPad) String.format(Locale.US, "%02d", value) else value.toString()
            Box(
                modifier = Modifier.height(itemHeight),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = numStr,
                        style = TextStyle(
                            fontSize = if (isCenter) 22.sp else 16.sp,
                            fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCenter) EmeraldTokens.AccentBlue else EmeraldTokens.TextMuted,
                            fontFeatureSettings = "tnum"
                        )
                    )
                    if (isCenter) {
                        Text(
                            text = unit,
                            style = TextStyle(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldTokens.AccentBlue
                            ),
                            modifier = Modifier.padding(top = 2.dp, start = 1.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TypeTabItem(label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) EmeraldTokens.TextPrimary else EmeraldTokens.TextSecondary
        )
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .width(18.dp)
                .height(3.dp)
                .clip(CircleShape)
                .background(if (selected) EmeraldTokens.CharcoalTop else Color.Transparent)
        )
    }
}
