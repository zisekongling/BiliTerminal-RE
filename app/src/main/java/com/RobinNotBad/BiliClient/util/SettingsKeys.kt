package com.RobinNotBad.BiliClient.util

/**
 * 设置项 key 集中管理：所有设置项的 SharedPreferences key 统一在此定义，
 * 避免散落在各处导致改 key 漏改。
 *
 * 已在 [SharedPreferencesUtil] 中定义的 key 不重复声明，直接复用其常量。
 */
object SettingsKeys {

    // ==================== 账号 ====================
    /** 当前登录用户 mid（0 表示未登录）。 */
    const val MID = "mid"

    /**
     * 每日自动领取大会员经验（26.12.12，**默认关**）。
     *
     * 打开后每次冷启动检查一次、一天最多领一次（不引入后台定时器，理由见 `util/VipDailyExperience`）。
     * 非大会员时设置页里这一行直接禁用——判据是 `AccountStateStore`（`nav` 的 `vip.status`）。
     */
    const val VIP_EXPERIENCE_AUTO_CLAIM = "vip_experience_auto_claim"

    // ==================== 界面与外观 ====================
    /**
     * 表情动图（26.11.28，控制台反馈 #212）：开启时 GIF / 动图 WebP / APNG 表情会播放，
     * 关闭则一律只显示第一帧（26.11.18 之前的行为）。默认开启。
     *
     * 只在能自己把动画跑起来的设备上生效：API 28（Android 9）以下没有 ImageDecoder /
     * AnimatedImageDrawable，无论开关怎么设都只画静态帧，详见 util/EmoteAnimationPolicy.kt。
     */
    const val EMOTE_ANIMATED = "emote_animated"
    /**
     * 「界面边距」三格（反馈 #480 起）：横向 / 上边距 / 下边距，各自独立生效。
     *
     * 反馈原话是「大 R 角挡住时间和左上角，要『只应用上边距』」——旧实现只有一个「纵向」值，
     * 上下被绑死，想给圆角让位就只能上下一起收，底部白白少一截。
     *
     * 三个值的读取与迁移只在 `util/view/PaddingSettings.kt` 里做一次；[PADDING_V] 已降级为
     * **迁移来源**（老用户的那一个纵向值会在首次读取时同时写成上、下两个键）。
     */
    const val PADDING_H = "paddingH_percent"
    const val PADDING_TOP = "paddingTop_percent"
    const val PADDING_BOTTOM = "paddingBottom_percent"

    /** 旧的「纵向边距」键：只用于把老用户的值迁移到 [PADDING_TOP] / [PADDING_BOTTOM]，不再写它。 */
    const val PADDING_V = "paddingV_percent"
    const val DPI = "dpi"
    const val DENSITY = "density"
    const val FONT_SIZE_SCALE = "font_size_scale"

    const val UI_ROUND = "player_ui_round"
    /**
     * 顶栏灵动岛（26.11.08 新增，26.11.08 晚些时候与「圆屏适配」解耦）：把顶栏的时钟位改成
     * 轮流显示播放中 / 下载中 / 未读 / 电量 / 公告的信息岛，空闲时显示时间。
     *
     * **它自己的开关**，与 [UI_ROUND] 互不影响（早先的实现硬绑在圆屏适配里，没有独立键；
     * 老用户的迁移口径见 `ui/widget/IslandPolicy.resolveEnabled`）。
     */
    const val TOPBAR_ISLAND = "topbar_island_enable"
    // ---- 灵动岛信息筛选与轮换（26.11.14，设置页「灵动岛设置」二级页）----
    // 五个分类开关：关掉哪一类，那一类就不再占用胶囊（它自己的数据照常采集，只是不显示）。
    // 默认全开——默认行为与 26.11.11 之前一致，用户不需要先去设置里"启用"任何东西。
    /** 后台播放中一直显示（常驻，不轮换）。 */
    const val ISLAND_PLAYING = "topbar_island_playing"
    /** 下载中一直显示进度（常驻，不轮换）。 */
    const val ISLAND_DOWNLOADING = "topbar_island_downloading"
    /** 收到新消息时短暂弹出（短播，不参与轮换池）。 */
    const val ISLAND_UNREAD = "topbar_island_unread"
    /** 在时间右侧并排显示电量图标（基础状态）。 */
    const val ISLAND_BATTERY = "topbar_island_battery"
    /** 新公告 / 新版本时短暂弹出（短播，不参与轮换池）。 */
    const val ISLAND_ANNOUNCEMENT = "topbar_island_announcement"
    /**
     * 轮换间隔（毫秒，**以字符串存**：设置页的 listChoose 统一按字符串存值）。
     *
     * `"0"` = 不轮换（默认：常驻事件一直占着胶囊，与「播放中一直显示」的口径一致）；
     * 其余为常驻事件与「时间 + 电量」交替显示的间隔。非法值由 [IslandPolicy.rotateMsOf] 兜回 0。
     */
    const val ISLAND_ROTATE = "topbar_island_rotate"
    /**
     * 顶栏最小高度（dp，0 = 跟随内容，与改动前完全一致）。
     *
     * 三套顶栏手势（单击 / 长按 / 双击）都装在整条 `R.id.top` 上，所以 top 一变高，
     * 可点范围自动跟着变，不需要额外的 TouchDelegate。换算、上下限与「什么时候竖直居中」
     * 统一在 `ui/widget/TopbarHeightPolicy`，不要在别处写死数值。
     */
    const val TOPBAR_HEIGHT = "topbar_height"
    /**
     * 沉浸式全屏（26.11.14）：隐藏状态栏与导航栏，页面 / 画面铺满整块屏幕。
     *
     * 默认**开**——用户 26.11.14 拍板「所有页面都隐藏状态栏和导航栏」（起因是播放页底部那条
     * 手表三键导航栏黑边）。手表上导航栏是主要返回手段，全屏后边缘手势可能要多划一次，
     * 所以这个开关就是回退路径：关掉即恢复「导航栏可见」的旧行为。
     *
     * 落窗逻辑统一在 `ui/appearance/ImmersiveMode`，不要在页面里各写一份。
     */
    const val UI_IMMERSIVE_FULLSCREEN = "ui_immersive_fullscreen"
    const val THEME = "theme_selector"
    const val UI_LANDSCAPE = "ui_landscape"
    const val SPLASH_TEXT = "ui_splashtext"
    const val MARQUEE_ENABLE = "marquee_enable"
    /** 圆屏列表效果（实验性）：圆屏模式下给滚动列表加曲率缩放与边缘淡出，见 `ui/appearance/RoundListEffect`。 */
    const val UI_ROUND_LIST_EFFECT = "ui_round_list_effect"
    /**
     * 视频卡片封面右下角的时长角标，**默认开**（26.11.29 用户拍板改为默认开启；原先默认关，
     * 见 26.11.25 控制台反馈 #303）。
     * 所有走 `VideoCardHolder` 的卡片、以及缓存页的 `CacheListAdapter` 都吃这个开关；
     * 时长本身由 `DurationText` 从各接口的 duration / duration_text / length 里兼容解析，
     * 缓存页的时长由 `LocalDurationStore` 扫盘探测后缓存，解析不出来的卡片不显示角标。
     */
    const val SHOW_VIDEO_DURATION = "ui_video_card_duration"

    /**
     * [SHOW_VIDEO_DURATION] 的默认值。
     *
     * 只在这里写一次：设置页的开关、卡片角标、缓存页角标三处都读它，
     * 免得改默认值时漏掉某一处（漏掉就是「设置页显示开着、卡片却不显示」）。
     */
    const val SHOW_VIDEO_DURATION_DEFAULT = true

    // ---- 缓存页字段排序（26.12.03，反馈 #385）-------------------------
    /** 缓存页按什么排：manual / name / time / size / duration，见 `util/CacheSortOrder.Field`。 */
    const val CACHE_SORT_FIELD = "cache_sort_field"
    /** 上面那一档的方向：true = 升序（名字 A→Z、时间旧→新），false = 降序（新→旧、大→小）。 */
    const val CACHE_SORT_ASCENDING = "cache_sort_ascending"

