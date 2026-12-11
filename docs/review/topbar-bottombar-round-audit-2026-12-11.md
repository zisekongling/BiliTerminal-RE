# 顶栏与底栏的圆屏适配 / 小屏占位审计（26.12.11 静态核查）

本文件回答一个问题：**全仓所有顶栏（```+id/top`，59 份布局）和所有底栏（14 份），在圆屏（圆形表盘）和窄屏（<200dp，本机手表窗口实测 180×180dp）上分别会出什么问题、按什么顺序修。**

全部结论来自**布局与源码静态核查 + 按代码里真实写死的比例做的几何推算**。**没有一条来自真机截图**——§8 单列了必须 L2 看画面才能定案的项，别把这一节当成已验证。

## 1 结论先行

1. **顶栏有集中适配，底栏几乎没有。** 顶栏的圆屏行为全部由 `BaseActivity.setRound()`（`BaseActivity.kt:443-489`）一处决定，但它只认 `R.id.pageName` 与 `R.id.timeText` 两个控件；59 份顶栏里有 8 类结构的子控件**不在它的视野内**（`btn_share`/`btn_sub`/`refresh_btn`/`btnFull`/`text_title`/`shortNew*`）。14 份底栏里只有 1 份（`DownloadListActivity` 的下载条）真的为圆屏改过布局，其余 13 份零处理。
2. **圆屏下顶栏的横向内缩是死代码。** `BaseActivity.kt:451-453` 按屏宽 18% 算出的 `paddingH` 立刻被 `:480` 的 `pagename.setPadding(0, 0, dp2px(5f), 0)` 覆盖，那两行从未生效——顶栏标题的左右让位实际只来自全局内容内缩（圆屏模式横向 5% 屏宽）。
3. **圆屏下标题的省略策略失效。** `setRound()` 把 `pageName` 改成 `WRAP_CONTENT` + `CENTER_HORIZONTAL`，但布局里 `layout_toStartOf="@id/timeText"` 的规则仍生效，RelativeLayout 按 `AT_MOST(整条顶栏宽)` 测量 → 长标题（含 `drawableStartCompat` 返回箭头）作为整体居中，**两端一起被圆盘裁掉，`ellipsize=END` 打不出省略号**。
4. **顶栏高度在圆屏下翻倍。** 180dp 屏、圆屏模式：时钟行 ≈17dp + 标题 `topMargin`（屏高 1% + 12sp）=16.8dp + 标题 ≈19dp + `bottomMargin` 1.8dp ⇒ **≈37.6dp（21% 屏高）**；开顶栏订阅胶囊（`TopbarActions` 的 `BELOW_TITLE`）再叠 below+4dp+18dp+4dp ⇒ **≈63.6dp（35% 屏高）**。再叠用户设的 `TOPBAR_HEIGHT`。加上底栏与上下各 3%，180dp 屏上**顶栏+底栏+边距吃掉约 46%**。
5. **底栏在圆屏上两端必然出血。** 底栏底边距屏底只有 `RoundInsets` 的 3%（180dp 屏 = 5.4dp），而底栏是 `match_parent` 通栏、横向又只吃 5% 内缩（占 x=9..171dp，90% 宽）。按圆方程算底栏**中线**处可见弦宽只有 **66%（条高 34dp）/ 74%（48dp）/ 75%（52dp）** ⇒ 两端各 **13~22dp** 落在圆外，而底栏自身内边距只有 6~12dp ⇒ **最外侧那颗按钮被切角，宽按钮可切掉近半**。
6. **多选操作栏在 `<200dp` 档必然横向溢出。** 非多选态最多同时出现 7 个控件，其中 5 个固定宽度按钮（排序/拖动/搜索/听全部/本机）在 11sp + 6dp 横内边距下合计 **181dp**，加条自身 12dp 内边距 = **193dp > 180dp** → `btnMultiSelect`（`0dp + weight=1`）先被压成 0 宽（**多选入口不可见、不可点**），最右的「本机」被裁。
7. **`activity_device_video.xml` 的列表压根没给底栏让位**：`recyclerView` 是 `match_parent`，没有 `layout_above="btnPick"`，也没有 `paddingBottom` ⇒ 最后一行被 `btnPick` 盖住，**方屏同样成立**，与圆屏无关。
8. **该走的修法不是加布局变体。** `res/` 下只有 `values`、`values-w200dp`、`values-w300dp` 三档 dimens，**没有任何 `layout-wXXXdp` / `layout-land` 变体**；现有两处正面样本（`DownloadListActivity.applyRoundBottomBar()`、`ImageViewerActivity.applyRoundLayout()`）都是**运行时改 LayoutParams**，后续修复应沿用同一条路。

## 2 取证方式

