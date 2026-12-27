package com.example.snapledger.ui

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.collector.PaymentAccessibilityService
import com.example.snapledger.data.AppSettings
import com.example.snapledger.data.BackupCodec
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.BillType
import com.example.snapledger.data.OpenAiBillClient
import com.example.snapledger.data.formatCent
import com.example.snapledger.domain.BillPipeline
import com.example.snapledger.notification.BillNotifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    settings: AppSettings,
    merchantRuleCount: Int = 0,
    onSaveSettings: (AppSettings) -> Unit,
    onOpenBudgetDialog: () -> Unit,
    onOpenCategoriesScreen: () -> Unit,
    onOpenRecurringScreen: () -> Unit,
    onOpenMerchantRulesScreen: () -> Unit,
    onOpenAutoIgnoreScreen: () -> Unit,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    fun showTip(msg: String) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showAiConfigDialog by remember { mutableStateOf(false) }
    var showDebugDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        resumeTick++
    }

    val pickTestImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val res = BillPipeline.processImageUri(context, uri, BillSource.SHARE)
                withContext(Dispatchers.Main) { showTip("图片识别：$res") }
            }
        }
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val csv = BackupCodec.exportCsv(SnapLedgerApp.db.getAllBills())
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
                }.isSuccess
                withContext(Dispatchers.Main) { showTip(if (ok) "CSV 导出成功" else "CSV 导出失败") }
            }
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val json = BackupCodec.exportJson(
                    bills = SnapLedgerApp.db.getAllBills(),
                    rules = SnapLedgerApp.db.getAllMerchantRules(),
                    settings = SnapLedgerApp.settings.current()
                )
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }.isSuccess
                withContext(Dispatchers.Main) { showTip(if (ok) "JSON 全量备份成功（含规则与设置）" else "JSON 备份失败") }
            }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val msg = runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("无法读取文件")
                    val payload = BackupCodec.parseFullBackup(raw, SnapLedgerApp.settings.current())
                    val added = SnapLedgerApp.db.importBackup(payload.bills, payload.merchantRules)
                    if (payload.settings != null) {
                        SnapLedgerApp.settings.save(payload.settings)
                        "导入完成：新增 $added 条账单并恢复配置"
                    } else {
                        "导入完成：新增 $added 条账单"
                    }
                }.getOrElse { "导入失败：${it.message}" }
                withContext(Dispatchers.Main) { showTip(msg) }
            }
        }
    }

    val hasAccessibility = remember(resumeTick) {
        PaymentAccessibilityService.isEnabled(context)
    }
    val hasNotifListener = remember(resumeTick) {
        isNotificationListenerEnabled(context)
    }
    val hasPostNotif = remember(resumeTick) {
        isTopBannerNotificationReady(context)
    }
    val hasImagePerm = remember(resumeTick) {
        hasMediaImagePermission(context)
    }
    val ignoringBattery = remember(resumeTick) {
        context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    val activeRecurringCount = settings.recurringBills.count { it.enabled }
    val activeIncomeCount = settings.recurringBills.count { it.enabled && it.type == BillType.INCOME }
    val activeExpenseCount = activeRecurringCount - activeIncomeCount
    val recurringSummaryText = when {
        activeRecurringCount == 0 -> "未启用"
        activeIncomeCount > 0 && activeExpenseCount > 0 -> "收${activeIncomeCount} · 支${activeExpenseCount}"
        activeIncomeCount > 0 -> "固定收入 ${activeIncomeCount} 条"
        else -> "固定支出 ${activeExpenseCount} 条"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = contentPadding.calculateTopPadding())
            .consumeWindowInsets(contentPadding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "我的",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = EmeraldTokens.TextPrimary,
            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
        )

        // Section 1: Finance (Budget + Categories)
        SectionTitle("财务")
        GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
            Column {
                SettingNavRow(
                    title = "月度预算",
                    value = "¥${formatCent(settings.monthlyBudgetCent)}",
                    onClick = onOpenBudgetDialog
                )
                RowDivider()
                SettingNavRow(
                    title = "分类管理",
                    value = "${settings.expenseCategories.size + settings.incomeCategories.size} 个",
                    onClick = onOpenCategoriesScreen
                )
            }
        }

        // Section 2: Unified Rules (Recurring + Merchant Categorization + Auto Ignore)
        SectionTitle("规则")
        GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
            Column {
                SettingNavRow(
                    title = "定时记账规则",
                    subtitle = "按天、周、月自动记录",
                    value = recurringSummaryText,
                    onClick = onOpenRecurringScreen
                )
                RowDivider()
                SettingNavRow(
                    title = "商户归类规则",
                    subtitle = "命中商户名自动分类",
                    value = "$merchantRuleCount 条",
                    onClick = onOpenMerchantRulesScreen
                )
                RowDivider()
                SettingNavRow(
                    title = "自动忽略规则",
                    subtitle = "跳过定投、理财、还款",
                    value = if (!settings.enableAutoIgnore) "已关闭" else "${settings.autoIgnoreKeywords.size} 条",
                    onClick = onOpenAutoIgnoreScreen
                )
            }
        }

        // Section 3: Feedback & Capture toggles
        SectionTitle("提醒与捕获")
        GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
            Column {
                SettingSwitchRow(
                    title = "记账震动反馈",
                    checked = settings.enableVibration,
                    onCheckedChange = { onSaveSettings(settings.copy(enableVibration = it)) }
                )
                RowDivider()
                SettingSwitchRow(
                    title = "记账提示音效",
                    checked = settings.enableSound,
                    onCheckedChange = { onSaveSettings(settings.copy(enableSound = it)) }
                )
                RowDivider()
                SettingSwitchRow(
                    title = "相册新截图监听",
                    subtitle = "漏单时截屏自动识别",
                    checked = settings.enableScreenshotMonitor,
                    onCheckedChange = { onSaveSettings(settings.copy(enableScreenshotMonitor = it)) }
                )
            }
        }

        // Section 4: Permissions & MIUI/HyperOS keep-alive
        SectionTitle("权限与保活")
        GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
            Column {
                SettingStatusRow(
                    title = "无障碍自动记账",
                    granted = hasAccessibility,
                    subtitle = "付款完成自动识别"
                ) {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                RowDivider()
                SettingStatusRow(
                    title = "通知使用权",
                    granted = hasNotifListener,
                    subtitle = "后台通知辅助捕获"
                ) {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                RowDivider()
                SettingStatusRow(
                    title = "顶部悬浮横幅",
                    granted = hasPostNotif,
                    subtitle = "需开启系统悬浮通知"
                ) {
                    val runtimeGranted = Build.VERSION.SDK_INT < 33 ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                    if (Build.VERSION.SDK_INT >= 33 && !runtimeGranted) {
                        permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                    } else {
                        openAppNotificationSettings(context)
                    }
                }
                RowDivider()
                SettingStatusRow("相册截图读取", hasImagePerm) {
                    if (!hasImagePerm) {
                        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
                        else Manifest.permission.READ_EXTERNAL_STORAGE
                        permissionLauncher.launch(arrayOf(perm))
                    } else {
                        openAppDetailsSettings(context)
                    }
                }
                RowDivider()
                SettingStatusRow(
                    title = "省电策略无限制",
                    granted = ignoringBattery,
                    subtitle = "防止锁屏后服务休眠"
                ) {
                    if (!ignoringBattery) {
                        requestIgnoreBatteryOptimizations(context)
                    } else {
                        openAppDetailsSettings(context)
                    }
                }
                RowDivider()
                SettingNavRow(
                    title = "小米后台自启动",
                    subtitle = "防止划掉后台关闭服务",
                    value = "",
                    onClick = { openXiaomiAutoStartSettings(context) }
                )
                RowDivider()
                SettingSwitchRow(
                    title = "隐藏多任务卡片",
                    subtitle = "清后台时防误杀服务",
                    checked = settings.hideFromRecents,
                    onCheckedChange = { onSaveSettings(settings.copy(hideFromRecents = it)) }
                )
            }
        }

        // Section 4: AI & Data
        SectionTitle("AI 与数据")
        GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
            Column {
                SettingNavRow(
                    title = "云端 AI 接口",
                    value = if (settings.apiKey.isBlank()) "仅本地模式" else settings.modelName,
                    onClick = { showAiConfigDialog = true }
                )
                RowDivider()
                SettingNavRow(
                    title = "导出 CSV 报表",
                    value = "",
                    onClick = { exportCsvLauncher.launch("SnapLedger_账单.csv") }
                )
                RowDivider()
                SettingNavRow(
                    title = "备份 JSON 数据",
                    value = "",
                    onClick = { exportJsonLauncher.launch("SnapLedger_备份.json") }
                )
                RowDivider()
                SettingNavRow(
                    title = "从 JSON 恢复",
                    value = "",
                    onClick = { importJsonLauncher.launch(arrayOf("application/json", "*/*")) }
                )
                RowDivider()
                SettingNavRow(
                    title = "调试模拟测试",
                    value = "通知 / OCR",
                    onClick = { showDebugDialog = true }
                )
            }
        }

        Spacer(Modifier.height(contentPadding.calculateBottomPadding() + 92.dp))
    }

    // Dialog: Cloud AI Configuration
    if (showAiConfigDialog) {
        var baseUrl by remember(settings) { mutableStateOf(settings.apiBaseUrl) }
        var apiKey by remember(settings) { mutableStateOf(settings.apiKey) }
        var modelName by remember(settings) { mutableStateOf(settings.modelName) }
        SnapDialog(
            title = "云端 AI 接口配置",
            onDismiss = { showAiConfigDialog = false },
            content = {
                Column(
                    modifier = Modifier.imePadding().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text("Base URL（必须 https://）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("API Key（留空则仅用本地正则/OCR）") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = modelName,
                        onValueChange = { modelName = it },
                        label = { Text("Model Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            actions = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SnapDialogActionButton(
                        text = "取消",
                        onClick = { showAiConfigDialog = false },
                        modifier = Modifier.weight(1f),
                        containerColor = EmeraldTokens.TagBg,
                        contentColor = EmeraldTokens.TextSecondary
                    )
                    SnapDialogActionButton(
                        text = "测连通",
                        onClick = {
                            val draft = settings.copy(apiBaseUrl = baseUrl, apiKey = apiKey, modelName = modelName)
                            onSaveSettings(draft)
                            showAiConfigDialog = false
                            showTip("正在测试 API 连通性…")
                            scope.launch {
                                val res = OpenAiBillClient.testConnection(draft)
                                showTip(res.fold(onSuccess = { it }, onFailure = { "连接失败：${it.message}" }))
                            }
                        },
                        modifier = Modifier.weight(1f),
                        containerColor = EmeraldTokens.AccentBlue.copy(alpha = 0.12f),
                        contentColor = EmeraldTokens.AccentBlue
                    )
                    SnapDialogActionButton(
                        text = "保存",
                        onClick = {
                            onSaveSettings(settings.copy(apiBaseUrl = baseUrl, apiKey = apiKey, modelName = modelName))
                            showTip("AI 配置已保存")
                            showAiConfigDialog = false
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

    // Dialog: Debug Simulation & Live Accessibility Diagnostics
    if (showDebugDialog) {
        var simText by remember { mutableStateOf("微信支付：支付成功，向瑞幸咖啡付款 ¥19.90") }
        val diagLogs = remember(showDebugDialog) { PaymentAccessibilityService.getRecentDiagnosticLogs() }
        SnapDialog(
            title = "调试与无障碍诊断",
            onDismiss = { showDebugDialog = false },
            content = {
                Column(
                    modifier = Modifier.imePadding().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = simText,
                        onValueChange = { simText = it },
                        label = { Text("模拟通知文本") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "最近无障碍扫描日志（共 ${diagLogs.size} 条）：",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldTokens.TextPrimary
                    )
                    Text(
                        text = if (diagLogs.isEmpty()) "暂无扫描记录（请确认无障碍已开启并打开微信/支付宝页面）"
                        else diagLogs.joinToString("\n"),
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldTokens.TextSecondary
                    )
                }
            },
            actions = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SnapDialogActionButton(
                        text = "关闭",
                        onClick = { showDebugDialog = false },
                        modifier = Modifier.weight(0.9f),
                        containerColor = EmeraldTokens.TagBg,
                        contentColor = EmeraldTokens.TextSecondary
                    )
                    SnapDialogActionButton(
                        text = "测 OCR",
                        onClick = {
                            showDebugDialog = false
                            pickTestImageLauncher.launch("image/*")
                        },
                        modifier = Modifier.weight(1f),
                        containerColor = EmeraldTokens.AccentBlue.copy(alpha = 0.12f),
                        contentColor = EmeraldTokens.AccentBlue
                    )
                    SnapDialogActionButton(
                        text = "模拟入账",
                        onClick = {
                            showDebugDialog = false
                            scope.launch(Dispatchers.IO) {
                                val res = BillPipeline.processNotificationText(context, simText, "com.tencent.mm")
                                withContext(Dispatchers.Main) { showTip("模拟通知：$res") }
                            }
                        },
                        modifier = Modifier.weight(1.1f),
                        containerColor = EmeraldTokens.CharcoalTop,
                        contentColor = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = EmeraldTokens.TextSecondary,
        modifier = Modifier.padding(start = 6.dp)
    )
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        color = EmeraldTokens.Divider,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun SettingNavRow(
    title: String,
    value: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = EmeraldTokens.TextPrimary)
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = EmeraldTokens.TextSecondary)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (value.isNotBlank()) {
                Text(value, style = MaterialTheme.typography.bodySmall, color = EmeraldTokens.TextSecondary, maxLines = 1, softWrap = false)
            }
            Text("›", color = EmeraldTokens.TextMuted, fontSize = 18.sp)
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = EmeraldTokens.TextPrimary)
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = EmeraldTokens.TextSecondary)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingStatusRow(
    title: String,
    granted: Boolean,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = EmeraldTokens.TextPrimary)
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = EmeraldTokens.TextSecondary)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (granted) EmeraldTokens.Emerald else EmeraldTokens.WarningAmber)
            )
            Text(
                text = if (granted) "已开启" else "去开启",
                style = MaterialTheme.typography.labelSmall,
                color = if (granted) EmeraldTokens.Emerald else EmeraldTokens.WarningAmber,
                maxLines = 1,
                softWrap = false
            )
            Text("›", color = EmeraldTokens.TextMuted, fontSize = 18.sp)
        }
    }
}

private fun isNotificationListenerEnabled(context: Context): Boolean {
    if (NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)) {
        return true
    }
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
    return flat.contains("${context.packageName}/")
}

