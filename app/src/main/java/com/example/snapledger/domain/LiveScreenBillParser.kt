package com.example.snapledger.domain

import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.BillType

/**
 * Classifies and parses foreground Accessibility / live-capture screens
 * (WeChat Pay, Alipay, UnionPay payment completion & single bill detail screens),
 * while rejecting chat screens, home feeds, delivery trackers, and multi-item history lists.
 */
object LiveScreenBillParser {

    private val cashierTriggerKeywords = listOf(
        "请输入支付密码", "输入支付密码", "验证指纹", "指纹支付", "面容支付", "刷脸支付",
        "确认支付", "确认付款", "立即支付", "立即付款", "使用密码", "确认交易", "免密支付",
        "向商家付款"
    )
    private val cashierWindowClasses = listOf(
        "WalletPayUI", "PayUI", "MspContainerActivity", "FlyBirdWindowActivity",
        "CashierActivity", "RemittanceUI"
    )
    private val wechatTransferResultWindowClasses = listOf(
        "UIPageFragmentActivity", "RemittanceResultNewUI", "RemittanceResultUI"
    )
    private val wechatReceivedResultWindowClasses = listOf(
        "RemittanceDetailUI", "LuckyMoneyDetailUI", "LuckyMoneyNewDetailUI", "LuckyMoneyBeforeDetailUI"
    )
    private val dedicatedPaymentResultWindowClasses = listOf(
        "WalletOrderInfoNewUI", "WalletOrderInfoUI",
        "RemittanceResultNewUI", "RemittanceResultUI", "RemittanceDetailUI",
        "LuckyMoneyDetailUI", "LuckyMoneyNewDetailUI", "LuckyMoneyBeforeDetailUI",
        "PayResultActivity", "ResultPageActivity"
    )
    private val nonPaymentWindowClasses = listOf(
        "LauncherUI", "ChattingMainUI", "ChattingUI", "BaseScanUI", "ImagePreviewUI", "LocalMediaPickerUI"
    )
    private val liveResultStrongPhrases = listOf(
        "支付成功", "付款成功", "交易成功", "支付已完成", "扣款成功"
    )
    private val liveResultExcludePhrases = listOf(
        // 历史账单列表 / 账单详情页
        "全部账单", "账单详情", "交易详情", "交易单号", "商户单号", "转账单号", "订单编号", "订单号",
        // 聊天页面
        "相册", "视频通话", "你发起了一笔转账",
        // 支付宝 / 微信首页与消息列表
        "最近消息", "为你推荐", "我的快递", "消息通知", "服务通知", "支付消息", "交易提醒",
        "朋友圈", "通讯录",
        // 收益 / 额度 / 借贷等非交易推广提醒
        "收益到账啦", "额度提升", "待还款提醒", "借钱", "提额",
        // 外卖 / 电商订单详情与配送进度页（查看外卖到哪、查看物流、售后等）
        "致电骑手", "联系骑手", "联系商家", "再来一单", "再买一单", "再次拼单",
        "配送地址", "收货地址", "订单信息", "商品费用", "查看物流", "确认收货",
        "申请售后", "申请退款", "修改地址", "预计送达", "已送达", "正在配送",
        "骑手已接单", "商家已接单", "商家已发货", "去评价", "写评价", "订单已完成",
        "服务保障", "运费险", "打包费", "配送费", "准时宝", "放心吃"
    )
    private val homeScreenMarkers = listOf(
        "扫一扫", "收付款", "卡包", "蚂蚁保", "市民中心", "理财",
        "闪购", "秒杀", "常用", "发现", "视频号", "淘票票", "菜鸟", "基金"
    )
    private val historicalRelativeTimeRegex = Regex("""\d+\s*(?:分钟前|小时前|天前)""")
    private val prefixedCompletionHeadlines = setOf(
        "微信支付成功", "支付宝付款成功", "支付宝支付成功", "美团支付成功", "云闪付支付成功"
    )
    private val singleBillDetailAnchors = listOf(
        "当前状态", "支付时间", "创建时间", "交易时间", "转账时间", "收款时间", "到账时间",
        "付款方式", "支付方式", "商品说明", "商品名称", "账单详情", "账单分类", "账单管理",
        "交易单号", "商户单号", "转账单号", "付款单号", "商家订单号", "交易订单号", "订单号",
        "收单机构", "商户全称", "收款方全称", "对方账户"
    )
    private val singleBillTimeOrIdAnchors = listOf(
        "支付时间", "创建时间", "交易时间", "转账时间", "收款时间",
        "交易单号", "商户单号", "转账单号", "付款单号", "商家订单号", "交易订单号", "订单号"
    )
    private val wechatRedPacketSenderRegex = Regex("""([^\s\n]{1,18}?)的红包""")

