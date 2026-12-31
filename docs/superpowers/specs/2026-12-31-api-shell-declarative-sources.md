# API 层壳化与声明式接口源设计

> 日期：2026-12-31；源码基线：`5edf9f8e6`（`main`）。
> 状态：设计草案，尚未实施。文中的接口名、字段名和包名都是建议，不代表已有代码。
> 目标：先把界面与数据来源隔开（壳化），再用声明式接口配置驱动 API 调用，最后开放多源分发。

## 1. 结论与范围

已确认的两项决定：

| 决定 | 含义 |
| --- | --- |
| 线上分发数据，不分发代码 | 下发的是接口地址、参数、签名方式和字段映射，客户端不加载任何可执行内容 |
| JSON 库必须兼容 Android 4.4 | `minSdk 19` 不变，库选型与接入都以 4.4 实测为放行条件 |

推进顺序：

1. 按业务域定义契约（接口 + 应用自有数据模型），页面只依赖契约。
2. 第一版实现直接包装现有 `api/` 类，行为不变。
3. 接入 JSON 库和声明式执行器，用 APK 内置配置驱动契约实现。
4. 实现源协议，接入官方源；协议从第一天按多源设计。
5. 开放第三方源。

本设计不包含：

- 把网络层整体改写成 Kotlin。新代码用 Kotlin，碰到哪个文件顺手迁哪个；`util/NetWorkUtil.java` 不迁或最后迁，执行器直接调用它。
- 取流与播放。`playurl`、DASH、换线属于[播放与视频源插件化规划](2026-12-04-playback-source-plugin-roadmap.md)的 `VideoSource`，本文只管内容与操作类接口。
- 分发或加载任何代码（dex、脚本、表达式）。

### 完成定义

- 页面不直接调用 `XxxApi`，换掉某个业务域的实现时不改页面。
- 某个接口改了地址或字段名时，只更新一份配置就能修复，不用发版。
- 任何配置（含被篡改的）都无法让登录 Cookie、`access_key` 或 csrf 发往 B 站白名单以外的主机。
- 拉取、验签、解析任一步失败时，回到 APK 内置配置，功能不退化。
- 没有 `private/` 时公开构建只用内置配置，不发起任何自建服务器请求。

## 2. 现状盘点

| 项 | 数据（基线 `5edf9f8e6`） |
| --- | --- |
| `api/` 目录 | 67 个文件（50 个 `.java`、17 个 `.kt`），约 2 万行；最大的是 `PlayerApi.java` 1776 行、`DynamicApi.java` 1342 行 |
| `util/NetWorkUtil.java` | 1793 行，主客户端、Cookie、重定向、重试、csrf 都在这里 |
| `api/` 之外调用 API 类的文件 | 204 个 |
| `api/` 之外直接用 `NetWorkUtil` 的文件 | 48 个 |
| 用到 `JSONObject` 的文件 | 145 个 |
| JSON 库 | 无，全部 `org.json` 手工拆包；根 `build.gradle` 注明 `kotlin.plugin.serialization` 是因无模块使用而移除 |

典型写法见 `api/WatchLaterApi.java`：URL 拼在方法里，`getJSONObject("data")` 逐层取值，直接构造 `model/VideoCard`，返回 `ArrayList`。字段改名或类型变化只会在运行时抛 `JSONException`，或静默得到默认值。

一个与本设计相关的现存缺口：`newTaggedRequestBuilder()` 的注释要求所有请求从它构造，但约 10 处直接用 `Request.Builder()`（如 `service/DownloadService.kt`、`service/download/DownloadHttpSession.kt`、`activity/player/PlayerRecovery.kt`），而 `isStaleGeneration` 对无标签请求放行。执行器必须只用带标签的构造器（见 §6）。

## 3. 目标分层

```text
页面 / Adapter / Service
        ↓ 只依赖契约
契约层：按业务域的 Repository 接口 + 应用自有模型 + ApiResult
        ↓
实现层：① 内置包装（调用现有 XxxApi）
        ② 声明式执行器（读接口配置）
        ↓ 只通过宿主能力访问网络与凭据
宿主能力：NetWorkUtil、WBI/APP 签名、凭据注入、域名白名单、日志脱敏
        ↑
配置来源：APK 内置配置 < 官方源（私有仓提供）< 用户指定源
```

