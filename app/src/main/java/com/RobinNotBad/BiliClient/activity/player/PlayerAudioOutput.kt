package com.RobinNotBad.BiliClient.activity.player

import android.annotation.SuppressLint
import android.media.AudioManager
import android.media.PlaybackParams
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.widget.SeekBar
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.AUDIO_RESYNC_COOLDOWN_MS
import com.RobinNotBad.BiliClient.player.LocalAudioTrackPolicy
import com.RobinNotBad.BiliClient.player.MediaVolumeRestorer
import com.RobinNotBad.BiliClient.player.PlaybackVolumeMode
import com.RobinNotBad.BiliClient.player.PlayerExternalAudioSpeedPolicy
import com.RobinNotBad.BiliClient.player.PlayerSpeedPolicy
import com.RobinNotBad.BiliClient.player.PlayerVolumePolicy
import com.RobinNotBad.BiliClient.player.PlayerVolumeStore
import com.RobinNotBad.BiliClient.player.releaseSpeedLockForExternalAudio
import com.RobinNotBad.BiliClient.player.SilentPlayPolicy
import com.RobinNotBad.BiliClient.player.SpeakerWarnPolicy
import com.RobinNotBad.BiliClient.util.AudioOutputDetector
import com.RobinNotBad.BiliClient.util.BluetoothOutput
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.UiText
import java.io.File
import kotlin.math.abs
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import tv.danmaku.ijk.media.player.misc.ITrackInfo

@SuppressLint("SetTextI18n")
internal fun PlayerActivity.changeVolumeImpl(addOrCut: Boolean) {
    // 短按音量键仍按老行为调系统媒体音量 ±1 档：手表上单手握持时短按最顺手，
    // 改成 1% 步进会出现「按十下才动一格」的体感倒退；细调走长按弹出的无极调音滑条。
    // 唯一要兜的坑：增益被拉到 0% 时系统音量再大也没声，用户会以为播放器坏了 ——
    // 所以短按「音量+」顺手把软件增益救回默认 100%（与手机上「音量+ 解除静音」的直觉一致）。
    // 用户自己按了音量键：静音播放置零的系统音量先还回去（否则按「音量+」也听不见），
    // 同时放弃「退出时还原」——音量从此归用户自己管
    restoreMutedSystemVolume(dropOnFailure = true)
    volumeTouchedByUser = true
    if (addOrCut && PlayerVolumePolicy.isMuted(volumeGainPercent)) {
        volumeGainPercent = PlayerVolumePolicy.DEFAULT_PERCENT
        persistVolumeGain()
        applyVolumeGain()
        syncVolumePanel()
    }
    var volumeNow = audioManager!!.getStreamVolume(AudioManager.STREAM_MUSIC)
    val volumeMax = audioManager!!.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val volumeNew = volumeNow + (if (addOrCut) 1 else -1)
    if (volumeNew in 0..volumeMax) {
        audioManager!!.setStreamVolume(AudioManager.STREAM_MUSIC, volumeNew, 0)
        volumeNow = volumeNew
    }
    val show = (volumeNow.toFloat() / volumeMax.toFloat() * 100).toInt()

    text_volume.visibility = View.VISIBLE
    text_volume.text = UiText.fmt(UiText.of("音量：%1\$s%%"), show)
    // 听视频模式下提示要让开卡片（反馈 #426）
    applyVolumeHintOffset()

    text_volume.removeCallbacks(hideVolume)
    text_volume.postDelayed(hideVolume, 3000)
    autohideReset()
    // #41：短按音量键可能正好把系统媒体音量从 0 调上来（或调到 0）。
    // 外挂音轨的播放/暂停要当场跟上，别等 250ms 定时器那一轮——用户能听出这个延迟。
    syncExternalAudioPlayback()
}

/**
 * 读存档、接线滑条，只在 onCreate 调一次。
 *
 * 存档值来自 SharedPreferences，旧版本/被手改过都可能是脏值，统一走
 * [PlayerVolumePolicy.sanitize] 钳到 0~100 再用于播放。
 */
internal fun PlayerActivity.initVolumePanel() {
    // 走 PlayerVolumeStore：旧线性曲线下的存档会在这里按响度不变迁移到分贝曲线
    volumeGainPercent = PlayerVolumeStore.loadPercent()
    // 静音起播只影响这一次：增益压到 0（或系统音量归零），存档一个字都不动
    if (silentStart) volumeGainPercent = beginSilentStart()
    // 数值微调开着时才可点百分比数字，标题里点明这件事——手表上没有别的入口能提示
    text_volume_title.text = if (volumeKeyAdjustEnabled())
        UiText.of("无极调音（点数字可直接输入）") else UiText.of("无极调音")
    seekbar_volume.max = PlayerVolumePolicy.MAX_PERCENT
    syncVolumePanel()

    seekbar_volume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
            if (!fromUser) return
            // 用户亲手拖了滑条：静音播放置零的系统音量先还回去（否则拉到顶也没声），音量从此归他管
            restoreMutedSystemVolume(dropOnFailure = true)
            volumeTouchedByUser = true
            volumeGainPercent = PlayerVolumePolicy.clampPercent(progress)
            text_newvolume.text = volumePercentText(volumeGainPercent)
            applyVolumeGain()
            // 拖动过程中不落盘（1% 一档会连写几十次存储），只把自动收起往后推
            layout_volume.removeCallbacks(hideVolumePanel)
            layout_volume.postDelayed(hideVolumePanel, VOLUME_PANEL_AUTO_HIDE_MS)
            // 同步把控制栏的自动隐藏计时推后：否则控制栏 4s 一到 hidecon 会连面板一起收掉，
            // 正拖着滑条时面板突然消失。
            autohideReset()
        }

        override fun onStartTrackingTouch(seekBar: SeekBar) {
            layout_volume.removeCallbacks(hideVolumePanel)
            autohideReset()
        }

        override fun onStopTrackingTouch(seekBar: SeekBar) {
            persistVolumeGain()
            layout_volume.removeCallbacks(hideVolumePanel)
            layout_volume.postDelayed(hideVolumePanel, VOLUME_PANEL_HIDE_AFTER_TRACK_MS)
        }
    })

    // 点面板空白处关闭（与 layout_speed 同款交互），关闭时把当前百分比落盘。
    layout_volume.setOnClickListener { hideVolumePanel.run() }
    // 点百分比数字直接打数值（0~100）：滑条一格 1%、方向键要按几十下，输入最快
    text_newvolume.setOnClickListener {
        if (volumeKeyAdjustEnabled()) showVolumeInputDialog()
    }

    // 「仅蓝牙」档（反馈 #460）：耳机插上/拔掉要当场重算。不重算的话，拔掉耳机那一刻
    // 「该不该出声」的判断还停在旧状态上——正是这个档位想避免的外放。
    audioDeviceCallback = BluetoothOutput.watch(this) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) applyVolumeGain()
        }
    }
    applyVolumeGain()
}

