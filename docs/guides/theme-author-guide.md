# RE:哔哩终端 `.rebtheme` 主题作者开发指南

> 面向主题作者（无需掌握 Android 开发）。完整协议细则见[`.rebtheme` 协议规范](../superpowers/specs/2026-12-16-rebtheme-schema.md)。

## 1. 5 分钟制作一个最小主题包

一个最小 `.rebtheme` 只需新建目录并放入两份 JSON：

### `manifest.json`

```json
{
  "schemaVersion": 1,
  "id": "org.example.ocean",
  "name": "深海",
  "author": "你的名字",
  "version": "1.0.0",
  "extends": "builtin.material3",
  "requires": ["colors.semantic"],
  "optional": [],
  "supportedScopes": ["global"]
}
```

### `theme.json`

只写你需要改动的差异项，其余角色自动从父主题继承：

```json
{
  "colors": {
    "primary": "#398BFF",
    "secondary": "#24C8D8"
  },
  "shapes": {
    "cardRadiusDp": "12dp",
    "cardStrokeDp": "1dp"
  }
}
```

## 2. 作者工具链（SDK）：初始化、校验、预览摘要、差异、打包与解包

官方独立 SDK 仓库是 [`zisekongling/REBiliTerminal_sdk_tool`](https://github.com/zisekongling/REBiliTerminal_sdk_tool)（面向本分支的 AI Agent 优先工具链，自带 `AGENTS.md`、Agent Skills、`--json`、可视化 Studio 与 ADB 调试桥）。截至 2026-12-16 19:31 的 SDK 快照对齐的是当时的宿主协议；本分支其后新增的 Layout DSL v2 整页重建、导出往返增强等能力尚未同步进该仓库，涉及这些特性时以下方收录在本仓的 `theme_pack.py` 为准。

本仓自带的能力集中在 `tools/appearance/theme_pack.py` 一个脚本里（仅需 Python 3.10+，零第三方依赖，无需安装 Android Studio），在仓库根目录执行：

```powershell
# 从零生成一个可通过校验的最小主题骨架（manifest.json + theme.json）
python tools/appearance/theme_pack.py init my-theme-dir --id org.example.ocean --name 深海 --author 你的名字

# 校验 .rebtheme 文件或主题源码目录（目录会按打包口径先在内存中校验）
python tools/appearance/theme_pack.py validate my-theme-dir
python tools/appearance/theme_pack.py validate ocean.rebtheme

# 查看主题摘要：清单字段、各分区条目数、页面/布局目标、素材大小与 SHA-256 前缀
python tools/appearance/theme_pack.py inspect ocean.rebtheme
python tools/appearance/theme_pack.py inspect my-theme-dir

# 比较两个主题（目录或包均可）的清单、theme.json 叶子差异、布局文件与素材；有差异时退出码为 1
python tools/appearance/theme_pack.py diff v1.rebtheme v2.rebtheme
python tools/appearance/theme_pack.py diff my-theme-dir ocean.rebtheme

# 打包并自动执行安全与协议校验（自校验失败会删除产物并返回非零退出码）
python tools/appearance/theme_pack.py pack my-theme-dir/ ocean.rebtheme

# 校验通过后把包安全解包回可编辑目录（目标非空时需加 --force）
python tools/appearance/theme_pack.py unpack ocean.rebtheme my-theme-dir

# 一键生成官方 9 套示例 .rebtheme 供参考（含金丝雀全覆盖诊断包与 Layout DSL v2 整页重画包）
python tools/appearance/build_examples.py
```

要点：

- 所有子命令输出 JSON（UTF-8）；`validate` / `inspect` 校验失败、`diff` 发现差异时退出码为 `1`，方便接入 CI 或提交前钩子。
- `init` 默认继承 `builtin.material3`，可用 `--extends` 换父主题，`--version` 指定版本；目标目录已有 `manifest.json` 或 `theme.json` 时需 `--force` 才会覆盖。
- `validate` 的数值范围与宿主 `ThemeValidator` 对齐：顶层暗色、`light` 亮色与 `pages.<id>` 页面级 tokens 都会检查颜色格式、圆角/描边、字号/行距，以及 `effects.backgroundScrimPercent`（0–100 整数）、`effects.glassEnabled`/`ambientGlowEnabled`（布尔或 `@inherit` 等语义值）、`effects.backgroundAsset` 路径。
- `unpack` 只在整包通过安全校验后才写盘，并逐条复核解包路径不会越出目标目录；解包目录与原始包再 `diff` 应为 `identical: true`，可放心作为「导出再导入」的本地往返验证。
- 应用内「导出」与本工具链的 `pack` 一致：会把该主题安装在宿主沙箱中的 `layouts/*.json` 与 `assets/{icons,backgrounds,fonts}/` 素材一并写回 `.rebtheme`，导出包可直接被另一台设备再次导入；SVG/JSON 额外做脱敏校验，未通过校验的文件不会进入导出包。
- 本地校验只是提交前快筛，最终以宿主的 `ThemeValidator` 与设备实际渲染为准。

### 在手表上试用

1. 进入「设置 → 界面与外观 → 主题 → 主题库」。要测试新包，点「导入主题包」选取 `.rebtheme`；已安装的包可从「选择主题」打开。
2. 选中后先显示本机解析的配色与卡片样式，**仅查看预览不会开始倒计时**。若主题声明了选项，可在这里调整；元数据、解析摘要、导出和卸载都在「详情与管理」。
3. 点「试用 15 秒」后返回主题库。「已保存」仍指上次确认的主题；点「应用此主题」才会保存这次选择。点「取消试用」、超时或在确认前重启，都会恢复已保存的主题。
4. 只想覆盖某个页面或组件时，使用「局部外观设置」，无需改全局主题。「安全恢复」始终单独保留。

## 3. 进阶能力速查

- **完整明暗双色**：在 `theme.json` 顶层写暗色，额外增加 `"light": { "colors": { ... } }` 声明亮色校正。
- **单页独立主题**：在 `theme.json` 中使用 `"pages": { "video.detail": { ... } }`，仅影响目标页面，不会污染全局或首页。
- **组件级混搭包**：在 `manifest.json` 声明 `"supportedScopes": ["component"]`，用户即可单独将你的卡片风格与其他主题混搭。
- **圆屏与小屏自适应**：使用 `"rules"` 按 `shape`（`round`/`square`/`rect`）、`maxWidthDp`、`minFontScale`、`lowPowerOnly` 编写差异覆盖。
- **主题专属设置**：使用 `"settings"` 声明开关、单选或滑动条，宿主自动生成手表端设置页并按主题 ID 隔离保存。
- **矢量 SVG 覆盖与卡片角标**：支持在 `assets/icons/*.svg` 中使用 `$primary` / `$secondary` / `$textPrimary` 动态变量，通过 `icons` 覆盖既有图标，或通过 `cardSvg` 给无 SVG 的卡片叠加 `ViewOverlay` 矢量装饰层。
- **Layout DSL v2 整页 & 整卡重建**：在 `manifest.json` 的 `requires` 声明 `"layout.dsl_v2"`，在 `theme.json` 添加 `"layouts"` 指向 `layouts/*.json`，即可用 `column` / `row` / `stack` / `grid` / `card` / `text` / `image` / `svg` / `button` / `spacer` / `slot` 与渐变色表达式 `gradient:tb:#HEX1->#HEX2` 推倒重画视频卡片（`item.video_card`）及全站绝大部分页面。页面查找按三级顺序回落：精确页面 ID（全站已登记 28 个核心页）→ `page.primary`（一级栏目页通用模板）/ `page.secondary`（二级详情/列表/子设置通用模板）→ `page.default`（全站兜底模板）；通用模板只需挂载 `page_body` 槽位即可无损覆盖 90+ 页面并自动同步动态标题 `page.title`，主题管理页/安全恢复页/全屏播放器/伪装页默认豁免防自锁，完整 10 份蓝图示范见 `09-dsl-redesign-cyber.rebtheme`。

## 4. 不可触碰的安全与边界红线

1. **禁止携带可执行代码**：包内出现 `.dex`、`.apk`、`.so`、`.js`、`.lua`、脚本或二进制可执行文件一律拒绝。
2. **禁止新增跨页入口或隐藏返回键**：在通用插件系统落地前，主题只能修饰和重排页面已有组件与操作。
3. **禁止泄露隐私与本机路径**：请勿在主题包中写入任何账号凭据、Cookie 或 `/storage/...`、`C:\Users\...` 路径。
4. **播放器与伪装页豁免**：播放器页面保持恒暗、伪装页保持独立主题，外部主题不会改写这两类页面。

私信输入区支持 [message.composer_v1](../superpowers/specs/message-composer-v1.md)：主题可声明会话内输入布局与工具顺序，不读取消息、草稿或收件人。

## 局部继承：只覆盖一个卡片、字体或方向留白

在原有 `manifest.extends` 里填父主题 ID，并在 `requires` 中加入 `theme.partial_v1`。
只改视频卡时，`theme.json` 可以只有 `layouts.item.video_card` 和本包自己的布局文件。
不必把父主题的其他布局、字体和图片塞进新包。老主题仍使用原来的继承方式。

- 从根到子，每层先取全局令牌，再取匹配的页面、区域、组件令牌；子包按字段覆盖。
  匹配的屏幕规则、用户设置、恒暗/隔离等宿主保护仍按原优先级处理。
- 例如 `spacing: {"paddingHPercent": 4, "paddingBottomPercent": 0}` 分别设置横向、底部。
  未填的上边沿用父包；范围 0–30%，已保存的用户边距（包括 0）、系统栏和圆屏安全区优先。
- 布局/图标按槽位替换**整份**声明，不把父子两份布局树拼在一起；同名文件各归本包。
  文字字体、背景、卡片装饰从胜出的声明方加载，布局中的 SVG 从声明该布局的主题加载。
  在自己的包里再次声明资源就必须携带该文件，不能用路径访问父包、用户文件或网络。
- 同层页面模板和重排用最近的非空值，隐藏项取并集，再由宿主过滤不可隐藏的操作。
  不共享设置存储，不开放任意脚本；这项能力不是多主题模块选择。
- 允许子包先安装，但缺父包不得试用。最多 8 条继承边，循环和超深更新被拒绝，保留旧包。
  父包卸载时失效试用/绑定撤销，回落可用主题；子包和它的设置仍在，重装父包后可重新选择。

## 按目标宿主版本预览

独立 SDK 的 `theme preview`、`theme studio` 可用合成状态比较宿主版本、页面和屏形。目标版本的[公开能力清单](../../app/src/test/resources/theme-preview/host-inventory.json)来自生产校验器与页面注册表，只含稳定 ID；不读取账户、消息、私有目录或已安装模块。

维护者修改公开契约后，用以下命令重新导出。若快照已过期，第一次单测会失败，但新清单仍会写入构建目录：

```bash
REBILI_EXPORT_PREVIEW_INVENTORY=1 ./gradlew :app:testStandardDebugUnitTest --tests '*AuthorPreviewInventoryTest' --rerun-tasks
```

检查并将 `app/build/outputs/theme-preview/host-inventory.json` 同步到本仓库的 `app/src/test/resources/theme-preview/` 和 SDK 的 `src/rebili_sdk/`，再跑两边测试。注册的页面作用域与可替代布局挂载点分开列出；不表示整页可执行代码或替换所有原生控件。可选列表/外框能力只对公开页面与虚构扩展样例用生产导入器验证，缺提供方时保留原生界面。
