# SnapLedger 账单识别与自动化规则手册

本文件完整记录 SnapLedger（回声账单）的通知监听、无障碍监测、截屏 OCR、字段清洗、去重合并与忽略规则，作为日常维护、排错与回归测试的唯一事实基准。

> 每次修改识别规则时，请同步更新本文档并在 [LedgerCoreTest.kt](app/src/test/java/com/example/snapledger/LedgerCoreTest.kt) 中补充对应单测。

---

## 一、核心产品约定（改动前必看）

1. **付款提醒绝不为拿店名等慢速 OCR**：通知能直接拿到店名（或通过无障碍节点 `<30ms` 读到）就显示；如果必须靠截屏 OCR 才能拿到，直接立刻弹通用支付方式（如 `微信支付`），保证付款后约 `0.1s` 秒弹。
2. **重复识别与补全必须静默**：
   - 仅首次新建账单（`INSERTED`）弹窗并震动/提示音；
   - 补全已有账单（`ENRICHED`）仅在该账单弹窗还停在屏幕上时原地静默刷新文字，绝不二次弹窗或再响；
   - 完全重复（`UNCHANGED`）彻底静默。
3. **悬浮弹窗展示格式**（[BillFloatingBanner.kt](app/src/main/java/com/example/snapledger/notification/BillFloatingBanner.kt)、[BillNotifier.kt](app/src/main/java/com/example/snapledger/notification/BillNotifier.kt)）：
   - 主标题：消费分类（如 `购物`、`餐饮`、`其它收入`）；
   - 副标题：`支付方式`（如 `微信支付`、`支付宝-花呗`），若有具体商户/昵称则拼成 `支付方式 · 具体对象`（如 `微信支付 · ^善^`、`支付宝-花呗 · 广州市勇创饮食管理有限公司`）。
4. **防误触拦截优先做在页面结构层**：通过底部导航栏坐标判定一级页面、通过付款成功页核心头部截断丢弃底部广告，避免在正文里堆宽泛黑名单词把正常动账误杀。

---

## 二、三条本地采集通道总览

自动识别链路完全纯本地运行（正则 + 本地 ML Kit OCR），**不调用云端 AI，不因等待网络而延迟弹窗**。

```mermaid
flowchart LR
    N["1. 通知栏监听<br/>BillNotificationService"] --> P["BillPipeline<br/>忽略检查 / 解析 / 去重"]
    A["2. 无障碍前台监测<br/>PaymentAccessibilityService"] --> P
    S["3. 截屏监听<br/>瞬时节点 + ScreenshotObserver"] --> P
    P --> D["BillDeduplicator<br/>INSERTED / ENRICHED / UNCHANGED"]
    D -->|INSERTED| B["弹窗 / 通知提示"]
    D -->|ENRICHED| U["弹窗在屏则原地静默刷新"]
    D -->|UNCHANGED| X["完全静默"]
```

| 通道 | 入口文件 | 适用场景 | 典型耗时 |
|---|---|---|---|
| **通知栏** | [BillNotificationService.kt](app/src/main/java/com/example/snapledger/collector/BillNotificationService.kt) | 微信支付、支付宝、云闪付、银行 App / 短信动账通知（主力付款入口，一律直接秒弹） | ~0.1s |
| **无障碍前台** | [PaymentAccessibilityService.kt](app/src/main/java/com/example/snapledger/collector/PaymentAccessibilityService.kt) | 微信支付成功页上半屏绿标极速 OCR（`720px` 缩放）、无系统通知的微信页面（好友转账、收款、抢红包）极速 OCR，以及有节点页面的直读与详情页静默补全 | 节点 ~0.1s / 极速 OCR ~0.25~0.4s |
| **用户截屏** | [PaymentAccessibilityService.kt](app/src/main/java/com/example/snapledger/collector/PaymentAccessibilityService.kt) + [ScreenshotObserver.kt](app/src/main/java/com/example/snapledger/collector/ScreenshotObserver.kt) | 手动截图记账、截图补全订单详情 | 瞬时 ~0.2~0.7s |

---

## 三、通道 1：通知栏识别规则

入口：[BillNotificationService.kt](app/src/main/java/com/example/snapledger/collector/BillNotificationService.kt) → [BillPipeline.kt](app/src/main/java/com/example/snapledger/domain/BillPipeline.kt) `processNotificationText`

