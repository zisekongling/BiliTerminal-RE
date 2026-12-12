package com.RobinNotBad.BiliClient.player

/**
 * 「发彩色弹幕」的颜色表与落盘规则（26.12.12，参考 PiliPlus 的发送配色）。
 *
 * <p>视频弹幕：`api.bilibili.com/x/v2/dm/post` 的 `color` 是**十进制 RGB888**，
 * 可用色就是 web 播放器那一套标准色（见 `bilibili-API/docs/danmaku/danmaku_xml.md`
 * 的「web 版标准颜色」表）。另外 `colorful=60001` 是「专属渐变彩色」，需要大会员；
 * 传了它的时候 `color` 要给白色 16777215（与 PiliPlus 的 `shootDanmaku` 一致）。
 *
 * <p>直播弹幕：颜色必须落在**该直播间允许的配色表**里（未登录只有白色），
 * 那张表由 `GetDMConfigByGroup` 给，见 `LiveDanmakuApi.getSendColors`，
 * 所以这里只管「视频那套固定色」，直播用接口返回的色；两者都按 RGB888 存。
 *
 * 纯函数，单测见 `DanmakuSendColorPolicyTest`。
 */
object DanmakuSendColorPolicy {

    /** 视频弹幕可选色：web 版标准色，白色排第一（默认）。 */
    val VIDEO_COLORS: List<Int> = listOf(
        0xFFFFFF, // 白
        0xFE0302, // 红
        0xFF7204, // 橘红
        0xFFAA02, // 橘黄
        0xFFD302, // 淡黄
        0xFFFF00, // 黄
        0xA0EE00, // 草绿
        0x00CD00, // 绿
        0x019899, // 墨绿
        0x4266BE, // 紫
        0x89D5FF, // 青
        0xCC0273 // 品红
    )

    /** 默认颜色（白色）。 */
    const val DEFAULT_COLOR: Int = 0xFFFFFF

    /**
     * 渐变彩色的「颜色」占位：`colorful=60001` 时 `color` 固定给白色，
     * 本地回显也按白色画（真实渐变只有服务端/客户端渲染才有）。
     */
    const val GRADIENT_ECHO_COLOR: Int = 0xFFFFFF

    /** 渐变彩色的接口参数值（需要大会员）。 */
    const val COLORFUL_PARAM: Int = 60001

    /** 把存档里的颜色钳成合法值：不在标准色里的（旧数据/手改）一律回白色。 */
    @JvmStatic
    fun sanitize(color: Int): Int {
        val rgb = color and 0xFFFFFF
        return if (rgb in VIDEO_COLORS) rgb else DEFAULT_COLOR
    }

    /** 这条颜色值是否等于标准色表中的某一项（用于界面高亮）。 */
    @JvmStatic
    fun isStandard(color: Int): Boolean = (color and 0xFFFFFF) in VIDEO_COLORS

    /**
     * 发送成功后本地回显用的颜色：渐变只回显白色，普通彩色回显自身。
     */
    @JvmStatic
    fun echoColor(color: Int, colorful: Boolean): Int =
        if (colorful) GRADIENT_ECHO_COLOR else sanitize(color)

    /** 发送请求里 `color` 参数该给什么：渐变固定白色，其余用选中的颜色。 */
    @JvmStatic
    fun requestColor(color: Int, colorful: Boolean): Int =
        if (colorful) DEFAULT_COLOR else sanitize(color)
}
