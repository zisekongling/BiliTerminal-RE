package com.RobinNotBad.BiliClient.util

/**
 * 评论可见性（「评论反诈」）的纯判定逻辑，对应反馈 #987：
 * 用户发出的评论被 B 站风控秒删 / 审核拦截后，客户端要能如实显示这条评论的下落，
 * 而不是像没发过一样。
 *
 * 背景：`/x/v2/reply/add` 返回 code=0 只代表服务端「收到了」这条评论，
 * 不代表它进了公开列表。反馈 #85 已经做了「发送后回评论区核实」（[ReplyApi.isReplyVisible]），
 * 但核实不到时当时只能给一句「可能正在审核」，用户刷新后发现评论消失了，仍然像发失败。
 * 本文件把「核实不到」进一步定性成几种可展示的状态。
 *
 * 判定手段（与哔哩pal 的做法同思路，实现是本项目自己的）：
 * - **双视角探测**：分别以游客身份（剔除 SESSDATA 等登录 Cookie，见
 *   [NetWorkUtil.buildGuestCookieString]）和登录身份请求同一条评论。
 *   游客能看到 = 公众可见；游客看不到但登录能看到 = 仅自己可见（shadowban）。
 * - **detail 接口错误码**：`/x/v2/reply/detail` 对已删除的评论回 12022，
 *   对不存在的楼层回 12006——错误码给了「确认删除」的实锤，比「列表里没有」可靠。
 *
 * 本文件不碰网络、不碰 Android，全部判定可以钉在 JVM 单测里（见 ReplyPresenceTest）。
 * 真正发请求的是 [ReplyApi.probeReplyDetail] / [ReplyApi.checkReplyPresence]。
 */
object ReplyPresence {

    /** `/x/v2/reply/detail` 对「评论已删除」返回的业务码。 */
    const val CODE_DELETED = 12022

    /** `/x/v2/reply/detail` 对「没有该评论」返回的业务码。不能据此断定已删除（可能是同步延迟）。 */
    const val CODE_MISSING = 12006

    /** 游客、登录视角都能查到：正常公开可见。 */
    const val NORMAL = "normal"

    /** 评论数据存在但被标记隐藏（`invisible=true`，常见于被 UP 拉黑）。 */
    const val INVISIBLE = "invisible"

    /** 登录账号自己查得到、游客查不到：仅自己可见（shadowban）。 */
    const val SHADOW_BANNED = "shadow_banned"

    /** 接口明确返回 12022：评论（或所在楼层）已被删除。 */
    const val DELETED = "deleted"

    /** 接口明确返回 12006：暂未找到该评论。不能断定删除，可稍后复检。 */
    const val NOT_FOUND = "not_found"

    /** 两侧都查不到、也没有明确错误码：尚未公开显示，疑似审核中。 */
    const val UNDER_REVIEW = "under_review"

    /** 探测请求失败（网络/风控），无法下结论。 */
    const val UNKNOWN = "unknown"

    /**
     * 一次 detail 探测的结果。字段都是简单值，方便纯逻辑判定与 JVM 单测。
     *
     * @property requestSucceeded 请求是否成功走完（网络层 + JSON 解析）
     * @property code             服务端业务码；请求失败时为 -1
     * @property found            响应里是否真的有这条评论（code=0 且 data.root.rpid 匹配）
     * @property invisible        评论对象上的 invisible 标记
     */
    data class Probe(
        val requestSucceeded: Boolean,
        val code: Int,
        val found: Boolean,
        val invisible: Boolean
    ) {
        companion object {
            /** 网络层失败（超时/解析失败等）。 */
            @JvmStatic
            fun networkError() = Probe(false, -1, false, false)
        }
    }

