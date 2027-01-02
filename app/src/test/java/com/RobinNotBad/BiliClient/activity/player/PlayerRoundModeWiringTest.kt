package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.activity.settings.PlayerSettingsPlan
import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.view.RoundInsets
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** 各页面应使用对应的圆屏判据，不自行读取偏好并假定默认关闭。 */
class PlayerRoundModeWiringTest {

    private val bypass = Regex("""getBoolean\s*\(\s*(?:"player_ui_round"|"ui_round_[a-z_]+"|SettingsKeys\.UI_ROUND(?:_[A-Z_]+)?)\s*[,)]""")
    private var previousPrefs: android.content.SharedPreferences? = null

    @Before
    fun setUp() {
        previousPrefs = SharedPreferencesUtil.sharedPreferences
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
    }

    @After
    fun tearDown() {
        SharedPreferencesUtil.sharedPreferences = previousPrefs
    }

    @Test
    fun 播放器控件与听歌短视频统一跟随通用而普通视频缩放独立() {
        val playerRoot = File("src/main/java/com/RobinNotBad/BiliClient/activity/player")
        val general = Regex("""RoundScreenCompat\.isRoundModeEnabled\(this\)""")
        val videoFit = Regex("""RoundScreenCompat\.isPlayerRoundVideoFitEnabled\(\)""")

        val layoutText = File(playerRoot, "PlayerControlLayout.kt").readText()
        assertFalse("PlayerControlLayout.kt 不应绕过公共判据", bypass.containsMatchIn(layoutText))
        assertEquals(2, general.findAll(layoutText).count())

        val geometryText = File(playerRoot, "PlayerVideoGeometry.kt").readText()
        assertFalse("PlayerVideoGeometry.kt 不应绕过公共判据", bypass.containsMatchIn(geometryText))
        assertFalse(general.containsMatchIn(geometryText))
        assertTrue(geometryText.contains("PlayerScreenMetricsPolicy.contentInsets("))

        val gesturesText = File(playerRoot, "PlayerControlGestures.kt").readText()
        assertFalse("PlayerControlGestures.kt 不应绕过公共判据", bypass.containsMatchIn(gesturesText))
        assertEquals(1, videoFit.findAll(gesturesText).count())

        val audioText = File(playerRoot, "AudioPlayerActivity.kt").readText()
        assertFalse("AudioPlayerActivity.kt 不应绕过公共判据", bypass.containsMatchIn(audioText))
        assertEquals(1, general.findAll(audioText).count())

        val shortVideoText = File("src/main/java/com/RobinNotBad/BiliClient/activity/video/ShortVideoPlayerActivity.kt").readText()
        assertFalse("ShortVideoPlayerActivity.kt 不应绕过公共判据", bypass.containsMatchIn(shortVideoText))
        assertEquals(1, general.findAll(shortVideoText).count())
    }

    @Test
    fun 播放页普通控件和新版布局都只给顶栏使用独立设置() {
        val root = File("src/main/java/com/RobinNotBad/BiliClient")
        val host = File(root, "activity/player/PlayerControlLayout.kt").readText()
        // 只要回到原先 screen_round && !newUi 的位置，方屏仅开「顶栏居中」就再次失效。
        assertTrue(Regex("""if \(!PlayerUiSwitch.isNewUiEnabled\(\)\) \{[^}]*PlayerTopbarLayout.read\(this\).bindLegacy""")
            .containsMatchIn(host))
        val modern = File(root, "player/PlayerNewUiController.kt").readText()
        val top = modern.substringAfter("private fun arrangeTop()").substringBefore("fun render(")
        assertTrue(top.contains("if (topbarLayout.centered)"))
        assertFalse(top.contains("if (round)"))
        val stored = File(root, "player/PlayerTopbarLayout.kt").readText()
        assertTrue(stored.contains("RoundScreenCompat.isTopbarRoundEnabled(context)"))
        assertTrue(stored.contains("TopbarCornerInset.resolvePx("))
    }

