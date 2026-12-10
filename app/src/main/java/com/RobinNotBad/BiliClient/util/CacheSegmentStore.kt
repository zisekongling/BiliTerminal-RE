package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.SponsorBlockApi
import com.RobinNotBad.BiliClient.model.ViewPoint
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 单个缓存视频 / 分 P 的本地片段标记存储（`segments.json`）。
 *
 * 存的是**原始标注数据**（SponsorBlock 原始 [SponsorBlockApi.RawSegment] 列表 + B 站官方分段
 * [ViewPoint] 列表），不按下载当时的用户跳过设置提前裁剪。这样用户后续任意修改跳过档位、
 * 进度条色块开关、类别勾选、精彩时刻开关或「不准」忽略集，离线播放时都能实时跟随最新设置生效。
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
     * @param cid 所属分 P / 分集 cid（用于按 cid 过滤与本地「不准」持久化忽略）
     * @param bvid 所属稿件 bvid（普通投稿非空，番剧可为空）
     * @param isPgc 是否为番剧/影视（用于决定 `viewPoints` 是否允许片头片尾自动跳过，
     *   避免 UGC 章节误触发反馈 #99）
     * @param updatedAt 最近一次写入时间戳（毫秒）
     * @param sponsorFetched 是否已成功拉取过 SponsorBlock（区分「确实无标注」与「拉取失败」）
     * @param sponsorSegments 原始 SponsorBlock 片段表
     * @param viewPointsFetched 是否已成功拉取过 B 站官方 `view_points`
     * @param viewPoints B 站官方分段 / 片头片尾列表
     */
    data class CachedSegments(
        val aid: Long = 0L,
        val cid: Long = 0L,
        val bvid: String = "",
        val isPgc: Boolean = false,
        val updatedAt: Long = 0L,
        val sponsorFetched: Boolean = false,
        val sponsorSegments: List<SponsorBlockApi.RawSegment> = emptyList(),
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
     * - 本次成功拉到 SponsorBlock → 覆盖 `sponsorSegments` 并置 `sponsorFetched = true`；
     * - 本次拉取 SponsorBlock 失败（null）→ 保留旧快照里已有的 SponsorBlock 数据；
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
        newSponsorSegments: List<SponsorBlockApi.RawSegment>?,
        newViewPoints: List<ViewPoint>?,
        nowMs: Long = System.currentTimeMillis(),
    ): CachedSegments {
        val resolvedAid = if (aid > 0L) aid else (existing?.aid ?: 0L)
        val resolvedCid = if (cid > 0L) cid else (existing?.cid ?: 0L)
        val resolvedBvid = bvid.ifEmpty { existing?.bvid.orEmpty() }

        val sponsorFetched: Boolean
        val sponsorSegments: List<SponsorBlockApi.RawSegment>
        if (newSponsorSegments != null) {
            sponsorFetched = true
            sponsorSegments = newSponsorSegments
        } else {
            sponsorFetched = existing?.sponsorFetched ?: false
            sponsorSegments = existing?.sponsorSegments ?: emptyList()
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
            sponsorFetched = sponsorFetched,
            sponsorSegments = sponsorSegments,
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
        root.put("sponsorFetched", data.sponsorFetched)
        root.put("viewPointsFetched", data.viewPointsFetched)

        val sponsorArr = JSONArray()
        for (seg in data.sponsorSegments) {
            val obj = JSONObject()
            obj.put("cid", seg.cid)
            obj.put("category", seg.category)
            obj.put("actionType", seg.actionType)
            obj.put("from", seg.fromSec)
            obj.put("to", seg.toSec)
            obj.put("videoDuration", seg.videoDuration)
            obj.put("votes", seg.votes)
            if (seg.uuid.isNotEmpty()) obj.put("uuid", seg.uuid)
            if (seg.locked) obj.put("locked", true)
            if (seg.hidden) obj.put("hidden", true)
            sponsorArr.put(obj)
        }
        root.put("sponsor", sponsorArr)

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
            val sponsorList = ArrayList<SponsorBlockApi.RawSegment>()
            val sponsorArr = root.optJSONArray("sponsor")
            if (sponsorArr != null) {
                for (i in 0 until sponsorArr.length()) {
                    val obj = sponsorArr.optJSONObject(i) ?: continue
                    val from = obj.optDouble("from", Double.NaN)
                    val to = obj.optDouble("to", Double.NaN)
                    if (from.isNaN() || to.isNaN()) continue
                    val category = obj.optString("category", "")
                    if (category.isEmpty()) continue
                    sponsorList.add(
                        SponsorBlockApi.RawSegment(
                            cid = obj.optLong("cid", 0L),
                            category = category,
                            actionType = obj.optString("actionType", "skip"),
                            fromSec = from,
                            toSec = to,
                            videoDuration = obj.optDouble("videoDuration", 0.0),
                            votes = obj.optInt("votes", 0),
                            uuid = obj.optString("uuid", "").takeIf { it != "null" }.orEmpty(),
                            locked = obj.optBoolean("locked", false),
                            hidden = obj.optBoolean("hidden", false),
                        )
                    )
                }
            }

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
                sponsorFetched = root.optBoolean("sponsorFetched", sponsorList.isNotEmpty()),
                sponsorSegments = sponsorList,
                viewPointsFetched = root.optBoolean("viewPointsFetched", vpList.isNotEmpty()),
                viewPoints = vpList,
            )
        } catch (_: Exception) {
            null
        }
    }
}
