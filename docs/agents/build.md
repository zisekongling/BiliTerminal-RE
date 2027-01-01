# 构建与单测

> 运行前先看本页「构建前的机器检查」。纯文档按[验证矩阵](testing.md)处理。

## 命令

```bash
./gradlew.bat :app:assembleDebug                 # 编译验证（两个 flavor 都编）；CI 也跑它
./gradlew.bat :app:testStandardDebugUnitTest     # 纯 JVM 单测（普通版）
./gradlew.bat :app:testCoexistDebugUnitTest      # 纯 JVM 单测（共存版，同源码）
./gradlew.bat :app:assembleRelease               # 正式包（R8 + ABI 分包，两个 flavor 都出）
```

**CI 实际跑什么**（`.github/workflows/ci.yml`；push / PR 到 `main` 与手工触发都会跑）：先跑秒级 `quick-checks` job（变更路径分流 + `scripts/ci` 校验器自测 + `markdownlint`）；仅改 `*.md` / `docs/**` 时跳过重型 Gradle 构建，否则继续跑 `build-and-test` job：合并 `:app:verifyVersionConsistency :app:assembleDebug :app:testStandardDebugUnitTest :app:compileStandardDebugAndroidTestKotlin`（两个 flavor 共用同一份 `app/src/test`，CI 只跑 standard 单测消除重复；androidTest 只做编译校验，无设备 runner 不执行；coexist 仍由双 flavor 的 `assembleDebug` 与 `assembleRelease` 覆盖）→ `scripts/ci/regression.py` 核对关键回归用例 → `:app:assembleRelease`（unsigned 冒烟：CI 不写签名材料；验 R8 + `shrinkResources` + `keep.pro`，两个 flavor × 3 ABI 分包 + 通用包）。发版链在 `build-release.yml`，只跑 `testStandardDebugUnitTest` + 依次签名构建 `assembleStandardRelease`、`assembleCoexistRelease`（前面还有 `verify-version` 硬校验 tag ↔ 版本号）。本地仍按下面这几条自己先过一遍。

**曾经的「测试版构建」属性已拔出**：`-PtestBuild=<name>` 那套（`BuildConfig.TEST_BUILD` / `util/TestBuild.kt` / `player/PlaybackDiag.kt` / `Logu` 的诊断期放大 / `ErrorCatch` 的带额度快照）在 2026-11-08 随「部分设备点播卡顿」专项收尾**整体删除**，`app/build.gradle` 里现在没有这个属性，传了也没有任何效果。要再出临时测试包，按 `docs/archive/superpowers/specs/2026-11-07-test-build-framework.md` §4 的清单重建。

## 单测任务名与产物

- **单测任务名带 flavor 前缀**（26.10.11 起引入 `standard` / `coexist` 两个 product flavor，见 `docs/architecture-map.md` §7.37）：`testDebugUnitTest` **已不存在**，写成它 Gradle 直接报任务找不到。
- 产物按 flavor 分目录：`app/build/outputs/apk/<flavor>/<buildType>/app-<flavor>-<abi>-<buildType>.apk`（发布附件里普通版会被 CI 改名回历史名 `app-<abi>-release.apk`，共存版是 `app-coexist-<abi>-release.apk`）。

## 交互式构建 / 装包（build_tui.py）

