package com.RobinNotBad.BiliClient.activity.player

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.player.PlayerButtons
import com.RobinNotBad.BiliClient.player.PlayerSeekStepPolicy
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppThemeStore
import com.RobinNotBad.BiliClient.ui.appearance.theme.HudState
import com.RobinNotBad.BiliClient.ui.appearance.theme.PlayerHudContract
import com.RobinNotBad.BiliClient.ui.appearance.theme.PlayerThemeHud
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeCrownSteps
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeHardwareInput
import com.RobinNotBad.BiliClient.ui.appearance.theme.themeSeekTarget
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 普通播放器的主题状态随页面实例生灭，不影响原生播放、解码和设置。 */
internal class PlayerThemeBindingState {
    val themeCrownSteps = ThemeCrownSteps()
    var pendingThemeCrown: Runnable? = null
    var hudStoreRevision = -1
    var pendingHudVariantCheck = false
    var hudForeground = false
}

internal fun PlayerActivity.installThemeHud() {
    // Render & validate before touching native chrome; the Surface, seek pipeline, subtitles, dialogs
    // and lock overlay stay in their original containers. A theme never sees a media or permission API.
    themeBindings.hudStoreRevision = AppThemeStore.storeRevision()
    var statusExpires = 0L
    var clockLabel = ""
    var batteryLabel = ""
    val hud = try {
        PlayerThemeHud.create(this, {
            // Pointer motion may refresh the preview many times per second. Never query system services per move.
            val now = android.os.SystemClock.elapsedRealtime()
            if (now >= statusExpires) {
                statusExpires = now + 1000L
                clockLabel = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date())
                val percent = if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_SHOW_BATTERY, true))
                    batteryUi.currentBatteryPercent() else -1
                batteryLabel = if (percent in 0..100) "$percent%" else ""
            }
            HudState(video_now.toLong(), video_all.toLong(), isPlaying, isPrepared, videoTitle.orEmpty(), clockLabel, batteryLabel, cid)
        }, this::runThemePlayerAction, { target ->
            PlayerHudContract.clampedSeek(target, video_all.toLong(), isPrepared && !destroyed && !isFinishing && !isLiveMode,
                PlayerLockPolicy.isLocked(lockPhase))?.let { seekToPosition(it, true) }
        }, this::themePlayerActionAvailable, this::autohideReset, this::restoreStockHud) {
            themeBindings.pendingHudVariantCheck = true
            reloadThemeHudIfChanged()
        }
    } catch (_: Exception) { null } ?: return
    val root = findViewById<ViewGroup>(R.id.root_layout)
    val stock = listOfNotNull(layout_top, findViewById<View>(R.id.bottom_control), right_control,
        text_progress, text_online, left_control, btn_debug, newPlayerUi?.themeHudStockLayer())
        .filter { it.parent === root || it.parent === layout_control }
    if (hud.mount(layout_control, stock, lock_overlay)) themeHud = hud
}

private fun PlayerActivity.themePlayerActionAvailable(action: String): Boolean {
    if (destroyed || isFinishing || PlayerLockPolicy.isLocked(lockPhase)) return false
    return when (action) {
        "@player/back", "@player/more", "@player/lock", "@player/fullscreen", "@player/time_display" -> true
        "@player/sleep_timer" -> isPrepared && hasBound_btn_sleep_timer && hasBound_layout_card_bg && layout_card_bg.visibility != View.VISIBLE
        "@player/subtitles" -> isPrepared && slotAvailableFor(PlayerButtons.SUBTITLE)
        "@player/rotate" -> isPrepared && !isAudioOnlyMode
        "@player/toggle" -> isPrepared || playerError
        "@player/seek_back", "@player/seek_forward" -> isPrepared && !isLiveMode && video_all > 0
        "@player/quality" -> isPrepared && slotAvailableFor(PlayerButtons.QUALITY) && !qnStrList.isNullOrEmpty()
        "@player/danmaku" -> isPrepared && hasDanmaku
        "@player/loop", "@player/speed" -> isPrepared && !isLiveMode
        "@player/volume_down", "@player/volume_up" -> true
        else -> false
    }
}

private fun PlayerActivity.runThemePlayerAction(action: String) {
    if (!themePlayerActionAvailable(action)) return
    when (action) {
        "@player/back" -> finish()
        "@player/toggle" -> controlVideo()
        "@player/seek_back" -> seekByStep(-PlayerSeekStepPolicy.load())
        "@player/seek_forward" -> seekByStep(PlayerSeekStepPolicy.load())
        "@player/lock" -> onLockButtonClick()
        "@player/danmaku" -> btn_danmaku.performClick()
        "@player/speed" -> text_speed.performClick()
        "@player/loop" -> btn_loop.performClick()
        "@player/quality" -> showQualitySelectorCard()
        "@player/sleep_timer" -> showSleepTimerCard() // open the native chooser; never start a timer on behalf of the theme
        "@player/subtitles" -> btn_subtitle.performClick()
        "@player/rotate" -> btn_rotate.performClick()
        "@player/volume_down" -> changeVolume(false)
        "@player/volume_up" -> changeVolume(true)
    }
}

