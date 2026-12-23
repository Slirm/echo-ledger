package com.example.snapledger.domain

import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.BillType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

object LocalRegexParser {

    private val billKeywords = listOf(
        "支付", "付款", "消费", "扣款", "支出", "实付", "合计", "总计",
        "收款", "到账", "入账", "转入", "退款", "退回", "账单", "订单",
        "微信支付", "支付宝", "云闪付", "银行", "美团", "淘宝", "京东", "拼多多", "抖音", "滴滴"
    )

    private val screenshotStrongKeywords = listOf(
        "支付成功", "付款成功", "交易成功", "交易详情", "实付款", "实付", "订单金额", "合计", "总计",
        "微信支付", "支付宝", "支付方式", "付款方式", "收款方", "商户全称", "交易单号", "订单编号",
        "商户单号", "商家订单号", "当前状态", "支付时间", "创建时间", "商品说明", "收单机构",
        "账单详情", "全部账单", "订单已完成", "商品费用", "查看全部订单信息", "确认收货", "申请售后",
        "再次拼单", "再来一单", "致电骑手", "美团外卖", "退款成功", "消费", "扣款"
    )

    // Specific refund completion phrases only (excludes Taobao/Pinduoduo "极速退款 / 申请退款 / 无理由退货")
    private val refundKeywords = listOf("退款成功", "已退款", "退款到账", "退款金额", "退回", "已退", "冲正")
    private val expenseStrongKeywords = listOf("支付成功", "付款成功", "交易成功", "订单已完成", "确认收货", "支出", "付款", "消费", "扣款", "实付")
    private val incomeKeywords = listOf("收款", "到账", "入账", "转入", "工资", "代发", "收到")

    private val receiptMarkers = listOf("当前状态", "收单机构", "清算机构", "账单详情", "全部账单")

