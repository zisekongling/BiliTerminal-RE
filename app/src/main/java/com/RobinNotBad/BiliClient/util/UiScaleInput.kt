package com.RobinNotBad.BiliClient.util

/**
 * 「布局适配」页三个输入框的解析与范围校验。
 *
 * <p>为什么要单独抽出来：这三个框都是 `EditText`，`inputType=numberDecimal` / `number`
 * **只约束软键盘**，粘贴、IME 直接提交、无障碍服务都能把任意文字塞进去。旧代码直接
 * `text.toFloat()` / `toInt()`，于是线上真出现过两次 `NumberFormatException`
 * （`For input string: "界面大小"` 和 `"确认设置"`——都是页面自己的文案，疑似被粘贴进去的），
 * 每次都在点「确认设置」时整页崩掉。
 *
 * <p>这里用 `toFloatOrNull` / `toIntOrNull`：非法内容返回 `null`，调用方跳过写盘，
 * 页面照常关闭。范围校验与旧代码完全一致（DPI 0.1~10，边距 ≤30），不做额外收紧。
 *
 * <p>本文件还持有**密度决策**（[resolveDensityDpi] / [DENSITY_MIN]，反馈 #225）：它和这里的
 * 输入框解析是同一件事的两半——输入框决定「倍数是多少」，决策函数决定「最终用哪个 DPI」。
 * 两者都是纯逻辑、都能在 JVM 上单测，所以放同一个文件，不再散进 Activity。
 */
object UiScaleInput {

    const val DPI_MIN = 0.1f
    const val DPI_MAX = 10.0f

    const val FONT_SCALE_MIN = 0.5f
    const val FONT_SCALE_MAX = 2.0f
    const val FONT_SCALE_DEFAULT = 1.0f

    /** 「界面大小」的历史有效范围；它与布局适配页「设置 Density」的 0.1~10 是两项不同设置。 */
    const val UI_SIZE_MIN = 0.25f
    const val UI_SIZE_MAX = 5.0f

    @JvmStatic
    fun parseUiSizeScale(text: CharSequence?): Float? {
        val value = text?.toString()?.trim()?.replace(',', '.')?.toFloatOrNull() ?: return null
        return value.takeIf { it in UI_SIZE_MIN..UI_SIZE_MAX && !it.isNaN() }
    }

    /** 读侧遇到历史非法值统一回默认 1.0，避免把脏数据显示成当前倍率。 */
    @JvmStatic
    fun validUiSizeScale(value: Float): Float =
        value.takeIf { it in UI_SIZE_MIN..UI_SIZE_MAX && !it.isNaN() } ?: 1.0f

    fun parseFontScale(text: String): Float? =
        text.trim().replace(',', '.').toFloatOrNull()?.takeIf { it in FONT_SCALE_MIN..FONT_SCALE_MAX }

    fun validFontScale(value: Float): Float =
        value.takeIf { it in FONT_SCALE_MIN..FONT_SCALE_MAX } ?: FONT_SCALE_DEFAULT

    /** 1× 保留原行为：接管密度时基准是 1，否则保留系统字体设置。 */
    fun resolveFontScale(systemFontScale: Float, densityChanged: Boolean, multiplier: Float): Float {
        val base = if (densityChanged) 1f else systemFontScale
        return base * validFontScale(multiplier)
    }

    /** 边距只卡上限，与旧代码一致（负值照旧放行，避免顺手改行为）。 */
    const val PADDING_MAX = 30

    /** 解析界面缩放倍数；非数字或超出 0.1~10 都返回 `null`。 */
    @JvmStatic
    fun parseDpi(text: CharSequence?): Float? =
        text?.toString()?.trim()?.toFloatOrNull()?.takeIf { it >= DPI_MIN && it <= DPI_MAX }

    /** 解析边距百分比；非数字或大于 30 返回 `null`。 */
    @JvmStatic
    fun parsePadding(text: CharSequence?): Int? =
        text?.toString()?.trim()?.toIntOrNull()?.takeIf { it <= PADDING_MAX }

    /**
     * 解析「顶栏高度」（dp）；非数字返回 `null`。
     *
     * 这里**只判能不能解析**，上下限交给 `ui/widget/TopbarHeightPolicy.clampDp`：
     * 读侧（`BaseActivity`）本来就要再钳一次，上限只该有一个定义处，否则两处漂移。
     */
    @JvmStatic
    fun parseTopbarHeight(text: CharSequence?): Int? =
        text?.toString()?.trim()?.toIntOrNull()

