# bilibili-API 快照端点索引

> 由 `.dsh/skills/rebili-api-docs/gen-index.mjs` 生成（26.12.12），**不要手改**；文档变了就重跑一次。
> 文档源：仓库内 `bilibili-API/docs/` —— 195 份 Markdown / 709 个端点，按目录分节，每节一张表。
> 「端点」列最多列 3 条（去掉 query 与协议头），`+N` 表示该文档里还有 N 条没列出来；路径带 `wbi/` 的都要签名，见 `docs/misc/wbi.md`。

## activity/（2 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [info.md](../../../bilibili-API/docs/activity/info.md) | 活动主题信息 | GET | — | `api.bilibili.com/x/activity/subject/info` |
| [list.md](../../../bilibili-API/docs/activity/list.md) | 活动列表 | GET | — | `api.bilibili.com/x/activity/page/list` |

## album/（5 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [action.md](../../../bilibili-API/docs/album/action.md) | 相簿操作 | POST | Cookie（SESSDATA） | `api.vc.bilibili.com/link_draw/v2/Vote/operate`<br>`api.vc.bilibili.com/user_plus/v1/Fav/add`<br>`api.vc.bilibili.com/user_plus/v1/Fav/delete` |
| [activity_list.md](../../../bilibili-API/docs/album/activity_list.md) | 相簿活动列表 | GET | — | `api.vc.bilibili.com/photo_activity/v2/Activity/list` |
| [info.md](../../../bilibili-API/docs/album/info.md) | 相簿基本信息 | GET | Cookie（SESSDSTA） | `api.vc.bilibili.com/link_draw/v1/doc/detail` |
| [list.md](../../../bilibili-API/docs/album/list.md) | 相簿列表 | GET | Cookie（SESSDSTA） | `api.vc.bilibili.com/link_draw/v2/Doc/index`<br>`api.vc.bilibili.com/link_draw/v2/Photo/index`<br>`api.vc.bilibili.com/link_draw/v2/Doc/list` +2 |
| [recommend_author.md](../../../bilibili-API/docs/album/recommend_author.md) | 相簿推荐作者 | GET | — | `api.vc.bilibili.com/link_draw/v2/Photo/uper`<br>`api.vc.bilibili.com/link_draw/v2/Doc/drawer` |

## APP_widget/（2 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [splash.md](../../../bilibili-API/docs/APP_widget/splash.md) | APP端开屏图片 | GET | APP | `app.bilibili.com/x/v2/splash/brand/list`<br>`app.bilibili.com/x/v2/splash/list` |
| [ver.md](../../../bilibili-API/docs/APP_widget/ver.md) | 获取最新 APP 版本 | GET | — | `app.bilibili.com/x/v2/version`<br>`app.bilibili.com/x/v2/version/fawkes/upgrade`<br>`api.bilibili.com/x/web-frontend/getappversion` |

## article/（6 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [action.md](../../../bilibili-API/docs/article/action.md) | 专栏点赞&投币&收藏 | POST | Cookie（SESSDATA） | `api.bilibili.com/x/article/like`<br>`api.bilibili.com/x/web-interface/coin/add`<br>`api.bilibili.com/x/article/favorites/add` |
| [articles.md](../../../bilibili-API/docs/article/articles.md) | 文集基本信息 | GET | Cookie（SESSDATA） | `api.bilibili.com/x/article/list/web/articles` |
| [card.md](../../../bilibili-API/docs/article/card.md) | 卡片信息 | GET | 请求头 Referer 在 .bilibil | `api.bilibili.com/x/article/cards` |
| [category.md](../../../bilibili-API/docs/article/category.md) | 专栏分类 | — | — | — |
| [info.md](../../../bilibili-API/docs/article/info.md) | 专栏基本信息 | GET | Cookie（SESSDATA） | `api.bilibili.com/x/article/viewinfo` |
| [view.md](../../../bilibili-API/docs/article/view.md) | 专栏内容 | GET | 请求头 User-Agent | `api.bilibili.com/x/article/view` |

## audio/（6 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [action.md](../../../bilibili-API/docs/audio/action.md) | 音频投币&收藏 | GET/POST | Cookie（SESSDATA） | — |
| [info.md](../../../bilibili-API/docs/audio/info.md) | 歌曲基本信息 | GET | Cookie（SESSDATA） | — |
| [music_list.md](../../../bilibili-API/docs/audio/music_list.md) | 歌单&音频收藏夹详细信息 | GET | Cookie（SESSDATA） | — |
| [musicstream_url.md](../../../bilibili-API/docs/audio/musicstream_url.md) | 音频流URL | GET | APP或Cookie（SESSDATA） | `api.bilibili.com/audio/music-service-c/url` |
| [rank.md](../../../bilibili-API/docs/audio/rank.md) | 音频榜单 | GET/POST | Cookie（SESSDATA） | `music.bilibili.com/pc/rank`<br>`api.bilibili.com/x/copyright-music-publicity/toplist/all_period`<br>`api.bilibili.com/x/copyright-music-publicity/toplist/detail` +3 |
| [status_number.md](../../../bilibili-API/docs/audio/status_number.md) | 音频状态数 | GET | — | — |

## bangumi/（5 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [follow.md](../../../bilibili-API/docs/bangumi/follow.md) | 追番相关 | POST | Cookie（SESSDATA） | `api.bilibili.com/pgc/web/follow/add`<br>`api.bilibili.com/pgc/web/follow/del` |
| [info.md](../../../bilibili-API/docs/bangumi/info.md) | 剧集地区一览 | GET | Cookie（SESSDATA）或APP | `api.bilibili.com/pgc/review/user`<br>`api.bilibili.com/pgc/view/web/season`<br>`api.bilibili.com/pgc/web/season/section` |
| [season_index.md](../../../bilibili-API/docs/bangumi/season_index.md) | 剧集索引 | GET | Cookie（SESSDATA） | `api.bilibili.com/pgc/season/index/result` |
| [timeline.md](../../../bilibili-API/docs/bangumi/timeline.md) | 番剧或影视时间线 | GET | Cookie（SESSDATA）或APP | `api.bilibili.com/pgc/web/timeline` |
| [videostream_url.md](../../../bilibili-API/docs/bangumi/videostream_url.md) | 视频流URL | GET | Cookie（SESSDATA） | `api.bilibili.com/pgc/player/web/playurl` |

