# 把 app/libs 的 so 换成 AktuelleKamera/ijkplayer：收益与风险评估

- 评估对象：<https://github.com/AktuelleKamera/ijkplayer>（fork 自 bilibili/ijkplayer，HEAD `0ed5e6a4`，2026-12-12 抓取）
- 评估范围：本项目 `app/libs/{arm64-v8a,armeabi-v7a,x86}` 下的 `libijkplayer.so` / `libijkffmpeg.so` / `libijksdl.so`
- 性质：只读调研，未改动任何代码、未替换 so、未编译
- 日期：2026-12-12

## 1. 结论摘要

**不建议现在直接替换。** 三条理由：

1. **它不是一个「新播放器」，是同一个 ijkplayer 的重建分支。** 相对上游 master（`30eb9441`）领先 25 个提交，主要动作是把 FFmpeg 从 3.4/4.0 换到 **4.4.8**、把构建链从 NDK r10e/r14b 换到 **r30 Clang**，并补了一批 demux、ARMv6、旧系统兼容的修复。能力边界仍是 ijkplayer，不是另一套架构。
2. **换 = 我们自己编三个 ABI。** 该仓库 **没有任何 Release、没有 tag、没有 CI 产物**（`/releases` 与 `/tags` 均为空数组）。而 26.10.31 我们刚因为「自编译补丁版 so → 包体积暴涨 + 完全播不出来」把整条播放器链路退回 26.10.27 口径，那是本项目唯一一次播放器翻车事故的根因。
3. **收益是渐进式的，且大半与我们当前形态无关。** 真正能落到本项目上的只有三条：FFmpeg 4.4.8 的 demux 修复、三 ABI 版本统一、arm64 的 16 KB 页对齐。其余（Android 1.5+ 兼容、ARMv6、runtime VFP、共享 surface 弹幕叠加、WolfSSL + B 站 CA）在本项目要么用不上，要么不在 ijk 层。

如果目标是「修某个具体播放故障」，**先按 §8 的替代路线做**，多半不需要换仓。

## 2. 换之前的基线（本项目现状）

### 2.1 三个 ABI 现在的版本本就不统一

| ABI | 谁编的 | FFmpeg | libijkffmpeg.so | ijk 三件套合计 |
| --- | --- | --- | --- | --- |
| arm64-v8a | **本项目自建**（NDK r21e，clang 9.0.9） | 4.0（Lavf58.12.100） | 5,288,120 B | 6.21 MB |
| armeabi-v7a | 上游 0.8.8 预编译（GCC 4.9） | 3.4（Lavf57.83.100） | 4,403,976 B | 4.88 MB |
| x86 | 上游 0.8.8 预编译（clang 3.8） | 3.4（Lavf57.83.100） | 6,218,076 B | 7.24 MB |

合计：ijk 三件套 **18.33 MB**，加 `libbrotli.so`（2.20 MB）与 v7a/x86 的 `libndkbitmap.so`（22,712 B），全部原生库 **20.56 MB**。

**这是本评估最重要的一条背景**：同一个视频在手表（arm64，FFmpeg 4.0）和手机（v7a，FFmpeg 3.4）上走的是不同版本的 demuxer/parser，线上问题在另一台设备上未必复现。这个分裂是历史遗留（26.11.01 退回时 arm64 保留了自建那份，v7a/x86 回到上游预编译）。

### 2.2 现状的 16 KB 页问题（已实测）

```text
app/libs/arm64-v8a/libijkplayer.so  PT_LOAD p_align = 0x1000  (4 KB)
```

NDK r21e 产物全部按 4 KB 页对齐。Android 15 起有设备按 16 KB 页运行，此类设备上 dlopen 4 KB 对齐的 so 会失败 → 落进 `IjkNativeLibs.kt` 的 `catch (Throwable)` 降级分支。手表端目前还不受影响，但这是唯一一个「未来必然踩」的技术债。

### 2.3 换 so 不涉及的库

`libbrotli.so`（brotlij，被 `activity/player/PlayerDanmuClientListener.kt:7` 与 `api/UserInfoApi.java:535` 使用）和 `libndkbitmap.so`（DanmakuFlameMaster）**不在 ijkplayer 里**，替换 ijk 时必须原样保留，否则编译通过、运行崩溃。arm64 目前没有 `libndkbitmap.so`，属既有状态。

