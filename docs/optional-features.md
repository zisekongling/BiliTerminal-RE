# 可选私有功能（`private/`）

有些功能**不希望公开源码**（用户明确要求过），但发行包必须有。这个仓库的做法是：
实现放私有仓库，构建时才注入；公开仓库里只留反射门面和几处条件挂点。

原则只有一条：**公开仓库编译出来的 APK 里不含这些功能的任何实现**。`private/` 目录不存在时，
工程行为与加入本机制之前完全一致（同一份代码、同一套单测、同一个 APK）。

## 目录结构

`private/` 在**仓库根目录**，已在 `.gitignore` 里整目录忽略（`/private/`，带原因注释）。

```text
private/
├── manifest/AndroidManifest.xml     # 并进合并清单：私有权限 + 私有 Activity 注册
├── src/main/java/<包路径>/...        # 并进主源集的 Kotlin/Java
├── res/...                          # 并进资源（string/layout/...）
└── keep.pro                         # 并进 release 的 R8 规则
```

## `app/build.gradle` 里的注入点

四处，全部以 `hasPrivateFeature` 为开关（该变量 = `private/src/main/java` 是否存在）：

1. `sourceSets.main.java.srcDirs += private/src/main/java`；
2. `sourceSets.main.res.srcDirs += private/res`；
3. `release` 的 `proguardFile private/keep.pro`（私有类只被反射引用，R8 看不见，必须 keep）；
4. `androidComponents.onVariants { variant.sources.manifests.addStaticManifestFile(private/manifest/AndroidManifest.xml) }`。

另外 `defaultConfig` 里还有一组**构建期凭证**注入（同样只在有 `private/` 时定义）：

5. `-PKAZUMI_APPID` / `-PKAZUMI_KEY`（或同名环境变量）→ `BuildConfig.BGM_MIRROR_APP_ID` /
   `BGM_MIRROR_SECRET`，给私有侧访问第三方数据代理用。**仓库里永远是空串**；空串时私有侧
   自动关闭代理、退回旧链路，公开构建连这两个常量都不会出现。下文「发版注入」有 CI 的做法。
6. `-PDANDANAPI_APPID` / `-PDANDANAPI_KEY`（或同名环境变量）→ `BuildConfig.DANDANAPI_APP_ID` /
   `DANDANAPI_SECRET`，给私有侧的第三方弹幕源用；空串时换源播放照旧、只是没有第三方弹幕。

注意清单那处的 API 名字是 **`addStaticManifestFile`**（传文件路径），不是 `addStaticSourceDirectory`
（那是 java/res 的 API，传目录）；AGP 8.5.2 实测如此。

## 公共侧的反射门面

`app/src/main/java/com/RobinNotBad/BiliClient/util/OptionalFeatures.kt`：

- `Class.forName("com.RobinNotBad.BiliClient.feature.FeatureHolder")`，找不到就当功能不存在；
- 每个方法都吞异常并返回 `null` / no-op，**私有代码坏掉绝不能影响公共功能**；
- 只转发，不实现。

私有侧的 `FeatureHolder` 有两个硬约束（改它之前先读注释）：

1. 只用 `@JvmStatic` 静态方法暴露，参数/返回值只用框架类型或**公共侧已有的模型类**
   （`Context` / `View` / `String` / `long` / `MessageCard`…），不能出现私有侧独有的类型；
2. 对自己其他类一律 `Class.forName` 反射调用 —— 这样私有仓库里的文件可以分步写、缺一个也能编译。

## 现有挂点（新增可选功能时照这个模式加）

