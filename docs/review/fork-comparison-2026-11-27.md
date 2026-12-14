# 兄弟分支对比报告（2026-11-27 增量版）

> 承接 `docs/review/fork-comparison-2026-11-20.md`。上一版把三个兄弟仓的差距收成 R1–R19；
> 本版只做增量：把 cyq114514/Re-BiliTerminal 在 11-13 之后新推的 83 个提交逐条核到我方源码，
> 给出「确实缺、可照抄」与「我们已有、别重造」两张某坐标的表，并按可执行批次排期。
>
> 采集口径：三仓均为 `depth=50` 浅克隆，基线时间 2026-11-27；
> 我方工作树为 `main` @ `b5104d87`（1223 个提交、670 个类）。
> 本文所有坐标都是实测行号，行号会随代码漂移，改前请重新 grep 定位。

## 0. 一句话结论

11-13 之后三家兄弟仓里**只有 cyq 一家还在推进**（v1.4.2 / 11-22，83 个提交），
而这 83 个提交**没有一个是新功能大类**：约 55 个是崩溃与卡顿修复、约 10 个是播放器视觉换肤与圆屏安全区、
约 18 个是工程基建（JVM 单测、多屏冒烟、发版门禁）。

逐条核到我方源码后：**7 项是真空白或明显弱于 cyq（全部 S 级，一天内可完成）**，
**6 项我们已有且多数更细**（圆屏布局、Glide 判活、opus 链接卡片、搜索防抖、推荐凭证、无极调音），
**4 项继续判死**（第三方番剧源、主题包生态、API<26 命名分组、作者署名彩蛋）。

## 1. 三仓基线（2026-11-27 实测）

| 仓库 | HEAD | 末次提交 | 版本 | 类数 | 11-13 后新提交 |
| --- | --- | --- | --- | --- | --- |
| 我方 zisekongling/BiliTerminal-RE | `b5104d87` | 2026-11-27 | 按 `appVersionDate` 派生 | 670 | — |
| jiabenguiyin/BiliTerminal-Revival | `60d4559` | 2026-11-04 | 1.2.4 | 384 | 0 |
| PianoEthan/BiliTerminal | `3a6083e` | 2026-11-07 | 3.1.3-Qx | 319 | 0 |
| cyq114514/Re-BiliTerminal | `040f28e` | 2026-11-22 | 1.4.2 | 475 | 83 |

结论：**Revival 与 PianoEthan 已经是静止参照物**，它们能提供的差距清单在 11-13 版已经穷尽（R1–R19 里的
表冠缩放、列表内搜索、M3 配色、双背景图等全部出自这两家）。本版不用再翻这两家。

## 2. cyq 的 83 个提交是什么性质

三个桶，按对「手表端稳定性」的含金量排序：

1. **崩溃与基础缺陷批（主体）**：`a26c03c`（1.3.9 崩溃批次，20 文件 / +1290 行）、
   `c6ce1c4`（MD5 补零）、`ca4cbea`（收藏回调 NPE）、`9c03c98`（自动检查更新开关失效）、
   `2213384`（1.4.0 补发：开屏闪帧 / 菜单红点 / 播放器加载态与弱网）、
   `6c6339e` 与 `191c108`（反馈批次）、`3d58262` 与 `576aa49`（搜索页头部防抖与合并）、
   `2181bc0`（自定义主题色跟随）、`bdb16ac`（性能审计 8 项）、`d9d841f`（老设备 TLS 回移 + 反代 404 不短路）。
2. **播放器视觉换肤与圆屏安全区**：`7f24e0f`、`71ce02f`。
3. **工程基建**：`bcae7ca`（JVM 单测体系）、`a5477ce`（多屏 UI 冒烟）、`b156b38`（发版 P0 门禁）。
   这一桶值得借鉴思路，但我们已有自己的 L0/L1/L2 三级验证规矩（见 `docs/agents/testing.md`），不照搬。

## 3. 表 A：我们确实缺 / 弱于 cyq 的（可移植）

