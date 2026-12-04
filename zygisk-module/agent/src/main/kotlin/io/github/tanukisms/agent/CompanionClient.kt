package io.github.tanukisms.agent

import io.github.tanukisms.ipc.AutoInputRequest
import io.github.tanukisms.ipc.AutoInputResponse
import io.github.tanukisms.ipc.GetRulesRequest
import io.github.tanukisms.ipc.GetRulesResponse
import io.github.tanukisms.ipc.IpcConstants
import io.github.tanukisms.ipc.PingStatusRequest
import io.github.tanukisms.ipc.PingStatusResponse
import io.github.tanukisms.ipc.ReportEventResponse
import io.github.tanukisms.ipc.SmsEventDto
import io.github.tanukisms.rules.engine.SmsDecisionEngine
import io.github.tanukisms.rules.model.RulesSnapshot
import kotlinx.serialization.encodeToString

/**
 * Typed client for communicating with the Zygisk Companion Root daemon.
 * Maintains an in-memory compiled [SmsDecisionEngine] refreshed on demand with TTL.
 */
class CompanionClient(
    private val rulesRefreshIntervalMs: Long = 5_000L,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    private var cachedUpdatedAt: Long = 0L

    @Volatile
    private var lastFetchAttemptMs: Long = 0L

    @Volatile
    private var cachedEngine: SmsDecisionEngine = SmsDecisionEngine(RulesSnapshot())

    fun pingStatus(request: PingStatusRequest): PingStatusResponse? {
        return try {
            val req = IpcConstants.json.encodeToString(request)
            val resp = NativeBridge.companionExchange(IpcConstants.CMD_PING_STATUS, req) ?: return null
            IpcConstants.json.decodeFromString<PingStatusResponse>(resp)
        } catch (_: Throwable) {
            null
        }
    }

    fun getDecisionEngine(forceRefresh: Boolean = false): SmsDecisionEngine {
        val now = clockMs()
        if (!forceRefresh && (now - lastFetchAttemptMs) < rulesRefreshIntervalMs && cachedUpdatedAt > 0L) {
            return cachedEngine
        }
        lastFetchAttemptMs = now
        try {
            val req = IpcConstants.json.encodeToString(GetRulesRequest(knownUpdatedAt = cachedUpdatedAt))
            val raw = NativeBridge.companionExchange(IpcConstants.CMD_GET_RULES, req) ?: return cachedEngine
            val resp = IpcConstants.json.decodeFromString<GetRulesResponse>(raw)
            val rules = resp.rulesJson
            if (resp.ok && resp.modified && rules != null) {
                cachedEngine = SmsDecisionEngine(rules)
                cachedUpdatedAt = rules.updatedAt.coerceAtLeast(1L)
            }
        } catch (_: Throwable) {
            // Keep previous engine on transient IPC error (Fail-Open / graceful degradation)
        }
        return cachedEngine
    }

    fun reportEvent(event: SmsEventDto): ReportEventResponse? {
        return try {
            val req = IpcConstants.json.encodeToString(event)
            val raw = NativeBridge.companionExchange(IpcConstants.CMD_REPORT_EVENT, req) ?: return null
            IpcConstants.json.decodeFromString<ReportEventResponse>(raw)
        } catch (_: Throwable) {
            null
        }
    }

    fun requestAutoInput(
        code: String,
        delayMs: Long,
        intervalMs: Long = 0L,
        autoEnter: Boolean = false,
    ): AutoInputResponse? {
        val request = AutoInputRequest(
            code = code,
            delayMs = delayMs,
            intervalMs = intervalMs,
            autoEnter = autoEnter,
        )
        if (!request.isValidCode()) return AutoInputResponse(ok = false, error = "invalid_code")
        return try {
            val req = IpcConstants.json.encodeToString(request)
            val raw = NativeBridge.companionExchange(IpcConstants.CMD_AUTO_INPUT, req) ?: return null
            IpcConstants.json.decodeFromString<AutoInputResponse>(raw)
        } catch (_: Throwable) {
            null
        }
    }
}