/** Replace only the chrome on a foreground trial deadline or a returning settings edit. */
internal fun PlayerActivity.reloadThemeHudIfChanged() {
    if (!themeBindings.hudForeground || destroyed || isFinishing || preferStockHud || PlayerLockPolicy.isLocked(lockPhase)) return
    val revisionChanged = PlayerHudContract.shouldReload(themeBindings.hudStoreRevision, AppThemeStore.storeRevision(), false, false)
    if (!revisionChanged) {
        if (!themeBindings.pendingHudVariantCheck || themeHud?.handlingInput == true) return
        themeBindings.pendingHudVariantCheck = false
        if (themeHud?.variantStillCurrent?.invoke() != false) return
    }
    themeBindings.pendingHudVariantCheck = false
    val shown = themeHud?.shown ?: (layout_top.visibility == View.VISIBLE)
    themeHud?.unmount() // also discards a held dial; a rollback can never commit a seek
    themeHud = null
    installThemeHud()
    if (shown) showconImpl() else hidecon.run()
    themeHud?.setForeground(true)
}

internal fun PlayerActivity.restoreStockHud() {
    val hud = themeHud ?: return
    themeHud = null
    preferStockHud = true
    hud.unmount()
    showconImpl()
}

/**
 * 主题旋钮输入与已有播放器状态/输入手势协作。
 */
internal fun PlayerActivity.themeInputAvailable(): Boolean =
    themeBindings.hudForeground && !preferStockHud && !destroyed && !isFinishing &&
    isPrepared && !isLiveMode && !isLocalAudioFile && !isSeeking && themeHud?.handlingInput != true &&
    !PlayerLockPolicy.shouldBlockPlaybackInput(lockPhase) &&
    !(hasBound_layout_card_bg && layout_card_bg.visibility == View.VISIBLE)

internal fun PlayerActivity.cancelThemeCrown() {
    themeBindings.pendingThemeCrown?.let { mainHandler?.removeCallbacks(it) }
    themeBindings.pendingThemeCrown = null
    themeBindings.themeCrownSteps.reset()
}

private fun PlayerActivity.crownSeekReady() = themeInputAvailable() && video_all > 0 && ijkPlayer != null &&
    !com.RobinNotBad.BiliClient.ui.widget.RotaryEncoderSupport.isCompatMode() &&
    !OptionalFeatures.inputZoomEnabled(OptionalFeatures.INPUT_KIND_VIDEO)

private fun PlayerActivity.applyCrownTicks(ticks: Int, seconds: Int) {
    themeSeekTarget(video_now.toLong(), video_all.toLong(), ticks, seconds)?.let {
        seekToPosition(it, true)
        if (hasBound_layout_control) autohideReset()
    }
}

internal fun PlayerActivity.themeCrownSeek(event: MotionEvent): Boolean {
    val axis = ThemeHardwareInput.crownAxis(event) ?: return false
    // 用户已配置的表冠缩放优先，即使已到最大倍率也不把同一格解释成跳播。
    if (!crownSeekReady()) { cancelThemeCrown(); return false }
    val owner = ThemeHardwareInput.definition(this, "player.main")
    val seconds = owner?.hardwareInput?.playerSeekSeconds
    if (owner == null || seconds == null) { cancelThemeCrown(); return false }

    themeBindings.pendingThemeCrown?.let { mainHandler?.removeCallbacks(it) }
    themeBindings.pendingThemeCrown = null
    val ticks = themeBindings.themeCrownSteps.next(axis, event.eventTime, event.deviceId, "${owner.manifest.id}:$seconds:$aid:$cid")
    applyCrownTicks(ticks, seconds)
    val delay = themeBindings.themeCrownSteps.pendingDelay(android.os.SystemClock.uptimeMillis())
    if (delay != null) {
        val player = ijkPlayer
        val sourceCid = cid
        val sourceAid = aid
        val run = Runnable {
            themeBindings.pendingThemeCrown = null
            if (player !== ijkPlayer || sourceAid != aid || sourceCid != cid || !crownSeekReady() ||
                ThemeHardwareInput.definition(this, "player.main") !== owner) {
                themeBindings.themeCrownSteps.reset()
            } else {
                applyCrownTicks(themeBindings.themeCrownSteps.drain(android.os.SystemClock.uptimeMillis()), seconds)
            }
        }
        themeBindings.pendingThemeCrown = run
        mainHandler?.postDelayed(run, delay)
    }
    return true
}
