package com.RobinNotBad.BiliClient.player

import android.content.Context
import android.os.Build
import android.util.Log
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.TerminalApi
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.CrashReporter
import com.RobinNotBad.BiliClient.util.CrashTrail
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import tv.danmaku.ijk.media.player.IjkLibLoader
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipFile

/**
 * ijk 原生播放库（`libijkffmpeg.so` / `libijksdl.so` / `libijkplayer.so`）的一次性加载与失败降级。
 *
 * ## 为什么需要这个类
 *
 * `IjkMediaPlayer.loadLibrariesOnce(...)` 内部走 `System.loadLibrary`，加载失败抛的是
 * [UnsatisfiedLinkError]——它继承自 [Error] 而不是 [Exception]，所以仓库里那些
 * `catch (e: Exception)` 一律兜不住。崩溃 #48（26.10.16，共存版，Xiaomi baiji Mi Watch）就是
 * 一次 `dlopen failed: can't read file ".../lib/arm/libijksdl.so": Bad file descriptor`：
 * `loadLibrariesOnce` 在 `PlayerActivity.onCreate` 里裸调，异常直接冒到主线程，进程当场死掉。
 *
 * ## 为什么是「一次性」而不是每次重试
 *
 * `IjkMediaPlayer` 的 `mIsLibLoaded` 是静态标志，三个库全部加载成功才会置 true；
 * 只要中途失败，之后**任何一次** `IjkMediaPlayer()` 构造都会重新走 `loadLibrariesOnce`。
 * 也就是说「失败后继续用」= 每个页面都重试一遍、每次都往日志/系统里刷一遍同样的错误。
 * 因此这里一旦失败就在本进程内锁死（[STATE_FAILED]），后续调用直接返回 false、不再尝试、不再记日志，
 * 由调用方提示用户并退出播放页。
 *
 * ## 诊断信息
 *
 * 失败时把设备/系统/ABI/库目录/每个 .so 的存在性、可读性与大小写进 [Logu]（会进内存环形缓冲，
 * 崩溃报告与反馈都会附带），并在用户开着「崩溃自动上报」时上传一条崩溃报告——
 * 「Bad file descriptor」这类问题的根因在用户设备上（安装残留、存储异常、共享 uid 分包路径），
 * 本地复现不了，只能靠线上数据判断。
 *
 * ## 自检与自愈（26.12.12）
 *
 * 线上那批「播放器组件加载失败」全都有一个共同根因：设备上装的那个包里没有本机 ABI 的三件套
 * （装错分包、被改包工具剥掉、4.4 上装出空库目录）。因此 [ensureLoaded] 在真正 dlopen 之前先做两件事：
 *
 * 1. **自检**：`nativeLibraryDir` 里的三件套是否齐全且可用（存在 / 非空 / 可读）；
 * 2. **自愈**：缺库或加载失败时，把安装包里本机 ABI 的三件套解压到 `filesDir/ijk-libs/<abi>/`，
 *    再用自定义 [IjkLibLoader] 按绝对路径 `System.load`——包里有库的设备就此恢复，不用重装。
 *
 * 两条都不成时按 [PlayerNativeLibPolicy.classify] 分三类（装错 ABI / 包被改过 / 安装损坏），
 * 提示文案随之分情形（[failureText]）；**上报口径不变**，仍然按崩溃上报一次。
 *
 * ## 设备兼容性默认值（O6）
 *
 * 这里是「起播前一定会走到」的位置（[com.RobinNotBad.BiliClient.activity.player.PlayerActivity]、
 * `IjkPlayerBridge`、`VideoPlayerCore` 都先调 [ensureLoaded]），所以两件与设备相关的事都放这里做：
 *
 * 1. **华为 / 鸿蒙默认软解**：首次加载时把 `player_codec` 播种成 `false`（判据见
 *    [PlayerCompatPolicy.prefersSoftwareCodec]，取值为 `Build.MANUFACTURER/BRAND/MODEL`）。
 *    只写**用户没设过**的键（`prefs.contains` 为真就跳过），所以用户手动改过硬解后不会被反复改回去。
 *    解码方式的唯一读取点仍是 `PlayerActivity.hardwareDecodeEnabled()`，本类不参与播放决策。
 * 2. **ABI 覆盖不到时不硬试**：`app/libs/` 只发布了 `arm64-v8a` / `armeabi-v7a` / `x86` 三套 .so，
 *    其它 ABI（x86_64 模拟器、被裁剪的国产 ROM）上 `loadLibrariesOnce` 必然抛
 *    [UnsatisfiedLinkError]，再走一遍失败诊断只会在用户眼里变成一句「播放器组件加载失败」。
 *    判据见 [PlayerCompatPolicy.shouldUsePlatformMediaPlayer]，命中时直接不加载并置
 *    [isPlatformPlayerRequired]（供上层将来改走系统播放器）。
 */