### 2.4 调用面

- 加载：`app/src/main/java/com/RobinNotBad/BiliClient/player/IjkNativeLibs.kt`（`NATIVE_LIBS` = libijkffmpeg → libijksdl → libijkplayer，`catch Throwable`，失败后进程内锁死）
- 打包：`app/build.gradle:64` 的 `jniLibs.srcDirs = ['libs']`；`:412` 的 `implementation project(path: ':ijkplayer-java')`
- ABI：`app/build.gradle:274-278` 的 splits 只出 `armeabi-v7a` / `arm64-v8a` / `x86`
- 平台：`:86` `minSdk 19`、`:87` `targetSdk 34`；26.11.23 起恢复 Android 4.4 支持
- 当前播放形态：`fnval=1` 合一 MP4 单播放器（DASH 双流与 ExoPlayer 方案已整批退回）

## 3. 这个仓库到底是什么

| 项目 | 事实 |
| --- | --- |
| 关系 | `fork: true`，parent = `bilibili/ijkplayer`，default branch `master` |
| 相对上游 | `30eb9441...master`：**ahead 25 / behind 0**，改动文件 300 个 |
| 许可证 | GPL-2.0（与本项目现有 ijk 血统一致；本仓 LICENSE 为 GPL v3，见 §5.6） |
| 活跃度 | 3 star / 0 fork / 0 open issue；创建 2026-08-23，最后 push 2026-12-12 |
| 发布物 | **无 Release、无 tag、无 CI artifact** |
| 自称定位 | 「BiliClassic fork」，targets Android 1.5+（API 3+） |
| 核心替换 | FFmpeg **4.4.8**（`android/contrib/ffmpeg-4.4.8`，vendored）、SoundTouch 2.3.3、libyuv 1986 |
| 构建链 | NDK **r30** Clang 为主，r10e 做 legacy JNI / API 3 stubs，r27d 做 riscv64 |

### 3.1 25 个提交大致分成五类

| 类别 | 代表提交 | 对本项目是否有意义 |
| --- | --- | --- |
| 构建链迁移 | `a9f4e6e0` NDK r30 + FFmpeg out-of-tree；`cec2fd70` 文档 | 间接（16 KB 页、新工具链） |
| FFmpeg 升级与适配 | `cd04f473` 引入 4.4.8；`34e6ba95` lite 构建开 FLV demuxer；`28e0d5df` 指针与探测签名修正 | **有** |
| 平台兼容 | `06de71c7` 旧版系统属性与 EGL 线程；`0ed5e6a4` WolfSSL 内嵌 B 站 CA | 基本无（我们 minSdk 19，TLS 不走 ijk） |
| 音频 | `0c5e5f3a` OpenSL ES / AudioTrack 缓冲可配 | **有**（手表爆音/卡顿的旋钮） |
| 渲染/工具 | `2e69f375` 共享 surface 弹幕叠加与视频矩形；`41a7353c` benchmark（默认关）；`57554df6` SoundTouch/libyuv | 无（弹幕用 DanmakuFlameMaster，不叠 ijk surface） |

（后 12 条提交因 GitHub API 限流未取到标题，只知数量与 300 个改动文件。）

### 3.2 它「不是」什么

- **不含我们的倍速补丁。** `ijkmedia/ijkplayer/ff_ffplay.c` 的 `compute_target_delay()` 没有 `pf_playback_rate` 缩放逻辑 —— 26.10.30 那个「纯视频流真倍速」补丁不在里面。换它不会解决纯视频流不真倍速的问题。
- **不是 ExoPlayer / Media3 替代方案**，也不解决 DASH 双流的应用层问题。
- **不提供预编译 so**，拿不到「下载即用」。

### 3.3 FFmpeg 配置差异（实测 diff `config/module-lite.sh`）