| 通道 | 做了什么 | 产物 |
| --- | --- | --- |
| 布局扫描脚本 | 遍历 `app/src/main/res/layout/*.xml`，提取 `+id/top` 的各层结构与全部属性、`alignParentBottom`/`layout_gravity=bottom` 命中项 | `outputs/audit/layouts.json`、`outputs/audit/topsig.py` |
| 布局 ↔ Activity 映射 | 扫 `setContentView(R.layout.*)` 与 `inflate(R.layout.*)` 建立映射，确认每份底栏由谁用 | `outputs/audit/page_layout.json` |
| 源码核对 | 逐个读顶栏/底栏的运行时改装点（`setRound`、`applyTopbarHeight`、`TopbarIsland`、`RoundInsets`、`applyRoundBottomBar`、各 Activity 的 `applyRound*`） | 本文 §3.3、§4.1 |
| 几何推算 | 按 `RoundInsets` 的 3% / `MAX_PADDING_PERCENT` 与各底栏实测条高，用圆方程算可见弦宽 | 本文 §1.5、§4.2 |
| 台账比对 | 与 `docs/review/fix-progress.md` 已有结论交叉核对，避免重复记已知项 | 本文 §7 |

复现"哪些布局带顶栏 / 底栏"的命令：

```bash
# 顶栏：59 份布局声明 @+id/top
grep -rl '@+id/top' app/src/main/res/layout/ | wc -l
# 底栏候选：贴底锚点
grep -rlE 'layout_alignParentBottom="true"|layout_gravity="bottom"' app/src/main/res/layout/
# 结构签名（本文 §3.1 的表就是它的输出）
python outputs/audit/topsig.py
```

## 3 顶栏盘点

### 3.1 结构签名（59 份，精确计数）

`topsig.py` 按「顶层容器类型 + 直接子控件 id 序列」分类，59 份全部归入 8 类，无遗漏：

| 份数 | 签名 | 文件 |
| --- | --- | --- |
| 51 | `RelativeLayout: pageName, timeText` | 标准页（`activity_menu`/`activity_search`/`activity_update` 也在内，差异只在属性，见 §3.2） |
| 2 | `RelativeLayout: pageName, btn_share, timeText` | `activity_live_info.xml`、`activity_opus_info.xml` |
| 1 | `RelativeLayout: text_title, clock_layout` | `activity_player.xml` |
| 1 | `RelativeLayout: pageName, timeText, refresh_btn` | `activity_private_msg.xml` |
| 1 | `RelativeLayout: pageName, btnFull` | `activity_setting_player_ui.xml`（**无 timeText**） |
| 1 | `RelativeLayout: pageName, btn_sub, btn_share, timeText` | `activity_simple_refresh.xml` |
| 1 | `RelativeLayout: text_title` | `fragment_short_video_page.xml`（旧版短视频播放器） |
| 1 | `FrameLayout: shortNewBack, shortNewClock, shortNewMore` | `fragment_short_video_page_new.xml`（新版短视频播放器） |

### 3.2 属性级差异（51 份标准签名内部）

`pageName` 的属性共 9 种组合，主流（45 份）是：

```text
textAppearance=@style/TextAppearance.ReBili.PageTitle  textStyle=bold
layout_width=match_parent  layout_marginStart=8dp  layout_marginVertical=3dp
layout_toStartOf=@id/timeText  drawableStartCompat=@drawable/arrow_back
```

偏差项：

| 偏差 | 命中文件 | 后果 |
| --- | --- | --- |
| `layout_width=wrap_content` | `activity_search.xml`、`activity_update.xml` | 方屏下标题不占满，时钟被顶到最右；圆屏下与统一后的 `WRAP_CONTENT` 一致，无额外问题 |
| `drawableStartCompat=arrow_down`（首页手势语义） | `activity_bangumi.xml`、`activity_setting_main.xml`、`activity_simple_main_refresh.xml` | 图标含义不同，圆屏跟随标题居中时"下拉"更容易被读成"展开" |
| `textAppearance=Material3.TitleMedium` 且无 bold，字号用 `text_topbar` | `activity_menu.xml` | 与其它页标题粗细不一致 |
| 额外 `ellipsize=end` + `maxLines=1` | `activity_message.xml` | 该页方屏下已有省略，其它页没有 |
| `timeText` **完全不写样式/字号/颜色** | `activity_image_viewer.xml`、`activity_key_binding.xml`、`activity_menu.xml`、`activity_setting_menu.xml` | 时钟落到主题默认（14sp、默认前景色），比其它页大 3sp；圆屏 `setRound` 会强设 12sp，**方屏与小屏不一致** |
| `timeText` `layout_marginEnd=4dp` | `activity_private_msg.xml` | 只为给 `refresh_btn` 让位 |

### 3.3 圆屏下 `setRound()` 到底做了什么

`BaseActivity.onStart()`（`BaseActivity.kt:638`）调用 `setRound()`（`:443`）。开关是 `player_ui_round`（`SettingsKeys.UI_ROUND`，默认 `false`，由设置页 `SettingGroupActivity.applyRoundMode` 写入）。

