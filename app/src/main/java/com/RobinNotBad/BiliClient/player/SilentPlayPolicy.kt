package com.RobinNotBad.BiliClient.player

/**
 * 「静音播放」的纯逻辑：静音方式归一化、要不要静音起播、静音期间要不要拦下音量落盘。
 *
 * 只吃参数、不碰 Android API，与 SettingsKeys 解耦，方便在 JVM 单测里直接验证判据
 * （播放页与详情页都只调这里，不各自写一份 if）。
 *
 * 与参考实现的差别：那边把「这一次要不要静音」放进 SharedPreferences 的一次性标记，
 * 多P / 连续起播会串场；本仓库改成随 PlayerData 一起走 Intent，偏好里只存**方式**与默认值。
 */
object SilentPlayPolicy {

    /** 静音方式一：把内置播放器的软件增益压到 0（只静音本应用，调音滑条可随时拉回来）。 */
    const val MODE_GAIN = "gain"

    /** 静音方式二：把整机媒体音量归零（退出播放页 / 下次启动时还原，见 MediaVolumeRestorer）。 */
    const val MODE_SYSTEM = "system"

    /** 默认方式：无极调音置零——不碰系统音量，用户随时能拉回来，也不需要那条还原兜底链路。 */
    const val DEFAULT_MODE = MODE_GAIN

    /** 静音起播时使用的软件增益百分比（0 = 真静音，见 PlayerVolumePolicy.percentToGain）。 */
    const val SILENT_PERCENT = PlayerVolumePolicy.MIN_PERCENT

    /**
     * 把偏好里的值钳成两选一：认不出的值（旧版本、被手改、类型错）一律回到默认方式，
     * 不让脏值变成「两个分支都不走、既不置零软件增益也不置零系统音量」的第三种状态。
     */
    fun normalizeMode(raw: String?): String = if (raw == MODE_SYSTEM) MODE_SYSTEM else DEFAULT_MODE

    /**
     * 这一次要不要静音起播：用户点的那颗按钮（requested）或「默认静音播放」偏好（defaultMute）任一成立即可。
     *
     * 用 @JvmStatic 是因为写入方 PlayerApi 是 Java。
     */
    @JvmStatic
    fun shouldStartMuted(requested: Boolean, defaultMute: Boolean): Boolean = requested || defaultMute

    /**
     * 静音起播期间是否允许把当前增益落盘。
     *
     * 静音起播的 0% 不是用户选的音量：只要用户没动过调音（滑条、音量键、数值输入都没碰），
     * 一次「打开又收起调音面板」就会把 0 写进存档，于是「这一次静音」变成「以后全静音」。
     * 所以 startMuted 且 adjustedByUser 为假时一律拦下（见 PlayerActivity.persistVolumeGain）。
     */
    fun shouldPersistGain(startMuted: Boolean, adjustedByUser: Boolean): Boolean =
        !startMuted || adjustedByUser
}
