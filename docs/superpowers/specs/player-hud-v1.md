# 通用圆屏控件与播放器 HUD v1

主题能定义整个点播控制层，不是给固定按钮换色。视频面、字幕、加载/锁屏/权限界面和媒体生命周期始终由终端持有。协议为有界 JSON，不能写脚本、网络请求、Android 类名或者 Intent。SDK 的两个独立示例分别用轨道布局、文本行布局实现相同操作；都不需要改终端或包含设计稿。

1. 在 manifest.json 的 requires 中写入 `layout.dsl_v2`、`player.hud_v1`。老宿主会拒绝这个新的必需能力，不会半启用播放器。
2. 在 theme.json 中声明 `"layouts": {"player.hud":"layouts/watch.json"}`。文件根声明 `{"dslVersion":2,"target":"player.hud","root":{…}}`。
3. 普通 `stack`、`row`、`column`、`radial`、`text`、`button` 组合成树。两种面板状态都必须有不可配置隐藏的固定返回与播放动作。私有媒体数据、任意动作、可执行资源、移动宿主 View 的 `slot` 都不受支持。
4. 用户导入并应用后进入圆屏普通点播或本地视频。API 23+ 以系统屏形为准；19–22 无圆屏 API，仅在方形窗口且用户开启圆屏适配时启用。非圆、直播、纯音频文件、缺资源或不兼容均用原生控件。必要时点顶部「原生控件」，或系统返回（先关闭更多，再切回原生）。这次播放内不再接管；锁定期间由宿主解锁。

## 节点与参数

| 字段 | 说明 |
| --- | --- |
| `radial` | 普通页面、菜单、播放器共用容器。用 `width` / `height` 给出空间；`startDeg` 起点，`sweepDeg` 有符号扫角（均 −360..360），`radiusFraction` 半径 0..1。顶部为 0°，顺时针递增。圆周等距不重复终点，弧段包含两端；隐藏项不占角度。 |
| `seek` | 仅 HUD：原生可访问进度条，拖动更新预览，松手提交，取消不提交；另可提供快进/快退按钮。无时长或未就绪时禁用。 |
| `action` | 白名单 `@player/` 后接 `toggle`, `back`, `seek_back`, `seek_forward`, `more`, `lock`, `quality`, `danmaku`, `speed`, `volume_up`, `volume_down`, `loop`。业务不可用时禁用；倍速/清晰度/锁定沿用原生流程。 |
| `bind` | `text` 或纯文本 `button` 上的 `player.elapsed`, `duration`, `remaining`, `playLabel`, `clock`, `battery`, `title`, `actionLabel`（每项都带 `player.` 前缀）。不输出媒体 URL、账号、凭据、用户消息。 |
| `visibleWhen` | `expanded` / `collapsed`，响应 `@player/more`；不填则始终显示。 |
| `actionSetting` | 引用主题私有 `single_choice` 设置，所有选项必须是白名单动作。两个快捷键用不同键即可独立绑定；配 `bind: player.actionLabel` 以中文动作名显示。 |
| `visibleSetting`、`orderSetting` | 引用本主题 `switch` 与 `number/slider`；排序仅及同一父容器，数值小在前，同值保持声明顺序。两套面板使用同一组键即可同步排序/显隐。设置 UI 用数字排序，不是拖拽排序。 |
| `gesture: dialSeek` | 仅固定 `@player/toggle` 按钮。轻点播放/暂停一次；长按沿屏幕中心旋转只预览，松手定位一次。一周 60 秒，跨零不断档，取消/退后台/锁定不会提交；不强制原本暂停的媒体继续播放。 |

## 能力边界

`radial` 在已有 `menu.main` 页面也能放置标准 `@action/open_*` 入口；原菜单业务列表的 `menu_items` 槽仍须保留。动态宿主入口的自动分页请用独立的 [menu.surface 协议](menu-surface-v1.md)；主题无法任意制造业务目的地。SDK Studio 的旧通用示意图不是本 HUD 的像素预览。全局边缘滑动、通知/私信事件、系统/权限对话框、拖拽排序、敏感数据和发送操作没有在这份协议中开放。

新协议另见[播放器四态控制层](player-control-scenes.md)，无需修改既有 v1 主题。
