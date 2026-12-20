package com.RobinNotBad.BiliClient.player

import android.view.View
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.PlayerLockPolicy
import com.RobinNotBad.BiliClient.activity.player.applySpeed
import com.RobinNotBad.BiliClient.activity.player.autohideReset
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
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

/**
 * 锁定 3 倍速：在倍速面板里进入，底部留下与横滑取消胶囊同样式的常驻按钮，点它取消。
 *
 * 锁定期所有正常调速入口都拒绝修改；真正下发仍统一走 [applySpeed]，
 * 由 [PlayerSpeedLockPolicy.speedFor] 兜住目标倍速，避免漏掉某个入口把 3X 改跑。
 */
internal fun PlayerActivity.activateSpeedLock() {
    if (isLiveMode || isAudioOnlyMode || PlayerLockPolicy.isLocked(lockPhase)) return
    if (externalAudioSpeedLocked) {
        MsgUtil.showMsg(UiText.of(getString(R.string.msg_player_external_audio_speed_rejected)))
        return
    }
    if (speedLockState.active) return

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
internal fun PlayerActivity.cancelSpeedLock(showMessage: Boolean = false) {
    val restoreSpeed = PlayerSpeedLockPolicy.restoreSpeed(speedLockState) ?: return
    speedLockState = PlayerSpeedLockPolicy.State()
    if (!isLiveMode && !isAudioOnlyMode && !externalAudioSpeedLocked) {
        // 若恰好此时外挂音轨才暴露「不支持变速」，lockSpeedForExternalAudio 会用 currentSpeed
        // 作为解除外部锁后的还原值；先换成待恢复倍速，才能还回锁定前的值而不是 3X。
        currentSpeed = restoreSpeed
        seekbar_speed.progress = PlayerSpeedPolicy.nearestIndex(restoreSpeed, speed_values)
        applySpeed(restoreSpeed)
    }
    updateSpeedLockHint()
    if (showMessage) {
        MsgUtil.showMsg(UiText.of(getString(R.string.player_speed_lock_cancelled)))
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

/** 底部「3X·锁定中」只在确实锁定、未在横滑且播放器没有锁屏时出现。 */
internal fun PlayerActivity.updateSpeedLockHint() {
    val hint = speedLockHint ?: return
    val visible = speedLockState.active &&
        !swipeSeekActive &&
        !PlayerLockPolicy.isLocked(lockPhase)
    val wanted = if (visible) View.VISIBLE else View.GONE
    if (hint.visibility != wanted) hint.visibility = wanted
}