| 挂点 | 位置 | 公共侧行为 |
| --- | --- | --- |
| 菜单项 | `util/MenuConfig.kt` 的 `OPTIONAL_ITEMS` + `activity/MenuActivity.kt` 的 companion `init` | `OPTIONAL_ITEMS` 为空列表，菜单仍是原有的 16 项 |
| 菜单设置页 | 复用 `MenuActivity.btnNames`（`SettingMenuActivity` 从这里取显示名） | 无需改动 |
| 启动页跳转 | `SplashActivity` 从 `btnNames` 取 Class | 无需改动 |
| 视频详情页动作区 | `fragment_video_info.xml` 的 `@id/video_actions` + `VideoInfoFragment` 里的 `OptionalFeatures.attachDetailActionRow(...)` | 空操作，不多出按钮 |
| 评论长按面板 | `adapter/ReplyAdapter.kt` 的 `showManageMenu`：`replyReportLabel(context)` 给文案、`replyReport(...)` 执行 | 文案为 null → **不加这一项**；别人的评论只剩「复制文字」，走「只剩一项就直接复制」的老捷径 |
| 用户主页「更多」页 | `activity/user/info/UserMoreFragment.kt`：`userReportLabel(context)` 给文案、`userReport(context, mid)` 执行 | 文案为 null → 举报按钮保持 gone，这一页与引入私有功能前完全一致（公开构建里只有分享主页 / 拉黑解除） |
| 消息卡片 | `api/MessageApi.java` 两个消息流的 `default` 分支（`fillOptionalMessage`）＋ `adapter/message/NoticeHolder.kt` 的点击（`openOptionalMessage`） | `false` → 照旧显示「无法识别这个类别」/ 不处理点击 |
| 私信会话列表长按 | `adapter/message/PrivateMsgSessionsAdapter.kt` 的长按回调调 `OptionalFeatures.showChatSessionMenu(context, session, host)`；`host` 由 `MessageActivity` 实现 `OptionalFeatures.ChatSessionMenuHost`（重拉列表 / 用 launcher 打开可选页面并接住返回） | 返回 `false` → 长按事件原样放回，会话列表没有任何额外响应 |
| 播放页接管片源 | `activity/player/PlayerActivity.kt`：intent 带 `third_party_pending=true` 时（`url` 可为空）停在载入中，再由 `beginPendingThirdPartyResolve()` 调 `OptionalFeatures.requestThirdPartyResolve(...)`，回调 `onResolved(url, referer)` / `onFailed()` | 返回 `false`（没有私有功能）→ 弹 `msg_third_party_no_source` 并结束播放页 |
| 播放页第三方弹幕 | `PlayerActivity.getExtras()` 读 `third_party_danmaku` 等 extra；不下载 B 站弹幕，改为调 `OptionalFeatures.attachThirdPartyDanmaku(...)`，私有侧后台准备好 XML 后回调 `PlayerActivity.applyThirdPartyDanmaku(file)` | 返回 `false` 或无私有功能 → `hasDanmaku=false`，播放照常、只是没有弹幕 |
| 启动期静默预热 | `BiliTerminal.onCreate` 的 `if (context == null)` 块内（`CookieRefreshScheduler.start()` 之后）调一次 `OptionalFeatures.warmUpOptionalData()` | 空操作；有私有功能时只是「叫一声」就返回，预热什么、是否节流全由私有侧决定 |
| 设置页「番剧设置」分组 | `activity/settings/SettingGroupActivity.kt` 的 `GROUP_BANGUMI` + `buildBangumiGroup()`、`SettingMainActivity.buildBangumiGroup()`、`SettingsIndex.build()` 里三条 `if (OptionalFeatures.thirdPartySettingsAvailable)` 条目 | 门面为 `false` → 主设置页不出这张卡片、分组页这一组没有行、全局搜索也搜不到这三条；`openThirdPartySourceSettings(...)` / `openThirdPartyDanmakuSettings(...)` 空操作 |
| 直播间信息页入口槽 | `res/layout/activity_live_info.xml` 的 `@id/optional_entry`（空 `FrameLayout`）+ `activity/live/LiveInfoActivity.kt` 拿到直播间数据后调 `OptionalFeatures.attachLiveInfoEntry(context, container, roomId, ruid, areaParentId, areaId)` | 返回 `false` / 无私有功能 → 槽保持为空（高度 0、不写边距），信息页与引入私有功能前完全一致 |
| 听歌页的可选歌词源 | `player/audio/AudioLyricProvider.kt` 的 `load()` 第 5 步兜底、`activity/player/AudioPlayerActivity.kt` 的来源角标与两个「手动选词」入口、`player/PlayerSettingsGroups.kt` 的听歌分组末行、`activity/settings/SettingsIndex.kt` 的搜索项 | 门面全按「没有这个来源」退化：`audioLyricsFallbackEnabled()` 为 `false`、`audioLyricsFetchAuto(...)` 返回空表（第 5 步等于不存在）、`audioLyricsManualEntryLabel(...)` 返回 `null` → 两个按钮 `visibility = GONE`、`audioLyricSettingsSections(...)` / `audioLyricSettingSearchLabels(...)` 返回空表 → 设置页不多那一行、搜索也搜不到；`openAudioLyricSearch(...)` 返回 `false`。歌词的缓存 / 绑定落盘仍在公开侧，来源标识改成中性枚举 `OPTIONAL_AUTO` / `OPTIONAL_BOUND`，旧标识由私有侧 `lyricSourceFromStorage(...)` 认回 |
| 小黑屋详情页的评论页 | `activity/user/BlackroomDetailActivity.kt` 的 `render()`：`OptionalFeatures.blackroomCommentFragment(this)?.let { fragments.add(it) }`；公示 id 与评论数经宿主接口 `OptionalFeatures.BlackroomCommentHost`（`blackroomCommentOid()` / `blackroomCommentCount()`）交给私有页面 | 返回 `null` → 详情页只有处罚详情一页，与引入私有功能前完全一致 |
| 表冠灵敏度 / 预设 | 26.12.29 起公开仓表冠滑动默认切换至上游 `util/RotaryScrollHelper.java`，同时保留 `BaseActivity` / `PlayerActivity` / `ShortVideoPlayerActivity` / `Rotary*` 对 `dispatchOptionalMotion` 的挂点及 `RotaryRecyclerView` 的 `canRequestRotaryPage` / `requestRotaryPage`（`@Keep`）稳定分页入口；`activity/settings/RotaryScrollSettings.kt` 合并公开仓滑动总开关/三档灵敏度，并从 `OptionalFeatures.inputSettingsSections(context)` / `inputSettingsSearchLabels(context)` 过滤重复滑动项，仅保留独立能力行。门面方法签名保持不变以兼容现有私有构建 | 门面回落中性值（缩放开关关闭、圆屏兜底默认、`dispatchOptionalMotion` 返回 `false`），设置页仍完整提供公开仓表冠滑动总开关与三档灵敏度 |
| 播放器设置「弹幕」附加行 | `player/PlayerSettingsGroups.kt` 的弹幕组末尾接 `OptionalFeatures.danmakuExtraSettingsRows(context)`；`activity/settings/SettingsIndex.kt` 把各行 `SettingSection.name` 一并收录为播放器搜索项 | 返回空表 → 设置页没有这两行、搜索也搜不到 |
| 翻译页入口 | 菜单里那一项（`OPTIONAL_ITEMS`）与设置页的「翻译」分组都由门面给显示名与内容：`translateEntryLabel(context)` / `translateEntryDesc(context)` / `translateGroupTitle(context)` / `translateGroupSections(...)` / `translateSettingsSearchLabels(...)`（`SettingsIndex` 把每条名字收录为带同一高亮名的叶子搜索项）；全屏翻译页与评论翻译的实现、文案、端点全在私有侧，公共侧只经 `translateAvailable` / `replyTranslateEnabled()` / `translateReply(...)` / `translateNoneText(...)` / `translateFailedText(...)` | 门面全按「没有翻译」退化：菜单不出现这一项、设置页没有这一组、全局搜索搜不到；`replyTranslateEnabled()` 为 `false` → 评论动作区不出现翻译按钮 |
| 新增粉丝数 | `activity/message/MessageActivity.kt` 的粉丝数卡片只负责展示数字，计数与「一读即重置」的口径经 `fansNewCountAvailable()` / `fansNewCountCached()` / `fansNewCountRefresh(boolean)` / `fansNewCountBadge(int)` / `fansNewCountMarkSeen(list)` / `fansNewBadgeLabel(context, badge)` | `fansNewCountAvailable()` 为 `false` → 卡片只显示总粉丝数，不出现「新增」角标、也没有刷新动作；访问用户列表后回写基线的那一步同样由门面决定 |
| 互动视频时间线、选项板与缓存整合 | 旧播放器工具栏 `refreshPlayerToolbar(activity)`、选项 `styleInteractionChoices(activity, container)`；离线播放 `isOfflineInteraction(activity)` / `loadOfflineInteraction(activity)` / `handleOfflineInteractionChoice(activity, choice)`（反射按 `Activity, Any` 即 `Object` 匹配，不可换成私有选项数据类的精确签名）；缓存页 `openOfflineInteractionCache(activity, title, externalRoot)` / `isOfflineInteractionCache(activity, title, externalRoot)`。公开调用点：`PlayerControlLayout`、`PlayerInteractivePlayback`、`PlayerStartup`、`CacheListAdapter`、`LocalCachePlayback`；时间线选项经 `handleInteractionTimelineJump(activity, requestCode, resultCode, data)` 回传，由 `PlayerActivity.onActivityResult` 转发。普通单视频下载入口 `DownloadEnqueueWork.startDownload(...)` 另调 `handleInteractiveDownload(context, aid, cid, title, cover, qn, downloadType, audioUrl)`，由私有侧决定是否把一次普通视频下载接管为互动视频整图缓存 | 全部为假或空操作：工具栏不多出按钮，互动选项沿用原样式，在线互动流程不变；缓存列表里的本地视频照旧走普通多 P / 整夹连播 / 听歌队列。离线缓存只借普通缓存目录与缓存列表展示，互动数据与播放流程全在私有侧，公开构建不含相关实现。下载门面默认 `false`，普通视频、仅音频与批量多 P 入口都不等人的接管结果；只有私有实现确认是互动图时才不再按普通单视频落库 |
| 登录页可选页面替换与入口控制 | `activity/settings/login/LoginActivity.kt` 经 `OptionalFeatures.optionalLoginPasswordFragment(fromSetup)` 决定密码页 Fragment、经 `OptionalFeatures.optionalLoginSmsFragment(fromSetup)` 决定短信页 Fragment、经 `OptionalFeatures.hideSmsLoginTab()` 决定是否装入短信页；`QRLoginFragment.kt` 同步按 `hideSmsLoginTab()` 控制对应切换按钮显隐 | 两个 Fragment 门面返回 `null`、`hideSmsLoginTab()` 为 `false` → 登录页与入口按钮与引入挂点前完全一致 |
| APP 推荐流可选拉取与负反馈 | `api/AppRecommendApi.java` 的 `hasCredential()` / `getRecommend(out, cursor, scene)` 分别先查 `OptionalFeatures.hasOptionalAppRecommendCredential()` 与 `fetchOptionalAppRecommend(out, idx, scene)`；`RecommendActivity.kt` 长按「减少推荐」先查 `OptionalFeatures.optionalRecommendDislike(aid, upMid, bvid, trackId)` | 门面返回 `false` / `null` / `OPTIONAL_DISLIKE_UNHANDLED` → 完整退回公开侧原有 `AppRecommendApi` 与 `FeedbackApi.dislike` |
| 会话令牌刷新可选接管与周期回调 | `api/AppTokenRefreshApi.java` 在 `RefreshGuard.LOCK` 内先调 `OptionalFeatures.refreshOptionalAppToken(force)`；`util/CookieRefreshScheduler.kt` 经 `shouldForceAppTokenByDeadline(lastOkMs, nowMs)` 与 `onRefreshCycleCompleted(webRefreshed)` 接入可选策略；`util/AccountManager.java` 在切号/登录/退出时回调 `onAccountStateReset(reason)` | 门面返回 `OPTIONAL_TOKEN_UNHANDLED` / `null` / 空操作 → 完整沿用公开侧原有的刷新流程与策略 |
| 账号分组可选入口与请求域凭据挂点 | `activity/settings/SettingGroupActivity.kt`（账号分组）与 `SettingsIndex.kt` 经 `accountExtraEntryAvailable()` / `accountExtraEntryLabel(...)` / `openAccountExtraEntry(...)` 挂载可选页；`util/NetWorkUtil.java` 提供按域隔离的 `getJsonForScope` / `getJsonOnceForScope` / `getForScope` / `postIsolated`，由 `RecommendApi`、`RankingApi`、`SearchApi`、`AppRecommendApi`、`ShortVideoFeedApi`、`FeedbackApi`、`HistoryApi`、`PlayerApi` 接入；`util/AccountStateStore.kt`（`mediaCached` / `refreshMedia` / `clampMediaQuality`）与 `QualityChooserActivity` / `BangumiCacheActivity` 经 `optionalMediaState(refresh)` 接入；`AccountManager.removeAccount` 回调 `onAccountRemoved(mid)` | 门面全返回 `false` / `null` / `MEDIA_STATE_UNHANDLED` / 空操作 → 设置页不多出入口，全部请求与状态查询完整沿用默认登录态 |
| 屏幕校准可选扩展挂点 | `BiliTerminal.onCreate` 调 `retryOptionalDisplayUploads(context)`；`ui/widget/CalibrationDialog.kt` 保存后调 `onCalibrationSaved(activity, onDone)`；`SettingGroupActivity`（布局分组）经 `optionalLayoutExtraSections(activity)` 与 `SettingsIndex` 经 `optionalDisplayContribSearchLabels(context)` 挂接可选设置项 | 返回 `false` / 空表 / 空操作 → 仅保留纯本地屏幕轮廓校准与内缩渲染，无额外上传与入口 |
| 可选更新口令解析挂点 | `SettingGroupActivity` 长按检查更新调 `showOptionalBetaCodePrompt(activity)`；`UpdateActivity` 经 `optionalBetaCheckingText(context)` / `resolveOptionalBetaShare(...)` / `downloadOptionalBetaText(...)` 与回调接口 `OptionalBetaShareCallback` / `OptionalTextCallback` 解析口令 | 返回 `false` / `null` → 仅保留公开版本检查与下载，长按不弹口令框 |
| DASH 可选远端策略挂点 | `player/DashSettings.kt` 经 `optionalDashCloudConfigJson()` 读取远端配置 JSON 并交公开侧 `DashCloudPolicy` 纯逻辑解析；`SplashActivity` / `PlayerStartup` / `PlayerActivity` 调 `refreshOptionalDashConfig()`；`PlayerSettingsGroups` 经 `optionalDashCloudNote(context, forceDisable)` 展示状态说明 | 返回 `null` / 空操作 → 完全沿用本地内置默认策略，不展示远端说明 |
| 可选启动说明、统计与诊断上报挂点 | `SplashActivity` 经 `showOptionalPrivacyGate(activity, onContinue)` 与 `reportOptionalTelemetry()` 挂接启动期流程；`BiliTerminal.onCreate` 调 `retryOptionalCrashUploads(context)`；`CatchActivity` 经 `attachOptionalCrashReport(...)` 绑定可选自动上报区；`IjkNativeLibs` 调 `reportOptionalNativeLibFailure(...)` | 返回 `false` / 空操作 → 启动直接进入主流程，崩溃页隐藏自动上报区域，仅保留本地查看堆栈与上游手动上传按钮 |
| 可选公告挂点 | `SplashActivity` 调 `checkOptionalAnnouncement()`；`SettingGroupActivity`（关于与帮助）与 `SettingsIndex` 经 `optionalAnnouncementEntryLabel(context)` / `optionalAnnouncementEntryDesc(context)` / `openOptionalAnnouncements(context)` 挂接入口 | 返回 `null` / `false` / 空操作 → 不拉取可选公告，设置页不显示对应入口 |
| 可选支持通道与图片扩展头挂点 | `BiliTerminal` 生命周期调 `onAppOptionalColdStart` / `onAppOptionalActivityResumed` / `onAppOptionalActivityPaused`；`SettingMainActivity`、`SettingGroupActivity`、`AboutActivity`、`SettingsIndex` 经 `optionalMainFeedback*` / `optionalMineFeedback*` / `optionalAboutFeedbackGroup*` / `bindOptionalAboutFeedbackEntry` / `optionalFeedbackGroupSections` 挂接可选入口；`ImageRequestPolicy` / `CustomGlideModule` / `GlideUtil` 经 `optionalImageHeaders(url)` 与 `optionalImageHeadersToStrip()` 附加或剥离可选图片头 | 返回 `null` / `false` / 空表 / 空操作 → 设置首页、关于页与分组页不显示对应入口，图片加载仅走常规公开规则 |

