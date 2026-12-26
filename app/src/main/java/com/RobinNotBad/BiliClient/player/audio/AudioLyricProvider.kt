package com.RobinNotBad.BiliClient.player.audio

import android.content.Context
import com.RobinNotBad.BiliClient.api.AudioApi
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 歌词加载结果（含来源、手动绑定标签与是否需要提示登录）。 */
data class AudioLyricResult(
    val trackKey: String,
    val lines: List<LyricLine>,
    val source: LyricSource,
    val needsLoginHint: Boolean = false,
    val boundLabel: String = ""
)

/**
 * 听歌模式歌词提供器。
 *
 * 加载优先级：
 * 1. **用户手动选定并永久绑定的歌词**（`filesDir/audio_lyrics_bound/<hash>.json`，永不过期、断网可用；
 *    本地缓存曲目还会按缓存目录里的 aid/cid 找回在线身份下的那份，并读随目录另存的 `lyric_bound.json`）；
 * 2. 本地缓存目录里的离线字幕 JSON（`subtitles/` 子目录，缓存音频离线可直接显示歌词）；
 * 3. 本机 24 小时磁盘缓存（`cacheDir/audio_lyrics/<hash>.json`；本地缓存音频永不过期）；
 * 4. 音频区 au 歌词接口返回的 LRC（仅 [AudioTrack.effectiveAudioSid] 大于 0）；
 * 5. B 站视频 CC / AI 字幕（优先中文人工 > 中文 AI > 其他人工 > 其他 AI，普通视频稿件听歌用）；
 * 6. 可选歌词源兜底（实现与开关都在私有侧，[OptionalFeatures.audioLyricsFallbackEnabled] 判是否启用；
 *    公开构建里这一步永远取不到词，行为与从前一致）。
 */
object AudioLyricProvider {
    private const val TAG = "AudioLyricProvider"
    private const val CACHE_DIR = "audio_lyrics"
    private const val BOUND_DIR = "audio_lyrics_bound"
    private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L

    fun load(
        context: Context,
        track: AudioTrack,
        forceOptional: Boolean = false,
        bypassCache: Boolean = false
    ): AudioLyricResult {
        val key = track.stableKey()
        // 缓存成本地音频后，列表折出来的曲目不带 aid/cid；按缓存页目录里的 .video_meta.json 认回它原来的 B 站在线身份
        val identified = withRecoveredIdentity(track)

        // 1. 用户手动选定并永久绑定的歌词：优先于一切自动结果，离线无网也能直接展示
        //    在线曲目起播前可能只有 aid（cid=0，key="aid:<aid>"），解析完 VideoInfo 后 key 变为 "bili:<aid>:<cid>"，
        //    这里同时回退查 "aid:<aid>"，彻底避免换 key 后读不到已绑定歌词。
        if (!bypassCache && !forceOptional) {
            val bound = readBoundForTrack(context, identified)
            if (bound != null) return bound
        }

        // 2. 本地缓存目录里的 B 站字幕文件（离线听缓存也能看词）
        if (track.localMediaDir.isNotEmpty() && !forceOptional) {
            val localLines = tryLoadLocalFolderSubtitles(File(track.localMediaDir))
            if (localLines.isNotEmpty()) {
                return AudioLyricResult(key, localLines, LyricSource.LOCAL_SUBTITLE)
            }
        }

        // 3. 磁盘缓存（离线有效；本地缓存音频永不过期，在线音频 24h TTL）
        if (!bypassCache && !forceOptional) {
            val cached = readJsonFile(cacheFileFor(context, key), key, ignoreTtl = track.isLocal)
            if (cached != null) return cached
        }

        val loggedIn = SharedPreferencesUtil.getLong("mid", 0L) > 0L

        // 4. B 站音频区歌词：每个 auid 对应一份 LRC，与关联稿件无关，绝不落到视频字幕
        if (!forceOptional && identified.isAu) {
            val auLines = tryLoadAuLyrics(identified.effectiveAudioSid)
            if (auLines.isNotEmpty()) {
                val res = AudioLyricResult(key, auLines, LyricSource.AU_LYRIC)
                writeJsonFile(cacheFileFor(context, key), res)
                return res
            }
        }

        // 5. B 站 CC / AI 字幕（需 aid & cid；音频区曲目不走这里）
        if (!forceOptional && !identified.isAu && identified.aid > 0L && identified.cid > 0L) {
            val biliLines = tryLoadBiliSubtitles(identified.aid, identified.cid)
            if (biliLines.isNotEmpty()) {
                val res = AudioLyricResult(key, biliLines, LyricSource.BILI_SUBTITLE)
                writeJsonFile(cacheFileFor(context, key), res)
                return res
            }
        }

        // 6. 可选歌词源兜底（私有注入不在场时门面恒返回空表，这一步等于不存在）
        if (forceOptional || OptionalFeatures.audioLyricsFallbackEnabled()) {
            val optionalLines = OptionalFeatures.audioLyricsFetchAuto(track.title, track.durationSec)
            if (optionalLines.isNotEmpty()) {
                val res = AudioLyricResult(key, optionalLines, LyricSource.OPTIONAL_AUTO)
                writeJsonFile(cacheFileFor(context, key), res)
                return res
            }
        }

        return AudioLyricResult(
            trackKey = key,
            lines = emptyList(),
            source = LyricSource.NONE,
            needsLoginHint = !loggedIn && !track.isLocal && !identified.isAu
        )
    }