1. **监听范围**：微信、支付宝、云闪付、系统短信及主流银行 App（共 22 个包名）；自动忽略分组汇总通知（`FLAG_GROUP_SUMMARY`）和常驻通知（`FLAG_ONGOING_EVENT`）。
2. **文本拼接**：按 `title`、`bigText/text`、`subText`、`summaryText`、`ticker`、`EXTRA_MESSAGES` 去重拼接。
3. **忽略校验**：先执行 `LocalRegexParser.matchIgnoreKeyword`，命中用户忽略词直接跳过（默认忽略词已精简为 `花呗还款`、`余额宝转入`，已移除与真实定投通知不匹配的 `蚂蚁财富`；`SettingsStore` v3 会自动迁移未改过旧 3 项默认值的安装）。
4. **通用通知的前台节点协同（极速，不走 OCR）**：
   - 当通知解析出的商户仅为通用名称（如 `微信支付` / `支付宝`）且处于亮屏解锁、当前前台正是该支付 App 时，调用 `PaymentAccessibilityService.enrichGenericNotificationFromForeground`。
   - **仅读取无障碍节点（~10–30ms）**，并有 3 秒结果缓存；要求前景金额与收支方向完全一致才合并，绝不触发慢速 OCR 阻塞通知弹窗。

---

## 四、通道 2：无障碍窗口与自动抓屏规则

入口：[PaymentAccessibilityService.kt](app/src/main/java/com/example/snapledger/collector/PaymentAccessibilityService.kt) + [LiveScreenBillParser.kt](app/src/main/java/com/example/snapledger/domain/LiveScreenBillParser.kt)

### 4.1 监听范围与窗口分类

仅监听 `com.tencent.mm`（微信）、`com.eg.android.AlipayGphone`（支付宝）、`com.unionpay`（云闪付）。

| 窗口类别 | 匹配类名（子串忽略大小写） | 行为说明 |
|---|---|---|
| **收银台窗口**<br>`cashierWindowClasses` | `WalletPayUI`、`PayUI`、`MspContainerActivity`、`FlyBirdWindowActivity`、`CashierActivity`、`RemittanceUI` | 进入后武装 `paymentArmedUntilMs = now + 45s`，表示接下来 45 秒内可能进入支付结果页。（注：`RemittanceBusiUI` 已移除，避免扫个人收款码后慢速 OCR 重复触发） |
| **专用结果窗口**<br>`dedicatedPaymentResultWindowClasses` | `WalletOrderInfoNewUI`、`WalletOrderInfoUI`、`RemittanceBusiResultUI`、`RemittanceResultNewUI`、`RemittanceResultUI`、`RemittanceDetailUI`、`LuckyMoneyDetailUI`、`LuckyMoneyNewDetailUI`、`LuckyMoneyBeforeDetailUI`、`PayResultActivity`、`ResultPageActivity` | 无需经过收银台也视为支付/收款结果上下文（例如直接点开转账收款或抢红包），且永不被微信 OCR 拦截 |
| **微信 OCR 拦截窗口**<br>`isWechatOcrBlockedWindow` | `WalletPayUI`、`PayUI`、`CashierActivity`、`WcPayCashier`、`RemittanceUI`、`RemittanceBusiUI`、`WalletOfflineCoinPurseUI`、`WalletOfflineEntranceUI`、`MallIndexUI`、`WalletIndexUI`、`WalletBalanceManagerUI`、`WalletLqtDetailUI`、含 `Dialog`/`.dialog.` 类及混淆短弹窗类（`^[a-z]{1,2}\d*$`，如 `k2`/`v3`） | 禁止在收银台、密码/转圈弹窗、付款码页与钱包主页白拍，确保系统 1s `takeScreenshot` 冷却额度完全留给真正的支付完成页 |
| **非支付拦截窗口**<br>`nonPaymentWindowClasses` | `LauncherUI`、`ChattingMainUI`、`ChattingUI`、`BaseScanUI`、`ImagePreviewUI`、`LocalMediaPickerUI` | 窗口切换进入时立刻清零 `paymentArmedUntilMs = 0` 和 `remittanceTransferArmedUntilMs = 0`，彻底防止在聊天页/公众号卡片误记账 |
| **一级底部导航栏拦截**<br>`hasBottomPrimaryNavBar` | 坐标位于屏幕底部 `14%` 内：支付宝出现 `我的` + 任一兄弟标签（`理财 / 首页 / 消息 / 视频 / 生活 / AI / 新动态`）；微信出现 `我` + 至少 2 个兄弟标签（`微信 / 通讯录 / 发现`） | 直接识别为一级页面（首页/理财/动态/我的），立刻解除收银台等待并跳过，避免误记首页消息卡片 |
| **支付宝强结果页放行**<br>`isStrongAlipayStandaloneResult` | 无底部导航栏，且同时满足：独立完成标题（`支付成功/付款成功/交易成功` 等）+ 有效金额 + 带标签的 `交易方式 / 付款方式 / 支付方式` 行 | 即使付款超过 45s 或走了未收录的收银台类名，也可直接识别（仍受历史/消息/聊天排除规则约束） |
| **系统浮层保护**<br>`isSystemOverlayPackage` | `com.android.systemui`、截屏浮层、输入法 | 浮层出现时不覆盖 `lastForegroundAppPkg` 与 `lastWindowClass`，避免顶部悬浮通知横幅把当前支付页状态顶掉 |

