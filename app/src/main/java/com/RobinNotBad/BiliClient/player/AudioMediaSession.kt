package com.RobinNotBad.BiliClient.player

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import com.RobinNotBad.BiliClient.util.Logu

/**
 * 听歌服务专用的系统 MediaSession 隔离封装（API 21+）。
 *
 * 为什么要单独拆成一个类而不是把 `MediaSession` 写在 Service / Activity 里：
 * 本工程 minSdk 19（Android 4.4）。`android.media.session.*` 是 API 21 才引入的类，
 * 如果它们作为字段/方法签名出现在 Service 或 Activity 里，D8 为 nest 访问生成的合成方法
 * 或 EventBus 反射 `getMethods()` 在 API 19/20 上会直接抛 `NoClassDefFoundError`。
 * 本类仅在 `SDK_INT >= LOLLIPOP` 时才被调用方实例化，对外完全不暴露任何 `android.media.session.*` 类型。
 */
class AudioMediaSession private constructor(
    private val session: MediaSession
) {
    interface Listener {
        fun onPlay()
        fun onPause()
        fun onSkipToNext()
        fun onSkipToPrevious()
        fun onSeekTo(posMs: Long)
        fun onStop()
    }

    fun updateMetadata(title: String, artist: String, album: String, durationMs: Long, art: Bitmap?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        try {
            val builder = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs.coerceAtLeast(0L))
            if (art != null && !art.isRecycled) {
                builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
            }
            session.setMetadata(builder.build())
        } catch (t: Throwable) {
            Logu.w("AudioMediaSession", "更新元数据失败：${t.message}")
        }
    }

    fun updateState(
        isPlaying: Boolean,
        isBuffering: Boolean,
        positionMs: Long,
        speed: Float,
        canNext: Boolean,
        canPrev: Boolean
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        try {
            val state = when {
                isBuffering -> PlaybackState.STATE_BUFFERING
                isPlaying -> PlaybackState.STATE_PLAYING
                else -> PlaybackState.STATE_PAUSED
            }
            var actions = PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_STOP or
                PlaybackState.ACTION_SEEK_TO
            if (canNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
            if (canPrev) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS

            val pb = PlaybackState.Builder()
                .setActions(actions)
                .setState(state, positionMs.coerceAtLeast(0L), if (isPlaying) speed else 0f)
                .build()
            session.setPlaybackState(pb)
        } catch (t: Throwable) {
            Logu.w("AudioMediaSession", "更新播放态失败：${t.message}")
        }
    }

    fun release() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        try {
            session.isActive = false
            session.release()
        } catch (t: Throwable) {
            Logu.w("AudioMediaSession", "释放 MediaSession 失败：${t.message}")
        }
    }

    companion object {
        private const val TAG = "BiliAudioPlayer"

        /**
         * 创建并激活 MediaSession；API < 21 或系统异常时返回 null。
         * 返回类型刻意为 [Any]，确保调用方（Service）的字段与方法签名零出现 API 21 类。
         */
        @JvmStatic
        fun createOrNull(context: Context, listener: Listener): Any? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return null
            return try {
                val ms = MediaSession(context.applicationContext, TAG)
                @Suppress("DEPRECATION")
                ms.setFlags(
                    MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                        MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS
                )
                ms.setCallback(object : MediaSession.Callback() {
                    override fun onPlay() = listener.onPlay()
                    override fun onPause() = listener.onPause()
                    override fun onSkipToNext() = listener.onSkipToNext()
                    override fun onSkipToPrevious() = listener.onSkipToPrevious()
                    override fun onSeekTo(pos: Long) = listener.onSeekTo(pos)
                    override fun onStop() = listener.onStop()
                })
                ms.isActive = true
                AudioMediaSession(ms)
            } catch (t: Throwable) {
                Logu.w("AudioMediaSession", "初始化 MediaSession 失败：${t.message}")
                null
            }
        }

        @JvmStatic
        fun updateMetadata(handle: Any?, title: String, artist: String, album: String, durationMs: Long, art: Bitmap?) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
            (handle as? AudioMediaSession)?.updateMetadata(title, artist, album, durationMs, art)
        }

        @JvmStatic
        fun updateState(
            handle: Any?,
            isPlaying: Boolean,
            isBuffering: Boolean,
            positionMs: Long,
            speed: Float,
            canNext: Boolean,
            canPrev: Boolean
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
            (handle as? AudioMediaSession)?.updateState(isPlaying, isBuffering, positionMs, speed, canNext, canPrev)
        }

        @JvmStatic
        fun release(handle: Any?) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
            (handle as? AudioMediaSession)?.release()
        }
    }
}