七条，全部 S 级。每条给「我方现状坐标 → cyq 写法 → 为什么值得抄 → 移植要点」。

### C1 弹幕屏蔽词归一化（S，纯函数，可单测）

- **我方**：`app/src/main/java/com/RobinNotBad/BiliClient/player/DanmakuBlockWordPolicy.kt:68` 判定侧只做了
  `raw.lowercase()`，`:91-94` 解析侧只做了 `token.trim()` + `word.lowercase()`。
- **cyq**（`e908d3a`，实现在 `PlayerActivity.java` 内联）：新增 `normalizeDanmakuText`——
  `Normalizer.Form.NFKC` 折叠全角半角（`７８`→`78`）→ 剥掉变体选择符与键帽包裹符
  （`\uFE0E` / `\uFE0F` / `\u20E3`，即 `7️⃣`→`7`）→ 去掉所有空白与 `\u200B` / `\u00A0`（`7 8`→`78`）→ 小写；
  **关键词与弹幕两侧同规则**，`contains` 语义不变。归一化抛异常时退回原文匹配。
- **为什么值得抄**：我们自己刚移植的屏蔽词（G01）在「全角 / 键帽表情 / 夹空格」三类变体下会逃逸，
  而这正是 cyq 从用户反馈里拿到的原话（「屏蔽 78 拦不住长串 78」）。归一化是纯函数，能直接补 JVM 单测。
- **移植要点**：在 `DanmakuBlockWordPolicy` 里加私有 `normalize(s: String): String`，
  `:68` 改成 `val lower = normalize(raw)`，`:94` 改成 `out.add(normalize(word))`，
  注意 `:93` 的长度截断要在归一化**之后**做。

### C2 AsyncLayoutInflaterX 在低版本强制主线程（S）

- **我方**：`app/src/main/java/com/RobinNotBad/BiliClient/util/AsyncLayoutInflaterX.java:50` 只判断
  `SharedPreferencesUtil.getBoolean(ASYNC_INFLATE_ENABLE, true)`，默认走线程池，**没有版本闸**。
  我方 `app/build.gradle:86` 是 `minSdk 19`（26.11.23 恢复 4.4）。
- **cyq**：`util/AsyncLayoutInflaterX.java:54` 用 `Build.VERSION.SDK_INT >= Build.VERSION_CODES.M` 才走异步，
  API<23 一律回主线程同步 inflate。
- **为什么值得抄**：Android 5.x 上后台 inflate 与主线程并发克隆 `StateListAnimator` 会撞
  `AnimatorSet.clone` 共享的 `Node.mTmpClone`，直接 NPE。我们 4.4/5.x 用户真实存在（minSdk 19），
  且 `BaseActivity.kt` 有 9 处引用这个类。
- **移植要点**：就在 `:50` 的 if 里加 `Build.VERSION.SDK_INT >= 23 &&`；连带把 `ToolsUtil.applyPressScale`
  的 API 门槛从 21 抬到 23（cyq 同批改动，我方对应位置需 grep 确认）。

### C3 BaseActivity 兜住 ActivityNotFoundException（S，覆盖面最大）

- **我方**：`app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt` **没有覆写任何**
  `startActivity*`（只有 `PageMotion.apply` 在 `:228` / `:716` / `:738`）。
  全仓 `ActivityNotFoundException` 只有 22 处零散 try/catch，**外面还有一批裸调**：
  `util/LinkUrlUtil.java:151`、`util/ShareSheet.kt:90`、`util/UpdateManager.kt:666`、
  `api/PlayerApi.java:728` / `:769`、`activity/DownloadActivity.kt:333`。
- **cyq**：`activity/base/BaseActivity.java:1126` / `:1136` / `:1146` / `:1156` 四个覆写
  （`startActivity`、`startActivity(intent, options)`、`startActivityForResult`、带 options 版）全包
  `try/catch (ActivityNotFoundException e)`，`:1176` 统一 `MsgUtil.showMsg("这台设备没有可用的选择器/应用")`；
  **只接 ANFE，SecurityException 与业务异常照抛**。