> **关键特性**：小米/澎湃系统上微信（含双开微信 `u999`）的支付/转账/收款页面通常返回 **0 个无障碍节点**（日志显示 `窗口无节点`），这类页面需要依赖下方的「无节点自动抓屏 OCR」。

### 4.2 自动抓屏 OCR 触发与节流规则（Android 11+，仅限微信无节点场景）

1. **严格限定范围与两段式极速识别**：
   - 仅当来源为 `com.tencent.mm`、无障碍节点为空（`nodeText.isBlank()`）且当前窗口未命中 `isWechatOcrBlockedWindow` 时，对以下微信页面触发后台极速 OCR（支付宝、云闪付及所有有节点页面一律不触发后台自动 OCR）：
     - **微信支付成功页（优先，上半屏裁剪 + `720px` 缩放 + 绿标像素校验）**：在专用支付结果窗口（`isDedicatedPaymentResultWindow`）或收银台武装期（`paymentArmedUntilMs` 内且未被 `isWechatOcrBlockedWindow` 拦截）触发。先调用 `LocalOcrEngine.recognizeWechatPaySuccessHeader` **只裁剪屏幕顶部 `5%～45%` 区域并按比例缩放至宽度 `720px`**（避开状态栏，砍掉底部「摇一摇，有优惠」等广告区）做极速 OCR；定位到「支付成功 / 付款成功」后，检测其**左侧紧邻像素**是否命中微信支付标志绿色（`#07C160` 附近，无前导误字时严格只扫文字左侧，避免误判绿字本身）。绿标校验通过且含有效金额时直接入账（商户取金额上方一行，兼容图标被误认成 `O/V/✓` 前缀）。**普通支付成功页若过渡帧未命中，绝不补跑全屏兜底 OCR**，避免占用 ML Kit 队列与刷满冷却锁。
     - **微信无通知场景（`isWechatNotificationlessOnlyWindow` / `allowWechatNotificationlessFallback`）**：仅对**微信收款 / 抢红包**（`isWechatReceivedResultWindow`）、`RemittanceResult*` 以及从 `RemittanceUI` 武装 45s 后进入的**微信发出转账**（`isWechatTransferResultWindow`）执行 `720px` 缩放全屏 OCR 并仅接受 `isWechatNotificationlessScreen`；无绿标的专用收款/红包/转账结果页直接跳过上半屏绿标检测。
2. **抓屏线程、触发时机与防白拍**：
   - `accessibility_payment_service.xml` 事件节流 `notificationTimeout="30"`；窗口切换初检 `50ms`，新窗口首次抓屏等待 `100ms`（合计约 `150ms` 等首帧稳定渲染，避免拍白屏罚等冷却），同窗复扫等待 `40ms`。
   - `takeScreenshot` 回调切到 `Dispatchers.Default.asExecutor()` 后台线程完成 `HardwareBuffer` → 软件 `Bitmap` 拷贝，不阻塞主线程。
   - 切入新的专用结果窗口（`isDedicatedPaymentResultWindow`）时取消旧窗口排队中的等待任务，立即响应新窗口。
   - 受 Android 系统限制，两次 `takeScreenshot` 最小间隔冷却为 `1050ms`（`lastAutoScreenshotAtMs`）；真正调用前二次校验 `isWechatAutoOcrWindow`，防止转圈弹窗白拍。
   - **失败重试**：遇到 `ERROR_TAKE_SCREENSHOT_SECURE_WINDOW`（`280ms`）或 `ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT`（`1050ms`）最多重试 2 次。
