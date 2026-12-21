package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultEntryOrderTest {
    @Test fun keepsOnlyEnabledItemsAndStableCustomTail() {
        val pins = listOf(MySpacePins.menuKey("history"), MySpacePins.menuKey("favorite"))
        val items = mutableListOf(pins[0], "settings", "search", pins[1], "local", "recommend")
        DefaultEntryOrder.restore(items, MenuConfig.ALL_ITEMS)
        assertEquals(listOf("recommend", "search", "local", "settings") + pins, items)
    }

    @Test fun optionalRegisteredEntriesHaveTheirCanonicalPlace() {
        val current = mutableListOf("extra2", "pin", "extra1", "b")
        DefaultEntryOrder.restore(current, listOf("a", "b", "extra1", "extra2", "c"))
        assertEquals(listOf("b", "extra1", "extra2", "pin"), current)
    }

    @Test fun mySpaceMembershipSurvivesResetAndStorageRoundTrip() {
        val all = MySpaceConfig.allItems()
        val main = mutableListOf("history", "favorite", "follow")
        val more = all.filterNot { it in main }.reversed().toMutableList()
        DefaultEntryOrder.restore(main, all)
        DefaultEntryOrder.restore(more, all)
        val values = mutableMapOf<String, String>()
        MySpaceConfig.save(MySpaceConfig.Layout(main, more)) { k, v -> values[k] = v }
        val reloaded = MySpaceConfig.load(values::get) { k, v -> values[k] = v }
        assertEquals(listOf("follow", "favorite", "history"), reloaded.main)
        assertEquals(all.filterNot { it in main }, reloaded.more)
    }

    @Test fun emptySectionAndRepeatedResetAreNoOps() {
        val empty = mutableListOf<String>()
        val items = mutableListOf("search", "local", "settings", "myspace:vip")
        val expected = items.toList()
        repeat(2) {
            DefaultEntryOrder.restore(empty, MenuConfig.ALL_ITEMS)
            DefaultEntryOrder.restore(items, MenuConfig.ALL_ITEMS)
        }
        assertEquals(emptyList<String>(), empty)
        assertEquals(expected, items)
    }
}
