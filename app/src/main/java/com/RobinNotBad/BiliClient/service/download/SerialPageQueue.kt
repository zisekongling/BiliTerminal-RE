package com.RobinNotBad.BiliClient.service.download

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.helper.sql.DownloadSqlHelper
import com.RobinNotBad.BiliClient.model.DownloadSection
import com.RobinNotBad.BiliClient.util.GlideUtil
import java.io.File
import java.io.IOException

/** 按需使用的顺序分段队列：同一持久任务 ID 只执行一个当前分段。 */
internal object SerialPageQueue {
    enum class Enqueued { ADDED, EXISTING, LEGACY_QUEUE }
    private inline fun <T> transaction(action: (SQLiteDatabase) -> T): T {
        val helper = DownloadSqlHelper(BiliTerminal.context)
        try {
            val db = helper.writableDatabase
            db.beginTransaction()
            try { return action(db).also { db.setTransactionSuccessful() } }
            finally { db.endTransaction() }
        } finally { helper.close() }
    }

    /** 重新识别媒体失败时仍可沿用原计划，避免回落成同稿件的独立下载。 */
    enum class Existing { ABSENT, PRESENT, RESUMED }

    fun resumeExisting(aid: Long): Existing = transaction { db ->
        val id = db.rawQuery("SELECT id,state FROM download WHERE aid=? AND part_count>0 LIMIT 1",
            arrayOf(aid.toString())).use {
            if (!it.moveToFirst()) return@transaction Existing.ABSENT
            if (it.getString(1) != "error") return@transaction Existing.PRESENT
            it.getLong(0)
        }
        db.update("download", ContentValues().apply { put("state", "none"); putNull("fail_reason") },
            "id=? AND state='error'", arrayOf(id.toString()))
        Existing.RESUMED
    }

    fun hasActivePlan(aid: Long): Boolean = transaction { db ->
        db.rawQuery("SELECT 1 FROM download WHERE aid=? AND part_count>0 AND state!='error' LIMIT 1",
            arrayOf(aid.toString())).use { it.moveToFirst() }
    }

    fun enqueue(aid: Long, title: String, cover: String, qn: Int, pages: List<MultiPageCacheEntry>): Enqueued =
        transaction { db -> enqueueIn(db, aid, title, GlideUtil.url(cover), qn, pages) }

    internal fun enqueueIn(db: SQLiteDatabase, aid: Long, title: String, coverUrl: String, qn: Int,
                           pages: List<MultiPageCacheEntry>): Enqueued {
        require(aid > 0 && pages.isNotEmpty() && pages.size <= 8192)
        fun safe(s: String) = s.isNotBlank() && s != "." && s != ".." &&
                !s.contains('/') && !s.contains('\\') && !s.contains('\u0000')
        require(safe(title) && pages.all { it.cid > 0 && safe(it.pageName) })
        val plan = pages.distinctBy { it.cid }
        require(plan.distinctBy { it.pageName }.size == plan.size)
        val cids = plan.mapTo(HashSet()) { it.cid }
        var failedId: Long? = null
        db.rawQuery("SELECT title,cid,part_count,state,id FROM download WHERE aid=?", arrayOf(aid.toString())).use { c ->
            while (c.moveToNext()) {
                if (c.getInt(2) > 0) {
                    if (title != c.getString(0) || c.getString(3) != "error") return Enqueued.EXISTING
                    failedId = c.getLong(4)
                    continue
                }
                if (title != c.getString(0)) continue
                if (c.getLong(1) in cids) return Enqueued.LEGACY_QUEUE
            }
        }
        // 调用方已按磁盘成品重算缺项。仅替换失败计划，暂停和运行中的计划原样保留。
        failedId?.let { db.delete("download", "id=? AND state='error'", arrayOf(it.toString())) }
        val id = db.insertOrThrow("download", null, ContentValues().apply {
            put("type", DownloadPathSpec.TASK_VIDEO_MULTI); put("state", "none")
            put("aid", aid); put("cid", plan.first().cid); put("qn", qn)
            put("title", title); put("child", plan.first().pageName); put("cover", coverUrl)
            put("download_type", "video"); put("audio_url", "")
            put("part_index", 0); put("part_count", plan.size)
        })
        val insert = db.compileStatement("INSERT INTO download_pages(task_id,position,cid,child) VALUES(?,?,?,?)")
        try {
            for ((i, page) in plan.withIndex()) {
                insert.bindLong(1,id); insert.bindLong(2,i.toLong())
                insert.bindLong(3,page.cid); insert.bindString(4,page.pageName)
                insert.executeInsert()
            }
        } finally { insert.close() }
        return Enqueued.ADDED
    }

