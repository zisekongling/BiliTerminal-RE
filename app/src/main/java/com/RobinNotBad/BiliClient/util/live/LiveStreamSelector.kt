package com.RobinNotBad.BiliClient.util.live

import com.RobinNotBad.BiliClient.model.LivePlayInfo
import com.RobinNotBad.BiliClient.player.PlayerErrorPolicy

/**
 * 直播取流候选选择：把直播间播放信息里的所有可取地址摊平成一个**有序候选表**。
 *
 * 背景（详见 docs/archive/superpowers/specs/2026-10-11-player-network-resilience.md 的 P0-2/P2-3）：
 * 原实现固定取 `stream[0].format[0].codec[0].url_info[selectedHost]`，即永远是
 * 「HTTP-FLV 的第一条 CDN 线路」。B 站会把 HLS 那一路（`stream[1]`，format_name = ts/fmp4）
 * 一起下发，代码却从不用它；某条 CDN 挂掉时也没有任何自动换线路的能力。
 *
 * 本类只做「摊平 + 排序 + 去重」，不碰网络、不碰 Android API，因此可以直接 JVM 单测。
 * 排序规则：**FLV（http_stream）在前、HLS（ts/fmp4）在后**，同组内保持接口返回的顺序
 * （所以 url_info 的线路顺序也保持原样）。这样第一个候选与旧行为完全一致（不回归），
 * 后面的候选供看门狗做 CDN failover / HLS 兜底。界面路线顺序不变，播放器重试顺序另行确保协议兜底可达。
 */
object LiveStreamSelector {

    /** 一个可直接交给播放器的直播地址，以及它是怎么来的（便于日志定位是哪个协议/线路翻车） */
    data class Candidate(
        /** 已经拼好的完整地址（host + base_url + extra） */
        val url: String,
        /** 例如 http_stream / http_hls */
        val protocolName: String,
        /** 例如 flv / ts / fmp4 */
        val formatName: String,
        /** 例如 avc / hevc */
        val codecName: String,
        /** 该地址在所属 codec 的 url_info 里的下标（即"路线N"的 N，从 0 起） */
        val hostIndex: Int,
        val host: String,
        /** true = HLS 系（ts/fmp4），false = FLV 这类单长连接 */
        val isHls: Boolean,
        val group: Int,
        val profile: List<String>
    )

    private const val PROTOCOL_HTTP_HLS = "http_hls"
    private const val FORMAT_FLV = "flv"
    private const val FORMAT_TS = "ts"
    private const val FORMAT_FMP4 = "fmp4"

    /**
     * 摊平出全部候选地址（已去重）。任何一层缺失（playUrl / stream / format / codec / url_info
     * 为 null 或空、host 或 base_url 为空白）都直接跳过，绝不抛异常——直播接口在
     * 「未开播 / 已下播 / 风控」等情况下就是会返回半截结构。
     */
    fun candidates(playInfo: LivePlayInfo?): List<Candidate> {
        val streams = playInfo?.playUrl?.stream ?: return emptyList()
        val result = ArrayList<Candidate>()
        val seen = HashSet<String>()

        var group = 0
        for (stream in streams) {
            if (stream == null) continue
            val protocolName = stream.protocol_name ?: ""
            val formats = stream.format ?: continue
            for (format in formats) {
                if (format == null) continue
                val formatName = format.format_name ?: ""
                val codecs = format.codec ?: continue
                for (codec in codecs) {
                    if (codec == null) continue
                    group++
                    val codecName = codec.codec_name ?: ""
                    val baseUrl = codec.base_url
                    if (baseUrl.isNullOrBlank()) continue
                    val urlInfos = codec.url_info ?: continue
                    var hostIndex = -1
                    for (urlInfo in urlInfos) {
                        if (urlInfo == null) continue
                        hostIndex++
                        val host = urlInfo.host
                        if (host.isNullOrBlank()) continue
                        val url = host + baseUrl + (urlInfo.extra ?: "")
                        if (!seen.add(url)) continue
                        result += Candidate(
                            url = url,
                            protocolName = protocolName,
                            formatName = formatName,
                            codecName = codecName,
                            hostIndex = hostIndex,
                            host = host,
                            isHls = isHls(protocolName, formatName),
                            group = group,
                            profile = listOf(codec.current_qn.toString(), codecName.lowercase(),
                                codec.hdr_qn.toString(), codec.dolby_type.toString(), codec.attr_name.orEmpty())
                        )
                    }
                }
            }
        }
        // 稳定排序：FLV 在前，HLS 在后；同组内保持接口给的顺序
        return result.sortedBy { if (it.isHls) 1 else 0 }
    }

