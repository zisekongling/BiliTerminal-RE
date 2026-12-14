package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.VideoInfo

/**
 * 评论正文里时间戳的「从那一刻起播」。
 *
 * 视频详情页（26.12.03 起）与评论详情页（26.12.10 修）要用同一套口径，所以收在这里：
 * 时长一律按第 1P 判定（[durationSec]），起播一律交给 [playFrom]。
 * 没有视频上下文（动态、消息、番剧的评论区）时调用方不注入任何东西，时间戳保持普通文字。
 */
object CommentTimeJump {

    /**
     * 从视频详情页把「有时长」带进评论详情页的 Intent key，值是秒数。
     * 楼层页据此知道自己有视频上下文；它自己再按 aid 取一次 [VideoInfo] 才有 PlayerData 可起播。
     */
    const val EXTRA_VIDEO_DURATION = "video_duration"

    /**
     * 视频总时长（秒），按第 1P 判定；拿不到有效时长返回 0。
     *
     * [VideoInfo.pageDurations] 与 pagenames 同下标，缺页时是 0，
     * 所以先 takeIf 掉 0 再退回时长字符串（"12:34" 那种）；两者都没有就是 0，
     * 调用方据此不做时间戳识别——宁可不认，也不能把越界的时间戳当成可跳转。
     */
    fun durationSec(info: VideoInfo): Int {
        val firstPage = info.pageDurations?.getOrNull(0)?.toInt() ?: 0
        if (firstPage > 0) return firstPage
        return DurationText.parse(info.duration).toInt()
    }

    /**
     * 从 [seconds] 处起播。播放器直接盖在当前页上，返回后仍停在原来那一页。
     *
     * 起播就按指定位置来，不该再带着续播/会话还原用的时间戳走一遍，所以 timeStamp 清 0。
     * 调用方必须先过 [durationSec] 拿到的时长判断过 seconds 合理范围，再调这里。
     */
    fun playFrom(info: VideoInfo, seconds: Int) {
        val data = info.toPlayerData(0)
        data.timeStamp = 0
        if (seconds > 0) data.seekToMs = seconds * 1000
        PlayerApi.startGettingUrl(data)
    }
}
