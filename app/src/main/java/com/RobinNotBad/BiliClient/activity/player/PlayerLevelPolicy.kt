package com.RobinNotBad.BiliClient.activity.player

import kotlin.math.abs
import kotlin.math.roundToInt

internal object PlayerLevelPolicy {
    enum class Direction { WAIT, HORIZONTAL, BRIGHTNESS, VOLUME }

    fun direction(x: Float, width: Int, dx: Float, dy: Float, slop: Int): Direction = when {
        maxOf(abs(dx), abs(dy)) <= slop -> Direction.WAIT
        abs(dx) >= abs(dy) -> Direction.HORIZONTAL
        x < width / 2f -> Direction.BRIGHTNESS
        else -> Direction.VOLUME
    }

    fun level(start: Int, upward: Float, height: Int, max: Int): Int =
        (start + upward * max / height.coerceAtLeast(1)).roundToInt().coerceIn(0, max)

    fun needsConfirmation(silent: Boolean, allowed: Boolean) = silent && !allowed
}