/**
 * Checks standard Android runtime notification permission, app-level notification toggle,
 * and our high-importance heads-up channel status (without relying on private OEM AppOps
 * that false-negative on HyperOS when optional badges/lock-screen flags are left off).
 */
private fun isTopBannerNotificationReady(context: Context): Boolean {
    val runtimeGranted = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    if (!runtimeGranted) return false
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false

    BillNotifier.ensureChannel(context)
    val nm = context.getSystemService(NotificationManager::class.java) ?: return true
    val channel = nm.getNotificationChannel(BillNotifier.CHANNEL_ID) ?: return true
    return channel.importance >= NotificationManager.IMPORTANCE_HIGH
}

private fun openAppNotificationSettings(context: Context) {
    BillNotifier.ensureChannel(context)
    val channelIntent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        putExtra(Settings.EXTRA_CHANNEL_ID, BillNotifier.CHANNEL_ID)
    }
    val appIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    }
    runCatching { context.startActivity(channelIntent) }
        .onFailure {
            runCatching { context.startActivity(appIntent) }
                .onFailure { openAppDetailsSettings(context) }
        }
}

private fun requestIgnoreBatteryOptimizations(context: Context) {
    val directIntent = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}")
    )
    runCatching { context.startActivity(directIntent) }
        .onFailure { openAppDetailsSettings(context) }
}

private fun openXiaomiAutoStartSettings(context: Context) {
    val candidates = listOf(
        Intent().apply {
            component = ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            )
        },
        Intent("miui.intent.action.OP_AUTO_START").apply {
            addCategory(Intent.CATEGORY_DEFAULT)
        },
        Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.PermissionsEditorActivity"
            )
            putExtra("extra_pkgname", context.packageName)
        }
    )
    for (intent in candidates) {
        if (runCatching { context.startActivity(intent) }.isSuccess) return
    }
    openAppDetailsSettings(context)
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
    }
    context.startActivity(intent)
}

private fun hasMediaImagePermission(context: Context): Boolean {
    val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
    else Manifest.permission.READ_EXTERNAL_STORAGE
    return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
}