    fun hasCashierTriggerHint(text: String, windowClass: String = ""): Boolean {
        if (windowClass.isNotBlank() && cashierWindowClasses.any { windowClass.contains(it, ignoreCase = true) }) {
            return true
        }
        return text.isNotBlank() && cashierTriggerKeywords.any { text.contains(it) }
    }

    fun isDedicatedPaymentResultWindow(windowClass: String): Boolean =
        windowClass.isNotBlank() &&
            dedicatedPaymentResultWindowClasses.any { windowClass.contains(it, ignoreCase = true) }

    fun isNonPaymentWindow(windowClass: String): Boolean =
        windowClass.isNotBlank() &&
            nonPaymentWindowClasses.any { windowClass.contains(it, ignoreCase = true) }

    fun isWechatTransferCashierWindow(windowClass: String): Boolean =
        windowClass.isNotBlank() && windowClass.contains("RemittanceUI", ignoreCase = true)

    fun isWechatTransferResultWindow(windowClass: String): Boolean =
        windowClass.isNotBlank() &&
            wechatTransferResultWindowClasses.any { windowClass.contains(it, ignoreCase = true) }

    fun isWechatReceivedResultWindow(windowClass: String): Boolean =
        windowClass.isNotBlank() &&
            wechatReceivedResultWindowClasses.any { windowClass.contains(it, ignoreCase = true) }

    /**
     * Restricts automatic background OCR strictly to WeChat notification-less flows
     * (outgoing P2P transfer, incoming transfer receipt, incoming red packet).
     */
    fun isWechatNotificationlessScreen(text: String): Boolean {
        val cleaned = LocalRegexParser.stripSelfBannerLines(text).trim()
        if (cleaned.length < 4) return false
        if (isExcludedNonPaymentScreen(cleaned)) return false
        val hasSignal = LocalRegexParser.wechatP2pTransferRegex.containsMatchIn(cleaned) ||
            isWechatReceivedIncomeScreen(cleaned)
        if (!hasSignal) return false
        return LocalRegexParser.extractAmountCent(cleaned) != null
    }

    private fun isWechatReceivedIncomeScreen(cleaned: String): Boolean =
        LocalRegexParser.wechatDepositedToWalletRegex.containsMatchIn(cleaned) &&
            (LocalRegexParser.wechatReceivedTransferRegex.containsMatchIn(cleaned) || cleaned.contains("的红包"))

    private fun isExcludedNonPaymentScreen(cleaned: String): Boolean {
        val receivedIncome = isWechatReceivedIncomeScreen(cleaned)
        if (liveResultExcludePhrases.any { phrase ->
                if (receivedIncome && phrase == "账单详情") false else cleaned.contains(phrase)
            }
        ) {
            return true
        }
        if (cashierTriggerKeywords.any { cleaned.contains(it) }) return true
        if (historicalRelativeTimeRegex.containsMatchIn(cleaned)) return true
        if (homeScreenMarkers.count { cleaned.contains(it) } >= 2) return true
        return false
    }