| 行 | 动作 | 实际效果 |
| --- | --- | --- |
| `:446-448` | `pagename.maxLines=1`、`ellipsize=END` | **无条件执行**，方屏也生效 |
| `:449` | `if (getBoolean("player_ui_round", false))` | 以下只在圆屏模式执行 |
| `:451-453` | `paddingH = 屏宽*0.18`、`paddingV = 屏宽*0.03`、`setPadding(paddingH, paddingV, paddingH, 0)` | **被 `:480` 完全覆盖 → 死代码**，18% 内缩从未生效 |
| `:463-470` | 时钟：`CENTER_HORIZONTAL`、`alpha=0.85f`、`textSize=12f` | 时钟居中成一枚小字（若开灵动岛，之后由 `TopbarIsland` 接管成 72dp 胶囊） |
| `:472-479` | 标题：`CENTER_HORIZONTAL`、宽高 `WRAP_CONTENT`、`topMargin=屏高*0.01+sp2px(12f)`、`bottomMargin=屏高*0.01` | 时钟在上、标题在下的两行排布；**`toStartOf=@id/timeText` 规则仍在**，见 §1.3 |
| `:480` | `setPadding(0, 0, dp2px(5f), 0)` | 标题只剩底 5dp 内边距，左右为 0 |
| `:482` | `catch(Throwable)` → `MsgUtil.err("圆屏适配执行错误：")` | 出错弹提示但不中断页面 |
| `:488` | `applyTopbarHeight()` | 见下 |

竖排居中 + 逐子 View 的垂直居中：

- `applyTopbarHeight()`（`BaseActivity.kt:507-520`）读 `SettingsKeys.TOPBAR_HEIGHT`（默认 `TopbarHeightPolicy.DEFAULT_DP = 0`，即"不干预"），`resolveMinHeightPx` 后设 `top.minimumHeight`（`MAX_DP = 64`）。
- `applyTopbarVerticalCenter()`（`:532-548`）逐子 View `add/removeRule(CENTER_VERTICAL)`；`shouldCenterVertically(minHeightPx, round)` **在圆屏下返回 `false`**，避免把单行子 View 拉到中线与"时钟上标题下"打架（26.12.03 修过 `getRules()` 与 `null` 比较恒真的老 bug）。

### 3.4 不受 `setRound()` 管辖的顶栏

| 顶栏 | 为什么不受管 | 圆屏实际表现 |
| --- | --- | --- |
| `activity_player.xml`（`text_title` + `clock_layout`） | 没有 `pageName`/`timeText`；`TopbarIsland` 也只认这两个 id | 走 `PlayerActivity.kt:8098-8124` 的老播放器手算：`padding = 屏宽*0.03`，`layout_top.setPadding(padding*7, padding, padding*7, 0)`（左右各 21% 屏宽），只在"老播放器界面 + 圆屏"分支生效 |
| `fragment_short_video_page_new.xml`（`FrameLayout` + `shortNewBack/shortNewClock/shortNewMore`） | id 不是 `top`，子控件也不同名 | 由 `ShortVideoNewUi.applyRoundLayout()`（`ShortVideoNewUi.kt:496-537`）整套重排（`roundTopPoint`/`roundClockCenterY`/`roundActionRadius` 等），覆盖到位 |
| `fragment_short_video_page.xml`（`text_title`） | 同上（旧版短视频） | `ShortVideoPlayerActivity.PageHolder.applyRoundInsets()`（`:1004-1035`）手算相对比例，`roundPadding = 屏宽*0.03` |
| `activity_setting_player_ui.xml`（`pageName` + `btnFull`，无时钟） | `setRound` 里 `clock?.let{}` 会跳过，但标题那段仍执行 | 标题会居中，但 `btnFull` 不参与排版，长标题会把它顶出屏；`TopbarIsland` 因找不到 `timeText` 直接不接管 |
| `activity_live_info.xml` / `activity_opus_info.xml` / `activity_private_msg.xml` / `activity_simple_refresh.xml` | 有 `pageName` + `timeText`，但另有右侧按钮 | 标题与按钮共享同一条顶栏宽，圆屏下**长标题会把按钮挤出可视区**（按钮不在 `setRound` 处理范围） |

## 4 底栏盘点

### 4.1 清单（14 份 + 2 份误命中）

`grep -rlE 'layout_alignParentBottom="true"|layout_gravity="bottom"' app/src/main/res/layout/` 命中 15 份（另 1 份 `activity_update_history.xml` 是滚动容器）。逐份核对后真底栏 14 份：

