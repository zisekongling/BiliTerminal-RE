package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.ui.shortvideo.ShortVideoTheme
import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * 主题语义配色的对比度基线（ratchet）单测。
 *
 * 只量界面上真实配对的「前景 → 背景」，不把色表字段两两相乘：
 * - 三级正文文字：`TEXT_PRIMARY / TEXT_SECONDARY / TEXT_TERTIARY` 分别压在
 *   `BACKGROUND / CARD / SURFACE` 上；
 * - 实底上的配套前景：`ON_PRIMARY / ON_CARD / ON_BACKGROUND / ON_SURFACE`
 *   分别压在它的同名底色上；
 * - 主题强调色作为文字：`PRIMARY` 压在 `BACKGROUND / CARD` 上，`LINK` 压在
 *   `BACKGROUND / CARD / SURFACE` 上；
 * - 状态色作为文字：`SUCCESS`（如免费角标）、`ERROR`（危险操作）、`VIP_COLOR`
 *   （如会员角标）压在 `CARD` 上。`WARNING / INFO` 目前只作图标色，不在此列。
 *
 * 基线记录的是当前实测值（向下截到千分位），不是 WCAG AA 的合格线。
 * 现有配色里本来就有低于 4.5、甚至低于 3 的组合，这一层只防止它们在无人察觉时
 * 继续变暗、变糊（例如暗底压黑字、亮底压白字）；要判是否达到无障碍标准是另一层的事。
 *
 * ratchet 规则：每个实测值只要求 **不低于** 对应基线。调色板把对比度抬高不需要改这里；
 * 如果确实要调低，必须在同一处显式下调基线并说明原因，不能靠改渲染代码悄悄绕过。
 */
class ColorSchemeContrastTest {

    private val fakePrefs = FakeSharedPreferences()

    @Before
    fun setUp() {
        SharedPreferencesUtil.sharedPreferences = fakePrefs
        fakePrefs.edit().clear().apply()
        // 固定到不带调色板、非严格 M3 的 7 套主题；严格 M3 会强制去暗色表，不在本层范围。
        AppearanceManager.setUiStyle(UiStyle.M3)
        AppearanceManager.setTheme(ColorScheme.THEME_DEFAULT)
        AppearanceManager.setColorMode(ColorMode.DARK)
    }

    @After
    fun tearDown() {
        SharedPreferencesUtil.sharedPreferences = null
        ColorScheme.invalidateCache()
    }

    /**
     * 一组主题 × 明暗模式，顺序与每条基线里的 14 个数值一一对应：
     * 先是 7 套主题的暗色，再是同样 7 套主题的亮色。
     */
    private val states = listOf(
        ThemeState(ColorScheme.THEME_BILIBILI_PINK, "BilibiliPink", ColorMode.DARK),
        ThemeState(ColorScheme.THEME_ZHIHU_BLUE, "ZhihuBlue", ColorMode.DARK),
        ThemeState(ColorScheme.THEME_IQIYI_GREEN, "IQIYIGreen", ColorMode.DARK),
        ThemeState(ColorScheme.THEME_PURPLE_FANTASY, "PurpleFantasy", ColorMode.DARK),
        ThemeState(ColorScheme.THEME_RAINBOW_FANTASY, "RainbowFantasy", ColorMode.DARK),
        ThemeState(ColorScheme.THEME_CLASSIC_GRAY, "ClassicGray", ColorMode.DARK),
        ThemeState(ColorScheme.THEME_CLASSIC_TERMINAL, "ClassicTerminal", ColorMode.DARK),
        ThemeState(ColorScheme.THEME_BILIBILI_PINK, "BilibiliPink", ColorMode.LIGHT),
        ThemeState(ColorScheme.THEME_ZHIHU_BLUE, "ZhihuBlue", ColorMode.LIGHT),
        ThemeState(ColorScheme.THEME_IQIYI_GREEN, "IQIYIGreen", ColorMode.LIGHT),
        ThemeState(ColorScheme.THEME_PURPLE_FANTASY, "PurpleFantasy", ColorMode.LIGHT),
        ThemeState(ColorScheme.THEME_RAINBOW_FANTASY, "RainbowFantasy", ColorMode.LIGHT),
        ThemeState(ColorScheme.THEME_CLASSIC_GRAY, "ClassicGray", ColorMode.LIGHT),
        ThemeState(ColorScheme.THEME_CLASSIC_TERMINAL, "ClassicTerminal", ColorMode.LIGHT)
    )

