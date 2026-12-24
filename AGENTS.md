# AGENTS.md

本文件是**每次会话都该读的最小约束与索引**。细则按领域拆到 `docs/agents/`：**做到哪块就读哪份**，别在这里重复展开。

## 语言约定

**与用户交流、代码注释、文档一律中文。**

## 多提问

**先问清楚再动手**：问一句几秒钟，猜错要返工一轮。下面这些岔路口先停下来问用户：

| 该问的情形 | 长什么样 |
| --- | --- |
| 需求有歧义 | 一句话能读出两种做法；没说清改哪个页面 / 哪个 flavor / 哪个版本 |
| 取舍是主观的 | 文案措辞、交互手感、功能放哪个入口、旧行为留不留 |
| 动作不可逆或对外 | 删代码删文件、改清单与网络白名单、发版、向第三方仓库提交、动 `private/` |
| 影响面看不全 | 会牵连多处调用或多个 flavor；代码与文档冲突、分不清该信谁 |
| 只有人能判 | L2 人工验收项（看画面 / 听声音 / 判手感），替用户拍板不如问一句 |

**怎么问**：一次问全，不挤牙膏；每题给 2–3 个具体选项，标出推荐哪个和理由，让用户一句话就能定；能自己查的（源码、文档、`git log`）先查完，提问时把查到的结论一起写上。

需求已明确、只剩动手的活（改文案、跑测试、修编译错）直接做——提问留给上面那类真岔路口。

## 先读架构地图（按 § 查，别整份读）

`docs/architecture-map.md` 实测 **425,607 字节 / 2,324 行 ≈ 12.3 万 token**（26.11.24 复核）——整份读完就是十二万 token 量级，一次任务里绝大部分是浪费。按下面这张表只读你需要的那几节（行号是 26.11.24 复核值，文件改版后仍会漂移，对不上就用 `grep -n "^## N\."` 重新定位）：

| 你要干什么 | 只读这几节 | token |
| --- | --- | --- |
| 第一次进仓库、要搞清分层 | §1 `10–198` + §10 `2317–2324` | ≈7.3k |
| 新增页面 / 改列表 / 改 UI 模板 | §8 `1705–2126` + §3 `246–326` | ≈17.0k |
| 改 API 解析 / 找某接口在哪个文件 | §9 `2127–2316` + §6 `387–698` | ≈23.4k |
| 改播放器 / 弹幕 / 下载 | §7.4 `737–830` + §7.27 `1159–1208` + §7.51 `1486–1501` + §7.54 `1525–1537`（动亮屏 / 顶栏再加 §7.52 `1502–1509`、§7.53 `1510–1524`，+1.8k） | ≈15.0k |
| 撞到某个具体坑 | 先 `grep -n "关键词" docs/architecture-map.md` 命中单个 `§7.x` 再读 | 1–3k |

三条铁律：

- **§7 是坑点库，不是必读章节**：`699` 起至 §8 之前（行号会随增补漂移，用 `grep -n "^### 7\."` 定位）、81 个 `### 7.x`、≈7.4 万 token，**永远不要通读**，用 grep 定位到那一节。
- **`§9` 末尾三节（7.56 收藏夹管理页 / 7.57 播放器内切 1080P / 7.59 外置卷 FileProvider，`2237–2292`，≈6.4k token）是误放在那里的坑点**，不是 API 映射——读 §9 读到 `2127–2316` 就够，那三节按坑点单独 grep（文内两处已标交叉引用）。
- **`docs/review/fix-progress.md` 平时只读 §1 + §2**（§1 `19–1682` ≈20.7 万、§2 `1683–1978` ≈2.9 万）；`§3` 起 `1979–3661` 行是历史流水（≈12.6 万 token），§4 / §5 在 `3662–3807`，只有要查「某轮改动到底怎么改的」才按关键词 grep 进去。

其他参考：`docs/README.md`（文档总索引）、`bilibili-API/`（B 站接口文档快照，**197 份 / 5.5MB，按接口名 grep 单份，别通读**）、`docs/bilibili-api-notes.md`（接口与风控常识，改 API 前读）、`docs/FEATURES.md`（用户可见功能总表，≈3.4 万 token，按章 grep）、`docs/superpowers/specs/`（功能设计文档，只读与你这次改动相关的那一份）、`docs/tutorial-system-redesign.md`（教程系统重做中——**改教程前先读它**，全份仅 2.4k，可以整读）。**`docs/archive/` 里全是历史资料，记录的是当时、不是现状**，别照着它改代码。