| 布局 / 控件 | 尺寸与内边距 | 圆屏处理 | 谁在用 |
| --- | --- | --- | --- |
| `activity_simple_main_refresh.xml` `multiSelectBar` | 高度 `wrap_content`、宽 `match_parent`、`paddingHorizontal=@dimen/activity_padding_horizontal`、`bg=?attr/colorSurfaceContainer` | 无 | `LocalListActivity`（唯一宿主） |
| `activity_simple_refresh.xml` `multiEntryBar` | 同上，内含唯一按钮 `multiEntrySelect`（`0dp+weight=1`、`maxLines=1`、`ellipsize=end`） | 无 | `DownloadListActivity:536`、`HistoryActivity:390`、`FavoriteVideoListActivity:494` |
| `activity_bangumi_cache.xml` `cache_bottom_bar` | 高 `wrap_content`（含 44dp 按钮 + 上下 6dp ≈ 52dp）、`alignParentBottom`、`elevation=8dp`、`bg=?attr/colorBackground`；`text_selected`（`0dp+weight=1`）+ `btn_start` | 无（列表已用 `above=cache_bottom_bar` 正确让位） | `BangumiCacheActivity`、`MultiPageCacheActivity:86` |
| `download_bottom_bar.xml` | `paddingTop=8dp/paddingBottom=6dp/paddingStart=12dp`、`elevation=8dp` | **有**（全仓唯一） | `DownloadListActivity` |
| `activity_device_video.xml` `btnPick` | `MaterialButton` `match_parent`、`alignParentBottom`、`marginHorizontal=6dp`、`minHeight=@dimen/touch_min`、`autoSize 7~12sp` | 无 | `DeviceVideoListActivity` |
| `activity_image_viewer.xml` `btn_download` + `text_page` | `btn_download` 44dp、`alignParentEnd`+`alignParentBottom`、`marginEnd=1dp/marginBottom=1dp`；`text_page` `marginBottom=8dp` | **有**（运行时应答，见 §4.3） | `ImageViewerActivity` |
| `activity_private_msg.xml` `write_msg_btn` | `MaterialButton` `match_parent`、`alignParentBottom`、`marginBottom=4dp`；列表 `msg_view` `paddingBottom=60dp` 写死 | 无 | `PrivateMsgActivity` |
| `activity_setting_player_ui.xml` `cardPanel` | 布局里 `layout_height=240dp`，运行时 `limitCardHeight()` 夹到 `min(240dp, 屏高*0.6)`；`alignParentBottom`、`padding=4dp`、`margin=4dp`、`elevation=8dp` | 无 | `SettingPlayerUiActivity` |
| `activity_update.xml` `button_container` / `progress_container` | `alignParentBottom`、`marginBottom=16dp`、`paddingHorizontal=@dimen/activity_padding_horizontal`；按钮 `0dp+weight=1`、高 44dp | 无 | `UpdateActivity` |
| `activity_player.xml` `bottom_control` | `match_parent`、`alignParentBottom`、`bg=?attr/playerControlSurface`（含进度条+按钮行）；另有 `page_selector_card`/`quality_selector_card`(`marginBottom=56dp`)、`text_subtitle`（76dp）、`seek_cancel_hint`（20dp）按硬编码 `marginBottom` 叠放 | 部分（`PlayerActivity.kt:8098-8124` 只在老播放器+圆屏分支给 `bottom_buttons` 加左右 3% 内边距） | `PlayerActivity` |
| `fragment_short_video_page.xml` `bottom_control` | `match_parent`、`layout_gravity=bottom`；内部 5 颗按钮 `0dp+weight=1`、高 37dp（#458 已按权重等分） | 无（`applyRoundInsets` 没碰它） | `ShortVideoPlayerActivity`（新 UI 开关默认关 ⇒ 这是多数用户的路径） |
| `fragment_short_video_page_new.xml` `shortNewPanel` | `match_parent`、`layout_gravity=bottom`、`paddingHorizontal=14dp`、上下 10/14dp | 有（`ShortVideoNewUi` 运行时置宽） | `ShortVideoPlayerActivity` 新 UI |
| `page_audio_main_square.xml` 按钮行 | 一行 5 颗 `ImageButton`、`marginTop=6dp` | 不适用（圆屏走 `page_audio_main_round.xml`，全居中，是正面样本） | `AudioPlayerActivity` |
| `activity_disguise_bluetooth.xml` `disguise_bt_retry` + `disguise_bt_cancel` | 一行两按钮、`marginTop=12dp` | 无 | 伪装蓝牙页 |

误命中：`activity_key_binding.xml`（`alignParentBottom` 的是一整页覆盖容器）、`activity_update_history.xml`（滚动容器）。

### 4.2 圆屏几何：底栏为什么必然出血

圆盘直径 = 屏边长（`RoundInsets.inscribedInsetPx` 与 `RoundGaugeGeometry` 都按屏宽当直径）。距屏底 `d` 处的可见弦宽 = `2*sqrt(r² - (r-d)²)`。圆屏模式下内容横向内缩 5%（`SettingGroupActivity.applyRoundMode`，`PADDING_H = 5`）、底部内缩 3%（`RoundInsets.ROUND_EXTRA_BOTTOM_RATIO = 0.03f` 且 `PADDING_BOTTOM = 0`）。

以 180dp 屏为例（底栏占 x=9..171dp，底边距屏底 5.4dp）：

| 底栏条高 | 底栏中线距底 | 占屏高 | 该处可见弦宽 | 两端各落在圆外 |
| --- | --- | --- | --- | --- |
| 34dp（多选栏 / `<200dp` 档） | 22.4dp | 12.4% | 65.9% | ≈21.6dp |
| 48dp | 29.4dp | 16.3% | 73.9% | ≈14.4dp |
| 52dp（缓存页底栏估算） | 31.4dp | 17.4% | ≈75% | ≈13.5dp |
| 60dp（播放器 `bottom_control`） | 35.4dp | 19.7% | ≈78% | ≈12.6dp |

