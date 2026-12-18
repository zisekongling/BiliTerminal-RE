# 圆屏舒适度与静态效果（watch.comfort_v1）

主题可建议给圆屏留出更多边距、采用高对比或减少动效；不能要求忽略系统无障碍偏好，也不能拿到原始电量、访问服务列表或修改系统设置。

## 作者协议

在 `manifest.json` 的 `optional` 或 `requires` 声明 `"watch.comfort_v1"`。兼容旧终端时选 `optional`：旧宿主不认识时会警告并忽略这块；选 `requires` 时旧宿主必须拒绝，不会假装支持。然后在 `theme.json` 写入：

```json
{
  "watchComfort": {
    "roundInsetDp": 12,
    "highContrast": false,
    "reduceMotion": false
  }
}
```

三个键均可省略；默认分别为 0、false、false。数值必须是 0 至 24 的整数，开关必须是真正的 JSON 布尔值。未知键、越界和未声明能力都报错。布局、图标和其他设置仍用各自既有协议；子主题未声明本块时继承最近父主题的整块建议。

## 哪些界面会变

- **留白**：只有识别为圆形且用户开启圆屏适配时才采用。留白按逻辑密度换算，最多占短边的 1/8。支持主题布局的普通页面和点播自定义 HUD 各边取“用户边距与建议值两者中的较大值”，不叠加；视频画面、系统栏、必留返回入口不动。
- **大字**：字号倍率以系统与本页字号中的较大者为准。从 1.30 起，主题 DSL 标签和按钮文字不小于 12sp，作者仍能布局；从 1.60 起，或已开启触摸探索时，使用原生布局和操作入口，不用主题替换图标和字体。不修改用户偏好的系统字号。
- **高对比**：用户提高系统对比度（公开接口为 Android 14+），或本块显式要求时，宿主接管语义色。暗色为白字黑底、亮色相反；播放器仍恒暗。自定义布局、图标、主题字体和背景图停止覆盖。老系统不读取隐藏接口，作者仍可选用高对比。语义色的对比度不等同于对所有第三方画面、视频帧或系统弹窗承诺的测量值。
- **静态效果**：开启系统省电或应用内省电、宿主判定低性能、系统动画时长为零、已知电量不高于 15% 且未接电、未充电，或包内请求 `reduceMotion`，都能关闭玻璃、氛围光、卡片 SVG 装饰、插件页面的内容淡入和圆屏列表缩放淡出；不会关闭播放、拖动、按压反馈或改变系统动画开关。宿主复用既有电量广播，不轮询；未知电量不触发。策略随接下来创建或重新生成的界面生效，不为切档中断当前视频。

这是宿主的最终保护层，优先于主题规则、用户自定义色或主题开关；`false` 只表示作者不额外要求，不是强制关掉设备保护。隔离页和恢复/原生入口不交由此协议布局。纯内置主题仍走原来的渲染路径。

## 怎样自查

以 SDK 的 `examples/06-adaptive-round-compact` 为例：

```sh
rebili-sdk theme build examples/06-adaptive-round-compact watch.rebtheme
rebili-sdk theme inspect watch.rebtheme --screen round_large_text --json
rebili-sdk theme inspect watch.rebtheme --screen round_reader --json
rebili-sdk theme inspect watch.rebtheme --screen round_low_battery --json
```

第一档在 `resolved.watchComfort` 中应是 `largeText: true`、`nativeLayout: false`，第二档是 `nativeLayout: true`，第三档是 `staticEffects: true`。另有 `round_extra_large_text`、`round_high_contrast`、`round_reduced_motion` 和普通 `rect_378x496`。SDK 检查的是契约解析结果，不是设备截图；最后请在圆表和矩形设备上核对设置页文字、菜单条目、HUD 原生退出入口和实际系统手势。