/** 面板上的百分比文案。先内联，等文案统一进 strings.xml 后再换资源。 */
private fun PlayerActivity.volumePercentText(percent: Int): CharSequence = UiText.fmt(UiText.of("%1\$s%%"), percent)

/** 直接写入目标档位，避免静音起播时先恢复原来的大音量。 */
internal fun PlayerActivity.setSwipeVolume(target: Int): Int {
    val manager = checkNotNull(audioManager)
    manager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
    val actual = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
    if (actual > 0 && target > 0) {
        if (mutedSystemVolume >= 0) {
            mutedSystemVolume = -1
            MediaVolumeRestorer.clear()
        }
        volumeTouchedByUser = true
        if (PlayerVolumePolicy.isMuted(volumeGainPercent)) {
            volumeGainPercent = PlayerVolumePolicy.DEFAULT_PERCENT
            applyVolumeGain()
            syncVolumePanel()
        }
    }
    syncExternalAudioPlayback()
    return actual
}

/** 把 [volumeGainPercent] 同步到滑条/文字（打开面板、静音救回、初始化都走这里）。 */
private fun PlayerActivity.syncVolumePanel() {
    if (!hasBound_seekbar_volume) return
    seekbar_volume.progress = volumeGainPercent
    text_newvolume.text = volumePercentText(volumeGainPercent)
}

/**
 * 把百分比增益同时打到两路音频上。
 *
 * ijk 的 `setVolume` 是解码后的采样级线性乘算（0.0~1.0），与系统媒体音量是两层：
 * 系统音量决定整机声音大小，这里决定播放器自己的输出电平，最终是两者相乘。它只对**当前播放器实例**
 * 生效：换清晰度/切 P/出错重试都会重建 IjkMediaPlayer（见 [retryAfterPlayerError]），所以
 * onPrepared 里必须再调一次（见 [onPrepared] 末尾）。
 * 本地 DASH 视频还会额外起一条 `android.media.MediaPlayer` 外部音轨（见 [initAudioTrack]），
 * 那条也要一起调，否则会出现「视频有声、音轨没声」的一半静音。
 */
internal fun PlayerActivity.applyVolumeGain() {
    // 声音输出档（反馈 #460）：静音 / 仅蓝牙未连接时下发 0，但 volumeGainPercent 这个
    // 「用户意图」不动——切回正常档要能原样恢复。
    val percent = PlaybackVolumeMode.effectivePercent(this, volumeGainPercent)
    val gain = PlayerVolumePolicy.percentToGain(percent)
    try {
        ijkPlayer?.setVolume(gain, gain)
    } catch (e: Exception) {
        Logu.e("无极调音", "设置播放器增益失败：${e.message}")
    }
    try {
        audioPlayer?.setVolume(gain, gain)
    } catch (e: Exception) {
        Logu.e("无极调音", "设置外部音轨增益失败：${e.message}")
    }
    // 增益变了，外挂音轨该起还是该停也跟着变（静音 → 暂停；解静音 → 对齐后起播）
    syncExternalAudioPlayback()
}

/**
 * 此刻用户是否听不见：软件增益 0% **或** 系统媒体音量为 0。
 *
 * 判据在 [AudioSeekVolumePolicy.isSilent]，这里只负责取数。取不到系统音量
 * （`audioManager` 还没初始化/异常）时按"不静音"处理（传 [Int.MAX_VALUE]），
 * 免得因为一次读失败把外挂音轨永久停掉。
 */
internal fun PlayerActivity.isAudiblySilent(): Boolean {
    val systemVolume = try {
        audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: Int.MAX_VALUE
    } catch (e: Exception) {
        Int.MAX_VALUE
    }
    // 同样要看声音输出档：静音档下软件增益可能还是 60%，但此刻一个字都听不见
    return AudioSeekVolumePolicy.isSilent(PlaybackVolumeMode.effectivePercent(this, volumeGainPercent), systemVolume)
}

/**
 * #41：把外挂音轨的**播放/暂停状态**校正到"该不该出声"上。
 *
 * 不变式：外挂音轨只在「真的能听见」且「视频在播」时运行；静音时直接暂停。
 * 这样在静音状态下拖进度条，`audioPlayer.seekTo` 落在一个暂停的播放器上，
 * 不存在"seek 时重建输出缓冲、音量被重置回 1.0 而漏出一声"的窗口。
 *
 * 幂等，可以在 250ms 定时器里每轮调；状态已经一致时什么都不做。
 */
