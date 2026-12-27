package com.RobinNotBad.BiliClient.service.download

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.helper.sql.DownloadSqlHelper
import com.RobinNotBad.BiliClient.model.DownloadSection
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.PageOrderStore
import java.io.File

/** 处理各种入口的入队与初始落盘；服务启动及生命周期仍由 DownloadService 负责。 */
internal object DownloadEnqueueWork {
    fun startDownload(title: String, aid: Long, cid: Long, cover: String, qn: Int, downloadType: String,
                      audioUrl: String, audioReference: String = audioUrl) {
        CenterThreadPool.run {
            try {
                val result = enqueueSingleNow(title, aid, cid, cover, qn, downloadType, audioUrl, audioReference)
                val message = when (result) {
                    SingleResult.ADDED -> if (downloadType == DownloadPathSpec.TYPE_AUDIO_ONLY)
                        R.string.text_download_added_audio else R.string.text_download_added
                    SingleResult.SKIPPED -> R.string.text_download_already_queued
                    else -> return@run
                }
                MsgUtil.showMsg(BiliTerminal.context!!.getString(message))
                if (result == SingleResult.ADDED) DownloadService.start(-1)
            } catch (e: Exception) {
                MsgUtil.err(e)
            }
        }
    }

    internal enum class SingleResult { ADDED, SKIPPED, HANDLED }

    /** 与点单稿共用同一条入队路径；批量调用者在最后统一汇总并启动下载服务。 */
    internal fun enqueueSingleNow(title: String, aid: Long, cid: Long, cover: String, qn: Int,
                                  downloadType: String, audioUrl: String, audioReference: String = audioUrl,
                                  automatic: Boolean = false, batchOwner: Long? = null): SingleResult? {
        var database: SQLiteDatabase? = null
        var cursor: Cursor? = null
        try {
            // 互动视频的普通下载入口也只带了第一个分镜。私有实现认出它后接管为整图缓存；
            // 普通视频、仅音频或没有私有实现时原样落回下面的单视频入队。
            val appContext = BiliTerminal.context ?: return null
            if (!automatic && batchOwner == null && OptionalFeatures.handleInteractiveDownload(
                    appContext, aid, cid, title, cover, qn, downloadType, audioUrl
                )) return SingleResult.HANDLED
            // 目录写不进去的下载注定失败：先解析根目录（必要时降级到应用专属目录并提示），
            // 连降级目录都不可写就直接放弃，不往数据库里塞一条永远下不完的任务。
            if (FileUtil.resolveVideoDownloadDir(BiliTerminal.context) == null) return null
            val helper = DownloadSqlHelper(BiliTerminal.context)
            database = helper.writableDatabase
            if (automatic || batchOwner != null) database.beginTransaction()
            if (batchOwner != null && FileUtil.getVideoDownloadPath(title, null).exists())
                return SingleResult.SKIPPED

            cursor = database.rawQuery("select * from download where aid=? and cid=?",
                arrayOf(aid.toString(), cid.toString()))
            if (cursor != null && cursor.count > 0) {
                // 失败过的任务不该再挡路（反馈 #136）：留着 state="error" 的旧行会让同一个视频
                // 永远弹「已在下载队列」，这里把失败行删掉、按新任务重新入队。
                val oldState = if (cursor.moveToFirst())
                    cursor.getString(cursor.getColumnIndexOrThrow("state")) else ""
                if (automatic || batchOwner != null || oldState != "error") {
                    return SingleResult.SKIPPED
                }
                database.execSQL("delete from download where aid=? and cid=?",
                    arrayOf<Any>(aid, cid))
            }
            cursor?.close()

            database.execSQL(
                "insert into download(type,state,aid,cid,qn,title,child,cover,download_type,audio_url) values(?,?,?,?,?,?,?,?,?,?)",
                arrayOf<Any>(DownloadPathSpec.TASK_VIDEO_SINGLE, "none", aid, cid, qn, title, "", GlideUtil.url(cover),
                    downloadType, audioReference))

            if (batchOwner != null) {
                database.execSQL("UPDATE download SET batch_owner=? WHERE id=last_insert_rowid()",
                    arrayOf<Any>(batchOwner))
            }
            val path_single = FileUtil.getVideoDownloadPath(title, null)
            path_single.mkdirs()

            val file_sign = File(path_single, DownloadPathSpec.FILE_DOWNLOADING)
            if (!file_sign.exists())
                file_sign.createNewFile()

            // 保存画质元数据
            val qualityFile = File(path_single, DownloadPathSpec.FILE_QUALITY)
            val qualityContent = if (DownloadPathSpec.TYPE_AUDIO_ONLY == downloadType) DownloadPathSpec.TYPE_AUDIO_ONLY else qn.toString()
            qualityFile.writeText(qualityContent)

            // 保存完整视频元数据到 .video_meta.json
            DownloadRepository.saveVideoMeta(path_single, title, aid, cid, qn, downloadType)

            if (batchOwner != null) database.setTransactionSuccessful()
            if (automatic) {
                val id = android.database.DatabaseUtils.longForQuery(database, "SELECT last_insert_rowid()", null)
                database.setTransactionSuccessful()
                database.endTransaction()
                if (!SmartCache.claim(id, aid)) {
                    database.execSQL("delete from download where id=?", arrayOf<Any>(id))
                    return null
                }
            }
            return SingleResult.ADDED
        } finally {
            cursor?.close()
            if ((automatic || batchOwner != null) && database?.inTransaction() == true) database.endTransaction()
            database?.close()
        }
    }

