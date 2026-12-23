package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** 外部缓存目录的组织格式（按目录内容自动识别，不依赖应用包名白名单）。 */
enum class ExternalCacheFormat {
    /** 本应用及同系分叉标准目录（`<标题>/video.mp4` 或 `<标题>/<分P>/video.mp4`）。 */
    STANDARD,

    /** Orbit 缓存目录（`Video/<BV号>/<标题>_[P<n>_<cid>_]<qn>.mp4` + 配套 `.cover.webp` / `.danmaku.xml`）。 */
    ORBIT,

    /** 腕上哔哩缓存目录（`download/<aid>/<cid>/info.json` + `video.mp4` + `cover.png` + `danmaku.xml`）。 */
    WRIST_BILIBILI,
}

/**
 * 外部缓存目录的元数据、标题、封面与多 P 解析器（纯 Kotlin，无 Android 依赖，可全量 JVM 单测）。
 *
 * 统一服务于：
 * - 缓存页外部只读扫描与「继续播放」重建（[LocalCacheScanner]）；
 * - 缓存页「迁移到本应用」格式转换（[CacheMigrator]）；
 * - 数据迁移导入流程。
 */
object ExternalCacheMetadataParser {

    /** 腕上哔哩每集目录里的元数据文件名。 */
    const val WRIST_INFO_FILE = "info.json"

    /** 常见 B 站视频清晰度 qn 集合，用来区分 Orbit 文件名末尾的 `_<qn>` 与标题本身自带的数字。 */
    private val KNOWN_QN = hashSetOf(
        6, 16, 32, 64, 74, 80, 100, 112, 116, 120, 125, 126, 127
    )

    /** 通用封面文件名候选（按优先级排列，匹配时忽略大小写）。 */
    private val STANDARD_COVER_NAMES = listOf(
        DownloadPathSpec.FILE_COVER,
        "cover.webp",
        "cover.jpg",
        "cover.jpeg",
        ".cover.jpg",
        ".cover.png",
        ".cover.webp"
    )

    /** Orbit 配套封面后缀（按优先级排列，前缀为完整视频文件名，如 `xxx.mp4.cover.webp`）。 */
    private val ORBIT_COVER_SUFFIXES = listOf(
        ".cover.webp",
        ".cover.png",
        ".cover.jpg",
        ".cover.jpeg"
    )

    /** 本应用自己的媒体/临时文件名，Orbit 识别阶段一律排除。 */
    private val RESERVED_MP4_NAMES = hashSetOf(
        DownloadPathSpec.FILE_VIDEO,
        DownloadPathSpec.FILE_VIDEO_TMP,
        CacheMediaPolicy.FILE_VIDEO_MERGED_TEMP
    )

    /** Orbit 多 P 文件名：`<标题>_P<序号>_<cid>_<qn>`（已去掉 `.mp4`）。 */
    private val ORBIT_MULTI_PATTERN = Regex("^(.+)_P(\\d+)_(\\d+)_(\\d+)$")

    /** Orbit 单 P 文件名：`<标题>_<qn>`（已去掉 `.mp4`）。 */
    private val ORBIT_SINGLE_PATTERN = Regex("^(.+)_(\\d+)$")

    /** 腕上哔哩标题里的分 P 前缀，例如 `P1 某某`、`P14-某某`、`p2：某某`、`第3集 某某`。 */
    private val PAGE_PREFIX_P = Regex("^[Pp](\\d+)(?:[\\s\\-_:：.、|]+|$)")
    private val PAGE_PREFIX_CN = Regex("^第(\\d+)[集话期Pp](?:[\\s\\-_:：.、|]+|$)")

    /** 弹幕 XML 头部的 `<chatid>` 标签（等同于分 P 的 cid）。 */
    private val CHAT_ID_PATTERN = Regex("<chatid>\\s*(\\d+)\\s*</chatid>", RegexOption.IGNORE_CASE)

    /** 只读弹幕文件头部这一小段提 `<chatid>`，避免把几 MB 弹幕整份读进内存。 */
    private const val DANMAKU_HEADER_READ_BYTES = 4096

