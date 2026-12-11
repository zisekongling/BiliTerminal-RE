package com.RobinNotBad.BiliClient.util

import org.json.JSONObject

/**
 * 番剧详情页「上次看到哪一集」的解析与判据（反馈 #516）。
 *
 * 只做纯解析与纯判断：不发请求、不碰界面、不读资源，JVM 单测能直接覆盖。
 * 取数走 [com.RobinNotBad.BiliClient.api.BangumiApi.getUserStatus]（pgc/view/web/season/user/status），
 * 与详情页的追番按钮共用同一趟请求；它没给进度时，由调用方退到观看记录里找。
 */
object BangumiLastWatched {

    /**
     * 上次观看的那一集。
     *
     * @param epid  剧集 id（result.progress.last_ep_id）
     * @param index 接口给的集号文案（result.progress.last_ep_index），接口没给时为空串
     */
    data class Record(val epid: Long, val index: String)

    /**
     * 从 user/status 的 result 里取上次观看的剧集。
     *
     * 只认 result.progress.last_ep_id：没有 progress、字段缺失、不是正数，一律当作「没有记录」
     * 交给调用方去观看记录里兜底，不在这里猜。
     */
    @JvmStatic
    fun parse(result: JSONObject?): Record? {
        val progress = result?.optJSONObject("progress") ?: return null
        val epid = progress.optLong("last_ep_id", 0L)
        if (epid <= 0L) return null
        // 集号文案只收字符串：接口给 null / 数字时宁可留空，也不把 "null" 摆到状态行上
        val index = progress.opt("last_ep_index") as? String ?: ""
        return Record(epid, index)
    }

    /**
     * 结果回来之后要不要动界面。
     *
     * @param callerEpid 调用方传进来的 epid（历史来路）；>0 时行为完全不变，不做自动定位
     * @param userPicked 结果回来之前用户是否手动点过集；点过就保留用户的选择，不抢
     * @param located    要定位的那一集能不能在本季剧集列表里找到；换季 / 下架 / 数据异常时找不到，静默保持默认
     */
    @JvmStatic
    fun shouldApply(callerEpid: Long, userPicked: Boolean, located: Boolean): Boolean =
        callerEpid <= 0L && !userPicked && located

    /**
     * 状态行里「上次看到」后面的标签：接口给什么用什么。
     * 优先用那一集在剧集列表里的标题（与「已定位到上次观看的」提示同源），标题为空才退回接口的集号文案。
     */
    @JvmStatic
    fun indexLabel(episodeTitle: String?, recordIndex: String?): String =
        episodeTitle?.trim().orEmpty().ifEmpty { recordIndex?.trim().orEmpty() }

    /**
     * 标签是不是纯集号：只认 ASCII 数字。
     * "5"、"05" 算；"第5话"、"第五话"、"EP05"、"PV"、"5.5"、全角 "５" 都不算。
     * 调用方传进来的是 [indexLabel] 已经 trim 过的标签，这里不替它再清洗。
     */
    @JvmStatic
    fun isPlainIndex(label: String): Boolean = label.isNotEmpty() && label.all { it in '0'..'9' }

    /** 状态行追加「上次看到」时用哪种文案。 */
    enum class LastWatchedStyle { NONE, INDEX, TITLED }

    /**
     * 标签落到哪种文案上（用户拍板）：
     * 空 → 不追加；纯集号 → 「上次看到 第 N 话」；
     * 标签里带别的字 → 直接「上次看到 {标签}」，不再套「第…话」（否则会变成「第 第5话 话」）。
     */
    @JvmStatic
    fun statusStyle(label: String): LastWatchedStyle = when {
        label.isEmpty() -> LastWatchedStyle.NONE
        isPlainIndex(label) -> LastWatchedStyle.INDEX
        else -> LastWatchedStyle.TITLED
    }
}