internal fun PlayerActivity.syncExternalAudioPlayback() {
    val player = audioPlayer ?: return
    val action = AudioSeekVolumePolicy.actionFor(
        silent = isAudiblySilent(),
        // 外放提醒弹窗挂起期间（反馈 #501）外挂音轨同样不许起播。
        playbackWanted = isPlaying && isPrepared && !awaitingSpeakerConfirm,
        audioRunning = externalAudioRunning
    )
    when (action) {
        AudioSeekVolumePolicy.AudioAction.PAUSE -> {
            try {
                player.pause()
                externalAudioRunning = false
                Logu.d("AudioTrack", "静音，暂停外部音轨")
            } catch (e: Exception) {
                Logu.e("AudioTrack", "暂停外部音轨失败：${e.message}")
            }
        }
        AudioSeekVolumePolicy.AudioAction.START -> {
            try {
                // 静音期间音轨停着、视频在走，位置早已落后：先对齐再起播，否则解静音后
                // 先放出半秒旧声音、再被漂移校正拽回去（听感是"解开静音先乱一下"）。
                if (AudioSeekVolumePolicy.shouldResyncBeforeStart(player.currentPosition, video_now)) {
                    player.seekTo(video_now)
                    Logu.d("AudioTrack", "起播前对齐音轨到 $video_now")
                }
                player.start()
                externalAudioRunning = true
                applySpeedToExternalAudio(currentSpeed)
                // 刚 seek/起播，压住 800ms 漂移校正窗口（与 seekToVideo 同一个常量）
                audioResyncSuppressMs = android.os.SystemClock.elapsedRealtime() + AUDIO_RESYNC_COOLDOWN_MS
                Logu.d("AudioTrack", "恢复外部音轨")
            } catch (e: Exception) {
                Logu.e("AudioTrack", "恢复外部音轨失败：${e.message}")
            }
        }
        AudioSeekVolumePolicy.AudioAction.NONE -> Unit
    }
}

/** 落盘当前百分比。拖动过程中不写，松手/关闭面板时各写一次。 */
internal fun PlayerActivity.persistVolumeGain() {
    // 静音起播压出来的 0% 不是用户的选择：他没动过调音就不许写存档，
    // 否则「这一次静音」会变成「以后每次播放都静音」
    if (!SilentPlayPolicy.shouldPersistGain(silentStart, volumeTouchedByUser)) {
        audioDiagLog("gain-skipped")
        return
    }
    // 完全静音档下不落盘（反馈 #460）：这时下发的是 0%，把 0 存进去等于把用户原来的
    // 增益抹掉，切回「正常」就再也没声了。静音只是「现在不出声」，不是「音量是 0」。
    if (PlaybackVolumeMode.isSilenced(this)) return
    PlayerVolumeStore.storePercent(volumeGainPercent)
    audioDiagLog("gain-saved")
}

/** 静音起播只提示一次：告知用户从长按音量按钮调回声音。 */
internal fun PlayerActivity.showSilentStartHintIfNeeded() {
    if (!silentStart || silentHintShown || !hasBound_text_volume) return
    silentHintShown = true
    text_volume.visibility = View.VISIBLE
    text_volume.text = UiText.of("静音播放中，长按音量按钮可调节")
    applyVolumeHintOffset()
    text_volume.removeCallbacks(hideVolume)
    text_volume.postDelayed(hideVolume, 4000)
}

/** 未连耳机外放提醒（反馈 #501）：在首次准备就绪且即将出声前拦截，供用户三选一。 */
internal fun PlayerActivity.showSpeakerWarnDialog(audioState: AudioOutputDetector.AudioState) {
    if (destroyed || isFinishing) return
    runCatching { speakerWarnDialog?.dismiss() }
    val pct = SpeakerWarnPolicy.volumePercentOrNull(audioState.systemVolume, audioState.systemVolumeMax)
    val message = if (pct != null) {
        getString(R.string.dialog_speaker_warn_message_vol, pct)
    } else {
        getString(R.string.dialog_speaker_warn_message)
    }
    val items = listOf(
        getString(R.string.dialog_speaker_warn_mute),
        getString(R.string.dialog_speaker_warn_continue),
        getString(R.string.dialog_speaker_warn_cancel)
    )
    var picked = false
    val dialog = TerminalDialog.actionList(
        this,
        getString(R.string.dialog_speaker_warn_title),
        message,
        items
    ) { index ->
        picked = true
        awaitingSpeakerConfirm = false
        speakerWarnDialog = null
        if (destroyed || isFinishing) return@actionList
        when (SpeakerWarnPolicy.choiceAt(index)) {
            SpeakerWarnPolicy.Choice.MUTE_PLAY -> {
                silentStart = true
                volumeGainPercent = beginSilentStart()
                syncVolumePanel()
                applyVolumeGain()
                showSilentStartHintIfNeeded()
                if (isLiveMode || hasDanmaku) danmakuManager?.start(video_now.toLong())
                playerResume()
            }
            SpeakerWarnPolicy.Choice.CONTINUE -> {
                if (isLiveMode || hasDanmaku) danmakuManager?.start(video_now.toLong())
                playerResume()
            }
            SpeakerWarnPolicy.Choice.CANCEL -> finish()
        }
    }
    dialog.setOnCancelListener {
        if (!picked) {
            awaitingSpeakerConfirm = false
            speakerWarnDialog = null
            if (!destroyed && !isFinishing) finish()
        }
    }
    speakerWarnDialog = dialog
    dialog.show()
}

