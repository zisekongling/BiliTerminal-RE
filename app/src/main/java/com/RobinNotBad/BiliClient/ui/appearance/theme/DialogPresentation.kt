package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject

/**
 * Static native-slot contract. There are intentionally no input/confirm/choice roles and no
 * string, asset, action, binding, visibility or slot-order expressions. Validation is fail-closed.
 */
data class DialogLayout(
    val layout: String = "list",
    val titleAlign: String = "start",
    val textAlign: String = "start",
    val density: String = "regular",
    val closeLabel: String? = null,
    val icons: String? = null
)

data class DialogPresentation(val variants: Map<String, DialogLayout>) {
    companion object {
        const val CAPABILITY = "dialog.presentation_v1"
        const val KEY = "dialogPresentation"
        const val MENU = "menu"
        const val SELECT = "selection"
        const val NOTICE = "notice"
        const val SHARE = "share"
        private val roles = setOf(MENU, SELECT, NOTICE, SHARE)
        private val base = setOf("layout", "titleAlign", "textAlign", "density")
        private val aligns = setOf("start", "center")

        /** A present but malformed block is never silently treated as absent. */
        fun decode(theme: JSONObject): DialogPresentation? {
            if (!theme.has(KEY)) return null
            val obj = theme.opt(KEY) as? JSONObject ?: throw IllegalArgumentException("$KEY must be an object")
            require(obj.length() in 1..roles.size) { "$KEY must contain 1..4 native dialog roles" }
            val result = linkedMapOf<String, DialogLayout>()
            for (role in obj.keys()) {
                require(role in roles) { "$KEY: unsupported dialog role" }
                val row = obj.opt(role) as? JSONObject ?: throw IllegalArgumentException("$KEY.$role must be an object")
                val allowed = when (role) {
                    NOTICE -> base + "closeLabel"
                    SHARE -> base + "icons"
                    else -> base
                }
                require(row.length() > 0 && row.keys().asSequence().all { it in allowed }) {
                    "$KEY.$role: missing or unsupported property"
                }
                fun choice(key: String, choices: Set<String>, default: String?): String? {
                    if (!row.has(key)) return default
                    val value = row.opt(key)
                    require(value is String && value in choices) { "$KEY.$role.$key: unsupported value" }
                    return value
                }
                result[role] = DialogLayout(
                    layout = choice("layout", setOf("list", "cards"), "list")!!,
                    titleAlign = choice("titleAlign", aligns, "start")!!,
                    textAlign = choice("textAlign", aligns, "start")!!,
                    density = choice("density", setOf("regular", "comfortable"), "regular")!!,
                    closeLabel = choice("closeLabel", setOf("native", "close"), null),
                    icons = choice("icons", setOf("none", "host"), null)
                )
            }
            return DialogPresentation(result)
        }
    }

    fun encode() = JSONObject().apply {
        variants.forEach { (role, s) -> put(role, JSONObject().apply {
            put("layout", s.layout); put("titleAlign", s.titleAlign); put("textAlign", s.textAlign)
            put("density", s.density)
            s.closeLabel?.let { put("closeLabel", it) }; s.icons?.let { put("icons", it) }
        }) }
    }
}
