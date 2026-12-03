package io.github.tanukisms.rules.codec

import io.github.tanukisms.rules.model.FilterAction
import io.github.tanukisms.rules.model.FilterRule
import io.github.tanukisms.rules.model.MatchMode
import io.github.tanukisms.rules.model.OtpRule
import io.github.tanukisms.rules.model.PatternSpec
import io.github.tanukisms.rules.model.RulesSnapshot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Serialization & upstream migration helpers (TanukiSMS v1 / NekoSMS v3 / XposedSmsCode).
 */
object RuleCodec {

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        explicitNulls = true
    }

    fun encodeSnapshot(snapshot: RulesSnapshot): String = json.encodeToString(snapshot)

    fun decodeSnapshot(rawJson: String): RulesSnapshot = json.decodeFromString(rawJson)

    @Serializable
    private data class NekoPatternV3(
        val mode: MatchMode,
        val pattern: String,
        @SerialName("case_sensitive")
        val caseSensitive: Boolean = false,
    )

    @Serializable
    private data class NekoFilterV3(
        val action: FilterAction,
        val sender: NekoPatternV3? = null,
        val body: NekoPatternV3? = null,
    )

    @Serializable
    private data class NekoBackupV3(
        val version: Int,
        val filters: List<NekoFilterV3> = emptyList(),
    )

    /**
     * Converts a NekoSMS v3 backup JSON into [FilterRule]s.
     * Automatically normalizes legacy `contains: "*10016"` style wildcard typos when [autoFixLeadingWildcard] is true.
     */
    fun importNekoSmsV3(
        rawJson: String,
        autoFixLeadingWildcard: Boolean = false,
    ): List<FilterRule> {
        val backup = json.decodeFromString<NekoBackupV3>(rawJson)
        require(backup.version == 3) { "Unsupported NekoSMS backup version: ${backup.version}" }
        var allowPriority = 10
        var blockPriority = 100
        return backup.filters.mapIndexed { index, item ->
            val priority = if (item.action == FilterAction.ALLOW) {
                allowPriority.also { allowPriority += 10 }
            } else {
                blockPriority.also { blockPriority += 10 }
            }
            FilterRule(
                id = "neko-import-${index + 1}",
                enabled = true,
                priority = priority,
                action = item.action,
                note = "Imported from NekoSMS v3 #${index + 1}",
                sender = item.sender?.toPatternSpec(autoFixLeadingWildcard),
                body = item.body?.toPatternSpec(autoFixLeadingWildcard),
            )
        }
    }

    private fun NekoPatternV3.toPatternSpec(autoFixLeadingWildcard: Boolean): PatternSpec {
        val resolvedMode = if (autoFixLeadingWildcard && mode == MatchMode.CONTAINS && pattern.contains('*')) {
            MatchMode.WILDCARD
        } else {
            mode
        }
        return PatternSpec(mode = resolvedMode, pattern = pattern, caseSensitive = caseSensitive)
    }

    @Serializable
    private data class XscRuleDto(
        val company: String = "",
        val codeKeyword: String = "",
        val codeRegex: String = "",
    )

    fun importXposedSmsCodeRules(rawJson: String): List<OtpRule> {
        val items = json.decodeFromString<List<XscRuleDto>>(rawJson)
        return items.mapIndexedNotNull { index, item ->
            if (item.codeRegex.isBlank()) {
                null
            } else {
                OtpRule(
                    id = "xsc-import-${index + 1}",
                    enabled = true,
                    company = item.company,
                    codeKeyword = item.codeKeyword,
                    codeRegex = item.codeRegex,
                )
            }
        }
    }
}
