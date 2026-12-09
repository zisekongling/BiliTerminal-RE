package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * BilibiliSponsorBlock 的**服务端清单**：内置快照 + 社区目录（servers.v4.json）在线更新。
 *
 * ## 为什么要这张清单
 *
 * 26.12 之前这里硬编码了一个根地址（`bsbsb.top`），那个域名死了之后整个功能静默失效。
 * 现在的上游本身就是一个多节点集群：每台都是同一份数据的完整副本（有的直连、有的反向代理上游），
 * 挂了换一台就行。清单由社区维护在
 * [CATALOG_URL]（schema 见上游 server_list 仓库），所以这里做两件事：
 *
 * 1. **内置一份快照**（[BUILT_IN]，取自 servers.v4.json 的 2026-12 版本）：首次启动、离线、
 *    目录服务器自己也挂了的时候，功能照样能用——这一条是硬要求，见类尾部的说明；
 * 2. **异步刷新**（[maybeRefreshAsync]）：过了 [REFRESH_INTERVAL_MS] 就在后台拉一次目录，
 *    成功则覆盖本地缓存，失败则保留旧清单并隔 [RETRY_INTERVAL_MS] 再试。
 *
 * ## 只认 https
 *
 * 目录里的地址必须是不带账号、不带 query/fragment 的 https 根地址：查询会把
 * 「某个视频的哈希前缀」发过去，明文 http 等于把这份相关性摊在路上（项目安全红线也是只走 https）。
 * 不符合的条目整条丢掉，而不是"降级成 http 再用"。
 *
 * ## 清单太小就不采信
 *
 * 目录要是被换成了半截数据（只有 1 台），采信它就等于把可用性压到单点。少于
 * [MIN_CATALOG_SIZE] 台的目录按"解析失败"处理，继续用旧清单 / 内置快照。
 */
object SponsorBlockServers {

    private const val TAG = "SponsorBlockServers"

    /** 社区目录（上游插件里叫 COMMUNITY_SERVER_CONFIG_URL）。 */
    const val CATALOG_URL = "https://nkbe.top/bilisponsorblock/servers.v4.json"

    /** 目录体积上限：正常约 3 KB，给到 64 KB 与上游插件一致，防止被灌一个大文件卡住。 */
    private const val MAX_CATALOG_BYTES = 64 * 1024

    /** 目录刷新间隔：12 小时。节点变动不频繁，频繁拉只会给目录服务器添麻烦。 */
    const val REFRESH_INTERVAL_MS = 12 * 60 * 60 * 1000L

    /** 拉取失败后的重试间隔。 */
    private const val RETRY_INTERVAL_MS = 30 * 60 * 1000L

    /** 采信一份目录所需的最少节点数（见类注释）。 */
    private const val MIN_CATALOG_SIZE = 3

    /**
     * 内置快照（servers.v4.json，updatedAt 2026-12-07）：**primary 在前、mirror 在后**，
     * 与上游插件的排序口径一致——先试官方主节点，镜像依次兜底。
     *
     * 这里保留的是「地址」而不是完整元数据（region / provider / mode）：客户端只做只读查询，
     * 用不上 region 展示和 read-write 区分，多存一份就要多同步一份。
     */
    val BUILT_IN: List<String> = listOf(
        // primary：两个主节点，数据写入方，最全最新
        "https://bsb.prts.cc",
        "https://bsb.mugendaimewtype.com",
        // mirror：各地区的只读副本 / 反代
        "https://120-25-171-215.sslip.io",
        "https://bsb.958008.xyz",
        "https://bsb.nekoha149.dpdns.org",
        "https://bsb.yqu.moe",
        "https://bsb.9612306.xyz",
        "https://eo.bsb.9612306.xyz",
        "https://bsb.nkbe.top",
    )

    private val refreshing = AtomicBoolean(false)

    /** 专门用来拉目录的客户端：短超时、跟随重定向（目录站可能 302 到别处）、不挂任何拦截器。 */
    private val CLIENT by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 当前可用的服务端地址清单（**不联网**，直接读缓存）。
     *
     * 顺序即优先级：先来的先试。缓存脏了/为空就回落到 [BUILT_IN]，
     * 因此这个方法永远返回非空列表（除非内置快照被改成空表，单测钉住了这一点）。
     */
    fun cached(): List<String> =
        chooseCached(SharedPreferencesUtil.getString(SettingsKeys.PLAYER_SPONSOR_BLOCK_SERVERS_CACHE, null))

