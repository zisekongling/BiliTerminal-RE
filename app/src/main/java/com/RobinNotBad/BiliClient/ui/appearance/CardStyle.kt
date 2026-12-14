package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText

/**
 * 视频卡片样式（反馈 #481 起：紧凑 / 大图 / 还原B站）。
 *
 * - 紧凑 = 左封面小卡（`res/layout/cell_video_list.xml`，封面占 42% 宽、标题在右侧），默认档；
 * - 大图 = 封面满宽 16:9、标题在封面下方（`res/layout/cell_video_big.xml`）；
 * - 还原B站 = 照手机端 B 站做的两种形态（26.12.10）：推荐页按屏宽自适应的网格卡
 *   （`res/layout/cell_video_bili_grid.xml`），其余列表走左封面横向卡
 *   （`res/layout/cell_video_bili_list.xml`）；两者右下角都有一个竖直三点，
 *   点它和长按弹出的是同一个菜单（见 `adapter/video/VideoCardMenu.availableFor` 的调用点）。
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

    /** 还原B站：推荐页自适应网格卡 + 其余列表左封面横向卡，都带竖直三点。 */
    const val BILI = "bili"

    /** 默认档位。**必须是紧凑**——老用户升级后不该看到列表突然变样。 */
    const val DEFAULT = COMPACT

    /** 全部合法值，顺序即设置页顺序。 */
    val VALUES = listOf(COMPACT, BIG, BILI)

    /** 与 [VALUES] 一一对应的显示名。 */
    val DISPLAY_NAMES = listOf(UiText.of("紧凑"), UiText.of("大图"), UiText.of("还原B站"))

    /** 规整存档值：没存过、或存的是旧版/手改的野值时一律回落 [DEFAULT]。 */
    fun normalize(saved: String?): String = if (saved != null && saved in VALUES) saved else DEFAULT

    /** 当前生效的档位。 */
    fun current(): String = normalize(SharedPreferencesUtil.getString(KEY, DEFAULT))

    /** 这一档是不是「大图」。传入 value 便于设置页在落盘前预览。 */
    fun isBig(value: String = current()): Boolean = normalize(value) == BIG

    /** 这一档是不是「还原B站」。 */
    fun isBili(value: String = current()): Boolean = normalize(value) == BILI
}
