# B 站接口接入常识与风控要点（长期备忘）

> 来源：`docs/archive/watch-optimization-research.md` §10（26.10.04 一手核对），2026-10-10 抽出为独立活文档。
> 用途：改 `api/` 下任何接口前查这里，尤其**错误码语义、风控处置、取流有效期、弹幕协议取舍**。
> 接口字段级快照在 `bilibili-API/`；网络层实现与坑见 `docs/architecture-map.md` §6 与 §7.35。

## 1. 来源与可信度

### 1.1 上游接口字典已永久关停 ⚠️

- `SocialSisterYi/bilibili-API-collect`（20,191★）README 已改为 `# Deprecated` / "本仓库停止维护并永久关停"，并附**律师函**措辞（指控"对非公开 API 及其调用逻辑、参数结构、访问控制及安全认证机制进行系统性收集并传播"），落款 **2026-01-28**；官方文档站 `socialsisteryi.github.io/bilibili-API-collect/` 现返回 404。
  来源：<https://github.com/SocialSisterYi/bilibili-API-collect>、<https://raw.githubusercontent.com/SocialSisterYi/bilibili-API-collect/master/README.md>
- **本项目已经在仓库根目录自带快照 `bilibili-API/`（197 个文件，`docs/` 下 195 篇 md）**，它是关停前的版本。另有贡献者复刻仓库 <https://github.com/pskdje/bilibili-API-collect>（master 同步至 2026-01-25），本文接口路径以这两份快照为准。
- **战略含义**：不要再把"抄现成端点清单"当长期模式。应把本项目**实际依赖的端点、参数、错误码固化为仓库内自有契约文档**，并建立"上游变更 → 快速自检"的机制。另外注意：该文档集为 **CC BY-NC 4.0**，且上游已收到律师函，仓库内自带快照的**合规风险**需要在发布前评估。

### 1.2 来源清单

**接口字典（本文结论的直接依据）**

- bilibili-API-collect（**已永久关停，2026-01-28**）— https://github.com/SocialSisterYi/bilibili-API-collect ；关停说明 https://raw.githubusercontent.com/SocialSisterYi/bilibili-API-collect/master/README.md
- bilibili-API-collect 贡献者复刻（快照 2026-01-25，用于本次接口核对）— https://github.com/pskdje/bilibili-API-collect
- 本仓库自带快照 `bilibili-API/` （关停前版本，197 文件 / 195 篇 md）

**纠偏 / 旁证来源**

- SponsorBlock 官方 README（用于纠偏"是否支持 B 站"）— https://raw.githubusercontent.com/ajayyy/SponsorBlock/master/README.md
- BiliRoaming（已 archived，收到律师函）— https://github.com/yujincheng08/BiliRoaming ；https://m.ithome.com/html/973202.htm
- B 站官方口径（正文可读的少数来源）：官方下载中心 https://app.bilibili.com/ ；腾讯应用宝 https://sj.qq.com/appdetail/tv.danmaku.bili ；小米应用商店 https://app.mi.com/details?id=tv.danmaku.bili
- 说明：`openhome.bilibili.com/doc`、`open-live.bilibili.com/document/`、`www.bilibili.com/blackboard/help.html` 等官方页均为 JS 渲染空壳，**只能读到标题，读不到正文**。
- 本仓库实测：其余结论均标注了 `文件:行号`，可直接核对。（归档文档另收有 Wear OS 官方文档与竞品仓库清单，与接口无关，不在此列出。）
- **B 站官方 Android 客户端静态分析（本地逆向资料，不入库）**：对 `tv.danmaku.bili` 9.15.0 / 9.16.1 的 APK 做 apktool + jadx 反编译后抽取的接口表（574 个 Retrofit 接口类 / 1738 方法、93 个 gRPC 服务 / 743 方法）。产物在本地 `biliapp/`（已被 `.gitignore` 忽略，仓库里看不到），下文凡标「9.16.1 静态分析」的结论都出自它——**是官方实现的事实，不是实测响应**。

### 1.3 可信度分级：哪些是一手实测、哪些是二手/待核实

**一手实测（可直接依赖）**

- §3 第 1~4、8、9 条：全部标注了 `bilibili-API/...md:行号` 原文，可直接核对。
- §3 第 5 条：搜索风控原文（快照 `docs/search/search_request.md:3`）**另加本仓库实测**——`search.bilibili.com/all?keyword=...` 直接返回 `<title>验证码_哔哩哔哩</title>`，确认 Web 页面模拟已不可用。
- §3 第 6 条：快照 `docs/misc/errcode.md` 有更长列表，本文**只逐字核对了 §3 提到的这几条**。
- §3 第 11 条：SponsorBlock 官方 README 全文抓取成功，确认其未提及 B 站。
- §2 速查表三列（登录 / wbi / csrf）：按快照文档逐端点核对。

**二手 / 待核实（用到时须再验）**

- GitHub `RobinNotBad/BiliClient` 返回 404（上游主仓只在 Gitee）；Gitee 无公开 API，`71★ / 1322 commits / 状态「暂停」` 取自网页。
- `Darock-Studio/Darock-Bili`（Apple Watch 版）因匿名 API 限流（HTTP 403）**未能核实**。
- `qingyiwebt/Biliw`、`nonomal/bilibili-for-AppleWatch` 仅见搜索结果中的个位数 star，**未核实**。
- Wear OS 是否存在其他仍在维护的 B 站客户端：**未查到**。
- **「Android 9+ 默认禁止明文 HTTP」未取到可引用的官方原文**：`developer.android.com/privacy-and-security/security-config` 与 `/about/versions/pie/android-9.0-changes-all` 均只读到导航或被截断（入口存在）。本仓库相关的依据只有 `bilibili-API` 快照 README 的"强制使用 https 协议"。
- **SponsorBlock API 正文与"B 站是否被其服务端收录"**：`wiki.sponsor.ajay.app` 抓取失败；其 README 全文未提 B 站 → 只能确认"官方目标平台是 YouTube"，不能确认"B 站被收录"。
- **官方 App 底部 Tab 的具体数量与顺序**：官方页面全是 JS 空壳，商店页仅能确认存在"我的"Tab；归档文档 §7.4 的模块划分是按官方子站与接口域反推的**模块划分**，不是 Tab 顺序断言。
- **动态发布的完整参数取值表**（定时 / 可见范围的字段枚举）：只读到接口与部分字段名，未逐字段核对 `bilibili-API/docs/dynamic/publish.md` 全文。
- **`-352` / `-412` / `-111` 之外的错误码语义**：见上，未逐条核对。
- **标「9.16.1 静态分析」的接口事实**（§3 第 15 条、§6 末尾两条）：来自官方 APK 反编译出的 Retrofit 注解与 Moss 服务桩，**能证明客户端在发什么请求，不能证明服务端对这些请求的响应**。其中 §6 的 `x-bili-gaia-vtoken` 是「官方客户端会带这个头」的事实，本项目发 `batch-deal` 时偶发失败是否真由它引起，**尚未实测复现**——按「用到时须再验」对待。

## 2. 接口速查表（登录 / wbi / csrf 三列）

三列含义：**登录 = 需 SESSDATA；wbi = 需 `w_rid`+`wts`；csrf = 需 `bili_jct`**。

**播放 / 字幕**

| 端点 | 用途 | 登录 | wbi | csrf |
| --- | --- | --- | --- | --- |
| `x/player/wbi/playurl` | 取流（**现行唯一 Web 取流**） | 可选 | 是 | 否 |
| `x/player/wbi/v2` | 字幕 / 章节看点 / 播放器元数据 | 字幕需登录 | 是 | 否 |
| `x/web-interface/view/conclusion/get` | AI 总结：摘要 `summary` + 章节 `outline[].part_outline[]`（秒级时间戳）、AI 字幕 `part_subtitle[]`（见 §20） | **是** | **是** | 否 |
| `bvc.bilivideo.com/pbp/data` | 高能进度条（`step_sec` + `events.default[]`） | 否 | 否 | 否 |
| `x/v2/history/report` | 观看进度上报 | 是 | 否 | 否 |
| `x/web-interface/archive/like`、`coin/add`、`like/triple` | 点赞 / 投币 / 一键三连 | 是（**且需 buvid3**） | 否 | **是** |
| `x/v3/fav/resource/batch-deal` | 收藏 / 取消收藏（`resources` + `add_media_ids` / `del_media_ids`，26.10.23 起唯一写入口） | 是 | 否 | **是** |

**列表 / 内容**

| 端点 | 用途 | 登录 | wbi | csrf |
| --- | --- | --- | --- | --- |
| `x/v2/history/toview`(+`/add` `/del` `/clear`) | 稍后再看 | 是 | 否 | 写操作**是** |
| `x/web-interface/history/cursor`、`x/v2/history` | 历史（游标翻页） | 是 | 否 | 否 |
| `x/web-interface/wbi/index/top/feed/rcmd` | 首页推荐流 | 否 | 是 | 否 |
| `polymer/web-dynamic/v1/feed/all` | 关注动态流 | 是 | 否 | 否 |
| `x/v2/reply/wbi/main` | 新版评论主楼（旧 `x/v2/reply/main` 已废弃） | 是 | **是** | 否 |
| `x/v2/reply/reply`、`x/v2/reply/dialog/cursor` | 楼中楼 / 游标翻页 | 是 | 否 | 否 |
| `x/v2/reply/add`、`/action`、`/hate`、`/report`、`/del`、`/top` | 评论写操作 | 是 | 否 | **是** |
| `pgc/web/timeline`、`pgc/review/user`、`pgc/web/season/section` | 番剧时间表 / 我的追番 / 分集 | 是 | 否 | 否 |
| `pgc/player/web/playurl` | PGC 取流（**必须带 Referer `https://www.bilibili.com`**） | 大会员决定清晰度 | — | — |
| `x/web-interface/wbi/search/all/v2`、`search/type`、`search/square` | 搜索 / 热搜 | 是（Cookies 需足量） | **是** | 否 |
| `s.search.bilibili.com/main/suggest` | 搜索建议（**根字段是 `result.tag[]`，不是 `data`**） | 否 | 否 | 否 |
| `live.bilibili.com/room/v1/Room/get_status_info_by_uids` | 按 uid 查开播状态（开播提醒首选） | 否 | 否 | 否 |
| `live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo` | 直播弹幕 WS 地址 + token | 否 | 否 | 否 |
| `x/report/click/now` | 服务器时间（`data.now` 秒）；**明文 http 可用**（26.10.27 实测 200），给「设备时间不对」提示用，请求不带 Cookie | 否 | 否 | 否 |

## 3. 必须知道的硬约束

1. **`playurl` 取回的 url 有效期 120 分钟**（`bilibili-API/docs/video/videostream_url.md:102`）→ 手表端必须"播放前校验 + 失败重取"，**不能把 url 缓存进离线队列复用**。
2. **FLV 已下线**（同上 `:104`），**分 P 视频只返回单 P url**（`:106`），换 P 必须带对应 `cid` 重新取。
3. **`qn` 在 DASH 格式下无效**（`:117`）；未登录默认 `qn=32`（480P）、登录 `qn=64`（720P）；720P 以上需登录，1080P60/HDR/杜比/会员内容需大会员。
   → **手表端策略**：`fnval=16`（DASH）只取**音频轨 + 低清视频轨**；音频轨最高 192K 正好适合弱网省电；UI 上直说"登录可解锁 720P"。
4. **字幕需要登录**：`x/player/wbi/v2` 的 `data.subtitle.subtitles[]` 在未登录时为空数组，`subtitle_url` 指向 `//aisubtitle.hdslb.com/...`。→ 想把"听视频 + AI 字幕"做成核心体验，**登录是前置条件**。
5. **搜索风控很凶**：`bilibili-API/docs/search/search_request.md:3` 原文——"B站于2022年8月24日更新了搜索api……如果Cookies不足会返回 `-412` 搜索被拦截。**如果没有cookies的话，请在搜索之前先GET一遍 `https://bilibili.com` 以获取cookies**"。
   → 可直接照抄的低成本缓解：**搜索/空间类接口前先"暖一次首页"**。另外实测 `search.bilibili.com/all?keyword=...` 直接返回 `<title>验证码_哔哩哔哩</title>` → 手表端**绝不要走 Web 页面模拟**，并把"需要人工过验证码"当成**不可自动恢复的失败态**，直接给用户提示。
