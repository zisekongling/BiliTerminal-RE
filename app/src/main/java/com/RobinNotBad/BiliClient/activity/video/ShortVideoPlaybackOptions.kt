package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.player.IjkOption
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/**
 * 短视频专属播放器选项：加速加载、减少缓冲延迟（与迁移前 setOption 块保持一致）。
 *
 * @param useHardware 是否走 MediaCodec。反馈 #454：这两项过去写死 1，用户在「渲染与解码 →
 *                    解码方式」里选软解对短视频毫无作用（长视频一直按设置走）。现在跟着同一份
 *                    存档走，取值见 PageHolder.userPrefersHardware()；硬解起播失败会回落一次。
 */
internal fun shortVideoOptions(useHardware: Boolean): List<IjkOption> = listOf(
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", if (useHardware) 1 else 0),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-all-videos", if (useHardware) 1 else 0),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-auto-rotate", 1),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-handle-resolution-change", 1),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "opensles", 0),
    // 倍速必须开 soundtouch：ijk 的变速是靠 soundtouch 拉伸音轨、让音轨时钟加速，
    // 视频再跟着音轨时钟走；不开时 setSpeed 只改了 pf_playback_rate 这个属性，
    // 实际播放仍是 1x（长按三倍速失效、按钮却显示 3.0x 就是它）。stock ijkplayer
    // 里 `soundtouch` 默认 0（bilibili/ijkplayer `ff_ffplay_options.h`：
    // `{ "soundtouch", "SoundTouch: enable", OPTION_INT(0, 0, 1) }`），长视频
    // PlayerActivity 一直是显式设 1 的，短视频这份选项列表此前漏了。
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "soundtouch", 1),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", 5),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "start-on-prepared", 0),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", 1),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "probesize", 1024),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "fflags", "fastseek"),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect", 1),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "timeout", 10L * 1000 * 1000),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "addrinfo_timeout", 5L * 1000 * 1000),
    // packet-buffering 是 IJK 缓冲机制的总开关：设 0 会关掉 MEDIA_INFO_BUFFERING_START/END，
    // 弱网欠载时不出缓冲回调、画面定住却无转圈提示，且队列一抽空就停帧。短视频是点播语义，
    // 保持 1 让缓冲态可见、抗一轮网络抖动，配合较小的 max-buffer-size 控制内存。
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", 1),
    IjkOption(
        IjkMediaPlayer.OPT_CATEGORY_PLAYER,
        "max-buffer-size",
        com.RobinNotBad.BiliClient.player.PlayerBufferPolicy.maxBufferBytesShortVideo(
            com.RobinNotBad.BiliClient.util.PowerSaveManager.isEnabled(),
            com.RobinNotBad.BiliClient.util.PerformanceManager.isLowPerfDevice(),
            com.RobinNotBad.BiliClient.util.PerformanceManager.isEffectiveHighPerf()
        )
    ),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "min-frames", 5),
    // 原有一条 "max_cached_duration" = 3000 已删：实测本工程两个 .so（libijkplayer /
    // libijkffmpeg，arm64-v8a）里都找不到这个选项名，设了也不会生效，留着只会误导后来人
    // （依据见 docs/archive/superpowers/specs/2026-10-11-player-network-resilience.md 的 §2.4）。
    // 也不再设 infbuf=1：它是给"实时流"准备的（ff_ffplay_options.h:79-80），会短路
    // max-buffer-size 与 min-frames 两道闸门、让缓存无上限（同文档 §1 第 5 条）。短视频是
    // 点播语义，保留上面的 8MB 上限，宁可多等一点也不要内存随播放时长上涨。
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "user_agent", NetWorkUtil.USER_AGENT_WEB),
    IjkOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "skip_loop_filter", 48)
)
