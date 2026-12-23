# 回声账单（SnapLedger）

一款基于 **Kotlin + Jetpack Compose** 打造的 Android 无感自动记账应用。  
聚焦国内主流移动支付场景（微信、支付宝、云闪付），坚持**本地解析优先、隐私不出端**，并支持按需接入 OpenAI 兼容大模型进行复杂账单精析。

---

## 核心功能

### 1. 多渠道无感自动记账
- **支付完成页无障碍识别（`PaymentAccessibilityService`）**：仅在微信、支付宝、云闪付支付结果页触发，优先读取页面节点金额与商户，必要时在内存中调用本地 OCR，**不保存相册截图、不读取聊天记录**。
- **系统通知栏监听（`BillNotificationService`）**：监听支付/银行动账通知，自动提取金额、商户与支付方式。
- **截图监听与系统分享记账（`ScreenshotObserver` / `ShareReceiveActivity`）**：支持相册新增支付截图自动识别，或从任意应用将账单图片直接「分享到回声账单」记账。
- **快捷手动记账**：支持随时手动录入支出、收入与退款，并支持自定义收支分类。

### 2. 本地优先 + 可选 AI 精析
- **端侧离线能力**：内置 Google ML Kit 中文 OCR（`LocalOcrEngine`）与本地正则账单解析器（`LocalRegexParser`），不配置任何 API Key 也能完整使用。
- **可选云端 AI 精修**：在设置中填入任意 `https://` OpenAI 兼容接口（Base URL / API Key / Model）后，遇到模糊商户或复杂账单文本时自动通过 `WorkManager`（`AiParseWorker`）后台精析并回填分类。
- **智能排重与规则记忆**：
  - `BillDeduplicator`：跨通知、截图、无障碍多渠道自动合并去重，避免同一笔消费重复记账。
  - 商户分类记忆规则（`MerchantRule`）：修改一次商户分类后自动记住，下次同商户直接归类。
  - 关键词自动忽略：支持配置过滤词，跳过非消费通知或无关截图。

### 3. 完整账务规划与数据掌控
- **统计与检索**：按月收支概览、分类占比统计（`StatsScreen`）、多条件关键词/分类搜索（`BillSearchScreen`）。
- **预算与存钱目标（`PlanScreen`）**：支持设置月度总预算、单笔账单是否计入预算，以及多项目存钱目标进度跟踪。
- **周期固定账单（`RecurringBillsScreen`）**：支持房租、订阅、工资等固定收支自动入账（按天 / 工作日 / 按周 / 按月，支持设置起止日期）。
- **悬浮确认与本地备份**：入账后支持悬浮横幅/通知栏快捷确认或跳转编辑；支持全量账单与规则的 JSON 导入导出（`BackupCodec`），数据完全掌握在本地 SQLite 中。

---

## 技术栈

| 维度 | 技术方案 |
| --- | --- |
| 语言 & UI | Kotlin `2.2.10` · Jetpack Compose（BOM `2026.02.01`）· Material 3 |
| 构建配置 | Android Gradle Plugin `9.5.3` · `minSdk 26` · `compileSdk 37` · Java 11 |
| 本地存储 | 原生 Android SQLite（`LedgerDb`）+ `SharedPreferences` |
| 端侧识别 | Google ML Kit Chinese Text Recognition `16.0.1` |
| 后台调度 | AndroidX WorkManager `2.10.0` · 前台保活服务（`KeepAliveService`） |
| AI 扩展 | 原生 `HttpURLConnection` 对接标准 OpenAI Chat Completions JSON 接口 |

---

## 项目结构

```text
app/src/main/java/com/example/snapledger/
├── MainActivity.kt               # 主入口与深链路由（snapledger://edit）
├── SnapLedgerApp.kt              # 全局初始化与单例管理
├── collector/                    # 多源采集层
│   ├── PaymentAccessibilityService.kt  # 无障碍支付结果页采集
│   ├── BillNotificationService.kt      # 通知栏动账监听
│   ├── ScreenshotObserver.kt           # 相册截图监听
│   ├── ShareReceiveActivity.kt         # 系统分享图片接收
│   └── KeepAliveService.kt             # 前台守护服务
├── domain/                       # 核心解析与调度层
│   ├── BillPipeline.kt                 # 统一采集处理管线
│   ├── LocalOcrEngine.kt               # ML Kit 端侧中文 OCR
│   ├── LocalRegexParser.kt             # 本地规则解析与分类推断
│   ├── BillDeduplicator.kt             # 多源账单智能排重合并
│   └── RecurringBillRunner.kt          # 周期账单自动入账引擎
├── data/                         # 存储与外部接口
│   ├── Models.kt                       # 账单、预算、目标、周期账单、规则模型
│   ├── LedgerDb.kt                     # SQLite 数据库封装
│   ├── SettingsStore.kt                # 应用设置持久化
│   ├── BackupCodec.kt                  # JSON 备份与恢复编解码
│   └── OpenAiBillClient.kt             # OpenAI 兼容接口客户端
├── worker/
│   └── AiParseWorker.kt                # WorkManager 异步 AI 精析任务
├── notification/                 # 悬浮提醒与通知快捷操作
│   ├── BillFloatingBanner.kt
│   ├── BillNotifier.kt
│   └── BillActionReceiver.kt
└── ui/                           # Jetpack Compose 页面与主题
    ├── BillsScreen.kt                  # 账单明细主页
    ├── RecordBillScreen.kt             # 手动记账 / 编辑页
    ├── StatsScreen.kt                  # 收支统计图表
    ├── PlanScreen.kt                   # 月度预算与存钱目标
    ├── RecurringBillsScreen.kt         # 周期账单管理
    ├── BillSearchScreen.kt             # 账单搜索
    ├── CategoriesAndRulesScreen.kt     # 自定义分类与商户记忆规则
    ├── SettingsScreen.kt               # 权限引导、AI 接口与备份设置
    └── EmeraldGlass.kt / theme/        # 界面样式与配色主题
```

---

## 快速构建

1. 使用 **Android Studio** 打开项目根目录，等待 Gradle 同步完成（需 JDK 11+ 与对应 Android SDK）。
2. 或在命令行直接构建 Debug 包：
   ```bash
   ./gradlew assembleDebug
   ```
   Windows PowerShell：
   ```powershell
   .\gradlew.bat assembleDebug
   ```
3. 安装到手机后，可在 App 的「设置」页面按引导开启所需权限：
   - **无障碍服务**（可选）：用于微信/支付宝/云闪付支付完成页自动记账
   - **通知使用权**（可选）：用于监听支付/银行通知自动记账
   - **图片读取权限**（可选）：用于截图自动识别记账
   - **通知权限 & 忽略电池优化**（推荐）：用于记账结果即时提醒与后台稳定运行

---

## 隐私说明

- 所有账单、预算、分类规则均存储在本地 SQLite 数据库中，**无内置云端服务器，不收集任何用户数据**。
- 端侧 OCR 在本地内存完成，不会保存额外截图文件。
- 仅在用户主动配置了个人 API Key 时，才会将待解析的纯账单文本发送至用户自己指定的 HTTPS 模型接口。