object IjkNativeLibs {

    private const val TAG = "IjkNativeLibs"

    /** 还没尝试过加载。 */
    private const val STATE_UNLOADED = 0

    /** 三个库都加载成功，本进程内可以放心构造 [IjkMediaPlayer]。 */
    private const val STATE_LOADED = 1

    /** 本进程内加载失败过，不再重试。 */
    private const val STATE_FAILED = 2

    /** 与 `IjkMediaPlayer.loadLibrariesOnce` 里加载的三个库保持一致（顺序也一致）。 */
    private val NATIVE_LIBS = PlayerNativeLibPolicy.NATIVE_LIB_FILES.toTypedArray()

    /** 自愈解压目录（相对 `filesDir`）：`ijk-libs/<abi>/libijk*.so`。 */
    private const val EXTRACT_DIR_NAME = "ijk-libs"

    /** 三件套都解压完才写的完成标记（下次起播直接复用，不再读安装包）。 */
    private const val EXTRACT_MARKER = ".complete"

    @Volatile
    private var loadState = STATE_UNLOADED

    @Volatile
    private var failure: Throwable? = null

    /** 失败诊断是否已经上报过（同一进程只报一次，避免滑动短视频反复上报）。 */
    @Volatile
    private var reported = false

    /** 兼容性默认值是否已经处理过（只处理一次；没拿到 prefs 时不锁存，见 [seedCompatDefaults]）。 */
    @Volatile
    private var compatSeeded = false

    /** 设备 ABI 覆盖不到随包 .so，本进程应当改用系统播放器。 */
    @Volatile
    private var platformPlayerRequired = false

    /** 失败分类（决定 [failureText] 给哪一句；null 表示还没失败或失败时没来得及分类）。 */
    @Volatile
    private var failureKind: PlayerNativeLibPolicy.FailureKind? = null

    /** 自愈时解压用的是哪套 ABI（诊断用；null 表示没走自愈）。 */
    @Volatile
    private var extractedAbi: String? = null

    /** 自愈解压出来的库目录绝对路径（诊断用）。 */
    @Volatile
    private var extractedDir: String? = null

    /** 自愈过程中失败的原因（诊断用；null 表示没走自愈或自愈成功）。 */
    @Volatile
    private var selfHealError: String? = null

    /** 安装包内「三件套齐全」的 ABI 集合（扫一次缓存，诊断复用同一份）。 */
    @Volatile
    private var apkLibAbisCache: Set<String>? = null

