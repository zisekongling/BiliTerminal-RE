# 公开设置逐项对账表

2026-12-18 · 配合 [手表端设置整理方案](2026-12-18-settings-reorganization.md) 使用。基于主仓库 `D:/Users/ASUS/Desktop/DEVELOP/ReBiliClient` 当前工作区源码静态核对，**本次只做对账文档，不改任何业务代码、存档键或默认值**。

可选私有功能经 `OptionalFeatures` 门面条件挂载，其逐项去向表仅在私有仓库维护，不在本文展开任何私有实现细节。

## 0. 源码现状与迁移落差

核对源码后确认，主仓库已落地部分整理基建，但分组渲染仍处于过渡态：

- **已落地基建**
  - `SettingMainActivity.kt`：顶部搜索、缓存/刷新索引、`watch` 入口、`SettingsPlugins.managementOrNull()` 条件挂载。
  - `SettingsIndex.kt`：统一使用 `targetId`、`path`、`legacyGroup`、`highlightId`，支持精确优先排序、按目标去重、旧分组去向列表与点击前重校验（`openCurrent`）。
  - `SettingChooseResult.kt`：改为按 `SettingTargets.choice` 标识与候选值校验后回写，避免重排/折叠/失效导致串写。
  - `PlayerSettingsPlan.kt` + `PlayerSettingsCatalog.kt` + `SettingTerminalPlayerActivity.kt`：8 个任务子页、12 个折叠区、前置依赖跳转、老高亮兼容。
  - `SettingQualityActivity.kt`：支持按 `quality_key` 直达默认 / Wi-Fi / 移动网络选择模式。
  - `NonPlayerSettings.kt`：集中定义了从旧「通用偏好」「高级与实验」「反馈与统计」移出的 46 行与 11 个新分组 ID。
- **尚未接通或仍并存的落差**
  - `SettingGroupActivity.buildContent()` 尚未接入 `NonPlayerSettings` 里的 11 个分组 ID（`watch`、`watch_back`、`watch_long`、`watch_perf`、`watch_input`、`browse_search`、`browse_recommend`、`browse_favorites`、`browse_follow`、`browse_images`、`updates`），当前点这些分组或搜索落点会落空。
  - 旧分组代码仍保留在 `SettingGroupActivity.kt`（`buildContentGroup`、`buildLabGroup`、`buildFeedbackGroup`、`buildAboutGroup`）和 `SettingPrefActivity.kt`，尚未切换到单一数据来源并清理重复入口。
  - `SettingGroupActivity.buildContentGroup()` 仍指向旧 `SettingPrefActivity`、`SettingSearchActivity`、`SettingInfoActivity`、`SettingRepliesActivity`，未展开到 `browse_*` 新分组入口。
  - `SettingPrefActivity.kt`、`SettingInfoActivity.kt`、`SettingRepliesActivity.kt`、`SettingSearchActivity.kt` 尚未统一接入 `SettingTargets.HIGHLIGHT_ID` 与新 `targetId` 跳转（当前仍依赖 `highlight` 中文标题）。
  - `AppearanceTree` 中的字号 `font_size_scale` 当前仍在 `GROUP_LAYOUT`，而 `SettingsIndex.appearanceEntries()` 已按 `visibleNodesOf(GROUP_UI)` 尝试放在外观首页——两处需对齐。

## 1. 首页入口与旧分组兼容

| 顺序 | 目标标识 | 首页标题 / 入口 | 分组 ID / 目标页 | 显示条件 | 说明 |
| --- | --- | --- | --- | --- | --- |
| 1 | `host.player` | 播放与弹幕 | `SettingTerminalPlayerActivity` | 常驻 | 8 个任务子页 |
| 2 | `host.group.ui` | 外观与字体 | `ui` | 常驻 | `AppearanceTree` 驱动 |
| 3 | `host.group.content` | 菜单与浏览 | `content` | 常驻 | 过渡期仍指向旧子页 |
| 4 | `host.group.watch` | 手表操作 | `watch` | 常驻 | `SettingGroupActivity` 待接入 |
| 5 | `host.group.download` | 下载与存储 | `download` | 常驻 | 含缓存、目录、清理、权限 |
| 6 | `host.group.notify` | 消息与通知 | `notify` | 常驻 | 通知栏开关 + 应用内红点/私信行为 |
| 7 | `host.group.account` | 账号与登录 | `account` | 常驻 | 登录、切换、审计、大会员经验 |
| 8 | `host.group.disguise` | 伪装与隐私 | `disguise` | 常驻 | 伪装 + 隐私模式 + 上报开关 |
| 按条件 | `optional.bangumi` / `optional.migration` | 可选直达分组 | 由 `OptionalFeatures` 提供 | 对应能力可用时 | 公开构建不显示 |
| 按条件 | `host.plugins.management` | 插件管理 | `SettingsPlugins.managementOrNull()` | 可导入或存在可管理对象时 | 无占位卡片 |
| 9 | `host.page.feedback_form` | 反馈与建议 | `FeedbackActivity` | 常驻 | 含「我的反馈」未读角标 |
| 10 | `host.group.about` | 关于与帮助 | `about` | 常驻 | 更新、公告、教程、关于 |
| 调试 | `host.group.dev` | 开发者工具 | `dev` | `BuildConfig.DEBUG` / `isDebugBuild()` | 仅调试包末尾出现 |
| 旧入口 | `host.legacy.pref` | 通用偏好 | `SettingPrefActivity` | 仅搜索 / 旧链接 | 目标为旧分组去向列表 |
| 旧入口 | `host.legacy.lab` | 高级与实验 | `lab` | 仅搜索 / 旧链接 | 同上 |
| 旧入口 | `host.legacy.feedback` | 反馈与统计 | `feedback` | 仅搜索 / 旧链接 | 同上 |

## 2. 播放与弹幕（`SettingTerminalPlayerActivity`）

来源：`PlayerSettingsPlan.kt`、`PlayerSettingsCatalog.kt`、`PlayerSettingsGroups.kt`。下列 `targetId` 均以 `host.player.` 为前缀，折叠区 ID 为 `host.player.fold.<FOLD>`。