| 配置项 | 上游 bilibili/ijkplayer | AktuelleKamera fork |
| --- | --- | --- |
| `--enable-demuxer=dash`（MPEG-DASH / MPD） | 无 | **有** |
| `--enable-demuxer=webm_dash_manifest`（WebM DASH） | 有 | 去掉（被 `dash` 顶掉） |
| `--enable-demuxer=live_flv` | 有 | 去掉（并入 `flv`，注释称 IJK prefers the HTTP FLV feed for live rooms） |
| `--enable-decoder=flv` / `vp6f` / `vp8` / `vp9` | 有 | 去掉 |

一句话：fork 用「**dash**」替掉了「**webm_dash_manifest + live_flv + VP8/VP9/FLV1 解码器**」。这是真实的开关差异（不是 README 话术），但方向对本项目不利：换来的 `dash` 我们用不上（见 §4.4），去掉的 WebM/VP9/VP6 本地播放能力是真损失。

## 4. 能带来什么好处

### 4.1 确定能拿到的

1. **FFmpeg 4.4.8。** v7a/x86 从 **3.4** 跨到 4.4（两个大版本），arm64 从 4.0 到 4.4。会碰到的解复用路径里，FLV（fork 专门在 lite 构建里开了 FLV demuxer，`34e6ba95`，说明原版 lite 配置是缺的）、HLS、MOV/MP4（edit list、fragmented）、concat 都受益。对本项目意味着**直播 FLV（http-flv）与 HLS 回退链**的稳定性、`-10000` 类解复用/格式识别失败的概率，有实质改善空间。这类修复无法从 commit message 逐条确认，只能靠实测（见 §7.3）。
2. **三 ABI 版本统一。** 现在 arm64 与 v7a/x86 差一个大版本，换完统一到 4.4.8 + 同一套 `config/module-lite.sh`。对「手表上一个视频播不出来、手机上正常」这类问题的定位价值最高。
3. **16 KB 页对齐（现状实测为 4 KB）。** fork 的 arm64 链接参数带 `-Wl,-z,max-page-size=16384`（`IJK_NDK_R30=1` 分支），直接补上 §2.2 的技术债。
4. **音频缓冲可配。** `0c5e5f3a` 把 OpenSL ES / AudioTrack 缓冲做成配置项；手表小内存设备上「爆音 / 缓冲不足卡顿」目前没有旋钮，这条给了旋钮。
5. **`-Oz` 体积优化 + `c++_static`。** 理论上比现在的 GCC 4.9 预编译产物更小，但 FFmpeg 4.4.8 本身更大，**净效果必须编出来才知道**（见 §5.3）。

### 4.2 可能有、必须实测的

- 起播时延、seek 精度、弱网重连、直播追帧等行为是否改善（无 changelog，只能测）。
- 部分格式（mkv/ts/特殊封装）的兼容性提升。
- 上游 0.8.8 → 4.4.8 之间 ijk 自身累积的修复（fork 基于上游 master，`behind 0`，这部分我们本来就能拿到 —— **注意：这部分不构成「换 fork」的理由，直接 rebase 上游或取上游预编译也能拿到**）。

### 4.3 对本项目基本没用的

- **Android 1.5+ / API 3、ARMv6、runtime VFP 检测**：我们 minSdk 19，最低目标设备是 4.4（API 19），api3 那套 stubs 与 ARMv6 软解优化完全是给古董机准备的，白吃复杂度。
- **mips / mips64 / riscv64 / x86_64**：我们只出三个 ABI。
- **共享 surface 弹幕叠加（`2e69f375`）**：我们的弹幕是 DanmakuFlameMaster 独立 View 叠在 SurfaceView 上，不用 ijk 内建渲染器；要吃到这条得连 Java 层一起换（见 §5.4）。
- **WolfSSL 内嵌 B 站 CA（`0ed5e6a4`）**：我们的 HTTP/TLS 在应用层，媒体流 URL 由应用层取好交给 ijk，ijk 的 TLS 只影响「直接把 https 媒体地址喂给内核」的场景，当前形态用不到。

### 4.4 「他支持 DASH」这条对本项目不成立

这是最容易被误读的一条，单独说明：

