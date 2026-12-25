package com.RobinNotBad.BiliClient.activity.settings

import android.app.Dialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.TextViewCompat
import com.google.android.material.button.MaterialButton
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceApplier
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.google.android.material.R as MaterialR
import android.os.Build
import android.view.*
import android.widget.*
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.widget.RotaryEventPolicy
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.view.PaddingSettings
import com.RobinNotBad.BiliClient.util.view.ScreenCalibration
import com.RobinNotBad.BiliClient.util.view.ScreenProfile
import com.RobinNotBad.BiliClient.util.view.ScreenProfile.Shape
import kotlin.math.*

/** 独立窗口绕过宿主的旧边距。预览倒计时结束即放弃，确认前不写偏好。 */
@Suppress("DEPRECATION")
internal class CalibrationDialog(private val host: SettingGroupActivity) :
    Dialog(host, R.style.CalibrationWindow) {
    private val base = ScreenCalibration.screen(host)
    private val saved = ScreenCalibration.current(host)
    private var draft = saved ?: if (RoundScreenCompat.isRoundModeEnabled(host))
        base.copy(shape = if (base.w == base.h) Shape.CIRCLE else Shape.ELLIPSE) else base
    private val names = context.resources.getStringArray(R.array.cal_shapes)
    private val labels = context.resources.getStringArray(R.array.cal_steps)
    private val pad = PaddingSettings.readPercents()
    private val unit = minOf(base.w, base.h)
    private var viewport = CalibrationViewport.measure(base.w, base.h, 0, 0, 0, 0, 0, 0, 0, 0, false)
    private val position = IntArray(2)
    private var acceptedFrame: Rect? = null
    private var shownMode = CalibrationViewport.Mode.RESTRICTED
    private val scroll = ScrollView(host)
    private val info = LinearLayout(host)
    private val windowHint = TextView(host)
    private val panel = LinearLayout(context)
    private var step = 0
    private var preview = false
    private var clearing = false
    /** 已经开过「看真实页面」：倒计时不再走，保存按钮不再带秒数。 */
    private var pagePreviewed = false
    private var seconds = 0
    private val steps get() = when (draft.shape) {
        Shape.CIRCLE -> listOf(0, 10, 11, 12)
        Shape.ROUNDED -> (0..9).toList()
        else -> (0..4).toList()
    }
    private val field get() = steps[step]
    private val outline = object : FrameLayout(host) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val checkpoint = canvas.save()
            canvas.translate(viewport.dx, viewport.dy)
            canvas.scale(viewport.scale, viewport.scale)
            val p = draft
            val rect = RectF(p.left + .5f, p.top + .5f, p.width - p.right - .5f, p.height - p.bottom - .5f)
            paint.color = ThemeAttrs.color(host, MaterialR.attr.colorPrimary, ColorScheme.PRIMARY)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            when (p.shape) {
                Shape.CIRCLE, Shape.ELLIPSE -> canvas.drawOval(rect, paint)
                Shape.RECT -> canvas.drawRect(rect, paint)
                Shape.ROUNDED -> canvas.drawPath(Path().apply {
                    addRoundRect(rect, FloatArray(8) { p.radii[it / 2].toFloat() }, Path.Direction.CW)
                }, paint)
            }
            if (preview) {
                val box = p.safe(pad)
                paint.color = ThemeAttrs.color(host, MaterialR.attr.colorTertiary, ColorScheme.SECONDARY)
                val x = (p.width + box.left - box.right) / 2f
                canvas.drawRect(box.left + .5f, box.top + .5f, p.width - box.right - .5f,
                    p.height - box.bottom - .5f, paint)
                paint.style = Paint.Style.FILL
                paint.textAlign = Paint.Align.CENTER
                paint.textSize = minOf(unit * .055f, (p.width - box.left - box.right) / 10f)
                canvas.drawText(context.getString(R.string.cal_sample), x, box.top + paint.textSize * 1.3f, paint)
                canvas.drawText(context.getString(R.string.cal_bar), x, p.height - box.bottom - paint.textSize / 2, paint)
            }
            canvas.restoreToCount(checkpoint)
        }
    }
    private val title = TextView(host)
    private val valueLabel = TextView(host)
    private val actions = LinearLayout(context)
    private val adjust = LinearLayout(context)
    private val backButton = button(actions) { previous() }
    private val saveButton = button(actions) { forward() }
    private val pageButton = button(actions) { openPagePreview() }
    private val timer = object : Runnable {
        override fun run() {
            if (--seconds <= 0) dismiss()
            else {
                render()
                panel.postDelayed(this, 1000)
            }
        }
    }

    init {
        outline.setBackgroundColor(ColorScheme.BACKGROUND)
        outline.setWillNotDraw(false)
        panel.orientation = LinearLayout.VERTICAL
        info.orientation = LinearLayout.VERTICAL
        for ((label, role) in listOf(title to R.style.TextAppearance_ReBili_PageTitle,
            valueLabel to R.style.TextAppearance_ReBili_Body, windowHint to R.style.TextAppearance_ReBili_CardCaption)) {
            label.gravity = Gravity.CENTER
            TextViewCompat.setTextAppearance(label, role)
            info.addView(label, LinearLayout.LayoutParams(-1, -2))
        }
        button(adjust) { change(-1) }.text = "−"
        button(adjust) { change(1) }.text = "+"
        pageButton.text = context.getString(R.string.cal_page_preview)
        for (row in listOf(info, adjust, actions)) panel.addView(row, LinearLayout.LayoutParams(-1, -2))
        scroll.addView(panel)
        // 保留圆屏中央的内接区；大字号允许纵向滚动，不能以固定行高截断按钮。
        outline.addView(scroll, FrameLayout.LayoutParams(1, -2, Gravity.CENTER))
        AppearanceApplier.applyToRoot(host, panel)
        if (Build.VERSION.SDK_INT >= 28) {
            window?.let { win ->
                win.attributes = win.attributes.apply {
                    layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        requestFullScreen()
        setContentView(outline)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(outline) { view, insets ->
            view.post { if (isShowing) refreshViewport() }
            insets
        }
        outline.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> refreshViewport() }
        render()
    }

    private fun requestFullScreen() {
        val win = window ?: return
        WindowCompat.setDecorFitsSystemWindows(win, false)
        win.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        win.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        WindowCompat.getInsetsController(win, win.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onStart() {
        super.onStart()
        requestFullScreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            requestFullScreen()
            outline.post { if (isShowing) refreshViewport() }
        }
    }

    private fun refreshViewport() {
        if (outline.width <= 0 || outline.height <= 0) return
        outline.getLocationOnScreen(position)
        val limits = Rect()
        val win = window ?: return
        val insets = androidx.core.view.ViewCompat.getRootWindowInsets(win.decorView)
        if (insets != null) {
            val edge = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout())
            limits.set(edge.left, edge.top, edge.right, edge.bottom)
        } else if (Build.VERSION.SDK_INT < 23) {
            // 老系统没有 rootWindowInsets，仅接受可见窗口框能够解释的系统栏缺口。
            host.window.decorView.getWindowVisibleDisplayFrame(limits)
            limits.right = (base.w - limits.right).coerceAtLeast(0)
            limits.bottom = (base.h - limits.bottom).coerceAtLeast(0)
        }
        val old = shownMode
        viewport = CalibrationViewport.measure(base.w, base.h, position[0], position[1],
            outline.width, outline.height, limits.left, limits.top, limits.right, limits.bottom,
            Build.VERSION.SDK_INT >= 24 && host.isInMultiWindowMode)
        val frame = Rect(position[0], position[1], position[0] + outline.width, position[1] + outline.height)
        if (acceptedFrame != frame || viewport.mode != CalibrationViewport.Mode.OFFER_FITTED) acceptedFrame = null
        shownMode = if (acceptedFrame != null) CalibrationViewport.Mode.FITTED else viewport.mode
        val lp = scroll.layoutParams as FrameLayout.LayoutParams
        val width = (outline.width * .70f).roundToInt().coerceAtLeast(1)
        // 高度固定为可见窗口的中央区域，内容较少时仍居中；大字体时保留完整可滚动操作区。
        val height = (outline.height * .70f).roundToInt().coerceAtLeast(1)
        if (lp.width != width || lp.height != height) {
            lp.width = width
            lp.height = height
            scroll.layoutParams = lp
            scroll.isFillViewport = true
            panel.gravity = Gravity.CENTER_VERTICAL
        }
        if (old != shownMode) render()
        outline.invalidate()
    }

    private fun button(row: LinearLayout, click: () -> Unit): MaterialButton {
        val item = MaterialButton(host)
        item.gravity = Gravity.CENTER
        item.isAllCaps = false
        item.insetTop = 0
        item.insetBottom = 0
        item.minWidth = 0
        item.minimumWidth = 0
        item.setPadding(dp(2), dp(2), dp(2), dp(2))
        item.setSingleLine(false)
        item.maxLines = 3
        item.setOnClickListener { click() }
        if (row === adjust) {
            val repeat = object : Runnable {
                override fun run() {
                    if (item.isPressed && isShowing) {
                        click()
                        item.postDelayed(this, 85)
                    }
                }
            }
            item.setOnLongClickListener {
                item.removeCallbacks(repeat)
                item.post(repeat)
                true
            }
        }
        row.addView(item, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(1), dp(1), dp(1), dp(1)) })
        return item
    }

    private fun dp(value: Int) = (value * host.resources.displayMetrics.density).roundToInt()

    private fun render() {
        val p = draft
        title.text = when {
            clearing -> context.getString(R.string.cal_reset_prompt)
            preview -> names[p.shape.ordinal]
            else -> labels[field]
        }
        valueLabel.text = when {
            preview || clearing -> "${p.w} × ${p.h}"
            field == 0 -> names[p.shape.ordinal]
            field == 5 && p.radii.distinct().size > 1 -> "—"
            else -> "${value()} px"
        }
        windowHint.visibility = if (shownMode == CalibrationViewport.Mode.PHYSICAL) View.GONE else View.VISIBLE
        windowHint.setText(when (shownMode) {
            CalibrationViewport.Mode.FITTED -> R.string.cal_fitted
            CalibrationViewport.Mode.OFFER_FITTED -> R.string.cal_offer_hint
            else -> R.string.cal_retry_hint
        })
        adjust.visibility = if (preview || clearing) View.GONE else View.VISIBLE
        pageButton.visibility = if (preview && !clearing) View.VISIBLE else View.GONE
        backButton.setText(when {
            preview || clearing -> R.string.cal_cancel
            step == 0 -> R.string.cal_reset
            else -> R.string.cal_previous
        })
        saveButton.text = when {
            clearing -> context.getString(R.string.cal_clear)
            shownMode == CalibrationViewport.Mode.OFFER_FITTED -> context.getString(R.string.cal_use_fitted)
            shownMode == CalibrationViewport.Mode.RESTRICTED -> context.getString(R.string.cal_retry)
            preview && pagePreviewed -> context.getString(R.string.cal_save_now)
            preview -> context.getString(R.string.cal_save, seconds)
            step == steps.lastIndex -> context.getString(R.string.cal_preview)
            else -> context.getString(R.string.cal_next)
        }
        outline.invalidate()
    }

    private fun value(): Int = with(draft) {
        when (field) {
            1 -> left
            2 -> top
            3 -> right
            4 -> bottom
            5 -> radii.first()
            in 6..9 -> radii[field - 6]
            10 -> w
            11 -> left - (width - w) / 2
            12 -> top - (height - h) / 2
            else -> shape.ordinal
        }
    }

    private fun change(delta: Int) {
        if (preview || clearing || delta == 0) return
        val v = value() + delta
        val p = draft
        val candidate = when (field) {
            0 -> {
                val choices = Shape.values().filter {
                    it != Shape.CIRCLE || unit * 10 >= maxOf(base.w, base.h) * 7
                }
                val shape = choices[(choices.indexOf(p.shape) + delta.sign + choices.size) % choices.size]
                if (saved != null && shape == saved.shape) saved
                else if (shape == Shape.CIRCLE) base.copy(shape = shape,
                    left = (base.w - unit) / 2, right = (base.w - unit + 1) / 2,
                    top = (base.h - unit) / 2, bottom = (base.h - unit + 1) / 2)
                else base.copy(shape = shape)
            }
            1 -> p.copy(left = v)
            2 -> p.copy(top = v)
            3 -> p.copy(right = v)
            4 -> p.copy(bottom = v)
            5 -> p.copy(radii = List(4) { v })
            in 6..9 -> p.copy(radii = p.radii.mapIndexed { i, r -> if (i == field - 6) v else r })
            10 -> {
                val x = (p.width - v) / 2 + p.left - (p.width - p.w) / 2
                val y = (p.height - v) / 2 + p.top - (p.height - p.h) / 2
                p.copy(left = x, top = y, right = p.width - x - v, bottom = p.height - y - v)
            }
            11 -> p.copy(left = p.left + delta, right = p.right - delta)
            else -> p.copy(top = p.top + delta, bottom = p.bottom - delta)
        }
        // 缩小已校准的方屏时同步限制旧圆角，否则最大圆角会锁住四边。
        val adjusted = if (field in 1..4 && candidate.shape == Shape.ROUNDED)
            candidate.copy(radii = candidate.radii.map { minOf(it, candidate.maxRadius) })
        else candidate
        if (adjusted.valid()) {
            draft = adjusted
            render()
        } else if (abs(delta) == 1) {
            title.setText(R.string.cal_limit)
        }
    }

    private fun previous() {
        when {
            clearing -> clearing = false
            preview -> {
                preview = false
                pagePreviewed = false
                ScreenCalibration.previewWith(null)
                panel.removeCallbacks(timer)
            }
            step > 0 -> step--
            else -> clearing = true
        }
        render()
    }

    private fun forward() {
        refreshViewport()
        if (!clearing && shownMode == CalibrationViewport.Mode.OFFER_FITTED) {
            // 此次点击只选择示意模式，不会同时翻页、保存或写入窗口尺寸。
            acceptedFrame = Rect(position[0], position[1], position[0] + outline.width, position[1] + outline.height)
            refreshViewport()
            return
        }
        if (!clearing && !checkWindow()) return
        when {
            clearing || preview -> {
                ScreenCalibration.save(if (clearing) null else draft)
                dismiss()
                val handled = try {
                    OptionalFeatures.onCalibrationSaved(host) { host.recreate() }
                } catch (_: Throwable) {
                    false
                }
                if (!handled) {
                    host.recreate()
                }
                return
            }
            step < steps.lastIndex -> step++
            else -> {
                preview = true
                seconds = 15
                panel.postDelayed(timer, 1000)
            }
        }
        render()
    }

    /**
     * 「看真实页面」：拿当前草稿临时顶替存档，打开一个真实页面（顶栏 + 列表）看实际排版。
     *
     * 只在内存里顶替（[ScreenCalibration.previewWith]），**不写偏好**；校准界面关闭时一律撤销，
     * 所以预览中途被杀也不会留下半套校准。打开期间倒计时停掉，免得用户还没看完就被自动放弃。
     */
    private fun openPagePreview() {
        refreshViewport()
        if (!checkWindow()) return
        panel.removeCallbacks(timer)
        pagePreviewed = true
        ScreenCalibration.previewWith(draft)
        host.startActivity(Intent(host, UIPreviewActivity::class.java))
        render()
    }

    private fun checkWindow(): Boolean {
        if (ScreenCalibration.screen(host) != base) {
            Toast.makeText(host, R.string.cal_screen_changed, Toast.LENGTH_SHORT).show()
            dismiss()
            return false
        }
        if (shownMode == CalibrationViewport.Mode.RESTRICTED || shownMode == CalibrationViewport.Mode.OFFER_FITTED) {
            requestFullScreen()
            outline.post { if (isShowing) refreshViewport() }
            return false
        }
        return true
    }

    /** 任何路径关掉校准界面都要撤销预览覆盖，否则草稿会一直顶替存档。 */
    override fun dismiss() {
        ScreenCalibration.previewWith(null)
        panel.removeCallbacks(timer)
        super.dismiss()
    }

    override fun onStop() {
        panel.removeCallbacks(timer)
        super.onStop()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_DOWN -> change(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP -> change(1)
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> if (event.repeatCount == 0) forward()
            else -> return super.dispatchKeyEvent(event)
        }
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_SCROLL) return super.dispatchGenericMotionEvent(event)
        val rotary = if (Build.VERSION.SDK_INT >= 26) event.getAxisValue(MotionEvent.AXIS_SCROLL) else 0f
        val axis = RotaryEventPolicy.rawScrollRatio(rotary, event.getAxisValue(MotionEvent.AXIS_VSCROLL))
        if (axis == 0f) return super.dispatchGenericMotionEvent(event)
        change(axis.sign.toInt())
        return true
    }

    private var anchor = 0f
    private var anchorY = 0f
    private var dragging = false
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                anchor = event.x
                anchorY = event.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (!clearing && !preview && field != 0) {
                val dx = (event.x - anchor).toInt()
                if (abs(dx) >= maxOf(3, unit / 40) && (dragging || abs(dx) > abs(event.y - anchorY))) {
                    if (!dragging) {
                        val cancel = MotionEvent.obtain(event)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                    }
                    dragging = true
                    change(viewport.physicalDrag(dx.toFloat()) / 2)
                    anchor = event.x
                }
            }
        }
        return dragging || super.dispatchTouchEvent(event)
    }
}
