package com.example.snapledger.data

import com.example.snapledger.domain.LocalRegexParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object OpenAiBillClient {

    private fun buildSystemPrompt(allowedCategories: List<String>): String = """
        你是一个精准的中国移动支付账单解析器。只根据用户提供的支付通知或截图OCR纯文本，输出严格 JSON，不要输出任何额外解释或 Markdown。
        JSON 字段要求：
        - is_bill: boolean（非支付/消费/收款/退款文本则为 false）
        - type: "EXPENSE" | "INCOME" | "REFUND"
        - amount: number（元，正数，保留两位小数；若为优惠后实付，取实付金额）
        - merchant: string（商户名，尽量简短干净）
        - summary: string（商品或订单摘要，20字以内，无则空串）
        - category: string（仅从以下选择：${allowedCategories.joinToString("/")}）
        - pay_method: string（如 微信支付/支付宝/招商银行 等，无则空串）
    """.trimIndent()

    suspend fun parseBillText(
        settings: AppSettings,
        rawText: String,
        source: BillSource,
        sourceApp: String,
        occurredAt: Long,
        ruleLookup: (String) -> String?
    ): Result<Bill?> = withContext(Dispatchers.IO) {
        if (settings.apiKey.isBlank() || settings.apiBaseUrl.isBlank() || settings.modelName.isBlank()) {
            return@withContext Result.failure(IllegalStateException("未配置 API Base URL / Key / Model"))
        }
        val endpoint = "${settings.apiBaseUrl.trimEnd('/')}/chat/completions"
        if (!endpoint.startsWith("https://")) {
            return@withContext Result.failure(IllegalArgumentException("为符合 Android 17 安全要求，API 地址必须使用 https://"))
        }

        val allowedCategories = settings.allUniqueCategories()
        try {
            val payload = JSONObject().apply {
                put("model", settings.modelName)
                put("temperature", 0.0)
                put("response_format", JSONObject().put("type", "json_object"))
                put(
                    "messages",
                    JSONArray()
                        .put(JSONObject().put("role", "system").put("content", buildSystemPrompt(allowedCategories)))
                        .put(JSONObject().put("role", "user").put("content", rawText.take(2000)))
                )
            }
            val responseBody = postJson(endpoint, settings.apiKey, payload.toString())
            val content = JSONObject(responseBody)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")

            val bill = parseAiJson(content, source, sourceApp, occurredAt, rawText, ruleLookup, allowedCategories)
            Result.success(bill)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun testConnection(settings: AppSettings): Result<String> = withContext(Dispatchers.IO) {
        val sample = "微信支付：支付成功，向瑞幸咖啡付款 ¥19.90，商品：生椰拿铁"
        parseBillText(settings, sample, BillSource.MANUAL, "test", System.currentTimeMillis()) { null }
            .map { bill ->
                if (bill != null) "连通成功：${bill.merchant} -¥${formatCent(bill.amountCent)} (${bill.category})"
                else "连通成功，但模型未识别出示例账单"
            }
    }

    fun parseAiJson(
        content: String,
        source: BillSource,
        sourceApp: String,
        occurredAt: Long,
        rawText: String,
        ruleLookup: (String) -> String?,
        allowedCategories: List<String> = DEFAULT_CATEGORIES
    ): Bill? {
        val cleaned = content.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val jsonStart = cleaned.indexOf('{')
        val jsonEnd = cleaned.lastIndexOf('}')
        if (jsonStart < 0 || jsonEnd <= jsonStart) return null

        val obj = JSONObject(cleaned.substring(jsonStart, jsonEnd + 1))
        if (!obj.optBoolean("is_bill", false)) return null

        val amountRaw = obj.opt("amount")?.toString() ?: return null
        val amountCent = LocalRegexParser.yuanStringToCent(amountRaw) ?: return null
        if (amountCent <= 0L) return null

        val merchant = obj.optString("merchant", "").trim().ifEmpty { "未知商户" }
        val summary = obj.optString("summary", "").trim()
        val aiCategory = obj.optString("category", "其他").trim().ifEmpty { "其他" }
        val remembered = ruleLookup(merchant)
        val finalCategory = when {
            !remembered.isNullOrBlank() -> remembered
            aiCategory in allowedCategories -> aiCategory
            else -> LocalRegexParser.inferCategory(merchant, summary, rawText, ruleLookup)
        }

        return Bill(
            type = BillType.fromString(obj.optString("type", "EXPENSE")),
            amountCent = amountCent,
            merchant = merchant,
            summary = summary,
            category = finalCategory,
            payMethod = obj.optString("pay_method", "").trim(),
            source = source,
            sourceApp = sourceApp,
            occurredAt = occurredAt,
            rawText = rawText,
            isDraft = false
        )
    }

    private fun postJson(endpoint: String, apiKey: String, body: String): String {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IOException("HTTP $code: ${text.take(200)}")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }
}
