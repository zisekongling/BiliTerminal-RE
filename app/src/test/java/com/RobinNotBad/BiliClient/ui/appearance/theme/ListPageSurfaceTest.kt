package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.*
import org.junit.Test

class ListPageSurfaceTest {
    @Test fun ninePublicHostsAndOptionalRegistration() {
        assertEquals(setOf("home.recommend", "dynamic.feed", "favorite.folders", "favorite.videos", "user.history",
            "home.live", "home.hotsearch", "home.follow", "home.watch_later"), ListPageSurfaceContract.pages)
        assertNull(ListPageSurfaceContract.defaultPage("ext.demo.collections"))
        assertEquals("list.surface.ext.demo.collections", ListPageSurfaceContract.target("ext.demo.collections"))
        for (n in listOf("player.main", "disguise.calculator", "ext.", "ext..x", "ext.a.b.c", null))
            assertNull(ListPageSurfaceContract.target(n))
    }

    private fun spec(target: String, slots: List<String> = listOf("tools", "body", "footer", "header")): String =
        """{"target":"$target","dslVersion":2,"root":{"type":"column","children":[""" +
            slots.joinToString(",") { """{"type":"slot","slot":"$it"}""" } + "]}}"

    @Test fun importsAndExportsAcceptedLayoutAndRefusesMisroutedDocument() {
        val page = "list.surface.user.history"
        val rel = "layouts/list.json"
        val def = ThemeDefinition(
            ThemeManifest(id = "org.example.list_test", name = "列表测试", author = "测试", version = "1.0",
                requires = listOf(ListPageSurfaceContract.CAPABILITY)),
            layoutOverrides = mapOf(page to rel)
        )
        fun check(d: ThemeDefinition, json: String) =
            ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(d, mapOf(rel to json.toByteArray())))
        val initial = check(def, spec(page))
        assertTrue(initial.validation.errors.toString(), initial.isSuccess)
        assertTrue(check(requireNotNull(initial.definition), spec(page)).isSuccess)
        assertFalse(check(def, spec("list.surface.ext.demo.shelf")).isSuccess)
        assertFalse(check(def, spec(page, listOf("body", "body", "footer", "tools"))).isSuccess)
        assertFalse(check(def.copy(manifest = def.manifest.copy(requires = emptyList())), spec(page)).isSuccess)
    }

    @Test fun rejectsUnknownFieldsAndInvalidPresentation() {
        val page = "list.surface.user.history"
        val normal = spec(page)
        for (mutated in listOf(normal.replace("column", "stack"),
            normal.replace("\"header\"", "\"header\",\"alpha\":0"),
            normal.replace("\"body\"", "\"body\",\"children\":[{\"type\":\"slot\",\"slot\":\"error\",\"textSizeSp\":80}]"))) {
            assertFalse(ThemeLayoutParser.parse(mutated).isValid)
        }
    }

    @Test fun firstPageAndPagingNeverHideExistingContent() {
        assertEquals(ListSurfaceState.LOADING, ListSurfaceState.resolve(true, false, false, false))
        assertEquals(ListSurfaceState.ERROR, ListSurfaceState.resolve(false, true, false, false))
        assertEquals(ListSurfaceState.EMPTY, ListSurfaceState.resolve(false, false, true, false))
        assertEquals(ListSurfaceState.CONTENT, ListSurfaceState.resolve(true, false, false, true))
        assertEquals(ListSurfaceState.CONTENT, ListSurfaceState.resolve(false, true, false, true))
        assertEquals(ListSurfaceState.ERROR, ListSurfaceState.resolve(false, true, true, true))
        assertEquals(ListSurfaceState.CONTENT, ListSurfaceState.resolve(false, false, false, true))
    }
}
