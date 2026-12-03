# TanukiSMS（狸短信）— 多智能体分区指令 (AI_TASKS.md)

> 用法：把某个 Partition 的代码块**整段复制**给一个 AI 会话（VS Code / Cursor / Claude / Antigravity 等），一个会话只投喂一个分区。
> 依据：[`WORKFLOW.md`](WORKFLOW.md)（目录锁与 SOP）、[`DECISIONS.md`](DECISIONS.md)（架构决策）、[`Docs_and_Specs/`](Docs_and_Specs)（契约）。
> 收尾：完成后删除自建 `TODO_PARTITION_{N}.md`，成果追加到 [`result.md`](result.md)。

---

## 0. 四条基础军规（每个会话开场必贴）

1. **严格目录锁**：只能在指派目录内创建/修改/删除文件，绝不越界改其他分区源码；`reference\` 永久只读。
2. **契约先行**：`Docs_and_Specs\IPC_PROTOCOL.md`、`RULE_SCHEMA.md`、`HOOK_TARGETS.md` 是唯一接口来源。**发现契约不够用必须停下报告，禁止私改**。
3. **Mock-First**：依赖的分区没做好就**不要等**，用契约示例 JSON / Mock IPC / 静态测试样本在自己目录内自测闭环。
4. **质量标准**：Gradle / NDK 编译 0 错误；`com.android.phone` Hook 全链路 Fail-Open（任何异常兜底放行原短信）；禁止注入无关用户进程；禁止硬编码绝对路径与签名密钥。

---

## 1. 分区拓扑（无环依赖）

```mermaid
graph TD
    P0["Partition 0 · 契约区<br/>Docs_and_Specs\\（人类专属，只读分发）"]
    P1["Partition 1 · 共享规则引擎<br/>core-rules\\（纯 Kotlin/JVM）"]
    P2["Partition 2 · Zygisk 原生模块<br/>zygisk-module\\（C++ + LSPlant + agent.dex）"]
    P3["Partition 3 · 管理端 APK<br/>app\\（Kotlin + Compose + Room）"]

    P0 -->|RULE_SCHEMA| P1
    P0 -->|IPC_PROTOCOL / HOOK_TARGETS| P2
    P0 -->|IPC_PROTOCOL / RULE_SCHEMA| P3
    P1 -.->|产出物：规则匹配 & 验证码提取 API| P2
    P1 -.->|产出物：规则匹配 & 验证码提取 API| P3
```

P1 最先独立稳定；P2 与 P3 在契约冻结后可完全并行，只消费 P1 API 与 P0 契约，互不修改对方源码。

---

## 2. 分区工单（Ready-to-Copy Prompts）

### Partition 1 · 共享规则与验证码提取核心库 (`core-rules\`)

```markdown
[AI Work Order - Partition 1: TanukiSMS 纯 Kotlin 规则引擎 (core-rules)]

1. 范围与目录锁：
   - 唯一可写目录：d:\TanukiSMS\core-rules\
   - 只读参考：d:\TanukiSMS\Docs_and_Specs\RULE_SCHEMA.md、d:\TanukiSMS\DECISIONS.md、
     d:\TanukiSMS\reference\NekoSMS\、d:\TanukiSMS\reference\XposedSmsCode\
   - 禁止修改上述参考文件与其他分区目录。

2. 核心目标：
   - 纯 Kotlin/JVM 模块（零 Android SDK 依赖，可直接在 PC 执行 `./gradlew :core-rules:test`）。
   - 垃圾短信拦截引擎（借鉴 NekoSMS）：
     * 支持白名单优先于黑名单（Whitelist > Blacklist）。
     * 支持发件人号码（Sender）与短信正文（Body）独立或联合匹配。
     * 支持通配符（Wildcard）、正则表达式（Regex）、关键词包含、区分大小写开关。
     * 防 ReDoS 保护：编译校验 + 输入长度与匹配超时保护，非法正则安全跳过不抛异常。
   - 验证码提取引擎（借鉴 XposedSmsCode）：
     * 关键词初筛（内置中英文常见验证码关键词 + 用户自定义关键词）。
     * 验证码正则提取（4~8 位数字/字母数字混合，支持自定义规则与发件人/公司名提取）。
     * 明确区分「普通垃圾短信」与「验证码短信」（避免误拦截关键验证码，除非显式命中黑名单）。
   - 规则 JSON 序列化与导入导出（严格遵循 RULE_SCHEMA.md），并附带 NekoSMS / XposedSmsCode 旧规则迁移转换器。

3. 验收标准：
   - `./gradlew :core-rules:test` 100% 通过。
   - 至少包含 30 条真实场景单测样本（中文/英文/日文银行、运营商、App 验证码 + 常见营销/诈骗垃圾短信 + 边界畸形正则）。
   - 不引入任何 `android.*` 包依赖。
```

### Partition 2 · Zygisk 原生注入模块 (`zygisk-module\`)

```markdown
[AI Work Order - Partition 2: TanukiSMS Zygisk 模块 + LSPlant Hook]

1. 范围与目录锁：
   - 唯一可写目录：d:\TanukiSMS\zygisk-module\
   - 只读参考：d:\TanukiSMS\Docs_and_Specs\IPC_PROTOCOL.md、HOOK_TARGETS.md、
     d:\TanukiSMS\DECISIONS.md、d:\TanukiSMS\core-rules\（只读依赖）
   - 禁止修改 app\、Docs_and_Specs\ 与 reference\。

