package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText

/**
 * 视频卡片样式（反馈 #481）：紧凑 / 大图。
 *
 * - 紧凑 = 现在的左封面小卡（`res/layout/cell_video_list.xml`，封面占 42% 宽、标题在右侧）；
 * - 大图 = 封面满宽 16:9、标题在封面下方（`res/layout/cell_video_big.xml`）。
 *
 * 本模块只放候选值与纯函数；写入统一走 [AppearanceManager.setVideoCardStyle]（负责递增外观版本号），
 * 布局选择在 [VideoCardLayouts.inflateCard] 里做——那里才是唯一碰 `R.layout` 的地方，
 * 所以这个 object 能在纯 JVM 单测里跑。
 */
object CardStyle {
    /** 存档键，见 `util/SettingsKeys`。 */
    const val KEY = SettingsKeys.UI_VIDEO_CARD_STYLE

    /** 紧凑：左封面小卡（默认，与改造前逐字一致）。 */
    const val COMPACT = "compact"

    /** 大图：封面满宽 16:9、标题在封面下方。 */
    const val BIG = "big"

    /** 默认档位。**必须是紧凑**——老用户升级后不该看到列表突然变样。 */
    const val DEFAULT = COMPACT

    /** 全部合法值，顺序即设置页顺序。 */
    val VALUES = listOf(COMPACT, BIG)

    /** 与 [VALUES] 一一对应的显示名。 */
    val DISPLAY_NAMES = listOf(UiText.of("紧凑"), UiText.of("大图"))

    /** 规整存档值：没存过、或存的是旧版/手改的野值时一律回落 [DEFAULT]。 */
    fun normalize(saved: String?): String = if (saved != null && saved in VALUES) saved else DEFAULT

    /** 当前生效的档位。 */
    fun current(): String = normalize(SharedPreferencesUtil.getString(KEY, DEFAULT))

    /** 这一档是不是「大图」。传入 value 便于设置页在落盘前预览。 */
    fun isBig(value: String = current()): Boolean = normalize(value) == BIG
}