## blackroom/（4 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [banlist.md](../../../bilibili-API/docs/blackroom/banlist.md) | 封禁公示 | GET | — | `api.bilibili.com/x/credit/blocked/list`<br>`api.bilibili.com/x/credit/blocked/info` |
| [jury/action.md](../../../bilibili-API/docs/blackroom/jury/action.md) | 仲裁操作 | POST/GET | Cookie | `api.bilibili.com/x/credit/v2/jury/apply`<br>`api.bilibili.com/x/credit/jury/apply`<br>`api.bilibili.com/x/credit/v2/jury/case/next` +3 |
| [jury/base_info.md](../../../bilibili-API/docs/blackroom/jury/base_info.md) | 风纪委员会用户基本信息 | GET | Cookie（SESSDATA）或 APP | `api.bilibili.com/x/credit/v2/jury/jury`<br>`api.bilibili.com/x/credit/jury/jury`<br>`api.bilibili.com/x/credit/v2/jury/kpi` +3 |
| [jury/judgement_info.md](../../../bilibili-API/docs/blackroom/jury/judgement_info.md) | 众裁信息 | GET | Cookie（SESSDATA）或APP | `api.bilibili.com/x/credit/v2/jury/case/info`<br>`api.bilibili.com/x/credit/jury/juryCase`<br>`api.bilibili.com/x/credit/jury/caseInfo` +4 |

## broadcast/（2 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [readme.md](../../../bilibili-API/docs/broadcast/readme.md) | 全站广播 | GET | — | `api.bilibili.com/x/web-interface/broadcast/servers` |
| [video_room.md](../../../bilibili-API/docs/broadcast/video_room.md) | 视频实时信息 | — | — | — |

## cheese/（2 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [info.md](../../../bilibili-API/docs/cheese/info.md) | 课程基本信息 | GET | Cookie（SESSDATA） | `api.bilibili.com/pugv/view/web/season`<br>`m.bilibili.com/cheese/play/ss61`<br>`space.bilibili.com/19452605` +1 |
| [videostream_url.md](../../../bilibili-API/docs/cheese/videostream_url.md) | 课程视频流URL | GET | Cookie（SESSDATA） | `api.bilibili.com/pugv/player/web/playurl` |

## clientinfo/（1 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [ip.md](../../../bilibili-API/docs/clientinfo/ip.md) | 通过ip确定地理位置 | GET | — | `api.bilibili.com/x/web-interface/zone`<br>`api.live.bilibili.com/xlive/web-room/v1/index/getIpInfo`<br>`app.bilibili.com/x/resource/ip` +2 |

## comment/（3 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [action.md](../../../bilibili-API/docs/comment/action.md) | 评论区操作 | POST | Cookie（SESSDATA）或APP | `api.bilibili.com/x/v2/reply/add`<br>`api.bilibili.com/x/v2/reply/action`<br>`api.bilibili.com/x/v2/reply/hate` +3 |
| [list.md](../../../bilibili-API/docs/comment/list.md) | 评论区明细 | GET | Cookie（SESSDATA）或APP | `api.bilibili.com/x/v2/reply`<br>`api.bilibili.com/x/v2/reply/wbi/main`<br>`api.bilibili.com/x/v2/reply/main` +5 |
| [readme.md](../../../bilibili-API/docs/comment/readme.md) | 评论区 | — | — | — |

## creativecenter/（6 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [opus.md](../../../bilibili-API/docs/creativecenter/opus.md) | 图文操作 | POST | Cookie (SESSDATA) | `api.bilibili.com/x/dynamic/feed/operate/remove` |
| [railgun.md](../../../bilibili-API/docs/creativecenter/railgun.md) | 电磁力相关 | GET | 仅可Cookie（SESSDATA） | `api.bilibili.com/studio/up-rating/v3/rating/info`<br>`api.bilibili.com/studio/up-rating/rating/summary`<br>`api.bilibili.com/studio/up-rating/rating/history` |
| [season.md](../../../bilibili-API/docs/creativecenter/season.md) | 合集管理 | GET/POST | Cookie (SESSDATA) | — |
| [statistics&data.md](../../../bilibili-API/docs/creativecenter/statistics&data.md) | 统计与数据 | GET | 仅可Cookie（SESSDATA） | — |
| [upload.md](../../../bilibili-API/docs/creativecenter/upload.md) | 投稿 | POST/GET/PUT | Cookie(SESSDATA) | — |
| [videos.md](../../../bilibili-API/docs/creativecenter/videos.md) | 视频相关杂项 | GET | Cookie (SESSDATA) | — |

## customerservice/（1 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [msg.md](../../../bilibili-API/docs/customerservice/msg.md) | 客服消息 | GET/POST | Cookie (SESSDATA) | `customerservice.bilibili.com/x/custom/session_svr/v1/heart_beat`<br>`customerservice.bilibili.com/x/custom/msg_svr/v1/upload` |

## danmaku/（10 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [action.md](../../../bilibili-API/docs/danmaku/action.md) | 弹幕操作 | POST/GET | Cookie（SESSDATA）或APP | `api.bilibili.com/x/v2/dm/post`<br>`api.bilibili.com/x/v2/dm/command/post`<br>`api.bilibili.com/x/v2/dm/command/grade/post` +7 |
| [buzzword.md](../../../bilibili-API/docs/danmaku/buzzword.md) | 名词解释 | GET | — | `api.bilibili.com/x/v2/dm/buzzword/list`<br>`api.bilibili.com/x/v2/dm/buzzword/detail` |
| [config.md](../../../bilibili-API/docs/danmaku/config.md) | 弹幕个人配置修改 | POST | Cookie（SESSDATA）或APP | `api.bilibili.com/x/v2/dm/web/config` |
| [danmaku_proto.md](../../../bilibili-API/docs/danmaku/danmaku_proto.md) | protobuf弹幕 | GET | 半匿名 | `api.bilibili.com/x/v2/dm/web/seg.so`<br>`api.bilibili.com/x/v2/dm/wbi/web/seg.so`<br>`api.bilibili.com/x/v2/dm/list/seg.so` |
| [danmaku_view_proto.md](../../../bilibili-API/docs/danmaku/danmaku_view_proto.md) | 弹幕元数据 | GET | 仅可Cookie（SESSDATA） | `api.bilibili.com/x/v2/dm/web/view` |
| [danmaku_xml.md](../../../bilibili-API/docs/danmaku/danmaku_xml.md) | xml弹幕 | GET | — | `api.bilibili.com/x/v1/dm/list.so`<br>`comment.bilibili.com/%7Bcid%7D.xml`<br>`comment.bilibili.com/144541892.xml` |
| [history.md](../../../bilibili-API/docs/danmaku/history.md) | 历史弹幕 | GET | Cookie（SESSDATA） | `api.bilibili.com/x/v2/dm/history/index`<br>`api.bilibili.com/x/v2/dm/web/history/seg.so`<br>`api.bilibili.com/x/v2/dm/history` |
| [snapshot.md](../../../bilibili-API/docs/danmaku/snapshot.md) | 弹幕快照 | GET | — | `api.bilibili.com/x/v2/dm/ajax` |
| [thumbup.md](../../../bilibili-API/docs/danmaku/thumbup.md) | 弹幕点赞查询 | GET | — | `api.bilibili.com/x/v2/dm/thumbup/stats` |
| [webmask.md](../../../bilibili-API/docs/danmaku/webmask.md) | 智能防挡弹幕 | — | — | — |