    /** 公共标题前缀的最小有效长度，避免把 `【`、`第`、`202` 这类碎片误当合集标题。 */
    private const val MIN_COMMON_TITLE_PREFIX_LEN = 4

    /** 单条 Orbit MP4 文件名解析结果。 */
    data class OrbitFileInfo(
        val rawTitle: String,
        val pageNumber: Int,
        val cid: Long,
        val qn: Int,
        val hasPageMarker: Boolean,
        val hasQualityMarker: Boolean
    )

    /** 腕上哔哩 `info.json` 解析结果。 */
    data class WristInfo(
        val aid: Long,
        val cid: Long,
        val title: String,
        val isDownloading: Boolean,
        val coverUrl: String
    )

    /** 解析出的单个可播放分 P（单 P 条目仅含 1 项）。 */
    data class ParsedPage(
        val pageName: String,
        val mediaFile: File,
        val coverFile: File?,
        val danmakuFile: File?,
        val aid: Long,
        val cid: Long,
        val qn: Int,
        val pageNumber: Int
    )

    /** 解析出的完整第三方缓存条目（Orbit 或腕上哔哩）。 */
    data class ParsedCacheEntry(
        val format: ExternalCacheFormat,
        val sourceDir: File,
        val title: String,
        val coverFile: File?,
        val aid: Long,
        val cid: Long,
        val pages: List<ParsedPage>
    )

    /** 纯函数输入：供 Orbit 排序与标题归一使用（也可被私有侧 root 通道直接复用）。 */
    data class OrbitPageInput(
        val fileName: String,
        val info: OrbitFileInfo,
        val lastModified: Long = 0L
    )

    /** 纯函数输出：Orbit 归一后的分 P 元信息。 */
    data class OrbitPageResolved(
        val fileName: String,
        val pageName: String,
        val cid: Long,
        val qn: Int,
        val pageNumber: Int
    )

    /** 纯函数输入：供腕上哔哩多 P 排序与标题归一使用（也可被私有侧 root 通道直接复用）。 */
    data class WristPageInput(
        val cidDirName: String,
        val aid: Long,
        val cid: Long,
        val rawTitle: String
    )

    /** 纯函数输出：腕上哔哩归一后的分 P 元信息。 */
    data class WristPageResolved(
        val cidDirName: String,
        val pageName: String,
        val aid: Long,
        val cid: Long,
        val pageNumber: Int
    )

    /** 在目录下按优先级查找本地封面（忽略文件名大小写）。 */
    @JvmStatic
    fun findCoverFile(dir: File, dirNames: Collection<String>): File? {
        if (dirNames.isEmpty()) return null
        val byLower = HashMap<String, String>(dirNames.size * 2)
        for (name in dirNames) {
            val lower = name.lowercase(Locale.ROOT)
            if (!byLower.containsKey(lower)) byLower[lower] = name
        }
        for (candidate in STANDARD_COVER_NAMES) {
            val matched = byLower[candidate] ?: continue
            val file = File(dir, matched)
            if (file.isFile) return file
        }
        return null
    }

    /** 查找 Orbit 视频文件对应的本地封面（优先 `<视频名>.cover.*`，其次目录级封面）。 */
    @JvmStatic
    fun findOrbitCoverFile(dir: File, videoFileName: String, dirNames: Collection<String>): File? {
        if (dirNames.isEmpty()) return null
        val byLower = HashMap<String, String>(dirNames.size * 2)
        for (name in dirNames) {
            val lower = name.lowercase(Locale.ROOT)
            if (!byLower.containsKey(lower)) byLower[lower] = name
        }
        val baseLower = videoFileName.lowercase(Locale.ROOT)
        for (suffix in ORBIT_COVER_SUFFIXES) {
            val matched = byLower[baseLower + suffix] ?: continue
            val file = File(dir, matched)
            if (file.isFile) return file
        }
        return findCoverFile(dir, dirNames)
    }

