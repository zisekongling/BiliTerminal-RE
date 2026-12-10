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

/** 歌词加载结果（含来源与是否需要提示登录）。 */
data class AudioLyricResult(
    val trackKey: String,
    val lines: List<LyricLine>,
    val source: LyricSource,
    val needsLoginHint: Boolean = false
)

/**
 * 听歌模式歌词提供器。
 *
 * 加载优先级：
 * 1. 本地缓存目录里的离线字幕 JSON（缓存音频离线可直接显示歌词）；
 * 2. 本机 24 小时磁盘缓存（`cacheDir/audio_lyrics/<hash>.json`）；
 * 3. B 站 CC / AI 字幕（优先中文人工 > 中文 AI > 其他人工 > 其他 AI，零新域名）；
 * 4. 可选网易云歌词兜底（**默认关闭**，仅当用户在设置里手动开启 [SettingsKeys.AUDIO_LYRIC_NETEASE]
 *    或手动点击「尝试搜索歌词」时才走纯 HTTPS 访问，绝不携带 B 站 Cookie，且经打分过滤低匹配结果）。
 */
object AudioLyricProvider {
    private const val TAG = "AudioLyricProvider"
    private const val CACHE_DIR = "audio_lyrics"
    private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L

    /** 第三方请求专用独立客户端：不带 B 站 Cookie / 拦截器，严格走 HTTPS 且设短超时。 */
    private val thirdPartyClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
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
        // 1. 本地缓存目录里的 B 站字幕文件（离线听缓存也能看词）
        if (track.localMediaDir.isNotEmpty()) {
            val localLines = tryLoadLocalFolderSubtitles(File(track.localMediaDir))
            if (localLines.isNotEmpty()) {
                return AudioLyricResult(key, localLines, LyricSource.LOCAL_SUBTITLE)
            }
        }

        // 2. 磁盘缓存（离线有效；本地缓存音频永不过期，在线音频 24h TTL）
        if (!bypassCache && !forceNetease) {
            val cached = readDiskCache(context, key, ignoreTtl = track.isLocal)
            if (cached != null) return cached
        }

        val loggedIn = SharedPreferencesUtil.getLong("mid", 0L) > 0L

        // 3. B 站 CC / AI 字幕（需 aid & cid）
        if (track.aid > 0L && track.cid > 0L) {
            val biliLines = tryLoadBiliSubtitles(track.aid, track.cid)
            if (biliLines.isNotEmpty()) {
                val res = AudioLyricResult(key, biliLines, LyricSource.BILI_SUBTITLE)
                writeDiskCache(context, res)
                return res
            }
        }

        // 4. 可选网易云 HTTPS 歌词兜底（默认关闭；用户手动开启或点按钮触发）
        if (forceNetease || isNeteaseFallbackEnabled()) {
            val neteaseLines = tryLoadNeteaseLyrics(track.title, track.durationSec)
            if (neteaseLines.isNotEmpty()) {
                val res = AudioLyricResult(key, neteaseLines, LyricSource.NETEASE)
                writeDiskCache(context, res)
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
            // 排序：中文人工 > 中文 AI > 其他人工 > 其他 AI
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

    private fun tryLoadNeteaseLyrics(rawTitle: String, durationSec: Int): List<LyricLine> {
        val query = AudioLyricParser.cleanTitleForSearch(rawTitle)
        if (query.isBlank()) return emptyList()
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val searchUrl = "https://music.163.com/api/search/get/web?s=$encoded&type=1&limit=6"
            val searchJson = fetchHttpsJson(searchUrl) ?: return emptyList()
            val songs = searchJson.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()

            var bestId = 0L
            var bestScore = 0.0
            for (i in 0 until songs.length()) {
                val song = songs.optJSONObject(i) ?: continue
                val id = song.optLong("id", 0L)
                if (id <= 0L) continue
                val name = song.optString("name", "")
                val durMs = song.optLong("duration", 0L)
                val artistsArr = song.optJSONArray("artists")
                val artists = buildString {
                    if (artistsArr != null) {
                        for (j in 0 until artistsArr.length()) {
                            if (j > 0) append(' ')
                            append(artistsArr.optJSONObject(j)?.optString("name", "").orEmpty())
                        }
                    }
                }
                val score = AudioLyricParser.scoreNeteaseCandidate(
                    queryTitle = query,
                    targetDurationSec = durationSec,
                    candidateName = name,
                    candidateArtists = artists,
                    candidateDurationMs = durMs,
                    rankIndex = i
                )
                if (score > bestScore) {
                    bestScore = score
                    bestId = id
                }
            }
            if (bestId <= 0L || bestScore < AudioLyricParser.MIN_NETEASE_SCORE) {
                return emptyList()
            }

            val lyricUrl = "https://music.163.com/api/song/lyric?id=$bestId&lv=1&tv=1"
            val lyricJson = fetchHttpsJson(lyricUrl) ?: return emptyList()
            val lrc = lyricJson.optJSONObject("lrc")?.optString("lyric", "")
            val tlyric = lyricJson.optJSONObject("tlyric")?.optString("lyric", "")
            AudioLyricParser.parseLrc(lrc, tlyric)
        } catch (t: Throwable) {
            Logu.d(TAG, "网易云歌词查询失败（静默）：${t.message}")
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

    private fun readDiskCache(context: Context, trackKey: String, ignoreTtl: Boolean): AudioLyricResult? {
        val file = cacheFileFor(context, trackKey)
        if (!file.isFile) return null
        if (!ignoreTtl && System.currentTimeMillis() - file.lastModified() > CACHE_TTL_MS) {
            return null
        }
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val source = LyricSource.fromStorage(root.optString("source"))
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
            if (lines.isEmpty()) null else AudioLyricResult(trackKey, lines, source)
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeDiskCache(context: Context, result: AudioLyricResult) {
        if (result.lines.isEmpty()) return
        try {
            val root = JSONObject()
            root.put("source", result.source.storageValue)
            val arr = JSONArray()
            for (line in result.lines) {
                val obj = JSONObject()
                obj.put("t", line.startMs)
                obj.put("x", line.text)
                if (line.translation.isNotEmpty()) obj.put("tr", line.translation)
                arr.put(obj)
            }
            root.put("lines", arr)
            cacheFileFor(context, result.trackKey).writeText(root.toString(), Charsets.UTF_8)
        } catch (t: Throwable) {
            Logu.d(TAG, "写入歌词缓存失败：${t.message}")
        }
    }
}
