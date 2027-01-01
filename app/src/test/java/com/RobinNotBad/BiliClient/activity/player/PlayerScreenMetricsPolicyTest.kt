package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.view.RoundInsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PlayerScreenMetricsPolicy] 的纯 JVM 单测（反馈 #31「载入中切后台再回来画面比例奇怪」）。
 *
 * 两条要在计算层钉死的规则：
 * 1. **只有软件旋屏**才互换宽高。真旋转后 `DisplayMetrics` 自己已经是横屏值，再换一次就转回去了；
 * 2. 播放器重建窗口期读到的 0 尺寸不能当成"没有视频"直接放弃，要退回上一次已知的有效值，
 *    否则画面区域会一直停在歪掉的旧布局上。
 */
class PlayerScreenMetricsPolicyTest {

    // ---------- screenSize ----------

    @Test
    fun 竖屏时屏幕尺寸就是窗口尺寸() {
        val size = PlayerScreenMetricsPolicy.screenSize(466, 466, softwareLandscape = false)
        assertEquals(466, size.width)
        assertEquals(466, size.height)
        val rect = PlayerScreenMetricsPolicy.screenSize(360, 640, softwareLandscape = false)
        assertEquals(360, rect.width)
        assertEquals(640, rect.height)
    }

    @Test
    fun 软件旋屏时宽高互换() {
        val size = PlayerScreenMetricsPolicy.screenSize(360, 640, softwareLandscape = true)
        assertEquals("软件旋屏靠 rotation=90 摆画面，逻辑宽高必须互换", 640, size.width)
        assertEquals(360, size.height)
    }

    @Test
    fun 界面推荐边距不影响播放器默认值和独立设置() {
        val prefs = mutableMapOf(SettingsKeys.PADDING_H to 5, SettingsKeys.PADDING_TOP to 3,
            SettingsKeys.PADDING_BOTTOM to 7, SettingsKeys.PADDING_V to 9)
        fun read() = PlayerScreenMetricsPolicy.contentInsets(400, 500) { key, default -> prefs[key] ?: default }
        assertEquals(RoundInsets.Insets(0, 0, 0, 0), read())
        prefs[SettingsKeys.PLAYER_PADDING_H] = 4
        prefs[SettingsKeys.PLAYER_PADDING_TOP] = 2
        prefs[SettingsKeys.PLAYER_PADDING_BOTTOM] = 6
        assertEquals(RoundInsets.Insets(16, 10, 16, 30), read())
    }

    @Test
    fun 播放器可用尺寸先扣播放器边距() {
        val insets = RoundInsets.Insets(left = 18, top = 20, right = 18, bottom = 24)
        val size = PlayerScreenMetricsPolicy.viewportSize(360, 640, insets, softwareLandscape = false)
        assertEquals("左右各扣 18px，不能仍按整屏 360 算画面", 324, size.width)
        assertEquals("上下分别按上 / 下边距扣，不能共用一个纵向值", 596, size.height)
    }

    @Test
    fun 软件旋屏互换的是扣除边距后的尺寸() {
        val insets = RoundInsets.Insets(left = 18, top = 20, right = 18, bottom = 24)
        val size = PlayerScreenMetricsPolicy.viewportSize(360, 640, insets, softwareLandscape = true)
        assertEquals(596, size.width)
        assertEquals(324, size.height)
    }

