# 屏幕数据贡献：隐私说明

本文件说明「屏幕数据贡献」这项功能**收集什么、不收集什么、保留多久、怎么撤回**。
它是 `docs/display-samples.md`（报文契约）对应的用户侧说明，客户端实现见
`app/src/main/java/com/RobinNotBad/BiliClient/util/display/`。

## 1. 这项功能是做什么的

手表与词典笔的屏幕形状千差万别（圆屏、大 R 角、椭圆、带缺口），界面适配只能靠真实机型的数据来调。
贡献屏幕数据，就是把**屏幕几何信息**和**你主动提交的适配效果反馈**发到项目自建服务器，
用来改进各机型的界面适配。

## 2. 授权方式：独立、默认关闭、单独同意

- **默认关闭**：不升级、不点任何东西，这项功能一个字节都不会发。
- **独立授权**：与「匿名使用统计」「崩溃自动上报」的开关和同意**完全解耦**——
  同意或拒绝屏幕数据贡献，不影响那两项；那两项的开关也不影响这一项。
- **单独同意**：第一次使用贡献入口时会弹一份独立说明（收集什么 / 不收集什么 / 怎么撤回），
  点「同意并开启」才会记下同意；同意后**不会自动上传**，只有你点「贡献屏幕数据」时才会采集并入队。
- **版本键独立**：同意记录用 `DisplayContributionPrefs.CONSENT_VERSION`，
  不改 `TerminalApi.PRIVACY_VERSION`，所以老用户不会被重新弹同意，现有统计也不会被连带停掉。
  说明文案改过之后 `CONSENT_VERSION` +1，旧版本的同意不再算数，需要重新同意。
- **上传前可查看**：「设置 - 关于与帮助 - 查看即将上传的数据」展示的是**将要上传的完整 JSON 原文**
  （可滚动、可复制），不是摘要。

## 3. 收集字段清单（样本报文）

报文版本 `schemaVersion = 1`，几何算法版本 `client.geometryVersion = 1`，体积上限 64 KiB。

| 字段 | 类型 / 单位 | 说明 |
| --- | --- | --- |
| `schemaVersion` | int | 固定 1 |
| `sampleId` | string | 每次生成样本时**新生成**的随机 UUID，不复用、不派生自任何设备标识 |
| `client.appVersionName` | string（≤32 字符） | 应用版本名 |
| `client.appVersionCode` | int | 应用版本号 |
| `client.flavor` | string | `standard` / `coexist` |
| `client.geometryVersion` | int | 几何算法版本，当前固定 1 |
| `device.category` | string | `watch` / `phone` / `dictionary_pen` / `other`（按短边与品牌线索粗分） |
| `device.brand` | string（≤32 字符） | **可选**：「包含设备型号」关闭时整个字段省略 |
| `device.model` | string（≤64 字符） | **可选**：同上 |
| `device.sdkInt` | int | Android API 级别 |
| `display.physicalWidthPx` / `physicalHeightPx` | int / 像素 | 物理屏幕尺寸 |
| `display.windowWidthPx` / `windowHeightPx` | int / 像素 | 窗口尺寸 |
| `display.densityDpi` | int / dpi | 实际生效的 DPI |
| `display.density` | float | 密度倍率 |
| `display.fontScale` | float | 字体缩放倍率 |
| `display.uiScale` | float | 界面大小倍率 |
| `display.rotation` | int（0–3） | 屏幕方向 |
| `display.systemReportsRound` | bool | 系统是否报告为圆屏 |
| `display.insets` | 4 个 int / 像素 | 状态栏 / 导航栏留出的边距 `{left, top, right, bottom}` |
| `display.cutout` | 4 个 int / 像素，或 `null` | 屏幕缺口；取不到就是 `null`（键保留） |
| `calibration.source` | string | `manual` / `preset` / `auto` |
| `calibration.shape` | string | `rect` / `rounded` / `circle` / `ellipse` |
| `calibration.bounds` | 4 个 int / 像素 | 校准得到的安全边界 |
| `calibration.radii` | 4 个 int / 像素 | 四角圆角半径 |
| `calibration.center` | `{x, y}` / 像素 | **由边界推导**，调用方不各写一份 |
| `calibration.diameterPx` | float / 像素 | 圆屏直径；非圆屏为可视区域短边 |
| `calibration.semiAxes` | `{a, b}` / 像素 | 可视区域半轴 |
| `calibration.previewConfirmed` | bool | 校准时是否确认过预览 |
| `calibration.autoDetected` | `{shape, bounds, radii}` 或 `null` | 自动识别结果；没有就是 `null` |
| `calibration.paddingPercents` | `{h, top, bottom}` / 百分比 | 界面边距设置 |
| `layout.roundMode` | bool | 圆屏排版开关 |
| `layout.immersive` | bool | 沉浸式全屏开关 |
| `layout.topbarHeightPx` | int / 像素 | 顶栏高度 |
| `result.clipped` / `unclickable` / `overWhitespace` | bool | 默认全 false（采集时还没有反馈） |
| `result.pages` | string[] | 默认空数组 |
| `result.rating` | int（0–5） | 默认 0 |