6. **错误码语义（不要硬编码直觉映射）**：`-352` = 风控校验失败（UA 或 wbi 参数不合法）；`-412` = 客户端 IP 被风控拦截；`-111` = csrf 校验失败；`-101` = 账号未登录；**`-403` 在评论场景是"Wbi 签名错误"而非无权限**（`bilibili-API/docs/comment/list.md:867` 原文："Wbi 签名错误时返回 -403 而非 -352"）。
7. **`-352` 与设备指纹是同一件事的两面**：`-352` 时响应体带 `v_voucher`、响应头带 `x-bili-gaia-vvoucher`，处置链路是 `x/gaia-vgate/v1/register` → `/validate` 换 `gaia_vtoken`。**持久化 buvid3/buvid4/UA、不随机换指纹**是根本解法（本项目 §2.4 已做到）。
8. **弹幕协议取舍**：protobuf 版 `x/v2/dm/web/seg.so`（及 wbi 变体、BFS 直链 `i0.hdslb.com/bfs/dm/{data}.bin`）字段丰富但**必须引入 protobuf 运行时并维护 `.proto`**；xml 版 `x/v1/dm/list.so`（**deflate 压缩，必须解压**）与 `comment.bilibili.com/{cid}.xml` 简单。
   → **手表端一屏只显示 3~5 行滚动弹幕，用 xml 即可**，不要为弹幕引入 protobuf 编解码链路；只有要做彩色/高级弹幕/按类型过滤/弹幕点赞数时才值得上 protobuf。
9. **弹幕池是栈语义**：`bilibili-API/docs/danmaku/danmaku_xml.md:3` 原文——"实时弹幕池容量有限（根据视频类型 500-8000 条不等），占满后再发送会使实时弹幕池底部的弹幕压入历史弹幕池（类似于堆栈）"；弹幕池类型 `0 普通 / 1 字幕 / 2 特殊(代码/BAS) / 3 互动池`。
10. **登录方式**：官方扫码登录（Web）为 `passport-login/web/qrcode/generate` + `/poll`；**TV 端另有独立链路** `x/passport-tv-login/qrcode/auth_code` + `/poll`（备用域 `passport.snm0516.aisee.tv`）。→ 手表**无键盘，密码/短信登录不可行**；**TV 端扫码比 Web 端扫码更贴合"无键盘设备授权"的心智模型**，建议手表端引导用户用 TV 端链路的二维码。密码登录还需先取 `passport-login/web/key`（返回 hash 盐 + 公钥，**有效期仅 20 秒**）。
11. **反向纠偏：SponsorBlock 不是 B 站的方案。** SponsorBlock 官方 README 原文定义其目标是"skip sponsor segments in **YouTube** videos"，支持 Invidious，**未提及 bilibili**。→ 本项目的"空降/跳过片头片尾"应走 `view_points` / `pbp/data` / 自建众包，不要引入 SponsorBlock 依赖。
12. **`fnval=1`（非 DASH）取回的是「音视频合一」的 MP4，不是纯视频；它的清晰度天花板就是 720P。**（26.10.13 匿名实测，稿件 `av170001` / `cid=279786`）
    - **实测**：`qn=64&fnval=1&platform=pc` → `durl[0].url` 下回来是 `format=hdmp4`，容器内 **`trak=2`**（`hdlr` 里同时有 `vide` 与 `soun`，且 `mp4a`+`esds` 存在）→ **视频轨 + 音频轨两条**。
    - **对照**：`fnval=16` 的 `dash.video[].baseUrl` 是 `trak=1` 的**纯视频**；`dash.audio[].baseUrl` 是 `trak=1` 的**纯音频**。
    - **降级行为**：用 `fnval=1` 请求 `qn=80` 会被**降级返回 `quality=64`**——1080P 及以上只有 DASH 拿得到。这正是"720P 及以下走非 DASH 老接口"这个分界的来源。
    - **登录态已复核（26.10.31 补测，登录 + 大会员，`mid=591904067`）**：`avid=80433022&cid=137649199&qn=80&fnval=1&fnver=0&platform=pc` → 响应 **`"quality":64`、`"format":"mp4720"`、`accept_description:["高清 720P","流畅 360P"]`、`accept_quality:[64,16]`**，日志 `quality>合一 MP4 档位回填：80 -> 64` → **720P 确实是 `fnval=1` 的硬上限，不因登录/大会员而放开**。倍速播放不再为此换流（26.10.31 终版给 ijkplayer 打了内核补丁，DASH 纯视频流本身就能真倍速，见 `ijkpatch/README.md`），但 `PlayerApi.applyActualQuality()` 仍把响应 `quality` 回填成真实档位，避免界面档位与实际流不一致。
    - **对代码的含义**：`DownloadService` 里「`qn<=64` → `getVideo`（`fnval=1`）取单文件、`useDash=false`」以及「MP4 分支下载完要删掉同目录残留的 `audio.m4a`」都是**正确**的；**反过来把这条流当成"纯视频"再挂一路外部音轨，就会两轨同时出声**（即 §3.13 修的音频重复）。
    - **26.10.25 起下载侧把 DASH 双文件 remux 成单文件**：`util/MediaMerger.kt` 用 `MediaExtractor`（支持分片 MP4 的 `moof`）+ `MediaMuxer` 重封装，产物就是和 `fnval=1` 同形态的双轨 MP4；这不是「把 `fnval=16` 的纯视频当合一文件」，而是容器层真正写入了音频轨。播放侧的外部音轨路径保留给老缓存。
    - **未覆盖**：`platform=html5`（播放侧 mtvPlayer 分支）实测同样是 `trak=2`，与 `pc` 一致；但只测了 1 个稿件、未登录，大会员内容与其它稿件未复验。
    - **播放侧的含义（26.10.30 修「播放器内切不到 1080P」时确认，同日两轮）**：直播之外的播放链路**一律先试 DASH**（`getVideoDash` / `getBangumiDash`，播放器另起一路外部音频），DASH 失败/缺音轨才回退 `fnval=1` 的合一 MP4。低档位也走 DASH 的原因不是「低档只能 DASH 拿」，而是清晰度面板需要 DASH 的完整档位清单：`fnval=1` 会按请求档位裁剪清单，720P 请求只回 `accept_quality:[64,16]`，1080P60/4K 直接消失。**不能只靠"列表里有 1080P 就以为能拿 1080P"**：`accept_quality` 与 `fnval` 无关，`fnval=1` 时它照样列 1080P，只是 `quality` 被降到 64。判据与取流入口见 `player/PlayerStreamPolicy.kt`、`player/QualityAccessPolicy.kt` 与 `PlayerApi.getPlaybackVideo/getPlaybackBangumi`（`docs/architecture-map.md` §7.57）。
    - **26.11.01 回退后播放侧回到「单路合一 MP4」**：26.10.31 末引入的 ExoPlayer 统一时钟与 ijkplayer 内核补丁在 26.11.01 整套撤回（§六十四），`PlayerApi` 恢复只取 `fnval=1` 的 `durl[0]`——26.11.04 实测播放请求是 `fnval=1&qn=16`、响应 `format:"mp4"` + `durl[]`，清晰度天花板因此回到 720P。上面那条「一律先 DASH」是 26.10.30~31 的中间态结论，别照着它改代码。
    - **直链的 CDN 防盗链只要 Referer、不要 Cookie（26.11.04 实测）**：`playurl` 高峰会把 `durl[].url` 调度到 mcdn/PCDN 边缘节点，host 形如 `r5uw39t.edge.mountaintoys.cn:4483`（`os=mcdn&og=cos&mcdnid=…&upsig=…`），**不在 `bilibili.com` / `bilivideo.com` / `hdslb.com` 任何白名单里**，但它照样强制 `Referer: https://www.bilibili.com/`：同一 URL 只发 `Range: bytes=0-1023` → **403**（openresty 页），补上 Referer → **206** + MP4 字节（`ftypisom…avc1`）。缺 Referer 时 IJK 报 `-10000`，用户看到的就是「部分视频播放时报错」。**Cookie 不是必需**——URL 自带 `upsig` 签名，别把它当第三方源，也别为了防盗链把 Cookie 一起发出去；判据实现见 `player/PlayerRequestPolicy.kt`（§六十九）。
    - **`qn` 仍然决定「清单宽度」（26.10.30 实测）**：`qn` 在 DASH 下不决定返回哪条流，但决定服务端把哪些档位写进 `accept_quality` / `dash` 流列表。`qn=64` 请求只回 `[64,16]`，`qn=127` 才回完整档位；所以播放侧取流固定用 `qn=127`（`PlayerApi.QN_REQUEST_MAX`），真正播哪档由 `DashData.getVideoStream(playerData.qn)` 选。下载侧 `QualityChooserActivity` 早就是这个做法。
    - **4K（120）是否下发由大会员权限决定**：匿名请求 `qn=127&fnval=4048&fourk=1` 实测只回 `accept_quality:[116,80,64,32,16]`，**响应里连 120 都没有**（`fnval=4048` 已含 128/4K 位、`fourk=1` 也带了）。即「列表里没有 4K」不是参数错误，而是账号权限过滤；播放器对没权限账号补一个锁定提示位（见 §7.57），**4K 流本身只能用大会员账号验证**。
13. **搜索排序只长在「分类搜索」上，聚合搜索没有**（26.10.24 加搜索排序时核实）：`wbi/search/all/v2` 只接受 `keyword`（`bilibili-API/docs/search/search_request.md:21-27`），`order` 是 `wbi/search/type` 的参数——视频/专栏 `totalrank`（默认）/ `click` / `pubdate` / `dm` / `stow` / `scores`（专栏另有 `attention`），直播间 `online` / `live_time`，用户 `0` / `fans` / `level`（`:598`）。
    - **没有「最多点赞」**：视频搜索不支持按点赞数排序，别照用户口吻去拼一个不存在的值。
    - **要排序就得换接口**：本项目视频分类选「综合」时仍走 `all/v2`（它会把番剧结果混进第一页），选其余档位改走 `search/type?search_type=video&order=…`（不混番剧；条目字段与聚合结果同构，解析共用 `SearchApi.parseVideoEntry`）。
    - **`seid` 两条接口都会回**：`search/type` 的响应同样带 `data.seid`，`SearchApi.searchType` 已写回缓存，不会因为不再调 `all/v2` 而丢 `seid`。
    - **风控降级的形态要认出来**（26.10.24 实测）：降级时 `code` 仍是 **0**，`data` 里**既没有 `result` 也没有 `seid`**，只有一个 `v_voucher`——`{"code":0,"message":"OK","data":{"v_voucher":"voucher_…"}}`。**别把它当成"没有搜索结果"**：以前 `SearchApi` 返回 null、页面只剩空列表，看着像排序参数拼错了（用户就是这么报的）。判据只认 `v_voucher`——**真没结果的搜索照样带 `result`**（数组可能为空），不能因为 `result` 为空就报风控。遇到它时走 §3.14 的旧接口回退。