私有侧菜单**可以挂多个入口**（26.11.27 起）。公共侧门面按下面的顺序逐个探测，全部缺失时等于「没有私有功能」：

| 私有侧静态方法 | 公共侧怎么用 | 缺失时的回退 |
| --- | --- | --- |
| `menuKeys(): String[]` | 每个 key 挂一项菜单 | 回退到 `menuKey()` 的单入口 |
| `menuLabel(Context, String): String` | 按 key 取该入口显示名 | 回退到 `menuLabel(Context)` |
| `menuActivity(String): Class<*>` | 按 key 取该入口页面 | 回退到 `menuActivity()` |

`menuKeys()` 返回空数组、或数组里只有空串/重复值时，同样按「没提供多入口」处理，走单入口回退——
这样「旧私有库」与「私有库只有一个入口」共用一条路径。带 key 的两个方法各自降一级、互不依赖，
私有侧不要求同时提供三个（只给 `menuKeys()` 时，显示名与页面都会退化成无参版本返回的同一个值，
多个入口看起来会是同一个页面）。

老用户的 `menu_enabled` 里没有可选 key 时，`MenuConfig.loadEnabled` 会走一次迁移把它补进来，
但**只补「从没被保存过状态」的项**：`MenuConfig.saveEnabled` 会给每个可选 key 写一条
`menu_optional_state_<key>`（`"1"` = 用户启用、`"0"` = 用户自己关掉了），`loadEnabled` 见到非空标记就不再回填。
回填位置按 `DEFAULT_ENABLED` 的规范顺序插（`insertAtCanonicalPosition`），**不再追加到末尾**。

