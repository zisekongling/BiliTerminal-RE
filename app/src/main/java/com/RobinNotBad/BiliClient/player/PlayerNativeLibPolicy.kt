package com.RobinNotBad.BiliClient.player

import java.util.Locale

/**
 * 「这个装好的包里到底有没有本机 ABI 的播放库」的纯判据（26.12.12）。
 *
 * ## 为什么需要它
 *
 * 线上控台那 20 多条 `UnsatisfiedLinkError / 原生播放库加载失败` 全是同一个形状：
 * 设备上装的那个 APK 里**没有**本机 ABI 的 `libijkffmpeg/libijksdl/libijkplayer.so`。
 * 现场分三种，用户能做的动作各不相同，所以文案也必须分开：
 *
 * 1. 装错了 ABI 分包（4.4 设备尤其多：Android 4.4 安装时不校验 ABI，会静默装出空库目录）；
 * 2. 装的是第三方二次打包 / 精简包（库目录里躺着 `libgame.so` 这种不属于本项目的 .so）；
 * 3. 库文件在但 dlopen 打不开（安装残留、存储异常，即 #48 的 `Bad file descriptor`）。
 *
 * ## 为什么抽成纯函数
 *
 * 判据全是「读一串文件名、做一个集合比较」，但写进 [IjkNativeLibs] 就粘上 Context / ZipFile /
 * `android.os.Build`，只能靠真机验证。抽出来之后，线上那些现场的设备 ABI 与库目录清单可以
 * 直接喂进 JVM 单测（见 `PlayerNativeLibPolicyTest`）。
 *
 * ## 不做什么
 * - 不碰文件系统、不碰 ZipFile、不做任何解压：调用方拿到判据后自己动手。
 * - 不决定「该不该上报」：上报口径仍由 [IjkNativeLibs] 决定（保持原样，不改统计口径）。
 */
object PlayerNativeLibPolicy {

    /**
     * 播放内核三件套（与 `IjkMediaPlayer.loadLibrariesOnce` 里加载的顺序、名字一致）。
     *
     * 只是**文件名**层面的判据数据，真正的加载顺序仍由 ijk 自己决定，别拿这个列表去 `System.load`。
     */
    val NATIVE_LIB_FILES: List<String> = listOf("libijkffmpeg.so", "libijksdl.so", "libijkplayer.so")

    /**
     * 本仓库随包发布的**全部** `.so`（对应 `app/libs/{arm64-v8a,armeabi-v7a,x86}`）。
     *
     * 用它把「自家库」和「别人塞进来的库」分开：正常安装的库目录里除了三件套还有
     * `libbrotli.so` / `libndkbitmap.so`，把这两个当成「改包痕迹」会造成大量误判。
     * `app/libs/` 下增删 .so 时这里要同步（与 [PlayerCompatPolicy.SUPPORTED_NATIVE_ABIS] 同一条纪律）。
     */
    val OWN_LIB_FILES: List<String> = listOf(
        "libijkffmpeg.so", "libijksdl.so", "libijkplayer.so", "libbrotli.so", "libndkbitmap.so"
    )

    /** 失败分类：决定给用户看哪一句（文案见 `strings.xml`，映射在 [IjkNativeLibs.failureText]）。 */
    enum class FailureKind {
        /** 安装包里就没有本机 ABI 的三件套：装错了分包 / 装到只带 32 位的老包。 */
        WRONG_ABI_PACKAGE,

        /** 库目录里有不属于本项目的 .so：包被二次打包或精简过。 */
        PACKAGE_MODIFIED,

        /** 库文件在（或只缺一部分）却打印不开：安装残留、存储异常。 */
        INSTALL_CORRUPT,

        /** 设备 ABI 一个都不在随包覆盖范围内：兼容性事实，不是故障。 */
        ABI_UNSUPPORTED,
    }

    /**
     * 从安装包（zip）的条目名里挑出「三件套齐全」的 ABI 集合。
     *
     * @param entryNames zip 条目名列表，如 `lib/armeabi-v7a/libijksdl.so`；也容忍以 `/` 开头的写法。
     *   null / 空表返回空集。大小写不敏感（APK 里通常是小写，但不同打包工具会改）。
     */
    @JvmStatic
    fun apkLibAbis(entryNames: List<String>?): Set<String> {
        if (entryNames.isNullOrEmpty()) return emptySet()
        val byAbi = HashMap<String, MutableSet<String>>()
        for (raw in entryNames) {
            val parts = splitLibEntry(raw) ?: continue
            byAbi.getOrPut(parts.first) { HashSet() }.add(parts.second)
        }
        val needed = NATIVE_LIB_FILES.toSet()
        val complete = LinkedHashSet<String>()
        for ((abi, files) in byAbi) {
            if (files.containsAll(needed)) complete.add(abi)
        }
        return complete
    }