    // 老收藏队列可能把同一个数同时当作 aid / sid。不能为 AU 读取或删除同号视频的绑定。
    // 若确实有另行给出的不同关联稿件号，保留原有手动绑定的兼容行为。
    private val AudioTrack.hasVideoLyricAlias: Boolean get() = aid > 0L && aid != effectiveAudioSid

    /**
     * 判断一份歌词结果的 [resultKey] 是否属于 [track]（兼容在线曲目解析 cid 前后的两种 stableKey）。
     */
    fun matchesTrack(track: AudioTrack?, resultKey: String): Boolean {
        if (track == null || resultKey.isEmpty()) return false
        if (track.stableKey() == resultKey) return true
        if (!track.isLocal && track.hasVideoLyricAlias) {
            val aidOnly = "aid:${track.aid}"
            val aidPrefix = "bili:${track.aid}:"
            if (resultKey == aidOnly) return true
            if (resultKey.startsWith(aidPrefix)) {
                // 已知 cid 时不能把同一稿件的其他分 P 当成当前曲目。
                val resultCid = resultKey.removePrefix(aidPrefix).toLongOrNull() ?: return false
                return resultCid > 0L && (track.cid <= 0L || track.cid == resultCid)
            }
        }
        return false
    }

    /**
     * 本地缓存曲目认回它原来的 B 站在线身份：缓存页目录的 `.video_meta.json` 里记着 aid/cid，
     * 而列表页折出来的本地曲目不带这两个值。读不到就原样返回。
     */
    private fun withRecoveredIdentity(track: AudioTrack): AudioTrack {
        if (!track.isLocal || track.localMediaDir.isEmpty()) return track
        if (track.aid > 0L && track.cid > 0L) return track
        return try {
            val meta = VideoMetaManager.readMeta(File(track.localMediaDir))
            val aid = if (track.aid > 0L) track.aid else meta.aid
            val cid = if (track.cid > 0L) track.cid else meta.cid
            if (aid == track.aid && cid == track.cid) track else track.copy(aid = aid, cid = cid)
        } catch (t: Throwable) {
            Logu.d(TAG, "读取缓存目录元数据失败：${t.message}")
            track
        }
    }

    private fun readBoundForTrack(context: Context, track: AudioTrack): AudioLyricResult? {
        val primaryKey = track.stableKey()
        readJsonFile(boundFileFor(context, primaryKey), primaryKey, ignoreTtl = true)?.let { return it }
        if (track.hasVideoLyricAlias) {
            // 缓存成本地音频后键变成 local:<路径>，但它仍是原来那首在线曲目：按 aid/cid 把在线身份下绑定的歌词找回来
            if (track.cid > 0L) {
                val biliKey = "bili:${track.aid}:${track.cid}"
                readJsonFile(boundFileFor(context, biliKey), primaryKey, ignoreTtl = true)?.let { return it }
            }
            val aidKey = "aid:${track.aid}"
            readJsonFile(boundFileFor(context, aidKey), primaryKey, ignoreTtl = true)?.let { return it }
        }
        // 随缓存页目录另存的那份（目录改名、移动或读不到 aid/cid 时仍然有效）
        if (track.localMediaDir.isNotEmpty()) {
            val dirFile = File(track.localMediaDir, DownloadPathSpec.FILE_BOUND_LYRIC)
            readJsonFile(dirFile, primaryKey, ignoreTtl = true)?.let { return it }
        }
        return null
    }