- **我们的 DASH 链路里没有 MPD。** `api/PlayerApi.java` 用 `fnval=4048` 拿到的是 B 站 API 的 **JSON**，由 `model/DashData.java` 解析出 `video[]` / `audio[]` / `dolby` / `flac` 各轨的 `baseUrl`。喂给内核的是若干条**独立的 fMP4/mp4 地址**，走 mov demuxer。
- **26.10.30-31 的做法是应用层合流。** DASH 双流用 ExoPlayer 的 `MergingMediaSource` 合成一个时钟（`player/UnifiedDashPlayer.java`，已随退回删除）；IJK 只负责本地视频、直播 HLS、合一 MP4（见 `e65cab73` 的提交说明）。更早一版是「`IjkMediaPlayer` 播视频 + `android.media.MediaPlayer` 播音频」，两套时钟靠每 250ms 采样加偏差超阈值 `seekTo` 硬拉。
- **所以从来没有人把 `.mpd` 交给 ijk。** FFmpeg 的 `dash` demuxer 只在「把 MPD 地址直接 `setDataSource`」时才会被选中，这个入口在本项目里不存在，也没有意义：B 站不返回 MPD 文件，只返回 JSON 里的分轨 URL。
- **当时 DASH 播不了的根因也不在 demuxer。** 是音画不同步 / 音轨不加载 / 听视频模式用 `vn=1` 去解纯视频流报 `-10000` —— 应用层时钟与轨道选择问题。现在播放形态是 `fnval=1` 合一 MP4，DASH 整批退回，暂时根本不在路径上。

结论：**DASH 不构成换 so 的理由**，换成 4.4.8 的 `dash` demuxer 在本项目也没有调用入口。

### 4.4.1 实测补充（2026-12-12）：就算自己造 MPD 也不行

「fork 有 `dash` demuxer，那我们自己把 JSON 拼成 MPD 不就行了」——这条路我实测走不通，证据如下：

- **B 站的 DASH 不是分片清单，是「单文件 + sidx」形态。** 一条真实 `playurl`（未登录，`fnval=4048`，`qn=32`）返回 6 条视频轨 + 3 条音频轨，每轨为 `SegmentBase`：`Initialization` 形如 `0-1085`、`indexRange` 形如 `1086-1633`，**没有 `SegmentTemplate` / `SegmentList`**，也没有 `.mpd`。
- **FFmpeg 的 `dash` demuxer 根本不认 `SegmentBase`。** 我在 ffmpeg 官方仓库逐版核对 `libavformat/dashdec.c`：`n4.0` / `n4.4` / `n5.1` / `n6.0` / `n7.1` / `master` 全文都没有 `SegmentBase`、`indexRange` 的实现（grep 无匹配）。fork 用的 4.4.8 属同一份上游代码。
- **行为实测（桌面 ffmpeg 7.1）**：把两条真实 URL 写成最小 MPD，demuxer 打开了，但日志是 `DASH request for url 'v.m4s', offset 0` —— 它把整个 `BaseURL` 当**一个分段**丢给 mov demuxer，sidx 索引被忽略。也就是说它并不是「按 MPD 分片拉流」，只是「整文件顺序读 + 内层 mov 解析」。
- **签名 URL 还会被改坏。** B 站现在的播放直链带 `upsig` / `uparams` 签名（CDN 响应头 `X-Upsig-Version: 20261118`），`dashdec` 拼 URL 时会吃掉 `?` 里那个空值参数后的 `&`：实测 `?e=ig8euxM=&deadline=...` 被拼成 `?e=ig8euxM=deadline=...`，签名一坏就是 403（复现时 CDN 确实返回 403）。相对路径的 BaseURL 也会被错误地拼到带 query 的父 URL 后面。
- **我们自己的产物里连 `dash` 都没有。** 三个 ABI 的 `libijkffmpeg.so` 里只有 `webm_dash_manifest`（`grep -a` 复核），`dash` demuxer 未编入；也就是说「MPD 路线」现在连入口都没有，而 fork 补上的 `dash` 恰好就是上面这份「不认 SegmentBase、还会改坏签名 URL」的实现。
- **顺带记两条会影响任何内核方案的事实**：`mcdn` 那一类 CDN（`*.edge.mountaintoys.cn`）要求带 `buvid3` / `buvid4` cookie 才给 206，`upos-*.bilivideo.com` 只要 `Referer: https://www.bilibili.com/`；这些 header 必须由播放器**逐请求**带上，而 `dashdec` 拉子分段时用的是另一套连接参数。纯视频轨用 `ffmpeg -i <baseUrl>` 直接播是通的（mov demuxer + HTTP range seek），这也说明单轨没问题，问题全在「两轨合成一个时钟」。

