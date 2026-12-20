package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.R

/** Public decorative aliases only. Never pass theme text to getIdentifier / URI resolution. */
object ThemeHostGlyphs {
    const val CAP = "assets.host_glyphs_v1"
    val resources = mapOf("back" to R.drawable.arrow_back, "play" to R.drawable.ic_audio_play,
        "pause" to R.drawable.ic_audio_pause, "clock" to R.drawable.ic_player_more_clock,
        "sleep" to R.drawable.ic_player_more_moon)
    fun usedBy(root: LayoutNode): Boolean = root.hostGlyph != null || root.children.any(::usedBy)
}