    /**
     * 把用户手动选定的一份歌词永久绑定到某首曲目。
     *
     * 写入 `filesDir/audio_lyrics_bound/`（不会因系统清 cacheDir 丢失）；本地缓存曲目再随
     * 缓存页目录存一份 `lyric_bound.json`，目录改名或移动后这份仍然跟着走。若该曲目已解析出
     * cid，同时清理早期以 `aid:<aid>` 存下的旧文件，保持键唯一。
     */
    fun saveManualBound(
        context: Context,
        track: AudioTrack,
        lines: List<LyricLine>,
        label: String
    ): AudioLyricResult {
        val result = AudioLyricResult(
            trackKey = track.stableKey(),
            lines = lines,
            source = LyricSource.OPTIONAL_BOUND,
            needsLoginHint = false,
            boundLabel = label
        )
        if (lines.isEmpty()) return result
        try {
            writeJsonFile(boundFileFor(context, track.stableKey()), result)
            if (track.localMediaDir.isNotEmpty()) {
                val mediaDir = File(track.localMediaDir)
                if (mediaDir.isDirectory) {
                    writeJsonFile(File(mediaDir, DownloadPathSpec.FILE_BOUND_LYRIC), result)
                }
            }
            val identified = withRecoveredIdentity(track)
            if (identified.hasVideoLyricAlias && identified.cid > 0L) {
                val legacy = boundFileFor(context, "aid:${identified.aid}")
                if (legacy.exists()) legacy.delete()
            }
        } catch (t: Throwable) {
            Logu.d(TAG, "写入绑定歌词失败：${t.message}")
        }
        return result
    }