## 4. 收集字段清单（适配效果反馈）

只有你在「适配效果反馈」里主动提交时才会有。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `schemaVersion` | int | 固定 1 |
| `feedbackId` | string | 每次新生成的随机 UUID |
| `client.*` / `device.*` | 同上 | 与样本报文同口径 |
| `page` | string | `player` / `shortvideo` / `reply` / `list` / `dialog` / `settings` / `disguise` / `other` |
| `issues` | string[]（≤6 项，去重） | `clipped` / `unclickable` / `over_whitespace` / `misaligned` / `text_too_small` / `other` |
| `rating` | int（0–5） | 整体评分 |
| `comment` | string（≤200 字） | 备注；写入前去掉控制字符 |

反馈报文**不带 `sampleId`**：关联到具体样本会让反馈变成可追溯到某次采集的记录，这里不需要。

## 5. 禁止收集清单

报文里**不会出现**下列任何内容（契约 §0.3，客户端构造与单测都有断言）：

- B 站账号、UID、Cookie、Token
- IMEI、Android ID、序列号等任何设备唯一标识
- 观看记录、搜索记录、收藏、关注
- 位置信息
- 截图、页面内容、界面文字
- 现有统计用的 `install_id` / `device_key`：新接口**不走** `TerminalApi.headers()`，
  自己组请求头，且不带 Cookie

## 6. 数据最小化

- **只在主动贡献时采集**：同意之后不会后台定时采集，只有点「贡献屏幕数据」才采一份。
- **型号默认不带**：「包含设备型号」默认关闭，关闭时 `device.brand` / `device.model` 整个字段省略。
- **本地先自校验**：几何不合法（边界越界、可视区域低于物理尺寸的 70%、数值非有限等）就**不上传**，
  并给出可读原因；体积超过 64 KiB 也不上传。
- **本地按内容哈希去重**：同一份几何不重复入队。
- **有限重试**：每条最多 4 次，指数退避（5 分钟起，封顶 6 小时），超限丢弃并记状态。
  冷启动补传每次启动最多 3 条，且每条发出前都重新过一遍授权闸。
- **队列有上限**：本地队列最多 12 条、单文件不超过 192 KiB。
- **上传失败不影响使用**：所有网络请求都在后台线程池里，异常只写进「上次贡献状态」，
  本地校准完全离线可用。

## 7. 保留期限

服务端保留 **180 天**，到期删除（契约 §4）。撤回授权不会自动删除已上传的历史数据，
如需删除请通过「设置 - 关于与帮助 - 反馈与建议」联系开发组。

## 8. 怎么撤回

两条路，效果相同：

1. 「设置 - 关于与帮助」里关掉「贡献屏幕数据」开关；
2. 贡献入口里的「撤回授权并清空待上传队列」。

撤回后：立即停止上传（已经在途的那条会被直接丢弃）、清空待上传队列、清掉同意记录与开关，
下次再贡献需要重新同意。

## 9. 端点

- `POST {BASE_URL}/display/sample`
- `POST {BASE_URL}/display/feedback`
- `GET {BASE_URL}/display/presets`

`BASE_URL` 见 `api/TerminalApi.java`。响应 HTTP 恒 200，**按 body 的 `code` 判断**
（`0` 成功、`400` 字段或几何非法、`413` 体积超限、`429` 限流）。
预设本阶段固定 `available:false`、`presets:[]`，客户端取不到或解析失败**绝不影响本地校准**。
