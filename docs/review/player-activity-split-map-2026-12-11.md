# PlayerActivity.kt 拆分地图

> 基线：`main` @ `b6d4a4d0`（2026-12-11）。行号以该提交为准，代码改动后按 `grep -n` 重新定位。
> 性质：**只读分析**。本文不改任何生产代码，只回答「哪些块能搬、哪些必须留、按什么顺序搬」。

## 1. 结论先行

1. 这 13,573 行不是「一个页面」，是 **1 个播放器 Activity（约 5,000 行）+ 8 个可独立成类的功能模块（约 7,200 行）+ 1,350 行字段声明** 叠在同一个类里。
2. **约 1,950 行今天就能搬**（对外只调 0–6 个 Activity 方法、状态内聚）；**约 5,300 行要先定接口再搬**；剩下 **约 5,000 行是真正的播放器骨架，不该搬**。
3. 最大单笔收益是 **SponsorBlock（729 行 / 31 个函数 / 20 个 `sponsor*` 专属字段 / 只外调 5 个方法）**——全类唯一一处「状态已完全内聚、只差一个宿主」的大块。

## 2. 现状数据

| 指标 | 数值 |
| --- | --- |
| 行数 / 字节 | 13,573 行 / 726,870 字节 |
| 函数 | 383 个（`grep fun`）/ 401 个（含嵌套与表达式体） |
| 类字段 | 387 个（354 `var` / 18 `val`，含 companion） |
| 字段声明区 | L251–L1600，1,350 行（代码 494 / 注释 680 / 空行 176） |
| 全仓占比 | app/src 下 .kt 合计 221,940 行 → **6.1%** |
| 第二名 | `service/DownloadService.kt` 3,090 行 |
| 增长 | 12-01（`1c0a22f2`）10,308 行 → 10 天 +3,265 行 |
| 已有判据层 | `player/` 包 30+ 个 `*Policy.kt`，合计 15,105 行 |

`docs/architecture-map.md` §7.4 仍写「166 KB / 3628 行（26.10.10 实测）」，**已过期 3.7 倍**，建议随本次改动一并校正。

## 3. 全量分块表（按行号）

判定图例：**✅ 可外提**（外调 ≤6、字段集中）｜**🟡 改造后外提**（外调 7–17，需先定回调接口）｜**⛔ 必须留**（生命周期 / 核心循环 / UI 树根）。

| 区段 | 行号 | 行数 | 函数 | 触碰字段 | 外调 | 判定 |
| --- | --- | --- | --- | --- | --- | --- |
| getExtras / 返回键 | 1601–1812 | 212 | 4 | 45 | 6 | ⛔ |
| onCreate | 1813–2041 | 229 | 1 | 36 | 34 | ⛔ |
| findview | 2042–2211 | 170 | 2 | 85 | 8 | ⛔ |
| initButtonSlots | 2212–2417 | 206 | 4 | 50 | 11 | ⛔ |
| 锁定停车位 | 2418–2942 | 525 | 14 | 72 | 21 | 🟡 |
| 触摸锁定 | 2943–3202 | 260 | 10 | 21 | 8 | 🟡 |
| 精确空降 | 3203–3348 | 146 | 7 | 25 | 7 | 🟡 |
| 动作按钮 | 3349–3728 | 380 | 17 | 35 | 15 | 🟡 |
| 上下一个 / 建播放器 | 3729–4073 | 345 | 14 | 26 | 11 | ⛔ |
| MPPPrepare | 4074–4532 | 459 | 10 | 58 | 31 | ⛔ |
| progressChange | 4533–4866 | 334 | 7 | 60 | 13 | ⛔ |
| 进度上报 | 4867–5182 | 316 | 12 | 34 | 1 | ✅ |
| 字幕 | 5183–5402 | 220 | 6 | 18 | 0 | ✅ |
| 弹幕加载 | 5403–5790 | 388 | 19 | 39 | 4 | ✅ |
| 缓冲重绘 | 5791–5916 | 126 | 6 | 24 | 11 | 🟡 |
| 看门狗 / 重连 / 换线 | 5917–6623 | 707 | 19 | 66 | 23 | 🟡 |
| 无极调音 | 6624–6917 | 294 | 11 | 31 | 10 | 🟡 |
| 静音 / 音量键 | 6918–7264 | 347 | 17 | 19 | 7 | 🟡 |
| 诊断 / 音频焦点 / 旋转 | 7265–7672 | 408 | 22 | 38 | 14 | 🟡 |
| 服务桥 | 7673–7712 | 40 | 9 | 8 | 3 | ✅ |
| 镜像同步 / 旋转输入 | 7715–7851 | 137 | 5 | 12 | 4 | ✅ |
| 生命周期 | 7852–8161 | 310 | 4 | 39 | 38 | ⛔ |
| MediaSession / 通知 | 8162–8518 | 357 | 11 | 37 | 12 | 🟡 |
| initUI（旧版 UI 树） | 8519–8697 | 179 | 1 | 38 | 19 | ⛔ |
| 弹幕发送 | 8698–8855 | 158 | 3 | 7 | 1 | ✅ |
| 进度条 / seek | 8856–9246 | 391 | 12 | 38 | 12 | 🟡 |
| SponsorBlock | 9247–9975 | 729 | 31 | 43 | 5 | ✅ |
| 手势 | 9976–10516 | 541 | 21 | 50 | 7 | 🟡 |
| 音频轨道 / 仅音频 | 10517–10816 | 300 | 9 | 45 | 13 | 🟡 |
| 电量横幅 | 10817–10952 | 136 | 7 | 17 | 2 | ✅ |
| 事件总线 | 10953–11021 | 69 | 3 | 13 | 6 | ✅ |
| 封面着色 / 高能曲线 | 11022–11150 | 129 | 4 | 12 | 0 | ✅ |
| 队列 / 合集 / 会话 | 11151–11728 | 578 | 23 | 44 | 10 | 🟡 |
| 多P切换 | 11729–12520 | 792 | 23 | 98 | 29 | ⛔ |
| 清晰度 | 12521–12634 | 114 | 2 | 28 | 3 | 🟡 |
| 进度点 | 12635–12790 | 156 | 5 | 12 | 5 | ✅ |
| 互动视频 | 12791–13269 | 479 | 16 | 51 | 17 | 🟡 |
| onPrepared | 13270–13519 | 250 | 2 | 51 | 37 | ⛔ |
| finish / 杂项 | 13520–13574 | 55 | 1 | 7 | 6 | ⛔ |

