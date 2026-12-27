package com.RobinNotBad.BiliClient.ui.appearance

import kotlin.math.min

/**
 * 液态玻璃渲染参数（纯计算，无 Android 依赖，供 JVM 单测）。
 *
 * 解决两个已知观感问题：
 * 1. 旧纹理缩放 `min(0.5f, 400f / maxDim)` 在手表上仅 233×233、在手机上更低，双线性放大后明显发糊；
 *    改为最长边上限 720px 且不超过 1.0×，手表屏可 1:1 采样，手机也能兼顾清晰度与内存。
 * 2. 旧配色公式 `image * 0.66 + tint` 在亮色模式叠加 `+0.58`（输入 ≥0.63 即过曝成纯白），
 *    在暗色模式压到 `lumaCap = 0.40` 且叠加偏暗导致欠曝发闷。改为温和增益 + 亮暗双端亮度夹取
 *    （[lumaFloor]..[lumaCap]），并下调 Canvas 兼容层的底色不透明度。
 */
internal object LiquidGlassTuning {
    private const val MAX_TEXTURE_DIM = 720f

    internal data class Optics(
        val imageGain: Float,
        val tint: FloatArray,
        val gleamColor: FloatArray,
        val lumaFloor: Float,
        val lumaCap: Float,
        val fallbackTintAlpha: Int
    )

    fun backdropScale(width: Int, height: Int): Float {
        val longest = maxOf(width, height)
        if (longest <= 0) return 1f
        return min(1f, MAX_TEXTURE_DIM / longest.toFloat())
    }

    fun optics(light: Boolean): Optics = if (light) {
        Optics(
            imageGain = 0.76f,
            tint = floatArrayOf(0.14f, 0.14f, 0.16f),
            gleamColor = floatArrayOf(1f, 0.99f, 1f),
            lumaFloor = 0.58f,
            lumaCap = 0.90f,
            fallbackTintAlpha = 96
        )
    } else {
        Optics(
            imageGain = 0.86f,
            tint = floatArrayOf(0.055f, 0.055f, 0.075f),
            gleamColor = floatArrayOf(0.96f, 0.95f, 1f),
            lumaFloor = 0.16f,
            lumaCap = 0.46f,
            fallbackTintAlpha = 72
        )
    }

    /** 与 `liquid_lens.agsl` 同口径的单像素曝光计算（不含边缘折射与高光），供单测验证明暗均衡。 */
    fun shadeGlass(r: Float, g: Float, b: Float, optics: Optics): FloatArray {
        var gr = r * optics.imageGain + optics.tint[0]
        var gg = g * optics.imageGain + optics.tint[1]
        var gb = b * optics.imageGain + optics.tint[2]
        val luma = maxOf(0.2126f * gr + 0.7152f * gg + 0.0722f * gb, 0.001f)
        if (luma < optics.lumaFloor) {
            val t = ((optics.lumaFloor - luma) / maxOf(1f - luma, 0.001f)).coerceIn(0f, 1f)
            gr += (optics.gleamColor[0] - gr) * t
            gg += (optics.gleamColor[1] - gg) * t
            gb += (optics.gleamColor[2] - gb) * t
        } else if (luma > optics.lumaCap) {
            val k = optics.lumaCap / luma
            gr *= k
            gg *= k
            gb *= k
        }
        return floatArrayOf(gr.coerceIn(0f, 1f), gg.coerceIn(0f, 1f), gb.coerceIn(0f, 1f))
    }
}
