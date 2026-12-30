package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import android.content.Context
import android.widget.Toast
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.crown.CrownCalibration
import com.RobinNotBad.BiliClient.ui.crown.CrownMode
import com.RobinNotBad.BiliClient.ui.crown.CrownPlan
import com.RobinNotBad.BiliClient.ui.crown.CrownPreferences
import com.RobinNotBad.BiliClient.ui.crown.CrownProfile
import com.RobinNotBad.BiliClient.util.TerminalDialog

/** 一次向导只改草稿。每步沿用终端的弹窗、圆屏安全区、主题和严格 M3 按钮。 */
internal class CrownGuide(private val activity: Activity, private val applied: () -> Unit) {
    private val detected = CrownPreferences.detected(activity)
    private var draft = CrownPreferences.load(detected)
    private var calibration = CrownCalibration()

    private fun text(id: Int, vararg values: Any) = activity.getString(id, *values)
    private fun speedLabels() = speeds.map { text(it) }

    fun choose() {
        val items = listOf(R.string.rotary_plan_auto, R.string.rotary_plan_system,
            R.string.rotary_plan_manual, R.string.rotary_plan_custom).map { text(it) }
        TerminalDialog.singleChoice(activity, text(R.string.rotary_plan), items, draft.mode.ordinal) { sheet, index ->
            sheet.dialog.dismiss()
            val mode = CrownMode.entries[index]
            if (mode == CrownMode.MANUAL) {
                chooseProfile()
            } else {
                val profile = when (mode) {
                    CrownMode.AUTO -> detected
                    CrownMode.SYSTEM -> CrownProfile.GENERIC
                    else -> draft.base
                }
                draft = draft.select(mode, profile)
                if (mode == CrownMode.CUSTOM) speed() else trial()
            }
        }.show()
    }

    private fun chooseProfile() {
        val profiles = CrownProfile.entries
        TerminalDialog.singleChoice(activity, text(R.string.rotary_plan_manual),
            profiles.map { profileName(activity, it) }, draft.base.ordinal) { sheet, index ->
            sheet.dialog.dismiss()
            draft = draft.select(CrownMode.MANUAL, profiles[index])
            trial()
        }.show()
    }

    fun speed() {
        TerminalDialog.singleChoice(activity, text(R.string.rotary_speed), speedLabels(), draft.speed) { sheet, index ->
            sheet.dialog.dismiss()
            if (draft.mode == CrownMode.SYSTEM) draft = draft.select(CrownMode.CUSTOM, detected)
            draft = draft.copy(speed = index)
            trial()
        }.show()
    }

    fun calibrate() {
        TerminalDialog.actionList(activity, text(R.string.rotary_calibrate), text(R.string.rotary_calibrate_desc),
            listOf(text(R.string.rotary_calibrate_start), text(R.string.rotary_trial_only))) {
            if (it == 0) capture(false) else trial()
        }.show()
    }

    private fun capture(fast: Boolean) {
        if (fast) calibration.retryFast() else calibration = CrownCalibration()
        var changedDevice = false
        fun ready() = if (fast) calibration.ready else calibration.slowReady
        fun progress() = text(R.string.rotary_progress, if (fast) calibration.fastCount else calibration.slowCount)
        TerminalDialog.crownPanel(activity, draft,
            text(if (fast) R.string.rotary_fast_title else R.string.rotary_slow_title),
            text(if (fast) R.string.rotary_fast_help else R.string.rotary_slow_help), progress(),
            secondary = text(R.string.rotary_retry), primary = text(R.string.rotary_next),
            // 换表冠后连慢转基准也要重采，避免只重试快转时始终拒收新来源。
            retry = { capture(fast && !changedDevice) }, ready = ::ready, next = {
                if (fast) {
                    draft = calibration.applyTo(draft)
                    trial()
                } else capture(true)
            }
        ) { turn, _, status ->
            val result = calibration.sample(turn.axis, turn.time, turn.device, fast)
            changedDevice = result == CrownCalibration.Result.CHANGED
            status(when (result) {
                CrownCalibration.Result.WRONG_DIRECTION -> text(R.string.rotary_wrong_direction)
                CrownCalibration.Result.SLOWER -> text(R.string.rotary_pause)
                CrownCalibration.Result.CHANGED -> text(R.string.rotary_changed)
                CrownCalibration.Result.READY -> text(R.string.rotary_ready)
                else -> progress()
            })
        }
    }

    private fun description(): String {
        if (draft.mode == CrownMode.SYSTEM) return text(R.string.rotary_plan_system_desc)
        val info = text(R.string.rotary_plan_summary, summary(activity, draft), text(speeds[draft.speed]))
        return if (draft.mode == CrownMode.CUSTOM)
            info + "\n" + text(R.string.rotary_confirm_factor, draft.calibration) else info
    }

    private fun trial() {
        val system = draft.mode == CrownMode.SYSTEM
        val title = if (calibration.ready) R.string.rotary_trial_calibrated else R.string.rotary_trial_title
        val setting = if (system) text(R.string.rotary_plan_system) else text(speeds[draft.speed])
        TerminalDialog.crownPanel(activity, draft, text(R.string.rotary_plan_summary, text(title), setting),
            text(R.string.rotary_trial_help), text(R.string.rotary_trial_px, 0),
            examples = (1..24).map { text(R.string.rotary_trial_row, it) },
            secondary = text(if (system) R.string.rotary_trial_change else R.string.rotary_trial_speed),
            primary = text(R.string.rotary_next), retry = { if (system) choose() else speed() }, next = ::confirm
        ) { turn, scroll, status ->
            turn.scroll(scroll, confined = true) { moved -> status(text(R.string.rotary_trial_px, moved)) }
        }
    }

    private fun confirm() {
        TerminalDialog.choice(activity, text(R.string.rotary_confirm),
            text(R.string.rotary_confirm_desc, description()), text(R.string.rotary_apply), text(R.string.rotary_return),
            onPrimary = {
                CrownPreferences.save(draft)
                Toast.makeText(activity, R.string.rotary_saved, Toast.LENGTH_SHORT).show()
                applied()
            },
            onSecondary = ::trial
        ).show()
    }

    companion object {
        private val speeds = listOf(R.string.rotary_speed_0, R.string.rotary_speed_1, R.string.rotary_speed_2,
            R.string.rotary_speed_3, R.string.rotary_speed_4)
        fun speedName(context: Context, plan: CrownPlan) = context.getString(speeds[plan.speed])

        private fun profileName(context: Context, profile: CrownProfile) = context.getString(when (profile) {
            CrownProfile.GENERIC -> R.string.rotary_profile_generic
            CrownProfile.OPPO -> R.string.rotary_profile_oppo
            CrownProfile.HUAWEI -> R.string.rotary_profile_huawei
            CrownProfile.XIAOMI -> R.string.rotary_profile_xiaomi
            CrownProfile.SAMSUNG -> R.string.rotary_profile_samsung
        })

        fun summary(context: Context, plan: CrownPlan): String {
            val mode = context.getString(when (plan.mode) {
                CrownMode.AUTO -> R.string.rotary_plan_auto
                CrownMode.SYSTEM -> R.string.rotary_plan_system
                CrownMode.CUSTOM -> R.string.rotary_plan_custom
                CrownMode.MANUAL -> R.string.rotary_plan_manual
            })
            if (plan.mode == CrownMode.SYSTEM) return mode
            return context.getString(R.string.rotary_plan_summary, mode, profileName(context, plan.base))
        }
    }
}
