package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.*
import org.junit.Test

class LayoutVariantsTest {
    private val slot = """{"type":"slot","slot":"feed_list"}"""
    private fun view(type: String) = """{"type":"$type","children":[$slot]}"""
    private fun branch(id: String, condition: String, node: String = view("row")) =
        """{"id":"$id","when":{$condition},"root":$node}"""
    private fun doc(vararg branches: String) =
        """{"dslVersion":2,"target":"home.recommend","root":${view("column")},"variants":[${branches.joinToString()}]}"""
    private val round = ScreenProfile.defaultRoundWatch()
    private val square = round.copy(shape = ScreenShape.SQUARE)
    private val portrait = round.copy(shape = ScreenShape.RECT, availableWidthPx=320, availableHeightPx=380)
    private val wide = portrait.copy(availableWidthPx=480)

    @Test fun environmentChangesSelectWholeTreesAndRecoverWithoutMutatingCachedSource() {
        val result = ThemeLayoutParser.parse(doc(
            branch("reader", """"text":"large"""", view("stack")),
            branch("light", """"power":"saving""""),
            branch("wide", """"orientation":"landscape","shape":"rect""""),
            branch("orbit", """"shape":"round"""", view("stack")),
            branch("square", """"shape":"square"""")
        ))
        assertTrue(result.errors.toString(), result.isValid)
        val source = result.document!!
        listOf(round to "orbit", square to "square", wide to "wide", wide.copy(lowPowerMode=true) to "light",
            wide.copy(lowPowerMode=true, fontScale=1.3f) to "reader",
            portrait.copy(fontScale=1.59f) to "reader", portrait.copy(fontScale=1.29f) to "default",
            portrait to "default", round to "orbit").forEach { (screen, expected) ->
            assertEquals(expected, source.variantId(screen))
            assertEquals(setOf("feed_list"), source.forScreen(screen).collectSlotIds())
        }
        assertEquals("row", source.forScreen(wide).root.type)
        assertEquals("stack", source.forScreen(round).root.type)
        assertEquals("column", source.forScreen(portrait).root.type)
        assertEquals(6, source.allViews().size)
    }

    @Test fun onlyHeightChangesAtTheSameWidthAndDensityCannotReuseOldOrientation() {
        val resolver = ThemeResolver(ThemeRegistry())
        PageAppearanceContext.clearCache()
        val a = portrait.copy(availableWidthPx=320, availableHeightPx=480)
        val b = a.copy(availableHeightPx=240)
        fun resolve(p: ScreenProfile) = PageAppearanceContext.resolveCached(
            resolver, ThemeResolveRequest(screen=p), appearanceVersion=1)
        assertEquals(a, resolve(a).screen)
        assertEquals(b, resolve(b).screen)
        assertEquals(a, resolve(a).screen)
        assertEquals(2L, PageAppearanceContext.cacheMisses)
        assertEquals(1L, PageAppearanceContext.cacheHits)
    }

    @Test fun dormantAlternativesCannotStealSlotsChangeTargetOrIntroduceScreenSideChannels() {
        listOf(doc(branch("oops", """"shape":"rect"""", """{"type":"column"}""")),
            doc(branch("oops", """"shape":"rect"""", """{"type":"webView"}""")),
            doc(branch("oops", """"batteryPercent":"11"""")),
            doc(branch("default", """"shape":"rect"""")),
            doc(branch("a", """"shape":"rect""""), branch("b", """"shape":"rect"""")),
            doc(branch("a", """"shape":"rect"""")).replace("\"when\":", "\"target\":\"player.hud\",\"when\":"),
            doc(branch("a", """"shape":"rect"""")).replace("\"dslVersion\":2", "\"dslVersion\":1")
        ).forEach { assertFalse(it, ThemeLayoutParser.parse(it).isValid) }
    }

    @Test fun nativeHudEscapeIsRequiredEvenForBranchesNotMatchingHere() {
        val play = """{"type":"button","action":"@player/toggle"}"""
        val back = """{"type":"button","action":"@player/back"}"""
        val valid = """{"type":"row","children":[$back,$play]}"""
        val doc = """{"dslVersion":2,"target":"player.hud","root":$valid,"variants":[${branch("alt", """"power":"saving"""", valid)}]}"""
        assertTrue(ThemeLayoutParser.parse(doc).isValid)
        val bad = doc.replaceAfter("\"when\":", """{"power":"saving"},"root":$play}]}""")
        assertFalse(ThemeLayoutParser.parse(bad).isValid)
    }
}
