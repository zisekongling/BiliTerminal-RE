package com.RobinNotBad.BiliClient.uitest

import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.helper.sql.DownloadSqlHelper
import com.RobinNotBad.BiliClient.model.DownloadSection
import com.RobinNotBad.BiliClient.service.download.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SerialPageQueueDeviceTest {
    @Test fun cancelAfterDeferralsKeepsFinishedAndUntouchedPages() {
        val db = SQLiteDatabase.create(null)
        val helper = DownloadSqlHelper(InstrumentationRegistry.getInstrumentation().targetContext)
        fun current() = db.rawQuery("SELECT * FROM download", null).use {
            assertTrue(it.moveToFirst())
            DownloadSection(it)
        }
        try {
            helper.onCreate(db)
            SerialPageQueue.enqueueIn(db, 77, "测试", "", 32, (1L..5L).map { MultiPageCacheEntry(it, "P$it") })
            db.execSQL("UPDATE download SET state='downloading'")
            val id = current().id
            SerialPageQueue.deferIn(db, current())
            SerialPageQueue.advanceIn(db, current(), 11, 12)
            SerialPageQueue.deferIn(db, current())
            assertEquals(4L, current().cid)
            val abandoned = mutableListOf<Long>()
            val pages = SerialPageQueue.cancelIn(db, id) { abandoned.add(it) }!!
            assertEquals(listOf(id), abandoned)
            assertEquals(77L, pages.aid)
            assertEquals(mapOf(1L to "P1", 3L to "P3", 4L to "P4"), pages.children.associate { it.cid to it.pageName })
            assertNull(SerialPageQueue.cancelIn(db, id) { fail() })
            db.rawQuery("SELECT count(*) FROM download_pages", null).use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
        } finally { helper.close(); db.close() }
    }

    @Test fun deferredPagesRetainOrderAndRetryOnlyMissing() {
        val db = SQLiteDatabase.create(null)
        val helper = DownloadSqlHelper(InstrumentationRegistry.getInstrumentation().targetContext)
        fun row() = db.rawQuery("SELECT * FROM download", null).use {
            assertEquals(1, it.count)
            check(it.moveToFirst())
            DownloadSection(it)
        }
        val pages = (1L..3L).map { MultiPageCacheEntry(it, "P$it") }
        try {
            helper.onCreate(db)
            SerialPageQueue.enqueueIn(db, 77, "测试", "", 32, pages)
            db.execSQL("UPDATE download SET state='downloading',segments='old'")
            val first = row()
            SerialPageQueue.deferIn(db, first)
            assertEquals(2L, row().cid)
            assertEquals(0, row().partIndex)
            assertEquals(SerialPageQueue.Enqueued.EXISTING,
                SerialPageQueue.enqueueIn(db, 77, "改名", "", 32, pages))
            assertEquals("", row().segmentsJson)
            assertEquals(SerialPageRunner.Next.Stopped, SerialPageQueue.deferIn(db, first))
            SerialPageQueue.advanceIn(db, row(), 11, 12)
            assertEquals(3L, row().cid)
            SerialPageQueue.deferIn(db, row())
            assertEquals(1L, row().cid)
            assertEquals(1, row().partIndex)
            db.execSQL("UPDATE download SET state='paused'")
            assertEquals(SerialPageRunner.Next.Stopped, SerialPageQueue.deferIn(db, row()))
            assertEquals(SerialPageQueue.Enqueued.EXISTING, SerialPageQueue.enqueueIn(db, 77, "测试", "", 32, pages))
            db.execSQL("UPDATE download SET state='error'")
            assertEquals(SerialPageQueue.Enqueued.ADDED,
                SerialPageQueue.enqueueIn(db, 77, "测试", "", 32, pages.filter { it.cid != 2L }))
            assertEquals(2, row().partCount)
            assertEquals("none", row().state)
            db.execSQL("UPDATE download SET state='downloading'")
            SerialPageQueue.advanceIn(db, row(), 11, 12)
            assertEquals(3L, row().cid)
            SerialPageQueue.deferIn(db, row())
            assertEquals(3L, row().cid)
            assertEquals(SerialPageRunner.Next.Done, SerialPageQueue.advanceIn(db, row(), 22, 23))
        } finally { helper.close(); db.close() }
    }

    @Test fun upgradeKeepsExistingPausedTaskAndDoesNotAdoptItsFiles() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = SQLiteDatabase.create(null)
        val helper = DownloadSqlHelper(ctx)
        try {
            db.execSQL("CREATE TABLE download (id INTEGER PRIMARY KEY, type TEXT,state TEXT,aid INTEGER,cid INTEGER," +
                "qn INTEGER,title TEXT,child TEXT,cover TEXT,segments TEXT)")
            db.execSQL("INSERT INTO download VALUES(9,'video_multi','paused',88,5,32,'album','P1','','saved')")
            helper.onUpgrade(db, 6, 7)
            val row = db.rawQuery("SELECT * FROM download", null).use { it.moveToFirst(); DownloadSection(it) }
            assertEquals("paused", row.state)
            assertEquals("saved", row.segmentsJson)
            assertEquals(0, row.partCount)
            assertEquals(0.25f, row.planProgress(0.25f), 0f)
            assertEquals(SerialPageQueue.Enqueued.LEGACY_QUEUE, SerialPageQueue.enqueueIn(db,
                88, "album", "", 32, listOf(MultiPageCacheEntry(5, "P1"))))
        } finally { helper.close(); db.close() }
    }

    /** 真实 SQLite 临时库：不碰用户下载队列、不联网。 */
    @Test fun durableCursorCancellationAndSingleRow() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("page-plan-", ".db", ctx.cacheDir)
        var db = SQLiteDatabase.openOrCreateDatabase(file, null)
        fun row() = db.rawQuery("select * from download", null).use { c ->
            assertEquals(1, c.count); check(c.moveToFirst()); DownloadSection(c)
        }
        fun count(table: String) = db.rawQuery("select count(*) from $table", null).use {
            it.moveToFirst(); it.getInt(0)
        }
        val plan = (1..360).map { MultiPageCacheEntry(it.toLong(), "P$it") }
        val helper = DownloadSqlHelper(ctx)
        try {
            helper.onCreate(db)
            assertEquals(SerialPageQueue.Enqueued.ADDED, SerialPageQueue.enqueueIn(db, 777, "测试", "", 32, plan))
            assertEquals(SerialPageQueue.Enqueued.EXISTING, SerialPageQueue.enqueueIn(db, 777, "测试", "", 32, plan))
            assertEquals(360, count("download_pages"))
            val first = row()
            db.execSQL("update download set state='paused', segments='prior', fail_reason='old'")
            assertEquals(SerialPageRunner.Next.Stopped, SerialPageQueue.advanceIn(db, first, 456, 999))
            assertEquals(0, row().partIndex)
            assertEquals("paused", row().state)
            assertEquals(1, db.rawQuery("select count(*) from download_pages where final_bytes=456 and final_time=999",
                null).use { it.moveToFirst(); it.getInt(0) })
            db.execSQL("update download set state='downloading'")
            val next = (SerialPageQueue.advanceIn(db, first, 456, 999) as SerialPageRunner.Next.Page).value
            assertEquals("downloading", next.state)
            assertEquals(first.id, next.id)
            assertEquals(1, next.partIndex)
            assertEquals(2L, next.cid)
            assertEquals("", next.segmentsJson)
            db.close()
            db = SQLiteDatabase.openOrCreateDatabase(file, null)
            val resumed = row()
            assertEquals(next.id, resumed.id)
            assertEquals("P2", resumed.child)
            assertEquals(360, resumed.partCount)
            assertEquals(1.5f / 360, resumed.planProgress(0.5f), 0.00001f)
            db.execSQL("delete from download where id=?", arrayOf(next.id))
            assertEquals(0, count("download_pages"))
            assertEquals(SerialPageRunner.Next.Stopped, SerialPageQueue.advanceIn(db, resumed, 123, 789))
            val one = listOf(MultiPageCacheEntry(3001, "P1"))
            assertEquals(SerialPageQueue.Enqueued.ADDED, SerialPageQueue.enqueueIn(db, 777, "测试", "", 32, one))
            db.execSQL("update download set state='paused'")
            assertEquals(SerialPageRunner.Next.Stopped, SerialPageQueue.advanceIn(db, row(), 123, 789))
            assertEquals(1, count("download"))
            db.execSQL("update download set state='downloading'")
            assertEquals(SerialPageRunner.Next.Done, SerialPageQueue.advanceIn(db, row(), 123, 789))
            assertEquals(0, count("download"))
            assertEquals(0, count("download_pages"))
        } finally {
            helper.close(); db.close(); SQLiteDatabase.deleteDatabase(file)
        }
    }
}
