package io.github.tanukisms.rules.engine

import io.github.tanukisms.rules.model.OtpConfig
import io.github.tanukisms.rules.model.OtpMatch
import io.github.tanukisms.rules.model.OtpRule
import java.util.regex.Pattern

/**
 * Verification code (OTP) extraction engine inspired by XposedSmsCode.
 * 1. Tries enabled custom [OtpRule]s first.
 * 2. Falls back to keyword screening ([OtpConfig.keywordsRegex]) + smart candidate scoring.
 * 3. Extracts company/brand label from 【...】 / [...] / 「...」 brackets when present.
 */
class OtpExtractor(config: OtpConfig) {

    private data class CompiledCustomRule(
        val rule: OtpRule,
        val codePattern: Pattern,
    )

    private val keywordsPattern: Pattern? =
        SafeRegexMatcher.compilePatternOrNull(config.keywordsRegex, caseSensitive = false)

    private val customRules: List<CompiledCustomRule> = config.customRules
        .filter { it.enabled && it.codeRegex.isNotBlank() }
        .mapNotNull { rule ->
            val compiled = SafeRegexMatcher.compilePatternOrNull(rule.codeRegex, caseSensitive = false)
            compiled?.let { CompiledCustomRule(rule, it) }
        }

    fun extract(body: String): OtpMatch? {
        if (body.isBlank()) return null
        val bounded = if (body.length > SafeRegexMatcher.MAX_INPUT_LENGTH) {
            body.substring(0, SafeRegexMatcher.MAX_INPUT_LENGTH)
        } else {
            body
        }

        // 1. Custom rules take highest priority
        for (compiled in customRules) {
            val rule = compiled.rule
            if (rule.company.isNotBlank() && !bounded.contains(rule.company, ignoreCase = true)) {
                continue
            }
            if (rule.codeKeyword.isNotBlank() && !bounded.contains(rule.codeKeyword, ignoreCase = true)) {
                continue
            }
            val code = findFirstCode(compiled.codePattern, bounded)
            if (code != null) {
                val company = rule.company.ifBlank { parseCompany(bounded) }
                return OtpMatch(code = code, company = company, matchedCustomRuleId = rule.id)
            }
        }

        // 2. General keyword screening
        val kwPattern = keywordsPattern ?: return null
        val keywordPos = findKeywordEndIndex(kwPattern, bounded) ?: return null

        // 3. Extract best candidate near keyword
        val candidate = extractBestCandidate(bounded, keywordPos) ?: return null
        return OtpMatch(
            code = candidate,
            company = parseCompany(bounded),
            matchedCustomRuleId = null,
        )
    }

    private fun findFirstCode(pattern: Pattern, text: String): String? {
        return try {
            val matcher = pattern.matcher(text)
            if (matcher.find()) {
                if (matcher.groupCount() >= 1 && matcher.group(1) != null) {
                    matcher.group(1)
                } else {
                    matcher.group(0)
                }
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun findKeywordEndIndex(pattern: Pattern, text: String): Int? {
        return try {
            val matcher = pattern.matcher(text)
            if (matcher.find()) matcher.end() else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractBestCandidate(text: String, keywordEnd: Int): String? {
        data class Candidate(val code: String, val start: Int, val score: Int)

        val candidates = mutableListOf<Candidate>()
        val matcher = GENERAL_CODE_PATTERN.matcher(text)
        while (matcher.find()) {
            val raw = matcher.group(1) ?: continue
            val start = matcher.start(1)
            val end = matcher.end(1)

            // Reject codes immediately adjacent to currency, date/time, or phone-like suffixes
            val before = if (start > 0) text[start - 1] else ' '
            val after = if (end < text.length) text[end] else ' '
            if (after in REJECT_AFTER_CHARS || before == '￥' || before == '$' || before == '.') {
                continue
            }
            // Reject pure letters (must contain at least one digit)
            if (raw.none { it.isDigit() }) continue
            // Reject common years (1990..2099) followed by 年/-
            if (raw.length == 4 && (raw.startsWith("20") || raw.startsWith("19")) &&
                (after == '年' || after == '-' || after == '/')
            ) {
                continue
            }

            var score = 0
            // Prefer 6-digit and 4-digit pure numeric codes
            val allDigits = raw.all { it.isDigit() }
            score += when {
                allDigits && raw.length == 6 -> 60
                allDigits && raw.length == 4 -> 50
                allDigits && raw.length in 5..8 -> 40
                !allDigits && raw.length in 4..8 -> 25
                else -> 10
            }

            // Strongly prefer candidates right after the OTP keyword
            val distance = start - keywordEnd
            score += when {
                distance in 0..12 -> 50
                distance in 13..30 -> 30
                distance in -15..-1 -> 20
                else -> 0
            }

            // Bonus if wrapped in separators like ： / : / space / 「」 / 【】
            if (before == ':' || before == '：' || before == ' ' || before == '【' || before == '[') {
                score += 10
            }

            candidates.add(Candidate(raw, start, score))
        }

        return candidates.maxWithOrNull(compareBy<Candidate> { it.score }.thenByDescending { -it.start })?.code
    }

    companion object {
        // Matches 4..8 digit or alphanumeric codes bounded by non-alphanumeric chars
        private val GENERAL_CODE_PATTERN: Pattern =
            Pattern.compile("(?<![A-Za-z0-9])([0-9]{4,8}|(?=[A-Za-z0-9]{4,8}(?![A-Za-z0-9]))(?:[A-Za-z]*\\d[A-Za-z0-9]*))(?![A-Za-z0-9])")

        private val REJECT_AFTER_CHARS = setOf('元', '块', '万', '亿', '分', '秒', '天', '年', '月', '日', '%', '折', 'G', 'M')

        private val COMPANY_PATTERNS = listOf(
            Pattern.compile("【([^【】]{1,24})】"),
            Pattern.compile("\\[([^\\[\\]]{1,24})\\]"),
            Pattern.compile("「([^「」]{1,24})」"),
        )

        fun parseCompany(body: String): String {
            for (pattern in COMPANY_PATTERNS) {
                val matcher = pattern.matcher(body)
                if (matcher.find()) {
                    val candidate = matcher.group(1)?.trim().orEmpty()
                    if (candidate.isNotEmpty()) return candidate
                }
            }
            return ""
        }
    }
}