    /** 查找 Orbit 视频文件对应的弹幕文件（优先 `<视频名>.danmaku.xml`，其次 `danmaku.xml`）。 */
    @JvmStatic
    fun findOrbitDanmakuFile(dir: File, videoFileName: String, dirNames: Collection<String>): File? {
        if (dirNames.isEmpty()) return null
        val byLower = HashMap<String, String>(dirNames.size * 2)
        for (name in dirNames) {
            val lower = name.lowercase(Locale.ROOT)
            if (!byLower.containsKey(lower)) byLower[lower] = name
        }
        val companion = byLower[(videoFileName + ".danmaku.xml").lowercase(Locale.ROOT)]
        if (companion != null) {
            val file = File(dir, companion)
            if (file.isFile) return file
        }
        val generic = byLower[DownloadPathSpec.FILE_DANMAKU]
        if (generic != null) {
            val file = File(dir, generic)
            if (file.isFile) return file
        }
        return null
    }

    /** 解析单个 Orbit `.mp4` 文件名；非 `.mp4` 或保留文件名返回 null。 */
    @JvmStatic
    fun parseOrbitFileName(fileName: String): OrbitFileInfo? {
        if (fileName.startsWith(".")) return null
        val lower = fileName.lowercase(Locale.ROOT)
        if (!lower.endsWith(".mp4")) return null
        if (lower in RESERVED_MP4_NAMES) return null

        val stem = fileName.substring(0, fileName.length - 4).trim()
        if (stem.isEmpty()) return null

        val multi = ORBIT_MULTI_PATTERN.matchEntire(stem)
        if (multi != null) {
            val title = multi.groupValues[1].trim()
            val pageNum = multi.groupValues[2].toIntOrNull() ?: 0
            val cid = multi.groupValues[3].toLongOrNull() ?: 0L
            val qn = multi.groupValues[4].toIntOrNull() ?: 0
            if (title.isNotEmpty() && pageNum > 0 && cid > 0L && isPlausibleQn(qn)) {
                return OrbitFileInfo(
                    rawTitle = title,
                    pageNumber = pageNum,
                    cid = cid,
                    qn = qn,
                    hasPageMarker = true,
                    hasQualityMarker = true
                )
            }
        }

        val single = ORBIT_SINGLE_PATTERN.matchEntire(stem)
        if (single != null) {
            val title = single.groupValues[1].trim()
            val qn = single.groupValues[2].toIntOrNull() ?: 0
            if (title.isNotEmpty() && qn in KNOWN_QN) {
                return OrbitFileInfo(
                    rawTitle = title,
                    pageNumber = 0,
                    cid = 0L,
                    qn = qn,
                    hasPageMarker = false,
                    hasQualityMarker = true
                )
            }
        }

        return OrbitFileInfo(
            rawTitle = stem,
            pageNumber = 0,
            cid = 0L,
            qn = 0,
            hasPageMarker = false,
            hasQualityMarker = false
        )
    }

    private fun isPlausibleQn(qn: Int): Boolean = qn in KNOWN_QN || qn in 1..200