- **为什么值得抄**：这是同一类线上问题的系统性解法。我们其实已经被这个问题咬过一次——
  `activity/user/EditProfileActivity.kt:70-75` 的注释写着「部分手表 / 定制 ROM 的系统相册不声明
  `ACTION_PICK`，点击即抛」，`util/WeiseMarket.kt:134` 也记着 26.11.16 的 `ACTION_VIEW` 线上问题。
  我们是一处一处补的，cyq 是在基类上一刀切掉。
- **移植要点**：四个覆写放 `BaseActivity.kt` 末尾；文案进 `strings.xml`；
  顺手把 `LinkUrlUtil` / `ShareSheet` / `UpdateManager` / `PlayerApi` 里已有的零散 try/catch 保留（不冲突）。

### C4 播放通知量化（S，手表续航）

- **我方**：`app/src/main/java/com/RobinNotBad/BiliClient/service/PlaybackService.kt:82`
  `REFRESH_INTERVAL_MS = 1000L`；`:392` 每个 tick 直接 `notifyManager.notify(...)`；
  `:433` 通知正文是 `"${formatTime(position)} / ${formatTime(duration)}"`；`:439` 还带 `setProgress`。
  → 后台播放时**每秒一次 binder + 完整通知重建**。
- **cyq**：`service/AudioPlayerService.java:1374-1415` 先把位置量化成 `positionBucket = positionMs / 10000`
  再生成 `notificationSnapshot()`，**与上次快照相等就直接 return 不 notify**；`:92` 的刷新节奏是 2 秒一次。
- **为什么值得抄**：手表 300mAh 级别的电池上，1Hz 的通知重建是实打实的耗电与唤醒；这也是我们
  `outputs/perf-audit-2026-11-23.md` 那一轮没覆盖到的点（那份审的是播放与网络，没审通知）。
- **移植要点**：给 `PlaybackService` 加 `lastSnapshot` 字段 + `notificationSnapshot()`（把 position 按 10 秒整除，
  或干脆对 `formatTime` 的秒位做整除）；`:392` 前加相等即跳过。**不要**改 `:380` 的 timer 周期本身，
  位置文本量化后 1 秒一跳已经不会触发重建。

### C5 崩溃上传的 .inflight 认领（S）

- **我方**：`app/src/main/java/com/RobinNotBad/BiliClient/util/CrashReporter.kt:145` `prepare` → `:155`
  `PendingCrashStore.save`；`:175` `upload` → `:192` `rewrite` → `:203` `delete`；
  `:222` `retryPending` 冷启动补传。**没有认领机制**：同一条崩溃若同时被 `upload` 与 `retryPending` 拿到，
  会各 POST 一次（cyq 那边线上抓到 4 对亚秒级重复）。
- **cyq**：`util/CrashUploader.java` 用同目录 `rename` 到 `.inflight` 做**原子认领**，
  `recoverStaleInflight` 10 分钟回收进程中途死亡留下的认领；补发从「首条失败就 break」改成逐条计次到上限。
- **为什么值得抄**：重复上报会污染我们自己的崩溃看板（服务端按条计数），也让「某版本崩溃率」虚高。
- **移植要点**：`PendingCrashStore` 加 `claim(file): File?`（rename 成 `<name>.inflight`，失败返回 null），
  `upload` 与 `retryPending` 都先认领再发，发完删；启动时扫一遍超过 10 分钟的 `.inflight` 回收。

### C6 动态页世代守卫（S）

- **我方**：`app/src/main/java/com/RobinNotBad/BiliClient/activity/user/info/UserDynamicFragment.kt`
  只有 `:103` `adapter?.notifyItemRangeInserted(...)` 与 `:123` `removeDynamicFromList(...)`，
  刷新时没有在途请求的世代标记。
