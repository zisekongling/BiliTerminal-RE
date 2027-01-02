package com.RobinNotBad.BiliClient.util

import java.net.URLDecoder
import java.util.Locale

/**
 * 外部链接 → 站内目标 的**纯路由判定**。
 *
 * 26.11.29 之前这套判定散在两处：[com.RobinNotBad.BiliClient.activity.GetIntentActivity] 自己 switch
 * 自定义 scheme 的 host，[LinkUrlUtil] 自己从 URL 里抠最后一段路径。两边规则各写一遍，于是
 * `bilibili://video/BV1xx` 在深链入口被当成「不是纯数字」挡掉、`space.bilibili.com/123/video`
 * 因为「取最后一段」拿到 `UIDvideo` 而永远打不开——代码里有分支，用户点进去啥也没有。
 *
 * 这里把「这个 URL 指向哪个目标」收敛成一个**不碰 Android API** 的纯函数：
 * 不读 Context、不 startActivity、不碰 android.net.Uri（后者在 JVM 单测里是抛异常的空壳），
 * 所以每条规则都能被 DeepLinkRouteTest 覆盖，执行部分交给 DeepLinkDispatcher。
 */
object DeepLinkRoute {

    /** 站内目标。纯数据类，Dispatcher 负责把它变成一个 Intent。 */
    sealed class Target {
        /** 视频：aid 与 bvid 至少有一个。 */
        data class Video(val aid: Long = 0L, val bvid: String? = null) : Target()

        /** 分享评论的公开标识；旧客户端仍可把该 HTTPS 链接当成普通视频地址。 */
        data class VideoComment(val aid: Long, val root: Long, val rpid: Long) : Target() {
            init { require(aid > 0 && root > 0 && rpid > 0) }
            val url: String get() = "https://www.bilibili.com/video/av$aid/?bt_root=$root&bt_rpid=$rpid"

            fun matches(oid: Long, replyRoot: Long, replyId: Long): Boolean =
                oid == aid && replyId == rpid &&
                    (if (replyRoot == 0L) replyId else replyRoot) == root
        }

        /** 专栏（read/cv123）。 */
        data class Article(val cvid: Long) : Target()

        /** 图文动态（opus/123）。 */
        data class Opus(val id: Long) : Target()

        /**
         * 动态详情（t.bilibili.com/123、bilibili.com/dynamic/123，反馈 #478）。
         *
         * 与 [Opus] 分开是因为落点不同：opus 直接开 OpusInfoActivity，而动态要先按 opus id 取一次
         * 数据，老式动态还要在 OpusInfoActivity 里再转一次 DynamicInfoActivity——所以分派侧统一走
         * TerminalContext.enterDynamicDetailPage，两种动态都能落。
         */
        data class Dynamic(val id: Long) : Target()

        /** 直播间。 */
        data class Live(val roomId: Long) : Target()

        /**
         * 番剧。三者至少有一个非 0：
         * - media_id（`/bangumi/media/md123`、短链解析结果）可直接开详情页；
         * - epid（`/bangumi/play/ep123`）由番剧页自己反查 media_id；
         * - season_id（`/bangumi/play/ss123`）要发一次请求换 media_id，反查在 Dispatcher 里做
         *   （纯函数不联网）。
         */
        data class Bangumi(val mediaId: Long = 0L, val seasonId: Long = 0L, val epid: Long = 0L) : Target()

        /** 用户空间。 */
        data class Space(val mid: Long) : Target()

        /** 站内搜索。 */
        data class Search(val keyword: String) : Target()

        /** 竖屏短视频（story/<id>）。 */
        data class Story(val id: Long) : Target()

        /** 音频区曲目（`/audio/au<sid>`、`bilibili://music/detail/<sid>`）。 */
        data class Audio(val sid: Long) : Target()

        /** 短链：真实目标要跟随一次 3xx 才知道，交给 Dispatcher 发请求。 */
        data class ShortLink(val url: String) : Target()