> 反馈 118「扫一扫关不掉、永远在菜单最底下」就是旧实现导致的：`loadStoredEnabled` 的严格判据要求
> `OPTIONAL_ITEMS.all { it in parsed }`，用户关掉私有项后存的串必然缺这一项 → 判非法 → 容错分支又把它
> `+ OPTIONAL_ITEMS` 无条件追回末尾，于是每次读都被强制启用。现在容错分支只做「丢未知 key / 去重」，
> 补项统一由 `ensureOptionalItems` 按标记决定，写法与 `ensureExit` / `ensureBangumi` 一致。

菜单图标的命名约定（26.12.05 起）：私有菜单项的图标也不进公共仓库。`MenuActivity.iconFor()` 对表里
不认识的 key 先按 `icon_menu_<key>` 找资源（`resources.getIdentifier`），取不到才回退「更多」——所以私有侧
只要把自己的 `res/drawable/icon_menu_<key>.xml` 一起打进包，菜单就会用它，公共代码里不出现任何私有 key 名。
公共构建里没有这些 drawable，行为与从前完全一致（仍是「更多」那枚三横线）；按钮会给图标叠文字色 tint，
所以私有侧只写一个颜色值即可，亮色主题不用另出一份。

「我的」页图标同一个思路（26.12.06 起）：`MySpaceMenu.iconOf()` 先按 `icon_myspace_<key>` 找资源，取不到
回退 `Item.iconRes`。这一处是 `ImageView` 直接 `setImageResource`、没有 tint，所以私有侧要按仓库的老约定
同时给两份：`private/res/drawable/icon_myspace_<key>.xml` 用 `#EBE0E2`（深色主题），
`private/res/drawable-notnight/icon_myspace_<key>.xml` 用 `#3A3438`（亮色主题）。

