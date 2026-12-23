package com.example.snapledger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.snapledger.data.AppSettings
import com.example.snapledger.data.BillType
import com.example.snapledger.data.DEFAULT_CATEGORIES
import com.example.snapledger.data.DailySubMode
import com.example.snapledger.data.INCOME_CATEGORIES
import com.example.snapledger.data.RecurringBill
import com.example.snapledger.data.RecurringCycle
import com.example.snapledger.data.RecurringEndMode
import com.example.snapledger.data.WEEKDAY_LABELS
import com.example.snapledger.data.formatCent
import com.example.snapledger.data.formatCentPlain
import com.example.snapledger.domain.LocalRegexParser
import com.example.snapledger.domain.RecurringBillRunner
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val CN_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年MM月dd日")

private enum class DatePickerTarget {
    START,
    END
}

@Composable
fun RecurringBillsScreen(
    settings: AppSettings,
    onSaveSettings: (AppSettings) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var creatingNew by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<RecurringBill?>(null) }
    var bannerTip by remember { mutableStateOf("") }

    if (creatingNew || editingRule != null) {
        RecurringBillEditorPage(
            initial = editingRule,
            onClose = {
                creatingNew = false
                editingRule = null
            },
            onSave = { savedRule ->
                val updatedList = if (editingRule != null) {
                    settings.recurringBills.map { if (it.id == savedRule.id) savedRule else it }
                } else {
                    val nextId = (settings.recurringBills.maxOfOrNull { it.id } ?: 0L) + 1L
                    settings.recurringBills + savedRule.copy(id = nextId)
                }
                onSaveSettings(settings.copy(recurringBills = updatedList))
                val ran = RecurringBillRunner.runDue(context)
                bannerTip = if (ran > 0) "已保存并自动记入 $ran 笔到期账单" else "定时规则已保存，将在到期日自动记账"
                creatingNew = false
                editingRule = null
            },
            onDelete = editingRule?.let { target ->
                {
                    val updatedList = settings.recurringBills.filterNot { it.id == target.id }
                    onSaveSettings(settings.copy(recurringBills = updatedList))
                    bannerTip = "已删除「${target.displayTitle()}」"
                    creatingNew = false
                    editingRule = null
                }
            }
        )
        return
    }

    BackHandler(onBack = onClose)

    Box(modifier = Modifier.fillMaxSize()) {
        EmeraldBackdrop {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Top Bar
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
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            tint = EmeraldTokens.TextPrimary
                        )
                    }
                    Text(
                        text = "定时记账",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldTokens.TextPrimary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    TextButton(
                        onClick = {
                            val count = RecurringBillRunner.runDue(context)
                            bannerTip = if (count > 0) "已执行 $count 笔到期定时记账" else "当前暂无新的到期定时账单"
                        },
                        modifier = Modifier.align(Alignment.CenterEnd)
                    ) {
                        Text(
                            text = "立即检查",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = EmeraldTokens.AccentBlue
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (bannerTip.isNotBlank()) {
                        GlassCard(modifier = Modifier.fillMaxWidth(), hero = true, cornerRadius = 14.dp) {
                            Text(
                                text = bannerTip,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldTokens.OnHeroPrimary
                            )
                        }
                    }

                    if (settings.recurringBills.isEmpty()) {
                        GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "暂无定时记账规则",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = EmeraldTokens.TextPrimary
                                )
                                Text(
                                    text = "支持按天（每天/工作日）、按周、按月定时记录固定收支，并严格从你设定的开始日期起算。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldTokens.TextSecondary
                                )
                            }
                        }
                    } else {
                        val sorted = settings.recurringBills.sortedWith(
                            compareByDescending<RecurringBill> { it.enabled }
                                .thenBy { if (it.type == BillType.INCOME) 0 else 1 }
                                .thenBy { it.id }
                        )
                        for (rule in sorted) {
                            RecurringRuleCard(
                                rule = rule,
                                onClick = { editingRule = rule },
                                onToggleEnabled = { enabled ->
                                    val todayStr = LocalDate.now().toString()
                                    val updated = settings.recurringBills.map { item ->
                                        if (item.id == rule.id) {
                                            val start = if (enabled && item.startDate.isBlank()) todayStr else item.startDate
                                            item.copy(enabled = enabled, startDate = start)
                                        } else item
                                    }
                                    onSaveSettings(settings.copy(recurringBills = updated))
                                    if (enabled) {
                                        RecurringBillRunner.runDue(context)
                                    }
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                }

                // Bottom Add Button
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EmeraldTokens.CanvasBg)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(EmeraldTokens.CharcoalTop)
                            .clickable {
                                editingRule = null
                                creatingNew = true
                            },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "新增定时记账",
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
private fun RecurringRuleCard(
    rule: RecurringBill,
    onClick: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    val isIncome = rule.type == BillType.INCOME
    val sign = if (isIncome) "+" else "-"
    val amountColor = if (isIncome) EmeraldTokens.Emerald else EmeraldTokens.TextPrimary
    val rangeText = buildString {
        append(rule.cycleSummaryText())
        if (rule.startDate.isNotBlank()) {
            append(" · ${rule.startDate} 起")
        }
        if (rule.endMode == RecurringEndMode.ON_DATE && rule.endDate.isNotBlank()) {
            append(" 至 ${rule.endDate}")
        }
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 17.dp,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CategoryIconBadge(
                category = rule.category,
                merchant = rule.displayTitle(),
                size = 38.dp
            )
            Spacer(Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = rule.displayTitle(),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldTokens.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    SmallRuleBadge(
                        label = if (isIncome) "收入" else "支出",
                        bg = if (isIncome) EmeraldTokens.Emerald.copy(alpha = 0.13f) else EmeraldTokens.TagBg,
                        fg = if (isIncome) EmeraldTokens.Emerald else EmeraldTokens.TextSecondary
                    )
                    if (!isIncome && !rule.includeInBudget) {
                        SmallRuleBadge(
                            label = "不计预算",
                            bg = EmeraldTokens.TagBg,
                            fg = EmeraldTokens.TextMuted
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${rule.category} · $rangeText",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = EmeraldTokens.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                TabularAmountText(
                    text = "${sign}¥${formatCent(rule.amountCent)}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp),
                    fontWeight = FontWeight.Bold,
                    color = amountColor
                )
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = onToggleEnabled
                )
            }
        }
    }
}

@Composable
private fun SmallRuleBadge(label: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            fontWeight = FontWeight.Medium,
            color = fg
        )
    }
}