    /** 只为当下这一段建目录；和撤销任务共用数据库写事务，不会在撤销之后复建目录。 */
    fun prepare(section: DownloadSection): Boolean = transaction { db ->
        if (!activeIn(db, section)) return@transaction false
        val dir = section.getPath()
        if (!dir.isDirectory) throw IOException("下载目录不可用")
        File(dir, DownloadPathSpec.FILE_DOWNLOADING).createNewFile()
        File(dir, DownloadPathSpec.FILE_QUALITY).writeText(section.qn.toString())
        DownloadRepository.saveVideoMeta(dir, section.child, section.aid, section.cid, section.qn, "video")
        true
    }

    /** 迟到的取流结果不得把已暂停或已删除的任务重新置为下载中。 */
    fun markActive(s: DownloadSection): Boolean = transaction { db ->
        db.update("download", ContentValues().apply { put("state", "downloading") },
            "id=? AND part_index=? AND cid=? AND state IN ('none','downloading')",
            arrayOf(s.id.toString(), s.partIndex.toString(), s.cid.toString())) == 1
    }

    /** 不覆盖稍早到达的暂停、删除；服务退出也不能把暂停项重新排队。 */
    fun endActive(id: Long, state: String): Boolean = transaction { db ->
        require(state == "error" || state == "none")
        db.update("download", ContentValues().apply { put("state", state) },
            "id=? AND part_count>0 AND state='downloading'", arrayOf(id.toString())) == 1
    }

    private fun activeIn(db: SQLiteDatabase, s: DownloadSection): Boolean =
        db.rawQuery("SELECT 1 FROM download WHERE id=? AND part_index=? AND cid=? AND state='downloading'",
            arrayOf(s.id.toString(), s.partIndex.toString(), s.cid.toString())).use { it.moveToFirst() }

    /** 目录中恰好有非空文件不等于本段成功，必须与下载器成功返回后记录的凭据一致。 */
    fun hasReceipt(s: DownloadSection): Boolean = transaction { db ->
        val dir = s.peekPath()
        val media = File(dir, DownloadPathSpec.FILE_VIDEO)
        if (!media.isFile || media.length() <= 0 || File(dir, DownloadPathSpec.FILE_DOWNLOADING).exists()) return@transaction false
        db.rawQuery("SELECT 1 FROM download_pages WHERE task_id=? AND position=? AND cid=? " +
            "AND final_bytes=? AND final_time=? AND final_bytes>0", arrayOf(s.id.toString(),
            s.partIndex.toString(), s.cid.toString(), media.length().toString(), media.lastModified().toString())
        ).use { it.moveToFirst() }
    }

    /** 触发器会级联删除清单，必须在同一事务内先取得取消时的实际队首和后移段。 */
    fun cancel(id: Long, abandonActive: (Long) -> Unit): Boolean {
        val pages = transaction { cancelIn(it, id, abandonActive) } ?: return true
        var clean = true
        for (child in pages.second) {
            val dir = com.RobinNotBad.BiliClient.util.FileUtil.getVideoDownloadPath(pages.first, child)
            if (!SerialPageCleanup.clean(dir)) clean = false
        }
        return clean
    }

    internal fun cancelIn(db: SQLiteDatabase, id: Long, abandonActive: (Long) -> Unit): Pair<String, List<String>>? {
        val args = arrayOf(id.toString())
        val task = db.rawQuery("SELECT * FROM download WHERE id=? AND part_count>0", args).use {
            if (!it.moveToFirst()) return null
            DownloadSection(it)
        }
        if (task.state == "downloading") abandonActive(id)
        // 初始位置为 0 到 partCount-1。后移写到最大位置之后，只有轮到它时才移回游标。
        val children = arrayListOf(task.child)
        db.rawQuery("SELECT child FROM download_pages WHERE task_id=? AND position>=?",
            arrayOf(id.toString(), task.partCount.toString())).use {
            while (it.moveToNext()) children.add(it.getString(0))
        }
        db.delete("download", "id=?", args)
        return task.title to children
    }

