package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale

/**
 * P6 `.rebtheme` 包内静态资产（字体 / 背景图 / 图标）安全解包与进程级缓存管理器（API 19 兼容）。
 *
 * 设计红线：
 * - 仅在导入安装期一次性解包到 `<filesDir>/rebili_themes/assets/<safeThemeId>/`，运行时禁止读 ZIP；
 * - 仅允许白名单目录与魔数合法的静态文件（TTF/OTF/TTC 字体、PNG/JPEG/WebP 图片），杜绝可执行文件与伪装文件；
 * - 路径经过规范化 + `canonicalFile` 沙箱边界双重校验，彻底拦截路径穿越；
 * - 图片采用 `inJustDecodeBounds` 采样解码（默认最长边 ≤ 1024px），防止手表低内存 OOM。
 */
object ThemeAssetManager {

    enum class AssetCategory(val prefix: String) {
        FONT("assets/fonts/"),
        BACKGROUND("assets/backgrounds/"),
        ICON("assets/icons/"),
        LAYOUT("layouts/")
    }

    private const val MAX_FONT_BYTES = 8 * 1024 * 1024
    private const val MAX_BG_BYTES = 4 * 1024 * 1024
    private const val MAX_ICON_BYTES = 512 * 1024
    private const val MAX_BITMAP_CACHE = 8

