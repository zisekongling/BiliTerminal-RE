# 缓存 / 订阅 / 合集：续播口径统一与最小听歌队列

- 状态：已实施（2026-11-29 五步全部进 main；观感类事项待 L2 人工验收，见 §4）
- 来源：控制台反馈 #324「求出个单独给缓存视频出个从历史位置播放，有时候放缓存的音乐很不方便」
- 相关：反馈 #309（选集历史）、#220（缓存文件夹随机/循环听歌）、#325（仅音频缓存变视频模式）、#130 / #149（「继续播放」待重做）
- 相关设计：`docs/superpowers/specs/2026-11-13-audio-mode.md`（听歌页，另案，不在本方案范围）

## 1. 现状

续播这件事在本仓库已经有三套实现，彼此不共用口径：

| 场景 | 位置存哪 | 入口 |
| --- | --- | --- |
| 在线投稿 / 番剧 | 服务端观看记录（`last_play_cid` / `last_play_time`） | 点进视频自动续；`MultiPageResumePolicy` 决定续第几 P |
| 本地缓存 | 每个缓存目录的 `.video_meta.json`（`VideoMetaManager`） | 点进缓存条目自动续（与在线共用「从历史位置播放」开关） |
| 合集 / 收藏夹 | `CollectionResumeStore`（`collection_resume_v1_<seasonId>`） | 合集页标「[上次看到]」并滚动定位 |

缺口有三个：

1. **「继续播放」够不到缓存**。`PlaySession` 只记 `aid/cid/epid` 这类 ID，`PlayerApi.buildResumeIntent` 只能交给 `JumpToPlayerActivity` 按 ID 重新取流；本地缓存没有流可取，会话里又没有文件路径，所以本地会话写进去了也还原不出来。
2. **缓存列表看不见「上次看到哪」**。`LocalVideo` 没有进度字段，`CacheListAdapter` 也不画任何标记；位置只在点进去之后才体现。
3. **订阅页完全没有续播**。`SubSeasonDetailActivity` 手里就有 `seasonId`，但没接 `CollectionResumeStore`（`docs/FEATURES.md` 那句「从订阅进入暂不生效」就是这件事）。

三个缺口已于本轮全部补齐（交付见 §6）；这一节保留的是**改前**的事实，用来解释为什么这么改。

另有一条独立但相邻的诉求：缓存里的「仅音频」条目现在只能一条一条点，没有连播与随机/循环（#220），#324 里那句「放缓存的音乐不方便」即指此。

## 2. 统一口径（本方案定死，三处共用）

### 2.1 什么算「上次看到」

- 沿用 `LocalVideoProgress`：位置 < 5 秒不记；距结尾 < 5 秒或播完按「看完了」处理，写 0、下次从头。
- 在线与本地共用同一个开关 `player_from_last`（设置文案「从历史位置播放」），不新增开关。
- 外部来源（别的分支的缓存根）只读：不写它的续播位置，但**可以**读出来提示。

### 2.2 标记长什么样

三处（合集页列表项、缓存列表项、订阅详情页）共用 `util/ResumeMark.kt` 的同一段文案与同一条判定：

- 标题前缀形态（合集页、订阅详情页）：标题前加 `[上次看到]`，用 `TextUtils.concat` 拼——直接拼字符串会把 `showVideoCard` 已经套上的标题颜色 span 丢掉。
- 带进度形态（缓存列表项）：卡片副标题最前面加 `[上次看到] 12:34 / 45:10`；总时长未知时只给位置；多 P 合集套成 `[上次看到] 第N P · 12:34 / 45:10`。
- 已完成（写 0）、无记录：都不显示标记。
- 缓存列表这条跟 `player_from_last` 开关走：关掉开关就不显示，与「点进去会不会续播」保持同一个口径。

### 2.3 点进去落在哪

- 有记录的条目：起播后 seek 到记录位置，并提示「已从上次的位置播放」。
- 无记录：从头播。
- 位置已失效（文件被删/目录改名/外部根读不到）：不给入口、不显示标记，并清掉这条会话。

## 3. 五步实现（按实际落地的写法）

### 第 1 步：让「继续播放」认识缓存

