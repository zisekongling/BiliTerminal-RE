package com.RobinNotBad.BiliClient.ui.appearance

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.net.Uri
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText
import java.io.File

/**
 * 自定义背景图（外观体系里唯一新增的「看图」配置项）。
 *
 * 设计取舍：
 *
 * - **只存一份**：选中的图在 [install] 里拷进 `filesDir/appearance/background.img`，不留 URI。
 * - **存副本、可多张**（26.12.14）：选中的图在 [install] 里拷进 `filesDir/appearance/bg/bg_<序号>.img`，
 *   不留 URI；最多 [MAX_IMAGES] 张，超出淘汰最早加入的那张，每次冷启动换一张（见 [currentPath]）。
 *   本类**不申请存储权限**：读图权限由内置选图页（`activity/ImagePickerActivity.kt`）按需申请，
 *   拷完就不再需要原 URI。不用 cacheDir 是因为「设置 → 存储空间」页允许清临时文件，
 *   把用户精挑的图放那儿会被一键清掉。
 * - **解码只做一次**：[drawable] 里有「路径+大小+修改时间」做键的内存缓存，并且用
 *   `inSampleSize` 按最长边 [DECODE_MAX_DIM] 降采样、`RGB_565` 省内存。没有这张缓存，
 *   每次进 Activity 都会把原图整张解进内存，手表端很容易 OOM。
 * - **画在窗口背景上**：见 [ColorScheme.applyWindowTheme] 的接入点。`android.R.id.content`
 *   容器上有用户自定义边距（[com.RobinNotBad.BiliClient.activity.base.BaseActivity.applyUserPadding]），
 *   背景必须铺在 DecorView 这一层，否则边距外圈会露出底色。
 *
 * 纯计算（尺寸校验、降采样倍数、覆盖矩形、蒙版色）都提成了 internal 纯函数，JVM 单测可覆盖；
 * Android 相关的只有安装（拷文件）与解码。
 */
object BackgroundImage {

    /** 背景图绝对路径。空串 = 未设置。键名统一收在 [SettingsKeys]，这里只做别名。 */
    const val KEY_PATH = SettingsKeys.UI_BACKGROUND_PATH

    /** 多张列表（换行分隔的绝对路径），见 [paths]。空串 = 未设置。 */
    const val KEY_LIST = SettingsKeys.UI_BACKGROUND_LIST

    /** 轮换序号：每次冷启动自增，取模决定本次用第几张，见 [sessionSlot]。 */
    const val KEY_SEQ = SettingsKeys.UI_BACKGROUND_SEQ

    /** 单张图上限 16MB。手表端再大就没意义了，也避免拷大文件把内部存储塞满。 */
    const val MAX_BYTES = 16L * 1024 * 1024

    /** 单边上限，超过直接拒（避免解码时整数溢出与离谱的内存申请）。 */
    const val MAX_DIMENSION = 8192

    /** 解码时最长边缩到这个值。手表屏幕通常不到 500px，1024 已经足够清晰。 */
    const val DECODE_MAX_DIM = 1024

    /** 适配方式：填满（等比放大、超出裁切）或适应（等比缩到完整可见、四周留底色）。 */
    const val KEY_FIT = SettingsKeys.UI_BACKGROUND_FIT
    const val FIT_COVER = "cover"
    const val FIT_CONTAIN = "contain"
    const val DEFAULT_FIT = FIT_COVER

    /**
     * 遮罩强度（百分比，0/25/50/75）。蒙版色在暗色下去压暗、亮色下去提亮。
     * 存字符串而不是整数：设置页的 `listChoose` 统一按字符串存值（见 SettingsAdapter.ListChooseHolder）。
     */
    const val KEY_SCRIM = SettingsKeys.UI_BACKGROUND_SCRIM
    const val DEFAULT_SCRIM = 50

    /** 设置页给出的档位，单测与设置页共用，避免两边各写一份。 */
    val SCRIM_PERCENTS = intArrayOf(0, 25, 50, 75)

    private const val DIR_NAME = "appearance"
    private const val FILE_NAME = "background.img"

    /** 最多保留几张（26.12.14 用户定 10 张）。超出后淘汰最早加入的那张。 */
    const val MAX_IMAGES = 10

