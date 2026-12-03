# TanukiSMS（狸短信）— 任务成果与阶段记录 (result.md)

> **Append Only**：各 AI Agent 完成一个分区任务后，按下方格式**追加**记录（勿改写历史）。
> 局部临时看板 `TODO_PARTITION_{N}.md` 在验证通过后须删除，其成果沉淀到本文件。

---

## 任务执行记录

---

### 记录 1：仓库文档体系与多智能体工作流初始化（Partition 0: 仓库根）

* **时间**：`2026-11-30 (UTC+8)`
* **客户端（Agent）**：`Antigravity`
* **背景与实现**：
  - 基于用户既有工作流模板，为 **狸短信（TanukiSMS）** 完成全套文档与多智能体分区体系初始化。项目融合 `Kasazaki4090/NekoSMS`（垃圾短信底层拦截）与 `magisk317/XposedSmsCode`（短信验证码自动提取与上屏）的核心能力，脱离 LSPosed，转向 **Zygisk 原生模块（内嵌 LSPlant）+ 管理端 APK** 架构，仅面向原生 AOSP / Pixel / Sony / Samsung（Android 12+）。
  - **核心成果与文档更新**：
    1. **`README.md`**：定义项目定位、兼容边界、目录结构（`Docs_and_Specs\` / `core-rules\` / `zygisk-module\` / `app\` / `reference\`）与阶段速览。
    2. **`WORKFLOW.md`**：定制多智能体协同研发图解、P0~P3 严格目录锁矩阵、单智能体 SOP、管控节奏，以及 `com.android.phone` Fail-Open 红线、SELinux 隔离、ART 去优化、Samsung One UI 专项与防 ReDoS 注意事项。
    3. **`DECISIONS.md`**：建立 `DEC-001`~`DEC-007`（Zygisk+LSPlant 脱离 LSPosed、minSdk 31 提案、AOSP/Pixel/Sony/Samsung 边界、纯 Kotlin 共享规则库、Companion Root 中转 IPC 提案、验证码多策略自动上屏提案、最小侵入 `dlclose` 原则）。
    4. **`AI_TASKS.md`**：编写 P1（`core-rules`）、P2（`zygisk-module`）、P3（`app`）三份 Ready-to-Copy 分区提示词工单及集成期人工验收步骤。
    5. **`TODO.md`**：按 P0~P3 优先级拆解环境、契约、核心库、Zygisk 模块、管理端 APK 与真机验收待办。
    6. **`BUGS.md`**：替换为 Android / Zygisk / ROM 维度的缺陷追踪模板。
* **验证**：全仓库 7 个工作流模板文件已彻底清除原 Garmin 模板残留，结构与交叉引用自洽。
* **遗留问题 / 下一步前置**：
  - `reference\` 目前为空目录，需将 `NekoSMS` 与 `XposedSmsCode` 克隆入内作为只读参考；
  - `Docs_and_Specs\` 尚未创建，需在用户确认 `DEC-002`（Android 12 vs 11）、`DEC-005`（IPC 方案）、`DEC-006`（自动上屏主策略）后，进入 P0 契约编写阶段。

---

### 记录 2：Gradle 多模块骨架 + P1 (`core-rules`) + L2 (`ipc-bridge`) 交付

* **时间**：`2026-12-02 (UTC+8)`
* **客户端（Agent）**：`Antigravity`
* **背景与实现**：
  - 完成根目录 Gradle 多模块工程骨架（JDK 17 + Gradle 9.7.1 + Kotlin 2.1.20 + `kotlinx-serialization-json 1.8.0` + JUnit 5），并一次性实现并验通 **L1 共享规则与验证码引擎 (`core-rules`)** 与 **L2 跨进程通信契约层 (`ipc-bridge`)**，为 P2（Zygisk 模块）与 P3（管理端 APK）并行开发铺平基础。
  - **核心成果与文件清单**：
    1. **根目录骨架**：`settings.gradle.kts`、`build.gradle.kts`、`gradle.properties`、`gradle/libs.versions.toml`、`gradlew` / `gradlew.bat`、`.gitignore`。
    2. **`core-rules/`（L1 纯 Kotlin/JVM，零 Android 依赖）**：
       - `model/RuleModels.kt`：`RulesSnapshot`、`FilterRule`、`OtpConfig`、`OtpRule`、`SmsInput`、`SmsDecision`（5 态密封接口）。
       - `engine/SafeRegexMatcher.kt`：6 种匹配模式（`REGEX`/`WILDCARD`/`CONTAINS`/`PREFIX`/`SUFFIX`/`EQUALS`）+ `TimeoutCharSequence` 防 ReDoS 超时中断（默认 50ms / 4096 字符上限）+ 全链路 Fail-Open。
       - `engine/OtpExtractor.kt`：自定义 `OtpRule` 优先 + 关键词初筛 + 智能打分候选提取（排除年份/金额/时长干扰）+ 品牌/公司名解析（`【...】`/`[...]`/`「...」`）。
       - `engine/SmsDecisionEngine.kt`：严格实现 `RULE_SCHEMA.md` 5 级协同决策流水线（总开关 → 通讯录白名单 → 用户白名单 → 验证码提取与防误杀 → 用户黑名单）。
       - `codec/RuleCodec.kt`：`TanukiSMS v1` JSON 编解码 + `NekoSMS v3` 备份导入（含 `*10016` 通配符自动修正选项）+ `XposedSmsCode` 规则导入。
    3. **`ipc-bridge/`（L2 跨进程协议层）**：
       - `IpcModels.kt`：`SmsEventDto`、`PingStatus*`、`GetRules*`、`AutoInputRequest`（严格正则防命令注入校验）及路径/常量定义。
       - `IpcFrameCodec.kt`：小端序 12 字节帧头（`TNKS` magic + cmd + flags + payload_len）+ UTF-8 JSON 负载编解码器。
* **验证**：
  - 本机执行 `.\gradlew.bat test --rerun-tasks`：**`BUILD SUCCESSFUL`**。
  - `:core-rules:test`（11 个测试方法覆盖 35+ 真实场景样本：中/繁/英/日验证码、银行真动账 vs 银行贷款广告、快递/航班/水电通知、微信 `V/v` 缩写 vs 英文单词、`106`/`10001`/`10016`/境外号、通讯录白名单、总开关、畸形正则与 `^(a+)+$` ReDoS 超时 Fail-Open、NekoSMS v3 & XposedSmsCode 导入）全部通过。
  - `:ipc-bridge:test`（3 个测试方法：二进制帧回环、非法 magic 拒绝、命令注入字符拦截）全部通过。
* **遗留问题 / 下一步**：
  - 本机尚未配置 `ANDROID_HOME` 与 Android NDK（r27+），P2 (`zygisk-module`) 与 P3 (`app`) 开展真机编译前需在 `local.properties` 或环境变量中补齐 Android SDK / NDK 路径，并在 `settings.gradle.kts` 取消注释对应子模块。

---

### 记录 3：`AOSP-buildin/` 预留建档 + Partition 2 (`zygisk-module/`) 实现与打包验通

* **时间**：`2026-12-03 (UTC+8)`
* **客户端（Agent）**：`Antigravity`
* **背景与实现**：
  - 按用户要求在仓库根新建 `AOSP-buildin/` 预留目录并记录 **`DEC-008`**（待 Zygisk 版与管理端 APK 全链路完成后再派生 AOSP / Evolution X 源码内置版）。
  - 完整实现 **Partition 2 (`zygisk-module/`)** 的 C++ 原生注入层、Kotlin Hook 代理层（`agent.dex`）以及 Magisk/KernelSU/APatch 模块打包模板与构建脚本。
  - **核心成果与文件清单**：
    1. **原生层 (`zygisk-module/native/`)**：
       - `CMakeLists.txt`：C++17 + 符号隐藏 + 自动集成 LSPlant v6.4 & Dobby（支持 `third_party/` 离线或 `FetchContent` 拉取）。
       - `include/zygisk.hpp` & `include/ipc_protocol.hpp`：Zygisk API v4 头文件与小端序 `TNKS` 二进制帧协议。
       - `src/main.cpp`：严格执行 `DEC-007`（非 `com.android.phone` 进程立即 `DLCLOSE_MODULE_LIBRARY` 卸载）；目标进程内初始化 LSPlant、通过 Companion 拉取 `agent.dex`、`InMemoryDexClassLoader` 加载并 `RegisterNatives` 注册 JNI 桥接。
       - `src/companion.cpp`：Root Companion 守护进程，实现 `PING_STATUS`、`GET_RULES`、`REPORT_EVENT`（先 `fsync` 落盘再回 `ACK_OK`，异步 `am broadcast` 唤醒 APK）、`AUTO_INPUT`（正则白名单校验 + `fork`/`execv("/system/bin/input", ...)` 零 shell 注入）、`GET_AGENT_DEX`。
    2. **代理层 (`zygisk-module/agent/`)**：
       - `NativeBridge.kt`、`CompanionClient.kt`（带规则缓存与 TTL 刷新）、`SmsEventDeduplicator.kt`（3 秒窗口防 Samsung 双挂钩重复处理）、`InboundSmsReflector.kt`（Android 11~16 动态构造/方法扫描 + `Binder.clearCallingIdentity` 安全删除 Raw 表 + 通讯录白名单查询）、`TanukiAgentEntry.kt`（全链路 Fail-Open + `processMessagePart` 去优化 + Samsung `SemInboundSmsHandler` 探测）。
    3. **模板与脚本 (`zygisk-module/template/` & `build_module.ps1`)**：
       - `module.prop`、`customize.sh`（校验 API ≥ 30、建 `0700` 目录、首次安装注入 `default_rules_preset.json`）、`uninstall.sh`、`build_module.ps1`（一键单测 → fatJar → `d8` 转 `agent.dex` → NDK 编译 `.so` → 打 zip）。
* **验证**：
  - `.\gradlew.bat test`（`:core-rules` + `:ipc-bridge` + `:zygisk-module:agent` 含 `TanukiAgentTest` 4 组测试：先存再删、Companion 失败 Fail-Open、OTP 自动上屏、Samsung 双钩去重）：**`BUILD SUCCESSFUL`**。
  - `.\zygisk-module\build_module.ps1`：成功通过 `build-tools/36.0.0/d8.bat` 生成 `agent.dex`（2,717,608B）并打包 `zygisk-module/build/dist/TanukiSMS-Zygisk-v0.1.0.zip`。
* **遗留问题**：
  - 本机 `C:\Users\SHIZUKI\AppData\Local\Android\Sdk` 已装 `platforms/android-36` 与 `build-tools/36.0.0`，但尚未安装 `ndk` 与 `cmake`，因此 `build_module.ps1` 本轮跳过了 `zygisk/arm64-v8a.so` 编译；通过 Android Studio SDK Manager 安装 NDK (r27+) 与 CMake 后重跑 `build_module.ps1` 即可产出含 `.so` 的完整刷机包。

---

### 记录 4：NDK 30 + CMake 4.1.2 原生 `arm64-v8a.so` 编译与完整 Zygisk 刷机包打通（Partition 2）

* **时间**：`2026-12-03 (UTC+8)`
* **客户端（Agent）**：`Antigravity`
* **背景与实现**：
  - 用户就位 NDK `30.0.16248370` 与 CMake `4.1.2`（含 Ninja）后，打通 `libtanukisms_zygisk.so`（含静态链接的 **LSPlant v6.4 + `LSPosed/Dobby`**）全链路编译。
  - **关键修复**：
    1. `zygisk-module/build_module.ps1` 增加 `-G Ninja`、`-DCMAKE_MAKE_PROGRAM` 与 `-DCMAKE_POLICY_VERSION_MINIMUM=3.5`（兼容 CMake 4.x）。
    2. `zygisk-module/native/CMakeLists.txt` 升级为 C++20、指定 LSPlant `SOURCE_SUBDIR lsplant/src/main/jni` 并仅拉取 `dex_builder` HTTPS 子模块（跳过测试用 SSH 子模块），Dobby 切换为 Android 专维护版 `LSPosed/Dobby`（解决上游 `jmpews/Dobby` ARM64 汇编 Mach-O `@PAGE` 报错）。
    3. `src/main.cpp` 与 `include/zygisk.hpp` 适配 `dobby_dummy_func_t` 强转并清零全部编译警告。
* **验证**：
  - `.\zygisk-module\build_module.ps1` **0 警告 0 错误**，成功产出含 `zygisk/arm64-v8a.so` + `agent.dex` + `module.prop` + `customize.sh` + `default_rules_preset.json` 的完整刷机包 `zygisk-module/build/dist/TanukiSMS-Zygisk-v0.1.0.zip`。


---

### 记录 5：Partition 3 管理端 APK (`app/`) 完整实现与调试包编译验通

* **时间**：`2026-12-03 (UTC+8)`
* **客户端（Agent）**：`Antigravity`
* **背景与实现**：
  - 保留 **XposedSmsCode** 的 Material 3（Android 12+ Dynamic Color）4 标签页交互风格，完成 **Partition 3 (`app/`)** 管理端 APK 开发，加入**垃圾短信回收箱**与**JSON 导入/导出入口**（图标留待后续制作）。
  - **核心成果与文件清单**：
    1. **工程配置**：`settings.gradle.kts` 启用 `:app`，`gradle/libs.versions.toml`、`gradle.properties`、`app/build.gradle.kts`（AGP 9.4.0 + Compose + Room/KSP + Kotlin Serialization）、`app/src/main/assets/default_rules_preset.json`。
    2. **数据与 IPC 层 (`app/src/main/kotlin/io/github/tanukisms/app/data/`)**：
       - `db/SmsEventEntity.kt`、`db/SmsEventDao.kt`、`db/TanukiDatabase.kt`：Room 持久化验证码记录与垃圾短信拦截记录。
       - `ipc/IpcBridgeClient.kt`：Root 模式读取 `/data/adb/tanukisms/status.json`、消费 `events/pending_*.json`、原子写入 `rules.json.tmp` → `rules.json`；内置 Mock IPC 沙盒模式支持无 Root 本地测试。
       - `AppRepository.kt`：统一协调 Room、`IpcBridgeClient`、`SmsDecisionEngine` 与 `RuleCodec`。
    3. **UI 层（XposedSmsCode 风格，Material 3）**：
       - `ui/overview/OverviewScreen.kt`：可折叠大标题栏、模块激活状态卡片（含可展开诊断详情）、今日验证码/拦截统计卡片、快捷沙盒/导入 JSON/Mock 模拟按钮、引擎配置信息卡。
       - `ui/records/OtpRecordsScreen.kt`：验证码历史记录列表（一键复制验证码徽章、搜索、多选删除、详情弹窗）。
       - `ui/spam/SpamBinScreen.kt`：**垃圾短信回收箱**（搜索、多选彻底删除、命中规则标签、详情弹窗支持「恢复并加白名单」）。
       - `ui/settings/SettingsScreen.kt`：分组卡片设置页（核心开关、验证码自动上屏策略、无障碍服务跳转、规则与沙盒入口、Mock IPC 开关）。
       - `ui/sandbox/RuleSandboxScreen.kt`：规则测试沙盒，实时调用 `core-rules` 预览判定与提取结果并支持模拟入库。
       - `ui/rules/FilterRulesScreen.kt` & `ui/rules/OtpRulesScreen.kt`：黑白名单规则与验证码提取规则 CRUD 编辑器。
       - `ui/backup/JsonImportExportScreen.kt`：**导入 / 导出 JSON 入口**（支持 SAF 文件读写与粘贴文本，兼容 `TanukiSMS v1`、`NekoSMS v3`（含 `*10016` 通配符自动修正）与 `XposedSmsCode` 规则 JSON）。
    4. **系统组件**：`receiver/EventWakeReceiver.kt`、`receiver/NotificationActionReceiver.kt`、`notification/TanukiNotificationHelper.kt`、`service/AutoInputAccessibilityService.kt`。
* **验证**：
  - `.\gradlew.bat :app:assembleDebug`：**`BUILD SUCCESSFUL`**（0 错误，成功生成 `app/build/outputs/apk/debug/app-debug.apk`）。


---

### 记录 6：MD3 扁平主题图标 + `AOSP-buildin/` 免 Root 系统内置方案完成

* **时间**：`2026-12-03 (UTC+8)`
* **客户端（Agent）**：`Antigravity`
* **背景与实现**：
  - 为 `app/` 制作并适配了 Material Design 3 扁平几何风格（棕灰狸/貉子抱信封）的 Adaptive Icon 与全分辨率 `mipmap-*` 图标资源。
  - 补全 **`AOSP-buildin/`**，支持直接编译内置到 LineageOS / AOSP / Evolution X / DerpFest 等类原生 ROM 的 `system_ext/priv-app`，**无需 Root 与 Zygisk**。
  - **核心成果与文件清单**：
    1. **图标资源 (`app/src/main/res/`)**：`ic_launcher-playstore.png`、`values/colors.xml`（`#A29283`）、`mipmap-anydpi-v26/ic_launcher*.xml` 及 `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}`。
    2. **ROM 集成配置 (`AOSP-buildin/`)**：
       - `README.md`：LineageOS / AOSP / Evolution X / DerpFest 完整集成步骤。
       - `tanukisms.mk`：产品 Makefile（`PRODUCT_PACKAGES += TanukiSMS privapp-permissions-tanukisms.xml`）。
       - `priv-app/Android.bp`、`privapp-permissions-tanukisms.xml`、`sepolicy/private/radio.te`：`system_ext/priv-app`（`platform` 签名）构建描述与权限/SELinux 策略。
       - `patches/TanukiSmsBridge.java` & `0001-telephony-InboundSmsHandler-TanukiSMS-hook.patch`：`InboundSmsHandler.dispatchIntent` 极简 10 行 Fail-Open 桥接补丁，经 `ContentResolver.call("content://io.github.tanukisms.telephony", "evaluate", ...)` 同步判定，拦截后自动清理 Raw 表并结束状态机。
    3. **管理端免 Root 原生桥接 (`app/`)**：
       - `provider/TanukiTelephonyProvider.kt`：校检 `PHONE_UID`/`SYSTEM_UID` 后调用 `SmsDecisionEngine` 判定、落库 Room 并触发剪贴板/通知/无障碍自动上屏。
       - `IpcBridgeClient.kt` & `AppRepository.kt`：自动识别 `FLAG_SYSTEM`/`FLAG_UPDATED_SYSTEM_APP` 并显示「AOSP 系统内置版（免 Root）」运行状态。
* **验证**：
  - `.\gradlew.bat :core-rules:test :ipc-bridge:test :app:assembleDebug --console=plain`：**`BUILD SUCCESSFUL`**。
