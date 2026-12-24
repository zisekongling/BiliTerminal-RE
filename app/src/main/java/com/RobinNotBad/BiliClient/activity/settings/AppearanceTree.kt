package com.RobinNotBad.BiliClient.activity.settings

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.PageSegmentPreferences
import com.RobinNotBad.BiliClient.ui.appearance.AmbientGlow
import com.RobinNotBad.BiliClient.ui.appearance.BackgroundImage
import com.RobinNotBad.BiliClient.ui.appearance.CardStrokeStyle
import com.RobinNotBad.BiliClient.ui.appearance.CardStyle
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.CornerStyle
import com.RobinNotBad.BiliClient.ui.appearance.GlassPreset
import com.RobinNotBad.BiliClient.ui.appearance.MenuStyle
import com.RobinNotBad.BiliClient.ui.appearance.TextLineSpacing
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.widget.IslandPolicy
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 「界面与外观」的整棵设置树。
 *
 * 以前这块是四个 build 方法各写各的：入口卡和开关卡混在一页、外观项散在「界面与外观 / 布局适配 /
 * 外观设置 / 高级与实验 / 通用偏好」五处，而且搜索索引 [SettingsIndex] 得把每一项的标题再抄一遍，
 * 靠「名字逐字一致」才能高亮定位——改一处文案就可能让搜索跳不过去。
 *
 * 现在只留这一张表：
 * - 「界面与外观」页 = [GROUPS] 派生的 5 个纯入口；
 * - 每个分组页 = [nodesOf] 派生的条目；
 * - 搜索索引 = 同一张表派生，标题用同一个 `@StringRes`，不存在「抄错一个字」的可能。
 *
 * 一层只做一件事：这一页只回答「改什么」，具体怎么实现（key、默认值、落盘方式）都在节点里。
 */
object AppearanceTree {

    const val GROUP_UI = "ui"
    const val GROUP_THEME = "theme"
    const val GROUP_VISUAL = "visual"
    const val GROUP_BACKDROP = "backdrop"
    const val GROUP_LAYOUT = "layout_size"
    const val GROUP_DETAILS = "details"

    /** 节点种类，值就是 [com.RobinNotBad.BiliClient.model.SettingSection] 的 type。 */
    enum class Kind(val sectionType: String) {
        TITLE("title"),
        SWITCH("switch"),
        LIST("list_choose"),
        INPUT_INT("input_int"),
        INPUT_FLOAT("input_float"),
        INPUT_TEXT("input_string"),
        PAIR_INT("pair_input"),
        TRIPLE_INT("triple_input"),
        NAV("nav"),
        BUTTON("button")
    }

    /** 选中后除了落盘之外还要做的事；纯落盘的开关/输入留 [NONE]。 */
    enum class Effect {
        NONE,
        COLOR_MODE, THEME, MONET, MONET_PALETTE, UI_STYLE, MENU_STYLE, CORNER, CARD_STROKE, TEXT_SPACING, CARD_STYLE,
        AMBIENT_GLOW, AMBIENT_GLOW_SOURCE, LIQUID_GLASS, GLASS, GLASS_PRESET,
        BG_FIT, BG_SCRIM, PICK_BACKGROUND, CLEAR_BACKGROUND,
        MANAGE_BACKGROUND,
        PICK_FONT, FONT_DOWNLOAD, RESTORE_FONT,
        UI_SIZE, UI_DENSITY, FONT_SIZE_SCALE, CALIBRATION, PADDING_TRIPLE, ROUND_MODE, ROUND_LIST,
        CALIBRATION_STATE, CALIBRATION_BAND, CALIBRATION_RECOVER,
        /** 屏幕数据贡献入口（独立授权，默认关闭）。 */
        DISPLAY_CONTRIB,
        IMMERSIVE, TOPBAR_HEIGHT, OPEN_ISLAND, RESET_LAYOUT, OPEN_PREVIEW,
        PAGE_MOTION, SPLASH_TEXT, APP_ICON
    }

    /** list_choose 的选项来源。 */
    enum class Options {
        NONE,
        COLOR_MODE, THEME, UI_STYLE, MENU_STYLE, CORNER, CARD_STROKE, TEXT_SPACING, CARD_STYLE,
        AMBIENT_SOURCE, GLASS_PRESET, BG_FIT, BG_SCRIM, APP_ICON
    }