    // ---- 外观三模块（配色 / 圆角 / 字体）-------------------------------
    // 配色沿用上面的 THEME，不另开 key（保持既有存档向前兼容）。
    /** 卡片圆角档位，见 `ui/appearance/CornerStyle`。 */
    const val UI_CORNER_RADIUS = "ui_corner_radius"
    /**
     * 卡片描边明显度档位（theme / thin / bold），见 `ui/appearance/CardStrokeStyle`。
     *
     * 默认 `theme` = 不动任何卡片的描边（= 现状），此时 `AppearanceApplier` 整条短路、零开销。
     */
    const val UI_CARD_STROKE = "ui_card_stroke"
    /**
     * 正文行距档位（standard / compact），见 `ui/appearance/TextLineSpacing`（反馈 #464）。
     *
     * 只影响正文与卡片文字；「紧凑」档在内容视图遍历时给每个 TextView 收一点行距，
     * 默认 standard = 不动（= 现状）。
     */
    const val UI_TEXT_LINE_SPACING = "ui_text_line_spacing"
    /**
     * 视频卡片样式（compact / big），见 `ui/appearance/CardStyle`（反馈 #481）。
     *
     * `compact` = 现在的左封面小卡（默认、与改造前逐字一致）；`big` = 封面满宽 16:9、标题在封面下方。
     * 两个布局的 id 完全一致，换档只换 `res/layout/cell_video_big.xml` 与 `cell_video_list.xml`，见 `ui/appearance/VideoCardLayouts`。
     */
    const val UI_VIDEO_CARD_STYLE = "ui_video_card_style"
    /** 界面风格（"m3" Material 3 / "classic" 经典），见 `ui/appearance/UiStyle`。 */
    const val UI_STYLE = "ui_style"
    /** 菜单样式（follow / icon / text），见 `ui/appearance/MenuStyle`。 */
    const val MENU_STYLE = "menu_style"
    /** 自定义字体（用户从文件管理器选的字体文件路径），见 `ui/appearance/FontStyle`。 */
    const val UI_FONT_PATH = "ui_font_path"
    /** 弥散光晕（页面背景的主题色光晕）开关，见 `ui/appearance/AmbientGlow`。 */
    const val UI_AMBIENT_GLOW = "ui_ambient_glow"
    /** 弥散光晕的光源位置（top / bottom / left / right / center），见 `AmbientGlow.SOURCE_VALUES`。 */
    const val UI_AMBIENT_GLOW_SOURCE = "ui_ambient_glow_source"
    /** 玻璃质感组件（卡片 / 按钮半透明化）开关，见 `ui/appearance/GlassStyle`。 */
    const val UI_GLASS_COMPONENTS = "ui_glass_components"
    /**
     * 玻璃质感的形态预设（"balanced" 主次分明 / "steady" 稳扎稳打 / "crystal" 晶莹剔透），
     * 见 `ui/appearance/GlassPreset`。只在 [UI_GLASS_COMPONENTS] 开启时才有视觉作用。
     */
    const val UI_GLASS_PRESET = "ui_glass_preset"
    /** 暗色 / 亮色模式（"dark" / "light"），见 `ui/appearance/ColorMode`。 */
    const val UI_COLOR_MODE = "ui_color_mode"
    /**
     * 页面背景图（用户从相册选的图，装进 `filesDir/appearance/` 后的绝对路径）。空串 = 未设置。
     * 取值与判据见 `ui/appearance/BackgroundImage`。
     */
    const val UI_BACKGROUND_PATH = "appearance_background_path"
    /** 背景图适配方式（"cover" 填满 / "contain" 适应），见 `BackgroundImage.FIT_*`。 */
    const val UI_BACKGROUND_FIT = "appearance_background_fit"
    /**
     * 背景图遮罩强度（百分比，0/25/50/75），**以字符串存**：设置页的 listChoose 统一按字符串存值。
     * 非法值由 `BackgroundImage.coerceScrimPercent` 兜回默认。
     */
    const val UI_BACKGROUND_SCRIM = "appearance_background_scrim"
    /**
     * 背景图**列表**（多张轮换，26.12.14）：换行分隔的绝对路径，顺序即加入顺序；空串 = 未设置。
     * 老的单张键 [UI_BACKGROUND_PATH] 只在迁移时读一次。
     */
    const val UI_BACKGROUND_LIST = "appearance_background_list"
    /**
     * 背景图轮换序号：每次冷启动自增，取模得到本次用第几张。
     * 存在偏好里而不是内存里，才能做到「每次启动换一张」。
     */
    const val UI_BACKGROUND_SEQ = "appearance_background_seq"
    /**
     * 是否关闭全局页面转场动画（默认 false = 保留动画）。
     *
     * 手表小屏上转场那 200ms 什么都不能做，所以给一个总开关。执行层在 `util/PageMotion`：
     * 命中时压掉窗口动画（`windowAnimations`）与 `overridePendingTransition`。
     */
    const val UI_DISABLE_PAGE_TRANSITIONS = "ui_disable_page_transitions"

    // ==================== 详情页设置 ====================
    const val FAV_SINGLE = "fav_single"
    const val FAV_NOTICE = "fav_notice"
    const val COVER_PLAY_ENABLE = "cover_play_enable"
    const val TAGS_ENABLE = "tags_enable"
    const val RELATED_ENABLE = "related_enable"
    const val LIVE_BY_GUEST = "live_by_guest"
    const val LIKE_ONE_TRIPLE = "like_one_triple"
    /**
     * 详情页动作区是否显示「笔记」按钮（默认关）。
     *
     * 26.11.07：用户要求把「视频笔记」入口藏起来，所以从「未登录才藏」改成「开关说了算」。
     * 判据在 `DetailEntryPrefs.isNoteEntryEnabled()`。
     */
    const val DETAIL_NOTE_ENTRY = "detail_note_entry"
    /**
     * 详情页动作区是否插私有功能的「分享到其他设备」整行（默认开）。
     *
     * 键必须留在公共侧：私有构建只是被注入源码，读的是这同一个 SharedPreferences。
     * 判据在 `DetailEntryPrefs.isShareRowEnabled()`。
     */
    const val DETAIL_SHARE_ROW = "detail_share_row"
    /**
     * 详情页动作区「点赞 / 投币 / 收藏」卡片是否画那一圈主色描边（默认开）。
     *
     * 反馈 #112：描边色取 `?attr/actionCardStroke`，B站粉与经典终端两套主题下都是 #FF6699，
     * 有用户觉得那圈粉边看着不舒服。判据在 `DetailEntryPrefs.isLikeCardRingEnabled()`。
     */
    const val DETAIL_LIKE_CARD_RING = "detail_like_card_ring"
    /**
     * 视频详情页加载完是否自动跳到所属番剧的详情页（控制台反馈 #515），**默认开**。
     *
     * 关掉后停在视频自己的详情页（评论、数据、播放都走这个视频本身），需要时再从详情页的
     * 「所属番剧」入口过去。默认值与判据在 `util/BangumiAutoJumpPolicy.kt`，别在调用点写死。
     */
    const val DETAIL_AUTO_JUMP_BANGUMI = "detail_auto_jump_bangumi"

    // ==================== 评论区与翻译 ====================
    /** 是否在评论操作行显示「文A」翻译按钮（默认开，见 `util/TranslatePrefs`）。 */
    const val REPLY_TRANSLATE_ENABLE = "reply_translate_enable"
    /** 评论区翻译引擎（`"index"` = Index-Translate / `"grpc"` = B站评论官方 gRPC）。 */
    const val TRANSLATE_ENGINE = "translate_engine"
    /** Index-Translate 使用的模型名。 */
    const val TRANSLATE_MODEL = "translate_model"
    /** 源语言代码（`"auto"` = 自动检测）。 */
    const val TRANSLATE_SOURCE_LANG = "translate_source_lang"
    /** 目标语言代码（默认 `"zh"` 简体中文）。 */
    const val TRANSLATE_TARGET_LANG = "translate_target_lang"
    /** Index-Translate 的指令约束（支持多行）。 */
    const val TRANSLATE_INSTRUCTION = "translate_instruction"
    /** Index-Translate 的术语表（支持 JSON / 逗号或换行分隔）。 */
    const val TRANSLATE_GLOSSARY = "translate_glossary"
    /** Index-Translate 的 `max_tokens`（整数，默认 4096）。 */
    const val TRANSLATE_MAX_TOKENS = "translate_max_tokens"
    /** Index-Translate 的 `temperature`（浮点，默认 0.0）。 */
    const val TRANSLATE_TEMPERATURE = "translate_temperature"