## dynamic/（14 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [action.md](../../../bilibili-API/docs/dynamic/action.md) | 动态操作 | POST | Cookie (SESSDATA) | `api.bilibili.com/x/dynamic/feed/dyn/thumb`<br>`api.vc.bilibili.com/dynamic_like/v1/dynamic_like/thumb`<br>`api.vc.bilibili.com/dynamic_svr/v1/dynamic_svr/rm_dynamic` +3 |
| [all.md](../../../bilibili-API/docs/dynamic/all.md) | 获取动态列表 | GET | Cookie (SESSDATA) | `api.bilibili.com/x/polymer/web-dynamic/v1/feed/all`<br>`mall.bilibili.com/neul-next/detailuniversal/detail.html`<br>`m.bilibili.com/topic-detail` +1 |
| [atlist.md](../../../bilibili-API/docs/dynamic/atlist.md) | 根据关键字搜索用户 (at别人时的填充列表) | GET | Cookie（SESSDATA） | `api.bilibili.com/x/polymer/web-dynamic/v1/mention/search` |
| [banner.md](../../../bilibili-API/docs/dynamic/banner.md) | 首页公告栏 | GET | — | `api.bilibili.com/x/dynamic/feed/dyn/banner`<br>`api.vc.bilibili.com/banner_svr/v1/banner_svr/show` |
| [basicInfo.md](../../../bilibili-API/docs/dynamic/basicInfo.md) | 动态基本信息 | GET | Cookie（SESSDATA） | `api.vc.bilibili.com/dynamic_repost/v1/dynamic_repost/repost_detail`<br>`api.vc.bilibili.com/dynamic_like/v1/dynamic_like/spec_item_likes`<br>`api.vc.bilibili.com/dynamic_draft/v1/dynamic_draft/get_drafts` |
| [card_info.md](../../../bilibili-API/docs/dynamic/card_info.md) | 动态卡片信息字段 | — | — | `space.bilibili.com/645769214` |
| [content.md](../../../bilibili-API/docs/dynamic/content.md) | 动态信息 | GET | Cookie（SESSDSTA） | `api.vc.bilibili.com/dynamic_svr/v1/dynamic_svr/w_live_users`<br>`live.bilibili.com/21412734`<br>`live.bilibili.com/21686237` +3 |
| [detail.md](../../../bilibili-API/docs/dynamic/detail.md) | 获取动态详情 | GET | Cookie | `api.bilibili.com/x/polymer/web-dynamic/v1/detail`<br>`api.bilibili.com/x/polymer/web-dynamic/desktop/v1/detail`<br>`api.bilibili.com/x/polymer/web-dynamic/v1/detail/reaction` +4 |
| [dynamic_enum.md](../../../bilibili-API/docs/dynamic/dynamic_enum.md) | 动态类型对照 | — | — | — |
| [get_dynamic_detail.md](../../../bilibili-API/docs/dynamic/get_dynamic_detail.md) | 特定动态卡片信息 | GET | Cookie | `api.vc.bilibili.com/dynamic_svr/v1/dynamic_svr/get_dynamic_detail`<br>`api.bilibili.com/x/polymer/web-dynamic/v1/portal` |
| [nav.md](../../../bilibili-API/docs/dynamic/nav.md) | 获取导航栏动态 | GET | Cookie(SESSDATA) | `api.bilibili.com/x/polymer/web-dynamic/v1/feed/nav` |
| [publish.md](../../../bilibili-API/docs/dynamic/publish.md) | 发布动态 | POST | Cookie (SESSDATA) | `api.bilibili.com/x/dynamic/feed/draw/upload_bfs`<br>`api.vc.bilibili.com/vote_svr/v1/vote_svr/create_vote`<br>`api.vc.bilibili.com/dynamic_svr/v1/dynamic_svr/create` +2 |
| [space.md](../../../bilibili-API/docs/dynamic/space.md) | 用户空间动态 | GET | 未登录: 请求标头 User-Agent 字 | `api.bilibili.com/x/polymer/web-dynamic/v1/feed/space`<br>`api.bilibili.com/x/polymer/web-dynamic/desktop/v1/feed/space`<br>`m.bilibili.com/topic-detail` |
| [topic.md](../../../bilibili-API/docs/dynamic/topic.md) | 话题 | GET | Cookie (SESSDATA) | `api.bilibili.com/x/polymer/web-dynamic/v1/feed/topic`<br>`app.bilibili.com/x/topic/web/details/cards`<br>`live.bilibili.com/1017/n%E3%80%90%E9%80%8D%E9%81%A5%E6%95%A3%E4%BA%BA%E3%80%91%E4%B8%BB%E9%A1%B5%EF%BC%9Ahttps://space.bilibili.com/168598` +10 |

## electric/（5 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [Bcoin.md](../../../bilibili-API/docs/electric/Bcoin.md) | B币方式充电 | POST | Cookie（SESSDATA） | `api.bilibili.com/x/ugcpay/web/v2/trade/elec/pay/quick`<br>`api.bilibili.com/x/ugcpay/trade/elec/pay/quick` |
| [charge_list.md](../../../bilibili-API/docs/electric/charge_list.md) | 充电列表 | GET | Cookie（SESSDATA） | `api.bilibili.com/x/ugcpay-rank/elec/month/up`<br>`api.bilibili.com/x/web-interface/elec/show`<br>`pay.bilibili.com/bk/brokerage/listForCustomerRechargeRecord` |
| [charge_msg.md](../../../bilibili-API/docs/electric/charge_msg.md) | 充电留言 | POST/GET | Cookie（SESSDATA） | `api.bilibili.com/x/ugcpay/trade/elec/message` |
| [monthly.md](../../../bilibili-API/docs/electric/monthly.md) | 包月充电 | GET | Cookie(SESSDATA)或APP | `api.live.bilibili.com/xlive/revenue/v1/guard/getChargeRecord`<br>`api.bilibili.com/x/upower/item/detail`<br>`api.bilibili.com/x/upower/charge/follow/info` +1 |
| [WeChat&Alipay.md](../../../bilibili-API/docs/electric/WeChat&Alipay.md) | 微信&支付宝方式充电 | POST/GET | Cookie（SESSDATA） | `api.bilibili.com/x/ugcpay/web/v2/trade/elec/pay/qr_code/create`<br>`api.bilibili.com/x/ugcpay/trade/elec/pay/qr_code/create`<br>`api.bilibili.com/x/ugcpay/trade/elec/pay/qr_code/gateway` +1 |

