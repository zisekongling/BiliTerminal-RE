# 屏幕样本数据契约（客户端 ↔ 服务端 ↔ 测试样本）

本文是**客户端上报、服务端入库、管理后台、测试样本导出**四方共用的唯一口径。
新增字段必须先改这里，再改三端实现。单位一律写在字段名里（`Px` / `Dpi` / 比例无量纲）。

## 0. 总则

1. 网络协议是**独立的 JSON**，与本地配置串（`screen_profile_v1`，逗号分隔 12 段整数）**无关**，
   不得把本地配置串直接当网络协议上传，也不得让服务端依赖它的格式。
2. 每个报文带 `schemaVersion`（当前 `1`）。服务端收到 `schemaVersion` 缺失、`< 1` 或 `> 1` 一律拒绝（`code=400`），
   不做「尽力解析」；升级时新增字段必须可选，服务端忽略未知字段。
3. **禁止出现**下列任何内容（客户端不生成、服务端不落库、后台不展示）：
   B 站账号 / UID / Cookie / Token / 登录凭证 / IMEI / Android ID / 设备序列号 /
   观看记录 / 精确位置 / 屏幕截图 / 页面内容 / 现有统计系统的 `install_id` 与 `device_key`。
4. 样本用**客户端随机生成的 `sampleId`**（每次生成待上传样本时新生成一个 UUID，不复用、不派生自任何设备标识）。
   幂等与去重只依赖它和内容哈希，不依赖任何长期安装标识。
5. 上传体积上限 **64 KiB**（65536 字节），超限服务端返回 `code=413`。
6. 所有字符串字段：去除控制字符后按下列上限截断，超限直接拒绝（`code=400`）而不是静默截断。

## 1. 样本上报 `POST /terminal/display/sample`

`Content-Type: application/json`。成功返回 `{"code":0,"msg":"","sampleId":"…","duplicate":false}`；
`duplicate=true` 表示幂等命中（同 `sampleId` 或同内容 24 小时内已入库），不算失败。
失败返回 `{"code":<非 0>,"msg":"…"}`：`400` 字段/几何非法、`413` 体积超限、`429` 触发限流。

```json
{
  "schemaVersion": 1,
  "sampleId": "6f1c0f0e2b7a4d1c9a3e5b7d8f0a1c2e",
  "client": {
    "appVersionName": "26.12.24",
    "appVersionCode": 26122401,
    "flavor": "standard",
    "geometryVersion": 1
  },
  "device": {
    "category": "watch",
    "brand": "HUAWEI",
    "model": "Watch GT 4",
    "sdkInt": 30
  },
  "display": {
    "physicalWidthPx": 466,
    "physicalHeightPx": 466,
    "windowWidthPx": 466,
    "windowHeightPx": 466,
    "densityDpi": 320,
    "density": 2.0,
    "fontScale": 1.0,
    "uiScale": 1.0,
    "rotation": 0,
    "systemReportsRound": true,
    "insets": { "left": 0, "top": 0, "right": 0, "bottom": 0 },
    "cutout": null
  },
  "calibration": {
    "source": "manual",
    "shape": "circle",
    "bounds": { "left": 6, "top": 3, "right": 6, "bottom": 9 },
    "radii": [0, 0, 0, 0],
    "center": { "x": 233.0, "y": 233.0 },
    "diameterPx": 454.0,
    "semiAxes": { "a": 227.0, "b": 227.0 },
    "previewConfirmed": true,
    "autoDetected": null,
    "paddingPercents": { "h": 0, "top": 0, "bottom": 0 }
  },
  "layout": {
    "roundMode": true,
    "immersive": true,
    "topbarHeightPx": 48
  },
  "result": {
    "clipped": false,
    "unclickable": false,
    "overWhitespace": false,
    "pages": [],
    "rating": 0
  }
}
```

### 1.1 字段口径

