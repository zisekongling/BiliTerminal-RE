# 播放与视频源插件化规划

> 日期：2026-12-04；源码基线：`f2a666d48f4e82218b5315df3f2e5070b98aa756`（`main`）。
> 状态：只读盘点后的规划，尚未实施。本文的接口名与目录名都是建议，不代表已有代码。
> 目标：第一阶段在 App 内建立可扩展的视频源与播放模块，B 站完整保留为首个内置源；后续才评估外部安装插件。

## 1. 结论与范围

当前不能靠“把 URL 交给另一个播放器”完成插件化。普通播放页把 IJK、取流、清晰度、选集、队列、弹幕、字幕、历史、跳过、后台通知和生命周期放在同一个 Activity；入口又有普通投稿、番剧、直播、本地、外部 URI、短视频等不同时序。

建议按以下顺序解耦：

1. 先建立中立模型、兼容适配和行为回归契约，不改变生产调用。
2. 让 `VideoSource` 负责“标识 → 播放会话 → 重取流/切集/可选能力”，B 站语义留在适配器。
3. 让 `PlaybackEngine` 只负责单个媒体的解码、渲染和基础控制；先适配现有实现，不先换内核。
4. 在普通播放稳定后迁出播放会话协调器，最后替换服务对具体 Activity 的弱引用。
5. 短视频作为独立多实例播放场景迁移，不能把它当普通播放页的一个分支。

本规划不包含：修改 Android 代码、迁移设置存档、安装第三方 APK 插件、更换 IJK、把所有页面改成 Compose，以及首轮把引擎强制迁入 Service。

### 完成定义

- 新增一个内置演示源时，只新增源适配器与所需声明，不改通用引擎，也不在普通播放 Activity 增加该源的 API 分支。
- B 站普通投稿、番剧、直播、本地/缓存、继续播放、短视频及已有可选功能不因解耦被删减。
- 不支持某能力的源不会触发 B 站 API、显示无效按钮或产生假成功；能力缺失有明确降级。
- 旧设置、旧会话、旧 Intent 和继续播放数据仍可读；每一步可独立撤销。

## 2. 当前源码盘点

### 2.1 入口与数据链

| 场景 | 当前链路与关键耦合 | 规划含义 |
| --- | --- | --- |
| 深链 | `util/DeepLinkRoute.kt:20-66` 的目标已是 Video/Bangumi/Live 等，但 `util/DeepLinkDispatcher.kt:34-147` 直接映射到 B 站页面和 ID | 纯 URI 解析可保留；目标执行按 source 分派，不让通用路由认识 B 站详情 API |
| 普通投稿 | `model/VideoInfo.java:198-219` 构造 `PlayerData`；`api/PlayerApi.java:61-75` 进入 `JumpToPlayerActivity`；后者在 `activity/video/JumpToPlayerActivity.kt:91-194` 取流、补进度并选择播放器 | 第一阶段用适配器接住现有 `PlayerData`，不要求业务页面一次性改完 |
| 番剧 | `model/Bangumi.java:93-127` 构造另一类型；`api/PlayerApi.java:449-555` 有独立取流和续播逻辑 | PGC 是 B 站适配器能力，不把 epid/sid 塞进通用 ID |
| 直播 | `activity/live/LiveInfoActivity.kt:216-254` 已先取流，再直接 `PlayerApi.jumpToPlayer` | 新协议必须接受“已解析会话”，不能强制直播重复取流 |
| 本地/外部 URI | `activity/player/ExternalVideoActivity.kt:24-75` 直接启动普通播放页；本地还有独立进度与三轨切页 | 本地是独立内置源；URI 授权、只读状态和文件进度不是 B 站元数据 |
| 播放器内切集/清晰度 | `activity/player/PlayerActivity.kt:8923-8994`、`:5103-5141` 直接再调 `PlayerApi` | 只改中转页不够，切集与重取流必须走同一个源会话接口 |
| 短视频 | `activity/video/ShortVideoFeedSource.kt:33-66` 虽有 feed 接口，但 `:73-150` 仍依赖 B 站 aid/cid；`activity/video/ShortVideoPlayerActivity.kt:614-628` 使用 `IjkPlayerBridge` | feed、预加载、起播门和完播续接独立保留，不能与普通 `PlayQueue` 强行合并 |

