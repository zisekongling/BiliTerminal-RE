package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.View
import android.view.ViewTreeObserver

/** 一条普通提示的短生命周期。不可用的传感器退化为等待原来的超时，不申请权限，不保存样本。 */
internal class ForegroundNoticeShake private constructor(
    private val view: View, private val manager: SensorManager, private val dismiss: () -> Unit
) : SensorEventListener, View.OnAttachStateChangeListener, ViewTreeObserver.OnWindowFocusChangeListener {
    private val detector = NoticeShake()
    private var active = false

    companion object {
        fun start(view: View, dismiss: () -> Unit): ForegroundNoticeShake? {
            if (!view.isAttachedToWindow || !view.hasWindowFocus()) return null
            val manager = view.context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return null
            val observer = ForegroundNoticeShake(view, manager, dismiss)
            return try {
                val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return null
                if (!manager.registerListener(observer, sensor, SensorManager.SENSOR_DELAY_UI)) return null
                observer.active = true
                view.addOnAttachStateChangeListener(observer)
                view.viewTreeObserver.addOnWindowFocusChangeListener(observer)
                observer
            } catch (_: RuntimeException) { observer.stop(); null }
        }
    }

    fun stop() {
        if (!active) return
        active = false
        try { manager.unregisterListener(this) } catch (_: RuntimeException) { /* 已过期，忽略晚到的回调 */ }
        view.removeOnAttachStateChangeListener(this)
        if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(this)
    }
    override fun onSensorChanged(event: SensorEvent) {
        if (!active) return
        if (!view.isShown || !view.hasWindowFocus()) { stop(); return }
        if (event.values.size >= 3 && detector.sample(event.timestamp / 1_000_000L,
                event.values[0], event.values[1], event.values[2])) { stop(); dismiss() }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    override fun onViewAttachedToWindow(v: View) {}
    override fun onViewDetachedFromWindow(v: View) = stop()
    override fun onWindowFocusChanged(hasFocus: Boolean) { if (!hasFocus) stop() }
}
