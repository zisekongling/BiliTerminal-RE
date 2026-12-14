package com.RobinNotBad.BiliClient.api

import org.json.JSONArray
import org.json.JSONObject

/**
 * 「关注」页的过滤规则（反馈 #513）：这条动态算不算「关注 UP 直接投稿的视频」。
 *
 * 纯函数，不碰网络与资源，JVM 单测直接覆盖（见 `FollowFeedPolicyTest`）。
 *
 * 口径（用户拍板，与参考实现一致）：
 * 1. 动态类型必须是 [TYPE_AV]（UP 直接投稿的视频）——转发、专栏、追番、纯文字动态等一律不要；
 * 2. 稿件必须同时带 `bvid` 与 `title`，缺一个就点不进详情页，留着只会变成一张坏卡片；
 * 3. 带广告标记的稿件不要。
 *
 * 字段位置见 `bilibili-API/docs/dynamic/all.md`：`items[].type`、
 * `items[].modules.module_dynamic.major.archive.{bvid,title}`。
 */
object FollowFeedPolicy {

    /** UP 直接投稿视频的动态类型。 */
    const val TYPE_AV = "DYNAMIC_TYPE_AV"

    /**
     * [item]（`data.items[]` 里的一条）是不是关注视频。
     *
     * 结构不完整（缺 modules / module_dynamic / major / archive）一律判否：宁可少一条，不放进坏卡片。
     */
    @JvmStatic
    fun isFollowVideo(item: JSONObject?): Boolean {
        if (item == null) return false
        if (text(item, "type") != TYPE_AV) return false
        val archive = archiveOf(item) ?: return false
        if (text(archive, "bvid").isNullOrEmpty()) return false
        if (text(archive, "title").isNullOrEmpty()) return false
        return !isAd(archive)
    }

    /**
     * 还有没有下一页：接口说还有、给了非空游标、且游标确实往前走了。
     *
     * 最后一条是防死循环的——游标没变还继续请求的话，列表会卡在原地反复刷同一页。
     *
     * @param nextOffset 接口这一页返回的游标
     * @param currentOffset 请求这一页时用的游标；首页传 null
     */
    @JvmStatic
    fun hasMore(hasMore: Boolean, nextOffset: String?, currentOffset: String?): Boolean =
        hasMore && !nextOffset.isNullOrEmpty() && nextOffset != currentOffset

    /** 取 [item] 里的稿件对象 `modules.module_dynamic.major.archive`；结构不对就返回 null。 */
    @JvmStatic
    fun archiveOf(item: JSONObject?): JSONObject? {
        val modules = item?.optJSONObject("modules") ?: return null
        val moduleDynamic = modules.optJSONObject("module_dynamic") ?: return null
        val major = moduleDynamic.optJSONObject("major") ?: return null
        return major.optJSONObject("archive")
    }

    /**
     * 稿件带没带广告标记：`is_ad` 为 true，或带非空的 `ad_info` / `business_info`。
     *
     * `business_info` 的含义见 `bilibili-API/docs/video/recommend.md` 的 business_info 字段。
     */
    private fun isAd(archive: JSONObject): Boolean {
        if (archive.opt("is_ad") == true) return true
        return isPresent(archive, "ad_info") || isPresent(archive, "business_info")
    }

    /** [obj] 的 [key] 是否存在且非空（对象 / 数组看长度，字符串看内容，数字看是否非零）。 */
    private fun isPresent(obj: JSONObject, key: String): Boolean {
        if (!obj.has(key) || obj.isNull(key)) return false
        return when (val value = obj.opt(key)) {
            null -> false
            is JSONObject -> value.length() > 0
            is JSONArray -> value.length() > 0
            is String -> value.isNotEmpty()
            is Boolean -> value
            is Number -> value.toDouble() != 0.0
            else -> true
        }
    }

    /**
     * 取 [obj] 的 [key] 当字符串用；缺字段、显式 null、空串都返回 null。
     *
     * 不直接用 `optString`：Android 上的 org.json 对显式 `null` 会返回字符串 "null"，
     * 而单测用的 JVM 版 org.json 返回默认值，两边行为不一样。
     */
    private fun text(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val value = obj.opt(key) ?: return null
        val text = value.toString()
        return if (text.isEmpty()) null else text
    }
}
