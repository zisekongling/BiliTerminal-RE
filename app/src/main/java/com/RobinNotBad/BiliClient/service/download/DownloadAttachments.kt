package com.RobinNotBad.BiliClient.service.download

import android.content.Context
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.DownloadSection
import com.RobinNotBad.BiliClient.player.audio.AudioLyricProvider
import com.RobinNotBad.BiliClient.service.download.DownloadFileArtifacts.resetFile
import com.RobinNotBad.BiliClient.util.CacheSegmentFetcher
import com.RobinNotBad.BiliClient.util.DanmakuFileFetcher
import com.RobinNotBad.BiliClient.util.Logu
import org.json.JSONException
import java.io.File
import java.io.IOException

/** Downloads the cache's auxiliary files without taking ownership of task lifecycle or byte progress. */
internal class DownloadAttachments(
    private val context: Context,
    private val setServiceState: (String) -> Unit,
    private val setDownloadState: (Long, String) -> Unit,
    private val setExitCode: (Int) -> Unit,
    private val canFetchSegments: (Long) -> Boolean,
    private val reconnectBudget: (Long) -> DownloadReconnectBudget?,
    private val downloadFile: (String, File, DownloadReconnectBudget?) -> Int
) {
    /**
     * 附件阶段（封面 + 字幕 + 弹幕）统一处理。
     *
     * 进度不再由附件占区间：整条任务的进度是「已下字节 / 预算字节」，
     * 附件不建预算，下载时进度基本不动、只换状态文案。真正的字节进度从视频流开始走。
     * @return 是否成功；false 时调用方应直接结束下载
     */
    fun download(
        downloadSection: DownloadSection,
        url_danmaku: String,
        coverFile: File,
        subtitleFolder: File,
        danmakuFile: File
    ): Boolean {
        // 顺序任务的附件可能一直为空或不可达，不应因此卡住媒体。写盘错误照常上报。
        fun blocksMedia(code: Int) = code != DownloadPathSpec.NORMAL &&
            !(downloadSection.partCount > 0 && code == DownloadPathSpec.ERR_NETWORK)

        // 封面
        setServiceState(context.getString(R.string.text_download_cover))
        setDownloadState(downloadSection.id, context.getString(R.string.text_download_cover))
        if (!coverFile.exists() && downloadSection.url_cover.isNotEmpty()) {
            // 附件不参与任务的字节预算（预算只算视频流 + 音频流），所以不传 sectionId：
            // 传了的话封面/弹幕的字节会被算进进度分子，把进度条推过真实比例。
            // 代价只是暂停要等到下一个真正下载的流才会生效，附件本身只有几十 KB～几 MB。
            // 重连预算则要传（26.12.10）：预算按任务记账，附件不该在任务之外另开一轮。
            val result = downloadFile(downloadSection.url_cover, coverFile,
                reconnectBudget(downloadSection.id))
            if (blocksMedia(result)) {
                setExitCode(result)
                return false
            }
        }

        if (downloadSection.isAudioOnly) {
            // 纯音频缓存也要下字幕：听歌页靠缓存目录里的字幕离线显示歌词，以前整段跳过、缓存出来的音频永远没词。
            // 字幕属于增强附件：没有字幕、拉取失败或出任何意外都静默放行，不把已经下好的音频判成失败。
            setServiceState(context.getString(R.string.text_download_subtitle))
            setDownloadState(downloadSection.id, context.getString(R.string.text_download_subtitle))
            try {
                downSubtitles(downloadSection.aid, downloadSection.cid, subtitleFolder,
                    reconnectBudget(downloadSection.id))
            } catch (_: Throwable) {
            }
        } else {
            // 字幕
            setServiceState(context.getString(R.string.text_download_subtitle))
            setDownloadState(downloadSection.id, context.getString(R.string.text_download_subtitle))
            downSubtitles(downloadSection.aid, downloadSection.cid, subtitleFolder,
                reconnectBudget(downloadSection.id))

            // 弹幕
            setServiceState(context.getString(R.string.text_download_danmaku))
            setDownloadState(downloadSection.id, context.getString(R.string.text_download_danmaku))
            val result = if (downloadSection.partCount > 0 && url_danmaku.isBlank())
                DownloadPathSpec.ERR_NETWORK else downDanmaku(url_danmaku, danmakuFile)
            if (blocksMedia(result)) {
                setExitCode(result)
                return false
            }
        }

        // 片段标记（可选功能给的标注 + B站官方分段 view_points）：
        // 视频与纯音频缓存均顺手保存原始数据，离线播放时按用户当前设置实时提醒、跳过与渲染；
        // 属于增强附件，拉取失败或无标注静默放行，不阻断主下载流程。
        if (canFetchSegments(downloadSection.id)) {
            setServiceState(context.getString(R.string.text_download_segments))
            setDownloadState(downloadSection.id, context.getString(R.string.text_download_segments))
            val segResult = CacheSegmentFetcher.fetchAndSave(
                mediaDir = subtitleFolder,
                aid = downloadSection.aid,
                cid = downloadSection.cid,
                isPgc = downloadSection.isBangumi()
            )
            Logu.d(
                "DownloadService",
                "片段标记落盘 aid=${downloadSection.aid} cid=${downloadSection.cid} pgc=${downloadSection.isBangumi()} " +
                    "written=${segResult.written} ext=${segResult.extCount} viewPoints=${segResult.viewPointCount}"
            )
        }

        if (downloadSection.isAudioOnly) {
            // 听歌页手动绑定的歌词按在线身份（bili:aid:cid / aid:aid）存在 filesDir 里；
            // 随缓存页目录另存一份，缓存目录改名、移动或读不到 aid/cid 时仍然认得出来。
            AudioLyricProvider.exportBoundToDir(context, downloadSection.aid, downloadSection.cid, subtitleFolder)
        }
        return true
    }

    private fun downSubtitles(aid: Long, cid: Long, folder: File,
                              taskBudget: DownloadReconnectBudget?): Int {
        try {
            val subtitleLinks = PlayerApi.getSubtitleLinks(aid, cid)
            if (subtitleLinks.size <= 1)
                return DownloadPathSpec.NORMAL

            val subtitleFolder = File(folder, DownloadPathSpec.DIR_SUBTITLES)
            // 审计 M11-e：mkdirs() / createNewFile() 在"目标已存在"时返回 false，
            // 原来用它判失败，导致目录或同名 JSON 已存在（重下、续传）时直接报 DownloadPathSpec.ERR_FILE。
            if (!subtitleFolder.exists() && !subtitleFolder.mkdirs())
                return DownloadPathSpec.ERR_FILE
            for (subtitleLink in subtitleLinks) {
                if (subtitleLink.id != -1L) {
                    val subtitleFile = File(subtitleFolder, subtitleLink.lang + ".json")
                    if (!resetFile(subtitleFile))
                        return DownloadPathSpec.ERR_FILE
                    val result = downloadFile(subtitleLink.url, subtitleFile, taskBudget)
                    if (result != DownloadPathSpec.NORMAL)
                        return result
                }
            }
        } catch (e: IOException) {
            return DownloadPathSpec.ERR_NETWORK
        } catch (e: JSONException) {
            return DownloadPathSpec.ERR_JSON
        }
        return DownloadPathSpec.NORMAL
    }

    /**
     * 下载弹幕并落盘。
     *
     * 取 URL → 校验状态码 → 解压 → 判空这一段**不再自己写一遍**，统一走
     * [com.RobinNotBad.BiliClient.util.DanmakuFileFetcher]（26.11.08 验收：这里曾是第 5 份
     * 逐字重复的落盘副本，还是没补空正文校验的那份）。这里只保留本服务需要的东西：
     * 错误码映射（网络侧失败 → [DownloadPathSpec.ERR_NETWORK]，写盘失败 → [DownloadPathSpec.ERR_FILE]）。
     *
     * 写盘用 `writeBytes`（一次 truncate 后写完），不再像旧实现那样先 `resetFile()` 建一个空壳：
     * 写失败时留下的空文件正是「下载成功但播放时没弹幕」的来源。
     */
    @Throws(IOException::class)
    private fun downDanmaku(danmaku: String, danmakuFile: File): Int {
        val decompressed = try {
            DanmakuFileFetcher.fetch(danmaku)
        } catch (e: IOException) {
            // 非 2xx / 空正文 / 网络失败 / 解压失败都归到「这份弹幕没拿到」——
            // ERR_NETWORK 的语义就是「含 HTTP 非 2xx、下载不完整」
            return DownloadPathSpec.ERR_NETWORK
        }
        return try {
            danmakuFile.writeBytes(decompressed)
            DownloadPathSpec.NORMAL
        } catch (e: IOException) {
            DownloadPathSpec.ERR_FILE
        }
    }
}
