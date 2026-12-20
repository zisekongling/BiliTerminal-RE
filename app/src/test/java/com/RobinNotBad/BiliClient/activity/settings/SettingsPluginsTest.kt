package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsPluginsTest {
    @Test fun `有导入或管理能力才显示且移除后不残留`() {
        val previous = SettingsPlugins.provider
        try {
            for (canAdd in listOf(false, true)) for (hasItems in listOf(false, true)) {
                SettingsPlugins.provider = {
                    object : SettingsPlugins.Management {
                        override val canImport = canAdd
                        override val hasManageableItems = hasItems
                        override fun open(activity: Activity) = Unit
                    }
                }
                assertEquals(canAdd || hasItems, SettingsPlugins.managementOrNull() != null)
            }
            SettingsPlugins.provider = null
            assertNull(SettingsPlugins.managementOrNull())
        } finally {
            SettingsPlugins.provider = previous
        }
    }
}