    /** 多张背景图的子目录（相对 `filesDir/appearance/`）。 */
    private const val LIST_DIR_NAME = "bg"
    private const val TEMP_SUFFIX = ".tmp"
    private const val COPY_BUFFER = 64 * 1024

    /** 清孤儿文件时只删这么旧之前的：另一次拷贝可能正在写它的临时文件。 */
    private const val ORPHAN_AGE_MS = 5 * 60 * 1000L

    @Volatile
    private var cachedKey: String? = null

    @Volatile
    private var cachedBitmap: Bitmap? = null

    /** 顶部区域原始平均色缓存（未叠加蒙版），随 [cachedKey] 失效。 */
    @Volatile
    private var cachedTopColorKey: String? = null

    @Volatile
    private var cachedTopColor: Int? = null

    /** 本进程选中的下标；-1 = 还没决定（见 [sessionSlot]）。 */
    @Volatile
    private var sessionSlotIndex = -1

    /**
     * 本进程实际选中的那张路径；null = 还没决定。
     *
     * 为什么缓存路径而不只缓存下标：同一次运行里列表可能变短（管理页删图），
     * 下标即使仍落在区间内也会指向**另一张**——那正是规格禁止的「本次使用期间跳图」。
     */
    @Volatile
    private var sessionPath: String? = null

    /** 与 [sessionPath] 对应的偏好原始列表串；未变更且当前图仍有效时跳过全量文件校验。 */
    @Volatile
    private var sessionListRaw: String? = null

    private fun isFileUsable(path: String): Boolean =
        File(path).let { it.isFile && it.length() > 0L }

    /** 当前是否设置了可用的背景图（热命中只校验当前图，不遍历整个图库）。 */
    fun isEnabled(): Boolean {
        val cached = sessionPath
        val cachedRaw = sessionListRaw
        if (cached != null && cachedRaw != null) {
            val currentRaw = SharedPreferencesUtil.getString(KEY_LIST, "")
            if (currentRaw == cachedRaw && isFileUsable(cached)) return true
        }
        return paths().isNotEmpty()
    }

    /**
     * 本次进程该用哪张（每次冷启动前进一格）；一张都没有时返回空串。
     *
     * 热命中时只核验当前图是否仍存在且列表未变，避免每个页面打开都枚举整个图库。
     * 只决定「哪张」，解码仍只有一份缓存（见 [loadBitmap]），所以张数变多不会涨内存。
     */
    fun currentPath(): String {
        val cached = sessionPath
        val cachedRaw = sessionListRaw
        val currentRaw = SharedPreferencesUtil.getString(KEY_LIST, "")
        if (cached != null && cachedRaw != null && currentRaw == cachedRaw && isFileUsable(cached)) {
            return cached
        }
        val list = paths()
        if (list.isEmpty()) {
            sessionPath = null
            sessionListRaw = null
            return ""
        }
        val resolvedRaw = SharedPreferencesUtil.getString(KEY_LIST, "")
        if (cached != null && list.contains(cached)) {
            sessionListRaw = resolvedRaw
            return cached
        }
        val chosen = list[sessionSlot(list.size)]
        sessionPath = chosen
        sessionListRaw = resolvedRaw
        return chosen
    }

    /**
     * 已选背景图列表（顺序 = 加入顺序）。
     *
     * 文件被外部删掉（清存储、卸载残留）时顺手把死路径剔掉；老版本的单张图在第一次读时自动并入。
     */
    fun paths(): List<String> {
        val stored = parseList(SharedPreferencesUtil.getString(KEY_LIST, ""))
        if (stored.isEmpty()) return migrateLegacy()
        val alive = stored.filter { File(it).let { f -> f.isFile && f.length() > 0L } }
        if (alive.size != stored.size) writeListSilently(alive)
        return alive
    }

    /** 本进程选中的下标。第一次问的时候把偏好里的序号 +1 并落盘，于是每次冷启动都会换一张。 */
    private fun sessionSlot(size: Int): Int {
        val cached = sessionSlotIndex
        if (cached in 0 until size) return cached
        val seq = SharedPreferencesUtil.getLong(KEY_SEQ, 0L)
        val index = nextIndex(seq, size)
        SharedPreferencesUtil.putLongSync(KEY_SEQ, seq + 1)
        sessionSlotIndex = index
        return index
    }

