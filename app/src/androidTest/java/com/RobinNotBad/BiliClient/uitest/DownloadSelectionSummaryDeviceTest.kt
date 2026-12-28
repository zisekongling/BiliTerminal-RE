package com.RobinNotBad.BiliClient.uitest

import android.content.ContentValues
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.local.DownloadListActivity
import com.RobinNotBad.BiliClient.helper.sql.DownloadSqlHelper
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** 反馈 #885：离线下载任务的实际页面；只在明确指定的空测试设备上伪造进度状态。 */
class DownloadSelectionSummaryDeviceTest {
    private fun bounds(view: View): Rect {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
    }

    private fun waitFor(scenario: ActivityScenario<DownloadListActivity>, condition: (DownloadListActivity) -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000L
        while (SystemClock.uptimeMillis() < end) {
            var reached = false
            scenario.onActivity { reached = condition(it) }
            if (reached) return
            SystemClock.sleep(60)
        }
        fail("下载列表或操作栏未到达测试状态")
    }

    @Test fun activeDownloadSummaryDoesNotOverlapMultiSelection() {
        assertEquals("仅限隔离的测试设备", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(SettingsKeys.UI_ROUND, SettingsKeys.UI_ROUND_LIST_EFFECT)
        val old = prefs.all.filterKeys { it in keys }
        assertFalse("不得在实际下载时运行", DownloadService.started)
        val db = DownloadSqlHelper(context)
        var id = -1L
        try {
            db.readableDatabase.rawQuery("select count(*) from download", null).use {
                assertTrue(it.moveToFirst())
                assertEquals("测试队列必须为空", 0, it.getInt(0))
            }
            id = db.writableDatabase.insertOrThrow("download", null, ContentValues().apply {
                put("type", "video")
                put("state", "downloading")
                put("aid", 1L)
                put("cid", 1L)
                put("qn", 16)
                put("title", "离线下载夹具")
                put("child", "")
                put("cover", "")
            })
            for (round in listOf(true, false)) {
                assertTrue(prefs.edit().putBoolean(SettingsKeys.UI_ROUND, round)
                    .putBoolean(SettingsKeys.UI_ROUND_LIST_EFFECT, round).commit())
                // 只更新静态进度快照，不启动服务或网络请求。
                DownloadService.setDownloadProgress(id, .2f, "下载中", 2000L, 10000L)
                DownloadService.started = true
                ActivityScenario.launch(DownloadListActivity::class.java).use { scenario ->
                    waitFor(scenario) { a ->
                        a.findViewById<RecyclerView>(R.id.recyclerView).childCount > 0 &&
                            a.findViewById<View>(R.id.download_bottom_bar).isShown &&
                            a.findViewById<TextView>(R.id.text_total_percent).text.toString().contains("20")
                    }
                    scenario.onActivity { a ->
                        assertTrue(a.findViewById<RecyclerView>(R.id.recyclerView).getChildAt(0).performLongClick())
                    }
                    waitFor(scenario) { a ->
                        val bar = a.findViewById<View>(R.id.manageBar)
                        bar.isShown && !bar.isLayoutRequested && bar.height > 0 &&
                            !a.findViewById<View>(R.id.download_bottom_bar).isLayoutRequested
                    }
                    scenario.onActivity { a ->
                        val bar = a.findViewById<View>(R.id.manageBar)
                        val summary = a.findViewById<View>(R.id.download_bottom_bar)
                        if (summary.isShown) {
                            assertTrue("操作栏不可与总进度重叠：${bounds(bar)} / ${bounds(summary)}",
                                bounds(bar).bottom <= bounds(summary).top)
                        } else {
                            assertTrue("仅极小圆屏才允许多选时隐藏进度", round)
                            assertTrue("浮层隐藏必须释放操作栏底距",
                                (bar.layoutParams as LinearLayout.LayoutParams).bottomMargin == 0)
                        }
                        for (actionId in listOf(R.id.manageToggle, R.id.manageSelectAll, R.id.manageDelete)) {
                            val action = a.findViewById<TextView>(actionId)
                            assertTrue("操作需可点击", action.isShown && action.width > 0 && action.isClickable)
                        }
                    }
                    // 即使极小屏暂时隐藏浮层，进度仍在后台随原状态更新。
                    DownloadService.setDownloadProgress(id, .4f, "下载中", 4000L, 10000L)
                    waitFor(scenario) { a ->
                        a.findViewById<TextView>(R.id.text_total_percent).text.toString().contains("40")
                    }
                    scenario.onActivity { a ->
                        assertTrue(a.findViewById<TextView>(R.id.manageToggle).performClick())
                    }
                    waitFor(scenario) { a -> a.findViewById<View>(R.id.manageBar).visibility == View.GONE &&
                        a.findViewById<View>(R.id.download_bottom_bar).isShown &&
                        a.findViewById<TextView>(R.id.text_total_percent).text.toString().contains("40") }
                    scenario.onActivity { a ->
                        assertTrue(a.findViewById<RecyclerView>(R.id.recyclerView).getChildAt(0).performLongClick())
                    }
                    DownloadService.started = false
                    waitFor(scenario) { a -> a.findViewById<View>(R.id.download_bottom_bar).visibility == View.GONE &&
                        a.findViewById<View>(R.id.manageBar).isShown }
                    scenario.onActivity { a ->
                        val bar = a.findViewById<View>(R.id.manageBar)
                        assertEquals("下载结束须释放为进度条预留的空间", 0,
                            (bar.layoutParams as LinearLayout.LayoutParams).bottomMargin)
                        assertTrue(a.findViewById<TextView>(R.id.manageToggle).performClick())
                    }
                }
            }
        } finally {
            DownloadService.started = false
            if (id > 0L) {
                DownloadService.removeDownloadProgress(id)
                db.writableDatabase.delete("download", "id=?", arrayOf(id.toString()))
            }
            db.close()
            val restore = prefs.edit()
            for (key in keys) {
                val value = old[key]
                if (value is Boolean) restore.putBoolean(key, value) else restore.remove(key)
            }
            assertTrue(restore.commit())
        }
    }
}
