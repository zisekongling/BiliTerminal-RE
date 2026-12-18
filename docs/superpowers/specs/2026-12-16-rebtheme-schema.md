# `.rebtheme` 主题包协议规范（Schema v1）

> 状态：P2 定稿草案（2026-12-16）。配套[外观系统重构路线图](2026-12-15-appearance-roadmap.md)与[主题插件系统设计](2026-12-16-theme-plugins.md)。
> 内置主题与第三方主题共用本协议、设计令牌、作用域模型与校验规则。

## 1. 容器结构与最小包

`.rebtheme` 为标准 ZIP 容器（UTF-8 编码，不含可执行代码）。最小有效主题仅需根目录下的 `manifest.json` 与 `theme.json`：

```text
example.rebtheme (ZIP)
├── manifest.json          # 必填：身份、版本、继承、能力声明与作用域
├── theme.json             # 必填：核心令牌、屏幕规则、局部覆盖与专属设置
├── colors/                # 可选：按明暗拆分色板（dark.json / light.json）
├── components/            # 可选：按组件拆分定义（card.json / button.json 等）
├── pages/                 # 可选：按稳定 pageId 拆分的单页覆盖
├── layouts/               # 可选：宿主已登记布局模板的参数配置
├── animations/            # 可选：宿主已登记动效的参数配置
├── assets/
│   ├── icons/             # 可选：静态矢量/位图资源（受像素与体积上限约束）
│   ├── fonts/             # 可选：显式授权并随包分发的字体文件
│   └── backgrounds/       # 可选：静态背景资源
└── preview/               # 可选：预览缩略图
```

**合并冲突规则**：同一层级内不同文件对同一语义路径重复赋值必须报错，禁止依赖 ZIP 条目顺序决定覆盖结果。

## 2. `manifest.json` 字段规范

| 字段 | 类型 | 必填 | 说明与约束 |
| --- | --- | --- | --- |
| `schemaVersion` | Int | 是 | 当前仅支持 `1`；收到更高版本宿主拒绝启用并回退 |
| `id` | String | 是 | 命名空间稳定 ID，匹配 `^[a-z0-9]+(\.[a-z0-9_-]+)+$`（如 `org.example.ocean`）；内置保留前缀 `builtin.` |
| `name` | String | 是 | 显示名称（1–40 字符） |
| `author` | String | 是 | 作者名（1–40 字符） |
| `version` | String | 是 | 语义版本（如 `1.0.0`） |
| `minHostVersion` | String | 否 | 最低宿主版本（如 `26.12.14`） |
| `extends` | String | 否 | 父主题 ID（默认 `builtin.material3`）；禁止循环继承，最大继承深度 8 |
| `requires` | String[] | 否 | 必需宿主能力列表；存在未知能力时拒绝启用 |
| `optional` | String[] | 否 | 可选宿主能力列表；未知能力记录降级并静态回退 |
| `supportedScopes` | String[] | 否 | 声明覆盖的作用域：`global` / `module` / `page` / `region` / `component` |

## 3. 值语义与覆盖优先级

### 3.1 六种显式值语义

严禁用 `null` 或 `0` 混淆语义。JSON 中支持以下表达：

- 省略字段 → `unspecified`（未指定，不参与覆盖）
- `"@inherit"` → `inherit`（显式继承父级或外层作用域）
- `"@follow"` → `follow_theme`（跟随当前基础主题）
- `"@off"` → `explicit_off`（显式关闭效果，优先级高于继承的开启状态）
- `0` / `"0dp"` → `explicit_zero`（显式零值，如 0dp 圆角或 0dp 描边）
- 具体值 → `explicit`（如 `"#398BFF"`、`"12dp"`、`14`）
- `"@reset"` → `reset_to_default`（仅用户覆盖层使用：撤回覆盖并恢复下层生效值）

### 3.2 合并顺序（从低到高）

1. 宿主基础默认值（`HOST_DEFAULT`）
2. 父主题（`PARENT_THEME`，按继承链由根到叶）
3. 当前主题（`CURRENT_THEME`）
4. 独立混搭组件包（`COMPONENT_MIXIN`，仅作用于声明的组件与依赖）
5. 屏幕适配规则（`SCREEN_RULE`，按 `rules` 声明顺序，基于有效窗口 dp，严禁用物理 PPI 推导逻辑 DPI）
6. 用户显式设置（`USER_OVERRIDE`）
7. 宿主强制安全约束（`HOST_GUARD`：播放器恒暗、伪装页独立、必留返回入口、低功耗静态降级）

同一来源层内按五级作用域从粗到细解析：`global` → `module` → `page` → `region` → `component`。

## 4. `theme.json` 核心结构与范围校验