- **cyq**：`UserDynamicFragment` 加 `loadGeneration`（refresh 自增，回调里比对不等就整批丢弃）+
  「换 adapter 引用而不是 `clear()` 旧列表」；空态改成列表末尾占位不清整页；
  加载更多要 adapter 身份与 `recyclerView.getAdapter()` 双守卫。
- **为什么值得抄**：这修的是 `RecyclerView Inconsistency detected`（cyq 线上 3 例）与 `adapter == null` NPE。
  我们自己也收过「动态页滑动闪退」类反馈，属于同一族。
- **移植要点**：加 `private var loadGeneration = 0`，`refresh()` 里 `++loadGeneration` 并捕获局部副本，
  回调第一行 `if (gen != loadGeneration) return`。

### C7 进程退出原因采集（M，可后置）

- **我方**：全仓 **0 命中** `ApplicationExitInfo` / `getTraceInputStream`。
- **cyq**：`util/ExitReasonCollector.java`——API30+ 读 `ApplicationExitInfo.getTraceInputStream()`
  （gzip 嗅探，128KB / 2s 预算，文本或 tombstone base64），按 `(ts, reason, process)` 去重，
  水位用 `commit()` 同步落盘，`sanitizeTrace` 脱敏包名与外部存储路径。
- **价值**：能回答「App 自己没了」到底是 OOM、系统低内存杀、还是我们自己的 `System.exit`。
  这是目前我们崩溃链路（`ErrorCatch` / `CrashTrail` / `CatchActivity`）完全看不到的一段。
- **成本**：新文件约 300 行 + 上报字段口径 + 服务端要能收，判 M，本批不排。

## 4. 表 B：我们已有或更细，不要重造

| # | 项 | 我方坐标 / 证据 | 与 cyq 的关系 |
| --- | --- | --- | --- |
| B1 | 圆屏安全区与播放器布局 | `activity/player/PlayerActivity.kt:1787`（`screen_round` 固化进控制器构造参数）、`:1839`、`:8098`（重摆后按钮保留）、`:6719` / `:7658`（圆屏弧形进度与高能曲线共用数据） | **我方更细**。cyq `71ce02f` 只是换肤时重算了一次安全区 |
| B2 | Glide 判活 | `util/GlideUtil.java:101` / `:113` / `:127` 三入口都有 `canLoad(view)` | 等价。cyq 另外加了个 `requestRaw`（外站原图不拼 CDN 后缀），我们暂时没有外站原图需求 |
| B3 | opus 链接卡片（段落类型 6） | `model/OpusParagraph.java:30` `TYPE_LINK_CARD = 6`（注释「可能为投票」） | 已对齐 cyq `37c6d2c` |
| B4 | 搜索页输入防抖 | `activity/search/SearchActivity.kt:283` / `:318`（300ms + `removeCallbacks`）、`:81` 注释已说明「已派发的请求取消不掉」 | 等价于 cyq `3d58262` / `576aa49` |
| B5 | 推荐接口带登录凭证 | `api/RecommendApi.java:61` 走 `x/web-interface/wbi/index/top/feed/rcmd`，`:73` `ConfInfoApi.signWBI(url)` | 已对齐 cyq `0d94151` |
| B6 | 音量长按无极调音 | `activity/player/PlayerActivity.kt:4885` 声明，`:5935-5946` 短按 `changeVolume`、长按 `showVolumePanel` | cyq 那个 StackOverflow（Java 匿名类里未限定调到自己）**在我们这里不成立**：我们是 Kotlin lambda，`showVolumePanel()` 解析到外层成员 |
| B7 | 图片选择 | `activity/ImagePickerActivity.kt` 内置选图页 + 系统选择器兜底；`EditProfileActivity.kt:70-75` 已记录 `ACTION_PICK` 在手表 ROM 上抛 ANFE 的教训 | 比 cyq 的 `PickImageUtil.launchSafe` 更彻底（我们是自绘页），**但只覆盖选图，不覆盖选视频/外部打开**，所以 C3 仍然要做 |

## 5. 表 C：继续判死 / 不移植

