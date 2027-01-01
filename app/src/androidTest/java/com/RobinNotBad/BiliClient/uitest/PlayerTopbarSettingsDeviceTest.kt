package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.playerPause
import com.RobinNotBad.BiliClient.activity.player.showconImpl
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.widget.TopbarCornerInset
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** 走实际本地视频入口；设置互换后分别打开播放器，避免同一个 View 遗留的布局碰巧通过。 */
class PlayerTopbarSettingsDeviceTest {
    @Test fun classic() = checkStyle(UiStyle.CLASSIC)
    @Test fun material() = checkStyle(UiStyle.M3)
    @Test fun strict() = checkStyle(UiStyle.STRICT)
    @Test fun energy() = checkStyle(UiStyle.ENERGY)

    private data class Result(val inset: Int, val progressMargin: Int)

    private fun checkStyle(style: String) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(UiStyle.KEY, SettingsKeys.UI_ROUND, SettingsKeys.UI_ROUND_TOPBAR,
            SettingsKeys.TOPBAR_CORNER_INSET, SettingsKeys.PLAYER_UI_SHOW_TITLE,
            SettingsKeys.PLAYER_UI_SHOW_CLOCK, SettingsKeys.PLAYER_SPEAKER_WARN)
        val old = prefs.all.filterKeys { it in keys }
        val video = File.createTempFile("player-topbar-", ".mp4", inst.targetContext.cacheDir)
        try {
            inst.context.assets.open("fixture_watch_bars_silent.mp4").use { src ->
                video.outputStream().use { src.copyTo(it) }
            }
            fun play(general: Boolean, centered: Boolean?, inset: Int): Result {
                assertTrue(prefs.edit().putBoolean(SettingsKeys.UI_ROUND, general).apply {
                    if (centered == null) remove(SettingsKeys.UI_ROUND_TOPBAR)
                    else putBoolean(SettingsKeys.UI_ROUND_TOPBAR, centered)
                }.putInt(SettingsKeys.TOPBAR_CORNER_INSET, inset).putString(UiStyle.KEY, style)
                    .putBoolean(SettingsKeys.PLAYER_UI_SHOW_CLOCK, true)
                    .putBoolean(SettingsKeys.PLAYER_UI_SHOW_TITLE, true)
                    .putBoolean(SettingsKeys.PLAYER_SPEAKER_WARN, false).commit())
                val intent = Intent(inst.targetContext, PlayerActivity::class.java)
                    .putExtra("url", video.path).putExtra("external_read_only", true)
                lateinit var result: Result
                ActivityScenario.launch<PlayerActivity>(intent).use { scene ->
                    val limit = SystemClock.uptimeMillis() + 8_000
                    var ready = false
                    while (SystemClock.uptimeMillis() < limit && !ready) {
                        scene.onActivity { a -> ready = a.text_title?.width?.let { it > 0 } == true }
                        if (!ready) SystemClock.sleep(40)
                    }
                    assertTrue("播放页未完成布局", ready)
                    scene.onActivity { a ->
                        a.playerPause()
                        a.showconImpl()
                        val bar = a.layout_top
                        val title = a.text_title!!
                        val strip = bar.findViewById<LinearLayout>(R.id.clock_layout)
                        val centeredNow = centered ?: general
                        assertEquals(centeredNow, (title.layoutParams as RelativeLayout.LayoutParams)
                            .rules[RelativeLayout.BELOW] == strip.id)
                        assertEquals(centeredNow, (strip.layoutParams as RelativeLayout.LayoutParams)
                            .rules[RelativeLayout.CENTER_HORIZONTAL] != 0)
                        assertTrue(title.isShown && strip.findViewById<View>(R.id.clock).isShown)
                        assertTrue(strip.findViewById<View>(R.id.battery) != null)
                        assertTrue("日期/电量行不能越出顶栏", strip.left >= bar.paddingLeft &&
                            strip.right <= bar.width - bar.paddingRight)
                        assertEquals((bar.parent as View).width, bar.width)
                        val progress = a.seekbar_progress.layoutParams as ViewGroup.MarginLayoutParams
                        result = Result(bar.paddingLeft, progress.leftMargin)
                        assertTrue("整个顶栏保留返回动作", bar.performClick())
                        assertTrue(a.isFinishing)
                    }
                }
                return result
            }
            // 方屏未设子开关时沿用旧布局；显式设置的 24dp 仅作用于内侧内容。
            val flat = play(false, null, 0)
            val inset = play(false, false, 24)
            val px = TopbarCornerInset.resolvePx(24, inst.targetContext.resources.displayMetrics.density, false)
            assertEquals(flat.inset + px, inset.inset)
            val onlyTop = play(false, true, 24)
            assertEquals(flat.progressMargin, onlyTop.progressMargin)
            val onlyOtherControls = play(true, false, 24)
            assertEquals(inset.inset, onlyOtherControls.inset)
            val inheritedRound = play(true, null, 0)
            assertEquals(onlyTop.inset, inheritedRound.inset)
            assertTrue(onlyOtherControls.progressMargin > flat.progressMargin)
            assertEquals(inheritedRound.progressMargin, onlyOtherControls.progressMargin)
        } finally {
            prefs.edit().apply {
                keys.forEach { remove(it) }
                old.forEach { (key, item) -> when (item) {
                    is Boolean -> putBoolean(key, item)
                    is Int -> putInt(key, item)
                    is String -> putString(key, item)
                    else -> Unit
                } }
            }.commit()
            video.delete()
        }
    }
}