## 本地开发

私有源码放在独立的 GitHub **私有仓库**里，仓库根目录就是 `private/` 的内容
（`manifest/` · `res/` · `src/` · `keep.pro`）。本机用 `build_tui.py` 同步，和 CI 的行为一致：

```bash
# 第一次：把私有仓库坐标写进 local.properties（这个文件已 gitignore，和签名配置同一个文件）
python build_tui.py --private-repo <owner/repo> --private-token <只读 PAT> [--private-branch main]

# 之后：同步到 private/（已有内容时会先问要不要覆盖），再照常构建
python build_tui.py --sync-private
python build_tui.py --sync-private --private-force   # 不问了，直接按私有仓库最新内容覆盖
./gradlew.bat :app:assembleDebug
```

TUI 里对应的是 `P 同步私有功能源码` 这一项（行式菜单里是 `[p]`），菜单和构建横幅都会显示
`私有功能：已就位 / 未获取`——没同步时构建出来的就是公开版，不会报错。

> **打包前核对私有仓库**（26.12.16 补）：`private/` 被 gitignore，每个 worktree 各有一份，互不通气；
> 在别的 worktree 同步过，不代表当前目录也是新的。`assembleDebug` / `assembleRelease` 只检查
> `private/src/main/java` 存不存在，不比较私有提交，旧的半成品也能静默编进去。构建带私有功能的包前先跑
> `git -C private log -1 --format='%h %ci %s'` 与 `git -C private status -sb`，确认停在私有
> `origin/main` 且工作区干净；落后时用 `--sync-private --private-force` 同步（会覆盖 `private/` 里
> 未提交的内容，有改动先备份）。只显示「私有功能：已就位」不等于私有源码是最新的。

