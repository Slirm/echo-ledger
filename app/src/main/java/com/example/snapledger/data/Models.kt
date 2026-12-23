package com.example.snapledger.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class BillType(val label: String) {
    EXPENSE("支出"),
    INCOME("收入"),
    REFUND("退款");

    companion object {
        fun fromString(raw: String?): BillType =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: EXPENSE
    }
}

enum class BillSource(val label: String, val richness: Int) {
    NOTIFICATION("通知", 1),
    SCREENSHOT("截图", 3),
    SHARE("分享", 3),
    ACCESSIBILITY("自动", 4),
    MANUAL("手动", 4);

    companion object {
        fun fromString(raw: String?): BillSource =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: NOTIFICATION
    }
}

data class Bill(
    val id: Long = 0L,
    val type: BillType = BillType.EXPENSE,
    val amountCent: Long,
    val merchant: String,
    val summary: String = "",
    val category: String = "餐饮",
    val payMethod: String = "",
    val source: BillSource = BillSource.NOTIFICATION,
    val sourceApp: String = "",
    val occurredAt: Long = System.currentTimeMillis(),
    val rawText: String = "",
    val isDraft: Boolean = false,
    val includeInBudget: Boolean = true
)

data class PendingTask(
    val id: Long = 0L,
    val rawText: String,
    val source: BillSource,
    val sourceApp: String,
    val occurredAt: Long,
    val draftBillId: Long? = null,
    val retryCount: Int = 0
)

data class SavingsGoal(
    val id: Long,
    val title: String,
    val targetCent: Long,
    val savedCent: Long
)

enum class RecurringCycle(val label: String) {
    DAILY("天"),
    WEEKLY("周"),
    MONTHLY("月");

    companion object {
        fun fromString(raw: String?): RecurringCycle =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: MONTHLY
    }
}

enum class DailySubMode(val label: String) {
    EVERY_DAY("每天"),
    WEEKDAYS("工作日");

    companion object {
        fun fromString(raw: String?): DailySubMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: EVERY_DAY
    }
}

enum class RecurringEndMode(val label: String) {
    NEVER("永不结束"),
    ON_DATE("按日期结束");

    companion object {
        fun fromString(raw: String?): RecurringEndMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: NEVER
    }
}

val WEEKDAY_LABELS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

data class RecurringBill(
    val id: Long,
    val title: String,
    val amountCent: Long,
    val category: String,
    val type: BillType = BillType.EXPENSE,
    val dayOfMonth: Int = 1, // 1..31
    val payMethod: String = "",
    val enabled: Boolean = true,
    val lastAppliedMonth: String = "", // Legacy "YYYY-MM"
    val note: String = "",
    val includeInBudget: Boolean = true,
    val cycle: RecurringCycle = RecurringCycle.MONTHLY,
    val dailyMode: DailySubMode = DailySubMode.EVERY_DAY,
    val dayOfWeek: Int = 1, // 1 (周一) .. 7 (周日)
    val startDate: String = "", // "YYYY-MM-DD"
    val endMode: RecurringEndMode = RecurringEndMode.NEVER,
    val endDate: String = "", // "YYYY-MM-DD"
    val lastAppliedDate: String = "" // "YYYY-MM-DD"
) {
    fun displayTitle(): String =
        note.trim().ifEmpty { title.trim().ifEmpty { category } }

    fun cycleSummaryText(): String = when (cycle) {
        RecurringCycle.DAILY -> dailyMode.label
        RecurringCycle.WEEKLY -> "每${WEEKDAY_LABELS.getOrElse((dayOfWeek - 1).coerceIn(0, 6)) { "周一" }}"
        RecurringCycle.MONTHLY -> "每月${dayOfMonth.coerceIn(1, 31)}号"
    }
}

data class MerchantRule(
    val keyword: String,
    val category: String,
    val updatedAt: Long = 0L
)

