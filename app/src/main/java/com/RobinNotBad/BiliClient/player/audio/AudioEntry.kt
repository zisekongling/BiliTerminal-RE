package com.RobinNotBad.BiliClient.player.audio

import android.content.Context
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.AudioApi
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * 音频区 au 曲目的统一播放入口。
 *
 * 搜索长按、外部链接、收藏夹里的音频卡片都从这里进入现有听歌服务，避免各入口各写一套
 * 取流与队列启动逻辑。网络请求在线程池里做，拿到曲目信息后再回主线程起播。
 */
object AudioEntry {
    @JvmStatic
    fun open(context: Context, sid: Long) {
        if (sid <= 0L) return
        val appContext = context.applicationContext ?: context
        CenterThreadPool.run {
            val song = try {
                AudioApi.getSong(sid)
            } catch (t: Throwable) {
                null
            }
            if (song == null) {
                MsgUtil.showMsgLong(appContext.getString(R.string.audio_song_unavailable))
                return@run
            }
            val title = song.title.orEmpty()
            val artist = song.author?.takeIf { it.isNotBlank() } ?: song.uname.orEmpty()
            val track = AudioTrack(
                audioSid = sid,
                title = title,
                artist = artist,
                cover = song.cover.orEmpty(),
                durationSec = song.duration
            )
            CenterThreadPool.runOnUiThread {
                AudioPlayerService.startQueue(
                    context = appContext,
                    tracks = listOf(track),
                    source = AudioPlaylistSource.singleAudio(sid, title),
                    openPlayerUi = true
                )
            }
        }
    }
}
