# 缓存 / 订阅 / 合集：续播口径统一与最小听歌队列

- 状态：实施中（2026-11-29 起，分五步落地）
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

另有一条独立但相邻的诉求：缓存里的「仅音频」条目现在只能一条一条点，没有连播与随机/循环（#220），#324 里那句「放缓存的音乐不方便」即指此。

## 2. 统一口径（本方案定死，三处共用）

### 2.1 什么算「上次看到」

- 沿用 `LocalVideoProgress`：位置 < 5 秒不记；距结尾 < 5 秒或播完按「看完了」处理，写 0、下次从头。
- 在线与本地共用同一个开关 `player_from_last`（设置文案「从历史位置播放」），不新增开关。
- 外部来源（别的分支的缓存根）只读：不写它的续播位置，但**可以**读出来提示。

### 2.2 标记长什么样

三处（合集页列表项、缓存列表项、订阅详情页）共用同一段文案与同一条判定：

- 有进度：`[上次看到] 12:34 / 45:10`（`strings.xml` 一条格式化串，时间用 `mm:ss` / `h:mm:ss`）。
- 已完成（写 0）：不显示标记。
- 无记录：不显示。

### 2.3 点进去落在哪

- 有记录的条目：起播后 seek 到记录位置，并提示「已从上次的位置播放」。
- 无记录：从头播。
- 位置已失效（文件被删/目录改名/外部根读不到）：不给入口、不显示标记，并清掉这条会话。

## 3. 五步实现

### 第 1 步：让「继续播放」认识缓存

- `PlaySession` **末尾**追加本地字段：`localFolderPath`（缓存视频目录，`.video_meta.json` 所在处）、`localRootTitle`、`localPageIndex`、`localExternalRoot`、`localAudioOnly`。解码沿用 `parts.getOrNull(n)` 兜底，老会话不受影响。
- 不把条目表塞进会话：一条缓存含多个绝对路径，合集十几条就能撞 `SharedPreferences` 的单值上限，而会话是 15 秒一次落盘的。只存定位指针，还原时现场重建。
- 抽出 `util/LocalCacheScanner`：把 `LocalListActivity.scanVideos` 的「一个目录 → `LocalVideo`」逻辑搬出来，副作用（时长探测、音频重封装）改成回调。缓存页与还原共用同一份判据（#307 的教训：同一件事别写两遍）。
- `PlayerApi.buildResumeIntent` 增加本地分支：`type == TYPE_LOCAL` 且目录可读时，直接用 `LocalPlaylistEntry.build(...)` 重建条目并构造播放器 Intent（extras 与缓存页起播同一组），不经过 `JumpToPlayerActivity`。
- 失效即清：还原时读不到目录/媒体文件，返回 null 并 `PlaySessionStore.clear()`。

### 第 2 步：缓存列表标「上次看到」+ 进度

- `LocalVideo` 加**内存**字段（`resumeMs` / `durationMs`），扫描时顺带从 `.video_meta.json` 读归一化位置；不新增落盘文件。
- 文案与判定走 §2.2 的共用纯函数。
- 性能：先全量读并计时，L1 量一版；真慢再退化为可见范围懒读。

### 第 3 步：三处统一

- 合集页：已跑通，只把标记文案与定位判定抽成共用实现，行为不变。
- 缓存页 / 缓存文件夹页：用第 2 步。
- 订阅页：`SubSeasonDetailActivity` 接 `CollectionResumeStore.read(seasonId)`，标「[上次看到]」并定位到那一集；补上 `docs/FEATURES.md` 里「从订阅进入暂不生效」。

### 第 4 步：最小听歌队列

- 前置：先修 #325（仅音频缓存被当成视频播、还能更新弹幕），否则队列建在坏地基上。
- 复用 `PlayQueue`（`PlayQueueSource.LOCAL_CACHE` + 顺序/倒序/随机/单曲循环）与 `audio_only` extra；缓存文件夹页给「播放全部」。
- 这同时补上「还原整条缓存文件夹队列」的能力（`buildResumeIntent` 需要同一套「从目录重建列表」）。

### 第 5 步：收口

- 文档：`docs/FEATURES.md`（续播口径、听歌队列）、`docs/review/fix-progress.md`（台账）。
- 验证：L0 双 flavor 构建 + `testStandardDebugUnitTest` / `testCoexistDebugUnitTest`；L1 看会话落盘文本与标记文本；L2 手感交人。

## 4. 验收

- 播放一条缓存视频到中段退出 → 菜单「继续播放」（需在菜单设置里开启）点进去，回到**这条缓存**的上次位置；改过的目录被删除后，该入口不再出现。
- 缓存列表能直接看到「[上次看到] mm:ss / mm:ss」；看完的那条不再显示。
- 合集页、订阅详情页、缓存列表三处标记样式一致；订阅详情页能定位到上次那一集。
- 仅音频缓存可以连播，且能切顺序/随机/循环。

## 5. 明确不做（避免范围蔓延）

- 不重做「继续播放」的形态（#130 / #149 的诉求另案）：本方案只给它补字段，`MenuConfig.RESUME` 维持默认不显示。
- 不做独立听歌页（`2026-11-13-audio-mode.md` 的 M1：独立音频服务、播放页、歌词、音频焦点）——那是另一个量级的活，本节只解决「缓存里的仅音频能连起来听」。
- 不改在线续播的服务端口径（`last_play_cid` / `last_play_time`）。