/**
 * 长按音量 +/- 打开无极调音滑条。
 *
 * 短按仍调系统音量（见 [changeVolume]）。面板不会常驻：4s 无操作或松手 1.2s 后收起，
 * 手表屏幕小，弹层挡画面。
 */
internal fun PlayerActivity.showVolumePanel() {
    if (destroyed || !hasBound_layout_volume) return
    syncVolumePanel()
    layout_volume.visibility = View.VISIBLE
    layout_volume.removeCallbacks(hideVolumePanel)
    layout_volume.postDelayed(hideVolumePanel, VOLUME_PANEL_AUTO_HIDE_MS)
    // 「调音时暂停视频」（设置项，默认开）：面板挡着画面、片子还在走，用户在动态的声音里
    // 根本听不准这一档和上一档的差别。恢复统一放在收起面板时（见 hideVolumePanelNow）。
    if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_VOLUME_PAUSE_VIDEO, true) &&
        !pausedByVolumePanel && isPlaying
    ) {
        pausedByVolumePanel = true
        playerPause()
    }
    autohideReset()
}

internal fun PlayerActivity.hideVolumePanelNow() {
    if (!hasBound_layout_volume) return
    layout_volume.removeCallbacks(hideVolumePanel)
    layout_volume.visibility = View.GONE
    persistVolumeGain()
    // 为听准音量而暂停的，收起面板就把播放还回去；页面已销毁时不能再碰播放器
    if (pausedByVolumePanel) {
        pausedByVolumePanel = false
        if (!destroyed) playerResume()
    }
}

/** 调音面板此刻是否开着：按键微调只在这时接管音量键。 */
private fun PlayerActivity.isVolumePanelVisible(): Boolean = hasBound_layout_volume && layout_volume.visibility == View.VISIBLE

/** 设置项「调音支持按键/数值微调」是否打开（默认开）。 */
private fun PlayerActivity.volumeKeyAdjustEnabled(): Boolean = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_VOLUME_KEY_ADJUST, true)

/**
 * 静音起播：按设置里的「静音播放方式」决定这一次怎么静音，返回本次该用的软件增益。
 *
 * - 无极调音置零（默认）：增益压到 0%，系统音量不动 —— 只静本应用，退出播放页无需还原。
 * - 系统音量置零：把整机媒体音量压到 0 —— 连外挂音轨、系统提示音一起静。原值记在
 *   [MediaVolumeRestorer]，离开本页还原，进程被杀由启动兜底。
 * - 置零失败（部分机型/专注模式会拒绝写音量）退回软件增益，不让「静音播放」变成没反应。
 */
private fun PlayerActivity.beginSilentStart(): Int {
    val mode = SilentPlayPolicy.normalizeMode(
        SharedPreferencesUtil.getString(SettingsKeys.PLAYER_MUTE_MODE, SilentPlayPolicy.DEFAULT_MODE)
    )
    if (mode == SilentPlayPolicy.MODE_SYSTEM && muteSystemVolumeForStart()) {
        // 系统音量已经归零，增益就保持存档值：退出时还原音量即为「原样还回去」
        return PlayerVolumeStore.loadPercent()
    }
    return SilentPlayPolicy.SILENT_PERCENT
}

/** 把整机媒体音量置零；成功时记下原值待还原，失败由调用方退回软件增益。 */
private fun PlayerActivity.muteSystemVolumeForStart(): Boolean {
    val manager = audioManager ?: return false
    return try {
        val saved = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
        manager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        mutedSystemVolume = saved
        // 置零成功之后才记：反过来的顺序（参考实现）会让一次失败的置零留下「该还原」
        // 的记录，退出时反而去改用户的音量
        MediaVolumeRestorer.remember(saved)
        Logu.d("静音播放", "系统媒体音量置零，原值 $saved")
        true
    } catch (t: Throwable) {
        Logu.e("静音播放", "系统媒体音量置零失败，退回软件增益：${t.message}")
        mutedSystemVolume = -1
        false
    }
}

/**
 * 还原被「静音播放」置零的系统媒体音量。
 *
 * 调用点三个：离开播放页（onDestroy）、用户自己动了音量（放弃接管）、启动兜底
 * （见 [MediaVolumeRestorer.restoreIfPending]）。
 *
 * @param dropOnFailure 写失败时是否也把落盘记录丢掉：用户已接手音量时丢（否则下次启动
 *   会突然改他的音量），正常退出时留（下次启动还能再试一次）。
 */
internal fun PlayerActivity.restoreMutedSystemVolume(dropOnFailure: Boolean = false) {
    val target = mutedSystemVolume
    if (target < 0) return
    mutedSystemVolume = -1
    val restored = try {
        audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        true
    } catch (t: Throwable) {
        Logu.e("静音播放", "系统媒体音量还原失败：${t.message}")
        false
    }
    if (restored) {
        MediaVolumeRestorer.clear()
        Logu.d("静音播放", "系统媒体音量还原到 $target")
    } else if (dropOnFailure) {
        MediaVolumeRestorer.clear()
    }
}

/**
 * 音量键微调软件增益（±1%）。返回 true = 按键已被消费，不再交给系统去改系统音量。
 *
 * 只在「调音面板开着 + 设置项打开」时接管：面板没开时音量键保持老行为（短按调系统音量、
 * 长按弹面板），手表上盲按音量键的肌肉记忆不能破。
 */
