package com.RobinNotBad.BiliClient.util

/**
 * 「听歌模式通知条」开关的纯决策（控制台反馈 #655）。
 *
 * 和视频播放页的 [PlaybackNotificationPolicy] 不同：听歌是独立的前台服务在播，关掉通知后
 * 如果直接退出前台，Android 8+ 会在应用退到后台后很快把服务收掉，音乐就停了。用户要的是
 * 「别显示通知」，不是「别后台播」，所以 Android 8+ 上关通知时改用一条 IMPORTANCE_NONE 的
 * 静默渠道继续 startForeground 保活：系统不展示通知，播放照常。Android 8 以下没有渠道级
 * 静默，只能不 startForeground、退成普通后台服务。
 *
 * 另一个问题是通知一直「弹」：旧代码把播放进度按 10 秒分桶写进刷新键，每隔 10 秒就
 * notify 一次，通知正文里的时长也每 10 秒都在变。现在通知只展示曲目/播放态/队列位置，
 * 刷新键里不再含进度，播放过程中不会反复 notify。
 */
object AudioNotificationPolicy {

    /** 落盘键，与设置页里的开关项同源。 */
    const val KEY: String = SettingsKeys.AUDIO_NOTIFICATION

    /** 开关默认值：保持"有通知"的老行为。 */
    const val DEFAULT_ENABLED: Boolean = true

    /** 正常可见的通知渠道（老渠道 id 不变，老用户已有的渠道设置不受影响）。 */
    const val CHANNEL_ID: String = "audio_playback_channel"

    /** 关掉通知后用来占住前台服务通知位的静默渠道（IMPORTANCE_NONE，系统不展示）。 */
    const val SILENT_CHANNEL_ID: String = "audio_playback_channel_silent"

    /** 通知该走哪条渠道。 */
    fun channelId(notificationEnabled: Boolean): String =
        if (notificationEnabled) CHANNEL_ID else SILENT_CHANNEL_ID

    /**
     * 是否要调 startForeground。Android 8+ 关通知时仍要（静默渠道保活）；
     * Android 8 以下关通知就不上前台，退成普通后台服务。
     */
    fun shouldEnterForeground(notificationEnabled: Boolean, sdkInt: Int): Boolean =
        notificationEnabled || sdkInt >= 26

    /**
     * 通知的刷新键：只看曲目 / 播放态 / 队列位置，**不含播放进度**。
     * 相同的键不会重复 notify。
     */
    fun notificationKey(
        trackKey: String?,
        isPlaying: Boolean,
        isPreparing: Boolean,
        currentIndex: Int,
        layerSize: Int,
        sourceTitle: String
    ): String = "${trackKey.orEmpty()}|$isPlaying|$isPreparing|$currentIndex/$layerSize|$sourceTitle"

    /** force 的调用（切歌、暂停等）总是刷新；否则只在键变化时 notify。 */
    fun shouldNotify(force: Boolean, key: String, lastPostedKey: String): Boolean =
        force || key != lastPostedKey
}
