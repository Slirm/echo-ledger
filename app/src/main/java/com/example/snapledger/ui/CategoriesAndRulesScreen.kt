package com.example.snapledger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.snapledger.data.AppSettings
import com.example.snapledger.data.DEFAULT_CATEGORIES
import com.example.snapledger.data.INCOME_CATEGORIES
import com.example.snapledger.data.MerchantRule
import com.example.snapledger.data.defaultAutoIgnoreKeywords
import com.example.snapledger.data.normalizeCategoryList

private val SUGGESTED_EXPENSE_CATEGORIES = listOf(
    "宠物", "健身", "奶茶", "咖啡", "育儿", "护肤", "旅行", "人情", "数码", "零食", "日用品"
)

private val SUGGESTED_INCOME_CATEGORIES = listOf(
    "理财", "报销", "退款", "礼金", "兼职", "租金"
)

private enum class CategoryKind(val label: String) {
    EXPENSE("支出分类"),
    INCOME("收入分类")
}

@Composable
fun CategoriesManageScreen(
    settings: AppSettings,
    onSaveSettings: (AppSettings) -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    var editingCategoryKind by remember { mutableStateOf<CategoryKind?>(null) }
    var editingCategoryName by remember { mutableStateOf<String?>(null) }
    var showCategoryDialog by remember { mutableStateOf(false) }

    val expenseCats = settings.expenseCategories.ifEmpty { DEFAULT_CATEGORIES }
    val incomeCats = settings.incomeCategories.ifEmpty { INCOME_CATEGORIES }

    EmeraldBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            ManageTopBar(
                title = "分类管理",
                actionLabel = "新分类",
                onBack = onClose,
                onAction = {
                    editingCategoryKind = CategoryKind.EXPENSE
                    editingCategoryName = null
                    showCategoryDialog = true
                }
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CategoryGroupCard(
                    title = "支出分类",
                    subtitle = "点击标签可改名或删除",
                    categories = expenseCats,
                    onAddClick = {
                        editingCategoryKind = CategoryKind.EXPENSE
                        editingCategoryName = null
                        showCategoryDialog = true
                    },
                    onCategoryClick = { name ->
                        editingCategoryKind = CategoryKind.EXPENSE
                        editingCategoryName = name
                        showCategoryDialog = true
                    },
                    onResetDefault = {
                        onSaveSettings(settings.copy(expenseCategories = DEFAULT_CATEGORIES))
                    }
                )

                CategoryGroupCard(
                    title = "收入分类",
                    subtitle = "点击标签可改名或删除",
                    categories = incomeCats,
                    onAddClick = {
                        editingCategoryKind = CategoryKind.INCOME
                        editingCategoryName = null
                        showCategoryDialog = true
                    },
                    onCategoryClick = { name ->
                        editingCategoryKind = CategoryKind.INCOME
                        editingCategoryName = name
                        showCategoryDialog = true
                    },
                    onResetDefault = {
                        onSaveSettings(settings.copy(incomeCategories = INCOME_CATEGORIES))
                    }
                )

                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showCategoryDialog && editingCategoryKind != null) {
        val kind = editingCategoryKind!!
        val originalName = editingCategoryName
        val currentList = if (kind == CategoryKind.EXPENSE) expenseCats else incomeCats
        val suggestions = if (kind == CategoryKind.EXPENSE) SUGGESTED_EXPENSE_CATEGORIES else SUGGESTED_INCOME_CATEGORIES
        CategoryEditDialog(
            kindLabel = kind.label,
            initialName = originalName,
            existingCategories = currentList,
            suggestions = suggestions.filter { it !in currentList },
            onDismiss = { showCategoryDialog = false },
            onSave = { newName ->
                val updated = if (originalName == null) {
                    currentList + newName
                } else {
                    currentList.map { if (it == originalName) newName else it }
                }
                val fallback = if (kind == CategoryKind.EXPENSE) DEFAULT_CATEGORIES else INCOME_CATEGORIES
                val normalized = normalizeCategoryList(updated, fallback)
                onSaveSettings(
                    if (kind == CategoryKind.EXPENSE) settings.copy(expenseCategories = normalized)
                    else settings.copy(incomeCategories = normalized)
                )
                showCategoryDialog = false
            },
            onDelete = if (originalName != null && currentList.size > 1) {
                {
                    val remaining = currentList.filter { it != originalName }
                    val fallback = if (kind == CategoryKind.EXPENSE) DEFAULT_CATEGORIES else INCOME_CATEGORIES
                    val normalized = normalizeCategoryList(remaining, fallback)
                    onSaveSettings(
                        if (kind == CategoryKind.EXPENSE) settings.copy(expenseCategories = normalized)
                        else settings.copy(incomeCategories = normalized)
                    )
                    showCategoryDialog = false
                }
            } else null
        )
    }
}