        /** 无参数直达的页面。 */
        data class Page(val page: PageId) : Target()

        /**
         * 创作玩具（toy）。两种路径都落在同一个 H5 应用上：
         * - `/toy/<slug>/index.html`：单个玩具的详情 / 启动页，列表项给的地址就是它；
         * - `/btoy/...`：广场、我的收藏、搜索这些总览页。
         *
         * 这里只带原始 URL 下去，不拆 slug：详情页要拿整条链接去开实例，多解析一层只会多一个出错点。
         */
        data class Toy(val url: String) : Target()
    }

    /** [Target.Page] 能直达的站内页面。 */
    enum class PageId {
        /** 历史记录（`bilibili://history`）。 */
        HISTORY,

        /** 稍后再看（`bilibili://main/playset/watch-later`）。 */
        WATCH_LATER,

        /** 消息中心（`bilibili://im`）。私信对端要 mid，只有链接没 mid 时只能落到消息中心。 */
        MESSAGE
    }

    /**
     * 解析一条外部链接。
     *
     * @param rawUrl 完整 URL；不带 scheme 的（`b23.tv/xxx`）按 https 补全
     * @return 识别出的目标；`null` = 这不是一个我们能打开的站内链接
     */
    fun resolve(rawUrl: String?): Target? {
        val parsed = parse(rawUrl) ?: return null
        return when (parsed.scheme) {
            DeepLinkPolicy.CUSTOM_SCHEME -> resolveCustomScheme(parsed)
            "http", "https" -> resolveWeb(parsed)
            else -> null
        }
    }

    // ------------------------------ 自定义 scheme ------------------------------

    /** `bilibili://<首段>/<其余段>`：authority 那一层就是路径首段。 */
    private fun resolveCustomScheme(parsed: Parsed): Target? {
        val segments = segmentsOf(parsed.path)
        if (segments.isEmpty()) return null
        val first = segments[0].lowercase(Locale.ROOT)
        val second = segments.getOrNull(1)
        val third = segments.getOrNull(2)

        return when (first) {
            // 官方 H5 在 App 内跳站内页面一律包一层 bilibili://browser?url=<encode>，
            // 不拆这层的话，从官方网页分享出来的链接到了这里全是「不支持」。
            // 拆开后仍走同一套白名单与路由，等于没放宽任何东西。
            "browser" -> unwrapBrowser(parsed)

            // 官方既发 video/<aid> 也发 video/BV…，两种都要认
            "video" -> when {
                second == null -> null
                second.startsWith("BV", ignoreCase = true) -> Target.Video(bvid = second)
                else -> second.toLongOrNull()?.takeIf { it > 0 }?.let { Target.Video(aid = it) }
            }

            "article" -> positiveLong(second)?.let { Target.Article(it) }

            // bilibili://opus/detail/123 与 bilibili://opus/123 两种写法都在用
            "opus" -> {
                val idSegment = if (second.equals("detail", ignoreCase = true)) third else second
                positiveLong(idSegment)?.let { Target.Opus(it) }
            }

            "live" -> positiveLong(second)?.let { Target.Live(it) }

            "bangumi" -> when (second?.lowercase(Locale.ROOT)) {
                "season" -> positiveLong(third)?.let { Target.Bangumi(seasonId = it) }
                "ep" -> positiveLong(third)?.let { Target.Bangumi(epid = it) }
                null -> null
                else -> positiveLong(second)?.let { Target.Bangumi(seasonId = it) }
            }

            "space" -> positiveLong(second)?.let { Target.Space(it) }

            "story" -> positiveLong(second)?.let { Target.Story(it) }

            // 音频区：官方分享链接是 bilibili://music/detail/<sid>，也兼容 audio/au<sid>
            "music", "audio" -> when {
                second.equals("detail", ignoreCase = true) ->
                    positiveLong(third)?.let { Target.Audio(it) }
                second?.startsWith("au", ignoreCase = true) == true ->
                    positiveLong(second.substring(2))?.let { Target.Audio(it) }
                else -> positiveLong(second)?.let { Target.Audio(it) }
            }

            // bilibili://search?keyword=xx 与 bilibili://search/xx 两种
            "search" -> {
                val keyword = queryParam(parsed.query, "keyword")
                    ?.let(::decode)
                    ?.takeIf { it.isNotEmpty() }
                    ?: second?.takeIf { it.isNotEmpty() }
                keyword?.let { Target.Search(it) }
            }

            // 话题：tag id 与 topic_id 不是一套 id（反查实测不可行，见
            // LinkUrlUtil.parseTopicSearchKeyword 注释），只有「名字形态」的段能落到搜索；
            // 纯数字 tag id 明确不支持，交给调用方提示。
            "tag" -> second?.takeIf { it.isNotEmpty() && it.toLongOrNull() == null }
                ?.let { Target.Search("#" + decode(it)) }

            "history" -> Target.Page(PageId.HISTORY)

            "main" -> if (second.equals("playset", ignoreCase = true) &&
                third?.replace("-", "")?.equals("watchlater", ignoreCase = true) == true
            ) Target.Page(PageId.WATCH_LATER) else null

            "im", "message" -> Target.Page(PageId.MESSAGE)

            else -> null
        }
    }