    /**
     * 从"缓存的清单文本"里挑出这次要用的清单（**纯函数**，可直接单测）。
     *
     * 缓存少了 [MIN_CATALOG_SIZE] 台就不采信——宁可回到内置快照，也不要让"只解析出 1 台"这种
     * 半坏结果把余下的选择余地砍掉（这是"永不空列表"承诺的落点）。
     */
    fun chooseCached(stored: String?): List<String> {
        val parsed = parseAddressList(stored)
        return if (parsed.size >= MIN_CATALOG_SIZE) parsed else BUILT_IN
    }

    /** 把一行一个地址的缓存文本解析成地址表（纯函数：脏条目逐条丢弃，不整份作废）。 */
    fun parseAddressList(stored: String?): List<String> {
        if (stored.isNullOrBlank()) return emptyList()
        return stored.split('\n')
            .mapNotNull { normalizeServerUrl(it) }
            .distinct()
    }

    /**
     * 解析 servers.v4.json（纯函数，可直接单测）。
     *
     * 兼容上游插件认的几种形状，因为目录服务是社区的、不能假设它永远是 v4 的对象形式：
     * - 标准：[{schemaVersion, servers:[{url, role, …}]}]
     * - 裸数组：同 servers
     * - 老式：{primary:[url…], mirrors:[url…]}
     * - 另一种老式：{nodes:[{address}], data:{nodes:[…]}}
     *
     * 排序规则：**primary 全部排在 mirror 前面**，同类里保持目录原顺序（社区按可用性排的），
     * 最后按出现顺序去重。返回空表表示"这份目录不可用"，调用方应当保留旧清单。
     */
    fun parseCatalog(body: String): List<String> {
        val text = body.trim()
        if (text.isEmpty()) return emptyList()
        val primaries = ArrayList<String>()
        val mirrors = ArrayList<String>()
        try {
            when {
                text.startsWith("[") -> collectServers(JSONArray(text), primaries, mirrors)
                text.startsWith("{") -> {
                    val root = JSONObject(text)
                    val servers = root.optJSONArray("servers")
                    val nodes = root.optJSONArray("nodes") ?: root.optJSONObject("data")?.optJSONArray("nodes")
                    when {
                        servers != null -> collectServers(servers, primaries, mirrors)
                        nodes != null -> collectServers(nodes, primaries, mirrors)
                        else -> {
                            collectStrings(root.optJSONArray("primary"), primaries)
                            collectStrings(root.optJSONArray("mirrors"), mirrors)
                        }
                    }
                }
                else -> return emptyList()
            }
        } catch (e: Exception) {
            Logu.w(TAG, "服务端目录解析失败: " + e.message)
            return emptyList()
        }
        if (primaries.isEmpty() && mirrors.isEmpty()) return emptyList()
        // primary 优先；addAll 到 LinkedHashMap 保序去重，重复地址以第一次出现的位置为准
        val merged = LinkedHashMap<String, Unit>(primaries.size + mirrors.size)
        primaries.forEach { merged[it] = Unit }
        mirrors.forEach { merged[it] = Unit }
        return merged.keys.toList()
    }