    private fun hasStandaloneCompletionHeadline(cleaned: String): Boolean {
        return cleaned.lineSequence().any { raw ->
            val normalized = raw.trim().trimStart('✓', '✔', '√', '●', '•', '·', '○', '◎', '★', '☆', ' ')
            if (normalized.isEmpty() || normalized.length > 18) return@any false
            if (historicalRelativeTimeRegex.containsMatchIn(normalized)) return@any false
            normalized in prefixedCompletionHeadlines ||
                liveResultStrongPhrases.any { phrase ->
                    normalized == phrase || normalized.startsWith(phrase)
                }
        }
    }

    fun hasPaymentCompletionHint(text: String, windowClass: String = ""): Boolean {
        val cleaned = LocalRegexParser.stripSelfBannerLines(text).trim()
        if (cleaned.isNotBlank() && isExcludedNonPaymentScreen(cleaned)) return false
        if (windowClass.contains("WalletOrderInfo", ignoreCase = true) ||
            windowClass.contains("RemittanceDetailUI", ignoreCase = true) ||
            windowClass.contains("LuckyMoneyDetailUI", ignoreCase = true) ||
            windowClass.contains("LuckyMoneyNewDetailUI", ignoreCase = true) ||
            windowClass.contains("LuckyMoneyBeforeDetailUI", ignoreCase = true)
        ) {
            return true
        }
        if (cleaned.isBlank()) return false
        return hasStandaloneCompletionHeadline(cleaned) ||
            LocalRegexParser.wechatP2pTransferRegex.containsMatchIn(cleaned) ||
            isWechatReceivedIncomeScreen(cleaned)
    }

    fun isLivePaymentResultScreen(text: String): Boolean {
        val cleaned = LocalRegexParser.stripSelfBannerLines(text).trim()
        if (cleaned.length < 4) return false
        if (isExcludedNonPaymentScreen(cleaned)) return false
        val hasCompletionSignal = hasStandaloneCompletionHeadline(cleaned) ||
            LocalRegexParser.wechatP2pTransferRegex.containsMatchIn(cleaned) ||
            isWechatReceivedIncomeScreen(cleaned)
        if (!hasCompletionSignal) return false
        return LocalRegexParser.extractAmountCent(cleaned) != null
    }

    private val maskedPayeeNonPaymentMarkers = listOf(
        "全部账单", "账单详情", "交易详情", "交易单号", "商户单号", "转账单号", "订单编号", "订单号",
        "相册", "视频通话", "你发起了一笔转账", "朋友圈", "通讯录",
        "致电骑手", "联系骑手", "联系商家", "再来一单", "再买一单", "再次拼单",
        "配送地址", "收货地址", "查看物流", "确认收货", "申请售后", "申请退款"
    )

    /**
     * Detects a personal QR payment result page whose top "支付成功" headline is temporarily
     * covered by a floating heads-up notification (e.g. "^善^（**善）" + "¥ 0.01" + "完成").
     * Callers must gate this on active payment context (cashier armed or payment result window).
     */
    fun isMaskedPayeeCompletionScreen(text: String): Boolean {
        val cleaned = LocalRegexParser.stripSelfBannerLines(text).trim()
        if (cleaned.length < 6) return false
        if (cashierTriggerKeywords.any { cleaned.contains(it) }) return false
        if (maskedPayeeNonPaymentMarkers.any { cleaned.contains(it) }) return false
        if (homeScreenMarkers.count { cleaned.contains(it) } >= 2) return false
        val lines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val hasFinishBtn = lines.any { it == "完成" || it.startsWith("完成 ") || it.endsWith(" 完成") }
        if (!hasFinishBtn) return false
        if (lines.none { LocalRegexParser.extractMaskedPersonalPayeeNickname(it) != null }) return false
        return LocalRegexParser.extractAmountCent(cleaned) != null
    }

