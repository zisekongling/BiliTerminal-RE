package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.view.RoundInsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 普通播放器的按钮、控件、内容边距和画面尺寸应服从同一份圆屏适配口径。 */
class PlayerRoundModeWiringTest {
    @Test
    fun 圆屏适配四处读取公共判据而非存档默认值() {
        val root = File("src/main/java/com/RobinNotBad/BiliClient/activity/player")
        val sources = mapOf(
            "PlayerControlLayout.kt" to 2,
            "PlayerVideoGeometry.kt" to 1,
            "PlayerControlGestures.kt" to 1,
        )
        val shared = Regex("""RoundScreenCompat\.isRoundModeEnabled\(this\)""")
        val bypass = Regex("""getBoolean\s*\(\s*(?:"player_ui_round"|SettingsKeys\.UI_ROUND)""")
        for ((name, expectedCalls) in sources) {
            val text = File(root, name).readText()
            assertFalse("$name 不应绕过公共圆屏适配判据", bypass.containsMatchIn(text))
            assertEquals(name, expectedCalls, shared.findAll(text).count())
        }
    }

    @Test
    fun 无显式偏好自动圆屏与方屏决定实际视口() {
        val autoRound = RoundScreenCompat.resolveMode(null) {
            RoundScreenCompat.isLikelyRoundWatch(466, 466, 2f, true, "acme")
        }
        val rectangle = RoundScreenCompat.resolveMode(null) {
            RoundScreenCompat.isLikelyRoundWatch(378, 496, 2f, true, "acme")
        }
        assertTrue(autoRound)
        assertFalse(rectangle)
        assertEquals(453, viewportHeight(autoRound))
        assertEquals(466, viewportHeight(rectangle))
    }

    @Test
    fun 显式开关优先并且不再探测设备() {
        val enabled = RoundScreenCompat.resolveMode(true) { error("显式开无需设备探测") }
        val disabled = RoundScreenCompat.resolveMode(false) { error("显式关无需设备探测") }
        assertEquals(453, viewportHeight(enabled))
        assertEquals(466, viewportHeight(disabled))
    }

    private fun viewportHeight(round: Boolean): Int {
        val insets = RoundInsets.compute(466, 466, 0, 0, 0, round)
        return PlayerScreenMetricsPolicy.viewportSize(466, 466, insets, false).height
    }
}