**本机还有一份不在版本库里的历史索引**：`.local/session-history/`（`.gitignore` 的 `/.local/` 已覆盖，公开仓里没有这个目录，没有就跳过）。里面是 2026-10-20~11-22 那轮长会话的**用户原话时间线 + 拍板规则表**，源数据是 134 MB 的 `events.jsonl`。要查「某个决定 / 某条规矩当初是怎么定的、为什么这么定」时**先翻它**，比 grep 全量事件流便宜；它记的是当时的判断，与现状冲突时仍以活文档和源码为准。

## 分册索引（按"我正在做什么"读）

| 你正在做… | 读这份 |
| --- | --- |
| 写界面 / 列表 / 菜单 / 设置 / 弹窗 / 文案 | `docs/agents/dev-conventions.md` |
| 动清单、网络域名、备份、调试入口 | `docs/agents/security.md` |
| 加/改「不进公开仓库」的功能（`private/`、`OptionalFeatures` 门面、发版注入） | `docs/optional-features.md` |
| 构建 / 单测 / 装包 / 遇到构建怪错误 | `docs/agents/build.md` |
| 发版 / 更新日志 / Release 说明 | `docs/agents/release.md` |
| 准备提交、准备说"应该没问题" | `docs/agents/workflow.md` |
| 写 run_code / 读文件 / 改文件报了错 | `docs/agents/agent-tooling.md` |
| 改完要验证、想上模拟器、判断这条测试该不该交给人工 | `docs/agents/testing.md` |
| 改 API 解析 / 播放器 / 弹幕 / 下载等易踩区 | `docs/agents/pitfalls.md` |
| 收尾（改文档、跑 markdownlint） | `docs/agents/docs.md` |

## 项目概况

- RE:哔哩终端（ReBiliClient），第三方 B 站**手表**安卓客户端，`main` 分支。
- 典型 vibe coding 产物：代码大量由 AI 生成。**改动前先读源码核实，注释和文档都可能是错的。**
- 版本号按 YY.MM.DD，分**稳定 / 测试 / 实验**三通道：`app/build.gradle` 里只手写 `appVersionDate`，`versionCode` / `versionName` 全部由它派生（命令行 `-Pchannel=stable|beta|exp`、`-Pseq=N`）。口径与发版规则见 [`docs/version-channels.md`](docs/version-channels.md)，**改版本号规则先改那份文档**。

## 架构（三条与直觉相反的）

1. **入口是 `BiliTerminal.kt`**（26.09.10 由 `BiliTerminal.java` 迁移而来）。原 `BiliTerminalApp.kt` 已于 26.10.02 整体删除——它从未被实例化，只因 `SplashActivity` 的 UETool 逻辑引用其静态方法而残留；那些方法与常量已移入 `BiliTerminal.kt` 伴生对象。全局 Context 取 `BiliTerminal.context`——它在 companion 里用 `@JvmField` 暴露成**静态字段**，所以 Java 侧仍是 `BiliTerminal.context` 的字段读法，Kotlin 侧按需 `!!`。
2. **没有 DI / Retrofit / ViewModel**——26.09.11 死代码清理后这已是**事实**而非"死依赖残留"：Hilt、Retrofit、kotlinx-serialization、Jetpack Navigation、protobuf-javalite、geetest sensebot、asynclayoutinflater、cardview、lifecycle-viewmodel-ktx 等**已全部从 `app/build.gradle` 移除**，`ksp` 与 `kotlin.plugin.serialization` 两个插件也一并去掉。原先 24 个空目录（`di/`、`network/`、`data/`、`ui/base` 等）已删除。新功能写进 `api/` + `activity/`，沿用静态方法 + `org.json`。
3. **只有一条链**：`activity/` → `api/`（全同步阻塞）→ `util/` → `model/`。导航由 `MenuActivity.btnNames` + `util/MenuConfig.kt` 决定。

## 每个改动都守