| 字段 | 类型 | 必填 | 口径 |
| --- | --- | --- | --- |
| `client.appVersionName` | string ≤32 | 是 | 应用版本名 |
| `client.appVersionCode` | int ≥0 | 是 | 应用版本号 |
| `client.flavor` | string ≤16 | 是 | `standard` / `coexist` |
| `client.geometryVersion` | int ≥1 | 是 | 几何算法版本（`ScreenProfile` 结构变更时 +1），与 `schemaVersion` 独立 |
| `device.category` | enum | 是 | `watch` / `phone` / `dictionary_pen` / `other` |
| `device.brand` | string ≤32 | 否 | 用户关闭「包含设备型号」时**整个字段省略**（不是空串） |
| `device.model` | string ≤64 | 否 | 同上 |
| `device.sdkInt` | int 1..40 | 是 | `Build.VERSION.SDK_INT` |
| `display.physicalWidthPx` / `physicalHeightPx` | int 16..16384 | 是 | **物理屏幕**像素（`getRealMetrics`），与旋转无关的当前值 |
| `display.windowWidthPx` / `windowHeightPx` | int 1..16384 | 是 | 当前窗口像素，不得大于对应物理值 |
| `display.densityDpi` | int 40..1280 | 是 | 系统原始 DPI |
| `display.density` | float 0.25..8 | 是 | 应用实际 density |
| `display.fontScale` | float 0.5..3 | 是 | 应用生效的字体缩放 |
| `display.uiScale` | float 0.25..4 | 是 | 应用界面缩放倍率（`SettingsKeys.DPI`） |
| `display.rotation` | int 0..3 | 是 | `Display.getRotation()` |
| `display.systemReportsRound` | bool | 是 | 系统是否报告圆屏（SDK<23 恒 false） |
| `display.insets` | object | 是 | 系统栏/窗口 Insets，像素，四边非负，单边 ≤ 物理对应边 |
| `display.cutout` | object\|null | 否 | `{"left":…,"top":…,"right":…,"bottom":…}`，取不到为 `null` |
| `calibration.source` | enum | 是 | `manual`（用户手动）/ `preset`（云端预设）/ `auto`（仅自动识别） |
| `calibration.shape` | enum | 是 | `rect` / `rounded` / `circle` / `ellipse`（**用户确认的形状**） |
| `calibration.bounds` | object | 是 | 可视区域四边**向内**像素，`left/top/right/bottom` ≥0 |
| `calibration.radii` | int[4] | 是 | 顺序：左上、右上、右下、左下（与 `ScreenProfile.radii` 一致） |
| `calibration.center` | object | 是 | 圆心/椭圆中心，**物理屏幕坐标**，float |
| `calibration.diameterPx` | float >0 | 是 | 圆屏直径；非圆屏填可视区域短边 |
| `calibration.semiAxes` | object | 是 | `a` 横向半轴、`b` 纵向半轴，float >0 |
| `calibration.previewConfirmed` | bool | 是 | 是否经过预览确认 |
| `calibration.autoDetected` | object\|null | 否 | 自动识别结果 `{shape, bounds, radii}`，无则 `null` |
| `calibration.paddingPercents` | object | 是 | 原有百分比边距 `{h, top, bottom}`，0..30 |
| `layout.roundMode` | bool | 是 | 圆屏排版开关 |
| `layout.immersive` | bool | 是 | 沉浸式开关 |
| `layout.topbarHeightPx` | int 0..512 | 是 | 顶栏高度 |
| `result.clipped` | bool | 是 | 是否出现裁切 |
| `result.unclickable` | bool | 是 | 是否存在点不到的按钮 |
| `result.overWhitespace` | bool | 是 | 是否过度留白 |
| `result.pages` | string[] ≤8 | 是 | 出问题的页面类型，元素取自 `player` / `shortvideo` / `reply` / `list` / `dialog` / `settings` / `disguise` / `other` |
| `result.rating` | int 0..5 | 是 | 用户评价，0 = 未评价 |

`display` 描述**物理屏幕轮廓 + 系统限制**，`calibration` 描述**用户确认的可视区域**，
`layout` 描述**个人布局偏好**，三者在库里必须分列存储，不得混算成「设备参数」。