3. **冷却防重（`recentCapturedSignatures`）**：
   - 签名键为 `sourceApp|amount|txId`（无单号时用统一标识 `微信转账` / `微信转账收款` / `微信红包` / 商户名），不受状态栏时间、电量或昵称 OCR 抖动影响；
   - 收银台武装期内冷却 `15s`，非武装期（普通停留）冷却 `10 分钟`。

### 4.3 单笔账单详情页静默补全

- 当用户打开支付宝/微信「账单详情」页且无障碍节点可读时，命中 `LiveScreenBillParser.isSingleBillDetailScreen`（≥2 个详情锚点、含时间或单号锚点、且最多 1 个带正负号金额行，排除多条历史账单列表）。
- 调用 `BillPipeline.tryEnrichExistingFromDetailScreen`：**只补全已有账单，绝不新建账单，绝不弹窗或震动**。

---

## 五、通道 3：用户截屏与 OCR 清洗规则

入口：[PaymentAccessibilityService.kt](app/src/main/java/com/example/snapledger/collector/PaymentAccessibilityService.kt) `triggerInstantScreenshotCapture` + [ScreenshotObserver.kt](app/src/main/java/com/example/snapledger/collector/ScreenshotObserver.kt) + [LocalOcrEngine.kt](app/src/main/java/com/example/snapledger/domain/LocalOcrEngine.kt)

### 5.1 瞬时截屏与相册监听协同防重（单通道 OCR）

- 用户触发截屏动画时，无障碍侧立刻标记 `BillPipeline.markInstantScreenshotStarted(triggerAtMs)`，**仅尝试读取无障碍节点文本**（且要求提取出明确商户 `requireConcreteMerchant = true`）；**不再调用 `takeScreenshot` 直连 OCR**，彻底避免截屏动画未消退导致的糊图乱码，以及与相册监听竞态产生「一图两账」。
- 节点不可用或无明确商户时，统一交由 `ScreenshotObserver` 读取系统落盘的高清截图文件执行唯一一次 OCR。
- `ScreenshotObserver` 监听到相册写入新截屏时，调用 `BillPipeline.shouldSkipForInstantScreenshot(dateAddedSec)`：
  - 若 `±5 秒` 内无障碍节点瞬时识别已成功，直接跳过；
  - 若节点读取仍在执行中（`inFlight`），最多等待 `1.5s` 待其完成后再决定是否跳过，避免同一张截图并发记账两次。

### 5.2 图片解码与自身弹窗剔除（三重防线）

为避免把 SnapLedger 自己弹出的上一笔悬浮窗金额认进下一张截图，设置了三道防线：

1. **分辨率保护**（`LocalOcrEngine.decodeSubsampledBitmap`）：仅当宽 `>= 1800` 且高 `>= 3200` 时才下采样，保持常规 1080p 手机截屏（如 `1120×2436`）原分辨率识别，防止小符号（`¥`、`**`）糊掉。
2. **第一道（坐标带过滤）**：`BillFloatingBanner.activeOverlayZone(atMs)` 记录悬浮窗实际占用的顶部 Y 比例（含 `1.5s` 时间戳提前容差与 `3.5s` 消失后缓冲），在相册图片 OCR 与微信上半屏裁剪 OCR 时直接过滤落在 `overlayZone` 内的识别行（不隐藏窗口、不闪烁）。
3. **第二道（OCR 视觉行结构剔除）**：`LocalOcrEngine.filterAndReconstructRows` 在屏幕顶部 `38%` 区域内定位含 `撤销` + 支付方式/分隔符或 `支出 收入` 的行，连同上方金额行整块剔除（最大向上兜底 `5.2x` 行高）。
4. **第三道（纯文本兜底剥离）**：`LocalRegexParser.stripSelfBannerLines` 在所有解析入口前清除残留的自身弹窗行（支持旧版状态文案、新版 `支出 收入 / 分类 ±¥金额 / 支付方式 撤销` 以及系统降级横幅通知）；其中新版含 `撤销` 的元数据行匹配**严格限制在文本前 10 行**，避免误删正文底部的金额行。

