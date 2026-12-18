package com.RobinNotBad.BiliClient.uitest

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.KeyEvent
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.UIPreviewActivity
import org.junit.Assert.*
import org.junit.Test

/** 在断网的干净测试设备上运行：只注入网络结果，走真实的生命周期、窗口焦点与反馈弹窗。 */
class FeedbackReplyForegroundTest {
    @Test fun replyWhileStoppedWaitsForForegroundAndDismissesOnce() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext.applicationContext as BiliTerminal
        val count = 23
        val body = app.getString(R.string.msg_feedback_unread_body, count)
        ActivityScenario.launch(UIPreviewActivity::class.java).use { scene ->
            try {
                assertTrue("测试页没有取到焦点", await {
                    var focused = false
                    scene.onActivity { focused = it.hasWindowFocus() }
                    focused
                })
                // 用真正的 Home 离开本应用，不把测试库用于遮挡页面的 Activity 当成用户前台。
                assertTrue(inst.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
                assertTrue("回桌面后仍留下旧宿主", await { BiliTerminal.getCurrentActivity() == null })
                inst.runOnMainSync { app.onFeedbackUnreadCount(count) }
                scene.moveToState(Lifecycle.State.RESUMED)
                assertTrue("前台窗口没有收到后台期间的反馈提醒", await {
                    val root = inst.uiAutomation.rootInActiveWindow ?: return@await false
                    val matches = root.findAccessibilityNodeInfosByText(body)
                    val found = matches.isNotEmpty()
                    @Suppress("DEPRECATION")
                    matches.forEach { it.recycle() }
                    @Suppress("DEPRECATION")
                    root.recycle()
                    found
                })
                // 已打开时再收到同一条数，按一次返回应回到原页，而不是另一个相同弹窗。
                inst.runOnMainSync { app.onFeedbackUnreadCount(count) }
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue("关闭后原页没有取回焦点", await {
                    inst.waitForIdleSync()
                    var focused = false
                    scene.onActivity { focused = it.hasWindowFocus() }
                    focused
                })
            } finally {
                inst.runOnMainSync { app.onFeedbackUnreadCount(0) }
            }
        }
    }

    private fun await(predicate: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5000
        while (SystemClock.uptimeMillis() < deadline) {
            if (predicate()) return true
            SystemClock.sleep(50)
        }
        return false
    }
}