    // ------------------------------ http(s) ------------------------------

    private fun resolveWeb(parsed: Parsed): Target? {
        val host = parsed.host
        if (host.isEmpty()) return null

        if (host in DeepLinkPolicy.SHORT_LINK_HOSTS) {
            return Target.ShortLink(normalizeUrl(parsed))
        }
        // 玩具实例域：只认 /toy/<slug>/… 这一种路径。这个域上不存在视频页、直播间，
        // 但链接是外部给的，别让 /video/BV… 之类蹭进来落到别的详情页。
        if (DeepLinkPolicy.isToyHost(host)) {
            val segments = segmentsOf(parsed.path)
            val isToyPath = segments.firstOrNull()?.equals("toy", ignoreCase = true) == true
            val slug = segments.getOrNull(1)
            return if (isToyPath && !slug.isNullOrEmpty()) Target.Toy(fullUrl(parsed)) else null
        }
        if (!isBilibiliWebHost(host)) return null

        return when (host) {
            "space.bilibili.com" -> {
                // 只有首段是 mid 才有意义：/123/video、/123/dynamic 这类子路径以前被「取最后一段」
                // 判成 UIDvideo 而全部失败；这里改成只看首段，子路径忽略（目标是同一个用户的首页）。
                positiveLong(segmentsOf(parsed.path).firstOrNull())?.let { Target.Space(it) }
            }

            "live.bilibili.com" -> {
                // 官方规则是 live.bilibili.com/.*，首段即房间号
                positiveLong(segmentsOf(parsed.path).firstOrNull())?.let { Target.Live(it) }
            }

            // t.bilibili.com/<动态 id>：动态的分享短域名，也常在短链 Location 里出现。
            // 这个域上地址就只有 id 一段，路径再花哨也只认首段的数字。
            "t.bilibili.com" -> positiveLong(segmentsOf(parsed.path).firstOrNull())
                ?.let { Target.Dynamic(it) }

            "search.bilibili.com" -> queryParam(parsed.query, "keyword")
                ?.let(::decode)
                ?.takeIf { it.isNotEmpty() }
                ?.let { Target.Search(it) }

            else -> resolveMainSitePath(parsed, segmentsOf(parsed.path))
        }
    }

