package com.RobinNotBad.BiliClient.util.view

import com.RobinNotBad.BiliClient.util.SettingsKeys

/**
 * 圆屏适配（`player_ui_round`）与「界面边距」（`paddingH_percent` / `paddingTop_percent` /
 * `paddingBottom_percent`）的统一算法：把屏幕尺寸算成根布局该留的一圈内边距。
 *
 * <h3>为什么抽出来</h3>
 * 这段算术原先只写在 `BaseActivity.onCreate` 里，于是**只有继承 BaseActivity 的页面**才有圆屏
 * 适配——伪装页（`BluetoothDisguiseActivity` / `CalculatorDisguiseActivity` 继承
 * `AppCompatActivity`）用的是另抄一份、还把百分比当 dp 用的实现，效果差了十几倍。
 * 同一个设置项必须只有一份算法，这里就是那份；Android 侧取屏幕尺寸见 [physicalScreenSizePx]。
 *
 * 纯算术、无 Android 依赖，边界在 [RoundInsetsTest] 里钉死。
 */
object RoundInsets {

    /**
     * 圆屏适配时底部额外让出的屏高比例。
     *
     * 圆形表盘下方常有一条被表冠/下巴压住的区域，正文贴底会被挡住；[INSETS] 之外再让 3%。
     */
    const val ROUND_EXTRA_BOTTOM_RATIO = 0.03f

    /** 「界面边距」百分比的合法性上限，与设置页输入框的限制一致（0~30）。 */
    const val MAX_PADDING_PERCENT = 30

    /** `√2`：圆的内接正方形边长 = `直径 / √2`。 */
    private const val SQRT_2 = 1.4142135f

    /**
     * 「界面边距」三格的百分比（横向 / 上 / 下）。
     *
     * 26.12 之前只有横向 + 纵向两格，纵向同时作用于上下；反馈 #480 要求「只应用上边距」
     * （大 R 角挡住时间和左上角时只想把内容往下挪，不想连底部一起收），于是拆成三格。
     */
    data class PaddingPercents(val h: Int, val top: Int, val bottom: Int)

    /**
     * 「这个键从没写过」的哨兵：SharedPreferencesUtil 只能按 key 取值 + 默认值，
     * 没有「有没有这个键」的判据，用它来区分「没写过」与「写过 0」。
     */
    private const val ABSENT = -1

    /**
     * 读三格百分比，并把老用户的「纵向」值迁移成上 / 下两格。
     *
     * 迁移**只在这里做一次**，不散在三个调用点里：上、下两个键都还没写过、而旧的
     * `paddingV_percent` 有正值时，说明这位用户设过「纵向边距」，把同一个值同时写进上、下，
     * 升级后的观感与升级前一致；写完两个键就存在了，之后不会再进这条分支。
     *
     * 入参是读写函数而不是 SharedPreferencesUtil 本身，本对象保持纯算术，边界能在
     * [RoundInsetsTest] 里用假 Map 钉死；Android 侧取值走 `PaddingSettings.readPercents()`。
     */
    fun readPercents(
        getInt: (key: String, default: Int) -> Int,
        putInt: (key: String, value: Int) -> Unit
    ): PaddingPercents {
        val h = getInt(SettingsKeys.PADDING_H, 0)
        var top = getInt(SettingsKeys.PADDING_TOP, ABSENT)
        var bottom = getInt(SettingsKeys.PADDING_BOTTOM, ABSENT)
        if (top == ABSENT && bottom == ABSENT) {
            val legacyV = getInt(SettingsKeys.PADDING_V, ABSENT)
            if (legacyV > 0) {
                top = legacyV
                bottom = legacyV
                putInt(SettingsKeys.PADDING_TOP, top)
                putInt(SettingsKeys.PADDING_BOTTOM, bottom)
            }
        }
        return PaddingPercents(
            h = h.coerceIn(0, MAX_PADDING_PERCENT),
            top = top.coerceIn(0, MAX_PADDING_PERCENT),
            bottom = bottom.coerceIn(0, MAX_PADDING_PERCENT)
        )
    }

    /** 一圈内边距（px）。 */
    data class Insets(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        /** 四边都是 0。 */
        val isEmpty: Boolean
            get() = left <= 0 && top <= 0 && right <= 0 && bottom <= 0
    }

    /**
     * 算出该留的一圈内边距。
     *
     * 与 `BaseActivity.onCreate` 原先那段**逐字一致**（整数运算）：横向 `屏宽 × 横边距% / 100`，
     * 上边距 `屏高 × 上边距% / 100`、下边距 `屏高 × 下边距% / 100`（反馈 #480 起各算各的，
     * 不再共用一个「纵向」值），圆屏时底部再加 [ROUND_EXTRA_BOTTOM_RATIO]。
     * 多出来的一点是把百分比夹到 `0~30`：设置页只允许 0~30，但恢复备份/改库可能塞进更离谱的值
     * （50% 会让内容宽度算成负数），这里统一按上限收口。
     *
     * @param round 圆屏适配开关（`SettingsKeys.UI_ROUND`）
     */
    fun compute(
        screenWidthPx: Int,
        screenHeightPx: Int,
        padHPercent: Int,
        padTopPercent: Int,
        padBottomPercent: Int,
        round: Boolean
    ): Insets {
        val h = screenWidthPx * padHPercent.coerceIn(0, MAX_PADDING_PERCENT) / 100
        val top = screenHeightPx * padTopPercent.coerceIn(0, MAX_PADDING_PERCENT) / 100
        val bottom = screenHeightPx * padBottomPercent.coerceIn(0, MAX_PADDING_PERCENT) / 100
        val extraBottom = if (round) (screenHeightPx * ROUND_EXTRA_BOTTOM_RATIO).toInt() else 0
        return Insets(left = h, top = top, right = h, bottom = bottom + extraBottom)
    }

    /**
     * 圆的内接正方形要求四边各留多少（px）：`(1 - 1/√2) / 2 × 直径 ≈ 0.1464 × 直径`。
     *
     * 380 的表盘上是 55px——比「界面边距」5% 的 19px 大得多。整屏铺满的伪装界面（计算器那种
     * 4×4 键盘）只有收进这个方框里，四个角的按键才真的落在圆内、点得到。
     */
    fun inscribedInsetPx(diameterPx: Int): Int =
        kotlin.math.ceil(diameterPx.coerceAtLeast(0) * (1f - 1f / SQRT_2) / 2f).toInt()
}