结论强化：**DASH 不但不是换 so 的理由，换成 fork 也解决不了它。** 要让内核吃两条流只有两条路：应用层合流（26.10.30 试过、已退回），或者自己写 C 层的 demuxer / data source（那就不是「换 so」而是「改内核」，工作量与风险都是另一个量级）。

## 5. 代价与风险

### 5.1 必须自己编，且是本项目历史上最贵的一次自建

- 无任何预编译产物；要出 `arm64-v8a` / `armeabi-v7a` / `x86` × 3 个 so。
- 需要 **NDK r30 + r10e（API 3 stubs）+ FFmpeg 4.4.8 out-of-tree**，README 步骤是 Linux 口径；本项目现有脚本（`rebuild_all.sh` / `compile_ffmpeg.sh` / `compile_ijk.sh` / `setup_ndk.sh`）是 **NDK r21e + FFmpeg 4.0** 口径，**不能直接复用**，得重写一版。
- 历史坑有前科：26.10.31 那次自建踩过「NDK 版本选错（需 r14b 而非 r21e）、module 配置、Windows 克隆的 CRLF 与符号链接退化、arm 上 `termios.h` 的 `B0` 与 HEVC `TAB_MVF_PU(B0)` 撞名导致 ffmpeg 编不过（要打补丁）」。换成 r30 是全新的坑面，且这次没有现成补丁。

### 5.2 ABI / 平台口径会变（最容易忽略的一条）

- fork 的 `android/ijkplayer/ijkplayer-arm64/src/main/jni/Application.mk` 在 NDK r30 分支是 **`APP_PLATFORM := android-21`**。我们 `minSdk 19`，26.11.23 刚恢复 4.4 支持。
  - 实际影响有限：4.4 时代的 arm64 设备极少（那时基本是 v7a），而 fork 的 v7a 在 r30 分支用 r10e sysroot、目标 API 8，4.4 上没问题。
  - 但一旦出现「arm64 + API 19/20」的设备，so 会 dlopen 失败 → 只能靠 `IjkNativeLibs` 的降级分支（`shouldUsePlatformMediaPlayer` → 系统 MediaPlayer）。**这条兜底路径本身是否可用，需要单独验证，不能假定。**
- x86：README 只对 arm64/v7a 给了 r30 说明，x86 的平台级别与工具链分支**未验证**，可能编不出来或需要额外适配。

### 5.3 包体积（历史事故点）

- 当前 ijk 三件套 18.33 MB（全原生库 20.56 MB）。
- 26.10.31 的补丁版自建：三 ABI 合计 **23.04 MB**（vs 上游 17.48 MB），直接导致用户投诉「安装包明显变大」。
- fork 有 `-Oz` + `module-lite` + `c++_static`，理论上能压住，但 **FFmpeg 4.4.8 比 3.4/4.0 大，`c++_static` 又会静态带进 libc++**。**没编出来之前任何体积数字都是猜。** 这条必须写成硬验收指标（§7.3 建议 +15% 为红线）。

### 5.4 Java 层不是「只换 so 就完事」

- **只换 so 是可行的**：fork 的 `ijkplayer-java/.../IjkMediaPlayer.java` 与我们 `ijkplayer-java/src/main/java/tv/danmaku/ijk/media/player/IjkMediaPlayer.java` 的 **native 方法声明集合完全一致（各 31 个）**，native 侧同源，JNI 符号对得上。
- **但两份 Java 并不相同**，fork 那份是「旧 Dalvik 兼容」改写版：lambda → 匿名 `IjkLibLoader`、`ParcelFileDescriptor.dup` 拆进 `_HoneycombMr1Compat`、`MEDIA_SET_VIDEO_SAR` 由 private 改 protected、去掉 `SurfaceTexture` / `MediaCodecInfo` / `MediaCodecList` 的 import。
- 要吃到 fork 的新特性（共享 surface 渲染、音频缓冲开关等），**必须连 `:ijkplayer-java` 模块一起换**，而播放器代码直接 `implementation project(path: ':ijkplayer-java')` 并用了不少 `IjkMediaPlayer` API —— 那已经是「换内核 + 换绑定层」的改动面，不再是「换 so」。
- 已确认：**fork 的 Java 没有纯视频倍速修复**，`compute_target_delay()` 未改。

