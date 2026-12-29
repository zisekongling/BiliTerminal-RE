package com.RobinNotBad.BiliClient.util

import android.content.Context
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.FeedCacheDecision
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.NetworkQuality
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.security.MessageDigest

/**
 * 列表首屏短缓存与离线兜底的磁盘存储（零新依赖，兼容 API 19+）。
 *
 * 设计约束：
 * - 使用纯 `org.json.JSONObject` / `JSONArray` 读写，落盘在 `context.cacheDir/feed_cache`；
 * - **账号严格隔离**：键作用域只接受 `guest` 或 `mid_<正整数>`；有 `SESSDATA` 但 `mid <= 0` 时返回 `null` 并拒绝读写；
 * - **安全边界**：绝不把 Cookie / token / 凭据写入缓存；文件名仅由 SHA-256 hex 构成，避免路径穿越；
 * - **原子写入**：先写 `.tmp` 并 flush/close，再 `renameTo` 覆盖目标文件（失败立即清理 `.tmp`）；
 * - **容量控制**：单条缓存最多保留前 [MAX_ITEMS_PER_ENTRY] 条；总目录超 [MAX_TOTAL_BYTES] 或 [MAX_FILES] 个文件时按最后修改时间淘汰最老文件；
 * - **损坏自愈**：读取时遇到损坏 JSON、schema 版本不匹配或作用域不一致，自动删除该文件并静默返回 `null`。
 */