    /**
     * 确保原生库已加载；可在主线程调用（正常路径只是一次 volatile 读 + 三次文件属性读）。
     *
     * 失败时返回 false 且**不会抛出任何 Throwable**，同时已经记录了诊断信息。
     * 调用方拿到 false 后必须自己走降级（提示 + 退出播放页），不要再构造 [IjkMediaPlayer]。
     *
     * 26.12.12 起多了一段「自检 + 自愈」（线上 20 多条同类崩溃的根因都是「装好的包里没有本机
     * ABI 的 `.so`」，详见 [PlayerNativeLibPolicy]）：
     *
     * 1. 先看 `nativeLibraryDir` 里三件套是否齐全且可用——齐全就按系统那份加载（正常路径，零开销）；
     * 2. 缺库或加载失败时，把**安装包**里本机 ABI 的三件套解压到应用私有目录，再用自定义
     *    [IjkLibLoader] 按绝对路径 `System.load`。这一步能把「装错分包 / 库被剥掉但包里其实有」
     *    的设备直接救回来——`loadLibrariesOnce` 成功后
     *    `mIsLibLoaded` 为真，后续所有 `IjkMediaPlayer()` 构造都会跳过加载，调用点一行不用改；
     * 3. 两条都不成才判失败（[PlayerNativeLibPolicy.classify]），诊断与上报口径保持原样。
     *
     * @param context 用于库目录自检、安装包解压、诊断采集与上报；传 null 时退化为「照旧直接加载」。
     */
    fun ensureLoaded(context: Context?): Boolean {
        // 设备兼容性默认值：必须在播放器读 player_codec 之前落地，所以放在最前面（只跑一次的轻量操作）
        seedCompatDefaults()
        // ABI 一个都覆盖不到时连 dlopen 都不用试：必然 UnsatisfiedLinkError，
        // 只会给用户留一句「加载失败」并白刷一屏诊断
        if (PlayerCompatPolicy.shouldUsePlatformMediaPlayer(supportedAbis())) {
            markUnsupportedAbi()
            return false
        }
        // 快路径：加载成功后这就是一次 volatile 读，不进入同步块
        if (loadState == STATE_LOADED) return true
        if (loadState == STATE_FAILED) return false
        var ok: Boolean
        synchronized(this) {
            if (loadState == STATE_UNLOADED) {
                // 关键点：catch 必须是 Throwable。UnsatisfiedLinkError / NoClassDefFoundError
                // 都是 Error，用 Exception 兜不住——#48 正是这样崩出去的。
                ok = try {
                    loadWithSelfHeal(context)
                } catch (t: Throwable) {
                    markFailed(context, t, null)
                    false
                }
            } else {
                // 别的线程刚做完：成功返回 true，失败返回 false（不再重试）
                ok = loadState == STATE_LOADED
            }
        }
        return ok
    }

    /**
     * 「能加载就加载，加载不了就自愈」的实际流程（只在 [ensureLoaded] 的同步块里跑一次）。
     *
     * @return 成功返回 true 且已置 [STATE_LOADED]；失败返回 false，此时诊断字段都已就位。
     */
    private fun loadWithSelfHeal(context: Context?): Boolean {
        // 没有 applicationInfo 时既查不了库目录也读不了安装包：照旧直接试一次（与原行为一致）
        if (context?.applicationInfo == null) {
            IjkMediaPlayer.loadLibrariesOnce(null)
            loadState = STATE_LOADED
            return true
        }

        val missing = missingNativeLibs(context)
        var firstError: Throwable? = null

        // ① 库目录齐全：按系统装好的那份加载（正常路径，不读文件、不解压）
        if (missing.isEmpty()) {
            try {
                IjkMediaPlayer.loadLibrariesOnce(null)
                loadState = STATE_LOADED
                return true
            } catch (t: Throwable) {
                firstError = t
                Logu.w(TAG, "库目录里的 .so 加载失败（${t.javaClass.simpleName}: ${t.message}），改试安装包内解压")
            }
        } else {
            Logu.w(TAG, "库目录缺 ${missing.size} 个 .so：${missing.joinToString()}，改试安装包内解压")
        }

        // ② 自愈：安装包里有本机 ABI 的三件套就解压到私有目录再 System.load
        val healed = trySelfHealFromApk(context)
        if (healed.loaded) {
            loadState = STATE_LOADED
            return true
        }

        // ③ 两条都不成：分类 → 记录 → 上报（口径保持原样，不改统计）
        val kind = PlayerNativeLibPolicy.classify(
            missingLibs = missing,
            dirEntries = libDirEntries(context),
            apkHasDeviceAbiLibs = healed.apkHasDeviceAbiLibs
        )
        val error = firstError ?: healed.error ?: UnsatisfiedLinkError(
            "原生播放库不可用（库目录与安装包内都没有本机 ABI 的 .so）"
        )
        markFailed(context, error, kind)
        return false
    }