internal fun PlayerActivity.adjustGainByKey(keyCode: Int): Boolean {
    if (!isVolumePanelVisible() || !volumeKeyAdjustEnabled()) return false
    val step = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP -> PlayerVolumePolicy.FINE_STEP_PERCENT
        KeyEvent.KEYCODE_VOLUME_DOWN -> -PlayerVolumePolicy.FINE_STEP_PERCENT
        else -> return false
    }
    // 静音播放置零的系统音量先还回去，否则按「音量+」也听不见
    restoreMutedSystemVolume(dropOnFailure = true)
    volumeTouchedByUser = true
    volumeGainPercent = PlayerVolumePolicy.clampPercent(volumeGainPercent + step)
    applyVolumeGain()
    persistVolumeGain()
    syncVolumePanel()
    layout_volume.removeCallbacks(hideVolumePanel)
    layout_volume.postDelayed(hideVolumePanel, VOLUME_PANEL_AUTO_HIDE_MS)
    autohideReset()
    return true
}

/**
 * 点面板上的百分比直接输入 0~100。
 *
 * 复用 [TerminalDialog.input]：主题色、数字键盘、按钮位置这些它已经统一处理过，
 * 不必在这里再写一个一次性的输入弹窗。
 */
private fun PlayerActivity.showVolumeInputDialog() {
    if (destroyed) return
    TerminalDialog.input(
        this,
        title = UiText.of("无极调音"),
        hint = getString(R.string.text_player_volume_input_hint),
        initialText = volumeGainPercent.toString(),
        maxLength = 3,
        digitsOnly = true,
        confirmText = UiText.of("确定"),
        cancelText = UiText.of("取消"),
        // 解析失败不关窗、不丢已输入的文本（界面一致性审查 D10）
        validate = { text ->
            if (text.toIntOrNull() == null) UiText.of("请输入 0~100 的数值") else null
        }
    ) { text ->
        val percent = text.toIntOrNull() ?: return@input
        // 用户亲手写的数：静音起播的 0% 从此作废，按他的意思落盘
        restoreMutedSystemVolume(dropOnFailure = true)
        volumeTouchedByUser = true
        volumeGainPercent = PlayerVolumePolicy.clampPercent(percent)
        applyVolumeGain()
        persistVolumeGain()
        syncVolumePanel()
    }.show()
}

private fun PlayerActivity.audioDiagOn(): Boolean = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_INTERACTION_DEBUG, false)

/** 读输出设备类型；API 23 以下没有 getDevices，给空表（诊断行里显示成 —）。 */
private fun PlayerActivity.audioDiagOutputTypes(): List<Int> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return emptyList()
    return try {
        val manager = audioManager ?: return emptyList()
        manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
    } catch (e: Exception) {
        // 个别 ROM 的 AudioManager 会抛异常，读不到就记一条，不能影响播放
        Logu.w("audio_diag", "读取输出设备失败：${e.message}")
        emptyList()
    }
}

private fun PlayerActivity.audioDiagSnapshot(): PlayerAudioDiagnostics.Snapshot {
    val systemVolume = try {
        audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
    } catch (e: Exception) {
        -1
    }
    val systemVolumeMax = try {
        audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: -1
    } catch (e: Exception) {
        -1
    }
    return PlayerAudioDiagnostics.Snapshot(
        gainPercent = volumeGainPercent,
        systemVolume = systemVolume,
        systemVolumeMax = systemVolumeMax,
        audioFocus = hasAudioFocus,
        audioOnly = isAudioOnlyMode,
        externalTrack = audioPlayer != null,
        outputTypes = audioDiagOutputTypes(),
    )
}

/** 打一条音频现场。开关没开时一次 SharedPreferences 读取就返回。 */
internal fun PlayerActivity.audioDiagLog(reason: String) {
    if (!audioDiagOn()) return
    try {
        Logu.i("audio_diag", PlayerAudioDiagnostics.line(reason, audioDiagSnapshot()))
    } catch (e: Exception) {
        Logu.w("audio_diag", "音频诊断记录失败：${e.message}")
    }
}

/** 先摘引用再释放，防止重载覆盖引用后，旧音频播放器失联且继续出声。 */
internal fun PlayerActivity.releaseAudioTrack() {
    val previous = audioPlayer
    audioPlayer = null
    externalAudioRunning = false
    externalAudioSpeedApplied = false
    try {
        previous?.release()
    } catch (e: Exception) {
        Logu.e("AudioTrack", "释放外部音轨失败：${e.message}")
    }
}

/**
 * 把倍速同步到外挂的 MediaPlayer（Android 6.0+ 的 PlaybackParams）。
 *
 * 主播放器（纯视频流）的 [IjkMediaPlayer.setSpeed] 与这里的音频变速是两路，必须同时下发；
 * 只改一路就会「声音先跑/视频先跑」，这正是反馈 #231 报的倍速不同步。外挂音轨暂停/静音时
 * 先记下倍速，等 [syncExternalAudioPlayback] 恢复起播时再下发，避免 setPlaybackParams 意外起播。
 *
 * @return true 表示已下发或延后到起播时下发；false 表示当前系统/设备不支持，已回退为锁定 1x。
 */
internal fun PlayerActivity.applySpeedToExternalAudio(speed: Float): Boolean {
    val player = audioPlayer ?: return true
    // 已锁定 1x（旧系统或不支持变速的设备）：只放行 1x，非 1x 必须拒绝，视频路也不能先跑。
    if (externalAudioSpeedLocked) return abs(speed - 1.0f) < 0.001f
    if (!PlayerExternalAudioSpeedPolicy.supportsPlaybackParams(Build.VERSION.SDK_INT)) {
        lockSpeedForExternalAudio()
        return false
    }
    if (!externalAudioRunning) return true
    val neutral = abs(speed - 1.0f) < 0.001f
    if (neutral && !externalAudioSpeedApplied) return true
    return try {
        player.playbackParams = PlaybackParams().setSpeed(speed).setPitch(1.0f)
        externalAudioSpeedApplied = !neutral
        Logu.d("AudioTrack", "外部音轨倍速=$speed")
        true
    } catch (e: Exception) {
        Logu.e("AudioTrack", "外部音轨倍速=$speed 下发失败，回退 1 倍速：${e.message}")
        try {
            player.playbackParams = PlaybackParams().setSpeed(1.0f).setPitch(1.0f)
        } catch (_: Exception) {
        }
        externalAudioSpeedApplied = false
        lockSpeedForExternalAudio()
        false
    }
}

