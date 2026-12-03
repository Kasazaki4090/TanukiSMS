package io.github.tanukisms.agent

import java.util.concurrent.ConcurrentHashMap

/**
 * Prevents duplicate handling when both InboundSmsHandler and Samsung SemInboundSmsHandler
 * dispatchIntent hooks fire for the exact same incoming SMS within a short window.
 */
class SmsEventDeduplicator(
    private val windowMs: Long = 3_000L,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val seen = ConcurrentHashMap<String, Long>()

    /**
     * Returns true if this SMS was already seen within [windowMs]; otherwise records it and returns false.
     */
    fun isDuplicate(sender: String, body: String, subId: Int): Boolean {
        val now = clockMs()
        val key = "$subId|$sender|${body.hashCode()}|${body.length}"
        val previous = seen.put(key, now)
        if (seen.size > 64) {
            seen.entries.removeIf { (_, ts) -> (now - ts) > windowMs * 2 }
        }
        return previous != null && (now - previous) <= windowMs
    }

    fun clear() = seen.clear()
}
