package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.NetWorkUtil
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/**
 * 纯音频（听歌服务）专用的 IjkMediaPlayer 选项集合。
 *
 * 与视频播放共用同一套预编译 `.so`，通过运行期 `vn=1` 彻底关闭视频解码与渲染管线，
 * 省掉视频硬解/纹理/帧丢弃开销，同时增强网络重连与精确 seek 表现。
 */
object IjkAudioOptions {

    fun build(isLocalFile: Boolean): List<IjkOption> {
        val list = ArrayList<IjkOption>(18)
        // 纯音频核心：完全关闭视频流解码（已由 PlayerActivity 听视频模式真机验证）
        list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "vn", 1L))
        list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "nodisp", 1L))
        list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 0L))
        list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "opensles", 0L))
        list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "start-on-prepared", 0L))
        list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "soundtouch", 1L))
        list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "enable-accurate-seek", 1L))
        list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", 1L))
        list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "max-buffer-size", 4L * 1024L * 1024L))
        list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "skip_frame", 48L))
        list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "skip_loop_filter", 48L))
        list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "fflags", "fastseek"))

        if (!isLocalFile) {
            list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "user_agent", NetWorkUtil.USER_AGENT_WEB))
            list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect", 1L))
            list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect_streamed", 1L))
            list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect_delay_max", 5L))
            list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "rw_timeout", 10_000_000L))
            list.add(IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "addrinfo_timeout", 5_000_000L))
        }
        return list
    }

    fun applyTo(player: IjkMediaPlayer, isLocalFile: Boolean) {
        for (opt in build(isLocalFile)) {
            when (val v = opt.value) {
                is Long -> player.setOption(opt.category, opt.name, v)
                is Int -> player.setOption(opt.category, opt.name, v.toLong())
                is String -> player.setOption(opt.category, opt.name, v)
            }
        }
    }
}