配置键与 CI 完全同名，读的顺序是**环境变量优先、其次 `local.properties`**：

| 键 | 说明 |
| --- | --- |
| `PRIVATE_FEATURE_REPO` | `owner/repo`（也接受完整 https / `git@` 写法，会被归一化） |
| `PRIVATE_FEATURE_TOKEN` | 只读该私有仓库的细粒度 PAT（Contents: Read）；公开仓库可留空 |
| `PRIVATE_FEATURE_BRANCH` | 可选，默认取私有仓库默认分支 |

同步做的事：`git clone --depth 1` 到 `private.tmp/` → 整体替换 `private/`；日志里的 clone 地址会把
token 抹成 `***`。**只有带了 token 才会删 `.git/`**（CI 那种场景，凭据不能留在磁盘上）；本机靠
凭据管理器鉴权时保留 `.git/`，于是 `private/` 还是一个能继续 commit / push 的仓库。拉下来的目录
里必须有 `src/main/java`，否则视为结构不对并报错（`app/build.gradle` 的 `hasPrivateFeature`
就是按这个路径判断的）。

私有仓库本身在 `zisekongling/BiliTerminal-RE-private`（private），根目录就是 `private/` 的内容。

私有源码并进的是 `:app` 模块，所以**可以直接用 app 的 `R`、`activity.base.*`、`util.*`、`api.*`**，
不需要单独建模块，也不受 library 可见性限制。注意私有代码的包名是
`com.RobinNotBad.BiliClient.feature`，**Kotlin 不会自动解析父包，必须显式
`import com.RobinNotBad.BiliClient.R`**。