    /**
     * 清除某首歌的手动绑定歌词（下次加载恢复自动匹配）。
     *
     * 本地缓存曲目要连同在线身份下的那两份与缓存目录里另存的那份一起清，否则清完又会被找回来。
     */
    fun clearBoundLyric(context: Context, track: AudioTrack) {
        val identified = withRecoveredIdentity(track)
        val keys = LinkedHashSet<String>()
        keys.add(track.stableKey())
        if (identified.hasVideoLyricAlias) {
            keys.add("aid:${identified.aid}")
            if (identified.cid > 0L) keys.add("bili:${identified.aid}:${identified.cid}")
        }
        try {
            for (key in keys) {
                val f = boundFileFor(context, key)
                if (f.exists()) f.delete()
            }
            if (track.localMediaDir.isNotEmpty()) {
                val dirFile = File(track.localMediaDir, DownloadPathSpec.FILE_BOUND_LYRIC)
                if (dirFile.exists()) dirFile.delete()
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * 缓存音频时把该曲目已手动绑定的歌词另存一份到缓存页目录（`lyric_bound.json`）。
     *
     * 绑定歌词按在线身份（`bili:aid:cid` / `aid:aid`）存在 filesDir 里，缓存目录改名或移动后那个键就对不上了。
     * 没有绑定时什么都不写。返回是否真的写了一份。
     */
    fun exportBoundToDir(context: Context, aid: Long, cid: Long, pageDir: File): Boolean {
        if (aid <= 0L || !pageDir.isDirectory) return false
        val keys = if (cid > 0L) listOf("bili:$aid:$cid", "aid:$aid") else listOf("aid:$aid")
        for (key in keys) {
            val src = boundFileFor(context, key)
            if (!src.isFile) continue
            return try {
                src.copyTo(File(pageDir, DownloadPathSpec.FILE_BOUND_LYRIC), overwrite = true)
                true
            } catch (t: Throwable) {
                Logu.d(TAG, "另存绑定歌词到缓存目录失败：${t.message}")
                false
            }
        }
        return false
    }

    private fun tryLoadLocalFolderSubtitles(dir: File): List<LyricLine> {
        if (!dir.isDirectory) return emptyList()
        // 字幕落在页目录的 subtitles/ 子目录里（与视频播放器、导出器同一套结构）；
        // 先看子目录，再退回页目录本身（老缓存或别的落盘方式）。
        val subDir = File(dir, DownloadPathSpec.DIR_SUBTITLES)
        if (subDir.isDirectory) {
            val fromSubDir = readFolderSubtitles(subDir)
            if (fromSubDir.isNotEmpty()) return fromSubDir
        }
        return readFolderSubtitles(dir)
    }

    private fun readFolderSubtitles(folder: File): List<LyricLine> {
        return try {
            val links = PlayerApi.getSubtitleLinks(folder)
            val valid = links.filter { it != null && it.id >= 0 && it.url.endsWith(".json", true) }
            // 文件名就是字幕语种（lan_doc），多语种并存时与在线那条路一致：中文优先
            val best = valid.minByOrNull { link ->
                if (link.lang.contains("中文") || link.lang.contains("简体") || link.lang.contains("繁體")) 0 else 1
            } ?: return emptyList()
            val subs = PlayerApi.getSubtitle(File(best.url))
            AudioLyricParser.fromBiliSubtitles(subs)
        } catch (t: Throwable) {
            Logu.d(TAG, "读取本地字幕失败：${t.message}")
            emptyList()
        }
    }

    private fun tryLoadBiliSubtitles(aid: Long, cid: Long): List<LyricLine> {
        return try {
            val links = PlayerApi.getSubtitleLinks(aid, cid)
            val valid = links.filter { it != null && it.id >= 0 && it.url.startsWith("http") }
            if (valid.isEmpty()) return emptyList()
            val best = valid.minByOrNull { link ->
                val isZh = link.lang.contains("中文") || link.lang.contains("简体") || link.lang.contains("繁體")
                when {
                    isZh && !link.isAI -> 0
                    isZh && link.isAI -> 1
                    !link.isAI -> 2
                    else -> 3
                }
            } ?: return emptyList()
            val subs = PlayerApi.getSubtitle(best.url)
            AudioLyricParser.fromBiliSubtitles(subs)
        } catch (t: Throwable) {
            Logu.d(TAG, "拉取 B 站字幕失败（静默）：${t.message}")
            emptyList()
        }
    }

    private fun tryLoadAuLyrics(audioSid: Long): List<LyricLine> {
        if (audioSid <= 0L) return emptyList()
        return try {
            AudioApi.getLyricLines(audioSid)
        } catch (t: Throwable) {
            Logu.d(TAG, "拉取音频歌词失败（静默）：${t.message}")
            emptyList()
        }
    }

    private fun cacheFileFor(context: Context, trackKey: String): File {
        val dir = File(context.applicationContext.cacheDir, CACHE_DIR)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, AudioResumeStore.stableHash(trackKey) + ".json")
    }

    private fun boundFileFor(context: Context, trackKey: String): File {
        val dir = File(context.applicationContext.filesDir, BOUND_DIR)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, AudioResumeStore.stableHash(trackKey) + ".json")
    }

    private fun readJsonFile(file: File, trackKey: String, ignoreTtl: Boolean): AudioLyricResult? {
        if (!file.isFile) return null
        if (!ignoreTtl && System.currentTimeMillis() - file.lastModified() > CACHE_TTL_MS) {
            return null
        }
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            // 旧版本落盘的来源标识由私有侧认回中性枚举；认不出就是「未知来源」
            val storedSource = root.optString("source")
            val source = OptionalFeatures.lyricSourceFromStorage(storedSource)
                ?: LyricSource.fromStorage(storedSource)
            val boundLabel = root.optString("boundLabel", "")
            val arr = root.optJSONArray("lines") ?: return null
            val lines = ArrayList<LyricLine>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                lines.add(
                    LyricLine(
                        startMs = obj.optLong("t", 0L),
                        text = obj.optString("x", ""),
                        translation = obj.optString("tr", "")
                    )
                )
            }
            if (lines.isEmpty()) null else AudioLyricResult(trackKey, lines, source, false, boundLabel)
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeJsonFile(file: File, result: AudioLyricResult) {
        if (result.lines.isEmpty()) return
        try {
            val root = JSONObject()
            root.put("source", result.source.storageValue)
            if (result.boundLabel.isNotEmpty()) root.put("boundLabel", result.boundLabel)
            val arr = JSONArray()
            for (line in result.lines) {
                val obj = JSONObject()
                obj.put("t", line.startMs)
                obj.put("x", line.text)
                if (line.translation.isNotEmpty()) obj.put("tr", line.translation)
                arr.put(obj)
            }
            root.put("lines", arr)
            file.writeText(root.toString(), Charsets.UTF_8)
        } catch (t: Throwable) {
            Logu.d(TAG, "写入歌词缓存失败：${t.message}")
        }
    }
}
