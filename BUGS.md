# Known Bugs and Defects (BUGS.md)

> 缺陷、异常行为、回归与技术债追踪。
> 严重度：`Critical` 导致 `com.android.phone` 崩溃/断网/丢正常短信/阻塞发布 · `Major` 核心拦截或验证码上屏失效且无绕行 · `Minor` 边缘/UI/非阻塞性能问题。
> 待办类需求写 [`TODO.md`](TODO.md)，不要写在本文件。

---

## Bug Index

| Bug ID | 严重度 | 状态 | 摘要 | 发现分区 |
| :--- | :--- | :--- | :--- | :--- |
| — | — | — | 暂无记录 | — |

---

## 记录格式（复制使用）

```markdown
## BUG-00X: [标题]

### Summary
一句话描述症状。

### Severity
Critical / Major / Minor

### Environment
* 机型 / ROM：如 Pixel 8 (Android 15 Stock) / Xperia 1 VI (Android 14) / Galaxy S24 (One UI 6.1)
* Root / Zygisk 框架：如 Magisk 28.x (Zygisk) / KernelSU + Zygisk Next x.y
* 模块与 APK 版本：TanukiSMS-Zygisk vX.Y.Z / APK vX.Y.Z
* 触发短信脱敏样本：（切勿保留真实手机号或有效验证码）

### Reproduction Steps
1. ...
2. Observed: 实际表现（附关键 logcat 摘要）
3. Expected: 期望表现

### Root Cause Analysis
代码或系统层面的原因（如特定 ROM 的 `InboundSmsHandler` 签名差异、SELinux denial、AOT 未去优化、正则回溯等）。

### Resolution & Prevention
修复方式与新增的回归自测（`core-rules` 单测样本 / Hook 签名校验 / 真机用例）。

### Status
Open / Fixed (日期或 commit)
```