    /** www / m / 裸域 bilibili.com 的路径规则。 */
    private fun resolveMainSitePath(parsed: Parsed, rawSegments: List<String>): Target? {
        // /mobile/video/BV… 这种带 mobile 前缀的，把前缀剥掉按同一套规则走
        val segments = if (rawSegments.firstOrNull()?.equals("mobile", ignoreCase = true) == true) {
            rawSegments.drop(1)
        } else {
            rawSegments
        }
        if (segments.isEmpty()) return null

        val second = segments.getOrNull(1)
        return when (segments[0].lowercase(Locale.ROOT)) {
            // 玩具详情页：/toy/<slug>/index.html，slug 必填（/toy/ 本身不是一个页面）
            "toy" -> second
                ?.takeIf { it.isNotEmpty() && it.toLongOrNull() == null }
                ?.let { Target.Toy(fullUrl(parsed)) }

            // 玩具广场那一套 H5：/btoy/square/、/btoy/square/mine?tab=fav、/btoy/search?keyword=…
            // 子路径由页面自己处理，这里只认到「是不是 btoy」。
            "btoy" -> Target.Toy(fullUrl(parsed))

            "video" -> when {
                second == null -> null
                second.startsWith("BV", ignoreCase = true) -> Target.Video(bvid = second)
                second.startsWith("av", ignoreCase = true) ->
                    second.substring(2).toLongOrNull()?.takeIf { it > 0 }?.let { aid ->
                        // 仅认本项目生成的主站 HTTPS 分享参数；非法/重复参数按普通视频处理。
                        val root = uniquePositiveParam(parsed.query, "bt_root")
                        val rpid = uniquePositiveParam(parsed.query, "bt_rpid")
                        if (parsed.scheme == "https" && parsed.host == "www.bilibili.com" &&
                            segments.size == 2 && root != null && rpid != null)
                            Target.VideoComment(aid, root, rpid)
                        else Target.Video(aid = aid)
                    }
                else -> null
            }

            // 音频区网页：www.bilibili.com/audio/au123、m.bilibili.com/audio/au123
            "audio" -> second
                ?.takeIf { it.startsWith("au", ignoreCase = true) }
                ?.substring(2)
                ?.toLongOrNull()
                ?.takeIf { it > 0 }
                ?.let { Target.Audio(it) }

            // /read/cv123、/read/mobile/123 都按专栏处理
            "read" -> {
                val last = segments.lastOrNull()
                val number = if (last != null && last.startsWith("cv", ignoreCase = true)) {
                    last.substring(2)
                } else {
                    last
                }
                number?.toLongOrNull()?.takeIf { it > 0 }?.let { Target.Article(it) }
            }

            "opus" -> positiveLong(segments.lastOrNull())?.let { Target.Opus(it) }

            "bangumi" -> when (second?.lowercase(Locale.ROOT)) {
                "play" -> {
                    val (kind, value) = splitIdPrefix(segments.getOrNull(2) ?: return null)
                    when (kind) {
                        "ep" -> value?.let { Target.Bangumi(epid = it) }
                        // ss 是季链接：季号要换成 media_id 才能开详情页
                        "ss", "season" -> value?.let { Target.Bangumi(seasonId = it) }
                        else -> null
                    }
                }

                // /bangumi/media/md28228397
                "media" -> splitIdPrefix(segments.getOrNull(2) ?: return null).second
                    ?.let { Target.Bangumi(mediaId = it) }

                else -> null
            }

            "story" -> positiveLong(second)?.let { Target.Story(it) }

            // /dynamic/123 与 /mobile/dynamic/123（mobile 前缀上面已剥掉）
            "dynamic" -> positiveLong(second)?.let { Target.Dynamic(it) }

            else -> null
        }
    }

    // ------------------------------ 工具 ------------------------------

    private fun positiveLong(value: String?): Long? =
        value?.toLongOrNull()?.takeIf { it > 0 }

    /** 形如 `ep123` / `ss123` / `md28228397` 的段拆成 (`ep`, 123)。 */
    private fun splitIdPrefix(segment: String): Pair<String, Long?> {
        val letters = segment.takeWhile { it.isLetter() }.lowercase(Locale.ROOT)
        val number = segment.drop(letters.length).toLongOrNull()
        return letters to number
    }