data class AppSettings(
    val apiBaseUrl: String = "https://api.xiaomimimo.com/v1",
    val apiKey: String = "",
    val modelName: String = "mimo-v2.6-flash",
    val enableScreenshotMonitor: Boolean = true,
    val enableVibration: Boolean = true,
    val enableSound: Boolean = false,
    val hideFromRecents: Boolean = true,
    val monthlyBudgetCent: Long = 500_000L,
    val goals: List<SavingsGoal> = defaultGoals(),
    val recurringBills: List<RecurringBill> = defaultRecurringBills(),
    val enableAutoIgnore: Boolean = true,
    val autoIgnoreKeywords: List<String> = defaultAutoIgnoreKeywords(),
    val expenseCategories: List<String> = DEFAULT_CATEGORIES,
    val incomeCategories: List<String> = INCOME_CATEGORIES
) {
    fun categoriesForType(type: BillType): List<String> =
        if (type == BillType.INCOME) incomeCategories.ifEmpty { INCOME_CATEGORIES }
        else expenseCategories.ifEmpty { DEFAULT_CATEGORIES }

    fun allUniqueCategories(): List<String> =
        (expenseCategories.ifEmpty { DEFAULT_CATEGORIES } + incomeCategories.ifEmpty { INCOME_CATEGORIES }).distinct()
}

fun normalizeCategoryList(list: List<String>, fallback: List<String>): List<String> {
    val cleaned = list.map { it.trim().take(8) }.filter { it.isNotEmpty() }.distinct()
    return cleaned.ifEmpty { fallback }
}

/**
 * Matches a merchant name against user-defined rules:
 * 1. Case-insensitive exact match wins immediately.
 * 2. Otherwise, the longest keyword contained in the merchant name wins
 *    (so "茶百道" takes priority over "茶").
 */
fun matchMerchantRule(merchant: String, rules: List<MerchantRule>): String? {
    val target = merchant.trim()
    if (target.isEmpty() || rules.isEmpty()) return null
    rules.firstOrNull { it.keyword.trim().equals(target, ignoreCase = true) }?.let {
        return it.category.takeIf { cat -> cat.isNotBlank() }
    }
    return rules
        .asSequence()
        .map { it.keyword.trim() to it.category }
        .filter { (kw, cat) -> kw.isNotEmpty() && cat.isNotBlank() && target.contains(kw, ignoreCase = true) }
        .maxByOrNull { (kw, _) -> kw.length }
        ?.second
}

fun defaultAutoIgnoreKeywords(): List<String> = listOf(
    "蚂蚁财富", "基金销售", "基金定投", "定投", "基金份额", "基金申购",
    "投资理财", "余额宝转入", "零钱通转入", "理财通",
    "信用卡还款", "花呗还款", "还花呗"
)

val DEFAULT_CATEGORIES = listOf(
    "交通", "餐饮", "住房", "购物", "娱乐", "通讯", "医疗", "教育", "投资"
)

val INCOME_CATEGORIES = listOf(
    "工资", "奖金", "副业", "投资", "其它收入"
)

fun defaultGoals(): List<SavingsGoal> = listOf(
    SavingsGoal(1L, "应急备用金", 5_000_000L, 1_800_000L),
    SavingsGoal(2L, "年度旅行基金", 1_000_000L, 350_000L)
)

fun defaultRecurringBills(): List<RecurringBill> = listOf(
    RecurringBill(1L, "每月工资", 1_000_000L, "工资", BillType.INCOME, 15, "", enabled = false, note = "每月工资"),
    RecurringBill(2L, "每月房租", 150_000L, "住房", BillType.EXPENSE, 10, "", enabled = false, note = "每月房租", includeInBudget = false),
    RecurringBill(3L, "手机话费", 6_000L, "通讯", BillType.EXPENSE, 1, "", enabled = false, note = "手机话费")
)

fun serializeGoals(goals: List<SavingsGoal>): String {
    val arr = JSONArray()
    for (g in goals) {
        arr.put(
            JSONObject().apply {
                put("id", g.id)
                put("title", g.title)
                put("targetCent", g.targetCent)
                put("savedCent", g.savedCent)
            }
        )
    }
    return arr.toString()
}