目前普通入口至少存在三次映射：`PlayerData` Parcelable → 中转页 → 散装 Intent extras → 播放页字段。证据为 `model/PlayerData.java:130-219`、`api/PlayerApi.java:829-905`、`activity/player/PlayerActivity.kt:1320-1461`。新增字段或毫秒/秒单位处理很容易漏一处。

### 2.2 播放内核与策略

- 普通播放页在 `activity/player/PlayerActivity.kt:196-202` 直接持有 `IjkMediaPlayer`，`:3234-3299` 配置内核，同时管理 Surface、时钟、弹幕、重试、队列和生命周期。
- `player/VideoPlayerCore.kt:40-58` 没有生产调用方，不是现有共同底座。其 `:134-152` 默认选项明确未投产，`:172-228` 事件覆盖不全，`:243-251` 释放是终态；不能直接替换短视频或普通播放。
- `player/IjkPlayerBridge.kt` 只被短视频投产使用，持有该文件的 `PlayerState`/`IjkOption`；`PlayerControlDelegate` 也没有生产调用方。规划不把它们误写成已经统一。
- `player/PlayQueue.kt` 已是有独立语义的纯逻辑组件；随机历史、原始下标、单曲循环与手动下一首要保留，不重写进引擎。

### 2.3 后台服务

`service/PlaybackService.kt:31-50` 说明它不是播放引擎，只负责普通长视频后台/熄屏保活、通知和遥控；`:95-150` 用 `WeakReference<PlayerActivity>` 反查，`:409-414` 从 Activity 组通知快照。短视频不经过它。

服务已有不能回归的系统规避：普通 `startService()` 优先、必要时才回退（`:137-178`），前台义务与 `stopPending`（`:100-117`），通知位置十秒量化（`:86-93`），以及只在实际播放时持 CPU 锁（`:417-463`）。这些先适配、后改归属，不在第一阶段重写为独立 Service 播放器。

### 2.4 设置与功能

- `player/PlayerSettingsGroups.kt:35-59` 已有八组，`:103-150` 统一构建/展开；可以拆“提供方”，不需要重做设置 UI。
- `activity/settings/SettingQualityActivity.kt:45-54` 的 qn 表与 `:102-110` 的账号/VIP 权限说明清晰度是 B 站源策略。
- `activity/settings/SettingChooseResult.kt:20-37` 按列表位置回写，动态源设置必须先改稳定 ID 或固定快照，否则过滤/重排会串项。
- `activity/settings/SettingsIndex.kt:812-830` 与 `activity/base/RefreshListActivity.kt:232-245` 以显示标题定位，不能直接用作插件稳定身份。
- `activity/settings/SettingPlayerUiActivity.kt:403-418` 的布局按钮直接引用设置组 ID；拆组时必须保留旧组 ID 映射。

## 3. 目标架构与依赖方向

第一阶段采用同一 App 进程内的内置模块。先建立包级边界和适配器，仍由 `:app` 一起编译；等依赖方向与回归证据稳定后，再决定是否拆成 Gradle module。当前 `settings.gradle:33-36` 只有 `:app`、`:ijkplayer-java`、`:DanmakuFlameMaster` 和 `:brotlij`，不能第一天把依赖 `app` 内静态 API/工具的实现搬进新 module，再让它反向依赖 `:app`。

下表是目标职责，不是要求一次建齐的工程清单。实施时先使用 `player/contract`、`player/source`、`player/engine`、`player/session` 等包隔离新增代码；现有代码原位适配，不为了目录好看整批移动。若最终物理拆分，宿主只依赖公开接口和源注册点；B 站 API/模型中仍被详情等内容页共用的部分，应先划清共享归属，不能制造 `source-bili ↔ app` 循环依赖。

