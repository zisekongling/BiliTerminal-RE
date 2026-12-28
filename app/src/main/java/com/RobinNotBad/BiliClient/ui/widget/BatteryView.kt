package com.RobinNotBad.BiliClient.ui.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View

class BatteryView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var mPower = 100
    private var mCharging = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokeRect = Rect()
    private val headRect = Rect()
    private val fillRect = Rect()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val powerPercent = mPower / 100.0f

        val padding = (width * 0.05f).toInt()

        val batteryWidth = (width * 0.9f).toInt()
        val batteryHeight = height - padding

        val strokeWidth = (width * 0.05f).toInt()

        val headWidth = (width * 0.08f).toInt()
        val headHeight = (height * 0.4f).toInt()
        val headTop = (batteryHeight - headHeight + padding) / 2
        val headRight = batteryWidth + headWidth
        val headBottom = headTop + headHeight

        val insidePadding = (width * 0.08f).toInt()

        val fillLeft = padding + insidePadding
        val fillTop = padding + insidePadding
        val fillRight = ((batteryWidth - insidePadding) * powerPercent).toInt()
        val fillBottom = batteryHeight - insidePadding

        paint.color = Color.WHITE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = strokeWidth.toFloat()

        strokeRect.set(padding, padding, batteryWidth, batteryHeight)
        canvas.drawRect(strokeRect, paint)

        paint.style = Paint.Style.FILL
        headRect.set(batteryWidth, headTop, headRight, headBottom)
        canvas.drawRect(headRect, paint)

        paint.strokeWidth = 0f
        paint.color = if (mCharging) Color.GREEN
        else if (mPower <= 20) Color.RED
        else Color.WHITE

        if (powerPercent != 0f) {
            fillRect.set(fillLeft, fillTop, fillRight, fillBottom)
            canvas.drawRect(fillRect, paint)
        }
    }

    fun setPower(power: Int) {
        mPower = power
        if (mPower < 0) {
            mPower = 0
        }
        invalidate()
    }

    fun setCharging(charging: Boolean) {
        mCharging = charging
        invalidate()
    }
}