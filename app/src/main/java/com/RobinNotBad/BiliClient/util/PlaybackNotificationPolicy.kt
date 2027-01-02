package com.RobinNotBad.BiliClient.util

/**
 * 播放器退到后台时怎么处理播放与常驻通知（控制台反馈 #241）。
 *
 * <h3>背景</h3>
 * 开了「后台/熄屏继续播放」后，退到后台会起前台服务保活，同时挂出一条「后台播放」通知；
 * 播放页另有条「音乐播放」媒体控件通知。小天才这类手表的通知条很容易被误触，一点就把应用
 * 整个关掉。用户要求给一个开关，把这两条通知都关掉——关掉之后没有通知能用来遥控，"保活"
 * 也就没有意义，所以连后台保活一起关，退到后台即暂停。
 *
 * <h3>规则</h3>
 * 退到后台的决策是三态：暂停 / 起前台服务保活 / 什么都不做（本来就没在播）。旧代码是
 * "后台开关关着就暂停，否则只在能保活时起服务"，这里把"通知开关"插进同一个判断，优先级为
 *
 * 1. 后台播放开关关着 → 暂停（与旧行为一致）；
 * 2. 通知开关关着 → 暂停（连保活一起关，见上面的理由）；
 * 3. 两者都开、且真的在播 → 起前台服务保活；
 * 4. 两者都开但没在播 / 正在收尾 → 什么都不做，交给原来的收尾时序。
 *
 * 默认值 [DEFAULT_ENABLED] 为开，即老用户行为不变。
 */
object PlaybackNotificationPolicy {

    /** 落盘键，与设置页里的开关项同源。 */
    const val KEY: String = SettingsKeys.PLAYBACK_NOTIFICATION

    /** 开关默认值：保持"有通知"的老行为。 */
    const val DEFAULT_ENABLED: Boolean = true

    /** 退到后台时要做的动作。 */
    enum class BackgroundAction {
        /** 暂停播放（后台播放开关关着，或通知开关关着）。 */
        PAUSE,

        /** 起前台服务保活，并挂出通知栏遥控。 */
        KEEP_ALIVE,

        /** 什么都不做：本来就没在播，或在收尾，让原有时序自己走完。 */
        KEEP
    }

    /**
     * 退到后台（onPause）时的决策。
     *
     * @param backgroundPlaybackEnabled 设置项「后台/熄屏继续播放」
     * @param notificationEnabled 设置项「后台播放通知条」（反馈 #241）
     * @param canKeepAlive 当前是否真的在播、且不在收尾（已准备、未在结束）
     */
    fun decideOnPause(
        backgroundPlaybackEnabled: Boolean,
        notificationEnabled: Boolean,
        canKeepAlive: Boolean
    ): BackgroundAction {
        if (!backgroundPlaybackEnabled) return BackgroundAction.PAUSE
        // 通知关掉后没有任何遥控入口可言，保活只是白占内存，一并关掉
        if (!notificationEnabled) return BackgroundAction.PAUSE
        return if (canKeepAlive) BackgroundAction.KEEP_ALIVE else BackgroundAction.KEEP
    }

    /** Home 期间只申请一次普通服务。被拒后不再新建限时前台启动请求。 */
    internal fun tryStartService(request: () -> Boolean, onRejected: (Exception) -> Unit): Boolean =
        try {
            request()
        } catch (e: Exception) {
            onRejected(e)
            false
        }

    /** 播放页是否该挂「音乐播放」媒体控件通知。 */
    fun shouldPostMediaControl(notificationEnabled: Boolean): Boolean = notificationEnabled
}
