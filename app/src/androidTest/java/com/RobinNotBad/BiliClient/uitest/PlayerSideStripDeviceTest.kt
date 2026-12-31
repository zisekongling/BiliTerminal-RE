package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.updateSideGroupStripMaxWidths
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** 旋转后排队的限宽回调可能在旧侧栏离开根布局后才执行。 */
class PlayerSideStripDeviceTest {
    @Test fun detachedLeftColumn() = checkColumn(left = true)
    @Test fun detachedRightColumn() = checkColumn(left = false)

    private fun checkColumn(left: Boolean) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val ui = SettingsKeys.PLAYER_UI_NEW
        val warn = SettingsKeys.PLAYER_SPEAKER_WARN
        val saved = prefs.all.filterKeys { it == ui || it == warn }
        val video = File.createTempFile("side-strip-", ".mp4", inst.targetContext.cacheDir)
        try {
            inst.context.assets.open("fixture_watch_bars_silent.mp4").use { input ->
                video.outputStream().use { input.copyTo(it) }
            }
            assertTrue(prefs.edit().putBoolean(ui, false).putBoolean(warn, false).commit())
            val intent = Intent(inst.targetContext, PlayerActivity::class.java)
                .putExtra("url", video.path).putExtra("external_read_only", true)
            ActivityScenario.launch<PlayerActivity>(intent).use { scene ->
                inst.waitForIdleSync()
                scene.onActivity { a ->
                    val root = a.findViewById<ViewGroup>(R.id.root_layout)
                    assertTrue(root.width > 0)
                    val column = if (left) a.left_control else a.right_control
                    val parent = column.parent as ViewGroup
                    val index = parent.indexOfChild(column)
                    fun widths() = a.left_group_scroll.maxWidthPx to a.right_group_scroll.maxWidthPx
                    a.updateSideGroupStripMaxWidths()
                    val expected = widths()
                    assertTrue(expected.first >= 0 && expected.second >= 0)
                    // 移除整列，槽位仍有直接父节点，但已经不属于播放器根布局。
                    parent.removeView(column)
                    try {
                        a.left_group_scroll.maxWidthPx = -1
                        a.right_group_scroll.maxWidthPx = -1
                        a.updateSideGroupStripMaxWidths()
                        assertEquals(-1 to -1, widths())
                    } finally {
                        parent.addView(column, index)
                    }
                    a.updateSideGroupStripMaxWidths()
                    assertEquals(expected, widths())
                }
            }
        } finally {
            prefs.edit().remove(ui).remove(warn).apply {
                saved.forEach { (key, value) -> putBoolean(key, value as Boolean) }
            }.commit()
            video.delete()
        }
    }
}
