package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 回归守卫：R.id.btn_share 在不同布局里不都是文字控件。
 *
 * activity_image_viewer.xml 的底部分享键是 ImageButton（PR #264 新增），
 * 而 WatchChrome.apply 在紧屏手表上会对它做 findViewById<TextView> 硬转，
 * 导致打开图片查看器即 ClassCastException（崩溃 #1474~1478）。
 * 这里直接锁住源码写法：btn_share 必须用 View + as? TextView 安全转换。
 */
class WatchChromeBtnShareCastTest {

    private val source = File(
        "src/main/java/com/RobinNotBad/BiliClient/util/view/WatchChrome.kt"
    ).readText()

    /** 去掉空白后的源码，用来断言「写法」而不受换行 / 缩进影响。 */
    private val compact = source.replace(Regex("\\s+"), "")

    @Test
    fun `btn_share 不能按 TextView 硬转`() {
        assertFalse(
            "WatchChrome 禁止对 R.id.btn_share 使用 findViewById<TextView> 硬转",
            compact.contains("findViewById<TextView>(R.id.btn_share)")
        )
        assertTrue(
            "WatchChrome 须用 View + as? TextView 安全转换 btn_share",
            compact.contains("(activity.findViewById<View>(R.id.btn_share)as?TextView)")
        )
    }

    @Test
    fun `页面标题与时钟也须安全转换`() {
        assertFalse(
            "WatchChrome 禁止对 R.id.pageName 使用 findViewById<TextView> 硬转",
            compact.contains("findViewById<TextView>(R.id.pageName)")
        )
        assertFalse(
            "WatchChrome 禁止对 R.id.timeText 使用 findViewById<TextView> 硬转",
            compact.contains("findViewById<TextView>(R.id.timeText)")
        )
    }
}