「外调」= 该块代码里调用、但定义在本块之外的 `PlayerActivity` 方法个数，**它就是外提时要定义的回调接口宽度**。

## 4. 第一梯队：低风险，可直接外提（合计 ≈1,950 行）

### 4.1 字幕（5183–5402，220 行 / 6 函数 / 外调 0）

全类唯一外调为 0 的块：字幕列表、选中项、加载 token、用户关闭开关、`text_subtitle` 视图全在块内。**最适合当第一个试水的块**——搬完没有任何一处需要回调。

目标：`player/SubtitleController.kt`，构造参数 `(activity, ijk: () -> IjkMediaPlayer?)`。

### 4.2 SponsorBlock（9247–9975，729 行 / 31 函数 / 外调 5）

外调只有 5 个：`seekToPosition`、`isPgcPlayback`、`maybeShowSkipGuide`、`refreshAudioOnlyCard`、`refreshViewPointButton`。

20 个专属字段（`sponsorDecider`、`sponsorRawSegments`、`sponsorSessionIgnores`、`sponsorPoiSeen`、`sponsorPoiHighlights`、`sponsorAskSegments`、`sponsorMarkSegments`、`sponsorAskedKeys`、`sponsorFullBadgeCid/Applied/Text`、`localSegmentCid`、`localSegmentIsPgc`、`localSegmentsLoadedDir`、`sponsorSavedMs`、`sponsorLoadCid`、`sponsorSegmentsKey`、`sponsorRetryAfterMs`、`askedSkipKeys`、`skipQuietUntilMs`、`skipDecider`）全部只被本块读写——这是全类**状态边界最干净**的一块。

「算」的部分（`SponsorSkipPolicy.kt`，477 行）早已独立，剩下的是状态机 + 网络 + 徽章 UI，正好补上最后一块。

目标：`player/SponsorSkipController.kt`，构造参数 `(activity, seekTo: (Long) -> Unit, isPgc: () -> Boolean, onGuide: () -> Unit, onBadgeRefresh: () -> Unit)`。

### 4.3 进度上报（4867–5182，316 行 / 外调 1）

外调只有 `isPgcPlayback`。上报节奏、去重、`SharedPreferences` 键都在块内。目标：`player/ProgressReporter.kt`。

### 4.4 弹幕发送（8698–8855，158 行 / 3 函数 / 外调 1）

外调只有 `addDanmaku`（发出去之后回写本地列表）。目标：`player/DanmakuComposer.kt`。

### 4.5 电量横幅 + 事件总线 + 封面着色（136 + 69 + 129 = 334 行）

三个小件，外调分别 2 / 6 / 0，适合一次打包搬走。