    private fun collectServers(array: JSONArray, primaries: MutableList<String>, mirrors: MutableList<String>) {
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i)
            if (item == null) {
                // 裸字符串数组（少数第三方镜像给的就是 ["https://…"]）
                normalizeServerUrl(array.optString(i))?.let { mirrors.add(it) }
                continue
            }
            val raw = item.optString("url").ifEmpty { item.optString("address") }.ifEmpty { item.optString("host") }
            val url = normalizeServerUrl(raw) ?: continue
            if (item.optString("role").trim().equals("primary", ignoreCase = true)) {
                primaries.add(url)
            } else {
                // role 缺失或未知一律按镜像处理：不抢占主节点优先级，但照样可用
                mirrors.add(url)
            }
        }
    }

    private fun collectStrings(array: JSONArray?, into: MutableList<String>) {
        if (array == null) return
        for (i in 0 until array.length()) {
            val item = array.opt(i)
            val raw = when (item) {
                is String -> item
                is JSONObject -> item.optString("url").ifEmpty { item.optString("address") }
                else -> ""
            }
            normalizeServerUrl(raw)?.let { into.add(it) }
        }
    }

    /**
     * 规范化单个服务端地址（纯函数）：必须是无凭据、无 query/fragment、带主机的 https 根地址；
     * 尾部斜杠一律去掉，好让调用方直接拼 `/api/skipSegments/<前缀>`。
     *
     * 不合法返回 null（调用方丢弃该条目，而不是把 http 地址"修一修"继续用）。
     */
    fun normalizeServerUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val text = raw.trim()
        if (text.length > 2048) return null
        if (!text.startsWith("https://", ignoreCase = true)) return null
        val uri = try {
            URI(text)
        } catch (e: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (!uri.userInfo.isNullOrEmpty()) return null
        if (uri.rawQuery != null || uri.rawFragment != null) return null
        val host = uri.host ?: return null
        if (host.isEmpty()) return null
        val port = if (uri.port > 0) ":" + uri.port else ""
        val path = uri.path.orEmpty().trimEnd('/')
        return "https://" + host + port + path
    }

    /**
     * 到点了就在后台拉一次目录（**不阻塞调用方**）。
     *
     * 由 [SponsorBlockApi] 每次查询顺手调用：本次查询用的是**当前**清单（缓存/内置），
     * 新清单一律下次生效——这样目录服务器慢或挂着都不会拖慢「查这个视频的广告片段」这件事。
     */
    fun maybeRefreshAsync() {
        val now = System.currentTimeMillis()
        val checkedAt = SharedPreferencesUtil.getLong(SettingsKeys.PLAYER_SPONSOR_BLOCK_SERVERS_CHECKED_AT, 0L)
        val updatedAt = SharedPreferencesUtil.getLong(SettingsKeys.PLAYER_SPONSOR_BLOCK_SERVERS_UPDATED_AT, 0L)
        // 上次成功过就按 12 小时；上次失败/没拉过就按 30 分钟（避免每查一个视频都去敲目录站）
        val interval = if (updatedAt > 0L) REFRESH_INTERVAL_MS else RETRY_INTERVAL_MS
        if (checkedAt > 0L && now - checkedAt < interval) return
        if (!refreshing.compareAndSet(false, true)) return
        CenterThreadPool.run {
            try {
                refreshNow()
            } finally {
                refreshing.set(false)
            }
        }
    }

    /**
     * 同步拉一次目录（**阻塞**，只能在后台线程调用）：成功则覆盖缓存并返回新清单，
     * 失败则保留旧清单。返回的是"现在拿来用"的清单，永远非空。
     */
    fun refreshNow(): List<String> {
        val startedAt = System.currentTimeMillis()
        SharedPreferencesUtil.putLong(SettingsKeys.PLAYER_SPONSOR_BLOCK_SERVERS_CHECKED_AT, startedAt)
        val parsed = try {
            parseCatalog(downloadCatalog())
        } catch (e: Exception) {
            Logu.w(TAG, "服务端目录拉取失败: " + e.javaClass.simpleName + " " + e.message)
            emptyList()
        }
        if (parsed.size < MIN_CATALOG_SIZE) {
            Logu.w(TAG, "服务端目录不可用（" + parsed.size + " 台），保留现有清单")
            return cached()
        }
        SharedPreferencesUtil.putString(SettingsKeys.PLAYER_SPONSOR_BLOCK_SERVERS_CACHE, parsed.joinToString("\n"))
        SharedPreferencesUtil.putLong(SettingsKeys.PLAYER_SPONSOR_BLOCK_SERVERS_UPDATED_AT, startedAt)
        Logu.i(TAG, "服务端目录已更新：" + parsed.size + " 台")
        return parsed
    }

    private fun downloadCatalog(): String {
        val request = Request.Builder().url(CATALOG_URL).get().build()
        CLIENT.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP " + response.code())
            val source = response.body()?.source() ?: throw IllegalStateException("响应体为空")
            val bytes = source.readByteArray(MAX_CATALOG_BYTES.toLong() + 1)
            if (bytes.size > MAX_CATALOG_BYTES) throw IllegalStateException("目录体积超限")
            return String(bytes, Charsets.UTF_8)
        }
    }
}