    @Test
    fun 看图评论与顶栏各自独立而弹窗阅读等页面统一用通用适配() {
        val root = File("src/main/java/com/RobinNotBad/BiliClient")
        val calls = mapOf(
            "util/TerminalDialog.kt" to "isRoundModeEnabled",
            "activity/ImageViewerActivity.kt" to "isImageRoundEnabled",
            "util/view/ReadingContour.kt" to "isRoundModeEnabled",
            "activity/ShowTextActivity.kt" to "isRoundModeEnabled",
            "util/view/TopbarActions.kt" to "isTopbarRoundEnabled",
            "adapter/ReplyAdapter.kt" to "isReplyRoundEnabled",
            "activity/video/local/DownloadListActivity.kt" to "isRoundModeEnabled",
            "activity/settings/UpdateActivity.kt" to "isRoundModeEnabled",
            "activity/settings/SettingPlayerUiActivity.kt" to "isRoundModeEnabled",
            "ui/appearance/RoundListEffect.kt" to "isRoundModeEnabled",
            "ui/widget/RoundChoiceListOverlay.kt" to "isRoundModeEnabled",
            "activity/disguise/DisguiseRoundPadding.kt" to "isRoundModeEnabled",
            "activity/disguise/BluetoothDisguiseActivity.kt" to "isRoundModeEnabled",
            "activity/MenuActivity.kt" to "isRoundModeEnabled"
        )
        val call = Regex("""\bRoundScreenCompat\s*\.\s*(\w+)\s*\(""")
        for ((path, method) in calls) {
            val source = File(root, path).readText()
            assertFalse("$path 不应绕过圆屏判据", bypass.containsMatchIn(source))
            val methods = call.findAll(source).map { it.groupValues[1] }.toSet()
            assertTrue("$path 应调用 $method", method in methods)
            if (method != "isRoundModeEnabled") {
                assertFalse("$path 不应再用通用或系统判据覆盖子开关",
                    "isRoundModeEnabled" in methods || "isRoundScreen" in methods)
            }
        }
    }

    @Test
    fun 顶栏评论与看图各自绑定正确键且未设置时跟随通用() {
        val source = File("src/main/java/com/RobinNotBad/BiliClient/util/RoundScreenCompat.kt").readText()
        val functions = source.split(Regex("""\bfun\s+"""))
        for (page in listOf("Topbar", "Reply", "Image")) {
            val method = "is${page}RoundEnabled"
            val body = functions.single { it.startsWith(method) }.replace(Regex("\\s+"), "")
            val key = "SettingsKeys.UI_ROUND_${page.uppercase()}"
            assertTrue("$method 应使用 $key", body.contains("resolveRoundOption($key)"))
            assertTrue("$method 缺值时应跟随通用", body.contains("isRoundModeEnabled(context)"))
        }
    }

    @Test
    fun 视频画面内接圆缩放默认关闭并已在播放器画面设置注册() {
        assertFalse("默认应关闭内接圆缩小以铺满大画面", RoundScreenCompat.isPlayerRoundVideoFitEnabled())
        SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_UI_ROUND_VIDEO_FIT, true)
        assertTrue(RoundScreenCompat.isPlayerRoundVideoFitEnabled())

        val row = PlayerSettingsPlan.byKey[SettingsKeys.PLAYER_UI_ROUND_VIDEO_FIT]
        assertEquals(PlayerSettingsPlan.Page.PICTURE, row?.page)
        assertEquals(null, row?.fold)
    }

    @Test
    fun 一键开关圆屏适配不改播放器边距() {
        fun read() = PlayerScreenMetricsPolicy.contentInsets(400, 500) { key, default ->
            SharedPreferencesUtil.getInt(key, default)
        }
        RoundScreenCompat.applyAllRoundAdaptations(true)
        assertEquals(RoundInsets.Insets(0, 0, 0, 0), read())
        SharedPreferencesUtil.putInt(SettingsKeys.PLAYER_PADDING_H, 4)
        SharedPreferencesUtil.putInt(SettingsKeys.PLAYER_PADDING_TOP, 2)
        SharedPreferencesUtil.putInt(SettingsKeys.PLAYER_PADDING_BOTTOM, 6)
        for (enabled in listOf(false, true)) {
            RoundScreenCompat.applyAllRoundAdaptations(enabled)
            assertEquals(RoundInsets.Insets(16, 10, 16, 30), read())
        }
    }

    @Test
    fun 无显式偏好自动圆屏与方屏决定普通页面留白() {
        val autoRound = RoundScreenCompat.resolveMode(null) {
            RoundScreenCompat.isLikelyRoundWatch(466, 466, 2f, "OPPO OWW251")
        }
        val rectangle = RoundScreenCompat.resolveMode(null) {
            RoundScreenCompat.isLikelyRoundWatch(378, 496, 2f, "OPPO OWW221")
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
        return 466 - insets.top - insets.bottom
    }
}