/**
 * 反馈 #231：Android 6.0 以下没有 PlaybackParams，或设备拒绝外挂音轨变速时，把倍速锁在 1x。
 *
 * **必须在外部音轨起播之后调用**：onPrepared 里先套了「默认倍速 / 本次会话的倍速」，
 * 提前锁会被它盖回去。锁的动作只是把滑条按回 1x 档再重新应用——走 [applySpeedFromSeekbar]
 * 而不是直接 setSpeed(1f)，是为了让提示文字、弹幕速度与播放器三者一致（本来就一起改的）。
 */
private fun PlayerActivity.lockSpeedForExternalAudio() {
    // 外挂音轨被迫固定 1x 时，3X 锁定已无法成立：先收掉底部胶囊，并优先把锁定前的倍速
    // 留给外部音轨解锁后恢复（此时 currentSpeed 可能还是刚应用上的 3X）。
    val speedLockRestore = releaseSpeedLockForExternalAudio()
    externalAudioSpeedLocked = true
    externalAudioSpeedApplied = false
    // 反馈 #287：判的是真值不是下标——自定义 1.02 之类也要被按回 1x 并记住。
    if (abs(currentSpeed - 1.0f) > 0.001f || speedLockRestore != null) {
        if (speedBeforeExternalAudioLock < 0f) {
            speedBeforeExternalAudioLock = speedLockRestore ?: currentSpeed
        }
        seekbar_speed.progress = speedNormalIndex
        applySpeedFromSeekbar()
    }
    if (!externalAudioSpeedHintShown) {
        externalAudioSpeedHintShown = true
        MsgUtil.showMsg(UiText.of(getString(R.string.msg_player_external_audio_speed_locked)))
    }
    Logu.d("AudioTrack", "外挂音轨不支持倍速，已锁定 1 倍速")
}

/**
 * 解除上面的锁定，并把锁之前用户选的倍速还回去。
 *
 * 不把这段并进 [releaseAudioTrack]：那个方法在 onDestroy 里也会走，那时再回头调
 * [applySpeedFromSeekbar] 会去碰正在释放的播放器。调用点都是「下一次要重新判定」的地方。
 */
internal fun PlayerActivity.unlockExternalAudioSpeed() {
    if (!externalAudioSpeedLocked) return
    externalAudioSpeedLocked = false
    val restore = speedBeforeExternalAudioLock
    speedBeforeExternalAudioLock = -1f
    if (restore > 0f && abs(restore - currentSpeed) > 0.001f) {
        seekbar_speed.progress = PlayerSpeedPolicy.nearestIndex(restore, speed_values)
        applySpeed(restore)
    }
}

/**
 * 主播放器已解析媒体后，确认主文件没有音轨才使用外部音频。
 * 直接使用 IJK 的轨道元数据，不再额外打开文件扫描，也不删除任何缓存文件。
 */
internal fun PlayerActivity.initAudioTrack(mediaPlayer: IMediaPlayer) {
    releaseAudioTrack()
    // 反馈 #231：每次重建都重新判定。这一份可能是单文件（能倍速），也可能换了文件、
    // 内置音轨重新出现——先解锁并把用户原来的倍速还回去，确认真要外挂音轨时再锁。
    unlockExternalAudioSpeed()
    val url = audioTrackUrl?.takeIf { it.isNotBlank() } ?: return
    val audioFile = File(url)
    val fileUsable = audioFile.isFile && audioFile.canRead() && audioFile.length() > 0L
    val tracks = if (!isOnlineVideo && !isLiveMode && fileUsable) {
        try {
            mediaPlayer.trackInfo?.map { track ->
                when (track.trackType) {
                    ITrackInfo.MEDIA_TRACK_TYPE_AUDIO -> LocalAudioTrackPolicy.TrackKind.AUDIO
                    ITrackInfo.MEDIA_TRACK_TYPE_VIDEO -> LocalAudioTrackPolicy.TrackKind.VIDEO
                    else -> LocalAudioTrackPolicy.TrackKind.OTHER
                }
            }
        } catch (e: Exception) {
            Logu.e("AudioTrack", "读取主文件音轨失败：${e.message}")
            null
        }
    } else null
    val selection = LocalAudioTrackPolicy.select(
        mainIsLocal = !isOnlineVideo && !isLiveMode,
        externalFileUsable = fileUsable,
        embeddedAudio = LocalAudioTrackPolicy.embeddedAudio(tracks)
    )
    Logu.d("AudioTrack", "主文件轨道=$tracks，外部文件可用=$fileUsable，选择=$selection")
    when (selection) {
        LocalAudioTrackPolicy.Selection.MAIN_ONLY -> {
            Logu.d("AudioTrack", "使用主文件音轨，不启动外部音频")
            return
        }
        LocalAudioTrackPolicy.Selection.UNKNOWN -> {
            Logu.e("AudioTrack", "主文件音轨未知，已阻止启动第二路音频")
            MsgUtil.showMsg(UiText.of("无法确认本地音轨，暂未启用外部音频"))
            return
        }
        LocalAudioTrackPolicy.Selection.EXTERNAL -> Unit
    }
    // 创建后立即保存引用：setDataSource/prepare 抛异常时也能释放新实例。
    try {
        val player = android.media.MediaPlayer()
        audioPlayer = player
        val gain = PlayerVolumePolicy.percentToGain(
            PlaybackVolumeMode.effectivePercent(this, volumeGainPercent)
        )
        // #41：**必须在 prepare/start 之前**把增益打上去。新建的 MediaPlayer 默认音量是 1.0，
        // 旧写法先 start() 再等 onPrepared 末尾的 applyVolumeGain()，这一段窗口里
        // 静音用户会听到一下声音（真实反馈就是"拖完响一小会"的同类窗口）。
        player.setVolume(gain, gain)
        player.setOnErrorListener { failedPlayer, what, extra ->
            if (audioPlayer === failedPlayer) {
                Logu.e("AudioTrack", "外部音频播放失败：$what/$extra")
                releaseAudioTrack()
                // 没有外挂音轨了就不该再锁 1x（反馈 #231）
                unlockExternalAudioSpeed()
                if (!destroyed) MsgUtil.showMsg(UiText.of("本地音频播放失败，请重新载入"))
            }
            true
        }
        player.setDataSource(url)
        player.prepare()
        if (isPrepared) player.seekTo(video_now)
        player.isLooping = false
        // #41：静音（软件增益 0% 或系统媒体音量 0）时不要起播——外挂音轨静音期间保持暂停，
        // seek 就没有机会漏出声音；解除静音由 syncExternalAudioPlayback() 对齐位置后起播。
        if (isPlaying && !isAudiblySilent()) {
            player.start()
            externalAudioRunning = true
        }
        Logu.d("AudioTrack", "已启用唯一的外部音频轨道，增益=$gain，静音=${isAudiblySilent()}")
        // 反馈 #231：外挂音轨是第二路 MediaPlayer，倍速必须同步下发；不支持的设备才锁 1x。
        // 放在这里而不是函数开头：此刻 onPrepared 的默认倍速已经套过，和视频路一起改才不会又被盖掉。
        applySpeedToExternalAudio(currentSpeed)
    } catch (e: Exception) {
        Logu.e("AudioTrack", "音频轨道初始化失败: ${e.message}")
        releaseAudioTrack()
    }
    audioDiagLog("audio-track")
}

