# TODO — TanukiSMS（狸短信）仓库待办

> 任务来源：用户核心需求（NekoSMS + XposedSmsCode 融合、Zygisk 模块 + APK、原生 AOSP/Pixel/Sony/Samsung、Android 12+）、[`DECISIONS.md`](DECISIONS.md)、[`WORKFLOW.md`](WORKFLOW.md)。
> 优先级：`P0` MVP 必需 · `P1` 首个可用版本 · `P2` 体验增强 · `P3` 可选探索。
> 缺陷不写在本文件，记录到 [`BUGS.md`](BUGS.md)。

---

## 1. 环境、参考源码与契约（P0 前置）

- [x] P0 [参考] 将 `Kasazaki4090/NekoSMS` 与 `magisk317/XposedSmsCode` 作为 Git Submodule 拉入 `reference\`
- [ ] P0 [环境] 确认本机 JDK 17、Android SDK (API 30~36)、Android NDK (r27+)、CMake、ADB 工具链就绪
- [x] P0 [决策] 拍板 `DEC-002`：确定最低系统为 **Android 11 (API 30)**
- [ ] P0 [决策] 人类架构师确认 `DEC-005`（IPC 方案）与 `DEC-006`（自动上屏主策略）
- [x] P0 [契约] 编写并冻结 `Docs_and_Specs\RULE_SCHEMA.md`（垃圾短信规则 + 验证码提取规则 JSON Schema，含默认预设 `default_rules_preset.json`）
- [x] P0 [契约] 编写并冻结 `Docs_and_Specs\IPC_PROTOCOL.md`（Zygisk Companion ↔ `com.android.phone` ↔ APK 通信与配置热加载协议）
- [x] P0 [契约] 编写并冻结 `Docs_and_Specs\HOOK_TARGETS.md`（梳理 Android 11~16 AOSP/Pixel/Sony 与 Samsung One UI 的 `InboundSmsHandler` 签名差异）
- [x] P0 [工程] 初始化根目录 Gradle 多模块骨架（`settings.gradle.kts` / `build.gradle.kts` / `.gitignore` / Gradle Wrapper）

## 2. Partition 1 · 共享规则与验证码引擎（`core-rules\` & `ipc-bridge\`）

- [x] P0 搭建纯 Kotlin/JVM 模块（零 Android 依赖），接入 `kotlinx.serialization`
- [x] P0 实现垃圾短信拦截引擎（黑白名单优先级、发件人/正文、通配符/正则、大小写选项）
- [x] P0 实现验证码提取引擎（关键词筛选、4~8 位数字/混合码正则、自定义规则、发件人/来源识别）
- [x] P0 实现 ReDoS 防护与非法正则容错机制（绝不抛未捕获异常）
- [x] P1 编写 30+ 真实短信样本单元测试集（中/英/日验证码 + 银行动账/贷款广告 + 快递 + 微信 V 缩写 + 畸形边界）
- [x] P2 实现 NekoSMS v3 / XposedSmsCode 历史规则一键导入转换器
- [x] P0 实现 `ipc-bridge\` 跨进程二进制帧编解码与 DTO 模型（供 P2/P3 共享）

## 3. Partition 2 · Zygisk 原生注入模块（`zygisk-module\`）

- [x] P0 搭建 Zygisk API v4 C++ 模块工程（CMake + NDK，`arm64-v8a`），实现非 `com.android.phone` 进程立即 `DLCLOSE_MODULE_LIBRARY`
- [x] P0 集成内嵌 **LSPlant** (+ Dobby) ART Hook 引擎与 `InMemoryDexClassLoader`，在 `com.android.phone` 中加载轻量 `agent.dex`
- [x] P0 实现 `InboundSmsHandler` Hook（覆盖 Android 11~16 AOSP/Pixel/Sony 标准签名）+ 全链路 Fail-Open 兜底
- [x] P0 实现 Zygisk Companion Root 进程：安全读取 `/data/adb/tanukisms/rules.json` 与接收 Hook 侧事件上报（先 `fsync` 再 `ACK_OK`）
- [x] P1 接入 `core-rules`：命中黑名单先上报落盘再丢弃短信；命中验证码触发事件上报与 Root `execv` 自动上屏
- [x] P1 适配 Samsung One UI（`SemInboundSmsHandler` 动态探测 + `SmsEventDeduplicator` 3 秒去重）
- [x] P1 编写 Magisk / KernelSU / APatch 模块打包脚本（`module.prop` / `customize.sh` / `build_module.ps1` → `TanukiSMS-Zygisk.zip`）
- [x] P1 [环境] 在 Android SDK 中安装 NDK (`30.0.16248370`) + CMake (`4.1.2`)，编译产出 `zygisk/arm64-v8a.so` 并打入最终 zip
- [ ] P2 实现验证码短信自动标记已读与可选延迟删除（参考 XposedSmsCode）
- [ ] P3 验证多卡（Dual SIM / eSIM）短信拦截与来源卡槽标识

## 4. Partition 3 · 管理端 APK（`app\`）

- [x] P0 搭建 Android 11+ (API 30+) Jetpack Compose (Material 3) + Room + Coroutines 应用骨架
- [x] P0 实现 Mock IPC 数据源与规则测试沙盒（输入发件人+内容实时调用 `core-rules` 预览判定结果）
- [x] P0 实现首页仪表盘（模块激活状态、Hook 健康度、今日拦截与验证码统计）
- [x] P1 实现垃圾短信模块：拦截箱列表、详情查看、一键恢复/加白名单、黑白名单规则编辑器
- [x] P1 实现验证码模块：验证码历史记录、自定义提取规则/关键词编辑、自动上屏策略开关（Root 输入 / 无障碍备选 / 剪贴板 / 通知）
- [x] P1 对接真实 `IPC_PROTOCOL.md`：配置原子写入同步 + 接收模块上报事件并入库通知
- [x] P2 实现规则备份/恢复（JSON 导入导出）与 NekoSMS / XposedSmsCode 规则迁移入口
- [x] P2 狸（Tanuki）主题品牌图标、通知渠道定制与快捷操作（通知栏一键复制/删除）

## 5. 集成与真机验收

- [ ] P0 真机刷入 Zygisk 模块 + 安装 APK，验证 `com.android.phone` 注入成功且普通 App `/proc/<pid>/maps` 无残留
- [ ] P0 端到端实测「垃圾短信拦截」：原生短信 App 零感知、APK 拦截箱准确落盘
- [ ] P0 端到端实测「验证码自动上屏」：主流输入框自动填入 + 剪贴板/通知回落正常
- [ ] P1 跨机型兼容验收：Google Pixel / Sony Xperia / Samsung One UI（Android 11~16）
- [ ] P2 稳定性长测：连续接收多条长短信（Multipart PDU 拼接）、飞行模式切换、`com.android.phone` 零崩溃
