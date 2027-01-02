package com.example.snapledger.domain

import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.BillType
import com.example.snapledger.data.PLATFORM_TAG_NONE
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 本地账单解析引擎（详细规范见项目根目录 BILL_PARSING_RULES.md）。
 *
 * 固定识别优先级：
 * 1. 平台优先识别（美团 / 饿了么 / 淘宝 / 天猫 / 拼多多 / 京东 / 抖音）：
 *    按「商品说明平台标识 → 收款方/商户全称主体 → 顶部标题 → 来源 App」四重信号判定，
 *    不因顶部大标题受图标干扰 OCR 误识别（如「美团」识别成「美姜团」）而失效；
 *    命中平台后，从商品说明仅提取最前面的干净商户/商品名，剥离分店括号与 `-美团App-...` 等平台/单号后缀。
 * 2. 金额匹配：实付/合计行优先，其次过滤原价/优惠/积分噪声后的显式金额。
 * 3. 状态与特征校验：校验交易成功/支付成功/账单详情等强特征并过滤自身悬浮弹窗。
 */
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
        "再次拼单", "再来一单", "致电骑手", "美团外卖", "退款成功", "消费", "扣款",
        "已存入零钱", "存入零钱", "资金已存入零", "资金己存入零"
    )

    // Specific refund completion phrases only (excludes Taobao/Pinduoduo "极速退款 / 申请退款 / 无理由退货")
    private val refundKeywords = listOf("退款成功", "已退款", "退款到账", "退款金额", "退回", "已退", "冲正")
    private val outgoingTransferKeywords = listOf("待对方确认收款", "等待对方收款", "待确认收款", "你发起了一笔转账")
    private val expenseStrongKeywords = listOf("支付成功", "付款成功", "交易成功", "订单已完成", "确认收货", "支出", "付款", "消费", "扣款", "实付")
    private val incomeKeywords = listOf("收款", "到账", "入账", "转入", "工资", "代发", "收到", "已存入零钱", "存入零钱")

    private val receiptMarkers = listOf("当前状态", "收单机构", "清算机构", "账单详情", "全部账单")

    internal val discountNoiseWords = listOf(
        "原价", "划线价", "立减", "满减", "已省", "共省", "折扣", "可用额度", "账户余额",
        "红包可抵", "红包抵扣", "张美团红包", "免配送费", "优惠券",
        "免单", "消费奖励", "今日下单奖励", "您已达标", "限时无门槛券", "去领取",
        "人喜欢", "人评价", "月销"
    )
    private val countdownOnlyRegex = Regex("""^\d{1,2}\s*[:：]\s*\d{2}$""")
    private val rewardQuotaNoiseRegex = Regex("""\d+\s*/\s*\d+\s*次|第\s*\d+\s*次|\d+(?:\.\d+)?\s*折|等?\d+万?\+?\s*人(?:喜欢|关注|评价|购买|拼过)|月销\s*\d+""")
    private val longCodeTokenRegex = Regex("""[A-Za-z0-9\-_]{10,}""")
    private val maskedAccountRegex = Regex("""\d{2,4}\*{2,}\d{2,4}""")
    // Personal QR / P2P masked payee format such as "^善^（**善）", "善(**善)", "张三(*三)",
    // tolerating ML Kit OCR misreading "**" as '*“' or extra trailing tokens like "完成 *0.01"
    private val maskedPersonalPayeeRegex = Regex(
        """([^\n（）()]{1,20}?)\s*[（(]\s*(?=[^）)]*[*＊])[*＊·•"'“”‘’°`^\s]{1,6}([\u4e00-\u9fffA-Za-z0-9]{1,3})\s*[）)]"""
    )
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
    internal val signedExpenseLineRegex = Regex(
        """(?m)^\s*(?:[-−–—－﹣―一~_]\s*[¥￥]?\s*\d{1,7}(?:,\d{3})*\.\d{1,2}\s*元?(?:\s+支出\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?\s*元)?|支出\s*[¥￥]?\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?\s*元)\s*$"""
    )
    internal val signedIncomeLineRegex = Regex(
        """(?m)^\s*(?:[+＋﹢]\s*[¥￥]?\s*\d{1,7}(?:,\d{3})*\.\d{1,2}\s*元?(?:\s+收入\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?\s*元)?|收入\s*[¥￥]?\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?\s*元)\s*$"""
    )
    internal val standaloneAmountLineRegex = Regex(
        """^\s*(?:(?:支出|收入)\s*)?[-+−–—－﹣―一~_＋﹢]?\s*[¥￥]?\s*(\d{1,7}(?:,\d{3})*\.\d{1,2})\s*元?(?:\s+(?:支出|收入)\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?\s*元)?\s*$"""
    )
    internal val wechatP2pTransferRegex = Regex("""待\s*([^\s\n]{1,18}?)\s*确认收款""")
    // Tolerates ML Kit OCR frequently confusing "已" with "己" and truncating trailing "钱"
    internal val wechatReceivedTransferRegex = Regex("""你\s*[已己]\s*收款""")
    internal val wechatDepositedToWalletRegex = Regex("""(?:[已己]\s*存入零钱|资金\s*[已己]\s*存入零)""")
    private val wechatRedPacketTitleRegex = Regex("""([^\s\n]{1,18}?的红包)""")
    private val alipayPeerAccountRegex = Regex("""对方账户\s*[:：]?\s*([^\n]{2,28})""")

    private val receiptNavTokens = setOf(
        "全部账单", "账单详情", "服务", "交易详情", "交易详惰", "交易详请", "主页", "会员"
    )
    private val receiptNavIconNoiseRegex = Regex("""(?<=^|\s)[O0oQ@©®✓✔](?=[\u4e00-\u9fff])""")
    private val receiptTableBoundaryRegex = Regex(
        """^(?:当前状态|支付时间|交易时间|创建时间|转账时间|收款时间|退款时间|付款方式|支付方式|收款方式|商品说明|支付奖励|商户奖励|订单奖励|服务详情|收单机构|清算机构|商户全称|收款方全称|对方账户|转账说明|转账备注|收款方备注|交易单号|商户单号|转账单号|付款单号|商家订单号|交易订单号|订单号|账单服务|交易服务|账单管理|账单分类|标签|备注|为您推荐|计入收支|联系商家)(?:\s|[:：]|$)|^商品(?:\s+|[:：]).+"""
    )
    private val miniProgramMerchantRegex = Regex("""商家小程序\s*[:：]?\s*(?:[S§∞∽~]\s+)?([^\s>＞›\n]{2,24})""")

    private val trailingMerchantAmountRegex = Regex(
        """\s*[-+−–—－一]?\s*[¥￥]\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?\s*元?\s*$"""
    )
    private val keyValueLinePrefixRegex = Regex("""^[\u4e00-\u9fff]{2,5}\s*[:：]?\s+\S""")

    private val selfBannerStatusMarkers = listOf("已自动记账", "已合并记账", "草稿待精修", "下次同商户自动归类", "已改为「")
    private val selfBannerAmountTailRegex = Regex("""[-+−–—－一]?\s*[¥￥]\s*\d{1,7}(?:,\d{3})*\.\d{2}(?:\s+.*)?$""")
    private val selfBannerToggleRegex = Regex("""^支出\s+收入$""")
    private val selfBannerMetaUndoRegex = Regex(
        """(?:(?:[·・•∙.,，|]\s*|\s+)(?:微信支付|支付宝|云闪付|银行卡|零钱|花呗|.*银行)?[^\n]{0,36}撤销[^\u4e00-\u9fffA-Za-z0-9]{0,2}$|^撤销[^\u4e00-\u9fffA-Za-z0-9]{0,2}$)"""
    )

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

    internal val fullMerchantRegex = Regex("""(?:商户全称|商户名称|商家名称|收款方全称|收款方)\s*[:：]?\s*([^\n]{2,32})""")
    private val alipayCategoryRegex = Regex("""账单分类\s*[:：]?\s*([^\s>＞\n]{2,12})""")
    private val productSummaryRegex = Regex("""(?:商品说明|商品名称|商品(?!说明|名称)|转账说明|付款备注)[ \t]*[:：]?[ \t]*([^\n]{2,80})""")
    private val productSummaryLabelOnlyRegex = Regex("""^(?:商品说明|商品名称|商品|转账说明|付款备注)\s*[:：]?$""")
    private val genericPaymentTitles = setOf(
        "未知商户", "待 AI 精修", "自动记账", "截图记账",
        "支付宝", "支付宝支付", "支付宝付款",
        "微信支付", "微信付款",
        "云闪付", "云闪付支付",
        "美团支付", "花呗", "零钱", "零钱通"
    )
    private val genericStoreNoiseWords = setOf(
        "订单", "消费", "外卖", "外卖订单", "团购", "商品", "付款", "支付",
        "转账", "收款", "充值", "缴费", "账单", "交易", "平台商户",
        "美团", "美团外卖", "美团订单", "美团消费", "美团支付", "美团闪购", "美团优选",
        "饿了么", "饿了么外卖", "饿了么订单",
        "淘宝", "淘宝网", "淘宝订单", "天猫", "天猫订单",
        "拼多多", "拼多多订单", "京东", "京东商城", "京东订单",
        "抖音", "抖音商城", "抖音订单", "支付宝", "支付宝支付", "微信支付"
    )
    private val summaryTrailingOrderCodeRegex = Regex(
        """\s*[-—–－−_~·|/]?\s*(?:美团外卖|美团闪购|美团优选|美团\s*App|美团|饿了么外卖|饿了么|淘宝网|淘宝|天猫|拼多多|京东商城|京东|抖音商城|抖音)?\s*(?:App|外卖|商城|平台|订单|消费|交易)?\s*[-—–－−_~]+\s*[A-Za-z0-9]{8,}.*$""",
        RegexOption.IGNORE_CASE
    )
    private val summaryTrailingPlatformRegex = Regex(
        """\s*(?:[-—–－−_~|/·]\s*(?:美团外卖|美团\s*App|美团闪购|美团优选|美团订单|美团消费|美团|饿了么外卖|饿了么订单|饿了么|淘宝网|淘宝订单|淘宝|天猫订单|天猫|拼多多订单|拼多多|京东商城|京东订单|京东|抖音商城|抖音订单|抖音|外卖订单|外卖|订单|消费|交易)|(?<=[\s)）])(?:美团\s*App|美团外卖|美团订单|饿了么外卖|饿了么订单)).*$""",
        RegexOption.IGNORE_CASE
    )
    private val summaryLeadingPlatformRegex = Regex(
        """^(?:美团外卖|美团\s*App|美团闪购|美团优选|美团订单|美团消费|美团|饿了么外卖|饿了么订单|饿了么|淘宝网|淘宝订单|淘宝|天猫订单|天猫|拼多多订单|拼多多|京东商城|京东订单|京东|抖音商城|抖音订单|抖音)\s*[-—–－−_~:：|/·]\s*""",
        RegexOption.IGNORE_CASE
    )
    private val branchParenthesesRegex = Regex("""\s*[（(][^）)]{1,40}[）)]""")
    private val unclosedBranchParenthesesRegex = Regex("""\s*[（(][^）)]{1,40}$""")
    private val trailingItemCountRegex = Regex("""\s*(?:共\s*\d+\s*件|等\s*\d+\s*件(?:商品)?)\s*$""")
    private val transactionIdRegex = Regex("""(?:交易单号|转账单号|商户单号|商家订单号|付款单号|商家单号|订单编号|订单号|交易流水号|流水号)\s*[:：]?\s*([A-Za-z0-9\-]{8,42})""")

    // Allow zero or more spaces (\s*) between 日 and HH:mm because ML Kit Chinese OCR often omits that space
    private val receivedDateTimeRegex = Regex(
        """(?:收款时间|到账时间)\s*[:：]?\s*(20\d{2})\s*[年\-/.]\s*(\d{1,2})\s*[月\-/.]\s*(\d{1,2})[日号]?\s*(\d{1,2})\s*[:：]\s*(\d{1,2})(?:\s*[:：]\s*(\d{1,2}))?"""
    )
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
        "饮料" to listOf("饮料", "饮品", "奶茶", "咖啡", "牛奶", "酸奶", "豆浆", "果汁", "椰汁", "茶饮", "luckin", "瑞幸", "库迪", "星巴克", "霸王茶姬", "喜茶", "蜜雪", "奈雪", "茶百道", "古茗", "一点点", "沪上阿姨", "爷爷不泡茶", "书亦", "益禾堂", "茶颜悦色", "茶"),
        "餐饮" to listOf("餐饮美食", "美团外卖", "美团", "饿了么", "麦当劳", "肯德基", "百胜", "牛约堡", "汉堡", "猪脚饭", "肠粉", "麻辣烫", "螺蛳粉", "冒菜", "快餐", "小吃", "饭", "面", "粉", "粥", "餐", "烧烤", "火锅", "食堂", "拉扎斯", "外卖", "烘焙"),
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
        val hasLegacyMarker = selfBannerStatusMarkers.any { text.contains(it) } ||
            text.contains("换分类") ||
            text.contains("改分类")
        val hasModernMarker = text.contains("撤销")
        if (!hasLegacyMarker && !hasModernMarker) {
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
            // Match redesigned frosted banner (even if "·" is dropped or misread by OCR)
            // and fallback system notification banner ("merchant -¥X.XX" / "detail" / "撤销" near top).
            // Strictly limited to the first 10 lines because our floating banner only lives at the top.
            val isMetaUndo = i <= 9 && selfBannerMetaUndoRegex.containsMatchIn(line)
            val isStandaloneUndoNearTop = i <= 9 && line.startsWith("撤销") && line.length <= 4
            if (isMetaUndo || isStandaloneUndoNearTop) {
                val prevIdx = (i - 1 downTo (i - 3).coerceAtLeast(0))
                    .firstOrNull {
                        val candidate = rawLines[it].trim()
                        candidate.isNotEmpty() && selfBannerAmountTailRegex.containsMatchIn(candidate)
                    }
                if (prevIdx != null) {
                    // Remove the meta row, any subtitle row between amount and undo, and the amount row itself
                    for (k in prevIdx..i) {
                        dropIndices.add(k)
                    }
                    // Also drop the "支出 收入" toggle row immediately above the amount row
                    val toggleIdx = (prevIdx - 1 downTo (prevIdx - 2).coerceAtLeast(0))
                        .firstOrNull { rawLines[it].trim().isNotEmpty() }
                    if (toggleIdx != null) {
                        val tLine = rawLines[toggleIdx].trim()
                        if (selfBannerToggleRegex.matches(tLine)) {
                            dropIndices.add(toggleIdx)
                        } else if (tLine == "收入" && toggleIdx - 1 >= 0 && rawLines[toggleIdx - 1].trim() == "支出") {
                            dropIndices.add(toggleIdx)
                            dropIndices.add(toggleIdx - 1)
                        }
                    }
                }
            }
        }
        if (dropIndices.isEmpty()) return text
        return rawLines.filterIndexed { idx, _ -> idx !in dropIndices }.joinToString("\n")
    }

    private val wechatChatListHeaderRegex = Regex("""(?m)^\s*(?:\d{1,2}:\d{2}\s+)?微信\s*[（(]\d+[）)]""")
    private val singleBillStrongReceiptMarkers = listOf(
        "支付成功", "付款成功", "交易成功", "退款成功", "账单详情", "交易详情",
        "当前状态", "支付时间", "创建时间", "交易单号", "商户单号", "实付款"
    )

    fun looksLikeBillText(text: String, fromScreenshot: Boolean): Boolean {
        val cleaned = stripSelfBannerLines(text).trim()
        if (cleaned.length < 4) return false
        if (fromScreenshot &&
            wechatChatListHeaderRegex.containsMatchIn(cleaned) &&
            singleBillStrongReceiptMarkers.none { cleaned.contains(it) }
        ) {
            return false
        }
        val hasAmount = extractAmountCent(cleaned) != null
        if (!hasAmount) return false
        val keywords = if (fromScreenshot) screenshotStrongKeywords else billKeywords
        return keywords.any { cleaned.contains(it, ignoreCase = true) }
    }

    private val noiseSummaryMarkers = listOf(
        "交易提醒", "支付消息", "消费提醒", "动账通知", "交易通知", "付款提醒", "收款提醒",
        "你有一笔", "您有一笔", "有一笔", "微信支付凭证", "支付宝付款成功", "支付宝支付成功",
        "微信支付成功", "支付成功页自动识别", "账单详情自动识别", "本地 OCR 识别",
        "微信支付转账", "微信零钱入账", "离线草稿", "截图识别", "账户余额", "当前余额", "余额为"
    )
    private val noiseSummaryChannelPrefixRegex = Regex("""^(?:微信支付|支付宝|云闪付)\s*[:：]""")

    fun isNoiseSummary(summary: String): Boolean {
        val s = summary.trim()
        if (s.isEmpty()) return true
        if (noiseSummaryMarkers.any { s.contains(it) }) return true
        if (noiseSummaryChannelPrefixRegex.containsMatchIn(s)) return true
        return false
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
        val merchant = extractMerchant(text, sourceApp, fromScreenshot = false) ?: payChannelOf(payMethod).ifEmpty { "自动记账" }
        val category = inferCategory(merchant, "", text, ruleLookup)

        return Bill(
            type = type,
            amountCent = amountCent,
            merchant = merchant,
            summary = "",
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

        val productSummary = extractProductSummary(cleanedText)
        val rawMerchant = platformInfo?.title
            ?: extractMerchant(cleanedText, sourceApp, fromScreenshot = source != BillSource.NOTIFICATION)
            ?: "待 AI 精修"
        val resolution = if (platformInfo == null) {
            resolvePlatformMerchant(rawMerchant, productSummary, cleanedText, sourceApp)
        } else {
            PlatformMerchantResolution(
                platform = normalizePlatformName(platformInfo.title),
                merchant = rawMerchant,
                extractedFromProduct = false
            )
        }
        val merchant = resolution.merchant
        val cleanedSummary = when {
            resolution.extractedFromProduct -> ""
            resolution.platform != null && productSummary != null &&
                matchPlatformProductHint(productSummary) != null -> ""
            productSummary != null -> productSummary
            platformInfo != null -> "${platformInfo.title}截图识别"
            else -> "离线草稿（联网后自动精修）"
        }
        val category = if (platformInfo != null) {
            ruleLookup(platformInfo.title)?.takeIf { it.isNotBlank() } ?: platformInfo.defaultCategory
        } else if (type == BillType.INCOME && wechatDepositedToWalletRegex.containsMatchIn(cleanedText)) {
            ruleLookup(merchant)?.takeIf { it.isNotBlank() } ?: "其它收入"
        } else {
            inferCategory(merchant, productSummary.orEmpty(), cleanedText, ruleLookup)
        }
        return Bill(
            type = type,
            amountCent = amountCent,
            merchant = merchant,
            summary = cleanedSummary,
            category = category,
            payMethod = payMethod,
            source = source,
            sourceApp = sourceApp,
            occurredAt = actualOccurredAt,
            rawText = cleanedText,
            isDraft = true,
            platformTag = resolution.platform.orEmpty()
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
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var startIdx = -1
        var initialValue: String? = null

        for (i in lines.indices) {
            val line = lines[i]
            val sameLine = productSummaryRegex.find(line)?.groupValues?.getOrNull(1)?.trim()
            if (!sameLine.isNullOrEmpty() && !receiptTableBoundaryRegex.containsMatchIn(sameLine)) {
                startIdx = i
                initialValue = sameLine
                break
            }
            if (productSummaryLabelOnlyRegex.matches(line) && i + 1 < lines.size) {
                val nextLine = lines[i + 1]
                if (!receiptTableBoundaryRegex.containsMatchIn(nextLine)) {
                    startIdx = i + 1
                    initialValue = nextLine
                    break
                }
            }
        }

        val firstPart = initialValue?.takeIf { it.isNotEmpty() } ?: return null
        val builder = StringBuilder(firstPart)
        var joinedLines = 0
        var idx = startIdx + 1
        while (idx < lines.size && joinedLines < 2 && builder.length < 96) {
            val next = lines[idx]
            if (!isProductSummaryContinuationLine(next)) break
            builder.append(next)
            joinedLines++
            idx++
        }

        val raw = builder.toString().trim()
        if (raw.isEmpty() || summaryIgnorePrefixRegex.containsMatchIn(raw) || fullLongCodeRegex.matches(raw)) {
            return null
        }
        return raw.take(96)
    }

    private fun isProductSummaryContinuationLine(line: String): Boolean {
        if (line.isEmpty() || line.length > 48) return false
        if (receiptTableBoundaryRegex.containsMatchIn(line)) return false
        if (productSummaryLabelOnlyRegex.matches(line)) return false
        if (line in ignoredHeaderWords) return false
        if (ignoredLineSubstrings.any { line.contains(it) }) return false
        if (standaloneAmountLineRegex.matches(line)) return false
        if (keyValueLinePrefixRegex.containsMatchIn(line)) return false
        if (Regex("""20\d{2}\s*[年\-/.]""").containsMatchIn(line)) return false
        if (Regex("""\d{1,2}:\d{2}""").containsMatchIn(line)) return false
        if (statusBarTokenRegex.matches(line)) return false
        return true
    }

    internal fun stripTrailingAmountFromMerchant(raw: String): String =
        raw.replace(trailingMerchantAmountRegex, "").trim()

    internal fun hasPollutedTrailingAmount(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.isNotEmpty() && stripTrailingAmountFromMerchant(trimmed) != trimmed
    }

    internal fun isGenericPaymentTitle(merchant: String, payMethod: String = ""): Boolean {
        val m = stripTrailingAmountFromMerchant(merchant)
        if (m.isEmpty()) return true
        if (payMethod.isNotBlank() && (m == payMethod.trim() || m == payChannelOf(payMethod))) return true
        if (detailedPayMethodRegex.matches(m)) return true
        return m in genericPaymentTitles
    }

    internal fun normalizePlatformName(merchant: String): String? =
        when (stripTrailingAmountFromMerchant(merchant)) {
            "美团", "美团外卖", "美团平台商户", "美团消费", "美团支付", "美团账单",
            "北京三快在线科技有限公司", "北京三快科技有限公司" -> "美团"
            "饿了么", "饿了么外卖", "饿了么账单" -> "饿了么"
            "淘宝", "淘宝网", "淘宝账单" -> "淘宝"
            "天猫", "天猫超市" -> "天猫"
            "拼多多", "拼多多平台商户", "拼多多账单" -> "拼多多"
            "京东", "京东商城", "京东到家", "京东账单" -> "京东"
            "抖音", "抖音商城", "抖音电商", "抖音支付", "抖音账单" -> "抖音"
            else -> null
        }

    internal fun extractStoreNameFromProductSummary(rawSummary: String, platformName: String? = null): String? {
        var text = rawSummary.trim()
        if (text.isEmpty()) return null
        if (summaryIgnorePrefixRegex.containsMatchIn(text) || fullLongCodeRegex.matches(text)) return null

        text = text.replace(summaryTrailingOrderCodeRegex, "").trim()
        repeat(3) {
            val next = text.replace(summaryTrailingPlatformRegex, "").trim()
            if (next == text) return@repeat
            text = next
        }
        text = text.replace(summaryLeadingPlatformRegex, "").trim()
        text = text.replace(branchParenthesesRegex, "").trim()
        text = text.replace(unclosedBranchParenthesesRegex, "").trim()
        text = text.replace(trailingItemCountRegex, "").trim()
        text = text.trim(' ', '-', '—', '–', '·', ':', '：', '/', '|', '>', '＞', '›')

        if (text.length !in 2..24) return null
        if (text in genericStoreNoiseWords) return null
        if (platformName != null && text == platformName) return null
        if (text in ignoredHeaderWords) return null
        if (ignoredLineSubstrings.any { text.contains(it) }) return null
        if (longCodeTokenRegex.containsMatchIn(text)) return null
        if (maskedAccountRegex.containsMatchIn(text)) return null
        if (countdownOnlyRegex.matches(text)) return null
        if (rewardQuotaNoiseRegex.containsMatchIn(text)) return null
        if (Regex("""20\d{2}\s*[年\-/.]""").containsMatchIn(text)) return null
        if (Regex("""\d{1,2}:\d{2}""").containsMatchIn(text)) return null

        val letterOrCjkCount = text.count { ch -> ch.isLetter() || ch in '\u4e00'..'\u9fff' }
        if (letterOrCjkCount < 2) return null
        return text
    }

    internal data class PlatformMerchantResolution(
        val platform: String?,
        val merchant: String,
        val extractedFromProduct: Boolean
    )

    private fun detectPlatformFromSourceApp(sourceApp: String): String? = when {
        sourceApp.contains("meituan", ignoreCase = true) -> "美团"
        sourceApp == "me.ele" -> "饿了么"
        sourceApp == "com.taobao.taobao" -> "淘宝"
        sourceApp == "com.tmall.wireless" -> "天猫"
        sourceApp == "com.xunmeng.pinduoduo" -> "拼多多"
        sourceApp == "com.jingdong.app.mall" -> "京东"
        sourceApp.startsWith("com.ss.android.ugc.") -> "抖音"
        else -> null
    }

    private fun isGarbledPlatformName(rawMerchant: String, platform: String): Boolean {
        val clean = stripTrailingAmountFromMerchant(rawMerchant)
        if (clean.isEmpty()) return true
        if (normalizePlatformName(clean) == platform || isGenericPaymentTitle(clean)) return true
        if (clean.length in 2..4 && platform.length >= 2) {
            if (clean.first() == platform.first() && clean.last() == platform.last()) return true
            val overlap = platform.count { it in clean }
            if (overlap >= 2 && clean.length <= platform.length + 1) return true
        }
        return false
    }

    internal fun resolvePlatformMerchant(
        rawMerchant: String,
        productSummary: String?,
        cleanedText: String,
        sourceApp: String = ""
    ): PlatformMerchantResolution {
        val fullMerchant = fullMerchantRegex.find(cleanedText)?.groupValues?.getOrNull(1)?.trim()
        val platform = productSummary?.let { matchPlatformProductHint(it) }
            ?: fullMerchant?.let { matchPlatformCompanyName(it) }
            ?: normalizePlatformName(rawMerchant)
            ?: detectPlatformFromSourceApp(sourceApp)
            ?: return PlatformMerchantResolution(platform = null, merchant = rawMerchant, extractedFromProduct = false)

        val store = productSummary?.let { extractStoreNameFromProductSummary(it, platform) }
        if (store != null) {
            return PlatformMerchantResolution(platform = platform, merchant = store, extractedFromProduct = true)
        }
        val healedMerchant = if (isGarbledPlatformName(rawMerchant, platform)) platform else rawMerchant
        return PlatformMerchantResolution(platform = platform, merchant = healedMerchant, extractedFromProduct = false)
    }

    fun stripLeadingPlatformPrefix(merchant: String): String {
        val trimmed = merchant.trim()
        val sepIdx = trimmed.indexOf(" · ")
        if (sepIdx <= 0) return trimmed
        val prefix = trimmed.substring(0, sepIdx).trim()
        if (normalizePlatformName(prefix) == null) return trimmed
        val rest = trimmed.substring(sepIdx + 3).trim()
        return rest.ifEmpty { trimmed }
    }

    fun detectOrderPlatform(bill: Bill): String? {
        val explicit = bill.platformTag.trim()
        if (explicit == PLATFORM_TAG_NONE) return null
        if (explicit.isNotEmpty()) return explicit
        return detectOrderPlatform(
            merchant = bill.merchant,
            sourceApp = bill.sourceApp,
            summary = bill.summary,
            rawText = bill.rawText
        )
    }

    fun detectOrderPlatform(
        merchant: String,
        sourceApp: String = "",
        summary: String = "",
        rawText: String = ""
    ): String? {
        val trimmedMerchant = merchant.trim()
        val sepIdx = trimmedMerchant.indexOf(" · ")
        if (sepIdx > 0) {
            normalizePlatformName(trimmedMerchant.substring(0, sepIdx))?.let { return it }
        }
        normalizePlatformName(trimmedMerchant)?.let { return it }
        detectPlatformFromSourceApp(sourceApp)?.let { return it }

        val cleanedRaw = if (rawText.isNotBlank()) stripSelfBannerLines(rawText) else ""
        if (cleanedRaw.isNotBlank()) {
            // Standalone hero platform line (e.g. "美团" or "美团  ¥ 27.39") — ignores status bar lines like "18:09 美团 取货中"
            cleanedRaw.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .firstNotNullOfOrNull { normalizePlatformName(it) }
                ?.let { return it }

            fullMerchantRegex.find(cleanedRaw)?.groupValues?.getOrNull(1)?.trim()?.let { full ->
                matchPlatformCompanyName(full)?.let { return it }
            }
        }

        val prod = summary.trim().ifBlank {
            if (cleanedRaw.isNotBlank()) extractProductSummary(cleanedRaw).orEmpty() else ""
        }
        if (prod.isNotBlank()) {
            matchPlatformProductHint(prod)?.let { return it }
        }
        return null
    }

    private fun matchPlatformCompanyName(fullName: String): String? = when {
        normalizePlatformName(fullName) != null -> normalizePlatformName(fullName)
        fullName.contains("三快") || fullName.contains("美团") -> "美团"
        fullName.contains("拉扎斯") || fullName.contains("饿了么") -> "饿了么"
        fullName.contains("天猫") -> "天猫"
        fullName.contains("淘宝") -> "淘宝"
        fullName.contains("寻梦") || fullName.contains("拼多多") -> "拼多多"
        fullName.contains("京东") -> "京东"
        fullName.contains("抖音") -> "抖音"
        else -> null
    }

    private val platformProductHintRules: List<Pair<String, Regex>> = listOf(
        "美团" to Regex("""(?:[-—–－−_~|/·一]\s*美团|美团\s*(?:App|外卖|闪购|优选|订单|团购|买菜|消费))""", RegexOption.IGNORE_CASE),
        "饿了么" to Regex("""(?:饿了么\s*[-—–－−_~|/·]|[-—–－−_~|/·]\s*饿了么|饿了么\s*(?:外卖|订单))""", RegexOption.IGNORE_CASE),
        "天猫" to Regex("""(?:[-—–－−_~|/·]\s*天猫|天猫\s*(?:订单|超市))""", RegexOption.IGNORE_CASE),
        "淘宝" to Regex("""(?:[-—–－−_~|/·]\s*淘宝|淘宝\s*(?:网|订单))""", RegexOption.IGNORE_CASE),
        "拼多多" to Regex("""(?:[-—–－−_~|/·]\s*拼多多|拼多多\s*订单)""", RegexOption.IGNORE_CASE),
        "京东" to Regex("""(?:[-—–－−_~|/·]\s*京东|京东\s*(?:商城|订单|到家))""", RegexOption.IGNORE_CASE),
        "抖音" to Regex("""(?:[-—–－−_~|/·]\s*抖音|抖音\s*(?:商城|订单|团购))""", RegexOption.IGNORE_CASE)
    )

    internal fun matchPlatformProductHint(productSummary: String): String? =
        platformProductHintRules.firstOrNull { (_, regex) -> regex.containsMatchIn(productSummary) }?.first

    fun extractOccurredAtMillis(
        text: String,
        fallbackMillis: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long {
        val fullMatch = receivedDateTimeRegex.find(text)
            ?: labeledDateTimeRegex.find(text)
            ?: fallbackDateTimeRegex.find(text)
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

    internal fun detectType(text: String): BillType = when {
        refundKeywords.any { text.contains(it) } -> BillType.REFUND
        signedExpenseLineRegex.containsMatchIn(text) -> BillType.EXPENSE
        signedIncomeLineRegex.containsMatchIn(text) -> BillType.INCOME
        // Outgoing P2P transfer ("待 xxx 确认收款" / "待对方确认收款") contains "收款" but is an EXPENSE
        (wechatP2pTransferRegex.containsMatchIn(text) || outgoingTransferKeywords.any { text.contains(it) }) &&
            !wechatReceivedTransferRegex.containsMatchIn(text) &&
            !wechatDepositedToWalletRegex.containsMatchIn(text) -> BillType.EXPENSE
        expenseStrongKeywords.any { text.contains(it) } -> BillType.EXPENSE
        incomeKeywords.any { text.contains(it) } -> BillType.INCOME
        else -> BillType.EXPENSE
    }

    private val payChannelLabelRegex = Regex("""^(?:交易方式|付款方式|支付方式)\s*[:：]?\s*(.*)$""")
    private val fundingParenRegex = Regex("""[（(][^）)]*[）)]?""")
    private val detailedPayMethodRegex = Regex("""^(?:支付宝|微信支付|云闪付)-\S+$""")

    /** "支付宝-花呗" -> "支付宝"; plain values are returned unchanged. */
    internal fun payChannelOf(payMethod: String): String =
        payMethod.trim().let { if (detailedPayMethodRegex.matches(it)) it.substringBefore('-') else it }

    /**
     * Reads the funding source from a labeled row ("交易方式 花呗" / "付款方式\n招商银行储蓄卡(1234)").
     * Only labeled rows count, so promo cards like "花呗分期免息" never leak in.
     */
    internal fun extractAlipayFundingSource(text: String): String? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        for (i in lines.indices) {
            val match = payChannelLabelRegex.matchEntire(lines[i]) ?: continue
            val sameLine = match.groupValues[1].trim()
            val raw = sameLine.ifEmpty { lines.getOrNull(i + 1).orEmpty() }
            normalizeFundingSource(raw)?.let { return it }
        }
        return null
    }

    private fun normalizeFundingSource(raw: String): String? {
        val v = stripTrailingAmountFromMerchant(raw)
            .replace(fundingParenRegex, "")
            .trimEnd('>', '＞', '›', ' ')
            .replace(Regex("""\s+"""), "")
        if (v.isEmpty() || v in setOf("支付宝", "微信支付", "云闪付")) return null
        return when {
            v.contains("花呗") -> "花呗"
            v.contains("余额宝") -> "余额宝"
            v.contains("余额") -> "余额"
            v.contains("借记卡") -> v.substringBefore("借记卡") + "储蓄卡"
            v.contains("储蓄卡") -> v.substringBefore("储蓄卡") + "储蓄卡"
            v.contains("信用卡") -> v.substringBefore("信用卡") + "信用卡"
            v.length in 2..12 &&
                v.all { it in '\u4e00'..'\u9fff' } &&
                v !in ignoredHeaderWords &&
                !receiptTableBoundaryRegex.containsMatchIn(v) -> v
            else -> null
        }
    }

    internal fun detectPayMethod(text: String, sourceApp: String): String = when {
        sourceApp == "com.tencent.mm" || text.contains("微信支付") || text.contains("财付通") || text.contains("零钱") -> "微信支付"
        sourceApp == "com.eg.android.AlipayGphone" || text.contains("支付宝") || text.contains("花呗") ->
            extractAlipayFundingSource(text)?.let { "支付宝-$it" } ?: "支付宝"
        text.contains("招商银行") || text.contains("招行") -> "招商银行"
        text.contains("工商银行") || text.contains("工行") -> "工商银行"
        text.contains("建设银行") || text.contains("建行") -> "建设银行"
        text.contains("农业银行") || text.contains("农行") -> "农业银行"
        text.contains("中国银行") || text.contains("中行") -> "中国银行"
        text.contains("交通银行") || text.contains("交行") -> "交通银行"
        text.contains("云闪付") -> "云闪付"
        else -> ""
    }

    internal fun extractMerchant(text: String, sourceApp: String, fromScreenshot: Boolean): String? {
        if (wechatP2pTransferRegex.containsMatchIn(text)) {
            return "微信转账"
        }
        if (wechatDepositedToWalletRegex.containsMatchIn(text)) {
            if (wechatRedPacketTitleRegex.containsMatchIn(text)) return "微信红包"
            if (wechatReceivedTransferRegex.containsMatchIn(text)) return "微信转账收款"
        }
        val fullMerchant = fullMerchantRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

        // 1. Standard WeChat / Alipay receipt detail layout: slice strictly above the key-value table
        val firstTableIdx = lines.indexOfFirst { receiptTableBoundaryRegex.containsMatchIn(it) }
        val isReceiptLayout = firstTableIdx >= 0 || receiptMarkers.any { text.contains(it) }
        if (fromScreenshot && isReceiptLayout) {
            val isWechatReceipt = (sourceApp == "com.tencent.mm" ||
                text.contains("财付通") ||
                text.contains("微信支付") ||
                text.contains("当前状态") ||
                text.contains("收单机构") ||
                text.contains("发起群收款")) &&
                sourceApp != "com.eg.android.AlipayGphone" &&
                !text.contains("支付宝")
            val peerAccount = alipayPeerAccountRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
                ?.replace(Regex("""\s+\d{2,4}\*{3,}\d{2,4}$"""), "")
                ?.trim()
            val heroTitle = extractReceiptHeroMerchant(
                lines = lines,
                firstTableIdx = firstTableIdx,
                fullMerchant = if (isWechatReceipt) null else fullMerchant,
                preferBelowAmount = isWechatReceipt
            )
            if (heroTitle != null) {
                val isGenericTransferTitle = heroTitle in setOf("转账", "转账收款", "转账到支付宝", "转账到支付宝账户")
                return if (isGenericTransferTitle && !peerAccount.isNullOrBlank()) "转账 · $peerAccount" else heroTitle
            }
            if (!peerAccount.isNullOrBlank()) return "转账 · $peerAccount"
            miniProgramMerchantRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
                ?.let { cleanCandidateTitle(it, if (isWechatReceipt) null else fullMerchant) }
                ?.let { return it }
            if (!isWechatReceipt && !fullMerchant.isNullOrBlank()) return fullMerchant
            return null
        }

        // 2. Non-receipt visual screens (e.g. live payment completion page with standalone amount)
        val amountLineIdx = lines.indexOfFirst { standaloneAmountLineRegex.matches(it) }
        if (amountLineIdx >= 0) {
            val aboveIdx = if (amountLineIdx - 1 >= 0 && (lines[amountLineIdx - 1] == "¥" || lines[amountLineIdx - 1] == "￥")) {
                amountLineIdx - 2
            } else {
                amountLineIdx - 1
            }
            if (aboveIdx >= 0) {
                cleanCandidateTitle(lines[aboveIdx], fullMerchant)?.let { return it }
            }
            if (amountLineIdx + 1 < lines.size) {
                cleanCandidateTitle(lines[amountLineIdx + 1], fullMerchant)?.let { return it }
            }
        }
        // Fallback when OCR misreads "¥ 0.01" as "*0.01" on a personal QR payment result screen
        lines.firstNotNullOfOrNull { extractMaskedPersonalPayeeNickname(it) }?.let { return it }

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
        fullMerchant: String?,
        preferBelowAmount: Boolean = false
    ): String? {
        val upperBound = if (firstTableIdx >= 0) firstTableIdx else lines.size
        if (upperBound <= 0) return null
        val upperLines = lines.subList(0, upperBound)
        val lastNavIdx = upperLines.indexOfLast { isReceiptNavHeaderLine(it) }
        val heroSlice = upperLines.subList(lastNavIdx + 1, upperLines.size)
        if (heroSlice.isEmpty()) return null

        val heroAmountIdx = heroSlice.indexOfFirst { standaloneAmountLineRegex.matches(it) }
        if (heroAmountIdx >= 0) {
            if (preferBelowAmount) {
                if (heroAmountIdx + 1 < heroSlice.size) {
                    cleanCandidateTitle(heroSlice[heroAmountIdx + 1], fullMerchant)?.let { return it }
                }
                if (heroAmountIdx - 1 >= 0) {
                    cleanCandidateTitle(heroSlice[heroAmountIdx - 1], fullMerchant)?.let { return it }
                }
            } else {
                if (heroAmountIdx - 1 >= 0) {
                    cleanCandidateTitle(heroSlice[heroAmountIdx - 1], fullMerchant)?.let { return it }
                }
                if (heroAmountIdx + 1 < heroSlice.size) {
                    cleanCandidateTitle(heroSlice[heroAmountIdx + 1], fullMerchant)?.let { return it }
                }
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
            .replace(receiptNavIconNoiseRegex, "")
            .trim()
        if (stripped.isEmpty()) return false
        val tokens = stripped.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (tokens.isNotEmpty() && tokens.all { it in receiptNavTokens }) return true
        if (stripped.contains("交易详") && (stripped.contains("主页") || stripped.contains("服务") || stripped.contains("会员"))) {
            return true
        }
        return false
    }

    internal fun extractMaskedPersonalPayeeNickname(rawLine: String): String? {
        val line = stripTrailingAmountFromMerchant(rawLine.trim())
            .replace(Regex("""^\d{1,2}:\d{2}\s*[.·•…\s]*"""), "")
            .trim()
        val match = maskedPersonalPayeeRegex.find(line) ?: return null
        val nick = match.groupValues[1].trim()
        if (nick.isEmpty() || nick.length > 20) return null
        val hasReadable = nick.any { ch -> ch.isLetterOrDigit() || ch in '\u4e00'..'\u9fff' }
        if (!hasReadable) return null
        if (nick in ignoredHeaderWords || ignoredLineSubstrings.any { nick.contains(it) }) return null
        if (Regex("""20\d{2}\s*[年\-/.]|\d{1,2}:\d{2}""").containsMatchIn(nick)) return null
        return nick
    }

    internal fun cleanCandidateTitle(rawLine: String, fullMerchant: String?): String? {
        val trimmedRaw = rawLine.trim()
        if (trimmedRaw.isEmpty()) return null
        if (Regex("""(?:支出|收入)\s*[¥￥]?\s*\d""").containsMatchIn(trimmedRaw)) return null
        if (totalRowKeywordRegex.containsMatchIn(trimmedRaw)) return null
        if (discountNoiseWords.any { trimmedRaw.contains(it) }) return null

        // Preserve personal QR payee nicknames even when short or symbol-wrapped (e.g. "^善^（**善）" -> "^善^")
        extractMaskedPersonalPayeeNickname(trimmedRaw)?.let { return it }

        var line = stripTrailingAmountFromMerchant(trimmedRaw)
            .trimStart('×', '✕', 'X', '<', '‹', '>', '♡', '✔', '|', '丨', '¦', '[', ']', ' ')
            .trimEnd('>', '＞', '›', '|', '丨', '¦', ' ')
            .removeSuffix("♡ 喜欢")
            .removeSuffix("喜欢")
            .trim()
        if (line.length !in 2..24) return null
        if (receiptTableBoundaryRegex.containsMatchIn(line)) return null
        if (line.contains("商户全称") || line.contains("收款方全称") || line.contains("收单机构")) return null
        if (isReceiptNavHeaderLine(line)) return null
        if (line in ignoredHeaderWords) return null
        if (ignoredHeaderWords.any { line.endsWith(" $it") || line.startsWith("$it  ") || line.startsWith("$it ") }) return null
        if (ignoredLineSubstrings.any { line.contains(it) }) return null

        // Reject any date/timestamp, quantity ("x1", "×1"), numeric/status-bar/noise line
        if (Regex("""20\d{2}\s*[年\-/.]""").containsMatchIn(line)) return null
        if (Regex("""\d{1,2}\s*月\s*\d{1,2}\s*日""").containsMatchIn(line)) return null
        if (Regex("""\d{1,2}:\d{2}""").containsMatchIn(line)) return null
        if (Regex("""^[xX×✕]\s*\d+$""").matches(line)) return null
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
