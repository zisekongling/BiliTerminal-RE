package com.RobinNotBad.BiliClient.uitest

import android.os.SystemClock
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.StorageActivity
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StorageMath
import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 通过真实存储页读最终字符串；只往测试独占的应用内目录写稀疏文件，不触碰原缓存。 */
class StorageUsageJourneyTest {
    @Test fun audioBookSurvivesRecreationAndManualRefreshCountsNewBytes() {
        val inst = InstrumentationRegistry.getInstrumentation()
        assertEquals("yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val ctx = inst.targetContext
        val root = File(ctx.filesDir, "storage-776-${System.nanoTime()}")
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val key = SettingsKeys.SAVE_PATH_VIDEO
        val previous = prefs.getString(key, null)
        val bytesPerPage = 15_142_792L
        try {
            for (i in 1..75) {
                val page = File(root, "有声书/$i")
                assertTrue(page.mkdirs())
                RandomAccessFile(File(page, "audio.m4a"), "rw").use { it.setLength(bytesPerPage) }
                repeat(10) { assertTrue(File(page, "meta$it").createNewFile()) }
            }
            assertTrue(prefs.edit().putString(key, root.absolutePath).commit())
            ActivityScenario.launch(StorageActivity::class.java).use { scenario ->
                fun awaitTotal(entries: Int, bytes: Long) {
                    val expected = ctx.getString(R.string.storage_row_video,
                        ctx.getString(R.string.storage_video_usage, entries, StorageMath.formatBytes(bytes)))
                    val until = SystemClock.elapsedRealtime() + 60_000
                    var actual = ""
                    do {
                        scenario.onActivity {
                            actual = it.findViewById<TextView>(R.id.row_video)?.text.toString()
                        }
                        if (actual == expected) return
                        SystemClock.sleep(100)
                    } while (SystemClock.elapsedRealtime() < until)
                    assertEquals(expected, actual)
                }
                scenario.recreate()
                awaitTotal(1, 75 * bytesPerPage)
                val extra = File(root, "新下载")
                assertTrue(extra.mkdir())
                File(extra, "audio.m4a").writeBytes(ByteArray(256))
                scenario.onActivity { it.findViewById<android.view.View>(R.id.btn_refresh).performClick() }
                awaitTotal(2, 75 * bytesPerPage + 256)
            }
        } finally {
            val edit = prefs.edit()
            if (previous == null) edit.remove(key) else edit.putString(key, previous)
            edit.commit()
            root.deleteRecursively()
        }
    }
}
