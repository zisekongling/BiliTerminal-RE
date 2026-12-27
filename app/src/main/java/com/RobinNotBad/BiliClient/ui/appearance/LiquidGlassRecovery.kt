package com.RobinNotBad.BiliClient.ui.appearance

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.SafeToast
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Safety fallback, not crash attribution. No startup/death marker; an ordinary kill changes nothing. */
internal object LiquidGlassRecovery {
    internal const val NOTICE = "liquid_glass_auto_disable_notice"
    private val main = Handler(Looper.getMainLooper())
    private val worker by lazy {
        Handler(HandlerThread("glass-heartbeat").apply { start() }.looper)
    }
    private val windows = WeakHashMap<Activity, Boolean>() // main only; no Activity retained
    private var app: Application? = null
    private var active: Probe? = null
    @Volatile private var trippedHere = false
    // Invalidate an old opt-in, including off -> on. Imports and manual edits use the same prefs.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == SettingsKeys.UI_LIQUID_GLASS || key == null) {
            synchronized(this) { cancel() }
            if (UiStyle.isLiquid() && prefs.contains(NOTICE)) prefs.edit().remove(NOTICE).apply()
        }
    }

    fun install(application: Application) {
        app = application
        SharedPreferencesUtil.sharedPreferences.registerOnSharedPreferenceChangeListener(listener)
    }

    /** Called *before* preparing the backdrop, so a cold-start stall before onResume is covered. */
    fun onGlassWindow(activity: Activity) {
        if (app == null) return // isolated error process
        windows[activity] = true
        arm(activity)
    }

    fun onResumed(activity: Activity) {
        if (app == null) return
        if (windows.containsKey(activity) && UiStyle.isLiquid()) arm(activity)
        // Defer until first returned main-loop turn. Only show after an actual persistent recovery.
        val prefs = SharedPreferencesUtil.sharedPreferences
        if (!trippedHere && prefs.getBoolean(NOTICE, false)) main.post {
            if (!activity.isFinishing && !activity.isDestroyed && !trippedHere &&
                !UiStyle.isLiquid() && prefs.getBoolean(NOTICE, false)) {
                prefs.edit().remove(NOTICE).apply()
                SafeToast.show(activity.getString(R.string.liquid_glass_auto_recovered), true)
            }
        }
    }

    @Synchronized fun leave(activity: Activity) {
        if (active?.owner?.get() === activity) cancel()
    }

    @Synchronized private fun arm(activity: Activity) {
        if (active?.owner?.get() === activity) return
        cancel()
        val probe = Probe(activity)
        active = probe
        main.post(probe.ack)
        worker.postDelayed(probe, GlassStallWindow.POLL_MS)
    }

    private fun cancel() {
        active?.let {
            worker.removeCallbacks(it)
            main.removeCallbacks(it.ack)
        }
        active = null
    }

    // Use a light single queued ping; no per-frame work. Only query the system if the ping was missed.
    private class Probe(activity: Activity) : Runnable {
        val owner = WeakReference(activity)
        private val appearanceVersion = AppearanceManager.version()
        private val silence = GlassStallWindow()
        @Volatile private var outstanding = true
        val ack = Runnable { synchronized(LiquidGlassRecovery) {
            outstanding = false
            silence.sample(0, false)
        } }

        override fun run() {
            val eligible = outstanding && foregroundInteractive()
            synchronized(LiquidGlassRecovery) {
                if (active !== this) return
                if (owner.get() == null || !UiStyle.isLiquid()) { cancel(); return }
                if (silence.sample(SystemClock.elapsedRealtime(), outstanding && eligible)) {
                    // Check generation, preference, and the last queued acknowledgement immediately before commit.
                    val version = AppearanceManager.version()
                    if (version != appearanceVersion) {
                        val current = owner.get()
                        cancel()
                        if (current != null && UiStyle.isLiquid()) arm(current)
                        return
                    }
                    run {
                        val prefs = SharedPreferencesUtil.sharedPreferences
                        trippedHere = true
                        val persisted = prefs.edit().putBoolean(SettingsKeys.UI_LIQUID_GLASS, false)
                            .putInt(AppearanceManager.PREF_KEY_VERSION, version + 1)
                            .putBoolean(NOTICE, true).commit()
                        if (!persisted) android.util.Log.w("LiquidGlass", "Could not persist glass fallback")
                    }
                    cancel()
                    return
                }
                if (!outstanding) { outstanding = true; main.post(ack) }
                worker.postDelayed(this, GlassStallWindow.POLL_MS)
            }
        }
    }

    @Suppress("DEPRECATION") // isScreenOn, isKeyguardLocked, getMyMemoryState all exist on API 19
    private fun foregroundInteractive(): Boolean {
        val context = app ?: return false
        return try {
            val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val lock = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            val memory = ActivityManager.RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(memory)
            power.isScreenOn && !lock.isKeyguardLocked && !Debug.isDebuggerConnected() &&
                memory.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        } catch (_: RuntimeException) {
            false // unavailable system service is never evidence of a stall
        }
    }
}
