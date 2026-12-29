package com.RobinNotBad.BiliClient.uitest

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImagePickerActivity
import com.RobinNotBad.BiliClient.activity.dynamic.send.SendDynamicActivity
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

/** 实际 ActivityResultRegistry 在 START 交付结果，故意延迟真实 asyncInflate 以复现竞态。 */
class SendDynamicImageResultDeviceTest {
    @Test fun pendingPickerResultSurvivesInflateAndRecreation() {
        val inst = InstrumentationRegistry.getInstrumentation()
        assertEquals("yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        assertTrue("需要真实异步 inflate", Build.VERSION.SDK_INT >= 23)
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val mid = SharedPreferencesUtil.mid
        val inflateKey = SharedPreferencesUtil.ASYNC_INFLATE_ENABLE
        assertEquals(0L, prefs.getLong(mid, 0))
        assertNull(TerminalContext.getInstance().getForwardContent())
        val hadMid = prefs.contains(mid)
        val hadInflate = prefs.contains(inflateKey)
        val oldInflate = prefs.getBoolean(inflateKey, true)
        val netField = NetWorkUtil::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val oldClient = netField.get(null)
        val offlineClient = OkHttpClient.Builder().addInterceptor { throw IOException("offline compose test") }.build()
        val executor = Class.forName("com.RobinNotBad.BiliClient.util.AsyncLayoutInflaterX\$Dispather")
            .getDeclaredField("THREAD_POOL_EXECUTOR").apply { isAccessible = true }
            .get(null) as ThreadPoolExecutor
        val release = CountDownLatch(1)
        val parked = CountDownLatch(executor.corePoolSize)
        val fixture = File.createTempFile("compose-image-", ".png", inst.targetContext.cacheDir)
        try {
            // 合成图 + 干净测试环境的本地入场判断；不提交动态或真实账号请求。
            netField.set(null, offlineClient)
            assertTrue(prefs.edit().putLong(mid, 1L).putBoolean(inflateKey, true).commit())
            val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            try { fixture.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
            finally { bitmap.recycle() }
            val uri = Uri.fromFile(fixture)
            repeat(executor.corePoolSize) {
                executor.execute {
                    parked.countDown()
                    release.await(30, TimeUnit.SECONDS)
                }
            }
            assertTrue("无法稳定延迟异步布局", parked.await(5, TimeUnit.SECONDS))

            ActivityScenario.launch<SendDynamicActivity>(Intent(inst.targetContext, SendDynamicActivity::class.java)).use { scene ->
                scene.onActivity { assertNull(it.findViewById<View>(R.id.pics_preview)) }
                // 模拟 picker 在 Activity 停止期间交回结果，START 触发实际注册的回调。
                queueResultAtStart(scene, Activity.RESULT_OK, Intent().setData(uri))
                scene.onActivity {
                    assertNull("选图回调应先于布局", it.findViewById<View>(R.id.pics_preview))
                    assertEquals(listOf(uri), selected(it))
                }
                release.countDown()
                awaitPreviews(scene, 1)

                // RE 单选入口允许多次选同一张；保存顺序/次数，不引入上游多选或去重规则。
                val picker = inst.addMonitor(
                    ImagePickerActivity::class.java.name,
                    Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri)),
                    true
                )
                try {
                    scene.onActivity { assertTrue(it.findViewById<View>(R.id.add_pic).performClick()) }
                    awaitPreviews(scene, 2)
                    assertEquals("真实添加图片入口未启动", 1, picker.hits)
                } finally {
                    inst.removeMonitor(picker)
                }
                queueResultAtStart(scene, Activity.RESULT_CANCELED, null)
                awaitPreviews(scene, 2)
                scene.recreate()
                awaitPreviews(scene, 2)
                scene.onActivity {
                    assertEquals(listOf(uri, uri), selected(it))
                    assertTrue(it.findViewById<LinearLayout>(R.id.pics_preview).getChildAt(0).performClick())
                    assertEquals(listOf(uri), selected(it))
                    assertTrue(it.findViewById<LinearLayout>(R.id.pics_preview).getChildAt(0).performClick())
                    assertTrue(selected(it).isEmpty())
                }
                awaitPreviews(scene, 0)
                repeat(10) { queueResultAtStart(scene, Activity.RESULT_OK, Intent().setData(uri)) }
                awaitPreviews(scene, 9)
            }
        } finally {
            release.countDown()
            fixture.delete()
            val edit = prefs.edit()
            if (hadMid) edit.putLong(mid, 0L) else edit.remove(mid)
            if (hadInflate) edit.putBoolean(inflateKey, oldInflate) else edit.remove(inflateKey)
            val restored = edit.commit()
            netField.set(null, oldClient)
            assertTrue(restored)
        }
    }

    private fun queueResultAtStart(scene: ActivityScenario<SendDynamicActivity>, code: Int, data: Intent?) {
        scene.moveToState(Lifecycle.State.CREATED)
        scene.onActivity { activity ->
            // 注册顺序：emoteLauncher (#0)，pickImageLauncher (#1)。
            // 用真实 registry 的请求码，模拟系统 result；未直接调用业务回调或预览方法。
            val state = Bundle()
            activity.activityResultRegistry.onSaveInstanceState(state)
            val keys = state.getStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS")!!
            val codes = state.getIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS")!!
            val index = keys.indexOf("activity_rq#1")
            assertTrue("未找到真实选图注册项", index >= 0)
            assertTrue(activity.activityResultRegistry.dispatchResult(codes[index], code, data))
        }
        scene.moveToState(Lifecycle.State.RESUMED)
    }

    @Suppress("UNCHECKED_CAST")
    private fun selected(page: SendDynamicActivity): List<Uri> =
        (SendDynamicActivity::class.java.getDeclaredField("imageUris").apply { isAccessible = true }
            .get(page) as List<Uri>).toList()

    private fun awaitPreviews(scene: ActivityScenario<SendDynamicActivity>, count: Int) {
        val deadline = SystemClock.elapsedRealtime() + 10000L
        while (SystemClock.elapsedRealtime() < deadline) {
            var success = false
            scene.onActivity { page ->
                val preview = page.findViewById<LinearLayout>(R.id.pics_preview)
                success = preview != null && preview.childCount == count && selected(page).size == count &&
                    preview.visibility == (if (count == 0) View.GONE else View.VISIBLE)
            }
            if (success) return
            SystemClock.sleep(30)
        }
        fail("图片预览未恢复到 $count 张")
    }
}