    /**
     * 老版本只存了一张（[KEY_PATH]）：第一次读列表时把它并进来，升级后背景不变。
     *
     * 两个关键点：
     * 1. 文件必须真的在——否则迁进来的是一条死路径；
     * 2. 迁完**静默清掉旧键**，否则「列表为空 → 又读到旧键 → 又迁移」会来回循环。
     * 这里用 [writeListSilently] 而不是 [writeList]：迁移发生在读路径里，
     * 不该顺手把外观版本号往上顶（那会让其它页面的 onResume 白重建一次）。
     */
    private fun migrateLegacy(): List<String> {
        val legacy = SharedPreferencesUtil.getString(KEY_PATH, "")
        if (legacy.isEmpty()) return emptyList()
        val file = File(legacy)
        if (!file.isFile || file.length() <= 0L) {
            SharedPreferencesUtil.putStringSync(KEY_PATH, "")
            return emptyList()
        }
        writeListSilently(listOf(legacy))
        SharedPreferencesUtil.putStringSync(KEY_PATH, "")
        return listOf(legacy)
    }

    /** 业务写入（加图 / 删图 / 清空）：要 bump 外观版本，让其它页面重建。 */
    private fun writeList(list: List<String>) {
        sessionListRaw = null
        AppearanceManager.setBackgroundList(list)
    }

    /** 读路径上的内部整理（迁移、剔死路径）：只改偏好，不动版本号。 */
    private fun writeListSilently(list: List<String>) {
        sessionListRaw = null
        AppearanceManager.setBackgroundList(list, bump = false)
    }

    // ==================== 纯逻辑（JVM 单测覆盖） ====================