### 2.1 播放画质（`quality`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 | 显示 / 依赖 |
| --- | --- | --- | --- | --- | --- |
| `quality.default` | `play_qn` | Int（直达页） | `NetworkPlaybackQuality.DEFAULT_QN` | `SettingQualityActivity.open(ctx, PLAY_QN)` | 档位受 `QualityAccessPolicy` 过滤 |
| `quality.wifi` | `play_qn_wifi` | Int（直达页） | `-1`（跟随默认） | `SettingQualityActivity.open(ctx, PLAY_QN_WIFI)` | 同上 |
| `quality.mobile` | `play_qn_mobile` | Int（直达页） | `-1`（跟随默认） | `SettingQualityActivity.open(ctx, PLAY_QN_MOBILE)` | 同上 |
| `quality.dash` | `DashSettings.KEY_ENABLED` | Boolean | 云端默认（`true`） | 仅读用户选择，熔断单独说明 | 折叠区 `DASH` |
| `quality.cloud` | `@dashNote`（本地标记） | Note | 无 | 只读说明（普通 / 熔断） | 折叠区 `DASH` |
| `quality.threshold` | `DashSettings.KEY_THRESHOLD_QN` | Int（`list_choose`） | `DASH_MIN_QN`（`80`） | 写 Int（`80`/`116`/`120`） | 折叠区 `DASH` |
| `quality.hevc` | `DashSettings.KEY_PREFER_HEVC` | Boolean | 云端默认（`false`） | 本机显式优先 | 折叠区 `DASH` |
| `quality.race` | `DashSettings.KEY_CDN_RACE` | Boolean | 云端默认（`true`） | 本机显式优先 | 折叠区 `DASH` |
| `quality.bandwidth` | `DashSettings.KEY_SWITCH_KBPS` | Int（`input_int`） | 云端默认（`200`） | 合法整数才写盘 | 折叠区 `DASH` |
| `quality.timeout` | `DashSettings.KEY_BLACKLIST_SEC` | Int（`input_int`） | 云端默认（`300`） | 合法整数才写盘 | 折叠区 `DASH` |
| `quality.preload` | ~~`DashSettings.KEY_PRELOAD`~~（26.12.29 已移除） | Boolean | 云端默认（`true`） | 本机显式优先 | 已随 `DashPreloadTrigger` 清理 |
| `quality.delay` | ~~`DashSettings.KEY_PRELOAD_DELAY_MS`~~（26.12.29 已移除） | Int（`input_int`） | 云端默认（`300`） | 合法整数才写盘 | 已随 `DashPreloadTrigger` 清理 |
| `quality.size` | ~~`DashSettings.KEY_PRELOAD_CHUNK_KB`~~（26.12.29 已移除） | Int（`input_int`） | 云端默认（`256`） | 合法整数才写盘 | 已随 `DashPreloadTrigger` 清理 |

### 2.2 声音与后台（`sound`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 | 显示 / 依赖 |
| --- | --- | --- | --- | --- | --- |
| `sound.background` | `player_background` | Boolean | `false` | 开启时触发 `PlaybackKeepAliveGuide.onBackgroundPlaybackEnabled` | 通知条关闭时显示阻塞提示并定位 `notification` |
| `sound.notification` | `playback_notification` | Boolean | `true` | 无 | 附系统通知权限说明 |
| `sound.backgroundAudio` | `player_bg_auto_audio` | Boolean | `false` | 无 | 依赖 `player_background` 且 `playback_notification`（`lab` 迁入） |
| `sound.media` | `PLAYER_MEDIA_SESSION_ENABLE` | Boolean | `false` | 无 | 来自 `lab` |
| `sound.output` | `audio_output` | String（`list_choose`） | `normal` | `normal`/`bt_only`/`mute` | 立即生效 |
| `sound.mute` | `player_default_mute` | Boolean | `false` | 无 | 开播前合并判定 |
| `sound.method` | `player_mute_mode` | String（`list_choose`） | `SilentPlayPolicy.DEFAULT_MODE` | `gain`/`system` | 无 |
| `sound.speaker` | `player_speaker_warn` | Boolean | `false` | 无 | 无 |
| `sound.pause` | `player_volume_pause_video` | Boolean | `true` | 无 | 折叠区 `VOLUME` |
| `sound.adjust` | `player_volume_key_adjust` | Boolean | `true` | 无 | 折叠区 `VOLUME` |
| `sound.shortVolume` | `shortvideo_system_volume` | Boolean | `false` | 无 | 折叠区 `VOLUME` |
| `sound.resume` | `audio_resume_enable` | Boolean | `true` | 无 | 折叠区 `LISTEN` |
| `sound.audioNotification` | `audio_notification` | Boolean | `true` | 无 | 折叠区 `LISTEN` |
| `sound.crown` | `audio_crown_volume` | Boolean | `true` | 无 | 折叠区 `LISTEN` |
| `sound.prefetch` | `audio_prefetch_enable` | Boolean | `true` | 无 | 折叠区 `LISTEN` |
| `sound.prefetchLimit` | `audio_prefetch_max_mb` | String（`list_choose`） | `AudioPrefetchCachePolicy.DEFAULT_MAX_MB` | 存 MB 字符串 | 折叠区 `LISTEN`，依赖 `audio_prefetch_enable` |
| `sound.clear` | `audio_prefetch_clear_btn`（本地） | Nav | 无 | `AudioPrefetchManager.clearAllCache` | 折叠区 `LISTEN`，仅打开页时算占用 |

注：听歌组末尾可由 `OptionalFeatures.audioLyricSettingsSections` 追加行，公开构建为空。

