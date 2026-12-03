# TanukiSMS 系统 Hook 目标矩阵 (HOOK_TARGETS.md)

> **分区归属**：`P0 契约区`（只读分发）。
> **适用范围**：`zygisk-module/native`、`zygisk-module/agent`。
> **兼容范围**：**Android 11 ~ Android 16 (API 30 ~ 36)**，仅限 **AOSP / Google Pixel / Sony Xperia / Samsung One UI**。

---

## 1. 目标进程与最小侵入约束

| 项目 | 约定 |
| :--- | :--- |
| **唯一目标进程** | `com.android.phone`（UID `1001` / `radio`） |
| **非目标进程动作** | 在 `preAppSpecialize` 中检查 `nice_name != "com.android.phone"` 时，立即调用 `api->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY)` 卸载 `.so`，零内存残留 |
| **Hook 引擎** | 内嵌 **LSPlant** (+ Dobby) ART Hook，自动处理 Android 11~16 AOT 内联去优化（`Deoptimize`）与 Hidden API 绕过 |
| **异常红线** | 所有 Hook 回调（`Constructor`、`dispatchIntent`）必须最外层 `try-catch(Throwable)`，异常记日志后**原样放行原方法（Fail-Open）** |

---

## 2. 核心目标类：`com.android.internal.telephony.InboundSmsHandler`

基于 `reference/NekoSMS` (`SmsHandlerHook.java`) 与 `reference/XposedSmsCode` (`SmsHandlerHook.kt`) 验证过的 Android 11~16 签名矩阵：

### 2.1 构造函数 Hook（用于捕获 `Context` 与 `InboundSmsHandler` 实例）

优先采用**动态遍历 `getDeclaredConstructors()` 匹配关键参数类型**（包含 `Context.class`）+ 精确签名兜底，避免小版本补丁加减参数导致失配：

| Android 版本 | API Level | AOSP 标准构造函数签名 |
| :--- | :--- | :--- |
| **Android 11 ~ 13** | API 30 ~ 33 | `(String, Context, SmsStorageMonitor, Phone)` |
| **Android 14** | API 34 | `(String, Context, SmsStorageMonitor, Phone, Looper)` |
| **Android 15 ~ 16** | API 35 ~ 36 | `(String, Context, SmsStorageMonitor, Phone, Looper, FeatureFlags)`<br/>*注：`FeatureFlags` 类名可能为 `com.android.internal.telephony.flags.FeatureFlags` 或 `com.android.internal.hidden_from_bootclasspath.com.android.internal.telephony.flags.FeatureFlags`* |

> **Hook 策略**：不写死单一构造函数签名；遍历 `InboundSmsHandler.class.declaredConstructors`，只要参数列表包含 `Context.class` 即挂钩，并在 `after` 回调中提取 `Context` 参数。

### 2.2 短信派发拦截点：`dispatchIntent(...)`

仅处理 `intent.action == Telephony.Sms.Intents.SMS_DELIVER_ACTION` 的调用（忽略 WAP Push / 其他内部广播）：

| Android 版本 | API Level | `dispatchIntent` 签名 | `resultReceiver` 索引 | `subId` 索引 |
| :--- | :--- | :--- | :--- | :--- |
| **Android 11** | API 30 | `(Intent, String, String, Bundle, BroadcastReceiver, UserHandle, int)` | `args[4]` | `args[6]` |
| **Android 12 ~ 16** | API 31 ~ 36 | `(Intent, String, String, Bundle, InboundSmsHandler$SmsBroadcastReceiver, UserHandle, int)` | `args[4]` | `args[6]` |

> **Hook 策略**：同样按方法名 `"dispatchIntent"` 动态扫描 `declaredMethods`，匹配满足 `paramCount >= 7 && paramTypes[0] == Intent.class && BroadcastReceiver.class.isAssignableFrom(paramTypes[4])` 的重载，自动兼容 Android 11~16 及未来小改。

---

## 3. 安全拦截（阻断短信）的标准步骤

当 `core-rules` 返回 `BLOCK` 或 `OTP_BLOCK` 时，**严格按以下顺序执行**（源自 NekoSMS 防丢短信铁律）：

1. **先上报落盘**：通过 Zygisk Companion 发送 `REPORT_EVENT`，**等待收到 `ACK_OK`**（确认已 `fsync` 落入 `/data/adb/tanukisms/events/`）。若上报失败，则记录错误并**放行原短信**，防止静默吞短信。
2. **清理 Raw 表**：
   - `long token = Binder.clearCallingIdentity()`
   - 从 `smsReceiver`（`args[4]`）反射读取 `mDeleteWhere` 与 `mDeleteWhereArgs`；
   - 调用 `InboundSmsHandler.deleteFromRawTable(deleteWhere, deleteWhereArgs, MARK_DELETED /* = 2 */)`；
   - `finally { Binder.restoreCallingIdentity(token); }`
3. **结束状态机**：调用 `inboundSmsHandler.sendMessage(EVENT_BROADCAST_COMPLETE /* = 3 */)`，防止 `InboundSmsHandler` 卡死在 `DeliveringState` 导致后续所有短信收不到。
4. **阻断原方法**：拦截 Hook 返回 `null`，不调用原 `dispatchIntent`。

---

## 4. ROM 专属适配矩阵（AOSP / Pixel / Sony / Samsung）

| ROM / 厂商 | 差异点 | 适配策略 |
| :--- | :--- | :--- |
| **AOSP 原生** | 标准签名，无额外封装 | 直接走第 2 节标准路径 |
| **Google Pixel** | 同 AOSP；Android 14~16 AOT 内联积极 | 确保 LSPlant 对 `dispatchIntent` 及调用方（`processMessagePart`）执行 `Deoptimize` |
| **Sony Xperia** | 高度接近 AOSP；双卡机型注意 `subId` 与 `phoneId` 同步 | 拦截前确保读取 `mPhone.getPhoneId()` 与 `args[6]` (`subId`) |
| **Samsung One UI** | 可能在 `SemInboundSmsHandler`（`InboundSmsHandler` 子类）中重载或扩展 `dispatchIntent` / 额外参数（如 `int simSlot` / `boolean`） | 1. 除 `InboundSmsHandler` 外，额外探测 `com.android.internal.telephony.SemInboundSmsHandler`；<br/>2. 若子类覆写了 `dispatchIntent` 则一并挂钩，并通过 `(eventHash / timestamp)` 去重，防止父子类重复触发；<br/>3. 首次安装加载时打印所有匹配方法签名至 `status.json`，便于远程排障。 |

---

## 5. 通讯录白名单查询（在 `com.android.phone` 侧执行）

- 借鉴 NekoSMS，若 `settings.whitelistContacts == true`，直接在 `com.android.phone` 内使用 `PhoneLookup.CONTENT_FILTER_URI` 查询 `sender` 是否为联系人（`com.android.phone` 原生具备读取通讯录权限，管理端 APK 无需申请 `READ_CONTACTS`）。
- 查询逻辑同样包裹在 `try-catch` 内且设置防空保护，查询失败默认返回 `false`。
