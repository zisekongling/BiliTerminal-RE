package com.RobinNotBad.BiliClient.util

import org.junit.Assert.*
import org.junit.Test

class MySpacePinsTest {
    private val prefs = mutableMapOf<String, String>()
    private fun load() = MenuConfig.loadEnabled(prefs::get, { null }, { k, v -> prefs[k] = v }, emptyList())
    private fun save(keys: List<String>) = MenuConfig.saveEnabled(keys, { k, v -> prefs[k] = v }, emptyList())

    @Test fun watchLaterReusesOnlyMatchingDestinationWithoutBumpingItsOrder() {
        val before = listOf("settings", MenuConfig.WATCH_LATER, "search")
        assertEquals(before, MySpacePins.append(before, "watch_later"))
        assertNotEquals(MenuConfig.FOLLOW, MySpacePins.menuKey("follow"))
        assertNotEquals(MenuConfig.BANGUMI, MySpacePins.menuKey("bangumi"))
    }

    @Test fun pinAndReorderSurviveReloadAndRemovalDoesNotReappearInMore() {
        val initial = load()
        val key = MySpacePins.menuKey("favorite")
        assertFalse(key in initial || key in MenuConfig.disabledFrom(initial))
        save(MySpacePins.append(initial, "favorite"))
        assertEquals(initial + key, load())
        assertEquals(load(), MySpacePins.append(load(), "favorite"))
        save(listOf(key) + load().filterNot { it == key })
        assertEquals(listOf(key) + initial, load())
        save(load().filterNot { it == key })
        assertEquals(initial, load())
        assertFalse(key in MenuConfig.disabledFrom(load()))
        assertTrue("favorite" in MySpaceConfig.DEFAULT.main)
    }

    @Test fun recentInteractionsCanBeEnabledAndRemovedIndependentlyInMenuSettings() {
        val initial = load()
        val likes = MySpacePins.menuKey("recent_likes")
        val coins = MySpacePins.menuKey("recent_coins")
        assertEquals(MenuConfig.disabledFrom(initial) + listOf(likes, coins), MenuConfig.disabledInSettings(initial))
        assertTrue(MySpacePins.knownShortcuts().containsAll(listOf(likes, coins)))
        assertTrue(MenuConfig.isPinOnly(MySpacePins.menuKey("favorite")))
        for (key in listOf(likes, coins)) {
            assertFalse(MenuConfig.isPinOnly(key))
            assertFalse(MenuConfig.canStart(key))
            save(load() + key)
            assertFalse(key in MenuConfig.disabledInSettings(load()))
        }
        assertEquals(initial + likes + coins, load())
        assertEquals(load(), MySpacePins.append(load(), "recent_likes"))
        save(load() - likes)
        assertEquals(initial + coins, load())
        assertEquals(MenuConfig.disabledFrom(initial) + likes, MenuConfig.disabledInSettings(load()))
    }

    @Test fun shortcutsNeverBecomeLaunchTargetsEvenWithStaleStartupPreference() {
        val logout = MySpacePins.menuKey(MySpaceConfig.KEY_LOGOUT)
        val more = MySpacePins.menuKey(MySpaceConfig.KEY_MORE_BUTTON)
        save(listOf(logout, more) + load())
        prefs[SharedPreferencesUtil.MENU_START] = logout
        assertEquals(MenuConfig.DEFAULT_START, MenuConfig.loadStart(load(), prefs::get) { k, v -> prefs[k] = v })
        assertEquals(MenuConfig.DEFAULT_START, prefs[SharedPreferencesUtil.MENU_START])
        assertTrue(MenuConfig.canStart(MenuConfig.WATCH_LATER))
        assertFalse(MenuConfig.canStart(more))
    }

    @Test fun unknownOrUnavailableSourceDoesNotInvalidateOtherPinsOrRestoreHiddenRows() {
        val base = load().filterNot { it == MenuConfig.FOLLOW }
        val valid = MySpacePins.menuKey("history")
        save(base + valid + "myspace:unknown")
        assertEquals(base + valid, load())
        assertNull(MenuConfig.parse("myspace:unknown"))
        assertEquals(listOf(valid), MenuConfig.parse(valid))
        assertEquals(listOf("history"), MenuConfig.parse(valid)?.mapNotNull(MySpacePins::sourceKey))
    }

    @Test fun availableSourceInventoryRejectsSeparatorsAndIsIndependentOfLabels() {
        val dynamic = MySpacePins.knownShortcuts(listOf("other", "x;y", "", "watch_later"))
        assertEquals(listOf("myspace:other", "myspace:more", "myspace:logout"), dynamic)
        assertEquals("other", MySpacePins.sourceKey(MySpacePins.menuKey("other")))
        assertNull(MySpacePins.sourceKey("watch_later"))
    }
}
