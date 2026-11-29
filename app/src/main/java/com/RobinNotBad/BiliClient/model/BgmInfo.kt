package com.RobinNotBad.BiliClient.model

/**
 * 视频背景音乐（BGM）信息。
 *
 * 数据来自 `x/player/wbi/v2` 响应的 `data.bgm_info`，字段口径见公开接口快照
 * `bilibili-API/docs/video/player.md` 的 bgm_info 小节：没有挂 BGM 的稿件这一项是 null，
 * 挂了的话是 music_id / music_title / jump_url 三项。
 */
data class BgmInfo(
    /** 音乐 id，`MA` 前缀的一串数字。空串表示这个稿件没有识别到歌曲。 */
    val musicId: String = "",
    /** 接口原样给的标题：可能是裸歌名，也可能带着「发现《…》」整句，交给 MusicEntryText 归一。 */
    val musicTitle: String = "",
    /** 官方 h5 详情页地址，作为私有侧打不开自己页面时的兜底。 */
    val jumpUrl: String = "",
) {
    /** 是否真的认出了一首歌。没有 music_id 一律按「没有 BGM」处理。 */
    val isPresent: Boolean
        get() = musicId.isNotEmpty()
}
