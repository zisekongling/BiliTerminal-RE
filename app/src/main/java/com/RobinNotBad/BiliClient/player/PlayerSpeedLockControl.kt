package com.RobinNotBad.BiliClient.player

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.PlayerLockPolicy
import com.RobinNotBad.BiliClient.activity.player.PlayerSubtitleClearance
import com.RobinNotBad.BiliClient.activity.player.applySpeed
import com.RobinNotBad.BiliClient.activity.player.autohideReset
import com.RobinNotBad.BiliClient.activity.player.endLongPressBoost
import com.RobinNotBad.BiliClient.activity.player.isTouchOnCapsule
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText
import kotlin.math.abs

/**
 * 锁定 3 倍速的状态；active 时记住进入前的倍速，取消后原样还回去。
 * 存在提示胶囊的 tag 上，播放页不必为此再挂一个成员字段。
 */
internal var PlayerActivity.speedLockState: PlayerSpeedLockPolicy.State
    get() = speedLockHint?.tag as? PlayerSpeedLockPolicy.State ?: PlayerSpeedLockPolicy.State()
    set(value) {
        speedLockHint?.tag = value
    }

private val PlayerActivity.speedLockHint: TextView?
    get() = findViewById(R.id.speed_lock_hint)

/** 返回播放页时解除已关闭的锁定，避免隐藏按钮后无法恢复原速。 */
internal fun PlayerActivity.refreshSpeedLockSetting() {
    speedLockEnabled = SharedPreferencesUtil.getBoolean(
        SettingsKeys.PLAYER_SPEED_LOCK, PlayerSpeedLockPolicy.DEFAULT_ENABLED
    )
    if (!speedLockEnabled) {
        speedLockHovering = false
        if (speedLockState.active) cancelSpeedLock() else updateSpeedLockHint()
    }
}

/**
 * 长按倍速已经生效后，记下这一轮的倍速，并让顶部胶囊给出「拖上去松手锁定」的提示。
 * 只有长按档位正好是 3.0 时才显示胶囊；其他长按倍速仍保持原先松手即恢复的行为。
 */
internal fun PlayerActivity.markLongPressBoostStarted(speed: Float) {
    longPressBoostSpeed = speed
    speedLockHovering = false
    updateSpeedLockHint()
}

/** 长按结束（不论松手、取消还是被纵向切视频消费）后清掉这一轮的锁定候选项。 */
internal fun PlayerActivity.clearLongPressSpeedLockOffer() {
    if (longPressBoostSpeed == 0f && !speedLockHovering) return
    longPressBoostSpeed = 0f
    speedLockHovering = false
    updateSpeedLockHint()
}

private fun PlayerActivity.isLongPressSpeedLockCandidate(): Boolean =
    onLongClick &&
        !speedLockState.active &&
        PlayerSpeedLockPolicy.isLockableBoost(longPressBoostSpeed, speedLockEnabled)

/**
 * 向上拖动可能先触发「长按后纵向划切下一条」。若手指在胶囊横向范围内且还没越过胶囊上沿，
 * 先让给「拖到胶囊上锁定 3X」；越过胶囊上沿或横移到范围外后，原有切视频手势仍可继续触发。
 */
internal fun PlayerActivity.shouldDeferLongPressSwitchForSpeedLock(
    x: Float,
    y: Float,
    dyPx: Float,
): Boolean {
    if (dyPx >= 0f || !isLongPressSpeedLockCandidate()) return false
    if (speedLockHovering) return true
    val hint = speedLockHint ?: return false
    // 事件和胶囊都以 control_layout 为坐标系，软件旋屏后仍按画面中的上方判定。
    if (hint.visibility != View.VISIBLE || hint.width <= 0) return false
    return PlayerSpeedLockPolicy.withinDragReach(
        x, y, hint.left, hint.right, hint.top, 24f * resources.displayMetrics.density
    )
}

/**
 * 长按 3X 还没松手时，处理同一根手指移到胶囊上的过程：
 * - MOVE 命中：切到「松手锁定 3X」，并接管这次滑动，不让它误触切视频；
 * - UP 时仍命中：先把长按前倍速记进锁定状态并锁 3X，再结束长按，让胶囊留在半透明锁定态；
 * - UP 未命中或 CANCEL：走正常的 [endLongPressBoost]，恢复原倍速并收起胶囊。
 */