    // ==================== 偏好设置 ====================
    const val COPY_ENABLE = "copy_enable"
    /**
     * 长按评论/动态正文时弹「操作面板」而不是直接进复制界面。
     *
     * 默认值与判据见 `util/LongPressPrefs`，不要在别处写死字面量。
     */
    const val LONG_PRESS_PANEL_ENABLE = "long_press_panel_enable"
    /**
     * 长按顶部标题栏的手势模式（三态字符串：`off` / `video_only` / `all`）。
     *
     * 取值常量、默认值与判据统一在 `util/TopbarLongPressPrefs`，不要在别处写死字符串或默认值。
     */
    const val TOPBAR_LONG_PRESS_MODE = "topbar_long_press_mode"
    /**
     * 26.10.19 的旧布尔开关（开 = 普通页面打开菜单、视频详情页照旧；关 = 只有视频详情页照旧）。
     *
     * **只用于迁移，不要再写这个键**：新键读不到时 `util/TopbarLongPressPrefs.mode()` 按它回退
     * （true → `all`，false → `video_only`），保证老用户升级后行为不变。写入一律写 [TOPBAR_LONG_PRESS_MODE]。
     */
    const val TOPBAR_LONG_PRESS_MENU_ENABLE = "topbar_long_press_menu_enable"
    /**
     * 「伪装 / 安全」总开关（双击顶栏切到假计算器或假「蓝牙已断开」）。
     *
     * 默认值、样式取值与暗号校验统一在 `util/DisguisePrefs`，不要在别处写死默认值。
     */
    const val DISGUISE_ENABLED = "disguise_enabled"
    /** 伪装样式（`calculator` / `bluetooth`），取值见 `util/DisguisePrefs`。 */
    const val DISGUISE_STYLE = "disguise_style"
    /** 退出伪装用的数字暗号，长度 4~8。 */
    const val DISGUISE_CODE = "disguise_code"
    /**
     * 伪装时是否静音并隐藏通知（26.12.13，默认开）。
     *
     * 默认值在 `util/DisguisePrefs.DEFAULT_SILENT_ENABLED`，读写统一走 `DisguisePrefs.silentEnabled()`
     * 与 `util/DisguiseSilencer`，别在调用点写死默认值。
     */
    const val DISGUISE_SILENT_ENABLED = "disguise_silent_enabled"
    const val CREATIVE_ENABLE = "creative_enable"
    const val SEARCH_SUGGESTIONS_ENABLE = "search_suggestions_enable"

    /**
     * 「搜索历史」开关（默认开）。关掉后不再记录、已有记录清空、搜索页不再显示历史区，
     * 读写统一走 [SearchHistoryStore]。
     */
    const val SEARCH_HISTORY_ENABLE = "search_history_enable"
    const val BACK_DISABLE = "back_disable"
    /** 主页面双击返回退出（反馈 #502）：开启后在主页面需 2 秒内按两次返回才退出，默认关。 */
    const val BACK_DOUBLE_EXIT = "back_double_exit"
    /** 主页面按返回退到后台不关闭（反馈 #502）：开启后用 moveTaskToBack 保留页面与列表，默认关。 */
    const val EXIT_TO_BACKGROUND = "exit_to_background"

    /**
     * 玩具页禁用右划返回（26.12.08，反馈 #452），默认开。
     *
     * 只影响内置玩具页：私有侧进来时读它决定要不要覆盖 `forceNoSwipeTheme`。
     * 与 [BACK_DISABLE] 的全站「禁用返回键」分开——两个开关管的是不同的事，别合并。
     */
    const val TOY_NO_SWIPE = "toy_no_swipe"
    const val SAVE_BAN_GALLERY = "save_ban_gallery"
    const val IMAGE_REQUEST_JPG = "image_request_jpg"
    const val IMAGE_NO_LOAD_ONSCROLL = "image_no_load_onscroll"

    /**
     * 长图（分块渲染路径）打开时按宽填满屏宽（26.12.12，默认开）。
     *
     * 开：一进来就是可读宽度、上下滑动看内容；关：回到「整图适配」，先看到整张缩略图
     * （1024×20000 的长图在 400 宽的屏上只有 0.02 倍，基本就是一条细线）。
     * 默认值只写 [UI_LONG_IMAGE_WIDTH_FILL_DEFAULT] 一处，设置页与 `BigImageView` 共用，
     * 免得改默认值时漏掉一边（漏掉就是「设置页显示关着、实际仍按新样子」）。
     */
    const val UI_LONG_IMAGE_WIDTH_FILL = "ui_long_image_width_fill"

    /** [UI_LONG_IMAGE_WIDTH_FILL] 的默认值。 */
    const val UI_LONG_IMAGE_WIDTH_FILL_DEFAULT = true

    /**
     * 评论区 / 动态里的首图按原比例预览（26.12.12，默认开）。
     *
     * 开：按图片自身宽高比完整显示（不裁剪、不拉伸，超高图就按比例变高）。
     * 关：回到原来的封面式逻辑——图被父布局的高度上限截成一条横幅、并按覆盖裁剪。
     * 判据与换算见 `util/ImagePreviewPolicy`；消费方是 `ReplyAdapter` 与 `adapter/dynamic/DynamicHolder`。
     */
    const val UI_IMAGE_PREVIEW_ORIGINAL = "ui_image_preview_original"

    /** [UI_IMAGE_PREVIEW_ORIGINAL] 的默认值。 */
    const val UI_IMAGE_PREVIEW_ORIGINAL_DEFAULT = true

    const val UI_ROTATORY_ENABLE = "ui_rotatory_enable"
    const val UI_ROTATORY_RECYCLER = "ui_rotatory_recycler"
    const val UI_ROTATORY_SCROLL = "ui_rotatory_scroll"
    /** 表冠兼容模式：开启后表冠的手感完全回退到 26.11.16.4（最后一个正式版）。 */
    const val UI_ROTATORY_COMPAT = "ui_rotatory_compat"
    /** 兼容模式的「自动判定已跑过」标记，见 `RotaryEncoderSupport.maybeAutoEnableCompat`。 */
    const val UI_ROTATORY_COMPAT_AUTO = "ui_rotatory_compat_auto"

    // ---- 表冠缩放（26.12.08，语义对齐 cyq114514/Re-BiliTerminal）----
    /** 看图页旋转表冠缩放当前图片；默认关，钳制范围与双指缩放同一个（1x~6.25x）。 */
    const val UI_ROTATORY_IMAGE_ZOOM = "ui_rotatory_image_zoom"
    /** 看图页表冠缩放灵敏度：每一格的放大倍数，0（默认）表示用 1.15。 */
    const val UI_ROTATORY_IMAGE_ZOOM_STEP = "ui_rotatory_image_zoom_step"
    /** 播放页旋转表冠缩放画面；默认关，钳制 1x~5x（与播放器的双指缩放同源）。 */
    const val UI_ROTATORY_VIDEO_ZOOM = "ui_rotatory_video_zoom"
    /** 播放页表冠缩放灵敏度：每一格的放大倍数，0（默认）表示用 1.08。 */
    const val UI_ROTATORY_VIDEO_ZOOM_STEP = "ui_rotatory_video_zoom_step"

    // ---- 联动按键（26.12.08，语义对齐 cyq114514/Re-BiliTerminal）----
    /** 实体按键绑定总开关；默认关，关着时按键原样透传。 */
    const val KEY_BINDING_ENABLE = "key_binding_enable"
    /** 联动按键绑定表："键码:动作;键码:动作"，解析见 util/KeyActionBinder。 */
    const val KEY_BINDING_MAP = "key_binding_map"

    // ---- 快捷短语（26.12.08）----
    /** 评论 / 私信 / 动态 / 弹幕共用的常用短语列表（JSON 数组），读写见 util/QuickPhraseStore。 */
    const val QUICK_PHRASES = "quick_phrases"

    // ==================== 通知 ====================
    /**
     * 新私信通知栏通知开关。只在"未读数比上次检查时变多"时弹，纯逻辑见
     * `util/MsgNotifier.shouldNotify`。
     */
    const val PRIVATE_MSG_NOTIFY_ENABLE = "private_msg_notify_enable"
    /**
     * 进私信页时那句「私信有可能被拦截」的提示开关（反馈 #121，默认**开**＝仍然提示）。
     *
     * 这句提示是给首次用终端发私信的人看的，老用户每次进会话都被弹一次就成了噪音；
     * 关掉只影响这句提示，私信收发本身不受影响。读取点见 `activity/message/PrivateMsgActivity`。
     */
    const val PRIVATE_MSG_INTERCEPT_TIP_ENABLE = "private_msg_intercept_tip_enable"
    /**
     * 追番更新提醒开关。打开应用时对比追番列表的最新集快照，有变化才提醒一次；
     * 纯逻辑见 `util/BangumiUpdateChecker.findUpdated`，项目不做后台定时检查。
     */
    const val BANGUMI_UPDATE_NOTIFY_ENABLE = "bangumi_update_notify_enable"
    /**
     * 低电量提醒开关（26.12.08，语义对齐 cyq114514/Re-BiliTerminal）：**默认开**——
     * 手表掉电快，提醒一次比省一条通知更有用。监听只注册 ACTION_BATTERY_CHANGED 粘性广播，
     * 不轮询、不加权限，见 util/BatteryLowAlert。
     */
    const val BATTERY_LOW_ALERT_ENABLE = "battery_low_alert_enable"
    /** 低电量阈值，**存字符串的百分数本身**（"5"/"10"/"15"/"20"/"30"），默认 "20"。 */
    const val BATTERY_LOW_THRESHOLD = "battery_low_threshold"

