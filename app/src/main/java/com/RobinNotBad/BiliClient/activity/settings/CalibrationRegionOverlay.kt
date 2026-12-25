package com.RobinNotBad.BiliClient.activity.settings

import android.content.SharedPreferences
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewTreeObserver
import android.app.Activity
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.widget.Toast
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.view.RoundInsets
import com.RobinNotBad.BiliClient.util.view.ScreenCalibration
import com.RobinNotBad.BiliClient.util.view.ScreenProfile

/** One local, time-limited session. Never retains a paused window, reads its pixels, or changes layout. */
internal object CalibrationRegionOverlay {
    private var session: Session? = null
    fun stop() { session?.close() }

    fun toggle(host: Activity) {
        if (session != null) {
            stop()
            Toast.makeText(host, R.string.cal_region_closed, Toast.LENGTH_SHORT).show()
            return
        }
        val raw = ScreenCalibration.raw
        // No migration/writeback by this diagnostic, including legacy vertical paddings.
        val pad = RoundInsets.readPercents({ k, d -> SharedPreferencesUtil.getInt(k, d) }, { _, _ -> })
        if (CalibrationRegion.saved(raw, ScreenCalibration.screen(host), pad) == null) {
            val missing = raw.isEmpty() && ScreenCalibration.notice.isEmpty()
            Toast.makeText(host, if (missing) R.string.cal_region_missing else R.string.cal_region_invalid,
                Toast.LENGTH_SHORT).show()
            return
        }
        val live = Session(host.application, raw, pad)
        session = live
        live.start(host)
        Toast.makeText(host, if (ScreenCalibration.pending) R.string.cal_region_pending else R.string.cal_region_shown,
            Toast.LENGTH_SHORT).show()
    }

    /** Register only on explicit request; timestamps use device elapsed time, so sleep cannot extend the session. */
    private class Session(
        private val app: Application, private val raw: String, private val pad: RoundInsets.PaddingPercents
    ) : Application.ActivityLifecycleCallbacks, ViewTreeObserver.OnPreDrawListener {
        private val startMs = SystemClock.elapsedRealtime()
        private val handler = Handler(Looper.getMainLooper())
        private val expiry = Runnable { close() }
        private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if ((key == null || key == SettingsKeys.SCREEN_PROFILE) && ScreenCalibration.raw != raw) close()
        }
        private var owner: Activity? = null
        private var observer: ViewTreeObserver? = null
        private var layer: Drawable? = null
        private val origin = IntArray(2)
        private var width = -1
        private var height = -1
        private var lastX = Int.MIN_VALUE
        private var lastY = Int.MIN_VALUE
        private var rotation = -1

        fun start(host: Activity) {
            SharedPreferencesUtil.getSharedPreferences().registerOnSharedPreferenceChangeListener(changed)
            app.registerActivityLifecycleCallbacks(this)
            handler.postDelayed(expiry, CalibrationRegion.DURATION_MS)
            onActivityResumed(host)
        }
        fun close() {
            if (session !== this) return
            session = null
            handler.removeCallbacks(expiry)
            detach()
            app.unregisterActivityLifecycleCallbacks(this)
            SharedPreferencesUtil.getSharedPreferences().unregisterOnSharedPreferenceChangeListener(changed)
        }
        private fun detach() {
            val decor = owner?.window?.decorView
            // A floating observer created before attach is merged into the attached one.
            (observer?.takeIf { it.isAlive } ?: decor?.viewTreeObserver)
                ?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = null
            layer?.let { decor?.overlay?.remove(it) }
            layer = null
            owner = null
            width = -1
        }

        override fun onActivityResumed(activity: Activity) {
            if (CalibrationRegion.expired(startMs, SystemClock.elapsedRealtime())) { close(); return }
            detach()
            owner = activity
            val decor = activity.window.decorView
            observer = decor.viewTreeObserver.also { it.addOnPreDrawListener(this) }
            decor.invalidate()
        }
        override fun onPreDraw(): Boolean {
            val activity = owner ?: return true
            if (CalibrationRegion.expired(startMs, SystemClock.elapsedRealtime())) { close(); return true }
            val decor = activity.window.decorView
            decor.getLocationOnScreen(origin)
            val rot = decor.display?.rotation ?: return true
            if (width == decor.width && height == decor.height && rotation == rot &&
                origin[0] == lastX && origin[1] == lastY) return true
            lastX = origin[0]; lastY = origin[1]; rotation = rot
            width = decor.width; height = decor.height
            layer?.let { decor.overlay.remove(it) }
            layer = null
            if (width <= 0 || height <= 0) return true
            val frame = CalibrationRegion.saved(raw, ScreenCalibration.screen(activity), pad) ?: return true
            layer = Marker(frame, lastX, lastY, decor.resources.displayMetrics.density).also {
                it.setBounds(0, 0, width, height)
                decor.overlay.add(it)
            }
            return true
        }

        override fun onActivityPaused(activity: Activity) { if (activity === owner) detach() }
        override fun onActivityDestroyed(activity: Activity) { if (activity === owner) detach() }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    }

    private class Marker(
        frame: CalibrationRegion.Frame, x: Int, y: Int, d: Float
    ) : Drawable() {
        private val stroke = (1.5f * d).coerceAtLeast(2f)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private fun rect(box: CalibrationRegion.Box) = RectF(box.left.toFloat(), box.top.toFloat(),
            box.right.toFloat(), box.bottom.toFloat())
        private val outline = Path().apply {
            val box = rect(frame.outline.atOrigin(x, y))
            val p = frame.profile
            when (p.shape) {
                ScreenProfile.Shape.RECT -> addRect(box, Path.Direction.CW)
                ScreenProfile.Shape.CIRCLE, ScreenProfile.Shape.ELLIPSE -> addOval(box, Path.Direction.CW)
                ScreenProfile.Shape.ROUNDED -> addRoundRect(box,
                    FloatArray(8) { p.radii[it / 2].toFloat() }, Path.Direction.CW)
            }
        }
        private val safe = rect(frame.safe.atOrigin(x, y))
        private val dashed = DashPathEffect(floatArrayOf(stroke * 4, stroke * 2), 0f)

        override fun draw(canvas: Canvas) {
            paint.pathEffect = null
            paint.strokeWidth = stroke * 2
            paint.color = 0xaa101010.toInt()
            canvas.drawPath(outline, paint)
            paint.strokeWidth = stroke
            paint.color = 0xff55e5ff.toInt()
            canvas.drawPath(outline, paint)
            paint.pathEffect = dashed
            paint.strokeWidth = stroke * 2
            paint.color = 0xaa101010.toInt()
            canvas.drawRect(safe, paint)
            paint.strokeWidth = stroke
            paint.color = 0xffffdb71.toInt()
            canvas.drawRect(safe, paint)
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
