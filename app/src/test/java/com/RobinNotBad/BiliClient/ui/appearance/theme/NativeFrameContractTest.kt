package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NativeFrameContractTest {
    private fun frame(page: String, reverse: Boolean = false): JSONObject {
        val a = if (reverse) "body" else "header"
        val b = if (reverse) "header" else "body"
        return JSONObject("""{"dslVersion":2,"target":"native.frame.$page","root":{"type":"column",
            "paddingHDp":6,"children":[{"type":"slot","slot":"$a"},{"type":"slot","slot":"$b"}]}}""")
    }
    @Test fun publicAndOptInAreSeparate() {
        assertEquals("search.main",NativeFrameContract.pageId("search.main", null))
        val tag = "theme-native-frame:ext.example.catalog"
        assertNull(NativeFrameContract.pageId(null,null))
        assertNull(NativeFrameContract.pageId("disguise.calculator",tag))
        assertNull(NativeFrameContract.pageId(null,"theme-native-frame:ext.Example.Catalog"))
        assertEquals("ext.example.catalog",NativeFrameContract.pageId(null,tag))
    }
    @Test fun allPublicTargetsAreRegisteredAndParse() {
        assertEquals(24, NativeFrameContract.publicPages.size)
        for (p in NativeFrameContract.publicPages) {
            assertNotNull(p,DefaultHostExtensionRegistry.getPage(p))
            assertTrue(p,ThemeLayoutParser.parse(frame(p).toString()).isValid)
            assertEquals(p,p in NativeFrameContract.dockable,ThemeLayoutParser.parse(frame(p,true).toString()).isValid)
        }
        assertFalse(ThemeLayoutParser.parse(frame("message.private").toString()).isValid)
    }
    @Test fun strictSlotsAndGutters() {
        for (mutation in listOf<(JSONObject)->Unit>(
            { it.put("paddingHDp",13) }, { it.put("paddingHDp",true) },
            { it.put("action","@action/back") }, { it.put("bg","#00000000") },
            { it.getJSONArray("children").getJSONObject(0).put("slot","body") },
            { it.getJSONArray("children").getJSONObject(0).put("bind","page.title") }
        )) {
            val doc=frame("video.detail"); mutation(doc.getJSONObject("root"))
            assertFalse(ThemeLayoutParser.parse(doc.toString()).isValid)
        }
    }
    @Test fun optionalPageAbsentDoesNotActivateAnIdenticallyNamedPublicPage() {
        assertTrue(ThemeLayoutParser.parse(frame("ext.example.catalog").toString()).isValid)
        assertNull(NativeFrameContract.pageId(null, "ext.example.catalog"))
        assertEquals("message.center",NativeFrameContract.pageId("message.center","theme-native-frame:ext.example.catalog"))
    }
}