14. **搜索被风控时，旧接口（不带 wbi 签名）仍然可用——这是本仓库的一条实测逃生路**（26.10.24 验证）：
    - **现象**：短时间里连着切排序/换关键词，`wbi/search/type` 会开始回 §3.13 那种 `{"code":0,"data":{"v_voucher":"voucher_…"}}` 空壳（`code` 是 **0**，不是 `-412`）。同一条 URL 形状在冷却几十秒后自己恢复正常，所以**先别怀疑参数拼错**。
    - **逃生路**：把同一个请求打到**旧接口**（文档里标着"旧链接"的那条）——`https://api.bilibili.com/x/web-interface/search/type`（聚合搜索是 `.../search/all/v2`），**不带 `w_rid`/`wts` 签名、不带 `seid`**，实测照样 200：
      - `search_type=video&keyword=linux&order=click&page=1` → 20 条，`play` 严格降序（7972105 → 5017479 → 4438614 → …），说明**旧接口同样吃 `order`**；
      - 换成之前被风控挡下的中文长关键词（`linux操作系统零基础到入门` + `order=click`）→ 同样 20 条、同样降序。
    - **客户端做法**（`SearchApi.search` / `searchType`）：先走 wbi；落在**三种风控形态**任一上才退到旧接口再打一次——`v_voucher` 空壳、`code` 是 `-412`/`-352`、或请求层直接失败（风控回 HTML 拦截页 / 非 JSON 内容）；旧接口**也**拿不到才抛 `SearchApi.RiskControlException`（真断网时上抛原来的网络异常，不诬陷成风控），页面据此把排序按钮画成「因B站风控不可用」、点击提示「请稍候再试」并真的重试一次（见 `docs/review/fix-progress.md` §3.62）。
    - **别把它当长期方案**：旧接口是上游标了"旧链接"的地址，随时可能下线；回退只用来兜住"这一下搜不出来"，不要为了绕风控把主链路整体切过去。
    - **回退只发一次，不走任何重试**：`NetWorkUtil.getJson` 对 `-352`/`-412` 会重试到 `api_retry_max_times`（默认 5 次），`get()` 对 `<!doctype html>` 也会重试同样次数——而风控页恰恰常是 HTML。回退请求再走一遍就是「一次搜索最多 10 个请求」，只会把限流拖得更久（26.10.24 审查指出）。所以回退用新增的 `NetWorkUtil.getJsonOnce()`：它**直连一次**，连 doctype 重试都跳过；主链路的重试行为不变。
    - **旧接口的其它错误码不能当成"没有结果"**：`-400` 之类的非零 `code` 现在会抛 `SearchApi.SearchException`（带服务端错误码，`ApiErrorText.opFailed`），页面弹出来；只有 `code == 0` 且确实没有 `result` 才算"搜不到"。

15. **官方客户端的搜索主链路已经不在 REST 上了**（B 站 9.16.1 客户端静态分析，26.10.25 记录）：`grpc.biliapi.net` 上的 `bilibili.polymer.app.search.v1.Search` 提供 `SearchAll` / `SearchByType` / `SearchOGV` / `SearchComic` / `SearchReserve` / `SearchAddReserve` / `SearchDelReserve` / `SearchReserveCancel` 八个方法，`bilibili.app.interfaces.v1.Search` 另有 `Search` / `DefaultWords` / `Suggest3`；而官方 APK 的 574 个 Retrofit 接口类里**一条 `search/type` 都没有**。
    - **对本项目的含义**：我们（和所有第三方）还在用的 `wbi/search/{all/v2,type}` 是官方**已经弃用**的路径，风控压这条上并不奇怪——§3.13/§3.14 记的「短时间连切排序就被拦」正是这个背景。
    - **所以「退旧接口」只是兜底，不是长期方案**：真要摆脱风控得走 gRPC，但那要引入 moss/protobuf 运行时，与 `AGENTS.md`「不轻易引入新第三方库」冲突，暂不做。
    - **搜索建议同代际**：本项目走的是 `s.search.bilibili.com/main/suggest`（老独立域名），官方对应的是 gRPC `Search/Suggest3` 与 `Search/DefaultWords`。它目前仍然可用，没有风控表现，所以不急着换。

## 4. 按接口可行性收敛的「值得做 / 不值得做」

> 下表是 **26.10.04 的接口可行性判断**，不是最终产品裁决。用户裁决与此表有三处相反，以归档文档 `docs/archive/watch-optimization-research.md` §12 台账为准：① 「关注主播开播提醒」裁为**无计划**；② 漫画裁为**不做**（追漫列表无接口）；③ 「收藏夹批量整理」「发布动态/评论/弹幕」裁为**想要实现**（"需要输入"不构成否决理由），其中多项已落地。

**值得做（且本项目的接口基础已经具备）：**

| 方向 | 为什么 | 本项目现状 |
| --- | --- | --- |
| 稍后再看队列 | 本质是离线播放队列，无键盘 + 弱网点播 + 碎片时间三件事同时满足 | ✅ 列表/增删已有（`api/WatchLaterApi.java:23,48,59`），仅缺"未看完"分组 |
| 历史续播 | "打开就接着看/听" | ✅ 已有（`api/HistoryApi.java:37,174,257` + PGC 专用心跳） |
| 后台听视频 + AI 字幕 | 圆屏天生适合"一屏一句"；音频轨省流省电 | ✅ 听视频、字幕、AI 字幕已有；**缺的是二者组合的"车载/播客式"体验打磨** |
| 私信通知 + 速回 | 手表最强场景 | ✅ 文本收发已有；缺通知栏速回、发图、折叠消息 |
| 关注主播开播提醒 | 接口免登录、一屏一条 | ❌ 未做，**高价值低成本** |
| 收藏/投币/一键三连快捷操作 | 播放中一个手势完成 | ✅ 已有（注意 §5.1 的 csrf 问题） |
| 榜单（热门/排行/每周必看） | 有限枚举、无输入需求 | ✅ 已有 |
| 追番更新提醒 | "今天更了什么"一屏可读完 | ✅ 时间表已有，缺提醒 |

**明确不值得做**：创作中心、会员购、漫画、课堂、发布动态/评论/弹幕（需输入）、礼物面板/舰长榜（涉消费决策）、收藏夹批量整理、关注/粉丝列表管理、登录密码/短信、风纪委员与入站考试。

**一个额外结论**：从接口可行性看，**腕上场景的终点不是"把 B 站功能搬过来"，而是"把 B 站内容变成一条可离线消费的队列"**——稍后再看 + 历史续播 + 音频轨 + AI 字幕，这四样凑齐就是手表上最完整的产品形态，其余都是锦上添花。

## 5. UGC 合集（`ugc_season`）与收藏夹的归属探测（26.10.15 实测）

**问题**：在收藏夹里怎么知道"这条视频属于某个 UP 的合集"？结论是**列表接口不给，只能逐条反查**。

- `x/v3/fav/resource/list` 的单条 media 字段（实测全集）：`attr / bv_id / bvid / cnt_info / cover / ctime / duration / fav_time / id / intro / link / media_list_link / ogv / page / pubtime / season / title / type / ugc / upper`。
  - **没有 `ugc_season`**；`season` 字段存在但**恒为 null**（那是 OGV/番剧用的，不是 UGC 合集）。
  - 顺带两个**目前没解析、但有用**的字段：`ugc.first_cid`（该视频首个 cid）、`page`（分P 数）。解析 `ugc.first_cid` 可以让"收藏夹虚拟合集"切集时省掉一次 `view?aid=` 反查。
- 只能对每条调 `x/web-interface/view?aid=` 看 `data.ugc_season` 是否存在。**命中率不低**：默认收藏夹第 1 页 20 条里 **6 条**在合集里（30%）。
- `view?aid=` 的 `ugc_season` **带完整剧集**（实测 `ep_count=336`，`sections[].episodes[]` 也正好 336 条，分 9 节），且每条 episode 带 `aid`/`cid`/`title` —— 所以**一次请求就能拿到整个合集的官方顺序与真 cid**，足以直接构造播放列表。
- **但响应体很大**：上述 336 集那个 `view` 响应 **494 KB**。→ 收藏夹列表层逐条预取合集归属不可行（20 条最坏 ~10MB，手表弱网不能接受）。要探测就**按需探测**（用户主动要，或只对当前可见的几条懒加载）。
- 本项目已有的解析可直接复用：`api/VideoInfoApi.java` 的 `analyzeUgcSeason` → `model/Collection`（`sections[].episodes[]`，`Collection.Episode` 有 `aid`/`cid`/`title`）。合集详情页入口见 `docs/architecture-map.md` §7.38。

## 6. 收藏夹：写接口代际、上限字段与默认夹识别（26.10.16 实测 / 26.10.23 迁移）

**代际结论（26.10.23）**：收藏夹读写已整体迁到 `x/v3/fav/*`，老接口全部不再调用。

- 读收藏夹列表：`GET x/v3/fav/folder/created/list?up_mid=&pn=&ps=100`（自己/他人同一接口，按 `has_more` 分页）。每项 `id` 就是 media_id、`fid` 只是展示用的旧 id、`attr` bit0=1 私密 / bit1=0 默认、`cover` 直接给。
- 读收藏夹内容：`GET x/v3/fav/resource/list?media_id=&platform=web&pn=&ps=20&order=`（`order` 取 `mtime`/`view`/`pubtime`）。
- 写收藏/取消/多选删除：统一 `POST x/v3/fav/resource/batch-deal`，form `resources`（`{内容id}:{内容类型}` 逗号串）+ `add_media_ids` + `del_media_ids` + `csrf`（可同时加/删）。
- **`resources` 的类型位不只是 `2`**（26.10.29 核实 `bilibili-API/docs/fav/action.md`）：`2`=视频稿件（id 用 avid）、`12`=音频（auid）、`21`=视频合集（合集 id）。`x/v3/fav/resource/list` 每条 media 的 `type` 字段就是它，所以删除音频/合集收藏必须按真实类型拼，不能一律写 `:2`。本项目 `FavoriteApi.normalizeFavType()` 只放行 2/12/21，其余回落 2；`VideoCard.favType` 承载该值（`buildResources` 按卡片类型拼串）。
- 清空夹内失效：`POST x/v3/fav/resource/clean`，form 只有 `media_id` + `csrf`，成功 `{code:0,message:"0",ttl:1,data:0}`——**`data` 是 0 而不是清理条数**，服务端不告诉清了几条；本项目的接口快照里**没有** `folder/clean-state` 章节，所以不做「可清理数量」预检（26.10.29 已接入，见 `FavoriteApi.cleanInvalidResources`）。tab 级全量清理是 `x/v3/fav/tab/clean_invalid`，仍未接。
- 已弃用（本项目不再调用）：`space.bilibili.com/ajax/fav/getBoxList`、`x/space/fav/arc`、`medialist/gateway/coll/resource/deal`、`medialist/gateway/coll/resource/batch/del`、`x/v3/fav/resource/batch-del`、`x/v3/fav/resource/deal`。**注意**：官方文档里专门有一条「批量删除内容」`x/v3/fav/resource/batch-del`（form `resources`+`media_id`+`platform=web`+`csrf`），能力与 `batch-deal` 的删除半边重复，本项目继续走 `batch-deal`，不引入它。
- 图文收藏：`x/polymer/web-dynamic/v1/opus/feed/fav`（`page_size=20&page=`，`items[].cover` 是对象 `{url}`），旧 `x/polymer/web-dynamic/v1/opus/favlist` 仅兜底。

**上限字段的坑（26.10.16 历史，迁移后已不存在）**：老 `getBoxList` 对自建收藏夹恒返回 `max_count = 999`（实际上限 1000），「我的收藏夹」页因此显示过 `1000/999`；v3 系（`created/list`、`list-all`）**完全不返回上限**。现在上限按服务端约定本地算：默认收藏夹 50000、自建 1000（`FavoriteApi.maxCountOf()`）；默认收藏夹用 `attr & 2 == 0` 判断（不再用 `index == 0`，`index` 判据只对已删除的 `getBoxList` 成立）。详见 `docs/architecture-map.md` §7.34。

**已知但未接的收藏接口**（逐条能力表见 `docs/FEATURES.md` §8.5）：`x/v3/fav/resource/sort`（夹内手动排序）、`x/v3/fav/folder/sort`（收藏夹本身排序）、`x/v3/fav/tab/clean_invalid`（清理所有夹的失效）、`x/v3/fav/thump/up`、`x/v3/fav/tab/report`、`resource/infos|ids`、`folder/space|space/v2|whitelist`、`x/v3/fav/tab` 族、`x/v3/fav/season/unfav`。前两个需 APP 签名（`appkey` + `ts` + `sign = md5(query + appsec)`）。