## emoji/（2 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [action.md](../../../bilibili-API/docs/emoji/action.md) | 表情操作 | POST | Cookie（SESSDATA） | `api.bilibili.com/x/emote/package/add`<br>`api.bilibili.com/x/emote/package/remove` |
| [list.md](../../../bilibili-API/docs/emoji/list.md) | 表情列表 | GET | Cookie（SESSDATA） | `api.bilibili.com/x/emote/user/panel/web`<br>`api.bilibili.com/x/emote/package`<br>`api.bilibili.com/x/emote/setting/panel` |

## fav/（3 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [action.md](../../../bilibili-API/docs/fav/action.md) | 收藏夹操作 | POST | APP或Cookie（SESSDATA） | `api.bilibili.com/x/v3/fav/folder/add`<br>`api.bilibili.com/x/v3/fav/folder/edit`<br>`api.bilibili.com/x/v3/fav/folder/del` +4 |
| [info.md](../../../bilibili-API/docs/fav/info.md) | 收藏夹基本信息 | GET | Cookie(SESSDATA) 或 APP | `api.bilibili.com/x/v3/fav/folder/info`<br>`api.bilibili.com/x/v3/fav/folder/created/list-all`<br>`api.bilibili.com/x/v3/fav/folder/collected/list` +1 |
| [list.md](../../../bilibili-API/docs/fav/list.md) | 收藏夹内容 | GET | Cookie或APP | `api.bilibili.com/x/v3/fav/resource/list`<br>`api.bilibili.com/x/v3/fav/resource/ids` |

## garb/（3 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [color.md](../../../bilibili-API/docs/garb/color.md) | 主题色 | GET | appkey | `club.bilibili.com/api/query.skin.list.do`<br>`api.bilibili.com/x/garb/skin/color/list` |
| [lottery.md](../../../bilibili-API/docs/garb/lottery.md) | 装扮/收藏集 | GET | — | `api.bilibili.com/x/garb/v2/mall/home/search`<br>`space.bilibili.com/35365327`<br>`api.bilibili.com/x/vas/dlc_act/lottery_home_detail` +4 |
| [skin.md](../../../bilibili-API/docs/garb/skin.md) | APP主题 | GET | appkey | `app.bilibili.com/x/resource/show/skin` |

## historytoview/（2 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [history.md](../../../bilibili-API/docs/historytoview/history.md) | 历史记录 | GET/POST | Cookie (SESSDATA) | `api.bilibili.com/x/web-interface/history/cursor`<br>`live.bilibili.com/14047`<br>`api.bilibili.com/x/v2/history` +4 |
| [toview.md](../../../bilibili-API/docs/historytoview/toview.md) | 稍后再看 | POST/GET | Cookie（SESSDATA） | `api.bilibili.com/x/v2/history/toview/add`<br>`space.bilibili.com/ajax/channel/addAllToView`<br>`api.bilibili.com/x/v2/history/toview` +2 |

## live/（19 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [danmaku.md](../../../bilibili-API/docs/live/danmaku.md) | 直播间弹幕 | GET/POST | Cookie (SESSDATA) | `api.live.bilibili.com/xlive/web-room/v1/dM/GetDMConfigByGroup`<br>`api.live.bilibili.com/xlive/web-room/v1/dM/gethistory`<br>`api.live.bilibili.com/xlive/web-room/v1/dM/AjaxSetConfig` +1 |
| [emoticons.md](../../../bilibili-API/docs/live/emoticons.md) | 直播间表情 | GET | Cookie (SESSDATA) | `api.live.bilibili.com/xlive/web-ucenter/v2/emoticon/GetEmoticons` |
| [follow_up_live.md](../../../bilibili-API/docs/live/follow_up_live.md) | 关注UP直播情况 | GET | Cookie（SESSDATA） | `api.live.bilibili.com/xlive/web-ucenter/user/following`<br>`api.live.bilibili.com/xlive/web-ucenter/v1/xfetter/GetWebList`<br>`live.bilibili.com/21496316` |
| [gift.md](../../../bilibili-API/docs/live/gift.md) | gift | GET | 无 (无需添加Cookie) | `api.live.bilibili.com/xlive/web-room/v1/giftPanel/roomGiftList`<br>`api.live.bilibili.com/xlive/general-interface/v1/blindFirstWin/getInfo` |
| [guard.md](../../../bilibili-API/docs/live/guard.md) | guard | GET | 无（无需Cookie） | `api.live.bilibili.com/xlive/app-room/v2/guardTab/topListNew`<br>`api.live.bilibili.com/xlive/general-interface/v1/rank/getFansMembersRank` |
| [info.md](../../../bilibili-API/docs/live/info.md) | 直播间基本信息 | GET | 无 (无需添加Cookie) | `api.live.bilibili.com/room/v1/Room/get_info`<br>`api.live.bilibili.com/room/v1/Room/getRoomInfoOld`<br>`live.bilibili.com/5441` +8 |
| [live_area.md](../../../bilibili-API/docs/live/live_area.md) | 直播间分区 | GET | — | `api.live.bilibili.com/room/v1/Area/getList` |
| [live_bill.md](../../../bilibili-API/docs/live/live_bill.md) | 直播流水 | GET | Cookie（SESSDATA） | `api.live.bilibili.com/gift/v1/master/getGiftTypes`<br>`api.live.bilibili.com/xlive/revenue/v1/giftStream/getReceivedGiftStreamNextList` |
| [live_data.md](../../../bilibili-API/docs/live/live_data.md) | 直播数据 | GET | Cookie (SESSDATA) | `api.live.bilibili.com/xlive/app-blink/v1/live/StopLiveData`<br>`api.live.bilibili.com/xlive/app-blink/v1/date/Overview` |
| [live_replay.md](../../../bilibili-API/docs/live/live_replay.md) | 直播回放 | GET/POST | Cookie (SESSDATA) | `live.bilibili.com/p/html/live-app-playback/index.html`<br>`api.live.bilibili.com/xlive/app-blink/v1/anchorVideo/AnchorGetReplayList`<br>`api.live.bilibili.com/xlive/web-room/v1/videoService/GetOtherSliceList` +25 |
| [live_stream.md](../../../bilibili-API/docs/live/live_stream.md) | 直播间视频流 | GET | — | `api.live.bilibili.com/room/v1/Room/playUrl` |
| [live_vote.md](../../../bilibili-API/docs/live/live_vote.md) | 直播投票 | GET/POST | Cookie (SESSDATA) | `api.live.bilibili.com/xlive/app-room/v1/dm/interaction/votePanel`<br>`api.live.bilibili.com/xlive/app-room/v1/dm/interaction/voteHistory`<br>`api.live.bilibili.com/xlive/app-room/v1/dm/interaction/createVote` +2 |
| [manage.md](../../../bilibili-API/docs/live/manage.md) | 直播间管理 | POST/GET | Cookie（SESSDATA） | `api.live.bilibili.com/xlive/app-blink/v1/preLive/CreateRoom`<br>`api.live.bilibili.com/room/v1/Room/update`<br>`api.live.bilibili.com/room/v1/Room/startLive` +4 |
| [message_stream.md](../../../bilibili-API/docs/live/message_stream.md) | 直播间信息流 | GET | Cookie(SESSDATA) | `api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo`<br>`live.bilibili.com/p/html/live-app-guessing-game/vote.html`<br>`live.bilibili.com/p/html/live-app-guessing-game/anchor_vote.html` +25 |
| [recommend.md](../../../bilibili-API/docs/live/recommend.md) | 直播推荐 | GET | — | `api.live.bilibili.com/xlive/web-interface/v1/webMain/getMoreRecList`<br>`live-trace.bilibili.com/xlive/data-interface/v1/index/log` |
| [redpocket.md](../../../bilibili-API/docs/live/redpocket.md) | 直播间人气红包 | GET | — | `api.live.bilibili.com/xlive/lottery-interface/v1/lottery/getLotteryInfoWeb`<br>`live.bilibili.com/p/html/live-app-red-envelope/popularity.html` |
| [report.md](../../../bilibili-API/docs/live/report.md) | 直播心跳上报 | GET | — | `live-trace.bilibili.com/xlive/rdata-interface/v1/heartbeat/webHeartBeat` |
| [silent_user_manage.md](../../../bilibili-API/docs/live/silent_user_manage.md) | 直播间禁言相关 API | POST | Cookie（SESSDATA） | `api.live.bilibili.com/xlive/web-ucenter/v1/banned/AddSilentUser`<br>`api.live.bilibili.com/xlive/web-ucenter/v1/banned/GetSilentUserList`<br>`api.live.bilibili.com/banned_service/v1/Silent/del_room_block_user` |
| [user.md](../../../bilibili-API/docs/live/user.md) | 直播间用户实用 API | GET/POST | Cookie（SESSDATA）或 APP | `api.live.bilibili.com/fans_medal/v5/live_fans_medal/iApiMedal`<br>`api.live.bilibili.com/xlive/app-ucenter/v1/user/GetMyMedals`<br>`api.live.bilibili.com/xlive/web-room/v1/fansMedal/wear` +7 |