    /**
     * 缓存失败提醒开关（反馈 #468，默认**开**）。
     *
     * 下载失败的提醒要用带提示音 / 振动的高优先级通知，而进度与成功通知一直刻意静音；
     * 两者共用一条通道做不到，故失败单开一条通道，这里只控制它响不响。
     * 关掉后失败仍然写进下载列表（含原因），只是不再响。读取点见 `service/download/DownloadNotifier`。
     */
    const val DOWNLOAD_FAIL_NOTIFY_ENABLE = "download_fail_notify_enable"

    // ==================== 缓存与下载 ====================
    const val ARIA2_ENABLED = "aria2_enabled"
    const val DEV_DOWNLOAD_OLD = "dev_download_old"
    /** 断线自动重连（默认开，26.12.09）：读取点见 service/download/DownloadReconnectSettings。 */
    const val DOWNLOAD_AUTO_RECONNECT = "download_auto_reconnect"
    const val ARIA2_SPLIT = "aria2_split"
    const val CACHE_QUICK_MODE = "cache_quick_mode"
    const val PARALLEL_DOWNLOAD_VIDEOS = "parallel_download_videos"
    const val CACHE_DEFAULT_QUALITY = "cache_default_quality"
    const val FORCE_HIGH_QUALITY = "force_high_quality_options"
    const val SAVE_PATH_VIDEO = "save_path_video"
    /** 上次进程**实际**落盘的缓存根（可能是降级目录）。进程重启后靠它沿用同一个根，见 FileUtil.resolveVideoDownloadDir。 */
    const val SAVE_PATH_VIDEO_ACTIVE = "save_path_video_active"
    const val SAVE_PATH_PICTURES = "save_path_pictures"

    // ==================== 高级与实验 ====================
    const val DEV_PLAYER_ROTATE_SOFTWARE = "dev_player_rotate_software"
    const val PLAYER_SHOW_VIEWPOINTS = "player_show_viewpoints"
    const val PLAYER_INTERACTION_DEBUG = "player_interaction_debug"
    /** 4.x 纹理线性过滤偏置（见 player/TextureFilterPolicy）；默认关。 */
    const val PLAYER_TEXTURE_LINEAR_FILTER = "player_texture_linear_filter"
    /** 实验性新版播放界面；默认关闭，普通与短视频播放器共用。 */
    const val PLAYER_UI_NEW = "player_ui_new"
    /** 新版播放器在控件隐藏时保留细进度线。 */
    const val PLAYER_UI_NEW_IDLE_PROGRESS = "player_ui_new_idle_progress"

    /**
     * 播放器界面形态，手动切换（26.11.19，用户要求不做自动分档）：
     * [PLAYER_FORM_WATCH] 手表 / [PLAYER_FORM_PHONE] 手机 / [PLAYER_FORM_STRIP] 长条屏。
     * 三套布局差异大（坐标写死在手表参考系上直接套会出界），所以各自独立实现。
     */
    const val PLAYER_UI_FORM = "player_ui_form"
    const val PLAYER_FORM_WATCH = "watch"
    const val PLAYER_FORM_PHONE = "phone"
    const val PLAYER_FORM_STRIP = "strip"
    /**
     * 确认型弹窗的按钮形态：true（默认）= 左「取消」右「确定」并排一行、各占一半宽度；
     * false = 26.11.13 起的整行宽纵向堆叠。
     *
     * <p>反馈 #199（小天才 Z8，dpi320）：**手表窗口太小**——纵向两条 44dp 共 88dp，而按钮区
     * 不参与 `DialogSizing` 的高度压缩，预算不够时被切掉的正好是后添加的确认键，用户只看到
     * 「取消」。并排后按钮区只剩一条 44dp。读取点在
     * [com.RobinNotBad.BiliClient.util.TerminalDialog.Sheet] 的 `rowMode()`。
     */
    const val DIALOG_BUTTON_ROW = "dialog_button_row"
    /**
     * 弹窗标题跑马灯：true（默认）= 标题最多一行，超出走跑马灯滚动；false = 允许多行完整显示
     * （26.11.21 之前的行为，标题会把弹窗顶部撑高）。
     *
     * <p>只影响 [com.RobinNotBad.BiliClient.util.TerminalDialog] 里标题 TextView 的显示方式，
     * 不改弹窗高度预算：`DialogSizing` 仍按「标题一行」估算，超长标题不再额外吃掉列表高度。
     * 读取点在 `TerminalDialog.Sheet#applyTitleMarquee`。
     */
    const val DIALOG_TITLE_MARQUEE = "dialog_title_marquee"

    // ==================== 推荐流 ====================
    /**
     * 「X 式重排」开关，**默认关闭**（它会打乱平台原本的排序，属于用户主动选择的功能）。
     * 读取统一走 `util/recommend/RecommendPrefs.rerankEnabled`，别在调用点写死默认值。
     */
    const val RECOMMEND_RERANK_ENABLE = "recommend_rerank_enable"

    // ==================== 播放器 ====================
    /** 当前选择的播放器（null / terminalPlayer / mtvPlayer / aliangPlayer）。 */
    const val PLAYER = "player"
    /** 默认清晰度（qn）。 */
    const val PLAY_QN = "play_qn"
    /**
     * Wi-Fi 下起播用的默认清晰度（qn）。
     *
     * -1 = **跟随 [PLAY_QN]**（默认值），即「不配置就与改造前完全一致」。
     * 读取统一走 `util/NetworkPlaybackQuality.defaultQn(context)`，不要在调用点自己拼
     * 「先读 PLAY_QN_WIFI 再看是不是 -1」——同一套判定出现两份实现时必然漂移。
     */
    const val PLAY_QN_WIFI = "play_qn_wifi"
    /**
     * 移动数据下起播用的默认清晰度（qn）。
     *
     * -1 = 跟随 [PLAY_QN]；判定与 [PLAY_QN_WIFI] 同源，见 `util/NetworkPlaybackQuality`。
     */
    const val PLAY_QN_MOBILE = "play_qn_mobile"

