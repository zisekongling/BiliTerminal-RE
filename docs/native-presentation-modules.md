# 原生界面模块：兼容与验收

`theme.json.nativeModules` 可在不替换宿主数据和权限判断的前提下，配置播放器、主菜单、角滑面板、私信及普通弹层。参见[配套独立 SDK](https://github.com/zisekongling/REBiliTerminal_sdk_tool) 中的 `docs/native-presentation-modules.md`、`schemas/native-modules.schema.json` 和 `examples/30-orbit-dial`、`examples/31-station-reader`。

- 模块 ID 同时为能力键：`player.controls_v2`、`menu.wheel_v2`、`navigation.quick_panel_v1`、`message.presentation_v2`。一项只能在 manifest 的 requires 或 optional 中声明一次。
- 原版行为（长按播放打开睡眠定时、双极轮盘翻页）与草图增强（变速转动调进度）由主题显式选择；不是两个同时绑定的长按事件。终端的返回、原生锁定、进度条的触摸坐标不变。
- 子主题按模块继承；覆盖某个模块会完整替换该模块。用户的“原生”选择、隔离页与无障碍可读性保护优先。快面板必须使用声明它的包内开关，默认关闭，不能绑定宿主全局偏好。包无法读取消息、凭据或设备状态；借用图片只支持随包资源或固定的公开装饰别名。
- 标有 `assets.host_glyphs_v1` 的带文字按钮可以借用 `back/play/pause/clock/sleep` 装饰；不支持任意资源路径。菜单条目单独沿用 `showIcons`。
- `AuthorPreviewInventoryTest` 从公开宿主生成能力/挂载点清单，包含真实四态及只读锁定态。`NativeModuleContractTest` 可直接读取 SDK 构建的两个包进行导入、导出重装和原生回退。运行 SDK 的 `tools/check_native_host.py` 触发跨仓检查。
