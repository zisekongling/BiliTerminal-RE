package com.RobinNotBad.BiliClient.player

/**
 * 「播放器报错」的纯策略：错误归类、要不要静默自动重试、重试退避、引导菜单给哪几个入口、诊断串。
 *
 * 背景（26.11.30 加固反馈 #335 的 -10000）：
 * - IJK 把「这条地址一个字节都没读到」统一报成 what=1 / extra=-10000，光看错误码分不清是
 *   没抓到地址、节点拒绝、链接过期还是网络断了；旧实现只弹一串裸错误码，用户没有任何下一步。
 * - 所以把「怎么归类 / 要不要重试 / 重试用尽后给哪几个入口 / 日志里记什么」抽成纯函数，
 *   播放器（[com.RobinNotBad.BiliClient.activity.player.PlayerActivity]）只负责执行。
 *   归类写错会直接给错引导，判据必须能单测。
 */
object PlayerErrorPolicy {

    /** 在线视频报错后的静默自动重试预算（用户口径：最多重试 2 次，含换节点/重新取流）。 */
    const val MAX_AUTO_RETRY = 2

    /**
     * 错误码 10000：当前清晰度这条流在这台设备上放不了（部分手表播放时遇到）。
     * 同一条流重试或换线救不回来，换一档清晰度通常就能恢复正常。
     */
    public const val ERROR_CODE_QUALITY_UNSUPPORTED = 10000

    /** 一条视频最多自动降几档清晰度：降到最低档仍不行就交给用户。 */
    const val MAX_AUTO_QUALITY_FALLBACK = 2

    /**
     * what 取值：[android.media.MediaPlayer.MEDIA_ERROR_UNKNOWN]。
     * 真正的失败原因在 extra 里，what 只是「未知媒体错误」的壳。
     */
    public const val WHAT_UNKNOWN = 1

    /** what 取值：[android.media.MediaPlayer.MEDIA_ERROR_UNSUPPORTED]（解码器吃不下这条流）。 */
    private const val WHAT_UNSUPPORTED = -1010

    // 下面是 extra 的取值。IJK 把 ffmpeg 的 errno 直接透传到 extra，
    // 另外还会透传 Android MediaPlayer 的 MEDIA_ERROR_* 负值，两套混在同一个参数里。
    private const val EXTRA_UNKNOWN = -10000
    private const val EXTRA_IO = -5
    private const val EXTRA_NO_ENTRY = -2
    private const val EXTRA_ACCESS = -13
    private const val EXTRA_INVALID = -22
    private const val EXTRA_PIPE = -32
    private const val EXTRA_NET_UNREACH = -101
    private const val EXTRA_CONN_RESET = -104
    private const val EXTRA_CONN_REFUSED = -111
    private const val EXTRA_TIMED_OUT = -110
    private const val EXTRA_ANDROID_IO = -1004
    private const val EXTRA_ANDROID_MALFORMED = -1007

    /**
     * 失败大类。只用来决定「给用户看哪句话、要不要重试」，不参与任何播放状态判断。
     */
    enum class Kind {
        /** 在线：压根没有地址可播（取流没给 url，或 url 是空串） */
        NO_URL,

        /** 本地：文件不在原路径（被删 / 被移走 / 外置卷没挂上） */
        NO_FILE,

        /** 有地址但源端没给数据：链接过期、节点拒绝、防盗链 403、CDN 节点坏 */
        SOURCE_REJECTED,

        /** 网络层就断了：连不上、超时、连接被重置 */
        NETWORK,

        /** 数据到了但解不开：片源损坏或解码器不支持 */
        DECODE,

        /** 当前清晰度的流放不了，换一档清晰度通常就能放 */
        QUALITY,

        /** 兜底：认不出具体原因 */
        UNKNOWN
    }

    /** 引导弹窗里的可点入口。顺序即展示顺序，由 [guideActions] 决定。 */
    enum class Action {
        /** 重试：在线会重新取流（换节点），本地原地重建播放器 */
        RETRY,

        /** 换清晰度：换一条不同清晰度的流，等于换一批 CDN 节点 */
        SWITCH_QUALITY,

        /** 退出播放页 */
        EXIT
    }