    const val PLAYER_LONGCLICK = "player_longclick"
    const val PLAYER_DOUBLETAP_SEEK = "player_doubletap_seek"
    const val PLAYER_SWIPE_SEEK = "player_swipe_seek"
    /**
     * 播放页的返回键（外部返回 / 侧键 / 表冠返回）直接退出，**默认开**。
     *
     * 反馈 #117 / #135 / #139②：此前只要开了 [PLAYER_SWIPE_SEEK]，`PlayerActivity.onBackPressed`
     * 就把返回键吞掉，[BACK_DISABLE] 再吞一次，用户在播放页里退不出去、看起来就是卡死。
     * 开着时这两道拦都不生效（锁定态仍单独拦截）；关掉时回到旧语义。
     * 见 `PlayerActivity.onBackPressed` / `PlayerActivity.onCreate` 的 noSwipe 取值。
     */
    const val PLAYER_BACK_KEY_EXIT = "player_back_key_exit"
    /**
     * 左右滑动调进度的灵敏度倍率（存字符串档位，如 "1.0"）。
     *
     * 反馈 #94a：手表 dpi 降低后，横滑一点点就会快进很多。换算与档位表统一在
     * `activity/player/PlayerSeekPolicies.kt` 的 `PlayerSwipeSeekScalePolicy` 里；
     * 播放页每次横滑重读，设置页改完返回即生效。
     */
    const val PLAYER_SWIPE_SEEK_SCALE = "player_swipe_seek_scale"
    /**
     * 拖动进度条时是否启用平方阻尼（默认开，存档 "true"）。
     *
     * 控制台反馈 #449：进度条原来把手指的绝对位置直接映射成进度，手表上想调 3 秒要挪 0.2 dp，
     * 根本调不准。开着时按住那一刻的进度当锚点、按平方阻尼微调（见 `player/PlayerSeekDamping.kt`）；
     * 关掉即回到「点哪跳哪」的绝对映射，两种手感都留着，不用改代码就能切。
     */
    const val PLAYER_SEEK_DAMPING = "player_seek_damping"
    /** 播放页触摸锁定的首次提示是否已经展示过（纯记账，不出现在设置页）。 */
    const val PLAYER_LOCK_HINT_SHOWN = "player_lock_hint_shown"
    /** 双击有缩放时优先复位；保留旧键兼容已保存的开关，不再还原屏幕方向。 */
    const val PLAYER_DOUBLETAP_RESTORE_SCREEN = "player_doubletap_restore_screen"
    const val PLAYER_DOUBLETAP_SEEK_SECONDS = "player_doubletap_seek_seconds"
    /**
     * ±N 秒快退/快进按钮的步长（秒，26.11.13）。
     *
     * 与双击快进用的 [PLAYER_DOUBLETAP_SEEK_SECONDS] 分开：那个是手势、默认 10 秒且用户可能
     * 已经调过，按钮步长要能独立设（想「轻点 5 秒、双击 10 秒」）。取值范围见
     * `player/PlayerSeekStepPolicy.kt`。
     */
    const val PLAYER_SEEK_STEP_SECONDS = "player_seek_step_seconds"
    /** 旧「洗脑循环」开关；已被 [PLAYER_DEFAULT_LOOP] 取代，仅用于迁移默认模式。 */
    const val PLAYER_LOOP = "player_loop"
    const val PLAYER_BACKGROUND = "player_background"
    /**
     * 「后台播放通知」开关（控制台反馈 #241）。
     *
     * 关掉后不再挂退到后台时的常驻通知条（前台服务与播放页的媒体控件通知两条都算），
     * 前台服务随之起不来、后台保活一起关，退到后台即暂停。默认开。决策见
     * `util/PlaybackNotificationPolicy.kt`。
     */
    const val PLAYBACK_NOTIFICATION = "playback_notification"
    /**
     * 后台播放的「活命标记」（控制台反馈 #476）。
     *
     * PlaybackService 的每秒 tick 在「服务活着且在播」时写入当前时间戳，暂停/正常收尾时清掉。
     * 进程被 ROM 掐掉时来不及清，于是下次回到播放页「有标记 + 此刻没在后台播」就近似等于
     * 「上次被系统中断」——这是启发式，不是事实记录，口径见 util/PlaybackKeepAliveGuide.kt。
     */
    const val PLAYBACK_ALIVE_MARKER = "playback_alive_marker"
    /**
     * 「电池优化/自启动」引导只弹一次的记账位（控制台反馈 #476）。
     *
     * 与 [PLAYBACK_ALIVE_MARKER] 不同，这个是**一次性**的：弹过就不再弹，免得每次打开
     * 「后台/熄屏继续播放」都糊一张指南。清空存档（重装/清数据）后会再弹一次。
     */
    const val PLAYBACK_KEEPALIVE_GUIDE_SHOWN = "playback_keepalive_guide_shown"
    /** 旧「默认横屏」开关；已被 [PLAYER_DEFAULT_ORIENTATION] 取代，仅用于迁移默认方向。 */
    const val PLAYER_AUTOLANDSCAPE = "player_autolandscape"
    const val PLAYER_FROM_LAST = "player_from_last"
    const val PLAYER_SHOW_ONLINE = "player_show_online"
    /** 旧「听视频模式」开关；已被 [PLAYER_DEFAULT_AUDIO_ONLY] 取代，仅用于迁移默认模式。 */
    const val PLAYER_AUDIO_ONLY = "player_audio_only"
    const val PLAYER_SCALE = "player_scale"
    /**
     * 缩放到上下限、手指继续往外推时是否轻震一下（反馈 #479）。默认开。
     *
     * 关掉后完全安静，只靠画面到极限就停住来判断——震动是可关的体验项，不是功能开关。
     */
    const val PLAYER_ZOOM_BOUNDARY_HINT = "player_zoom_boundary_hint"
    const val PLAYER_DOUBLEMOVE = "player_doublemove"
    const val PLAYER_DISPLAY = "player_display"
    const val PLAYER_CODEC = "player_codec"
    const val PLAYER_AUDIO = "player_audio"

    // ---- 静音播放（26.12.08）----
    // 四项都只影响「播放时的音量入口」，不改变播放内容：
    // 1) 静音方式：点「静音播放」时把哪里置零（软件增益 / 整机媒体音量）；
    // 2) 默认静音：每次进播放器都静音起播；
    // 3) 调音时暂停：打开无极调音面板时暂停视频，方便听准音量；
    // 4) 调音支持按键 / 数值微调：面板打开时音量键 ±1%、点百分比直接输入数值。
    /** 静音播放方式：[com.RobinNotBad.BiliClient.player.SilentPlayPolicy.MODE_GAIN] / MODE_SYSTEM。 */
    const val PLAYER_MUTE_MODE = "player_mute_mode"

    /** 每次进播放器都默认静音起播（详情页的「静音播放」按钮是**这一次**，与它无关）。 */
    const val PLAYER_DEFAULT_MUTE = "player_default_mute"

    /** 未连耳机且外放有声时，进播放页起播前弹窗提醒（默认关，对应反馈 #501）。 */
    const val PLAYER_SPEAKER_WARN = "player_speaker_warn"

    /** 打开无极调音面板时暂停视频，关面板自动恢复。 */
    const val PLAYER_VOLUME_PAUSE_VIDEO = "player_volume_pause_video"

    /** 调音面板打开时允许音量键 ±1% 与点百分比输入数值。 */
    const val PLAYER_VOLUME_KEY_ADJUST = "player_volume_key_adjust"