    /**
     * 解析「设置Density」（绝对 DPI）的输入；非法输入返回 `null`，调用方跳过写盘。
     *
     * 只有两种输入被接受：[DENSITY_UNSET]（-1，恢复默认）与 ≥ [DENSITY_MIN] 的绝对值。
     *
     * 为什么单独抽一条：这个框原先在 `SettingGroupActivity` 的写盘处直接
     * `toIntOrNull()` + `>= 72` 判定（阈值还是裸写的字面量），于是「改回默认」这条路是断的——
     * 默认值本身就是 -1，用户照着它输入 -1 会被静默丢弃，存档永远停在旧值（线上反馈
     * 「默认是 -1，可是设置不回去了」即此）。现在阈值与哨兵值各只有一处定义。
     */
    @JvmStatic
    fun parseDensity(text: CharSequence?): Int? {
        val value = text?.toString()?.trim()?.toIntOrNull() ?: return null
        if (value == DENSITY_UNSET) return DENSITY_UNSET
        return value.takeIf { it >= DENSITY_MIN }
    }

    // ---- 密度（反馈 #225：字体大小不统一） ----

    /**
     * 「绝对 DPI」的有效下限：低于它就当没设置。
     *
     * 这个 72 以前在 `BaseActivity.kt:201` 与设置页写盘处（`SettingGroupActivity`「设置Density」
     * 分支）各写一遍字面量，两边一旦漂移就会出现「存进去了但不生效 / 明明没存却生效」。
     * 现在只在这里定义一次，读侧统一引用。
     */
    const val DENSITY_MIN = 72

    /**
     * 「设置Density」的「未设置」哨兵值：-1 表示不覆盖绝对 DPI，按默认密度（系统基线 × 界面大小）走。
     *
     * 它同时是读侧的默认口径（偏好缺失时 `getInt(DENSITY, -1)`）与写侧 [parseDensity] 接受的
     * 「恢复默认」输入，两边必须同一个字面量。
     */
    const val DENSITY_UNSET = -1

    /**
     * 「当前该用多少 DPI」的**唯一**决策点。
     *
     * <p>为什么必须收成一处：密度原先有两条互不相干的算法——
     * `BiliTerminal.getFitDisplayContext` 只认**倍数**（`dpi` 偏好，默认 1.0，见 BiliTerminal.kt:208 与
     * 那里的 `densityDpi * dpiTimes`），`BaseActivity.setDensity` 只认**绝对值**（`density` 偏好，默认 -1，
     * 见 BaseActivity.kt:200-203）。于是同一个进程里页面走绝对值、Application context（Toast、
     * `ToolsUtil.dp2px/sp2px`）走倍数，两边算出来的像素天然对不上；用户在设置里改了其中一个，
     * 另一个也不会跟着动。反馈 #225 里「有的字大、有的字小」正是这种多答案的直接后果。
     *
     * 绝对 DPI 有效时作为基准，否则取系统 DPI。再乘界面倍率并截断到整数。
     * 非法倍率按 1 倍处理，保留用户选定的基准。
     *
     * @param baseDensityDpi 系统基线 DPI，**必须**是未被本应用覆写过的值
     *   （`BiliTerminal.getFitDisplayContext` 传的是入参 context 自己的 `displayMetrics.densityDpi`，
     *   重复调用不会把倍数乘两次）
     * @param absoluteDensityDpi `density` 偏好原值，未设置传 -1
     * @param times `dpi` 偏好（界面缩放倍数）
     */
    @JvmStatic
    fun resolveDensityDpi(baseDensityDpi: Int, absoluteDensityDpi: Int, times: Float): Int {
        val density = if (absoluteDensityDpi >= DENSITY_MIN) absoluteDensityDpi else baseDensityDpi
        if (density <= 0 || times !in DPI_MIN..DPI_MAX || times == 1f) return density
        return (density * times).toInt().coerceAtLeast(1)
    }

    /** 窗口像素数固定，资源分档需要的 dp 随 DPI 反向变化。保留系统未定义的尺寸。 */
    fun windowSizeDp(sizeDp: Int, sourceDpi: Int, targetDpi: Int): Int {
        if (sizeDp <= 0 || sourceDpi <= 0 || targetDpi <= 0 || sourceDpi == targetDpi) return sizeDp
        val rounded = (sizeDp.toLong() * sourceDpi + targetDpi / 2) / targetDpi
        return rounded.coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
    }
}
