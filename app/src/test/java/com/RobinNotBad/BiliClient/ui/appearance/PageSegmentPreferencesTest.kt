package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.activity.settings.AppearanceTree
import org.junit.Assert.assertEquals
import org.junit.Test

class PageSegmentPreferencesTest {
    @Test
    fun pageDefaultsMatchAppearanceSwitchesWithIndependentKeys() {
        val pages = PageSegmentPreferences.Page.values()
        assertEquals(4, pages.map { it.key }.toSet().size)
        assertEquals(setOf(PageSegmentPreferences.Page.SEARCH, PageSegmentPreferences.Page.BANGUMI,
            PageSegmentPreferences.Page.MOVIE), pages.filter { it.defaultShown }.toSet())
        for (page in pages) {
            val node = AppearanceTree.NODES.single { it.key == page.key }
            assertEquals(AppearanceTree.Kind.SWITCH, node.kind)
            assertEquals(AppearanceTree.GROUP_LAYOUT, node.group)
            assertEquals(page.defaultShown.toString(), node.default)
        }
    }
}