结论：底栏自身 6~12dp 的内边距抵不掉 13~22dp 的弧损，**任何贴左/贴右的控件都会被切**；而底栏的**背景**在底边两角也被物理圆盘切掉（底端 5.4dp 处可见宽度只有 34%），视觉上表现为"底栏两端逐渐收窄消失"。

### 4.3 三处已有处理，两处是正面样本

| 位置 | 做法 | 评价 |
| --- | --- | --- |
| `DownloadListActivity.kt:124-155` + `:683-697` | 圆屏把 `download_bottom_bar` 从根布局取出、挂到 `android.R.id.content` 当 `FrameLayout` + `Gravity.BOTTOM` 浮层；列表铺满全屏、`clipToPadding=false`、`setListBottomInset(弧高)`；弧高 = `RoundGaugeGeometry.viewHeightPx(直径)` ≈ 0.34×直径（320→108px / 360→122px / 466→158px）；数据竖排三行放弧碗底、每行 `autoSize`；撤掉底栏背景与 `elevation` 避免黑块压列表。方屏分支完全不动 | **正面样本**，圆屏下"底栏改为弧内文字"这一套可推广到其他下载类底栏 |
| `ImageViewerActivity.kt:377` + `:393-418` | 圆屏把 `btn_download` 从右下角改 `CENTER_HORIZONTAL`（"圆屏可见区中间最宽"）、`marginEnd=0`，并把 `text_page` 隐藏、页数改写进顶栏标题；方屏还原 `downloadEndMarginPx` | **正面样本**，证明"贴角控件改居中"可行且低成本 |
| `PlayerActivity.kt:8098-8124` | 老播放器 + 圆屏：`padding = 屏宽*0.03`，`bottom_buttons.setPadding(padding,0,padding,padding)`、`text_subtitle.maxWidth = 屏宽*0.65` 等 | 只做横向 3% 内缩，**抵不掉 §4.2 的弧损**；且仅老 UI 分支，新 UI 不走这里 |

## 5 小屏（<200dp）占位

### 5.1 尺寸分档只有三档 dimens

| 档位 | 生效条件 | `text_topbar` | `action_bar_min_height` | `action_bar_text` | `action_bar_item_padding_h` | `activity_padding_horizontal` |
| --- | --- | --- | --- | --- | --- | --- |
| `values/`（基准） | 任意 | 14sp | 34dp | 11sp | 6dp | 6dp |
| `values-w200dp/` | 宽 ≥200dp | 继承 14sp | 48dp | 13sp | 12dp | 继承 6dp |
| `values-w300dp/` | 宽 ≥300dp | 15sp | 48dp | 13sp | 12dp | 8dp |

本机手表窗口 360×361px @320dpi ≈ **180×180dp**，落在基准档——**最窄档就是手表档**，`w200dp` 起的覆盖对手表无效。

### 5.2 多选栏横向预算（180dp，基准档）

`LocalListActivity.kt:2287-2350` 的非多选态最多同时可见 7 个控件。按「11sp 中文 ≈11dp/字 + 左右各 `action_bar_item_padding_h`=6dp」估：

| 控件 | 宽度来源 | 估算宽 |
| --- | --- | --- |
| `btnMultiSelect`（0dp + weight=1） | 权重占剩余 | 0（被压没） |
| `btnSort`（排序 2 字） | 22 + 12 | 34dp |
| `btnDrag`（拖动 2 字） | 22 + 12 | 34dp |
| `btnSearch`（搜索 2 字） | 22 + 12 | 34dp |
| `btnListenAll`（听全部 3 字） | 33 + 12 | 45dp |
| `btnDeviceVideo`（本机 2 字） | 22 + 12 | 34dp |
| 条自身 `paddingHorizontal` | 6×2 | 12dp |
| **合计** | | **193dp > 180dp** |

出现「清除」（有搜索词时 +`btnSearchClear` 34dp）更糟。**后果**：`btnMultiSelect` 宽 0 → 多选入口彻底不可见不可点；最右「本机」被裁。多选态（`textSelectedCount` + 全选 + 操作 + 退出）约 102dp + 权重，放得下。

补充：这 7 个控件里只有 `textSelectedCount` 有 `autoSize`（`uniform`，9sp 到 `@dimen/action_bar_text`），其余 6 个都是固定 `textSize=@dimen/action_bar_text` 且**没有 `ellipsize`**（`btnMultiSelect` 有 `ellipsize=end`+`maxLines=1`，其余无）⇒ 挤压时表现为"变窄后文字被硬切"，而不是缩字或省略号。

### 5.3 其他小屏占位问题

