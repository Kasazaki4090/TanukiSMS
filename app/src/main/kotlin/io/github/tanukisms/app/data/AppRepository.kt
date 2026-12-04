package io.github.tanukisms.app.data

import android.content.Context
import android.content.SharedPreferences
import io.github.tanukisms.app.data.db.SmsEventDao
import io.github.tanukisms.app.data.db.SmsEventEntity
import io.github.tanukisms.app.data.db.TanukiDatabase
import io.github.tanukisms.app.data.ipc.IpcBridgeClient
import io.github.tanukisms.app.data.ipc.ModuleStatus
import io.github.tanukisms.app.notification.OtpActionExecutor
import io.github.tanukisms.ipc.SmsEventDto
import io.github.tanukisms.ipc.SmsEventType
import io.github.tanukisms.rules.codec.RuleCodec
import io.github.tanukisms.rules.engine.SmsDecisionEngine
import io.github.tanukisms.rules.model.FilterAction
import io.github.tanukisms.rules.model.FilterRule
import io.github.tanukisms.rules.model.MatchMode
import io.github.tanukisms.rules.model.OtpRule
import io.github.tanukisms.rules.model.PatternSpec
import io.github.tanukisms.rules.model.RulesSnapshot
import io.github.tanukisms.rules.model.SmsDecision
import io.github.tanukisms.rules.model.SmsInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.UUID