- `PlaySession` **末尾**追加两个字段：`localMediaDir`（正在播的那个媒体文件所在目录）、`localReadOnly`（外部缓存根，只读）。解码沿用 `parts.getOrNull(n)` 兜底，15 / 16 段的旧文本照旧可读。
- 没有按最初设想单独记「根标题 + 页下标 + 仅音频」：多 P 缓存的每一页本来就是独立目录，记下**当前文件所在目录**再原样重扫一遍就够了，页下标与「是不是仅音频」都由重建结果自然得出；少存三个字段就少三处失效可能。
- 不把条目表塞进会话：一条缓存含多个绝对路径，合集十几条就能顶到 `SharedPreferences` 的单值上限，而会话是 15 秒一次落盘的。只存定位指针，还原时现场重建。
- 抽出 `util/LocalCacheScanner`（`scan(root, externalRoot, onlyTitles): ScanResult` 与 `readEntry(videoDir, externalRoot)`），把 `LocalListActivity.scanVideos` 的「一个目录 → `LocalVideo`」逻辑搬出来；副作用（时长探测、音频重封装、合并临时文件转正）改成**收集进 `ScanResult` 由调用方处理**，缓存页与还原共用同一份判据（#307 的教训：同一件事别写两遍）。
- `PlayerApi.buildResumeIntent` 增加本地分支：`type == TYPE_LOCAL` 时交给新类 `player/LocalResumeSource`，用 `LocalCacheScanner.readEntry` + `LocalPlaylistEntry.build` 重建条目并直接构造播放器 Intent（extras 与缓存页起播同一组：`audio_track_url` / `audio_only` / `external_read_only`），**不经过 `JumpToPlayerActivity`**——它进去就按 aid / cid 走网络取流，本地必失败。
- 外部只读的判断用「目录自身路径」当参数交给扫描器（它只用这个参数决定能不能改盘面，不做路径拼接），会话里只留一个布尔位。
- 失效即清：目录不在 / 没有成品媒体 / 条目为空 / 起播抛异常，一律返回 null 并 `PlaySessionStore.clear()`。

### 第 2 步：缓存列表标「上次看到」+ 进度

- `LocalVideo` 加**内存**字段（`resumeMs` / `resumeDurationMs` / `resumePageIndex`），扫描时顺带从每个目录的 `.video_meta.json` 读归一化位置；不新增落盘文件。
- 判定收进 `util/LocalResumeMarkPolicy`：`ofSingle` 走 `LocalVideoProgress.resumeTargetMs`（不足 5 秒不记、距结尾 5 秒内算看完），`pick` 在多 P 合集里取「位置最靠后」的那一页（同位置取小页码）。
- `VideoMetaManager.readResumeMs` 变薄壳，新增 `readResumeMark` 返回位置与总时长，调用方不再各写一遍 5 秒判据。
- 性能：扫描时全量读并打一条「耗时 / 带标记数」日志；400 条量级下没出现可感知延迟，没有退化成可见范围懒读。

### 第 3 步：三处统一

- 文案与拼接收进 `util/ResumeMark.kt`（`prefix` / `withTitle` / `cacheTag`），合集页原先各手写一遍的两处收进它，行为不变；`strings.xml` 的 `uitext_collectioninfoactivity_004` 保留不删（私有仓可能仍引用）。
- `VideoCardAdapter` 加可选 `resumeAid`（默认 0 = 不标）与 `positionOfAid`，只在传入时才画标记，十几个既有调用方零影响。
- 订阅页 `SubSeasonDetailActivity`：`CollectionResumeStore` 新增订阅专用前缀 `sub_season_resume_v1_`（订阅的 `season_id` 与 UP 主合集的 `ugc_season.id` 是两套编号，数值相等会互相覆盖），`saveSubscription` / `readSubscription` 成对；进页面读记录 → 标「[上次看到]」→ `scrollToPosition`，点条目起播时记一次，`onResume` 里只有目标真的变了才重新定位。
- 判定复用 `CollectionResumePolicy.resolveTargetAid`，`fromAid` 传 0：订阅页没有「入口视频」，记录不可信时就是不标不滚。

### 第 4 步：最小听歌队列

- 前置先修 #325：起播缺 `audio_only`（`playVirtualCollection` 从不传），且 `isLocalAudioFile` 只在 `init` 设一次、换条换页从不重算。
- 新增 `util/LocalAudioOnlyPolicy`（`isAudioOnlyFile` / `isAudioOnly` / `countAudioOnly`），判据只认文件名 `audio.m4a`——DASH 那种 `video.mp4` + `audio.m4a` 的双文件页有画面，不算纯音频。
- 缓存页起播统一走 `startLocalCollection`：`playerData.cids` 由空列表改成**与页等长的 0 列表**，队列因此建得起来（`restoreQueueTokenIfMatches` 只比 aid，本地全是 0，同长度即可），顺序 / 倒序 / 随机 / 单曲循环四种模式在缓存夹里真正生效；纯音频起播补 `audio_only`。
- 文件夹长按菜单在纯音频有两条以上时多出「仅音频连播（N 首）」「仅音频随机播放（N 首）」两项，随机那项每次重新洗牌。
- 播放器侧 `doSwitchPage` 按新文件重算是否纯音频：自动进听视频模式，切回普通视频只退「因为文件只有音轨才自动开的」那个，用户手动开的不动；`btn_audio_only` 的可见性跟着走。
- 纯音频条目在单条菜单里不再出现「更新弹幕」「切换清晰度」，批量菜单在所选全是纯音频时也不出现「更新弹幕」。
- 整条文件夹队列的还原没有做成「从目录重建列表」：会话只还原上次播的那一个文件，队列在起播后由播放器按 `pagenames` 与等长 `cids` 自行重建——比在会话里存整条列表稳，也顺带让队列能力第一次对缓存生效。