- **先定位再读**：找文件用 `glob` / `grep`，不凭记忆拼路径；`edit` 前先 `read`，锚点撞重复就扩上下文。细则见 `docs/agents/agent-tooling.md`。
- **run_code 一次只做一件事**：查就只查、改就只改、构建就只构建；用 `return` 回结构化值，长输出截断。
- **超过 30 秒的活一律后台**：`bash` 起后台 job，期间做别的，回来收 `job_output`；不许 sleep 轮询。
- 网络请求包在 `CenterThreadPool.run { }` 里。
- **小步提交**：改动切成能独立验证的小步（`assembleDebug` + 相关单测通过）再做下一步，别一次堆大量改动。**做完自己 commit + push 到 `main`**，不等催；commit message 与 co-author 格式见 `docs/agents/workflow.md`。**例外**：动到私有功能 / 开源边界的改动（新增或搬迁逆向产物、改 `private/` 机制、清公开侧残留）**开分支开发、最后交 PR**，见下一节。
- **改完必须验证，不许只说"应该没问题"**，分三级（细则、预算、止损与交接单模板见 `docs/agents/testing.md`）：
  - **L0 静态**：每个改动都做——`assembleDebug` + 相关单测绿。只证明纯函数没写错，**不证明功能能用**。
  - **L1 设备可观测**：结论能用**文字/数字读出来**时做（日志原文、控件树文字与 bounds、落盘文件结构、HTTP 状态码），用 Debug 包 + `adb`/调试桥跑；**两轮上限，每轮 ≤10 分钟**，测不出来立刻止损写交接单，别反复试。
  - **L2 人工验收**：结论只能靠**看画面 / 听声音 / 判手感 / 主观取舍**时，**不要自己上模拟器硬试**——写交接单交给人，并在 `docs/review/fix-progress.md` 记「未验证：<项>」。
- **不许攒交接单**：需要人测的改动提交后立刻给交接单，别攒到发版前一次堆几十条。
- 用户可见文案一律进 `app/src/main/res/values/strings.xml`（写法与纯函数例外见 `docs/agents/dev-conventions.md`）。
- **界面设计稿进 `design/`（已 gitignore）**：可交互 HTML 预览、原型、截图与配套的文字 spec 草稿（短视频播放器、播放器界面重设计那类一整套）都写这里，不进版本库；定稿后的取舍 / 验收口径 / 踩到的坑回迁 `docs/` 的活文档。
- 不轻易引入新第三方库；**一切功能优先考虑手表端**，手机等设备只是顺便适配。
- **改完同步文档**：修 bug / 关待办 → `docs/review/fix-progress.md`；改架构 / 基建 → `docs/architecture-map.md`；新增用户可见功能 → `docs/FEATURES.md`；接口 / 风控结论 → `docs/bilibili-api-notes.md`；本文件描述的内容变了 → 改对应分册。改任何 `.md` 后跑 `npx --yes markdownlint-cli2 "*.md" "{docs,.dsh,scripts,ledger}/**/*.md" "private/**/*.md" "!docs/archive/**"`，**要求 0 错误**（范围口径、`bilibili-API/` 为何排除、规则豁免见 `docs/agents/docs.md`）。
- **「同步上游 / 拉取上游」默认同时同步 `private/`**：用户说同步上游时，除了 `git fetch upstream` 并合并 `upstream/main`，还要 `git -C private fetch origin` 再把 `private/` 快进到 `origin/main`（只做快进；私有仓有本地提交、分叉或未提交改动就停下报告，不强行合并）；两边的同步结果一起汇报。

## 安全红线（常驻摘要，细则见 `docs/agents/security.md`）

- 新增 Activity 一律 `android:exported="false"`；Release 包全应用**只有 4 个导出组件**——3 个 Activity（`SplashActivity`、`GetIntentActivity`、`ExternalVideoActivity`）加 1 个无障碍 Service（后台播放保活，26.12.08 起；无障碍服务只能由 `system_server` 跨 UID 绑定，且被签名级权限 `BIND_ACCESSIBILITY_SERVICE` 保护）。各自理由见 `docs/agents/security.md`，**别照着给别的 Service 开 exported**。
- 只走 https；明文域名白名单只放行 `bilibili.com` / `hdslb.com` / `bilivideo.com` / `afdiancdn.com`，加域名要写原因。
- `android:allowBackup` 保持 `false`，并保留主清单的 `tools:replace="android:allowBackup"`。
- 调试页只进 Debug 包，入口用编译期常量 `BuildConfig.DEBUG` 包住；Debug 包的外部可达组件必须挂 `android.permission.DUMP`。
- 调试开关必须"改完即生效"（统一走 `BiliTerminal.applyLogSwitches()`）。