class AppRepository(
    private val context: Context,
    private val database: TanukiDatabase,
    private val ipcClient: IpcBridgeClient,
) {
    private val dao: SmsEventDao = database.smsEventDao()
    private val prefs: SharedPreferences =
        context.getSharedPreferences("tanuki_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _mockMode = MutableStateFlow(
        prefs.getBoolean(KEY_MOCK_MODE, !ipcClient.isSystemBuiltIn()),
    )
    val mockMode: StateFlow<Boolean> = _mockMode.asStateFlow()

    private val _rules = MutableStateFlow(RulesSnapshot())
    val rules: StateFlow<RulesSnapshot> = _rules.asStateFlow()

    private val _moduleStatus = MutableStateFlow(ModuleStatus())
    val moduleStatus: StateFlow<ModuleStatus> = _moduleStatus.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        scope.launch {
            _rules.value = ipcClient.loadInitialRules()
            refreshAll()
        }
    }

    fun observeOtpRecords(query: String): Flow<List<SmsEventEntity>> = dao.observeOtpRecords(query)

    fun observeSpamRecords(query: String): Flow<List<SmsEventEntity>> = dao.observeSpamRecords(query)

    fun observeTodayOtpCount(): Flow<Int> = dao.observeOtpCountSince(startOfTodayMs())

    fun observeTodaySpamCount(): Flow<Int> = dao.observeSpamCountSince(startOfTodayMs())

    fun observeTotalOtpCount(): Flow<Int> = dao.observeTotalOtpCount()

    fun observeTotalSpamCount(): Flow<Int> = dao.observeTotalSpamCount()

    suspend fun refreshAll() {
        val (status, pending) = ipcClient.readStatusAndConsumeEvents(_mockMode.value)
        _moduleStatus.value = status
        if (pending.isNotEmpty()) {
            dao.insertAll(pending.map { SmsEventEntity.fromDto(it, isMock = false) })
            val otpActions = _rules.value.settings.otpActions
            val now = System.currentTimeMillis()
            for (dto in pending) {
                val code = dto.otpCode
                if (dto.eventType == SmsEventType.OTP_EXTRACTED &&
                    !code.isNullOrBlank() &&
                    (now - dto.timestamp) <= 120_000L
                ) {
                    OtpActionExecutor.execute(
                        context = context,
                        code = code,
                        company = dto.otpCompany,
                        sender = dto.sender,
                        actions = otpActions,
                        alreadyAutoInput = dto.autoInputTriggered,
                    )
                }
            }
        }
    }

    suspend fun setMockMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MOCK_MODE, enabled).apply()
        _mockMode.value = enabled
        _moduleStatus.value = ipcClient.readModuleStatus(enabled)
        _messages.tryEmit(if (enabled) "已开启 Mock IPC 沙盒模式" else "已切换至真实 Root IPC 模式")
    }

    suspend fun updateRules(transform: (RulesSnapshot) -> RulesSnapshot) {
        val updated = transform(_rules.value).copy(updatedAt = System.currentTimeMillis())
        _rules.value = updated
        val result = ipcClient.writeRulesAtomic(updated)
        result.onSuccess { syncedToRoot ->
            if (syncedToRoot) {
                _messages.tryEmit("规则已保存并原子同步至 Zygisk 模块")
            }
        }.onFailure { err ->
            _messages.tryEmit("规则已本地保存，Root 同步失败: ${err.message}")
        }
    }

    fun evaluateSandbox(sender: String, body: String, isContact: Boolean): SmsDecision {
        val engine = SmsDecisionEngine(_rules.value)
        return engine.evaluate(
            SmsInput(
                sender = sender.trim(),
                body = body,
                timestamp = System.currentTimeMillis(),
                isContact = isContact,
            ),
        )
    }

    suspend fun simulateIncomingSms(sender: String, body: String, isContact: Boolean): SmsDecision {
        return evaluateAndRecordSms(
            sender = sender,
            body = body,
            subId = 1,
            phoneId = 0,
            timestamp = System.currentTimeMillis(),
            isContact = isContact,
            isMock = true,
        )
    }

    suspend fun handleSystemBuiltInSms(
        sender: String,
        body: String,
        subId: Int,
        phoneId: Int,
        timestamp: Long,
        isContact: Boolean,
    ): SmsDecision {
        return evaluateAndRecordSms(
            sender = sender,
            body = body,
            subId = subId,
            phoneId = phoneId,
            timestamp = timestamp,
            isContact = isContact,
            isMock = false,
        )
    }

    private suspend fun evaluateAndRecordSms(
        sender: String,
        body: String,
        subId: Int,
        phoneId: Int,
        timestamp: Long,
        isContact: Boolean,
        isMock: Boolean,
    ): SmsDecision {
        val decision = SmsDecisionEngine(_rules.value).evaluate(
            SmsInput(
                sender = sender.trim(),
                body = body,
                subId = subId,
                timestamp = timestamp,
                isContact = isContact,
            ),
        )
        val prefix = if (isMock) "mock" else "aosp"
        val eventId = "$prefix-$timestamp-${UUID.randomUUID().toString().take(6)}"
        val dto: SmsEventDto? = when (decision) {
            is SmsDecision.OtpAllow -> SmsEventDto(
                eventId = eventId,
                eventType = SmsEventType.OTP_EXTRACTED,
                timestamp = timestamp,
                subId = subId,
                phoneId = phoneId,
                sender = sender.trim(),
                body = body,
                matchedRuleId = decision.matchedAllowRule?.id ?: decision.otp.matchedCustomRuleId,
                matchedRuleNote = decision.matchedAllowRule?.note ?: decision.reason,
                otpCode = decision.otp.code,
                otpCompany = decision.otp.company,
                autoInputTriggered = decision.actions.autoInput,
            )
            is SmsDecision.OtpBlock -> SmsEventDto(
                eventId = eventId,
                eventType = SmsEventType.OTP_BLOCKED,
                timestamp = timestamp,
                subId = subId,
                phoneId = phoneId,
                sender = sender.trim(),
                body = body,
                matchedRuleId = decision.matchedBlockRule.id,
                matchedRuleNote = decision.matchedBlockRule.note,
                otpCode = decision.otp.code,
                otpCompany = decision.otp.company,
                autoInputTriggered = false,
            )
            is SmsDecision.Block -> SmsEventDto(
                eventId = eventId,
                eventType = SmsEventType.BLOCKED,
                timestamp = timestamp,
                subId = subId,
                phoneId = phoneId,
                sender = sender.trim(),
                body = body,
                matchedRuleId = decision.matchedRule.id,
                matchedRuleNote = decision.matchedRule.note,
            )
            is SmsDecision.Allow, is SmsDecision.Pass -> null
        }

        if (dto != null) {
            dao.insertAll(listOf(SmsEventEntity.fromDto(dto, isMock = isMock)))
            if (isMock && decision is SmsDecision.OtpAllow) {
                OtpActionExecutor.execute(
                    context = context,
                    code = decision.otp.code,
                    company = decision.otp.company,
                    sender = sender.trim(),
                    actions = decision.actions,
                    alreadyAutoInput = false,
                )
            }
        }
        return decision
    }

    suspend fun restoreSpamAndWhitelist(entity: SmsEventEntity) {
        dao.markRestored(entity.id)
        val newRule = FilterRule(
            id = "allow-restore-${System.currentTimeMillis()}",
            enabled = true,
            priority = 10,
            action = FilterAction.ALLOW,
            note = "从回收箱恢复白名单 (${entity.sender})",
            sender = PatternSpec(
                mode = MatchMode.EQUALS,
                pattern = entity.sender,
                caseSensitive = false,
            ),
        )
        updateRules { current ->
            val exists = current.filters.any {
                it.action == FilterAction.ALLOW &&
                    it.sender?.mode == MatchMode.EQUALS &&
                    it.sender?.pattern == entity.sender
            }
            if (exists) current else current.copy(filters = listOf(newRule) + current.filters)
        }
        _messages.tryEmit("已将 ${entity.sender} 加入白名单")
    }

    suspend fun deleteEvents(ids: List<Long>) {
        if (ids.isNotEmpty()) dao.deleteByIds(ids)
    }

    suspend fun clearAllOtp() {
        dao.clearAllOtp()
        _messages.tryEmit("已清空验证码记录")
    }

    suspend fun clearAllSpam() {
        dao.clearAllSpam()
        _messages.tryEmit("已清空垃圾短信回收箱")
    }

    suspend fun saveFilterRule(rule: FilterRule) {
        updateRules { current ->
            val idx = current.filters.indexOfFirst { it.id == rule.id }
            val next = if (idx >= 0) {
                current.filters.toMutableList().apply { set(idx, rule) }
            } else {
                listOf(rule) + current.filters
            }
            current.copy(filters = next)
        }
    }

    suspend fun deleteFilterRule(ruleId: String) {
        updateRules { current ->
            current.copy(filters = current.filters.filterNot { it.id == ruleId })
        }
    }

    suspend fun saveOtpRule(rule: OtpRule) {
        updateRules { current ->
            val existing = current.otpConfig.customRules
            val idx = existing.indexOfFirst { it.id == rule.id }
            val next = if (idx >= 0) {
                existing.toMutableList().apply { set(idx, rule) }
            } else {
                listOf(rule) + existing
            }
            current.copy(otpConfig = current.otpConfig.copy(customRules = next))
        }
    }

    suspend fun deleteOtpRule(ruleId: String) {
        updateRules { current ->
            current.copy(
                otpConfig = current.otpConfig.copy(
                    customRules = current.otpConfig.customRules.filterNot { it.id == ruleId },
                ),
            )
        }
    }

    fun exportTanukiJson(): String = RuleCodec.encodeSnapshot(_rules.value)

    suspend fun importTanukiJson(rawJson: String): Result<Int> = runCatching {
        val imported = RuleCodec.decodeSnapshot(rawJson)
        updateRules { imported }
        imported.filters.size + imported.otpConfig.customRules.size
    }.onSuccess { count ->
        _messages.tryEmit("成功导入 TanukiSMS 配置（共 $count 条规则）")
    }

    suspend fun importNekoSmsJson(
        rawJson: String,
        autoFixLeadingWildcard: Boolean,
        replaceExisting: Boolean,
    ): Result<Int> = runCatching {
        val importedFilters = RuleCodec.importNekoSmsV3(rawJson, autoFixLeadingWildcard)
        updateRules { current ->
            val merged = if (replaceExisting) importedFilters else current.filters + importedFilters
            current.copy(filters = merged)
        }
        importedFilters.size
    }.onSuccess { count ->
        _messages.tryEmit("成功导入 $count 条 NekoSMS v3 规则")
    }

    suspend fun importXposedSmsCodeJson(
        rawJson: String,
        replaceExisting: Boolean,
    ): Result<Int> = runCatching {
        val importedOtp = RuleCodec.importXposedSmsCodeRules(rawJson)
        updateRules { current ->
            val merged = if (replaceExisting) {
                importedOtp
            } else {
                current.otpConfig.customRules + importedOtp
            }
            current.copy(otpConfig = current.otpConfig.copy(customRules = merged))
        }
        importedOtp.size
    }.onSuccess { count ->
        _messages.tryEmit("成功导入 $count 条 XposedSmsCode 提取规则")
    }

    suspend fun resetToDefaultPreset() {
        val preset = ipcClient.loadDefaultPreset()
        updateRules { preset }
        _messages.tryEmit("已恢复默认预设规则")
    }

    private fun startOfTodayMs(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    companion object {
        private const val KEY_MOCK_MODE = "mock_ipc_mode"
    }
}