    /** 什么时候才显示这一行。 */
    enum class Gate { ALWAYS, ISLAND_ENABLED }

    /** 描述不是固定文案、要按当前状态算的行。 */
    enum class DynDesc {
        NONE, CURRENT_FONT, BACKGROUND_STATE, SPLASH_TEXT, FONT_SIZE_SCALE, UI_SIZE,
        /** 屏幕校准当前处于什么状态（未校准 / 生效 / 待确认 / 损坏 / 已自动回退）。 */
        CALIBRATION_STATE,
        /** 屏幕数据贡献的开关、待上传条数与上次贡献状态。 */
        DISPLAY_CONTRIB
    }

    data class GroupNode(
        val id: String,
        @StringRes val title: Int,
        @StringRes val desc: Int,
        @DrawableRes val icon: Int,
        val keywords: String
    )

    data class Node(
        val id: String,
        val group: String,
        val kind: Kind,
        @StringRes val title: Int,
        @StringRes val desc: Int = 0,
        val key: String = "",
        val key2: String = "",
        /** 第三个键：只有 [Kind.TRIPLE_INT]（一行三个输入框）用得上。 */
        val key3: String = "",
        val default: String = "",
        val effect: Effect = Effect.NONE,
        val options: Options = Options.NONE,
        val gate: Gate = Gate.ALWAYS,
        val dynDesc: DynDesc = DynDesc.NONE,
        @DrawableRes val icon: Int = 0,
        val keywords: String = "",
        val navTarget: String = ""
    )

    /** 「界面与外观」页上的入口，顺序即页面顺序。 */
    val GROUPS: List<GroupNode> = listOf(
        GroupNode(
            GROUP_THEME, R.string.setting_group_theme, R.string.setting_group_theme_desc,
            R.drawable.icon_setting_theme, "主题 配色 颜色 风格 圆角 深色 亮色"
        ),
        GroupNode(
            GROUP_VISUAL, R.string.setting_group_visual, R.string.setting_group_visual_desc,
            R.drawable.icon_setting_visual, "视觉效果 玻璃 光晕 弥散 质感"
        ),
        GroupNode(
            GROUP_BACKDROP, R.string.setting_group_backdrop, R.string.setting_group_backdrop_desc,
            R.drawable.icon_setting_backdrop, "背景 字体 壁纸 图片"
        ),
        GroupNode(
            GROUP_LAYOUT, R.string.setting_group_layout_size, R.string.setting_group_layout_size_desc,
            R.drawable.icon_setting_layout_size, "布局 尺寸 缩放 大小 字体 字号 边距 圆屏 横屏 全屏 顶栏 灵动岛"
        ),
        GroupNode(
            GROUP_DETAILS, R.string.setting_group_details, R.string.setting_group_details_desc,
            R.drawable.icon_setting_details, "细节 动效 动画 跑马灯 角标 时长 弹窗 开屏"
        )
    )