    /**
     * 把 IJK 的 what/extra 翻成失败大类。
     *
     * @param what      IJK 回传的 what
     * @param extra     IJK 回传的 extra（errno / MEDIA_ERROR_*）
     * @param isOnline  当前是在线视频（含直播）还是本地文件
     * @param hasUrl    手上有没有一条非空地址；没有时其它判据都不成立
     */
    /**
     * 错误码是否是 10000（当前清晰度的流放不了）。IJK 可能放在 what 或 extra 任一位。
     */
    @JvmStatic
    fun isQualityUnsupported(what: Int, extra: Int): Boolean =
        what == ERROR_CODE_QUALITY_UNSUPPORTED || extra == ERROR_CODE_QUALITY_UNSUPPORTED

    @JvmStatic
    fun classify(what: Int, extra: Int, isOnline: Boolean, hasUrl: Boolean): Kind {
        if (!hasUrl) return if (isOnline) Kind.NO_URL else Kind.NO_FILE
        if (isQualityUnsupported(what, extra)) return Kind.QUALITY
        // IJK 有时把 -10000 放在 what 当通用外壳。具体 errno 在 extra 里时先用它；
        // 否则同样的 -5 只因外壳不同，就从 I/O 失败变成了“线路拒绝”（反馈 #803）。
        return when (extra) {
            EXTRA_UNKNOWN,
            EXTRA_NO_ENTRY,
            EXTRA_ACCESS,
            EXTRA_CONN_REFUSED -> Kind.SOURCE_REJECTED

            EXTRA_IO,
            EXTRA_PIPE,
            EXTRA_NET_UNREACH,
            EXTRA_CONN_RESET,
            EXTRA_TIMED_OUT,
            EXTRA_ANDROID_IO -> Kind.NETWORK

            EXTRA_INVALID,
            EXTRA_ANDROID_MALFORMED -> Kind.DECODE

            else -> when (what) {
                EXTRA_UNKNOWN -> Kind.SOURCE_REJECTED // #335：没有更具体的附加码，保留旧引导
                WHAT_UNSUPPORTED -> Kind.DECODE
                else -> Kind.UNKNOWN
            }
        }
    }

    /**
     * 这类错误值不值得「重新取流」：网络抖动与源端不给数据是换节点能救的，
     * 地址为空（没得重试）、文件缺失（重建播放器也没用）、解不开（同一个源重取还是解不开）不值得。
     */
    @JvmStatic
    fun isRetryableKind(kind: Kind): Boolean = when (kind) {
        Kind.NETWORK, Kind.SOURCE_REJECTED, Kind.UNKNOWN -> true
        Kind.NO_URL, Kind.NO_FILE, Kind.DECODE, Kind.QUALITY -> false
    }

    /**
     * 这次报错要不要静默自动重试。
     *
     * 只给在线视频重试：本地文件的失败原因（文件没了 / 编码不支持）重建播放器也解决不了，
     * 重试两次只是让用户多等一轮才看到引导。预算按「真的播起来一段」归还，见播放器的看门狗。
     */
    @JvmStatic @JvmOverloads
    fun shouldAutoRetry(isOnline: Boolean, used: Int, rejectedGateBudgetSpent: Boolean = false): Boolean =
        isOnline && !rejectedGateBudgetSpent && used >= 0 && used < MAX_AUTO_RETRY

    /**
     * 第 [attempt] 次自动重试前等多久（从 1 开始）。
     *
     * 首次 800ms、之后 1600ms：节点刚拒绝时立刻重试大概率撞同一条坏路由，
     * 但等太久又会让用户以为卡死——总等待控制在 2.5s 内。
     */
    @JvmStatic
    fun retryDelayMs(attempt: Int): Long = (800L * attempt.coerceIn(1, 2)).coerceAtMost(2000L)

    /**
     * 这次报错要不要自动换成更低一档清晰度。
     *
     * 只给在线点播（非直播、非听视频）换：直播没有清晰度可换，本地/听视频换档也解决不了。
     */
    @JvmStatic @JvmOverloads
    fun shouldAutoSwitchQuality(what: Int, extra: Int, isOnline: Boolean, isLive: Boolean,
                                isAudioOnly: Boolean, used: Int, afterSameQualityFailed: Boolean = false,
                                sourceRejectedBeforePrepare: Boolean = false): Boolean =
        isOnline && !isLive && !isAudioOnly &&
            (isQualityUnsupported(what, extra) || (afterSameQualityFailed &&
                ((what == -10000 && extra == 0) || (what == WHAT_UNKNOWN && extra == -10000) ||
                    (sourceRejectedBeforePrepare && what == WHAT_UNKNOWN && extra == EXTRA_ACCESS)))) &&
            used >= 0 && used < MAX_AUTO_QUALITY_FALLBACK