- **`activity_device_video.xml`**：`recyclerView` `match_parent`，无 `above=btnPick`、无 `paddingBottom` ⇒ 最后一行被 44dp 左右的 `btnPick` 盖住；这是**方屏也存在的实际遮挡**，不是圆屏专属。
- **`activity_setting_player_ui.xml` `cardPanel`**：`limitCardHeight()` 把高度夹到 `min(240dp, 屏高×0.6)`，180dp 屏 ⇒ **108dp**，减去 header 后 `cardList`（`0dp+weight=1`）只剩 ≈80dp，**一屏只显示 2~3 个选项**，选"播放器界面"这种长列表要反复滚。
- **`activity_private_msg.xml`**：`msg_view` 的 `paddingBottom=60dp` 是写死值，`write_msg_btn` 实际高度随字号/无障碍放大而变，两者不联动 ⇒ 文字放大后最后一条消息会被按钮盖。
- **`activity_update.xml`**：`marginBottom=16dp` 硬编码，圆屏下与 3% 底部内缩（5.4dp）叠加，比方屏多让 5.4dp；180dp 屏上两个 44dp 按钮 + 16dp 边距占 27% 屏高。
- **顶栏 + 灵动岛**：`TopbarIsland` 把时钟固定成 72dp 宽胶囊（`IslandPolicy.PILL_SCREEN_RATIO=0.31f` 上限），方屏下标题可用宽从 ≈134dp 降到 **≈92dp**（14sp 粗体中文 ≈ 9 个汉字），比不开岛时少约 5 个汉字；圆屏下标题另起一行，不受此影响。

## 6 问题清单

严重度：**P0** = 功能不可用/入口消失；**P1** = 可见内容被裁或遮挡；**P2** = 观感不一致或极端情况；标 **L2** 的需要真机看画面定案。

| 编号 | 严重度 | 问题 | 位置（证据） | 建议 |
| --- | --- | --- | --- | --- |
| A1 | P1 L2 | 圆屏下长标题作为整体居中、两端（含返回箭头）被圆盘裁掉，`ellipsize` 不出省略号 | `BaseActivity.kt:472-479` 置 `WRAP_CONTENT`+`CENTER_HORIZONTAL`，而布局仍 `layout_toStartOf="@id/timeText"`（如 `activity_simple_main_refresh.xml` 的 `pageName`） | 圆屏分支里 `removeRule(RIGHT_OF/END_OF)` + 给标题设 `maxWidth = 屏宽×0.7`，或改 `layout_centerHorizontal` + 固定宽 |
| A2 | P1 | 圆屏下 18% 横向内缩是死代码，标题左右让位只有全局 5% | `BaseActivity.kt:451-453` 被 `:480` 覆盖 | 确认原意：若要 18%，把 `:480` 的 `setPadding` 与已算的 `paddingH` 合并；若不要，删掉 `:451-452` |
| A3 | P1 | 圆屏下顶栏右侧按钮（`btn_share`/`btn_sub`/`refresh_btn`/`btnFull`）不在任何排版逻辑里，长标题会把它们顶出可视区 | `BaseActivity.kt:443-489` 只处理 `pageName`/`timeText`；涉及 `activity_live_info`/`activity_opus_info`/`activity_private_msg`/`activity_simple_refresh`/`activity_setting_player_ui` | 圆屏分支里给这些按钮补锚点规则，或统一走 `TopbarActions` 的 `BELOW_TITLE` |
| A4 | P2 | 4 份顶栏的时钟没有样式/字号/颜色，方屏下是 14sp 默认色，与其它页 11sp 不一致（圆屏被 `setRound` 强设 12sp 掩盖） | `activity_image_viewer.xml`、`activity_key_binding.xml`、`activity_menu.xml`、`activity_setting_menu.xml` 的 `timeText` | 补 `textAppearance=@style/TextAppearance.ReBili.PageClock` 等三行，与其余 50 份对齐 |
| A5 | P2 | `activity_setting_player_ui` 无 `timeText` ⇒ `TopbarIsland` 不接管、`setRound` 的时钟分支跳过 | `activity_setting_player_ui.xml`（签名 `pageName, btnFull`） | 要么补一个时钟，要么明确"该页不需要灵动岛"并写进 `setRound` 注释 |
| A6 | P2 | `activity_player` 顶栏（`text_title`+`clock_layout`）不走 `setRound`，圆屏靠 `PlayerActivity.kt:8098-8124` 手算且只在老 UI 分支 | `activity_player.xml`；`PlayerActivity.kt:8098-8124` | 把 3% 手算提成 `RoundInsets` 调用，新老 UI 共用 |
| B1 | P1 | 13 份底栏零圆屏处理，两端各 13~22dp 落在圆外，最外侧控件被切 | §4.1 表；`RoundInsets` 只给底部 3%（`PADDING_BOTTOM=0`） | 推广 `DownloadListActivity` 的做法：圆屏下把底栏内容内缩到圆的可见弦内（左右各 `inscribedInsetPx(直径)` ≈ 屏宽 7.3%，或按 §4.2 表逐条算） |
| B2 | P0 | `multiSelectBar` 在 180dp 上溢出 13dp+：`btnMultiSelect` 被压成 0 宽（多选入口消失）、最右「本机」被裁 | `activity_simple_main_refresh.xml:100-181`；`LocalListActivity.kt:2287-2350`；dimens 基准档 11sp/6dp | 把"搜索/清除/听全部/本机"收进一个「更多」溢出菜单，或让该行可横向滚动；短期至少给 6 个固定宽按钮加 `autoSize` + `ellipsize` |
| B3 | P1 | `activity_device_video` 列表末行被 `btnPick` 盖住（方屏亦成立） | `activity_device_video.xml:59-80`：`recyclerView` `match_parent` 无 `above`/`paddingBottom` | 加 `layout_above="@id/btnPick"`，或列表 `clipToPadding=false` + 底 padding = 按钮高 |
| B4 | P2 | 缓存页底栏 `text_selected` 贴左、`btn_start` 贴右，正是两端最容易被切的位置 | `activity_bangumi_cache.xml:62-97` | 圆屏下给条加左右 `inscribedInsetPx` 内边距 |
| B5 | P2 | `write_msg_btn` 通栏贴底 + 列表 `paddingBottom=60dp` 写死，字号放大后按钮盖住最后一条 | `activity_private_msg.xml`（`msg_view` 与 `write_msg_btn`） | 改成运行时按按钮实测高度设列表底 padding |
| B6 | P2 | `cardPanel` 在 180dp 屏只剩 ≈80dp 列表高度（一屏 2~3 项） | `SettingPlayerUiActivity.kt:85-94` 的 `min(240dp, 屏高*0.6)` | 小屏改成全屏 bottom sheet（屏高 85%）或改二级页面选择 |
| B7 | P2 | 旧版短视频 `bottom_control` 不走任何圆屏逻辑，5 颗按钮等分后最外两颗仍贴边 | `fragment_short_video_page.xml:86-137`；`ShortVideoPlayerActivity.kt:1004-1035` 未处理底栏 | 在 `applyRoundInsets` 里补 `bottom_buttons` 的左右内缩（与新 UI 的 `roundActionRadius` 对齐） |
| B8 | P2 | `activity_update` 底栏 `marginBottom=16dp` 硬编码，圆屏下与 3% 叠加 | `activity_update.xml` 的 `button_container`/`progress_container` | 圆屏下把 16dp 换成与 `屏高×0.03` 取较大者 |
| C1 | P2 | 方屏开灵动岛后标题可用宽从 ≈134dp 降到 ≈92dp（14sp 粗体 ≈9 汉字） | `TopbarIsland.kt` 的 `WIDTH_DP=72f`；`IslandPolicy.pillWidthPx` 上限 31% 屏宽 | 小屏档把胶囊收到 60dp，或标题允许两行 |