---

## 六、文本解析与字段清洗规则

入口：[LocalRegexParser.kt](app/src/main/java/com/example/snapledger/domain/LocalRegexParser.kt) + [LiveScreenBillParser.kt](app/src/main/java/com/example/snapledger/domain/LiveScreenBillParser.kt)

### 6.1 固定识别优先级

1. **第一优先级：平台识别（美团优先，覆盖饿了么 / 淘宝 / 天猫 / 拼多多 / 京东 / 抖音）**
   - 通过四重信号独立判定平台归属，**绝不因顶部商户大标题受图标干扰产生 OCR 误字（如 `美团` → `美姜团`）而中断**：
     1. `商品说明` 平台标识（如 `-美团App-`、`-美团 App-`、`-美团`、`美团外卖`、`饿了么-` 等，兼容各类破折号与空格）；
     2. `收款方全称 / 商户全称` 主体名（如 `北京三快在线科技有限公司` → `美团`，`拉扎斯` → `饿了么`，`寻梦` → `拼多多`）；
     3. 顶部大标题规范名（`normalizePlatformName`）；
     4. 来源 App 包名（如 `com.sankuai.meituan` → `美团`）。
   - **平台账单商品名提取规则（以美团为例）**：
     - 原始 `商品说明` 形如：`鸡柳大人（锐丰广场店）-美团App-26122711100300001302897521793307`
     - **只保留最前面的干净商户/商品名称**：`鸡柳大人`
     - 剔除首个平台/单号分隔符及之后全部内容（`-美团App-...`、`-美团 App-...`、`—美团...`、`-261227...`）
     - 剔除分店括号（`(...)` / `（...）` 及截断的未闭合括号）与末尾件数（`共X件`）
     - 提取成功后清空 `summary`（防止编辑页拼接原始单号），并写入 `platformTag = "美团"`
     - 若 `商品说明` 仅含平台单号无具体店名（如 `美团订单-261226...`），自动将顶部 OCR 误字（如 `美姜团`）修正为规范平台名 `美团`
   - **非支付 App 复杂订单页**（如美团外卖详情/物流页截屏，无标准支付凭证字段）：统一记为 `<平台>账单` 并给默认分类。
   - 备注：`detectOrderPlatform` 用于列表展示兜底时，按「`merchant` 前缀 → 顶部标题 → 来源 App → `rawText` 商户全称 → `summary` 平台提示」顺序判定，避免与解析阶段的 `resolvePlatformMerchant` 混淆。

2. **第二优先级：金额匹配（`extractAmountCent`）**
   - 优先匹配 `实付款 / 实付 / 应付 / 合计 / 总计` 行的最终实付金额（自动剥离同行内 `已优惠 / 立减`）；
   - 其次过滤 `原价 / 划线价 / 满减 / 红包抵扣 / 配送费 / 打包费 / 优惠 / 奖励 / 倒计时` 等噪声行后，按显式金额符号（`¥`、`±金额`、两位小数）提取。

3. **第三优先级：收支方向判定（`detectType`）**
   按以下严格顺序判定：
   1. 退款完成词（`退款成功 / 已退款 / 退款到账 / 退回 / 冲正`，排除 `申请退款 / 极速退款`）→ `REFUND`；
   2. 独立负号金额行（`-22.80`）→ `EXPENSE`；
   3. 独立正号金额行（`+22.80`）→ `INCOME`；
   4. 发出微信转账（`待 xxx 确认收款` / `待对方确认收款` / `你发起了一笔转账`，且不含收款存入零钱特征）→ 强制 `EXPENSE`（防止其中的「收款」二字被误判为收入）；
   5. 支出强词（`支付成功 / 付款成功 / 交易成功 / 扣款 / 消费 / 实付` 等）→ `EXPENSE`；
   6. 收入词（`收款 / 到账 / 入账 / 转入 / 工资 / 已存入零钱 / 存入零钱` 等）→ `INCOME`；
   7. 默认 → `EXPENSE`。