    /** 首选地址（= 旧行为：HTTP-FLV 的第一条线路）；没有可用地址时返回 null */
    fun first(playInfo: LivePlayInfo?): Candidate? = candidates(playInfo).firstOrNull()

    /** 取第 [index] 个候选（越界返回 null），供看门狗按顺序换线路/换协议重试 */
    fun candidateAt(playInfo: LivePlayInfo?, index: Int): Candidate? = candidates(playInfo).getOrNull(index)

    /**
     * 界面上「路线N」保留原 FLV 下标，末尾追加与首选档位等价的安全 HLS 线路；
     * 整个响应里没有 FLV 时退化成全部候选——纯 HLS 的直播间也要能列出线路，
     * 否则列表空着、用户点播放却仍能播，看起来像 bug。
     */
    fun routeCandidates(playInfo: LivePlayInfo?): List<Candidate> {
        val all = candidates(playInfo)
        val flv = all.filter { !it.isHls }
        if (flv.isEmpty()) return all
        val primary = flv.first()
        return flv + ordered(all, primary).filter { it.isHls }
    }

    /**
     * 运行时优先用户选中的线路，只追加同组或已知等价的线路，不静默更换画质。
     * [selectedRoute] 是「路线N」列表的下标（从 0 起），越界时退回首选候选。
     */
    fun orderedForFailover(playInfo: LivePlayInfo?, selectedRoute: Int): List<Candidate> {
        val all = candidates(playInfo)
        val primary = routeCandidates(playInfo).getOrNull(selectedRoute)
            ?: all.firstOrNull()
            ?: return emptyList()
        return ordered(all, primary)
    }

    private fun known(profile: List<String>) = profile.size == 5 &&
        (profile[0].toIntOrNull() ?: 0) > 0 && profile[1].isNotBlank()

    private fun compatible(a: Candidate, b: Candidate): Boolean =
        a.group == b.group || (known(a.profile) && a.profile == b.profile)

    private fun ordered(all: List<Candidate>, primary: Candidate): List<Candidate> {
        val ordered = (listOf(primary) + all.filter { it.url != primary.url && compatible(primary, it) &&
            (!primary.url.startsWith("https://", true) || it.url.startsWith("https://", true)) }).toMutableList()
        // 自动重试最多两次：若首选及前两条都是 FLV，HLS 在第 4 条就永远来不及尝试。
        // 保留首选及已有同协议线路的优先级，只把第一条等价异协议候选提前到预算内。
        // 不增大重试次数，不改变档位/编码、不放松 HTTPS 门控，手动路线下标也不变。
        val alternate = ordered.indexOfFirst { it.isHls != primary.isHls }
        val budget = PlayerErrorPolicy.MAX_AUTO_RETRY
        if (budget > 0 && alternate > budget) {
            val candidate = ordered.removeAt(alternate)
            ordered.add(budget, candidate)
        }
        return ordered
    }

    fun refreshUrls(requestedQn: Int, profile: List<String>?, wasHttps: Boolean,
                    fetch: (Int) -> LivePlayInfo?): List<String> {
        val fresh = fetch(requestedQn.takeIf { it > 0 } ?: 10000)
        return refreshed(fresh, profile, wasHttps).map { it.url }
    }

    /** 重取的响应可能乱序或仅给降档；不把这样的首条当成原线路。旧 Intent 没有配置时保留首选策略。 */
    fun refreshed(playInfo: LivePlayInfo?, profile: List<String>?, wasHttps: Boolean): List<Candidate> {
        val all = candidates(playInfo).filter { !wasHttps || it.url.startsWith("https://", true) }
        val primary = if (profile == null) all.firstOrNull() else all.firstOrNull { it.profile == profile }
        return primary?.let { ordered(all, it) }.orEmpty()
    }

    /** ts / fmp4 或 http_hls 都算 HLS 系；其余（flv）算单长连接 */
    fun isHls(protocolName: String?, formatName: String?): Boolean {
        val format = formatName?.lowercase() ?: ""
        val protocol = protocolName?.lowercase() ?: ""
        return format == FORMAT_TS || format == FORMAT_FMP4 || protocol == PROTOCOL_HTTP_HLS
    }

    /** 是否是 FLV 系（便于日志说明"现在走的是哪一类"） */
    fun isFlv(formatName: String?): Boolean = formatName?.lowercase() == FORMAT_FLV
}