    @Test
    fun 软件旋屏相对父容器边距平移且回竖屏后无残留位移() {
        // 同一布局旋转后改变内边距并再次布局；父容器给出的左、上坐标会随之更新。
        for (insets in listOf(
            RoundInsets.Insets(0, 0, 0, 0),
            RoundInsets.Insets(20, 11, 20, 31),
            RoundInsets.Insets(43, 10, 43, 17)
        )) {
            val landscape = PlayerScreenMetricsPolicy.viewportSize(400, 500, insets, true)
            val turn = PlayerScreenMetricsPolicy.rootTransform(landscape, softwareLandscape = true)
            assertEquals(90f, turn.degrees, 0f)
            // 旋转后的四角，以父容器布局的左上角为基准，仍恰好落在留边范围内。
            val translatedPivotX = insets.left + turn.translationXPx
            assertEquals(insets.left.toFloat(), translatedPivotX - landscape.height, 0f)
            assertEquals((400 - insets.right).toFloat(), translatedPivotX, 0f)
            assertEquals(500 - insets.bottom, insets.top + landscape.width)

            val portrait = PlayerScreenMetricsPolicy.viewportSize(400, 500, insets, false)
            val upright = PlayerScreenMetricsPolicy.rootTransform(portrait, softwareLandscape = false)
            assertEquals(0f, upright.degrees, 0f)
            assertEquals(0f, upright.translationXPx, 0f)
            assertEquals(400 - insets.right, insets.left + portrait.width)
            assertEquals(500 - insets.bottom, insets.top + portrait.height)
        }
    }

    @Test
    fun 圆屏额外下边距与边距相加() {
        val insets = RoundInsets.compute(466, 466, 10, 5, 5, round = true)
        assertEquals(46, insets.left)
        assertEquals(23, insets.top)
        assertEquals("下边距 23 + 圆屏额外 3%（13）", 36, insets.bottom)
        val size = PlayerScreenMetricsPolicy.viewportSize(466, 466, insets, softwareLandscape = false)
        assertEquals(374, size.width)
        assertEquals(407, size.height)
    }

    @Test
    fun 异常边距不会算出负尺寸() {
        val insets = RoundInsets.Insets(left = 300, top = 500, right = 300, bottom = 500)
        val size = PlayerScreenMetricsPolicy.viewportSize(466, 466, insets, softwareLandscape = false)
        assertEquals(0, size.width)
        assertEquals(0, size.height)
    }

    @Test
    fun 圆屏内接缩放保持方形视口原尺寸() {
        val viewport = PlayerScreenMetricsPolicy.Size(450, 450)
        val landscape = PlayerScreenMetricsPolicy.Size(1920, 1080)
        val portrait = PlayerScreenMetricsPolicy.Size(1080, 1920)
        assertEquals(PlayerScreenMetricsPolicy.Size(392, 221),
            PlayerScreenMetricsPolicy.roundVideoFitSize(viewport, landscape))
        assertEquals(PlayerScreenMetricsPolicy.Size(221, 392),
            PlayerScreenMetricsPolicy.roundVideoFitSize(viewport, portrait))
    }

    @Test
    fun 圆屏内接缩放有独立上下边距时不得裁切竖视频() {
        val viewport = PlayerScreenMetricsPolicy.viewportSize(450, 450,
            RoundInsets.compute(450, 450, 0, 30, 30, round = false), false)
        assertEquals(PlayerScreenMetricsPolicy.Size(450, 180), viewport)
        val fitted = PlayerScreenMetricsPolicy.roundVideoFitSize(viewport,
            PlayerScreenMetricsPolicy.Size(1080, 1920))
        assertEquals(PlayerScreenMetricsPolicy.Size(88, 157), fitted)
    }

    @Test
    fun 圆屏内接缩放软件旋屏后仍受视口短边约束() {
        val viewport = PlayerScreenMetricsPolicy.viewportSize(450, 450,
            RoundInsets.compute(450, 450, 30, 0, 0, round = false), true)
        assertEquals(PlayerScreenMetricsPolicy.Size(450, 180), viewport)
        val fitted = PlayerScreenMetricsPolicy.roundVideoFitSize(viewport,
            PlayerScreenMetricsPolicy.Size(1080, 1920))
        assertEquals(PlayerScreenMetricsPolicy.Size(88, 157), fitted)
    }

