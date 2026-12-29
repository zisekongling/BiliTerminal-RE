package com.RobinNotBad.BiliClient.activity.player

import android.media.AudioManager
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerLevelPolicy.Direction
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import kotlin.math.roundToInt

/** 每个播放页独立跟踪。方向与左右分区一旦确定，直到松手都不切换。 */
internal class PlayerLevelGesture(private val player: PlayerActivity) {
    private val slop = ViewConfiguration.get(player).scaledTouchSlop
    private val hint by lazy { player.findViewById<TextView>(R.id.player_swipe_level) }
    private val hide = Runnable { hint.visibility = View.GONE }
    private var direction = Direction.WAIT
    private var tracking = false
    private var x = 0f
    private var y = 0f
    private var start = 0
    private var maximum = 100
    private var last = 0
    private var allowedFor: Pair<Long, Long>? = null

    fun onTouch(event: MotionEvent): Boolean = with(player) {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            direction = Direction.WAIT
            tracking = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SWIPE_LEVELS, false)
            last = -1
            x = event.x
            y = event.y
            return false
        }
        if (!tracking) return false
        if (event.actionMasked != MotionEvent.ACTION_MOVE || event.pointerCount != 1 ||
            !isPrepared || ijkPlayer == null || onLongClick || isVideoZoomed() || gesture_scaled ||
            pendingDoubleTap != null || swipeSeekActive || PlayerLockPolicy.isLocked(lockPhase) ||
            layout_control.height <= 0 || layout_control.width <= 0
        ) {
            tracking = false
            return false
        }
        val upward = y - event.y
        if (direction == Direction.WAIT) {
            direction = PlayerLevelPolicy.direction(x, layout_control.width, event.x - x, upward, slop)
            when (direction) {
                Direction.WAIT -> return false
                Direction.HORIZONTAL -> {
                    tracking = false
                    return false
                }
                else -> {
                    swipeSeekArmed = false
                    gestureClickGate.suppressClick()
                    layout_control.cancelLongPress()
                }
            }
        }
        if (direction == Direction.BRIGHTNESS) {
            adjustBrightness(upward)
        } else {
            try {
                adjustVolume(upward)
            } catch (_: RuntimeException) {
                tracking = false
                showHint(getString(R.string.player_swipe_unavailable))
            }
        }
        true
    }

    private fun adjustBrightness(upward: Float) = with(player) {
        if (last < 0) {
            val current = window.attributes.screenBrightness
            val value = if (current >= 0f) current else
                Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
            start = (value * 100).roundToInt().coerceIn(1, 100)
        }
        val target = PlayerLevelPolicy.level(start, upward, layout_control.height, 100).coerceAtLeast(1)
        if (last == target) return
        last = target
        window.attributes = window.attributes.apply { screenBrightness = target / 100f }
        showHint(getString(R.string.player_swipe_brightness, target))
    }

    private fun adjustVolume(upward: Float) = with(player) {
        val manager = checkNotNull(audioManager)
        if (last < 0) {
            val video = aid to cid
            val silent = isAudiblySilent()
            if (PlayerLevelPolicy.needsConfirmation(silent, allowedFor == video)) {
                tracking = false
                TerminalDialog.confirm(
                    context = this, message = getString(R.string.player_swipe_muted),
                    confirmText = getString(R.string.player_swipe_allow), confirmIsDanger = false
                ) {
                    if (!isFinishing && !isDestroyed && video == (aid to cid)) allowedFor = video
                }.show()
                return
            }
            maximum = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            check(maximum > 0)
            start = if (silent) 0 else manager.getStreamVolume(AudioManager.STREAM_MUSIC)
        }
        val target = PlayerLevelPolicy.level(start, upward, layout_control.height, maximum)
        if (target == last) return
        val actual = if (last < 0 && target == start) start else setSwipeVolume(target)
        last = target
        if (actual > 0) allowedFor = null
        showHint(getString(R.string.player_swipe_volume, (100f * actual / maximum).roundToInt()))
    }

    private fun showHint(text: String) {
        hint.removeCallbacks(hide)
        hint.text = text
        hint.visibility = View.VISIBLE
        hint.postDelayed(hide, 1000)
    }
}
