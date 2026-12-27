package com.RobinNotBad.BiliClient.player.audio

/** 每个听歌服务独占，所有方法都在主线程执行；后台读取只返回结果，不直接写界面状态。 */
internal class AudioLyricSession(private val publish: (AudioLyricResult) -> Unit) {
    private var generation = 0L
    private var active = false

    fun select(track: AudioTrack?) {
        generation++
        active = track != null
        clear(track)
    }

    fun begin(track: AudioTrack): Long? {
        if (!active) return null
        val request = ++generation
        clear(track)
        return request
    }

    fun complete(request: Long, current: AudioTrack?, result: AudioLyricResult) {
        if (active && request == generation && AudioLyricProvider.matchesTrack(current, result.trackKey)) {
            publish(result)
        }
    }

    fun bind(current: AudioTrack?, result: AudioLyricResult) {
        if (active && AudioLyricProvider.matchesTrack(current, result.trackKey)) {
            generation++
            publish(result)
        }
    }

    private fun clear(track: AudioTrack?) {
        publish(AudioLyricResult(track?.stableKey().orEmpty(), emptyList(), LyricSource.NONE))
    }
}