    /**
     * Builds a stable signature for a live payment result screen that is immune to
     * status-bar clock ticks, battery percentage changes, or rotating footer ads.
     */
    fun extractLiveSignatureKey(text: String, sourceApp: String): String {
        val cleaned = LocalRegexParser.stripSelfBannerLines(text)
        val amount = LocalRegexParser.extractAmountCent(cleaned) ?: 0L
        val txId = LocalRegexParser.extractTransactionId(cleaned).orEmpty()
        if (txId.isNotEmpty()) return "$sourceApp|$amount|tx:$txId"
        val isP2pTransfer = LocalRegexParser.wechatP2pTransferRegex.containsMatchIn(cleaned)
        val isReceivedIncome = isWechatReceivedIncomeScreen(cleaned)
        val isRedPacket = isReceivedIncome && wechatRedPacketSenderRegex.containsMatchIn(cleaned)
        val merchant = when {
            isP2pTransfer -> "微信转账"
            isRedPacket -> "微信红包"
            isReceivedIncome -> "微信转账收款"
            else -> extractLiveResultMerchant(cleaned, sourceApp)
                ?: LocalRegexParser.extractMerchant(cleaned, sourceApp, fromScreenshot = true)
                ?: "generic"
        }
        return "$sourceApp|$amount|$merchant"
    }

    /**
     * Detects a single WeChat / Alipay bill detail screen opened in foreground (excluding multi-item
     * history lists like 全部账单).
     */
    fun isSingleBillDetailScreen(text: String): Boolean {
        val cleaned = LocalRegexParser.stripSelfBannerLines(text).trim()
        if (cleaned.length < 12) return false
        val anchorHits = singleBillDetailAnchors.count { cleaned.contains(it) }
        if (anchorHits < 2) return false
        if (singleBillTimeOrIdAnchors.none { cleaned.contains(it) }) return false
        val signedCount = LocalRegexParser.signedExpenseLineRegex.findAll(cleaned).count() +
            LocalRegexParser.signedIncomeLineRegex.findAll(cleaned).count()
        if (signedCount > 1) return false
        return LocalRegexParser.extractAmountCent(cleaned) != null
    }

    fun parseAccessibilityBillDetail(
        text: String,
        sourceApp: String,
        occurredAt: Long,
        ruleLookup: (String) -> String?
    ): Bill? {
        val cleanedText = LocalRegexParser.stripSelfBannerLines(text)
        if (!isSingleBillDetailScreen(cleanedText)) return null
        val draft = LocalRegexParser.parseFallbackDraft(
            text = cleanedText,
            source = BillSource.ACCESSIBILITY,
            sourceApp = sourceApp,
            occurredAt = occurredAt,
            ruleLookup = ruleLookup
        ) ?: return null
        val cleanMerchant = if (draft.merchant == "待 AI 精修") {
            draft.payMethod.ifBlank { "自动记账" }
        } else draft.merchant
        val cleanSummary = if (draft.summary.startsWith("离线草稿")) "账单详情自动识别" else draft.summary
        return draft.copy(
            merchant = cleanMerchant,
            summary = cleanSummary,
            source = BillSource.ACCESSIBILITY,
            isDraft = false
        )
    }

