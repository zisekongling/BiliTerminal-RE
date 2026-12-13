package com.RobinNotBad.BiliClient.player.audio

import android.content.Context
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** 手动搜索网易云歌词时返回的单条候选结果。 */
data class LyricCandidate(
    val id: Long,
    val name: String,
    val artists: String,
    val durationMs: Long,
    val score: Double
) {
    fun durationText(): String = if (durationMs > 0L) AudioUiSpec.formatTime(durationMs) else ""

    fun displayTitle(): String = buildString {
        append(name)
        if (artists.isNotBlank()) append(" - ").append(artists)
        val dur = durationText()
        if (dur.isNotEmpty()) append(" (").append(dur).append(')')
    }
}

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
 * 4. B 站 CC / AI 字幕（优先中文人工 > 中文 AI > 其他人工 > 其他 AI，零新域名）；
 * 5. 可选网易云歌词兜底（**默认开启**，[SettingsKeys.AUDIO_LYRIC_NETEASE] 可在设置里关掉；
 *    只要走到这一步就走纯 HTTPS 访问第三方接口，绝不携带 B 站 Cookie）。
 */
object AudioLyricProvider {
    private const val TAG = "AudioLyricProvider"
    private const val CACHE_DIR = "audio_lyrics"
    private const val BOUND_DIR = "audio_lyrics_bound"
    private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L

    /** 第三方请求专用独立客户端：不带 B 站 Cookie / 拦截器，严格走 HTTPS 且设短超时。 */
    private val thirdPartyClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    fun isNeteaseFallbackEnabled(): Boolean =
        // 默认开（26.12.14 用户拍板），与设置页 PlayerSettingsGroups 里那一行的默认值必须一致
        SharedPreferencesUtil.getBoolean(SettingsKeys.AUDIO_LYRIC_NETEASE, true)

    fun load(
        context: Context,
        track: AudioTrack,
        forceNetease: Boolean = false,
        bypassCache: Boolean = false
    ): AudioLyricResult {
        val key = track.stableKey()
        // 缓存成本地音频后，列表折出来的曲目不带 aid/cid；按缓存页目录里的 .video_meta.json 认回它原来的 B 站在线身份
        val identified = withRecoveredIdentity(track)

        // 1. 用户手动选定并永久绑定的歌词：优先于一切自动结果，离线无网也能直接展示
        //    在线曲目起播前可能只有 aid（cid=0，key="aid:<aid>"），解析完 VideoInfo 后 key 变为 "bili:<aid>:<cid>"，
        //    这里同时回退查 "aid:<aid>"，彻底避免换 key 后读不到已绑定歌词。
        if (!bypassCache && !forceNetease) {
            val bound = readBoundForTrack(context, identified)
            if (bound != null) return bound
        }

        // 2. 本地缓存目录里的 B 站字幕文件（离线听缓存也能看词）
        if (track.localMediaDir.isNotEmpty() && !forceNetease) {
            val localLines = tryLoadLocalFolderSubtitles(File(track.localMediaDir))
            if (localLines.isNotEmpty()) {
                return AudioLyricResult(key, localLines, LyricSource.LOCAL_SUBTITLE)
            }
        }

        // 3. 磁盘缓存（离线有效；本地缓存音频永不过期，在线音频 24h TTL）
        if (!bypassCache && !forceNetease) {
            val cached = readJsonFile(cacheFileFor(context, key), key, ignoreTtl = track.isLocal)
            if (cached != null) return cached
        }

        val loggedIn = SharedPreferencesUtil.getLong("mid", 0L) > 0L

        // 4. B 站 CC / AI 字幕（需 aid & cid）
        if (!forceNetease && identified.aid > 0L && identified.cid > 0L) {
            val biliLines = tryLoadBiliSubtitles(identified.aid, identified.cid)
            if (biliLines.isNotEmpty()) {
                val res = AudioLyricResult(key, biliLines, LyricSource.BILI_SUBTITLE)
                writeJsonFile(cacheFileFor(context, key), res)
                return res
            }
        }

        // 5. 可选网易云 HTTPS 歌词兜底（默认关闭；用户手动开启或点按钮触发）
        if (forceNetease || isNeteaseFallbackEnabled()) {
            val neteaseLines = tryLoadNeteaseLyricsAuto(track.title, track.durationSec)
            if (neteaseLines.isNotEmpty()) {
                val res = AudioLyricResult(key, neteaseLines, LyricSource.NETEASE)
                writeJsonFile(cacheFileFor(context, key), res)
                return res
            }
        }

        return AudioLyricResult(
            trackKey = key,
            lines = emptyList(),
            source = LyricSource.NONE,
            needsLoginHint = !loggedIn && !track.isLocal
        )
    }