## 私有功能仓库（不进开源）

本机还有一份**不公开**的私有功能源码仓库 `zisekongling/BiliTerminal-RE-private`（private）。
它不属于 GPL 发布内容，也不随公开仓库分发；公开仓库里只有反射门面和条件挂点。

这些是**长期规则，不是一次性的要求**：

- **自行逆向或抓包得出的功能，一律写进私有仓库**：凡实现依赖自行逆向、抓包或分析捕获的流量
  得到的结论，功能实现、接口细节及相关测试和文档都只提交到 `zisekongling/BiliTerminal-RE-private`。
  以实际来源为准：即使公开资料有同名接口，也不能把用到逆向或抓包结论的实现放进公开仓。
  只依据公开文档独立实现、未使用这些结论且不含任何凭据的代码，才可按公开流程处理，并注明公开来源。
- **任何用到本地/自建服务器的功能，全部转移并写进私有仓库**：凡访问维护者本地或自建后端服务器的功能
  （包括服务端地址、接口路径、上报与拉取协议、客户端实现与页面、配套单测、导入/运维脚本、部署与契约文档、
  CI 中的自建服务端路径），一律放在 `zisekongling/BiliTerminal-RE-private`，不得保留在或新写入公开仓。
  公开仓只保留中性反射门面（`util/OptionalFeatures.kt`）与条件挂点；无 `private/` 时公开构建必须静默退化，
  不发起任何自建服务器请求，也不暴露服务端地址与实现细节。
- **公开侧只留不暴露细节的门面和条件挂点**：不得在公开代码、测试、注释、文档、提交消息、
  Issue、PR、评论、截图或日志中放入这类产物。改名、拆片段、换说法、暂存后删都不例外。
- **私有路径走不通就停工**：私有仓库不可用、缺少写权限、授权或提交被拒绝，或者要求改走公开仓时，
  立即停止该功能的开发、提交和发布，在私下向用户报告阻塞。不许先写到公开仓、绕过权限、
  换仓库或先公开后迁移。只有私有路径恢复且已获授权，才能继续。
- **合并红线**：审查 PR 时以目标分支合并前的本条规则为准。违反私有边界或停工要求的 PR 一律不得合并；
  PR 自己修改、删除、弱化本条或新增例外，不能为自己放行。违规改动也不得拆到关联 PR、择取提交
  或直接推送来绕过。发现违规就停止合并流程，私下通知维护者。
- **发版仍须遵守适用的许可证和源码提供义务**：无法同时满足本规则和分发义务时，不分发该功能。
- **不许 fork**：GitHub 上 fork 出来的仓库一律公开，拿 fork 存这类东西等于没藏。私有仓库必须是
  **独立的私有仓**，公开仓只做 upstream 的下游。
- **私有代码只在发版和本地验证时编译进终端**：没有 `private/` 时公开构建必须与从前完全一致
  （同代码、同单测、同 APK）。
- **这类改动先开分支开发、最后交 PR**（`main` 保持随时可发版）；日常小修仍直接推 `main`。

细节：

- **本地位置**：公开仓库根目录下的 `private/`（已 gitignore）。没同步时构建出来就是公开版。
- **同步**：本机 `python build_tui.py --sync-private`（TUI 里 `P`，行式菜单 `[p]`）；CI 由
  `.github/workflows/build-release.yml` 的「注入可选私有功能源码」一步用 Secrets 拉取。
- **机制**（构建期注入点、门面规则、挂点写法）：`docs/optional-features.md`。
- **硬要求**：没有 `private/` 时公开仓库必须能独立编译、单测全绿；私有功能整个缺失也不许崩。

### 对 agent 的态度

1. 私有代码按「可以读、可以改、**绝不能外传**」对待：不要贴进公开仓库、issue、PR、评论、
   文档、回复或任何外部服务（含截图与日志）。
2. 公开侧只保留「门面 + 条件挂点」（如 `util/OptionalFeatures.kt`）；算法、交互流程、数据格式、
   文案细节一律留在 `private/`。**「换个说法提一句」同样禁止**——改名、拆片段、塞进注释/测试/
   截图都是变相公开。
3. 改私有功能就改私有仓库，与公开仓库分开提交；commit 格式与公开仓库一致
   （见 `docs/agents/workflow.md`），一条提交说清一件事。
