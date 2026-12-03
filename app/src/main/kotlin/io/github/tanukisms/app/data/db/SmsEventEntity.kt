package io.github.tanukisms.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.tanukisms.ipc.SmsEventDto
import io.github.tanukisms.ipc.SmsEventType

@Entity(
    tableName = "sms_events",
    indices = [
        Index(value = ["eventId"], unique = true),
        Index(value = ["eventType", "timestamp"]),
    ],
)
data class SmsEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val eventId: String,
    val eventType: String,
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
    val restoredToWhitelist: Boolean = false,
    val isMock: Boolean = false,
) {
    val isOtp: Boolean
        get() = eventType == SmsEventType.OTP_EXTRACTED.name

    val isSpam: Boolean
        get() = eventType == SmsEventType.BLOCKED.name || eventType == SmsEventType.OTP_BLOCKED.name

    companion object {
        fun fromDto(dto: SmsEventDto, isMock: Boolean = false): SmsEventEntity = SmsEventEntity(
            eventId = dto.eventId,
            eventType = dto.eventType.name,
            timestamp = dto.timestamp,
            subId = dto.subId,
            phoneId = dto.phoneId,
            sender = dto.sender,
            body = dto.body,
            matchedRuleId = dto.matchedRuleId,
            matchedRuleNote = dto.matchedRuleNote,
            otpCode = dto.otpCode,
            otpCompany = dto.otpCompany,
            autoInputTriggered = dto.autoInputTriggered,
            isMock = isMock,
        )
    }
}