## login/（9 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [cookie_refresh.md](../../../bilibili-API/docs/login/cookie_refresh.md) | Web端Cookie刷新 | GET/POST | Cookie | `passport.bilibili.com/x/passport-login/web/cookie/info`<br>`passport.bilibili.com/x/passport-login/web/cookie/refresh`<br>`passport.bilibili.com/x/passport-login/web/confirm/refresh` |
| [exit.md](../../../bilibili-API/docs/login/exit.md) | 退出账号登录 | POST | Cookie | `passport.bilibili.com/login/exit/v2` |
| [login_action/password.md](../../../bilibili-API/docs/login/login_action/password.md) | 密码登录 | GET/POST | appkey | `passport.bilibili.com/x/passport-login/web/key`<br>`passport.bilibili.com/x/passport-login/web/login`<br>`security.bilibili.com/csp_report` +8 |
| [login_action/QR.md](../../../bilibili-API/docs/login/login_action/QR.md) | 二维码登录 | GET/POST | appkey | `passport.bilibili.com/x/passport-login/web/qrcode/generate`<br>`passport.bilibili.com/h5-app/passport/login/scan`<br>`passport.bilibili.com/x/passport-login/web/qrcode/poll` +7 |
| [login_action/readme.md](../../../bilibili-API/docs/login/login_action/readme.md) | 登录操作 | GET | — | `passport.bilibili.com/x/passport-login/captcha`<br>`passport.bilibili.com/web/captcha/combine` |
| [login_action/SMS.md](../../../bilibili-API/docs/login/login_action/SMS.md) | 短信登录 | GET/POST | — | `passport.bilibili.com/web/generic/country/list`<br>`passport.bilibili.com/x/passport-login/sms/send`<br>`passport.bilibili.com/x/passport-login/web/sms/send` +2 |
| [login_info.md](../../../bilibili-API/docs/login/login_info.md) | 登录基本信息 | GET | 仅可Cookie（SESSDATA） | `api.bilibili.com/nav%EF%BC%88%E5%B8%A6%E6%9C%89%E8%BD%AC%E4%B9%89`<br>`api.bilibili.com/x/web-interface/nav%EF%BC%88%E5%8E%9F%E5%A7%8B%E6%95%B0%E6%8D%AE`<br>`api.bilibili.com/x/web-interface/nav` +4 |
| [login_notice.md](../../../bilibili-API/docs/login/login_notice.md) | 登录记录 | GET | Cookie（SESSDATA） | `api.bilibili.com/x/safecenter/login_notice`<br>`api.bilibili.com/x/member/web/login/log` |
| [member_center.md](../../../bilibili-API/docs/login/member_center.md) | 个人中心 | GET/POST | Cookie（SESSDATA）或APP | `api.bilibili.com/x/member/web/account`<br>`api.bilibili.com/x/member/web/exp/reward`<br>`api.bilibili.com/x/web-interface/coin/today/exp` +8 |

