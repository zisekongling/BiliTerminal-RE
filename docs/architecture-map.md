# ReBiliClient 架构通读（为改功能准备）

> 通读日期：当前 `main` 分支工作区（`versionName 26.10.19` / `versionCode 2610190`），26.10.04 初版、26.10.10 复核、26.10.11 复核、26.10.20 复核（版本与测试计数）
> 目的：改功能前先摸清**真实**架构。本文结论均基于逐文件读源码核实；`AGENTS.md` 已按本文事实重写。
> 配套阅读：`docs/review/fix-progress.md`（**当前状态快照 + 未完成待办**，唯一活台账）、`docs/FEATURES.md`（用户可见功能总表）、`docs/tutorial-system-redesign.md`（教程系统重做，**已完成**：注册表驱动 + 旧链路已删，留作设计与历史证据）。
> 历史调研 / 审计 / 已执行完毕的方案已全部移入 `docs/archive/`（总索引见 `docs/archive/README.md`，文档总索引见 `docs/README.md`）——**归档文档只代表当时，引用前先确认现状**。

---

## 1. 一句话结论：项目没有"新层"

旧版 `AGENTS.md` 曾声称存在两条并存架构（遗留 Java 层 + 新 Kotlin 层）。**实测第二条完全不存在**，这条幻觉已从 `AGENTS.md` 中删除，事实记录如下：

| 旧 AGENTS.md 声称 | 实际情况（已核实） |
| --- | --- |
| `network/api/`（Retrofit + kotlinx-serialization） | 目录**空**，0 个文件 |
| `di/`（Hilt） | 目录**空**，0 个文件 |
| `data/repository/` | 目录**空**，0 个文件 |
| `ui/*`（ViewModel/MVVM） | 只有 `ui/appearance/`（26.09.11 新增，现 11 个文件：`AppearanceManager.kt` / `ColorScheme.kt` / `CornerStyle.kt` / `FontStyle.kt` / `AppearanceApplier.kt`，26.10.26~27 又加 `AmbientGlow.kt` / `ColorMode.kt` / `GlassStyle.kt` / `ThemeTint.kt`，26.10.31 加 `RoundListEffect.kt`，26.11.21 加 `GlassPreset.kt`）+ `ui/widget/`（13 个文件，26.10.21 新增 `SwipePageLayout.kt`）。`ui/theme/` **已并入 `ui/appearance/`**（原 `ThemeManager.kt` → `ColorScheme.kt`）；其余 `ui/base`、`ui/player`、`ui/video/viewmodel` 等子目录**已全部删除** |
| `BiliTerminalApp.kt`（@HiltAndroidApp）为入口 | **该类已于 26.10.02 整体删除**。Manifest 指向 `.BiliTerminal`（26.09.10 起是 Kotlin，原先为 `.java`）；它从未被实例化，只因 `SplashActivity` 的 UETool 逻辑引用其静态方法与常量而残留，那些已移入 `BiliTerminal.kt` 伴生对象 |

**核实方式**：全工程 `grep '@AndroidEntryPoint|@HiltViewModel|@Inject|@Module|@InstallIn'` → **0 命中**；空目录统计 → **24 个**（26.09.11 已全部删除）。

**结论**：全项目实际是**单层遗留架构**——Java 静态方法 + `org.json` 逐层拆 JSON + `startActivity` 直跳。没有 DI、没有 Repository、没有 ViewModel、没有 Retrofit 调用。

### 死依赖清单 —— **26.09.11 已全部删除**

原先 `app/build.gradle` 里有以下全工程无人使用的依赖，现已移除（连带 `ksp` 与 `kotlin.plugin.serialization` 两个插件、`BiliTerminalApp.kt` 上的 `@HiltAndroidApp`）：

```gradle
// 已删除：
implementation 'com.google.dagger:hilt-android:2.51.1'                      // 无任何注入点
ksp 'com.google.dagger:hilt-compiler:2.51.1'
implementation 'com.squareup.retrofit2:retrofit:2.11.0'                      // 无任何 Interface 声明
implementation 'com.squareup.retrofit2:converter-kotlinx-serialization:2.11.0'
implementation 'org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.0'      // 无 @Serializable
implementation 'androidx.navigation:navigation-fragment-ktx:2.7.7'           // 0 引用
implementation 'androidx.navigation:navigation-ui-ktx:2.7.7'
implementation 'androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.2'            // 0 引用
implementation 'androidx.asynclayoutinflater:asynclayoutinflater:1.0.0'      // 项目有自实现 AsyncLayoutInflaterX
implementation 'com.google.protobuf:protobuf-javalite:3.21.12'               // ProtobufParser 是手写解析器
implementation 'com.geetest.sensebot:sensebot:4.3.5'                         // 验证码只走 WebView JS
implementation 'androidx.cardview:cardview:1.0.0'                            // 只用 MaterialCardView
debugImplementation 'com.squareup.okhttp3:logging-interceptor:4.12.0'
ksp { arg("room.schemaLocation", ...) }                                     // 项目用 SQLiteOpenHelper，无 Room
```

**改功能时的影响**：新代码直接加到 `api/` + `activity/`，沿用静态方法 + `org.json` 风格；`network/api/`、`di/`、`ui/*` 这些空壳目录已删除，别再往里加东西。

> **26.09.10 曾清理过 multidex**：那时 `androidx.multidex:multidex:2.0.1` 依赖、`MultiDex.install(this)` 与
> `attachBaseContext` 覆写都被删掉了，理由是 `minSdk 21` 下 ART 原生支持 multidex。
> **26.10.10 降到 19 之后这段清理被整体回滚**（19 及以下 ART 还不支持原生多 dex），见下一条。

> **26.11.23 已恢复 minSdk 19（Android 4.4）**：`app/build.gradle` 的 `defaultConfig.minSdk` 回到 **19**，
> 走的是把 OkHttp 从 4.12.0 降到 **3.12.13**（3.x 最后一版）。26.11.21 之所以被迫临时回到 21，是**依赖在运行期主动拒绝**：
> 直接原因不是静态审计没查干净，而是**依赖在运行期主动拒绝**：okhttp 4.12.0 的
> `okhttp3.internal.platform.AndroidPlatform.<clinit>` 里有一段
> `if (Platform.isAndroid && Build.VERSION.SDK_INT < 21) throw IllegalStateException("Expected Android API level 21+ but was " + SDK_INT)`
> （d8 反汇编：`041506 const-string` / `041522 new-instance` / `041534 throw`）。类初始化抛错后，
> 之后**每一次** OkHttp 调用都是 `NoClassDefFoundError: okhttp3/internal/platform/Platform`——issue #35 的崩溃栈正是这个。
> 而 `okhttp:4.12.0` 这一行自 2026-10-30 `a7fb06be` 就在仓库里（`git log -S` 唯一命中），minSdk 19 是 26.10.10 落的，
> 也就是说 **19 这段从来没有一个版本在 4.4 上真跑通过**（26.11.23 之后才开始有）。
> 3.12.13 的 `AndroidPlatform.buildIfSupported` 只判 `Platform.isAndroid` + `Class.forName("com.android.org.conscrypt.SSLParametersImpl")`，无 SDK 闸；
> `peekBody`、`callTimeout`、`protocols(listOf(...))` 也都还在。
> 改造面实测（不是估的）：**75 处 4.x 属性写法 = `body` 34 / `code` 32 / `url` 9，分布在 19 个文件**，
> 外加两个文件的 `toMediaType` / `toRequestBody`（`util/UpdateManager.kt`、`debug/DebugBridge.kt`）与私有侧 6 个文件。
> 3.x 的 `body` / `code` / `message` / `url` 是**包级私有字段**，用扩展属性接不回去（编译期报
> `Cannot access '… field body …': it is package-private in 'okhttp3/Response'`），只能按编译器报错逐个改成 `.code()` / `.body()`。
> okio 跟着降到 1.15.0：它的 `ByteString` 没有 `get` 操作符，`activity/player/PlayerDanmuClientListener.kt` 三处改用 `getByte(i)`。
> 代价：3.12.x 已 EOL、不再有安全更新；4.4 上的 TLS 1.2 靠 OkHttp 反射开启，老 ROM 可能握手失败，**只能真机验**。

> **minSdk 24 → 21 → 19（Android 4.4）已落地**（26.10.10 下调，最终停在 **19**）：`app/build.gradle:21` 是唯一落点。
> 依赖侧必须降两处——`androidx.appcompat:appcompat` 1.7.0 → **1.6.1**、`androidx.fragment:fragment-ktx` 1.8.0 → **1.6.2**
> （只有这两代 AAR 自己还声明 minSdk 14；1.7.0 / 1.8.0 声明的是 21），并恢复
> `androidx.multidex:multidex:2.0.1` + `BiliTerminal.kt` 里 `override fun attachBaseContext()` 中的
> `MultiDex.install(this)`。（26.11.21 只动过 minSdk 一项；26.11.23 恢复 19 时这三件事本来就还在，未再改动。
> appcompat / fragment 仍钉在 1.6.1 / 1.6.2——升回 1.7.0 / 1.8.0 必须放弃 4.4，且会牵动主题与控件行为。）
> 代码侧除了 minSdk 21 阶段清掉的 API 24 调用，又清了一批 API 21 调用点，全部列在下面 §1.1。
> `multiDexEnabled true` 保留未动。

### 1.1 minSdk 19（Android 4.4）兼容清单（26.10.10 落定；26.11.23 起 minSdk 已恢复 19，本节是现行清单）

`minSdk` 从 24 一路降到 19，要照顾的是 API 19 / 20 / 21 / 22 / 23 五个区间。
**下表里标「已清除」的都是本轮真改过的代码**；标「不会踩」的是核实过的。逐项结论：

| 会踩的东西 | 何时才有 | 现状 |
| --- | --- | --- |
| `java.util.function.*`（`BooleanSupplier` / `Consumer` / `Supplier` …） | API 24 | **已清除**：`util/AsyncLayoutInflaterX.java` 改用工程内 `CancelledChecker`、`util/SharedPreferencesUtil.java` 改用 `EditorAction`（两个调用点 `activity/base/BaseActivity.kt:435`、`util/AccountManager.java:202` 走 SAM 转换，未改） |
| `java.util.Map.getOrDefault` 等默认方法（`putIfAbsent` / `computeIfAbsent` / `removeIf` / `List.sort`） | API 24 | **已清除**：`activity/reply/WriteReplyActivity.kt:177` 改成 `msgMap[k] ?: 默认值`。注意 `util/Cookies.java:41` 的 `getOrDefault(String, String)` 是**工程自定义方法**（内部就是 `cookieMap.get` + 判空），与平台默认方法无关，改它反而会坏事 |
| `java.util.Optional` / `java.util.stream.*` / `java.time.*` / `CompletableFuture` / `LongAdder` / `ThreadLocal.withInitial` | API 24 / 26 | **工程源码全库零命中**（已 grep `app/src/main` 的 `.kt` + `.java`）。`util/TimeUtil.kt:37` 留了一条「别用 `ThreadLocal.withInitial`」的注释——保持这个状态。**但第三方库里有**，见下面「依赖里的 API 24 引用（dex 级审计）」 |
| `java.util.concurrent.ConcurrentHashMap.newKeySet()`（及它返回的 `KeySetView`） | API 24 | **已清除**：`util/VideoPreloadManager.kt:12` 原用 `newKeySet<Int>()` 做「在飞预加载」去重集合，类一初始化就 `NoSuchMethodError`（已确认穿过 R8 留在 release dex 里）。改成 `java.util.Collections.newSetFromMap(ConcurrentHashMap<Int, Boolean>())`（API 9，并发语义等价） |
| Kotlin 对 `Int` / `Long` 等基本类型属性的**装箱 `hashCode()`**（`java/lang/Long.hashCode(J)I` 这类静态重载） | API 24 | 不会在 release 踩：`jvmTarget = '17'` 下 Kotlin 生成这些调用，但 R8 在 release 里已全部消除（实测 `classes.dex` 零命中）。**只有出 debug 包时才有风险**（21 个数据类的 `hashCode()`），真进 `HashMap`/`HashSet`/`distinct()`/`groupBy()` 才会炸；发 release 不用管 |
| **`Build.SUPPORTED_ABIS`** | **API 21** | **已清除**：它是静态**数组字段**（不是内联常量），低版本一执行 `getstatic` 就 `NoSuchFieldError`，而它是 `Error`、`catch (Exception e)` 兜不住。三处调用点统一改走 `api/TerminalApi.java` 新增的 `firstAbi()` / `supportedAbis()`（内部有 `SDK_INT >= LOLLIPOP` 闸，低版本回落 API 1 就有的 `Build.CPU_ABI`）：`util/CrashReporter.kt:71`、`api/TerminalApi.java` 的 `ping()`、`util/UpdateManager.kt:160`。定稿包 `classes.dex` 里 `SUPPORTED_ABIS` 只剩 **1 处**引用，落在 D8 生成的 `$$ExternalSyntheticApiModelOutline` 桶类的静态方法里，唯一调用点就在那个 `SDK_INT` 闸内 |
| **`android.widget.TextView(Context, AttributeSet, int, int)`（4 参构造）** | **API 21** | **已清除**：`ui/widget/TextClock.kt` 原来是 `@JvmOverloads constructor(context, attrs, defStyleAttr, defStyleRes) : TextView(context, attrs, defStyleAttr, defStyleRes)`——`@JvmOverloads` 自动生成的 **2 参构造**（就是 `LayoutInflater` 反射调的那个）方法体里调的正是 4 参构造。而全工程有 **43 个布局**写着 `<com.RobinNotBad.BiliClient.ui.widget.TextClock>`，4.4 上一解析就崩。改成三个显式次构造（1 / 2 / 3 参），只碰 API 1 就存在的重载 |
| **`View.setBackgroundTintList`** | **API 21** | **已清除**：`activity/settings/TutorialManagerActivity.kt:195` 与 `:199` 改成 `ViewCompat.setBackgroundTintList(...)`（附注：`statusBadge` 本身没设 `background`，所以 pre-21 下这个方法是个 no-op，不会崩；观感与 21+ 一致） |
| **XML drawable 里的主题引用（`android:tint="?android:attr/..."`）** | **API 21** | **已清除**：7 个矢量图（`icon_announcement` / `icon_download` / `icon_home` / `icon_nav_dynamic` / `icon_nav_media` / `icon_nav_trending` / `icon_update`）在 `res/drawable/` 里的版本改用固定色 `@color/text_primary`（原 `?android:attr/colorForeground`）/ `@color/text_secondary`（原 `?android:attr/textColorSecondary`），**带 `?android:attr` 的正本原样挪到 `res/drawable-v21/`**——API 21+ 的观感与改动前完全一致。**两份文件必须一起改**，`res/drawable/` 那份里留了指针注释 |
| `android.app.NotificationChannel` | API 26 | 不会踩：三处都有 `if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)` 闸——`service/PlaybackService.kt:90`、`util/MsgNotifier.kt:156`、`service/download/DownloadNotifier.kt:39` |
| `PendingIntent.FLAG_IMMUTABLE` | 常量 API 23 才有 | 不会踩：编译期常量直接内联，旧系统只是忽略该位 |
| `java.util.Comparator.reversed()` | API 24 | 缓存页降序用 `Collections.reverseOrder(comparator)`，只反转比较器，保留同值条目的扫描顺序。API 19 已验证 |
| `java.util.Objects.requireNonNull` | API 19 | 安全，`api/*.java` 里大量在用 |
| 矢量图 `VectorDrawable` | 原生支持要 API 21 | **26.11.09 全库扫干净（原先那句「安全」是错的）**：`app/build.gradle:83-85` 的 `vectorDrawables { useSupportLibrary true }` 让 AAPT **不生成** pre-21 的 PNG 兜底（`drawable/` 与 `drawable-v21/` 有同名双份，关掉兜底会撞 `Duplicate resources` 编译失败），所以 `<vector>` 只能由 AppCompat 解析。**`android:` 命名空间的 `src` / `background` / `drawableStart` / `drawableEnd` / `thumb` / selector 里的 `android:drawable` 一律由控件构造函数原生加载，API<21 直接抛 `Resources$NotFoundException: … invalid drawable tag vector`**（报障就是这个：扫码登录页 `fragment_qr_login.xml` 的 `android:src="@drawable/icon_help"`，教程走完进登录页必崩）。布局统一用 `app:srcCompat` / `app:drawableStartCompat` / `app:drawableEndCompat`；代码侧只能 `AppCompatResources.getDrawable`（`util/StringUtil.java` 的 `getDrawable` 已改好，`ContextCompat` / `ResourcesCompat` 在 pre-21 走原生路径会抛）；`activity_player.xml` 由**原生 `Activity`** 承载（`Theme.NoSwipe` ← `android:Theme.Black`，无 AppCompat 控件工厂），`app:srcCompat` 会被静默忽略，那里的图标改用 `ui/widget/VectorImageView.kt` 的 `VectorImageView` / `VectorImageButton`。回归防线：单测 `app/src/test/java/com/RobinNotBad/BiliClient/ui/VectorDrawableCompatTest.kt` |

**验证方式**：`./gradlew.bat :app:lintRelease --no-configuration-cache`（lint 会按 `current min is 19` 逐条报
`NewApi`）。**26.10.10 定稿实测：全量 1181 issue 里 `NewApi` 从 22 条降到 2 条**，这 2 条就是下面说的
`PlayerActivity.kt:1981` 假阳性（`InlinedApi` 3 条、`ObsoleteSdkInt` 14 条均未变）。除上表外，lint 还有两类**不需要改**的输出：
`InlinedApi`（`FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS`、`MotionEvent.AXIS_SCROLL` 等常量已内联进字节码，旧系统只是忽略）与
`ObsoleteSdkInt`（现在恒真的 `SDK_INT` 分支）。
另外 `activity/player/PlayerActivity.kt:1981` 的 `MediaSession.Callback` 是 **lint 假阳性**——它所在的
`private fun initMediaSession()` 第一行就是 `if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return`，
lint 不做跨语句/跨方法的控制流跟踪。

**依赖下限（再往下调会硬失败）**：下限来自 **AAR 自己声明的 `minSdkVersion`**（`checkReleaseAarMetadata` +
清单合并会硬失败），实测值（读缓存 AAR 内的 `AndroidManifest.xml`）：

| 依赖 | 当前版本 → minSdk | 可降到 | 备注 |
| --- | --- | --- | --- |
| `androidx.appcompat:appcompat` | 1.7.0 → **21** | 1.6.1 → **14** | 1.6.1 的 `minCompileSdk` 是 33 |
| `androidx.fragment:fragment(-ktx)` | 1.8.0 → **21** | 1.6.2 → **14** | 同上 |
| `androidx.core:core(-ktx)` | 1.13.1 → **19** | ≤1.9.0 才到 14 | |
| `androidx.activity:activity(-ktx)` | 1.9.0 → **19** | ≤1.2.0 才到 14 | |
| `com.google.android.material:material` | 1.12.0 → **19** | ≤1.5.0 才到 14 | |
| `androidx.recyclerview:recyclerview` | 1.3.2 → **14** | — | |

结论：**降到 19（Android 4.4）在依赖层是通的，且已落地**——`appcompat` 1.7.0→1.6.1、`fragment(-ktx)` 1.8.0→1.6.2，
外加恢复 `androidx.multidex:multidex:2.0.1` + `MultiDex.install()`（19 下 ART 还不支持多 dex）。
`:app:clean` → `:app:assembleRelease` 在 minSdk 19 下 **BUILD SUCCESSFUL**（2m13s），四个包 `aapt2 dump badging` 都是
`minSdkVersion:'19'` / `targetSdkVersion:'34'`（体积：universal **12,564,796 B**、x86 6,777,240 B、arm64-v8a 6,673,074 B、
armeabi-v7a 6,225,574 B），说明 release 全量依赖里没有别的东西要求 >19。
**再往下到 14（Android 4.0）就不通了**：`core 1.13.1` / `activity 1.9.0` / `material 1.12.0` 三族本身就是 19，
得一并降级；且自家代码还要补 API 21 的调用点（见本表上面几行），成本远高于收益。
（对照：上游 2.9.7 时代的 `app/build.gradle` 是 `minSdk 14` + `compileSdk 33` + `targetSdk 26` + Java 9 且**不挂 Kotlin 插件**，
那套能到 14 是因为代码本身就是老纯 Java 工程，不是靠换依赖清单实现的。）

**为什么不能把上游 2.9.7 的依赖清单直接搬过来**（有人问过，记下来省得重复论证）：

1. **那份脚本不挂 Kotlin 插件**，而本工程 `app/src/main` 有 260 个 `.kt`、135 个 `.java`。直接换 = 所有 Kotlin 类不参与编译，
   Java 侧引用 Kotlin 对象（`Logu`、`CenterThreadPool` …）全部找不到符号。
2. **它没有本工程必需的东西**：`kotlinx-coroutines-android`（36 处 `import kotlinx.coroutines`、24 处 `StateFlow`）、
   `core-ktx`（17）、`activity-ktx`（23，含 27 处 `registerForActivityResult`）、`fragment-ktx`（16）、`lifecycle-*`（7）、
   `recyclerview`（122）、`viewpager2`（4）。
3. **okhttp 3.12.1 与 4.12.0 是源码级不兼容**：工程里 46 处 Kotlin 写的是 OkHttp 4 的 Kotlin 属性语法
   `response.body!!` / `response.body?.string()`；3.12.1 是纯 Java 的 `body()` 方法，Kotlin 下 `response.body` 直接不解析。
4. **它会退掉工程级配置**：`compileSdk 33`（`material 1.12.0` 要求 34，`checkReleaseAarMetadata` 直接失败）、
   `targetSdk 26`（通知渠道 / 前台服务类型 / 分区存储等适配全部回退）、`abiFilters 'mips'`（NDK 早已删除 mips，
   且会丢掉 `arm64-v8a`）、`sourceSets exclude '**/GeetestUtil.java'`（本工程根本没这个文件）。
   那份脚本的 `signingConfigs` 里还引用了未定义的 `pro` 变量，**照抄会直接配置失败**。
5. **它会加回已确认零引用的依赖**：`androidx.asynclayoutinflater`（工程另有一个自研 `util/AsyncLayoutInflaterX.java`，
   只依赖 `androidx.core`/`androidx.appcompat`，不依赖它）、`androidx.multidex`、`org.brotli:dec` + `brotli4j`
   （由 `:brotlij` 模块 `api fileTree('libs')` 自带）。`protobuf-javalite` 也**不需要**：
   `com.RobinNotBad.BiliClient.model.DmSegMobileReply` 与 `util/ProtobufParser.java` 是手写的 protobuf wire-format 解析
   （`Cursor` + `readVarint`），`com.google.protobuf` 在 `app/src/main` 与 `:DanmakuFlameMaster`（64 个源文件）里都是 0 命中。

**依赖里的 API 24 引用（dex 级审计，26.10.10 必须知道）**：源码干净不等于包干净。把 `app-universal-release.apk` 的 `classes.dex`
用 `dexdump -d` 反汇编后逐条归属到类，结论：

- **`org.jsoup:jsoup` 必须钉在 `1.16.1`**（`app/build.gradle` 的依赖块）。`1.16.2` 起 `org.jsoup.internal.StringUtil`
  的**静态初始化块**就会调 `ThreadLocal.withInitial(java.util.function.Supplier)`，那两者都是 API 24 才有；而 `StringUtil`
  被 `Jsoup.parse()` 必然用到，于是 Android 4.4/5.0/5.1/6.0 上一解析 HTML 就 `NoSuchMethodError`。工程里 jsoup 调用点只有两处：
  `api/CookieRefreshApi.java:64` 的 `Jsoup.parse(response.body().string())` 与 `util/StringUtil.java:164` 的
  `Jsoup.parse(html).text()`。降到 `1.16.1` 后 dex 里 `java/util/function/` 与 `withInitial` **双双归零**（实测；1.15.4 / 1.16.1 都没有该调用，
  1.16.2 才有）。1.16.1 里残留的 `java.util.function.Consumer` 只出现在已废弃的
  `Node.forEachNode(Consumer)` 之类**方法签名**上，工程从不调用，ART 不会在类加载时解析方法参数类型。
  安全上不吃亏：`CVE-2026-71497`（jsoup 的 `Cleaner` + 自定义 `Safelist` 才可触发的 XSS）影响
  `>= 1.14.3 且 < 1.23.1`，**1.17.2 与 1.16.1 同样在受影响区间内**，降级没有引入新问题；本工程只用
  `Jsoup.parse(...).text()` / `.select()`，从不碰 `Cleaner` / `Safelist`，该 CVE 不适用。
- 残余的 API 24+ 引用只剩三个来源，**都不会在 API 19~23 上执行**，因此不动：
  okhttp 的 `java.time.Duration` / `Instant` 重载（`OkHttpClient$Builder.xxxTimeout(Duration)`、
  `Headers$Builder.add/set(String, Instant)`、`Headers.getInstant`——工程调的全是 `(long, TimeUnit)` 版本）；
  AndroidX 的 `AccessibilityNodeInfoCompat$Api34Impl`（`SDK_INT >= 34` 闸）；
  `androidx.emoji2` 的 `UnprecomputeTextOnModificationSpannable.chars()/codePoints()`（是对 `CharSequence` 的 Java 8 默认方法的**重写**，
  API < 24 的 `CharSequence` 上根本没有这两个方法，没人会调到）。
- R8 产物里 `C1.h` / `N.g` 这种啥都沾一点的「桶」不是业务代码：用 `app/build/outputs/mapping/release/mapping.txt`
  反查可得它们是 **D8 生成的 `$$ExternalSyntheticApiModelOutline*`**，本身就是为老系统的类验证安全而生的。
- 复现方式：解压 APK 取 `classes.dex` → `build-tools/36.0.0/dexdump -d` → 扫 `Ljava/util/function/`、`withInitial`、`Ljava/util/stream/`；
  再用 mapping.txt 把混淆名反查回原名。
- **26.10.10 定稿包的原始串计数**（universal，**只有 1 个 `classes.dex`，3,722,236 B——R8 后方法数没过 64K，`classes2.dex` 不存在**，
  所以 multidex 库对 release 只是给 debug / 未来增长兜底）：`java/util/function/` **0**、`withInitial` **0**、`newKeySet` **0**、
  `KeySetView` **0**、`java/util/Optional` **0**、`java/util/Base64` **0**、`hashCode(J)` **0**、`SUPPORTED_ABIS` **1**；
  `java/util/stream/` **1**、`java/time/` **2**——后三者都已在上面的归属清单里解释清楚（闸内 / 仅签名 / `@IgnoreJRERequirement` 重载）。
- **判据（别被扫描结果吓到）**：Dalvik/ART 上，一个不存在的类**只出现在签名/常量池里**（参数类型、返回类型、字段类型、覆写一个当时还不存在的方法）
  **不会崩**；真会崩的只有三种——invoke 一个 owner 存在于当时但没有的成员（`NoSuchMethodError`）、实例化/解析一个不存在的类
  （`NoClassDefFoundError`）、以及 lambda 脱糖出的合成类**所实现的接口**不存在。所以「dex 里引用了 API 24 类型」**不等于**「会崩」。
- **扫描工具要按完整描述符做键**：只按成员名去键会把重载系统性误报（`Objects.requireNonNull` 取到 `(Object,Supplier)` 报 24、
  `Context.getSystemService` 取到 `(Class)` 报 23、`Map.remove` 取到 `(Object,Object)` 报 24、`View.setFocusable` 取到 `(int)` 报 26），
  一次能刷出 400+ 条假警报。按描述符复核后，app 自己字节码里 since>21 的成员只剩个位数。

**TLS 不受影响**：`util/NetWorkUtil.java:160 setOkHttpSsl()` 已收敛成无条件返回传入的 builder（历史 trust-all 分支整体删除），
所以下调 minSdk **不会**重新激活中间人风险——这正是当初删它的原因。

**没做的事**：本机 `D:\Program Files\android-sdk` 下没有 `emulator`、没有 `system-images`，
**没有在 API 19~23 的设备/模拟器上做过运行验证**，以上全部是静态审计 + 依赖元数据 + `dexdump` 反汇编结论。
真机验证清单见 `docs/archive/review/device-test-plan.md` 的 T12。

**26.11.23 恢复 4.4 时仍未做真机验证**：L0 只到 `assembleDebug` + 单测。4.4 上最需要真机确认的是
**TLS 1.2 握手**（OkHttp 3.12 在 API < 21 上靠反射打开 TLS 1.2，部分老 ROM 的 Provider 名不同会直接握手失败）
与**多 dex 装载**（`MultiDex.install` 在 4.4 上首次启动耗时明显）。这两项写在 `docs/review/fix-progress.md` 的「未验证」清单里。

---

## 2. 入口与启动链路

```text
AndroidManifest.xml:27  android:name=".BiliTerminal"   ← 真实 Application（Kotlin）
        ↓
BiliTerminal.onCreate()
   ├─ 判进程名（读 /proc/self/cmdline）
   │    ├─ 是 :error_activity（26.10.04 起崩溃页独立进程）
   │    │    → 只做 SharedPreferencesUtil / context / Logu 开关，然后直接 return
   │    └─ 主进程继续
   ├─ SharedPreferencesUtil.sharedPreferences = getSharedPreferences("default")
   ├─ context = getFitDisplayContext(this)      ← DPI 缩放包装 Context
   ├─ 迁移 PLAYER_DISPLAY：先按字符串读取，遇到旧类型才取整张偏好表核对原值
   ├─ PerformanceManager.init(this)             ← 设备分级（26.10.04 起：有缓存直接读，
   │                                                首次先落中档、检测丢 CenterThreadPool）
   ├─ 强制更新拦截：注册 ActivityLifecycleCallbacks，
   │    onActivityPreCreated 里把任何 Activity 换成 UpdateActivity 并 finish
   ├─ ErrorCatch.init / applyLogSwitches()
   ├─ 后台异步：动态更新数、消息未读数（仅已登录 mid != 0）
   └─ checkAppUpdate()                          ← 读 Gitee（失败回落 GitHub）的 releases/latest
        │                                         强制更新 → 立即拦截拉起 UpdateActivity
        └─ 非强制更新 → 挂起待跳，等前台页就绪（onActivityResumed）再打开 UpdateActivity
        ↓
SplashActivity（LAUNCHER，typewriter 动画）
   ├─ Debug 包先要悬浮窗权限（UETool）
   └─ proceedSplashFlowWithPrivacyGate()
        ├─ needsPrivacyConsent() → TerminalDialog.choice 弹一次隐私说明
        │    （同意/不同意都继续启动，不拦人；不同意 = 关掉两个上报开关）
        └─ proceedSplashFlow()
             ├─ 未完成初始设置 → SetupUIActivity
             ├─ 已完成 → SharedPreferencesUtil.loadMenuEnabled().firstOrNull()
             │            → MenuActivity.btnNames[key].second  ← 用"第一个启用的菜单项"当首屏
             └─ 异步：App token / Cookie 刷新、CookiesApi.checkCookies、AppInfoApi.check（更新包清理等）
                       + TerminalApi.checkAnnouncement()（公告差量；**客户端唯一的公告源**）
                       + TelemetryReporter.reportIfNeeded()（匿名日活，一天一次）
```

**改功能注意**：

- `BiliTerminal.onCreate()` 里所有初始化都包在 `if (context == null)` 内——**多进程/重复创建时只会跑一次**。新增全局初始化要放在这个块里，否则可能被跳过。
- **`CatchActivity` 跑在 `:error_activity` 独立进程**（26.10.04 批次 3，`AndroidManifest.xml` 的 `android:process`）。主进程已崩溃时，同进程再启 Activity 容易被一起带走，所以崩溃页必须自给自足：它**不会**经过 `PerformanceManager.init`、`ErrorCatch.init`、未读轮询、更新检查。往 `CatchActivity` 加依赖前先确认那个依赖不要求这些初始化。判进程用 `BiliTerminal.currentProcessName()`（读 `/proc/self/cmdline`——`minSdk 19` 用不了 API 28 的 `Application.getProcessName()`）。
- 首屏由**用户自定义菜单顺序**决定，不是硬编码 `RecommendActivity`。改导航时注意 `loadMenuEnabled()`。
- `onActivityPreCreated` 的强制更新拦截会 **finish 掉任意 Activity**，调试时若被"莫名其妙踢到更新页"，检查 `force_update_required` 这个 SharedPreferences 键。
- **启动期不要直接 `startActivity`**：更新检查是异步的，结果可能在启动页还在播动画时返回，此时打开的页面随后会被首屏盖住。非强制更新的自动跳页因此走 `BiliTerminal` 的 `pendingAutoOpenUpdate` + `onActivityResumed`（`SplashActivity` 不算就绪），一个版本只跳一次（键 `update_last_new_version`）。加同类"启动后自动跳页"功能时照抄这条，别在后台回调里直接拉页面。
- **公告只有一个源**：客户端已**不再直连上游** `api.biliterminal.cn` 的公告接口。上游公告改由自建服务端拉取、管理员在控制台**逐条**审核后透传（`source=relay`），启动差量弹窗与「公告列表」都只读 `TerminalApi.checkAnnouncement()` / `getOwnAnnouncementList()`。**别在客户端重新加回「两路合并」**（26.10.23 已整体删除）。

---

## 3. 导航体系

### 3.1 菜单表（唯一导航注册点）

`activity/MenuActivity.kt` 的 `btnNames` 是 `LinkedHashMap<String, Pair<标题, Class>>`，共 **16 个入口**：

| key | 标题 | Activity | key | 标题 | Activity |
| --- | --- | --- | --- | --- | --- |
| `recommend` | 推荐 | RecommendActivity | `dynamic` | 动态 | DynamicActivity |
| `short_video` | 短视频 | ShortVideoPlayerActivity | `myspace` | 我的 | MySpaceActivity |
| `popular` | 热门 | PopularActivity | `message` | 消息 | MessageActivity |
| `bangumi` | 番剧 | BangumiActivity（26.11.07 新增） | `local` | 缓存 | LocalListActivity |
| `precious` | 入站必刷 | PreciousActivity | `settings` | 设置 | SettingMainActivity |
| `ranking` | 全站排行榜 | RankingActivity | `search` | 搜索 | SearchActivity |
| `hotsearch` | 热搜 | HotSearchActivity | `timeline` | 时间线 | TimelineActivity |
| `live` | 直播 | RecommendLiveActivity | `movie` | 电影 | MovieActivity（26.11.29 新增，反馈 #291） |

`MovieActivity` 是 `BangumiActivity` 的子类，只覆写 `protected open val seasonType`（取 `BangumiIndexApi.SEASON_TYPE_MOVIE = 2`）。菜单页 `btnNames` 与启动页都只按 Class 起页、只多传一个 `from`，用子类让这两处一行都不用改，也不会出现「菜单点进电影、设成启动页却进番剧」。番剧页里与类型有关的分叉全收敛在 `seasonType` / `isMovie` / `activeTabs` 三处：页名、页签名额（电影没有「追番」页签——`api/BangumiApi.getFollowingList` 把 `type=1` 写死）、推荐排序（电影用 `ORDER_DEFAULT = "8"`，不用「最多追番」的 `"3"`）、筛选默认键（`BangumiIndexApi.defaultFilters(seasonType)` 对电影只铺 area / style_id / season_status / release_date 四组）。

`MenuActivity` 是 `launchMode="singleTask"` 的独立页；用户在设置里排序/启用哪些项存在 SharedPreferences（`SharedPreferencesUtil.loadMenuEnabled()`）。

**新增一级页面必须改三处**（漏一处就失效）：

1. `MenuActivity.btnNames` 加一行（id → 标题 + Activity Class）。
2. `util/MenuConfig.kt` 的 `ALL_ITEMS` 加同一个 id —— 这是 `menu_enabled` 配置串的**单一数据源**，`MenuConfig.parse()` 遇到未知 key 会直接返回 `null`，导致整份用户菜单配置被判非法并回退默认。决定默认是否显示还要看 `FIXED_ITEMS` / `SWITCHABLE_KEYS` / `SWITCH_DEFAULTS`。
3. `AndroidManifest.xml` 注册 Activity。

> **新增项对老用户默认不出现**——`MenuConfig.loadEnabled` 对已存的 `menu_enabled` 直接返回。若这个新入口是「内容区块」而不是工具页（典型：`bangumi` 番剧分区），希望老用户也能立刻用到，就在 `MenuConfig` 里照 `ensureExit` 的写法加一次回填（`ensureBangumi`）：缺项 + 对应的 `menu_*_state` 标记没写过 = 老数据 → 按规范顺序插进去并写回；标记写过 = 用户自己关的 → 保持隐藏。回填位置用 `insertAtCanonicalPosition` 算，别直接追加到末尾（末尾是「退出」这类动作项的位置）。

> **可选私有菜单项**（`OPTIONAL_ITEMS`，当前只有扫一扫 `scan_qr`）走同一套规矩，实现是 `ensureOptionalItems`：每个可选 key 的标记键是 `menu_optional_state_<key>`（`saveEnabled` 写 `"1"`/`"0"`），标记为空才回填、回填同样按规范顺序插。**不要**在 `loadStoredEnabled` 的容错分支里无脑 `+ OPTIONAL_ITEMS`——那会让用户关掉的项每次读都被追回来（反馈 118）。`loadEnabled` / `saveEnabled` 都带 `optionalItems` 参数（默认 `OPTIONAL_ITEMS`，`@JvmOverloads` 保住 Java 侧旧调用），单测就是在 JVM 里注入「真实项 + 假 key」来测这条路。

> 菜单 key 不一定是页面：动作项 `MenuConfig.EXIT = "exit"`（26.11.02，可排序可关闭的退出按钮）就没有对应的 Activity Class，它在 `MenuActivity` 的渲染循环里特判（`getString(R.string.btn_exit)` + `exitAppCompletely()`）、名字由 `SettingMenuActivity` 的 `titleOf` 特判，并且**不能当启动页**（`resolveStart` / `loadStart` / `MenuSettingAdapter` 三处都要挡住）。加这类 key 时 `ALL_ITEMS` 是唯一必改项，`btnNames` 反而不能加（加了会被当成要跳转的页面）。

> `MenuConfig` 是纯 Kotlin 对象、无 Android 依赖，已有 `app/src/test/.../MenuConfigTest.kt`——改菜单逻辑时**优先在这里加测试**。

### 3.1b「我的」页面入口配置（26.09.10 新增）

`activity/user/MySpaceActivity.kt` 的功能入口不再硬编码，由 `util/MySpaceConfig.kt` 驱动：

- 两份有序 key 串 `myspace_main` / `myspace_more`（`;` 连接），互斥且并集 = `ALL_ITEMS`；任一非法（未知 key、重复、漏项、跨列表重复）整体回退默认并写回。
- 固定项不参与配置：用户卡片永远第一（设置页里不出现），`more`（更多按钮）与 `logout`（退出登录）永远最后两位；**更多列表为空时页面上不显示「更多」按钮**。
- 入口的图标 / 文案 / 跳转统一定义在 `activity/user/MySpaceMenu.kt`，主列表与更多页（`MySpaceMoreActivity`）共用，改跳转只改这一处。
- `creative`（创作中心）仍受通用偏好开关 `creative_enable` 控制：设置页里始终可见可排序，页面上按开关决定是否渲染。
- 设置入口 `activity/settings/SettingMySpaceActivity.kt`，适配器 `adapter/MySpaceSettingAdapter.kt` 单页双分区拖拽（两区都能排序、可互相拖入）。
- 加新入口时同步 `MySpaceConfig.ALL_ITEMS` 与 `MySpaceMenu.ITEMS` 并注册 Manifest；`MySpaceConfigTest.allItems_andMenuKeys_match` 会守卫两者一致。

### 3.2 三个基类层级

```text
AppCompatActivity
  └─ BaseActivity                ← 主题应用、方向、DPI/边距、EventBus 注册、onKeyDown(MENU→finish)
       ├─ InstanceActivity       ← 一级页：MENU 键/顶栏 → 打开 MenuActivity；BiliTerminal.setInstance(this)
       │    └─ RefreshMainActivity  ← 一级页 + 下拉刷新 + 上拉加载（自带菜单按钮）
       └─ RefreshListActivity    ← 二级页 + 下拉刷新 + 上拉加载（顶栏点击 = finish）
```

**选哪个基类**：

| 场景 | 继承 |
| --- | --- |
| 一级页面（菜单能直达） | `InstanceActivity` 或 `RefreshMainActivity` |
| 二级页面（列表 + 分页） | `RefreshListActivity` |
| 二级页面（普通） | `BaseActivity` |

**两级页面的区别在于顶栏点击行为**：`BaseActivity.onStart()` 里 `if (this !is InstanceActivity) setTopbarExit()`——即非一级页点顶栏就 `finish()`；一级页由 `InstanceActivity.setMenuClick()` 改成打开菜单。

**主界面返回菜单**由 `InstanceActivity` 和 `MenuActivity` 各自的 `MainBackHandler` 调用 `BackExitPolicy` 决定。开启 `BACK_TO_MENU` 时，栈底主页和从启动页或菜单打开的一级栏目复用 `menuClick`。非栈底栏目同时核对 `from` 与 `MenuActivity.btnNames` 中的注册类，避免把透传 `from` 的缓存文件夹或从「我的」进入的「稍后再看」当作主页。菜单收到返回时处理双击确认和退后台，正常退出用 `finishAffinity()` 一并关闭下层页面。菜单顶栏仍只关闭菜单。

Android 13 及以上在页面恢复时按开关启用 AndroidX 返回回调。回调转给当前页的 `onBackPressed()`，让短视频面板、排序和多选优先处理。转发期间临时停用回调，避免子页调用 `super.onBackPressed()` 时递归分发。

**表冠入口与分发（12.14 基线 + CN Wear Overlay 实验）**

- `BaseActivity`、独立的 `PlayerActivity` 和 `TerminalDialog` 的弹窗在窗口入口调用 `RotaryOverlay.dispatch`。传统 View 显式使用 CN Wear Overlay 1.3.1 的输入转换：只对库识别的 OPPO 表冠分发编码器副本，副本未消费才回退原事件一次，退出时只回收副本。短视频在基类的 `onBeforeViewMotion` 接收转换后的输入。
- `BaseActivity` 先让页面处理专用操作，再由 `CrownScrollController` 路由编码器事件。默认开启，不依赖设备枚举。未消费时继续走控件和 DecorView 兜底。手动关闭适配时系统优先。
- `CrownTuning` 直接读取表冠设置。兼容模式使用独立的手动开关键，避免旧自动判档绕过控制器。图片、视频、音量和短视频仍由页面自行判断，独立播放器不继承 `BaseActivity`。
- 输入转换不做二次缩放。库激活时，`RotaryOverlay` 只为表冠跟踪当前目标，按列表实际滚动回调或容器 `scrollY` 的变化确认位移，最多等待 100 ms、每次至多请求一次触感。下一次滚动或触摸按下取消旧观察；不覆盖已有监听，不全局重映射点击触感。

**应用内表冠采集（26.12.30）**

- 默认构建使用 `src/noCrownCapture` 的空挂点，采集实现、专用资源、测试、设置项和搜索入口均不启用。仅在实验通道显式传入 `-PcrownCapture=true` 时编入 `app/src/crownCapture`，本次参数为 `-Pchannel=exp -Pseq=3 -PcrownCapture=true`。
- `CROWN_CAPTURE_ENABLED` 默认开启，只控制浮钮，不恢复采集会话。点 × 和设置开关共用存档。关闭时摘除浮钮和观察器，放弃未完成的引导，结束并保存自由记录。保存成功只在本次进程隐藏浮钮。
- `BiliTerminal` 随前台 Activity 挂卸 `CrownCapturePanel`，`CrownCapture` 持有进程内会话。`RotaryOverlay.dispatch` 在转换前只采原始输入一次。点按引导拦截底页滚动；长按自由模式透传，换页重挂观察器。最后一个页面停止且不是配置切换时，取消引导或结束并保存自由记录。
- `CrownCaptureLog` 在事件有效期内快照每个指针 0–63 轴，历史样本逐点展开；日志头有机型和轴名表。`eventUptimeMs` 与 `receivedUptimeMs` 分别是系统事件和接收时间，墙钟由采集起点换算。`CrownCapturePlan` 按事件时间划分 `[3000,4000)`、`[7000,10000)`、`[13000,18000)` 毫秒，轮次 0 表示准备期或轮外。三轮最多留存 8192 份指针快照，汇总另列截断数。
- 自由模式下 `CrownScrollObserver` 在页面和 `TerminalDialog` 追加监听：列表只用非零 `onScrolled`，普通容器按窗口通知对比偏移，同帧可能合并。`sample` 和 `scroll` 不强制一一对应。`CrownScrollStream` 用有界队列交给文件线程，按 UTF-8 完整行（含换行、汇总）限制 100,000,000 字节，末行记录停止原因和队列丢弃数。
- `CrownCaptureStore` 只写公共 Download 下的 JSONL。Android 10 起走 MediaStore 的待发布文件，旧系统先检查存储权限、原子占用新文件名。引导写入失败可在进程内重试，自由模式失败需重新采集。

### 3.3 导航坑（两条均已在 26.09.08 修复）

- **MENU 键双重触发**：`InstanceActivity.onKeyDown` 打开 MenuActivity 后原本继续走 `super`，被 `BaseActivity.onKeyDown` 又 `finish()` 当前页。现在前者消费按键并 `return true`。
- **`from` 参数传不出去**：`InstanceActivity.menuClick` 原本判的是刚 new 出来的空 Intent（恒 false），现改为读 `getIntent().getStringExtra("from")`。

> 新增菜单跳转时仍要注意：`MenuActivity.btnNames`、`MenuConfig`（`BASE_ITEMS` + 一条 `ensureXxx` 回填 + `saveEnabled` 记状态）、主清单与 debug 清单（后者那份「开放给 adb」的 `exported=true` + `DUMP` 声明，`DebugActivityExportTest` 会核对）四处必须同步（见 3.1 与 `docs/agents/dev-conventions.md`「新增菜单页」）。

---

## 4. 依赖获取方式（没有 DI）

| 依赖 | 获取方式 | 位置 |
| --- | --- | --- |
| Application 级 Context / 工具 | `BiliTerminal.context`（**静态字段**，`@JvmField`，直接引用） | `BiliTerminal.kt:48` |
| 当前栈顶 Activity | `BiliTerminal.getInstanceActivityOnTop()`（`WeakReference`） | `BiliTerminal.kt:90` |
| 内容缓存 / 数据源 | `TerminalContext.getInstance()`（`InstanceHolder` 懒汉单例） | `TerminalContext.java:371` |
| 网络客户端 | `NetWorkUtil.getOkHttpInstance()`（`volatile` 字段 + 双重检查锁，26.12.14 由 CAS 自旋改来） | `NetWorkUtil.java:53,237` |
| 设置读写 | `SharedPreferencesUtil` 静态方法（`sharedPreferences` 静态字段） | `util/SharedPreferencesUtil.java` |
| 跨页事件 | **EventBus**（greenrobot），`SnackEvent` 为 sticky | `BaseActivity.kt:291-297,355-358` |
| 线程/协程 | `CenterThreadPool` 静态方法 | `util/CenterThreadPool.java` |

**这意味着**：任何新增功能都可以在任何地方 `BiliTerminal.context` / `TerminalContext.getInstance()` 直接取到全局对象，**不需要也无法用注入**。代价是全局可变状态遍地，测试困难。

---

## 5. 数据流模式

项目里只有**两种**数据流写法，没有第三种：

### 5.1 命令式（绝大多数页面）

```kotlin
CenterThreadPool.run {                       // 后台线程
    try {
        val data = XxxApi.getSomething(id)   // 同步阻塞网络请求
        runOnUiThread { adapter.setData(data) }
    } catch (e: Exception) {
        report(e)                            // BaseActivity.report → MsgUtil.err
    }
}
```

### 5.2 LiveData 式（详情页）

`TerminalContext` 提供 `getVideoInfoByAidOrBvId()` / `getArticleInfoByCvId()` / `getDynamicById()` / `getOpusById()` / `getLiveInfoByRoomId()` / `getReply()`，内部：

```text
LruCache<String, Object>(10) 命中？ → MutableLiveData(Result.success(缓存对象))
                    ↓ miss
CenterThreadPool.supplyAsyncWithLiveData { fetch...().getOrThrow() }
```

- 缓存键格式：`ContentType.getTypeCode() + "_" + id`（如 `video_12345`）。
- `Result` 是项目自己实现的类（`util/Result.java`），不是 Kotlin 的。
- 缓存容量仅 10 条，且**不区分 aid/bvid**——见第 7 节坑点。

### 5.3 线程约定

`CenterThreadPool`（`util/CenterThreadPool.java`）：

- `run(Runnable)` → 实际走 `Dispatchers.IO` 协程（`Build.VERSION.SDK_INT < 17` 的原生线程池分支在 minSdk 19 下**永不执行**，是死代码）。
- `supplyAsyncWithLiveData(Callable<T>)` → `LiveData<Result<T>>`，失败自动 `MsgUtil.err(e)`。
- `observe(Future<T>, Consumer<T>)` → 自动切主线程。
- `runOnUiThread(Runnable)` → `Handler(Looper.getMainLooper()).post`。

**改功能注意**：API 层全部是**同步阻塞**方法，调用方负责丢到后台线程。若在主线程直接调 `XxxApi.getXxx()`，会触发 `NetworkOnMainThreadException` 或卡顿。

---

## 6. 网络层

### 6.1 `NetWorkUtil`（`util/NetWorkUtil.java`，唯一出口）

- **单例 OkHttpClient**，`followRedirects(false)` + 自定义拦截器手写重定向（`b23.tv` 短链走 `RedirectHandler` 回调）。
- **DNS 强制 IPv4**（`Inet4Selector`，注释称 IPv6 请求有异常）。
- **`callTimeout` 有意不设**（`util/NetWorkUtil.java:144-145` 有注释）：这一个单例 OkHttpClient 同时跑 API 与大文件流式下载，而 `callTimeout` 覆盖「整个调用含读完 body」，会掐断正常的长下载。**别按「统一设超时」的直觉把它加上去**；要限时请用 `connectTimeout`/`readTimeout`。
- **Cookie 管理**：内存缓存 `cachedCookies` + `webHeaders` 静态 `ArrayList`（**索引 1 存 Cookie 字符串**）。`putCookie`/`setCookies` 的 `synchronized` 与 `saveCookiesLocked()`（`saveCookiesFromResponse` 的加锁主体）共用同一把 `NetWorkUtil.class` 锁。
- **Set-Cookie 合并必须走 `util/CookieJarPolicy.kt`**（26.11.06）：`saveCookiesLocked()` 只负责域过滤（`CookieDomainPolicy`）与服务端来源判定，解析/合并/拼接交给这个纯策略。硬规则：`CREDENTIAL_KEYS`（`SESSDATA` / `bili_jct` / `DedeUserID` / `DedeUserID__ckMd5` / `sid`）**任何响应都不得删除或清空**（只由登录 / 切号 / 退出这些显式动作改写），非凭据键按 `Max-Age=0` / `Expires` 正常删除，空值写入一律忽略，输出无尾随 `"; "`。**别再把合并逻辑散回 Java 方法里**：旧实现会因一条 `SESSDATA=` 直接把登录态抹成空串（`SplashActivity.hasLocalSession()` 判空 → 清整套凭证），且 `"; "` 之外的分号分隔会把属性当值存下来。
- **`SharedPreferencesUtil.sharedPreferences == null` 时不得写 Cookie**：`getCachedCookies()` 此时返回空串，从空串合并出来的串只剩本次响应那几个键，`SESSDATA` / `DedeUserID` 会直接消失（`saveCookiesLocked` / `putCookie` 都已加就绪检查）。
- **短信登录**（反馈 #715）。按公开快照 `bilibili-API/docs/login/login_action/SMS.md`，发送成功的手机号、通道、会话和短信凭据一起保存在 `SMSLoginFragment`。提交验证码用 `NetWorkUtil.postLoginForm` 走隔离客户端，`SmsLoginCookies` 合并本次响应头与响应体，保留已有设备 Cookie，校验后才由 `AccountManager.applyCredentials` 切换。
- **账号代际隔离**（26.11.02，修账号切换凭证串号）：`NetWorkUtil` 维护 `private static volatile long accountGeneration`；四个请求构造点统一走 `newTaggedRequestBuilder()`，把**请求发出时**的代际 `tag(Long.class, …)` 打在请求上；`saveCookiesFromResponse()` 在 `synchronized (NetWorkUtil.class)` 内先比 `isStaleGeneration(请求代际, 当前代际)`，**代际不符的 `Set-Cookie` 直接丢弃**（落一行 `Logu.d("saveCookiesFromResponse", "丢弃旧账号代际的 Set-Cookie…")`）。写全局登录态的入口统一走 `AccountManager.applyCredentials(...)` / `AccountManager.clearCurrentLogin()`：它们内部调 `NetWorkUtil.applyAccountCookies()`（同一把锁里 `accountGeneration++` 再落 Cookie），并重置 `AccountStateStore` 与 `CookieRefreshScheduler` 的按账号缓存。**别在别处直接 `NetWorkUtil.setCookiesString()` 写登录态**——那样不升代际，切号瞬间在飞的旧请求回来仍会把 Cookie/csrf 写回新账号。
- **Web Cookie 刷新顺序**（26.11.06，`api/CookieRefreshApi.refreshCookie()`）：`cookie/refresh` 会换发新 Cookie 与**一次性轮换**的 `refresh_token`，`confirm/refresh` 才让旧 Cookie 失效。所以顺序固定为「拿到新 `refresh_token` 立刻落盘 → 校验新 `SESSDATA`/`DedeUserID`(与 mid 一致) 都已进本地 → 才 confirm → `AccountManager.applyCredentials()` 原子落库（升代际）」。返回 `RefreshResult{OK, RETRY, NEED_LOGIN}`：只有 `-101` 是 NEED_LOGIN，**但 NEED_LOGIN 不等于登出**——调用方只提示、不清凭证（26.11.22 起，理由见 §7.72），其余失败一律 RETRY 且保留本地凭证。接口语义见 `docs/bilibili-api-notes.md` §13。
- **刷新链路的互斥与台账**（26.11.22，`util/RefreshGuard.java` + `AccountManager.commitRefreshedSession`）：两条刷新入口（启动页 / 定时器）＋ confirm 全部 `synchronized (RefreshGuard.LOCK)`；新凭据只走 `AccountManager.commitRefreshedSession(expectedCookies, expectedRefreshToken, newCookies, newRefreshToken, accessKey)` 做三重 CAS 后**一次性原子落盘**，旧口令同时写进 `PENDING_CONFIRM_KEY` 供事后补发（`CookieRefreshApi.confirmPendingRefresh()`）；APP token 例行刷新受 `util/AppTokenRefreshPolicy` 约束（26.11.26 起按响应里的有效期定到期时刻、进续期窗口才刷，拿不到有效期时退回 7 天兜底）。详见 §7.72。
- **csrf 唯一入口**（26.10.04 批次 2，台账 A1）：`currentCsrf()`（`:432`）＝ `pickCsrf(getCachedCookies(), 快照)`（`:443`，纯逻辑、有单测），优先取实时 Cookie 里的 `bili_jct`，取不到才退回 `SharedPreferencesUtil.csrf` 快照；`saveCookiesLocked()`（`:510` 附近）在落 Cookie 时**顺手回写**快照。**所有 POST 的 csrf 都必须调它，不要再直接读 `SharedPreferencesUtil.csrf`**——`bili_jct` 随 Cookie 刷新轮换，用旧快照会静默拿 `-111`（现象是「点赞/评论偶尔点了没反应」）。原来 14 个 `api/` 类里散布 41 处直接读快照的代码已全部收敛到这一处。
- **HTTP 追踪**（26.10.14）：`HTTP_TRACE` 静态开关（默认 false，只有 Agent 测试模式会打开）控制 `HttpTraceInterceptor`，每次请求落一行 `方法 脱敏URL -> 状态码 (耗时ms) | req=… | res=…`。三条硬约束：开关关闭时只做一次 boolean 读就透传；**只预览文本类响应**（视频/图片等二进制跳过，否则每次播放都白读磁盘）；用 `peekBody` 而非 `body.string()`——后者会把流读干，调用方拿到空 body。URL 里 `access_key`/`csrf`/`bili_jct` 等查询参数值一律替换成 `***`（`maskUrl`，与审计 S2「只记 Cookie 键名」同一原则）。
- **风控重试**：`executeJsonWithRiskRetry` 对 `code == -352 / -412` 重试；视频摘要通过 `getJsonWithTimeoutRetry` 额外识别顶层 `-504`、`504` 和 HTTP 504，与风控码共用次数上限；`executeWithDoctypeRetry` 对返回 `<!doctype`（被风控拦成 HTML）的响应重试。重试次数/间隔读 SharedPreferences（`api_retry_max_times`、`api_retry_interval_seconds`）。**注意调试桥的 `http` 命令不用这个默认重试**：它跑在广播的 `goAsync()` 窗口里，按 8s+16s×5 次重试会直接把广播拖成 ANR，所以另建了一个连接 5s / 读 8s 的短超时 client。
- **隐私模式**：`getJsonPrivacy()` 用 `buildGuestCookieString()` 剔除 `SESSDATA/bili_jct/DedeUserID/sid` 等登录 Cookie。
- **参数构造**：`FormData` 类，内部 `URLEncoder.encode`，默认**不**自动加 `access_key`（注释：web 接口带 access_key 会触发风控）。
- **连通性判断（26.10.25）**：`isNetworkAvailable(Context)`（`:693`）只做本地查询（`ConnectivityManager.getActiveNetworkInfo()`，不发请求、毫秒级），异常 / 取不到一律返回 `true`（fail-open，判断不出来就退回原来的失败路径）。故意用已废弃 API（`minSdk 19` 上不用 `NetworkCapabilities`）。目前唯一用途是启动页断网兜底（`SplashActivity`），**需要判断网络时别再另写一份**。
- **裸 deflate 解压**：`decompress(byte[])`（26.09.11 起为本工程唯一实现，原先
  `DownloadService`/`DownloadActivity`/`PlayerActivity` 各有一份逐字相同的副本）。
  解压失败回退原数据；`Inflater` 持 native 资源，统一在 `finally` 里 `end()`。
  注意与 `api/UserInfoApi.decompressResponse`（br + gzip）**不是同一件事**，不要互相替换。

### 6.2 WBI 签名（`api/ConfInfoApi.java`）

- `signWBI(url_query)`：取 `nav` 接口的 `wbi_img` → `img_key + sub_key` → 经 `MIXIN_KEY_ENC_TAB` 重排取前 32 位得 `mixin_key` → 参数排序 + `&wts=` + `mixin_key` 做 MD5 得 `w_rid`。
- `mixin_key` **每天只刷新一次**（`getDateCurr()` 写 SharedPreferences 的 `last_wbi`）。
- 结果缓存用 3 个 `volatile` 字段（`lastWbiQuery/lastWbiWts/lastWbiSignedUrl`），**非原子**——极端并发下可能读到"query 已换、签名未换"的组合。

### 6.3 API 层组织

`api/` 目录下约 41 个类，每个对应一个 B 站功能域，**全部**通过 `NetWorkUtil` 发请求、用 `org.json` 手工拆包。没有 Retrofit、没有数据类映射（除 `model/` 下少量 POJO）。

### 6.4 明文流量与凭据保护（26.09.13 加固，改网络/清单前必读）

三条要求，改动时别破坏：

1. **不新增明文接口**。`AppInfoApi` 原先 4 处 `http://api.biliterminal.cn` 已全部改为 `https://`（实测该域 https 正常返回 200）。新的自建接口一律用 https（26.10.09 新增的 `rebiliterminal.zsapp.asia` 就是 https，见 §6.5）。
2. **`AndroidManifest.xml` 不再全局开 `usesCleartextTraffic`**，改走
   `res/xml/network_security_config.xml`：`base-config` 禁止明文，只对 `bilibili.com` /
   `hdslb.com` / `bilivideo.com` / `afdiancdn.com` 放行。之所以不能一刀切禁明文，是因为解析层
   仍有若干 `"http:" + url` 的拼接（`LiveCardAdapter` 直播封面、`OpusParagraph` 图片）。
   `SearchApi` 的封面/头像已于 26.10.24 统一改走 `httpsUrl()`（`//` 开头才补 `https:`，已是绝对地址的原样保留），
   不再是"拼 http 再用白名单兜"的那一类。**若要把剩下的也改成 https，必须先在真机验证对应 CDN
   节点支持 https，再把域名从白名单移除。** 新增需要明文的域名要显式加进白名单并说明原因。
3. **登录凭据不得随备份外流**。所有 Cookie / 账号态存在 SharedPreferences，
   故 `android:allowBackup="false"`，并用 `res/xml/backup_rules.xml`（API ≤30）与
   `res/xml/data_extraction_rules.xml`（API 31+）排除 `sharedpref` 与 `database` 两个 domain。
   `:brotlij` 模块的清单自带 `allowBackup="true"`，因此主清单上必须带
   `tools:replace="android:allowBackup"`，否则清单合并直接失败。

> 组件导出面已收敛：除 `SplashActivity`（LAUNCHER）与 `GetIntentActivity`（外链/分享，
> 二者有 `<intent-filter>`）外，其余 Activity 一律 `android:exported="false"`。
> **新增 Activity 默认写 false**，只有确实要被外部应用拉起时才开，并说明理由。

### 6.5 自建反馈 / 公告 / 匿名统计（26.10.09 新增，动这一块之前必读）

这条链路和上游 `api.biliterminal.cn` 是两套服务器：域名、code 约定、已读计数都分开。

**但公告只有一个源**（26.10.23 起）：客户端不再直连上游公告接口；上游公告由本服务端用
标准库 `urllib.request` 拉取，管理员在控制台**逐条**审核后透传（`source=relay`），
未审核 / 被拒绝的对客户端不可见。客户端侧因此没有「两路合并」，也不再有「部分公告源连不上」的提示。

**服务端**（在本项目自己的 HK 服务器上，不在本仓库运行时里）

- 代码 `server/rebiliterminal_api.py`（FastAPI + SQLite，无 ORM）、`server/console.html`（管理控制台前端）、
  `server/selftest.py`、`server/backup.sh`、`server/requirements.txt`、`server/rebiliterminal-api.service`、
  `server/nginx/rebiliterminal.zsapp.asia.conf`、`server/nginx/console.zsapp.asia.conf`、`server/README.md`
- 部署形态：`/opt/rebiliterminal-api/`，systemd 单元 `rebiliterminal-api`，uvicorn 监听 `127.0.0.1:8788`。
  **两个域名共用一个进程**，靠 nginx 分工：
  - `https://rebiliterminal.zsapp.asia/terminal/` 只给客户端用（证书走 acme.sh，非宝塔站点表）
  - `https://console.zsapp.asia/` 是管理控制台，`/terminal/*` 在这里返回 404
  数据在 `/opt/rebiliterminal-api/data.db`；改服务端代码后要 `systemctl restart rebiliterminal-api`，
  **只改 `console.html` 不用重启**（服务端按 mtime 缓存，覆盖文件即可生效）；改 nginx 后
  `nginx -t && nginx -s reload`。
- 后台入口有三个，凭据任一即可：WebUI 登录（`console.zsapp.asia`，口令换 HttpOnly 会话 Cookie，
  前端零外部依赖、手写内联 SVG 图表）、旧的 `GET /admin?token=<REBILITERMINAL_ADMIN_TOKEN>` 纯 HTML 看板、
  或 `X-Admin-Token` 头。**WebUI 的 CSRF 防线**是 `SameSite=strict` + 状态变更接口强制
  `Content-Type: application/json`（两道互相独立）。
- 反馈 / 崩溃带「已处理」开关（26.10.11 加）：`GET /admin/api/feedback|crash[?pending=1]` 多回一个
  `handled`，`POST /admin/api/{feedback,crash}/handled` ← `{id, handled?}`。
  **它只是后台的阅读状态**——不删数据、不影响客户端上报（`handled` 列一直存在，此前无接口可改）。
- **单独回复**（26.10.14 加）：`POST /admin/api/feedback/reply` ← `{id, content, title?}`。
  做法是**把回复写成一条定向公告**（`announcements.target_install_id` / `target_device_key` 非空），
  并顺手把原反馈标成已处理。**客户端零改动** —— 可见性靠 `X-Install-Id` 头判定，
  而 `TerminalApi.headers()` 本来就一直带着它。
  - **可见性必须下推到 SQL 的 `WHERE`**（见 `_VISIBLE_SQL`）。若捞出来再在 Python 里过滤，
    `LIMIT 100` 会被「对当前用户不可见的定向公告」占满，该用户的公开公告就**永远拉不到**
    —— 游标不推进 → 每次查同一段 → 永久饥饿。`selftest.py` §17 专门钉这条。
  - 定向公告复用同一个 `ANN_ID_OFFSET` 和同一个客户端游标，**不需要独立 id 空间**：
    正因为可见性下推了，被过滤掉的 id 在该用户的查询里「根本不存在」。
- **删除**（26.10.14 加）：`POST /admin/api/{feedback,crash}/delete` ← `{id}`。硬删、不可逆，
  兜底是每日备份（保留 14 天）。**不给 `installs` 开删除口** —— 删安装行会让唯一设备数与
  当日新增回退，那是数据失真，不是清理。
- **设备视图**（26.10.14 加）：`GET /admin/api/devices[?coexist=&version=&brand=&q=&limit=&offset=]`。
  **按 `dev_key` 聚合，一行一台设备** —— 一台双版本手机在 `installs` 里是两行，平铺会被读成两台设备。
- **上游公告透传**（26.10.23 加，`SCHEMA_VERSION=4`）：客户端不再直连上游公告，改由服务端用标准库
  `urllib.request` 拉（`UPSTREAM_ANN_URL`，可用环境变量 `REBILITERMINAL_UPSTREAM_ANN_URL` 覆盖，
  超时 10s，跑在 `run_in_threadpool` 里）。`announcements` 加 `source`（`local`/`relay`，缺省 `local`）、
  `origin_id`（上游 id，仅 relay）、`relay_state`（`pending`/`approved`/`rejected`）；新增 `meta` 键值表存
  `relay_last_pull`。`relay_state='approved'` 才进 `_VISIBLE_SQL`（pending / rejected 对客户端与 `from`
  差量都不可见）；同一上游 `origin_id` 靠部分唯一索引
  `idx_announcements_origin ... WHERE source='relay'` 去重（**不能写进 `SCHEMA`**，老库那时还没有该列）。
  管理接口：`GET /admin/api/announcement/relay`（三组 + `last_pull`）、
  `POST .../relay/refresh`（拉取并 upsert，已存在条目只更新正文/时间、保留审核结论；**上游失败回
  HTTP 200 + `{code:1,msg}`，不抛 500**）、`POST .../relay/decision` ← `{id, decision: approve|reject}`
  （reject 对已透传项即「停止透传」，再次 approve 可恢复；refresh 不会复活 rejected）。
  控制台有独立页签「上游透传」（26.10.23 v5 起从公告页搬出，页签角标 = 待审条数）。
  **拉取不再依赖有人开控制台**：FastAPI `startup` 起一个 daemon 线程，每
  `REBILITERMINAL_RELAY_PULL_INTERVAL` 秒（默认 `3600`，`0` 关闭）拉一次；启动时按
  `relay_last_pull` 倒推等待（重启不多拉），从没拉过则 5s 后补，失败只 warning + 退避至多
  10 分钟、不写脏 `last_pull`。等待时间抽成纯函数 `_relay_wait_seconds(last, interval, now)`
  由 §22.9 钉边界。控制台打开页签时若 `last_pull` 超过 1 小时只是**兜底补拉一次**（前端多为 0 请求）。
  `GET /admin/api/announcements` 仍只回 `source='local'` 的行；
  其中 `reply_feedback_id>0` 的定向回复不再显示在「公告」页（前端过滤），删除入口改到「反馈」对话的
  开发者气泡旁（`POST /admin/api/feedback/reply/delete` ← `{id}`，只删 `reply_feedback_id>0` 的行，
  回复气泡的数据里带内部 `ann_id` 供回传）。`server/selftest.py` §22 钉住可见性/幂等/审核结论保持/
  失败降级/v3→v4 迁移/定时拉取边界，§16b 钉住回复删除与「回复删除接口不能删普通公告」。
  **上线口径（26.10.23）**：生产三件套原本停在 26.10.17 基线（比仓库工作副本多出 `/admin?token=` 303 →
  HttpOnly 会话 Cookie、控制台 UI 打磨等），本次把 relay 改动**合并进生产基线**后再部署；工作副本已同步为
  合并产物。以后改 `server/` 先 `ssh HK` 取生产文件再 diff，**别拿本地旧文件直接覆盖**。部署与冒烟记录见
  `docs/review/fix-progress.md` §3.56。
- 接口（成功一律 `code=0`，HTTP 恒 2xx）：
  - `GET /terminal/health`
  - `GET /terminal/announcement/get_list[?from=<id>]` → `{code:0,data:[{id,ctime,title,content,source}]}`。
    `source` 是 `"local"`（本项目公告）或 `"relay"`（上游透传，缺省按 `local` 解析）。
    `id` 是本地 `announcements` 自增 id **+ 1000000000**（本项公告与透传公告共用这一个 id 空间，
    透传行另存 `origin_id` 去重，id 早已和上游 id 空间错开）；
    不带 `from` 是列表页（倒序），带 `from` 是启动弹窗的差量（只回 `id>from`，正序）。
    **只返回 `relay_state='approved'` 的透传行**，pending / rejected 不可见；
    **会按 `X-Install-Id` 过滤定向公告**（公开公告人人可见）。
  - `POST /terminal/telemetry/ping` ← `{install_id, device_key, version_code, version_name, is_beta, sdk, brand, device, abi, is_coexist}`
  - `POST /terminal/feedback/submit` ← `{install_id, device_key, category, content, contact?, mid?, version_code, version_name, sdk, brand, device}`
  - `POST /terminal/upload/stack` ← 崩溃载荷（见下，含 `device_key`）

**数据与迁移（26.10.14 加）**

- 库结构变更走 `init_db()` 里手写的 `migrate()`（`PRAGMA user_version` 记进度），
  **没有 Alembic**。每步先探测现状再动手，**幂等**，跑一半挂了重跑不炸。
- 迁移前必须 `sqlite3 .backup` 备份（**不能用 `cp`**：WAL 下会丢 `-wal` 里的最近写入）。
- `daily_active` 的主键从 `(install_id, day)` 换成了 `(dev_key, day)`（SQLite 改不了主键，只能
  建新表→搬数据→换名）。搬的时候按当时的 `installs.device_key` 折算，查不到的回落 `install_id`，
  所以**迁移前后行数不变**。
- **统计口径**：版本分布 = **当前在用版本**的快照，升级后旧版本计数减少是**期望行为**。
  26.10.14 用户明确确认过，**不要**再引入 `install_versions` 那类历史版本表。
- 写入一律**空值不覆盖**（`_db_ping` 里的 `CASE WHEN`）：客户端某次上报空 `abi`，
  不该把库里的有效值刷成空 —— 那会让分布图凭空冒出 `(未知)` 分组、原分组同时 -1，
  这正是「统计异常波动」的主要来源。`is_beta` / `is_coexist` 同理用「没报就保留」，
  否则老客户端会把共存版误刷成普通版。

**客户端**

- `api/TerminalApi.java` 是这条链路唯一的出口：`BASE_URL = https://rebiliterminal.zsapp.asia/terminal`。
  请求与解析分离——`buildPingPayload` / `buildFeedbackPayload` / `buildCrashPayload` /
  `parseAnnouncements` 都是可在 JVM 上跑的纯函数，
  单测在 `app/src/test/java/com/RobinNotBad/BiliClient/api/TerminalApiTest.kt`。**改字段先改纯函数和测试。**
- **公告客户端链路**（26.10.23 改为单源）：`TerminalApi.parseAnnouncements` 解析 `source`
  （缺省 `local`）→ `model/Announcement.isRelayed()`；列表页 `activity/settings/AnnouncementsActivity.kt`
  只调 `getOwnAnnouncementList()`；启动弹窗 `TerminalApi.checkAnnouncement()` 仍按
  `SettingsKeys.TERMINAL_ANNOUNCEMENT_LAST` 做差量（两种公告共用该游标）。
  透传公告点开后走 `MsgUtil.showText(title, content, relayed=true)` → `ShowTextActivity`
  顶部多一行来源说明（`text_announcement_relay_source`「此公告来自原版哔哩终端」），
  **只在正文页标注**，列表卡片不标。
- `util/TelemetryReporter.kt`：启动时一天最多 ping 一次，**只有请求成功才写回日期**（断网启动不浪费当天机会）。
- `util/CrashReporter.kt` + `util/CrashTrail.kt`：`ErrorCatch` 在崩溃瞬间把 `exception/message/thread/trail/uptime`
  塞进 Intent → `CatchActivity`（独立进程）在 `isCrashReportAutoEnabled()` 时自动上报，
  **与上游那个手动上传按钮互相独立**（自动上报故意不套上游的「已登录 + 异常类型白名单」两道限制，
  否则最需要看的样本恰好会被挡掉）。
- 关于页 / 设置页入口：`activity/FeedbackActivity.kt` + `res/layout/activity_feedback.xml`。
  入口挂在**关于页**（`activity_setting_about.xml` 的 `@id/feedback_entry`）与设置「关于与帮助」
  分组（`SettingGroupActivity.buildAboutGroup`）。挂关于页是因为**菜单结构对老用户是缓存的，新分组不会自动出现**。
- **「我的反馈」页面（26.10.16 客户端已实现）**：接口 `GET /terminal/feedback/mine`，
  靠 `X-Install-Id` 认领，返回摘要字段 + `handled` 状态 + **整条对话**（`replies`）。另认可选 `X-Mid` 头
  （登录用户换设备 / 重装后仍能找回）——**只在用户勾选了「附带账号 ID」时才带**，
  与提交反馈同一口径，没勾选就只认本机。
  `mid` 走**请求头**不走查询串：uvicorn 的 access log 会记完整 URL，放查询串等于把 UID
  写进服务器日志文件。
  状态文案用「**待受理 / 已受理**」，**不要写「已处理」**：`handled` 是开发者的待办状态，
  「无法复现」「不是 bug」也会被标掉，写「已处理」就是承诺了它做不到的事。
  - **客户端落点**：`api/TerminalApi.getMyFeedback()` + 纯解析 `parseMyFeedback()`、
    `feedbackHeaders()`（`headers()` 的副本，按需追加 `X-Mid`；**必须显式传它，绝不可改用
    `NetWorkUtil.getJson(String)` 单参重载**——那个重载用 `webHeaders`，第一项就是 `Cookie`）；
    `model/FeedbackItem.java`（Parcelable）、`adapter/FeedbackListAdapter.kt`、
    `activity/feedback/FeedbackListActivity.kt`（列表）与 `FeedbackDetailActivity.kt`（对话时间线 + 追加说明）。
    入口挂设置页「关于与帮助 → 反馈与统计」分组（`SettingGroupActivity`）+ `SettingsIndex` 搜索索引
    （**不新增菜单项**——菜单对老用户是缓存的，新菜单 key 不会自动出现）。
  - 服务端实现与字段表见 `server/rebiliterminal_api.py`（注意 `server/` **不入版本库**，
    见 `.gitignore`，只部署在服务器上）。
- **反馈对话：两侧消息合成一条时间线（26.10.16 新增）**。一条反馈下面现在**两侧**都有消息，
  `replies` 里按 `ctime` 交错返回，每项带 `author` 区分：
  - `author = "dev"` → 开发者回复，存在 `announcements`（`reply_feedback_id` 关联）。
    **沿用定向公告这条老路**：它顺带承担**启动弹窗通知**，动它风险大且收益为零。
  - `author = "user"` → 用户追加的说明，存在 `feedback_comment` 表。不对外可见、不参与公告差量。
  - **合并逻辑只有一份**（服务端 `_db_feedback_thread`），客户端 `/feedback/mine` 与管理台
    `/admin/api/feedback/detail` 的 `thread` 共用 —— 两边各写一份必然漂移。
  - **追加接口 `POST /terminal/feedback/reply`**（body `{id, content}`，身份全走请求头）：
    - **归属判据与 `/feedback/mine` 共用同一份 SQL 片段 `_MINE_SQL`**。两边一旦不一致，
      症状是「列表里看得到、却回不了」——用户只会觉得功能坏了，没人会想到是两条 SQL 漂移。
    - **不是自己的反馈与「不存在」返回同一个 `code=404`**：区分开就等于给了一个枚举 id 的探针。
    - **副作用：把 `handled` 置回 0（待受理）**。GitHub 的 reopen 语义 —— 开发者的
      `?pending=1` 列表与「待处理」计数会自动把它顶上来，**不必另建未读 / 提醒机制**。
    - 限流 20 次/时；内容上限 2000 字符（比首条反馈的 4000 小 —— 追加说明是补充，不该另起一篇）。
    - **没有删除接口**：用户删掉自己说过的话会让开发者看到的上下文缺失、排查到一半线索断掉。
  - **客户端**：`TerminalDialog.input()` 负责弹窗输入（多行框 + **固定底栏**按钮，输入框会长高，
    按钮跟着滚会被顶出可视区）；`TerminalApi.submitFeedbackReply()` 走 `postWithHeaders(..., feedbackHeaders())`
    —— **其余接口仍用 `headers()`**，不能把 mid 加进通用请求头（那等于对所有接口默认带 UID）。
    `FeedbackReply.author` / `isFromUser()` 区分两侧；**旧服务端不返回 `author`**，缺失 → 非用户，
    正好等于升级前「只可能有开发者回复」，不需要兼容分支。
  - **失败不能丢内容**：`TerminalDialog.input` 的 `onConfirm` 在 `dismiss()` **之后**才回调，
    拿不到「失败了就别关」这个中间态，所以失败时**重开弹窗并预填**（与 `FeedbackActivity`
    失败保留输入同一原则）。
- **日志能力（26.10.16 新增；崩溃 / 反馈「附带日志」的地基）**：`util/Logu.java` 的**内存环形缓冲**是 release 包唯一能拿到历史日志的手段。
  - **只记 W/E/F 级别**：`Logu.w/e/wtf` 本来就恒执行、本来就调 `getCaller()`，在这条路上做缓冲
    **不新增开关、不新增栈遍历，release 行为零变化**；`v/d/i` 受 `LOGV/LOGD/LOGI_ENABLED` 保护、
    release 下根本不执行——「详细模式」一开它们自动进缓冲，不需要额外逻辑。
  - **不落盘**：release 包 `LOG_TO_FILE = agentMode && …` 恒 false（`BiliTerminal.applyLogSwitches()`），
    磁盘日志只在 debug / agent 模式有；内存缓冲是不改这条前提就能拿到历史日志的唯一途径。
  - **容量上限 `RING_MAX_CHARS = 65536`（约 128KB 内存）**：`ArrayDeque<String>` + 累计字符数，
    超限从头部逐条淘汰（常数时间，不做数组搬移）；读写一律 `synchronized (RING)`
    （全工程 269 处 `Logu.*` 调用点可能来自任意线程）。**上限由 Binder 约束定**：
    崩溃快照要经 Intent extra 跨进程传给 `:error_activity`，Binder 事务上限约 1MB。
    API：`ringSnapshot()` / `ringChars()` / `ringClear()`。
  - **脱敏在 `util/LogSanitizer.kt`**（Kotlin object + `@JvmStatic`）：对任意文本按 `键=值` 模式脱敏
    （敏感键 → `***`，噪音键 → `…`），**不解析 URL**（日志行是任意文本）；有**快速路径**
    （先查 `键名=` 是否出现，没有就直接原样返回、不跑正则）；正则按**键名长度降序**拼接，
    避免 `token` 抢先匹配 `refresh_token` 前缀。键名清单直接复用
    `NetWorkUtil.SENSITIVE_QUERY_KEYS` / `NOISE_QUERY_KEYS`（这两个常量因此由 `private` 改 `public`，
    `maskUrl()` 逻辑一字未动）。
  - **`Logu.toFile()` 的顺序**：先脱敏 → 再 `shorten()` → 同时进内存缓冲与落盘。
    **先截断再脱敏会让超长行的凭证只被截掉一半、脱敏不完整**，别调换。
  - **崩溃路径跨进程那条坑**：`ErrorCatch` 在崩溃瞬间把 `intent.putExtra("ring_log", Logu.ringSnapshot())`
    带过去（与既有 `trail` 同一条路，只取值不做采集）；**`CatchActivity` 跑在 `:error_activity` 独立进程，
    那边的 `Logu` 缓冲恒为空**，所以它只能读 `intent.getStringExtra("ring_log")`、
    **不能**直接调 `ringSnapshot()`。
  - **合并进同一个 `log` 字段**：`util/CrashReporter.kt` 的 `buildPayload` / `upload` 加 `ringLog` 参数，
    用 `mergeLog()` 把页面轨迹与应用日志合并进同一个 `log`，中间是分隔行
    `\n\n--- 应用日志（内存缓冲，最近若干行）---\n`；任一段为空时不留孤零零的分隔符。
    **复用同一字段而非新增** → 服务端 `crash.log` 上限 200000 字符够用、**服务端零改动**，
    老数据（只有轨迹）与新数据在库里同构。
  - **反馈路径**：`TerminalApi.buildFeedbackPayload` / `submitFeedback` 加 `log` 参数
    （服务端该字段**可选**，老客户端不发就是空串）；本地导出走 `util/LogExporter.kt`
    （子线程把 `ringSnapshot()` 写成应用私有 `cache/terminal/rebili-log-yyyyMMdd-HHmmss.txt`，
    经 FileProvider + `ACTION_SEND` 分享）。
  - **`ringClear()` 的取舍**：只在「勾选了附带」且「提交成功」时清空——没勾选就没送出去、
    失败要留着重试；勾选 + 成功说明这份日志已被用户授权送出。
- **隐私同意闸门**（26.10.09 二次确认）：启动时 `SplashActivity.proceedSplashFlowWithPrivacyGate()`
  先看 `TerminalApi.needsPrivacyConsent()`，为真就弹一次 `TerminalDialog.choice`（`setCancelable(false)`，
  两条路都继续启动，不拦人）。状态由两个键**分开**表示：
  `SettingsKeys.PRIVACY_CONSENT_VERSION`（同意到哪个版本 → 决定**能不能上报**）与
  `SettingsKeys.PRIVACY_PROMPTED_VERSION`（表过态到哪个版本 → 决定**还要不要弹**）。
  分开的理由：「不同意」也是一次回答，不该每次启动再问；而同意版本号保持原值，
  就自然实现了「App 照常用，只是不上报」。于是：
  `isTelemetryEnabled() = hasPrivacyConsent() && getBoolean(TELEMETRY_ENABLE, true)`，
  `isCrashReportAutoEnabled()` 同理——**没同意就绝不上报这件事不依赖任何调用点自觉**，闸门收在 `TerminalApi` 里。
  设置页里用户**主动打开**开关时回调 `recordPrivacyConsentFromSettings()`（打开即重新同意，
  且只记版本号、不碰另一个开关）。**改隐私文案就要把 `TerminalApi.PRIVACY_VERSION` +1**，
  否则老用户不会被再问一次。单测：`app/src/test/java/com/RobinNotBad/BiliClient/api/TerminalPrivacyConsentTest.kt`。
  - **设置页开关的写入顺序不能反**：`activity/settings/SettingsAdapter.kt:201-207` 是**先写
    SharedPreferences、再回调 `onChange`**，所以 `onChange` 里读到的已经是新值。依赖这个顺序的代码
    （如 `recordPrivacyConsentFromSettings()`）不要改成「先回调、后写入」。
  - **「不同意」的提示为什么弹在新页面上**：「不同意」的提示走 `MsgUtil.showMsgLong` 的 sticky
    `SnackEvent`：闪屏（`SplashActivity` 是 `Activity`，**不是** `BaseActivity`）不消费事件，
    由下一个 `BaseActivity` 在 `onResume` 取出显示并 `removeStickyEvent`，于是刚好弹一次、弹在新页面上。
    **是有意为之，别改成 Toast。**

**红线（改这里时不要踩）**

1. **绝不复用带 Cookie 的重载**。`NetWorkUtil.getJson(String)` / `postJson(String,String)` 单参重载用的是
   `webHeaders`，第一项就是 `Cookie`，会把 SESSDATA 发到自建服务器。自建请求必须显式传
   `TerminalApi.headers()`（是 `AppInfoApi.customHeaders` 的**副本**，加 `X-Install-Id` 后使用；
   用副本是为了不污染上游那份共享静态列表）。
2. **隐私承诺与开关必须一致**。加遥测时同步改了两处用户可见文案：
   `strings.xml` 的 `about_to_uncle` 与 `text_setup_introduction`（原本写的是「不会收集任何…隐私信息」），
   并且加了一道**可执行的**同意闸门（见上一条「隐私同意闸门」，`TerminalApi.PRIVACY_VERSION`）。
   三个开关 `SettingsKeys.TELEMETRY_ENABLE` / `CRASH_REPORT_AUTO` / `FEEDBACK_ATTACH_MID`
   默认分别是 `true` / `true` / `false`，都能在设置里关。**以后再往上报载荷里加字段，
   先把 `about_to_uncle`、`text_setup_introduction`、`privacy_consent_message`、以及三条
   `desc_setting_*` 说明一起改掉，并把 `PRIVACY_VERSION` +1。**
   26.10.14 加 `device_key` 时就是这么办的（`PRIVACY_VERSION` 1 → 2）：那三处原文写的是
   「不读取 ANDROID_ID 等任何设备唯一标识」，而新方案正是拿它派生哈希，属于实质变化，
   不改文案就是自相矛盾。改完老用户会重看一次同意弹窗，这是**有意的**。
3. **账号 ID 默认不带**。`mid` 只在 `FEEDBACK_ATTACH_MID` 打开时才有值，关掉时传 `0`
   （服务端那条记录里根本不会有这个值，不是「传了但不显示」）。
   **服务端侧同样不存 IP、不存 Cookie**：IP 只用于限流计数、**不入库**。服务端自身的说明在
   `server/README.md`——注意 `server/` 自 26.10.14 起**已移出版本库**（见 `.gitignore`），
   只部署在服务器上，所以改服务端时别指望从仓库里能找到它。
4. `install_id` 是首次调用 `getInstallId()` 时生成的随机 UUID（`SettingsKeys.TELEMETRY_INSTALL_ID`），
   与账号无关，卸载重装即换新。
   **26.10.14 起另有 `device_key`**（`TerminalApi.getDeviceKey()`，存 `SettingsKeys.TELEMETRY_DEVICE_KEY`）：
   它是 `sha256(ANDROID_ID + 固定盐)` 的截断值，**只上报哈希，原始 ANDROID_ID 不上报也不落库**。
   存在的唯一理由是普通版与共存版包名不同、`install_id` 天然是两个值，必须有设备级标识才能合并成一台。
   两个 flavor 用同一签名 → 系统给的 `ANDROID_ID` 相同 → 哈希相同。
   **若将来两个 flavor 换成不同签名，这个去重会立刻失效**，换签名前先想清楚。
   取不到就返回空串，服务端 `dev_key_of()` 回落 `install_id`，统计不中断。
   盐是 `TerminalApi.DEVICE_KEY_SALT`，**改它等于把所有设备变成新设备**（唯一设备数会翻倍）。
   纯函数 `hashDeviceKey()` 可在 JVM 单测里直接验证形状（不碰 Android 运行时）。
5. 启动链路里 `TerminalApi.checkAnnouncement()` 与 `TelemetryReporter.reportIfNeeded()` 都**各自包了异常**：
   自建服务器挂了不能影响启动（`SplashActivity` 那一整段本来就有「任何失败都退化成进本地列表页」的约定）。
6. **服务端别把 sqlite3 直接写在 `async def` 里**。业务函数是 `async def`（要 `await request.body()`），
   但 sqlite3 是阻塞库 —— 所有库访问都走 `run_in_threadpool`（`server/rebiliterminal_api.py` 里
   `_db_*` 那批同步函数就是干这个的）。否则一旦撞上 `busy_timeout=15000`，整个事件循环卡 15 秒，
   连健康检查都不响应。同理 `connect()` 里的 `PRAGMA synchronous=NORMAL` 是写吞吐的关键，别删。
7. **控制台前端不引任何外部资源**（无 CDN、无图表库），否则国内外网一抖后台就打不开；
   口令只出现在 `POST /console/login` 的表单里，会话 Cookie 是 `HttpOnly`，
   前端 JS 读不到、URL 里也不带。旧 `?token=` 入口保留但只作兜底。
8. **公告只有一个源，别再引回上游直连**（26.10.23）：上游公告接口由服务端接、管理员逐条审核后
   透传；客户端 `AppInfoApi` 里的公告方法与 `TerminalApi.mergeAnnouncements` 已全部删除。
   改公告相关代码时**别恢复「两路合并」或「部分公告源连不上」的提示**，那是旧口径。

---

## 7. 改功能前必须知道的坑（按"会不会踩到"排序）

> 按关键词检索全文的 `### 7.x`。部分坑点（如 §7.56 收藏夹、§7.57 清晰度、§7.59 外置卷）位于 §9 后部。

### 7.1 本轮已修复（26.09.08，已验证，别再当 bug 修一遍）

| # | 位置 | 原问题 | 修法 |
| --- | --- | --- | --- |
| 1 | `api/PrivateMsgApi.java` | `!has && isNull` 恒等于 `!has`，`account_info` 为 null 的普通会话被误过滤 | 改用 `isNull("account_info")`；解析抽成纯函数 `parseSessionsList()` 并补单测（**26.11.20 起这条过滤整条移除**：系统会话必须有入口，见 §7.71） |
| 2 | `activity/base/InstanceActivity.kt` | MENU 键打开菜单后继续走 `super`，被 `BaseActivity.onKeyDown` 又 `finish()` 当前页 | 消费按键，`return true` |
| 3 | `activity/base/InstanceActivity.kt` | `from` 参数判的是刚 new 的空 Intent，恒 false | 改判 `getIntent().getStringExtra("from")` |
| 4 | `util/NetWorkUtil.java` | `saveCookiesFromResponse` 无锁，与 `putCookie`/`setCookies` 的 `synchronized` 不对称 | 抽出 `saveCookiesLocked()`，纳入同一把 `NetWorkUtil.class` 锁 |
| 5 | `api/ConfInfoApi.java` | WBI 缓存三个 `volatile` 分开赋值，可能读到"query 已换、签名未换" | 合并为不可变 `WbiCache` 对象，整体替换 |
| 6 | `util/MsgUtil.java` | sticky `SnackEvent` 显示后不移除 → 注册时收一次、`onResume` 再取一次，同页弹两次 | `processSnackEvent` 显示分支同时 `removeStickyEvent` |
| 7 | `util/TerminalContext.java` | 视频缓存 aid/bvid 键不一致，bvid 路径**永远 miss** | 新增 `cacheVideo()` 双写两个键；`LruCache` 10→20 保持等效容量 |

**验证**：`:app:testDebugUnitTest` 38 个测试全绿（新增 `PrivateMsgApiTest` 6 例）+ `:app:assembleDebug` 通过。
顺带修正 `app/src/test/.../ToolsUtilTest.kt` 的期望值笔误（`0x00123456` 剥离 alpha 应为 `0x123456`，原写成 `0x000000`）。

### 7.2 更早的修复（26.08.27 快照之后，别照旧报告去改）

- `RefreshListActivity.kt:356-361`：`setRefreshing(false)` 时复位 `isLoading`（注释说明了原因）。
- `RefreshMainActivity.kt:147-156`：`goOnLoad()` 同步置成员 `isRefreshing`，`onScrolled`（`:61`）用它防重入。
- `ToolsUtil.java:71-73`：`getRgb888` 已改为 `color & 0xFFFFFF`（注释保留旧实现说明）。
- `NetWorkUtil.java:100-113`：重定向前判空 scheme/host、先 `response.close()`。
- `PlayerActivity` / `UpdateManager` / `LocalListActivity` / `VideoInfoFragment` 等见 `docs/archive/review/fix-progress-history.md` 第二节。

**建议**：改任何文件前先 `grep` 一下对应代码是否还是旧报告里描述的样子——旧报告基于 `26.08.27` 快照，之后有 3 轮修复。

### 7.3 结构性风险（改功能时容易放大）

- **巨型类**：`activity/player/PlayerActivity.kt` 166 KB / 3628 行、`activity/video/ShortVideoPlayerActivity.kt` 43 KB / 1017 行（26.10.10 实测）。`service/DownloadService.kt` 曾是第二条 65 KB 的巨型类，26.10.04 批次 8（E2）已拆到 **1284 行**，实现分居 `service/download/` 的 4 个文件（见 §7.27）。改播放相关功能前先想清楚在哪个位置插入；改下载相关功能请先读 §7.27 的锁与状态契约。
- **Application 静态状态已收敛为一套**：26.10.02 起只有 `BiliTerminal.context`（`BiliTerminal.kt:47-48`，伴生对象 `@JvmField`，静态字段）与 `instance`（`:53`，`private WeakReference<InstanceActivity>`，只能经 `setInstance()`(`:85`) / `getInstanceActivityOnTop()`(`:90`) 访问），`BiliTerminalApp` 已整文件删除。**新代码一律用 `BiliTerminal`**。
- **测试覆盖仍偏低**：`app/src/test/` 108 个 `*Test.kt|java` 源文件（另有共享假实现 `FakeSharedPreferences.kt`），**109 个测试类 / 1133 个用例**（26.11.02 本机实测的**公开配置**口径：本机未注入 `private/`；更早一次注入 `private/` 的实测为 106 类 / 1116 例，两次数字不同只因测量时间不同、其间又新增了测试类。两个 flavor 完全相同，0 失败）。计数方式：`app/build/test-results/<flavor>DebugUnitTest/TEST-*.xml` 的 `testsuite.tests` 求和（源文件数 ≠ 测试类数——`CalculatorEngineTest.kt` 里有 `CalculatorEngineTest` 与 `DisguisePrefsTest` 两个类）。已有：`HotSearchApiTest`、`FavoriteApiTest`、`FollowApiTest`、`OpusApiTest`、`PrivateMsgApiTest`、`BangumiApiTest`、`DynamicApiTest`、`TopicApiTest`、`NoteApiTest`、`WatchLaterApiTest`、`PlayerApiPbpTest`、`ReplyApiTest`、`ReplyParseActionTest`、`ReplySortTest`、`ReplyTranslateApiTest`、`ReplyTranslationTest`、`MessageApiBusinessIdTest`、`NetWorkUtilTest`、`PerformanceManagerTest`、`BangumiUpdateCheckerTest`、`MsgNotifierTest`、`ApkVerifierTest`、`SettingsKeysTest`、`UpdateReleaseTest`、`MenuConfigTest`、`MySpaceConfigTest`、`ToolsUtilTest`、`StringUtilTest`（Java）、`HotSearchAdapterTest`、`TutorialDslTest`、`MediaClockSyncTest`（DFM 侧纯函数，源在 `DanmakuFlameMaster`）、`CalculatorEngineTest`、`DisguisePrefsTest`、`SkipCancelPolicyTest`、`PlayerDefaultsTest`、`ViewPointSkipTest`、`ColorSchemeTest`、`CornerStyleTest`、`FontStyleTest`、`AppearanceManagerTest`、`ViewCapabilityProbeTest`、`DownloadPathSpecTest`、`DownloadProgressMathTest`、`DownloadBatchStatsTest`。改动解析/配置/主题/能力探测逻辑时补纯 JVM 单测——注入 `SharedPreferencesUtil.sharedPreferences`，用 `util/FakeSharedPreferences.kt`（26.09.11 从 `NetWorkUtilTest` 的私有内部类提取为共享助手，别再抄一份）。
- **主题色表带缓存，失效点只有一处**：`ColorScheme.getCurrentTheme()`（26.09.11 起）缓存当前色表，**只由 `AppearanceManager.setTheme()` 经 `ColorScheme.invalidateCache()` 置空**。这是刻意的——36 个属性 getter 全走它，而列表滚动时一个 item 要调多次，此前每次都重读 SharedPreferences（热路径重复 IO）。**若将来给主题 key 增加第二个写入路径（比如直接 `SharedPreferencesUtil.putString(SettingsKeys.THEME, …)`），必须同步调用 `ColorScheme.invalidateCache()`，否则改主题后色表不跟着变且在 `onResume` 重建后依然错**。守卫测试：`ColorSchemeTest.themeCache_isInvalidatedOnEverySetTheme`、`colorGetters_doNotTouchSharedPreferencesAfterFirstRead`。
- **主题体系有 3 个"裸 Activity"不参与**：`SplashActivity`、`GetIntentActivity` 不继承 `BaseActivity`（开屏/外链恒定 B站粉），`PlayerActivity` 自己 `setTheme` 但**不调 `applyWindowTheme`、也不参与 `onResume` 主题检测**。改主题相关行为时别以为全局都生效了。
- **文案硬编码**：遗留页面标题/Toast 直接写中文字符串（Manifest 里 `android:label` 也是中文），只有设置页用 `desc_*` 资源。改文案按现有风格来，别顺手抽 `strings.xml`。

### 7.4 两个视频播放器是两套独立实现（改播放前必读）

工程里**没有统一的播放层**，两个播放器各写各的，共用代码只有 `player/IjkPlayerBridge.kt` 这一小块：

| | 普通视频播放器 | 短视频播放器 |
| --- | --- | --- |
| 入口 | `activity/player/PlayerActivity.kt` | `activity/video/ShortVideoPlayerActivity.kt`（462 行；分页实现 `activity/video/ShortVideoPagerAdapter.kt` 2030 行） |
| 基类 | **直接 `extends Activity`**，不走 `BaseActivity` 体系（自己实现主题、EventBus、横竖屏） | `InstanceActivity` + `ViewPager2` 竖滑翻页 |
| 播放内核 | **裸 `IjkMediaPlayer`**，`PlayerEngine` 管准备与回调，`PlayerRecovery` 管超时、重试与换线 | `player/IjkPlayerBridge`（Flow 驱动状态）+ `player/DanmakuManager` |
| 弹幕 | `IDanmakuView` 内联处理（`streamDanmaku`/`createParser` 都在 Activity 里） | `DanmakuManager` |
| 轮询 | 3 个 `java.util.Timer` 线程（在线人数 5s / 倍速收起 / surface 就绪）+ 2 个主线程 `Handler` 自循环（播放进度 250ms、缓冲速度 500ms） | `IjkPlayerBridge` 内协程，250ms 更新 StateFlow |
| 预加载 | 无 | `util/VideoPreloadManager`（**只预取播放地址 URL，不预热播放器**） |

普通播放器按职责拆在 `activity/player/`：`PlayerActivity` 保留框架回调入口与运行时状态，
`PlayerStartup` / `PlayerLifecycle` 管接线，`PlayerSourceNavigation` / `PlayerQueueNavigation` 管分 P 和队列，
`PlayerAudioOutput`、`PlayerDanmakuPlayback`、`PlayerWatchHistory` 各管一条功能链。
新版控制层的「更多」面板由 `PlayerMorePanel` 持有，负责翻页、手势和圆方屏摆位；
`PlayerNewUiController` 编排遮罩、顶栏与其他弹层，业务动作仍转发给原按钮。
布局、手势、视频几何与进度条也各自成文件。各扩展以同一个 `PlayerActivity` 为接收者，不复制播放器状态；
接着改普通播放器时，每个所属 Kotlin 文件保持少于 2,000 行（`PlayerFileBudgetTest`）。

普通播放器的字幕轨选择和界面更新归 `PlayerSubtitleController`，请求代次与字幕游标归 `PlayerSubtitleTimeline`。
普通与互动切 P 均由活动页作废旧字幕请求并收起旧卡片；切画质不清除本 P 的字幕关闭状态。
系统媒体会话、通知渠道与伪装后的补挂归 `PlayerMediaControls`；播放、暂停、切 P、IJK 和 Surface 生命周期仍由活动页编排。

`player/` 包里**有一半是死代码**（全工程 0 引用，已核实）：

- `IjkPlayerBridge.kt` — 在用，被短视频的 `PageHolder` 直接使用。
- `DanmakuManager.kt` — 在用，**两个播放器都已接入**（26.09.10 起 `PlayerActivity` 的内联弹幕栈已删除，统一走它）。
- `PlayerSurfaceBinder.kt`（26.09.10 新增）— 在用，Surface 就绪事件回调，取代 200ms 轮询 Timer。
- `VideoPlayerCore.kt`（26.09.10 新增）— **已可用但尚无消费方**，是合并两个播放器的目标内核（多实例安全、不持 Activity、`reload()` 复用播放器）。
- `PlayerIntegrator.kt` — ~~死代码~~ **26.09.11 已删除**（全工程无一处实例化）。
- `PlayerControlDelegate.kt`（含 `GestureHandler`）— **仍未删除，待决策**：`PlayerIntegrator`（它唯一的引用方）已删，此后它全库零外部引用；但播放器合并方案 S6 明确把它列为"**决定去留**"（`docs/archive/superpowers/specs/2026-09-10-player-core-merge.md:63`），且它带着 26.09.10 的手势 bug 修复（`isLongPressing` 复位），**删之前先定方案**。
- `PlayerScaleMode` 枚举（原在 `IjkPlayerBridge.kt`）— **26.09.11 已删除**（无人使用）。
- `DanmakuManager.loadFromProtobuf` / `toggleVisibility` / `setSpeedFactor` / `setTextSizeScale` / `setTransparency` — **26.09.11 已删除**（全库零调用；`loadFromProtobuf` 实现还是坏的：解压后从未把数据交给 parser）。连带 `PlayerSurfaceBinder.cancelAwait`、`DanmakuManager` 的 `Inflater`/`ByteArrayInputStream` import 一并删除。

**改播放相关代码时的判断顺序**：先确认要改的是"普通播放器那套"还是"短视频那套"。合并方案（已归档：`docs/archive/superpowers/specs/2026-09-10-player-core-merge.md`）S1/S2/S3 已完成，S4、S5 后半与 `PlayerControlDelegate` 去留仍未做，待办登记在 `docs/review/fix-progress.md` §2.2；**当前 `player/` 包仍不是公共层** —— `PlayerActivity` 只用了 `DanmakuManager` 与 `PlayerSurfaceBinder`，播放器本身还是裸 `IjkMediaPlayer`。

**26.11.06 新增的 `player/` 模块（都在用，改播放前先看它们）**：

- `PlayQueue.kt` — 连播队列**纯模型**（`PlayQueueSource` 5 种来源 × `PlayQueueMode` 4 档、确定性洗牌、历史栈 64、行式 token 编解码）。`PlayerActivity` 只负责接线（`playlistQueueItems` / `rebuildQueueFromPlaylist` / `restoreQueueTokenIfMatches` / `playNextFromQueue`），队列 token 存 prefs `player_last_queue_token_v1`。
- `PlayerQueueAuthorPolicy.kt` — 「按 UP 主投稿连播」用谁当作者（纯逻辑，有单测）：按钮能不能点（`!直播 && !番剧 && 在线 && (作者已知 || 有 aid)`）、换条目/换P 后作者取谁。作者走 `PlayerData.uploaderMid`（`VideoInfo.toPlayerData` 从 `staff[0]` 填，随 Intent `uploader_mid` 与会话哨兵传递），**`PlayerData.mid` 是登录账号、不是作者**——两者混用就是「连播拉到自己的投稿」那个 bug（§3.124）。
- `PlaySessionStore.kt` — 播放会话哨兵（`PLAYSESSION1` 编解码、15 秒节流落盘 + 生命周期兜底、`player_last_session_v1`）。`PlayerApi.buildResumeIntent` 与主菜单「继续播放」消费它；**`PlayerData.progress` 的单位是毫秒**，别再按秒处理；新字段只能**追加在标题之后**（老文本 15 段必须还能解出来）。
- `BangumiProgressStore.kt` — 番剧每集进度（epid 维度、上限 128、`player_bangumi_progress_v1`），`PlayerApi.getBangumi` 用它覆盖服务端 `last_play_time`。
- `DanmakuStreamLoader.kt` — 360 秒分段窗口加载（窗口计算在纯函数 `DanmakuWindow`），配 `util/DanmakuDiskCache`（`cacheDir/danmaku_cache`）；`DanmakuManager.appendSegments` 是唯一灌入口，别绕过它直接碰 DFM。

**26.11.06 新增的交互/数据策略类（都是纯逻辑 + JVM 单测，改对应功能先看它们）**：

- `player/SkipOpEdPolicy.kt` + `player/SkipOpEdPrefs.kt` — 片头片尾五档（0 关 / 1 仅头 / 2 仅尾 / 3 都跳 / 4 询问），新键 `player_skip_op_ed_mode` 优先、旧布尔 `player_skip_op_ed` 只用于迁移（true→3）；询问档由 `PlayerActivity` 弹一次、绝不自动 seek。
- `player/DanmakuTimestampPolicy.kt` — 弹幕正文里认时间（`01:23` / `1:23` / `01:23:45`），点弹幕跳进度用。
- `player/LongPressSwitchPolicy.kt` — 长按后上下划切上一条/下一条的判定（纵向阈值 0.18 屏高 + 横向容差 + 时长窗），命中先结束倍速再切页。
- `player/DanmakuSelfStylePolicy.kt` — 本人弹幕边框的哈希比对（mid 的 CRC32 vs 弹幕 `userHash`）。**`DanmakuFlameMaster` 已被改动**：`BaseDanmaku.borderColor` 去掉 `final`，两个 parser 补写 `userHash`（protobuf 走 `midHash`、XML 走 p 的第 6 段）；渲染侧 `AndroidDisplayer` 本来就有 borderColor 分支，没加新绘制。
- `util/ScheduleTimePolicy.kt` — 动态定时发布的合法窗口（+6 分钟 ~ +7 天，闭区间）与 `yyyy-MM-dd HH:mm[:ss]` 解析。
- `util/RecommendPagePolicy.kt` — 推荐流分页游标（`ps` 页大小 + `fresh_idx` 页码、`fresh_type` 仅为兼容）+ bvid 去重；**26.11.07 已删掉 `shouldStop`**，推荐页按无底流处理、永不判到底（详见本节结尾那段）。
- `ui/appearance/BackgroundImage.kt` — 主题背景图（私有目录拷贝、16MB / 8192px 上限、≤1024 采样、填充/适应、0/25/50/75% 遮罩）；`ColorScheme.applyWindowTheme` 里与 `AmbientGlow.createOverlayDrawable` 组成 `LayerDrawable`，**光晕是图上面的一层半透明叠色**，别再用 if/else 把两者设成互斥。

**26.11.21 推荐流三源 + 混合 + X 式重排（新增，改推荐页先读这段）**：推荐页从「单一路网页推荐」扩成「设置里选网页源 / APP源 / 混合使用」，管道是 `RecommendActivity.fetchBatch`（选源拉批）→ `postProcess`（屏蔽过滤 → 可选重排）→ 分页去重 → 上屏。各层都能单独单测，**别再把判定塞回 Activity**：

- `api/AppRecommendApi.java` — APP 推荐流（`app.bilibili.com/x/v2/feed/index`），签名复用 `LoginApi.tvSign`（TV_APP_KEY/SEC 只在那一个文件里，**不许在新文件里再写一份凭据**），也不伪装 UA；参数取 `device=pad&mobi_app=iphone&build=74800100&column=4&fnval=272`（`device=phone` 那套返回 items 里没有 bvid，别换）。`hasCredential()` = `access_key` 非空；`parseItems` 包内可见、可 JVM 测：游标取最后一条 `idx`、要求 `goto/card_goto` 都是 `av`（广告是 `ad_av`/`cm_v1`）、bvid 空跳过、aid 依次取 `player_args.aid`→`args.aid`→`param`、播放数取 `cover_left_text_1`（本身就是「193.9万」格式，别再 toWan）。
- `api/RecommendTasteApi.java` — 画像取数：观看历史 `x/web-interface/history/cursor` 翻 4 页，读 `author_mid`/`view_at`/`progress`/`duration`/`history.bvid`（`HistoryApi` 不解析 author_mid 与 duration，所以这里另写一份，别去改 HistoryApi 的既有字段顺序）。
- `util/recommend/RecommendSourcePolicy.kt` — 纯逻辑选源；**无凭据一律 WEB**（用户定的口径：没 access_key 时选 APP/混合也只给网页源，否则只会刷到没有账号相关性的兜底内容）。`RECOMMEND_SOURCE` 三个键此前在 `SharedPreferencesUtil.java:83-87` 只有设置页写、没有代码读。
- `util/recommend/RecommendMixer.kt` — 混合合流 2 网页 : 1 APP 交替（`WEB_PER_APP`），bvid 全局去重且**网页优先**、空 bvid 丢弃；同文件 `RecommendFilter.withoutBlocked` 做本地屏蔽过滤（`upMid == 0` 放行）。
- `util/recommend/RecommendRerank.kt` + `RecommendTasteProfile.kt` + `RecommendTasteCodec.kt` + `RecommendTasteStore.kt` — X 式重排（对齐 `github.com/jiuyang5354/bilibili-margin` 的 `src/content/rank.ts`）：先验 `1 - (i/n)*0.5`、偏好 `+0.6*tanh(up/2)`、负反馈 `-0.8*neg`、最近 3 张同 UP `-0.5`、本批重复 `×0.6^k`；画像权重 `decay(exp(-天/30)) * (秒退 ? -0.3 : 0.3 + 完成度)`，快照 TTL 6h、已看 bvid 存 400 条。**顺序不能反**：先过滤再重排，否则被滤掉的 UP 会靠「常看」加分顶回来。
- 按作者过滤（名单、落库、菜单动作与列表页）：**可选私有功能，实现不在开源仓**。公开侧只有 `util/OptionalFeatures.kt` 的门面（`hasBlockAuthor` / `blockAuthorLabel` / `blockAuthor` / `filterBlockedAuthors` / `hasBlockedAuthorsPage` / `blockedAuthorsLabel` / `blockedAuthorsDesc` / `openBlockedAuthorsPage`）与调用点的条件挂点。
- 设置侧：`SettingsKeys.RECOMMEND_RERANK_ENABLE`（默认关）与 `SettingsKeys.DIALOG_TITLE_MARQUEE`（默认开）；按作者过滤的设置入口由上面那组门面按有无私有实现决定是否出现（公开构建里没有这一行）。

**26.11.07 推荐页「没有更多了」修复：保留游标、不判到底**：`util/RecommendPagePolicy.kt` 与 `RecommendPagePolicyTest` 都保留（`ps`/`fresh_idx` 游标、bvid 去重），只**删掉 `shouldStop`**（连同它的 4 个用例）。原判据拿「跳过广告/番剧卡之后的本页条数」跟「请求页大小」比 —— 一页 20 条里只要有一张非 av 卡就 19 < 20 判成到底，页面随即永久 `bottom = true`，父类于是弹底部「没有更多了」，并且滚动监听里的 `!bottom` 守卫从此永久拦住翻页（**两个症状同一个根**）。推荐页是无底流：`fresh_idx` 每次请求后无条件前进（哪怕本页全是重复卡片），但 **永不置 `bottom`**，所以既翻得动、也不会出现「没有更多了」。反向的坑同样别踩：26.11.02 的旧代码没有游标，服务端对相同参数返回同一批，`loadedBvids` 去重后 0 条新增 → 表现为「翻页触发后列表不长」。改这个页面前先读 `docs/review/fix-progress.md` §3.135。

**`android.media.session.MediaSession` 是 API 21 类，而本项目 minSdk 19**：字段、方法签名、返回值里一律不许出现这个类型（否则 API 19 上 `PlayerActivity` 类加载即崩）。26.11.06 已把字段与四个入口（`initMediaSession` / `updateMediaSessionMetadata` / `updateMediaSessionPlaybackState` / `postMediaControlNotification`）改成 `Any?` + SDK 守卫 + 局部 `as? MediaSession`，新加代码照此办理。

**弹幕序列化的两个硬约束（踩过坑，别重犯）**：

1. **`DanmakuManager.createParser()` 只能在主线程、且不可并发**。`DanmakuLoaderFactory.create(TAG_BILI)` 返回的是**进程级单例** `BiliDanmakuLoader.instance()`（`BiliDanmakuLoader.java:27-38`），而 `dataSource` 是它的**实例字段**（`:29`），`load()` 写字段 + `loader.dataSource` 读字段是一段 check-then-act。并发时两个 holder 会拿到同一个数据源，表现为弹幕串台或解析为空。
2. **`createParser()` 不做任何 XML 解析**，把它挪到后台线程**没有任何收益**。`AndroidFileSource(InputStream)`（`AndroidFileSource.java:44-46`）、`BiliDanmakuLoader.load()`（`:44-46`）、`BaseDanmakuParser.load()`（`BaseDanmakuParser.java:67-70`）全都只是存引用；真解析在 `getDanmakus()` → `parse()`（`:81-89`）**懒执行**，全工程唯一调用点是 `DrawTask.java:283`，跑在 `DanmakuView` 自己的渲染线程上。所以"短视频滑动卡顿 = 弹幕解析阻塞主线程"是**错误归因**（26.09.10 已核实并回退过一次这样的改动）。

普通播放器与短视频的弹幕栈是两套（前者内联，后者走 `DanmakuManager`），统一它们是合并两个播放器时**风险最低、收益最高的第一步**，但要先解决上面第 1 条的并发约束。

**26.10.13 本地音轨防重（B1 播放侧）**：`PlayerActivity.onPrepared` 仅消费当前 IJK 实例回调，使用其 `trackInfo` 而不是文件存在性判断内嵌音轨，纯判据在 `player/LocalAudioTrackPolicy.kt`。有 audio 轨 → 只播主文件；确实有 video 轨且无 audio 轨、外部文件可读非空 → 用唯一的外部 MediaPlayer；null/空/不可识别轨道 → UNKNOWN，提示而非盲目启动第二路。**不得把解析失败当作「没有音轨」，也不得在播放时删缓存**。`releaseAudioTrack` 先摘引用再释放，重载/切听视频/重试/切页/出错/销毁清理；MediaPlayer 创建后先保存引用再 prepare，初始化或异步错误可释放，切换来源清空旧 `audioTrackUrl`。不依赖 MediaExtractor，不增网络或文件扫描；真实 IJK 轨道解析及双播放器生命周期仍需手表验证。

**26.10.12 双击与旋转解耦**：`PlayerActivity.clickUI()` 与双击快进手势的中间区域统一走 `handleDoubleTapAction()`，判据抽在 `activity/player/PlayerDoubleTapPolicy.kt`（纯 JVM 单测）。只读取 `layout_video.scaleX/scaleY` 的实际比例，**方向不参与判定，复位分支只还原缩放与居中位置，不能写 `screen_landscape` / `requestedOrientation` 或调用 `softwareRotate()`**。`PLAYER_DOUBLETAP_RESTORE_SCREEN` 保留旧存储键，但语义改为“有缩放时，双击优先恢复缩放”；关闭时双击播放/暂停。`ViewScaleGestureListener.can_reset` 已删除，不再维护易过期的复位标志。左右两侧双击快退/快进与直播不暂停的既有行为保留。

**26.10.20 左右滑动调进度的缩放判据**：`PlayerActivity.handleSwipeSeekTouch()` 的「未缩放视频才生效」不能读 `gesture_scaled`——那个标志只表示「本轮触摸里捏合过」，ACTION_UP 一到就复位，捏合放大后松手会把调进度重新放行（26.10.20 修的正是这个 bug）。判据抽在 `activity/player/PlayerGesturePolicies.kt`：`PlayerZoomPolicy.isZoomed(scaleX, scaleY)`（ε=0.001f）是「画面是否仍缩放」的唯一判据；`PlayerSwipeSeekPolicy.isSeekAllowed(...)` 汇总「设置开 + 已准备 + 非直播 + 播放器就绪 + 未缩放 + 未长按加速」；`PlayerDoubleTapPolicy` 也复用 `PlayerZoomPolicy`。`PlayerActivity.isVideoZoomed()` 读 `layout_video.scaleX/scaleY` 的实际比例，单指拖动闸门同样按实际缩放与 `SettingsKeys.PLAYER_DOUBLEMOVE` 判定。`gesture_scaled` 只剩「吞掉手势结束那次点击」一个用途，别给它加语义。

**26.10.30 长按三倍速期间不消费横滑**：`handleSwipeSeekTouch()` 把 `PlayerActivity.onLongClick` 作为 `PlayerSwipeSeekPolicy.isSeekAllowed(...)` 的 `longPressBoost` 参数传入，按住加速时横滑被门闸拒绝并 `cancelSwipeSeekIfActive()`。**`onLongClick` 的复位必须覆盖 ACTION_UP 与 ACTION_CANCEL**（`PlayerActivity.endLongPressBoost()`，两套 `layout_control` 触摸分支都接到）：只按 UP 复位时，触摸被父容器/失焦 CANCEL 后标志卡 true，会把滑动调进度永久锁死、倍速也停在 3 倍。**这条（含 `endLongPressBoost()` 与门闸参数）在 26.10.31 的播放器回退里被一起砍掉，26.11.02 已原样补回（`docs/review/fix-progress.md` §3.106），`PlayerGesturePoliciesTest` 有 `longPressBoost_blocksSwipeSeek` / `longPressRelease_restoresSwipeSeek` 两例守着——别再当它从没做过。**

**26.10.31 末：播放器相关代码整体退回 26.10.27 发版状态（现状口径，改播放前必读）**：

- **为什么退**：26.10.30 的「播放器内切 1080P」把 DASH 分离流引进来，随后出现音画不同步、音频轨不加载、听视频报 `-10000`；26.10.31 末的一轮改造（先统一时钟内核、后照搬兄弟仓库「普通档合一 MP4 + 高档 DASH」+ 换 ijk 内核补丁 so）在真机上都未通过验收（其中「包体积暴涨 + 完全播不出」已定位为自编译补丁版 `libijk*.so`）。用户最终拍板：**播放器全部相关代码退回 26.10.27 发版状态，其它改动保留**。
- **退回了什么**（这些文件/目录现在等同于 `git show 26.10.27:<path>`）：`activity/player/**`（`PlayerActivity.kt` 等）、`player/**`（除下方保留项）、`api/PlayerApi.java`、`model/PlayerData.java`、`model/DashData.java`、`app/libs/{arm64-v8a,armeabi-v7a,x86}/libijk*.so`（回到上游预编译版）、`ijkpatch/`（整目录删除，不再需要内核补丁）。`app/build.gradle` 去掉 `exoplayer-core`，`BiliTerminal.kt` 去掉 `DeviceProfile.init(this)`。
- **当前播放形态**：普通播放器仍是 **裸 `IjkMediaPlayer`**，合一 MP4 单播放器；`PlayerApi.getVideo/getBangumi` 走 fnval=1；听视频模式 = IJK `vn=1`；本地 DASH 双文件用外挂 `android.media.MediaPlayer` + `progressChange()` 漂移校正（§7.4 本地音轨那条仍有效）。**在线 1080P 及以上的「播放器内切档 / DASH 分离流 / 统一时钟内核 / 设备分档 / CDN 备份地址 / 兼容音轨优选」已全部不存在**（`PlayerApi` 与 `PlayerActivity` 里搜不到这些符号）。
- **被保留下来的同批策略文件（不在播放路径上，别误删）**：`player/PlayerStreamPolicy.kt`、`player/QualityAccessPolicy.kt`（+ 两个单测）仍被 `util/AccountStateStore.kt`、`activity/settings/SettingQualityActivity.kt`、`adapter/QualitySelectorAdapter.kt` 使用——它们只负责**清晰度面板的账号权限锁定**，与播放器实现无关，故未随播放器一起回退。
- `activity/video/JumpToPlayerActivity.kt` 的调用点已同步回 10.27 口径（`PlayerApi.getBangumi(playerData)` / `PlayerApi.getVideo(playerData, download != 0)`），但保留了 26.10.31 的 `AccountStateStore.clampQuality()` 档位夹紧——那是权限功能，不属于播放器。
- **验证**：`:app:assembleDebug`（standard + coexist 两个 flavor）与 `:app:testStandardDebugUnitTest` 均通过（104 suites / 1110 tests / 0 失败）；模拟器上与真机上的播放行为需按 26.10.27 发版口径复验。
- **回退的代价（26.11.01 已踩到，必须记住）**：这次是整目录 checkout，**26.10.28 之后落在 `player/**` / `activity/player/**` 的修复被一起砍掉了**，已知至少四条：`DanmakuManager.prepared()` 补 `hide()`（反馈 #55/#78「关掉弹幕还会出」）、`switchToLocalPage` 的外挂音轨参数（反馈 #51「切 P 没声音」）、`PlayerSwipeSeekPolicy` 的 `longPressBoost` 门闸（§3.81 三倍速期间横滑）、`PlayerActivity.onDestroy` 的 `requestedOrientation` try/catch（崩溃类 6）。前两条与 onDestroy 那条已在 `docs/review/fix-progress.md` §3.96 补回，`longPressBoost` 门闸已于 26.11.02 补回（§3.106）。**以后再回退播放器，先跑 `git log --oneline 26.10.27..HEAD -- player/ activity/player/` 把修复清单列出来，逐条决定「保留补丁还是一起退」**，别整目录无脑 checkout。
**26.10.11 起的网络韧性与状态恢复（§四十四，明细见 `docs/review/fix-progress.md` §3.4）**：

- `PlayerActivity.setDisplay()` 的在线流选项现在含 `rw_timeout=10s` / `addrinfo_timeout=5s` / `reconnect_streamed=1` / `reconnect_delay_max=5s`（点播另开 `enable-accurate-seek=1`）。**别把 `rw_timeout` 当可选项删掉**：默认 0 = 读操作可永久阻塞且永不回 `onError`，弱网黑屏的直接原因就是它；`reconnect=1` 单独对 chunked 直播无效（ffmpeg `http.c` 有 `is_streamed && !reconnect_streamed` 就 break 的判定）。
- 新增 `util/live/LiveStreamSelector.kt`（**纯函数 + 14 个 JVM 单测**，放 `util/live/` 而不是 `player/`，因为后者不是公共层）：把「直播取流」从三层硬取 `stream[0].format[0].codec[0]` 改成按「FLV 各线路 → HLS」稳定排序的候选列表；`activity/live/LiveInfoActivity.kt` 三处消费它，候选经 Intent `live_url_candidates`（`model/PlayerData.java` 新增字段 + Parcel）交给 `PlayerActivity` 做运行时线路轮换。
- `PlayerActivity` 新增停滞看门狗 `checkStall()`：挂在 `progressChange()` 的 250ms 循环里判「位置是否 N 秒不前进」，直播 20s / 点播 30s 触发重试（直播换候选线路、点播原地 `retryAfterPlayerError()`），最多 3 次、冷却 15s。`retryAfterPlayerError(resumePositionMs)` 有默认参数，旧调用点无需改动。
- 位置恢复现在有三条入口：`onSaveInstanceState`/`STATE_POSITION`（系统回收后重建）、`onSurfaceReattached` 的 `seekTo(video_now)`（切后台回来 Surface 重建）、`onPrepared()` 的 `resumeTarget`。**三处的共同前提是「seek 目标取 `video_now` 或存档值，绝不取 `seekbar_progress.progress`」**——旧写法在直播下该值恒为 0，等于每次回前台把直播 seek 回起点。

3. **（26.10.22 起口径）弹幕时钟由播放器位置驱动，`DanmakuSync` 与周期性 `seekTo` 已作废**。现行做法见 §7.51：`DanmakuManager.bindMediaClock()` 把 `video_now` 交给 DFM 的 `DrawHandler.syncTimerByMediaClock()`（纯逻辑在 `MediaClockSync`），时间轴全程跟随画面，**不做任何周期性纠偏**；`DanmakuTimer` 仍不许在 `updateTimer` 回调里直接 `timer.update(pos)`（`mTimeBase` 不随之改变，会被下一帧拽回）。任何「跳转视频」的入口都必须同时更新 `video_now`（`PlayerActivity.seekToVideo()` / `markSeekTarget()`），否则媒体时钟会继续按旧位置推进。
   - 仍然成立的那半条：**绝不能在 `DanmakuView` 的渲染线程上读 `IjkMediaPlayer.currentPosition`**（取 native 锁，与主线程 seek/release 并发有卡死风险）——所以对齐一定在主线程做。旧的「必须返回负数守卫」随回调一起删除，但「窗口期不把脏位置灌进 `DanmakuTimer`」这个教训由新写法天然满足（主线程只在 `isPrepared && isPlaying && !isSeeking` 时对齐）。

---

### 7.5 后台播放服务（`service/PlaybackService.kt`，26.09.25 新增）

`PlayerActivity` 退到后台且用户开了设置项 `player_background`（字面量，见 `SettingsKeys.PLAYER_BACKGROUND`）时，
`onPause` 会通过 `PlaybackService.start(this, this)` 起一个 `foregroundServiceType="mediaPlayback"` 的前台服务挂通知栏遥控。

- **播放器实例仍归 `PlayerActivity` 持有**，Service 只通过 `WeakReference<PlayerActivity>` 反查状态与下发指令
  （`serviceTogglePlay`/`serviceStopPlayback`/`serviceReportNow` 等桥接方法定义在 `PlayerActivity` 里）。这不是 MediaSession 方案：
  通知是普通 `NotificationCompat.Builder` + 两个 `PendingIntent.getService` 自定义 action。
- **通知 id 1028（播放）、1027 是 `DownloadService`**；渠道 `playback_channel` 与下载的 `biliterminal_download` 分开。
- **「5 秒义务」是本节最容易踩死的一条（26.10.11 因此崩过线上）**。`Context.startForegroundService()` 一旦调用，
  系统就给这次启动记一笔账：服务必须在 5 秒内 `startForeground()`，否则向主线程抛
  `RemoteServiceException: Context.startForegroundService() did not then call Service.startForeground()`，**整个进程崩掉**。
  两条硬性要求缺一不可：
  1. **`onCreate` 里就要进前台**，不能只在 `onStartCommand` 里。`onCreate` 与 `onStartCommand` 是主线程上两条**独立消息**，
     低内存手表（线上机型 3906MB/2591MB）上创建服务本来就慢，两者可以隔很久。
     `startUpdateTimer()` 也因此必须放在 `onStartCommand` 的进场之后——它 1 秒后就会尝试 `stopSelf()`，
     提前开在主线程忙时会抢在 `startForeground` 前面把义务作废（上游 Java 版就是这个顺序，Kotlin 版曾改错）。
  2. **没进前台之前禁止 `stopService()`**：`PlaybackService.stop()` 由 `onResume`/`onDestroy` 调，和 `onPause` 里的 `start()`
     本来就紧挨着；若 `stopService` 先到，`onStartCommand` 永不执行，义务无人兑现，5 秒后照样崩。
     现在 `stop()` 先看进程级 `foregrounded` 标志：未进前台只置 `stopPending`，由 `onStartCommand` 在 `startForeground` **之后**
     再 `stopSelf()`——结果同样干净（服务与通知都不残留），但不会崩。所以**「先进场、再停止」是本服务的顺序铁律**。
  3. `enterForeground()` 返回 false（Android 14+ 缺权限、厂商拦截、连兜底通知都挂不上）时**必须 `stopSelf()`**：
     服务被销毁，那笔义务才会随 `ServiceRecord` 一起作废；不销毁才是真的会崩。
  4. `FOREGROUND_SERVICE_MEDIA_PLAYBACK` 权限与 Manifest 里的 `<service ... android:foregroundServiceType="mediaPlayback">`
     是运行期硬性要求（Android 14 起），删任一个都会崩。
- **TimerTask 必须整体 try/catch**：Timer 的 `TimerTask` 抛未捕获异常会**永久终止整个 Timer**，进度通知从此静默失效。
- 已知限制：点通知走 `getLaunchIntentForPackage`（本项目 = `SplashActivity`）+ `FLAG_ACTIVITY_REORDER_TO_FRONT`，
  与上游一致；`PlayerActivity` 没有 `launchMode`，所以 `onNewIntent` 里那句 `finish()` 是死代码，未改动。
  当前版本**没有 wakelock**（`WAKE_LOCK` 权限未声明、`IjkMediaPlayer.setWakeMode` 未调用），熄屏能否持续播放待真机确认。

- **独立后台听歌服务（`service/AudioPlayerService.kt`，26.12.10 新增）**：与 `PlaybackService` 解耦，自持纯音频 `IjkMediaPlayer(vn=1)`，关闭 `AudioPlayerActivity` 后仍可在后台持续播放（`NOTIFICATION_ID = 1029`、`foregroundServiceType="mediaPlayback"`）。`MediaSession` 全部隔离在 `player/AudioMediaSession.kt`（Service 只持 `Any?`，守住 minSdk 19 不触发 D8/反射 `NoClassDefFoundError`）；音频焦点沿用 `AudioFocusPolicy` 并补上 `ACTION_AUDIO_BECOMING_NOISY` 拔耳机暂停；队列引擎 `player/audio/AudioPlaylistTree.kt` 原生承载虚拟合集两层目录树（根目录 ↔ 分P/合集子层），按列表独立断点走 `player/audio/AudioResumeStore.kt`（与视频 `PlaySessionStore` 隔离）；预缓存落 `cacheDir/audio_prefetch/`（默认 80MB LRU，由 `AudioPrefetchManager` 管理）；歌词走 `AudioLyricProvider`（本地离线字幕 → B 站 CC/AI 字幕 → 可选歌词源兜底，实现与开关都在 `private/`；不新增明文域名白名单）。视频播放页 `PlayerActivity` 起播时会主动调 `AudioPlayerService.pauseIfPlaying()` 防止叠音；`IslandStatus.readPlaying()` 与 `TopbarIsland` 已接入播放状态与点击回跳。

- **音频区 au 数据层与取流（26.12.20）**：`api/AudioApi.java` 与 `model/Audio{Menu,Song,Stream}.java` 承接 au 单曲、歌单、成员、歌词、取流及互动；听歌队列用 `AudioTrack.audioSid > 0` 表示音频区曲目，其 `stableKey()` 为 `au:<sid>`、`cacheKey()` 为 `au_<sid>`。`AudioPrefetchManager.resolveAudioStream` 遇到 au 只走 `AudioApi.getStream`，不补视频稿件信息，候选 CDN 统一经 `normalizeAudioCdnUrl` 升为 https；`AudioPlayerService` 的 au 分支跳过分P、合集与视频字幕补全，直接起播并加载 `AudioLyricProvider` 的音频区歌词。当前只完成数据层与后台播放能力，未新增音频区浏览页或收藏夹入口。
- **圆屏兼容与自动开关（26.12.28）**：`RoundScreenCompat.isRoundModeEnabled` 优先读 `SettingsKeys.UI_ROUND`，未设才看系统报告和手表特征兜底。旧入口 `isRoundScreen` 使用同一结果，避免系统圆屏覆盖手动关闭。普通顶栏、评论和图片按钮各有独立判定，缺值时随通用但不写回；看图沿用 `ui_round_dialog_image`，弹窗只读通用。播放器布局编辑页覆写 `roundTopbarEnabled`，标题和按钮始终一起跟随通用。`TopbarIsland` 旧值继承使用通用状态，胶囊避让使用顶栏状态。圆屏列表只在首次缺值时按通用初始化，普通视频缩放不参与布局批量操作。

### 7.6 更新日志页按版本分页（`activity/settings/UpdateHistoryActivity.kt`，26.09.25 新增）

`res/values/strings.xml` 的 `R.array.update_log_current`（首行 = 当前版本）与 `R.array.update_history_log`
（每个 `## YYYY-MM-DD` 段 = 一个历史版本）是**唯一数据源**，不要另建静态日志表（上游曾有两份互相漂移的日志源）。
`SplashActivity` 在覆盖安装后的首次启动会自动打开该页（只弹一次，存 versionCode），
旧「更新公告」全屏弹页（`AppInfoApi.check` 里那句 `MsgUtil.showText`）已删除以避免同一次升级弹两个内容重复的页面。

### 7.7 番剧片头/片尾自动跳过（26.10.04 新增）

> ✅ **26.10.22 已恢复上线（口径改为默认关闭）**：26.10.10 的紧急撤回已解除——`player/SkipOpEdPrefs.kt` 的
> `FEATURE_ENABLED` 回到 `true`，设置项回到 `SettingTerminalPlayerActivity`，关键词回到 `SettingsIndex`，
> `PlayerActivity.needViewPoints()` 的 `PLAYER_SKIP_OP_ED` 一项恢复。
> 撤回期的警告（下面这段）保留作历史依据，其中的常量值已不再是现状。撤回与恢复的完整记录见
> `docs/review/fix-progress.md` **§3.3**。
>
> **`FEATURE_ENABLED` 这个「与存档无关的否决位」必须留着**：它是唯一能整体下线的开关——
> 改 `DEFAULT_ENABLED` 对老用户无效（他们存档里早有值），只加 `isEnabled` 运行期闸门也不够
> （`needViewPoints()` 会继续为「跳过」白拉 `view_points`）。下次再撤仍只改这一个常量。

设计参照 PiliPlus（`bggRGjQaUbCoE/PiliPlus` @ `2515ecf`）的 `pgcSkipType` / `SkipType` 体系。

**数据来源**：`api/PlayerApi.getViewPoints(aid, cid)`（`x/player/wbi/v2` 的 `data.view_points[]`）里的 `type`。

> ⚠️ **26.11.05 纠正（反馈 #99 / #34）：`type` 是「分段类型」，不是「片头片尾类型」。**
> 只有**番剧/影视 EP 数据**里的 `type == 1 / 2` 才带片头/片尾语义；**UGC 稿件**的 `view_points` 是
> up 主 / B 站自动生成的「视频分段（章节）」，每个章节的 `type` 实测**恒为 2**，`content` 才是章节名
> （例：`BV1U74w6XEbB` 下发「狂躁损伤」「泄漏源」……共 10 段，全是 `type == 2`）。旧实现把 `2`
> 一律当片尾，于是每个分段都被自动跳过，用户看到的就是「一直跳过片尾」。
> 所以「只看 `type` 就跳」是错的，**必须另有一道「只对 PGC 生效」的闸**（见下）。
> 也不要改用 `content` 白名单当闸：番剧片段的 `content` 常为空串或「1-1」「正片」「简介」，
> 按标题过滤会把真片头挡掉（用户反而觉得「开了没用」）。

**纯逻辑**：`player/ViewPointSkip.kt`（Kotlin `object`，零 Android 依赖，配
`app/src/test/.../ViewPointSkipTest.kt` + `ViewPointSkipChapterTest.kt`）。

- `Segment(type, fromSec, toSec, content = "")` 用**秒**；`content` 只作诊断（`isOpEdLabel`），**不参与过滤**。
- `buildSegments(raw)` 只留 `type` 为 1/2、`toSec > fromSec`、时长 ≤ `MAX_SEGMENT_SECONDS`(600s) 的段并按起点排序——上限用来挡上游偶尔下发的「0 秒 → 整集」脏区间。
- `buildSegments(raw, allowAutoSkip)` 是**首道闸**：`allowAutoSkip == false` 直接返回空表。调用方（`PlayerActivity.loadViewPoints()`）用 `isPgcPlayback()` 判当前是不是番剧/影视，**UGC 一律传 false**，自动跳过彻底不参与，而「显示视频分段」按钮与分段选择卡片照旧可用。
- `isPgcPlayback()` 的判据：以 Intent 里的 `is_bangumi`（`api/PlayerApi.buildTerminalPlayerIntent` 从 `PlayerData.isBangumi` 写入，所有 `jumpToPlayer` 入口自动带上）为主，**epid > 0 兜底**（只有番剧才非 0）；**不看 seasonId**（缺季信息时番剧也可能只有 epid）；两者都没有按 UGC 处理（fail-closed）。
- `segmentAt()` 判定区间是**左闭右开** `[from, to)`。这一点不能改成右闭：跳过后的落点正好等于 `toSec`，右闭会被自己重新命中而反复跳。
- `shouldSkip(pos, segments, handled)` 命中 `handled` 集合即返回 `null` → **每个片段只自动跳一次**。
- `keyForManualSeek()` 专门给「用户自己拖进片段」打标记用。

**接线**（全部在 `activity/player/PlayerActivity.kt`）：

- 判定挂在**既有的 250ms 主线程进度定时器** `progressChange()` 里（`maybeAutoSkipOpEd`），**没有新增 Timer**。
- 跳跃复用 `seekToPosition()`，与手动拖动走同一条路径，弹幕与外部音轨一起同步。
- 反悔：`showSkipUndoSnack()` 用 `MsgUtil.createSnack(anchor, 文案, LENGTH_LONG, MsgUtil.Action("撤回"){...})` 跳回片段起点。`lastSkippedSegment` 用来判断这条 Snackbar 是否已过期，防止「期间又跳过别的片段」后点撤回把人拽回去。
- **用户主动 seek 必须标记为已处理**：`seekToPosition()` 与 seekbar 的 `onStopTrackingTouch` 两条路径都调 `onUserSeekTo()`。不标的话，用户拖进片头想看一眼，下一轮定时器立刻又把他弹走。
- `loadViewPoints()` 的三个调用条件从「显示视频分段开启」放宽为 `needViewPoints()`（显示分段 **或** 自动跳过，任一开启）。
  **26.10.22 恢复时把存档原文判断加回来了**：`needViewPoints()` 里按 `getBoolean(PLAYER_SKIP_OP_ED, DEFAULT_ENABLED)` **原文**判断，
  **不要包一层 `isEnabled()`**——`isEnabled` 带 `FEATURE_ENABLED` 否决位，包上之后再撤一次就又要来改这里（26.10.10 撤回时正是为此多改了一处）。
- 换集/换P 时重置 `skipSegments` / `skipHandled` / `lastSkippedSegment`，不带上一集的进度。

**设置项**（当前默认**关闭**：26.10.04 后续曾改为开启，26.10.10 撤回，**26.10.22 恢复时由用户拍板改为默认关闭**）：

- `SettingsKeys.PLAYER_SKIP_OP_ED`（`player_skip_op_ed`）——开关本体。**默认值只有一个来源**：`player/SkipOpEdPrefs.kt` 的 `DEFAULT_ENABLED = false`，四个调用点全部引用它（`PlayerActivity.needViewPoints()` / `skipOpEdEnabled()` / `SettingTerminalPlayerActivity`），别再散落 `true`/`false` 字面量（原先四处各写 `false`，改默认值时漏一处就会「设置页显示开着、播放器却不跳」）。
- **用户显式选过的那一侧必须保留**：`SharedPreferences.getBoolean(key, def)` 的语义就是「键不存在才用 def」，所以只改默认值天然满足「新装用默认、升级后尊重旧选择」，**不需要任何迁移代码**。因此 26.10.22 把 `DEFAULT_ENABLED` 从 `true` 改成 `false` 也**不影响**存档里显式开过的老用户（他们恢复后仍然是开的）。`SkipOpEdPrefsTest` 对「显式关过→仍关」「显式开过→仍开」两侧都钉了测试。
- `SettingsKeys.PLAYER_SKIP_OP_ED_GUIDED`（`player_skip_op_ed_guided`）——**只是「引导提示已弹过」的记账位，不出现在设置页**，别当成用户可见开关。

**默认值为什么几经变化（别再按旧记忆改回去）**：

| 时间 | 默认值 | 依据 |
| --- | --- | --- |
| 26.10.04 初版 | 关闭 | 初版保守 |
| 26.10.04 后续 | **开启** | 参照 PiliPlus 的 `pgcSkipType` 默认 `SkipType.skipOnce`（`lib/utils/storage_pref.dart:977-979`）与 B 站官方播放器；且跳过有「撤回」兜底，误跳代价小于「用户不知道有这功能」 |
| 26.10.10 | 整体撤回 | 用户报告「乱跳」，改由 `FEATURE_ENABLED` 关掉 |
| **26.10.22（现状）** | **关闭** | 乱跳修掉后恢复，用户重新拍板：不让没主动开启的人被动跳片头 |

**引导**：`SkipOpEdPrefs.shouldShowGuide(hasSegments, alreadyGuided) = hasSegments && !alreadyGuided`。
判据**只看「引导过没有」，与开关当前值解耦**。原实现是「`skipSegments` 空就 return、开关开着就 return、引导过就 return」，一旦默认改成开启，第二条永远命中，**这条引导就变成死代码**（真机清单第 200 条永远测不到）。文案随开关状态分两套（`guideText` / `guideActionText`）：开关已开 → 「已自动跳过片头/片尾，可在下方撤回」+「知道了」（不再劝用户开启）；未开 → 「这个视频有片头片尾，可以自动跳过」+「开启」。写 `PLAYER_SKIP_OP_ED_GUIDED` 后永不再弹（每集都弹会很烦）。

**与其它开源客户端的差异**：对方把片头片尾做成多档跳过模式、并把片段画到进度条上。本项目公开侧只做「开启 = 跳过一次 + 可撤回」这一档（其它可选能力的实现不在开源仓）。
若将来要补 `alwaysSkip`（用户拖回去也继续跳），把 `maybeAutoSkipOpEd` 里的 `handled` 判断去掉即可——落点是右端点，不会自我循环。

### 7.8 高能进度条 pbp 接口的两代响应结构（26.10.04 修复）

接口 `https://bvc.bilivideo.com/pbp/data`（弹幕密度曲线）。**它改过响应结构，而旧实现不会报错，只会静默画出一条空线**，所以这里的两代结构都必须留着。

- **旧形态**：数据摊在根上 —— `{"step_sec":3,"events":{"default":[...]}}`。
- **新形态**：多包一层 —— `{"modules":[{"params":{"data":{...同上的字段...}}}]}`；有些链路外面还套 `{code,message,data}`。
- **请求侧**（照 PiliPlus `_getDmTrend()` 对齐）：除了 `cid` 还要带 `aid`/`bvid`，并固定带 **`r=loader`**；**Referer 必须落在具体视频页**（`/video/{bvid}`，没有 bvid 就用 `/video/av{aid}`），站点根会被风控挡掉。
- **纯解析**：`api/PlayerApi.parseHighEnergyData(JSONObject)`（static，零网络、**不写日志**——`Logu` 走 `android.util.Log`，在 JVM 单测里会抛 not-mocked）。它按「根上的 modules → data 里的 modules → data 本身 → 根自己」四个候选依次找，**优先返回真正带 `events.default` 的那个**；都不带才退回第一个候选（至少留下 `step_sec`/`debug` 便于排查）。配套 `app/src/test/.../api/PlayerApiPbpTest.kt` 9 例。
- **`buildPbpReferer(bvid, aid)`** 也是纯函数（bvid > av号 > 站点根），单测覆盖。
- 网络侧 `getHighEnergyData(cid, aid, bvid)` 用 `new ArrayList<>(NetWorkUtil.webHeaders)` 复制一份请求头、只替换 `Referer`，**不动全局表**（全局表是 volatile copy-on-write 快照，见 `util/NetWorkUtil.java:550-557` 的注释）。调用点 `activity/player/PlayerActivity.kt` 的 `loadHighEnergyData()` 从 Intent 里取可选的 `bvid`——`PlayerData` 没有该字段，所以多数入口会落到 av 号 Referer。

### 7.9 列表增量刷新：`notifyItemRangeInserted` 的起点由 adapter 的 `getItemCount()` 决定（26.10.04 批次 3）

**核心事实：本项目大量 adapter 的 `getItemCount()` 是 `data.size + 1`（位置 0 塞一个头部），所以通知增量时起点要 `sizeBefore + 1`。看到 `+ 1` 不要条件反射当越界，先读对应 adapter 的 `getItemCount()`。**

- **无头部**（直接用 list 构造）：`adapter/video/VideoCardAdapter.kt:103` `getItemCount() = videoCardList.size`、`adapter/article/ArticleCardAdapter.kt:123`、`adapter/LiveCardAdapter.kt:64` → 起点就是 `lastSize`。26.10.04 修掉的 3 个搜索页（`SearchVideoFragment` / `SearchArticleFragment` / `SearchLiveFragment`）原来写成 `lastSize + 1`，是**真越界**（第 2 页起 `IndexOutOfBounds` / `Inconsistency detected`）。
- **有头部**：`adapter/ReplyAdapter.kt:678-680` `replyList.size + 1`、`adapter/dynamic/UserDynamicAdapter.kt:115-117` `dynamicList.size + 1`、`activity/video/series/SeriesInfoActivity` 的内部 adapter `data.size + 1` → 这些调用点的 `+ 1` 是**对的**（`ReplyFragment.kt:250`、`UserDynamicFragment.kt:89`、`SeriesInfoActivity.kt:86`），已核实、别动。`adapter/user/FollowGroupAdapter.kt:125` 的 `groupPosition + 1` 是分组结构，同理。
- **通知前必须先改数据，且同在主线程**：`ReplyFragment.kt:238` 的注释就是这个约定。反面教材是 `activity/video/series/UserSeriesActivity.kt`——原来只 `notifyItemRangeInserted(oldSize, seasonList.size)` 却**从没 `addAll` 进 adapter 的 list**，报出的数量和真实条数永远对不上；已改成记住第 1 页的 adapter、第 2 页起先 `seasonList.addAll(...)` 再通知（`adapter/video/SeriesCardAdapter.kt` 的 `seasonList` 因此由 `List` 放宽为 `MutableList`）。
- 配套：`RotaryRecyclerView` 从 `PerformanceManager` 读取离屏位置缓存数，`RefreshListActivity` 另取预取数量。两者各自独立于 `notifyItemRangeInserted`。

### 7.10 设备档位参数的唯一出口：`PerformanceManager`（26.10.04 批次 3 整理）

- `GlideUtil.resize` 统一处理列表、详情和可缩放大图。先排除 GIF、已有缩放参数、非图床地址及已符合格式偏好的图片，再按用途读取质量和宽度。图片格式设置每次请求时读取，切换后立即生效。
- **图片质量/宽度、分页大小都必须从 `PerformanceManager` 取**，不要再在调用点写死：`GlideUtil.url()` 走 `getImageQuality()`/`getImageMaxWidth()`（列表图：低端 320w/50q，其余 512w/60q），`GlideUtil.url_hq()` 走 `getHqImageQuality()`/`getHqImageMaxWidth()`（低端 512w/60q，其余 1024w/80q）。`GlideUtil` 原有的 `QUALITY_*` / `MAX_W_*` 四个常量已删除——**再引入一份常量就等于恢复"两处真相"**。
- 档位计算是 `@JvmStatic` 纯函数（`levelFromScore` / `isLowPerfLevel` / `listImageQuality` / `listImageMaxWidth` / `hqImageQuality` / `hqImageMaxWidth`），接收 `(level, highPerformanceMode)`，因此可被 JVM 单测直接覆盖；对应的"喂当前状态"getter 只是转调。
- **`getPageSize()` 只对 3 个接口生效**（`RecommendApi` popular/precious、`SeriesApi` 用户系列）。其余硬编码 `ps`/`page_size` **是有意为之**（`FavoriteApi.java:106 ps=100` 一次拉全、`MessageApi.java:380 page_size=35` 是 cursor 分页、`EmoteApi` 表情面板等），改它们要先确认分页语义。
- **首次硬件检测不在主线程**：`init()` 无缓存时先置中档返回，检测在 `CenterThreadPool` 上跑完再 `applyPerformanceSettings()`。因此**冷启动最初几十毫秒内读到的是中档参数**，属于预期行为；单测 `PerformanceManagerTest.defaultsBeforeInit_areMedium` 锁住了这套默认值。
- **列表图 / 高清图宽度再按屏幕封顶**（26.10.27）：`getImageMaxWidth()` / `getHqImageMaxWidth()` 会经过 `capWidthToScreen(tierWidth, 屏幕长边)` 处理，只会变小，按 320/480/640/720/1024 分档。图片查看器要放大看，所以走不封顶的 `getZoomImageMaxWidth()` / `GlideUtil.url_zoom()`。不要把查看器改回 `url_hq`。
- **列表图片的 RequestManager 用 `GlideUtil.with(view)`**（26.10.27），**不要**写 `Glide.with(BiliTerminal.context!!)`，也不要写 companion 里的静态 RequestManager：Application 级请求不跟页面生命周期走，`ImageAutoLoadScrollListener` 的 `pauseRequests()` 也管不到。这个监听器只在 DRAGGING → SETTLING 时暂停，表冠的 IDLE → SETTLING 不暂停；装监听器统一用 `installIfEnabled()`。
- **别再往页面入口塞 `Glide.get(context).clearMemory()`**（26.11.09，`docs/review/fix-progress.md` §3.145）：`VideoInfoActivity.onCreate` 与 `MenuActivity.killAndJump`（低性能设备分支）那两处无条件清理已删。理由：①真正占内存的是正在显示 / 还在请求里的位图，它们在 `ActiveResources` 与请求里（`acquired > 0`），`MemoryCache` 清不到；②`MemoryCache` 容量本来由 `LruResourceCache` 卡住，系统内存紧张时 Glide 自己走 `trimMemory`；③它是崩溃 `Cannot recycle a resource while it is still acquired` 的放大器——`clearMemory` → 逐条 `onItemEvicted` → `Engine.onResourceRemoved` → `forceNextFrame = true` 逐条 post 主线程回收，而调用点后面紧接着就是一批图片加载。**唯一保留的两处是「起播前腾内存」**（`VideoInfoFragment.kt:801` / `BangumiInfoFragment.kt:423`）。另外 `ImageViewerActivity.attachTiled()` 的 `clear(photoView)` 已改成「只清这一页真发起过、且还没清过的那次请求」（判据 `ImageViewerClearPolicy.shouldClearPhoto`，有单测），因为该方法被 ViewPager 反复调用。
- **档位不要碰「解码方式」与「清晰度」**（26.11.08，26.11.07 卡顿回归的教训）：`util/DeviceProfile` 曾经用 `preferSoftwareDecode` 让低端档默认软解、用 `playQn` 给低端档封顶 360P，两个都错了——
  1. 软解是**性能灾难**而不是保护：真机诊断包实测 1GB 手表（`aqsh_watch A6-A66`）软解 720P 的 `video.fpsOutput` 只有 **14.2~17.5**（源 30fps），关掉弹幕仍是 14.2/17.5；同一台 360P 软解 33.3、vivo 硬解 720P 30.3。而「软解防花屏」在控制台全量反馈里没有任何证据（「花屏」「绿屏」各 0 条）。
  2. 清晰度封顶**在主入口走不到**：`activity/video/JumpToPlayerActivity.kt:114` 先用 `NetworkPlaybackQuality.defaultQn(this)` 定 `data.qn`，`api/PlayerApi.java:723` 又把它塞进 `currentQuality` extra，`PlayerActivity` 取 extra 时 `startupDefaultQn()` 只是兜底——所以 `device.playQnLimit=16` 的机器照样拿到 720P。
  现在的口径：**解码默认恒为硬解**（`hardwareDecodeEnabled()` = `getBoolean(SettingsKeys.PLAYER_CODEC, true)`，只有用户显式选过软件解码才听用户的）；**清晰度只听用户配置**；**弹幕行数也只听用户配置**（`player/DanmakuManager.kt` 直接 `getInt(SettingsKeys.PLAYER_DANMAKU_MAXLINE, 15)`）。`util/DeviceProfile`（三档 + `capDanmakuMaxLines` + `preferSoftwareDecode` + `playQn`）在 26.11.08 随封顶一起**整份删除**：档位概念只剩 `util/PerformanceManager` 自己的性能档，且它只影响**没有对应设置项**的东西（图片质量 / Glide 缓存 / 列表预取与页长 / 硬件位图）。想再加「按性能自动降级」时先证明它真的生效、且不覆盖用户显式设置。

- **性能档不许覆盖用户显式设置，也不许替用户写开关**（26.11.08 二次普查的教训）：`isEffectiveHighPerf()` 拆成「用户设过就听用户的（`userSetHighPerf`）／没设过才用自动判定（`autoDetectedHighPerf`，落键 `KEY_PERFORMANCE_AUTO_DETECTED`）」，`detectAndApplyPerformanceLevel()` 不再往 `KEY_HIGH_PERFORMANCE_MODE` 里写值。**设置页开关的默认值必须与消费方读的默认值一致**——同一批还修了 `IMAGE_NO_LOAD_ONSCROLL`（界面 `"false"` vs 消费方 `true`）、`dev_jsonerr_detailed` / `dev_recyclererr_detailed`（界面 `isDebugBuild()` vs 消费方 `false`）、`PLAYER_DANMAKU_MAXLINE`（界面 10 vs 引擎 15）四处，以及顶栏 `player_ui_show_title/battery/clock` 三个「能拨但零读取方」的死开关（已在 `PlayerActivity.initUI()` 接线）。加设置项时**先写出消费方再写界面项**，并把两者的默认值写成同一个来源。

### 7.11 更新包校验：`util/ApkVerifier.kt`（26.10.04 批次 4 新增）

**任何"把 APK 交给系统安装器"的路径都必须先过 `ApkVerifier.verify(context, apkFile)`。** 目前有两条，都已接线：

| 链路 | 校验落点 | 失败处理 |
| --- | --- | --- |
| `util/UpdateManager.kt` → `downloadApk()` → `installApk()`（更新页走这条） | 完整写入之后、`onComplete` 之前 | 传输不完整不送验签；完整但验签失败时，`keepRejectedPackage` 尝试另存到 Download 或改名隔离，通过 `onError` 提示，不自动安装 |
| `activity/DownloadActivity.kt` → `installApk()`（最老的「下成 `.bak` 再改名安装」链路） | 方法开头 | 返回 `false`，由调用方走既有「安装失败，已保存到下载文件夹」分支（该方法**不在主线程**，不要在里面弹 Toast） |

- 判定规则：包名一致 **且** 签名集合与已安装应用一致（`GET_SIGNATURES` + `getPackageArchiveInfo`）。**读不到签名一律判定失败**（失败关闭）——`ApkVerifierTest` 专门锁住这条。
- 校验只防"下载链路被换包/串包/截断"，**防不住"同一签名者发布了坏包"**，也**不校验哈希**：MD5 与安装包来自同一个响应，能改包的人也能改元数据。系统安装器本身也会拒绝换签名包，本校验的价值是**早失败 + 中文原因**。
- 纯逻辑全在 `ApkVerifier` 的 `isSamePackage` / `isSameSignature` / `signatureHex` 三个静态函数里，可 JVM 单测；只有 `verify()` 依赖 Android。

### 7.12 设置 key 的唯一来源：`SettingsKeys`（26.10.04 批次 4）

- **`player` / `play_qn` 两个键现在只有唯一来源：`util/SettingsKeys.kt:90` 的 `PLAYER`、`:92` 的 `PLAY_QN`。** 原来还有第三处定义 `SharedPreferencesUtil.player`（死字段，已删）和 13 处字面量（已全部改调常量）。看见新代码里直接写 `"player"` / `"play_qn"` 就是回退。
- **别被同名假阳性骗了**：`activity/settings/SettingMainActivity.kt:118` 的 `"player"` 是设置页**分组 id / 跳转标记**，与 SharedPreferences 键只是字面量碰巧相同，**不是** `SettingsKeys.PLAYER`（该处已加注释）。
- `SettingsKeysTest` 把两个键名字符串钉死。理由：键名是**磁盘协议**，改了不报错、只让用户设置静默回默认值（覆盖安装升级时才会被发现）。
- 其余键（`mid`、`player_show_viewpoints` 等）仍散着字面量，尚未收敛；新增键请直接加进 `SettingsKeys`。

### 7.13 `session_svr` 会话管理接口（26.10.04 批次 5 新增）

- 私信会话的「移除」与「置顶」都走 `https://api.vc.bilibili.com/session_svr/v1/session_svr/` 下的接口，封装在 `api/PrivateMsgApi.java`：`removeSession(long talkerId, int sessionType)`、`setSessionTop(long talkerId, int sessionType, boolean top)`，两者共用私有 `postSessionAction(url, talkerId, sessionType, extra)`（`talker_id`/`session_type`/`csrf_token`/`csrf`/`build=0`/`mobi_app=web`，csrf 走 `NetWorkUtil.currentCsrf()`）。参数名与响应结构照 `updateAck` 的既有写法。
- **`set_top` 的 `op_type` 与直觉相反：0 = 置顶、1 = 取消置顶。** 已抽成纯函数 `PrivateMsgApi.opTypeForTop(boolean)` 并配单测（`api/PrivateMsgApiTest.kt`），写反的后果是"点置顶实际取消置顶"——不报错、极难发现。
- **服务端没有布尔型"是否置顶"字段**：只有会话项里的 `top_ts`（微秒级时间戳，未置顶为 0）。模型侧是 `model/PrivateMsgSession.topTs` + `isTop()`；`parseSessionsList` 用 `optLong("top_ts", 0)`（缺字段按未置顶），`getNewSessionsList` 同步解析。
- **移除会话 ≠ 删除聊天记录**：`remove_session` 只把会话从列表里拿掉，对方再发消息会重新出现。UI 的二次确认文案必须说清这一点，否则用户以为记录没了。
- 会话类型常量在 `PrivateMsgApi`：`SESSION_TYPE_USER = 1`、`SESSION_TYPE_FAN_GROUP = 2`（这是**会话对象**里的 `session_type` 口径，也是 `update_ack` / `set_top` / `remove_session` 的参数值）。**26.11.23 起粉丝团（应援团 / 官方群）已经接入**，见本节末尾三条。
- **两套 `session_type` 不是同一个枚举，混用会静默失败**（26.11.23）：`get_sessions` 的**请求参数**是 `LIST_TYPE_USER = 1`（用户与系统）/ `LIST_TYPE_FAN_GROUP = 3`（粉丝团）/ 2 未关注人 / 4 所有 / 5 被拦截 / 6 花火 / 7 所有系统 / 8 陌生人 / 9 关注的人与系统（`bilibili-API/docs/message/private_msg.md:254`）；**会话对象**里的 `session_type` 只有 1 用户 / 2 粉丝团（同文件第 10 行）。原实现把 `SESSION_TYPE_USER` 当请求参数写死在 `get_sessions` 与 `fetch_session_msgs` 里，所以应援团私信一条也拉不到——不报错，只是永远空。现在 `getSessionsPage(size, endTs, listType)` 与 `getPrivateMsg(talkerId, sessionType, size, beginSeqno, endSeqno)`（纯 URL 构造函数 `buildSessionsUrl` / `buildFetchMsgsUrl` 均配单测）分开带两种值。
- **粉丝团会话的 `talker_id` 是粉丝团 id（不是 mid）**：`user/cards` 查不到，名字头像只能取会话自带的 `group_name` / `group_cover`（`group_type` 0 应援团 / 2 官方群）。所以 `MessageActivity.loadSessions()` 拼 `uids` 时要**同时跳过 `isSystem()` 与 `isFanGroup()`**——塞进去会让整个批量接口失败，连累正常会话的昵称头像。模型侧 `PrivateMsgSession.isFanGroup()` / `sessionName()` / `isPushOn()`（`setting` 0 接收 / 1 不接收）。
- **应援团会话「有未读才混排」**（用户拍板）：`get_sessions?session_type=3` 是另一份列表，`MessageActivity` 在第一页额外拉一次，`filter { it.unreadTotal() > 0 }` 后并进主列表；**翻页（`loadMoreSessions`）不重复拉**——有未读的群一定在第一页。这一份拉失败只 `Logu.w`，不影响主列表。
- **会话项长按菜单（可选私有功能）**：长按会话的菜单、各动作与其实现都在私有仓，公开构建里长按会话没有任何操作。与公开侧相关的既有结论只有一条——**动作是否可用随会话类型变化**（有些接口只支持用户会话），所以标签与动作必须是两张平行的表，不能按下标硬编码；具体项与顺序见私有仓。
- 返回码翻译统一走 `PrivateMsgApi.sessionErrorMsg(int)`（0→空串、-101→未登录、-400→"请求错误，会话可能已不存在"、其余保留错误码）。
- **会话免打扰不在 `session_svr` 下**（26.11.23 实测，`bilibili-API/docs/message/private_msg.md:1197-1242`）：`get_msg_dnd` / `set_msg_dnd` 属 `link_setting` 族，前缀是 `https://api.vc.bilibili.com/link_setting/v1/link_setting/`；参数不是 `talker_id`，而是 `uid`（**自己**的 mid）+ `setting`（0 取消 / 1 开启）+ `dnd_uid`（对方 mid）。已封装 `PrivateMsgApi.setMsgDnd(ownUid, talkerUid, dnd)`，纯函数 `settingForDnd(boolean)`（true→1）与 `parseDndCode(String)`（非 2xx 时 body 是 HTML，解析不出给 -1）都配了单测。
- **会话对象自带 `is_dnd`（0/1）**，列表渲染不需要额外请求：`model/PrivateMsgSession.dnd` + `isDnd()`，`parseSessionsList` 里 `optInt("is_dnd", 0) == 1`。开启免打扰的会话在名字后面缀 `[免打扰]`（`UiText` 转资源）。
- **会话页不再定时轮询**（26.11.23）：`activity/message/PrivateMsgActivity.kt` 原有一个 15 秒一跳的 `Timer` 拉新消息，手表上白耗电、断网时还会反复重试，已删掉，改为顶栏「刷新」按钮 + 写完私信返回时刷新。**停在会话里时仍持续标已读**：每次拉到新消息就 `update_ack` 到最后一条的 `msg_seqno`；ack 的 seqno **必须取刚拉到那批数据的局部变量**，不能读仍在 UI 线程异步填充的 `list`（IO 线程读到空表会抛）。
- UI 落点：会话项的菜单逻辑属可选私有功能（实现见私有仓）。公开侧的 `adapter/message/PrivateMsgSessionsAdapter.kt` 只负责列表渲染，`activity/message/MessageActivity.kt` 的会话加载已抽成 `loadSessions()`，私有实现通过构造参数回调它重新拉列表（服务端才是唯一真相）。
- **单会话「聊天设置」（可选私有功能，26.11.23）**：逐会话的推送 / 置顶 / 免打扰 / 拦截 / 拉黑开关页在私有仓，公开仓库里没有这个页面，只有 `PrivateMsgApi` 上对应的会话级方法。公开侧改到这里只需知道两条：写入失败必须把开关拨回本地值再报错（否则 UI 会长期显示服务端没接受的状态），以及**被拦截 ≠ 被拉黑**，别拿一个去判另一个。
- **`get_session_ss` / `set_push_ss` 属 `link_setting` 族**（`bilibili-API/docs/message/private_msg.md:941-1011`、`:1259-1318`），前缀 `https://api.vc.bilibili.com/link_setting/v1/link_setting/`，**只支持用户会话**，参数是 `talker_uid`（没有 `session_type`）。响应 `data.push_setting` 0 接收 / 1 不接收，`data.show_push_setting` 决定**要不要渲染这个开关**（服务端说不显示就别显示），`follow_status` 128 = 已拉黑。封装 `PrivateMsgApi.buildSessionSsUrl(long)` / `parseSessionSs(JSONObject)` / `getSessionSs(long)` / `setPushSs(long, boolean)`，纯函数 `pushSettingFor(boolean)`（true→0）同批配单测。
- **`update_intercept` 只吃 `talker_id` + `status`**（`bilibili-API/docs/message/private_msg.md:1320-1379`，0 取消拦截 / 1 设置拦截），**不带 `session_type`**；封装 `PrivateMsgApi.updateIntercept(long, boolean)` + `statusForIntercept(boolean)`。会话对象里的 `is_intercept` 是拦截标记，与拉黑是两件事——**被拦截 ≠ 被拉黑**，别拿一个去判另一个。
- **拉黑不走私信接口**：`api/UserInfoApi.java` 的 `relationModify(long mid, int act, int reSrc)`，act 5 拉黑 / 6 解除（`RELATION_ACT_BLOCK` / `RELATION_ACT_UNBLOCK`），`re_src` 私信场景传 11（`RELATION_RE_SRC_IM`，与关注页的取值不同）。**拉黑会同时解除关注关系**，所以界面先弹确认框再发请求；判断「已拉黑」看 `get_session_ss` 的 `follow_status == 128`（`PrivateMsgApi.FOLLOW_STATUS_BLOCKED`）。

### 7.14 私信图片消息（`msg_type=2`，26.10.04 批次 5 新增）

- **content 结构是硬约定**（`bilibili-API/docs/message/private_msg_content.md:27-57`）：`url` / `width` / `height` / `imageType` / `original` / `size`。组装入口是纯函数 `PrivateMsgApi.buildImageContent(url, width, height, byteSize, imageType)`，配套 `sizeToKb(long)`（KB，三位小数）与 `imageTypeOf(String)`（去 `image/` 前缀、`jpg`→`jpeg`）。
- **`url` 必须是 B 站图床地址**，否则返回 21037「图片格式不合法，不要调戏接口啦」。所以发图必须先上传：`ImageApi.prepareImage(context, uri)`（最长边 2048 压 JPEG90，GIF/PNG 在阈值内原样透传）→ `ImageApi.uploadImage(data, fileName, mimeType, biz)`（`POST https://api.bilibili.com/x/dynamic/feed/draw/upload_bfs`）。
- **`width`/`height` 不是可选项**：不带会在客户端显示异常（接口不报错），必须用上传返回的 `UploadedImage.width/height`。
- `biz` 没有私信专用值，复用 `ImageApi.BIZ_REPLY`（`new_reply`）——21037 只校验"是不是 B 站图床"，图床本身共用一个 `upload_bfs`。
- UI 落点：`activity/message/PrivateMsgActivity.kt` 的 `imageBtn`（布局 `activity_private_msg.xml` 里是个文字按钮「图」，因为 `res/drawable/` 没有图片类图标，且新增资源文件会踩 build cache 陈旧资源坑）+ `pickImage()`（**`ACTION_GET_CONTENT`**，手表相册不一定支持 `ACTION_PICK`）+ `sendImage(uri)`。
- **已知取舍：不做 EXIF 旋转**（无 `androidx.exifinterface` 依赖、约定不轻易加库），竖拍照片方向可能与相册显示不一致，与 `WriteReplyActivity` 行为一致。

### 7.15 新消息通知（26.10.04 批次 5 的 C14 新增）

- 全库通知现有四处：`DownloadService`（渠道 `biliterminal_download`、通知 ID **1027**）、`PlaybackService`（渠道 `playback_channel`、通知 ID **1028**）、本节的 `util/MsgNotifier.kt` 新消息（渠道 `private_msg_channel`、通知 ID **1029**）、以及同文件里的追番更新（渠道 `bangumi_update_channel`、通知 ID **1030**，见 §7.16）。**新增通知必须先确认 ID 不撞车**，撞了会互相覆盖。
- `MsgNotifier` 的三个成员：`notifyNewMessages(context, privateMsgUnread, otherUnread)`、`cancel(context)`、以及两个纯函数 `shouldNotify(previousUnread, currentUnread, enabled)` / `summaryText(privateMsgUnread, otherUnread)`。纯函数被 `util/MsgNotifierTest.kt` 覆盖。
- **提醒判据是"未读变多"而不是"有未读"**：`shouldNotify` = 开关开 && `currentUnread > 0` && `currentUnread > previousUnread`。否则每次冷启动都会弹，变成骚扰。`previousUnread` 取的是 `SharedPreferencesUtil.MESSAGE_UPDATE_NUM`（上次检查后存下的总未读）。
- **触发点是 `BiliTerminal.onCreate` 里既有的未读检查**（受「消息数量检查」开关注释）：`MessageApi.checkPrivateMsgUnread()` 给 `privateMsgUnread`、`checkMessageUnread()`（at + reply）给 `otherUnread`，**实参顺序别搞反**。项目无 WorkManager / AlarmManager 依赖，也不为此新增，所以没有后台定时提醒。
- **未读检查失败不再把 `MESSAGE_UPDATE_NUM` 清零**（C14 的行为变更）：清零会让下一次成功检查把"老未读"当成新增未读，网络抖一次就重复弹通知；现在只记 `Logu.w`。改动这里前先想清楚通知会不会重复。
- Android 13+ 需要运行时 `POST_NOTIFICATIONS`，在 `activity/message/MessageActivity.kt` 的 `requestNotificationPermissionIfNeeded()` 里申请；未授权时 `notifyNewMessages` 因 `areNotificationsEnabled()` 为 false 静默放弃，**不报错**——调试"通知不弹"时先查权限/系统开关，不要只盯代码。
- 开关键：`SettingsKeys.PRIVATE_MSG_NOTIFY_ENABLE`（`private_msg_notify_enable`，默认开）；**设置入口在第一层级的「通知设置」分组**（`GROUP_NOTIFY`，`SettingGroupActivity.buildNotifyGroup()`），可搜索条目在 `SettingsIndex`（`Entry("新消息通知", …) { openGroup(GROUP_NOTIFY, "通知设置", "新消息通知") }`）。**原先埋在「内容与浏览 → 通用偏好 → 更新提醒」里，已从 `SettingPrefActivity` 移除**——同一开关留两个入口会出现「一处改了另一处不刷新」的假故障（用户会以为设置没生效）。
- **不做 RemoteInput 速回**（用户拍板）：要额外权限 + 跨进程回复广播，手表打字成本高，收益不抵复杂度；点通知 = 打开消息页（`PendingIntent` 用 `NEW_TASK or CLEAR_TOP` + `FLAG_IMMUTABLE`）。
- 两个 `notify*` 里的建渠道重复代码已抽成私有 `ensureChannel(context, id, name, description)`（Android 8.0+ 必须建渠道，重复创建同名渠道是幂等的）；再往这个文件加通知时复用它，别再抄一遍。

### 7.16 追番更新提醒（26.10.04 批次 5 的 C16 新增）

- 链路：`BiliTerminal.onCreate` 第三块（在未读检查之后、`checkAppUpdate()` 之前）→ `util/BangumiUpdateChecker.checkAndNotify(context)` → `api/BangumiApi.getFollowedBangumi()` → 与快照 diff → `util/MsgNotifier.notifyBangumiUpdates(context, titles)`（通知 ID **1030**，`PendingIntent` 指向 `activity/user/FollowingBangumisActivity`）。
- **判据是同一部番的 `new_ep.id` 变了**（`model/FollowedBangumi.newEpId`），不是总集数、也不是服务端的 `is_new`（后者会被用户在别的客户端看过之后清掉）。纯逻辑 `BangumiUpdateChecker.findUpdated(stored, current)` 只认三种情况：快照里存在、`newEpId` 变了、且当前 `newEpId > 0`。
- **首次检查只写快照、不提醒**；**这次新追的番不算更新**；**快照只在成功拉到列表后写回**（失败保持旧快照，否则下次把老集当新集重复提醒，与 §7.15 未读检查失败不清零同理）。快照是 `SharedPreferencesUtil.BANGUMI_UPDATE_SNAPSHOT`（`bangumi_update_snapshot`），内容是 `{"media_id": new_ep_id, …}` 整份替换。
- **拉取上限 10 页 × 30 条 = 300 部**（`FOLLOW_PAGE_SIZE` / `FOLLOW_MAX_PAGES`，`ps` 定义域 1-30）：冷启动不该为一个提醒把流量打满。接口是 `x/space/bangumi/follow/list`（`type=1` 追番、`follow_status=0`），与列表页用的 `getFollowingList(int, List<VideoCard>)` **是两个用途**，别合并。
- 开关键 `SettingsKeys.BANGUMI_UPDATE_NOTIFY_ENABLE`（`bangumi_update_notify_enable`，默认开），设置入口与 §7.15 同在第一层级的「通知设置」分组（同属 `buildNotifyGroup()`）；文案 `desc_bangumi_update_notify_enable`。
- **不做后台定时**（用户拍板）：项目没有也不引入 WorkManager / AlarmManager；`getFollowedBangumi()` 未登录时返回空表，`checkAndNotify` 遇到空表直接返回且**不覆盖快照**。
- 单测：`api/BangumiApiTest.kt`（纯解析）、`util/BangumiUpdateCheckerTest.kt`（快照往返 + 更新判定）、`util/MsgNotifierTest.kt` 的 `bangumiSummaryText`、`util/SettingsKeysTest.kt` 的键名钉子。

### 7.17 评论列表的两种排序：主列表走服务端、楼中楼只能客户端排（26.10.04 批次 6 的 C4）

- **主评论列表**（`activity/reply/ReplyFragment.kt`）用服务端排序：`/x/v2/reply`（翻页）的 `sort`（0=时间/1=点赞数/2=回复数）与 `/x/v2/reply/wbi/main`（懒加载）的 `mode`（0/3=仅热度、1=热度+时间、2=仅时间），由 `api/ReplyApi.getReplies`/`getRepliesLazy` 透传。`ReplyFragment.kt:370` 在 2/3 两档之间切换。
- **楼中楼**（`activity/reply/ReplyInfoActivity.kt`）**没有服务端排序可用**：`/x/v2/reply/reply` 的参数只有 `type`/`oid`/`root`/`ps`/`pn`，**没有 sort / mode**，而且每页最多只返回 20 条。所以详情页的排序开关是**纯客户端**的：`model/Reply.sortReplies(List<Reply>, int sort, int fromIndex)`，`sort` 取 `Reply.SORT_TIME`（0，即服务端返回的回复顺序，直接不动列表）或 `Reply.SORT_LIKE`（1，按 `likeCount` 降序，`Collections.sort` 是稳定排序，同热度保持时间序）。
- **`fromIndex` 必须传 1**：评论详情页的第 0 位是根评论（所有楼中楼回复的父评论），不能被排进子评论里。翻页累积时也要带上新页重新排（`sort == SORT_LIKE` 时整体 `notifyDataSetChanged`，其余情况仍走 `notifyItemRangeInserted`）。
- 排序按钮文案由 `ReplyAdapter.sortLabel()` 给出——详情页是「时间排序/热度排序」（0/1），主列表是服务端的「时间排序/热度排序」（2/3），**两套取值不一样，别共用一张表**（旧代码共用 `sorts[sort]`，导致详情页永远显示「未知排序」；而且旧详情页把这个按钮设成了 `GONE`，等于根本没有排序入口）。
- **「按时间」不用 `floor` 排**：`floor` 在部分评论区不存在（`bilibili-API/docs/comment/readme.md` 的字段表注明「若不支持楼层则无此项」），而接口返回顺序本身就是回复顺序，直接用更稳。`seek_rpid` + `min_floor` 的「定位到某条评论」没做（C4 的另一半，暂不需要）。
- 单测：`app/src/test/java/com/RobinNotBad/BiliClient/model/ReplySortTest.kt`（降序、同热度稳定、`SORT_TIME` 不动列表、`fromIndex` 之前的元素不动、null/空/越界 fromIndex 不抛）。

### 7.18 带图评论的发送闸门（26.10.04 批次 6 的 C6b）

- 带图评论是「选图 → 压缩 → 上传图床（`ReplyApi.uploadReplyImage`）→ 拿 `image_url` → 拼 `pictures` → 发评论」两段式，**选完图界面立刻就有图了，但上传还在后台跑**。`activity/reply/WriteReplyActivity.kt` 用 `pendingUploads` 记「仍在上传的张数」，发送前必须过闸：`ReplyApi.canSendReply(pendingUploads)` 为 false 时只提示 `ReplyApi.uploadPendingTip(k)`，不发送。
- **为什么必须有这道闸**：调用方拼 `pictures` 时只能拿到**已成功**的上传结果，图没传完就发送 = 评论**少图发出且没有任何提示**（本地还因为把后到的 url 补进 `resultReply.pictureList` 而显示得比实际更多）。
- **闸门要在点下的那一刻置位**（`@Volatile sending`），并在后台 `try/finally` 里松开：成功了会 `finish()`，失败/提前 return 也要松，否则用户之后再想发就永远被挡。原实现是等请求返回才置位，等待期连点会发出两条评论。
- 这两个判断是**纯函数**（`api/ReplyApi.java` 的 `canSendReply`/`uploadPendingTip`），与 `actionErrorMsg(int)` 同类；`activity_write_reply.xml` 里没有进度控件，所以「上传中」只用按钮文字（`imageText`）表达，**不做按字节的进度条**（用户拍板只做第 1 步）。
- **图床 biz 必须与动态图一致（`new_dyn`）**：`upload_bfs` 的 `biz` 只决定图片落在哪个 BFS 目录，而评论 `pictures` 只认 `/bfs/new_dyn/` 下的图。26.10.02 的 F3-c 把它改成自造值 `new_reply`，结果是图能上传、发评论时被服务端以 12066 拒绝；26.11.02 恢复为 `new_dyn`（`ReplyApi.BIZ_DYNAMIC`）。私信图是另一个目录，走 `ReplyApi.BIZ_MESSAGE = "im"`（原先误复用了评论 biz）。
- **不再做大会员前置拦截**（26.11.02）：图片评论的资格由服务端判定，客户端拦只会把「服务端允许」的非大会员挡在选图页外。现在点「图片」直接进选图页，被拒时由发送失败分支展示服务端的码/原话（`ReplyApi.sendReplyDetailed` + `ApiErrorText.uploadFailed`）。
- **`code=0` 不等于「评论区已经能看到」（反馈 #85，26.11.02）**：`/x/v2/reply/add` 可能在评论进审核 / 尚未同步到公开列表时就回 `code=0`（还会带 `data.reply`）。旧实现直接提示「发送成功」并把评论本地插进列表，用户一刷新评论区就发现评论没了，体验上就是「发不出去」。现在一级评论发送成功后走 `ReplyApi.isReplyVisible(oid, rpid, type)`：用 `getRepliesLazy(..., mode=2)` + `seek_rpid` 直接定位新评论，按 0 / 0.4s / 1.0s 三次重试，查到才算成功；三次都查不到再兜底查一次「按时间的第一页」（`seek_rpid` 在个别评论区可能不生效），仍查不到就提示「已提交但评论区暂时查不到（可能正在审核）」，**不插入本地列表、不 finish 写评论页**（原文保留，用户可稍后刷新确认或重试）。`SendReplyResult` 因此多带一个 `rpid`（`data.reply` 为 null 时也能核实）；判定逻辑 `ReplyApi.containsReplyId` 是纯函数（含楼中楼），有 `ReplyApiTest` 单测。楼中楼回复暂不做可见性核实（`seek_rpid` 对子评论不可靠，仍有本地插入的老行为）。

### 7.19 动态的编辑与「管理」菜单（26.10.04 批次 6 的 C7）

- **一条动态能不能编辑/删除，看服务端下发的三点菜单**：`api/DynamicApi.java` 解析 `module_more.three_point_items[].type` 时，`THREE_POINT_DELETE` → `Dynamic.canDelete`、`THREE_POINT_EDIT` → `Dynamic.canEdit`。**两个开关独立**，不能用 `canDelete` 顶替 `canEdit`；`model/Dynamic.java` 的 `canEdit` 是 C7 新增的（`isTop` 早已解析但至今没有 UI 读它）。
- **列表项的管理入口是 AlertDialog 菜单，不再是「两次长按删除」**：`adapter/dynamic/DynamicHolder.kt` 的 `getManageAction(...)`（列表版 4/5 参重载 + 详情版 2/3 参重载）→ `showManageMenu(activity, dynamic, onEdited, onDeleted)`，菜单项按 `canEdit`/`canDelete` 动态拼；holder 上一律用 `setManageAction(...)` 装（点击与长按同源）。四个绑定点：`adapter/dynamic/DynamicAdapter.kt`、`adapter/dynamic/UserDynamicAdapter.kt`、`activity/dynamic/DynamicInfoFragment.kt`、`adapter/dynamic/TopicDynamicAdapter.kt`（26.12.10 起话题页也改走这条路径）；可见条件统一是 `canDelete || canEdit`。
- **`cell_dynamic.xml` 里 `item_dynamic_delete` 的文案已从「删除」改成「管理」**，点一下与长按都弹同一个菜单（`showDynamic` 里把它 `setOnClickListener { performLongClick() }`，不另维护一份回调）。
- **编辑走 PiliPlus 的接口**：`POST https://api.bilibili.com/x/dynamic/feed/edit/dyn`，query 要 `platform=web`、`csrf`、`x-bili-device-req-json`（`{"platform":"web","device":"pc","spmid":"333.1368"}`）、`w_dyn_req.upload_id`（`mid_秒级时间戳_四位随机数`，纯函数 `DynamicApi.buildUploadId(mid, seconds, random)`）、`w_dyn_req.meta`（`{"app_meta":{"from":"create.dynamic.web","mobi_app":"web"}}`），**整条 query 要过 `ConfInfoApi.signWBI`**；body 是 `{"dyn_req":{content:{contents},scene,meta,upload_id,…},"dyn_id_str":"<id>"}`；返回 `code`，0 为成功（`editErrorMsg(code)` 给文案）。**编辑接口没有 `timer_pub_time`**（定时发布只能走发布接口，见 C9）。
- **编辑页与发布页是同一个 Activity**：`activity/dynamic/send/SendDynamicActivity.kt` 读 `intent.getLongExtra("edit_dyn_id", -1L)` 区分；编辑模式下预填 `edit_text`、**不看 `TerminalContext` 的转发内容**（它只在 `onDestroy` 清，会把上一次转发的卡片画到编辑页上）、隐藏投票与带图入口，发送时在页内直接调 `DynamicApi.editDynamic(...)` 并把新正文回传。
- **结果回调借 Activity 上的一个槽位**：`ActivityResultLauncher` 只能在 Activity 上注册一次，没有 per-holder 回调注册点，所以 `BaseActivity` 上留了 `@JvmField var pendingDynamicEdit: ((String) -> Unit)?`，`DynamicActivity.getEditDynamicLauncher(activity)` 在结果回来时**先取走再清空**。发起编辑前由 `DynamicHolder.launchEdit` 把「怎么刷新这一条」放进去。
- **置顶 / 取消置顶**（C8）：`DynamicApi.setDynamicTop(dynId, top)` 走 `POST /x/dynamic/feed/space/set_top` 或 `/x/dynamic/feed/space/rm_top`（路径片段由纯函数 `topPath(top)` 给），正文只有 `{"dyn_str":"<id>"}`、csrf 走 query，且要求 Cookie 里 `buvid3` 非空。**入口门槛用 `canDelete`**（别人的动态不下发 `THREE_POINT_DELETE`），菜单文案按 `dynamic.isTop` 在「置顶动态 / 取消置顶」之间切换；成功后本地翻 `isTop` 并刷新那一条（首页/空间的「置顶」标记来自服务端 `module_tag`，不刷新菜单还是旧文案）。
- **编辑是有损的**：`Dynamic` 没有原始正文，只能用 `content.toString()` 预填；WEB 链接节点只存 `orig_text`（URL 丢了）、@ 与表情会退化成文本形式，**编辑保存后这些结构会按纯文本重新提交**。这是已知取舍，已写进真机清单。

---

### 7.20 定时发布（26.10.04 批次 6 的 C9）

- **字段格式是坑**：`option.timer_pub_time` 要的是**秒级时间戳（整数）**，不是 `yyyy-MM-dd HH:mm` 字符串——`DynamicApi.buildPublishOption(boolean privatePub, Integer closeComment, Integer upChooseComment, Integer timerPubTime)` 的旧注释写的是后者，26.10.04 已改成 `Integer` 并订正 javadoc（上游 web 端与 PiliPlus 传的都是 int）。**编辑接口没有这个字段**，定时只能走发布接口（create/dyn）。
- **`buildPublishOption` 原来零调用点**：C9 之前它一直没人用（死代码），现在由 `activity/dynamic/DynamicActivity.kt` 的 `writeDynamicLauncher` 调用：从结果 intent 读 `getLongExtra("timerPubTime", 0L)`，> 0 才拼 `option`，否则传 `null` 保持四条既有发布链路原样（投票分支 `publishComplex`、带图 `publishImageContent`、纯文本 `publishTextContent(text)`、带 @/表情 `publishTextContent(text, atUids, option, emoteTexts)` 都接收 `option`）。
- **UI 只给固定档**：`activity/dynamic/send/SendDynamicActivity.kt` 的 `add_timer`（布局 `res/layout/activity_send_dynamic.xml` 新增的卡片，文案「定时发布」）点开是 AlertDialog 六项：10/30/60/120 分钟后、明天 12:00、不定时。手表上输入日期时间不现实，项目里也没有 DatePicker/TimePicker 先例，所以不做自由输入；算时间走纯函数 `DynamicApi.timerSecondsAt(nowSeconds, addMinutes)`（可单测），「明天 12:00」用 `Calendar` 在页内算。选中后按钮文案变成「定时：MM-dd HH:mm」。
- **入口只在普通发布时露出**：转发走 `relayDynamic`（没有 option）、编辑接口没有定时字段，所以 `add_timer` 与 `add_pic` 一样按 `normalPublish` 显隐。
- **定时成功后不做本地插入**：动态此刻还没真正发出去，`getDynamic` 拿回的状态不对，插进列表只会显示一条「将来才发」的动态；改为提示「已设置定时发布~」并跳过本地插入，由下拉刷新兜底。
- **真机待验证**：服务端对「离现在太近」的定时（如 10 分钟后）可能直接拒（`publishComplex` 只回 -1，页面显示「发送失败」），所以 C9 的真机清单第一条就是试 10 分钟档；若被拒就把最近档改大或改为草稿箱方案（`x/dynamic/feed/get_drafts` 的 `publish_time`）。

---

### 7.21 话题（26.10.04 批次 6 的 C10）

- **两个接口，一个 `api/TopicApi.java`**：
  - 话题动态列表 `GET https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/topic`（`topic_id` 必、`offset`、`page_size=20`、`source=Web`、`features`），**整条 query 要过 `ConfInfoApi.signWBI(DmImgParamUtil.getDmImgParamsUrl(url))`**（与动态首页同一套）。返回 `data.topic_card_list.{has_more, items[], offset}`，其中 **`items[]` 是套壳** `{dynamic_card_item, topic_type}`——必须取内层 `dynamic_card_item` 再交给 `DynamicApi.analyzeDynamic(JSONObject)`（该方法已是 `public static`，话题页直接复用，不必另写解析）。`has_more == false` 时 `getTopicDynamicList` 返回空串表示到底，否则返回新的 `offset`。
  - 话题广场 `GET https://app.bilibili.com/x/topic/web/dynamic/rcmd`（`page_size=9`、`source=Web`、`web_location=333.1365`），返回 `data.topic_items[]`：`id`/`name`/`discuss`/`dynamics`/`view`。这是**唯一的话题 id 来源**：动态正文里的话题节点（`RICH_TEXT_NODE_TYPE_TOPIC`）只带搜索页跳转链接，反推不出话题 id，所以广场入口是必须的，不是可选装饰。
- **一个 Activity 两种形态**：`activity/dynamic/DynamicTopicActivity.kt` 继承 `RefreshListActivity`，读 `intent.getLongExtra("topic_id", 0L)`——没有就是广场（`TopicAdapter` 列表，`bottom = true` 单页），有就是该话题的动态列表（`TopicDynamicAdapter` + `offset` 翻页）。广场点一项**用同一个 Activity 再 start 一次**（把 `topic_id`/`topic_name` 传过去），返回即回广场，不用另写页面也不用 Fragment。
- **入口在动态页动作卡片**：`res/layout/cell_dynamic_action.xml` 新增 `MaterialButton id=topic`（文案「话题广场」，整行），点击在 `adapter/dynamic/DynamicAdapter.kt` 的 `WriteDynamic` 绑定。**没有走新菜单项**——`util/MenuConfig.kt` 的 `loadEnabled` 对老用户已存的 `menu_enabled` 直接返回，新增 key 不会自动出现，加菜单项等于只有新用户能看到。
  > 真要给**已有用户**加一个默认启用的菜单项，得配一次迁移：`MenuConfig.ensureExit`（26.11.02 给动作项 `EXIT = "exit"` 做的）是现成样板——先判「这一项不在启用列表里」，再用一个由 `saveEnabled` 写入的标记键（`menu_exit_state`）区分「老数据缺项」与「用户主动关掉了」，只有前者才补进列表并写回。
- **话题动态列表 adpater 必须自己写**：`DynamicAdapter.kt` 硬绑 `context as DynamicActivity`（还用 `writeDynamicLauncher`/`selectTypeLauncher`），`UserDynamicAdapter.kt` 需要 `UserInfo` 且第 0 位是用户信息头，两者都不能复用。`TopicDynamicAdapter` 只复用 `DynamicHolder`（item 布局 `res/layout/cell_dynamic.xml`，管理入口走 `holder.setManageAction(DynamicHolder.getManageAction(activity, dynamicList, realPosition, this))`，26.12.10 起与另两页同源）。
- **它保留了第 0 位的头部占位**（复用 `res/layout/cell_goto.xml` 的那个 `text`，显示 `#话题名`）：`getItemCount() = dynamicList.size + 1`、`realPosition = position - 1`。不是为了好看——`getManageAction` 列表版在置顶/编辑成功后会**按 `realPosition + 1` 反推要刷新的行**，去掉头部占位会刷错行。翻页通知起点因此是 `lastSize + 1`。
- **发布器不加话题选择**（用户拍板）：发动态要带话题得先有 id，而正文里拿不到 id；既要话题选择器又要话题搜索，属另一件事。

### 7.22 笔记：列表 + 详情（26.10.04 批次 6 的 C27 起步，26.11.23 重做成两页）

- **入口**：视频详情页整行 `MaterialButton id=note`（布局 `res/layout/fragment_video_info.xml`，文案「笔记」）。**26.11.23 起默认显示**（`util/DetailEntryPrefs.kt` 的 `DEFAULT_NOTE_ENABLED = true`，可在「设置 → 内容与浏览 → 详情页设置 → 视频笔记」里关），并且**不再与登录态挂钩**：公开笔记免登录可看，`VideoInfoFragment` 里只有「我的笔记」那一行看 `SharedPreferencesUtil.mid`，笔记按钮只看 `DetailEntryPrefs.isNoteEntryEnabled()`。
- **两个页面**：`activity/note/NoteActivity.kt`（列表）→ `activity/note/NoteDetailActivity.kt`（详情）。都是 `RefreshListActivity` 子类，因此复用 `activity_simple_refresh.xml`（自带下拉刷新、空态提示、上拉翻页、表冠滚动），详情页把头部做成第 0 个 item 由 `adapter/note/NoteContentAdapter.kt` 渲染。清单里两个 Activity 都是 `exported="false"`；Debug 清单各有一份 `exported=true` + `android.permission.DUMP` 的副本（方便 adb 起页做 L1）。
- **列表页怎么拼**：先 `loadOwnNote()`——登录且 `x/note/list/archive` 有 id 时在首位加一行「我的笔记」（标题取那篇文章的，失败只 `Log.w`、不影响公开列表）；再 `NoteApi.getPublicNoteList(aid, 1, 10)` 分页。行渲染在 `adapter/note/NoteSummaryAdapter.kt`，own 行副标题是「私有笔记 · 只有你自己能看到」，公开行是「作者 · 日期 · n 赞」（`TimeUtil.formatDate(pubtime * 1000)`，`pubtime` 是**秒**，由 `NoteApi.parsePubtime` 从接口给的字符串换算，见下条）。
- **空态分三档**：`show_public_note=false` → 「这个视频的公开笔记已关闭」；服务端 `message` 非空 → 原样显示（「还没有人发布笔记哦，快去发布一篇吧～」）；否则「这个视频还没有笔记」。首屏失败**不要**调 `loadFail(e)`（它会把 `page` 退成 0），改成 `showEmptyWith(NoteApi.failureText(e))`。
- **公开笔记接口（免登录）**：`GET https://api.bilibili.com/x/note/publish/list/archive?oid=<aid>&oid_type=0&ps=<n>&pn=<n>` → `data.list[]`（`cvid`/`title`/`summary`/`pubtime`/`likes`/`has_like`/`author{mid,name,face}`）、`data.page{total,size,num}`（`hasMore` 由 `NoteApi.hasMore(JSONObject)` 判：`num*size < total`）、`data.show_public_note`、`data.message`；**`list` 常常是 `null`**，要当空表。详情 `GET https://api.bilibili.com/x/note/publish/info?cvid=<cvid>` 同样免登录。**公开笔记是逐视频开关的**，多数视频本来就是空（实测 aid=338677252 返回 `show_public_note:false`），所以「列表空」不等于功能坏了。
- **`pubtime` 是格式化字符串，不是时间戳**：26.11.23 用真实响应（`list/archive?oid=170001`）实测，`data.list[].pubtime` 给的是 `"2025-11-20 10:27"`——接口文档写的是时间戳，`node.optLong("pubtime", 0)` 对非数字串会**静默返回 0**，列表行的「作者 · 日期 · n 赞」于是只剩作者和点赞、时间整段消失。`NoteApi.parsePubtime(Object)` 两种都吃：`Number` 直接按秒，纯数字字符串按秒，其余按 `yyyy-MM-dd HH:mm`（再退化到 `yyyy-MM-dd`）在 **GMT+8** 下 `setLenient(false)` 解析成秒，解析不了给 0（调用方据此隐去时间，别显示 1970）。另外**详情接口没有 `pubtime` / `likes`**，时间只有 `last_mtime_text`。
- **`cvid` 不是专栏 cv 号**：把笔记的 `cvid` 扔给 `x/article/view?cvId=` 会 `-400`，两套 id 别混。
- **两个接口，一个 `api/NoteApi.java`**：`GET https://api.bilibili.com/x/note/list/archive?oid=<aid>&oid_type=0&csrf=<NetWorkUtil.currentCsrf()>`（**只能查私有笔记**，无笔记时 `data` 里**没有 `noteIds` 字段**，要当空表处理）→ `data.noteIds[]` 是**字符串数组**；`GET https://api.bilibili.com/x/note/info?oid=<aid>&oid_type=0&note_id=<id>`（不带 csrf）。错误码 `79502` 笔记详情未找到、`79503` 笔记正文未找到、`79514` 公开笔记没找到，另有 `-101`/`-400`，全部走纯函数 `NoteApi.noteErrorMsg(int)`；网络层抛异常时优先用服务端 `message`。
- **`note_id` 必须取 `note_id_str`**：接口文档自己的示例里 `note_id` 是 `24508729145690110` 而 `note_id_str` 是 `"24508729145690112"`——17 位超过 2^53，走 JSON number 已经丢精度。`NoteApi.pickNoteId(JSONObject)` 固定优先 `note_id_str`、回退 `note_id`，并且**全程按字符串传参**（`model/Note.noteId` 是 `String`）。
- **正文是 Quill delta，不是 HTML，也不能复用 opus 解析**：`data.content` 是一段 JSON 序列字符串，根数组元素形如 `{"attributes":{…},"insert": …}`——`insert` 是字符串就是文本，是对象则二选一 `imageUpload`（`url`/`status`/`width`，**`width` 是"图片宽度 - 2"**）或 `tag`（`cid`/`index` 分P/`seconds` 进度/`title` 等）。属性有 `bold`/`underline`/`strike`/`color`/`background`/`list`（`ordered`|`bullet`）/`size`。`model/OpusParagraph.java` + `OpusContentAdapter` 那套处理的是**嵌套**段落结构，这里是**扁平 delta 数组**，结构不兼容，所以另写了 `model/NoteBlock.java` + 纯函数 `NoteApi.parseBlocks(String)`（坏 JSON、根是对象、`insert` 对象里两种 key 都没有——一律安全跳过，不抛）。
- **渲染：delta → `NoteContentItem` → RecyclerView**。26.11.23 前是「拼一段 `SpannableStringBuilder` 塞进一个 `TextView`」，换成列表页后改成 `NoteApi.buildContent(List<NoteBlock>)` → `List<NoteContentItem>`（`model/NoteContentItem.java`，类型 `text`/`image`/`tag`）：连续文本合并成段、`\n` 分段、`ordered` 加 `"1. "`（遇普通段/图片/tag 归零重数）、`bullet` 加 `"• "`、图片与 tag 各占一行并结束当前段。样式不塞进 `Spannable` 而是落成 `model/NoteTextRun.java`（`start`/`end` 相对段落文本 + `bold`/`underline`/`strike`/`color`/`background`），这样合并逻辑能纯函数单测；`NoteContentAdapter` 再按 run 转 `StyleSpan`/`UnderlineSpan`/`StrikethroughSpan`/`ForegroundColorSpan`/`BackgroundColorSpan`（脏色值 `parseColor` 抛 `IllegalArgumentException` 就忽略）。tag 文案走 `formatTagSeconds(long)`：`[分P n mm:ss]` / `[视频进度 mm:ss]`。
- **图片地址必须补 `https:`**：delta 里给的是协议相对地址 `//i0.hdslb.com/bfs/note/x.jpg`，没有 scheme，Glide 会直接失败——这是 26.11.23 之前「笔记里图片全不显示」的直接原因之一。`NoteApi.normalizeImageUrl(String)` 在解析期补成 `https://…`，`imageWidth` 仍是服务端给的「图片宽度 - 2」。点图片进 `ImageViewerActivity`（该页**没有**起始下标参数，所以按单张一张票传 `imageList`）。
- **tag 点击跳播放进度**：tag 带 `cid`（分P）与 `seconds`。点击时在 `CenterThreadPool` 里 `VideoInfoApi.getVideoInfo(aid)` → `videoInfo.cids.indexOf(tagCid)`（找不到取 0）→ `videoInfo.toPlayerData(index)` → `data.progress = tagSeconds * 1000`（`PlayerData.progress` 单位是**毫秒**）→ `PlayerApi.startGettingUrl(data)`。
- **没做的**：写笔记（官方是 H5 编辑页，本轮不动）、给公开笔记点赞（`has_like` 只解析不展示按钮）、删除笔记、独立「我的笔记」列表页（`x/note/list`，需登录）。
- **诊断**：`api/NoteApi.java` 的日志 tag 统一是 `BiliNote`，`adb logcat -s BiliNote` 看全链路（请求 url、`code`、服务端 `message`，csrf 已打码）。

### 7.23 稍后再看「未看完」分类（26.10.04 批次 7 的 C18）

- **判据直接用接口自带的两个字段**：`GET x/v2/history/toview/web` 的 `data.list[]` 里本来就有 `progress`（已看秒数）与 `duration`（总时长秒数），不需要查观看记录。纯函数 `api/WatchLaterApi.isUnfinished(progress, duration)`：`progress <= 0` → 不算「未看完」（那是"没播过"）；`duration <= 0` 视为未知、只看 `progress > 0`；否则 `progress < duration`。注意 `progress` 是**秒**、`VideoCard.progress` 也是秒，而 `PlayerData.progress` 是毫秒，别混。
- **`model/VideoCard.java` 新增 `public long duration = 0;`**：只有稍后再看接口会填，其它来源保持 0（未知）。它是 `Parcelable`，字段**只能追加在末尾**且构造器读取与 `writeToParcel` 写法必须成对（文件里有注释警告：顺序错位会静默串数据）。
- **筛选条是 `res/layout/activity_simple_refresh.xml` 里默认 `gone` 的 `filterBar`**：两个等宽 `TextView`（`filterAll`「全部」/`filterUnfinished`「未看完」）。和 `loadMoreTip` 一样放在 `SwipeRefreshLayout` **外面**，只有 `WatchLaterActivity` 在 `onCreate` 里改成 `VISIBLE`——所以对其它 `RefreshListActivity` 页面零影响。**没有做成 adapter 的头部项**：那会改变所有业务 adapter 的 `viewType`/`adapterPosition` 语义（本项目已有"头部占位导致 `+1` 通知起点"的坑，见 §7.9）。
- **切档不重新请求**：`activity/user/WatchLaterActivity.kt` 里 `allList` 存接口全量、`shownList` 是交给 adapter 的那个引用；切档只按 `WatchLaterApi.filterUnfinished` 重填 `shownList` + `notifyDataSetChanged()`。**删除时两张表都要改**（按对象 `allList.remove(card)`，按位 `shownList.removeAt(position)`），否则切档会"复活"已删条目。选中档位用 `ColorScheme.PRIMARY`，另一档用 `onCreate` 时从 `filterAll.currentTextColor` 抓到的默认色（不写死颜色常量）。
- **删除手势没动**：仍是原来的「4 秒内连点两次长按才删」，C18 只加分类。

### 7.24 收藏夹：排序 + 复制 / 移动（26.10.04 批次 7 的 C19）

- **「收藏夹排序」有两个层面，别混**：① **收藏内容列表**按服务端 `order` 参数重排（本项目已实现）；② **夹内手动拖拽排序**（上游 `POST x/v3/fav/resource/sort`，需 APP 签名）与**收藏夹本身排序**（上游 `POST x/v3/fav/folder/sort`，同样需 APP 签名）**本项目未实现**，已记入 `docs/FEATURES.md` §8.5 待做清单。`x/v3/fav/resource/list` 的 `order` 取值 `mtime`（收藏时间）/`view`（播放量）/`pubtime`（投稿时间）。常量在 `api/FavoriteApi.java`：`ORDER_FAV_TIME`/`ORDER_VIEW`/`ORDER_PUBTIME`。
- **26.10.23 迁移删掉了整条老链路**：`x/space/fav/arc` 的 `getFolderVideos()`、`legacyOrder()`（老接口收藏时间叫 `fav_time`、新接口叫 `mtime` 的映射）都已不存在；唯一入口是 `getFolderVideosNew(mediaId, page, list, order)`，三参旧重载委托 `ORDER_FAV_TIME`。调用点不用再判「有没有 media_id 走哪条接口」。
- **排序必须重发请求，筛选不用**：`sortBar` 切档 = `page = 1` + `bottom = false` + 清 `videoList` + 重拉第一页；这与 C18 的 `filterBar`（纯本地过滤、只 `notifyDataSetChanged`）是两种东西，别抄错。
- **`sortBar` 也是 `res/layout/activity_simple_refresh.xml` 里默认 `gone` 的分组**（三个等宽 chip：`sortFavTime`/`sortView`/`sortPubtime`），只有 `FavoriteVideoListActivity` 会点亮，其它 `RefreshListActivity` 页面零影响。选中档位用 `ColorScheme.PRIMARY`，另两档用 `onCreate` 时从 chip 的 `currentTextColor` 抓到的默认色。
- **收藏夹列表源已换**：`getFavoriteFolders` 改 `GET x/v3/fav/folder/created/list?up_mid=&pn=&ps=100`（`has_more` 分页拉全），一次请求就拿到 `id`（media_id）/`title`/`cover`/`attr`，不再「`getBoxList` + `list-all` 两次请求拼 media_id」；`getUserFavoriteFolders` 走同一接口并跳过 `attr & 1`（私密）的条目。
- **media_id 直接来自服务端**：`FavoriteFolder.mediaId = id`，`FavoriteFolder.id = fid`（仅展示/兜底）。`adapter/favorite/FavoriteFolderAdapter.kt` 点击传 `mediaId` + `readOnly=false`（`UserFavoriteFolderAdapter.kt` 传 `readOnly=true`），不再传 `fid`。页面判定不变：`readOnly = getBooleanExtra("readOnly", mediaId > 0)`、`writable = !readOnly && mediaId > 0`；**`mediaId <= 0` 时 `fetch()` 直接返回 `-1`（按加载失败处理）**，老接口兜底分支与「连点两次长按删除」已一并删除。
- **写操作统一走 `POST x/v3/fav/resource/batch-deal`**：form `resources`（`{avid}:2` 逗号串）+ `add_media_ids` + `del_media_ids` + `csrf`（可同时加/删），私有 `dealFavorites()` 收口；`addFavorite(aid, mediaId)` 只传 `add_media_ids`，`deleteFavorite(aid, mediaId)` 与多选删除 `batchDeleteResources(mediaId, cards)` 只传 `del_media_ids`（`mediaId <= 0` 或资源为空直接返回 `-400` 不发请求）。老 `medialist/gateway/coll/resource/deal`、`medialist/gateway/coll/resource/batch/del`、`x/v3/fav/resource/batch-del` 全部弃用。
- **复制 / 移动仍走 `POST x/v3/fav/resource/copy` ∥ `/move`**：参数 `src_media_id`/`tar_media_id`/`mid`/`resources`/`platform=web`/`csrf`。`resources` 格式是 `{avid}:2`，拼装用纯函数 `FavoriteApi.buildResources(cards)`（跳过 `aid <= 0`），错误码文案用 `FavoriteApi.resourceErrorMsg(code)`（含 `11010` 内容不存在），多选删除复用同一套。
- **长按弹菜单而不是直接删**：`writable` 时弹「复制到…」「移动到…」「取消收藏」；复制/移动的目标收藏夹从 `FavoriteApi.getFavoriteFolders(mid)` 里选并**排除当前这个**（`mediaId` 相同或 `mediaId <= 0` 的不列）。移动成功要把那一条从 `videoList` 移除（`removeItem` 走 `notifyItemRemoved` + `notifyItemRangeChanged`，删空则 `showEmptyView()`）。

---

### 7.25 收藏夹多选删除（26.10.04 批次 7 的 C20）

可选私有功能，实现不在开源仓。

### 7.26 关注分组增删改（26.10.04 批次 7 的 C21）

- **三个写接口**（都在 `api/FollowApi.java`，走 `application/x-www-form-urlencoded` + `csrf`）：创建 `POST x/relation/tag/create` 参数 `tag`（**最长 16 字符**，`TAG_NAME_MAX_LENGTH = 16`）→ `createFollowTag(name)`；重命名 `POST x/relation/tag/update` 参数 `tagid`/`name` → `renameFollowTag(tagid, name)`；删除 `POST x/relation/tag/del` 参数 `tagid` → `deleteFollowTag(tagid)`。三者都经私有 `postTag(url, formData)` 统一取值 `code`（缺 `code` 记 `-1`）。
- **错误码文案集中在 `FollowApi.tagErrorMsg(code)`**：22101 名称有不允许字符 / 22102 分组数量超限 / 22103 分组名过长 / 22104 分组不存在 / 22106 同名分组已存在；本地预校验是纯函数 `FollowApi.checkTagName(name)`（空/全空白 → 「分组名不能为空」，trim 后 > 16 → 「分组名最多 16 个字」），两个纯函数都有 `api/FollowApiTest` 单测。
- **不新建输入页**：创建与重命名都复用 `activity/InputDialogActivity.kt`（extras `title`/`initial_text`/`hint`，回传 `input_text`），调用点照抄 `activity/video/local/LocalListActivity.kt` 的 `pendingInputCallback` + `registerForActivityResult` 范式。改名/删除入口是**长按分组标题**弹 `AlertDialog` 两项菜单（`adapter/user/FollowGroupAdapter.kt` 新增 `setOnGroupLongClickListener`），不是新按钮。（26.12.10 起输入弹窗统一走 `TerminalDialog.input`，`InputDialogActivity` 与 `pendingInputCallback` + `registerForActivityResult` 范式都已删除；改名/删除菜单现在是 `FollowUsersActivity.showGroupMenu()` 的 `TerminalDialog.menu`，「删除分组」进了 `danger`。）
- **`groupBar` 是 `res/layout/activity_simple_refresh.xml` 里第四个默认 `gone` 的分组**（前三个见 §7.23/§7.24/§7.25），只有关注列表的「分组模式」才在 `setupGroupBar()` 里点亮。里面原本只有一格「+ 新建分组」，26.12.05 起 `FollowUsersActivity.setupSearchBar()` 在分组模式下**再塞一格「搜索关注」进去**（两格各 `layout_weight = 1`，容器铺 `SegmentedBarStyle.applyTrack`）——分组模式再单开一行搜索条，手表上列表就只剩一条的高度。那一格由搜索状态接管：有关键词时 `groupCreate` 置 `GONE`（建完分组会 `loadGroupMode()` 整页重拉，把搜索结果顶掉），清空关键词再放回来。
- **系统分组不可编辑**：`isEditableTag(tag) = tag.tagid > 0`——默认分组（`tagid = 0`）与特别关注（`-10`）长按只提示「默认分组和特别关注不能改名或删除」。
- **分组模式不再过滤 `count == 0` 的分组**：原先 `loadGroupMode()` 只 `addGroup` 关注数 > 0 的分组，导致刚建好的空分组在列表里看不到、也就没法改名/删除；现在全部列出（空分组展开为空）。
- 增删改成功后一律**整页重拉**（重新 `loadGroupMode()` 造新 adapter——`RefreshListActivity.setAdapter` 只是赋值，没有「只能设一次」的守卫，安全）。
- **把某个关注加进分组（反馈 #88，26.11.02）**：`FollowApi.addFollowTagUsers(tagids, fid)` → `POST x/relation/tags/addUsers`（字段是复数 `tagids` / `fids`，纯函数 `addUsersFields` 钉字段名），语义是**追加**而不是移动（移动是 `tags/moveUsers`，两者字段名完全不同，`FollowApiAddUsersTest` 有对照断言）。入口在用户主页头部的关注按钮：**长按**「已关注」→ `FollowApi.getFollowTags()` + `FollowApi.getUserFollowTags(fid)`（`GET x/relation/tag/user?fid=`，响应是「分组 id → 分组名」对象）→ `TerminalDialog.menu` 列出自建分组（`tagid > 0`，已加入的带「（已加入）」后缀），末项「新建分组」→ `TerminalDialog.input` 取名 → 建完回查 tagid 再加入。未关注 / 未登录时长按不拦截（交回系统默认行为）。

### 7.27 下载服务分层：`DownloadService` 已拆分（26.10.04 批次 8 的 E2）

`DownloadPathResolver` 统一解析入队、执行和查找路径。旧目录归属匹配时复用，否则新单集目录保留 `aid`、`cid` 后缀，普通多 P 按 `aid` 分组，子目录按 `cid` 区分。写入元数据和替换成品都要核对归属。`PageOrderStore` 记录实际目录名，串行取消按队首和后移段各自的身份解析，不能按标题猜目录。

`DownloadBatchCoordinator` 在同一把锁内协调启动请求、系统投递与批次退出。运行时收到的唤醒合并为一次复查，串行和并行共用退出判断；已退出时重新启动服务。批次令牌隔离旧实例的回调，停止服务时使用对应的启动号。`started` 只作界面状态，不作独立的调度判断。

顺序分段任务在清单生成前由 `SerialPagePreparation` 管理临时列表项，取消与提交互斥。生成后由 `SerialPageQueue` 在事务中维护队首，`part_index` 只累计已完成数量，判定当前段还要校验 CID。网络失败让出队首，每轮执行每段至多补一次，暂停、删除、文件错误均不触发后移。取消时在删除清单的事务内取出队首和位置不小于分段总数的后移段，事务结束后只清理这些目录中的下载标记、临时媒体、续传记录和分片，不递归删除目录。

`SmartCache` 由应用前台生命周期驱动，串行选取单 P 投稿。自动入队在事务提交前记录任务 ID、稿件 ID 和账号。下载服务在取流前和传输中检查前台、电源及网络条件。探测大小后按容量决定是否回收，按完成时间选择本账号已登记且文件快照未变的目录。只恢复由策略暂停的任务。作者名单不截断，按账号保存轮询位置，每轮最多查五位。

`app/src/main/java/com/RobinNotBad/BiliClient/service/DownloadService.kt` 从 **1593 行**拆到 **1284 行**，实现按关注点搬到 `service/download/` 下四个新文件（同一 `service` 包的子包，**不是**新模块）。**对外 API 一字未改**——Java/Kotlin 调用点照旧写 `DownloadService.startDownload(...)` / `DownloadService.getDownloadProgress(...)`，`Companion` 里保留全部 10 个 `@JvmStatic` 字段与 24 个 `@JvmStatic` 函数做转发。

| 文件 | 关注点 | 关键点 |
| --- | --- | --- |
| `service/download/DownloadPathSpec.kt`（84 行） | 文件名 / 下载类型 / 结果码常量（新增 `FILE_VIDEO_MERGING = "video_merging.tmp"`） | 纯常量，无 IO 无 Context；`DownloadPathSpecTest` 72 行 |
| `service/download/DownloadProgressMath.kt` | `progressForBytes` / `pseudoProgress` / **DASH 阶段边界（仅探测失败的兜底）** / `byteRatio` / `monotoneProgress` | 纯函数；`DownloadProgressMathTest` + `service/DownloadBatchStatsTest`。**进度的主算法自 26.11.10 起在 `DownloadSectionBytes`**（见 §7.27 末段），阶段常量只剩兜底作用 |
| `service/download/DownloadProgressStore.kt` | 进程级状态：进度映射、`pausedMap`、每条任务的字节预算与速度采样器 | `internal object`；顶层 `DownloadProgressInfo` 是 **public**（被 public 门面返回） |
| `service/download/DownloadRepository.kt`（157 行） | DB 访问（`DownloadSqlHelper` 的增删查改） | `firstDown` 与视频元信息写入一起搬入 |
| `service/download/DownloadNotifier.kt`（122 行） | 通道、两个 Builder、每秒进度、`notifyExit` / `notifyCompletion` | **普通 class 持 Service 引用**，由 `onCreate` new 出来 |

**改下载相关代码前必读的三条**：

1. **锁：`start(Long)` 一行未搬**，仍是 `Companion` 的 `@JvmStatic @Synchronized`（`javap`：`DownloadService$Companion.start(long)` = `public final synchronized`、静态桥 = `public static synchronized`），`started` 的 check-then-act 全靠它；`batchRunning` 守卫（审计 S6）也在原位。**`speedLock`（`DownloadProgressStore` 内）与 Companion 监视器是两把独立的锁，不得互换或合并**——速度采样全程只认 `speedLock`。
2. **26.11.10 起口径变了，别再按老账算**：`speedStr` / `totalBytesDownloaded` 已**删除**（速度改为每条任务一个 `SpeedSampler`，字节改为每条任务一个 `DownloadSectionBytes`，见 §7.27 末段）；`isSpeedMode` / `activeDownloadsCount` **仍不是** volatile（UI 线程读、下载线程写是既有数据竞争）；死代码 `clear()` 与从未赋值的 `toastTimer` 原样保留。
3. **`pausedMap` 必须还是同一个实例**：`activity/video/local/DownloadListActivity.kt` 直接对它 add/remove，`Companion.pausedMap` 的 getter 直接返回 `DownloadProgressStore.pausedMap`，**不能复制**。同理 `notifyTimer` / `statusBuilder` / `completionBuilder` / `notifyManager` 仍声明在 Service 实例上（notifier 只读写、不另存），因此 `notifyTimer` 由 `private` 放宽为 `internal`。

**行为契约不变的部分**：channel id `biliterminal_download`、前台通知 `1027`、`notifyExit` 的 `2`、`notifyCompletion` 的 `id % 100 + 100`、download 表 **14 列 / version 6**（26.11.15 番剧缓存加了 `epid` / `season_id` / `season_type` 三列，见本节末段）、SP 键（`aria2_enabled` / `aria2_split` / `parallel_download_videos`）。**已知的可见性变化**：`DownloadProgressInfo` 的 FQN 由 `DownloadService$Companion$DownloadProgressInfo` 变为 `com.RobinNotBad.BiliClient.service.download.DownloadProgressInfo`（全仓无显式引用，按旧 FQN 反射的代码会失配）。

**26.10.13 完整性补丁（C3）**：高速单连接与分片失败后的单连接回退复用 `service/download/DownloadStreamTransfer.kt`（无 Android 依赖的流写入器）。GET 长度优先；HEAD 仅在响应成功且长度有效时作提示；未知长度保留 `-1`（不能伪造为 1）。必须真实 EOF、非空且已知长度精确相等才返回 `NORMAL`；网络读失败归 `ERR_NETWORK`，写入/flush 失败归 `ERR_FILE`。阶段完成只在资源关闭成功后发布，非暂停失败只清理本次目标文件（不删任务目录、不碰旧 `video.mp4`/`audio.m4a`）；建连及关闭异常同样优先保留暂停语义。`DownloadStreamTransferTest` 覆盖真实内存流与异常注入；DASH 阶段进度已在 §7.35 末尾改为 0.12 / 0.52 / 0.88 / 1.00（合并层见 §7.54），续传仍未改；本地音轨防重的播放侧补丁见 §7.4（下载替换事务仍未改）。

**26.10.25 分片看门狗与降级（`docs/review/fix-progress.md` §3.63）**：新增 `service/download/SegmentDownloadPolicy.kt`（73 行，`internal object` 纯逻辑，`SegmentDownloadPolicyTest` 8 例）——阈值 `STALL_TIMEOUT_MS = 12s` / `ABORT_JOIN_TIMEOUT_MS = 3s` / `FINISH_JOIN_TIMEOUT_MS = 30s`，判定 `hasStalled` / `isPartialContent` / `isRangeIgnored` / `parseContentRangeStart` / `isContentRangeMismatch` / `shouldDisableSegmentMode`。`downFileSpeedSeg` 的轮询循环**先判停滞再算进度**：超过 12s 没有任何分片收到新字节就 `Call.cancel()` 中止并回退整文件单连接（join 预算收紧到 3s，线程没退出直接报错，绝不并发重下）；`downloadSegment` 强制 `206` + `Content-Range` 起点校验、按分片边界限制写入量、每写一块喂一次看门狗；companion 的 `@Volatile segmentModeDisabled` 是**本次进程内**的降级记忆，命中后后续任务不再分片。下载专用 OkHttpClient 强制 `HTTP/1.1`（实测同一 CDN 直链：5 条 h1.1 连接聚合 ≈ 10.4MB/s vs 5 条 h2 流 ≈ 4.9MB/s），HEAD 额外加 15s `callTimeout`。**`pausedMap` / `speedLock` / companion 锁的三条约束不变**（见上）。

**26.11.29 引擎回退链：分片 → 单流 → 旧版（用户要求「分片一直失败就关掉分片重来，还失败就回退旧版下载器」）**：旧的 `segmentModeDisabled` 已被引擎档位取代——`service/download/DownloadEngineFallbackPolicy.kt`（纯逻辑，`DownloadEngineFallbackPolicyTest` 11 例）给出 `Engine { SEGMENT, SINGLE, LEGACY }`、`next()`、`chain()`、`shouldPersistAfterFailure(failed)`（分片失败只在本进程退避，**降级之后仍失败**才落盘）、`resolvePersisted(raw, savedAtMs, nowMs)`（7 天 TTL；脏记录 / 时间戳为 0 或来自未来一律回分片）。`DownloadService.downFileOnce` 因此变成**按档位逐级尝试的 while 链**：每一档失败（**只认 `ERR_NETWORK`**）就 `degradeEngine()` 降一级再来；成功 / 暂停 / 服务销毁 / 磁盘类失败 / 内部哨兵 `ERR_ABANDON = -5`（分片线程预算内没退出，再起一拨就是两拨线程写同一个文件）都直接返回。三档分别是 `downFileSpeed`（HEAD 探测 + `downFileSpeedSeg`，**不再自己回退单流**）/ `downFileSpeedSingle`（可续传）/ `downFileLegacy`（照 `DownloadActivity.download()` 的旧语义：`NetWorkUtil.get`、不带 Range、不读也不写 sidecar、不预分配、失败即删残片）。两处容易搞错的：①从分片降到的**那一次**单流必须 `clearResumeRecord` 且 `resumeTag = null`（`setLength` 出来的稀疏文件长度不能当断点）；②分片档位这次**没切到片**（小文件 / HEAD 说没有 Range）时 `SegmentAttempt.segmented = false`，链路直接返回、不降档——否则一张封面图下失败就能把整台机子的高速下载关掉。档位存在 companion 的 `@Volatile engineLevel` 里，用户在「设置 → 下载引擎」改「启用高速下载模式 / 使用旧版下载器」任一开关时 `resetEngineFallback()` 清空（`SettingGroupActivity.buildDownloadGroup` 的 `onChange`）。

**26.11.09 主 / 备线路换线 + 失败残留（反馈 #136，`docs/review/fix-progress.md` §3.143）**：playurl 的 `backupUrl` / `backup_url` 以前只被解析、没人用（`model/DashVideoStream.java:45-51`、`model/DashAudioStream.java:39-45`），现在贯通到下载器——`api/PlayerApi.java` 在 5 处取流点把候选线路写进 `PlayerData.videoUrlCandidates` / `audioUrlCandidates`（**不进 Parcel**，与 `dashData` 同理：一次取流的附属信息，跨 Intent 后本就过期），由 `service/download/DownloadUrlCandidates.kt`（`internal object`，主线路在前、去空去重）归一；`DownloadService.downFile(urls: List<String>, …)` 逐条尝试、**只对 `ERR_NETWORK` 换线**（`ERR_FILE`/`ERR_PAUSED`/`ERR_UNKNOWN` 立即返回），换线时打 `下载失败，换备用线路重试（n/N）`，原实现体改名 `downFileOnce(...)`，`downFile(url: String, …)` 保留成一行委托。同批还收了两处「堵死重试入口」的坑：`startDownload` 命中 `state="error"` 的记录时先删再入队（原来一律弹「已在下载队列中」），以及新增 `service/download/DownloadResiduePolicy.kt` + `DownloadService.cleanupFailedResidues()`（进 `DownloadListActivity` 时清历史失败任务的 `.DOWNLOADING` / 临时文件；**目录里有成品或 `.bak` 一律不动**，见 §7.51 的 `.bak` 口径）。**断点续传仍未做**，失败后依旧整文件重下。

**26.11.10 速度与进度改成按真实字节算（用户报「速度和进度显示的都非常不准确」，`docs/review/fix-progress.md` §3.146）**：三个根因一起修——①进度按**人为阶段权重**摊派（附件 0→12%、视频 12→52%、音频 52→88%、合并 88→100%），与真实字节比例无关（4K 视频流可能是音频的 30 倍，权重却只给 40:36，于是视频下完只走到 52%、音频下完却冲到 88%）；②速度是**全局一个**采样器、由通知栏定时器每秒推一次，喂的是整个批次的累计字节，于是列表每一行显示的都是同一个总速度；③那个全局计数器允许被减（失败分片 `addDownloadedBytes(-written)` 回滚），采样点落在回滚瞬间就会被 `coerceAtLeast(0)` 掩盖成 0，速度因此忽高忽低。改法（与 Bili23-Downloader 的 `_calculate_speed` / `calc_downloaded_size` 同口径）：

- 新增 `service/download/DownloadSectionBytes.kt`（`internal class`）：任务开始前 `probeSectionBytes` 探出视频流 + 音频流的 `Content-Length` 当**字节预算**，进度 = `(已完成文件字节 + 当前文件已下字节) / 预算`；`finishFile(actualBytes)` 用**实际**落盘字节（不是预算份额）、`finishAll()` 在合并前顶到 100%、`monotoneProgress` 保证回滚/重试时进度条不倒退、`growBudget` 处理"只探到一条流"的情况。`DownloadSectionBytesTest` 8 例。
- 新增 `service/download/SpeedSampler.kt`（`internal class`）：**每条任务一个**采样器，分母用实测时间差（`SystemClock.elapsedRealtime()`）、最小窗口 500ms、0.4 权重的 EMA 平滑、超过 2.5s 没有新字节就归零。`SpeedSamplerTest` 7 例。
- `DownloadService`：新增 `probeContentLength`（HEAD 取 `Content-Length`，失败再发 `Range: bytes=0-0` 从 `Content-Range` 抠总长，两者都失败返回 -1 并退回权重兜底）与 `probeSectionBytes`；`downFileNormal` / `downFileSpeedSingle` / `downFileSpeedSeg` / `downloadSegment` 全部改走 `reportFileProgress` / `finishFileProgress`；阶段标记（视频中 / 音频中）改 `setDownloadState`（只换文案不动数字）；封面 / 字幕 / 弹幕不再把字节算进任务分子（传 `sectionId = -1`）。
- `DownloadBatchStats` 总进度改按字节：`(已完成任务字节 + 各活跃任务已下字节) / (已完成任务字节 + 各活跃任务总字节)`，排队任务用已完成任务的平均大小估分母；成功任务出队前由 `DownloadProgressStore.retireSection(id, true)` 把它的总字节记进 `batchStats`，否则总进度会在任务出队的瞬间往回掉。
- UI：`DownloadAdapter` 每行读 `progressInfo.speedBps`（删掉 `lastSpeedStr` / `lastSpeedMode`）；`DownloadListActivity.updateBottomBar()` 用 `getTotalSpeedBps()`，ETA 直接用字节算（**删掉 `parseSpeedToBytes`**——原实现把「12.3 MB/s」正则解析回字节，格式一变就 ETA 消失）；`DownloadNotifier` 去掉每秒 `sampleSpeed()`。

**26.11.15 番剧缓存（番剧详情页「缓存」按钮 → 独立的全屏缓存页）**：番剧在下载链路里是**独立的第三条取流路**，不能复用投稿视频那套。

- **判据是 `epid`，不是 `download_type`**：`model/DownloadSection.java` 新增 `epid` / `seasonId` / `seasonType` 三列 + `public boolean isBangumi() { return epid > 0; }`；`toPlayerData()` 在 `isBangumi()` 时 `new PlayerData(PlayerData.TYPE_BANGUMI)` 并填三个 pgc 字段。**`download_type` 列写 `TYPE_VIDEO_PGC = "video_pgc"`（`service/download/DownloadPathSpec.kt`），但全仓只拿它当标签**——`type` 列仍是 `video_multi`，落盘路径与多 P 视频一致（**番剧名-季名**当 parent、集名当 child，见本节末尾「同名季目录」那条），所以列表 / 播放 / 清理逻辑一行不用改。
- **取流：`PlayerApi.getBangumi(data)` 只回 durl**（`fnval=1`，音视频合一 mp4 分段，没有 dash）。`DownloadService.processDownloadSection` 里在 `isAudioOnly` 之后、`qn <= 64` 判断之前插 `else if (downloadSection.isBangumi())` 分支：填 `videoUrl` / `videoUrlCandidates.ifEmpty { listOf(url_video) }` / `videoSegments.orEmpty()`，`audioUrls` 置空、`useDash = false`，于是 MULTI 分支的 else 路径（`downFileOrSegments` → `replaceTempOrFail` → 删旧 audio）原样吃下多分段 durl。**别改成走 `getVideo`/`getVideoDash`**：那两条按普通稿件 aid 取流，对 pgc 必失败。
- **失败原因要透出具体文案**：`catch (e: JSONException)` 里对 `PlayerApi.NoPlayUrlException` 取 `e.message`（含「大会员专享 / 地区限制 / 需要登录」）当 fail_reason，其余落 `text_download_fail_fetch_url`。会员集在**大会员账号**下照常可勾（默认也勾上），**非大会员**则在选集列表就锁成「大会员」（见下面 `EpisodeEntry.locked()` 那条），不再让用户勾一个注定失败的任务；真下不动的（地区限制 / 需要登录）仍把具体原因写进下载列表。
- **清晰度：复用投稿视频那套全屏列表，但改成「只挑不下载」**。`QualityChooserActivity` 新增 `EXTRA_PICK_ONLY` / `EXTRA_PICK_QN` / `EXTRA_PICK_LABEL` 与番剧入口 `EXTRA_BGM_AID/CID/EPID/SEASON_ID/SEASON_TYPE`：给了 `epid` 就走 `PlayerData(TYPE_BANGUMI)` + `qn=127` + `PlayerApi.getBangumi` 取 `qnStrList/qnValueList`（取不到时回落固定四档 `80/64/32/16`），点任意档只 `setResult(RESULT_OK, qn + label)` 并 `finish()`，**永不下载**；投稿视频那条分支保持原样。默认档取 `NetworkPlaybackQuality.defaultQn(context)`。请求档位高于片源时服务端自动降级，所以不做 playurl 探测。
- **DB 升 v6 只 ALTER 加列**（`helper/sql/DownloadSqlHelper.kt`，`epid BIGINT` / `season_id BIGINT` / `season_type INTEGER`，默认 0），新列排表尾，老记录读出来 `epid = 0` 即「不是番剧」，重试 / 删除 / 播放全部照旧。
- **入口与 UI（26.11.15 二次改版，废弃首版三连弹窗）**：`fragment_media_info.xml` 里 `btnRow` 只放「播放」「追番」两键并排，**「缓存」单独占一整行**（`layout_constraintTop_toBottomOf="@id/btnRow"`，用户 26.11.15 反馈挤一行时位置不对）；`BangumiInfoFragment.openCachePage()` 只负责把季列表（`info.seasons`，当前季不在就补一条）拍成 `LongArray` + 两个 `ArrayList<String>` 塞进 Intent，启动 `activity/video/BangumiCacheActivity`。缓存页自己渲染：**列表第 0 行**是一行「清晰度：XXX」（26.11.17 用户要求从钉在顶栏的固定横栏改成随列表滚动的一行；适配器里是 `Row.Quality` / `TYPE_QUALITY = 0`，点它 → `QualityChooserActivity` 的 pick-only 模式，另两个 viewType 顺延为 `TYPE_SEASON = 1` / `TYPE_EPISODE = 2`）、下面 `RotaryRecyclerView` 列**按季折叠的分组**（默认全折叠，季行右侧「全选本季 / 取消全选」）、展开后逐集一行（集名 + `episode.badge` 角标 + 右侧状态字），底部「已选 N 集 + 开始缓存」。**勾选状态按季各自维护、允许跨季混选**；季的剧集**懒加载**（展开或全选时才 `BangumiApi.getSeasonDetail`），进页面只预热当前季。适配器 `adapter/video/BangumiCacheAdapter.kt` 维护扁平行数组（组头行 + 展开时的集行），状态改完调 `rebuild()`。
- **三种「勾不动」的集（26.11.15 加，见 `BangumiCacheAdapter.EpisodeEntry.locked()`）**：`downloaded`（缓存目录里已有成品）/ `queued`（下载表里还挂着这集）/ `vipLocked`（这集带会员角标且账号不是大会员）。锁住的集行尾直接写状态字（已下载 / 队列中 / 大会员）、**不挂点击监听**，默认勾选与「全选本季」都跳过它们——摆一个能点的「○」等于让用户勾了必失败。
  - 「已下载」只能问磁盘：任务成功后下载表那行就被删了（见 [DownloadService](app/src/main/java/com/RobinNotBad/BiliClient/service/DownloadService.kt) 收尾），所以走 `service/download/BangumiCacheDownloadIndex.kt` 的 `isDownloaded(目录名, 集名)`，判据是「目录里有 `video.mp4` / `audio.m4a` 且没有 `.DOWNLOADING`」。**目录名必须与落盘一致**，因此父目录名统一由 `BangumiCacheSeason.seasonFolderName(番剧名, 季名)` 算、集名统一由 `BangumiCacheSeason.childNameOf(episode, 兜底文案)` 算——下载服务和缓存页共用这两个函数，谁也别自己拼。
  - 「队列中」= `BangumiCacheDownloadIndex.queuedCids()`（`DownloadRepository.getAll()` 的 cid 集合）。
  - **「已下载」可以被强制清除（26.11.17）**：详情页长按「缓存」按钮 → `BangumiInfoFragment.forceClearCache()` → `service/download/BangumiCacheClearStore.kt`（SP 键 `bangumi_cache_cleared_seasons`，JSON 数组存 seasonId；`load()` 坏数据回落空集、只收大于 0 的 id，集合清空时删键而不是留空数组）把这部番**所有季**记成「清过」；`BangumiCacheActivity.markDownloadState` 里 `entry.downloaded` 变成 `!queued && !cleared && isDownloaded(...)`，`enqueue()` 成功入队后 `BangumiCacheClearStore.restore(入队的 seasonId)` 撤销记号——**清一次只解锁一次**，否则该季会永远显示未下载、磁盘上明明有成品。**只清判定、不删磁盘文件**：覆盖靠下载服务自己的「先写 `video_new.mp4` 再 `replaceTempOrFail`」，不需要改去重逻辑（成功任务本就从 download 表删行，不存在旧记录挡住重下）。
  - 「大会员」靠 `VipApi.getVipInfo().isVip`（`BangumiCacheActivity.queryVipState()`，失败按非会员处理、不弹红字）。**顺序有讲究：onCreate 里先问会员状态、再预热当前季**，否则会先勾上会员集、拿到状态后又取消（闪烁）；展开已加载过的季时 `refreshDownloadState()` 会重新问一遍磁盘与会员状态。
- **入队入口只有一个**：`DownloadService.startDownloadBangumi(qn: Int, seasons: List<BangumiCacheSeason>)`（`service/download/BangumiCacheSeason.kt` = 番剧名 + 季名 + 季封面 + seasonId + seasonType + 勾选的集）。缓存页把勾好的集**按季分组**拼成这个列表一次交过去，服务端在同一个后台线程里按 `aid + cid` 去重（`state != "error"` 的跳过并计数）、写 `.DOWNLOADING` / `.quality` / `.video_meta.json`，最后只出一条汇总提示并 `start(-1)`。**别改成逐集调一次**：勾十集就会弹十条「已在下载队列」。
- **同名季目录必须带番剧名（26.11.18 修）**：父目录原来**只用季名**——B 站给的 `season_title` 是「TV」「第二季」这类通用词，于是《孤独摇滚！》和《魔女之旅》的「TV」季落进同一个目录，两件事一起发生：①缓存页的「已下载」只看磁盘，A 番的缓存让 B 番的同一集显示「已下载」（其实那份文件是 A 的）；②长按缓存按钮清掉状态后重新下 B 番，成品直接覆盖 A 番同名的 `video.mp4`。改法：`BangumiCacheSeason.seasonFolderName(番剧名, 季名)` 拼成「番剧名 - 季名」（季名等于番剧名时只留番剧名，避免「孤独摇滚！ - 孤独摇滚！」；季名或番剧名为空时退化成单边），`startDownloadBangumi` 用它写 title 列与建目录、`BangumiCacheActivity.markDownloadState` 用它算「已下载」，两处共用同一个函数。**旧目录（叫「TV」那种）不做兼容读取也不迁移**（用户 26.11.18 拍板）：它们里的集在缓存页一律显示「没下过」，重下会落到新目录、不再覆盖；旧文件仍留在磁盘上，在本地视频列表里还以「TV」的名字出现。

**26.12.05 多P投稿的缓存页照这套版式重做（`MultiPageCacheActivity`）**：投稿多P 的「缓存」入口原来弹一张分P 列表，现在改成与番剧缓存页同款的独立页——直接复用 `activity_bangumi_cache.xml` / `cell_bangumi_cache_episode.xml` / `cell_bangumi_cache_season.xml` / `item_bangumi_cache_quality.xml`，Adapter 另写一份 `adapter/video/MultiPageCacheAdapter.kt`（三种行 `TYPE_QUALITY = 0` / `TYPE_SELECT_ALL = 1` / `TYPE_PAGE = 2`，`HEAD_ROWS = 2`；**没有季分组**，多P 没有这一层）。要点：

- **入口在 `fragment` 侧**：`VideoInfoFragment.downloadClick()` 里 `videoInfo.pagenames.size > 1` 时不再起 `MultiPageActivity` 的 `download=1` 模式，改为 `Intent(..., MultiPageCacheActivity::class.java).putExtra(EXTRA_VIDEO, info)`，把整份 `VideoInfo` 传过去（`pagenames` / `cids` 都在 Parcelable 里，进页面不再拉一次详情）；单P 仍走 `QualityChooserActivity`。注意 **`model/VideoInfo.java` 同时 implements Parcelable 与 Serializable**，Kotlin 里直接 `putExtra(KEY, videoInfo)` 会报 `Overload resolution ambiguity`，要先赋给一个 `VideoInfo` 类型的局部变量再传（本轮真踩到）。
- **清晰度「只挑不下载」这条分支原来只服务番剧**：`QualityChooserActivity` 里判据是 `bgmEpid > 0 || pickOnly`，任何 `pickOnly` 调用都会走番剧那条固定四档兜底（`getString(R.string.cache_quality_1080p/720p/480p/360p)` + `intArrayOf(80, 64, 32, 16)`）。26.12.05 新增 `EXTRA_PICK_SUBMISSION`，判据改成 `bgmEpid > 0 || (pickOnly && !pickSubmission)`，投稿视频的 pick-only 才走 `PlayerApi.getVideo` 取真档位；点任意档只 `setResult(RESULT_OK, EXTRA_PICK_QN + EXTRA_PICK_LABEL)` 并 `finish()`，永不下载。
- **状态锁定与番剧同一套判据**：`BangumiCacheDownloadIndex.isDownloaded(标题, 分P名)` 判「已下载」、`queuedCids()` 判「队列中」；分P 目录名统一走 `service/download/MultiPageCacheEntry.childNameOf(分P名, 序号, 兜底格式)`——**入队与判已下载必须共用同一个函数**，否则「已下载」永远不亮。锁定状态在 `MultiPageCacheActivity.loadLockStates()` 里于 `CenterThreadPool.run` 中查、回主线程 `setLockLabels()`；查询异常时全按可勾处理，不挡用户。
- **跨稿件多选**。卡片菜单由页面显式开启，`InlineVideoSelection` 在原 RecyclerView 上使用 `DragSelectTouch` 和卡片选中样式，底栏把所选投稿交给 `VideoBatchDialog` 选择操作并确认，`VideoBatch` 串行执行。批量下载复用 `DownloadEnqueueWork.enqueueSingleNow`，数据库 v8 的 `batch_owner` 为 NULL 时沿用历史行为，为 0 时表示游客。服务在取流前后核对账号，并核对实际档位。
- **批量入队 `DownloadService.startDownloadMultiPage(aid, title, cover, qn, pages, pageNames)`**：先 `PageOrderStore.remember(title, pageNames)`（多P 目录排序的唯一来源，与 `PlayerApi.startDownloading` 的写法一致），再逐页按 `aid + cid` 去重（`state != "error"` 跳过计数，`"error"` 的删行重排），`type = video_multi`、`download_type = "video"`、`audio_url` 留空（`processDownloadSection` 会按 `qn <= 64` / `> 64` 自己取流），最后一条汇总提示 + `if (added > 0) start(-1)`。**不要逐页调 `startDownload`**：那样每页弹一条「已在下载队列」。
- **勾选逻辑是纯函数**：`util/MultiPageCacheSelection.kt`（`selectableCount` / `selectedCount` / `allSelected` / `applySelectAll` / `toggle` / `selectedIndices`，锁住的页不参与计数、全部 `minOf` 防越界），页面只负责渲染与调入队。
  - **清晰度列表末尾的「仅音频」原来在这一页点不动（26.12.05 修）**：它在 `QualityChooserActivity` 里走的是一个独立分支（判据 `isAudioOnlyOption && position == qns!!.size + forcedPositions.size`），分支开头就是 `if (pickOnly) return@OnItemClickListener`——那本来是给番剧页守的，而多P 缓存页传的正是 `EXTRA_PICK_ONLY`，于是点它静默返回、什么都不发生。现在改成 `if (pickOnly && !pickSubmission) return`：番剧页（只传 `pickOnly`）行为不变，多P 缓存页（`EXTRA_PICK_ONLY` + `EXTRA_PICK_SUBMISSION` 都传）走新增的 `finishWithAudioOnly(qn)`，回 `EXTRA_PICK_AUDIO_ONLY = true` 加标签文案。**光有 qn 分不清两种选择**（选了某档画质 vs 选了仅音频），所以那个布尔 extra 是必须的；但 qn **也要带上**，值是清晰度列表首档：单 P 仅音频入队走的就是 `qns!![0]`，而下载侧 `PlayerApi.getVideoDash(data)` 会把这个 qn 拼进 playurl——传 0 等于发 `qn=0` 的请求，`MultiPageCacheActivity` 也会把它当「没选」丢掉。
  - **`audioOnly` 一路传到落盘**：`DownloadService.startDownloadMultiPage(..., audioOnly: Boolean = false)` 按它把下载表 `download_type` 与分P 目录的 `.quality` 都写成 `audio_only`（口径收在 `service/download/MultiPageCacheQuality.kt`，所以上面批量入队那条写的 `download_type = "video"` 只对视频批成立），下载时由 `processDownloadSection` 的 `isAudioOnly` 分支自己取音频流，批量入队不必逐页预取地址。`LocalCacheScanner` 认纯音频靠的就是 `.quality` 里那个 `audio_only`，两处必须同口径，写错任一处都会变成「下完了仍显示成视频」。

### 7.28 顶部工具条滚动自动收回（26.10.05 批次 8 新增）

- **能力在基类 `activity/base/RefreshListActivity.kt`，默认关闭**：子类调 `setupAutoHideBars(vararg bars: View?)` 才生效（不调 = 零影响，所以对其它几十个列表页安全）。`activity_simple_refresh.xml` 里的 `filterBar`/`sortBar`/`manageBar`/`groupBar` 是 `SwipeRefreshLayout` **之上的兄弟节点**，不在 RecyclerView 内，**不会随列表滚走**，只能手动改 `layoutParams.height` 做收放。**没做成 adapter 头部项**：那会重映射所有业务 adapter 的 `viewType`/`adapterPosition`（同 §7.23 的理由）。
- **判据抽成纯函数 `util/view/ScrollRetractDecider.kt`**：`action(accumulated: Int, collapsed: Boolean, canScrollUp: Boolean): Int` 返回 `NONE`/`COLLAPSE`/`EXPAND`（`THRESHOLD = 12`）。View 层在 JVM 单测里是 Android 桩，断言写了也是假的（见 §36.7 第 1 条），所以判据必须与 Android 解耦才有真单测。
- **展开只有「回到顶部」一条路（26.10.05 第三批真机反馈后收紧，见 `docs/archive/review/fix-progress-history.md` §三十九）**：`EXPAND` 只可能在 `!canScrollUp && accumulated <= 0` 时返回，列表**中间**向上滚一律 `NONE`。原因是**动画的高度变化会顶动列表内容**——条是列表的兄弟节点、位于列表上方，高度一变可见区域跟着变、内容整体位移；用户正按住屏幕拖动时手指底下的条目被推走，表现为「条和滑动手势打架」。收回则随时可以（内容朝手指方向让位，方向一致不冲突）。**旧口径「向上累计滚过阈值就展开」是错的，不要改回去。**
- **两条反直觉但必须保留的设计**：①**已收回时继续向下滚仍返回 `COLLAPSE`**，作用是让调用方清零累加值——若返回 `NONE`，累加值会一直涨，用户往上滚时先要抵消历史正值，表现为「条收起来以后怎么滚都不回来」；②**`collapsed && !canScrollUp && accumulated <= 0` 强制 `EXPAND`**——已在顶部还收着就必须展开，因为列表到顶后不会再产生负 `dy`，否则永远展不开。
- **`naturalBarHeight` 必须缓存**：条是 `wrap_content`，收回时高度被压成 0，0 高度量不出「原本多高」，否则**收得回去、展不回来**。
- **`animateBars` 的三个易错点**：①收回只处理 `visibility == VISIBLE && naturalBarHeight > 0` 的条——**不可见的条不能收**，否则会被记进 `collapsedBars`，展开时把本该 `GONE` 的条点亮；②`barsAnimator?.cancel()` 后**必须立刻置 `null`**（`cancel()` 会同步回调旧动画的 `onAnimationEnd`，那时若还指着旧动画就会把 height 复位成 `WRAP_CONTENT`），并在 `onAnimationEnd` 里用 `if (barsAnimator !== animation) return` 挡下被取消的动画；③**多条共用一个 `ValueAnimator`**（高度按同一条 0..1 进度算），每条各起一个动画会因启动微差错位。
- **接线点**：`activity/user/WatchLaterActivity.kt` 接 `filterBar`（并在 `reloadForFilter()` 里先 `expandAutoHideBars()`，否则点了「未看完」条还是收着的）；`activity/user/favorite/FavoriteVideoListActivity.kt` 接 `sortBar`（并在 `switchSort()` 里 `expandAutoHideBars()`）。（同批次的长按操作面板见 `util/LongPressPrefs.kt` 与 `docs/archive/review/fix-progress-history.md` §37.1。）

### 7.29 okhttp 的 `Response` 到底要不要 `close()`（结论更正，26.10.10 回迁）

**旧结论「所有 API 从不 `close()` `Response`，连接与 fd 被占用」是错的**，别再照着它去「补 close」：
`okhttp3.ResponseBody.string()` / `bytes()` 内部就是 `source().use { … }`（字节码调 `CloseableKt.closeFinally`），**body 读完即把连接归还连接池**。
真正会泄漏的只有「拿到 `Response` 却没把 body 读到底就丢弃」的路径（26.09 那轮共 10 处，已全部修掉）。
原报告点名的 `api/UserInfoApi.java:323` / `:368`、`api/ReplyApi.java:254` 都走 `bytes()` 读完，**不是泄漏**。
判据只有一条：**body 读完了没**——读完了就不用管，没读完才必须自己 `close()`。

### 7.30 `IjkPlayerBridge.release()` 不是终结路径：cancel 之后必须立刻重建 scope

`release()` 会被 `activity/video/ShortVideoPlayerActivity.kt:243`（`onViewRecycled`）调用，**同一个 holder 之后还会 `initPlayer()` → `createPlayer()` 复用**。
只 cancel 顶层 `job` 会让 `startProgressTracking()` 后续 launch 进**已取消的 scope**，表现为**进度条从此静默不动**（不崩、只是不动）；正确做法是 `scope.cancel()` 之后**立即重建** scope（现有实现见 `player/IjkPlayerBridge.kt:41-44` 与 `release()` 末尾）。
⚠️ 这和 `AGENTS.md` 记的 `VideoPlayerCore.release()` 一次性 `released` 标志（复用会泄漏 native 播放器）**是两条不同的坑**，不要合并理解。

### 7.31 重定向的 fail-closed 白名单：第二条凭证外流通道

`NetWorkUtil.isBilibiliHost(host)`（`util/NetWorkUtil.java:179`，配套白名单 `BILIBILI_AKAMAI_MIRROR_HOSTS` `:169`）对手动跟跳做**精确主机校验**（fail-closed，白名单外的 host 一律不跟），并用手动跟跳请求的 `request.tag` **累计跳数**封死「白名单内互相跳转」的无限重定向环（拦截器 `:111-127`，每次跟跳前先 `response.close()`）。
改重定向 / 跟跳相关代码前必读——这是 6.4 之外**另一条凭证外流通道**的封堵，别当成「多此一举的 host 判断」删掉。

### 7.32 `PlayerActivity.onStop` 不停播是 F1 的「有意设计」，别再说成 bug

后台播放（F1）故意不在 `onStop` 停播（见 `activity/video/PlayerActivity.kt:1679-1684`）。26.09 审计曾把它记为「后台耗电缺陷」，复查已撤回该结论。
另外 F1 **当前没有 wakelock**（`WAKE_LOCK` 未声明、也没调 `setWakeMode`），熄屏表现属**待真机确认项**，不是「漏加了」。

### 7.33 `api_retry_max_times` 目前只有读、没有设置项

`util/NetWorkUtil.java:237` / `:300` 会读 `api_retry_max_times` 与 `api_retry_interval_seconds`，但**设置页没有任何写入方**——用户在设置里调不了这两个值。
别把它当成「已可配置」而重复实现；真要开放，得同时改 `util/SettingsKeys.kt` + 设置页 `SettingSection` + `activity/settings/SettingsIndex.kt` 三处。

### 7.34 收藏夹上限与「默认收藏夹」的识别规则

约定值（`api/FavoriteApi.java` 的 `MAX_COUNT_DEFAULT_FOLDER` / `MAX_COUNT_CUSTOM_FOLDER`）：**默认收藏夹 50000、用户自建 1000**；
**默认收藏夹用 `attr & 2 == 0` 识别**（`api/FavoriteApi.isDefaultFolder(int)`）：v3 系的 `created/list` 与 `list-all` 都给 `attr`（bit0=1 私密、bit1=0 才是默认），比「`index == 0`」可靠——`index` 判据只对已废弃的 `getBoxList` 成立。线上自建收藏夹常见值是 `attr=22`（bit1 已置位）。

26.10.23 接口迁移后，上限**不再有任何服务端字段**可读：`x/v3/fav/folder/created/list`（我的收藏夹列表 / 移动目标列表）与 `x/v3/fav/folder/created/list-all`（加收藏时的选择框）**都不返回 `max_count`**，统一用 `FavoriteApi.maxCountOf(isDefault)` 本地算。

历史坑（26.10.16，已随老接口移除而消失）：老 `space.bilibili.com/ajax/fav/getBoxList` 对自建收藏夹恒返回 `max_count = 999`（实际上限 1000），「我的收藏夹」页因此把 1000 条的自建夹显示成 `1000/999`；当时用 `resolveMaxCount()` 过滤 999。现在 `getBoxList` 与 `resolveMaxCount()` 都已删除，别再按"服务端会给上限"写代码。

### 7.35 B 站 `playurl` 与签到类接口的接入常识（26.10.10 回迁）

取流（`playurl`）：

- `fnval` 是**按位或**叠加的格式位（16 / 64 / 256 / 512 / 1024 / 2048 / 4048），`4048` = 全开。
- 流 URL 的防盗链校验要求 **`Referer` 为 `.bilibili.com` 域且 UA 非空**，否则 **`403 Forbidden`**；`platform=html5` 可跳过防盗链。
- 缺 WBI 签名（`w_rid` / `wts`）时接口返回 **`-403`**（与 6.2 的签名实现配套看）。
- 流 URL **有效期约 120 分钟**，过期必须重新取流，**不可缓存进离线队列复用**。
- JSON 里 URL 中的 `&` 被转义成 **`\u0026`**，解析时必须还原。
- **选流优先级**（`model/DashData.java`）：音频优先普通 AAC（`mp4a.*`），杜比 / 无损仅作兜底（`:114-143`）；视频按 **H.264 > H.265 > AV1**（`:74-112`）。**下载侧有合并层**：`util/MediaMerger.kt` 在 DASH 双文件下载完成后把它们 remux 成一个 `video.mp4`（26.10.25，见 §7.54）；播放侧的外部音轨路径仍保留，老缓存双文件照旧能播。

验接口的廉价判据：无 Cookie 调这些接口，**返回 `-101` 即说明接口存在**（`-101` = 未登录，不是「接口没了」）。
已实测地址：直播签到 `POST https://api.bilibili.com/xlive/web-ucenter/v1/sign/DoSign`（配套 `WebGetSignInfo`）、粉丝勋章佩戴 `/xlive/web-room/v1/fansMedal/wear`、漫画打卡 `/twirp/activity.v1.Activity/ClockIn`。
**一处实现分叉**：大会员签到最终**没有走**规划里的 `/pgc/activity/score/task/sign`，而是走 `VipApi.addExperience()`（`POST https://api.bilibili.com/x/vip/experience/add`）。未实现的签到/漫画类功能清单见 `docs/superpowers/plans/2026-08-27-new-features-roadmap.md`。

### 7.36 蓝牙 A/V 同步：未排期，且与前两套偏移机制互不合并

全工程**零实现**（`audioDelay` / `syncOffset` 无命中，清单里**一个蓝牙权限都没有**）。将来若要做，两条硬约束：

1. 接入点是 `PlayerActivity.progressChange()`，**只偏移「显示时间基」，绝不动 `ijkPlayer.currentPosition`**；
2. **语义与既有 `player_subtitle_delta`（字幕校准）不同，不要合并成一个偏移**，也**绝不能套进 DASH 外部音轨的 800 ms 强对齐判断**。

推荐底座是方案 A（`SettingsKeys.PLAYER_AV_SYNC_OFFSET` 手动微调）；方案 B 自动套偏移需要 `BLUETOOTH_CONNECT` 权限。方案 A–D 的完整对比见 `docs/archive/bluetooth-av-sync-report.md`。

### 7.37 共存版：product flavor 拆分（26.10.11 新增）

同一份代码出两个包：**普通版** `standard` 与**共存版** `coexist`，两包可同时安装。`app/build.gradle` 里加了 `flavorDimensions += 'channel'` 与两个 flavor；共存版靠 `applicationIdSuffix ".coexist"` 换包名，两个 flavor 各有一个编译期常量 `BuildConfig.COEXIST`（用来区分更新检查该认哪种附件名）。

改这块必须记住四条：

1. **单测任务名带 flavor**：`testDebugUnitTest` **已不存在**，要写 `testStandardDebugUnitTest` / `testCoexistDebugUnitTest`（CI 与 `AGENTS.md` 已同步改）。产物也按 flavor 分目录：`app/build/outputs/apk/<flavor>/<buildType>/app-<flavor>-<abi>-<buildType>.apk`。
2. **发布附件名不能变**：老客户端的更新检查按**精确文件名**匹配 `app-<abi>-release.apk`（`util/UpdateRelease.kt`），所以 `build-release.yml` 加了「整理发行 APK」一步，把 `app-standard-<abi>-release.apk` 改名回历史名再进 Release；共存版是 `app-coexist-<abi>-release.apk`，由 `UpdateRelease.apkNamePrefix(BuildConfig.COEXIST)` 选中。**共存版拿不到自己的附件时不会退化成装错包**：`UpdateReleaseTest` 锁了「只有普通版附件时返回 null」，真取错了 `util/ApkVerifier.kt` 也会因包名不符拒装。
3. **唯一硬编码包名已消除**：FileProvider 的 `android:authorities` 改成 `${applicationId}.FileProvider`（代码侧本来就是 `packageName + ".FileProvider"`，`DownloadActivity` / `PlayerApi` / `UpdateManager` 三处）。漏改会让下载安装与分享在共存版上崩。
4. **名称两版一致，只靠图标区分**（用户 26.10.11 明确要求）：应用名与桌面名都取 `@string/app_name`（「RE:哔哩终端」），**清单里 `SplashActivity` 的 label 必须继续指向 `@string/app_name`**——桌面图标下显示的是**启动 Activity 的 label**，之前那里写的是字面量「哔哩终端」，所以就算 `app_name` 是对的、桌面名字也是另一个值。共存版不再覆盖任何字符串，只覆盖图标：`app/src/coexist/res/mipmap-nodpi/icon.png`（上游原图标）压过 main 的 `icon.webp`。**别再给共存版加「共存版」后缀的名字**——那是中途做过、已被用户否掉的方案。

数据天然隔离：登录态 / 设置 / 缓存 / `/Android/media/<包名>/` 都分开，**共存版需要重新登录**。外链（http / https / bilibili scheme）两个包都会响应，系统弹选择框——这是明确接受的取舍，别去「优化」掉。

### 7.38 番剧详情页与番剧进度线（26.10.11 新增）

对齐 `cyq114514/Re-BiliTerminal` 后补的四块（**A 详情页 UI + B 进详情页自动定位上次观看 + C 进度线 + D 历史卡片续播**；E 实验室诊断页**明确不做**）。B 项 26.10.11 时决定不做，26.12.11 按控制台反馈 #516 补上了，做法见下面那条。远端那个 `activity/video/BangumiActivity.java`（番剧主页：新番/追番/索引）在全部 tag 里都不在 manifest / `MenuActivity`，是死代码，**别照抄**。

- **详情页选集两套 adapter，别合并**：番剧详情页用 `adapter/video/EpisodeCardAdapter.kt`（两行卡片：集号 + `episode_playing` 声波 + 会员/限免角标 + 长标题），直播页的清晰度/线路仍在用 `adapter/video/MediaEpisodeAdapter.kt`（单行 MaterialButton）——语义不同，改一个不要顺手"统一"。季 tab 用 `adapter/video/SeasonTabAdapter.kt` + `res/layout/cell_season_tab.xml`（选中加粗上 `ColorScheme.getPrimary`）。
- **`sections` 是运行期状态，不再直读 `bangumi.info.sectionList`**：`BangumiInfoFragment` 用 `sections`/`currentSeasonId`/`currentSeasonType` 三个字段当"当前展示的季"，切季时整体替换（`seasonCache` 缓存已加载的季，`seasonSelection` 记每季上次看的位置）。**只有一季时不显示季 tab 行**；当前季不在 `info.seasons` 里（剧场版等）时在首位补一个"正片" tab。播放必须用 `episode.toPlayerData(currentSeasonId, currentSeasonType)`——用 `info.season_id` 会把第二季的心跳记到主季上。
- **`getSeasonDetail` 只发 `pgc/view/web/season`**；季级观看进度另走 `pgc/view/web/season/user/status`（`BangumiApi.getUserStatus`，与追番按钮共用同一趟，见下一条）。追番按钮的缓存键 **必须是 season_id**（`BangumiApi.FOLLOW_KEY_PREFIX`），远端追番列表页拿 media_id 写同一前缀，是它自己的 bug。
- **进详情页要不要自动定位某一集**：**可选私有功能，实现不在开源仓**。公开侧只有 `util/OptionalFeatures.kt` 的门面（`lastWatchedShouldApply` / `lastWatchedEpid` / `lastWatchedIndex` / `lastWatchedLabel` / `lastWatchedSuffix` / `findLastWatchedEpid` / `announceLastWatchedLocated`）与 `BangumiInfoFragment` 的条件挂点：没有私有实现时 `shouldApply` 恒 false，不定位、状态行不追加，行为与从前一致。
- **进度上报的番剧专属口径**（`activity/player/PlayerActivity.kt` + `api/HistoryApi.java` + `api/PlayerApi.java`）：
  - 心跳间隔按类型分：`progressReportIntervalMs` 是 `get() = if (epid != 0L) 5000L else 15000L`；**投稿视频仍是 15 秒**。
  - `onCompletion` 立刻上报 `HistoryApi.PROGRESS_FINISHED = -1`（服务端约定的"已看完"），且退出路径的补报**必须继续报 -1**——改报当前位置会把服务端的"已看完"覆盖成"看到最后几秒"。`reportHistoryPgc` 的守卫是 `progress == 0`（**不是 `<= 0`**，否则 -1 被吃掉）。
  - `PlayerApi.getLastPlayProgress` 只在 **`last_play_cid == 请求 cid`** 时才采用 `last_play_time`；取不到该字段（0）也按"不属于这一集"处理，由观看记录兜底。这是"看着这一集点开另一集却从上一集位置起播"的闸门。观看记录兜底走 `HistoryApi.findProgressMsByAid(aid, epid)`，解析抽成纯函数 `parseHistoryProgressMs`（有单测）。
- **进投稿视频详情页要"登记"一条观看记录，判据是"这一P是不是本次打开的分P"，不是"有没有进度"**（`activity/video/info/VideoInfoFragment.kt` 的纯函数 `shouldReportHistoryOnEnter(cidHistory, cid)`，有单测）：
  - 详情页本身就是一次"打开观看"。`PlayerApi.getVideo` 之后**无条件不报**会让从没看过的视频永远进不了观看记录（用户 26.10.15 实测：点进详情页历史里什么都不多，只有真的播放了才出现一条——播放器那侧 `PlayerActivity` 自己会上报，所以这个缺口只有详情页这一处）。
  - 但也不能无条件报（26.10.02 的 `if (progress > 0)` 就是拿"有没有进度"当判据，把新视频的登记一起挡掉了）。`progress == 0` 有两种相反语义：`cidHistory == cid` 是"服务端对这个稿件**没有记录**"（getVideo 把 `last_play_cid == 0` 归一化成 `cidHistory = cid`、`progress = 0`），报 0 只是登记、无进度可覆盖；`cidHistory != cid` 则是"进度属于**别的分P**"（多P视频：上次看第 3P，详情页预取第 1P），报 0 会把第 3P 的续播抹成 0。
  - 所以判据收敛成一条 `cid != 0 && cidHistory == cid`：上报的 cid 用 `data.cid`（详情页打开的那一P），不用 `cidHistory`。
- **历史卡片续播**：`adapter/video/VideoCardHolder.kt` 的 `media_bangumi` 分支在 `card.epid > 0` 时先 `BangumiApi.getEpisodeFromEpid`，成功就直接进 `JumpToPlayerActivity`（`card.progress` 是**秒**，要 ×1000 成 `PlayerData.progress` 的**毫秒 Int**），失败才退回详情页并提示。26.12.11 起（反馈 #516）这条来路起播时还会带 `open_bangumi_detail` / `bangumi_media_id`，退出播放流程后落到该番详情页（`JumpToPlayerActivity.openBangumiDetailAfterPlay` + 纯判据 `BangumiExitJump.shouldOpenDetail`）；**在「选择播放器」页直接返回、外部播放器没回结果时也会跳**（用户 26.12.11 拍板保持现状）。

### 7.39 中央加载遮罩（`activity_simple_viewpager.xml` 的 `loading`）的收起时机（26.10.13）

`res/layout/activity_simple_viewpager.xml` 里的 `loading` 是 **ViewPager 的兄弟节点**（不是页内元素），默认可见、盖在最上层，所以它一旦没收起，**当前页已经加载完的内容会被挡住、触摸也被吃掉**。收起统一走宿主的 `crossFade(...)`。

- **`AnimationUtils.crossFade` 两个重载的参数名有误导**：`crossFade(A, B)`（2 参）内部转调 3 参 `crossFade(toHide, toShow, duration)`，所以 `crossFade(A, B)` 的语义是 **hide A / show B**（先传要隐藏的）。宿主里的 `crossFade(loading, fragmentView)` 即"收起遮罩、亮出页内容"。
- **收起时机只能绑「本页内容装配完成」，绝不能绑任何慢请求**。`VideoInfoFragment.initView()` 曾把 `onFinishLoad()` 放在后台**取流预取**（`PlayerApi.getVideo`）之后 —— 取流是弱网下最慢的一步，而 `viewPager.offscreenPageLimit = fragmentList.size` 会把评论页**一并建好**（评论请求比取流快得多），于是出现"评论已出、加载图还盖在上面且挡触摸"，且带 `seekReply` 时 `currentItem = 1` 直接落在评论页，必然撞上。26.10.13 改为在 `initView()` 末尾收起；预取只填 `playerData`，未就绪时 `playClick`/`startDownloadFlow` 已有"视频信息还在加载中"兜底。
- **每一条提前 `return` 的分支都要自己收尾**。`BangumiInfoFragment.initView()` 的"敬请期待"分支（没有可用季/集）原本直接 return 且没调 `onFinishLoad()` → 遮罩**永不收起**，用户永远停在加载图上。26.10.13 已补。
- 走这个布局的宿主共三个：`VideoInfoActivity`（视频详情与番剧详情共用）、`OpusInfoActivity`、`DynamicInfoActivity`（后两者在 `adapter` 设好后就地收起，无此问题）。`LiveInfoActivity` 是另一套布局，且在数据到达**前**就收起，口径不同。
- 新增宿主 / 新增提前返回分支时，按本条自检：**遮罩是否在所有路径上都会被收起**。

### 7.40 Debug 包的自动化测试基建（26.10.14 新增）

**完整用法见 `docs/review/agent-test-guide.md`**，这里只记改代码时必须知道的取舍。

这一批解决的是「能编译、能跑单测，但没法自动验证真机行为」——`docs/archive/review/device-test-plan.md` 里 88 条用例一条未执行，根因就是 debug 包没给自动化留入口。四个新增物：

- **`debug/DebugBridge`（`app/src/debug/java/...`）**：exported 的 `BroadcastReceiver`，用 `am broadcast -n <包名>/.debug.DebugBridge` 驱动，命令 `ping`/`agent`/`get`/`set`/`remove`/`dump`/`start`/`activities`/`http`/`log`/`logs`/`logclear`/`trail`/`logring`/`top`/`view`。**类与清单都在 debug 源集**，release 编译时该类根本不存在（不需要 R8 规则）。
  - **`start` 是它最有价值的命令**：全应用除 `SplashActivity`/`GetIntentActivity` 外都是 `exported="false"`，adb（uid 2000、非 root）拉不起来；而**进程内 `startActivity` 不受 exported 限制**，等于把全部页面开放给 agent。但受 Android 10+ 后台启动限制，应用不可见时会被静默丢弃——需 `adb shell appops set <包名> SYSTEM_ALERT_WINDOW allow`（悬浮窗权限是该限制的豁免条件之一），`start` 的结果里会提示当前是否已授权。
  - **`view` 是读控件树的快通道**（26.11.19 新增，`viewDump()`）：不走 uiautomator 的跨进程无障碍查询，直接在**主线程**遍历当前 Activity 的 `decorView`，一条 0.12–0.2 s，比 `uiautomator dump` 的 2.5 s 快 15 倍以上。三条边界：①**必须 post 到主线程**（`ViewGroup` 的子 View 列表不是线程安全的），用 `onMainThread(3000)` 等回；②**Compose / WebView / 纯自绘读不到**（没有子 View），这种界面回落 uiautomator；③**应用退到后台仍读得到上一次的窗口**，所以输出带 `fg`（`root.hasWindowFocus()`），别把 `fg=false` 的树当成「当前页面」。中心点落在屏幕外的节点带 `off`，驱动脚本据此拒绝盲点。细节见 `docs/review/agent-test-guide.md` `4.10.7。
  - **`goAsync()` + `setResultData`**：`onReceive` 在主线程，`http` 命令要发网络请求，直接做会 ANR。`goAsync()` 把广播生命周期延到 `finish()`，真正的活在 `CenterThreadPool` 上跑。**结果同时写 `logs/bridge-last.txt`**——个别 ROM 的 `am` 不转发 receiver 结果，文件是兜底。
- **`BiliTerminal.AGENT_TEST_MODE` + `applyLogSwitches()`**：Agent 测试模式总开关（`SettingsKeys.DEV_AGENT_MODE`）。**它是日志级别、落盘、HTTP 追踪、UETool 跳过四件事的唯一落地处**——改这些开关一律调 `applyLogSwitches()`，别在别处直接改 `Logu.*`。`agentMode = debugBuild && 开关`，`debugBuild` 是编译期常量，release 下 R8 把整段折叠，行为与改动前一致。
  - **改完即生效**是硬要求：原实现里日志开关只在 `Application.onCreate` 读一次，改完要重启——自动化流程里「重启」= 上下文丢失 + 一轮额外等待。所以 `SettingGroupActivity.buildDevGroup()` 的每个开关都带回调。
- **`Logu`**：新增**异步落盘**（业务线程 O(1) 入队，`rebili-log-writer` 守护线程写，队列 4096 满则丢弃并计数）与单文件 2MB 上限（超限砍前半留后半）。落盘位置 `getExternalFilesDir("logs")`，回退内部 `files/logs`。文件行格式 `MM-dd HH:mm:ss.SSS 级别 调用者 | 内容`。
  - **logcat 的 tag 一律不动，仍是 `类名>方法名`**（26.10.14 一度改成统一常量 `ReBili`，已回退）。理由：这个 tag 是**既有诊断契约**——`docs/archive/review/device-test-plan.md` D3-11~D3-14 写死了 `adb logcat -s "PlayerActivity>onPrepared"` / `"PlayerActivity>getExtras"` / `"PlayerActivity>checkStall"`，`api/NoteApi.java` 的 `adb logcat -s BiliNote` 是同一思路，全工程 269 处 `Logu.*` 调用点都吃它。**改 tag 等于一次性作废这批排障指令。**
  - 「一次抓全」用**按进程过滤**而不是改 tag：`adb logcat --pid=$(adb shell pidof -s <包名>)`；真要事后取证就读落盘日志（调试桥 `log` 命令）。
  - **别改成同步写**：`Logu.d` 会被 UI 线程调用，同步写文件等于把卡顿直接带给用户。落盘队列里放的是**任务**而非「文件名+内容」，这样写行 / flush / 清空三种操作全在同一条线程上串行，`BufferedWriter` 不会被跨线程碰。
  - 工程里还有 38 个文件、110 处直接调 `android.util.Log`（tag 五花八门，`"debug"` 占 51 处），**不受 `Logu` 开关控制、也不落盘**，属尚未收口的历史遗留。
- **`SplashActivity.ensureUEToolOverlayPermission()`**：Agent 模式下**整体跳过**。原来未授权时会 `return` 掉启动主流程并跳到系统设置页（agent 看到的就是"应用起不来"），授权后悬浮窗还会盖住界面吞掉点击——对人工是便利，对自动化是灾难。

安全边界（三条，缺一不可）：**只进 debug 源集**（发布包不含）、**挂 `android:permission="android.permission.DUMP"`**（DUMP 是签名级权限，普通第三方应用拿不到，adb shell 持有，本应用天然放行）、**token 校验**（防误投递，不是安全边界——token 写在 APK 里可被反编译读出）。**别为了"方便"把 DUMP 权限摘掉**：那等于让同设备上任何应用都能 dump 登录态。

---

### 7.41 两条「设备能力缺失」型崩溃：WebView 与系统设置页（26.10.14）

手表 ROM 与手机 ROM 的差别不只在屏幕大小，**还在于它可能根本没有某些系统组件**。这两条都是线上实测崩出来的，共同点是「本来可以优雅降级，却把整个应用带崩」。

**① 不要在任何布局里写死 `<WebView>`。**
`WebViewFactory.getProvider()` 在**进程 uid 为 root(0) / system(1000)**（或应用声明了 `android.uid.system` 的 `sharedUserId`）时会直接抛 `UnsupportedOperationException("For security reasons, WebView is not allowed in privileged processes")`——框架层从 5.1 起就禁止特权进程创建 WebView。本工程全仓库无 `sharedUserId` 声明，所以命中的是「那台手表把应用跑在了特权进程里」。
**后果**：布局 inflate 阶段就抛 `InflateException`，异常冒到 `ActivityThread` 直接崩应用。
**正确姿势**（见 `activity/settings/login/CaptchaWebViewActivity.kt`）：布局只放 `FrameLayout` 容器，WebView 运行期创建，创建前先探一次（建一个再 `destroy()`，捕获 `Throwable`），失败就提示 + `finish`，别让它成为致命路径。
**注意 `CookieManager.getInstance()` 同样会触发 provider 创建**，所以它必须放在「确认 WebView 可用」之后。
另：`WebView` 目前全工程**只有 `activity_captcha_webview.xml` 一处**（已改成容器），新增任何 WebView 页面都按上面的姿势来。

**③ Android 8.0+ 还要接住「渲染进程终止」（反馈 #522，27.01.02）**：API 26 起 WebView 默认把页面放在独立渲染进程里；渲染进程崩溃或被系统 LMK 回收时，`WebViewClient.onRenderProcessGone` 若没被重写并返回 true，应用会被系统停止（无 Java 堆栈、无崩溃报告，用户看到「应用已停止运行」）。公开侧新增三件套：`util/WebViewRenderGuard.kt`（记 W 级日志 + 诊断计数 + 安全销毁失效实例）、`util/WebViewCompatPolicy.kt`（纯逻辑风险判定：无 WebView 包 / API<26 / Chrome 主版本 <83 / 32 位且系统 ≤8.1 / **低内存（反馈 #1010 起，不再绑定 32 位）** / 堆预算低于 128MB）、`util/WebViewDeviceProfile.kt`（采集设备画像含 `memoryClass`，全程吞异常）；`CaptchaWebViewActivity` / `BrowserLoginActivity` 已接入，新增任何内置 WebView 页面都必须补这条回调。判定为「高风险设备」的（`WebViewCompatPolicy.shouldPreferExternalBrowser`），内置玩具页（私有侧）经 `OptionalFeatures.toyEmbeddedWebViewAllowed` 直接退回系统浏览器；放行与拦截两条路都记 `toy` 日志画像，无日志反馈也能复盘判定依据。注意这条只治「渲染进程死亡」，**渲染进程假死（hang）不触发该回调**（反馈 #1010 的「卡死」即此形态），重页面超时兜底仍待补。

**② 跳系统设置页一律要兜底。**
`Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION` 这类 action **在手表 ROM 上常常没有对应 Activity**，`startActivity` 抛 `ActivityNotFoundException`，从调用页的 `onCreate` 冒出去就是 `Unable to start activity ComponentInfo{…}`。
**正确姿势**（见 `util/FileUtil.requestStoragePermission`）：带包名的专属页 → 通用列表页 → 只弹提示，三级降级；`startActivity` 包在 try/catch 里，且要吞**所有** `Exception`（部分 ROM 该页存在但未导出，抛 `SecurityException`，处理方式相同）。
全工程 `Settings.ACTION_*` 跳转只有两处：`FileUtil`（已兜底）与 `BiliTerminal.requestOverlayPermission`（悬浮窗，**只在 Debug 构建的 UETool 流程里调用**，release 不可达）。
`requestOverlayPermission` 进一步改成**返回 `Boolean`**：拉不起设置页就提示 + `false`，`SplashActivity.ensureUEToolOverlayPermission()` 只在 `true` 时停在启动页等 `onActivityResult`——**别退回「无脑 `return true`」**，那会让启动页卡在一个永远不会回来的回调上（手表 ROM 缺该页时就是死等）。

**③ 存储权限的判据是「这个目录能不能写」，不是「有没有 MANAGE_EXTERNAL_STORAGE」（26.10.18 改）。**
`Environment.isExternalStorageManager()` 只回答「有没有全盘权限」；而默认视频目录 `Android/media/<包名>/` 是**应用专属外部存储**，API 29+ 写它**根本不需要权限**——按授权判会把默认路径下的下载判成「没权限」，手表 ROM 又没有那个设置页，于是**下载被永久挡死**。
**正确姿势**（`util/FileUtil.canWriteDirectory` / `ensureDirectoryWritable`）：先 `mkdirs` 再 `createTempFile(".write_probe")` 试写并删除，写不进去才去申请权限。调用点必须传**真实目标目录**：`activity/video/info/VideoInfoFragment.kt` 的 `downloadClick()`、`activity/video/local/LocalListActivity.kt` 传视频目录，`activity/DownloadActivity.kt` 的图片下载（`type == 0`）传 Intent 里的 `path`（公共 `Pictures/`）。新增任何「写文件前先要权限」的路径都按这套来，**别再加 `checkStoragePermission()` 式的授权判据**。

**④ 默认目录必须「全版本免权限」，全盘权限只是可选项（26.10.22 改）。**
③ 只解决了「怎么判可写」，没解决「判成不可写之后怎么办」：用户一旦把路径改到公共目录、或图片要写公共 `Pictures/`，Android 11+ 就需要「所有文件访问」，而手表 ROM 没有那个设置页 → 试写永远失败 → 下载仍被永久挡死（issue #42 的延伸）。现在整条链路按下面的语义走：

- **默认目录按 API 分档**（`util/StoragePathPolicy.defaultVideoDir`，纯函数、有 JVM 单测）：API ≥ 21 用 `Android/media/<包名>/`（应用专属媒体目录，等价 `getExternalMediaDirs()`，免权限且是老默认值）；API 19/20 用 `getExternalFilesDir("video")`（旧系统上 `Android/media` 仍是公共存储语义），取不到再退内部 `filesDir/video`。
- **老用户不迁移**（`StoragePathPolicy.chooseVideoDir`）：`save_path_video` 没配置过、但老默认目录里还有**非隐藏**文件 → 继续用老目录。判据 `hasRealContent` 把 `.nomedia` / `.DOWNLOADING` / `.write_probe` 这类隐藏标记排除在外，否则一个空标记就能把老用户永远钉在旧目录。
- **写不进去就降级，不挡下载**：`FileUtil.resolveVideoDownloadDir(Context)` / `resolvePictureDownloadDir(Context, File)` 先试写正式目录；失败则改用应用专属目录（`externalFilesDir/video`、`externalFilesDir/Pictures`）继续，首次降级 toast 一次实际保存路径；只有连它都写不了（存储满/只读）才返回 `null`，由调用方停下。
- **降级状态是进程级标记**（`videoFallbackActive` / `pictureFallbackActive`）：`getVideoDownloadPath()` 直接返回降级目录，于是下载服务、缓存列表、元数据读写看到的是**同一个根目录**（各自现算会出现文件一半在正式目录、一半在降级目录，列表/删除逻辑全对不上）。正式目录恢复可写时，下一次 `resolve*` 自动清标记并把降级期间的缓存 `mergeMoveDirectoryContents` 搬回正式目录（只增不覆盖，同名改成 `name (1).ext`，跳过 `.nomedia`）。
- **下载链路不再跳系统设置页**：`requestStoragePermission` 只留给设置页「去系统设置授予「所有文件访问」」这个手动入口（`activity/settings/SettingGroupActivity.kt` 的 `buildDownloadGroup`）；下载/缓存的入口是 `LocalListActivity`（`onCreate` + `onResume` 复检，降级状态变了就重扫列表）、`VideoInfoFragment.downloadClick()`、`DownloadActivity.onCreate`（按 `type` 分图片/视频目标）、`VideoQuickCache.handle`、`DownloadService.startSingle` / `startDownload` / `onStartCommand`（服务可能在新进程里被恢复，标记是空的，必须重新 resolve）。
- **设置页「缓存路径」预填的是 `getConfiguredVideoDownloadPath()`**，不是运行时降级目录：降级时不能让用户以为自己配置的路径被覆盖了。
- **别把降级做成「回退 targetSdk 29 用 requestLegacyExternalStorage」**：targetSdk 34 下它已不生效，且属能力倒退。要「让用户在相册/文件管理器里看到文件」应走 MediaStore 写入（API 29+ 免权限，但只适合媒体单文件，不适合缓存目录）或 SAF 选目录（有 DocumentsUI 时），细节见 `docs/review/fix-progress.md` §3.52。

---

### 7.42 播放列表（pagenames/cids）的两种语义与切页契约（26.10.15）

`PlayerData.pagenames` / `cids` 这一个通道被**两种完全不同的东西**复用，切页逻辑必须知道自己是哪一种：

| | 真实多P | 收藏夹「虚拟合集」 |
| --- | --- | --- |
| 来源 | `VideoInfo.toPlayerData(i)`（`x/web-interface/view` 的 `pages[]`） | `FavoriteVideoListActivity.playFavoriteVirtualCollection` |
| `pagenames[i]` | 第 i 个分P 的标题 | 收藏夹第 i 条视频的标题 |
| `cids[i]` | 第 i 个分P 的 **cid** | 第 i 条视频的 **aid**（切页时现查它的首个 cid） |
| 切页动作 | `playerData.aid` 不变、`cid = cids[i]` | `playerData.aid = cids[i]`，再 `x/web-interface/view` 反查 cid |

- **必须显式标记，禁止靠 `aid != cids[i]` 猜**（26.10.15 修的就是这个）：真实多P 下 av 号与 cid 永不相等，判据恒真 → 把 cid 当 aid 查 → `62002 稿件不可见` → cid 落 0 → 取流 `-400` → **切P 失败、播放器卡死**。标记走 `PlayerData.virtualCollection` → `jumpToPlayer` 的 `virtual_collection` extra → 播放器 `isVirtualCollectionMode`。新增任何"把一串视频当分P 播"的功能，都要顺手打这个标记。
- **切页后 `aid` 与 `cid` 必须一起同步**（`switchToOnlinePage` 的 `runOnUiThread` 块）。只同步 `cid` 会让虚拟合集的进度上报变成 `reportHistory(第一个视频的 aid, 第 N 个视频的 cid)`——**把 N 的进度写进 1 的记录**。
- 本地缓存文件夹的"虚拟合集"走的是另一条路（`switchToLocalPage`，媒体从 Intent 的 `local_playlist` 取），不碰这两个字段，所以不需要标记；它现在也有「根层 / 多 P 层」两层，见 §7.67。
- 真机复现/验证手法与日志见 `docs/review/fix-progress.md` §3.17。

### 7.43 虚拟合集的嵌套层：合集 / 分P（26.10.15 起，26.10.16 改为手动进入）

用户的心智模型是一棵**目录树**，不是"几种并列类型"：

```text
收藏夹（虚拟合集）= 根目录
├── 单视频 / 合集里的单视频.mp4   ← 直接播
├── 分P视频/                     ← 文件夹：进去看各分P，退出来回根目录
└── 合集/                        ← 文件夹：进去看各剧集，退出来回根目录
```

**进入一律手动**（26.10.16 用户明确要求，别改回自动）。选集卡片上一行 `page_selector_nest` 承担进出两个方向：

| 所在层 | 那一行显示 | 点击效果 |
| --- | --- | --- |
| 根目录层，当前条目是"文件夹" | `进入分P（N 个）` / `进入合集 · 标题（N 集）` | 换播放列表进层 |
| 任一嵌套层 | `← 返回主合集` | 弹回根目录层 |

- **为什么不自动**：自动进入会在用户只想顺着收藏夹听的时候，突然被换成一门 105 讲课程的分P 列表，**收藏夹里排在后面的条目全被跳过**。判据抽在 `updateEnterable(videoInfo)`，合集优先于分P（外层"一系列视频" vs 内层"一个视频的段落"）。
- **层状态全在 `PlayerActivity` 内部**（`collectionId`/`collectionTitle`/`multiPageAid`/`multiPageTitle`/`returnPlaylist`），**不走 Intent**；`PlayerData` 只有 `virtualCollection`（cids 装 aid 还是 cid）与 `enterableInfo`（起播那一条的 `VideoInfo`，因为它的播放列表由构建方直接拼、不走 `switchToOnlinePage`）。`enterableInfo` 的 `putExtra` **必须显式转 `Parcelable`**——`VideoInfo` 同时实现 `Parcelable`/`Serializable`，不转会报"引用不明确"。
- **两层的 `cids` 语义不同**：合集层装 **aid**（`virtualCollection = true`，切集时反查 cid）；分P层装**真 cid**（`virtualCollection = false`，切页走普通多P 分支，且 `aid` 要换成该视频的 aid）。
- **零额外请求**：`switchToOnlinePage` 本来就要 `getVideoInfo(aid)` 拿首个 cid，响应里的 `ugc_season` 是白拿的。**别为这件事新增请求**；反过来，改 `getInfoByJson` 时别把 `collection` 的解析去掉。
- 层内播完最后一个分P/剧集 → 自动弹回根目录（受 `auto_next_enabled` 管，与"自动下一P"同一档语义）。
- 根目录层的卡片标题用 `rootTitle`，**不要用 `videoTitle`**：后者会被 `doSwitchPage` 改成当前条目名，从嵌套层返回后会显示成「某条目名（1/20）」，看着像文件夹名其实是列表里的某一条。
- 展平逻辑是纯函数 `model/Collection.toPlaylist`（有单测）：跨节按节顺序、节内按集顺序；`sections` 为空时退回 `cards`。
- 台账与真机记录见 `docs/review/fix-progress.md` §3.18 / §3.24；接口侧结论见 `docs/bilibili-api-notes.md` §5。
- **本地缓存文件夹也走这套（26.11.14 起）**：根目录层 = 夹内视频，多 P 视频是可进入的第二层，状态在 `localPlaylist` / `localLayerIndex` / `localRootResumeIndex` / `enterableLocalEntry`（细节与坑见 §7.67）。`Collection.toPlaylist` 是线上合集专用的，别拿它折本地文件。
- **26.11.01 起拆成两个独立开关**（用户要求）：`util/VirtualCollectionPrefs.kt` 统一默认值与判定——`virtual_collection_enable` 只负责"组不组合集"（默认开）；新增 `virtual_collection_click_play` 负责"收藏夹里点卡片是不是直接播"（**默认关**，点卡片回到视频详情页）。收藏夹点击判定是纯函数 `favoriteClickAction`（多选 > 点击即播 > 合集连播 / 单条 > 详情页），且**开关在点击时读**——旧实现是在绑定适配器时读一次缓存住，本页开着去设置里改完回来不生效。功能一开、功能二关时，长按菜单补「以虚拟合集连播」（`shouldOfferCollectionPlay`）。缓存页（本地文件）**不受功能二控制**：`cacheClickAction` 固定"点了就播"，功能一只决定单条还是整夹。两个判定都有 JVM 单测 `VirtualCollectionPrefsTest`。

### 7.44 线程边界上必须兜住的两类东西：销毁后的 UI 回调 + `Error` 型失败（26.10.19 定稿，崩溃版本 26.10.16，#43–#49）

两条线上崩溃（§3.19 账号切换页、§3.29 用户动态页 + 播放器原生库）根因不同，但**失败位置是同一个：跨线程 / 跨层的入口处没有重新判据**。

1. **后台请求回主线程时必须重新判活**：`CenterThreadPool.run { 网络请求 → runOnUiThread { 用 Activity/View/adapter } }` 是仓库最常见的写法，而请求一起跑，用户随时可能返回、页面随时可能被系统回收。**判活必须写进 `runOnUiThread` 的 Runnable 内部**（判完到 Runnable 真正执行之间，主线程完全可能已经跑完 `onDestroy`），只判 post 之前是错的。`activity/base/BaseActivity.kt` 重写了 `isDestroyed()`（语义含「正在 finish」），所以 Glide 的 `assertNotDestroyed` 在这个窗口里更容易被踩到；`activity/base/BaseFragment.kt` 的 `runOnUiThread` 自 26.10.20（#62）起已在 Runnable 内部判 `isAdded && view != null`（`activity/search/SearchFragment.kt` 里那份重复实现同步改过），但**直接 `CenterThreadPool.runOnUiThread { }` 的地方仍然要自己补**——只判 post 之前一律是错的。判活谓词的落点：Glide 走 `util/GlideUtil.canLoad(View)`，其它统一用 `isDestroyed` / `isAdded`。
   - **fragment 里取界面文案要用 application context**（`getAppContext().getString(...)`）：在 detached fragment 上调 `Fragment.getString(...)` 会抛 `IllegalStateException: Fragment … not attached to a context.`，栈形如 `getString → getResources → requireContext`（#62 的形态）。26.10.19 的文案迁移把一批「detach 后写 `setText("字面量")`」的静默无效改成了 `getString(R.string.…)`，于是登录页扫码轮询在用户点「跳过」后炸出来（`docs/review/fix-progress.md` §3.38）。**纯文案先在后台线程取好再 post**；必须用 activity 的整段（`startActivity(requireContext())` / `requireActivity().finish()`）包进 Runnable 内部的 `if (isAdded)`。
2. **`Error` 不是 `Exception`**：`UnsatisfiedLinkError`、`NoClassDefFoundError`、`NoSuchFieldError` 都继承 `Error`，工程里那些 `catch (e: Exception)` 一律兜不住——它们会直接冒到主线程把进程带走。原生库（ijk 的 `libijkffmpeg.so` / `libijksdl.so` / `libijkplayer.so`、`DanmakuFlameMaster` 的 `ndkbitmap`、`brotlij` 的 `brotli`）都可能在个别设备上 `dlopen` 失败（#48 的 `Bad file descriptor` 就是设备侧文件读不出来）。**新的原生能力入口必须用 `catch (Throwable)` 兜住并降级**，别在业务代码里裸调 `System.loadLibrary` / `loadLibrariesOnce`。
3. **ijk 的专用约束**（`player/IjkNativeLibs.kt`，26.10.19 新增）：`IjkMediaPlayer.loadLibrariesOnce` 三个库全成功才置静态 `mIsLibLoaded`，而 `IjkMediaPlayer()` **构造内部会再调一次** → 只包 `loadLibrariesOnce` 不够，构造本身也要 try/catch；失败后 `IjkNativeLibs` 在本进程锁死（不再重试、不再刷日志），并采集 ABI / `nativeLibraryDir` / 每个 `.so` 的存在性·可读性·大小 / 原始栈进 `Logu`，在用户开启崩溃自动上报时上传一次。**改播放相关代码时一律 `IjkNativeLibs.ensureLoaded(context)` + 判返回值**，不要直接 `IjkMediaPlayer()`。`IjkPlayerBridge.createPlayer` / `VideoPlayerCore.createPlayer` 已改为返回 `Boolean`，失败由调用方提示并退出；`PlayerActivity.onCreate` 失败时 `return`，此时 `setDisplay()` 还没被 `postDelayed` 排上，`ijkPlayer!!` 不会被执行。

全文见 `docs/review/fix-progress.md` §3.19 / §3.29。

### 7.45 26.10.19 审查修复批次留下的新约束

1. **落盘必须先脱敏**：`util/Logu.java` 的 `appendToFile` 现在是「`LogSanitizer.sanitize` → shorten → enqueue」，`util/NetWorkUtil.java` 的 HTTP 追踪进 logcat 前也先脱敏。**新增任何写文件/打日志的通道要复用 `LogSanitizer`**，别再直接 `write` 原始请求体；Agent 测试模式的 `logs/http.log` 是历史泄露点，已闭环。
2. **`LogSanitizer` 的边界**（`util/LogSanitizer.kt`）：覆盖 `键=值`、URL 编码、JSON 键值、裸 11 位手机号四形态；JSON 的数字值、以及任何 `1[3-9]` 开头 11 位数字都会被替换成 `***`（误伤是有意代价）。键表见文件里的 `EXTRA_SENSITIVE_KEYS`。
3. **`.bak` 不是垃圾**：`DownloadService.safeReplaceTemp(..., keepBackup = true)`（`service/DownloadService.kt:798-830`）会在切清晰度重下时把旧成品改名成 `.bak`；`util/FileUtil.cleanDownloadTempFiles`（`util/FileUtil.java:85-111`）必须**成品缺失才用 `.bak` 恢复、成品存在才删**。改清理逻辑时别再一句 `delete("*.bak")`。
4. **`reconnect_at_eof=1` 只放直播分支**：`activity/player/PlayerActivity.kt:1126-1132`，在 `isLiveMode` 内才设；点播设了会在播完后无限重连（见 `docs/archive/superpowers/specs/2026-10-11-player-network-resilience.md` P0-1）。
5. **`NetWorkUtil.post` 非 2xx 现在会抛 `IOException`**（`util/NetWorkUtil.java:443-447`），调用点必须按失败处理；`get` 仍不 `followRedirects`，3xx 原样返回，下载链路要自己判 `code()`（`activity/DownloadActivity.kt`）。
6. **DebugBridge 的 `http` 默认不带应用请求头**（`appheaders` 默认 false，`app/src/debug/.../debug/DebugBridge.kt:521` 附近）：要带登录态必须显式 `--ez appheaders true`，这是为了不再无脑把 Cookie 写进 `logs/`。
7. **`X-Install-Id` 受隐私同意闸控制**（`api/TerminalApi.java:535-547` 的 `headers()`）；反馈链路另走 `feedbackHeaders()`（`:763-778`）在未同意时补回，否则反馈无归属。改这两处前先读注释。
8. **CI 的 debug APK 路径已适配 flavor**：`.github/workflows/ci.yml` 的「上传 Debug APK」一步里 `path:` 是 `app/build/outputs/apk/*/debug/*.apk`；再写死 `apk/debug` 会每次 push 必红。
9. **minSdk 19 线上不要用 `String.strip()`**（API 33）：`util/PasswordEncryptUtil.java:18` 从 `strip()` 改回 `trim()`，否则 API 19–32 密码登录静默失败（`NoSuchMethodError` 是 `Error`，外层 `catch (Exception)` 兜不住）。同批把 6 处过时 minSdk 注释（写 21/24）统一到 `app/build.gradle:21` 的 19。

### 7.46 弹幕 XML 解析是**懒执行**的：交给 parser 的流不能在 `prepare` 返回后关掉（26.10.20）

`player/DanmakuManager.kt` 的 `createParser()` 只把 `AndroidFileSource(InputStream)` 存进 parser；**真正的 XML 解析发生在 `DanmakuView` 自己的渲染线程**——`DanmakuFlameMaster/src/main/java/master/flame/danmaku/controller/DrawTask.java:283` 的 `parser.setConfig(...).getDanmakus()` → `BiliDanmukuParser.parse()` → `xmlReader.parse(new InputSource(source.data()))`。所以：

- **不能**把 `FileInputStream` 交给 `createParser` 后在 `configureAndPrepare()` 返回时用 `use {}` / `close()` 关掉——懒解析读到的是已关闭流，`BiliDanmukuParser.parse()` 捕获 `IOException` 后 `return null`，**弹幕为空且没有任何提示**。26.10.02 的审计提交 `11ba14a` 正是这么改的，导致 26.10.19 上「所有本地缓存视频都没有弹幕、点『更新弹幕』重下也没用」（文件本身没问题）。修法：先把文件 `readBytes()` 读进内存，再包成 `ByteArrayInputStream`（`close()` 是空操作，晚读也安全）。
- `DanmakuManager.loadFromXmlInput(inputStream)` 不会关流，短播放器（`activity/video/ShortVideoPlayerActivity.kt` 的 `loadDanmakuFromXml`）一直按这个约定传 `ByteArrayInputStream`，所以只有普通播放器/本地缓存那条路中招。
- 顺带：**同一份文件的注释也可能自相矛盾**（`createParser` 的 doc 早写明了懒执行，`loadFromXmlFile` 的 use{} 注释却断言同步解析）。改这块前以 `DrawTask` 与 `BiliDanmukuParser` 的实体代码为准，别信注释。

### 7.47 选图别用 `ACTION_PICK`；图片入口统一走内置选图页（26.10.20 崩溃 #63，26.11.07 补齐背景图入口）

- **判据**：`Intent(ACTION_PICK, content://media/external/images/media)` 只由「声明了 `ACTION_PICK` 的系统相册」响应。XTC monaco_go Z10（SDK 30）这类手表 / 定制 ROM 的图片提供方只接 `ACTION_GET_CONTENT` / `ACTION_OPEN_DOCUMENT`，`startActivityForResult` **同步**抛 `ActivityNotFoundException: No Activity found to handle Intent { act=android.intent.action.PICK … }`（线上 #63：`activity/user/EditProfileActivity.kt` 的 `selectImage()`，当时是全仓唯一一处 `ACTION_PICK`）。
- **图片入口一律先拉内置选图页**（`activity/ImagePickerActivity.kt` 的 `ImagePickerActivity.intent(context)`，反馈 #53）：三列缩略图 + 相册筛选，页内「系统选择器」再退回 `ACTION_GET_CONTENT`，结果格式与直接拉系统选图相同（`RESULT_OK` + `data.data` 为 content Uri），调用方的结果处理不用改。五个入口：`PrivateMsgActivity.kt`、`WriteReplyActivity.kt`、`SendDynamicActivity.kt`、`EditProfileActivity.kt`（换头像）、`SettingGroupActivity.kt`（背景图——26.11.07 之后补上，此前漏改仍直接拉系统选图，手表上会落到文件管理器）。
- **内置页自己的兜底 / 选文件仍用 `ACTION_GET_CONTENT`**：`Intent(Intent.ACTION_GET_CONTENT)` + 通配 MIME + `addCategory(Intent.CATEGORY_OPENABLE)`，外面 `try/catch`，设备上一个应用都接不住时提示 `R.string.msg_no_image_picker`。选文件（字体 / 播客）同理，只换 MIME；`SettingGroupActivity` 的字体入口用 `catch (Throwable)`。
- **不要用 `intent.resolveActivity(packageManager)` 判活**：targetSdk ≥ 30 的包可见性限制下，不声明 `<queries>` 时它对真实存在的相册也返回 `null`，等于把崩溃换成「点了没反应」。
- **顺带的语法坑**：Kotlin 块注释**可以嵌套**，在 KDoc / 块注释里原样写 `image/*` 会被当成开了一个新注释，编译器报 `Unclosed comment` 指着文件末尾、真正出错的地方在注释里。写这类 MIME 串时放进行内 `//` 注释或干脆不写。

### 7.48 `TextView` 既要能点链接又要能长按：`OnTouchListener` 不许在 ACTION_DOWN 返回 true（26.10.20）

- **`util/StringUtil.java` 的 `ClickableSpanTouchListener`** 给所有经 `setLink` 处理的 `TextView`（评论正文、动态正文、简介…）接管 `ClickableSpan` 的点击。`OnTouchListener` 由 `View.dispatchTouchEvent` 在 `TextView.onTouchEvent` **之前**调用，**ACTION_DOWN 返回 true 等于抢走整段手势**：View 收不到按下事件就不 post 长按检测（`View.onTouchEvent` 的 DOWN 分支才 `checkForLongClick`），同一个 TextView 上的 `setOnLongClickListener`（长按复制 / 操作面板）**永远不触发**，而 UP 又是我们手动调的 `span.onClick`。线上观感：正文整段是网址（如一条评论只有 `https://www.bilibili.com/`）时**长按复制没反应、抬手反而打开链接**（26.10.20 用户报告，修法见 `docs/review/fix-progress.md` §3.39）。
- **正确分工**：DOWN 只记录（命中哪个 span + `getEventTime()`）并 `return false`；UP 时先判「按住时长 ≥ `ViewConfiguration.getLongPressTimeout()`」（`StringUtil.isLongPressGesture`，纯函数、有 JVM 单测）——是则长按已发生，`return false` 交给 View 收尾；否则补发 `span.onClick(widget)`、消费 UP，并**必须 `cancelLongPress()` + `setPressed(false)`**：UP 被消费后 View 收不到收尾事件，不会自己 remove 长按回调，不取消就变成「抬手之后才弹长按面板」。
- **别用自建 `postDelayed` 长按**（`adapter/video/VideoCardHolder.kt:122-144` 的 200ms 那套还需要配 `suppressClickAfterLongPress` 吞掉补发的 click）：原生长按回调 `return true` 时 View 自己不会补发 click，少一整类竞态；系统「长按延迟」、滑动取消也自动对齐。
- **同源结论**：任何 `setOnTouchListener` 里让 DOWN 返回 true 的地方，都要先问「这个 View 上还有没有人等着收长按 / 点击」；「DOWN 返回 false 后 View 会在 UP 补发 click」那条反过来也有坑，长期结论见 `docs/review/fix-progress.md` §5 的 `suppressClickAfterLongPress` 条目。

### 7.49 用文件路径往公共目录写图片，必须自己登记媒体库（26.10.21）

- **判据**：Android 10+（本应用 `targetSdk 34`）下，应用用裸 `File`/`FileOutputStream` 写进公共 `Pictures/` 的文件**不会被 MediaStore 自动索引**；而相册/图库、文件管理器的「图片/相册」分类**全都只查 MediaStore**。表现为「下载完成提示有了，文件也确实在 `/storage/emulated/0/Pictures/<应用目录>/`，但用户在相册和文件管理器里都找不到」（26.10.21 用户报告，`docs/review/fix-progress.md` §3.44 有复现与反证：写盘成功但 `content://media/external/images/media` 无该行；补一次 `MEDIA_SCANNER_SCAN_FILE` 立刻出现）。
- **写法**：写完调 `util/PictureMediaStore.scan(context, file)`（内部 `MediaScannerConnection.scanFile`，MIME 由纯函数 `mimeTypeOf` 判、认不出就不登记）。新写「保存图片到公共目录」的链路必须走它；更彻底的做法是 API 29+ 直接用 `MediaStore.Images` 的 `IS_PENDING` 插一条再写流（免「所有文件访问」、天然登记），目前没做。
- **提示文案要带目录**：以前图片下载成功只弹通用的「下载完成」（与 APK 更新共用 `text_update_download_complete`），既没说存到哪、也没说去相册看——现在走 `R.string.msg_picture_saved`，`%1$s` 用 `PictureMediaStore.displayFolder(file)` 裁成 `Pictures/哔哩终端`（手表窄屏下绝对路径显示不全）。
- **别用 `Environment.getExternalStorageDirectory()` 判「有没有权限」**：权限判据一律 `FileUtil.canWriteDirectory` 试写（§7.41 同源结论，issue #42 / `docs/review/fix-progress.md` §3.28）。

### 7.50 回车推进焦点：平台会自己抛 ISE，只能在 Activity 的 `dispatchKeyEvent` 兜（26.10.21，崩溃 #66）

- **崩溃是什么**：`TextView.onKeyUp` 收到 `KEYCODE_ENTER`、`event.hasNoModifiers()`、该 TextView **没有 OnClickListener** 时，只要 `(event.getFlags() & KeyEvent.FLAG_EDITOR_ACTION) != 0` **或** `shouldAdvanceFocusOnEnter()` 为真（= **单行**，或文本类里 variation 为 `EMAIL_ADDRESS`/`EMAIL_SUBJECT`），就 `focusSearch(FOCUS_DOWN)`，随后 `v != null && !v.requestFocus(FOCUS_DOWN)` → **平台自己 throw** `IllegalStateException("focus search returned a view that wasn't able to take focus!")`（8.1 `TextView.java:7424-7477`，throw 在 `7453`；12 `8662-8716`，throw 在 `8690`；`shouldAdvanceFocusOnEnter()` 8.1 `7145-7171` / 12 `8387-8406` 逐字一致）。线上 #66 的栈正好停在 `TextView.onKeyUp`（版本 26.10.16 / SDK 27 / 设置页，明细见 `docs/review/fix-progress.md` §3.45）。
- **根因是平台前后判据不一致，不是某个输入框写错**：`focusSearch` 侧的候选过滤在触摸模式下只看 `focusableInTouchMode`（`View.addFocusables`，`FOCUSABLES_TOUCH_MODE`），而真正给焦点时 `requestFocusNoSearch()` 还会拒「触摸模式下不是 `focusableInTouchMode`」与「祖先 `descendantFocusability=blocksDescendants` / `shouldBlockFocusForTouchscreen()`」（8.1 `View.java:10850-10870`；12 `13517-13532` 另加 `canTakeFocus()`，连 DISABLED / 零尺寸也拒）。应用侧改不了平台判据 → **只能兜**。
- **兜底落点**：`util/view/EditorEnterKeyGuard.kt`（`FOCUS_SEARCH_FAILURE_MESSAGE` 原文常量 + 纯函数 `isFocusSearchFailure(Throwable?)` 沿 cause 链找「`IllegalStateException` 且 message 逐字等于原文」+ `swallowFocusSearchFailure(tag, e)` 记 `Logu.e` 后返回 true），接在 `activity/base/BaseActivity.kt` 与 `activity/player/PlayerActivity.kt` 的 `dispatchKeyEvent` 覆写里。**只在 `dispatchKeyEvent` 能 catch 到**：崩溃在 `super.dispatchKeyEvent` 往下调视图树时才发生，`onKeyDown`/`onKeyUp` 那时轮不到；`PlayerActivity` 要单独加是因为它**不继承 `BaseActivity`**（`class PlayerActivity : Activity()`）且带单行 `danmaku_send_edit`。新增带输入框的裸 `Activity` 页面同样要照抄这段。
- **只认消息原文，别放大成 `IllegalStateException` 一把抓**：同名 ISE 别处可能是真 bug，吞掉等于藏起来；平台这句话是字面量常量（不本地化），可以精确匹配，`EditorEnterKeyGuardTest` 钉着边界（大小写/空白/少末字符/同文案 `RuntimeException`/cause 深度上限）。
- **不要试图用 `adb shell input keyevent KEYCODE_ENTER` 复现**：物理 ENTER 的 DOWN 会先退出 touch mode（`ViewRootImpl.isNavigationKey` 含 ENTER，`checkForLeavingTouchModeAndConsume` 无 `FLAG_KEEP_TOUCH_MODE` 时 `ensureTouchMode(false)`；12 `7476`/`7497-7532`，8.1 `5816-5874`）→ 到 `onKeyUp` 时两处判据已一致，选中的 view 必能拿到焦点；`focusSearch` 返回 null 时也不抛。380×380 / Android 12 上按此路径试过四个页面全不崩。要人为制造错配只能自己写 `android:nextFocusDown` 指向 `blocksDescendants` 容器里的 view / 零尺寸 view，本仓库 `res/` 里 **0 处** `nextFocus*`/`descendantFocusability`/`touchscreenBlocksFocus`。
- **软键盘的「完成 / 下一项」也走同一条栈**：`BaseInputConnection.performEditorAction` 不直接调 `TextView.onEditorAction(int)`，而是合成一对带 `FLAG_SOFT_KEYBOARD|FLAG_KEEP_TOUCH_MODE|FLAG_EDITOR_ACTION` 的 ENTER（8.1 `569-582`、12 `665-678`）→ `InputMethodManager.dispatchKeyEventFromInputMethod` → `ViewRootImpl.dispatchKeyFromIme` → 与物理键同一条分发栈。所以崩溃栈里**分不出**是手按还是 IME 按的，上述兜底也一并管住它。
- **未覆盖（已知缺口，别当成已修）**：`TerminalDialog.input()` 造的 `AlertDialog` 是独立窗口，按键分发不经过 Activity（`Dialog` 虽是 `Window.Callback`，`DecorView` 先 `superDispatchKeyEvent` 再回调，换 callback 拦不到）；改为给输入框装 `setOnEditorActionListener` 会改变多行输入框的回车行为，属未验证变更。线上从未出现弹窗内回车崩溃（全仓 `TerminalDialog.input()` 仅 2 处调用）。另外 `TextView.onEditorAction(IME_ACTION_NEXT/PREVIOUS)` 里也有同一条 ISE（8.1 `5926`/`5936`、12 `7164`/`7174`），框架内仅无障碍 `accessibilityActionImeEnter` 直接调它，未在范围。

### 7.51 弹幕时间轴必须由播放器位置驱动，不能按墙钟（26.10.22，本周期的教训）

- **判据**：DFM 原生 `DrawHandler.syncTimer()` 的时间源是 `SystemClock.uptimeMillis() - mTimeBase`，即**墙钟**。这只有在「视频恰好按 1.0x 实时播放」时等价于媒体时间。只要播放速率不等于墙钟速率（弱机解码跟不上、2x 倍速、缓冲停顿），弹幕与画面的差距就**按百分比线性增长**：模拟器实测视频跑 0.9x 时，弹幕每 4 秒多跑约 490ms，每 ~12 秒累积到 1.5s 就触发一次吸附。
- **为什么曾经「看着能用」**：24–26.10 那几版用 `DanmakuSync.decide` 做「偏差 >1.5s 才 `seekTo`」的限频吸附，治的是症状。而 `seekTo` 走 `DrawTask.seek() → reset()`，本身就是**清屏 + 重建缓存**，所以限频之后用户看到的是「每隔十来秒弹幕闪一下又没了」。**周期性纠偏本身就是 bug，不要再加回来。**
- **现在的做法**：`DanmakuManager.bindMediaClock(position, isPlaying)` → `DanmakuView.setMediaClock()` → `DrawHandler.syncTimerByMediaClock()`，纯逻辑在 `DanmakuFlameMaster/.../controller/MediaClockSync.java`（`project` 按倍速外推 / `nextTimerValue` 每帧最多挪 40ms / `isDiscontinuity` 位置差 >1s 直接硬对齐）。位置为负数时自动回退原生墙钟分支（直播就不绑）。
- **两个不许改的点**：
  - `MediaClock` 的方法跑在 **DFM 渲染线程**，只能读主线程采样好的 `@Volatile` 内存值（`PlayerActivity.video_now` / `ShortVideoPlayerActivity.videoNow`）。**绝不能**在里调 `IjkMediaPlayer.currentPosition`——取 native 锁，与主线程 seek/release 并发有卡死风险，也是 26.09.10 那版「渲染线程读位置导致弹幕全没」的老坑（`DanmakuManager.updateTimer` 的长注释记着全过程）。
  - 用户拖动/快进后必须更新 `video_now`（走 `seekToVideo()` / `markSeekTarget()`），否则媒体时钟会继续按旧位置推进。
- **不需要额外放大单条弹幕的滚动速度**：`DanmakuFactory` 的 `scrollSpeedFactor` 以媒体时间为单位，倍速下时钟走 2x，弹幕自然也是 2x 划过并保持与画面同步。
- **体检日志**：`PlayerActivity.progressChange` 里只在**偏差超 500ms**（`DANMAKU_DRIFT_ALERT_MS`）时打一条 `弹幕时钟>视频=… 弹幕=… 偏差=…`，且间隔不小于 **5 秒**（`DANMAKU_DRIFT_LOG_INTERVAL_MS`）。健康值来自「250ms 采样 + 40ms/帧蠕动」，即 **±300ms 以内**且不随时间增长；持续超 500ms 说明媒体时钟没接上（走了墙钟回退分支）。**别改回「每 N 秒无条件打一条」或「一超标就立刻打」**：前者健康状态下白烧磁盘，后者在媒体时钟真坏掉时会变成每 250ms（一个采样周期）一条。
- **步进上限必须随倍速放大**（`MediaClockSync.stepFor`）：固定 40ms/帧在 60fps 下只能追 2400ms/s，3× 需要 3000ms/s（30fps 更差），永远追不上；同时误差过半秒（`SNAP_ERROR_MS`）直接吸附，别指望慢慢爬。
- **步进上限还必须随真实帧间隔放大**（26.11.14，用户反馈「弹幕依旧会一跳一跳的」）：40ms 是「60fps」的基准值，帧率一旦掉到 25fps 以下，每帧真实过去的媒体时间就超过 40ms，时钟每帧必然落后、误差线性累积，撞到 500ms 就硬吸一次 = **肉眼看到弹幕整体每 1~2 秒跳一下**。所以 `MediaClockSync.stepFor(speed, frameIntervalMs)` 的上限取 `max(40ms×倍速, 帧间隔×倍速×1.25)`，`DrawHandler` 用 `mLastClockFrameAt` 记上一帧墙钟时刻（硬对齐时重置，帧间隔为负或 >500ms 时传 0 退回原行为）。**蠕动只负责抹平 250ms 采样抖动，不承担「限制追赶速度」的职责**——媒体时间过去多少，弹幕时钟就该走多少，原生墙钟分支的 `timer.add(d)` 也是这个口径。仿真复现与回归在 `app/src/test/java/com/RobinNotBad/BiliClient/player/DanmakuClockDriftSimulationTest.kt`（旧行为 10fps 每 0.83s 吸附一次、20fps 每 2.5s 一次、60fps 为 0）。
- **弹幕档位默认是全局一份，短视频页要单独给**（26.11.14）：`DanmakuManager.init()` 默认读全局存档（`PLAYER_DANMAKU_MAXLINE` 15 行 + `player_danmaku_allowoverlap` true），在 400~466px 手表屏 + 短视频这种弹幕极密的场景必然糊成一团。短视频页现在传 `DanmakuConfigOverride`（取值见 `player/ShortVideoDanmakuPolicy`，默认 6 行、不重叠），**新增播放页若也要独立档位就走同一个参数，别在 `DanmakuManager` 里塞「是不是短视频」的判断**。26.11.08 用户已拍板：不许按设备档位偷偷 clamp，要改就做成用户看得见的设置项。
- **渲染循环必须显式 `start()`**：DFM 的 UPDATE 只由 START / SEEK_POS / RESUME 三个分支拉起，`prepare()` 只准备数据。`DanmakuManager.configureAndPrepare()` 末尾会自动 `start(已知播放位置)`；**新播放页要么走 `DanmakuManager`，要么自己调 `IDanmakuView.start()`**，否则「数据加载完了但一条不显示」。
- **DFM 是 fork 补丁，不是原版**：`DanmakuFlameMaster` 模块有 4 个文件被我们改过——`controller/MediaClockSync.java`（新增）、`controller/DrawHandler.java`（媒体时钟 + 采样重置）、`controller/IDanmakuView.java`、`ui/widget/DanmakuView.java`（暴露 `setMediaClock`）。将来同步 DFM 上游时这 4 个文件会被覆盖，**要按本节结论重新打补丁**。

### 7.52 播放页必须自己保持亮屏，且用窗口标志而不是 View 级 `keepScreenOn`（26.10.22）

- **现状**：长视频页靠 `res/layout/activity_player.xml` 根布局的 `android:keepScreenOn="true"`；短视频页 (`activity_short_video_player.xml` / `fragment_short_video_page.xml`) 原先**一处都没有**，看到一半就熄屏。**新增任何播放页都要记得这件**，它是布局属性、不会被编译器或单测提醒。
- **要用窗口标志**：`window.addFlags/clearFlags(FLAG_KEEP_SCREEN_ON)`。实测 View 级 `itemView.keepScreenOn` 在 RecyclerView 的 item 上清不干净（暂停后窗口 `fl` 仍带 `KEEP_SCREEN_ON`）。
- **判据要「重算」不要「增量」**：按「当前活跃播放器是否真的在播」整体重算（`ShortVideoPlayerActivity.syncKeepScreenOn()`），并在 `onStop` 兜底清、`onStart` 回前台重算。增量 add/clear 会漏掉「本来就没在播」的路径（`releasePlayer()`），漏一次就是永久亮屏。
- **26.11.01 补的三道闸**（用户报「保持亮屏功能丢失」）：① `syncKeepScreenOn()` 必须叠加**前台判据**（`isForeground`，`onStart` 置真 / `onStop` 置假）——判据链要穿 `shellAdapter → activeFeedFragment → PageHolder` 四层，页面不可见时 prepare 完成也会把 `isPlaying` 置真，无条件 `addFlags` 会给已 stop 的窗口挂永久亮屏；② `onStart` 里那次重算必然早于 Fragment 的 `onResume`（此时还在暂停态、算出来是 false），所以 `onResume` 与 `ShortVideoFeedFragment.onResume/onResumeAfterShellSwipe` 各补一次；③ `isPlaying` 跟 `playerBridge.isPlaying` 真值对齐（state 采样里兜底），且 `PageHolder.play()` 不许在 `!isPrepared` 时把它置真（以前取流失败 / prepare 没完成也会置真 → 永久亮屏）。
- **别拿 `mWakefulness` 当验证判据**：MuMu 模拟器本身不自动熄屏（桌面对照 22 秒后仍 `Awake`），要看 `dumpsys window windows` 里窗口的 `fl` 是否含 `KEEP_SCREEN_ON`。

### 7.53 顶栏双击：必须自己接管触摸，用 `performClick()` 回放原动作（26.10.22，issue #22）

- **场景**：双击顶栏一键切到伪装页（假计算器 / 假「蓝牙已断开」，见 `docs/FEATURES.md` §19、`docs/superpowers/specs/2026-10-22-disguise-mode.md` 与 `docs/review/fix-progress.md` §3.59）。
- **为什么不能只加一个 `OnDoubleTapListener`**：顶栏单击的语义是「返回上一页 / 打开菜单」，长按是「打开菜单列表」。双击的**第一次抬手已经是一次完整 click** —— 若还让 View 自己发 click，页面先被 `finish()`，第二次点击根本落不到同一个 View 上。
- **正确做法**（`BaseActivity.setupTopbarDoubleTapDisguise`）：
  - `OnTouchListener` 返回 `true` 消费全部触摸（View 不再自己发 click/longclick），事件喂给 `GestureDetector`；
  - 单击 → `topBar.performClick()`、长按 → `topBar.performLongClick()`（返回 false 时回落 `performClick()`，与"长按无监听器时抬手变单击"的旧行为一致）、双击 → 打开伪装页。
  - **各页面自己的顶栏监听器一行都不用改**：`performClick()` 调的就是它们装的那个 `OnClickListener`，语义全保留（返回上一页 / 打开菜单 / 视频详情页关闭所有详情页）。
- **代价**：单击要等一个双击判定窗口（约 300ms）。所以这个手势**只在开关打开时安装**，关闭时把触摸监听摘掉即可回到原状（单击/长按监听器从来没被摘过），`onStart` 每次按当前开关重新判断。
- **三个接线点，少一个就有页面没手势**：`BaseActivity`（普通页）、`PlayerActivity.onStart`（它**不继承** `BaseActivity`）、短视频 `PageHolder.syncDisguiseGesture()`（顶栏在分页 item 里，且每次 `onBindViewHolder` 重算）。“关掉开关要 `detach`”三处都要做，否则已装上的触摸层不会自己消失。实现只有一份，在 `util/DisguiseGesture.kt`。
- **延迟装载必须封顶**：`asyncInflate` 页面在 `onStart` 时 `findViewById(R.id.top)` 还是 null，需要重试；但**有 11 个页面布局里根本没有 `R.id.top`**（Download / Catch / Tutorial / TutorialPager / JumpToDialog / InputDialog / CaptchaWebView / QRLoginRegister / ConfirmDialog / Dialog / ListDialog），无上限 `post` 会在这些页面每帧投递一次、耗电到页面结束。现在封顶 20 次 × 50ms，并在放弃时打 `XXX 没有 R.id.top，本页不安装双击伪装`。
- **`OnTouchListener` 里做长按计时，`ACTION_DOWN` 必须返回 `true`**（蓝牙伪装页的教训）：返回 `false` 时 View 没成为触摸目标，系统不再派发 `UP`/`CANCEL`，`removeCallbacks` 永远执行不到 → 轻点一下就会在 N 秒后自己触发退出。返回 `true` 时若要保留点击语义，得自己 `performClick()` 补发。
- **别改成「在"单击监听器"里判断两次点击」**：第一次点击已经执行完了，那只会变成"退出两次"。
- **长按「吞掉」也会震动，要静音只能提前改 View 自己的开关**（26.11.11，反馈 #153 / PR #27）：`View.performLongClickInternal` 是 `if (handled && shouldPerformHapticFeedback) performHapticFeedback(LONG_PRESS)`，`handled` 只由回调返回值决定；而抑制条件 `isPerformHapticFeedbackSuppressed` 里判的是 `!isHapticFeedbackEnabled()`（`performLongClick()` 传 flags=0）。于是 `util/TopbarLongPressPrefs` 三档里「不允许」的两档（`MODE_VIDEO_ONLY` 的普通页、`MODE_OFF` 全局）虽然靠 `return true` 吞掉了动作，仍会震一下。现在由 `BaseActivity.syncTopbarLongPressHaptic(topBar)` 在 `setupTopbarLongPressToHome()` 里每次 `onStart` 把 `topBar.isHapticFeedbackEnabled` 设成本页判据（`handlesTopbarLongPress()` 为 true → `isEnabledForVideoPages()`，否则 `isEnabledForNormalPages()`）：**同步点必须留在三个提前 return 之前**（视频页提前 return、`installed` 提前 return、`MenuActivity` 提前 return），否则改装监听器那条路径就没同步。全仓只此一处动 haptic，View 级开关不影响通知栏震动（`enableVibration(false)` 是另一回事）。

### 7.54 DASH 下载完成后合并成单文件：容器 remux，不重新编码（26.10.25，用户要求）

- **为什么会有这一层**：1080P 及以上只有 DASH，`video.m4s` + `audio.m4s` 两条纯流；720P 及以下是 `fnval=1` 的音视频合一 MP4。用户要「和 720P 一样一个文件」。2026-08 曾经删掉过合并（`25893f3`/`183523f`，当时卡在「合并阶段无进度」「先删视频再改名会丢数据」），这两个问题现在分别有「进度分段常量」和「`safeReplaceTemp` 先备份再替换」现成解法，于是重做。
- **实现**：`util/MediaMerger.kt`（`object MediaMerger`，259 行）。两个 `MediaExtractor` 各取第一条 `video/*` / `audio/*` 轨，**按 `sampleTime` 归并**写进 `MediaMuxer(MUXER_OUTPUT_MPEG_4)`（旧实现是「每轮一视频一音频」交替写，不等时间戳，已改掉）。输出非分片标准 MP4，moov 在文件尾；`setOrientationHint` 透传旋转。返回码 `RESULT_OK / NO_TRACK / NO_SPACE / STOPPED / FAILED`，**非 OK 一律删产物、调用方保留双文件**。
- **为什么能直接读 B 站 m4s**：B 站 m4s 是分片 MP4（moov 里采样表为空、采样在 `moof/mdat`）。AOSP `MPEG4Extractor.cpp` 从 Android 4.4（API 19，正是本机 minSdk）起就含 `moof` / `firstMoofOffset` 解析，模拟器（Android 14 x86_64）实测两条轨采样数与源文件完全一致。`MediaMuxer` 写 AVC+AAC 自 API 18 起支持；HEVC 需 API 24+，但 `DashData` 选流优先 AVC，正常路径不碰；杜比 / FLAC 则根本写不进 `MediaMuxer`（选流已优先 `mp4a`）。
- **接在哪**：`DownloadService.processDownloadSection` 两个 DASH 分支（单 P / 多 P），在 `replaceDashPairOrFail` **之后**调 `mergeDashPair`：此时双文件已是本代正式成品，合并只是原地 remux；成功 `safeReplaceTemp(video_merging.tmp, video.mp4)` 后删 `audio.m4a`，失败只记日志、下载照常算成功。
- **进度**：数据部分（视频 + 音频流）按**真实字节**走，合并阶段不再单独占区间——音频下完 `finishAllProgress` 把进度顶到 100%，合并时只换状态文案（26.11.10 改造前的「附件 0.12 → 视频 0.52 → 音频 0.88 → 合并 1.00」权重摊派只剩兜底，见 §7.27 末段）。
- **暂停语义**：合并开始前若已暂停就不合并（走 `runDownloadSection` 的暂停分支）；合并中**不响应暂停**（几秒内能完成，中途停手反而要处理半成品），只有 `started == false`（服务销毁）时中止并按未完成处理。`shouldStop = { !started }`。
- **残留清理**：合并临时文件固定叫 `video_merging.tmp`（`DownloadPathSpec.FILE_VIDEO_MERGING`），**刻意不用 `.mp4` 后缀**——`LocalListActivity.scanVideos` 有对历史残留 `video_merged_temp.mp4` 的「改名成 video.mp4」兼容逻辑，复用那个名字会把半成品认成成品。中断残留由 `FileUtil.cleanDownloadTempFiles` 清（已加该文件名）。
- **B 帧边界（26.11.23）**：Android 的 `MediaMuxer` 从 **API 25（Android 7.1 / Nougat MR1）** 才支持 MP4 B 帧；API <25 写带 B 帧的 H.264 会在 native 层直接崩溃（SIGSEGV / abort，Java `catch` 接不住）。`util/MediaMuxerSupport.kt` 把阈值抽成纯函数，`MediaMerger.mergeAv` 与 `CacheAudioRepair.enqueueAll` 都先判，低于 25 直接跳过、保留双文件；否则安卓 5.1 打开缓存页会在 `REPAIR-STAGE stage=write` 后直接消失，日志没有 `REPAIR-END`。
- **播放侧不用动**：合并成功后目录里只剩 `video.mp4`，`LocalListActivity` 天然走单文件路径；老的 DASH 双文件缓存仍然按「`audio.m4a` 当外部音轨」播放（`PlayerActivity.audioTrackUrl` / `LocalAudioTrackPolicy`，见 §7.4）。
- **验证接口**：Debug 包 `DebugBridge` 的 `merge` 命令可直接对两条 m4s 跑正式代码路径（用法与判据见 `docs/review/agent-test-guide.md` §4.8）。

### 7.55 评论区翻译（可选私有功能）

评论区翻译（含 gRPC 路线的接入约束）属**可选私有功能**，实现与实测结论都在私有仓，公开仓只在 `adapter/ReplyAdapter.kt` 留条件挂点（按钮显隐 + 单条触发）。细节见 `docs/optional-features.md`。

- **测试**：`app/src/test/java/com/RobinNotBad/BiliClient/api/ReplyTranslateApiTest.kt`（22 例：帧头、hex 黄金样本、packed rpids、int64 负数补位、locale base64（含「目标语言必须是 zh」的护栏）、空/坏数据容错）与 `model/ReplyTranslationTest.kt`（7 例：三种译文状态与 toggle）。

### 7.58 短视频画面尺寸必须由播放器状态驱动，不能只在 `onPrepared` 算一次（26.11.01）

- 新版短视频的 `ShortVideoNewUi` 在根视图挂到窗口后每 500 毫秒检查控件状态，时钟只在分钟变化时写入。脱离窗口时只撤掉本地刷新任务，重新挂载时立即检查。回收时解除监听并清空动态面板，下一条视频会重建控制器。
- **症状**：短视频画面「被强行拉伸成全屏」。根因链：`PageHolder` 的 `setOnPrepared` 里只从 `PlayerState` 快照读一次 `videoWidth/videoHeight`，`adjustVideoSize()` 在 `videoWidth == 0` 时**静默早退**，而 `TextureView` 的初始 layoutParams 是 `MATCH_PARENT` → 尺寸未知时画面就一直铺满整页（连顶栏/底栏背后一起铺满）。
- **为什么尺寸会未知**：`IjkPlayerBridge.setOnVideoSizeChangedListener` 一直在更新 `PlayerState`，但**全仓没有消费者**（断头路，自 initial commit 起）。vendored ijk 的尺寸消息取容器 `codecpar`（`outputs/ijk-src/.../ff_ffplay.c` 里先发 `FFP_MSG_VIDEO_SIZE_CHANGED` 再发 `FFP_MSG_PREPARED`）：moov 带分辨率就正常、不带就是 0；而 mediacodec 路径下解码器的补发被注释掉（`ffpipenode_android_mediacodec_vdec.c` 的 `// ffp_notify_msg3(ffp, FFP_MSG_VIDEO_SIZE_CHANGED, ...)`），所以 0 一旦出现就是**永久 0**。短视频为了起播快而设的 `probesize=1024` / `analyzeduration=1` 会放大这个概率。
- **改法**：把 `PlayerState` 当唯一数据源 —— `PageHolder.applyVideoSizeFromState()` 在 `startStateCollection()` 每轮采样里检查尺寸（去重，真变了才重摆），`onPrepared` 与 `onConfigurationChanged`（经 `ShortVideoFeedFragment.onHostScreenSizeChanged()`）走同一入口；`releasePlayer()` 复位尺寸与去重字段。尺寸为 0 时用 `fallbackRatio`（上一条有效比例，默认 16:9）退化，**绝不留 `MATCH_PARENT`**。
- **旋转 90/270 要交换宽高**：容器 `codecpar` 给的是未旋转尺寸，解码器出的是旋转后的帧（`mediacodec-auto-rotate=1` + 上面那个 `frame_rotate_degrees` 分支）。`IjkPlayerBridge` 现在把 `MEDIA_INFO_VIDEO_ROTATION_CHANGED` 的 extra 写进 `PlayerState.rotationDegrees`，消费方按它交换；不交换时竖屏视频会按横屏比例摆框，观感同样是「拉伸」。
- **纯计算抽出来**：`activity/video/ShortVideoLayoutMath.kt`（`fit` / `fitRound` / `swapsWidthHeight` / `sanitizeRatio` / `maxTranslate` / `clampTranslate`）+ `ShortVideoLayoutMathTest` 15 例钉住「9:16 与 16:9 的 letterbox、非法比例退化、非法区域返回 null、圆屏内接圆与夹取、旋转交换判据、放大后可拖余量按整页算」。
- **捏合放大改走 View 级缩放，不能写纹理矩阵（26.12.13，用户报告「放大后被视频自己的黑色边框住」）**：`applyScale()` 原先把捏合倍数写进 `TextureView.setTransform()` 的纹理矩阵——纹理矩阵只决定「这帧纹理怎么采样进本 View 的矩形」，绘制结果永远被裁在这块「视频内接矩形」里，于是 3 倍放大只是把画面在内接矩形内部放大，四周留黑一寸不长。现在 `scaleX/scaleY` + `translationX/translationY` 落在 TextureView 自身（View 级变换由 `videoContainer`＝整页 `match_parent` 裁剪），放大后能盖住留黑、铺满整屏；纹理矩阵只剩 `TextureFilterPolicy` 那层 1.0001 偏置（`refreshTransform()` 回前台/设置变更时重放）。可拖余量按**整页**算（`ShortVideoLayoutMath.maxTranslate` / `clampTranslate`，`areaSize` 传 itemView 宽高而不是内接矩形），越界夹住；`coerceIn(-0f, 0f)` 保证 1 倍时恒居中、不会出现上下限反转抛 `IllegalArgumentException`。
- **长按 3 倍速期间锁住翻页（26.12.13）**：`GestureDetector.onLongPress` → `startSpeedBoost()` 里对 `itemView.parent`（竖向 pager）调 `requestDisallowInterceptTouchEvent(true)`，松手 / `CANCEL` / 第二根手指按下 → `endSpeedBoost()` 放开；3 倍速要求手指停在原地，手一抖就会被 pager 当成上下滑（或横滑去详情页）把视频切走。锁的出口统一在 `updateSwipeLock()`（条件 `speedBoosted || isScaling || (panning && currentScale > minScale)`）——**不要**各处直接写 `requestDisallowInterceptTouchEvent(false)`：第二根手指按下时 `onScaleBegin` 与 `endSpeedBoost` 在同一次事件里前后脚执行，后写的 `false` 会解开捏合刚拿到的锁，于是捏合到一半视频先被翻走。1 倍缩放下的双指拖动不锁，保持「没放大时双指也能上下滑切视频」的老手感。
- **验证口径**：`logcat | grep ANativeWindow_setBuffersGeometry` 看 surface 的 w/h 是否与视频同比例、`dumpsys window windows | grep "fl="` 看亮屏标志、`logcat | grep "画面尺寸"`（v 级日志）确认真的走了一次重摆。

### 7.60 「我的订阅」入口（可选私有功能）

- 收藏夹 / 合集的订阅与取消订阅**整体在私有仓**：菜单项、内容页顶栏入口、页面、接口封装、状态判定与列表渲染都由私有功能的构建提供。public 构建里「我的」页没有这个入口，公开仓库也不再保留挂点代码。
- 公开侧要守的一条：**不要在公开代码里引用订阅相关的类或资源**，那会让没有 `private/` 的构建编译不过。给入口加挂点属于私有仓的改动。
- 一条仍然成立的结论（细节与接口口径见私有仓）：**「查不到订阅状态」不等于「确定不可订阅」**。状态查询失败时必须保留入口并退回「订阅」态，交给点击时服务端二次校验；早期把按钮藏掉，于是「查询返回非 0」「网络抖一下」两种情形的表现都是入口整颗消失。
- 另一条通用教训：订阅列表里绝大多数是合集、少数是收藏夹，两者点进去是不同页面——别因为「点进去的后缀长得一样」就把两种条目当成一种处理。具体口径见私有仓。

### 7.61 缓存页多选批量管理（26.11.02 新增）

- **页面与适配器**：`activity/video/local/LocalListActivity.kt` 用同一份实现管两种形态，靠 `adapter.currentFolderName` 区分——缓存顶层页（`currentFolderName` 恒空）画文件夹区 + 未分类视频，文件夹页（26.11.10 起是独立的 `LocalFolderActivity`，它只继承 `LocalListActivity` 并声明 `EXTRA_FOLDER_NAME`，**不要再复制一份列表实现**）只画该夹内的视频。以前文件夹是同一个 Activity 里可来回切的状态，右滑 / 返回退出夹只能就地把整张表 `notifyDataSetChanged()` 重建（封面 `DiskCacheStrategy.NONE` 会整屏重读），大列表上就是反馈 #20 的「退出时卡住」；现在退出 = `finish()`，**不要再把 `exitFolder()` 那种就地切 scope 的写法加回来**。`adapter/video/CacheListAdapter.kt` 只管两件事——勾选态怎么画（`applySelection`）、点了哪一项（`onVideoToggle` / `onFolderToggle`）。
- **缓存列表的实现拆分**：`LocalListActivity` 保留扫描、生命周期和勾选状态，`LocalCacheBottomBar` 管按钮显隐和圆屏收敛，`LocalCacheActions` 管批量操作及单条/批量共用的弹幕和片段标记更新，`LocalCachePlayback` 管起播和听歌队列。三个组件仍使用同一个 Activity，不另起任务队列，不复制勾选状态。
- **底部条是共用布局里的隐藏分组**：`res/layout/activity_simple_main_refresh.xml` 新增 `multiSelectBar`，默认 `visibility="gone"`。这个布局被 RefreshMainActivity / PopularActivity / RankingActivity / PreciousActivity / LocalListActivity **共用**，所以只有 `LocalListActivity` 在缓存页里点亮它，别的页面底部不会多出一条死按钮。条里是 `btnMultiSelect`（非多选态唯一可见）、`textSelectedCount`、`btnMultiOperate`、`btnMultiExit`（后三个默认 `gone`、多选态才亮）。
- **勾选状态在页面，不在 adapter**：页面持有 `LinkedHashSet<String> selectedVideoTitles` 与 `LinkedHashSet<String> selectedFolderNames`，把同一份内容交给 adapter 的 `selectionMode` / `selectedVideoTitles` / `selectedFolderNames`。**按名字记、不按下标**：视频用标题（= 缓存目录名，同一次扫描里唯一）、文件夹用名称——删除或移动后列表会重扫，下标整体挪位，按名字才能重新画对勾选态。
- **勾选视觉与收藏夹多选一致**：`CacheListAdapter.applySelection` 里勾中 `itemView.alpha = 1f` + 标题前缀 `"✓ "`，未勾 `alpha = 0.5f` + 全角空格 `"　 "` 占位；用 `TextUtils.concat` 拼前缀，每次绑定先 `setText` 原始标题再加前缀，holder 复用不会叠前缀。**不用 `cell_video_local.xml` 里的 `checkbox_select`**：那个复选框会把内容整体右移，两个页面视觉也对不上。
- **勾选视觉走公共实现（26.12.05 起）**：`CacheListAdapter` 继承 `adapter/video/SelectionAdapter`，勾选态由 `util/view/SelectionStyle.apply(holder, label, selectionMode, selected)` 画——选中 `ColorScheme.PRIMARY` + `Typeface.BOLD`，未选中回该 label 首次读到的常态色 + `Typeface.NORMAL`，`itemView.alpha` 只做 `1f` 兜底。**不再有「✓ 加空格」前缀与 `alpha = 0.5f`**：那套早版本写法（`TextUtils.concat` 拼前缀、全角空格占位）在 26.12.05 统一成主色加粗口径时撤掉了（反馈 #265 不加行首引导符、反馈 #140 不整卡压暗）。`CacheListAdapter` / `LocalFolderAdapter` 自己的 `normalLabelColors` 与 `normalColorOf` 已删，颜色记忆收进 `SelectionStyle`；其中缓存文件夹页那条路径**没有 alpha 兜底**，抽出来时特意保留了这个差别。**不用 `cell_video_local.xml` 里的 `checkbox_select`**：那个复选框会把内容整体右移，两个页面视觉也对不上。
- **`supportsChangeAnimations = false` 必须关**（`CacheListAdapter.onAttachedToRecyclerView`）：勾选态靠 `notifyItemChanged` 重绘（主色/加粗），默认的 `DefaultItemAnimator` 交叉淡入会在动画期间把 alpha 复位成 `1f`，取消勾选看起来像没生效——收藏夹多选踩过同一个坑（§7.25 与 `VideoCardAdapter`）。
- **只重绘一条**：`notifyVideoSelectionChanged(videoIndex)` / `notifyFolderSelectionChanged(folderIndex)` 在 `flatItems` 里反查扁平位置再 `notifyItemChanged`，**别整体 `notifyDataSetChanged()`**——封面走 `DiskCacheStrategy.NONE`，整体重绑会让每勾一下都把整屏封面重读一遍，手表上肉眼可见地闪。
- **多选态覆盖点按语义**：进入多选后 `CacheListAdapter` 里点条目 / 长按条目都调 `onVideoToggle` / `onFolderToggle` 并直接 `return`，不再播放、不进文件夹、不弹单条菜单。**这覆盖了「缓存页点了就播」的固定口径**（§7.43 的 `cacheClickAction`，功能一只决定播单条还是整夹），是刻意的：多选态下点一下就该是勾选。
- **菜单按选中内容分四类**：全视频（未分类区）删除视频 / 更新弹幕 / 添加到文件夹；全视频（文件夹内）删除视频 / 更新弹幕 / 移出文件夹；全文件夹拆散文件夹；**文件夹与视频混选不弹菜单**，只提示「文件夹和视频不能一起操作，先取消一种」。菜单走 `TerminalDialog.menu`，标题「已选 N 项」；一条没勾时「操作」半透明 + 提示「先选几条吧~」。单条专属操作（重命名文件夹 / 切换清晰度 / 查看详情）不进批量菜单。
- **批量动作共用单条实现**：单条删除与批量删除共用 `LocalListActivity.deleteVideoFiles(video)`，单条与批量更新弹幕共用 `LocalCacheActions.updateDanmakuFor(video)`，单条菜单与批量都调它们——保留了原口径：路径按「扫出这条时的根」算、只删真实存在的目录、**只有真删掉才 `FolderManager.removeVideoFromAllFolders`**。批量与单条共用页面级 `SerialTaskQueue`，由 `CenterThreadPool` 的 IO 执行器承托，首载、扫描、删除及文件夹写入在同页串行；重复刷新合并且删除不会被合并或丢弃。结果回主线程提示；完成顺序是**退出多选 → 刷新列表 → 提示结果**。26.11.30 起两页在 `onDestroy` 关闭队列：已入队普通任务继续，未开始的刷新丢弃，所有 UI 回填先判 `isFinishing || isDestroyed`；`LocalListActivity` 交给适配器的列表是扫描结果的副本，避免后台下一轮清空正在显示的列表。
- **返回键先退多选**：`onBackPressed` 在多选态只 `exitSelectionMode()`、不走 `super`；文件夹页里同样先退多选，再按一次才 `finish()`。文件夹页有改动时 `finish()` 才 `setResult(RESULT_OK)`，缓存页据此决定要不要重扫——**不要无条件 `refresh()`**，那会把整表重绑一遍，等于把「退出卡顿」换个地方复现。置脏只走**真正改数据**的路径：夹内删除 / 移出 / 移动到文件夹，以及外部入口 `refreshAfterExternalChange()`（`DownloadService.refreshLocalList`、`LocalPageChooseActivity` 删分 P 后通知）；下拉刷新 / `onResume` 换根目录走普通 `refresh()`，不置脏。
- **切栏目要收整条链**：`MenuActivity.killAndJump` 只 finish「最近实例」（`BiliTerminal.getInstanceActivityOnTop()`），顶层是文件夹页时会把缓存页留在栈里。判定收进 `LocalListActivity.finishLocalCacheChain(top)`（顶层是 `LocalFolderActivity` 就连 `cachePageRef` 那层一起 `finish()` 并返回 true；否则调用方按单层处理），**`MenuActivity` 不要自己判断 `isFolderPage`**。文件夹页 `onDestroy` 归还「最近实例」前必须确认 `getInstanceActivityOnTop() === this`——切栏目 / `recreate()` 时新页面已先登记自己，无条件写回会把新页面顶掉。起夹页的 Intent 还要透传缓存页的 `from`（菜单页名与 `killAndJump` 的 `name != from` 都依赖它）。
- **进夹先按记录过滤目录，不再是全根重扫（26.11.11 起，反馈 #211）**：文件夹页 `onCreate` 仍走与缓存页同一套 `loadData()`，但先由 `LocalCacheScanRows.folderScanTitles(...)`（`LocalCacheScanRows.kt:121`；调用点 `LocalListActivity.kt:548`）把 `.folders_info.json` 里属于本夹的标题收成白名单，只 stat 这些目录（记录为空或一条都没命中时退回全量扫，宁可慢也不显示空夹）。**旧的「进夹全根扫」只对缓存根页成立**，别再按它估性能。没有改成「只扫目标目录」是因为 `VideoFolder.videoTitles` 里的标题与磁盘目录名可能不一致（下载侧清洗过），按标题拼路径会漏条目；要优化得先保证下载侧写入的标题与目录名一一对应。
- **下载列表页的多选（26.11.09 新增）**：`activity/video/local/DownloadListActivity.kt` 复用 `activity_simple_refresh` 的 `manageBar`（非多选态整条隐藏），长按条目进入多选并勾中它；`DownloadAdapter` 用与缓存页同一套 `alpha` + 标题前缀视觉，并关掉 `supportsChangeAnimations`（理由同 §7.61）。多选态覆盖点按/长按为勾选；删除走 `TerminalDialog.confirm` 后逐条暂停、删文件与记录，完成顺序是退出多选 → 刷新列表 → 提示结果。任务语义（点按暂停 / 继续 / 重试）只在非多选态生效。

### 7.62 顶栏灵动岛接管时钟位（26.11.08 新增；独立开关，与「圆屏适配」解耦）

- **26.11.15 已永久关闭**：`ui/widget/IslandPolicy.kt` 的 `const val FEATURE_ENABLED` 改成 `false`（用户要求「隐藏并永久关闭」）。三处读它：`TopbarIsland.isEnabled()` 的挂载判断、`SettingGroupActivity` 外观页里「灵动岛设置」的 `nav` 入口、`SettingsIndex` 里那 7 条搜索条目——所以关着时顶栏不挂胶囊、外观页没入口、设置首页也搜不到；代码全部保留，改回 `true` 即整体恢复。**不要再从别处绕过这个常量挂胶囊。**
- **开关是独立的 `SettingsKeys.TOPBAR_ISLAND = "topbar_island_enable"`（26.11.08 解耦）**：早先 `attach()` 直接判 `UI_ROUND`，方屏等于用不了——灵动岛只是顶栏时钟位的复用，跟圆屏没因果关系。现在走 `TopbarIsland.isEnabled()`，判据在纯函数 `IslandPolicy.resolveEnabled(explicit, legacyRound) = explicit ?: legacyRound`（用户设过就听用户的；没设过才继承圆屏适配并落盘一次，老用户升级不丢功能，新装默认关）。有单测 `islandSwitchFollowsUserOnceSet` / `islandSwitchInheritsRoundWhenUserNeverTouchedIt`。**26.11.14 起设置项搬到「外观设置 → 灵动岛」**（`activity/settings/SettingGroupActivity.kt` 的 `const val GROUP_ISLAND = "island"` + `buildIslandGroup()`），「布局适配」页那段 `switch(setting_topbar_island, …, SettingsKeys.TOPBAR_ISLAND, false)` **已删除，不要再加回来**——同一设置项两处各挂一份会互相覆盖；该页「恢复默认」按钮也**不再**顺手把 `TOPBAR_ISLAND` 置 false。
- **宽度全局固定（26.11.10 用户拍板）**：`pillWidthPx()` = `IslandPolicy.pillWidthPx(ToolsUtil.dp2px(72f), activity.window_width)`，**同一设备上所有页面、所有状态宽度一致**；小屏按屏宽 31% 封顶（`IslandPolicy.PILL_SCREEN_RATIO = 0.31f`，233dp 圆表 ≈ 72dp），避免胶囊被圆盘切角。此前按「标题还剩多少空档」自适应（`islandWidth` / `computeWidth` / `isClockCentered` / `titleSlack` / `settleWidth` / `widthOverride`），同一设备上不同页面宽度会不一样，26.11.10 用户报 bug 后**整套删除**。方屏长标题由 `BaseActivity.setRound()` 已设的 `maxLines = 1` + `ellipsize = END` 省略号截断。纯函数有单测 `islandWidthIsTheSameEverywhere` / `islandWidthIsCappedOnSmallScreens`。
- **左侧状态图标（26.11.10 用户要求）**：`applyState()` 按 `(state, snapshot)` 取 `IslandIcon(resId, tint)`——播放 `icon_play_12`/SUCCESS、下载 `island_icon_download`/INFO、未读 `island_icon_unread`/WARNING、低电 `island_icon_battery`/ERROR、充电 `island_icon_charging`/SUCCESS、公告 `icon_announcement`/PRIMARY、更新 `icon_update`/PRIMARY。图标统一 12dp（`ICON_DP`）：现有资源有 12dp 也有 24dp，`IslandIconDrawable` 包一层统一边长并用 `SRC_IN` 着色（`AppCompatResources.getDrawable` 兼容 minSdk 19）。电量文案改成**直接显示百分比**（复用 `island_battery = "%1$d%%"`），充电时百分比 + 每秒亮/暗交替的闪电（像充电宝指示灯）；「充电」「低电」只在读不到电量时兜底。

- **调用点只在 `activity/base/BaseActivity.kt` 一处**：在 `onStart`（`setRound()` 之后）与 `asyncInflate` 回调里 `TopbarIsland.attach(this)`，`onStop` / `onDestroy` 调 `detach(this)`。页面自己**不要**再 attach——新增页只要继承 `BaseActivity` 就自动有。
- **`asyncInflate` 那道回调不能省**：异步加载布局的页面在 `onStart` 时 `R.id.top` 还没 inflate 出来，只挂 `onStart` 会让这类页面一个都没有。`attach` 内部对「找不到 top / 找不到 timeText」是 `detach` 后静默返回，不报错。
- **只认 `R.id.top` 里的 `R.id/timeText`**：`activity/video/info/VideoInfoFragment` 的发布时间、文章末尾时间戳也叫 `@id/timeText`，用 `activity.findViewById` 全局找会给它们也套上胶囊（`TopbarIsland.kt:77-79` 有注释）。`attach` 是幂等的：同一个 Activity 且 `clock` 没变就只 `resume()`，换布局（clock 变了）才 `existing?.detach()` 再重建。
- **`ui/widget/TextClock.kt` 新增 `@Volatile var externallyManaged`**，`startTick()` 首行 `if (externallyManaged) return`。不加这道：亮屏 / 页面重新可见 → `onVisibilityChanged` → `startTick()` → 时钟自己开始刷时间文本，一秒后把事件文字冲掉。**改 TextClock 的人注意**：这个字段是「有人接管了文案」的唯一标记，接管方必须在 `detach` 时复位。
- **三层优先级（26.11.14 用户拍板，取代 26.11.07 的「30 秒事件 + 5 秒时间」轮换）**：`IslandPolicy.decide(IslandInput)` 依次判 —— ①瞬时 `burst`（低电 / 充电 / 公告 / 更新）→ ②`unreadBurst`（新未读，由状态源做**增量**检测）→ ③常驻 `ongoingState(playing, downloading)`（播放 > 下载）→ ④`TIME`。瞬时与未读都是**短播**（`IslandStatus.BURST_MS = 5_000L`），不参与轮换；常驻事件默认**一直显示**（`rotateMs <= 0`），只有用户在设置里选了 3/5/10 秒才与「时间 + 电量」**对称**轮换（事件 N 秒 ↔ 基础态 N 秒，`phaseStartMs` 由调用方存回）。`IslandFilters` 五个开关只过滤「显示」，播放/下载同时关掉就退回 TIME。
- **电量并排而不是轮换（26.11.14）**：`TIME` 状态下 `applyState()` 右侧挂 `batteryBadge()`（充电 → `island_icon_charging`/SUCCESS、≤20% → `island_icon_battery`/ERROR、其余 → `island_icon_battery`/`ColorScheme.TEXT_SECONDARY`），不再把「电量」当成一个会抢占时钟的状态；事件态**不挂**电量角标（72dp 放不下）。播放 + 下载同时进行时，右侧改挂下载小图标（`filters.downloading` 关则不挂）。
- **动效三条，各有硬约束**：①播放呼吸 —— `applyRhythm()` 用 `ValueAnimator.ofFloat(0.55f, 1f)`、900ms、REVERSE+INFINITE 改图标 alpha，**只在 PLAYING 且图标重建时启动**，`detach()` / 状态切走 / `decorView` 不可见时 `stopRhythm()` 立刻停；②充电慢闪 —— 每秒 tick 翻转 `iconBlinkOn`，图标 alpha 255/110 交替，换图标那一帧不翻转（避免刚切进充电就突然变暗）；③状态切换 —— alpha 0.2→1 + scale 0.92→1、160ms `DecelerateInterpolator`。`applyStyle()` 还给时钟加了 `maxLines = 1` + `ellipsize = END`（固定宽度后内容超宽会换行撑高），`saveOriginals()` / `restoreClock()` 负责存还原值。
- **省电**：`render()` 首行 `if (!activity.window.decorView.isShown) { stopRhythm(); lastIconKey = null; return }`——锁屏 / 被全屏页盖住时不渲染也不跑动画；页面级不可见仍由 `BaseActivity.onStop` → `detach` 兜底。**别引传感器**，用现成信号即可。
- **状态源与决策分离**：`util/IslandState.kt`（枚举 + `IslandSnapshot`，末尾多一个 `unreadBurst: Boolean = false`）、`util/IslandStatus.kt`（读 `PlaybackService.isBackgroundPlaying()` / `DownloadService` 的 `started` + `activeDownloadsCount` + percent / 未读数 / 电量，`BATTERY_POLL_MS = 15_000`、`UPDATE_POLL_MS = 60_000`、`BURST_MS = 5_000`；`trackUnread(now, unread)` 记 `lastUnread` 做差分，**只有数量增加**才 `unreadBurstUntil = now + BURST_MS`，首次采样只记基线）、`ui/widget/IslandPolicy.kt`（**纯函数** `ongoingState(playing, downloading)` / `decide` / `rotateMsOf(raw)` / `pillWidthPx`）。纯函数那层有 `ui/widget/IslandPolicyTest.kt`（17 例），改优先级先改测试。
- **瞬时事件「只弹一次」靠 armed 标记**（`batteryArmed` / `updateArmed`）：15 / 60 秒轮询下同一次低电会被读到几十次，不 armed 就会一直弹。
- **公告走标记不碰 View**：`api/TerminalApi.java` 的 `checkAnnouncement` 在后台线程只调 `IslandStatus.markAnnouncement()`（置 `announcementPending`），由顶栏轮询消费——所以 App 启动时才可能看到公告闪现，进程里没有顶栏时不消费。
- **验证状态**：26.11.14 三层优先级重构后 L0 已过 —— `./gradlew.bat :app:assembleDebug --no-parallel --max-workers=2` BUILD SUCCESSFUL（121 tasks），`./gradlew.bat :app:testStandardDebugUnitTest --rerun` 全绿（236 suites / 2544 tests / 0 failure，其中 `IslandPolicyTest` 19 例）。宽度与图标的 L1 结论沿用 26.11.10（vivo V2229A / Android 16 / coexist debug）：`uiautomator dump` 读四个页面的 `@id/timeText` bounds 完全一致（216px = 72dp @density 3.0），截屏确认未读态「橙色信封 + 数字」、时间态无图标。**26.11.14 这轮改动本身 L2 未验**（呼吸动效、短播 5 秒是否看得清、双图标是否挤、锁屏是否真停刷新、圆屏 31% 封顶，逐条见 `docs/review/l2-pending.md` §M）。

### 7.63 合集页「上次看到哪一集」定位（26.11.08 新增）

- **seasonId 是 `ugc_season.id`（= `Collection.id`），不是 `PlayerData.seasonId`**：后者是番剧的「季」，两者同名字段、不同来源，混用会让记录永远对不上。写记录在 `VideoInfoFragment` 起播前，读记录在 `CollectionInfoActivity`。
- **存档格式与键**：`CollectionResumeCodec` 编成 `seasonId\taid\tupdatedAt` 一行，`CollectionResumeStore.key()` 前缀 `collection_resume_v1_`。纯函数（`CollectionResumePolicy.resolveTargetAid(fromAid, seasonId, record, memberAids)` / `CollectionResumeCodec`）有单测 `player/CollectionResumeStoreTest.kt`（用共享 `FakeSharedPreferences`），改格式**必须**同时改版本前缀，否则老存档被当新格式解出垃圾。
- **`displayedAids()` 不能用 `Collection.toPlaylist()`**：后者会剔掉缺 cid 的条目，这些条目上的记录于是「不在列表里」→ 静默失效，表现为功能没生效。定位用的成员列表必须是页面上真正渲染出来的那批 aid。
- **两种形态都要定位**：只有 `cards` 的「收藏的合集」与 `sections` 的分节合集走不同分支（`CardAdapter.findCardPosition` / `SectionAdapter.findEpisodePosition`）。position 0 是合集信息卡，`findCardPosition` 要 `index + 1`，`findEpisodePosition` 与 `getTypes()` 的排布同构——**两边漏一个就会「有的合集能定位、有的永远停顶部」**。
- **`scrollToPosition` 放在 `setAdapter` 之后**：数据先到位再登记滚动，不依赖布局时序；记录失效（那一集被删 / 不在本合集）时由 `resolveTargetAid` 回落到入口 aid，不要自己再兜一层。
- **验证状态**：L0 已过，**L2 未验**（需真机看两种合集形态，见 §2.1）。

### 7.64 弹幕「可见列表」是锁外读、锁内写的 `TreeSet`（26.11.08 修）

- **密集弹幕逐帧绘制（26.12.19）**。`DrawTask.draw()` 持有与增删弹幕相同的锁，`DanmakuRenderer` 在锁内直接遍历当前 `Danmakus` 窗口，每帧使用独立迭代器。这个只读游标的有效期限定在本次绘制内。取缓存时用同一个局部引用完成判型和取图，避免缓存线程同时置空引发的异常。
- **缓存线程调度（26.12.19）**。`CacheHandler` 按对象身份合并普通弹幕的在途请求，登记与投递共用短锁，投递失败、处理结束或退出时释放登记。常规预取每生成 4 张位图检查一次待处理请求，有积压时先让出队列。定时回收每批最多 8 条，两批间隔 30 ms。跳转时同步清理过期项，直播和显式重建各走自己的消息路径。

- **症状**：线上 3 例 `java.util.ConcurrentModificationException`，全在弹幕量 > 5000 且用户点「弹幕时间戳空降」时。堆栈落在 `DanmakuView.getCurrentVisibleDanmakus()` → `DrawHandler` → `DrawTask.getVisibleDanmakusOnTime(long)`。
- **根因**：`DrawTask.getVisibleDanmakusOnTime` 遍历 `danmakuList.subnew(time)` 返回的 `TreeSet` **子集视图**，而所有结构性修改（`addDanmaku` / `removeAllDanmakus` / `removeUnusedLiveDanmakusIn` / `draw`）都在**持本对象锁**的方法里——这条读取路径原本不持锁，等于在别人的写锁外面读同一个 `TreeSet`。
- **修法**：`DanmakuFlameMaster/src/main/java/master/flame/danmaku/controller/DrawTask.java:202` 改成 `public synchronized IDanmakus getVisibleDanmakusOnTime(long time)`。锁是重入的，`draw()` 内部再调不会自锁死。
- **别把它当成「`CacheManagingDrawTask.prepareCaches()` 已经 try/catch 兜了」**：那边是缓存线程的读读竞争重试，这边是读写竞争，兜不住。
- 改弹幕库时注意：`app/libs/` 里没有 FLAME 的预编译包，DanmakuFlameMaster 是**源码 module**，改完直接进 APK；`assembleDebug` 会一起编。

- **弹幕批量处理（26.12.19）**。`BiliProtobufDanmakuParser.parse()` 每次解析读取一次「强制滚动」，按分段和条目的实际类型复用反射字段，遇到不同类型再重新查找。`DanmakuManager` 在准备时计算一次本人 mid 的 CRC32，首窗口和后续分段复用十进制和十六进制快照。`DanmakuStreamLoader.ensureWindow` 在锁内只核对当前窗口，后台拉取前再生成缺段列表。

### 7.65 版本号与更新检查：三通道（stable / beta / exp，26.11.08 新增）

- **唯一手写项是 `app/build.gradle` 的 `appVersionDate`**：`versionCode` / `versionName` 全部派生——`versionCode = YYMMDD × 100 + 渠道码 × 10 + 当日序号`（stable=0 / beta=1 / exp=2），`versionName` = `26.11.08` / `26.11.08.1` / `26.11.08-beta.1` / `26.11.08-exp.1`。命令行覆盖用 `-Pchannel=` / `-Pseq=`，四项校验都在 build 配置阶段抛（非法值不前进）。口径全文见 `docs/version-channels.md`。
- **三个 BuildConfig 常量**：`UPDATE_CHANNEL`（这个包的通道，用于上报）、`VERSION_NAME_BASE`（只有日期，用于更新日志锚点匹配与后台版本分布）、`BETA`（= 通道 != stable，`ToolsUtil.isBeta()` 语义未变）。
- **客户端选版逻辑集中在 `util/UpdateChannel.kt`**（纯函数 + 两个 SP 读写，单测 `UpdateChannelTest`）：`channelOfTag` 只认 `beta.N` / `exp.N` 带点后缀（老 tag `26.09.24-BETA1` 一律不认）、`accepts` 决定某通道收哪些 tag、`bestOf` 按 `versionCode` 自己挑最大。**绝不能依赖接口返回顺序**——Gitee `/releases` 升序、GitHub 降序，两个方向相反。
- **`util/UpdateManager.kt` 不再读 `/releases/latest`**：改成拉 `/releases?per_page=30` 列表筛本通道（stable 先试 `/latest`、发现不是稳定版再回落列表）。`/latest` 排除 prerelease 只是 GitHub 的行为，Gitee 没实测过，所以这条路只当快路径。
- **「同一个 versionCode」不会自己变**：切通道不降级已装版本（严格 `>` 比较），切到更保守的通道时 `UpdateManager.onChannelChanged()` 会清 `cachedConfig`、`BiliTerminal.clearForceUpdate()` 与 `update_last_new_version`——否则上一条通道的强制更新会继续拦启动。
- **发版侧**：`.github/workflows/build-release.yml` 从 tag 后缀解渠道与序号、`prerelease` 自动设成「非稳定通道」、普通版签名构建成功后再单独构建共存版，随后用 `aapt2 badging` 复核产物与 tag 一致（tag↔包不一致正是 26 年那次事故的形态），exp 允许没有更新日志。官网（站点仓库 `release.js` / `sync-release.py`）只认无后缀 tag，发预发布不会把首页版本号带跑。

### 7.66 顶栏高度设置：最小高度语义 + 手势范围跟着变（26.11.11 新增）

- **设置项** `SettingsKeys.TOPBAR_HEIGHT = "topbar_height"`，单位 dp，默认 `TopbarHeightPolicy.DEFAULT_DP = 0`，上限 `MAX_DP = 64`。**语义是 `minimumHeight` 而不是固定高度**：50 份布局里的 `R.id.top` 全是 `wrap_content`，内容也不都只有标题+时钟（`activity_setting_player_ui.xml` 还多一个 `btnFull`），写死高度会在小屏 / 大字号下压扁内容；0 = 完全不干预，与改动前像素级一致。
- **纯逻辑集中在 `ui/widget/TopbarHeightPolicy.kt`**：`clampDp`（0..64）、`resolveMinHeightPx(dp, density)`（`dp<=0 || density<=0f` 返回 0，否则 `(dp*density).roundToInt()`）、`shouldCenterVertically(px, roundMode)`（`px > 0 && !roundMode`）。单测 `app/src/test/java/com/RobinNotBad/BiliClient/ui/widget/TopbarHeightPolicyTest.kt`。
- **应用点**：`BaseActivity.setRound()` 末尾调 `applyTopbarHeight()`。这是「`R.id.top` 一定已经 inflate 完」的唯一公共落点——普通布局在 `onStart` 走一次，`asyncInflate` 的页面在 inflate 回调里补走一次（同一次调用里还挂着 `TopbarIsland.attach`）。只在 `minimumHeight` 真变了才赋值并 `requestLayout()`。
- **手势范围不需要额外代码**：单击 `setTopbarExit`、长按 `setupTopbarLongPressToHome`、双击 `DisguiseGesture` 三套手势都装在**整条** `R.id.top` 上，top 一变高可点区域自动跟着变。**不要加 `TouchDelegate`，也不要改手势语义**（26.11.11 用户明确不选改手势）。
- **圆屏模式不叠 `CENTER_VERTICAL`**：`setRound()` 在圆屏下已经把 timeText 排到上面、pageName 按屏高比例下移（「时钟在上、标题在下」），再居中会重叠。所以圆屏下顶栏高度只向下补空白；方屏加高时才给 top 的直接子 View 加 `RelativeLayout.CENTER_VERTICAL` ——且**只在当前状态与目标状态不一致时**才改 `layoutParams`，否则每页 `onStart` 都会白触发一次重布局。
- **写入侧不钳制**：`adapter/SettingsAdapter.kt` 只校验输入能解析成 int，读侧统一走 `TopbarHeightPolicy.clampDp`（既有约定，手输越界值不得崩）。
- **不覆盖两个自带顶栏的页面**：`activity_player.xml`（text_title/clock_layout/battery）与 `fragment_short_video_page.xml`（text_title）不继承 `BaseActivity`，本设置对它们无效，设置项文案里已写明。
- **入口与索引**：设置 → 界面与外观 → 布局适配（`SettingGroupActivity.buildLayoutGroup()`，紧跟灵动岛开关）；`SettingsIndex.kt` 里同步加了一条 `Entry`（**两份平行清单，加一处漏一处就会搜不到**），点击带 `highlight` 定位；「恢复默认」把它一起写回 0。

### 7.67 缓存文件夹：虚拟合集里的多 P 是第二层 + 「文件夹」独立页开关（26.11.14 新增）

- **`LocalVideo.videoFileList` 是扁平的，不是一页一项**：`LocalListActivity.scanVideos` 给多 P 缓存往 `pageList` 每页加一项，同时往 `videoFileList` 加**每一项媒体文件**——DASH 页会连 `audio.m4a` 一起再加一项，所以「页」与「下标」不是 1:1。反查一页对应哪些文件只走 `util/LocalPageFileIndexPolicy.indicesOfPage(files, pageName)`（按「父目录名 == 页名」匹配），别自己按下标猜。
- **归一留给纯函数**：`model/LocalPlaylistEntry.build(title, pageList, videoFileList, danmakuFileList, cover)` 把扁平列表折成「一页一媒体」（`LocalPageMedia(videoFile, audioFile, danmakuFile)`，主文件优先 `.mp4`、音轨取 `.m4a` 且不与主文件同一条；目录名对不上时退化成按目录分组）。单测 `app/src/test/java/com/RobinNotBad/BiliClient/model/LocalPlaylistEntryTest.kt`（8 例）。**26.11.14 修的 bug 就是没做这一步**：旧 `playVirtualCollection` 每个夹内条目只塞 `files.firstOrNull { it.endsWith(".mp4") }` 一条，多 P 在夹内合集里退化成「只有 P1 的视频」。
- **两层结构照在线合集那套，不另起状态机**：播放器侧 `localPlaylist` / `localLayerIndex`（-1 = 根层，≥0 = 正在某条视频的分 P 层）/ `localRootResumeIndex` / `enterableLocalEntry`，与 `returnPlaylist`（在线合集/UP 投稿）共用「`enterable*` 提示可进入、用户点了才进、`returnTo*` 回上一层的 `advance` 语义」。根层 `pagenames` = 各视频标题，层内 = 该视频的分 P 名；`switchToLocalPage` 的媒体解析收口到 `resolveLocalPageMedia`（层内取该条目第 i 页、根层取第 i 个条目第 0 页），**intent 三列表同下标的老路径仍在**，给 `LocalPageChooseActivity` 起的播放器（单个多 P 视频直接播）用。
- **选集按钮的守卫要认「可进入的层」**：`showPageSelectorCard()` 用 `canOpenPageSelector()`（`hasMultiplePages() || 有 localPlaylist 且（在层内或当前条目可分 P）`），不是 `hasMultiplePages()`——夹里只有一个多 P 视频时根层只有一页，用老守卫会把按钮藏掉，正是这个 bug 的场景。按钮显隐统一走 `refreshPageNavButtons()`，别再在别处手写 `btn_page_selector.visibility`。
- **「文件夹」独立页（实验性开关，默认关）**：开关 `util/FolderPagePrefs.kt`（`cache_folder_page_enable`，键留在门面里、默认 `false`，与 `VirtualCollectionPrefs` 同口径）。唯一判断点在 `CacheListAdapter.rebuildFlatList()` 顶层分支：开 = 顶部一行 `TYPE_GOTO_FOLDERS`（`cell_goto` + `FolderEntryHolder`，「文件夹 N」）+ 文件夹分区与「新建文件夹」整段跳过；关 = 逐行等价原实现。独立页 `activity/video/local/LocalFolderListActivity.kt`（`RefreshListActivity` 子类）+ `adapter/video/LocalFolderAdapter.kt` + `res/layout/cell_local_folder_list.xml`，交互照「我的 → 收藏夹」列表页（封面 / 「N 个视频」/ 多选 / 拖动排序），数据仍是 `.folders_info.json`。**返回刷新要接两处**：`LocalListActivity.folderListLauncher`（`RESULT_OK` → `refreshAfterExternalChange()`，否则入口上的文件夹数停在旧值）+ `folderPageEnabledAtLoad` 比较（开关改完回页面要重排整表）；适配器侧的 `onFolderListClick` 不接就自己 `startActivity`，接了才由 Activity 管启动与回跳。
- **夹名归属判定：记录优先、元数据兜底，并就地自愈（26.11.20，反馈 #254）**：一个缓存视频属于哪个夹有**两份记录**——`.folders_info.json` 的 `videoTitles`（夹卡计数 `activity/video/local/LocalFolderListActivity.kt:260` 的 `countExistingTitles`、夹页扫描白名单 `activity/video/local/LocalCacheScanRows.kt:121` 的 `folderScanTitles` 都读它）与每个视频目录下 `.video_meta.json` 的 `folderName`（夹内页可见判据 `adapter/video/CacheListAdapter.kt:263` 只认它）。两边一旦不一致（老版本只写过 json、`FolderManager.renameFolder`/`addVideoToFolder` 按「缓存根/标题」拼目录没找到、手改过 json），就是「夹卡写着 N 个、点进去一条都没有」。现在归属**只在一处解析**：`util/CacheFolderResolver.kt` 的 `resolve(recordName, metaName, folderNames)`——记录优先、元数据兜底、夹表里不存在的夹名一律不认（按未分类）；`LocalListActivity.loadData():470-501` 调它，再按 `needsMetaHeal` / `needsRecordHeal` 把落后的那一边**当场写回一致**（meta 走 `VideoMetaManager.updateFolderNameIn(dir, name)`——目录由调用方给准；**别用按「根/标题」拼路径的 `updateFolderName`**，它找不到目录就静默 return；json 走 `FolderManager.adoptTitles`，整批读一次写一次）。所以 `video.folderName` 仍是唯一判据，`CacheListAdapter` 不用改。两条容易踩的线：① **自愈写过 `.folders_info.json` 之后必须重算 `CacheTreeSignature` 再存扫描快照**，否则下次「缓存没变」用的是旧指纹；② 夹表为空（json 读坏/被删）时 `needsMetaHeal` 恒 `false`——绝不能在这种情况下把用户的 meta 归属抹平。

### 7.68 被外部应用当作播放器调用：导出入口 + 外部 Uri 的两种解析路线（26.11.17 新增）

- **入口是导出组件，不是给 `GetIntentActivity` 加 action**：`activity/player/ExternalVideoActivity.kt`（清单里 `android:exported="true"`，全应用第三个有意导出的 Activity）。单独开一个空壳 Activity 而不是把 `ACTION_VIEW` 挂到 `GetIntentActivity` 或 `PlayerActivity`：`GetIntentActivity` 的语义是 B 站链接白名单（`util/DeepLinkPolicy`），`PlayerActivity` 有一整套 B 站播放上下文（aid/cid/上报/弹幕/选集），把「本地文件」混进任何一个都得改它们的判定。空壳只做「Uri → 路径 → 起播放器 → finish」。
- **intent-filter 只认本地 + video/***：`ACTION_VIEW` 配 `scheme={content,file}`、`ACTION_SEND` 配 `mimeType=video/*`。**不要加 http/https**——那样任何网页都能把播放器拉起来，等价于把 `GetIntentActivity` 的域名白名单作废。多个 `<data>` 在同一 filter 里是「同属性取值并集、不同属性取交集」，所以 scheme 与 mimeType 要分别写一条 `<data>` 才得到「本地且是视频」。
- **解析走 `util/IncomingMediaResolver.kt`，两条路线**：① 真实路径——`file://` 直接看 `File.canRead()`；`content://` 先查 `MediaStore.MediaColumns.DATA`（`queryDataPath`）再 `canRead()`，自家缓存 / 旧系统 / 部分 ROM 命中，**零拷贝**；② 兜底复制——上面都读不到时 `openInputStream` 复制进 `cacheDir/incoming_video/` 再播，`staleFiles` 按 24h TTL 清旧文件、`enoughSpace` 复制前留 64MB 余量。**别指望 `DATA` 列在 Android 11+ 可用**：分区存储下它基本只剩残值，主力路线是复制；也**别把 `content://` 直接塞给 ijk 的 `setDataSource(path)`**（`IjkPlayerBridge.setDataSource(context, uri)` 那条重载虽然存在，但 `PlayerActivity` 走的是字符串路径那条）。
- **播放器必须从 application context 起**：解析是异步的（`CenterThreadPool.run`），空壳页可能已经 finish，用 Activity 当 context 会 `BadTokenException`；`PlayerActivity` 的 Intent 带 `FLAG_ACTIVITY_NEW_TASK`。
- **aid / cid 传 0 是安全的、且是有意为之**：`PlayerActivity` 对在线能力的判定都带 `aid == 0L || cid == 0L` 短路（`PlayerActivity.kt:3558` / `:3601` / `:5330`），所以外部视频不会去请求 playurl、不会加载弹幕、不会回写续播；`danmaku` 传空串即可。
- **文案兜底在调用方**：`IncomingMediaResolver.titleOf` 没有可用名字时返回空串，由 Activity 换成 `R.string.text_external_video_untitled`（本仓库禁止新代码硬编码用户可见中文）。

### 7.69 更新包另存到 Download：MediaStore.Downloads 与「复制而非移动」（26.11.18 新增）

- **落点**：`util/ApkDownloadStore.kt`（纯函数 `fileName(versionName, coexisting)` + `canSave(context)` + `saveToDownloads(context, source, fileName)`）；正常另存在 `util/UpdateManager.kt` 的 `downloadApk` 里，位于 `ApkVerifier.verify` 通过之后、`onComplete` 之前。验签拒绝时的单独保留路径见 §7.11。
- **更新包续传（26.12.27）**：缓存旁的 `.resume` 记录 URL、版本、强 ETag 和总长，偏移取实际文件长度。续传请求带 `Range` 和 `If-Range`；206 的标记和区间必须与剩余部分一致，200 则直接用这份响应从头覆盖。已知总长时要核对实际字节数再报完成。交给安装器时用 Intent 的 `FLAG_GRANT_READ_URI_PERMISSION`，不向候选包另行授权。
- **只复制、不移动**：缓存那份（`externalCacheDir/update/bili_terminal_update.apk`）继续承担三件事——Range 续传的起始偏移、`KEY_SILENT_UPDATE_VERSION` 的「已下载就不重下」、`AppStorageManager.updateApkFile` 的存储统计。挪去 Download 要连带改这三处，所以 26.11.18 按用户选定只复制（代价是同版本占两份空间）。
- **API 29+ 走 `MediaStore.Downloads.EXTERNAL_CONTENT_URI`**：`insert(IS_PENDING=1)` → `openOutputStream` 写字节 → `update(IS_PENDING=0)`；中途失败必须 `delete(uri)`，否则文件管理器里留一个打不开的空壳。写之前先按 `DISPLAY_NAME=? AND RELATIVE_PATH="Download/"` 删同名旧包，免得重下时堆成「xxx (1).apk」。**别用 `DATA` 列拼路径、也别在 29+ 调 `Environment.getExternalStoragePublicDirectory` 写入**（分区存储下不可写）。
- **API <29 只能裸写公共 Download**，需要 `WRITE_EXTERNAL_STORAGE`：能不能写用 `FileUtil.canWriteDirectory`（试写判据）判断，**不要查 `checkSelfPermission`**——ROM 上「权限给了但存储只读」查不出来。申请点在 `activity/settings/UpdateActivity.kt` 的 `storagePermissionLauncher`（仅 SDK 23–28，在 `startDownload()` 里、真正开始下载之前），**用户拒绝也照常下载安装**，只是不落 Download。
- **文件名规则全在 `fileName()`**：剥 `.apk` 后缀、非法字符（`\\ / : * ? " < > |` 与控制字符）换 `_`、去首尾点与连字符、已带 `RE哔哩终端` 前缀先剥掉（内测通道传进来的其实是分享文件名，可能带全角冒号或 `.apk`）、空则用「未知版本」、主干截 80 字符；共存版加 `-共存`。单测 `app/src/test/java/com/RobinNotBad/BiliClient/util/ApkDownloadStoreTest.kt`。
- **静默下载那条链**（`BiliTerminal.trySilentUpdateDownload`）把另存路径记在进程内的 `silentSavedPath`，提示词换成 `msg_silent_update_ready_body_saved` 把位置一并说明；**进程重启后该字段为空**，提示词退回不带路径的旧文案——别去猜路径，也不要把路径持久化（下次下的包未必存同一处）。
- **失败一律不阻断更新**：权限缺失、存储只读、MediaStore 拒收都只 `Logu` 一条，`onSaved` 不回调，安装照旧走缓存那份。

### 7.70 缓存下载断点续传：sidecar 记账 + 「半成品留到成功或用户清缓存」（26.11.19 新增）

- **断点记在临时文件旁边，不记在数据库里**：`<临时文件>.resume`（`DownloadPathSpec.resumeNameFor` → `video_new.mp4.resume` / `audio_new.m4a.resume`），内容由 `service/download/DownloadResumePolicy.kt` 的 `toJson/fromJson` 读写，形如 `{"v":1,"tag":"…","total":123,"segments":[…]}`。**任务行会被重写**：失败后重新入队时 `startDownload` 会把 `state=="error"` 的旧行 `delete` 掉再 insert，`section.id` 因此变化，所以 `tag` 只能由内容派生——`DownloadResumePolicy.tag(aid, cid, qn, stream)`，`stream` 取 `STREAM_VIDEO`/`STREAM_AUDIO`/`STREAM_MERGED`（`DownloadService.resumeTagFor`）。别改成用 id 或路径做标识。
- **单连接靠 file.length()、分片只能靠 segments，两者不可互换**：`downFileSpeedSingle` 用 `DownloadResumePolicy.singlePlan(record, tag, file.length())` 得 FRESH / APPEND(offset) / COMPLETE；带 `Range: bytes=offset-` 请求，**只有 206 且 Content-Range 起点与总长都对得上才算续传**，收到 200（服务器忽略 Range）或总长不符就关响应、`resetFile`、重发一次不带 Range 的 GET。分片模式先 `setLength(totalSize)` 预分配，文件长度从第一秒就等于总长，所以 `downFileSpeedSeg` 明写「`file.length() == totalSize` 才敢读 segments」——**稀疏文件的长度不能当进度**。分片回退到 `downFileSpeedSingle` 之前必须先 `clearResumeRecord` 并把 `resumeTag` 传 null，否则单连接会把预分配的整长当「已下完」（26.11.29 起这次回退由 `downFileOnce` 的回退链驱动，「从分片降到单流的那一次」同样照这条办，见 §7.27 末段）。
- **存档顺序是「先 fsync 再写 sidecar」**（`flushSegmentResume`，约 `:1682`）：`RandomAccessFile(file,"rw").fd.sync()` 之后再落 JSON。反过来写，进程被杀时 sidecar 会声称那些字节已落盘、而它们还在页缓存里，续传就在文件中间留下零字节窟窿。分片轮询里每 ≥1000ms flush 一次，暂停 / 停止分支返回前再 flush 一次（最多丢 1 秒）。
- **失败不再清目录**：`cleanFailedResidue`（`:525`）只做 `DownloadResiduePolicy.cleanupPlan(folder.list())` 给出的三件事——修 `.bak`（正式名缺失才 rename 回去）、删 `.DOWNLOADING`、删 `video_merging.tmp` 与「对应临时文件已不存在的孤儿 `.resume`」。**不许再调 `FileUtil.cleanDownloadTempFiles` / `DownloadSegmentPlan.clearTempParts` / `FileUtil.deleteFolder`**：那三样会连半成品一起删，正是「断网重下从 0% 开始」的老根因。`onDestroy` 的失败分支同样改调它。
- **重入队能落回同一个临时文件的前提**：详情页入口 `VideoInfoFragment` 只拦 `isDownloading || isCachedFolder`（`util/CacheMediaPolicy`），所以失败的目录只要摘掉 `.DOWNLOADING`、没有成品，就允许重新入队；`startDownload` 重复入队时**不删目录**，于是 `video_new.mp4` 与 sidecar 原样还在。
- **`DownloadStreamTransfer.copy` 的 `startBytes` 必须排在 `onBytesWritten` 之前**：Kotlin 的尾随 lambda 永远绑最后一个形参，`startBytes` 放末尾会让所有 `copy(...) { total, _ -> }` 编译不过。
- **多段 durl（`video_seg*.part`）本轮不做片内续传**：它本来就有 `part` + `done` 的整段复用（`DownloadSegmentPlan.isReusablePart`），`downFileOrSegments` 里只有「单段」分支传 `STREAM_MERGED` 的 tag，多段 `partFile` 传 null。
- **失败文案不丢**：单连接里 `ERR_NETWORK` 仍走 `recordFailReason(text_download_fail_incomplete, downloaded, total)`，下载列表那条「下载出错：…」的措辞没变。

### 7.71 私信未读与「B站官方消息」：系统会话不能过滤、角标只能写回服务端私信真值（26.11.20 新增）

- **`get_sessions` 的 `session_type=1` 是「用户与系统」**：返回的 `session_list` 里混着系统会话——带 `account_info{name,pic_url}` 与 `system_msg_type`（1 主播小助手 / 5 系统通知 / 7 UP主小助手 / 8 客服 / 9 支付小助手），`talker_id` 是合成 id（如 `844424930131966`），用 `account/v1/user/cards` 查不到用户卡。**`parseSessionsList()` 不许再按 `account_info` 是否存在过滤**：26.09.08 的 `isNull("account_info")` 修的是「普通会话被误滤」，26.11.20 起这条过滤整条删除——系统会话必须有入口，否则它的未读永远消不掉（`docs/review/fix-progress.md` §1 当天条目）。
- **系统会话的未读在 `biz_msg_unread_count`，不在 `unread_count`**：`PrivateMsgSession.unreadTotal() = unread + bizUnread` 是唯一口径，列表角标（`adapter/message/PrivateMsgSessionsAdapter.kt`）与 `util/SessionSorter.kt` 的「有未读排前面」都走它。
- **打开消息页不再把角标清零**（`activity/message/MessageActivity.kt`）：以前 `loadSessions` 回主线程无条件 `putInt(MESSAGE_UPDATE_NUM, 0)`，而 `util/MessageUnreadRefresh.kt` 回菜单又按服务端真值（`MessageApi.checkMessageUnread() + checkPrivateMsgUnread()`）刷回来，于是私信还有未读时角标反复闪。现在只写回 `MessageApi.checkPrivateMsgUnread()`（与刷新器的私信口径同源），查询失败（返回 -1）不写、保留原值，只有它 `== 0` 时才 `MsgNotifier.cancel()`。
- **系统会话只能读**：`activity/message/PrivateMsgActivity.kt` 靠 intent 额外参数 `EXTRA_SYSTEM_NAME`（键 `system_name`）判定，命中则 `setPageName(账号名)` + 隐藏「写私信」按钮 + 不弹私信拦截提示（合成 id 发不出去，也没有主页可看）；`activity/message/ChooseFriendActivity.kt` 是「发私信」候选列表，要自己滤掉 `isSystem()`。
- **头像与昵称的回落**：系统会话没有用户卡，适配器用 `accountName` / `accountAvatar`，为空时回落 `R.mipmap.akari` 与「B站官方消息」（`uitext_privatemsgsessionsadapter_011`）——**新文案必须同时进 `values/strings.xml` 与 `util/UiText.kt` 的 MAP**，只加 strings.xml 界面会显示原文。
- **系统会话的 `update_ack` 是有效的——别按 `isSystemSession` 跳过（26.11.30 实测，证伪旧结论）**：网页端对「社区中心」（`talker_id` 尾号 …964）与「服务通知」（…965）这两个合成 id 发的 `session_svr/update_ack`（`session_type=1`、`ack_seqno` 就是会话自己的 `max_seqno`）都返回 `code:0`。`activity/message/PrivateMsgActivity.kt` 的 `ackTo()` 因此只保留「`seqno <= 0`」与「关掉私信自动已读」两道闸；`adapter/message/PrivateMsgSessionsAdapter.kt` 的长按菜单也给系统会话留「标为已读」——但它只有这一项（置顶/免打扰/聊天设置/主页都只支持真实用户会话，删除会话还会让官方消息彻底没入口），所以 `showSessionMenu()` 返回 `Boolean`、危险项下标在拼标签时记下，不能再按 `labels.size - 1` 硬算。
- **仍未解决（本轮没动）**：`api/MessageApi.java:124` 的 `checkPrivateMsgUnread()` 把 `dustbin_unread` / `dustbin_push_msg` 也累加进角标，但 `get_sessions` 不带 `show_dustbin`、App 里没有拦截区入口，这部分未读**仍可能消不掉**。

### 7.73 转发 / 分享面板：一处组件、两种结果码、顶栏按钮的锚点（26.11.23 新增）

- **面板本体只有一份**：`util/ShareSheet.kt` 的 `ShareSheet.panel(ctx).copyLink(url).openInOtherApp(url).shareText(labelRes, text, url).toDynamic { }.toMessage { }.show()` 是链式的，**不调用哪一项就不显示哪一项**——所以「直播/专栏四项」「收藏夹四项」「视频/番剧五项」由调用方链几步决定，而不是靠字符串列表拼。文本一律由纯函数 `util/view/ShareTexts.kt` 拼（链接 + 60 字截断 + 空作者名省略），页面里不要自己拼 `https://...`。组件内部走 `TerminalDialog.menu` 并自己 `.show()`；**连 `import androidx.appcompat.app.AlertDialog` 都不许出现**，`ConventionGuardTest` 会扫 `src/main/java` 全量（26.11.23 就是这么红的，`Panel.show()` 只能返回 `Unit`）。
- **「分享至动态」只有一条发布链路**：页面把一张 `model/RepostCard.java` 塞进 `TerminalContext.setForwardContent()` 再起 `SendDynamicActivity`，发布页看到 RepostCard 就画引用卡、隐藏图片/定时/可见范围、自己调 `DynamicApi.relayGeneric(text, atUid, dynType, rid, ...)`。dyn_type 映射集中在 `util/ForwardTargets.kt`（视频 8 / 收藏夹 4300 / 番剧按 info.type → 4097·4098·4101·4100·4099），映射不出来就**整项不显示**。
- **结果码：转发成功是 `RESULT_FIRST_USER`（1），不是 `RESULT_OK`**。`VideoInfoFragment.relayToDynamic` 与 `DynamicActivity.getRelayDynamicLauncher` 见到 `RESULT_OK` 会拿返回的 `text` 再发一条普通动态——番剧页 / 收藏夹页如果认错码，用户点一次转发会得到两条动态。新加转发入口的页面：要么不接结果（发布页自己提示并关闭），要么只认 `RESULT_FIRST_USER`。
- **共用的列表布局里加顶栏按钮，必须在代码里开**：`activity_simple_refresh.xml` 被设置/历史/下载/关注等大量页面共用，收藏夹的 `btn_share` 在 XML 里默认 `android:visibility="gone"`，由 `setupShareButton()` 运行时置 `VISIBLE`，**同时把 `pageName` 的 `toStartOf/toLeftOf` 从 `timeText` 改指到新按钮**。若在 XML 里就让 `pageName` 指向一个 GONE 的锚点，锚点宽度为 0，别的页面标题会被拽到时钟底下。按钮自身要吃掉点击与长按（`setOnLongClickListener { true }`），否则会连带触发顶栏的「退出」与「长按回菜单」。
- **图标按钮用 `app:srcCompat`**：`icon_share` 是 `<vector>`，写 `android:src` 在 API<21 会抛 `Resources$NotFoundException: invalid drawable tag vector`，`VectorDrawableCompatTest` 会拦下（26.11.23 直播/专栏那轮踩过）。

### 7.74 反馈附图要带设备标识：Glide 拦截器不可靠，必须走 GlideUrl 挂头（26.11.27）

- **症状**：README 里那张图在 App 里全是灰底破图；服务端 access log 是 `GET /terminal/media/fb/... 404 36`，uvicorn 日志写着 `读图被拒 iid=''`。换成 `curl -H "X-Install-Id: ..."` 同样的 key 立刻 200 —— 所以是**客户端没把身份带出去**，不是服务端鉴权写错。
- **根因**：读图鉴权（见 `server/rebiliterminal_api.py` 的 `_media_caller_allowed` / `_db_feedback_image_owned`）按 `X-Install-Id` 认「这张图是不是你那条反馈里的」。我们本来只在 `helper/CustomGlideModule` 注册的 OkHttp 拦截器里补这个头，但**拦截器跑不跑取决于 Glide 最终选中哪个 ModelLoader**：`okhttp3-integration-4.16.0` 的 aar 自带一份 `OkHttpGlideModule`（`AndroidManifest` 里的 `<meta-data>` 注册的是旧式 `com.bumptech.glide.module.GlideModule`，注册顺序早于我们的 `AppGlideModule`），它 `registry.replace(GlideUrl → InputStream, OkHttpUrlLoader.Factory(...))` 之后，我们那个带拦截器的 OkHttpClient 根本没被用到。旁证：nginx 里所有 Glide 发出的图片请求 UA 都是系统默认 `Dalvik/2.1.0 ...`，而 `NetWorkUtil.webHeaders` 的 UA 是 desktop Chrome 的 `USER_AGENT_WEB` —— 拦截器若跑过，UA 必然不是 Dalvik。
- **改法**：`util/GlideUtil.java` 新增 `public static Object model(String url)` —— 只对自建域名（`ImageRequestPolicy.shouldAttachInstallId`）返回 `new GlideUrl(url, new LazyHeaders.Builder().addHeader(ImageRequestPolicy.INSTALL_ID_HEADER, installId()).build())`，其余原样返回字符串；`request(...)` / `requestRound(...)` 与 `ImageViewerActivity` 的两处 `.load(...)` 全部改成 `.load(GlideUtil.model(...))`。**GlideUrl 自带的头由 loader 自己转成 `Request.Builder.header(...)`，任何 loader 实现都吃**，所以这条路是稳的；`ImageRequestPolicy.shouldAttachInstallId` 因此要加 `@JvmStatic`（Java 侧直接调）。拦截器保留不动，两处写同一个值不冲突。
- **改到这里还不够的地方**：`installId()` 里缓存了一份 `TerminalApi.getInstallId()`（首次要读 SharedPreferences，而 `model()` 在主线程组请求时被调）。新增图片请求一律走 `GlideUtil.model()`，**别再直接 `.load(url)`**，否则又会退回「全靠拦截器」的老路。
- **验证口径**：真机（NOP-AN00 / Android 12）打开反馈详情，三张图（用户提交、用户追加、开发者回复）全部渲染；nginx 对应行从 404 变成 `200 114124`；点缩略图进 `ImageViewerActivity` 也能看到原图（它走 `asFile()` 预取 + `asDrawable()` 显示，两条都得改成 `GlideUtil.model`，漏一条就只有全屏图是破的）。

### 7.75 直播间榜单（可选私有功能）

- 实现不在开源仓：接口、解析口径与分页取舍都随私有源码走。公开侧只留一个入口槽门面——`activity/live/LiveInfoActivity` 拿到直播间数据后调 `util/OptionalFeatures.attachLiveInfoEntry`，私有实现在布局里的 `@id/optional_entry` 处挂自己的入口；没有私有实现时槽为空（高度 0），页面与没有这个功能时一致。

### 7.76 播放器拖动进度条的缩略图预览（可选私有功能）

- 实现不在开源仓：公开侧只有 `util/OptionalFeatures.kt` 的门面方法与 `PlayerActivity` / `PlayerNewUiController` 的条件挂点。没有私有功能源码时这一块整块不出现，也不会发任何请求（`loadSeekThumbIfNeeded()` 首行判 `newPlayerUi == null` 就 return）。
- **总闸**：`PlayerUiSwitch.EXPERIMENT_ENABLED` 现为 `false`，正式包看不到这个功能。验收这个功能必须先在调试里打开总闸。
- **换 cid 要重取**：互动视频跳分支会改掉 `cid`，`jumpToInteractionPage` 设完 `cid` 后补了一次调用，不补就会一直用上一个分支的预览数据。

### 7.77 写进 Kotlin 字符串的 `%1$d` 要转义成 `%1\$d`

- **症状**：加 `UiText.fmt("共 %1$d 条", n)` 这种模板后直接编译失败，报 `e: XxxActivity.kt:96:51 Unresolved reference 'd'`（`%1$s` 报 `'s'`）——Kotlin 把 `$d` 当成字符串模板插值，去找名为 `d` 的变量。
- **口径**：`strings.xml` 里的 `%1$d` 是 XML，**不转义**；`util/UiText.kt` 的 MAP 与任何 Kotlin 里的模板字符串一律写 `%1\$d`。`UiText.of()` 查表拿到的是编译后的 `%1$d`（转义已还原），所以 `fmt` 的模板与 `strings.xml` 的值逐字一致即可。

### 7.78 卡片时长：缓存扫盘、合集求和、选集行三处新数据源（26.11.29 新增）

- 时长共用 `DurationText` 的数字拼接逻辑。卡片用 `format`（秒），非正时长返回空串。`TimeUtil.formatPlayPosition` 接收毫秒，不足一秒返回 `00:00`。满一小时后，前两者显示 `1:00:00`，播放器的 `StringUtil.toTime`（秒）经 `formatPlayer` 显示 `01:00:00`。
- **缓存卡片的时长只能自己探**：`.video_meta.json` 的 `durationMs` 只在「播放并保存过进度」时才有（`util/VideoMetaManager.kt` 的 `saveProgress`），下载完没点开过的缓存一条都没有；`LocalVideo` 原来也没有时长字段。现在首次进缓存页由 `activity/video/local/LocalListActivity.kt` 的 `scanVideos` 把未探过的文件登记进 `pendingDurationProbes`，`loadData` 末尾的 `fillDurations()` 在 `CenterThreadPool.run` 里串行 `LocalDurationStore.probeAndStore(file, persist)`：`MediaMetadataRetriever` 读一次 → 写私有索引（`cache_duration_index_v1`，按 path + size + mtime 校验，文件换了会重探）→ 回写该目录 `.video_meta.json` 的 `durationProbedMs`。**`durationProbedMs` 不能复用 `durationMs`**：后者被续播逻辑当「看到哪」，把扫盘值写进去会让没看过的视频一打开就「已看完」。
- **写元数据前必须确认文件已存在**：`readMeta` 在 `.video_meta.json` 缺失时会 `new VideoMeta()`（`folderName` 为空），紧接着 `saveMeta` 就把目录名冲成空串——正是反馈 #254 的形态。`LocalDurationStore.writeMeta` 只在 `File(dir, META_FILE).isFile` 为真时才写；外部缓存根（`externalRoot != null`）的探测结果只进索引，一个字节都不回写别人的分支目录（`probeAndStore(file, persist = false)`）。
- **时长按视频回填**：`LocalCacheScanner.probeDurations` 逐文件串行探测，合并连续属于同一视频对象的成功结果，保留原页号。主线程核对对象仍在列表后更新时长和内存索引，最后一条回填之后才调度后台保存快照，避免漏掉队尾结果。
- **缓存视频行局部刷新**：勾选只更新选中样式，时长回填同时刷新角标与副标题（续播标记会去重），两者都跳过封面请求。收到空或未知 payload、对象或下标不符时走完整绑定，防止列表重扫后沿用旧的点击监听。
- 缓存视频行进入回收池时，通过发起本地文件加载的 `RequestManager` 清掉封面，并解除绑定对象和点击监听。直接重绑到无封面的条目时，先清掉上一个文件的加载任务再设占位图。
- **合集总时长是「逐页求和 + 双上限 + 7 天缓存」**：`api/SeriesApi.getSeasonTotalDurationSeconds(seasonId)` 走 `x/polymer/web-space/seasons_archives_list`（`mid=0` 即可，实测 mid 被忽略），`SEASON_SUM_PAGE_SIZE=30`、`SEASON_SUM_MAX_PAGES=10`；`total > 300`、任一分集 `duration <= 0`、`code != 0` 一律返回 `-1`（不显示、也不缓存），避免上千个请求与「少算几集」的假数字。结果经 `util/CollectionDurationStore.kt`（`collection_duration_v1`，200 条上限、7 天 TTL）缓存在本机，同一 season 只求一次（`loadOrFetch` 里的 in-flight 集合防止两个页面同时开求）；`SubscriptionListActivity` 与 `FavoriteVideoListActivity` 都先 `peek` 缓存再建 adapter，回填时按 `id/type` 或对象身份定位再 `notifyItemChanged`。
- **收藏夹里合集条目的 `aid` 就是 season_id**：`x/v3/fav/resource/list` 的 `type=21`（视频合集）条目，`id` 字段是 season_id 而不是 avid——`FavoriteApi.fetchFolderMedias` 的注释与 `VideoCard.favType` 口径同源，求总时长直接用 `card.aid`，不必另开字段；删除/移动那条合集走的也是 `deleteFavorite(card.aid, card.favType, mediaId)`。
- **选集行右侧的时长是同一个布局的两用**：`res/layout/cell_choose.xml` 里 `@+id/text_page_duration` 默认 `gone`，只有 `PageChooseAdapter` 传了 `durationList` 才显示；这个布局还被搜索建议、搜索历史、清晰度选择、`ListChooseActivity` 复用，它们不赋值就保持隐藏——别在布局里给它默认文字。
- **在线多 P 的每集时长原本被解析层丢掉**：`api/VideoInfoApi.java` 解析 `data.pages[]` 时只取 `part` / `cid`；26.11.29 起多取一个 `duration` 进 `VideoInfo.pageDurations`（与 `pagenames` / `cids` 同下标，单 P 也有一项）。**新增 `VideoInfo` 字段必须同时改三处**：Parcel 构造函数、`writeToParcel`（追加在 `collection` 之后，不能插在中间）、`slimForTransfer()`（页面间传递走的是它）。
- **缓存多 P 删掉一集后时长表要跟着删**：`LocalPageChooseActivity` 的 `pageDurations` 与 `pageList` 同下标，删除分支里重建 `pageMediaFiles` 之后要 `pageDurations.removeAt(position)`，否则后面每一集的时长都对错行。
- **详情到卡片也要透传时长（26.12.01）**：`VideoInfo.duration` 是 `StringUtil.toTime` 已经格式化的文本，不是秒数；`VideoInfo.toCard()` 用 `DurationText.parse` 转成秒给转发预览，合集详情的每集 `arc` 也走同一转换，但保留该页隐藏 UP 主的旧行为。赞 / 回复 / @ 消息只从已有 item 读 `DurationText.secondsOf`，不逐条请求视频详情；公开消息快照通常只有 uri / 标题 / 封面，取不到仍为 0，不能承诺每张消息卡都有角标。

### 7.79 视频详情页的背景音乐入口：数据只在 player/wbi/v2 里，标题不保证是裸歌名（26.11.29 新增）

- **`data.bgm_info` 只在 `x/player/wbi/v2` 的响应里**（`api/PlayerApi.java` 的 `getBgmInfo`），没挂 BGM 的稿件这一项是 `null`。注意 `getLastPlayProgress`（同文件）打的是同一支接口，却只取 `last_play_time` / `last_play_cid`，**把 bgm_info 丢掉了**——详情页预取那一次拿不到它，入口只能自己再查一次（`VideoInfoFragment.loadMusicEntry`）。将来想把两者合成一次请求，要改 `getLastPlayProgress` 的返回结构，别只在旁边多加一个调用。
- **`music_title` 不保证是裸歌名**：线上可能是 `发现《歌名》` 整句，公开接口快照里的示例又是裸歌名。入口行自己还要套 `发现《%1$s》`，所以必须先经 `util/MusicEntryText.kt` 的 `songName()` 还原成歌名，否则会出现「发现《发现《…》》」。认不出的形态**原样返回**（宁可多显示几个字，也不要把前缀裁成半句）。
- **多 P 只取首 P 的 cid**：`bgm_info` 是稿件级属性，与当前分 P 无关，入口用 `cids[0]` 请求一次就够。
- **空值一律按「没有 BGM」处理**：查询异常（风控、未登录、网络）只让入口不显示，绝不在详情页弹错——`getBgmInfo` 内部 try/catch 返回 null，调用方只看 `BgmInfo.isPresent`。
- **公开构建的点击行为**：门面 `util/OptionalFeatures.openMusicDetail()` 返回 false 时只提示一句「当前版本暂不支持查看音乐详情」，**不要**退回去打开 `jump_url` 的浏览器——那会把用户甩出应用（26.11.29 用户明确否决浏览器兜底）。

### 7.80 外链补齐：判定 / 路由 / 落地三层分开，短链 5 域要三处同步（26.11.29 新增）

- **三层边界别搅回去**：`util/DeepLinkPolicy.kt` 只判「这条链接收不收」（scheme + host 白名单）；`util/DeepLinkRoute.kt` 判「它指向哪个目标」（纯函数，不碰 Context / `android.net.Uri` / startActivity，所以能被 JVM 单测全覆盖）；`util/DeepLinkDispatcher.kt` 负责落地（Intent、联网反查、提示）。新增一种链接 = Route 加一条规则 + Dispatcher 加一个分支（涉及新域名再改清单与白名单），**别回到 `GetIntentActivity` 里写 switch**——26.11.29 之前正是「GetIntentActivity 判 host、LinkUrlUtil 抠最后一段路径」两套规则各写一遍，才出现 `bilibili://video/BV…` 被当非数字挡掉、`space.bilibili.com/123/video` 被拼成 `UIDvideo` 这种「代码里有分支、用户点进去啥也没有」。
- **`DeepLinkRoute` 故意不用 `android.net.Uri`**：在 JVM 单测里它是个会抛异常的空壳，所以自己 `parse()`（拆 scheme / host / path / query，host 小写、去 userinfo / 端口 / 末尾点）。别为省事改用 Uri 再给测试加 Robolectric。
- **`bilibili://` 的 authority 就是路径首段**：`parse` 对这种 scheme 把 host 留空、整串当 path（`bilibili://video/123` → path `/video/123`），分支看 `segments[0]`。官方对视频两种写法都发（`video/<aid>` 与 `video/BV…`），两种都得认。
- **5 个短链域必须三处同步**：`DeepLinkPolicy.SHORT_LINK_HOSTS`（判定）、`AndroidManifest.xml` 里 `GetIntentActivity` 的 data（系统才会把链接递进来，http / https 各写一条）、`NetWorkUtil` 的重定向回调判定（旧实现写死 `host.equals("b23.tv")`，只把新域加进白名单的话系统能收、但永远解不开）。短链**只能靠服务端 3xx**（`followRedirects(false)` + `RedirectHandler` 回调里再 open 一次），服务端不返回 Location 时只能提示「暂时无法识别这个链接」。
- **番剧三种 id 语义不同**：`/bangumi/media/md123` → media_id，直接开详情页；`/bangumi/play/ep123` → ep_id，由 `BangumiApi.getMdidFromEpid` 反查 media_id；`/bangumi/play/ss123` → season_id，必须 `getSeasonDetail(seasonId)` 换成 media_id 才能开（`SeasonMeta` 26.11.29 才补 `mediaId` / `parseSeasonDetail` 才读 `media_id`，之前拿到 season 对象也没有 media_id 字段）。开详情页走 `enterVideoDetailPage(context, mediaId, null, "media")`——`VideoInfoActivity` 在 `type=media` 下把 `aid` 当 media_id 用。
- **`space.bilibili.com` 只认首段 mid**：`/123/video`、`/123/dynamic` 这类子路径一律忽略、进同一个用户主页。旧实现取**最后**一段（`/123/video` → `video` → 拼成 `UIDvideo`）所以全部失败；`live.bilibili.com` 同理首段即房间号。
- **认不出就提示，不要兜底浏览器**：Route 返回 null 时提示「不支持打开该链接」，`GetIntentActivity` 传给 Dispatcher 的 `fallbackToBrowser` 固定 `false`——把用户甩到浏览器比一句提示更糟（26.11.29 裁决）。课程 / 会员购 / 小程序 / 活动 H5 / 游戏中心都属于这一类：本仓库没有对应页面，别硬造落点。
- **`type` extra 与 data 互斥**：外部应用可能同时带 `type` extra 和 `Uri`，旧实现两个独立 `if` 会连开两页。现在的顺序是「有 type 走 handleTyped，否则 data 走 Dispatcher，最后统一 `finish()`」。
- **新增文案要同时改两处**：`res/values/strings.xml` 与 `UiText.MAP`。`UiText.of("…")` 只对 MAP 里登记过的字面量查表，漏登记就静默原样输出（中文硬编码进代码，违反 R17）；含格式参数的要走 `UiText.fmt`，Kotlin 里 `%1$s` 得写成 `%1\$s`（见 §7.77）。
- **测试落在 Route 一层**：`DeepLinkRouteTest` 覆盖各站点各形态、短链规范化、非法 id、站外域与伪装域；Dispatcher 需要 Context，不进单测，靠真机点链接验（L2 项记在 `docs/review/fix-progress.md` §1）。
- **`bilibili://browser?url=` 这层壳要拆（26.11.30）**：官方 H5 在 B 站 App 内跳站内页面一律包成 `bilibili://browser?url=<urlencode(真链接)>`，用户从官方网页里「分享 / 复制链接」拿到的常常就是它。Route 里 `"browser" -> unwrapBrowser(parsed)` 取 `url` 参数、解码、**只拆一层**再 `resolve(inner)`，壳里若还是浏览器壳一律判不认识（防构造出来的递归）；拆完照样过同一套白名单，等于没放宽任何东西。没有这一条，这类链接全部落到「不支持打开该链接」。
- **创作玩具（toy）链接：公开构建的落点是浏览器，这是既定行为（26.11.30）**：`/toy/<slug>/index.html`（单个玩具）与 `/btoy/…`（广场 / 收藏 / 搜索）都由 `DeepLinkRoute.Target.Toy(url)` 承接，**只带原始 URL、不拆 slug**——详情页要拿整条链接去开实例。Dispatcher 先问门面 `OptionalFeatures.openToyFromUrl()`，私有实现不在场（公开构建）就用 `openExternally()` 交给系统浏览器，**不套 `fallbackToBrowser` 那个开关**：这条链接是认得的，只是没有内置页面，把用户甩到浏览器至少还能玩；与上一条「认不出就提示」不冲突，那是给**不认识**的链接定的。`openExternally()` 必须排除本应用自己（`GetIntentActivity` 注册了不带 host 限定的 http/https，直接 ACTION_VIEW 会命中自己，就是反馈 #322），做法是 `queryIntentActivities` 挑一个非本应用的处理者再 `setPackage`。
- **玩具实例域 `bilibilitoy.com` 单独放行，且只接 `/toy/<slug>/…`（26.11.30）**：单个玩具真正跑起来的页面在实例域 `https://www.bilibilitoy.com/toy/<slug>/<id>-v<ver>/index.html`，用户从网页里复制、分享出来的多半是这一条（站内 `/toy/<slug>/` 只是外壳页）。`DeepLinkPolicy.TOY_HOSTS` 放行该域及其子域，`resolveWeb` 在进 `resolveMainSitePath` 之前先拦一道：**只有首段是 `toy` 且第二段非空才算玩具**——这个域上没有视频页、直播间，不拦的话 `/video/BV…` 会顺着主站的路径规则落到别的详情页。实例地址自带 `<id>-v<ver>`，玩具详情页不用再抓外壳页就能拿到 id。
- **评论里的长链接会被换行折断，要拼回去再点击（26.11.30）**：真机上 UP 主评论里那条玩具链接是「`https://www.bilibili.com/toy/toytoy/index` + 换行 + `.html`」，用户从网页复制时也常出现这种折断（域名折一半、扩展名甩到下一行）。`StringUtil.URL_PATTERN` 遇到换行就停，span 只覆盖前半截，点开是个 404。现在由新增的纯函数 `util/ReplyLinkJoiner.kt` 在**逐个 URL 匹配之后**再看下一个字符：换行之后紧跟着以 `.` / `/` / `?` / `#` 开头的片段（或原 URL 以 `/` 结尾且片段里有字母数字）才拼，最多拼 3 段、每段 ≤64 字、跳过空白 ≤8、最多跨 1 个换行；**同一行的空格不拼**（否则「`https://a.com/x` 然后继续聊」会把中文吞进 URL）。要点是「**显示用原文区间、点击用拼出来的 URL**」：`LinkClickableSpan(text.substring(start, end), TYPE_WEB_URL, link.getUrl())` 的三参构造正是为此存在（以前只给前两参），span 盖住换行、显示不变。单测在 `ReplyLinkJoinerTest`（10 例），改判据先跑它。
- **Android 11+ 包可见性：`queryIntentActivities` 没 `<queries>` 就只看得到自己（26.11.30）**：`DeepLinkDispatcher.openExternally()` 用「先 `queryIntentActivities` 挑一个非本应用的处理者、再 `setPackage`」的写法避开自命中（反馈 #322），但 targetSdk 34 下若清单没有 `<queries>`，这次查询**只会返回本应用自己**，排除自身后列表为空 → 用户看到「没有找到能打开网页的应用」。修法是在 `AndroidManifest.xml` 的 `<application>` 之外声明 `<queries>` 包住 `<intent>` 的 VIEW / BROWSABLE / `<data scheme="https" />`。**别用 `QUERY_ALL_PACKAGES`**：那等于关掉包可见性限制，上架也会被追问理由。

### 7.81 搜索框长按「识别链接」：先把文本抠成 URL，再复用深链那一套（26.11.30 新增）

- **这条入口以前只认 ID 与带协议的网址**：`SearchActivity.jumpToTargetId` 只调 `LinkUrlUtil.handleId`，而后者先 `parseId` 抠 BV / av / cv / uid，最后才用一条 `(https?|ftp|file)://…` 正则当链接，`handleId` 还是 `void`——抠不到就**一声不响**。于是 `bilibili://space/123`（App 自己分享出去的原生 scheme）、分享文案里省掉协议的 `b23.tv/xxx`、整段带中文的分享文案，粘进搜索框按长按全都毫无反应。
- **多一层纯函数 `util/DeepLinkInput.kt`**：`extractLink(text)` 只回答「这段文本里第一条链接是什么」，按 `bilibili://` → `http(s)://` → 省协议域名三级找，返回**补好协议的完整 URL**。它不碰 Android API、不联网，所以 `DeepLinkInputTest` 能全量覆盖；判断指向哪个页面仍是 `DeepLinkRoute` 的事，别把路由规则搬进来。
- **文本边界一次定死（`ENDER_CHARS`）**：空白、引号、尖括号、成对括号、中文（`\u4E00-\u9FFF`）、全角标点（`\uFF00-\uFFEF`）、CJK 标点（`\u3000-\u303F`，`【】（）` 都在这一类）都算「链接到此结束」。这样 `看这个https://b23.tv/abc好笑` 不会把中文吃进 URL，`（https://b23.tv/abc）` 断在括号处。句末的英文标点（`. , ; : ! ?` 与引号）由 `trimTail` 去掉——它们不放进 `ENDER_CHARS`，因为域名里本来就有点。
- **省协议形态要防仿冒**：`BARE_LINK` 前面强制 `(?:^|[^A-Za-z0-9._-])`，`evilbilibili.com/video/BV…` 里的 `bilibili.com` 前面紧贴字母，判不成站内地址；`m.bilibili.com` 是合法子域，照常认。域名集合必须与 `DeepLinkPolicy` 一致（短链 5 域 + 主站 + `bilibilitoy.com`），**别在 Input 里另开一套**，否则又会出现「判定说收、识别抠不出来」。
- **站外网址照样返回，是否进站内由调用方判**：长按入口保持既有行为——认不出的站外链接仍交系统浏览器，所以 `extractLink` 不按域名过滤 http(s)；要不要进站内路由由 `DeepLinkDispatcher` 决定。
- **`handleId` 返回 boolean，且链接优先、裸 ID 兜底**：先 `extractLink` 拿到链接就交 Dispatcher（与外部点链接进来的入口同一套），拿不到再退回 `parseId` 的 BV / av / cv / uid 分支，各分支 `return true/false`。`SearchActivity` 在 false 时提示「这里没有可打开的链接或 ID」。**裸 BV 号必须让 `extractLink` 返回 null**，否则它会抢在 `parseId` 前面、或者被当成省协议的域名。
- **单测在 `DeepLinkInputTest`（17 例）**：改 `ENDER_CHARS` 或 `BARE_LINK` 的判据先跑它——那里钉住了中文断句、括号、句末标点、查询串保留、大小写、分享文案、省协议、仿冒域与裸 ID 返回 null。

### 7.82 背景图 / 光晕画在窗口层：页面根布局铺了不透明底色就整块盖住（26.11.30 修短视频详情页）

- **机制**：`ColorScheme.applyWindowTheme` 在有背景图或光晕时 `window.setBackgroundDrawable(...)`，并把 `android.R.id.content` 的 background 置 null——这两样东西画在 **DecorView 这一层**，页面自己的布局必须「不留不透明底」才能透出来。普通视频详情页 `res/layout/fragment_video_info.xml` 根节点没有底色，所以能透；短视频右滑进去的详情页此前透不出来，是因为里面套了两层不透明底。
- **那两层**：`res/layout/activity_short_video_player.xml` 的根 `@id/short_video_root` 是 `@android:color/black`（替视频流压住窗口底色），`res/layout/fragment_short_video_detail_page.xml` 的根 `SwipePageLayout` 是 `?attr/colorSurface`（全仓唯一用 `?attr/colorSurface` 的布局）。两层叠加，窗口贴图被整块遮死。
- **判据统一走 `ColorScheme.hasWindowBackdrop()`**（= `BackgroundImage.isEnabled() || AmbientGlow.isEnabled()`）：别在页面里自己写 `if (BackgroundImage.isEnabled())`，否则只开光晕、没选图的用户又看不到光晕。
- **别一刀切删底色**：`?attr/colorSurface`（浅 #FFFFFF / 深 #24242E）与窗口兜底色 `BACKGROUND`（#F8F9FC / #1B1B24）不是一个颜色，直接删会让没开背景图的人看到详情页底色变浅 / 变深；`res/values/attrs_glass.xml` 头部注释也写明弹窗等依赖 `colorSurface` 保持不透明。正确做法是**只在有窗口背景时**把底色置 null / `Color.TRANSPARENT`，没开时原样。
- **视频流那三页保持黑底**：`fragment_short_video_feed.xml` / `fragment_short_video_page.xml` / `fragment_short_video_page_new.xml` 根节点自带 `@android:color/black`，去掉外壳那层黑之后竖屏视频页仍是黑的——只有右滑进去的详情 / 评论 / 相关推荐三页透出背景图。
- **新增页面自检**：根布局只要写了 `android:background`，或者是 `?attr/colorSurface` / `?android:attr/colorBackground` 这类不透明色，开了背景图就看不到贴图。要铺底就按上面「有窗口背景才让路」的写法处理。

### 7.84 播放器 -10000：是「这条线路没给数据」，重试必须重新取流（26.11.30）

- **清单与合流请求（26.12.26）**。投稿和番剧点播通过 `PlayerApi.getNativeVodDash` 直接读取轨道，按 API 原有的回退顺序取流。下载入口仍按原规则补齐候选和进度。`readQualities` 以有效档位为准配对标签，缺名时用档位名。详情页收到合流数据后即可播放，登记历史使用交接前的分 P 和进度。切换虚拟合集条目时重算可进入的合集或分 P。独立音频播放在缺音轨时再请求合流，跳过合流文件的音频预缓存。

- **1080P60 硬解器选择（26.12.26）**。只有实际命中 116、请求硬解且轨道携带尺寸时，Android 10 及以上才在 IJK 的解码器回调里核对当前尺寸的 AVC 或 HEVC 能力。排除软件、别名、要求安全播放或隧道模式的条目。优先沿用默认项，仅在默认缺失、明确不支持或另一硬解器有更高且达到 60 fps 的系统实测下界时改选。导出报告通过 `mediaInfo` 记录 IJK 实际启用的解码器。

- **在线点播请求（26.12.26）**。`VodRequest` 固定稿件、分 P、账号、档位和番剧参数。`DashRequest` 同时固定开关、门槛和编码偏好。跳转页并行请求清单和合流，合流负责进度和兜底。`DashRequests` 最多保留 3 个待接手的请求，60 秒过期。滚动预热也按实际网络档位与当前登录账号匹配，开播只接手已完成的首片。调试选轨和自动选轨使用同一份 `DashCatalog`，按实际交付的编码和清晰度配置解码器。
- **页面内切换（26.12.26）**。`VodRoutingState` 持有当前轨道、播放器、代理和异步代次。`playUrlOnUi` 统一交接切清晰度、手动切流、重试、听视频和兼容定位，保留全片位置与暂停意图。听视频直接打开已选音轨的回环地址，回到视频时仍可使用原轨道。合流已选定时记录已解析的地址，防止失败后循环进入自动选流。
- **索引与切分 P（26.12.26）**。每一轨单独维护可用线路、长度和首片。兼容清单首次取 16 KiB 同时读取文件长度，短文件拒绝超长范围时探测长度再重取。两轨各自只发起一次初始竞速，全部请求已返回时直接结束等待。`MediaRange` 统一校验上下游字节区间，续传起点和文件长度须匹配。切听视频和兼容定位只在同一轨道对象内交接已读首片。分 P 和互动分支按播放页代次提交，切换成功时替换候选线路和实际档位。
- **高清双轨的例外（26.12.20）**。随包 32 位 IJK 可能在读取 MPD 时就报 `-10000/0`，此时音视频请求次数均为零。`DashPlaybackProxy.needsCompat()` 按进程位数选择入口。32 位直接用本地 HLS 清单，64 位先试 MPD，失败或缺轨时用同一对轨道再试一次兼容清单。`DashRoute.compat` 限制重试次数，兼容路径也失败才切回合流。
- `DashHlsPlaylist` 读取两路分片 MP4 的顶层 `sidx`，按各自时间基和字节范围生成播放列表。索引复用预热首片，按需补读至 256 KiB。清单只写回环相对路径，仍由单个 IJK 维持音视频时钟。定位后提前收到完成回调时，先核对跳转窗口、位置和剩余时长，再决定是否从目标位置切回合流。
- **DASH 兼容清单的时间轴（26.12.21）**。旧 IJK 对分片 HLS 执行原生定位会立即误报播完。续播和手动跳转按目标所在的视频分片重建清单，音频选择距离视频起点最近的分片边界。跳转可能提前不到一个视频分片。IJK 返回剩余时长和相对位置，`dashStartMs` 加回已跳过时长，进度条、弹幕和历史使用全片时间。MPD 原生定位失败先重试双轨兼容清单。
- **点播显示面交接（26.12.26）**。兼容清单定位、换片和重试会在同一个 Surface 上换播放器。旧播放器的 `stop` 返回后，MediaCodec 仍可能持有显示面。`PlayerSurfaceHandoff` 在主线程登记后台释放，全部完成后让最后一次播放请求调用 `surfaceBinder.await()`。每次释放最多等待 600 毫秒，完成、超时和销毁相撞时仅交接一次。首次起播直接等显示面，听视频直接准备音轨。
- **片尾重播（26.12.26）**。播放键、双击和媒体播放键经 `playerResume(fromUser = true)` 处理。点播以完播回调或末尾 250ms 为重播依据，在重建兼容清单之前清除 `finishWatching` 并对齐进度到零。从片尾向前拖动时也要解除完播状态，按用户选的位置恢复进度记录和亮屏。音频焦点恢复与回到前台沿用原位置。
- **点播缓存（26.12.21）**。随包 32 位 IJK 的 `max-buffer-size` 最大为 15 MiB。回环代理对 DASH 视频轨及合流 MP4 另开 30 MiB 磁盘环形预读窗口，按至多 2 MiB 的 Range 滚动填充，边读边播。缓存出错时按已交付字节续传，关闭代理时释放临时文件。CDN 吞吐只计上游读取时间。
- **DASH 1080P60 硬解调度（26.12.27）**。自动选流、预热命中和手动切流都把实际档位与编码传给 `DashRoutingPolicy.decoderOptions`。仅对实际档位 116 覆盖默认参数。32 位进程请求 AVC（7）硬解时设 `mediacodec-sync=0` 分线程送入和取出数据，旧内核设 `framedrop=3`，ARMv7 开启 `rebili-avc-pace` 后最多连续早丢 1 帧。IJK 在准备阶段读取该选项，因此从 1 倍起播再切倍速也能追帧，1 倍时同样可能跳帧。其他硬解组合设 `mediacodec-sync=1`、`framedrop=0`。用 `DashPlaybackProxy.needsCompat()` 判断进程位数，ARM64 播放失败后切到兼容清单仍走原调度。选软解时设 `framedrop=1`。策略在 `prepareAsync` 前按硬解偏好选定，实际解码器以性能面板为准。验证时同时检查视频输出是否还在更新及音画时钟差趋势。
- **ARMv7 AVC 倍速追帧（26.12.27）**。硬解实际启用时，显示等待按媒体时长除以播放倍率。AVC 送入 MediaCodec 前检查 NAL 类型，1.9 倍起主动跳过非参考切片，其他倍速在临近显示或已落后时才筛帧。超过 1.05 倍且落后超过 130 毫秒时，若队列中已确认同一段内有可独立解码的 IDR，可跳过它前面一段迟到画面，最多 750 毫秒。遇到参数集变更、附加数据、无法解析的包或新的播放段就停止预检。音频仍驱动主时钟，1 倍继续使用微调。补丁和重建方法见 [构建说明](agents/build.md#原生库)。
- **DASH 音频跟随画面（26.12.23）**。32 位 AVC 1080P60 确认走 MediaCodec 硬解后，在前台 1 倍速播放时复用 250ms 进度轮询。IJK 仍以音频为主时钟，`DashAudioFollower` 用 `avDiff`（视频减音频，秒）反馈给启用 SoundTouch 的 `setSpeed`。视频连续两次落后至少 65ms 才纠偏，内核倍率最低 0.90，连续两次落后不超过 15ms 后恢复 1 倍。暂停、缓冲、定位及后台播放时退出纠偏，长按和手动倍速优先。
- **播放性能报告（26.12.26）**。调试包的 `PlayerPerformanceBoard` 在看板展开时按实际解码器、渲染路径和用户倍率分组，记录 IJK 设定倍率、全片位置和单调时间。每秒约一次，保留最近 900 条。`PlayerPerfClock` 只用连续播放段的进度增量和经过时间计算实测倍率，暂停、缓冲、跳转、切倍速及结束均中断计时。PSS 每 5 秒由后台线程采集，导出在后台格式化采样快照。

- **错误码从哪个位传来**：`IjkMediaPlayer` 出错走 `onErrorListener(what, extra)`，实测日志「错误码：-10000 附加：0」——**-10000 在 `what` 位、`extra` 是 0**（老代码把 `what` 当“错误码”打印，用户反馈里那串数字就是这么来的）。IJK 也可能把它塞进 `extra`，所以 `player/PlayerErrorPolicy.kt` 的 `classify` 两个位置都判：`what == -10000 || extra == -10000` 都归 `SOURCE_REJECTED`。判错位置的代价是文案掉进「播放器遇到了错误」，白丢「换条线路通常就能放」这条最有用的信息。
- **-10000 不等于“没抓到链接”**：反馈里用户说「有时可以通过多次尝试播放解决」，说明地址是有的，只是发出去之后源端不回数据（脏节点 / 过期 / 被拒）。真正“没有地址”是另一回事——那种情况在 `startPrepare(url)` 就拦下了，根本不交给 IJK。
- **拿同一条地址重建播放器没用**：`retryAfterPlayerError()` 是 `release → createIjkPlayerOrBail → setDisplay`，地址没变、节点还是同一个，重建多少次都还是失败。救法只有**重新调 `PlayerApi.getVideo` 换一次 CDN 分配**（`autoRetryAfterPlayerError`），所以重新取流前必须把这套参数补齐：`aid / cid / qn / pagenames / cids / currentPageIndex / title / mid / uploaderMid`；取回新地址后还要同步 `qnStrList / qnValueList`，否则清晰度面板还挂着旧档位。
- **空地址会被当成本地路径**：`isOnlineVideo` 的判据是 `waitingThirdPartySource || video_url!!.contains("http")`，空串既不是 null 也不含 `http`，于是走本地分支 `setDataSource("")`，直接吃一个 -10000。开播入口已收口成 `startPrepare(url)`：空白地址只记一条轮廓日志 + 直接进引导。
- **重试预算要能归还**：一集里报两次错就把预算扣光，后面的重试全没了；判据复用看门狗已有的「位置真的前进了 `STALL_RECOVERED_MS`」（`checkStall` 里那段），归还 `autoRetryUsed`；用户手动点「重试」也清零，否则点一下立刻又被弹回同一个弹窗。
- **引导里不给假选项**：直播没有「换清晰度」（地址来自直播接口排好的候选表，`switchLiveCandidate()` 才是等价动作），本地文件没有换档，单档视频换档还是同一个源。入口集合由 `PlayerErrorPolicy.guideActions(isOnline, isLive, qualityCount)` 统一决定，别在 Activity 里各判一遍。
- **诊断日志只留地址轮廓**：诊断串由 `PlayerErrorPolicy.describeContext(...)` 生成（kind / what / extra / online / live / scheme / host / 是否 PCDN / 清晰度 / 登录态），**不写 query 值、签名串、Cookie**——播放地址是带签名的临时凭据，写进日志等于把它交出去；`hostOf()` 会剥掉 userinfo 与端口。

- **26.12.02 补（反馈 #381）：光「重新取流」也不够——同一次 playurl 里就有备用线路，换线要排在重新取流前面**
- **反馈现场**：同一个视频连续 6 次 `-10000`（`kind=SOURCE_REJECTED`），诊断串里的 host 从头到尾都是 `upos-hz-mirrorakam.akamaized.net`、`qn=16`；首播 + 两次自动重试（每约 2s 一次）+ 用户手动三轮，全打在同一台。**判据：连续几次 SOURCE_REJECTED 的 host 一模一样，就说明重试逻辑没换线路**，别再往「是不是没取到地址」上查。
- **playurl 本来就给备用线路**：DASH 的 `video[]/audio[]`、durl 的 `durl[]`、番剧分段都给 `backup_url`；`PlayerApi` 解析时已经拿到（`backupUrls`），但原先只喂下载候选，**播放器侧没有这条通道**。现在三条链路都填 `PlayerData.videoUrlCandidates`，`buildTerminalPlayerIntent` 只在 `size() > 1` 时 `putStringArrayListExtra("url_candidates", ...)`——旧 Intent 没这张表时播放器拿到空表、行为退回原样，第三方链接 / 直播等入口不受影响。
- **阶梯**（用户口径）：第 1 次自动重试**先换备用线路**（不用再请求一次 playurl），第 2 次才**重新取流**并按「避开本次已判死的 host」挑线。选线全在 `player/PlayerLineFailoverPolicy.kt`（纯函数、可单测）：`pickNext` 跳过空串与已试项、优先非死 host、兜底未试项；`pickAfterRefetch` 跳过死 host，全命中退回 0。
- **死 host 只在 `SOURCE_REJECTED` 时记**：`NETWORK` 类可能只是本地断网，拉黑 host 会让恢复网络后也绕开它。死 host 只在**本次播放内**有效：切 P / 切清晰度 / 跳互动节点会清空「已试集合」，但保留死 host。
- **换线前先探测，且探测不判生死**：`Range: bytes=0-0` 各取 1 字节、超时 2.5s、最多探 2 条；**探测请求头必须与真正播放同一份**（`PlayerActivity.headersFor(url)`，`MPPrepare` 已改用它）——少一个 `Referer` 会把 403 误判成节点坏。探测失败只当「这条慢」，仍可在重新取流时被选中；只有播放器自己报 `SOURCE_REJECTED` 才进死 host 表。
- **host 别用 `java.net.URI` 取**：playurl 直链的 query 带未转义字符时它会抛异常，于是同一台机器被判成两个 host、死线路记忆失效；`PlayerLineFailoverPolicy.hostOf` 只做字符串切分（小写、剥 userinfo 与端口）。

### 7.85 软件增益：百分比 ≠ 幅度，按分贝摊开才听得出（26.11.30）

- **症状**：短视频底栏「音量加/减」每点一次都弹「音量：N%」，数字也确实在变，声音大小却听不出来（控制台 #326），用户自然判断成「按钮坏了」。
- **算术**：把 `percent / 100` 直接当采样幅度时，5% 一档只有 `20·log10(0.95) ≈ 0.45 dB`；手表小扬声器上人耳要 2~3 dB 才明显。所以「听不出」多半不是链路断，而是每档步子太小。
- **修法**：`PlayerVolumePolicy.percentToGain` 按 `DYNAMIC_RANGE_DB = 24f` 等分 dB（`10^(-24·(100-p)/100/20)`），0% 单独返回 `0f` 保住「0% 才是真静音」；`gainToPercent` 必须同时写成反函数（`20·log10(gain)`），否则回显滑条会跳格；粗调步长取 10% ⇒ 一档 ≈ 2.4 dB。
- **原生链路本身不丢音量**：`outputs/ijk-src/ijkmedia/ijksdl/android/ijksdl_aout_android_audiotrack.c` 的 `aout_set_volume` 已挂到 `aout->set_volume`，音频线程每轮 `need_set_volume` 都调 `SDL_Android_AudioTrack_set_volume`（→ `AudioTrack.setStereoVolume`）；OpenSL 同构。怀疑「setVolume 是空实现」时先看这两处，别猜。
- **换曲线必须迁移旧存档**：同一个百分比在新旧曲线下响度差很多（旧 40% 是 -8 dB，新曲线要 67% 才是 -8 dB）。存档读取统一走 `player/PlayerVolumeStore.kt`，它在版本戳 `player_volume_gain_curve_version` 落后时按 `PlayerVolumePolicy.migrateLinearPercent` 写回响度相同的值；以后任何「读 `player_volume_gain_percent`」的地方都要走它，别直接 `getInt`。
- **另一种静默无效果**：开了「短视频音量调系统音量」后走 `AudioManager.setStreamVolume`，个别 ROM（勿扰策略生效时）会静默吞掉——不抛异常、读回还是旧值，界面却照旧显示新百分比。凡要求「响度真的变了」的入口，设完都该 `getStreamVolume` 读回校验，不符就退到 App 内增益（`ShortVideoPlayerActivity.systemVolumeBlocked`）。

### 7.86 带头部的适配器：notifyItem\* 要传适配器下标，不是数据下标（26.12.01）

- **症状**：推荐页下拉刷新后，新一批卡片被挤到「回到上一批」卡片（顶部行）**上方**，必须往上滚才看得见（控制台反馈 #349）；用户补充的一句是关键判据——「打开回到上一批会，关闭不会」，即**只有带顶部行时才错位**。
- **根因**：`VideoCardAdapter` 有顶部行时 `getItemCount()` 返回 `cards + 1`、卡片从适配器第 1 项起，而页面手里拿的是 `videoCardList` 的数据下标。`RecommendActivity` 直接 `notifyItemRangeInserted(cardIndex, n)`，于是新行被插到第 0 项（顶部行之前）；RecyclerView 沿用原来可见项的锚点，观感就是列表被整体往前推了一屏。
- **规矩**：换算收进适配器——`adapterPositionOfCard(cardIndex)` / `notifyCardsInserted(firstCardIndex, count)` / `notifyCardRemoved(cardIndex)`，纯函数本体在 `util/view/TopRowOffsetPolicy.kt`（两个方向互逆，带 JVM 单测）。**页面只报数据下标，永远不自己按 `hasTopRow` 手动加一**；以后任何 adapter 加 header / 顶部行都照此收口。
- **刷新回顶要显式做**：范围通知不保证锚点落回顶部，刷新路径在「这批数据上屏 + 顶部行归位（`syncRestoreRow()`）」之后补一次 `scrollToPosition(0)`；**翻页路径绝不能调**，否则用户正往下滑时会被拽回顶部。
- **一眼识别的信号**：同一个类里同时存在 `getItemCount()` 的 `+ 1` 与 `onBindViewHolder` 里的下标减一，就说明「适配器下标 ≠ 数据下标」，所有 `notifyItem\*` 调用点都要审一遍。

### 7.87 收藏要按「对象类型」选接口：动态的 id 不是 cvid（26.12.01）

- **症状**：图文 / 动态详情页点收藏必定「收藏失败」（控制台反馈 #348「无法收藏动态 点击收藏显示收藏失败」），而同一排的点赞、投币都正常，用户也不是未登录（未登录会先提示「还没有登录喵~」）。
- **根因**：`x/article/favorites/add|del` 的 `id` 参数要的是**文章 cvid**（快照 `bilibili-API/docs/article/action.md`）。图文动态的 `article.id` 是动态号——`OpusApi.analyzeOldStyleDynamic` 取的是 `basic.rid_str`，`comment_type=17` 时它就是动态号。拿动态号当 cvid 传，接口只会返回失败码，于是永远弹「收藏失败」。
- **规矩**：`adapter/article/OpusContentAdapter.kt` 里每个动作按钮都要先看 `article.commentType`——**12 = 专栏，其它 = 动态**，两条链路的接口完全不同：点赞是 `ArticleApi.like` / `OpusApi.likeOpus`，收藏是 `ArticleApi.favorite` / `OpusApi.favoriteOpus`。新增按钮照这个分流写，别直接调专栏接口（点赞早就分流了，收藏这一处漏了半年）。
- **动态收藏的接口口径**：POST `x/community/cosmo/interface/simple_action?csrf=<csrf>`，body 为 `{"entity":{"object_id_str":"<动态号>","type":{"biz":2}},"action":3|4}`（3 = 收藏、4 = 取消收藏），解析响应的 `code`。**这条接口不在 `bilibili-API/` 公开快照里**（快照 `docs/dynamic/action.md` 只有点赞 / 删除 / 置顶），实现参照第三方开源客户端 PiliPlus 的公开代码（`lib/http/fav.dart` 的 `communityAction`、`lib/pages/article/controller.dart` 的 `onFav` 分流），与本仓库既有的 PiliPlus 对照结论一致。
- **判据**：收藏按钮显不显示来自图文接口的 `module_stat.favorite.forbidden/hidden`（`model/Stats.java` 的 `fav_disabled`）。**用户能点到按钮却操作失败，是接口选错，不是权限、登录或风控问题**——先查这条链路上调的是哪个接口、参数要的是 cvid 还是动态号。

### 7.88 APP 首页推荐流：时长藏在嵌套 player_args 里，顶层没有 duration（26.12.01）

- **症状**：推荐页隔几张卡片就有一张封面右下角没有时长角标，而「视频第二级推荐页」张张都有（控制台反馈 #352「推荐见面每隔两个视频就会有一个视频右下角没有时长显示」、#351）。看着像开关没开，其实开关是全页面统一的，关掉是**全部**卡片都没有。
- **根因**：推荐页有两个源——`activity/video/RecommendActivity.kt:269` 用 `RecommendSourcePolicy.resolve(AppRecommendApi.hasCredential())` 选一个；网页源 `api/RecommendApi.java:79-109` 拿 `x/web-interface/wbi/index/top/feed/rcmd`，卡片**顶层**自带 `duration`（数值秒）；APP 源 `api/AppRecommendApi.java:97-151` 拿竖屏 feed，条目**顶层压根没有时长**——实测快照 `bilibili-API/docs/video/recommend.md:1768-1773` 里时长在嵌套 `player_args`（`{"aid":…,"cid":…,"type":"av","duration":80}`，数值秒），另有排版好的 `cover_right_text`（`"1:20"`，同文件 :1854-1855；直播条目给的是「直播中」这类非时长文案）。`parseItems` 原先只照顶层取，取不到得 0，`adapter/video/VideoCardHolder.kt:228-244` 又判 `seconds > 0L` 才画角标，于是整张卡的角标 GONE。
- **规矩**：时长口径统一由 `util/DurationText.kt` 的 `secondsOf(json)` 兜，现在是三级回落：顶层 `KEYS`（duration / duration_text / length）→ 嵌套 `player_args` 里的同样三个键 → 顶层 `cover_right_text` 文案（交给 `parse`，认不出的返回 0）→ 0。**调用方只递原始 JSON，不许自己读字段**；一条数据里 `duration` 是 0 不算「有值」，要继续往下回落。
- **判据**：「隔几张才少一张」永远不是设置问题（开关是整页生效的），是取数问题——先查那个源的原始响应里时长到底在哪个字段。

### 7.89 延迟 Fragment 提交要检查 isStateSaved，恢复时按锚点补渲染（26.12.01）

- **症状**：短视频右侧详情 / 评论 / 推荐三页同时报 `Can not perform this action after onSaveInstanceState`（控制台 #370），子页面挂不上。
- **根因**：`ShortVideoDetailPageFragment` 为主线程让帧而延迟调用 `commitNow()`，但延迟期间宿主可能已经 `onSaveInstanceState`；catch 只记日志，会丢掉这一次渲染。
- **规矩**：同步提交前检查 `childFragmentManager.isStateSaved`；保存期间不提交，也不把 `renderedAid` 写成新值。锚点仍保留，由 `onResume` 的既有调度补渲染。判据统一在 `ShortVideoDetailRenderPolicy.shouldCommit`，并覆盖「恢复允许、同 aid 不重建」。
- **不要用 `commitAllowingStateLoss` 绕过**：它会把未提交的内容丢在状态存档之外；这里已有恢复入口，延后一拍即可，不需要牺牲状态一致性。

### 7.90 「用户意图」与「下发增益」必须分开：系统音量模式钉满会污染存档（26.12.01）

- **症状**：短视频里把音量调到某档，右滑进详情页再滑回来，声音明显比调好的响，而提示条上的数值没变（控制台 #373「与调节音量数值不符」）。
- **先排除的**：`ViewPager.onPageSelected` → `pauseForShellSwipe` / `resumeAfterShellSwipe` → `PageHolder.pause/resume` 整条往返链路**一个音量写点都没有**；`pager.offscreenPageLimit = shellAdapter.count` 让四页常驻，往返不回收 holder、不重建播放器，`onPrepared` 里那次 `applyStoredVolumeGain()` 根本不重跑。所以「变响」不是往返直接改的，是**存档已经被之前的按键改坏**，往返只是把坏值兑现出来。
- **根因**：`applyVolumeGain(percent)` 同时干两件事——下发增益、把 `volumeGainPercent` 记成用户意图。系统音量模式下 `applyStoredVolumeGain` 为避免「系统 100% × App 40%」的双重衰减会下发 `MAX_PERCENT`，于是字段也被钉成 100（存档没动）；随后 `changeSystemVolume` 的 blocked 回退从这个 100 起算一档并 `PlayerVolumeStore.storePercent` **落盘**，用户原值 30% 就被写成 90/100。之后任何一次重建（换条 / 回收 / 切清晰度）读到存档就接近满格，而界面显示的是系统档位百分比——「与数值不符」就是这两个标度被混在一起。
- **规矩**：「该下发的值」与「用户意图」分开——`gainToSend()` 按当前模式决定下发多少（系统模式 `MAX_PERCENT`，其余 `volumeGainPercent`），`applyVolumeGain` 只调 `playerBridge.setVolume`、**不改字段**；只有用户按键（`changeVolume`）与读存档（`applyStoredVolumeGain`）能写 `volumeGainPercent`。
- **跨标度补偿从「用户看到的数」起算**：系统档位 → 百分比用 `PlayerVolumePolicy.streamPercent`，补偿起点用 `blockedFallbackBase(applied, max, fallbackPercent)`；档位不可用（上限 ≤0，或系统那头已是 0）才退回存档值。从 App 增益存档起算会出现「显示 87%、一按跳到 100%」。
- **`setVolume` 打空不留痕**：`IjkPlayerBridge.setVolume` 对 `mediaPlayer == null` 静默丢弃，且没有补发机制——onPrepared 那一次没打上就永远停在 ijk 默认 1.0（满格）。所以 `play()` / `resume()` / `setActive(true)` 每次真正开始出声都 `reapplyVolumeGain()` 幂等补发一次。
- **判据**：凡是「同一个字段既当显示值又当持久值」的地方，只要有一条分支按模式改了显示值，就会污染持久值——先找那条分支。

### 7.91 `font_size: 0` 是「跟随默认字号」，不是 0 号字（26.12.02）

- **症状**：反馈 #379「长文本动态无法显示」——动态「圓周率」的作者行、标题、收藏卡都在，**正文区一片空白**；同一 App 里其它动态、专栏正文显示正常。
- **复现**：模拟器 `am start -a android.intent.action.VIEW -d "https://www.bilibili.com/opus/1276451820720357384"` 进 `OpusInfoActivity`，`dumpsys activity top` 里正文 `MaterialTextView app:id/textView 12,204-372,207`——**布局高度 3px**，而 13sp 在 320dpi 下约 26px。控件存在、`text` 就是那串 π，属于「内容在、画不出来」。
- **根因**：该动态 `opus/detail` 只有一个 TEXT 段、单个 WORD 节点，`words` 长度 34307、**`font_size: 0`**。`OpusParagraph.analyzeText` 原来是 `int fontSize = word.optInt("font_size", 17); if (fontSize != 17) setSpan(new RelativeSizeSpan(fontSize / 17f))`——0 不等于 17，于是 `RelativeSizeSpan(0f)`，**每个字形 size 与 advance 都是 0**，三万多字符全塞进一行、行高约 0。B 站把 0 当作「跟随默认字号」，我们把它当成了 0 号字。
- **规矩**：`font_size` 缺失、0、负数一律按默认字号处理，判定集中在纯函数 `OpusParagraph.fontSizeScale(int)`（`fontSize <= 0 || fontSize == FONT_SIZE_BILI_DEFAULT` → `1.0f`，否则按比例缩放）；`analyzeText` 只在 `fontScale != 1.0f` 时才挂 span。抽成纯函数是为了能在没有 Robolectric 的 JVM 单测里直接验（构造 `SpannableStringBuilder` / `RelativeSizeSpan` 会抛 `Stub!`）。
- **顺手别踩的两个**：①这串「不可断行」的超长文本**不需要**额外截断——测量本身没问题，3px 完全由 0 号字造成；②同一节点的 `color` 常是 `var(--Ga9, #2F3238)` / `rgba(...)` 这类 CSS 变量串，现有实现只认 `#` 开头，**刻意保持忽略**（另给了 `dark_color`，只认 color 会在深色主题下把正文画成看不见）；要正确上色得按主题在 `color` / `dark_color` 之间选，属于单独一项。
- **判据**：凡是「接口给的数值 → 直接当缩放/尺寸系数」的地方，先问一句「0 或缺失在这套数据里表示什么」。B 站正文样式字段普遍用 0 表示「不指定」，把它当真实值会得到尺寸 0 的隐形块。
- **验证**：修复后同一控件变成 `12,204-372,43110`（高 42906px），截图可见正文正常排版；`app/src/test/java/com/RobinNotBad/BiliClient/model/OpusParagraphFontSizeTest.java` 4 例锁住 0 / 负数 / 17 / 24 四种输入。

### 7.92 文章正文只有一条 TextView 通道，块级语义在适配器被拍平（26.12.02）

- **症状**：图文动态 / 专栏里的标题、列表、代码、引用，看起来都是「一样大的灰字」。有序列表整块挤在一个 `TextView` 里用换行分隔，换行第二行顶到屏幕最左边；代码块没有等宽也没有底色。
- **事实**：全仓**没有正文 WebView**（`grep WebView` 的 52 处全在 `CaptchaWebViewActivity` 登录验证码）。`app/src/main/java/com/RobinNotBad/BiliClient/adapter/article/OpusContentAdapter.kt:159-160` 除图片/分割线/投票/视频/链接卡外，**TEXT / HEADING / LIST / CODE / BLOCKQUOTE 全部 inflate 同一个 `R.layout.cell_article_textview`**。
- **解析层其实保住了结构**：`OpusParagraph` 能区分 `para_type`（1 文字 / 2 图片 / 3 分割线 / 4 引用 / 5 列表 / 6 链接卡 / 7 代码 / 8 标题 / 99 嵌套），列表项带 `order` 与 `level`，段落带 `font_size` / `format.indent`。**丢的是「用起来」这一步**：`analyzeList` 只输出 `"N. "` / `"· "` 前缀，`item.level` 从不读取；`analyzeCode` 把 `code.content` 当普通文字返回。
- **两个已知反例（都是「整块消失」）**：① `voteId == 0` 的链接卡在 `OpusContentAdapter.kt:462-464` 直接 `visibility = GONE`——真实数据里 `LINK_CARD_TYPE_COMMON` 与 `LINK_CARD_TYPE_EVA3_TOY` 属于此类，正文出现断口；② `TYPE_VIDEO`（:425-426）与 `TYPE_ARTICLE`（:428-429）是空实现，且没有解析器产出这两个 type（死分支）。
- **HTML 兜底通道另有损**：`ArticleHtmlConverter` 对 `<li>` 不出符号（同一篇官方 38 个带符号项 → 我们 0 个）；代码正文在 `<pre codecontent="…">` 的**属性**里（`<code>` 是空的），读文本节点拿不到；`<figcaption>` 常为空，真图注在紧随的 `p.pgc-img-caption` 里，会被当正文段。
- **官方网页的基线（量过，别过度设计）**：708px 一列、`p` 17px/行高 29px（1.7）、`h1` 19px + `font-weight 500`（只比正文大 2px）、`li` 17px/29px 且符号自绘、`pre` 12px 等宽浅底。**官方靠的是窄栏 + 大行高 + 弱块级强调，不是富文本。**
- **判据**：文章型内容的补强优先做「把已有结构信息用到布局上」（行距、列表缩进、代码等宽、链接卡不消失），不要一上来引入 WebView 或富文本渲染器；任何新增留白先按 300×300 方屏与一屏圆屏算能放几行。完整审计与优先级清单见 [`docs/review/opus-article-layout-audit-2026-12-02.md`](review/opus-article-layout-audit-2026-12-02.md)。
- **已落地（26.12.02）**：P0 三项已实施，行距按用户要求不动。①列表：`OpusParagraph.expandListParagraphs` 把 `para_type=5` 逐项拆成 `TYPE_LIST` 段落，`children` 的 level 按 `max(1, level)`、孙项 `+1`，序号取自 `listStyle`（1 有序 / 2 无序）；适配器 `withListIndent` 挂 `LeadingMarginSpan.Standard(dp2px(12*level), dp2px(12*(level+1)))` 做悬挂缩进。②代码：新布局 `cell_article_code.xml`（描边圆角卡 + HorizontalScrollView + 11sp monospace），`TYPE_CODE` 分支 `trim('\n','\r')` 后展示；代码正文一直在 `code.content`，`analyzeCode` 早就读到了，缺的只是渲染。③链接卡：`voteId == 0` 不再 `GONE`，由 `getItemViewType` 重映射成 `TYPE_LINK_CARD_TEXT`，降级为一行「卡片 · 标题」并可点开 `linkUrl`。HTML 兜底通道同时补了 `ul/ol/li` 前缀与按层缩进、`pre[codecontent]` 的代码正文（`decodeEntities` 解两遍，含 `&amp;quot;`）。设备实测见 [`docs/review/fix-progress.md`](review/fix-progress.md) 26.12.02 那条。

### 7.93 默认搜索热词带「·16小时前更新」后缀：提示可以原样显示，搜索与历史不能原样用（26.12.03）

- **症状**：搜索框占位词显示成「韭菜实验室·16小时前更新」，此时直接点搜索（或输入为空回车、搜索关键字取默认内容）搜的是**整串**，搜索历史里也记成整串，结果当然是空的。
- **后缀不是我们拼的**：`SearchApi.getDefaultSearchContent()` 取 `x/web-interface/wbi/search/default` 的 `data.show_name`；这个字段是**给人看的热词**，UP 主类热词会带「·N小时前更新」尾巴（实测形态以用户截图为准：`韭菜实验室·16小时前更新`）。全仓没有任何拼接这段后缀的代码，所以修在消费处，别去想「是不是我们加了时间」。
- **两处都在原样用**：`SearchActivity.kt:116-129` 拿到后只 `keywordInput.hint = defaultSearchContent`（这步是对的），但 `searchKeyword` 的 `var keyword = str`（`:489`）与「输入为空回落默认内容」那段（`:515-522`）都把它当关键词整段用，于是既拿去做搜索又进 `searchHistory`（`:554-583`）。
- **清洗只削结尾**：`util/SearchKeywordCleaner.clean(text)` 的 `RECENT_UPDATE_SUFFIX` 要求「中点 + 时间 + 前 + 更新」出现在**串尾**，中点收 `U+00B7 / U+30FB / U+2022 / U+2027 / U+2219`，单位收 秒/秒钟/分/分钟/小时/天/周/星期/月/个月/年，数字与单位之间允许空格。**不要用「取最后一个中点的前面」那种粗切**：UP 主昵称本身带中点（`A·B`）、也可能以「更新」结尾，粗切会切掉真名或整串不动。
- **占位提示保持原样**：`·16小时前更新` 对用户是「这条热词多新」的信息，只清洗真正参与搜索与历史的那一份。清洗后若为空，按「没输入内容」处理，别再拿一串时间描述去搜。
- **单测**：`SearchKeywordCleanerTest`（11 例）钉住各时间单位、五种中点、首尾空白、昵称带中点不动、以「更新」结尾但不是时间不动、后缀不在结尾不动、整串就是后缀与空输入。

### 7.94 消息里的动态条目：`subject_id` 不是 opus id，跳转目标必须从 `uri` / `native_uri` 取（26.12.03，反馈 #390）

- **症状**：消息 →「回复我的」（「点赞」同样）里，来自动态的那条点「详情」进 `OpusInfoActivity` 后显示「[动态不存在]」、时间显示「1970年01月01日 08:1x」；来自视频 / 专栏的条目正常。
- **不是没跳，是跳错了 id**：`adapter/message/NoticeHolder.kt` 的动态分支一直是 `enterDynamicDetailPage(context, message.subjectId, …)`，而 `subjectId` 在回复流取 `item.subject_id`、在点赞流取 `item.item_id`。实测那条 `business_id=11` 的条目 `subject_id = 417252076`，`uri = https://www.bilibili.com/opus/1276322555067629569`、`native_uri` 里 `enterUri = bilibili://opus/detail/1276322555067629569`——**417252076 是这条动态的评论主体 oid（`opus/detail` 回 `item.basic.comment_id_str=417252076`、`comment_type=11`），19 位那个才是 opus id**。拿 9 位旧 id 去查 `opus/detail`，服务端 `code=0` 但 `data.item` 不存在、`fallback.id="0"`，于是 `api/OpusApi.java:89-92` 判成 `TYPE_DYNAMIC_OLD_STYLE`，`:519-522` 再把 `content` 写成「[动态不存在]」、`pubTime` 留空 → 1970。
- **同一个 `business_id` 在不同流里语义还不一致**：`x/msgfeed/reply` 里 `business_id=17`、`type=dynamic` 的条目，`subject_id` 与 `uri` 里的 opus id **同值**（这种本来就能打开）；`business_id=11`、`type=reply` 的条目就是上面那种「subject_id 是评论 oid」；`x/msgfeed/at` 里同类条目又给 `t.bilibili.com/{id}` 形状的旧 id。**所以不能按 `business_id` 决定取哪个字段，只能按链接解析。**
- **规矩**：消息卡片的跳转目标一律先用 `util/MessageJumpTarget.resolve(uri, native_uri, subjectId, itemType, businessId)`——先解析 `uri`，认不出再解析 `native_uri`，两者都认不出才退回按 `subjectId` + `businessId` 猜（与修前口径一致）。动态评论的 `native_uri` 形如 `bilibili://comment/detail/11/{oid}/{rpid}/?…&enterUri=bilibili://opus/detail/{opus id}`，**必须先取 `enterUri` 再看路径里的数字**，否则拿到的还是 oid。绝不从链接里随手抓一个数字当 id。
- **实现**：`api/MessageApi.java` 三个解析入口（`getLikeMsg` :204-205 / `getReplyMsg` :317-318 / `getAtMsg` :475-476）把 `uri`、`native_uri` 存进 `model/MessageCard.java:30-33` 新增的 `jumpUri` / `jumpNativeUri`；`NoticeHolder.kt:120-143` 在 `OptionalFeatures.openOptionalMessage` 之后、原有 `businessId` / `getType` 分支之前插入「链接优先」分支，认得出就跳并 `return`，认不出照旧走老逻辑——**视频、专栏、@ 的既有行为一行没变**。
- **点赞流的 `seekReply` 必须给 -1**：点赞条目没有「第几条回复」这回事，沿用回复流的 `sourceId` / `rootId` 会让详情页滚到一条不相干的评论。
- **单测**：`app/src/test/java/com/RobinNotBad/BiliClient/util/MessageJumpTargetTest.kt` 11 例锁住上面每一条（含最容易回归的「enterUri 压过 comment/detail 里的 oid」）。
- **判据**：凡是「接口里有个 id 字段，就直接拿它当详情页 id」的地方，先问一句「这个 id 是哪一层的主体」。B 站消息流里 `subject_id` / `item_id` 表示「被回复 / 被点赞的那个东西的 oid」，而客户端详情页要的是`动态 id`，两者不是一回事，链接才是接口自己给的权威答案。
- **附带**：`x/msgfeed/like` 的动态条目本机这一页没抓到样本（12 条全是 `video` / `danmu`），点赞流按同一套链接解析兜住，不额外假设字段位置。

### 7.95 电影页搜索必须走 `media_ft` 并按 `season_type` 过滤（26.12.05 修）

- 视频、番剧和电影的结果列表共用 `SearchPageLoader`。自动续页不另起搜索，按实际返回页提交页码；主线程提交结果、补充卡片或失败状态前再次校验关键词与请求代次。联想建议不走这条链路。
- **症状**：电影页里搜索，结果全是番剧、电视剧。根因不在接口，在页面复用——`activity/video/MovieActivity.kt` 只是 `BangumiActivity` 的一层子类（只覆写 `seasonType`），搜索页签用的也是同一个 `SearchBangumiFragment`，而那个 Fragment 把搜索类型写死成 `media_bangumi`。
- **类型由页面侧决定，不在 Fragment 里写死**：`activity/video/BangumiActivity.kt` 新增 `protected open val searchType: String`（番剧取 `SearchBangumiFragment.TYPE_BANGUMI`、电影取 `TYPE_MOVIE`），`ensureSearchTab()` 调 `SearchBangumiFragment.newInstance(searchType)`，类型经 `arguments` 传进去。以后要加「纪录片页」只覆写 `searchType` + `seasonType`，别再复制一份 Fragment。
- **影视接口条目的 `type` 仍是 `media_ft`，别拿它判影视类型**：`SearchApi.searchType(keyword, page, "media_ft")` 的 `data.result` 是裸 `JSONArray`，每条 `type="media_ft"`，真正区分类型的是 `season_type`（电影 2 / 番剧 1 / 纪录片 3 / 国创 4 / 电视剧 5 / 综艺 7，对应 `BangumiIndexApi.SEASON_TYPE_*`）。「只留电影」按 `season_type == BangumiIndexApi.SEASON_TYPE_MOVIE` 筛，字段缺失时才退用 `season_type_name == "电影"`（`SearchApi.isMovieEntry`）。
- **卡片仍按 `media_bangumi` 建**：`getBangumiFromSearchResult(..., moviesOnly = true)` 只做筛选，不改 `VideoCard.type`——`adapter/video/VideoCardHolder.kt:115-141` 的点击分支靠这个字段走 `enterVideoDetailPage(..., "media")`，`aid` 里装的仍是 `media_id`，电影详情页与番剧同一条路。**别为了「忠于接口」把 type 改成 `media_ft`**：那个分支不存在，卡片会点不动。
- **筛完的页可能是空的，不能就此判「到底」**：影视接口一页 20 条里常常只有几条是电影，全被筛掉的页会走到原来 `list.isEmpty()` 就 `bottom = true` 的分支，表现为「搜到一半突然没有更多」。现在由 `util/SearchPaging.kt` 三个纯函数定：`shouldAutoContinue`（本页没留下卡片就继续取下一页）、`hitAutoContinueLimit`（连续空页到 `MAX_AUTO_CONTINUE_PAGES = 20` 收手，防死循环）、`shouldMarkEnd`（真的没内容才置 `bottom`）。番剧页 `moviesOnly = false`，三个判断全退回原行为。
- **别拿 `numResults` 当「还剩多少」**：实测未登录抓影视搜索时它严重偏少（有的关键词直接 0），只能当参考，不能用来决定有没有更多。
- **私有条目只在番剧链路补**：`OptionalFeatures.appendBangumiSearchExtras` 只在 `moviesOnly = false` 且第一页时调用，电影页不掺私有内容。
- **单测**：`util/SearchPagingTest`（10 例）钉住「续翻 / 触顶 / 置底」的组合，`api/SearchApiTest` 四例钉住「只留 `season_type=2`」「`season_type_name` 兜底」「无类型信息丢弃」「旧入口不收窄」。

### 7.99 消息中心一键已读（26.12.05）

- **入口与结构**：`res/layout/activity_message.xml` 的 `mark_all_read_btn` 卡片插在 `setting_btn`（消息设置）前面，与那一格完全同构（icon + text + 右箭头），图标用 `icon_setting_shield_check`（有亮色版，双主题可用）。`MessageActivity.onCreate` 里挂 `promptMarkAllRead()`：弹 `TerminalDialog.confirm`，确认后走 `markAllRead()`。
- **三种口径不能混**（见 `docs/bilibili-api-notes.md` §23）：私信会话逐条 `PrivateMsgApi.updateAck`（真已读，`ack_seqno` 取会话 `max_seqno`，#281 已证明传 0 服务端不认，那条结论记在 `docs/review/fix-progress.md`）、系统通知 `MessageApi.acknowledgeSystem()`（真已读）、回复/赞/@ 只在重拉后用私信真值更新菜单本地角标（临时隐藏，**之后刷新会恢复**）。确认框和结果提示都如实说明三种口径——任何一处写成「全部已读」都是欺骗用户。
- **收尾必须 `loadSessions()`**：只把成功取得的服务端私信真值写入菜单角标，不预先清零。#794：`MessageReadSnapshot` 记录当前账号、代次和分类计数，未读判断不再依赖菜单角标。仅有系统通知也可置读；未知与未加载不能假称全零。个人会话的续页游标只取原始个人页，不能取混入粉丝团后的最老时间。失败按条计数，一条失败不中断整批；`markingAllRead` 只在确认之后的 `markAllRead()` 里置位，所以确认框阶段连点两次会叠两个确认框（待修，见 `docs/review/fix-progress.md` 的 P2-8）。
- **结果只发一条提示**：三条结果（`msg_read_result` / `msg_read_system_failed` / `msg_read_fake_cleared`）以前在同一帧连发，`MsgUtil.showMsg` 走 `EventBus.postSticky(SnackEvent)`，后一条会把前一条顶掉，用户只看得见最后那句；26.12.05 补丁把三条拼成一条再 `showMsgLong`，结论同步在 `docs/review/fix-progress.md`。
- **纯函数**：`PrivateMsgApi.markAllReadRequest(s)` / `markAllReadRequests(list)`（`AckRequest{talkerId, sessionType, ackSeqno}`，只挑未读且有游标者），`PrivateMsgMarkAllReadTest` 5 例。

### 7.100 动态详情页其实是 `OpusInfoActivity`：动态卡片的附加卡与底部入口要挂在 opus 正文适配器（26.12.05）

- **现象**：预约卡与抽奖入口做进 `DynamicInfoFragment` 之后，从动态列表点「详情」两者都不出现——预约卡只剩一行「卡片 · 标题」的降级文字，抽奖入口整块没有。
- **路由事实**：`util/TerminalContext.java:196-219` 的 `enterDynamicDetailPage` / `enterDynamicDetailPageForResult` 起的都是 `OpusInfoActivity`；`api/OpusApi.java` 的 `getOpus(long)` 把动态也标成 `Opus.TYPE_DYNAMIC`，正文由 `adapter/article/OpusContentAdapter.kt` 按 opus 段落渲染。`DynamicInfoFragment`（`activity/dynamic/DynamicInfoActivity`）只在 opus 页拉不到内容时作为回退入口，被 `activity/article/OpusInfoActivity.kt` 用到。
- **判据**：给「动态」加详情页专属 UI 前，先确认它落在 opus 页还是 dynamic 页；挂在 opus 侧的两个位置是末尾单元格（`cell_article_end` 的 `optionalFooter`）与链接卡单元格（正文里 `para_type=6` 那一段）。
- **别只看类型**：opus 适配器被动态与专栏共用，而专栏 cv 也带 `TYPE_DYNAMIC`，按 `type == TYPE_DYNAMIC` 判「这是动态」会去探测专栏；按 id 段（动态 id > 1e8）更稳。
- **容器复用的坑**：`ListView` 会把同一份视图复用给另一条动态，异步回调回来必须比对身份（私有侧用 view tag 记动态 id）再挂视图，否则 A 条的探测结果会挂到 B 条上；`isAttachedToWindow` 判不了这件事——复用中的视图一直是 attached。
- **教训**：改「详情页里为什么没有 X」这类问题，第一步不是看渲染代码，而是从入口函数（这里是 `TerminalContext`）把「点了以后到底起哪个 Activity」读出来；本项目里同一份内容有两个详情页（opus 与 dynamic），只按模型类型猜会挂错。

### 7.101 观看报告：本机会话日志 + 历史补档两路合并，三处口径必须对齐（26.12.06，26.12.12 重做）

- **结构**：纯函数层 `util/watch/`（`WatchRecord` 数据 + `WatchReportPolicy` 判定口径 + `advanceSession` 会话累计 + `WatchReport` 合并与汇总 + `WatchLogCodec` 编解码）、存储 `WatchLogStore`、补档 `api/WatchHistoryApi.java`、页面 `activity/user/WatchReportActivity.kt`（布局 `activity_watch_report.xml`，文案 `values/watch_report_strings.xml`）、明细页 `activity/user/WatchTimeActivity.kt`（布局 `activity_watch_time.xml`），两页共用 `WatchReportBaseActivity`。
- **写入点必须放在登录检查之前**：本地记录由 `PlayerActivity.recordLocalWatchNow()` 在 `maybeReportProgress()` / `reportProgressNow()` 里调用。**不能**塞进 `sendProgressReport()`——那条链路前面有 `canReportProgress()`，未登录（没有 csrf）时整段被挡掉，于是「纯本机统计」变成「必须登录才有」，页面在未登录时永远是空的。现在网络上报仍走原闸门，只有本地统计提前。
- **`HistoryApi.getHistory` 不能直接拿来算时长**：其 `card.progress` **只在 `business=pgc` 分支被赋值**（投稿视频恒为 0），且不保留 `author_mid`（报告要按 UP 聚合、还要用 mid 回填昵称）。所以补档另起 `WatchHistoryApi`（同接口、不同投影，先例是 `RecommendTasteApi`），**不改 `HistoryApi`**——那边的 `card.progress` 会被 `VideoCardHolder` 当续播位置用，替投稿填上会改续播行为。
- **番剧 `progress = -1` 是「已看完」，不是负一秒**：补档解析时按整段 `duration` 记秒数，否则「看完的番」在时长统计里会变成 0。
- **单次位置差要封顶**：会话累计用 `WatchReportPolicy.deltaSeconds`（上限 60 秒）。播放页每 15 秒（番剧 5 秒）上报一次，正常差值就是间隔本身；不封顶的话用户拖一次进度条就凭空多出几分钟观看时长。往回拖算 0、不算负。
- **合并口径是「本地优先、按 (身份, 天) 去重」**：`WatchReport.merge(local, history, offsetMs)` 先收本地全部，历史只补本地没有的同一视频同一天。身份取 `bvid → aid → 标题` 三级回退（`WatchRecord.identity`），天按**本地时区**的 `floorDiv(atMs + offset, 86400000)` 算——设备时钟被拨到 1970 之前时截断除法会把同一天算错，必须用 `Math.floorDiv`。
- **时钟被拨快的记录仍要计入**：`summarize` 只判 `atMs >= cutoff`，未来记录天然在线；分桶时 `Range.bucketIndex` 把越界索引夹到最后一格（`coerceIn`），所以「明天」的那条会落在最右一格而不是消失。
- **两页分工（26.12.12 重做）**：`WatchReportActivity` 是**报告页**（头条 / 节奏柱图 / 四个指标块 / UP / 最近在看 / 画像），`WatchTimeActivity` 是**逐格明细**（一行一格，直接写「X 小时 Y 分 · N 条」），从报告页柱图下的「逐格明细 →」进入。基类仍只做取数（本机会话日志 + 历史补档）、区间切换、算 `Summary` 再调子类 `render`；两个布局都 include `watch_range_bar.xml`，基类里 `findViewById` 对两者都成立。区间选择共用存档键 `watch_report_range`，在一页切了另一页跟着变。
- **为什么从「两页并列」改成「报告 + 明细」**：旧版把「时长」和「时段」拆成两个对等页面，用户得自己把两边的数在脑子里合并；新版一页给出结论（多久、比上档多还是少、高峰在哪、看完多少），只有「确切每一格多少」这种查数需求才进第二页。
- **`Summary` 的指标都在同一趟循环里算完**（26.12.12 新增）：`previousSeconds/previousCount` 取「紧邻的上一档」（`[cutoff - windowMs, cutoff)`）做环比；`activeDays` 按本地自然日去重；`hourly` 是**固定 24 格钟点分布**（与区间长短无关，7 天 / 30 天档也能说「高峰是 21–22 时」）；`peakHour` 取秒数最多的一格（并列取较早钟点）；`longest` 按秒数、并列取更近的一条；`recent` 按 `identity` 去重后取最新 5 条；`streakDays` 从今天（今天没看则从昨天）往前数连续自然日，**上限 30 天、跨区间**；`finishPercent` 的分子是 `finishedJudgedCount`（可判定里看完的），**不是** `finishedCount`——后者还包含「接口说看完了但没有总时长」的记录，拿它当分子会算出 >100%。
- **柱图在页面代码里建，不写死**：`renderBars` 每格做一根竖 `LinearLayout`（weight=1、gravity=bottom）里放一根按比例算高的 `View`；高度常量 `BARS_HEIGHT_DP` 必须与布局里 `watch_rhythm_bars` 的 `layout_height` 一致（52dp）。没数据的格子留 1.5dp 小墩子当基线，高峰柱用不透明主色、其余 60% 主色——全同色就看不出「哪根是高峰」。
- **使用时长是另一份本机日志（26.12.12）**：`util/usage/` 三件套——`AppUsage`（纯函数：小时落格 / 窗口汇总 / JSON 编解码）、`AppUsageStore`（SP 键 `app_usage_hours`，一小时一格、保留 40 天）、`AppUsageTracker`（`Application.ActivityLifecycleCallbacks` 数 started 的 Activity，前台计时）。装在 `BiliTerminal.onCreate` 的主进程段（错误进程在上面就 return 了，崩溃页那几十秒不算使用）。**计时用 `SystemClock.elapsedRealtime`**，不能用 `currentTimeMillis`（用户改表 / 网络校时会把差值算成负数或几小时）；前台每 60 秒结算并落盘、退到后台立刻结算，进程被杀最多丢 60 秒。**格子键是「本地整点」**（`floorDiv(atMs + offset, 1h)`，负数同样成立），因为 24 小时档要能切窗口，只按天存就算不出来；窗口取「最近 N 个整点（含当前这一小时）」，与观看报告的滚动窗口最多差一小时。
- **使用时长与观看时长的关系**：观看时长是使用时长的子集（真的在播 vs App 在前台）。但观看记录有历史补档、能早于使用时长的起点，所以 `WatchReportActivity.renderUsage` 在 `观看 > 使用` 时**不写占比**（会 >100%），改写成「使用时长刚开始统计，比实际偏小」。报告页某档没有观看记录但有使用时长时仍要渲染（`WatchReportBaseActivity.showsUsageWithoutWatch()`，只有报告页 true；逐格明细页 false，那里没有观看记录就是空态）。
- **报告页读使用时长前必须先 `AppUsageTracker.flushNow()`**（26.12.12 补）：前台计时每 60 秒才结算一次，若用户在启动后第一分钟内就进报告页，读到的内存缓存还是空的，卡片会整张不出现（真机反馈「加了统计但页面上找不到」就是这么来的）。`flushNow` = 结算当前这一场 + 落盘，幂等；`accumulate` 会把起点推到「已计入的整秒」，所以它和 60 秒 tick 不会把同一段时间算两遍。
- **区间是滚动窗口，且换档不重新联网**：`WatchReport.Range`（24 小时 / 7 天 / 30 天）按 `nowMs - windowMs` 取窗口，不是自然日 / 自然周；24 小时因此跨零点仍连续。合并后的记录留在页面的 `mergedRecords` 里，换档只重算 `summarize`（纯内存），**不重新拉历史**。选择存 `watch_report_range`，值存**枚举名**而不是序号——以后插入新档位时序号会整体错位，把用户的选择悄悄变成另一档；`Range.of` 对空值 / 不认识的值一律回落 `DEFAULT`（7 天）。
- **区间条用现成的 `SegmentedBarStyle`**：`applyTrack(bar)` 画玻璃轨道、`applyItem(item, selected)` 刷选中态、`installDrag(bar)` 给整条按住横扫切档，与筛选条 / 排序条同一套手感。三格顺序必须与 `RANGE_ORDER` 一致（按 `childIndex` 刷选中态），布局里加一格忘了同步就会选错档。
- **某一档为空时区间条不能跟着藏**：空态只隐藏各卡片，`watch_range_bar` 要保持可见，否则用户选了 24 小时而当天没看，就再也没法切回 30 天。
- **入口两处必须同步**：`MySpaceMenu.ITEMS` 与 `MySpaceConfig.ALL_ITEMS`（`MySpaceConfigTest.allItems_andMenuKeys_match` 守着），老用户存储里没有这个 key 时 `resolve` 会把它补到主列表末尾，不会重置自定义顺序。清单 `exported="false"` + `screenOrientation="locked"`，并在 `app/src/debug/AndroidManifest.xml` 补一条 `exported=true` + `DUMP`（漏了 `DebugActivityExportTest` 直接红）。
- **已知边界**：本地缓存（离线）播放走 `saveLocalProgressNow` 那条链路，不进进度上报，因此不计入观看报告；UP 昵称只从补档的 `author_name` 回填，取不到时显示「UP &lt;mid&gt;」，不为此单独联网查主页。

### 7.102 播放器双击判定只允许一条链路（26.12.08，反馈 #479）

- **症状**：双击快进 / 双击恢复缩放与单击显隐控制栏互相抢——双击被当成两次单击，或者要等一大截才响应；关掉「双击快进」后双击干脆不识别。
- **根因**：曾经有两条判定链路——`PlayerActivity.clickUI()` 用 `timestamp_click` 自己算时间差，`GestureDetector` 又判一次 `onDoubleTap`。两条链路消费同一个触摸序列、窗口对不上，谁先拿走谁赢。
- **现在的唯一链路**：`PlayerActivity.doubleTapGestureDetector` 无条件创建，`clickUI()` 只收放控制栏。`scheduleDoubleTapAction` 在第二次按下时记住动作和系统双击窗口的截止时刻，`onDoubleTapEvent` 收到抬手才用 `postAtTime` 提交动作。
- **缩放与双击的交界（#606）**：手指按住超过双击窗口后仍可拖动缩放。两条触摸路径一旦识别缩放就用 `cancelPendingDoubleTap()` 撤销动作。手势取消、页面暂停和销毁也要撤销。
- **别再写第二条时间戳判定**：谁想「顺手在 `clickUI` 里加个 `timestamp_click` 判双击」都会重现 #479——判定与执行必须共用同一个延时源（`ViewConfiguration.getDoubleTapTimeout()`）。

## 8. UI 基建速查（新增页面临摹用）

### 8.1 完整继承体系

```text
AppCompatActivity
  └─ BaseActivity
       ├─ InstanceActivity              ← 一级页（菜单键/顶栏 → MenuActivity）
       │    └─ RefreshMainActivity      ← 一级页 + 分页（布局 activity_simple_main_refresh）
       └─ RefreshListActivity           ← 二级页 + 分页 + 空视图（布局 activity_simple_refresh）

Fragment → BaseFragment → RefreshListFragment   ← Fragment 版列表页
```

`BaseActivity` 提供：主题应用（7 套主题，色表经 `ColorScheme.getCurrentTheme()` 缓存，仅由 `AppearanceManager.setTheme` 失效）、横竖屏、DPI/边距、**系统栏 insets 避让（`applySystemBarInsets`，含刘海）**、`getLayoutManager()`（横屏按「每列 ≥220dp」返回 `CustomGridManager`，下限 2 列）、`asyncInflate`（先显 loading 布局再替换）、`onBackPressed` 受 `back_disable` 开关、EventBus 自动注册/注销 + sticky `SnackEvent` 重放、主题变更 `onResume` 自动 `recreate()`、重写 `isDestroyed()`。

`InstanceActivity` 额外：`onCreate` 里 `BiliTerminal.setInstance(this)`；**顶栏点击不自动绑定**，须手动 `setMenuClick()`。

**顶栏曾是公共组件，但那次收敛被回滚了**：`res/layout/cell_topbar.xml` **文件本身已删除**（26.10.10 复核：`app/src/main/res/layout/` 139 个布局里含 `<include>` 的仍是 7 个——`activity_emote` / `activity_setting_about` / `activity_setting_ui_preview` / `cell_dynamic` / `cell_dynamic_child` / `cell_private_msg` / `cell_video_local`，19 处 `<include>` 中无一指向 `cell_topbar`，全库对它的引用为 0），实际是各页手抄顶栏。历史经过见 `docs/archive/review/fix-progress-history.md:227,252`——「44 个布局换成 `<include>`」那一轮在真机实测顶栏吃满整屏后**已整体还原**。所以本段旧描述（"44 个布局共用"）**与现状相反**，要重做收敛请先读 `docs/archive/visual-experience-report.md` 的方案再动手。

### 8.2 新列表页模板（必须做这 4 步）

`super.onCreate()` 之后：

```kotlin
setPageName("标题")                          // 1. 顶栏标题
setMenuClick()                               // 2. 仅 RefreshMainActivity 需要
setOnRefreshListener { load(1) }             // 3. 不注册则 swipeRefresh 永远转圈（基类 onCreate 里是 isEnabled=false, isRefreshing=true）
setOnLoadMoreListener { page -> load(page) } // 4. page 已由基类自增，别再 ++
```

**Fragment 版列表页要自带一条随列表滚动的工具条时**（26.12.29 起统一改为方案 A+B；`res/layout/fragment_user_video.xml` 与 `fragment_user_article.xml` 已由 `CoordinatorLayout + AppBarLayout(scroll|snap)` 迁出）：根容器直接用 `FrameLayout`，底层 `include fragment_simple_refresh`，顶部工具条容器声明 `android:layout_gravity="top"`，在 `onViewCreated` 调用基类 `RefreshListFragment.setupAutoHideBars(bar)`。`BarAutoHideController` 会自动锁定圆屏不展开到顶栏背后、维持 `RecyclerView` 满高并同步固定 `paddingTop`（`clipToPadding=false`），动画只改 `translationY` + `alpha` 并在收起态置 `INVISIBLE`，避免半收起吸附回弹与高度变更引发的进度跳变。程序性回到第一页（换关键词 / 换排序）时调用 `expandAutoHideBars()` 立即展开。

加载完成**必须**调 `setRefreshing(false)`——它是 `isLoading`/`isRefreshing` 的唯一复位信号（只改 `swipeRefreshLayout.isRefreshing` 不算）。失败走 `loadFail(e)`（会 `page--` 并复位）。到底置 `bottom = true`。

**选型**：菜单入口页 → `RefreshMainActivity`；返回式页面且要空视图 → `RefreshListActivity`。

| | RefreshListActivity | RefreshMainActivity |
| --- | --- | --- |
| 父类/顶栏 | BaseActivity，返回式（自动绑） | InstanceActivity，菜单式（须 `setMenuClick`） |
| 防重入字段 | private `isLoading` | protected `isRefreshing` |
| 并发保护 | 仅 500ms 时间戳 | `synchronized` + 100ms |
| 触发阈值 | `findLastVisibleItemPosition >= itemCount-4`，IDLE 也查 | 完全可见项 `>= itemCount-3` 且 `!canScrollVertically(1)` |
| 空视图 | 有 `showEmptyView/hideEmptyView` | 有（`emptyView` / `showEmptyView` / `hideEmptyView` / `setOnEmptyRetry`，26.10.10 已补） |
| 底部状态条 | 共用 `util/view/LoadMoreTipController`（「正在加载…」保持到加载结束；「没有更多了」2 秒自动收起，不是常驻横幅） | 同上（显示策略在 `util/view/LoadMoreTipPolicy`，纯函数带单测） |
| 性能 | `RotaryRecyclerView` 按性能档保留 0 / 1 / 2 个离屏位置，布局管理器另计预取 | 同左，类型 0 的复用池上限 20 |

### 8.3 Adapter 写法

**注意**：`ui/widget/recycler/` 下的 `AbstractAdapter` / `BaseAdapter` / `BaseHolder` 三件套**全工程没有任何子类**，已于 **26.09.11 删除**（连同 `WrapContentLinearLayoutManager`）。现役适配器一律 `extends RecyclerView.Adapter<XxxHolder>()` + Holder 直接继承 `RecyclerView.ViewHolder`。该目录现在只剩 `CustomLinearManager` / `CustomGridManager` 两个 LayoutManager。

**照抄对象**：`adapter/video/VideoCardAdapter.kt` + `adapter/video/VideoCardHolder.kt` 这一对（header/footer 需要时自己写，别找现成基类）。

### 8.4 现成交互工具

`MsgUtil`（任意线程可调）：

- `showMsg(str)` / `showMsgLong(str)` → 走 EventBus sticky `SnackEvent`；`toast/toastLong` 为降级 Toast。
- `err(Throwable)` 按异常类型自动分流文案（IOException→网络错误、JSONException→带详情、IndexOutOfBounds→Adapter 错误、SQLException→SQL）。
- `showText(title, content)` → `ShowTextActivity`；`showDialog(title, content[, wait])` → `DialogActivity`。

弹窗（`util/TerminalDialog.kt`，26.10.05 新增，**唯一入口**）：

四个静态方法，全部返回 `AlertDialog`，调用方自行 `.show()`：

| 方法 | 用途 | 对应旧的裸写法 |
| --- | --- | --- |
| `menu(context, title, items, danger, onPick)` | 菜单型，点一下执行一个动作 | `setItems`（原 7 处） |
| `singleChoice(context, title, items, checked, onPick)` | 单选型，`▸`/`›` 双态引导符 | `setSingleChoiceItems`（原 2 处） |
| `confirm(context, title, message, confirmText, cancelText, confirmIsDanger, onConfirm)` | 确认型，取消=次级灰 / 确认=危险红 | `setMessage`+`setPositiveButton`（原 8 处） |
| `alert(context, title, message, buttonText)` | 纯提示，单按钮 | `setMessage`+单按钮 |

行为约定（改之前先读这几条）：

- `menu` **先 dismiss 再回调**——回调里常会再弹一个框（「删除评论」→ 二次确认），不关会叠在一起。
- `singleChoice` **不自动关闭**——选季场景要先做越界校验再由调用方 `dialog?.dismiss()`；`checked` 越界会被夹到合法范围。
- `confirm` **保留按钮行**（菜单/单选刻意去掉了按钮行，手表纵向空间比一个「确定」值钱）；`cancelText` 传空串则不显示取消按钮。
- 破坏性项（删除/取消收藏）**必须**进 `danger`，别让用户靠文案猜。
- 颜色只读 `?attr/`，文件内无色值常量；`attrColor` 带兜底默认值。

对话框 Activity（Intent extra 传参 + `registerForActivityResult`）：

| Activity | 入参 | 返回 |
| --- | --- | --- |
| `DialogActivity` | title、content、wait_time | 无（只能点按钮） |

`ConfirmDialogActivity`（无启动点）、`InputDialogActivity`（调用点已迁到 `TerminalDialog.input`）与 `ListDialogActivity`（调用点已迁到 `TerminalDialog.menu` / `singleChoice`）都已于 26.12.10 删除：确认、输入与列表选择都走上面的 `TerminalDialog`。

### 8.4b 重复项合并后的公共落点（26.09.11 新增，别再手抄）

做「重复代码合并」时把 6 类重复收敛成了下列单一落点。**要写这几件事时直接用它们，不要重新手抄一份**。

| 落点 | 取代了 | 说明 |
| --- | --- | --- |
| `adapter/video/VideoQuickCache.handle(context, videoCard)` | 3 份逐字节相同的 `handleQuickCache` | 视频卡列表长按的「快速缓存」，按 `cache_default_quality` 分支 |
| `adapter/LogListAdapter<T>` + `res/layout/cell_log.xml` | 2 份流水 adapter + 2 份 MD5 相同的布局 | 经验 / 硬币变化记录；delta 文案由调用方以 `Row` 映射传入（两者文案不同，刻意未统一） |
| `util/NetWorkUtil.decompress(byte[])` | 3 份 `Inflater(true)` | CDN 裸 deflate 响应；`api/UserInfoApi.decompressResponse` 是 br+gzip，**算法不同不可合并** |
| `util/TimeUtil` | 11 处 `new SimpleDateFormat` | 时间格式化统一入口，ThreadLocal 缓存；`PATTERN_DATE_TIME_12H` 是历史遗留的 12 小时制，勿顺手改 `HH` |
| `BiliTerminal.jumpToUser(context, mid)` | 16 处手抄 Intent | 所有「跳用户主页」；等价于 `Intent().setClass(UserInfoActivity).putExtra("mid", mid)` |
| `ui/widget/RotaryEncoderSupport` | 列表和阅读页各自换算表冠位移 | 控件处理在前，页面兜底在后，跳过离屏页 |
| `util/ViewCapabilityProbe` | 2 处直接调 `View.hasOn*ClickListeners()` | 框架方法「本机可能有、也可能被裁掉」时的反射探测 + 降级，见 8.5 第 11 条 |
| `util/TerminalDialog` | 17 处内联 `AlertDialog.Builder`（7 菜单 + 2 单选 + 8 确认） | 26.10.05 收口；弹窗样式问题在**主题层**不在调用点，根因与迁移清单见 `docs/archive/review/dialog-redesign-progress.md`（技术结论已并入 §8.7.0） |

> `Rotary*` 三件套的差异是**刻意保留**的：`RecyclerView`/`ScrollView` 走
> `setOnGenericMotionListener` 且滚动后抢焦点，`NestedScrollView` 走 `dispatchGenericMotionEvent`
> 覆写且**不**抢焦点。helper 用 `requestFocus` 参数区分，改它等于改手表手感。

### 8.5 这一层额外的坑

1. `InstanceActivity` 不自动绑顶栏 → 子类忘调 `setMenuClick()` 则顶栏点击无反应。
2. `CenterThreadPool.observe(future, consumer)` **空 catch 静默吞异常**（`CenterThreadPool.java:116-122`）。
3. `RefreshMainActivity.kt:58` 把 layoutManager 强转 `LinearLayoutManager`——换 StaggeredGrid 会 CCE（横屏给的 `CustomGridManager` 是 GridLayoutManager 子类，安全）。
4. 主题/密度变化触发 `recreate()`，子类 `onResume` 的一次性逻辑会重跑。
5. 覆写 `eventBusEnabled()` 返回 false 会连 sticky Snackbar 一起失效。
6. `RefreshListFragment` 的 `setRefreshing` 只切 UI，不复位状态。（26.11.07 补了带文案的空态 `showEmptyView(文案)` 与 `hideEmptyView()`：搜索类页面从「没搜到」变回有结果时必须调 `hideEmptyView()`，因为空态是把 `recyclerView` 设成 `GONE` 顶上去的，只换 adapter 不还原可见性，用户会一直看着空态文案。）
7. `setAdapter/setRefreshing/showEmptyView` 内部已切主线程，但直接 `recyclerView.adapter =` / `notifyItemRangeInserted` 必须自己回主线程。
8. **改 `Guideline.setGuidelinePercent` 不会自动重新布局**：`Guideline.onMeasure` 恒 `setMeasuredDimension(0,0)`，自身尺寸不随 percent 变化，父级若是 `wrap_content` 的 ConstraintLayout 就不会重算，必须手动 `requestLayout()`。登录页二维码缩放（`QRLoginFragment.kt`）踩过这个坑；另外宽度变化要带动高度得靠 `app:layout_constraintDimensionRatio`。
9. **`wrap_content` 的 RelativeLayout 里不能放 `layout_alignParentBottom` 的子元素**：只要有一个"贴底"子元素，RelativeLayout 的 `wrap_content` 就会被撑成父容器高度。公共顶栏 `cell_topbar.xml` 第一版就是这么写的（1dp 分割线贴底），结果**顶栏直接吃满整屏、列表被顶到屏幕外**（真机实测 `top` bounds = `[0,114][1080,2394]`）。现在顶栏根节点是竖向 LinearLayout，内层 RelativeLayout 只放标题/时钟（`BaseActivity.setRound()` 需要 RelativeLayout.LayoutParams）。
10. **`<include>` 建议显式写 `android:layout_width/layout_height`**：不写时行为依赖被包含布局根节点的参数，排查困难。另外注意：`cell_topbar.xml` **文件本身已删除**（那次 44 处替换被整体回滚、模板也已还原并移除，见 8.1 节；26.10.10 复核），未来若重做收敛再照本条办。
11. **别裸调「理论上一定存在」的框架方法——部分手表框架会把它裁掉**（26.09.13 真机崩溃）。`android.view.View.hasOnLongClickListeners()` 是 API 15 就有的公开 API，`android-34` 的 class 文件里也确实有（`javap` 验证），但某手表的 `/system/framework/framework.jar` 里没有，`BaseActivity.setupTopbarLongPressToHome()` 一调就抛
    `NoSuchMethodError: No virtual method hasOnLongClickListeners()Z in class Landroid/view/View;` —— **`onStart` 里崩，页面全打不开**，且编译期、Lint、单测全都查不出来。
    统一走 `util/ViewCapabilityProbe.probeBoolean(view, "方法名") { 名, 异常 -> 日志 }`：能反射调通就走框架，调不通返回 `null` 让调用方走降级分支（自己是标志位即可），探测结论进程级缓存、只失败一次。返回 `null` 是**降级信号**不是错误，调用方必须处理。
12. **顶栏的 `@id/pageName` / `@id/timeText` 必须是 `@id/top`(RelativeLayout) 的直系子 View**（26.11.01）：`BaseActivity.setRound()` 的圆屏适配靠 `RelativeLayout.LayoutParams.addRule(CENTER_HORIZONTAL)` 把时钟挪到正中，而 `newTopbarParams()` 是按**真实父容器**造船型的——时钟若套在 `LinearLayout` 里，拿到的是 `LinearLayout.LayoutParams`，`if (clockParams is RelativeLayout.LayoutParams)` 判假 → **居中规则被跳过、不崩也不报错**，圆屏模式下时钟仍被 `alignParentRight` 钉在最右、被圆盘切掉。`activity_simple_main_refresh.xml` 就曾多包一层 `menuArea`(LinearLayout)，害得首页 / 推荐 / 排行榜 / 热门 / 入站必刷 / 本地列表 5 页时钟全部不居中。已删掉 `menuArea`，结构对齐 `activity_simple_refresh.xml`。

13. **顶栏标题 `@id/pageName` 必须写右边界**（26.11.19 用户截图：设置子页「播放器界面（实验性）」的标题压住右侧「完整设置」按钮、右边缘直接把字截断却没有省略号）：`BaseActivity.setRound()` 只在**运行时**给标题 `maxLines = 1` + `TruncateAt.END`，可读宽度却是**布局给的**——没有 `android:layout_toStartOf` 时 RelativeLayout 用整屏宽度当上界，文字只要比「屏宽 − 左内距」短就按文字宽排完、根本不触发 ellipsize，于是标题直接铺到右侧控件身上。全仓 50 份带 `@id/pageName` 的布局里 47 份本来就写 `toStartOf="@id/timeText"`，26.11.19 补了漏掉的三份（`activity_setting_player_ui.xml` 收在 `@id/btnFull` 左边，`activity_message.xml` / `activity_update.xml` 收在时钟左边），并加了守卫单测 `app/src/test/java/com/RobinNotBad/BiliClient/ui/TopbarTitleRoomTest.kt`。**灵动岛不需要额外留白**：`TopbarIsland.applyStyle()` 把时钟自己的 `layoutParams.width` 改成胶囊宽度，胶囊就画在时钟上。

---

### 8.6 新增一个设置项的完整链路

设置项 key 有**两套定义处**，新增时统一加在 `util/SettingsKeys.kt`（`SharedPreferencesUtil` 里那 36 个常量是历史遗留，不要重复声明）：

1. `util/SettingsKeys.kt` 加 `const val XXX = "xxx"`。
2. 对应设置页加条目：`activity/settings/SettingGroupActivity.kt`（字符串驱动，按 `desc_*` 惯例加资源；这是**唯一**该动 `strings.xml` 的地方）。
3. `activity/settings/SettingsIndex.kt` 的 `build()` 加一条 `Entry(name, desc) { ... }`——否则全局设置搜索找不到这一项。

**放哪个分组**：界面尺寸类进 `buildUIGroup()`（`group_type = "ui"`）；外观类（配色/圆角/字体）进
`buildAppearanceGroup()`（`GROUP_APPEARANCE = "appearance"`，26.09.11 新增的独立一屏，
由 `SettingGroupActivity` 的 `group_type` 分发，非独立 Activity）。若新设置需要自己的页面，
看 `docs/agents/dev-conventions.md`「新增设置子页面有两种形态」——只是列表项就别新建 Activity。

读写统一走 `SharedPreferencesUtil.getXxx(key, default)` / `putXxx(key, value)`。
**外观类设置例外**：写入必须走 `AppearanceManager.setXxx()`，它负责递增外观版本号（见 §8.7）。

**内置播放器的设置不走上面第 2 步**（26.11.06 起）：那一页的设置项不在 `SettingGroupActivity` 里拼，
而是全集落在 `player/PlayerSettingsGroups.kt`（七个组，每组一个 `private fun`），
`activity/settings/SettingTerminalPlayerActivity.kt` 只做 `PlayerSettingsGroups.flatten(this)` 交给
`SettingsAdapter`。加一项内置播放器设置 = 在对应组的列表里 add 一条 `SettingSection` + 第 1 步的 key +
第 3 步的搜索词；**不要**再回到 Activity 里写列表。理由：同一份数据还要给「假播放器」的按钮设置卡片用
（见 `docs/superpowers/specs/2026-11-06-player-ui-custom-layout.md`），两处各写一份必然错位。

---

### 8.7 外观三模块：配色 / 卡片圆角 / 字体（26.09.11 起）

**手表 M3 实验分支（26.12.03）**：七套公开主题在 `themes.xml` 中将 Material 3 的主色、容器、前景和描边角色映射到品牌配色。深浅基底由两个 `themes_base.xml` 随现有手动模式选择，紧凑字号在 `styles_m3_pages.xml` 定义。菜单和对话框从当前主题取色，播放器视频叠层单独使用暗色资源。伪装页沿用独立主题。

**位置**：`ui/appearance/`。三个模块**完全独立**（各自一个 key、互不干涉），
由一个门面统一收口读写与「外观已变更」通知。

| 文件 | 角色 | key | 档位 |
| --- | --- | --- | --- |
| `AppearanceManager.kt` | 门面：快照 + 版本号 + **唯一写入入口** | `appearance_version` | — |
| `ColorScheme.kt` | 配色：7 套主题（**只读模块**，原 `ui/theme/ThemeManager.kt`） | `theme_selector` | 7 套 |
| `CornerStyle.kt` | 卡片圆角 | `ui_corner_radius` | `square`（默认）/ `rounded` |
| `FontStyle.kt` | 自定义字体（用户从文件管理器选字体文件） | `ui_font_path` | 有 / 无（默认无） |
| `ColorMode.kt` | 暗色 / 亮色模式：应用自己决定 `uiMode` 夜间位（暗色 `NIGHT_YES`、亮色 `NIGHT_NO`），由 `BiliTerminal.getFitDisplayContext`（Activity base context 与全局 context）和 `AppCompatDelegate.setDefaultNightMode` 两处落实；亮色资源只在 `values-notnight` / `drawable-notnight`。`PlayerActivity` / `SplashActivity` 用 `forceDark` 上下文。`ColorScheme` 亮色表 = 暗色表 + `LightPalette` 覆盖，与 `colors_light.xml` 同源（`tools/appearance/gen_light_mode.py`） | `ui_color_mode` | `dark`（默认）/ `light` |
| `AmbientGlow.kt` | 弥散光晕：7 套主题各一份 `Spec`（顶部底色 + 1～2 团径向光晕），`ColorScheme.applyWindowTheme` 开启时把它设为**窗口背景**、content 背景置空；关闭时走原纯色路径，零开销。无 blur / 噪点层，draw 内零分配。`Spec` 只按顶部写，`placeGlow` / `baseGradient` 按光源位置变换（中间位置底色改径向） | `ui_ambient_glow`、`ui_ambient_glow_source` | 开 / 关（默认关）；`top` / `bottom` / `left` / `right` / `center`（默认 `top`） |
| `GlassStyle.kt` | 玻璃质感：7 份 `GlassOverlay.<X>`（`values/themes_glass.xml` + `colors_glass.xml`）只替换 `materialCardViewStyle` / `materialButtonStyle` 两个**具体样式引用**，`BaseActivity.onCreate` 在 `super.onCreate` 后 `theme.applyStyle(force=true)`；关闭零开销。卡片 / 按钮 elevation 必须为 0（半透明底下阴影会透出）。布局里内联写死底色的选择卡片 / 次要按钮改读 `?attr/choiceCardColor` / `?attr/secondaryButtonTint`（`values/attrs_glass.xml`，主主题默认值 = colorSurface）；视频 / 文章详情的点赞投币收藏卡片读 `?attr/actionCardColor` / `?attr/actionCardStroke`（主主题 = surface + brand 描边，玻璃 = `glass_btn_bg_fill_<x>` / `glass_btn_stroke_<x>`）——**新增会 inflate 布局的主题必须定义这四个属性，否则 inflate 崩**。覆盖层够不着的写死 shape / 代码设色背景（播放器分P / 字幕 / 互动选项、楼中楼预览框、「UP主觉得很赞」、用户列表行 `cell_user_list`——搜索结果「用户」页、关注分组、消息页「私信列表」（含转发时的选好友页）共用的单层 `FrameLayout`，三处适配器都在建 ViewHolder 时走 `GlassStyle.applyCardBackground`）走 `GlassStyle.choiceBackground` / `panelBackground`，色值同源 `colors_glass.xml`。**26.11.21 起叠第二层预设覆盖层** `GlassPresetOverlay.<X>.Steady` / `GlassPresetOverlay.<X>.Crystal`（每套主题各一份 `CardStyle<X>.GlassVivid` 主色淡底卡片 / `ButtonStyle<X>.GlassQuiet` 卡片色按钮），默认档不叠；代码侧由 `GlassStyle.surfaces()` 合并出「常态 / 选中」两种形态，`choiceBackground` / `panelBackground` 都只认它 | `ui_glass_components` | 开 / 关（默认关） |
| `GlassPreset.kt` | 玻璃质感的**形态子档位**（26.11.21）：决定玻璃下「背景色形态」与「主题色形态」怎么搭配。**只保存档位存档位名**（不给颜色判据，判据只有一处 `GlassStyle.surfaces`），色值与样式真源仍在 `colors_glass.xml` / `themes_glass.xml`，不做任何颜色计算 | `ui_glass_preset` | `balanced`（默认）/ `steady` / `crystal` |
| `ThemeTint.kt` | 给 XML 里只能写死颜色的 drawable（API 19 不能用 `?attr/`）在设置图片时按 `ColorScheme` 着色：点赞/投币/收藏激活态、私信发送按钮、投票选中框等 | — | — |
| `RoundListEffect.kt` | 「圆屏列表」控制逐行缩放（圆弦长比，下限 0.50）、淡出（t³ 曲线，系数 0.85）、行距补偿和上下边缘渐隐，不受省电影响。正向单列、ListView 和纵向线性内容从圆心向外补偿缩短量，网格不累计偏移；横向容器和整屏高内容不做逐行变换。`BaseActivity.onCreate` 末尾安装，全局布局扫描竖向容器，滚动回调零分配。`RoundEdges` 与 `RoundChoiceListOverlay` 仅在通用和列表同时开启时让整页宿主延伸到顶栏背后；单开列表在原视口可滚动侧渐隐，单开通用保留安全留白与弧形条。上边距留给顶栏，下边距随末项滚动，固定操作栏保留避让。分页详情通过 `SafeViewPager.roundScrollingPages` 显式接入。顶栏置前后必须在 `R.id.top` 内找时钟，避免误用正文同名时间。开关通过 `AppearanceManager` 通知旧页面重建，两项都关时不挂监听。 | `player_ui_round`（安全区、弧形条） / `ui_round_list_effect`（曲率、渐隐） | 各自开 / 关（旧列表显式值保留；缺失时首次按当前圆屏模式初始化一次） |
| `AppearanceApplier.kt` | 把外观（自定义字体等）落到视图树上：`applyToContentView`，由 `BaseActivity.kt:388` 调用 | — | — |
| `CardStyle.kt` | 视频卡片样式（26.12.08）：`compact`（左封面小卡，默认）/ `big`（封面满宽 16:9、标题挪到封面下方）/ `bili`（26.12.10「还原B站」，**新增档、不设为默认**，档名沿用常量名 `BILI`；判断走 `isBili()`）。注意与 `values/styles.xml:18` 里那个**卡片样式** `CardStyle`（`Widget.Material3.CardView.Filled`）同名但毫无关系，改哪边先看清是 `.kt` 还是 XML | `ui_video_card_style` | 三档 |
| `VideoCardLayouts.kt` | 按 `CardStyle` 选布局的 `inflateCard()`：`isBili() && Variant.GRID` → `cell_video_bili_grid.xml`（推荐页网格卡）、`isBili()` → `cell_video_bili_list.xml`（横向卡）、`isBig()` → `cell_video_big.xml`、其余 `cell_video_list.xml`。**四份布局的基础 id 必须完全一致**（`cardView` / `img_cover` / `text_title` / `text_viewcount` / `text_upname` / `text_duration` / `extra_text`），换布局不许换基础 id；`btn_more`（竖直三点）只有 bili 两份带，`VideoCardHolder.moreButton` 因此可空、`bindMoreButton()` 在任何适配器里都能安全调用。`Variant` 由适配器给：只有推荐页（`VideoCardAdapter.gridCard = true`）用 GRID，其余一律 LIST | — | — |
| `VideoCardGrid.kt` | 「还原B站」推荐页开几列的纯函数 `spanCount(widthDp)`：`>= 360dp` 两列，否则单列（手表最窄 ~200dp，两列封面只剩指甲盖大），**上限两列**（三列以上观感离手机端太远）。`RecommendActivity.applyVideoCardGridStyle()` 只在 bili 档且 `spanCount > 1` 时把 `recyclerView.layoutManager` 换成 `CustomGridManager`（单列不换，线性列表与单列网格排版一致），并用 `spanSizeLookup` 让顶部「回到上一批」卡片（`VideoCardAdapter.isTopRowPosition`）横跨整行 | — | — |
| `TextLineSpacing.kt` | 正文行距（26.12.08）：`standard`（默认）/ `compact`（`COMPACT_MULTIPLIER = 0.92f`）。只作用于正文、卡片标题与说明，菜单行与弹窗仍走主题固定行高 | `ui_text_line_spacing` | 两档 |

**分层约定（别打破）**

- **模块**（`CornerStyle`/`FontStyle`/`CardStyle`/`TextLineSpacing`）只放：候选值常量、显示名、纯函数（规整、档位→数值）、读取。
  **不放写入**——写入一律走门面，这样「递增版本号」不会漏。26.12.08 新加的 `CardStyle` / `TextLineSpacing` 就是照这条写的：模块里只有 `normalize` / `current` / `isBig` / `multiplier`，写入方法在门面上（`AppearanceManager.setTextLineSpacing` / `setVideoCardStyle`）。
- **门面**只做「汇总快照 + 唯一写入 + 版本号」，**绝不做几何计算**（手表性能优先）。
- **半透明底的组件一律 `elevation=0`**：底色不透明时阴影只是外面的暗晕，底色半透明时阴影会从底**下面**透出来——暗色底下看不出来，亮色纸底上就是沿轮廓一圈「比底色亮的脏边」。玻璃主题（`ButtonStyleTerminal.Glass` 等）从一开始就这么写；主主题的 `ButtonStyleTerminal` 26.10.30 也补上了（见 `docs/review/fix-progress.md` §3.82）。
- **承载 Activity 的每个进程都要调 `ColorMode.applyGlobal()`，且必须早于任何 Activity 创建**：`:error_activity`（崩溃页 `CatchActivity`）26.11.29 之前就漏了这一句。AppCompat 的 `attachBaseContext2` 在「默认夜间模式未指定」时按**系统**夜间位重写 `uiMode`（手表与多数手机报 `NIGHT_NO`），资源于是命中 `values-notnight` 的亮色取值；而 `ColorScheme.applyWindowTheme` 仍按用户偏好画暗色窗口底 —— 症状是「黑底 + 亮卡片 + 深色文字」，崩溃页在暗色下几乎看不清。新增非主进程时照 `BiliTerminal.onCreate` 的主进程分支抄：`SharedPreferencesUtil` → `ColorMode.applyGlobal()` → `getFitDisplayContext(this)`（顺序不能反，`applyGlobal` 读的是偏好）。验证办法：`adb shell am start -n <包名>/.activity.CatchActivity --es stack "..."` 后 `screencap` 数像素，暗色应得纯黑底 + `#1B1B1B` 卡片 + `#EBE0E2` 文字，亮色应得 `#EBDFCF` / `#F8EBE2` / `#2A2326`。
- **卡片（`CardStyle` / `CardStyleLight` / 各主题的 `CardStyle<X>`）26.11.23 起一律 `cardElevation=0`，层次只靠 1dp `strokeWidth`**：圆屏列表效果（`RoundListEffect.kt`）每帧改条目 `scaleX/scaleY`，抬高过的卡片会让 hwui 逐帧按轮廓重算阴影，用户看到的就是「文字下面有条阴影在跳」（反馈 #273）。描边是静态的、不参与重算。新增主题 / 新 cell 也照此写，别再给卡片加 elevation。

**版本号机制**：`AppearanceManager.version()` 是一个存在 SharedPreferences 的 Int，
任何外观写入都 +1。Activity 只需记住自己创建时的版本号、`onResume` 比一次，
就知道要不要重建——**不会随模块增加而增加比较项**（新增第 4 个模块不需要改 `BaseActivity`）。
> 现状（26.10.10 复核）：**已接入**——`BaseActivity.kt:104` 在 `onCreate` 记录 `appliedAppearanceVersion = AppearanceManager.version()`（字段声明 `:75`），
> `onResume`（`:351`）发现版本号变化即 `recreate()`。新增外观模块不用改 `BaseActivity`。

**两条不可破坏的性能约定**

1. **未启用自定义字体 = 渲染路径零开销**：`FontStyle.typeface()` 返回 null 时
   `CustomFont.applyToContentView` 立即 return，一次视图树遍历都不做。这是绝大多数用户的状态。
   守卫测试：`FontStyleTest.shouldLoad_isFalseWhenNoFontConfigured`。
2. 圆角**只决定「用哪个主题属性取值」**，不做运行时几何计算，也不在 `RecyclerView` 绑定路径上做额外工作。

### 8.7.0 弹窗的主题属性接入（26.10.05 新增，改弹窗/加主题前必读）

**弹窗样式由主题属性决定，不由调用点决定。** 全工程 17 处裸 `AlertDialog.Builder` 已收口到
`util/TerminalDialog.kt`（见 §8.4），但真正让弹窗「灰底白字 + 粉按钮 + 方角」的是**主题层缺三个属性**。

**三个此前全工程 0 声明的属性**（grep `app/src/main/res` 全域）：

| 属性 | 谁在用 | 缺了会怎样 |
| --- | --- | --- |
| `alertDialogTheme` | AlertDialog 选哪个颜色 overlay | 走 `Theme.MaterialComponents` 自带的 alert overlay，**不读本主题的定制** |
| `colorOnSurface` | Material 正文/标题文字色 | 回退 Material 默认近白 → 「白字」。**`android:colorForeground` 救不了它**（Material 正文不读 colorForeground） |
| `colorError` | 破坏性按钮色 | 删除类操作没有危险语义 |

**「粉按钮」的确切来源**：`setPositiveButton`/`setNegativeButton` 的文字色走 `colorAccent`，
这是 7 族主题里**唯一都设了**的属性，B站粉与经典终端恰好都是 `#FF6699`。
即：弹窗底色跟随 `colorSurface`（半接入），文字与按钮走 Material 默认 overlay（未接入）。

**修复形态**：`themes.xml` 里 7 份 `ThemeOverlay.<X>.Dialog`（parent 一律
`ThemeOverlay.MaterialComponents.Dialog.Alert`），各含**三项**：
`colorSurface` / `colorOnSurface` / `colorError`（**不再含 `android:background`**，见下面的 26.10.25 修订）；
每族主题加一行 `<item name="alertDialogTheme">@style/ThemeOverlay.<X>.Dialog</item>`。
`dialog_background.xml` = `solid ?attr/colorSurface` + `stroke 1dp ?attr/colorOnSurface@32%` + `corners @dimen/card_round`，
**只由 `layout_dialog_terminal.xml` 的根视图**使用（`TerminalDialog.Sheet.init` 里 `content.background = ...`）。

> **26.10.25 修订：面板不再走主题 `android:background`（改弹窗/加主题前必读）**
>
> **现象**：OPPO Watch X2 Mini（ColorOS Watch，Android 11 / OWW242）每次启动的「隐私说明」弹窗
> 只剩一个深色方块 + 1dp 描边，**里面一个字都没有**，且因按钮不可见卡在闪屏。
>
> **根因**：主题的 `android:background` 会被框架/ROM **贴到弹窗 window 里每一个内部视图上**
> （MuMu 上实测 `DecorView` 底下 appcompat subdecor 各层 —— `action_bar_root` / `@id/content` /
> `alertDialogLayout` / `customPanel` / `custom` —— 全是同一份 `dialog_background`）。
> ColorOS Watch 的弹窗 `DecorView` 末尾还多挂一个 `SwipeGlowOverlay`，它也被贴上同一份**不透明**面板，
> 而它排在内容之后 = 画在**最上层**，于是我们 `@id/custom` 里的内容被整块盖住。
> MuMu/Wear OS 没有这个 overlay，所以普通设备一直正常（这也是本 bug「只有部分设备」的原因）。
>
> **修法**（`util/TerminalDialog.kt` + `themes.xml` + `dialog_background.xml`）：
>
> 1. 7 份 overlay 去掉 `android:background`（只留三个颜色属性）——面板不再交给主题；
> 2. `Sheet.init` 里给 content 根视图 `content.background = AppCompatResources.getDrawable(...)`，
>    面板由我们自己的内容树画**一次**；
> 3. `Sheet.stripForeignBackgrounds()`：在 `onShow` 第一帧后遍历 `DecorView`，把**不属于 content 子树**
>    的视图背景一律清成 `null`（兜住 ROM 在 show 之后才挂的装饰层，比如 `SwipeGlowOverlay`）。
>
> **回归验证**：Wear OS 5 圆屏 466×466@320（`uiMode=0x16`）与 MuMu Android 12 1440×2560@640
> 上弹窗外观与修前一致（面板/圆角/描边/正文/按钮/提示齐全）；诊断包视图树里 `android:background=null`、
> 各内部层 `bg=null`、content 根 `bg=GradientDrawable`。证据与完整视图树见 `docs/review/fix-progress.md` §3.67。

> **`Sheet.init` 里 `dialog.window?.setBackgroundDrawable(ColorDrawable(TRANSPARENT))` 不能删**：
> 不做的话 AppCompat 会在面板底下垫一层方角底衬，圆角白做——这正是「像安卓原生的一样」的直接原因。

> **按钮区：永远在滚动区之外，每个按钮独占一整行（26.11.13 改，改 `TerminalDialog` 前必读）**：
> 26.10.09 之前 `Sheet.addButton` 把按钮加进 `terminal_dialog_list`（**在 ScrollView 内部**），而当时的
> `capScrollHeight()` 把滚动区高度**钉死在屏高 45%**；长正文会把按钮顶到看不见，配上必要的
> `setCancelable(false)` 就是**用户彻底卡在闪屏上**。当时的修法是加构造参数 `bottomButtonBar`、只有
> `choice()` 传 `true`。**26.11.13 起这个参数已经删掉**：所有弹窗的按钮都挂
> `layout_dialog_terminal.xml` 的 `@id/terminal_dialog_buttons`（该容器由 horizontal 改成 **vertical**），
> 每个按钮是 `MATCH_PARENT` 宽的一整行、文字居中，行间一条 1dp 分割线。
> **为什么改成整行**：控制台 #161 / #125 / #54 都是「点左边那一格、执行的是右边那一格」——老布局两个按钮
> 只占按钮行右端（实测面板 419px 宽，按钮只在 `167..301` 与 `302..411`，左 144px / 右 30px 是死区），
> 这些 OEM 输入层存在横向命中偏移时，点「取消」会落到「确定」、点「确定」会落到右侧空档（等于没反应）。
> 整行宽之后行内任意位置都是同一个动作，横向偏移在结构上不再有害，也顺手消掉了右侧死区。
> **为什么必须保留独立的 `choice()`**：`confirm()` 的取消按钮写死 `dismiss()`（无回调），
> 且内部是**先 `dismiss()` 再 `onConfirm()`**，`setOnDismissListener` 触发时还拿不到「用户点的其实是确定」，
> 两条路都会走一遍。

> **两个必踩的坑（26.10.20 缓存页长按菜单踩到，改 `TerminalDialog` / 新写弹窗时先看）**：

> 1. **`menu/confirm/alert/choice` 返回 `AlertDialog`，但不会自己 `show()`**。调用方写成
>    `TerminalDialog.menu(context, ...) { which -> ... }` 就是「点了完全没反应」——不崩、logcat 也没异常，
>    只能靠加日志才发现回调已执行、弹窗已建好却没显示。正确写法是链上 `.show()`，参考
>    `adapter/reply/ReplyAdapter.kt`（`TerminalDialog.menu(...) { ... }.show()`）。
> 2. **窗口宽度：`show()` 之前写不进去**。appcompat 的 `AlertDialog.onCreate()` 里 `installContent()` 会把
>    自定义视图**重新** `addView(child, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))`，于是
>    `show()` 之前写进 `content.layoutParams` 的宽度、以及 `window.setLayout()`，统统被覆盖回整屏宽
>    ——26.10.20 实测 `dumpsys window` 里该窗口 `mAttrs` 始终是 `(wrapxwrap)`、`mFrame=[0,0][屏宽,屏高]`。
>    正确时机是 `dialog.setOnShowListener`（窗口 attach 完、第一帧 layout 之前），`Sheet` 在那里再调一次
>    `prepareLayout()` 落到 `content.layoutParams` 上（`init` 里那次保留，作「不 show 也正确」的兜底）。
>    宽度与「点外面」的空白由 `util/view/DialogSizing.kt` 算：`width = 可用宽 × 90%`，可用宽 =
>    屏幕 − 「界面边距」百分比（`SettingsKeys.PADDING_H/PADDING_V`，与宿主页面同一套安全区），
>    380×380 上 = 342px、两侧各 19px。**旧结论「已把窗口宽度限到约 90%、表盘两侧各约 24px」没有核实过**：
>    那版代码在真机/模拟器上从未生效（`dumpsys` 里仍是整屏）。
>    另：`menu` 的提示行本身也接 `dismiss()`，别指望用户去找屏边那二十来像素。
> 3. **小屏高度预算（`DialogSizing.plan`）**：不再「滚动区钉死屏高 45%」——那等于让
>    `45% × 屏高 + 标题 + 分割线 + 底栏 + 提示行` 自己去凑屏高（320×320 需 353px、300×300 需 344px，
>    底部提示行被压到 6px 高，「正文较长，可上下滑动阅读」整行看不见）。现在反过来算：
>    `预算 = 可用高 × 94%`（上下留出能「点外面取消」的空白、圆屏不切角），再实测「标题 / 分割线 /
>    底栏 / 提示行」的真实高度（都随「界面大小」缩放，不能写死 dp），`滚动区 = 预算 − 其它部分`；
>    放不下时**先舍提示行、再舍标题（连分割线）**，滚动区兜底「一行」的最小高度。
>    `naturalScrollHeight()` 让正文短时按内容收着，不为凑预算把弹窗撑高。
>    **按钮区不再需要兜底**：26.11.13 起每个按钮独占一整行（`MATCH_PARENT` 宽），1.8 倍界面下也只是
>    行高变大、挤占滚动区，不会再出现「两个三字按钮合计 468px > 窗口 342px、右对齐的『同意』被挤出屏幕」
>    那种情况（`choice()` 是 `setCancelable(false)`，当时等于用户卡死在闪屏）。原来做兜底的
>    `Sheet.fitButtonBars()` / `fitButtonBar()` / `barDesiredWidth()` / `shareBarWidth()`（逐级缩字号到 9sp、
>    松内边距与 44dp 最小宽度、再不行改均分权重）**已整段删除**——它每轮都改字号、`measure(UNSPECIFIED)`
>    再 `requestLayout()`，本身就是「窗口尺寸与内容尺寸两份账」的可疑来源。
>    顺带：`Sheet.logButtonGeometry()` 在 `onShow` 后把每个按钮的 `getHitRect` / `getLocationInWindow`
>    打进 `Logu.w("dialog", …)`，下次报「点不中」时反馈里直接带几何。

> **教训（判断「某属性全工程缺失」的正确姿势）**：必须**同时 grep 相邻属性做对照组**。
> 本次最初的错误结论是「弹窗层从未接入主题系统」——被「7 族主题都声明了 `colorSurface`」
> 与「XML 侧 71 处 `?attr/colorSurface`/`colorPrimary` 引用」直接推翻。真相是**缺其中三个**，
> 不是整层缺失。只 grep 目标属性会把「半接入」误读成「未接入」，方案方向跟着全偏。

**已知遗留**：`styles.xml` 的 `CardStyle`/`ButtonStyle` 等组件样式内**全是硬编码静态色**
（`@color/card_dark` / `@color/pink` 等），切主题后不跟随；与 `docs/archive/visual-experience-report.md`
§2.12「86 处布局引用静态调色板」同源。本次未动。

### 8.7.1 圆角的生效机制（26.09.11 落地，改圆角前必读）

**结论：圆角靠 XML 里的具体 dimen + 运行时套用，不走主题属性。**

> **走过的弯路（别再走一遍）**：最初用主题属性做运行时切换——`<item name="cardCornerRadius">?attr/appCornerRadius</item>`
> 配合 `theme.applyStyle(覆盖样式, force=true)`。**真机实测半径变成 0**：卡片角完全没被裁，
> 连原来 `@dimen/card_round` 的 6/10dp 都丢了。维度属性的 `?attr/` 间接层在这里没有解析成功。
> 该方案已整体回退（`appCornerRadius` 属性、两个覆盖样式、8 处主题兜底全部删除）。

**实际机制**

1. `CardStyle*`/`ButtonStyle*`（`styles.xml` + `themes.xml` 共 7 套）的 `cardCornerRadius`/`cornerRadius`
   一律写**具体 dimen** `@dimen/card_round`——即默认「方角」档的值。真源是 `dimens.xml`
   - `values-w300dp/dimens.xml`（手表 6dp / 宽屏 10dp）。
2. 只有选「圆角」档时才需要运行时覆盖：`CornerStyle.needsRuntimeOverride()` 为 true 时，
   `AppearanceApplier` 在视图树里把 `card_round_large`（手表 12dp / 宽屏 16dp）套上去。
   **默认档不触发任何遍历**，这就是「零开销」的落点（守卫测试 `needsRuntimeOverride_isFalseForDefaultOnly`）。
3. 覆盖对象**必须包含普通 `androidx.cardview.widget.CardView`**，不能只认 `MaterialCardView`：
   实测 `dumpsys activity top` 里两者同时存在（设置索引页的卡片就是普通 `CardView`），
   而普通 CardView 不读 `materialCardViewStyle`，XML 的 `cardCornerRadius` 对它无效，
   只有 `setRadius()` 能改。漏掉它就会出现「有的卡片跟着档位变、有的不变」。
4. 覆盖必须挂在 `ViewGroup.OnHierarchyChangeListener` 上，不能只在 `onContentChanged` 走一遍：
   `SettingMainActivity` 的卡片是在 `asyncInflate` 回调里**程序化 `addView`** 加进容器的，
   发生在遍历之后。该监听器同时覆盖 `RecyclerView` 的 item 挂载（也走 `addView`）。

**已知未覆盖**

- **10 个 shape drawable 仍直接用 `@dimen/card_round`**，不跟随档位
  （`background_card`、`background_card_borderless`、`background_edittext`×3、
  `background_grey_cardview`、`background_privatemsg_send`、`background_searchbar`、
  `background_searchhistory`）。`shape` 的 `<corners android:radius>` 读不到主题属性，
  也拿不到 Typeface 那样的运行时覆盖入口；要修得改控件（`ShapeableImageView` 等）或另做一次 drawable 遍历。
- **不走 `BaseActivity` 的三个界面**（开屏/外链/播放器）不生效。
- **`applyRadius` 没有任何「豁免」机制，layout 里显式写的 `cardCornerRadius` 一律会被覆盖**
  （26.11.10 纠正：本节此前写着「layout 级内联圆角（头像 28dp、投票按钮 18dp、三个 8dp cell、
  `item_account` 12dp）属尺寸派生圆角、按设计豁免」——**这是错的**，`AppearanceApplier.kt:108-117`
  只看控件类型，不看 XML 里写了什么）。后果最典型的一例：`cell_up_avatar` 原来用
  `MaterialCardView` + `app:cardCornerRadius="28dp"` 只为把方头像裁成圆，圆角档一切到「圆角」
  28dp 就被改成 12dp，卡片变成**圆角方卡**，它的 `cardBackgroundColor` 在圆头像四角露出来，
  就是用户报了三次的「动态页作者旁有灰边」。
  **结论：别用 CardView 做圆形/特殊形状裁剪**。要圆就 `FrameLayout` + 全透明 oval drawable
  （`@drawable/bg_avatar_circle`）+ `android:clipToOutline="true"`，参考
  `app/src/main/res/layout/cell_up_avatar.xml`；防回归测试
  `app/src/test/java/com/RobinNotBad/BiliClient/ui/AvatarCellLayoutTest.kt`。
  另三个 8dp cell 与 `item_account` 的 12dp 目前仍走「被覆盖」这条路（圆角档下会变成 12dp），
  属可接受的现状，改之前先想清楚要不要为此引入豁免标记。

**「方角」的语义（已对上游实测核实）**：上游 BiliClient（gitee `develop`，HEAD `f2b1aca`）
全项目唯一圆角是 `@dimen/card_round` = **6dp**，经主题 `materialCardViewStyle` 全局下发；
**上游没有 0dp 直角外观，也没有任何圆角设置项**。所以 `square` 档的值是 `card_round`
（手表 6dp / 宽屏 `values-w300dp` 10dp），语义是「还原原项目」，不是「做成直角」。
本项目偏离上游之处是给 6 套主题硬编码了 12dp，那是 `rounded` 档。

**默认档位的观感影响（修正早先「零变化」的说法）**
默认 `square`，对**默认主题「经典终端」是零变化**（它本来就走 `@dimen/card_round`）；
但**另外 6 套主题的卡片圆角会从 12dp 变为 6dp**——那 12dp 是主题化改造时复制 `CardStyle`
引入的漂移（5 套主题各抄了一份 12dp），不是刻意的设计取值，本次借模块化收敛回原项目取值。

### 8.7.2 自定义字体的生效机制（26.09.11 落地）

用户在设置 →「界面与外观」→「外观设置」→「自定义字体」里，用文件管理器挑一个
TTF/OTF/TTC，应用把它**拷进私有目录**（`filesDir/custom_font/custom_font.ttf`）并全局应用。

**为什么是「拷贝」而不是记住 URI**

1. `minSdk 19`，`Typeface.Builder(FileDescriptor)` 要 API 26 用不了；安全可用的只有
   `Typeface.createFromFile(File)`，它需要一个**真实路径**。
2. 用户随时可能删除/移动源文件；记 URI 还得处理 `takePersistableUriPermission`。拷一份最稳。

**为什么不用 `LayoutInflater.Factory2`（更漂亮的做法）**
`LayoutInflater.setFactory2()` 只在**从未设过** factory 时可用，否则抛 `IllegalStateException`。
而 `BaseActivity : AppCompatActivity`，AppCompat 已在 `super.onCreate()` 里装好 factory
（还带着 Material 的控件替换，`MaterialButton`/`MaterialTextView` 靠它，**圆角模块也依赖它**）。
用自己的 factory 顶掉它会让 `<Button>` 退回普通 Button、圆角失效——比字体问题严重得多。
公开 API 没有干净办法把两个 factory 串起来，所以走遍历。

**实际机制**

- `BaseActivity.onContentChanged()`（`setContentView` 之后必被触发，同时覆盖普通布局与
  `asyncInflate` 的替换布局）→ `CustomFont.applyToContentView(this)`。
- 遍历静态视图树，只对 `TextView` 调 `setTypeface`，用 `!==` 跳过已套好的。
- 列表项由 `RecyclerView` 复用、绑定发生在遍历之后，故对遍历中遇到的每个 `RecyclerView`
  挂 `OnChildAttachStateChangeListener`，只处理**新挂上来的** item 视图。
- **保留粗体/斜体**：自定义字体按 NORMAL 解析，直接 `setTypeface` 会抹掉 `android:textStyle="bold"`，
  所以按原样式派生（`Typeface.create(base, style)`，按样式缓存）。

**性能代价（手表优先，必须说清楚）**：未启用时零开销；启用后每次 `onContentChanged` 跑一次遍历。
这套代价是**用户主动开启**换来的，不是所有人付。

**已知边界**

- **不走 `BaseActivity` 的界面不生效**：`SplashActivity`、`GetIntentActivity`、`PlayerActivity`
  （三者都不继承 `BaseActivity`）。开屏无正文、外链页极简，播放器以视频为主。
- **晚建的视图**：`OnHierarchyChangeListener` 只能覆盖「父容器已被遍历过」之后加进来的子视图；
  如果整个容器本身也是遍历之后才挂上去的，那一支仍会漏。
- 只改字体外观，**不改字号**。原计划的「字号 4 档 + 字族 2 选」（token 收敛 + `scaleFactor`）
  已按需求变更取消：`ui_font_scale` / `ui_font_family` 两个 key 随之删除。

**自救入口（别删）**：「外观设置」页的「恢复系统字体」按钮是**常驻**的，不藏在「已安装」条件后面。
自定义字体最危险的失败模式是**字体缺中文字形 → 界面全变方框、文字读不了**，那时用户只能靠
这一条固定位置的按钮回到系统字体。把它改成条件显示等于把唯一退路藏起来。
（若连设置页都进不去，最后的退路是系统设置里清除应用数据。）

### 8.7.3 视觉上「已确认不要回退」的实现（26.10.10 由 `docs/archive/visual-experience-report.md` 附录 E 回迁）

这些地方**当前是正确的**，只是可能显得「旧」或「不统一」。别在顺手重构/统一化的过程中改坏它们：

- `util/AnimationUtils.java:43-45` 的 `crossFade`（100ms）与各详情页的 `crossFade` 用法 —— 加载态到内容态的过渡，删了就是「内容突然砸出来」。
- 搜索框滚动隐藏逻辑（`SearchActivity.onScrolled`，26.10.26 按用户要求逐字回退到加排序功能之前）—— 收起就是 `ObjectAnimator.ofFloat(searchBar, "translationY", 0f, -height)` 配 200ms 后置 `GONE`、展开反向，`animate_last` 节流 200ms、`dy < -1` 才展开。26.10.24 那套「动真实高度、结束才 GONE」的 `applyTopChrome` 已随排序入口挪进搜索框内部而整体删除，`ViewPager` 重新锚在 `@id/top` 下方（搜索框盖在列表上方的旧口径）。别再为了「让列表补位」改回高度动画。
- 二维码三档缩放（`QRLoginFragment.kt:124-160`）—— 注意 `Guideline` 改 percent 后**必须 `requestLayout()`**（见 §8.5 第 8 条），这套缩放是踩坑后的产物。
- 圆屏适配（`BaseActivity.kt:143-181`）与 `RotaryRecyclerView` / `RotaryScrollView` 的滚轮输入支持 —— 三件套的差异是刻意保留的（见 §8.4b 末注）。
- `ThemeManager` 集中配色的**设计意图**：7 套主题 41 个字段的抽象是对的，问题只是「另有两套并行表」（见 §8.7）。
- 视频卡片的 `MaterialCardView` + 主题 ripple 组合 —— 这是「有反馈」的那一半，是标准；另一半应向它对齐，**不是反过来**。
- 评论区「UP」身份标签恒定红底 `#F44336`（`ReplyAdapter.UP_BADGE_COLOR`）—— 产品要求的刻意硬编码，不跟主题。
- 弹幕恒定白字 + 黑阴影（`DanmakuManager.kt:157,168`）—— 不受主题控制是**刻意的可读性选择**，不要「顺手主题化」。

**明确「不做」的：裸 `Activity` 收编**（`PlayerActivity` / `ImageViewerActivity` / `SplashActivity` / `GetIntentActivity`）。`PlayerActivity.kt:102` 是 `class PlayerActivity : Activity(), IMediaPlayer.OnPreparedListener`，**不继承 `BaseActivity`**，是全应用唯一这样的核心页。理由：播放器保持黑色系统栏是**有意为之**（继承 `BaseActivity` 会把顶栏与主题窗背景带进来），且该文件 3000+ 行，收益不抵回归风险。26.09.10 视觉报告已评估过一次并记为不做，别当漏改来「顺手统一」。其余视觉技术债（顶栏 45 份手抄、无障碍缺口、播放器热区、自适应图标）见 `docs/review/fix-progress.md` §2.4。

### 8.8 26.12.08 新增的纯策略模块（按领域归位，别塞进外观）

- `util/SplashTextPolicy.kt`：开屏文字的排版规则——`MAX_LENGTH = 48` / `MAX_LINES = 4` / `normalize` / `validate` / `resolve` / `displayLine`。纯 `object`、不碰 SharedPreferences（读写仍在 `activity/reply/WriteReplyActivity.kt`）。上限理由写在类注释：4 行 × 12 字，再多会压到小表盘上的版本号。
- `player/AudioOutputPolicy.kt` + `player/PlaybackVolumeMode.kt` + `util/BluetoothOutput.kt`：声音输出三档（`normal` / `bt_only` / `mute`）。策略层只做判定（`effectivePercent(mode, gainPercent, bluetoothConnected)` / `isSilenced`），蓝牙连接判定单点在 `BluetoothOutput`，落盘与日志在 `PlaybackVolumeMode`（`audio-output` 同组合只打一行）。**音量最终仍走 `PlayerVolumePolicy.sanitize`**，静音档下发的是 `MIN_PERCENT`，没有另开「不发音频」的路径——「切回正常后增益还在」是自然结果，别在播放器里再拦一次。
- `util/view/PaddingSettings.kt`：三格界面边距的唯一读数口（`readPercents()`）。旧键 `paddingV_percent` 只在迁移里读一次、此后不再写；读取与迁移算法在 `util/view/RoundInsets.kt`（纯 Kotlin，单测用假 Map 钉死）。三个消费点：`activity/base/BaseActivity.kt:188` 根布局、`activity/disguise/DisguiseRoundPadding.kt:31`、`util/TerminalDialog.kt:998`。**别在别处再 getInt 这三个键**，否则迁移只走一半。
- `util/Haptics.kt`：全仓唯一的震动封装（`tick()`，30ms，无震动器 / 关震动 / 异常都静默）。业务里别再自己 `getSystemService(VIBRATOR_SERVICE)`；目前唯一调用点是播放器缩放到头提示（`PlayerActivity.kt:2602`）。

---

## 9. API 层映射表（68 个文件，改功能时定位用）

> 接口映射从「视频与播放」开始，按接口名定位。遇到 `### 7.x` 即进入补充坑点。

按功能域分组。`api/` 下 48 个 Java + 20 个 Kotlin（26.12.12 实测；`BilibiliIDConverter` 已删除，见下）。`ApiErrorText`（共用错误文案）与 `StorySeenStore`（短视频跨会话去重记忆）不是接口类，未单独列行。

### 视频与播放

| 类 | 职责 | 关键方法 |
| --- | --- | --- |
| `VideoInfoApi` | 视频详情/tag/在看/AI 总结 | `getVideoInfo(String)/(long)`、`getTags`、`getInfoByJson`、`getWatching`、`getVideoConclusion` |
| `PlayerApi` | 播放地址/字幕/下载/跳外部播放器 | `getVideoDash`、`getVideo`、`getBangumi`、`getSubtitleLinks`、`jumpToPlayer` |
| `DanmakuApi` | 弹幕收发 | `sendVideoDanmakuByAid/ByBvid`、`getVideoDanmakuSegment`、`getAllVideoDanmaku` |
| `InteractionVideoApi` | 互动视频分支 | `getEdgeInfo` |
| `RecommendApi` | 推荐/热门/入站必刷/相关 | `getRecommend`、`getPopular`、`getPrecious`、`getRelated` |
| `RankingApi` | 排行榜 | `getRanking` |
| `HotSearchApi.kt` | 热搜 | `getHotSearch`、`parseHotSearch` |
| `SearchApi` | 搜索/建议/默认内容 | `search`、`searchType`、`getBangumiFromSearchResult`、`getSearchSuggestions`、`getDefaultSearchContent` |
| `HistoryApi` | 历史记录 | `getHistory`、`reportHistory`、`deleteHistory` |
| `WatchLaterApi` | 稍后再看 | `getWatchLaterList`、`add`、`delete` |
| `ShortVideoFeedApi.kt` | 短视频 Feed 取流（`StoryFeedPager` 持会话级分页状态） | `fetchVideoUrl`、`StoryFeedPager.fetchPage` |
| `StoryFeedQuery.kt` | 短视频取流纯逻辑：参数拼装 / 降级判定 / 响应解析与去重（有 JVM 单测） | `buildParams`、`buildUrl`、`parseFeed`、`isDegradedTrackId`、`isClearlyHorizontal` |

### 动态、专栏与番剧

| 类 | 职责 | 关键方法 |
| --- | --- | --- |
| `DynamicApi` | 动态列表/详情/发布/转发/点赞/@ | `getDynamicList`、`getDynamic`、`publishComplex`、`relayDynamic`、`analyzeDynamic` |
| `OpusApi` | 图文动态与专栏正文（HTML 抓取） | `getOpus`、`likeOpus`、`analyzeCommentInfo`、`analyzeParagraphs` |
| `ArticleApi` | 专栏 cv | `getArticle`、`like`、`addCoin`、`opusId2cvid` |
| `VoteApi` | 投票 | `createVote`、`doVote`、`getVoteInfo`、`parseVoteInfo` |
| `SeriesApi` | 合集/系列 | `getUserSeries`、`getSeriesInfo`、`getSeriesByJson` |
| `BangumiApi` | 番剧/追番 | `getFollowingList`、`getBangumi`、`getSections`、`getMdidFromEpid`、`getSeasonDetail`（页内切季）、`getEpisodeFromEpid`（历史卡片续播）、`getFollowStatus`/`setFollow`（追番按钮） |
| `BangumiIndexApi.kt` | 番剧索引 / 推荐 / 动态筛选条件（26.11.07 新增） | `getCondition`/`parseCondition`（排序项 + 9 组筛选项，接口下发）、`getIndex`/`parseIndex`（`pgc/season/index/result`，返回 `hasNext` 与卡片）、`defaultFilters` |
| `TimelineApi` | 番剧时间表 | `getTimeline` |
| `TopicApi` | 话题广场 / 话题下动态列表（26.10.04 批次 6 的 C10） | `getRecommendedTopics`、`searchTopics`、`parseTopics`、`getTopicDynamicList` |
| `NoteApi` | 视频笔记（26.10.04 批次 6 的 C27 起步，26.11.23 加公开笔记） | `getNoteIdsOfVideo`、`getNoteInfo`、`getPublicNoteList`、`getPublicNoteInfo`、`parseBlocks`、`parseNoteDetail`、`parseNoteSummaries`、`hasMore`、`buildContent`、`normalizeImageUrl` |

### 用户与社交

| 类 | 职责 | 关键方法 |
| --- | --- | --- |
| `UserInfoApi` | 用户/空间/关系/资料 | `getUserInfo`、`getUserSpaceInfo`、`followUser`、`updateUserInfo`、`uploadAvatar` |
| `FollowApi` | 关注/粉丝/分组 | `getFollowingList`、`getFollowerList`、`getFollowTags`、`getUserFollowTags`、`getFollowTagUsers`、`createFollowTag`、`renameFollowTag`、`deleteFollowTag`、`moveFollowTagUsers`、`addFollowTagUsers`（`moveUsersFields`/`addUsersFields`/`joinMids`/`joinTagIds`/`checkTagName`/`tagErrorMsg` 纯函数） |
| `ReplyApi` | 评论 | `getReplies`、`getRepliesLazy`、`getRootReply`、`getReplyCount`、`sendReply`、`sendDynamicReply`、`likeReply`、`dislikeReply`、`deleteReply`、`topReply`、`uploadReplyImage`、`isReplyVisible`（`actionErrorMsg` 统一错误码文案；`topActionFor`/`containsReplyId` 纯函数） |
| `PrivateMsgApi` | 私信 | `getPrivateMsg`、`getSessionsList`、`sendMsg` |
| `MessageApi` | 消息中心/未读/消息设置 | `getUnread`、`checkMessageUnread`、`getLikeMsg/getReplyMsg/getAtMsg`、`getSystemMsg` |
| `EmoteApi` | 表情包 | `getEmotes`、`getEmoteTexts`、`getMyPackages`、`setPackage`、`analyzeEmotePackages` |
| `ImageApi` | 发动态/评论配图（选图压缩 → 上传图床） | `prepareImage`、`uploadImage`、`sniffImageType`（底层复用 `ReplyApi.uploadReplyImage`） |
| `VipApi` | 大会员 | `getVipInfo`、`addExperience` |
| `CreativeCenterApi` | 创作中心 | `getVideoStat`、`getBeUPTime` |
| `ExpLogApi` / `CoinLogApi` / `ElectricApi` / `LoginRecordApi` | 经验/硬币/充电/登录记录流水 | 各自一个 `getXxx()` |
| `BlackroomApi.kt` | 社区小黑屋（封禁公示，26.12.12 新增，主菜单入口；快照 `docs/blackroom/banlist.md`） | `getBlockedList`、`getBlockedDetail`、`parseList`/`parseOne`（纯函数，有 JVM 单测） |

### 收藏与直播

| 类 | 职责 | 关键方法 |
| --- | --- | --- |
| `FavoriteApi` | 收藏夹 | `getFavoriteFolders`、`getFolderVideosNew`、`addFavorite`、`parseFavoriteState` |
| `LikeCoinFavApi` | 视频三连/点赞/投币 | `triple`、`like`、`coin`、`favorite`、`getVideoStats` |
| `LiveApi` | 直播 | `getRecommend`、`getFollowed`、`getRoomInfo`、`getRoomPlayInfo`、`analyzeLiveRooms` |

### 登录、鉴权与基建

| 类 | 职责 | 关键方法 |
| --- | --- | --- |
| `LoginApi` | 登录（扫码/TV/密码/短信/SSO） | `getLoginQR`、`getLoginState`、`passwordLogin`、`smsLogin` |
| `CookiesApi` | Cookie/buvid/ticket | `checkCookies`、`genWebHeaders`、`getWebBuvids`、`genBiliTicket` |
| `CookieRefreshApi` | Web Cookie 刷新 | `cookieInfo`、`getCorrespondPath`、`refreshCookie` |
| `AppTokenRefreshApi` | access_token 续期 | `refreshAppToken` |
| `ConfInfoApi` | **WBI 签名**（全 api 层依赖） | `signWBI`、`getWBIMixinKey`、`sortUrlParams` |
| `AppInfoApi` | 上游服务器的崩溃上报 / 赞助 / 检查更新（公告接口已于 26.10.23 移除） | `check`、`uploadStack`、`getSponsors` |
| `TerminalApi` | **自建**服务器：公告（含上游逐条审核透传）/反馈/匿名统计/崩溃上报（见 §6.5） | `ping`、`submitFeedback`、`uploadCrash`、`checkAnnouncement`、`getOwnAnnouncementList` |
| `ServerTimeApi.kt` | 证书时间校验失败后**明文** http 取 B 站服务器时间，只用于「设备时间错误」提示（26.10.27） | `fetchServerMillis`、`parseNowMillis` |
| `BilibiliIDConverter` | av/bv 互转（纯函数） | ~~`bvtoaid`、`aidtobv`~~ **26.09.11 已删除**（全工程 0 调用） |

### 网络出口的 5 个例外

`api/` 里只有 5 处**绕过** `NetWorkUtil` 的 `get`/`post` 封装自己拼 `Request`，因此不受它的解压/重试/Cookie 管理保护：

1. `ReplyApi.java:190-208` `uploadReplyImage`（multipart，不处理 br/gzip）
2. `UserInfoApi.java:291-303` `updateUserInfo`（自带 `decompressResponse`）
3. `UserInfoApi.java:330-348` `uploadAvatar`
4. `ReplyTranslateApi.java` `translateReplies`（gRPC 二进制 body，手动拼帧与头；复用 `NetWorkUtil.getOkHttpInstance()` 的共享 client，故 CookieSave/HttpTrace 两个拦截器仍生效）
5. `ServerTimeApi.kt` `fetchServerMillis`（明文 http，**独立 client、不带 Cookie、不挂任何拦截器**——绝不能改走主客户端）

前三者均手工拼 Cookie 头；第 4、5 项是游客可用的公开接口，不带 Cookie。改这几个方法时不要假设 NetWorkUtil 的行为。

### 纯函数可测点

已抽成 static/object、只依赖 `org.json`、可直接 JVM 单测：
`HotSearchApi.parseHotSearch`、`FavoriteApi.parseFavoriteState`/`buildMediaId`、`OpusApi.analyzeCommentInfo`/`analyzeParagraphs`、`VoteApi.parseVoteInfo`、`EmoteApi.analyzeEmotePackages`、`LiveApi.analyzeLiveRooms`、`BangumiApi.analyzeSection`/`analyzeEpisode`、`VideoInfoApi.analyzeTags`/`analyzeUgcSeason`/`getInfoByJson`、`ReplyApi.analyzeReplyArray`、`SeriesApi.getSeriesByJson`、`DynamicApi.parseAtContent`、`ConfInfoApi.getWBIMixinKey`/`sortUrlParams`、`CookiesApi.hmacSha256`。（原列表里的 `BilibiliIDConverter.bvtoaid`/`aidtobv` 已于 26.09.11 随死代码删除。）

**不可单测**（内部发网络 / 依赖 Context / 弹 UI）：`DynamicApi.analyzeDynamic`、`MessageApi` 全部解析（SpannableString）、`PrivateMsgApi.getPrivateMsgList`、`LikeCoinFavApi.getVideoStats`。

**测试覆盖现状（26.11.02 实测，公开配置口径）**：`app/src/test/` 109 个测试类 / 1133 个用例（更早一次注入 `private/` 的实测为 106 类 / 1116 例；两个 flavor 各跑一遍、0 失败）；api 层有 11 个类的解析函数被覆盖（`HotSearchApiTest`、`FavoriteApiTest`、`FollowApiTest`、`OpusApiTest`、`PrivateMsgApiTest`、`BangumiApiTest`、`DynamicApiTest`、`TopicApiTest`、`NoteApiTest`、`WatchLaterApiTest`、`ReplyTranslateApiTest`，另有 `PlayerApiPbpTest`、`ReplyApiTest`、`ReplySortTest`、`ReplyTranslationTest`、`MessageApiBusinessIdTest` 覆盖部分纯逻辑）；`ui/appearance/` 下有 4 个测试类——`ColorSchemeTest` 覆盖 7 套主题的 `key → style` / `key → 色表` / 中文显示名映射、无 key 时的默认值、以及色表缓存的失效与读取次数；`CornerStyleTest` 覆盖圆角两档与「档位 → 覆盖样式」映射；`FontStyleTest` 覆盖字体文件头校验（含 WOFF 专门拒绝）与「未配置不加载」的性能约定；`AppearanceManagerTest` 覆盖外观版本号与唯一写入入口；`PerformanceManagerTest` 覆盖档位换算与图片/分页参数（见 §7.10）；`ApkVerifierTest` 覆盖更新包校验的判定规则（见 §7.11）；`SettingsKeysTest` 把 `player`/`play_qn`/`bangumi_update_notify_enable` 三个磁盘键名钉死（见 §7.12）；`PrivateMsgApiTest` 另覆盖会话列表解析（含 `top_ts`）、`opTypeForTop` 的 0/1 映射（见 §7.13）与图片消息 content 的字段/单位换算（见 §7.14）；`MsgNotifierTest` 覆盖新消息通知的提醒判据与正文拼装（见 §7.15）以及追番更新的文案；`BangumiApiTest` 覆盖追番列表解析（见 §7.16）；`BangumiUpdateCheckerTest` 覆盖追番快照序列化与更新判定（见 §7.16）。

### API 层的坑

1. **解析里发网络**：`DynamicApi.java:844` 在 `analyzeDynamic` 内调 `BangumiApi.getMdidFromEpid`；`PrivateMsgApi.java:59,75` 在解析里调 `UserInfoApi` → 无法纯测 + N+1 请求。
2. **解析依赖 UI/Context**：`DynamicApi.java:1085`（`BiliTerminal.context`）、`MessageApi.java:128/145/232/320`（SpannableString）、`LikeCoinFavApi.java:71`（`MsgUtil.err` 报错——原先的弹窗已不存在，26.10.10 复核）、`AppInfoApi.java:33-85`（网络 + SharedPreferences + 弹窗混在一起）。
3. **api 类做 UI 跳转/下载**：`PlayerApi.java:48-56`（startActivity，`:55`/`:69`）、`58-100`（DownloadService）、`426-520`（拼 Intent）。
4. **重复实现**：视频卡片解析 **21 处**（`RankingApi`、`RecommendApi`×4、`WatchLaterApi`、`SearchApi`×3、`SeriesApi`、`FavoriteApi`×2、`UserInfoApi`、`HistoryApi`、`BangumiApi`、`MessageApi`×3、`DynamicApi`×2、`VideoInfo.java`。**本节此前写的「7 份」是过时数据**，26.08 快照写的「19 处」也偏低——26.10.04 实测 21 处（`SearchApi.java:177` 的番剧搜索分支与 `DynamicApi.java:826` 是漏计项）；`ReplyApi.sendReply` 两份；`DanmakuApi` 发送两份；`VideoInfoApi.getVideoInfo` 两份；解压逻辑 `NetWorkUtil` 已有一份、`UserInfoApi.java:354` 又写一份。**改一处记得 grep 其余几处。**
5. **参数写错**：`PlayerApi.java:310` `.put("fnvar",0)`（应为 `fnver`）；`DanmakuApi.java:93` `segment_index` 从 1 开始（`:80` 的 javadoc 却说从 0，调用点 `:133`/`:144`）。**（`ReplyApi.likeReply` 硬编码 `type=1` 已于 26.09 修复：`ReplyApi.java:341`/`:356` 改为显式 `REPLY_TYPE_VIDEO` 的兼容重载，真实类型由 `ReplyAdapter.kt:389/414` 传入。）**
6. **硬编码**：弹幕 XML 地址重复 3 处（`PlayerApi.java:112,250,328`）；URL 散落在方法体内，无常量表。**（`AppInfoApi` 的 4 处明文 `http://` 已于 26.09.13 全部改为 `https://`，见 `AppInfoApi.java:143,162,184,207` 与 §6.4。）**
7. **全局可变状态**：`SearchApi.java:34-41` 的 `SEID_BY_KEYWORD`（26.10.10 复核：旧的两个 `static seid/search_keyword` 字段**已删除**，现按关键词隔离并用 LRU 限制 16 条）、`ConfInfoApi.java:42-54` 的 WBI 缓存、`LoginApi.java:31-32` 的 `oauthKey`/`tvAuthCode`。
8. **SharedPreferences key 混用（csrf 部分已于 26.10.04 批次 2 收敛，`player`/`play_qn` 于批次 4 收敛）**：字面量 `"csrf"`（`HistoryApi:38,73`、`WatchLaterApi:118,129`、`DanmakuApi:33`）与常量 `SharedPreferencesUtil.csrf`（`EmoteApi:52`）曾并存，现已统一改调 `NetWorkUtil.currentCsrf()`（见 §6.1）；`"player"`/`"play_qn"` 的 13 处字面量已全部改调 `SettingsKeys.PLAYER`/`PLAY_QN`，第三处定义 `SharedPreferencesUtil.player` 死字段已删（见 §7.12）。其余 key（`mid`、`player_show_viewpoints` 等）仍有字面量，尚未收敛。

---

### 7.56 收藏夹管理页：内容管理入口 + 资源类型 + 清空失效（26.10.29）

- **入口换了语义**：长按收藏夹打开的 `activity/user/favorite/FavoriteFolderEditActivity.kt` 从「编辑收藏夹」升级成「收藏夹管理」（顶栏与 manifest `label` 共用 `text_activityfavoritefolderedit_06`，值已改成「收藏夹管理」）。`adapter/favorite/FavoriteFolderAdapter.kt` 的长按**不再拦默认收藏夹**（原来 `!folder.isDefault` 直接 toast 拒绝）——因为内容管理只在这个页面有入口，而默认收藏夹的内容同样要能管理。默认夹进来只显示 `hintDefault` 提示，隐藏 `groupInfo`（改名/简介/隐私/保存）与 `groupDanger`（删除夹），也**不再弹**「默认收藏夹不能编辑或删除」的 toast（改成常驻文案，少一次打扰）。
- **页面结构（`res/layout/activity_favorite_folder_edit.xml` 整文件重写）**：照 `activity_edit_user_info.xml` 的单卡片编辑页模板——顶栏 `pageName`+`timeText` 不变；`RotaryScrollView` 内依次 `hintDefault` → `groupInfo`（12sp `?android:attr/textColorSecondary` 小标题 + `editTitle`/`editIntro` 裸 `@drawable/background_edittext` + `radioPrivacy` + `btnSave` 卡片行）→ 「内容管理」小标题 → `btnBatchDelete` / `btnCleanInvalid` 两张单行卡片（`xxxTitle` + `xxxDesc` 走 `MarqueeTextView` + `xxxArrow`）→ 「危险操作」小标题 + `btnDelete` 卡片行（`@color/status_error`）。**卡片不写 `cardBackgroundColor`**：7 套主题的 `materialCardViewStyle` 已经统一了底色/圆角/描边，布局里再写死颜色就会在亮色主题下翻车。
- **新增行没有图标**：`drawable/icon_*.xml` 的 stroke/fill 全部硬编码 `#ebe0e2`，亮色主题下对比度极低，且 `cell_setting_nav` 不自带 tint——所以内容管理两行只用「标题 + 描述 + 箭头」，不做「图标 + 标题」。
- 夹内内容多选与批量操作属可选私有功能，实现不在开源仓；开源构建下管理页不显示多选入口。
- **资源的类型位必须按真实类型拼（这是一个真 bug 的修复）**：`resources` 的 `{id}:{type}` 里 `2`=视频稿件（avid）/`12`=音频（auid）/`21`=视频合集（合集 id），原来 `buildResources()` 一律写 `:2`，对音频/合集条目就是错的 id 语义。`model/VideoCard.java` 末尾追加 `public int favType = 2;`（Parcelable **只能追加在末尾**，见 §7.20 的顺序警告），`getFolderVideosNew()` 用 `normalizeFavType(video.optInt("type"))` 填它，`buildResources()` 按卡片类型拼串，`deleteFavorite(aid, favType, mediaId)` 新增三参重载（两参旧重载委托它，`FolderChooseAdapter` 调用点不用改）。**没有引入 `x/v3/fav/resource/batch-del`**：项目既定策略是写操作全部收口 `batch-deal`（见 §7.24），两者能力重叠。
- **「清空失效内容」只认 media_id**：`api/FavoriteApi.cleanInvalidResources(mediaId)` → `POST x/v3/fav/resource/clean`，form 只有 `media_id` + `csrf`，`mediaId <= 0` 直接返回 `-400`；成功 `data` 是 `0` 而非条数，所以**提示只说「清理完成」，不谎报清了几条**，也不做「可清理数量」预检（接口快照里没有 `folder/clean-state`）。UI 侧 `confirmCleanInvalid()` 走 `TerminalDialog.confirm(...)`（确认文案强调不可恢复），成功提示后同样 `setResult(RESULT_OK)`。
- **文档同步**：能力表在 `docs/FEATURES.md` §8.1/§8.2/§8.3/§8.5，接口结论（clean 的 `data=0`、batch-del 仍不接）在 `docs/bilibili-api-notes.md` §6。

---

### 7.57 播放器内切换 1080P：播放链路必须按清晰度选接口（26.10.30）

- **根因不是 UI，是取流**：播放器内切清晰度原来一律 `PlayerApi.getVideo()`（`fnval=1` 的音视频合一 MP4），这条流**清晰度天花板就是 720P**，`qn=80` 会被服务端降级成 `quality=64`；但响应的 `accept_quality` 里**照样列出 1080P/1080P+**，所以界面能看到 1080P、点了却没有效果（`docs/bilibili-api-notes.md` §3.12 记了实测）。1080P 及以上只有 DASH（`fnval=4048`）拿得到，而 DASH 是「纯视频 + 纯音频」两条流，播放侧必须自己起第二路音频。
- **判据抽成纯函数**：`player/PlayerStreamPolicy.kt` —— `QN_720P = 64`、`requiresDash(qn) = qn > 64`、`isPlayableDash(videoUrl, audioUrl)`（缺任一条就不能当 DASH 播，回退合一 MP4）、`isRemoteAudioTrack(url)`（`http(s)://` 前缀；本地缓存双文件仍是文件路径）。`PlayerStreamPolicyTest` 6 例钉死。
- **取流入口**：`PlayerApi.getPlaybackVideo` / `getPlaybackBangumi` 是播放侧唯一入口——`qn>64` 先试 `getVideoDash` / 新增的 `getBangumiDash`，`isPlayableDash` 不成立就清掉 `dashData/audioUrl` 并回退 `getVideo` / `getBangumi`。`getVideoDash`/`getVideo`/`getBangumi` 的 `accept_*` 解析统一走 `fillQualityLists`，dash 落字段统一走 `applyDashStreams`。**番剧也有 `getBangumiDash`**（`pgc/player/web/playurl` + `fnval=4048&fourk=1`，`result` 下取 `dash`），否则番剧永远拿不到 1080P。
- **播放器侧**：`audioTrackUrl` 现在承载两种东西——本地双文件路径与在线 DASH 音轨 URL；`initAudioTrack()` 先按 URL 形态分流，远程走新增 `initRemoteAudioTrack()`（`android.media.MediaPlayer` + `setDataSource(Context, Uri, headers{Referer/User-Agent/Cookie})` + `prepareAsync()`）。**必须用带 `Context`/`Uri` 的重载**：`MediaPlayer` 没有 `setDataSource(String, Map)`，只用 `setDataSource(String)` 拿不到带 Referer 的 CDN 流（403）。
- **失败兜底只回退一次**：音轨 `onError`/初始化异常 → 先 `retryRemoteAudioTrack()`（600ms 后同 URL 重试，`MAX_DASH_AUDIO_RETRY = 1`，`dashAudioRetryCount` 每次切清晰度/重新载入归零）→ 仍失败才 `onHighQualityAudioFailed()` → `applyQuality(64, allowDash = false)` 切回 720P 合一 MP4；`dashAudioFallbackInFlight` 防重入（否则反复重建播放器）。`applyQuality` 是 `switchQuality` 拆出来的唯一落地路径（`switchQuality` 只负责 `requiresDash` 判据），切P（`switchToOnlinePage`）与互动跳转（`jumpToInteractionPage`）也都改走 `getPlayback*` 并把 `playerData.audioUrl` 带进 `doSwitchPage(..., newAudioTrackUrl)` / `audioTrackUrl`。
- **`-38` 的真正根因：对 preparing 中的音轨 `seekTo`**（26.10.30 模拟器实测钉死）。切清晰度时远程音轨刚 `prepareAsync`，`currentPosition` 固定是 0，而 `video_now` 已经续播到十几秒；`progressChange` 的偏差校正（>800ms 就 seek）因此对**还没 prepared** 的 `MediaPlayer` 调 `seekTo` → 框架以 `INVALID_OPERATION`(-38) 直接回调 `onError` → 刚切好的 1080P 音轨被判死、回退 720P，用户看到的就是「一切 1080P 就被踢回 720P」。修法是加 `audioTrackPrepared` 守卫（远程 `onPrepared` 里置真、`releaseAudioTrack` 置假），校正只在它就绪后生效。
- **只纠「还在变大」的漂移，不纠固定偏差**：两路时钟基准天然差一截（模拟器上稳定 ~850ms，视频渲染慢），拿绝对偏差当判据会每 2~5 秒 seek 一次音轨（听感持续一顿一顿）。`progressChange` 因此先采样一次偏差当基线（`audioDriftBaseline`/`audioDriftSampled`），之后只有偏离基线超过 800ms 才对齐；用户拖动（`seekToVideo`）后基线作废重采样。
- **回退时不要覆盖清晰度列表**：回退成合一 MP4 后服务端 `accept_quality` 只剩 720P/360P，直接覆盖会让用户再也点不到 1080P（连重试入口都没了）。`applyQuality` 只在「新列表最高档不低于旧列表最高档」时才替换 `qnStrList/qnValueList`。
- **倍速同步到音轨（26.10.30 初版，26.10.31 证伪）**：DASH 双流下两路各走各的，当时新增 `applyAudioSpeed()` 用 `PlaybackParams`（API 23+）把倍速同时下发到外部音轨，接在 `applySpeedFromSeekbar` / 倍速滑条 / 长按三倍速 / `endLongPressBoost` / 两处音轨 `onPrepared`。**模拟器实测证明这条路走不通**：`IjkMediaPlayer.setSpeed` 在「没有音轨的纯视频流」上不生效——视频位置 10.6s 墙钟只走 10.6s（恒 1.0000x），而同一次 `MediaPlayer.setPlaybackParams(2.0)` 是生效的 → 音频一路领先，`progressChange` 的 800ms 基线校正每 ~1.3 秒把音轨 seek 回来一次（69.4s 内 47 次、每次回拉 700~1000ms），听感就是「两路声音重叠、有一路跟不上」。根因：ijk 的变速靠音轨时钟 + `soundtouch` 驱动，**纯视频流没有可缩放的音频时钟，倍速必然不生效**（这也是 `setDisplay()` 里 `soundtouch=1` 一直开着的原因）。这是 **stock ijkplayer 的行为**，26.10.31 已用内核补丁修掉，见下一条。
- **26.10.31 最终修法：给 ijkplayer 打内核补丁，让纯视频流也真倍速**。问题在 ijk 内核而不是应用层（见上一条），所以直接改源码：`ijkpatch/0001-ffplay-video-playback-rate.patch` 在 `compute_target_delay()` 里只在「无音轨 + 倍速 != 1」分支把帧间隔除以 `pf_playback_rate`（PTS/时钟不动，进度条、弹幕、seek 都不用改）；`ijkpatch/0002-ffmpeg-hevc-termios-b0.patch` 修 arm 上 NDK `<termios.h>` 的 `B0` 与 HEVC `TAB_MVF_PU(B0)` 撞名导致 ffmpeg 编不过。两个补丁在 `bilibili/ijkplayer 30eb944` + `Bilibili/FFmpeg ff4.0--ijk0.8.8--20210426--001` 上编译通过，**三个 ABI（arm64-v8a / armeabi-v7a / x86）的 `libijk{ffmpeg,player,sdl}.so` 随包发布**（`app/libs/`）。构建要点（NDK **r14b** 而非 r21e、`module-lite-hevc` + flac/vp9/vp8、`--disable-bsf=eac3_core`、Windows 克隆的 CRLF 与符号链接退化）全记在 `ijkpatch/README.md`。
- **应用侧回到「倍速就是真倍速」**：`applyAudioSpeed()` 恢复跟随倍速（`PlaybackParams.setSpeed(speed)`，API 23+；KDoc 说明视频那一路能变速靠的就是上面那个补丁）。新增 `longPressBoostActive` + `effectiveSpeedValue()` + `boostLabel()`：长按 3x 不再直接 `setSpeed(3f)`，而是把「有效倍速」交给 `applySpeedFromSeekbar()` 统一下发，松手即回滑条档位。**已删除**26.10.31 早间的「倍速换合一 MP4」绕行（`player/PlayerSpeedStreamPolicy.kt` 及其单测、`PlayerActivity.syncStreamForSpeed()`、`applyQuality` 的 `fromSpeedSync` 参数、`userQuality`/`streamSyncPending` 字段、三条相关文案）。保留 `PlayerApi.applyActualQuality()`：`getVideo`/`getBangumi` 用响应 `data.quality` 回填 `playerData.qn`，保证界面档位与实际流一致。
- **历史教训（26.10.31 早间那条路，已撤）**：先试过「倍速时把片源换成自带音轨的合一 MP4」（`applyQuality(qn, allowDash = false)`、`syncStreamForSpeed()` 挂在倍速入口），并让 `applyAudioSpeed()` 恒设 1x 以免两路分叉。放弃原因：① **登录态 + 大会员实测 `fnval=1&qn=80` 仍被降级成 `"quality":64,"format":"mp4720"`**，720P 是合一 MP4 的硬天花板，等于强制降清晰度；② 本地老缓存「纯视频 + 独立 m4a」在非 1x 下只能不变速；③ 旧版播放链路（a8dfe06 之前）本就只有一个 `durl[0].url`（合一流），修完不该比旧行为更差。这条弯路也解释了用户「以前 1080P 能倍速」的体感：旧版设置里选 1080P 时实际播的是 720P 合一流。
- **短视频播放器的选项列表是独立一份，别指望默认项兜底（26.11.14）**：`ShortVideoPlayerActivity` 的 `shortVideoOptions` 传给 `IjkPlayerBridge.createPlayer(options)` 后，`options == null` 那套默认项（含 `play-audio` / `play-video`）**完全不生效**，所以「长视频有、短视频没有」的选项会让同一条播放链路行为不一致——26.11.14 抓到的是 `soundtouch`：它是 ijk 变速的前提（默认 0，靠 soundtouch 拉伸音轨让音轨时钟加速、视频再跟随音轨时钟），缺它时 `setSpeed` 只改 `pf_playback_rate` 属性、实际播放仍是 1x，而按钮文案照旧显示 3.0x，表现为「长按三倍速失效」。
- **重同步连续 seek 的修法**：`MediaPlayer.seekTo` 是异步的，seek 未落地时 `currentPosition` 仍报旧值，下一拍 `progressChange` 会把「seek 还没生效」当成新漂移而继续 seek（模拟器 1x 下冒出 3 连 seek，听感是音频连跳三下）。所以重同步分支 seek 之后除了 `audioDriftSampled = false`，还要 `audioResyncSuppressMs = nowElapsed + AUDIO_RESYNC_COOLDOWN_MS`（沿用 1200ms 常量）进冷却期。
- **两个仍在的坑**：① `fnval=1` 的合一 MP4 自带音轨，**绝不能再挂外部音轨**（会两轨同时出声，见 §7.4 的 B1）；② DASH 流地址约 120 分钟过期（§7.35），超长视频中途 `reconnect_streamed` 重连用的是同一条过期 URL，可能 403 —— 目前未处理，属已知遗留。
- **实测（26.10.31，`emulator-5554` / AVD `wear5` / Android 14 x86_64，补丁版 `libijk*`）**：① 本地 DASH 双文件夹具 @2x：`本地进度` 每 15.1s 前进 30.3s = **2.00x**，`音频轨道重新同步` 只在起播对齐 1 次（补丁前每 ~1.3s 一次），`dumpsys media.audio_flinger` 同刻只有 1 条活跃 AudioTrack（**没有双路出声**）；@1x：resync 0 次、1.0x。② 在线 DASH 纯视频流（HTTP 夹具）@2x：进度上报 15s→30s→45s 各用时 ≈7.5s = **2x**。③ 合一 MP4 @2x 与补丁前一致 ≈2x（音频主时钟路径未受影响）。
- **验证边界**：模拟器上「在线 DASH 双流 + 外挂音轨」没跑通——宿主 HTTP 夹具只能经 `adb reverse` 给 ijk 用，媒体服务进程连不上；`10.0.2.2` 又被宿主防火墙挡住。所以该组合用「本地双文件夹具」等价验证（同一条 ijk 视频路 + 同一个外挂 MediaPlayer）。**arm 真机（手表）尚未实测**；未登录账号实际只拿到 DASH 的 720P 视频流，1080P 画面本体仍需登录（480P+）与大会员（1080P+/60fps）真机复核。
- **26.12.17 复核：外挂音轨重新接回倍速**。当前 `main`（7c945310 之后）的 `PlayerAudioOutput.lockSpeedForExternalAudio()` 仍把音轨分离缓存锁在 1x，因为已提交的 `app/libs/arm64-v8a/libijkplayer.so` 里没有纯视频流倍速补丁（`outputs/ijk-lab` 的 fork `ff_ffplay.c` `compute_target_delay()` 也缺那段 `else if`）。本轮在 fork 重新加回 `else if (ffp && ffp->pf_playback_rate > 0.0f && ffp->pf_playback_rate != 1.0f) { delay /= ffp->pf_playback_rate; }`、只增量重编 `libijkplayer.so` 覆盖 `app/libs/arm64-v8a/`。应用侧新增 `PlayerExternalAudioSpeedPolicy.supportsPlaybackParams(sdkInt)`（API 23+）；`applySpeedToExternalAudio(speed)` 在倍速滑条/长按加速/音轨起播时下发 `PlaybackParams().setSpeed(speed).setPitch(1.0f)`，外挂音轨暂停时延后到起播，API<23 或设备抛异常时才回退 `lockSpeedForExternalAudio()`。`PlayerControlGestures.applySpeed` 与长按加速两处都接；`releaseAudioTrack()` 重置 `externalAudioSpeedApplied`。线上已有 fork 的原生补丁与 App 侧调用要一起生效，**别只改一边**。真机未验证（adb 无设备），需要人工听 2x / 3x / 自定义 1.37x 下音画是否齐、起播/暂停后恢复是否仍同步，以及不支持 PlaybackParams 的设备是否仍是锁 1x 的回退路径。
- **第二轮（26.10.30 晚）补齐 4K 与权限锁定**：
  - 播放链路改为**一律先试 DASH**（`getPlaybackVideo`/`getPlaybackBangumi` 不再用 `requiresDash` 分流）。原因不是低档位只能 DASH 拿，而是清晰度面板要靠 DASH 的完整档位清单：`fnval=1` 会按请求档位裁剪，720P 请求只回 `accept_quality:[64,16]`，1080P60/4K **整个从清单里消失**，面板上连可提示的锁定项都没有。只有 DASH 取流失败/缺音轨时才回退合一 MP4。
  - 取流请求的 `qn` 固定为 `PlayerApi.QN_REQUEST_MAX = 127`（8K 档）：`qn` 在 DASH 下不决定返回哪条流（真正播哪档由 `DashData.getVideoStream(playerData.qn)` 决定），只决定**清单宽度**。用低档请求会让更高档整体消失——下载侧 `QualityChooserActivity` 一直用 `qn = 127` 就是同一个原因。
  - **权限判据抽成 `player/QualityAccessPolicy.kt`**：`maxUnlockedQn(loggedIn, vip)` = 未登录 720P(64) / 非大会员 1080P(80) / 大会员不限；`isLocked(qn, ...)`；`needsLocked4kHint(values, ...)`。`QualityAccessPolicyTest` 9 例。
  - **账号状态缓存 `util/AccountStateStore.kt`**：`State(loggedIn, vip)`，来源是 `x/web-interface/nav` 的 `data.isLogin` 与 `data.vip.status`（项目里此前没有任何地方缓存登录/大会员状态）；`cached()` 读 SharedPreferences，`refresh()` 网络补查并落盘，无本地凭据（cookies/mid）时直接判未登录。`clampQuality(qn)` 把超权请求夹到权限内——服务端对超权请求会降级发流，有时比权限内最高档还低（实测 `play_qn=80` 匿名起播拿到 852x480），夹紧后界面档位与实际流才一致。
  - **播放器清晰度面板**：`QualitySelectorAdapter` 新增 `lockedMaxQuality` 与 `onLockedItemClickListener`，锁定项用 `icon_player_lock` 叠在按钮右侧 + `alpha=0.55`，点击只弹提示不切换；提示按档位分三种——`qn>=120`「4K 超清需要开通大会员」、未登录「登录后可选择 1080P 及以上的清晰度」、非大会员「开通大会员后可选择 1080P60 帧及以上的清晰度」。**4K 档位服务端对没权限的账号根本不下发**（实测匿名 `qn=127&fnval=4048` 只回 `[116,80,64,32,16]`），所以没权限时在列表末尾补一个锁定项当提示位；有权限（大会员）时**不补**——服务端会下发真实 120，硬补会在没有 4K 源的视频上造出假档位。
  - **设置页按权限隐藏而不是标锁**：`SettingQualityActivity.qnMap` 加了 `1080P60→116 / 4K→120`，列表先按 `cached()` 渲染、后台 `refresh()` 后按 `maxUnlockedQn` 过滤重渲染——设置项没有「点一下看提示」的语境，留一堆点不动的选项更迷惑。
- 文档同步：`docs/bilibili-api-notes.md` §3.12（取流结论）、`docs/FEATURES.md`（播放清晰度）、`docs/review/fix-progress.md`（本轮实测结论）。

---

### 7.59 本地文件交给外部播放器：FileProvider 只认主卷，外置卷必须走自建 provider（26.11.01）

- **现场**：用户（Android 6.0 手表）把设置里「缓存路径」改到外置 SD 卡后，点缓存视频用凉腕播放器（`com.aliangmaker.media`）播放就崩：`java.lang.IllegalArgumentException: Failed to find configured root that contains /storage/5C00-1D0E/Android/media/com.RobinNotBad.BiliClient.coexist/<标题>/video.mp4`，栈顶是 `FileProvider.getUriForFile`（经 `PlayerApi.getVideoUri` 的 R8 内联帧）。
- **根因**：`androidx.core` 的 FileProvider（1.13.1 源码实测）解析 `file_paths.xml` 时，`<external-path>` 取 `Environment.getExternalStorageDirectory()`、`<external-media-path>` 取 `getExternalMediaDirs()[0]`、`<external-files-path>` / `<external-cache-path>` 取对应数组的 `[0]` —— **全部是主卷**。外置卷（`/storage/XXXX-XXXX/...`）上的路径一个根都匹配不到。XML 是编译期资源，没法按当前挂载的卷动态长根；历史上能覆盖它的 `<root-path path="" />` 已被审计 M12-e 删掉（那条等于把 `/data`、`/system` 一起登记进可授权范围）。
- **改法**（两级 + 兜底，任何一级失败都不许崩）：
  1. `PlayerApi.getVideoUri()` 先照旧走 FileProvider（主卷 / 应用外部缓存目录这些最常见情形行为不变）；
  2. 只捕获 `IllegalArgumentException`（正是「路径不在配置根内」的异常类型），改走新增的 `util/LocalFileProvider`：只读 `ContentProvider`，authority `${applicationId}.LocalFileProvider`，URI 形如 `content://<authority>/f/<Uri.encode(规范绝对路径)>`；
  3. 两级都拿不到 URI（路径不在任何存储卷内等极端情况）时**返回 null**，`jumpToPlayer` 回落 `buildTerminalPlayerIntent()` 用内置播放器打开并提示 `msg_player_local_share_fallback` —— 分享文件失败绝不能把缓存页带崩。
- **根目录怎么来**：`util/SharedFileRoots.collect(context)` 运行时收集 —— 主卷根（`Environment.getExternalStorageDirectory()`）+ 每块卷上的应用专属 `files` / `cache` / `media` 目录（`getExternal*Dirs()` 的**全部**元素，不是只取 `[0]`）+ **由这些目录里的 `/Android/` 段反推出的卷根**（覆盖用户把缓存设到 SD 卡上非 `Android/media` 目录）+ 内部 `filesDir/video`（外部存储都取不到时的降级缓存目录，只登记这一个子目录，不是整个 `filesDir` / `cacheDir`）。反推是因为 minSdk 19 上没有「列出所有卷根」的公开 API（`StorageManager.storageVolumes` 要 API 24）。
- **归属判断是纯函数**：`util/SharedFilePolicy`（`isUnder` 分段前缀、`volumeRoot` 反推、`findContainingRoot` 取最长根、`volumeRoots` 去重），`SharedFilePolicyTest` 14 例钉死「`/a/bc` 不在 `/a/b` 下」「根只剩 `/` 不算共享根」「`/data/user/0/...` 反推不出卷根」「多余斜杠不会被误判成包含」这些边界。
- **安全边界**（与审计 M12-e 的收窄口径一致，别为了省事再加回 root-path）：`android:exported="false"`（只有本应用能构造 URI）+ `grantUriPermissions="true"`（外部应用只能靠 `ACTION_VIEW` 的一次性读授权拿到那一个 URI）；`openFile` 只接受 `"r"`，`insert` 抛异常、`update` / `delete` 返回 0；解析 URI 时先 `canonicalPath`（消解 `..` 与符号链接）再要求落在共享根内；`query` 只回答 `DISPLAY_NAME` / `SIZE`，不提供任何枚举能力。
- **一个容易写错的地方**：URI 里把整条绝对路径当成**一个** pathSegment —— 先 `Uri.encode(路径)`（`/` 会被编成 `%2F`）再 `appendEncodedPath()`，解析端 `uri.pathSegments` 才恰好是 `["f", 原路径]`（`resolveFile` 的 `segments.size != 2` 校验依赖它）。`appendPath(canonical)` 是等价写法（它内部同样会 `Uri.encode`，`/` 同样变 `%2F`）；**别用 `path()` / `encodedPath()`**，那两个设置的是整条 path、不是追加段。中文 / 空格 / 《》/ `%` 的编码往返在 API 19~34 上一致（`%` 不在 `Uri.encode` 的保留集合里，会编成 `%25`，不会被当成已有转义）。
- **验证口径**：设备侧 logcat 应出现 `文件不在 FileProvider 配置根内（多为外置卷），改走 LocalFileProvider：<路径>`，外部播放器进程能 `openInputStream` 读到字节；回归项是主卷默认目录仍然走 `content://<包名>.FileProvider/...`（外部播放器照旧能播）。

### 7.60 播放器界面按钮：注册表 → 布局存档 → 槽位渲染三层，以及「收纳格就是一个空组」的实现坑（26.11.15）

- **按钮图鉴**使用 `PlayerButtons.ALL` 的名称和图标。新增按钮时同步补充 `PlayerButtonGuide.descriptions`，由 `TutorialStoreTest` 核对覆盖范围。`Tutorials.playerButtons` 只供手动打开，管理页重看走 `PlayerButtonGuideActivity`，入口显隐与教程进度分别保存。
- **三层各管一件事，改按钮只动第一层**：`player/PlayerButtons.kt` 是唯一注册表（`Button(key, nameRes, iconRes, settingsGroup, action, textOnly, mayHide)` + `ALL`）；`player/PlayerUiLayout.kt` 是**纯 Kotlin** 的存档编解码（`Region.LEFT(5)/RIGHT(5)/BOTTOM_LEFT(3)/BOTTOM_RIGHT(3)`、`Slot.Button` / `Slot.Group`，序列化串 `1;lock,speed;danmaku,rotate,{a+b};…`，非法结构整体回退 `DEFAULT`）；`player/PlayerButtonSlots.kt` 负责把 `activity_player.xml` 里 `button_pool` 的真身搬进四个区，同一个按钮摆在两处时**后摆的那处是影子**（点击转发 `primary.performClick()`）。
- **收纳格＝空组，不是另一种按钮（26.11.15 第二轮统一）**：以前「更多」既是注册表里的一个按钮（`PlayerButtons.MORE`），又是收纳逻辑的开关，设置页因此有「加一个按钮」「加一个收纳格」两条入口且两者行为不同步。现在只有一个类型两种状态——`Slot.Group(keys)`：`keys` 非空＝固定组（逻辑与改造前完全一样），`keys` 为空＝**收纳格**（展开内容＝`PlayerUiLayout.unplacedKeys(layout)`，即没摆进任何槽位、含组内成员的按钮）。`PlayerButtons.MORE = "more"` 降级成**旧存档标记**（不在 `ALL` 里）：解析时独立的 `more` 单格、`{more}` 整组都迁移成空组，`{a+more}` 里的 `more` 清掉。组里 0 个或 1 个成员都**不拆散**（设置页移掉最后一个成员时这一格留着变回收纳格，删格子要单独点「移除这一格」）。
- **坑 1：默认布局已经把 19 个按钮全摆满了**。`DEFAULT_RIGHT_GROUP` 含 11 项（含 seek_back / seek_forward），加上左 2 + 右 2 + 底 4 正好等于注册表里的**全部**按钮 → `PlayerUiLayout.unplacedKeys()` 恒为空 → 收纳格被 `refreshEmptyGroups()` 直接 `GONE`，表现是「设置页能加、播放页看不见」。**新增角色类按钮时故意不放进 `DEFAULT`**，收纳格才有内容；设置页的说明文案也把这条写明了。
- **坑 2：收纳格没有真身**。它不是一个按钮（`buttonViewById("more")` 返回 null，`Slot.Group` 的空档位走 `PlayerButtonSlots.overflowKeys()`），所以老存档里那个独立的 `more` 槽位必须在 `parseSection` 里迁移成空组，否则用户升级后这一格连同收纳内容一起消失；`Slot.Group` 里也不许留 `more`（`parseSection` 已 `.filterNot { it == MORE }`），否则会得到点不动的死格子。影子同步按 `drawable` 引用比对（`mirrorDrawableSource`），真身 `setImageResource` 换图后 400ms 内影子自动跟着换（点赞实心 / 空心就靠这条）。
- **坑 3：播放页内的卡片必须登记进 `hideAllCards()`**。`layout_card_bg` 是全屏遮罩，点它调 `hideAllCards()` 把已知卡片逐个置 `GONE`；漏加一张，切到别的卡片后那张会以半透明状态压在画面上。26.11.15 新增的 `action_card`（睡眠定时 / 投币 / 收藏共用一张壳子，行内容运行时填）已加进去。
- **坑 4：`DownloadActivity` 对 `cover` / `danmaku` 是 `!!` 强解**。播放页想「下载当前视频」时**不要**跳它——`api/PlayerApi.jumpToPlayer` 并不塞 `cover`，那条路必然 NPE（且 `video_url` 是带时效签名的地址，用户没等起播就点也会空）。正确做法是 `service/DownloadService` 的后台队列（自己按 aid/cid 取流、能续传、通知栏可见），封面缺失时按 aid 补查一次 `VideoInfoApi.getVideoInfo`。
- **坑 5：`button_pool` 本身已 `visibility="gone"`，池内动作/缩放按钮不能再写 `android:visibility="gone"`（26.12.08 修）**。`btn_sleep_timer` / `btn_like` / `btn_coin` / `btn_favorite` / `btn_download` / `btn_prev_video` / `btn_next_video` / `btn_zoom` 此前在 `activity_player.xml` 里写了 `gone` 且运行时从未置为 `VISIBLE`，搬进槽位或收纳格后依然不可见，还会导致空组被 `refreshEmptyGroups()` 判成无可见成员而藏掉；现已移除 XML 里的 `gone` 并在 `initActionButtons()` 显式置 `VISIBLE`（`PlayerUiLayoutTest` 有守门用例）；`btn_video_info` 也放宽为在线非直播且 `aid > 0` 时可用。
- **坑 6：左列显隐与长按倍速提示不能在 `hidecon` 里对单颗按钮硬写 `GONE`（26.12.08 修）**。`left_control` 与 `right_control` 一样随控制栏显隐一起切换；`hidecon` 若直接把 `text_speed` / `lock_btn` 置 `GONE`，当它们被用户放进组/收纳格时会被 `refreshEmptyGroups()` 误藏。现在未锁定态交由各自槽位父容器一起隐藏；长按加速时通过 `parkSpeedHintForLongPress()` / `unparkSpeedHintAfterLongPress()` 把 `text_speed` 临时停靠到 `lock_holder` 显示 `x 3.0`，松手、重排或锁定时还回原父容器，保证无论倍速按钮摆在哪一区或未摆放都能出提示。
- **坑 7：设置页 `SettingPlayerUiActivity` 的单按钮与分组交互（26.12.08 修）**。① 每区末尾入口「＋ 添加按钮 / 分组」支持直接添加单按钮，或新建空组（收纳格）并直达组管理卡；单成员组也支持「拆成单个按钮」。② 卡片采用返回栈 `cardStack`（`cardTitle` / 返回键可回退上一级，切卡已可见时原地刷新不重播滑入动画）与 `layoutManager` 滚动位置恢复；`onResume` 仅在 `PLAYER_UI_LAYOUT` 存储串实际变化时才重建，避免下拉选值或选清晰度回来把列表重置到顶部。③ 单按钮菜单补齐「设置：%1$s」入口，越界的「往前/往后挪一格」不再露出。④ `PlayerButtonSlots` 的 `mirrorOf`/`moreButton` 统一用 `VectorImageButton` 兼容 pre-21 矢量图，横向展开条固定 `IconAlign.CENTER` 并保留最小 `2dp` 间距，仅在存在可见子项时展示 `stripHost`。
- **播放器展开条与进度条（26.12.27，26.12.28 调整）**。`PlayerControlLayout` 将左右按钮列边界换算到根布局，各自调用 `PlayerSideStripPolicy` 计算本侧最大宽度：单侧展开时靠近对侧一端边缘停在自本侧起算屏宽的 70% 处（超出部分由 `MaxWidthHorizontalScrollView` 横向滚动承载；对侧列超宽越过该边界时仍保留 2dp 间隙），双侧同时展开时各自退回屏幕 50% 中线并在中线两侧各退半个间隙。`PlayerActivity.dispatchTouchEvent` 在展开时按下暂停自动隐藏，松开或取消重新计时，`PlayerButtonSlots` 的组按钮点击也会续时。`HighEnergyProgressBar` 有波形时预留底部 14dp 给视频轨道和指示点，触摸仍走整条 `SeekBar`。
- **播放器侧栏尺寸和「更多」两端裁剪（26.12.27）**。`PlayerButtonSlots` 按槽位大小接收点按，严格 M3 的侧栏圆底通过 `strict_player_side_action` 每边内收 3dp，按压态共用同一边界。左右两列和底栏的分组展开条共用 `MaxWidthHorizontalScrollView`，4dp 留白归滚动容器。内容超宽时在布局阶段缓存内侧圆弧路径，`dispatchDraw` 抵消滚动偏移设置裁剪后再绘制子项。`PlayerStripClipDeviceTest` 覆盖首尾、中段、缩窄和内容重新放得下的情况。

### 7.72 「老是掉登录」：-101 不等于登出，刷新必须互斥且带待确认口令（26.11.22）

- **来路**：用户报「动不动就登录不上」（控制台反馈 #60 / #126 / #163 / #274，跨 10-30 ~ 11-21 四个版本），要求对照三个兄弟 fork（`jiabenguiyin/BiliTerminal-Revival`、`PianoEthan/BiliTerminal`、`cyq114514/Re-BiliTerminal`）的换票与 Cookie 轮换。
- **对照结论（精确 grep，不是印象）**：三家**都不刷 APP token**（全仓 0 命中 `oauth2/refresh_token` / `api/v2/oauth2`），只刷 web Cookie（半年一次的量级）。也就是说「多刷了 APP token」和它的频率是**我们独有的**风险源，兄弟的做法可以参考、但不能照抄（我们没有他们的 web-only 前提）。
- **根因 P0-1：启动页一次 -101 就 `resetLogin()`**。`SplashActivity` 的 APP token 分支与 `checkCookieRefresh()` 都直接把 `-101` 当「该登出」处理（当时 `resetLogin` = `AccountManager.clearCurrentLogin()`）。但 -101 至少有三种来路：真失效、**并发消费同一个 `refresh_token`**、**拿旧 Cookie 去 confirm**——后两种是本地能修的 bug，却让用户重新扫码。现在的规则：**NEED_LOGIN 只提示 + 试快照回滚，绝不取代用户清凭证**。
- **根因 P0-2：轮换频率高两个数量级**。旧实现 `CookieRefreshScheduler` 每 30 分钟 tick + 每次冷启动各刷一次 APP token = 一天几十次；`refresh_token` 是**一次性轮换**的，每刷一次都是一次「本地口令丢了就永久断链」的窗口。现在 APP 例行刷新按 `util/AppTokenRefreshPolicy.isDue()` 跳过（26.11.26 起按到期时刻判断：键 `app_token_expires_at` 由响应有效期换算，进 `到期 - 30 天` 才刷、两次之间至少隔 1 天；没有到期时刻时退回 `MIN_INTERVAL_MS = 7 天` + 键 `app_token_last_refresh`）；只有真收到 -101 提示才 `force = true` 强刷一次。另：`refresh_token` 并非「用一次就作废」（每次刷新会换一整套凭据，但同一份口令可以重复使用），所以失败重试一次是安全的——`AppTokenRefreshApi` 现在会原样重试一次。
- **根因 P0-3：两条刷新入口没有互斥**。启动页与定时器各 `synchronized` 在自己的类上，等于没锁；一次性口令被两边同时消费必有一个失败，而失败的那边若落在启动页就是强制登出。现在两条链 + confirm 全走 `util/RefreshGuard.LOCK`（`RefreshGuard.isRefreshEndpoint(path)` 也给 `NetWorkUtil` 用，见下一条）。
- **根因 P0-4：把「SP 里现有的 Cookie」当新 Cookie 校验**。旧 `refreshCookie` 先写新 `refresh_token`、再从 SP 回读 Cookie 去 `checkRefreshedCredentials`——一旦 Set-Cookie 被域策略/代际过滤丢掉，它就用**旧** `bili_jct` + 旧 Cookie 去 confirm，服务端作废旧会话、本地留着旧 Cookie = 真掉登录。现在改成自解析 `response.headers("Set-Cookie")`：`CookieMerge.mergeHeaders("", issued, true)` 取本次下发的鉴权键 → `CookieRefreshPolicy.checkIssuedSession(...)` 要求「SESSDATA 真的变了」(`READY`)，否则 `STALE_SESSION`/`MISMATCH` 一律 RETRY 且**绝不 confirm** → 通过后 `CookieMerge.mergeHeaders(旧, issued, true)` 得合并结果 → `commitRefreshedSession`。
- **根因 P1-5：会话的半死状态没有恢复阶梯**。`mid=0` 但 Cookie 里有 `DedeUserID`、`csrf` 与 `bili_jct` 不一致、`refresh_token` 丢了但账号快照里还有——这三种都会让 `CookieRefreshScheduler.isLoggedIn()` 直接放弃，表现就是「再也不续期」。现在启动时先 `AccountManager.restoreCurrentAccount()`（只修元数据，不动 Cookie）+ `CookieRefreshApi.confirmPendingRefresh()`；真判死时 `AccountManager.restoreRejectedSession(rejectedCookies)` 用账号快照里更早那条会话回滚（走 `applyCredentials`，升代际）。
- **两处别碰的联动**：① `NetWorkUtil.saveCookiesFromResponse()` 对 `/x/passport-login/web/cookie/refresh` 与 `/confirm/refresh` **直接 return**，并把刷新响应交给 `CookieRefreshApi` 自己解析——通用落盘抢先写进 SP 会让「响应是否给了新会话」永远判不出来；② 同代际内还要丢掉**跨会话**响应的 `Set-Cookie`（请求发出时的 SESSDATA ≠ 当前 SESSDATA，`isCrossSessionResponse`），否则一条旧会话的迟到回包会把刚拿到的新会话顶回旧的。
- **`code=0` 却没拿到可用新会话时别丢口令**：`checkIssuedSession` 不是 READY 时，`NO_SESSION_COOKIE` / `STALE_SESSION` 两档走 `AccountManager.acceptRotatedRefreshToken(旧口令, 新口令)`——只把新口令写进 SP 与账号快照，Cookie 一个字不动、也不写 `PENDING_CONFIRM_KEY`（confirm 会让仍在用的会话失效），等下次刷新拿到完整 `Set-Cookie` 再补完整套轮换；只有 `MID_MISMATCH`（响应属于另一个账号）整份丢弃。理由：`code=0` 已经说明口令被一次性轮换过，不落盘就永久断链。
- **硬约束**：任何路径都不得因为一个 `-101` 就 `clearCurrentLogin()`；`PENDING_CONFIRM_KEY`（`cookie_pending_confirm`）里的旧口令不许在 confirm 失败时丢弃（confirm 的语义只是「让旧会话失效」，失败可以下次补发）；`commitRefreshedSession` 只用于 refresh，登录仍走 `applyCredentials`（后者要动 `setup` 并清按账号缓存）。
- **补：服务端可能把有效期压到 5 天，所以加了「续期硬期限」（26.12.12，反馈 #419）**。客户端**拿不到 SESSDATA 的到期时间**——`CookieMerge` / `CookieJarPolicy` 只用 `Expires` 判断「这条要不要删」，从不记录；原先只在 `cookie/info` 回 `refresh==true` 时才刷，凭据被压到 5 天（正常 100 天）时可能等不到标记亮起就过期了。现在 `util/CookieRefreshPolicy.shouldForceRefresh(nowWallMs, lastOkWallMs)` + SP 键 `cookie_refresh_last_ok`：距上一次**真正**刷新成功超过 `FORCE_REFRESH_DEADLINE_MS = 24h` 就无视 `refresh` 标记强制刷一轮。两条链都吃这条（APP 链 `force = 见过 -101 || 过硬期限`），**APP 链只在 `force` 时记成功**——`force=false` 时 `refreshAppToken` 会在「还没到续期时间」直接返回 `OK`（什么都没做），记一笔等于把期限白推后一天。`onAccountChanged()` 把它清 0，期限按账号算。**别把它说成「修好了 5 天掉登录」**：根因是服务端下发的有效期，客户端做的只是把「到期才续」变成「到期前一定续过」。

### 7.73 显式定位（章节 / 评论时间戳）必须绕开「从上次位置播放」开关（26.12.03）

- **现象**：从 AI 总结的章节、评论区的时间戳点进去，期望从这一刻起播；实际可能从头开始，或弹一句「已从上次的位置播放」却跳到别处。
- **根因**：显式位置当初是借 `progress` 走的，而 `progress` 有两条覆盖链——① `PlayerApi` 拿到流后用服务端 `last_play_time` 覆盖 `playerData.progress`（`adoptLastPlayTime`，cid 对不上才归零）；② `app/src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerActivity.kt` 的 `onPrepared` 里 `resumeTarget` 由「恢复现场 / `player_from_last` 开关」决定，开关关掉时连显式位置一起被丢掉、`seekTo` 根本不会执行。
- **做法**：显式位置另开一条通道——`PlayerData.seekToMs` → `PlayerApi` 额外 `putExtra("seek_to_ms", …)` → `PlayerActivity` 的 `pendingExplicitSeekMs`，在 `onPrepared` 里作为**最高优先级**（排在 `restoredFromSaveState` 与 `player_from_last` 之前），用完即清；这条路上不弹「已从上次的位置播放」。
- **硬约束**：新加的跳播入口一律走 `seekToMs` / `seek_to_ms`，**不要复用 `progress`**——它分不清「用户点的那一秒」与「上次看到哪」，还会被开关一票否决。目前两个调用方：详情页的 AI 总结章节（`VideoInfoFragment.playConclusionFrom`）与评论时间戳（`VideoInfoActivity.playFromTime`）。

### 7.74 下载 CDN 只认「有界 Range」：裸 GET 与开区间 Range 会被拒成 403 / 567（26.12.03）

- **现象**：下载列表里任务报「下载出错：服务器返回 HTTP 567」（备用线路 `upos-sz-mirrorcosov.bilivideo.com`）或 403（主线路 `upos-hz-mirrorakam.akamaized.net`），失败后 App 清理 `.DOWNLOADING` 残留，重试仍败。响应体都不是视频，而是错误页 HTML：akamai 是 `Access Denied`，bilivideo 是一段内联 CSS 的占位页。
- **归因：不是网络环境、不是登录态、不是 durl/DASH 差异，是请求头里的 `Range`。** 同一套 `Referer` / `Origin` / `User-Agent`（`util/NetWorkUtil.java:1048-1074` 的 `webHeaders`，匿名，不用 Cookie）对同一个签名 URL 做对照，规律是确定的：

| 请求 | akamai 主线路 | bilivideo 备线路 |
| --- | --- | --- |
| `HEAD` | 403 | 567 |
| `GET` 不带 `Range` | 403 | 567 |
| `GET` `Range: bytes=0-` | 403 | 206 |
| `GET` `Range: bytes=0-<总长>`（上界越界） | 403 | 206 |
| `GET` `Range: bytes=0-<总长-1>` | **206** | **206** |
| `GET` `Range: bytes=a-b`（任意有界、上界 ≤ 总长-1） | 206 | 206 |
| `GET` 起点 = 总长 | 416 | 416 |

- **口径**：akamai 只接受**有界且上界不超过「文件总长 − 1」**的 Range；bilivideo 对开区间 `bytes=N-` 容忍、对裸 GET 与 HEAD 一律 567。两条线共同的安全写法就是「带上前提已知的、上界写成 `totalSize - 1` 的 Range」。`fnval=4048`（DASH）与 `fnval=1`（durl）规律一致，所以这条与取流接口无关。
- **26.12.20 下载并发与校验**。每轮按 `DownloadTraffic.Plan` 固定任务数与分片上限，空间预检的有效探测结果只在同一任务线程复用一次。媒体 429 和带 Retry-After 的 503 触发队列冷却。分片或单连接收到 206 时先核对区间和总长，分片线程排空超时禁止切换备用线路。设计参考 [Bili23 的分片校验和重试分类](https://github.com/ScottSloan/Bili23-Downloader/blob/e9e9442b267f034438537d3533e7d252746dcd2d/src/util/download/downloader/downloader.py)。
- **代码坑（已修，见 `service/DownloadService.kt`）**：`executeGet` 原来只在 `rangeFrom > 0` 时才加 Range，**首次下载 `rangeFrom == 0` 于是发裸 GET**——这正是 567/403 的来源；同时 `downFileSpeed` 一上来做 `HEAD` 探总长，而 HEAD 本身就被拒，`totalSize` 永远是 0，于是「分片下载」整条路径从未被启用过。现在：探总长改用 `probeRange(url)`（`GET Range: bytes=0-0`，206 读 `Content-Range` 的总长、200 读 `Content-Length`），`downFileSpeedSingle` 拿不到总长时先补探一次，组头交给纯函数 `service/download/DownloadRangeSpec.headerFor(rangeFrom, totalSize)`（`bytes=<from>-<total-1>`；`from >= total` 返回 null；总长未知且 `from == 0` 也不带，交给服务端按整文件回 200）。
- **硬约束**：新增任何取媒体字节的请求（下载、预取、试看缓存）**不要发裸 GET、不要发 `HEAD` 探长度、不要用开区间 Range 当「整文件」**；要总长就用 `bytes=0-0` + `Content-Range`。单测守 `app/src/test/java/com/RobinNotBad/BiliClient/service/download/DownloadRangeSpecTest.kt`。
- **旁证**：yt-dlp issue #17847（site-bug）同样只在拿到 `upos-sz-mirrorcosov` 地址时复现、换国家 IP 也一样，评论里提到 backup host 需要 UA / Referer / Range 三件套——「换 IP 无效」与我们实测吻合。

### 7.95 正则里的 `[:` 会被 Android 当成 POSIX 字符组：`[:：]` 编不过，object 静态初始化一抛整类就报废（26.12.03）

- **现象**：打开任意评论列表必崩，`java.lang.NoClassDefFoundError: B1.V`，`Caused by: java.lang.ExceptionInInitializerError at d1.N.onBindViewHolder(SourceFile:563)`；同一处第二次之后都变成 `NoClassDefFoundError`。R8 mapping 解出来 `d1.N` = `adapter/ReplyAdapter`、`B1.V` = `util/CommentTimeStamps`、混淆偏移 563 → `ReplyAdapter.kt:311` 的 `CommentTimeStamps.linkify(...)`。
- **根因**：`java.util.regex` 在 ART 上是 **ICU 实现**，`[:` 会被当成 POSIX 字符组（`[[:alpha:]]`）或 Unicode 属性的开头。原来那两条正则写的是 `[:：]`（半角 `:` 紧跟全角 `：`），`[` 后面正好是 `:`，ICU 一路扫到模式**后面**那个 `:]`，把中间内容当属性名解析，抛 `PatternSyntaxException: Incorrect Unicode property`。**桌面 JVM 完全接受这种写法**，所以 JVM 单测全绿、CI 也绿，只有真机崩。
- **实测（Android 14 / API 34，`dalvikvm` 直接跑 `Pattern.compile`）**：原正则 FAIL（`near index 53` / `40`）；拆分矩阵证实**只要同一模式里既有 `[:`、其后又有一个 `:]` 就 FAIL**，与 `\d`、全角、`[0-9]` 都无关（`(a)[:x](b)[q:]` 这种纯 ASCII 也 FAIL）；`[[:alpha:]]+` 本身 OK，机制坐实。
- **修法**：全角冒号写在前头，字符组里永远不出现 `[:`——`util/CommentTimeStamps.kt` 里抽成 `private const val COLON = "[：:]"`，两条正则用字符串模板拼；同时把 `Regex(...)` 从 object 静态初始化挪进 `by lazy { compileSafely(...) }`（`try/catch (PatternSyntaxException)` + `Log.e`，失败返回 null，`find()` 里 `LONG?.let { }` 跳过）。**这一步是关键**：即使将来再写出编不过的正则，也只会少识别一种时间戳格式，不会整类变 erroneous、更不会把 App 崩掉。
- **硬约束**：① 写正则别在字符组里放「`[` 紧跟 `:`」，要在同一字符组里带多种冒号就写 `[：:]`（全角在前）；② 任何进 `<clinit>` 的 `Regex(...)` / `Pattern.compile` 都要按上面的方式兜底，别在 object 顶层直接编；③ 这类问题 JVM 单测抓不到，只能盯正则字面量——守卫见 `app/src/test/java/com/RobinNotBad/BiliClient/util/CommentTimeStampsTest.kt` 的 `regexTextsNeverContainPosixClassPrefix()`（对 `LONG_PATTERN` / `SHORT_PATTERN` 断言不含 `[:`）。
- **同类排查（26.12.03）**：全仓 `app/src` 的 `.kt` 里 `[:` 只出现在 `util/CommentTimeStamps.kt` 的两条正则上（`ui/widget/PlayerButtonSlots.kt:313` 的 `[:cellParams]` 是 KDoc 引用，不是正则）；Java 侧同类写法未扫到。
- **旁证**：仓库里 `docs/review/fix-progress.md` §1 顶部的 26.12.03 条记着这次崩溃的完整取证（mapping 解混淆、14 条拆分矩阵、设备探针工程）。

### 7.96 界面风格（Material 3 / 严格 M3 / 能量 / 经典）

- **菜单复用和设置搜索（26.12.26）**。返回 `MenuActivity` 时先解析账号对应的可见项、顺序、折叠区、置顶标签和屏幕布局，值相同就复用按钮，未读数和续播目标各自刷新。设置首页首次搜索时再建索引，连续输入只处理最后一次查询，返回时作废旧批次。严格档的按钮按主题实例复用状态色，旧设备的莫奈色板按主题、明暗和种子色复用，Android 12 及以上系统动态色仍按窗口读取。
- **设置首页分组（26.12.27）**。`SettingsCards` 和正文同时解析，后台只创建未挂载的卡片，主线程统一绑定。Android 6.0 以下、关闭异步布局或后台解析失败时在主线程处理。返回时重新读取分组及未读提示，内容和动作都相同就复用原卡片。搜索、清空和系统配置变化会让旧批次失效。

- **尺寸和密度（26.12.20）**。`UiScaleInput.resolveDensityDpi` 以绝对 DPI 或系统 DPI 为基准，再乘界面倍率。`BiliTerminal.getFitDisplayContext` 和 `BaseActivity.setDensity` 兜底路径都通过 `applyDisplayDensity` 同步换算配置副本的窗口宽、高与最小宽。严格档按换算后的宽度选用默认、w200dp、w300dp 三组资源，菜单行高依次为 40、44、52dp。自绘控件直接取对应像素尺寸，字号由 sp 换算。`AppearanceManager.setDisplayScale` 统一写入尺寸设置和外观版本，页面返回时按版本刷新。

- **按钮和开关卡片（26.12.18）**。严格档的默认行数与内缩由 `ButtonStyle.Strict` 提供，`AppearanceApplier.applyStrict` 按按钮上下内缩补足可见高度，并沿用具体布局声明的行数、最小宽度与内缩。更新页和用户主页的固定高度按钮用 `CompactActionButton` 单行适配字号。带说明的开关卡片由 `SettingsSwitchContent` 统一提供留白，开关本身用 `Widget.ReBili.SettingsSwitch`。

- **窗口首帧与液态玻璃（26.12.26）**。`BaseActivity.asyncInflate` 先提交正文解析，再显示加载页，回调只接受当前请求。`AppearanceApplier` 对严格档一次遍历完成外观和层级监听，内容替换时只处理加入的子树。`LiquidGlass` 按窗口尺寸、明暗、背景图像素版本、裁剪、遮罩和光晕参数弱引用最近一张底图，每个窗口各自管理着色器。普通容器从本层可见范围逐级累积滚动和裁剪，跳过屏外子树。缩放、位移、复杂裁剪及旧系统回到控件实际坐标，滚动层在绘制时补采样晚到的位移。
- **列表首滑与正文淡入（26.12.27）**。`RotaryRecyclerView` 集中设置按位置缓存的离屏行数，使同类卡片尽早回到复用池。`AsyncLayoutInflaterX.fadeIn` 读取加载过渡开关，开启时按三帧淡入并以 300 毫秒兜底，关闭时直接显示正文。
- **列表操作条按需加载（26.12.27）**。`activity_simple_refresh` 的筛选、排序、分组、管理和多选入口，以及 `activity_simple_main_refresh` 的缓存多选条都由 `ViewStub` 占位。需要操作条的页面在首次取用前调用对应的 `inflate()`，条内按钮继续使用原 ID。关注列表按普通和分组模式选一条，粉丝列表跳过两条，聚合收藏页跳过筛选和排序。
- **横屏单列内容边距（26.12.27）**。`LandscapeContent.applyTo` 在打开横屏模式后按正文容器的实际宽度计算视频详情、动态、图文、评论列表和评论详情的留白，在窗口变宽或收窄时重算。宽度不超过 480dp 时只保留原有内边距，再宽时每侧至多增加到容器宽度的六分之一，至少给正文预留 480dp。视频和动态在创建视图时绑定一次，加载数据前就能确定边距。严格 M3 菜单在方屏使用 `activity_padding_horizontal`，在圆屏按屏宽的 5.2% 留边。

- **菜单行距和液态玻璃随动（26.12.18）**。`MenuActivity` 给相邻行留出 4dp，普通按钮已有的内缩计入间距。`LiquidGlass` 每个窗口共享一张背景纹理，`onPreDraw` 遇到 `ScrollView`、`NestedScrollView`、`HorizontalScrollView` 或 `RecyclerView` 时，把后代控件的透镜交给最近的滚动容器背景绘制。窗口层只画容器外的透镜。行和父布局的缩放计入透镜边界，整层越界拉伸由滚动容器统一处理。

- **严格 M3（26.12.19 加入亮色）** 使用 `ui_style=m3_strict`，通过 `themes_ui_style_strict.xml` 定义形状、控件尺寸和字号，颜色取 `themes.xml` 与 `colors_wear_m3.xml` 的主题角色。所有风格共用 `ColorMode.isLight()`，切换风格只需重建页面。颜色模式变化时重建全局 Context 并调用 `ColorMode.applyGlobal()`。播放器和闪屏通过 `forceDark` 使用暗色资源，播放器取色用 `ColorScheme.darkColors()`。
- 严格档通过外观应用入口暂时屏蔽常规档的材质和字体覆盖。字号表按可用宽度选取，基准手表用 `values-w200dp/dimens_strict.xml`，窄表用默认资源，宽屏用 `values-w300dp/dimens_strict.xml`，统一使用 sp。菜单和设置行使用 52dp 最小可见高度，开关由 `ClassicSwitchFactory` 调用 `WearShapes.toggle` 应用 32×22dp 轨道。
- 长短视频进度控件共用 `PlayerControlBar`，播放键共用 `PlayerPlayButton`。严格档的控件色与形状来自 `ThemeOverlay.ReBili.Player.Strict` 和严格档的主覆盖层。侧栏可用格数与按钮高度共用同一尺寸，底栏按需横滑。
- **液态玻璃拆成独立开关（26.12.17）**：`ui_style` 只剩四档（`m3` / `m3_strict` / `energy` / `classic`）。液态玻璃改由 `SettingsKeys.UI_LIQUID_GLASS`（`ui_liquid_glass`）布尔控制，写入走 `AppearanceManager.setLiquidGlass`（递增外观版本号，不动风格/配色/字号）。`UiStyle.isLiquid()` 只读这个开关、与风格无关；`UiStyle.isStrict()` 只认 `m3_strict`。读到旧值 `ui_style=liquid_glass` 时 `UiStyle.current()` 会同步改写为 `m3_strict` 并把开关置 true（一次性迁移；`UiStyle.normalize(LIQUID)` 也归到 `STRICT`）。`UiStyle.applyTo` 只在「严格 M3 + 液态玻璃」时叠 `ThemeOverlay.ReBili.UiStyle.Liquid`，其它风格沿用各自覆盖层。`GlassStyle.isEnabled()` 与液态玻璃互斥（`&& !UiStyle.isLiquid()`），`AppearanceTree.visibleNodesOf(group)` 在液态玻璃开启时把「玻璃质感 / 玻璃预设」两行隐藏。`ColorScheme.applyWindowTheme` 的液态分支改为看 `isLiquid()`，并允许背景图与弥散光晕传入 `LiquidGlass.install`。

- **莫奈取色（26.12.19）**。`AppearanceTree.isNodeVisible` 控制主题分组与搜索。API 31 起由 `UiStyle.applyTo` 叠加 `values-v31/themes_monet.xml`，`ColorScheme.MonetPalette` 读取系统动态色。API 19 至 30 开启 `UI_MONET` 后显示 `monet_palette`，`TerminalDialog.monetPalette` 确认后由 `AppearanceManager.setMonetSeedColor` 保存不透明 ARGB、清理缓存、递增版本。`SeedPalette` 通过 Material `CorePalette.of` 生成明暗色表，`ThemeAttrs` 按窗口夜间位取色，`ColorScheme.xmlTheme` 为静态 XML 匹配相近色相的内置资源。原主题和自选色分别保存。
- **液态玻璃绘制复核（26.12.17，交接文档接续第 4 步其余）**：`LiquidGlass.install(activity, wallpaper, glow, light)` 新增亮暗位参数；兼容绘制（Canvas / 省电 / 旧系统）的底色与描边改取主题角色（`?attr/colorSurfaceContainer` 压底 + `?attr/colorOnSurface` 描边），亮色主题底色不透明度 160/255、暗色 112/255，不再写死深紫底 + 淡紫描边，避免亮色下深色正文对比度不足。`raw/liquid_lens.agsl` 新增 `tint` / `gleamColor` / `lumaCap` uniform：暗色沿用原 `0.085,0.077,0.125` 底色与 `0.40` 亮度上限，亮色改用 `0.58,0.58,0.62` 提亮底且不压暗（上限 4.0）。`onPreDraw` 比较 `PowerSaveManager.isEnabled()` 与上次准备纹理时的状态，省电开关在页面开着时切换会立即重选 AGSL / Canvas 透镜，不等改尺寸。嵌套卡片与滚动裁剪走原有 `collect` 深度遍历 + `getGlobalVisibleRect` 可见矩形裁剪，未改。
- **控件与播放器复核（26.12.17，交接文档接续第 5、6 步）**：`AppearanceApplier` 严格档新增 `hookStrict` 层级监听，覆盖遍历之后才 `addView` 的按钮 / 容器（设置索引页异步卡片、列表复用项）；`applyStrict` 的实心 / 文字按钮填充与内容色改从 `ThemeAttrs` 解析角色并按状态构建 `ColorStateList`。`WearShapes.toggle` 外框 40×26dp、轨道内缩 2dp 后 36×22dp、开态圆点 26dp 上下各突出 2dp，尺寸口径未变，只把颜色换成主题角色。`PlayerSlider.applyTo` 在 API 21+ 设 `splitTrack = false`，避免系统按光标裁剪自绘轨道 / 抓手；`PlayerActivity.onConfigurationChanged` 调 `refreshStrictControlsForScreen()` 就地重算严格档滑块高度（跨 220dp 分档）与字幕底边距（按 `PlayerNewUiController.isControlsVisible()` / `right_control` 显隐取抬升或下沉）。`reBiliActionButtonStyle` / `reBiliTextButtonStyle` 全仓库只有主题定义、无任何布局或代码引用，保留定义但不影响当前样式。

- **要解决的问题**：用户要「M3 与经典两套外观」可切，且经典要把卡片 / 按钮 / 开关形状 / 播放器全部还原成 PR #48 之前的样子，同时以后加新风格（苹果等）成本要低。
- **机制（三层，按应用顺序）**：
  1. `ui/appearance/UiStyle.kt`：`object`，键 `SettingsKeys.UI_STYLE`（`ui_style`），值 `m3`（默认）/ `energy`（26.12.08 新增）/ `classic`；`overlayResId()` 按风格 + 明暗选 `ThemeOverlay.ReBili.UiStyle.<风格>(_Light)`；`paletteResId()` 只有经典返回 0 以外的值（能量不作色值映射）；`applyTo(activity, style, light)` 先叠调色板（0 就跳过，`applyStyle(0)` 会抛 `NotFoundException`）再叠覆盖层。**经典覆盖层自己不设 `materialCardViewStyle` / `materialButtonStyle`，这两项由 7 份调色板各自给**（26.12.11 起；覆盖层在调色板之后叠，同名属性会盖掉按配色区分的值）。**能量套的取值在 `values/themes_ui_style_energy.xml`**：卡片 `CardStyle.Energy`（M3 填充 + 1dp `colorOutlineVariant` 描边）、按钮 `ButtonStyle.Energy`（`cornerRadius 999dp` 胶囊 + `backgroundTint ?attr/colorPrimary` + `colorOnPrimary` 字色/图标色）、覆盖层只收 `reBiliTextSizePageTitle→13sp` 与 `reBiliTextSizeCardTitle→12sp`；不设播放器皮肤（播放器恒暗，能量在播放器里的表达属阶段二）。**判断某套风格能不能用 `?attr` 是安全的**：`values/themes_ui_style.xml` 的经典调色板本来就把属性值映射到 `@color/*_dark` 色名，能量不叠调色板、直接吃颜色角色，所以 7 套配色与明暗都自动成立。
  2. `activity/base/BaseActivity.kt`：`setTheme(...)`（:139）→ `super.onCreate` → `ColorScheme.applyWindowTheme`（:167）→ **`UiStyle.applyTo(this)`** → `GlassStyle.applyTo(this)`（:169）。顺序不能反：风格是内层形状，玻璃是最外层观感，玻璃覆盖层里的 `CardStyle.Glass` 继承自当前风格无关的 `CardStyle`，所以必须先风格后玻璃。
  3. `ui/appearance/ClassicSwitchFactory.kt`：经典风格下把已经 inflate 出来的 `MaterialSwitch` 就地换成 `SwitchMaterial`——`applyTo(root)` 递归找 `MaterialSwitch`，逐个在原位置 `removeViewAt(index)` + `addView(新控件, index, 原 LayoutParams)`。挂点三处：`BaseActivity.onContentChanged`（`setContentView` 之后必被调用，同时覆盖 `asyncInflate` 换布局）、`adapter/SettingsAdapter.kt` 与 `adapter/message/MessageSettingsAdapter.kt` 里 inflate `cell_setting_switch` 之后（列表项不走 Activity 的内容视图）。
- **坑 1：样式覆盖层换不了控件类**。卡片 / 按钮 / 单选都能用 `<item name="materialCardViewStyle">` 之类换掉，开关的**形状**却是 MaterialSwitch 这个类自己画的（胶囊轨道 + 圆点），主题属性只能调尺寸与颜色。所以开关只能换类。
- **坑 2：换类不能挂在 `LayoutInflater` 上**。最初的做法是在 `BaseActivity.onCreate` 里 `layoutInflater.factory2 = 包装工厂`，真机一进设置页就崩：`java.lang.IllegalStateException: A factory has already been set on this LayoutInflater`（`LayoutInflater.java:352`，栈顶是 `ClassicSwitchFactory.install` → `BaseActivity.onCreate`）。原因是 AppCompat 在 `super.onCreate` 阶段（`AppCompatDelegateImpl.installViewFactory`）已经装了自己的 Factory2，**之后再 `setFactory2` 必抛**；换成 `setFactory` 也一样被占用。所以只能在视图挂上之后换控件，见上面第 3 条。
- **坑 2 续：换类时不能把 AttributeSet 原样传下去**。布局里每个开关都写着 `style="@style/Widget.ReBili.SettingsSwitch"`，该样式 parent 是 `Widget.Material3.CompoundButton.MaterialSwitch`，里面钉死了 `android:thumb=@drawable/mtrl_switch_thumb` / `track=@drawable/mtrl_switch_track`（实测 material-1.12.0.aar）。**XML 里的 `style` 优先级高于 defStyleAttr**，原样传下去 SwitchMaterial 仍会照 M3 的轨道画——换了类却还是 M3 形状。正确做法是不带 attrs 构造（形状回到主题 `switchStyle`，即 `SwitchCompatStyle`，与 PR #48 之前一致），再把 `id / text / checked / enabled / clickable` 从 attrs 抄过去；`layout_*` 由父容器处理。
- **坑 3：维度属性不能走 `?attr/`**（旧账，见 `values/styles.xml` 文件头）：`cardCornerRadius` 用 `?attr/appCornerRadius` + `applyStyle` 真机上半径变 0，所以经典卡片圆角直接写 `@dimen/card_round`，圆角开关仍走 `ui/appearance/CornerRadius.kt` 运行时套。
- **坑 3 续：经典调色板别把「比卡片高一层」的角色压平**（26.12.09）：用户报「M3 与经典的卡片样式像搞反了」，实测**描边没反**——M3 的 `CardStyle` 是 0dp、经典的 `CardStyle.Classic` 是 1dp，`git log -S'strokeWidth'` 只有 `eba8f358`（PR #48 把基础卡片从 1dp 改成 0dp）与 `1606d94a`（引入经典覆盖层把 1dp 还给经典）两笔，**两个值从没互换过**；两套卡片底色其实同为 `#2A2A35`（经典那处是反馈 #469 特意写死的；经典终端配色 26.12.11 起改回 `@color/terminal_card_bg`，见下面那条），可见差异只剩那条描边。真正方向相反的是 `colorSurfaceContainerHigh / Highest`：经典调色板按「PR #48 之前的取值」把它们压回了 `@color/*_surface_dark`（`#24242E`），比卡片底 `*_card_dark`（`#2A2A35`）**更暗**；M3 一侧却是越往上越亮（Low `#24242E` → Container `#2A2A35` → High `#30303D` → Highest `#393944`）。用到这两个角色的地方只有两处——开关未选中轨道（`res/color-v21/rebili_switch_track.xml:8`）与输入弹窗底（`layout/activity_input_dialog.xml:38`，都读 `?attr/colorSurfaceContainerHighest`）——于是同一个开关在经典下「凹进去」、M3 下「凸出来」。**改法**：六套经典调色板的 High / Highest 改用 `@color/*_card_dark_secondary`（正是 M3 主题给 `colorSurfaceContainerHigh` 的值，明暗两态都成立，亮色下等于 M3 的 High `#F7EDE4`）；终端配色的 High 本来就等于 M3 的取值，不动。**教训**：把 M3 颜色角色「映射回旧色名」时，凡是被两套风格共用、又用于表达层级的角色，映射目标必须保住**相对明暗关系**，不能只看「当年这个位置是什么色」——压平或反向不报错、不崩，只在两套风格里长得不一样。低层（Lowest / Low / Container）、Outline 与卡片底色仍按 #469 的结论保持现状（**经典终端配色除外**）。
- **经典终端的卡片与按钮回 PR #48 之前（26.12.11）**：用户报「所有卡片都调成经典模式也找不回来以前那个终端的样式」。根因有两处——`CardStyle.Classic` 的 `cardBackgroundColor` 被反馈 #469 写死成 `@color/card_dark`（`#2A2A35`，偏蓝、不透明），而终端配色 PR #48 之前是 `CardStyleTerminal` 的 `@color/terminal_card_bg`（`#cc262626`，中性灰、半透明）；覆盖层在 #469 之后不再设 `materialButtonStyle`，所有按钮停留在 M3 tonal，而终端配色 PR #48 之前是 `ButtonStyleTerminal`（半透明灰块、无阴影、左右留 2dp、字色 `#ebe0e2`）。**改法**：`values/themes_ui_style.xml` 新增 `CardStyle.Classic.Terminal`（parent `CardStyle.Classic`，底色 `@color/terminal_card_bg`、不描边）与 `ButtonStyle.Classic.Terminal`（parent `ButtonStyleBase.Classic`，取值照搬 PR #48 之前的 `ButtonStyleTerminal`）；公共覆盖层不再设 `materialCardViewStyle` / `materialButtonStyle`，改由 7 份调色板各自给——六套配色仍指向 `CardStyle.Classic`、不带按钮样式，终端配色指向这两个。`CardStyle.Classic` 本身不动（六套配色零变化），M3 / 能量两档不动，菜单行在「跟随」档下走 `textRow()`，自然吃到终端的灰块按钮。**注意**：这等于对**终端配色**撤销 #469 的两条结论（卡片底色、菜单行纯文字），是用户拍板的；六套配色仍按 #469。
- **播放器跟随**：播放器不继承 `BaseActivity`（自己 `setTheme`），所以在 `PlayerActivity.kt:1508` 的 `setTheme(...)` 之后自己调 `UiStyle.applyTo(this, light = false)`（播放器恒暗色，与「颜色模式」无关）。播放器皮肤不再直接引用 `@color/player_m3_*`：`values/attrs_ui_style.xml` 定义 13 个主题属性（`playerVideoBackground` / `playerOnSurface` / `playerOnSurfaceWeak` / `playerOnSurfaceVariant` / `playerShadow` / `playerScrim` / `playerScrimStrong` / `playerHintSurface` / `playerControlSurface` / `playerPanelBackground` / `playerActionBackground` / `playerCenterButton` / `playerAvatarRing`），**默认值（M3 那套）必须写在 `values/themes_base.xml` 与 `values-notnight/themes_base.xml` 的 `Base.Theme.BiliTerminal`**（所有配色主题都继承它），覆盖层只写经典取值；代码侧统一走 `ui/appearance/ThemeAttrs.kt` 的 `color()` / `drawableRes()`。
- **坑 4：`?attr/` 引用的默认值必须落在所有会 inflate 的主题上**，否则 inflate 直接崩（与 `attrs_glass.xml` 同一条约定）。`Theme.NoSwipe`（parent `android:Theme.Black`）与 `ThemeOverlay.*.Dialog`（parent `ThemeOverlay.Material3.MaterialAlertDialog`）**不继承** `Base.Theme.BiliTerminal`——往这两个主题会 inflate 的布局里加新 `?attr/` 前，先确认属性有定义，或者别加。
- **加新风格（C5 约定）**：新建一个 `values/themes_<风格>.xml`（样式 + 覆盖层）→ `UiStyle` 里加常量、显示名、`overlayResId()` 分支 → `strings.xml` 一条文案；布局与页面代码一律不动（开关类若有差异，在 `ClassicSwitchFactory` 里按风格判断；注意 `SwitchMaterial` 的 defStyleAttr 是 `switchMaterialStyle` 而不是 appcompat 的 `switchStyle`，经典覆盖层里那条 `switchStyle` 对它不起作用——PR #48 之前的布局同样不带 `style`、同样读 `switchMaterialStyle`，所以裸构造正好复现旧观感）。
- **文字也分风格（26.12.04 追加，`0353b5fc`）**：`TextAppearance.ReBili.*` 不再把字族与字距写死，改成 `?attr/reBiliTypefaceMedium` 与六个 `?attr/reBiliLetterSpacing{TitleMedium,TitleSmall,BodyMedium,BodySmall,LabelMedium,LabelSmall}`（定义在 `values/attrs_ui_style.xml`）。M3 默认值（`sans-serif-medium` + 0.009375 / 0.00714286 / 0.01785714 / 0.03333333 / 0.04166667 / 0.04545455）写在 `values/themes_base.xml` 与 `values-notnight/themes_base.xml`；经典取值在 `ThemeOverlay.ReBili.UiStyle.Classic` 里换成 `sans-serif` + 全部 0。字号（`@dimen/text_*`）与字色（`?attr/colorOnSurface*`）一个字没动——用户只要字重与字距回退。
- **坑 5：这七个文本属性也得给「不走 `Base.Theme.BiliTerminal` 的主题」补默认值**，否则 `?attr/` 取不到就是 inflate 期 `Resources$NotFoundException`（与坑 4 同源）。做法是新增两个只装默认值的父主题：`Theme.ReBili.NoSwipe`（parent `android:Theme.Black`）与 `ThemeOverlay.ReBili.TextDefaults`（parent `ThemeOverlay.Material3.MaterialAlertDialog`），再把 7 个 `Theme.*.NoSwipe` 与 `ThemeOverlay.BiliClient.Dialog` 的 parent 改成它们。
- **已知边界**：`activity_setting_search` 那 5 行文字在经典下与改动前完全一致，**不是遗漏**——它们的开关被 `ClassicSwitchFactory` 换成裸构造的 `SwitchMaterial`，文字样式走 AppCompat `switchMaterialStyle` 的默认值，本来就不读 `TextAppearance.ReBili.*`（PR #48 之前也是这样）。另外只有 Topbar / PageClock / CardTitle / SegmentedLabel / SegmentedTab 换了字族，`Body` 与 `CardCaption` 只换字距——正文与说明文字的字族本来就取父级 `TextAppearance.Material3.*` 的 sans-serif，两套风格一致。`activity_setting_search` 等页面的 5 个开关、`cell_setting_switch` 都在钩子覆盖范围内，`SettingsAdapter` 的控件类型已放宽到 `SwitchCompat`。

### 7.97 主题覆盖层换不掉「布局字面量」：写进 XML 的图标与字号，切回经典时不会跟着回去（26.12.04）

- **现象**：加好界面风格（§7.96）后切到「经典」，卡片、按钮、单选、开关、播放器全回去了，唯独**菜单页没有回退**——菜单行还是「左侧图标 + 右侧小字」。
- **根因**：主题覆盖层只能替换**样式引用**（`materialButtonStyle` 这类），换不掉**布局文件里写死的东西**。PR #48 给菜单行新建了 `app/src/main/res/layout/item_menu_destination.xml`，里面直接写了 `app:icon` 的容纳位置与 `android:textAppearance="?attr/textAppearanceLabelLarge"`（M3 字号）；`MenuActivity.navigationRow()` 又固定调用 `setIconResource(...)`。这两处都不经过主题，所以覆盖层再怎么换按钮样式，行里仍然有图标。
- **改法（行结构交给页面代码判）**：新增 `ui/appearance/MenuStyle.kt`（键 `SettingsKeys.MENU_STYLE`，值 `follow` 默认 / `icon` / `text`），`resolve(style, uiStyle)` 只返回 `ICON` 或 `TEXT`——`follow` 时按 `UiStyle.isClassic(uiStyle)` 决定，显式档位不被界面风格改写。页面侧只有一处判断：`MenuActivity.menuRow(icon)` 图标行走 `navigationRow(icon)`、纯文字走裸 `MaterialButton(this)`（形状配色仍由 `materialButtonStyle` 管；经典下只有**经典终端**配色换回 PR #48 之前那套按钮——整行半透明灰块 + 居中文字，其余六套仍是 #469 之后的 M3 tonal 按钮，见 §7.96 末条）。
- **一般化的教训**：往「会被多套风格共用」的页面上加控件时，**凡是会影响观感的行/列结构（有没有图标、几行文字、固定字号），都要走可以按风格分叉的代码路径，不要写死在布局里**；主题覆盖层只管样式引用与颜色，管不到布局结构。写死之后，风格切换只能回退一半，而且不会报错——只在屏幕上悄悄不对。
- **同一坑的另一面**：`item_menu_destination.xml` 里若哪天加了 `?attr/xxx`，记得默认值要落在所有会 inflate 它的主题上（见 §7.96 坑 4）。

### 7.98 缓存条目的 `.video_meta.json` 在「多 P / 合集」下落了一层：按条目目录读永远拿不到 aid（26.12.04）

- **现象**：缓存列表里一部分条目点「详情」弹「缺少视频信息，无法跳转详情页」，另一部分正常；「切换分辨率」同样被拦。
- **根因**：多 P / 合集的下载把 `.video_meta.json` 写进**分 P 子目录** `根/父/子/`（`service/DownloadService.kt` 多 P 入队那段），而缓存列表的条目目录是 `根/父`（`util/CachePathResolver.kt` 的类注释写明这个形状）。`LocalListActivity.readVideoMeta()` 按条目目录读；`VideoMetaManager.readMeta()` 在文件不存在时**不报错，返回一个空 `VideoMeta`**，于是 `aid=0`，上层只能提示「缺少视频信息」。单 P 缓存的 meta 与目录同层，所以只有「一部分」坏。
- **为什么没有第二条路**：详情页只接 `aid`（`VideoInfoActivity` 读 `intent.getLongExtra("aid", …)`），`model/VideoMeta.java` 没有 bvid 字段，`LocalVideo.aid` 更是只写不读（`LocalListActivity.kt:581` 赋值，全仓无读取点）。aid 丢了就没有任何可跳转的身份。
- **改法**：读侧 `VideoMetaManager.readEntryMeta(entryDir, pageNames)` 在条目目录没有 aid 时去分 P 子目录借（**只借 aid**——连带借 cid 会让 `updateDanmakuFor()` 把第 1 页弹幕写进每一页；`downloadType == "video_pgc"` 跳过，番剧不跳投稿详情）；写侧 `DownloadService` 多 P 入队后由 `DownloadRepository.saveEntryAid()` 给父目录补一份只带 aid 的 meta，新下载的合集从源头就有 aid。
- **教训**：同一份 meta 有**两种读法**——「页目录」用于续播进度、画质（`LocalCacheScanner`、`LocalDurationStore`、`LocalPageChooseActivity`），「条目目录」用于详情跳转、弹幕、切换分辨率。以后新增读 meta 的入口，先问自己是「要这一页」还是「要这一部」；`readMeta` 的空对象兜底是静默的，读错层级不会报错，只会表现为「功能莫名其妙不可用」。
- **剩余边界**：条目与分 P 目录**都没有** meta 的旧缓存仍为 aid=0（下载任务表 `aid` 列还在，本轮未做 DB 兜底）；`VideoMetaManager.updateVideoIds()` / `updateQuality()` 用 `FileUtil.getVideoDownloadPath() + 目录名` 拼路径、目录不在就静默 return，外置卷或改过根的缓存写不进去——这两个函数目前**零调用**，将来要用得先改成按真实目录写。

### 7.99 4.4 的 TextureView 画面发糊：hwui 对「纯平移 + 尺寸相等」硬编码 GL_NEAREST，5.0 起才按变换挑过滤（26.12.06）

- **现象**：Android 4.x 手表上 720P 视频缩到四百来像素宽，画面发糊、细密纹理满屏摩尔纹；同一台机器把显示方式换成 SurfaceView 就不糊。
- **渲染路径（本仓库）**：`activity/player/PlayerActivity.kt:6838` 按 `usesTextureView()` 建 TextureView 或 SurfaceView，判据在 `player/PlayerDisplayModePolicy.kt:34` `defaultFor(sdkInt) = if (sdkInt < 26) TEXTURE_VIEW else SURFACE_VIEW`；TextureView 这条路把 `textureView.surfaceTexture` 的 Surface 交给 IJK（`PlayerActivity.kt:3473` `player.setSurface(target.surface)`），因此画面确实经过该 View 的硬件层，`TextureView.setTransform()` 对这个画面有效。
- **根因（AOSP `android-4.4.4_r1` `libs/hwui/OpenGLRenderer.cpp`）**：`:1091` `drawTextureLayer()` 在 `:1112-1123` 判断——若 `currentTransform().isPureTranslate()` 且图层宽高正好等于目标矩形宽高，就 `:1118 layer->setFilter(GL_NEAREST)`（并走整数对齐的 `setupDrawModelView`），否则 `:1121 layer->setFilter(GL_LINEAR)`。`:53` 的 `#define FILTER(paint)` 只用于带 paint 的绘制，纹理层这条分支根本没读 paint 的 filterBitmap。「按变换自动挑过滤」是 5.0 才进来的行为，所以同一份代码在 4.4 上就是最近邻。`composeLayerRect`（`:1138-1152`）与 `composeLayerRegion`（`:1229-1238`）是同一套判据。
- **为什么加一点缩放就够**：`:3063-3068` `drawLayer()` 在 `layer->isTextureLayer()` 且 `layer->getTransform()` 非单位矩阵时，把该矩阵 `multiply` 进画布变换——变换一旦不是纯平移，`isPureTranslate()` 为假，就落到 `GL_LINEAR` 分支。
- **改法**：新增 `player/TextureFilterPolicy.kt`（`BIAS_SCALE = 1.0001f`、`FIRST_FILTERING_SDK = 21`、`defaultEnabled(sdkInt)`、`isNeeded(enabled, sdkInt, useTextureView)`、`scaleFactor(...)`）。主播放器 `PlayerActivity.applyTextureFilterBias()` 用 `matrix.setScale(scale, scale, w/2f, h/2f)` 叠一个万分之一缩放，调用点在控件创建后与 `onResume` 末尾；竖屏短视频 `ShortVideoPlayerActivity.applyScale()` 把 bias 写进纹理矩阵后 `setTransform`，每次都重算（26.12.13 起捏合倍数改走 View 级 `scaleX/scaleY`，不再乘进 bias，两者互不干扰）。开关在「设置 → 播放器兼容 → 纹理线性过滤」，默认值随系统版本走（4.x 开、5.0+ 关）。
- **调用顺序的坑**：`applyTextureFilterBias()` 必须排在本类的几何重排（`reapplyVideoGeometry() → changeVideoSize()`）之后，否则会被那一轮布局改动冲掉；反过来 `applySoftwareRotationLayout()`（`:5733`）是先 `getTransform(matrix)` 读回再 `postRotate(0f)`，**不会**抹掉偏置——一开始怀疑是它覆盖的，读实现后排除。
- **怎么验「矩阵真的到达合成器」**：模拟器（哪怕是 API 19 的 AVD）GL 路径本身就在做线性过滤，肉眼与像素指标都看不出 NEAREST→LINEAR 的差别。可用的判据是把 `BIAS_SCALE` 临时改成 `0.5f`，视频矩形应当从 480×270 缩成 240×135（实测正是如此）——这证明变换进了画布；判「4.4 真机上变清晰」只能靠人眼，见 `docs/review/l2-pending.md` §BY。
- **教训**：这类「系统按变换选采样方式」的开关，先验的是**矩阵有没有到达合成器**（用夸张倍率量控件矩形，数字可读），再谈观感；在一台本来就线性过滤的机器上比截图，只会得出「没差别」的错误结论。

### 7.103 下载「断线自动重连」的四个坑：状态文案会被进度上报锁住、断网直连会秒烧完额度、响应码决定值不值得重试、退避睡眠必须切片（26.12.09）

- **背景**：单连接下载（`DownloadService.downFileSpeedSingle`）原来一次 IOException 就返回 `ERR_NETWORK`，候选线路只走一遍，网络抖一下整个缓存任务就失败。26.12.09 加了「原地重连续传」：判定逻辑抽成纯函数 `service/download/DownloadReconnectPolicy.kt`（`isRetryableStatus` / `shouldReconnect` / `delayFor`），`downFileSpeedSingle` 变成「尝试 → 判定 → 退避 → 再尝试」的循环，原函数体整体改名为 `singleAttempt` 并多带一个 `SingleAttemptOutcome` 出参回传 HTTP 状态码。
- **坑 1（最容易漏）：`setDownloadState` 写进去的文案不会被进度上报冲掉，必须自己写回。** `DownloadProgressStore.reportFileProgress`（`service/download/DownloadProgressStore.kt:153-178`）取的是 `downloadProgressMap[id]?.state ?: fallbackState`——**已有 state 优先**，所以循环里写的「正在重连（2/4）」会一直挂在那一行，重连成功、字节继续涨也不变。凡是在重试循环里改过 state 的地方，成功接上后都要显式 `setDownloadState(sectionId, text_download_in_progress)`（`restoreDownloadingState`），否则用户看到的是「一直在重连」而实际已经下完了。
- **坑 2：断网时不要立刻重试。** 网络断开的那几秒里 `executeGet` 会瞬间失败，4 次额度一秒烧光，退化成「立刻失败」——比不加还差（多了三条错误日志）。正确顺序是先 `NetWorkUtil.isNetworkAvailable(this)`（`util/NetWorkUtil.java:1097`）判一次，没网就进「等网」分支：每秒轮询一次、最多 `OFFLINE_WAIT_MS = 60_000`，期间状态写「网络已断开，等待恢复」，超时才落失败并 `recordFailReason`（`DownloadService.kt:807`，覆盖写，能盖掉 `singleAttempt` 早先写的「文件没下完」）。
- **坑 3：重试与否看 HTTP 状态码，不看异常类型。** IOException 只说明「这次没下完」，值不值得再试全看有没有拿到响应：`status <= 0`（压根没连上）、`status < 400`（200/206/3xx 但流中途断了）、408、429、5xx 都可重试；403 / 404 / 416 / 400 重试多少次都是同一个结果，直接落失败并保留真实原因。**416 尤其不能重试**——它意味着 Range 起点已经越过文件尾，再发一次只会再 416 一次。
- **坑 4：退避睡眠要切片，不能一口气 `Thread.sleep`。** 用户按暂停 / 取消时必须一秒内生效，否则「点了暂停没反应 8 秒」。`sleepBeforeReconnect` 按 `minOf(POLL_INTERVAL_MS, 剩余)` 分段睡，每段先判 `isPaused(sectionId)` 与 `started`，命中就提前返回 `PAUSED` / `STOPPED`；`InterruptedException` 统一走 `sleepQuietly` 复位中断位再返回 false，不要把中断标记吃掉。
- **续传必须复用既有存档，不能 resetFile**：重连时文件里已经有半截数据，`singleAttempt` 原样走 `DownloadResumePolicy.singlePlan(readResumeRecord(file), resumeTag, file.length())` + `DownloadRangeSpec.headerFor` 那条路，起点就是已下字节数——这也是为什么重连放在 `downFileSpeedSingle` 外层而不是重开一次下载任务。`resumeTag == null` 的旧版引擎分支（`downFileLegacy`）不做重连：它本来就是「失败即删、从头再来」的语义。
- **开关与默认值**：`SettingsKeys.DOWNLOAD_AUTO_RECONNECT = "download_auto_reconnect"`，读侧统一走 `service/download/DownloadReconnectSettings.isEnabled()`（默认 `true`），设置入口在「缓存与下载 → 下载引擎」组的「使用旧版下载器」下面，并在 `activity/settings/SettingsIndex.kt` 的缓存与下载内联项里挂一条搜索入口。设置项名称直接传已解析的字符串（同 `aria2_enable` 写法），不需要进 `SettingText` 的生成 map——`SettingText.resolve` 只解析 map 里有的字面量（`activity/settings/SettingText.kt:397-401`）。
- **单测**：`app/src/test/java/com/RobinNotBad/BiliClient/service/download/DownloadReconnectPolicyTest.kt`（纯 JVM，11 例）覆盖状态码分类、四种非重试返回码、开关关闭 / 次数用尽、退避序列 1/2/4/8 秒与越界取首尾、以及「60 秒能被轮询间隔整除」这条不变量。

### 7.104 「可见区域」与「触摸点」不是同一个坐标空间：`getGlobalVisibleRect` 是窗口坐标、`MotionEvent.rawX` 是屏幕坐标（26.12.09）

- **背景**：横划调进度时底部会出现一颗「取消 / 松开取消」胶囊（反馈 #449），手指压上去就取消这次调进度。原判据是 `seek_cancel_hint.getGlobalVisibleRect(rect)` 之后 `rect.contains(rawX, rawY)`——看着毫无问题，实际只有「窗口左上角恰好在屏幕 (0,0)」的设备才碰巧对。用户报的就是「按钮和实际触摸区域不匹配」。
- **坑 1：两套坐标混着比，整体差一个窗口原点。** `View.getGlobalVisibleRect` 给的是**窗口**坐标（内部走 `getChildVisibleRect`，会把所有祖先的平移 / 缩放 / 旋转矩阵累加进去，但**不含窗口自身在屏幕上的位置**）；`MotionEvent.rawX/rawY` 是**屏幕**坐标。状态栏没被全屏吃掉、挖孔 / 刘海屏窗口被下移、悬浮窗、分屏，都会让两者差一个固定偏移，症状是「压在按钮上不触发、离开按钮反而取消」。正确写法是先取窗口原点再换算：`decorView.getLocationOnScreen(origin)` → `x = rawX - origin[0]`、`y = rawY - origin[1]`，然后才和窗口坐标矩形比。
- **坑 2：同一件事在别处早就踩过。** `ui/appearance/SegmentedBarStyle.indexAtX` 的命中判定用的是 `event.rawX` 比各格的 `getLocationOnScreen`（屏幕坐标对屏幕坐标），所以一直是对的；写新的命中判定时照它的口径来，别把 `getGlobalVisibleRect` 和 `rawX` 拼在一起。
- **坑 3：`wrap_content` + 居中 + 会变文案的控件，命中矩形跟着文案跳。** 「取消」（2 字）与「松开取消」（4 字）宽度差约 24dp，命中区随 `setText` 变宽 / 变窄，进出阈值不对称（进去以后要退得更远才恢复），边缘还会因为 `setText` 触发的 `requestLayout` 而滞后一帧。给这类胶囊写死 `android:minWidth`（本案 84dp，两个文案都放得下）+ `android:gravity=center`，让几何全程不动。
- **坑 4：`android:paddingHorizontal` / `paddingVertical` 是 API 26 属性。** 本项目 `minSdk = 19`，写这两个属性在老设备上会被**静默忽略**，胶囊缩成贴着文字的一条。一律写 `paddingStart/End/Top/Bottom`。
- **实现**：判定抽成纯函数 `player/PlayerSeekCancelHitPolicy.kt` 的 `contains(left, top, right, bottom, windowOriginX, windowOriginY, screenX, screenY)`（右 / 下取开区间，与可见像素严格一致；宽高 ≤0 表示还没布局，判不命中），调用点 `PlayerActivity.isTouchOnSeekCancelHint`；单测 `app/src/test/java/com/RobinNotBad/BiliClient/player/PlayerSeekCancelHitPolicyTest.kt`（5 例，含窗口原点偏移 32 / 48 的用例）。

### 7.105 缓存页秒开索引的三个盲区：页序文件、`.DOWNLOADING` 标记、服务销毁时的失败行复位；重连预算必须按任务计（26.12.10）

- **背景**：26.12.10 用户报「合集点进去的分 P 顺序乱了」「已经下载的视频被判定失败并永远重试」。三条链路各有一个盲区，都不在下载本身；外加 26.12.09 那版重连的预算口径偏松。
- **盲区 1：索引认不出 `.page_order.json`。** 缓存页的秒开索引（`util/CacheIndexStore.kt`）命中条件只有两个——`CacheChangeSignal.snapshot()` 版本号与 `CacheTreeSignature.of(root, externalRoots)` 指纹（`util/FolderPagePrefs.kt:95-149`，只混**非隐藏**条目名）。`.page_order.json` 是视频目录里的隐藏文件：写入 / 改写它既不发信号也不改指纹，于是 `LocalListActivity` 走「索引命中」直接 return，沿用首次扫描时的 `pageList`（文件系统顺序），合集就不按分 P 排。修法：`PageOrderStore.save` 返回「是否真的改写」（先 `read` 比较，内容相同不写，避免每次播放都作废索引），`remember` 只在真改写时 `CacheChangeSignal.markChanged()`；`CacheIndexStore.INDEX_VERSION` 1→2 让存量旧索引丢弃重扫。**播放页逐集下载那条链路（`PlayerActivity.startDownloadCurrentVideo`）原本根本不记页序**，一并补上 `PageOrderStore.remember`。
- **盲区 2：`.DOWNLOADING` 会把已下好的条目从缓存页藏起来。** `LocalCacheScanner` 单文件分支与 `CacheMediaPolicy.pagesWithMedia` 见到标记就跳过整条；重新入队（用户在下载列表点失败的任务、或长按清状态后重下）会立刻建标记，用户看到的就是「条目消失」。成品只可能由「临时文件 → 替换」（`replaceTempOrFail` / `replaceDashPairOrFail` / `mergeDashPair`）产生，所以「成品 + 标记」一定是完整的旧文件，可以放心显示：缓存列表传 `includeDownloading = true`，详情页等其余调用点保持默认 false。`pagesWithMedia` 的 `namesOf` **必须留在末位**——所有调用点都写尾随 lambda，参数顺序一变尾随 lambda 就绑到 `includeDownloading` 上（26.12.10 第一次编译就是这么挂的）。
- **盲区 3：`onDestroy` 把已经失败的任务复位成待下载。** `DownloadService.onDestroy` 只看 `section != null && exitCode != NORMAL` 就 `DownloadRepository.setState(id, "none")`，不看该行当前状态；并行批次里 `section` 是多线程共享字段（最后写入者胜出），某条任务落成 error 后它仍留在 `section` 上，服务一被销毁就被复位，下次任何 `start()`（含 START_STICKY 续跑）都会重跑一遍——这就是「永远失败的重试」。修法：只有该行仍是 `downloading` 才复位（`DownloadRepository.getState(id)`），`runDownloadSection` 结束时清掉指向自己的 `section`。
- **重连预算必须按任务计，不能按调用计。** 26.12.09 那版把次数放在 `downFileSpeedSingle` 的局部变量里，每次调用都从 0 开始；而一条任务会走过候选线路 × 引擎档（SEGMENT→SINGLE→LEGACY）× 分段 × 视频流 / 音频流 / 封面 / 字幕，每次断网还各自等满 60 秒——单条任务失败前能拖十几分钟。改法：`service/download/DownloadReconnectBudget.kt`（纯逻辑）按 sectionId 记账，整条任务最多 6 次重连、断网等待合计 60 秒（用户口径），等待预算用完立刻落失败态；`DownloadReconnectPolicy` 只留状态码分类与退避（`MAX_DELAY_SHIFT = 3`，第 4 次起封顶 8 秒）。
- **失败原因别吓人**：任务目录里已有 `video.mp4` / `audio.m4a` 时，失败原因后拼「（已下载的旧文件仍在）」（`annotateKeptFile`），用户一眼知道旧文件没丢。

---

### 7.105 可选私有功能的第三方取源：实现不在开源仓

- 可选私有功能里有一处依赖第三方社区服务取源（多节点、根地址会换）。**节点清单、健康路由、退避与缓存策略全部在私有仓**，公开仓库里没有这段代码，也没有相关域名与接口；本节只留两条与私有边界无关的通用教训。
- 第三方服务的根地址不要写死：服务端换集群后旧域名会直接 404，而这一功能的失败一律静默，症状只剩「怎么不跳了」。
- 「404」在多节点取源里只说明这一台坏了，不等于「没有数据」；同理，清单不能只有一个来源。要按「有数据 / 这台坏了 / 暂时失败可重试」分级，别把能用的节点一起判死。
- **别复用 `NetWorkUtil` 的主 `OkHttpClient`**：那边的 `CookieSaveInterceptor` 会把登录 Cookie 发给第三方。第三方取源一律独立客户端、不跟随重定向、自带超时预算——这类服务是锦上添花，卡住起播本末倒置。

---

### 7.106 多P 续播链必须按 cid 校验；详情页返回后必须刷新续播依据（26.12.11）

- **背景**：反馈 #517「分页视频除了第一个视频，其余视频在退出详情页后，历史位置播放失效」。链路是「详情页预取第 1P 的 playurl → 读服务端的 `last_play_cid` / `last_play_time` → 决定续播哪一 P 与续播位置」。
- **坑 1：playurl 的 `last_play_cid` / `last_play_time` 是 aid 级的一对，不是「这一 P」的。** 进度只属于 `last_play_cid` 那一 P；请求的 cid 与它不一致时（多P 换 P 续播）`adoptLastPlayTime` 一律归 0——这是对的（换 P 一律从头），但**投稿多P 归 0 之后没有任何兜底**：番剧有三层，投稿侧一层都没有，于是「上次看 P2 到一半，退出再进 P2」只能从头播。
- **坑 2：多P 续播链的每一层都必须校验 cid。** 现在的顺序是 playurl 的 `last_play_*` → `x/player/wbi/v2`（`getLastPlayProgress(aid, cid)`，内部已按 `last_play_cid != cid` 丢弃跨 P）→ 观看记录（`HistoryApi.findProgressMsByAidAndCid`，`history.oid == aid` **且** `history.cid == 请求 cid` 才采用）→ 本地 `MultiPageProgressStore`（按 `aid:cid`）。**任何一层都不许把别的分P 的进度套到这一 P 上。**
- **坑 3：观看记录不能只按 oid 匹配。** `findProgressMsByAid` / `parseHistoryProgressMs(list, aid, epid)` 只看 `history.oid`（+可选 epid），同一 aid 的记录会命中「上一次看的那个 P」，所以它只能给番剧用；多P 要用按 cid 校验的变体 `parseHistoryProgressMsByCid`（纯函数，有单测）。翻页循环已抽成 `locateProgressMs(aid, matcher)`，两条链路共用，差别只在「怎么算命中」。
- **坑 4：详情页的 `playerData` 只在进页时赋值一次，从播放页返回后是陈旧的。** `playClick` 末尾把 `timeStamp` 归零、播放器里又已经上报了新的观看记录，可详情页手里那份 `cidHistory` / `lastPlayTimeMs` 还是进页时的旧值：旧记录若指向另一分P，续播分支会起播旧的那一 P，而重拉后服务端 `last_play_cid` 已经是刚看的那一 P，两边对不上，进度被归 0。**所以「本次进页后播放过 + 多P」时回前台必须重拉一次第 1P 的 playurl、只更新续播依据**（`VideoInfoFragment.refreshResumeBasisIfNeeded`：后台线程、`timeStamp = 0` 强制真请求、只写回 `cidHistory` / `lastPlayTimeMs` / `progress`、不重复上报观看记录、失败静默、`AtomicBoolean` 防重入）。
- **坑 5：兜底只能挂在真正起播的路径上。** `getVideo(playerData, download, resolvePageProgress)` 三参重载，两参版本原样保留；**只有 `JumpToPlayerActivity.requestVideo` 起播时传 true**，详情页预取 / 下载取流 / 清晰度选择一律不传——否则每次打开多P 详情页都要多打一串请求。`progress > 0`（playurl 已经对上）或不是多P 投稿时直接返回，单P / 番剧 / 虚拟合集不新增任何请求。
- **坑 6：播放器内切 P 不写本地。** `reportProgressNow(force, reason, rememberLocal = true)`：切P前 / 返回主合集前两处显式传 `false`，换 P 一律从头，不给旧 P 留本地位置。
- **实现与验证**：纯函数 `MultiPageProgressCodec`（编解码 + `resolveResumeMs(serverMs, localMs, localCompleted)`：服务端两层（wbi/v2 与观看记录）都没给出这一 cid 的进度就用本地、本地已看完则从头；服务端有值取较大者）与 `HistoryApi.parseHistoryProgressMsByCid`；单测 `MultiPageProgressCodecTest`（12 例）、`HistoryApiProgressByCidTest`（10 例）。起播兜底打 `Logu.d("history-last", …)`，记 playurl 原始 `last_play_cid` / `last_play_time`、各层结果与最终采用了哪一层（只含 aid / cid / 进度，不带凭据）——真机上一眼看出是哪一层给了进度。

---

### 7.107 Toast 崩溃（`BadTokenException`）的调用点不在栈里：能拦住它的只有包住 Toast 自己的 Handler（26.12.11）

- **背景**：反馈 #511 / 控制台崩溃 #536、#439——播放页里弹了个 Toast，随后 `android.view.WindowManager$BadTokenException「Unable to add window -- token android.os.BinderProxy@… is not valid; is your activity running?」`，栈是 `ViewRootImpl.setView ← WindowManagerGlobal.addView ← WindowManagerImpl.addView ← Toast$TN.handleShow ← Toast$TN$2.handleMessage ← Handler.dispatchMessage ← Looper.loop ← ActivityThread.main`。
- **坑 1：栈里没有调用点，`try/catch` 包 `show()` 没用。** 异常是 Toast 自己的 Handler 在主线程里执行 `handleShow` 时抛的，调用方早返回了；`Looper.loop()` 在 `dispatchMessage` 外面没有 try/catch，抛出去就是主线程崩溃。
- **坑 2：「令牌是 BinderProxy」不能推出「这个 Toast 用了 Activity 上下文」，「改成应用上下文」也挡不住它。** 按 AOSP 7.1.2（26.12.11 逐版核对了 5.0~14）：令牌由服务端每条单独发（`NotificationManagerService.enqueueToast` 里 `Binder token = new Binder()`），`Toast$TN.handleShow(IBinder windowToken)` 用它覆盖 `mParams.token` 再 `addView`。主线程在 `show()` 之后被占住超过这条 Toast 的时长（短 2 秒 / 长 3.5 秒），服务端先超时 `removeWindowToken`、主线程队列里的 SHOW 才执行，就抛这个异常。
- **坑 3：旧版系统的 `cancel()` 自己就是触发器。** API 21~24（5.0~7.1.1）的 `Toast.cancel()` 是 `mTN.hide()` 之后立刻同步 `getService().cancelToast()`，服务端当场撤令牌；上一条 Toast 的 SHOW 还排在主线程队列里时紧接着再弹一条（先 `cancel()` 旧的再新建），旧的那条 `addView` 就抛同样的异常（7.1.2 才改成先投 CANCEL 消息、处理完再撤）。设备 `Toast.java` 的行号若与任何一版都对不上（厂商改过），它属于哪一种无法确定。
- **坑 4：接口返回的 `message` 会原样弹出来。** api 层普遍 `throw new JSONException(all.getString("message"))`，被 `MsgUtil.err` 拼成文案走 `showMsgLong`；播放页不继承 `BaseActivity`、把全局 `SnackEvent` 一律转成 `MsgUtil.toast`。所以「用户看到一句 App 里没有的文案」通常就是接口的 `message`，不是资源串。
- **现在怎么做**：`util/SafeToast.kt`——恒用应用上下文建 Toast；没有可见前台（`BiliTerminal.onCreate` 里装 `ActivityLifecycleCallbacks`，记可见 Activity 的弱引用，任一未销毁才算）就丢弃并记日志，**不判 `finishing`**（不少提示是「弹完就 `finish()`」的，判了会被吞掉；也不用 `hasWindowFocus()`，弹窗占焦点时它是 false）；再用反射把 `Toast.mTN` 的 `mHandler` 换成包住 `dispatchMessage` 的 `GuardedHandler`（只吞 `Exception`，反射拿不到字段就静默降级、只记一次日志）。判据用**列表**而不是「最近 resumed 的那一个」：A 跳 B 且 A 立刻 `finish()` 时，B 的 `onCreate` 里「最近 resumed」的还是正在收尾的 A，会把 B 的提示全丢掉。`MsgUtil.toast` / `toastLong` 与两处 Activity 上下文的 Toast 都改走它。
- **还没做的一步**：`SafeToast` 仍是「先 `cancel()` 上一条、再新建」，在坑 3 那种旧式实现上第一条会被兜底拦下、作废（不崩）；要连这个也消掉，得改成按长短各留一个实例、`setText` 复用、从不 `cancel()`。

---

### 7.108 点播起播 / 自动重试没有准备超时：`checkStall()` 在「没 prepared」时直接返回，于是永远转圈（26.12.11）

- **背景**：反馈 #511「放着放着就卡死了」——`-10000` 触发自动重试后，播放器既不回调 `onPrepared` 也不回调 `onError`，界面一直转圈。
- **坑 1：停滞看门狗的判据把「没准备好」当成「没事」。** `checkStall()` 开头 `if (!isPrepared || !isPlaying || isSeeking || playerError) { resetStallTracking(); return }`——自动重试后 `isPrepared` / `isPlaying` 都是 false，这条永远早退；进度循环在 `progressPollIntervalMs` 返回 0 时整个停掉，`checkStall()` 也就不再跑。
- **坑 2：点播没有准备超时。** 直播有 `livePrepareWatchdog`（10 秒换线）、回前台有 `vodResumeWatchdog`（10 秒无帧重建），唯独点播起播 / 重试后重新起播没有任何超时；`PlayerSurfaceBinder.await()` 等 surface 也没有超时，surface 一直不来时 `startPrepare` 根本不会执行。
- **现在怎么做（#570、#603）**：`player/VodPrepareTimeoutPolicy.kt` 在每轮点播准备 20 秒后更新加载文字，60 秒后才显示重试等操作，拖动中最多再等 2 轮 × 5 秒。超时本身不判定网络错误。准备成功、确实出错、换轮和销毁时只收起对应的慢加载提示。等 surface 和实际开始 prepare 分别计时，回前台仍未就绪也会重新计时。
- **不改的地方**：自动重试次数与线路切换逻辑不动——超时后只给错误引导，用户点「重试」时 `autoRetryUsed` 照旧归零。

---

### 7.109 圆屏顶栏 / 底栏：贴边的控件只能靠「弦宽」限宽，wrap_content + 居中一定被弧线切（26.12.11）

- **背景**：用户要求把全部顶栏 / 底栏在圆屏与小屏下的表现查一遍（审计见 `docs/review/topbar-bottombar-round-audit-2026-12-11.md`）。两类问题都出在同一个认知上——「圆盘里能用的宽度随纵向位置变化」，越靠上下两端越窄。
- **坑 1：圆屏下把标题改成 `wrap_content` + `CENTER_HORIZONTAL`，长标题是「整体居中然后两头被切」，不是「省略号」。** `ellipsize` 只在**可读宽度小于文字宽度**时才生效，而 `wrap_content` 让上界变成整屏宽；圆盘边缘不在任何 `maxWidth` 里，于是文字照排到弧线上、左端连返回箭头一起被吃掉（箭头进的是 `drawableStartCompat`，跟着文字一起跑）。现在 `BaseActivity.setRound()` 用 `maxWidth = RoundGeometry.fitWidthPx(屏宽, 块宽, 标题行高)` 把「这一行所在高度的弦宽」显式交给它；块宽 = 116dp，顶栏里除标题与时钟外还有可见按钮时减 48dp（`hasTopbarRightSibling()`）。
- **坑 2：同一个 View 上连写两次 `setPadding`，前一次是死代码，而且不会报错。** 早先 `setRound()` 先算 `paddingH = 屏宽 × 18%` 并 `pageName.setPadding(paddingH, paddingV, paddingH, 0)`，几行后又 `setPadding(0, 0, dp2px(5f), 0)` —— 横向 18% 内缩从来没生效过，也没人发现：视觉上只是「标题贴得比较靠边」。要做左右限宽请用 `maxWidth` 或父容器内边距。
- **坑 3：底栏「贴底 3%」的全局补偿在圆屏上远远不够。** `RoundInsets` 给圆屏只加屏高 3% 的底内距（183dp 表盘上约 5.5dp），而底栏栏身中线处（距底边 ~26dp）弦宽只剩屏宽 74%，两端各 13dp 落在圆外；按钮越多、栏越高，露在弧线外的越多。现在 `ui/widget/RoundBottomBar.kt` 按**栏身中线**的弦宽把通栏底栏左右内缩到弦内，并把纯色背景换成两端 10% 渐隐（避免内缩后露出硬边），栏内左右内边距封顶 3dp。
- **坑 4：取底栏纵向位置必须用屏幕坐标，屏高必须是物理屏幕高。** `bar.top / bar.bottom` 是**相对父容器**的；底栏上面压着顶栏时直接拿 `屏幕高 − bar.top` 会把栏当成浮在屏幕中间，弦宽算成 313px（实测内缩只剩 3px，等于没内缩）。一律 `getLocationOnScreen(IntArray(2))`，屏高用 `BaseActivity.screen_width/screen_height`（`getRealMetrics` 的原始值）。**别拿 `window_width/window_height` 当表盘**：它们已扣掉「界面边距」的上下值（圆屏还固定多扣 3% 底边距），而 `getLocationInWindow` 的 y 是内容容器的顶部 padding 之后的窗口坐标——旧写法 `window_height − (loc[1] + bar.height/2)` 实际等于 `栏高/2 + 系统底 inset − 用户上边距`：只要「界面边距 → 上」调大一点（26.12.15 反馈的真凶），底栏中线就会被当成贴着屏幕底边，弦宽从两百多像素掉到几十像素，左右 inset 把整条底栏吃光，只剩「多选」被省略成「…」。
- **坑 4.1：圆屏不等于正方屏。** OPPO Watch 4 Pro 是 378×496 的圆屏，可见区域按椭圆（半轴 = 屏宽/2、屏高/2）算；`RoundBottomBar` 统一走 `RoundGeometry.ellipseChordWidthPx(屏宽, 屏高, 距底边)`，宽高相等时退回圆公式，不能只用屏宽当直径（378×496、d=53px 处椭圆弦宽 233px，圆公式给 262px，两端各多出约 14px）。
- **坑 5：圆屏下按钮排不下时别改 `visibility`。** 页面自己的收放动画（`ScrollRetractDecider`）与底栏可见性是同一件事的两个 owner，谁改了对方都会误判。`RoundBottomBar.Overflow` 只把按钮**压成 0 宽**、把「已选 N 项」这类 0dp + weight 标签收起来让宽度给动作，多余项进 `⋯`；`visibility` 一行不动。`⋯` 菜单里直接 `performClick()` 原按钮，不复制业务判断——否则按钮逻辑改一次要改两处。
- **坑 6：横向收进圆内之后，竖向的 `minHeight` 还会让底栏虚高（26.12.15 第二轮反馈）。** 列表操作条的 `action_bar_min_height` 在 `values-w200dp` 是 48dp，宽 ≥200dp 的圆表也会命中；按钮是 `wrap_content` + 文字居中，多出来的十几 dp 上下各一半，只剩中间一行字（截图两条红框）。`RoundBottomBar.inset()` 的圆屏分支现在先调 `compactTextButtons()`：仅对直接子项里**恰好是纯 `TextView`** 且 `layout_height=wrap_content` 的按钮把 `minHeight` 归零，高度由文字行高 + 原有上下 padding 决定（字体放大仍跟涨）。规则在纯函数 `RoundBottomBarPolicy.compactedMinHeightPx()`，`RoundBottomBarPolicyTest` 3 例；固定高度的条与 `MaterialButton`（缓存页 `cache_bottom_bar`）不动。方屏不会进入该分支。
- **工具与单测**：`util/view/RoundGeometry.kt`（`chordWidthPx` / `ellipseChordWidthPx` / `distanceForWidthPx` / `fitWidthPx`，纯函数，不碰 View）+ `RoundGeometryTest`（180dp 上 d=3/8/10/22/30 的弦宽 46/74/82/117/134；椭圆 378×496 的弦宽与单调性）。同一套几何也给 `TopbarIsland.nudgeTitle()` 用：胶囊按「胶囊宽度对应的高度」下沉，而不是固定 3dp —— 固定值在胶囊自己就贴着弧线时必然被切。底栏的 `Overflow.contentBudgetPx()` 与 `inset()` 共用同一个 `chordAtBarMiddlePx(activity, bar)`，预算另取 `min(弦宽, 栏宽) − 2×侧内边距`（横向界面边距把栏收得比弦还窄时按栏宽算）。
- **方屏不参与**：`setRound()` 的圆屏分支之外只多一次 `maxWidth` 复位；`RoundBottomBar.install()` 先在 `isRound()` 处返回 null。

### 7.110 听歌页先区分主屏、队列和歌词，再决定是否调音（26.12.29）

- 队列写入由 `AudioMultiQueueStore` 负责。新增第 13 个队列时拒绝创建，进度同步不补建队列。追加按去重和 400 首容量返回实际接纳结果，播放树和界面使用同一结果。删除当前队列后直接载入剩余队列或清空唯一队列，不执行普通切换前的旧树存盘。
- `AudioPlayerActivity.onCrown` 只接收窗口已识别的旋转。锁定和横向换页期间不动作，队列和歌词只滚当前页，触边也不把事件交给系统调音。歌词实际移动后才推迟自动跟随。
- 主屏的 `SettingsKeys.AUDIO_CROWN_VOLUME` 默认开启。表冠按累计步幅调整系统媒体音量，读回音量变动决定触感。关闭该项后仍消费已识别的表冠，避免系统再次处理。系统原生方案只放行普通滚动，保留这一独立开关。
- 实体音量键和触屏加减按钮沿用各自逻辑。不要合成按键，也不要拦普通鼠标。

---

### 7.111 软件音量超过 100 不能靠播放器增益：ijk 的 setVolume 只收 0–1，放大要走 LoudnessEnhancer（26.12.11）

- **背景**：听歌页音量档位有 125 / 150，但 `PlayerVolumePolicy.MAX_PERCENT = 100`，`clampPercent` 把它们夹回 100，选了没反应。
- **坑 1：`PlayerVolumePolicy` / `PlayerVolumeStore` 是视频与听歌共用的**（`PlayerActivity`、`ShortVideoPlayerActivity` 读写，`PlayerVolumePolicyTest` 有 60+ 条 0..100 断言），抬 `MAX_PERCENT` 会波及视频与单测。所以另起 `AudioVolumeBoostPolicy`（BASE_PERCENT = 100、MAX_PERCENT = 150），只给听歌用；存档仍写同一个键，但走新加的 `loadPercentAllowBoost` / `storePercentAllowBoost`（不钳 0~100）。
- **坑 2：`LoudnessEnhancer` 设备支持不一**。`AudioGainController` 全程 try/catch，建不起来或 `setTargetGain` 抛异常就静默降级，提示并按 100 处理；`audioSessionId <= 0`（还没 prepared）时先返回 true 留到 `onPrepared` 再套，否则会把「还没准备好」误判成「设备不支持」。
- **坑 3：超过 100 有削波风险**，只能上机听。

---

### 7.112 缓存后的本地曲目没有在线身份：字幕在 subtitles/ 子目录，绑定歌词按在线键存（26.12.11）

- **背景**：用户报缓存音频不会自动下 B 站歌词 / 已手动绑定的歌词，也不会关联已选好的在线曲目。
- **坑 1：仅音频下载整段跳过字幕**（`if (!downloadSection.isAudioOnly) { 字幕; 弹幕 }`），而字幕落在页目录的 `subtitles/` 子目录里（与视频播放器、导出器同一套结构），听歌侧 `AudioLyricProvider.tryLoadLocalFolderSubtitles` 只扫页目录本身 → 本地字幕歌词恒为空。
- **坑 2：本地曲目的 `stableKey()` 是 `local:<路径>`**，列表折出来的本地曲目不带 aid/cid；手动绑定的歌词按 `bili:aid:cid` / `aid:aid` 存在 filesDir → 缓存后读不到。办法两条：按页目录 `.video_meta.json` 认回 aid/cid（多 P 的 cid 是每页的，必须按页目录读，条目级的 `LocalVideo.cid` 常为 0），并在缓存时把绑定歌词另存一份到页目录 `lyric_bound.json`（目录改名 / 移动后仍然跟着走）。
- **坑 3：未登录时 `x/player/wbi/v2` 返回空字幕**，`downSubtitles` 直接返回成功 → 静默没歌词，不是 bug 但要提前说清。

### 7.113 短视频有「两个数据源」，换来源 = 换 `ShortVideoFeedSource` 实现，别改 Fragment 的翻页逻辑（26.12.11，反馈 #344）

- **结构**：`activity/video/ShortVideoFeedFragment` 只认接口 `ShortVideoFeedSource`（`activity/video/ShortVideoFeedSource.kt`），三份实现：
  - `RecommendFeedSource` —— 委托 `util/VideoPreloadManager`（内部 `StoryFeedPager`，走 `x/v2/feed/index/story`），即**原竖屏短视频流**；
  - `RecommendPageFeedSource`（26.12.11 新增，**默认**）—— 首页推荐流（`RecommendApi` / `AppRecommendApi` / `RecommendMixer`，跟随「推荐源」设置），与推荐页同源，同样过 `RecommendFilter.withoutBlocked` / `withoutKeywords`；
  - `AuthorFeedSource` —— 「只看 TA」作者投稿流，临时换源、退出时释放。
- **选择点只有一处**：`util/shortvideo/ShortVideoSourcePolicy`（`SettingsKeys.SHORT_VIDEO_SOURCE`，`recommend_page` / `story`，默认 `recommend_page`）。Fragment 里 `defaultSource` 按它二选一，**两个源都建好但只有一个拉数据**，所以「只看 TA」期间默认源照旧原地保留、退出不重拉第一页。判「是不是作者流」必须用 `feedSource !== defaultSource`——**别再写死某个具体实现类**（`isAuthorMode()` 就这么判的）。
- **到底语义两套**：`supportsRelated` 决定「播完最后一条」是拉相关推荐续接（`StoryFeedSource` 那套）还是直接 `loadMore()` 拉下一批（推荐页流，`isExhausted()` 恒 false，永不提示「到底了」）。右侧第 4 页「相关推荐」是 `ShortVideoDetailPageFragment` 按当前条 aid 独立取数（`VideoRcmdFragment`），**与数据源无关**，只受 `SettingsKeys.RELATED_ENABLE` 控制。
- **写新来源时照抄 `RecommendPageFeedSource` 的四条硬约束**：① 追加数据 + `onItemsLoaded` + 预加载必须在**同一个主线程 turn** 里按序做（否则 ViewPager2 报 `Inconsistency detected`）；② 推荐接口不返回 `cid` / `owner.face`，取流前用 `VideoInfoApi.getVideoInfo(aid).cids` 补 cid（缓存进 `ConcurrentHashMap`），头像留空（新版 UI 判空不加载）；③ 一页可能被屏蔽规则或跨会话去重整批滤空，要**接着往下翻**（`MAX_EMPTY_ATTEMPTS = RecommendPagePolicy.MAX_DEDUP_SKIP_PAGES + 1`，首屏全命中历史时兜底放行一批防白屏），回空会让列表停在最后一条；④ `Collections.newSetFromMap(ConcurrentHashMap())` 而不是 `newKeySet()`（API 24，见 §1 表）。
- **改取数口径要两处一起改**：推荐页的取数写在 `RecommendActivity` 的页面私有方法里（还带重排、去重、「回到上一批」等页面状态），短视频这份是独立实现，不共用代码；`RecommendPagePolicy` 的分页与进程内游标续接、`RecommendMixer` 的配比、以及 `RecommendDedupStore`（按账号 1000 条 FIFO 持久化，受 `RecommendPrefs.dedupEnabled()` 控制）是两边共同的依据。

### 7.114 听歌页的「深底白字」是硬编码，透出软件背景后在亮色模式下必然看不清（26.12.12）

- **现象**：亮色模式下进听歌页，多队列页（`page_audio_queue.xml`）与歌词页（`page_audio_lyrics.xml`）的字仍是白色，压在浅色背景上看不清。
- **两个根因叠在一起**：① 这两页的页面底色、字色、卡片 / 胶囊底全是**字面量**（`#FF0A0B10` + `#FFFFFFFF` 系），从不读 `values/`（暗）与 `values-notnight/`（亮）；② 26.12.11 的「透出软件背景」（`AudioPlayerActivity.registerBackdropRoot` / `applyBackdropRoots`，判据 `ColorScheme.hasWindowBackdrop()`）在开着背景图或弥散光晕时把页面根背景置空，亮色模式下透出的就是浅色窗口背景。
- **主控台不受影响、也别去改它**：`page_audio_main_square.xml` / `page_audio_main_round.xml` 底下是自绘的深色封面流光（`ui/audio/AudioAmbientBackgroundView`，没有任何 `isLight` 分支），两模式都固定深色，白字没问题；`bg_audio_pill_accent.xml`（主控台 `audio_btn_nest` 的底）在两模式都必须是深色叠层，跟着亮色改就会出现白底白字。
- **改法**：新增 `res/values/colors_audio_overlay.xml`（暗色，取值与旧字面量 1:1）+ `res/values-notnight/colors_audio_overlay.xml`（亮色，米白底 + 深字），22 个 `audio_*` 语义色；`AudioPlayerActivity` 里按模式取色用 `ContextCompat.getColor(this, R.color.audio_*)`（三个适配器各预取一份）。
- **改这两页时的硬规矩**：不许再往 `page_audio_queue.xml` / `page_audio_lyrics.xml` / `item_audio_queue.xml` / `item_audio_lyric.xml` 写 `#` 字面量色值，一律走 `audio_*` 语义色；新增文字或叠层时先在两份 `colors_audio_overlay.xml` 里加同一个名字（暗色写原值、亮色写深字 / 浅底）。压在主色实心胶囊上的字用 `audio_text_on_accent`（两模式都白，故意不进 `values-notnight/`）。

### 7.115 别给 `CustomGlideModule` 加 `isManifestParsingEnabled() = false`（26.12.14）

- **来路**：启动优化报告把「关掉 Glide 清单扫描，省一次 `PackageManager.getApplicationInfo(GET_META_DATA)` 的 Binder」列成低风险项。单看收益确实只有一次 Binder，但这一行会连带改掉**图片请求走哪个 OkHttpClient**。
- **为什么不能顺手关**：`okhttp3-integration-4.16.0` 的 aar 在清单里注册了 `OkHttpGlideModule`（合并清单 `meta-data android:name="com.bumptech.glide.integration.okhttp3.OkHttpGlideModule"`）。当前它的 `registry.replace(GlideUrl → InputStream, ...)` 最终生效，所以我们 `CustomGlideModule.registerComponents` 里那个带 `sessionFilter` 的 client **根本没被用到**（§7.74 就是靠 UA 是 `Dalvik/2.1.0` 而不是 desktop Chrome 判出来的）。一旦关掉清单扫描，清单模块不再实例化，选中权立刻回到我们那个 client 上：B 站域名的图片会开始带 `Cookie` / `Origin` / desktop UA，超时也换成 8s/16s。
- **要关就得连带验收**：这不是「省一次 Binder」，而是换掉整条图片请求链路。真要做，得先在真机上确认三件事——B 站图床（`i0.hdslb.com` 等）带 Cookie 后不出 403、站外图床（`afdiancdn.com`）仍然只带 UA、反馈附图（`X-Install-Id`）仍能读出来。收益是毫秒级，风险是全线图片，**不做**。
- **顺带记下的事实**：`@GlideModule` 写在 **Kotlin** 类上，而 `app/build.gradle` 用的是 `annotationProcessor`（javac 的处理器，不处理 Kotlin 源）。当前 `GeneratedAppGlideModuleImpl` 确实出现在 APK 里（`classes3.dex` 字节可搜到，`CustomGlideModule` 在 `classes2.dex`），所以模块是生效的；但如果哪天把它改成「不生效」，第一个症状就是 `applyOptions` 里的 RGB_565 / 缓存尺寸全部失效。

### 7.116 DLNA 投屏：局域网明文只能走裸 Socket，取流复用 TV playurl（27.01.02）

- **来路**：参照 PiliPlus 的投屏功能（`pages/dlna/view.dart` + `dlna_dart`），在手表端实现「取流 → 搜设备 → SetAVTransportURI + Play」。
- **链路**：播放器「投屏」按钮（`PlayerButtons.CAST`，默认在「更多」收纳格）→ `PlayerCast.startCastCurrentVideo()` → `CastApi.fetchCastUrl(cid, objectId, playurlType, qn)`。投稿按 `aid` + `playurl_type=1`，番剧按 `epid` + `playurl_type=2`；`object_id` 与 `playurl_type` 必须成对，沿用 PiliPlus `onCast()` 的口径。接口是 `GET https://api.bilibili.com/x/tv/playurl`，签名直接复用 `LoginApi.tvSign`（TV appkey，不新增凭据）；只取 `data.durl[0]` 的完整流地址，`backup_url` 兜底，没有 `durl` 即「不支持投屏」。清晰度用播放页当前值，`currentQuality<=0` 时退回 `startupDefaultQn()`。
- **协议层在 `util/dlna/`**：`DlnaProtocol`（纯函数：M-SEARCH、SSDP 解析、设备描述 XML 解析、controlURL 解析与 Lebo 畸形补 `./`、SOAP 组装、DIDL-Lite、私有地址判定）、`DlnaDiscovery`（UDP 239.255.255.250:1900 多播 + `MulticastLock`，5 秒内发 `MediaRenderer` 与 `ssdp:all` 两类 M-SEARCH，按 `udn` 去重）、`DlnaCaster`（SetAVTransportURI / Play / Pause / Stop，响应体里带 `<errorCode>` 仍按失败抛出）、`LocalHttpClient` + `LocalHttpParser`（裸 Socket 的 HTTP/1.1 客户端，支持 chunked）。
- **为什么不用 OkHttp / HttpURLConnection**：DLNA 设备描述与控制地址是局域网明文 `http://`，Android 8+ 的 NetworkSecurityPolicy 会拦截，`network_security_config.xml` 的白名单只能按域名放行、对 IP 地址无效，也不该为局域网设备放宽白名单。`LocalHttpClient` 在连接前校验 DNS 解析出的**每一个**地址都属于私有网段 / 回环 / 链路本地（`DlnaProtocol.isPrivateAddress`），公网地址直接拒绝，所以它不能当作通用明文客户端来用。
- **交互与 PiliPlus 一致**：进入 `CastActivity` 即搜索，点设备后先在后台 `pause` 上一台（失败忽略），再 `SetAVTransportURI` + `Play`；成功高亮该行并提示，失败恢复状态并提示原因。每轮搜索有 `scanGeneration`，旧线程迟到的回调一律丢弃。
- **权限与清单**：`CHANGE_WIFI_MULTICAST_STATE` 仅用于拿 `MulticastLock` 收 SSDP 多播回包；`CastActivity` 主清单 `exported="false"`，debug 清单按调试约定补导出 + DUMP 条目。
- **未做**：进度 / 音量回控、设备状态订阅（与 PiliPlus 现行能力一致）。

---

## 10. 动手前的检查清单

1. 确认要改的类属于哪一层：`activity/`（UI）→ `api/`（网络+解析）→ `util/`（基建）→ `model/`（数据）。
2. 网络请求**必须**在 `CenterThreadPool.run {}` 里调，API 方法是阻塞的。
3. 新增页面：选基类（第 3.2 节）→ 注册 Manifest → 如需菜单入口再改 `MenuActivity.btnNames` + `loadMenuEnabled` 默认值。
4. 新增 API：加在 `api/` 下对应类里，用 `NetWorkUtil.getJson/post` + `FormData`，纯解析部分抽成 `static` 函数以便单测。
5. 按[协作流程](agents/workflow.md)比对工作树、审查与交接。按[测试分册](agents/testing.md)做 L0，解析逻辑补 `app/src/test/` 单测。CI 构建任务见[构建分册](agents/build.md)，手表 UI 另按[本地运行说明](../scripts/watch-ui/README.txt)验证。
6. 改完顺手看一眼 `docs/review/fix-progress.md` 的待办，如果修掉了其中的条目就更新它。

---

## 11. 本地屏幕轮廓校准（26.12.24）

- **本地校准**（`util/view/`）：`ScreenProfile`（`screen_profile_v1`，逗号分隔 13 段版本化键值，字段顺序 width、height、rotation、shapeOrdinal、left、top、right、bottom、topLeftRadius、topRightRadius、bottomRightRadius、bottomLeftRadius）→ `ScreenCalibration`（读写、旋转换算）→ `RoundGeometry` / `RoundInsets` / `ScreenMetrics` / `DialogSizing`（纯函数，几何单测在 `util/view/`）。公共页面走 `BaseActivity`，播放器走 `activity/player/PlayerVideoGeometry.kt`，伪装页走 `activity/disguise/DisguiseRoundPadding.kt`。
- **按高度收窄的横向安全区间**：`ScreenProfile.band()` 给的是控件实际所在高度上的安全横向区间，用来替掉「整屏内接矩形」这种一刀切的保守做法；圆屏中间区域因此不再整段留白。`band()` 只保证 `atRotation(0..3)`，负数旋转会让 `repeat` 抛 `IllegalArgumentException`。
- **圆屏排版开关与屏幕校准的关系**：圆屏排版是**个人布局偏好**，屏幕校准是**设备物理轮廓**；校准生效时以校准轮廓为准，圆屏排版只在没有校准数据时兜底，两者不叠加计算，避免和百分比边距重复扣边。
- 校准细节与恢复策略见 `docs/screen-calibration.md`；离线几何测试样本在 `app/src/test/resources/display-profiles/`，预览工具在 `scripts/display_profile_preview.py`。涉及服务端上报的可选扩展经 `OptionalFeatures` 门面由私有仓提供。
