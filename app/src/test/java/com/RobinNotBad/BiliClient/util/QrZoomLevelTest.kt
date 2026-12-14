package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [QrZoomLevel] 的单元测试：钉住二维码缩放的循环顺序。
 *
 * 控制台反馈 #362 报的是「切换时的提示和实际大小不符」——根因是提示文案取自切换后的档位，
 * 而文案本身按另一套顺序配，三档全差一格。现在提示跟着 [QrZoomLevel.next] 走，
 * 只要这里顺序对，提示就不会再和实际大小相反。
 */
class QrZoomLevelTest {

    @Test
    fun 点一下依次是大到中中到小小到大() {
        assertEquals(QrZoomLevel.MEDIUM, QrZoomLevel.LARGE.next)
        assertEquals(QrZoomLevel.SMALL, QrZoomLevel.MEDIUM.next)
        assertEquals(QrZoomLevel.LARGE, QrZoomLevel.SMALL.next)
    }

    @Test
    fun 点三下回到原点且每一下都换档() {
        QrZoomLevel.values().forEach { start ->
            var current = start
            repeat(3) {
                val next = current.next
                assertTrue("点一下必须换档，不能原地不动：$start", current != next)
                current = next
            }
            assertEquals("点三下应回到起点：$start", start, current)
        }
    }

    @Test
    fun 下一档始终落在三档之内() {
        val all = QrZoomLevel.values().toList()
        assertEquals(3, all.size)
        all.forEach { level -> assertTrue("${level.name} 的下一档不在三档里", level.next in all) }
    }
}
