package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * BilibiliSponsorBlock 的**只读**接口封装。
 *
 * 这是 B 站版的 SponsorBlock：由观众手工标注「哪一段是恰饭广告 / 三连提醒 / 片头」，
 * 客户端查回来自己跳。上游现在是 BilibiliSponsorBlock/plugin（小电视空降助手）那一套，
 * 服务端是一个**多节点集群**，清单见 [SponsorBlockServers]（内置快照 + 社区目录 servers.v4.json）。
 * 与本项目无隶属关系，服务随时可能挂或改口径，所以调用方必须按「拿不到就是没有」处理
 * （[fetchSegments] 失败一律返回空表）。
 *
 * ## 为什么用哈希接口而不是 ?videoID=BV…
 *
 * 上游插件自己也走 GET /api/skipSegments/<sha256前缀>：把 BVID 做 SHA-256 取前几位当查询键，
 * 服务端因此**不知道你在看哪一个视频**（只能知道「某个前缀」）。直接传 BVID 等于是把观看记录明文交给第三方。
 * 代价是同一前缀会撞出**别的视频**的片段，必须按 videoID 过滤（见 [parseSegments]），这点已有单测。
 *
 * ## 取源：多节点 + 健康路由（26.12 起）
 *
 * 旧实现把根地址硬编码成一台（bsbsb.top），那台一死整个功能就静默失效——这就是本次改造的起因。
 * 现在：
 *
 * 1. 节点清单来自 [SponsorBlockServers]（内置 9 台 + 后台异步刷新），**永远非空**；
 * 2. [SponsorBlockRouter] 记每台的成功/失败，失败按 15 分钟→1 小时→6 小时→24 小时退避，
 *    到期用「恢复探测」逐步拉回；一次查询最多试 [MAX_ATTEMPTS] 台，总耗时封顶 [TOTAL_BUDGET_MS]；
 * 3. 单次响应分级见 [classify]：**2xx + 合法 JSON 数组 = 服务端正常工作**（空数组 = 这个视频没人标注），
 *    **404 = 这台节点有问题（换下一台）**，其余（5xx / 408 / 非 JSON / 网络异常）= 失败可重试。
 *
 * 这个分级是按新服务端的实际行为定的：新服务端**没有标注时返回 200 []，从不 404**，
 * 所以 404 只可能出现在「这台机器的 /api/skipSegments 路由坏了 / 被前置代理吞了」的场合。
 *
 * ## 网络客户端的硬约束
 *
 * **必须用本文件自己的 OkHttpClient**：util/NetWorkUtil.getOkHttpInstance() 挂着
 * CookieSaveInterceptor 和改 UA 的拦截器，拿它发第三方请求会把登录 Cookie 一起发给这些节点。
 * 同理 [CLIENT] 不挂任何拦截器、不跟随重定向，超时给得很短（这是锦上添花的服务，卡住播放起播是本末倒置）。
 *
 * ## 纯解析 + 纯判定
 *
 * [parseSegments] 只做「JSON → 原始片段」的机械翻译（含按 videoID 过滤），
 * 「哪些类别要跳、cid 对不对、时长靠不靠谱」全在 player/SponsorSkipPolicy 里，
 * 两者都是零 Android 依赖的纯函数，可以直接 JVM 单测。
 */
object SponsorBlockApi {

    private const val TAG = "SponsorBlockApi"

    /**
     * 查询键的哈希前缀长度（十六进制字符数）。
     *
     * 上游允许 4–32，插件取 4；这里取 **8**——新服务端实测 4/6/8/12/16/32 位前缀都能查到，
     * 8 位碰撞更少（4 位一次会带回同前缀别的视频，8 位几乎只回自己），请求量不变。
     */
    private const val HASH_PREFIX_LENGTH = 8

    /** 单次查询最多试几台节点。3 台 × 单台 9s 封顶，配合下面的总预算兜住最坏情况。 */
    private const val MAX_ATTEMPTS = SponsorBlockRouter.DEFAULT_MAX_ATTEMPTS

    /** 一次查询的总时间预算：超了就收手抛异常，让调用方按「这次没查到」去重试。 */
    private const val TOTAL_BUDGET_MS = 15_000L

    /** 上游要求带的调用方版本号，只用于统计来源，随便给个稳定值即可。 */
    private const val EXT_VERSION = "0.2.0"

