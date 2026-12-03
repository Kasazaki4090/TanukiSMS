# 狸短信 · TanukiSMS

> 面向原生 Android（AOSP / Pixel / Sony / Samsung）的系统级 SMS 增强管理方案：**垃圾短信底层拦截 + 短信验证码自动提取与上屏**。
> 名称取自日文 **Tanuki（狸 / 貉）**，参考 [`Kasazaki4090/NekoSMS`](https://github.com/Kasazaki4090/NekoSMS) 与 [`magisk317/XposedSmsCode`](https://github.com/magisk317/XposedSmsCode) 的核心思路，重构为 **独立 Magisk/Zygisk 模块 + 现代 Kotlin/Compose 管理端 APK**，脱离 LSPosed 依赖。

---

## 🎯 项目定位与红线

| 维度 | 规格 |
| :--- | :--- |
| **核心能力** | ① 垃圾短信系统级拦截（发件人/正文正则与通配符、黑白名单、拦截箱）<br/>② 短信验证码自动识别、自动上屏（自动输入/填充）、剪贴板复制、通知提醒、自动已读/删除 |
| **注入架构** | **Zygisk 原生模块（内嵌 LSPlant ART Hook 引擎）+ 管理端 APK**，不依赖 LSPosed |
| **Root 框架** | Magisk (Zygisk) / KernelSU (+ Zygisk Next / ReZygisk) / APatch |
| **最低系统** | **Android 11 (API 30)** 起步（不兼容 Android 10 及更早版本，详见 `DEC-002`） |
| **兼容 ROM** | 仅支持 **AOSP 原生 / Google Pixel / Sony Xperia / Samsung One UI** 正版系统；不适配魔改国产 ROM |
| **参考项目** | `reference/NekoSMS`（拦截逻辑参考）、`reference/XposedSmsCode`（验证码提取与上屏参考） |

---

## 📁 仓库目录结构

```text
d:\TanukiSMS\
├── README.md                       # 【本文件】仓库总览与索引
├── WORKFLOW.md                     # 协同研发工作流（协作模型、目录锁、SOP、管控节奏）
├── AI_TASKS.md                     # 分区工单：可直接复制给 AI 会话的提示词（P1/P2/P3）
├── DECISIONS.md                    # 架构决策记录 ADR（Zygisk+LSPlant、minSdk、IPC、ROM 边界…）
├── TODO.md                         # 宏观待办与优先级（P0~P3）
├── BUGS.md                         # 缺陷分级与回归追踪
├── result.md                       # 阶段成果与工程事件归档（Append Only）
│
├── Docs_and_Specs\                 # 【L0 契约层】跨分区共享的协议与接口规范（人类专属）
│   ├── IPC_PROTOCOL.md             #   Zygisk 模块 <-> Companion 守护 <-> APK 通信与配置同步协议
│   ├── RULE_SCHEMA.md              #   垃圾短信拦截规则 & 验证码提取规则统一 Schema（含导入/导出）
│   └── HOOK_TARGETS.md             #   Android 11~16 (AOSP/Pixel/Sony/Samsung) Telephony Hook 点清单
│
├── core-rules\                     # 【L1 领域与决策层】纯 Kotlin/JVM 规则与验证码引擎（零 Android 依赖）
│   └── ...                         #   黑白名单过滤、验证码提取、协同决策流水线、防 ReDoS 保护
│
├── ipc-bridge\                     # 【L2 通信契约层】跨进程消息体与配置快照编解码（P2/P3 共享）
│   └── ...                         #   Unix Socket 帧格式、rules.json 读写模型、事件 DTO
│
├── zygisk-module\                  # 【L3 系统注入与执行层】Zygisk C++ + LSPlant + agent.dex + 打包模板
│   ├── native\                     #   C++ Zygisk 入口、LSPlant 初始化、Companion Root 守护进程
│   ├── agent\                      #   注入 com.android.phone 的轻量 Java/Kotlin Hook 代理
│   └── template\                   #   Magisk/KernelSU/APatch 模块元信息（module.prop / customize.sh）
│
├── app\                            # 【L4 表现与持久化层】Android 管理端 APK（Kotlin + Compose + Room）
│   └── ...                         #   仪表盘、拦截箱与规则、验证码历史与策略、规则测试沙盒、备份恢复
│
├── AOSP-buildin\                   # 【预留分区 · DEC-008】AOSP / Evolution X 源码内置版（暂占位不处理）
│
└── reference\                      # 【只读参考】上游开源项目 Git Submodule（不参与编译，严禁修改）
    ├── NekoSMS\                    #   https://github.com/Kasazaki4090/NekoSMS
    └── XposedSmsCode\              #   https://github.com/magisk317/XposedSmsCode
```

---

## 🔁 工作流程

完整的多智能体协同研发工作流（协作模型、分区目录锁、单智能体 SOP、管控节奏、Android/Zygisk 专属注意事项）见 [`WORKFLOW.md`](WORKFLOW.md)。

速览：

| 阶段 | 做什么 | 位置 |
| :--- | :--- | :--- |
| **P0 环境与参考** | 准备 JDK 17 / Android SDK & NDK / ADB；克隆两个参考仓库至 `reference\` | `reference\` |
| **P0 契约冻结** | 冻结 IPC 协议、规则 Schema、Android 12~16 Telephony Hook 点清单 | `Docs_and_Specs\` |
| **P1 规则核心库** | 纯 Kotlin 实现垃圾短信匹配引擎 + 验证码提取引擎，JVM 单元测试全绿 | `core-rules\` |
| **P2 Zygisk 模块** | C++ Zygisk + LSPlant 注入 `com.android.phone`，挂钩 `InboundSmsHandler`，产出可刷 zip | `zygisk-module\` |
| **P3 管理端 APK** | Compose UI、Room 持久化、规则编辑器、状态自检、与 P2 通过契约通信 | `app\` |

进度与成果：待办记录在 [`TODO.md`](TODO.md)，缺陷记录在 [`BUGS.md`](BUGS.md)，每个分区完成后按格式追加到 [`result.md`](result.md)。

---

## 📄 开源许可

待定（参考项目 `NekoSMS` 与 `XposedSmsCode` 均涉及 GPLv3 / 开源许可，如直接复用代码须遵循 GPLv3；如完全净室重写再行评估）。
