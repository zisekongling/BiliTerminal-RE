package com.RobinNotBad.BiliClient.service.download

import android.app.Application
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.helper.sql.DownloadSqlHelper
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 走收藏夹实际调用的两条同步入口，不取流、不启动下载服务；每次入队都有自己的数据库连接。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class DownloadEnqueueConcurrencyTest {
    private inline fun <T> withDb(block: (android.database.sqlite.SQLiteDatabase) -> T): T {
        val helper = DownloadSqlHelper(BiliTerminal.context)
        try { return block(helper.writableDatabase) } finally { helper.close() }
    }

    @Before fun setup() {
        val app = RuntimeEnvironment.getApplication()
        BiliTerminal.context = app
        SharedPreferencesUtil.sharedPreferences = app.getSharedPreferences("enqueue-test", 0)
        SharedPreferencesUtil.sharedPreferences.edit()
            .putString(SettingsKeys.SAVE_PATH_VIDEO, File(app.filesDir, "media").absolutePath).commit()
        checkNotNull(FileUtil.resolveVideoDownloadDir(app)) // 预热可写路径，避免将磁盘探测计入并发
        withDb { } // 先建表，测入队而不是首次建库
    }

    private fun single(aid: Long, cid: Long, owner: Long? = null, automatic: Boolean = false) =
        DownloadEnqueueWork.enqueueSingleNow("投稿$aid", aid, cid, "", 32, "video", "",
            automatic = automatic, batchOwner = owner)

    private fun page(aid: Long, cid: Long) = DownloadEnqueueWork.enqueueMultiPageNow(
        aid, "投稿$aid", "", 32, listOf(MultiPageCacheEntry(cid, "分集$cid")), emptyList())!!

    private fun rows(aid: Long): List<String> = withDb { db ->
        db.rawQuery(
            "SELECT state FROM download WHERE aid=? ORDER BY id", arrayOf(aid.toString())).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
    }

    @Test fun concurrentSingleAndMultiPageAddExactlyOne() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            repeat(8) { round ->
                val aid = 1000L + round
                val ready = CyclicBarrier(4)
                val results = (0..3).map { idx -> pool.submit<Boolean> {
                    ready.await(15, TimeUnit.SECONDS)
                    if (idx % 2 == 0) single(aid, 1) == DownloadEnqueueWork.SingleResult.ADDED
                    else page(aid, 1).added == 1
                } }
                assertEquals(1, results.count { it.get(30, TimeUnit.SECONDS) })
                assertEquals(listOf("none"), rows(aid))
                assertEquals(1, page(aid, 2).added)
                assertEquals(1, page(aid, 2).skipped)
            }
        } finally { pool.shutdownNow() }
    }

    @Test fun manualRetryReplacesOnlyOrdinaryFailedRows() {
        fun seed(aid: Long, state: String, parts: Int = 0, owner: Long? = null) =
            withDb { db ->
                db.execSQL("INSERT INTO download(aid,cid,state,part_count,batch_owner) VALUES(?,1,?,?,?)",
                    arrayOf(aid, state, parts, owner))
            }
        seed(20, "error")
        assertEquals(DownloadEnqueueWork.SingleResult.SKIPPED, single(20, 1, automatic = true))
        assertEquals(DownloadEnqueueWork.SingleResult.SKIPPED, single(20, 1, owner = 70))
        assertEquals(DownloadEnqueueWork.SingleResult.ADDED, single(20, 1))
        assertEquals(listOf("none"), rows(20))
        seed(21, "error"); seed(21, "paused")
        seed(22, "error", parts = 2); seed(23, "error", owner = 70)
        for (aid in 21L..23L) assertEquals(1, page(aid, 1).skipped)
        assertEquals(listOf("error", "paused"), rows(21))
        assertEquals(listOf("error"), rows(22))
        assertEquals(listOf("error"), rows(23))
    }
}