| 建议模块 | 负责 | 不得依赖 |
| --- | --- | --- |
| `playback-contract` | ID、媒体/流/队列模型、能力描述、引擎与源接口、通用错误/状态；尽量纯 Kotlin | B 站 API、IJK、Activity、`SharedPreferencesUtil` |
| `source-bili` | 普通/PGC/直播适配、取流、B 站可选能力、B 站设置与私有元数据 | 普通播放 Activity、IJK |
| `source-local` | 文件/content URI、外部只读授权、本地队列/进度、缓存媒体与外挂音轨描述 | B 站 API |
| `playback-engine-api` + `engine-ijk` | 单媒体播放、Surface、基础控制、元数据与内核事件 | 视频源、B 站 API、历史/点赞/弹幕接口 |
| `playback-session` | 当前会话、权威进度、重试/换线、切集、队列协调、能力生命周期、会话存取门面 | 具体 B 站 API、具体设置页面 |
| `playback-ui` | 普通播放界面、通用控制/弹幕/字幕渲染、设置展示协议 | 具体源 API；通过能力与扩展动作工作 |
| `app` 宿主 | 注册源与引擎、路由/页面导航、账号/网络/存储/权限门面、前台服务、外部播放器选择 | 不被任何下层模块反向依赖 |

所有新增 Android 模块保持 `minSdk 19`、`compileSdk/targetSdk 34` 与 standard/coexist 同源码双 flavor；不借拆包改变导出组件、备份或明文域名红线。`engine-ijk` 复用现有 `:ijkplayer-java` 与已提交的 ABI 原生库，不在本轮重建 `.so`；通用弹幕 UI 可依赖 `:DanmakuFlameMaster`，但 B 站弹幕获取协议留在源能力内。

建议调用方向：

```text
App 页面/深链/本地入口
        ↓ PlayRequest（含 sourceId 或已解析会话）
SourceRegistry → VideoSource.resolve / refresh / loadEpisode
        ↓ PlaybackSession + SourceCapabilities
PlaybackSessionCoordinator → PlaybackEngine（IJK 适配器）
        ↓只读快照/命令
PlaybackService / 通知 / 播放 UI

源专属弹幕、历史、字幕、互动等 → 源能力对象 → 通用扩展槽/设置入口
```

`playback-contract` 可以包含 Android `Uri` 这类平台类型，但不能包含 B 站模型。若要求纯 JVM 合约，则把 Uri 解析放到 Android 适配层，不为了“纯 Kotlin”复制一套 URI 实现。宿主提供的账号、网络、存储和权限访问以窄接口注入源适配器；接口不暴露通用 Cookie 读写，不把整个 `BiliTerminal.context` 当作插件 API。

`PlayerActivity` 初期仍是界面宿主。先将直接 API/IJK 调用替换为接口调用，再缩小其职责；不会一步把它拆成多个未验证组件。

## 4. 核心协议草案

以下是接口语义与最小字段，不要求逐字采用。Kotlin 新接口可使用 suspend/StateFlow（项目已有协程），实现仍由 `CenterThreadPool`/主线程门面适配，不能把同步网络请求挪到主线程。

### 4.1 请求、媒体与会话

```kotlin
data class MediaRef(
    val sourceId: String,
    val itemId: String,
    val episodeId: String? = null,
    val pageId: String? = null
)

data class PlayRequest(
    val media: MediaRef,
    val queue: List<QueueItem> = emptyList(),
    val startIndex: Int = 0,
    val resume: ResumeHint = ResumeHint.Auto,
    val preferredVariantId: String? = null,
    val resolved: ResolvedPlayback? = null
)

data class ResolvedPlayback(
    val media: MediaRef,
    val title: String,
    val kind: MediaKind,
    val variants: List<StreamVariant>,
    val selectedVariantId: String,
    val capabilities: Set<SourceCapability>,
    val sourceState: SourceSessionState
)
```