    fun startDownload(parent: String, child: String, aid: Long, cid: Long, cover: String, qn: Int,
                      downloadType: String, audioReference: String) {
        CenterThreadPool.run {
            var database: SQLiteDatabase? = null
            var cursor: Cursor? = null
            try {
                // 同 startSingle：先解析可写的根目录，再决定要不要入队。
                if (FileUtil.resolveVideoDownloadDir(BiliTerminal.context) == null) return@run
                val helper = DownloadSqlHelper(BiliTerminal.context)
                database = helper.writableDatabase

                cursor = database.rawQuery("select * from download where aid=? and cid=?",
                    arrayOf(aid.toString(), cid.toString()))
                if (cursor != null && cursor.count > 0) {
                    // 同单 P：失败行不再挡路，删掉旧行重新入队（反馈 #136）。
                    val oldState = if (cursor.moveToFirst())
                        cursor.getString(cursor.getColumnIndexOrThrow("state")) else ""
                    if (oldState != "error") {
                        MsgUtil.showMsg(BiliTerminal.context!!.getString(R.string.text_download_already_queued))
                        return@run
                    }
                    database.execSQL("delete from download where aid=? and cid=?",
                        arrayOf<Any>(aid, cid))
                }
                cursor?.close()

                database.execSQL(
                    "insert into download(type,state,aid,cid,qn,title,child,cover,download_type,audio_url) values(?,?,?,?,?,?,?,?,?,?)",
                    arrayOf<Any>(DownloadPathSpec.TASK_VIDEO_MULTI, "none", aid, cid, qn, parent, child, GlideUtil.url(cover),
                        downloadType, audioReference))

                val path_page = FileUtil.getVideoDownloadPath(parent, child)
                path_page.mkdirs()

                val file_sign = File(path_page, DownloadPathSpec.FILE_DOWNLOADING)
                if (!file_sign.exists())
                    file_sign.createNewFile()

                // 保存画质元数据
                val qualityFile = File(path_page, DownloadPathSpec.FILE_QUALITY)
                val qualityContent = if (DownloadPathSpec.TYPE_AUDIO_ONLY == downloadType) DownloadPathSpec.TYPE_AUDIO_ONLY else qn.toString()
                qualityFile.writeText(qualityContent)

                // 保存完整视频元数据到 .video_meta.json
                DownloadRepository.saveVideoMeta(path_page, child, aid, cid, qn, downloadType)

                // 合集条目目录（根/父）也留一份只带 aid 的元数据：缓存列表把整部合集当一个条目，
                // 它的目录就是这个父目录，没有 aid 就跳不了视频详情。番剧分集的 aid 指向的是
                // 「这一集」，拿去开投稿详情会落到不相干的页面，所以跳过。
                if (DownloadPathSpec.TYPE_VIDEO_PGC != downloadType) {
                    path_page.parentFile?.let { DownloadRepository.saveEntryAid(it, aid) }
                }

                val msg = if (DownloadPathSpec.TYPE_AUDIO_ONLY == downloadType) BiliTerminal.context!!.getString(R.string.text_download_added_audio) else BiliTerminal.context!!.getString(R.string.text_download_added)
                MsgUtil.showMsg(msg)

                DownloadService.start(-1)
            } catch (e: Exception) {
                MsgUtil.err(e)
            } finally {
                cursor?.close()
                database?.close()
            }
        }
    }

