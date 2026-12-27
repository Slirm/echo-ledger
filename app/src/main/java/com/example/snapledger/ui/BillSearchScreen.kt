package com.example.snapledger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillType
import com.example.snapledger.data.formatCent
import com.example.snapledger.data.formatCentPlain
import com.example.snapledger.domain.BillListRow
import com.example.snapledger.domain.LocalRegexParser
import com.example.snapledger.domain.buildBillTimelineRows
import kotlinx.coroutines.delay
import java.time.ZoneId

/**
 * Matches bills against space-separated keywords across category, note (summary),
 * merchant title, and formatted/plain amount. Blank query returns all bills (newest first)
 * so this screen naturally doubles as the full historical ledger browser.
 */
internal fun filterBillsForSearch(bills: List<Bill>, rawQuery: String): List<Bill> {
    val sorted = bills.sortedByDescending { it.occurredAt }
    val tokens = rawQuery.trim()
        .split(Regex("""\s+"""))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return sorted

    return sorted.filter { bill ->
        val plainAmt = formatCentPlain(bill.amountCent)
        val formattedAmt = formatCent(bill.amountCent)
        val trimmedAmt = plainAmt.removeSuffix(".00")
        val catLower = bill.category.lowercase()
        val noteLower = bill.summary.lowercase()
        val merchantLower = bill.merchant.lowercase()
        val platformLower = LocalRegexParser.detectOrderPlatform(bill)?.lowercase().orEmpty()

        tokens.all { token ->
            val cleanToken = token.lowercase()
            val numToken = cleanToken.removePrefix("¥").removePrefix("￥").removePrefix("-").removePrefix("+").replace(",", "")
            catLower.contains(cleanToken) ||
                noteLower.contains(cleanToken) ||
                merchantLower.contains(cleanToken) ||
                (platformLower.isNotEmpty() && platformLower.contains(cleanToken)) ||
                (numToken.isNotEmpty() && (
                    plainAmt.contains(numToken) ||
                        formattedAmt.contains(numToken) ||
                        trimmedAmt == numToken
                    ))
        }
    }
}

@Composable
fun BillSearchScreen(
    bills: List<Bill>,
    onEditBill: (Bill) -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    val zone = remember { ZoneId.systemDefault() }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) {
        delay(120L)
        runCatching {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val matchedBills = remember(bills, query) {
        filterBillsForSearch(bills, query)
    }
    val totalCount = matchedBills.size
    val netExpenseCent = remember(matchedBills) {
        val exp = matchedBills.filter { it.type == BillType.EXPENSE }.sumOf { it.amountCent }
        val ref = matchedBills.filter { it.type == BillType.REFUND }.sumOf { it.amountCent }
        (exp - ref).coerceAtLeast(0L)
    }
    val incomeCent = remember(matchedBills) {
        matchedBills.filter { it.type == BillType.INCOME }.sumOf { it.amountCent }
    }
    val rows = remember(matchedBills, zone) {
        buildBillTimelineRows(matchedBills, zone)
    }

    EmeraldBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Top search bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(EmeraldTokens.WhiteCard)
                        .clickable {
                            keyboardController?.hide()
                            onClose()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = AppIcons.ArrowBack,
                        contentDescription = "返回",
                        tint = EmeraldTokens.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Spacer(Modifier.width(10.dp))

                GlassCard(
                    modifier = Modifier.weight(1f),
                    cornerRadius = 18.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = AppIcons.Search,
                            contentDescription = null,
                            tint = EmeraldTokens.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "搜索分类、备注或金额",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                    color = EmeraldTokens.TextMuted
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    color = EmeraldTokens.TextPrimary,
                                    fontWeight = FontWeight.Medium
                                ),
                                cursorBrush = SolidColor(EmeraldTokens.Emerald),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = { keyboardController?.hide() }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                            )
                        }
                        if (query.isNotEmpty()) {
                            Spacer(Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(EmeraldTokens.TagBg)
                                    .clickable { query = "" },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = AppIcons.Close,
                                    contentDescription = "清空",
                                    tint = EmeraldTokens.TextSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Summary strip: 共 12 笔 · 支出 ¥342.50 · 收入 ¥0.00
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(EmeraldTokens.WhiteCard)
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                TabularAmountText(
                    text = "共 $totalCount 笔 · 支出 ¥${formatCent(netExpenseCent)} · 收入 ¥${formatCent(incomeCent)}",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                    color = EmeraldTokens.TextSecondary,
                    fontWeight = FontWeight.Medium
                )
            }

            if (rows.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (query.isBlank()) "暂无账单记录" else "未找到相关账单，换个分类、备注或金额试试",
                        style = MaterialTheme.typography.bodyMedium,
                        color = EmeraldTokens.TextSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = 24.dp
                    )
                ) {
                    items(
                        items = rows,
                        key = { row ->
                            when (row) {
                                is BillListRow.DayHeader -> "sh_${row.dayKey}"
                                is BillListRow.BillItem -> "sb_${row.bill.id}"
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
                            is BillListRow.BillItem -> TimelineBillRow(
                                item = row,
                                zone = zone,
                                onClick = {
                                    keyboardController?.hide()
                                    onEditBill(it)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
