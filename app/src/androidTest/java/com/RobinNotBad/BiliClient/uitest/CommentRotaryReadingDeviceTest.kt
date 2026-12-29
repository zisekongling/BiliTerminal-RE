package com.RobinNotBad.BiliClient.uitest

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import com.RobinNotBad.BiliClient.activity.settings.UIPreviewActivity
import com.RobinNotBad.BiliClient.adapter.ReplyAdapter
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper
import com.RobinNotBad.BiliClient.ui.widget.RotaryRecyclerView
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 混合长短真实评论卡片；验证滚动消费方向而非按平均行高估算的滚动条。 */
class CommentRotaryReadingDeviceTest {
    private fun turn(list: RotaryRecyclerView, axis: Float, pageFallback: Boolean) {
        val now = SystemClock.uptimeMillis()
        val coords = MotionEvent.PointerCoords().apply { setAxisValue(MotionEvent.AXIS_SCROLL, axis) }
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0 }), arrayOf(coords),
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_ROTARY_ENCODER, 0)
        try {
            if (pageFallback) {
                val direction = if (axis > 0f) -1 else 1
                val target = RotaryScrollHelper.findScrollTarget(list.rootView, direction)
                val dy = Math.round(RotaryScrollHelper.rotaryDeltaPx(event, list.context, 1f))
                if (target != null && dy != 0) RotaryScrollHelper.scrollBy(target, dy)
            } else {
                assertTrue(RotaryScrollHelper.isRotaryScroll(event))
                val dy = Math.round(RotaryScrollHelper.rotaryDeltaPx(event, list.context, 1f))
                if (dy != 0) RotaryScrollHelper.scrollBy(list, dy)
            }
        } finally {
            event.recycle()
        }
    }

    @Test fun sameDirectionDoesNotFightCommentFocus() {
        ActivityScenario.launch(UIPreviewActivity::class.java).use { scene ->
            lateinit var list: RotaryRecyclerView
            lateinit var top: View
            val deltas = mutableListOf<Int>()
            scene.onActivity { activity ->
                val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                top = View(activity).apply { isFocusableInTouchMode = true }
                root.addView(top, LinearLayout.LayoutParams(-1, 16))
                list = RotaryRecyclerView(activity).apply {
                    // 与 ReplyFragment / ReplyInfoActivity 使用相同的设置、Adapter 和 LayoutManager。
                    preserveReadingPositionOnRotary = true
                    isFocusableInTouchMode = true
                    layoutManager = CustomLinearManager(activity)
                    itemAnimator = null
                    val replies = ArrayList((0 until 80).map { n -> Reply().apply {
                        rpid = n + 1L
                        oid = 1L
                        message = if (n % 3 == 0) "短评论 $n" else "不同高度的评论 ".repeat(if (n % 3 == 1) 50 else 12)
                        pubTime = "刚刚"
                        sender = UserInfo(n+1L, "用户 $n", "", "", 0, 0, 1, false, "", 0, "", 0)
                        voteId = -1
                    } })
                    adapter = ReplyAdapter(activity, replies, 1L, 0L, 0L, 1, 3, 1)
                    addOnScrollListener(object : RecyclerView.OnScrollListener() {
                        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                            if (dy != 0) deltas.add(dy)
                        }
                    })
                }
                root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
                activity.setContentView(root)
                top.requestFocus()
            }
            fun waitIdle() {
                val deadline = SystemClock.uptimeMillis() + 5000
                var idle = false
                while (!idle && SystemClock.uptimeMillis() < deadline) {
                    scene.onActivity { idle = list.hasWindowFocus() && list.childCount > 1 &&
                        list.scrollState == RecyclerView.SCROLL_STATE_IDLE && !list.hasPendingAdapterUpdates() }
                    if (!idle) SystemClock.sleep(40)
                }
                assertTrue("评论列表未稳定", idle)
            }
            fun drive(axis: Float, fallback: Boolean, spacing: Long) {
                scene.onActivity { deltas.clear() }
                repeat(7) {
                    scene.onActivity { turn(list, axis, fallback) }
                    SystemClock.sleep(spacing)
                }
                waitIdle()
                scene.onActivity {
                    assertTrue("表冠未移动：$deltas", deltas.isNotEmpty())
                    assertTrue("表冠同向却反滚：$deltas", deltas.all { if (axis < 0) it >= 0 else it <= 0 })
                }
            }
            waitIdle()
            // 自动页面接续应保留现行 descendantFocusability；不禁止用户的 DPAD 进入子控件。
            scene.onActivity {
                val old = list.descendantFocusability
                assertTrue(list.requestPageReadingFocus())
                assertTrue(list.hasFocus())
                assertEquals(old, list.descendantFocusability)
                assertEquals(ViewGroup.FOCUS_AFTER_DESCENDANTS, old)
            }
            drive(-1f, false, 300L)
            drive(-1f, false, 20L)
            drive(-1f, true, 300L)
            scene.onActivity {
                val old = list.descendantFocusability
                top.requestFocus()
                deltas.clear()
                assertTrue(list.requestPageReadingFocus())
                assertTrue(list.hasFocus())
                assertEquals(old, list.descendantFocusability)
            }
            SystemClock.sleep(600)
            scene.onActivity { assertTrue("无输入时自动焦点不应滚动：$deltas", deltas.isEmpty()) }
            drive(1f, false, 300L)
            scene.onActivity {
                // 用户主动的触摸滚动仍走 RecyclerView 原路径。
                deltas.clear()
                val downTime = SystemClock.uptimeMillis()
                val x = list.width / 2f
                val start = list.height * .7f
                val end = list.height * .3f
                fun touch(action: Int, y: Float, time: Long) {
                    val e = MotionEvent.obtain(downTime, time, action, x, y, 0)
                    e.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { list.onTouchEvent(e) } finally { e.recycle() }
                }
                touch(MotionEvent.ACTION_DOWN, start, downTime)
                touch(MotionEvent.ACTION_MOVE, (start + end) / 2f, downTime + 150L)
                touch(MotionEvent.ACTION_MOVE, end, downTime + 300L)
                touch(MotionEvent.ACTION_UP, end, downTime + 450L)
            }
            waitIdle()
            scene.onActivity { assertTrue("触摸拖动仍应向下滚动：$deltas", deltas.any { it > 0 }) }
        }
    }
}