- `itemId/episodeId/pageId` 只在所属 source 内有意义，通用层只做相等比较和持久化，不解析为 aid/cid。
- `sourceState` 是不透明、版本化、可大小限制的数据，由源适配器解释；B 站可在此保存 aid/bvid/cid、PGC 维度、作者/账号上下文等。公共层永不读取它。
- `ResumeHint` 区分自动续播、显式定位毫秒、从头开始。`progress` 与 `seekToMs` 不再用两个可互相覆盖的字段隐式表达。
- `ResolvedPlayback` 允许直播和本地直接传入；普通/PGC 可以先只有 `MediaRef`，由源解析。
- `SourceSessionState` 不等同 `PlayerData`。过渡期提供双向兼容映射，旧的 `enterableInfo`、下载候选等不丢；通用会话不得直接持有完整 `VideoInfo`。

### 4.2 流、请求头与错误

```kotlin
data class StreamVariant(
    val id: String,
    val label: String,
    val tracks: List<MediaTrack>,
    val expiresAtMs: Long? = null
)

data class MediaTrack(
    val id: String,
    val role: TrackRole,
    val target: PlaybackTarget
)

interface SourceSession {
    val capabilities: SourceCapabilityProvider
    suspend fun refresh(reason: RefreshReason): ResolvedPlayback
    suspend fun selectVariant(id: String): ResolvedPlayback
    suspend fun resolveEpisode(ref: MediaRef): ResolvedPlayback
    fun retryDecision(failure: PlaybackFailure, attempt: Int): RetryDecision
    fun close()
}

interface VideoSource {
    val descriptor: SourceDescriptor
    fun canHandle(request: PlayRequest): Boolean
    suspend fun open(request: PlayRequest): SourceSession
    fun settings(ownerContext: SettingsOwnerContext): List<SettingContribution>
}
```

`StreamVariant.id` 是源内稳定值，显示名和 B 站 qn 的映射留在源内；不要规定所有源必须使用 16/64/80 等整数。`PlaybackTarget` 应是可判定的数据类型（URL、content Uri、分段或分离轨道描述），而不是让通用层执行源对象的任意回调。`MediaTrack` 要覆盖主 URL、分段、音视频分离、直播候选和本地 Uri；首版无需强制内核直接播 DASH 分离流，由会话层保留现有兼容实现。

请求头不能由源任意注入全局 Cookie。建议由宿主按 `RequestPolicy` 和 URL 计算 headers，内核只看到该次播放的最终结果；B 站现有 `PlayerRequestPolicy` 的域名限制继续有效。日志、通知、跨进程参数和通用持久化不得输出敏感 URL/请求头。

`PlaybackFailure` 区分解析失败、权限/地区限制、网络、源失效、解码、Surface、用户取消；错误不可被当作正常 Completion。重试换线、死 host 记忆和重新取流由会话协调器与源共同决定，引擎只上报错误。

### 4.3 可选能力与扩展动作

通用能力先保持少而明确：`EPISODES`、`VARIANTS`、`PROGRESS_SYNC`、`DANMAKU`、`SUBTITLES`、`LIVE_DANMAKU`、`SEGMENT_MARKERS`、`DOWNLOAD`。点赞、投币、收藏、互动视频、AI 总结等作为 `SourceAction`/专用能力，不膨胀成几十个通用布尔值。

```kotlin
interface SourceCapabilityProvider {
    fun progressReporter(): ProgressReporter?
    fun danmakuProvider(): DanmakuProvider?
    fun subtitleProvider(): SubtitleProvider?
    fun actions(): List<SourceAction>
}

data class SourceAction(
    val id: String,
    val title: String,
    val placement: ActionPlacement,
    val enabled: Boolean
)
```

普通进度同步、B 站弹幕协议、字幕获取、直播 WebSocket、片段标记都有各自生命周期。`SourceSession.capabilities` 与当前媒体绑定，会话切集/关闭时必须同步刷新或取消；能力为空时 UI 不显示或解释不可用，不能继续以 aid/cid=0 调 B 站。扩展动作由当前会话按稳定 action id 执行，结果返回明确的成功/失败/待登录状态，不能只靠按钮点击后自行访问 B 站 API。

按钮继续复用现有 `PlayerButtons` 和布局注册表；通用按钮与源扩展按钮通过稳定 ID/能力门控，不改旧布局 key。

### 4.4 播放引擎

