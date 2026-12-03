package io.github.tanukisms.rules.engine

import io.github.tanukisms.rules.model.MatchMode
import io.github.tanukisms.rules.model.PatternSpec
import java.util.regex.Pattern

/**
 * ReDoS-safe pattern matcher.
 * - Truncates excessively long SMS inputs at [MAX_INPUT_LENGTH] chars.
 * - Enforces a wall-clock timeout ([DEFAULT_TIMEOUT_MS]) inside CharSequence.charAt()
 *   so catastrophic backtracking terminates promptly without blocking InboundSmsHandler.
 * - Strictly Fail-Open: invalid regexes or timeouts return false instead of throwing.
 */
object SafeRegexMatcher {
    const val MAX_INPUT_LENGTH = 4096
    const val DEFAULT_TIMEOUT_MS = 50L

    private class RegexTimeoutException : RuntimeException("Regex evaluation timed out")

    private class TimeoutCharSequence(
        private val inner: CharSequence,
        private val deadlineNanos: Long,
    ) : CharSequence {
        private var checks = 0

        override val length: Int get() = inner.length

        override fun get(index: Int): Char {
            // Check System.nanoTime() every 128 char accesses to keep overhead negligible
            if ((++checks and 0x7F) == 0 && System.nanoTime() > deadlineNanos) {
                throw RegexTimeoutException()
            }
            return inner[index]
        }

        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            TimeoutCharSequence(inner.subSequence(startIndex, endIndex), deadlineNanos)

        override fun toString(): String = inner.toString()
    }

    fun compilePatternOrNull(regex: String, caseSensitive: Boolean = false): Pattern? {
        if (regex.isEmpty()) return null
        return try {
            var flags = Pattern.DOTALL
            if (!caseSensitive) {
                flags = flags or Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
            }
            Pattern.compile(regex, flags)
        } catch (_: Throwable) {
            null
        }
    }

    fun wildcardToRegex(wildcard: String): String {
        val sb = StringBuilder(wildcard.length * 2 + 2)
        sb.append('^')
        for (ch in wildcard) {
            when (ch) {
                '*' -> sb.append(".*")
                '?' -> sb.append('.')
                '\\', '.', '[', ']', '{', '}', '(', ')', '+', '^', '$', '|' -> {
                    sb.append('\\').append(ch)
                }
                else -> sb.append(ch)
            }
        }
        sb.append('$')
        return sb.toString()
    }

    fun findSafely(
        pattern: Pattern,
        input: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Boolean {
        val bounded = if (input.length > MAX_INPUT_LENGTH) input.substring(0, MAX_INPUT_LENGTH) else input
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        return try {
            pattern.matcher(TimeoutCharSequence(bounded, deadline)).find()
        } catch (_: Throwable) {
            false
        }
    }

    fun matchSpec(
        spec: PatternSpec,
        input: String,
        precompiled: Pattern? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Boolean {
        if (spec.pattern.isEmpty()) return false
        val bounded = if (input.length > MAX_INPUT_LENGTH) input.substring(0, MAX_INPUT_LENGTH) else input
        return when (spec.mode) {
            MatchMode.CONTAINS -> bounded.contains(spec.pattern, ignoreCase = !spec.caseSensitive)
            MatchMode.PREFIX -> bounded.startsWith(spec.pattern, ignoreCase = !spec.caseSensitive)
            MatchMode.SUFFIX -> bounded.endsWith(spec.pattern, ignoreCase = !spec.caseSensitive)
            MatchMode.EQUALS -> bounded.equals(spec.pattern, ignoreCase = !spec.caseSensitive)
            MatchMode.REGEX -> {
                val p = precompiled ?: compilePatternOrNull(spec.pattern, spec.caseSensitive) ?: return false
                findSafely(p, bounded, timeoutMs)
            }
            MatchMode.WILDCARD -> {
                val p = precompiled ?: compilePatternOrNull(wildcardToRegex(spec.pattern), spec.caseSensitive)
                    ?: return false
                findSafely(p, bounded, timeoutMs)
            }
        }
    }
}
