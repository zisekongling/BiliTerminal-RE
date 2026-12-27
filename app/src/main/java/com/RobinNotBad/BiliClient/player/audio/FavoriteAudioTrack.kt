package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.api.FavoriteApi
import com.RobinNotBad.BiliClient.model.VideoCard

/** 收藏接口的 id 由资源类型决定；首页与续页必须按同一规则把音频区 sid 与稿件 aid 分开。 */
internal fun VideoCard.toFavoriteAudioTrack(): AudioTrack {
    val au = favType == FavoriteApi.FAV_TYPE_AUDIO
    return AudioTrack(
        aid = if (au) 0L else aid,
        audioSid = if (au) aid else 0L,
        bvid = if (au) "" else bvid.orEmpty(),
        title = title.orEmpty(),
        artist = upName.orEmpty(),
        cover = cover.orEmpty(),
        favType = favType
    )
}
