package com.RobinNotBad.BiliClient.util.recommend

import com.RobinNotBad.BiliClient.model.VideoCard

import java.util.Locale

/**
 * 混合推荐（网页源 + APP 源）的合流策略（纯逻辑，便于 JVM 单测）。
 *
 * 口径（用户本轮指定）：**2 条网页推荐 : 1 条 APP 推荐**交替排布，不是简单拼接——
 * 简单拼接会变成「先刷一屏网页的、再刷一屏 APP 的」，同源内容扎堆，等于没混合。
 * 某一侧先耗尽时，剩下的一侧直接按原序补在后面（推荐流本来就是无底流，不允许因为一侧少了
 * 就整页变短）。
 *
 * 去重：按 bvid 全局去重，**网页源优先**（先收网页、再收 APP，APP 里重复的 bvid 直接丢），
 * 因为网页源的字段更全（track_id / 播放数格式与网页侧埋点一致）。空 bvid 的卡片（广告等）
 * 一律丢弃，同 [RecommendPagePolicy.filterNewCards] 的口径。
 */
object RecommendMixer {

    /** 每 [WEB_PER_APP] 条网页推荐后面插 1 条 APP 推荐。 */
    const val WEB_PER_APP: Int = 2

    /**
     * 合流。[web] / [app] 允许为 null 或空（对应「只开一侧」「某一侧请求失败」）。
     *
     * @param webPerApp 网页:APP 的比例分子，非法值按 1 处理（至少穿插，不至于变成纯拼接）
     */
    @JvmStatic
    fun mix(web: List<VideoCard>?, app: List<VideoCard>?, webPerApp: Int = WEB_PER_APP): List<VideoCard> {
        val seen = HashSet<String>()
        val webQueue = java.util.ArrayDeque<VideoCard>()
        val appQueue = java.util.ArrayDeque<VideoCard>()
        collect(web, webQueue, seen)
        collect(app, appQueue, seen)

        val ratio = webPerApp.coerceAtLeast(1)
        val merged = ArrayList<VideoCard>(webQueue.size + appQueue.size)
        while (webQueue.isNotEmpty() || appQueue.isNotEmpty()) {
            var takenFromWeb = 0
            while (takenFromWeb < ratio && webQueue.isNotEmpty()) {
                merged.add(webQueue.removeFirst())
                takenFromWeb++
            }
            if (appQueue.isNotEmpty()) merged.add(appQueue.removeFirst())
        }
        return merged
    }

    private fun collect(source: List<VideoCard>?, target: java.util.ArrayDeque<VideoCard>, seen: MutableSet<String>) {
        if (source.isNullOrEmpty()) return
        for (card in source) {
            val bvid: String = card.bvid ?: ""
            if (bvid.isEmpty()) continue
            if (seen.add(bvid)) target.addLast(card)
        }
    }
}

/**
 * 本地屏蔽作者的过滤（纯逻辑）。
 *
 * 被屏蔽的作者只在本机过滤：命中 [VideoCard.upMid] 的卡片直接不显示，不影响接口请求。
 * [VideoCard.upMid] 为 0（接口没给 mid）时无法判定，按「不屏蔽」放行——宁可多显示一张，
 * 也不能因为取不到 mid 就把整屏内容滤空。
 */
object RecommendFilter {

    @JvmStatic
    fun withoutBlocked(cards: List<VideoCard>?, blockedMids: Set<Long>?): List<VideoCard> {
        if (cards.isNullOrEmpty()) return emptyList()
        if (blockedMids.isNullOrEmpty()) return cards
        val kept = ArrayList<VideoCard>(cards.size)
        for (card in cards) {
            if (card.upMid != 0L && blockedMids.contains(card.upMid)) continue
            kept.add(card)
        }
        return kept
    }

    /**
     * 本地屏蔽词的**标题**过滤（纯逻辑，反馈 #467）。
     *
     * 只匹配 [VideoCard.title]：推荐接口（`x/web-interface/wbi/index/top/feed/rcmd`）的响应里
     * 没有 tag / tname 字段，「按分区屏蔽」拿不到数据，所以用户选了「只匹配标题」这条口径。
     *
     * 命中规则：包含即命中（不是整词相等）、忽略大小写、多个词任一命中即剔除。
     * 词表为空（或全是空白）时原样返回**同一个列表实例**——与 [withoutBlocked] 同口径，
     * 调用方可以靠 `===` 判断「这一个过滤没动过列表」，页面侧据此少做一次无意义的复制。
     *
     * @param keywords 用户名单（[BlockedKeywordStore.list]），允许含空白/重复项，这里会自己归一
     */
    @JvmStatic
    fun withoutKeywords(cards: List<VideoCard>?, keywords: List<String>?): List<VideoCard> {
        if (cards.isNullOrEmpty()) return emptyList()
        if (keywords.isNullOrEmpty()) return cards
        // 归一一次就够：每次过滤都会走一遍标题，词表里的大小写/空白不该在循环里重复处理
        val lowered = ArrayList<String>(keywords.size)
        for (word in keywords) {
            val trimmed = word?.trim().orEmpty()
            if (trimmed.isEmpty()) continue
            lowered.add(trimmed.lowercase(Locale.ROOT))
        }
        if (lowered.isEmpty()) return cards
        val kept = ArrayList<VideoCard>(cards.size)
        for (card in cards) {
            if (hitsAnyKeyword(card, lowered)) continue
            kept.add(card)
        }
        return kept
    }

    /**
     * 这条卡片的标题是否命中 [loweredKeywords] 里的任意一个词（词必须已经小写）。
     *
     * 标题为 null / 空时不命中：没有标题的卡片（老数据、解析降级）不该被无故滤掉。
     */
    private fun hitsAnyKeyword(card: VideoCard?, loweredKeywords: List<String>): Boolean {
        val raw = card?.title ?: ""
        if (raw.isEmpty()) return false
        val title = raw.lowercase(Locale.ROOT)
        for (word in loweredKeywords) {
            if (title.contains(word)) return true
        }
        return false
    }
}