### 2.3 弹幕（`danmaku`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 | 显示 / 依赖 |
| --- | --- | --- | --- | --- | --- |
| `danmaku.default` | `player_default_danmaku` | String（`list_choose`） | `last` | `on`/`off`/`last` | 改标题为「默认弹幕」 |
| `danmaku.size` | `player_danmaku_size` | Float（`input_float`） | `0.7` | 无 | 搜索「字号」可命中 |
| `danmaku.lines` | `player_danmaku_maxline` | Int（`input_int`） | `15` | 无 | 无 |
| `danmaku.opacity` | `player_danmaku_transparency` | Float（`input_float`） | `0.5` | 无 | 无 |
| `danmaku.duration` | `player_danmaku_speed` | Float（`input_float`） | `1.0` | 无 | 别名含旧名「弹幕速度」 |
| `danmaku.words` | `player_danmaku_block_words` | String（`input_string`） | `""` | 无 | 下次加载生效 |
| `danmaku.overlap` | `player_danmaku_allowoverlap` | Boolean | `true` | 无 | 折叠区 `FILTER` |
| `danmaku.merge` | `player_danmaku_mergeduplicate` | Boolean | `false` | 无 | 折叠区 `FILTER` |
| `danmaku.scroll` | `player_danmaku_forceR2L` | Boolean | `false` | 无 | 折叠区 `FILTER` |
| `danmaku.sender` | `player_danmaku_showsender` | Boolean | `true` | 无 | 折叠区 `FILTER` |
| `danmaku.border` | `player_danmaku_self_border` | Boolean | `true` | 无 | 折叠区 `FILTER` |
| `danmaku.separate` | `shortvideo_danmaku_separate` | Boolean | `true` | 无 | 折叠区 `SCENE` |
| `danmaku.shortLines` | `shortvideo_danmaku_maxline` | Int（`input_int`） | `ShortVideoDanmakuPolicy.DEFAULT_MAX_LINES` | 无 | 折叠区 `SCENE`，依赖 `shortvideo_danmaku_separate` |
| `danmaku.shortOverlap` | `shortvideo_danmaku_allowoverlap` | Boolean | `ShortVideoDanmakuPolicy.DEFAULT_ALLOW_OVERLAP` | 无 | 折叠区 `SCENE`，依赖 `shortvideo_danmaku_separate` |
| `danmaku.live` | `LiveDanmakuFactorPolicy.KEY` | String（`list_choose`） | `LiveDanmakuFactorPolicy.DEFAULT` | 无 | 折叠区 `SCENE` |
| `danmaku.protect` | `DanmakuLoadPolicy.KEY_PROTECT` | Boolean | `DanmakuLoadPolicy.DEFAULT_PROTECT` | 无 | 折叠区 `LOAD` |
| `danmaku.fps` | `player_danmaku_fps` | String（`list_choose`） | `auto` | `auto`/`60`/`30`/`24` | 折叠区 `LOAD` |
| `danmaku.cache` | `DanmakuDiskCache.KEY_MAX_MB` | String（`list_choose`） | `DanmakuDiskCache.DEFAULT_MAX_MB` | 存 MB 字符串 | 折叠区 `LOAD` |
| `danmaku.source` | `NEW_DANMAKU_API` | Boolean | `true` | 无 | 折叠区 `LOAD`（来自 `lab`） |

注：弹幕组末尾可由 `OptionalFeatures.danmakuExtraSettingsRows` 追加行，公开构建为空。

### 2.4 字幕（`subtitle`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 | 显示 / 依赖 |
| --- | --- | --- | --- | --- | --- |
| `subtitle.default` | `player_default_subtitle` | String（`list_choose`） | `manual` | `zh`/`manual`/`off` | 无 |
| `subtitle.prompt` | `player_subtitle_autoshow` | Boolean | `true` | 无 | 依赖 `player_default_subtitle == manual` |
| `subtitle.size` | `player_subtitle_size` | Int（`input_int`） | `11` | 无 | 搜索「字号」可命中 |
| `subtitle.ai` | `player_subtitle_ai_allowed` | Boolean | `false` | 无 | 无 |
| `subtitle.delay` | `player_subtitle_delta` | Float（`input_float`） | `0.3` | 无 | 无 |

### 2.5 播放习惯（`habits`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 | 显示 / 依赖 |
| --- | --- | --- | --- | --- | --- |
| `habits.speed` | `player_default_speed` | String（`list_choose`） | `"1.0"` | `0.5`..`3.0` / `last` / `custom` | 无 |
| `habits.custom` | `player_default_speed_custom` | Float（`input_float`） | `"1.0"` | 无 | 依赖 `player_default_speed == custom` |
| `habits.next` | `player_default_autonext` | String（`list_choose`） | `off` | `on`/`off`/`last` | 无 |
| `habits.loop` | `player_default_loop` | String（`list_choose`） | 旧 `player_loop` 推导 | `on`/`off`/`last` | 兼容旧键只读迁移 |
| `habits.skip` | `@skip`（本地） | Nav | 无 | 跳 `SettingSkipActivity` | 搜索去重，真实开关见 `host.player.skip.rule` |
| `host.player.skip.rule` | `player_skip_op_ed_mode` | String（`list_choose`） | `SkipOpEdPrefs.currentMode()` | `0`..`4`（关/片头/片尾/都跳/询问） | `SkipOpEdPrefs.FEATURE_ENABLED` |
| `habits.resume` | `player_from_last` | Boolean | `true` | 无 | 无 |
| `habits.audio` | `player_default_audio_only` | String（`list_choose`） | 旧 `player_audio_only` 推导 | `on`/`off`/`last` | 兼容旧键只读迁移 |
| `habits.listNext` | `player_default_autonext_list` | String（`list_choose`） | `follow` | `follow`/`on`/`off`/`last` | 折叠区 `COLLECTION` |
| `habits.listLoop` | `player_default_loop_list` | String（`list_choose`） | `follow` | `follow`/`on`/`off`/`last` | 折叠区 `COLLECTION` |

### 2.6 画面与手势（`picture`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 | 显示 / 依赖 |
| --- | --- | --- | --- | --- | --- |
| `picture.rotation` | `player_default_orientation` | String（`list_choose`） | 旧 `player_autolandscape` / `ui_landscape` 推导 | `landscape`/`portrait`/`auto` | 兼容旧键只读迁移 |
| `picture.zoom` | `player_scale` | Boolean | `true` | 无 | 无 |
| `picture.pan` | `player_doublemove` | Boolean | `true` | 无 | 无 |
| `picture.boundary` | `player_zoom_boundary_hint` | Boolean | `false` | 无 | 依赖 `player_scale` |
| `picture.restore` | `player_doubletap_restore_screen` | Boolean | `false` | 无 | 保留旧键兼容 |
| `picture.double` | `player_doubletap_seek` | Boolean | `false` | 无 | 无 |
| `picture.doubleStep` | `player_doubletap_seek_seconds` | Int（`input_int`） | `10` | 无 | 依赖 `player_doubletap_seek` |
| `picture.swipe` | `player_swipe_seek` | Boolean | `false` | 无 | 无 |
| `picture.swipeScale` | `PlayerSwipeSeekScalePolicy.KEY` | String（`list_choose`） | `DEFAULT_STORED` | 无 | 依赖 `player_swipe_seek` |
| `picture.step` | `player_seek_step_seconds` | Int（`input_int`） | `10` | 3–120 秒夹取 | 折叠区 `GESTURES` |
| `picture.damping` | `player_seek_damping` | Boolean | `true` | 无 | 折叠区 `GESTURES` |
| `picture.exit` | `player_back_key_exit` | Boolean | `false` | 无 | 折叠区 `GESTURES` |
| `picture.boost` | `player_longclick` | Boolean | `true` | 无 | 折叠区 `LONGPRESS` |
| `picture.rate` | `PlayerLongPressPolicy.KEY` | String（`list_choose`） | `DEFAULT_STORED` | 无 | 折叠区 `LONGPRESS`，依赖 `player_longclick` |
| `picture.switch` | `player_longpress_switch` | Boolean | `DEFAULT_SWITCH_ENABLED` | 无 | 折叠区 `LONGPRESS`，依赖 `player_longclick` |
| `picture.hint` | `player_longpress_hint_scale` | String（`list_choose`） | `HINT_DEFAULT_STORED` | 无 | 折叠区 `LONGPRESS`，依赖 `player_longclick` |