4. **时间提取优先级（`extractOccurredAtMillis`）**
   - `收款时间 / 到账时间` 最高优先（避免收款页同时有 `转账时间` 和 `收款时间` 时取错成旧时间）；
   - 其次带标签完整时间（`支付时间 / 创建时间 / 交易时间 / 转账时间` 等，兼容 ML Kit 漏掉日期与时间之间的空格）；
   - 其次无标签完整时间 → `今天/昨天 HH:mm` → `MM月dd日 HH:mm` → 采集当前时间。

5. **支付方式细分（`detectPayMethod`）**
   - 支付宝页面仅从带标签的行（`交易方式 / 付款方式 / 支付方式`，兼容同行或下一行）读取资金来源，去掉括号尾号与金额，统一「借记卡」为「储蓄卡」，拼成 `支付宝-花呗`、`支付宝-余额`、`支付宝-余额宝`、`支付宝-招商银行储蓄卡` 等格式；若拿不到具体方式（或值为 `支付宝` 本身）则保持 `支付宝`。
   - 兜底商户名一律只取渠道名（`payChannelOf`，如 `支付宝`），不会把 `支付宝-花呗` 当成商户名。

### 6.2 微信特殊场景专项规则

| 场景 | 识别特征与 OCR 容错 | 解析结果 | 特殊保护 |
|---|---|---|---|
| **个人收款码付款** | 匹配脱敏昵称 `^善^（**善）`（`extractMaskedPersonalPayeeNickname`），兼容 ML Kit 把 `**` 认成 `*“`、`¥ 0.01` 认成 `*0.01`、与 `完成` 粘连成同行；顶部被横幅遮挡 `支付成功` 时可由 `isMaskedPayeeCompletionScreen` 放行 | 商户：`^善^`（仅留昵称）；副标题：`微信支付 · ^善^`；支出 | 仅匹配括号内带 `*` 的个人脱敏格式，不误伤 `汇潮记(萝岗店)` |
| **微信发出转账** | 匹配 `待 xxx 确认收款`（`wechatP2pTransferRegex`），不再提取易认错的微信昵称 | 商户：**`微信转账`**；类型：**支出 `EXPENSE`**；摘要：`微信支付转账` | 显式阻断「收款」关键字误判为收入 |
| **微信收到转账** | 同时命中 `wechatReceivedTransferRegex`（`你[已己]收款`）与 `wechatDepositedToWalletRegex`（`[已己]存入零钱` 或 `资金[已己]存入零`），兼容 ML Kit 高频把 `已` 认成 `己` 及末尾漏 `钱` | 商户：**`微信转账收款`**；类型：**收入 `INCOME`**；分类：`其它收入`；时间取 `收款时间` | 1. 豁免底部 `账单详情` 按钮拦截；<br>2. 实时页若 `收款时间` 距今超过 **3 分钟**则跳过，防止翻看旧转账重复记账 |
| **微信收到红包** | 命中 `xxx的红包` + `wechatDepositedToWalletRegex`（`已/己存入零钱`），不再提取易认错的发红包人昵称 | 商户：**`微信红包`**；类型：**收入 `INCOME`**；分类：`其它收入` | 同上，受 3 分钟时效保护 |
| **微信支付成功页（实时自动识别）** | 上半屏裁剪（`5%～45%`、按比例缩放到宽 `720px`）+「支付成功 / 付款成功」左侧微信绿标像素校验（`#07C160` 附近），兼容图标被 OCR 误认成 `O/V/✓` 前缀 | 商户：金额**正上方**那一行（如 `小霞包点`）；支付方式：`微信支付`；支出 | 完全砍掉底部「摇一摇，有优惠」等广告区；绿标校验阻断普通聊天/文章中的“支付成功”误触发；禁止在收银台/密码窗/付款码页白拍；过渡帧未命中绿标时绝不补跑全屏 OCR |
| **微信账单详情页截图（交易详情）** | 判定为微信账单页（来源微信或含 `财付通 / 微信支付 / 当前状态 / 收单机构 / 发起群收款` 且非支付宝）；导航行模糊过滤 `主页 / 会员 / 服务 / 交易详情 / 交易详惰` 并剥离图标误认 `O/0/Q/@` | 商户：**永远优先取金额正下方一行**（如 `段小奈、SHOUZUO`、`广东 ELEVEN 7`）；支付宝账单仍优先取金额上方 | 微信账单不用「商户全称」兜底或校验；候选标题直接过滤含 `商户全称 / 收款方全称 / 收单机构` 或表格字段前缀的行（并剥离边框 `|` 噪点） |
| **微信聊天列表拦截** | 截屏顶部含 `微信(数字)` 且无单笔强特征（`支付成功 / 账单详情 / 交易单号` 等） | 拒绝识别 | 防止聊天列表里露出 `微信支付凭证 0.01` 摘要被误记 |