    /**
     * 番剧缓存入队：一次把用户在缓存页勾选的那些集写进下载队列。
     *
     * <p>为什么不像投稿视频那样一集一个入口：番剧侧是一次勾一批（还可能跨季勾），
     * 逐集调用会让每一集都弹一条「已在下载队列」的提示，勾十集就是十条提示；
     * 这里在同一个后台线程里做完去重与插入，最后只给一条汇总提示。
     *
     * <p>落盘结构与多 P 视频一致（番剧名-季名当父目录、集名当子目录），所以
     * 缓存页/播放器/删除逻辑一行都不用改；区别只有 download_type 与
     * epid / season_id / season_type 三列 —— 下载时靠它们走番剧取流接口，
     * 见 任务执行阶段 与 [DownloadSection.isBangumi]。
     *
     * @param qn      统一清晰度：缓存页只问一次，所有集用同一个值
     * @param seasons 按季分组的剧集；允许一次传多季（缓存页支持跨季混选）
     */
    fun startDownloadBangumi(qn: Int, seasons: List<BangumiCacheSeason>) {
        if (seasons.none { it.episodes.isNotEmpty() }) return
        CenterThreadPool.run {
            var database: SQLiteDatabase? = null
            var cursor: Cursor? = null
            try {
                // 同投稿视频：目录不可写就一条都别入队，否则只会留下一堆注定的失败任务
                if (FileUtil.resolveVideoDownloadDir(BiliTerminal.context) == null) return@run
                val context = BiliTerminal.context!!
                database = DownloadSqlHelper(context).writableDatabase

                var added = 0
                var skipped = 0
                for (season in seasons) {
                    // 父目录必须带番剧名：季名（「TV」「第二季」）是通用的，只用季名当目录时
                    // 两部番的同名季会落进同一个目录，缓存状态互相串台、成品互相覆盖（26.11.18）
                    val folderName = BangumiCacheSeason.seasonFolderName(
                        season.bangumiTitle, season.seasonTitle
                    )
                    val seasonCover = season.seasonCover
                    val seasonId = season.seasonId
                    val seasonType = season.seasonType
                    for (episode in season.episodes) {
                        // 命名规则与缓存页共用同一个函数：那边要靠它推算目录判断「已下载」
                        val child = BangumiCacheSeason.childNameOf(
                            episode,
                            context.getString(R.string.text_download_bangumi_episode_unknown)
                        )
                        cursor = database.rawQuery(
                            "select state from download where aid=? and cid=?",
                            arrayOf(episode.aid.toString(), episode.cid.toString())
                        )
                        if (cursor != null && cursor.count > 0) {
                            // 与投稿视频同口径：失败过的行不挡路（反馈 #136），删掉按新任务重排
                            val oldState = if (cursor.moveToFirst()) cursor.getString(0) else ""
                            cursor.close()
                            cursor = null
                            if (oldState != "error") {
                                skipped++
                                continue
                            }
                            database.execSQL(
                                "delete from download where aid=? and cid=?",
                                arrayOf<Any>(episode.aid, episode.cid)
                            )
                        }
                        cursor?.close()
                        cursor = null

                        database.execSQL(
                            "insert into download(type,state,aid,cid,qn,title,child,cover,download_type,audio_url," +
                                    "epid,season_id,season_type) values(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                            arrayOf<Any>(
                                DownloadPathSpec.TASK_VIDEO_MULTI, "none", episode.aid, episode.cid, qn,
                                folderName, child,
                                GlideUtil.url(episode.cover?.takeIf { it.isNotEmpty() } ?: seasonCover),
                                DownloadPathSpec.TYPE_VIDEO_PGC, "",
                                episode.id, seasonId, seasonType
                            )
                        )

                        val path_page = FileUtil.getVideoDownloadPath(folderName, child)
                        path_page.mkdirs()

                        val file_sign = File(path_page, DownloadPathSpec.FILE_DOWNLOADING)
                        if (!file_sign.exists()) file_sign.createNewFile()

                        // 番剧只有 durl（音视频合一的 mp4）一条链路，画质标记就是 qn 本身
                        File(path_page, DownloadPathSpec.FILE_QUALITY).writeText(qn.toString())
                        DownloadRepository.saveVideoMeta(
                            path_page, child, episode.aid, episode.cid, qn,
                            DownloadPathSpec.TYPE_VIDEO_PGC
                        )
                        added++
                    }
                }

                val msg = when {
                    added == 0 -> context.getString(R.string.text_download_bangumi_all_queued)
                    skipped == 0 -> context.getString(R.string.text_download_bangumi_added, added)
                    else -> context.getString(R.string.text_download_bangumi_added_partial, added, skipped)
                }
                MsgUtil.showMsg(msg)
                if (added > 0) DownloadService.start(-1)
            } catch (e: Exception) {
                MsgUtil.err(e)
            } finally {
                cursor?.close()
                database?.close()
            }
        }
    }

    /**
     * 多 P 投稿的批量入队（26.12.05）：多 P 缓存页一次把勾选的分 P 全部排进队列。
     *
     * 与 [startDownloadBangumi] 是同一条流水线，四件事完全照抄：
     * 目录不可写就一条都不入队、按 aid+cid 去重（失败过的行删掉重排）、
     * 建目录并写 .DOWNLOADING 与 .quality、最后一条汇总提示 + 开跑。
     *
     * 区别只有数据来源与下载类型：
     * - 落盘沿用老入口的目录规格——父目录 = 投稿标题、子目录 = 分 P 名，children 直接来自
     *   [MultiPageCacheEntry.childNameOf]，与缓存页推算「已下载」用的是同一个函数；
     * - download_type 是投稿视频的 `video`（不是番剧的 `video_pgc`），下载时走
     *   任务执行阶段 里 qn 分段 / DASH 那条判定，不需要 epid/season 三列。
     *   选了「仅音频」时整批改成 `audio_only`，两处口径都收在 [MultiPageCacheQuality]。
     *
     * @param aid       投稿 id（下载表 aid 列，也是缓存条目跳详情要用的那个）
     * @param title     投稿标题（父目录名）
     * @param cover     封面地址（原样传进来，这里统一过 [GlideUtil.url]）
     * @param qn        统一清晰度：缓存页只问一次，所有勾选的 P 共用。仅音频批次传的是
     *                  清晰度列表首档（照单 P 仅音频那条路），下载时要拿它去请求流——
     *                  不能传 0，否则 playurl 会拼出 `qn=0`
     * @param pages     勾选的分 P（cid + 落盘名），顺序即列表顺序
     * @param pageNames 整个投稿的全部分 P 落盘名（含未勾选的）：只用于把页序写进
     *                  `.page_order.json`，让缓存目录里的分 P 按投稿顺序排而不是文件系统顺序
     * @param audioOnly 这一批按纯音频缓存（清晰度页选了「仅音频」）：download_type 与
     *                  `.quality` 都写 audio_only，下载时走仅音频取流分支。qn 仍然照常写进
     *                  下载表当请求档，只是不进 `.quality`——缓存页显示纯音频靠的是 `.quality`
     */
    fun startDownloadMultiPage(
        aid: Long,
        title: String,
        cover: String,
        qn: Int,
        pages: List<MultiPageCacheEntry>,
        pageNames: List<String>,
        audioOnly: Boolean = false
    ) {
        if (pages.isEmpty()) return
        CenterThreadPool.run {
            try {
                val context = BiliTerminal.context!!
                val result = enqueueMultiPageNow(
                    aid, title, cover, qn, pages, pageNames, audioOnly
                ) ?: return@run
                val added = result.added
                val skipped = result.skipped
                val msg = when {
                    added == 0 -> context.getString(R.string.text_download_multipage_all_queued)
                    skipped == 0 -> context.getString(R.string.text_download_multipage_added, added)
                    else -> context.getString(
                        R.string.text_download_multipage_added_partial, added, skipped
                    )
                }
                MsgUtil.showMsg(msg)
                if (added > 0) DownloadService.start(-1)
            } catch (e: Exception) {
                MsgUtil.err(e)
            }
        }
    }

    internal data class MultiPageEnqueueResult(val added: Int, val skipped: Int)

    /**
     * 在调用线程同步把分 P 写进下载表，不发提示、不启动服务。
     * 供调用方批量追加后自行决定何时提醒和启动，避免长任务每个节点都弹一次 toast。
     * 返回 null 表示下载目录不可用或 pages 为空。
     */
    internal fun enqueueMultiPageNow(
        aid: Long,
        title: String,
        cover: String,
        qn: Int,
        pages: List<MultiPageCacheEntry>,
        pageNames: List<String>,
        audioOnly: Boolean = false
    ): MultiPageEnqueueResult? {
        if (pages.isEmpty()) return null
        val context = BiliTerminal.context ?: return null
        if (FileUtil.resolveVideoDownloadDir(context) == null) return null
        var database: SQLiteDatabase? = null
        var cursor: Cursor? = null
        try {
            database = DownloadSqlHelper(context).writableDatabase

            // 页序只记一次，且与「入队成功与否」无关：哪怕这一批全在队列里，
            // 老缓存补下载时也能用上（remember 内部只在页数 > 1 时写）
            PageOrderStore.remember(title, pageNames)

            // 纯音频与视频的 download_type / .quality 口径集中在 MultiPageCacheQuality，
            // 别在这里各写一份：扫描缓存目录的那一侧靠 .quality 里的字面量认纯音频
            val downloadType = MultiPageCacheQuality.downloadType(audioOnly)
            val qualityContent = MultiPageCacheQuality.qualityFileContent(qn, audioOnly)

            var added = 0
            var skipped = 0
            val coverUrl = GlideUtil.url(cover)
            for (page in pages) {
                val cid = page.cid
                if (cid <= 0L) continue
                val child = page.pageName
                cursor = database.rawQuery(
                    "select state from download where aid=? and cid=?",
                    arrayOf(aid.toString(), cid.toString())
                )
                if (cursor != null && cursor.count > 0) {
                    // 与单 P / 番剧同口径：失败过的行不挡路，删掉按新任务重排
                    val oldState = if (cursor.moveToFirst()) cursor.getString(0) else ""
                    cursor.close()
                    cursor = null
                    if (oldState != "error") {
                        skipped++
                        continue
                    }
                    database.execSQL(
                        "delete from download where aid=? and cid=?",
                        arrayOf<Any>(aid, cid)
                    )
                }
                cursor?.close()
                cursor = null

                database.execSQL(
                    "insert into download(type,state,aid,cid,qn,title,child,cover,download_type,audio_url) " +
                            "values(?,?,?,?,?,?,?,?,?,?)",
                    arrayOf<Any>(
                        DownloadPathSpec.TASK_VIDEO_MULTI, "none", aid, cid, qn,
                        title, child, coverUrl,
                        // 视频批仍是投稿的 "video"（与 PlayerApi.startDownloading 一致）；
                        // 纯音频批写 audio_only，下载时走仅音频那条取流分支
                        downloadType, ""
                    )
                )

                val path_page = FileUtil.getVideoDownloadPath(title, child)
                path_page.mkdirs()

                val file_sign = File(path_page, DownloadPathSpec.FILE_DOWNLOADING)
                if (!file_sign.exists()) file_sign.createNewFile()

                File(path_page, DownloadPathSpec.FILE_QUALITY).writeText(qualityContent)
                DownloadRepository.saveVideoMeta(
                    path_page, child, aid, cid, qn, downloadType
                )
                added++
            }
            return MultiPageEnqueueResult(added, skipped)
        } finally {
            cursor?.close()
            database?.close()
        }
    }
}