2. 契约与红线（Mock-First）：
   - 仅支持 Android 11+ (API 30+)，仅适配 AOSP / Pixel / Sony / Samsung。
   - 严格最小侵入：preAppSpecialize 中非 `com.android.phone` 进程立即调用
     `api->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY)` 卸载。
   - Fail-Open 红线：Hook 回调全链路 try-catch，任何异常记录日志后原样放行短信，绝不崩溃 `com.android.phone`。
   - 管理端 APK 未就绪时，使用符合 RULE_SCHEMA.md 的静态测试 rules.json 自测闭环。

3. 核心目标：
   - native/ (C++ / CMake / NDK)：
     * Zygisk API v4 模块入口 + 内嵌 LSPlant (+ Dobby) 初始化。
     * 在 `com.android.phone` 中通过 InMemoryDexClassLoader 加载轻量 `agent.dex`。
     * Zygisk Companion Root 进程：安全读取 `/data/adb/tanukisms/rules.json`、接收事件落盘、执行特权自动上屏（如 `input text`）与通知管理端 APK。
   - agent/ (轻量 Kotlin -> agent.dex)：
     * 按 HOOK_TARGETS.md 挂钩 `com.android.internal.telephony.InboundSmsHandler`（含 Samsung One UI 适配分支）。
     * 拦截短信后调用 core-rules 判定：命中黑名单直接丢弃并上报拦截事件；命中验证码则上报验证码事件并触发自动上屏策略。
   - template/ + 打包脚本：
     * 生成兼容 Magisk / KernelSU / APatch 的可刷入模块 zip（含 module.prop / customize.sh / zygisk/arm64-v8a.so）。

4. 验收标准：
   - NDK / Gradle 构建 0 错误，产出标准可刷入 `TanukiSMS-Zygisk.zip`。
   - 确认非 `com.android.phone` 进程无 `.so` 残留（`/proc/<pid>/maps` 干净）。
   - 真机或模拟器刷入后，logcat 可见 `com.android.phone` 成功初始化 LSPlant 与挂钩日志，收到测试短信能按预期拦截/提取。
```

### Partition 3 · 管理端 APK (`app\`)

```markdown
[AI Work Order - Partition 3: TanukiSMS 狸短信管理端 APK]

1. 范围与目录锁：
   - 唯一可写目录：d:\TanukiSMS\app\
   - 只读参考：d:\TanukiSMS\Docs_and_Specs\IPC_PROTOCOL.md、RULE_SCHEMA.md、
     d:\TanukiSMS\DECISIONS.md、d:\TanukiSMS\core-rules\（只读依赖）
   - 禁止修改 zygisk-module\、Docs_and_Specs\ 与 reference\。

2. 契约与依赖（Mock-First）：
   - minSdk = 30 (Android 11)，100% Kotlin + Jetpack Compose (Material 3，Android 12+ 自动启用 Dynamic Color) + Room + Coroutines。
   - Zygisk 模块尚未就绪期间：内置 Mock IPC 数据源（可一键模拟「收到垃圾短信」「收到验证码短信」），
     独立完成全部 UI、数据库、规则测试沙盒与导出闭环，绝不跨目录去写 C++。

3. 核心目标：
   - 首页仪表盘：Zygisk 模块激活状态检测（版本 / Hook 状态 / ROM 信息）、今日拦截数与验证码提取数统计。
   - 垃圾短信管理：拦截记录列表（支持查看详情、恢复/一键加白名单、删除）+ 黑白名单规则 CRUD 编辑器。
   - 验证码管理：验证码历史记录 + 提取规则/关键词管理 + 自动上屏策略配置（Root 输入 / 无障碍备选 / 自动复制剪贴板 / 通知提醒 / 自动已读与延迟删除）。
   - 规则测试沙盒：输入任意发件人与短信正文，调用 `core-rules` 实时预览「放行 / 拦截（命中哪条规则）/ 提取到哪个验证码」。
   - 备份与迁移：一键导出/导入 TanukiSMS 规则 JSON，并支持导入 NekoSMS / XposedSmsCode 规则。

4. 验收标准：
   - `./gradlew :app:assembleDebug` 0 错误，Material 3 深浅色与动态取色正常。
   - 规则沙盒与 `core-rules` 行为一致；Mock 模式下全流程交互无崩溃。
   - 配置变更严格按 `IPC_PROTOCOL.md` 原子同步至约定路径。
```

---

## 3. 集成期人工动作（不分发给 Agent）

1. 确认 `core-rules` 单测全绿，锁定版本号/接口供 P2 与 P3 联调。
2. 构建 `TanukiSMS-Zygisk.zip` 与 `TanukiSMS-app.apk`，同步刷入测试机（Magisk / KernelSU / APatch）并重启。
3. 在真机（Pixel / Sony / Samsung，Android 12+）执行端到端验收：
   - APK 新增拦截规则 → 发送/模拟垃圾短信 → 原生短信 App 无通知且无入库 → APK 拦截箱可见记录；
   - 发送/模拟验证码短信 → 自动提取 → 焦点输入框自动上屏（及剪贴板/通知回落）→ APK 历史可见记录；
   - 检查 `com.android.phone` 无崩溃、`adb shell cat /proc/<other_app_pid>/maps | grep tanuki` 为空。
4. 对照 [`TODO.md`](TODO.md) 逐项打勾，异常记入 [`BUGS.md`](BUGS.md)。
