package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.ViewPoint
import java.io.File

/**
 * 缓存片段标记的拉取与落盘入口（`DownloadService` 下载附件与缓存页「更新片段标记」共用）。
 *
 * 口径：
 * 1. 两套数据源并存：
 *    - **B 站官方分段 `view_points`**（普通投稿章节 + 番剧片头片尾）：只要 `aid > 0 && cid > 0` 就拉；
 *    - **可选附加标注**：由 [OptionalFeatures] 背后的实现提供（见 [OptionalFeatures.fetchSegmentPayload]），
 *      仅普通投稿（`!isPgc`）拉，用 [BvidCodec.av2bv] 直接从 `aid` 换出 BVID，零额外详情请求；
 *      没装那份可选功能时它返回 null，这里就当「这一路不存在」；
 * 2. 两套数据源互不连坐：任意一方失败只记日志、保留旧缓存中该方已有数据，另一方照常写入；
 * 3. **永不向外抛异常**：片段标记是增强附件，任何网络/解析/IO 故障都不得阻断视频下载主流程。
 */
object CacheSegmentFetcher {

    private const val TAG = "CacheSegmentFetcher"

    /** 单目录拉取结果，供缓存页「更新片段标记」展示统计与成功/失败提示。 */
    data class FetchResult(
        val extOk: Boolean,
        val viewPointsOk: Boolean,
        val written: Boolean,
        val extCount: Int,
        val viewPointCount: Int,
    ) {
        /** 至少有一个数据源成功且成功落盘。 */
        val anySucceeded: Boolean get() = written && (extOk || viewPointsOk)
    }

    /**
     * 拉取并保存单个视频 / 分 P 目录的片段标记（阻塞调用，必须在后台线程执行）。
     *
     * @param mediaDir 视频/分 P 目录（`segments.json` 的落盘位置）
     * @param aid 稿件 aid
     * @param cid 分 P / 分集 cid
     * @param isPgc 是否为番剧/影视（番剧不查附加标注，但照常拉 `view_points` 供跳过片头片尾）
     * @param bvid 可选已知 BVID；为空且非番剧时自动通过 [BvidCodec.av2bv] 计算
     * @param fetchViewPoints 可注入的 `view_points` 拉取器（便于 JVM 单测）
     * @param fetchExt 可注入的附加标注拉取器（返回载荷字符串，null = 这一路不可用；便于 JVM 单测）
     * @param nowMs 时钟源（便于 JVM 单测）
     */
    @JvmStatic
    @JvmOverloads
    fun fetchAndSave(
        mediaDir: File,
        aid: Long,
        cid: Long,
        isPgc: Boolean,
        bvid: String = "",
        fetchViewPoints: (Long, Long) -> List<ViewPoint> = { a, c -> PlayerApi.getViewPoints(a, c) },
        fetchExt: (String, Long) -> String? = { bv, c ->
            OptionalFeatures.fetchSegmentPayload(bv, c)?.json
        },
        nowMs: () -> Long = { System.currentTimeMillis() },
    ): FetchResult {
        if (aid <= 0L || cid <= 0L) {
            return FetchResult(
                extOk = false,
                viewPointsOk = false,
                written = false,
                extCount = 0,
                viewPointCount = 0,
            )
        }

        val resolvedBvid = when {
            isPgc -> ""
            bvid.isNotEmpty() -> bvid
            else -> BvidCodec.av2bv(aid)
        }

        // 1) B 站官方分段（番剧片头片尾 + 投稿章节）
        val newViewPoints: List<ViewPoint>? = try {
            fetchViewPoints(aid, cid)
        } catch (e: Exception) {
            logWarn("拉取 view_points 失败 aid=$aid cid=$cid: ${e.javaClass.simpleName} ${e.message}")
            null
        }

        // 2) 附加标注（仅普通投稿，且这一路可用时）
        val newExt: String? = if (!isPgc && resolvedBvid.isNotEmpty()) {
            try {
                fetchExt(resolvedBvid, cid)
            } catch (e: Exception) {
                logWarn("拉取附加标注失败 bvid=$resolvedBvid cid=$cid: ${e.javaClass.simpleName} ${e.message}")
                null
            }
        } else {
            null
        }

        val extOk = newExt != null
        val viewPointsOk = newViewPoints != null
        if (!extOk && !viewPointsOk) {
            return FetchResult(
                extOk = false,
                viewPointsOk = false,
                written = false,
                extCount = 0,
                viewPointCount = 0,
            )
        }

        val existing = CacheSegmentStore.read(mediaDir)
        val merged = CacheSegmentStore.merge(
            existing = existing,
            aid = aid,
            cid = cid,
            bvid = resolvedBvid,
            isPgc = isPgc,
            newExtPayload = newExt,
            newViewPoints = newViewPoints,
            nowMs = nowMs(),
        )
        val written = CacheSegmentStore.write(mediaDir, merged)
        return FetchResult(
            extOk = extOk,
            viewPointsOk = viewPointsOk,
            written = written,
            extCount = OptionalFeatures.segmentPayloadCount(merged.extPayload),
            viewPointCount = merged.viewPoints.size,
        )
    }

    private fun logWarn(msg: String) {
        try {
            Logu.w(TAG, msg)
        } catch (_: Throwable) {
            // 纯 JVM 单测无 android.util.Log，静默忽略
        }
    }
}
