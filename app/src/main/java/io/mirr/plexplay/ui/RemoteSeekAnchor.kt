package io.mirr.plexplay.ui

import kotlin.math.abs

/** Keep a recently issued target while the asynchronous decoder reports its old clock. */
internal class RemoteSeekAnchor {
    private var targetMs: Long? = null
    private var issuedAtMs = 0L

    fun issued(target: Long, nowMs: Long) {
        targetMs = target.coerceAtLeast(0L)
        issuedAtMs = nowMs
    }

    fun base(clockMs: Long, nowMs: Long, buffering: Boolean = false): Long {
        val clock = clockMs.coerceAtLeast(0L)
        val target = targetMs ?: return clock
        if (nowMs < issuedAtMs || (!buffering && nowMs - issuedAtMs >= 30_000L) || abs(clock - target) <= 2_000L) {
            clear()
            return clock
        }
        return target
    }

    /** A UI preview is not a decoder clock and must never acknowledge an issued seek. */
    fun baseOrFallback(clockMs: Long?, fallbackMs: Long, nowMs: Long, buffering: Boolean = false): Long =
        if (clockMs == null || clockMs < 0L) targetMs ?: fallbackMs.coerceAtLeast(0L)
        else base(clockMs, nowMs, buffering)

    fun clear() { targetMs = null }
}