### 2.7 播放器界面（`interface`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 | 显示 / 依赖 |
| --- | --- | --- | --- | --- | --- |
| `interface.layout` | `@layout`（本地） | Nav | 无 | 跳 `SettingPlayerUiActivity` | 预览编辑器；按钮与元素在索引下生成 `host.player.layout.*` |
| `interface.segments` | `player_show_viewpoints` | Boolean | `true` | 无 | 来自 `lab` |
| `interface.progress` | `player_high_energy` | Boolean | `false` | 无 | 无 |
| `interface.online` | `player_show_online` | Boolean | `false` | 无 | 无 |
| `interface.interaction` | `player_interaction_choice_size` | Float（`input_float`） | `17f` | 无 | 搜索「字号」可命中 |
| `interface.title` | `player_ui_show_title` | Boolean | `true` | 无 | 折叠区 `TOP` |
| `interface.battery` | `player_ui_show_battery` | Boolean | `true` | 无 | 折叠区 `TOP` |
| `interface.percentage` | `player_ui_battery_percent` | Boolean | `false` | 无 | 折叠区 `TOP`，依赖 `player_ui_show_battery` |
| `interface.clock` | `player_ui_show_clock` | Boolean | `true` | 无 | 折叠区 `TOP` |
| `interface.hidden` | `player_ui_status_when_hidden` | Boolean | `false` | 无 | 折叠区 `TOP` |
| `interface.scale` | `player_ui_status_scale` | String（`list_choose`） | `PlayerStatusPolicy.DEFAULT_SCALE` | 无 | 折叠区 `TOP` |

### 2.8 播放器（`engine`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 | 显示 / 依赖 |
| --- | --- | --- | --- | --- | --- |
| `engine.choose` | `player` | String（直达页） | `"null"` | 跳 `SettingPlayerChooseActivity` | 内置 / 小电视 / 凉腕 |
| `engine.render` | `player_display` | String（`list_choose`） | `PlayerDisplayModePolicy.defaultFor(SDK)` | `texture`/`surface` | 折叠区 `COMPAT` |
| `engine.video` | `player_codec` | Boolean（`choose`） | `"true"` | 硬解 / 软解 | 折叠区 `COMPAT` |
| `engine.audio` | `player_audio` | Boolean（`choose`） | `"false"` | OpenSles / AudioTrack | 折叠区 `COMPAT` |
| `engine.rotation` | `dev_player_rotate_software` | Boolean | `false` | 无 | 折叠区 `COMPAT`（来自 `lab`） |
| `engine.filter` | `player_texture_linear_filter` | Boolean | `TextureFilterPolicy.defaultEnabled(SDK)` | 无 | 折叠区 `COMPAT`（来自 `lab`） |
| `engine.debug` | `player_interaction_debug` | Boolean | `false` | 无 | 折叠区 `DEBUG`（来自 `lab`） |
| `engine.diagnosis` | `@diagnosis`（本地） | Nav | 无 | 复制 `PlayerZoomDiagnostics.report` | 仅 `player_interaction_debug == true` 时出现 |

## 3. 外观与字体（`AppearanceTree` + `GROUP_ISLAND`）

来源：`AppearanceTree.kt`、`SettingGroupActivity.kt`。`targetId` 前缀为 `host.appearance.`（灵动岛子页为 `host.option.`）。

### 3.1 主题（`theme`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 |
| --- | --- | --- | --- | --- |
| `color_mode` | `ColorMode.KEY` | String（`list_choose`） | `ColorMode.DEFAULT` | `AppearanceManager.setColorMode` + `ColorMode.applyGlobal()` |
| `theme_color` | `theme_selector` | String（`list_choose`） | `ColorScheme.THEME_DEFAULT` | `AppearanceManager.setTheme` + `recreate()` |
| `monet_color` | `ui_monet` | Boolean | `false` | `AppearanceManager.setMonetEnabled` + `recreateAfterSwitchAnim()` |
| `ui_style` | `UiStyle.KEY` | String（`list_choose`） | `UiStyle.DEFAULT` | `AppearanceManager.setUiStyle` + 必要时 `ColorMode.applyGlobal()` |
| `menu_style` | `MenuStyle.KEY` | String（`list_choose`） | `MenuStyle.DEFAULT` | `AppearanceManager.setMenuStyle` + `recreate()` |
| `card_corner` | `CornerStyle.KEY` | String（`list_choose`） | `CornerStyle.DEFAULT` | `AppearanceManager.setCornerRadius` + `recreate()` |
| `card_stroke` | `CardStrokeStyle.KEY` | String（`list_choose`） | `CardStrokeStyle.DEFAULT` | `AppearanceManager.setCardStroke` + `recreate()` |
| `text_spacing` | `TextLineSpacing.KEY` | String（`list_choose`） | `TextLineSpacing.DEFAULT` | `AppearanceManager.setTextLineSpacing` + `recreate()` |