internal fun PlayerActivity.handleLongPressSpeedLockTouch(event: MotionEvent): Boolean {
    if (!isLongPressSpeedLockCandidate()) return false
    when (event.actionMasked) {
        MotionEvent.ACTION_MOVE -> {
            val over = updateSpeedLockHover(event.rawX, event.rawY)
            if (over) longPressSwitchTracking = false
            return over
        }

        MotionEvent.ACTION_UP -> {
            if (!updateSpeedLockHover(event.rawX, event.rawY)) return false
            activateSpeedLock()
            endLongPressBoost()
            Logu.d("SpeedLock", "long-press committed, active=${speedLockState.active}")
            return true
        }

        MotionEvent.ACTION_CANCEL -> {
            if (speedLockHovering) {
                speedLockHovering = false
                updateSpeedLockHint()
            }
        }
    }
    return false
}

private fun PlayerActivity.updateSpeedLockHover(rawX: Float, rawY: Float): Boolean {
    val hint = speedLockHint ?: return false
    val over = isLongPressSpeedLockCandidate() &&
        hint.visibility == View.VISIBLE &&
        isTouchOnCapsule(hint, rawX, rawY)
    if (over != speedLockHovering) {
        speedLockHovering = over
        updateSpeedLockHint()
        Logu.d("SpeedLock", "long-press hover=$over")
    }
    return over
}

/**
 * 锁定 3 倍速：长按进入 3X 后把同一根手指拖到顶部胶囊上松手才会调用。
 *
 * 锁定前倍速取长按前仍在 [currentSpeed] 里的值（长按加速不写它），所以取消能原样恢复。
 * 锁定期所有正常调速入口都拒绝修改；真正下发仍统一走 [applySpeed]，
 * 由 [PlayerSpeedLockPolicy.speedFor] 兜住目标倍速，避免漏掉某个入口把 3X 改跑。
 */
internal fun PlayerActivity.activateSpeedLock() {
    if (!isLongPressSpeedLockCandidate()) return
    if (isLiveMode || isAudioOnlyMode || PlayerLockPolicy.isLocked(lockPhase)) return
    if (externalAudioSpeedLocked) {
        MsgUtil.showMsg(UiText.of(getString(R.string.msg_player_external_audio_speed_rejected)))
        return
    }

    speedLockState = PlayerSpeedLockPolicy.lock(speedLockState, currentSpeed)
    val restoreSpeed = speedLockState.restoreSpeed
    applySpeed(PlayerSpeedLockPolicy.LOCKED_SPEED)
    // 外挂音轨可能刚从「支持变速」落回锁定 1x；此时释放函数已把 3X 状态收掉。
    if (!speedLockState.active ||
        abs(currentSpeed - PlayerSpeedLockPolicy.LOCKED_SPEED) > 0.001f
    ) {
        speedLockState = PlayerSpeedLockPolicy.State()
        updateSpeedLockHint()
        return
    }

    seekbar_speed.progress = PlayerSpeedPolicy.nearestIndex(
        PlayerSpeedLockPolicy.LOCKED_SPEED,
        speed_values,
    )
    layout_speed.visibility = View.GONE
    updateSpeedLockHint()
    autohideReset()
    Logu.d("SpeedLock", "locked at ${PlayerSpeedLockPolicy.LOCKED_SPEED}, restore=$restoreSpeed")
}

/**
 * 取消 3 倍速锁定并恢复进入前的倍速。
 *
 * 恢复也不写「沿用上次倍速」：那一条记录的是用户自己的正常选择，不应被一次临时锁定改写。
 */