`private/` 里只放源码：截图、日志、临时产物一律放 `outputs/`（已 gitignore）。

## 发版注入

`.github/workflows/build-release.yml` 的 `注入可选私有功能源码` 一步：

- 配了 `Secrets.PRIVATE_FEATURE_REPO`（`owner/repo`）与 `Secrets.PRIVATE_FEATURE_TOKEN`
  （只读该私有仓库的细粒度 PAT，Contents: Read）→ 检出到 `private/`，发行包含私有功能；
- 没配 → 打一行 notice 按公开版构建，发版流程照常走完；
- 检出后立刻 `rm -rf private/.git`，避免 token 留在 `.git/config` 里被打进 artifact。

PR 构建（包括 fork 的 PR）拿不到 Secret，因此**永远**是公开版；`ci.yml` 不需要任何改动。

### 第三方凭证（构建期注入，不进仓库）

私有侧有些数据代理需要第三方签发的 `AppId` / `AppSecret`（BGM 数据代理用的
`Secrets.KAZUMI_APPID` / `Secrets.KAZUMI_KEY`；第三方弹幕源用的
`Secrets.DANDANAPI_APPID` / `Secrets.DANDANAPI_KEY`）。和 Kazumi 的做法一致，**只在构建期注入**，
源码、`private/`、文档里都不出现明文：

