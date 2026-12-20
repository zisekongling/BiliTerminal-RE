package com.RobinNotBad.BiliClient.player

/**
 * 播放器「锁定 3 倍速」的纯状态。
 *
 * 锁定后所有调速入口都只能落在 [LOCKED_SPEED]；取消时恢复锁定前的倍速，
 * 而不是固定回 1 倍速。状态由 [PlayerActivity] 持有，这里只负责口径。
 */
object PlayerSpeedLockPolicy {
    const val LOCKED_SPEED = 3.0f

    data class State(
        val active: Boolean = false,
        val restoreSpeed: Float = PlayerSpeedPolicy.DEFAULT_SPEED,
    )

    /** 进入锁定时记下当前倍速；重复锁定不能覆盖最初要恢复的倍速。 */
    @JvmStatic
    fun lock(state: State, currentSpeed: Float): State =
        if (state.active) state else State(true, PlayerSpeedPolicy.clamp(currentSpeed))

    /** 锁定期忽略外部请求的倍速；未锁定时仍走正常口径。 */
    @JvmStatic
    fun speedFor(state: State, requestedSpeed: Float): Float =
        if (state.active) LOCKED_SPEED else PlayerSpeedPolicy.clamp(requestedSpeed)

    /** 取消锁定返回应恢复的倍速；本来未锁定则返回 null。 */
    @JvmStatic
    fun restoreSpeed(state: State): Float? =
        if (state.active) PlayerSpeedPolicy.clamp(state.restoreSpeed) else null
}
