package com.RobinNotBad.BiliClient.util

import java.io.File
import java.util.Locale

/**
 * 文件管理器的纯逻辑：类型判定、选择模式过滤、排序、体积文案。
 *
 * 这里不碰任何 Android API（没有 Context、不查权限、不弹窗），所以能在 JVM 单测里直接跑，
 * 见 app/src/test/java/com/RobinNotBad/BiliClient/util/FileBrowserPolicyTest.kt。
 * 目录枚举、权限申请、播放跳转都在 activity/file/FileBrowserActivity 里。
 */
object FileBrowserPolicy {

    /** 文件大类。目录单独一类：列表里恒排最前，点击行为也不同。 */
    enum class Kind { DIRECTORY, FONT, VIDEO, AUDIO, IMAGE, THEME_PACKAGE, OTHER }

    /** 选择模式收哪几类文件。浏览模式恒用 ANY。 */
    enum class Filter { FONT, MEDIA, THEME_PACKAGE, ANY }

    private val FONT_EXT = setOf("ttf", "otf", "ttc")
    private val VIDEO_EXT = setOf(
        "mp4", "mkv", "flv", "avi", "mov", "webm", "ts", "m4v", "3gp", "wmv", "mpeg", "mpg", "rmvb"
    )
    private val AUDIO_EXT = setOf(
        "mp3", "m4a", "aac", "flac", "wav", "ogg", "oga", "opus", "wma", "ape", "mka", "amr"
    )
    private val IMAGE_EXT = setOf(
        "jpg", "jpeg", "png", "webp", "bmp", "gif", "heic", "heif", "avif"
    )

    /** 取小写扩展名；没有扩展名（或以点开头且无后续）时返回空串。 */
    fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return ""
        return name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    /** 按扩展名判类型，不看文件系统。 */
    fun kindByExtension(name: String): Kind {
        return when (extensionOf(name)) {
            in FONT_EXT -> Kind.FONT
            in VIDEO_EXT -> Kind.VIDEO
            in AUDIO_EXT -> Kind.AUDIO
            in IMAGE_EXT -> Kind.IMAGE
            "rebtheme" -> Kind.THEME_PACKAGE
            else -> Kind.OTHER
        }
    }

    /**
     * 判一个真实条目的类型。会做一次目录 stat，所以调用方在后台线程上用它；
     * 目录判定优先于扩展名：「某个.mp4」这样的目录仍然是目录。
     */
    fun kindOf(file: File): Kind = if (file.isDirectory) Kind.DIRECTORY else kindByExtension(file.name)

    /** 这个类型在当前过滤条件下要不要显示。目录由调用方单独放行（要能一路点进去）。 */
    fun matches(kind: Kind, filter: Filter): Boolean {
        return when (filter) {
            Filter.ANY -> true
            Filter.FONT -> kind == Kind.FONT
            Filter.THEME_PACKAGE -> kind == Kind.THEME_PACKAGE
            Filter.MEDIA -> kind == Kind.VIDEO || kind == Kind.AUDIO || kind == Kind.IMAGE
        }
    }

    /**
     * 解析「起始目录」：只有存在且是绝对路径的目录才认，否则返回 null 让调用方自己兜底。
     * 相对路径一律不认——设置里那两处路径历史上允许手写，写成 "Download" 这种就该回默认位置。
     */
    fun existingDir(path: String?): File? {
        if (path.isNullOrBlank()) return null
        val file = File(path.trim())
        if (!file.isAbsolute) return null
        return if (file.isDirectory) file else null
    }

    /** 隐藏条目：以点开头的文件与目录（.7934039a、.BD_SAPI_CACHE 那一类）。 */
    fun isHidden(file: File): Boolean = file.name.startsWith(".")

    /**
     * 列表顺序：目录在前，其余同类按自然序排列，于是 第2集 排在 第10集 前面，
     * 而不是按字符序把 10 排到 2 前面。
     */
    fun sortFiles(files: List<File>): List<File> = files.sortedWith(Comparator { a, b ->
        val aDir = a.isDirectory
        val bDir = b.isDirectory
        when {
            aDir && !bDir -> -1
            !aDir && bDir -> 1
            else -> naturalCompare(a.name, b.name)
        }
    })

    /**
     * 自然序比较：数字段按数值比（"10" 大于 "9"），其余按小写字符比，忽略大小写差异。
     * 只处理 ASCII 数字段；中文按 code point 比较，够用。
     */
    fun naturalCompare(left: String, right: String): Int {
        var i = 0
        var j = 0
        while (i < left.length && j < right.length) {
            val lc = left[i]
            val rc = right[j]
            if (lc.isDigit() && rc.isDigit()) {
                var iEnd = i
                while (iEnd < left.length && left[iEnd].isDigit()) iEnd++
                var jEnd = j
                while (jEnd < right.length && right[jEnd].isDigit()) jEnd++
                val lDigits = left.substring(i, iEnd).trimStart('0')
                val rDigits = right.substring(j, jEnd).trimStart('0')
                val digitsDiff = if (lDigits.length != rDigits.length) {
                    lDigits.length - rDigits.length
                } else {
                    lDigits.compareTo(rDigits)
                }
                if (digitsDiff != 0) return digitsDiff
                i = iEnd
                j = jEnd
            } else {
                val charDiff = lc.lowercaseChar().compareTo(rc.lowercaseChar())
                if (charDiff != 0) return charDiff
                i++
                j++
            }
        }
        return (left.length - i) - (right.length - j)
    }

    /**
     * 体积文案：B / KB / MB / GB 一档一档往上，保留一位小数并去掉多余的 .0。
     * 负值（取不到长度）返回空串，由调用方决定不显示。
     */
    fun formatSize(bytes: Long): String {
        if (bytes < 0) return ""
        if (bytes < 1024L) return bytes.toString() + " B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return oneDecimal(kb) + " KB"
        val mb = kb / 1024.0
        if (mb < 1024.0) return oneDecimal(mb) + " MB"
        return oneDecimal(mb / 1024.0) + " GB"
    }

    private fun oneDecimal(value: Double): String {
        val rounded = Math.round(value * 10.0) / 10.0
        return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
    }
}
