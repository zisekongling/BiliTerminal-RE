package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.model.Subtitle

/** 字幕请求归属和播放位置游标。下载线程与进度回调不会读到不同轨的数组和游标。 */
internal class PlayerSubtitleTimeline {
    sealed interface Change {
        data object Unchanged : Change
        data object Hide : Change
        data class Show(val content: String?) : Change
    }

    private var generation = 0
    private var track: Array<Subtitle>? = null
    private var cursor = 0
    private var shown = NOT_RENDERED

    val hasTrack: Boolean
        @Synchronized get() = track != null

    @Synchronized
    fun beginLoad(): Int = ++generation

    @Synchronized
    fun isCurrentLoad(token: Int): Boolean = token == generation

    @Synchronized
    fun finishLoad(token: Int, loaded: Array<Subtitle>?): Boolean {
        if (token != generation) return false
        track = loaded
        if (loaded == null) return false
        cursor = 0
        // 同下标的新字幕轨也必须重画。
        shown = NOT_RENDERED
        return true
    }

    @Synchronized
    fun turnOff() {
        track = null
        shown = HIDDEN
        generation++
    }

    @Synchronized
    fun resetForNewVideo() {
        track = null
        generation++
    }

    @Synchronized
    fun advance(seconds: Float): Change {
        val subtitles = track ?: return hide()
        if (subtitles.isEmpty()) return hide()
        while (true) {
            val cue = subtitles[cursor]
            when {
                seconds < cue.from -> {
                    if (cursor > 0 && seconds < subtitles[cursor - 1].to) cursor-- else return hide()
                }
                seconds > cue.to -> {
                    if (cursor + 1 < subtitles.size && seconds > subtitles[cursor + 1].from) cursor++ else return hide()
                }
                else -> {
                    if (shown == cursor) return Change.Unchanged
                    shown = cursor
                    return Change.Show(cue.content)
                }
            }
        }
    }

    private fun hide(): Change {
        if (shown == HIDDEN) return Change.Unchanged
        shown = HIDDEN
        return Change.Hide
    }

    private companion object {
        const val NOT_RENDERED = -2
        const val HIDDEN = -1
    }
}