### 1.2 服务端几何有效性校验（必须全部通过才入库）

记 `w = physicalWidthPx - bounds.left - bounds.right`、`h = physicalHeightPx - bounds.top - bounds.bottom`。

1. `w ≥ 1`、`h ≥ 1`；每条边 `<` 对应物理边长。
2. `w * 2 ≥ physicalWidthPx` 且 `h * 2 ≥ physicalHeightPx`（可视区域不得小于物理的一半）；
   低于 **70%** 的样本入库但打异常标记 `small_visible`（客户端本身不允许低于 70%，出现即说明客户端或数据异常）。
3. `radii` 恰好 4 个，每个 `0 ≤ r ≤ min(w, h) / 2`。
4. `shape = circle` 时要求 `|w - h| ≤ 2`；`shape = rect` 时要求四个半径全为 0；否则打异常标记 `shape_mismatch`（仍入库，供人工审核）。
5. `center` 落在物理屏幕矩形内；`semiAxes.a ≤ physicalWidthPx / 2`、`semiAxes.b ≤ physicalHeightPx / 2`。
6. `shape ∈ {circle, ellipse}` 时，`|center.x - (bounds.left + w / 2)| ≤ physicalWidthPx * 0.02` 且纵向同理，否则打异常标记 `eccentric`（偏心屏是真实存在的，只标记不拒绝）。
7. `autoDetected` 非空时逐边比较：任一边 `|校准 - 自动| > 物理对应边 * 0.25` 打异常标记 `auto_mismatch`（用于统计自动识别错误率）。
8. 数值一律有限（拒绝 `NaN` / `Infinity` / 字符串数字）；布尔必须是 JSON 布尔。

### 1.3 去重、幂等与限流

- `sampleId` 在库内唯一（`UNIQUE`，空串不参与）。重复提交返回 `code=0, duplicate=true`，不新增行。
- 内容去重键 = `sha256(规范化后的 device.category | device.brand | device.model | display 全字段 | calibration 全字段)`
  的稳定序列化（字段按字典序、浮点固定 3 位小数、缺省字段按 `null`）；`layout` 与 `result` **不参与**去重键。
  同一键 24 小时内重复提交返回 `duplicate=true`。这样「同机型同几何但圆心 / DPI / 旋转不同」算不同样本，
  而同一份几何反复重传仍被拦住。
- 限流：按客户端 IP 的进程内滑动窗口，样本 **6 次/小时**、反馈 **10 次/小时**；**IP 不落库**（只用于限流，进程内内存）。
- 服务端不返回任何长期标识，响应只有 `code` / `msg` / `sampleId` / `duplicate`。

## 2. 适配效果反馈 `POST /terminal/display/feedback`

```json
{
  "schemaVersion": 1,
  "feedbackId": "9b2d…",
  "sampleId": "6f1c…",
  "client": { "appVersionName": "26.12.24", "appVersionCode": 26122401, "flavor": "standard", "geometryVersion": 1 },
  "device": { "category": "watch", "brand": "HUAWEI", "model": "Watch GT 4", "sdkInt": 30 },
  "page": "player",
  "issues": ["clipped", "unclickable"],
  "rating": 2,
  "comment": "进度条两端被圆角吃掉"
}
```

- `feedbackId`：客户端随机 UUID，唯一键，重复提交 `duplicate=true`。
- `sampleId`：可选，关联的样本 ID（没有就省略）。
- `page`：枚举同 `result.pages` 元素。
- `issues`：元素取自 `clipped` / `unclickable` / `over_whitespace` / `misaligned` / `text_too_small` / `other`，≤6 个，去重。
- `rating`：0..5。`comment`：≤200 字符，可为空串；服务端入库前**必须**做控制字符清洗。

## 3. 设备预设 `GET /terminal/display/presets?brand=&model=`

**本阶段不开放下发**。固定返回：

```json
{ "code": 0, "msg": "", "schemaVersion": 1, "available": false, "presets": [] }
```

