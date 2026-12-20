package com.RobinNotBad.BiliClient.ui.appearance

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.TerminalDialog
import java.util.Locale

/** 每条色带只改变一个通道，输入十六进制色值后再拖动也能保留另外两个通道的精度。 */
internal class MonetColorEditor(private val sheet: TerminalDialog.Sheet, initialColor: Int) {
    private val context = sheet.dialog.context
    private val edge = context.resources.getDimensionPixelSize(R.dimen.space_sm)
    private val outline = context.resources.displayMetrics.density.toInt().coerceAtLeast(1)
    private val swatch = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setBounds(0, 0, edge * 3, edge * 3)
        setStroke(outline, sheet.secondaryColor())
    }
    private val hex = sheet.addInput(context.getString(R.string.monet_palette_hex), "", 0)
    private val channels = listOf(
        channel(R.string.monet_palette_red),
        channel(R.string.monet_palette_green),
        channel(R.string.monet_palette_blue)
    )
    private val pattern = Regex("#?[0-9a-fA-F]{6}")

    init {
        hex.apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setSingleLine(true)
            minLines = 1
            setSelectAllOnFocus(true)
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            minHeight = resources.getDimensionPixelSize(R.dimen.touch_min)
            setPadding(edge, edge, edge, edge)
            setCompoundDrawablesRelative(swatch, null, null, null)
            compoundDrawablePadding = edge
            doAfterTextChanged { value -> parse(value)?.let { preview(it) } }
        }
        setHex(initialColor)
    }

    fun validatedColor(): Int? {
        val selected = parse(hex.text)
        if (selected == null) {
            hex.requestFocus()
            hex.error = context.getString(R.string.monet_palette_invalid)
        }
        return selected
    }

    private fun parse(value: CharSequence?): Int? {
        val text = value?.trim()?.toString().orEmpty()
        if (!pattern.matches(text)) return null
        return Color.BLACK or text.removePrefix("#").toInt(16)
    }

    private fun setHex(color: Int) {
        hex.setText(String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF))
        hex.setSelection(hex.length())
    }

    private fun preview(color: Int) {
        swatch.setColor(color)
        hex.error = null
        val rgb = intArrayOf(Color.red(color), Color.green(color), Color.blue(color))
        channels.forEachIndexed { index, bar ->
            bar.progress = rgb[index]
            val mask = 255 shl (16 - 8 * index)
            val track = bar.progressDrawable as GradientDrawable
            track.setColors(intArrayOf(color and mask.inv(), color or mask))
        }
    }

    private fun channel(label: Int): SeekBar {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(edge, 0, edge, 0)
            minimumHeight = resources.getDimensionPixelSize(R.dimen.touch_min)
        }
        row.addView(TextView(context).apply {
            setText(label)
            setTextColor(sheet.onSurfaceColor())
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        val bar = SeekBar(context).apply {
            max = 255
            contentDescription = context.getString(label)
            setPadding(edge * 2, edge * 2, edge * 2, edge * 2)
            if (Build.VERSION.SDK_INT >= 21) {
                progressTintList = null
                thumbTintList = null
                splitTrack = false
            }
            progressDrawable = GradientDrawable().apply {
                orientation = GradientDrawable.Orientation.LEFT_RIGHT
                cornerRadius = edge.toFloat()
            }
            thumb = GradientDrawable().apply {
                setSize(edge, edge * 3)
                cornerRadius = edge.toFloat()
                setColor(sheet.onSurfaceColor())
                setStroke(outline, sheet.secondaryColor())
            }
            thumbOffset = edge / 2
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) setHex(Color.rgb(channels[0].progress, channels[1].progress, channels[2].progress))
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        row.addView(bar, LinearLayout.LayoutParams(0, row.minimumHeight, 1f))
        sheet.addContent(row)
        return bar
    }
}