| 项 | 理由 |
| --- | --- |
| cyq 第三方番剧源体系（`source/` 44 文件） | 与 https 明文白名单红线（R6）直接冲突；只值得抄 `SourceManager` 的「源=纯数据+规则」设计，不抄实现 |
| PianoEthan `.btheme` 主题包 / `ThemeApplier` 832 行 | 与我们的静态 XML + `recreate()` 换肤方式冲突，等于重写整个外观层 |
| Revival ExoPlayer 二引擎 / WebView 代理外壳 / 自建中继热配置 | 体积与风控双重代价，手表端无收益 |
| cyq `SafeRegex` 命名分组（API<26 走 `group(int)`） | 只服务第三方源体系，我们不移植则无关 |
| cyq 搜索彩蛋×2（`Clannad` / `利兹与青鸟`） | `e908d3a` 的判定条件是 `str.contains("你滴勋宗")`——**作者个人署名彩蛋**，与我们无关 |
| cyq `PlayerSentinel`（崩溃后自动重进播放器） | 11-20 的 R2 仍在，涉及「重进策略 + 定位」的产品口径，未列入本批 |

## 6. 排期建议

**第一批（S，一条提交一件事，L0 通过即推 main）**

1. C1 屏蔽词归一化（纯函数，先补单测）
2. C4 播放通知量化（手表续航，改完可 L1 用 `dumpsys notification` 数次数验证）
3. C2 inflate 版本闸（一行判断 + `applyPressScale` 门槛）
4. C3 BaseActivity ANFE 兜底（覆盖面最大，文案进 `strings.xml`）
5. C5 上传认领（`PendingCrashStore` 加 `claim`）
6. C6 动态页世代守卫

**第二批（需设备或服务端配合）**

7. C7 进程退出原因采集（M，要定上报字段）
8. 选项：把 C3 的兜底文案做成可配置（手表上 toast 很短，可能需要走 `TerminalDialog`）

**第三批（承接 11-20 的 R 清单，与本批不冲突）**

R7 私信昵称头像直取（S）、R5 列表内搜索（S-M）、R17 启动首页可选（S）、R10 全局未读红点（S）、R9 动态角标刷新（S）。

## 7. 待拍板

1. **第一批六条是否全做**？推荐全做——都是 S，且都是「线上稳定性 / 续航」，不改变任何用户可见交互。
2. **C3 的兜底文案怎么呈现**？`MsgUtil.showMsg` 一行 toast 最省事，但手表上 toast 容易被忽略；
   要不要改走 `TerminalDialog` 的提示弹窗（更显眼，但多一次点击）。
3. 11-20 §6 四条（举报做不做、听歌模式四个前置、SAF、表冠缩放口径）**仍等你定**，本批不动。
4. 本报告是否同时更新 `docs/review/fix-progress.md`，并把 11-20 版标记为「已被本版增量覆盖」？
5. C7（退出原因采集）要不要现在就排——它需要服务端能收新字段，属于跨仓动作。

## 8. 证据与坐标索引

- 兄弟仓克隆：`outputs/siblings/jiabenguiyin_BiliTerminal-Revival`、
  `outputs/siblings/PianoEthan_BiliTerminal`、`outputs/siblings/cyq114514_Re-BiliTerminal`（均 `depth=50`）。
- cyq 关键提交：`a26c03c`（崩溃批次）、`e908d3a`（屏蔽词归一化 + 本地视频入口 + 彩蛋）、
  `7f24e0f` / `71ce02f`（换肤与安全区）、`bdb16ac`（性能审计）、`bcae7ca`（单测体系）。
- 我方坐标：`player/DanmakuBlockWordPolicy.kt:68,91-94`、`util/AsyncLayoutInflaterX.java:50`、
  `activity/base/BaseActivity.kt`（无 startActivity 覆写）、`service/PlaybackService.kt:82,392,433,439`、
  `util/CrashReporter.kt:145,155,175,192,203,222`、`activity/user/info/UserDynamicFragment.kt:103,123`。