与其他插件规划的关系：

- 播放：`VideoSource` 负责取流和播放会话；它需要的详情、历史上报等内容接口可以调用本文的契约，但取流本身不进声明式配置。
- 主题：[主题插件系统设计](2026-12-16-theme-plugins.md)的 6B 决定"通用层负责标识、安装、版本、启停和卸载"。接口源复用这套生命周期和插件管理入口，不另做一套。

## 4. 契约

契约按业务域划分，数据模型按应用需要设计，不照搬 B 站 JSON 结构。以稍后再看为例：

```kotlin
interface WatchLaterRepository {
    fun list(filter: WatchLaterFilter): ApiResult<List<VideoCardData>>
    fun add(aid: Long): ApiResult<Unit>
    fun remove(aid: Long): ApiResult<Unit>
    fun clearWatched(): ApiResult<Unit>
}

sealed class ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>()
    data class BizError(val code: Int, val message: String) : ApiResult<Nothing>()
    object NeedLogin : ApiResult<Nothing>()
    data class NetworkError(val cause: Throwable) : ApiResult<Nothing>()
    data class ParseError(val detail: String) : ApiResult<Nothing>()
}
```

- 契约方法是阻塞调用，调用方继续包在 `CenterThreadPool.run { }` 里，与现有 204 个调用方的线程用法一致。是否另加 `suspend` 外壳见 §11。
- `ApiResult` 把 `-101` 未登录、业务错误码、网络失败、解析失败分开。现在 `WatchLaterApi.delete` 这类方法直接返回 `code` 整数，调用方各自判断，口径不一。
- 过渡期契约模型可以和 `model/VideoCard` 互转，页面分批切换，不要求一次改完。
- 契约放在新包（建议 `com.RobinNotBad.BiliClient.data.<业务域>`），仍在 `:app` 内编译；拆 Gradle module 不是任何阶段的前提。

## 5. 声明式接口配置

一份配置描述一个接口：请求怎么发、响应怎么映射到契约模型。草案：

```json
{
  "id": "watchlater.list",
  "version": 3,
  "minHost": 1,
  "request": {
    "method": "GET",
    "url": "https://api.bilibili.com/x/v2/history/toview/web",
    "query": { "viewed": "{filter.viewed}" },
    "auth": "web_cookie",
    "sign": "none"
  },
  "response": {
    "code": "$.code",
    "message": "$.message",
    "items": "$.data.list",
    "nullItemsAsEmpty": true,
    "map": {
      "aid": { "path": "aid", "type": "long" },
      "bvid": { "path": "bvid", "type": "string" },
      "title": { "path": "title", "type": "string" },
      "cover": { "path": "pic", "type": "url" },
      "upName": { "path": "owner.name", "type": "string", "default": "" },
      "view": { "path": "stat.view", "type": "long", "default": 0 },
      "progress": { "path": "progress", "type": "int", "default": 0 },
      "duration": { "path": "duration", "type": "long", "default": 0 }
    }
  }
}
```

配置能表达的内容只有下面几类，执行器对其余字段一律拒绝：

| 类别 | 允许的取值 |
| --- | --- |
| 方法与编码 | `GET`；`POST` 的 `form` / `multipart` / `json` 三种请求体 |
| 参数来源 | 字面量、契约入参占位符（如 `{filter.viewed}`）、宿主登记的值（如 `{host.csrf}`） |
| 凭据方式 `auth` | `guest`（游客 Cookie）、`web_cookie`、`access_key`；由宿主注入，配置里看不到值 |
| 签名方式 `sign` | `none`、`wbi`、`app`；算法由宿主实现，配置只按名字引用 |
| 字段映射 | 路径取值、类型转换、默认值、宿主登记的少量转换（如 `url` 补 `https:`） |

