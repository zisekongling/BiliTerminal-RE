package com.RobinNotBad.BiliClient.activity.settings

import android.app.Dialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.view.*
import android.widget.*
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.widget.RotaryEventPolicy
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.display.DisplayContributionUi
import com.RobinNotBad.BiliClient.util.view.PaddingSettings
import com.RobinNotBad.BiliClient.util.view.ScreenCalibration
import com.RobinNotBad.BiliClient.util.view.ScreenProfile
import com.RobinNotBad.BiliClient.util.view.ScreenProfile.Shape
import kotlin.math.*

/** 独立窗口绕过宿主的旧边距。预览倒计时结束即放弃，确认前不写偏好。 */
@Suppress("DEPRECATION")
internal class CalibrationDialog(private val host: SettingGroupActivity) :
    Dialog(host, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
    private val base = ScreenCalibration.screen(host)
    private val saved = ScreenCalibration.current(host)
    private var draft = saved ?: if (RoundScreenCompat.isRoundModeEnabled(host))
        base.copy(shape = if (base.w == base.h) Shape.CIRCLE else Shape.ELLIPSE) else base
    private val names = context.resources.getStringArray(R.array.cal_shapes)
    private val labels = context.resources.getStringArray(R.array.cal_steps)
    private val pad = PaddingSettings.readPercents()
    private val unit = minOf(base.w, base.h)
    private val wide = base.w >= base.h * 2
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
            val p = draft
            val rect = RectF(p.left + .5f, p.top + .5f, p.width - p.right - .5f, p.height - p.bottom - .5f)
            paint.color = Color.CYAN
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
                paint.color = Color.GREEN
                val x = (p.width + box.left - box.right) / 2f
                canvas.drawRect(box.left + .5f, box.top + .5f, p.width - box.right - .5f,
                    p.height - box.bottom - .5f, paint)
                paint.style = Paint.Style.FILL
                paint.textAlign = Paint.Align.CENTER
                paint.textSize = minOf(unit * .055f, (p.width - box.left - box.right) / 10f)
                canvas.drawText(context.getString(R.string.cal_sample), x, box.top + paint.textSize * 1.3f, paint)
                canvas.drawText(context.getString(R.string.cal_bar), x, p.height - box.bottom - paint.textSize / 2, paint)
            }
        }
    }
    private val title = TextView(context)
    private val valueLabel = TextView(context)
    private val actions = LinearLayout(context)
    private val adjust = LinearLayout(context)
    private val backButton = button(actions) { previous() }
    private val saveButton = button(actions) { forward() }
    private val pageButton = button(actions) { openPagePreview() }
    private val timer = object : Runnable {
        override fun run() {
            if (--seconds <= 0) dismiss()
            else {
                saveButton.text = context.getString(R.string.cal_save, seconds)
                panel.postDelayed(this, 1000)
            }
        }
    }

    init {
        outline.setBackgroundColor(Color.BLACK)
        outline.setWillNotDraw(false)
        panel.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val info = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (label in listOf(title, valueLabel)) {
            label.gravity = Gravity.CENTER
            label.setTextColor(Color.WHITE)
            label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, unit * if (wide) .115f else .062f)
            info.addView(label, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        button(adjust) { change(-1) }.text = "−"
        button(adjust) { change(1) }.text = "+"
        pageButton.text = context.getString(R.string.cal_page_preview)
        pageButton.visibility = View.GONE
        for (row in listOf(info, adjust, actions)) {
            panel.addView(row, if (wide) LinearLayout.LayoutParams(0, -1, 1f)
                else LinearLayout.LayoutParams(-1, 0, 1f))
        }
        outline.addView(panel, FrameLayout.LayoutParams(
            (base.w * if (wide) .94 else .66).toInt(),
            (unit * if (wide) .58 else .53).toInt(), Gravity.CENTER))
        if (Build.VERSION.SDK_INT >= 28) {
            window?.let { win ->
                win.attributes = win.attributes.apply {
                    layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        // 沉浸式标记必须在 setContentView 之前打：晚于首次布局再设，有的机型首个 layout 仍按
        // 「有状态栏 / 导航栏」的尺寸算，下面的尺寸校验会把校准界面当成「不是全屏」直接关掉。
        window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        setContentView(outline)
        outline.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            if (r - l != base.w || b - t != base.h) outline.postDelayed({
                if (isShowing && (outline.width != base.w || outline.height != base.h)) {
                    Toast.makeText(host, R.string.cal_fullscreen, Toast.LENGTH_SHORT).show()
                    dismiss()
                }
            }, 500)
        }
        render()
    }

    private fun button(row: LinearLayout, click: () -> Unit): TextView {
        val item = TextView(context)
        item.gravity = Gravity.CENTER
        item.setTextColor(Color.WHITE)
        item.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, unit * if (wide) .082f else .052f)
        item.setBackgroundColor(Color.rgb(20, 66, 76))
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
        row.addView(item, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(2, 2, 2, 2) })
        return item
    }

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
        val params = panel.layoutParams
        params.height = (unit * (if (wide) .5 else if (preview || clearing) .27 else .53)).toInt()
        panel.layoutParams = params
        adjust.visibility = if (preview || clearing) View.GONE else View.VISIBLE
        pageButton.visibility = if (preview && !clearing) View.VISIBLE else View.GONE
        backButton.setText(when {
            preview || clearing -> R.string.cal_cancel
            step == 0 -> R.string.cal_reset
            else -> R.string.cal_previous
        })
        saveButton.text = when {
            clearing -> context.getString(R.string.cal_clear)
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
        when {
            clearing || preview -> {
                if (outline.width != base.w || outline.height != base.h) {
                    Toast.makeText(host, R.string.cal_fullscreen, Toast.LENGTH_SHORT).show()
                    dismiss()
                    return
                }
                if (ScreenCalibration.screen(host) != base) {
                    // 校准中途屏幕转了向 / 分辨率变了：草稿的坐标系已经对不上，存下去只会得到一份
                    // 错位校准。宁可丢掉并明说，也不要静默 dismiss 让用户以为存上了。
                    Toast.makeText(host, R.string.cal_screen_changed, Toast.LENGTH_SHORT).show()
                    dismiss()
                    return
                }
                ScreenCalibration.save(if (clearing) null else draft)
                dismiss()
                // 校准已经落盘（本地校准完全离线可用，这一步与网络无关）。
                // 接着问一句要不要把这次的屏幕数据贡献出去：独立授权、默认关闭、可随时撤回。
                // 先 dismiss 再弹，避免两个弹窗叠在一起；弹窗结束后才 recreate 让新校准生效。
                // 任何一步出错都不能影响已经存好的校准，所以这里兜一层 try。
                try {
                    DisplayContributionUi.offerAfterCalibration(host) { host.recreate() }
                } catch (t: Throwable) {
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
        if (outline.width != base.w || outline.height != base.h) {
            Toast.makeText(host, R.string.cal_fullscreen, Toast.LENGTH_SHORT).show()
            dismiss()
            return
        }
        panel.removeCallbacks(timer)
        pagePreviewed = true
        ScreenCalibration.previewWith(draft)
        host.startActivity(Intent(host, UIPreviewActivity::class.java))
        render()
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
    private var dragging = false
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                anchor = event.x
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (!clearing && !preview && field != 0) {
                val dx = (event.x - anchor).toInt()
                if (abs(dx) >= maxOf(3, unit / 40)) {
                    if (!dragging) {
                        val cancel = MotionEvent.obtain(event)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                    }
                    dragging = true
                    change(dx / 2)
                    anchor = event.x
                }
            }
        }
        return dragging || super.dispatchTouchEvent(event)
    }
}