- **交互式构建 / 装包用 `build_tui.py`**（26.10.20 起，纯标准库、无第三方依赖）：`python build_tui.py` 进全屏 TUI —— 首两行切换「构建类型（Debug/Release）」与「发行渠道（普通版/共存版）」，下面是「构建 Debug / 构建 Release / **构建全部**（两渠道 × 两类型，4 个包一次出，带 `--continue` 所以某个变体失败其余照跑）/ **版本号 / 版本名**（`V`，直接改 `app/build.gradle` 的 `versionCode` / `versionName`，改完会询问是否同步改 `strings.xml` 的「【YY.MM.DD 本次更新】」锚点——不同步则 `check` / CI 的 `verifyVersionConsistency` 会失败，`assemble` 不受影响）/ 安装到真机 / 安装到模拟器」，安装时按设备 `ro.product.cpu.abi` 自动挑 ABI 分包（没有对应分包退通用包），包比源码旧会先自动构建。`↑↓` 选择、`←→` 切换、`Enter` 执行、`1-4` 直达、`A` 全构建、`V` 改版本、`R` 刷新设备、`C` 连接模拟器、`Q` 退出。
- 非 TTY 环境（CI / 管道）自动降级为行式菜单；也可走参数：`--connect` / `--list-devices` / `--list-apks` / `--list-version` / `--build --type release --flavor coexist` / `--build-all`（四变体一次构建）/ `--install --target emulator` / `--version-name 26.10.20 --version-code 2610200 [--sync-anchor]`（可与 `--build` / `--build-all` 连用，先改版本再构建）/ `--dry-run`（只打印命令，ABI 也真读）。
- **私有功能源码同步**：`P`（行式菜单 `[p]`）或 `--sync-private` 把 GitHub 私有仓库拉到 `private/`，机制与配置键见 `docs/optional-features.md`（`--private-repo` / `--private-token` / `--private-branch` 写进 `local.properties`，`--private-force` 覆盖已有目录）。菜单与构建横幅会显示 `私有功能：已就位 / 未获取`，未获取时构建出的就是公开版；`private/` 也算构建输入，同步完再构建不会误判「包是新的」。
- **私有源码会过期**：`private/` 被 gitignore，**每个 worktree 各一份**；Gradle 只看 `private/src/main/java` 在不在，不核对分支/提交，所以「已就位」的旧私有源码也能静默编进包。带私有功能的包在构建前必须核对 `git -C private log -1` 与 `git -C private status -sb`（应停在私有 `origin/main` 且干净），落后就用 `--sync-private --private-force`；有未提交改动先备份。
- **调用的就是上面那几条 Gradle 任务**，所以任务名变化时要同步改脚本里的 `task_name()`。adb 从 PATH / `ANDROID_HOME` / `local.properties` 的 `sdk.dir` 里找。改版本只动 `build.gradle` 那一行、按原样保留换行（CRLF / LF 都行，写后回读校验）。

## 模拟器与 adb

> **模拟器不自己出现在 `adb devices` 里是常态**：MuMu / 雷电 / 夜神这类要 `adb connect 127.0.0.1:<端口>`（MuMu 12 是 16384，老版 5555 / 7555）。脚本在「一台在线设备都没有」时自动扫这几个端口，也可按 `C` / `--connect` 手动触发。

- **别用 `ro.kernel.qemu` 判真机/模拟器**——MuMu 不写这个属性（实测为空），脚本改成看 AVD 序列号、`ro.hardware`、虚拟机 DMI（MuMu 报 `innotek GmbH` / `NiohBox`）、本机回环 TCP、x86 ABI 兜底。
- MuMu 会同时开 5555 / 7555 / 16384 三个转发口，`adb devices` 会出现三条同一台机器，脚本按 `settings get secure android_id` 去重成一台。
- 调试包签名：26.11.19 起**本机 `local.properties` 配了 `KEY_PATH` 时 debug 包直接共用正式签名**（`app/build.gradle` 的 `buildTypes.debug`：`signingConfigs.release.storeFile != null ? release : debug`），所以设备上装着正式版也能 `-r` 覆盖升级、不丢登录态；没配 `KEY_PATH`（别人 clone 下来直接编）时退回默认 debug 签名，公开仓库仍能独立编译。签名仍不一致时 adb 拒装，脚本会提示先卸载（**会清空登录态**），别自动替用户卸。
- **临时全量诊断包**：`./gradlew.bat :app:assembleStandardDebug -PdiagLog=true --no-configuration-cache`。`-PdiagLog=true` 只对 debug 生效（`BuildConfig.DIAG_FULL_LOG=true`，`versionNameSuffix` 加 `-DIAG`；release 恒 false），启动后把全级别日志持续写到 `Download/rebili-full.log`（5MB 上限、超限保留末尾 2.5MB），崩溃页也会同步追加。**必须带 `--no-configuration-cache`**：Gradle configuration cache 会复用旧的 `diagLog=false`，包看起来新、实际没开日志。日志含全量请求与设备信息，只本地分析，不要公开上传。

## 多模块与工具链

