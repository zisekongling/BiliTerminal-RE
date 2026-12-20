package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.model.DownloadSegment
import com.RobinNotBad.BiliClient.model.DashData

/** 缓存前的媒体体积，不含封面、弹幕、复用开销或下载临时文件。未知绝不按 0 合计。 */
internal object CacheSizeEstimate {
    /** 同时用于多段 durl 与多 P 合计。任一项缺失就不能给出整批大小。 */
    fun total(bytes: Sequence<Long?>): Long? {
        var sum = 0L
        for (value in bytes) {
            if (value == null || value <= 0 || Long.MAX_VALUE - sum < value) return null
            sum += value
        }
        return sum.takeIf { it > 0 }
    }

    /** 选档时不借用回退流的大小；实际下单后的估算才按回退结果计算。 */
    fun row(data: DashData?, qn: Int?, audioOnly: Boolean): Long? {
        if (data == null) return null
        if (!audioOnly && (qn == null || qn <= 0 || data.getVideoStream(qn)?.id != qn)) return null
        return dash(data, qn ?: 0, audioOnly)
    }

    fun durl(segments: List<DownloadSegment>, singleSegmentOnly: Boolean = false): Long? {
        // 老下载器和 DASH 回退分支只收一个媒体地址；多段时不能冒充整个视频的预计大小。
        if (singleSegmentOnly && segments.size != 1) return null
        return total(segments.asSequence().map { it.sizeBytes })
    }

    /** playurl 的 bandwidth 单位是 bit/s；只算下载器真正选择的流，不合计所有清晰度或备用线路。 */
    fun dash(dash: DashData, qn: Int, audioOnly: Boolean): Long? {
        if (dash.duration <= 0) return null
        val audio = dash.bestAudioStream
        val rates = ArrayList<Long?>(2)
        if (!audioOnly) {
            val video = dash.getVideoStream(qn) ?: return null
            if (video.baseUrl.isNullOrEmpty()) return null
            rates.add(video.bandwidth)
        }
        if (audio != null) {
            if (audio.baseUrl.isNullOrEmpty()) return null
            rates.add(audio.bandwidth)
        }
        val bitsPerSecond = total(rates.asSequence()) ?: return null
        if (bitsPerSecond > Long.MAX_VALUE / dash.duration) return null
        val bits = bitsPerSecond * dash.duration
        return bits / 8 + if (bits % 8 == 0L) 0L else 1L
    }
}