## manga/（9 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [Activity.md](../../../bilibili-API/docs/manga/Activity.md) | 漫画任务操作 | POST | Cookie（SESSDATA）/ APP | `manga.bilibili.com/twirp/activity.v1.Activity/ShareComic` |
| [ClockIn.md](../../../bilibili-API/docs/manga/ClockIn.md) | 签到 | POST | Cookie（SESSDATA）/ APP | `manga.bilibili.com/twirp/activity.v1.Activity/ClockIn`<br>`manga.bilibili.com/twirp/activity.v1.Activity/GetClockInInfo` |
| [Comic.md](../../../bilibili-API/docs/manga/Comic.md) | 购买漫画章节 | POST | Cookie（SESSDATA）/ APP | `manga.bilibili.com/twirp/comic.v1.Comic/BuyEpisode`<br>`manga.bilibili.com/twirp/comic.v1.Comic/ComicDetail` |
| [Download.md](../../../bilibili-API/docs/manga/Download.md) | 获取当前话全部图片地址 | POST/GET | Cookie（SESSDATA）/ APP | `manga.bilibili.com/twirp/comic.v1.Comic/GetImageIndex`<br>`manga.bilibili.com/twirp/comic.v1.Comic/ImageToken` |
| [index_file.md](../../../bilibili-API/docs/manga/index_file.md) | data.index | — | — | `manga.bilibili.com/mc26731/329893` |
| [light_card.md](../../../bilibili-API/docs/manga/light_card.md) | 获取轻享卡信息 | POST | Cookie（SESSDATA）/ APP | `manga.bilibili.com/twirp/card.v1.Card/GetUserLightCard`<br>`manga.bilibili.com/twirp/card.v1.Card/GetLightCoupon` |
| [point_shop.md](../../../bilibili-API/docs/manga/point_shop.md) | 积分商城 | POST | Cookie（SESSDATA）/ APP | `manga.bilibili.com/eden/credits-exchange.html`<br>`manga.bilibili.com/twirp/pointshop.v1.Pointshop/GetUserPoint`<br>`manga.bilibili.com/twirp/pointshop.v1.Pointshop/ListProduct` +3 |
| [Season.md](../../../bilibili-API/docs/manga/Season.md) | 漫画赛季 | POST | Cookie（SESSDATA）/ APP | `manga.bilibili.com/twirp/user.v1.Season/GetSeasonInfo`<br>`manga.bilibili.com/twirp/user.v1.Season/TakeSeasonGifts` |
| [User.md](../../../bilibili-API/docs/manga/User.md) | 漫画用户信息 | POST | Cookie（SESSDATA）/ APP | `manga.bilibili.com/twirp/user.v1.User/GetCoupons`<br>`manga.bilibili.com/twirp/user.v1.User/GetAutoBuyComics` |

## message/（4 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [msg.md](../../../bilibili-API/docs/message/msg.md) | 通知消息 | GET | Cookie（SESSDATA） | `api.bilibili.com/x/msgfeed/unread`<br>`api.vc.bilibili.com/x/im/web/msgfeed/unread`<br>`api.bilibili.com/x/msgfeed/reply` |
| [private_msg_content.md](../../../bilibili-API/docs/message/private_msg_content.md) | 私信消息类型、内容说明 | — | — | `mall.bilibili.com/miniapp/bili91e3e7e93af281f9/pages/main`<br>`live.bilibili.com/22747055`<br>`live.bilibili.com/21738461` |
| [private_msg.md](../../../bilibili-API/docs/message/private_msg.md) | 私信 | GET/POST | Cookie（SESSDATA） | `space.bilibili.com/1400565964/`<br>`api.vc.bilibili.com/session_svr/v1/session_svr/single_unread`<br>`api.vc.bilibili.com/session_svr/v1/session_svr/my_group_unread` +17 |
| [settings.md](../../../bilibili-API/docs/message/settings.md) | 消息设置 | GET/POST | Cookie（SESSDATA） | `api.vc.bilibili.com/link_setting/v1/link_setting/get`<br>`api.vc.bilibili.com/link_setting/v1/link_setting/set`<br>`api.vc.bilibili.com/x/im/link_setting/get_block_words` +8 |

## misc/（13 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [b23tv.md](../../../bilibili-API/docs/misc/b23tv.md) | b23.tv 短链 | POST | 仅APP, 但实际上形同虚设 | `api.bilibili.com/x/share/click` |
| [buvid3_4.md](../../../bilibili-API/docs/misc/buvid3_4.md) | 获取 buvid3 / buvid4 / b_nut | GET | — | `api.bilibili.com/x/web-frontend/getbuvid`<br>`api.bilibili.com/x/frontend/finger/spi` |
| [bvid_desc.md](../../../bilibili-API/docs/misc/bvid_desc.md) | bvid说明 | — | — | — |
| [device_identity.md](../../../bilibili-API/docs/misc/device_identity.md) | 设备各类标识算法(APP 端) | — | — | — |
| [errcode.md](../../../bilibili-API/docs/misc/errcode.md) | 公共错误码 | — | — | — |
| [mathjax.md](../../../bilibili-API/docs/misc/mathjax.md) | 表达式渲染 | GET | — | `api.bilibili.com/x/web-frontend/mathjax/tex` |
| [picture.md](../../../bilibili-API/docs/misc/picture.md) | 图片格式化 | GET | — | — |
| [sign/APP.md](../../../bilibili-API/docs/misc/sign/APP.md) | APP API 签名与鉴权 | — | — | — |
| [sign/APPKey.md](../../../bilibili-API/docs/misc/sign/APPKey.md) | APPKey | — | — | — |
| [sign/bili_ticket.md](../../../bilibili-API/docs/misc/sign/bili_ticket.md) | BiliTicket | POST | 请求头 Referer 为空或 .bilib | `api.bilibili.com/bapis/bilibili.api.ticket.v1.Ticket/GenWebTicket` |
| [sign/v_voucher.md](../../../bilibili-API/docs/misc/sign/v_voucher.md) | v_voucher 验证 | POST | — | `api.bilibili.com/x/gaia-vgate/v1/register`<br>`api.bilibili.com/x/gaia-vgate/v1/validate` |
| [sign/wbi.md](../../../bilibili-API/docs/misc/sign/wbi.md) | WBI 签名 | — | — | `api.bilibili.com/x/web-interface/nav`<br>`api.bilibili.com/x/space/wbi/acc/info` |
| [time_stamp.md](../../../bilibili-API/docs/misc/time_stamp.md) | 获取当前时间戳 | GET | — | `api.bilibili.com/x/report/click/now`<br>`api.bilibili.com/x/click-interface/click/now`<br>`api.live.bilibili.com/xlive/open-interface/v1/rtc/getTimestamp` +2 |

## newbie_exam/（3 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [action.md](../../../bilibili-API/docs/newbie_exam/action.md) | 操作 | POST/GET | APP或Cookie（SESSDATA） | `api.bilibili.com/x/answer/v4/base/check`<br>`api.bilibili.com/x/answer/v4/pro/check`<br>`api.bilibili.com/x/answer/v4/captcha` +3 |
| [fetch.md](../../../bilibili-API/docs/newbie_exam/fetch.md) | 拉取题目 | GET | Cookie或APP | `api.bilibili.com/x/answer/v4/base`<br>`api.bilibili.com/x/answer/v4/extra`<br>`api.bilibili.com/x/answer/v4/pro` |
| [info.md](../../../bilibili-API/docs/newbie_exam/info.md) | 查询信息 | GET | Cookie或APP | `api.bilibili.com/x/answer/v4/status`<br>`api.bilibili.com/x/answer/v4/pro/type`<br>`api.bilibili.com/x/answer/v4/result` |