    /**
     * 由两次探测结果定性一条评论。
     *
     * 判定顺序即优先级，先给出有实锤的结论，再退到保守结论：
     * 1. 游客能查到 → 公众可见（invisible 则是被前端隐藏）；
     * 2. 登录能查到 → 看 invisible；游客那次请求**成功了**却没查到 = 仅自己可见，
     *    游客请求失败则下不了结论（不能拿「请求失败」当「游客看不到」的证据）；
     * 3. 登录探测本身失败 → UNKNOWN：连登录视角都拿不到，任何定性都是猜；
     * 4. 登录视角给出明确错误码：12022 = 已删除；12006 = 暂未找到（保守，不断定删除）；
     * 5. 两次请求都成功、都查不到、也没有明确错误码 → 尚未公开显示，疑似审核中。
     *    这是刚发完评论最常见的落点。
     *
     * @param guestListFound 游客视角「最新评论列表」里是否见到了这条评论；null = 没查列表。
     *                       目前判定并不依赖它（detail 探测已足够），保留参数是为了
     *                       以后接入列表证据时不用改签名。
     */
    @JvmStatic
    fun resolve(guestListFound: Boolean?, guestProbe: Probe, authProbe: Probe): String {
        if (guestProbe.requestSucceeded && guestProbe.found) {
            return if (guestProbe.invisible) INVISIBLE else NORMAL
        }
        if (authProbe.requestSucceeded && authProbe.found) {
            if (authProbe.invisible) return INVISIBLE
            return if (guestProbe.requestSucceeded) SHADOW_BANNED else UNKNOWN
        }
        if (!authProbe.requestSucceeded) return UNKNOWN
        if (authProbe.code == CODE_DELETED) return DELETED
        if (authProbe.code == CODE_MISSING) return NOT_FOUND
        return UNDER_REVIEW
    }

    /**
     * 把 `/x/v2/reply/detail` 的响应码规整为 [Probe]。
     *
     * 只有 0（成功）、12022（已删除）、12006（暂未找到）能作为可见性结论的依据；
     * 其它业务码（风控 -412/-352、限流 -799/-509、未登录 -101 等）说明探测本身没跑成，
     * 必须记为 `requestSucceeded = false`，避免把风控误判成「仅自己可见」或「审核中」。
     */
    @JvmStatic
    fun probeFromDetail(code: Int, found: Boolean, invisible: Boolean): Probe = when (code) {
        0 -> Probe(true, 0, found, invisible)
        CODE_DELETED, CODE_MISSING -> Probe(true, code, false, false)
        else -> Probe(false, code, false, false)
    }

    /** 状态的展示文案（短句，用于条目角标与提示）。 */
    @JvmStatic
    fun statusText(status: String): String = when (status) {
        NORMAL -> "评论正常公开可见"
        INVISIBLE -> "评论被前端隐藏"
        SHADOW_BANNED -> "评论仅自己可见"
        DELETED -> "评论已被系统删除"
        NOT_FOUND -> "暂未查到该评论"
        UNDER_REVIEW -> "评论尚未公开显示（疑似审核中）"
        else -> "暂时无法确认评论状态"
    }

    /** 状态的详细说明（用于发送后的长提示）。 */
    @JvmStatic
    fun statusDetail(status: String): String = when (status) {
        NORMAL -> "游客视角可以查到这条评论。"
        INVISIBLE -> "接口返回了这条评论，但被标记为隐藏（常见于被 UP 拉黑）。"
        SHADOW_BANNED -> "发表账号可以查到这条评论，但游客查不到——其他人大概率看不到，别再重复发送。"
        DELETED -> "接口返回该评论已失效，大概率已被系统删除。本机已留档显示。"
        NOT_FOUND -> "发表账号和游客暂时都查不到这条评论，可稍后重新检测，先别重复发送。"
        UNDER_REVIEW -> "两个视角暂时都查不到，也没有删除记录，大概率还在审核。本机已留档显示，稍后可下拉刷新或重新检测。"
        else -> "网络原因没能确认状态。稍后可下拉刷新或重新检测，先别重复发送。"
    }

    /**
     * 该状态是否值得在评论区里挂一条「留档幽灵条目」。
     *
     * NORMAL 不用挂（评论已经正常显示）；UNKNOWN 不挂（什么都还没确认，
     * 先按 #85 的老提示处理，避免把网络抖动渲染成「被删」）。
     */
    @JvmStatic
    fun shouldKeepTombstone(status: String): Boolean = when (status) {
        NORMAL, UNKNOWN -> false
        else -> true
    }
}