### 6.3 付款成功页头部截断与非支付页面排除（`LiveScreenBillParser`）

1. **付款成功页头部截断（`cleanScreen`）**：
   - 在非账单详情页（不含 `账单详情 / 交易单号 / 商户单号 / 商品说明 / 收款方全称 / 支付时间` 等字段）且上方出现独立完成标题时：
     - 遇到 `支付有礼 / 付款有礼 / 支付成功有礼` 立即截断；
     - 在已看到金额后，读完 `交易方式 / 付款方式 / 支付方式` 行（若为纯标签行则连同下一行值一起保留），**立即丢弃后续全部营销/广告区域**，不受广告改名影响。
2. **实时无障碍/自动抓屏排除清单**：
   - 除收款入账页豁免 `账单详情` 外，包含以下特征一律拦截：
     - 历史列表/详情：`全部账单`、`账单详情`、`交易详情`、`交易单号`、`商户单号`、`转账单号`、`订单号`；
     - 聊天/首页：`相册`、`视频通话`、`你发起了一笔转账`、`朋友圈`、`通讯录`、`最近消息`、`服务通知`、`支付消息`、`交易提醒`；
     - 首页独有网格词（命中 ≥2 个即拦截，已移除易出现在店铺/广告中的 `蚂蚁保 / 闪购 / 秒杀 / 理财 / 基金 / 常用`）：`扫一扫`、`收付款`、`卡包`、`市民中心`、`视频号`、`淘票票`、`菜鸟`、`发现`；
     - 相对历史时间：`X分钟前 / X小时前 / X天前`；
     - 外卖/电商配送与售后页：`致电骑手`、`查看物流`、`确认收货`、`申请售后`、`再来一单`、`配送地址` 等；
     - 仍在收银台未付款态：`请输入支付密码`、`确认支付`、`立即付款`、`向商家付款` 等。

---

## 七、去重、合并与忽略规则

入口：[BillDeduplicator.kt](app/src/main/java/com/example/snapledger/domain/BillDeduplicator.kt)

1. **商户具体度分级（`merchantSpecificity`）**：
   - `0`：通用名称（`微信支付`、`支付宝`、`自动记账`、`待 AI 精修`、`花呗`、`零钱` 等）
   - `1`：平台名（`美团`、`淘宝`、`京东`、`拼多多`、`抖音`、`饿了么`、`天猫`）
   - `2`：具体商户/个人昵称（`鸡柳大人`、`^善^`、`微信转账收款`、`麦当劳`）
   - 合并时高具体度永远覆盖低具体度，并清理残留金额尾巴。
2. **去重规则（`upsert`）**：
   - **交易单号全局查重**：提取到相同单号、同金额且**同收支类型**（`type`）时，跨任意时间归为同一笔；全额退款即使沿用原单号也不与支出合并；
   - **时间窗查重**：同金额、同收支类型候选账单按以下合并：
     - 任一方为手动截屏/分享 → **`±60 秒`（1 分钟）** 内合并；若双方均具备具体商户名（具体度 `2`）且明显不是同一家店，则不合并；
     - 历史残留草稿 → `±60 秒` 内合并（新采集账单均已纯本地直出，不再产生草稿）；
     - 双方均为无障碍且商户相同或任一方为通用名 → **`±15 秒`** 内合并；
     - 同来源同 App 通知 → **`<= 3 秒`** 合并（超过 3 秒保留两笔，避免连续买两杯同价饮料被吞单）；
     - 自动跨来源（通知 + 无障碍）→ **`±20 秒`** 内合并。
