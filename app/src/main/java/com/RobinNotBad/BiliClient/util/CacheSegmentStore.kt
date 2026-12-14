package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.ViewPoint
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 单个缓存视频 / 分 P 的本地片段标记存储（`segments.json`）。
 *
 * 存两样东西：
 * - **B 站官方分段**（[ViewPoint] 列表，即 `view_points`）；
 * - **一路可选附加标注**（[CachedSegments.extPayload]，纯字符串载荷）：公开侧不认识它的格式，
 *   由 [OptionalFeatures] 背后的实现编码 / 解码，见 [OptionalFeatures.SegmentPayload]。
 *
 * 两者都按**原始数据**落盘，不按下载当时的跳过设置提前裁剪，这样用户后来改设置，
 * 离线播放时能实时跟随生效。
 *
 * 纯 Kotlin + `org.json` + `File`，无 Android 依赖，可直接跑 JVM 单测。
 */
object CacheSegmentStore {

    const val SCHEMA_VERSION = 1

    private const val TMP_SUFFIX = ".tmp"

    /**
     * 一份已落盘的本地片段标记快照。
     *
     * @param aid 所属稿件 aid（可能为 0）
     * @param cid 所属分 P / 分集 cid
     * @param bvid 所属稿件 bvid（普通投稿非空，番剧可为空）
     * @param isPgc 是否为番剧/影视（用于决定 `viewPoints` 是否允许片头片尾自动跳过，
     *   避免 UGC 章节误触发反馈 #99）
     * @param updatedAt 最近一次写入时间戳（毫秒）
     * @param extFetched 是否已成功拉取过附加标注（区分「确实没有」与「拉取失败」）
     * @param extPayload 附加标注的原始载荷（格式由可选功能自己定义；null = 还没有）
     * @param viewPointsFetched 是否已成功拉取过 B 站官方 `view_points`
     * @param viewPoints B 站官方分段 / 片头片尾列表
     */
    data class CachedSegments(
        val aid: Long = 0L,
        val cid: Long = 0L,
        val bvid: String = "",
        val isPgc: Boolean = false,
        val updatedAt: Long = 0L,
        val extFetched: Boolean = false,
        val extPayload: String? = null,
        val viewPointsFetched: Boolean = false,
        val viewPoints: List<ViewPoint> = emptyList(),
    )

    /** 取目录内的 `segments.json` 文件对象。 */
    @JvmStatic
    fun fileIn(mediaDir: File): File = File(mediaDir, DownloadPathSpec.FILE_SEGMENTS)

