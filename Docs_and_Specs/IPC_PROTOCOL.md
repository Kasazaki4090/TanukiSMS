# TanukiSMS 跨进程通信契约 (IPC_PROTOCOL.md)

> **分区归属**：`P0 契约区`（只读分发，严禁 P2/P3 私自修改协议）。
> **适用范围**：`ipc-bridge`（L2 编解码）、`zygisk-module`（L3 Native Companion + `agent.dex`）、`app`（L4 管理端 APK）。
> **协议版本**：`ipcVersion = 1`

---

## 1. 通信拓扑与权限隔离设计

`com.android.phone` 运行在 `radio` 域（UID 1001），管理端 APK 运行在 `untrusted_app` 域，二者受 SELinux 严格隔离。因此所有跨进程数据交换统一经由 **Zygisk Companion Root 进程**与 `/data/adb/tanukisms/` 目录中转：

```mermaid
sequenceDiagram
    participant Phone as com.android.phone (agent.dex, UID 1001)
    participant Comp as Zygisk Companion (C++, Root UID 0)
    participant Store as /data/adb/tanukisms/ (0700 root:root)
    participant App as TanukiSMS APK (Compose + Room)

    Note over App,Store: 1. 规则下发与热加载
    App->>Store: Root 原子写入 rules.json.tmp → rename 为 rules.json
    Phone->>Comp: connectCompanion() 请求 GET_RULES(lastUpdatedAt)
    Comp->>Store: 读取 rules.json（若 updatedAt 未变返回 NOT_MODIFIED）
    Comp-->>Phone: 返回最新 rules.json 字节流

    Note over Phone,App: 2. 拦截 / 验证码事件上报（先存再删）
    Phone->>Comp: connectCompanion() 上报 REPORT_EVENT(json)
    Comp->>Store: 追加写入 events/pending_<ts>_<id>.json 并 fsync
    Comp-->>Phone: ACK_OK（确认已安全落盘，Phone 侧才可执行拦截删除）
    Comp->>App: am broadcast 显式唤醒 TanukiSMS Receiver 拉取新事件
    App->>Store: Root 读取并导入 Room DB 后删除已消费 pending 文件

    Note over Phone,Comp: 3. 验证码 Root 自动上屏
    Phone->>Comp: connectCompanion() 请求 AUTO_INPUT(code, delayMs)
    Comp->>Comp: 延迟 delayMs 后执行 `input text <code>`（严格校验仅含 [0-9A-Za-z-]）
    Comp-->>Phone: ACK_OK / ACK_ERR
```

---

## 2. 磁盘目录契约 (`/data/adb/tanukisms/`)

| 路径 | 权限 | 读写方 | 说明 |
| :--- | :--- | :--- | :--- |
| `/data/adb/tanukisms/rules.json` | `0600 root:root` | APK 写（Root 原子 rename） / Companion 读 | 符合 `RULE_SCHEMA.md` v1 的完整规则快照 |
| `/data/adb/tanukisms/status.json` | `0600 root:root` | Companion 写 / APK 读（Root） | 模块运行状态、版本号、Hook 签名命中情况、最近心跳时间 |
| `/data/adb/tanukisms/events/` | `0700 root:root` | Companion 写 / APK 消费并删除 | 待 APK 入库的拦截与验证码事件队列（单文件单事件，防并发损坏） |
| `/data/adb/tanukisms/logs/` | `0700 root:root` | Companion 写 / APK 读 | 模块脱敏诊断日志（单文件 ≤ 1MB，最多轮转 3 份） |

> **安全红线**：严禁对 `/data/adb/tanukisms/` 使用 `chmod 777`；严禁在日志中默认明文打印完整验证码或完整手机号（仅在用户手动开启「调试详细日志」时临时启用）。

---

## 3. Zygisk Companion 二进制帧协议（`agent.dex` ↔ `native` Companion）

通过 Zygisk `api->connectCompanion()` 返回的 Unix Domain Socket `fd` 进行请求-响应通信。帧格式极简（小端序 Little-Endian）：

```text
+------------------+------------------+------------------+--------------------+
| magic (4B)       | cmd (2B)         | flags (2B)       | payload_len (4B)   |
| 0x544E4B53 "TNKS"| uint16           | uint16 (reserved)| uint32 (<= 1MB)    |
+------------------+------------------+------------------+--------------------+
| payload (UTF-8 JSON, payload_len bytes)                                     |
+-----------------------------------------------------------------------------+
```

### 命令码 (`cmd`)

| `cmd` | 名称 | 请求 Payload (JSON) | 响应 Payload (JSON) |
| :--- | :--- | :--- | :--- |
| `0x0001` | `PING_STATUS` | `{"sdkInt":34,"manufacturer":"Google","model":"Pixel 8","hookOk":true,"hookDetail":"dispatchIntent31"}` | `{"ok":true,"moduleVersion":"0.1.0"}` |
| `0x0002` | `GET_RULES` | `{"knownUpdatedAt":1764555300000}` | `{"ok":true,"modified":false}` 或 `{"ok":true,"modified":true,"rulesJson":{...}}` |
| `0x0003` | `REPORT_EVENT` | 见第 4 节 `SmsEventDto` | `{"ok":true,"eventId":"..."}` |
| `0x0004` | `AUTO_INPUT` | `{"code":"123456","delayMs":200}` | `{"ok":true}` 或 `{"ok":false,"error":"invalid_code"}` |

> **命令注入防护（红线）**：`AUTO_INPUT` 仅允许 `code` 匹配严格正则 `^[0-9A-Za-z\-]{3,16}$`，Companion 侧通过 `fork` + `execve("/system/bin/input", {"input", "text", code, nullptr}, ...)` 直接调用，**严禁拼接 shell 字符串调用 `system()`**。

---

## 4. 事件上报 DTO (`SmsEventDto`)

```json
{
  "ipcVersion": 1,
  "eventId": "evt-1764555301234-a1b2",
  "eventType": "BLOCKED | OTP_EXTRACTED | OTP_BLOCKED",
  "timestamp": 1764555301234,
  "subId": 1,
  "phoneId": 0,
  "sender": "106900001234",
  "body": "【某平台】您的验证码是123456，5分钟内有效。",
  "matchedRuleId": "allow-otp-smscode",
  "matchedRuleNote": "验证码/口令白名单",
  "otpCode": "123456",
  "otpCompany": "某平台",
  "autoInputTriggered": true
}
```

---

## 5. APK 唤醒约定

Companion 将事件写入 `/data/adb/tanukisms/events/pending_<ts>_<id>.json` 并 `fsync` 后，异步触发显式广播唤醒 APK：
- **Action**：`io.github.tanukisms.action.NEW_EVENT`
- **Component**：`io.github.tanukisms.app/.receiver.EventWakeReceiver`
- **Extra**：仅传 `event_id`（不通过明文 Broadcast 传短信正文，避免被其他监听者窥探）。
- APK 收到广播（或用户打开 App）后，读取 `events/` 下所有 `pending_*.json` 批量写入 Room，发送用户通知（如开启），再删除已消费文件。
