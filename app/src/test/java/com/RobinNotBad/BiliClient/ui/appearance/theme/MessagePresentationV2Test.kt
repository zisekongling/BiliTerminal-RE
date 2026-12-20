package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MessagePresentationV2Test {
    private fun read(raw: String) = MessagePresentationV2.decode(JSONObject(raw))

    @Test fun absentIsNotZeroAndDialogDoesNotActivateChat() {
        val scene = read("""{"ordinaryDialog":{"panelRadiusDp":0}}""")
        assertNull(scene.bubbleRadiusDp)
        assertNull(scene.toolColumns)
        assertEquals(0, scene.ordinaryDialog?.panelRadiusDp)
        assertEquals(1, scene.toJson().length())
        assertEquals(1, scene.toJson().getJSONObject("ordinaryDialog").length())
    }

    @Test fun bothBoundariesSurviveNativeRoundTrip() {
        for (high in listOf(false, true)) {
            val json = JSONObject().put("bubbleRadiusDp", if (high) 24 else 0)
                .put("bubbleInsetDp", if (high) 16 else 4).put("rowGapDp", if (high) 12 else 0)
                .put("toolColumns", if (high) 2 else 1).put("ordinaryDialog", JSONObject()
                    .put("panelRadiusDp", if (high) 28 else 0).put("rowGapDp", if (high) 8 else 0)
                    .put("rowMinHeightDp", if (high) 64 else 48))
            val scene = MessagePresentationV2.decode(json)
            assertEquals(scene, MessagePresentationV2.decode(scene.toJson()))
        }
    }

    @Test fun rejectsExtensionFieldsWrongTypesAndOutOfRange() {
        val bad = listOf("{}", """{"ordinaryDialog":{}}""", """{"ordinaryDialog":null}""",
            """{"toolColumns":"2"}""", """{"toolColumns":true}""", """{"toolColumns":1.5}""",
            """{"toolColumns":3}""", """{"bubbleRadiusDp":-1}""", """{"bubbleInsetDp":3}""",
            """{"rowGapDp":13}""", """{"rowGapDp":4294967296}""", """{"rowGapDp":null}""",
            """{"ordinaryDialog":{"rowMinHeightDp":47}}""", """{"ordinaryDialog":{"rowGapDp":9}}""",
            """{"ordinaryDialog":{"panelRadiusDp":29}}""", """{"ordinaryDialog":{"confirm":1}}""",
            """{"recipient":"peer"}""", """{"action":"send"}""", """{"bind":"message.text"}""")
        bad.forEach { assertThrows(it, IllegalArgumentException::class.java) { read(it) } }
    }
}