    /**
     * 自愈时该从安装包里解压哪一套 ABI 的库。
     *
     * 顺序按**设备自己声明的 ABI 优先序**来（`Build.SUPPORTED_ABIS` 已经是有序的：
     * 64 位设备上 `arm64-v8a` 在前），所以首次命中就是设备真正想用的那套。
     *
     * @return 归一化后的 ABI 名（如 `armeabi-v7a`）；设备 ABI 与包内 ABI 无交集时返回 null。
     */
    @JvmStatic
    fun pickApkAbi(deviceAbis: List<String>?, apkAbisWithAllLibs: Set<String>?): String? {
        if (deviceAbis.isNullOrEmpty() || apkAbisWithAllLibs.isNullOrEmpty()) return null
        for (raw in deviceAbis) {
            val abi = normalizeAbi(raw) ?: continue
            if (!PlayerCompatPolicy.isSupportedNativeAbi(abi)) continue
            if (apkAbisWithAllLibs.any { normalizeAbi(it) == abi }) return canonicalAbi(abi)
        }
        return null
    }

    /**
     * 判失败类型。
     *
     * @param missingLibs 库目录里缺的（或存在但不可用的）三件套；传 null 等价于「三个都缺」。
     * @param dirEntries 库目录里的文件名列表；null 表示读不到（目录不存在 / 不可读）。
     * @param apkHasDeviceAbiLibs 安装包里是否有**本机 ABI** 的三件套（即 [pickApkAbi] 有结果）。
     */
    @JvmStatic
    fun classify(
        missingLibs: List<String>?,
        dirEntries: List<String>?,
        apkHasDeviceAbiLibs: Boolean,
    ): FailureKind {
        val missing = missingLibs ?: NATIVE_LIB_FILES
        // 库都在却打不开：安装残留 / 存储异常（#48 的 Bad file descriptor 就是这一类）
        if (missing.isEmpty()) return FailureKind.INSTALL_CORRUPT
        // 包里就有本机 ABI 的三件套，解压加载后仍然失败：按安装损坏兜底，不再甩锅给用户装的包
        if (apkHasDeviceAbiLibs) return FailureKind.INSTALL_CORRUPT
        // 库目录里躺着不属于本项目的 .so：包被改过（改包工具塞进去的 libgame.so 等）
        if (dirEntries != null && dirEntries.any { isForeignLib(it) }) return FailureKind.PACKAGE_MODIFIED
        // 只缺一部分：更像安装损坏，而不是装错架构
        if (missing.size < NATIVE_LIB_FILES.size) return FailureKind.INSTALL_CORRUPT
        // 三件套一个都没有、目录里也没有别人的库：装的是错架构 / 精简包
        return FailureKind.WRONG_ABI_PACKAGE
    }

    /**
     * 某个库目录条目是不是「不属于本项目的 .so」。
     *
     * 只有 `.so` 才有判断意义：`notes.txt`、`.tmp` 之类的残留文件不构成改包证据。
     */
    @JvmStatic
    fun isForeignLib(entry: String?): Boolean {
        val name = entry?.trim()
        if (name.isNullOrEmpty()) return false
        if (!name.endsWith(".so", ignoreCase = true)) return false
        return OWN_LIB_FILES.none { it.equals(name, ignoreCase = true) }
    }

    /**
     * 该劝用户装哪一套 ABI 的包：设备自己声明的 ABI 里，第一个被随包 .so 覆盖到的。
     *
     * 32 位手表（只有 `armeabi-v7a`）会得到 `armeabi-v7a`，64 位手机得到 `arm64-v8a`。
     * 一个都覆盖不到（如 `x86_64` 模拟器）时返回 null，文案退回笼统口径。
     */
    @JvmStatic
    fun recommendedAbi(deviceAbis: List<String>?): String? {
        if (deviceAbis.isNullOrEmpty()) return null
        for (raw in deviceAbis) {
            val canonical = canonicalAbi(raw) ?: continue
            return canonical
        }
        return null
    }

    /** 归一化 ABI 名（trim + 小写）；空白返回 null。 */
    @JvmStatic
    fun normalizeAbi(abi: String?): String? {
        val trimmed = abi?.trim()?.lowercase(Locale.US)
        return if (trimmed.isNullOrEmpty()) null else trimmed
    }

    /** 归一化后对齐到 [PlayerCompatPolicy.SUPPORTED_NATIVE_ABIS] 的写法；不在覆盖范围内返回 null。 */
    @JvmStatic
    fun canonicalAbi(abi: String?): String? {
        val normalized = normalizeAbi(abi) ?: return null
        return PlayerCompatPolicy.SUPPORTED_NATIVE_ABIS.firstOrNull { normalizeAbi(it) == normalized }
    }

    /** 拆 `lib/<abi>/<file>.so`；不合形状返回 null。 */
    private fun splitLibEntry(entry: String?): Pair<String, String>? {
        if (entry.isNullOrEmpty()) return null
        val normalized = entry.replace('\\', '/').trimStart('/')
        val segments = normalized.split('/')
        if (segments.size != 3) return null
        if (!segments[0].equals("lib", ignoreCase = true)) return null
        val abi = normalizeAbi(segments[1]) ?: return null
        val name = segments[2]
        if (!name.endsWith(".so", ignoreCase = true)) return null
        return abi to name.lowercase(Locale.US)
    }
}