    private val cashierTriggerKeywords = listOf(
        "请输入支付密码", "输入支付密码", "验证指纹", "指纹支付", "面容支付", "刷脸支付",
        "确认支付", "确认付款", "立即支付", "立即付款", "使用密码", "确认交易", "免密支付"
    )
    private val cashierWindowClasses = listOf(
        "WalletPayUI", "PayUI", "MspContainerActivity", "FlyBirdWindowActivity",
        "CashierActivity", "RemittanceUI"
    )
    private val dedicatedPaymentResultWindowClasses = listOf(
        "WalletOrderInfoNewUI", "WalletOrderInfoUI",
        "RemittanceResultNewUI", "RemittanceResultUI",
        "LuckyMoneyDetailUI", "LuckyMoneyBeforeDetailUI",
        "PayResultActivity", "ResultPageActivity"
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
    private val discountNoiseWords = listOf(
        "原价", "划线价", "立减", "满减", "已省", "共省", "折扣", "可用额度", "账户余额",
        "红包可抵", "红包抵扣", "张美团红包", "免配送费", "优惠券",
        "免单", "消费奖励", "今日下单奖励", "您已达标", "限时无门槛券", "去领取",
        "人喜欢", "人评价", "月销"
    )
    private val countdownOnlyRegex = Regex("""^\d{1,2}\s*[:：]\s*\d{2}$""")
    private val rewardQuotaNoiseRegex = Regex("""\d+\s*/\s*\d+\s*次|第\s*\d+\s*次|\d+(?:\.\d+)?\s*折|等?\d+万?\+?\s*人(?:喜欢|关注|评价|购买|拼过)|月销\s*\d+""")
    private val longCodeTokenRegex = Regex("""[A-Za-z0-9\-_]{10,}""")
    private val maskedAccountRegex = Regex("""\d{2,4}\*{2,}\d{2,4}""")
    private val statusBarTokenRegex = Regex("""^(?:\d{1,3}%|5G|4G|HD|VoLTE|Wi-?Fi|NFC)$""", RegexOption.IGNORE_CASE)
    private val promoPrefixRegex = Regex("""^(?:前往|点击|查看|立即领取|去领取|已用|本单|恭喜|欢迎|感谢)""")
    private val summaryIgnorePrefixRegex = Regex("""^(?:商户单号|交易单号|转账单号|商家订单号|订单编号|订单号|流水号|暂无|未填写|点击查看|无$)""")
    private val fullLongCodeRegex = Regex("""^[A-Za-z0-9\-_]{10,}$""")
    private val totalRowKeywordRegex = Regex("""(实付款|实付|应付金额|应付|支付金额|订单金额|付款金额|合计|总计)""")
    private val inlineDiscountStripRegex = Regex(
        """(?:已优惠|共优惠|优惠|立减|已减|已省|共省)\s*[:：]?\s*[¥￥\-+−]?\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?\s*元?"""
    )
    private val rowPaidAmountTokenRegex = Regex(
        """[¥￥]\s*(\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?)|(?<![A-Za-z0-9.\-])(\d{1,7}(?:,\d{3})*\.\d{1,2})\s*元?"""
    )
    private val singleBillDetailAnchors = listOf(
        "当前状态", "支付时间", "创建时间", "交易时间", "转账时间", "收款时间", "到账时间",
        "交易单号", "商户单号", "转账单号", "付款单号", "商家订单号", "交易订单号", "订单号",
        "收单机构", "商户全称", "收款方全称", "对方账户"
    )
    private val singleBillTimeOrIdAnchors = listOf(
        "支付时间", "创建时间", "转账时间", "收款时间",
        "交易单号", "商户单号", "转账单号", "付款单号", "商家订单号", "交易订单号", "订单号"
    )

    private val signedExpenseLineRegex = Regex(
        """(?m)^\s*(?:[-−–—－﹣―一~_]\s*[¥￥]?\s*\d{1,7}(?:,\d{3})*\.\d{1,2}\s*元?(?:\s+支出\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?\s*元)?|支出\s*[¥￥]?\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?\s*元)\s*$"""
    )
    private val signedIncomeLineRegex = Regex(
        """(?m)^\s*(?:[+＋﹢]\s*[¥￥]?\s*\d{1,7}(?:,\d{3})*\.\d{1,2}\s*元?(?:\s+收入\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?\s*元)?|收入\s*[¥￥]?\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?\s*元)\s*$"""
    )
    private val standaloneAmountLineRegex = Regex(
        """^\s*(?:(?:支出|收入)\s*)?[-+−–—－﹣―一~_＋﹢]?\s*[¥￥]?\s*(\d{1,7}(?:,\d{3})*\.\d{1,2})\s*元?(?:\s+(?:支出|收入)\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?\s*元)?\s*$"""
    )
    private val wechatP2pTransferRegex = Regex("""待\s*([^\s\n]{1,18}?)\s*确认收款""")
    private val wechatRedPacketSenderRegex = Regex("""([^\s\n]{1,18}?)的红包""")
    private val alipayPeerAccountRegex = Regex("""对方账户\s*[:：]?\s*([^\n]{2,28})""")

    private val receiptNavTokens = setOf("全部账单", "账单详情", "服务", "交易详情")
    private val receiptTableBoundaryRegex = Regex(
        """^(?:当前状态|支付时间|交易时间|创建时间|转账时间|收款时间|退款时间|付款方式|支付方式|收款方式|商品说明|收单机构|清算机构|商户全称|收款方全称|对方账户|转账说明|转账备注|收款方备注|交易单号|商户单号|转账单号|付款单号|商家订单号|交易订单号|订单号|账单服务|交易服务|账单管理)(?:\s|[:：]|$)|^商品(?:\s+|[:：]).+"""
    )
    private val miniProgramMerchantRegex = Regex("""商家小程序\s*[:：]?\s*(?:[S§∞∽~]\s+)?([^\s>＞›\n]{2,24})""")

    private val selfBannerStatusMarkers = listOf("已自动记账", "已合并记账", "草稿待精修", "下次同商户自动归类", "已改为「")
    private val selfBannerAmountTailRegex = Regex("""[-+−–—－一]?\s*[¥￥]\s*\d{1,7}(?:,\d{3})*\.\d{2}(?:\s+.*)?$""")

    private val ignoredHeaderWords = setOf(
        "全部账单", "账单详情", "交易详情", "服务", "支付成功", "付款成功", "交易成功", "退款成功",
        "微信支付", "支付宝", "云闪付", "完成", "关闭", "返回", "更多", "账单", "小程序", "交易服务",
        "账单服务", "扣费解读", "账单管理", "推荐服务", "服务保障", "订单信息", "商品费用", "运输中",
        "花呗", "零钱", "零钱通", "分享商品", "再买一单", "申请售后", "申请退款", "联系商家",
        "再次拼单", "查看物流", "确认收货", "修改地址", "查看", "详情", "修改", "展开", "复制",
        "换分类", "改分类", "编辑", "撤销"
    )

    private val ignoredLineSubstrings = listOf(
        "人喜欢", "附近门店", "前往小程序", "当前状态", "支付时间", "创建时间", "交易时间",
        "付款方式", "支付方式", "交易单号", "订单编号", "商户单号", "商家订单号", "对订单有疑惑",
        "发起群收款", "在此商户的交易", "申请电子凭证", "本服务由财付通提供", "扣费解读",
        "立即领取", "贴纸", "去分期", "查看更多", "查看全部", "发生争议", "发生交易争议",
        "退换货", "无理由退", "号码保护", "极速退款", "假一赔", "立享", "再拼", "商家已发货", "预计",
        "已自动记账", "已合并记账", "草稿待精修", "下次同商户自动归类", "换分类", "改分类", "已改为「",
        "交易详情", "账单详情", "全部账单", "拼着买才便宜",
        "您已达标", "今日下单奖励", "消费奖励", "免单", "限时无门槛券", "去领取", "领取奖励",
        "收益到账啦", "额度提升", "待还款提醒"
    )

    private val amountRegexes = listOf(
        Regex("""(?:实付款|实付|应付|支付金额|订单金额|付款金额|合计|总计)\s*[:：]?\s*[¥￥\-+−－一]?\s*(\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?)"""),
        Regex("""(?:消费|扣款|支出|付款|收款|退款|到账|人民币|RMB)\s*[:：]?\s*[¥￥\-+−－一]?\s*(\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?)"""),
        Regex("""(?m)^\s*[-+−–—－﹣―一~_＋﹢]\s*[¥￥]?\s*(\d{1,7}(?:,\d{3})*\.\d{2})\s*$"""),
        Regex("""[¥￥]\s*(\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?)"""),
        Regex("""(\d{1,7}(?:,\d{3})*\.\d{2})\s*元?""")
    )

    private val fullMerchantRegex = Regex("""(?:商户全称|商户名称|商家名称|收款方全称|收款方)\s*[:：]?\s*([^\n]{2,32})""")
    private val alipayCategoryRegex = Regex("""账单分类\s*[:：]?\s*([^\s>＞\n]{2,12})""")
    private val productSummaryRegex = Regex("""(?:商品说明|商品名称|商品|转账说明|付款备注)\s*[:：]?\s*([^\n]{2,36})""")
    private val transactionIdRegex = Regex("""(?:交易单号|转账单号|商户单号|商家订单号|付款单号|商家单号|订单编号|订单号|交易流水号|流水号)\s*[:：]?\s*([A-Za-z0-9\-]{8,42})""")

    // Allow zero or more spaces (\s*) between 日 and HH:mm because ML Kit Chinese OCR often omits that space
    private val labeledDateTimeRegex = Regex(
        """(?:支付时间|交易时间|创建时间|付款时间|转账时间|收款时间|退款时间|订单时间|到账时间|下单时间|成交时间|时间)\s*[:：]?\s*(20\d{2})\s*[年\-/.]\s*(\d{1,2})\s*[月\-/.]\s*(\d{1,2})[日号]?\s*(\d{1,2})\s*[:：]\s*(\d{1,2})(?:\s*[:：]\s*(\d{1,2}))?"""
    )
    private val fallbackDateTimeRegex = Regex(
        """(20\d{2})\s*[年\-/.]\s*(\d{1,2})\s*[月\-/.]\s*(\d{1,2})[日号]?\s*(\d{1,2}):(\d{2})(?::(\d{2}))?"""
    )
    private val relativeDayTimeRegex = Regex(
        """(今天|昨天)\s*(\d{1,2}):(\d{2})(?::(\d{2}))?"""
    )
    private val monthDayTimeRegex = Regex(
        """(?<!\d)(\d{1,2})\s*[月\-]\s*(\d{1,2})[日号]?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?"""
    )

    private val screenshotMerchantRegexes = listOf(
        Regex("""(?:天猫|淘宝)\s+([^\s>＞\n]{2,22})"""),
        Regex("""(?m)^\s*([^\s>＞\n]{2,24}?(?:官方旗舰店|旗舰店|专卖店|专营店|\([^)\n]{1,12}店\)))(?:\s+[^\n]*)?$"""),
        fullMerchantRegex
    )

    private val notificationMerchantRegexes = listOf(
        Regex("""(?:向|在)\s*([^\s,，。;；:：\n]{2,20}?)\s*(?:扫码)?(?:付款|支付|消费|扣款)"""),
        Regex("""(?:微信支付|支付宝)[^\n]*?[向给]\s*([^\s,，。;；\n]{2,20})"""),
        Regex("""(?:付款给|支付给)\s*[:：]?\s*([^\s,，。;；\n]{2,24})"""),
        Regex("""(?:天猫|淘宝)\s+([^\s>＞\n]{2,22})"""),
        fullMerchantRegex
    )

    private val categoryKeywords = listOf(
        "交通" to listOf("交通出行", "滴滴", "高德", "打车", "出行", "地铁", "乘车码", "公交", "铁路", "12306", "停车", "加油", "中石化", "中石油", "充电", "换电", "电桩", "充锋", "高速", "ETC", "航班", "机票", "单车"),
        "餐饮" to listOf("餐饮美食", "库迪", "瑞幸", "星巴克", "美团外卖", "美团", "饿了么", "麦当劳", "肯德基", "百胜", "牛约堡", "汉堡", "猪脚饭", "肠粉", "麻辣烫", "螺蛳粉", "冒菜", "快餐", "小吃", "霸王茶姬", "喜茶", "蜜雪", "奈雪", "茶百道", "古茗", "奶茶", "咖啡", "饭", "面", "粉", "粥", "餐", "烧烤", "火锅", "食堂", "拉扎斯", "外卖", "烘焙", "饮品"),
        "住房" to listOf("住房物业", "房租", "自如", "链家", "贝壳", "酒店", "民宿", "亚朵", "全季", "华住", "物业", "水电", "电费", "水费", "燃气", "供暖"),
        "购物" to listOf("日用百货", "服饰装扮", "数码电器", "天猫", "淘宝", "京东", "拼多多", "抖音电商", "抖音", "唯品会", "得物", "小米商城", "旗舰店", "专卖店", "针织帽", "披肩", "镜头膜", "Apple", "优衣库", "山姆", "盒马", "沃尔玛", "超市", "便利店", "罗森", "全家", "屈臣氏"),
        "娱乐" to listOf("休闲娱乐", "文化休闲", "电影", "猫眼", "淘票票", "网易云", "QQ音乐", "腾讯视频", "爱奇艺", "B站", "哔哩哔哩", "Steam", "游戏", "KTV", "健身", "演出", "门票"),
        "通讯" to listOf("充值缴费", "中国移动", "中国联通", "中国电信", "广电", "话费", "流量", "宽带", "通讯", "充值"),
        "医疗" to listOf("医疗健康", "医院", "药房", "药店", "诊所", "体检", "挂号", "医保", "牙科", "医疗", "门诊"),
        "教育" to listOf("文化教育", "教育培训", "学费", "课程", "培训", "得到", "极客时间", "书籍", "书店", "考试", "报名费", "教育", "英语"),
        "投资" to listOf("投资理财", "基金", "股票", "理财", "余额宝", "定期", "黄金", "债券", "券商", "证券", "投资", "申购")
    )

    fun matchIgnoreKeyword(rawText: String, keywords: List<String>, enabled: Boolean = true): String? {
        if (!enabled || rawText.isBlank() || keywords.isEmpty()) return null
        val normalized = rawText.replace("\u200B", "")
        for (kw in keywords) {
            val clean = kw.trim()
            if (clean.isNotEmpty() && normalized.contains(clean, ignoreCase = true)) {
                return clean
            }
        }
        return null
    }

    fun stripSelfBannerLines(text: String): String {
        if (selfBannerStatusMarkers.none { text.contains(it) } &&
            !text.contains("换分类") &&
            !text.contains("改分类")
        ) {
            return text
        }
        val rawLines = text.lines()
        val dropIndices = HashSet<Int>()
        for (i in rawLines.indices) {
            val line = rawLines[i].trim()
            if (line.isEmpty()) continue
            val isStatus = selfBannerStatusMarkers.any { line.contains(it) }
            val isAction = line.contains("换分类") || line.contains("改分类") ||
                (line.contains("撤销") && (line.contains("编辑") || line.contains("分类")))
            if (isStatus) {
                dropIndices.add(i)
                if (i - 1 >= 0) {
                    val prev = rawLines[i - 1].trim()
                    if (selfBannerAmountTailRegex.containsMatchIn(prev) ||
                        prev.contains("换分类") || prev.contains("改分类") || prev.contains("撤销")
                    ) {
                        dropIndices.add(i - 1)
                    }
                }
            }
            if (isAction) {
                dropIndices.add(i)
            }
        }
        if (dropIndices.isEmpty()) return text
        return rawLines.filterIndexed { idx, _ -> idx !in dropIndices }.joinToString("\n")
    }

    fun looksLikeBillText(text: String, fromScreenshot: Boolean): Boolean {
        val cleaned = stripSelfBannerLines(text).trim()
        if (cleaned.length < 4) return false
        val hasAmount = extractAmountCent(cleaned) != null
        if (!hasAmount) return false
        val keywords = if (fromScreenshot) screenshotStrongKeywords else billKeywords
        return keywords.any { cleaned.contains(it, ignoreCase = true) }
    }

    fun hasCashierTriggerHint(text: String, windowClass: String = ""): Boolean {
        if (windowClass.isNotBlank() && cashierWindowClasses.any { windowClass.contains(it, ignoreCase = true) }) {
            return true
        }
        return text.isNotBlank() && cashierTriggerKeywords.any { text.contains(it) }
    }

    fun isDedicatedPaymentResultWindow(windowClass: String): Boolean =
        windowClass.isNotBlank() &&
            dedicatedPaymentResultWindowClasses.any { windowClass.contains(it, ignoreCase = true) }

    private fun isExcludedNonPaymentScreen(cleaned: String): Boolean {
        if (liveResultExcludePhrases.any { cleaned.contains(it) }) return true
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
        val cleaned = stripSelfBannerLines(text).trim()
        if (cleaned.isNotBlank() && isExcludedNonPaymentScreen(cleaned)) return false
        if (windowClass.contains("WalletOrderInfo", ignoreCase = true)) return true
        if (cleaned.isBlank()) return false
        return hasStandaloneCompletionHeadline(cleaned) ||
            wechatP2pTransferRegex.containsMatchIn(cleaned) ||
            (cleaned.contains("已存入零钱") && (cleaned.contains("你已收款") || cleaned.contains("的红包")))
    }

    fun isLivePaymentResultScreen(text: String): Boolean {
        val cleaned = stripSelfBannerLines(text).trim()
        if (cleaned.length < 4) return false
        if (isExcludedNonPaymentScreen(cleaned)) return false
        val hasCompletionSignal = hasStandaloneCompletionHeadline(cleaned) ||
            wechatP2pTransferRegex.containsMatchIn(cleaned) ||
            (cleaned.contains("已存入零钱") && (cleaned.contains("你已收款") || cleaned.contains("的红包")))
        if (!hasCompletionSignal) return false
        return extractAmountCent(cleaned) != null
    }

    /**
     * Builds a stable signature for a live payment result screen that is immune to
     * status-bar clock ticks, battery percentage changes, or rotating footer ads.
     */
    fun extractLiveSignatureKey(text: String, sourceApp: String): String {
        val cleaned = stripSelfBannerLines(text)
        val amount = extractAmountCent(cleaned) ?: 0L
        val txId = extractTransactionId(cleaned).orEmpty()
        if (txId.isNotEmpty()) return "$sourceApp|$amount|tx:$txId"
        val p2pPeer = wechatP2pTransferRegex.find(cleaned)?.groupValues?.getOrNull(1)?.trim()
        val redPacketSender = wechatRedPacketSenderRegex.find(cleaned)?.groupValues?.getOrNull(1)?.trim()
        val merchant = when {
            !p2pPeer.isNullOrBlank() -> "p2p:$p2pPeer"
            !redPacketSender.isNullOrBlank() -> "rp:$redPacketSender"
            else -> extractLiveResultMerchant(cleaned, sourceApp)
                ?: extractMerchant(cleaned, sourceApp, fromScreenshot = true)
                ?: "generic"
        }
        return "$sourceApp|$amount|$merchant"
    }

    /**
     * Detects a single WeChat / Alipay bill detail screen opened in foreground (excluding multi-item
     * history lists like 全部账单), enabling 0ms Accessibility capture with exact historical timestamp & txId.
     */
    fun isSingleBillDetailScreen(text: String): Boolean {
        val cleaned = stripSelfBannerLines(text).trim()
        if (cleaned.length < 12) return false
        val anchorHits = singleBillDetailAnchors.count { cleaned.contains(it) }
        if (anchorHits < 2) return false
        if (singleBillTimeOrIdAnchors.none { cleaned.contains(it) }) return false
        val signedCount = signedExpenseLineRegex.findAll(cleaned).count() +
            signedIncomeLineRegex.findAll(cleaned).count()
        if (signedCount > 1) return false
        return extractAmountCent(cleaned) != null
    }

    fun parseAccessibilityBillDetail(
        text: String,
        sourceApp: String,
        occurredAt: Long,
        ruleLookup: (String) -> String?
    ): Bill? {
        val cleanedText = stripSelfBannerLines(text)
        if (!isSingleBillDetailScreen(cleanedText)) return null
        val draft = parseFallbackDraft(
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

    fun parseLiveScreenBill(
        text: String,
        sourceApp: String,
        occurredAt: Long,
        ruleLookup: (String) -> String?
    ): Bill? {
        val cleanedText = stripSelfBannerLines(text)
        if (!isLivePaymentResultScreen(cleanedText)) return null
        val amountCent = extractAmountCent(cleanedText) ?: return null
        val actualOccurredAt = extractOccurredAtMillis(cleanedText, occurredAt)
        val isReceivedIncome = cleanedText.contains("已存入零钱") &&
            (cleanedText.contains("你已收款") || cleanedText.contains("的红包"))
        val type = if (isReceivedIncome) BillType.INCOME else detectType(cleanedText)
        val payMethod = detectPayMethod(cleanedText, sourceApp)
        val p2pPeer = wechatP2pTransferRegex.find(cleanedText)?.groupValues?.getOrNull(1)?.trim()
        val redPacketSender = if (isReceivedIncome) {
            wechatRedPacketSenderRegex.find(cleanedText)?.groupValues?.getOrNull(1)?.trim()
        } else null

        val merchant = when {
            !p2pPeer.isNullOrBlank() -> "转账 · $p2pPeer"
            isReceivedIncome && !redPacketSender.isNullOrBlank() -> "${redPacketSender}的红包"
            isReceivedIncome && cleanedText.contains("你已收款") -> "微信转账收款"
            else -> extractLiveResultMerchant(cleanedText, sourceApp)
                ?: extractMerchant(cleanedText, sourceApp, fromScreenshot = true)
                ?: payMethod.ifEmpty { "自动记账" }
        }
        val summary = when {
            !p2pPeer.isNullOrBlank() -> "微信支付转账"
            isReceivedIncome -> "微信零钱入账"
            else -> "支付成功页自动识别"
        }
        val category = if (isReceivedIncome) {
            ruleLookup(merchant)?.takeIf { it.isNotBlank() } ?: "其它收入"
        } else {
            inferCategory(merchant, summary, cleanedText, ruleLookup)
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
            isDraft = false
        )
    }

    private fun extractLiveResultMerchant(cleanedText: String, sourceApp: String): String? {
        val fullMerchant = fullMerchantRegex.find(cleanedText)?.groupValues?.getOrNull(1)?.trim()
        val lines = cleanedText.lines().map { it.trim() }.filter { it.isNotEmpty() }

        // 1. Key-value row like "收款方  xxx" or next-line value after "收款方" / "商户"
        for (i in lines.indices) {
            val l = lines[i].trimEnd(':', '：')
            if (l in setOf("收款方", "商户", "商户名称", "商家名称") && i + 1 < lines.size) {
                cleanCandidateTitle(lines[i + 1], fullMerchant)?.let { return it }
            }
        }

        // 2. Line immediately after "支付成功" / "付款成功" (WeChat standard live success layout)
        val successIdx = lines.indexOfFirst { line ->
            liveResultStrongPhrases.any { phrase -> line == phrase || line.startsWith("$phrase ") }
        }
        if (successIdx >= 0 && successIdx + 1 < lines.size) {
            val afterSuccess = lines[successIdx + 1]
            if (!standaloneAmountLineRegex.matches(afterSuccess) && afterSuccess != "¥" && afterSuccess != "￥") {
                cleanCandidateTitle(afterSuccess, fullMerchant)?.let { return it }
            }
        }

        // 3. Line immediately above or below the main amount line (WeChat mini-program Desc layout & Alipay new layout)
        val amtIdx = lines.indexOfFirst { line ->
            standaloneAmountLineRegex.matches(line) ||
                ((line.startsWith("¥") || line.startsWith("￥")) && discountNoiseWords.none { line.contains(it) })
        }
        if (amtIdx >= 0) {
            val aboveIdx = if (amtIdx - 1 >= 0 && (lines[amtIdx - 1] == "¥" || lines[amtIdx - 1] == "￥")) {
                amtIdx - 2
            } else {
                amtIdx - 1
            }
            if (aboveIdx >= 0) {
                cleanCandidateTitle(lines[aboveIdx], fullMerchant)?.let { return it }
            }
            if (amtIdx + 1 < lines.size) {
                cleanCandidateTitle(lines[amtIdx + 1], fullMerchant)?.let { return it }
            }
        }

        return fullMerchant?.let { cleanCandidateTitle(it, null) ?: it }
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

    fun parseNotification(
        text: String,
        sourceApp: String,
        occurredAt: Long,
        ruleLookup: (String) -> String?
    ): Bill? {
        if (!looksLikeBillText(text, fromScreenshot = false)) return null
        val amountCent = extractAmountCent(text) ?: return null
        val actualOccurredAt = extractOccurredAtMillis(text, occurredAt)
        val type = detectType(text)
        val payMethod = detectPayMethod(text, sourceApp)
        val merchant = extractMerchant(text, sourceApp, fromScreenshot = false) ?: payMethod.ifEmpty { "自动记账" }
        val category = inferCategory(merchant, "", text, ruleLookup)

        return Bill(
            type = type,
            amountCent = amountCent,
            merchant = merchant,
            summary = text.replace("\n", " ").take(48),
            category = category,
            payMethod = payMethod,
            source = BillSource.NOTIFICATION,
            sourceApp = sourceApp,
            occurredAt = actualOccurredAt,
            rawText = text,
            isDraft = false
        )
    }

    private data class PlatformBillInfo(
        val title: String,
        val defaultCategory: String
    )

    /**
     * For complex multi-section platform pages (Meituan / Taobao / Douyin / Pinduoduo / JD),
     * unify the bill title directly as "<平台>账单" while preserving concrete merchant names
     * on clean standard payment receipts (WeChat / Alipay / UnionPay).
     */
    private fun detectComplexPlatformOrder(text: String, sourceApp: String): PlatformBillInfo? {
        if (sourceApp in setOf("com.tencent.mm", "com.eg.android.AlipayGphone", "com.unionpay")) {
            return null
        }
        val hasStandardReceiptLayout = receiptMarkers.any { text.contains(it) } ||
            text.contains("交易单号") || text.contains("商户单号") || text.contains("转账单号")
        if (hasStandardReceiptLayout) {
            return null
        }

        return when {
            sourceApp.contains("meituan", ignoreCase = true) ||
                listOf("美团外卖", "美团红包", "美团买菜", "小象超市", "致电骑手", "准时宝", "放心吃").any { text.contains(it) } ->
                PlatformBillInfo("美团账单", "餐饮")

            sourceApp == "me.ele" || text.contains("饿了么") ->
                PlatformBillInfo("饿了么账单", "餐饮")

            sourceApp == "com.xunmeng.pinduoduo" ||
                listOf("拼多多", "再次拼单", "去拼单", "发起拼单", "多多钱包", "多多支付").any { text.contains(it) } ->
                PlatformBillInfo("拼多多账单", "购物")

            sourceApp.startsWith("com.ss.android.ugc.") ||
                listOf("抖音商城", "抖音支付", "抖音月付", "买后必看", "直播中").any { text.contains(it) } ->
                PlatformBillInfo("抖音账单", "购物")

            sourceApp == "com.taobao.taobao" || sourceApp == "com.tmall.wireless" ||
                listOf("淘宝", "天猫", "查看全部订单信息", "假一赔四", "大促价保").any { text.contains(it) } ->
                PlatformBillInfo("淘宝账单", "购物")

            sourceApp == "com.jingdong.app.mall" ||
                listOf("京东", "京东白条", "京东自营").any { text.contains(it) } ->
                PlatformBillInfo("京东账单", "购物")

            else -> null
        }
    }

    fun parseFallbackDraft(
        text: String,
        source: BillSource,
        sourceApp: String,
        occurredAt: Long,
        ruleLookup: (String) -> String?
    ): Bill? {
        val cleanedText = stripSelfBannerLines(text)
        val amountCent = extractAmountCent(cleanedText) ?: return null
        val actualOccurredAt = extractOccurredAtMillis(cleanedText, occurredAt)
        val type = detectType(cleanedText)
        val payMethod = detectPayMethod(cleanedText, sourceApp)
        val platformInfo = if (source != BillSource.NOTIFICATION) {
            detectComplexPlatformOrder(cleanedText, sourceApp)
        } else null

        val merchant = platformInfo?.title
            ?: extractMerchant(cleanedText, sourceApp, fromScreenshot = source != BillSource.NOTIFICATION)
            ?: "待 AI 精修"
        val productSummary = extractProductSummary(cleanedText)
        val category = if (platformInfo != null) {
            ruleLookup(platformInfo.title)?.takeIf { it.isNotBlank() } ?: platformInfo.defaultCategory
        } else {
            inferCategory(merchant, productSummary.orEmpty(), cleanedText, ruleLookup)
        }
        return Bill(
            type = type,
            amountCent = amountCent,
            merchant = merchant,
            summary = productSummary ?: if (platformInfo != null) "${platformInfo.title}截图识别" else "离线草稿（联网后自动精修）",
            category = category,
            payMethod = payMethod,
            source = source,
            sourceApp = sourceApp,
            occurredAt = actualOccurredAt,
            rawText = cleanedText,
            isDraft = true
        )
    }

    fun extractAmountCent(text: String): Long? {
        // Priority 1: Explicit total/paid row ("合计  已优惠54.1元  ¥34.4", "实付: ¥35.06", "实付\n¥169.00")
        extractPaidTotalFromLines(text)?.let { return it }

        // Priority 2: General amount patterns with discount/original-price/reward noise lines removed
        val filteredText = text.lineSequence()
            .filter { line ->
                val trimmed = line.trim()
                discountNoiseWords.none { trimmed.contains(it) } &&
                    !countdownOnlyRegex.matches(trimmed) &&
                    !rewardQuotaNoiseRegex.containsMatchIn(trimmed) &&
                    !trimmed.startsWith("优惠") &&
                    !trimmed.startsWith("打包费") &&
                    !trimmed.startsWith("用户配送费") &&
                    !trimmed.startsWith("配送费")
            }
            .joinToString("\n")
            .ifBlank { text }

        for (regex in amountRegexes) {
            val match = regex.find(filteredText) ?: continue
            val rawNum = match.groupValues[1].replace(",", "")
            val cent = yuanStringToCent(rawNum)
            if (cent != null && cent > 0L) return cent
        }
        return null
    }

    private fun extractPaidTotalFromLines(text: String): Long? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var latestTotalCent: Long? = null
        for (i in lines.indices) {
            val line = lines[i]
            val kwMatch = totalRowKeywordRegex.find(line) ?: continue
            val tailAfterKw = line.substring(kwMatch.range.first)
                .replace(inlineDiscountStripRegex, " ")

            val sameLineLast = rowPaidAmountTokenRegex.findAll(tailAfterKw)
                .mapNotNull { m ->
                    val num = m.groupValues[1].ifEmpty { m.groupValues[2] }
                    yuanStringToCent(num)?.takeIf { it > 0L }
                }
                .lastOrNull()

            if (sameLineLast != null) {
                latestTotalCent = sameLineLast
            } else if (i + 1 < lines.size) {
                val nextLineCleaned = lines[i + 1].replace(inlineDiscountStripRegex, " ")
                val nextLineFirst = rowPaidAmountTokenRegex.findAll(nextLineCleaned)
                    .mapNotNull { m ->
                        val num = m.groupValues[1].ifEmpty { m.groupValues[2] }
                        yuanStringToCent(num)?.takeIf { it > 0L }
                    }
                    .firstOrNull()
                if (nextLineFirst != null) {
                    latestTotalCent = nextLineFirst
                }
            }
        }
        return latestTotalCent
    }

    fun extractTransactionId(text: String): String? =
        transactionIdRegex.find(text)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }

    fun extractProductSummary(text: String): String? {
        val raw = productSummaryRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return null
        if (summaryIgnorePrefixRegex.containsMatchIn(raw) || fullLongCodeRegex.matches(raw)) {
            return null
        }
        return raw.take(36)
    }

    fun extractOccurredAtMillis(
        text: String,
        fallbackMillis: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long {
        val fullMatch = labeledDateTimeRegex.find(text) ?: fallbackDateTimeRegex.find(text)
        if (fullMatch != null) {
            runCatching {
                val year = fullMatch.groupValues[1].toInt()
                val month = fullMatch.groupValues[2].toInt()
                val day = fullMatch.groupValues[3].toInt()
                val hour = fullMatch.groupValues[4].toInt()
                val minute = fullMatch.groupValues[5].toInt()
                val second = fullMatch.groupValues.getOrNull(6)?.takeIf { it.isNotBlank() }?.toInt() ?: 0
                return LocalDateTime.of(year, month, day, hour, minute, second)
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli()
            }
        }

        val baseDate = Instant.ofEpochMilli(fallbackMillis).atZone(zone).toLocalDate()
        val relMatch = relativeDayTimeRegex.find(text)
        if (relMatch != null) {
            runCatching {
                val date = if (relMatch.groupValues[1] == "昨天") baseDate.minusDays(1) else baseDate
                val hour = relMatch.groupValues[2].toInt()
                val minute = relMatch.groupValues[3].toInt()
                val second = relMatch.groupValues.getOrNull(4)?.takeIf { it.isNotBlank() }?.toInt() ?: 0
                return date.atTime(hour, minute, second).atZone(zone).toInstant().toEpochMilli()
            }
        }

        val mdMatch = monthDayTimeRegex.find(text)
        if (mdMatch != null) {
            runCatching {
                val month = mdMatch.groupValues[1].toInt()
                val day = mdMatch.groupValues[2].toInt()
                val hour = mdMatch.groupValues[3].toInt()
                val minute = mdMatch.groupValues[4].toInt()
                val second = mdMatch.groupValues.getOrNull(5)?.takeIf { it.isNotBlank() }?.toInt() ?: 0
                if (month in 1..12 && day in 1..31) {
                    return LocalDateTime.of(baseDate.year, month, day, hour, minute, second)
                        .atZone(zone)
                        .toInstant()
                        .toEpochMilli()
                }
            }
        }

        return fallbackMillis
    }

    fun yuanStringToCent(raw: String): Long? = try {
        BigDecimal(raw.trim().replace(",", ""))
            .multiply(BigDecimal(100))
            .setScale(0, RoundingMode.HALF_UP)
            .longValueExact()
    } catch (_: Exception) {
        null
    }

    fun inferCategory(
        merchant: String,
        summary: String,
        rawText: String,
        ruleLookup: (String) -> String?
    ): String {
        ruleLookup(merchant)?.let { if (it.isNotBlank()) return it }
        val explicitCat = alipayCategoryRegex.find(rawText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (explicitCat.isNotEmpty()) {
            for ((category, words) in categoryKeywords) {
                if (category == explicitCat || words.any { explicitCat.contains(it) }) {
                    return category
                }
            }
        }
        val haystack = "$merchant $summary $rawText"
        for ((category, words) in categoryKeywords) {
            if (words.any { haystack.contains(it, ignoreCase = true) }) {
                return category
            }
        }
        return "购物"
    }

    private fun detectType(text: String): BillType = when {
        refundKeywords.any { text.contains(it) } -> BillType.REFUND
        signedExpenseLineRegex.containsMatchIn(text) -> BillType.EXPENSE
        signedIncomeLineRegex.containsMatchIn(text) -> BillType.INCOME
        expenseStrongKeywords.any { text.contains(it) } -> BillType.EXPENSE
        incomeKeywords.any { text.contains(it) } -> BillType.INCOME
        else -> BillType.EXPENSE
    }

    private fun detectPayMethod(text: String, sourceApp: String): String = when {
        sourceApp == "com.tencent.mm" || text.contains("微信支付") || text.contains("财付通") || text.contains("零钱") -> "微信支付"
        sourceApp == "com.eg.android.AlipayGphone" || text.contains("支付宝") || text.contains("花呗") -> "支付宝"
        text.contains("招商银行") || text.contains("招行") -> "招商银行"
        text.contains("工商银行") || text.contains("工行") -> "工商银行"
        text.contains("建设银行") || text.contains("建行") -> "建设银行"
        text.contains("农业银行") || text.contains("农行") -> "农业银行"
        text.contains("中国银行") || text.contains("中行") -> "中国银行"
        text.contains("交通银行") || text.contains("交行") -> "交通银行"
        text.contains("云闪付") -> "云闪付"
        else -> ""
    }

    private fun extractMerchant(text: String, sourceApp: String, fromScreenshot: Boolean): String? {
        wechatP2pTransferRegex.find(text)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return "转账 · $it"
        }
        val fullMerchant = fullMerchantRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

        // 1. Standard WeChat / Alipay receipt detail layout: slice strictly above the key-value table
        val firstTableIdx = lines.indexOfFirst { receiptTableBoundaryRegex.containsMatchIn(it) }
        val isReceiptLayout = firstTableIdx >= 0 || receiptMarkers.any { text.contains(it) }
        if (fromScreenshot && isReceiptLayout) {
            val peerAccount = alipayPeerAccountRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
                ?.replace(Regex("""\s+\d{2,4}\*{3,}\d{2,4}$"""), "")
                ?.trim()
            val heroTitle = extractReceiptHeroMerchant(lines, firstTableIdx, fullMerchant)
            if (heroTitle != null) {
                val isGenericTransferTitle = heroTitle in setOf("转账", "转账收款", "转账到支付宝", "转账到支付宝账户")
                return if (isGenericTransferTitle && !peerAccount.isNullOrBlank()) "转账 · $peerAccount" else heroTitle
            }
            if (!peerAccount.isNullOrBlank()) return "转账 · $peerAccount"
            miniProgramMerchantRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
                ?.let { cleanCandidateTitle(it, fullMerchant) }
                ?.let { return it }
            if (!fullMerchant.isNullOrBlank()) return fullMerchant
            return null
        }

        // 2. Non-receipt visual screens (e.g. live payment completion page with standalone amount)
        val amountLineIdx = lines.indexOfFirst { standaloneAmountLineRegex.matches(it) }
        if (amountLineIdx >= 0) {
            if (amountLineIdx - 1 >= 0) {
                cleanCandidateTitle(lines[amountLineIdx - 1], fullMerchant)?.let { return it }
            }
            if (amountLineIdx + 1 < lines.size) {
                cleanCandidateTitle(lines[amountLineIdx + 1], fullMerchant)?.let { return it }
            }
        }

        // 3. Explicit store headers (for screenshots) or verb-guarded phrasings (for notifications)
        val fallbackRegexes = if (fromScreenshot) screenshotMerchantRegexes else notificationMerchantRegexes
        for (regex in fallbackRegexes) {
            val found = regex.find(text)?.groupValues?.getOrNull(1)?.trim()
            if (!found.isNullOrBlank() && !found.all { it.isDigit() || it == '.' }) {
                return found
                    .removeSuffix("付款")
                    .removeSuffix("支付")
                    .removeSuffix("消费")
                    .removeSuffix("扣款")
                    .trim()
            }
        }
        return if (sourceApp == "com.ss.android.ugc.aweme") "抖音商城"
        else if (sourceApp == "com.xunmeng.pinduoduo") "拼多多"
        else null
    }

    private fun extractReceiptHeroMerchant(
        lines: List<String>,
        firstTableIdx: Int,
        fullMerchant: String?
    ): String? {
        val upperBound = if (firstTableIdx >= 0) firstTableIdx else lines.size
        if (upperBound <= 0) return null
        val upperLines = lines.subList(0, upperBound)
        val lastNavIdx = upperLines.indexOfLast { isReceiptNavHeaderLine(it) }
        val heroSlice = upperLines.subList(lastNavIdx + 1, upperLines.size)
        if (heroSlice.isEmpty()) return null

        val heroAmountIdx = heroSlice.indexOfFirst { standaloneAmountLineRegex.matches(it) }
        if (heroAmountIdx >= 0) {
            if (heroAmountIdx - 1 >= 0) {
                cleanCandidateTitle(heroSlice[heroAmountIdx - 1], fullMerchant)?.let { return it }
            }
            if (heroAmountIdx + 1 < heroSlice.size) {
                cleanCandidateTitle(heroSlice[heroAmountIdx + 1], fullMerchant)?.let { return it }
            }
        }

        val candidates = heroSlice
            .filterIndexed { idx, _ -> idx != heroAmountIdx }
            .mapNotNull { cleanCandidateTitle(it, fullMerchant) }
        return candidates.maxByOrNull { it.length }
    }

    private fun isReceiptNavHeaderLine(raw: String): Boolean {
        val stripped = raw
            .replace(Regex("""[|Il丨¦•·。○●◎✓✔√×✕<‹>＞›…\.\-—_]"""), " ")
            .trim()
        if (stripped.isEmpty()) return false
        val tokens = stripped.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        return tokens.isNotEmpty() && tokens.all { it in receiptNavTokens }
    }

    private fun cleanCandidateTitle(rawLine: String, fullMerchant: String?): String? {
        var line = rawLine
            .trimStart('×', '✕', 'X', '<', '‹', '>', '♡', '✔', ' ')
            .trimEnd('>', '＞', '›', ' ')
            .removeSuffix("♡ 喜欢")
            .removeSuffix("喜欢")
            .trim()
        if (line.length !in 2..24) return null
        if (line in ignoredHeaderWords) return null
        if (ignoredHeaderWords.any { line.endsWith(" $it") || line.startsWith("$it  ") || line.startsWith("$it ") }) return null
        if (ignoredLineSubstrings.any { line.contains(it) }) return null

        // Reject any date/timestamp, quantity ("x1", "×1"), Alipay Desc amount ("支出18.00元"), numeric/status-bar/noise line
        if (Regex("""20\d{2}\s*[年\-/.]""").containsMatchIn(line)) return null
        if (Regex("""\d{1,2}\s*月\s*\d{1,2}\s*日""").containsMatchIn(line)) return null
        if (Regex("""\d{1,2}:\d{2}""").containsMatchIn(line)) return null
        if (Regex("""^[xX×✕]\s*\d+$""").matches(line)) return null
        if (Regex("""(?:支出|收入)\s*[¥￥]?\s*\d""").containsMatchIn(line)) return null
        if (statusBarTokenRegex.matches(line)) return null
        if (rewardQuotaNoiseRegex.containsMatchIn(line)) return null
        if (longCodeTokenRegex.containsMatchIn(line)) return null
        if (maskedAccountRegex.containsMatchIn(line)) return null
        if (promoPrefixRegex.containsMatchIn(line)) return null
        if (line.all { it.isDigit() || it in ".:/-+%¥￥—–−－﹣―一~_＋﹢ " }) return null

        // Require at least 50% meaningful characters (CJK / Latin / digit) to drop OCR garbled lines
        val compact = line.filter { !it.isWhitespace() }
        if (compact.isEmpty()) return null
        val meaningfulCount = compact.count { ch -> ch.isLetterOrDigit() || ch in '\u4e00'..'\u9fff' }
        if (meaningfulCount * 2 < compact.length) return null

        if (!fullMerchant.isNullOrBlank() && line.length >= 3 && !fullMerchant.startsWith(line.take(2))) {
            val dropped = line.drop(1).trim()
            if (dropped.length >= 2 && fullMerchant.startsWith(dropped.take(2))) {
                line = dropped
            }
        }
        return line
    }
}
