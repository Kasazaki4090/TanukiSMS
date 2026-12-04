package io.github.tanukisms.rules.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RulesSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val updatedAt: Long = 0L,
    val settings: RuleSettings = RuleSettings(),
    val otpConfig: OtpConfig = OtpConfig(),
    val filters: List<FilterRule> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@Serializable
data class RuleSettings(
    val enabled: Boolean = true,
    val whitelistContacts: Boolean = true,
    val otpEnabled: Boolean = true,
    val protectOtpFromBlacklist: Boolean = true,
    val otpActions: OtpActionSettings = OtpActionSettings(),
)

@Serializable
enum class AutoInputMode {
    @SerialName("root_only")
    ROOT_ONLY,

    @SerialName("accessibility_only")
    ACCESSIBILITY_ONLY,

    @SerialName("root_then_accessibility")
    ROOT_THEN_ACCESSIBILITY,

    @SerialName("disabled")
    DISABLED,
}

@Serializable
data class OtpActionSettings(
    val autoInput: Boolean = true,
    val autoInputMode: AutoInputMode = AutoInputMode.ROOT_THEN_ACCESSIBILITY,
    val autoInputDelayMs: Long = 200L,
    val autoInputIntervalMs: Long = 0L,
    val autoEnter: Boolean = false,
    val copyToClipboard: Boolean = true,
    val showToast: Boolean = true,
    val showNotification: Boolean = true,
    val autoCancelNotificationSec: Int = 30,
    val markAsRead: Boolean = false,
    val deleteSms: Boolean = false,
)

@Serializable
data class OtpConfig(
    val keywordsRegex: String = DEFAULT_KEYWORDS_REGEX,
    val customRules: List<OtpRule> = emptyList(),
) {
    companion object {
        const val DEFAULT_KEYWORDS_REGEX =
            "验证码|校验码|检验码|确认码|激活码|动态码|安全码|验证代码|校验代码|检验代码|激活代码|确认代码|动态代码|安全代码|登入码|认证码|识别码|短信口令|动态密码|交易码|上网密码|随机码|动态口令|驗證碼|校驗碼|檢驗碼|確認碼|激活碼|動態碼|驗證代碼|校驗代碼|檢驗代碼|確認代碼|激活代碼|動態代碼|登入碼|認證碼|識別碼|認証コード|確認コード|ワンタイムパスワード|(?i)\\b(otp|verification|verify|pin|passcode|password|code|secure\\s*code)\\b"
    }
}

@Serializable
data class OtpRule(
    val id: String,
    val enabled: Boolean = true,
    val company: String = "",
    val codeKeyword: String = "",
    val codeRegex: String,
)

@Serializable
enum class FilterAction {
    @SerialName("allow")
    ALLOW,

    @SerialName("block")
    BLOCK,
}

@Serializable
enum class MatchMode {
    @SerialName("regex")
    REGEX,

    @SerialName("wildcard")
    WILDCARD,

    @SerialName("contains")
    CONTAINS,

    @SerialName("prefix")
    PREFIX,

    @SerialName("suffix")
    SUFFIX,

    @SerialName("equals")
    EQUALS,
}

@Serializable
data class PatternSpec(
    val mode: MatchMode,
    val pattern: String,
    val caseSensitive: Boolean = false,
)

@Serializable
data class FilterRule(
    val id: String,
    val enabled: Boolean = true,
    val priority: Int = 100,
    val action: FilterAction,
    val note: String = "",
    val sender: PatternSpec? = null,
    val body: PatternSpec? = null,
)

data class SmsInput(
    val sender: String,
    val body: String,
    val subId: Int = -1,
    val timestamp: Long = 0L,
    val isContact: Boolean = false,
)

data class OtpMatch(
    val code: String,
    val company: String,
    val matchedCustomRuleId: String? = null,
)

sealed interface SmsDecision {
    val shouldBlock: Boolean

    data class Pass(val reason: String) : SmsDecision {
        override val shouldBlock: Boolean = false
    }

    data class Allow(
        val reason: String,
        val matchedRule: FilterRule? = null,
    ) : SmsDecision {
        override val shouldBlock: Boolean = false
    }

    data class Block(
        val matchedRule: FilterRule,
    ) : SmsDecision {
        override val shouldBlock: Boolean = true
    }

    data class OtpAllow(
        val otp: OtpMatch,
        val actions: OtpActionSettings,
        val matchedAllowRule: FilterRule? = null,
        val reason: String = "otp_protected",
    ) : SmsDecision {
        override val shouldBlock: Boolean = false
    }

    data class OtpBlock(
        val otp: OtpMatch,
        val matchedBlockRule: FilterRule,
    ) : SmsDecision {
        override val shouldBlock: Boolean = true
    }
}
