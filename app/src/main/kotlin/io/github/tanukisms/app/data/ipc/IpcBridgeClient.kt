package io.github.tanukisms.app.data.ipc

import android.content.Context
import android.content.pm.ApplicationInfo
import io.github.tanukisms.ipc.IpcConstants
import io.github.tanukisms.ipc.SmsEventDto
import io.github.tanukisms.rules.codec.RuleCodec
import io.github.tanukisms.rules.model.RulesSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable
data class ModuleStatus(
    val active: Boolean = false,
    val hookOk: Boolean = false,
    val moduleVersion: String = "未检测到模块",
    val hookDetail: String = "等待 Zygisk Companion 心跳",
    val sdkInt: Int = android.os.Build.VERSION.SDK_INT,
    val manufacturer: String = android.os.Build.MANUFACTURER,
    val model: String = android.os.Build.MODEL,
    val lastHeartbeatMs: Long = 0L,
    val rootAvailable: Boolean = false,
    val mockMode: Boolean = false,
)

class IpcBridgeClient(private val context: Context) {

    private val localRulesFile: File
        get() = File(context.filesDir, "rules.json")

    fun isSystemBuiltIn(): Boolean {
        val flags = context.applicationInfo.flags
        return (flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
            (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }

    suspend fun checkRootAvailable(): Boolean = withContext(Dispatchers.IO) {
        runSuCommand("id").getOrNull()?.contains("uid=0") == true
    }

    suspend fun readModuleStatus(mockMode: Boolean): ModuleStatus = withContext(Dispatchers.IO) {
        if (mockMode) {
            return@withContext ModuleStatus(
                active = true,
                hookOk = true,
                moduleVersion = "0.1.0-mock",
                hookDetail = "Mock IPC 沙盒模式（InboundSmsHandler 已模拟挂载）",
                lastHeartbeatMs = System.currentTimeMillis(),
                rootAvailable = false,
                mockMode = true,
            )
        }
        if (isSystemBuiltIn()) {
            return@withContext ModuleStatus(
                active = true,
                hookOk = true,
                moduleVersion = "AOSP 系统内置版",
                hookDetail = "已作为 system_ext/priv-app 原生运行（免 Root）",
                lastHeartbeatMs = System.currentTimeMillis(),
                rootAvailable = false,
                mockMode = false,
            )
        }
        val rootOk = checkRootAvailable()
        if (!rootOk) {
            return@withContext ModuleStatus(
                active = false,
                hookOk = false,
                moduleVersion = "未授予 Root",
                hookDetail = "请授予 Root 权限或开启 Mock IPC 模式体验完整功能",
                rootAvailable = false,
                mockMode = false,
            )
        }

        val rawStatus = runSuCommand("cat ${IpcConstants.STATUS_FILE_PATH}").getOrNull()?.trim()
        if (rawStatus.isNullOrBlank()) {
            return@withContext ModuleStatus(
                active = false,
                hookOk = false,
                moduleVersion = "已获 Root，模块未运行",
                hookDetail = "未找到 ${IpcConstants.STATUS_FILE_PATH}，请刷入 TanukiSMS-Zygisk.zip 并重启",
                rootAvailable = true,
                mockMode = false,
            )
        }

        runCatching {
            val parsed = IpcConstants.json.decodeFromString<ModuleStatus>(rawStatus)
            parsed.copy(active = parsed.hookOk, rootAvailable = true, mockMode = false)
        }.getOrElse {
            ModuleStatus(
                active = false,
                hookOk = false,
                moduleVersion = "状态解析失败",
                hookDetail = it.message ?: "invalid status.json",
                rootAvailable = true,
                mockMode = false,
            )
        }
    }

    suspend fun loadInitialRules(): RulesSnapshot = withContext(Dispatchers.IO) {
        // 1. Try Root /data/adb/tanukisms/rules.json if available
        if (checkRootAvailable()) {
            val rootRaw = runSuCommand("cat ${IpcConstants.RULES_FILE_PATH}").getOrNull()
            if (!rootRaw.isNullOrBlank()) {
                runCatching { RuleCodec.decodeSnapshot(rootRaw) }.getOrNull()?.let { snapshot ->
                    localRulesFile.writeText(RuleCodec.encodeSnapshot(snapshot))
                    return@withContext snapshot
                }
            }
        }

        // 2. Try app-local rules.json
        if (localRulesFile.exists()) {
            runCatching { RuleCodec.decodeSnapshot(localRulesFile.readText()) }
                .getOrNull()
                ?.let { return@withContext it }
        }

        // 3. Fallback to bundled default_rules_preset.json
        loadDefaultPreset().also { preset ->
            localRulesFile.writeText(RuleCodec.encodeSnapshot(preset))
        }
    }

    fun loadDefaultPreset(): RulesSnapshot {
        val raw = context.assets.open("default_rules_preset.json").bufferedReader().use { it.readText() }
        return RuleCodec.decodeSnapshot(raw)
    }

    suspend fun writeRulesAtomic(snapshot: RulesSnapshot): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val stamped = snapshot.copy(updatedAt = System.currentTimeMillis())
            val jsonText = RuleCodec.encodeSnapshot(stamped)
            // Always persist to app-private storage
            val localTmp = File(context.filesDir, "rules.json.tmp")
            localTmp.writeText(jsonText)
            localTmp.renameTo(localRulesFile)

            // Sync to /data/adb/tanukisms/rules.json via Root if available
            if (checkRootAvailable()) {
                val staged = File(context.cacheDir, "rules_sync.tmp")
                staged.writeText(jsonText)
                val targetTmp = "${IpcConstants.RULES_FILE_PATH}.tmp"
                val cmd = buildString {
                    append("mkdir -p ${IpcConstants.DATA_ROOT_DIR} && ")
                    append("chmod 0700 ${IpcConstants.DATA_ROOT_DIR} && ")
                    append("cp '${staged.absolutePath}' '$targetTmp' && ")
                    append("chmod 0600 '$targetTmp' && ")
                    append("mv '$targetTmp' '${IpcConstants.RULES_FILE_PATH}'")
                }
                val syncResult = runSuCommand(cmd)
                staged.delete()
                if (syncResult.isFailure) {
                    throw syncResult.exceptionOrNull() ?: IllegalStateException("Root 写入 rules.json 失败")
                }
                true
            } else {
                false
            }
        }
    }

