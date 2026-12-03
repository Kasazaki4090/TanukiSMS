# TanukiSMS（狸短信）多智能体协同研发工作流 (WORKFLOW.md)

> 本工作流沿用多智能体协同研发体系，针对 **Android 系统级 Zygisk 模块 + 原生管理端 APK**（C++ NDK / ART Hook + 纯 Kotlin 规则引擎 + Jetpack Compose App）的项目特点定制。
> 核心理念：**严格目录锁 + 接口先行契约（IPC / 规则 Schema / Hook 点）+ 分区并行、串行集成**。

---

## 1. 协作模型图解

```mermaid
graph TD
    User["人类架构师 / 项目负责人（你）"]
    Ref["reference\\<br/>NekoSMS + XposedSmsCode（只读参考）"]
    IpcSpec["Docs_and_Specs\\IPC_PROTOCOL.md<br/>（接口契约：模块 <-> APK 通信协议）"]
    RuleSpec["Docs_and_Specs\\RULE_SCHEMA.md<br/>（数据契约：拦截规则 + 验证码规则）"]
    HookSpec["Docs_and_Specs\\HOOK_TARGETS.md<br/>（系统契约：AOSP/Pixel/Sony/Samsung Hook 点）"]
    Todo["TODO.md（宏观待办）/ result.md（成果归档）"]

    User -->|确立契约，只读分发| IpcSpec
    User -->|确立契约，只读分发| RuleSpec
    User -->|确立契约，只读分发| HookSpec
    Ref -.->|调研参考，严禁修改| User

    subgraph AgentPool ["多智能体并发执行池（不同 IDE / AI 客户端）"]
        A1["Agent 1 · Partition 1<br/>core-rules\\（纯 Kotlin 规则与提取引擎）"]
        A2["Agent 2 · Partition 2<br/>zygisk-module\\（Zygisk C++ + LSPlant + agent.dex）"]
        A3["Agent 3 · Partition 3<br/>app\\（Kotlin + Compose 管理端 APK）"]
    end

    RuleSpec -->|匹配与序列化约束| A1
    IpcSpec -->|事件上报 / 配置读取约束| A2
    HookSpec -->|Telephony 签名约束| A2
    IpcSpec -->|配置下发 / 事件消费约束| A3
    RuleSpec -->|规则编辑与校验约束| A3

    A1 -.->|产出：core-rules.jar / 规则引擎 API| A2
    A1 -.->|产出：core-rules 模块依赖| A3

    A1 --> Result["result.md（交付成果记录）"]
    A2 --> Result
    A3 --> Result
    Result --> Audit["审计：比对 TODO.md，真机刷入验收"]
```

