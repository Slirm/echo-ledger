package com.example.snapledger.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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

    fun exportJson(bills: List<Bill>, rules: Map<String, String>): String {
        val root = JSONObject()
        root.put("version", 1)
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
                }
            )
        }
        root.put("bills", billArr)

        val rulesObj = JSONObject()
        for ((k, v) in rules) rulesObj.put(k, v)
        root.put("merchantRules", rulesObj)

        return root.toString(2)
    }

    fun parseJson(raw: String): Pair<List<Bill>, Map<String, String>> {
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
                    includeInBudget = obj.optBoolean("includeInBudget", true)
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
        return bills to rules
    }

    private fun csvEscape(value: String): String {
        val needsQuote = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        return if (needsQuote) "\"${value.replace("\"", "\"\"")}\"" else value
    }
}
