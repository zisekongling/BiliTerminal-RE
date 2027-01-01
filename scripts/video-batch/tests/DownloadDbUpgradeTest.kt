package com.RobinNotBad.BiliClient.service.download

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.helper.sql.DownloadSqlHelper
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

/** 每个库都是本测试合成的独立文件；走 SQLiteOpenHelper 的真实建库/升级事务，不接触设备数据。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [19, 28, 29], application = Application::class, manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class DownloadDbUpgradeTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val base = "id INTEGER PRIMARY KEY AUTOINCREMENT,type TEXT,state TEXT,aid BIGINT,cid BIGINT," +
        "qn INTEGER,title TEXT,child TEXT,cover TEXT"
    private val additions = listOf("download_type TEXT DEFAULT 'video'", "audio_url TEXT", "segments TEXT",
        "fail_reason TEXT", "epid BIGINT DEFAULT 0", "season_id BIGINT DEFAULT 0", "season_type INTEGER DEFAULT 0")

    @Before fun setup() {
        BiliTerminal.context = app
        SharedPreferencesUtil.sharedPreferences = app.getSharedPreferences("db-upgrade-test", 0)
        SharedPreferencesUtil.sharedPreferences.edit()
            .putString(SettingsKeys.SAVE_PATH_VIDEO, File(app.filesDir, "media").absolutePath).commit()
    }

    private fun <T> raw(block: (SQLiteDatabase) -> T): T =
        app.openOrCreateDatabase("download.db", 0, null).use(block)

    private fun <T> upgraded(block: (SQLiteDatabase) -> T): T {
        val helper = DownloadSqlHelper(app)
        try { return block(helper.writableDatabase) } finally { helper.close() }
    }

    private fun scalar(db: SQLiteDatabase, sql: String): String? =
        db.rawQuery(sql, null).use { assertTrue(it.moveToFirst()); if (it.isNull(0)) null else it.getString(0) }

    private fun columns(db: SQLiteDatabase): Set<String> = db.rawQuery("PRAGMA table_info(download)", null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
    }

    private fun seed(version: Int, mask: Int) {
        app.deleteDatabase("download.db")
        raw { db ->
            db.execSQL("CREATE TABLE download($base)")
            additions.forEachIndexed { i, column ->
                if (mask and (1 shl i) != 0) db.execSQL("ALTER TABLE download ADD COLUMN $column")
            }
            db.execSQL("INSERT INTO download(id,type,state,aid,cid,qn,title,child,cover) " +
                "VALUES(41,'video_single','paused',100,101,32,'旧任务','','')")
            // 所有已存在的扩展字段设置非默认值，断言修复不会把旧元数据重建成默认值。
            additions.forEachIndexed { i, column ->
                if (mask and (1 shl i) != 0) db.execSQL("UPDATE download SET ${column.substringBefore(' ')}=${i + 11}")
            }
            if (version >= 7) {
                db.execSQL("ALTER TABLE download ADD COLUMN part_index INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download ADD COLUMN part_count INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE download_pages(task_id INTEGER NOT NULL, position INTEGER NOT NULL," +
                    "cid INTEGER NOT NULL, child TEXT NOT NULL, final_bytes INTEGER DEFAULT 0," +
                    "final_time INTEGER DEFAULT 0, PRIMARY KEY(task_id,position))")
                db.execSQL("CREATE TRIGGER download_pages_cleanup AFTER DELETE ON download BEGIN " +
                    "DELETE FROM download_pages WHERE task_id=OLD.id; END")
                db.execSQL("INSERT INTO download_pages VALUES(41,0,101,'第一段',8192,123)")
                db.execSQL("UPDATE download SET part_index=1,part_count=2")
            }
            if (version >= 8) {
                db.execSQL("ALTER TABLE download ADD COLUMN batch_owner BIGINT DEFAULT NULL")
                db.execSQL("UPDATE download SET batch_owner=12345")
            }
            db.version = version
        }
    }

    private fun enqueue(aid: Long, cid: Long) = DownloadEnqueueWork.enqueueSingleNow(
        "投稿$aid", aid, cid, "", 32, "video", "")

    @Test fun partialV3AndAlreadyStampedV8KeepEveryExistingValue() {
        for (version in listOf(3, 8)) for (mask in 0..127) {
            seed(version, mask)
            upgraded { db ->
                assertEquals(9, db.version)
                assertEquals("41|paused|100|101|32|旧任务", scalar(db,
                    "SELECT id||'|'||state||'|'||aid||'|'||cid||'|'||qn||'|'||title FROM download"))
                val defaults = listOf("video", null, null, null, "0", "0", "0")
                additions.forEachIndexed { i, column ->
                    assertEquals("v$version mask=$mask col=$column",
                        if (mask and (1 shl i) != 0) (i + 11).toString() else defaults[i],
                        scalar(db, "SELECT ${column.substringBefore(' ')} FROM download WHERE id=41"))
                }
                if (version == 8) {
                    assertEquals("1|2|12345", scalar(db,
                        "SELECT part_index||'|'||part_count||'|'||batch_owner FROM download"))
                    assertEquals("8192|123", scalar(db,
                        "SELECT final_bytes||'|'||final_time FROM download_pages WHERE task_id=41"))
                }
            }
            assertEquals("v$version mask=$mask", DownloadEnqueueWork.SingleResult.ADDED, enqueue(200, 201))
        }
    }

    @Test fun ordinaryEnqueueReopensRepairedDbSkipsExistingAndAddsOnlyOnce() {
        for (version in listOf(3, 4, 5, 6, 7, 8)) {
            seed(version, 0b0010101) // 首列存在，恰好缺少原本会被跳过的 audio_url 等尾列。
            assertEquals(DownloadEnqueueWork.SingleResult.SKIPPED, enqueue(100, 101))
            assertEquals(DownloadEnqueueWork.SingleResult.ADDED, enqueue(200, 201))
            assertEquals(DownloadEnqueueWork.SingleResult.SKIPPED, enqueue(200, 201))
            upgraded { db ->
                assertEquals("2", scalar(db, "SELECT count(*) FROM download"))
                assertEquals("41", scalar(db, "SELECT id FROM download WHERE state='paused'"))
                assertEquals("video|none", scalar(db, "SELECT download_type||'|'||state FROM download WHERE aid=200"))
                if (version >= 7) {
                    db.execSQL("DELETE FROM download WHERE id=41")
                    assertEquals("0", scalar(db, "SELECT count(*) FROM download_pages"))
                }
            }
        }
    }

    @Test fun ddlFailureRollsBackColumnsAndVersionAndNextOpenCanRetry() {
        seed(3, 1)
        val before = raw { db ->
            db.execSQL("CREATE TABLE download_pages(unknown TEXT)")
            db.execSQL("INSERT INTO download_pages VALUES('不要覆盖')")
            columns(db)
        }
        assertThrows(SQLiteException::class.java) { upgraded { } }
        raw { db ->
            assertEquals(3, db.version)
            assertEquals(before, columns(db))
            assertEquals("旧任务", scalar(db, "SELECT title FROM download WHERE id=41"))
            assertEquals("不要覆盖", scalar(db, "SELECT unknown FROM download_pages"))
            // 仅测试夹具解除 DDL 冲突；生产路径绝不移走或删除用户数据。
            db.execSQL("ALTER TABLE download_pages RENAME TO fixture_collision")
        }
        assertEquals(DownloadEnqueueWork.SingleResult.ADDED, enqueue(300, 301))
        upgraded { db ->
            assertEquals(9, db.version)
            assertEquals("不要覆盖", scalar(db, "SELECT unknown FROM fixture_collision"))
        }
    }

    @Test fun baseSchemaDamageIsNotSilentlyReplacedOrStamped() {
        raw { db ->
            db.execSQL("CREATE TABLE download(id INTEGER PRIMARY KEY, title TEXT)")
            db.execSQL("INSERT INTO download VALUES(41,'旧标题')")
            db.version = 8
        }
        assertThrows(SQLiteException::class.java) { upgraded { } }
        raw { db ->
            assertEquals(8, db.version)
            assertEquals(setOf("id","title"), columns(db))
            assertEquals("旧标题", scalar(db, "SELECT title FROM download WHERE id=41"))
        }
    }

    @Test fun missingBatchOwnershipOnStampedV8IsNotGuessed() {
        seed(7, 0)
        raw { it.version = 8 }
        assertThrows(SQLiteException::class.java) { upgraded { } }
        raw { db ->
            assertEquals(8, db.version)
            assertFalse("batch_owner" in columns(db))
            assertEquals("8192", scalar(db, "SELECT final_bytes FROM download_pages WHERE task_id=41"))
        }
    }

    @Test fun freshAndRepeatedOpensMatchAnUpgradedSchema() {
        val fresh = upgraded { db -> assertEquals(9, db.version); columns(db) }
        seed(3, 0)
        assertEquals(fresh, upgraded(::columns))
        val cookie = upgraded { db -> scalar(db, "PRAGMA schema_version") }
        assertEquals(cookie, upgraded { db -> scalar(db, "PRAGMA schema_version") })
    }
}
