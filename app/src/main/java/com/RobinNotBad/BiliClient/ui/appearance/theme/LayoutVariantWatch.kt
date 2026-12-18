package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import android.view.View
import android.view.ViewTreeObserver

/** 仅装在确有变体的可见整页/菜单/HUD 上；不按卡片注册、不轮询、不在后台重建视图。 */
internal object LayoutVariantWatch {
    /** 绑定成功时返回安全的补查入口；没有变体时返回 null。 */
    fun bind(view: View, activity: Activity, source: LayoutDocument, initial: ScreenProfile,
             supported: (ScreenProfile) -> Boolean = { true }, change: () -> Unit): (() -> Unit)? {
        if (source.variants.isEmpty()) return null
        fun key(profile: ScreenProfile) = if (supported(profile)) source.variantId(profile) else null
        val selected = key(initial)
        val ctx = activity.applicationContext
        var observing = false
        var receiverRegistered = false
        var posted = false
        val check = Runnable {
            posted = false
            if (observing && view.hasWindowFocus() && !activity.isFinishing && !activity.isDestroyed &&
                selected != key(ScreenProfileFactory.fromContext(activity))) change()
        }
        fun schedule() {
            if (observing && !posted) { posted = true; view.post(check) }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { schedule() }
        }
        val callbacks = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) { schedule() }
            override fun onLowMemory() {}
        }
        fun focus(active: Boolean) {
            if (active == observing) return
            observing = active
            if (active) {
                ctx.registerComponentCallbacks(callbacks)
                if (Build.VERSION.SDK_INT >= 21) {
                    try {
                        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                        else @Suppress("DEPRECATION") ctx.registerReceiver(receiver, filter)
                        receiverRegistered = true
                    } catch (_: RuntimeException) { /* 厂商不支持时在下次焦点/配置变化重取。 */ }
                }
                schedule()
            } else {
                ctx.unregisterComponentCallbacks(callbacks)
                if (receiverRegistered) { ctx.unregisterReceiver(receiver); receiverRegistered = false }
                view.removeCallbacks(check)
                posted = false
            }
        }
        val windowFocus = ViewTreeObserver.OnWindowFocusChangeListener(::focus)
        // 输入结束时只投递补查；是否真的重挂仍由 change 回调里的焦点保护决定。
        val globalFocus = ViewTreeObserver.OnGlobalFocusChangeListener { oldFocus, newFocus ->
            if (oldFocus?.onCheckIsTextEditor() == true && newFocus?.onCheckIsTextEditor() != true) schedule()
        }
        val attach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.viewTreeObserver.addOnWindowFocusChangeListener(windowFocus)
                v.viewTreeObserver.addOnGlobalFocusChangeListener(globalFocus)
                focus(v.hasWindowFocus())
            }
            override fun onViewDetachedFromWindow(v: View) {
                if (v.viewTreeObserver.isAlive) {
                    v.viewTreeObserver.removeOnWindowFocusChangeListener(windowFocus)
                    v.viewTreeObserver.removeOnGlobalFocusChangeListener(globalFocus)
                }
                focus(false)
            }
        }
        view.addOnAttachStateChangeListener(attach)
        if (view.isAttachedToWindow) attach.onViewAttachedToWindow(view)
        return { schedule() }
    }
}