@Composable
fun MerchantRulesScreen(
    settings: AppSettings,
    rules: List<MerchantRule>,
    onSaveRule: (oldKeyword: String, newKeyword: String, category: String) -> Unit,
    onDeleteRule: (keyword: String) -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    var editingRule by remember { mutableStateOf<MerchantRule?>(null) }
    var showRuleDialog by remember { mutableStateOf(false) }

    val allCats = remember(settings.expenseCategories, settings.incomeCategories) {
        settings.allUniqueCategories()
    }

    EmeraldBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            ManageTopBar(
                title = "商户归类规则",
                actionLabel = "新规则",
                onBack = onClose,
                onAction = {
                    editingRule = null
                    showRuleDialog = true
                }
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "rules_hint") {
                    Text(
                        text = "商户名包含关键词时自动归入对应分类（长关键词优先）。",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldTokens.TextSecondary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }

                if (rules.isEmpty()) {
                    item(key = "rules_empty") {
                        GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "暂无商户规则",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = EmeraldTokens.TextPrimary
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "点右上角「+ 新规则」添加（如：瑞幸 → 咖啡），\n或在悬浮卡片改分类后会自动记住。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldTokens.TextSecondary
                                )
                            }
                        }
                    }
                } else {
                    items(items = rules, key = { it.keyword }) { rule ->
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 16.dp,
                            onClick = {
                                editingRule = rule
                                showRuleDialog = true
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CategoryIconBadge(
                                    category = rule.category,
                                    merchant = rule.keyword,
                                    size = 38.dp
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = rule.keyword,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = EmeraldTokens.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "归类为 · ${rule.category}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = categoryAccentColor(rule.category)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            editingRule = rule
                                            showRuleDialog = true
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Edit,
                                        contentDescription = "编辑",
                                        tint = EmeraldTokens.TextSecondary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .clickable { onDeleteRule(rule.keyword) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = AppIcons.DeleteOutline,
                                        contentDescription = "删除",
                                        tint = EmeraldTokens.DangerCoral,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRuleDialog) {
        MerchantRuleEditDialog(
            initial = editingRule,
            categories = allCats,
            onDismiss = { showRuleDialog = false },
            onSave = { oldKeyword, newKeyword, category ->
                onSaveRule(oldKeyword, newKeyword, category)
                showRuleDialog = false
            },
            onDelete = editingRule?.let { target ->
                {
                    onDeleteRule(target.keyword)
                    showRuleDialog = false
                }
            }
        )
    }
}

@Composable
private fun ManageTopBar(
    title: String,
    actionLabel: String,
    onBack: () -> Unit,
    onAction: () -> Unit
) {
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
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = AppIcons.ArrowBack,
                contentDescription = "返回",
                tint = EmeraldTokens.TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
            fontWeight = FontWeight.Bold,
            color = EmeraldTokens.TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(EmeraldTokens.CharcoalTop)
                .clickable(onClick = onAction)
                .padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = AppIcons.Add,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryGroupCard(
    title: String,
    subtitle: String,
    categories: List<String>,
    onAddClick: () -> Unit,
    onCategoryClick: (String) -> Unit,
    onResetDefault: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$title (${categories.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = EmeraldTokens.TextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "恢复默认",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldTokens.TextSecondary,
                        modifier = Modifier.clickable(onClick = onResetDefault)
                    )
                    Text(
                        text = "+ 新增",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldTokens.Emerald,
                        modifier = Modifier.clickable(onClick = onAddClick)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = EmeraldTokens.TextSecondary
            )
            Spacer(Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (cat in categories) {
                    val accent = categoryAccentColor(cat)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(accent.copy(alpha = 0.09f))
                            .border(1.dp, accent.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                            .clickable { onCategoryClick(cat) }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                        Text(
                            text = cat,
                            style = MaterialTheme.typography.labelMedium,
                            color = EmeraldTokens.TextPrimary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryEditDialog(
    kindLabel: String,
    initialName: String?,
    existingCategories: List<String>,
    suggestions: List<String>,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onDelete: (() -> Unit)?
) {
    var name by remember(initialName) { mutableStateOf(initialName.orEmpty()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    SnapDialog(
        title = if (initialName == null) "新增$kindLabel" else "编辑$kindLabel",
        onDismiss = onDismiss,
        content = {
            Column(
                modifier = Modifier
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        if (it.length <= 8) {
                            name = it
                            errorMsg = null
                        }
                    },
                    label = { Text("分类名称（最多 8 字）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, color = EmeraldTokens.DangerCoral, style = MaterialTheme.typography.labelSmall)
                }
                if (initialName == null && suggestions.isNotEmpty()) {
                    Text(
                        text = "快捷推荐：",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldTokens.TextSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (s in suggestions) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(EmeraldTokens.TagBg)
                                    .clickable {
                                        name = s
                                        errorMsg = null
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(s, style = MaterialTheme.typography.labelSmall, color = EmeraldTokens.TextPrimary)
                            }
                        }
                    }
                }
                if (initialName != null && onDelete == null) {
                    Text(
                        text = "至少需要保留 1 个分类。",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldTokens.TextMuted
                    )
                }
            }
        },
        actions = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SnapDialogActionButton(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    containerColor = EmeraldTokens.TagBg,
                    contentColor = EmeraldTokens.TextSecondary
                )
                if (onDelete != null) {
                    SnapDialogActionButton(
                        text = "删除",
                        onClick = onDelete,
                        modifier = Modifier.weight(1f),
                        containerColor = EmeraldTokens.DangerCoral.copy(alpha = 0.12f),
                        contentColor = EmeraldTokens.DangerCoral
                    )
                }
                SnapDialogActionButton(
                    text = "保存",
                    onClick = {
                        val trimmed = name.trim()
                        when {
                            trimmed.isEmpty() -> errorMsg = "请输入分类名称"
                            trimmed != initialName && trimmed in existingCategories -> errorMsg = "该分类已存在"
                            else -> onSave(trimmed)
                        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MerchantRuleEditDialog(
    initial: MerchantRule?,
    categories: List<String>,
    onDismiss: () -> Unit,
    onSave: (oldKeyword: String, newKeyword: String, category: String) -> Unit,
    onDelete: (() -> Unit)?
) {
    val selectableCategories = remember(categories, initial) {
        if (initial != null && initial.category !in categories) categories + initial.category else categories
    }
    var keyword by remember(initial) { mutableStateOf(initial?.keyword.orEmpty()) }
    var selectedCategory by remember(initial) {
        mutableStateOf(initial?.category ?: selectableCategories.firstOrNull().orEmpty())
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    SnapDialog(
        title = if (initial == null) "新增商户规则" else "编辑商户规则",
        onDismiss = onDismiss,
        content = {
            Column(
                modifier = Modifier
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = {
                        keyword = it
                        errorMsg = null
                    },
                    label = { Text("商户名或关键词（如：瑞幸、猫粮）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, color = EmeraldTokens.DangerCoral, style = MaterialTheme.typography.labelSmall)
                }
                HorizontalDivider(color = EmeraldTokens.Divider)
                Text(
                    text = "自动归入分类：",
                    style = MaterialTheme.typography.labelMedium,
                    color = EmeraldTokens.TextSecondary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (cat in selectableCategories) {
                        val selected = selectedCategory == cat
                        val accent = categoryAccentColor(cat)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) accent.copy(alpha = 0.16f) else EmeraldTokens.TagBg)
                                .border(
                                    width = if (selected) 1.dp else 0.dp,
                                    color = if (selected) accent else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { selectedCategory = cat }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = cat,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) accent else EmeraldTokens.TextPrimary
                            )
                        }
                    }
                }
            }
        },
        actions = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SnapDialogActionButton(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    containerColor = EmeraldTokens.TagBg,
                    contentColor = EmeraldTokens.TextSecondary
                )
                if (onDelete != null) {
                    SnapDialogActionButton(
                        text = "删除",
                        onClick = onDelete,
                        modifier = Modifier.weight(1f),
                        containerColor = EmeraldTokens.DangerCoral.copy(alpha = 0.12f),
                        contentColor = EmeraldTokens.DangerCoral
                    )
                }
                SnapDialogActionButton(
                    text = "保存",
                    onClick = {
                        val trimmed = keyword.trim()
                        when {
                            trimmed.isEmpty() -> errorMsg = "请输入商户名或关键词"
                            selectedCategory.isBlank() -> errorMsg = "请选择一个分类"
                            else -> onSave(initial?.keyword.orEmpty(), trimmed, selectedCategory)
                        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoIgnoreRulesScreen(
    settings: AppSettings,
    onSaveSettings: (AppSettings) -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    val keyboardController = LocalSoftwareKeyboardController.current
    var inputText by remember { mutableStateOf("") }
    val enabled = settings.enableAutoIgnore
    val keywords = settings.autoIgnoreKeywords

    fun addFromInput() {
        val parts = inputText
            .split(',', '，', '、', '\n', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (parts.isNotEmpty()) {
            val updated = (keywords + parts).distinct()
            onSaveSettings(settings.copy(autoIgnoreKeywords = updated))
            inputText = ""
            keyboardController?.hide()
        }
    }

    EmeraldBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Top bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable {
                            keyboardController?.hide()
                            onClose()
                        }
                        .align(Alignment.CenterStart),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = AppIcons.ArrowBack,
                        contentDescription = "返回",
                        tint = EmeraldTokens.TextPrimary,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Text(
                    text = "自动忽略规则",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = EmeraldTokens.TextPrimary,
                    modifier = Modifier.align(Alignment.Center)
                )
                TextButton(
                    onClick = {
                        onSaveSettings(
                            settings.copy(
                                enableAutoIgnore = true,
                                autoIgnoreKeywords = defaultAutoIgnoreKeywords()
                            )
                        )
                    },
                    modifier = Modifier.align(Alignment.CenterEnd)
                ) {
                    Text(
                        text = "恢复默认",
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
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Card 1: Master switch with generous spacing
                GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 20.dp)
                        ) {
                            Text(
                                text = "启用自动忽略",
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldTokens.TextPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "通知、无障碍与截屏命中下方词条时静默跳过，不记入账单",
                                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                                color = EmeraldTokens.TextSecondary
                            )
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = { onSaveSettings(settings.copy(enableAutoIgnore = it)) }
                        )
                    }
                }

                // Card 2: Sleek add-keyword input bar
                GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp)
                        ) {
                            if (inputText.isEmpty()) {
                                Text(
                                    text = "输入忽略关键词（如：标普500、定投）",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = EmeraldTokens.TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = EmeraldTokens.TextPrimary
                                ),
                                cursorBrush = SolidColor(EmeraldTokens.CharcoalTop),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { addFromInput() }),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        val canAdd = inputText.trim().isNotEmpty()
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(
                                    if (canAdd) EmeraldTokens.CharcoalTop
                                    else EmeraldTokens.CharcoalTop.copy(alpha = 0.25f)
                                )
                                .clickable(enabled = canAdd) { addFromInput() }
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "添加",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }

                // Card 3: Active keywords chip cloud
                GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "已生效词条",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldTokens.TextPrimary
                            )
                            Text(
                                text = "${keywords.size} 条",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldTokens.TextSecondary
                            )
                        }

                        if (keywords.isEmpty()) {
                            Text(
                                text = "暂无忽略词条，可在上方输入添加，或点右上角恢复默认",
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldTokens.TextMuted,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                for (kw in keywords) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(EmeraldTokens.TagBg)
                                            .clickable {
                                                onSaveSettings(settings.copy(autoIgnoreKeywords = keywords - kw))
                                            }
                                            .padding(start = 12.dp, end = 9.dp, top = 7.dp, bottom = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = kw,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = EmeraldTokens.TextPrimary
                                        )
                                        Icon(
                                            imageVector = AppIcons.Close,
                                            contentDescription = "删除 $kw",
                                            tint = EmeraldTokens.TextMuted,
                                            modifier = Modifier.size(14.dp)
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
