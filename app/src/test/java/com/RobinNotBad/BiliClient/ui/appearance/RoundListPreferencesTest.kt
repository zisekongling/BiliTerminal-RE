package com.RobinNotBad.BiliClient.ui.appearance

import android.content.SharedPreferences
import com.RobinNotBad.BiliClient.util.SettingsKeys
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

/** 使用实际偏好读写入口覆盖显式旧值、首次初始化与后续独立语义。 */
class RoundListPreferencesTest {
    private val key = SettingsKeys.UI_ROUND_LIST_EFFECT

    private class Store(initial: Map<String, Any> = emptyMap()) {
        val values = initial.toMutableMap()
        var writes = 0

        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader, arrayOf(SharedPreferences::class.java)
        ) { _, method, args ->
            when (method.name) {
                "contains" -> values.containsKey(args!![0] as String)
                "getBoolean" -> values[args!![0] as String] as? Boolean ?: args[1] as Boolean
                "edit" -> {
                    val pending = mutableMapOf<String, Any>()
                    Proxy.newProxyInstance(
                        SharedPreferences.Editor::class.java.classLoader,
                        arrayOf(SharedPreferences.Editor::class.java)
                    ) { proxy, operation, params ->
                        when (operation.name) {
                            "putBoolean" -> {
                                pending[params!![0] as String] = params[1] as Boolean
                                proxy
                            }
                            "apply" -> {
                                writes++
                                values.putAll(pending)
                                null
                            }
                            else -> error(operation.name)
                        }
                    } as SharedPreferences.Editor
                }
                else -> error(method.name)
            }
        } as SharedPreferences
    }

    @Test fun explicitOldChoiceAlwaysWinsAndNeverWrites() {
        for (explicit in listOf(false, true)) {
            val store = Store(mapOf(key to explicit))
            assertEquals(explicit, RoundListPreferences.readOrInitialize(store.prefs) {
                error("已有旧值时不读取圆屏适配")
            })
            assertEquals(0, store.writes)
        }
    }

    @Test fun mergedVersionWithoutOldValueInitializesOnceAndThenIsIndependent() {
        for (round in listOf(false, true)) {
            val store = Store()
            assertEquals(round, RoundListPreferences.readOrInitialize(store.prefs) { round })
            assertEquals(round, store.values[key])
            assertEquals(1, store.writes)
            assertEquals(round, RoundListPreferences.readOrInitialize(store.prefs) { !round })
            assertEquals(1, store.writes)
        }
    }

    @Test fun unavailablePreferencesDoNotFailOrWrite() {
        assertTrue(RoundListPreferences.readOrInitialize(null) { true })
        assertFalse(RoundListPreferences.readOrInitialize(null) { false })
    }
}