    /**
     * 自动降档的目标：比当前档位低的最大可用档位；没有更低档或当前档位未知时返回 0。
     */
    @JvmStatic
    fun nextLowerQuality(available: Collection<Int>, current: Int): Int {
        if (current <= 0) return 0
        return available.filter { it in 1 until current }.maxOrNull() ?: 0
    }

    /**
     * 重试用尽后，引导弹窗给哪些入口。
     *
     * - 重试、退出永远在：本地文件也能原地重建，退出是最后的退路；
     * - 换清晰度只有在「在线 + 非直播 + 真的有两档以上」时才有意义（直播换线路走候选表，
     *   本地文件没有清晰度可言）。
     */
    @JvmStatic
    fun guideActions(isOnline: Boolean, isLive: Boolean, qualityCount: Int): List<Action> {
        val actions = ArrayList<Action>(3)
        actions.add(Action.RETRY)
        if (isOnline && !isLive && qualityCount > 1) actions.add(Action.SWITCH_QUALITY)
        actions.add(Action.EXIT)
        return actions
    }

    /** 地址是否为空（null / 空串 / 全空白）。为真时不能交给 setDataSource。 */
    @JvmStatic
    fun isBlankUrl(url: String?): Boolean = url == null || url.isBlank()

    /** 取 scheme（小写）；没有 scheme 时返回 null。 */
    @JvmStatic
    fun schemeOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val index = url.indexOf("://")
        if (index <= 0) return null
        return url.substring(0, index).lowercase()
    }

    /**
     * 取 host（去掉 userinfo 与端口）；取不到返回 null。
     *
     * 只用于日志与 PCDN 标记，**不做任何解析失败即抛异常**：地址来自网络，
     * 一条畸形串不该让播放流程崩掉。IPv6 方括号地址这里按普通串处理（播放器用不到）。
     */
    @JvmStatic
    fun hostOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val text = url.trim()
        val schemeEnd = text.indexOf("://")
        val from = if (schemeEnd >= 0) schemeEnd + 3 else 0
        if (from >= text.length) return null
        var end = text.length
        for (i in from until text.length) {
            val c = text[i]
            if (c == '/' || c == '?' || c == '#') {
                end = i
                break
            }
        }
        var host = text.substring(from, end)
        val at = host.lastIndexOf('@')
        if (at >= 0) host = host.substring(at + 1)
        val port = host.lastIndexOf(':')
        if (port >= 0) host = host.substring(0, port)
        return host.ifEmpty { null }
    }

    /** 地址是否带查询串。只判有没有，**绝不取内容**（里面有 e/deadline 之类的签名参数）。 */
    @JvmStatic
    fun hasQuery(url: String?): Boolean = url?.contains('?') == true

    /**
     * 是不是 PCDN / mcdn 这类第三方节点。
     *
     * playurl 高峰会把直链指到 *.edge.mountaintoys.cn、*.mcdn.bilivideo.* 之类的节点上，
     * 这些节点的可用性明显不如自家 CDN（反馈 #78 的 403 就出在这里）。
     * 只用于日志标记，**不参与重试决策**——那个结论还没有足够样本。
     */
    @JvmStatic
    fun isPcdnHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val lower = host.lowercase()
        return lower.contains("mcdn") || lower.contains("pcdn") ||
            lower.contains("mountaintoys") || lower.endsWith("szbdyd.com")
    }

    /**
     * 给日志用的一行上下文。
     *
     * 只记「地址长什么样」，不记地址本身：host/scheme/有没有 query/是不是 PCDN 足够判断
     * 是取流问题还是节点问题，而 query 里就是签名与过期时间，落盘等于泄露凭据。
     */
    @JvmStatic
    fun describeContext(
        url: String?,
        isOnline: Boolean,
        isLive: Boolean,
        quality: Int,
        loggedIn: Boolean,
        what: Int,
        extra: Int
    ): String {
        val host = hostOf(url)
        val kind = classify(what, extra, isOnline, !isBlankUrl(url))
        return "kind=" + kind +
            " what=" + what +
            " extra=" + extra +
            " online=" + isOnline +
            " live=" + isLive +
            " scheme=" + (schemeOf(url) ?: "无") +
            " host=" + (host ?: "无") +
            " query=" + (if (hasQuery(url)) "有" else "无") +
            " pcdn=" + isPcdnHost(host) +
            " qn=" + quality +
            " 登录=" + (if (loggedIn) "是" else "否")
    }
}