- 多模块 `:app` / `:ijkplayer-java` / `:DanmakuFlameMaster` / `:brotlij`（后三个别乱动）。
- Gradle 8.14.5（`gradle/wrapper/gradle-wrapper.properties`）、AGP 8.5.2、Kotlin 2.0.0、JDK 17、minSdk 19 / compileSdk 34、`resConfigs 'zh'`。
- 降 minSdk 时必须先看 `docs/architecture-map.md` §1.1 的兼容清单（依赖版本下限、`Build.SUPPORTED_ABIS`、`res/drawable-v21` 双份资源等）。

## 环境坑（gradle.properties 等）

- `gradle.properties` **不再写死** `org.gradle.java.home`（26.10.20 起；旧版指向 `C:\Program Files\Java\jdk-17`，换台机器/换 JDK 发行版就报 `Value '...' given for org.gradle.java.home Gradle property is invalid`，整个构建起不来）——本机 JVM 不是 JDK 17 时在**用户级** `~/.gradle/gradle.properties` 里设，或让 `JAVA_HOME` 指向 17。
- 代理配置在第 97-101 行**是注释状态**；`compileSdk 34` 需要 `platforms/android-34` + `build-tools/34.0.0`（缺了 AGP 自动下载，licenses 已接受时），`sdk.dir` 写在 gitignore 的 `local.properties`，release 签名也读它。
- **`settings.gradle` 里不再有 aliyun 镜像**（26.12.10）：原来 `pluginManagement` 与 `dependencyResolutionManagement` 各挂一组 `maven.aliyun.com/repository/{google,public,gradle-plugin}` 并排在所有源最前。走代理时它极慢——实测同一个 jar 从 aliyun 20 秒只下 538 KB（`curl` 超时退出），Maven Central 785 KB 只要 0.7 秒；而 Gradle 在「Calculating task graph」阶段拉构建脚本 classpath，卡住时**不报错也不写文件**，只能看 `~/.gradle/caches/modules-2` 有没有新文件才分得清死活。现在只留 `gradlePluginPortal()` / `google()` / `mavenCentral()` / jitpack。国内直连慢时用 `--init-script` 临时插镜像，**别把镜像写回仓库**。
- **堆配置按通用开发机取值，别照顶配工作站写**（26.11.10 起）：`org.gradle.jvmargs` 4 G、`kotlin.daemon.jvmargs` 2 G、`org.gradle.workers.max=4`。旧值是 8 G / 8 G / 8，两个 daemon 叠加出十几个 G 的虚拟内存——在 2 核 / 7941 MiB 的小机器上构建时 `java` 被内核 OOM killer 杀掉（total-vm 11.7 G、anon-rss 2.85 G），连带把宿主的 `dsh-web.service` 一起拖死、机器重启两次。**内存更小的机器不要改这个文件**，用用户级 `~/.gradle/gradle.properties` 或 `./gradlew -Dorg.gradle.jvmargs=-Xmx1500m` 覆盖。
- **不要在 SSH 别名 `HK` 那台小服务器上编译本仓库**（2 核 / 7.9 G，常驻 2 个 Halo 容器 + 灵灵 + nginx，磁盘 29 G）：出包在本地开发机或 GitHub Actions 上做。确实要在这种小机器上验证时先 `free -m` 看余量，并加 `--max-workers=1 -Dorg.gradle.jvmargs=-Xmx1500m -Dkotlin.daemon.jvmargs=-Xmx1024m`；构建完顺手 `rm -rf ~/.gradle` 回收磁盘（一次全量构建的缓存就是 1 G 量级）。
- **两 flavor 并行编译会伪装成「语法错」**（26.11.14 实测）：`assembleDebug` 报 `> Task :app:compileCoexistDebugKotlin` + `Compilation error. See log for more details`，报告里**没有一行 `e:` 错误**——真因是 Kotlin daemon 拿不到内存（单独跑 `:app:compileStandardDebugKotlin` 才看到 `e: Daemon compilation failed: Not enough memory to run compilation. Try to increase it via 'gradle.properties'`）。`org.gradle.parallel=true` 下两个 flavor 的编译同时抢 4 G daemon + 2 G kotlin daemon，本机 31 G 内存但只剩 5.5 G 可用时必挂。**判据**：报编译错但输出里找不到 `^e: .*\.kt:` 行，就先怀疑内存；**解法**：加 `--no-parallel --max-workers=2` 重跑（同族历史记录见 `docs/review/fix-progress.md` 里「`--max-workers=1` 绕开两 flavor 并行 OOM」那条）。
- **CI 侧照着上一条治，别为了快把并行加回去**（26.11.22）：`.github/workflows/ci.yml` 的两条构建命令（`assembleDebug`、`assembleRelease` R8 冒烟）都带 `--no-parallel --max-workers=2`，`kotlin.daemon.jvmargs` 由 sed 设成 `-Xmx3072m -XX:+UseG1GC`（gradle daemon 仍是 2 G，合计 5 G）。起因是 CI 从 `a9d661b6` 之前连续三次红在「编译 Debug 包」，报 `java.lang.OutOfMemoryError: GC overhead limit exceeded`（`FastAnalyzer.<init>`），`:app:compileStandardDebugKotlin` 与 `:app:compileCoexistDebugKotlin` 各命中一次——同一个 2 G daemon 被两个 flavor 同时挤爆。`build-release.yml` 给 Gradle 和 Kotlin 各 3 G，两个版本分两次调用 Gradle，均用 `--no-parallel --max-workers=1`。
- **这台开发机的可用堆组合（26.12.12 实测，物理 7.9 GB / 提交上限 16.1 GB）**：`Win32_PageFileUsage` 显示 pagefile 固定 8 GB（`AutomaticManagedPagefile=False`），所以 `gradle.properties` 的 4 G + 2 G 两个堆必然起不来——`assembleDebug` 先报 `e: Daemon compilation failed: Connection to the Kotlin daemon has been unexpectedly lost`（外层一行 `e: .*\.kt:` 都没有），单跑 `:app:compileStandardDebugKotlin` 才看到 `Native memory allocation (malloc) failed to allocate … Error detail: Chunk::new`，把堆压到 1 G 又会撞 `java.lang.OutOfMemoryError: GC overhead limit exceeded`（Kotlin daemon 1 G 不够编 `:app`）。**实测能过的组合**：先 `./gradlew.bat --stop` 把旧 daemon 的提交内存收回来（可用物理内存从 1.6 GB 回到 2.5 GB），再跑 `--no-parallel --max-workers=1 "-Dorg.gradle.jvmargs=-Xmx1024m -XX:MaxMetaspaceSize=512m" "-Dkotlin.daemon.jvmargs=-Xmx1792m"`——`assembleDebug` 4m 29s、两 flavor 单测 53s 全绿。preflight（`AGENTS.md`「构建」节的内存 / 并行两项检查）在这种机器上不是形式，别省。
- 依赖仓库已在 `settings.gradle` 前置 aliyun 的 `google`/`public`/`gradle-plugin` 镜像；`copyApkToDesktop` 未挂在 `assembleRelease` 上，需手动跑。