- 电量横幅：外调 `applyBatteryDisplay`、`toggleAudioOnlyMode`。
- 事件总线（10953–11021）：外调 6 个转发方法，但**注册与注销必须一起搬**（见 §8.3）。
- 封面着色 / 高能曲线：外调 0，纯 UI + 位图处理。

### 4.6 进度点（12635–12790，156 行 / 外调 5）

外调 `seekToPosition`、`isPgcPlayback`、`markSponsorPoiSeen`、`sponsorCategoryLabel`、`maybeShowSkipGuide`——其中 3 个在 SponsorBlock 搬走后会变成新类的方法，**建议排在 SponsorBlock 之后做**。

### 4.7 服务桥（7673–7712，40 行 / 9 函数 / 外调 3）

体量太小，收益有限；可顺手并进一个 `PlaybackServiceBridge` 对象，或干脆留着。

## 5. 第二梯队：需先定接口再搬（合计 ≈5,300 行）

| 模块 | 行号 | 行数 | 外调 | 目标 | 主要障碍 |
| --- | --- | --- | --- | --- | --- |
| 手势 | 9976–10516 | 541 | 7 | `PlayerGestureController` | 状态已内聚（`swipeSeek*` 12、`longPressSwitch*` 5、`danmakuTap*` 3），但直接吃 `MotionEvent` 与视图尺寸 |
| 音量（调音 + 静音 + 音量键） | 6624–7264 | 641 | 10 + 7 | `PlayerVolumeController` | 分两段（294 + 347），要一起搬才有意义 |
| 锁定（停车位 + 防误触） | 2418–3202 | 785 | 21 + 8 | `PlayerLockController` | 72 个字段，是外提字段数最多的一块 |
| 看门狗 / 重连 / 换线 | 5917–6623 | 707 | 23 | `PlaybackRecoveryController` | 与 `PlayerErrorPolicy`（全文件 35 处引用）耦合最深 |
| 队列 / 合集 / 会话 | 11151–11728 | 578 | 10 | `PlayQueueController` | 依赖 `PlayQueue` / `PlaySessionStore`，属可搬 |
| 互动视频 | 12791–13269 | 479 | 17 | `InteractionVideoController` | 外调多为「换视频」的播放控制，要定义完整播放控制接口 |
| 进度条 / seek | 8856–9246 | 391 | 12 | `PlayerSeekBarController` | SeekBar 控件与 IJK 直连 |
| 动作按钮 | 3349–3728 | 380 | 15 | `PlayerActionCards` | 新版/旧版两套 UI 都要动（见 §8.2） |
| MediaSession / 通知 | 8162–8518 | 357 | 12 | `PlayerMediaSession` | 与生命周期注册强相关，注册/注销必须成对 |
| 音频轨道 / 仅音频 | 10517–10816 | 300 | 13 | `AudioTrackController` | 已有 `LocalAudioTrackPolicy`，剩接线 |
| 弹幕加载 | 5403–5790 | 388 | 4 | 已有 `DanmakuLoadPolicy` + `DanmakuStreamLoader` | 外调仅 4，实际接近 ✅ |
| 缓冲重绘 | 5791–5916 | 126 | 11 | 已有 `PlayerSurfaceRebindPolicy` | 同上 |
| 清晰度 | 12521–12634 | 114 | 3 | 可并进 `PlayerSettingsGroups` | 体量小，不必单独成类 |

## 6. 必须留在 Activity 的部分（合计 ≈5,000 行）

| 区段 | 行号 | 行数 | 留的理由 |
| --- | --- | --- | --- |
| onCreate / 生命周期 | 1813–2041、7852–8161 | 539 | 注册、权限、Intent 入口，天然属于 Activity |
| getExtras | 1601–1812 | 212 | 解析 Intent，搬出去只多一层转发（可把结果装进 data class 减字段） |
| findview / initButtonSlots / initUI | 2042–2417、8519–8697 | 555 | UI 树根，85 个字段在此绑定 |
| MPPPrepare / onPrepared / progressChange | 4074–4866、13270–13519 | 1,043 | 播放器状态机主循环，拆开只会把「一个 500 行的顺序流程」变成「三个类互相回调」 |
| 多P切换 | 11729–12520 | 792 | 触碰 98 个字段（全类 1/4），**事实上的总调度器**；拆它等于拆整个类 |
| 上下一个 / 建播放器 | 3729–4073 | 345 | 播放器实例归属，架构文档明确「实例仍归 PlayerActivity 持有」 |
| finish / 杂项 | 13520–13574 | 55 | — |

## 7. 建议顺序与验证

