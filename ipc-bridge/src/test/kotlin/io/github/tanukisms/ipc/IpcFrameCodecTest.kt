package io.github.tanukisms.ipc

import kotlinx.serialization.encodeToString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class IpcFrameCodecTest {

    @Test
    fun `encodes and decodes binary IPC frame round-trip`() {
        val dto = SmsEventDto(
            eventId = "evt-1",
            eventType = SmsEventType.OTP_EXTRACTED,
            timestamp = 1764556060000L,
            subId = 1,
            phoneId = 0,
            sender = "95555",
            body = "【招行】验证码123456",
            otpCode = "123456",
            otpCompany = "招行",
            autoInputTriggered = true,
        )
        val payload = IpcConstants.json.encodeToString(dto)
        val out = ByteArrayOutputStream()
        IpcFrameCodec.writeFrame(out, IpcConstants.CMD_REPORT_EVENT, payload)

        val frame = IpcFrameCodec.readFrame(ByteArrayInputStream(out.toByteArray()))
        assertEquals(IpcConstants.CMD_REPORT_EVENT, frame.cmd)
        val decoded = IpcConstants.json.decodeFromString<SmsEventDto>(frame.payloadText)
        assertEquals(dto, decoded)
    }

    @Test
    fun `rejects invalid magic header`() {
        val badBytes = ByteArray(12) { 0x00 }
        assertThrows(IllegalArgumentException::class.java) {
            IpcFrameCodec.readFrame(ByteArrayInputStream(badBytes))
        }
    }

    @Test
    fun `validates safe OTP code against command injection`() {
        assertTrue(AutoInputRequest("123456").isValidCode())
        assertTrue(AutoInputRequest("AB-1234").isValidCode())
        assertFalse(AutoInputRequest("1234; rm -rf /").isValidCode())
        assertFalse(AutoInputRequest("1234\nwhoami").isValidCode())
        assertFalse(AutoInputRequest("12").isValidCode())
    }
}