## 构建前的机器检查（26.12.09 起）

每次开 Gradle 之前先查两项，含快筛和 TUI。由当次构建负责人确认，避免两个会话同时抢跑。

- **内存**：`powershell -NoProfile -Command '$os=Get-CimInstance Win32_OperatingSystem; "freeMB=" + [math]::Round($os.FreePhysicalMemory/1024)'`，可用 < 6 GB 视为紧张。**命令里只放 ASCII 字面量**——PS5.1 的 stdout 到管道按 GBK 输出，写中文标签会变成乱码（见全局 `AGENTS.md`「本机环境」）。
- **并行构建**：`./gradlew.bat --status` 里有 `BUSY` 的 daemon，或 `Get-CimInstance Win32_Process` 里出现 `GradleDaemon` / `GradleWrapperMain` / `KotlinCompileDaemon`，就算有构建在跑（别的 worktree 也算，它们共用同一份 CPU 与内存）。
- **紧张或有构建在跑就不开跑**：等旧的结束再来——自己起的用后台 job + `job_output` 收，别人的就隔一会儿复查上面两项到干净为止。别拿「快筛只编一个 flavor、应该不吃内存」当理由，它照样要起 gradle + kotlin daemon。
- **代价参考**：26.11.14 那台 31 G 机器只剩 5.5 G 可用时，两 flavor 并行把 Kotlin daemon 顶到 `Not enough memory to run compilation`；26.11.15 同工作区并发撞 `R.jar` 被占用。两次都不是代码问题，白跑一轮。

