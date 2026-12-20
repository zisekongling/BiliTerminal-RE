package com.RobinNotBad.BiliClient.activity.player

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PorterDuff
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.view.View
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import com.RobinNotBad.BiliClient.player.PlayerStatusStrip
import com.RobinNotBad.BiliClient.player.BatteryAudioSavePolicy
import com.RobinNotBad.BiliClient.player.BatteryDisplayPolicy
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.widget.BatteryView
import com.RobinNotBad.BiliClient.util.BatteryLowPolicy
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.R

/** 电量广播、顶栏电量与低电切听提醒共用同一个生命周期。 */
internal class PlayerBatteryUi(
    private val activity: Activity,
    private val handler: () -> Handler?,
    private val destroyed: () -> Boolean,
    private val cardOpen: () -> Boolean,
    private val playback: () -> Playback,
    private val switchToAudioOnly: () -> Unit,
) {
    data class Playback(
        val audioOnly: Boolean,
        val localAudioFile: Boolean,
        val live: Boolean,
        val prepared: Boolean,
        val locked: Boolean,
    )

    private lateinit var batteryView: BatteryView
    private var batteryManager: BatteryManager? = null

    /** 「电量显示百分比」开关打开时顶替 [batteryView] 的文字控件，两者互斥。 */
    private lateinit var batteryPercentText: TextView

    /** 低电量切听视频提醒条（26.12.08）。 */
    private lateinit var batteryAudioBanner: LinearLayout
    private lateinit var batteryAudioBannerText: TextView
    private var batteryPromptedThisSession = false
    private var batteryReceiverRegistered = false
    private var lastBatteryIntent: Intent? = null
    private val hideBatteryBannerRunnable = Runnable { hideBanner() }
    private val batterySaveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null || destroyed()) return
            lastBatteryIntent = intent
            onBatteryChanged(intent)
        }
    }

    fun initManager() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP)
            batteryManager = activity.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    }

    fun bindDisplay() {
        batteryView = activity.findViewById(R.id.battery)
        batteryPercentText = activity.findViewById(R.id.battery_percent)
    }

    fun refreshFromLastBroadcast() {
        lastBatteryIntent?.let(::onBatteryChanged)
    }

    /**
     * 顶栏电量的唯一接线点：决定显示电池图标还是百分比数字，并刷新数值与配色。
     *
     * 「显示电量」关掉、或 API 21 以下取不到电量时两个控件都藏；「电量显示百分比」打开时电池图标
     * 让位给 [batteryPercentText]（文本与配色档位来自纯函数 [BatteryDisplayPolicy]，这里只负责取色与画闪电）。
     * onResume、控制栏浮现与电量广播都会走一遍，所以在设置页里改完返回播放页立即生效。
     */
    fun refreshDisplay() {
        if (!::batteryView.isInitialized || !::batteryPercentText.isInitialized) return
        // 取不到电量时（「显示电量」关掉，或这台机器两个来源都读不到）两个控件都藏：
        // 开关只负责「用户不想看」，读不到电量不该把数字画成 0%。
        val show = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_SHOW_BATTERY, true)
        val percent = if (show) currentBatteryPercent() else -1
        if (percent < 0) {
            batteryView.visibility = View.GONE
            batteryPercentText.visibility = View.GONE
            return
        }
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_BATTERY_PERCENT, false)) {
            batteryView.setPower(percent)
            batteryView.visibility = View.VISIBLE
            batteryPercentText.visibility = View.GONE
            return
        }
        batteryView.visibility = View.GONE
        val text = BatteryDisplayPolicy.text(percent)
        if (text == null) {
            batteryPercentText.visibility = View.GONE
            return
        }
        val charging = isBatteryCharging()
        val colors = ColorScheme.darkColors()
        val color = when (BatteryDisplayPolicy.tone(percent, charging)) {
            BatteryDisplayPolicy.Tone.CHARGING -> colors.SUCCESS
            BatteryDisplayPolicy.Tone.LOW -> colors.ERROR
            BatteryDisplayPolicy.Tone.NORMAL -> colors.TEXT_PRIMARY
        }
        batteryPercentText.text = text
        batteryPercentText.setTextColor(color)
        val bolt = if (charging) StringUtil.getDrawable(activity, R.drawable.island_icon_charging).mutate().apply {
            setColorFilter(color, PorterDuff.Mode.SRC_IN)
            val size = ToolsUtil.dp2px(8f * PlayerStatusStrip.storedScale())
            setBounds(0, 0, size, size)
        } else null
        TextViewCompat.setCompoundDrawablesRelative(batteryPercentText, bolt, null, null, null)
        batteryPercentText.visibility = View.VISIBLE
    }

    /**
     * 当前电量百分比，取不到返回 -1。
     *
     * 主路径是 API 21 起才有的 [BatteryManager.getIntProperty]；**21 以下 `getSystemService` 拿不到
     * BatteryManager**（[batteryManager] 恒为 null），26.12.13 反馈里安卓 4.4 定制儿童表的顶栏电量
     * 就整个不见了。这时退回 ACTION_BATTERY_CHANGED 粘性广播的 EXTRA_LEVEL / EXTRA_SCALE，
     * 与低电量提醒同一条 [BatteryLowPolicy.percentOf] 口径（不能把 level 直接当百分比）。
     */
    internal fun currentBatteryPercent(): Int {
        val manager = batteryManager
        if (manager != null) {
            // 个别设备支持但没实现 BATTERY_PROPERTY_CAPACITY，返回 Int.MIN_VALUE 或直接抛
            val value = runCatching {
                manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            }.getOrDefault(-1)
            if (value >= 0) return value
        }
        val intent = stickyBatteryIntent() ?: return -1
        return BatteryLowPolicy.percentOf(
            intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
            intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
        )
    }

    /**
     * 已经收到过的电量广播；还没有就现取一条粘性广播。
     *
     * `registerReceiver(null, …)` 只读粘性值、不留下监听（返回后立即失效），正好用来补首帧那一次取值。
     */
    private fun stickyBatteryIntent(): Intent? = lastBatteryIntent ?: runCatching {
        activity.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()

    /** 是否在充电：优先用已经收到的电量广播，没有就现取一条粘性广播。 */
    private fun isBatteryCharging(): Boolean {
        val intent = stickyBatteryIntent() ?: return false
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    fun bindBanner(round: Boolean) {
        batteryAudioBanner = activity.findViewById(R.id.battery_audio_banner)
        batteryAudioBannerText = activity.findViewById(R.id.battery_audio_banner_text)
        if (round) {
            val lp = batteryAudioBanner.layoutParams as? RelativeLayout.LayoutParams
            if (lp != null) {
                val marginH = ToolsUtil.dp2px(28f)
                lp.marginStart = marginH
                lp.marginEnd = marginH
                batteryAudioBanner.layoutParams = lp
            }
        }
        activity.findViewById<View>(R.id.battery_audio_banner_switch).setOnClickListener {
            hideBanner()
            val state = playback()
            if (!state.audioOnly && !state.localAudioFile && !state.live) switchToAudioOnly()
        }
        activity.findViewById<View>(R.id.battery_audio_banner_dismiss).setOnClickListener {
            hideBanner()
        }
    }

    fun register() {
        if (batteryReceiverRegistered) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        try {
            val sticky = try {
                activity.registerReceiver(batterySaveReceiver, filter)
            } catch (e: SecurityException) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) throw e
                activity.registerReceiver(batterySaveReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            }
            batteryReceiverRegistered = true
            if (sticky != null) {
                lastBatteryIntent = sticky
                onBatteryChanged(sticky)
            }
        } catch (e: Exception) {
            Logu.w("battery-save", "注册电量广播失败：${e.message}")
        }
    }

    fun unregister() {
        if (!batteryReceiverRegistered) return
        batteryReceiverRegistered = false
        runCatching { activity.unregisterReceiver(batterySaveReceiver) }
    }

    private fun onBatteryChanged(intent: Intent) {
        // 电量变了顶栏的百分比数字要跟着变（充电插拔、低电告警都走这条广播）
        refreshDisplay()
        val percent = BatteryLowPolicy.percentOf(
            intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
            intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        )
        if (percent < 0) return

        val status = intent.getIntExtra(
            BatteryManager.EXTRA_STATUS,
            BatteryManager.BATTERY_STATUS_UNKNOWN
        )
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val threshold = BatteryLowPolicy.parseThreshold(
            SharedPreferencesUtil.getString(SettingsKeys.BATTERY_LOW_THRESHOLD, null)
        )

        if (BatteryAudioSavePolicy.shouldRearm(percent, charging, threshold)) {
            batteryPromptedThisSession = false
            hideBanner()
            return
        }

        val cardOpen = cardOpen()
        val enabled = SharedPreferencesUtil.getBoolean(SettingsKeys.BATTERY_LOW_ALERT_ENABLE, true)
        if (cardOpen) return
        val state = playback()
        if (BatteryAudioSavePolicy.shouldPrompt(
                enabled = enabled,
                isAudioOnlyMode = state.audioOnly,
                isLocalAudioFile = state.localAudioFile,
                isLiveMode = state.live,
                isPrepared = state.prepared,
                isLocked = state.locked,
                batteryPercent = percent,
                charging = charging,
                threshold = threshold,
                alreadyPrompted = batteryPromptedThisSession
            )
        ) {
            batteryPromptedThisSession = true
            showBatteryAudioBanner(percent)
        }
    }

    private fun showBatteryAudioBanner(percent: Int) {
        if (destroyed() || !::batteryAudioBanner.isInitialized) return
        batteryAudioBannerText.text = activity.getString(R.string.text_player_battery_audio_prompt, percent)
        batteryAudioBanner.visibility = View.VISIBLE
        handler()?.removeCallbacks(hideBatteryBannerRunnable)
        handler()?.postDelayed(hideBatteryBannerRunnable, BatteryAudioSavePolicy.BANNER_AUTO_HIDE_MS)
    }

    fun cancelBannerTimeout() {
        handler()?.removeCallbacks(hideBatteryBannerRunnable)
    }

    fun hideBanner() {
        cancelBannerTimeout()
        if (::batteryAudioBanner.isInitialized) {
            batteryAudioBanner.visibility = View.GONE
        }
    }
}
