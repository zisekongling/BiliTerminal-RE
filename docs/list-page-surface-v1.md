# 列表页整页布局

在 `requires` 声明 `list.surface_v1`，在 `theme.json.layouts` 按页指定蓝图。
独立 SDK 的 `examples/list-page-surface` 包含推荐、动态、收藏夹目录／视频及历史五个目标。
其余四个标准列表目标为直播推荐 `home.live`、热搜 `home.hotsearch`、关注 `home.follow` 及稍后再看 `home.watch_later`。
旧宿主将明确拒绝不支持的必需能力。同页另有通配布局时，新契约优先。

根为 `column`，可以设 0–12dp 的 `paddingDp`。四个必留 `slot` 任意排序：

- `header`：原标题、时钟及已有返回、菜单、操作入口。
- `tools`：当前页已有的筛选、排序等列表前工具。不存在的工具不占位。
- `body`：原生列表、下拉刷新及空状态。独占剩余高度。
- `footer`：原有翻页提示和列表后工具。不会生成或隐藏任何操作。

根和区域可以设 `bg`（`$primary/$secondary/$background/$surface/$card`）。
仅 `body` 可带三个可选子槽 `loading/empty/error`：`gravity`（top/center/bottom）、
`paddingDp`（0–16）、`textSizeSp`（12–24）、`bold`（布尔值）。
文案、实际状态及重试永远由终端提供；页内已有内容时继续加载或失败不遮住列表。
不接受脚本、任意动作、透明或省略导航槽、绑定业务数据或重复区域。

扩展模块可在具体 Activity 显式覆写 `listSurfacePageId` 为 `ext.<provider>.<page>`，
沿用标准列表原生骨架和状态回调。主题作者引用 `list.surface.ext.<provider>.<page>`。
无对应模块或未经页面授权时该配置不生效；不会按名字加载任何代码、跨页访问数据，
也不能把私有类名写入主题。公共仓不依赖任何私有实现。
