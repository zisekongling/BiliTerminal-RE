package com.RobinNotBad.BiliClient.uitest

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.debug.AppearanceShowcaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.InAppNoticePresentation
import com.RobinNotBad.BiliClient.ui.appearance.theme.InAppNoticePresenter
import org.junit.Assert.*
import org.junit.Test

/** 验证真实 View 的事件分发：普通反馈穿透，只有未读按钮响应点击。 */
class InAppNoticeTouchTest {
    @Test fun actualOverlayLeavesOrdinaryTapsToTheUnderlay() {
        ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { scene ->
            var underlyingTaps = 0
            var inboxTaps = 0
            var presenter: InAppNoticePresenter? = null
            val style = InAppNoticePresentation("capsule", "top")
            scene.onActivity { activity ->
                val root = activity.findViewById<FrameLayout>(android.R.id.content)
                root.addView(Button(activity).apply {
                    text = "underlay"; setOnClickListener { underlyingTaps++ }
                }, FrameLayout.LayoutParams(-1, -1))
                presenter = InAppNoticePresenter(activity)
                assertTrue(presenter!!.display(style, "info", 30_000, onClick = null))
            }
            val inst = InstrumentationRegistry.getInstrumentation()
            inst.waitForIdleSync()
            scene.onActivity { activity ->
                val root = activity.findViewById<FrameLayout>(android.R.id.content)
                val chip = root.getChildAt(root.childCount - 1) as TextView
                assertEquals("info", chip.text.toString())
                assertFalse(chip.isClickable)
                tap(root, chip)
            }
            inst.waitForIdleSync()
            scene.onActivity {
                assertEquals(1, underlyingTaps)
                assertTrue(presenter!!.display(style, "inbox", 30_000) { inboxTaps++ })
            }
            inst.waitForIdleSync()
            scene.onActivity { activity ->
                val root = activity.findViewById<FrameLayout>(android.R.id.content)
                val chip = root.getChildAt(root.childCount - 1) as Button
                assertTrue(chip.isClickable)
                tap(root, chip)
            }
            inst.waitForIdleSync()
            scene.onActivity { assertEquals(1, inboxTaps); assertEquals(1, underlyingTaps); presenter!!.clear() }
        }
    }

    @Test fun onlyPassiveNoticesListenAndLateShakesCannotRemoveTheNextChip() {
        ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { scene ->
            scene.onActivity { activity ->
                var starts = 0
                var stops = 0
                var old: (() -> Unit)? = null
                val presenter = InAppNoticePresenter(activity) { _, dismiss ->
                    starts++; old = dismiss
                    val stop: () -> Unit = { stops++ }
                    stop
                }
                val style = InAppNoticePresentation("capsule", "top")
                assertTrue(presenter.display(style, "普通", 10000, true, null))
                assertEquals(1, starts)
                assertTrue(presenter.display(style, "消息", 10000, true) { })
                assertEquals(1, stops); assertEquals(1, starts)
                old?.invoke()
                val root = activity.findViewById<FrameLayout>(android.R.id.content)
                assertEquals("消息", (root.getChildAt(root.childCount - 1) as Button).text.toString())
                assertTrue(presenter.display(style, "未启用", 10000, onClick = null))
                assertEquals(1, starts)
                presenter.clear()
            }
        }
    }

    private fun tap(root: FrameLayout, target: View) {
        val now = SystemClock.uptimeMillis()
        val x = target.left + target.width / 2f
        val y = target.top + target.height / 2f
        assertTrue(target.width > 0 && target.height > 0)
        for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(now, now, action, x, y, 0)
            try { root.dispatchTouchEvent(e) } finally { e.recycle() }
        }
    }
}
