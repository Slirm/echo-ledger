package com.example.snapledger

import android.app.ActivityManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.snapledger.collector.KeepAliveService
import com.example.snapledger.collector.PaymentAccessibilityService
import com.example.snapledger.data.Bill
import com.example.snapledger.data.formatCentPlain
import com.example.snapledger.domain.LocalRegexParser
import com.example.snapledger.ui.AppIcons
import com.example.snapledger.ui.AutoIgnoreRulesScreen
import com.example.snapledger.ui.BillSearchScreen
import com.example.snapledger.ui.BillsScreen
import com.example.snapledger.ui.CategoriesManageScreen
import com.example.snapledger.ui.MerchantRulesScreen
import com.example.snapledger.ui.EmeraldBackdrop
import com.example.snapledger.ui.EmeraldTokens
import com.example.snapledger.ui.RecordBillScreen
import com.example.snapledger.ui.RecurringBillsScreen
import com.example.snapledger.ui.SettingsScreen
import com.example.snapledger.ui.SnapDialog
import com.example.snapledger.ui.SnapDialogActionButton
import com.example.snapledger.ui.StatsScreen
import com.example.snapledger.ui.theme.SnapLedgerTheme
import java.time.YearMonth

class MainActivity : ComponentActivity() {

    private val deepLinkEditBillId = mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
        }
        handleIncomingIntent(intent)

        setContent {
            SnapLedgerTheme {
                val bills by SnapLedgerApp.db.billsFlow.collectAsState()
                val merchantRules by SnapLedgerApp.db.merchantRulesFlow.collectAsState()
                val pendingCount by SnapLedgerApp.db.pendingCountFlow.collectAsState()
                val settings by SnapLedgerApp.settings.settingsFlow.collectAsState()

                var tab by rememberSaveable { mutableIntStateOf(0) }
                var selectedMonth by remember { mutableStateOf(YearMonth.now()) }
                var editingBill by remember { mutableStateOf<Bill?>(null) }
                var showAddDialog by remember { mutableStateOf(false) }
                var showBudgetDialog by remember { mutableStateOf(false) }
                var showRecurringScreen by remember { mutableStateOf(false) }
                var showSearchScreen by remember { mutableStateOf(false) }
                var showCategoriesScreen by remember { mutableStateOf(false) }
                var showMerchantRulesScreen by remember { mutableStateOf(false) }
                var showAutoIgnoreScreen by remember { mutableStateOf(false) }

                // Swipe-back on secondary tabs returns to Home tab; on Home tab moves task to background without killing process
                BackHandler(
                    enabled = tab != 0 && !showRecurringScreen && !showSearchScreen && !showCategoriesScreen && !showMerchantRulesScreen && !showAutoIgnoreScreen
                ) {
                    tab = 0
                }
                BackHandler(
                    enabled = tab == 0 && editingBill == null && !showAddDialog && !showBudgetDialog && !showRecurringScreen && !showSearchScreen && !showCategoriesScreen && !showMerchantRulesScreen && !showAutoIgnoreScreen
                ) {
                    moveTaskToBack(true)
                }

                LaunchedEffect(settings.hideFromRecents, settings.enableScreenshotMonitor) {
                    syncKeepAliveAndRecents()
                }

                val pendingEditId = deepLinkEditBillId.value
                if (pendingEditId != null) {
                    val found = bills.firstOrNull { it.id == pendingEditId }
                    if (found != null) {
                        editingBill = found
                        tab = 0
                    }
                    deepLinkEditBillId.value = null
                }

                val backdropLayer = rememberGraphicsLayer()
                var rootOffset by remember { mutableStateOf(Offset.Zero) }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent
                ) { innerPadding ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .onGloballyPositioned { rootOffset = it.positionInWindow() }
                                .drawWithContent {
                                    backdropLayer.record {
                                        this@drawWithContent.drawContent()
                                    }
                                    drawLayer(backdropLayer)
                                }
                        ) {
                            EmeraldBackdrop {
                                when (tab) {
                                    0 -> BillsScreen(
                                        bills = bills,
                                        monthlyBudgetCent = settings.monthlyBudgetCent,
                                        pendingCount = pendingCount,
                                        onClickBudget = { showBudgetDialog = true },
                                        onOpenSearch = { showSearchScreen = true },
                                        onEditBill = { editingBill = it },
                                        onDeleteBill = { SnapLedgerApp.db.deleteBill(it) },
                                        contentPadding = innerPadding
                                    )
                                    1 -> StatsScreen(
                                        bills = bills,
                                        selectedMonth = selectedMonth,
                                        onChangeMonth = { selectedMonth = it },
                                        onEditBill = { editingBill = it },
                                        contentPadding = innerPadding
                                    )
                                    else -> SettingsScreen(
                                        settings = settings,
                                        merchantRuleCount = merchantRules.size,
                                        onSaveSettings = SnapLedgerApp.settings::save,
                                        onOpenBudgetDialog = { showBudgetDialog = true },
                                        onOpenCategoriesScreen = { showCategoriesScreen = true },
                                        onOpenRecurringScreen = { showRecurringScreen = true },
                                        onOpenMerchantRulesScreen = { showMerchantRulesScreen = true },
                                        onOpenAutoIgnoreScreen = { showAutoIgnoreScreen = true },
                                        contentPadding = innerPadding
                                    )
                                }
                            }
                        }

                        DualPillBottomBar(
                            currentTab = tab,
                            onSelectTab = { tab = it },
                            onAddClick = { showAddDialog = true },
                            backdropLayer = backdropLayer,
                            rootOffset = rootOffset,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 20.dp, vertical = 14.dp)
                        )
                    }
                }

                if (showSearchScreen) {
                    BillSearchScreen(
                        bills = bills,
                        onEditBill = { editingBill = it },
                        onClose = { showSearchScreen = false }
                    )
                }

                if (showCategoriesScreen) {
                    CategoriesManageScreen(
                        settings = settings,
                        onSaveSettings = SnapLedgerApp.settings::save,
                        onClose = { showCategoriesScreen = false }
                    )
                }

                if (showMerchantRulesScreen) {
                    MerchantRulesScreen(
                        settings = settings,
                        rules = merchantRules,
                        onSaveRule = { oldKeyword, newKeyword, cat ->
                            SnapLedgerApp.db.renameOrUpdateMerchantRule(oldKeyword, newKeyword, cat)
                        },
                        onDeleteRule = { kw ->
                            SnapLedgerApp.db.deleteMerchantRule(kw)
                        },
                        onClose = { showMerchantRulesScreen = false }
                    )
                }

                if (showAutoIgnoreScreen) {
                    AutoIgnoreRulesScreen(
                        settings = settings,
                        onSaveSettings = SnapLedgerApp.settings::save,
                        onClose = { showAutoIgnoreScreen = false }
                    )
                }

                if (showRecurringScreen) {
                    RecurringBillsScreen(
                        settings = settings,
                        onSaveSettings = SnapLedgerApp.settings::save,
                        onClose = { showRecurringScreen = false }
                    )
                }

                if (showAddDialog || editingBill != null) {
                    val target = editingBill
                    RecordBillScreen(
                        initial = target,
                        expenseCategories = settings.expenseCategories,
                        incomeCategories = settings.incomeCategories,
                        onClose = {
                            showAddDialog = false
                            editingBill = null
                        },
                        onSave = { bill, keepOpen ->
                            if (target == null) {
                                SnapLedgerApp.db.insertBill(bill)
                            } else {
                                SnapLedgerApp.db.updateBill(bill)
                            }
                            if (!keepOpen) {
                                showAddDialog = false
                                editingBill = null
                            }
                        },
                        onDelete = if (target != null) { id ->
                            SnapLedgerApp.db.deleteBill(id)
                            editingBill = null
                        } else null
                    )
                }

                if (showBudgetDialog) {
                    var budgetInput by remember { mutableStateOf(formatCentPlain(settings.monthlyBudgetCent)) }
                    SnapDialog(
                        title = "设置月度总预算",
                        onDismiss = { showBudgetDialog = false },
                        content = {
                            OutlinedTextField(
                                value = budgetInput,
                                onValueChange = { budgetInput = it },
                                label = { Text("月预算金额（元）") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().imePadding()
                            )
                        },
                        actions = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SnapDialogActionButton(
                                    text = "取消",
                                    onClick = { showBudgetDialog = false },
                                    modifier = Modifier.weight(1f),
                                    containerColor = EmeraldTokens.TagBg,
                                    contentColor = EmeraldTokens.TextSecondary
                                )
                                SnapDialogActionButton(
                                    text = "保存",
                                    onClick = {
                                        val cent = LocalRegexParser.yuanStringToCent(budgetInput)
                                        if (cent != null && cent >= 0L) {
                                            SnapLedgerApp.settings.save(settings.copy(monthlyBudgetCent = cent))
                                        }
                                        showBudgetDialog = false
                                    },
                                    modifier = Modifier.weight(1f),
                                    containerColor = EmeraldTokens.CharcoalTop,
                                    contentColor = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        syncKeepAliveAndRecents()
        SnapLedgerApp.runDueRecurringAsync(applicationContext)
    }

    override fun onStop() {
        syncRecentsVisibility()
        super.onStop()
    }

    private fun syncKeepAliveAndRecents() {
        val currentSettings = SnapLedgerApp.settings.current()
        if (currentSettings.enableScreenshotMonitor || PaymentAccessibilityService.isEnabled(this)) {
            KeepAliveService.ensureRunning(this)
        }
        syncRecentsVisibility()
    }

    private fun syncRecentsVisibility() {
        runCatching {
            val shouldHide = SnapLedgerApp.settings.current().hideFromRecents &&
                PaymentAccessibilityService.isEnabled(this)
            val am = getSystemService(ActivityManager::class.java)
            am?.appTasks?.forEach { it.setExcludeFromRecents(shouldHide) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming?.action != Intent.ACTION_VIEW) return
        val uri = incoming.data ?: return
        if (uri.scheme == "snapledger" && uri.host == "edit") {
            val id = uri.lastPathSegment?.toLongOrNull()
            if (id != null && id > 0L) {
                deepLinkEditBillId.value = id
            }
        }
    }
}

@Composable
private fun DualPillBottomBar(
    currentTab: Int,
    onSelectTab: (Int) -> Unit,
    onAddClick: () -> Unit,
    backdropLayer: GraphicsLayer,
    rootOffset: Offset,
    modifier: Modifier = Modifier
) {
    val barHeight = 58.dp
    val navShape = RoundedCornerShape(30.dp)
    var pillOffset by remember { mutableStateOf(Offset.Zero) }
    val supportsBackdropBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left frosted Gaussian-blur floating pill
        Box(
            modifier = Modifier
                .weight(1f)
                .height(barHeight)
                .shadow(
                    elevation = 20.dp,
                    shape = navShape,
                    ambientColor = EmeraldTokens.GlassShadow,
                    spotColor = EmeraldTokens.GlassShadow
                )
                .clip(navShape)
                .onGloballyPositioned { pillOffset = it.positionInWindow() }
        ) {
            if (supportsBackdropBlur) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .blur(14.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                        .drawBehind {
                            translate(
                                left = rootOffset.x - pillOffset.x,
                                top = rootOffset.y - pillOffset.y
                            ) {
                                drawLayer(backdropLayer)
                            }
                        }
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(if (supportsBackdropBlur) Color(0x6EFFFFFF) else EmeraldTokens.GlassNavFill)
                    .border(
                        1.dp,
                        Brush.linearGradient(listOf(Color(0xE6FFFFFF), Color(0x240F172A))),
                        navShape
                    )
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                NavPillItem("账单", AppIcons.ReceiptLong, currentTab == 0, { onSelectTab(0) }, Modifier.weight(1f))
                NavPillItem("统计", AppIcons.PieChart, currentTab == 1, { onSelectTab(1) }, Modifier.weight(1f))
                NavPillItem("我的", AppIcons.PersonOutline, currentTab == 2, { onSelectTab(2) }, Modifier.weight(1f))
            }
        }

        // Right standalone floating matte charcoal circular pill: +
        Box(
            modifier = Modifier
                .size(barHeight)
                .shadow(
                    elevation = 20.dp,
                    shape = CircleShape,
                    ambientColor = EmeraldTokens.HeroShadow,
                    spotColor = EmeraldTokens.HeroShadow
                )
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(EmeraldTokens.CharcoalTop, EmeraldTokens.CharcoalBottom)))
                .border(
                    1.dp,
                    Brush.linearGradient(listOf(Color(0x40FFFFFF), Color(0x08FFFFFF))),
                    CircleShape
                )
                .clickable(onClick = onAddClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = AppIcons.Add,
                contentDescription = "手动记账",
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun NavPillItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pillShape = RoundedCornerShape(24.dp)
    Column(
        modifier = modifier
            .clip(pillShape)
            .background(if (selected) EmeraldTokens.CharcoalTop else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) Color.White else EmeraldTokens.TextSecondary,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Color.White else EmeraldTokens.TextSecondary
        )
    }
}
