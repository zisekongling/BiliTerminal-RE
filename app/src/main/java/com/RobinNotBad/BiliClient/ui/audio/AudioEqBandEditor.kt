package com.RobinNotBad.BiliClient.ui.audio

import android.content.Context
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.player.audio.AudioEqEditorState
import com.RobinNotBad.BiliClient.util.TerminalDialog

/** 每个实际支持的频段一条原生滑杆；点应用之前只改对话框内的草稿。 */
internal object AudioEqBandEditor {
    fun show(context: Context, state: AudioEqEditorState, onApply: (List<Int>) -> Unit) {
        val sheet = TerminalDialog.Sheet(context, context.getString(R.string.audio_eq_custom_edit))
        val layout = state.layout
        val levels = state.initialLevels().toMutableList()
        val sliders = ArrayList<SeekBar>()
        sheet.addMessage(context.getString(R.string.audio_eq_edit_help))

        layout.frequenciesHz.forEachIndexed { i, hz ->
            val label = TextView(sheet.dialog.context).apply {
                setTextColor(sheet.onSurfaceColor())
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val slider = SeekBar(sheet.dialog.context)
            fun update(mb: Int) {
                levels[i] = mb
                label.text = context.getString(R.string.audio_eq_band_value, hz, mb / 100.0)
                slider.contentDescription = label.text
            }
            slider.max = layout.highMb - layout.lowMb
            slider.progress = levels[i] - layout.lowMb
            slider.setKeyProgressIncrement(100)
            update(levels[i])
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) =
                    update(layout.lowMb + progress)
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
            sliders.add(slider)
            sheet.addContent(label)
            sheet.addContent(slider)
        }

        sheet.addItem(context.getString(R.string.audio_eq_flat)) {
            sliders.forEach { it.progress = -layout.lowMb }
        }
        sheet.addButton(context.getString(android.R.string.cancel), sheet.secondaryColor()) { sheet.dialog.dismiss() }
        sheet.addButton(context.getString(R.string.audio_eq_apply), sheet.primaryColor()) {
            sheet.dialog.dismiss()
            onApply(levels.toList())
        }
        sheet.prepareLayout()
        sheet.dialog.show()
    }
}
