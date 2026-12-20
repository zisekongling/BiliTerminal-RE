# 播放器原生交互模块 `player.controls_v2`

这个可选模块调整宿主已经挂载的播放器 HUD，不替换解码器、进度条或视频触控层。
先提供有效的 `player.hud` 布局或一套完整的 `player.controls.{normal,more,locked,fullscreen}` 布局。
在 `manifest.json` 的 `optional` 中声明 `player.controls_v2`（没有这项就不能使用时才放入 `requires`）。

## 声明示例

以下是 `theme.json` 的片段。键名是自己在布局里写的节点 `id`，不是宿主的资源名。

```json
{
  "nativeModules": {
    "player.controls_v2": {
      "buttonAngles": {"back": -52, "shortcut_a": 52, "more": 128, "play": 180},
      "radiusPermille": 771,
      "moreArc": {"id": "actions", "slotAngles": [78.5, 101.5]},
      "playHold": "sleep_timer"
    }
  }
}
```

- 在 `radial` 容器里，角度从正上方起顺时针计量，单位为度。未指定的子节点保持既有均分规则。
  `radiusPermille` 是相对于短边半径的千分比（100–900），不是设备像素；
  宿主会根据控件实测大小避免出界。不提供半径时仍使用布局的 `radiusFraction`。
- `moreArc` 只绑定 `more` 画面中指定 `id` 的 `radial`。每个直接子节点是绑定已有
  `@player/…` 白名单动作的普通 `button`。按布局顺序填入 2–8 个角槽，超出可见数时上下拖动，
  或用读屏滚动、方向键和 PageUp/PageDown 移动窗口。移出窗口的控件不可见、不可点击。
  固定返回与播放键放在另一容器；带独立手势的按钮也保留在非滚动容器。
- `buttonAngles` 最多 24 项，角度为 -360 到 360 的有限数；标识符最长 40 个字符，
  以小写字母开头，只含小写字母、数字和下划线。弧槽必须严格递增，圆周上任意两槽至少间隔 10 度。
  如果非均匀位置无法容纳实际控件尺寸，优先退回原布局；原布局也无法避免重叠时恢复原生控制。
- 仍可用 v1 的 `actionSetting`、`visibleSetting`、`orderSetting` 单独配置快捷键。
  `playHold` 只对绑定固定 `@player/toggle` 的播放按钮生效；把某个独立快捷键设为播放不会改变它的长按含义。
  锁定画面仍不可操作。宿主为「原生控件」保留独立顶部区域，轨道和弧槽在剩余的安全区域内布局。
  顶部角度 0° 仍可放锁定键，不与返回原生入口共享触摸区域；空间太小则保留原生控件。

## 长按与转盘

三种策略互斥：`inherit`（默认，沿用节点原有的行为）、`sleep_timer`（只打开宿主的定时菜单，
不替用户设时间）、`velocity_seek`（按住后转动预览，松开最多提交一次）。比如只把上例长按策略改为：

```json
{
  "playHold": "velocity_seek",
  "dial": {
    "slowSecondsPerTurn": 60, "fastSecondsPerTurn": 360,
    "slowDegPerSec": 60, "fastDegPerSec": 360
  }
}
```

这是模块对象内部的片段。默认低速转 30° 约移动 5 秒，高速转同样角度约移动 30 秒。
宿主只对本段角位移增加进度，提速不会重算之前的预览。经过圆心或角度断点时重新锚定；
取消、上锁、退到后台或中途切换内容不会把旧预览提交为新进度。读屏可直接使用播放键上的向前/向后步进动作。
`dial` 仅配 `velocity_seek`：两个慢速数值分别允许 5–300，两个快速数值分别允许 10–1800；
快速每圈秒数不得小于慢速，每秒角度阈值必须严格递增。未知字段或类型错误会在导入时拒绝。

## 参考和验收边界

[参考实现的播放器](https://github.com/qqcumber100/Re-BiliTerminal/blob/ae293c7993dc6b2da025e0d4a111dec028fb95aa/app/src/main/java/com/RobinNotBad/BiliClient/activity/player/QookieHudView.java)
使用右方为 0° 的角度，换算为本协议要加 90°。参考 Java 的长按是定时器；
速度转盘是[草图](https://github.com/qqcumber100/-UI-/tree/b8742cc4f547808a1a0dfab46757611448b11028)的可选增强，两者不是同一操作。
仓库的 JVM 金样例校验八个按钮落点、弧槽和转盘；设备用例
`PlayerControlsV2JourneyTest` 从真实主题包和本地测试短片进入播放器，以屏幕坐标触发原生定时菜单、翻槽及全屏。
视觉和触摸使用同一个 Android 子 View 的 bounds。参考版的缓冲槽淡入、惯性与手表实际触感并未宣称逐像素或一比一复刻。