- 不支持表达式、条件分支、循环或脚本。确实需要逻辑的接口留在内置实现里，不进配置。
- `minHost` 是宿主能力版本。配置要求的能力本机没有时，忽略这份配置，用低一级来源。
- 展示用格式（如"万观看"）由界面按模型数值生成，不进配置。

只能留在壳里、配置无法替代的能力：WBI 与 APP 签名、取流与换线、弹幕 XML/protobuf 解析、直播 WebSocket、登录与 Cookie 刷新、csrf、域名白名单与凭据注入。

## 6. 执行器与安全边界

执行器是"配置 → 请求 → 映射 → `ApiResult`"的通用实现。下面几条在执行器里强制执行，不信任配置自己的声明：

1. **目标主机**：URL 必须是 `https`，主机必须通过 `NetWorkUtil.isBilibiliHost`。`auth` 不是 `guest` 时这条没有例外。
2. **第三方源访问站外域名**：只允许 `auth=guest` 且不带 Cookie、`access_key`、csrf；这类域名还要满足 `res/xml/network_security_config.xml` 的 TLS 要求，不为此扩大明文白名单。
3. **凭据**：执行器从宿主取 Cookie、`access_key`，csrf 只取 `NetWorkUtil.currentCsrf()`；配置和映射结果都拿不到原始凭据。
4. **账号代际**：请求必须经 `NetWorkUtil.newTaggedRequestBuilder()` 构造，或直接调用已经这样构造的 `NetWorkUtil.get/post`，保证 Set-Cookie 的代际检查生效。
5. **重定向与 Cookie 来源**：沿用主客户端的手动跟跳白名单和 Set-Cookie 来源校验，执行器不新建绕过它们的客户端。
6. **资源上限**：响应体大小、JSON 嵌套深度、列表条数、映射字段数都设上限；具体数值在低配手表上测量后确定。
7. **日志**：请求日志走 `NetWorkUtil.maskUrl` 同一套脱敏清单，不记录响应正文中的用户数据。
8. **失败回退**：配置解析失败、映射类型不符、连续返回解析错误时，本次调用退回内置配置并记一次来源失败，不把错误当成"空列表"。

## 7. 源协议

一个源由三层数据组成，格式本身放在公开仓：

| 层 | 内容 |
| --- | --- |
| 源描述 | 源 id、名称、协议版本、配置索引地址、签名公钥指纹 |
| 配置索引 | 每个接口配置的 id、版本、`minHost`、下载地址、SHA-256 |
| 接口配置 | §5 的单个接口描述 |

- **签名**：索引和配置都要验签。算法必须是 API 19 原生支持的，候选为 `SHA256withECDSA`（P-256）或 `SHA256withRSA`；Ed25519 在老系统上没有原生实现，排除。最终选择以 4.4 模拟器实测为准。
- **信任**：官方源公钥内置在 APK。第三方源在添加时显示公钥指纹由用户确认，之后只接受同一公钥签名的更新；公钥变化时拒绝更新并提示用户。
- **覆盖顺序**：同一接口 id 按"内置 < 官方源 < 用户指定源"取最高的可用版本；用户可以对单个接口或整个源一键回到内置配置。
- **离线**：已验签的配置缓存在应用私有目录；缓存损坏或签名不再有效时丢弃缓存，回到内置配置。

公开仓与私有仓的划分（依据 `AGENTS.md`「私有功能仓库」）：

| 内容 | 位置 |
| --- | --- |
| 契约、执行器、配置格式、源协议格式、验签逻辑 | 公开仓 |
| APK 内置的默认配置（仅依据公开资料编写） | 公开仓 |
| 依赖自行逆向或抓包结论的接口配置 | 私有仓 |
| 官方源的服务器地址、拉取与更新策略、配套脚本和部署文档 | 私有仓，公开仓只通过 `util/OptionalFeatures.kt` 门面挂接 |

## 8. JSON 库选型

选 kotlinx.serialization：

