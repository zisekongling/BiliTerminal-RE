package com.RobinNotBad.BiliClient.player.audio

import android.content.Context
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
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
 * 1. **用户手动选定并永久绑定的歌词**（`filesDir/audio_lyrics_bound/<hash>.json`，永不过期、断网可用）；
 * 2. 本地缓存目录里的离线字幕 JSON（缓存音频离线可直接显示歌词）；
 * 3. 本机 24 小时磁盘缓存（`cacheDir/audio_lyrics/<hash>.json`；本地缓存音频永不过期）；
 * 4. B 站 CC / AI 字幕（优先中文人工 > 中文 AI > 其他人工 > 其他 AI，零新域名）；
 * 5. 可选网易云歌词兜底（**默认关闭**，仅当用户在设置里手动开启 [SettingsKeys.AUDIO_LYRIC_NETEASE]
 *    或手动点击「手输歌名选词 / 搜索歌词」时才走纯 HTTPS 访问，绝不携带 B 站 Cookie）。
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
        SharedPreferencesUtil.getBoolean(SettingsKeys.AUDIO_LYRIC_NETEASE, false)

    fun load(
        context: Context,
        track: AudioTrack,
        forceNetease: Boolean = false,
        bypassCache: Boolean = false
    ): AudioLyricResult {
        val key = track.stableKey()

        // 1. 用户手动选定并永久绑定的歌词：优先于一切自动结果，离线无网也能直接展示
        //    在线曲目起播前可能只有 aid（cid=0，key="aid:<aid>"），解析完 VideoInfo 后 key 变为 "bili:<aid>:<cid>"，
        //    这里同时回退查 "aid:<aid>"，彻底避免换 key 后读不到已绑定歌词。
        if (!bypassCache && !forceNetease) {
            val bound = readBoundForTrack(context, track)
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
        if (!forceNetease && track.aid > 0L && track.cid > 0L) {
            val biliLines = tryLoadBiliSubtitles(track.aid, track.cid)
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
            if (track.aid > 0L && track.cid > 0L) {
                val legacy = boundFileFor(context, "aid:${track.aid}")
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

    private fun readBoundForTrack(context: Context, track: AudioTrack): AudioLyricResult? {
        val primaryKey = track.stableKey()
        readJsonFile(boundFileFor(context, primaryKey), primaryKey, ignoreTtl = true)?.let { return it }
        if (!track.isLocal && track.aid > 0L && track.cid > 0L) {
            val fallbackKey = "aid:${track.aid}"
            readJsonFile(boundFileFor(context, fallbackKey), primaryKey, ignoreTtl = true)?.let { return it }
        }
        return null
    }

    /** 清除某首歌的手动绑定歌词（下次加载恢复自动匹配）。 */
    fun clearBoundLyric(context: Context, trackKey: String, aid: Long = 0L) {
        try {
            val f = boundFileFor(context, trackKey)
            if (f.exists()) f.delete()
            if (aid > 0L) {
                val legacy = boundFileFor(context, "aid:$aid")
                if (legacy.exists()) legacy.delete()
            }
        } catch (_: Throwable) {
        }
    }

    private fun tryLoadLocalFolderSubtitles(dir: File): List<LyricLine> {
        if (!dir.isDirectory) return emptyList()
        return try {
            val links = PlayerApi.getSubtitleLinks(dir)
            val best = links.firstOrNull { it != null && it.id >= 0 && it.url.endsWith(".json", true) }
                ?: return emptyList()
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
