# 普通页面的原生外框

声明必需能力 `page.native_frame_v1`，在 `theme.json.layouts` 把 `native.frame.<页面 ID>` 指向独立布局文件。
它改变的是原生外框，不是接管页面：列表、分页、输入、返回、菜单、时钟、下载、播放器及账号逻辑都留在宿主。

## 哪些页可以改

- 视频详情 `video.detail`、搜索 `search.main`、消息首页 `message.center`、个人主页 `user.profile`、我的空间 `user.myspace`、缓存／下载列表 `downloads.list`。
- 推荐 `home.recommend`、热门 `home.popular`、排行 `home.ranking`、入站必刷 `home.precious`、热搜 `home.hotsearch`、直播推荐 `home.live`。
- 番剧／影视 `home.bangumi`、关注 `home.follow`、稍后再看 `home.watch_later`、番剧时间表 `home.timeline`、历史 `user.history`。
- 收藏夹和收藏视频 `favorite.folders`、`favorite.videos`，动态列表和详情 `dynamic.feed`、`dynamic.detail`，评论详情 `reply.detail`、图文详情 `article.detail`、直播详情 `live.detail`。

只有视频详情、消息首页、个人主页、我的空间、动态详情接受页头底部停靠。
其他页面保留原有输入法、浮层与底部工具条的位置。需要分开控制加载／空／失败区时，用另一个[九个标准列表的契约](list-page-surface-v1.md)。

## 示例：把视频详情标题放在底部并居中

```json
{
  "dslVersion": 2,
  "target": "native.frame.video.detail",
  "root": {
    "type": "column", "paddingHDp": 4,
    "children": [
      {"type": "slot", "slot": "body"},
      {"type": "slot", "slot": "header", "gravity": "center", "minHeightDp": 36, "bg": "$surface"}
    ]
  }
}
```

`header` 与 `body` 恰好各一次，所有入口始终由原生组件处理。不接受脚本、数据绑定、路由、文件路径或任意动作。
根和页头可单独追加 0–12dp 水平留白；`bg` 只能为 `$background/$surface/$card`，不会覆盖宿主已有的背景图。
页头可指定 28–48dp 最小高度（不缩小原有触控区）与原生标题文字对齐（`start/center/end`，不移动时钟或返回键）。
没有标准原生标题时，只跳过文字对齐。根结构与底部停靠不兼容时，整份精确配置均不应用，不留半改布局。

## 可选模块和兼容性

模块作者可在非敏感普通页的**已编译原生 XML 根**声明逻辑标记，例如
`android:tag="theme-native-frame:ext.example.catalog"`，该页须保留直属原生页头。
主题作者只能匹配 `native.frame.ext.example.catalog`；示例是虚构提供方。扩展仅接受上方页头。
不存在的模块不会被安装、探测或启动；仅给主题中写一个 ID 不会获得新页面。登录、伪装等受保护页不能借此重新命名。
未用新能力的主题保持原先行为，旧宿主拒绝未知必需能力。
同页同时声明标准列表布局和外框时，以更具体的标准列表为准；没有主动声明的页面不吃扩展布局。
