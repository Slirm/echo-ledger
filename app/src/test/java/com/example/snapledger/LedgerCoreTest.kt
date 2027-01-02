package com.example.snapledger

import com.example.snapledger.collector.BillNotificationService
import com.example.snapledger.data.AppSettings
import com.example.snapledger.data.BackupCodec
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.BillType
import com.example.snapledger.data.DailySubMode
import com.example.snapledger.data.DEFAULT_CATEGORIES
import com.example.snapledger.data.INCOME_CATEGORIES
import com.example.snapledger.data.MerchantRule
import com.example.snapledger.data.OpenAiBillClient
import com.example.snapledger.data.isFallbackCategory
import com.example.snapledger.data.matchMerchantRule
import com.example.snapledger.data.normalizeCategoryList
import com.example.snapledger.data.RecurringBill
import com.example.snapledger.data.RecurringCycle
import com.example.snapledger.data.RecurringEndMode
import com.example.snapledger.data.defaultAutoIgnoreKeywords
import com.example.snapledger.data.parseRecurringBills
import com.example.snapledger.data.parseStringList
import com.example.snapledger.data.serializeRecurringBills
import com.example.snapledger.data.serializeStringList
import com.example.snapledger.domain.BannerOverlayZone
import com.example.snapledger.domain.BillDeduplicator
import com.example.snapledger.domain.BillListRow
import com.example.snapledger.domain.BillPipeline
import com.example.snapledger.domain.LiveScreenBillParser
import com.example.snapledger.domain.LocalOcrEngine
import com.example.snapledger.domain.LocalRegexParser
import com.example.snapledger.domain.OcrPositionedLine
import com.example.snapledger.domain.RecurringBillRunner
import com.example.snapledger.domain.UpsertAction
import com.example.snapledger.domain.UpsertResult
import com.example.snapledger.domain.buildBillTimelineRows
import com.example.snapledger.domain.computeHomeExpenseSeries
import com.example.snapledger.domain.computeHomeMonthRange
import com.example.snapledger.domain.computePeriodExpenseSummary
import com.example.snapledger.ui.computeDonutVisualSweeps
import com.example.snapledger.ui.computeSafeSliceGeometry
import com.example.snapledger.ui.filterBillsForSearch
import com.example.snapledger.ui.shouldAppendSummaryToNote
import kotlin.math.PI
import kotlin.math.asin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerCoreTest {

    @Test
    fun regexParserExtractsWeChatAndFiltersChat() {
        val bill = LocalRegexParser.parseNotification(
            text = "微信支付：支付成功，向瑞幸咖啡付款 ¥19.90",
            sourceApp = "com.tencent.mm",
            occurredAt = 1_700_000_000_000L,
            ruleLookup = { null }
        )
        assertNotNull(bill)
        assertEquals(BillType.EXPENSE, bill!!.type)
        assertEquals(1990L, bill.amountCent)
        assertEquals("瑞幸咖啡", bill.merchant)
        assertEquals("饮料", bill.category)
        assertEquals("微信支付", bill.payMethod)

        val chat = LocalRegexParser.parseNotification(
            text = "张三：晚上 19.90 一起吃饭吗",
            sourceApp = "com.tencent.mm",
            occurredAt = 1_700_000_000_000L,
            ruleLookup = { null }
        )
        assertNull(chat)
    }

    @Test
    fun regexParserHandlesRefundAndMemoryRule() {
        val refund = LocalRegexParser.parseNotification(
            text = "支付宝：退款成功，退回人民币 88.50 元",
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_700_000_000_000L,
            ruleLookup = { null }
        )
        assertNotNull(refund)
        assertEquals(BillType.REFUND, refund!!.type)
        assertEquals(8850L, refund.amountCent)

        val remembered = LocalRegexParser.parseNotification(
            text = "微信支付：向楼下小卖部付款 ¥12.00",
            sourceApp = "com.tencent.mm",
            occurredAt = 1_700_000_000_000L,
            ruleLookup = { if (it == "楼下小卖部") "购物" else null }
        )
        assertEquals("购物", remembered!!.category)
    }

    @Test
    fun screenshotFilterRejectsNonBillText() {
        assertFalse(LocalRegexParser.looksLikeBillText("今天天气真好，走了 10.50 公里", fromScreenshot = true))
        assertTrue(LocalRegexParser.looksLikeBillText("支付成功 实付款 ¥28.00 美团外卖", fromScreenshot = true))

        // Real WeChat bill detail screenshot format (no ¥ symbol, negative signed amount, 商户全称)
        val wechatShot = """
            01:55
            全部账单
            瑞幸咖啡
            -19.90
            当前状态  支付成功
            支付时间  2026年12月19日 21:47:12
            商户全称  瑞幸咖啡（中国）有限公司
            收单机构  财付通支付科技有限公司
            支付方式  零钱
            交易单号  420000238920261219123456
            商户单号  LK20261219123456
        """.trimIndent()
        assertTrue(LocalRegexParser.looksLikeBillText(wechatShot, fromScreenshot = true))
        val parsedWechat = LocalRegexParser.parseFallbackDraft(
            text = wechatShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_700_000_000_000L,
            ruleLookup = { null }
        )
        assertNotNull(parsedWechat)
        assertEquals(1990L, parsedWechat!!.amountCent)
        assertEquals("瑞幸咖啡", parsedWechat.merchant)
        assertEquals("饮料", parsedWechat.category)
        assertEquals("微信支付", parsedWechat.payMethod)

        // Real Alipay bill detail screenshot format (交易成功 + 付款方式)
        val alipayShot = """
            账单详情
            滴滴出行
            -28.00
            交易成功
            付款方式  花呗
            商品说明  快车-实时单
        """.trimIndent()
        assertTrue(LocalRegexParser.looksLikeBillText(alipayShot, fromScreenshot = true))
        val parsedAlipay = LocalRegexParser.parseFallbackDraft(
            text = alipayShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_700_000_000_000L,
            ruleLookup = { null }
        )
        // Real WeChat 2026 交易详情 screenshots (Cotti Coffee top view + scrolled view with "发起群收款")
        val cottiTopShot = """
            02:03
            库迪咖啡 ♡ 喜欢
            R等3万+人喜欢
            附近门店 >
            小程序 前往小程序 >
            服务 交易详情
            -13.90
            库迪咖啡
            当前状态  支付成功
            支付时间  2026年12月19日 16:04:39
            商品      高山抹茶清爽椰（共1件）
            商户全称  库迪咖啡（深圳）有限公司
            收单机构  易宝支付有限公司
            支付方式  招商银行信用卡(5454)
            交易单号  450000635202612195569522831
            商户单号  202612198000002312885380210603
        """.trimIndent()
        val cottiScrolledShot = """
            02:03
            < 回库迪咖啡
            服务 交易详情
            -13.90
            库迪咖啡
            当前状态  支付成功
            支付时间  2026年12月19日 16:04:39
            商品      高山抹茶清爽椰（共1件）
            商户全称  库迪咖啡（深圳）有限公司
            收单机构  易宝支付有限公司
            支付方式  招商银行信用卡(5454)
            交易单号  450000635202612195569522831
            对订单有疑惑  发起群收款
            在此商户的交易  申请电子凭证
            本服务由财付通提供
        """.trimIndent()

        val bill1 = LocalRegexParser.parseFallbackDraft(
            text = cottiTopShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_703_380_000L,
            ruleLookup = { null }
        )!!
        val bill2 = LocalRegexParser.parseFallbackDraft(
            text = cottiScrolledShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_703_410_000L,
            ruleLookup = { null }
        )!!

        assertEquals("库迪咖啡", bill1.merchant)
        assertEquals("库迪咖啡", bill2.merchant)
        assertEquals(BillType.EXPENSE, bill1.type)
        assertEquals(BillType.EXPENSE, bill2.type)
        assertEquals(1390L, bill1.amountCent)
        assertEquals("高山抹茶清爽椰（共1件）", bill1.summary)
        // Must extract exact payment timestamp (2026-12-19 16:04:39), NOT screenshot time!
        assertTrue(bill1.occurredAt != 1_797_703_380_000L)
        assertEquals(bill1.occurredAt, bill2.occurredAt)

        // Repeat screenshot of the same bill must deduplicate into one single bill
        val deduped = BillDeduplicator.mergeIfDuplicate(bill2, listOf(bill1.copy(id = 99L, isDraft = false)))
        assertNotNull(deduped)
        assertEquals(99L, deduped!!.id)
        assertEquals("库迪咖啡", deduped.merchant)

        // Real Alipay 2026 账单详情 (food & metro)
        val alipayFood = """
            02:15
            < 账单详情 全部账单
            汇潮记(萝岗店)
            -18.00
            交易成功
            支付时间 2026-12-19 17:32:04
            付款方式 花呗 >
            收款方全称 广州市黄埔区萝岗街汇潮一记猪脚饭档
            鲍汁猪脚饭 共1件
        """.trimIndent()
        val parsedFood = LocalRegexParser.parseFallbackDraft(
            text = alipayFood,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_700_000_000_000L,
            ruleLookup = { null }
        )!!
        assertEquals("汇潮记(萝岗店)", parsedFood.merchant)
        assertEquals(1800L, parsedFood.amountCent)
        assertEquals("餐饮", parsedFood.category)
        assertEquals("支付宝-花呗", parsedFood.payMethod)

        val alipayMetro = """
            < 账单详情 全部账单
            扣费解读
            佛山市地铁运营有限公司
            -5.00
            交易成功
            支付时间 2026-12-19 17:15:23
            付款方式 花呗 >
            商品说明 佛山地铁乘车码
            乘车时间 2026-12-19 16:37:02
            账单分类 交通出行 >
        """.trimIndent()
        val parsedMetro = LocalRegexParser.parseFallbackDraft(
            text = alipayMetro,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_700_000_000_000L,
            ruleLookup = { null }
        )!!
        assertEquals("佛山市地铁运营有限公司", parsedMetro.merchant)
        assertEquals(500L, parsedMetro.amountCent)
        assertEquals("交通", parsedMetro.category)
        assertEquals("佛山地铁乘车码", parsedMetro.summary)

        // Real Taobao logistics/order screenshot with "极速退款" badge must remain EXPENSE (not REFUND)
        val taobaoShot = """
            已签收 12-13 13:10
            天猫 闪魔旗舰店 >
            闪魔适用小米18镜头膜  ¥ 21.9
            大促价保 假一赔四 极速退款 x1
            查看全部订单信息
        """.trimIndent()
        val parsedTaobao = LocalRegexParser.parseFallbackDraft(
            text = taobaoShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.taobao.taobao",
            occurredAt = 1_700_000_000_000L,
            ruleLookup = { null }
        )!!
        assertEquals(BillType.EXPENSE, parsedTaobao.type)
        assertEquals(2190L, parsedTaobao.amountCent)
        assertEquals("淘宝账单", parsedTaobao.merchant)
        assertEquals("购物", parsedTaobao.category)

        // Real WeChat standard bill detail (大塱肠粉店, no space before 12:31:40)
        val changfenShot = """
            13:38
            ×  全部账单
            大塱肠粉店
            -15.00
            当前状态  支付成功
            支付时间  2026年12月20日12:31:40
            商品  皮蛋瘦肉粥鸡蛋瘦肉肠
            商户全称  广州市黄埔区大朗肠粉店
            收单机构  随行付支付有限公司
            支付方式  招商银行信用卡(5454)
            交易单号  4500000596202612207367057288
        """.trimIndent()
        val parsedChangfen = LocalRegexParser.parseFallbackDraft(
            text = changfenShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_745_080_000L,
            ruleLookup = { null }
        )!!
        assertEquals("大塱肠粉店", parsedChangfen.merchant)
        assertEquals(1500L, parsedChangfen.amountCent)
        assertEquals("餐饮", parsedChangfen.category)
        assertEquals("皮蛋瘦肉粥鸡蛋瘦肉肠", parsedChangfen.summary)
        assertTrue(parsedChangfen.occurredAt != 1_797_745_080_000L)

        // Real Douyin Mall order screenshot (LOVORK乐沃可披肩)
        val douyinShot = """
            13:38
            <  运输中
            预计后天送达  详情 >
            LOVORK运动户外旗舰店  直播中 >
            【直播】LOVORK乐沃可披肩...  ¥169.00
            灰色-超大款 (140*160cm)  x1
            7天无理由退货 >
            分享商品  再买一单  申请售后
            实付  ¥169.00
            订单编号  6932594420690157386  复制
            服务保障
            运费险 退换货自动理赔  查看 >
        """.trimIndent()
        val parsedDouyin = LocalRegexParser.parseFallbackDraft(
            text = douyinShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.ss.android.ugc.aweme",
            occurredAt = 1_797_745_080_000L,
            ruleLookup = { null }
        )!!
        assertEquals("抖音账单", parsedDouyin.merchant)
        assertEquals(16900L, parsedDouyin.amountCent)
        assertEquals("购物", parsedDouyin.category)
        assertEquals("6932594420690157386", LocalRegexParser.extractTransactionId(douyinShot))

        // Real Pinduoduo 2-line wrapped product title order screenshot (大头星球纯色针织帽)
        val pddShot = """
            13:37
            <  已提前3小时发货
            商家已发货，正在通知中通快递取件
            今天 13:26:41
            大头星球官方旗舰店  官方旗舰  品牌认证 >
            再拼64.91元立享9.5折，仅剩04:37:23  去拼单 >
            品牌  大头星球  大头星球纯色针织  ¥35.09
            帽百搭毛线帽秋冬大头护耳毛...  ×1
            双层防护 更保暖#深灰色,大頭大脸
            7天无理由退货>
            分享商品  联系商家  申请退款
            大促后共优惠¥0.03  实付: ¥35.06 (免运费)
            订单编号:  261220-409343158573992  复制
        """.trimIndent()
        val parsedPdd = LocalRegexParser.parseFallbackDraft(
            text = pddShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.xunmeng.pinduoduo",
            occurredAt = 1_797_745_020_000L,
            ruleLookup = { null }
        )!!
        assertEquals("拼多多账单", parsedPdd.merchant)
        assertEquals(3506L, parsedPdd.amountCent)
        assertEquals("购物", parsedPdd.category)
        assertEquals(BillType.EXPENSE, parsedPdd.type)
        assertEquals("261220-409343158573992", LocalRegexParser.extractTransactionId(pddShot))

        // Real Meituan Waimai McDonald's order screenshot ("合计  已优惠54.1元  ¥34.4")
        // Must unify title to "美团账单" and pick final total 34.40 (skipping ¥39.9, ¥80, ¥2.5, -¥8, 54.1元)
        val meituanMcdShot = """
            19:25
            本单已提前2分钟送达
            感谢您对美团外卖的信任，请节约用餐，美味不浪费。
            更多  致电骑手  联系商家  再来一单
            订单信息
            配送地址  大塱罗南花园-6栋
            商品费用
            麦当劳&麦咖啡(广州黄埔钧恒广场得来速店) >  收藏
            麦辣十翅盒  ¥39.9
            麦辣十翅盒  ¥80
            x1
            打包费  ¥ 2.5
            用户配送费  ¥6 免配送费
            已用1张美团红包  -¥8
            合计  已优惠54.1元  ¥34.4
        """.trimIndent()
        val parsedMeituanMcd = LocalRegexParser.parseFallbackDraft(
            text = meituanMcdShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "ocr",
            occurredAt = 1_797_765_900_000L,
            ruleLookup = { null }
        )!!
        assertEquals("美团账单", parsedMeituanMcd.merchant)
        assertEquals(3440L, parsedMeituanMcd.amountCent)
        assertEquals("餐饮", parsedMeituanMcd.category)
        assertEquals(BillType.EXPENSE, parsedMeituanMcd.type)

        // Real WeChat charging pile screenshot (绿能充锋广州充电桩) where ML Kit Chinese OCR
        // reads bold minus "-3.00" as Chinese "一3.00", includes logo text "绿能充锋",
        // and includes footer button "在此商户的交易"
        val chargingPileShot = """
            13:56
            ×  全部账单
            绿能充锋
            绿能充锋广州充电桩
            一3.00
            当前状态  支付成功
            支付时间  2026年12月20日 12:29:38
            商品  换电充值中心-钱包充值
            商户全称  绿充（广州）科技有限公司
            收单机构  财付通支付科技有限公司
            支付方式  招商银行信用卡(5454)
            交易单号  4500000603202612203765966614
            商户单号  e011021c004f4139b6bb55d8ceee90a3
            商家小程序  S 绿能充锋 >
            账单服务
            对订单有疑惑  发起群收款
            在此商户的交易  申请电子凭证
        """.trimIndent()
        val parsedCharging = LocalRegexParser.parseFallbackDraft(
            text = chargingPileShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_746_160_000L,
            ruleLookup = { null }
        )!!
        assertEquals("绿能充锋广州充电桩", parsedCharging.merchant)
        assertEquals(300L, parsedCharging.amountCent)
        assertEquals(BillType.EXPENSE, parsedCharging.type)
        assertEquals("交通", parsedCharging.category)
        assertEquals("换电充值中心-钱包充值", parsedCharging.summary)
        assertEquals("微信支付", parsedCharging.payMethod)
        assertTrue(parsedCharging.occurredAt != 1_797_746_160_000L)

        // Even if hero zone scrolled completely off-screen, structured fallback must hit 商家小程序/商户全称
        // and NEVER match "在此商户的交易"
        val scrolledOffHeroShot = """
            当前状态  支付成功
            支付时间  2026年12月20日 12:29:38
            商品  换电充值中心-钱包充值
            商户全称  绿充（广州）科技有限公司
            支付方式  招商银行信用卡(5454)
            金额  3.00
            商家小程序  S 绿能充锋 >
            账单服务
            在此商户的交易  申请电子凭证
        """.trimIndent()
        val parsedScrolledOff = LocalRegexParser.parseFallbackDraft(
            text = scrolledOffHeroShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_746_160_000L,
            ruleLookup = { null }
        )!!
        assertEquals("绿能充锋", parsedScrolledOff.merchant)

        // Consecutive screenshot test 1: taking Screenshot #2 of Bill B (-3.00) while Bill A's
        // floating banner ("餐 大塱肠粉店 -¥15.00 / 已自动记账 · 餐饮 · 微信支付 / 换分类 撤销") is still visible at top
        val consecutiveSecondBillShot = """
            98
            餐  大塱肠粉店 -¥15.00  换分类  撤销
            已自动记账 · 餐饮 · 微信支付
            绿能充锋广州充电桩
            -3.00
            当前状态  支付成功
            支付时间  2026年12月20日 12:29:38
            商品  换电充值中心-钱包充值
            商户全称  绿充（广州）科技有限公司
            交易单号  4500000603202612203765966614
            商家小程序  S 绿能充锋 >
            在此商户的交易  申请电子凭证
        """.trimIndent()
        val parsedSecondBill = LocalRegexParser.parseFallbackDraft(
            text = consecutiveSecondBillShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_748_190_000L,
            ruleLookup = { null }
        )!!
        assertEquals("绿能充锋广州充电桩", parsedSecondBill.merchant)
        assertEquals(300L, parsedSecondBill.amountCent)
        assertEquals("交通", parsedSecondBill.category)

        // Consecutive screenshot test 2: user's exact polluted repeat screenshot where old banner
        // occluded the hero merchant and included "|换分类 编辑 撤销" — must strip banner text,
        // fall back to "绿能充锋", and NEVER overwrite existing clean "绿能充锋广州充电桩"!
        val repeatOccludedShot = """
            98
            ×  全部账单
            交  |换分类 编辑 撤销  -¥3.00
            已合并记账 · 交通 · 微信支付
            换分类  编辑  撤销
            -3.00
            当前状态  支付成功
            支付时间  2026年12月20日 12:29:38
            商品  换电充值中心-钱包充值
            商户全称  绿充（广州）科技有限公司
            交易单号  4500000603202612203765966614
            商家小程序  S 绿能充锋 >
            在此商户的交易  申请电子凭证
        """.trimIndent()
        val parsedRepeatOccluded = LocalRegexParser.parseFallbackDraft(
            text = repeatOccludedShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_748_195_000L,
            ruleLookup = { null }
        )!!
        assertEquals("绿能充锋", parsedRepeatOccluded.merchant)
        val preserved = BillDeduplicator.mergeIfDuplicate(
            incoming = parsedRepeatOccluded.copy(isDraft = false),
            recentCandidates = listOf(parsedCharging.copy(id = 202L, isDraft = false))
        )!!
        assertEquals("绿能充锋广州充电桩", preserved.merchant)
        assertEquals("交通", preserved.category)
    }

    @Test
    fun deduplicatorMergesCrossSourceAndKeepsSameSource() {
        val bankNotif = Bill(
            id = 1L,
            type = BillType.EXPENSE,
            amountCent = 2800L,
            merchant = "招商银行",
            category = "其他",
            payMethod = "招商银行",
            source = BillSource.NOTIFICATION,
            sourceApp = "com.android.mms",
            occurredAt = 100_000L
        )
        val meituanShot = Bill(
            type = BillType.EXPENSE,
            amountCent = 2800L,
            merchant = "张亮麻辣烫",
            summary = "午餐套餐",
            category = "餐饮",
            payMethod = "微信支付",
            source = BillSource.SCREENSHOT,
            sourceApp = "ocr",
            occurredAt = 115_000L
        )
        val merged = BillDeduplicator.mergeIfDuplicate(meituanShot, listOf(bankNotif))
        assertNotNull(merged)
        assertEquals("张亮麻辣烫", merged!!.merchant)
        assertEquals("餐饮", merged.category)
        assertEquals("招商银行(微信支付)", merged.payMethod)
        assertEquals(BillSource.SCREENSHOT, merged.source)

        val secondCoffee = bankNotif.copy(id = 0L, occurredAt = 130_000L)
        val sameSourceMerge = BillDeduplicator.mergeIfDuplicate(secondCoffee, listOf(bankNotif))
        assertNull(sameSourceMerge)
    }

    @Test
    fun aiJsonParserHandlesMarkdownFenceAndNonBill() {
        val rawJson = """
            ```json
            {"is_bill": true, "type": "EXPENSE", "amount": 32.5, "merchant": "霸王茶姬", "summary": "伯牙绝弦", "category": "餐饮", "pay_method": "支付宝"}
            ```
        """.trimIndent()
        val bill = OpenAiBillClient.parseAiJson(
            content = rawJson,
            source = BillSource.SCREENSHOT,
            sourceApp = "ocr",
            occurredAt = 1_700_000_000_000L,
            rawText = "ocr",
            ruleLookup = { null }
        )
        assertNotNull(bill)
        assertEquals(3250L, bill!!.amountCent)
        assertEquals("霸王茶姬", bill.merchant)
        assertEquals("餐饮", bill.category)

        val nonBill = OpenAiBillClient.parseAiJson(
            content = """{"is_bill": false}""",
            source = BillSource.SCREENSHOT,
            sourceApp = "ocr",
            occurredAt = 1_700_000_000_000L,
            rawText = "hello",
            ruleLookup = { null }
        )
        assertNull(nonBill)
    }

    @Test
    fun backupCodecRoundTripsJsonAndEscapesCsv() {
        val sample = Bill(
            type = BillType.EXPENSE,
            amountCent = 4500L,
            merchant = "肯德基,万达店",
            summary = "午餐",
            category = "餐饮",
            payMethod = "支付宝",
            source = BillSource.NOTIFICATION,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_700_000_000_000L,
            includeInBudget = false
        )
        val csv = BackupCodec.exportCsv(listOf(sample))
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("\"肯德基,万达店\""))

        val json = BackupCodec.exportJson(listOf(sample), mapOf("肯德基,万达店" to "餐饮"))
        val (restoredBills, restoredRules) = BackupCodec.parseJson(json)
        assertEquals(1, restoredBills.size)
        assertEquals(4500L, restoredBills[0].amountCent)
        assertFalse(restoredBills[0].includeInBudget)
        assertEquals("餐饮", restoredRules["肯德基,万达店"])
    }

    @Test
    fun donutVisualSweepsAndGeometryNeverOverlapOnExtremeRatios() {
        val cases = listOf(
            listOf(1500f / 1578.80f, 41.80f / 1578.80f, 37.00f / 1578.80f), // 95% / 2.6% / 2.3%
            listOf(0.97f, 0.015f, 0.015f),                                   // 97% / 1.5% / 1.5%
            listOf(0.995f, 0.001f, 0.001f, 0.001f, 0.001f, 0.001f)           // 99.5% + 5 tiny slices
        )
        val innerR = 42f
        val outerR = 64f
        val desiredCornerR = 3.0f
        val desiredHalfGap = 1.2f

        for (ratios in cases) {
            val sweeps = computeDonutVisualSweeps(ratios, minSweepDeg = 10f)
            assertEquals(ratios.size, sweeps.size)
            assertEquals(360f, sweeps.sum(), 0.01f)
            for (sweep in sweeps) {
                assertTrue("Each slice should be >= 10°", sweep >= 9.99f)
                val geom = computeSafeSliceGeometry(
                    innerR = innerR,
                    outerR = outerR,
                    rawSweep = sweep,
                    desiredCornerR = desiredCornerR,
                    desiredHalfGapPx = desiredHalfGap
                )
                assertTrue("Inner sweep must remain a real arc", geom.innerSweep > 1.0f)
                assertTrue("Outer sweep must remain a real arc", geom.outerSweep > 1.0f)
                val visualInnerFootprintDeg =
                    geom.innerSweep + 2f * (asin((geom.cornerR / geom.pathInnerR).toDouble()) * 180.0 / PI).toFloat()
                assertTrue(
                    "Visual inner footprint ($visualInnerFootprintDeg°) must stay strictly inside rawSweep ($sweep°)",
                    visualInnerFootprintDeg < sweep - 1.5f
                )
            }
        }
    }

    @Test
    fun recurringBillIncomeSerializationRoundTrips() {
        val rules = listOf(
            RecurringBill(
                id = 1L,
                title = "每月工资",
                amountCent = 1_200_000L,
                category = "工资",
                type = BillType.INCOME,
                dayOfMonth = 31,
                payMethod = "自动入账",
                enabled = true,
                note = "税后月薪",
                includeInBudget = true,
                cycle = RecurringCycle.MONTHLY,
                startDate = "2026-12-20",
                endMode = RecurringEndMode.NEVER
            ),
            RecurringBill(
                id = 2L,
                title = "通勤地铁",
                amountCent = 800L,
                category = "交通",
                type = BillType.EXPENSE,
                dayOfMonth = 10,
                payMethod = "",
                enabled = true,
                note = "工作日通勤",
                includeInBudget = false,
                cycle = RecurringCycle.DAILY,
                dailyMode = DailySubMode.WEEKDAYS,
                dayOfWeek = 3,
                startDate = "2026-12-18",
                endMode = RecurringEndMode.ON_DATE,
                endDate = "2027-03-31",
                lastAppliedDate = "2026-12-18"
            )
        )
        val restored = parseRecurringBills(serializeRecurringBills(rules))
        assertEquals(2, restored.size)
        assertEquals(BillType.INCOME, restored[0].type)
        assertEquals("税后月薪", restored[0].displayTitle())
        assertEquals("工资", restored[0].category)
        assertEquals(1_200_000L, restored[0].amountCent)
        assertEquals(31, restored[0].dayOfMonth)
        assertEquals("2026-12-20", restored[0].startDate)
        assertEquals(RecurringEndMode.NEVER, restored[0].endMode)

        assertEquals(BillType.EXPENSE, restored[1].type)
        assertEquals(false, restored[1].includeInBudget)
        assertEquals(RecurringCycle.DAILY, restored[1].cycle)
        assertEquals(DailySubMode.WEEKDAYS, restored[1].dailyMode)
        assertEquals(RecurringEndMode.ON_DATE, restored[1].endMode)
        assertEquals("2027-03-31", restored[1].endDate)
        assertEquals("2026-12-18", restored[1].lastAppliedDate)
    }

    @Test
    fun recurringScheduleRespectsStartDateEndModeAndAllCycles() {
        // 1. User scenario: creating "每月 10 号付房租" on Dec 20 (startDate = 2026-12-20)
        // MUST NOT backfill Dec 10 of the current month; waits until 2027-01-10.
        val rentRule = RecurringBill(
            id = 10L,
            title = "每月房租",
            amountCent = 250_000L,
            category = "住房",
            type = BillType.EXPENSE,
            dayOfMonth = 10,
            enabled = true,
            note = "房租",
            includeInBudget = false,
            cycle = RecurringCycle.MONTHLY,
            startDate = "2026-12-20",
            endMode = RecurringEndMode.NEVER
        )
        assertEquals(
            emptyList<java.time.LocalDate>(),
            com.example.snapledger.domain.RecurringBillRunner.computeDueDates(
                rentRule,
                java.time.LocalDate.of(2026, 12, 20)
            )
        )
        assertEquals(
            emptyList<java.time.LocalDate>(),
            com.example.snapledger.domain.RecurringBillRunner.computeDueDates(
                rentRule,
                java.time.LocalDate.of(2026, 12, 31)
            )
        )
        assertEquals(
            listOf(java.time.LocalDate.of(2027, 1, 10)),
            com.example.snapledger.domain.RecurringBillRunner.computeDueDates(
                rentRule,
                java.time.LocalDate.of(2027, 1, 12)
            )
        )

        // If user explicitly picked an earlier startDate (2026-12-01), Dec 10 IS due
        val explicitEarlierRent = rentRule.copy(startDate = "2026-12-01")
        assertEquals(
            listOf(java.time.LocalDate.of(2026, 12, 10)),
            com.example.snapledger.domain.RecurringBillRunner.computeDueDates(
                explicitEarlierRent,
                java.time.LocalDate.of(2026, 12, 20)
            )
        )

        // 2. Monthly 31st clamps cleanly to Feb 28 (non-leap) and Apr 30
        val monthEndRule = rentRule.copy(dayOfMonth = 31, startDate = "2027-02-01")
        assertEquals(
            listOf(
                java.time.LocalDate.of(2027, 2, 28),
                java.time.LocalDate.of(2027, 3, 31),
                java.time.LocalDate.of(2027, 4, 30)
            ),
            com.example.snapledger.domain.RecurringBillRunner.computeDueDates(
                monthEndRule,
                java.time.LocalDate.of(2027, 4, 30)
            )
        )

        // 3. Daily WEEKDAYS skips Saturday (2026-12-19) & Sunday (2026-12-20)
        val weekdayRule = RecurringBill(
            id = 11L,
            title = "早餐",
            amountCent = 1000L,
            category = "餐饮",
            cycle = RecurringCycle.DAILY,
            dailyMode = DailySubMode.WEEKDAYS,
            startDate = "2026-12-18", // Friday
            endMode = RecurringEndMode.ON_DATE,
            endDate = "2026-12-22"    // Tuesday
        )
        assertEquals(
            listOf(
                java.time.LocalDate.of(2026, 12, 18), // Fri
                java.time.LocalDate.of(2026, 12, 21), // Mon
                java.time.LocalDate.of(2026, 12, 22)  // Tue (clamped by endDate even though today is Fri Dec 25)
            ),
            com.example.snapledger.domain.RecurringBillRunner.computeDueDates(
                weekdayRule,
                java.time.LocalDate.of(2026, 12, 25)
            )
        )

        // 4. Weekly rule (Wednesday = 3) with ON_DATE end boundary
        val weeklyRule = RecurringBill(
            id = 12L,
            title = "羽毛球场地",
            amountCent = 6000L,
            category = "娱乐",
            cycle = RecurringCycle.WEEKLY,
            dayOfWeek = 3, // Wednesday
            startDate = "2026-12-20", // Sunday
            endMode = RecurringEndMode.ON_DATE,
            endDate = "2027-01-05"
        )
        assertEquals(
            listOf(
                java.time.LocalDate.of(2026, 12, 23),
                java.time.LocalDate.of(2026, 12, 30)
            ),
            com.example.snapledger.domain.RecurringBillRunner.computeDueDates(
                weeklyRule,
                java.time.LocalDate.of(2027, 1, 15)
            )
        )
    }

    @Test
    fun alipayPaymentCodeResultWithPromoCardsExtractsMerchant() {
        val variants = listOf(
            // 金额 ¥ 与数字拆成两个节点，商户行与金额同节点
            """
                完成
                支付成功
                ¥
                15.00
                广州市勇创饮食管理有限公司 ¥15.00
                交易方式
                花呗
                支付有礼
                8元
                漫花抽纸优惠券
                分期生活
                满11.9元可用
                免费领
                20岁+工资到账就花光?
                蚂蚁保
                可领3.3万元已算好
                去看看
                2元
                闪购支付红包
                淘宝闪购
                可叠加使用
                完成
            """.trimIndent(),
            // 金额整体一个节点，商户与右侧金额分开
            """
                支付成功
                ¥15.00
                广州市勇创饮食管理有限公司
                ¥15.00
                交易方式
                花呗
                支付有礼
                蚂蚁保
                淘宝闪购
                借钱
                完成
            """.trimIndent()
        )
        for (screen in variants) {
            assertTrue(LiveScreenBillParser.isLivePaymentResultScreen(screen))
            val bill = LiveScreenBillParser.parseLiveScreenBill(
                text = screen,
                sourceApp = "com.eg.android.AlipayGphone",
                occurredAt = 1_797_706_050_000L,
                ruleLookup = { null }
            )
            assertNotNull(bill)
            assertEquals(1500L, bill!!.amountCent)
            assertEquals("广州市勇创饮食管理有限公司", bill.merchant)
            assertEquals(BillType.EXPENSE, bill.type)
            assertEquals("支付宝-花呗", bill.payMethod)
        }
    }

    @Test
    fun alipayFundingSourceIsAppendedToPayMethod() {
        val alipay = "com.eg.android.AlipayGphone"
        fun pm(text: String) = LocalRegexParser.detectPayMethod(text, alipay)
        assertEquals("支付宝-花呗", pm("支付成功\n交易方式\n花呗"))
        assertEquals("支付宝-余额", pm("付款方式  账户余额"))
        assertEquals("支付宝-余额宝", pm("付款方式\n余额宝 >"))
        assertEquals("支付宝-招商银行储蓄卡", pm("付款方式\n招商银行储蓄卡(1234)"))
        assertEquals("支付宝-建设银行储蓄卡", pm("交易方式 建设银行借记卡（尾号5678）"))
        assertEquals("支付宝-广发银行信用卡", pm("付款方式\n广发银行信用卡(8888)"))
        // 没有标签行，广告里的“花呗”不算
        assertEquals("支付宝", pm("支付成功\n¥15.00\n花呗分期免息"))
        // 微信不受影响
        assertEquals("微信支付", LocalRegexParser.detectPayMethod("支付方式 零钱", "com.tencent.mm"))

        // 通用商户名判定与合并
        assertTrue(LocalRegexParser.isGenericPaymentTitle("支付宝", "支付宝-花呗"))
        assertTrue(LocalRegexParser.isGenericPaymentTitle("支付宝-花呗"))
        assertEquals("支付宝-花呗", BillDeduplicator.mergePayMethod("支付宝", "支付宝-花呗"))
        assertEquals("支付宝", LocalRegexParser.payChannelOf("支付宝-花呗"))
    }

    @Test
    fun livePaymentScreenRecognizesWeChatTransferAndAlipayAndRejectsChat() {
        // 1. User's exact WeChat P2P Transfer result screen (Image 2), including split-line ¥ + 0.01
        val wechatTransferScreen = """
            02:47
            支付成功
            待青山入我怀确认收款
            ¥
            0.01
            完成
        """.trimIndent()
        assertTrue(LiveScreenBillParser.isLivePaymentResultScreen(wechatTransferScreen))
        val transferBill = LiveScreenBillParser.parseLiveScreenBill(
            text = wechatTransferScreen,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_706_020_000L,
            ruleLookup = { null }
        )
        assertNotNull(transferBill)
        assertEquals(BillType.EXPENSE, transferBill!!.type)
        assertEquals(1L, transferBill.amountCent)
        assertEquals("微信转账", transferBill.merchant)
        assertEquals("微信支付转账", transferBill.summary)
        assertEquals("微信支付", transferBill.payMethod)
        assertEquals(BillSource.ACCESSIBILITY, transferBill.source)

        // 2. Alipay foreground payment result screen with "18.00元"
        val alipayResultScreen = """
            付款成功
            瑞幸咖啡(萝岗店)
            18.00元
            付款方式  花呗
            完成
        """.trimIndent()
        assertTrue(LiveScreenBillParser.isLivePaymentResultScreen(alipayResultScreen))
        val alipayBill = LiveScreenBillParser.parseLiveScreenBill(
            text = alipayResultScreen,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_797_706_050_000L,
            ruleLookup = { null }
        )
        assertNotNull(alipayBill)
        assertEquals(1800L, alipayBill!!.amountCent)
        assertEquals("瑞幸咖啡(萝岗店)", alipayBill.merchant)
        assertEquals("饮料", alipayBill.category)
        assertEquals("支付宝-花呗", alipayBill.payMethod)

        // 3. WeChat Chat screen (Image 1) must NEVER trigger false auto-billing
        val wechatChatScreen = """
            02:47
            ¥0.01
            你发起了一笔转账
            转账
            相册  拍摄  视频通话  位置
            红包  礼物  转账  收藏
        """.trimIndent()
        assertFalse(LiveScreenBillParser.isLivePaymentResultScreen(wechatChatScreen))

        // 4. Password prompt & payment-code page arm cashier watcher without recording prematurely
        val passwordPrompt = """
            请输入支付密码
            微信支付
            ¥ 19.90
        """.trimIndent()
        assertTrue(LiveScreenBillParser.hasCashierTriggerHint(passwordPrompt))
        assertFalse(LiveScreenBillParser.isLivePaymentResultScreen(passwordPrompt))
        assertTrue(LiveScreenBillParser.hasCashierTriggerHint("向商家付款\n花呗"))
        assertFalse(LiveScreenBillParser.isLivePaymentResultScreen("向商家付款\n支付成功\n¥15.00"))

        // 5. Multi-item bill list must be rejected
        val billHistoryList = """
            全部账单
            -19.90
            瑞幸咖啡
            -28.00
            滴滴出行
            -13.90
            库迪咖啡
        """.trimIndent()
        assertFalse(LiveScreenBillParser.isLivePaymentResultScreen(billHistoryList))

        // 6. Cross-source deduplication: Accessibility capture + manual screenshot 5s later -> 1 bill
        val manualScreenshotFallback = LocalRegexParser.parseFallbackDraft(
            text = "支付成功\n待青山入我怀确认收款\n¥ 0.01\n完成",
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_706_025_000L,
            ruleLookup = { null }
        )!!
        val merged = BillDeduplicator.mergeIfDuplicate(
            incoming = manualScreenshotFallback,
            recentCandidates = listOf(transferBill.copy(id = 101L))
        )
        assertNotNull(merged)
        assertEquals(101L, merged!!.id)
        assertEquals("微信转账", merged.merchant)

        // 7. WeChat Mini-Program Desc-only payment success screen with 原价/优惠 noise
        val miniAppDescSuccess = """
            关闭
            支付成功
            绿能充锋
            原价 ￥3.50
            优惠 ￥0.50
            ￥3.00
            返回商家
        """.trimIndent()
        val miniBill = LiveScreenBillParser.parseLiveScreenBill(
            text = miniAppDescSuccess,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_750_000_000L,
            ruleLookup = { null }
        )
        assertNotNull(miniBill)
        assertEquals(300L, miniBill!!.amountCent)
        assertEquals("绿能充锋", miniBill.merchant)
        assertEquals("交通", miniBill.category)

        // 8. WeChat P2P Transfer Pending WITHOUT "支付成功" headline
        val transferNoHeadline = """
            待张三确认收款
            ￥25.00
            1天内未确认，将退还给对方
        """.trimIndent()
        val pendingBill = LiveScreenBillParser.parseLiveScreenBill(
            text = transferNoHeadline,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_750_010_000L,
            ruleLookup = { null }
        )
        assertNotNull(pendingBill)
        assertEquals(2500L, pendingBill!!.amountCent)
        assertEquals("微信转账", pendingBill.merchant)

        // 9. WeChat Red Packet Received -> INCOME
        val redPacketScreen = """
            小李的红包
            恭喜发财，大吉大利
            8.88元
            已存入零钱，可直接消费
        """.trimIndent()
        val rpBill = LiveScreenBillParser.parseLiveScreenBill(
            text = redPacketScreen,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_750_020_000L,
            ruleLookup = { null }
        )
        assertNotNull(rpBill)
        assertEquals(BillType.INCOME, rpBill!!.type)
        assertEquals(888L, rpBill.amountCent)
        assertEquals("微信红包", rpBill.merchant)

        // 10. Single WeChat QR Transfer Bill Detail page opened directly via Accessibility (no screenshot)
        assertFalse(LiveScreenBillParser.isSingleBillDetailScreen(billHistoryList))
        val qrTransferDetail = """
            全部账单
            扫二维码付款-给大塱肠粉店
            -15.00
            当前状态  支付成功
            转账时间  2026年12月20日 12:31:40
            支付方式  零钱
            转账单号  1000050001202612200012345678
        """.trimIndent()
        assertTrue(LiveScreenBillParser.isSingleBillDetailScreen(qrTransferDetail))
        val detailBill = LiveScreenBillParser.parseAccessibilityBillDetail(
            text = qrTransferDetail,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_750_030_000L,
            ruleLookup = { null }
        )
        assertNotNull(detailBill)
        assertEquals(1500L, detailBill!!.amountCent)
        assertEquals("扫二维码付款-给大塱肠粉店", detailBill.merchant)
        assertEquals("餐饮", detailBill.category)
        assertEquals("1000050001202612200012345678", LocalRegexParser.extractTransactionId(qrTransferDetail))

        // 11. Alipay new bare-number "支付成功" page (merchant sits BELOW bare "4.83")
        val alipayNewBarePaySuccess = """
            支付成功
            4.83
            佛山市南海区仙溪村麻辣烫店
            付款方式  花呗
            完成
        """.trimIndent()
        val alipayNewBill = LiveScreenBillParser.parseLiveScreenBill(
            text = alipayNewBarePaySuccess,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_797_750_040_000L,
            ruleLookup = { null }
        )!!
        assertEquals(483L, alipayNewBill.amountCent)
        assertEquals("佛山市南海区仙溪村麻辣烫店", alipayNewBill.merchant)
        assertEquals("餐饮", alipayNewBill.category)

        // 12. Alipay Accessibility Bill Detail with Text+Desc merged ("-18.00  支出18.00元") & Personal Transfer ("收入50.00元" + "对方账户")
        val alipayA11yDetail = """
            返回  账单详情  全部账单
            汇潮记(萝岗店)
            -18.00  支出18.00元
            交易成功
            支付时间  2026-12-19 17:32:04
            付款方式  花呗
            商品说明  鲍汁猪脚饭
            订单号  2026121922001456781234567890
        """.trimIndent()
        val alipayDetailBill = LiveScreenBillParser.parseAccessibilityBillDetail(
            text = alipayA11yDetail,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_797_750_050_000L,
            ruleLookup = { null }
        )!!
        assertEquals(BillType.EXPENSE, alipayDetailBill.type)
        assertEquals(1800L, alipayDetailBill.amountCent)
        assertEquals("汇潮记(萝岗店)", alipayDetailBill.merchant)
        assertEquals("餐饮", alipayDetailBill.category)

        val alipayTransferIncome = """
            账单详情
            转账收款
            +50.00  收入50.00元
            交易成功
            对方账户  酷到爆 136******39
            转账备注  夜宵AA
            创建时间  2026-12-20 18:10:00
            订单号  2026122020004001110099887766
        """.trimIndent()
        val alipayTransferBill = LiveScreenBillParser.parseAccessibilityBillDetail(
            text = alipayTransferIncome,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_797_750_060_000L,
            ruleLookup = { null }
        )!!
        assertEquals(BillType.INCOME, alipayTransferBill.type)
        assertEquals(5000L, alipayTransferBill.amountCent)
        assertEquals("转账 · 酷到爆", alipayTransferBill.merchant)
    }

    @Test
    fun livePaymentScreenRejectsAlipayHomeDeliveryTrackingAndHistoryDetails() {
        // 1. User's exact Alipay Home screen (Image 2) with "最近消息 / 美团 付款成功 ¥ 15.50 46分钟前"
        val alipayHomeWithRecentMsg = """
            22:59
            扫一扫  收付款  出行  卡包
            花呗  基金  菜鸟  淘票票  手机营业厅
            余额宝  支付宝会员  医疗健康  芝麻信用  更多
            常用  全部 >
            滴滴出行  黄金  蚂蚁保  理财盘友圈  袁记云饺
            最近消息  >
            美团 付款成功 ¥ 15.50  46分钟前
            余额宝 余额宝收益到账啦  1小时前
            为你推荐  闪购  秒杀
            我的快递
            已揽件1  来自中通快递  查看物流详情
            理财  消息  我的
        """.trimIndent()
        assertFalse(LiveScreenBillParser.isLivePaymentResultScreen(alipayHomeWithRecentMsg))
        assertFalse(LiveScreenBillParser.hasPaymentCompletionHint(alipayHomeWithRecentMsg))
        assertNull(
            LiveScreenBillParser.parseLiveScreenBill(
                text = alipayHomeWithRecentMsg,
                sourceApp = "com.eg.android.AlipayGphone",
                occurredAt = 1_797_778_740_000L,
                ruleLookup = { null }
            )
        )

        // 2. Even an isolated recent-message card with relative timestamp must be rejected
        val isolatedMsgCard = """
            最近消息
            美团 付款成功 ¥ 15.50
            46分钟前
        """.trimIndent()
        assertFalse(LiveScreenBillParser.isLivePaymentResultScreen(isolatedMsgCard))
        assertFalse(LiveScreenBillParser.hasPaymentCompletionHint(isolatedMsgCard))

        // 3. Meituan delivery progress / order tracking screen ("看一下外卖到哪") must NEVER trigger
        val meituanDeliveryTracking = """
            22:22
            骑手已接单
            预计送达 22:35
            支付成功
            致电骑手  联系商家  再来一单
            订单信息
            配送地址  大塱罗南花园
            商品费用  ¥15.50
            合计  ¥15.50
        """.trimIndent()
        assertFalse(LiveScreenBillParser.isLivePaymentResultScreen(meituanDeliveryTracking))
        assertFalse(LiveScreenBillParser.hasPaymentCompletionHint(meituanDeliveryTracking))
        assertNull(
            LiveScreenBillParser.parseLiveScreenBill(
                text = meituanDeliveryTracking,
                sourceApp = "com.sankuai.meituan",
                occurredAt = 1_797_776_520_000L,
                ruleLookup = { null }
            )
        )

        // 4. Historical bill detail screen must NOT trigger live payment capture (screenshots still work)
        val alipayBillDetail = """
            账单详情
            美团消费
            -15.50
            交易成功
            支付时间  2026-12-20 22:12:08
            付款方式  花呗
            订单号  202612202200149988776655
        """.trimIndent()
        assertFalse(LiveScreenBillParser.isLivePaymentResultScreen(alipayBillDetail))
        assertFalse(LiveScreenBillParser.hasPaymentCompletionHint(alipayBillDetail))

        // 5. Same live payment result screen after unlocking phone 10 minutes later produces the same signature
        val liveScreenAt2212 = """
            22:12
            付款成功
            美团
            ¥15.50
            付款方式  花呗
            完成
        """.trimIndent()
        val liveScreenAt2222 = """
            22:22
            付款成功
            美团
            ¥15.50
            付款方式  花呗
            完成
        """.trimIndent()
        assertTrue(LiveScreenBillParser.isLivePaymentResultScreen(liveScreenAt2212))
        assertEquals(
            LiveScreenBillParser.extractLiveSignatureKey(liveScreenAt2212, "com.eg.android.AlipayGphone"),
            LiveScreenBillParser.extractLiveSignatureKey(liveScreenAt2222, "com.eg.android.AlipayGphone")
        )

        // 6. Dedicated payment result window whitelist only accepts true payment result activities
        assertTrue(LiveScreenBillParser.isDedicatedPaymentResultWindow("com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoNewUI"))
        assertTrue(LiveScreenBillParser.isDedicatedPaymentResultWindow("com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI"))
        assertFalse(LiveScreenBillParser.isDedicatedPaymentResultWindow("com.eg.android.AlipayGphone.AlipayLogin"))
        assertFalse(LiveScreenBillParser.isDedicatedPaymentResultWindow("com.tencent.mm.ui.LauncherUI"))
        assertFalse(LiveScreenBillParser.isDedicatedPaymentResultWindow("com.xunmeng.pinduoduo.ui.activity.HomeActivity"))

        // 7. WeChat PDD receipt OCR noise ("I服务 。交易详情") must NOT become title; must extract "拼多多"
        val pddWechatReceiptWithOcrNoise = """
            22:02
            拼多多  喜欢
            等548万+人喜欢
            小程序  拼着买才便宜 >
            I服务 。交易详情
            -5.44
            拼多多
            当前状态  支付成功
            支付时间  2026年12月22日 20:19:52
            商品  商户单号
            XP1526122220100671833876000340
            收单机构  财付通支付科技有限公司
            支付方式  招商银行信用卡(5454)
            交易单号  4500000633202612224436752524
            商户单号  XP1526122220100671833876000340
        """.trimIndent()
        val pddReceiptBill = LocalRegexParser.parseFallbackDraft(
            text = pddWechatReceiptWithOcrNoise,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_948_150_000L,
            ruleLookup = { null }
        )
        assertNotNull(pddReceiptBill)
        assertEquals("拼多多", pddReceiptBill!!.merchant)
        assertEquals(544L, pddReceiptBill.amountCent)
        assertEquals("购物", pddReceiptBill.category)
        assertTrue(pddReceiptBill.summary.isBlank() || !pddReceiptBill.summary.startsWith("商户单号"))

        // 8. Meituan live payment success sheet with bottom promo cards ("1次奶茶免单", "今日下单奖励", "10元 第13次消费奖励")
        // MUST still be recognized as live payment with exact paid amount 2526 cents (never blocked or fooled by 10元!)
        val meituanSuccessWithPromos = """
            18:33
            支付成功 ¥25.26
            支付方式  支付宝
            您已达标(15/15)次  02:59
            1次奶茶免单
            月付新人开通礼·12元奶茶券(立即到账)
            今日下单奖励
            10元  第13次消费奖励
            限时无门槛券，月付新客专属  去领取
            完成
        """.trimIndent()
        assertTrue(LiveScreenBillParser.isLivePaymentResultScreen(meituanSuccessWithPromos))
        val meituanPromoBill = LiveScreenBillParser.parseLiveScreenBill(
            text = meituanSuccessWithPromos,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_797_948_200_000L,
            ruleLookup = { null }
        )
        assertNotNull(meituanPromoBill)
        assertEquals(2526L, meituanPromoBill!!.amountCent)

        // 9. Self-banner updated status ("已改为「餐饮」"), promo notifications, garbled lines, and code-only summary are filtered
        val withUpdatedBanner = "已改为「餐饮」· 下次同商户自动归类\n" + pddWechatReceiptWithOcrNoise
        assertFalse(LocalRegexParser.stripSelfBannerLines(withUpdatedBanner).contains("已改为「餐饮」"))

        val yuebaoPromo = "余额宝 收益到账啦 ¥1.23"
        assertFalse(LiveScreenBillParser.isLivePaymentResultScreen(yuebaoPromo))
        val creditPromo = "花呗 额度提升 ¥5000.00"
        assertFalse(LiveScreenBillParser.isLivePaymentResultScreen(creditPromo))

        assertNull(LocalRegexParser.extractProductSummary("商品说明  暂无备注"))
        assertNull(LocalRegexParser.extractProductSummary("商品  XP1526122220100671833876000340"))
        assertNull(
            LocalRegexParser.parseFallbackDraft(
                text = "当前状态  支付成功\n@#!$%&\n等548万+人喜欢\nXP1526122220100671833876000340\n5G\n-9.90\n支付时间  2026年12月22日 21:00:00",
                source = BillSource.SCREENSHOT,
                sourceApp = "com.tencent.mm",
                occurredAt = 1_797_948_300_000L,
                ruleLookup = { null }
            )!!.merchant.takeIf { it.contains("喜欢") || it.contains("XP1526") || it == "5G" || it.contains("#!") }
        )
    }

    @Test
    fun billSearchMatchesCategoryNoteMerchantAndAmount() {
        val sampleBills = listOf(
            Bill(
                id = 1L,
                type = BillType.EXPENSE,
                amountCent = 1550L,
                merchant = "美团",
                summary = "冰鲜柠檬水",
                category = "餐饮",
                occurredAt = 1000L
            ),
            Bill(
                id = 2L,
                type = BillType.EXPENSE,
                amountCent = 150000L,
                merchant = "自如",
                summary = "12月房租",
                category = "住房",
                occurredAt = 2000L
            ),
            Bill(
                id = 3L,
                type = BillType.INCOME,
                amountCent = 88000L,
                merchant = "公司",
                summary = "项目奖金",
                category = "奖金",
                occurredAt = 3000L
            )
        )
        // Blank query returns all bills sorted newest first
        assertEquals(listOf(3L, 2L, 1L), filterBillsForSearch(sampleBills, "  ").map { it.id })
        // Category
        assertEquals(listOf(1L), filterBillsForSearch(sampleBills, "餐饮").map { it.id })
        // Note (summary)
        assertEquals(listOf(1L), filterBillsForSearch(sampleBills, "柠檬水").map { it.id })
        // Merchant
        assertEquals(listOf(2L), filterBillsForSearch(sampleBills, "自如").map { it.id })
        // Amount (with ¥ symbol, comma, and decimal)
        assertEquals(listOf(1L), filterBillsForSearch(sampleBills, "¥15.50").map { it.id })
        assertEquals(listOf(2L), filterBillsForSearch(sampleBills, "1,500").map { it.id })
        // Multi-token AND search
        assertEquals(listOf(3L), filterBillsForSearch(sampleBills, "奖金 880").map { it.id })
        assertTrue(filterBillsForSearch(sampleBills, "餐饮 房租").isEmpty())
    }

    @Test
    fun autoIgnoreKeywordsSkipAntFortuneAutoInvestWithoutBlockingNormalYuebaoSpending() {
        val defaults = defaultAutoIgnoreKeywords()

        // 1. Default 2 keywords cover Huabei repayment and Yu'e Bao transfer-in (蚂蚁财富 removed)
        assertEquals(listOf("花呗还款", "余额宝转入"), defaults)
        assertEquals(
            "花呗还款",
            LocalRegexParser.matchIgnoreKeyword("支付宝：花呗还款成功，金额 1280.00元", defaults)
        )
        assertEquals(
            "余额宝转入",
            LocalRegexParser.matchIgnoreKeyword("支付宝：余额宝转入 500.00元 成功", defaults)
        )

        // 2. Custom keyword list (e.g. user manually adds 蚂蚁财富) still filters Ant Fortune bill details
        val customWithAnt = listOf("蚂蚁财富", "花呗还款", "余额宝转入")
        val antFortuneBill = """
            账单详情  全部账单
            蚂蚁财富-蚂蚁（杭州）基金销售有限公司
            50.00
            付款成功,基金份额确认中
            创建时间  2026-12-22 10:39:12
            付款方式  余额宝 >
            服务详情  蚂蚁财富-大成标普500等权重指数(Q... 查看详情 >
            账单分类  投资理财 >
        """.trimIndent()
        assertNotNull(LocalRegexParser.matchIgnoreKeyword(antFortuneBill, customWithAnt, enabled = true))
        assertNull(LocalRegexParser.matchIgnoreKeyword(antFortuneBill, customWithAnt, enabled = false))
        assertNull(LocalRegexParser.matchIgnoreKeyword(antFortuneBill, defaults, enabled = true))

        // 3. Normal daily consumption paid via 余额宝 MUST NOT be ignored!
        val normalYuebaoCoffee = """
            账单详情  全部账单
            瑞幸咖啡(萝岗店)
            -15.00
            交易成功
            创建时间  2026-12-22 09:15:00
            付款方式  余额宝 >
            账单分类  餐饮美食 >
        """.trimIndent()
        assertNull(LocalRegexParser.matchIgnoreKeyword(normalYuebaoCoffee, defaults))
        assertNull(LocalRegexParser.matchIgnoreKeyword("支付宝：你通过余额宝向大塱肠粉店付款15.00元", defaults))

        // 4. String list JSON serialization distinguishes null (defaults) vs "[]" (user cleared all)
        assertEquals(defaults, parseStringList(null, defaults))
        assertEquals(emptyList<String>(), parseStringList("[]", defaults))
        val custom = listOf("蚂蚁财富", "标普500", "定投")
        assertEquals(custom, parseStringList(serializeStringList(custom), defaults))
    }

    @Test
    fun customCategoriesAndMerchantRuleMatchingWork() {
        // Normalization trims, deduplicates, caps length, and falls back when empty
        assertEquals(
            DEFAULT_CATEGORIES,
            normalizeCategoryList(listOf(" ", ""), DEFAULT_CATEGORIES)
        )
        assertEquals(
            listOf("宠物", "健身", "奶茶"),
            normalizeCategoryList(listOf(" 宠物 ", "宠物", "健身", "奶茶"), DEFAULT_CATEGORIES)
        )
        assertEquals(
            INCOME_CATEGORIES,
            normalizeCategoryList(emptyList(), INCOME_CATEGORIES)
        )

        // Merchant rule matching: exact match wins, otherwise longest substring wins (case-insensitive)
        val rules = listOf(
            MerchantRule("茶", "餐饮", 1L),
            MerchantRule("茶百道", "奶茶", 2L),
            MerchantRule("瑞幸", "咖啡", 3L),
            MerchantRule("luckin", "咖啡", 4L),
            MerchantRule("猫粮", "宠物", 5L)
        )
        assertEquals("奶茶", matchMerchantRule("茶百道(萝岗万达店)", rules))
        assertEquals("咖啡", matchMerchantRule("瑞幸咖啡（深圳）有限公司", rules))
        assertEquals("咖啡", matchMerchantRule("LUCKIN COFFEE", rules))
        assertEquals("宠物", matchMerchantRule("皇家猫粮官方旗舰店", rules))
        assertNull(matchMerchantRule("中国电信", rules))

        // OpenAiBillClient accepts custom category in allowedCategories
        val aiBill = OpenAiBillClient.parseAiJson(
            content = """{"is_bill": true, "type": "EXPENSE", "amount": 28.0, "merchant": "猫舍", "summary": "猫粮", "category": "宠物", "pay_method": "微信支付"}""",
            source = BillSource.SCREENSHOT,
            sourceApp = "ocr",
            occurredAt = 1_700_000_000_000L,
            rawText = "猫粮",
            ruleLookup = { null },
            allowedCategories = DEFAULT_CATEGORIES + "宠物"
        )
        assertNotNull(aiBill)
        assertEquals("宠物", aiBill!!.category)
    }

    @Test
    fun statsAndTimelineDeductRefundsConsistently() {
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        val dayMillis = java.time.LocalDate.of(2026, 12, 20).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val bills = listOf(
            Bill(id = 1L, type = BillType.EXPENSE, amountCent = 20_000L, merchant = "优衣库", category = "购物", occurredAt = dayMillis),
            Bill(id = 2L, type = BillType.REFUND, amountCent = 20_000L, merchant = "优衣库退款", category = "购物", occurredAt = dayMillis + 1000L),
            Bill(id = 3L, type = BillType.EXPENSE, amountCent = 3_500L, merchant = "大塱肠粉店", category = "餐饮", occurredAt = dayMillis + 2000L),
            Bill(id = 4L, type = BillType.REFUND, amountCent = 500L, merchant = "美团退款", category = "餐饮", occurredAt = dayMillis + 3000L),
            Bill(id = 5L, type = BillType.INCOME, amountCent = 100_000L, merchant = "工资", category = "工资", occurredAt = dayMillis + 4000L)
        )

        val summary = computePeriodExpenseSummary(bills, periodMode = 0, zone = zone)
        // Net expense = (200 - 200) + (35 - 5) = 30.00元
        assertEquals(3_000L, summary.totalExpenseCent)
        assertEquals(100_000L, summary.totalIncomeCent)
        // Fully refunded 购物 category should drop out of pie slices; only 餐饮 remains at 100%
        assertEquals(1, summary.stats.size)
        assertEquals("餐饮", summary.stats[0].category)
        assertEquals(3_000L, summary.stats[0].totalCent)
        assertEquals(1.0f, summary.stats[0].ratio, 0.001f)
        // Trend bar for 20日 also reflects net 30.00元
        assertEquals(3_000L, summary.trendBuckets.first { it.label == "20日" }.amountCent)

        // Home timeline daily header also matches net 30.00元
        val dayHeader = buildBillTimelineRows(bills, zone).filterIsInstance<BillListRow.DayHeader>().single()
        assertEquals(3_000L, dayHeader.dayExpenseCent)
    }

    @Test
    fun fullBackupRoundTripsSettingsWithoutLeakingApiKey() {
        val originalSettings = AppSettings(
            apiKey = "sk-secret-do-not-export",
            monthlyBudgetCent = 350_000L,
            expenseCategories = listOf("餐饮", "交通", "宠物"),
            incomeCategories = listOf("工资", "兼职"),
            recurringBills = listOf(
                RecurringBill(
                    id = 9L,
                    title = "房租",
                    amountCent = 220_000L,
                    category = "住房",
                    dayOfMonth = 10,
                    includeInBudget = false,
                    startDate = "2026-12-20"
                )
            ),
            enableAutoIgnore = true,
            autoIgnoreKeywords = listOf("蚂蚁财富", "标普500")
        )
        val json = BackupCodec.exportJson(emptyList(), mapOf("瑞幸" to "餐饮"), originalSettings)
        assertFalse("API key must never be written into backup JSON", json.contains("sk-secret-do-not-export"))

        val base = AppSettings(apiKey = "local-existing-key")
        val restored = BackupCodec.parseFullBackup(json, base)
        assertNotNull(restored.settings)
        assertEquals("local-existing-key", restored.settings!!.apiKey)
        assertEquals(350_000L, restored.settings!!.monthlyBudgetCent)
        assertEquals(listOf("餐饮", "交通", "宠物"), restored.settings!!.expenseCategories)
        assertEquals(listOf("工资", "兼职"), restored.settings!!.incomeCategories)
        assertEquals(listOf("蚂蚁财富", "标普500"), restored.settings!!.autoIgnoreKeywords)
        assertEquals(1, restored.settings!!.recurringBills.size)
        assertFalse(restored.settings!!.recurringBills[0].includeInBudget)

        // Legacy v1 JSON without "settings" returns settings == null cleanly
        val v1Json = BackupCodec.exportJson(emptyList(), mapOf("瑞幸" to "餐饮"), settings = null)
        assertNull(BackupCodec.parseFullBackup(v1Json, base).settings)
    }

    @Test
    fun alipayPlatformBillExtractsStoreNameAndSilentlyEnrichesExistingWithoutAdding() {
        val zone = java.time.ZoneId.systemDefault()
        val livePaidAt = java.time.LocalDateTime.of(2026, 12, 26, 14, 21, 5)
            .atZone(zone).toInstant().toEpochMilli()

        // 1. User's actual 14:21 live payment popup (only shows "支付成功 ¥11.00 / 支付方式 支付宝")
        val livePopup = """
            14:21
            支付成功 ¥11.00
            支付方式  支付宝
            闪购神券  >
            您已达标(13/13)次  02:42
            1次奶茶免单
            今日下单奖励
            10元  【元旦限定】无门槛支付券  去领取
            完成
        """.trimIndent()
        val liveBill = LiveScreenBillParser.parseLiveScreenBill(
            text = livePopup,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = livePaidAt,
            ruleLookup = { null }
        )!!
        assertEquals(1100L, liveBill.amountCent)
        assertEquals("支付宝", liveBill.merchant)

        // 2. User's actual Alipay bill detail page (both single-line OCR and wrapped-label Accessibility layouts)
        val alipayMeituanDetailOcr = """
            14:40  配送中  15分钟送达  5G  42
            <  账单详情  全部账单
            美团
            -11.00
            交易成功
            支付时间  2026-12-26 14:20:55
            付款方式  花呗  >
            商品说明  爷爷不泡茶（广州萝岗锐丰中心店）-美团
            App-261226111003000013026760159763
            07
            支付奖励  立即领取2积分
            收款方全称  北京三快在线科技有限公司
            订单号  2026122623001435531409364560
            商家订单号  20261226142050U87946284524893973
            账单分类  餐饮美食  >
        """.trimIndent()

        // Screenshot OCR path extracts clean store title "爷爷不泡茶" (platform shown as tag below)
        val shotBill = LocalRegexParser.parseFallbackDraft(
            text = alipayMeituanDetailOcr,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = livePaidAt + 1_200_000L,
            ruleLookup = { null }
        )!!
        assertEquals("爷爷不泡茶", shotBill.merchant)
        assertEquals("美团", LocalRegexParser.detectOrderPlatform(shotBill))
        assertEquals("", shotBill.summary)
        assertEquals(1100L, shotBill.amountCent)
        assertEquals("餐饮", shotBill.category)

        // Screenshot merging over an earlier ACCESSIBILITY generic bill upgrades merchant & category
        val mergedFromShot = BillDeduplicator.mergeIfDuplicate(
            incoming = shotBill.copy(isDraft = false),
            recentCandidates = listOf(liveBill.copy(id = 401L, category = "购物"))
        )!!
        assertEquals(401L, mergedFromShot.id)
        assertEquals("爷爷不泡茶", mergedFromShot.merchant)
        assertEquals("美团", LocalRegexParser.detectOrderPlatform(mergedFromShot))
        assertEquals("", mergedFromShot.summary)
        assertEquals("餐饮", mergedFromShot.category)

        // Accessibility single-bill detail layout where multi-line "商品说明" sits on the next line
        val alipayMeituanDetailA11y = """
            <  账单详情  全部账单
            美团
            -11.00  支出11.00元
            交易成功
            支付时间  2026-12-26 14:20:55
            付款方式  花呗
            商品说明
            爷爷不泡茶（广州萝岗锐丰中心店）-美团App-26122611100300001302676015976307
            收款方全称  北京三快在线科技有限公司
            订单号  2026122623001435531409364560
            账单分类  餐饮美食
        """.trimIndent()
        assertTrue(LiveScreenBillParser.isSingleBillDetailScreen(alipayMeituanDetailA11y))
        val detailBill = LiveScreenBillParser.parseAccessibilityBillDetail(
            text = alipayMeituanDetailA11y,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = livePaidAt + 86_400_000L, // Viewed the next day!
            ruleLookup = { null }
        )!!
        assertEquals("爷爷不泡茶", detailBill.merchant)
        assertEquals("美团", LocalRegexParser.detectOrderPlatform(detailBill))
        assertEquals("餐饮", detailBill.category)

        // Silent enrichment matches the existing live bill even when opened days later (uses detail payment timestamp)
        val existingGeneric = liveBill.copy(id = 501L, merchant = "支付宝支付", category = "购物")
        val target = BillDeduplicator.selectEnrichableTarget(detailBill, listOf(existingGeneric))
        assertNotNull(target)
        assertEquals(501L, target!!.id)
        val enriched = BillDeduplicator.buildEnrichedBill(target, detailBill)
        assertEquals("爷爷不泡茶", enriched.merchant)
        assertEquals("美团", LocalRegexParser.detectOrderPlatform(enriched))
        assertEquals("餐饮", enriched.category)
        assertTrue(enriched.rawText.contains("2026122623001435531409364560"))

        // Also upgrades platform-only "美团" -> "爷爷不泡茶"
        val existingPlatformOnly = liveBill.copy(id = 502L, merchant = "美团", category = "餐饮")
        val target2 = BillDeduplicator.selectEnrichableTarget(detailBill, listOf(existingPlatformOnly))
        assertNotNull(target2)
        assertEquals("爷爷不泡茶", BillDeduplicator.buildEnrichedBill(target2!!, detailBill).merchant)

        // Safety locks:
        // (a) No existing bill -> returns null (never inserts)
        assertNull(BillDeduplicator.selectEnrichableTarget(detailBill, emptyList()))
        // (b) Existing bill already has concrete merchant -> never overwrites
        val alreadyConcrete = existingGeneric.copy(id = 503L, merchant = "爷爷不泡茶")
        assertNull(BillDeduplicator.selectEnrichableTarget(detailBill, listOf(alreadyConcrete)))
        // (c) Manual bill -> never overwrites user's manual note
        val manualBill = existingGeneric.copy(id = 504L, source = BillSource.MANUAL, merchant = "美团")
        assertNull(BillDeduplicator.selectEnrichableTarget(detailBill, listOf(manualBill)))
        // (d) Two ambiguous generic bills within 3 minutes -> skips rather than guessing wrong
        val ambiguous = listOf(
            existingGeneric.copy(id = 505L),
            existingGeneric.copy(id = 506L, occurredAt = livePaidAt + 30_000L)
        )
        assertNull(BillDeduplicator.selectEnrichableTarget(detailBill, ambiguous))
        // (e) Pure order code in 商品说明 falls back cleanly to "美团"
        val noStoreDetail = """
            <  账单详情  全部账单
            美团
            -11.00
            交易成功
            支付时间  2026-12-26 14:20:55
            商品说明  美团订单-26122611100300001302676015976307
            订单号  2026122623001435531409364561
        """.trimIndent()
        val noStoreParsed = LiveScreenBillParser.parseAccessibilityBillDetail(
            text = noStoreDetail,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = livePaidAt,
            ruleLookup = { null }
        )!!
        assertEquals("美团", noStoreParsed.merchant)

        // (f) Ele.me leading-platform format also works cleanly
        val eleDetail = """
            <  账单详情  全部账单
            饿了么
            -22.50
            交易成功
            支付时间  2026-12-26 12:10:00
            商品说明  饿了么-瑞幸咖啡(科学城店)
            订单号  2026122623001435531409364599
        """.trimIndent()
        val eleParsed = LiveScreenBillParser.parseAccessibilityBillDetail(
            text = eleDetail,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = livePaidAt,
            ruleLookup = { null }
        )!!
        assertEquals("瑞幸咖啡", eleParsed.merchant)
        assertEquals("饿了么", LocalRegexParser.detectOrderPlatform(eleParsed))

        // (g) Collapsed Alipay detail screen WITHOUT 订单号 and WITHOUT 收款方全称 still enriches cleanly
        val collapsedMinimalDetail = """
            美团
            -11.00
            交易成功
            支付时间  2026-12-26 14:20:55
            付款方式  花呗
            商品说明  爷爷不泡茶（广州萝岗锐丰中心店）-美团App-26122611100300001302676015976307
        """.trimIndent()
        assertTrue(LiveScreenBillParser.isSingleBillDetailScreen(collapsedMinimalDetail))
        val minimalParsed = LiveScreenBillParser.parseAccessibilityBillDetail(
            text = collapsedMinimalDetail,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = livePaidAt + 7_200_000L,
            ruleLookup = { null }
        )!!
        assertEquals("爷爷不泡茶", minimalParsed.merchant)
        assertEquals("美团", LocalRegexParser.detectOrderPlatform(minimalParsed))
        assertEquals("", minimalParsed.summary)
        val minimalTarget = BillDeduplicator.selectEnrichableTarget(minimalParsed, listOf(existingGeneric))
        assertNotNull(minimalTarget)
        assertEquals(501L, minimalTarget!!.id)

        // Reordered Alipay XRiver layout where wrapped value sits slightly above "商品说明"
        // must NEVER treat "支付奖励  立即领取2积分" as the product summary
        val reorderedDetail = """
            美团
            -11.00
            交易成功
            支付时间  2026-12-26 14:20:55
            付款方式  花呗
            爷爷不泡茶（广州萝岗锐丰中心店）-美团App-26122611100300001302676015976307
            商品说明
            支付奖励  立即领取2积分
            收款方全称  北京三快在线科技有限公司
        """.trimIndent()
        assertNull(LocalRegexParser.extractProductSummary(reorderedDetail))

        // Edit screen never repeats redundant summary/order codes after enhanced platform merchant
        assertFalse(
            shouldAppendSummaryToNote(
                "美团 · 爷爷不泡茶",
                "爷爷不泡茶（广州萝岗锐丰中心店）-美团App-26122611100300001302676015976307"
            )
        )
        assertFalse(shouldAppendSummaryToNote("美团 · 爷爷不泡茶", "支付成功页自动识别"))
        assertTrue(shouldAppendSummaryToNote("库迪咖啡", "高山抹茶清爽椰（共1件）"))
    }

    @Test
    fun homeMonthRangeStartsAtEarliestBillMonthAndCapsOutliers() {
        val current = java.time.YearMonth.of(2026, 12)
        // No bills or only current-month bills -> stays locked to current month (no empty history pages)
        val emptyRange = computeHomeMonthRange(null, current)
        assertEquals(listOf(current), emptyRange)
        assertEquals(listOf(current), computeHomeMonthRange(current, current))

        // Adding an October bill unlocks exactly Oct..Dec (cannot swipe past Oct)
        val octRange = computeHomeMonthRange(java.time.YearMonth.of(2026, 10), current)
        assertEquals(
            listOf(
                java.time.YearMonth.of(2026, 10),
                java.time.YearMonth.of(2026, 11),
                java.time.YearMonth.of(2026, 12)
            ),
            octRange
        )

        // Older history expands cleanly
        val expanded = computeHomeMonthRange(java.time.YearMonth.of(2025, 3), current)
        assertEquals(java.time.YearMonth.of(2025, 3), expanded.first())
        assertEquals(current, expanded.last())
        assertEquals(22, expanded.size)

        // Bogus ultra-old timestamps (e.g. 1970-01) are capped at 120 months lookback
        val capped = computeHomeMonthRange(java.time.YearMonth.of(1970, 1), current)
        assertEquals(current.minusMonths(120), capped.first())
        assertEquals(current, capped.last())
    }

    @Test
    fun pollutedTrailingAmountIsCleanedAndUpgradableByBothDetailAndScreenshot() {
        // 1. Live payment success screen with "商户  ¥ 金额" on the same row must strip trailing amount
        val liveMeituanText = """
            支付成功
            美团  ¥ 27.39
            付款方式  花呗
            完成
        """.trimIndent()
        val liveParsed = LiveScreenBillParser.parseLiveScreenBill(
            text = liveMeituanText,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_798_279_613_000L,
            ruleLookup = { null }
        )
        assertNotNull(liveParsed)
        assertEquals("美团", liveParsed!!.merchant)
        assertEquals(2739L, liveParsed.amountCent)

        val liveMcdText = """
            支付成功
            麦当劳  ¥ 14.90
            付款方式  花呗
            完成
        """.trimIndent()
        val liveMcd = LiveScreenBillParser.parseLiveScreenBill(
            text = liveMcdText,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_798_110_240_000L,
            ruleLookup = { null }
        )
        assertNotNull(liveMcd)
        assertEquals("麦当劳", liveMcd!!.merchant)

        // Never mistake "实付 ¥27.39" / "支出 ¥18.00" / "支付成功 ¥11.00" as merchant titles
        assertNull(LocalRegexParser.cleanCandidateTitle("实付 ¥27.39", null))
        assertNull(LocalRegexParser.cleanCandidateTitle("支出 ¥18.00", null))
        assertNull(LocalRegexParser.cleanCandidateTitle("支付成功 ¥11.00", null))

        // 2. Real 27.39 Alipay detail screenshot with 3-line wrapped 商品说明 ("-美团Ap\np-2612...\n7")
        val wrappedScreenshotOcr = """
            账单详情 全部账单
            美团
            -27.39
            交易成功
            支付时间 2026-12-26 18:06:53
            付款方式 花呗 >
            商品说明 椒美丽·麻辣香锅（萝岗万达店）-美团Ap
            p-2612261110030000130272056359730
            7
            支付奖励 立即领取3积分
            收款方全称 北京三快在线科技有限公司
            更多
        """.trimIndent()
        val screenshotDraft = LocalRegexParser.parseFallbackDraft(
            text = wrappedScreenshotOcr,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_798_279_760_000L,
            ruleLookup = { null }
        )
        assertNotNull(screenshotDraft)
        assertEquals("椒美丽·麻辣香锅", screenshotDraft!!.merchant)
        assertEquals("美团", LocalRegexParser.detectOrderPlatform(screenshotDraft))
        assertEquals("", screenshotDraft.summary)
        assertEquals(2739L, screenshotDraft.amountCent)

        // Mid-word wrap ("-美\n团App-...") also reconstructs cleanly
        val midWordWrapDetail = """
            账单详情 全部账单
            美团
            -27.39
            交易成功
            支付时间 2026-12-26 18:06:53
            付款方式 花呗
            商品说明 椒美丽·麻辣香锅（萝岗万达店）-美
            团App-26122611100300001302720563597307
            支付奖励 立即领取3积分
        """.trimIndent()
        val midWordParsed = LiveScreenBillParser.parseAccessibilityBillDetail(
            text = midWordWrapDetail,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_798_279_800_000L,
            ruleLookup = { null }
        )
        assertNotNull(midWordParsed)
        assertEquals("椒美丽·麻辣香锅", midWordParsed!!.merchant)
        assertEquals("美团", LocalRegexParser.detectOrderPlatform(midWordParsed))
        assertEquals("", midWordParsed.summary)

        // 3. Historical polluted DB record ("美团  ¥ 27.39") must be recognized as specificity=1
        //    so BOTH silent detail enrichment AND screenshot merge upgrade it
        assertEquals(1, BillDeduplicator.merchantSpecificity("美团  ¥ 27.39", "支付宝"))
        val pollutedExisting = Bill(
            id = 801L,
            type = BillType.EXPENSE,
            amountCent = 2739L,
            merchant = "美团  ¥ 27.39",
            summary = "支付成功页自动识别",
            category = "餐饮",
            payMethod = "支付宝",
            source = BillSource.ACCESSIBILITY,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = midWordParsed.occurredAt - 4_000L,
            rawText = liveMeituanText,
            isDraft = false
        )

        val enrichTarget = BillDeduplicator.selectEnrichableTarget(midWordParsed, listOf(pollutedExisting))
        assertNotNull(enrichTarget)
        assertEquals(801L, enrichTarget!!.id)
        val enriched = BillDeduplicator.buildEnrichedBill(enrichTarget, midWordParsed)
        assertEquals("椒美丽·麻辣香锅", enriched.merchant)
        assertEquals("美团", LocalRegexParser.detectOrderPlatform(enriched))
        assertEquals("", enriched.summary)

        val screenshotMerged = BillDeduplicator.mergeIfDuplicate(
            incoming = screenshotDraft.copy(isDraft = false),
            recentCandidates = listOf(pollutedExisting)
        )
        assertNotNull(screenshotMerged)
        assertEquals("椒美丽·麻辣香锅", screenshotMerged!!.merchant)
        assertEquals("美团", LocalRegexParser.detectOrderPlatform(screenshotMerged))
        assertEquals("", screenshotMerged.summary)

        // 4. Legacy "美团 · 店名" DB rows strip cleanly for display & still show 美团 badge, while "转账 · 张三" stays intact
        assertEquals("爷爷不泡茶", LocalRegexParser.stripLeadingPlatformPrefix("美团 · 爷爷不泡茶"))
        assertEquals("椒美丽·麻辣香锅", LocalRegexParser.stripLeadingPlatformPrefix("美团 · 椒美丽·麻辣香锅"))
        assertEquals("转账 · 张三", LocalRegexParser.stripLeadingPlatformPrefix("转账 · 张三"))
        assertEquals("美团", LocalRegexParser.detectOrderPlatform(merchant = "美团 · 爷爷不泡茶"))

        // 5. Status bar / Dynamic Island ("18:09 美团 取货中 19:08送达") must NOT falsely tag an unrelated McDonald's bill
        val mcdWithMeituanIsland = Bill(
            id = 803L,
            type = BillType.EXPENSE,
            amountCent = 1490L,
            merchant = "麦当劳",
            category = "餐饮",
            payMethod = "支付宝",
            source = BillSource.SCREENSHOT,
            sourceApp = "com.eg.android.AlipayGphone",
            rawText = """
                18:09 美团 取货中 19:08送达
                账单详情 全部账单
                麦当劳
                -14.90
                交易成功
                支付时间 2026-12-26 18:05:00
                收款方全称 金拱门（中国）有限公司
            """.trimIndent()
        )
        assertNull(LocalRegexParser.detectOrderPlatform(mcdWithMeituanIsland))

        // 6. Search by "美团" still matches clean-titled Meituan bills via detected platform
        val searchHits = filterBillsForSearch(listOf(enriched, mcdWithMeituanIsland), "美团")
        assertEquals(listOf(801L), searchHits.map { it.id })

        // 7. Notification boilerplate ("交易提醒 你有一笔27.39..." / "账户余额...") never pollutes summary or edit note
        val notifBill = LocalRegexParser.parseNotification(
            text = "交易提醒 你有一笔27.39元的支出，账户余额1200.00元",
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = midWordParsed.occurredAt - 3_000L,
            ruleLookup = { null }
        )!!
        assertEquals("", notifBill.summary)
        val pollutedNotifExisting = pollutedExisting.copy(summary = "交易提醒 你有一笔27.39元的支出，账户余额1200.00元")
        assertEquals("", BillDeduplicator.buildEnrichedBill(pollutedNotifExisting, midWordParsed).summary)
        assertFalse(shouldAppendSummaryToNote("椒美丽·麻辣香锅", "交易提醒 你有一笔27.39元的支出"))
        assertFalse(shouldAppendSummaryToNote("美团 · 椒美丽·麻辣香锅", "交易提醒 你有一笔27.39"))

        // 4. Historical polluted non-platform record ("麦当劳  ¥ 14.90") self-heals to clean "麦当劳"
        val pollutedMcd = Bill(
            id = 802L,
            type = BillType.EXPENSE,
            amountCent = 1490L,
            merchant = "麦当劳  ¥ 14.90",
            summary = "支付成功页自动识别",
            category = "餐饮",
            payMethod = "支付宝",
            source = BillSource.ACCESSIBILITY,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_798_110_240_000L,
            rawText = liveMcdText,
            isDraft = false
        )
        val cleanMcdDetail = pollutedMcd.copy(
            id = 0L,
            merchant = "麦当劳",
            summary = "",
            source = BillSource.SCREENSHOT
        )
        val mcdTarget = BillDeduplicator.selectEnrichableTarget(cleanMcdDetail, listOf(pollutedMcd))
        assertNotNull(mcdTarget)
        assertEquals("麦当劳", BillDeduplicator.buildEnrichedBill(mcdTarget!!, cleanMcdDetail).merchant)
        val mcdScreenshotMerged = BillDeduplicator.mergeIfDuplicate(cleanMcdDetail, listOf(pollutedMcd))
        assertNotNull(mcdScreenshotMerged)
        assertEquals("麦当劳", mcdScreenshotMerged!!.merchant)

        // 8. Manual single-select platform tag override & explicit clear persist through detection and JSON backup
        val overriddenToDouyin = enriched.copy(platformTag = "抖音")
        assertEquals("抖音", LocalRegexParser.detectOrderPlatform(overriddenToDouyin))
        val explicitlyCleared = enriched.copy(platformTag = com.example.snapledger.data.PLATFORM_TAG_NONE)
        assertNull(LocalRegexParser.detectOrderPlatform(explicitlyCleared))

        val exportedJson = BackupCodec.exportJson(listOf(overriddenToDouyin, explicitlyCleared), emptyMap())
        val (restoredBills, _) = BackupCodec.parseJson(exportedJson)
        assertEquals("抖音", LocalRegexParser.detectOrderPlatform(restoredBills[0]))
        assertNull(LocalRegexParser.detectOrderPlatform(restoredBills[1]))
    }

    @Test
    fun auditFixesCoverModernSelfBannerFallbackCategoryAndBankWhitelist() {
        // 1. Modern frosted banner OCR lines are stripped cleanly without poisoning non-bill screenshots
        val screenshotWithModernBanner = """
            支出 收入
            luckin coffee -¥9.90
            饮料 · 微信支付 撤销
            今天天气真好
        """.trimIndent()
        val stripped = LocalRegexParser.stripSelfBannerLines(screenshotWithModernBanner)
        assertFalse(stripped.contains("9.90"))
        assertFalse(stripped.contains("luckin"))
        assertFalse(LocalRegexParser.looksLikeBillText(screenshotWithModernBanner, fromScreenshot = true))

        // 2. Both "其他" and "其它" are treated uniformly as fallback categories during merge
        assertTrue(isFallbackCategory("其他"))
        assertTrue(isFallbackCategory("其它"))
        assertFalse(isFallbackCategory("饮料"))
        val existingGeneric = Bill(
            id = 1L,
            type = BillType.EXPENSE,
            amountCent = 990L,
            merchant = "微信支付",
            category = "其它",
            payMethod = "微信支付",
            source = BillSource.NOTIFICATION,
            occurredAt = 1_798_000_000_000L
        )
        val detailCoffee = Bill(
            type = BillType.EXPENSE,
            amountCent = 990L,
            merchant = "luckin coffee",
            category = "饮料",
            payMethod = "微信支付",
            source = BillSource.ACCESSIBILITY,
            occurredAt = 1_798_000_005_000L
        )
        val merged = BillDeduplicator.mergeIfDuplicate(detailCoffee, listOf(existingGeneric))
        assertNotNull(merged)
        assertEquals("饮料", merged!!.category)

        // 3. Notification package filter uses explicit allowlist rather than naive "bank" substring
        assertTrue(BillNotificationService.isMonitoredPackage("cmb.pb"))
        assertTrue(BillNotificationService.isMonitoredPackage("com.tencent.mm"))
        assertFalse(BillNotificationService.isMonitoredPackage("com.example.powerbank.rental"))

        // 4. Monthly summary keeps full-month slots (31) and yearly summary averages across active months only
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        val dec10 = java.time.LocalDate.of(2026, 12, 10).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val sampleBills = listOf(
            Bill(id = 1L, type = BillType.EXPENSE, amountCent = 280_000L, merchant = "房租", category = "住房", occurredAt = dec10)
        )
        val decSummary = computePeriodExpenseSummary(
            periodBills = sampleBills,
            periodMode = 0,
            zone = zone,
            selectedMonth = java.time.YearMonth.of(2026, 12),
            today = java.time.LocalDate.of(2026, 12, 27)
        )
        assertEquals(31, decSummary.trendTotalSlots)
        assertEquals(27, decSummary.trendBuckets.size)

        val yearSummary = computePeriodExpenseSummary(
            periodBills = sampleBills,
            periodMode = 1,
            zone = zone,
            selectedMonth = java.time.YearMonth.of(2026, 12),
            today = java.time.LocalDate.of(2026, 12, 27)
        )
        assertEquals(280_000L, yearSummary.trendAvgRefCent)
    }

    @Test
    fun meituanPlatformFirstRuleSurvivesHeroOcrTypoAndDeduplicatesInstantCapture() {
        // 1. User's exact Alipay Meituan screenshot where orange icon caused ML Kit OCR to read "美团" as "美姜团"
        val garbledMeituanOcr = """
            22:02
            < 账单详情 全部账单
            美姜团
            -22.80
            交易成功
            支付时间 2026-12-27 17:07:23
            付款方式 花呗 >
            商品说明 鸡柳大人(锐丰广场店)-美团 App-26122711100300001302897521793307
            支付奖励 立即领取3积分
            收款方全称 北京三快在线科技有限公司
            更多
            账单管理 已解锁"炸鸡汉堡"贴纸，去兑换好礼 >
            账单分类 餐饮美食 >
        """.trimIndent()
        assertTrue(LocalRegexParser.looksLikeBillText(garbledMeituanOcr, fromScreenshot = true))
        val parsedOcr = LocalRegexParser.parseFallbackDraft(
            text = garbledMeituanOcr,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_798_380_365_000L,
            ruleLookup = { null }
        )!!
        assertEquals("鸡柳大人", parsedOcr.merchant)
        assertEquals("", parsedOcr.summary)
        assertEquals(2280L, parsedOcr.amountCent)
        assertEquals("餐饮", parsedOcr.category)
        assertEquals("支付宝-花呗", parsedOcr.payMethod)
        assertEquals("美团", parsedOcr.platformTag)
        assertEquals("美团", LocalRegexParser.detectOrderPlatform(parsedOcr))
        assertFalse(shouldAppendSummaryToNote(parsedOcr.merchant, parsedOcr.summary))

        // 2. OCR dash/space variants & truncated platform suffix all extract clean front store name
        assertEquals(
            "鸡柳大人",
            LocalRegexParser.extractStoreNameFromProductSummary(
                "鸡柳大人(锐丰广场店) 美团 App-26122711100300001302897521793307",
                "美团"
            )
        )
        assertEquals(
            "喜茶",
            LocalRegexParser.extractStoreNameFromProductSummary(
                "喜茶（万达广场店） — 美团App-26122711100300001302897521793307",
                "美团"
            )
        )
        assertEquals(
            "鸡柳大人",
            LocalRegexParser.extractStoreNameFromProductSummary("鸡柳大人（锐丰广场店）-美团Ap", "美团")
        )

        // 3. Even when 商品说明 has only order code (no store name), garbled hero "美姜团" heals to "美团"
        val garbledNoStoreOcr = """
            < 账单详情 全部账单
            美姜团
            -22.80
            交易成功
            支付时间 2026-12-27 17:07:23
            付款方式 花呗
            商品说明 美团订单-26122711100300001302897521793307
            收款方全称 北京三快在线科技有限公司
        """.trimIndent()
        val parsedNoStore = LocalRegexParser.parseFallbackDraft(
            text = garbledNoStoreOcr,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_798_380_365_000L,
            ruleLookup = { null }
        )!!
        assertEquals("美团", parsedNoStore.merchant)
        assertEquals("", parsedNoStore.summary)
        assertEquals("美团", LocalRegexParser.detectOrderPlatform(parsedNoStore))

        // 4. Clean instant node capture is never overwritten by delayed OCR with leading icon noise ("口鸡柳大人")
        val instantClean = parsedOcr.copy(id = 901L, isDraft = false)
        val delayedNoisyOcr = parsedOcr.copy(merchant = "口鸡柳大人", isDraft = false)
        val merged = BillDeduplicator.mergeIfDuplicate(delayedNoisyOcr, listOf(instantClean))
        assertNotNull(merged)
        assertEquals(901L, merged!!.id)
        assertEquals("鸡柳大人", merged.merchant)
        assertEquals("美团", merged.platformTag)

        // 5. Instant screenshot handshake skips matching delayed MediaStore flush but never skips an unhandled new shot
        val shotA = 1_798_380_362_337L
        BillPipeline.markInstantScreenshotStarted(shotA)
        assertFalse(BillPipeline.wasInstantScreenshotAlreadyHandled(shotA / 1000L))
        BillPipeline.markInstantScreenshotSucceeded(shotA)
        assertTrue(BillPipeline.wasInstantScreenshotAlreadyHandled(shotA / 1000L))
        // Next screenshot starts without succeeding yet -> must NOT skip MediaStore fallback
        val shotB = shotA + 1_800L
        BillPipeline.markInstantScreenshotStarted(shotB)
        assertFalse(BillPipeline.wasInstantScreenshotAlreadyHandled(shotB / 1000L))
    }

    @Test
    fun homeExpenseSeriesAccumulatesUpToTodayAndComputesFixedDailyBudget() {
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        fun ms(month: Int, day: Int) =
            java.time.LocalDate.of(2026, month, day).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

        val decBills = listOf(
            Bill(id = 1L, type = BillType.EXPENSE, amountCent = 10_000L, merchant = "午餐", occurredAt = ms(12, 1)),
            Bill(id = 2L, type = BillType.REFUND, amountCent = 15_000L, merchant = "退款", occurredAt = ms(12, 2)),
            Bill(id = 3L, type = BillType.EXPENSE, amountCent = 20_000L, merchant = "购物", occurredAt = ms(12, 3)),
            Bill(id = 4L, type = BillType.INCOME, amountCent = 500_000L, merchant = "工资", occurredAt = ms(12, 4))
        )
        val decSeries = computeHomeExpenseSeries(
            monthBills = decBills,
            month = java.time.YearMonth.of(2026, 12),
            today = java.time.LocalDate.of(2026, 12, 5),
            zone = zone,
            monthlyBudgetCent = 310_000L
        )
        assertEquals(31, decSeries.totalDaysInMonth)
        assertEquals(5, decSeries.lastActiveDay)
        // Day 2 refund clamps display to 0, while final net equals total expense - refund (15_000L)
        assertEquals(listOf(10_000L, 0L, 15_000L, 15_000L, 15_000L), decSeries.cumulativeDailyCent)
        assertEquals(10_000L, decSeries.dailyBudgetCent)

        val novSeries = computeHomeExpenseSeries(
            monthBills = listOf(
                Bill(id = 5L, type = BillType.EXPENSE, amountCent = 5_000L, merchant = "地铁", occurredAt = ms(11, 2))
            ),
            month = java.time.YearMonth.of(2026, 11),
            today = java.time.LocalDate.of(2026, 12, 5),
            zone = zone,
            monthlyBudgetCent = 300_000L
        )
        assertEquals(30, novSeries.totalDaysInMonth)
        assertEquals(30, novSeries.lastActiveDay)
        assertEquals(30, novSeries.cumulativeDailyCent.size)
        assertEquals(5_000L, novSeries.cumulativeDailyCent.last())
        assertEquals(10_000L, novSeries.dailyBudgetCent)
    }

    @Test
    fun bannerOverlayZoneAndFallbackExcisionPreventOldBannerAmountLeak() {
        // 1. Exact overlay Y-zone strips the previous floating banner even without signature text
        val linesWithBanner = listOf(
            OcrPositionedLine("10:55", left = 40, top = 40, bottom = 75),
            OcrPositionedLine("支付宝", left = 160, top = 210, bottom = 265),
            OcrPositionedLine("-¥50.00", left = 820, top = 205, bottom = 270),
            OcrPositionedLine("鸡柳大人", left = 360, top = 760, bottom = 825),
            OcrPositionedLine("-22.80", left = 420, top = 860, bottom = 940),
            OcrPositionedLine("交易成功", left = 410, top = 970, bottom = 1015),
            OcrPositionedLine("支付时间 2026-12-28 10:55:10", left = 80, top = 1100, bottom = 1145)
        )
        val zoneStripped = LocalOcrEngine.filterAndReconstructRows(
            positionedInput = linesWithBanner,
            imageHeight = 2400,
            overlayZone = BannerOverlayZone(topRatio = 0.05f, bottomRatio = 0.16f)
        )
        assertFalse(zoneStripped.contains("50.00"))
        assertTrue(zoneStripped.contains("22.80"))
        assertEquals(2280L, LocalRegexParser.extractAmountCent(zoneStripped))

        // 2. Heuristic fallback strips modern 3-row banner even when "·" is dropped and amount font is tall
        val noisyBannerLines = listOf(
            OcrPositionedLine("支出 收入", left = 80, top = 120, bottom = 158),
            OcrPositionedLine("瑞幸咖啡", left = 180, top = 200, bottom = 268),
            OcrPositionedLine("-¥9.90", left = 800, top = 196, bottom = 272),
            OcrPositionedLine("饮料 微信支付 撤销", left = 80, top = 310, bottom = 342),
            OcrPositionedLine("账单详情", left = 420, top = 560, bottom = 610),
            OcrPositionedLine("鸡柳大人", left = 360, top = 760, bottom = 825),
            OcrPositionedLine("-22.80", left = 420, top = 860, bottom = 940),
            OcrPositionedLine("交易成功", left = 410, top = 970, bottom = 1015)
        )
        val heuristicStripped = LocalOcrEngine.filterAndReconstructRows(
            positionedInput = noisyBannerLines,
            imageHeight = 2400,
            overlayZone = null
        )
        assertFalse(heuristicStripped.contains("9.90"))
        assertFalse(heuristicStripped.contains("瑞幸咖啡"))
        assertFalse(heuristicStripped.contains("撤销"))
        assertEquals(2280L, LocalRegexParser.extractAmountCent(heuristicStripped))

        // 3. Text-level stripSelfBannerLines handles missing "·" and top system heads-up notification layout
        val modernNoDotText = """
            支出 收入
            瑞幸咖啡 -¥9.90
            饮料 微信支付 撤销
            鸡柳大人
            -22.80
            交易成功
        """.trimIndent()
        val strippedNoDot = LocalRegexParser.stripSelfBannerLines(modernNoDotText)
        assertFalse(strippedNoDot.contains("9.90"))
        assertEquals(2280L, LocalRegexParser.extractAmountCent(strippedNoDot))

        val fallbackNotifText = """
            瑞幸咖啡 -¥9.90
            饮料 · 微信支付
            撤销
            鸡柳大人
            -22.80
            交易成功
        """.trimIndent()
        val strippedNotif = LocalRegexParser.stripSelfBannerLines(fallbackNotifText)
        assertFalse(strippedNotif.contains("9.90"))
        assertEquals(2280L, LocalRegexParser.extractAmountCent(strippedNotif))

        // Normal receipt containing "撤销" in body is preserved
        val normalWithUndoWord = """
            账单详情
            鸡柳大人
            -22.80
            交易成功
            备注 申请撤销投诉已完成
        """.trimIndent()
        assertTrue(LocalRegexParser.stripSelfBannerLines(normalWithUndoWord).contains("申请撤销投诉已完成"))

        // Mid/bottom-page text beyond top 10 lines containing "撤销" + pay channel must NEVER delete amounts above it
        val bodyUndoAfterTop10 = buildString {
            appendLine("账单详情")
            appendLine("鸡柳大人")
            for (n in 1..9) appendLine("占位行 $n")
            appendLine("实付 -¥22.80")
            appendLine("说明 · 支付宝 撤销申请已受理")
        }.trimIndent()
        val strippedBodyUndo = LocalRegexParser.stripSelfBannerLines(bodyUndoAfterTop10)
        assertTrue(strippedBodyUndo.contains("22.80"))
        assertTrue(strippedBodyUndo.contains("撤销申请已受理"))
    }

    @Test
    fun headerCutoffBottomNavDetectionAndTighterDedupRulesWork() {
        // 1. Payment result screen cuts off right after 交易方式 value even when promo section is renamed
        val renamedPromoScreen = """
            完成
            支付成功
            ¥
            15.00
            广州市勇创饮食管理有限公司 ¥15.00
            交易方式
            花呗
            推荐服务
            蚂蚁保
            淘宝闪购
            借钱
        """.trimIndent()
        assertTrue(LiveScreenBillParser.isStrongAlipayStandaloneResult(renamedPromoScreen))
        val parsed = LiveScreenBillParser.parseLiveScreenBill(
            text = renamedPromoScreen,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_798_643_500_000L,
            ruleLookup = { null }
        )!!
        assertEquals(1500L, parsed.amountCent)
        assertEquals("广州市勇创饮食管理有限公司", parsed.merchant)
        assertEquals("支付宝-花呗", parsed.payMethod)

        // Ensure "支付方式 支付宝" never yields "支付宝-支付宝"
        assertEquals("支付宝", LocalRegexParser.detectPayMethod("支付成功\n¥11.00\n支付方式 支付宝", "com.eg.android.AlipayGphone"))

        // 2. Bottom primary navigation bar detection (Alipay "我的" + sibling in bottom 14%)
        val alipayHomeBar = listOf(
            LiveScreenBillParser.ScreenTextItem("AI", top = 2190, bottom = 2310, left = 40),
            LiveScreenBillParser.ScreenTextItem("理财", top = 2210, bottom = 2280, left = 460),
            LiveScreenBillParser.ScreenTextItem("新动态", top = 2170, bottom = 2210, left = 690),
            LiveScreenBillParser.ScreenTextItem("我的", top = 2210, bottom = 2280, left = 920)
        )
        assertTrue(LiveScreenBillParser.hasBottomPrimaryNavBar("com.eg.android.AlipayGphone", alipayHomeBar, 2400))

        // "我的" inside page content (not in bottom band) must NOT trigger home detection
        val midPageMine = listOf(
            LiveScreenBillParser.ScreenTextItem("我的", top = 900, bottom = 960, left = 900),
            LiveScreenBillParser.ScreenTextItem("理财", top = 900, bottom = 960, left = 460)
        )
        assertFalse(LiveScreenBillParser.hasBottomPrimaryNavBar("com.eg.android.AlipayGphone", midPageMine, 2400))

        // WeChat bottom nav bar ("微信 / 通讯录 / 发现 / 我")
        val wechatHomeBar = listOf(
            LiveScreenBillParser.ScreenTextItem("微信", top = 2240, bottom = 2300, left = 60),
            LiveScreenBillParser.ScreenTextItem("通讯录", top = 2240, bottom = 2300, left = 320),
            LiveScreenBillParser.ScreenTextItem("发现", top = 2240, bottom = 2300, left = 600),
            LiveScreenBillParser.ScreenTextItem("我", top = 2240, bottom = 2300, left = 900)
        )
        assertTrue(LiveScreenBillParser.hasBottomPrimaryNavBar("com.tencent.mm", wechatHomeBar, 2400))

        // 3. Dedup rules: 60s manual screenshot, 20s auto cross-source, 15s a11y-a11y, full refund keeps separate
        val baseExpense = Bill(
            id = 10L,
            type = BillType.EXPENSE,
            amountCent = 1500L,
            merchant = "瑞幸咖啡",
            category = "饮料",
            payMethod = "支付宝-花呗",
            source = BillSource.NOTIFICATION,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_000_000L,
            rawText = "订单号 202612300001234567"
        )
        // Full refund sharing exact same order ID and amount MUST NOT merge into the original expense
        val fullRefund = baseExpense.copy(id = 0L, type = BillType.REFUND, occurredAt = 1_005_000L)
        assertNull(BillDeduplicator.mergeIfDuplicate(fullRefund, listOf(baseExpense)))

        // Manual screenshot at 45s merges when generic, refuses when >60s, refuses when concrete distinct merchant
        val genericNotif = baseExpense.copy(merchant = "支付宝", rawText = "")
        assertNotNull(
            BillDeduplicator.mergeIfDuplicate(
                genericNotif.copy(id = 0L, merchant = "瑞幸咖啡", source = BillSource.SCREENSHOT, occurredAt = 1_045_000L),
                listOf(genericNotif)
            )
        )
        assertNull(
            BillDeduplicator.mergeIfDuplicate(
                genericNotif.copy(id = 0L, merchant = "瑞幸咖啡", source = BillSource.SCREENSHOT, occurredAt = 1_065_000L),
                listOf(genericNotif)
            )
        )
        assertNull(
            BillDeduplicator.mergeIfDuplicate(
                baseExpense.copy(id = 0L, merchant = "麦当劳", source = BillSource.SCREENSHOT, occurredAt = 1_020_000L, rawText = ""),
                listOf(baseExpense.copy(rawText = ""))
            )
        )

        // Auto cross-source (Notification + Accessibility) merges at 18s, keeps separate at 25s
        assertNotNull(
            BillDeduplicator.mergeIfDuplicate(
                genericNotif.copy(id = 0L, merchant = "瑞幸咖啡", source = BillSource.ACCESSIBILITY, occurredAt = 1_018_000L),
                listOf(genericNotif)
            )
        )
        assertNull(
            BillDeduplicator.mergeIfDuplicate(
                genericNotif.copy(id = 0L, merchant = "瑞幸咖啡", source = BillSource.ACCESSIBILITY, occurredAt = 1_025_000L),
                listOf(genericNotif)
            )
        )

        // Accessibility + Accessibility merges at 12s, keeps separate at 18s
        val a11yBase = genericNotif.copy(source = BillSource.ACCESSIBILITY)
        assertNotNull(
            BillDeduplicator.mergeIfDuplicate(
                a11yBase.copy(id = 0L, occurredAt = 1_012_000L),
                listOf(a11yBase)
            )
        )
        assertNull(
            BillDeduplicator.mergeIfDuplicate(
                a11yBase.copy(id = 0L, occurredAt = 1_018_000L),
                listOf(a11yBase)
            )
        )
    }

    @Test
    fun instantScreenshotHandshakeHandlesInFlightAndExtendedWindowAndUpsertActionTriState() =
        kotlinx.coroutines.runBlocking {
            val t0 = 1_798_500_000_000L
            // 1. In-flight capture waits and returns true once instant capture succeeds
            BillPipeline.markInstantScreenshotStarted(t0)
            val waiter = java.util.concurrent.atomic.AtomicBoolean(false)
            val bg = Thread {
                Thread.sleep(150L)
                BillPipeline.markInstantScreenshotSucceeded(t0)
                waiter.set(true)
            }
            bg.start()
            assertTrue(BillPipeline.shouldSkipForInstantScreenshot((t0 + 4_500L) / 1000L, maxWaitMs = 1_000L))
            assertTrue(waiter.get())
            bg.join()

            // 2. Old task finish must never clear a newer in-flight task
            val t1 = t0 + 10_000L
            val t2 = t1 + 1_000L
            BillPipeline.markInstantScreenshotStarted(t1)
            BillPipeline.markInstantScreenshotStarted(t2)
            BillPipeline.markInstantScreenshotFinished(t1)
            val t2Result = java.util.concurrent.atomic.AtomicBoolean(false)
            val t2Thread = Thread {
                Thread.sleep(120L)
                BillPipeline.markInstantScreenshotFinished(t2)
                t2Result.set(true)
            }
            t2Thread.start()
            assertFalse(BillPipeline.shouldSkipForInstantScreenshot(t2 / 1000L, maxWaitMs = 1_000L))
            assertTrue(t2Result.get())
            t2Thread.join()

            // 3. UpsertResult derives three-state action cleanly for INSERTED / ENRICHED / UNCHANGED
            val sampleBill = Bill(
                id = 1L,
                type = BillType.EXPENSE,
                amountCent = 2280L,
                merchant = "鸡柳大人",
                category = "餐饮"
            )
            assertEquals(UpsertAction.INSERTED, UpsertResult(sampleBill, merged = false, exactDuplicate = false).action)
            assertEquals(UpsertAction.ENRICHED, UpsertResult(sampleBill, merged = true, exactDuplicate = false).action)
            assertEquals(UpsertAction.UNCHANGED, UpsertResult(sampleBill, merged = true, exactDuplicate = true).action)
        }

    @Test
    fun wechatPersonalQrMaskedPayeeExtractsNicknameEvenUnderNotificationOverlay() {
        // 1. Masked personal payee regex extracts clean nickname while leaving store branch names alone
        assertEquals("^善^", LocalRegexParser.extractMaskedPersonalPayeeNickname("^善^（**善）"))
        assertEquals("善", LocalRegexParser.extractMaskedPersonalPayeeNickname("善(**善)"))
        assertEquals("张三", LocalRegexParser.extractMaskedPersonalPayeeNickname("张三（*三）"))
        assertEquals("老王", LocalRegexParser.extractMaskedPersonalPayeeNickname("老王 (***王)"))
        assertEquals("^善^", LocalRegexParser.extractMaskedPersonalPayeeNickname("^善^（**善） -¥0.01"))
        // Real ML Kit OCR outputs observed on device (quote-garbled "**", merged "完成 *0.01", status-bar prefix)
        assertEquals("^善^", LocalRegexParser.extractMaskedPersonalPayeeNickname("^善^(*“善)"))
        assertEquals("^善^", LocalRegexParser.extractMaskedPersonalPayeeNickname("20:01 .. ^善^(*“善) 0.01 完成"))
        assertEquals("^善^", LocalRegexParser.extractMaskedPersonalPayeeNickname("^善^(**善)  完成 *0.01  截长屏 发送 小愛识屏 完成"))
        assertNull(LocalRegexParser.extractMaskedPersonalPayeeNickname("foo(\"bar\")"))
        assertNull(LocalRegexParser.extractMaskedPersonalPayeeNickname("汇潮记(萝岗店)"))
        assertNull(LocalRegexParser.extractMaskedPersonalPayeeNickname("库迪咖啡（共1件）"))

        // 2. Standard WeChat personal QR success page keeps nickname instead of falling back to "微信支付"
        val normalPersonalQr = """
            支付成功
            ^善^（**善）
            ¥ 0.01
            完成
        """.trimIndent()
        val parsedNormal = LiveScreenBillParser.parseLiveScreenBill(
            text = normalPersonalQr,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_544_520_000L,
            ruleLookup = { null }
        )
        assertNotNull(parsedNormal)
        assertEquals("^善^", parsedNormal!!.merchant)
        assertEquals(1L, parsedNormal.amountCent)
        assertEquals("购物", parsedNormal.category)
        assertEquals("微信支付", parsedNormal.payMethod)

        // 3. Exact screenshot scenario where top heads-up notification covers "支付成功"
        val occludedPersonalQr = """
            19:42
            服务号  19:42
            中国银行微银行：交易成功提醒
            ^善^（**善）
            ¥ 0.01
            完成
        """.trimIndent()
        assertFalse(LiveScreenBillParser.isLivePaymentResultScreen(occludedPersonalQr))
        assertTrue(LiveScreenBillParser.isMaskedPayeeCompletionScreen(occludedPersonalQr))
        assertNull(
            LiveScreenBillParser.parseLiveScreenBill(
                text = occludedPersonalQr,
                sourceApp = "com.tencent.mm",
                occurredAt = 1_798_544_520_000L,
                ruleLookup = { null },
                allowMaskedCompletion = false
            )
        )
        val parsedOccluded = LiveScreenBillParser.parseLiveScreenBill(
            text = occludedPersonalQr,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_544_520_000L,
            ruleLookup = { null },
            allowMaskedCompletion = true
        )
        assertNotNull(parsedOccluded)
        assertEquals("^善^", parsedOccluded!!.merchant)
        assertEquals(1L, parsedOccluded.amountCent)
        assertEquals("微信支付", parsedOccluded.payMethod)

        // Split "¥" and "0.01" lines also resolve to "^善^"
        val splitAmountQr = """
            ^善^（**善）
            ¥
            0.01
            完成
        """.trimIndent()
        val parsedSplit = LiveScreenBillParser.parseLiveScreenBill(
            text = splitAmountQr,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_544_520_000L,
            ruleLookup = { null },
            allowMaskedCompletion = true
        )
        assertEquals("^善^", parsedSplit?.merchant)
        assertEquals(1L, parsedSplit?.amountCent)

        // Non-payee screens with "完成" and amount must not match masked fallback
        assertFalse(LiveScreenBillParser.isMaskedPayeeCompletionScreen("普通页面\n¥ 12.00\n完成"))

        // 4. Screenshot fallback parses 3-line personal QR result cleanly
        val shotOnlyThreeLines = "^善^（**善）\n¥ 0.01\n完成"
        val parsedShot = LocalRegexParser.parseFallbackDraft(
            text = shotOnlyThreeLines,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_545_158_000L,
            ruleLookup = { null }
        )
        assertNotNull(parsedShot)
        assertEquals("^善^", parsedShot!!.merchant)
        assertEquals(1L, parsedShot.amountCent)
        assertEquals("微信支付", parsedShot.payMethod)

        val splitShot = LocalRegexParser.parseFallbackDraft(
            text = "^善^（**善）\n¥\n0.01\n完成",
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_545_158_000L,
            ruleLookup = { null }
        )
        assertEquals("^善^", splitShot?.merchant)
        assertEquals(1L, splitShot?.amountCent)

        val starAmountShot = "^善^(**善)\n*0.01\n完成"
        assertTrue(LiveScreenBillParser.isMaskedPayeeCompletionScreen(starAmountShot))
        val parsedStarShot = LocalRegexParser.parseFallbackDraft(
            text = starAmountShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_545_158_000L,
            ruleLookup = { null }
        )
        assertEquals("^善^", parsedStarShot?.merchant)
        assertEquals(1L, parsedStarShot?.amountCent)
        val mergedLineOcr = "^善^(**善)  完成 *0.01  截长屏 发送 小愛识屏 完成"
        assertTrue(LiveScreenBillParser.isMaskedPayeeCompletionScreen(mergedLineOcr))
        val parsedMergedLine = LiveScreenBillParser.parseLiveScreenBill(
            text = mergedLineOcr,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_545_158_000L,
            ruleLookup = { null },
            allowMaskedCompletion = true
        )
        assertEquals("^善^", parsedMergedLine?.merchant)
        assertEquals(1L, parsedMergedLine?.amountCent)

        // 5. Generic notification bill merges cleanly into "^善^"
        val notifGeneric = Bill(
            id = 88L,
            type = BillType.EXPENSE,
            amountCent = 1L,
            merchant = "微信支付",
            category = "购物",
            payMethod = "微信支付",
            source = BillSource.NOTIFICATION,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_544_519_000L
        )
        val merged = BillDeduplicator.mergeIfDuplicate(parsedOccluded, listOf(notifGeneric))
        assertNotNull(merged)
        assertEquals(88L, merged!!.id)
        assertEquals("^善^", merged.merchant)
        assertEquals("购物", merged.category)
        assertEquals("微信支付", merged.payMethod)
    }

    @Test
    fun notificationForegroundEnrichmentCoversQrMerchantAndRejectsChatListAndMismatch() {
        // 1. Personal QR page enriches generic WeChat notification directly to "^善^"
        val personalQrOcr = "20:11  日\n^善^(**善)\n0.01\n完成"
        val fgPersonal = LiveScreenBillParser.parseForegroundEnrichmentBill(
            text = personalQrOcr,
            sourceApp = "com.tencent.mm",
            expectedAmountCent = 1L,
            expectedType = BillType.EXPENSE,
            occurredAt = 1_798_546_297_000L,
            ruleLookup = { null }
        )
        assertNotNull(fgPersonal)
        assertEquals("^善^", fgPersonal!!.merchant)
        assertEquals(1L, fgPersonal.amountCent)

        // 2. Merchant payment-code scanned page (even if "支付成功" is occluded) enriches merchant & category
        val merchantCodeScanned = "小霞包点\n¥ 3.00\n完成"
        val fgMerchant = LiveScreenBillParser.parseForegroundEnrichmentBill(
            text = merchantCodeScanned,
            sourceApp = "com.tencent.mm",
            expectedAmountCent = 300L,
            expectedType = BillType.EXPENSE,
            occurredAt = 1_798_546_297_000L,
            ruleLookup = { null }
        )
        assertNotNull(fgMerchant)
        assertEquals("小霞包点", fgMerchant!!.merchant)
        assertEquals(300L, fgMerchant.amountCent)

        // Merging generic notification with foreground enrichment upgrades merchant and keeps precise timestamp/payMethod
        val genericNotif = Bill(
            type = BillType.EXPENSE,
            amountCent = 300L,
            merchant = "微信支付",
            category = "购物",
            payMethod = "微信支付",
            source = BillSource.NOTIFICATION,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_546_297_111L,
            rawText = "微信支付凭证 使用储蓄卡支付¥3.00"
        )
        val combined = BillPipeline.mergeNotificationWithForeground(
            genericNotif,
            fgMerchant.copy(category = "餐饮")
        )
        assertEquals("小霞包点", combined.merchant)
        assertEquals("餐饮", combined.category)
        assertEquals("微信支付", combined.payMethod)
        assertEquals(1_798_546_297_111L, combined.occurredAt)
        assertEquals(BillSource.ACCESSIBILITY, combined.source)

        // 3. Amount mismatch MUST be rejected so stale screens never pollute a new notification
        assertNull(
            LiveScreenBillParser.parseForegroundEnrichmentBill(
                text = personalQrOcr,
                sourceApp = "com.tencent.mm",
                expectedAmountCent = 500L,
                expectedType = BillType.EXPENSE,
                occurredAt = 1_798_546_297_000L,
                ruleLookup = { null }
            )
        )

        // 4. WeChat main chat list screenshot with preview snippet must not be treated as a bill
        val chatListShot = """
            20:11
            微信(10)
            黄文宇: [动画表情]
            微信支付
            微信支付凭证 0.01
        """.trimIndent()
        assertFalse(LocalRegexParser.looksLikeBillText(chatListShot, fromScreenshot = true))

        // 5. Floating banner subtitle shows payMethod + concrete payee when available, without duplicating generic payMethod
        assertEquals("微信支付 · ^善^", com.example.snapledger.notification.BillFloatingBanner.formatBannerSubtitle("微信支付", "^善^"))
        assertEquals("支付宝 · 麦当劳", com.example.snapledger.notification.BillFloatingBanner.formatBannerSubtitle("支付宝", "麦当劳"))
        assertEquals("微信支付", com.example.snapledger.notification.BillFloatingBanner.formatBannerSubtitle("微信支付", "微信支付"))
        assertEquals("支付宝", com.example.snapledger.notification.BillFloatingBanner.formatBannerSubtitle("支付宝", "自动记账"))
        assertEquals("麦当劳", com.example.snapledger.notification.BillFloatingBanner.formatBannerSubtitle("", "麦当劳"))

        // Redesigned banner layout ("购物 -¥0.01" + "微信支付 · ^善^ 撤销" / "微信支付 撤销") is cleanly stripped
        val newBannerWithPayee = """
            支出 收入
            购物 -¥0.01
            微信支付 · ^善^ 撤销
            鸡柳大人
            -22.80
            交易成功
        """.trimIndent()
        val strippedNewBanner = LocalRegexParser.stripSelfBannerLines(newBannerWithPayee)
        assertFalse(strippedNewBanner.contains("0.01"))
        assertEquals(2280L, LocalRegexParser.extractAmountCent(strippedNewBanner))

        val newBannerPayOnly = """
            支出 收入
            购物 -¥0.01
            微信支付 撤销
            鸡柳大人
            -22.80
            交易成功
        """.trimIndent()
        val strippedPayOnly = LocalRegexParser.stripSelfBannerLines(newBannerPayOnly)
        assertFalse(strippedPayOnly.contains("0.01"))
        assertEquals(2280L, LocalRegexParser.extractAmountCent(strippedPayOnly))

        // 6. Window-level non-payment guard blocks ChattingMainUI/LauncherUI while LuckyMoneyNewDetailUI triggers capture
        assertTrue(LiveScreenBillParser.isNonPaymentWindow("com.tencent.mm.ui.chatting.variants.ChattingMainUI"))
        assertTrue(LiveScreenBillParser.isNonPaymentWindow("com.tencent.mm.ui.LauncherUI"))
        assertFalse(LiveScreenBillParser.isNonPaymentWindow("com.tencent.mm.framework.app.UIPageFragmentActivity"))
        assertTrue(LiveScreenBillParser.isDedicatedPaymentResultWindow("com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI"))
        assertTrue(LiveScreenBillParser.hasPaymentCompletionHint("", "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI"))

        // Received WeChat red packet (live OCR and screenshot) records as INCOME under "其它收入"
        val receivedRedPacketOcr = """
            20:34
            青山入我怀的红包
            恭喜发财,大吉大利
            0.01.
            已存入零钱,可直接提现〉
            回复表情到聊天
        """.trimIndent()
        assertTrue(LocalRegexParser.looksLikeBillText(receivedRedPacketOcr, fromScreenshot = true))
        val liveRedPacket = LiveScreenBillParser.parseLiveScreenBill(
            text = receivedRedPacketOcr,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_547_644_000L,
            ruleLookup = { null }
        )
        assertNotNull(liveRedPacket)
        assertEquals(BillType.INCOME, liveRedPacket!!.type)
        assertEquals(1L, liveRedPacket.amountCent)
        assertEquals("微信红包", liveRedPacket.merchant)
        assertEquals("其它收入", liveRedPacket.category)

        val shotRedPacket = LocalRegexParser.parseFallbackDraft(
            text = receivedRedPacketOcr,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_547_645_000L,
            ruleLookup = { null }
        )
        assertNotNull(shotRedPacket)
        assertEquals(BillType.INCOME, shotRedPacket!!.type)
        assertEquals(1L, shotRedPacket.amountCent)
        assertEquals("微信红包", shotRedPacket.merchant)
        assertEquals("其它收入", shotRedPacket.category)

        // 7. Outgoing P2P transfer ("待 xxx 确认收款") is strictly EXPENSE and unified as "微信转账" (no OCR nickname)
        val outgoingTransfer = "待 ^善^ 确认收款\n¥ 0.01\n完成"
        assertTrue(LiveScreenBillParser.isWechatNotificationlessScreen(outgoingTransfer))
        assertTrue(LiveScreenBillParser.isWechatTransferCashierWindow("com.tencent.mm.plugin.remittance.ui.RemittanceUI"))
        assertTrue(LiveScreenBillParser.isWechatTransferResultWindow("com.tencent.mm.framework.app.UIPageFragmentActivity"))
        assertFalse(LiveScreenBillParser.isWechatTransferResultWindow("com.tencent.mm.ui.widget.dialog.k2"))
        assertTrue(LiveScreenBillParser.isWechatReceivedResultWindow("com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI"))
        assertFalse(LiveScreenBillParser.isWechatNotificationlessScreen("支付成功\n^善^（**善）\n¥ 0.01\n完成"))
        val parsedOutgoing = LiveScreenBillParser.parseLiveScreenBill(
            text = outgoingTransfer,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_548_505_000L,
            ruleLookup = { null }
        )
        assertNotNull(parsedOutgoing)
        assertEquals(BillType.EXPENSE, parsedOutgoing!!.type)
        assertEquals(1L, parsedOutgoing.amountCent)
        assertEquals("微信转账", parsedOutgoing.merchant)

        val receivedTransferScreen = """
            20:49
            你已收款，资金已存入零钱
            ¥ 0.01
            零钱余额
            转账时间  2026年12月29日 20:48:25
            收款时间  2026年12月29日 20:49:05
            账单详情
        """.trimIndent()
        val zone = java.time.ZoneId.systemDefault()
        val receivedTs = java.time.LocalDateTime.of(2026, 12, 29, 20, 49, 5).atZone(zone).toInstant().toEpochMilli()
        assertTrue(LiveScreenBillParser.isDedicatedPaymentResultWindow("com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI"))
        assertTrue(LiveScreenBillParser.hasPaymentCompletionHint("", "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI"))
        assertTrue(LiveScreenBillParser.isLivePaymentResultScreen(receivedTransferScreen))
        val parsedReceivedLive = LiveScreenBillParser.parseLiveScreenBill(
            text = receivedTransferScreen,
            sourceApp = "com.tencent.mm",
            occurredAt = receivedTs + 2_000L,
            ruleLookup = { null }
        )
        assertNotNull(parsedReceivedLive)
        assertEquals(BillType.INCOME, parsedReceivedLive!!.type)
        assertEquals(1L, parsedReceivedLive.amountCent)
        assertEquals("微信转账收款", parsedReceivedLive.merchant)
        assertEquals("其它收入", parsedReceivedLive.category)
        assertEquals(receivedTs, parsedReceivedLive.occurredAt)

        // Opening an old received-transfer page (>3 minutes later) must not trigger duplicate live recording
        assertNull(
            LiveScreenBillParser.parseLiveScreenBill(
                text = receivedTransferScreen,
                sourceApp = "com.tencent.mm",
                occurredAt = receivedTs + 600_000L,
                ruleLookup = { null }
            )
        )

        // Manual screenshot of the same received-transfer screen still records INCOME accurately
        val parsedReceivedShot = LocalRegexParser.parseFallbackDraft(
            text = receivedTransferScreen,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = receivedTs + 600_000L,
            ruleLookup = { null }
        )
        assertNotNull(parsedReceivedShot)
        assertEquals(BillType.INCOME, parsedReceivedShot!!.type)
        assertEquals(1L, parsedReceivedShot.amountCent)
        assertEquals("微信转账收款", parsedReceivedShot.merchant)
        assertEquals("其它收入", parsedReceivedShot.category)

        // Real ML Kit OCR samples where "已" is misread as "己" and trailing "钱" is truncated
        val ocrTypoReceived1 = """
            22:31
            你己收款,资金已存入零钱
            0.01
            零线余額
            转账时间  2026年12月29日 22:31:36
            收款时间  2026年12月29日 22:31:50
            账单详情
        """.trimIndent()
        val typoTs = java.time.LocalDateTime.of(2026, 12, 29, 22, 31, 50).atZone(zone).toInstant().toEpochMilli()
        assertTrue(LiveScreenBillParser.isLivePaymentResultScreen(ocrTypoReceived1))
        val parsedTypo1 = LiveScreenBillParser.parseLiveScreenBill(
            text = ocrTypoReceived1,
            sourceApp = "com.tencent.mm",
            occurredAt = typoTs + 1_000L,
            ruleLookup = { null }
        )
        assertNotNull(parsedTypo1)
        assertEquals(BillType.INCOME, parsedTypo1!!.type)
        assertEquals(1L, parsedTypo1.amountCent)
        assertEquals("微信转账收款", parsedTypo1.merchant)
        assertEquals("其它收入", parsedTypo1.category)

        val ocrTypoReceived2 = """
            你己收款,资金己存入零  |账单详
            0.01
            转账时间  2026年12月29日22:31:36
            收款时间  2026年12月29日22:31:50
        """.trimIndent()
        assertTrue(LiveScreenBillParser.isLivePaymentResultScreen(ocrTypoReceived2))
        val parsedTypo2 = LiveScreenBillParser.parseLiveScreenBill(
            text = ocrTypoReceived2,
            sourceApp = "com.tencent.mm",
            occurredAt = typoTs + 1_000L,
            ruleLookup = { null }
        )
        assertEquals(BillType.INCOME, parsedTypo2?.type)
        assertEquals("微信转账收款", parsedTypo2?.merchant)
        assertEquals("其它收入", parsedTypo2?.category)

        // Red packet with "己存入零钱" OCR typo also parses as INCOME
        val ocrTypoRedPacket = "青山入我怀的红包\n0.01\n己存入零钱,可直接提现"
        assertTrue(LocalRegexParser.looksLikeBillText(ocrTypoRedPacket, fromScreenshot = true))
        val parsedTypoRp = LiveScreenBillParser.parseLiveScreenBill(
            text = ocrTypoRedPacket,
            sourceApp = "com.tencent.mm",
            occurredAt = typoTs + 1_000L,
            ruleLookup = { null }
        )
        assertEquals(BillType.INCOME, parsedTypoRp?.type)
        assertEquals("微信红包", parsedTypoRp?.merchant)
        assertEquals("其它收入", parsedTypoRp?.category)
    }

    @Test
    fun `wechat receipt prefers merchant below amount and ignores nav typo and full merchant table row`() {
        val p2pShot = """
            2026年12月31日
            23:57 | 微信
            段小奈、  留言
            SHOUZUO
            主页  O交易详惰
            -3.00
            段小奈、SHOUZUO
            当前状态  支付成功
            收单机构  财付通支付科技有限公司
            支付时间  2026年12月31日 18:51:25
            支付方式  招商银行储蓄卡(1959)
            交易单号  4500000600202612311233231779
            经营单号  10089250098417987142790115182100
        """.trimIndent()

        val parsedP2p = LocalRegexParser.parseFallbackDraft(
            text = p2pShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "ocr",
            occurredAt = 1_798_738_200_000L,
            ruleLookup = { null }
        )
        assertNotNull(parsedP2p)
        assertEquals(300L, parsedP2p!!.amountCent)
        assertEquals("段小奈、SHOUZUO", parsedP2p.merchant)
        assertEquals("微信支付", parsedP2p.payMethod)

        val sevenElevenShot = """
            广东 ELEVEN 7  ♡ 喜欢
            等1万+人喜欢
            附近门店 >
            小程序  前往小程序 >
            服务  会员  O交易详惰
            -26.80
            广东 ELEVEN 7
            当前状态  支付成功
            支付时间  2026年12月31日 22:46:52
            商品  订单:
            130004200126123122464699931108
            商户全称  广东赛壹便利店有限公司
            收单机构  财付通支付科技有限公司
            支付方式  招商银行储蓄卡(1959)
            交易单号  4200003267202612319279641755
        """.trimIndent()

        val parsedSeven = LocalRegexParser.parseFallbackDraft(
            text = sevenElevenShot,
            source = BillSource.SCREENSHOT,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_738_400_000L,
            ruleLookup = { null }
        )
        assertNotNull(parsedSeven)
        assertEquals(2680L, parsedSeven!!.amountCent)
        assertEquals("广东 ELEVEN 7", parsedSeven.merchant)

        // Table rows with leading border noise like "|商户全称  广东蛋立..." must never be accepted as title
        assertNull(LocalRegexParser.cleanCandidateTitle("|商户全称  广东蛋立便利店有限公司", null))
        assertNull(LocalRegexParser.cleanCandidateTitle("主页  O交易详惰", null))
        assertNull(LocalRegexParser.cleanCandidateTitle("服务  会员  O交易详情", null))
    }

    @Test
    fun `wechat pay success upper header extracts merchant above amount and detects green badge pixel`() {
        // Pure WeChat Pay green (#07C160) & slightly lighter anti-aliased green match; gray/red/blue/white reject
        assertTrue(LocalOcrEngine.isWechatPayGreenPixel(0xFF07C160.toInt()))
        assertTrue(LocalOcrEngine.isWechatPayGreenPixel(0xFF2DC874.toInt()))
        assertFalse(LocalOcrEngine.isWechatPayGreenPixel(0xFFFFFFFF.toInt()))
        assertFalse(LocalOcrEngine.isWechatPayGreenPixel(0xFF1677FF.toInt())) // Alipay blue
        assertFalse(LocalOcrEngine.isWechatPayGreenPixel(0xFFE54D42.toInt())) // Promo red
        assertFalse(LocalOcrEngine.isWechatPayGreenPixel(0xFF222222.toInt())) // Text dark gray

        // Simulated cropped upper-header OCR text (with and without icon misread prefix "O ")
        val headerClean = """
            支付成功
            小霞包点
            ¥ 3.00
        """.trimIndent()
        val bill1 = LiveScreenBillParser.parseLiveScreenBill(
            text = headerClean,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_739_700_000L,
            ruleLookup = { null }
        )
        assertNotNull(bill1)
        assertEquals(BillType.EXPENSE, bill1!!.type)
        assertEquals(300L, bill1.amountCent)
        assertEquals("小霞包点", bill1.merchant)
        assertEquals("微信支付", bill1.payMethod)

        val headerWithIconTypo = """
            O 支付成功
            小霞包点
            ¥ 3.00
        """.trimIndent()
        val bill2 = LiveScreenBillParser.parseLiveScreenBill(
            text = headerWithIconTypo,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_798_739_700_000L,
            ruleLookup = { null }
        )
        assertNotNull(bill2)
        assertEquals(300L, bill2!!.amountCent)
        assertEquals("小霞包点", bill2.merchant)
        assertEquals("微信支付", bill2.payMethod)
    }

    @Test
    fun `wechat ocr blocks cashiers dialogs and restricts full screen fallback to notificationless flows`() {
        val blocked = listOf(
            "com.tencent.mm.plugin.wallet_core.ui.WalletPayUI",
            "com.tencent.mm.plugin.wallet.pay.ui.PayUI",
            "com.tencent.mm.plugin.remittance.ui.RemittanceUI",
            "com.tencent.mm.plugin.remittance.ui.RemittanceBusiUI",
            "com.tencent.mm.plugin.offline.ui.WalletOfflineCoinPurseUI",
            "com.tencent.mm.ui.widget.dialog.WcPayCashierDialog",
            "com.tencent.mm.ui.widget.dialog.k2",
            "com.tencent.mm.ui.base.v3",
            "com.tencent.mm.ui.LauncherUI",
            "com.tencent.mm.ui.chatting.variants.ChattingMainUI"
        )
        blocked.forEach { win ->
            assertTrue("Expected blocked: $win", LiveScreenBillParser.isWechatOcrBlockedWindow(win))
        }

        val allowed = listOf(
            "com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoNewUI",
            "com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoUI",
            "com.tencent.mm.plugin.remittance.ui.RemittanceBusiResultUI",
            "com.tencent.mm.plugin.remittance.ui.RemittanceResultNewUI",
            "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            "com.tencent.mm.framework.app.UIPageFragmentActivity"
        )
        allowed.forEach { win ->
            assertFalse("Expected allowed: $win", LiveScreenBillParser.isWechatOcrBlockedWindow(win))
        }

        // Dedicated result windows never get blocked even if a substring overlaps
        assertTrue(LiveScreenBillParser.isDedicatedPaymentResultWindow("com.tencent.mm.plugin.remittance.ui.RemittanceBusiResultUI"))

        // Notificationless-only windows skip the green-badge header crop
        assertTrue(LiveScreenBillParser.isWechatNotificationlessOnlyWindow("com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI"))
        assertTrue(LiveScreenBillParser.isWechatNotificationlessOnlyWindow("com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI"))
        assertTrue(LiveScreenBillParser.isWechatNotificationlessOnlyWindow("com.tencent.mm.plugin.remittance.ui.RemittanceResultNewUI"))
        assertFalse(LiveScreenBillParser.isWechatNotificationlessOnlyWindow("com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoNewUI"))
        assertFalse(LiveScreenBillParser.isWechatNotificationlessOnlyWindow("com.tencent.mm.plugin.remittance.ui.RemittanceBusiResultUI"))
        assertFalse(LiveScreenBillParser.isWechatNotificationlessOnlyWindow("com.tencent.mm.framework.app.UIPageFragmentActivity"))

        // Full-screen fallback OCR is forbidden on standard payment success screens and unarmed UIPageFragmentActivity
        assertTrue(LiveScreenBillParser.allowWechatNotificationlessFallback("com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI", remittanceTransferArmed = false))
        assertTrue(LiveScreenBillParser.allowWechatNotificationlessFallback("com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI", remittanceTransferArmed = false))
        assertTrue(LiveScreenBillParser.allowWechatNotificationlessFallback("com.tencent.mm.framework.app.UIPageFragmentActivity", remittanceTransferArmed = true))
        assertFalse(LiveScreenBillParser.allowWechatNotificationlessFallback("com.tencent.mm.framework.app.UIPageFragmentActivity", remittanceTransferArmed = false))
        assertFalse(LiveScreenBillParser.allowWechatNotificationlessFallback("com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoNewUI", remittanceTransferArmed = true))
        assertFalse(LiveScreenBillParser.allowWechatNotificationlessFallback("com.tencent.mm.plugin.remittance.ui.RemittanceBusiResultUI", remittanceTransferArmed = true))
    }
}