```kotlin
interface PlaybackEngine {
    val state: StateFlow<EngineSnapshot>
    fun prepare(source: EngineSource, config: EngineConfig)
    fun attachSurface(target: SurfaceTarget)
    fun detachSurface()
    fun start()
    fun pause()
    fun seekTo(positionMs: Long)
    fun setSpeed(speed: Float)
    fun setVolume(left: Float, right: Float)
    fun setLooping(looping: Boolean)
    fun release()
}
```

- 引擎只负责当前单媒体，不知道 aid/cid、队列、历史、弹幕加载、自动下一集或通知。
- `EngineSnapshot` 至少含 generation、prepared、实际 playing、buffering、position/duration、宽高/rotation、speed、bufferedPercent、轨道摘要和错误；按需暴露 tcpSpeed 诊断。
- 事件必须带实例/源代次，迟到的 Prepared/Error/Completion 可丢弃。主线程采样仍是权威进度来源，服务/弹幕不直接读 native。
- Surface 首次 ready 才 prepare，重挂只 attach；90/270 旋转、release 线程、短视频 holder 复用语义必须有测试。
- 首版让 `IjkPlaybackEngine` 包住现有 Bridge/普通 IJK 配置，保留逐条 options 适配；`VideoPlayerCore` 只有在补齐生产语义后才能作为实现，不作为架构前提。

### 4.5 会话协调与后台服务

`PlaybackSessionCoordinator` 持有当前 `SourceSession`、引擎、权威进度、当前队列及能力集合。它负责 start/pause/seek、重建保留进度、切集/换清晰度、重试和完播策略；`PlayQueue` 继续负责纯队列计算。

`PlaybackService` 后续只依赖 `PlaybackControl` 与 `PlaybackSnapshot`：

```kotlin
interface PlaybackControl {
    fun play()
    fun pause()
    fun stop()
}

data class PlaybackSnapshot(
    val title: String,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val canReturnToUi: Boolean
)
```

先让普通播放页实现该 facade，再迁到协调器。服务启动、通知、CPU 锁和 Activity 销毁行为不因接口替换改变；本轮不承诺独立进程、进程死后继续播放或 MediaSession 全面重做。

## 5. B 站归属与设置收纳

### 5.1 B 站适配器保留的内容

- aid/bvid/cid、epid/seasonId/seasonType/sub_type、登录 mid 与 uploaderMid；虚拟合集中 cids 装 aid 的特例也留在 B 站队列映射。
- 普通/PGC playurl 参数、回退、qn/accept_quality、直播房间与弹幕上下文、评论/详情/历史/收藏等源 API。
- B 站 Cookie/Referer/UA 与 CDN 白名单策略；私有功能仍只通过 `OptionalFeatures` 等公开门面接入，插件化不是泄露或公开私有实现的理由。
- B 站普通多 P、虚拟合集、PGC 续播、短视频 feed 的源内模型。通用队列只保存 opaque `QueueItem` 和源恢复的 state。

### 5.2 设置分类

| 归属 | 例子 | 处置 |
| --- | --- | --- |
| 通用播放 | 手势、步长、默认循环/连播/倍速/音频/方向、后台开关、通用画面与布局、通用弹幕渲染参数 | 核心提供方管理；能力不满足时禁用或解释 |
| IJK/设备 | Texture/Surface、软硬解、OpenSLES/AudioTrack、设备默认播种 | 仅当前引擎声明支持时展示 |
| B 站源 | qn/Wi-Fi/移动策略、在线人数/高能条、B 站弹幕协议与身份、AI 字幕策略、互动、历史隐私 | 源专属设置页/提供方；旧 key 不变 |
| B 站扩展 | SkipOpEd、SponsorBlock 分类与忽略表、片段标记、缓存质量与刷新 | 独立 Repository 和专用页面，通用层只显示入口/通用片段 |
| 通用下载 | 引擎、并行、存储路径与权限 | 可后独立下载模块，不与播放源混为一层 |
| 详情/内容源 | 点赞、收藏、标签、相关视频、直播游客、推荐 WEB/APP 来源 | 属于内容/详情扩展，不塞进播放内核 |

`PLAYER` 同时代表内置和外部 App 跳转，不是单纯内核枚举；宿主保留“播放器选择”，引擎提供方与外部播放器出口分开建模。