| 步骤 | 内容 | 预期行数 | 验证 |
| --- | --- | --- | --- |
| 0 | 校正 `architecture-map` §7.4 的过期数字；本文落库 | 13,573（不变） | markdownlint 0 错误 |
| 1 | 字幕 220 行 | → 13,350 | L0 |
| 2 | SponsorBlock 729 行 | → 12,620 | L0 + L1（sponsor 日志） |
| 3 | 进度上报 316 + 进度点 156 | → 12,150 | L0 |
| 4 | 弹幕发送 158 + 电量 136 + 封面 129 | → 11,730 | L0 |
| 5 | MediaSession 357 | → 11,370 | L0 + L1（通知/后台播放） |
| 6 | 手势 541（先定接口） | → 10,830 | L0 + L2（手感） |

全量抽完第一 + 第二梯队后约 **6,300 行**；要到 5,000 行以下必须动 `onPrepared`/`progressChange` 内部拆分，那是另一个量级的工程。

**验证口径**（沿用 `docs/agents/testing.md` 三级）：

- **L0**：`./gradlew.bat :app:assembleDebug` + `./gradlew.bat :app:testStandardDebugUnitTest`，每步必做。
- **L1**：涉及运行时接线（注册/注销、MediaSession、手势分发）时，用 `adb logcat -s "PlayerActivity>*"` 抓对应 tag，确认路径仍被走到；能读日志结论的都算 L1。
- **L2**：手感、观感（手势灵敏度、锁定动画、卡片弹出）写交接单交人工，不在模拟器上硬试。

## 8. 三个必须先想清楚的坑

### 8.1 日志 tag 是诊断契约，不是随手起的名字

全工程 269 处 `Logu.*`，tag 一律 `类名>方法名`；`docs/architecture-map.md:1351` 明确写了这是既有契约，`docs/archive/review/device-test-plan.md` 的 D3-11~D3-14 写死了 `adb logcat -s "PlayerActivity>onPrepared"` / `"PlayerActivity>getExtras"` / `"PlayerActivity>checkStall"`。

**搬出去的类如果直接写 `Logu.i("SponsorSkipController", ...)`，这批排障命令一次性作废。**

两种处理，推荐前者：

1. 把 tag 作为构造参数传入 `"PlayerActivity"`，新类内部仍打 `PlayerActivity>xxx`；
2. 搬完同步改 `architecture-map` 与 `device-test-plan`（成本更高，且会让历史排障记录对不上）。

### 8.2 新旧两套 UI 并存

`PlayerUiSwitch.isNewUiEnabled()` 为真时走 `PlayerNewUiController`（字段 `newPlayerUi`），为假时走 Activity 里的 `initUI` / `initButtonSlots` 手工布局（含圆屏分支 `if (screen_round && !PlayerUiSwitch.isNewUiEnabled())`）。

抽任何 UI 相关块（动作按钮、锁定、电量横幅、卡片）都要**同时看两条路径**，只改一条会留下「新版正常、旧版错位」的隐性回归——而这种回归在默认开启新版 UI 的构建里根本看不见。

### 8.3 注册必须成对搬

BroadcastReceiver（电量）、MediaSession、音频焦点、EventBus、计时器（`cancelAllTimers`）都在 `onCreate`/`onResume` 注册、`onPause`/`onDestroy` 注销。整块搬到新类时，**注册和注销必须一起搬**，否则要么泄漏（注册在 Activity、注销在新类，谁也没执行），要么后台播放被打断。

这类问题在模拟器上不一定复现，真机长时间后台才暴露——属于典型的 L1 抓不到、只能 L2 人工验的坑。

## 9. 明确不做的事

- 不动 `PlayerNewUiController`（2,148 行，是另一个独立问题，别和本次混在一起）。
- 不动 `player/*Policy` 判据层——它已经是对的形态（纯函数 + 单测），拆分只是把「状态与 UI」从 Activity 里请出去。
- 不引入 DI / ViewModel / Retrofit（架构约定：三者都没有，新功能走静态方法 + `org.json`）。
- 不为拆而拆：`getExtras`、`findview`、`onPrepared` 搬出去只会多一层转发。

## 附：本文数据怎么来的

可复核的口径：

- **函数**：按 4 空格缩进的 `fun` 行起头，向后做大括号配对，配对归零处为函数末行。
- **字段**：`^ {4}(private|public|internal|protected)? (lateinit )?(var|val) 名字` 匹配。
- **触碰字段**：在该块文本里出现 `\b字段名\b` 的字段计数（含注释与字符串，故略偏高，作为相对量级使用）。
- **外调**：在该块文本里出现 `方法名(`、且该方法的定义不在本块内的方法计数。
- **区段**：`// ====` / `// ----` 注释标记共 28 个，只覆盖 L602–L7672；L7673 之后到文件尾的 5,902 行**没有任何子标记**，本文的分块是按其内容主题重新切的。