    /**
     * 真实语义配对的对比度下限。
     *
     * 每行的 14 个值按 [states] 排列，分两行书写：前 7 个是暗色，后 7 个是亮色。
     * 值由现有 [ColorScheme] 取色后用 [ShortVideoTheme.contrastRatio] 计算并向下截到千分位。
     */
    private val pairs = listOf(
        // 三级正文：场景卡 / 页面底 / 卡片容器内都在用这些组合。
        pair("TEXT_PRIMARY", "BACKGROUND", { ColorScheme.TEXT_PRIMARY }, { ColorScheme.BACKGROUND },
            14.207, 15.830, 16.009, 14.787, 15.975, 13.258, 16.292,
            12.968, 13.598, 13.439, 13.828, 13.275, 13.603, 11.697
        ),
        pair("TEXT_PRIMARY", "CARD", { ColorScheme.TEXT_PRIMARY }, { ColorScheme.CARD },
            11.788, 13.134, 13.283, 12.269, 13.255, 11.000, 11.741,
            14.797, 15.492, 15.280, 15.691, 15.144, 15.469, 14.317
        ),
        pair("TEXT_PRIMARY", "SURFACE", { ColorScheme.TEXT_PRIMARY }, { ColorScheme.SURFACE },
            12.773, 14.232, 14.393, 13.294, 14.362, 11.920, 11.741,
            13.978, 14.615, 14.369, 14.802, 14.298, 14.684, 13.240
        ),
        pair("TEXT_SECONDARY", "BACKGROUND", { ColorScheme.TEXT_SECONDARY }, { ColorScheme.BACKGROUND },
            6.880, 8.234, 11.250, 8.157, 9.767, 5.645, 9.735,
            5.423, 5.402, 5.232, 6.304, 5.687, 5.676, 4.485
        ),
        pair("TEXT_SECONDARY", "CARD", { ColorScheme.TEXT_SECONDARY }, { ColorScheme.CARD },
            5.708, 6.832, 9.334, 6.768, 8.104, 4.684, 7.015,
            6.188, 6.154, 5.949, 7.153, 6.487, 6.455, 5.490
        ),
        pair("TEXT_SECONDARY", "SURFACE", { ColorScheme.TEXT_SECONDARY }, { ColorScheme.SURFACE },
            6.185, 7.403, 10.114, 7.334, 8.781, 5.075, 7.015,
            5.846, 5.806, 5.594, 6.748, 6.125, 6.128, 5.077
        ),
        pair("TEXT_TERTIARY", "BACKGROUND", { ColorScheme.TEXT_TERTIARY }, { ColorScheme.BACKGROUND },
            3.370, 4.080, 6.603, 3.878, 6.058, 3.176, 5.892,
            2.748, 2.700, 2.651, 3.029, 2.745, 2.803, 2.508
        ),
        pair("TEXT_TERTIARY", "CARD", { ColorScheme.TEXT_TERTIARY }, { ColorScheme.CARD },
            2.796, 3.385, 5.479, 3.218, 5.026, 2.635, 4.246,
            3.135, 3.076, 3.014, 3.437, 3.132, 3.188, 3.070
        ),
        pair("TEXT_TERTIARY", "SURFACE", { ColorScheme.TEXT_TERTIARY }, { ColorScheme.SURFACE },
            3.029, 3.668, 5.937, 3.487, 5.446, 2.855, 4.246,
            2.962, 2.902, 2.834, 3.242, 2.957, 3.026, 2.839
        ),
        // 实底配套前景：选中态按钮是 ON_PRIMARY 压 PRIMARY；其余三组是 M3 的角色定义。
        pair("ON_PRIMARY", "PRIMARY", { ColorScheme.ON_PRIMARY }, { ColorScheme.PRIMARY },
            2.758, 4.817, 1.844, 7.107, 2.775, 3.048, 2.140,
            2.758, 4.817, 3.129, 7.107, 3.250, 4.169, 2.140
        ),
        pair("ON_CARD", "CARD", { ColorScheme.ON_CARD }, { ColorScheme.CARD },
            11.788, 13.134, 13.283, 12.269, 13.255, 11.000, 11.741,
            14.797, 15.492, 15.280, 15.691, 15.144, 15.469, 14.317
        ),
        pair("ON_BACKGROUND", "BACKGROUND", { ColorScheme.ON_BACKGROUND }, { ColorScheme.BACKGROUND },
            14.207, 15.830, 16.009, 14.787, 15.975, 13.258, 16.292,
            12.968, 13.598, 13.439, 13.828, 13.275, 13.603, 11.697
        ),
        pair("ON_SURFACE", "SURFACE", { ColorScheme.ON_SURFACE }, { ColorScheme.SURFACE },
            12.773, 14.232, 14.393, 13.294, 14.362, 11.920, 11.741,
            13.978, 14.615, 14.369, 14.802, 14.298, 14.684, 13.240
        ),
        // 强调色作为文字：按钮 / 选中标签 / 排名等，链接另含私信气泡的 SURFACE 底。
        pair("PRIMARY", "BACKGROUND", { ColorScheme.PRIMARY }, { ColorScheme.BACKGROUND },
            6.194, 3.547, 9.264, 2.404, 6.158, 5.605, 7.612,
            2.278, 3.986, 2.593, 5.890, 2.681, 3.442, 2.100
        ),
        pair("PRIMARY", "CARD", { ColorScheme.PRIMARY }, { ColorScheme.CARD },
            5.139, 2.943, 7.687, 1.995, 5.109, 4.651, 5.485,
            2.599, 4.541, 2.948, 6.684, 3.059, 3.914, 2.570
        ),
        pair("LINK", "BACKGROUND", { ColorScheme.LINK }, { ColorScheme.BACKGROUND },
            9.477, 7.571, 11.846, 7.950, 7.280, 9.477, 11.646,
            2.907, 4.772, 3.697, 7.118, 3.085, 3.203, 2.954
        ),
        pair("LINK", "CARD", { ColorScheme.LINK }, { ColorScheme.CARD },
            7.863, 6.282, 9.829, 6.596, 6.041, 7.863, 8.392,
            3.317, 5.437, 4.203, 8.077, 3.520, 3.643, 3.616
        ),
        pair("LINK", "SURFACE", { ColorScheme.LINK }, { ColorScheme.SURFACE },
            8.520, 6.807, 10.650, 7.148, 6.545, 8.520, 8.392,
            3.134, 5.129, 3.952, 7.620, 3.323, 3.458, 3.344
        ),
        // 状态色作为文字：免费角标、危险操作、会员角标。
        pair("SUCCESS", "CARD", { ColorScheme.SUCCESS }, { ColorScheme.CARD },
            6.258, 6.258, 6.258, 6.258, 6.258, 6.258, 13.068,
            2.134, 2.135, 2.134, 2.130, 2.132, 2.126, 3.213
        ),
        pair("ERROR", "CARD", { ColorScheme.ERROR }, { ColorScheme.CARD },
            3.900, 3.900, 3.900, 3.900, 3.900, 5.078, 5.485,
            3.425, 3.427, 3.425, 3.419, 3.421, 2.620, 2.570
        ),
        pair("VIP_COLOR", "CARD", { ColorScheme.VIP_COLOR }, { ColorScheme.CARD },
            5.139, 2.943, 7.687, 1.995, 5.109, 4.651, 5.485,
            2.599, 4.541, 2.948, 6.684, 3.059, 3.914, 2.570
        )
    )

