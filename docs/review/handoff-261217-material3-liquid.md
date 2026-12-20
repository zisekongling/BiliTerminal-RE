# 手表端 M3、液态玻璃与莫奈取色交接

> 接续进度（2026-12-17）：下方 1–6 步已全部落地并合入 `main`，配色统一 / 莫奈取色 / 玻璃绘制 / 控件与播放器复核见 `docs/review/fix-progress.md` §1 的 26.12.17 条目；仅剩「人工验收」表的 L2 真机项待做（`docs/review/l2-pending.md` §FH）。

2026-12-17，开发已暂停。分支 `experiment/material3-strict`，上一版通过构建的提交为 `ec972317`。本次提交保存进行中的代码和验证记录。接手时可用 `git diff --stat ec972317..HEAD` 查看这一轮的文件范围。

## 已确认的目标

| 项目 | 目标 | 暂停时的实现 |
| --- | --- | --- |
| 界面风格 | Material 3、严格 M3、能量、经典四档。手表优先，保留伪装页的仿系统外观 | `UiStyle.LIQUID` 仍是第五档，`isStrict()` 同时命中严格档和液态档 |
| 液态玻璃 | 各风格都能独立开关，沿用各自的控件形状，支持背景图与弥散光晕 | 目前从「设置 → 界面与外观 → 主题 → 界面风格 → 液态玻璃」进入。已有「玻璃质感」开关控制旧半透明效果 |
| 严格 M3 配色 | 使用现有七套主题，优先验收经典终端的黑底、暖白文字与粉色强调色 | 自绘用 `ColorScheme.WearStrict`，XML 用 `strict_*`，多处仍为固定紫色 |
| 莫奈取色 | 另设开关。Android 12 及以上优先用系统动态色，关闭、旧系统或取色失败时使用已选主题 | 设置、动态色和回退逻辑待实现 |
| 组件 | 严格 M3 使用 M3 按钮、开关、滑块。开启玻璃后继续跟随所选风格。字号随屏宽和用户倍率变化 | 已有控件改动，需核实绑定、颜色与测量。窄屏、200dp 起和 300dp 起的正文分别为 12、14、16sp |

## 代码位置与接续顺序

以下 Kotlin 文件相对 `app/src/main/java/com/RobinNotBad/BiliClient/`，资源相对 `app/src/main/res/`。

1. **先拆分风格与效果。** 在 `util/SettingsKeys.kt`、`activity/settings/AppearanceTree.kt`、`SettingGroupActivity.kt`、`ui/appearance/AppearanceManager.kt` 和 `values/strings.xml` 接入两个独立开关。切换效果时保留风格、配色和字号。考虑已保存 `ui_style=liquid_glass` 的实验数据，可迁移为严格 M3 加液态开关。旧玻璃预设的并存规则需明确。
2. **统一设置搜索和实际页面。** 目前分组页调用 `visibleNodesOf`，`SettingsIndex.kt` 调用 `nodesOf`，可能搜到隐藏项。两处都从 `AppearanceTree.nodesOf` 取节点，再共用可见性判断。核对 `SettingsIndexCoverageTest.kt` 的搜索和高亮约束。
3. **统一颜色来源。** 检查 `UiStyle.applyTo`、`ColorScheme.darkColors`、`getCurrentTheme`、`GlassStyle.applyTo` 与 `themes_ui_style_strict.xml`。复用 `themes.xml` 和 `colors_wear_m3.xml` 的主题角色，覆盖菜单、设置、播放器和自绘控件。切换主题、莫奈或系统动态色后清理缓存并刷新页面。现有测试中固定紫色和第五档的断言要随目标调整。
4. **检查玻璃绘制。** `LiquidGlass.kt` 采样应用窗口的背景图或内置渐变与光晕，按可见控件位置绘制。长边上限 400px。API 33 起硬件加速且未开启省电时尝试 `raw/liquid_lens.agsl`，其它情况使用 Canvas 局部放大。将 `AgslLens` 的 API 注解从 31 对齐运行时判断的 33。检查亮色对比度、嵌套卡片、滚动裁剪和省电切换。调试日志标签为 `LiquidGlass`。参考实现为 FlClash `3a209900` 引用的 Flutter 库 `prism_ui` 0.1.3，子模块提交 `cae9a435`。
5. **复核控件。** `WearShapes.toggle` 为两态预留 40×26dp，轨道内缩后目标为 36×22dp，开启圆点直径 26dp，上下各突出 2dp。确认关闭时灰色外框尺寸稳定，开关复用后选中态正确。`AppearanceApplier.applyStrict` 目前会统一重写按钮，检查次要按钮、多行文本和动态添加的行。检查 `reBiliActionButtonStyle`、`reBiliTextButtonStyle` 是否被布局实际引用。
6. **复核播放器。** `player/PlayerSlider.kt`、`PlayerControlBar.kt` 和 `activity/player/PlayerActivity.kt` 已接入视频、音量、倍速滑块。检查 API 21 起 `splitTrack` 对自绘抓手的裁剪、横竖屏切换跨过 220dp 后的高度与字幕位置，以及音频圆屏、方屏进度条。保留高能波形、缓冲与拖动行为。

## 验证与复现

- **上一版** `ec972317` 的普通版和共存版 Debug、Release 构建通过，两套 JVM 单测各 4,356 项通过。API 35 上验证过严格档切换和恢复。此前生成的共存版 APK 对应该提交。
- **本轮** 隔离副本曾完成 Debug 构建，普通版 4,356 项中有 1 项失败，位置为 `SettingsIndexCoverageTest.kt:83`。该副本仍调用 `visibleNodesOf(group.id)`，当前提交已改回 `nodesOf(group.id)`。按差异文件复制漏掉了回到基线的文件。当前快照的完整构建、两套单测、设备验证均待完成。
- **接手续测** 从本次提交新建干净工作树，核对提交和源码，按 `docs/agents/build.md` 检查内存和并发构建，使用 JDK 17 串行执行下列命令。

```powershell
./gradlew.bat :app:assembleDebug :app:testStandardDebugUnitTest :app:testCoexistDebugUnitTest
./gradlew.bat :app:assembleRelease
```

## 人工验收

使用续作提交生成的共存版 Debug 包，记录提交号、系统版本和屏幕尺寸。外观项可免登录，播放项需可播放的视频。下列项目均需人眼或手感判断。

| 操作 | 预期 | 验收边界 | 预计 |
| --- | --- | --- | --- |
| 在窄屏、圆屏切换风格和玻璃，滚动菜单和设置列表 | 玻璃跟随控件，文字清晰，按钮形状随风格 | 兼容路径使用局部放大 | 2 分钟 |
| 选择经典终端，切换莫奈，再切回原配色 | 按钮、文字、弹窗和播放控件颜色同步，关闭后恢复 | 旧系统使用所选主题 | 1 分钟 |
| 连续开关同一设置，滚出屏幕后再滚回 | 开启圆点突出且边界清晰，关闭时灰色外框稳定 | 圆点本身随状态变大或变小 | 1 分钟 |
| 在长短视频中拖动进度，调音量和倍速并旋转屏幕 | 抓手全程可见，字幕避开底栏，松手响应准确 | 窄屏底栏可横滑 | 2 分钟 |
