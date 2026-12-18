package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppThemeStore
import com.RobinNotBad.BiliClient.ui.appearance.theme.PlayerControlScene
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeDefinition
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeManifest
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemePackageCodec
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSource
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** 空白测试设备：安装真实主题，带本地无声短片启动真实播放器，不创建账号或发出线上动作。 */
class PlayerControlSceneJourneyTest {
    @Test fun enterFourScenesThenReturnToStock() {
        val inst = InstrumentationRegistry.getInstrumentation()
        assertEquals("仅限空白测试设备", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val context = inst.targetContext
        val files = context.filesDir
        val id = "org.example.test_player_four_scenes"
        val maps = PlayerControlScene.values().associate { it.target to "layouts/${it.name.lowercase()}.json" }
        val entries = PlayerControlScene.values().associate { scene ->
            val tag = scene.name.lowercase()
            val children = if (scene == PlayerControlScene.LOCKED) {
                """{"type":"text","id":"locked_mark","bind":"player.clock"}"""
            } else {
                listOf("back", "toggle", "more", "lock", "fullscreen").joinToString(",") {
                    """{"type":"button","text":"$it","id":"${tag}_$it","action":"@player/$it"}"""
                }
            }
            maps.getValue(scene.target) to
                """{"dslVersion":2,"target":"${scene.target}","root":{"type":"column","children":[$children]}}""".toByteArray()
        }
        val pkg = ThemePackageCodec.encodeZip(ThemeDefinition(
            manifest = ThemeManifest(id = id, name = "播放器四态测试", author = "测试", version = "1",
                requires = listOf("layout.dsl_v2", PlayerControlScene.CAPABILITY), source = ThemeSource.IMPORTED),
            layoutOverrides = maps
        ), entries)
        val clip = File.createTempFile("theme-scenes-", ".mp4", context.cacheDir)
        try {
            assertTrue(AppThemeStore.importAndPersist(files, pkg).isSuccess)
            assertTrue(AppThemeStore.startTrial(files, id, System.currentTimeMillis()))
            val trial = requireNotNull(AppThemeStore.currentTrial())
            assertTrue(AppThemeStore.confirmTrial(files, trial, System.currentTimeMillis()))
            inst.context.assets.open("fixture_watch_bars_silent.mp4").use { input ->
                clip.outputStream().use { input.copyTo(it) }
            }
            val intent = Intent(context, PlayerActivity::class.java).putExtra("url", clip.absolutePath)
                .putExtra("title", "四态离线测试").putExtra("external_read_only", true)
            ActivityScenario.launch<PlayerActivity>(intent).use { scene ->
                scene.onActivity { activity ->
                    fun button(tag: String) = activity.window.decorView.findViewWithTag<View>("dsl:$tag")
                    fun click(tag: String) {
                        val node = requireNotNull(button(tag)) { tag }
                        assertTrue(tag, node.isShown && node.performClick())
                    }
                    click("normal_more")
                    click("more_fullscreen")
                    click("fullscreen_lock")
                    assertTrue(button("locked_mark").isShown)
                    val unlock = activity.findViewById<View>(R.id.lock_btn)
                    assertTrue("原生解锁入口仍可用", unlock.isShown && unlock.performClick())
                    click("fullscreen_fullscreen")
                    assertTrue(button("normal_back").isShown)
                    activity.onBackPressed()
                    assertNull("恢复原生应卸载主题且不退出播放页", button("normal_back"))
                    assertFalse(activity.isFinishing)
                }
            }
        } finally {
            AppThemeStore.uninstallAndPersist(files, id)
            clip.delete()
        }
    }
}