客户端必须容忍 `available=false` 与空数组，不得因为取不到预设而影响本地校准。
后续开放时的下发内容只能是**经审核的聚合配置**（见 §5），且客户端优先级固定为：
用户手动校准 > 用户已有明确配置 > 已验证云端预设 > 系统报告与自动识别 > 保守默认；
**禁止静默覆盖用户手动校准**。

## 4. 数据保留与访问控制

- 原始样本（含 `raw` JSON）保留 **180 天**，到期清理 `raw` 字段，结构化列保留用于统计。
- 反馈保留 **180 天** 后整行清理。
- 聚合后的设备配置（§5）长期保留。
- 管理端接口一律走现有 `_check_token` + 写接口 `_wants_json`；未审核样本不得出现在任何下发接口里。
- 后台展示需对 `brand/model` 做与现有控制台一致的脱敏口径。

## 5. 三类数据（后台必须分开）

| 类别 | 存储 | 谁能看 | 能否下发 |
| --- | --- | --- | --- |
| 原始用户贡献样本 | `display_sample`（`review='pending'`） | 管理端 | 否 |
| 聚合及审核后的设备配置 | `display_preset`（`status='draft'/'approved'/'revoked'`） | 管理端 | 仅 `approved` |
| 可纳入自动化测试的测试样本 | `display_sample`（`review='test'`）+ 导出文件 | 管理端 / 仓库 | 仅导出为脱敏 JSON |

同机型不同校准结果必须**聚合 + 异常值分析**（中位数 + MAD，偏离中位数超过 3 倍 MAD 的样本标为异常值并排除在聚合之外）。
**个人偏好（`layout` / `paddingPercents` / `result`）不得写入设备物理参数**；聚合只取 `display` 与 `calibration` 的几何列。

## 6. 测试样本导出格式（服务端导出 ≡ 仓库内 `app/src/test/resources/display-profiles/**.json`）

```json
{
  "profileVersion": 1,
  "name": "huawei-watch-gt4-466x466",
  "category": "watches",
  "source": "cloud-approved",
  "device": { "brand": "HUAWEI", "model": "Watch GT 4", "sdkInt": 30 },
  "display": {
    "physicalWidthPx": 466, "physicalHeightPx": 466,
    "densityDpi": 320, "fontScale": 1.0, "uiScale": 1.0,
    "rotation": 0, "systemReportsRound": true,
    "insets": { "left": 0, "top": 0, "right": 0, "bottom": 0 }
  },
  "calibration": { "shape": "circle", "bounds": { "left": 6, "top": 3, "right": 6, "bottom": 9 }, "radii": [0, 0, 0, 0] },
  "expect": { "notes": "真实设备审核样本" }
}
```

- `category`：`watches` / `phones` / `dictionary-pens` / `edge-cases`（与目录名一致）。
- `source`：`cloud-approved`（审核后的真实样本）/ `synthetic`（构造用例）/ `field-report`（真实反馈沉淀的回归用例）。
- 导出必须**脱敏**：只保留上列字段，不带 `sampleId`、`raw`、`result`、`layout`、IP。
- 测试必须能**离线**跑：仓库内样本是唯一输入，CI 不访问生产服务器。

## 7. 控件边界规则（Kotlin 测试与预览工具共用）

给定 `ScreenProfile`（宽高、形状、四边、四角）与控件在**屏幕坐标系**的纵向区间 `[yTop, yBottom]`：

1. 控件可用横向区间 = `profile.band(yTop, yBottom)` 的 `left` / `right`（相对整屏向内）。
2. **禁止重复计算**：一个控件只取一个来源——已按 band 适配的控件取 `band`，未适配的控件继续吃页面级 `safe()`，
   两者不得叠加。
3. 控件矩形必须整体落在 band 的横向区间与校准的纵向区间内，否则判为**越界**。
4. 必须可点/可读的控件：顶栏、底栏、列表首尾行、弹窗确认按钮、播放器控制栏、短视频按钮、回复操作栏。
5. 背景与视频画面允许铺满屏幕，不参与越界判定。