## 7 与台账已有结论的关系

`docs/review/fix-progress.md` 里已有的相关条目（**不要重复记**，本文只补它们没覆盖的）：

- `:2258-2268`（26.11.23）低分辨率 180dp 手表底栏：`multiSelectBar` 48dp→34dp、13sp→11sp，L1 已在 `emulator-5554`（`wm size 360x361` + `density 320`）复刻，条高 96px→68px。**当时明确未做**：`cache_bottom_bar`、`download_bottom_bar`、播放器底栏、`manageBar` —— 本文 B1/B4/B7 就是把这些补齐。
- `:1198-1211`（#377）圆屏下载列表改弧形进度条（弧高 0.34×直径）。
- `:1728-1732` 播放器 `bottom_control` ≈59dp 的物证。
- `:1391-1400` `TopbarActions` 的方屏 `BESIDE_CLOCK` / 圆屏 `BELOW_TITLE`；圆屏下 `anchorTitle` 直接 return，`shareAnchorOf` 一律回 `timeText` —— 这是 A3 的"另一种解法"的现成基础。
- `:300` 圆屏下 `btn_share` 落点待 L2 看画面（与 A1/A3 同批）。

## 8 未验证项（需 L2 看画面）

1. **A1**：圆屏下长标题是否真的两端被裁、箭头是否跟着跑（几何上成立，但没有截图）。
2. **B1**：底栏最外侧按钮的实际切角程度（§4.2 给的是中线处弦宽，具体切掉的部分取决于文案宽度）。
3. **A3**：`btn_share`/`btn_sub`/`refresh_btn`/`btnFull` 在圆屏下的实际落点。
4. **C1**：方屏开岛后标题≈9 汉字的实际可读性。

这四条都是"看一眼就能定"的，建议在同一台圆屏设备上一次性走完：首页多选态 → 本地列表（`btnMultiSelect` 是否消失）→ 缓存页 → 播放器界面页 → 图文动态（`btn_share`）→ 私信页 → 打开灵动岛再看一遍首页。

## 9 实施状态（26.12.11 晚，A 方案已落地）

用户拍板选 **A 方案**（顶栏「两行限宽」+ 底栏「弦内避让」，设计稿在 `design/watch-bars/`，已 gitignore）。下面是 §6 清单逐条落到哪了——**改了的写代码位置，没改的照旧**。