### 第 5 步：收口

- 文档：`docs/FEATURES.md` 七处（继续播放、缓存续播、缓存标记、连播队列、仅音频连播与随机、订阅续播、三处统一）、`docs/review/fix-progress.md` 台账、本文件与实现对齐。
- 验证：L0 双 flavor 构建 + `testStandardDebugUnitTest` / `testCoexistDebugUnitTest`；L1 看会话落盘文本与标记文本；L2 手感交人（清单见 §4）。

## 4. 验收与验证状态

已由 L0 覆盖（构建 + 单测，这些都是纯函数 / 编解码，跑得过不代表功能可用）：

- `PlaySessionCodec` 本地字段往返、旧 15 / 16 段文本仍可解析（`PlaySessionCodecTest`）。
- 5 秒与结尾 5 秒边界、多 P 合集取哪一页（`LocalResumeMarkPolicyTest`）。
- 纯音频判据：只认 `audio.m4a`、DASH 双文件不算、空条目与空表（`LocalAudioOnlyPolicyTest`）。
- 订阅键与合集键不串台、非法参数不落盘、坏数据当没记录（`CollectionResumeStoreTest` 新增 5 例）。

仍需人工验收（L2）：

1. 播一条缓存到中段退出 → 菜单「继续播放」（需先在菜单设置里开启该项）能回到**这条缓存**的上次位置；把那个缓存目录删掉后，入口不再出现且会话被清。
2. 缓存列表 `[上次看到] 12:34 / 45:10` 在 300×300 方屏 / 圆屏上的排版（和「大小 / 画质」挤同一行时的换行与截断）。
3. 多 P 缓存的「第 N P」是否真指向停下的那一页。
4. 订阅合集详情进页面时自动滚到上次那一集、标题前缀正确；换一集再回来会重新定位。
5. 仅音频连播的顺序 / 随机听感：整夹播完是否停、随机是否真的洗牌、切歌是否换标题。
6. 纯音频起播与换条是否稳定停在听视频模式，切回普通视频是否自动退出。
7. 纯音频连播起播时仍会弹出既有的「已进入虚拟合集：X（共 N 个视频）」toast，文案里写的是「视频」——本轮没有单独换文案，属于已知取舍。

## 5. 明确不做（避免范围蔓延）

- 不重做「继续播放」的形态（#130 / #149 的诉求另案）：本方案只给它补字段，`MenuConfig.RESUME` 维持默认不显示。
  > 26.12.13 补：那个「另案」已落地为 `player/ResumeEntry.kt` 的按内容类型分流（PGC 进详情页、直播看满 5 秒回直播间、投稿与缓存仍直接续播），资格判定抽到 `player/ResumeEligibility.kt`；`MenuConfig.RESUME` 仍默认不显示。见 `docs/FEATURES.md` §1.2 与 `docs/review/fix-progress.md` §1。
- 不做独立听歌页（`2026-11-13-audio-mode.md` 的 M1：独立音频服务、播放页、歌词、音频焦点）——那是另一个量级的活，本节只解决「缓存里的仅音频能连起来听」。
- 不改在线续播的服务端口径（`last_play_cid` / `last_play_time`）。

## 6. 交付记录（2026-11-29）

| 步 | commit | 内容 |
| --- | --- | --- |
| 方案 | `13475fd2` | 本文件 |
| 1a | `7f9153f5` | 抽出 `util/LocalCacheScanner`，`LocalListActivity.scanVideos` 变薄壳 |
| 1b | `e008e716` | `PlaySession` 追加 `localMediaDir` / `localReadOnly`、新增 `player/LocalResumeSource`、`buildResumeIntent` 本地分支、`buildPlaySession` 填目录 |
| 2 | `82e61d21` | 缓存列表标「上次看到」、`LocalResumeMarkPolicy`、`VideoMetaManager.readResumeMark` |
| 3 | `d6e92587` | `util/ResumeMark` 三处统一、`VideoCardAdapter.resumeAid`、订阅页接入续播（`sub_season_resume_v1_`） |
| 4 | `1b2ded7d` | 仅音频连播与随机、修 #325（起播带 `audio_only`、换条重算）、缓存夹队列生效（`cids` 等长 0 列表） |
| 5 | 见本文件所在提交 | `docs/FEATURES.md` 七处、`docs/review/fix-progress.md` 台账、本文件对齐 |
