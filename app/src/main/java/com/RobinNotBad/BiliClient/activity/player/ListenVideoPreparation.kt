package com.RobinNotBad.BiliClient.activity.player

/** 主线程记录每个 native 播放器已经写入的解码模式；未配置的实例可以直接采用最新选择。 */
internal class ListenVideoPreparation<T : Any> {
    private var owner: T? = null
    private var audioOnly = false

    fun configured(player: T, audioOnly: Boolean) {
        owner = player
        this.audioOnly = audioOnly
    }

    fun requiresRestart(player: T?, targetAudioOnly: Boolean): Boolean =
        player != null && player === owner && audioOnly != targetAudioOnly

    fun clear() {
        owner = null
    }
}