    /**
     * 读取目录里的本地片段标记；文件不存在、为空或损坏返回 null。
     *
     * 损坏文件绝不抛异常影响播放，只当成「没有本地标记」。
     */
    @JvmStatic
    fun read(mediaDir: File?): CachedSegments? {
        if (mediaDir == null) return null
        val file = fileIn(mediaDir)
        if (!file.isFile || !file.canRead()) return null
        return try {
            val content = file.readText(Charsets.UTF_8)
            if (content.isBlank()) null else fromJsonString(content)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 原子写入 `segments.json`：先写同目录 `.tmp` 再改名替换，避免中断留下半截损坏 JSON。
     *
     * @return 是否写入成功
     */
    @JvmStatic
    @Synchronized
    fun write(mediaDir: File, data: CachedSegments): Boolean {
        if (!mediaDir.exists() && !mediaDir.mkdirs()) return false
        val target = fileIn(mediaDir)
        val tmp = File(mediaDir, DownloadPathSpec.FILE_SEGMENTS + TMP_SUFFIX)
        return try {
            tmp.writeText(toJsonString(data), Charsets.UTF_8)
            if (target.exists() && !tmp.renameTo(target)) {
                // 部分文件系统不支持覆盖 rename，先删旧再改名
                target.delete()
                if (!tmp.renameTo(target)) {
                    target.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                    tmp.delete()
                }
            } else if (!target.exists() && !tmp.renameTo(target)) {
                target.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
            true
        } catch (_: Exception) {
            try {
                if (tmp.exists()) tmp.delete()
            } catch (_: Exception) {
            }
            false
        }
    }

    /**
     * 将一次刷新结果与旧快照合并：
     * - 本次成功拉到附加标注（null 以外的载荷）→ 覆盖 `extPayload` 并置 `extFetched = true`；
     * - 本次拉取失败（null）→ 保留旧快照里已有的数据；
     * - `viewPoints` 同理。
     *
     * 这样在弱网下刷新时，不会因为其中一个数据源超时就把另一个原本好好的本地数据冲空。
     */
    @JvmStatic
    fun merge(
        existing: CachedSegments?,
        aid: Long,
        cid: Long,
        bvid: String,
        isPgc: Boolean,
        newExtPayload: String?,
        newViewPoints: List<ViewPoint>?,
        nowMs: Long = System.currentTimeMillis(),
    ): CachedSegments {
        val resolvedAid = if (aid > 0L) aid else (existing?.aid ?: 0L)
        val resolvedCid = if (cid > 0L) cid else (existing?.cid ?: 0L)
        val resolvedBvid = bvid.ifEmpty { existing?.bvid.orEmpty() }

        val extFetched: Boolean
        val extPayload: String?
        if (newExtPayload != null) {
            extFetched = true
            extPayload = newExtPayload
        } else {
            extFetched = existing?.extFetched ?: false
            extPayload = existing?.extPayload
        }

        val viewPointsFetched: Boolean
        val viewPoints: List<ViewPoint>
        if (newViewPoints != null) {
            viewPointsFetched = true
            viewPoints = newViewPoints
        } else {
            viewPointsFetched = existing?.viewPointsFetched ?: false
            viewPoints = existing?.viewPoints ?: emptyList()
        }

        return CachedSegments(
            aid = resolvedAid,
            cid = resolvedCid,
            bvid = resolvedBvid,
            isPgc = isPgc,
            updatedAt = nowMs,
            extFetched = extFetched,
            extPayload = extPayload,
            viewPointsFetched = viewPointsFetched,
            viewPoints = viewPoints,
        )
    }

    /** 序列化为 JSON 字符串（纯函数，便于单测）。 */
    @JvmStatic
    fun toJsonString(data: CachedSegments): String {
        val root = JSONObject()
        root.put("version", SCHEMA_VERSION)
        root.put("aid", data.aid)
        root.put("cid", data.cid)
        root.put("bvid", data.bvid)
        root.put("isPgc", data.isPgc)
        root.put("updatedAt", data.updatedAt)
        root.put("extFetched", data.extFetched)
        root.put("viewPointsFetched", data.viewPointsFetched)
        data.extPayload?.let { root.put("ext", it) }

        val vpArr = JSONArray()
        for (vp in data.viewPoints) {
            val obj = JSONObject()
            obj.put("content", vp.content ?: "")
            obj.put("from", vp.from)
            obj.put("to", vp.to)
            obj.put("type", vp.type)
            if (!vp.imgUrl.isNullOrEmpty()) obj.put("imgUrl", vp.imgUrl)
            if (!vp.logoUrl.isNullOrEmpty()) obj.put("logoUrl", vp.logoUrl)
            vpArr.put(obj)
        }
        root.put("viewPoints", vpArr)

        return root.toString()
    }

    /** 从 JSON 字符串解析；格式非法返回 null（纯函数，便于单测）。 */
    @JvmStatic
    fun fromJsonString(raw: String): CachedSegments? {
        return try {
            val root = JSONObject(raw)
            val ext = root.optString("ext", "").takeIf { it.isNotEmpty() }

            val vpList = ArrayList<ViewPoint>()
            val vpArr = root.optJSONArray("viewPoints")
            if (vpArr != null) {
                for (i in 0 until vpArr.length()) {
                    val obj = vpArr.optJSONObject(i) ?: continue
                    vpList.add(
                        ViewPoint(
                            obj.optString("content", ""),
                            obj.optInt("from", 0),
                            obj.optInt("to", 0),
                            obj.optInt("type", 0),
                            obj.optString("imgUrl", ""),
                            obj.optString("logoUrl", ""),
                        )
                    )
                }
            }

            CachedSegments(
                aid = root.optLong("aid", 0L),
                cid = root.optLong("cid", 0L),
                bvid = root.optString("bvid", "").takeIf { it != "null" }.orEmpty(),
                isPgc = root.optBoolean("isPgc", false),
                updatedAt = root.optLong("updatedAt", 0L),
                extFetched = root.optBoolean("extFetched", ext != null),
                extPayload = ext,
                viewPointsFetched = root.optBoolean("viewPointsFetched", vpList.isNotEmpty()),
                viewPoints = vpList,
            )
        } catch (_: Exception) {
            null
        }
    }
}