### 5.5 供应链与维护

- 单人 fork、3 star、0 issue、无 CI、无 release、无 changelog。出问题只能自己背，也拿不到稳定的后续修复流。
- 它的演进方向是「复古兼容 + 高版本 NDK 重建」，与本项目「手表端小内存 + 新系统适配」的需求只有部分重叠。

### 5.6 许可证

- ijkplayer 系 GPL-2.0；本仓 `LICENSE` 是 GPL v3（`README.md:10`、`README.md:197` 有声明）。换 so **不改变这个既有口径**（现状已经是 GPL 家族），但发布物里的第三方声明仍需保留，与现在一致。

## 6. 差异对照表

| 维度 | 现状 | 换成 fork 后 | 净效果 |
| --- | --- | --- | --- |
| FFmpeg | arm64 4.0 / v7a·x86 3.4 | 三 ABI 统一 4.4.8 | 明显改善 |
| 16 KB 页 | 4 KB 对齐（实测） | 16 KB 对齐 | 修债 |
| FLV / HLS demux | 3.4 / 4.0 各自的老实现 | 4.4.8 + fork 开 lite FLV | 有改善空间 |
| 音频缓冲可配 | 无旋钮 | 可配 | 有 |
| ijk 上游修复 | 仅到 0.8.8 那代 | 上游 master（behind 0） | 不换 fork 也能拿 |
| 纯视频倍速 | 无（已退回） | **仍无** | 无变化 |
| DASH 播放 | 应用层合流（Exo 已退回），不走内核 demuxer | 多了 `dash` demuxer，但无调用入口，且该 demuxer 不认 B 站的 `SegmentBase` 形态（§4.4.1） | 无实际变化，也不能靠它解决 |
| 本地 WebM/VP9/VP6/FLV1 | 可解（上游带这些解码器） | **解码器被去掉** | 变差 |
| arm64 最低 API | 19（NDK r21 产物） | **21** | 口径后退 |
| 包体积 | 18.33 MB | 未知，历史同类自建 +31% | 主要风险 |
| 获取方式 | 已提交在库 | 自己编 3 ABI | 成本高 |
| 维护性 | 上游预编译 + 一份自建可复现 | 单人 fork，无 CI | 变差 |
| 构建脚本 | r21e + FFmpeg 4.0，可用 | r30 + r10e + 4.4.8，需重写 | 需投入 |

## 7. 如果决定要做：实验方案

> 前提：**不进 main，开分支**；`app/libs` 的替换必须单独一个提交，便于 `git checkout` 回退。

1. **先只做 arm64。** v7a/x86 保持现状。理由：一次换三个 ABI 正是 26.10.31 无法定位的原因；arm64 是手表主路径，收益（16 KB 页、FFmpeg 4.4）也集中在它身上。
2. **构建隔离。** 在 WSL/Linux 或容器里编（README 口径），产物放 `outputs/` 或临时目录，**不直接覆盖 `app/libs`**；确认体积与可加载性后再拷入。
3. **验收（对应仓库三级验证口径）**
   - **L0**：`./gradlew.bat :app:assembleDebug` 通过；记录每 ABI 的 `libijk*.so` 字节数与 APK 总体积。**红线：ijk 三件套总体积涨幅 > 15% 即视为不可接受**（参考 26.10.31 的 +31%）。
   - **L1**（真机 + 日志，可文字读出）：
     - `adb logcat -s IJKMEDIA` 起播不报 `-10000` / `-1004`
     - 运行时打印的 FFmpeg 版本应为 **4.4.8 / Lavf58.76 量级**
     - 五条播放用例：普通投稿 MP4、直播 FLV、HLS 回退、本地 mkv、长按 3x 倍速（**预期仍不真倍速**，此项只确认不回归）
     - 弱网（限速/断网重连）不崩、能恢复
   - **L2**（人工，手表上主观判断）：起播时延、卡顿、爆音、拖动 seek 手感 —— 写交接单，不自己上机硬试。
