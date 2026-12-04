package io.github.tanukisms.ipc

import io.github.tanukisms.rules.model.RulesSnapshot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

object IpcConstants {
    const val IPC_VERSION = 1
    const val FRAME_MAGIC: Int = 0x544E4B53 // "TNKS"
    const val MAX_PAYLOAD_BYTES: Int = 1024 * 1024 // 1 MB

    const val CMD_PING_STATUS: UShort = 0x0001u
    const val CMD_GET_RULES: UShort = 0x0002u
    const val CMD_REPORT_EVENT: UShort = 0x0003u
    const val CMD_AUTO_INPUT: UShort = 0x0004u

    const val DATA_ROOT_DIR = "/data/adb/tanukisms"
    const val RULES_FILE_PATH = "$DATA_ROOT_DIR/rules.json"
    const val STATUS_FILE_PATH = "$DATA_ROOT_DIR/status.json"
    const val EVENTS_DIR_PATH = "$DATA_ROOT_DIR/events"
    const val LOGS_DIR_PATH = "$DATA_ROOT_DIR/logs"

    const val ACTION_NEW_EVENT = "io.github.tanukisms.action.NEW_EVENT"
    const val EXTRA_EVENT_ID = "event_id"

    val SAFE_OTP_CODE_REGEX = Regex("^[0-9A-Za-z\\-]{3,16}$")

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
    }
}

@Serializable
enum class SmsEventType {
    @SerialName("BLOCKED")
    BLOCKED,

    @SerialName("OTP_EXTRACTED")
    OTP_EXTRACTED,

    @SerialName("OTP_BLOCKED")
    OTP_BLOCKED,
}

@Serializable
data class SmsEventDto(
    val ipcVersion: Int = IpcConstants.IPC_VERSION,
    val eventId: String,
    val eventType: SmsEventType,
    val timestamp: Long,
    val subId: Int = -1,
    val phoneId: Int = -1,
    val sender: String,
    val body: String,
    val matchedRuleId: String? = null,
    val matchedRuleNote: String? = null,
    val otpCode: String? = null,
    val otpCompany: String? = null,
    val autoInputTriggered: Boolean = false,
)

@Serializable
data class PingStatusRequest(
    val sdkInt: Int,
    val manufacturer: String,
    val model: String,
    val hookOk: Boolean,
    val hookDetail: String,
)

@Serializable
data class PingStatusResponse(
    val ok: Boolean,
    val moduleVersion: String = "",
    val error: String? = null,
)

@Serializable
data class GetRulesRequest(
    val knownUpdatedAt: Long = 0L,
)

@Serializable
data class GetRulesResponse(
    val ok: Boolean,
    val modified: Boolean = false,
    val rulesJson: RulesSnapshot? = null,
    val error: String? = null,
)

@Serializable
data class ReportEventResponse(
    val ok: Boolean,
    val eventId: String? = null,
    val error: String? = null,
)

@Serializable
data class AutoInputRequest(
    val code: String,
    val delayMs: Long = 200L,
    val intervalMs: Long = 0L,
    val autoEnter: Boolean = false,
) {
    fun isValidCode(): Boolean = IpcConstants.SAFE_OTP_CODE_REGEX.matches(code)
}

@Serializable
data class AutoInputResponse(
    val ok: Boolean,
    val error: String? = null,
)