    /**
     * 声音输出三档（26.12.08，反馈 #460）：normal / bt_only / mute，取值定义在 [AudioOutputPolicy]。
     *
     * 与 [PLAYER_AUDIO] 不是一回事：那是「声音怎么解出来」（OpenSles / AudioTrack），
     * 这是「声音从哪种输出放出来」。默认 normal，脏值也回落 normal。
     */
    const val AUDIO_OUTPUT = "audio_output"
    const val PLAYER_HIGH_ENERGY = "player_high_energy"
    /**
     * 自动跳过片头/片尾。数据来源是 `view_points` 里 `type=1`（片头）/`type=2`（片尾）的区间。
     * 默认关闭：跳过是「替用户做决定」，必须由用户显式开启，且跳过后要能撤回。
     */
    const val PLAYER_SKIP_OP_ED = "player_skip_op_ed"
    /**
     * 「自动跳过片头片尾」的首次引导是否已经弹过。纯记账用，不出现在设置页。
     */
    const val PLAYER_SKIP_OP_ED_GUIDED = "player_skip_op_ed_guided"
    /**
     * 片头片尾跳过档位（26.11.06 起）：0=关、1=仅片头、2=仅片尾、3=都跳、4=询问。
     * 旧键 [PLAYER_SKIP_OP_ED] 只在迁移时读（true → 3），判据与迁移见 `player/SkipOpEdPolicy.kt`。
     */
    const val PLAYER_SKIP_OP_ED_MODE = "player_skip_op_ed_mode"
    /**
     * 老版的 SponsorBlock 总档位（0=关 … 5=自定义）。
     *
     * 26.11.14 起被逐类别三档取代，**只在迁移时读一次**（见 `player/SponsorSkipPrefs.kt` 的
     * `modes()`），之后不再写。别删这个键：留着才能让从老版本升上来的存档折算对。
     */
    const val PLAYER_SPONSOR_BLOCK_MODE = "player_sponsor_block_mode"
    /**
     * SponsorBlock 逐类别三档的键前缀，完整键是「前缀 + 类别 id」（如
     * `player_sponsor_block_skip_mode_sponsor`），值为 0=关闭、1=询问我、2=自动跳转。
     * 读写与默认值见 `player/SponsorSkipPrefs.kt`，判据见 `player/SponsorSkipPolicy.kt`。
     */
    const val PLAYER_SPONSOR_BLOCK_SKIP_MODE_PREFIX = "player_sponsor_block_skip_mode_"
    /**
     * 「老总档位已经折算成逐类别三档」的标记。没有它就说明是老存档，读一遍旧档位折算后写回。
     */
    const val PLAYER_SPONSOR_BLOCK_SKIP_MODE_MIGRATED = "player_sponsor_block_skip_mode_migrated"
    /**
     * 进度条上画不画「待会儿要跳的片段」（琥珀色/按类别配色的条子），默认 true。
     *
     * 与三档**无关**：关掉它照样按三档跳，只是不画；三档全关但这里开着，条子照画（只显示不跳）。
     */
    const val PLAYER_SPONSOR_BLOCK_MARKS_ENABLED = "player_sponsor_block_marks_enabled"
    /** 进度条上画不画「精彩时刻」的蓝色小三角，默认 true，与上一条各自独立。 */
    const val PLAYER_SPONSOR_BLOCK_MARKS_POI_ENABLED = "player_sponsor_block_marks_poi_enabled"
    /**
     * 进度条条子要标出哪些类别，完整键是「前缀 + 类别 id」，一类别一个布尔值，默认全开。
     *
     * 这是「标记」自己的类别集合，不跟 `PLAYER_SPONSOR_BLOCK_SKIP_MODE_PREFIX` 联动。
     */
    const val PLAYER_SPONSOR_BLOCK_MARK_CAT_PREFIX = "player_sponsor_block_mark_cat_"
    /**
     * SponsorBlock 自定义档的逐类别勾选键前缀，完整键是「前缀 + 类别 id」（如
     * `player_sponsor_block_cat_sponsor`），一类别一个布尔值。
     * 默认勾选 = 「推荐」档的五个类别；`poi_highlight` 永远不可勾（跳转点不是广告）。
     * 读写见 `player/SponsorSkipPrefs.kt`。
     */
    const val PLAYER_SPONSOR_BLOCK_CAT_PREFIX = "player_sponsor_block_cat_"
    /**
     * 本地「不准」忽略集的键前缀，完整键是「前缀 + cid」，值是逗号分隔的上游标注 UUID。
     * 用户在播放页按「不准」时记一条，这一条以后不再自动跳过；读写见 `player/SponsorSkipPrefs.kt`。
     */
    const val PLAYER_SPONSOR_BLOCK_IGNORE_PREFIX = "player_sponsor_block_ignore_"
    /**
     * 上面那些忽略键的 cid 索引（逗号分隔，最近使用的在最后）。只用于「清除全部」与 cid 数封顶。
     */
    const val PLAYER_SPONSOR_BLOCK_IGNORE_INDEX = "player_sponsor_block_ignore_index"
    /**
     * 空降助手节点清单的本地缓存：换行分隔的根地址（形如 https://bsb.prts.cc，不带尾部斜杠）。
     * 来源是社区目录 servers.v4.json + 内置快照的合并结果，读写见 `api/SponsorBlockServers.kt`。
     * 值是空串或缺失时回落到内置快照，所以这个键坏了也不会让功能失效。
     */
    const val PLAYER_SPONSOR_BLOCK_SERVERS_CACHE = "player_sponsor_block_servers_cache"
    /**
     * 上次**尝试**拉社区目录的时间（毫秒）。成功与失败都记，用来做 12 小时 / 30 分钟的节流判断。
     */
    const val PLAYER_SPONSOR_BLOCK_SERVERS_CHECKED_AT = "player_sponsor_block_servers_checked_at"
    /**
     * 上次**成功**更新节点清单的时间（毫秒）。只用于日志与排查，不参与节流。
     */
    const val PLAYER_SPONSOR_BLOCK_SERVERS_UPDATED_AT = "player_sponsor_block_servers_updated_at"
    /**
     * 节点健康状态的持久化（JSON，结构见 `api/SponsorBlockRouter.kt` 的 exportState）。
     * 跨进程保留「哪台在退避、退避到什么时候」，冷启动时不必先撞一次死节点。
     * 解析失败会被当成空状态，不会阻断查询。
     */
    const val PLAYER_SPONSOR_BLOCK_ROUTER_STATE = "player_sponsor_block_router_state"
    /**
     * 长按后上下划切换上一条/下一条视频，默认开。判据见 `player/LongPressSwitchPolicy.kt`。
     */
    const val PLAYER_LONGPRESS_SWITCH = "player_longpress_switch"
    /**
     * 长按倍速提示的尺寸百分比（80/100/120/150），默认 100。
     */
    const val PLAYER_LONGPRESS_HINT_SCALE = "player_longpress_hint_scale"
    /**
     * 自己发的弹幕加边框（按登录 mid 的 CRC32 比对，只比自己的 hash），默认开。
     */
    const val PLAYER_DANMAKU_SELF_BORDER = "player_danmaku_self_border"

    // ---- 发彩色弹幕（26.12.12，参考 PiliPlus 的发送配色）----
    /**
     * 上次发弹幕选的颜色（十进制 RGB888，默认白色 16777215）。
     *
     * 只影响**视频弹幕**发送：直播弹幕的颜色必须落在该直播间允许的配色表里
     * （见 `LiveDanmakuApi.getSendColors`），不走这个键。
     * 取值与钳制在 `player/DanmakuSendColorPolicy`。
     */
    const val PLAYER_DANMAKU_SEND_COLOR = "player_danmaku_send_color"

    /** 上次发弹幕是否选了「渐变彩色」（`colorful=60001`，需要大会员），默认 false。 */
    const val PLAYER_DANMAKU_SEND_COLORFUL = "player_danmaku_send_colorful"
    const val PLAYER_DANMAKU_ALLOW_OVERLAP = "player_danmaku_allowoverlap"
    const val PLAYER_DANMAKU_MERGE_DUPLICATE = "player_danmaku_mergeduplicate"
    const val PLAYER_DANMAKU_FORCE_R2L = "player_danmaku_forceR2L"
    const val PLAYER_DANMAKU_SHOW_SENDER = "player_danmaku_showsender"
    const val PLAYER_DANMAKU_MAXLINE = "player_danmaku_maxline"
    const val PLAYER_DANMAKU_SIZE = "player_danmaku_size"
    const val PLAYER_DANMAKU_TRANSPARENCY = "player_danmaku_transparency"
    const val PLAYER_DANMAKU_SPEED = "player_danmaku_speed"
    /**
     * 短视频弹幕单独配置（26.11.14）：短视频页默认不再沿用长视频那套弹幕档位。
     *
     * 手表屏 400~466px，而上面的默认档是「15 行 + 允许重叠」，短视频偏偏又是弹幕极密的场景
     * （用户反馈原话「鬼畜弹幕」）。这里给短视频一份独立存档，默认值取更保守的 6 行 / 不重叠。
     * **它不覆盖也不改动长视频那几项**：开关关掉时短视频照旧走 [PLAYER_DANMAKU_MAXLINE] /
     * [PLAYER_DANMAKU_ALLOW_OVERLAP]，读档与取值都在 `player/ShortVideoDanmakuPolicy.kt`。
     */
    const val SHORTVIDEO_DANMAKU_SEPARATE = "shortvideo_danmaku_separate"
    const val SHORTVIDEO_DANMAKU_MAXLINE = "shortvideo_danmaku_maxline"
    const val SHORTVIDEO_DANMAKU_ALLOW_OVERLAP = "shortvideo_danmaku_allowoverlap"
    /**
     * 短视频音量键改调**系统媒体音量**（反馈 #191，默认关＝保持现在的 App 内增益）。
     *
     * 关着的时候音量键调的是 ijk 软件增益（0~100%，1% 一档，不影响其它应用）；
     * 打开后改成调手表的系统媒体音量，退出本 App 后音量变化对其它应用同样有效。
     * 两种模式的步进/百分比换算都在 `player/PlayerVolumePolicy`，读取点见
     * `activity/video/ShortVideoPlayerActivity` 的 changeVolume（每次按下现读，改完即生效）。
     */
    const val SHORTVIDEO_SYSTEM_VOLUME = "shortvideo_system_volume"
    /**
     * 短视频信息流的数据来源（控制台反馈 #344，默认推荐页视频）。
     *
     * 存的是 [com.RobinNotBad.BiliClient.util.shortvideo.ShortVideoSourcePolicy] 的存档值
     * （recommend_page / story），读取与默认值都收在那个纯函数对象里；
     * 登记在这里只为「设置键集中一处」，别在业务类里另起同义键名。
     */
    const val SHORT_VIDEO_SOURCE = "short_video_source"
    /**
     * 弹幕磁盘缓存上限（list_choose 存字符串，单位 MB）。
     *
     * 读写都在 util/DanmakuDiskCache，登记在这里只为「设置键集中一处」，
     * 别在业务类里另起同义键名。
     */
    const val PLAYER_DANMAKU_CACHE_MAX_MB = "player_danmaku_cache_max_mb"
    /**
     * 弹幕屏蔽词（G01，26.11.13）：一段自由文本，逗号/顿号/分号/空白分隔，命中的弹幕不显示。
     *
     * 解析与判定在 player/DanmakuBlockWordPolicy，登记在这里只为「设置键集中一处」。
     */
    const val PLAYER_DANMAKU_BLOCK_WORDS = "player_danmaku_block_words"
    /**
     * 弹幕云屏蔽总开关（26.12.12，参考 PiliPlus 的 `danmakuFilter` 与 `danmakuWeight`）。
     *
     * 关掉时既不读规则、也不按智能等级过滤；规则列表本身仍缓存在下面那个键里。
     * 解析与判定在 player/DanmakuCloudFilterPolicy，登记在这里只为「设置键集中一处」。
     */
    const val PLAYER_DANMAKU_CLOUD_FILTER_ENABLED = "player_danmaku_cloud_filter_enabled"
    /**
     * 账号云屏蔽规则的本地缓存：一段 JSON 数组，元素结构与服务端
     * `/x/dm/filter/user` 的 `data.rule` 完全一致（`{id,type,filter}`）。
     *
     * 存原样 JSON 而不是拆成三份字符串列表：规则管理页要按 id 删除、要显示原串，
     * 服务端也可能新增字段——保留原始结构最省事，也最不容易与接口漂移。
     */
    const val PLAYER_DANMAKU_CLOUD_FILTER_RULES = "player_danmaku_cloud_filter_rules"
    /**
     * 智能云屏蔽等级（0~10，0 = 关闭）：弹幕自带 weight 低于该值的就不显示。
     *
     * 与 PiliPlus 的 `danmakuWeight` 同一个含义、同一个默认值（0）。
     */
    const val PLAYER_DANMAKU_CLOUD_FILTER_WEIGHT = "player_danmaku_cloud_filter_weight"
    const val PLAYER_SUBTITLE_AUTOSHOW = "player_subtitle_autoshow"
    const val PLAYER_SUBTITLE_AI_ALLOWED = "player_subtitle_ai_allowed"
    const val PLAYER_SUBTITLE_DELTA = "player_subtitle_delta"
    const val PLAYER_SUBTITLE_SIZE = "player_subtitle_size"
    /**
     * 「字幕字号大小」的默认值（sp）。
     *
     * 与 `res/layout/activity_player.xml` 的 `android:textSize="11sp"` 是同一个数，
     * 也必须是同一个数：设置页只负责覆盖，未设置时播放器直接用布局里的字号。
     * 改这里就顺手改布局（XML 里读不到 Kotlin 常量，只能两处一起看）。
     */
    const val PLAYER_SUBTITLE_SIZE_DEFAULT = 11
    /**
     * 旧的「显示××按钮」开关，26.11.06 起**已停用**。
     *
     * 按钮显不显示改由「播放界面布局」（[PLAYER_UI_LAYOUT]）决定：放没放进槽位就是开关本身。
     * 这几个键只为「不误删用户存档」而留着（不读、不写、不迁移），不要再接线到新代码。
     */
    const val PLAYER_UI_SHOW_ROTATE_BTN = "player_ui_showRotateBtn"
    const val PLAYER_UI_SHOW_DANMAKU_BTN = "player_ui_showDanmakuBtn"
    const val PLAYER_UI_SHOW_QUALITY_BTN = "player_ui_showQualityBtn"
    const val PLAYER_UI_SHOW_PAGE_BTN = "player_ui_showPageBtn"
    /** 已停用，见上面 [PLAYER_UI_SHOW_ROTATE_BTN] 的说明。 */
    const val PLAYER_UI_SHOW_LOCK_BTN = "player_ui_showLockBtn"