**批量写接口要带 `x-bili-gaia-vtoken`**（9.16.1 客户端静态分析）：`POST x/v3/fav/resource/batch-deal` 的请求头里有一个人机校验 token（`BiliApiException.mCode == 11211` 时官方客户端会单独处理、不弹通用错误）。这个 token 由风控链路下发，第三方拿不到——所以本项目走 `batch-deal` 时**偶发失败要优先怀疑它**，退路是逐条打 `x/v3/fav/resource/deal`（官方也保留着这条）。单条 `deal` 不需要该头。

## 7. 评论区翻译：Index-Translate（默认）与 gRPC `TranslateReply`（26.12.08 更新）

评论区「文A」按钮已于 26.12.08 重新开放（`ReplyTranslateApi.UI_ENABLED = true`，UI 显隐改由设置页「评论区翻译」`TranslatePrefs.isReplyTranslateEnabled()` 控制，默认开），UI 见 `adapter/ReplyAdapter.kt`（按条懒翻译，点击翻译、再点收起）。目前支持两套免登录引擎，可在「设置 → 内容与浏览 → 评论区设置 → 翻译设置」切换：

### 7.1 Index-Translate（默认引擎，`api/IndexTranslateApi.kt`）

- **接口**：`POST https://index-translate.bilibili.com/v1/chat/completions`（OpenAI Chat Completions 兼容 JSON，HTTPS、免登录、不附带 B 站 Cookie），单测与纯解析覆盖 Prompt 拼装、术语表、`<think>` 剥离与响应解析（`IndexTranslateApiTest.kt`）。
- **请求载荷**：`model`（`Index-Translate-35B-A3B` / `9B` / `2B`）、`messages`（由目标语言、可选源语言、术语表、指令约束与源文按模板拼装）、`temperature`（0.0～2.0，默认 0.0）、`max_tokens`（1～32768，默认 4096）、`stream: false`、`chat_template_kwargs: {"enable_thinking": false}`。
- **支持语言**：`TranslatePrefs.LANGUAGES` 共 32 种语种（常用中英日韩置顶，其余与官方脚本对齐），源语言额外支持 `auto`。
- **与客户端约定**：置顶评论正文仅在 `reply.isTop == true` 时剥离 `[置顶]` 前缀后再送翻；主客户端默认 `readTimeout=16s` 偏短，本客户端通过 `NetWorkUtil.getOkHttpInstance().newBuilder()` 派生 `readTimeout=60s` / `writeTimeout=30s` 的客户端（共享连接池与 Android 4.4 TLS 兼容）。

### 7.2 B 站评论官方 gRPC `TranslateReply`（备选引擎，26.10.26 实测）

**结论**：这是目前 B 站评论协议内唯一能“按需翻译单条评论”的接口，游客可用、不需要签名/登录；本项目实现见 `api/ReplyTranslateApi.java`。

- **调用**：`POST https://grpc.biliapi.net/bilibili.main.community.reply.v1.Reply/TranslateReply`，`content-type: application/grpc`、`te: trailers`、`grpc-accept-encoding: identity`。
- **请求 protobuf**：`TranslateReplyReq { int64 type=1; int64 oid=2; repeated int64 rpids=3 (packed) }`。`type` 用 `ContentType` 的 typeCode（视频=1、动态=17、专栏=12、音频=14、课程=33…），`oid` 是对应的 aid/动态 id。一次 1~20 条。
- **响应 protobuf**：`TranslateReplyResp { map<int64, ReplyInfo> translated_replies=1 }`；`ReplyInfo` 里取 `translated_content=17`（`Content`）的 `message=1`。**成功判据只看 `translated_content` 是否有非空文本**。
- **目标语言**由请求头 `x-bili-locale-bin` 决定（base64 的 `Locale` protobuf）：`Locale { LocaleIds c_locale=1 { language=1; script=2; region=3 }; s_locale=2; ... }`。最小可用只写 `c_locale.language`，实测 en=`CgQKAmVu`、ja=`CgQKAmph`、zh=`CgQKAnpo`。**不发该头必然没有译文**。切到此引擎时，将「翻译设置」所选目标语种经 `TranslatePrefs.toGrpcLocale()` 映射到 `Locale`（带脚本后缀的语种如 `ukr_cyrl` 自动映射为对应 ISO 语言码）。
- **gRPC 帧**：1 字节 `0x00` + 4 字节大端长度 + protobuf body。
- **错误形态**：HTTP 仍是 200。成功时 `grpc-status: 0`/`bili-status-code: 0` 在 trailers；`trailers-only` 业务错误时这两个头直接出现在响应头里（如 `bili-status-code=12002`「当前页面评论功能已关闭」）。OkHttp 4.12 的 `Response.trailers()` 可用，但保险做法是**先查响应头、body 读尽后再 best-effort 查 trailers**。
- **空 map 不是错误**：评论已经是目标语言、或服务端判定不可译时都会返回空 map；`reply_control.translation_switch`（`ReplyInfo` field 37）只有 0/1/2/3 四态，且翻译成功时恒为 3（SHOW_ORIGIN），没有区分度。
- **无法预判能否翻译**：REST `/x/v2/reply` 返回的 `translation_switch` 恒为 1（UNSUPPORTED 语义之外的占位），只有带 locale 头的 gRPC `MainList` 才会直接带译文。本项目列表走 REST，所以只能**点按钮时再调** `TranslateReply`。
- **实测边界**：`zh` 目标头只验证过「请求被接受、中文源评论返回空译文」（源=目标），**外语评论翻成中文尚未实测**（当时没有可用的外语评论样本）；en/ja 目标头有真实译文。
- **已知限制**：`grpc.biliapi.net` 只支持 HTTP/2；minSdk 19/20 的旧设备没有 ALPN，OkHttp 协商不出 h2 会直接抛 `IOException`（不会自动降级），UI 侧按普通网络失败提示。

## 8. 举报

**这一节的内容不在公开仓库。**

评论举报是**可选私有功能**（机制见 `docs/optional-features.md`）：接口可达性、理由表、错误码映射等全部结论都跟着实现一起放在私有仓库，公开侧只有 `util/OptionalFeatures` 里的门面与评论区面板上的一个条件挂点。公开文档里不写它的实现细节，理由见 `docs/optional-features.md` 的「红线」一节。

需要改这块时：先把私有仓库检出到仓库根目录的 `private/`（`python build_tui.py --sync-private`），再读那边的 README。

## 9. 图床 `upload_bfs` 与评论带图（26.11.02）

**接口**：`POST https://api.bilibili.com/x/dynamic/feed/draw/upload_bfs`（multipart：`file_up` 文件、`category=daily`、`biz`、`csrf`＝cookie 里的 `bili_jct`；Cookie 鉴权）。成功 `data` 给 `image_url` / `image_width` / `image_height` / `img_size`（**KB，小数**，`docs/dynamic/publish.md`）。

**`biz` 决定图片落在哪个 BFS 目录，不是"业务类型校验"**：

| 用途 | biz | 结果目录 | 依据 |
| --- | --- | --- | --- |
| 动态图 / **评论图** | `new_dyn` | `/bfs/new_dyn/` | 上游 PiliPlus `common_rich_text_pub_page.dart` 评论图与动态图共用 `biz: 'new_dyn'`；评论的 `pictures` 只认这个目录下的图 |
| 私信图 | `im` | `/bfs/im/` | 上游 PiliPlus `whisper_detail/view.dart` 传 `biz: 'im'` |

- **踩过的坑**：26.10.02（F3-c）把评论图改成自造值 `new_reply`，理由是"用 new_dyn 会被服务端当成动态图处理"——这个理由是错的（biz 只影响目录）。改完后图能上传成功，但发评论被服务端以 **12066** 拒绝。26.11.02 恢复 `new_dyn`。
- **12066 语义仍未确证**：本地 `bilibili-API/` 全库无收录，上游 collector 的 `docs/comment/action.md` 错误码表末尾也写着「其他错误码有待补充」。现在的做法是发送失败时把服务端 `message` 原样带出来（`ReplyApi.sendReplyDetailed`），下次复现能直接看到服务端说了什么。
- **不预设大会员门槛**：图片评论的资格由服务端判定。客户端原先在点「图片」时先调 `VipApi.getVipInfo()`，非大会员直接拦掉；26.11.02 已删除（用户点名"发图不需要大会员"）。

## 10. 评论发送「成功」≠ 评论区可见（26.11.02，反馈 #85 的根因）

**症状**：用户发评论 → App 提示「发送成功」、评论立刻出现在列表里 → 一刷新/重进评论区就没有了（那个视频原本只有他一个人评论，排除分页问题）。

**结论**：`POST /x/v2/reply/add` 会在评论**尚未进入公开列表**（先审后发 / 列表同步延迟）时就返回 `code=0`，`data.reply` 里甚至已经带了一条完整评论对象。所以「接口成功」只代表服务端收下了这次提交，不代表这条评论已经可被公开列表读到。

**客户端对策**（`ReplyApi.isReplyVisible`）：

1. 发送成功后取 `data.rpid`（`data.reply` 为 null 时也用它），调 `GET /x/v2/reply/wbi/main`，带 `type`/`oid`/`mode=2`（仅按时间）+ `seek_rpid=<rpid>` 直接定位新评论，在返回的 `replies`（含 `childMsgList`）里找这个 rpid。
2. 三次机会：立即、0.4s 后、1.0s 后。查到才算发布成功；三次都查不到再兜底查一次「按时间的第一页」（新评论只要公开可见，必然在 mode=2 的第一页；这一步防的是 `seek_rpid` 在个别评论区不生效）。仍查不到就提示「评论已提交，但评论区暂时查不到（可能正在审核）」，**不**把评论本地插进列表、**不**关闭写评论页。
3. 楼中楼回复不做这层核实（`seek_rpid` 对子评论不可靠），仍是「成功即插入」的老行为。

**实测边界**：本机 AVD 未登录 B 站账号，无法端到端复现审核场景；这条对策的依据是「接口先回成功、列表后可见」的已知形态（兄弟仓库 `BiliTerminal-Revival` 的 `ReplyApi.isReplyVisible` 是同一思路）。真机复现时看 logcat 的 `debug-发送评论`（服务端整包）与 `debug-评论可见性`（查询结果）即可判断是审核还是别的问题。

## 11. 关注分组：把一个已关注的人加进分组（26.11.02，反馈 #88）

| 用途 | 接口 | 参数 |
| --- | --- | --- |
| 列出我的分组 | `GET /x/relation/tags` | — |
| 某人在哪些分组 | `GET /x/relation/tag/user?fid=<mid>` | 返回 `data` 是「分组 id → 分组名」对象；**在默认分组时该对象为空**；特别关注是 `tagid=-10` |
| **追加**到分组 | `POST /x/relation/tags/addUsers` | `tagids`（逗号分隔，**复数**）、`fids`（逗号分隔）、`csrf` |
| 从 A 移到 B | `POST /x/relation/tags/moveUsers` | `beforeTagids` / `afterTagids` / `fids` / `csrf` |