    suspend fun consumePendingEvents(): List<SmsEventDto> = withContext(Dispatchers.IO) {
        if (!checkRootAvailable()) return@withContext emptyList()
        val listOutput = runSuCommand("ls -1 ${IpcConstants.EVENTS_DIR_PATH} 2>/dev/null").getOrNull()
            ?: return@withContext emptyList()
        val files = listOutput.lines()
            .map { it.trim() }
            .filter { it.startsWith("pending_") && it.endsWith(".json") }
            .sorted()

        val consumed = mutableListOf<SmsEventDto>()
        for (fileName in files) {
            val fullPath = "${IpcConstants.EVENTS_DIR_PATH}/$fileName"
            val raw = runSuCommand("cat '$fullPath'").getOrNull() ?: continue
            val dto = runCatching { IpcConstants.json.decodeFromString<SmsEventDto>(raw) }.getOrNull()
            if (dto != null) {
                consumed += dto
                runSuCommand("rm -f '$fullPath'")
            }
        }
        consumed
    }

    private fun runSuCommand(command: String): Result<String> = runCatching {
        val process = ProcessBuilder("su", "-c", command)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val finished = process.waitFor(5, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            error("su command timed out")
        }
        if (process.exitValue() != 0) {
            error("su exited with ${process.exitValue()}: $output")
        }
        output
    }
}
