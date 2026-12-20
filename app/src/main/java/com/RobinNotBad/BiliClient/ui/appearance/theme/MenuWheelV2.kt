package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject

/** 声明式主菜单。只描述排布与反馈；目的地、安全退路和按键语义仍归宿主。 */
data class MenuWheelV2(
    val paging: Paging = Paging.FIXED_POLES_CYCLIC,
    val centerPreview: CenterPreview = CenterPreview.LABEL,
    val innerRadiusFraction: Double = 0.32,
    val outerRadiusFraction: Double = 1.0,
    val sectorGapDeg: Double = 3.0
) {
    enum class Paging(val wire: String) { FIXED_POLES_CYCLIC("fixedPolesCyclic"), ADAPTIVE("adaptive") }
    enum class CenterPreview(val wire: String) { LABEL("label"), PAGE("page") }

    fun toJson(): JSONObject = JSONObject().put("paging", paging.wire).put("centerPreview", centerPreview.wire)
        .put("innerRadiusFraction", innerRadiusFraction).put("outerRadiusFraction", outerRadiusFraction)
        .put("sectorGapDeg", sectorGapDeg)

    companion object {
        const val CAPABILITY = "menu.wheel_v2"
        private val keys = setOf("paging", "centerPreview", "innerRadiusFraction", "outerRadiusFraction", "sectorGapDeg")

        fun decode(obj: JSONObject): MenuWheelV2 {
            for (key in obj.keys()) require(key in keys) { "$CAPABILITY: 不支持字段 $key" }
            fun num(key: String, default: Double, range: ClosedFloatingPointRange<Double>): Double {
                if (!obj.has(key)) return default
                val value = (obj.opt(key) as? Number)?.toDouble()
                require(value != null && value.isFinite() && value in range) { "$CAPABILITY.$key 超出范围或类型不正确" }
                return value
            }
            val defaults = MenuWheelV2()
            val paging = if (!obj.has("paging")) defaults.paging else
                requireNotNull(Paging.values().find { it.wire == obj.opt("paging") }) { "$CAPABILITY.paging 无效" }
            val preview = if (!obj.has("centerPreview")) defaults.centerPreview else
                requireNotNull(CenterPreview.values().find { it.wire == obj.opt("centerPreview") }) { "$CAPABILITY.centerPreview 无效" }
            return MenuWheelV2(paging, preview, num("innerRadiusFraction", defaults.innerRadiusFraction, 0.15..0.65),
                num("outerRadiusFraction", defaults.outerRadiusFraction, 0.70..1.0),
                num("sectorGapDeg", defaults.sectorGapDeg, 0.0..12.0))
        }
    }
}