## 同工作区并发构建（多个会话同时改这个仓库）

26.11.15 实测：两个 agent 会话在**同一个工作区**同时跑 gradle（各一条 `assembleDebug`），会撞两类错误，**都不是代码问题**，改代码只会白跑：

- `:app:processStandardDebugResources` 失败：`…\compile_and_runtime_not_namespaced_r_class_jar\standardDebug\processStandardDebugResources\R.jar: 另一个程序正在使用此文件，进程无法访问。`——两个构建同时写同一份 R jar。
- `:app:compileStandardDebugKotlin` 失败：`java.lang.OutOfMemoryError: Java heap space`，或退化成 `Not enough memory to run compilation`——`kotlin.daemon.jvmargs` 的 2 G 被两个 daemon 摊薄。

**判据**：报错路径落在 `app/build/` 里、且 `Get-Process java` 能看到不止一组 gradle wrapper + daemon。**解法**：串行。先确认没有别的构建在跑——`Get-ChildItem app/build -Recurse -File | Sort-Object LastWriteTime -Descending | Select-Object -First 3` 看最近一两分钟还有没有新产物——再单独跑一次。多个会话共用一个工作树时**显式约定「谁先跑、跑完回一句」**，别凭感觉并发。顺带：并发会话还会互相 `git stash` / `git add -A` 卷走对方在制品，见 `docs/agents/workflow.md`「隔离工作树」。

## 构建节奏：快筛 / 全量 / 串行（26.12.01 起）

「每个改动都跑 `assembleDebug`」在单会话里没问题，多会话并行时就是主要的时间开销：最近 25 个会话里
`assembleDebug` 被调用 115 次，其中大部分只是想知道「这一改有没有编译过」。改成三档：

| 档 | 什么时候 | 命令 |
| --- | --- | --- |
| 快筛 | 改 Kotlin 的过程中，每改完一小块 | `./gradlew.bat :app:compileStandardDebugKotlin` |
| 全量 | 非纯文档候选，提交前一次跑完 | `./gradlew.bat :app:verifyVersionConsistency :app:assembleDebug :app:testStandardDebugUnitTest --no-parallel --max-workers=2 --no-configuration-cache`，成功后 `python scripts/ci/regression.py app/build/test-results/testStandardDebugUnitTest` |
| 加固 | 动到清单 / 资源 / 私有注入 / 发版前 | 再加 `:app:assembleRelease` |

- **快筛不替代全量**：它只证明 Kotlin 语法与引用没错，不证明资源、清单、Java 侧没问题。提交前那一档
  不能省，`AGENTS.md` 的 L0 口径不变。
- 一条命令里连写多个 task 只付一次配置开销，比连跑两条快得多。
- **跨会话仍然串行**：共用 `app/build` 时两条 gradle 会撞 R.jar、把 Kotlin daemon 顶到 OOM，判据与
  解法见上一节「同工作区并发构建」。独立 worktree 隔离构建目录，同机仍须串行。

## build cache 回放陈旧资源

`gradle.properties` 开着 `org.gradle.configuration-cache` 与 build cache。只要你改动 `res/` 的**文件集合**（新增/删除/移动资源文件），`:app:mergeDebugResources` 可能 `FROM-CACHE` 回放一份旧结果，症状是编译报莫名其妙的 `Unresolved reference 'R.layout.xxx'` 或新的 string/color 找不到，而源文件明明存在。此时必须：

```bash
./gradlew.bat :app:clean --offline --no-configuration-cache
./gradlew.bat :app:assembleDebug --offline --no-build-cache --no-configuration-cache
```

判断依据：`app/build/intermediates/merged_res/debug/**/` 里找不到该资源对应的 `.flat` 文件，但 `aapt2 compile` 单独编译它又是成功的。

注意两点：

1. **`clean` 和 `assemble` 必须分两次 Gradle 调用**。写在同一次调用里（哪怕顺序正确）可能因配置缓存复用而报 `ManifestMerger2$MergeFailureException: NoSuchFileException: .../navigation_json/debug/extractDeepLinksDebug/navigation.json`。
2. 光加 `--no-build-cache` 不够时，把 `--no-configuration-cache` 也带上——配置缓存会复用过期的任务图，让上面那条 `Unresolved reference 'R.layout.xxx'` 继续复现。

