package io.github.tanukisms.agent

import io.github.tanukisms.ipc.AutoInputRequest
import io.github.tanukisms.ipc.AutoInputResponse
import io.github.tanukisms.ipc.GetRulesResponse
import io.github.tanukisms.ipc.IpcConstants
import io.github.tanukisms.ipc.ReportEventResponse
import io.github.tanukisms.ipc.SmsEventDto
import io.github.tanukisms.ipc.SmsEventType
import io.github.tanukisms.rules.codec.RuleCodec
import kotlinx.serialization.encodeToString
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File
import java.lang.reflect.Member
import java.lang.reflect.Method

class TanukiAgentTest {

    private val reportedEvents = mutableListOf<SmsEventDto>()
    private val autoInputs = mutableListOf<AutoInputRequest>()
    private var reportAckOk = true

    private fun loadPreset() = RuleCodec.decodeSnapshot(
        File("../../Docs_and_Specs/default_rules_preset.json").readText(Charsets.UTF_8),
    )

    @BeforeEach
    fun setUp() {
        reportedEvents.clear()
        autoInputs.clear()
        reportAckOk = true
        TanukiAgentEntry.deduplicator.clear()
        TanukiAgentEntry.companionClient = CompanionClient(rulesRefreshIntervalMs = 0L)

        val preset = loadPreset()
        NativeBridge.testDelegate = object : NativeBridge.Delegate {
            override fun hookMethod(target: Member, hooker: Any, callback: Method): Method? = null
            override fun deoptimize(target: Member): Boolean = true
            override fun companionExchange(cmd: Int, payloadJson: String): String {
                return when (cmd.toUShort()) {
                    IpcConstants.CMD_GET_RULES -> IpcConstants.json.encodeToString(
                        GetRulesResponse(ok = true, modified = true, rulesJson = preset),
                    )
                    IpcConstants.CMD_REPORT_EVENT -> {
                        val dto = IpcConstants.json.decodeFromString<SmsEventDto>(payloadJson)
                        reportedEvents.add(dto)
                        IpcConstants.json.encodeToString(
                            ReportEventResponse(ok = reportAckOk, eventId = dto.eventId),
                        )
                    }
                    IpcConstants.CMD_AUTO_INPUT -> {
                        val req = IpcConstants.json.decodeFromString<AutoInputRequest>(payloadJson)
                        autoInputs.add(req)
                        IpcConstants.json.encodeToString(AutoInputResponse(ok = req.isValidCode()))
                    }
                    else -> """{"ok":false}"""
                }
            }
        }
    }

    @AfterEach
    fun tearDown() {
        NativeBridge.testDelegate = null
    }

    @Test
    fun `blocks spam only after companion confirms persist ACK_OK`() {
        var aborted = false
        val suppressed = TanukiAgentEntry.handleIncomingSms(
            sender = "10016",
            body = "【中国联通】老用户特惠活动",
            subId = 1,
            phoneId = 0,
            isContact = false,
            onAbortSms = {
                aborted = true
                true
            },
        )
        assertTrue(suppressed)
        assertTrue(aborted)
        assertEquals(1, reportedEvents.size)
        assertEquals(SmsEventType.BLOCKED, reportedEvents[0].eventType)
        assertEquals("block-10016", reportedEvents[0].matchedRuleId)
    }

    @Test
    fun `fails open and does NOT abort SMS when companion persist fails`() {
        reportAckOk = false
        var aborted = false
        val suppressed = TanukiAgentEntry.handleIncomingSms(
            sender = "10016",
            body = "【中国联通】老用户特惠活动",
            subId = 1,
            phoneId = 0,
            isContact = false,
            onAbortSms = {
                aborted = true
                true
            },
        )
        assertFalse(suppressed, "Must fail open when companion ACK fails")
        assertFalse(aborted, "Must NOT delete raw SMS when event was not persisted")
    }

    @Test
    fun `extracts OTP, triggers root auto-input, reports event, and allows SMS`() {
        var aborted = false
        val suppressed = TanukiAgentEntry.handleIncomingSms(
            sender = "95588",
            body = "【工商银行】您的动态密码为619482，请勿泄露。",
            subId = 1,
            phoneId = 0,
            isContact = false,
            onAbortSms = {
                aborted = true
                true
            },
        )
        assertFalse(suppressed)
        assertFalse(aborted)
        assertEquals(1, autoInputs.size)
        assertEquals("619482", autoInputs[0].code)
        assertEquals(1, reportedEvents.size)
        assertEquals(SmsEventType.OTP_EXTRACTED, reportedEvents[0].eventType)
        assertEquals("619482", reportedEvents[0].otpCode)
        assertEquals("工商银行", reportedEvents[0].otpCompany)
        assertTrue(reportedEvents[0].autoInputTriggered)
    }

    @Test
    fun `deduplicates identical SMS fired by both InboundSmsHandler and SemInboundSmsHandler`() {
        var abortCalls = 0
        val first = TanukiAgentEntry.handleIncomingSms(
            sender = "106901234",
            body = "【某商城】全场五折回T退订",
            subId = 2,
            phoneId = 1,
            isContact = false,
            onAbortSms = {
                abortCalls++
                true
            },
        )
        val second = TanukiAgentEntry.handleIncomingSms(
            sender = "106901234",
            body = "【某商城】全场五折回T退订",
            subId = 2,
            phoneId = 1,
            isContact = false,
            onAbortSms = {
                abortCalls++
                true
            },
        )
        assertTrue(first)
        assertFalse(second, "Second duplicate dispatch within window must be ignored")
        assertEquals(1, abortCalls)
        assertEquals(1, reportedEvents.size)
    }
}
