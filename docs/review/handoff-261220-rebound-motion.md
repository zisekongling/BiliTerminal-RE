# 交接单：非线性回弹动画（26.12.20，默认关）

## 一句话

新增一个默认关闭的「非线性回弹动画」开关：打开后给页面 / 弹窗的入场、可点击条目与按钮的按压、竖向列表到顶 / 到底的越界拖动加上带过冲的弹簧回弹；关掉即完全回到原行为。JVM 单测与两种 flavor 的 Debug 构建已绿，**动画观感与手感（L2）待人工验收**。

## 验收看哪里

- 人工验收清单：`docs/review/l2-pending.md` 的 **§FI（FI1–FI6）**，每项都写了「怎么做 / 应该看到 / 预计分钟数」。
- 逐项要确认的核心：
  1. 设置 → 界面与外观 → 界面细节 → 「非线性回弹动画」默认关，开关持久化；搜索「回弹 / 弹簧 / 按压 / 越界」能直达。
  2. 按压：页面与 TerminalDialog 里的条目 / 按钮按住缩到约九成，松手带轻微过冲弹回；滑走取消；开关、滑块、输入框不缩放。
  3. 入场：BaseActivity 页面内容从约 92% 弹到 100%，TerminalDialog 面板从约 90% 弹到 100%；与「关闭页面转场动画」互不影响。
  4. 越界：RecyclerView / NestedScrollView / ScrollView / AbsListView 到顶继续拉或到底继续推时列表跟手位移，最多约 28dp 封顶，松手过冲归位；拖动期间临时关闭系统越界光晕 / 拉伸，松手恢复。
  5. 关闭后无残留、无卡在缩放 / 偏移状态；快速连点、进出页面、快速开关弹窗不闪退。

## 本轮构建产物（Debug，含工作区其它在办任务的未提交改动）

构建时间 2026-12-20 10:17–10:18；versionName `26.12.21` / versionCode `26122100`。APK 含同一工作区里别的 agent 未提交的播放器 / 消息等改动，只用于本轮验收，不当成可发布包。

| 包 | 路径 | 大小（字节） | MD5 |
| --- | --- | --- | --- |
| standard 通用 | `app/build/outputs/apk/standard/debug/app-standard-universal-debug.apk` | 25,562,402 | `C9B80F96CE33A276E315569CB3E9F68E` |
| coexist 通用 | `app/build/outputs/apk/coexist/debug/app-coexist-universal-debug.apk` | 25,610,077 | `D25D09AC890854BE24FACF50E15210A7` |

同目录另有 arm64-v8a / armeabi-v7a / x86 分包。真机建议装对应 ABI 或 universal。

## 改了哪些文件

- `app/src/main/java/com/RobinNotBad/BiliClient/util/ReboundCurve.kt`（新增）：纯函数弹簧曲线。`spring(fraction, damping = 0.35f, frequency = 9f)` 是带阻尼阶跃响应，t=0 精确 0、t=1 精确 1、默认参数峰值约 1.31；`dampedDrag(distance, maxDistance)` 单调、小于上限。
- `app/src/main/java/com/RobinNotBad/BiliClient/util/ReboundMotion.kt`（新增）：静态执行层（与仓库无 DI 风格一致）。
  - `isEnabled()` 实时读 `SettingsKeys.UI_REBOUND_MOTION`，默认 `false`。
  - `animatePageEntrance(activity)`：BaseActivity 内容根 0.92 → 1。
  - `animateDialogEntrance(view)`：TerminalDialog 面板 0.90 → 1。
  - `observe(activity, ev)`：BaseActivity 在 `dispatchTouchEvent` 里 super 前调用，只旁听不消费事件；跟踪按下的可点击条目 / 按钮做缩放回弹，以及滚动容器越界位移和松手归位。
  - `directTouchListener`（返回 false 的 OnTouchListener）：TerminalDialog 条目根视图与新按钮用；按下时先看 `isEnabled()`。
  - `cancel(activity)`：BaseActivity.onDestroy 清理。
