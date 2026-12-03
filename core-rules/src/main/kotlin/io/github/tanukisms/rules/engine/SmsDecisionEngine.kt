package io.github.tanukisms.rules.engine

import io.github.tanukisms.rules.model.FilterAction
import io.github.tanukisms.rules.model.FilterRule
import io.github.tanukisms.rules.model.MatchMode
import io.github.tanukisms.rules.model.PatternSpec
import io.github.tanukisms.rules.model.RulesSnapshot
import io.github.tanukisms.rules.model.SmsDecision
import io.github.tanukisms.rules.model.SmsInput
import java.util.regex.Pattern

/**
 * 5-stage unified SMS decision pipeline matching Docs_and_Specs/RULE_SCHEMA.md:
 *   Stage 0: Global kill-switch
 *   Stage 1: Contact whitelist (exempt from blacklist)
 *   Stage 2: User ALLOW filters (priority ascending, exempt from blacklist)
 *   Stage 3: OTP recognition & extraction
 *   Stage 4: User BLOCK filters (priority ascending)
 */
class SmsDecisionEngine(
    private val snapshot: RulesSnapshot,
    private val regexTimeoutMs: Long = SafeRegexMatcher.DEFAULT_TIMEOUT_MS,
) {
    private data class CompiledFilter(
        val rule: FilterRule,
        val senderPattern: Pattern?,
        val bodyPattern: Pattern?,
    ) {
        fun isValid(): Boolean = rule.sender != null || rule.body != null

        fun matches(sender: String, body: String, timeoutMs: Long): Boolean {
            if (!isValid()) return false
            val senderSpec = rule.sender
            if (senderSpec != null && !SafeRegexMatcher.matchSpec(senderSpec, sender, senderPattern, timeoutMs)) {
                return false
            }
            val bodySpec = rule.body
            if (bodySpec != null && !SafeRegexMatcher.matchSpec(bodySpec, body, bodyPattern, timeoutMs)) {
                return false
            }
            return true
        }
    }

    private val allowFilters: List<CompiledFilter>
    private val blockFilters: List<CompiledFilter>
    private val otpExtractor: OtpExtractor = OtpExtractor(snapshot.otpConfig)

    init {
        val enabledSorted = snapshot.filters
            .filter { it.enabled }
            .sortedBy { it.priority }
            .map { compileFilter(it) }
            .filter { it.isValid() }

        allowFilters = enabledSorted.filter { it.rule.action == FilterAction.ALLOW }
        blockFilters = enabledSorted.filter { it.rule.action == FilterAction.BLOCK }
    }

    fun evaluate(input: SmsInput): SmsDecision {
        return try {
            evaluateInternal(input)
        } catch (_: Throwable) {
            // Fail-Open invariant: never crash InboundSmsHandler or drop SMS on engine error
            SmsDecision.Pass(reason = "engine_error_fail_open")
        }
    }

    private fun evaluateInternal(input: SmsInput): SmsDecision {
        val settings = snapshot.settings

        // Stage 0: Global switch
        if (!settings.enabled) {
            return SmsDecision.Pass(reason = "global_disabled")
        }

        // Stage 1: Contact whitelist
        var exemptFromBlock = settings.whitelistContacts && input.isContact
        var matchedAllowRule: FilterRule? = null

        // Stage 2: User ALLOW rules
        if (!exemptFromBlock) {
            val allowHit = allowFilters.firstOrNull { it.matches(input.sender, input.body, regexTimeoutMs) }
            if (allowHit != null) {
                exemptFromBlock = true
                matchedAllowRule = allowHit.rule
            }
        }

        // Stage 3: OTP recognition & extraction
        if (settings.otpEnabled) {
            val otp = otpExtractor.extract(input.body)
            if (otp != null) {
                if (exemptFromBlock || settings.protectOtpFromBlacklist) {
                    val reason = when {
                        matchedAllowRule != null -> "allow_rule_and_otp"
                        settings.whitelistContacts && input.isContact -> "contact_whitelist_and_otp"
                        else -> "otp_protected"
                    }
                    return SmsDecision.OtpAllow(
                        otp = otp,
                        actions = settings.otpActions,
                        matchedAllowRule = matchedAllowRule,
                        reason = reason,
                    )
                }
                val blockHit = blockFilters.firstOrNull { it.matches(input.sender, input.body, regexTimeoutMs) }
                return if (blockHit != null) {
                    SmsDecision.OtpBlock(otp = otp, matchedBlockRule = blockHit.rule)
                } else {
                    SmsDecision.OtpAllow(
                        otp = otp,
                        actions = settings.otpActions,
                        matchedAllowRule = null,
                        reason = "otp_no_block_matched",
                    )
                }
            }
        }

        // Stage 4: User BLOCK rules
        if (exemptFromBlock) {
            val reason = if (matchedAllowRule != null) "matched_allow_rule" else "contact_whitelist"
            return SmsDecision.Allow(reason = reason, matchedRule = matchedAllowRule)
        }

        val blockHit = blockFilters.firstOrNull { it.matches(input.sender, input.body, regexTimeoutMs) }
        return if (blockHit != null) {
            SmsDecision.Block(matchedRule = blockHit.rule)
        } else {
            SmsDecision.Allow(reason = "no_rule_matched")
        }
    }

    private fun compileFilter(rule: FilterRule): CompiledFilter {
        return CompiledFilter(
            rule = rule,
            senderPattern = precompile(rule.sender),
            bodyPattern = precompile(rule.body),
        )
    }

    private fun precompile(spec: PatternSpec?): Pattern? {
        if (spec == null) return null
        return when (spec.mode) {
            MatchMode.REGEX -> SafeRegexMatcher.compilePatternOrNull(spec.pattern, spec.caseSensitive)
            MatchMode.WILDCARD -> SafeRegexMatcher.compilePatternOrNull(
                SafeRegexMatcher.wildcardToRegex(spec.pattern),
                spec.caseSensitive,
            )
            else -> null
        }
    }
}