    /** 一次「从安装包解压自愈」的结果。 */
    private class HealResult(
        /** 是否真的把库加载起来了。 */
        val loaded: Boolean,
        /** 安装包里是否有**本机 ABI** 的三件套（有却没加载起来 ⇒ 属于安装损坏而非装错包）。 */
        val apkHasDeviceAbiLibs: Boolean,
        val error: Throwable? = null
    )

    /**
     * 把安装包里的 `lib/<abi>/libijk*.so` 解压到 `filesDir/ijk-libs/<abi>/` 再按路径加载。
     *
     * 只在本机库目录缺库（或那份副本打不开）时才被调用，普通设备一次都不会走到。
     */
    private fun trySelfHealFromApk(context: Context): HealResult {
        val apkAbis = try {
            scanApkLibAbis(context)
        } catch (e: Throwable) {
            selfHealError = "扫描安装包失败：${e.javaClass.simpleName}: ${e.message}"
            Logu.w(TAG, "扫描安装包内的 .so 失败：${e.message}")
            emptySet()
        }
        val abi = PlayerNativeLibPolicy.pickApkAbi(supportedAbis(), apkAbis)
        if (abi == null) {
            Logu.w(
                TAG,
                "安装包里没有本机 ABI（${abiSummary()}）的播放库，包内可用 ABI=" +
                    (if (apkAbis.isEmpty()) "无" else apkAbis.joinToString(", "))
            )
            return HealResult(false, false)
        }
        val dir = try {
            extractNativeLibs(context, abi)
        } catch (e: Throwable) {
            selfHealError = "解压失败：${e.javaClass.simpleName}: ${e.message}"
            Logu.w(TAG, "从安装包解压播放库失败（ABI=$abi）：${e.message}")
            return HealResult(false, true, e)
        }
        extractedAbi = abi
        extractedDir = dir.absolutePath
        return try {
            IjkMediaPlayer.loadLibrariesOnce(LibDirLoader(dir))
            Logu.i(TAG, "已从安装包解压并加载播放库（ABI=$abi，目录=${dir.absolutePath}）")
            HealResult(true, true)
        } catch (t: Throwable) {
            selfHealError = "解压后仍加载失败：${t.javaClass.simpleName}: ${t.message}"
            Logu.w(TAG, "解压出来的播放库仍然加载失败（ABI=$abi）：${t.message}")
            HealResult(false, true, t)
        }
    }

    /**
     * 库目录里「缺的或不可用」的三件套。
     *
     * 判「可用」是 存在 + 大小 > 0 + 可读：线上 #48 那种 `Bad file descriptor` 的副本大小常常是 0，
     * 光判 `exists()` 会把它当成好文件、从而错过自愈机会。
     */
    private fun missingNativeLibs(context: Context): List<String> {
        val path = context.applicationInfo?.nativeLibraryDir ?: return NATIVE_LIBS.toList()
        return NATIVE_LIBS.filter { name ->
            val file = File(path, name)
            !file.isFile || file.length() <= 0L || !file.canRead()
        }
    }

    /** 库目录里的文件名列表；目录不存在或不可读时返回 null（[PlayerNativeLibPolicy.classify] 用）。 */
    private fun libDirEntries(context: Context?): List<String>? {
        val path = context?.applicationInfo?.nativeLibraryDir ?: return null
        return try {
            File(path).list()?.toList()
        } catch (e: Throwable) {
            null
        }
    }

