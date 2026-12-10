# 界面一致性审查报告（2026-12-09）

> 审查对象是 2026-12-09 的工作区现状：`main` 的 `50d7af07` 加上当时未提交的改动（`FileBrowserActivity`、`PlayerActivity`、`SettingGroupActivity`、`activity_player.xml`、`strings.xml` 等）。审查全程只读，未修改任何代码。
> 证据行号按审查当时的文件状态；这些文件后续再改，行号会漂移。
> 每条发现都标了建议档：**可补充**（仓里已有现成做法，补上即可）、**需拍板**（取舍要人定）、**不建议**（现状合理，或改动收益不抵成本）。

## 1 结论摘要

### 1.1 总体

本次审查覆盖 16 个界面族，分 11 个专题（弹窗与输入、列表项交互、列表加载与状态、设置、详情页、内容卡片与互动入口、缓存与下载、顶栏与导航、文案与术语、视觉系统、播放器），逐页对照源码与 `docs/agents/dev-conventions.md` 的界面约定。

- 共 **264 条发现**：高 27 / 中 142 / 低 95；另有 10 条与其他专题重复，只在首次出现处保留正文、另一处留指针。
- 建议档：**可补充 175 / 需拍板 81 / 不建议 8**。
- 27 条高危已逐条打开源码复核（证据行号属实）；主审另外独立核出一批结论、并证伪了一条草稿发现，见第 4 节。

一句话结论：**问题不在某个单点 bug，而在「同一个交互在五处各写一套」**。相似页面靠复制改写而不是复用同一套基础设施，于是孪生页面常常一半修了一半没修——列表加载的失败收尾（LL 组 7 条高危里占 5 条）、长按后是否抑制点击（4 个以上适配器各写各的）、破坏性操作的后果与配色（视频删文件 / 番剧只清状态、4 处漏标危险色）都是这个形态。

### 1.2 按专题分布

| 小节 | 专题 | 高 | 中 | 低 | 实条 | 指针 | 可补充 | 需拍板 | 不建议 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 3.1 | 弹窗与输入（D） | 4 | 15 | 7 | 26 | 0 | 16 | 9 | 1 |
| 3.2 | 列表项交互（L） | 3 | 12 | 6 | 21 | 0 | 10 | 10 | 1 |
| 3.3 | 列表加载与状态（LL） | 7 | 16 | 5 | 28 | 0 | 20 | 7 | 1 |
| 3.4 | 设置（S） | 2 | 7 | 11 | 20 | 2 | 16 | 4 | 0 |
| 3.5 | 详情页（E） | 2 | 21 | 6 | 29 | 1 | 20 | 9 | 0 |
| 3.6 | 内容卡片与互动入口（R） | 2 | 12 | 12 | 26 | 0 | 16 | 10 | 0 |
| 3.7 | 缓存与下载（K） | 1 | 17 | 10 | 28 | 2 | 17 | 11 | 0 |
| 3.8 | 顶栏与导航（T） | 0 | 7 | 9 | 16 | 2 | 11 | 5 | 0 |
| 3.9 | 文案与术语（C） | 3 | 17 | 10 | 30 | 0 | 25 | 5 | 0 |
| 3.10 | 视觉系统（V） | 1 | 9 | 10 | 20 | 3 | 13 | 4 | 3 |
| 3.11 | 播放器（P） | 2 | 9 | 9 | 20 | 0 | 11 | 7 | 2 |
| 合计 | — | 27 | 142 | 95 | 264 | 10 | 175 | 81 | 8 |

### 1.3 最该先处理的 10 组

挑选口径：用户一定会遇到，且修复方式在仓里已经现成（另一处已修、已有共享工具或只差一个参数）。同一根因的条目合成一组。

| 编号 | 问题 | 为什么先处理 | 建议档 |
| --- | --- | --- | --- |
| K1 | 详情页长按「缓存」：视频直接删文件且无二次确认，番剧只清状态 | 唯一会丢用户已下载数据的高危；两侧语义相反，用户无法预期 | 需拍板 |
| LL1 + LL6 | 珍贵视频页、排行榜页请求失败后顶部永久转圈、下拉被挡、触底不再加载 | 同一 bug 三处；孪生页 `PopularActivity.kt:115-124` 已修并留注释，照搬即可 | 可补充 |
| LL3 | 私信页「加载更多」异常后不复位 `isLoadingMore`，一次异常即永久锁死 | 一行复位；用户滑到顶再也看不到更早的消息 | 可补充 |
| LL4 | 会话列表页加载成功后永远无法下拉刷新（只有失败过才打开） | 成功路径少写一个 `isEnabled = true`；用户没有手动刷新入口 | 可补充 |
| LL7 | 用户空间四个 tab 只有「投稿」能下拉刷新，动态 / 收藏夹 / 文章失败后空白且无重试 | 一次网络抖动后三个 tab 只能退出重进 | 需拍板 |
| L1 + R2 | 长按弹完菜单，松手仍跳进详情页（历史、UP 投稿、文章列表等 4 个以上适配器） | `VideoCardHolder.kt:83-100` 的抑制标记现成，抽成共享的 `attachLongPress` 即可 | 可补充 |
| R1 | 追番 / 影视动态在动态流里只剩一块空白，没有卡片 | 接口已解析出 `VideoCard`，只差一个渲染分支 | 可补充 |
| E1 | 动态详情页「分享」按钮可见，但点击与长按都没有任何反应 | 可见入口必须有响应；用户会当成卡死 | 可补充 |
| S1 | 设置搜索里「最大同时下载数」「默认缓存质量」两条点进去是空页 | 索引项与页内文案对不上，删掉两条索引即愈 | 可补充 |
| D3 | 4 处破坏性菜单项漏标 `danger`，用户看不到危险色 | 纯参数补齐，两套风格下都生效 | 可补充 |

其余 17 条高危（LL2、LL5、L2、L3、E2、D1、D2、D4、S2、C1–C3、V1、P1、P2）见各自小节。其中 P1（播放器内选清晰度没有登录 / 大会员锁态）与 C2（未登录提示至少 9 种）影响面同样很大，只是不属于「仓里已有现成做法」这一档，要先定策略再动手。

### 1.4 贯穿全仓的主线

- **同族页面各写一套**：列表页的下拉刷新 / 触底加载 / 空态 / 失败重试至少四套实现（LL9 触底判定四套、LL13 空态重试有无不一、LL17 稍后再看页三样全无），所以同一类失败在 A 页已修、在 B 页永久转圈（LL1 / LL6）。
- **长按与多选入口不统一**：长按后是否抑制补发点击（L1、R2）、长按管理入口是否被旧监听覆盖（L2）、进入多选有四种方式（L3）、多选操作条三套形态（K9）、排序入口四套（L11）。
- **可见但无效、或者反过来不可见的入口**：E1 分享按钮无反应、R1 追番动态空白、S1 索引指向空页、S2 搜索跳页不滚动也不高亮、S7 整页设置项搜不到、R6 「共 N 张图片」角标永不显示、P1 清晰度锁态能力全仓无人调用。
- **危险操作的后果与提示不一致**：K1 视频删文件 / 番剧只清状态、D3 漏标危险色、D4 退出登录用「再点一次」toast、D5 非破坏性操作吃到默认危险色。
- **文案与术语不统一**：缓存 / 下载两套叫法并在同一链路内混用（C1、K17）、未登录提示至少 9 种而统一函数已被 20+ 处绕过（C2）、万 / 亿四套格式化且热搜 ≥1 亿显示成「10000.0万」（C3）。
- **视觉 token 落地不全**：设置行字号在同一列表内一半写死一半走主题属性（V1）、四个页面顶栏不走共享样式（T8，S6 / V9 与之同源）、本地视频卡没跟上卡片收窄（R14）、大卡角标边距 3dp 而其它卡 2dp（R18）。
- **弹窗有两套实现，外加死代码**：输入弹窗两套（D1）、提示弹窗两套且 11 处走整页 Activity（D2）、`InputDialogActivity` 7 处 / `ListDialogActivity` 1 处尚未迁移（4.4）、`ConfirmDialogActivity` 已注册却无启动点（4.3）。

## 2 范围与方法

### 2.1 范围

- 仓库：ReBiliClient（RE:哔哩终端），`main` 分支，审查基线 commit `50d7af07`。工作区另有未提交改动，本次审查只读、未触碰。
- 覆盖全部 16 个界面族：设置、视频、用户、播放器、搜索、消息、基类、动态、伪装、直播、回复、反馈、笔记、文章、投票、文件。
- 只看公开侧 `app/src/main/java/com/RobinNotBad/BiliClient/**` 与 `app/src/main/res/**`。`private/` 不在范围内，本报告不含任何私有侧细节。
- 审查对象是「相似界面之间的操作逻辑与视觉是否一致、功能是否缺失」，不是单页 bug 排查，也不评价功能本身的取舍。

### 2.2 判定基线

- `docs/agents/dev-conventions.md`：界面、弹窗、文案、顶栏、列表、图标、暗亮模式的硬约定。
- 约定里写明的刻意差异不算问题：一级菜单页 `RefreshMainActivity` 与二级页 `RefreshListActivity` 的顶栏差异、伪装页刻意不继承 `BaseActivity`、播放器是原生 `Activity`、按钮多行仅三处例外、操作条 4 个 token 等。

### 2.3 方法

1. 11 个专题并行只读审查（弹窗与输入、列表项交互、列表加载与状态、设置、详情页、内容卡片与互动入口、缓存与下载、顶栏与导航、文案与术语、视觉系统、播放器）。每条发现必须同时读过两侧代码并给出 `文件:行`。
2. 主审逐条复核全部 27 条高危项（证据行逐个打开核对）；中危项抽样 30 条，22 条属实、8 条部分不成立，均已按复核结论改写，没有「不成立」或「无法核实」。
3. 跨专题重复项合并为一条主条目、其余留指针，共 9 组；相关但不重复的条目互相注明，共 4 组。
4. 每条统一写「证据 / 差异 / 影响 / 建议 / 置信」。建议三档：可补充、需拍板、不建议。

### 2.4 置信口径

| 写法 | 含义 |
| --- | --- |
| 已核实 | 两侧代码都读过，行号经主审或抽样复核 |
| 已核实（主审已复核） | 主审亲自打开行号核对过 |
| 抽样复核属实 | 中危项抽样复核过 |
| 含「推测」字样 | 机制已核实、可见后果未上真机，属 L2 人工验收范围 |

### 2.5 局限

- 全部结论来自静态代码阅读，没有上真机或模拟器；视觉类结论（字号、圆角、间距的实际观感）未经 L2 人工验收。
- 未提交的工作区改动按现状阅读，没有单独区分。
- 草稿缺「影响」行的条目，汇编时从「差异」直接推出一句实质影响，不引入新事实、新行号、新发现（见 4.11）。

## 3 发现（按专题）

### 3.1 弹窗与输入（D）

#### 高危

##### D1 输入类弹窗有两套实现，「新建文件夹 / 新建分组」在不同页面形态完全不同

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/file/FileBrowserActivity.kt:400`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/file/FileBrowserActivity.kt:608` —— `TerminalDialog.input`（多行 3~6 行、13sp、圆角+描边、调用方给 maxLength、空输入不关窗、按钮排布跟随 `DIALOG_BUTTON_ROW`）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1190`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1452`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1476`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:337`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:364`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:558`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:590` —— `InputDialogActivity`（`app/src/main/res/layout/activity_input_dialog.xml` 单行 48dp、14sp、纯色无描边无圆角、`maxLength=30` 写死、空串先 finish 再 toast、按钮恒纵向）
- **差异**：输入框样式、行数、字号、长度上限来源、空输入处理、按钮排布、标题字号（15/16sp vs 17sp）全部不同；两套各自被 3~8 个页面使用
- **影响**：同一个「输入一个名字」动作，在文件浏览器是圆角多行弹窗，在缓存/关注页是整页单行框；新建分组的长度上限在动态页走 `FollowApi.TAG_NAME_MAX_LENGTH`、在关注页被布局写死 30
- **建议**：需拍板 —— 把 8 个 `InputDialogActivity` 调用点迁到 `TerminalDialog.input`，还是给 `InputDialogActivity` 补 maxLength extra + 输入框样式对齐
- **置信**：已核实（主审已复核）

##### D2 「提示一句话 + 知道了」有两套实现，11 处走整页 Activity

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/MsgUtil.java:334` → `app/src/main/java/com/RobinNotBad/BiliClient/activity/DialogActivity.kt`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/DialogActivity.kt:77-78` 返回键空实现关不掉；标题 17sp 居中、卡片 14sp 居中、整行宽 MaterialButton）；设置侧的同一件事在 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:185`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:190` —— `MsgUtil.showDialog(...)`，实际起的是 DialogActivity（`app/src/main/java/com/RobinNotBad/BiliClient/util/MsgUtil.java:345-355`）。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:683` `alert` —— 全仓仅 2 处调用（`app/src/main/java/com/RobinNotBad/BiliClient/activity/file/FileBrowserActivity.kt:543`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/BangumiInfoFragment.kt:854`）；同一文件 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:148` 用的是 `TerminalDialog.singleChoice`，设置族其余页面一律 TerminalDialog（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/KeyBindingActivity.kt:216`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:490`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1011`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1043`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1583`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1707`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1821`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1854`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1880`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingSkipActivity.kt:184`）
- **差异**：15 个 `MsgUtil.showDialog` 调用点里只有 4 处真需要倒计时（`app/src/main/java/com/RobinNotBad/BiliClient/api/AppInfoApi.java:55`、`app/src/main/java/com/RobinNotBad/BiliClient/api/AppInfoApi.java:59`、`app/src/main/java/com/RobinNotBad/BiliClient/api/AppInfoApi.java:62`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:311`），其余 11 处是纯提示却也走整页 Activity；「登录态失效」这一件事在 5 个页面（`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/send/SendDynamicActivity.kt:241`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:376`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:597`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditUserInfoActivity.kt:59`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditProfileActivity.kt:90`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditSignActivity.kt:75`）都是整页弹窗；播放器选择页同一个文件里两种实现并存
- **影响**：同一句提示，有的页面能点空白/返回键关掉，有的只能点「知道了」；整页 Activity 还带进出场动画与独立任务栈
- **建议**：可补充 —— 把 `wait_time<=0` 的 11 处迁到 `TerminalDialog.alert`，保留 4 处倒计时（设置侧那两处是 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:185`、`:190` 换成 `TerminalDialog.confirm`）
- **置信**：已核实（主审已复核；调用点数已核，倒计时 4 处未逐处核）

（与 S16 同一件事）

##### D3 破坏性菜单项漏标 `danger`（4 处）

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1258`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:328`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:542`（含「拆散文件夹」的菜单未传 `danger`）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardMenu.kt:138`（含「屏蔽作者」的菜单未传 `danger`）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1299-1304`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:461`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:356`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:209`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:329`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:802`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/PrivateMsgAdapter.kt:423`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/PrivateMsgSessionsAdapter.kt:295`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:884`、`app/src/main/java/com/RobinNotBad/BiliClient/util/view/QuickPhrasePicker.kt:46` 均已标
- **差异**：`docs/agents/dev-conventions.md:89-95` 要求破坏性项必须进 `danger`，这 4 处漏标；缓存页同一文件内「删除视频」标了、「拆散文件夹」没标
- **影响**：用户在这些菜单里看不到危险色，误点「拆散文件夹」「屏蔽作者」缺预警（两套风格下都成立，`errorColor` 随主题）
- **建议**：可补充 —— 4 处补 `danger`
- **置信**：已核实（主审已复核）

##### D4 退出登录用「再点一次」toast，不是确认弹窗

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/MySpaceActivity.kt:135-165` —— 首次点击只 toast「再点一次退出登录！」（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/MySpaceActivity.kt:162`），第二次直接注销并 `finish()`；`confirmLogout`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/MySpaceActivity.kt:44` 声明）在 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/MySpaceActivity.kt:163` 只翻转一次，无超时、离开页面再回来也不复位；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/login/AccountSwitchActivity.kt:243`（删除账号）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1864`（删除视频）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:999`（取消收藏）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:839`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:446` 等破坏性操作都用 `TerminalDialog.confirm`
- **差异**：全仓唯一不用 confirm 的破坏性操作；且「再点一次」状态永久保持，间隔任意久的第二次点击都会直接退出
- **影响**：用户误触一次后，任何一次后续点击都会登出；无弹窗二次确认，也看不到「会清掉本地登录态」的说明
- **建议**：需拍板 —— 改成 `TerminalDialog.confirm`，或保留连点但加超时复位
- **置信**：已核实（主审已复核）

#### 中危

##### D5 非破坏性操作吃到 `confirm` 默认危险色

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/file/FileBrowserActivity.kt:488`（安装字体）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1707`（解除屏蔽）—— 未传 `confirmIsDanger`，落到 `app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:551` 的默认 `true`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:508`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:1404`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:202`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageActivity.kt:201`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/feedback/FeedbackDetailActivity.kt:241`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/AboutActivity.kt:196` 都显式传 `confirmIsDanger=false`；另有 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1368`（迁移到本应用）用默认危险色，但迁移会删源目录（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1392-1399`）
- **差异**：同类「新增 / 恢复」动作里 6 处显式关掉危险色，2 处漏传而吃到默认 `true`；迁移那处是否有意未注明
- **影响**：「安装字体」「解除屏蔽」这类新增/恢复动作显示红色确认键，误导为会丢数据
- **建议**：可补充 —— 两处补 `confirmIsDanger=false`；迁移那处需拍板
- **置信**：已核实（主审已复核）

##### D6 「选一个目标」有四种弹窗形态

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1967` → `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2722` `ListDialogActivity`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/ListDialogActivity.kt:25` 用 `android.R.layout.simple_list_item_1` 系统行）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:898`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:960`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:496` 用 `TerminalDialog.menu`；`app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1246` 用 `TerminalDialog.singleChoice`
- **差异**：行样式（系统默认行 vs `app/src/main/res/layout/item_dialog_terminal.xml` 的 13sp/44dp/`selectableItemBackground`）、标题字号（17sp vs 15/16sp）、是否走 `DialogSizing` 预算都不同
- **影响**：缓存页「移动到文件夹」看起来像另一个 App 的界面（系统行文字色是否跟随两套风格属推测）
- **建议**：需拍板 —— 是否把 `ListDialogActivity` 换成 `TerminalDialog.menu`/`singleChoice`
- **置信**：已核实（行色跟随主题一点为推测）

##### D7 「排序选择」有三种形态

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1092` —— `TerminalDialog.menu`，方向写进文案、点当前档位切方向（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1082-1085` 注释）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchActivity.kt:767`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:733`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:240` 用 `singleChoice`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserVideoFragment.kt:264` 用 `singleGroupChoice`
- **差异**：同一个「选排序」动作，缓存页用 `menu` 且靠二次点击切方向，其余页面用 `singleChoice` / `singleGroupChoice` 选中即关窗
- **影响**：缓存页排序需二次点击才切方向，与其余页面「选中即关窗」手感不同
- **建议**：需拍板 —— 缓存页方向切换确需二次点击；是否给菜单项加当前态标记
- **置信**：已核实

##### D8 选择类用 `menu` 还是 `singleChoice` 没有成文规则

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/send/SendDynamicActivity.kt:371`（定时发布档位）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:443`（加入分组）—— 选择类用 `menu`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1496`、`app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1510`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchActivity.kt:767`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:733` —— 选择类用 `singleChoice`；`docs/agents/dev-conventions.md:89-95` 只规定「不许裸写 Builder」
- **差异**：两处确有理由（含「自定义时间…」「新建分组」动作项、需显示「（已加入）」），但 `docs/agents/dev-conventions.md:89-95` 没写 menu / singleChoice / actionList / Sheet 的分工
- **影响**：没有成文规则时，同一个选择类需求在不同页面会各选各的弹窗类型（见 D6、D7）
- **建议**：可补充 —— 在 `docs/agents/dev-conventions.md` 弹窗节补分工：含动作项或需二次点击 → menu；纯单选且要回显当前项 → singleChoice；一句正文+多条动作 → actionList
- **置信**：已核实

##### D9 短视频收藏夹选择不预选当前夹

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1246` —— `singleChoice(..., 0)`，`checked` 硬写 0；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1259` 已有 `favouriteFolderId`；`app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1510`（清晰度）用 `values.indexOf(current.currentQuality)` 正确回显
- **差异**：同一文件里清晰度选择回显当前项，收藏夹选择恒定落在第 0 项
- **影响**：短视频收藏时看不出当前收藏在哪个夹，容易重复收藏到别的夹
- **建议**：可补充 —— `checked = folders.indexOfFirst { it.mediaId == favouriteFolderId }`
- **置信**：已核实

##### D10 输入校验失败后的处理有四种

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:4256-4259` —— 解析失败后重开弹窗并带回原文本（全仓唯一）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:464-479`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/file/FileBrowserActivity.kt:399-413`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/file/FileBrowserActivity.kt:606-631`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/send/SendDynamicActivity.kt:399-414`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:6652-6656`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1582-1600` —— 只 toast，弹窗已关，用户重敲；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1011-1016` 交给下游校验
- **差异**：同一类「输入不合法」有四种收尾：失败重开并带回原文本、关窗后只 toast、交给下游校验、压根不校验
- **影响**：手表上重敲一段路径/分组名/内测码成本高；同一个播放器里自定义倍速会保留、无极调音不会
- **建议**：需拍板 —— 是否统一「失败重开并带回原文本」，或给 `TerminalDialog.input` 加 `onInvalid` 钩子
- **置信**：已核实

##### D11 `UserDynamicAdapter` 的注释与实现不符

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:473` 注释写「本地预校验失败不关窗、不回调：分组名太长的提示就在输入框上方弹一下」；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:671-672` —— `input` 的确认键先 `sheet.dialog.dismiss()` 再 `onConfirm(text)`
- **差异**：注释描述的「校验失败不关窗」在 `TerminalDialog.input` 里没有对应实现
- **影响**：后来者按注释以为校验失败不会关窗，实际会先关窗再回调
- **建议**：可补充 —— 改注释，或按注释实现「校验失败不关窗」
- **置信**：已核实

##### D12 弹窗文案 9 行 / 7 条不同文案在 `strings.xml` 与 `UiText` 映射里都查不到

- **证据**：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:434`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:443`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:92`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:101`（与前者同两句文案）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:6645`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1381`、`app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1246`、`app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1262`、`app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1507`；约定 `docs/agents/dev-conventions.md:115-118` 要求用户可见文案一律进 `strings.xml`
- **差异**：这 9 行 / 7 条不同文案在 `app/src/main/res/values/strings.xml` 与 `app/src/main/java/com/RobinNotBad/BiliClient/util/UiText.kt` 的映射里都查不到；其中 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1381`、`app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1262`、`app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1507` 实为 `MsgUtil.showMsg` 的 toast 文案，不是弹窗文案。另有 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:600` 的「确定删除「%1$s」吗？…」**有**资源（`app/src/main/java/com/RobinNotBad/BiliClient/util/UiText.kt:874` 映射到 `R.string.uitext_followusersactivity_021`，资源在 `app/src/main/res/values/strings.xml:3129`，`UiText.fmt` 运行时走的就是资源），只是仍写字面量，不算「查不到」。硬编码规模按口径数：按「`TerminalDialog.<fn>(` 到括号闭合的窗口内取含 CJK 的字符串字面量」数到 126 个窗口 / 45 个含硬编码中文 / 105 条字面量；按文件数到窗口 5/7/4/2/3、字面量 13/16/9/7/7（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt`，顺序同前）
- **影响**：这些文案不进资源就无法统一改写与翻译，`SettingText` / `UiText` 的映射也兜不住它们；投币那两句还在正文里夹带「点空白处取消」（见 D19）
- **建议**：可补充 —— 按「改到哪块顺手迁」，优先迁这 9 行 / 7 条查不到的
- **置信**：已核实（清单与两种计数口径经主审抽样复核后重写）

##### D13 确认/取消按钮文字不统一

- **证据**：删除类用默认「确定」：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:375`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:449`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:446`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:839`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/PrivateMsgSessionsAdapter.kt:352`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/vote/VoteInfoActivity.kt:337`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:490`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/StorageActivity.kt:141`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/StorageActivity.kt:162`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/StorageActivity.kt:183`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:146`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:225`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/login/AccountSwitchActivity.kt:243`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/FeedbackActivity.kt:379`；删除类用「删除」：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:613`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:597`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2432`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:574`（`app/src/main/res/values/strings.xml:1415`）、`app/src/main/java/com/RobinNotBad/BiliClient/util/view/QuickPhrasePicker.kt:62`（`app/src/main/res/values/strings.xml:4148`）；取消收藏单条是「确定」（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:999`）而批量是「删除」（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:613`）；取消按钮两种来源：默认 `UiText.of("取消")`（`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:550`）与 `R.string.btn_cancel`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:375`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:449`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:193`、`app/src/main/java/com/RobinNotBad/BiliClient/util/view/QuickPhrasePicker.kt:81`，`app/src/main/res/values/strings.xml:1170`）
- **差异**：同样是删除，确认键有的用默认「确定」、有的用「删除」；同一个收藏夹里单条取消收藏用「确定」、批量用「删除」；取消键有的走 `UiText.of("取消")`、有的走 `R.string.btn_cancel`
- **影响**：同一类破坏性操作在手表小屏上的确认键文案不统一，用户无法凭文案判断这步是不是删除
- **建议**：需拍板 —— 删除类统一「删除」还是「确定」；取消统一走 `btn_cancel`
- **置信**：已核实

##### D14 四个 Activity 型弹窗标题写死 17sp，且不走 `DialogSizing` 预算

- **证据**：A 侧 `app/src/main/res/layout/activity_dialog.xml:22`、`app/src/main/res/layout/activity_confirm_dialog.xml:22`、`app/src/main/res/layout/activity_input_dialog.xml:22`、`app/src/main/res/layout/activity_list_dialog.xml:18` —— `android:textSize="17sp"`；B 侧 `app/src/main/res/layout/layout_dialog_terminal.xml:30` 用 `@dimen/text_title`（`app/src/main/res/values/dimens.xml:23`=15sp、`app/src/main/res/values-w300dp/dimens.xml:6`=16sp）
- **差异**：同类弹窗标题字号不同，且 Activity 型不随屏幕档位变化；四个 Activity 弹窗都不进 `DialogSizing.plan` 的 6 档预算，靠 `RotaryScrollView`（3 个）/ `ListView` 内部滚动（1 个）兜底
- **影响**：小屏（<200dp）上 Activity 弹窗标题比 TerminalDialog 大 2sp；内容超长时裁切行为不同（`app/src/main/res/layout/activity_list_dialog.xml` 根不是 ScrollView）
- **建议**：可补充 —— 标题改 `@dimen/text_title`
- **置信**：已核实（抽样复核属实）

##### D15 缓存两页的菜单标题硬截断 12 字，其它弹窗走跑马灯

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1218`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:322` —— `menuTitle()` 超过 12 字截断加「…」；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardMenu.kt:138`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:850`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:880` 传完整标题，靠 `app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:866`、`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:916` 的 `applyTitleMarquee`（开关 `SettingsKeys.DIALOG_TITLE_MARQUEE`，默认开）
- **差异**：缓存两页在进弹窗前就把标题截到 12 字，其余页面把完整标题交给 `applyTitleMarquee`
- **影响**：长文件名在缓存菜单里永远看不到全名，关掉跑马灯设置也无效
- **建议**：可补充 —— 去掉 `menuTitle`，或给它加同一开关
- **置信**：已核实（抽样复核属实）

##### D16 `InputDialogActivity` 的错误提示行是死代码

- **证据**：A 侧 `app/src/main/res/layout/activity_input_dialog.xml:49-50` —— `textError`（11sp、`?attr/colorError`、默认 gone），代码里从不 `setText`/显示，`error_color` extra 无调用方传（`app/src/main/java/com/RobinNotBad/BiliClient/activity/InputDialogActivity.kt:27`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/InputDialogActivity.kt:41`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/InputDialogActivity.kt:44`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/InputDialogActivity.kt:52`，全类无 setText、无置 VISIBLE）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:342`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1452` 附近 —— 名称非法只 `MsgUtil.showMsg` toast
- **差异**：布局里留了错误提示行与 `error_color` extra，实现里从不使用，非法输入一律走 toast
- **影响**：输入非法时的提示形态与其它弹窗不一致，且布局里的死代码会误导后来者以为已有行内报错
- **建议**：可补充 —— 接上 `textError` 或删掉这行
- **置信**：已核实（抽样复核属实）

##### D17 `ConfirmDialogActivity` 是死代码，且沿用已被废弃的按钮排布

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/ConfirmDialogActivity.kt:11` —— 全仓无任何调用方（只命中清单 `app/src/main/AndroidManifest.xml:676`、布局 `tools:context`、类自身）；B 侧 `app/src/main/res/layout/activity_confirm_dialog.xml` 仍是「横向右对齐两个窄 TextButton」，而 `app/src/main/res/layout/activity_input_dialog.xml:53-62` 注释记载该排布因 #54/#161/#125「点取消却是删除」被废弃
- **差异**：这个 Activity 无人启动，却还在清单里注册，并保留着已被废弃的横向按钮排布
- **影响**：无人使用，但会误导后来者照抄
- **建议**：可补充 —— 删除该 Activity + 布局 + 清单条目，或加注释标注废弃
- **置信**：已核实（主审独立核到同一结论）

##### D18 `DialogActivity` 倒计时文案硬编码，且 `wait_time` 传法有两种

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/DialogActivity.kt:35`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/DialogActivity.kt:43`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/DialogActivity.kt:45` —— `"知道了($waitTime s)"` 与 `UiText.of("知道了")` 硬编码；B 侧按钮默认文字来自 `app/src/main/res/values/strings.xml:2206` `uitext_dialogactivity_001`；调用点里 8 处显式传 `wait_time=-1`（如 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:185`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:190`），3 处不传（`app/src/main/java/com/RobinNotBad/BiliClient/api/AppInfoApi.java:98`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:1281`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:1283`）
- **差异**：倒计时格式与「知道了」硬编码在代码里，按钮默认文字却有资源；`wait_time` 有的显式传 -1、有的不传
- **影响**：倒计时文案改不了资源也无法本地化；`wait_time` 两种传法并存，看代码得逐处确认默认行为
- **建议**：可补充 —— 倒计时格式进 `strings.xml`；统一不传或统一传 -1
- **置信**：已核实

##### D19 投币弹窗把「点空白处取消」写进正文，其它弹窗用提示行

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:434`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:443`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:92`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:101` —— 文案里带「点空白处取消」；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:126` —— `menu` 统一 `setHint("点空白处取消")`，提示行本身可点即 dismiss（`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:1418-1424`）
- **差异**：同一句操作提示，投币弹窗写进正文，`TerminalDialog.menu` 用独立的提示行
- **影响**：正文里的提示与正文混在一起，改文案要逐处改；提示行本身可点即 dismiss 的行为在投币弹窗里没有对应入口
- **建议**：可补充 —— 改用 `setHint`
- **置信**：已核实

#### 低危

##### D20 长短视频的清晰度/倍速形态不同，短视频没有自定义倍速

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1496`、`app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1510` —— 倍速（6 档）与清晰度都用 `TerminalDialog.singleChoice`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt` 只有 4 处 `TerminalDialog` 调用（`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:4247` 自定义倍速 input、`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:6642` 无极调音 input、`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:6175`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:6450` actionList），清晰度走内嵌面板 `showQualitySelectorCard()`，倍速走 seekbar + 长按自定义（0.25~4.0）
- **差异**：两套播放器的清晰度与倍速入口形态不同，短视频只有 6 档预设、没有自定义倍速
- **影响**：同一个「调倍速」在长视频里能自定义，短视频里只能选 6 档
- **建议**：需拍板 —— 两套播放器 UI 本就独立，是否补短视频自定义倍速
- **置信**：已核实

##### D21 进度类弹窗只有 1 处，其余耗时操作用 toast

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1043` —— 全仓唯一 `TerminalDialog.progress`（字体下载，带 `onCancel`）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1381`「正在迁移...」、`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:316`「正在发送…」、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditUserInfoActivity.kt:54`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditProfileActivity.kt:86`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditSignActivity.kt:70`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/MySpaceActivity.kt:140` —— 都是 `MsgUtil.showMsg` toast
- **差异**：全仓只有字体下载有进度弹窗，迁移 / 发送 / 改资料这类耗时操作一律 toast
- **影响**：耗时操作没有进度反馈，用户只能干等或重复点击
- **建议**：需拍板 —— 是否给迁移/发送加 `progress`，或明确「短任务用 toast」
- **置信**：已核实

##### D22 `TerminalDialog.input` 的默认按钮文字「发送」无人使用，KDoc 已过时

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:633` —— `confirmText = UiText.of("发送")`；`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:622` KDoc 写「场景：反馈详情页的「追加说明」」；B 侧 13 个 `input` 调用点全部自定义 `confirmText`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/feedback/FeedbackDetailActivity.kt:44-45`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/feedback/FeedbackDetailActivity.kt:165` 已改为跳 `WriteReplyActivity` 追加说明
- **差异**：默认按钮文字与 KDoc 描述的场景都已没有调用方使用
- **影响**：后来者照 KDoc 找不到对应场景，默认「发送」若被新调用点沿用会与其它弹窗的「确定」不一致
- **建议**：可补充 —— 默认值改「确定」并更新 KDoc
- **置信**：已核实

##### D23 搜索弹窗文案的资源键跨文件借用

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:194-195` —— 借 `R.string.fav_port_search_confirm` / `fav_port_search_cancel`，title/hint 用自己的 `fav_port_history_search_*`；B 侧 `app/src/main/res/values/favorite_port_strings.xml:47-55` 没有 `_confirm`/`_cancel`；`app/src/main/res/values/follow_port_strings.xml:14-25` 没有 `_cancel`，`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:193` 改用 `R.string.btn_cancel`
- **差异**：历史页的搜索弹窗按钮键借自收藏夹端口的资源文件，而该文件里并没有这两个键
- **影响**：改收藏夹端口的按钮文案会连带改掉历史页的搜索弹窗
- **建议**：可补充 —— 各页补齐自己的 `_confirm`/`_cancel` 键
- **置信**：已核实

##### D24 单条目菜单再接确认弹窗，用户要连点两次

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1271`（只有「迁移到本应用」一项 → `confirmMigrate`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:542`（只有「拆散文件夹」一项 → `confirmBatchDisband`）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1864`（删除视频）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:999`（取消收藏）—— 菜单多项时点完直接 confirm
- **差异**：菜单只有一项时也要先弹菜单再弹确认，多项菜单则是点完直接确认
- **影响**：单条目菜单让用户多点一次，手表上两次弹窗连着出
- **建议**：可补充 —— 单条目时跳过菜单直接 confirm
- **置信**：已核实

##### D25 通用多选/分组单选组件几乎没人用

- **证据**：A 侧 `TerminalDialog.multiChoice` 仅 1 处（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:420-435`）、`multiGroupChoice` 0 处、`singleGroupChoice` 仅 1 处（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserVideoFragment.kt:264`）；B 侧 `docs/review/fix-progress.md:472-475` 记 26.12.05 已把多选抽成通用组件（弹窗层 + 页面层 `SelectionStyle`/`SelectionAdapter`）
- **差异**：通用组件已抽好，但弹窗层只有 1~2 处调用，页面层多选仍各写一套（见 L15）
- **影响**：通用组件的维护成本已经付出，收益只覆盖一两处
- **建议**：需拍板 —— 是否继续推广到其它批量操作
- **置信**：已核实

##### D26 `actionList` 的 4 个调用点都没传 `danger`

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:6175`（含「退出」）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:6450`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:462`、`app/src/main/java/com/RobinNotBad/BiliClient/util/PlaybackKeepAliveGuide.kt:152`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:137` 的 `actionList` 有 `danger: Set<Int>` 参数，但全仓无调用点使用
- **差异**：`actionList` 提供了危险色参数，4 个调用点都没用
- **影响**：`danger` 参数当前没有调用方，属未使用的接口面
- **建议**：不建议 —— 退出播放器不涉及数据破坏，标危险色反而噪音
- **置信**：已核实

#### 已核实一致

- 破坏性确认弹窗一致：删除视频/取消收藏/删除账号/删除评论/删除动态/删除会话/删除投票/清空缓存/清空历史/批量删除下载/移除屏蔽关键词/删除快捷短语都用 `TerminalDialog.confirm` + 危险色（除 D3 的 4 处菜单漏标）。
- 取消订阅在 4 个页面完全一致：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:344`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubscriptionListActivity.kt:202`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubSeasonDetailActivity.kt:147`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:348`。
- 收藏夹长按菜单 danger 标注正确：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:884` 由 `actions[it].danger` 推出，`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:850` 只读夹无破坏性项。
- 外放提醒 `actionList` 两处结构一致：`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:6436-6486` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:448-491`。
- 三处「搜索中」输入 + 菜单结构一致：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:184-211`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:182-213`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:1248-1279`。
- 投币弹窗两处一致：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:431-443` 与 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:89-101`。
- 四个 Activity 型弹窗都继承 `BaseActivity`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/ConfirmDialogActivity.kt:11`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/DialogActivity.kt:15`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/InputDialogActivity.kt:16`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/ListDialogActivity.kt:12`），主题由 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:143-149` 统一覆盖。
- 业务代码 0 处直接构造 `Sheet`、0 处裸 `AlertDialog.Builder`/`PopupWindow`/`PopupMenu`/`BottomSheet`/`DialogFragment`。
- 弹窗按钮区一律在滚动区外、整行宽纵向堆叠：`app/src/main/res/layout/layout_dialog_terminal.xml:56-58`、`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:1288-1300`、`app/src/main/res/layout/activity_input_dialog.xml`。
- `DialogSizing` 的固定高度 + 滚动视口方案在 `TerminalDialog` 内统一生效（`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:1055-1087`），无调用点硬钉高度/宽度。

#### 刻意差异

- `DialogActivity` 走整页 Activity 而非 Sheet：4 处倒计时调用（`app/src/main/java/com/RobinNotBad/BiliClient/api/AppInfoApi.java:55`、`app/src/main/java/com/RobinNotBad/BiliClient/api/AppInfoApi.java:59`、`app/src/main/java/com/RobinNotBad/BiliClient/api/AppInfoApi.java:62`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:311`）需要「倒计时后才能关」+「返回键关不掉」（`app/src/main/java/com/RobinNotBad/BiliClient/activity/DialogActivity.kt:30-53`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/DialogActivity.kt:77-78`），`TerminalDialog` 无此能力。
- 弹窗层 `multiChoice` 与页面层 `SelectionStyle`/`SelectionAdapter` 并存：`docs/review/fix-progress.md:472-475` 记用户拍板「两层都抽、分两步落地」。
- `TerminalDialog` 工厂方法只 create 不 show：`docs/review/fix-progress.md:690` 说明理由，并有 `ConventionGuardTest`「弹窗调用点都接了 show」守卫（`docs/review/fix-progress.md:687-693`）。
- 目标列表用 `menu` 而非 `singleChoice`：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:494-495` 注释说明「目标列表恒排除当前分组」。
- 缓存排序用 `menu` 而非 `singleChoice`：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1082-1085` 注释说明方向写进文案。
- 番剧筛选用弹窗而非 chip 行：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:700-701` 注释；定时发布用档位菜单而非 DatePicker：`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/send/SendDynamicActivity.kt:354-358` 注释。
- 播放器是原生 Activity + 内嵌面板（`docs/agents/dev-conventions.md`），因此长视频清晰度/倍速不走 `TerminalDialog`。
- 赞赏免责声明弹窗小屏裁字已按 `DialogSizing.fixedHeight`/`contentHeight` 修（`docs/review/fix-progress.md:345-359`），L2 未验证（`docs/review/l2-pending.md` §BV）。
- 反馈 #278「系统弹出来的文字弹窗大部分文字在屏幕外」：`docs/review/fix-progress.md:1289-1292` 记用户裁决「先挂着」，本次不作为问题。
- `InputDialogActivity` 按钮从横向改纵向：`app/src/main/res/layout/activity_input_dialog.xml:53-62` 注释（#54/#161/#125 命中偏移）。

### 3.2 列表项交互（L）

#### 高危

##### L1 三个自造长按的卡片适配器缺「抬手不补发点击」的标记，长按后松手必定跳进详情页

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:83`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:146`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:97-100`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:159` —— 长按回调前置位 `suppressClickAfterLongPress`，抬手补发的点击被吞掉；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:70-82` 注释记录现象「长按弹了菜单，抬手又跳进了视频详情页」「多选态长按选不中任何条目」；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/HistoryVideoCardAdapter.kt:59-80`（touch 恒返回 false、无 suppress；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/HistoryVideoCardAdapter.kt:49` 先 `bindClick(...,null)` 挂了默认点击）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/UserVideoAdapter.kt:64-81`（点击 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/UserVideoAdapter.kt:59-61` 进详情）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/ArticleCardAdapter.kt:54-74`（点击 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/ArticleCardAdapter.kt:48-50` 进专栏详情；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/ArticleCardAdapter.kt:59-60` 长按直接缓存）
- **差异**：同一个 600ms 自造长按（`app/src/main/java/com/RobinNotBad/BiliClient/util/view/LongPressDelay.kt:15-18` 把四处延时统一了），只有 `VideoCardHolder` 修了抬手补发点击，另三处没修
- **影响**：历史页长按弹删除菜单后松手跳进视频详情页（番剧卡直接起播）；UP 投稿页长按弹菜单后跳详情；专栏卡长按缓存后跳专栏详情
- **建议**：可补充 —— 把 suppress 标记与清零抽成共享的 `attachLongPress(view, onLongPress)`，三处复用
- **置信**：已核实（主审已复核；实际触发手感为推测）

##### L2 话题动态页的管理入口被旧监听覆盖，点「管理」按钮与长按正文都无反应

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicAdapter.kt:126-135`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:96-105` —— `setManageAction(...)`；按钮点击走 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:1034-1036` → `showManage()` `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:560-567`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/TopicDynamicAdapter.kt:68-72` —— 用 `holder.item_dynamic_delete!!.setOnLongClickListener(DynamicHolder.getManageListener(...))` 覆盖了 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:1035` 的入口，从不调 `setManageAction`（`manageAction` 恒 null），`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/TopicDynamicAdapter.kt:71-72` 仍把按钮设为 VISIBLE
- **差异**：三个列表共用同一行布局（`app/src/main/res/layout/cell_dynamic.xml:189`）与同一个 `showManageMenu`（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:266-334`），话题页只剩「长按管理按钮」一条路
- **影响**：话题页点「管理」按钮没反应、长按正文没反应；类注释 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/TopicDynamicAdapter.kt:14-21` 却自称与 `UserDynamicAdapter` 同构
- **建议**：可补充 —— `TopicDynamicAdapter` 改用 `setManageAction(getManageAction(...))`，删掉覆盖式 `setOnLongClickListener`
- **置信**：已核实（主审已复核）

##### L3 进入多选的方式有四种，同一「批量操作」在五个列表页入口各不相同

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:418-429`（长按条目直接进多选并勾中）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:857-886`（长按 → 菜单里选「多选」）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2022` → `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2313-2328`（点底栏「多选」按钮）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:417-449`（点底栏「多选」按钮）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageCacheActivity.kt:89-149`（一直可勾选，无多选态）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:409-436`（弹窗式多选）
- **差异**：长按进 / 长按后选菜单项进 / 点底栏按钮进 / 不用进 / 弹窗里勾；下载与收藏夹常态下操作条整条隐藏（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:477-509`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:583-597`），只能靠长按
- **影响**：在缓存页学会的「点底栏多选」到下载页失效；收藏夹要先长按再选菜单项；缓存列表页与缓存文件夹页同为缓存目录层级却入口不同
- **建议**：需拍板 —— 是否统一成「底栏多选按钮 + 长按也能进」
- **置信**：已核实

参见 K9 / L11

#### 中危

##### L4 「全选」的范围各页不同：收藏夹拉整夹 id，其余只勾已加载/可见

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:464-516` —— `toggleSelectAllInFolder` 走 `FavoriteApi.getFolderAllIds` 拉整夹 id（含未加载分页）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:499`（`selectedIds.size >= sections.size`，只限已加载）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2291-2311`（`isAllVisibleSelected` / `toggleSelectAllVisible`，只限当前可见，搜索态下更少）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:496-529`（本地集合）
- **差异**：同样是「全选」，收藏夹拉整夹 id（含未加载分页），下载页只限已加载，缓存页只限当前可见，文件夹页是本地集合
- **影响**：收藏夹全选后「已选 N」可能远大于屏幕条数；缓存页开着搜索时「全选」只选可见项，用户以为全选了
- **建议**：需拍板 —— 统一口径（都只选已加载 / 都选全部），或至少在搜索态下改按钮文案
- **置信**：已核实

##### L6 搜索历史长按立刻删除（无菜单无确认），同一页「清空全部历史」反而有危险色确认

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchActivity.kt:238-247` —— 长按历史词 → MsgUtil「删除成功」→ `removeAt` → `notifyItemRemoved` → `SearchHistoryStore.save`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchActivity.kt:734` —— 清空搜索历史走 `TerminalDialog.confirm(confirmIsDanger=true)`；其余列表的删除都有确认框（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:374-398`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:224-231`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:574-584`）
- **差异**：同一页里长按删单条历史词无菜单无确认，「清空全部历史」反而有危险色确认
- **影响**：手表上长按易误触，误删后没有撤销入口
- **建议**：可补充 —— 长按改弹 `TerminalDialog.menu`（「复制 / 删除」，删除标 danger）或至少 `confirm(confirmIsDanger=true)`
- **置信**：已核实

##### L7 收藏夹多选态按返回直接离开页面、勾选丢失；其余三个多选页都是先退多选

- **证据**：A 侧（缓存三页先退多选）`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:747-754`（注释 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:748` 写「与缓存页/收藏夹多选一致」）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2679-2692`（注释 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2685` 写「和收藏夹多选一致」）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:579-589`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:579-590` —— 三页 onBackPressed 都先 `exitSelectionMode()`（排序态同理）；B 侧（收藏夹无拦截）`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:544-585` —— 有 selectionMode、manageBar 随多选态显隐（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:583`），但全文没有 onBackPressed / onKeyDown / dispatchKeyEvent / KEYCODE_BACK；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/` 整个目录 `onBackPressed` / `OnBackPressed` / `back_disable` 零命中
- **差异**：缓存三页在 onBackPressed 里先退多选态（排序态同理），收藏夹视频列表没有任何返回键拦截；缓存页注释却写着「和收藏夹多选一致」
- **影响**：收藏夹勾了十几条想取消，按返回直接退出页面、选择全丢
- **建议**：可补充 —— `FavoriteVideoListActivity` 加返回拦截：多选态时先退多选（照缓存页补 onBackPressed：selectionMode → exitSelectionMode()）
- **置信**：已核实（主审已复核）

（与 T3 同一件事）

##### L8 通知流条目整行零操作，会话流条目却有整行点击 + 长按菜单

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/PrivateMsgSessionsAdapter.kt:190`（整行点击进会话）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/PrivateMsgSessionsAdapter.kt:210-216`（长按 `showSessionMenu`，`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/PrivateMsgSessionsAdapter.kt:256-304` 置顶/免打扰/标已读/聊天设置/删除会话/主页）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeAdapter.kt:23-28`（只有 `showMessage`）；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeHolder.kt` —— itemView 无点击无长按，只有头像 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeHolder.kt:84-86`、内嵌视频卡 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeHolder.kt:103-105`、内嵌回复卡 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeHolder.kt:111-192` 可点，正文 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeHolder.kt:96-97` 只复制；`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/NoticeActivity.kt:144-151` 只有系统通知整页已读
- **差异**：会话流条目有整行点击 + 长按菜单，通知流条目整行零操作
- **影响**：通知条目只能看不能管，清不掉单条通知
- **建议**：需拍板 —— 通知条目是否要长按菜单（标为已读 / 删除 / 屏蔽该类型）
- **置信**：已核实

##### L9 两套「长按」开关分散在两个设置页，关闭后的表现还不一样

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/LongPressPrefs.kt:29-42`（评论/动态面板，默认开）；设置项 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPrefActivity.kt:58-61`；关闭后长按正文直接进复制页（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:329-331`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:844-848`）；B 侧 `SettingsKeys.CACHE_QUICK_MODE`（视频卡/专栏卡）；设置项 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1264`（「缓存选项」组，`app/src/main/res/values/strings.xml:406-407`「启用长按快捷操作」/「关闭后长按不再响应」）；关闭后 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardAdapter.kt:217` return false → 长按无响应
- **差异**：一个叫「长按打开操作面板」在偏好页，一个叫「启用长按快捷操作」在缓存选项组；关掉后一个变复制、一个变无响应
- **影响**：用户关掉一个「长按」开关后得到的反馈因入口而异，两个开关又分散在两个设置页
- **建议**：需拍板 —— 是否合并成一个「列表长按操作」开关并统一关闭后的行为，或两处描述互相提示
- **置信**：已核实

##### L10 拖动排序四套适配器写法，搜索类别页是「系统长按拖动 + 手动 startDrag」双入口

- **证据**：A 侧（`isLongPressDragEnabled=false` + 条目长按手动 `startDrag`）：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/MenuSettingAdapter.kt:277`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/MySpaceSettingAdapter.kt:125`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:397`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/LocalFolderAdapter.kt:189`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SearchSortActivity.kt:205-207`（`isLongPressDragEnabled()` 返回 true）同时 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SearchSortActivity.kt:87-96` 在 `DragAdapter.onItemLongClick` 里手动 `startDrag`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SearchSortActivity.kt:92` 只在 `adapterPosition != 0` 时调）；`getMovementFlags` `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SearchSortActivity.kt:152-159` 不排除位置 0（其余四处把不可拖类型在 `getMovementFlags` 返回 0），位置 0 只在 `onMove` `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SearchSortActivity.kt:170-172` 被拒；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SearchSortActivity.kt:191-203` 有独有的 1.3 倍缩放动画
- **差异**：拖动排序四套适配器写法，搜索类别页是「系统长按拖动 + 手动 startDrag」双入口
- **影响**：长按可能既触发系统拖动又触发手动拖动；拖「视频」行会被拾起再弹回
- **建议**：可补充 —— 统一成 false + 手动 `startDrag`，位置 0 的排除放进 `getMovementFlags`
- **置信**：已核实（代码）；手感冲突为推测

##### L11 排序入口四套：收藏夹列表内分段条、缓存底栏按钮、文件夹底栏进拖动态、设置类长按条目

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:385-404`（列表内 sortBar 三格 + `installDrag` 横拖，`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:406-421` 切换前先退多选）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1087-1096`（底栏「排序」弹字段菜单）+ `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2028` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1017-1034`（「拖动」进拖动态）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:471-488`（底栏「排序」进拖动态，rows<2 拒绝）；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/MenuSettingAdapter.kt:219-222`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/MySpaceSettingAdapter.kt:97-109`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SearchSortActivity.kt:90-95`（长按条目拖动）；提示也三样：`app/src/main/res/values/strings.xml:1138` 可展开说明 / `app/src/main/res/values/strings.xml:1149` 固定 footer / `app/src/main/res/values/strings.xml:1385` toast / `app/src/main/res/values/strings.xml:2449` 底栏提示
- **差异**：排序入口四套（收藏夹列表内分段条、缓存底栏按钮、文件夹底栏进拖动态、设置类长按条目），提示文案三种
- **影响**：同一件「改排序」在不同页面的入口形态与提示都不一样
- **建议**：需拍板 —— 是否统一为「底栏/顶栏排序按钮 → 拖动态」，设置类页面至少统一提示形式
- **置信**：已核实

##### L12 「文件夹行」长按结果三种：收藏夹直接跳编辑页、缓存弹菜单、订阅直接弹取消确认

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteFolderListActivity.kt:51-66`（长按 → `startActivityForResult` 进 `FavoriteFolderEditActivity`；`mediaId==0` 只提示）；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/favorite/FavoriteFolderAdapter.kt:161`（图文收藏夹行 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/favorite/FavoriteFolderAdapter.kt:138` 置 null）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1227-1262`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:326-334`（长按弹 `TerminalDialog.menu`）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubscriptionListActivity.kt:79` → `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubscriptionListActivity.kt:202`（长按直接弹取消订阅确认框，无菜单）
- **差异**：同样长按一行「文件夹 / 订阅」，收藏夹直接跳编辑页、缓存两页弹菜单、订阅页直接弹取消确认
- **影响**：同一类长按在不同页面得到的反馈完全不同，用户学到的长按预期无法迁移
- **建议**：需拍板 —— 统一为「长按弹菜单，菜单里放编辑/重命名/删除」，还是保留（收藏夹编辑项多，跳页更省事）
- **置信**：已核实

##### L13 关注/粉丝列表平铺模式完全没有长按，只有分组模式有

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/user/FollowGroupAdapter.kt:261-265`（分组行点击展开、长按 `showGroupMenu`）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/user/FollowGroupAdapter.kt:300-316`（成员行点击进主页、长按 `showMoveUserDialog`）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:455-472`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:482-504`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/user/UserListAdapter.kt:123-135` —— 平铺模式（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:293`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:397`）只在 Holder init 挂 itemView 点击 → `jumpToUser`，全类无 `setOnLongClickListener`
- **差异**：分组模式有长按菜单，平铺模式完全没有长按
- **影响**：想把某个关注移到分组，必须先切到分组模式再长按
- **建议**：需拍板 —— 平铺模式是否补长按（移动到分组 / 取消关注 / 复制主页链接）
- **置信**：已核实（抽样复核属实）

##### L14 `DownloadAdapter` 用绑定时的 position 回调，其余适配器都是事件发生时现取

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/DownloadAdapter.kt:99-101`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/DownloadAdapter.kt:103-110`（闭包捕获 bind 时的 position）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:388-394`（注释「位置是按绑定时的数据算的」，先取快照再判越界）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/file/FileEntryAdapter.kt:82-95`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/user/UserListAdapter.kt:127-134`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/SearchHistoryAdapter.kt:46-60`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:638-695`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/subscription/SubscriptionFolderAdapter.kt:85-91`
- **差异**：`DownloadAdapter` 用绑定时的 position 回调，其余适配器都是事件发生时现取；下载列表换表时整体替换 `downloadList` 并 `notifyItemChanged` / `notifyDataSetChanged`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:433-441`），旧 holder 的 position 可能指向另一条
- **影响**：顺序变化后点/长按可能作用到错误任务（暂停错任务、勾选错任务、删错任务）
- **建议**：可补充 —— `DownloadAdapter` 改用 `holder.bindingAdapterPosition`，页面按 id 而非 position 找任务
- **置信**：已核实（写法差异）；错位实际触发为推测

##### L15 页面层多选各写一套状态与全选判定，`MultiSelectModel` 只被弹窗用

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/view/MultiSelectModel.kt`（202 行，selectable/limit/cap、toggle/selectAll/toggleAll/selectedIndices）—— 全仓唯一使用点 `app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:384`（multiChoice 弹窗，如 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:409-436`）；B 侧四个页面各自手写 `LinkedHashSet` + 自定义全选：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:75`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:499`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2291-2311`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:496-529`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:120`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:464-516`；另有 `app/src/main/java/com/RobinNotBad/BiliClient/util/MultiPageCacheSelection.kt` 一套（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/MultiPageCacheAdapter.kt:71-89`）
- **差异**：页面层多选各写一套状态与全选判定，`MultiSelectModel` 只被弹窗用
- **影响**：全选/半选/上限口径每页各算各的（见 L4）
- **建议**：可补充 —— 页面层改用 `MultiSelectModel`（全选范围作参数），至少把全选判定抽成共享函数
- **置信**：已核实（抽样复核属实）

##### L16 缓存文件夹页的文件夹长按菜单比缓存列表页少三项

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1235-1241`（整夹迁移到本应用）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1244-1256`（音频连播 / 随机播）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1257-1258`（重命名 / 拆散）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:326-334` —— 只有「重命名 / 拆散文件夹」（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:325` 注释称「文案与缓存页一致」，只对了文案）
- **差异**：缓存文件夹页的文件夹长按菜单比缓存列表页少三项
- **影响**：用户从缓存列表页切到文件夹页后，长按同一类对象功能变少
- **建议**：可补充 —— 文件夹页复用缓存列表页的 `showFolderMenu` 逻辑（按夹内成员现算菜单项）
- **置信**：已核实

#### 低危

##### L17 多 P 缓存页用 ✓ / ○ 字符勾选，其余多选页是「主色 + 加粗」

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/view/SelectionStyle.kt`（选中=主色+加粗；`app/src/main/java/com/RobinNotBad/BiliClient/util/view/SelectionStyle.kt:16` 明确不加引导符、不整卡压暗、不用复选框）；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:184-186`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/DownloadAdapter.kt:174`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/SelectionAdapter.kt:32`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/SelectionAdapter.kt:37`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/MultiPageCacheAdapter.kt:71-89` + `app/src/main/java/com/RobinNotBad/BiliClient/util/MultiPageCacheSelection.kt` —— 行内 ✓ / ○ 字符勾选；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageCacheActivity.kt:89-149` 底栏只有「开始缓存」，全选行在列表里
- **差异**：多 P 缓存页用 ✓ / ○ 字符勾选，其余多选页是「主色 + 加粗」
- **影响**：同一件「多选」在多 P 缓存页的选中样式与其它页不同
- **建议**：需拍板 —— 该页版式是照抄番剧缓存页（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageCacheActivity.kt:23-40` 注释），改 `SelectionStyle` 会牵连番剧缓存页
- **置信**：已核实

##### L18 直播卡完全没有长按；专栏卡长按直接缓存且没有菜单

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardAdapter.kt:219-226` + `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardMenu.kt`（6 项：稍后再看/收藏/缓存/看封面/减少推荐/屏蔽作者；番剧与直播卡返回 emptyList）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/LiveCardAdapter.kt:55-64`（listener 为 null 时 return false；全仓无页面调用 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/LiveCardAdapter.kt:26` `setOnLongClickListener`）；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/ArticleCardAdapter.kt:57-63`（quickMode 时直接缓存，`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/ArticleCardAdapter.kt:62` 的 `longClickListener` 全仓无人注册）
- **差异**：直播卡完全没有长按；专栏卡长按直接缓存且没有菜单
- **影响**：直播卡与专栏卡的长按行为与视频卡不一致（一个无长按、一个无菜单）
- **建议**：需拍板 —— 直播卡是否需要菜单；专栏卡关掉开关后是否回落成菜单
- **置信**：已核实

##### L19 视频卡整行只有一个点击目标，动态/通知行却把头像、转发图标、内嵌卡拆成独立点击区

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:59-65`（只 findViewById）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:96-138`（只有 itemView 一个点击监听，封面/标题/UP 名不可单独点）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:865-867`（头像 → `jumpToUser`）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:1014-1026`（转发图标点击=分享面板、长按=复制链接）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:1032-1036`（管理按钮）；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeHolder.kt:84-86`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeHolder.kt:103-105`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeHolder.kt:111-192`
- **差异**：视频卡整行只有一个点击目标，动态/通知行却把头像、转发图标、内嵌卡拆成独立点击区
- **影响**：从视频列表无法直接进 UP 主页
- **建议**：需拍板 —— 视频卡 UP 名是否单独可点（手表小屏误触风险需权衡）
- **置信**：已核实

##### L20 遗留文案「再次长按管理 / 再次长按删除 / 再长按一次删除」只剩映射表条目，实际行为已变

- **证据**：A 侧 `app/src/main/res/values/strings.xml:2060`、`app/src/main/res/values/strings.xml:2085`、`app/src/main/res/values/strings.xml:2142`；引用点仅 `app/src/main/java/com/RobinNotBad/BiliClient/util/UiText.kt:202`、`app/src/main/java/com/RobinNotBad/BiliClient/util/UiText.kt:227`、`app/src/main/java/com/RobinNotBad/BiliClient/util/UiText.kt:281`；B 侧现行为 —— 收藏夹长按弹菜单（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:857-886`）、历史页长按弹删除菜单（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:353-371`）、缓存页长按弹菜单（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1227-1307`）
- **差异**：三条文案只剩 `UiText` 映射表条目，实际长按行为已改成弹菜单
- **影响**：三条文案已无对应行为，留着会误导后来者以为还有「再次长按」这种交互
- **建议**：可补充 —— 确认无引用后删除三条映射与字符串
- **置信**：已核实（映射仅此三处）；是否仍会显示为推测

##### L21 更新日志仍写多选有「▸ / ›」引导符，与现行口径不符

- **证据**：A 侧 `app/src/main/res/values/strings.xml:631`（更新日志「列表多选换成『▸ / ›』引导符加主色」）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/view/SelectionStyle.kt:16`、`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:63`、`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:84`（26.11.25 起不加引导符，反馈 #265）；代码里只剩 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/BangumiCacheAdapter.kt:190` 用 ▾ / ▸ 做折叠箭头
- **差异**：更新日志仍写多选有「▸ / ›」引导符，与现行口径不符
- **影响**：更新日志描述的行为与当前实现不符，用户按日志找不到引导符
- **建议**：可补充 —— 更新日志补一条「去掉引导符」
- **置信**：已核实

##### L22 行内按钮只有评论与动态有，缓存/下载/收藏夹/会话/通知行一律把操作藏进长按

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:652-661`（`item_reply_delete`，canManage 时显示，点击 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:655` 与长按 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:656-659` 都弹面板）；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:1032-1036`（`item_dynamic_delete`，点击与长按都弹面板）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/DownloadAdapter.kt:99-110`（整行点击/长按，行内无按钮，状态靠副标题文案 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/DownloadAdapter.kt:141-154`）；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:655-695`；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/PrivateMsgSessionsAdapter.kt:190-216`；`app/src/main/res/layout/cell_video_local.xml`（无按钮）
- **差异**：行内按钮只有评论与动态有，缓存/下载/收藏夹/会话/通知行一律把操作藏进长按
- **影响**：用户在缓存/下载等列表里看不到任何行内操作入口，只能靠长按
- **建议**：不建议 —— 手表屏小，行内按钮会挤占标题；保持「长按承载管理」，但要保证长按开关的默认值与提示一致
- **置信**：已核实

#### 已核实一致

- 四个多选页的选中样式统一走 `SelectionStyle`（主色+加粗、无引导符）：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:184-186`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/DownloadAdapter.kt:174`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/SelectionAdapter.kt:32`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/SelectionAdapter.kt:37`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/LocalFolderAdapter.kt`（import `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/LocalFolderAdapter.kt:13`）。
- 三个缓存/下载类页面的多选态底栏结构一致（退出 / 全选-全不选 / 操作或删除），空选时操作项 alpha 0.5：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:477-509`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2118`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:496-529`。
- 三个多选页的返回键都先退多选/排序态：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:747-754`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2679-2692`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:579-589`。
- 评论行与动态行的管理按钮语义一致（点击与长按都弹同一个面板，面板为空提示「没有可操作的项」，只剩复制时直接进复制页）：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:655-659`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:787-806`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:266-334`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:1032-1036`。
- 私信气泡与评论/动态的「只剩复制就不弹菜单」口径一致：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/PrivateMsgAdapter.kt:411-426` 与 `app/src/main/java/com/RobinNotBad/BiliClient/util/LongPressPrefs.kt:18-23`。
- 缓存列表页与文件夹页的弹窗标题截断口径一致（前 12 字 + 省略号）：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1218-1219`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:322-323`。
- 多 P 缓存页与番剧缓存页的行结构、全选行、底栏一致：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageCacheActivity.kt:23-40`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/MultiPageCacheAdapter.kt:133-206`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/BangumiCacheAdapter.kt:178-294`。
- 菜单页四种行样式（按钮行/行式/宫格/圆形）都挂同一个长按入口：`app/src/main/java/com/RobinNotBad/BiliClient/activity/MenuActivity.kt:430`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/MenuActivity.kt:468`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/MenuActivity.kt:525`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/MenuActivity.kt:559`。
- 文件浏览页条目点击/长按都用 `adapterPosition` 现取，长按菜单按模式与类型动态拼项：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/file/FileEntryAdapter.kt:82-95`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/file/FileBrowserActivity.kt:552-575`。
- 拖动排序四套回调里，缓存列表与文件夹页都限制「同类型才能互拖、搜索词非空拒绝」：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:399-433`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/LocalFolderAdapter.kt:143-189`。

#### 刻意差异

- 缓存列表用 multiSelectBar、下载/文件夹/收藏夹用 manageBar：`docs/agents/dev-conventions.md` 明确两套操作条都按 4 个 token 统一，属约定允许。
- 缓存列表是「排序字段菜单 + 拖动按钮」两个入口（26.12.03 反馈 #385 拆开）：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1087-1096`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2028`。
- 菜单页长按只对「继续播放」生效，其余返回 false、松手仍算一次点击：`app/src/main/java/com/RobinNotBad/BiliClient/activity/MenuActivity.kt:400-423` 注释写明。
- 视频卡弹菜单 / 专栏卡直接缓存 / 关掉开关后长按不响应：`app/src/main/res/values/strings.xml:406-407` 与 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardAdapter.kt:217` 写进约定的行为。
- 视频卡菜单只对普通投稿卡给动作，番剧与直播卡返回空列表：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardMenu.kt` 的 `actionsFor` 设计。
- 稍后再看页长按菜单补「视频详情」：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:197-206` 注释说明本页点击直接起播、没有详情入口。
- 历史页长按只给「删除记录 / 批量删除」：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:402-408` 注释说明 26.12.05 起批量删除改用通用多选弹窗。
- 收藏夹 manageBar 刻意排除在 `setupAutoHideBars` 之外：`docs/agents/dev-conventions.md` 写明。
- 多 P 缓存页版式照抄番剧缓存页：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageCacheActivity.kt:23-40` 注释。
- 行首不再加 ▸ / › 引导符（反馈 #265，部分手表字体无字形）：`app/src/main/java/com/RobinNotBad/BiliClient/util/view/SelectionStyle.kt:16`、`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:63`、`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:84`。

#### 未验证项

- 本专题所有结论来自静态代码阅读，未在设备上实际触发长按/多选/拖动；L1、L10、L14 的「实际手感/误触」部分标为推测。

### 3.3 列表加载与状态（LL）

#### 高危

##### LL1 珍贵视频页请求失败后永久转圈、翻页锁死（孪生页已修并留注释）

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/PreciousActivity.kt:105-107` —— catch 只 `MsgUtil.err(e)`，不复位转圈与 `refreshing`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/PopularActivity.kt:115-124` —— 失败同时复位 `refreshing` 与转圈，注释写明「此前只弹了错误提示…永久锁死」
- **差异**：两页结构逐行相同，只有失败收尾不同
- **影响**：一次网络异常后顶部转圈不停、下拉被 SwipeRefreshLayout 挡住、触底也不再加载，只能退出重进
- **建议**：可补充 —— 把 `PopularActivity.kt:115-124` 的失败收尾照搬过来
- **置信**：已核实（主审已复核）

##### LL2 回复详情页失败路径不完整：接口返回 -1 转圈永久，异常后翻页锁死且页码错位

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/ReplyInfoActivity.kt:226`（`result==-1` 只置 `refreshing=false`，不复位 `refreshLayout.isRefreshing`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/ReplyInfoActivity.kt:227-232`（catch 复位转圈但不复位 `refreshing`、不 `page--`）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:276-281`（`loadFail(e)` 复位 isLoading + `page--` + `setRefreshing(false)`）；同类样板 `app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteActivity.kt:157-165`
- **差异**：`-1` 是明确错误码（`app/src/main/java/com/RobinNotBad/BiliClient/api/ReplyApi.java:86`、`app/src/main/java/com/RobinNotBad/BiliClient/api/ReplyApi.java:110`），本页却当成「无事发生」
- **影响**：翻页报错后顶部永久转圈、下拉被挡；异常一次后 `refreshing` 永为 true，翻页彻底失效且页码已自增未回退
- **建议**：可补充 —— 失败统一走 `page--` + 转圈复位 + `refreshing=false`
- **置信**：已核实

##### LL3 私信页「加载更多」异常后不复位 isLoadingMore，一次异常即永久锁死

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/message/PrivateMsgActivity.kt:417-419` —— catch 只 `MsgUtil.err(e)`；B 侧同文件 `app/src/main/java/com/RobinNotBad/BiliClient/activity/message/PrivateMsgActivity.kt:410`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/PrivateMsgActivity.kt:412-415`（成功/到底分支都复位 `isLoadingMore=false`）；兄弟页 `app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageActivity.kt:494-500`（失败 `isLoadingMore=false` + `MsgUtil.err`）
- **差异**：成功与到底两条分支都复位了 `isLoadingMore`，只有异常分支漏了
- **影响**：用户滑到顶再也加载不出更早的消息，只能退出重进
- **建议**：可补充 —— catch 里补 `isLoadingMore=false`
- **置信**：已核实（主审已复核）

##### LL4 会话列表页加载成功后永远无法下拉刷新，只有失败过才打开

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageActivity.kt:117`（`isEnabled=false`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageActivity.kt:362`（成功路径只 `isRefreshing=false`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageActivity.kt:412`（失败才 `isEnabled=true`）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/message/NoticeActivity.kt:49`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/ChooseFriendActivity.kt:56` —— `setOnRefreshListener` 打开 isEnabled，始终可下拉
- **差异**：同族页面的下拉刷新始终可用，只有会话列表页在加载成功后把下拉手势留在禁用状态
- **影响**：加载成功后下拉手势被禁用，顶栏也没有刷新按钮，用户没有手动刷新会话列表的入口
- **建议**：可补充 —— 成功路径同样 `isEnabled=true`
- **置信**：已核实（主审已复核）

##### LL5 历史记录页首屏业务码非 0 时永久转圈、无空态，且本页根本没有下拉刷新

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:90-92` —— else 分支只 `MsgUtil.showMsg(lastResult.message)`；onCreate（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:62-98`）未调 `setOnRefreshListener`；B 侧同文件 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:114`（翻页路径非 0 也 `setRefreshing(false)`）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteActivity.kt:78-85`（首屏失败 `bottom=false` + 可重试空态 + 复位转圈）
- **差异**：首屏失败与翻页失败收尾不同：翻页路径会复位转圈，首屏 else 分支什么都不做；本页也没有下拉刷新可兜底
- **影响**：一次业务错误（如登录过期）后顶部转圈不停、翻页守卫永久卡住、既不能下拉也没有空态可点，只能退出重进
- **建议**：可补充 —— else 分支补 `setRefreshing(false)` + `showEmptyView()`，并接 `setOnRefreshListener`
- **置信**：已核实

##### LL6 排行榜页失败后顶部永久转圈（与 LL1 同类，未修）

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/RankingActivity.kt:83-85` —— catch 只 `runOnUiThread { MsgUtil.err(e) }`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/PopularActivity.kt:115-124` —— 失败复位 `refreshing` 与转圈
- **差异**：三个共用 `activity_simple_main_refresh` 的自写页里，只有排行榜没做失败复位
- **影响**：一次网络异常后顶部转圈不停、下拉被挡、触底不再加载，只能退出重进
- **建议**：可补充 —— 失败分支补 `setRefreshing(false)` + `refreshing=false`
- **置信**：已核实（`docs/review/fix-progress.md` 只记过这三页的顶栏时钟修复 `docs/review/fix-progress.md:4583-4590`，无失败处理记录）

##### LL7 用户空间四个 tab 只有「投稿」能下拉刷新，动态/收藏夹/文章失败后空白且无重试

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserDynamicFragment.kt:110-112`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserArticleFragment.kt:56-58`（注释自认「本页没有重试入口」）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserFavoriteFragment.kt:54-56`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserVideoFragment.kt:134`（`setOnRefreshListener`，`activity/user/info/` 下唯一一处）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserVideoFragment.kt:328-340`（失败 `showEmptyView(text_space_video_empty_failed)`）
- **差异**：用户空间四个 tab 只有「投稿」接了下拉刷新与失败空态，动态/文章/收藏夹既无下拉刷新也无失败重试入口
- **影响**：动态/文章/收藏夹一旦请求失败，用户看到空白 + Toast，没有任何恢复手段
- **建议**：需拍板 —— 是给 `RefreshListFragment` 补 `setOnEmptyRetry`，还是四个 tab 统一接下拉刷新（另一侧的建议：三个 Fragment 补 `setOnRefreshListener` + 空态重试）
- **置信**：已核实（与 detail-pages 专题的 E13 同一件事，两边独立核到）

（与 E13 同一件事）

#### 中危

##### LL8 搜索五分区里四个分区的下拉刷新不复位 bottom，滑到底再也翻不动

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchUserFragment.kt:68-77`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchLiveFragment.kt:81-92`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchArticleFragment.kt:84-95`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchBangumiFragment.kt:202-213` —— `refreshInternal()` 只 `page=1` + clear；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchVideoFragment.kt:141-161` —— `bottom=false` + `loadedBvids.clear()` + `skippedPages=0`
- **差异**：视频分区刷新时复位 `bottom` 与去重集合，另外四个分区的 `refreshInternal()` 只重置页码与列表
- **影响**：用户下拉刷新一次后，如果上一轮已到底，触底加载被 `bottom` 永久挡住
- **建议**：可补充 —— 四个 `refreshInternal()` 各补一句 `bottom = false`
- **置信**：已核实

##### LL9 触底加载判定有四套并存（阈值 3/4、lastVisible 与 completelyVisible、IDLE 与 DRAGGING、节流 500ms/100ms/无）

- **证据**：A 侧（松手或末项露头才触发）`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:89-117`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:91-93`（IDLE→checkLoadMore）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:99-101`（dy>0）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:112-114`（`lastVisiblePosition >= itemCount - 4`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:252-263`（防抖 500ms）；B 侧（拖动中就触发）`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshMainActivity.kt:74-92`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshMainActivity.kt:76`（判据是 `!recyclerView.canScrollVertically(1)`，即「已拖到底」）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshMainActivity.kt:86-88`（`findLastCompletelyVisibleItemPosition` 与 `itemCount` 比较，`lastItemPosition >= itemCount - 3 && dy > 0`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshMainActivity.kt:192-207`（防抖 100ms）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListFragment.kt:66`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListFragment.kt:75-77`（DRAGGING + `lastVisible >= itemCount-3`）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:274-283`（`dy>0 && lastVisible >= itemCount-3`，监听器不判 loading/end）
- **差异**：四套并存 —— 阈值 3（RefreshMainActivity / RefreshListFragment / BangumiActivity）与 4（RefreshListActivity）、lastVisible 与 completelyVisible、IDLE 才触发与 DRAGGING 就触发、节流 500ms / 100ms / 无；两套都有 isRefreshing / isLoading 防重入，无正确性问题
- **影响**：同一手势在二级页要松手才触发，在一级页/Fragment 页拖动中就触发；二级页要等末项露头或停稳
- **建议**：需拍板 —— 统一到哪一套（子代理倾向 `RefreshListFragment` 那套：阈值 3、拖动中触发）
- **置信**：已核实（抽样复核属实）

（与 T12 同一件事）

##### LL10 Fragment 系列表到底没有任何提示，两个 Activity 基类有 2 秒自动收起的底部条

- **证据**：A 侧 `app/src/main/res/layout/fragment_simple_refresh.xml`（29 行，只有 swipeRefreshLayout + recyclerView + emptyTip，无 `loadMoreTip`）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListFragment.kt`（全文无 loadMoreTip 字段）；B 侧 `app/src/main/res/layout/activity_simple_refresh.xml:357-366`、`app/src/main/res/layout/activity_simple_main_refresh.xml:68-77`；`app/src/main/java/com/RobinNotBad/BiliClient/util/view/LoadMoreTipController.kt:47-48`（`text_list_no_more` / `text_list_loading` 两条文案）、`app/src/main/java/com/RobinNotBad/BiliClient/util/view/LoadMoreTipController.kt:52`（`view.postDelayed(hideTask, LoadMoreTipPolicy.END_VISIBLE_MS)`）、`app/src/main/java/com/RobinNotBad/BiliClient/util/view/LoadMoreTipPolicy.kt:37`（`const val END_VISIBLE_MS = 2000L`）
- **差异**：两个 Activity 基类的布局都有 `loadMoreTip` 底部条并由 `LoadMoreTipController` 2 秒后自动收起，Fragment 布局与 `RefreshListFragment` 里完全没有这个节点
- **影响**：搜索五分区、用户空间四 tab、回复、视频推荐这 11 个 Fragment 页到底时界面无任何变化
- **建议**：需拍板 —— 给 `fragment_simple_refresh.xml` 补 loadMoreTip，还是沿用搜索页的 Toast 方案
- **置信**：已核实（抽样复核属实）

##### LL11 到底与加载提示文案三套并存（底部条 / 三种 Toast / 每次翻页都弹 Toast）

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchFragment.kt:43`（Toast「已经到底啦OwO」）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageActivity.kt:465`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageActivity.kt:509`（Toast「加载更多中...」「没有更多会话了」）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/PrivateMsgActivity.kt:388`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/PrivateMsgActivity.kt:408`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/PrivateMsgActivity.kt:415`（Toast「加载更多中...」「已加载更多消息！」「没有更多消息了」）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/view/LoadMoreTipController.kt:47-48` —— 底部条「没有更多了」/「正在加载…」（`app/src/main/res/values/strings.xml:1208-1209`）
- **差异**：到底与加载提示三套并存：底部条、搜索页 Toast、私信/会话页 Toast，且文案各不相同
- **影响**：同类列表到底说法四种、加载中说法两种，且私信/会话页每翻一页都弹一次 Toast
- **建议**：需拍板 —— 统一到底文案与承载方式；翻页中的 Toast 建议去掉
- **置信**：已核实

##### LL12 Fragment 系列表的下拉圈没有主题色，全应用其它列表都是主题主色

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListFragment.kt:56-57` —— 只设 `isEnabled=false` / `isRefreshing=true`，全文无 `setColorSchemeColors`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:65`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshMainActivity.kt:65`（`setColorSchemeColors(ColorScheme.PRIMARY)`）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:221-228`
- **差异**：Fragment 基类没有设置下拉圈颜色，两个 Activity 基类与番剧页都设成主题主色
- **影响**：搜索、用户空间、评论区、视频推荐的下拉圈颜色与其它列表不同，M3 / 经典两套风格、暗 / 亮下都成立
- **建议**：可补充 —— `RefreshListFragment` 初始化处补一行
- **置信**：已核实（抽样复核属实）

##### LL13 同类列表页的「空态点我重试」入口有无不一

- **证据**：A 侧（有）`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/NoticeActivity.kt:51`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/ChooseFriendActivity.kt:58`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteActivity.kt:57`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/feedback/FeedbackListActivity.kt:66-68`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicTopicActivity.kt:54-56`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/AnnouncementsActivity.kt:23`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:68`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicActivity.kt:268`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/RecommendActivity.kt:117`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/live/RecommendLiveActivity.kt:32`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/HotSearchActivity.kt:26`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubscriptionListActivity.kt:48-49`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubSeasonDetailActivity.kt:71-72`；B 侧（无）`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:62-98`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowingBangumisActivity.kt:19-47`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/MedalWallActivity.kt:104-114`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavouriteOpusListActivity.kt:18-37`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/AddFavoriteActivity.kt:41-51`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SponsorActivity.kt:27-41`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/live/LiveRankActivity.kt:59`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/live/FollowLiveActivity.kt:19-40`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteFolderListActivity.kt:35-85`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:134`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:758-763`
- **差异**：空态文案相同（`text_list_empty`），但只有一半页面可点
- **影响**：同一句「点我重试」文案在约一半列表页点了没反应，用户无法判断哪里能重试
- **建议**：需拍板 —— 是否把 `setOnEmptyRetry` 设为列表页默认能力
- **置信**：已核实

参见 R22（另见 LL25）

##### LL14 四个自写分页页用着带 emptyTip 的布局却从不显示空态

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/PopularActivity.kt`（全文无 `showEmptyView`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/PreciousActivity.kt`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/RankingActivity.kt:65-86`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/ReplyInfoActivity.kt:165-168`（布局有 emptyTip 但从不调用）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/message/NoticeActivity.kt:51` + `setOnEmptyRetry`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:346-354`（`setEmptyState(text, retry)`）
- **差异**：四个自写分页页用着带 emptyTip 的布局却从不显示空态，同族页面要么接了空态重试、要么有专门的空态渲染
- **影响**：空结果或首屏失败时用户看到的是彻底空白（只有 Toast）
- **建议**：可补充 —— 空列表时调 `showEmptyView()`
- **置信**：已核实

##### LL15 一批页面在后台线程直接改视图（setAdapter / setRefreshing / showEmptyView），兄弟页都回主线程

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/live/FollowLiveActivity.kt:32-35`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowingBangumisActivity.kt:33-35`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavouriteOpusListActivity.kt:29-30`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SponsorActivity.kt:31-33`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/live/RecommendLiveActivity.kt:43-46` —— 都在 `CenterThreadPool.run` 里直接调；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:1367-1368`（注释「这里还在后台线程：loadFail 会碰 SwipeRefreshLayout 和 Toast，必须回主线程再调」）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/AnnouncementsActivity.kt:35-41`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteActivity.kt:93-108`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:77-89`
- **差异**：这五页在 `CenterThreadPool.run` 里直接改视图，兄弟页都先回主线程再动 UI
- **影响**：后台线程 setAdapter 会走 requestLayout，可能抛 `CalledFromWrongThreadException` 或界面状态不同步（推测）
- **建议**：可补充 —— 把这几页的 UI 复位包进 `runOnUiThread`
- **置信**：已核实（写法差异）/ 推测（崩溃后果）

##### LL16 聊天设置 / 消息设置空态写着「加载失败，请重试」，但既不能点也不能下拉

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/message/ChatSettingsActivity.kt:107-113`（+ `app/src/main/java/com/RobinNotBad/BiliClient/activity/message/ChatSettingsActivity.kt:102` `isEnabled=false`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageSettingsActivity.kt:66-67`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageSettingsActivity.kt:74-75`（+ `app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageSettingsActivity.kt:41`）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteActivity.kt:57`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/feedback/FeedbackListActivity.kt:66-68` —— 空态可点重试
- **差异**：两文件内 `emptyView` 没有任何 `setOnClickListener`，文案承诺了不存在的入口
- **影响**：用户看到「加载失败，请重试」却既点不动也不能下拉，只能退出重进
- **建议**：可补充 —— 要么改成不带「请重试」的说法，要么补点击重试
- **置信**：已核实

##### LL17 稍后再看页三样全无（无下拉刷新、无翻页、无空态重试），同族四个一级页都有

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:51-97`（onCreate 未调三个注册方法）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:133-135`（catch → `loadFail(e)`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:188`（空列表才 `showEmptyView()`）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicActivity.kt:265-268`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/RecommendActivity.kt:114-117`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/live/RecommendLiveActivity.kt:30-32`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/HotSearchActivity.kt:24-26`
- **差异**：同族四个一级页都有下拉刷新 + 翻页 + 空态重试，稍后再看页三样都没有
- **影响**：稍后再看页加载失败或想手动刷新时没有入口，只能退出重进
- **建议**：需拍板 —— 稍后再看是否需要下拉刷新；本地操作多、列表来自网络
- **置信**：已核实

##### LL18 本地文件夹列表为空时既无空态也无提示，同类本地列表都有

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:271-301` —— `bindList` 只换 adapter + ItemTouchHelper，全文件无 `showEmptyView` / `hideEmptyView`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:453-467`（空列表 Toast + `showEmptyView()`）；缓存页由 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:622-630` 画一行「啥都木有~」
- **差异**：同族的下载列表与缓存列表都有空态，本地文件夹列表为空时既无空态也无提示
- **影响**：本地文件夹列表为空时用户看到的是彻底空白，无法区分「没有文件夹」与「没加载出来」
- **建议**：可补充 —— `bindList` 末尾按 `list.isEmpty()` 调 `showEmptyView()` / `hideEmptyView()`
- **置信**：已核实（抽样复核属实）

##### LL19 回复页「加载完 0 条」不显示空态，「把评论删光」反而显示空态

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/ReplyFragment.kt:648-651` —— 列表为空且有本地评论时只弹 Toast，从不 `showEmptyView()`；B 侧同文件 `app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/ReplyFragment.kt:510-512` —— `applyStateFromStore` 在列表被删空时 `showEmptyView()`
- **差异**：同一页里「加载完 0 条」只弹 Toast 不显示空态，「把评论删光」反而会显示空态
- **影响**：评论加载完 0 条时用户看到的是空白列表 + Toast，与删光后的空态表现不一致
- **建议**：可补充 —— 0 条时也走 `showEmptyView()`，失败时用带重试的文案
- **置信**：已核实

##### LL20 搜索番剧/电影分区到底时只弹 Toast、列表空白，不显示空态文案

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchBangumiFragment.kt:158-160` —— 先 `page = pageToLoad` 再 `bottom = true`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchFragment.kt:38-45` —— `bottom` setter：`page == 1` 才 `showEmptyView()`，否则只 Toast
- **差异**：`bottom` setter 只在 `page == 1` 时显示空态，番剧分区先把页码改成 `pageToLoad` 再置 `bottom`，于是永远走 Toast 分支
- **影响**：番剧/电影搜不到时用户看到空白 + 「已经到底啦OwO」，误以为加载成功
- **建议**：可补充 —— `bottom` setter 增加「列表为空就显示空态」的判断
- **置信**：已核实

##### LL21 搜索五分区只有视频/专栏做代次校验，换关键词后旧响应仍会追加

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchUserFragment.kt:68-77`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchLiveFragment.kt:81-92` —— `refreshInternal()` 无 `stale()` 校验；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchVideoFragment.kt:141-161`（`stale()`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchArticleFragment.kt`（`stale()`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchBangumiFragment.kt:110-168`（generation 比较）
- **差异**：视频/专栏/番剧分区有代次校验，用户与直播分区没有
- **影响**：连改两次关键词时，先发的那轮结果可能混进新关键词的列表（推测：取决于响应先后）
- **建议**：可补充 —— 两个分区照视频分区加代次
- **置信**：已核实（代码差异）/ 推测（触发条件）

##### LL22 文件浏览页读目录失败与「目录为空」表现完全相同，没有失败态

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/file/FileBrowserActivity.kt:213-216`（catch 只 `Logu.e` 并返回空列表）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/file/FileBrowserActivity.kt:237-250`（`updateEmptyHint` 只有加载中/空/隐藏三态）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:368-396`（`renderEmpty` 区分「失败且空→可点重试」「加载完且空→不可点」「未登录→去登录」）
- **差异**：文件浏览页的提示只有加载中/空/隐藏三态，读目录失败与「目录为空」表现完全相同；番剧页的空态按失败/加载完/未登录三态区分
- **影响**：权限被拒、外置卷掉线时用户只看到「空目录」，无法判断也无法重试
- **建议**：可补充 —— 失败时换一条文案并可点重试
- **置信**：已核实

##### LL23 会话页与私信页布局里没有空态节点，列表为空/失败时无空态

- **证据**：A 侧 `app/src/main/res/layout/activity_message.xml`（432 行，有 swipeRefreshLayout + scrollView + sessions_list，无 `emptyTip` / `loadMoreTip`）；`app/src/main/res/layout/activity_private_msg.xml`（94 行，只有 msg_view + top + write_msg_btn）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/message/NoticeActivity.kt:51`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/ChooseFriendActivity.kt:58` —— 同族页面有 `setOnEmptyRetry`
- **差异**：同族通知页与选择好友页有空态节点和重试入口，会话页与私信页布局里没有空态节点
- **影响**：会话页与私信页列表为空或失败时没有任何空态提示
- **建议**：需拍板 —— 会话页是否需要空态；若需要，是加节点还是用 Toast
- **置信**：已核实

#### 低危

##### LL24 Fragment 布局的空态字号与颜色没有跟随两个 Activity 布局

- **证据**：A 侧 `app/src/main/res/layout/fragment_simple_refresh.xml:20-28` —— `emptyTip` 无 `textSize` / `textColor`；B 侧 `app/src/main/res/layout/activity_simple_refresh.xml:379-390`、`app/src/main/res/layout/activity_simple_main_refresh.xml:270-281` —— 14sp + `?android:attr/textColorSecondary`；`app/src/main/res/layout/activity_file_browser.xml:51-60` 又是 `@dimen/text_caption` + 居中
- **差异**：Fragment 布局的 `emptyTip` 没有字号与颜色，两个 Activity 布局是 14sp + 次要文字色，文件浏览页又是另一套
- **影响**：同一句空态文案在三类布局里字号与颜色各不相同
- **建议**：可补充 —— `fragment_simple_refresh.xml` 的 emptyTip 补 14sp + secondary
- **置信**：已核实

##### LL25 RefreshListFragment 缺三个基类能力（setOnEmptyRetry / isLoading / onLoadComplete）

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListFragment.kt`（全文无 `setOnEmptyRetry`、无 `isLoading`、无 `onLoadComplete`；`goOnLoad` `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListFragment.kt:103-111` 只有 100ms 节流）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:196-206`（`setOnEmptyRetry`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:252-263`（`isLoading` 重入保护）
- **差异**：6 个 Fragment 子类全部 0 次调用 `setOnEmptyRetry`，`RefreshListFragment` 缺三个 Activity 基类已有的能力
- **影响**：所有 Fragment 系列表页都拿不到空态重试与加载重入保护（见 LL7、LL13）
- **建议**：可补充 —— 补齐后 LL7、LL13 一并解决
- **置信**：已核实

##### LL26 热搜页绕过基类 setRefreshing()，直接写 swipeRefreshLayout.isRefreshing

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/HotSearchActivity.kt:31`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/HotSearchActivity.kt:40`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/HotSearchActivity.kt:47`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/HotSearchActivity.kt:64`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshMainActivity.kt:179-186` —— `setRefreshing` 同时置成员 `isRefreshing` 并刷新底部提示；同族 DynamicActivity / RecommendActivity / RecommendLiveActivity 都走基类
- **差异**：热搜页直接写 `swipeRefreshLayout.isRefreshing`，同族三个一级页都走基类 `setRefreshing()`
- **影响**：本页无翻页监听，当前无可见后果；将来若接 `setOnLoadMoreListener` 会直接永久锁死翻页
- **建议**：可补充 —— 改成基类调用
- **置信**：已核实

##### LL27 onLoadComplete 在 6 处被冗余调用（基类 goOnLoad 已复位）

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/series/UserSeriesActivity.kt:66`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/series/SeriesInfoActivity.kt:89`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:115`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubSeasonDetailActivity.kt:249` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubSeasonDetailActivity.kt:258`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubscriptionListActivity.kt:153` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubscriptionListActivity.kt:166`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:265-267` —— `onLoadComplete()` 是空实现
- **差异**：基类 `goOnLoad` 已复位，这 6 处仍各调一次 `onLoadComplete()`，而基类里它是空实现
- **影响**：无功能影响，只是冗余调用
- **建议**：不建议 —— 改动收益为零，动它反而增加回归面
- **置信**：已核实

##### LL28 死文案：uitext_replyfragment_001「暂时没有更多评论了」已无任何引用

- **证据**：A 侧 `app/src/main/res/values/strings.xml:2011`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/ReplyFragment.kt:418`（已改为 `UiText.of("评论加载不出来，稍后下拉重试")`；`app/src/main/res/values/strings.xml:642` 更新日志写明这次替换）
- **差异**：文案与对应的 UiText 映射已无任何引用，代码里换成了字面量
- **影响**：留着一条死文案与映射，后来者可能误以为还有「暂时没有更多评论了」这种提示
- **建议**：可补充 —— 清理该条与对应 UiText 映射
- **置信**：已核实

#### 已核实一致

- 三个基类首屏都以 `isRefreshing=true` 起步、加载完都要求 `setRefreshing(false)`：`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:67` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:208-217`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshMainActivity.kt:67` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshMainActivity.kt:179-186`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListFragment.kt:57` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListFragment.kt:95-97`。
- 翻页失败统一 `page--`，未发现页码错位：`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:269-281`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshMainActivity.kt:209-219`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListFragment.kt:157-169`。
- 两个 Activity 基类的空态重试是同一套实现、同一句文案：`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:196-206` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshMainActivity.kt:162-172`（`text_list_empty_retry`）。
- 顶栏刷新按钮只有三处：私信页（`app/src/main/res/layout/activity_private_msg.xml:63`）、存储页「重新统计」（`app/src/main/res/layout/activity_storage.xml:171`）、番剧页三 tab（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:189-191`）；其余列表页都没有。
- 一级菜单页 DynamicActivity / RecommendActivity / RecommendLiveActivity / HotSearchActivity 都有下拉 + 空态重试，失败都只 Toast 不显示空态。
- 番剧页三 tab 失败都会复位转圈并给可点重试空态（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:463-473`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:534-542`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:608-621`），未登录给「去登录」空态（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:497-504`）。
- NoteActivity / AnnouncementsActivity / FeedbackListActivity / DynamicTopicActivity / NoticeActivity / ChooseFriendActivity 都是「下拉 + 空态可点重试 + 失败复位转圈」三件套。
- `notifyItemRangeInserted` 起点写法全仓核对无错位，含 `app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicTopicActivity.kt:107`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/ReplyFragment.kt:397` 两处 `+1`（适配器确有头部行）。
- 首屏加载态一致：番剧页 `reset=true` 时也会转圈（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:438` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:519` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:591`），与三个基类一致。

#### 刻意差异

- 二级页用 `RefreshListActivity`、一级菜单页用 `RefreshMainActivity`（顶栏箭头与布局不同）：`docs/agents/dev-conventions.md` 明写；`app/src/main/java/com/RobinNotBad/BiliClient/activity/live/LiveRankActivity.kt:27-31` 注释记录了错用后果。
- 稍后再看页用 `activity_simple_refresh` 而非 `activity_simple_main_refresh`：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:21-32` 类注释（26.11.25 起同时是菜单、需要 filterBar/clearWatched）。
- 私信页不用 SwipeRefreshLayout、只留顶栏刷新按钮：`app/src/main/res/layout/activity_private_msg.xml:56-61` 注释（stackFromEnd + 反向加载）。
- 缓存页直接给 `swipeRefreshLayout` 挂监听而不调基类方法：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:332-336` 注释（26.11.18 试过，编译不过）。
- 推荐页刻意不判到底：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/RecommendActivity.kt:44-47`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/RecommendActivity.kt:336-337` 注释（置 bottom 会永久掐断翻页并弹「没有更多了」）。
- 收藏夹列表换全新 list + 全新 adapter：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteFolderListActivity.kt:38-43` 注释（控制台崩溃 #160，Inconsistency detected）。
- 下载列表无下拉刷新：本地数据 + Timer 400ms 自动刷新（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:99`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:453-467` 空态）。
- 表情页无加载/空/失败态：数据已在内存（`app/src/main/java/com/RobinNotBad/BiliClient/activity/EmoteActivity.kt:192-204`）。
- 笔记页首屏失败不调 `loadFail()`：`app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteActivity.kt:80` 注释（`page--` 会把首屏退成 0）。
- 搜索页的失败态「点我重试」与下拉刷新是 26.12.03 按反馈 #364 有意加的：`docs/review/fix-progress.md:799-803`（同条记有 L2 未验证项）；`RefreshListFragment` 的带文案空态见 `docs/review/fix-progress.md:3248`。

### 3.4 设置（S）

#### 高危

##### S1 搜索索引里两条下载设置点进去是空页

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:347-350` —— Entry 名 `R.string.settingtext_settingsindex_023`＝「最大同时下载数」（`app/src/main/res/values/strings.xml:1642`），`openGroup("download", …, 同名 highlight)`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1267` —— 页内实际项是 `input("并行下载视频数")`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1270-1283` 是 `listChoose(R.string.cache_default_quality)`＝「默认缓存画质」（`app/src/main/res/values/strings.xml:408`）
- **差异**：「最大同时下载数」「默认缓存质量」（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:363-366`，`app/src/main/res/values/strings.xml:1647`）在设置页里不存在，`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingText.kt:389` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingText.kt:182` 只把字面量映射到这两个资源；同两个概念另有一条正确索引（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:359-362` 并行下载视频数、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:380-383` 默认缓存画质）。`scrollToHighlight` 逐字比对 `SettingSection.name`，对不上就 `index<0` 直接 return（`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:232-246`）
- **影响**：搜「最大同时下载数」「默认缓存质量」各出两条几乎一样的结果，点错那条落进下载分组顶部、没有任何高亮，像进了空页
- **建议**：可补充 —— 删掉 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:347-350` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:363-366` 两条（或改成页内实际项名）
- **置信**：已核实（主审已复核）

##### S2 搜索跳进「跳过设置」「标记哪些类别」不滚动也不高亮

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:706-715`（skipLeaves 18 条）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:723-733`（markLeaves 11 条）→ `addLeafItems` → `openPage`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:792-796`）`putExtra("highlight", name)`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:705` 注释还写「名字必须与页内 SettingSection.name 严格一致」；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingSkipActivity.kt` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingMarkCategoryActivity.kt` 全页不读 highlight（grep 命中 0，只有 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingSkipActivity.kt:29-30` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingMarkCategoryActivity.kt:22` 注释提到 `poi_highlight`）
- **差异**：同样走 openPage 的叶子页里，`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingInfoActivity.kt:77`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingRepliesActivity.kt:60`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPrefActivity.kt:175`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingTerminalPlayerActivity.kt:37`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:269` 都调了 `scrollToHighlight`，只有这两页没有；`docs/review/fix-progress.md:2794` 的 L2 验收写的正是「搜『跳广告』是否正好只命中一条并高亮到页内那一行」
- **影响**：搜「片头片尾」「广告片段」点进去只停在页顶，要自己翻
- **建议**：可补充 —— 两页 onCreate 补 `scrollToHighlight(sections, intent.getStringExtra("highlight"))`（照 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingTerminalPlayerActivity.kt:37`）
- **置信**：已核实（主审已复核）

#### 中危

##### S3 索引里低电量两项的说明串成了「新消息通知」的说明

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:609-616` —— 「低电量提醒」「低电量阈值」两条的 desc 都写成 `text(R.string.settingtext_settingsindex_042)`；B 侧 `app/src/main/res/values/strings.xml:1661` —— `settingtext_settingsindex_042`＝「发现新消息时在通知栏提醒」，是 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:600-603`「新消息通知」那条的说明；页内真正的说明是 `desc_battery_low`（`app/src/main/res/values/strings.xml:4091`）/ `desc_battery_low_threshold`（`app/src/main/res/values/strings.xml:4093`），`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1173-1177` 用的就是它们
- **差异**：索引里「低电量提醒」「低电量阈值」两条的说明写成了「新消息通知」的说明资源，页内用的却是各自的 `desc_battery_low` / `desc_battery_low_threshold`
- **影响**：用户在搜索结果里看到的两条低电量设置，说明文字是「发现新消息时在通知栏提醒」，与设置本身无关，会误判这两项是通知开关
- **建议**：可补充 —— 分别改成 `R.string.desc_battery_low` / `R.string.desc_battery_low_threshold`
- **置信**：已核实（抽样复核属实）

##### S4 「缓存失败提示」被排在「低电量」小标题下面

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1172` —— `title("低电量")`，其后 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1173` 低电量提醒、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1175-1185` 低电量阈值；B 侧同文件 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1186-1187` —— `switch("缓存失败提示", getString(R.string.desc_download_fail_notify), SettingsKeys.DOWNLOAD_FAIL_NOTIFY_ENABLE, true)`，成了「低电量」段的第三行
- **差异**：「缓存失败提示」这一行被排在「低电量」小标题下面，成了该段的第三行，而它本身是下载通知开关
- **影响**：用户会以为它属于低电量提醒
- **建议**：可补充 —— 给 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1186` 前面补一个 `title(...)`（如「下载通知」），或挪到「通知开关」段末尾
- **置信**：已核实

##### S5 搜索设置的「重置」按钮：排序立即落盘，开关要等离开页面

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingSearchActivity.kt:69-80` —— `resetToDefault()` 只改 4 个 `isChecked` + `putString(SEARCH_CATEGORY_SORT, "")` + `MsgUtil.showMsg(...)`，4 个开关不落盘；B 侧同文件 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingSearchActivity.kt:85-100` `save()` 写 4 个布尔，`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingSearchActivity.kt:102-105` `onDestroy → save()`；而排序在 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingSearchActivity.kt:77` 已经立即写进存档
- **差异**：「重置」只把四个分类开关的界面状态改掉，排序立即落盘，四个开关要等 `onDestroy` 里的 `save()` 才落盘
- **影响**：点重置后若进程被杀或页面被系统回收，四个分类开关没被重置，但提示已经弹了
- **建议**：可补充 —— `resetToDefault()` 末尾直接调 `save()`
- **置信**：已核实

##### S6（已并入 T8）

- 本条与「顶栏与导航」专题的 T8 是同一件事，完整内容见 3.8 节的 T8。

##### S7 「播放器界面（实验性）」整页设置项（主列表 19–20 行 + 27 个按钮选择行）搜不到

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:141-153` —— 只有页级条目（keywords 含「播放器按钮」等别名）；B 侧页内 navRow 行 19–20 行（随布局容量变化，另有 27 个按钮选择行与分组成员行），索引里一条都没有 —— `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerUiActivity.kt` 的 `navRow(` 调用点 14 处（该文件 `:166`、`:175`、`:181`、`:202`、`:211`、`:216`、`:221`、`:226`、`:231`、`:237`、`:242`、`:292`、`:347`、`:454`，`:599` 是定义），主列表 `rebuildRows`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerUiActivity.kt:143-253`）的行数随存档布局与实测容量变化（`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerUiLayout.kt:81-90` 的 `DEFAULT` + `app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerUiLayout.kt:106` `CAPACITY_FALLBACK = 3` 时是 19 行；按 `Region.capacity` 5/5/3/3 算是 20 行），另有选择器卡片 `app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerButtons.kt:128-161` 的 `ALL` = 27 个按钮行（每按钮一行在 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerUiActivity.kt:453-458`）与分组卡片成员行（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerUiActivity.kt:292`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerUiActivity.kt:347`）；该页元素卡片用到的 4 个 id 在索引里是有的，但归在终端播放器页下 —— `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerUiActivity.kt:536` `setting_player_ui_show_title` ↔ `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:679`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerUiActivity.kt:537` `setting_player_ui_show_battery` ↔ `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:680`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerUiActivity.kt:538` `setting_player_ui_show_clock` ↔ `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:681`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerUiActivity.kt:548` `setting_player_swipe_seek_scale_name` ↔ `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:633`，它们是 `onElementClick` 元素卡片里的 `pick(...)` 开关（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerUiActivity.kt:530-557`），不是 navRow 行；对比终端播放器页 68 项逐条收录（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:618-703` 那次 `addLeafItems`，其中 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:620-702` 是 68 个 `text(R.string.*)` 参数，`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:618` 是页面名参数）
- **差异**：「播放器界面（实验性）」页的 navRow 行、27 个按钮选择行与分组卡片成员行在搜索索引里都没有条目，而同一族的终端播放器页 68 项逐条收录；该页元素卡片用到的 4 个 id 虽在索引里，但归在终端播放器页下
- **影响**：用户在设置搜索里搜「播放器界面」下的具体项（navRow 行、按钮选择行）搜不到，只能整页翻；同一族的终端播放器页 68 项却都能搜到
- **建议**：可补充 —— 按 `docs/review/fix-progress.md:2788` 的口径补录；是否刻意不逐条收需拍板
- **置信**：已核实（索引无这些名字；是否刻意未查证）；计数与范围按主审抽样复核结论重写

##### S8 8 个开关有入口没索引

- **证据**：A 侧（页面有）`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1186`「缓存失败提示」、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1447-1452` 私信名字跑马灯（`setting_private_msg_name_marquee`，`app/src/main/res/values/strings.xml:278`）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPrefActivity.kt:109-110` 玩具页禁用右划返回（`setting_toy_no_swipe`，`app/src/main/res/values/strings.xml:4256`）；`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:230` 进度条阻尼微调、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:276` 短视频音量调系统音量（`app/src/main/res/values/player_port_strings.xml:23`）、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:305` 合集：循环播放、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:311` 合集：自动连播、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:381` 缩放到头震动提示；B 侧（索引无）`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt` 全文不含这 8 个资源 id 或字面量（逐个 grep 命中 0）
- **差异**：这 8 个开关在设置页里有入口，搜索索引里没有任何对应条目
- **影响**：用户搜「缓存失败提示」「私信名字跑马灯」「玩具页禁用右划返回」这类词时搜不到，只能逐页翻设置；索引与页面的覆盖不一致，别的设置项能搜到、这几个搜不到
- **建议**：可补充 —— 各补一条 Entry
- **置信**：已核实（抽样复核属实）

##### S10 设置页里还有 6 处用户可见中文没进 strings.xml

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1172` `title("低电量")`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1186` `switch("缓存失败提示", …)`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1484` `"纹理线性过滤"`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1912-1914` `switch("允许Logu.v"/"允许Logu.d"/"允许Logu.i", …)`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPrefActivity.kt:74` `"搜索历史"`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPrefActivity.kt:147` `"表冠兼容模式"`；B 侧 `docs/agents/dev-conventions.md:115-118`；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/SettingsAdapter.kt:294-295`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/SettingsAdapter.kt:318-324`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/SettingsAdapter.kt:630` 每个 holder 显示前都过 `SettingText.resolve`，而 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingText.kt` 的 MAP 里没有这 6 个名字 → 原样显示
- **差异**：这 6 处用户可见中文是字面量，既没进 `strings.xml`，也不在 `SettingText.kt` 的 MAP 里，`SettingsAdapter` 的 `resolve` 兜不住
- **影响**：索引必须跟着用同一字面量当匹配键（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:450`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:455`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:758-762`），改一处忘另一处就搜不到
- **建议**：可补充 —— 补 6 条 string + SettingText.MAP 映射，索引里对应字面量换成同一资源
- **置信**：已核实

##### S15 终端播放器设置（68 项）在播放器选择页只能长按进入

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:82-87` —— 长按「内置播放器」卡片才进 `SettingTerminalPlayerActivity`；B 侧同文件 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:47`（清晰度）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:52-54`（声音输出）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:57-59`（播放器界面）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:63-65`（跳过设置）—— 四个子页都有可见入口行
- **差异**：同一页的五个子页里四个有可见入口行，只有终端播放器设置要长按「内置播放器」卡片才能进
- **影响**：用户不知道长按卡片能进终端播放器设置，这一整页设置没有可见入口，只能靠偶然长按发现
- **建议**：可补充 —— 在卡片 desc 或下方加一行 nav（也可只写「长按进入终端播放器设置」）
- **置信**：已核实

#### 低危

##### S9 索引里「私信未读标记」的说明与标题重复

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:419-422` —— name 与 desc 都是 `R.string.settingtext_settinggroupactivity_070`＝「私信未读标记」（`app/src/main/res/values/strings.xml:1530`）；B 侧同文件 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:415-418`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:423-425` 兄弟条目 desc 都是另一条 `settingtext_settingsindex_0xx`；页内 desc 是 `R.string.desc_private_msg_unread_badge_enable`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1444`，`app/src/main/res/values/strings.xml:277`）
- **差异**：索引里「私信未读标记」的说明与标题用了同一个资源，而兄弟条目都用另一条说明资源，页内真正的说明是 `desc_private_msg_unread_badge_enable`
- **影响**：搜索结果里这一条的标题和说明都是「私信未读标记」，用户看不到它是干什么的（页内那句说明在搜索结果里丢了）
- **建议**：可补充 —— desc 改成 `R.string.desc_private_msg_unread_badge_enable`
- **置信**：已核实

##### S11 搜索设置页的开关行是自绘的，少了说明行与卡片外边距

- **证据**：A 侧 `app/src/main/res/layout/activity_setting_search.xml:58-130` —— 5 个 MaterialCardView 无 `layout_margin`、内含 MaterialSwitch、没有 desc TextView；行间距靠 `app/src/main/res/layout/activity_setting_search.xml:48-55` 的 `divider=@drawable/empty`（`app/src/main/res/drawable/empty.xml`，size 0dp × `@dimen/linearlayout_divider`）；B 侧 `app/src/main/res/layout/cell_setting_switch.xml:2-31` —— 卡片 `marginHorizontal=@dimen/activity_padding_horizontal`、`marginVertical=@dimen/list_margin_vertical`，`app/src/main/res/layout/cell_setting_switch.xml:22-31` 有 `setting_switch_desc`（CardCaption + 12sp）；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/SettingsAdapter.kt:146-194`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/SettingsAdapter.kt:316-339` 用它
- **差异**：搜索设置页的开关行是自绘布局，没有说明行，卡片也没有外边距；设置族其它开关行用 `cell_setting_switch`，带说明行与卡片外边距
- **影响**：同一个开关在搜索设置页和设置族其它页看起来不是一套（少一行说明、卡片贴边），用户在搜索设置页看不到开关的说明文字
- **建议**：可补充 —— 改用 `cell_setting_switch`（或至少补 `marginVertical`）；是否刻意不要 desc 需拍板
- **置信**：已核实

##### S12 「缓存页文件夹入口」资源早就有，却仍双写字面量且注释过期

- **证据**：A 侧 `app/src/main/res/values/strings.xml:3826` —— `setting_cache_folder_page`＝「缓存页文件夹入口」，且 `app/src/main/java/com/RobinNotBad/BiliClient/util/UiText.kt:946` 已映射；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1471-1476` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:449-452` 仍用字面量，索引注释 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:447-448` 还写「页内名字是尚未进 strings.xml 的中文字面量」
- **差异**：「缓存页文件夹入口」的资源与 `UiText` 映射都已有，页面与索引却仍双写字面量，索引注释还停留在「尚未进 strings.xml」
- **影响**：改这一处文案要同时改页面、索引两处字面量，漏一处就搜不到；过期注释会误导后来者以为资源还没有
- **建议**：可补充 —— SettingText.MAP 补映射，页面与索引都改用资源，注释同步
- **置信**：已核实

##### S13 纯列表页一半用独立 Activity、一半用 group_type 分组

- **证据**：A 侧（独立 Activity）`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingInfoActivity.kt:23-59`（10 个 switch）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingRepliesActivity.kt:24-28`（5 个 switch）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingMarkCategoryActivity.kt:41-55`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingTerminalPlayerActivity.kt:27`（`PlayerSettingsGroups.flatten(this)`）；B 侧（group_type 分组）`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1162` buildNotifyGroup、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1199` buildDisguiseGroup、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1610` buildFeedbackGroup、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1693` buildBlockedAuthorsGroup、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1730` buildTranslateGroup、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1848` buildBlockedKeywordsGroup；约定 `docs/agents/dev-conventions.md:24-31` 的判据是「有无自定义交互」
- **差异**：同样是纯列表页，一半做成独立 Activity、一半做成 `SettingGroupActivity` 里的 group_type 分组，与约定的「有无自定义交互」判据对不上
- **影响**：同类页面有两种实现形态，新增纯列表页时没有可依循的样板，改动一种形态不会自动覆盖另一种
- **建议**：需拍板 —— 把纯列表页收成 group_type，还是把约定改成「按历史形态，只有新页才按判据选」
- **置信**：已核实

##### S14 屏蔽作者子页没有添加入口，屏蔽词子页有

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1693-1723` —— 空则只 `title(text_blocked_authors_empty)` 就 return；非空时每项 nav + `TerminalDialog.confirm` 解封；B 侧同文件 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1848-1871` —— 首行 nav「添加」→ `TerminalDialog.input`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1854-1870`），其后每项 nav + confirm 移除
- **差异**：屏蔽作者子页没有添加入口，屏蔽词子页首行有「添加」入口
- **影响**：用户在屏蔽作者子页里无法添加屏蔽对象（空态只有一行文字），只能从别的页面绕；两个同类子页的操作能力不一致
- **建议**：需拍板 —— 是否补添加入口（作者要 mid，只能从搜索/最近观看选），或把空态文案改成「在视频页长按作者 → 屏蔽」
- **置信**：已核实（两侧代码）；「刻意」属推测

##### S16（已并入 D2）

- 本条与「弹窗与输入」专题的 D2 是同一件事，完整内容见 3.1 节的 D2。

##### S17 播放器选择页摘要兜底文案「默认」是硬编码

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:117` —— `?: UiText.of("默认")`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/UiText.kt:1015-1018`（MAP 未命中原样返回），`app/src/main/res/values/*.xml` 无「默认」；同页清晰度摘要用 `R.string.net_quality_follow_default`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingQualityActivity.kt:114-119`）
- **差异**：播放器选择页的摘要兜底文案「默认」是字面量，同页清晰度摘要走的是资源 `net_quality_follow_default`
- **影响**：「默认」不进资源就无法统一改写与翻译；同页两处摘要一个走资源、一个写字面量，改文案时容易只改一处
- **建议**：可补充 —— 加一条 string 或复用 `net_quality_follow_default`
- **置信**：已核实

##### S18 终端播放器 13 个设置项没有说明文案

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:197-198`（长按加速，desc `""`）、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:209-210`（双击快进）、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:252-253`（双击快进秒数 input_int）等 13 项（`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:197`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:209`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:252`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:369`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:371`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:373`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:479`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:481`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:521`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:536`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:540`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:542`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:592`）；B 侧同文件 30 项用 `R.string.desc_*`（如 `app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:226-227`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:249-251`、`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:272-274`）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingInfoActivity.kt` 10/10、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingRepliesActivity.kt` 5/5 都有 desc
- **差异**：终端播放器设置里 13 项的 desc 是空串，同文件另外 30 项都有 `R.string.desc_*` 说明
- **影响**：用户在这 13 项上得不到任何说明（长按加速、双击快进秒数这类没有解释），而相邻项都有说明，同一页里说明时有时无
- **建议**：可补充 —— 给这 13 项补 `desc_*`；是否刻意保持简短需拍板
- **置信**：已核实（3 项逐行读过，其余由脚本统计）

##### S19 同样是按钮行，一个进了索引、一个没进

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1820` —— 翻译分组 `button(getString(R.string.btn_translate_reset))`（「恢复默认设置」，`app/src/main/res/values/strings.xml:4187`）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:709` —— `skipLeaves.add(text(R.string.player_sb_clear_ignored_name))`，而 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingSkipActivity.kt:173-194` 也是 `"button"` 行（「清除「不准」记录」）
- **差异**：`docs/review/fix-progress.md:2788` 的口径写「『恢复默认 / 查看预览』这类按钮不进」，但同为按钮的「清除「不准」记录」进了索引
- **影响**：用户搜「恢复默认设置」搜不到这一行，搜「清除不准记录」却搜得到；同一个口径下两类按钮一个能搜到、一个不能
- **建议**：需拍板 —— 口径是否改成「有副作用的按钮也收」；若是则补 `btn_translate_reset` 一条
- **置信**：已核实

##### S20 四个播放器按钮开关键已无任何读写

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/SettingsKeys.kt:679` `PLAYER_UI_SHOW_DANMAKU_BTN`、`app/src/main/java/com/RobinNotBad/BiliClient/util/SettingsKeys.kt:680` `PLAYER_UI_SHOW_QUALITY_BTN`、`app/src/main/java/com/RobinNotBad/BiliClient/util/SettingsKeys.kt:681` `PLAYER_UI_SHOW_PAGE_BTN`、`app/src/main/java/com/RobinNotBad/BiliClient/util/SettingsKeys.kt:683` `PLAYER_UI_SHOW_LOCK_BTN`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:738-739` 注释称这五个开关已在 26.11.06 删除；全仓 grep `SettingsKeys.PLAYER_UI_SHOW_*` 只剩 `app/src/main/java/com/RobinNotBad/BiliClient/util/SettingsKeys.kt:678` `PLAYER_UI_SHOW_ROTATE_BTN` 在 `app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt` 有引用
- **差异**：四个播放器按钮开关键常量已无任何读写点，索引注释说它们已在 26.11.06 删除，常量却还留着
- **影响**：留着四个死常量，后来者可能以为这几个开关还存在并去接它们，与索引注释「已删除」的说法不一致
- **建议**：可补充 —— 删掉这四个常量（保留 `app/src/main/java/com/RobinNotBad/BiliClient/util/SettingsKeys.kt:678`），或加注释写明已废弃
- **置信**：已核实

##### S21 设置主页与搜索索引的一级分组顺序不同

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingMainActivity.kt:92-105` —— player、account、ui、content、bangumi、notify、disguise、download、migration、lab、about、dev；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:87-138` —— player、account、ui、content、notify、disguise、download、lab、about、bangumi、migration
- **差异**：设置主页的一级分组顺序与搜索索引的分组顺序不同（`bangumi`、`notify`、`disguise`、`migration`、`lab`、`about` 的相对位置不一致）
- **影响**：用户在主页看到的分组顺序与搜索结果里的分组顺序对不上，同一个设置在两处的位置不同，找起来要重新适应
- **建议**：可补充 —— 让 `SettingsIndex.build()` 复用主页顺序
- **置信**：已核实

##### S22 「播放器界面」页顶栏右侧是按钮而不是时钟

- **证据**：A 侧 `app/src/main/res/layout/activity_setting_player_ui.xml:15-44` —— pageName `layout_toStartOf="@id/btnFull"`，右侧是 `btnFull`（12sp），布局里没有 timeText；B 侧 `app/src/main/res/layout/activity_setting_player_choose.xml:31-41`、`app/src/main/res/layout/activity_setting_search.xml:29-39`、`app/src/main/res/layout/activity_setting_main.xml:31-40` —— 右侧都是 PageClock 时钟
- **差异**：「播放器界面」页的顶栏右侧是「全屏」按钮，布局里没有时钟；设置族其它三页右侧都是 PageClock 时钟
- **影响**：设置族里只有这一页顶栏没有时钟，同类页面的顶栏形态不一致
- **建议**：需拍板 —— 是否为「全屏」按钮刻意让位；若是可接受，建议在布局里写注释说明
- **置信**：已核实（刻意属推测）

#### 已核实一致

- list_choose 回写链路完整：全仓 5 个用 list_choose 的页面（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1935-1939`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingTerminalPlayerActivity.kt:47-50`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingSkipActivity.kt:56-58`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPrefActivity.kt:184-187`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerUiActivity.kt:115-117`）都覆写了 onActivityResult 并调 `applyListChooseResult`。
- 控件形态统一：开关一律 `cell_setting_switch` + `Widget.ReBili.SettingsSwitch`，单选一律 `listChoose`（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/SettingsAdapter.kt:661-692`），输入一律 input/input_int/input_float，跳转一律 nav。
- 默认值与类型：129 条带 key 的设置项对全仓 325 处读取点，没有同一键默认值不同，也没有 input 类型与 getInt/getFloat/getString 错配（`DOWNLOAD_AUTO_RECONNECT` 的疑似命中核实为误报）。
- 外观候选值：ColorMode(2) / UiStyle(3) / MenuStyle(7) / CornerStyle(2) / CardStrokeStyle(3) / TextLineSpacing(2) / CardStyle(2) / GlassPreset(3) / AmbientGlow(5) / BG_FIT(2) / BG_SCRIM(4) 的 DISPLAY_NAMES 与 VALUES 数量逐一对齐，每个模块都有 normalize() 回落；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:622-655` 的 optionsOf 与各模块常量一致。
- 两套界面风格都覆盖：经典风格开关由 ClassicSwitchFactory 在 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:864-874` 整棵内容视图统一替换（含搜索设置页的 MaterialSwitch），UiStyle.applyTo 叠覆盖层。
- 顶栏手势/圆屏/顶栏高度：`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:635-646` 的 onStart 对所有页面统一装 setTopbarExit / setRound / TopbarIsland.attach，`setContentView` 页与 `asyncInflate` 页完全一致。
- 菜单设置 vs 我的页面设置：同一套行布局（`app/src/main/res/layout/item_menu_setting.xml` / `app/src/main/res/layout/item_menu_setting_header.xml`）、同一 toFinal 换算、每次 onMove 立即落盘、ItemTouchHelper + dragCallback。
- 开发者分组门控一致：`app/src/main/java/com/RobinNotBad/BiliClient/BiliTerminal.kt:299` `isDebugBuild() = BuildConfig.DEBUG`，`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingMainActivity.kt:277`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:744`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1902` 三处同判据。
- 说明文案：`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingInfoActivity.kt` 10/10、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingRepliesActivity.kt` 5/5 都有 `desc_*`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingSkipActivity.kt` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingMarkCategoryActivity.kt` 的空 desc 全是 title 行或 button 行。
- 灵动岛三处门控一致：`app/src/main/java/com/RobinNotBad/BiliClient/ui/widget/IslandPolicy.kt:81`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/AppearanceTree.kt:298-301`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:548-551`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:59-60` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:289-290`。

#### 刻意差异

- 灵动岛整组永久关闭：`app/src/main/java/com/RobinNotBad/BiliClient/ui/widget/IslandPolicy.kt:81` `FEATURE_ENABLED = false`，`app/src/main/java/com/RobinNotBad/BiliClient/ui/widget/IslandPolicy.kt:76-79` 注释「26.11.15 用户要求永久关闭」；buildIslandGroup（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:910-965`）因此不可达。
- 菜单设置只能单向拖、我的页面设置双向可拖：`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingMySpaceActivity.kt:15-20` 与 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/MySpaceSettingAdapter.kt:14-21` 注释声明「交互与菜单设置一致，区别是更多列表本身也可排序」。
- 搜索设置页「视频」分类开关锁定：`app/src/main/res/layout/activity_setting_search.xml:62-73` 注释（26.11.05 修的 `checked/clickable/enabled=false`），`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingSearchActivity.kt:32` 兜底置 true。
- 「复制播放器诊断信息」不进索引：`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:684-685` 注释 + `docs/review/fix-progress.md:2789`。
- 分组小标题与「恢复默认 / 查看预览」按钮不进索引：`docs/review/fix-progress.md:2788` 收录口径原文。
- 「允许Logu.d / 允许Logu.i」没有自己的说明：`app/src/main/res/values/strings.xml:123` `setting_lab_logv` 正文写明「下面那两个开关同理」。
- 新版播放器三个入口已整体移除：`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1440-1442` 注释，判据收在 `app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerUiSwitch.kt`。
- 「圆屏列表」等五项并入 AppearanceTree：`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:458-460` 注释；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1468` 注释「同一个 key 只能有一个入口」。
- 跳过设置页不出现「精彩时刻」类别：`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingSkipActivity.kt:29-30` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingMarkCategoryActivity.kt:22` 注释。
- 索引用字面量当匹配键：`docs/review/fix-progress.md:2788` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:447-448`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:453`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt:755-756` 注释——当时的判断；现已核实 `setting_cache_folder_page` 资源其实存在（见 S12）。

### 3.5 详情页（E）

#### 高危

##### E1 动态详情页的「分享」按钮可见但点击/长按都没有任何反应

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicInfoFragment.kt:96-97` —— `DynamicHolder(dynamicView, …, false)` + `showDynamic(ctx, dynamic, false)`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:1014-1026` —— `if (item_dynamic_share != null && clickable)` 才挂分享监听，`clickable` 全文件只有 :821 / :979 / :1014 三处
- **差异**：列表里能用的分享按钮，在详情页里因为 `clickable=false` 变成死按钮；视频（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:853-874`）、番剧（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/BangumiInfoFragment.kt:262`、:975-999）、文章（`app/src/main/java/com/RobinNotBad/BiliClient/activity/article/OpusInfoActivity.kt:145-162`）、直播（`app/src/main/java/com/RobinNotBad/BiliClient/activity/live/LiveInfoActivity.kt:333-350`）都有可用分享
- **影响**：用户在动态详情页点「分享」以为卡死；只能走「管理」菜单（还要求 `canDelete||canEdit`，`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicInfoFragment.kt:112`）
- **建议**：可补充 —— 详情页传 `clickable=true` 但不挂「整卡进详情」那套，或单独给分享按钮挂监听
- **置信**：已核实（主审已复核）

##### E2 动态详情页里点「评论」入口会再叠一个详情页，而不是切到本页的评论页

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:1112-1137` —— 评论入口**没有** `clickable` 判断，点击 → `enterDynamicDetailPage(context, dynamicId, position, COMMENT_PAGE_ONLY=0L)`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalContext.java:220-234` —— 该入口 `new Intent(context, OpusInfoActivity.class)`，`app/src/main/java/com/RobinNotBad/BiliClient/activity/article/OpusInfoActivity.kt:107-115` 因 `seek_reply != -1L` 直接 `currentItem = 1`
- **差异**：本页已经有评论分页（`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicInfoActivity.kt:54-56` 挂了 `ReplyFragment`），但页内按钮不走 ViewPager，而是新开一个 `OpusInfoActivity`（渲染的是文章/opus 形态）
- **影响**：同一楼连点会叠层，返回要按好几下；新页与当前页头部/互动区形态还不同（见 E8）
- **建议**：可补充 —— 详情页内把评论入口改成切本页 ViewPager
- **置信**：已核实（主审已复核）
- 参见 T5
- 参见 R11

#### 中危

##### E3 番剧详情没有点赞/投币/收藏/三连，视频详情有

- **证据**：A 侧 `app/src/main/res/layout/fragment_media_info.xml:304-369` —— 只有 `btn_play` / `btn_mute_play` / `btn_follow`（追番）/ `btn_cache` / `btn_share`，无互动卡；B 侧 `app/src/main/res/layout/fragment_video_info.xml:270-363`（三格互动卡）+ `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:646-651`（初始态）、:749-805（点赞/投币/收藏）、:979-1036（长按三连）
- **差异**：番剧详情页没有稍后再看入口；视频侧的入口在 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:810`，另有卡片长按菜单 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardMenu.kt:214` 与短视频 `app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1463`；番剧还缺笔记、AI 总结
- **影响**：在番剧详情页用不到视频详情页已有的稍后再看、笔记与 AI 总结，这三项只能从视频侧（详情页、卡片长按菜单、短视频）进入。
- **建议**：需拍板 —— `app/src/main/java/com/RobinNotBad/BiliClient/api/LikeCoinFavApi.java:20-71` 只有 aid 口径的 like/coin/triple，做 PGC 互动要新增接口；追番已部分覆盖「收藏」心智
- **置信**：已核实（布局与代码两侧）；「接口不支持」为推测

##### E4 番剧详情的评论区里，时间点不是可点链接（视频详情可以）

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoActivity.kt:129` —— `bindCommentTimeJump(videoInfo)` 只在 `initVideoInfoView()`（视频分支）调用，:155-159 注入 `videoDurationSec` 与 `onSeekToTime`；B 侧 同文件 :81-108 —— 番剧分支 `initMediaInfoView()` 不调，`app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:311-313`、:437-438 仅在 `videoDurationSec > 0` 时 `CommentTimeStamps.linkify`
- **差异**：视频详情评论区的时间点可点跳转，番剧详情评论区的时间点只是普通文字
- **影响**：番剧详情评论区里的时间点点了没反应，用户要跳到某个时间点只能回视频详情页的评论区。
- **建议**：可补充 —— 番剧分支按 `currentEpisode()` 的时长绑一次，切集时更新
- **置信**：已核实

##### E5 视频详情收藏走收藏夹选择页，文章详情直接调接口收藏

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:799-805` —— `layout_fav` → `AddFavoriteActivity`（带 aid/bvid）+ `favLauncher` 回传；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:382-429` —— `btn_fav` 直接 `ArticleApi.favorite/delFavorite` 或 `OpusApi.favoriteOpus(id, true/false)`
- **差异**：视频详情收藏先选收藏夹，文章详情直接调接口
- **影响**：文章收藏无法选择收藏夹；误触即取消收藏且无二次确认
- **建议**：需拍板 —— 文章是否也接收藏夹选择页
- **置信**：已核实

##### E6 视频详情收藏后不刷新收藏数，文章详情刷新

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:96-120` —— `favLauncher` 回传只改 `info.stats.favoured` + `setToggleIcon`，不改 `stats.favorite`、不刷新 `favLabel`（该控件全文件仅 :589 / :711 / :1017 三处）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:382-429` —— 成功/失败都 `stats.favorite ±1` 并刷新 `favLabel`
- **差异**：视频详情收藏后收藏数不变，文章详情会刷新
- **影响**：视频详情收藏后看到的收藏数是旧值，与文章详情收藏后立刻更新的数字对不上。
- **建议**：可补充 —— 回传时按 `RESULT_ADDED/DELETED` 同步 `favLabel`
- **置信**：已核实

##### E7 视频详情的互动卡恒显三格，文章/动态详情会按禁用标志隐藏

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/api/VideoInfoApi.java:163-172` —— 手写 `Stats`，只填 view/like/coin/reply/danmaku/favorite/coin_limit；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/model/Stats.java:27-32`（有 `like_disabled` / `coin_disabled` / `fav_disabled`）与 :98-129 `fromOpus`，`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:336-341` 按标志把对应格设 GONE
- **差异**：视频详情的互动卡恒显三格，文章/动态详情会按禁用标志隐藏
- **影响**：视频详情页会摆出当前不可用的互动格，文章与动态详情页则不会，同类详情页的互动区看起来不是一套。
- **建议**：可补充 —— `VideoInfoApi` 解析 `forbidden` / `hidden`，或与文章一致地隐藏
- **置信**：已核实

##### E8 动态详情页直接复用列表卡片当详情页，没有独立头部与互动卡

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicInfoFragment.kt:60-131` —— 代码里 new 一个 `LinearLayout`，把 `R.layout.cell_dynamic` inflate 进去当整页内容；B 侧 `app/src/main/res/layout/cell_dynamic.xml:138-201` —— 互动区是一行 14sp 文字按钮，对照视频 `app/src/main/res/layout/fragment_video_info.xml:270-363`、文章 `app/src/main/res/layout/cell_article_end.xml:94-188` 的三格图标卡
- **差异**：动态详情页没有独立头部与互动卡，直接复用列表卡片
- **影响**：动态详情页里看不到详情页应有的作者头部与互动入口，互动只能回列表卡片上做。
- **建议**：需拍板 —— 动态本身无投币/收藏概念，是否只统一「点赞/分享」形态
- **置信**：已核实

##### E9 视频详情与番剧详情页内都没有「评论」入口按钮，只能靠左右滑动

- **证据**：A 侧 `app/src/main/res/layout/fragment_video_info.xml`（483 行）与 `app/src/main/res/layout/fragment_media_info.xml`（371 行）—— grep `comment|reply|评论` 零命中；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoActivity.kt:110-147`（视频）与 :81-108（番剧）—— 评论只能靠 ViewPager 滑到第 2 页
- **差异**：视频详情与番剧详情页内都没有「评论」入口按钮
- **影响**：在这两个详情页里没有可见的评论入口，用户不知道评论区要左右滑才能到，只能靠偶然滑动发现。
- **建议**：可补充 —— 在互动卡旁或元信息行加一颗「评论」入口，点了切 ViewPager
- **置信**：已核实（视频/番剧）；笔记/投票是否有评论区未逐行核实

##### E10 详情页标题字号有五套口径

- **证据**：A 侧 `app/src/main/res/layout/fragment_video_info.xml:53-61`（`TextAppearance.ReBili.CardTitle` + `?attr/reBiliTextSizeCardTitle`）、`app/src/main/res/layout/cell_article_head.xml:86-95`（同 TextAppearance + `@dimen/text_title`）、`app/src/main/res/layout/fragment_media_info.xml:51-60`（写死 16sp，无 TextAppearance）；B 侧 笔记 `app/src/main/res/layout/cell_note_header.xml:11-17`（15sp bold 无 textAppearance）、直播 `app/src/main/res/layout/activity_live_info.xml:96-105`（13sp 无 bold）、投票 `app/src/main/res/layout/activity_vote_info.xml:72-78`（16sp bold）、合集/系列 `app/src/main/res/layout/cell_collection_info.xml:9-19`（无字号）、用户空间 `app/src/main/res/layout/cell_user_info.xml:21-31`（无字号）
- **差异**：`?attr` 随外观主题变（`app/src/main/res/values/themes_ui_style.xml:106` 等），`@dimen/text_title` 随屏宽档变（`app/src/main/res/values/dimens.xml:23` = 15sp / `app/src/main/res/values-w300dp/dimens.xml:6` = 16sp），写死值两套风格下都不变
- **影响**：同一个详情页标题在换外观主题或换屏宽档后字号可能跟着变、也可能不变，各详情页的标题字号对不齐。
- **建议**：可补充 —— 统一到 `TextAppearance.ReBili.CardTitle` + `?attr/reBiliTextSizeCardTitle`
- **置信**：已核实

##### E11 元信息行只有视频详情走 CardCaption + `?attr/reBiliCardMetaAlpha`，其余详情页写死字号与透明度

- **证据**：A 侧 `app/src/main/res/layout/fragment_video_info.xml:127-186` —— `TextAppearance.ReBili.CardCaption` + `alpha="?attr/reBiliCardMetaAlpha"` + 12sp + `app:drawableStartCompat`；B 侧 番剧 `app/src/main/res/layout/fragment_media_info.xml:62-126`（写死 12sp + alpha 0.7/0.8/0.5，无图标）、直播 `app/src/main/res/layout/activity_live_info.xml:118-129`、:242-368、笔记 `app/src/main/res/layout/cell_note_header.xml:19-26`、:36-45、投票 `app/src/main/res/layout/activity_vote_info.xml:97-110`、用户空间 `app/src/main/res/layout/cell_user_info.xml:46-98`、:249-296、合集 `app/src/main/res/layout/cell_collection_info.xml:21-35`、:68-78
- **差异**：只有视频详情走 CardCaption + `?attr/reBiliCardMetaAlpha`，其余详情页写死字号与透明度；`?attr/reBiliCardMetaAlpha` 在经典外观下是 0.7、M3 系是 1.0（`app/src/main/res/values/themes_ui_style.xml:112` vs `app/src/main/res/values/themes.xml:136`）
- **影响**：换外观主题时只有视频详情的元信息行会跟着变淡或变实，其余详情页的元信息行保持写死的字号与透明度，同类详情页的元信息看起来不是一套。
- **建议**：可补充 —— 把写死的 alpha/字号换成 token；番剧可作为第一批
- **置信**：已核实

##### E12 用户空间的头部（头像/关注/私信/粉丝数）只在「动态」Tab，切到视频/专栏/收藏夹整块消失

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:64`（全仓唯一 inflate `cell_user_info`）+ `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserDynamicFragment.kt:103-108`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserVideoFragment.kt:115-123`（列表区只有 `include fragment_simple_refresh`，见 `app/src/main/res/layout/fragment_user_video.xml:117-127`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserArticleFragment.kt:39-61`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserFavoriteFragment.kt:40-58`
- **差异**：用户空间的头部（头像/关注/私信/粉丝数）只在「动态」Tab，切到视频/专栏/收藏夹整块消失
- **影响**：用户空间切到视频、专栏或收藏夹 Tab 后看不到头像、关注、私信与粉丝数，这些操作只能切回动态 Tab 才能做。
- **建议**：需拍板 —— 是抽成公共头部还是每个 Tab 各挂一份
- **置信**：已核实

##### E13（已并入 LL7）

- 本条与「列表加载与状态」专题的 LL7 是同一件事，完整内容见 3.3 节的 LL7。

##### E14 笔记详情没有任何分享/复制链接入口

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteDetailActivity.kt:25-125`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/note/` 与 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/note/` grep `ShareSheet|btn_share|copyText|setCopy|jumpToUser` 0 命中；`app/src/main/res/layout/activity_simple_refresh.xml:58-72` 的 `btn_share` 默认 gone 且未打开）；B 侧 视频 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:853-874`、番剧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/BangumiInfoFragment.kt:262`、:975-999、文章 `app/src/main/java/com/RobinNotBad/BiliClient/activity/article/OpusInfoActivity.kt:145-162`、直播 `app/src/main/java/com/RobinNotBad/BiliClient/activity/live/LiveInfoActivity.kt:333-350`
- **差异**：笔记详情没有任何分享/复制链接入口，其余四类详情页都有
- **影响**：笔记详情页没有其他四类详情页都有的分享与复制链接入口，笔记内容无法从详情页分享出去。
- **建议**：可补充 —— 打开顶栏 `btn_share` 走 `ShareSheet`；笔记链接格式属推测
- **置信**：已核实（抽样复核属实）

##### E15 笔记详情没有评论区入口

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteDetailActivity.kt:83-85`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/note/` grep `ReplyFragment|ReplyInfoActivity|reply` 0 命中）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoActivity.kt:125`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/article/OpusInfoActivity.kt:113`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicInfoActivity.kt:54`（都挂 `ReplyFragment`）
- **差异**：笔记详情没有评论区入口
- **影响**：用户在笔记详情页找不到任何评论入口，笔记下有没有评论、写了什么在页内无从得知。
- **建议**：需拍板 —— 可能在私有侧；公开侧未见实现
- **置信**：已核实

##### E16 笔记详情的作者只显示一行文本，不能点进用户空间

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/note/NoteContentAdapter.kt:115-136` + `app/src/main/res/layout/cell_note_header.xml:3-45`（作者是纯文本行）；B 侧 `app/src/main/res/layout/cell_up_list.xml:16-28` + `app/src/main/java/com/RobinNotBad/BiliClient/adapter/user/UserListAdapter.kt:127-134`（整卡点击 → `BiliTerminal.jumpToUser`）
- **差异**：笔记详情的作者只显示一行文本，不能点进用户空间
- **影响**：笔记详情页的作者名点了没反应，用户想看作者的其他内容只能自己另找入口进用户空间。
- **建议**：可补充 —— 详情接口是否给 mid 未核实，需先确认字段
- **置信**：已核实；mid 可得性为推测

##### E17 投票详情没有加载态也没有空态，任何失败直接 finish()

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/vote/VoteInfoActivity.kt:113-140`（null/IOException/JSONException 三种失败都提示后 `finish()`）、:65-70（voteId 无效直接 finish），`app/src/main/res/layout/activity_vote_info.xml` 无 loading/empty 控件；B 侧 直播 `app/src/main/java/com/RobinNotBad/BiliClient/activity/live/LiveInfoActivity.kt:156` + `app/src/main/res/layout/activity_live_info.xml:399-409`（loading + crossFade）、笔记 `app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteDetailActivity.kt:43-51`、:64-66、:76、用户空间视频 Tab `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserVideoFragment.kt:125-136`、:313-367
- **差异**：投票详情没有加载态也没有空态，任何失败直接 finish()
- **影响**：投票详情加载中与加载失败时页面都没有任何提示，用户只看到页面直接退出，分不清是加载失败还是本来就没有内容。
- **建议**：可补充 —— 失败停在页面 + 空态/重试，别 finish
- **置信**：已核实

##### E18 视频详情与直播详情的作者卡没有关注按钮，只能先进用户空间

- **证据**：A 侧 `app/src/main/res/layout/cell_up_list.xml:1-66`（头像 40dp + 名字 + 签名，无按钮）+ `app/src/main/java/com/RobinNotBad/BiliClient/adapter/user/UserListAdapter.kt:127-134`（整卡点击只 `jumpToUser`），`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt` 全文无 follow；B 侧 `app/src/main/res/layout/cell_user_info.xml:298-311`（`followBtn`）+ `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:162-170`、:290-315
- **差异**：视频详情与直播详情的作者卡没有关注按钮，只能先进用户空间
- **影响**：在这两个详情页想关注作者必须先跳进用户空间，多绕一层。
- **建议**：需拍板 —— 手表屏宽有限，是否在作者卡右侧加关注胶囊
- **置信**：已核实

##### E19 合集详情页与系列详情页的卡片没有长按菜单，订阅季详情页有

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:419-421`、:586-588 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/series/SeriesInfoActivity.kt:138-141` —— 只 `setOnClickListener` + `showVideoCard`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardAdapter.kt:204-228`（`bindClick` → `VideoCardMenu.show`）+ `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:140-167`（仅 `longClickListener != null` 才装长按），`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubSeasonDetailActivity.kt:218-225` 用 `VideoCardAdapter`
- **差异**：合集详情页与系列详情页的卡片没有长按菜单，订阅季详情页有；全仓 `bindClick` 只有 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardAdapter.kt:204` 与 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/HistoryVideoCardAdapter.kt:49` 两处调用
- **影响**：合集与系列详情页的卡片长按没反应，用户用不到订阅季详情页卡片长按已有的快捷菜单。
- **建议**：可补充 —— 两页改用 `VideoCardAdapter` 或补 `bindClick`
- **置信**：已核实（抽样复核属实）

##### E20 合集详情页实际走的 SectionAdapter 没有长按复制与简介链接，带这两个能力的 CardAdapter 是死代码

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:597-615`（SectionAdapter 信息卡只绑 name/desc/playTimes/cover）、:571（分节标题是裸 `TextView(context)`，无字号/颜色/主题 attr）、:647（`item.left = 5`）；B 侧 同文件 :447-448（CardAdapter 才有 `StringUtil.setCopy` + `setLink`），对照视频详情 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:695`、:725、:727
- **差异**：:84-95 的分支要求 `sections == null`，而 `app/src/main/java/com/RobinNotBad/BiliClient/model/Collection.java:16-17` 两个字段都初始化为 `new ArrayList<>()`、`app/src/main/java/com/RobinNotBad/BiliClient/api/VideoInfoApi.java:84-116` 只在 `sections != null` 时赋值 → 公开侧唯一入口（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:972`）永远走 SectionAdapter
- **影响**：公开侧进合集详情页永远走不到带长按复制与简介链接的那条分支，用户在合集详情页用不到这两项。
- **建议**：可补充 —— 把 `setCopy` / `setLink` 补到 SectionAdapter；CardAdapter 去留需拍板
- **置信**：已核实

##### E21 系列详情页没有「上次看到」标记与自动定位，合集页与订阅季页都有

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:151-167`、:423-429、:137-142（`resolveResumeAid` + `ResumeMark` + `scrollToResumePosition`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubSeasonDetailActivity.kt:85-94`、:216-228；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/series/SeriesInfoActivity.kt:111-177` —— 该目录下 grep `resumeAid|ResumeMark|scrollToResumePosition|CollectionResumeStore` 0 命中
- **差异**：系列详情页没有「上次看到」标记与自动定位，合集页与订阅季页都有
- **影响**：系列详情页里看不出上次看到哪一集、也不会自动定位，用户得自己找上次的位置。
- **建议**：可补充 —— 需第三套 key 空间；`app/src/main/java/com/RobinNotBad/BiliClient/player/CollectionResumeStore.kt:161-169` 已说明两套 id 可能撞车
- **置信**：已核实

##### E22 订阅季详情页没有头部信息卡（封面/简介/共 N），合集页与系列页都有；两处注释与现状不符

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:406`、:564 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/series/SeriesInfoActivity.kt:126`（三处 inflate `app/src/main/res/layout/cell_collection_info.xml`）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubSeasonDetailActivity.kt:218-230`（直接 `VideoCardAdapter` 上卡片，无头部），`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:456` 与 :621 的注释仍写「同一个 cell_collection_info 也被订阅合集页复用」
- **差异**：订阅季详情页没有头部信息卡（封面/简介/共 N），合集页与系列页都有；两处注释与现状不符
- **影响**：订阅季详情页看不到封面、简介与总集数，用户在这页得不到合集页与系列页已有的这组信息。
- **建议**：需拍板 —— 是否补信息卡；注释需修正
- **置信**：已核实

##### E23 同一个「选集」概念有五种呈现：方向、封面、时长、起播方式都不同

- **证据**：A 侧 番剧 —— `app/src/main/res/layout/fragment_media_info.xml:285-296`（横向）+ `app/src/main/res/layout/cell_episode_card.xml`（固定 128dp、**无封面、无时长角标**）+ `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/BangumiInfoFragment.kt:443-446`（点选集只改选中与评论区，不直接起播，全量列表靠 :832-873 弹窗）；B 侧 视频多P —— `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageActivity.kt:119-120`（纵向）+ `app/src/main/res/layout/cell_choose.xml`（无封面、右侧时长）+ `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/PageChooseAdapter.kt:109-124`，点击直接起播；合集/系列/订阅季 —— 视频卡（有封面、时长角标受 `SettingsKeys.SHOW_VIDEO_DURATION` 控制，`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:210-223`），点击跳详情页；播放器内浮层 —— `app/src/main/res/layout/cell_page_item.xml` + `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PageSelectorAdapter.kt:37`、:54-64
- **差异**：同一个「选集」概念有五种呈现，方向、封面、时长、起播方式都不同
- **影响**：用户在五种选集页之间切换时，列表方向、封面、时长与起播方式都跟着变，同一个功能用起来不像同一个功能。
- **建议**：需拍板 —— 番剧形态受详情页宽度限制，倾向保留；可先统一「时长角标」
- **置信**：已核实

##### E24 视频详情与文章详情的点赞在挂载控件、失败特判、无障碍描述三处不同

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:749-793` —— 挂在整格 `R.id.layout_like`，失败有 `-403` →「当前请求触发B站风控」与 `65006` →「已经点赞过了喵~」特判，图标 `app/src/main/res/layout/fragment_video_info.xml:270-363` 用 `ImageView` + `contentDescription="@null"` + `importantForAccessibility="no"`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:343-375` —— 挂在 `btn_like`（ImageButton），失败只有 `ApiErrorText.opFailedWithDetail(result)`，`app/src/main/res/layout/cell_article_end.xml:94-188` 用 `ImageButton` + `@string/a11y_like` / `a11y_coin` / `a11y_favorite`
- **差异**：视频详情与文章详情的点赞在挂载控件、失败特判、无障碍描述三处不同
- **影响**：文章详情点赞的热区更小、失败提示更难懂
- **建议**：可补充 —— 文章也挂到 `layout_like`，并补 `-403` / `65006` 两个特判
- **置信**：已核实

#### 低危

##### E25 详情页封面圆角有三种口径，笔记正文图与投票选项图是直角

- **证据**：A 侧 4dp —— `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:617`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/live/LiveInfoActivity.kt:168`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:251`、:265，5dp —— `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:441`、:608、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/series/SeriesInfoActivity.kt:156`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:304`；B 侧 6dp —— 番剧 `app/src/main/res/layout/fragment_media_info.xml:14-25` 与文章头部 `app/src/main/res/layout/cell_article_head.xml:55-84` 用 `app:round="@dimen/card_round"`（`app/src/main/res/values/dimens.xml:80` = 6dp），直角 —— `app/src/main/res/layout/cell_note_image.xml:3-16`、`app/src/main/res/layout/item_vote_option.xml:14-21`
- **差异**：详情页封面圆角有 4dp / 5dp / 6dp 三种口径，笔记正文图与投票选项图是直角
- **影响**：各详情页封面的圆角大小不一，笔记正文图与投票选项图还是直角，同类详情页的图看起来不是一套。
- **建议**：可补充 —— 统一到 `@dimen/card_round` 或统一一个 dp 值
- **置信**：已核实

##### E26 顶栏标题写法不统一：直播详情、动态详情、多P 选择页不调 setPageName

- **证据**：A 侧 `app/src/main/res/layout/activity_live_info.xml:16-27`（标题写死在布局）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicInfoActivity.kt:38-39`（直接 `findViewById<TextView>(R.id.pageName).text = …`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageActivity.kt:54-57`（手动 `top.setOnClickListener { finish() }` + 直接设 text）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoActivity.kt:82`、:112、`app/src/main/java/com/RobinNotBad/BiliClient/activity/article/OpusInfoActivity.kt:79`、:101、`app/src/main/java/com/RobinNotBad/BiliClient/activity/vote/VoteInfoActivity.kt:72`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteDetailActivity.kt:37`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserInfoActivity.kt:31`、:76、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:66`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/series/SeriesInfoActivity.kt:53`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/subscription/SubSeasonDetailActivity.kt:63`
- **差异**：10 个详情页里 8 个走 `setPageName`，2 个绕过；`docs/agents/dev-conventions.md:41-46` 的顶栏守卫单测只覆盖 `setPageName` 体系；笔记详情与笔记列表同名「笔记」（`app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteDetailActivity.kt:37` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteActivity.kt:46` 共用 `R.string.uitext_noteactivity_001`）
- **影响**：绕过 `setPageName` 的两个详情页不在顶栏守卫单测的覆盖范围内；笔记详情与笔记列表的标题同名，用户在两者之间看不出当前在哪一页。
- **建议**：可补充 —— 两页改调 `setPageName`；笔记详情标题可带笔记名
- **置信**：已核实

##### E27 分页副标题只有视频/番剧/用户空间有，文章与动态详情滑到评论页标题不变

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoActivity.kt:181-209`（`registerPageNameListener` + `"$mainTitle-$sub"`）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserInfoActivity.kt:53-77`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/article/OpusInfoActivity.kt:74-115` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicInfoActivity.kt:32-56` —— 都用 `activity_simple_viewpager`，都没有 `registerPageNameListener` / `OnPageChangeListener`
- **差异**：分页副标题只有视频/番剧/用户空间有，文章与动态详情滑到评论页标题不变
- **影响**：文章与动态详情滑到评论页后顶栏标题不变，用户看不出当前已经切到了评论页。
- **建议**：可补充 —— 两页补 `registerPageNameListener`
- **置信**：已核实

##### E28 番剧详情额外弹一条「本页面可以左右滑动」Toast，视频详情不弹；两套机制共用同一个教程键

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoActivity.kt:102-107` —— `first_videoinfo` 偏好键（全仓只此两处）只在番剧分支弹 `MsgUtil.showMsgLong("提示：本页面可以左右滑动")`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/tutorial/Tutorials.kt:505-514` —— `hint_video_info` 挂在 `VideoInfoActivity`，视频与番剧共用 `tutorial_pager_<宿主类名>` 存储键
- **差异**：番剧详情额外弹一条「本页面可以左右滑动」Toast，视频详情不弹；两套机制共用同一个教程键
- **影响**：番剧详情会多弹一条视频详情不弹的提示；两套机制共用同一个教程键，看过其中一侧后另一侧就不再提示。
- **建议**：可补充 —— 删掉番剧分支的 Toast，或把它并入教程系统
- **置信**：已核实

##### E29 多P 选择页只滚动到上次那 P，不画「上次看到」标记；本地选集页两者都有

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageActivity.kt:122-130`（E29 记 :124-130）—— 只 `recyclerView.scrollToPosition(...)`，未调 `adapter.setResumeMarker`、不设 `resumeIndex`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalPageChooseActivity.kt:384-433`（`markResumePage()` → `setResumeMarker` + 滚动；K30 记 :398-433），能力在 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/PageChooseAdapter.kt:55-76`、:100-124（E29 记 :61-76、:100-112）已就绪 —— 缓存选集页设 `resumeIndex/resumeTimeText`，行右侧显示「位置 / 总时长」
- **差异**：在线多 P 选集页只滚动到上次那 P，不画「上次看到」标记；本地（缓存）选集页两者都有
- **影响**：在线多 P 选集页里看不出上次看到的是哪一 P，用户得不到本地选集页已有的那个标记。
- **建议**：可补充 —— 补一次 `setResumeMarker`（缓存选集页已有；`docs/review/fix-progress.md:1134-1141` 只记了缓存选集页，在线页是否同步需确认）
- **置信**：已核实
- （与 K30 同一件事）

##### E30 多P 选择页的「下载全部分P」模式（download=1）在公开侧不可达

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageActivity.kt:69-95`（表头「下载全部分P（共 N 个）」+ 逐 P 缓存判定）、:136-145、:155-189；B 侧 全仓 `MultiPageActivity` 的启动点只有 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:1343`（只 `putExtra("data", data)`），:1380 注释「不再进 MultiPageActivity 的「下载模式」挨个点」，:1391-1392 改起 `MultiPageCacheActivity`，`app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1530-1531` 的 `putExtra("download", 1)` 目标是 `JumpToPlayerActivity`
- **差异**：多P 选择页的「下载全部分P」模式（download=1）在公开侧不可达
- **影响**：公开侧没有任何入口能进这个模式，用户在多 P 选择页用不到「下载全部分P」。
- **建议**：需拍板 —— 是否清理；可能在私有侧仍被调用，未核实
- **置信**：已核实（公开侧）；私有侧未核实

#### 已核实一致

- 视频详情与文章详情的互动卡结构逐行同构：同一 `?attr/actionCardColor` + `?attr/actionCardStroke` + 1dp 描边、内层 50dp、三格 `weight=0.3`、30dp 图标、12sp 标签、同一批字符串资源（`app/src/main/res/layout/fragment_video_info.xml:270-363` vs `app/src/main/res/layout/cell_article_end.xml:94-188`）。
- 投币弹窗两页文案逐字相同（`TerminalDialog.confirm` / `choice` + `CoinAmountPolicy`），34005「记满并点亮」口径一致（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:424-507` vs `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:74-152`）。
- 十个详情页的 `@id/pageName` 都写了右边界（`layout_toStartOf="@id/timeText"` 或 `btn_share` / `btn_sub`）且 `android:lines="1"`，符合 `docs/agents/dev-conventions.md:41-46`。
- 全部详情页的矢量图都走 `app:srcCompat` / `app:drawable*Compat`；弹窗全部 `TerminalDialog`，无裸 `AlertDialog.Builder`。
- 跳用户主页统一走 `BiliTerminal.jumpToUser`（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/user/UserListAdapter.kt:127-134`）。
- 选集 cell 分工清楚、无错配：`cell_episode`（看点/清晰度/直播竖版）、`cell_episode_card`（仅番剧选集）、`cell_page_item`（仅播放器浮层）、`cell_choose`（多P 与通用选择行）。
- 番剧/合集/系列/订阅季/多P/本地选集的列表容器都是 `RotaryRecyclerView` 纵向；合集/系列/订阅季都是 `RefreshListActivity` + `activity_simple_refresh`。
- 视频/番剧/文章/动态/用户空间的评论页都是同一个 `ReplyFragment`（同一 adapter、楼中楼、发评论入口），差异只在传入参数（番剧走 4 参重载，无 UP 徽章/无置顶，但评论数会被 `app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/ReplyFragment.kt:561-562` 回填）。
- 视频详情与直播详情的作者卡都是 `cell_up_list` + `UpListAdapter`（40dp 头像 / CardTitle 名字 / CardCaption 签名）。
- 合集页与订阅季页的订阅胶囊同一实现（`TopbarActions.showPill` + `SubscriptionApi` + 取消走 `TerminalDialog.confirm`）；视频详情与番剧详情的静音播放入口同一 `SilentPlayEntry.bind`。
- 电影没有独立详情页：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MovieActivity.kt` 只覆写 `seasonType`，电影与番剧详情都走 `VideoInfoActivity` 的 `type == "media"` 分支。

#### 刻意差异

- 直播/专栏没有「分享至动态」、收藏夹没有「分享至消息」→ `docs/review/fix-progress.md:1811,1818`（26.11.23 拍板「没把握的项直接不显示」）。
- 动态卡片的分享只在长按管理菜单里、卡片布局与转发图标零改动 → `docs/review/fix-progress.md:1814`；E1 的死按钮是这条决策的直接遗留。
- 笔记没有点赞按钮/写笔记/删除笔记，详情头部也没有时间与点赞数 → `docs/architecture-map.md:1116`（没做的清单）与 :1108（详情接口无 `pubtime` / `likes`）。
- 笔记列表页与详情页都用 `RefreshListActivity`、详情头部做成第 0 个 item → `docs/architecture-map.md:1104`。
- 详情页用经典 `androidx.viewpager.widget.ViewPager`（`SafeViewPager`）而非 ViewPager2 + `SwipePageLayout` → `app/src/main/res/layout/activity_short_video_player.xml:10` 注释「与普通视频详情页同款」+ `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:95-97`（26.10.24 真机 ViewPager2+fakeDrag 卡顿）；`docs/agents/dev-conventions.md:18-22` 针对的是 ViewPager2，建议在约定里补一句例外。
- 系列页没有「下载全部（音频）」→ `docs/review/fix-progress.md:456` + `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/series/SeriesInfoActivity.kt:171-176`。
- 合集详情每集不显示 UP 主名（保持空白）→ `docs/review/fix-progress.md:962` + `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:584` 注释。
- 合集与订阅季的续看记录刻意分两套 key（`ugc_season.id` 与订阅 `season_id` 数值可能撞车）→ `app/src/main/java/com/RobinNotBad/BiliClient/player/CollectionResumeStore.kt:161-169`。
- 合集页对自己的合集/未登录不给订阅入口 → `docs/review/fix-progress.md:4702` + `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:276-387`；系列页无胶囊是因系列没有 `season_id`。
- 多P 缓存已改走 `MultiPageCacheActivity`（不再用 `MultiPageActivity` 的下载模式）→ `docs/review/fix-progress.md:496-502`（26.12.05 拍板）；E30 是这次迁移的残留。
- 按钮不写 `style` 仍统一继承 `ButtonStyleBase`（主题 `materialButtonStyle` 注入，`app/src/main/res/values/styles.xml:43-61`）；硬编码 `UiText.of(...)` 按 `docs/agents/dev-conventions.md:117`「老代码未迁移可留硬编码」不算问题。

### 3.6 内容卡片与互动入口（R）

#### 高危

##### R1 追番 / 影视动态在动态列表里只剩一块空白，没有卡片

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/api/DynamicApi.java:930-940` —— MAJOR_TYPE_PGC 已解析出 VideoCard(type="media_bangumi", aid=media_id, title, cover, view=stat.play)；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:875-877` —— `when(major_type)` 里 "MAJOR_TYPE_PGC" 只置 isPgc=true，没有任何渲染分支，:974-977 因 major_object 非空仍把 extraCard 设为 VISIBLE
- **差异**：同一条动态里 ARCHIVE/UGC_SEASON（:878-890）、LIVE（:892-909）、ARTICLE（:911-921）、DRAW/OPUS（:923-956）都有卡片，只有 MAJOR_TYPE_PGC 没有
- **影响**：动态流、空间动态、话题动态里的追番 / 影视动态只有正文加一块空白，点不进去
- **建议**：可补充 —— 在 :877 补一个分支，复用 `VideoCardHolder.showVideoCard` 渲染到 cell_dynamic_video，点击走 `enterVideoDetailPage(aid, null, "media")`；:884 的 finalIsPgc 可顺手接上
- **置信**：已核实（主审已复核）

##### R2 长按弹完菜单，抬手仍会跳进详情页（播放历史 / 空间投稿 / 文章列表）

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:70-83`、:96-100、:140-164 —— `suppressClickAfterLongPress` 吞掉长按后补发的 click；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/HistoryVideoCardAdapter.kt:59-80`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/UserVideoAdapter.kt:64-81`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/ArticleCardAdapter.kt:54-74` —— 三处各自重设 OnTouchListener，ACTION_DOWN 返回 false，没有吞点击
- **差异**：同一个长按手势四套实现，只有一套修过；`app/src/main/java/com/RobinNotBad/BiliClient/util/view/LongPressDelay.kt:6-8` 的注释自己列出了这四处
- **影响**：播放历史必现（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:81-84` 注册了长按）；空间投稿与文章列表在快速缓存模式下必现——菜单弹完跟着进详情页
- **建议**：可补充 —— 三处改用 `View.OnLongClickListener`，或补上同一套 suppress 标记
- **置信**：已核实（主审已复核；`docs/architecture-map.md:1481-1482` 记过这个坑，修复只落在 VideoCardHolder）

#### 中危

##### R3 消息里的视频卡 bvid 缺 BV 前缀，同一行的评论卡正常

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/api/MessageApi.java:212`、:328、:421-422 —— 视频卡 bvid = `uri.replace(".../video/BV", "")`，前缀去掉还留着 `?p=1#…` 后缀，同文件 :232 / :347 / :441 评论卡 ofBvid 保留前缀；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/api/VideoInfoApi.java:31-32` —— 直接拼 `view?bvid=` + bvid，全程不补前缀，同文件 :45-54 的 `parseBvid`（带前缀、忽略后缀）主代码从不调用，只有 `app/src/test/java/com/RobinNotBad/BiliClient/api/MessageApiTest.kt:14-31` 在用
- **差异**：消息里的视频卡 bvid 缺 BV 前缀，同一行的评论卡正常
- **影响**：点赞 / 回复 / @ 消息里的视频卡点了没反应或报错（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeHolder.kt:99-105` 点击 → `enterVideoDetailPage(context, 0, bvid)`）
- **建议**：可补充 —— 三处视频卡改用 `MessageApi.parseBvid(uri)`
- **置信**：推测（两侧链路已核实；「接口拒绝无前缀 bvid」未实机验证）；严重度按中记，实机确认后按高处理

##### R4 多选投票在动态卡里点一项就提交并锁死

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:754-811` —— 点击单个选项立即 `VoteApi.doVote(vote_id, listOf(opt_idx))`，:771-779 本地标记已投后整卡锁定；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/vote/VoteInfoActivity.kt:92-104`、:235-285 —— 需选满 choice_cnt 才提交，点选项只 toggle，专栏正文的投票卡 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:485-490` 只能点进 VoteInfoActivity
- **差异**：同一投票卡三种可操作性；选中符（✓ vs ☑/●）、状态文案（「投票」/「投票中」/「点击参与」）、人数格式（「N人参与」/「N 人参与」）也三处不同
- **影响**：同一个投票卡在不同位置的可操作性、选中符、状态文案与人数写法都不同，用户在别处学会的操作换个位置就不成立。
- **建议**：可补充 —— choice_cnt>1 时动态卡只 toggle 并给「确认投票」，或直接改成跳 VoteInfoActivity
- **置信**：已核实

##### R5 话题动态的「管理」按钮点一下没反应，只能长按

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/TopicDynamicAdapter.kt:68-70` —— 只覆盖 `setOnLongClickListener(getManageListener(...))`，从不调 setManageAction；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:1032-1036` 与 :560-561 —— 点击与长按都进 `showManage()`，而 showManage 第一行 `manageAction ?: return false`，`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicAdapter.kt:126-135`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:96-105`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicInfoFragment.kt:98` 都用 setManageAction
- **差异**：话题动态的「管理」按钮点一下没反应，只能长按
- **影响**：用户点话题动态的「管理」按钮没有反应，管理入口实际只能靠长按触发。
- **建议**：可补充 —— TopicDynamicAdapter 改成 `setManageAction(DynamicHolder.getManageAction(...))`，与另两处对齐
- **置信**：已核实（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:128-134` 的注释已预言这个分叉）

##### R6 「共N张图片」角标在动态和专栏正文里永不显示

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:477`、:491、:499 —— 显式设 imageCount.visibility = VISIBLE / GONE；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:946-947` 与 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:222-223` —— 只设文字不设可见性，而 `app/src/main/res/layout/cell_dynamic_image.xml:30` 与 `app/src/main/res/layout/cell_article_image.xml:32` 里角标默认 gone
- **差异**：「共N张图片」角标在动态和专栏正文里永不显示
- **影响**：动态与专栏正文里的多图内容永远不显示「共N张图片」角标，用户点进去之前不知道里面有几张图。
- **建议**：可补充 —— 两处补 `imageCount.visibility = VISIBLE`（专栏正文可只在 length>1 时设）
- **置信**：已核实

##### R7 文章类卡片有三套布局，元信息与可操作性各不相同

- **证据**：A 侧 `app/src/main/res/layout/cell_article_list.xml:6-7`、:77-98 —— 搜索 / 空间文章卡：带外边距、UP 名 marquee、阅读数，长按可缓存（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/ArticleCardAdapter.kt:54-74`）；B 侧 `app/src/main/res/layout/cell_opus.xml:62-88` —— 图文收藏夹卡（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusAdapter.kt:28`、:37-38）：只有时间，没有 UP 名与阅读数，无长按，`app/src/main/res/layout/cell_dynamic_article.xml:88-94` —— 动态内嵌卡无外边距、UP 名不 marquee
- **差异**：文章类卡片有三套布局，元信息与可操作性各不相同；cell_opus 的标题 / 时间还没有 textAppearance，alpha 写死 0.7（`app/src/main/res/layout/cell_opus.xml:64-65`、:79）
- **影响**：同为文章卡片，三处的元信息与可点操作各不相同，`cell_opus` 的标题与时间不随外观主题变淡变实，同类卡片看起来不像一套。
- **建议**：需拍板 —— cell_opus 要不要补 UP 名 / 阅读数（接口若没有，就只统一字号与 textAppearance）
- **置信**：已核实

##### R8 动态列表里的视频卡 / 文章卡不能长按，没有快捷菜单

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardAdapter.kt:204-228` —— 走 `VideoCardHolder.bindClick`，长按弹 VideoCardMenu（稍后再看 / 收藏 / 缓存 / 看封面 / 减少推荐 / 屏蔽UP）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:885-888`、:917-919 —— 直接 setOnClickListener，不走 bindClick，bindClick 全仓只有 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardAdapter.kt:204` 与 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/HistoryVideoCardAdapter.kt:49` 两处调用
- **差异**：动态列表里的视频卡 / 文章卡不能长按，没有快捷菜单
- **影响**：动态列表里的视频卡与文章卡长按没反应，用户用不到其他位置卡片长按已有的快捷菜单。
- **建议**：需拍板 —— 动态内嵌卡要不要长按菜单（需处理与正文长按复制、整卡点击的冲突）
- **置信**：已核实

##### R9 卡片字号与元信息透明度多数不跟外观设置

- **证据**：A 侧 `app/src/main/res/values/themes_base.xml:42-45`（M3：标题 13sp / 元信息 11sp / metaAlpha 1.0）、`app/src/main/res/values/themes_ui_style.xml:106-112`（经典：11sp / 11sp / 0.7）、`app/src/main/res/values/themes_ui_style_energy.xml:56-57`（Energy：12sp）；B 侧 `app/src/main/res/layout/cell_video_list.xml:50`（`@dimen/text_caption` 写死）、`app/src/main/res/layout/cell_video_local.xml:84`（`@dimen/text_body`）、`app/src/main/res/layout/cell_dynamic_video.xml:99`、:148、:162（12sp）、`app/src/main/res/layout/cell_article_list.xml:83`、:98、:115 与 `app/src/main/res/layout/cell_dynamic_article.xml:81`、:94、:111（12sp）、`app/src/main/res/layout/cell_opus.xml:64-65`、:79、`app/src/main/res/layout/cell_note_summary.xml:27`、:44、:47、`app/src/main/res/layout/cell_subscription_folder.xml:70`、:80、:94、`app/src/main/res/layout/cell_timeline_episode.xml:35`、:45、:54、`app/src/main/res/layout/cell_message.xml:21`、:37 —— 只有 `app/src/main/res/layout/cell_video_big.xml:65`、:84、:94 走 ?attr
- **差异**：卡片字号与元信息透明度多数不跟外观设置
- **影响**：外观设置里改卡片字号对多数列表无效；M3 下写死 alpha 0.7 的卡比主题规定更淡
- **建议**：可补充 —— 逐个显式写 `?attr/reBiliTextSizeCardTitle` / `?attr/reBiliTextSizeCardCaption` / `?attr/reBiliCardMetaAlpha`（`app/src/main/res/layout/cell_video_list.xml:77` 与 `app/src/main/res/layout/cell_video_big.xml:55` 的注释已说明「字号必须显式写」）
- **置信**：已核实

##### R10 动态的抽奖 / 预约等附加卡在公开构建里连占位都没有

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/api/DynamicApi.java:1021-1046` —— 只渲染 VOTE，其余附加类型只存 additional_type + additionalJson；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:960-977` —— 公开构建下 attachDynamicAdditionalCard 恒 false，major_object / forward / vote 全空则 extraCard GONE，对照专栏正文 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:513-549`，非投票链接卡会降级成「[卡片] 标题」文字行
- **差异**：动态的抽奖 / 预约等附加卡在公开构建里连占位都没有
- **影响**：公开构建里带抽奖或预约的动态在列表中不显示任何附加卡，用户在动态流里看不到这类信息。
- **建议**：需拍板 —— 可能在私有侧；公开侧是否补一行降级文字，与专栏口径对齐
- **置信**：已核实（公开侧行为已核；私有侧是否有渲染按纪律未查）

##### R11 同一个「动态详情」有两套渲染，互动入口位置不同

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicInfoFragment.kt:96-112` —— 旧式动态详情保留卡片操作栏（赞 / 评论 / 分享 / 管理，`app/src/main/res/layout/cell_dynamic.xml:138-201`）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/article/OpusInfoActivity.kt:89-96`、:107-119 —— 新式动态走 OpusContentAdapter，只有 cell_article_end 的赞 / 币 / 藏，评论要滑到 ViewPager 第二页
- **差异**：同一个「动态详情」有两套渲染，互动入口位置不同；动态列表卡的「评论」键（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:1112-1137`）能直达评论区，文章卡与图文卡没有这个键
- **影响**：同一个动态详情从不同入口进去看到的版式与互动入口位置不同；文章卡与图文卡没有「评论」键，用户从这两类卡片进不了评论区。
- **建议**：需拍板 —— 文章 / 图文卡要不要也加评论入口，或详情页统一评论入口位置
- **置信**：已核实
- 参见 E2

##### R12 追番日历里的剧集卡完全点不动

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/TimelineAdapter.kt:44-73` —— 只填文字与封面，不挂任何点击，`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/TimelineActivity.kt:52-82` 也没有 item 点击；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/EpisodeCardAdapter.kt:88-124`（番剧详情选集可点播）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/BangumiCacheAdapter.kt:151-154`（缓存页集行整行点击 = 勾选）
- **差异**：追番日历里的剧集卡完全点不动
- **影响**：追番日历里的剧集卡点击没有任何反应，用户在日历页打不开剧集。
- **建议**：需拍板 —— 时间线是否只做日程展示（`docs/FEATURES.md:120-123` 既没承诺可点，也没记「刻意不可点」）
- **置信**：已核实

##### R13 笔记列表卡没有封面 / 长按 / 互动，详情里的图只能一张张看

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/note/NoteSummaryAdapter.kt:33-60` 与 `app/src/main/res/layout/cell_note_summary.xml` —— 只有标题 / 摘要 / 作者·日期·点赞，无封面、无长按、无点赞评论入口；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/note/NoteContentAdapter.kt:166-184` —— 详情里每行一张全宽图，点击进 ImageViewerActivity 只传这一张，对照 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:948-953` 与 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:215-220` 都传完整列表
- **差异**：笔记列表卡没有封面 / 长按 / 互动，详情里的图只能一张张看
- **影响**：笔记列表卡上得不到封面、长按菜单与互动入口，笔记详情里的图也只能一张张翻。
- **建议**：可补充 —— NoteContentAdapter 传完整图片列表与起始下标
- **置信**：已核实

##### R14 本地视频卡（缓存 / 下载）没跟上 26.11.17 的卡片收窄

- **证据**：A 侧（在线卡）`app/src/main/res/layout/cell_video_list.xml:13-14`、:39、:50、:82 —— 封面 42%（`app:layout_constraintWidth_percent="0.42"` 在 :39，`img_cover` 是 :27-39）、标题 `@dimen/text_caption`（11sp）、padding 走 `@dimen/card_padding`（8dp）、元信息行 `alpha=?attr/reBiliCardMetaAlpha`；B 侧（本地卡）`app/src/main/res/layout/cell_video_local.xml:26-27`、:44、:84、:86-92 —— 封面 48%、标题 `@dimen/text_body`（12sp）、padding 写死 14dp / 12dp、text_extra 没有 reBiliCardMetaAlpha；另有 `app/src/main/res/values/dimens.xml:54` 与 `app/src/main/res/values-w300dp/dimens.xml:12`（`@dimen/card_padding_horizontal` 0 引用，w300dp 档 = 16dp）
- **差异**：`docs/review/fix-progress.md:2504-2510` 记录 #208 只改了 cell_video_list（并写明「全站共用卡片…改它是有意的全站统一」），本地卡未同步；`app/src/main/res/layout/cell_video_local.xml:46-47` 的注释只保证时长角标与在线卡片一致（同一个 `bg_cover_duration`），封面占比 / 标题字号 / 内边距三处并未对齐（:22-23 那条注释说的是「ConstraintLayout 比例声明失效（同 cell_video_list.xml 的问题）」）；12dp 正好等于 0 引用的 `@dimen/card_padding_horizontal`
- **影响**：在线视频卡与本地视频卡在封面占比、标题字号与内边距上对不齐，缓存与下载列表里的卡片与在线列表的卡片看起来不是同一套。
- **建议**：可补充 —— 把 cell_video_local 的封面比例、标题字号、padding、元信息 alpha 对齐 cell_video_list；0.48 若为多选勾选框留位请写进注释（该意图为推测）
- **置信**：已核实（数值；主审已复核 `app/src/main/res/layout/cell_video_list.xml:39` 行号）
- （与 V4 同一件事）

#### 低危

##### R15 番剧卡第二行固定配「人」图标，却分别显示 UP 名 / 地区 / 更新进度

- **证据**：A 侧 `app/src/main/res/layout/cell_video_list.xml:78-106` —— 元信息行里 text_upname 固定配 icon_person，`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:192-197` —— upName 空则整行 GONE；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/api/BangumiApi.java:45-55`（追番：upName 空，整行消失）、`app/src/main/java/com/RobinNotBad/BiliClient/api/BangumiIndexApi.kt:242-251`（索引 / 推荐：upName = 更新进度）、`app/src/main/java/com/RobinNotBad/BiliClient/api/SearchApi.java:390-413`（搜索：upName = 地区）
- **差异**：番剧卡第二行固定配「人」图标，却分别显示 UP 名 / 地区 / 更新进度
- **影响**：番剧卡第二行的「人」图标在三类番剧卡上分别对应 UP 名、地区与更新进度，用户按图标理解会读错这一行的含义。
- **建议**：需拍板 —— 番剧卡是否换图标或加前缀（如「地区」「更新」），追番列表是否补一行
- **置信**：已核实

##### R16 动态里的直播卡不显示人气，直播列表显示「N人观看」

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/LiveCardAdapter.kt:41-51` —— view = `StringUtil.toWan(online)` + "人观看"；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:892-909` —— 直播分支 view = ""（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:199-205` 空则 GONE），而 `app/src/main/java/com/RobinNotBad/BiliClient/api/DynamicApi.java:966-975` 已解析出 room.online
- **差异**：动态里的直播卡不显示人气，直播列表显示「N人观看」
- **影响**：动态流里的直播卡看不到人气，用户在动态里得不到直播列表已有的「N人观看」信息。
- **建议**：可补充 —— 把 room.online 填进 view
- **置信**：已核实

##### R17 「发布时间」两套口径

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:835`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusAdapter.kt:37`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:316`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:473` —— 直接用接口原串；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/note/NoteSummaryAdapter.kt:54`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/note/NoteContentAdapter.kt:122`（yyyy-MM-dd）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeHolder.kt:93-94`（yyyy-MM-dd HH:mm）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/TimelineAdapter.kt:57-61`（HH:mm）、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/HistoryVideoCardAdapter.kt:52-55`（HH:mm 追加在播放量后）
- **差异**：「发布时间」两套口径 —— 接口原串 vs 自行格式化
- **影响**：同一时间的写法在两种卡片上不同，用户在两类卡片上看到的发布时间格式不一致。
- **建议**：需拍板 —— 统一走 TimeUtil 还是保留接口原串
- **置信**：已核实

##### R18 大卡的时长角标边距 3dp，其它卡 2dp

- **证据**：A 侧 `app/src/main/res/layout/cell_video_big.xml:41-45` —— marginEnd / marginBottom 3dp（R18 记 :43-44）；B 侧 `app/src/main/res/layout/cell_video_list.xml:63-66`（marginEnd / marginBottom 2dp、padding 3dp / 1dp；R18 记 :63-64）、`app/src/main/res/layout/cell_video_local.xml:54-55`、`app/src/main/res/layout/cell_dynamic_video.xml:65-66` —— 都是 2dp
- **差异**：大卡的时长角标边距 3dp，其它卡 2dp —— `docs/review/fix-progress.md:833-839` 记录 26.12.03 已把动态卡角标从 7dp 对齐到 2dp，大卡漏了；`app/src/main/res/layout/cell_video_big.xml` 文件头声明「与 cell_video_list.xml 逐字一致，差异只在排布」，但角标边距也不同
- **影响**：大卡的时长角标比其他卡片离边缘更远，与它自称逐字一致的 `cell_video_list.xml` 对不上，同类卡片的角标位置看起来不是一套。
- **建议**：可补充 —— cell_video_big 改成 2dp（V21 另提：或抽 token）
- **置信**：已核实
- （与 V21 同一件事）

##### R19 时间线封面是 4:3 固定 80×60，圆角传的是像素

- **证据**：A 侧 `app/src/main/res/layout/cell_timeline_episode.xml:18-19` —— 固定 80dp×60dp（其它卡 16:9）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/TimelineAdapter.kt:96-98` —— `RoundedCorners(8)` 未过 dp2px，其它卡一律 `RoundedCorners(ToolsUtil.dp2px(5f))`（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:302-305` 等）
- **差异**：时间线封面是 4:3 固定 80×60，圆角传的是像素
- **影响**：时间线封面固定 80×60、圆角按像素给值，与其他卡片按 dp 给圆角的口径不同，时间线卡片的封面圆角在同类卡片里显得不一致。
- **建议**：可补充 —— 改 16:9 + dp2px(5f)
- **置信**：已核实

##### R20 收藏夹计数三套口径，图文收藏夹行留着一个空文件夹图标

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/favorite/FavoriteFolderAdapter.kt:143` —— 自己的夹 "N/M"，:121-138 图文收藏夹行 count 置空串、name 硬编码「图文收藏夹」；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/favorite/UserFavoriteFolderAdapter.kt:50` —— 他人夹 "N/M" 或 "N个视频"，`app/src/main/res/layout/cell_favorite_folder_list.xml:80-85` —— icon_count（icon_folder）仍显示
- **差异**：收藏夹计数三套口径，图文收藏夹行留着一个空文件夹图标
- **影响**：同一个收藏夹在不同位置显示的计数口径不同，图文收藏夹行还留着一个没有内容的空文件夹图标。
- **建议**：可补充 —— 图文行把 icon_count 一并 GONE 或给出条数
- **置信**：已核实

##### R21 「已收藏」状态只靠 1dp 描边

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/favorite/FolderChooseAdapter.kt:133-142` —— 已收藏 = PRIMARY 描边 1dp，未收藏 = BORDER 0.1dp；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:304-452` —— 专栏正文用 icon_fav_1/0 + ThemeTint.setToggleIcon，`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:1038-1108` —— 动态点赞用 icon_reply_like1 + LIKE_COLOR
- **差异**：「已收藏」状态只靠 1dp 描边
- **影响**：已收藏与未收藏的卡片只差一圈 1dp 描边，用户在列表里很难分辨哪些已经收藏过。
- **建议**：可补充 —— 已收藏时补一个勾 / 星图标或文字
- **置信**：已核实

##### R22 内容列表的空态重试入口不统一

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:190-206` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshMainActivity.kt:133-172` —— setOnEmptyRetry（可点 + 「点我重试」文案），18 个页面调用；B 侧 未调用的内容列表：WatchLaterActivity、FavoriteVideoListActivity、HistoryActivity、UserVideoFragment、UserArticleFragment、UserDynamicFragment、FollowingBangumisActivity、TimelineActivity、FavouriteOpusListActivity，且 Activity 基类不支持自定义空态文案（`app/src/main/java/com/RobinNotBad/BiliClient/activity/note/NoteActivity.kt:176-180`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicTopicActivity.kt:78` 只能自己改 text）
- **差异**：内容列表的空态重试入口不统一
- **影响**：内容列表加载失败时，有的页面有重试入口、有的没有，用户在没入口的页面上只能退出重进。
- **建议**：需拍板 —— 是否给所有内容列表统一接 setOnEmptyRetry
- **置信**：已核实
- 参见 LL13（另见 LL25）

##### R23 下载中条目没有时长角标，下载页空态是另一套

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:864`、:888-892、:916-923 —— 有 duration 字段，按 SHOW_VIDEO_DURATION 开关显示角标，空态用 cell_empty_tip（:542）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/DownloadAdapter.kt:117-170` —— DownloadHolder 没有 duration 字段，:125-132 空态用同一张卡片写「没有下载中的项…」
- **差异**：下载中条目没有时长角标，下载页空态是另一套
- **影响**：下载中条目比其他视频卡少一个时长角标；下载页的空态与其他列表的空态不是同一套，用户在下载页看到的空态提示与其他列表不同。
- **建议**：可补充 —— DownloadHolder 补 duration，并复用 cell_empty_tip
- **置信**：已核实

##### R24 引用段落与正文同一版式

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/model/OpusParagraph.java:188-193` —— 引用只给整段挂 20% 底色 BackgroundColorSpan；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:552-566` —— 引用与普通正文都走 cell_article_textview（13sp），列表项有 withListIndent（:577-588），代码块有 cell_article_code 卡片
- **差异**：引用段落与正文同一版式
- **影响**：正文里的引用段落与普通正文排版完全一样，用户读不出哪一段是被引用的。
- **建议**：可补充 —— 给引用加左侧竖线或缩进
- **置信**：已核实

##### R25 卡片长按触发延时两套

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/view/LongPressDelay.kt:1-18` —— 自建 postDelayed 统一 600ms（VideoCardHolder / HistoryVideoCardAdapter / UserVideoAdapter / ArticleCardAdapter）；B 侧 系统 setOnLongClickListener（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/LiveCardAdapter.kt:58`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/favorite/FavoriteFolderAdapter.kt:161`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/SubscriptionFolderAdapter.kt:88`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:662`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/DownloadAdapter.kt:103`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:325` 等）—— 延时由 ViewConfiguration 决定
- **差异**：卡片长按触发延时两套；`app/src/main/java/com/RobinNotBad/BiliClient/activity/disguise/BluetoothDisguiseActivity.kt:64-74` 的注释写明「手表上很多 ROM 的长按延迟被调过」才改用 postDelayed
- **影响**：不同卡片的长按触发快慢不同，用户在两类卡片上需要按住的时长不一样。
- **建议**：需拍板 —— 卡片长按统一到自建 600ms 还是系统
- **置信**：已核实

##### R26 消息行本身不可点，系统通知行是死卡

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeAdapter.kt:18-33` —— 只有 cell_message 一行，没有任何 onItemClick / onLongClick，`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/NoticeActivity.kt:112-118` 也只换数据；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeHolder.kt:69-90`（头像可点）、:99-105（视频卡可点）、:107-193（回复卡可点），`app/src/main/java/com/RobinNotBad/BiliClient/api/MessageApi.java:502-511` 系统通知只有 content，没有子卡片
- **差异**：消息行本身不可点，系统通知行是死卡
- **影响**：消息列表里的行点了没反应，系统通知行更是没有任何可点的地方，用户在这两类消息上做不了任何操作。
- **建议**：需拍板 —— 消息行是否需要整行点击（跳什么由业务定）
- **置信**：已核实

#### 已核实一致

- 封面圆角统一 `RoundedCorners(ToolsUtil.dp2px(5f))`：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:302-305`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/ArticleCardHolder.kt:49-57`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusAdapter.kt:40-50`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/favorite/FavoriteFolderAdapter.kt:131`、:147、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/SubscriptionFolderAdapter.kt:76-83`（时间线除外，见 R19）。
- 时长角标都遵守 SHOW_VIDEO_DURATION 开关、格式都走 `DurationText.format`：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:210-223`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:888-892`。
- 视频卡点击参数三种写法（VideoCardHolder 传 "video"、UserVideoAdapter 传 (aid,bvid)、DynamicHolder 传 (aid,"",null)）最终行为一致：`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalContext.java:89-102` 只在 type != null 时 putExtra，`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/VideoInfoActivity.kt:68`、:77。
- 动态与专栏正文的配图点击都把完整列表传给 ImageViewerActivity：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:948-953`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:215-220`。
- 番剧集角标（会员 / 限免）配色统一走 `EpisodeCardAdapter.badgeKind`：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/EpisodeCardAdapter.kt:72-77`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/BangumiCacheAdapter.kt:248-259`。
- 列表基类空态行为一致：`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListActivity.kt:172-188`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshMainActivity.kt:133-172`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/RefreshListFragment.kt:113-144`。
- 多选 / 选择模式口径统一在 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/SelectionAdapter.kt:20-38`（applySelection 交 `app/src/main/java/com/RobinNotBad/BiliClient/util/view/SelectionStyle.kt:25`）。
- 三个动态入口的管理菜单项一致：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:265-334`。
- 直播卡与视频卡共用同一套布局：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/LiveCardAdapter.kt:32` → `app/src/main/java/com/RobinNotBad/BiliClient/ui/appearance/VideoCardLayouts.kt:25-28`。
- 所有内容卡片都不显示弹幕数（adapter/** 与 cell_*.xml 全仓 grep 0 命中），无口径差异。

#### 刻意差异

- 番剧详情选集卡（cell_episode_card）刻意不复用 MediaEpisodeAdapter：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/EpisodeCardAdapter.kt:17-21` 注释。
- 番剧缓存页的季 / 集行刻意不复用 EpisodeCardAdapter：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/BangumiCacheAdapter.kt:16` 注释，只复用 badgeKind 与配色。
- cell_dynamic_video 的 16:9 与 guideline 0.44 是 26.12.03 有意调小：`docs/review/fix-progress.md:840-844`。
- cell_dynamic_video / cell_video_list / cell_video_local 三处角标 2dp 是 26.12.03 有齐的：`docs/review/fix-progress.md:833-839`。
- cell_video_list 封面 48%→42%、标题 text_body→text_caption 是 26.11.17 #208 有意的全站统一：`docs/review/fix-progress.md:2504-2510`。
- 他人收藏夹无长按是只读设计：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/favorite/UserFavoriteFolderAdapter.kt:26-28` 类注释。
- 直播卡无长按菜单与「type != live 不出快速缓存菜单」一致：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardAdapter.kt:217-218`；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/LiveCardAdapter.kt:58-64` 只在页面给监听时回调，而全仓无页面给。
- 动态卡正文长按 = 管理 / 复制（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:836-851`）与视频卡长按 = 快捷菜单是两个手势域，动态内嵌视频卡不参与（R8 需拍板的原因）。
- 视频卡大 / 小两套布局是外观设置而非重复实现：`app/src/main/java/com/RobinNotBad/BiliClient/ui/appearance/VideoCardLayouts.kt:9-28`。
- getManageListener 兼容入口保留只因 TopicDynamicAdapter 还在用：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:193-197`（但它正是 R5 的成因）。

### 3.7 缓存与下载（K）

#### 高危

##### K1 详情页「缓存」按钮长按后果相反：视频真删文件、番剧只清状态

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:826-851` —— 长按 download 按钮直接 `CacheDeletePlan.execute(根, title)` 删缓存文件，成功后才移出文件夹，无二次确认；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/BangumiInfoFragment.kt:467-470`、:941-960 —— 长按 btn_cache 只 `BangumiCacheClearStore.clear(season_ids)` 清状态，不动文件
- **差异**：详情页「缓存」按钮长按后果相反 —— 视频真删文件、番剧只清状态；缓存页侧也只有番剧有「清过的季」概念（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiCacheActivity.kt:82-89`、:115、:268、:414-419），多 P / 普通视频缓存页没有对应入口
- **影响**：视频详情页误触长按即丢缓存；多 P 状态卡住时没有「只清状态」的手段
- **建议**：需拍板 —— 统一成「长按=清状态」还是「长按=删文件」；若保留删文件，视频侧应加 `TerminalDialog.confirm`
- **置信**：已核实（主审已复核）

#### 中危

##### K2 「已缓存」判据两套，`isVideoCached` 对多 P 投稿永远为 false

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/FileUtil.java:832-847` —— `isVideoCached(title)` 只看顶层目录 `标题/video.mp4` 或 `audio.m4a`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/CacheMediaPolicy.kt:80-81` —— `isCachedFolder` 是单目录判据，:95-107 —— `pagesWithMedia` 递归逐分 P（调用点 `app/src/main/java/com/RobinNotBad/BiliClient/util/LocalCacheScanner.kt:333`、`app/src/main/java/com/RobinNotBad/BiliClient/util/VideoCacheUsage.kt:179`）；详情页 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:1370-1371` 只在 `pagenames.size == 1` 时对顶层目录用 `isCachedFolder`，多 P 走 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageActivity.kt:81-85` 与 :168-172 逐页判；支撑行 `app/src/main/java/com/RobinNotBad/BiliClient/util/FileUtil.java:365-369`（`getVideoDownloadPath(title, child)` 拼 `标题/child`）、`app/src/main/java/com/RobinNotBad/BiliClient/service/DownloadService.kt:364`（单 P 任务落 `标题` 目录）与 :424（多 P 任务落 `标题/分P名` 子目录）、`app/src/main/java/com/RobinNotBad/BiliClient/api/PlayerApi.java:79-108`（`startDownloading` 多 P 走分 P 子目录，所以 `isVideoCached` 对多 P 恒 false）；`isVideoCached` 全仓 1 处声明 + 5 处调用 —— `app/src/main/java/com/RobinNotBad/BiliClient/util/FileUtil.java:832`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoQuickCache.kt:50`、:72、:99、:131、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:1450`
- **差异**：多 P 成品在 `标题/分P名/video.mp4`，`isVideoCached` 恒为 false；调用方 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoQuickCache.kt:50`、:72、:99、:131 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:1450` 会把已全缓存的多 P 当未缓存再入队
- **影响**：已全缓存的多 P 投稿在快速缓存与收藏夹批量下载里仍被判成未缓存，用户会被重复入队下载。
- **建议**：需拍板 —— `docs/review/fix-progress.md:2834` 记「有意不动 isVideoCached（VideoQuickCache 只缓存第 0 页）」；要么这两处改走 `CacheMediaPolicy`，要么 UI 明说「只缓存第 1 P」
- **置信**：已核实（抽样复核属实）

##### K3 快速缓存与收藏夹批量下载固定 page=0，详情页却走选集缓存页

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoQuickCache.kt:55-60`、:68-88、:95-119、:126-142 —— 弹清晰度/最高/仅音频/默认四条分支都固定 `page=0`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:1390-1393` —— 多 P 走 `MultiPageCacheActivity` 让用户选集
- **差异**：快速缓存与收藏夹批量下载固定 page=0，详情页却走选集缓存页；列表长按与收藏夹批量（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:1456`、:1468、:1486）永远只下第 1 P 且不提示
- **影响**：用户从列表长按或收藏夹批量缓存多 P 投稿时只会拿到第 1 P，且页面上没有任何提示说明这一点。
- **建议**：可补充 —— 多 P 时至少提示「仅缓存第 1 P」，或直接跳 `MultiPageCacheActivity`
- **置信**：已核实

##### K4 番剧与多 P 缓存页的「已下载 / 队列中」优先级相反

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiCacheActivity.kt:270-274` —— `queued.contains(cid)` 优先，队列中就显示「队列中」；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageCacheActivity.kt:182-186` —— `when` 先判 `isDownloaded`，再判 `cid in queued`
- **差异**：番剧与多 P 缓存页的「已下载 / 队列中」优先级相反
- **影响**：同一集既在队列又已有旧成品时，番剧页显示「队列中」、多 P 页显示「已下载」；多 P 页会把正在重下的集当成已完成
- **建议**：可补充 —— 统一成「队列中优先」；`docs/review/fix-progress.md:496-508` 未就优先级拍板
- **置信**：已核实

##### K5 番剧默认勾当前季正片，多 P 默认一个都不勾

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiCacheActivity.kt:140-146` —— `queryVipState()` 后 `loadSeason(target, selectMainSection = true)`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageCacheActivity.kt:131` + `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/MultiPageCacheAdapter.kt:49-57` —— 注释「进页面时默认一个都不勾，全选交给用户点」
- **差异**：番剧默认勾当前季正片，多 P 默认一个都不勾
- **影响**：用户进番剧缓存页时已经带着一整季的勾选，直接点下载就可能缓存掉没打算看的集；多 P 缓存页则要用户自己先勾。
- **建议**：需拍板 —— 统一默认（推荐都不预勾）
- **置信**：已核实

##### K6 「已选 N 集」写小字、「已选 N/M」写粗体大字

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/BangumiCacheAdapter.kt:196-218` —— 计数写 `R.id.season_count`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/MultiPageCacheAdapter.kt:144-166` —— 计数写 `R.id.season_title`，并把 `season_count`、`season_arrow` 设为 GONE
- **差异**：「已选 N 集」写小字、「已选 N/M」写粗体大字 —— `app/src/main/res/layout/cell_bangumi_cache_season.xml:35-44` 的 `season_title` 是 `text_subtitle` + 粗体，:46-53 的 `season_count` 是 `text_caption` 小字；多 P 还少了箭头
- **影响**：同样在缓存页底栏，番剧页的计数是小字、多 P 页的计数是粗体大字，多 P 页还少了番剧页有的箭头，两套缓存页的底栏看起来不是一套。
- **建议**：可补充 —— 多 P 侧把计数写回 `season_count` 并保留箭头
- **置信**：已核实

##### K7 番剧入队补父目录 meta，多 P 不补

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiCacheActivity.kt:412-420`、:424-431、:433-454 —— 入队后 `saveEntryMeta` 给条目父目录写 `saveEntryBangumi`，注释说明不写则缓存卡片「查看详情」弹「缺少视频信息」；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageCacheActivity.kt:200-219` + `app/src/main/java/com/RobinNotBad/BiliClient/service/DownloadService.kt:663-672` —— 只在分 P 目录写 `saveVideoMeta`
- **差异**：番剧入队补父目录 meta，多 P 不补
- **影响**：多 P 缓存条目在缓存页长按「查看详情」可能弹「缺少视频信息，无法跳转详情页」（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1650-1667`、:2623-2626）
- **建议**：可补充 —— enqueue 后照番剧补一次父目录 meta
- **置信**：推测（`app/src/main/java/com/RobinNotBad/BiliClient/util/VideoMetaManager.kt` 的 `readEntryMeta` 是否从 `pageList` 借 aid 未读）

##### K8 「已下载」判据两套：缓存列表认 `video_merged_temp.mp4`，两套缓存页不认

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/CacheMediaPolicy.kt:32-39`、:47-53、:80-81 —— `MEDIA_NAMES` 含 `FILE_VIDEO_MERGED_TEMP`，注释 :27-31 说明老缓存只剩它也要算能播；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/service/download/BangumiCacheDownloadIndex.kt:31-38` —— `isDownloaded` 只认 `video.mp4` / `audio.m4a`
- **差异**：「已下载」判据两套 —— 缓存列表认 `video_merged_temp.mp4`，两套缓存页不认
- **影响**：只剩 `video_merged_temp.mp4` 的老缓存在缓存列表里算已缓存，在番剧与多 P 缓存页里却不算已下载，用户在这两处看到的已下载状态不一致。
- **建议**：可补充 —— `isDownloaded` 加上 `FILE_VIDEO_MERGED_TEMP`
- **置信**：已核实（抽样复核属实）

##### K9 同族三个列表页的多选操作条是三套形态

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2010-2035`、:2099-2118 —— `multiSelectBar`：常态 多选/排序/拖动/搜索/本机，多选态 已选 N 项/全选/操作/退出；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:496-529` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:477-509` —— `manageBar` 三格：文件夹页 多选/排序（拖动态只剩「退出」），下载列表 退出多选/全选/删除(n)，都没有「已选 N 项」
- **差异**：同族三个列表页的多选操作条是三套形态
- **影响**：同族的缓存页、文件夹页与下载列表页在多选态下的操作条各不相同，用户在三个页面之间切换时找不到同一套操作。
- **建议**：需拍板 —— `docs/review/fix-progress.md:3049`、:3052 记文件夹页复用收藏夹三槽是拍板过的；是否给 `manageBar` 补计数格需用户定
- **置信**：已核实
- 参见 L3

##### K10 `manageBar` 与下载底栏没用操作条 token

- **证据**：A 侧 `app/src/main/res/layout/activity_simple_main_refresh.xml:88`、:99-116、:135-257 —— `multiSelectBar` 有 `?attr/colorSurfaceContainer` 底色，条目走 `action_bar_item_padding_h`，计数走 `action_bar_text`；B 侧 `app/src/main/res/layout/activity_simple_refresh.xml:257-316` —— `manageBar` 无底色、`paddingVertical` 写死 2dp、三格 `weight=1` 等分、无条目左右内距，`app/src/main/res/layout/download_bottom_bar.xml:36`、:46、:54 字号写死 13/12/12sp；约定 `docs/agents/dev-conventions.md:50`、:53 要求列表操作条一律用 4 个 token 且 `manageBar` 在覆盖范围内，`manageBar` 内距不随 `app/src/main/res/values-w200dp/dimens.xml:6-9`（48dp/13sp/4dp/12dp）缩放，窄屏档 `app/src/main/res/values/dimens.xml:47-50` 是 34dp/11sp/2dp/6dp
- **差异**：`manageBar` 与下载底栏没用操作条 token
- **影响**：文件夹页与下载列表页的操作条和下载底栏不跟其他列表操作条走同一套尺寸与字号，窄屏档上与别的列表页的操作条看起来不是一套。
- **建议**：可补充 —— `manageBar` 换 token 并加底色，下载底栏字号改 `@dimen/action_bar_text`
- **置信**：已核实（抽样复核属实）

##### K11 「全选」范围三种语义

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2268-2311` —— 全选=当前可见可选项（受搜索与文件夹分区影响）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:426-439` —— 全选=全部 rows，`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:549-561` —— 全选=全部任务，不分状态
- **差异**：「全选」范围三种语义
- **影响**：下载列表「全选 → 删除(n)」可能一次删掉正在下载与失败项
- **建议**：可补充 —— 下载列表全选按状态过滤，或在删除确认里说明范围
- **置信**：已核实
- 参见 L3

##### K12 「排序」同词不同义，退出文案与提示位置也不一

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2027`、:1087-1096、:2065-2081 —— `btnSort` 弹「排序方式」字段菜单，拖动态底栏显示提示 + 「完成」；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:525`、:426-439、:471-482、:517 —— 第二格文案同为 `R.string.btn_cache_sort`（`app/src/main/res/values/strings.xml:2447`「排序」）但直接进拖动模式，退出文案「退出」，提示走 toast
- **差异**：「排序」同词不同义，退出文案与提示位置也不一
- **影响**：文件夹页的「排序」点进去是拖动模式，缓存页的「排序」弹出的是排序方式菜单；两个页面退出文案与提示出现的位置也不同，用户按缓存页的习惯点文件夹页的「排序」会进错模式。
- **建议**：可补充 —— 文件夹页按钮改「拖动」（复用 `btn_cache_drag`），退出文案与提示位置对齐缓存页
- **置信**：已核实

##### K13 「长按拖动排序」有三种进入方式

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/MenuSettingAdapter.kt:219-222`、:276-286，`app/src/main/java/com/RobinNotBad/BiliClient/adapter/MySpaceSettingAdapter.kt:97-100`、:106-109，`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SearchSortActivity.kt:84-96`、:105-114 —— 长按条目直接 `startDrag`，无模式、无退出按钮；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:396-449`、:665、:690 与 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/LocalFolderAdapter.kt:146`、:188-198 —— 必须先点按钮进排序模式才允许长按拖动
- **差异**：「长按拖动排序」有三种进入方式
- **影响**：有的页面长按条目直接开始拖动，有的页面必须先点按钮进排序模式才能拖，用户换页面时按原来的习惯操作会拖不动。
- **建议**：需拍板 —— 缓存族保留模式门槛（防误拖）还是回到长按即拖；`docs/review/fix-progress.md:5580` 记缓存页最初口径是「照菜单设置页的长按拖动」
- **置信**：已核实

##### K14 短视频下载走前台单文件页，「旧版下载器」开关让视频与仅音频分叉

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1517-1531` → `app/src/main/java/com/RobinNotBad/BiliClient/activity/JumpToPlayerActivity.kt:112`、:164-194 —— 短视频「下载」直接起 `DownloadActivity`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/api/PlayerApi.java:79-108` —— `dev_download_old` 为真走老前台链路，否则 `DownloadService.startDownload`，:118-132 `startDownloadingAudioOnly` 不看该开关
- **差异**：短视频下载走前台单文件页，「旧版下载器」开关让视频与仅音频分叉
- **影响**：短视频的下载不进下载队列，用户在下载列表里看不到它；开关「旧版下载器」后视频与仅音频走的又是两条不同链路，两种下载的呈现与可控程度不一致。
- **建议**：需拍板 —— 短视频是否并入队列；旧版下载器开关是否连仅音频一起管
- **置信**：已核实

##### K15 前台下载页与下载队列的呈现完全不同，返回即删半截文件

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/DownloadActivity.kt:62`、:273-276、:382-397 —— 只显示百分比，失败提示图片走 Toast、其余走 Snackbar，`onDestroy` 把本次文件全删；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:667-727` 与 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/DownloadAdapter.kt:124-170`、:178-202 —— 底栏有总进度/并行数/速度/ETA，行内可暂停/继续/重试并显示失败原因
- **差异**：前台下载页与下载队列的呈现完全不同，返回即删半截文件
- **影响**：短视频走的前台下载页只显示百分比，没有队列页的暂停与重试；用户在这页按返回，本次下载的文件会被直接删掉。
- **建议**：可补充 —— 返回时加 `TerminalDialog.confirm`；有余力再补速度
- **置信**：已核实

##### K16 播放器页下载不拦「已缓存 / 已在队列」，也不选清晰度

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:3507-3551`（:3527 按当前清晰度入队）—— 无前置判断、无清晰度选择；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:1370-1376`、:1395-1399，`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:242`，`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:1450` —— 都会先拦再让选清晰度
- **差异**：播放器页下载不拦「已缓存 / 已在队列」，也不选清晰度
- **影响**：用户在播放器页下载时不会被告已缓存或已在队列，只能按当前清晰度入队，用不到其他入口已有的拦截与清晰度选择。
- **建议**：可补充 —— 入队前套 `CacheMediaPolicy.isDownloading/isCachedFolder`
- **置信**：已核实

##### K17（已并入 C1）

- 本条与「文案与术语」专题的 C1 是同一件事，完整内容见 3.9 节的 C1。

##### K18 合集只有「下载全部（音频）」，没有视频档

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/collection/CollectionInfoActivity.kt:187-264` + `app/src/main/res/layout/cell_collection_info.xml:91-107` —— 只有音频批量按钮；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:1395-1412`、:1426-1500 —— 收藏夹批量有最高/仅音频/固定三档，`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:1363-1402` 走完整清晰度页
- **差异**：合集只有「下载全部（音频）」，没有视频档
- **影响**：用户想整批缓存合集视频时只能用音频档，得不到收藏夹批量与详情页已有的视频清晰度选择。
- **建议**：需拍板 —— 是否给合集补视频档
- **置信**：已核实

##### K19 缓存占用统计与清理入口只在设置-存储页

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/StorageActivity.kt:22`、:93-135、:108-125 + `app/src/main/java/com/RobinNotBad/BiliClient/util/AppStorageManager.kt:10-11`、:95、:167 —— 缓存视频只统计不清理；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt` —— 缓存页/下载列表页都没有占用与清理入口（grep 只命中 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1901` 注释），路径只在设置页展示（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1320`），下载列表只在删除确认里 `peekPath`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:630`）
- **差异**：缓存占用统计与清理入口只在设置-存储页
- **影响**：用户在缓存页与下载列表页看不到缓存占了多少、也没有清理入口，要查占用或清理只能去设置-存储页。
- **建议**：需拍板 —— 缓存页底栏或长按菜单加「占用 N MB」入口（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/StorageActivity.kt:22` 注释说本轮刻意只统计）
- **置信**：已核实

#### 低危

##### K20 下载列表页自身没有失败汇总与一键重试

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:950-956` + `app/src/main/java/com/RobinNotBad/BiliClient/util/DownloadFailSummary.kt:29-39` + `app/src/main/res/values/strings.xml:3877` —— 失败/中断数只出现在缓存页「下载列表」入口行；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:395-413`、:488-509 —— 页内只能整行点击重试，没有失败汇总、没有「全部重试」
- **差异**：下载列表页自身没有失败汇总与一键重试
- **影响**：下载列表页里看不到有多少任务失败或中断，也没法一次重试全部失败项，只能逐行点。
- **建议**：可补充 —— 底栏或顶栏显示 `failCount` 并加「重试失败项」
- **置信**：已核实

##### K21 缓存页能按时间排序，行内却不显示时间

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/CacheSortOrder.kt:107`、:115 + `app/src/main/java/com/RobinNotBad/BiliClient/model/LocalVideo.java:17` —— 「时间」字段按媒体文件 `lastModified` 排；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:867-939` —— 缓存行 extra 只有 上次看到/大小/画质/共 N P/外部，`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DeviceVideoListActivity.kt:198-200` 本机视频行显示「时长 · 大小 · 日期」
- **差异**：缓存页能按时间排序，行内却不显示时间
- **影响**：缓存页可以按时间排序，但行内没有任何时间信息，用户排完序也看不出每条缓存是什么时候的。
- **建议**：可补充 —— 缓存行 extra 补日期（复用 `device_video_subtitle` 格式）
- **置信**：已核实

##### K22 排序字段档全局记住，手动顺序按缓存根分键

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/CacheSortStore.kt:6-7`、:12-30 —— 字段档全局只记一份；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/CacheListOrderStore.kt:21-23`、:26-49 —— 手动顺序按缓存根路径分键，文件夹内顺序另存 `FolderManager.saveFolderVideoOrder`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1141-1162`）
- **差异**：排序字段档全局记住，手动顺序按缓存根分键
- **影响**：换一个缓存根目录后，排序字段沿用上一个目录的选择，而手动顺序是各自独立的，用户在两个目录之间看到的排列方式对不上。
- **建议**：需拍板 —— 字段档是否也按根分键
- **置信**：已核实

##### K23 下载阶段有字幕，缓存族三页都不显示字幕标记

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/service/DownloadService.kt:1705` —— 下载阶段有「下载字幕」；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalPageChooseActivity.kt`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt` —— grep `subtitle|字幕` 全部 0 命中，`app/src/main/java/com/RobinNotBad/BiliClient/util/CacheSubtitle.kt:21-40` 名字像字幕，实为「上次看到」分隔符
- **差异**：下载阶段有字幕，缓存族三页都不显示字幕标记
- **影响**：下载时可选字幕，但缓存列表、选集页与下载列表的行内都没有任何字幕标记，用户在这三页看不出哪条缓存带字幕。
- **建议**：需拍板 —— 是否在缓存行加字幕角标（需先确认字幕文件落盘位置）
- **置信**：已核实（字幕是否落进缓存目录未核实）

##### K24 两套缓存页底栏计数的文案格式与文字色不同

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiCacheActivity.kt:310-317` —— 用 `uitext_bangumiinfofragment_029`（`app/src/main/res/values/strings.xml:3163`「已选 %1$d 集」）只传 total，并按 `total>0` 切主/次文字色；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageCacheActivity.kt:143-149` —— 用 `uitext_multipagecache_005`（`app/src/main/res/values/strings.xml:3191`「已选 %1$d / %2$d」）传 selected+selectable，不设文字色
- **差异**：两套缓存页底栏计数的文案格式与文字色不同
- **影响**：同样在缓存页底栏，番剧页写「已选 N 集」并按选中状态换文字色，多 P 页写「已选 N/M」且文字色不变，两个页面的底栏计数看起来不是一套。
- **建议**：可补充 —— 多 P 侧对齐番剧的文字色与文案格式
- **置信**：已核实

##### K25 全选动作文案「全选本季」与「全选」不一

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/BangumiCacheAdapter.kt:215-218` —— `uitext_bangumiinfofragment_030/031`（`app/src/main/res/values/strings.xml:3164`「全选本季」、:3165「取消全选」）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/MultiPageCacheAdapter.kt:158-161` —— `uitext_multipagecache_002`（`app/src/main/res/values/strings.xml:3188`「全选」）+ 同一个「取消全选」
- **差异**：全选动作文案「全选本季」与「全选」不一
- **影响**：同是全选动作，番剧缓存页写「全选本季」、多 P 缓存页写「全选」，用户在两页看到的全选范围提示不同。
- **建议**：可补充 —— 统一成「全选本季」/「全选全部」之一
- **置信**：已核实

##### K26 拖动模式门槛不同

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:472-476` —— `rows.size<2` 直接拒绝并提示「至少要有两个文件夹才能排序」；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2053-2057`、:2249-2256 —— 只看 `hasSelectableItems`，1 条也能进
- **差异**：拖动模式门槛不同
- **影响**：文件夹页只有两个以上条目才能进拖动排序，缓存页一条也能进，用户在缓存页能进、在文件夹页进不去。
- **建议**：可补充 —— 缓存页对齐 `<2` 拒绝
- **置信**：已核实

##### K27 进入多选的引导时机三种

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2313-2328` —— 进多选即 toast「点条目勾选，再点「操作」」；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:441-449`、:533-545 —— 进多选无提示，点「操作」0 条才提示，`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:511-523` —— 进多选 toast「点条目勾选，再点「删除」」（`app/src/main/res/values/strings.xml:1278`）
- **差异**：进入多选的引导时机三种
- **影响**：进入多选后，有的页面立刻提示怎么勾选，有的页面要等点了操作才提示、有的完全不提示，用户在没提示的页面上不知道接下来该点哪里。
- **建议**：可补充 —— 文件夹页进多选时补同一条 toast
- **置信**：已核实

##### K28 批量操作集合差异大

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2369-2425` —— 缓存页批量菜单 5 类（迁移到本应用/删除/更新弹幕/添加到文件夹|移出文件夹）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:533-545` —— 只有「拆散文件夹」，`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:568-584` —— 只有「删除」
- **差异**：批量操作集合差异大
- **影响**：多选之后，缓存页有五类批量操作，文件夹页只有「拆散文件夹」、下载列表页只有「删除」，用户在下载列表页多选后能做的只有删除。
- **建议**：需拍板 —— 下载列表是否补批量暂停/重试
- **置信**：已核实

##### K29 下载行无大小，「点击暂停」提示被进度文案覆盖

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/DownloadAdapter.kt:124-170`、:178-202 —— 行内有状态/进度/速度/失败原因，无大小，:151-152 的「下载中（点击暂停）」会被 :186 的「状态：xx.x%」覆盖；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:867-939` —— 缓存行显示大小与画质
- **差异**：下载行无大小，「点击暂停」提示被进度文案覆盖
- **影响**：下载行里看不到文件大小，且「点击暂停」的提示会被进度文案盖掉，用户在下载列表里既不知道任务多大、也不知道可以点行暂停。
- **建议**：可补充 —— 下载行补大小；暂停提示与进度并存
- **置信**：已核实

##### K30（已并入 E29）

- 本条与「详情页」专题的 E29 是同一件事，完整内容见 3.5 节的 E29。

#### 已核实一致

- 番剧 / 多 P 缓存页的清晰度入口都在列表第 0 行、文案同为 `uitext_bangumicache_002`，`QualityHolder` 逻辑逐行相同（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/BangumiCacheAdapter.kt:169-180` / `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/MultiPageCacheAdapter.kt:124-135`）。
- 两套缓存页勾选字符都是「✓」/「○」，锁住行不摆勾选圈改写状态字（`uitext_bangumicache_008/009`），锁住行 `isClickable=false` 且清掉点击监听。
- 两套缓存页空选入队都弹「请先勾选要缓存的剧集」（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiCacheActivity.kt:408-411` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageCacheActivity.kt:209-212`）。
- 缓存页 / 文件夹页 / 下载列表在多选或排序态按返回键都只退出该模式（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2679` 起 / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:579-590` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:747-754`）。
- 三页的破坏性批量操作都走 `TerminalDialog.confirm` 且 `danger=true`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2429-2440` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:568-584` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:547-558`）。
- 缓存列表、选集页、文件夹页对「外部」条目一律只读并提示，行内统一「外部」角标（`app/src/main/res/values/strings.xml:1315`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1918-1949`、:2442-2476；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalPageChooseActivity.kt:156-247`）。
- 两套「已下载」判据都认 `audio.m4a`，纯音频条目在缓存列表与番剧/多 P 缓存页都算已下载。
- 暂停 / 失败后进度映射都会被清掉，下载行回落到 DB 状态文案（`app/src/main/java/com/RobinNotBad/BiliClient/service/DownloadService.kt:1104`、:1116、:1121）。
- 断线重连 / 等网状态在下载行内可见（`app/src/main/java/com/RobinNotBad/BiliClient/service/DownloadService.kt:2237`、:2252-2255 → `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/DownloadAdapter.kt:186`）。
- 缓存行时长角标与在线卡片同一套（`app/src/main/res/layout/cell_video_local.xml:46-49` 注释），并同受 `SHOW_VIDEO_DURATION` 开关控制（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:888-892`、:916-923）。

#### 刻意差异

- 番剧清晰度列表无「仅音频」与强制高码率档 —— `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/QualityChooserActivity.kt:244-253` 注释：番剧只有 durl（音视频合一的 mp4），只列 pgc `accept_quality`、取流失败回落固定四档。
- 多 P 缓存页单层平铺、不套番剧折叠分组 —— `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/MultiPageCacheAdapter.kt:14-15` 注释 + `docs/review/fix-progress.md:497`（用户四选一）。
- 多 P 缓存页零新布局、复用番剧布局与状态锁定判据 —— `docs/review/fix-progress.md:498`、:500。
- 文件夹列表页复用「我的-收藏」的 `manageBar` 三槽（封面 / N 个视频 / 多选 / 拖动排序）—— `docs/review/fix-progress.md:3049`、:3052（用户拍板）。
- 缓存页排序入口拆成「排序」+「拖动」两个按钮、只排视频 —— `docs/review/fix-progress.md:764`（反馈 #385 口径）。
- `FileUtil.isVideoCached` 判据有意不放宽 —— `docs/review/fix-progress.md:2834`（VideoQuickCache 只缓存第 0 页）。
- 断线自动重连开关放在「下载引擎」组 —— `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1252-1254` 注释。
- 缓存视频占用这一轮只统计不清理 —— `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/StorageActivity.kt:22`、`app/src/main/java/com/RobinNotBad/BiliClient/util/AppStorageManager.kt:10-11`。
- `LocalListActivity` 继承 `InstanceActivity` 而非 `RefreshListActivity` —— `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:332-336` 注释（26.11.18 试过编译不过）。
- `MultiPageActivity` 旧「下载全部分P」模式保留但已无调用方（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/MultiPageActivity.kt:69-95`、:136-177；全仓 `putExtra("download"` 只有 `app/src/main/java/com/RobinNotBad/BiliClient/api/PlayerApi.java:85` 与 `app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1531`，都指向 `JumpToPlayerActivity`）—— 死分支，不影响界面。

### 3.8 顶栏与导航（T）

#### 中危

##### T1 搜索页分类横滑用 ViewPager2 原生手势（1:1 门槛），未按约定改用 SwipePageLayout

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchActivity.kt:146` —— `viewPager.isUserInputEnabled = true`，各页是竖向结果列表（SearchFragment 用 fragment_simple_refresh）；B 侧 `docs/agents/dev-conventions.md:21` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoFeedFragment.kt:238-240` —— 约定要求 false + SwipePageLayout（|dx|>|dy|*2 才算横滑），短视频侧照做
- **差异**：全仓只有这一处设置 isUserInputEnabled；ViewPager2 门槛是 dx>dy，竖滑稍斜就判成横滑切分类
- **影响**：手表上搜索结果列表被斜着滑时，分类会误切走
- **建议**：可补充 —— 改 false + 每页根布局 SwipePageLayout，或只保留点分类标签切换
- **置信**：已核实（主审已复核）

##### T2 文件管理页自装顶栏长按（页面菜单）却没覆写 handlesTopbarLongPress

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/file/FileBrowserActivity.kt:109-115` —— onCreate 给 R.id.top 装点击（navigateUp）与长按（showPageMenu，:577，页面菜单唯一入口）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:677-696` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoActivity.kt:244` —— 基类 onStart 靠 hasOnLongClickListeners 探测，探测失败就覆盖子类监听器，视频详情页覆写 `handlesTopbarLongPress()=true` 让路
- **差异**：文件管理页没覆写，探测失败（ViewCapabilityProbe 返回 null）的手表上基类长按会覆盖页面菜单（`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:675-676` 注释自述过这个坑）；该页也完全不读 TopbarLongPressPrefs，「不响应 / 仅视频详情页」模式下仍弹页面菜单
- **影响**：部分手表上文件管理页的页面菜单（隐藏文件 / 新建文件夹 / 回存储位置 / 刷新）点不出来；关掉长按顶栏后它仍响应
- **建议**：可补充 —— 覆写 `handlesTopbarLongPress()=true` 并按 `TopbarLongPressPrefs.mode()` 决定是否响应；覆写后震动判据会走视频页判据，需一并处理
- **置信**：已核实（主审已复核；安装顺序与覆盖条件）；哪些机型探测失败属推测

##### T3（已并入 L7）

- 本条与「列表项交互」专题的 L7 是同一件事，完整内容见 3.2 节的 L7。

##### T4 缓存三页多选态下顶栏点击与返回键结果不同

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:363-365` —— 顶栏点击 `if (isFolderPage) finish() else menuClick.run()`，不判 selectionMode / sortMode，另两页走基类 setTopbarExit（`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:426-441`，finish）；B 侧 同三页的 onBackPressed（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:2679-2693`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:747-754`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalFolderListActivity.kt:579-590`）—— 先退排序 / 多选态
- **差异**：缓存三页多选态下顶栏点击与返回键结果不同
- **影响**：多选态点顶栏想「返回」时，文件夹页直接退出、缓存顶层页弹出主菜单
- **建议**：可补充 —— 顶栏点击先判 sortMode / selectionMode，退态后再执行原动作
- **置信**：已核实（主审已复核）

##### T5 动态列表两个入口进详情页跳转方式不同，删除后只有一个入口能同步列表

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:984-988` —— 卡片点击走 `enterDynamicDetailPageForResult`（GO_TO_INFO_REQUEST=71），`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicActivity.kt:369-376` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserInfoActivity.kt:81-83` 收到 RESULT_OK 后把这条从列表移除；B 侧 同文件 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:1130-1137` —— 评论按钮走 enterDynamicDetailPage（不带结果），详情页删除时仍是 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:172-180` 的 setResult(RESULT_OK)+finish()
- **差异**：动态列表两个入口进详情页跳转方式不同，删除后只有一个入口能同步列表
- **影响**：从评论按钮进详情删掉的动态仍留在列表里，要手动刷新才消失；卡片入口则立刻消失
- **建议**：可补充 —— 评论入口也用 ForResult，或详情页删除后统一发事件让列表移除
- **置信**：已核实
- 参见 E2

##### T6 历史记录页的搜索条没套玻璃轨道、也不随滚动收回

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:129-149` —— 复用 filterBar 做搜索条：没有 SegmentedBarStyle.applyTrack、搜索格没有 itemBackground、没有 setupAutoHideBars，右侧另加年份 chip（:155-163）；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:1210-1236`（applyTrack + itemBackground + setupAutoHideBars）与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:151-167`（applyTrack + setupAutoHideBars）
- **差异**：历史记录页的搜索条没套玻璃轨道、也不随滚动收回；格子 token 也不统一（touch_min+13sp vs segmented_bar_min+text_body）
- **影响**：历史记录页的搜索条与其他带搜索条的列表页外观不同，滚动列表时搜索条一直占着位置不收回。
- **建议**：可补充 —— 补 applyTrack + setupAutoHideBars，格子 token 与收藏夹页对齐
- **置信**：已核实

##### T7 搜索页带关键词进入时顶栏点击是「返回详情页」，图标却仍是朝下的菜单箭头

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchActivity.kt:325-327` —— intentKeyword 非空时给 R.id.top 装 finish()，全文件没有换图标的代码，`app/src/main/res/layout/activity_search.xml:161` 是 arrow_down；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:342-347` —— 缓存文件夹页当二级页时用 TextViewCompat 把图标换成 arrow_back，与 finish() 配套
- **差异**：搜索页带关键词进入时顶栏点击是「返回详情页」，图标却仍是朝下的菜单箭头
- **影响**：从详情页带关键词进搜索页时，顶栏图标看起来是菜单入口，点下去却是返回，用户会以为点错了地方。
- **建议**：可补充 —— intentKeyword 非空时把 pageName 左侧图标换成 arrow_back
- **置信**：已核实（主审已复核）

##### T8 4 个页面的顶栏标题 / 时钟不走共享样式，M3 方屏下时钟明显偏大

- **证据**：A 侧 `app/src/main/res/layout/activity_menu.xml:27`（标题用 TextAppearance.Material3.TitleMedium、无 bold）、`app/src/main/res/layout/activity_menu.xml:32`（时钟无 textAppearance / textSize / textColor）；`app/src/main/res/layout/activity_image_viewer.xml:16`（pageName）、:31（timeText）、`app/src/main/res/layout/activity_key_binding.xml:17`（pageName）、:32（timeText）、`app/src/main/res/layout/activity_setting_menu.xml:14`（pageName）、:29（timeText）同样只有 bold、时钟无样式（S6：`app/src/main/res/layout/activity_setting_menu.xml` 的 pageName 只有 textStyle=bold + arrow_back、无 textAppearance，timeText 无 textAppearance / textSize / textColor）；B 侧 其余 52 份布局 + `app/src/main/res/values/styles_m3_pages.xml:15-32`（TextAppearance.ReBili.PageTitle / PageClock）；S6 侧 `app/src/main/res/layout/activity_setting_search.xml:13-27`（TextAppearance.ReBili.PageTitle）、:29-39（PageClock + `?attr/reBiliTextSizePageClock` + `?attr/colorOnSurfaceVariant`）；V9 侧 `app/src/main/res/layout/activity_live_info.xml:56`、`app/src/main/res/layout/activity_opus_info.xml:62`、`app/src/main/res/layout/activity_private_msg.xml:45` 的 timeText 有 `@style/TextAppearance.ReBili.PageClock`；V9 侧按实测：`app/src/main/res/layout` 共 193 份布局，带 `@+id/pageName` 的 56 份、用 TextAppearance.ReBili.PageTitle 的 52 份、用 TextAppearance.ReBili.PageClock 的 51 份，`app/src/main/res/layout/activity_menu.xml` 用的是 TextAppearance.Material3.TitleMedium
- **差异**：这 4 页时钟落到主题默认 textViewStyle（`app/src/main/res/values/themes.xml:51` 等，14sp），其余页是 reBiliTextSizePageClock（M3 下 `app/src/main/res/values/themes.xml:131` = text_caption 11sp）；`app/src/main/res/layout/activity_setting_menu.xml` 由 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingMenuActivity.kt:19` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingMySpaceActivity.kt:25` 共用
- **影响**：M3 风格方屏上主菜单、设置菜单、按键绑定、图片查看的时钟比别的页大一号；经典风格（`app/src/main/res/values/themes_ui_style.xml:104` 时钟也是 text_topbar）与圆屏（setRound 强制 12sp）下看不出差异；能量风格下这三页标题比别页大 1sp（`app/src/main/res/values/themes_ui_style_energy.xml:56`），自定义字体与字距不生效
- **建议**：可补充 —— 4 份布局改用 TextAppearance.ReBili.PageTitle / PageClock（S6：pageName 补 `textAppearance="@style/TextAppearance.ReBili.PageTitle"`、timeText 补 PageClock 三件套；V9：三处各补两行 textAppearance）
- **置信**：已核实（主审已复核；字号链路）；颜色差异属推测
- （与 S6、V9 同一件事）

#### 低危

##### T9 分享入口两套外观：直播 / 专栏详情页是图标，收藏夹 / 合集 / 订阅页是文字胶囊

- **证据**：A 侧 `app/src/main/res/layout/activity_live_info.xml:40` 与 `app/src/main/res/layout/activity_opus_info.xml:46` —— ImageView + icon_share，marginEnd 2dp，没有 layout_centerVertical，只接点击（`app/src/main/java/com/RobinNotBad/BiliClient/activity/live/LiveInfoActivity.kt:118`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/article/OpusInfoActivity.kt:82`）；B 侧 `app/src/main/res/layout/activity_simple_refresh.xml:59-64` —— TextView「分享」+ centerVertical，marginEnd 4dp，由 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:205-209` 打开并交 TopbarActions.layoutTopbar 算锚点
- **差异**：分享入口两套外观 —— 直播 / 专栏详情页是图标，收藏夹 / 合集 / 订阅页是文字胶囊
- **影响**：同样在顶栏分享，直播与专栏详情页是图标、收藏夹 / 合集 / 订阅页是文字胶囊，同类页面的顶栏分享入口看起来不是一套。
- **建议**：需拍板 —— 统一成图标还是文字
- **置信**：已核实

##### T10 下载进度页、跳转中转页的返回键直接 finish()，不认 back_disable

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/DownloadActivity.kt:395` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/JumpToPlayerActivity.kt:197` —— `override fun onBackPressed() { finish() }`；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:315-317`（基类读 back_disable）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/file/FileBrowserActivity.kt:133-137`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingQualityActivity.kt:88-90`（覆写也先判 back_disable）
- **差异**：`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/UpdateActivity.kt:488` 同类做法但有注释说明「本页必须始终能退出（反馈 #237）」，这两页台账里查不到记录
- **影响**：用户在下载进度页与跳转中转页按返回键会直接退出，绕过设置里的 back_disable 拦截。
- **建议**：需拍板 —— 若是有意，补注释与台账；否则按基类补 back_disable 判断
- **置信**：已核实（代码）；动机属推测

##### T11 设置-画质页顶栏点击不判 back_disable，返回键判

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingQualityActivity.kt:65`（顶栏 → onBackStep()，:168-176 不看 back_disable）；B 侧 同文件 :88-90（返回键先判 SettingsKeys.BACK_DISABLE），对照 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/UpdateActivity.kt:113`（顶栏直接转调 onBackPressed）
- **差异**：设置-画质页顶栏点击不判 back_disable，返回键判
- **影响**：同样在设置-画质页，按返回键会被 back_disable 拦住，点顶栏却直接走返回，用户在开了拦截时仍能从顶栏退出。
- **建议**：需拍板 —— back_disable 是否也该拦顶栏；若不该，写进约定
- **置信**：已核实

##### T12（已并入 LL9）

- 本条与「列表加载与状态」专题的 LL9 是同一件事，完整内容见 3.3 节的 LL9。

##### T13 圆屏下标题仍被居中后的时钟左缘限宽，长标题可能比方屏更早省略

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:446-448`、:449-480 —— 圆屏分支只 addRule(CENTER_HORIZONTAL) + 改 WRAP_CONTENT，不摘标题上的 toStartOf / toLeftOf(时钟)；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/ImageViewerActivity.kt:405-407`、`app/src/main/java/com/RobinNotBad/BiliClient/util/view/TopbarActions.kt:132`、:188-191、`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:8080-8090` —— 其它三处圆屏适配都先 removeRule 再加
- **差异**：圆屏时钟居中在上一行后，标题右边界还钉在时钟左缘（RelativeLayout 先按 toLeftOf 定上界再量宽），可用宽度约半个屏
- **影响**：圆屏下标题的右边界仍钉在居中时钟的左缘，可用宽度约半个屏，长标题在圆屏上可能比方屏更早被截断（可见后果为推测）
- **建议**：可补充 —— 圆屏分支先 removeRule(START_OF/LEFT_OF) 再居中；属 L2，需上圆屏真机用长标题验证
- **置信**：机制已核实（按 AOSP RelativeLayout 源码核对过优先级）；可见后果属推测

##### T14 4 份布局的标题右边界只写 toStartOf、缺 toLeftOf

- **证据**：A 侧 `app/src/main/res/layout/activity_message.xml:24`、`app/src/main/res/layout/activity_simple_main_refresh.xml:23`、`app/src/main/res/layout/activity_update.xml:23`、`app/src/main/res/layout/activity_setting_player_ui.xml:25`；B 侧 其余 52 份带 @id/pageName 的布局两者都写，守卫单测 `app/src/test/java/com/RobinNotBad/BiliClient/ui/TopbarTitleRoomTest.kt:72-73` 只要求其一
- **差异**：4 份布局的标题右边界只写 toStartOf、缺 toLeftOf
- **影响**：这 4 页的标题右边界只靠一条约束，与其余页面的两条约束写法不一致，顶栏标题的宽度规则在这 4 页与别的页不是同一套。
- **建议**：可补充 —— 补 layout_toLeftOf；可选把单测改成两条都要有
- **置信**：已核实

##### T15 搜索页标题是唯一不写 lines=1、且宽度为 wrap_content 的

- **证据**：A 侧 `app/src/main/res/layout/activity_search.xml:149-161` —— pageName width=wrap_content（:151）、没有 `android:lines="1"`；B 侧 其余 55 份：match_parent + lines="1"，`docs/agents/dev-conventions.md:44`（省略号由 setRound 运行时补）
- **差异**：靠 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:446-448` 运行时补 maxLines=1 + ellipsize，行为一致
- **影响**：无可见后果 —— 单行与省略号由基类在运行时补齐，行为与其他页一致，但这条约束只写在代码里，布局上看不出来。
- **建议**：可补充 —— 补 lines=1，宽度改 match_parent
- **置信**：已核实

##### T16 菜单页 KEYCODE_MENU 处理后不消费事件，基类会再 finish 一次

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/MenuActivity.kt:1009-1011` —— finish() 后仍 return super.onKeyDown(...)；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/InstanceActivity.kt:85-91`（消费并 return true）、`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:609-616`（KEYCODE_MENU → finish()）
- **差异**：菜单页 KEYCODE_MENU 处理后不消费事件，基类会再 finish 一次
- **影响**：菜单页按菜单键会连着走两遍退出流程，与其他消费该事件的页面不是同一套行为。
- **建议**：可补充 —— MenuActivity 里 return true
- **置信**：已核实

##### T17 台账称私信页「顶栏长按关掉所有详情页」已有，公开侧代码里没有

- **证据**：A 侧 `docs/review/fix-progress.md:3715` —— #120 记「顶栏长按关掉所有详情页」已有；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/message/PrivateMsgActivity.kt:39-114` —— 全文件没有 R.id.top、没有长按、没有 EventBus，CloseAllVideoPagesEvent 只有 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoActivity.kt:237`、:256 一处收发
- **差异**：台账称私信页「顶栏长按关掉所有详情页」已有，公开侧代码里没有
- **影响**：按台账，用户在私信页长按顶栏应能关掉所有详情页；公开侧实际没有这个功能，用户在这页长按顶栏不会关掉详情页。
- **建议**：需拍板 —— 可能在私有侧；否则更新台账
- **置信**：已核实（公开侧）；私有侧未查

##### T18 番剧页的页签条不随滚动收回，收藏夹 / 稍后再看 / 关注页的筛选条会

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/BangumiActivity.kt:235-238` —— tabBar 套轨道 + 拖动切换，不调 setupAutoHideBars；B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:69`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:394`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:167` —— 顶部条交给 setupAutoHideBars
- **差异**：番剧页的页签条不随滚动收回，收藏夹 / 稍后再看 / 关注页的筛选条会；关注页分组行同样常露（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:166` 注释说明原因）
- **影响**：番剧页的页签条始终占着顶部，收藏夹、稍后再看与关注页的筛选条滚动时会收回，同类页面的顶部条行为不一致。
- **建议**：需拍板 —— 页签条是否算「用户正在用的条」而不收
- **置信**：已核实

#### 已核实一致

- 一级菜单页 / 二级页顶栏角色：`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/InstanceActivity.kt:48-57`（setMenuClick，图标覆盖 arrow_down）与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:426-441`（setTopbarExit，finish）分工一致；arrow_down 只出现在 5 份菜单级布局，其余为 arrow_back。
- 标题右边界：56 份带 @id/pageName 的布局全部在 @id/top 内、全部有 layout_toStartOf；时钟除 3 份自绘顶栏外都在顶栏内，`app/src/main/java/com/RobinNotBad/BiliClient/ui/widget/TopbarIsland.kt:101` 只接管顶栏内的 timeText。
- 圆屏：全仓无 `override fun setRound`；圆屏额外处理只有 `app/src/main/java/com/RobinNotBad/BiliClient/activity/ImageViewerActivity.kt:377` 与短视频 PageHolder 留白。
- 旋钮：75 份含滚动控件的布局里 66 份用 Rotary*（含三个列表模板），其余 3 份由 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:414-419` 挂在 DecorView 的兜底覆盖。
- 跳转：类型化内容一律走 TerminalContext（全仓 105 处 enter*/jumpTo*），URL 一律走 LinkUrlUtil → DeepLinkDispatcher（3 个直接调用点）；`app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:1179`、:1193、:1470 的直连与统一入口 extras 等价。
- 灵动岛：`app/src/main/java/com/RobinNotBad/BiliClient/ui/widget/IslandPolicy.kt:81` FEATURE_ENABLED=false，所有页面都没有时钟胶囊。
- 双击顶栏伪装只由基类安装（`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:725-766`），全仓没有页面给 R.id.top 装 OnTouchListener。
- 弹窗 / 教程页返回键：DialogActivity、ConfirmDialogActivity、ListDialogActivity、InputDialogActivity 都吃掉返回，`app/src/main/java/com/RobinNotBad/BiliClient/activity/TutorialPagerActivity.kt:286` 强制教程不许跳过。
- 伪装页：`app/src/main/java/com/RobinNotBad/BiliClient/activity/disguise/CalculatorDisguiseActivity.kt:147-154` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/disguise/BluetoothDisguiseActivity.kt:94-99` 都吃掉返回并同拦 KEYCODE_ESCAPE。
- 多选条都没交给 setupAutoHideBars（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:393` 注释、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:356-359` 自管），符合约定；菜单「继续播放」长按进详情是列表项长按（`app/src/main/java/com/RobinNotBad/BiliClient/activity/MenuActivity.kt:405-423`）。

#### 刻意差异

- 播放器页与短视频页自绘顶栏（`app/src/main/res/layout/activity_player.xml:168-200`、`app/src/main/res/layout/fragment_short_video_page.xml`、`app/src/main/res/layout/fragment_short_video_page_new.xml`）—— 约定里的播放器 / 伪装页条目 + `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:139-150` 注释。
- 稍后再看页按 intent 的 from 决定顶栏角色（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:35-60`）—— 注释写明是 26.11.25 换基类后的补救。
- 更新页顶栏转调 onBackPressed、强制更新时也允许退出（`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/UpdateActivity.kt:113`、:480-497）—— 注释 481-486：反馈 #237。
- 私信页时钟让位给 refresh_btn（`app/src/main/res/layout/activity_private_msg.xml:44-52`）—— 布局注释：26.11.23 手改自动刷新为手动。
- 直播 / 专栏 / 私信 / 播放器设置四页标题右边界锚在 btn_share / refresh_btn / btnFull 而非时钟 —— `docs/agents/dev-conventions.md:43` 明确允许。
- 搜索页带关键词时顶栏点击 = 返回详情页（`app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchActivity.kt:325-329`）—— 代码与提示文案是有意的，缺的只是图标（见 T7）。
- 菜单页不装顶栏长按（`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:683`）—— TopbarLongPressPrefs KDoc 写明。
- 视频详情页顶栏长按 = 关闭所有详情页（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoActivity.kt:244-259`）—— 基类 KDoc 说明这是唯一自接管长按的页面。
- 播放器设置页整份没有时钟（`app/src/main/res/layout/activity_setting_player_ui.xml`）—— 顶栏右侧是 btnFull，约定 :43 举例就是它。
- 缓存文件夹页把图标换成 arrow_back（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:342-347`）—— 注释说明文件夹页是二级页。

### 3.9 文案与术语（C）

#### 高危

##### C1 「缓存 / 下载」同一功能两套叫法，且同一文件、同一链路内混用

（与 K17 同一件事）

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/MenuActivity.kt:104` 菜单项「缓存」；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoQuickCache.kt:82`、:136「已开始缓存」、:41「番剧暂不支持快速缓存」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1263` `title("缓存选项")`、:1320「缓存路径」；`app/src/main/res/layout/fragment_video_info.xml:381-387` 与 `app/src/main/res/values/strings.xml:2157`、`app/src/main/res/layout/fragment_media_info.xml:354-360` 与 `app/src/main/res/values/strings.xml:3159` —— 两处详情页按钮都写「缓存」。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:98` `setPageName("下载列表")`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:237`「已开始下载；未授予通知权限…」、:1374「已在下载队列」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1244` `title("下载引擎")`、:1331「图片下载路径」；`app/src/main/res/layout/activity_player.xml:1235-1244` 与 `app/src/main/res/values/strings.xml:3438`「下载」；`app/src/main/res/values/strings.xml:3728`「缓存到本地」；`app/src/main/res/values/favorite_port_strings.xml:31-44`（入口「下载」、弹窗正文「将缓存 %1$d 条视频」）。同一文件 / 链路内混用：`app/src/main/res/values/strings.xml:276` `desc_download_fail_notify` 一句里同时出现「缓存任务失败 / 下载成功 / 下载列表」；`app/src/main/res/values/strings.xml:1243` 键名 `text_download_bangumi_all_queued` 值却是「这些剧集都已加入缓存队列」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/QualityChooserActivity.kt:200`「仅大会员可下载喵~」vs :216「缓存失败」；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/ArticleCardAdapter.kt:85`「该专栏已缓存」vs :116「专栏已缓存」。
- **差异**：同一动作（把视频存到本机）在菜单、详情页、播放器、收藏夹批量、设置页五个入口用了「缓存 / 下载 / 缓存到本地」三种叫法，且同一文件、同一链路内混用。
- **影响**：用户不知道「缓存」和「下载」是不是同一件事；设置里「缓存选项 / 下载引擎 / 缓存路径 / 图片下载路径」四个相邻项互相打架。
- **建议**：**需拍板** —— 定一个主词并按族迁移，弹窗正文同步；文案侧建议统一为「下载」（「缓存」只保留给「缓存文件 / 清除缓存」这类名词义），番剧侧 14 条 `uitext_bangumiinfofragment_025..038` 与 `uitext_bangumicache_001..006` 是纯资源，改起来成本低；缓存与下载侧建议统一为「缓存」，与详情页按钮一致。
- **置信**：已核实（主审已复核）

##### C2 未登录 / 登录失效文案至少 9 种，`ApiErrorText` 已有统一函数却被 20+ 处绕过

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/api/ApiErrorText.kt:30` `loginRequired()`=「还没有登录喵~」、:34 `tokenExpired()`=「登录凭证已失效，请重新登录」（已被 44 处调用）。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:757`「请先登录」、:796「需要重新登录」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/vote/VoteInfoActivity.kt:297`、:314 同两句；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditUserInfoActivity.kt:105`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditSignActivity.kt:101`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditProfileActivity.kt:167`「账号未登录」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:54`「没有登录or登录信息有误？」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/BangumiInfoFragment.kt:689`「未登录，无法追番」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/SplashActivity.kt:227`、:252、:519「登录信息过期，请重新登录！」；`app/src/main/java/com/RobinNotBad/BiliClient/util/MySpaceLoadErrorText.kt:104`「加载失败，点我重新登录」；`app/src/main/res/values/strings.xml:331`「你还木有登录哦！点击这里登录」。另有 12 处直接硬编码「还没有登录喵~」而不调 `loginRequired()`（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:80`、:348、:387，`app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:551`、:623，`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/send/SendDynamicActivity.kt:123`，`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/PrivateMsgActivity.kt:209`，`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditUserInfoActivity.kt:29`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditSignActivity.kt:39`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditProfileActivity.kt:35`，`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:219`，`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/AddFavoriteActivity.kt:36`，`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:383`、:761、:1182）。
- **差异**：同为 -101 / -111 的登录态错误，至少有 9 种说法，且 20+ 处绕过已有的统一函数。
- **影响**：同为 -101 / -111，用户在不同页面看到 9 种说法。
- **建议**：**可补充** —— 9 种写法全部收敛到 `ApiErrorText.loginRequired()` / `tokenExpired()`（纯函数、不读资源）；`app/src/main/res/values/strings.xml:331` 的「木有 / 哦」是否保留属文风，需拍板。
- **置信**：已核实（主审已复核）

##### C3 万 / 亿 四套格式化实现，热搜 ≥1 亿会显示成「10000.0万」

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/StringUtil.java:122-129` `toWan(long)` —— 四舍五入，19999 → `"2.0万"`。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/model/ShortVideoItem.kt:113-120` `formatCount(Long)` —— **截断**，19999 → `"1.9万"`；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/HotSearchAdapter.kt:28-31` `formatHeat(Long)` —— **无亿档**，`heat/10000.0` 一律 `"%.1f万"`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/BangumiInfoFragment.kt:1044-1050` `formatNumber(Int)` 第三份。
- **差异**：同一个数字有四套格式化实现，四舍五入 / 截断 / 无亿档各不相同。
- **影响**：同一数字在短视频流、直播间、番剧详情、热搜榜上可能显示不同值；热搜热度破亿时显示「10000.0万」。
- **建议**：**可补充** —— 删掉 `ShortVideoItem.formatCount` 与 `HotSearchAdapter.formatHeat`，统一走 `StringUtil.toWan`；`BangumiInfoFragment.formatNumber` 同理。
- **置信**：已核实（主审已复核）

#### 中危

##### C4 空态失败提示四套句式（点我重试 / 点此重试 / 请重试 / 请稍后重试）

- **证据**：A 侧 `app/src/main/res/values/strings.xml:1207`「啥都木有~\n点我重试」；`app/src/main/java/com/RobinNotBad/BiliClient/util/MySpaceLoadErrorText.kt:105`「加载失败，点我重试」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchFragment.kt:141`、:243、:253；`app/src/main/java/com/RobinNotBad/BiliClient/activity/feedback/FeedbackListActivity.kt:90`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicTopicActivity.kt:79`。B 侧 `app/src/main/res/values/strings.xml:3177` `uitext_bangumicache_003`「加载失败，点此重试」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/ChatSettingsActivity.kt:110`「加载失败，请重试」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageSettingsActivity.kt:66`、:74；`app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:860`「加载失败，请稍后重试」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/HotSearchActivity.kt:41`、:48「…请稍后重试」。
- **差异**：同类空态失败提示有四套句式（点我重试 / 点此重试 / 请重试 / 请稍后重试）。
- **影响**：用户在同类「加载失败」页面上得到不同的操作暗示，有的写明可点、有的只说请重试，容易误以为该页不可操作。
- **建议**：**可补充** —— 统一为「加载失败，点我重试」，与 `text_list_empty_retry` 对齐。
- **置信**：已核实

##### C5 同一页面内两种空态说法

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:1113`「收藏夹为空」（虚拟合集连播前置检查）、:501「这个收藏夹是空的喵~」（列表空态）。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/BangumiInfoFragment.kt:587`「该季暂无内容」vs :853「该季暂无剧集」+ :854「选择剧集」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:456`「下载列表为空」第三种句式。
- **差异**：同一页面对同一空状态给出两种说法（收藏夹「收藏夹为空」vs「这个收藏夹是空的喵~」；番剧「该季暂无内容」vs「该季暂无剧集」），下载列表又是第三种句式。
- **影响**：同一页面对同一状态给出两种文案，用户可能以为是两种不同状态；三个列表的空态句式也不统一。
- **建议**：**可补充** —— 收藏夹统一「收藏夹为空」，番剧统一「该季暂无剧集」。
- **置信**：已核实

##### C6 删除 / 移除 / 清空 / 清除 / 清理 五词混用，收藏夹批量一条链路里就出现三词

- **证据**：A 侧 `app/src/main/res/values/strings.xml:3133` `uitext_favoritevideolistactivity_017` 按钮「删除(%1$d)」；:3135「已删除 %1$d 条」；:2779「批量删除内容」。B 侧 `app/src/main/res/values/strings.xml:3134`「确定把选中的 %1$d 条从收藏夹里**移除**吗？」；:2783「勾选要**移除**的内容后删除」；:2780「**清空**失效内容」、:2784「**清理**已失效…」、:2052「确定**清空**…吗？**清理**后不可恢复。」、:2054 按钮「清空」、:2053「清理完成」。分族：稍后再看全族用「移除」（`app/src/main/res/values/strings.xml:2389`、:2390、:2105、:2387、:3130、:3131，`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:229`）；搜索历史与登录记录用「清空」（`app/src/main/res/values/strings.xml:2022-2025`、:4005-4010）；教程用「清除」（`app/src/main/res/values/strings.xml:391`、:1780、:1391、:1809、:3250）。
- **差异**：删除 / 移除 / 清空 / 清除 / 清理五词混用，收藏夹批量一条链路里就出现三词。
- **影响**：收藏夹批量删除的确认弹窗里「删除」「移除」「清空」并存，用户难以判断确认后到底是删掉还是只移出；各族的用词规则也没有统一口径。
- **建议**：**需拍板** —— 定规则（建议：用户主动删东西一律「删除」，系统自动清理用「清除」，「清空」只用于整体操作），收藏夹那条链路优先。
- **置信**：已核实

##### C7 省略号三种写法混用（`...` / `…` / `……`），约定明文要求 U+2026

- **证据**：A 侧 `app/src/main/res/values/strings.xml` 里 `...` 共 32 次 / 24 行：`app/src/main/res/values/strings.xml:95`、:131、:135、:1421、:1423、:1424、:1425、:1434、:1884、:1959、:1988、:2071、:2072、:2074、:2148、:2170、:2325、:2326、:2341、:2344、:2804、:2808、:3029、:3030（草稿原列 23 行，漏 :95 `egg_zisekongling_nahida`，其余 23 行逐行属实）；代码里用户可见的 `...` 字面量共 23 行 / 24 处：`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/send/SendDynamicActivity.kt:302`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:57`、:60、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/PrivateMsgActivity.kt:388`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageActivity.kt:465`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditProfileActivity.kt:86`、:115、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditUserInfoActivity.kt:54`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditSignActivity.kt:70`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1381`、:1531、:2484、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoFeedFragment.kt:454`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:713`、:722、`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:10015`、:11882、`app/src/main/java/com/RobinNotBad/BiliClient/model/DownloadSection.java:95`、:100、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/login/CaptchaWebViewActivity.kt:217`、:233、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:513`、:516（草稿原写「21 处」，既不等于自列的 17 行 / 18 处，也漏了后 6 行）。B 侧 `app/src/main/res/values/strings.xml` 里单个 U+2026 共 69 个字符 / 52 行（草稿「59 条」复现不出，其列出的 9 行都真）：`app/src/main/res/values/strings.xml:1208`、:1223、:1040、:1096、:3207、:1956、:2129、:3171、:3976；两个 U+2026 共 17 行（草稿列 14 行，漏 :94、:96、:123）：`app/src/main/res/values/strings.xml:94`、:96、:123、:307、:309、:313、:344、:351、:384、:385、:386、:1799、:1801、:1826、:1827、:1834、:1896。约定：`docs/copy-inventory/STRINGS-MIGRATION.md:174` 明确要求用 U+2026。同动作成对冲突：「正在上传图片...」vs「正在上传图片喵…」；「正在提交中...」vs「正在保存…」；「正在发送验证码...」vs「正在发送…」；「正在处理登录……」vs「正在处理中…」。全仓扫描口径：非注释且含引号的 .kt / .java 行共 41 行 / 42 处，其中 2 行是行尾注释（`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:779`、`app/src/main/java/com/RobinNotBad/BiliClient/api/ImageApi.java:213` 的 `// RIFF....WEBP`）、2 行是 `Logu.d` 调试日志（`app/src/main/java/com/RobinNotBad/BiliClient/util/NetWorkUtil.java:557`、:714）、14 行是 `app/src/main/java/com/RobinNotBad/BiliClient/util/UiText.kt` 的映射键，剩下 23 行 / 24 处才是用户可见字面量。
- **差异**：省略号三种写法混用（`...` 32 次 / 24 行 + 代码 24 处、单个 U+2026、双 U+2026 17 行），与明文约定不符。
- **影响**：同一动作的成对提示（如「正在上传图片...」与「正在上传图片喵…」）在相邻页面省略号写法不同，用户会误以为是两个不同状态；三种写法的字宽也不同。
- **建议**：**可补充** —— 统一成单个 `…`（纯字面量替换）：`...` 共 56 处（`app/src/main/res/values/strings.xml` 32 次 + 代码用户可见字面量 24 次），`……` 共 20 处（`app/src/main/res/values/strings.xml` 17 行 + `app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:311`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/NoticeHolder.kt:132`、:150）；另有 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingText.kt:362`、:363 与 `app/src/main/java/com/RobinNotBad/BiliClient/util/UiText.kt:68` 是映射键，不在替换范围。
- **置信**：已核实（引用行逐行属实；草稿「24 条 / 59 条 / 21 处 / 45 处与 14 处」四个计数复现不出，已按实测改写）

##### C8 「分享 / 转发」同一功能两名

- **证据**：A 侧 `app/src/main/res/values/strings.xml:3986` `share_entry`「分享」（注释：手表屏窄只放两个字）、:3959「分享」、:3962-3966「分享视频 / 分享直播间 / 分享文章 / 分享至动态 / 分享至消息」、:3980、:3984「分享动态 / 分享收藏夹」、:3174「分享」。B 侧 `app/src/main/res/values/strings.xml:3976`「正在转发…」、:3977「这条内容暂不支持转发」、:2642 教程「长按「转发」按钮」、:2883 `text_celldynamic_02`「转发」、:2266「转发动态」、:2133「视频转发不支持带图，请去掉图片后重试」；代码 `app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/send/SendDynamicActivity.kt:604`、:608、`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicActivity.kt:56`、:79、:81、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:145`、:161、:162。
- **差异**：同一功能在入口按钮与面板叫「分享」，在过程提示、教程与动态卡片上叫「转发」。
- **影响**：用户在分享面板上看到「分享」，发出后提示却是「正在转发…」，失败时又是「这条内容暂不支持转发」，容易以为分享与转发是两个功能。
- **建议**：**需拍板** —— 选「分享」（B 站官方用语）或「转发」；建议按钮与面板保留「分享」，过程提示统一成「分享中…/分享成功/分享失败」。
- **置信**：已核实

##### C9 「输入为空」5 种句式 + 3 种语气词

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicActivity.kt:171`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:307`、:610「还没输入内容呢~」。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchActivity.kt:523`「还没输入内容喵~」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/send/SendDynamicActivity.kt:477`「正文不能为空」；`app/src/main/java/com/RobinNotBad/BiliClient/api/FollowApi.java:356`、:358「分组名不能为空」；`app/src/main/res/values/strings.xml:1888`「你还木有输入喵~」。
- **差异**：「输入为空」有 5 种句式、3 种语气词。
- **影响**：同一类校验失败在搜索框、发动态、回复、分组名处说法不一，语气从「呢~」到「喵~」到生硬的「不能为空」，风格不统一。
- **建议**：**可补充** —— 搜索框改为「还没输入内容呢~」；「不能为空」族是否统一需拍板。
- **置信**：已核实

##### C10 「已经做过」族 3 种句式 + 3 种语气词

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:780`「已经点赞过了喵~」。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/api/ReplyApi.java:667`「已经点过赞了」、:669「已经点过踩了」；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:463`「已经删除过了哦~」；同函数内 `app/src/main/java/com/RobinNotBad/BiliClient/api/ReplyApi.java:663`、:665「取消赞失败：没有点过赞」第四种。
- **差异**：「已经做过」族有 3 种句式 + 3 种语气词，同一函数内还有第四种（「取消赞失败：没有点过赞」）。
- **影响**：同一操作重复点击时，不同页面给出不同措辞，用户难以确认是「已经点过」还是「操作失败」。
- **建议**：**可补充** —— `ReplyApi` 是纯函数，对齐成「已经点赞过了喵~」/「已经点过踩了」。
- **置信**：已核实

##### C11 时长的小时位补零规则不统一，同一视频详情页内就有两种

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/StringUtil.java:131-150` `toTime(int)` —— 小时位补零（`"01:02:03"`）；调用点 `app/src/main/java/com/RobinNotBad/BiliClient/api/VideoInfoApi.java:157` → `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:717`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:4460`、:12711、`app/src/main/java/com/RobinNotBad/BiliClient/api/HistoryApi.java:211`。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/DurationText.kt:114-125` `format(Long)` —— 不补零（`"1:02:03"`）；调用点 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:219`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/PageChooseAdapter.kt:117`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:918`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/subscription/SubscriptionFolderAdapter.kt:66`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:1154` AI 总结时间点用 `app/src/main/java/com/RobinNotBad/BiliClient/util/TimeUtil.kt:84-91` `formatPlayPosition`（同样不补零）。
- **差异**：时长的小时位补零规则不统一，同一视频详情页内就有两种（详情页顶部「01:02:03」vs AI 总结时间点「1:02:03」）。
- **影响**：同一页面内同一时长的两种写法并排出现，用户会误以为是两段不同长度的时间。
- **建议**：**可补充** —— 角标不补零是刻意（`app/src/main/java/com/RobinNotBad/BiliClient/util/DurationText.kt:107-112` KDoc「角标位置太窄」），但详情页顶部与 AI 总结应统一；`app/src/main/java/com/RobinNotBad/BiliClient/api/NoteApi.java:398-405` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerSeekPolicies.kt:134-143` 三份同格式副本可合并。
- **置信**：已核实（抽样复核属实）

##### C12 入口菜单与落地页标题不一致（「关注」→「关注列表」、「收藏」→「收藏」、「订阅」→「我的订阅」）

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/MySpaceMenu.kt:24`「关注」、:26「收藏」、:28「订阅」。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:80` `setPageName(if (mode==0) "关注列表" else "粉丝列表")`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteFolderListActivity.kt:27`「收藏」；`app/src/main/res/values/strings.xml:363` `pagename_subscription`「我的订阅」；该页内其余位置一律叫「收藏夹」（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:52`、:160、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteFolderCreateActivity.kt:34`「创建收藏夹」、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavouriteOpusListActivity.kt:20`「图文收藏夹」、`app/src/main/res/values/strings.xml:2057`「收藏夹为空」）。
- **差异**：入口菜单与落地页标题不一致（「关注」→「关注列表」、「收藏」→「收藏」、「订阅」→「我的订阅」）。
- **影响**：用户从菜单点进去后标题变了，收藏与收藏夹、订阅与我的订阅的差异也无处说明，容易以为进错了页面。
- **建议**：**可补充** —— `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:80` 用「关注」/「粉丝」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteFolderListActivity.kt:27` 统一为「收藏夹」；「我的订阅」保留。
- **置信**：已核实

##### C13 风控提示 6 种，同一个 -403 就有两种写法

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:778` `-403 -> "当前请求触发B站风控"`、:1181 `-352||-412 -> "当前请求触发B站风控"`。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/api/CoinActionError.kt:32`「当前请求触发了 B 站风控，过一会儿再试」；`app/src/main/java/com/RobinNotBad/BiliClient/api/ApiErrorText.kt:49`「搜索被风控，请稍后再试」、:63「上传被风控拦截，过一会儿再试」；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:303`「被B站风控系统拦截了\n（无法解决，详见公告）」；`app/src/main/java/com/RobinNotBad/BiliClient/api/PrivateMsgApi.java:298`「被风控拦了，过一会儿再试（code=-352）」。
- **差异**：风控提示 6 种，同一个 -403 就有两种写法（「当前请求触发B站风控」vs「当前请求触发了 B 站风控，过一会儿再试」）。
- **影响**：同一风控拦截在不同页面说法与语气差异大，且「B站 / B 站」写法不一，用户难以判断是同一类问题。
- **建议**：**可补充** —— 在 `app/src/main/java/com/RobinNotBad/BiliClient/api/ApiErrorText.kt` 加 `riskControl()` 纯函数，6 处收敛；「B站 / B 站」二选一。
- **置信**：已核实

##### C14 危险确认按钮文案不统一（删除 / 清除 / 移除 / 清空 / 移动 / 创建 / 保存 / 应用 / 安装 / 下载）

- **证据**：A 侧（删除族 12 处）：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:450`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/vote/VoteInfoActivity.kt:341`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/PrivateMsgSessionsAdapter.kt:356`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:843`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:617`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:601`、`app/src/main/java/com/RobinNotBad/BiliClient/util/view/QuickPhrasePicker.kt:66`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/DownloadListActivity.kt:578`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/login/AccountSwitchActivity.kt:247`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/HistoryActivity.kt:379`、:453、:426。B 侧：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/WatchLaterActivity.kt:150`「清除」、:229「移除」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchActivity.kt:732`「清空」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:494`「清空」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:512`「移动」；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:469`「创建」；`app/src/main/java/com/RobinNotBad/BiliClient/util/view/QuickPhrasePicker.kt:86`「保存」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:4253`「应用」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/file/FileBrowserActivity.kt:492`「安装」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1015`、:1589「下载」；`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:287`、:330、:550 默认「确定」、:641「取消」、:687「知道了」。
- **差异**：危险确认按钮文案不统一，删除族 12 处之外还出现「清除 / 移除 / 清空 / 移动 / 创建 / 保存 / 应用 / 安装 / 下载」等多种按钮文字。
- **影响**：破坏性确认弹窗的按钮有的写具体动作、有的写「确定」，用户无法从按钮文字判断将要发生什么。
- **建议**：**需拍板** —— 是否要求破坏性确认按钮一律写具体动作名（约定 `docs/agents/dev-conventions.md:87-95` 只规定 danger，没规定按钮文字）。
- **置信**：已核实

##### C15 设置页同一分组内「标题硬编码」与「标题走资源」并存，且 16 个有映射却不走 resolve

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt:1263` `title("缓存选项")`、:1244 `title("下载引擎")`、:1163、:1172、:1300、:1351、:1386、:1439、:1479、:1910、:1921（分组标题硬编码）；:1164、:1166、:1186、:1249、:1267、:1284、:1387、:1443、:1444、:1480、:1489、:1490、:1491、:1912、:1913、:1914、:1915、:1916、:1922、:1923（标题硬编码 + 说明走资源，草稿原漏 :1913、:1914）。B 侧同文件 :911、:919、:951 `title(getString(R.string.island_setting_section_*))`、:1173、:1200、:1246、:1264、:1696、:1699、:1731、:1780、:1874、:1877。映射证据：`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingText.kt` 里这些标题都有资源键（:300→`settingtext_settinggroupactivity_069`、:264→`settingtext_settinggroupactivity_062`、:244→`settingtext_settinggroupactivity_070`、:290→`settingtext_settinggroupactivity_074`、:280→`settingtext_settinggroupactivity_075`、:144→`settingtext_settinggroupactivity_076`、:379→`settingtext_settinggroupactivity_050`、:304→`settingtext_settinggroupactivity_049`、:199→`settingtext_settinggroupactivity_055`、:226→`settingtext_settinggroupactivity_052`、:51→`settingtext_settinggroupactivity_054`、:55→`settingtext_settinggroupactivity_073`、:215→`settingtext_settinggroupactivity_093`、:25→`settingtext_settinggroupactivity_092`），调用点却没走 `SettingText.resolve`。
- **差异**：16 个硬编码标题在 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingText.kt` 里有映射却没走 resolve；:1186「缓存失败提示」与 :1912–:1914「允许Logu.v/d/i」共 4 处没有任何标题资源键。
- **影响**：设置页同一分组里「标题硬编码」与「标题走资源」并存，标题无法随资源统一调整，且 `SettingText` 的映射表对这几项失效。
- **建议**：**可补充** —— 31 处改成 `SettingText.resolve(this, "…")` 或 `getString(R.string.settingtext_*)`（11 个分组标题 + 20 个条目）；:1186 与 :1912–:1914 这 4 处没有任何标题资源键，需先新增资源键。
- **置信**：已核实

##### C16 冒号全角 / 半角混用，同一页面内就有 4 处不一致

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/live/LiveInfoActivity.kt:189`「房间号: $room_id」、:198「分区: 」、:199「关注数: 」（对应 `app/src/main/res/values/strings.xml:2280` `uitext_liveinfoactivity_013`）。B 侧同文件 :190 `UiText.fmt(UiText.of("标签：%1$s"), …)`（全角）；`app/src/main/res/values/strings.xml:2796` `text_activityliveinfo_03`「关注数」（无冒号）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageSettingsActivity.kt:64`「获取设置失败: 」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/QualityChooserActivity.kt:173`「获取音频信息失败：%1$s」；`app/src/main/java/com/RobinNotBad/BiliClient/util/DanmakuFileFetcher.kt:68`「弹幕下载失败：」；`app/src/main/java/com/RobinNotBad/BiliClient/util/UpdateManager.kt:215` vs :239。
- **差异**：冒号全角 / 半角混用，同一页面内就有 4 处不一致。
- **影响**：同一页面内「房间号: 」与「标签：」并存，视觉上像两套文案；跨页面切换时冒号宽度跳变。
- **建议**：**可补充** —— 中文语境统一用全角「：」。
- **置信**：已核实

##### C17 「加载中」6 种写法

- **证据**：A 侧 `app/src/main/res/values/strings.xml:1208` `text_list_loading`「正在加载…」、:1223「订阅状态加载中…」、:351 `pagename_loading`「加载中……」、:2805「加载中」、:2808「加载中...」、:2804「正在加载中...」。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt:847`「加载中…」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicActivity.kt:144`「还在加载中OvO」（`app/src/main/res/values/strings.xml:1965`）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:1293`、:1385「视频信息还在加载中」（`app/src/main/res/values/strings.xml:2123`）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/PrivateMsgActivity.kt:388` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageActivity.kt:465`「加载更多中...」（`app/src/main/res/values/strings.xml:1884`）。
- **差异**：「加载中」有 6 种写法（正在加载… / 加载中…… / 加载中 / 加载中... / 正在加载中... / 还在加载中OvO 等）。
- **影响**：同一加载状态在不同页面文案与省略号写法都不同，用户难以判断是否是同一状态（与 C7 的省略号问题叠加）。
- **建议**：**可补充** —— `app/src/main/res/values/strings.xml:2804`、:2808、:351、`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicActivity.kt:144`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:1293`、:1385 收敛到 `text_list_loading`；「还在加载中OvO」属文风，需拍板。
- **置信**：已核实

##### C18 网络错误文案 6 种

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/JumpToPlayerActivity.kt:150`「网络错误！\n请检查你的网络连接是否正常」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/vote/VoteInfoActivity.kt:130`「网络错误」；`app/src/main/java/com/RobinNotBad/BiliClient/util/UpdateManager.kt:99`「网络错误：…」、:219「网络错误」。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/HotSearchActivity.kt:48`「网络异常，请稍后重试」；`app/src/main/java/com/RobinNotBad/BiliClient/api/NoteApi.java:456`「网络异常，请检查网络后重试」；`app/src/main/java/com/RobinNotBad/BiliClient/util/MySpaceLoadErrorText.kt:69`「网络异常」、:72「请求被拒绝，稍后再试」；`app/src/main/java/com/RobinNotBad/BiliClient/api/TerminalApi.java:804`、:837、:949、:991、:1008「网络连接失败」；`app/src/main/java/com/RobinNotBad/BiliClient/util/NetWorkUtil.java:744` `throw IOException("请求失败")`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/CatchActivity.kt:145`「网络暂时不通，报告已保存到本机\n下次启动会自动重试上传…」。
- **差异**：网络错误文案 6 种（网络错误 / 网络异常 / 网络连接失败 / 请求失败 等）。
- **影响**：同一网络故障在不同页面给出不同措辞与操作建议，用户难以判断是否需要重试或换网络。
- **建议**：**可补充** —— 统一为「网络异常，请检查网络后重试」，`app/src/main/java/com/RobinNotBad/BiliClient/api/ApiErrorText.kt` 加 `networkError()` 纯函数收敛；`app/src/main/java/com/RobinNotBad/BiliClient/activity/CatchActivity.kt:145` 属刻意风格化文案，保留。
- **置信**：已核实

##### C19 文件大小 / 网速的数字与单位间空格不统一

- **证据**：A 侧（无空格）：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:869` `String.format(Locale.CHINA,"%.1f",video.size/1000000f)+"MB"`（除以 1000000 而非 1048576）；`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:4131` `…tcpSpeed/1024f)+"KB/s"`；`app/src/main/res/values/strings.xml:1169`「已下载 %1$dMB」；`app/src/main/java/com/RobinNotBad/BiliClient/ui/appearance/BackgroundImage.kt:146`、:239、`app/src/main/java/com/RobinNotBad/BiliClient/ui/appearance/FontStyle.kt:159`、`app/src/main/java/com/RobinNotBad/BiliClient/api/ImageApi.java:123`、:126、:129、`app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:729`、:732、:735。B 侧（有空格）：`app/src/main/java/com/RobinNotBad/BiliClient/service/DownloadBatchStats.kt:72`、:74；`app/src/main/java/com/RobinNotBad/BiliClient/util/FileBrowserPolicy.kt:136-139`「 KB」/「 MB」/「 GB」；`app/src/main/java/com/RobinNotBad/BiliClient/util/BetaUpdate.kt:142-143`。约定：`docs/copy-inventory/STRINGS-MIGRATION.md:63` 要求「单位写进值里：`已下载 %1$dMB`」（无空格）。
- **差异**：文件大小 / 网速的数字与单位间空格不统一（无空格 vs 带空格），且缓存列表按 1000000 而非 1048576 换算。
- **影响**：同一页面里「12.3MB」与「12.3 MB」并存；缓存列表的体积换算与系统显示的文件大小会有偏差。
- **建议**：**可补充** —— 三处带空格的按约定去掉空格；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:869` 的 `/1000000f` 是否改 `/1048576f` 需拍板。
- **置信**：已核实（抽样复核属实）

##### C20 频率限制提示 5 种

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/api/ReplyApi.java:647` 与 `app/src/main/java/com/RobinNotBad/BiliClient/api/DynamicApi.java:309`「操作过于频繁，请稍后再试」。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/reply/WriteReplyActivity.kt:56` `-509 to "请求过于频繁！"`；`app/src/main/java/com/RobinNotBad/BiliClient/api/ApiErrorText.kt:65`「上传太频繁了，过一会儿再试」；`app/src/main/java/com/RobinNotBad/BiliClient/api/PrivateMsgApi.java:300`「请求太频繁，歇一会儿再试（code=-412）」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditUserInfoActivity.kt:108` `412 -> "修改频率过高，请稍后再试"`。
- **差异**：频率限制提示 5 种，且部分文案把错误码直接写给用户看。
- **影响**：同一 -412 / -509 限流在不同页面说法不一，部分提示里还带「（code=-412）」这类内部信息。
- **建议**：**可补充** —— `app/src/main/java/com/RobinNotBad/BiliClient/api/ApiErrorText.kt` 加 `tooFrequent()` 纯函数，5 处收敛；`app/src/main/java/com/RobinNotBad/BiliClient/api/PrivateMsgApi.java:300` 把 code 从用户可见文案里去掉（同族 :296 也带「（code=-101）」）。
- **置信**：已核实

#### 低危

##### C21 全仓仅 1 处用「您」，其余一律「你」或无人称

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingPlayerChooseActivity.kt:190`「您的安卓版本过低，可能无法使用凉腕播放器，可以使用内置播放器」。B 侧 `app/src/main/res/values/strings.xml:98`「你需要手动…」、:100「以下是你的登录信息」等。
- **差异**：全仓仅 1 处用「您」，其余一律「你」或无人称。
- **影响**：这一处提示的人称与全应用不一致，读起来像另一处来源的文案。
- **建议**：**可补充** —— 改成「你的安卓版本过低…」。
- **置信**：已核实

##### C22 复制 URL 的动作两处叫法不同：「复制链接」vs「复制地址」

- **证据**：A 侧 `app/src/main/res/values/strings.xml:3960` `share_copy_link`「复制链接」。B 侧 `app/src/main/res/values/strings.xml:32` `about_repo_tip`「点击链接用浏览器打开，长按可复制**地址**」。
- **差异**：复制 URL 的动作两处叫法不同（「复制链接」vs「复制地址」）。
- **影响**：同一动作在分享面板与关于页说法不同，用户可能以为「复制地址」是另一个功能。
- **建议**：**可补充** —— `app/src/main/res/values/strings.xml:32` 改为「长按可复制链接」。
- **置信**：已核实

##### C23 投币成功提示一个带「！」一个不带

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:129`「投币成功！」。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:481`「投币成功」。
- **差异**：投币成功提示一个带「！」一个不带。
- **影响**：同一成功反馈在专栏与视频详情页标点不一致，视觉上像两种提示级别。
- **建议**：**可补充** —— 去掉 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:129` 的「！」。
- **置信**：已核实

##### C24 「获取 X 失败」两种语序 + 标点不统一

- **证据**：A 侧（获取X失败）：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoActivity.kt:141`「获取信息失败！\n可能是视频不存在？」；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoQuickCache.kt:63`、:90、:121、:138、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:1086`、:1154「获取视频信息失败」；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/ArticleCardAdapter.kt:118`、:121；`app/src/main/java/com/RobinNotBad/BiliClient/api/BangumiApi.java:429`；`app/src/main/java/com/RobinNotBad/BiliClient/api/NoteApi.java:425`、:455、:459、:462、:465；`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:12334`；`app/src/main/java/com/RobinNotBad/BiliClient/util/VideoPreloadManager.kt:72`；`app/src/main/java/com/RobinNotBad/BiliClient/api/CreativeCenterApi.java:38`「获取失败」。B 侧（X获取失败）：`app/src/main/java/com/RobinNotBad/BiliClient/activity/vote/VoteInfoActivity.kt:119`「投票信息获取失败」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/QualityChooserActivity.kt:138`「清晰度列表获取失败！」、:173；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoCardHolder.kt:281` 与 `app/src/main/java/com/RobinNotBad/BiliClient/util/DeepLinkDispatcher.kt:129`「番剧信息获取失败」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/local/LocalListActivity.kt:1548`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/message/MessageSettingsActivity.kt:64`；`app/src/main/java/com/RobinNotBad/BiliClient/api/FavoriteApi.java:207`「获取收藏夹信息失败 code=」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteFolderListActivity.kt:55`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/TestActivity.kt:91`「请求失败！」。
- **差异**：「获取 X 失败」与「X 获取失败」两种语序并存，句末感叹号也不统一。
- **影响**：同一类失败提示语序与标点不统一，部分提示还把 code 写进用户可见文案。
- **建议**：**可补充** —— 统一为「获取X失败」，去掉句末感叹号；`app/src/main/java/com/RobinNotBad/BiliClient/api/FavoriteApi.java:207` 的 code 改走日志。
- **置信**：已核实

##### C25 播放量后缀「人观看」与「观看」两种

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/live/LiveInfoActivity.kt:186` `StringUtil.toWan(room!!.online.toLong()) + UiText.of("人观看")`。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/api/WatchLaterApi.java:69` `StringUtil.toWan(view) + "观看"`；番剧详情用「播放：/收藏：/追番：」+ 数字（`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/BangumiInfoFragment.kt:315`、:319、:323）第三种。
- **差异**：播放量后缀「人观看」与「观看」两种，番剧详情又是第三种（「播放：/收藏：/追番：」+ 数字）。
- **影响**：同一数字在不同页面单位不同，用户可能把「观看」误读为次数而非人数。
- **建议**：**可补充** —— `app/src/main/java/com/RobinNotBad/BiliClient/api/WatchLaterApi.java:69` 补「人」；是否与番剧页统一需拍板。
- **置信**：已核实

##### C26 成功提示三句式（删除成功~ / 删除成功 / 已删除 / 已删除 N 条）

- **证据**：A 侧 `app/src/main/res/values/strings.xml:1925` `uitext_dynamicholder_009`「删除成功~」（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:875`）；:2021 `uitext_searchactivity_004`「删除成功」。B 侧 `app/src/main/res/values/strings.xml:4152`「已删除」、:1408「已删除账号」、:4233「已删除屏蔽词」、:3135「已删除 %1$d 条」、:2081「分组已删除」、:2105「已移除」；另「操作成功喵~」（`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:299`）、「转发成功~」（`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/send/SendDynamicActivity.kt:604`）。
- **差异**：成功提示三句式（删除成功~ / 删除成功 / 已删除 / 已删除 N 条）并存，另有「操作成功喵~」「转发成功~」。
- **影响**：同一删除动作在不同页面给出不同成功反馈，用户难以确认是否真的删掉了。
- **建议**：**需拍板** —— `docs/copy-inventory/DUPLICATES.md` DUP-16 写「统一它们等于改文风，先定基调再动手」。
- **置信**：已核实

##### C27 同一个 -403「权限不足」差一个感叹号

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:882` `-403 -> UiText.of("权限不足！")`（:881 `-404 -> "没有这条评论！"`）。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/EditUserInfoActivity.kt:111`「权限不足」；`app/src/main/java/com/RobinNotBad/BiliClient/api/ReplyApi.java:653`「没有这条评论」；`app/src/main/java/com/RobinNotBad/BiliClient/api/DynamicApi.java:305`「没有权限编辑这条动态」。
- **差异**：同一个 -403「权限不足」差一个感叹号，「没有这条评论」也差一个。
- **影响**：同类权限错误在不同页面语气强度不一致，用户可能误判严重程度。
- **建议**：**可补充** —— 去掉 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/ReplyAdapter.kt:881`、:882 的感叹号。
- **置信**：已核实

##### C28 「取关」只在 1 处出现，关注按钮没有「取消关注」文案

- **证据**：A 侧 `app/src/main/res/values/strings.xml:3129` `uitext_followusersactivity_021`「确定删除「%1$s」吗？\n分组里的关注不会取关，只是回到默认分组。」（`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowUsersActivity.kt:600`）。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:169` `followBtn.text = if (followed) "已关注" else "关注"`；`app/src/main/res/values/strings.xml:2177`「+ 关注」、:2178「已关注」、:2513「已关注」。
- **差异**：「取关」只在 1 处出现，关注按钮没有「取消关注」文案。
- **影响**：删除分组关注时的说明用了全应用唯一的「取关」，与按钮上的「已关注」对不上，用户可能不明白分组删除后关注还在不在。
- **建议**：**可补充** —— `app/src/main/res/values/strings.xml:3129` 的「取关」改成「取消关注」。
- **置信**：已核实

##### C29 UiText 映射表与 strings.xml 有 2 处真漂移（改了资源没改字面量）

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/util/UiText.kt:168` `"请切换为TextureView才能支持软件旋屏！"`；:72 `"此设备打不开系统的「所有文件访问」设置页，请手动到 设置 → 应用 → 权限 里授予本应用存储权限"`。B 侧 `app/src/main/res/values/strings.xml:1999` 值=「请切换为**纹理视图**才能支持软件旋屏！」；:1901 值=「此设备打不开系统的设置页。看本机视频不用这个权限：回到缓存页，点底栏的「本机」；要把整个存储都浏览一遍，才需要到系统设置里给本应用开「所有文件访问」」。
- **差异**：UiText 映射表与 strings.xml 有 2 处真漂移（改了资源没改字面量）。
- **影响**：UiText.of 未命中时会原样返回字面量，一旦资源被删或键改名就会回落到旧文案。
- **建议**：**可补充** —— 两处字面量同步成 strings.xml 的当前值。
- **置信**：已核实（957 对映射全量比对；另 142 条「差异」为转义与键名前缀造成的假阳性；真正缺失 0 条）

##### C30 资源重复定义：同一句话两个键

- **证据**：A 侧 `app/src/main/res/values/strings.xml:354` `pagename_localfolder`=「文件夹」；:1309 `msg_cache_delete_success`=「已清除此视频的缓存文件夹」。B 侧 `app/src/main/res/values/strings.xml:3875` `pagename_localfolderlist`=「文件夹」；:2127 `uitext_videoinfofragment_006` 同值。约定：`docs/copy-inventory/STRINGS-MIGRATION.md` §1「一个键=一句话，同一句两处用同一个键」（`docs/copy-inventory/DUPLICATES.md` §三.2 只记了 3 组，未覆盖这两组）。
- **差异**：同一句话有两个资源键（`pagename_localfolder` 与 `pagename_localfolderlist` 同为「文件夹」；`msg_cache_delete_success` 与 `uitext_videoinfofragment_006` 同值）。
- **影响**：改文案时容易只改一个键，导致同一句话在两处显示不同内容；DUPLICATES 台账也没覆盖这两组。
- **建议**：**可补充** —— 各删一个键、统一引用另一个；改前 grep 确认调用点。
- **置信**：已核实

#### 已核实一致

- 复制结果提示统一「X已复制」：`app/src/main/java/com/RobinNotBad/BiliClient/activity/CopyTextActivity.kt:101`、:111、`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:735`、:872、`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/favorite/FavoriteVideoListActivity.kt:917`、:981、`app/src/main/res/values/strings.xml:25`、:3967、:3917、:1397。
- 弹窗「知道了」统一：`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:687` 默认值，仅 2 个 alert 调用点且都不传 buttonText。
- 「取消」统一：`app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:288`、:331、:551、:641 默认 + `app/src/main/res/values/strings.xml:1170` `btn_cancel`；仅 2 处硬编码（`app/src/main/java/com/RobinNotBad/BiliClient/activity/feedback/FeedbackDetailActivity.kt:246`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:6650`）。
- 「暂不支持 X」句式统一 4 处：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/message/PrivateMsgAdapter.kt:258`、`app/src/main/java/com/RobinNotBad/BiliClient/util/DeepLinkDispatcher.kt:88`、`app/src/main/java/com/RobinNotBad/BiliClient/activity/dynamic/send/SendDynamicActivity.kt:281`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/VideoQuickCache.kt:41`。
- 「没有更多了」统一走 `app/src/main/java/com/RobinNotBad/BiliClient/util/view/LoadMoreTipController.kt`（`docs/copy-inventory/DUPLICATES.md` DUP-13）；仅私信 / 会话页各带主语。
- 关注按钮统一「关注 / 已关注」（`app/src/main/res/values/strings.xml:2177`、:2178、:2513、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:169`）；订阅按钮统一「订阅 / 已订阅」（`app/src/main/res/values/strings.xml:1224`、:1225）。
- 番剧（栏目）/ 剧集（单集）/ 电影 术语区分一致：`app/src/main/res/values/strings.xml:3750`、:3751、:2112、:2400、:1244、:2122。
- 布局 XML 无中文硬编码：868 处 `android:text|hint|contentDescription` 中 88 处非资源引用全是占位符或符号。
- 投币弹窗两处文案逐字一致：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:91-103` 与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:433-445`。
- UiText 映射表 957 对与 strings.xml 全量比对：真正缺失 0 条、真漂移仅 2 条（C29）。
- 「追番列表」入口与落地页标题一致：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/MySpaceMenu.kt:29` → `app/src/main/java/com/RobinNotBad/BiliClient/activity/user/FollowingBangumisActivity.kt:22`。

#### 刻意差异

- 卡片 / 列表角标时长不补零而详情页与播放器补零：`app/src/main/java/com/RobinNotBad/BiliClient/util/DurationText.kt:107-112` KDoc「角标位置太窄」——刻意。
- 各接口类各自保留 `xxxErrorMsg(code)`：`docs/copy-inventory/DUPLICATES.md` §四「刻意允许的重复」，理由是错误码语义不同。
- RefreshMainActivity 与 RefreshListFragment 各一份「正在加载…／没有更多了」：两基类无继承关系，被迫重复。
- 「啥都木有~」在布局里做兜底另存一份：`docs/copy-inventory/DUPLICATES.md` §四。
- 崩溃页 `app/src/main/java/com/RobinNotBad/BiliClient/activity/CatchActivity.kt` 的长句文案：`docs/copy-inventory/DUPLICATES.md` §四注「刻意的风格化文案」——不建议统一。
- 带颜文字 / 语气词的提示（`err_network` 的 (＃°Д°)、「操作成功喵~」、「已经到底啦OwO」）：`docs/copy-inventory/DUPLICATES.md` DUP-10 / DUP-16 注「是本项目风格的一部分」——需拍板而非 bug。
- 不进 strings.xml 的几类：SettingsIndex 的 name、MenuConfig 菜单 key、SP 键 / DB 列名 / 接口参数、日志与异常文本、tools:text、设计占位符——`docs/copy-inventory/STRINGS-MIGRATION.md` §4。
- 「关注」（UP 主）与「订阅」（合集 / 收藏夹）语义不同：`app/src/main/res/values/strings.xml:2177-2178` vs :1224-1227——刻意且正确。
- 「投币」与「充电」是不同功能：`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/info/VideoInfoFragment.kt:1202`「充电专属」、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.kt:529`「充电公示（本月%1$s人）」。
- 单位写进值里且不带空格：`docs/copy-inventory/STRINGS-MIGRATION.md:63` 明确规范——因此 C19 里「带空格」的三处才是偏离项。
- 省略号用 U+2026 单字符是明文约定（`docs/copy-inventory/STRINGS-MIGRATION.md:174`）——因此 C7 里的 `...` 与 `……` 属违规。
- `docs/review/fix-progress.md` 里 grep「文案|术语|语气词|统一叫法」261 命中全是各轮改动的「文案：」小节，**没有任何「统一术语 / 语气词 / 标点」的拍板记录**。

### 3.10 视觉系统（V）

#### 高危

##### V1 设置行族标题/描述字号一半写死一半走主题属性（同一列表内）

- **证据**：A 侧 `app/src/main/res/layout/cell_setting_choose.xml:21`（14sp 写死）、:51（12sp 写死）；`app/src/main/res/layout/cell_setting_list_choose.xml:21`、:31、:40 同。B 侧 `app/src/main/res/layout/cell_setting_nav.xml:41`（`?attr/reBiliTextSizeCardTitle`）、:46（`?attr/reBiliTextSizeCardCaption`）。
- **差异**：`app/src/main/java/com/RobinNotBad/BiliClient/adapter/settings/SettingsAdapter.kt:149-188` 同一个 RecyclerView 里混用；nav 标题在三套风格下为 M3 13sp / 能量 12sp / 经典 11sp（`app/src/main/res/values/themes_base.xml:42`、`app/src/main/res/values/themes_ui_style_energy.xml:57`、`app/src/main/res/values/themes_ui_style.xml:107`），其余恒 14sp；描述 11sp vs 12sp；≥300dp 宽屏 token 放大、写死的不放大。
- **影响**：经典风格下「导航行」标题比「单选行」小 3sp，同屏两种层级；宽屏更明显。
- **建议**：**可补充** —— 统一到 `?attr/reBiliTextSizeCardTitle` / `CardCaption`。
- **置信**：已核实（主审已复核）

#### 中危

##### V2 9 处卡片圆角写死 8/10/12dp，与全工程 `@dimen/card_round`=6dp 不一致

- **证据**：A 侧 `app/src/main/res/layout/cell_account_audit.xml:8`、`app/src/main/res/layout/cell_follow_group.xml:11`、`app/src/main/res/layout/cell_log.xml:8`、`app/src/main/res/layout/cell_login_record.xml:8`（8dp）；`app/src/main/res/layout/activity_feedback_detail.xml:90`、`app/src/main/res/layout/activity_feedback_stats.xml:80`、`app/src/main/res/layout/activity_watch_report.xml:93`、`app/src/main/res/layout/activity_watch_time.xml:95`（10dp）；`app/src/main/res/layout/item_account.xml:7`（12dp）。B 侧 `app/src/main/res/values/styles.xml:22`（CardStyle `cardCornerRadius=@dimen/card_round`；草稿写 :23，:23 实为 `cardElevation`）、`app/src/main/res/values/dimens.xml`（`card_round`=6dp）。
- **差异**：9 处卡片圆角写死 8/10/12dp，与全工程 `@dimen/card_round`=6dp 不一致；另有 `app/src/main/res/layout/cell_note_summary.xml:12` 与 `app/src/main/res/layout/cell_note_tag.xml:11` 写死 `cardCornerRadius="6dp"`（合计 11 处写死 dp 的 cardCornerRadius，但这两处正好等于默认值）；默认「方角」档下这些卡片比同屏其它卡片圆；切「圆角」档时 `app/src/main/java/com/RobinNotBad/BiliClient/ui/appearance/AppearanceApplier.kt:124-133` 把它们统一改成 `card_round_large`，XML 值失效（`docs/review/fix-progress.md:3389` 已记为已知约束）。
- **影响**：默认「方角」档下同屏卡片圆角不一致（6dp / 8dp / 10dp / 12dp 四种）；切「圆角」档时这些写死值被代码统一覆盖，XML 里的数值失去意义。
- **建议**：**可补充** —— 改 `@dimen/card_round`（要 12dp 的用 `card_round_large`），两档都跟随。
- **置信**：已核实

##### V3 消息族三种条目结构：通栏行+分割线 / 12dp 圆角卡 / 无容器气泡

- **证据**：A 侧 `app/src/main/res/layout/cell_message.xml:1-45`（LinearLayout 无卡片、avatar_list 32dp、底部 1dp `@color/list_divider`）。B 侧 `app/src/main/res/layout/cell_private_session.xml:14`（FrameLayout + `@drawable/bg_card_rounded`，radius 12dp 写死）、:31 头像 40dp、无分割线；`app/src/main/res/layout/cell_private_msg.xml:1-84`（无卡片无分割线）。
- **差异**：消息族三种条目结构（通栏行 + 分割线 / 12dp 圆角卡 / 无容器气泡）。
- **影响**：消息中心三种观感；12dp 与其它卡片 6dp 并存。
- **建议**：**需拍板** —— 会话卡跟 `cell_user_list` 的单层 FrameLayout 是刻意（`docs/review/fix-progress.md:5009`、:5241），要不要统一方向需定。
- **置信**：已核实

##### V4（已并入 R14）

- 本条与「内容卡片与互动入口」专题的 R14 是同一件事，完整内容见 3.6 节的 R14。

##### V5 文件夹条目四种结构与字号

- **证据**：A 侧 `app/src/main/res/layout/cell_favorite_folder_list.xml:1-91` 与 `app/src/main/res/layout/cell_local_folder_list.xml:1-92`（逐字同构：16:9 封面 + text_title `@dimen/text_body` + text_itemcount `@dimen/text_caption` + icon_count）。B 侧 `app/src/main/res/layout/cell_video_folder.xml:16-17`（padding 14/12dp 写死）、:37（14sp 写死 bold）、:46（12sp 写死）、:49（箭头 24dp 写死），无封面无 icon_count；`app/src/main/res/layout/cell_subscription_folder.xml:39-88`（多三行副信息、无 icon_count）；`app/src/main/res/layout/cell_folder_choose.xml:7-8`（marginVertical 写死 2dp + `?attr/choiceCardColor`）。
- **差异**：文件夹条目四种结构与字号（16:9 封面 + icon_count / 无封面无 icon_count / 多三行副信息 / 仅 marginVertical + 主题色）。
- **影响**：四种文件夹条目在同一应用里观感差异大，字号有的写死有的走 token，切换风格或宽屏时不跟随。
- **建议**：**可补充** —— `cell_video_folder` 字号改 `@dimen/text_subtitle` / `text_caption`、箭头改 `@dimen/icon_lg`；结构是否统一需拍板。
- **置信**：已核实

##### V6 分组标题四种实现（内边距 / 颜色 / 容器都不同）

- **证据**：A 侧 `app/src/main/res/layout/cell_section_header.xml:2-28`（paddingHorizontal 20dp 写死、13sp bold、alpha 0.7）。B 侧 `app/src/main/res/layout/item_menu_setting_header.xml:2-12`（`@dimen/activity_padding_horizontal`、13sp bold、`?android:attr/textColorSecondary`）；`app/src/main/res/layout/cell_group_header.xml:2-76`（MaterialCardView + CardTitle + 副标题 + 箭头）；`app/src/main/res/layout/cell_setting_title.xml:8-21`（`?attr/colorPrimary` + `@dimen/text_subtitle` bold）。
- **差异**：分组标题四种实现，内边距、颜色、容器都不同。
- **影响**：同一层级的分组标题在不同页面左缘与颜色不一致，用户难以建立稳定的层级预期。
- **建议**：**可补充** —— 颜色二选一统一、内边距统一走 token。
- **置信**：已核实

##### V7 顶栏右侧动作三种形态：文字 12sp / 文字 token 11sp / 18dp 图标

- **证据**：A 侧 `app/src/main/res/layout/activity_simple_refresh.xml:58-72` btn_share（TextView、textSize 写死 12sp）、:34-51 btn_sub（`@dimen/action_bar_text` 11sp，宽屏 13sp）。B 侧 `app/src/main/res/layout/activity_live_info.xml:39-52` 与 `app/src/main/res/layout/activity_opus_info.xml:45-58` btn_share（ImageView + `app:srcCompat` icon_share，18dp + padding 3dp）；`app/src/main/res/layout/activity_setting_player_ui.xml:32-44` btnFull（TextView 12sp 写死）。
- **差异**：顶栏右侧动作三种形态（文字 12sp / 文字 token 11sp / 18dp 图标）。
- **影响**：同一位置的顶栏动作在相邻页面有时是文字有时是图标，字号也不统一，切换页面时位置与可点区域变化。
- **建议**：**需拍板** —— 顶栏动作统一图标还是文字；文字则统一 `@dimen/action_bar_text`。
- **置信**：已核实

##### V8 圆屏留白：7 个非弹窗 BaseActivity 子类页面布局没有 `@id/pageName`（CatchActivity / DownloadActivity / BrowserLoginActivity / CaptchaWebViewActivity / JumpToPlayerActivity / TutorialPagerActivity / QRLoginHelpActivity），另有 4 个弹窗型同样没有，setRound() 整段跳过

- **证据**：A 侧 `app/src/main/res/layout/activity_qr_login_help.xml:1-46`（QRLoginHelpActivity : BaseActivity，标题 17sp；`paddingHorizontal` 走 `@dimen/activity_padding_horizontal`（:17），正文 `layout_margin` 写死 6dp（:32））、`app/src/main/res/layout/activity_catch.xml:1-178`（CatchActivity : BaseActivity，marginHorizontal 写死 4dp、标题 18sp）、`app/src/main/res/layout/activity_tutorial_pager.xml:13-24`（TutorialPagerActivity : BaseActivity，标题 17sp 贴左缘）。扫描结果：全仓 79 个直接继承 BaseActivity 的类里，`setContentView` 的布局没有 `@id/pageName` 的有 10 个 —— CatchActivity → `app/src/main/res/layout/activity_catch.xml`、DownloadActivity → `app/src/main/res/layout/activity_download.xml`、BrowserLoginActivity 与 CaptchaWebViewActivity → `app/src/main/res/layout/activity_captcha_webview.xml`、JumpToPlayerActivity → `app/src/main/res/layout/activity_player_jump.xml`、TutorialPagerActivity → `app/src/main/res/layout/activity_tutorial_pager.xml`，加 4 个弹窗型 `app/src/main/res/layout/activity_dialog.xml`、`app/src/main/res/layout/activity_confirm_dialog.xml`、`app/src/main/res/layout/activity_input_dialog.xml`、`app/src/main/res/layout/activity_list_dialog.xml`；另有 QRLoginHelpActivity 走 `asyncInflate(R.layout.activity_qr_login_help)`。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:443-489`（:444 pageName 为 null 时整段跳过）；`app/src/main/res/layout` 共 193 份，带 `@+id/pageName` 的正好 56 份，这些页面圆屏有 18% 横向留白（:451-453）。
- **差异**：圆屏留白靠 BaseActivity 的 `setRound()` 读 `@id/pageName` 实现；这 7 个非弹窗页面（6 份布局）没有该 id，整段跳过，另有 4 个弹窗型同样没有。
- **影响**：圆屏下这 7 个非弹窗页面与 4 个弹窗型的标题与正文左缘贴屏边（其余 56 份带 pageName 的页面有 18% 横向留白），顶部文字可能被圆盘切角（是否真被切需圆屏实测）。
- **建议**：**可补充** —— 补标准顶栏，或给「无 pageName」加兜底留白（后者会影响所有无顶栏页，需拍板）。
- **置信**：已核实（机制与布局）；「被切角」为推测

##### V9（已并入 T8）

- 本条与「顶栏与导航」专题的 T8 是同一件事，完整内容见 3.8 节的 T8。

##### V10 压在图片上的半透明底写死 #64555555（4 处），同族用 `@color/overlay_fill_weak`

- **证据**：A 侧 `app/src/main/res/layout/cell_article_head.xml:73`、`app/src/main/res/layout/cell_article_image.xml:22`、`app/src/main/res/layout/cell_dynamic_image.xml:20`、`app/src/main/res/layout/cell_reply_list.xml:148`（`background="#64555555"`）。B 侧 `app/src/main/res/layout/cell_article_code.xml:8`、`app/src/main/res/layout/cell_dynamic_vote.xml:8`、`app/src/main/res/layout/activity_vote_info.xml:60`（`@color/overlay_fill_weak`；`app/src/main/res/values/colors_mode.xml:10` #1AFFFFFF、`app/src/main/res/values-notnight/colors_light.xml:114` #0A000000）。
- **差异**：压在图片上的半透明底有 4 处写死 `#64555555`，同族另 3 处走 `@color/overlay_fill_weak`。
- **影响**：暗色下这四处底明显比同族重；亮色下变成灰斑且不随主题变化。
- **建议**：**可补充** —— 换 `@color/overlay_fill_weak`（确需更重就新增语义色并给亮色值）。
- **置信**：已核实

##### V12 缓存页「清晰度」行硬编码 › 引导符，代码从不赋值

- **证据**：A 侧 `app/src/main/res/layout/item_bangumi_cache_quality.xml:39`（`android:text="›"`）；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/BangumiCacheAdapter.kt:169-179` 与 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/MultiPageCacheAdapter.kt:124-134` 的 QualityHolder 只 setTextColor。B 侧 `app/src/main/res/layout/cell_bangumi_cache_season.xml:31` 的 ▸ 由 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/BangumiCacheAdapter.kt:190` 赋 `"▾"` / `"▸"`；`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/MultiPageCacheAdapter.kt:150` 对不可展开行直接 GONE。
- **差异**：`app/src/main/res/layout/item_bangumi_cache_quality.xml:39` 的 › 写死在布局里、代码从不赋值，而同族的 ▸ 由代码按展开状态赋值。
- **影响**：缓存页「清晰度」行始终显示一个 › 字符，而 `app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt:63`、:84 与 `app/src/main/java/com/RobinNotBad/BiliClient/util/view/SelectionStyle.kt:16` 的注释已写明 26.11.25 起不再用 ▸/› 引导符（部分手表字体无字形），用户可能看到空白或缺字。
- **建议**：**可补充** —— 换矢量箭头（`app:srcCompat`）或 `@string` + 代码赋值。
- **置信**：已核实

##### V13 剧集条目第三种尺寸策略：固定 128dp 宽 + 非对称外边距

- **证据**：A 侧 `app/src/main/res/layout/cell_episode_card.xml:11`（layout_width 128dp 写死）、:12-13（marginStart 3dp / marginEnd 7dp）。B 侧 `app/src/main/res/layout/cell_episode.xml`（wrap_content + padding 6dp）、`app/src/main/res/layout/cell_item_vertical.xml`（match_parent + inset 6dp）；三者分别由 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/EpisodeCardAdapter.kt:50`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/MediaEpisodeAdapter.kt:49`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/QualitySelectorAdapter.kt:73` / `app/src/main/java/com/RobinNotBad/BiliClient/adapter/ViewPointAdapter.kt:70` 使用。
- **差异**：剧集条目第三种尺寸策略（固定 128dp 宽 + 非对称外边距 3dp / 7dp），与前两种（wrap_content + padding、match_parent + inset）并存。
- **影响**：三种剧集条目在同一应用里宽度与外边距规则不同，横滑列表与竖排列表的卡宽无法互相参照。
- **建议**：**需拍板** —— 横排卡片 128dp 是否刻意（若为横滑列表固定卡宽，建议注释写明）。
- **置信**：已核实（数值）；意图为推测

#### 低危

##### V11 剧集按钮两种内缩方式（inset vs padding），同一适配器同时用

- **证据**：A 侧 `app/src/main/res/layout/cell_episode.xml:1-22`（paddingTop/Bottom 6dp、width wrap_content）。B 侧 `app/src/main/res/layout/cell_item_vertical.xml:1-20`（insetTop/Bottom 6dp、width match_parent）；两者都由 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/MediaEpisodeAdapter.kt:49` 选择，而 `useVerticalLayout` 默认 false（:32）、构造参数在 :17-18，全仓无调用方传 true，故 `app/src/main/res/layout/cell_item_vertical.xml` 当前从不 inflate。
- **差异**：ButtonStyleBase（`app/src/main/res/values/styles.xml:43-61`）本身 insetTop/Bottom=2dp，两者实际高度与文字位置不同。
- **影响**：当前无可见差异（竖排布局未被使用），一旦有人传 true 就会出现两种高度。
- **建议**：**可补充** —— 统一 insetTop/Bottom，或注释写明为何不同。
- **置信**：已核实（主审已复核）

##### V14 操作条第 4 个 token 只在一级页用，二级页三个操作条都没用

- **证据**：A 侧 `app/src/main/res/layout/activity_simple_main_refresh.xml:135-145`（btnMultiSelectAll `paddingHorizontal=@dimen/action_bar_item_padding_h`），四个 token 齐。B 侧 `app/src/main/res/layout/activity_simple_refresh.xml:267-314`（manageToggle / manageSelectAll / manageDelete）与 :330-340（groupCreate）只用 minHeight / paddingVertical / textSize，子项 weight=1 均分。
- **差异**：操作条第 4 个 token（`action_bar_item_padding_h`）只在一级页用，二级页三个操作条都没用。
- **影响**：二级页操作条只能等宽均分，带图标或长文字的操作被压缩，一级页与二级页的同一操作条形态不一致。
- **建议**：**可补充** —— 约定里补一句「等宽均分不用 `action_bar_item_padding_h`」，或给非等宽项补上。
- **置信**：已核实

##### V15 列表项纵向间距 7 处写死 1/3/4dp，其余走 `@dimen/list_margin_vertical`

- **证据**：A 侧 `app/src/main/res/layout/cell_account_audit.xml`、`app/src/main/res/layout/cell_log.xml`、`app/src/main/res/layout/cell_login_record.xml`、`app/src/main/res/layout/cell_timeline_day.xml`、`app/src/main/res/layout/cell_timeline_episode.xml`（4dp）；`app/src/main/res/layout/cell_article_code.xml`（3dp）；`app/src/main/res/layout/cell_bangumi_cache_episode.xml`（1dp）。B 侧 `app/src/main/res/layout/cell_video_list.xml:8`、`app/src/main/res/layout/cell_favorite_folder_list.xml`、`app/src/main/res/layout/cell_local_folder_list.xml` 等多数用 `@dimen/list_margin_vertical`（2dp，宽屏 3dp）。
- **差异**：列表项纵向间距 7 处写死 1/3/4dp，其余走 `@dimen/list_margin_vertical`（2dp，宽屏 3dp）。
- **影响**：写死的间距不随宽屏 token 放大，宽屏下这些列表的条目间距比同屏其它列表更紧。
- **建议**：**可补充** —— 统一 token（1dp 的缓存集条目若为刻意压缩请注释）。
- **置信**：已核实（数值）；1dp 是否刻意为推测

##### V16 card_padding_horizontal 定义了却 0 处引用，两处写死 12dp 正好等于它

- **证据**：A 侧 `app/src/main/res/values/dimens.xml:54`（12dp）、`app/src/main/res/values-w300dp/dimens.xml:12`（16dp），全工程 0 处引用。B 侧 `app/src/main/res/layout/cell_video_folder.xml:16-17`、`app/src/main/res/layout/cell_video_local.xml:26-27`（paddingHorizontal 写死 12dp）。
- **差异**：`card_padding_horizontal` 定义了却 0 处引用，两处写死 12dp 正好等于它。
- **影响**：这两处 padding 不随宽屏 token（16dp）变化，宽屏下与同族卡片的内边距不一致；没人用的 token 也容易被误改。
- **建议**：**可补充** —— 改用 token（或删掉没人用的 token）。
- **置信**：已核实

##### V17 亮色双轨：Theme.BiliClient.Light 是死主题，带着 4 个死样式

- **证据**：A 侧 `app/src/main/res/values/themes.xml:83-117` Theme.BiliClient.Light（全仓 0 处引用）。B 侧 `app/src/main/res/values/styles.xml:30` CardStyleLight、:67 ButtonStyleLight、:76 EditTextStyleLight、:108 TextViewStyleLight 只被它引用；只有 SwitchCompatStyleLight（:90）还被 `app/src/main/res/values/themes_ui_style.xml:116` 引用；活的亮色路是 `values-notnight`。
- **差异**：`Theme.BiliClient.Light` 是死主题（全仓 0 处引用），并带着 4 个只被它引用的死样式。
- **影响**：现在无可见影响，但这套死主题与死样式会让后续改主题的人误以为亮色走这条路，改错地方。
- **建议**：**不建议** —— 删死主题属结构改动，需拍板；至少在 `Theme.BiliClient.Light` 上加注释。
- **置信**：已核实（0 引用）

##### V18 TextClock 基类是原生 TextView，与「半自定义控件必须 AppCompat」不符

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/ui/widget/TextClock.kt:19`（`class TextClock : TextView`），布局用 56 处。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/ui/widget/MarqueeTextView.kt:15-19` extends AppCompatTextView、`app/src/main/java/com/RobinNotBad/BiliClient/ui/widget/HighEnergyProgressBar.kt:20-24` extends AppCompatSeekBar。
- **差异**：`TextClock` 基类是原生 `TextView`，与同目录另外两个半自定义控件（AppCompatTextView / AppCompatSeekBar）不一致。
- **影响**：现在无可见问题，但一旦有人给它加 Compat 属性就会静默失效。
- **建议**：**可补充** —— 改 AppCompatTextView（56 处布局无 Compat 属性，风险低）。
- **置信**：已核实

##### V19 零散硬编码色值：验证码页整页浅色、下载页进度条、#0000 透明

- **证据**：A 侧 `app/src/main/res/layout/activity_captcha_webview.xml:8` #f5f5f5、:15 #ffffff、:37 #666666；`app/src/main/res/layout/activity_download.xml:20` #648799cB；`app/src/main/res/layout/activity_search.xml:177` #6000；`app/src/main/res/layout/activity_tutorial_manager.xml:105` #e74c3c、:123 #e67e22；`app/src/main/res/layout/activity_player.xml:343` #FFFFB4C8；`app/src/main/res/layout/cell_article_end.xml:122`、:146、:171 与 `app/src/main/res/layout/fragment_video_info.xml:294`、:319、:345 background #0000。B 侧同族 `app/src/main/res/layout/activity_simple_refresh.xml:88` 用 `?attr/colorSurfaceContainer`。
- **差异**：零散硬编码色值（验证码页整页浅色、下载页进度条、#0000 透明、播放器一处粉色等），同族页面走主题属性。
- **影响**：这些色值不随暗亮模式与风格切换变化，亮色模式下可能与同族页面明显不同。
- **建议**：**需拍板** —— 验证码页浅色底是否刻意（网页本身浅色）；其余可补充（#0000 应为 `@android:color/transparent`）。
- **置信**：已核实

##### V20 时长角标文字写死 `@android:color/white`，没走 `@color/overlay_text`

- **证据**：A 侧 `app/src/main/res/layout/cell_video_list.xml:69`、`app/src/main/res/layout/cell_video_big.xml:49`、`app/src/main/res/layout/cell_video_local.xml:60`、`app/src/main/res/layout/cell_dynamic_video.xml:67`。B 侧 `app/src/main/res/values/colors_mode.xml:29` overlay_text=#FFFFFF；`app/src/main/res/drawable/arrow_back_overlay.xml:8` 等 4 个 overlay 图标与 `app/src/main/res/layout/activity_image_viewer.xml:81` 走 token。
- **差异**：时长角标文字写死 `@android:color/white`，没走 `@color/overlay_text`。
- **影响**：角标颜色不随 overlay 语义色统一调整，若将来 `overlay_text` 随主题变化，这四处不会跟随。
- **建议**：**可补充** —— 换 `@color/overlay_text`。
- **置信**：已核实

##### V21（已并入 R18）

- 本条与「内容卡片与互动入口」专题的 R18 是同一件事，完整内容见 3.6 节的 R18。

##### V22 小卡标题固定 11sp、大卡标题跟随风格，切换风格时两档不同步

- **证据**：A 侧 `app/src/main/res/layout/cell_video_list.xml:50`（`@dimen/text_caption` 11sp）。B 侧 `app/src/main/res/layout/cell_video_big.xml:65`（`?attr/reBiliTextSizeCardTitle` → M3 13sp / 能量 12sp / 经典 11sp）。
- **差异**：小卡标题固定 11sp、大卡标题跟随风格属性，切换风格时两档不同步。
- **影响**：切换风格后大卡标题字号变化而小卡不变，同屏两档卡片的标题层级关系随之改变。
- **建议**：**不建议** —— 小卡 11sp 是反馈 #208 定下的（`app/src/main/res/layout/cell_video_list.xml:20-26` 注释），要统一须先确认 #208 口径。
- **置信**：已核实

##### V23 7 份 drawable 死资源（0 处使用），含「已订阅」态胶囊与 5 份调色板渐变按钮

- **证据**：A 侧 `app/src/main/res/drawable/gradient_button_bg_zhihu.xml`、`app/src/main/res/drawable/gradient_button_bg_iqiyi.xml`、`app/src/main/res/drawable/gradient_button_bg_purple_fantasy.xml`、`app/src/main/res/drawable/gradient_button_bg_rainbow.xml`、`app/src/main/res/drawable/gradient_button_bg_classic_gray.xml`、`app/src/main/res/drawable/topbar_pill_on.xml`、`app/src/main/res/drawable/background_privatemsg_send.xml`。B 侧 `app/src/main/res/drawable/topbar_pill.xml`（`app/src/main/res/layout/activity_simple_refresh.xml:42` 在用）；`app/src/main/res/values/themes_ui_style.xml:138-289` 的 7 套经典调色板。
- **差异**：7 份 drawable 死资源（0 处使用），含「已订阅」态胶囊与 5 份调色板渐变按钮。
- **影响**：现在无可见影响，但死资源会被误当作在用的图标改动，或在清理时被误删。
- **建议**：**不建议** —— 清理死资源超出本次一致性范围（可能是历史遗留或私有侧相关），仅记录。
- **置信**：已核实（0 引用）

#### 已核实一致

- 图标：193 份布局 0 处 `android:src` 指向 drawable（57 处 `android:background` 全是 shape / selector）；`app:srcCompat` / `drawable*Compat` 123 处，无一挂在非 AppCompat 控件上。
- 装饰性图片：ImageView / ImageButton / ShapeableImageView / VectorImageView 缺 `contentDescription` 的 0 处（都写了 `@null` + `importantForAccessibility=no` 或真实描述）。
- baselineAligned：横向 LinearLayout 含 ≥2 个按钮类子控件而未写 `false` 的 0 处（15 处已写；`app/src/main/res/layout/cell_choose.xml:23` 显式 `true` 但同行只有两个 TextView，不受约定约束）。
- 暗亮成对：drawable 265 / drawable-notnight 168；无 notnight 的 97 份里，引用已覆盖 `@color` 的自动跟随、图标走 tint 的在 `tools/appearance/gen_light_mode.py` EXCLUDE 登记、写死深色的 3 份全在播放器。
- 卡片 token 三套齐全：M3（`app/src/main/res/values/styles.xml:18-28`）、能量（`app/src/main/res/values/themes_ui_style_energy.xml:25-35`）、经典（`app/src/main/res/values/themes_ui_style.xml:17-30`）都有 CardStyle，描边色统一 `?attr/colorOutlineVariant`，圆角统一 `@dimen/card_round`。
- 视频卡片族 id 契约：`app/src/main/res/layout/cell_video_list.xml` 与 `app/src/main/res/layout/cell_video_big.xml` 的 7 个 id 逐字一致，`app/src/main/java/com/RobinNotBad/BiliClient/ui/appearance/VideoCardLayouts.kt:26` 是唯一出口。
- 封面占位与裁剪：`app/src/main/res/layout/cell_video_list.xml` / `app/src/main/res/layout/cell_video_big.xml` / `app/src/main/res/layout/cell_video_local.xml` / `app/src/main/res/layout/cell_dynamic_video.xml` 都是 `@mipmap/placeholder` + centerCrop + `contentDescription=@null`。
- overlay 图标 / 文字：4 个 `*_overlay` 图标与 `app/src/main/res/layout/activity_image_viewer.xml:81`、`app/src/main/res/layout/cell_dynamic_vote.xml:52`、`app/src/main/res/layout/fragment_short_video_page.xml:63`、:82、:118、:202、:247 都走 `@color/overlay_icon` / `overlay_text`。
- 页面父类与布局配对：`app/src/main/res/layout/activity_simple_refresh.xml` ↔ RefreshListActivity / RefreshMainActivity、`app/src/main/res/layout/activity_simple_main_refresh.xml` ↔ RefreshMainActivity / InstanceActivity 的搭配与「一级 / 二级」口径一致。
- 顶栏让位：56 份带 pageName 的布局里 55 份有 `@id/timeText` 且 pageName 写了 `layout_toStartOf`（4 份指向右侧按钮）。

#### 刻意差异

- cell_video_list 标题降到 `@dimen/text_caption`（11sp）、封面 48%→42%：`app/src/main/res/layout/cell_video_list.xml:20-26` 注释写明依据反馈 #208。
- cell_user_list / cell_private_session 用单层 FrameLayout + bg_card_rounded（12dp）而非 MaterialCardView：`docs/review/fix-progress.md:5008-5009`、:5236-5241 记为「减少布局嵌套和渲染开销」的刻意优化，玻璃走代码 `applyCardBackground`；cell_private_session 另建布局也是刻意（:1276-1279、:1893）。
- cell_page_item / cell_subtitle / background_card_borderless / background_interaction_choice 写死深色：`app/src/main/res/values-notnight/themes_base.xml:2-3` 注明播放器恒用暗色控件、不跟随明暗模式。
- drawable/ 与 drawable-v21/ 的图标只留暗色一份（走 `android:tint` / `?android:attr`）：`app/src/main/res/drawable/icon_download.xml:7`、`app/src/main/res/drawable/icon_home.xml:6`、`app/src/main/res/drawable/icon_sort_filter.xml:2-6` 注释写明并登记在 `tools/appearance/gen_light_mode.py` 的 EXCLUDE。
- `app/src/main/res/drawable/background_card.xml` 与 `app/src/main/res/drawable-v21/background_card.xml` 并存：API<21 兜底（`?attr` 在旧 API 退色），两份注释要求同步。
- 播放器是原生 Activity、用 VectorImageView / app:srcCompat；伪装页不继承 BaseActivity：`docs/agents/dev-conventions.md` 明写。
- `app/src/main/res/layout/activity_disguise_calculator.xml` 的 18 处硬编码按键文字、`app/src/main/res/layout/activity_captcha_webview.xml` 的写死字号与关闭自动字号：文件头注释说明。
- `app/src/main/res/layout/cell_bangumi_cache_season.xml:31` 的 ▸ 与 `app/src/main/res/layout/item_vote_option.xml:41` 的 ○：分别被 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/BangumiCacheAdapter.kt:190`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.kt:742` 覆盖，是占位符。
- `app/src/main/res/layout/cell_video_local.xml:92`「11.4M」、`app/src/main/res/layout/cell_favorite_folder_list.xml:73`「1000/1000」、`app/src/main/res/layout/cell_folder_choose.xml:37`「0/1000」：分别被 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/CacheListAdapter.kt:912` / `app/src/main/java/com/RobinNotBad/BiliClient/adapter/video/DownloadAdapter.kt:129-186`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/favorite/FavoriteFolderAdapter.kt:143`、`app/src/main/java/com/RobinNotBad/BiliClient/adapter/FolderChooseAdapter.kt:51` 覆盖，是占位符。
- 顶栏右侧按钮锚点由运行时 `app/src/main/java/com/RobinNotBad/BiliClient/util/view/TopbarActions.kt` 的 `anchorShare` / `anchorTitle` 决定（圆屏胶囊另起一行）：`docs/review/fix-progress.md:901-905`，`app/src/main/res/layout/activity_simple_refresh.xml:53-57` 注释同。

### 3.11 播放器（P）

#### 高危

##### P1 播放器内选清晰度没有登录/大会员锁态，适配器的锁态能力全仓无人调用

类型：交互逻辑

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:11846-11877` —— `showQualitySelectorCard()` 只 `setData`，不设 `lockedMaxQuality` / `onLockedItemClickListener`；:11879-11942 `switchQuality()` 全程无登录态 / 大会员判据。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/adapter/QualitySelectorAdapter.kt:30`、:33、:99、:125 —— 锁态（锁图标 + alpha 0.55 + 锁项点击回调）齐备，但全仓无调用点；`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingQualityActivity.kt:103-111` —— 设置页按 `QualityAccessPolicy.maxUnlockedQn` 直接**隐藏**越权档；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/QualityChooserActivity.kt:200` —— 缓存页点强制档会提示「仅大会员可下载喵~」。
- **差异**：同一账号三处口径三样——设置页看不到 4K/1080P60，缓存页点了有提示，播放器里点了没反应（`app/src/main/java/com/RobinNotBad/BiliClient/player/QualityAccessPolicy.kt:8` 注释自认「服务端按账号权限发流，不会报错……与其让用户点了没反应」）。
- **影响**：非大会员在播放器里选 4K/1080P60 只会卡在「正在切换清晰度…」或静默失败，用户无从判断是网络问题还是权限问题。
- **建议**：**可补充** —— 在 `showQualitySelectorCard()` 里 `adapter.lockedMaxQuality = QualityAccessPolicy.maxUnlockedQn(登录, 大会员)` 并接 `onLockedItemClickListener` 弹提示；策略类已备好 `needsLocked4kHint`（`app/src/main/java/com/RobinNotBad/BiliClient/player/QualityAccessPolicy.kt:33-49`）。
- **置信**：已核实（主审已复核）

##### P2 弹幕数量保护只在长视频生效，短视频完全没有

类型：功能缺失

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:1578-1582`（建 `DanmakuLoadPolicy`，`KEY_PROTECT` 默认开）、:5334-5374（查数量 / 判定抑制）、:12637-12643（被抑制时点弹幕按钮 = 强制加载）。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:1964-2007` —— `loadDanmaku` 直接分段加载；全文无 `DanmakuLoadPolicy` / `forceLoadDanmaku`。
- **差异**：阈值 5000 条（`app/src/main/java/com/RobinNotBad/BiliClient/player/DanmakuLoadPolicy.kt:88`）对长视频生效、对短视频不生效；而 `app/src/main/java/com/RobinNotBad/BiliClient/player/ShortVideoDanmakuPolicy.kt:9-11` 自述短视频「弹幕极密」。
- **影响**：短视频在低内存手表上更容易卡顿甚至被杀，且没有手动强制加载入口，弹幕按钮恒为普通开关。
- **建议**：**可补充** —— 短视频 `loadDanmaku` 前接同一策略类，抑制时复用长视频那套「点按钮=强制加载」语义。
- **置信**：已核实（主审已复核）

#### 中危

##### P3 播放失败的提示与恢复路径：长视频有分类引导，短视频只有一句 toast

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:6145-6197` —— 6 类失败文案 + 错误码 + 「重试 / 换清晰度 / 退出」三个入口；判据在 `app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerErrorPolicy.kt:45-75`、:151-157，文案在 `app/src/main/res/values/player_port_strings.xml:38-48`。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:1627-1634` —— `showPlaybackFailed()` 只 `MsgUtil.showMsg` 一句；调用点 :1188、:1659；文案 `app/src/main/res/values/strings.xml:2168`「加载视频失败」/:2171「播放失败，登录后重试」。
- **差异**：长视频播放失败有 6 类文案与三个恢复入口，短视频只有一句 toast。
- **影响**：短视频加载失败时用户只能手动下划换下一条，无法重试当前这条。
- **建议**：**可补充** —— 短视频至少补一个「重试」入口（复用 `feedSource.resolvePlayable`）；分类文案可先只做「取不到流 / 播放错误」两档。
- **置信**：已核实

##### P4 短视频当前没有任何可达的清晰度切换

- **证据**：A 侧 `app/src/main/res/layout/fragment_short_video_page.xml:140` —— `button_quality` 存在但 `visibility=gone`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt` 全文无 `R.id.button_quality` 绑定。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:1170-1195` —— `changeQuality` 只写在 `ShortVideoNewUi.Host` 里；:1146-1148 `createNewUi()` 需要布局里有 `shortNewControls`；:623 走 `PlayerUiSwitch.isNewUiEnabled()`（恒 false）。
- **差异**：长视频有清晰度卡片（`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:11846`），短视频旧布局的按钮被 gone 且无代码绑定，唯一实现随新 UI 一起下线。
- **影响**：短视频只能按接口给的默认档播放，流量 / 画质都无法调。
- **建议**：**需拍板** —— 是「有意下线短视频清晰度」还是「新 UI 改造时漏了接线」；`docs/review/fix-progress.md:1006` 记录 26.11.30 曾在「切清晰度 `changeQuality()`」路径上保留未登录提示，说明它曾经可用。
- **置信**：已核实（主审已复核；是否有意需拍板）

##### P5 长按倍速：长视频可配档位且受开关控制，短视频写死 3.0 倍

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerLongPressPolicy.kt:19-66` —— 档位 1.5/2.0/3.0/5.0、存档键 `player_longclick_speed`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:2568-2591` 需 `player_longclick` && `isPlaying` && `!isLiveMode`；设置项在 `app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:197-208`。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:902` —— `private val boostSpeed = 3.0f` 写死；:1290-1299 `startSpeedBoost()` 无开关、无档位；提示文案 `app/src/main/res/values/strings.xml:2174`「3.0x 倍速播放中」也写死。
- **差异**：长按倍速在长视频可配档位且受开关控制，短视频写死 3.0 倍且无开关。
- **影响**：长视频里调好的倍速偏好到短视频不生效；短视频也无法关闭长按加速（长按还会被误触发）。
- **建议**：**可补充** —— 短视频 `startSpeedBoost()` 改读 `PlayerLongPressPolicy.fromStored(...)`，提示文案改成带占位符的资源。
- **置信**：已核实（主审已复核）

##### P6 倍速文字写法相反：长视频「x 1.0」，短视频「1.0x」

- **证据**：A 侧 `app/src/main/res/layout/activity_player.xml:1141`（`text_speed`，初值 `x 1.0`）；运行期标签来自 `app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSpeedPolicy.kt:53` 的 `label`（「x 」+ 数字，由 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:4211-4213` 的 `applySpeed` 赋给 `text_speed` 与 `text_newspeed`）与 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerLongPressPolicy.kt:62` 的 `labelOf`（`PlayerActivity.kt:2579` 使用）。B 侧 `app/src/main/res/layout/fragment_short_video_page.xml:201`（`button_speed`，初值 `1.0x`）+ `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:1267`、:1294、:1305 拼 `"${currentSpeed}x"`。补充：同一份长视频布局里 `text_newspeed`（id 在 `app/src/main/res/layout/activity_player.xml:502`、初值在 :509）写 `1.0x`，与 `text_speed` 相反；但它在 `layout_speed` 面板内（:459，默认 `visibility="gone"`，:465），点 `text_speed` 时由 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:3143` 置为 VISIBLE，且 `applySpeed` 给两个控件赋同一个 `label`，所以 XML 初值运行期会被覆盖，用户看不到两种写法。
- **差异**：倍速文字写法相反（长视频「x 1.0」、短视频「1.0x」）；长视频布局里两个控件的 XML 初值也相反，但运行期被同一个标签覆盖，不可见。
- **影响**：用户在长视频与短视频两个播放器之间切换时需要重新适应读法。
- **建议**：**可补充** —— 统一成一种（建议跟短视频的「1.0x」），长视频改 `PlayerSpeedPolicy.kt:53`、`PlayerLongPressPolicy.kt:62` 与两处布局初值。
- **置信**：已核实（主审已复核）

##### P7 音量提示：长视频硬编码字符串，短视频走 strings.xml；短视频缺静音起播提示

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:6225` —— `UiText.of("音量：%1$s%%")` 硬编码；:6428 —— 「静音播放中，长按音量按钮可调节」同样硬编码。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:1416` —— `getString(R.string.player_port_volume_percent)`（`app/src/main/res/values/player_port_strings.xml:21`）；短视频有静音起播状态（:442 `silentStart`）但没有任何对应提示。
- **差异**：音量提示长视频硬编码字符串、短视频走 strings.xml，且短视频有静音起播状态却没有任何提示。
- **影响**：短视频静音起播时用户只看到没声音，没有任何说明；长视频的音量文案无法被翻译 / 统一。
- **建议**：**可补充** —— 长视频两处改用 `R.string.player_port_volume_percent` 与新增的静音提示资源；短视频在 `silentStart` 成立时复用同一提示。
- **置信**：已核实

##### P8 缓存/下载选清晰度页内部两分支不一致：投稿有「仅音频」+ 强制档，番剧都没有

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/QualityChooserActivity.kt:115-133` —— 投稿分支：`force_high_quality_options` 打开时追加 4K/1080P 高码率/1080P 高清（接口没回也列，名字带「[强制]」），非批量时再追加「仅音频」。B 侧同文件 :254-301 —— 番剧分支 `setupBangumiQuality`：只列 `accept_quality`，无「仅音频」、无强制档；取流失败回落固定四档（80/64/32/16）且只 `Logu.e` 不提示。
- **差异**：缓存 / 下载选清晰度页内部两分支不一致——投稿有「仅音频」与强制档，番剧都没有。
- **影响**：缓存番剧时可选档位比投稿少一截；番剧取流失败时用户看到的是空列表而不是提示。
- **建议**：**需拍板** —— 番剧是否要「仅音频」与强制档（番剧接口口径与投稿不同，加了可能取不到流）；失败提示可先补。
- **置信**：已核实（抽样复核属实）

##### P9 播放器内没有弹幕样式 / 屏蔽设置入口，而字幕、清晰度、选集、视角都有卡片

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:1929` —— 播放器只有 `danmaku_send_card`（发送）；:12637-12651 弹幕按钮只有单击开关，无长按、无设置入口。B 侧同类卡片都在播放器内：`app/src/main/res/layout/activity_player.xml` 的 `subtitle_card` / `quality_selector_card` / `page_selector_card` / `viewpoint_selector_card`，对应 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:11846`、:11146、:12011；弹幕样式只能在设置页改（`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:478-567`：重叠 / 合并 / 屏蔽词 / 字号 / 透明度 / 停留时长等）。
- **差异**：播放器内字幕、清晰度、选集、视角都有卡片入口，弹幕样式 / 屏蔽设置只能在设置页改。
- **影响**：想调弹幕透明度 / 字号 / 屏蔽词必须中断观看。
- **建议**：**可补充** —— 给弹幕按钮加长按打开样式卡片（复用现成 `CardScrimLayout` + `PlayerChoiceStyle`）。
- **置信**：已核实

##### P10 表冠缩放：长视频与图片查看器都有，短视频旧布局没有

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:7330-7369` —— 走 `RotaryZoomPolicy`（`VIDEO_DEFAULT_STEP`），受 `PLAYER_SCALE`、锁态、卡片打开三重判断；`app/src/main/java/com/RobinNotBad/BiliClient/activity/ImageViewerActivity.kt:780-805` 同策略。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:306-312` —— `dispatchGenericMotionEvent` 只在 `activeNewUi() != null` 且第 0 页时接管，否则直接 `super`。
- **差异**：表冠缩放长视频与图片查看器都有，短视频旧布局没有。
- **影响**：短视频想放大看细节只能双指捏合。
- **建议**：**需拍板** —— 短视频要不要表冠缩放（表冠也可用于换条，与竖向 pager 的定位有取舍）。
- **置信**：已核实

##### P11 稍后再看不能作为连播队列，收藏夹 / 缓存文件夹可以

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:1613`、:1666、:10497-10502 —— `virtual_collection` 标记 → `isListScene` + `PlayQueueSource.FAVORITE`；`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayQueue.kt:19-24` 来源枚举只有 `SINGLE/UPLOADER/COLLECTION/FAVORITE/LOCAL_CACHE`。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt` 全文无「稍后再看」引用；`app/src/main/java/com/RobinNotBad/BiliClient/api/WatchLaterApi.java:19-139` 只服务列表页与卡片菜单。
- **差异**：收藏夹与缓存文件夹可作为连播队列，稍后再看不能。
- **影响**：稍后再看的「未看完」队列无法连播，与收藏夹体验不对等。
- **建议**：**需拍板** —— 是否把稍后再看也做成虚拟合集（需确认该页能给出 aid/cid 列表与 `virtual_collection` 标记）。
- **置信**：已核实（公开侧无实现；私有侧另有入口的可能性未核实）

#### 低危

##### P12 连播队列模式只有一份全局存档，循环 / 自动连播却按场景分开记

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:853`、:10516、:10575、:10783 —— `KEY_PLAY_QUEUE_MODE` 单键，注释写明「跨视频记忆用户上次选的顺序/倒序/随机/单曲」。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:1676-1696`、:1806-1810、:11834-11838 + `app/src/main/java/com/RobinNotBad/BiliClient/util/SettingsKeys.kt:760-771` —— 循环与自动连播都是「全局一份 + 列表场景一份」（反馈 #417）。
- **差异**：连播队列模式只有一份全局存档，循环 / 自动连播却按场景分开记。
- **影响**：在收藏夹里选了「随机」，回到单视频播放时也是随机。
- **建议**：**需拍板** —— 队列模式是否也按 `isListScene` 拆两份（会改变老用户当前行为）。
- **置信**：已核实

##### P13 播放器顶栏标题用系统 `textColorPrimary`，其余播放器文字用 `playerOnSurface`

- **证据**：A 侧 `app/src/main/res/layout/activity_player.xml:176-185` —— `text_title` 的 `textColor="?android:attr/textColorPrimary"`、`drawableStartCompat="@drawable/arrow_back"`（非 overlay 版）。B 侧 `app/src/main/res/layout/activity_player.xml:409-456`（loading 文字）与纯音频副标题都用 `?attr/playerOnSurface` / `playerOnSurfaceWeak`；`app/src/main/res/values/themes_ui_style.xml:72-79` 经典风格会把 `playerOnSurface` 覆盖成 `#DDDDDD`；短视频顶栏用 `@color/overlay_text` + `arrow_back_overlay`（`app/src/main/res/layout/fragment_short_video_page.xml:48-65`）。
- **差异**：播放器顶栏标题用系统 `textColorPrimary`，其余播放器文字用 `playerOnSurface`。
- **影响**：经典风格覆盖皮肤属性时标题与返回箭头不跟着换色（播放器恒暗色，实际色差幅度小）。
- **建议**：**可补充** —— 标题与返回箭头改成 `?attr/playerOnSurface` / `arrow_back_overlay`。
- **置信**：代码已核实；实际色差为推测（未上设备）

##### P14 设置页「按钮自定义」里的图标与播放页真身不是同一张；选集与视角共用一个图标

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerButtons.kt:131-132` —— 注册表登记 `icon_player_danmaku_off` / `icon_player_rotate`（注释：旧 PNG 带不透明灰影）；:138 与 :148 —— `VIEWPOINT` 与 `PAGE_SELECTOR` 都用 `R.drawable.icon_folder`。B 侧 `app/src/main/res/layout/activity_player.xml` 的 `button_pool` —— 播放页真身仍是 `@mipmap/danmakuoff`、`@mipmap/rotate`，且 `button_page_selector` 与 `viewpoint_btn` 同为 `icon_folder`。
- **差异**：设置页「按钮自定义」里的图标与播放页真身不是同一张；选集与视角共用一个图标。
- **影响**：设置页预览到的图标与实际不符；选集与视角在底栏上无法区分。
- **建议**：**可补充** —— 注册表改用播放页真身那两张（或播放页换成新矢量），并给视角换一个独立图标。
- **置信**：已核实

##### P15 播放器与缓存页的清晰度相关文案大量硬编码，未进 strings.xml

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:11848`「清晰度列表未加载」、:11882「正在切换清晰度...」、:11926「切换清晰度中」、:11938「清晰度切换失败」；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/QualityChooserActivity.kt:83`、:138、:165、:173、:200、:216、:221 同样硬编码。B 侧 `app/src/main/res/values/player_port_strings.xml:38-48` —— 播放错误引导的文案全部进了资源。
- **差异**：播放器与缓存页的清晰度相关文案大量硬编码、未进 strings.xml，而播放错误引导文案已全部进资源。
- **影响**：清晰度相关文案无法被统一调整或翻译，与已进资源的播放错误文案形成两套口径。
- **建议**：**可补充** —— 抽到 `player_port_strings.xml`。
- **置信**：已核实

##### P16 播放器与短视频都没有竖滑调亮度 / 音量手势

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerControlDelegate.kt:27`、:182-183、:214-258 —— 只有新 UI（已下线）里有 brightness 竖滑。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:6200-6235` —— 音量只能靠音量键 / 按钮 / 长按滑条；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:1344-1350` 同样只有按钮与 App 内增益。
- **差异**：两个播放器一致地没有该手势（不是「一个有一个没有」）。
- **影响**：两个播放器都无法竖滑调亮度 / 音量，只能用音量键或按钮。
- **建议**：**不建议** —— 竖滑在播放器里已被「长按后纵划切视频」「拖动画面」占用，加亮度手势冲突面大。
- **置信**：已核实

##### P17 「仅音频」在播放器是独立按钮，在缓存页是清晰度列表里的一项

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:11846-11877` —— 清晰度列表只来自 `accept_description`（`app/src/main/java/com/RobinNotBad/BiliClient/api/PlayerApi.java:261-269`），「仅音频」是另一个按钮（:12676-12678 `btn_audio_only`）。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/QualityChooserActivity.kt:130-133` —— 「仅音频」是列表最后一项（`isAudioOnlyOption`）。
- **差异**：「仅音频」在播放器是独立按钮，在缓存页是清晰度列表里的一项。
- **影响**：同一功能在两处入口形态不同，用户需要分别学习。
- **建议**：**不建议** —— 播放器里「仅音频」是播放模式（可随时切回画面），与缓存页「选一种流下载」语义不同。
- **置信**：已核实

##### P18 定时退出只在长视频有，短视频没有

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:3291`（`showSleepTimerCard`）+ `app/src/main/res/layout/activity_player.xml` 的 `btn_sleep_timer`。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt` 无任何定时相关引用。
- **差异**：定时退出只在长视频有，短视频没有。
- **影响**：短视频没有定时退出入口，睡前刷短视频没有自动停止的手段。
- **建议**：**需拍板** —— 短视频底栏已满（等分 5 键），加按钮要挤掉现有控件或进长按菜单。
- **置信**：已核实

##### P19 短视频弹幕只把「行数 / 重叠」独立出来，字号、透明度、停留时长仍跟长视频共用

- **证据**：A 侧 `app/src/main/java/com/RobinNotBad/BiliClient/player/ShortVideoDanmakuPolicy.kt:20-59` —— `overrideOrNull()` 只覆盖 `maxLines` 与 `allowOverlap`。B 侧 `app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt:478-567` —— 字号 0.7 / 透明度 0.5 / 停留时长 1.0 等都是全局存档。
- **差异**：短视频弹幕只把「行数 / 重叠」独立出来，字号、透明度、停留时长仍跟长视频共用全局存档。
- **影响**：在长视频里把字号调大后，短视频弹幕会跟着变大（短视频屏更小，更容易糊）。
- **建议**：**需拍板** —— 是否把字号 / 透明度也拆一份独立存档。
- **置信**：已核实

##### P20 短视频加载中只有转圈，没有文字；长视频有两行 loading 文字

- **证据**：A 侧 `app/src/main/res/layout/activity_player.xml:409-456` —— 32dp 转圈 + `loading_text0` / `loading_text1`（各 10sp，`?attr/playerOnSurface`）。B 侧 `app/src/main/res/layout/fragment_short_video_page.xml:19-25` —— 只有 40dp `bufferingIndicator`，无文字。
- **差异**：短视频加载中只有转圈、没有文字，长视频有两行 loading 文字。
- **影响**：短视频弱网下用户看不出是加载中还是卡死。
- **建议**：**可补充** —— 复用长视频的 `loading_info` 结构。
- **置信**：已核实

#### 已核实一致

- 循环 / 自动连播的「上次值」与默认值都按场景（单视频 vs 列表 / 虚拟合集）分开记，两项口径完全一致（`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:1676-1696`、:1806-1810、:11834-11838、`app/src/main/java/com/RobinNotBad/BiliClient/util/SettingsKeys.kt:760-771`）。
- 弹幕开关的记录位长短视频共用同一个键（`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:12649` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:1322`）。
- 高能进度条是同一个自定义控件、同一套参数（`app/src/main/res/layout/activity_player.xml:228-239` / `app/src/main/res/layout/fragment_short_video_page.xml:96-106` / `app/src/main/java/com/RobinNotBad/BiliClient/ui/widget/HighEnergyProgressBar.kt`）。
- 音量提示控件同名同字号（`app/src/main/res/layout/activity_player.xml:522` `showsound` 13sp / `app/src/main/res/layout/fragment_short_video_page.xml:237-249`）。
- 单击 = 切控件层、双击 = 播放 / 暂停、长按 = 倍速，两边语义一致（`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:2564-2591`、:2615-2639 / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:1031-1046`）。
- 弹幕开关图标都用 `mipmap/danmakuon|off`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:12636` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:1316-1319`）。
- 圆屏都做运行时内缩（`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:8052-8066` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:1755` `applyRoundInsets`）。
- 旋钮缩放策略类是同一个（`app/src/main/java/com/RobinNotBad/BiliClient/ui/widget/RotaryZoomPolicy.kt`），播放器与图片查看器共用（`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:7351` / `app/src/main/java/com/RobinNotBad/BiliClient/activity/ImageViewerActivity.kt:780`）。
- 播放器皮肤属性在 M3 与经典两套风格下都有覆盖（`app/src/main/res/values/attrs_ui_style.xml:10-21` / `app/src/main/res/values/themes_base.xml:11-18` / `app/src/main/res/values/themes_ui_style.xml:72-79`）。
- 投屏与截图两个功能全仓都没有实现（grep 0 命中），不构成同类界面差异（私有侧未核实）。

#### 刻意差异

- 播放器是原生 `Activity` + VectorImageView，不继承 BaseActivity——`docs/agents/dev-conventions.md` 写明。
- 新版播放器与新版短视频 UI 整体下线（`app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerUiSwitch.kt:21`；`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:623`），相关差异不计入用户可见。
- 短视频弹幕用独立档位（6 行 / 不重叠）——`app/src/main/java/com/RobinNotBad/BiliClient/player/ShortVideoDanmakuPolicy.kt:7-19` 注释说明短视频弹幕极密。
- 短视频顶栏点击 = 展开主菜单而不是退出——`app/src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt:1106-1109` 注释（短视频是菜单入口页，原先 `finish()` 会直接退出应用）；播放器顶栏点击 = `finish()`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:8113`）。
- 播放器恒暗色（`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:1484-1485`、:1717-1719），所以顶栏用非 overlay 版 `arrow_back` 也能取到暗色资源。
- 播放器不声明 `android:screenOrientation`、方向自管（`app/src/main/AndroidManifest.xml:344-349` + `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:1736`、:4177、:7675、:8188）；短视频 `screenOrientation="locked"`（`app/src/main/AndroidManifest.xml:845-849`）。
- 长按倍速在直播下不生效（`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt:2568-2591` 的 `!isLiveMode` 判据），短视频无直播场景。

#### 主审补充

## 4 主审独立核实

以下是主审在专题审查之外自己查证的事实，用于校正草稿里的前提或补充背景。

### 4.1 一级 / 二级页基类归属无错用

`RefreshMainActivity` 的直接子类只有 5 个：`activity/dynamic/DynamicActivity.kt:29`、`activity/live/RecommendLiveActivity.kt:14`、`activity/video/RecommendActivity.kt:49`、`activity/video/HotSearchActivity.kt:15`、`activity/user/WatchLaterActivity.kt:33`，都是 `MenuActivity` 的一级菜单入口。`activity/video/BangumiActivity.kt:37` 的注释写明三个页签数据源与分页规则不同、刻意不继承它（实际 `BangumiActivity.kt:61` 继承 `InstanceActivity`）。`activity/live/LiveRankActivity.kt:27-31` 记载该页曾错用一级基类、已改回 `RefreshListActivity`，对应的用户反馈是「返回键点了没反应，方向也不对」。所以顶栏点击行为的差异是约定内的，不是漏改。

### 4.2 判断「无启动点」要同时搜两种 Intent 写法

只搜 `X::class.java` 会漏掉 Java 的 `new Intent(context, X.class)`。`CatchActivity`、`ShowTextActivity`、`LiveInfoActivity`、`GetIntentActivity`、`ExternalVideoActivity` 都有 Java 侧启动点。这是审查方法上的教训，不是产品问题。

### 4.3 `ConfirmDialogActivity` 是死代码

`app/src/main/AndroidManifest.xml:676` 注册了它，但除类本身（`activity/ConfirmDialogActivity.kt:11`）与布局的 `tools:context`（`res/layout/activity_confirm_dialog.xml:6`）外，全仓没有任何启动点（两种 Intent 写法都搜过）。弹窗已统一走 `TerminalDialog`。

### 4.4 两套弹窗并存，集中在缓存 / 本地视频族

`TerminalDialog` 全仓 218 处引用。另有 `InputDialogActivity` 7 处 Intent 构造（`activity/user/FollowUsersActivity.kt:558`、:590，`activity/video/local/LocalFolderListActivity.kt:337`、:364，`activity/video/local/LocalListActivity.kt:1190`、:1452、:1476）与 `ListDialogActivity` 1 处（`activity/video/local/LocalListActivity.kt:2724`）。具体条目见 3.1 与 3.7。

### 4.5 证伪一条草稿发现（原 L5）

草稿称「未传 `confirmIsDanger` → 默认 false → 确认键主色」，并据此判断「同样是删除、有时红有时主色」。实际 `util/TerminalDialog.kt:552` 的 `confirm` 默认 `true`；默认 `false` 的是 `multiChoice`（:289）与 `multiGroupChoice`（:332），而全仓 `multiChoice` 只有 `activity/user/HistoryActivity.kt:420` 一处且显式传 `true`。该条已作废，不进报告；同类问题见 D5（非破坏性操作吃到默认危险色）。

### 4.6 `setRound` 全仓没有覆写

`override fun setRound` 命中 0 处。先前记的「8 个文件」只是引用或注释它的文件数。

### 4.7 `cell_item_vertical.xml` 实际从不 inflate

`adapter/video/MediaEpisodeAdapter.kt:32` 的 `useVerticalLayout` 默认 false，:17-18 的构造参数全仓没有调用方传 true，:49 的三元选择因此恒取 `cell_episode`。视觉系统里与该布局相关的高度不齐判断（V11）当前不可见，已降为低。

### 4.8 玩具详情在公开侧只有反射挂点

`util/DeepLinkDispatcher.kt:97` 调 `util/OptionalFeatures.kt:240-245` 的 `openToyFromUrl`（`holder?.getMethod(...)` 反射）。按纪律未读 `private/`，本报告不对该功能的实现下结论。

### 4.9 顶栏样式计数与例外布局行号（实测）

`app/src/main/res/layout` 共 193 份布局：带 `@+id/pageName` 的 56 份，用 `TextAppearance.ReBili.PageTitle` 的 52 份，用 `TextAppearance.ReBili.PageClock` 的 51 份，用 `TextAppearance.Material3.TitleMedium` 的 6 份。三份例外布局的控件行号：pageName 在 `activity_image_viewer.xml:16` / `activity_key_binding.xml:17` / `activity_setting_menu.xml:14`，timeText 在 `:31` / `:32` / `:29`。

### 4.10 播放器新旧两个倍速控件的占位文案写法相反，但用户看不到

`res/layout/activity_player.xml:509`（`text_newspeed`）写 `1.0x`，:1141（`text_speed`）写 `x 1.0`。草稿据此称 `text_newspeed`「不可达」，实测不成立：它在 `layout_speed` 面板内（:459，默认 `visibility="gone"`，:465），点 `text_speed` 时由 `activity/player/PlayerActivity.kt:3143` 置为 VISIBLE，:1973 有 `findViewById`、:3149 绑了点击。而 `PlayerActivity.kt:4211-4213` 的 `applySpeed` 给两个控件赋同一个 `player/PlayerSpeedPolicy.kt:53` 的 `label`（「x 」+ 数字），所以 XML 初值运行期会被覆盖，这处不一致只是设计期占位。真正用户可见的是长视频「x 1.0」与短视频「1.0x」（`activity/video/ShortVideoPlayerActivity.kt:1267`、:1294、:1305）之间的差异，见 P6。

### 4.11 草稿缺「影响」行，已在汇编时补齐

11 份草稿 274 条里只有 92 条单列了影响。汇编时由汇编代理从「差异」直接推出一句实质影响，不引入新事实、新行号、新发现；可见后果不确定的条目照旧保留「推测」标注。

### 4.12 跨专题重复项

9 组重复已合并为主条目加指针：LL7=E13、L7=T3、LL9=T12、D2=S16、T8=S6=V9、E29=K30、R14=V4、R18=V21、C1=K17。原文摘录见 `outputs/ui-audit/merge-context.md`（该目录不进版本库）。

## 5 编号对照

| 编号前缀 | 专题 | 报告小节 | 实条 | 指针 |
| --- | --- | --- | --- | --- |
| D | 弹窗与输入 | 3.1 | 26 | 0 |
| L | 列表项交互 | 3.2 | 21 | 0 |
| LL | 列表加载与状态 | 3.3 | 28 | 0 |
| S | 设置 | 3.4 | 20 | 2 |
| E | 详情页 | 3.5 | 29 | 1 |
| R | 内容卡片与互动入口 | 3.6 | 26 | 0 |
| K | 缓存与下载 | 3.7 | 28 | 2 |
| T | 顶栏与导航 | 3.8 | 16 | 2 |
| C | 文案与术语 | 3.9 | 30 | 0 |
| V | 视觉系统 | 3.10 | 20 | 3 |
| P | 播放器 | 3.11 | 20 | 0 |
| 合计 | — | — | 264 | 10 |

说明：

- 「指针」是与其他专题重复的条目：正文只在首次出现处保留，另一处留一行指向，按指针展开会读到同一条结论的两种措辞。
- 专题草稿与逐条抽核记录在 `outputs/ui-audit/`（该目录不进版本库），报告只保留结论与证据行。
- 草稿里的原 L5（「未传 `confirmIsDanger` 导致确认键用主色」）经复核不成立，已作废、不占编号；证伪过程见 4.5。