    /**
     * origin 头。上游要求形如 chrome-extension://<32 位>，只做形态校验，
     * 所以这里用一个固定的伪扩展 ID，不暴露真实客户端信息。
     */
    private const val EXT_ORIGIN = "chrome-extension://rebiliclientsponsorblockwatch0"

    private val CLIENT by lazy {
        OkHttpClient.Builder()
            // 手机网络下首次 DNS + TLS 握手经常要 4s 以上；多节点重试时单台不该等太久，
            // 否则「第一台挂了」就把整个预算吃光
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(9, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    /** 节点路由：跨进程保留「上次哪台挂了」，冷启动不必先撞一次死节点。 */
    private val router = SponsorBlockRouter()

    private val routerLoaded = AtomicBoolean(false)

    /** 查询结果缓存（进程内，10 分钟）。 */
    private val cache = SponsorBlockSegmentCache()

    /**
     * 上游返回的一条原始片段（未做任何业务过滤）。
     *
     * 字段含义见上游 wiki 的 API.md：
     * @param cid 这条标注属于哪个 cid（分 P 标识；上游偶尔不给，此时为 0）
     * @param category 类别 id，如 sponsor / selfpromo / intro
     * @param actionType 动作类型：skip（跳过）/ mute（静音）/ full（整段视频标签）/ poi / chapter
     * @param fromSec 起点（秒）
     * @param toSec 终点（秒）；full 类型固定是 [0,0]
     * @param videoDuration 提交者当时看到的总时长（秒），用来判断「这条标注还是不是同一个版本」
     * @param votes 社区票数（正数=赞，负数=踩）
     * @param uuid 这条标注的**全局唯一 id**（上游 64 位十六进制）。投票、记录跳过、单条详情
     *   全要它，本地「这条不准」的忽略集也按它记——按区间记会在换源后错位。上游缺字段时为空串。
     * @param locked 是否被 VIP 锁定（锁定后普通用户不能投票/改动它自己的类别）
     * @param hidden 是否已被隐藏（票数太差被折叠，GET /searchSegments 之外拿不到，留作诊断）
     */
    data class RawSegment(
        val cid: Long,
        val category: String,
        val actionType: String,
        val fromSec: Double,
        val toSec: Double,
        val videoDuration: Double,
        val votes: Int,
        val uuid: String = "",
        val locked: Boolean = false,
        val hidden: Boolean = false,
    )

    /** 单次请求的结果分级（见类注释「取源」一节）。 */
    enum class ResponseKind {
        /** 2xx 且响应体是合法 JSON 数组：服务端正常，数组可以为空（= 这个视频没有标注）。 */
        DATA,

        /** 404：这台节点上这条路走不通，换一台。 */
        NOT_FOUND,

        /** 其余情况：5xx / 408 / 4xx / 非 JSON / 网络异常 / 空响应体——都值得换台或稍后重试。 */
        FAILURE,
    }

    /** 一次请求的原始结果，[detail] 只用于日志与异常信息。 */
    data class Attempt(
        val kind: ResponseKind,
        val body: String? = null,
        val detail: String = "",
    )

    /**
     * BVID → 查询键：SHA-256 十六进制小写，取前 [HASH_PREFIX_LENGTH] 位。
     *
     * 不是安全用途，只是「让服务端不知道视频号」，所以不做任何加盐/迭代（上游也是这么算的）。
     */
    fun hashPrefix(bvid: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bvid.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.substring(0, HASH_PREFIX_LENGTH)
    }

    private val HEX = "0123456789abcdef".toCharArray()

    /**
     * 查一个视频的片段表（**阻塞**，必须在后台线程调用）。
     *
     * 失败（网络错误、所有节点都不可用、JSON 坏掉）一律返回空表：对详情页胶囊这类「锦上添花」的调用方来说，
     * 「没有标注」和「查不到」应当是同一种结果——不标、不打扰。
     *
     * 播放页不要用这个：它需要区分「确实没有标注」与「这次没查到」，好安排重试，
     * 那边请用 [fetchSegmentsOrThrow] 并自己 catch。
     *
     * @param bvid B 站视频号，为空直接返回空表
     * @param cid 可选，用来只取这个分 P 的标注；传 0 表示不过滤
     */
    fun fetchSegments(bvid: String, cid: Long = 0L): List<RawSegment> = try {
        fetchSegmentsOrThrow(bvid, cid)
    } catch (e: Exception) {
        // 第三方服务，任何异常都不该影响播放（超时、证书、JSON 格式变更……）
        Logu.w(TAG, "查询异常: " + e.javaClass.simpleName + " " + e.message)
        emptyList()
    }

    /**
     * 与 [fetchSegments] 相同，但**把失败抛出来**，让调用方自己决定重试。
     *
     * 口径（26.12 按新服务端行为重定）：
     * - **所有节点都是 200 []**（或全部 404）→ 返回**空表**：这个视频确实没有标注，重试也没用；
     * - 至少一次走到失败（超时、5xx、非 JSON）且没拿到数据 → 抛异常：属于「这次没查到」，隔几秒重试有意义。
     *
     * 注意这里**不再把 404 当成「没有标注」**：新服务端在没有数据时返回 200 []，
     * 404 只说明这台节点这条路坏了，要换下一台——换成「全部 404 才算没有」，见上面第一条。
     *
     * @throws Exception 所有尝试都没拿到数据，且至少一次是真正的失败
     */
    fun fetchSegmentsOrThrow(bvid: String, cid: Long = 0L): List<RawSegment> {
        if (bvid.isEmpty()) return emptyList()

        // 1) 缓存：命中直接返回（含「这个视频没人标注」的空结果）
        cache.get(bvid)?.let { return filterByCid(it, cid) }

        ensureRouterLoaded()
        // 2) 清单过期就后台拉一次；本次仍用当前清单，不让目录服务器的慢拖住查询
        SponsorBlockServers.maybeRefreshAsync()

        val servers = SponsorBlockServers.cached()
        val attempts = router.candidates(servers, MAX_ATTEMPTS)
        if (attempts.isEmpty()) throw IllegalStateException("没有可用的服务端")

        val prefix = hashPrefix(bvid)
        val deadline = System.currentTimeMillis() + TOTAL_BUDGET_MS
        var sawNotFound = false
        var lastFailure: String? = null

        for ((index, address) in attempts.withIndex()) {
            if (index > 0 && System.currentTimeMillis() > deadline) {
                lastFailure = "预算耗尽"
                break
            }
            val attempt = attempt(address, prefix)
            when (attempt.kind) {
                ResponseKind.DATA -> {
                    router.recordSuccess(address)
                    persistRouterState()
                    if (index > 0) Logu.d(TAG, "自动切换节点 " + address)
                    val segments = parseSegments(attempt.body.orEmpty(), bvid)
                    cache.put(bvid, segments)
                    return filterByCid(segments, cid)
                }

                ResponseKind.NOT_FOUND -> {
                    // 新服务端不该 404：这台要么路由坏了、要么被前置代理吞了，换台并记它一次失败
                    sawNotFound = true
                    router.recordFailure(address, servers)
                    persistRouterState()
                }

                ResponseKind.FAILURE -> {
                    lastFailure = attempt.detail
                    router.recordFailure(address, servers)
                    persistRouterState()
                }
            }
        }

        // 全都明确说「没有」（且没有任何一次是硬失败）→ 就是没有；
        // 只要出现过一次硬失败，就按「这次没查到」抛出去，让调用方隔几秒重试
        if (sawNotFound && lastFailure == null) return emptyList()
        throw IllegalStateException(
            "查询失败（试了 " + attempts.size + " 台）: " + (lastFailure ?: "全部节点 404")
        )
    }

    /**
     * 把一次 HTTP 结果分级（纯函数，可直接单测）。
     *
     * @param code HTTP 状态码（网络层异常时调用方直接给 [ResponseKind.FAILURE]，不走这里）
     * @param body 响应体原文，可能为 null
     */
    fun classify(code: Int, body: String?): ResponseKind = when {
        code == 404 -> ResponseKind.NOT_FOUND
        code !in 200..299 -> ResponseKind.FAILURE
        body.isNullOrBlank() -> ResponseKind.FAILURE
        !isJsonArray(body) -> ResponseKind.FAILURE
        else -> ResponseKind.DATA
    }

    /** 响应体是不是一个合法 JSON 数组（200 但 body 是 HTML 时，这说明节点被反代换掉了）。 */
    fun isJsonArray(body: String): Boolean = try {
        JSONArray(body)
        true
    } catch (e: Exception) {
        false
    }

    /**
     * 把哈希接口的响应体解析成原始片段表（**纯函数**，可直接单测）。
     *
     * 响应形状是 [{videoID, segments:[{cid, category, actionType, segment:[from,to], …]}]]。
     * **同一前缀必然带回别的视频**（实测 d5c2 前缀一次回了 7 个 BVID），所以第一步就按
     * [bvid] 精确过滤（大小写不敏感，BVID 理论上只大写）。
     *
     * 这里只做结构翻译：不看类别是不是用户想跳的、不看 [RawSegment.actionType]、
     * 不看区间是否合理——那些是 player/SponsorSkipPolicy.buildSegments 的事。
     * 唯一顺手做的过滤是 cid（传了才做）：同一前缀里还混着同视频**别的分 P** 的片段。
     */
    fun parseSegments(body: String, bvid: String, cid: Long = 0L): List<RawSegment> {
        val array = try {
            JSONArray(body)
        } catch (e: Exception) {
            Logu.w(TAG, "响应不是 JSON 数组: " + e.message)
            return emptyList()
        }
        val out = ArrayList<RawSegment>()
        for (i in 0 until array.length()) {
            val video = array.optJSONObject(i) ?: continue
            if (!video.optString("videoID").equals(bvid, ignoreCase = true)) continue
            val segments = video.optJSONArray("segments") ?: continue
            for (j in 0 until segments.length()) {
                val obj = segments.optJSONObject(j) ?: continue
                val segment = parseSegment(obj) ?: continue
                if (cid > 0L && segment.cid > 0L && segment.cid != cid) continue
                out.add(segment)
            }
        }
        return out
    }

    /** 单条片段的结构翻译；字段缺失到无法还原区间时返回 null（跳过而不是造一条 0-0）。 */
    private fun parseSegment(obj: JSONObject): RawSegment? {
        val range = obj.optJSONArray("segment")
        if (range == null || range.length() < 2) return null
        val from = range.optDouble(0, Double.NaN)
        val to = range.optDouble(1, Double.NaN)
        if (from.isNaN() || to.isNaN()) return null
        return RawSegment(
            cid = obj.optString("cid").toLongOrNull() ?: 0L,
            category = obj.optString("category"),
            actionType = obj.optString("actionType", "skip"),
            fromSec = from,
            toSec = to,
            videoDuration = obj.optDouble("videoDuration", 0.0),
            votes = obj.optInt("votes", 0),
            // 上游这三种字段的大小写不统一（UUID 全大写、locked/hidden 小写），
            // 且 optString 对 null 会返回 "null" 字符串，所以都只在真给了的时候才取
            uuid = obj.optString("UUID").takeIf { it.isNotEmpty() && it != "null" }.orEmpty(),
            locked = flagOf(obj, "locked"),
            hidden = flagOf(obj, "hidden"),
        )
    }

    /** 上游的布尔位是 0/1 数字，个别版本给的是 true/false，两种都认。 */
    private fun flagOf(obj: JSONObject, key: String): Boolean =
        obj.optBoolean(key, false) || obj.optInt(key, 0) == 1

    /** 按 cid 过滤（缓存里存的是整份，读的时候再筛）；cid ≤ 0 不过滤。 */
    private fun filterByCid(segments: List<RawSegment>, cid: Long): List<RawSegment> =
        if (cid <= 0L) segments else segments.filter { it.cid <= 0L || it.cid == cid }

    /** 真的发一次 GET（单台节点），任何异常都收敛成 [Attempt]。 */
    private fun attempt(base: String, prefix: String): Attempt {
        val request = Request.Builder()
            .url(base + "/api/skipSegments/" + prefix)
            .header("origin", EXT_ORIGIN)
            .header("x-ext-version", EXT_VERSION)
            .get()
            .build()
        return try {
            CLIENT.newCall(request).execute().use { response ->
                val body = response.body()?.string()
                val kind = classify(response.code(), body)
                Attempt(kind, body, "HTTP " + response.code() + " @ " + base)
            }
        } catch (e: Exception) {
            Attempt(ResponseKind.FAILURE, null, e.javaClass.simpleName + " @ " + base + ": " + e.message)
        }
    }

    private fun ensureRouterLoaded() {
        if (!routerLoaded.compareAndSet(false, true)) return
        router.importState(
            SharedPreferencesUtil.getString(SettingsKeys.PLAYER_SPONSOR_BLOCK_ROUTER_STATE, null)
        )
    }

    private fun persistRouterState() {
        SharedPreferencesUtil.putString(SettingsKeys.PLAYER_SPONSOR_BLOCK_ROUTER_STATE, router.exportState())
    }
}
