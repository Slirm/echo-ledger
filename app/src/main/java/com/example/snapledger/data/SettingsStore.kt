package com.example.snapledger.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("snap_ledger_prefs", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settingsFlow: StateFlow<AppSettings> = _settings.asStateFlow()

    fun current(): AppSettings = _settings.value

    fun save(settings: AppSettings) {
        val cleaned = settings.copy(
            apiBaseUrl = settings.apiBaseUrl.trim().trimEnd('/'),
            apiKey = settings.apiKey.trim(),
            modelName = settings.modelName.trim(),
            monthlyBudgetCent = settings.monthlyBudgetCent.coerceAtLeast(0L),
            autoIgnoreKeywords = settings.autoIgnoreKeywords.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            expenseCategories = normalizeCategoryList(settings.expenseCategories, DEFAULT_CATEGORIES),
            incomeCategories = normalizeCategoryList(settings.incomeCategories, INCOME_CATEGORIES)
        )
        prefs.edit()
            .putString("api_base_url", cleaned.apiBaseUrl)
            .putString("api_key", cleaned.apiKey)
            .putString("model_name", cleaned.modelName)
            .putBoolean("enable_screenshot_monitor", cleaned.enableScreenshotMonitor)
            .putBoolean("enable_vibration", cleaned.enableVibration)
            .putBoolean("enable_sound", cleaned.enableSound)
            .putBoolean("hide_from_recents", cleaned.hideFromRecents)
            .putLong("monthly_budget_cent", cleaned.monthlyBudgetCent)
            .putString("recurring_bills_json", serializeRecurringBills(cleaned.recurringBills))
            .putBoolean("enable_auto_ignore", cleaned.enableAutoIgnore)
            .putString("auto_ignore_keywords_json", serializeStringList(cleaned.autoIgnoreKeywords))
            .putString("expense_categories_json", serializeStringList(cleaned.expenseCategories))
            .putString("income_categories_json", serializeStringList(cleaned.incomeCategories))
            .apply()
        _settings.value = cleaned
    }

    private fun load(): AppSettings {
        val defaults = AppSettings()
        val legacyDefault13 = setOf(
            "蚂蚁财富", "基金销售", "基金定投", "定投", "基金份额", "基金申购",
            "投资理财", "余额宝转入", "零钱通转入", "理财通",
            "信用卡还款", "花呗还款", "还花呗"
        )
        val rawIgnore = parseStringList(
            prefs.getString("auto_ignore_keywords_json", null),
            defaults.autoIgnoreKeywords
        )
        // Migrate untouched legacy 13-item default set cleanly to the trimmed 3-item defaults
        val resolvedIgnore = if (rawIgnore.size == legacyDefault13.size && rawIgnore.toSet() == legacyDefault13) {
            prefs.edit().putString("auto_ignore_keywords_json", serializeStringList(defaults.autoIgnoreKeywords)).apply()
            defaults.autoIgnoreKeywords
        } else {
            rawIgnore
        }
        return AppSettings(
            apiBaseUrl = prefs.getString("api_base_url", defaults.apiBaseUrl) ?: defaults.apiBaseUrl,
            apiKey = prefs.getString("api_key", defaults.apiKey) ?: defaults.apiKey,
            modelName = prefs.getString("model_name", defaults.modelName) ?: defaults.modelName,
            enableScreenshotMonitor = prefs.getBoolean("enable_screenshot_monitor", defaults.enableScreenshotMonitor),
            enableVibration = prefs.getBoolean("enable_vibration", defaults.enableVibration),
            enableSound = prefs.getBoolean("enable_sound", defaults.enableSound),
            hideFromRecents = prefs.getBoolean("hide_from_recents", defaults.hideFromRecents),
            monthlyBudgetCent = prefs.getLong("monthly_budget_cent", defaults.monthlyBudgetCent),
            recurringBills = parseRecurringBills(prefs.getString("recurring_bills_json", null)),
            enableAutoIgnore = prefs.getBoolean("enable_auto_ignore", defaults.enableAutoIgnore),
            autoIgnoreKeywords = resolvedIgnore,
            expenseCategories = normalizeCategoryList(
                parseStringList(prefs.getString("expense_categories_json", null), DEFAULT_CATEGORIES),
                DEFAULT_CATEGORIES
            ),
            incomeCategories = normalizeCategoryList(
                parseStringList(prefs.getString("income_categories_json", null), INCOME_CATEGORIES),
                INCOME_CATEGORIES
            )
        )
    }
}