    fun parseForegroundEnrichmentBill(
        text: String,
        sourceApp: String,
        expectedAmountCent: Long,
        expectedType: BillType,
        occurredAt: Long,
        ruleLookup: (String) -> String?
    ): Bill? {
        val cleaned = LocalRegexParser.stripSelfBannerLines(text).trim()
        if (cleaned.length < 4) return null

        val live = parseLiveScreenBill(
            text = cleaned,
            sourceApp = sourceApp,
            occurredAt = occurredAt,
            ruleLookup = ruleLookup,
            allowMaskedCompletion = true
        )
        if (live != null &&
            live.amountCent == expectedAmountCent &&
            live.type == expectedType &&
            !LocalRegexParser.isGenericPaymentTitle(live.merchant, live.payMethod)
        ) {
            return live
        }

        // Fallback when notification already confirmed amount & app, and foreground shows a completion page
        // whose "支付成功" headline is temporarily occluded (e.g. merchant name + amount + "完成").
        if (cashierTriggerKeywords.any { cleaned.contains(it) }) return null
        if (maskedPayeeNonPaymentMarkers.any { cleaned.contains(it) }) return null
        if (homeScreenMarkers.count { cleaned.contains(it) } >= 2) return null
        val lines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val hasCompletionAnchor = lines.any { it == "完成" || it.startsWith("完成 ") || it.endsWith(" 完成") } ||
            liveResultStrongPhrases.any { cleaned.contains(it) }
        if (!hasCompletionAnchor) return null
        if (LocalRegexParser.extractAmountCent(cleaned) != expectedAmountCent) return null

        val draft = LocalRegexParser.parseFallbackDraft(
            text = cleaned,
            source = BillSource.ACCESSIBILITY,
            sourceApp = sourceApp,
            occurredAt = occurredAt,
            ruleLookup = ruleLookup
        ) ?: return null
        if (draft.amountCent != expectedAmountCent || draft.type != expectedType) return null
        if (LocalRegexParser.isGenericPaymentTitle(draft.merchant, draft.payMethod)) return null
        return draft.copy(
            summary = if (draft.summary.startsWith("离线草稿")) "" else draft.summary,
            source = BillSource.ACCESSIBILITY,
            isDraft = false
        )
    }

    fun parseLiveScreenBill(
        text: String,
        sourceApp: String,
        occurredAt: Long,
        ruleLookup: (String) -> String?,
        allowMaskedCompletion: Boolean = false
    ): Bill? {
        val cleanedText = LocalRegexParser.stripSelfBannerLines(text)
        val validScreen = isLivePaymentResultScreen(cleanedText) ||
            (allowMaskedCompletion && isMaskedPayeeCompletionScreen(cleanedText))
        if (!validScreen) return null
        val amountCent = LocalRegexParser.extractAmountCent(cleanedText) ?: return null
        val actualOccurredAt = LocalRegexParser.extractOccurredAtMillis(cleanedText, occurredAt)
        val isReceivedIncome = isWechatReceivedIncomeScreen(cleanedText)
        // Skip historical "你已收款" pages opened later (e.g. >3 min after actual receipt timestamp)
        if (isReceivedIncome &&
            actualOccurredAt != occurredAt &&
            kotlin.math.abs(occurredAt - actualOccurredAt) > 180_000L
        ) {
            return null
        }
        val type = if (isReceivedIncome) BillType.INCOME else LocalRegexParser.detectType(cleanedText)
        val payMethod = LocalRegexParser.detectPayMethod(cleanedText, sourceApp)
        val isP2pTransfer = LocalRegexParser.wechatP2pTransferRegex.containsMatchIn(cleanedText)
        val isRedPacket = isReceivedIncome && wechatRedPacketSenderRegex.containsMatchIn(cleanedText)

        val productSummary = LocalRegexParser.extractProductSummary(cleanedText)
        val rawMerchant = when {
            isP2pTransfer -> "微信转账"
            isRedPacket -> "微信红包"
            isReceivedIncome && LocalRegexParser.wechatReceivedTransferRegex.containsMatchIn(cleanedText) -> "微信转账收款"
            else -> extractLiveResultMerchant(cleanedText, sourceApp)
                ?: LocalRegexParser.extractMerchant(cleanedText, sourceApp, fromScreenshot = true)
                ?: payMethod.ifEmpty { "自动记账" }
        }
        val resolution = LocalRegexParser.resolvePlatformMerchant(rawMerchant, productSummary, cleanedText, sourceApp)
        val merchant = resolution.merchant
        val summary = when {
            isP2pTransfer -> "微信支付转账"
            isReceivedIncome -> "微信零钱入账"
            resolution.extractedFromProduct -> ""
            !productSummary.isNullOrBlank() -> productSummary
            else -> "支付成功页自动识别"
        }
        val category = if (isReceivedIncome) {
            ruleLookup(merchant)?.takeIf { it.isNotBlank() } ?: "其它收入"
        } else {
            LocalRegexParser.inferCategory(merchant, summary, cleanedText, ruleLookup)
        }
        return Bill(
            type = type,
            amountCent = amountCent,
            merchant = merchant,
            summary = summary,
            category = category,
            payMethod = payMethod,
            source = BillSource.ACCESSIBILITY,
            sourceApp = sourceApp,
            occurredAt = actualOccurredAt,
            rawText = cleanedText,
            isDraft = false,
            platformTag = resolution.platform.orEmpty()
        )
    }

