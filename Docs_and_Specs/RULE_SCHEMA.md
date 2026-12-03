# TanukiSMS 规则与决策契约 (RULE_SCHEMA.md)

> **分区归属**：`P0 契约区`（只读分发，严禁 P1/P2/P3 私自修改字段）。
> **适用范围**：`core-rules`（L1 规则引擎）、`ipc-bridge`（L2 快照模型）、`zygisk-module`（L3 执行层）、`app`（L4 编辑器与沙盒）。
> **协议版本**：`schemaVersion = 1`

---

## 1. 统一短信决策流水线（5 级优先级）

所有收到或沙盒测试的短信，均封装为 `SmsInput(sender, body, subId, timestamp, isContact)`，严格按以下顺序判定，**先命中先裁决**：

```text
[Stage 0] 全局开关检查
  └─ settings.enabled == false → Decision.PASS (reason = "global_disabled")

[Stage 1] 通讯录白名单（可选）
  └─ settings.whitelistContacts == true && input.isContact == true
       → 标记 exemptFromBlock = true，直接跳至 [Stage 3] 验证码检测

[Stage 2] 用户白名单规则（action == "allow"）
  └─ 按 priority 升序遍历启用中的 ALLOW 规则：
       └─ 命中任意一条 → 标记 exemptFromBlock = true (matchedAllowRule)，跳至 [Stage 3]

[Stage 3] 验证码识别与提取（XposedSmsCode 引擎）
  └─ settings.otpEnabled == true：
       ├─ 3a. 先匹配用户自定义 OtpRule（company + codeKeyword + codeRegex）
       ├─ 3b. 未命中则用 otpKeywordsRegex 初筛，再用通用验证码提取器抽取 4~8 位码与公司名（【...】/[...]）
       └─ 若成功提取 code：
            ├─ 若 exemptFromBlock == true 或 settings.protectOtpFromBlacklist == true：
            │    → Decision.OTP_ALLOW(code, company, actions = autoInput / copy / notify / markRead / delete)
            └─ 否则继续进 [Stage 4]，若命中黑名单则返回 Decision.OTP_BLOCK(code, matchedBlockRule)

[Stage 4] 用户黑名单规则（action == "block"）
  └─ 若 exemptFromBlock == true → Decision.ALLOW(matchedAllowRule or "contact_whitelist")
  └─ 按 priority 升序遍历启用中的 BLOCK 规则：
       ├─ 命中任意一条 → Decision.BLOCK(matchedBlockRule)
       └─ 全部未命中 → Decision.ALLOW(reason = "no_rule_matched")
```

> **核心不变量**：
> 1. 任何规则的正则语法错误、匹配超时（单条规则上限 50ms / 正文截断保护 4096 字符）必须捕获并视为「未命中」，**严禁抛出异常中断流水线**（Fail-Open）。
> 2. 同一条规则若同时配置了 `sender` 与 `body`，两者为 **AND** 关系；若两者皆为 `null`，该规则无效跳过。

---

## 2. 统一规则快照 JSON Schema (`rules.json`, v1)

```json
{
  "schemaVersion": 1,
  "updatedAt": 1764555300000,
  "settings": {
    "enabled": true,
    "whitelistContacts": true,
    "otpEnabled": true,
    "protectOtpFromBlacklist": true,
    "otpActions": {
      "autoInput": true,
      "autoInputMode": "root_then_accessibility",
      "autoInputDelayMs": 200,
      "copyToClipboard": true,
      "showNotification": true,
      "autoCancelNotificationSec": 30,
      "markAsRead": false,
      "deleteSms": false
    }
  },
  "otpConfig": {
    "keywordsRegex": "验证码|校验码|检验码|确认码|激活码|动态码|安全码|验证代码|校验代码|检验代码|激活代码|确认代码|动态代码|安全代码|登入码|认证码|识别码|短信口令|动态密码|交易码|上网密码|随机码|动态口令|驗證碼|校驗碼|檢驗碼|確認碼|激活碼|動態碼|驗證代碼|校驗代碼|檢驗代碼|確認代碼|激活代碼|動態代碼|登入碼|認證碼|識別碼|認証コード|確認コード|ワンタイムパスワード|(?i)\\b(otp|verification|verify|pin|passcode|password|code|secure\\s*code)\\b",
    "customRules": [
      {
        "id": "otp-sample-1",
        "enabled": true,
        "company": "示例银行",
        "codeKeyword": "动态密码",
        "codeRegex": "(?<!\\d)\\d{6}(?!\\d)"
      }
    ]
  },
  "filters": [
    {
      "id": "allow-otp-keywords",
      "enabled": true,
      "priority": 10,
      "action": "allow",
      "note": "验证码关键词白名单",
      "sender": null,
      "body": {
        "mode": "regex",
        "pattern": "...",
        "caseSensitive": false
      }
    }
  ]
}
```

