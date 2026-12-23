package com.example.snapledger

import com.example.snapledger.data.BackupCodec
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillSource
import com.example.snapledger.data.BillType
import com.example.snapledger.data.DailySubMode
import com.example.snapledger.data.DEFAULT_CATEGORIES
import com.example.snapledger.data.INCOME_CATEGORIES
import com.example.snapledger.data.MerchantRule
import com.example.snapledger.data.OpenAiBillClient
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
import com.example.snapledger.domain.BillDeduplicator
import com.example.snapledger.domain.LocalRegexParser
import com.example.snapledger.domain.RecurringBillRunner
import com.example.snapledger.ui.computeDonutVisualSweeps
import com.example.snapledger.ui.computeSafeSliceGeometry
import com.example.snapledger.ui.filterBillsForSearch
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
        assertEquals("餐饮", bill.category)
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
        assertEquals("餐饮", parsedWechat.category)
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
        assertEquals("支付宝", parsedFood.payMethod)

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
        assertTrue(LocalRegexParser.isLivePaymentResultScreen(wechatTransferScreen))
        val transferBill = LocalRegexParser.parseLiveScreenBill(
            text = wechatTransferScreen,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_706_020_000L,
            ruleLookup = { null }
        )
        assertNotNull(transferBill)
        assertEquals(BillType.EXPENSE, transferBill!!.type)
        assertEquals(1L, transferBill.amountCent)
        assertEquals("转账 · 青山入我怀", transferBill.merchant)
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
        assertTrue(LocalRegexParser.isLivePaymentResultScreen(alipayResultScreen))
        val alipayBill = LocalRegexParser.parseLiveScreenBill(
            text = alipayResultScreen,
            sourceApp = "com.eg.android.AlipayGphone",
            occurredAt = 1_797_706_050_000L,
            ruleLookup = { null }
        )
        assertNotNull(alipayBill)
        assertEquals(1800L, alipayBill!!.amountCent)
        assertEquals("瑞幸咖啡(萝岗店)", alipayBill.merchant)
        assertEquals("餐饮", alipayBill.category)
        assertEquals("支付宝", alipayBill.payMethod)

        // 3. WeChat Chat screen (Image 1) must NEVER trigger false auto-billing
        val wechatChatScreen = """
            02:47
            ¥0.01
            你发起了一笔转账
            转账
            相册  拍摄  视频通话  位置
            红包  礼物  转账  收藏
        """.trimIndent()
        assertFalse(LocalRegexParser.isLivePaymentResultScreen(wechatChatScreen))

        // 4. Password prompt arms cashier watcher without recording prematurely
        val passwordPrompt = """
            请输入支付密码
            微信支付
            ¥ 19.90
        """.trimIndent()
        assertTrue(LocalRegexParser.hasCashierTriggerHint(passwordPrompt))
        assertFalse(LocalRegexParser.isLivePaymentResultScreen(passwordPrompt))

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
        assertFalse(LocalRegexParser.isLivePaymentResultScreen(billHistoryList))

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
        assertEquals("转账 · 青山入我怀", merged.merchant)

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
        val miniBill = LocalRegexParser.parseLiveScreenBill(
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
        val pendingBill = LocalRegexParser.parseLiveScreenBill(
            text = transferNoHeadline,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_750_010_000L,
            ruleLookup = { null }
        )
        assertNotNull(pendingBill)
        assertEquals(2500L, pendingBill!!.amountCent)
        assertEquals("转账 · 张三", pendingBill.merchant)

        // 9. WeChat Red Packet Received -> INCOME
        val redPacketScreen = """
            小李的红包
            恭喜发财，大吉大利
            8.88元
            已存入零钱，可直接消费
        """.trimIndent()
        val rpBill = LocalRegexParser.parseLiveScreenBill(
            text = redPacketScreen,
            sourceApp = "com.tencent.mm",
            occurredAt = 1_797_750_020_000L,
            ruleLookup = { null }
        )
        assertNotNull(rpBill)
        assertEquals(BillType.INCOME, rpBill!!.type)
        assertEquals(888L, rpBill.amountCent)
        assertEquals("小李的红包", rpBill.merchant)

        // 10. Single WeChat QR Transfer Bill Detail page opened directly via Accessibility (no screenshot)
        assertFalse(LocalRegexParser.isSingleBillDetailScreen(billHistoryList))
        val qrTransferDetail = """
            全部账单
            扫二维码付款-给大塱肠粉店
            -15.00
            当前状态  支付成功
            转账时间  2026年12月20日 12:31:40
            支付方式  零钱
            转账单号  1000050001202612200012345678
        """.trimIndent()
        assertTrue(LocalRegexParser.isSingleBillDetailScreen(qrTransferDetail))
        val detailBill = LocalRegexParser.parseAccessibilityBillDetail(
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
        val alipayNewBill = LocalRegexParser.parseLiveScreenBill(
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
        val alipayDetailBill = LocalRegexParser.parseAccessibilityBillDetail(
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
        val alipayTransferBill = LocalRegexParser.parseAccessibilityBillDetail(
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
        assertFalse(LocalRegexParser.isLivePaymentResultScreen(alipayHomeWithRecentMsg))
        assertFalse(LocalRegexParser.hasPaymentCompletionHint(alipayHomeWithRecentMsg))
        assertNull(
            LocalRegexParser.parseLiveScreenBill(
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
        assertFalse(LocalRegexParser.isLivePaymentResultScreen(isolatedMsgCard))
        assertFalse(LocalRegexParser.hasPaymentCompletionHint(isolatedMsgCard))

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
        assertFalse(LocalRegexParser.isLivePaymentResultScreen(meituanDeliveryTracking))
        assertFalse(LocalRegexParser.hasPaymentCompletionHint(meituanDeliveryTracking))
        assertNull(
            LocalRegexParser.parseLiveScreenBill(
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
        assertFalse(LocalRegexParser.isLivePaymentResultScreen(alipayBillDetail))
        assertFalse(LocalRegexParser.hasPaymentCompletionHint(alipayBillDetail))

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
        assertTrue(LocalRegexParser.isLivePaymentResultScreen(liveScreenAt2212))
        assertEquals(
            LocalRegexParser.extractLiveSignatureKey(liveScreenAt2212, "com.eg.android.AlipayGphone"),
            LocalRegexParser.extractLiveSignatureKey(liveScreenAt2222, "com.eg.android.AlipayGphone")
        )

        // 6. Dedicated payment result window whitelist only accepts true payment result activities
        assertTrue(LocalRegexParser.isDedicatedPaymentResultWindow("com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoNewUI"))
        assertTrue(LocalRegexParser.isDedicatedPaymentResultWindow("com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI"))
        assertFalse(LocalRegexParser.isDedicatedPaymentResultWindow("com.eg.android.AlipayGphone.AlipayLogin"))
        assertFalse(LocalRegexParser.isDedicatedPaymentResultWindow("com.tencent.mm.ui.LauncherUI"))
        assertFalse(LocalRegexParser.isDedicatedPaymentResultWindow("com.xunmeng.pinduoduo.ui.activity.HomeActivity"))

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
        assertTrue(LocalRegexParser.isLivePaymentResultScreen(meituanSuccessWithPromos))
        val meituanPromoBill = LocalRegexParser.parseLiveScreenBill(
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
        assertFalse(LocalRegexParser.isLivePaymentResultScreen(yuebaoPromo))
        val creditPromo = "花呗 额度提升 ¥5000.00"
        assertFalse(LocalRegexParser.isLivePaymentResultScreen(creditPromo))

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

        // 1. User's exact Alipay Ant Fortune daily auto-invest bill detail screen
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
        assertNotNull(LocalRegexParser.matchIgnoreKeyword(antFortuneBill, defaults, enabled = true))
        assertNull(LocalRegexParser.matchIgnoreKeyword(antFortuneBill, defaults, enabled = false))

        // 2. Typical Alipay push notification for fund auto-invest / credit repayment
        assertEquals(
            "定投",
            LocalRegexParser.matchIgnoreKeyword("支付宝：你的标普500定投计划已从余额宝扣款50.00元", defaults)
        )
        assertEquals(
            "花呗还款",
            LocalRegexParser.matchIgnoreKeyword("支付宝：花呗还款成功，金额 1280.00元", defaults)
        )
        assertEquals(
            "余额宝转入",
            LocalRegexParser.matchIgnoreKeyword("支付宝：余额宝转入 500.00元 成功", defaults)
        )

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
}