@Composable
private fun RecurringBillEditorPage(
    initial: RecurringBill?,
    onClose: () -> Unit,
    onSave: (RecurringBill) -> Unit,
    onDelete: (() -> Unit)?
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }

    var type by remember(initial) {
        mutableStateOf(if (initial?.type == BillType.INCOME) BillType.INCOME else BillType.EXPENSE)
    }
    var amountText by remember(initial) {
        mutableStateOf(initial?.let { formatCentPlain(it.amountCent) } ?: "")
    }
    var noteText by remember(initial) {
        mutableStateOf(initial?.note?.ifBlank { initial.title } ?: "")
    }
    var category by remember(initial) {
        mutableStateOf(
            initial?.category ?: if (initial?.type == BillType.INCOME) "工资" else "住房"
        )
    }
    var includeInBudget by remember(initial) {
        mutableStateOf(initial?.includeInBudget ?: true)
    }
    var cycle by remember(initial) {
        mutableStateOf(initial?.cycle ?: RecurringCycle.MONTHLY)
    }
    var dailyMode by remember(initial) {
        mutableStateOf(initial?.dailyMode ?: DailySubMode.EVERY_DAY)
    }
    var dayOfWeek by remember(initial) {
        mutableIntStateOf(initial?.dayOfWeek ?: today.dayOfWeek.value)
    }
    var dayOfMonth by remember(initial) {
        mutableIntStateOf(initial?.dayOfMonth ?: today.dayOfMonth)
    }
    var startDate by remember(initial) {
        val parsed = initial?.startDate
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        mutableStateOf(parsed ?: today)
    }
    var endMode by remember(initial) {
        mutableStateOf(initial?.endMode ?: RecurringEndMode.NEVER)
    }
    var endDate by remember(initial) {
        val parsed = initial?.endDate
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        mutableStateOf(parsed ?: today.plusMonths(6))
    }

    var activeDatePicker by remember { mutableStateOf<DatePickerTarget?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    BackHandler {
        if (activeDatePicker != null) {
            activeDatePicker = null
        } else {
            keyboardController?.hide()
            onClose()
        }
    }

    fun submit() {
        val cent = LocalRegexParser.yuanStringToCent(amountText)
        if (cent == null || cent <= 0L) {
            errorMsg = "请输入大于 0 的金额"
            return
        }
        if (endMode == RecurringEndMode.ON_DATE && endDate.isBefore(startDate)) {
            errorMsg = "结束日期不能早于开始日期"
            return
        }

        val cleanNote = noteText.trim()
        val displayTitle = cleanNote.ifEmpty { category }
        val newStartStr = startDate.toString()
        val resetCursor = initial == null || (initial.startDate.isNotBlank() && newStartStr < initial.startDate)

        val saved = RecurringBill(
            id = initial?.id ?: 0L,
            title = displayTitle,
            amountCent = cent,
            category = category,
            type = type,
            dayOfMonth = dayOfMonth.coerceIn(1, 31),
            payMethod = initial?.payMethod ?: "",
            enabled = initial?.enabled ?: true,
            lastAppliedMonth = if (resetCursor) "" else initial?.lastAppliedMonth.orEmpty(),
            note = cleanNote,
            includeInBudget = if (type == BillType.EXPENSE) includeInBudget else true,
            cycle = cycle,
            dailyMode = dailyMode,
            dayOfWeek = dayOfWeek.coerceIn(1, 7),
            startDate = newStartStr,
            endMode = endMode,
            endDate = if (endMode == RecurringEndMode.ON_DATE) endDate.toString() else "",
            lastAppliedDate = if (resetCursor) "" else initial?.lastAppliedDate.orEmpty()
        )
        keyboardController?.hide()
        onSave(saved)
    }

    val currentSettings = com.example.snapledger.SnapLedgerApp.settings.current()
    val baseCategories = currentSettings.categoriesForType(type)
    val categories = if (category.isNotBlank() && category !in baseCategories) baseCategories + category else baseCategories

    Box(modifier = Modifier.fillMaxSize()) {
        EmeraldBackdrop {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // Top Bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    IconButton(
                        onClick = {
                            keyboardController?.hide()
                            onClose()
                        },
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = EmeraldTokens.TextPrimary
                        )
                    }
                    Text(
                        text = if (initial == null) "新增定时记账" else "编辑定时记账",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldTokens.TextPrimary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                // Type Switcher: [支出 | 收入]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RecurringTypeTab("支出", type == BillType.EXPENSE) {
                        type = BillType.EXPENSE
                        val expCats = currentSettings.categoriesForType(BillType.EXPENSE)
                        if (category !in expCats) category = expCats.firstOrNull() ?: "住房"
                    }
                    RecurringTypeTab("收入", type == BillType.INCOME) {
                        type = BillType.INCOME
                        val incCats = currentSettings.categoriesForType(BillType.INCOME)
                        if (category !in incCats) category = incCats.firstOrNull() ?: "工资"
                    }
                }

                // Scrollable Body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Card 1: Amount + Note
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
                                            imeAction = ImeAction.Next
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            if (errorMsg != null) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = errorMsg!!,
                                    color = EmeraldTokens.DangerCoral,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }

                            Spacer(Modifier.height(10.dp))
                            HorizontalDivider(color = EmeraldTokens.Divider)
                            Spacer(Modifier.height(10.dp))

                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (noteText.isEmpty()) {
                                    Text(
                                        text = if (type == BillType.INCOME) "点击添加备注（如：每月工资、补贴）"
                                        else "点击添加备注（如：每月房租、通勤地铁）",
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

                    // Card 2: Category Grid
                    GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            for (rowCats in categories.chunked(5)) {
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
                                                .padding(vertical = 3.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(44.dp)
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
                                                CategoryIconBadge(category = cat, size = 36.dp)
                                            }
                                            Text(
                                                text = cat,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                color = if (selected) accent else EmeraldTokens.TextSecondary
                                            )
                                        }
                                    }
                                    repeat((5 - rowCats.size).coerceAtLeast(0)) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    // Card 3: Budget + Repeat Cycle + Start Date + End Mode
                    GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            if (type == BillType.EXPENSE) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                        Text(
                                            text = "记录预算",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = EmeraldTokens.TextPrimary
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = if (includeInBudget) "计入本月与今日预算消耗"
                                            else "不扣减日常预算剩余（仍计入总支出）",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = EmeraldTokens.TextSecondary
                                        )
                                    }
                                    Switch(
                                        checked = includeInBudget,
                                        onCheckedChange = { includeInBudget = it }
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                HorizontalDivider(color = EmeraldTokens.Divider)
                                Spacer(Modifier.height(12.dp))
                            }

                            // Repeat Cycle Header + [天 | 周 | 月] Segmented Selector
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "重复周期",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = EmeraldTokens.TextPrimary
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(EmeraldTokens.TagBg)
                                        .padding(3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    for (c in RecurringCycle.entries) {
                                        val sel = cycle == c
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(if (sel) EmeraldTokens.CharcoalTop else Color.Transparent)
                                                .clickable { cycle = c }
                                                .padding(horizontal = 14.dp, vertical = 5.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = c.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                color = if (sel) Color.White else EmeraldTokens.TextSecondary
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(12.dp))

                            // Sub-options for Daily / Weekly / Monthly
                            when (cycle) {
                                RecurringCycle.DAILY -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        for (mode in DailySubMode.entries) {
                                            val sel = dailyMode == mode
                                            val subLabel = if (mode == DailySubMode.WEEKDAYS) "工作日 (周一至周五)" else "每天"
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(11.dp))
                                                    .background(if (sel) EmeraldTokens.CharcoalTop else EmeraldTokens.TagBg)
                                                    .clickable { dailyMode = mode }
                                                    .padding(vertical = 9.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = subLabel,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (sel) Color.White else EmeraldTokens.TextPrimary
                                                )
                                            }
                                        }
                                    }
                                }

                                RecurringCycle.WEEKLY -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        WEEKDAY_LABELS.forEachIndexed { idx, label ->
                                            val dayVal = idx + 1
                                            val sel = dayOfWeek == dayVal
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (sel) EmeraldTokens.CharcoalTop else EmeraldTokens.TagBg)
                                                    .clickable { dayOfWeek = dayVal }
                                                    .padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (sel) Color.White else EmeraldTokens.TextPrimary
                                                )
                                            }
                                        }
                                    }
                                }

                                RecurringCycle.MONTHLY -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        val allDays = (1..31).toList()
                                        for (weekRow in allDays.chunked(7)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                for (d in weekRow) {
                                                    val sel = dayOfMonth == d
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .height(34.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(
                                                                if (sel) EmeraldTokens.CharcoalTop else EmeraldTokens.TagBg
                                                            )
                                                            .clickable { dayOfMonth = d },
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = "${d}号",
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontSize = 11.sp,
                                                                fontFeatureSettings = "tnum"
                                                            ),
                                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                            color = if (sel) Color.White else EmeraldTokens.TextPrimary
                                                        )
                                                    }
                                                }
                                                repeat((7 - weekRow.size).coerceAtLeast(0)) {
                                                    Spacer(Modifier.weight(1f))
                                                }
                                            }
                                        }
                                        if (dayOfMonth >= 29) {
                                            Text(
                                                text = "注：若当月不足 ${dayOfMonth} 天（如 2 月），将在当月最后一天自动记账",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = EmeraldTokens.TextMuted
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(14.dp))
                            HorizontalDivider(color = EmeraldTokens.Divider)

                            // Start Date Row (opens reused bottom WheelDateTimeSheet!)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        keyboardController?.hide()
                                        activeDatePicker = DatePickerTarget.START
                                    }
                                    .padding(vertical = 13.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp)
                                ) {
                                    Text(
                                        text = "开始时间",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = EmeraldTokens.TextPrimary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "从该日期起生效",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldTokens.TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CalendarToday,
                                        contentDescription = null,
                                        tint = EmeraldTokens.AccentBlue,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = startDate.format(CN_DATE_FMT) + " ›",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.SemiBold,
                                        color = EmeraldTokens.TextPrimary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            HorizontalDivider(color = EmeraldTokens.Divider)
                            Spacer(Modifier.height(12.dp))

                            // End Mode Row: [永不结束 | 按日期结束]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "结束时间",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = EmeraldTokens.TextPrimary
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(EmeraldTokens.TagBg)
                                        .padding(3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    for (em in RecurringEndMode.entries) {
                                        val sel = endMode == em
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(if (sel) EmeraldTokens.CharcoalTop else Color.Transparent)
                                                .clickable {
                                                    endMode = em
                                                    errorMsg = null
                                                    if (em == RecurringEndMode.ON_DATE && endDate.isBefore(startDate)) {
                                                        endDate = startDate.plusMonths(3)
                                                    }
                                                }
                                                .padding(horizontal = 11.dp, vertical = 5.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = em.label,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                color = if (sel) Color.White else EmeraldTokens.TextSecondary
                                            )
                                        }
                                    }
                                }
                            }

                            if (endMode == RecurringEndMode.ON_DATE) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(EmeraldTokens.TagBg)
                                        .clickable {
                                            keyboardController?.hide()
                                            activeDatePicker = DatePickerTarget.END
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "截止日期",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = EmeraldTokens.TextSecondary
                                    )
                                    Text(
                                        text = endDate.format(CN_DATE_FMT) + " ›",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.SemiBold,
                                        color = EmeraldTokens.AccentBlue,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                // Bottom Save / Delete Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EmeraldTokens.CanvasBg)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (onDelete != null) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(EmeraldTokens.DangerCoral.copy(alpha = 0.12f))
                                .clickable(onClick = onDelete),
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
                            .weight(1.5f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(EmeraldTokens.CharcoalTop)
                            .clickable { submit() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "保存",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // Reused bottom wheel Date Picker component from RecordBillScreen!
        val pickerTarget = activeDatePicker
        if (pickerTarget != null) {
            val currentPickedDate = if (pickerTarget == DatePickerTarget.START) startDate else endDate
            val initMillis = remember(currentPickedDate) {
                currentPickedDate.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
            }
            WheelDateTimeSheet(
                initialMillis = initMillis,
                zone = zone,
                showTimeToggle = false,
                sheetTitle = if (pickerTarget == DatePickerTarget.START) "选择开始日期" else "选择结束日期",
                onDismiss = { activeDatePicker = null },
                onConfirm = { pickedMillis ->
                    val pickedDate = Instant.ofEpochMilli(pickedMillis).atZone(zone).toLocalDate()
                    if (pickerTarget == DatePickerTarget.START) {
                        startDate = pickedDate
                        if (endMode == RecurringEndMode.ON_DATE && endDate.isBefore(pickedDate)) {
                            endDate = pickedDate
                        }
                    } else {
                        endDate = pickedDate
                    }
                    errorMsg = null
                    activeDatePicker = null
                }
            )
        }
    }
}

@Composable
private fun RecurringTypeTab(label: String, selected: Boolean, onClick: () -> Unit) {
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