    @Test
    fun semanticColorPairs_doNotFallBelowBaseline() {
        var compared = 0
        val failures = ArrayList<String>()

        for ((index, state) in states.withIndex()) {
            AppearanceManager.setTheme(state.themeKey)
            AppearanceManager.setColorMode(state.mode)
            for (pair in pairs) {
                assertEquals(
                    "${pair.foregroundName} on ${pair.backgroundName} 的基线必须覆盖全部状态",
                    states.size, pair.floors.size
                )
                val actual = ShortVideoTheme.contrastRatio(pair.foreground(), pair.background())
                val baseline = pair.floors[index]
                compared++
                if (actual + RATIO_EPSILON < baseline) {
                    failures += "${state.label} ${state.mode}: ${pair.foregroundName} on ${pair.backgroundName} " +
                        "实测 ${formatRatio(actual)} < 基线 ${formatRatio(baseline)}"
                }
            }
        }

        assertEquals("每个主题 × 明暗状态都必须比较全部真实配对", states.size * pairs.size, compared)
        if (failures.isNotEmpty()) {
            val report = buildString {
                append("主题语义配色的对比度跌破基线（")
                append(failures.size)
                append(" 项）：\n")
                failures.forEach { append("  ").append(it).append('\n') }
                append("基线是下限。若是有意下调对比度，请在 ColorSchemeContrastTest 里显式下调对应基线并写明原因。")
            }
            assertTrue(report, false)
        }
    }

    private fun pair(
        foregroundName: String,
        backgroundName: String,
        foreground: () -> Int,
        background: () -> Int,
        vararg floors: Double
    ): SemanticPair = SemanticPair(
        foregroundName,
        backgroundName,
        foreground,
        background,
        floors.toList()
    )

    private fun formatRatio(value: Double): String =
        String.format(Locale.ROOT, "%.3f", value)

    private data class ThemeState(val themeKey: String, val label: String, val mode: String)

    private data class SemanticPair(
        val foregroundName: String,
        val backgroundName: String,
        val foreground: () -> Int,
        val background: () -> Int,
        val floors: List<Double>
    )

    private companion object {
        /** 仅吸收浮点运算的末位误差；实际的基线下调以千分位为最小步长。 */
        const val RATIO_EPSILON = 1e-9
    }
}
