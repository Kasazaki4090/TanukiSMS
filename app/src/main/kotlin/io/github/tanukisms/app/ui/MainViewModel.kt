package io.github.tanukisms.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.tanukisms.app.data.AppRepository
import io.github.tanukisms.app.data.db.SmsEventEntity
import io.github.tanukisms.app.data.ipc.ModuleStatus
import io.github.tanukisms.rules.model.AutoInputMode
import io.github.tanukisms.rules.model.FilterRule
import io.github.tanukisms.rules.model.OtpRule
import io.github.tanukisms.rules.model.RulesSnapshot
import io.github.tanukisms.rules.model.SmsDecision
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(private val repository: AppRepository) : ViewModel() {

    val rules: StateFlow<RulesSnapshot> = repository.rules
    val moduleStatus: StateFlow<ModuleStatus> = repository.moduleStatus
    val mockMode: StateFlow<Boolean> = repository.mockMode
    val messages = repository.messages

    val otpQuery = MutableStateFlow("")
    val spamQuery = MutableStateFlow("")

    val otpRecords: StateFlow<List<SmsEventEntity>> = otpQuery
        .flatMapLatest { repository.observeOtpRecords(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val spamRecords: StateFlow<List<SmsEventEntity>> = spamQuery
        .flatMapLatest { repository.observeSpamRecords(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val todayOtpCount: StateFlow<Int> = repository.observeTodayOtpCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val todaySpamCount: StateFlow<Int> = repository.observeTodaySpamCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totalOtpCount: StateFlow<Int> = repository.observeTotalOtpCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totalSpamCount: StateFlow<Int> = repository.observeTotalSpamCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    fun refreshAll() {
        viewModelScope.launch { repository.refreshAll() }
    }

    fun setMockMode(enabled: Boolean) {
        viewModelScope.launch { repository.setMockMode(enabled) }
    }

    fun setGlobalEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateRules { it.copy(settings = it.settings.copy(enabled = enabled)) }
        }
    }

    fun setWhitelistContacts(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateRules { it.copy(settings = it.settings.copy(whitelistContacts = enabled)) }
        }
    }

    fun setOtpEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateRules { it.copy(settings = it.settings.copy(otpEnabled = enabled)) }
        }
    }

    fun setProtectOtpFromBlacklist(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateRules { it.copy(settings = it.settings.copy(protectOtpFromBlacklist = enabled)) }
        }
    }

    fun updateOtpActions(
        autoInput: Boolean? = null,
        autoInputMode: AutoInputMode? = null,
        autoInputDelayMs: Long? = null,
        copyToClipboard: Boolean? = null,
        showNotification: Boolean? = null,
        markAsRead: Boolean? = null,
        deleteSms: Boolean? = null,
    ) {
        viewModelScope.launch {
            repository.updateRules { snap ->
                val cur = snap.settings.otpActions
                snap.copy(
                    settings = snap.settings.copy(
                        otpActions = cur.copy(
                            autoInput = autoInput ?: cur.autoInput,
                            autoInputMode = autoInputMode ?: cur.autoInputMode,
                            autoInputDelayMs = autoInputDelayMs ?: cur.autoInputDelayMs,
                            copyToClipboard = copyToClipboard ?: cur.copyToClipboard,
                            showNotification = showNotification ?: cur.showNotification,
                            markAsRead = markAsRead ?: cur.markAsRead,
                            deleteSms = deleteSms ?: cur.deleteSms,
                        ),
                    ),
                )
            }
        }
    }

    fun updateOtpKeywordsRegex(regex: String) {
        viewModelScope.launch {
            repository.updateRules { snap ->
                snap.copy(otpConfig = snap.otpConfig.copy(keywordsRegex = regex))
            }
        }
    }

    fun evaluateSandbox(sender: String, body: String, isContact: Boolean): SmsDecision =
        repository.evaluateSandbox(sender, body, isContact)

    fun simulateSampleOtp() {
        viewModelScope.launch {
            val code = (100000..999999).random().toString()
            repository.simulateIncomingSms(
                sender = "106900001234",
                body = "【Tanuki测试】您的验证码是 $code，5分钟内有效，请勿泄露。",
                isContact = false,
            )
        }
    }

    fun simulateSampleSpam() {
        viewModelScope.launch {
            repository.simulateIncomingSms(
                sender = "106988886666",
                body = "【XX金融】尊敬的用户，您已获得预授信备用金20万额度，点击链接立即申请领取，退订回T。",
                isContact = false,
            )
        }
    }

    fun simulateCustomSms(sender: String, body: String, isContact: Boolean, onDone: (SmsDecision) -> Unit) {
        viewModelScope.launch {
            val decision = repository.simulateIncomingSms(sender, body, isContact)
            onDone(decision)
        }
    }

    fun restoreSpamAndWhitelist(entity: SmsEventEntity) {
        viewModelScope.launch { repository.restoreSpamAndWhitelist(entity) }
    }

    fun deleteEvents(ids: List<Long>) {
        viewModelScope.launch { repository.deleteEvents(ids) }
    }

    fun clearAllOtp() {
        viewModelScope.launch { repository.clearAllOtp() }
    }

    fun clearAllSpam() {
        viewModelScope.launch { repository.clearAllSpam() }
    }

    fun saveFilterRule(rule: FilterRule) {
        viewModelScope.launch { repository.saveFilterRule(rule) }
    }

    fun deleteFilterRule(ruleId: String) {
        viewModelScope.launch { repository.deleteFilterRule(ruleId) }
    }

    fun saveOtpRule(rule: OtpRule) {
        viewModelScope.launch { repository.saveOtpRule(rule) }
    }

    fun deleteOtpRule(ruleId: String) {
        viewModelScope.launch { repository.deleteOtpRule(ruleId) }
    }

    fun exportTanukiJson(): String = repository.exportTanukiJson()

    fun importTanukiJson(rawJson: String, onResult: (Result<Int>) -> Unit) {
        viewModelScope.launch {
            onResult(repository.importTanukiJson(rawJson))
        }
    }

    fun importNekoSmsJson(
        rawJson: String,
        autoFixWildcard: Boolean,
        replaceExisting: Boolean,
        onResult: (Result<Int>) -> Unit,
    ) {
        viewModelScope.launch {
            onResult(repository.importNekoSmsJson(rawJson, autoFixWildcard, replaceExisting))
        }
    }

    fun importXposedSmsCodeJson(
        rawJson: String,
        replaceExisting: Boolean,
        onResult: (Result<Int>) -> Unit,
    ) {
        viewModelScope.launch {
            onResult(repository.importXposedSmsCodeJson(rawJson, replaceExisting))
        }
    }

    fun resetToDefaultPreset() {
        viewModelScope.launch { repository.resetToDefaultPreset() }
    }

    class Factory(private val repository: AppRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(repository) as T
    }
}
