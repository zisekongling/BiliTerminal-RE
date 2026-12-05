package com.RobinNotBad.BiliClient.activity.settings

import kotlin.math.abs

/**
 * 「界面缩放」的四档 + 自定义。
 *
 * 原来「界面大小」（[SettingsKeys.DPI] 倍率，float）和「设置Density」（[SettingsKeys.DENSITY]
 * 绝对 dpi，int）两个入口都在调同一件事——整页缩放，用户得自己判断该动哪个。现在合成一档
 * 选择：选档位直接写 DPI 并把 DENSITY 归位（[DEFAULT_DENSITY]），想细调就选「自定义」露出
 * 倍率输入框。
 *
 * 这里全是纯函数，不碰 SharedPreferences，方便单测。
 */
object UiScaleTiers {

    const val SMALL = "small"
    const val STANDARD = "standard"
    const val LARGE = "large"
    const val XLARGE = "xlarge"
    const val CUSTOM = "custom"

    /** 没存过档位时的默认值。 */
    const val DEFAULT = STANDARD

    /** 与 [SettingsKeys.DENSITY] 的「跟随系统」取值一致。 */
    const val DEFAULT_DENSITY = -1

    /** 界面缩放的默认倍率。 */
    const val DEFAULT_DPI = 1.0f

    /** 档位顺序即选项顺序，最后一档是「自定义」。 */
    val ALL: List<String> = listOf(SMALL, STANDARD, LARGE, XLARGE, CUSTOM)

    /** 档位对应的倍率；「自定义」没有固定倍率，返回 null。 */
    fun dpiOf(tier: String): Float? = when (tier) {
        SMALL -> 0.85f
        STANDARD -> DEFAULT_DPI
        LARGE -> 1.15f
        XLARGE -> 1.3f
        else -> null
    }

    /** 倍率落在哪一档；不在任何档位上（老用户手调过的值）返回 null。 */
    fun tierOf(dpi: Float): String? {
        for (tier in ALL) {
            val value = dpiOf(tier) ?: continue
            if (abs(value - dpi) < 0.005f) return tier
        }
        return null
    }

    /**
     * 界面上该显示哪一档。
     *
     * - 存过「自定义」→ 自定义（哪怕倍率碰巧等于某档，也尊重用户的选择）；
     * - 从没存过档位、但老用户只调过 Density → 自定义，否则会显示「标准」却不是标准；
     * - 其余按当前倍率反推；倍率不在任何档位上 → 自定义。
     */
    fun resolve(storedTier: String?, dpi: Float, density: Int): String {
        if (storedTier == CUSTOM) return CUSTOM
        if (storedTier == null && density != DEFAULT_DENSITY) return CUSTOM
        return tierOf(dpi) ?: CUSTOM
    }

    /** 选档后该写进 [SettingsKeys.DPI] 的值；「自定义」保持原倍率不动。 */
    fun dpiAfterPick(tier: String, currentDpi: Float): Float = dpiOf(tier) ?: currentDpi
}
