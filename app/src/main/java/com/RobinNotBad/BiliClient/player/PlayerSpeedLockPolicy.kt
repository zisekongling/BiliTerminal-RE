package com.RobinNotBad.BiliClient.player

import kotlin.math.abs

/**
 * 播放器「锁定 3 倍速」的纯状态。
 *
 * 锁定后所有调速入口都只能落在 [LOCKED_SPEED]；取消时恢复锁定前的倍速，
 * 而不是固定回 1 倍速。状态由 [PlayerActivity] 持有，这里只负责口径。
 */
object PlayerSpeedLockPolicy {
    const val DEFAULT_ENABLED = true
    const val LOCKED_SPEED = 3.0f
    /** 「解锁」胶囊的透明度。长按拖入提示与横滑取消提示共用。 */
    const val LOCKED_ALPHA = 0.6f

    enum class CapsuleMode(val hintAlpha: Float) {
        HIDDEN(1f),
        BOOST_OFFER(LOCKED_ALPHA),
        RELEASE_TO_LOCK(1f), // 手指已压上锁定区：保持高亮，提示此时松手才会锁定。
        LOCKED(LOCKED_ALPHA),
    }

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

    internal enum class RestoreTarget { NONE, PLAYER, EXTERNAL_UNLOCK }

    /** 听视频仍使用普通播放器的倍速；只有直播和外挂音轨的 1 倍限制需要区别处理。 */
    internal fun restoreTarget(live: Boolean, externalAudioLocked: Boolean): RestoreTarget = when {
        live -> RestoreTarget.NONE
        externalAudioLocked -> RestoreTarget.EXTERNAL_UNLOCK
        else -> RestoreTarget.PLAYER
    }

    /** 只有长按倍速（默认 3X，可调）确实落在三倍档位时，才提供「拖到胶囊上松手锁定」的后续入口。 */
    @JvmStatic
    fun isLockableBoost(speed: Float, enabled: Boolean = DEFAULT_ENABLED): Boolean =
        enabled && speed.isFinite() && abs(speed - LOCKED_SPEED) <= 0.001f

    /** 上拖途中给锁定让路，越过上沿或横向移出容差后允许切视频。 */
    internal fun withinDragReach(x: Float, y: Float, left: Int, right: Int, top: Int, extraPx: Float): Boolean =
        x >= left - extraPx && x <= right + extraPx && y >= top - extraPx

    /**
     * 顶部胶囊的显示状态：
     * - 横滑/播放器画面锁定优先隐藏一切；
     * - 已锁定常驻（点击解除）；
     * - 长按 3X 未松手时先给拖入提示，手指压到胶囊上再切换为「松手锁定」。
     */
    @JvmStatic
    fun capsuleMode(
        locked: Boolean,
        boosting: Boolean,
        hovering: Boolean,
        suppressed: Boolean,
    ): CapsuleMode {
        if (suppressed) return CapsuleMode.HIDDEN
        if (locked) return CapsuleMode.LOCKED
        if (!boosting) return CapsuleMode.HIDDEN
        return if (hovering) CapsuleMode.RELEASE_TO_LOCK else CapsuleMode.BOOST_OFFER
    }
}
