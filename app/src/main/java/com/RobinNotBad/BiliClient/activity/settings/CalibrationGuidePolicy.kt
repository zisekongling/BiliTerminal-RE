package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.util.view.CalibrationRecoveryPolicy
import com.RobinNotBad.BiliClient.util.view.RoundInsets
import com.RobinNotBad.BiliClient.util.view.ScreenProfile

/** Local-only discovery receipt. It is intentionally outside the transferable settings store. */
internal object CalibrationGuidePolicy {
    const val PREFS = "screen_calibration_discovery"
    const val SEEN = "screen_calibration_guide_seen_v1"
    const val OPEN = "open_screen_calibration_from_guide"
    fun offer(seen: Boolean, raw: String, pending: Boolean, notice: String, backup: String) =
        !seen && raw.isEmpty() && !pending && notice.isEmpty() && backup.isEmpty()
}

/** A read-only snapshot of the saved profile, never a scratch or inferred hardware shape. */
internal object CalibrationRegion {
    const val DURATION_MS = 60_000L
    fun expired(start: Long, now: Long) = now - start >= DURATION_MS

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun atOrigin(x: Int, y: Int) = Box(left - x, top - y, right - x, bottom - y)
    }
    data class Frame(val profile: ScreenProfile, val outline: Box, val safe: Box)

    fun saved(raw: String, display: ScreenProfile, pad: RoundInsets.PaddingPercents): Frame? {
        val p = ScreenProfile.decode(raw)?.atRotation(display.rotation) ?: return null
        // A settings preview must not migrate, clear or rewrite a record. If the screen
        // changed since the page was opened, let the existing calibration state UI resolve it.
        if (p.width != display.width || p.height != display.height ||
            CalibrationRecoveryPolicy.rollbackReason(p) != null) return null
        val insets = p.safe(pad)
        return Frame(p, Box(p.left, p.top, p.width - p.right, p.height - p.bottom),
            Box(insets.left, insets.top, p.width - insets.right, p.height - insets.bottom))
    }
}