> **依赖方向为无环串行集成**：Partition 1（纯规则库）无任何 Android 依赖，最先稳定；Partition 2（Zygisk 模块）与 Partition 3（管理端 APK）只依赖 `Docs_and_Specs\` 契约与 P1 产出，互不修改对方源码，可高度并行开发。

---

## 2. 分区与目录锁（Strict Directory Lock）

| 分区 | 锁定目录（唯一可写） | 只读输入（契约） | 产出物 | 验证方式 |
| :--- | :--- | :--- | :--- | :--- |
| **P0 契约区** | `Docs_and_Specs\`（仅人类架构师可改，改后须同步） | `reference\` 上游源码 | IPC 协议、规则 Schema、Hook 目标矩阵 | 人工评审与冻结 |
| **P1 规则核心库** | `core-rules\` | `RULE_SCHEMA.md` | 纯 JVM 库（拦截引擎 + 验证码提取 + JSON 编解码） | `./gradlew :core-rules:test` 全绿，覆盖真实短信样本 |
| **P2 Zygisk 模块** | `zygisk-module\` | `IPC_PROTOCOL.md`<br/>`HOOK_TARGETS.md`<br/>P1 规则库 | `TanukiSMS-Zygisk.zip`（含 `arm64-v8a` `.so` + `agent.dex`） | NDK 编译 0 错误 + 真机刷入 `com.android.phone` 日志正常 |
| **P3 管理端 APK** | `app\` | `IPC_PROTOCOL.md`<br/>`RULE_SCHEMA.md`<br/>P1 规则库 | `TanukiSMS-app.apk`（minSdk 30） | `./gradlew :app:assembleDebug` 0 错误 + Mock 模式 UI 自测通过 |

**军规：**
1. **绝对禁止**越界修改其他分区的文件；`reference\` 目录永久只读，绝不直接改写上游仓库代码。
2. **接口先行**：`Docs_and_Specs\` 是唯一真相来源。任何智能体发现协议字段不够用或 Hook 签名有变，**不得私改契约**，必须停下来向人类架构师报告，由人类更新契约并同步各分区。
3. **Mock-First**：
   - P3 开发管理端 APK 时，若 P2 模块尚未就绪，使用 Mock IPC 通道（本地模拟短信到达、模拟拦截/验证码事件）完成全部 UI 与数据库闭环，**绝不等待、绝不跨目录去改 C++ 模块**。
   - P2 开发 Zygisk 模块时，若 P3 尚未就绪，使用符合 `RULE_SCHEMA.md` 的静态测试配置文件直接驱动 `InboundSmsHandler` 拦截与提取验证。
4. **最小侵入原则**：Zygisk 原生 `.so` 仅对 `com.android.phone` 保持加载，其他所有应用进程必须在 `preAppSpecialize` 中立即调用 `setOption(DLCLOSE_MODULE_LIBRARY)` 卸载，严禁污染普通 App 内存空间（避免触发银行/游戏 App 的风控检测）。

---

## 3. 单个智能体标准化操作步骤 (SOP)

1. **锚定目录锁**：接收任务提示词后，第一句话确认自己的可写目录（上表之一），列出只读契约文件。
2. **建立临时看板**：在锁定目录内创建 `TODO_PARTITION_{N}.md`，拆成 4~8 个可验证小步骤，每完成一步立即打勾。
3. **契约校验先行**：
   - P1：先写规则 Schema 的正/反序列化单测 + 20 条以上中英文真实验证码与垃圾短信样本测试集；
   - P2：先打通 Zygisk 空壳注入 `com.android.phone` 并打印进程 UID/SDK 版本日志，再接入 LSPlant Hook；
   - P3：先实现 `IPC_PROTOCOL.md` 的配置导出与事件解析层，用 Mock 数据驱动 UI 列表与沙盒测试页。
4. **实现与自检**：Kotlin/Gradle 编译 0 错误；NDK/CMake 编译 0 错误；核心单测 100% 通过；禁止硬编码本机绝对路径与签名密码。
5. **清理与归档**：全部步骤完成后删除 `TODO_PARTITION_{N}.md`，将成果按统一格式**追加**写入根目录 [`result.md`](result.md)（注明分区、文件清单、验证结果、遗留问题）。

---

## 4. 人类架构师的项目管控节奏

| 阶段 | 核心动作 | 关键交付物 |
| :--- | :--- | :--- |
| **启动期** | 克隆 `NekoSMS` 与 `XposedSmsCode` 到 `reference\`；确认本机 JDK 17 / Android SDK (API 30~36) / NDK (r27+) / ADB 环境就绪 | 开发环境 OK + 参考源码就位 |
| **契约期** | 审定并冻结 `IPC_PROTOCOL.md`、`RULE_SCHEMA.md`、`HOOK_TARGETS.md` v1 版本 | 冻结的 `Docs_and_Specs\` 契约 |
| **并行开发期** | 先完成 P1 规则核心库（或冻结其接口）；再将 P2（Zygisk 模块）与 P3（管理端 APK）分发至不同 AI 会话并发推进 | 各分区代码、`result.md` 追加记录 |
| **集成期** | P2 接入 P1 规则引擎打包 `.zip`，P3 接入真实 IPC 通道打包 `.apk`，打通「APK 改规则 → 模块热加载 → 短信拦截/验证码上屏 → 事件回传 APK」全链路 | 完整可安装的 Module + APK |
| **真机验收** | 在目标设备（AOSP / Pixel / Sony / Samsung，Android 11+）刷入模块并实测真短信与 ADB 模拟短信，核对 `TODO.md` 与崩溃日志 | 真机验收报告、缺陷入 `BUGS.md` |

---

## 5. 本项目专属注意事项 (Troubleshooting)

1. **`com.android.phone` 崩溃红线（防断网/无信号）**：
   - `InboundSmsHandler` 运行在 `com.android.phone` 核心进程中。Hook 回调内的**任何未捕获异常**都必须 `try-catch` 兜底并安全放行原短信逻辑（Fail-Open），严禁导致电话进程反复崩溃重启（无信号/掉卡）。
2. **SELinux 与文件权限隔离**：
   - `com.android.phone`（`radio` 域，UID 1001）与普通管理端 APK（`untrusted_app` 域）无法直接互读私有目录。配置同步与事件回传必须走 `IPC_PROTOCOL.md` 规定的安全通道（如 Zygisk Companion Root 进程中转 Unix Socket，或具备明确 SELinux 上下文的 `/data/adb/tanukisms/` 目录），禁止图省事全局 `chmod 777`。
3. **Android 12~16 ART 去优化与 Hidden API**：
   - Android 14+ 对 Telephony 框架方法有激进 AOT 内联。P2 必须利用 LSPlant 提供的去优化（`Deoptimize`）与 Hidden API 绕过能力；切勿手写脆弱的 `ArtMethod` 内存偏移硬编码。
4. **Samsung One UI 专项注意**：
   - 三星在 AOSP `InboundSmsHandler` 基础上扩展了 `SemInboundSmsHandler` 及双卡/RCS 相关分支。所有三星特有判断必须收口在 `HOOK_TARGETS.md` 定义的适配器层，不得污染通用逻辑。
5. **ReDoS 与主线程阻塞**：
   - 用户自定义垃圾短信/验证码正则表达式可能存在灾难性回溯。匹配逻辑必须在 P1 引擎中做超时/步数保护或长度限制，避免卡死 `InboundSmsHandler` 状态机（触发 Telephony Watchdog 超时）。
6. **密钥与敏感数据不入库**：
   - 签名 keystore（`*.jks` / `*.keystore`）、`local.properties`、真机抓包/真实手机号短信日志严禁提交至 Git 仓库。