    private val lock = Any()
    private val fontCache = HashMap<String, Typeface?>()
    private val svgCache = HashMap<String, MiniSvgParser.SvgModel?>()
    private val layoutCache = HashMap<String, LayoutDocument?>()
    private val bitmapCache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean =
            size > MAX_BITMAP_CACHE
    }

    data class ExtractReport(
        val extractedPaths: List<String>,
        val skippedPaths: List<String>
    )

    private fun safeId(themeId: String): String =
        themeId.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    fun themeAssetRoot(baseDir: File, themeId: String): File =
        File(File(baseDir, "assets"), safeId(themeId))

    /**
     * 安装期从 `.rebtheme` ZIP 字节流安全提取白名单静态资产。
     * 提取前先清空该主题旧目录，保证升级后不残留过期文件。
     */
    fun extractAssetsFromZip(baseDir: File, themeId: String, zipBytes: ByteArray): ExtractReport {
        val (entries, errors) = ThemeValidator.readSecureZip(ByteArrayInputStream(zipBytes))
        if (errors.isNotEmpty()) {
            return ExtractReport(emptyList(), errors)
        }
        val root = themeAssetRoot(baseDir, themeId)
        deleteRecursively(root)
        invalidateThemeCache(themeId)

        val extracted = ArrayList<String>()
        val skipped = ArrayList<String>()
        val canonicalRoot = root.canonicalFile

        for ((rawName, bytes) in entries) {
            val normalized = rawName.replace('\\', '/').trimStart('/')
            val category = AssetCategory.values().firstOrNull { normalized.startsWith(it.prefix) } ?: continue
            if (!isAllowedAsset(category, normalized, bytes)) {
                skipped.add(normalized)
                continue
            }
            val target = File(root, normalized)
            val canonicalTarget = target.canonicalFile
            val rootPrefix = canonicalRoot.path + File.separator
            if (!canonicalTarget.path.startsWith(rootPrefix)) {
                skipped.add(normalized)
                continue
            }
            target.parentFile?.mkdirs()
            target.writeBytes(bytes)
            extracted.add(normalized)
        }
        return ExtractReport(extracted.sorted(), skipped.sorted())
    }

    /** 卸载主题时清理沙箱内解包资产与进程缓存。 */
    fun deleteThemeAssets(baseDir: File, themeId: String) {
        invalidateThemeCache(themeId)
        deleteRecursively(themeAssetRoot(baseDir, themeId))
    }

    /** 列出指定主题在某分类下已安全解包的相对资产路径（例如 `assets/fonts/mono.ttf`）。 */
    fun listAssets(baseDir: File, themeId: String, category: AssetCategory): List<String> {
        val root = themeAssetRoot(baseDir, themeId)
        val sub = File(root, category.prefix)
        if (!sub.isDirectory) return emptyList()
        val out = ArrayList<String>()
        collectRelativeFiles(root, sub, out)
        return out.sorted()
    }

    /**
     * 收集主题沙箱内全部合法静态资产，供导出时原样写回 `layouts/` 与 `assets/` 条目。
     * 只读取通过白名单校验的文件，符号链接越界或已损坏的文件会被忽略。
     */
    fun collectThemeFiles(baseDir: File, themeId: String): Map<String, ByteArray> {
        val root = themeAssetRoot(baseDir, themeId)
        if (!root.isDirectory) return emptyMap()
        val canonicalRoot = root.canonicalFile
        val rootPrefix = canonicalRoot.path + File.separator
        val out = LinkedHashMap<String, ByteArray>()
        for (file in root.walkTopDown()) {
            if (!file.isFile) continue
            val canonicalFile = file.canonicalFile
            if (!canonicalFile.path.startsWith(rootPrefix)) continue
            val relPath = canonicalFile.path.substring(rootPrefix.length).replace(File.separatorChar, '/')
            val category = AssetCategory.values().firstOrNull { relPath.startsWith(it.prefix) } ?: continue
            val bytes = try {
                canonicalFile.readBytes()
            } catch (e: Exception) {
                continue
            }
            if (isAllowedAsset(category, relPath, bytes)) out[relPath] = bytes
        }
        return out
    }

    /** 安全定位沙箱内文件；任何越界路径或不存在文件一律返回 null。 */
    fun resolveAssetFile(baseDir: File, themeId: String, relativePath: String): File? {
        val clean = relativePath
        if (clean.isEmpty() || clean != clean.trim() || clean.contains("..") || '\\' in clean ||
            clean.split('/').any { it.isEmpty() || it == "." }) return null
        if (AssetCategory.values().none { clean.startsWith(it.prefix) }) return null
        val root = themeAssetRoot(baseDir, themeId)
        val target = File(root, clean)
        val canonicalRoot = root.canonicalFile
        val canonicalTarget = target.canonicalFile
        if (!canonicalTarget.path.startsWith(canonicalRoot.path + File.separator)) return null
        return if (canonicalTarget.isFile) canonicalTarget else null
    }

    /** 加载主题包内字体并进程级缓存（文件不存在或解析失败安全返回 null）。 */
    fun loadFont(filesDir: File, themeId: String, relativePath: String): Typeface? {
        val clean = relativePath.trim()
        if (clean.isEmpty()) return null
        val cacheKey = "$themeId|$clean"
        synchronized(lock) {
            if (fontCache.containsKey(cacheKey)) return fontCache[cacheKey]
        }
        val baseDir = File(filesDir, "rebili_themes")
        val file = resolveAssetFile(baseDir, themeId, clean)
        val tf = if (file != null) {
            try {
                Typeface.createFromFile(file)
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        synchronized(lock) {
            fontCache[cacheKey] = tf
        }
        return tf
    }

    /** 加载主题包内背景图（最长边采样至 `maxEdgePx`，铺满窗口，有界缓存，不阻塞重复解码）。 */
    fun loadBackgroundDrawable(
        resources: Resources,
        filesDir: File,
        themeId: String,
        relativePath: String,
        maxEdgePx: Int = 1024
    ): Drawable? = loadSampledDrawable(resources, filesDir, themeId, relativePath, maxEdgePx)?.also { d ->
        if (d is BitmapDrawable) d.gravity = android.view.Gravity.FILL
    }

    /** 加载主题包内图标（自动识别 `.svg` 矢量与 `.png`/`.webp` 位图，带进程级缓存）。 */
    fun loadIconDrawable(
        resources: Resources,
        filesDir: File,
        themeId: String,
        relativePath: String,
        primaryColor: Int = 0xFFFF6699.toInt(),
        secondaryColor: Int = 0xFF66CCFF.toInt(),
        textPrimaryColor: Int = 0xFFFFFFFF.toInt(),
        overrideTint: Int? = null,
        alpha: Float = 1f,
        maxEdgePx: Int = 128
    ): Drawable? {
        val clean = relativePath.trim()
        if (clean.isEmpty()) return null
        if (clean.lowercase(Locale.US).endsWith(".svg")) {
            val model = loadSvgModel(filesDir, themeId, clean) ?: return null
            val intrinsicPx = (24 * resources.displayMetrics.density).toInt().coerceAtLeast(24)
            return MiniSvgDrawable(
                model = model,
                primaryColor = primaryColor,
                secondaryColor = secondaryColor,
                textPrimaryColor = textPrimaryColor,
                overrideTint = overrideTint,
                baseAlpha = alpha,
                intrinsicPx = intrinsicPx
            )
        }
        val d = loadSampledDrawable(resources, filesDir, themeId, clean, maxEdgePx) ?: return null
        if (alpha < 1f) d.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        return d
    }

    /** 加载并缓存解析后的 `.svg` 不可变矢量模型。 */
    fun loadSvgModel(filesDir: File, themeId: String, relativePath: String): MiniSvgParser.SvgModel? {
        val clean = relativePath.trim()
        if (clean.isEmpty()) return null
        val cacheKey = "$themeId|$clean"
        synchronized(lock) {
            if (svgCache.containsKey(cacheKey)) return svgCache[cacheKey]
        }
        val baseDir = File(filesDir, "rebili_themes")
        val file = resolveAssetFile(baseDir, themeId, clean)
        val model = if (file != null) {
            try {
                MiniSvgParser.parse(file.readText(Charsets.UTF_8))
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        synchronized(lock) {
            svgCache[cacheKey] = model
        }
        return model
    }

    /** 加载并缓存已解析的 Layout DSL v2 不可变文档（禁止在列表滚动中重复读磁盘与解析 JSON）。 */
    fun loadLayout(filesDir: File, themeId: String, relativePath: String): LayoutDocument? {
        val clean = relativePath.trim()
        if (clean.isEmpty()) return null
        val cacheKey = "$themeId|$clean"
        synchronized(lock) {
            if (layoutCache.containsKey(cacheKey)) return layoutCache[cacheKey]
        }
        val baseDir = File(filesDir, "rebili_themes")
        val file = resolveAssetFile(baseDir, themeId, clean)
        val doc = if (file != null) {
            try {
                ThemeLayoutParser.parse(file.readText(Charsets.UTF_8)).document
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        synchronized(lock) {
            layoutCache[cacheKey] = doc
        }
        return doc
    }

    private fun loadSampledDrawable(
        resources: Resources,
        filesDir: File,
        themeId: String,
        relativePath: String,
        maxEdgePx: Int
    ): Drawable? {
        val clean = relativePath.trim()
        if (clean.isEmpty()) return null
        val cacheKey = "$themeId|$clean|$maxEdgePx"
        synchronized(lock) {
            bitmapCache[cacheKey]?.let { bmp ->
                if (!bmp.isRecycled) return BitmapDrawable(resources, bmp)
            }
        }
        val baseDir = File(filesDir, "rebili_themes")
        val file = resolveAssetFile(baseDir, themeId, clean) ?: return null
        val bmp = decodeSampledBitmap(file, maxEdgePx) ?: return null
        synchronized(lock) {
            bitmapCache[cacheKey] = bmp
        }
        return BitmapDrawable(resources, bmp)
    }

    private fun decodeSampledBitmap(file: File, maxEdgePx: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            val longest = maxOf(w, h)
            while (longest / sample > maxEdgePx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Throwable) {
            null
        }
    }

    fun invalidateThemeCache(themeId: String) {
        val prefix = "$themeId|"
        synchronized(lock) {
            fontCache.keys.filter { it.startsWith(prefix) }.forEach { fontCache.remove(it) }
            svgCache.keys.filter { it.startsWith(prefix) }.forEach { svgCache.remove(it) }
            layoutCache.keys.filter { it.startsWith(prefix) }.forEach { layoutCache.remove(it) }
            bitmapCache.keys.filter { it.startsWith(prefix) }.forEach { bitmapCache.remove(it) }
        }
    }

    fun clearAllCaches() {
        synchronized(lock) {
            fontCache.clear()
            svgCache.clear()
            layoutCache.clear()
            bitmapCache.clear()
        }
    }

    /** 校验资产扩展名、体积上限与文件头魔数。 */
    internal fun isAllowedAsset(category: AssetCategory, path: String, bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val lower = path.lowercase(Locale.US)
        return when (category) {
            AssetCategory.FONT -> {
                if (bytes.size > MAX_FONT_BYTES) return false
                if (!lower.endsWith(".ttf") && !lower.endsWith(".otf") && !lower.endsWith(".ttc")) return false
                hasValidFontMagic(bytes)
            }
            AssetCategory.BACKGROUND -> {
                if (bytes.size > MAX_BG_BYTES) return false
                if (!lower.endsWith(".png") && !lower.endsWith(".jpg") &&
                    !lower.endsWith(".jpeg") && !lower.endsWith(".webp")
                ) return false
                hasValidImageMagic(bytes)
            }
            AssetCategory.ICON -> {
                if (lower.endsWith(".svg")) {
                    if (bytes.size > MiniSvgParser.MAX_SVG_BYTES) return false
                    MiniSvgParser.isSafeSvgText(bytes.toString(Charsets.UTF_8))
                } else {
                    if (bytes.size > MAX_ICON_BYTES) return false
                    if (!lower.endsWith(".png") && !lower.endsWith(".webp")) return false
                    hasValidImageMagic(bytes)
                }
            }
            AssetCategory.LAYOUT -> {
                if (bytes.size > ThemeLayoutParser.MAX_LAYOUT_BYTES) return false
                if (!lower.endsWith(".json")) return false
                ThemeLayoutParser.parse(bytes.toString(Charsets.UTF_8)).isValid
            }
        }
    }

    private fun hasValidFontMagic(b: ByteArray): Boolean {
        if (b.size < 4) return false
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        val b2 = b[2].toInt() and 0xFF
        val b3 = b[3].toInt() and 0xFF
        // TrueType 00 01 00 00
        if (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) return true
        val tag = String(b, 0, 4, Charsets.US_ASCII)
        return tag == "OTTO" || tag == "true" || tag == "ttcf"
    }

    private fun hasValidImageMagic(b: ByteArray): Boolean {
        if (b.size < 4) return false
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        val b2 = b[2].toInt() and 0xFF
        val b3 = b[3].toInt() and 0xFF
        // PNG: 89 50 4E 47
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return true
        // JPEG: FF D8 FF
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return true
        // WebP: RIFF....WEBP
        if (b.size >= 12 &&
            String(b, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(b, 8, 4, Charsets.US_ASCII) == "WEBP"
        ) return true
        return false
    }

    private fun collectRelativeFiles(root: File, current: File, out: MutableList<String>) {
        val children = current.listFiles() ?: return
        val rootPath = root.canonicalPath + File.separator
        for (child in children) {
            if (child.isDirectory) {
                collectRelativeFiles(root, child, out)
            } else if (child.isFile) {
                val cp = child.canonicalPath
                if (cp.startsWith(rootPath)) {
                    out.add(cp.removePrefix(rootPath).replace('\\', '/'))
                }
            }
        }
    }

    private fun deleteRecursively(file: File) {
        if (!file.exists()) return
        if (file.isDirectory) {
            file.listFiles()?.forEach { deleteRecursively(it) }
        }
        file.delete()
    }
}
