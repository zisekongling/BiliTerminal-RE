package com.RobinNotBad.BiliClient.uitest

import android.util.TypedValue
import androidx.test.core.app.ActivityScenario
import com.RobinNotBad.BiliClient.debug.AppearanceShowcaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.LayoutNode
import com.RobinNotBad.BiliClient.ui.appearance.theme.ScreenProfile
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeDefinition
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeLayoutRenderer
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeManifest
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeRegistry
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeResolveRequest
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeResolver
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 走菜单实际使用的 DSL 文本节点，不改设备系统字号或启停无障碍服务。 */
class WatchComfortRendererTest {
    @Test fun authorTextOnTheMenuHasAnAccessibleFloor() {
        val id = "org.example.comfort.test"
        val definition = ThemeDefinition(ThemeManifest(id = id, name = "字号", author = "测试",
            version = "1", source = ThemeSource.IMPORTED))
        val registry = ThemeRegistry()
        assertTrue(registry.register(definition).isValid)
        val resolver = ThemeResolver(registry)
        ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val template = LayoutNode(type = "text", textSizeSp = 8f)
                for ((scale, expectedSp) in listOf(1f to 8f, 1.3f to 12f)) {
                    val look = resolver.resolve(ThemeResolveRequest(activeThemeId = id,
                        screen = ScreenProfile.defaultRoundWatch().copy(fontScale = scale)))
                    val view = ThemeLayoutRenderer.menuEntry(activity, template, look, "播放")
                    val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, expectedSp,
                        activity.resources.displayMetrics)
                    assertEquals("播放", view.text.toString())
                    assertEquals(px, view.textSize, 0.1f)
                }
            }
        }
    }
}
