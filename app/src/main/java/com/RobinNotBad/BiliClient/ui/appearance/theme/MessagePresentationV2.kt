package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject

/**
 * Optional geometry for host-owned chat views and ordinary dialog slots. Absent values leave
 * the existing view untouched; no message, URI, label, action, or conversation is an input.
 */
data class MessagePresentationV2(
    val bubbleRadiusDp: Int? = null,
    val bubbleInsetDp: Int? = null,
    val rowGapDp: Int? = null,
    val toolColumns: Int? = null,
    val ordinaryDialog: OrdinaryDialog? = null
) {
    data class OrdinaryDialog(val panelRadiusDp: Int?, val rowGapDp: Int?, val rowMinHeightDp: Int?) {
        fun toJson() = JSONObject().apply {
            panelRadiusDp?.let { put("panelRadiusDp", it) }
            rowGapDp?.let { put("rowGapDp", it) }
            rowMinHeightDp?.let { put("rowMinHeightDp", it) }
        }
    }

    companion object {
        const val CAPABILITY = "message.presentation_v2"
        private val chatFields = setOf("bubbleRadiusDp", "bubbleInsetDp", "rowGapDp", "toolColumns", "ordinaryDialog")
        private val dialogFields = setOf("panelRadiusDp", "rowGapDp", "rowMinHeightDp")

        private fun checkKeys(obj: JSONObject, allowed: Set<String>) {
            require(obj.length() > 0 && obj.keys().asSequence().all { it in allowed }) {
                "$CAPABILITY: empty block or unsupported property"
            }
        }

        private fun JSONObject.bounded(key: String, lo: Int, hi: Int): Int? {
            if (!has(key)) return null
            val value = opt(key)
            // getInt/optInt also accept booleans/strings/doubles on some JSON implementations.
            require(value is Int || value is Long) { "$CAPABILITY.$key must be an integer" }
            val n = (value as Number).toLong()
            require(n in lo.toLong()..hi.toLong()) { "$CAPABILITY.$key must be in $lo..$hi" }
            return n.toInt()
        }

        fun decode(obj: JSONObject): MessagePresentationV2 {
            checkKeys(obj, chatFields)
            val dialog = if (obj.has("ordinaryDialog")) {
                val d = obj.opt("ordinaryDialog") as? JSONObject
                    ?: throw IllegalArgumentException("$CAPABILITY.ordinaryDialog must be an object")
                checkKeys(d, dialogFields)
                OrdinaryDialog(d.bounded("panelRadiusDp", 0, 28), d.bounded("rowGapDp", 0, 8),
                    d.bounded("rowMinHeightDp", 48, 64))
            } else null
            return MessagePresentationV2(obj.bounded("bubbleRadiusDp", 0, 24), obj.bounded("bubbleInsetDp", 4, 16),
                obj.bounded("rowGapDp", 0, 12), obj.bounded("toolColumns", 1, 2), dialog)
        }
    }

    fun toJson() = JSONObject().apply {
        bubbleRadiusDp?.let { put("bubbleRadiusDp", it) }
        bubbleInsetDp?.let { put("bubbleInsetDp", it) }
        rowGapDp?.let { put("rowGapDp", it) }
        toolColumns?.let { put("toolColumns", it) }
        ordinaryDialog?.let { put("ordinaryDialog", it.toJson()) }
    }
}