    /**
     * 扫安装包里的 `lib/<abi>/` 条目，挑出「三件套齐全」的 ABI。
     *
     * 用 `publicSourceDir`（含 split）而不是 `sourceDir`：按 ABI 分包的安装方式下原生库可能落在
     * split 里，只读 base 会漏。结果按进程缓存（[apkLibAbisCache]），诊断复用同一份、不再读 zip。
     */
    private fun scanApkLibAbis(context: Context): Set<String> {
        apkLibAbisCache?.let { return it }
        val apk = apkFile(context) ?: return emptySet()
        val names = ArrayList<String>(256)
        ZipFile(apk).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                names.add(entries.nextElement().name)
            }
        }
        val abis = PlayerNativeLibPolicy.apkLibAbis(names)
        apkLibAbisCache = abis
        return abis
    }

    /** 安装包文件（优先 `publicSourceDir`）；取不到或不是文件时返回 null。 */
    private fun apkFile(context: Context?): File? {
        val info = context?.applicationInfo ?: return null
        val path = info.publicSourceDir?.takeIf { it.isNotEmpty() } ?: info.sourceDir
        if (path.isNullOrEmpty()) return null
        val file = File(path)
        return if (file.isFile) file else null
    }

    /**
     * 把安装包里 `lib/<abi>/` 下的三件套解压到 `filesDir/ijk-libs/<abi>/`。
     *
     * 三条纪律：
     * - **先写 `.tmp` 再改名**：中途被杀不会留下半个 `.so` 让下一次 `System.load` 报坏文件；
     * - **校验大小**：解压出来的长度必须等于 zip 条目长度，否则删掉重来；
     * - **完成标记**：三件都写完才建 [EXTRACT_MARKER]，下次起播直接复用，不再读安装包。
     *
     * 目标是应用私有目录（`/data/user/0/<pkg>/files/...`），可读可执行，符合 `System.load` 的要求。
     */
    private fun extractNativeLibs(context: Context, abi: String): File {
        val dir = File(File(context.filesDir, EXTRACT_DIR_NAME), abi)
        val marker = File(dir, EXTRACT_MARKER)
        val reusable = marker.isFile && NATIVE_LIBS.all { name ->
            File(dir, name).let { it.isFile && it.length() > 0L }
        }
        if (reusable) return dir
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
            throw IOException("创建解压目录失败：${dir.absolutePath}")
        }
        marker.delete()
        val apk = apkFile(context) ?: throw IOException("取不到安装包路径（applicationInfo.sourceDir）")
        ZipFile(apk).use { zip ->
            for (name in NATIVE_LIBS) {
                val entry = zip.getEntry("lib/$abi/$name")
                    ?: throw IOException("安装包里没有 lib/$abi/$name")
                val tmp = File(dir, "$name.tmp")
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output) }
                }
                if (tmp.length() != entry.size) {
                    val actual = tmp.length()
                    tmp.delete()
                    throw IOException("解压不完整：$name 实际 $actual 字节，应为 ${entry.size} 字节")
                }
                tmp.setReadable(true, false)
                tmp.setExecutable(true, false)
                val target = File(dir, name)
                if (target.exists() && !target.delete()) throw IOException("覆盖旧文件失败：$name")
                if (!tmp.renameTo(target)) {
                    tmp.delete()
                    throw IOException("重命名失败：$name")
                }
            }
        }
        marker.createNewFile()
        return dir
    }

    /**
     * 自定义 [IjkLibLoader]：按绝对路径 `System.load` 解压出来的 `.so`。
     *
     * ijk 传进来的名字是 `ijkffmpeg` / `ijksdl` / `ijkplayer`（**没有** `lib` 前缀与 `.so` 后缀，
     * 因为默认实现就是 `System.loadLibrary`），这里补回来再按路径加载。
     */
    private class LibDirLoader(private val dir: File) : IjkLibLoader {
        override fun loadLibrary(libName: String) {
            val file = File(dir, "lib$libName.so")
            if (!file.isFile) throw UnsatisfiedLinkError("解压目录里找不到 ${file.absolutePath}")
            System.load(file.absolutePath)
        }
    }

    /** 本进程是否已经确认原生库不可用。 */
    fun isLoadFailed(): Boolean = loadState == STATE_FAILED

    /**
     * 本进程是否应该改用系统（平台）播放器：设备 ABI 覆盖不到随包的 .so。
     *
     * 目前只有 [ensureLoaded] 会置位（返回 false 同时置位）；真正的「换播放器」动作在调用方，
     * 播放页尚未接这条分支（见交接说明），所以这里只提供判据。
     */
    fun isPlatformPlayerRequired(): Boolean = platformPlayerRequired

    /**
     * 给用户看的失败提示，按 [failureKind] **分情形**（26.12.12 拍板的口径）：
     *
     * - 装错 ABI 分包：直接说出「本机是 arm64-v8a / armeabi-v7a」，用户才知道该换哪个包；
     * - 包被改过：提示换回官方包（改包的人自己清楚动过什么）；
     * - 其余（含「库在却打不开」的安装残留、ABI 覆盖不到）：沿用「重装应用」的笼统口径
     *   [R.string.msg_ijk_native_load_failed]。
     *
     * 取不到 Context 或拿不到推荐 ABI 时一律退回 [DEFAULT_FAILURE_TEXT]，
     * 保证这条「已经失败了」的路径绝不再因为读资源崩一次。
     */
    fun failureText(context: Context?): String {
        val ctx = context ?: return DEFAULT_FAILURE_TEXT
        return when (failureKind) {
            PlayerNativeLibPolicy.FailureKind.WRONG_ABI_PACKAGE -> {
                val abi = PlayerNativeLibPolicy.recommendedAbi(supportedAbis())
                if (abi == null) ctx.getString(R.string.msg_ijk_native_load_failed)
                else ctx.getString(R.string.msg_ijk_native_libs_wrong_abi, abi)
            }
            PlayerNativeLibPolicy.FailureKind.PACKAGE_MODIFIED ->
                ctx.getString(R.string.msg_ijk_native_libs_repacked)
            PlayerNativeLibPolicy.FailureKind.INSTALL_CORRUPT,
            PlayerNativeLibPolicy.FailureKind.ABI_UNSUPPORTED,
            null -> ctx.getString(R.string.msg_ijk_native_load_failed)
        }
    }

    /**
     * 记录「原生库本身加载成功、但构造 [IjkMediaPlayer] 时仍然抛了 Throwable」的情况。
     *
     * 构造过程里还有 `initNativeOnce()`，理论上也可能失败；调用方应在 catch 里调它，
     * 这样诊断与上报和 [ensureLoaded] 失败走同一套。
     */
    fun reportCreateFailure(context: Context?, t: Throwable) {
        // 库都加载成功了才走到这里，构造仍失败只能按「安装/环境损坏」归类
        markFailed(context, t, PlayerNativeLibPolicy.FailureKind.INSTALL_CORRUPT)
    }

    /**
     * 首次起播前把「设备兼容性默认值」写进设置（目前只有一条：华为/鸿蒙默认软解）。
     *
     * 三条纪律：
     * - **只写没人写过的键**：`player_codec` 已经存在（用户改过、或上一版播种过）就直接返回，
     *   绝不覆盖用户的选择——否则用户在设置里手动改回硬解，下次进播放器又会被改走。
     * - **拿不到 prefs 就不锁存**：Application 还没起来时 [SharedPreferencesUtil.sharedPreferences]
     *   还是 null，这时直接 return，下次调用再试（否则这一整进程都不会播种）。
     * - **不抛异常**：写设置失败只记一行日志，不能因为一个默认值把起播搞崩。
     */
    private fun seedCompatDefaults() {
        if (compatSeeded) return
        val prefs = SharedPreferencesUtil.sharedPreferences ?: return
        compatSeeded = true
        try {
            if (prefs.contains(SettingsKeys.PLAYER_CODEC)) return
            if (!PlayerCompatPolicy.prefersSoftwareCodec(Build.MANUFACTURER, Build.BRAND, Build.MODEL)) return
            SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_CODEC, false)
            Logu.i(TAG, "华为/鸿蒙设备（${Build.MANUFACTURER}/${Build.BRAND}）默认解码方式播种为软解")
        } catch (e: Throwable) {
            Logu.w(TAG, "写入默认解码方式失败: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * 设备 ABI 覆盖不到随包 .so：不加载、不再重试，并记住「应该走系统播放器」。
     *
     * 这里**不走** [markFailed]：那条路径要采集库目录、上传崩溃报告，而 ABI 不匹配是
     * 出厂就定死的兼容性事实，不是故障，报上去只会污染崩溃统计。
     */
    private fun markUnsupportedAbi() {
        val first = !platformPlayerRequired
        platformPlayerRequired = true
        if (loadState == STATE_UNLOADED) loadState = STATE_FAILED
        if (first) {
            Logu.w(TAG, "设备 ABI（${abiSummary()}）没有随包 .so 覆盖，跳过 ijk，改走系统播放器")
        }
    }

    private fun markFailed(
        context: Context?,
        t: Throwable,
        kind: PlayerNativeLibPolicy.FailureKind?
    ) {
        val firstFailure = failure == null
        loadState = STATE_FAILED
        if (firstFailure) {
            failure = t
            if (kind != null) failureKind = kind
        }
        // 只有第一次失败时记这一行；之后 ensureLoaded 走 STATE_FAILED 快路径，不会再刷日志
        if (firstFailure) {
            Logu.e(TAG, "原生播放库加载失败（本进程不再重试）: ${t.javaClass.name}: ${t.message}")
        }
        // 目录探测是 File IO、上报是网络请求，都不能留在 Activity.onCreate 的主线程上
        CenterThreadPool.run {
            try {
                val diagnostics = buildDiagnostics(context, t)
                Logu.e(TAG, diagnostics)
                uploadOnce(context, t)
            } catch (e: Throwable) {
                Logu.e(TAG, "原生库失败诊断/上报本身出错: ${e.message}")
            }
        }
    }

    /** 是否上报由「隐私同意 + 崩溃自动上报开关」决定，判断落在 [TerminalApi.isCrashReportAutoEnabled]。 */
    private fun uploadOnce(context: Context?, t: Throwable) {
        if (reported) return
        reported = true
        val ctx = context?.applicationContext ?: return
        if (!TerminalApi.isCrashReportAutoEnabled()) {
            Logu.i(TAG, "未开启崩溃自动上报，原生库失败诊断只留在本地日志里")
            return
        }
        val result = CrashReporter.upload(
            ctx,
            t.javaClass.name + ": " + (t.message ?: ""),
            "原生播放库加载失败（已提示用户并退出播放页）",
            Thread.currentThread().name,
            Log.getStackTraceString(t),
            CrashTrail.snapshot(),
            Logu.ringSnapshot(),
            CrashReporter.uptimeSeconds()
        )
        // 26.11.20（崩溃记录加固）：upload 现在「先落盘再上传」，没发出去也会返回 CODE_SAVED_LOCALLY(-5)，
        // 那不代表失败、更不是报错 ID，日志里必须分开写，否则以后排查会被这条 -5 带偏。
        when {
            result.code >= 0 ->
                Logu.i(TAG, "原生库失败诊断已上报，报错ID=${result.code}")
            result.code == CrashReporter.CODE_SAVED_LOCALLY ->
                Logu.i(TAG, "原生库失败诊断未发出（网络不通），已存本机，下次启动自动重试")
            else ->
                Logu.e(TAG, "原生库失败诊断上报失败，code=${result.code}：${result.message}")
        }
    }

    /**
     * 采集失败现场。字段刻意围绕「能不能 dlopen 到那个 .so」来选：
     * 库目录与文件的存在性/可读性/大小能区分「安装包缺库」「分区/路径异常」「文件被别的东西占了」。
     */
    private fun buildDiagnostics(context: Context?, t: Throwable): String {
        val sb = StringBuilder()
        sb.append("=== 原生播放库加载失败诊断 ===\n")
        sb.append("异常: ").append(t.javaClass.name).append(": ").append(t.message).append('\n')
        sb.append("线程: ").append(Thread.currentThread().name).append('\n')
        sb.append("设备: ").append(Build.BRAND).append(' ').append(Build.MODEL)
            .append(" / device=").append(Build.DEVICE)
            .append(" / product=").append(Build.PRODUCT).append('\n')
        sb.append("系统: Android ").append(Build.VERSION.RELEASE)
            .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("ABI: ").append(abiSummary()).append('\n')

        val appInfo = context?.applicationInfo
        val libDirPath = appInfo?.nativeLibraryDir
        sb.append("库目录: ").append(libDirPath ?: "（取不到 nativeLibraryDir）").append('\n')
        sb.append("安装包: ").append(appInfo?.sourceDir ?: "-").append('\n')
        sb.append("失败分类: ").append(failureKind?.name ?: "-").append('\n')
        sb.append("安装包内库: ").append(apkLibAbisSummary(context)).append('\n')
        sb.append("自愈: ABI=").append(extractedAbi ?: "-")
            .append(" 目录=").append(extractedDir ?: "-")
            .append(" 错误=").append(selfHealError ?: "-").append('\n')
        if (!libDirPath.isNullOrEmpty()) {
            val dir = File(libDirPath)
            sb.append("库目录状态: 存在=").append(dir.exists())
                .append(" 可读=").append(dir.canRead())
                .append(" 可执行=").append(dir.canExecute()).append('\n')
            for (name in NATIVE_LIBS) {
                val file = File(dir, name)
                val exists = file.exists()
                sb.append("  ").append(name)
                    .append(": 存在=").append(exists)
                    .append(" 可读=").append(file.canRead())
                    .append(" 大小=").append(if (exists) file.length().toString() else "-")
                    .append('\n')
            }
            sb.append("目录内容: ").append(listLibDir(dir)).append('\n')
        }

        sb.append("原始栈:\n").append(Log.getStackTraceString(t)).append('\n')
        sb.append("=== 诊断结束 ===")
        return sb.toString()
    }

    /** 诊断用的一行：安装包里「三件套齐全」的 ABI（扫不到就给原因）。 */
    private fun apkLibAbisSummary(context: Context?): String {
        val ctx = context ?: return "（无 Context）"
        return try {
            val abis = apkLibAbisCache ?: scanApkLibAbis(ctx)
            if (abis.isEmpty()) "（安装包内没有整套播放库）" else abis.joinToString(", ")
        } catch (e: Throwable) {
            "（扫描失败: ${e.javaClass.simpleName}）"
        }
    }

    private fun listLibDir(dir: File): String {
        return try {
            val names = dir.list()
            if (names == null) {
                "（list() 返回 null，目录不可读）"
            } else if (names.isEmpty()) {
                "（空目录）"
            } else {
                names.joinToString(", ")
            }
        } catch (e: Throwable) {
            "（读取失败: ${e.javaClass.simpleName}）"
        }
    }

    /**
     * 设备声明的 ABI 列表。
     *
     * `Build.SUPPORTED_ABIS` 是 API 21 字段，minSdk 19 下必须先判 SDK_INT 再读；21 以前退回
     * `CPU_ABI` + `CPU_ABI2`（后者在部分 64 位设备上是 null，先滤掉再拼）。
     */
    private fun supportedAbis(): List<String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            return Build.SUPPORTED_ABIS?.filter { it.isNotEmpty() } ?: emptyList()
        }
        return listOf(Build.CPU_ABI, Build.CPU_ABI2)
            .filterNotNull()
            .filter { it.isNotEmpty() }
    }

    /** 诊断用的一行 ABI 摘要；取不到时给 `-`。 */
    private fun abiSummary(): String = supportedAbis().joinToString(", ").ifEmpty { "-" }

    private const val DEFAULT_FAILURE_TEXT = "播放器组件加载失败，无法播放视频"
}