4. 不许 `git add -f` 绕过 `.gitignore`；新增文件先判断它属于公开还是私有。
5. 私有功能的实测记录写私有仓库的 `README.md`，**不写**公开的 `docs/review/fix-progress.md`。
6. 拿不准来源或归属时，**先停止该功能的改动，再私下问用户**；确认前不要写入公开仓。

### 私有仓库的规矩

- 仓库根目录就是 `private/` 的内容：`manifest/`、`res/`、`src/main/java/…`、`keep.pro`、`README.md`。
- **只放源码**：截图、日志、APK、临时产物一律不进（放 `outputs/`，已 gitignore）。
- 默认分支 `main`。本机 `private/` 保留 `.git` 可以继续提交；CI 检出后立刻删 `.git`
  （token 不许留在磁盘上）。
- 同步只需要只读 PAT（细粒度，Contents: Read）；写权限只在用户自己的机器上。
- 硬约束：包名固定 `com.RobinNotBad.BiliClient.feature`；Kotlin 不自动解析父包的 `R`，
  用到资源必须显式 `import com.RobinNotBad.BiliClient.R`。
- 私有 Activity 默认 `android:exported="false"` + `android:screenOrientation="locked"`；**透明主题的页面
  不许声明 `screenOrientation`**——Android 8.0 起「非全屏不透明的窗口请求固定方向」会在 `onCreate` 直接抛
  `IllegalStateException: Only fullscreen opaque activities can request orientation`（26.11.28 控制台那批启动崩溃即此）。
- 私有类只被反射调用，R8 保留规则写在私有仓库的 `keep.pro` 里。

## 构建

**每次调用构建 / 单测工具前，先做两道检查再决定开不开跑**（26.12.09 起）——本机 32 GB，gradle daemon 4 G + kotlin daemon 2 G，两条构建并行就把余量吃光，硬上会撞成假编译错（`Not enough memory to run compilation`、`OutOfMemoryError: Java heap space`、`R.jar: 另一个程序正在使用此文件`），排查成本远大于等两分钟（实测见 `docs/agents/build.md`「环境坑」与「同工作区并发构建」）。`assembleDebug` / 单测 / 快筛 / `python build_tui.py` 都算一次构建，都受这条约束。

1. **看内存**：
   `powershell -NoProfile -Command '$os=Get-CimInstance Win32_OperatingSystem; "freeMB=" + [math]::Round($os.FreePhysicalMemory/1024)'`
   → 可用物理内存**低于 6 GB（≈两个 daemon 的配额）即为紧张**。
2. **看有没有别的构建在跑**（本机任一工作区、`outputs/worktrees/wt-*` 都算）：
   `./gradlew.bat --status` 里有 `BUSY` 的 daemon，或
   `powershell -NoProfile -Command 'Get-CimInstance Win32_Process | Where-Object { $_.Name -like "java*" } | Select-Object ProcessId,CommandLine'` 里出现 `GradleDaemon` / `GradleWrapperMain` / `KotlinCompileDaemon`。
3. **判定**：两项都干净才开跑；**内存紧张或已有构建在跑 → 不构建**，等旧的结束再开（自己的构建一律后台起、`job_output` 收，别人的靠第 2 步复查到没有构建进程为止）。等待期间别用「先跑个快筛试试」顶上——快筛同样是 gradle，一样抢那份内存。

```bash
./gradlew.bat :app:assembleDebug                 # 本地编译验证（两个 flavor 都编）；CI 也跑这一步
./gradlew.bat :app:testStandardDebugUnitTest     # 纯 JVM 单测（普通版）
./gradlew.bat :app:testCoexistDebugUnitTest      # 纯 JVM 单测（共存版，同源码）
./gradlew.bat :app:assembleRelease               # 正式包（R8 + ABI 分包，两个 flavor 都出）
```

单测任务名必须带 flavor 前缀（`testDebugUnitTest` 已不存在）；交互式构建 / 装包用 `python build_tui.py`；环境坑、缓存回放、增量编译坏掉、量体积与 APK 构成见 `docs/agents/build.md`。

## 原生库

`app/libs/{arm64-v8a,armeabi-v7a,x86}/` 是已提交的 `.so`，日常别动；重建需 NDK r21e（见 `rebuild_all.sh` 等脚本）。