- **`addUsers` 是追加语义，`moveUsers` 是移动语义**：前者不会把他从原分组移走、也不取关；后者会。两组字段名完全不同（`tagids` vs `beforeTagids`/`afterTagids`），写错只会在真机上收到 `-400`，看不出是拼写问题——所以两个字段组装都抽成纯函数并钉了单测（`FollowApiAddUsersTest` 里有一条「加入与移动是两组不同的字段名」的对照断言）。
- **默认分组不进「加入分组」菜单，特别关注进（26.11.21 按反馈 #266 改）**：`tagid=0` 是默认分组（加入它等于没加），弹窗只列 `tagid > 0` 的自建分组；`-10` 是特别关注，`tags/addUsers` 的 `tagids` 直接接受它（bilibili-API `docs/user/relation.md` 的示例参数就是 `tagids=-10,207542`），所以菜单**顶部**单列一项「特别关注」，与自建分组走同一个接口；「他是否已在特别关注里」由 `x/relation/tag/user?fid=` 顺带给出（`-10` 是普通键），不用额外请求。
- **新建分组后拿不到 tagid**：`POST /x/relation/tag/create` 的响应按文档 `data.tagid` 会回新 id，但当前实现只取 `code`；加入前按名字回查一次 `GET /x/relation/tags` 拿 tagid（服务端保证分组名唯一，重名会回 22106），比猜接口稳。
- **列表项的关系字段（26.11.07 核实）**：`GET /x/relation/followings` 与 `/x/relation/followers` 的 `list[]` 里，`attribute == 6` 是互相关注、`special == 1` 是「**列表主体**特别关注了这一条」。两者都只对「看自己的列表」有意义（看别人的列表时主体是对方）；`attribute` 的 `128` 是**已拉黑**，不是特别关注（兄弟仓库 `cyq-Re-BiliTerminal` 的 `FollowApi` 注释写成「128=特别关注」是错的）。分组明细 `GET /x/relation/tag` 的 `special` 恒为 0。
- **分组明细的 `attribute` 也恒为 0（26.11.08 核实，bug 修复）**：`GET /x/relation/tag` 的 `data[]` 里每条只有 `mid` / `uname` / `face` / `sign` 这类展示字段，`attribute` 恒 0、`special` 恒 0、`tag` 恒 null（bilibili-API `docs/user/relation.md` 的字段表已注明）。所以**不能**用它判断「谁和我互关」——按 `attribute == 6` 判会让分组视图的互关徽章永远不亮（而普通关注/粉丝列表是正常的，容易误判成偶发）。要用 `GET /x/relation/relations?fids=<逗号分隔 mid>` 批量补：`data` 是「mid → `{mid, attribute, mtime, tag, special}`」的对象，`attribute` 语义与关系列表一致（`6` 互关、`2` 单关、`0` 无关系、`128` 已拉黑）。一页 20 个成员一次请求即可（实现按 50 个一块，见 `api/FollowApi.fillMutualFollow` / `relationBatchUrl` / `applyRelationAttributes`，`FollowGroupMutualFollowTest` 8 例）。**接口失败只是不标徽章，不影响分组列表本身**。

## 12. `view_points` 的 `type` 是「分段类型」，不是「片头/片尾类型」（26.11.05，反馈 #99 / #34）

`GET /x/player/wbi/v2?aid=&cid=` 的 `data.view_points[]` 每项形如 `{type, from, to, content, img_url, logo_url}`。**同一个字段在两类内容上的语义不同**：

| 内容类型 | `view_points` 的含义 | `type` 的实际取值 |
| --- | --- | --- |
| **番剧 / 影视（PGC）** | 片头、片尾、正片等**运营标注** | `1` / `2` 等，带片头片尾语义 |
| **UGC 投稿** | up 主或平台自动生成的**视频分段（章节）** | 实测**恒为 `2`**，`content` 才是章节名 |

- **实测样本**：`BV1U74w6XEbB`（aid=117546476966330 / cid=43264904750，单P，129s）解开后是 10 段普通章节——「狂躁损伤」「泄漏源」「留声机」「舞者」「火炉」「兔子」「浮士德」「毒雾」「源石地板」「隐匿术士，黑蛇，反伤怪，飞机」，**10 段的 `type` 全部是 `2`**。
- **踩坑形态**：把 `type == 2` 当成「片尾」后，UGC 稿件的每个章节都成了片尾 → 250ms 进度定时器每轮都命中 → 用户看到的是「一直在跳过片尾」。这就是反馈 #99 与 #34 的同根问题。
- **对策**：自动跳过**只对 PGC 生效**（`PlayerActivity.isPgcPlayback()`，判据是 `is_bangumi` / `epid`），UGC 拿到空片段表；「显示视频分段」的浏览/点选不受影响。
- **不要用 `content` 白名单代替这个判据**：番剧片段的 `content` 常为空串或「1-1」「正片」「简介」，按标题过滤会把真片头也挡掉，且挡不住「预告」类标注。

## 13. Web Cookie 刷新：`refresh_token` 一次性轮换 + confirm 作废旧 Cookie（26.11.06）

接口与流程文档在仓库快照 `bilibili-API/docs/login/cookie_refresh.md`（原始出处 socialsisteryi/bilibili-API-collect）。三条与实现直接相关的结论：

1. **`cookie/refresh` 的响应会通过 `Set-Cookie` 下发新的 `SESSDATA` / `bili_jct` / `DedeUserID` / `DedeUserID__ckMd5` / `sid`**（`Domain=bilibili.com`，有效期约半年），同时在 JSON 的 `data.refresh_token` 里返回**新的** `refresh_token`。响应样例见上述文档快照。
2. **`refresh_token` 是一次性轮换的**：刷新成功后旧的 `refresh_token` 就不再是「下次可用的口令」。所以「等 `confirm` 成功后再落盘新口令」是错的——中途任何异常（网络断、解析失败、进程被杀）都会让本地永久续不上会话，最终表现为随机掉登录。正确顺序：拿到新口令立刻持久化。
3. **`confirm/refresh` 的语义是「让旧 `refresh_token` 对应的 Cookie 失效」**，它必须带**旧的** `refresh_token` 与**新** Cookie 里的 `bili_jct`。因此 confirm 之前必须先核对新 Cookie 真的落到本地了（至少 `SESSDATA` 非空、`DedeUserID` 与当前 mid 一致），否则「旧会话被作废 + 本地还是旧的」= 必掉登录。

实现侧对应 `api/CookieRefreshApi.refreshCookie()` 返回的 `RefreshResult{OK, RETRY, NEED_LOGIN}`：只有刷新接口返回 `-101` 才算 `NEED_LOGIN`；`86095`（refresh_csrf 错 / 口令与 Cookie 不匹配）之类只算 `RETRY`，**不得**清本地凭证。

**26.11.16 补充（对照兄弟仓库 cyq114514/Re-BiliTerminal 同一文件后核实）**：

4. **这套 Web 刷新只适用于 Web（扫码）登录**。`refresh_token` 在 `SharedPreferencesUtil` 里只有一个键，但它是**两套不通用**的口令：扫码登录写的是 Web 口令，`oauth2/refresh_token`（APP/TV 登录，见 `api/AppTokenRefreshApi`）写的是 APP 口令。拿 APP 口令去调 `web/cookie/refresh` 只会拿到 `86095`，最坏情况还会拿到 `-101` —— 而 `-101` 是会清登录态的那一档。所以**有 `access_key` 的账号一律走 `AppTokenRefreshApi`，不要进 Web 刷新**。分流放在**调用点**：`util/CookieRefreshScheduler.refreshNow()` 与 `activity/SplashActivity.proceedSplashFlow()` 都先判 `access_key`；`checkCookieRefresh()` 自己不再判一次（26.11.16 曾在它内部加过一道 `access_key` 早退守卫，但 `proceedSplashFlow()` 早已分流、它是唯一调用点，那段守卫永远不会执行，已在同一轮里删掉）。
5. **三个响应都该关，但这是卫生改动、不是修了一个泄漏**：`getRefreshCsrf()`、`cookie/refresh`、`confirm/refresh` 都是高频路径（每次冷启动 + `CookieRefreshScheduler` 每 30 分钟一次）。OkHttp 的 `Response` 只要 `body().string()` 读完就会把连接还回连接池，所以「不 close ⇒ 每次登录检测泄漏一条连接 ⇒ 池耗尽 ⇒ 所有请求失败」这条推理**不成立**（26.11.16 一开始就是这么写的，已纠正）。真正需要 close 的是**不读 body 就 return 的异常路径**（解析中途抛异常时连接不归还），以及仓库既有写法统一——`NetWorkUtil.get/post` 返回裸 `okhttp3.Response`，全仓已有十余处用 try-with-resources 收它。
6. **两边的轮换流程本身是一致的**（我方的 `RefreshResult{OK,RETRY,NEED_LOGIN}` 与兄弟仓库的 `CookieRefreshResult{OK, REFRESH_RETRYABLE, REFRESH_REJECTED, CSRF_MISMATCH, CONFIRM_FAILED, …}` 只是档位名称不同）：只有 `-101` 判失效，`-111`（csrf 校验失败，本地 `bili_jct` 与 Cookie 不一致就会命中）与 `86095` 都按可重试处理。兄弟仓库额外做的「confirm 失败回滚 Cookie」我们不需要——我们先落新 `refresh_token`、新 Cookie 已由拦截器落盘，confirm 失败时新旧两侧都有效。**（26.11.22 更正：这条结论有一半是错的，见下面 7–10。）**

**26.11.22 补充（对照三个兄弟 fork 后返工「老是掉登录」）**：

7. **兄弟三家都不刷 APP token**：`jiabenguiyin/BiliTerminal-Revival`、`PianoEthan/BiliTerminal`、`cyq114514/Re-BiliTerminal` 全仓 grep `oauth2/refresh_token` / `api/v2/oauth2` **0 命中**。他们只有 web Cookie 一条链（半年量级刷一次），所以「刷新频率高」「两条链并发」这类问题在他们那儿根本不会出现——我们多刷 APP token 是**独有**风险，不能照抄他们的结论。
8. **`Set-Cookie` 必须由刷新代码自己解析，不能依赖通用拦截器落盘**（更正第 6 条「新 Cookie 已由拦截器落盘」）：通用落盘走的是 `CookieMerge.mergeHeaders(当前 SP, 响应, true)`，它**不告诉你响应到底有没有给新 SESSDATA**。旧实现随后从 SP 回读 Cookie 去 `checkRefreshedCredentials`——Set-Cookie 一旦被域策略或代际过滤丢掉，校验用的还是旧 Cookie，于是拿**旧 `bili_jct` + 旧会话**去 confirm：服务端作废旧会话、本地留旧 Cookie = 必掉登录。现在 `CookieRefreshApi.refreshCookieLocked` 直接读 `response.headers("Set-Cookie")`，用 `CookieMerge.mergeHeaders("", issued, true)` 取出本次下发的鉴权键，再要求 `SESSDATA` 与本地不同（`CookieRefreshPolicy.checkIssuedSession` 的 `READY`），否则 RETRY 且**不 confirm**。
9. **`confirm/refresh` 失败不该有任何代价，`refresh_token` 才是唯一命门**：`confirm` 只是「让旧会话失效」，失败了大不了下次启动补发；而 `refresh_token` 一次性轮换，丢了就永久断链。所以现在的顺序是「新凭据 + 旧口令（`PENDING_CONFIRM_KEY`）**同一笔原子提交**落盘 → 再 confirm → confirm 失败只记日志，`CookieRefreshApi.confirmPendingRefresh()` 在下次刷新/启动/定时器 tick 时补发」。同一笔提交也避免了「新口令在、确认线索没了」的死局。
10. **`-101` 不是登出信号**：`cookie/refresh` 的 -101 至少三种来路（真失效 / 并发消费同一口令 / 拿旧 Cookie 去 confirm），后两种是本地 bug。26.11.22 起两个调用点都不再 `resetLogin`，只提示 + 试 `AccountManager.restoreRejectedSession()` 快照回滚。这也意味着**「-101 能否被可靠区分」这件事我们仍然没实测**（不想拿用户账号当小白鼠）——所以选择「宁可不登出」。
11. **`code=0` 但响应没给出可用新会话时，必须只保口令、不 confirm**：`cookie/refresh` 返回 `code=0` 意味着服务端**已经**把一次性口令换掉了，这时候 `Set-Cookie` 万一没带出新的 `SESSDATA`（被中间层丢掉，或服务端压根没下发）就会进退两难——confirm 会让**仍在用的**那条会话失效（真掉登录），不落盘新口令则旧口令已作废、下次刷新只能等 -101（永久断链）。所以第 8 条那个 RETRY 分支不是简单丢弃：`NO_SESSION_COOKIE` / `STALE_SESSION` 两档改走 `AccountManager.acceptRotatedRefreshToken(旧口令, 新口令)`，只把新口令写进 SP 与账号快照，Cookie 一个字不动、也不写 `PENDING_CONFIRM_KEY`，等下一次刷新拿到完整 `Set-Cookie` 再补完整套轮换；只有 `MID_MISMATCH`（响应属于另一个账号）才整份丢弃。

## 14. 番剧索引 / 推荐 / 动态筛选条件（26.11.07 实测）