## note/（4 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [action.md](../../../bilibili-API/docs/note/action.md) | 笔记操作 | POST | Cookie（SESSDATA） | `api.bilibili.com/x/note/add`<br>`api.bilibili.com/x/note/del` |
| [info.md](../../../bilibili-API/docs/note/info.md) | 笔记详细信息 | GET | Cookie（SESSDATA） | `api.bilibili.com/x/note/is_forbid`<br>`api.bilibili.com/x/note/info`<br>`api.bilibili.com/x/note/publish/info` |
| [list.md](../../../bilibili-API/docs/note/list.md) | 笔记列表 | GET | Cookie（SESSDATA） | `api.bilibili.com/x/note/list/archive`<br>`api.bilibili.com/x/note/list`<br>`api.bilibili.com/x/note/publish/list/archive` +1 |
| [readme.md](../../../bilibili-API/docs/note/readme.md) | 视频笔记 | — | — | — |

## opus/（4 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [detail.md](../../../bilibili-API/docs/opus/detail.md) | 图文详细 | GET | Cookie 中 buvid3 存在且不为空 | `api.bilibili.com/x/polymer/web-dynamic/v1/opus/detail` |
| [features.md](../../../bilibili-API/docs/opus/features.md) | 功能模块 | — | — | `mall.bilibili.com/neul-next/ticket/detail.html`<br>`m.bilibili.com/topic-detail` |
| [rich_text_nodes.md](../../../bilibili-API/docs/opus/rich_text_nodes.md) | 富文本节点 | — | — | `api.bilibili.com/x/web-interface/nav` |
| [space.md](../../../bilibili-API/docs/opus/space.md) | space | GET | — | `api.bilibili.com/x/polymer/web-dynamic/v1/opus/feed/space` |

## search/（4 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [hot.md](../../../bilibili-API/docs/search/hot.md) | 默认搜索&热搜 | GET | [Wbi 签名] | `api.bilibili.com/x/web-interface/wbi/search/default`<br>`api.bilibili.com/x/web-interface/search/default`<br>`api.bilibili.com/x/web-interface/wbi/search/square` +3 |
| [search_request.md](../../../bilibili-API/docs/search/search_request.md) | 搜索 | GET | [Wbi 签名] | `api.bilibili.com/x/web-interface/wbi/search/all/v2`<br>`api.bilibili.com/x/web-interface/search/all/v2`<br>`api.bilibili.com/x/web-interface/wbi/search/type` +1 |
| [search_response.md](../../../bilibili-API/docs/search/search_response.md) | 搜索响应条目 | — | — | — |
| [suggest.md](../../../bilibili-API/docs/search/suggest.md) | 搜索建议 | GET | — | `s.search.bilibili.com/main/suggest` |

## teenager/（1 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [teenager_mode.md](../../../bilibili-API/docs/teenager/teenager_mode.md) | 青少年模式 | POST | APP | `app.bilibili.com/x/v2/account/teenagers/update` |

## user/（10 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [batch.md](../../../bilibili-API/docs/user/batch.md) | 批量查询 | GET | Cookie (SESSDATA) | `api.bilibili.com/x/polymer/web-dynamic/v1/name-to-uid` |
| [check_nickname.md](../../../bilibili-API/docs/user/check_nickname.md) | 检查昵称是否可注册 | GET | — | `passport.bilibili.com/web/generic/check/nickname` |
| [contract.md](../../../bilibili-API/docs/user/contract.md) | 加入老粉计划 | POST | Cookie(SESSDATA) | `api.bilibili.com/x/v1/contract/add_contract`<br>`api.bilibili.com/x/v1/contract/add_message` |
| [info.md](../../../bilibili-API/docs/user/info.md) | 用户基本信息 | GET | Cookie（SESSDATA） | `api.bilibili.com/x/space/wbi/acc/info`<br>`api.bilibili.com/x/space/acc/info`<br>`space.bilibili.com/28062215` +12 |
| [medals.md](../../../bilibili-API/docs/user/medals.md) | 所有粉丝勋章 | GET | Cookie (SESSDATA) | `api.live.bilibili.com/xlive/web-ucenter/user/MedalWall`<br>`space.bilibili.com/178429408`<br>`space.bilibili.com/15858903` +13 |
| [official_role.md](../../../bilibili-API/docs/user/official_role.md) | 用户认证类型一览 | — | — | — |
| [register.md](../../../bilibili-API/docs/user/register.md) | 用户注册 | POST | — | `passport.bilibili.com/web/sms/general/v2/send`<br>`passport.bilibili.com/web/reg/tel` |
| [relation.md](../../../bilibili-API/docs/user/relation.md) | 用户关系相关 | GET/POST | Cookie（SESSDATA） | `api.bilibili.com/x/relation/fans`<br>`api.bilibili.com/x/relation/followers`<br>`api.bilibili.com/x/relation/followers/unread/count` +24 |
| [space.md](../../../bilibili-API/docs/user/space.md) | 用户空间相关 | GET/POST | Cookie（SESSDATA） | `api.bilibili.com/x/space/top/arc`<br>`api.bilibili.com/x/space/top/arc/set`<br>`api.bilibili.com/x/space/top/arc/cancel` +44 |
| [status_number.md](../../../bilibili-API/docs/user/status_number.md) | 用户状态数 | GET | Cookie（SESSDATA）或APP | `api.bilibili.com/x/relation/stat`<br>`api.bilibili.com/x/space/upstat`<br>`api.bilibili.com/x/space/navnum` +1 |