    val NODES: List<Node> = listOf(
        // ───────── 主题 ─────────
        Node(
            "color_mode", GROUP_THEME, Kind.LIST, R.string.setting_index_color_mode,
            R.string.desc_setting_color_mode, ColorMode.KEY, default = ColorMode.DEFAULT,
            effect = Effect.COLOR_MODE, options = Options.COLOR_MODE, keywords = "深色 亮色 暗色 夜间"
        ),
        Node(
            "theme_color", GROUP_THEME, Kind.LIST, R.string.settingtext_settinggroupactivity_026,
            R.string.settingtext_settinggroupactivity_027, SettingsKeys.THEME,
            default = ColorScheme.THEME_DEFAULT,
            effect = Effect.THEME, options = Options.THEME, keywords = "配色 主题色 紫色"
        ),
        // 新系统使用壁纸动态色，旧系统在开关下方提供调色板。
        Node(
            "monet_color", GROUP_THEME, Kind.SWITCH, R.string.setting_index_monet_color,
            R.string.desc_setting_index_monet_color, SettingsKeys.UI_MONET, default = "false",
            effect = Effect.MONET, keywords = "莫奈 取色 动态色 系统取色 壁纸 Material You"
        ),
        Node(
            "monet_palette", GROUP_THEME, Kind.NAV, R.string.setting_index_monet_palette,
            R.string.desc_setting_index_monet_palette, SettingsKeys.UI_MONET_SEED,
            effect = Effect.MONET_PALETTE, icon = R.drawable.icon_setting_theme,
            keywords = "莫奈 调色板 自定义主题色 种子色 RGB HEX"
        ),
        Node(
            "ui_style", GROUP_THEME, Kind.LIST, R.string.setting_index_ui_style,
            R.string.desc_setting_index_ui_style, UiStyle.KEY, default = UiStyle.DEFAULT,
            effect = Effect.UI_STYLE, options = Options.UI_STYLE, keywords = "新老界面 风格 严格 M3 Material 3 Wear 液态玻璃 折射"
        ),
        Node(
            "menu_style", GROUP_THEME, Kind.LIST, R.string.setting_index_menu_style,
            R.string.desc_setting_index_menu_style, MenuStyle.KEY, default = MenuStyle.DEFAULT,
            effect = Effect.MENU_STYLE, options = Options.MENU_STYLE, keywords = "菜单 图标行 素列 宫格 相切 聚焦"
        ),
        Node(
            "card_corner", GROUP_THEME, Kind.LIST, R.string.settingtext_settinggroupactivity_035,
            R.string.settingtext_settinggroupactivity_036, CornerStyle.KEY, default = CornerStyle.DEFAULT,
            effect = Effect.CORNER, options = Options.CORNER, keywords = "圆角 方角"
        ),
        // 卡片描边原先挂在已删除的 buildAppearanceGroup 里（与「对面 13 条」那批改动同时落地），
        // 这里按「改什么」归到主题分组，功能与默认值一字未改。
        Node(
            "card_stroke", GROUP_THEME, Kind.LIST, R.string.setting_card_stroke,
            R.string.desc_setting_card_stroke, CardStrokeStyle.KEY, default = CardStrokeStyle.DEFAULT,
            effect = Effect.CARD_STROKE, options = Options.CARD_STROKE, keywords = "描边 边框 卡片边界 粗细"
        ),
        // 正文行距（反馈 #464）：六个 TextAppearance 已经不再继承 Material 3 文本角色，行高回到
        // 字体本身；这一档只给「仍觉得松」的人再收一点，默认「标准」= 不动（等于现状）。
        Node(
            "text_spacing", GROUP_THEME, Kind.LIST, R.string.setting_text_line_spacing,
            R.string.desc_setting_text_line_spacing, TextLineSpacing.KEY, default = TextLineSpacing.DEFAULT,
            effect = Effect.TEXT_SPACING, options = Options.TEXT_SPACING, keywords = "行距 行间距 文字 紧凑"
        ),
        Node(
            "app_icon", GROUP_THEME, Kind.LIST, R.string.setting_app_icon,
            R.string.desc_setting_app_icon, SettingsKeys.UI_APP_ICON, default = "re",
            effect = Effect.APP_ICON, options = Options.APP_ICON,
            keywords = "图标 应用图标 桌面图标 换图标 icon 启动器"
        ),

        // ───────── 视觉效果 ─────────
        Node(
            "ambient_glow", GROUP_VISUAL, Kind.SWITCH, R.string.setting_index_ambient_glow,
            R.string.desc_setting_ambient_glow, SettingsKeys.UI_AMBIENT_GLOW, default = "false",
            effect = Effect.AMBIENT_GLOW, keywords = "光晕 氛围光"
        ),
        Node(
            "ambient_source", GROUP_VISUAL, Kind.LIST, R.string.text_setting_ambient_glow_source,
            R.string.desc_setting_ambient_glow_source, AmbientGlow.KEY_SOURCE,
            default = AmbientGlow.DEFAULT_SOURCE,
            effect = Effect.AMBIENT_GLOW_SOURCE, options = Options.AMBIENT_SOURCE, keywords = "光晕位置"
        ),
        // 26.12.17：液态玻璃从「界面风格」第五档拆出来，变成任何风格下都能开的独立效果。
        Node(
            "liquid_glass", GROUP_VISUAL, Kind.SWITCH, R.string.setting_index_liquid_glass,
            R.string.desc_setting_index_liquid_glass, SettingsKeys.UI_LIQUID_GLASS, default = "false",
            effect = Effect.LIQUID_GLASS, keywords = "液态玻璃 玻璃 折射 透镜 液态"
        ),
        Node(
            "glass", GROUP_VISUAL, Kind.SWITCH, R.string.setting_index_glass_components,
            R.string.desc_setting_glass_components, SettingsKeys.UI_GLASS_COMPONENTS, default = "false",
            effect = Effect.GLASS, keywords = "玻璃 半透明"
        ),
        Node(
            "glass_preset", GROUP_VISUAL, Kind.LIST, R.string.setting_index_glass_preset,
            R.string.desc_setting_glass_preset, GlassPreset.KEY, default = GlassPreset.DEFAULT,
            effect = Effect.GLASS_PRESET, options = Options.GLASS_PRESET, keywords = "玻璃预设"
        ),

        // ───────── 背景与字体 ─────────
        Node("bg_title", GROUP_BACKDROP, Kind.TITLE, R.string.setting_index_background_image),
        Node(
            "bg_pick", GROUP_BACKDROP, Kind.NAV, R.string.appearance_background_pick,
            dynDesc = DynDesc.BACKGROUND_STATE, icon = R.drawable.icon_setting_image,
            effect = Effect.PICK_BACKGROUND, keywords = "壁纸 背景图片"
        ),
        Node(
            "bg_manage", GROUP_BACKDROP, Kind.NAV, R.string.appearance_background_manage,
            R.string.appearance_background_manage_desc, icon = R.drawable.icon_setting_image,
            effect = Effect.MANAGE_BACKGROUND, keywords = "背景图 列表 删除 轮换"
        ),
        Node(
            "bg_clear", GROUP_BACKDROP, Kind.BUTTON, R.string.appearance_background_clear,
            effect = Effect.CLEAR_BACKGROUND, keywords = "去掉背景图"
        ),
        Node(
            "bg_fit", GROUP_BACKDROP, Kind.LIST, R.string.appearance_background_fit_title,
            key = BackgroundImage.KEY_FIT, default = BackgroundImage.DEFAULT_FIT,
            effect = Effect.BG_FIT, options = Options.BG_FIT, keywords = "裁剪 拉伸 适应"
        ),
        Node(
            "bg_scrim", GROUP_BACKDROP, Kind.LIST, R.string.appearance_background_scrim_title,
            R.string.appearance_background_scrim_desc, BackgroundImage.KEY_SCRIM,
            default = BackgroundImage.DEFAULT_SCRIM.toString(),
            effect = Effect.BG_SCRIM, options = Options.BG_SCRIM, keywords = "遮罩 变暗"
        ),
        Node("font_title", GROUP_BACKDROP, Kind.TITLE, R.string.settingtext_settinggroupactivity_037),
        Node(
            "font_pick", GROUP_BACKDROP, Kind.NAV, R.string.settingtext_settinggroupactivity_038,
            dynDesc = DynDesc.CURRENT_FONT, icon = R.drawable.icon_setting_font,
            effect = Effect.PICK_FONT, keywords = "ttf otf ttc 字体文件"
        ),
        Node(
            "font_download", GROUP_BACKDROP, Kind.NAV, R.string.font_download_entry,
            R.string.font_download_desc, icon = R.drawable.icon_setting_download,
            effect = Effect.FONT_DOWNLOAD, keywords = "下载字体 链接"
        ),
        Node(
            "font_restore", GROUP_BACKDROP, Kind.BUTTON, R.string.settingtext_settinggroupactivity_040,
            effect = Effect.RESTORE_FONT, keywords = "默认字体"
        ),

        // ───────── 布局与尺寸 ─────────
        // 反馈 #593：恢复默认 / 查看预览是影响整页的操作，用户要求放在最上面，不能压在长列表末尾。
        Node(
            "layout_reset", GROUP_LAYOUT, Kind.BUTTON, R.string.btn_reset,
            effect = Effect.RESET_LAYOUT, keywords = "还原"
        ),
        Node(
            "layout_preview", GROUP_LAYOUT, Kind.BUTTON, R.string.btn_preview,
            effect = Effect.OPEN_PREVIEW, keywords = "预览"
        ),
        // 「设置 Density」确定基准 DPI（-1 跟随系统），「界面大小」在此基础上缩放。
        Node(
            "ui_size", GROUP_LAYOUT, Kind.NAV, R.string.section_ui_size,
            R.string.desc_setting_ui, dynDesc = DynDesc.UI_SIZE,
            icon = R.drawable.icon_setting_layout_size,
            effect = Effect.UI_SIZE, keywords = "界面大小 缩放 放大 缩小 倍率 dpi"
        ),
        Node(
            "font_size_scale", GROUP_UI, Kind.NAV, R.string.setting_font_size_scale,
            dynDesc = DynDesc.FONT_SIZE_SCALE, icon = R.drawable.icon_setting_font,
            effect = Effect.FONT_SIZE_SCALE, keywords = "字体大小 字号 文字 缩放 倍率"
        ),
        // 反馈 #480：边距拆成横向 / 上 / 下三格，各自独立生效。
        // 旧实现只有一个「纵向」值，上下绑死——大 R 角挡住时间和左上角时想往上让，
        // 底边会跟着一起收，于是反馈要求「只应用上边距」。旧键的迁移见 util/view/PaddingSettings.kt
        Node(
            "screen_calibration", GROUP_LAYOUT, Kind.NAV, R.string.setting_screen_calibration,
            R.string.desc_screen_calibration, icon = R.drawable.icon_setting_layout_size,
            effect = Effect.CALIBRATION, keywords = "屏幕 校准 圆角 R角 边界 圆屏 词典笔"
        ),
        // 校准读出来的状态必须能被看见：损坏、分辨率变化后的「待确认」、自动回退都要在这里给出提示与出口。
        Node(
            "screen_calibration_state", GROUP_LAYOUT, Kind.NAV, R.string.setting_calibration_state,
            dynDesc = DynDesc.CALIBRATION_STATE, icon = R.drawable.icon_setting_layout_size,
            effect = Effect.CALIBRATION_STATE, keywords = "校准 状态 损坏 清除 备份 恢复 待确认 换算 分辨率 回退"
        ),
        // 屏幕数据贡献：独立授权、默认关闭，必须用户单独同意后才会入队/上传。
        // 描述里带上次贡献状态；点进去是完整入口（查看即将上传的原文 / 立即重试 / 适配效果反馈 / 撤回授权）。
        Node(
            "screen_calibration_contrib", GROUP_LAYOUT, Kind.NAV, R.string.display_contrib_entry_title,
            dynDesc = DynDesc.DISPLAY_CONTRIB, icon = R.drawable.icon_setting_layout_fit,
            effect = Effect.DISPLAY_CONTRIB, keywords = "屏幕 数据 贡献 上传 隐私 适配 反馈 校准 撤回"
        ),
        // 只在有校准时才有区别：关掉就退回「整页内接安全框」，给用户一个校准数据本身没问题的退路。
        Node(
            "screen_calibration_band", GROUP_LAYOUT, Kind.SWITCH, R.string.setting_calibration_band,
            R.string.desc_calibration_band, SettingsKeys.UI_ROUND_BAND, default = "true",
            effect = Effect.CALIBRATION_BAND, keywords = "按带 适配 圆屏 内缩 收缩 空间 校准"
        ),
        // 应急恢复入口：固定在设置页，不经过校准界面，界面被校准挡住时也能点。
        Node(
            "screen_calibration_recover", GROUP_LAYOUT, Kind.BUTTON, R.string.btn_calibration_recover,
            effect = Effect.CALIBRATION_RECOVER, keywords = "应急 恢复 清除 校准 锁死 点不到 还原"
        ),
        Node(
            "padding", GROUP_LAYOUT, Kind.TRIPLE_INT, R.string.setting_ui_padding_pair,
            R.string.desc_setting_ui_padding, SettingsKeys.PADDING_H,
            key2 = SettingsKeys.PADDING_TOP, key3 = SettingsKeys.PADDING_BOTTOM,
            effect = Effect.PADDING_TRIPLE,
            keywords = "边距 留白 横向 上边距 顶部 下边距 底部 R角 圆角"
        ),
        // 反馈 #481：首页视频卡片「上面大图、底下标题」（小米手环 9 Pro 那种）。
        // 两档：紧凑 = 现在的左封面小卡（默认），大图 = 封面满宽 16:9 + 标题在下方。
        // 布局选择在 ui/appearance/VideoCardLayouts.inflateCard 做，两个布局的 id 逐字相同。
        Node(
            "video_card_style", GROUP_LAYOUT, Kind.LIST, R.string.setting_video_card_style,
            R.string.desc_setting_video_card_style, CardStyle.KEY, default = CardStyle.DEFAULT,
            effect = Effect.CARD_STYLE, options = Options.CARD_STYLE,
            keywords = "视频卡片 卡片样式 大图 紧凑 还原B站 封面 首页 三点"
        ),
        Node(
            "ui_density", GROUP_LAYOUT, Kind.INPUT_INT, R.string.settingtext_settinggroupactivity_018,
            R.string.desc_setting_ui_density, SettingsKeys.DENSITY, default = "-1",
            effect = Effect.UI_DENSITY, keywords = "Density 密度 绝对值"
        ),
        Node(
            "round", GROUP_LAYOUT, Kind.SWITCH, R.string.section_ui_round,
            R.string.desc_setting_ui_round, SettingsKeys.UI_ROUND, default = "false",
            effect = Effect.ROUND_MODE, keywords = "圆屏 圆形屏幕"
        ),
        Node(
            "round_list", GROUP_LAYOUT, Kind.SWITCH, R.string.setting_index_round_list,
            R.string.desc_ui_round_list_effect, SettingsKeys.UI_ROUND_LIST_EFFECT, default = "false",
            effect = Effect.ROUND_LIST, keywords = "圆屏列表 曲率"
        ),
        Node(
            "landscape", GROUP_LAYOUT, Kind.SWITCH, R.string.settingtext_settinggroupactivity_021,
            R.string.setting_lab_ui_landscape, SettingsKeys.UI_LANDSCAPE, default = "false",
            keywords = "横屏 平板"
        ),
        Node(
            "immersive", GROUP_LAYOUT, Kind.SWITCH, R.string.setting_immersive_fullscreen,
            R.string.desc_setting_immersive_fullscreen, SettingsKeys.UI_IMMERSIVE_FULLSCREEN,
            default = "true", effect = Effect.IMMERSIVE, keywords = "全屏 状态栏 导航栏"
        ),
        Node(
            "topbar_height", GROUP_LAYOUT, Kind.INPUT_INT, R.string.setting_topbar_height,
            R.string.desc_setting_topbar_height, SettingsKeys.TOPBAR_HEIGHT, default = "0",
            effect = Effect.TOPBAR_HEIGHT, keywords = "顶栏 标题栏 高度"
        ),
        Node(
            "page_segment_header", GROUP_LAYOUT, Kind.TITLE, R.string.setting_page_segments_title,
            keywords = "顶栏 横滑 分段选择器 分类 页签"
        ),
        *PageSegmentPreferences.Page.values().map { page ->
            Node(
                page.key, GROUP_LAYOUT, Kind.SWITCH, page.label,
                R.string.setting_page_segments_desc, page.key, default = page.defaultShown.toString(),
                keywords = "顶栏 横滑 分段选择器 分类 页签"
            )
        }.toTypedArray(),
        Node(
            "island", GROUP_LAYOUT, Kind.NAV, R.string.setting_topbar_island,
            R.string.island_setting_entrance_desc, icon = R.drawable.icon_setting_island,
            gate = Gate.ISLAND_ENABLED, effect = Effect.OPEN_ISLAND, navTarget = "island",
            keywords = "灵动岛 状态 未读"
        ),
        // ───────── 界面细节 ─────────
        Node(
            "marquee", GROUP_DETAILS, Kind.SWITCH, R.string.settingtext_settinggroupactivity_023,
            R.string.setting_lab_marquee, SettingsKeys.MARQUEE_ENABLE, default = "true",
            keywords = "跑马灯 滚动"
        ),
        Node(
            "dialog_marquee", GROUP_DETAILS, Kind.SWITCH, R.string.setting_dialog_title_marquee,
            R.string.desc_dialog_title_marquee, SettingsKeys.DIALOG_TITLE_MARQUEE, default = "true",
            keywords = "弹窗标题 跑马灯"
        ),
        Node(
            "load_transition", GROUP_DETAILS, Kind.SWITCH, R.string.settingtext_settinggroupactivity_024,
            R.string.desc_load_transition, SharedPreferencesUtil.LOAD_TRANSITION, default = "true",
            keywords = "加载动画 渐入"
        ),
        Node(
            "emote", GROUP_DETAILS, Kind.SWITCH, R.string.setting_emote_animated,
            R.string.desc_emote_animated, SettingsKeys.EMOTE_ANIMATED, default = "true",
            keywords = "表情 动图 gif"
        ),
        Node(
            "card_duration", GROUP_DETAILS, Kind.SWITCH, R.string.setting_video_card_duration,
            R.string.desc_video_card_duration, SettingsKeys.SHOW_VIDEO_DURATION,
            default = SettingsKeys.SHOW_VIDEO_DURATION_DEFAULT.toString(),
            keywords = "时长 角标 封面"
        ),
        Node(
            "dialog_row", GROUP_DETAILS, Kind.SWITCH, R.string.setting_dialog_button_row,
            R.string.desc_dialog_button_row, SettingsKeys.DIALOG_BUTTON_ROW, default = "true",
            keywords = "弹窗按钮 并排"
        ),
        Node(
            "page_motion", GROUP_DETAILS, Kind.SWITCH, R.string.appearance_page_motion_name,
            R.string.appearance_page_motion_desc, SettingsKeys.UI_DISABLE_PAGE_TRANSITIONS,
            default = "false", effect = Effect.PAGE_MOTION, keywords = "转场 动画"
        ),
        Node(
            "rebound_motion", GROUP_DETAILS, Kind.SWITCH, R.string.appearance_rebound_motion_name,
            R.string.appearance_rebound_motion_desc, SettingsKeys.UI_REBOUND_MOTION,
            default = "false", keywords = "回弹 弹簧 弹性 动效 按压 越界 过冲"
        ),
        // 开屏文字（反馈 #471）：原来是一行行内输入框，手表输入法敲不出换行、也没有「确定」，
        // 值还从来没落盘。现在改成一行入口，点进去用写评论页当编辑器（换行卡 + 校验 + 确认），
        // 这一行的描述改成「当前文案」的摘要（DynDesc.SPLASH_TEXT）。
        Node(
            "splash_text", GROUP_DETAILS, Kind.NAV, R.string.settingtext_settinggroupactivity_022,
            R.string.setting_lab_splashtext, SettingsKeys.SPLASH_TEXT,
            effect = Effect.SPLASH_TEXT, dynDesc = DynDesc.SPLASH_TEXT, keywords = "开屏 欢迎语"
        )
    )

