package com.RobinNotBad.BiliClient.uitest

import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.FeedbackActivity
import com.RobinNotBad.BiliClient.util.UiText
import org.junit.Assert.*
import org.junit.Test

/** 经过真实的反馈页缩略图与确认框，不读取相册、不发送反馈。HWARC 上另验两按钮没有共用的横行。 */
@SdkSuppress(minSdkVersion = 21)
class FeedbackRemoveImageDialogTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun await(check: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 8000
        do {
            inst.waitForIdleSync()
            if (check()) return
            SystemClock.sleep(60)
        } while (SystemClock.elapsedRealtime() < end)
        fail("等待缩略图或弹窗超时")
    }

    @Test fun cancelKeepsAttachmentAndRemoveDropsOnlyIt() {
        ActivityScenario.launch(FeedbackActivity::class.java).use { scene ->
            val cls = FeedbackActivity::class.java
            val images = cls.getDeclaredField("pickedImages").apply { isAccessible = true }
            val enabled = cls.getDeclaredField("imageEnabled").apply { isAccessible = true }
            val render = cls.getDeclaredMethod("renderImages").apply { isAccessible = true }
            fun imageCount(): Int {
                var count = -1
                scene.onActivity { count = (images.get(it) as List<*>).size }
                return count
            }
            fun tapThumb() = scene.onActivity {
                // 用本地应用图标充当已选截图。服务端是否临时开放图片上传不影响确认框测试。
                enabled.setBoolean(it, true)
                render.invoke(it)
                assertTrue(it.findViewById<LinearLayout>(R.id.screenshot_row).getChildAt(0).performClick())
            }

            await {
                var ready = false
                scene.onActivity { ready = it.findViewById<LinearLayout>(R.id.screenshot_row) != null }
                ready
            }
            scene.onActivity {
                @Suppress("UNCHECKED_CAST")
                (images.get(it) as MutableList<Uri>).add(
                    Uri.parse("android.resource://${it.packageName}/${it.applicationInfo.icon}")
                )
            }
            val remove = inst.targetContext.getString(R.string.btn_feedback_image_remove)
            val cancel = UiText.of("取消")
            for (action in listOf(cancel, remove)) {
                tapThumb()
                await {
                    val root = inst.uiAutomation.rootInActiveWindow ?: return@await false
                    val buttons = listOf(cancel, remove).map { label ->
                        root.findAccessibilityNodeInfosByText(label).firstOrNull { it.text == label && it.isClickable }
                    }
                    if (buttons.any { it == null }) return@await false
                    val (first, second) = buttons.filterNotNull()
                    if (Build.BRAND.equals("HUAWEI", true) && Build.DEVICE.equals("HWARC", true)) {
                        val a = Rect().also(first::getBoundsInScreen)
                        val b = Rect().also(second::getBoundsInScreen)
                        assertTrue("取消和移除不能横向相邻：$a / $b", a.bottom <= b.top)
                    }
                    (if (action == cancel) first else second).performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                await {
                    val root = inst.uiAutomation.rootInActiveWindow ?: return@await false
                    root.findAccessibilityNodeInfosByText(remove).none { it.text == remove && it.isClickable }
                }
                assertEquals(if (action == cancel) 1 else 0, imageCount())
            }
        }
    }
}