| 库 | 4.4 | 结论 |
| --- | --- | --- |
| kotlinx.serialization | 纯 Kotlin，编译期生成序列化代码，运行时不靠反射 | 选用。需要加回 `kotlin.plugin.serialization` |
| Moshi | 可用 | 代码生成要 KSP（已移除），否则走反射，手表上慢 |
| Gson | 可用 | 靠反射，R8 规则多；会把 Kotlin 非空字段填成 `null` |

- 契约模型用 `@Serializable` 数据类；执行器把响应解析成 `JsonElement` 树，再按配置的路径取值。两种用法共用一个库。
- 版本跟随项目的 Kotlin 2.0.0，候选 `kotlinx-serialization-json` 1.7.x。版本兼容和 4.4 可用性是本设计的推断，接入时必须实测（§10）。
- 没有迁移的代码继续用 `org.json`，不为统一而批量改写。
- 按 `AGENTS.md`"不轻易引入新第三方库"，接入前记录包体增量和 4.4 冷启动耗时，作为是否放行的依据。

## 9. 分阶段迁移

每一阶段独立分支、独立提交、可单独回退；前一阶段没有验证证据就不扩大范围。

| 阶段 | 改动 | 放行条件与回退 |
| --- | --- | --- |
| 0. 基线 | 记录 `WatchLaterApi` 的 6 个调用方行为，补齐列表解析、空列表、`-101`、HTML 风控页的单测 | 不改生产代码 |
| 1. 契约试点 | 新增 `WatchLaterRepository` 与内置包装实现，6 个调用方改用契约 | 行为与基线一致；回退只需改回调用点 |
| 2. 按业务域推广 | 小域先行（历史、收藏、关注、消息……），`PlayerApi` 与取流相关部分按播放规划处理 | 每个域单独提交与验证 |
| 3. 执行器 | 接入 kotlinx.serialization，实现执行器，用内置配置驱动稍后再看；运行开关可切回内置包装 | 4.4 实测通过、包体与启动耗时有记录；开关默认旧实现，验证后再改默认 |
| 4. 官方源 | 源协议、验签、缓存、覆盖顺序；官方源接入写在私有仓 | 无 `private/` 的公开构建不发起自建服务器请求，结果与阶段 3 一致 |
| 5. 第三方源 | 添加源、指纹确认、单接口回退、插件管理入口 | 另做一次安全评审后开放 |

阶段 1、2 不依赖 JSON 库，可以先做。阶段 3 之后，迁移某个业务域时再把它的内置包装换成配置驱动，不要求一次换完。

## 10. 验证

遵循 `docs/agents/testing.md`：

- **L0**：双版 Debug 构建，`:app:testStandardDebugUnitTest`，涉及共存差异再跑 `:app:testCoexistDebugUnitTest`；有 `private/` 与无 `private/` 两种公开构建都要过。执行器单测覆盖：路径取值、类型不符、缺字段默认值、超出上限、非白名单主机被拒、`guest` 请求不带凭据、验签失败回退。
- **L1**：4.4 模拟器上跑 kotlinx.serialization 解析与验签；用 HTTP 追踪日志核对执行器请求的主机、状态码和脱敏后的 URL；记录配置来源切换（内置 / 官方 / 用户源）的日志行。
- **L2**：契约切换后的列表页、空列表、未登录提示由人工确认，每批交接单不超过 8 条。

## 11. 待决事项

- 契约用阻塞函数还是 `suspend`：阻塞函数改动小、与现有调用方一致；`suspend` 便于以后取消请求。建议先阻塞，之后按需加外壳。
- 第三方源的开放时间与入口位置，需要和[手表端设置整理方案](2026-12-18-settings-reorganization.md)里的插件管理入口一起定。
- §2 提到的无标签请求是否先单独修（对无标签请求按旧代际处理，或改用带标签的构造器），与本设计无依赖，可独立排期。
- 资源上限的具体数值，在低配手表上测量后确定。

## 12. 文档维护

本文件是未实施的活规划。实施后按实际架构更新 `docs/architecture-map.md` §6，功能变化更新 `docs/FEATURES.md`，完成与剩余项记 `docs/review/fix-progress.md`；全部落地后按 `docs/agents/docs.md` 回迁结论再归档。
