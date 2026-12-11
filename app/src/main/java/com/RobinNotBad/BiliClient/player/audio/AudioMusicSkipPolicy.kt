package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.api.SponsorBlockApi
import com.RobinNotBad.BiliClient.player.SponsorSkipPolicy

/**
 * 听歌模式可跳过的一段非音乐区间（`music_offtopic`）。
 */
data class MusicOfftopicSegment(
    val key: String,
    val fromMs: Long,
    val toMs: Long
)

/**
 * 一次播放进度检查的跳过决策。
 */
data class MusicOfftopicHit(
    val segment: MusicOfftopicSegment,
    /** 目标跳转位置（毫秒）；当 [skipToNextTrack] 为 true 时可忽略并直接切下一首。 */
    val targetMs: Long,
    /** 该非音乐段已延伸至曲目结尾（如 MV 片尾纯聊天），应直接切下一首避免卡尾。 */
    val skipToNextTrack: Boolean
)

/**
 * 听歌模式联动跳广告插件（SponsorBlock）「非音乐段（`music_offtopic`）」跳过纯判定逻辑
 * （零 Android 依赖，可直接 JVM 单元测试）。
 *
 * 设计口径：
 * - 与跳广告插件（[SponsorSkipPolicy.CAT_MUSIC_OFFTOPIC]）共享同一套类别配置；
 * - 仅筛选 `category == "music_offtopic"` 且 `actionType == "skip"` 的合法区间，
 *   保留 cid / 时长偏差 / 本地「不准」忽略集校验；
 * - 在线曲目走 SponsorBlockApi，本地缓存曲目只读本地 `segments.json`（绝不联网）；
 * - 同一段非音乐区间在一首歌内只跳过一次（[skippedKeys]），用户若手动拖回想听谈话段不会反复弹走。
 */
object AudioMusicSkipPolicy {

    /** 距曲尾不足此值视作「片尾非音乐段」，直接切下一首而不是 seek 到末尾卡住。 */
    const val END_TAIL_THRESHOLD_MS = 1_500L

    /** 距片段终点不足此值不再触发跳过，避免刚落点又被误判命中。 */
    const val SEGMENT_END_GUARD_MS = 600L

    /** 是否启用非音乐段跳过：与跳广告插件三档配置联动（`MODE_OFF` 以外即启用）。 */
    fun isEnabledFromModes(modes: Map<String, Int>): Boolean =
        SponsorSkipPolicy.modeOf(modes, SponsorSkipPolicy.CAT_MUSIC_OFFTOPIC) != SponsorSkipPolicy.MODE_OFF

    /**
     * 从原始 SponsorBlock 片段列表中提取适用于听歌模式的 `music_offtopic` 跳过区间（按起点升序）。
     */
    fun extractSegments(
        raw: List<SponsorBlockApi.RawSegment>,
        cid: Long,
        currentDurationSec: Double,
        ignoredUuids: Set<String> = emptySet()
    ): List<MusicOfftopicSegment> {
        if (raw.isEmpty()) return emptyList()
        val filtered = SponsorSkipPolicy.buildSegments(
            raw = raw,
            allowed = setOf(SponsorSkipPolicy.CAT_MUSIC_OFFTOPIC),
            cid = cid,
            currentDurationSec = currentDurationSec,
            ignoredUuids = ignoredUuids
        )
        if (filtered.isEmpty()) return emptyList()
        val out = ArrayList<MusicOfftopicSegment>(filtered.size)
        for (i in filtered.indices) {
            val seg = filtered[i]
            val fromMs = (seg.fromSec * 1000.0).toLong().coerceAtLeast(0L)
            val toMs = (seg.toSec * 1000.0).toLong()
            if (toMs <= fromMs + SEGMENT_END_GUARD_MS) continue
            out.add(MusicOfftopicSegment(key = "${fromMs}_${toMs}_$i", fromMs = fromMs, toMs = toMs))
        }
        return out
    }

    /**
     * 判断当前播放进度 [positionMs] 是否落入某段尚未跳过的非音乐区间。
     */
    fun findHit(
        segments: List<MusicOfftopicSegment>,
        positionMs: Long,
        durationMs: Long,
        skippedKeys: Set<String>
    ): MusicOfftopicHit? {
        if (segments.isEmpty() || positionMs < 0L) return null
        for (seg in segments) {
            if (seg.key in skippedKeys) continue
            if (positionMs in seg.fromMs until (seg.toMs - SEGMENT_END_GUARD_MS)) {
                val reachesEnd = durationMs > 0L && seg.toMs >= durationMs - END_TAIL_THRESHOLD_MS
                val target = if (durationMs > 0L) seg.toMs.coerceAtMost(durationMs) else seg.toMs
                return MusicOfftopicHit(
                    segment = seg,
                    targetMs = target,
                    skipToNextTrack = reachesEnd
                )
            }
        }
        return null
    }
}