    /** 成品替换且传输器确认成功才记凭据；暂停期间可以记住成品，但不得推进游标、删除任务或发通知。 */
    fun advance(s: DownloadSection): SerialPageRunner.Next<DownloadSection> {
        return transaction { db ->
            val media = File(s.peekPath(), DownloadPathSpec.FILE_VIDEO)
            if (!media.isFile || media.length() <= 0) {
                if (!activeIn(db, s)) return@transaction SerialPageRunner.Next.Stopped
                throw IOException("分段成品不存在")
            }
            advanceIn(db, s, media.length(), media.lastModified())
        }
    }

    internal fun advanceIn(db: SQLiteDatabase, s: DownloadSection, bytes: Long, modified: Long): SerialPageRunner.Next<DownloadSection> {
        require(bytes > 0)
        val id = s.id.toString()
        val guard = "id=? AND part_index=? AND state='downloading'"
        val args = arrayOf(id, s.partIndex.toString())
        db.update("download_pages", ContentValues().apply {
            put("final_bytes", bytes); put("final_time", modified)
        }, "task_id=? AND position=? AND cid=?", arrayOf(id, s.partIndex.toString(), s.cid.toString()))
        if (!activeIn(db, s)) return SerialPageRunner.Next.Stopped
        if (s.partIndex + 1 == s.partCount) {
            return if (db.delete("download", guard, args) == 1) SerialPageRunner.Next.Done else SerialPageRunner.Next.Stopped
        }
        return selectIn(db, s, s.partIndex + 1)
    }

    fun defer(s: DownloadSection) = transaction { deferIn(it, s) }

    internal fun deferIn(db: SQLiteDatabase, s: DownloadSection): SerialPageRunner.Next<DownloadSection> {
        if (!activeIn(db, s)) return SerialPageRunner.Next.Stopped
        // position 允许有空档。只移动队首和候补，长队列连续断网也不用反复改写整份清单。
        db.execSQL("UPDATE download_pages SET position=(SELECT max(position)+1 FROM download_pages WHERE task_id=?) " +
            "WHERE task_id=? AND position=? AND cid=?", arrayOf<Any>(s.id, s.id, s.partIndex, s.cid))
        return selectIn(db, s, s.partIndex)
    }

    private fun selectIn(db: SQLiteDatabase, s: DownloadSection, next: Int): SerialPageRunner.Next<DownloadSection> {
        val id = s.id.toString()
        val guard = "id=? AND part_index=? AND cid=? AND state='downloading'"
        val args = arrayOf(id, s.partIndex.toString(), s.cid.toString())
        // 把最靠前的剩余段放回游标处，保持当前段的凭据、暂停恢复和旧计划兼容。
        db.execSQL("UPDATE download_pages SET position=? WHERE task_id=? AND position>? AND position=" +
            "(SELECT min(position) FROM download_pages WHERE task_id=? AND position>=?)",
            arrayOf<Any>(next, s.id, next, s.id, next))
        val row = db.rawQuery("SELECT cid,child FROM download_pages WHERE task_id=? AND position=?",
            arrayOf(id, next.toString())).use { c -> if (c.moveToFirst()) c.getLong(0) to c.getString(1) else null }
        if (row == null) {
            val exists = db.rawQuery("SELECT 1 FROM download WHERE id=?", arrayOf(id)).use { it.moveToFirst() }
            if (exists) throw IOException("下载分段清单不完整")
            return SerialPageRunner.Next.Stopped
        }
        val changed = db.update("download", ContentValues().apply {
            put("cid", row.first); put("child", row.second); put("part_index", next)
            putNull("segments"); putNull("fail_reason")
        }, guard, args)
        if (changed != 1) return SerialPageRunner.Next.Stopped
        return db.rawQuery("SELECT * FROM download WHERE id=?", arrayOf(id)).use { c ->
            check(c.moveToFirst())
            SerialPageRunner.Next.Page(DownloadSection(c))
        }
    }
}