## 增量编译坏掉

- 报 `org.jetbrains.kotlin.util.FileAnalysisException … FileNotFoundException: app\build\tmp\kotlin-classes\debug\…\Xxx.class`（某个 class 被删了但增量状态没更新）：`clean` 后重建解决。
- **同一个坏状态的第二种长相（26.10.21 实测，更坑）**：某个 flavor 的 Kotlin 模块元数据被写成空文件，单测编译报一堆 `Unresolved reference`（顶层函数 / DSL / 扩展函数全解析不到，**类却能正常解析**），看着像主源码真的删了符号。判据是 `app/build/tmp/kotlin-classes/<flavor>Debug/META-INF/app_<flavor>Debug.kotlin_module` 的大小——正常 233 字节左右，坏的时候只有 24 字节。只删该 flavor 的 `kotlin-classes/<flavor>Debug` 与 `build/kotlin/compile<Flavor>DebugKotlin` 后重编即可恢复，不必整包 clean。
- **同一个坏状态的第三种长相（26.11.14 实测，最隐蔽：类丢了但构建全绿）**：`:app:dexBuilderStandardDebug` 报 `UP-TO-DATE`，可它的产物目录 `app/build/intermediates/project_dex_archive/<variant>/dexBuilder<Variant>/out/` 里少了某些类（本次是 `com/RobinNotBad/BiliClient/BiliTerminal.dex`），于是 APK 能装上、一启动就崩：

  ```text
  java.lang.RuntimeException: Unable to instantiate application com.RobinNotBad.BiliClient.BiliTerminal
  Caused by: java.lang.ClassNotFoundException: Didn't find class "com.RobinNotBad.BiliClient.BiliTerminal" on path: DexPathList[[zip file ".../base.apk"], ...]
  ```

  而 `assembleDebug` / 单测**依旧全部 BUILD SUCCESSFUL**，源码侧也查不出问题（`BiliTerminal.kt` 在、被 git 跟踪、`AndroidManifest.xml` 里 `android:name=".BiliTerminal"`、`build.gradle` 没有对它的 exclude，`kotlin-classes/standardDebug/` 下 `BiliTerminal.class` 还是刚编出来的）。

  **判据（两步都做，缺一会误判）**：

  1. `dexdump -f classes.dex`（dexdump 在 `%ANDROID_HOME%\build-tools\<ver>\dexdump.exe`，不在 PATH）里搜 `Class descriptor  : 'Lcom/RobinNotBad/BiliClient/BiliTerminal;` —— 坏的时候零命中；同时对照搜 `Lcom/RobinNotBad/BiliClient/activity/SplashActivity;`，它有命中才说明检索方法本身没问题。
  2. `Get-ChildItem app\build\intermediates -Recurse -Filter 'BiliTerminal*.dex'` 零命中，但同样的过滤在 `app\build\tmp\kotlin-classes\<variant>\com\RobinNotBad\BiliClient\` 下能找到 `BiliTerminal.class`（16645 字节、魔数 `CA FE BA BE`，说明编译环节正常）——丢在「编译之后、dex 化之时」。

  **修法**：`./gradlew.bat :app:dexBuilderStandardDebug --rerun-tasks` 后重跑 `:app:assembleStandardDebug` 即可，不必整包 clean，也不必删 `kotlin-classes`（删了也不会好，因为毛病在 dexBuilder 的产物里）。修好后 archive 里出现 `BiliTerminal*.dex`、`classes.dex` 里出现该类定义，`adb install -r` 后启动正常。

- **第四种长相（26.11.15 实测，丢的是伴生类，症状变成「卡启动页」）**：coexist flavor 的 `classes2.dex` 里少了 `com/RobinNotBad/BiliClient/activity/MenuActivity$Companion`，而 `MenuActivity;` 和它的 `$$ExternalSyntheticLambda*` 都在。`dexBuilderCoexistDebug` / `mergeDexCoexistDebug` / `packageCoexistDebug` / `assembleCoexistDebug` **全报 UP-TO-DATE 或 SUCCESSFUL**，APK 也装得上，但一启动就永久停在启动页「欢迎使用 RE:哔哩终端」：

  ```text
  W/System.err: java.lang.NoClassDefFoundError: Failed resolution of:
                Lcom/RobinNotBad/BiliClient/activity/MenuActivity$Companion;
      at com.RobinNotBad.BiliClient.activity.MenuActivity.<clinit>(Unknown Source:0)
      at com.RobinNotBad.BiliClient.activity.SplashActivity.proceedSplashFlow$lambda$11(SplashActivity.kt:364)
  ```

  **为什么一点提示都没有**：这句 `MenuActivity.btnNames[startActivityKey]` 包在 `SplashActivity.proceedSplashFlow()` 的 `catch (e: Exception)` 里（`SplashActivity.kt:446`，本意是「任何失败都退化成进本地列表页」），可 `NoClassDefFoundError` 是 `Error` 不是 `Exception`——接不住，`CenterThreadPool` 里的协程静默死掉，既不弹错也不跳页，界面就停在 splash 文案上。

  **判据**：`dexdump -l plain classes2.dex | Select-String "Class descriptor" | Select-String MenuActivity`——好的包里有一条 `MenuActivity$Companion;`，坏的没有；同时对照**同版本的 standard flavor APK**（一定有）。旁证：坏包体积明显偏小（本次 coexist arm64 14.6 MB，修好后 19.4 MB）。

  **修法**：删 `app\build\intermediates\project_dex_archive\coexistDebug\`、`app\build\intermediates\dex\coexistDebug\`、`dex_archive_input_jar_hashes\coexistDebug\`、`legacy_multidex_main_dex_list\coexistDebug\`、`dex_number_of_buckets_file\coexistDebug\` 后重跑 `:app:assembleCoexistDebug`（等价于 `--rerun-tasks`，但只重跑该 flavor 的 dex 链，51 秒出包），再用 dexdump 复核命中后再 `adb install -r`。

## 改主类构造参数后单测 `NoSuchMethodError`

改了某个主源码类（尤其是 `data class`）的**构造参数个数 / 类型**后，单测可能整批炸在同一条构造调用上，例如 26.11.14 给某个 API 层 `data class` 尾部追加了 3 个带默认值的参数后，一条判据单测里的 14 个用例全报：

```text
java.lang.NoSuchMethodError: 'void com.RobinNotBad.BiliClient.api.XxxApi$Item.<init>(...)'
  at com.RobinNotBad.BiliClient.player.XxxPolicyTest.<init-or-test>(XxxPolicyTest.kt:30)
