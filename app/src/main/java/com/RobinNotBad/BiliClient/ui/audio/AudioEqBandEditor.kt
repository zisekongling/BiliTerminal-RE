package com.RobinNotBad.BiliClient.ui.audio

import android.content.Context
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.player.audio.AudioEqDraft
import com.RobinNotBad.BiliClient.player.audio.AudioEqEditorState
import com.RobinNotBad.BiliClient.player.audio.AudioEqPreset
import com.RobinNotBad.BiliClient.util.TerminalDialog

/** 可视化与滑杆共用草稿；即便频繁切换预设，也只在用户点应用时调用一次硬件。 */
internal object AudioEqBandEditor {
    fun show(
        context: Context, state: AudioEqEditorState, labelOf: (AudioEqPreset) -> String,
        onApply: (AudioEqPreset, List<Int>) -> Unit,
    ) {
        val sheet = TerminalDialog.Sheet(context, context.getString(R.string.audio_tool_eq))
        val layout = state.layout
        val draft = AudioEqDraft(state)
        val sliders = ArrayList<SeekBar>()
        val graph = AudioEqResponseView(sheet.dialog.context, layout, sheet.primaryColor(), sheet.onSurfaceColor())
        sheet.addMessage(context.getString(R.string.audio_eq_chart_help))
        sheet.addContent(graph)

        val choices = AudioEqPreset.entries.filter { it != AudioEqPreset.CUSTOM || !state.savedCustom.isEmpty }
        val labels = choices.map {
            when (it) {
                AudioEqPreset.ORIGINAL -> context.getString(R.string.audio_eq_bypass)
                AudioEqPreset.CUSTOM -> context.getString(R.string.audio_eq_restore)
                else -> labelOf(it)
            }
        }
        var syncing = false
        lateinit var refresh: () -> Unit
        val picker = sheet.addItem("") {
            TerminalDialog.menu(context, context.getString(R.string.audio_eq_template), labels) { index ->
                if (draft.select(choices[index])) refresh()
            }.show()
        }
        fun drawDraft() {
            graph.setBands(draft.levels)
            picker.text.text = context.getString(R.string.audio_eq_template_state, labelOf(draft.preset))
        }
        sheet.addMessage(context.getString(R.string.audio_eq_edit_help))

        val openingLevels = draft.levels
        layout.frequenciesHz.forEachIndexed { i, hz ->
            val label = TextView(sheet.dialog.context).apply {
                setTextColor(sheet.onSurfaceColor())
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val slider = SeekBar(sheet.dialog.context)
            fun label(mb: Int) {
                label.text = context.getString(R.string.audio_eq_band_value, hz, mb / 100.0)
                slider.contentDescription = label.text
            }
            slider.max = layout.highMb - layout.lowMb
            slider.progress = openingLevels[i] - layout.lowMb
            slider.setKeyProgressIncrement(100)
            label(openingLevels[i])
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    val mb = layout.lowMb + progress
                    label(mb)
                    if (!syncing && fromUser) {
                        draft.editBand(i, mb)
                        drawDraft()
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
            sliders.add(slider)
            sheet.addContent(label)
            sheet.addContent(slider)
        }
        refresh = {
            syncing = true
            val levels = draft.levels
            sliders.forEachIndexed { i, slider -> slider.progress = levels[i] - layout.lowMb }
            syncing = false
            drawDraft()
        }
        drawDraft()
        sheet.addItem(context.getString(R.string.audio_eq_flat)) {
            draft.flatten()
            refresh()
        }
        sheet.addButton(context.getString(android.R.string.cancel), sheet.secondaryColor()) { sheet.dialog.dismiss() }
        sheet.addButton(context.getString(R.string.audio_eq_apply), sheet.primaryColor()) {
            sheet.dialog.dismiss()
            onApply(draft.preset, draft.levels)
        }
        sheet.prepareLayout()
        sheet.dialog.show()
    }
}
