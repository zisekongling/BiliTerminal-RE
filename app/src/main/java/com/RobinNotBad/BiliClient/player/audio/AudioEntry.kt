package com.RobinNotBad.BiliClient.player.audio

import android.content.Context
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.AudioApi
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import java.util.concurrent.atomic.AtomicLong

/**
 * 音频区 au 曲目的统一播放入口。
 *
 * 搜索长按、外部链接、收藏夹里的音频卡片都从这里进入现有听歌服务，避免各入口各写一套
 * 取流与队列启动逻辑。网络请求在线程池里做，拿到曲目信息后再回主线程起播。
 */
object AudioEntry {
    private val requests = AudioEntryRequests()

    @JvmStatic
    fun open(context: Context, sid: Long) {
        if (sid <= 0L) return
        val appContext = context.applicationContext ?: context
        requests.submit(
            background = { task -> CenterThreadPool.run { task() } },
            ui = { task -> CenterThreadPool.runOnUiThread { task() } },
            resolve = {
                try {
                    AudioApi.getSong(sid)
                } catch (_: Throwable) {
                    null
                }
            },
            complete = { song ->
                if (song == null) {
                    MsgUtil.showMsgLong(appContext.getString(R.string.audio_song_unavailable))
                } else {
                    val title = song.title.orEmpty()
                    val artist = song.author?.takeIf { it.isNotBlank() } ?: song.uname.orEmpty()
                    val track = AudioTrack(
                        audioSid = sid,
                        title = title,
                        artist = artist,
                        cover = song.cover.orEmpty(),
                        durationSec = song.duration
                    )
                    AudioPlayerService.startQueue(
                        context = appContext,
                        tracks = listOf(track),
                        source = AudioPlaylistSource.singleAudio(sid, title),
                        openPlayerUi = true
                    )
                }
            }
        )
    }
}

/** 服务还没收到队列时，服务内的 playToken 并不能拦住旧 AU 详情请求。 */
internal class AudioEntryRequests {
    private val generation = AtomicLong()

    fun <T> submit(
        background: (() -> Unit) -> Unit,
        ui: (() -> Unit) -> Unit,
        resolve: () -> T,
        complete: (T) -> Unit,
    ) {
        // 必须在点选时就分配代际，而不是等待后台任务开始，更不能等到取流时。
        val token = generation.incrementAndGet()
        background {
            if (token != generation.get()) return@background
            val result = resolve()
            // 即使请求按顺序完成，在主线程队列中等待的旧结果也可能已经过时；
            // 统一在交接队列/显示失败提示前确认，避免旧成功或旧失败盖过新的点选。
            ui {
                if (token == generation.get()) complete(result)
            }
        }
    }
}