### 5.3 旧设置不迁移

保留 `default` SP、原 key、类型、默认值、旧默认值推导、独立 JSON/Store。注册项建议携带 `settingId`、`owner`、`legacyKey`、能力条件、展示组和打开动作；存储先经兼容门面调用 `SharedPreferencesUtil`。

展示与搜索索引来自同一份贡献，不再双份手抄；`listChoose` 使用稳定 ID/不可变快照回写，不以动态位置定位；旧组 ID 保留给布局编辑器。`SettingSection.extra` 的闭包可用于同进程内置模块，未来外部插件必须改为宿主动作 ID，不能跨进程序列化。

设置 UI 建议为“通用播放 / 当前内核 / 视频源 / B 站”分节。首阶段保留原入口和完整 B 站入口，避免为了分类让老用户找不到设置；不要仅按引擎类型隐藏用户正在使用的源设置。

## 6. 分阶段迁移

每一阶段独立提交、验证、可回退；前一阶段没有验收证据就不扩大范围。

| 阶段 | 改动 | 放行条件与回退 |
| --- | --- | --- |
| 0. 契约与基线 | 固化入口矩阵、Intent/Parcel 字段、两套 options、状态/进度/Surface/服务行为；补必要纯逻辑测试 | 未改生产行为；基线失败先修或明确既有问题 |
| 1. 中立模型与兼容映射 | 先在 `:app` 内新增包级合约、`PlayerData` 双向适配、Intent/会话版本与大小边界；仍走旧链 | golden 映射不丢字段、不丢候选/enterableInfo；开关回旧映射 |
| 2. 引擎接口 | 抽 `IjkPlaybackEngine`，包现有实现；未投产 Core 先补齐再接；生产入口暂不切 | 原 Bridge 和普通 IJK 保持；短视频/长视频配置 golden 一致 |
| 3. B 站与本地源适配 | `VideoSource`/`SourceSession` 先包普通/PGC；统一中转页与播放器内重取流；直播/本地接受已解析输入 | 普通、PGC、直播、本地矩阵通过；任一源可退回旧 `PlayerApi` 路径 |
| 4. 短视频引擎适配 | 只替换 holder 底层引擎，feed、预加载、起播门、回收复用、完播策略不动，不接后台服务 | 多实例、旋转、黑屏、用户暂停恢复通过；恢复 Bridge |
| 5. 普通长视频引擎适配 | 替换裸 IJK 控制面，Activity 暂留全部业务策略 | 时钟、trackInfo、音轨、重试、服务顺序一致；单开关回旧 IJK 控制面 |
| 6. 会话与能力迁移 | 依次抽重试/换线、外挂音轨协调、completion→队列、B 站能力；后台接口最后替换 | 每小项独立验证；禁止错误触发完播，旧会话可恢复；按小项回退 |
| 7. 内置第二源试点 | 选无登录、无 DRM、无需新增网络白名单的本地/测试源验证接口，再讨论在线源 | 不改通用引擎/普通 Activity 加源分支；B 站回归不受损 |
| 8. 外部插件评估（另行立项） | 独立进程/受限 IPC、签名与权限、版本/API 兼容、安装卸载、隔离网络/存储/凭据 | 不是第一阶段的隐含交付，未经安全设计不开放 |

阶段 2 与阶段 3 可在不同工作区并行，但共享合约先合并；阶段 4 不早于引擎适配器完成，阶段 5/6 不抢跑。外部播放器 MTV/凉腕的 Intent、Cookie 和 URI 授权继续由宿主出口适配，不能把它们误当新引擎。

物理拆 Gradle module 不是阶段 1 的验收前提。只有包级依赖检查已证明无反向依赖、相关入口回归通过，才在一个独立小步中移动文件并修改 `settings.gradle`；该步骤不夹带行为修改，失败可整步撤销。

## 7. 验证方案

本轮未执行构建或设备测试；以下是后续每个实施阶段的验收要求。遵循 `docs/agents/testing.md`：L0 每个改动，L1 两轮止损，L2 即时交接，每批不超过 8 条。