### 字段枚举定义

| 字段 | 允许值 | 说明 |
| :--- | :--- | :--- |
| `filter.action` | `"allow"` \| `"block"` | 白名单 / 黑名单 |
| `pattern.mode` | `"regex"` \| `"wildcard"` \| `"contains"` \| `"prefix"` \| `"suffix"` \| `"equals"` | 6 种匹配模式，与 NekoSMS 完全对齐 |
| `pattern.caseSensitive` | `boolean` | 默认 `false`（不区分大小写） |
| `otpActions.autoInputMode` | `"root_only"` \| `"accessibility_only"` \| `"root_then_accessibility"` \| `"disabled"` | 自动上屏策略 |

---

## 3. 内置默认规则集（首发预设）

完整 JSON 见同目录 [`default_rules_preset.json`](default_rules_preset.json)，整合自：
1. **用户实测黑名单 + 增强白名单**（同步导出 NekoSMS v3 兼容版 [`nekosms_v3_export.json`](nekosms_v3_export.json)）：
   - **白名单（ALLOW）**：
     - 验证码/口令关键词白名单（合并 `XposedSmsCode` 官方 `default_smscode_keywords` 与用户原有简繁/英文/日文正则）；
     - 银行真动账/账单/风控提醒白名单（按「尾号/账户 + 消费/扣款/入账/余额/冻结…」联合匹配，保真动账不放贷款广告）；
     - 快递/物流/出行/生活/政务白名单（在原白名单基础上补充取件码、驿站、丰巢、菜鸟、派送、签收、航班/车次、水电燃气、挂号就诊等）。
   - **黑名单（BLOCK）**：
     - 银行/网贷/信用卡分期与提额广告（按「预授信/备用金/消费贷/分期/年化利率… + 领取/申请/退订/回T…」联合匹配）；
     - `106` 开头且含退订/回复字样（`^0?106.*$` AND `[拒退购复详回Tt][拒回复退TtdD]`）；
     - `10001` 营销短信（`sender contains 10001` AND `body regex [抢购]?.*\d+元`）；
     - 境外/非标准 +86 号码（`^(\+|00)((?!86).*|(86\d{10}))$`）；
     - 营销/诈骗/导流/网址关键词（`公益短信|诈骗|(?:[\u4e00-\u9fa5+][Vv]|[Vv][\u4e00-\u9fa5]|(?<![a-zA-Z0-9])[Vv](?![a-zA-Z0-9]))|薇|力口|反诈|宣传|推进|强化|com|cn`：精准命中 `加V`、`加v138...`、`+V`、`v号`、`V信`、独立 `V`，放行普通英文单词及 `v2.0`/`5V`）；
     - `10016` 联通营销号（修正为 `wildcard: "*10016"`，导入器同时兼容原格式）。

---

## 4. 上游备份格式兼容（导入器要求）

P1 `core-rules` 的导入器必须原生支持以下两种历史格式一键转换为 `TanukiSMS v1`：
1. **NekoSMS Backup v3**：顶层 `{"version": 3, "filters": [...]}`，字段 `case_sensitive` 映射为 `caseSensitive`，自动补全 `id`、`enabled = true`、`priority`。
2. **XposedSmsCode Rules JSON**：映射 `company`、`codeKeyword`、`codeRegex` 到 `otpConfig.customRules`。
