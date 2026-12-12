---
name: rebili-api-docs
description: >-
  查 B 站接口文档：仓库内 bilibili-API/docs 快照（195 份 / 710 个端点）加本技能自带的 INDEX.md
  一键定位到具体文档，按「端点 → 请求方式 → 认证 → url/body 参数表 → json 返回字段 → 错误码」的固定骨架读，
  再落到本仓库 api/ 的静态方法实现，并把 wbi 签名、Cookie、风控口径一起对齐。
  当用户说「查一下这个接口」「playurl 怎么取」「这个字段文档里写没写」「某接口要什么参数 / 要不要签名」
  「bilibili-API 里哪份文档写了 X」「这个报错码是什么意思」时使用本技能。
---

# 查接口文档：INDEX.md → 单份文档 → api/ 实现

B 站接口文档就在仓库里（`bilibili-API/docs/`，随仓库分发，git 里有）。本技能只解决三件事：
**用最少的搜索找到那一份文档**、**只读该读的段落**、**把文档结论对齐到本仓库已有实现与实测笔记**。

动手前先在仓库根读 `AGENTS.md`；改 API 解析/播放/弹幕这类易踩区，再读 `docs/agents/pitfalls.md`。

## 资料在哪、谁说了算

| 资料 | 位置 | 定位 |
| --- | --- | --- |
| 接口文档快照 | `bilibili-API/docs/`（36 个目录 / 195 份 / 710 个端点，UTF-8） | **主来源**，整份随仓库走 |
| 端点索引 | 本技能目录 `INDEX.md`（`gen-index.mjs` 生成，别手改） | 第一步就用它，按目录分节、每份一行 |
| 一手实测结论 | `docs/bilibili-api-notes.md` | **优先级高于快照**：两者冲突时信这份（含 §2 登录/wbi/csrf 三列速查表） |
| 接口 → 源码映射 | `docs/architecture-map.md` §9 | 已经实现过的接口，先看它落在哪个 `api/*.Api` |
| 完整文档站（可选） | `outputs/repos/bilibili-API-collect/` | 克隆来的上游仓库（vuepress 导航 + `assets/` 配图），在 gitignore 目录里、随时可能被清掉；**没有就跳过，不要去找** |

两份文档的差异要知道：仓库快照是**去掉图片/CSS 的纯 Markdown**（197 份含根 README），clone 那份多 `opus/` 等目录但索引更旧。默认只用快照。

## 第 1 步：定位文档

先用 `grep` 工具查本技能 `INDEX.md`（不要 `rg`/`grep` 命令，也不要通读 INDEX——380 行但每行信息密度高，按关键词捞）：

```text
grep(pattern="playurl", path=".dsh/skills/rebili-api-docs/INDEX.md")
grep(pattern="弹幕", path=".dsh/skills/rebili-api-docs/INDEX.md")
```

按业务词分不清去哪时，照这张表直接进目录：

| 想查什么 | 去哪 |
| --- | --- |
| 视频详情、分 P、合集、剧情、分区 id | `video/info.md`、`video/player.md`、`video/collection.md`、`video/video_zone.md` |
| 取流 / 清晰度与编码 / DASH / 试看 | `video/videostream_url.md`、`bangumi/videostream_url.md`、`cheese/videostream_url.md` |
| 弹幕（protobuf、XML、历史、点赞、快照、屏蔽词） | `danmaku/`（10 份） |
| 评论、楼中楼、发评论、点赞 | `comment/list.md`、`comment/action.md` |
| 搜索、热搜、搜索建议、搜索返回结构 | `search/`（4 份） |
| 直播间信息、直播取流、弹幕长连接、礼物、榜单 | `live/`（19 份） |
| 动态（发布、列表、详情、话题） | `dynamic/`（14 份） |
| 收藏夹、稍后再看、历史记录 | `fav/`、`historytoview/` |
| 用户信息、关系/关注、空间投稿 | `user/`（10 份）、`fav/` |
| 登录、扫码、刷新 Cookie、退出 | `login/`（9 份） |
| **wbi 签名**、buvid、bili_ticket、错误码表、时间戳 | `misc/`（13 份，签名看 `misc/wbi.md`） |
| 番剧 / 影视 / 课程 / 漫画 / 付费 | `bangumi/`、`cheese/`、`manga/`、`vip/`、`wallet/` |
| 私信、消息中心、通知 | `message/`（4 份）、`dynamic/` |
| 分区、排行榜、热搜榜之外的各种榜 | `video/video_zone.md`、`video_ranking/`、`live/` |

INDEX 一行读法：`文件 | 标题 | 请求方式 | 认证 | 端点`。`+N` 表示该文档还有 N 个端点没列；端点列最多 3 条，**同一接口常有 web / app / wbi 三个版本**（如 `x/player/playurl` 与 `x/player/wbi/playurl`），别只看第一条。