internal fun PlayerActivity.toggleAudioOnlyMode() {
    batteryUi.hideBanner()
    autoAudioOnlyForBackground = false
    switchAudioOnlyModeInternal(targetAudioOnly = !isAudioOnlyMode, persistLastPref = true, silent = false)
}

internal fun PlayerActivity.switchAudioOnlyModeInternal(
    targetAudioOnly: Boolean,
    persistLastPref: Boolean,
    silent: Boolean
) {
    if (isAudioOnlyMode == targetAudioOnly) return
    val oldMode = isAudioOnlyMode
    isAudioOnlyMode = targetAudioOnly
    // 「播放默认值 → 听视频模式 = 沿用上次」的记录位；切换失败会在下面 catch 里回滚
    if (persistLastPref) {
        SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_LAST_AUDIO_ONLY, isAudioOnlyMode)
    }

    if (isPrepared && ijkPlayer != null) {
        // 重建前的续播位置由 video_now 提供（与 retryAfterPlayerError 同一口径），
        // 不读 ijkPlayer.currentPosition：那是取 native 锁的 JNI 调用，主线程调它有卡死风险
        val currentPosition = video_now.toLong()

        if (!silent) {
            MsgUtil.showMsg(if (isAudioOnlyMode) UiText.of("正在切换到听视频模式...") else UiText.of("正在切换到普通模式..."))
        }

        CenterThreadPool.run {
            try {
                runOnUiThread {
                    if (hasDanmaku && mDanmakuView != null) mDanmakuView!!.pause()
                    danmakuPausedForBackground = false
                    // 顺序要求：先把状态标志摘掉，再 release，最后置空引用。
                    // 若反过来（先 release 再摘 isPrepared），release 与下面 Thread.sleep 之间的窗口里，
                    // 弹幕渲染线程仍会认为播放器可用而 deref 已释放的 native 实例；
                    // 置空引用则是为了任何后续误用立刻暴露成 NPE / null 判断，而不是 use-after-release。
                    isPrepared = false
                    isPlaying = false
                    isBuffering = false
                    syncKeepScreenOn()
                    releaseAudioTrack()
                    // 先断开回环代理，再让 native 收尾，避免 release 等一条仍挂着的上游读。
                    closeHttpProxy()
                    if (ijkPlayer != null) {
                        ijkPlayer!!.stop()
                        ijkPlayer!!.release()
                        ijkPlayer = null
                    }

                    loading_info.visibility = View.VISIBLE
                    anim_loading!!.start()
                    loading_text0.text = if (isAudioOnlyMode) UiText.of("切换到听视频模式") else UiText.of("切换到普通模式")

                    updateAudioOnlyButton()
                    updateAudioOnlyUI()
                }

                Thread.sleep(100)

                runOnUiThread {
                    // 本方法前半段在 CenterThreadPool 线程上 sleep(100ms)，期间用户可能已经退出页面：
                    // onDestroy 已置 destroyed=true 并 release/置空 ijkPlayer，此处若无守卫就会重建出一个
                    // 永不释放的 native 播放器（泄漏，且 surface 已销毁时可能直接崩）。
                    if (destroyed || isFinishing()) return@runOnUiThread
                    // 原生库不可用时 helper 自己提示并 finish，这里只需停下重建
                    ijkPlayer = createIjkPlayerOrBail() ?: return@runOnUiThread
                    pendingInternalResumeMs = currentPosition
                    progress_history = currentPosition
                    setDisplay()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!silent) MsgUtil.showMsg(UiText.of("切换失败，请重试"))
                    isAudioOnlyMode = oldMode
                    // 切换失败就不该污染「沿用上次」的记录
                    if (persistLastPref) {
                        SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_LAST_AUDIO_ONLY, oldMode)
                    }
                    updateAudioOnlyButton()
                    updateAudioOnlyUI()
                    loading_info.visibility = View.GONE
                    anim_loading!!.stop()
                }
            }
        }
    } else {
        updateAudioOnlyButton()
        updateAudioOnlyUI()
        if (!silent) {
            MsgUtil.showMsg(if (isAudioOnlyMode) UiText.of("已切换到听视频模式") else UiText.of("已切换到普通模式"))
        }
        audioDiagLog("audio-only")
    }
}