番剧分区页（`activity/video/BangumiActivity`）的三个数据源，两个接口都**无 WBI、Cookie 可选**（未登录能拿到完整结果）：

| 用途 | 接口 | 关键参数 |
| --- | --- | --- |
| 索引 / 推荐 | `GET /pgc/season/index/result` | `season_type=1`（番剧）、`type=1`、`order`（排序 field）、`sort=0`、`page`/`pagesize`、9 个筛选字段 |
| 筛选条件 | `GET /pgc/season/index/condition` | `season_type=1`、`type=0` |

实测结论（26.11.07 本机直连，`code=0`）：

1. **响应字段与仓库里的旧快照对不上**：`data.list[]` 的 `score`（评分，字符串，未开分是 `"0.0"`）与 `order`（**当前排序指标的展示文案**，字符串）才是现役字段；旧文档里的 `rating` / `styles` / `order` 对象已不存在。`has_next` / `total` / `num` / `size` 照旧。
2. **`order` 的含义随排序指标变**：`order=3`（最多追番）时是 `"762.3万追番"`，`order=4`（最高评分）时是 `"9.9分"`。所以卡片副标题不能无条件显示 `score`——没开分（`0.0`）时要退回 `order` 文案。
3. **筛选条件必须从 `condition` 接口拿，不要硬编码**：它下发 `order[]`（5 项排序：综合 `8` / 最多追番 `3` / 最多播放 `2` / 最近更新 `0` / 最高评分 `4`）与 `filter[]` 9 组（地区 / 风格 / 类型 / 付费 / 配音 / 版权 / 状态 / 年份 / 季度）。每组的 `values[].keyword` 才是 query 值，第一项固定是 `-1`（全部）。
4. **`year` 的 keyword 是区间串**（`[2026,2027)`、`[1990,2000)`），必须原样透传；`area` 的「国产」是 `1,6,7` 这种逗号列表，也别自己拆。
5. **到底判据**：`has_next` 之外再看 `page * pagesize < total`——深翻过 `total/pagesize` 时 `has_next` 可能仍是 1。请求失败（`-412` 风控、HTML 错误页）必须抛异常，**不能**返回空页：空页会被上层当成「到底了」，页码永久停在半截。
6. **`media_id` 缺省时退回 `season_id`**：列表项两者通常相等，但个别条目只给其一；拿 `0` 去开详情页会得到空页。

### 14.1 电影走同一套接口（`season_type=2`，26.11.29 实测）

电影分区页（`activity/video/MovieActivity`）复用番剧页与同一组接口，只换 `season_type`。本机直连、未登录、`code=0`：

1. **开关是 `season_type`，不是 `type`**：`type=1` 对电影照旧，`season_type=2` 才切到电影库。响应条目自带的 `season_type` 也是 `2`。
2. **筛选条件只有 4 组**：`condition?season_type=2&type=0` 下发的 `filter[]` 是「地区 / 风格 / 上映时间 / 状态」，没有番剧那 9 组（付费 / 配音 / 版权 / 年份 / 季度等）。所以索引的默认筛选键要按 `season_type` 分叉，不能直接沿用番剧那份，否则接口会收到它不认识的空组。
3. **排序也是 4 档**：`order[]` 给的是综合 `8` / 最多播放 `2` / 最近更新 `0` / 最高评分 `4`，**没有番剧的「最多追番」`3`**——电影按追番人数排没有意义，推荐页要改用 `8`，否则等于把番剧那份推荐排序套过来。
4. **`score` 普遍是空串，`order` 也常常是空串**：番剧那条结论（没开分是 `"0.0"`）在电影上不成立。拿到的条目里 `score` 直接是 `""`，卡片副信息只能退回 `index_show`（例如「2026年12月18日上映」）；两者都空时副信息就是空的，属于接口没给数据，不是漏取。
5. **`index_show` 的语义不同**：番剧是更新进度（「全24话」「更新至第13话」），电影是上映时间或「已完结」这类状态文案，直接透传即可。

## 15. 空间投稿 `space/wbi/arc/search`：关键词编码口径与排序档位（26.11.07）

用户主页「TA 的投稿」的空间内搜索与排序用这条接口（`api/UserInfoApi.getUserVideos`）：

| 参数 | 值 | 说明 |
| --- | --- | --- |
| `keyword` | 关键词（已编码，见下） | 服务端过滤；空串 = 不过滤（「全部投稿」） |
| `mid` | UP 主 uid | |
| `order` | `pubdate` / `click` / `stow` | 最新发布 / 最多播放 / 最多收藏；`order_avoided=true` 一起带 |
| `pn` / `ps` | 页码 / 40 | |
| `tid=0`、`web_location=333.999` | 固定 | 与 web 端一致，参与 WBI 签名 |

**关键词编码口径（重要）**：必须按 `encodeURIComponent` 编码，**不能直接用 `URLEncoder.encode`（表单编码）**。本仓库 `ConfInfoApi.signWBI` 先把整串 URL 用 `Uri.encode(url, "@#&=*+-_.,:!?()/~'%")` 过一遍——`%` 在保留集合里，已编码的 `%XX` 会原样留下；而服务端是「解码出原值 → `encodeURIComponent` 重编码 → 比 md5」。所以：

- 中文 / `&` / `=` / `#` / `+`：`URLEncoder` 与 `encodeURIComponent` 一致，没问题；
- 空格：表单编码给 `+`，`+` 在保留集合里原样留下 → 签名串是 `+`、服务端算的是 `%20`，对不上；
- `~ ! ' ( )`：表单编码各自编成 `%7E` / `%21` / `%27` / `%28` / `%29`，同样对不上。

**实测（26.11.07 本机脚本按仓库 `signWBI` 的算法直连接口）**：`a~b` 用 `a%7Eb` 签 → `-352`「风控校验失败」；用 `a~b`（原样，`~` 在 `Uri.encode` 保留集合里）签 → 签名通过（返回业务码）。中文先编码成 `%E4%B8%AD%E6%96%87` 签 → 签名通过。**`-352` 是签名 / 风控失败，`-403`「访问权限不足」是登录态问题**——两者要分清，别把 `-403` 当成签名错。对策写在 `UserInfoApi.encodeKeyword`（把表单编码的差异项掰回 `encodeURIComponent` 口径），`UserInfoApiTest` 5 例钉住。

**探测环境说明**：上述探测无登录 Cookie、未带 `dm_img_*` 参数，所以只比较「是不是 `-352`」这一层；App 内（有登录态与 Cookie）这条接口正常返回列表，已由 384×384 手表模拟器截图与 `assembleDebug` 验证。

## 16. `durl` 分段与「已下线」自相矛盾；`msgfeed/like` 无文档可比（26.11.11）

**`durl` 是数组、可能是分段清单，但官方文档对「还在不在」自相矛盾。** `bilibili-API/docs/video/videostream_url.md` 里 `:157` / `:258-264` / `:339-480` 明确给出 `durl` 是数组、多段时每段各有 `order` / `length` / `size`，甚至给了 4 段的实例响应；但同一份文档 `:1915` 又写「FLV 多段已下线，现在都是单段」。本机**没有抓到真实响应体**（无可用登录态做 `playurl`，也无可复现的目标视频），所以这条只到「代码侧原来只取 `durl[0]`、全仓无分段遍历」这一步：

- 现状：`PlayerApi` 起播仍只用 `durl[0]`（`videoUrl`），但**完整清单已解析进 `PlayerData.videoSegments`**（`api/PlayerApi.java:170 parseDurlSegments`，三处取 URL 的调用点都走它），下载链路按清单分段下载 + 拼接，播放链路不用。
- 口径：遇到「下完只有第一段长」这类反馈时，**先让用户提供失败任务的失败原因文案**（本批已把 HTTP 码 / 收到 x/y 字节 / 段号显示到列表），再判是不是分段问题——也可能是 CDN 403 或传输截断，别一口咬定多段。

**`x/msgfeed/like`（收到的赞）没有被 `bilibili-API/` 收录，实测也拿不到真身。** 无登录 Cookie 直接请求返回 `-101`（账号未登录），而该接口的字段位置在仓库代码里三处互相矛盾：

- `getLikeMsg` 从 `data.total.items` 取列表（`:113-115`），游标却按 `data.cursor` 取（`:204-207`）；
- 分页参数照抄了「回复我的」的 `reply_time`（`:107-108`），而点赞页自己用的是 `like_time`；
- `checkMessageUnread()`（`:68-74`）只累加 at + reply，不含 like。

本批按「`data.total.*` 优先、`data.*` 回落」的**双形态**实现（`parseLikeItems` / `parseLikeCursor` / `likePageQuery` + `like_time`），好处是**推错也不弄坏本来正常的那条路径**。下次有登录态时请抓一次真实响应体补进本节：确认 items 与 cursor 到底在哪一层、`like_time` 是不是游标键。

**搜索风控回退（legacy `x/web-interface/search/type`）也要带 `seid`**：`SearchApi` 的风控回退分支原先没带 `seid`，容易继续被判定为可疑请求；本批抽了 `appendSeid` 统一拼（首页空串、翻页带上一页返回值）。

## 17. 直播发弹幕 `msg/send` 的参数口径；私信只收 `msg_type` 1/2/5（26.11.11）

**直播发弹幕（`POST https://api.live.bilibili.com/msg/send`，`bilibili-API/docs/live/danmaku.md:1701-1828`）**：必要参数 `csrf` / `roomid` / `msg` / `rnd` / `fontsize` / `color`，非必要 `mode` / `bubble` / `room_type` / `jumpfrom` / `reply_*` / `statistics` / `csrf_token`；`w_rid` 与 `wts` 文档标非必要，只要求 `csrf` 与 `bili_jct` 相同。返回码：`0` 成功、`-101` 未登录、`-111` csrf 失效、`-400` 参数错、`1003212` 超长、`10031` 频率过快；再叠加 `docs/bilibili-api-notes.md` §3 的 `-352` / `-412` 风控。实现（`api/LiveDanmakuApi.java`）按此拼固定顺序 body、`csrf` 与 `csrf_token` 同值都给、Referer 用 `https://live.bilibili.com/`。

- **签名口径改以 PiliPlus 实测为准（26.11.11 用户指定参考）**：`PiliPlus/lib/http/live.dart:36-78` 的 `LiveHttp.sendLiveMsg` 在 **query 上带 `web_location=444.8` 并走 wbi 签名**（`WbiSign.makSign`），body 还固定带 `room_type=0` / `jumpfrom=0` / `reply_mid=0` / `reply_attr=0` / `replay_dmid=''` / `reply_type=0` / `reply_uname=''` / `statistics={"appId":100,"platform":5}`。所以「文档说 w_rid 非必要」只说明不签名不会被**直接**判错，不代表 web 端就是这么发的；本仓库据此改成签名 + 补齐上述字段（`signedSendUrl()` 调 `ConfInfoApi.signWBI`，取密钥失败退回未签名 URL 照发）。`statistics` 里 `appId:100` / `platform:5` = web 端。
- **`@某人` 走 reply 参数而不是明文**：PiliPlus 把编辑器里的 `at` 片段单独抽成 `reply_mid`（被 @ 的 uid）+ `replay_dmid`（对方那条弹幕 id），正文里不含 `@名字`。本 App 没有 @ 入口，故这两个字段恒为 `0` / 空串；将来加 @ 功能要照这个形状传。
- **未验证**：本机无登录 Cookie，没有实发过一条；`20` 字上限是从产品口径写死的（文档只给「获取可发弹幕配置」的颜色与模式，不给字数），真实阈值靠 `1003212` 兜底。
- **风控口径仍是推测**：若真机报 `-352` / `-412`，第一优先把 Referer 从 `https://live.bilibili.com/` 回退成 `NetWorkUtil.webHeaders` 原样；再看 `web_location` 与 `statistics` 是否反而要换成 App 端口径（PiliPlus 能过不等于本 App 一定过）。
- **成功后给轻提示**（`strings.xml` 的 `msg_live_danmaku_sent`，措辞「弹幕已发送」）：PiliPlus 走 `SmartDialog.showToast('发送成功')`。原先打算完全静默（理由是「直播间会把本人的 `DANMU_MSG` 推回来」），但那条推送在弱网下可能延迟甚至丢，静默会让用户不知道到底发没发出去，故改为一行 toast。