- `app/src/main/java/com/RobinNotBad/BiliClient/util/SettingsKeys.kt`：新增 `UI_REBOUND_MOTION = "ui_rebound_motion"`。
- `app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/AppearanceTree.kt`：界面细节分组新增 `rebound_motion` 开关节点（`default = "false"`，无副作用，通用落盘，走设置搜索自动索引）。
- `app/src/main/res/values/appearance_port_strings.xml`：新增标题 / 名称 / 描述三条字符串。
- `app/src/main/java/com/RobinNotBad/BiliClient/activity/base/BaseActivity.kt`：`onContentChanged` 接入页面入场、`dispatchTouchEvent` 接入旁听、`onDestroy` 接入取消。
- `app/src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt`：`onShowListener` 接入弹窗入场；条目根与新按钮挂按压监听（`setOnTouchListener` 返回 false，原点击照旧）。
- `app/src/test/java/com/RobinNotBad/BiliClient/util/ReboundCurveTest.kt`（新增）：7 个纯 JVM 单测。

## 已验证（L0，2026-12-20）

- `./gradlew.bat :app:testStandardDebugUnitTest --console=plain` → `BUILD SUCCESSFUL`。523 suites / 5308 tests，0 failures、0 errors、0 skipped；新增 `ReboundCurveTest` 7 tests 全过。日志：`outputs/rebound-unit-test.log`。
- `./gradlew.bat :app:assembleDebug --console=plain` → `BUILD SUCCESSFUL`，121 actionable tasks。standard 与 coexist Debug 均产出各 ABI APK。日志：`outputs/rebound-assemble-debug.log`。
- 说明：两次 gradlew 由 PowerShell 管道运行都报 exit code 1，是 PowerShell 把 gradlew 写到 stderr 的 deprecation 注记当成 `NativeCommandError` 的假象，日志末尾均为 BUILD SUCCESSFUL；与编译无关。
- L0 只证明曲线纯函数与编译打包通过，**不证明动画观感、不证明真机 Touch 行为**。

## 未验证 / 已知边界（不藏着）

- 全部 L2：`l2-pending.md` §FI 的 FI1–FI6 均未勾，未上模拟器或真机。
- 页面侧只覆盖继承 `BaseActivity` 的页面；播放器等不继承 BaseActivity 的特殊页面、启动页无入场回弹。
- 弹窗侧只覆盖 `TerminalDialog`（确认框、列表、输入框等）；系统 `AlertDialog`、`PopupWindow`、其它自定义 Dialog 不参与；弹窗面板的入场缩放入口是 `TerminalDialog` 在 `onShowListener` 里取到的 content 视图。
- 按压只看窗口内可点击的 View（`isClickable && isEnabled && VISIBLE`），并跳过 `CompoundButton`（开关 / 单选 / 复选）、`AbsSeekBar`（滑块等）、`EditText`、滚动容器，以及宽度 ≥ 根视图 90% 且高度 ≥ 根视图 80% 的大点击层；遇到跳过的控件会继续向上找（例如开关包在整行可点击容器里时，缩的是整行）。多层可点击嵌套命中最近的可点击祖先。
- 滚动越界只处理竖向的 `RecyclerView`、`NestedScrollView`、`ScrollView`、`AbsListView` 外层滚动容器；横向 ViewPager / 横向滚动不参与。拖动期间把 `overScrollMode` 临时设为 `NEVER`，结束时恢复原值；若页面自身设置了拉伸越界（`setOverScrollMode(ALWAYS)` 或 Android 12 拉伸），开启本功能后拖动阶段会被本功能替代。
- 与 `LiquidGlass`（液态玻璃）叠加时其跟随 `scaleX/scaleY` 的透镜绘制预计会跟着按压缩放变化，观感需人工确认；若观感打架，取舍是先关掉液态玻璃再看。
- 本轮 APK 由含他人未提交改动的工作区构建，仅作验收包，不用于发版。

## 关掉这个开关后

`isEnabled()` 为 false 时：`animatePageEntrance` / `animateDialogEntrance` 直接返回；`observe` 不启动任何动画、只做一次复位检查；`directTouchListener` 的 `ACTION_DOWN` 不启动缩放，其余分支没有可处理的记录、仍返回 false；不接管任何事件。因此行为回到改动前。