    private fun extractLiveResultMerchant(cleanedText: String, sourceApp: String): String? {
        val fullMerchant = LocalRegexParser.fullMerchantRegex.find(cleanedText)?.groupValues?.getOrNull(1)?.trim()
        val lines = cleanedText.lines().map { it.trim() }.filter { it.isNotEmpty() }

        // 1. Key-value row like "收款方  xxx" or next-line value after "收款方" / "商户"
        for (i in lines.indices) {
            val l = lines[i].trimEnd(':', '：')
            if (l in setOf("收款方", "商户", "商户名称", "商家名称") && i + 1 < lines.size) {
                LocalRegexParser.cleanCandidateTitle(lines[i + 1], fullMerchant)?.let { return it }
            }
        }

        // 2. Line immediately after "支付成功" / "付款成功" (WeChat standard live success layout)
        val successIdx = lines.indexOfFirst { line ->
            liveResultStrongPhrases.any { phrase -> line == phrase || line.startsWith("$phrase ") }
        }
        if (successIdx >= 0 && successIdx + 1 < lines.size) {
            val afterSuccess = lines[successIdx + 1]
            if (!LocalRegexParser.standaloneAmountLineRegex.matches(afterSuccess) && afterSuccess != "¥" && afterSuccess != "￥") {
                LocalRegexParser.cleanCandidateTitle(afterSuccess, fullMerchant)?.let { return it }
            }
        }

        // 3. Line immediately above or below the main amount line (WeChat mini-program Desc layout & Alipay new layout)
        val amtIdx = lines.indexOfFirst { line ->
            LocalRegexParser.standaloneAmountLineRegex.matches(line) ||
                ((line.startsWith("¥") || line.startsWith("￥")) && LocalRegexParser.discountNoiseWords.none { line.contains(it) })
        }
        if (amtIdx >= 0) {
            val aboveIdx = if (amtIdx - 1 >= 0 && (lines[amtIdx - 1] == "¥" || lines[amtIdx - 1] == "￥")) {
                amtIdx - 2
            } else {
                amtIdx - 1
            }
            if (aboveIdx >= 0) {
                LocalRegexParser.cleanCandidateTitle(lines[aboveIdx], fullMerchant)?.let { return it }
            }
            if (amtIdx + 1 < lines.size) {
                LocalRegexParser.cleanCandidateTitle(lines[amtIdx + 1], fullMerchant)?.let { return it }
            }
        }

        // 3b. Personal QR masked payee fallback when OCR misreads "¥" as "*" or merges lines
        lines.firstNotNullOfOrNull { LocalRegexParser.extractMaskedPersonalPayeeNickname(it) }?.let { return it }

        return fullMerchant?.let { LocalRegexParser.cleanCandidateTitle(it, null) ?: it }
            ?: when (sourceApp) {
                "com.sankuai.meituan", "com.sankuai.meituan.takeoutnew" -> "美团账单"
                "com.jingdong.app.mall" -> "京东账单"
                "com.xunmeng.pinduoduo" -> "拼多多账单"
                "com.ss.android.ugc.aweme" -> "抖音账单"
                "com.taobao.taobao", "com.tmall.wireless" -> "淘宝账单"
                "me.ele" -> "饿了么账单"
                else -> null
            }
    }
}