### 3.2 视觉效果（`visual`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 | 显示条件 |
| --- | --- | --- | --- | --- | --- |
| `ambient_glow` | `ui_ambient_glow` | Boolean | `false` | `AppearanceManager.setAmbientGlow` + `recreateAfterSwitchAnim()` | 始终 |
| `ambient_source` | `AmbientGlow.KEY_SOURCE` | String（`list_choose`） | `AmbientGlow.DEFAULT_SOURCE` | `AppearanceManager.setAmbientGlowSource` + `recreate()` | 始终 |
| `liquid_glass` | `ui_liquid_glass` | Boolean | `false` | `AppearanceManager.setLiquidGlass` + `recreateAfterSwitchAnim()` | 始终 |
| `glass` | `ui_glass_components` | Boolean | `false` | `AppearanceManager.setGlassComponents` + `recreateAfterSwitchAnim()` | 液态玻璃关闭时 |
| `glass_preset` | `GlassPreset.KEY` | String（`list_choose`） | `GlassPreset.DEFAULT` | `AppearanceManager.setGlassPreset` + `recreate()` | 液态玻璃关闭时 |

### 3.3 背景与字体（`backdrop`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 |
| --- | --- | --- | --- | --- |
| `bg_pick` | 无（`appearance_background_list`） | Nav | 无 | 启动 `ImagePickerActivity.intentMulti` |
| `bg_manage` | 无（`appearance_background_list`） | Nav | 无 | 启动 `BackgroundImagesActivity` |
| `bg_clear` | 无 | Button | 无 | `BackgroundImage.clear` + `recreate()` |
| `bg_fit` | `BackgroundImage.KEY_FIT` | String（`list_choose`） | `BackgroundImage.DEFAULT_FIT` | `AppearanceManager.setBackgroundFit` + `recreate()` |
| `bg_scrim` | `BackgroundImage.KEY_SCRIM` | String（`list_choose`） | `BackgroundImage.DEFAULT_SCRIM` | `AppearanceManager.setBackgroundScrim` + `recreate()` |
| `font_pick` | 无（`ui_font_path`） | Nav | 无 | 启动 `FileBrowserActivity.pickFont` |
| `font_download` | 无（`ui_font_path`） | Nav | 无 | 弹直链输入框 + `FontDownloader.download` |
| `font_restore` | 无（`ui_font_path`） | Button | 无 | `FontStyle.clear` + `recreate()` |

### 3.4 布局与尺寸（`layout_size`）与灵动岛（`island`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 | 备注 |
| --- | --- | --- | --- | --- | --- |
| `layout_reset` | 多键 | Button | 各自默认 | `resetLayout()` | 置顶 |
| `layout_preview` | 无 | Button | 无 | 跳 `UIPreviewActivity` | 置顶 |
| `ui_size` | `dpi` | Float（弹窗） | `1.0f` | `showUiSizeDialog()` + `DPI_FORCE_CHANGE = true` + `recreate()` | 与绝对 Density 并存 |
| `font_size_scale` | `font_size_scale` | Float（弹窗） | `UiScaleInput.FONT_SCALE_DEFAULT` | `showFontSizeScaleDialog()` + `recreate()` | **规划稿建议提到外观首页，需与 `AppearanceTree` 对齐** |
| `padding` | `paddingH_percent` / `paddingTop_percent` / `paddingBottom_percent` | Int×3 | `0`/`0`/`0` | `onTripleInput`（0–30） | 旧 `paddingV_percent` 只读迁移 |
| `video_card_style` | `CardStyle.KEY` | String（`list_choose`） | `CardStyle.DEFAULT` | `AppearanceManager.setVideoCardStyle` + `recreate()` | 始终 |
| `ui_density` | `density` | Int（`input_int`） | `-1` | `UiScaleInput.parseDensity` | `-1` 表示恢复默认 |
| `round` | `player_ui_round` | Boolean | `false` | `applyRoundMode`（联动边距）+ `refresh()` | 始终 |
| `round_list` | `ui_round_list_effect` | Boolean | `false` | `onRoundListToggled`（可联动开启圆屏）+ `refresh()` | 始终 |
| `landscape` | `ui_landscape` | Boolean | `false` | 直接落盘 | 始终 |
| `immersive` | `ui_immersive_fullscreen` | Boolean | `true` | `ImmersiveMode.apply(this)` | 始终 |
| `topbar_height` | `topbar_height` | Int（`input_int`） | `0` | `TopbarHeightPolicy.clampDp` | 始终 |
| `island` | `topbar_island_enable` | Nav | `false` | 打开 `GROUP_ISLAND` | 仅 `IslandPolicy.FEATURE_ENABLED` |
| `island_playing` | `topbar_island_playing` | Boolean | `true` | 直接落盘 | `GROUP_ISLAND` |
| `island_downloading` | `topbar_island_downloading` | Boolean | `true` | 直接落盘 | `GROUP_ISLAND` |
| `island_unread` | `topbar_island_unread` | Boolean | `true` | 直接落盘 | `GROUP_ISLAND` |
| `island_battery` | `topbar_island_battery` | Boolean | `true` | 直接落盘 | `GROUP_ISLAND` |
| `island_announcement` | `topbar_island_announcement` | Boolean | `true` | 直接落盘 | `GROUP_ISLAND` |
| `island_rotate` | `topbar_island_rotate` | String（`list_choose`） | `IslandPolicy.ROTATE_DEFAULT_MS` | 0/3s/5s/10s | `GROUP_ISLAND` |

### 3.5 界面细节（`details`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 联动 |
| --- | --- | --- | --- | --- |
| `marquee` | `marquee_enable` | Boolean | `true` | 直接落盘 |
| `dialog_marquee` | `dialog_title_marquee` | Boolean | `true` | 直接落盘 |
| `load_transition` | `LOAD_TRANSITION` | Boolean | `true` | 直接落盘 |
| `emote` | `emote_animated` | Boolean | `true` | API 28+ 生效 |
| `card_duration` | `ui_video_card_duration` | Boolean | `true` | 直接落盘 |
| `dialog_row` | `dialog_button_row` | Boolean | `true` | 直接落盘 |
| `page_motion` | `ui_disable_page_transitions` | Boolean | `false` | `PageMotion.apply(this)` |
| `rebound_motion` | `ui_rebound_motion` | Boolean | `false` | 直接落盘（`ReboundMotion.isEnabled()` 实时读取） |
| `splash_text` | `ui_splashtext` | Nav（编辑器） | `@string/setting_splash_text_default` | `WriteReplyActivity`（`EXTRA_SPLASH_TEXT`） |
| `host.moved.SNACKBAR_ENABLE` | `SNACKBAR_ENABLE` | Boolean | `true` | 由 `pref` 迁入 `details`（`SettingGroupActivity` 待接入） |