    /** 与 [DeepLinkPolicy] 的白名单保持同一套判定，避免「放行了却路由不出来」的分叉。 */
    private fun isBilibiliWebHost(host: String): Boolean =
        host == "bilibili.com" || host.endsWith(".bilibili.com")

    private fun segmentsOf(path: String): List<String> =
        path.split('/').filter { it.isNotEmpty() }

    private fun uniquePositiveParam(query: String, name: String): Long? {
        val values = query.split('&').filter { it.substringBefore('=') == name }
        val value = values.singleOrNull()?.substringAfter('=', "") ?: return null
        if (value.isEmpty() || value.any { it !in '0'..'9' }) return null
        return positiveLong(value)
    }

    private fun queryParam(query: String, name: String): String? {
        if (query.isEmpty()) return null
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            val key = if (eq >= 0) pair.substring(0, eq) else pair
            if (key.equals(name, ignoreCase = true)) {
                return if (eq >= 0) pair.substring(eq + 1) else ""
            }
        }
        return null
    }

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (e: Exception) {
        value
    }

    /** 规范 URL（短链跟随 3xx 用）：只留 scheme + host + path，查询串对 b23.tv 这类短链没有意义。 */
    private fun normalizeUrl(parsed: Parsed): String = "https://" + parsed.host + parsed.path

    /** 带查询串的完整 URL（toy 用：`/btoy/search?keyword=xx` 的 keyword 不能丢）。 */
    private fun fullUrl(parsed: Parsed): String =
        normalizeUrl(parsed) + if (parsed.query.isEmpty()) "" else "?" + parsed.query

    /**
     * 拆 `bilibili://browser?url=<encode>` 这层壳，把里面的真链接再解析一次。
     *
     * 只拆一层：里面若还是浏览器壳（不论大小写、不论是否二次编码后看起来像），一律判不认识，
     * 免得构造出来的链接在这里来回递归。
     */
    private fun unwrapBrowser(parsed: Parsed): Target? {
        val inner = queryParam(parsed.query, "url")
            ?.let(::decode)
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        if (inner.startsWith("bilibili://browser", ignoreCase = true)) return null
        return resolve(inner)
    }

    /** 拆好的 URL。 */
    private class Parsed(val scheme: String, val host: String, val path: String, val query: String)

    private fun parse(rawUrl: String?): Parsed? {
        var url = rawUrl?.trim().orEmpty()
        if (url.isEmpty()) return null
        if (url.startsWith("//")) url = "https:$url"
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = url.substring(0, schemeEnd).lowercase(Locale.ROOT)
        var rest = url.substring(schemeEnd + 3)
        val hash = rest.indexOf('#')
        if (hash >= 0) rest = rest.substring(0, hash)
        var query = ""
        val questionMark = rest.indexOf('?')
        if (questionMark >= 0) {
            query = rest.substring(questionMark + 1)
            rest = rest.substring(0, questionMark)
        }
        if (scheme == DeepLinkPolicy.CUSTOM_SCHEME) {
            // bilibili://video/123：authority 那一层就是路径首段，整体当路径
            return Parsed(scheme, "", "/" + rest.trimStart('/'), query)
        }
        val slash = rest.indexOf('/')
        val authority = if (slash >= 0) rest.substring(0, slash) else rest
        val path = if (slash >= 0) rest.substring(slash) else "/"
        return Parsed(scheme, normalizeHost(authority), path, query)
    }

    /** 小写、去 userinfo、去端口、去末尾点。 */
    private fun normalizeHost(authority: String): String {
        var host = authority.trim().lowercase(Locale.ROOT)
        val at = host.lastIndexOf('@')
        if (at >= 0) host = host.substring(at + 1)
        val colon = host.indexOf(':')
        if (colon >= 0) host = host.substring(0, colon)
        return host.trimEnd('.')
    }
}
