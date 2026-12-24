package com.RobinNotBad.BiliClient.util.display

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 本轮新增的几个小工具的单测：设备大类、系统栏内缩的纯函数、上次贡献状态的编解码。
 *
 * 只测不碰 android.* 的部分；取值入口（要 Context / View）留给真机验证。
 */
class DisplaySupportTest {

    // ==================== 设备大类 ====================

    @Test
    fun 手表界面优先判为手表() {
        assertEquals("watch", DisplayDeviceCategory.of(true, 400f, ""))
    }

    @Test
    fun 品牌关键词判为手表() {
        assertEquals("watch", DisplayDeviceCategory.of(false, 100f, "XTC"))
        assertEquals("watch", DisplayDeviceCategory.of(false, 100f, "小天才"))
        assertEquals("watch", DisplayDeviceCategory.of(false, 100f, "AMAZFIT"))
    }

    @Test
    fun 短边够宽且无手表特征判为手机() {
        assertEquals("phone", DisplayDeviceCategory.of(false, 320f, "Xiaomi"))
        assertEquals("phone", DisplayDeviceCategory.of(false, 411f, "Xiaomi"))
    }

    @Test
    fun 短边不够宽又不像手表就归其他() {
        assertEquals("other", DisplayDeviceCategory.of(false, 319f, "Xiaomi"))
        assertEquals("other", DisplayDeviceCategory.of(false, 100f, ""))
    }

    @Test
    fun 任何输入都不产出词典笔() {
        // 点读笔没有可靠的公开特征，硬猜只会把数据搞脏
        val inputs = listOf(
            Triple(true, 100f, ""),
            Triple(false, 100f, "xtc"),
            Triple(false, 360f, "Xiaomi"),
            Triple(false, 200f, "未知品牌")
        )
        for ((watchUi, shortEdgeDp, hints) in inputs) {
            assertFalse(
                "不该判成 dictionary_pen：$watchUi/$shortEdgeDp/$hints",
                DisplayDeviceCategory.of(watchUi, shortEdgeDp, hints) == "dictionary_pen"
            )
        }
    }

    // ==================== 系统栏内缩（纯函数） ====================

    @Test
    fun 没有导航栏时底边为0() {
        assertEquals(InsetsBox(0, 24, 0, 0), DisplayInsets.barBox(24, 48, false))
    }

    @Test
    fun 有导航栏时底边取导航栏高度() {
        assertEquals(InsetsBox(0, 24, 0, 48), DisplayInsets.barBox(24, 48, true))
    }

    @Test
    fun 负数一律归零() {
        assertEquals(InsetsBox(0, 0, 0, 0), DisplayInsets.barBox(-5, -5, true))
    }

    @Test
    fun 夹紧到物理边长以内且不为负() {
        val box = InsetsBox(-10, 999, 30, 40)
        assertEquals(InsetsBox(0, 200, 30, 40), DisplayInsets.clamp(box, 100, 200))
        assertEquals(InsetsBox(0, 0, 0, 0), DisplayInsets.clamp(box, -1, -1))
    }

    @Test
    fun 合并取每边较大值() {
        val a = InsetsBox(1, 2, 3, 4)
        val b = InsetsBox(5, 1, 2, 9)
        assertEquals(InsetsBox(5, 2, 3, 9), DisplayInsets.merge(a, b))
        assertEquals(a, DisplayInsets.merge(a, null))
    }

    @Test
    fun 全零判断() {
        assertTrue(DisplayInsets.isAllZero(null))
        assertTrue(DisplayInsets.isAllZero(InsetsBox(0, 0, 0, 0)))
        assertFalse(DisplayInsets.isAllZero(InsetsBox(0, 1, 0, 0)))
    }

    // ==================== 上次贡献状态 ====================

    @Test
    fun 状态编解码往返一致() {
        val status = DisplayContributionStatus(
            state = DisplayContributionStatus.STATE_SUCCESS,
            kind = "sample",
            code = 0,
            message = "已上传",
            at = 1730000000000L,
            sampleId = "6f1c"
        )
        val decoded = DisplayContributionStatus.decode(status.encode())
        assertEquals(status, decoded)
    }

    @Test
    fun 没有sampleId时往返仍为null() {
        val status = DisplayContributionStatus(
            state = DisplayContributionStatus.STATE_QUEUED,
            kind = "feedback",
            code = 0,
            message = "已加入待上传队列",
            at = 1730000000000L,
            sampleId = null
        )
        val decoded = DisplayContributionStatus.decode(status.encode())
        assertEquals(status, decoded)
        assertNull(decoded!!.sampleId)
    }

    @Test
    fun 坏数据一律返回null而不抛异常() {
        assertNull(DisplayContributionStatus.decode(null))
        assertNull(DisplayContributionStatus.decode(""))
        assertNull(DisplayContributionStatus.decode("   "))
        assertNull(DisplayContributionStatus.decode("这不是 JSON"))
        assertNull(DisplayContributionStatus.decode("{}"))
        assertNull(DisplayContributionStatus.decode("{\"state\":1}"))
        assertNull(DisplayContributionStatus.decode("{\"state\":\"  \"}"))
    }

    @Test
    fun 缺字段时用默认值补齐() {
        val decoded = DisplayContributionStatus.decode("{\"state\":\"failed\"}")
        assertEquals(DisplayContributionStatus.STATE_FAILED, decoded!!.state)
        assertEquals("", decoded.kind)
        assertEquals(-1, decoded.code)
        assertEquals("", decoded.message)
        assertEquals(0L, decoded.at)
        assertNull(decoded.sampleId)
    }
}
