# 圆屏右角快捷手势

`navigation.corner_shortcuts_v1` 是一个**本机导航**能力。插件作者选用宿主支持的目标，用户为右上、右下角分别选定功能；主题不能接收原始触摸、登录状态、页面数据或事件回调。

在 `manifest.json` 的 `requires` 中声明 `navigation.corner_shortcuts_v1`。在 `theme.json` 中引用现有的主题专属设置：

```json
"cornerShortcuts": {
  "upperRight": "top",
  "lowerRight": "bottom",
  "distanceDp": "distance"
}
```

- 至少提供一个角落；两个角落不能绑定同一项。各项为独立的 `single_choice`，无 `bindTarget`，默认 `@shortcut/off`，选项必须含「关闭」及至少一个可用动作。
- 可选动作：`@shortcut/menu`、`@shortcut/favorites`、`@shortcut/watch_later`、`@shortcut/history`。后三项仅在登录时可用，重复打开当前目的页不触发。菜单沿用现有导航与原生回退。
- `distanceDp` 是可选的独立 `slider` 设置，不指定时用 32 dp；支持 20–64 dp 内的区间。数值**越大越不敏感**。未修改的两角均为「关闭」，导入、预览、启用插件不会自行打开手势。
- 在圆屏（或已手动开启圆屏适配的方屏）推荐、热门、必刷、排行、直播推荐、热搜、关注、时间线、历史、稍后再看、收藏和缓存列表可用。未登记页、播放器/短视频、设置、登录、私信与伪装页不接入。设置从该页实际生效的主题读取，不从父主题隐式继承。
- 从表盘约 1:30 或 4:30 的边缘向圆心斜划，**松手**才打开。点击、普通横/纵滚动、长按、多指、触摸探索、编辑/拖动控件保持原生。不会覆盖系统保留手势区域，标准顶栏和菜单仍然可用。

## 联调

1. 用 SDK 打包独立示例 `examples/12-corner-shortcuts`，导入宿主并应用；先确认不改任何设置时两角均无反应。
2. 在示例的主题专属设置中选右上「打开菜单」、右下「打开收藏夹」；在圆屏推荐列表上分别从对应弧向内划。未登录时后一个动作不触发。
3. 把触发距离从 20 调到 64 dp，以相同短距离斜划，后者不应导航。过阈值后退回起点再松手、多指或失焦都不应导航。
4. 检查角落内的单击、长按、竖滚、输入和按钮；开启触摸探索后用标准菜单。再检查方屏默认模式、设置、播放器和私信页，手势均不接管。

## 右角弧形快捷面板

`navigation.quick_panel_v1` 独立于上述单目标手势，也不是轮盘主菜单。可将它列入清单的 `optional`（旧宿主没有面板，其他功能照常可用）或 `requires`（缺少能力时拒绝导入）。示例 `theme.json` 片段：

```json
{
  "settings": [
    { "id": "openArc", "type": "switch", "title": "启用角滑面板", "default": false }
  ],
  "nativeModules": {
    "navigation.quick_panel_v1": {
      "enabledSetting": "openArc",
      "corner": "both",
      "actions": ["@shortcut/menu", "@shortcut/watch_later", "@shortcut/history"],
      "distanceDp": 32,
      "safeInsetDp": 6,
      "slotStepDeg": 18,
      "labels": true,
      "labelSizeSp": 12,
      "edgeFade": true,
      "crownScroll": false
    }
  }
}
```

- 只有 `enabledSetting` 必填：它是**声明模块的主题包**的独立开关，不设 `bindTarget`，默认必须关。升级、导入、预览、子包的同名设置都不能代用户开启。
- `corner` 可选 `upperRight`（默认）、`lowerRight` 或 `both`。旧单目标手势在同一角已开启时优先；两角可以一个直接导航、一个弹面板。起手距离默认 32 dp（20–64）；同一包声明了合法的旧 `cornerShortcuts.distanceDp` 用户滑块时复用该值。
- `actions` 顺序就是面板内顺序；默认是菜单、收藏夹、稍后再看、历史，不能重复或声明其他目标。宿主过滤未登录不可用项和当前页；点项时重新核对，不会因列表变动跳错。
- `safeInsetDp` 为额外内缩（默认 6，范围 0–24），叠加宿主安全区；`slotStepDeg` 为弧槽间距角（默认 18，范围 14–30）。圆屏按弦长只展示完整触摸区域；方屏保留真实右角。槽位放不下时不接管。默认显示原生名称（`labelSizeSp` 默认 12，10–20 sp）和边缘渐隐。
- 在槽内竖滑浏览，松手不执行；点击才导航。只有点在槽位或窄连接段才接管触摸；点外部收起并将手势完整交还页面。向右划槽或返回仅收起。失焦、多指、中断或遮挡不导航。
- `crownScroll` 还要求用户启用宿主主题硬件输入，且面板已打开。不开系统手势排除区，不接管音量/电源键。触摸探索、高对比度或 ≥1.6 倍大字体时保留原生入口；旧版普通角滑继续按自己的适用条件工作。