### 7.1 L0 静态与纯逻辑

- `./gradlew.bat :app:assembleDebug`、`:app:testStandardDebugUnitTest`；涉及共存差异再跑 `:app:testCoexistDebugUnitTest`；发布前才构建 Release。
- `PlayerData ↔ PlayRequest/ResolvedPlayback` golden：普通/PGC/直播/本地、真实多 P/虚拟合集、候选 URL、下载数据、显式 seek、PGC 维度、毫秒/秒、旧 `PLAYSESSION1`。
- `Parcel` 字段与精简对象、Intent 默认值/缺字段、旧设置键和类型；有 private 与无 private 两种公开构建均独立验证。
- 队列随机 seed/历史/原始下标/单曲循环与手动下一首；进度不重复上报，Error 不进 Completion。
- 设置稳定 ID、同次快照、能力过滤、搜索定位、旧布局组映射；动态项不会回写到别的设置。
- 源能力缺失时无 B 站 API 调用；headers 只在允许的 URL 生成，敏感值不进日志。

### 7.2 L1 设备可观测

- 为会话记录 sourceId、session/generation、切集/换清晰度/重试原因、当前进度；记录不含 Cookie、敏感 URL 或私有响应。
- Surface 首次/重挂 prepare 次数、销毁释放、短视频 holder 回收复用、旧代次回调丢弃、后台启停与 CPU 锁。
- 直播、外部 URI、本地外挂音轨、继续播放、普通/PGC 切集均读取可观测状态；弱网只验证既定重试次数和退避，不以“看起来好了”为结论。
- 两个 flavor、minSdk 19 与主流 Android 版本至少覆盖相关系统路径；不能只凭 JVM 测试断言后台或 native 正常。

### 7.3 L2 人工回归

每阶段只交该阶段受影响的少量项目：

- 普通/PGC：起播、续播、选集、清晰度、切集后弹幕/字幕/历史对应当前集。
- 直播：候选线路、熄屏/回前台、直播弹幕；本地：外部授权、缓存三轨、文件夹连播。
- 短视频：上下滑、回收复用、旋转画面、暂停回来不擅自起播、完播下一条。
- 后台：通知按钮、暂停/关闭、划掉任务、回前台、熄屏听视频；CPU 占用观感只作人工辅助，耗电需另行测量。
- 设置：老用户存档、搜索定位、布局编辑器、圆屏/方屏和仅当前源可用能力。

## 8. 回退与兼容规则

- 回退单位是阶段或单能力，不用“整目录恢复”抹掉后续修复。新增接口先适配，旧路径在过渡期保留并可用构建/运行开关选择。
- 开关默认值先保持旧行为；切换新实现后验证再改默认，不在同一提交同时换实现、删旧路径、改设置默认值。
- 模型与持久化带版本，但旧数据只读升级、必要时保留原值；禁止为“更干净”重写用户设置或会话。
- 切集/换源先冻结当前进度、取消能力任务、递增 generation，再释放引擎；旧事件不得写入新会话。
- 私有功能仍按现有开源边界：公开合约只放门面与通用能力，私有实现不进公开文档、代码、日志或提交说明。
- 第二阶段外部插件若涉及新域名、导出组件、安装权限或跨进程数据，必须另走安全评审，不能从内部接口直接暴露。

## 9. 后续首批实施建议

建议先做阶段 0 + 阶段 1 的一个小切片：普通投稿单 P 的 `PlayerData` 兼容映射和入口字段 golden，再接普通/PGC 源接口。不要先重写 `PlayerActivity`，也不要先引入第二套内核。

开始实施前仍需用户选择第二源的优先级（本地增强、公开测试源或具体在线服务）；具体服务涉及接口、授权和合规边界时再单独确认，不在本规划替用户拍板。

## 10. 文档维护

本文件是未完成迁移的活规划，放在 `docs/superpowers/specs/`。实施后按实际架构更新 `docs/architecture-map.md`，功能变化更新 `docs/FEATURES.md`，完成/剩余项记 `docs/review/fix-progress.md`；本规划完成后按 `docs/agents/docs.md` 回迁仍有效的结论再归档。
