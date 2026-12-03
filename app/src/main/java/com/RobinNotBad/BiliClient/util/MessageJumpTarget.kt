package com.RobinNotBad.BiliClient.util

import java.net.URLDecoder

/**
 * 消息卡（回复我的 / 点赞 / @）点「详情」时到底该落到哪一页。
 *
 * 背景（26.12.03 修的 bug）：动态评论那条消息点详情只到「[动态不存在]」+ 1970 年。
 * 原因是回复流的 `item.subject_id` 给的是**评论主体 oid**（对动态就是 `comment_id_str`），
 * 新式图文动态（opus）的 opus id 与它不是同一个数。实测同一行：
 * subject_id=417252076（九位），uri=https://www.bilibili.com/opus/1276322555067629569；
 * 用 opus/detail 查 1276322555067629569 返回的 basic.comment_id_str 正是 417252076、comment_type=11，
 * 而查 417252076 时 data.item 为空（fallback.type=1）——拿 subject_id 当 opus id 必然查不到。
 * @ 流（旧式 t.bilibili.com 短链）与点赞流（item_id）是同一类问题的不同形态。
 *
 * 因此跳转目标一律从 `uri` / `native_uri` 解析：那是 B 站自己分发给客户端的跳转链接，
 * 永远指向真正该打开的对象；`subject_id` 只在链接缺失时兜底。
 *
 * 这里不碰 Android API、不联网，消息解析与点击跳转都调它，可被 MessageJumpTargetTest 全覆盖。
 */
object MessageJumpTarget {

    /** 认不出的链接 / 没有链接，调用方应退回按 itemType、business_id 判断的老逻辑。 */
    const val KIND_UNKNOWN = 0

    /** 视频：`bvid` 有值；`av` 号形式只给 id（aid）。 */
    const val KIND_VIDEO = 1

    /** 图文动态（opus id，19 位）：`bilibili.com/opus/{id}`、`bilibili://opus/detail/{id}`。 */
    const val KIND_OPUS = 2

    /** 旧式动态：`t.bilibili.com/{id}`（这类动态的评论主体 oid 与动态 id 同值）。 */
    const val KIND_DYNAMIC = 3

    /** 专栏：`bilibili.com/read/cv{id}`。 */
    const val KIND_ARTICLE = 4

    /** 解析结果。[isKnown] 为 false 时 id / bvid 都无意义。 */
    data class Target(val kind: Int, val id: Long = 0L, val bvid: String = "") {
        val isKnown: Boolean get() = kind != KIND_UNKNOWN
    }

    private val WEB_OPUS = Regex("""bilibili\.com/opus/(\d+)""")
    private val WEB_DYNAMIC = Regex("""(?:t\.bilibili\.com|bilibili\.com/dynamic)/(\d+)""")
    private val WEB_VIDEO_BV = Regex("""bilibili\.com/video/(BV[0-9A-Za-z]+)""")
    private val WEB_VIDEO_AV = Regex("""bilibili\.com/video/av(\d+)""")
    private val WEB_ARTICLE = Regex("""bilibili\.com/read/cv(\d+)""")
    private val NATIVE_OPUS = Regex("""bilibili://opus/detail/(\d+)""")
    private val NATIVE_DYNAMIC = Regex("""bilibili://following/detail/(\d+)""")
    private val NATIVE_VIDEO = Regex("""bilibili://video/(\d+)""")

    /** native_uri 里的 `enterUri=` 参数：真正的落点在它身上，前面的 comment/detail/… 只是评论区。 */
    private val ENTER_URI = Regex("""[?&]enterUri=([^&]+)""")

    /**
     * 解析单条链接（web 页地址或 `bilibili://` 唤端地址）。
     *
     * 认不出时返回 [KIND_UNKNOWN]，绝不拿链接里的任意数字瞎猜。
     */
    fun parse(link: String?): Target = parse(link, 0)

    private fun parse(link: String?, depth: Int): Target {
        val raw = link?.trim().orEmpty()
        if (raw.isEmpty()) return Target(KIND_UNKNOWN)
        // 链接可能整段被 URL 编码过（enterUri 常见），先解一层再匹配。
        val text = if (raw.contains("%3A", true) || raw.contains("%2F", true)) decodeQuietly(raw) else raw

        // 先看 enterUri：动态评论的 native_uri 形如
        // bilibili://comment/detail/11/{评论主体 oid}/{rpid}/?…&enterUri=bilibili://opus/detail/{opus id}
        // 开头的 11/{oid} 是评论区口径，拿它当动态 id 就是这次 bug 的成因。
        if (depth < 2) {
            val inner = ENTER_URI.find(text)
            if (inner != null) {
                val target = parse(inner.groupValues[1], depth + 1)
                if (target.isKnown) return target
            }
        }

        // 顺序要紧：opus 与 t.bilibili.com 都可能带着 video、cv 字样，先认更具体的形态。
        WEB_OPUS.find(text)?.let { return Target(KIND_OPUS, it.groupValues[1].toLongOrNull() ?: 0L) }
        NATIVE_OPUS.find(text)?.let { return Target(KIND_OPUS, it.groupValues[1].toLongOrNull() ?: 0L) }
        WEB_DYNAMIC.find(text)?.let { return Target(KIND_DYNAMIC, it.groupValues[1].toLongOrNull() ?: 0L) }
        NATIVE_DYNAMIC.find(text)?.let { return Target(KIND_DYNAMIC, it.groupValues[1].toLongOrNull() ?: 0L) }
        WEB_VIDEO_BV.find(text)?.let { return Target(KIND_VIDEO, 0L, it.groupValues[1]) }
        WEB_VIDEO_AV.find(text)?.let { return Target(KIND_VIDEO, it.groupValues[1].toLongOrNull() ?: 0L) }
        NATIVE_VIDEO.find(text)?.let { return Target(KIND_VIDEO, it.groupValues[1].toLongOrNull() ?: 0L) }
        WEB_ARTICLE.find(text)?.let { return Target(KIND_ARTICLE, it.groupValues[1].toLongOrNull() ?: 0L) }

        return Target(KIND_UNKNOWN)
    }

    /**
     * 一条消息该跳去哪：先看 web 链接，再看唤端链接（含其中的 enterUri），最后才用 subject_id 兜底。
     *
     * 兜底规则与修 bug 之前保持一致（只是不再是首选）：专栏 / 动态类交给对应详情页，
     * 动态类只把 subject_id 交给 OpusApi 按 id 大小自己判新旧；视频类没有可用 id 时返回
     * [KIND_UNKNOWN]，由调用方继续用 ofBvid 那条老路。
     */
    @JvmStatic
    fun resolve(
        uri: String?,
        nativeUri: String?,
        subjectId: Long,
        itemType: String?,
        businessId: Int
    ): Target {
        val fromWeb = parse(uri)
        if (fromWeb.isKnown) return fromWeb
        val fromNative = parse(nativeUri)
        if (fromNative.isKnown) return fromNative

        if (subjectId <= 0L) return Target(KIND_UNKNOWN)
        return when {
            itemType == "article" || businessId == 12 -> Target(KIND_ARTICLE, subjectId)
            itemType == "dynamic" || itemType == "album" || businessId == 11 || businessId == 17 ->
                Target(KIND_OPUS, subjectId)
            else -> Target(KIND_UNKNOWN)
        }
    }

    private fun decodeQuietly(text: String): String = try {
        URLDecoder.decode(text, "UTF-8")
    } catch (e: Exception) {
        text
    }
}
