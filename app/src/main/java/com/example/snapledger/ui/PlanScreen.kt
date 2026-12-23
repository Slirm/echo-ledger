package com.example.snapledger.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.snapledger.data.AppSettings
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillType
import com.example.snapledger.data.SavingsGoal
import com.example.snapledger.data.formatCent
import com.example.snapledger.data.formatCentPlain
import com.example.snapledger.domain.LocalRegexParser
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

@Composable
fun PlanScreen(
    bills: List<Bill>,
    settings: AppSettings,
    selectedMonth: YearMonth,
    onSaveSettings: (AppSettings) -> Unit,
    contentPadding: PaddingValues
) {
    val zone = remember { ZoneId.systemDefault() }
    val monthNetExpenseCent = remember(bills, selectedMonth) {
        val monthBills = bills.filter {
            YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone)) == selectedMonth
        }
        val exp = monthBills.filter { it.type == BillType.EXPENSE }.sumOf { it.amountCent }
        val ref = monthBills.filter { it.type == BillType.REFUND }.sumOf { it.amountCent }
        (exp - ref).coerceAtLeast(0L)
    }

    var showBudgetDialog by remember { mutableStateOf(false) }
    var showAddGoalDialog by remember { mutableStateOf(false) }
    var depositTarget by remember { mutableStateOf<SavingsGoal?>(null) }

    val remainCent = settings.monthlyBudgetCent - monthNetExpenseCent
    val remainRatio = if (settings.monthlyBudgetCent > 0L) {
        (remainCent.toFloat() / settings.monthlyBudgetCent.toFloat()).coerceIn(0f, 1f)
    } else 0f

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .consumeWindowInsets(contentPadding),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 108.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "budget_card", contentType = "budget") {
            GlassCard(modifier = Modifier.fillMaxWidth(), hero = true, cornerRadius = 24.dp) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${selectedMonth.monthValue}月总预算",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldTokens.TextPrimary
                        )
                        TextButton(onClick = { showBudgetDialog = true }) {
                            Text("调整预算", color = EmeraldTokens.Mint)
                        }
                    }
                    TabularAmountText(
                        text = "¥${formatCent(settings.monthlyBudgetCent)}",
                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = 32.sp),
                        color = EmeraldTokens.TextPrimary,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Spacer(Modifier.height(10.dp))
                    GlassProgressBar(
                        progress = remainRatio,
                        color = if (remainCent >= 0) EmeraldTokens.Emerald else EmeraldTokens.DangerCoral,
                        height = 8.dp
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "已支出 ¥${formatCent(monthNetExpenseCent)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = EmeraldTokens.TextSecondary
                        )
                        Text(
                            if (remainCent >= 0) "剩余 ¥${formatCent(remainCent)}" else "已超支 ¥${formatCent(-remainCent)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (remainCent >= 0) EmeraldTokens.Mint else EmeraldTokens.DangerCoral
                        )
                    }
                }
            }
        }

        item(key = "goals_title", contentType = "section_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, start = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "人生攒钱目标",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = EmeraldTokens.TextPrimary
                )
                TextButton(onClick = { showAddGoalDialog = true }) {
                    Text("+ 新建目标", color = EmeraldTokens.Mint)
                }
            }
        }

        items(
            items = settings.goals,
            key = { it.id },
            contentType = { "goal_card" }
        ) { goal ->
            val ratio = (goal.savedCent.toFloat() / goal.targetCent.toFloat()).coerceIn(0f, 1f)
            GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                goal.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldTokens.TextPrimary
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "已存 ¥${formatCent(goal.savedCent)} / 目标 ¥${formatCent(goal.targetCent)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldTokens.TextSecondary
                            )
                        }
                        OutlinedButton(onClick = { depositTarget = goal }) {
                            Text("存一笔", color = EmeraldTokens.Mint)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    GlassProgressBar(progress = ratio, color = EmeraldTokens.Mint, height = 6.dp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "完成度 ${String.format(Locale.US, "%.1f%%", ratio * 100f)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldTokens.Mint
                    )
                }
            }
        }
    }

    if (showBudgetDialog) {
        var input by remember { mutableStateOf(formatCentPlain(settings.monthlyBudgetCent)) }
        AlertDialog(
            onDismissRequest = { showBudgetDialog = false },
            containerColor = EmeraldTokens.DialogBg,
            title = { Text("设置月度总预算", color = EmeraldTokens.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("月预算金额（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().imePadding()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val cent = LocalRegexParser.yuanStringToCent(input)
                    if (cent != null && cent >= 0L) {
                        onSaveSettings(settings.copy(monthlyBudgetCent = cent))
                    }
                    showBudgetDialog = false
                }) { Text("保存", color = EmeraldTokens.Mint) }
            },
            dismissButton = {
                TextButton(onClick = { showBudgetDialog = false }) { Text("取消", color = EmeraldTokens.TextSecondary) }
            }
        )
    }

    if (showAddGoalDialog) {
        var title by remember { mutableStateOf("") }
        var target by remember { mutableStateOf("10000") }
        AlertDialog(
            onDismissRequest = { showAddGoalDialog = false },
            containerColor = EmeraldTokens.DialogBg,
            title = { Text("新建人生攒钱目标", color = EmeraldTokens.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.imePadding()) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("目标名称（如：换车基金）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = target,
                        onValueChange = { target = it },
                        label = { Text("目标金额（元）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cent = LocalRegexParser.yuanStringToCent(target)
                    if (title.isNotBlank() && cent != null && cent > 0L) {
                        val nextId = (settings.goals.maxOfOrNull { it.id } ?: 0L) + 1L
                        onSaveSettings(
                            settings.copy(goals = settings.goals + SavingsGoal(nextId, title.trim(), cent, 0L))
                        )
                    }
                    showAddGoalDialog = false
                }) { Text("创建", color = EmeraldTokens.Mint) }
            },
            dismissButton = {
                TextButton(onClick = { showAddGoalDialog = false }) { Text("取消", color = EmeraldTokens.TextSecondary) }
            }
        )
    }

    depositTarget?.let { goal ->
        var amount by remember(goal) { mutableStateOf("500") }
        AlertDialog(
            onDismissRequest = { depositTarget = null },
            containerColor = EmeraldTokens.DialogBg,
            title = { Text("为「${goal.title}」存入", color = EmeraldTokens.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("本次存入金额（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().imePadding()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val delta = LocalRegexParser.yuanStringToCent(amount) ?: 0L
                    if (delta > 0L) {
                        val updated = settings.goals.map {
                            if (it.id == goal.id) it.copy(savedCent = it.savedCent + delta) else it
                        }
                        onSaveSettings(settings.copy(goals = updated))
                    }
                    depositTarget = null
                }) { Text("确认存入", color = EmeraldTokens.Mint) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        onSaveSettings(settings.copy(goals = settings.goals.filterNot { it.id == goal.id }))
                        depositTarget = null
                    }) { Text("删除目标", color = EmeraldTokens.DangerCoral) }
                    TextButton(onClick = { depositTarget = null }) { Text("取消", color = EmeraldTokens.TextSecondary) }
                }
            }
        )
    }
}