## 第 2 步：只读该读的段落

每份文档骨架固定，按这个顺序读，**中间几百行的示例 JSON、封面图、gif 一律跳过**：

1. `# 标题` —— 中文名，对不上 INDEX 的标题就说明索引过期了。
2. `> https://api.bilibili.com/...` 引用块 —— 端点；同块多行通常是「新旧 / web 与 app」并存，取最靠近正文参数表的那条。
3. `*请求方式：GET|POST*` 与 `**认证方式：**` —— 认证写 `Cookie(SESSDATA)` 就是要登录态，写 `APP` 是移动端鉴权头，写 `—` 是匿名可调。
4. `**url 参数：**` / `**body 参数：**` 表 —— 列是「参数名 / 类型 / 内容 / 必要性 / 备注」，`必要性` 列就是校验清单。
5. `**json 回复：**` 表 —— 先读根对象（`code` / `message` / `ttl` / `data`），再按需下钻 `data` 的子表；字段类型（`num` / `str` / `obj` / `arr`）决定解析方式。
6. 文末错误码/备注 —— 只有要判 `code` 分支时才读。

一次只读一份；跨两份（比如「取流 + 弹幕」）分两次读，别把两份整读进来。

## 第 3 步：落到代码

- 本仓库的 `api/` 全是**同步阻塞**静态方法，一个接口一个方法，返回 `org.json` 对象；没有 Retrofit、没有 DI。新增接口照 `api/PlayerApi.java`、`api/VideoInfoApi.java` 的写法抄骨架。
- 网络请求包进 `CenterThreadPool.run { }`；UI 侧只拿结果。
- **wbi 签名已有实现**：`api/ConfInfoApi.java` 的 `signWBI(String)`（内部 `w_rid` + `wts`）。带 `wbi/` 的路径都要签，不签多半 `-352` / `-403`；但**有的接口看着像 wbi 其实不签**（如 `api/FeedbackApi.java` 顶部注释明确写了不要调 `signWBI`），照已有实现的注释走，别凭路径猜。
- Cookie 与登录态：`api/CookiesApi.java`；`csrf` 就是 `bili_jct`。
- 解析完再回头核对 `docs/bilibili-api-notes.md` 有没有这条接口的实测坑（字段类型、参数口径、返回值会骗人）。

## 四个必须先判的点

1. **快照会滞后**：文档写的不等于线上还在。已实现过的接口以 `docs/bilibili-api-notes.md` 与源码为准；新接口先跑一次最小请求验证（L1 级：状态码 + 关键字段能读出来）。
2. **web 端还是 app 端**：同一功能两套接口，鉴权头、UA、referer 都不同。手表端走的多数是 web 接口 + Cookie，别把 `APP` 认证的接口直接搬过来。
3. **要不要登录 / 要不要签名 / 要不要 csrf**：先看 INDEX 的「认证」列，再看 `bilibili-API/docs/misc/wbi.md` 与 notes §2 的三列表。
4. **分页口径**：`pn` 从 1 开始、`ps` 有上限（常见 20/50），返回里的 `has_more` / `page` 别自己算。

## 常见坑（踩过就别再踩）

- **`-412` 是风控**，不是参数错：请求头/频率/设备指纹问题，改参数没用。
- **字段类型别猜**：文档 `num` 的字段可能超出 int（时间戳、`delta`），用 `getLong`/`optLong`；notes §18 有 `getInt` 截断的真实反馈。
- **`data` 可能为 `null`**：接口失败时 `code != 0`，`data` 常是 `null` 而非空对象，直接 `getJSONObject("data")` 会 NPE。
- **同一接口多版本**：`x/web-interface/view` 与 `x/web-interface/wbi/view` 返回字段有差，写解析前确认用的是哪条。
- **文档里的示例 URL 带 query**：INDEX 已去掉 query；真实参数名以参数表为准，别照抄示例串。

## 何时**不要**用这份快照

- 靠**逆向官方客户端 / 官方 H5** 得到的接口、编码表、错误码映射：不进公开仓库，也不写进这份索引（见 `AGENTS.md` 的私有功能红线）。
- 需要移动端私有签名（`appkey`/`sign`、`access_key` 派生）的结论：只留 `private/`，公开侧最多留门面与条件挂点。

## 维护

- 快照更新（`bilibili-API/docs/` 有增删）后重跑一次：在仓库根执行 `node .dsh/skills/rebili-api-docs/gen-index.mjs`，`INDEX.md` 会被整份重写（顶部带生成日期与统计）。
- `INDEX.md` 是生成物，**别手改**；发现索引与文档不符，先重跑生成器再判断。
- 新增/修改本技能后跑一遍 markdownlint：`npx --yes markdownlint-cli2 ".dsh/**/*.md"`，要求 0 错误。