    /** 播放界面按钮的自定义布局（分隔符串，格式见 `player/PlayerUiLayout.kt`）。 */
    const val PLAYER_UI_LAYOUT = "player_ui_layout"

    /**
     * 播放页顶部那一条（标题 / 电量 / 时钟）的显示开关。
     *
     * 26.11.06 新加：此前标题栏是**一直显示**、没有开关可调，所以假播放器点「标题栏」时
     * 没有设置可弹——现在补上这三项，播放页读它们（默认全开，行为与以前一致）。
     */
    const val PLAYER_UI_SHOW_TITLE = "player_ui_show_title"
    const val PLAYER_UI_SHOW_BATTERY = "player_ui_show_battery"
    const val PLAYER_UI_SHOW_CLOCK = "player_ui_show_clock"
    /**
     * 顶栏电量改用**百分比数字**显示（默认关 = 仍画电池图标）。
     *
     * 开了之后电池图标整个让位给「86%」这样的文字：充电时变绿并带闪电标记、低电变红，
     * 配色与文本口径在纯函数 `player/BatteryDisplayPolicy.kt`。
     */
    const val PLAYER_UI_BATTERY_PERCENT = "player_ui_battery_percent"
    const val PLAYER_INTERACTION_CHOICE_SIZE = "player_interaction_choice_size"
    /**
     * 「互动选项字体大小」的默认值（sp）。
     *
     * 与 `res/layout/cell_interaction_choice.xml` 的 `android:textSize="17sp"` 是同一个数，
     * 也必须是同一个数：设置页只负责覆盖，未设置时播放器直接用布局里的字号。
     * 改这里就顺手改布局（XML 里读不到 Kotlin 常量，只能两处一起看）。
     */
    const val PLAYER_INTERACTION_CHOICE_SIZE_DEFAULT = 17f

    // ==================== 播放默认值（开播时自动应用，解析逻辑见 player/PlayerDefaults.kt） ====================
    // 设置页「播放默认值」分组；每项存「模式」，「沿用上次」时再读对应的 PLAYER_LAST_* 记录。
    /** 三态模式取值：开。 */
    const val PLAYER_DEFAULT_MODE_ON = "on"
    /** 三态模式取值：关。 */
    const val PLAYER_DEFAULT_MODE_OFF = "off"
    /** 三态模式取值：沿用上次。 */
    const val PLAYER_DEFAULT_MODE_LAST = "last"

    /**
     * 「合集：循环播放 / 自动连播」的取值：跟随单视频那一项（反馈 #417）。
     *
     * 这两项的默认值，于是没动过它们的用户，合集行为与只有一个全局默认时完全一致。
     */
    const val PLAYER_DEFAULT_MODE_FOLLOW = "follow"

    const val PLAYER_DEFAULT_DANMAKU = "player_default_danmaku"
    const val PLAYER_DEFAULT_AUDIO_ONLY = "player_default_audio_only"
    const val PLAYER_DEFAULT_LOOP = "player_default_loop"
    const val PLAYER_DEFAULT_AUTONEXT = "player_default_autonext"
    /**
     * 反馈 #417：「合集：循环播放」/「合集：自动连播」两项的模式，只对虚拟合集
     * （收藏夹、缓存文件夹）生效；没设或选了 [PLAYER_DEFAULT_MODE_FOLLOW] 就跟随上面两项。
     */
    const val PLAYER_DEFAULT_LOOP_LIST = "player_default_loop_list"
    const val PLAYER_DEFAULT_AUTONEXT_LIST = "player_default_autonext_list"
    /** 倍速：存 "0.5"~"3.0"、[PLAYER_DEFAULT_MODE_LAST] 或 [PLAYER_DEFAULT_SPEED_CUSTOM_VALUE]。 */
    const val PLAYER_DEFAULT_SPEED = "player_default_speed"
    /** 「播放默认值 → 倍速」选了「自定义…」时的标记值（反馈 #287）。 */
    const val PLAYER_DEFAULT_SPEED_CUSTOM_VALUE = "custom"
    /** 自定义默认倍速的数值（float，0.25~4.0），只在上面的标记为 custom 时生效。 */
    const val PLAYER_DEFAULT_SPEED_CUSTOM = "player_default_speed_custom"
    const val PLAYER_DEFAULT_SUBTITLE = "player_default_subtitle"
    const val PLAYER_DEFAULT_ORIENTATION = "player_default_orientation"

    /** 字幕默认值：开播自动选中文（优先人工，其次 AI）。 */
    const val PLAYER_DEFAULT_SUBTITLE_ZH = "zh"
    /** 字幕默认值：自行选择（是否弹选择框交给 [PLAYER_SUBTITLE_AUTOSHOW]）。 */
    const val PLAYER_DEFAULT_SUBTITLE_MANUAL = "manual"
    /** 字幕默认值：关闭（开播不加载字幕、不弹框，仍可点字幕按钮手动开）。 */
    const val PLAYER_DEFAULT_SUBTITLE_OFF = "off"

    /** 屏幕方向：总是横屏。 */
    const val PLAYER_DEFAULT_ORIENTATION_LANDSCAPE = "landscape"
    /** 屏幕方向：总是竖屏。 */
    const val PLAYER_DEFAULT_ORIENTATION_PORTRAIT = "portrait"
    /** 屏幕方向：按视频分辨率（宽>高则横屏）。 */
    const val PLAYER_DEFAULT_ORIENTATION_AUTO = "auto"

