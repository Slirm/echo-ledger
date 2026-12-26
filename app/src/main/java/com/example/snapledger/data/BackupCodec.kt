package com.example.snapledger.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class BackupPayload(
    val bills: List<Bill>,
    val merchantRules: Map<String, String>,
    val settings: AppSettings? = null
)

object BackupCodec {
    private val timeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun exportCsv(bills: List<Bill>): String = buildString {
        // UTF-8 BOM prevents mojibake when opened directly in Excel on Windows
        append('\uFEFF')
        appendLine("时间,类型,金额(元),分类,商户,摘要,支付方式,来源")
        val zone = ZoneId.systemDefault()
        for (bill in bills) {
            val time = Instant.ofEpochMilli(bill.occurredAt).atZone(zone).format(timeFmt)
            appendLine(
                listOf(
                    time,
                    bill.type.label,
                    formatCentPlain(bill.amountCent),
                    bill.category,
                    bill.merchant,
                    bill.summary,
                    bill.payMethod,
                    bill.source.label
                ).joinToString(",") { csvEscape(it) }
            )
        }
    }

    fun exportJson(
        bills: List<Bill>,
        rules: Map<String, String>,
        settings: AppSettings? = null
    ): String {
        val root = JSONObject()
        root.put("version", if (settings != null) 2 else 1)
        root.put("exportedAt", System.currentTimeMillis())

        val billArr = JSONArray()
        for (bill in bills) {
            billArr.put(
                JSONObject().apply {
                    put("type", bill.type.name)
                    put("amountCent", bill.amountCent)
                    put("merchant", bill.merchant)
                    put("summary", bill.summary)
                    put("category", bill.category)
                    put("payMethod", bill.payMethod)
                    put("source", bill.source.name)
                    put("sourceApp", bill.sourceApp)
                    put("occurredAt", bill.occurredAt)
                    put("rawText", bill.rawText)
                    put("isDraft", bill.isDraft)
                    put("includeInBudget", bill.includeInBudget)
                    if (bill.platformTag.isNotEmpty()) put("platformTag", bill.platformTag)
                }
            )
        }
        root.put("bills", billArr)

        val rulesObj = JSONObject()
        for ((k, v) in rules) rulesObj.put(k, v)
        root.put("merchantRules", rulesObj)

        if (settings != null) {
            // Intentionally excludes apiKey so backups never leak credentials
            val settingsObj = JSONObject().apply {
                put("monthlyBudgetCent", settings.monthlyBudgetCent)
                put("expenseCategories", JSONArray(serializeStringList(settings.expenseCategories)))
                put("incomeCategories", JSONArray(serializeStringList(settings.incomeCategories)))
                put("recurringBills", JSONArray(serializeRecurringBills(settings.recurringBills)))
                put("enableAutoIgnore", settings.enableAutoIgnore)
                put("autoIgnoreKeywords", JSONArray(serializeStringList(settings.autoIgnoreKeywords)))
            }
            root.put("settings", settingsObj)
        }

        return root.toString(2)
    }

    fun parseJson(raw: String): Pair<List<Bill>, Map<String, String>> {
        val payload = parseFullBackup(raw, baseSettings = null)
        return payload.bills to payload.merchantRules
    }

    fun parseFullBackup(raw: String, baseSettings: AppSettings?): BackupPayload {
        val root = JSONObject(raw)
        val bills = mutableListOf<Bill>()
        val billArr = root.optJSONArray("bills") ?: JSONArray()
        for (i in 0 until billArr.length()) {
            val obj = billArr.getJSONObject(i)
            bills.add(
                Bill(
                    type = BillType.fromString(obj.optString("type")),
                    amountCent = obj.optLong("amountCent", 0L),
                    merchant = obj.optString("merchant", "未知商户"),
                    summary = obj.optString("summary", ""),
                    category = obj.optString("category", "其他"),
                    payMethod = obj.optString("payMethod", ""),
                    source = BillSource.fromString(obj.optString("source")),
                    sourceApp = obj.optString("sourceApp", ""),
                    occurredAt = obj.optLong("occurredAt", System.currentTimeMillis()),
                    rawText = obj.optString("rawText", ""),
                    isDraft = obj.optBoolean("isDraft", false),
                    includeInBudget = obj.optBoolean("includeInBudget", true),
                    platformTag = obj.optString("platformTag", "")
                )
            )
        }
        val rules = mutableMapOf<String, String>()
        val rulesObj = root.optJSONObject("merchantRules")
        if (rulesObj != null) {
            val keys = rulesObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                rules[k] = rulesObj.optString(k, "")
            }
        }

        val settingsObj = root.optJSONObject("settings")
        val restoredSettings = if (settingsObj != null && baseSettings != null) {
            val expCats = settingsObj.optJSONArray("expenseCategories")?.let {
                normalizeCategoryList(parseStringList(it.toString(), baseSettings.expenseCategories), DEFAULT_CATEGORIES)
            } ?: baseSettings.expenseCategories
            val incCats = settingsObj.optJSONArray("incomeCategories")?.let {
                normalizeCategoryList(parseStringList(it.toString(), baseSettings.incomeCategories), INCOME_CATEGORIES)
            } ?: baseSettings.incomeCategories
            val recurring = settingsObj.optJSONArray("recurringBills")?.let {
                parseRecurringBills(it.toString())
            } ?: baseSettings.recurringBills
            val ignoreKws = settingsObj.optJSONArray("autoIgnoreKeywords")?.let {
                parseStringList(it.toString(), baseSettings.autoIgnoreKeywords)
            } ?: baseSettings.autoIgnoreKeywords
            baseSettings.copy(
                monthlyBudgetCent = settingsObj.optLong("monthlyBudgetCent", baseSettings.monthlyBudgetCent).coerceAtLeast(0L),
                expenseCategories = expCats,
                incomeCategories = incCats,
                recurringBills = recurring,
                enableAutoIgnore = settingsObj.optBoolean("enableAutoIgnore", baseSettings.enableAutoIgnore),
                autoIgnoreKeywords = ignoreKws
            )
        } else {
            null
        }

        return BackupPayload(bills = bills, merchantRules = rules, settings = restoredSettings)
    }

    private fun csvEscape(value: String): String {
        val needsQuote = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        return if (needsQuote) "\"${value.replace("\"", "\"\"")}\"" else value
    }
}
