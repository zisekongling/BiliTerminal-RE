package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ScrollOverlaySpecTest {
    private fun read(fields: String) = ScrollOverlaySpec.read(JSONObject("""{"scrollOverlay":$fields}"""))!!

    @Test fun noSectionMeansNoOverlay() { assertNull(ScrollOverlaySpec.read(JSONObject("{}"))) }

    @Test fun onlyStableExplicitListPagesMayParticipate() {
        val spec = read("""{"excludePages":["downloads.list"]}""")
        for (id in listOf(null, "", "downloads.list", "player.main", "home.short", "message.private", "disguise.calculator")) assertFalse(spec.appliesTo(id))
        for (id in listOf("home.recommend", "dynamic.feed", "user.history")) assertTrue(spec.appliesTo(id))
    }

    @Test fun defaultAndExportRoundTrip() {
        val spec = read("""{"actions":["top","menu"],"status":"off","idleCollapseMs":0,"endPaddingDp":80,"cardDepth":true}""")
        assertEquals(spec, ScrollOverlaySpec.read(JSONObject().put("scrollOverlay", spec.json())))
        assertEquals(listOf("menu","top"), read("{}").actions)
    }

    @Test fun rejectsCoercionExtraBindingsAndRepeatedActions() {
        for (invalid in listOf("null", "[]", """{"x":false}""", """{"actions":["menu","menu"]}""",
            """{"actions":["open_settings"]}""", """{"hideWhileScrolling":"false"}""", """{"endPaddingDp":81}""",
            """{"endPaddingDp":1.5}""", """{"idleCollapseMs":999}""", """{"idleCollapseMs":10001}""",
            """{"status":"private.message"}""", """{"excludePages":["home.short"]}""")) {
            assertTrue("应拒绝：$invalid", runCatching { read(invalid) }.isFailure)
        }
    }

    @Test fun importerRequiresExplicitCapability() {
        fun decode(req: List<String>, spec: ScrollOverlaySpec): ThemeImportResult {
            val def = ThemeDefinition(manifest = ThemeManifest(id = "org.test.scroll", name = "测试", author = "测试",
                version = "1", requires = req, source = ThemeSource.IMPORTED), scrollOverlay = spec)
            return ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(def))
        }
        assertFalse(decode(emptyList(), ScrollOverlaySpec()).isSuccess)
        val spec = read("""{"endPaddingDp":8,"excludePages":["user.history"]}""")
        assertEquals(spec, decode(listOf(ScrollOverlaySpec.CAP), spec).definition?.scrollOverlay)
    }

    @Test fun hiddenControlsReturnWhenIdleAndScreenReaderKeepsThem() {
        val state = ScrollOverlayState(read("{}"))
        assertTrue(state.showTools(false)); state.toggle()
        assertTrue(state.needsTimer(false)); assertFalse(state.needsTimer(true))
        state.scroll(true); assertFalse(state.showTools(false)); assertTrue(state.showTools(true)); assertFalse(state.needsTimer(false))
        state.scroll(false); assertTrue(state.showTools(false)); state.collapse(); assertFalse(state.expanded)
    }

    @Test fun neverHideAndDisableIdleTimer() {
        val state = ScrollOverlayState(read("""{"hideWhileScrolling":false,"idleCollapseMs":0}"""))
        state.toggle(); state.scroll(true); assertTrue(state.showTools(false))
        state.scroll(false); assertFalse(state.needsTimer(false))
    }

    @Test fun lowCostDepthNeverShrinksTallRowsOrRowsAcrossCenter() {
        assertEquals(1f, ScrollOverlayState.depthScale(0,400,300), 0f)
        assertEquals(1f, ScrollOverlayState.depthScale(100,100,300), 0f)
        val edge=ScrollOverlayState.depthScale(295,25,300)
        assertTrue(edge >= .94f && edge < 1f)
    }
}