    /** 解析腕上哔哩 `info.json` 文本；不是有效腕上哔哩结构时返回 null。 */
    @JvmStatic
    fun parseWristInfoJson(raw: String?): WristInfo? {
        if (raw.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(raw)
            val aid = optPositiveLong(obj, "video_aid")
            val cid = optPositiveLong(obj, "video_cid")
            val title = obj.optString("video_title", "").takeIf { it != "null" }.orEmpty().trim()
            val hasMarker = obj.has("video_aid") || obj.has("video_cid") || obj.has("video_title")
            if (!hasMarker || (aid <= 0L && cid <= 0L && title.isEmpty())) return null
            val downloading = when (val rawFlag = obj.opt("is_video_downloading")) {
                is Boolean -> rawFlag
                is Number -> rawFlag.toInt() == 1
                is String -> rawFlag == "1" || rawFlag.equals("true", ignoreCase = true)
                else -> false
            }
            val coverUrl = obj.optString("video_cover", "").takeIf { it != "null" }.orEmpty().trim()
            WristInfo(
                aid = aid,
                cid = cid,
                title = title,
                isDownloading = downloading,
                coverUrl = coverUrl
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun optPositiveLong(obj: JSONObject, key: String): Long {
        if (!obj.has(key) || obj.isNull(key)) return 0L
        return when (val v = obj.opt(key)) {
            is Number -> v.toLong().coerceAtLeast(0L)
            is String -> v.trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            else -> 0L
        }
    }

    /** 从弹幕 XML 文件头部提取 `<chatid>`（即 cid）；不存在或读取失败返回 0。 */
    @JvmStatic
    fun extractDanmakuChatId(file: File?): Long {
        if (file == null || !file.isFile) return 0L
        return try {
            val buf = ByteArray(DANMAKU_HEADER_READ_BYTES)
            val read = file.inputStream().use { it.read(buf) }
            if (read <= 0) 0L else extractDanmakuChatIdFromText(String(buf, 0, read, Charsets.UTF_8))
        } catch (_: Exception) {
            0L
        }
    }

    /** 从弹幕 XML 文本前缀提取 `<chatid>`。 */
    @JvmStatic
    fun extractDanmakuChatIdFromText(headerText: String?): Long {
        if (headerText.isNullOrEmpty()) return 0L
        val match = CHAT_ID_PATTERN.find(headerText) ?: return 0L
        return match.groupValues[1].toLongOrNull()?.takeIf { it > 0L } ?: 0L
    }

    /** 从标题开头提取分 P 序号与去掉前缀后的主体标题。 */
    internal fun splitPagePrefix(title: String): Pair<Int, String> {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return 0 to ""
        PAGE_PREFIX_P.find(trimmed)?.let { m ->
            val num = m.groupValues[1].toIntOrNull() ?: 0
            val rest = trimmed.substring(m.range.last + 1).trim()
            if (num > 0) return num to rest
        }
        PAGE_PREFIX_CN.find(trimmed)?.let { m ->
            val num = m.groupValues[1].toIntOrNull() ?: 0
            val rest = trimmed.substring(m.range.last + 1).trim()
            if (num > 0) return num to rest
        }
        return 0 to trimmed
    }

    /** 合并与排序腕上哔哩的各分 P，提取合集主标题与去重后的每页展示名。 */
    @JvmStatic
    fun resolveWristCollection(
        aidDirName: String,
        inputs: List<WristPageInput>
    ): Pair<String, List<WristPageResolved>> {
        if (inputs.isEmpty()) return aidDirName to emptyList()

        data class Keyed(val input: WristPageInput, val pageNum: Int, val strippedTitle: String)

        val keyed = inputs.map { input ->
            val (num, stripped) = splitPagePrefix(input.rawTitle)
            Keyed(input, num, stripped)
        }.sortedWith(
            compareBy<Keyed>(
                { if (it.pageNum > 0) 0 else 1 },
                { it.pageNum },
                { it.input.cid.takeIf { c -> c > 0L } ?: Long.MAX_VALUE },
                { it.input.cidDirName }
            )
        )

        if (keyed.size == 1) {
            val only = keyed[0]
            val title = only.input.rawTitle.trim().ifEmpty { aidDirName }
            return title to listOf(
                WristPageResolved(
                    cidDirName = only.input.cidDirName,
                    pageName = title,
                    aid = only.input.aid,
                    cid = only.input.cid,
                    pageNumber = only.pageNum
                )
            )
        }

        val strippedList = keyed.map { it.strippedTitle }.filter { it.isNotEmpty() }
        val commonTitle = extractCommonTitle(strippedList)
            ?: keyed.firstNotNullOfOrNull { it.strippedTitle.takeIf(String::isNotEmpty) }
            ?: keyed.firstNotNullOfOrNull { it.input.rawTitle.trim().takeIf(String::isNotEmpty) }
            ?: aidDirName

        val usedNames = HashSet<String>(keyed.size * 2)
        val resolved = ArrayList<WristPageResolved>(keyed.size)
        for ((index, item) in keyed.withIndex()) {
            val baseName = item.input.rawTitle.trim().ifEmpty {
                if (item.pageNum > 0) "P${item.pageNum}" else "P${index + 1}"
            }
            val uniqueName = ensureUniquePageName(baseName, item.input.cidDirName, usedNames)
            resolved.add(
                WristPageResolved(
                    cidDirName = item.input.cidDirName,
                    pageName = uniqueName,
                    aid = item.input.aid,
                    cid = item.input.cid,
                    pageNumber = item.pageNum
                )
            )
        }
        return commonTitle to resolved
    }

    /** 合并、去重与排序 Orbit 目录下的 `.mp4` 列表，提取主标题与每页展示名。 */
    @JvmStatic
    fun resolveOrbitCollection(
        bvDirName: String,
        inputs: List<OrbitPageInput>
    ): Pair<String, List<OrbitPageResolved>> {
        if (inputs.isEmpty()) return bvDirName to emptyList()

        val hasAnyPageMarker = inputs.any { it.info.hasPageMarker }
        val deduped: List<OrbitPageInput> = if (hasAnyPageMarker) {
            // 同一个 (pageNumber, cid) 若存在多清晰度副本，保留清晰度更高/更新的那份
            val grouped = LinkedHashMap<String, OrbitPageInput>()
            for (item in inputs) {
                val key = if (item.info.hasPageMarker) {
                    "P${item.info.pageNumber}_${item.info.cid}"
                } else {
                    "F_${item.fileName}"
                }
                val prev = grouped[key]
                if (prev == null || isBetterVariant(item, prev)) {
                    grouped[key] = item
                }
            }
            grouped.values.sortedWith(
                compareBy<OrbitPageInput>(
                    { if (it.info.pageNumber > 0) 0 else 1 },
                    { it.info.pageNumber },
                    { it.info.cid.takeIf { c -> c > 0L } ?: Long.MAX_VALUE },
                    { it.fileName }
                )
            )
        } else {
            // 不带分 P 标记：同名不同清晰度视为同一单 P 的多个清晰度副本，选最优一份
            val byTitle = LinkedHashMap<String, OrbitPageInput>()
            for (item in inputs) {
                val key = item.info.rawTitle.ifBlank { item.fileName }
                val prev = byTitle[key]
                if (prev == null || isBetterVariant(item, prev)) {
                    byTitle[key] = item
                }
            }
            byTitle.values.sortedBy { it.fileName }
        }

        if (deduped.size == 1) {
            val only = deduped[0]
            val title = only.info.rawTitle.ifBlank { bvDirName }
            val pageName = if (only.info.pageNumber > 0) "P${only.info.pageNumber}" else title
            return title to listOf(
                OrbitPageResolved(
                    fileName = only.fileName,
                    pageName = pageName,
                    cid = only.info.cid,
                    qn = only.info.qn,
                    pageNumber = only.info.pageNumber
                )
            )
        }

        val rawTitles = deduped.map { it.info.rawTitle }.filter { it.isNotEmpty() }
        val allSameTitle = rawTitles.size == deduped.size && rawTitles.distinct().size == 1
        val commonTitle = if (allSameTitle) {
            rawTitles[0]
        } else {
            extractCommonTitle(rawTitles)
                ?: rawTitles.firstOrNull()
                ?: bvDirName
        }

        val usedNames = HashSet<String>(deduped.size * 2)
        val resolved = ArrayList<OrbitPageResolved>(deduped.size)
        for ((index, item) in deduped.withIndex()) {
            val pLabel = if (item.info.pageNumber > 0) "P${item.info.pageNumber}" else "P${index + 1}"
            val baseName = when {
                allSameTitle -> pLabel
                item.info.rawTitle.startsWith(commonTitle) -> {
                    val tail = trimTitleEdges(item.info.rawTitle.substring(commonTitle.length))
                    if (tail.isNotEmpty()) "$pLabel $tail" else pLabel
                }
                item.info.rawTitle.isNotEmpty() && item.info.pageNumber > 0 -> "$pLabel ${item.info.rawTitle}"
                item.info.rawTitle.isNotEmpty() -> item.info.rawTitle
                else -> pLabel
            }
            val fallbackId = item.info.cid.takeIf { it > 0L }?.toString() ?: (index + 1).toString()
            val uniqueName = ensureUniquePageName(baseName, fallbackId, usedNames)
            resolved.add(
                OrbitPageResolved(
                    fileName = item.fileName,
                    pageName = uniqueName,
                    cid = item.info.cid,
                    qn = item.info.qn,
                    pageNumber = item.info.pageNumber
                )
            )
        }
        return commonTitle to resolved
    }

    private fun isBetterVariant(candidate: OrbitPageInput, current: OrbitPageInput): Boolean {
        if (candidate.info.qn != current.info.qn) return candidate.info.qn > current.info.qn
        return candidate.lastModified > current.lastModified
    }

    private fun ensureUniquePageName(base: String, suffixHint: String, used: MutableSet<String>): String {
        if (used.add(base)) return base
        val withHint = "$base ($suffixHint)"
        if (used.add(withHint)) return withHint
        for (i in 2..999) {
            val candidate = "$base ($i)"
            if (used.add(candidate)) return candidate
        }
        return "$base (${used.size + 1})"
    }

    /** 公共前缀截断时常残留在末尾的半截序号引导词（例如「单词合集-第1课」「教程 EP01」的公共前缀「-第」「EP0」）。 */
    private val TRAILING_ORDINAL_STUB = Regex(
        "(?:[\\s\\-_|/:：·—–]+(?:第|EP|Part|Vol|Ch|P)\\.?\\d*|[\\s\\-_|/:：·—–]*[（(\\[【]\\d*|第\\d*)$",
        RegexOption.IGNORE_CASE
    )

    /** 提取多条分 P 标题的合理公共前缀；若退化成无意义短前缀则返回 null。 */
    internal fun extractCommonTitle(titles: List<String>): String? {
        if (titles.isEmpty()) return null
        val trimmed = titles.map { it.trim() }.filter { it.isNotEmpty() }
        if (trimmed.isEmpty()) return null
        if (trimmed.size == 1) return trimmed[0]
        if (trimmed.all { it == trimmed[0] }) return trimmed[0]

        var prefix = trimmed[0]
        for (i in 1 until trimmed.size) {
            val other = trimmed[i]
            val maxLen = minOf(prefix.length, other.length)
            var matched = 0
            while (matched < maxLen && prefix[matched] == other[matched]) matched++
            prefix = prefix.substring(0, matched)
            if (prefix.isEmpty()) return null
        }
        // 清理末尾半截序号引导词与多余分隔符，避免得到「单词合集-第」或「教程 (」
        var cleaned = trimTitleEdges(prefix)
        while (true) {
            val next = trimTitleEdges(TRAILING_ORDINAL_STUB.replace(cleaned, ""))
            if (next == cleaned) break
            cleaned = next
        }
        if (cleaned.length < MIN_COMMON_TITLE_PREFIX_LEN) return null
        if (cleaned.all { it.isDigit() }) return null
        return cleaned
    }

    private fun trimTitleEdges(raw: String): String =
        raw.trim().trim('_', '-', '|', ':', '：', '/', '\\', '·', '—', '–', '.', ' ').trim()

    /**
     * 尝试把 [videoDir] 识别为 Orbit 或腕上哔哩缓存目录；不是这两种格式时返回 null（交回标准扫描）。
     *
     * @param preListedNames 已列好的目录文件名列表（可选，避免扫描器重复 `list()`）
     */
    @JvmStatic
    fun parseThirdPartyDir(videoDir: File, preListedNames: List<String>? = null): ParsedCacheEntry? {
        val dirNames = preListedNames ?: videoDir.list()?.toList() ?: return null
        if (dirNames.isEmpty()) return null
        val nameSet = dirNames.toHashSet()

        // 情形 1：直接指向腕上哔哩的单个 <cid> 目录（例如「继续播放」从媒体文件父目录还原）
        if (DownloadPathSpec.FILE_VIDEO in nameSet &&
            WRIST_INFO_FILE in nameSet &&
            ".video_meta.json" !in nameSet
        ) {
            val info = readWristInfo(File(videoDir, WRIST_INFO_FILE))
            if (info != null) {
                val videoFile = File(videoDir, DownloadPathSpec.FILE_VIDEO)
                val coverFile = findCoverFile(videoDir, dirNames)
                val danmakuFile = if (DownloadPathSpec.FILE_DANMAKU in nameSet) {
                    File(videoDir, DownloadPathSpec.FILE_DANMAKU).takeIf { it.isFile }
                } else null
                val aid = info.aid.takeIf { it > 0L }
                    ?: videoDir.parentFile?.name?.toLongOrNull()?.takeIf { it > 0L }
                    ?: 0L
                val cid = info.cid.takeIf { it > 0L }
                    ?: videoDir.name.toLongOrNull()?.takeIf { it > 0L }
                    ?: extractDanmakuChatId(danmakuFile)
                val title = info.title.ifBlank { videoDir.name }
                val (pageNum, _) = splitPagePrefix(title)
                val page = ParsedPage(
                    pageName = title,
                    mediaFile = videoFile,
                    coverFile = coverFile,
                    danmakuFile = danmakuFile,
                    aid = aid,
                    cid = cid,
                    qn = 0,
                    pageNumber = pageNum
                )
                return ParsedCacheEntry(
                    format = ExternalCacheFormat.WRIST_BILIBILI,
                    sourceDir = videoDir,
                    title = title,
                    coverFile = coverFile,
                    aid = aid,
                    cid = cid,
                    pages = listOf(page)
                )
            }
        }

        // 标准单 P 目录（直接有 video.mp4 / audio.m4a / video_merged_temp.mp4）交回标准扫描
        if (CacheMediaPolicy.pickMediaName(dirNames) != null) return null

        // 情形 2：Orbit 目录（Video/<BV号>/<标题>_[P<n>_<cid>_]<qn>.mp4）
        tryParseOrbitDir(videoDir, dirNames)?.let { return it }

        // 情形 3：腕上哔哩目录（download/<aid>/<cid>/info.json + video.mp4）
        tryParseWristAidDir(videoDir, dirNames)?.let { return it }

        return null
    }

    /** 快速判定目录属于哪种格式（给迁移确认弹窗与格式转换分发用）。 */
    @JvmStatic
    fun detectFormat(videoDir: File): ExternalCacheFormat =
        parseThirdPartyDir(videoDir)?.format ?: ExternalCacheFormat.STANDARD

    private fun tryParseOrbitDir(videoDir: File, dirNames: List<String>): ParsedCacheEntry? {
        val bvAid = BvidCodec.bv2av(videoDir.name)
        val candidates = ArrayList<OrbitPageInput>()
        var hasOrbitSignal = bvAid > 0L
        for (name in dirNames) {
            val info = parseOrbitFileName(name) ?: continue
            val file = File(videoDir, name)
            if (!file.isFile) continue
            if (info.hasPageMarker || info.hasQualityMarker) hasOrbitSignal = true
            if (!hasOrbitSignal) {
                val hasCompanion = findOrbitDanmakuFile(videoDir, name, dirNames) != null ||
                    findOrbitCoverFile(videoDir, name, dirNames) != null
                if (hasCompanion) hasOrbitSignal = true
            }
            candidates.add(OrbitPageInput(name, info, file.lastModified()))
        }
        // 没有明确的 Orbit 信号（非 BV 目录、无 _<qn>、无配套封面/弹幕）时绝不误扫普通杂项 MP4 目录
        if (candidates.isEmpty() || !hasOrbitSignal) return null

        val (title, resolvedPages) = resolveOrbitCollection(videoDir.name, candidates)
        val pages = ArrayList<ParsedPage>(resolvedPages.size)
        for (resolved in resolvedPages) {
            val mediaFile = File(videoDir, resolved.fileName)
            val coverFile = findOrbitCoverFile(videoDir, resolved.fileName, dirNames)
            val danmakuFile = findOrbitDanmakuFile(videoDir, resolved.fileName, dirNames)
            val cid = resolved.cid.takeIf { it > 0L } ?: extractDanmakuChatId(danmakuFile)
            pages.add(
                ParsedPage(
                    pageName = resolved.pageName,
                    mediaFile = mediaFile,
                    coverFile = coverFile,
                    danmakuFile = danmakuFile,
                    aid = bvAid,
                    cid = cid,
                    qn = resolved.qn,
                    pageNumber = resolved.pageNumber
                )
            )
        }
        if (pages.isEmpty()) return null
        val entryCover = pages.firstNotNullOfOrNull { it.coverFile } ?: findCoverFile(videoDir, dirNames)
        val entryCid = if (pages.size == 1) pages[0].cid else 0L
        return ParsedCacheEntry(
            format = ExternalCacheFormat.ORBIT,
            sourceDir = videoDir,
            title = title,
            coverFile = entryCover,
            aid = bvAid,
            cid = entryCid,
            pages = pages
        )
    }

    private fun tryParseWristAidDir(aidDir: File, dirNames: List<String>): ParsedCacheEntry? {
        data class ScannedCid(
            val input: WristPageInput,
            val mediaFile: File,
            val coverFile: File?,
            val danmakuFile: File?
        )

        val dirAidFallback = aidDir.name.toLongOrNull()?.takeIf { it > 0L } ?: 0L
        val scannedByCidDir = HashMap<String, ScannedCid>()
        val inputs = ArrayList<WristPageInput>()

        for (name in dirNames) {
            if (name.startsWith(".")) continue
            val child = File(aidDir, name)
            if (!child.isDirectory) continue
            val childNames = child.list()?.toList() ?: continue
            if (WRIST_INFO_FILE !in childNames) continue
            // 仅识别已完成改名的 video.mp4，跳过仍处于下载中的 video.mp4.temp
            if (DownloadPathSpec.FILE_VIDEO !in childNames) continue
            val videoFile = File(child, DownloadPathSpec.FILE_VIDEO)
            if (!videoFile.isFile) continue

            val info = readWristInfo(File(child, WRIST_INFO_FILE)) ?: continue
            val coverFile = findCoverFile(child, childNames)
            val danmakuFile = if (DownloadPathSpec.FILE_DANMAKU in childNames) {
                File(child, DownloadPathSpec.FILE_DANMAKU).takeIf { it.isFile }
            } else null

            val aid = info.aid.takeIf { it > 0L } ?: dirAidFallback
            val cid = info.cid.takeIf { it > 0L }
                ?: name.toLongOrNull()?.takeIf { it > 0L }
                ?: extractDanmakuChatId(danmakuFile)

            val input = WristPageInput(
                cidDirName = name,
                aid = aid,
                cid = cid,
                rawTitle = info.title
            )
            inputs.add(input)
            scannedByCidDir[name] = ScannedCid(input, videoFile, coverFile, danmakuFile)
        }

        if (inputs.isEmpty()) return null

        val (title, resolvedPages) = resolveWristCollection(aidDir.name, inputs)
        val pages = ArrayList<ParsedPage>(resolvedPages.size)
        for (resolved in resolvedPages) {
            val scanned = scannedByCidDir[resolved.cidDirName] ?: continue
            pages.add(
                ParsedPage(
                    pageName = resolved.pageName,
                    mediaFile = scanned.mediaFile,
                    coverFile = scanned.coverFile,
                    danmakuFile = scanned.danmakuFile,
                    aid = resolved.aid,
                    cid = resolved.cid,
                    qn = 0,
                    pageNumber = resolved.pageNumber
                )
            )
        }
        if (pages.isEmpty()) return null

        val entryCover = findCoverFile(aidDir, dirNames) ?: pages.firstNotNullOfOrNull { it.coverFile }
        val entryAid = pages.firstOrNull { it.aid > 0L }?.aid ?: dirAidFallback
        val entryCid = if (pages.size == 1) pages[0].cid else 0L
        return ParsedCacheEntry(
            format = ExternalCacheFormat.WRIST_BILIBILI,
            sourceDir = aidDir,
            title = title,
            coverFile = entryCover,
            aid = entryAid,
            cid = entryCid,
            pages = pages
        )
    }

    private fun readWristInfo(file: File): WristInfo? {
        if (!file.isFile) return null
        return try {
            parseWristInfoJson(file.readText())
        } catch (_: Exception) {
            null
        }
    }
}
