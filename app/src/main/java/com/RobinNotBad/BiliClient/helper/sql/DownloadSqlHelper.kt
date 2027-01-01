package com.RobinNotBad.BiliClient.helper.sql

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import java.util.Locale

class DownloadSqlHelper(context: Context?) : SQLiteOpenHelper(context, "download.db", null, 9) {
    companion object {
        private const val BASE_COLUMNS = "id INTEGER PRIMARY KEY AUTOINCREMENT,type TEXT,state TEXT," +
                "aid BIGINT,cid BIGINT,qn INTEGER,title TEXT,child TEXT,cover TEXT"
        // v4–6 曾按组吞掉 ALTER 失败，版本号不能证明这些列都已存在。
        private val legacyAdditions = listOf("download_type TEXT DEFAULT 'video'", "audio_url TEXT",
            "segments TEXT", "fail_reason TEXT", "epid BIGINT DEFAULT 0", "season_id BIGINT DEFAULT 0",
            "season_type INTEGER DEFAULT 0")
        private const val PART_INDEX = "part_index INTEGER NOT NULL DEFAULT 0"
        private const val PART_COUNT = "part_count INTEGER NOT NULL DEFAULT 0"
        // NULL 表示原有任务；0 表示游客确认的批量下载。
        private const val BATCH_OWNER = "batch_owner BIGINT DEFAULT NULL"
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE download($BASE_COLUMNS,${legacyAdditions.joinToString(",")}," +
                "$PART_INDEX,$PART_COUNT,$BATCH_OWNER)")
        createPagePlan(db)
    }

    private fun createPagePlan(db: SQLiteDatabase) {
        // 分段表只存计划；调度器仍然只能看到父任务当前的一段。
        db.execSQL("CREATE TABLE download_pages (task_id INTEGER NOT NULL, position INTEGER NOT NULL, " +
                "cid INTEGER NOT NULL, child TEXT NOT NULL, final_bytes INTEGER DEFAULT 0, final_time INTEGER DEFAULT 0, PRIMARY KEY(task_id,position))")
        db.execSQL("CREATE TRIGGER download_pages_cleanup AFTER DELETE ON download BEGIN " +
                "DELETE FROM download_pages WHERE task_id=OLD.id; END")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion >= newVersion) return
        // SQLiteOpenHelper 将本方法及 user_version 更新包在同一个事务里。遇错直接上抛，
        // 不把锁、空间不足、损坏误认成「已经有列」，也不删表、不覆盖已有值。
        val existing = db.rawQuery("PRAGMA table_info(download)", null).use { rows ->
            val name = rows.getColumnIndexOrThrow("name")
            buildSet { while (rows.moveToNext()) add(rows.getString(name).lowercase(Locale.ROOT)) }
        }
        val required = BASE_COLUMNS.split(',').toMutableList()
        if (oldVersion >= 7) required.addAll(listOf(PART_INDEX, PART_COUNT))
        if (oldVersion >= 8) required.add(BATCH_OWNER)
        for (definition in required) {
            val name = definition.substringBefore(' ')
            if (name !in existing) throw SQLiteException("download 表缺少必要字段：$name")
        }
        for (definition in legacyAdditions) {
            if (definition.substringBefore(' ') !in existing)
                db.execSQL("ALTER TABLE download ADD COLUMN $definition")
        }
        // v7/v8 的原迁移不吞异常；保留其原子性，不重建已存在的分段计划或覆盖账号归属。
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE download ADD COLUMN $PART_INDEX")
            db.execSQL("ALTER TABLE download ADD COLUMN $PART_COUNT")
            createPagePlan(db)
        }
        if (oldVersion < 8) db.execSQL("ALTER TABLE download ADD COLUMN $BATCH_OWNER")
    }
}