## 4. 菜单与浏览（`content`）

### 4.1 专用设置页

| 目标标识 | 页面 | 主要存档键 / 操作 | 新路径 | 备注 |
| --- | --- | --- | --- | --- |
| `host.page.menu` | `SettingMenuActivity` | `saveMenuEnabled` / `saveMenuStart` / `MENU_HELP_HIDDEN` / `saveMenuMoreButton` | 菜单与浏览 → 启动页与菜单 | 建议入口摘要显示当前启动页 |
| `host.page.myspace` | `SettingMySpaceActivity` | `saveMySpaceLayout` | 菜单与浏览 → 我的页面 | `CREATIVE_ENABLE` 拟并入或相邻 |
| `host.page.categories` | `SettingSearchActivity` | `SEARCH_CATEGORY_{ARTICLE,USER,LIVE,BANGUMI}_SHOW`、`SEARCH_CATEGORY_SORT`、重置 | 菜单与浏览 → 搜索 → 搜索类别与排序 | `onDestroy` 落盘，重置立即落盘 |

### 4.2 详情页设置（`SettingInfoActivity`）

| 目标标识 | 存档键 | 类型 | 默认值 | 来源 |
| --- | --- | --- | --- | --- |
| `host.detail.favorite_single` | `fav_single` | Boolean | `false` | 原页 |
| `host.detail.favorite_notice` | `fav_notice` | Boolean | `true` | 原页 |
| `host.detail.cover_play` | `cover_play_enable` | Boolean | `true` | 原页 |
| `host.detail.tags` | `tags_enable` | Boolean | `true` | 原页 |
| `host.detail.related` | `related_enable` | Boolean | `true` | 原页 |
| `host.detail.guest` | `live_by_guest` | Boolean | `false` | 原页 |
| `host.detail.triple` | `like_one_triple` | Boolean | `true` | 原页 |
| `host.detail.ring` | `detail_like_card_ring` | Boolean | `DetailEntryPrefs.DEFAULT_LIKE_CARD_RING` | 原页 |
| `host.detail.note` | `detail_note_entry` | Boolean | `DetailEntryPrefs.DEFAULT_NOTE_ENABLED` | 原页 |
| `host.detail.share` | `detail_share_row` | Boolean | `DetailEntryPrefs.DEFAULT_SHARE_ROW_ENABLED` | 仅 `OptionalFeatures.available` |
| `host.moved.LINK_ENABLE` | `LINK_ENABLE` | Boolean | `true` | 从 `pref` 迁入 |
| `host.moved.detail_auto_jump_bangumi` | `detail_auto_jump_bangumi` | Boolean | `BangumiAutoJumpPolicy.DEFAULT_ENABLED` | 从 `lab` 迁入 |

### 4.3 评论区设置（`SettingRepliesActivity`）

| 目标标识 | 存档键 | 类型 | 默认值 | 备注 |
| --- | --- | --- | --- | --- |
| `host.replies.vip_color` | `NO_VIP_COLOR` | Boolean | `false` | 原页 |
| `host.replies.medal` | `NO_MEDAL` | Boolean | `false` | 原页 |
| `host.replies.nickname` | `REPLY_MARQUEE_NAME` | Boolean | `true` | 原页 |

注：页尾可由 `OptionalFeatures.translateReplySettingsSections` 条件追加行，公开构建为空。

### 4.4 从旧分组迁入的浏览子组（`NonPlayerSettings`）

| 新分组 ID | 存档键 / 动作 | 类型 | 默认值 | 旧分组 |
| --- | --- | --- | --- | --- |
| `myspace` | `creative_enable` | Boolean | `true` | `pref` |
| `browse_search` | `search_suggestions_enable` | Boolean | `true` | `pref` |
| `browse_search` | `search_history_enable` | Boolean | `true` | `pref` |
| `browse_search` | `SEARCH_DEFAULT_CONTENT_ENABLE` | Boolean | `false` | `pref` |
| `browse_follow` | `RECENT_UP_DISPLAY_ENABLE` | Boolean | `true` | `pref` |
| `browse_follow` | `FOLLOW_GROUP_MODE` | Boolean | `false` | `pref` |
| `browse_images` | `ui_long_image_width_fill` | Boolean | `true` | `pref` |
| `browse_images` | `ui_image_preview_original` | Boolean | `true` | `pref` |
| `browse_images` | `image_no_load_onscroll` | Boolean | `true` | `pref` |
| `browse_images` | `image_request_jpg` | Boolean | `false` | `pref` |
| `browse_recommend` | `RECOMMEND_DEDUP_ENABLE` | Boolean | `true` | `lab` |
| `browse_recommend` | `RECOMMEND_RESTORE_HIDE` | Boolean | `false` | `lab` |
| `browse_recommend` | `recommend_keywords`（子页） | Nav | `BlockedKeywordStore` | `lab` |
| `browse_recommend` | `RECOMMEND_SOURCE` | String（`list_choose`） | `web`（`web`/`app`/`both`） | `lab` |
| `browse_recommend` | `ShortVideoSourcePolicy.KEY` | String（`list_choose`） | `recommend_page` | `lab` |
| `browse_recommend` | `recommend_rerank_enable` | Boolean | `RecommendPrefs.RERANK_DEFAULT` | `lab` |
| `browse_favorites` | `VirtualCollectionPrefs.CLICK_PLAY` | Boolean | `DEFAULT_CLICK_PLAY` | `lab` |
| `browse_favorites` | `VirtualCollectionPrefs.ENABLE` | Boolean | `DEFAULT_ENABLE` | `lab` |

## 5. 手表操作（`watch`，来源：`NonPlayerSettings`）