    // ---- 「沿用上次」的记录位：播放中实际用过的值，跨重启保存 ----
    /** 上一次弹幕的实际可见状态；沿用既有键（播放中切换弹幕时写入）。 */
    const val PLAYER_LAST_DANMAKU = "pref_switch_danmaku"
    const val PLAYER_LAST_AUDIO_ONLY = "player_last_audio_only"
    const val PLAYER_LAST_LOOP = "player_last_loop"
    const val PLAYER_LAST_AUTONEXT = "player_last_autonext"
    /**
     * 「列表场景」（收藏夹虚拟合集 / 缓存文件夹虚拟合集）单独记的循环值，反馈 #417。
     *
     * 有这份值就优先用它；没写过时（SharedPreferencesUtil.contains 为 false）回落到
     * PLAYER_LAST_LOOP，于是从没在列表里切过循环的老用户，升级后列表播放的初值不变。
     */
    const val PLAYER_LAST_LOOP_LIST = "player_last_loop_list"

    /** 同 PLAYER_LAST_LOOP_LIST，管的是自动连播。 */
    const val PLAYER_LAST_AUTONEXT_LIST = "player_last_autonext_list"
    const val PLAYER_LAST_SPEED = "player_last_speed"

    // ==================== 自建终端服务（反馈 / 遥测 / 崩溃报告 / 公告） ====================
    /**
     * 匿名使用统计开关。默认开，**默认值与读取落点只在 [TerminalReportPrefs] 定义一次**，
     * 不要在别处写死 `true`。
     *
     * 上报内容只有随机 install_id + 版本号 + 机型/系统版本，不带任何账号信息，
     * 也绝不携带 Cookie；用途仅为统计唯一安装数与日活。
     */
    const val TELEMETRY_ENABLE = "terminal_telemetry_enable"

    /** 匿名安装标识：首次启动生成的随机 UUID，与 B 站账号完全无关，卸载重装即换新。 */
    const val TELEMETRY_INSTALL_ID = "terminal_install_id"

    /** 最近一次上报成功的日期（yyyy-MM-dd，UTC+8），用于「一天一次」。 */
    const val TELEMETRY_LAST_REPORT_DAY = "terminal_telemetry_last_day"

    /**
     * 设备级去重键：`sha256(ANDROID_ID + 固定盐)` 的截断值，见 `TerminalApi.getDeviceKey()`。
     *
     * 用途**只有**一个：让同一台手机同时装「普通版 + 共存版」时被算作**一台设备**，
     * 而不是两台。两个 flavor 用同一个签名，系统给的 ANDROID_ID 相同，所以哈希也相同。
     *
     * 原始 ANDROID_ID **绝不上报、也不落盘**，这里只存哈希。
     * 恢复出厂设置或切换系统用户会得到新值，此时视为一台新设备（可接受）。
     */
    const val TELEMETRY_DEVICE_KEY = "terminal_device_key"

    /**
     * 客户端公告已读到的最大 id（唯一游标）：本项目公告与上游逐条审核透传的公告共用。
     * id 是服务端自增 id + 10 亿偏移；上游 `api.biliterminal.cn` 的 `app_announcement_last`
     * 客户端已不再使用（26.10.23 起不再直连上游公告接口）。
     */
    const val TERMINAL_ANNOUNCEMENT_LAST = "terminal_announcement_last"

    /**
     * 崩溃后是否自动上传错误报告。默认开（默认值见 [TerminalReportPrefs]）；关掉后崩溃页仍保留手动上传按钮。
     */
    const val CRASH_REPORT_AUTO = "terminal_crash_report_auto"

    /**
     * 反馈/崩溃报告是否附带 B 站 UID。
     *
     * **默认关**：用户可见文案里承诺「不收集账号信息」，所以 UID 必须由用户
     * 在反馈页显式勾选后才附带（价值是开发者能查这个账号的具体问题，
     * 代价是把匿名反馈变成实名反馈，选择权交给用户）。
     */
    const val FEEDBACK_ATTACH_MID = "terminal_feedback_attach_mid"

    /**
     * 用户已**同意**的隐私说明版本号（0 = 从未同意）。
     *
     * 与 [PRIVACY_PROMPTED_VERSION] 分开存是刻意的：「同意」决定能不能上报，
     * 「问过没有」决定还要不要弹窗——「不同意」同样是一次回答，不该每次启动都再问一遍。
     * 判据统一走 `TerminalApi.hasPrivacyConsent()` / `needsPrivacyConsent()`，别在别处读这个键。
     */
    const val PRIVACY_CONSENT_VERSION = "terminal_privacy_consent_version"

    /** 用户已就哪个版本的隐私说明表过态（同意或不同意都算）。 */
    const val PRIVACY_PROMPTED_VERSION = "terminal_privacy_prompted_version"

    /**
     * 静默下载更新（26.11.16 新增）。**默认关**。
     *
     * 打开后启动检查发现新版本时不弹更新页，而是在 Wi-Fi 下后台把安装包下完，
     * 下完再弹一次「新版本已下载」提示，用户点「立即安装」才交给系统安装器。
     * 移动网络下不做静默（见 `BiliTerminal.trySilentUpdateDownload`）：
     * 用户没同意过的事情里，最不该替人决定的就是「用你的流量下 8MB」。
     */
    const val SILENT_UPDATE_DOWNLOAD = "terminal_silent_update_download"

    // ==================== 调试 ====================
    const val DEV_LOGV = "dev_logv"
    const val DEV_LOGD = "dev_logd"
    const val DEV_LOGI = "dev_logi"
    const val DEV_JSONERR_DETAILED = "dev_jsonerr_detailed"
    const val DEV_RECYCLERERR_DETAILED = "dev_recyclererr_detailed"

    /**
     * Agent 测试模式总开关（26.10.14）。
     *
     * 给 AI agent / 自动化脚本用的一键开关：打开后一次性把「测试期间该关的干扰关掉、该开的观测打开」——
     * 日志与 HTTP trace 全量打开并落盘、跳过 UETool 悬浮窗的权限跳转与界面遮挡。
     * 它**只在 Debug 构建下生效**（见 `BiliTerminal.applyLogSwitches`），Release 包读到 true 也会被忽略。
     *
     * 默认 false：不改变任何既有用户的行为。
     */
    const val DEV_AGENT_MODE = "dev_agent_mode"

    /** 切换后台且开启后台播放时自动转为纯音频（省电，回前台恢复画面），默认 false。 */
    const val PLAYER_BG_AUTO_AUDIO = "player_bg_auto_audio"

    /** 弹幕刷新帧率模式（auto / 60 / 30 / 24），见 `player/DanmakuRenderPolicy`。 */
    const val PLAYER_DANMAKU_FPS = "player_danmaku_fps"

    /**
     * 省电模式总开关（默认 false，与高性能模式互斥）。
     * 开启后会关闭跑马灯与灵动岛动效、压低弹幕帧率/行数与播放缓冲。
     */
    const val POWER_SAVE_MODE = "power_save_mode"

    /** Agent 模式下是否把日志与 HTTP trace 落盘（默认开）。落盘位置见 `Logu.getLogDir()`。 */
    const val DEV_LOG_FILE = "dev_log_file"

    // ==================== 听歌模式（独立音频服务） ====================
    /** 是否开启听歌智能预缓存（自动预取下一首并缓存已听音频），默认 true。 */
    const val AUDIO_PREFETCH_ENABLE = "audio_prefetch_enable"

    /** 听歌预缓存磁盘上限（字符串 MB，list_choose 用："40"/"80"/"160"/"300"，默认 "80"）。 */
    const val AUDIO_PREFETCH_MAX_MB = "audio_prefetch_max_mb"

    /** 是否启用网易云歌词兜底（仅当无 B 站 CC/AI 字幕时走 HTTPS 查询第三方歌词），默认 false。 */
    const val AUDIO_LYRIC_NETEASE = "audio_lyric_netease_enable"

    /** 是否按收藏夹/缓存夹/合集独立记住听歌断点续播，默认 true。 */
    const val AUDIO_RESUME_ENABLE = "audio_resume_enable"

    /** 听歌模式上次使用的队列播放模式（sequential/reverse/shuffle/repeat_one）。 */
    const val AUDIO_PLAY_MODE = "audio_play_mode"

    /** 听歌模式上次使用的播放倍速（float，默认 1.0f）。 */
    const val AUDIO_PLAY_SPEED = "audio_play_speed"

    /** 听歌模式音效均衡器预设（original / bass_boost / vocal_clear / night_soft）。 */
    const val AUDIO_EQ_PRESET = "audio_eq_preset"

    /** 听歌页是否允许表冠滚动落给系统去调音量（关闭后听歌页自己吃掉表冠事件），默认 true。 */
    const val AUDIO_CROWN_VOLUME = "audio_crown_volume"
}
