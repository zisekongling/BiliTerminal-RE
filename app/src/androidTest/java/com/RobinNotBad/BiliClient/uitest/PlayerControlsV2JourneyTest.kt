package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.showconImpl
import com.RobinNotBad.BiliClient.ui.appearance.theme.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Install and import a real opt-in package and inject touch into the real native player on a clean emulator/watch.
 * A bare geometry assertion cannot prove that an Android touch dispatches to the control that was drawn. */
class PlayerControlsV2JourneyTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val id = "org.example.player_v2_journey"

    private fun fixture(): ByteArray {
        fun button(id: String, action: String) =
            """{"type":"button","id":"$id","action":"@player/$action","text":"$id","width":"28dp","height":"28dp"}"""
        fun ring(id: String, vararg nodes: String) =
            """{"type":"radial","id":"$id","width":"match","height":"match","children":[${nodes.joinToString(",")}]}"""
        val layouts = PlayerControlScene.values().associate { it.target to "layouts/${it.name.lowercase()}.json" }
        val files = PlayerControlScene.values().associate { scene ->
            val root = when (scene) {
                PlayerControlScene.NORMAL -> ring("orbit",button("back","back"),button("play","toggle"),button("more","more"),
                    button("lock","lock"))
                PlayerControlScene.MORE -> """{"type":"stack","width":"match","height":"match","children":[
                    ${ring("fixed",button("more_back","back"),button("more_play","toggle"))},
                    ${ring("actions",button("slot_first","time_display"),button("slot_middle","speed"),button("slot_last","fullscreen"))}]}"""
                PlayerControlScene.LOCKED -> """{"type":"text","id":"locked","text":"locked"}"""
                PlayerControlScene.FULLSCREEN -> ring("full",button("full_back","back"),button("full_play","toggle"))
            }
            layouts.getValue(scene.target) to """{"dslVersion":2,"target":"${scene.target}","root":$root}""".toByteArray()
        }
        val v2 = PlayerControlsV2(mapOf("back" to -70.0,"more" to 65.0,"play" to 180.0,
            "lock" to 0.0, "more_back" to -70.0, "more_play" to 180.0),771,
            PlayerControlsV2.Arc("actions",listOf(65.0,115.0)),"sleep_timer")
        return ThemePackageCodec.encodeZip(ThemeDefinition(
            manifest = ThemeManifest(id = id, name = "播放器 V2 回归", author = "测试", version = "1",
                requires = listOf("layout.dsl_v2", PlayerControlScene.CAPABILITY, NativeThemeModules.PLAYER),
                source = ThemeSource.IMPORTED), layoutOverrides = layouts, nativeModules = NativeThemeModules(player = v2)), files)
    }

    private fun withPlayer(block: (ActivityScenario<PlayerActivity>) -> Unit) {
        assertEquals("仅限干净测试设备", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val ctx = inst.targetContext
        val file = File.createTempFile("player-geometry-", ".mp4", ctx.cacheDir)
        try {
            assertTrue(AppThemeStore.importAndPersist(ctx.filesDir, fixture()).isSuccess)
            assertTrue(AppThemeStore.startTrial(ctx.filesDir, id, System.currentTimeMillis()))
            assertTrue(AppThemeStore.confirmTrial(ctx.filesDir, requireNotNull(AppThemeStore.currentTrial()), System.currentTimeMillis()))
            inst.context.assets.open("fixture_watch_bars_silent.mp4").use { i -> file.outputStream().use { i.copyTo(it) } }
            val intent = Intent(ctx, PlayerActivity::class.java).putExtra("url", file.absolutePath)
                .putExtra("title","转盘离线回归").putExtra("external_read_only",true)
            ActivityScenario.launch<PlayerActivity>(intent).use { scenario ->
                await(scenario) { it.isPrepared && it.themeHud != null }
                scenario.onActivity { it.showconImpl() }
                inst.waitForIdleSync()
                block(scenario)
            }
        } finally { AppThemeStore.uninstallAndPersist(ctx.filesDir, id); file.delete() }
    }

    private fun await(scene: ActivityScenario<PlayerActivity>, test: (PlayerActivity)->Boolean) {
        val deadline = SystemClock.uptimeMillis()+12_000
        while (SystemClock.uptimeMillis() < deadline) {
            var ok = false; scene.onActivity { ok = test(it) }
            if (ok) return
            SystemClock.sleep(40)
        }
        fail("等待播放器状态超时")
    }
    private fun node(a: PlayerActivity, tag: String): View =
        requireNotNull(a.window.decorView.findViewWithTag<View>("dsl:$tag")) { tag }

    private fun pressCenter(scene: ActivityScenario<PlayerActivity>, tag: String, hold: Boolean = false) =
        pressCenter(scene, hold) { node(it,tag) }

    private fun pressCenter(scene: ActivityScenario<PlayerActivity>, hold: Boolean = false, view: (PlayerActivity) -> View) {
        val point = IntArray(2)
        scene.onActivity {
            val v = view(it)
            assertTrue("未找到可触摸控件：${v.tag}", v.isShown && v.isEnabled && v.width>0 && v.height>0)
            v.getLocationOnScreen(point)
            point[0] += v.width/2; point[1] += v.height/2
        }
        val start = SystemClock.uptimeMillis()
        fun send(action: Int) {
            val e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, point[0].toFloat(),point[1].toFloat(),0)
            try { inst.sendPointerSync(e) } finally { e.recycle() }
        }
        send(MotionEvent.ACTION_DOWN)
        SystemClock.sleep(if (hold) ViewConfiguration.getLongPressTimeout().toLong()+140 else 30L)
        send(MotionEvent.ACTION_UP); inst.waitForIdleSync()
    }

    @Test fun physicalLongPressAtTransformedPlayButtonOpensNativeTimerWithoutToggling() = withPlayer { scene ->
        var playing = false; scene.onActivity { playing = it.isPlaying }
        if (playing) {
            pressCenter(scene,"play")
            await(scene) { !it.isPlaying }
        }
        pressCenter(scene,"play",true)
        await(scene) { it.action_card.isShown }
        scene.onActivity {
            assertEquals(it.getString(R.string.player_action_card_sleep_timer), it.action_card_title.text.toString())
            assertFalse("释放长按不能再次播放",it.isPlaying)
            assertEquals("主题只打开菜单，绝不代替用户设定时", 0, it.sleepTimerMinutes)
        }
    }

    @Test fun tapTopOrbitLockThenUnlockAndTapNativeEscape() = withPlayer { scene ->
        fun escape(a: PlayerActivity): View = requireNotNull(
            a.window.decorView.findViewWithTag<View>(PlayerThemeHud.STOCK_CONTROL_TAG))
        scene.onActivity {
            val stock = Rect()
            val lock = Rect()
            assertTrue(escape(it).isFocusable && escape(it).getGlobalVisibleRect(stock))
            assertTrue(node(it,"lock").getGlobalVisibleRect(lock))
            assertTrue("原生逃生区不得覆盖 0° 锁键：$stock vs $lock", stock.bottom <= lock.top)
        }
        // No performClick: touching the overlaid 0° coordinates used to restore stock instead of locking.
        pressCenter(scene,"lock")
        await(scene) { it.themeHud != null && node(it,"locked").isShown && it.findViewById<View>(R.id.lock_btn).isShown }
        scene.onActivity { assertFalse("锁定时主题和恢复键都不应接收触摸",escape(it).isShown) }
        pressCenter(scene) { it.findViewById(R.id.lock_btn) }
        await(scene) { it.themeHud != null && node(it,"lock").isShown && escape(it).isShown }
        pressCenter(scene) { escape(it) }
        await(scene) { it.themeHud == null && it.preferStockHud && !it.isFinishing }
    }

    @Test fun visibleMoreArcSlotReceivesActualTapAfterAccessibilityScroll() = withPlayer { scene ->
        pressCenter(scene,"more")
        await(scene) { node(it,"slot_first").isShown && !node(it,"slot_last").isShown }
        scene.onActivity {
            val deck = node(it,"actions")
            assertTrue(deck.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,null))
        }
        await(scene) { !node(it,"slot_first").isShown && node(it,"slot_last").isShown }
        pressCenter(scene,"slot_last")
        await(scene) { node(it,"full_back").isShown }
    }
}