    /**
     * 按用户手动输入的关键词搜索网易云候选歌曲列表（支持多项选择，按综合相关性降序排列）。
     * 必须在后台线程调用。
     */
    fun searchNeteaseCandidates(
        rawQuery: String,
        targetDurationSec: Int,
        limit: Int = 10
    ): List<LyricCandidate> {
        val query = rawQuery.trim()
        if (query.isEmpty()) return emptyList()
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val safeLimit = limit.coerceIn(1, 15)
            val searchUrl = "https://music.163.com/api/search/get/web?s=$encoded&type=1&limit=$safeLimit"
            val searchJson = fetchHttpsJson(searchUrl) ?: return emptyList()
            val songs = searchJson.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
            val out = ArrayList<LyricCandidate>(songs.length())
            for (i in 0 until songs.length()) {
                val song = songs.optJSONObject(i) ?: continue
                val id = song.optLong("id", 0L)
                if (id <= 0L) continue
                val name = song.optString("name", "").trim()
                if (name.isEmpty()) continue
                val durMs = song.optLong("duration", 0L)
                val artistsArr = song.optJSONArray("artists")
                val artists = buildString {
                    if (artistsArr != null) {
                        for (j in 0 until artistsArr.length()) {
                            val an = artistsArr.optJSONObject(j)?.optString("name", "").orEmpty().trim()
                            if (an.isNotEmpty()) {
                                if (isNotEmpty()) append(" / ")
                                append(an)
                            }
                        }
                    }
                }
                val score = AudioLyricParser.scoreNeteaseCandidate(
                    queryTitle = query,
                    targetDurationSec = targetDurationSec,
                    candidateName = name,
                    candidateArtists = artists,
                    candidateDurationMs = durMs,
                    rankIndex = i
                )
                out.add(
                    LyricCandidate(
                        id = id,
                        name = name,
                        artists = artists,
                        durationMs = durMs,
                        score = score
                    )
                )
            }
            out
        } catch (t: Throwable) {
            Logu.d(TAG, "手动搜索歌词候选失败：${t.message}")
            emptyList()
        }
    }

    /**
     * 拉取用户选中的候选歌词，并永久缓存到 `filesDir/audio_lyrics_bound/`（断网/重进直接生效）。
     * 必须在后台线程调用。
     */
    fun bindNeteaseCandidate(
        context: Context,
        track: AudioTrack,
        candidate: LyricCandidate
    ): AudioLyricResult? {
        return try {
            val lyricUrl = "https://music.163.com/api/song/lyric?id=${candidate.id}&lv=1&tv=1"
            val lyricJson = fetchHttpsJson(lyricUrl) ?: return null
            val lrc = lyricJson.optJSONObject("lrc")?.optString("lyric", "")
            val tlyric = lyricJson.optJSONObject("tlyric")?.optString("lyric", "")
            val lines = AudioLyricParser.parseLrc(lrc, tlyric)
            if (lines.isEmpty()) return null
            val label = if (candidate.artists.isNotBlank()) {
                "${candidate.name} - ${candidate.artists}"
            } else {
                candidate.name
            }
            val result = AudioLyricResult(
                trackKey = track.stableKey(),
                lines = lines,
                source = LyricSource.NETEASE_MANUAL,
                needsLoginHint = false,
                boundLabel = label
            )
            // 写入永久绑定目录（不会因系统清 cacheDir 丢失）；
            // 若该曲目已解析出 cid，同时清理早期以 aid:<aid> 存下的旧文件，保持键唯一。
            writeJsonFile(boundFileFor(context, track.stableKey()), result)
            // 本地缓存曲目：随缓存页目录再存一份，目录改名或移动后这份仍然跟着走
            if (track.localMediaDir.isNotEmpty()) {
                val mediaDir = File(track.localMediaDir)
                if (mediaDir.isDirectory) {
                    writeJsonFile(File(mediaDir, DownloadPathSpec.FILE_BOUND_LYRIC), result)
                }
            }
            val identified = withRecoveredIdentity(track)
            if (identified.aid > 0L && identified.cid > 0L) {
                val legacy = boundFileFor(context, "aid:${identified.aid}")
                if (legacy.exists()) legacy.delete()
            }
            result
        } catch (t: Throwable) {
            Logu.d(TAG, "拉取选定歌词失败：${t.message}")
            null
        }
    }

    /**
     * 判断一份歌词结果的 [resultKey] 是否属于 [track]（兼容在线曲目解析 cid 前后的两种 stableKey）。
     */
    fun matchesTrack(track: AudioTrack?, resultKey: String): Boolean {
        if (track == null || resultKey.isEmpty()) return false
        if (track.stableKey() == resultKey) return true
        if (!track.isLocal && track.aid > 0L) {
            val aidOnly = "aid:${track.aid}"
            val aidPrefix = "bili:${track.aid}:"
            if (resultKey == aidOnly || resultKey.startsWith(aidPrefix)) {
                return true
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
        if (track.aid > 0L) {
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
     * 清除某首歌的手动绑定歌词（下次加载恢复自动匹配）。
     *
     * 本地缓存曲目要连同在线身份下的那两份与缓存目录里另存的那份一起清，否则清完又会被找回来。
     */
    fun clearBoundLyric(context: Context, track: AudioTrack) {
        val identified = withRecoveredIdentity(track)
        val keys = LinkedHashSet<String>()
        keys.add(track.stableKey())
        if (identified.aid > 0L) {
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

    private fun tryLoadNeteaseLyricsAuto(rawTitle: String, durationSec: Int): List<LyricLine> {
        val query = AudioLyricParser.cleanTitleForSearch(rawTitle)
        if (query.isBlank()) return emptyList()
        val candidates = searchNeteaseCandidates(query, durationSec, limit = 6)
        val best = candidates.maxByOrNull { it.score } ?: return emptyList()
        if (best.score < AudioLyricParser.MIN_NETEASE_SCORE) return emptyList()
        return try {
            val lyricUrl = "https://music.163.com/api/song/lyric?id=${best.id}&lv=1&tv=1"
            val lyricJson = fetchHttpsJson(lyricUrl) ?: return emptyList()
            val lrc = lyricJson.optJSONObject("lrc")?.optString("lyric", "")
            val tlyric = lyricJson.optJSONObject("tlyric")?.optString("lyric", "")
            AudioLyricParser.parseLrc(lrc, tlyric)
        } catch (t: Throwable) {
            Logu.d(TAG, "网易云歌词拉取失败（静默）：${t.message}")
            emptyList()
        }
    }

    private fun fetchHttpsJson(url: String): JSONObject? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", NetWorkUtil.USER_AGENT_WEB)
            .header("Referer", "https://music.163.com/")
            .build()
        val resp = thirdPartyClient.newCall(req).execute()
        return try {
            if (!resp.isSuccessful()) null
            else resp.body()?.string()?.let { JSONObject(it) }
        } finally {
            resp.close()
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
            val source = LyricSource.fromStorage(root.optString("source"))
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