| 新分组 ID | 存档键 / 目标 | 类型 | 默认值 | 写入回调 / 联动 | 旧分组 |
| --- | --- | --- | --- | --- | --- |
| `watch` | `key_binding` | Nav | `KeyBindingActivity` | 键位表 `key_binding_enable` / `key_binding_map` | `pref` |
| `watch_back` | `block_right_swipe_back` | Boolean | `false` | API < 29 说明不同；原页切后 `recreate()` | `pref` |
| `watch_back` | `back_disable` | Boolean | `false` | 全局返回键 | `pref` |
| `watch_back` | `back_double_exit` | Boolean | `false` | 主页面双击退出 | `pref` |
| `watch_back` | `exit_to_background` | Boolean | `false` | 主页面退后台 | `pref` |
| `watch_back` | `toy_no_swipe` | Boolean | `true` | 仅 `OptionalFeatures.available` | `pref` |
| `watch_long` | `copy_enable` | Boolean | `true` | 长按复制 | `pref` |
| `watch_long` | `long_press_panel_enable` | Boolean | `LongPressPrefs.DEFAULT_ENABLED` | 长按操作面板 | `pref` |
| `watch_long` | `topbar_long_press_mode` | String（`list_choose`） | `TopbarLongPressPrefs.mode()` | 兼容旧键 `topbar_long_press_menu_enable` 只读迁移 | `pref` |
| `watch_perf` | `ASYNC_INFLATE_ENABLE` | Boolean | `true` | 异步加载布局 | `pref` |
| `watch_perf` | `PerformanceManager.KEY_HIGH_PERFORMANCE_MODE` | Boolean | `PerformanceManager.isEffectiveHighPerf()` | `setHighPerformanceMode` + 开启后重建 | `lab` |
| `watch_perf` | `power_save_mode` | Boolean | `false` | `PowerSaveManager.setEnabled` + 开启后重建 | `lab` |

注：`watch_input` 仅在 `OptionalFeatures.inputSettingsSearchLabels` 非空时出现，公开构建为空。

## 6. 下载与存储（`download`）

| 目标标识 | 存档键 / 目标 | 类型 | 默认值 | 写入回调 / 联动 | 来源 |
| --- | --- | --- | --- | --- | --- |
| `host.option.download_quality` | `cache_default_quality` | String（`list_choose`） | `"dialog"` | `highest`/`64`/`16`/`audio_only`/`dialog` | `download` |
| `host.page.storage` | `StorageActivity` | Nav | 无 | 统计与白名单清理 | `download` |
| `host.page.files` | `FileBrowserActivity.browse` | Nav | 无 | 内置文件管理 | `download` |
| `host.option.video_dir` | `save_path_video` | Nav（选目录） | API 分档默认 | `applyStoragePath`（清空 `save_path_video_active` 与探针缓存） | `download` |
| `host.option.image_dir` | `save_path_pictures` | Nav（选目录） | API 分档默认 | `applyStoragePath` | `download` |
| `host.option.storage_permission` | 无 | Nav | 无 | `FileUtil.requestStoragePermission` | `download` |
| `host.option.cache_refresh` | `FolderPagePrefs.AUTO_REFRESH` | Boolean | `DEFAULT_AUTO_REFRESH` | 直接落盘 | `download` |
| `host.option.quick_cache` | `cache_quick_mode` | Boolean | `true` | `rebuild("download")` | `download` |
| `host.option.force_quality` | `force_high_quality_options` | Boolean | `true` | 直接落盘 | `download` |
| `host.option.aria2` | `aria2_enabled` | Boolean | `true` | `DownloadService.resetEngineFallback()` | `download` |
| `host.option.legacy_downloader` | `dev_download_old` | Boolean | `false` | `DownloadService.resetEngineFallback()` | `download` |
| `host.option.reconnect` | `download_auto_reconnect` | Boolean | `true` | 直接落盘 | `download` |
| `host.option.split` | `aria2_split` | Int（`input_int`） | `"5"` | 直接落盘 | `download` |
| `host.option.parallel` | `parallel_download_videos` | Int（`input_int`） | `DEFAULT_PARALLEL_DOWNLOAD_VIDEOS` | 直接落盘 | `download` |
| `host.moved.save_ban_gallery` | `save_ban_gallery` | Boolean | `true` | 拟从 `pref` 迁入 | `pref` |
| `host.moved.refresh_gallery` | `refresh_gallery`（动作） | Nav | 无 | `MediaScannerConnection.scanFile` | `pref` |
| `host.moved.FolderPagePrefs.ENABLE` | `FolderPagePrefs.ENABLE` | Boolean | `DEFAULT_ENABLE` | 拟从 `lab` 迁入 | `lab` |

## 7. 消息与通知（`notify`）

| 目标标识 | 存档键 | 类型 | 默认值 | 来源 |
| --- | --- | --- | --- | --- |
| `host.option.new_message` | `private_msg_notify_enable` | Boolean | `true` | `notify` |
| `host.option.bangumi_update` | `bangumi_update_notify_enable` | Boolean | `true` | `notify` |
| `host.option.download_failed` | `download_fail_notify_enable` | Boolean | `true` | `notify` |
| `host.option.battery` | `battery_low_alert_enable` | Boolean | `true` | `notify` |
| `host.option.battery_level` | `battery_low_threshold` | String（`list_choose`） | `"20"`（5/10/15/20/30） | `notify` |
| `host.moved.MESSAGE_UPDATE_CHECK_ENABLE` | `MESSAGE_UPDATE_CHECK_ENABLE` | Boolean | `true` | `pref` |
| `host.moved.DYNAMIC_UPDATE_CHECK_ENABLE` | `DYNAMIC_UPDATE_CHECK_ENABLE` | Boolean | `true` | `pref` |
| `host.moved.PRIVATE_MSG_AUTO_READ_ENABLE` | `PRIVATE_MSG_AUTO_READ_ENABLE` | Boolean | `true` | `pref` |
| `host.moved.private_msg_intercept_tip_enable` | `private_msg_intercept_tip_enable` | Boolean | `true` | `pref` |
| `host.moved.NIGHT_REMINDER_ENABLE` | `NIGHT_REMINDER_ENABLE` | Boolean | `true` | `pref` |
| `host.moved.PRIVATE_MSG_UNREAD_BADGE_ENABLE` | `PRIVATE_MSG_UNREAD_BADGE_ENABLE` | Boolean | `false` | `lab` |
| `host.moved.PRIVATE_MSG_NAME_MARQUEE` | `PRIVATE_MSG_NAME_MARQUEE` | Boolean | `true` | `lab` |

## 8. 账号与登录（`account`）