- **`colors`**：语义色角色（`primary`、`primaryDark`、`primaryLight`、`secondary`、`surface`、`surfaceContainerHigh`、`surfaceContainerHighest`、`card`、`background`、`textPrimary`、`textSecondary`、`textTertiary`、`onPrimary`、`onSurface`、`error`、`warning`、`success`、`outlineVariant`、`link` 等）；可只提供 `primary`/`secondary`，其余从父主题继承。值格式须为 `#RRGGBB` 或 `#AARRGGBB`。
- **`typography`**：字号 `8..32sp`（`pageTitleSp`、`cardTitleSp`、`bodySp`、`captionSp`）、行距倍率 `0.7..2.0`（`lineSpacingMultiplier`）。
- **`shapes`**：圆角 `0..999dp`（`cardRadiusDp`、`buttonRadiusDp`、`dialogRadiusDp`）、描边 `0..8dp`（`cardStrokeDp`）。
- **`spacing`**：边距百分比 `0..30`、内间距 `0..32dp`。
- **`effects`**：`glassEnabled`、`glassPreset`（`balanced`/`steady`/`crystal`）、`ambientGlowEnabled`、`ambientGlowSource`、`backgroundScrimPercent`（`0..100`）、`cardElevationDp`（`0..12dp`，导入时兼容旧写法 `elevationDp`）。
- **`components`**：组件级样式覆盖（如 `card`、`button`、`switch`、`dialog`、`videoCard`、`segmentedBar`），支持 `$color.*` 与 `$setting.*` 引用（`$setting.*` 仅解析本主题命名空间内的设置）。
- **`pages`**：按稳定 `pageId`（由 `PageRegistry` 登记）声明局部令牌、模板名与允许重排/隐藏的非必要组件。**禁止跨页引用其他页面的操作（`ActionRegistry` 拦截），禁止隐藏返回入口与关键操作。**
- **`settings`**：声明主题专属设置（`switch` / `single_choice` / `slider` / `number` / `color` / `image` / `font` / `section`），含 `id`、`title`、`type`、`default`、合法范围（`min`/`max`/`options`）。按主题 ID 隔离持久化，禁止绑定或写入应用全局键。
- **`rules`**：按 `shape`（`round`/`square`/`rect`）、`maxWidthDp`/`minWidthDp`、`minFontScale`、`maxApiLevel`、`lowPowerOnly` 触发局部覆盖。
- **`icons` 与 `cardSvg`**：支持在 `assets/icons/` 下放置 `.svg` / `.png` / `.webp`（`.svg` 禁用 `<script>` / `<!DOCTYPE>` / `<!ENTITY>` / `<foreignObject>`，支持 `$primary` / `$secondary` / `$textPrimary` 动态着色），用于覆盖既有图标或经 `ViewOverlay` 叠加到任意卡片。
- **`layouts`（Layout DSL v2，对应能力 `"layout.dsl_v2"`）**：按目标 ID（视频卡片 `item.video_card` / `.grid` / `.list`、28 个显式登记的核心页面 ID，以及全站三级通配模板 `page.primary` / `page.secondary` / `page.default`）映射到 `layouts/*.json` 纯数据节点树。节点白名单为 `column` / `row` / `stack` / `grid` / `card` / `text` / `image` / `svg` / `button` / `spacer` / `slot`，限制单文件 ≤ 256 KiB、最大深度 ≤ 12、总节点 ≤ 80，动作白名单仅限 `@action/back`、`@action/open_*`、`@action/refresh`；页面可采用专属槽位（`feed_list` / `menu_items` / `cache_list` / `search_bar` + `search_body`）或通用主体槽位 `page_body`（自动隐藏原 `R.id.top` 并保持全部内部约束与动态标题同步），缺槽或异常时自动无损回退原版 XML，主题管理/专属设置/全屏播放器/验证码登录/伪装隔离页不走通用整页替换。圆屏点播另有受保护的 [播放器 HUD 与通用环形节点协议](player-hud-v1.md)。

## 5. 安全红线与拒绝条件

1. **禁止可执行内容**：ZIP 内出现 `.dex`、`.apk`、`.so`、`.jar`、`.class`、`.js`、`.lua`、`.sh`、`.bat`、`.py`、`.exe` 等扩展名一律拒绝安装。
2. **ZIP 防护**：
   - 拒绝绝对路径、反斜杠路径、`..` 路径穿越与重复路径条目；
   - 条目数上限 `256`，单文件解压上限 `4 MiB`，总解压上限 `16 MiB`，压缩比上限 `50×`；
   - JSON 最大嵌套深度 `16`，图片解码像素上限 `2048×2048`。
3. **导出脱敏**：导出主题包时不得携带账号凭据（`SESSDATA`、`bili_jct`、`DedeUserID`、Cookie/Token）、本机绝对路径（`/storage/`、`/sdcard/`、`/data/user/`、`C:\`）、私人背景图原图或未授权本机字体。应用内导出（`AppThemeStore.exportPackage`）只从该主题沙箱的 `layouts/` 与 `assets/{icons,backgrounds,fonts}/` 收集已安装文件，随包写回并在写入前重走路径、类型与 SVG/JSON 脱敏校验，保证导出包可再次导入。
4. **回退与恢复**：安装包校验失败保留旧配置；试用阶段持久化上一可用版本并启用超时自动回退；独立内置安全恢复页不读取任何外部主题资源。