internal fun PlayerActivity.cancelSpeedLock(announceUnlock: Boolean = false) {
    val restoreSpeed = PlayerSpeedLockPolicy.restoreSpeed(speedLockState) ?: return
    speedLockState = PlayerSpeedLockPolicy.State()
    when (PlayerSpeedLockPolicy.restoreTarget(isLiveMode, externalAudioSpeedLocked)) {
        PlayerSpeedLockPolicy.RestoreTarget.NONE -> Unit
        PlayerSpeedLockPolicy.RestoreTarget.EXTERNAL_UNLOCK -> speedBeforeExternalAudioLock = restoreSpeed
        PlayerSpeedLockPolicy.RestoreTarget.PLAYER -> {
            seekbar_speed.progress = PlayerSpeedPolicy.nearestIndex(restoreSpeed, speed_values)
            applySpeed(restoreSpeed)
            // 若恰好此时外挂音轨拒绝变速，播放器已回到 1 倍。下次解除外部限制应恢复
            // 用户锁定前的倍速，而不是下发失败前仍生效的 3 倍。
            if (externalAudioSpeedLocked) speedBeforeExternalAudioLock = restoreSpeed
        }
    }
    updateSpeedLockHint()
    if (announceUnlock) {
        // 胶囊消失即为视觉反馈；从仍挂载的控制层播报，不再叠加 Toast / 消息条。
        layout_control.announceForAccessibility(getString(R.string.player_speed_lock_cancelled))
    }
    autohideReset()
    Logu.d("SpeedLock", "cancelled, restore=$restoreSpeed")
}

/** 锁定期普通调速入口的统一回应；不改倍速。 */
internal fun PlayerActivity.rejectSpeedLockChange() {
    MsgUtil.showMsg(UiText.of(getString(R.string.msg_player_speed_lock_rejected)))
}

/**
 * 外挂音轨被迫锁 1x 时，解除并返回 3X 锁定前要还的倍速；没有锁定则返回 null。
 * 由 PlayerAudioOutput 在做 1x 回退前调用，避免外部音轨解锁后又莫名回到 3X。
 */
internal fun PlayerActivity.releaseSpeedLockForExternalAudio(): Float? {
    val restoreSpeed = PlayerSpeedLockPolicy.restoreSpeed(speedLockState) ?: return null
    speedLockState = PlayerSpeedLockPolicy.State()
    updateSpeedLockHint()
    Logu.d("SpeedLock", "released by external audio lock, restore=$restoreSpeed")
    return restoreSpeed
}

/** 顶部胶囊按「长按中可拖入 → 手指压上待松手 → 锁定后半透明常驻」切换文案与透明度。 */
internal fun PlayerActivity.updateSpeedLockHint() {
    val hint = speedLockHint ?: return
    val mode = PlayerSpeedLockPolicy.capsuleMode(
        locked = speedLockState.active,
        boosting = isLongPressSpeedLockCandidate(),
        hovering = speedLockHovering,
        suppressed = !speedLockEnabled || swipeSeekActive || PlayerLockPolicy.isLocked(lockPhase),
    )
    if (mode == PlayerSpeedLockPolicy.CapsuleMode.HIDDEN) {
        if (hint.visibility != View.GONE) hint.visibility = View.GONE
        if (hint.alpha != mode.hintAlpha) hint.alpha = mode.hintAlpha
        if (hasBound_text_subtitle) PlayerSubtitleClearance.refresh(text_subtitle, hint)
        return
    }
    val textRes = when (mode) {
        PlayerSpeedLockPolicy.CapsuleMode.BOOST_OFFER -> R.string.player_speed_lock_offer
        PlayerSpeedLockPolicy.CapsuleMode.RELEASE_TO_LOCK -> R.string.player_speed_lock_release
        PlayerSpeedLockPolicy.CapsuleMode.LOCKED -> R.string.player_speed_lock_active
        PlayerSpeedLockPolicy.CapsuleMode.HIDDEN -> return
    }
    val targetWidth = if (mode == PlayerSpeedLockPolicy.CapsuleMode.LOCKED) {
        ViewGroup.LayoutParams.WRAP_CONTENT
    } else {
        resources.getDimensionPixelSize(R.dimen.player_speed_lock_drag_width)
    }
    if (hint.layoutParams.width != targetWidth) {
        hint.layoutParams = hint.layoutParams.apply { width = targetWidth }
    }
    if (hint.visibility != View.VISIBLE) hint.visibility = View.VISIBLE
    hint.setText(textRes)
    hint.contentDescription = getString(textRes)
    hint.alpha = mode.hintAlpha
    if (hasBound_text_subtitle) PlayerSubtitleClearance.refresh(text_subtitle, hint)
}
