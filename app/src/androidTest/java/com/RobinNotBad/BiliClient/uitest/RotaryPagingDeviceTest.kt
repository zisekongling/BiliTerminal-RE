package com.RobinNotBad.BiliClient.uitest

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import com.RobinNotBad.BiliClient.activity.settings.UIPreviewActivity
import com.RobinNotBad.BiliClient.ui.widget.RotaryRecyclerView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RotaryPagingDeviceTest {
    @get:Rule val crown = CrownEntryRule()

    @Test fun onlyVisibleShortListPagesOnce() {
        ActivityScenario.launch(UIPreviewActivity::class.java).use { scene ->
            lateinit var root: FrameLayout
            lateinit var list: RotaryRecyclerView
            var requests = 0
            scene.onActivity { activity ->
                root = FrameLayout(activity)
                list = RotaryRecyclerView(activity).apply {
                    layoutManager = LinearLayoutManager(activity)
                    adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                        override fun getItemCount() = 1
                        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
                            object : RecyclerView.ViewHolder(View(parent.context).apply {
                                layoutParams = RecyclerView.LayoutParams(32, 32)
                            }) {}
                        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
                    }
                    canLoadNext = { requests == 0 }
                    onRotaryEnd = { requests++ }
                }
                root.addView(list)
                activity.setContentView(root)
            }
            var ready = false
            val end = SystemClock.uptimeMillis() + 5000
            while (!ready && SystemClock.uptimeMillis() < end) {
                scene.onActivity { ready = list.hasWindowFocus() && list.childCount == 1 && !list.hasPendingAdapterUpdates() }
                if (!ready) SystemClock.sleep(40)
            }
            assertTrue("短列表未完成布局", ready)
            scene.onActivity {
                root.alpha = 0f
                crown.turn(it, -1f)
                root.alpha = 1f
                crown.turn(it, 1f)
                assertEquals(0, requests)
                crown.turn(it, -1f)
                crown.turn(it, -1f)
                assertEquals(1, requests)
            }
        }
    }
    @Test fun optionalInputUsesSamePagingGate() {
        ActivityScenario.launch(UIPreviewActivity::class.java).use { scene ->
            lateinit var list: RotaryRecyclerView
            var requests = 0
            scene.onActivity { activity ->
                val root = FrameLayout(activity)
                list = RotaryRecyclerView(activity).apply {
                    layoutManager = LinearLayoutManager(activity)
                    adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                        override fun getItemCount() = 1
                        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
                            object : RecyclerView.ViewHolder(View(parent.context).apply {
                                layoutParams = RecyclerView.LayoutParams(32, 32)
                            }) {}
                        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
                    }
                    canLoadNext = { requests == 0 }
                    onRotaryEnd = { requests++ }
                }
                root.addView(list)
                activity.setContentView(root)
            }
            var ready = false
            val end = SystemClock.uptimeMillis() + 5000
            while (!ready && SystemClock.uptimeMillis() < end) {
                scene.onActivity { ready = list.hasWindowFocus() && list.childCount == 1 && !list.hasPendingAdapterUpdates() }
                if (!ready) SystemClock.sleep(40)
            }
            assertTrue("短列表未完成布局", ready)
            scene.onActivity {
                // 方法名是宿主与独立输入策略的稳定约定，旧宿主可安全不实现。
                val can = list.javaClass.getMethod("canRequestRotaryPage")
                val request = list.javaClass.getMethod("requestRotaryPage", Int::class.javaPrimitiveType)
                assertEquals(true, can.invoke(list))
                assertEquals(false, request.invoke(list, -10))
                assertEquals(false, request.invoke(list, 0))
                assertEquals(0, requests)
                list.visibility = View.INVISIBLE
                assertEquals(false, request.invoke(list, 10))
                list.visibility = View.VISIBLE
                assertEquals(true, request.invoke(list, 10))
                assertEquals(1, requests)
                assertEquals(false, can.invoke(list))
                assertEquals(false, request.invoke(list, 10))
                assertEquals(1, requests)
            }
        }
    }
}