    @Test
    fun 非正方形视口的各种源比例均完整落在视口内接圆() {
        for (viewport in listOf(PlayerScreenMetricsPolicy.Size(360, 640),
            PlayerScreenMetricsPolicy.Size(640, 360),
            PlayerScreenMetricsPolicy.Size(450, 180),
            PlayerScreenMetricsPolicy.Size(180, 450))) {
            for (source in listOf(PlayerScreenMetricsPolicy.Size(1920, 1080),
                PlayerScreenMetricsPolicy.Size(1080, 1920), PlayerScreenMetricsPolicy.Size(1080, 1080))) {
                val fitted = PlayerScreenMetricsPolicy.roundVideoFitSize(viewport, source)
                assertTrue(fitted.width <= viewport.width && fitted.height <= viewport.height)
                // 四角落在内接圆内（最近像素取整每边至多 0.5px）。
                val diameter = minOf(viewport.width, viewport.height)
                val diagonal = Math.hypot(fitted.width.toDouble(), fitted.height.toDouble())
                assertTrue("viewport=$viewport source=$source fitted=$fitted", diagonal <= diameter + 1)
            }
        }
    }

    // ---------- changed ----------

    @Test
    fun 尺寸没变不要重排() {
        val size = PlayerScreenMetricsPolicy.screenSize(466, 466, softwareLandscape = false)
        assertFalse(
            "回前台每次都重排布局会闪，尺寸一致时应当什么都不做",
            PlayerScreenMetricsPolicy.changed(466, 466, size)
        )
    }

    @Test
    fun 宽或高任一变化都要重排() {
        val size = PlayerScreenMetricsPolicy.screenSize(360, 640, softwareLandscape = false)
        assertTrue(PlayerScreenMetricsPolicy.changed(360, 641, size))
        assertTrue(PlayerScreenMetricsPolicy.changed(361, 640, size))
        assertTrue("首次（0x0）也要算变化", PlayerScreenMetricsPolicy.changed(0, 0, size))
    }

    // ---------- resolveSourceSize ----------

    @Test
    fun 优先使用播放器实时尺寸() {
        val size = PlayerScreenMetricsPolicy.resolveSourceSize(1920, 1080, 1280, 720)
        assertEquals(1920, size!!.width)
        assertEquals(1080, size.height)
    }

    @Test
    fun 实时尺寸读到0时退回缓存值() {
        // 重建窗口期 videoWidth/videoHeight 可能就是 0——这是 #31 画面比例变怪的直接触发条件
        val size = PlayerScreenMetricsPolicy.resolveSourceSize(0, 0, 1920, 1080)
        assertEquals("不能因为一次读到 0 就放弃重排，否则歪掉的旧布局会留在屏幕上", 1920, size!!.width)
        assertEquals(1080, size.height)
    }

    @Test
    fun 只有一边为0也算无效() {
        val size = PlayerScreenMetricsPolicy.resolveSourceSize(1920, 0, 1280, 720)
        assertEquals(1280, size!!.width)
        assertEquals(720, size.height)
        assertNull(PlayerScreenMetricsPolicy.resolveSourceSize(-1, 1080, 0, 0))
    }

    @Test
    fun 两边都没有有效值时返回空() {
        assertNull(
            "既没有实时值也没有缓存值时才该跳过尺寸调整（例如听视频模式）",
            PlayerScreenMetricsPolicy.resolveSourceSize(0, 0, 0, 0)
        )
        assertNull(PlayerScreenMetricsPolicy.resolveSourceSize(0, 0, -1, -1))
    }

    @Test
    fun lateSizeAfterZeroOrChangedAspectReflowsVideo() {
        assertTrue(PlayerScreenMetricsPolicy.shouldResizeOnVideoSize(true, 640, 360, 0, 0))
        assertTrue(PlayerScreenMetricsPolicy.shouldResizeOnVideoSize(true, 360, 640, 640, 360))
    }

    @Test
    fun earlyInvalidOrDuplicateSizeDoesNotResetLayout() {
        assertFalse(PlayerScreenMetricsPolicy.shouldResizeOnVideoSize(false, 640, 360, 0, 0))
        assertFalse(PlayerScreenMetricsPolicy.shouldResizeOnVideoSize(true, 0, 360, 640, 360))
        assertFalse(PlayerScreenMetricsPolicy.shouldResizeOnVideoSize(true, 640, 360, 640, 360))
    }
}