    /** 某一组里的条目，顺序即页面顺序。 */
    fun nodesOf(group: String): List<Node> = NODES.filter { it.group == group }

    /**
     * 这个节点此刻是否该出现——分组页与设置搜索**共用这一个判据**，别再各写一套
     * （以前分组页过滤、搜索却直接遍历 [nodesOf]，会把隐藏项搜出来）。
     *
     * - 灵动岛入口跟着功能总开关一起出现 / 消失（总闸在 [IslandPolicy.FEATURE_ENABLED]）；
     * - 液态玻璃开启时隐藏旧的「玻璃质感」开关与预设：两套半透明机制互斥
     *   （见 [com.RobinNotBad.BiliClient.ui.appearance.GlassStyle.isEnabled]）。
     */
    fun isNodeVisible(
        node: Node,
        liquid: Boolean = UiStyle.isLiquid(),
        island: Boolean = IslandPolicy.FEATURE_ENABLED,
        sdk: Int = Build.VERSION.SDK_INT,
        monet: Boolean = UiStyle.isMonetEnabled()
    ): Boolean {
        if (node.gate == Gate.ISLAND_ENABLED && !island) return false
        if (node.effect == Effect.MONET_PALETTE) return sdk < Build.VERSION_CODES.S && monet
        if (liquid && (node.effect == Effect.GLASS || node.effect == Effect.GLASS_PRESET)) return false
        return true
    }

    /** 某一组此刻可见的条目；分组页和设置搜索索引都从这里取，不再直接遍历 [nodesOf]。 */
    fun visibleNodesOf(group: String): List<Node> = nodesOf(group).filter { isNodeVisible(it) }

    fun group(id: String): GroupNode? = GROUPS.firstOrNull { it.id == id }

    fun node(id: String): Node? = NODES.firstOrNull { it.id == id }
}
