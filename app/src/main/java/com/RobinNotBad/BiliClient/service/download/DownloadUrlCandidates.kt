package com.RobinNotBad.BiliClient.service.download

/**
 * 一条视频/音频流的「可换线路」列表：主线路在前，playurl 给的备用线路（`backup_url`）
 * 按原顺序去重追加。
 *
 * 为什么要这份列表：upos 的某条 CDN 线在某些网络下会**下载途中掐断连接**——服务端声明的
 * `Content-Length` 还没传完就 EOF，OkHttp 报 `unexpected end of stream`。26.11.09 的反馈
 * #136（OPPO OW20W2）就是这样：分片与整文件两条链路都在同一偏移处失败，重试次数用尽后
 * 任务变成 error，用户再点下载还是走同一条线，于是「一旦下载出错就再也下不动」。
 * playurl 早就把备用线路一起给我们了，失败时换线就能绕开坏节点。
 *
 * 纯 Kotlin、不依赖 Android，可直接跑 JVM 单测（见 DownloadUrlCandidatesTest）。
 */
object DownloadUrlCandidates {

    /**
     * 劣质 P2P / PCDN 节点黑名单（参考 `ScottSloan/Bili23-Downloader` 的 `CDN.filter()`）。
     * 只匹配主机名，绝不拿整条 URL 做子串匹配，避免误杀查询参数。
     */
    private val BLACKLIST_HOSTS = listOf(
        "mcdn",
        "pcdn",
        "szbdyd.com",
        "mountaintoys.cn",
        "upos-sz-mirror14b.bilivideo.com",
        "nexusedgeio.com",
        "ahdohpiechei.com",
    )

    /** 判断某条 URL 的主机名是否命中劣质节点黑名单。 */
    @JvmStatic
    fun isBlacklisted(url: String?): Boolean {
        val host = DownloadHostHealth.extractHost(url)
        if (host.isEmpty()) return false
        return BLACKLIST_HOSTS.any { host.contains(it) }
    }

    /** 过滤黑名单节点；如果全部被过滤，则兜底退回原列表（劣质链接也好过没有链接）。 */
    @JvmStatic
    fun filterPreferred(urls: Collection<String>?): List<String> {
        if (urls.isNullOrEmpty()) return emptyList()
        val deduped = LinkedHashSet<String>()
        for (url in urls) {
            if (url.isNotEmpty()) deduped.add(url)
        }
        if (deduped.isEmpty()) return emptyList()
        val filtered = deduped.filterNot { isBlacklisted(it) }
        return if (filtered.isNotEmpty()) filtered else deduped.toList()
    }

    /** 去重保序，并把正在冷却的节点整体挪到末尾（只降权、不丢弃）。 */
    @JvmStatic
    fun prioritizeHealthy(urls: Collection<String>?): List<String> {
        if (urls.isNullOrEmpty()) return emptyList()
        val healthy = ArrayList<String>()
        val cooling = ArrayList<String>()
        val seen = HashSet<String>()
        for (url in urls) {
            if (url.isEmpty() || !seen.add(url)) continue
            if (DownloadHostHealth.isCooling(url)) {
                cooling.add(url)
            } else {
                healthy.add(url)
            }
        }
        healthy.addAll(cooling)
        return healthy
    }

    /**
     * 组装候选线路。
     *
     * 规则：去掉空串与重复项；过滤 PCDN/MCDN 等劣质节点（全被过滤时兜底保留原列表）；
     * 主线路排第一（它是 B 站给的默认节点）；**没有主线路时**备用线路仍然可用；
     * 冷却中的节点会被挪到末尾。
     */
    @JvmStatic
    fun of(primary: String?, backups: Collection<String>?): List<String> {
        val raw = ArrayList<String>()
        if (!primary.isNullOrEmpty()) raw.add(primary)
        if (backups != null) {
            for (backup in backups) {
                if (backup.isNotEmpty()) raw.add(backup)
            }
        }
        return prioritizeHealthy(filterPreferred(raw))
    }
}