| 编号 | 状态 | 落点 |
| --- | --- | --- |
| A1 | **已修** | `BaseActivity.setRound()`（`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt:498-532`）：标题摘掉 `START_OF`/`END_OF`、改 `CENTER_HORIZONTAL` + `WRAP_CONTENT`，限宽交给 `maxWidth = RoundGeometry.fitWidthPx(屏宽, 116dp, 标题行高度)`；180dp 表盘上 19dp 深处弦宽 110dp，所以块宽 = 110dp。`maxLines=1` + `ellipsize=END` 原本就有（`:468-469`），以前不生效是因为宽度不限。 |
| A2 | **已删** | 原 `:451-453` 那两行 `paddingH = 屏宽×18%` / `paddingV` 与它们的 `setPadding` 一起删掉——它们从来被后面的 `setPadding(0,0,dp2px(5f),0)` 覆盖。 |
| A3 | **部分** | 新增 `BaseActivity.hasTopbarRightSibling()`：顶栏里除标题与时钟外还有可见子 View（`btn_share`/`btn_sub`/`refresh_btn`/`btnFull`）时，标题块宽再减 `ROUND_TITLE_SIBLING_DP=48dp`。**按钮本身仍未排版**，它们大多贴着圆圈边缘被裁（§8.3），需要真机定案。实测 `SettingPlayerUiActivity`：`wanted=119 max=119 sib=true`，标题框 `[100,33][219,66]`、`btnFull` `[208,0][306,37]`——两者在 y 33..37 有 4px 纵向重叠，肉眼是否压字属 L2。 |
| A4 / A5 / A6 | 未动 | 与 A 方案无关（A4 是 4 份时钟缺样式，A5 是 `activity_setting_player_ui` 无时钟，A6 是 `activity_player` 自有顶栏）。 |
| B1 | **已修 6 个宿主** | 新增 `app/src/main/java/com/RobinNotBad/BiliClient/ui/widget/RoundBottomBar.kt` 的 `inset()`：圆屏下把通栏底栏左右内缩到「**栏身中线**所在高度的弦宽」，并把纯色背景换成两端 10% 渐隐（`FadeDrawable`）。接线：`LocalListActivity`、`BangumiCacheActivity`、`MultiPageCacheActivity`、`DownloadListActivity`、`HistoryActivity`、`FavoriteVideoListActivity`。方屏一律 `return`，行为与改动前完全一致。 |
| B2 | **已修（圆屏）** | `RoundBottomBar.Overflow`：按「中线弦宽 − 3dp 侧内边距」算预算，量每颗按钮的自然宽度，超出就少留一颗、其余进 `⋯`（`TerminalDialog.menu`，菜单项直接 `performClick()` 原按钮，不复制任何业务判断）。180dp 表盘实测：平态留「多选 / 排序」+ ⋯，多选态留「退出 / 操作」+ ⋯。 |
| B4 | **已修** | 缓存页两份布局走 B1 那套 `inset()`。 |
| B3 / B5 / B6 / B7 / B8 | 未动 | 分别在 `activity_device_video`、私信页、`SettingPlayerUiActivity` 的 `cardPanel`、旧版短视频、更新页——与顶/底栏 A 方案不同源。 |
| C1 | 未动（开关未开） | `IslandPolicy.FEATURE_ENABLED = false` 是当前默认，灵动岛全局不接管；`TopbarIsland.nudgeTitle()` 已改成「按胶囊宽度算出下沉距离、再把标题推到胶囊下沿 +3dp」，开关一开即生效。 |

### 9.1 新增的两个纯几何工具

- `app/src/main/java/com/RobinNotBad/BiliClient/util/view/RoundGeometry.kt`：`chordWidthPx(直径, 距该边距离)`（`w = 2√(r² − (r−d)²)`，向下取整）、`distanceForWidthPx`、`fitWidthPx`。
- 单测 `app/src/test/java/com/RobinNotBad/BiliClient/util/view/RoundGeometryTest.kt`：180dp 上 d=3/8/10/22/30 的弦宽分别是 **46/74/82/117/134**（设计稿里写 80/118 是未取整的值）。

### 9.2 圆屏模拟器实测（L1，可复现）

环境：`poc21`（Android 5.0 x86）+ `wm size 320x320` + `wm density 280` ⇒ 窗口 320×311px @1.75 ⇒ **183dp 宽**，`player_ui_round=true`。

| 观察点 | 实测值 |
| --- | --- |
| 顶栏整条高度 | 92px（改前 67px）：时钟 `[117,7][202,53]`、标题 `[108,58][211,92]`，标题按时钟底边下推（日志 `round>title pushed to 58`） |
| 顶栏标题限宽 | `max=194px`（= 110dp），无右侧按钮页面 `sib=false`；`SettingPlayerUiActivity` `max=119px` `sib=true` |
| 底栏（已下载页，平态） | 只留「多选 / 排序」+ `⋯`；内容占 x `78..242`，中线弦宽 186px、弦内区间 x `67..253` ⇒ **全部落在圆内** |
| 底栏（已下载页，多选态） | 只留「退出 / 操作」+ `⋯`（「全选」进 ⋯） |
| `⋯` 菜单 | 点开是 `TerminalDialog` 列表，条目点下即触发原按钮的 `performClick()` |

### 9.3 仍要靠人看的

见 §8 四条（现在只剩 A1 的长标题实际省略效果、A3 右侧按钮落点、C1 开岛后的可读性需要真机），另外新增的底栏在**缓存页 / 下载列表 / 历史 / 收藏夹**四种宿主上的观感也只在这台模拟器上验过几何、没验过真机。完整勾选单见 `docs/review/l2-pending.md` §EH。
