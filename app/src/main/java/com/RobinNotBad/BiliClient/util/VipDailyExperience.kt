package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.VipApi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 大会员「每日 10 经验」的自动领取（26.12.12）。
 *
 * **为什么挂在冷启动而不是后台定时**：本项目不引入 WorkManager / AlarmManager（见 `AGENTS.md`
 * 与 `BiliTerminal.onCreate` 里未读检查、追番提醒那几处的注释）——手表上后台唤醒的耗电代价远大于
 * 「今天晚一点领到」。所以它只在 [runOnStartup]（由 `BiliTerminal.onCreate` 在后台线程调一次）
 * 里勾一次，代价是当天一次都没打开应用就领不到。
 *
 * 判定与落盘都收在这里，Activity / Application 只负责调一声：
 * - 开关 [SettingsKeys.VIP_EXPERIENCE_AUTO_CLAIM] **默认关**，由用户自己打开；
 * - 一天最多领一次：成功（或服务端说「今日已领」）后把当天日期写进 [KEY_DONE_DAY]，当天再启动直接跳过；
 * - 未登录 / 非大会员**不发领取请求**（设置页里这一行也会被禁用，见 `SettingGroupActivity`）；
 * - 请求失败**不写日期**，下次启动重试；只有真失败才提示用户，成功静默（免得每次冷启动弹一句）。
 *
 * 接口与返回码来自公开快照 `bilibili-API/docs/vip/action.md` 的「大会员每日经验」一节，
 * 实现见 [VipApi.addExperience]。
 */
object VipDailyExperience {

    private const val TAG = "VipDailyExperience"

    /** 开关默认值：新增的自动写操作先由用户自己打开，老用户升级后行为不变。 */
    const val DEFAULT_ENABLED = false

    /**
     * 「今天已经不需要再领」的日期（`yyyy-MM-dd`，本地时区）。
     *
     * 成功与「今日已领」（69198）都写它；**请求失败不写**，否则当天就没有重试机会了。
     * 这是内部记账键，不出现在设置页，所以不放进 `SettingsKeys`。
     */
    private const val KEY_DONE_DAY = "vip_experience_done_day"

    /** 领取接口返回值的处置。 */
    enum class Outcome {
        /** 这一次真领到了。 */
        CLAIMED,

        /** 服务端说今天已经领过（69198）：同样算今天的事办完了，不再重试。 */
        ALREADY_CLAIMED,

        /** 静默跳过：未登录 / CSRF 失效 / 请求频繁——都不是需要打扰用户的问题。 */
        SILENT_SKIP,

        /** 真失败（网络异常、未知返回码）：要提示用户，并留到下次启动重试。 */
        FAILED
    }

    /**
     * 返回码 → 处置。纯函数，便于 JVM 单测（不碰 Context / 网络）。
     *
     * 码值口径：`0` 成功（`is_grant` 表示这次到底发没发经验）、`69198` 经验已经领取、
     * `-101` 账号未登录、`-111` csrf 校验失败、`6034007` 请求频繁（见上面那份公开快照）。
     *
     * `code == 0` 但 `is_grant == false` 按「今日已领」处理：服务端说成功却没发经验，
     * 再重试也不会多发一份，倒不如记成今天办完了，免得每次冷启动都白试一次。
     *
     * `6034007` 归到静默跳过而不是失败：它多半是刚在别处领过/连点了两下，过几分钟自己就好了，
     * 为它弹一句「领取失败」只会让用户以为功能坏了。
     */
    @JvmStatic
    fun classify(code: Int, isGrant: Boolean): Outcome = when {
        code == 0 -> if (isGrant) Outcome.CLAIMED else Outcome.ALREADY_CLAIMED
        code == 69198 -> Outcome.ALREADY_CLAIMED
        code == -101 || code == -111 || code == 6034007 -> Outcome.SILENT_SKIP
        else -> Outcome.FAILED
    }

    /**
     * 这次启动要不要去领。纯函数：开关、登录态、大会员判定与「今天是否已经办完」都在这里。
     *
     * [doneDay] 与 [today] 都是 `yyyy-MM-dd`；`doneDay != today` 才认为今天还没办。
     * 用户把系统日期往回调一天时会再领一次，但服务端按账号一天只发一次，最多回一个 69198，
     * 不会多领——所以这里不需要额外的防倒退逻辑。
     */
    @JvmStatic
    fun shouldAttempt(
        enabled: Boolean,
        loggedIn: Boolean,
        vip: Boolean,
        today: String,
        doneDay: String
    ): Boolean = enabled && loggedIn && vip && today.isNotEmpty() && doneDay != today

    /** 本地日期键（`yyyy-MM-dd`）。 */
    @JvmStatic
    fun dayKey(nowMs: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    /**
     * 冷启动钩子：由 `BiliTerminal.onCreate` 在后台线程调一次。
     *
     * 只做「该不该领、领没领到」两件事；任何异常都只记日志（外加用户明确要求的失败提示），
     * 绝不影响启动流程，也不往上层抛。
     */
    @JvmStatic
    fun runOnStartup() {
        if (SharedPreferencesUtil.sharedPreferences == null) return
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.VIP_EXPERIENCE_AUTO_CLAIM, DEFAULT_ENABLED)) return
        if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) == 0L) return

        val today = dayKey(System.currentTimeMillis())
        val doneDay = SharedPreferencesUtil.getString(KEY_DONE_DAY, "")
        if (doneDay == today) return

        // 先用本地缓存判一次大会员（免掉一次 nav 请求）；缓存说「不是」才去问一次真实状态——
        // 否则从没刷新过账号状态的机器（新装、刚登录就进设置）会永远领不到。
        var state = AccountStateStore.cached()
        if (!state.vip) state = AccountStateStore.refresh()

        if (!shouldAttempt(true, state.loggedIn, state.vip, today, doneDay)) {
            Logu.d(TAG, "本次跳过：登录=${state.loggedIn} 大会员=${state.vip}")
            return
        }

        try {
            val result = VipApi.addExperience()
            val code = result.optInt("code", -1)
            val isGrant = result.optJSONObject("data")?.optBoolean("is_grant", false) == true
            if (code != 0) Logu.w(TAG, "领取返回：code=$code message=${result.optString("message")}")
            when (classify(code, isGrant)) {
                Outcome.CLAIMED -> {
                    SharedPreferencesUtil.putString(KEY_DONE_DAY, today)
                    Logu.i(TAG, "已自动领取今日大会员经验")
                }

                Outcome.ALREADY_CLAIMED -> {
                    SharedPreferencesUtil.putString(KEY_DONE_DAY, today)
                    Logu.i(TAG, "今日经验此前已领取，记为今天已完成")
                }

                Outcome.SILENT_SKIP -> Logu.w(TAG, "静默跳过（登录/CSRF/请求频繁）")

                Outcome.FAILED -> {
                    Logu.w(TAG, "自动领取失败，下次启动重试")
                    notifyFailed()
                }
            }
        } catch (e: Exception) {
            // 网络异常、解析异常都按失败处理：不写日期，下次冷启动重试
            Logu.w(TAG, "自动领取异常，下次启动重试：${e.message}")
            notifyFailed()
        }
    }

    /** 失败提示：用户明确要「只在失败时提示」，成功保持静默。 */
    private fun notifyFailed() {
        val context = BiliTerminal.context ?: return
        MsgUtil.showMsg(context.getString(R.string.msg_vip_experience_auto_failed))
    }
}