## video/（18 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [action.md](../../../bilibili-API/docs/video/action.md) | 稿件观众操作 | POST/GET | 仅可Cookie（SESSDATA） | `api.bilibili.com/x/web-interface/archive/like`<br>`app.bilibili.com/x/v2/view/like`<br>`api.bilibili.com/x/web-interface/archive/has/like` +9 |
| [appeal.md](../../../bilibili-API/docs/video/appeal.md) | 稿件投诉 | POST | Cookie（SESSDATA) | `api.bilibili.com/x/web-interface/archive/appeal/tags`<br>`api.bilibili.com/x/web-interface/appeal/v2/submit` |
| [attribute_data.md](../../../bilibili-API/docs/video/attribute_data.md) | 视频属性数据说明 | — | — | `api.bilibili.com/x/web-interface/view` |
| [collection.md](../../../bilibili-API/docs/video/collection.md) | 合集和视频列表信息 | GET/POST | 请求头 User-Agent 为正常浏览器, | `api.bilibili.com/x/polymer/web-space/seasons_archives_list`<br>`api.bilibili.com/x/polymer/space/seasons_archives_list`<br>`api.bilibili.com/x/polymer/web-space/home/seasons_series` +9 |
| [info.md](../../../bilibili-API/docs/video/info.md) | 视频基本信息 | GET | Cookie(SESSDATA) | `api.bilibili.com/x/web-interface/wbi/view`<br>`api.bilibili.com/x/web-interface/view`<br>`api.bilibili.com/x/web-interface/view/detail` +6 |
| [interact_video.md](../../../bilibili-API/docs/video/interact_video.md) | 互动视频信息 | GET | Cookie（SESSDATA） | `api.bilibili.com/x/stein/edgeinfo_v2` |
| [online.md](../../../bilibili-API/docs/video/online.md) | 视频在线人数 | GET | — | `api.bilibili.com/x/player/online/total`<br>`app.bilibili.com/x/v2/view/video/online` |
| [pbp.md](../../../bilibili-API/docs/video/pbp.md) | 高能进度条 | GET | — | `api.bilibili.com/pbp/data` |
| [player.md](../../../bilibili-API/docs/video/player.md) | 播放器 | GET/POST | — | `api.bilibili.com/x/player/wbi/v2`<br>`api.bilibili.com/x/player/v2`<br>`music.bilibili.com/h5/music-detail` +1 |
| [recommend.md](../../../bilibili-API/docs/video/recommend.md) | 视频推荐 | GET | Cookie（SESSDATA） | `api.bilibili.com/x/web-interface/archive/related`<br>`api.bilibili.com/x/web-interface/wbi/index/top/feed/rcmd`<br>`live.bilibili.com/1763571437` +4 |
| [report.md](../../../bilibili-API/docs/video/report.md) | 视频观看数据上报 | POST | APP或Cookie（SESSDATA） | `api.bilibili.com/x/v2/history/report`<br>`api.bilibili.com/x/click-interface/web/heartbeat`<br>`api.bilibili.com/x/click-interface/click/web/h5` |
| [snapshot.md](../../../bilibili-API/docs/video/snapshot.md) | 视频快照 | GET | appkey | `api.bilibili.com/x/player/videoshot`<br>`app.bilibili.com/x/v2/view/video/shot`<br>`api.bilibili.com/pvideo` |
| [status_number.md](../../../bilibili-API/docs/video/status_number.md) | 视频状态数 | GET | — | `api.bilibili.com/archive_stat/stat`<br>`api.bilibili.com/x/web-interface/archive/stat` |
| [summary.md](../../../bilibili-API/docs/video/summary.md) | 视频AI总结 | GET/POST | Cookie（SESSDATA） | `api.bilibili.com/x/web-interface/view/conclusion/get`<br>`api.bilibili.com/x/web-interface/view/conclusion/set` |
| [tags.md](../../../bilibili-API/docs/video/tags.md) | 视频TAG | GET/POST | Cookie（SESSDATA） | `api.bilibili.com/x/web-interface/view/detail/tag`<br>`music.bilibili.com/h5/music-detail`<br>`api.bilibili.com/x/tag/archive/tags` +3 |
| [video_zone_v2.md](../../../bilibili-API/docs/video/video_zone_v2.md) | 视频分区一览 (v2) | — | — | — |
| [video_zone.md](../../../bilibili-API/docs/video/video_zone.md) | 视频分区一览 | — | — | — |
| [videostream_url.md](../../../bilibili-API/docs/video/videostream_url.md) | 视频流URL | GET | Cookie（SESSDATA） | `api.bilibili.com/x/player/wbi/playurl`<br>`api.bilibili.com/x/player/playurl` |

## video_ranking/（4 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [dynamic.md](../../../bilibili-API/docs/video_ranking/dynamic.md) | 分区最新视频 | GET | — | `api.bilibili.com/x/web-interface/dynamic/region`<br>`api.bilibili.com/x/web-interface/dynamic/tag`<br>`api.bilibili.com/x/web-interface/newlist` +1 |
| [popular.md](../../../bilibili-API/docs/video_ranking/popular.md) | 热门视频 | GET | — | `api.bilibili.com/x/web-interface/popular`<br>`api.bilibili.com/x/web-interface/popular/series/list`<br>`api.bilibili.com/x/web-interface/popular/series/one` |
| [precious_videos.md](../../../bilibili-API/docs/video_ranking/precious_videos.md) | 入站必刷视频 | GET | — | `api.bilibili.com/x/web-interface/popular/precious` |
| [ranking.md](../../../bilibili-API/docs/video_ranking/ranking.md) | 视频排行榜 | GET | 请求头 User-Agent 非敏感字符串 | `api.bilibili.com/x/web-interface/ranking/v2` |

## vip/（4 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [action.md](../../../bilibili-API/docs/vip/action.md) | 大会员操作 | POST | Cookie (SESSDATA) | `api.bilibili.com/x/vip/privilege/receive`<br>`api.bilibili.com/x/vip/experience/add` |
| [center.md](../../../bilibili-API/docs/vip/center.md) | 大会员中心 | GET | Cookie | `api.bilibili.com/x/vip/web/vip_center/combine`<br>`api.bilibili.com/x/vip_point/homepage/combine`<br>`api.bilibili.com/x/vip_point/list` |
| [clockin.md](../../../bilibili-API/docs/vip/clockin.md) | 大会员签到 | POST | Cookie | `api.bilibili.com/pgc/activity/score/task/sign` |
| [info.md](../../../bilibili-API/docs/vip/info.md) | 大会员信息 | GET | Cookie | `api.bilibili.com/x/vip/privilege/my`<br>`api.bilibili.com/x/vip/privilege/receive` |

## wallet/（1 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [info.md](../../../bilibili-API/docs/wallet/info.md) | 基本信息 | POST | Cookie | `pay.bilibili.com/paywallet/wallet/getUserWallet` |

## web_widget/（4 份）

| 文件 | 标题 | 请求方式 | 认证 | 端点 |
| --- | --- | --- | --- | --- |
| [404_manga.md](../../../bilibili-API/docs/web_widget/404_manga.md) | 404页漫画收集 | — | — | `api.bilibili.com/x/activity/operation/list` |
| [banner.md](../../../bilibili-API/docs/web_widget/banner.md) | 横幅轮播图 | GET | Wbi 签名 (可选) | `api.bilibili.com/x/web-show/region/banner` |
| [header.md](../../../bilibili-API/docs/web_widget/header.md) | 首页横幅头图 | GET | — | `space.bilibili.com/6823116`<br>`api.bilibili.com/x/web-show/page/header` |
| [zone_upload.md](../../../bilibili-API/docs/web_widget/zone_upload.md) | 分区当日投稿数 | GET | — | `api.bilibili.com/x/web-interface/online` |
