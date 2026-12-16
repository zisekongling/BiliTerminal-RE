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

## 2. 打包与本地校验

在仓库根目录执行（仅需 Python 3.10+，无需安装 Android Studio）：

```powershell
# 打包并自动执行安全与协议校验
python tools/appearance/theme_pack.py pack my-theme-dir/ ocean.rebtheme

# 单独校验已有 .rebtheme 文件
python tools/appearance/theme_pack.py validate ocean.rebtheme

# 一键生成官方 9 套示例 .rebtheme 供参考（含金丝雀全覆盖诊断包与 Layout DSL v2 整页重画包）
python tools/appearance/build_examples.py
```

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
