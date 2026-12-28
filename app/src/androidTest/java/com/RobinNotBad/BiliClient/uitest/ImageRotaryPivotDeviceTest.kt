package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import com.github.chrisbanes.photoview.PhotoView
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** 本地图片、真实 PhotoView 及两条表冠缩放落地路径，无需第三方登录或网络。 */
class ImageRotaryPivotDeviceTest {
    @Test fun pannedImageRetainsViewportAnchorAndScaleLimits() = withPhoto { scene, photo ->
        lateinit var baseCenter: FloatArray
        scene.onActivity { viewer ->
            baseCenter = sourceAtCenter(photo)
            val cx = photo.width / 2f
            val cy = photo.height / 2f
            photo.setScale(3f, cx, cy, false)
            val supp = Matrix().also { photo.getSuppMatrix(it) }
            supp.postTranslate(-cx * .3f, cy * .2f)
            assertTrue(photo.setSuppMatrix(supp))
            val anchor = sourceAtCenter(photo)

            // 通用表冠落地（公开版不启用可选输入门面，直接调用其真实落地函数）。
            val generic = ImageViewerActivity::class.java.getDeclaredMethod(
                "rotaryZoomPhotoView", PhotoView::class.java,
                Float::class.javaPrimitiveType, Float::class.javaPrimitiveType
            ).apply { isAccessible = true }
            assertEquals(true, generic.invoke(viewer, photo, 1f, 1.25f))
            assertEquals(3.75f, photo.scale, .01f)
            assertArrayEquals(anchor, sourceAtCenter(photo), .1f)
            // 普通公开入口；由可选输入实现调用，不借助私有功能即可验证。
            assertTrue(viewer.scaleContentBy(.8f))
            assertEquals(3f, photo.scale, .01f)
            assertArrayEquals(anchor, sourceAtCenter(photo), .1f)
        }
        SystemClock.sleep(350)
        scene.onActivity { viewer ->
            assertEquals("旧校验不得覆盖最新倍率", 3f, photo.scale, .01f)
            assertTrue(viewer.scaleContentBy(10f))
            assertEquals(6.25f, photo.scale, .01f)
            assertFalse(viewer.scaleContentBy(1.25f))
            assertTrue(viewer.scaleContentBy(.01f))
            assertEquals(1f, photo.scale, .01f)
            assertFalse(viewer.scaleContentBy(.8f))
            assertArrayEquals(baseCenter, sourceAtCenter(photo), .1f)
        }
    }

    @Test fun resetRecoveryDoesNotOverrideNewTouch() = withPhoto { scene, photo ->
        lateinit var expected: FloatArray
        scene.onActivity { viewer ->
            photo.setScale(3f, photo.width / 2f, photo.height / 2f, false)
            val supp = Matrix().also { photo.getSuppMatrix(it) }
            supp.postTranslate(-photo.width * .15f, photo.height * .1f)
            photo.setSuppMatrix(supp)
            assertTrue(viewer.scaleContentBy(1.25f))
            expected = sourceAtCenter(photo)
            // 模拟 PhotoView 同页重排时回原比例，恢复一次但保留偏移。
            photo.setScale(1f, photo.width / 2f, photo.height / 2f, false)
        }
        SystemClock.sleep(350)
        scene.onActivity { viewer ->
            assertEquals(3.75f, photo.scale, .01f)
            assertArrayEquals(expected, sourceAtCenter(photo), .1f)
            assertTrue(viewer.scaleContentBy(.8f))
            val now = SystemClock.uptimeMillis()
            for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL)) {
                val event = MotionEvent.obtain(now, now, action, photo.width / 2f, photo.height / 2f, 0)
                try { viewer.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            photo.setScale(1f, photo.width / 2f, photo.height / 2f, false)
        }
        SystemClock.sleep(350)
        scene.onActivity { assertEquals("新触摸后不得恢复旧倍率", 1f, photo.scale, .01f) }
    }

    private fun withPhoto(block: (ActivityScenario<ImageViewerActivity>, PhotoView) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("rotary-pivot-", ".png", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            val intent = Intent(context, ImageViewerActivity::class.java)
                .putStringArrayListExtra("imageList", arrayListOf(file.absolutePath))
            ActivityScenario.launch<ImageViewerActivity>(intent).use { scene ->
                var photo: PhotoView? = null
                val deadline = SystemClock.uptimeMillis() + 15000
                while (photo == null && SystemClock.uptimeMillis() < deadline) {
                    scene.onActivity { viewer ->
                        val pages = ImageViewerActivity::class.java.getDeclaredField("pages")
                            .apply { isAccessible = true }.get(viewer) as List<*>
                        val page = pages.firstOrNull() ?: return@onActivity
                        val candidate = page.javaClass.getDeclaredField("photoView")
                            .apply { isAccessible = true }.get(page) as PhotoView
                        if (candidate.drawable != null &&
                            candidate.width > 0 && candidate.height > 0
                        ) photo = candidate
                    }
                    if (photo == null) SystemClock.sleep(50)
                }
                assertNotNull("本地图片未就绪", photo)
                block(scene, checkNotNull(photo))
            }
        } finally {
            file.delete()
        }
    }

    private fun sourceAtCenter(photo: PhotoView): FloatArray {
        val draw = Matrix().also { photo.getDisplayMatrix(it) }
        val inverse = Matrix()
        assertTrue(draw.invert(inverse))
        return floatArrayOf(photo.width / 2f, photo.height / 2f).also { inverse.mapPoints(it) }
    }
}