**私信发送（`POST /web_im/v1/web_im/send_msg`，`bilibili-API/docs/message/private_msg.md:1811-1852`）只支持 `msg[msg_type]` 为 1 / 2 / 5**（文字 / 图片 / 撤回），文档原文如此；分享卡片是 `msg_type=7`（`private_msg_content.md:81-111`，字段 `author/headline/id/source/thumb/title/bvid/url`，`source=5` 为视频），因此**发视频卡片这条路在文档层面就不通**，错误码 `21035`「该类消息暂时无法发送」是预期。本批 (#133) 因此把「转发给好友」实现成 **文字消息** `{"content":"标题\nhttps://www.bilibili.com/video/BV…"}`（`PrivateMsgApi.buildTextContent` 用 `JSONObject` 组装防引号注入）。

- **未验证**：本机无登录态，没能实测 `msg_type=7` 究竟是不是必被 `21035` 拒；下次有登录态请抓一次真实响应体——若竟然能发成卡片，可把降级顺序翻过来。
- 其他错误码备忘：`21007` 太长、`21015` 未绑手机、`21026` 不能发自己、`21047` 对方未关注时最多 1 条、`25003` 隐私设置、`25005` 拉黑。

## 18. 硬币流水 `x/member/web/coin/log`：`delta` 是 num，别用 `getInt`（26.11.14，反馈）

`CoinLogApi.getCoinLog` 以前写的是 `item.getInt("delta")`，`CoinLog.delta` 也是 `int`。这条接口的 `delta` 是 **num**：`bilibili-API/docs/login/member_center.md` 的样本里，打赏类记录既有 `-1`，也有 `0.1` / `0.2`（同一个 `x/member/web/coin/log` 的 `data.list`，`reason` 都是「给视频 … 打赏」）。

- **后果**：`org.json` 的 `getInt` 走 `Number.intValue()`，小数被**截断**（不是四舍五入），打赏那笔于是显示成 `0`——就是用户看到的「给视频打赏显示的硬币变化数为零」。同一行代码对 `0.9` 也给 `0`，所以以前对所有「小数变化量」都是错的，不只是打赏。
- **修法**：解析改 `item.getDouble("delta")`、模型 `delta` 改 `double`，显示交给纯函数 `util/CoinLogDelta.kt`：整数照旧（`+1` / `-1` / `0`）、小数不论正负一律**原样**显示（`+0.1` / `-0.1`）、`0` 与 `-0.0` 归一成 `0`。全程 `BigDecimal` 精确算术，不走二进制浮点。
- **为什么不按正负推单位（26.11.16 纠正）**：第一版曾假定「支出不可能是小数硬币，所以负的小数是以 0.1 枚为单位记账」，把 `-0.1` 显示成 `-1`。这条推断**没有任何样本支撑**——该接口样本里出现过的 `delta` 只有整数支出（`-1`）与小数收入（`0.1` / `0.2`），一条负小数都没有。「硬币只有整数枚」是推理，不是接口事实。现已删掉这条换算：真出现负小数时按原值显示，宁可显示接口给的数，也不显示一个自己编出来的 10 倍数字。若将来有登录态实测证明单位确实是 0.1 枚，再连同样本一起记回来。

## 19. UGC 合集（season）取分集列表：`seasons_archives_list` 的 mid 被忽略（26.11.29 实测）

用途：合集卡片要显示「各集时长之和」，而收藏夹 / 订阅列表只给 `media_count`、不给时长，只能自己拉分集列表求和（`api/SeriesApi.getSeasonTotalDurationSeconds`）。

- **接口**：`GET https://api.bilibili.com/x/polymer/web-space/seasons_archives_list?mid=<mid>&season_id=<sid>&page_num=<n>&page_size=<m>`，未登录可调（桌面 UA + `Referer: https://www.bilibili.com/`）。
- **`mid` 会被忽略**：实测 `mid=0` / `mid=1` / 真实 mid 三者返回内容完全一致 —— 求时长不需要知道 UP 主 mid，收藏夹 / 订阅里的合集条目直接用条目的 `id`（即 season_id）就能求。
- **分页**：`data.page.total` 是分集总数，`data.archives[]` 每项带 `duration`（秒）。`page_size=100` 实测被接受；本仓库取 30 是为了与其它列表口径一致，也便于设 10 页上限。
- **无效 season_id** 返回 `{"code":-404,"message":"啥都木有","data":null}`，不是 HTTP 404。
- **实测样本（26.11.29，未登录）**：total=26 一页取完、26 条 `duration` 全 >0、和 27275 秒；total=46 跨两页 [30, 16]、和 15541 秒（第二页 16 条正确，`page_num` 生效）；total=607 超过 300 上限，按实现直接放弃（不去翻 21 页）。
- **求和的取舍**：任一分集 `duration <= 0` 就整体放弃——合集里视频被删 / 被隐藏时列表会给 0，累加出来比真实值短，显示一个错的总时长比不显示更糟。上限 300 个视频同理：为一张卡片打二十几页接口既慢又容易触发风控。
- **找 season_id 别走 `x/web-interface/view`**：该接口在未登录 / 无指纹环境下可能直接回 412 的 HTML 页；用 `x/polymer/web-space/home/seasons_series?mid=<mid>&page_num=1&page_size=20` 拿某 UP 主的合集列表更稳，合集 id 在 `data.items_lists.seasons_list[].meta.season_id`（注意返回的是 `items_lists`，不是 `items`；`series_list` 是「系列」，`meta.season_id` 为 null，不适用）。

## 20. AI 视频总结 `view/conclusion/get`：要登录 + WBI 签名，-403 是网关级拒绝（26.12.03 实测）

用途：视频详情页「视频摘要」卡片（`api/VideoInfoApi.getVideoConclusion` → `parseConclusion`）。字段口径与仓库内公开快照 `bilibili-API/docs/video/summary.md` 一致，下面是实测核对过的部分。

- **接口**：`GET https://api.bilibili.com/x/web-interface/view/conclusion/get`，参数 `bvid` / `aid` 二选一（**有 bvid 就不必再带 aid**）、`cid` 必带、`up_mid` 可选；按 key 排序后做 WBI 签名（`wts` + `w_rid`）。请求头带上登录 Cookie、`Referer: https://www.bilibili.com/`、`Origin: https://www.bilibili.com`。
- **判定顺序**：先看顶层 `code`（`0` 成功 / `-101` 未登录 / `-400` 参数错 / `-403` 访问权限不足 / `-352`、`-412` 风控），再看 `data.code`（`0` 已生成 / `1` 无摘要或还在生成 / `-1` 该视频不支持），最后看 `model_result.result_type`（`0` 无摘要 / `1` 只有摘要 / `2` 摘要 + 提纲）与 `summary` 是否为空。
- **字段口径**：`data.model_result.summary` 是一段纯文本（实测约百字，无段落结构）；`data.model_result.outline[]` 每项 `{title, part_outline, timestamp}`，`part_outline[]` 每项 `{timestamp, content}`。**两处 `timestamp` 都是「秒」，且实测可能是数字也可能是字符串**，表示该章节 / 该要点在视频里的起点；`outline` 无提纲时是空数组（不是 `null`）。
- **-403 的性质（已实测排除的假设）**：同一账号 `nav` 返回 `isLogin=true`、`vipStatus=1`，说明登录态与会员都不是瓶颈；在页面内用同样的 Cookie 发跨域请求，以及把 `aid` 与 `bvid` 一起带、不签名、换 Referer、补 `buvid4`、加 `web_location`、换移动端 UA 等 8 种组合**一律 `http=200` + `code=-403` + `data` 为空**；而在本机用同一份 Cookie 走 WBI 签名的独立请求可以拿到 `code=0` 与完整 `model_result`。结论：**-403 是网关 / 风控级拒绝，既不是「只有大会员能用」也不是参数拼错**——客户端按普通拒绝提示即可，不要向用户断言需要会员。
- **对实现的约束**：`data.code=1`（还没生成好）重试一般无效，按「这个视频还没有 AI 摘要」提示就行，不要反复打接口；本仓库把四类结果拆成 `ConclusionKind { OK, NO_SUMMARY, REJECTED, FAILED }`（26.11.15 修 #127 时定下的口径），26.12.03 又在 OK 上补了 `sections`（章节 + 要点，时间戳转成毫秒交给播放器起播）。

## 21. 消息三流的「动态」条目：`subject_id` / `item_id` 不是 opus id，`uri` / `native_uri` 才是（26.12.03 实测，反馈 #390）

**背景**：消息 →「回复我的」与「点赞」里，来自动态的条目点「详情」落到「[动态不存在]」+ 1970 年。根因是跳转一直拿 `subject_id` 当动态 id，见 `docs/architecture-map.md` §7.94。带登录 Cookie 实测三流的字段形态：

- `GET https://api.bilibili.com/x/msgfeed/reply`（列表在 `data.total.items[]`、游标在 `data.cursor`）同一页里三种与动态相关的形态都出现了：
  - `type=dynamic`、`business_id=17`：`subject_id` 与 `uri` 里的 opus id **同值**（`uri=https://www.bilibili.com/opus/{id}`、`native_uri=bilibili://opus/detail/{id}?comment_root_id=…&comment_on=1`）。这种本来就能打开。
  - `type=reply`、`business_id=11`：`subject_id` 是**评论主体 oid**（9~10 位），`uri` 指向 `https://www.bilibili.com/opus/{opus id}`，`native_uri` 是 `bilibili://comment/detail/11/{oid}/{rpid}/?…&enterUri=bilibili://opus/detail/{opus id}`。拿 oid 当 opus id 查详情，服务端 `code=0` 但 `data.item` 不存在、`fallback.id="0"`。
  - `type=video`、`business_id=1`：`subject_id` 是**视频 aid**，`uri=https://www.bilibili.com/video/{BV}`。
- `GET https://api.bilibili.com/x/msgfeed/at`：同类条目出现三种 `uri`——`https://t.bilibili.com/{id}`（与 `subject_id` 同值的旧版动态 id）、`https://www.bilibili.com/read/cv{id}`（专栏）、`native_uri=bilibili://following/detail/{id}`（转发动态）。
- `GET https://api.bilibili.com/x/msgfeed/like`：条目结构是 `item.item_id / type / uri / native_uri`；实测那一页 12 条全是 `video` 与 `danmu`（`danmu` 的 uri 形如 `https://www.bilibili.com/video/{BV}?dm_progress=726`），**没有动态样本**，动态形态按链接解析兜底，字段位置未直接验。

**结论（字段口径）**：`subject_id` / `item_id` 是「被回复 / 被点赞对象的 oid」，`business_id` 只说明这个 oid 属于哪类主体（1 视频 / 11 动态评论 / 12 专栏 / 17 动态），**都不等于客户端详情页要的 opus id**。可靠的跳转目标只有链接：先 `uri`（`bilibili.com/opus/{id}`、`t.bilibili.com/{id}`、`video/{BV}`、`read/cv{id}`），再 `native_uri`（动态评论要把 `enterUri` 里的 `bilibili://opus/detail/{id}` 取出来——路径里的数字是 oid，不是 opus id）。

**实现落点**：`util/MessageJumpTarget.kt`（纯函数、可 JVM 单测）+ `MessageApi` 三处把 `uri` / `native_uri` 存进 `MessageCard.jumpUri` / `jumpNativeUri` + `NoticeHolder` 的「链接优先」分支。这一节同时补上 §16 里「`msgfeed/like` 字段位置待实测」的缺口：**like 流的动态条目不必再猜字段位置，按链接解析即可**。

**取证方式（下次复现用）**：带登录 Cookie + `Origin` / `Referer: https://www.bilibili.com` + 桌面 UA 直接请求这三个接口（无 Cookie 一律 `-101`）；`x/dynamic/feed/opus/detail` 也必须带同样的浏览器头，否则回的是 HTML 错误页而不是 JSON。`subject_id` 在 JSON 里是裸数字，19 位 id 用 `getLong` 读没问题，但**文本层面比对时别先转 Number**（会丢精度）。

## 22. 关注列表搜索 `x/relation/followings/search`：参数叫 `name`，且只让翻 5 页（26.12.05，按公开快照实现、未带 Cookie 实测）

用途：关注列表页的「搜索关注」（`api/FollowApi.searchFollowings` / `buildFollowSearchUrl`）。字段口径全部来自仓库内公开快照 `bilibili-API/docs/user/relation.md` 的「搜索关注明细」一节，**本轮没有带登录 Cookie 实测过**（手上没有可用 Cookie），所以下面分「文档写明」与「待真机确认」两类。

**文档写明（按它实现）**：

- `GET https://api.bilibili.com/x/relation/followings/search`，参数 `vmid`（目标用户 mid，必要）、`name`（关键词，非必要）、`ps`（每页项数，默认 50）、`pn`（页码，默认 1）。
- 关键词参数是 **`name` 而不是 `keyword`**——本仓所有「列表内搜索」的别的接口（收藏夹、空间投稿）都叫 `keyword`，照抄必搜不到人。
- 根 `code`：`0` 成功 / `-400` 请求错误 / **`22007` 访问超过 5 页**。这一条与关注总数无关，是接口硬上限：5 页 × 每页条数就是搜索能看到的天花板。
- `data.list[]` 与 `x/relation/followings` 的项**结构相同**（`mid` / `uname` / `face` / `sign` / `attribute` / `special` / `mtime`），所以互关（`attribute == 6`）与特别关注（`special == 1`）的判定口径可以直接复用；实现上两个接口共用 `FollowApi.appendRelationUsers()`，徽章不会出现「列表里有、搜索里没有」。
- `data.total` 是**关注总数**，不是命中数，别拿它算「共几页」。

**实现上的两个决定**：

- **每页传 50（接口默认值）而不是列表用的 20**：上限按「页」算，20 条/页的话 5 页只够 100 人，搜常见词很容易凑满 100 而漏人；50 × 5 = 250 人。常量在 `FollowApi.SEARCH_PAGE_SIZE` / `SEARCH_MAX_PAGES`。
- **`22007` 当「没有更多了」而不是「加载失败」**：本地先按页数上限掐（`FollowApi.isSearchPageAvailable`），服务端仍回 22007 时 `FollowApi.isSearchEndError` 把它折成「到底了」，并给一句「搜索结果最多只能翻到前 N 人」——弹「加载失败」会让用户以为网络坏了、反复重试。

**已用调试桥实测（26.12.05，模拟器 / 未登录，`http` 命令直打）**：`GET /x/relation/followings/search?vmid=1&name=a&pn=1&ps=50` → `200 (46ms)`、`{"code":22115,"message":"用户已设置隐私","ttl":1}`；换 `vmid=2` 同样回 22115。说明**接口存在、`vmid`/`name`/`pn`/`ps` 这套参数名被服务端接受**（不是 404、不是 `-400 参数错误`、也不是 HTML 风控页），22115 是"目标用户把关注列表设成隐私"的业务码，走的是普通错误路径。**没有拿到过真实结果列表**：这台设备未登录，试的两个账号又都是隐私设置。

**待真机确认（写在这里，验完删掉这两条并标「已实测」）**：

1. `ps=50` 是否真的被接受（若服务端按默认值截断，页数与总数会与本地预期不一致，但功能不坏）；
2. 登录后 `name` 是否真按昵称过滤、第 5 页之后是否稳定回 `22007`（本地会先按 5 页掐，这两条只影响"上限提示"到底由谁触发）。

**关键词编码**：走 `UserInfoApi.encodeKeyword`（与空间投稿搜索同一把），不要用裸 `URLEncoder`——后者是表单编码，空格编成 `+`，而这个接口按 query 解释时 `+` 是字面加号，搜「阿 神」会一个人都搜不到。

## 23. 一键已读的三类置读口径（26.12.05，消息中心）

| 类别 | 置读能力 | 实现 |
| --- | --- | --- |
| 私信会话（含粉丝团、官方合成 id 会话） | 真已读：`POST session_svr/v1/session_svr/update_ack` | `PrivateMsgApi.updateAck(talkerId, sessionType, ackSeqno)`，逐条调 |
| 系统通知 | 真已读：`message.bilibili.com/x/sys-msg/update_cursor` | `MessageApi.acknowledgeSystem()`，取两段通知的最大 cursor 再写回 |
| 回复 / 赞 / @（`x/msgfeed/*`） | **没有置读接口**：`bilibili-API/docs/message/msg.md` 只有 `x/msgfeed/unread` 读接口 | 只把本地 `MESSAGE_UPDATE_NUM` 角标清 0，UI 明确提示「刷新后会恢复」 |

- **一键已读里 `ack_seqno` 取会话的 `max_seqno`，不是会话的 `ack_seqno` 字段**：`x/relation/*` 那套无关；这里 `update_ack` 的语义是「把这条及以前的消息设为已读」，#281 已证明传 0 服务端不认、未读消不掉。`PrivateMsgApi.markAllReadRequest` 把这个口径收成纯函数并钉了单测。
- **`session_type` 用会话对象自己的值**：1 用户 / 2 粉丝团。`get_sessions` 请求参数用的是另一套口径（1 用户与系统 / 3 粉丝团），与会话对象里的 `session_type` 不是同一套值，别拿请求参数去读响应里的会话。粉丝团 id 比 mid 大得多、官方会话 talker_id 是合成 id，两者都照常 ack（26.11.30 实测官方合成 id 的 ack 回 code 0）。
- **不要假装有置读接口**：回复/赞/@ 清本地角标后，下次 `MessageUnreadRefresh.fetch()` 会用服务端 `checkMessageUnread()` 的真值把角标写回——这是必然发生的，所以确认框与结果提示必须如实说明，不能说成「全部已读」。
- **粉丝未读没有「只读/只置读」的版本（26.12.12 核对快照）**：`x/relation/followers/unread/count`（`docs/user/relation.md` §获取自己粉丝列表的未读状态）**读到 `count` 的同时就会把那一位未读重置**，快照里没有第二个「只查询不重置」或「稍后标记已读」的接口。所以想在消息页展示「新增粉丝数」又不动 B 站自己的红点，只能本地算（`util/FansNewCount.kt`：用粉丝明细的 `mtime` 对比上次看到的最新一条）；如果哪天要「服务端精确值」，唯一时机是**用户真正打开粉丝列表**时调它——那一刻清零本来就符合 B 站语义。

## 24. 小黑屋（封禁公示）与它的评论区：`type=6` 实测有效（26.12.12）

| 用途 | 接口 | 认证 | 出处 |
| --- | --- | --- | --- |
| 公示列表 | `GET x/credit/blocked/list?otype=0&pn=` | 匿名可调 | 快照 `docs/blackroom/banlist.md` |
| 公示详情（裁决正文） | `GET x/credit/blocked/info?id=` | 匿名可调 | 同上 |
| **公示的评论区（完整一页）** | `GET x/v2/reply/main?type=6&oid=<公示id>&mode=&pagination_str=` | 匿名可读 | 快照 `docs/comment/readme.md`「评论区类型代码」表第 6 行 |
| 公示的评论区（旧接口，**只裁剪给 3 条**） | `GET x/v2/reply?type=6&oid=<公示id>&pn=&sort=` | 匿名可读 | 同上 |

- **快照里那行标着「来源不明，有待验证」，26.12.12 实测确认有效**：`type=6` 就是小黑屋封禁信息，`oid` 用封禁公示 id，与同一条公示的 `commentSum` 对得上（`data.cursor.all_count` / `data.page.count` 都是 22）。
- **三个评论接口对 `type=6` 的返回差很多（26.12.12 实测，同一条公示 `oid=4539919`、`commentSum=22`）**：
  - 旧接口 `x/v2/reply`：**只返回 3 条**一级评论，且对所有公示都固定 3 条（换 10 条公示试过，22～948 条总数的全是 3 条）；`pn=2` 直接空页。这就是「评论怎么这么少」的直接原因——**别用它拉小黑屋评论**。
  - `x/v2/reply/wbi/main`：匿名请求直接 `-403 访问权限不足`（App 带登录 Cookie 才可能通，但实测该 Cookie 已失效时同样 -403）。
  - `x/v2/reply/main`（**不带 wbi**）：`code=0`、`replies=12`、`cursor.all_count=22`、`pagination_reply.next_offset` 有值，结构与 `wbi/main` 完全一致，`pagination_str={"offset":""}` 同样被接受。**小黑屋评论区走它**（`ReplyFragment` 传 `useWbi=false`）。
- **22 条只可见 12 条是服务端行为**：`reply/main` 第一页给 12 条，`next=2` 第二页返回空、`is_end=true`。其余 10 条多半是被删除 / 折叠的，客户端不做二次过滤。
- **`oid` 是封禁公示 id（`x/credit/blocked/list` 的 `id` 字段），不是被处罚用户的 mid**：拿 mid 去请求会落到一个不存在的评论区。
- **`type=6` 不在 `ReplyFetchPolicy.FALLBACK_REPLY_TYPES` 里**：小黑屋评论首屏空且 `commentSum > 0` 时，`ReplyFragment` 的既有兜底会按 `[17, 12, 1]` 各试一次（都是错的 oid/type，返回空）。这只是多几次请求、不影响正确性，26.12.12 决定不改既有策略。
- **匿名可读、发评论要登录**：列表、详情、评论列表都不需要登录；点赞 / 回复 / 发评论走标准评论写接口，需要 Cookie + csrf。小黑屋评论区是否允许某个账号发评论由服务端决定，客户端按错误码提示即可。

## 25. 弹幕云屏蔽：`x/dm/filter/user` 三个写口与 UID 的 CRC32 口径（26.12.12）

| 用途 | 接口 | 请求 |
| --- | --- | --- |
| 拉当前账号的规则 | `GET https://api.bilibili.com/x/dm/filter/user` | 无参（带 Cookie）；响应 `data.rule` / `data.rule1` / `data.rule2` 三个数组 |
| 加一条规则 | `POST …/x/dm/filter/user/add` | form-urlencoded：`type` + `filter` + `csrf` |
| 删一条规则 | `POST …/x/dm/filter/user/del` | form-urlencoded：`ids` + `csrf` |

- **`type` 就是分类索引**：0 关键词 / 1 正则 / 2 用户，与响应里 `rule` / `rule1` / `rule2` 一一对应（拉取时按 `item.type` 分桶，不要按数组位置猜）。
- **UID 规则提交的是哈希，不是 UID 本身**：服务端存的是弹幕接口里那个 `midHash` 口径——**把 UID 的十进制字符串逐字符喂 CRC32**，再取小写十六进制（本仓库 `player/DanmakuSelfStylePolicy.hexHash`）。所以界面上可以填数字 UID，提交前必须转成哈希；拉回来的 UID 规则也只能显示成哈希（没有反查接口）。
- **正则用 `/…/` 外壳**：加规则时把模式包在两条斜杠里提交，服务端原样存；读回来要先剥壳再编译，匹配按**不区分大小写**（与服务端和官方客户端一致）。关键词则相反——**区分大小写的朴素 `contains`**，和服务端同一口径，不做分词、不做归一化。
- **`code` 非 0 即失败**，`message` 可直接展示给用户。
- **口径来源**：三个接口的路径、参数与 UID 哈希做法取自第三方开源客户端 PiliPlus 的公开实现（`lib/http/danmaku_block.dart`、`lib/pages/danmaku_block/controller.dart`）；本节**没有本机实测回包**（需要登录态，本机没有），字段名与分桶方式按那份实现记录的响应形状写。真机首次联调时若某类规则落到别的桶里，先打印 `data` 原文核对，不要改三处分桶的对应关系去凑。
- **直播侧不做**：直播弹幕走长连接、没有 `midHash` / `weight` 这两个字段，账号规则那套判据在直播里无从下手，所以播放器只在录播模式加载云屏蔽。
