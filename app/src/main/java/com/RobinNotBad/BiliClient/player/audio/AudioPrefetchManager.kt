package com.RobinNotBad.BiliClient.player.audio

import android.content.Context
import android.os.SystemClock
import com.RobinNotBad.BiliClient.api.AudioApi
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.DashData
import com.RobinNotBad.BiliClient.service.download.DownloadUrlCandidates
import com.RobinNotBad.BiliClient.player.PlayerRequestPolicy
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** 解析后的在线音频流信息（含主地址与多 CDN 备份地址，以及 10 分钟保鲜期）。 */
data class ResolvedAudioStream(
    val aid: Long,
    val cid: Long,
    val urls: List<String>,
    val resolvedAtElapsedMs: Long,
    /** 音频区 auid；普通视频稿件听歌为 0。 */
    val audioSid: Long = 0L,
    /** 仅合流能播时可以交给 IJK 听音，不能把整段视频当作音频文件预缓存。 */
    val muxed: Boolean = false
) {
    fun isFresh(nowElapsedMs: Long): Boolean =
        urls.isNotEmpty() && nowElapsedMs - resolvedAtElapsedMs < AudioPrefetchCachePolicy.URL_CACHE_TTL_MS
}

/**
 * 音频 CDN 只允许 HTTPS：接口偶尔返回 http 明文，统一升到 https 再交给播放器；
 * 其他协议直接丢弃，避免把异常地址带进数据源。
 */
internal fun normalizeAudioCdnUrl(raw: String): String {
    val url = raw.trim()
    return when {
        url.startsWith("https://", ignoreCase = true) -> "https://" + url.substring(8)
        url.startsWith("http://", ignoreCase = true) -> "https://" + url.substring(7)
        else -> ""
    }
}

/** 优先使用点播清单里的独立音轨，保留音频模式原有的无损和杜比兜底。 */
internal fun audioCandidates(dash: DashData?): List<String> {
    val stream = dash?.bestAudioStream ?: return emptyList()
    return DownloadUrlCandidates.of(stream.baseUrl, stream.backupUrl)
        .map(::normalizeAudioCdnUrl).filter(String::isNotEmpty).distinct()
}

/**
 * 听歌模式的智能预取与磁盘文件缓存管理器。
 *
 * - URL 解析缓存：按 `cid` 保鲜 10 分钟（远小于 B 站 120 分钟签名寿命），绝不持久化到磁盘；
 * - 磁盘音频预缓存：写到 `cacheDir/audio_prefetch/<cid>.m4a`，先写 `.tmp` 再原子重命名，
 *   命中后切歌 0ms 网络等待、重播/拖动零流量，超过上限按 LRU 自动淘汰且永不删当前正在播的文件。
 */
object AudioPrefetchManager {
    private const val TAG = "AudioPrefetch"
    private const val DIR_NAME = "audio_prefetch"

    private val urlCache = ConcurrentHashMap<Long, ResolvedAudioStream>()
    private val auUrlCache = ConcurrentHashMap<Long, ResolvedAudioStream>()
    // 正在下载中的 cacheKey 去重（不用 API 24 的 ConcurrentHashMap.newKeySet()，遵守 minSdk 19）
    private val inFlightKeys = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    @Volatile
    private var protectedFileName: String? = null

    private val downloadClient: OkHttpClient by lazy {
        NetWorkUtil.getOkHttpInstance().newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun isEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.AUDIO_PREFETCH_ENABLE, true)

    fun maxBytes(): Long {
        val mb = SharedPreferencesUtil.getString(
            SettingsKeys.AUDIO_PREFETCH_MAX_MB,
            AudioPrefetchCachePolicy.DEFAULT_MAX_MB.toString()
        )?.toIntOrNull() ?: AudioPrefetchCachePolicy.DEFAULT_MAX_MB
        return mb.coerceIn(10, 512).toLong() * 1024L * 1024L
    }

