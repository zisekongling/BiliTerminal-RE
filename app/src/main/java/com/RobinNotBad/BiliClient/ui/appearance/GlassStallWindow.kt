package com.RobinNotBad.BiliClient.ui.appearance

/** Require an entire window of *observed*, uninterrupted, interactive main-loop silence.
 * If the whole process/device sleeps, a late sampler cannot turn one observation into an ANR. */
internal class GlassStallWindow {
    private var since: Long? = null
    private var last = 0L

    fun sample(elapsedMs: Long, missingAndInteractive: Boolean): Boolean {
        if (!missingAndInteractive) {
            since = null
            return false
        }
        if (since == null || elapsedMs - last !in 0..MAX_GAP_MS) since = elapsedMs
        last = elapsedMs
        return elapsedMs - since!! >= STALL_MS
    }

    companion object {
        const val POLL_MS = 2_000L
        private const val MAX_GAP_MS = 3_500L
        private const val STALL_MS = 8_000L
    }
}