internal fun PlayerActivity.updateAudioOnlyButton() {
    btn_audio_only.setImageResource(if (isAudioOnlyMode) R.drawable.icon_audio_only_on else R.drawable.icon_audio_only_off)
}

internal fun PlayerActivity.updateAudioOnlyUI() {
    runOnUiThread {
        if (isAudioOnlyMode) {
            text_speed.visibility = View.GONE
            btn_debug.visibility = View.GONE
            btn_danmaku.visibility = View.GONE
            layout_video.visibility = View.GONE
            layout_audio_only.visibility = View.VISIBLE
            mDanmakuView?.setVisibility(View.GONE)
            refreshAudioOnlyCard()
        } else {
            text_speed.visibility = if (!isLiveMode) View.VISIBLE else View.GONE
            updateDebugButtonVisibility()
            btn_danmaku.visibility = View.VISIBLE
            layout_video.visibility = View.VISIBLE
            layout_audio_only.visibility = View.GONE
            if (mDanmakuView != null && isDanmakuVisible) mDanmakuView!!.setVisibility(View.VISIBLE)
        }
        // 卡片出现/消失都要重算音量提示的位置（反馈 #426）
        applyVolumeHintOffset()
        // 听视频模式会把 layout_video 设成 GONE（此时捏合必然被监听器忽略），状态变化留一条
        zoomDiagTraceState("audio_only")
        syncKeepScreenOn()
    }
}

/**
 * 刷新「听视频」卡片的曲目名与出处（控制台反馈 #423）。
 *
 * 卡片原先只画 [playerTitleRaw]：缓存文件夹起播时它是「文件夹（虚拟合集）」，而 [updateAudioOnlyUI]
 * 只在模式切换时调，同模式内换条根本不会重画，于是名字一直停在文件夹名上。合集语境里曲目名在
 * [pagenames]（缓存文件夹与收藏夹虚拟合集都是这个形状），换条前 [currentPageIndex] 已写好。
 *
 * 副标题补出处：缓存文件夹传进来的 [rootTitle] 是**纯文件夹名**（见 LocalListActivity 的
 * `local_playlist_title`），要自己拼「（虚拟合集）」；收藏夹入口的 [rootTitle] 本来就带这个后缀，
 * 直接用，免得画成「xx（虚拟合集）（虚拟合集）」。
 */
internal fun PlayerActivity.refreshAudioOnlyCard() {
    if (!this.hasBound_text_audio_title) return
    val inCollection = localPlaylist != null || isVirtualCollectionMode
    val track = if (inCollection) {
        pagenames?.getOrNull(currentPageIndex)?.takeIf { it.isNotBlank() }
    } else {
        null
    }
    val title = (track ?: playerTitleRaw).takeIf { it.isNotBlank() }
    text_audio_title.text = if (title == null) UiText.of("听视频模式") else title
    val source = if (inCollection) rootTitle?.takeIf { it.isNotBlank() } else null
    text_audio_subtitle.text = when {
        source == null -> getString(R.string.text_activityplayer_08)
        localPlaylist != null -> getString(R.string.uitext_locallistactivity_035, source)
        else -> source
    }
}

/**
 * 纯音频模式下把系统音量提示挪到「听视频」卡片下方（控制台反馈 #426）。
 *
 * 提示 `text_volume` 是 `layout_centerInParent`，正好压在卡片中间那行副标题上，两者叠着读不出来。
 * 用户口径是卡片继续居中、只把提示下移，所以提示跟着卡片底边走：卡片半高 + 8dp 间距 + 提示半高。
 * 卡片刚被设成 VISIBLE 时还没量出高度，等一帧后再算；非纯音频模式归零，视频画面上的提示仍在正中。
 */
private fun PlayerActivity.applyVolumeHintOffset() {
    if (!this.hasBound_text_volume) return
    val hint = text_volume
    if (!isAudioOnlyMode) {
        hint.translationY = 0f
        return
    }
    val card = findViewById<View>(R.id.audio_only_card) ?: return
    val density = resources.displayMetrics.density
    val gap = 8f * density
    val fallbackCardHalf = 36f * density
    val fallbackHintHalf = 10f * density
    val parent = hint.parent as? View
    // 别让提示掉进底部控制条：最远到屏幕半高再收 56dp
    val maxOffset = if (parent != null && parent.height > 0) {
        (parent.height / 2f - 56f * density).coerceAtLeast(0f)
    } else {
        fallbackCardHalf + gap + fallbackHintHalf
    }
    val place = {
        val cardHalf = if (card.height > 0) card.height / 2f else fallbackCardHalf
        val hintHalf = if (hint.height > 0) hint.height / 2f else fallbackHintHalf
        hint.translationY = (cardHalf + gap + hintHalf).coerceAtMost(maxOffset)
    }
    if (card.height > 0) place() else card.post { place() }
}