    fun cacheDir(context: Context): File {
        val dir = File(context.applicationContext.cacheDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun markProtected(fileName: String?) {
        protectedFileName = fileName
    }

    /** 查找已完整落盘的预缓存音频文件；命中时顺手刷新 mtime 以维护 LRU。 */
    fun getCachedFile(context: Context, track: AudioTrack): File? {
        val key = track.cacheKey()
        if (key.isEmpty()) return null
        val file = File(cacheDir(context), "$key.m4a")
        if (!file.isFile || file.length() <= 1024L) return null
        try {
            file.setLastModified(System.currentTimeMillis())
        } catch (_: Throwable) {
        }
        return file
    }

    fun isCached(context: Context, track: AudioTrack): Boolean {
        if (track.isLocal) return true
        val key = track.cacheKey()
        if (key.isEmpty()) return false
        val file = File(cacheDir(context), "$key.m4a")
        return file.isFile && file.length() > 1024L
    }

    /** 解析某条在线曲目的最优 DASH 音频流候选列表（优先走 10 分钟内存缓存）。 */
    fun resolveAudioStream(track: AudioTrack, forceRefresh: Boolean = false): ResolvedAudioStream? {
        if (track.isLocal) return null
        if (track.isAu) return resolveAuAudioStream(track.effectiveAudioSid, forceRefresh)
        var aid = track.aid
        var cid = track.cid
        if (cid <= 0L && aid > 0L) {
            val info = VideoInfoApi.getVideoInfo(aid)
            if (info != null && info.cids.isNotEmpty()) {
                cid = info.cids[0]
            }
        }
        if (aid <= 0L || cid <= 0L) return null

        val now = SystemClock.elapsedRealtime()
        if (!forceRefresh) {
            val cached = urlCache[cid]
            if (cached != null && cached.isFresh(now)) return cached
        }

        val data = PlayerData(PlayerData.TYPE_VIDEO)
        data.aid = aid
        data.cid = cid
        data.title = track.title
        data.qn = 64
        val audio = audioCandidates(PlayerApi.getNativeVodDash(data))
        val candidates = audio.ifEmpty {
            // DASH 的视频地址不带声音。缺音轨时另取合流，保留可切换的备用线路。
            PlayerApi.getNativeVod(data, false)
            data.videoUrlCandidates.orEmpty().map(::normalizeAudioCdnUrl).filter(String::isNotEmpty).distinct()
        }
        if (candidates.isEmpty()) return null

        val resolved = ResolvedAudioStream(aid, cid, candidates, SystemClock.elapsedRealtime(), muxed = audio.isEmpty())
        urlCache[cid] = resolved
        return resolved
    }

    private fun resolveAuAudioStream(audioSid: Long, forceRefresh: Boolean): ResolvedAudioStream? {
        if (audioSid <= 0L) return null
        val now = SystemClock.elapsedRealtime()
        if (!forceRefresh) {
            val cached = auUrlCache[audioSid]
            if (cached != null && cached.isFresh(now)) return cached
        }

        val stream = AudioApi.getStream(audioSid)
        val candidates = ArrayList<String>()
        for (raw in stream.cdns) {
            val normalized = normalizeAudioCdnUrl(raw)
            if (normalized.isNotEmpty() && normalized !in candidates) candidates.add(normalized)
        }
        if (candidates.isEmpty()) return null

        val resolved = ResolvedAudioStream(
            aid = 0L,
            cid = 0L,
            urls = candidates,
            resolvedAtElapsedMs = SystemClock.elapsedRealtime(),
            audioSid = audioSid
        )
        auUrlCache[audioSid] = resolved
        return resolved
    }

    /** 后台预取一首曲目（解析流 + 若开启预缓存则把音频文件写盘并执行 LRU 裁剪）。 */
    fun prefetchTrack(context: Context, track: AudioTrack) {
        if (track.isLocal) return
        try {
            val resolved = resolveAudioStream(track) ?: return
            if (!isEnabled() || resolved.muxed) return
            val effectiveTrack = if (track.cid <= 0L) track.copy(cid = resolved.cid) else track
            cacheToDisk(context, effectiveTrack, resolved.urls)
        } catch (t: Throwable) {
            Logu.d(TAG, "预取跳过（静默）：${AudioSourceFailure.from(t)}")
        }
    }

    /** 把已拿到的音频流后台缓存到本地文件（供当前首播完前落盘或下一首预缓存复用）。 */
    fun cacheToDisk(context: Context, track: AudioTrack, urls: List<String>) {
        if (track.isLocal || !isEnabled() || urls.isEmpty()) return
        val key = track.cacheKey()
        if (key.isEmpty()) return
        val dir = cacheDir(context)
        val finalFile = File(dir, "$key.m4a")
        if (finalFile.isFile && finalFile.length() > 1024L) return
        if (!inFlightKeys.add(key)) return

        val tmpFile = File(dir, "$key.m4a.tmp")
        try {
            var downloaded = false
            for (url in urls) {
                if (downloadOnce(url, tmpFile)) {
                    downloaded = true
                    break
                }
            }
            if (downloaded && tmpFile.isFile && tmpFile.length() > 1024L) {
                if (finalFile.exists()) finalFile.delete()
                if (!tmpFile.renameTo(finalFile)) {
                    tmpFile.delete()
                } else {
                    trimCacheIfNeeded(context)
                }
            } else {
                tmpFile.delete()
            }
        } catch (t: Throwable) {
            tmpFile.delete()
            Logu.d(TAG, "音频预缓存失败：$key ${AudioSourceFailure.from(t)}")
        } finally {
            inFlightKeys.remove(key)
        }
    }

    private fun downloadOnce(url: String, tmpFile: File): Boolean {
        val req = Request.Builder()
            .url(url)
            .header("Referer", PlayerRequestPolicy.BILIBILI_REFERER)
            .header("User-Agent", NetWorkUtil.USER_AGENT_WEB)
            .build()
        val resp = downloadClient.newCall(req).execute()
        try {
            if (!resp.isSuccessful()) return false
            val body = resp.body() ?: return false
            val contentLength = body.contentLength()
            if (contentLength > AudioPrefetchCachePolicy.MAX_SINGLE_FILE_BYTES) {
                Logu.d(TAG, "音频文件过大跳过预缓存：bytes=$contentLength")
                return false
            }
            if (tmpFile.exists()) tmpFile.delete()
            var written = 0L
            val buf = ByteArray(16 * 1024)
            body.byteStream().use { input ->
                FileOutputStream(tmpFile).use { output ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        written += n
                        if (written > AudioPrefetchCachePolicy.MAX_SINGLE_FILE_BYTES) {
                            return false
                        }
                        output.write(buf, 0, n)
                    }
                    output.flush()
                }
            }
            if (contentLength > 0L && written < contentLength) {
                return false
            }
            return written > 1024L
        } finally {
            resp.close()
        }
    }

    fun trimCacheIfNeeded(context: Context) {
        val dir = cacheDir(context)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".m4a") } ?: return
        val entries = files.map { AudioCacheEntry(it.name, it.length(), it.lastModified()) }
        val toDelete = AudioPrefetchCachePolicy.planEviction(entries, maxBytes(), protectedFileName)
        for (name in toDelete) {
            File(dir, name).delete()
        }
    }

    fun totalCacheBytes(context: Context): Long {
        val dir = cacheDir(context)
        val files = dir.listFiles { f -> f.isFile && (f.name.endsWith(".m4a") || f.name.endsWith(".tmp")) }
            ?: return 0L
        var sum = 0L
        for (f in files) sum += f.length()
        return sum
    }

    fun clearAllCache(context: Context): Long {
        val dir = cacheDir(context)
        val files = dir.listFiles() ?: return 0L
        var freed = 0L
        for (f in files) {
            if (f.name == protectedFileName) continue
            val len = f.length()
            if (f.delete()) freed += len
        }
        urlCache.clear()
        auUrlCache.clear()
        return freed
    }
}