```

这不是源码错，是**两份产物不同步 + build cache 回放**叠加：

1. 两个 flavor 各有自己的 `app/build/tmp/kotlin-classes/<flavor>Debug/`。只编了 `standardDebug` 时，`coexistDebug` 那份还是上一次（旧 ABI）的 class；单测编译任务的 classpath 能同时看到两份，于是按**旧 ABI** 生成了直调构造的字节码，运行时找不到方法。
2. `:app:compileStandardDebugUnitTestKotlin` 若命中缓存会 `FROM-CACHE`（日志里 `> Task :app:compileStandardDebugUnitTestKotlin FROM-CACHE`），把**改 ABI 之前**的旧测试字节码原样吐回来，表现为「明明改了源码，跑的还是老测试」。

**判断**：`javap -p app/build/tmp/kotlin-classes/standardDebug/<包路径>/XxxApi\$Item.class` 看构造签名，与 `coexistDebug` 那份对比——新的那侧会带 `int mask` + `DefaultConstructorMarker` 合成构造。

**修法（两步缺一不可）**：

```bash
./gradlew.bat :app:compileCoexistDebugKotlin                 # 让两个 flavor 的 class 一致
rm -rf app/build/tmp/kotlin-classes/standardDebugUnitTest     # 丢掉按旧 ABI 编出来的测试产物
./gradlew.bat :app:testStandardDebugUnitTest --no-build-cache
```

## VS Code 的 Java 语言服务器（不是编译问题）

- 症状：任意 `.java` 文件首行报 **`X.java is not on the classpath of project app, only syntax errors are reported`**，多个文件一起报，`Project Settings` 里对应项目的 `Sources` 显示 **「No source paths are configured」**。
- 判据：`%APPDATA%\Code\User\workspaceStorage\<hash>\redhat.java\jdt_ws\.metadata\.log` 里是 `src/main/java/... [in app] does not exist`（Java Model Exception code 969），且 `jdt_ws` 下**只有 `.metadata` 没有项目实体**。Gradle 侧同期是 `CONFIGURE SUCCESSFUL`，所以**编译/单测/打包全都正常**，坏的只是 JDT 的模型。
- **修法：重启 VS Code**（26.10.29 实测一次就好）。不要先去 `+ Add Source Root...` 手动补——项目是空壳时补的路径不会落地，还可能把错状态固化下来。
- 根因：vscode-java 用 Buildship 导入 Gradle 项目，而 Buildship **不认识 AGP 的 `android { sourceSets }`**（日志里多出来的根项目 `BiliTerminal-BiliTerminal-RE` 也是同一原因）。所以这类报错在 AGP 工程里会反复出现，**重启即可，不必当作代码缺陷去查**；要稳定的代码导航请用 Android Studio。

## 量体积与 APK 构成

- **量体积必须先 clean**：debug 包在**增量**构建下会产生大量 `classesN.dex` 分片，体积可以虚高 3~4 MB（实测同一份代码增量构建 19.96 MB、clean 构建 15.44 MB）。任何"改动前后比体积"的结论都必须在 `:app:clean` 之后分别测量。
- **APK 体积构成（26.09.11 实测，release arm64 9.73 MB）**：native `.so` **67.3%**（`libijkffmpeg.so` 单文件就占一半）、dex 17.9%、`res/` 8.2%、`resources.arsc` 5.0%。**死代码删除对 release 体积几乎无影响**——R8 本来就会 strip 掉未引用的类；实测整轮死代码+死依赖清理只减了约 0.22 MB（2.2%）。真正的大头是 `libijkffmpeg.so`（5.16 MB），要动它得用 NDK 重编精简编解码器，属于另一件事。

## 原生库

`app/libs/{arm64-v8a,armeabi-v7a,x86}/` 是已提交的 `.so`，日常别动；重建需 NDK r21e（见 `rebuild_all.sh` 等脚本）。

### 仅重建 ARMv7 播放器核心

26.12.27 起，ARMv7 的 `libijkplayer.so` 基于 IJK k0.8.8 和 [AVC 调度补丁](../../scripts/ijk-armv7/avc.patch)。使用 Python 3.12、Git 和 NDK r21e。按下表从 GitHub 下载对应版本的源码 tar.gz，放到同一个目录。重建脚本校验归档 SHA-256，在临时目录打补丁，链接仓库中同架构的 FFmpeg 和 SDL。

| 归档名 | 上游源码 | 提交 |
| --- | --- | --- |
| `ijk.tar.gz` | [IJK k0.8.8](https://github.com/bilibili/ijkplayer/archive/refs/tags/k0.8.8.tar.gz) | `cced91e3ae3730f5c63f3605b00d25eafcf5b97b` |
| `ff-full.tar.gz` | [FFmpeg ff3.4--ijk0.8.7--20180103--001](https://github.com/Bilibili/FFmpeg/archive/ff3.4--ijk0.8.7--20180103--001.tar.gz) | `2902e33f6e59ed77ddc1b372586c1ab8db1fb096` |
| `sound.tar.gz` | [SoundTouch ijk-r0.1.2-dev](https://github.com/Bilibili/soundtouch/archive/ijk-r0.1.2-dev.tar.gz) | `6bf39cd3bf6b0c156267d12446b0d6bdcfcd53c2` |

在仓库根目录执行，路径按本机实际位置传入。

```bash
python scripts/ijk-armv7/build.py --ndk /path/to/android-ndk-r21e --sources /path/to/archives
```

产物写到 `outputs/ijk-armv7/libijkplayer.so`。Windows x64 重建后与 Z10 实测版本逐字节一致，SHA-256 为 `84983027178c3fd169bd6dd08eb210b2ebd14c2f30c0a3a6a83f33aa655948ca`。更新仓库内的库时，同步保留对应源码补丁和实测记录。
