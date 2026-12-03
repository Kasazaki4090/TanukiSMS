# Architecture Decision Records (DECISIONS.md)

> 本仓库的架构与设计决策记录。契约类决策（`DEC-001`~`DEC-006`）影响所有分区的实现，变更须同步更新 `Docs_and_Specs\` 与相关分区。
> 状态：`Accepted` 生效中 · `Superseded` 已被取代（注明取代者）· `Proposed` 提案中。

---

## Decision Index

| ID | 标题 | 状态 | 日期 |
| :--- | :--- | :--- | :--- |
| `DEC-001` | 脱离 LSPosed，采用「Zygisk 原生模块 + 内嵌 LSPlant + 轻量 agent.dex + 管理端 APK」架构 | Accepted | 2026-11-30 |
| `DEC-002` | 最低系统版本定为 Android 11 (API 30)，彻底放弃旧版兼容包袱 | Accepted | 2026-11-30 |
| `DEC-003` | ROM 兼容边界限定为原生 AOSP / Pixel / Sony / Samsung，不适配国产魔改 ROM | Accepted | 2026-11-30 |
| `DEC-004` | 规则引擎抽离为纯 Kotlin/JVM 独立库（`core-rules`），双端共享且可脱离真机单测 | Accepted | 2026-11-30 |
| `DEC-005` | 模块与 APK 通信采用 Zygisk Companion Root 进程中转 + `/data/adb/tanukisms/` 契约存储 | Proposed | 2026-11-30 |
| `DEC-006` | 验证码自动上屏采用「多策略降级链路」（Root `input text` / 无障碍备选 / 剪贴板兜底） | Proposed | 2026-11-30 |
| `DEC-007` | 最小侵入原则：Zygisk 仅常驻 `com.android.phone`，其余进程立即 `dlclose` 卸载 | Accepted | 2026-11-30 |
| `DEC-008` | 预留 `AOSP-buildin/` 分区，未来派生 AOSP / Evolution X 等 ROM 源码级原生内置版本 | Accepted | 2026-12-03 |

---

## DEC-001: 脱离 LSPosed，采用「Zygisk + 内嵌 LSPlant + agent.dex + APK」架构

### Context
上游参考项目 `NekoSMS` 与 `XposedSmsCode` 均依赖 Xposed/LSPosed 框架。用户希望摆脱对 LSPosed 的依赖，直接以 **Magisk/Zygisk 模块 + 管理端 APK** 形态分发与运行，降低环境复杂度与被检测面。

### Alternatives Considered
1. **继续做 LSPosed 模块**：开发最省事；缺点是必须安装维护 LSPosed 框架，且与用户脱离 LSPosed 的目标冲突。
2. **纯 C++ Zygisk 模块手写 ART `ArtMethod` 偏移 Hook**：零外部 Java Hook 框架；缺点是 Android 12~16 每个大版本的 `ArtMethod` 内存布局与 AOT 内联机制都在变，维护成本极高、极易崩溃。
3. **Zygisk API v4 + 内嵌 LSPlant (+ Dobby) + `InMemoryDexClassLoader` 加载 `agent.dex`**：Zygisk 负责进程注入，内嵌开源 ART Hook 库 **LSPlant** 负责跨 Android 12~16 的 Java 方法 Hook、去优化与 Hidden API 绕过，具体拦截/提取逻辑用 Kotlin 写在轻量 `agent.dex` 中。

### Decision
采用方案 3。
* **理由**：彻底移除用户侧的 LSPosed 依赖，同时复用经过广泛验证的 LSPlant 跨版本 ART 稳定性，且业务逻辑仍可用 Kotlin 编写维护，兼容 Magisk (Zygisk)、KernelSU (Zygisk Next / ReZygisk) 与 APatch。
* **不变量**：不得要求用户安装 LSPosed；`agent.dex` 必须保持轻量、无 UI 依赖、Hook 回调全链路 `try-catch` Fail-Open。

---

## DEC-002: 最低系统版本定为 Android 11 (API 30)

### Context
用户明确表示「最低 Android 11 或 12，再之前不支持了，没必要支持」，最终拍板选定 **Android 11 (API 30)**（SDK 版本号为整数 30，同时覆盖 Android 11 ~ Android 16 / API 30~36）。

### Decision
确定 **`minSdk = 30` (Android 11)**，目标覆盖 Android 11 ~ Android 16 (API 30~36)。
* **理由**：Android 11 起 `InboundSmsHandler.dispatchIntent` 统一引入 `subId` 参数与较稳定的 Telephony 架构，直接砍掉 Android 10 及更早版本的历史兼容分支；同时兼顾部分仍在服役的 Pixel / Sony / Samsung Android 11 设备。
* **不变量**：不引入任何针对 API < 30 的兼容分支。

---

## DEC-003: ROM 兼容边界限定为 AOSP / Pixel / Sony / Samsung

### Context
国产深度定制 ROM（MIUI/HyperOS、ColorOS、OriginOS、HarmonyOS 等）对 Telephony 框架、短信权限、后台保活与通知渠道做了大量私有魔改，适配成本极高。

### Decision
仅官方兼容 **原生 AOSP、Google Pixel、Sony Xperia、Samsung One UI** 正版系统。
* **理由**：AOSP / Pixel / Sony 基本遵循标准 AOSP Telephony 实现；Samsung One UI 虽有 `SemInboundSmsHandler` 等私有扩展，但结构清晰可控，可单独抽离适配层。
* **不变量**：不在代码中为国产魔改 ROM 添加特判或保活 hack；Samsung 专属适配全部收口于 `HOOK_TARGETS.md` 定义的适配器，不得散落各处。

---

## DEC-004: 规则引擎抽离为纯 Kotlin/JVM 独立库 (`core-rules`)

### Context
垃圾短信规则匹配（借鉴 NekoSMS）与验证码提取（借鉴 XposedSmsCode）既要在 `com.android.phone` 的 Hook 侧执行，又要在管理端 APK 的「规则测试沙盒」中实时预览。

### Decision
新建零 Android Framework 依赖的纯 Kotlin 模块 `core-rules\`，统一承载：
1. 垃圾短信拦截匹配引擎（黑白名单优先级、发件人/内容、通配符/正则、防 ReDoS 保护）；
2. 验证码提取引擎（关键词过滤、正则提取、发件人匹配）；
3. 规则 JSON 序列化与 NekoSMS / XposedSmsCode 规则导入转换器。
* **正面**：双端行为 100% 一致（沙盒测试结果 == 真机拦截/提取结果），且可在 PC 端直接跑 JVM 单元测试，秒级验证。

---

## DEC-005: 模块与 APK 通信采用 Companion Root 进程 + 契约配置目录

### Context
`com.android.phone` 运行在 `radio` SELinux 域（UID 1001），管理端 APK 运行在 `untrusted_app` 域，两者受 SELinux 与 Android 存储隔离限制，无法直接互访私有文件或随意跨进程 Binder 调用。

### Decision
暂定（待在 `Docs_and_Specs/IPC_PROTOCOL.md` 冻结细节）：
1. **配置与规则快照**：由管理端 APK 通过 Root（或内置 Priv-App / Companion Socket）原子写入 `/data/adb/tanukisms/rules.json`，模块侧通过 Zygisk Companion 进程读取并热加载，避免在 `com.android.phone` 内直接处理复杂文件权限。
2. **事件上报（拦截记录 / 验证码到达）**：`com.android.phone` 内的 `agent.dex` 通过 Unix Domain Socket 通知 Zygisk Companion 进程，由 Companion 落盘并拉起/通知管理端 APK（Broadcast / Service / Socket）。
* **不变量**：严禁使用全局 `chmod 777` 暴破权限；协议字段变更必须先更新 `IPC_PROTOCOL.md`。

---

## DEC-006: 验证码自动上屏采用多策略降级链路

### Context
「验证码自动上屏」在 Android 12+ 面临后台剪贴板写入限制、输入法焦点获取、银行/安全输入框屏蔽等问题。

### Decision
暂定支持分级自动上屏策略，用户可在 APK 中按需开关：
1. **主策略（无障碍 / Root 输入注入）**：通过 Zygisk Companion Root 进程执行输入注入（或可选轻量无障碍服务精准填入聚焦 `EditText`），无需用户手动粘贴即可自动上屏；
2. **辅助策略（剪贴板 + 悬浮/通知提示）**：自动写入系统剪贴板并弹出可一键复制/删除的通知或 Toast；
3. **善后动作（可选）**：验证码短信自动标记为已读、延迟自动删除（参考 XposedSmsCode）。
* **代价**：需在 Pixel / Sony / Samsung 真机上实测不同输入法（Gboard / 三星键盘）与密码框兼容性，后续记录于 `result.md`。

---

## DEC-007: 最小侵入原则（Zygisk 仅常驻 `com.android.phone`）

### Context
现代银行 App、支付 App 与游戏反作弊会扫描进程 `/proc/self/maps` 中的未知 `.so` 模块。

### Decision
Zygisk 原生模块在 `preAppSpecialize` 中检查进程名：
* 仅当进程为 `com.android.phone`（UID 1001）时保留加载并初始化 LSPlant；
* 其他**一切用户应用与无关系统进程**立即调用 `api->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY)` 彻底卸载自身，不留内存痕迹。
* **不变量**：绝不注入第三方普通 App 进程。

---

## DEC-008: 预留 `AOSP-buildin/` 分区，支持 AOSP / Evolution X 等源码级原生内置版

### Context
除面向零售 Root 设备的 Magisk/Zygisk 模块外，项目未来计划在自编 AOSP / Evolution X 等类原生 ROM 源码树中直接派生原生内置版本，摆脱对 Root、Zygisk 与 ART Hook 的依赖。

### Decision
在仓库根目录预留 `AOSP-buildin/` 顶级目录（现阶段仅建占位目录，待 Zygisk 模块与管理端 APK 全链路完成后再行实施）：
* **复用策略**：直接复用 L1 `core-rules/` 规则与验证码引擎及 L4 `app/`（编译为 `system_ext/priv-app/TanukiSMS`，以 `platform` 签名授予原生系统权限）；
* **系统挂钩**：通过极轻量 Framework 补丁直接接入 `InboundSmsHandler` / `CarrierSmsFilter` 与原生输入法/Autofill 自动上屏链路，配套 `Android.bp` 构建描述；
* **不变量**：在 Zygisk 版（P2/P3）完成验收前，任何分区不得提前在 `AOSP-buildin/` 内写入业务代码。