| 目标标识 | 存档键 / 目标 | 类型 | 默认值 | 显示条件 / 回调 |
| --- | --- | --- | --- | --- |
| `host.option.login` | `LoginActivity` / `SpecialLoginActivity` | Nav | 无 | `mid == 0L` |
| `host.page.switch` | `AccountSwitchActivity` | Nav | 无 | 始终 |
| `host.option.login_info` | `SpecialLoginActivity`（`login=false`） | Nav | 无 | `mid != 0L` |
| `host.option.credentials` | 弹窗 | Nav | 无 | `showCredentialsStatus()` |
| `host.page.audit` | `AccountAuditActivity` | Nav | 无 | 始终 |
| `host.option.clear_audit` | `AccountAuditLog.clear()` | Nav | 无 | 二次确认弹窗 |
| `host.option.vip` | `vip_experience_auto_claim` | Boolean | `VipDailyExperience.DEFAULT_ENABLED` | 非大会员置灰但保留原值；后台刷新一次 `AccountStateStore` |

## 9. 伪装与隐私（`disguise`）

| 目标标识 | 存档键 | 类型 | 默认值 | 写入回调 / 来源 |
| --- | --- | --- | --- | --- |
| `host.option.disguise` | `disguise_enabled` | Boolean | `DisguisePrefs.DEFAULT_ENABLED` | 开启时弹提示 |
| `host.option.silent` | `disguise_silent_enabled` | Boolean | `DisguisePrefs.DEFAULT_SILENT_ENABLED` | 直接落盘 |
| `host.option.style` | `disguise_style` | String（`list_choose`） | `DisguisePrefs.DEFAULT_STYLE` | `calculator`/`bluetooth` |
| `host.option.code` | `disguise_code` | String（`input_digits`） | `DisguisePrefs.DEFAULT_CODE` | `DisguisePrefs.normalizeCode` 校验通过才落盘 |
| `host.moved.PRIVACY_MODE` | `PRIVACY_MODE` | Boolean | `false` | 从 `pref` 迁入 |
| `host.moved.terminal_telemetry_enable` | `terminal_telemetry_enable` | Boolean | `DEFAULT_TELEMETRY_ENABLED` | 从 `feedback` 迁入；开启记 `recordPrivacyConsentFromSettings()` |
| `host.moved.terminal_crash_report_auto` | `terminal_crash_report_auto` | Boolean | `DEFAULT_CRASH_REPORT_ENABLED` | 从 `feedback` 迁入；开启记 `recordPrivacyConsentFromSettings()` |
| `host.moved.terminal_feedback_attach_mid` | `terminal_feedback_attach_mid` | Boolean | `false` | 从 `feedback` 迁入 |

## 10. 反馈、关于与开发者工具

| 分组 | 目标标识 | 存档键 / 目标 | 类型 | 默认值 | 备注 |
| --- | --- | --- | --- | --- | --- |
| 首页直达 | `host.page.feedback_form` | `FeedbackActivity` | Nav | 无 | 带未读角标 |
| `feedback_form` | `host.page.feedback_list` | `FeedbackListActivity` | Nav | 无 | 原在 `GROUP_FEEDBACK` |
| `about` | `host.page.update` | `UpdateActivity` | Nav | 无 | 长按输内测码（`showBetaCodeDialog`） |
| `about` | `host.page.announcements` | `AnnouncementsActivity` | Nav | 无 | 始终 |
| `about` | `host.page.tutorial` | `TutorialManagerActivity` | Nav | 无 | 始终 |
| `about` | `host.page.version` | `AboutActivity` | Nav | 无 | 长按彩蛋「回声洞」 |
| `updates` | `host.moved.AUTO_UPDATE_CHECK_ENABLE` | `AUTO_UPDATE_CHECK_ENABLE` | Boolean | `true` | 从 `pref` 迁入 |
| `updates` | `host.option.silent` | `terminal_silent_update_download` | Boolean | `false` | 拟从 `about` 归入 `updates` |
| `updates` | `host.option.channel` | `UPDATE_CHANNEL` | String（`list_choose`） | `UpdateChannel.current()` | 回调 `UpdateManager.onChannelChanged` |
| `dev` | `host.page.test` | `TestActivity` | Nav | 无 | 仅 `BuildConfig.DEBUG` |
| `dev` | `host.page.todo` | `TodoListActivity` | Nav | 无 | 仅调试版分组 |
| `dev` | `host.option.logv`/`logd`/`logi` | `dev_logv`/`dev_logd`/`dev_logi` | Boolean | `isDebugBuild()` | `applyLogSwitchesNow()` |
| `dev` | `host.option.json_error`/`list_error` | `dev_jsonerr_detailed`/`dev_recyclererr_detailed` | Boolean | `isDebugBuild()` | 直接落盘 |
| `dev` | `host.option.agent`/`log_file` | `dev_agent_mode`/`dev_log_file` | Boolean | `false`/`true` | `applyLogSwitchesNow()` |

## 11. 合并、区分与旧键边界核对

| 项目 | 结论 |
| --- | --- |
| DASH 双流 | 统一在 `quality` 折叠区 `DASH` 编辑，区分用户选择与熔断说明；其他页面只跳转 |
| 自动跳过片头片尾 | 索引里 `@skip` 导航行不进搜索结果，仅保留真实开关 `host.player.skip.rule` |
| 我的反馈 | 反馈表单内保留入口与未读数，搜索「我的反馈」直达列表 |
| 字号 ×4 | 全局字号（`font_size_scale`）、弹幕字号（`player_danmaku_size`）、字幕字号（`player_subtitle_size`）、互动选项字号（`player_interaction_choice_size`）必须分开 |
| 画质 ×3 | `play_qn` / `play_qn_wifi` / `play_qn_mobile`（播放）与 `cache_default_quality`（下载）独立 |
| 弹幕场景 ×3 | 普通录播、短视频覆盖（仅行数与重叠）、直播停留时长各自独立 |
| 只读迁移旧键 | `paddingV_percent`、`topbar_long_press_menu_enable`、`player_loop`、`player_audio_only`、`player_autolandscape`、`player_skip_op_ed`、`ui_background_path` 只读不写 |
| 已停用旧键 | `player_ui_showRotateBtn`、`player_ui_showDanmakuBtn`、`player_ui_showQualityBtn`、`player_ui_showPageBtn`、`player_ui_showLockBtn`、`player_ui_new` 等不读不写不迁移 |
| 私有边界 | 所有由 `OptionalFeatures` 提供的行保持原能力条件，其逐项去向与实现细节只留在私有仓库 |