- CI：`build-release.yml` 的「校验私有功能凭证（未配置则跳过）」一步只打印 notice，
  「构建签名发行 APK」一步把 Secrets 传成同名环境变量；`app/build.gradle` 读环境变量
  （或 `-P` 参数）写进 `BuildConfig`。没配 → 凭证为空串 → 私有侧自动退回旧链路 / 关闭该功能，
  发版照常。
- 本地：`$env:KAZUMI_APPID="…"; $env:KAZUMI_KEY="…"; $env:DANDANAPI_APPID="…"; $env:DANDANAPI_KEY="…"`
  （PowerShell）后照常 `gradlew` / `build_tui.py`；也可以 `-PKAZUMI_APPID=… -PDANDANAPI_APPID=…`。
  值只进 `BuildConfig`，不落任何受版本管理的文件（`local.properties` 不进仓库）。

## 红线

1. `private/` 里的任何内容都不许进公开仓库（靠 `.gitignore` 护栏，不要用 `git add -f`）；
2. 公共侧只能出现「门面 + 条件挂点」，不许出现功能的实现片段（算法、交互流程、数据格式都不行）；
3. 公共文档只描述机制，不写私有功能的实现细节；
4. 私有功能的异常必须被门面吞掉，不能影响公共功能（否则公开构建会连带出问题）；
5. **逆向产物与本地/自建服务器功能一律私有**：
   - 靠逆向官方客户端 / 官方 H5 得到的实现与结论（接口可达性、编码表、字段口径、错误码映射）只能进私有仓库；
   - **任何用到维护者本地/自建服务器的功能**（服务端地址、接口协议、客户端实现、配套单测、运维脚本与部署文档）同样全部转移并写进私有仓库；
   - 公开侧的代码、测试、注释、文档、issue、PR 标题与描述、commit message 一律不许出现相关实现或服务端细节；改名、拆片段、换说法同样算公开。**公开文档已经写明的第三方官方接口不在
   此列**（官方开放平台文档、本仓库 `bilibili-API/` 快照）：照文档实现、不含任何凭据的可以留在公开侧，
   但要在代码注释里写明来路；
6. **不许 fork**：fork 出来的仓库在 GitHub 上一律公开，拿它存这类东西等于没藏；私有仓库是
   独立的私有仓，公开仓只做 upstream 的下游；
7. **私有代码只在发版和本地验证时编译进终端**：公开构建（没有 `private/`）必须与引入本机制之前
   完全一致——同代码、同单测、同 APK；
8. 动到私有功能 / 开源边界的改动**先开分支开发、最后交 PR**（`main` 随时可发版），日常小修仍直接推
   `main`。