fun parseGoals(raw: String?): List<SavingsGoal> {
    if (raw.isNullOrBlank()) return defaultGoals()
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    SavingsGoal(
                        id = o.optLong("id", i + 1L),
                        title = o.optString("title", "攒钱目标"),
                        targetCent = o.optLong("targetCent", 100_000L).coerceAtLeast(100L),
                        savedCent = o.optLong("savedCent", 0L).coerceAtLeast(0L)
                    )
                )
            }
        }
    }.getOrElse { defaultGoals() }
}

fun serializeRecurringBills(list: List<RecurringBill>): String {
    val arr = JSONArray()
    for (r in list) {
        arr.put(
            JSONObject().apply {
                put("id", r.id)
                put("title", r.title)
                put("amountCent", r.amountCent)
                put("category", r.category)
                put("type", r.type.name)
                put("dayOfMonth", r.dayOfMonth)
                put("payMethod", r.payMethod)
                put("enabled", r.enabled)
                put("lastAppliedMonth", r.lastAppliedMonth)
                put("note", r.note)
                put("includeInBudget", r.includeInBudget)
                put("cycle", r.cycle.name)
                put("dailyMode", r.dailyMode.name)
                put("dayOfWeek", r.dayOfWeek)
                put("startDate", r.startDate)
                put("endMode", r.endMode.name)
                put("endDate", r.endDate)
                put("lastAppliedDate", r.lastAppliedDate)
            }
        )
    }
    return arr.toString()
}

fun parseRecurringBills(raw: String?): List<RecurringBill> {
    if (raw.isNullOrBlank()) return defaultRecurringBills()
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val legacyTitle = o.optString("title", "")
                val parsedNote = o.optString("note", legacyTitle)
                add(
                    RecurringBill(
                        id = o.optLong("id", i + 1L),
                        title = legacyTitle.ifBlank { parsedNote.ifBlank { "定时记账" } },
                        amountCent = o.optLong("amountCent", 0L).coerceAtLeast(0L),
                        category = o.optString("category", "住房"),
                        type = BillType.fromString(o.optString("type", "EXPENSE")),
                        dayOfMonth = o.optInt("dayOfMonth", 1).coerceIn(1, 31),
                        payMethod = o.optString("payMethod", ""),
                        enabled = o.optBoolean("enabled", true),
                        lastAppliedMonth = o.optString("lastAppliedMonth", ""),
                        note = parsedNote,
                        includeInBudget = o.optBoolean("includeInBudget", true),
                        cycle = RecurringCycle.fromString(o.optString("cycle", "MONTHLY")),
                        dailyMode = DailySubMode.fromString(o.optString("dailyMode", "EVERY_DAY")),
                        dayOfWeek = o.optInt("dayOfWeek", 1).coerceIn(1, 7),
                        startDate = o.optString("startDate", ""),
                        endMode = RecurringEndMode.fromString(o.optString("endMode", "NEVER")),
                        endDate = o.optString("endDate", ""),
                        lastAppliedDate = o.optString("lastAppliedDate", "")
                    )
                )
            }
        }
    }.getOrElse { defaultRecurringBills() }
}

fun serializeStringList(list: List<String>): String {
    val arr = JSONArray()
    for (item in list) {
        val clean = item.trim()
        if (clean.isNotEmpty()) arr.put(clean)
    }
    return arr.toString()
}

fun parseStringList(raw: String?, fallback: List<String>): List<String> {
    if (raw == null) return fallback
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "").trim()
                if (item.isNotEmpty() && item !in this) add(item)
            }
        }
    }.getOrElse { fallback }
}

fun formatCent(amountCent: Long): String =
    String.format(Locale.US, "%,.2f", amountCent / 100.0)

fun formatCentPlain(amountCent: Long): String =
    String.format(Locale.US, "%.2f", amountCent / 100.0)