4. **回退路径**：`git checkout <commit> -- app/libs`；构建脚本与产物按现有口径放 `outputs/`（已 gitignore），不入库。
5. **不建议**在没有 L1 通过前替换 v7a/x86。

## 8. 更便宜的替代路线（建议先做这些）

按「投入从小到大」排：

1. **只升 arm64 到 FFmpeg 4.4.x。** 我们已有 `compile_ffmpeg.sh` / `compile_ijk.sh`（r21e 口径），只需换 FFmpeg tag，风险面 1 个 ABI。三 ABI 分裂问题解决一半。
2. **只想修 16 KB 页**：在现有 arm64 构建里加 `-Wl,-z,max-page-size=16384`，或升到 NDK r27+（原生支持 16 KB），**不必换仓**。
3. **拿上游 master 的 ijk 修复**：fork 是 `behind 0`，我们要的「上游累积修复」直接用上游就能拿，不必依赖这个单人 fork。
4. **如果是某个具体播放故障**：先按 `docs/architecture-map.md` 的 §7.4 / §7.27 / §7.51 / §7.54 定位。历史经验是这类问题多数在应用层（切源、重试、seek、音轨切换），不在内核版本；26.10.30 的结论也是如此（倍速问题根因在 `compute_target_delay()`，与 FFmpeg 版本无关）。

## 9. 事实来源与未验证项

**已验证**

- 仓库存在性、fork 关系、许可证、`ahead 25 / behind 0`、无 release/tag：GitHub API
- README 的构建口径（NDK r30 / r10e / r27d、FFmpeg 4.4.8、`module-lite.sh`、`max-page-size=16384`）
- `ijkplayer-arm64/src/main/jni/Application.mk` 的 `APP_PLATFORM := android-21`
- `ff_ffplay.c` 的 `compute_target_delay()` 无倍速缩放
- `IjkMediaPlayer.java` 两份差异与 31 个 native 声明一致（md5：fork `bad66927921d5895e12e712e8fa42449` / 本仓 `253d0ec2c53d91ee631a8cb909a81c15`）
- 本仓库 so 体积、FFmpeg 版本字符串、arm64 `p_align = 0x1000`
- `dashdec.c` 各版本无 `SegmentBase` 实现：`raw.githubusercontent.com/FFmpeg/FFmpeg/{n4.0,n4.4,n5.1,n6.0,n7.1,master}/libavformat/dashdec.c`（本地 grep 复核）
- 最小 MPD 试播与 URL 拼接行为：桌面 ffmpeg 7.1 实跑，日志 `DASH request for url '...', offset 0`
- 一条真实 `playurl` 的轨道形态（6 视频 + 3 音频、`SegmentBase` 区间）、CDN 的 cookie / Referer 要求、`X-Upsig-Version: 20261118`
- 三个 ABI 的 `libijkffmpeg.so` 只含 `webm_dash_manifest`、不含 `dash`：`grep -a` 复核

**未验证**

- fork 编出来的**实际体积**与**能否编过**（未编译，本评估为只读）
- 起播/解码性能、`-10000` 类故障是否真的减少（需真机实测）
- x86 在 r30 分支下的平台级别与工具链路径
- 第 13–25 个提交的具体内容（GitHub API 限流，仅知数量与 300 个改动文件）
- fork 的 so 在 `arm64 + API 19/20` 上失败后，`shouldUsePlatformMediaPlayer` 兜底是否真的可用

**参考**

- <https://github.com/AktuelleKamera/ijkplayer>
- <https://github.com/bilibili/ijkplayer>
- 本仓历史：`docs/architecture-map.md:814-816`（26.10.31 退回事故与根因）、`docs/review/fix-progress.md:5134`、`:5144`（自编译 so 体积对比与回退）