class FeedDiskCache(
    private val baseDir: File,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val maxStaleMs: Long = DEFAULT_MAX_STALE_MS,
    private val maxItemsPerEntry: Int = MAX_ITEMS_PER_ENTRY,
    private val maxTotalBytes: Long = MAX_TOTAL_BYTES,
    private val maxFiles: Int = MAX_FILES
) {

    /** 命中后的缓存结果。 */
    data class CacheEntry(
        val items: List<VideoCard>,
        val savedAtMs: Long,
        val decision: FeedCacheDecision
    )

    private val lock = Any()

    /**
     * 读取指定键与账号作用域下的首屏缓存。
     *
     * 仅当 [WeakNetworkPolicy.feedCacheDecision] 不是 [FeedCacheDecision.FETCH_ONLY] 时返回有效条目；
     * 在 `GOOD` 网络下若处于 `(ttlMs, maxStaleMs]` 区间会返回 `null`，但**不会**删除文件，
     * 以便后续切入弱网或离线时仍可兜底。
     */
    fun read(cacheKey: String, accountScope: String?, quality: NetworkQuality): CacheEntry? {
        if (!isValidCacheKey(cacheKey) || !isValidAccountScope(accountScope)) return null
        val scope = accountScope!!
        val target = File(baseDir, safeFileName(cacheKey, scope))
        synchronized(lock) {
            if (!target.isFile) return null
            val raw = try {
                readUtf8(target)
            } catch (_: Throwable) {
                deleteQuietly(target)
                return null
            }
            val root = try {
                JSONObject(raw)
            } catch (_: Throwable) {
                deleteQuietly(target)
                return null
            }

            if (root.optInt(FIELD_SCHEMA_VERSION, -1) != SCHEMA_VERSION) {
                deleteQuietly(target)
                return null
            }
            // 双重校验作用域与业务键，防止哈希碰撞或文件被错放导致串号。
            if (root.optString(FIELD_ACCOUNT_SCOPE, "") != scope ||
                root.optString(FIELD_CACHE_KEY, "") != cacheKey
            ) {
                deleteQuietly(target)
                return null
            }

            val savedAtMs = root.optLong(FIELD_SAVED_AT_MS, -1L)
            if (savedAtMs <= 0L) {
                deleteQuietly(target)
                return null
            }

            val ageMs = clock() - savedAtMs
            val decision = WeakNetworkPolicy.feedCacheDecision(ageMs, ttlMs, maxStaleMs, quality)
            if (decision == FeedCacheDecision.FETCH_ONLY) {
                if (maxStaleMs > 0L && ageMs > maxStaleMs) {
                    deleteQuietly(target)
                }
                return null
            }

            val array = root.optJSONArray(FIELD_ITEMS)
            if (array == null || array.length() == 0) {
                deleteQuietly(target)
                return null
            }

            val limit = if (maxItemsPerEntry > 0) minOf(array.length(), maxItemsPerEntry) else 0
            if (limit == 0) return null

            val items = ArrayList<VideoCard>(limit)
            for (i in 0 until limit) {
                val obj = array.optJSONObject(i)
                if (obj == null) {
                    deleteQuietly(target)
                    return null
                }
                items.add(videoCardFromJson(obj))
            }
            if (items.isEmpty()) {
                deleteQuietly(target)
                return null
            }
            return CacheEntry(items = items, savedAtMs = savedAtMs, decision = decision)
        }
    }

    /**
     * 原子写入指定键与账号作用域下的首屏缓存。
     *
     * @return 是否成功写入；参数不合法、列表为空或 IO 失败时静默返回 `false`。
     */
    fun write(cacheKey: String, accountScope: String?, items: List<VideoCard>): Boolean {
        if (!isValidCacheKey(cacheKey) || !isValidAccountScope(accountScope)) return false
        if (items.isEmpty() || maxItemsPerEntry <= 0) return false
        val scope = accountScope!!

        val payload = try {
            val count = minOf(items.size, maxItemsPerEntry)
            val array = JSONArray()
            for (i in 0 until count) {
                array.put(videoCardToJson(items[i]))
            }
            val nowMs = clock()
            JSONObject()
                .put(FIELD_SCHEMA_VERSION, SCHEMA_VERSION)
                .put(FIELD_CACHE_KEY, cacheKey)
                .put(FIELD_ACCOUNT_SCOPE, scope)
                .put(FIELD_SAVED_AT_MS, nowMs)
                .put(FIELD_ITEMS, array)
                .toString()
        } catch (_: Throwable) {
            return false
        }

        val fileName = safeFileName(cacheKey, scope)
        val target = File(baseDir, fileName)
        val tmp = File(baseDir, "$fileName$TMP_SUFFIX")

        synchronized(lock) {
            try {
                if (!baseDir.exists() && !baseDir.mkdirs()) {
                    return false
                }
                if (!baseDir.isDirectory) {
                    return false
                }
                writeUtf8(tmp, payload)
                if (!tmp.renameTo(target)) {
                    deleteQuietly(tmp)
                    return false
                }
                pruneLocked()
                return true
            } catch (_: Throwable) {
                deleteQuietly(tmp)
                return false
            }
        }
    }

    /** 按最后修改时间从旧到新淘汰超出文件数或总字节上限的缓存文件。 */
    private fun pruneLocked() {
        val children = baseDir.listFiles() ?: return
        val cacheFiles = ArrayList<File>(children.size)
        for (file in children) {
            if (file.isFile && file.name.endsWith(JSON_SUFFIX)) {
                cacheFiles.add(file)
            }
        }
        if (cacheFiles.isEmpty()) return

        var totalBytes = 0L
        for (file in cacheFiles) {
            totalBytes += file.length()
        }
        val needPruneByCount = maxFiles > 0 && cacheFiles.size > maxFiles
        val needPruneBySize = maxTotalBytes > 0L && totalBytes > maxTotalBytes
        if (!needPruneByCount && !needPruneBySize) return

        // 按修改时间升序排序（最老的先删）；时间相同时按文件名排序以保证结果确定。
        cacheFiles.sortWith(Comparator { a, b ->
            val cmp = a.lastModified().compareTo(b.lastModified())
            if (cmp != 0) cmp else a.name.compareTo(b.name)
        })

        var remainingFiles = cacheFiles.size
        for (file in cacheFiles) {
            val overCount = maxFiles > 0 && remainingFiles > maxFiles
            val overSize = maxTotalBytes > 0L && totalBytes > maxTotalBytes
            if (!overCount && !overSize) break
            val len = file.length()
            if (file.delete()) {
                remainingFiles--
                totalBytes -= len
            }
        }
    }

    private fun readUtf8(file: File): String {
        val bytes = file.readBytes()
        return String(bytes, Charsets.UTF_8)
    }

    private fun writeUtf8(file: File, content: String) {
        var stream: FileOutputStream? = null
        var writer: OutputStreamWriter? = null
        try {
            stream = FileOutputStream(file)
            writer = OutputStreamWriter(stream, Charsets.UTF_8)
            writer.write(content)
            writer.flush()
            try {
                stream.fd.sync()
            } catch (_: Throwable) {
                // 部分文件系统或测试环境不支持 fd.sync，不影响 renameTo 原子性。
            }
        } finally {
            try {
                writer?.close()
            } catch (_: Throwable) {
            }
            try {
                stream?.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun deleteQuietly(file: File) {
        try {
            if (file.exists()) {
                file.delete()
            }
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val CACHE_DIR_NAME = "feed_cache"
        const val SCHEMA_VERSION = 1

        /** 新鲜期：2 分钟。 */
        const val DEFAULT_TTL_MS = 2 * 60_000L

        /** 弱网/离线兜底期：6 小时。 */
        const val DEFAULT_MAX_STALE_MS = 6 * 60 * 60_000L

        /** 单条缓存最多保留的卡片数。 */
        const val MAX_ITEMS_PER_ENTRY = 40

        /** 缓存目录总字节数上限：2 MB。 */
        const val MAX_TOTAL_BYTES = 2L * 1024L * 1024L

        /** 缓存文件数上限。 */
        const val MAX_FILES = 20

        /** 常用页面缓存键。 */
        const val KEY_POPULAR = "popular"
        const val KEY_PRECIOUS = "precious"
        const val KEY_RANKING_ALL = "ranking_all"

        const val SCOPE_GUEST = "guest"
        private const val SCOPE_MID_PREFIX = "mid_"

        private const val JSON_SUFFIX = ".json"
        private const val TMP_SUFFIX = ".tmp"

        private const val FIELD_SCHEMA_VERSION = "schemaVersion"
        private const val FIELD_CACHE_KEY = "cacheKey"
        private const val FIELD_ACCOUNT_SCOPE = "accountScope"
        private const val FIELD_SAVED_AT_MS = "savedAtMs"
        private const val FIELD_ITEMS = "items"

        private val HEX_CHARS = charArrayOf(
            '0', '1', '2', '3', '4', '5', '6', '7',
            '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
        )
        private val CACHE_KEY_REGEX = Regex("^[a-zA-Z0-9_-]+$")
        private val MID_SCOPE_REGEX = Regex("^mid_[1-9][0-9]*$")

        @Volatile
        private var defaultInstance: FeedDiskCache? = null

        @Volatile
        private var defaultInstancePath: String? = null

        /** 获取应用默认缓存实例（位于 `context.cacheDir/feed_cache`）。 */
        @JvmStatic
        fun default(context: Context): FeedDiskCache {
            val dir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME)
            val path = dir.path
            val current = defaultInstance
            if (current != null && defaultInstancePath == path) {
                return current
            }
            return synchronized(this) {
                val again = defaultInstance
                if (again != null && defaultInstancePath == path) {
                    again
                } else {
                    FeedDiskCache(dir).also {
                        defaultInstance = it
                        defaultInstancePath = path
                    }
                }
            }
        }

        /**
         * 读取当前登录态对应的缓存账号作用域。
         *
         * 必须在后台线程或已初始化 SharedPreferences 后调用。
         */
        @JvmStatic
        fun currentAccountScope(): String? {
            return try {
                val cookies = SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, "")
                val mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
                resolveAccountScope(cookies, mid)
            } catch (_: Throwable) {
                null
            }
        }

        /**
         * 纯函数：根据 Cookie 与 mid 判定账号作用域。
         *
         * - 无 `SESSDATA`：未登录，返回 [SCOPE_GUEST]；
         * - 有 `SESSDATA` 且 `mid > 0`：返回 `"mid_$mid"`；
         * - 有 `SESSDATA` 但 `mid <= 0`：返回 `null`（宁可不缓存也绝不串号）。
         */
        @JvmStatic
        fun resolveAccountScope(cookies: String?, mid: Long): String? {
            val hasSess = hasSessData(cookies)
            return if (!hasSess) {
                SCOPE_GUEST
            } else if (mid > 0L) {
                "$SCOPE_MID_PREFIX$mid"
            } else {
                null
            }
        }

        /** 零依赖判断 Cookie 字符串中是否包含非空的 `SESSDATA`。 */
        private fun hasSessData(cookies: String?): Boolean {
            if (cookies.isNullOrEmpty()) return false
            val prefix = "SESSDATA="
            val parts = cookies.split(';')
            for (part in parts) {
                val item = part.trim()
                if (item.startsWith(prefix)) {
                    return item.substring(prefix.length).trim().isNotEmpty()
                }
            }
            return false
        }

        /** 校验业务缓存键是否仅包含安全字符。 */
        @JvmStatic
        fun isValidCacheKey(cacheKey: String?): Boolean {
            return !cacheKey.isNullOrEmpty() && CACHE_KEY_REGEX.matches(cacheKey)
        }

        /** 校验账号作用域是否为 `guest` 或合法的 `mid_<正整数>`。 */
        @JvmStatic
        fun isValidAccountScope(accountScope: String?): Boolean {
            if (accountScope.isNullOrEmpty()) return false
            return accountScope == SCOPE_GUEST || MID_SCOPE_REGEX.matches(accountScope)
        }

        /** 由账号作用域与业务键计算安全文件名（仅 SHA-256 小写十六进制 + `.json`）。 */
        @JvmStatic
        fun safeFileName(cacheKey: String, accountScope: String): String {
            return sha256Hex("$accountScope::$cacheKey") + JSON_SUFFIX
        }

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest(input.toByteArray(Charsets.UTF_8))
            val out = CharArray(bytes.size * 2)
            for (i in bytes.indices) {
                val v = bytes[i].toInt() and 0xFF
                out[i * 2] = HEX_CHARS[v ushr 4]
                out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
            }
            return String(out)
        }

        /**
         * 将 [VideoCard] 全部字段序列化为 [JSONObject]。
         *
         * 不含任何凭据字段；字符串为 `null` 时写入 `JSONObject.NULL`，以便反序列化时与缺省字段区分。
         */
        @JvmStatic
        fun videoCardToJson(card: VideoCard): JSONObject {
            val obj = JSONObject()
            putNullableString(obj, "title", card.title)
            putNullableString(obj, "upName", card.upName)
            putNullableString(obj, "view", card.view)
            putNullableString(obj, "cover", card.cover)
            putNullableString(obj, "type", card.type)
            obj.put("aid", card.aid)
            putNullableString(obj, "bvid", card.bvid)
            obj.put("cid", card.cid)
            obj.put("viewAt", card.viewAt)
            obj.put("epid", card.epid)
            obj.put("progress", card.progress)
            obj.put("duration", card.duration)
            obj.put("favType", card.favType)
            putNullableString(obj, "trackId", card.trackId)
            obj.put("upMid", card.upMid)
            obj.put("created", card.created)
            obj.put("watchedCount", card.watchedCount)
            return obj
        }

        /**
         * 从 [JSONObject] 反序列化 [VideoCard] 全部字段。
         */
        @JvmStatic
        fun videoCardFromJson(obj: JSONObject): VideoCard {
            val card = VideoCard()
            card.title = optNullableString(obj, "title")
            card.upName = optNullableString(obj, "upName")
            card.view = optNullableString(obj, "view")
            card.cover = optNullableString(obj, "cover")
            card.type = if (obj.has("type")) optNullableString(obj, "type") else "video"
            card.aid = obj.optLong("aid", 0L)
            card.bvid = optNullableString(obj, "bvid")
            card.cid = obj.optLong("cid", 0L)
            card.viewAt = obj.optLong("viewAt", 0L)
            card.epid = obj.optLong("epid", 0L)
            card.progress = obj.optInt("progress", 0)
            card.duration = obj.optLong("duration", 0L)
            card.favType = obj.optInt("favType", 2)
            card.trackId = if (obj.has("trackId")) optNullableString(obj, "trackId") else ""
            card.upMid = obj.optLong("upMid", 0L)
            card.created = obj.optLong("created", 0L)
            card.watchedCount = obj.optInt("watchedCount", 0)
            return card
        }

        private fun putNullableString(obj: JSONObject, key: String, value: String?) {
            if (value != null) {
                obj.put(key, value)
            } else {
                obj.put(key, JSONObject.NULL)
            }
        }

        private fun optNullableString(obj: JSONObject, key: String): String? {
            return if (!obj.has(key) || obj.isNull(key)) null else obj.optString(key, "")
        }
    }
}