3. **三态结果（`UpsertAction`）**：
   - `INSERTED`：新入账 → 弹窗提示；
   - `ENRICHED`：已有账单被补全了商户/分类/支付方式 → 仅原地静默刷新已显示的弹窗；
   - `UNCHANGED`：商户、分类、`payMethod`、金额及草稿状态均无变化 → 完全静默。
4. **详情页静默补全（`enrichExistingFromDetail`）**：
   - 窗口 `±180 秒`，严禁修改手动记账（`MANUAL`），严禁跨不同交易单号合并，且要求新商户具体度严格高于旧记录（或清理旧记录尾缀金额）。
5. **自动忽略规则（`matchIgnoreKeyword`）**：
   - 在通知、无障碍节点、自动抓屏 OCR、截屏导入四处入口均会检查；匹配不区分大小写，且会先剔除零宽空格 `\u200B`。

---

## 八、排障速查表（识别失败 / 误记 / 慢了怎么查）

连接手机后，可直接运行以下命令拉取回声账单的实时调试日志（也可不插线，直接在 App 设置页查看最近 14 条内存诊断日志 `getRecentDiagnosticLogs`）：

```powershell
adb logcat -d -v time -s SnapLedgerA11y:D SnapLedgerOCR:D SnapLedgerIgnore:D | Select-Object -Last 80
```

| 现象 | 最常见原因 | 日志关键字 | 优先检查文件 |
|---|---|---|---|
| **付款/定投设了忽略词但还是记账了** | 通知栏实际文案里不含你填的词（如支付宝定投通知只有 `基金定投`，没有 `蚂蚁财富`） | 未见 `SnapLedgerIgnore` 命中日志 | 先看通知原文，或用 `adb shell dumpsys notification --noredact` 核对真实通知正文 |
| **微信收款/红包没弹出或延迟好几秒** | 1. 微信返回 `窗口无节点`，走了 OCR；<br>2. ML Kit OCR 识别错字（如 `已`→`己`、`¥`→`*`）导致规则未命中；<br>3. 超过 3 分钟历史收款保护 | `窗口无节点`、`微信绿标头部OCR入账(xxxms/窗口)`、`OCR未命中结果页`、`Auto takeScreenshot failed` | [LiveScreenBillParser.kt](app/src/main/java/com/example/snapledger/domain/LiveScreenBillParser.kt)、[PaymentAccessibilityService.kt](app/src/main/java/com/example/snapledger/collector/PaymentAccessibilityService.kt) |
| **聊天页 / 公众号 / 非付款页误记账** | 前一个页面武装了 45 秒收银台，切回非支付窗口未清零 | `检测到收银台` + `OCR补全入账` 对应窗口名 | 检查该窗口是否应加入 `nonPaymentWindowClasses` 或 `isWechatOcrBlockedWindow`（[LiveScreenBillParser.kt](app/src/main/java/com/example/snapledger/domain/LiveScreenBillParser.kt)） |
| **截图时把上一笔悬浮窗金额认进去了** | 截屏发生时悬浮窗仍在顶层，且 OCR 样式变化绕过了三道剔除防线 | `SnapLedgerOCR` 的 `preview=[...]` 里出现上一笔金额或 `撤销` | [LocalOcrEngine.kt](app/src/main/java/com/example/snapledger/domain/LocalOcrEngine.kt)、[LocalRegexParser.kt](app/src/main/java/com/example/snapledger/domain/LocalRegexParser.kt) `stripSelfBannerLines` |
| **同一笔账单弹两次或重复入账** | 瞬时截屏与相册监听未命中 5 秒握手，或两次识别的时间/收支方向不同导致未合并 | `action=INSERTED` 出现两次 | [BillPipeline.kt](app/src/main/java/com/example/snapledger/domain/BillPipeline.kt)、[BillDeduplicator.kt](app/src/main/java/com/example/snapledger/domain/BillDeduplicator.kt) |
| **转账/收款收支方向反了** | 文案同时包含支出/收入词，触发顺序不对 | `OCR补全入账` / `Image bill parsed` | [LocalRegexParser.kt](app/src/main/java/com/example/snapledger/domain/LocalRegexParser.kt) `detectType` |