    /** 偏好里的列表文本 → 路径列表：按行切、去空白、丢空项。 */
    fun parseList(raw: String?): List<String> =
        raw.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }

    /** 路径列表 → 偏好里的文本。 */
    fun joinList(paths: List<String>): String = paths.filter { it.isNotEmpty() }.joinToString("\n")

    /** 轮换下标：序号自增取模。`size <= 0` 返回 0，负序号也能落到合法区间。 */
    fun nextIndex(seq: Long, size: Int): Int {
        if (size <= 0) return 0
        val mod = (seq % size).toInt()
        return if (mod < 0) mod + size else mod
    }

    /**
     * 追加一张并裁到上限：返回 `[保留的列表, 被淘汰掉的路径]`。
     *
     * 淘汰的是**最早加入**的那张（列表头部），与「加入顺序即轮换顺序」一致。
     */
    fun appendCapped(current: List<String>, added: String, max: Int): Pair<List<String>, List<String>> {
        if (added.isEmpty()) return current to emptyList()
        val merged = (current + added).distinct()
        if (max <= 0 || merged.size <= max) return merged to emptyList()
        val overflow = merged.size - max
        return merged.drop(overflow) to merged.take(overflow)
    }

    /** 当前适配方式（[FIT_COVER] / [FIT_CONTAIN]），非法值回落填满。 */
    fun currentFit(): String = normalizeFit(SharedPreferencesUtil.getString(KEY_FIT, DEFAULT_FIT))

    /** 当前遮罩强度（0..100），非法值回落 [DEFAULT_SCRIM]。 */
    fun currentScrimPercent(): Int = coerceScrimPercent(
        SharedPreferencesUtil.getString(KEY_SCRIM, DEFAULT_SCRIM.toString())
    )

    /** 落盘位置：`filesDir/appearance/background.img`。 */
    fun imageFile(context: Context): File = File(File(context.filesDir, DIR_NAME), FILE_NAME)

    /** 多张背景图的目录：`filesDir/appearance/bg/`。 */
    fun listDir(context: Context): File = File(File(context.filesDir, DIR_NAME), LIST_DIR_NAME)

    /**
     * 把用户选中的图拷进私有目录并设为当前背景。
     *
     * @return null 表示成功；否则是给用户看的中文失败原因（走 [UiText] 原文回退）。
     * 与 [FontStyle.install] 一样是同步阻塞方法，调用方应放到后台线程。
     */
    fun install(context: Context, uri: Uri): String? {
        val copy = copyImage(context, uri)
        val error = copy.error
        if (error != null) return error
        val (kept, evicted) = appendCapped(paths(), copy.path, MAX_IMAGES)
        writeList(kept)
        evicted.forEach { File(it).delete() }
        sweepOrphans(context, kept)
        return null
    }

    /** 单张拷贝的结果：[path] 落盘后的绝对路径（失败为空串），[error] 失败原因（成功为 null）。 */
    private class CopyResult(val path: String, val error: String?)

    /**
     * 只做「读源 → 校验 → 拷进 `bg/`」，**不动偏好列表**。
     *
     * 抽出来是为了让 [installMany] 能把「写列表」合并成一次：以前每拷一张就写一遍列表，
     * 一次性加 5 张会把外观版本号顶 5 次，所有页面跟着白重建 5 次。
     */
    private fun copyImage(context: Context, uri: Uri): CopyResult {
        val dir = listDir(context)
        if (!dir.isDirectory && !dir.mkdirs()) return CopyResult("", UiText.of("无法创建背景图目录"))

        // 文件名用 nanoTime：同一次多选里连着加两张也不会撞名
        val target = File(dir, "bg_" + System.nanoTime() + ".img")
        val temp = File(dir, target.name + TEMP_SUFFIX)
        temp.delete()

        var copied = 0L
        var oversize = false
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return CopyResult("", UiText.of("无法读取该文件"))
            input.use { ins ->
                val out = temp.outputStream()
                try {
                    val buffer = ByteArray(COPY_BUFFER)
                    while (true) {
                        val read = ins.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        copied += read
                        if (copied > MAX_BYTES) {
                            oversize = true
                            break
                        }
                        out.write(buffer, 0, read)
                    }
                } finally {
                    out.close()
                }
            }
        } catch (t: Throwable) {
            temp.delete()
            return CopyResult("", UiText.fmt("复制图片失败：%1\$s", t.message ?: t.javaClass.simpleName))
        }

        if (oversize) {
            temp.delete()
            return CopyResult("", UiText.fmt("图片不能超过 %1\$dMB", MAX_BYTES / 1024 / 1024))
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            BitmapFactory.decodeFile(temp.absolutePath, bounds)
        } catch (t: Throwable) {
            temp.delete()
            return CopyResult("", UiText.of("无法识别该图片"))
        }

        rejectReason(copied, bounds.outWidth, bounds.outHeight)?.let {
            temp.delete()
            return CopyResult("", it)
        }

        target.delete()
        if (!temp.renameTo(target)) {
            temp.delete()
            return CopyResult("", UiText.of("保存背景图失败"))
        }
        return CopyResult(target.absolutePath, null)
    }

    /** 清除背景图：删文件 + 清偏好 + 丢解码缓存（由调用方负责重建界面）。 */
    fun clear(context: Context) {
        listDir(context).listFiles()?.forEach { it.delete() }
        val legacy = imageFile(context)
        legacy.delete()
        File(legacy.parentFile, FILE_NAME + TEMP_SUFFIX).delete()
        writeList(emptyList())
        // 老键一并清掉，否则下次读列表又会把它迁回来
        AppearanceManager.clearBackgroundPath(bump = false)
    }

    /** 一次加入多张的结果：[added] 是真正落盘成功的张数，[firstError] 是第一条失败原因（全成功为 null）。 */
    class AddResult(val added: Int, val firstError: String?)

    /**
     * 一次加入多张。
     *
     * 必须回真实成功张数：只回「第一条错误」时调用方只好拿选集长度当成功数，
     * 于是三张全失败也会提示「已加入 3 张」——那是说假话。
     */
    fun installMany(context: Context, uris: List<Uri>): AddResult {
        var added = 0
        var firstError: String? = null
        val targets = ArrayList<String>(uris.size)
        for (uri in uris) {
            val copy = copyImage(context, uri)
            val error = copy.error
            if (error == null) {
                targets.add(copy.path)
                added++
            } else if (firstError == null) {
                firstError = error
            }
        }
        if (targets.isNotEmpty()) {
            // 列表只写一次：一次多选就是一次外观变更，版本号也只该顶一次
            var list = paths()
            val evicted = ArrayList<String>()
            for (target in targets) {
                val (kept, dropped) = appendCapped(list, target, MAX_IMAGES)
                list = kept
                evicted.addAll(dropped)
            }
            writeList(list)
            evicted.forEach { File(it).delete() }
            sweepOrphans(context, list)
        }
        return AddResult(added, firstError)
    }

    /**
     * 清掉 `bg/` 下不在列表里的残留：拷到一半被杀留下的 `.tmp`、崩溃时来不及登记的孤儿文件。
     *
     * 只删 [ORPHAN_AGE_MS] 之前的——今次刚拷出来还没来得及写列表的文件不能动。
     */
    private fun sweepOrphans(context: Context, keep: List<String>) {
        val cutoff = System.currentTimeMillis() - ORPHAN_AGE_MS
        listDir(context).listFiles()?.forEach { file ->
            if (file.absolutePath in keep) return@forEach
            if (file.lastModified() < cutoff) file.delete()
        }
    }

    /** 删掉其中一张（文件 + 列表项）。 */
    fun remove(context: Context, path: String) {
        File(path).delete()
        // 直接读原始列表再写：走 [paths] 会先静默剔一遍死路径、再带版本写一遍，同样的内容写两次
        val stored = parseList(SharedPreferencesUtil.getString(KEY_LIST, ""))
        writeList(stored.filter { it != path })
    }

    /** 丢弃解码好的位图引用（不 recycle：窗口背景可能还拿着它画）。 */
    fun invalidateCache() {
        cachedKey = null
        cachedBitmap = null
        cachedTopColorKey = null
        cachedTopColor = null
        sessionListRaw = null
    }

    /**
     * 估算当前背景图顶部区域的实际合成颜色（已叠加 [scrimColor]），供圆屏顶栏选白字或深字。
     * 只复用已解码的 [cachedBitmap]，稀疏采样并按 [cachedKey] 缓存，避免 UI 线程重复解码或逐帧取样。
     * 没有可用背景图或尚未解码时返回 null。
     */
    fun topAverageColor(light: Boolean): Int? {
        val path = currentPath()
        if (path.isEmpty()) return null
        val file = File(path)
        if (!file.isFile || file.length() <= 0L) return null
        val key = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
        val rawAvg = if (cachedTopColorKey == key && cachedTopColor != null) {
            cachedTopColor!!
        } else {
            val bitmap = cachedBitmap
            if (bitmap == null || cachedKey != key || bitmap.isRecycled) return null
            val sampled = sampleTopAverageRgb(bitmap) ?: return null
            cachedTopColorKey = key
            cachedTopColor = sampled
            sampled
        }
        return com.RobinNotBad.BiliClient.util.view.RoundChoiceListMath.compositeArgb(
            rawAvg,
            scrimColor(currentScrimPercent(), light)
        )
    }

    /** 在位图顶部中央区域（避开圆盘四角）做 12×6 稀疏采样计算平均 RGB。 */
    private fun sampleTopAverageRgb(bitmap: Bitmap): Int? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val cols = 12
        val rows = 6
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var count = 0
        for (ry in 0 until rows) {
            val fy = 0.02f + (0.24f * (ry + 0.5f) / rows)
            val y = (h * fy).toInt().coerceIn(0, h - 1)
            for (rx in 0 until cols) {
                val fx = 0.15f + (0.70f * (rx + 0.5f) / cols)
                val x = (w * fx).toInt().coerceIn(0, w - 1)
                val pixel = bitmap.getPixel(x, y)
                sumR += Color.red(pixel)
                sumG += Color.green(pixel)
                sumB += Color.blue(pixel)
                count++
            }
        }
        if (count == 0) return null
        return Color.rgb(
            (sumR / count).toInt(),
            (sumG / count).toInt(),
            (sumB / count).toInt()
        )
    }

    /**
     * 给窗口背景用的 Drawable；没有可用背景图时返回 null（调用方走原来的纯色/光晕分支）。
     *
     * @param light 当前是亮色还是暗色，决定蒙版方向。
     * @param backgroundColor 主题背景色：`适应` 档位下图片没铺满的部分用它填。
     */
    fun drawable(light: Boolean, backgroundColor: Int): Drawable? {
        val path = currentPath()
        if (path.isEmpty()) return null
        val file = File(path)
        if (!file.isFile || file.length() <= 0L) return null
        val bitmap = loadBitmap(file) ?: return null
        return BackgroundDrawable(
            bitmap = bitmap,
            scrim = scrimColor(currentScrimPercent(), light),
            contain = currentFit() == FIT_CONTAIN,
            backgroundColor = backgroundColor
        )
    }

    private fun loadBitmap(file: File): Bitmap? {
        val key = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
        val cached = cachedBitmap
        if (cached != null && cachedKey == key && !cached.isRecycled) return cached

        return try {
            val sizeOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, sizeOptions)
            if (sizeOptions.outWidth <= 0 || sizeOptions.outHeight <= 0) return null

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(sizeOptions.outWidth, sizeOptions.outHeight, DECODE_MAX_DIM)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOptions) ?: return null
            cachedBitmap = bitmap
            cachedKey = key
            bitmap
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * 安装前的尺寸/大小校验；返回 null 表示通过，否则是拒绝原因。
     *
     * 纯函数（不碰 Android），原因文案走 [UiText] 原文回退。
     */
    fun rejectReason(sizeBytes: Long, width: Int, height: Int): String? {
        if (sizeBytes <= 0L) return UiText.of("文件为空")
        if (sizeBytes > MAX_BYTES) {
            return UiText.fmt("图片不能超过 %1\$dMB", MAX_BYTES / 1024 / 1024)
        }
        if (width <= 0 || height <= 0) return UiText.of("无法识别该图片")
        if (width > MAX_DIMENSION || height > MAX_DIMENSION) {
            return UiText.fmt("图片太大了（单边最多 %1\$d 像素）", MAX_DIMENSION)
        }
        return null
    }

    /**
     * `inSampleSize` 只能取 2 的幂：让解码后最长边尽量接近但不超过 [maxDim]。
     *
     * 例：4000×3000、maxDim=1024 → 4（解出 1000×750）；1024×768 → 1（原样）。
     */
    fun computeInSampleSize(srcWidth: Int, srcHeight: Int, maxDim: Int): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || maxDim <= 0) return 1
        val longest = maxOf(srcWidth, srcHeight)
        var sample = 1
        while (longest / sample > maxDim && sample < 512) {
            sample *= 2
        }
        return sample
    }

    /**
     * 「覆盖」缩放的落点：等比放大到铺满 [viewWidth]×[viewHeight]，多余部分居中裁掉。
     * 返回相对 view 左上角的 `[left, top, width, height]`。
     */
    fun coverRect(bitmapWidth: Int, bitmapHeight: Int, viewWidth: Int, viewHeight: Int): FloatArray {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) {
            return floatArrayOf(0f, 0f, 0f, 0f)
        }
        val scale = maxOf(viewWidth.toFloat() / bitmapWidth, viewHeight.toFloat() / bitmapHeight)
        return centeredRect(bitmapWidth, bitmapHeight, viewWidth, viewHeight, scale)
    }

    /**
     * 「适应」缩放的落点：等比缩到**完整可见**，四周留白由窗口背景色补。
     * 返回相对 view 左上角的 `[left, top, width, height]`。
     */
    fun containRect(bitmapWidth: Int, bitmapHeight: Int, viewWidth: Int, viewHeight: Int): FloatArray {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) {
            return floatArrayOf(0f, 0f, 0f, 0f)
        }
        val scale = minOf(viewWidth.toFloat() / bitmapWidth, viewHeight.toFloat() / bitmapHeight)
        return centeredRect(bitmapWidth, bitmapHeight, viewWidth, viewHeight, scale)
    }

    /** 按适配方式取落点（内部入口，避免调用方各写一遍 if）。 */
    fun fitRect(
        bitmapWidth: Int,
        bitmapHeight: Int,
        viewWidth: Int,
        viewHeight: Int,
        fit: String
    ): FloatArray = if (normalizeFit(fit) == FIT_CONTAIN) {
        containRect(bitmapWidth, bitmapHeight, viewWidth, viewHeight)
    } else {
        coverRect(bitmapWidth, bitmapHeight, viewWidth, viewHeight)
    }

    private fun centeredRect(
        bitmapWidth: Int,
        bitmapHeight: Int,
        viewWidth: Int,
        viewHeight: Int,
        scale: Float
    ): FloatArray {
        val drawWidth = bitmapWidth * scale
        val drawHeight = bitmapHeight * scale
        return floatArrayOf(
            (viewWidth - drawWidth) / 2f,
            (viewHeight - drawHeight) / 2f,
            drawWidth,
            drawHeight
        )
    }

    /** 适配方式归一化：只认 [FIT_CONTAIN]，其余（含空/脏数据）一律回 [FIT_COVER]。 */
    fun normalizeFit(raw: String?): String = if (raw == FIT_CONTAIN) FIT_CONTAIN else FIT_COVER

    /** 遮罩字符串 → 档位百分比：非法值回落 [DEFAULT_SCRIM]，并夹到 0..100。 */
    fun coerceScrimPercent(raw: String?): Int {
        val parsed = raw?.trim()?.toIntOrNull() ?: DEFAULT_SCRIM
        return parsed.coerceIn(0, 100)
    }

    /** 遮罩不透明度：百分比 → 0..255。 */
    fun scrimAlpha(percent: Int): Int = percent.coerceIn(0, 100) * 255 / 100

    /** 半透明蒙版色：暗色压暗、亮色提亮，透明度由档位决定。 */
    fun scrimColor(percent: Int, light: Boolean): Int {
        val rgb = if (light) 0xFFFFFF else 0x000000
        return (scrimAlpha(percent) shl 24) or rgb
    }

    /** 缓存玻璃底图时只保留像素版本和绘制参数，避免跨窗口引用 Drawable 及其回调。 */
    internal data class TextureKey(val generation: Int, val scrim: Int, val contain: Boolean, val background: Int)

    internal fun textureKey(drawable: Drawable?): TextureKey? = (drawable as? BackgroundDrawable)?.textureKey

    /**
     * 背景 Drawable：bitmap 按适配方式铺在 bounds 上，再盖一层 [scrim] 让前景文字可读。
     *
     * 不参与 padding / 触摸：窗口背景本身不接收触摸事件，内容容器在
     * [ColorScheme.applyWindowTheme] 里被设成透明，所以正文列表的点击不受影响。
     */
    private class BackgroundDrawable(
        private val bitmap: Bitmap,
        private val scrim: Int,
        private val contain: Boolean,
        private val backgroundColor: Int
    ) : Drawable() {

        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val dst = RectF()
        val textureKey get() = TextureKey(bitmap.generationId, scrim, contain, backgroundColor)

        override fun draw(canvas: Canvas) {
            if (bitmap.isRecycled) return
            val viewBounds = bounds
            if (viewBounds.width() <= 0 || viewBounds.height() <= 0) return

            // 适应档位下图片不满屏，先铺主题底色，避免露出一条上下/左右的旧窗口背景。
            if (contain) canvas.drawColor(backgroundColor)

            val rect = BackgroundImage.fitRect(
                bitmap.width, bitmap.height,
                viewBounds.width(), viewBounds.height(),
                if (contain) BackgroundImage.FIT_CONTAIN else BackgroundImage.FIT_COVER
            )
            dst.set(
                viewBounds.left + rect[0],
                viewBounds.top + rect[1],
                viewBounds.left + rect[0] + rect[2],
                viewBounds.top + rect[1] + rect[3]
            )
            canvas.drawBitmap(bitmap, null, dst, paint)

            if (Color.alpha(scrim) > 0) canvas.drawColor(scrim)
        }

        @Deprecated("Drawable#setAlpha 对窗口背景无意义，这里保持不透明绘制")
        override fun setAlpha(alpha: Int) = Unit

        @Deprecated("Drawable#setColorFilter 对窗口背景无意义")
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("窗口背景总是半透明合成")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
