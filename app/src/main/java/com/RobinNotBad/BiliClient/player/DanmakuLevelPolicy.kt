package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.DanmakuElem
import com.RobinNotBad.BiliClient.model.DmSegMobileReply
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 弹幕「等级屏蔽」的纯逻辑（26.12.12，参考 PiliPlus 的 `danmakuWeight` 档位）。
 *
 * <h3>「等级」用的是哪个字段</h3>
 * 新版播放器走 protobuf 分段（`DanmakuElem`），这个结构里**没有单独的用户等级字段**；
 * 客户端和 PiliPlus 做「某等级以下的弹幕不看」时用的都是 `weight`（0-10）——
 * 也就是 web 端 XML 里 `p` 属性第 9 项（文档写作「弹幕的屏蔽等级：低于用户设定等级的弹幕
 * 将被屏蔽」）的同一个维度。所以这里的阈值与 B 站客户端的「弹幕等级屏蔽」是同一口径：
 * **`weight` 低于阈值就不显示**，0 = 不屏蔽（默认）。
 *
 * 局限（要写清楚，免得以后当成 bug 查）：`weight` 是服务端按弹幕语义算出来的档位，
 * 不等同于「发送者的账号等级 Lv1-Lv6」，两者只是取值都落在 0-10。想要严格的账号等级，
 * 只能去拉整段 XML 再按 dmid 匹配，手表上没人这么干。
 *
 * 生效时机：每次加载弹幕（进视频 / 切 P）时读一次设置并整段过滤，改完重进视频即生效。
 * 纯函数，单测见 `DanmakuLevelPolicyTest`。
 */
object DanmakuLevelPolicy {

    /** 存档键：`list_choose` 存字符串（与 [LiveDanmakuFactorPolicy] 同一套写法）。 */
    const val KEY = "player_danmaku_min_level"

    /** 默认 0 = 不屏蔽。 */
    const val DEFAULT = 0

    /** 阈值上限：`weight` 的取值范围就是 0-10。 */
    const val MAX_LEVEL = 10

    /** 设置页展示用的档位（与 [storedValues] 一一对应）。 */
    val displayNames = listOf("不屏蔽") + (1..MAX_LEVEL).map { "Lv$it" }

    /** 落盘用的档位值（list_choose 存字符串）。 */
    val storedValues = (0..MAX_LEVEL).map { it.toString() }

    /** 把任意阈值钳到 `0..`[MAX_LEVEL]。 */
    @JvmStatic
    fun sanitize(level: Int): Int = level.coerceIn(0, MAX_LEVEL)

    /** 解析存档字符串：空 / 非法按 [DEFAULT]。 */
    @JvmStatic
    fun parseStored(raw: String?): Int = sanitize(raw?.trim()?.toIntOrNull() ?: DEFAULT)

    /** 当前生效的阈值（读设置）。 */
    @JvmStatic
    fun fromPrefs(): Int = parseStored(SharedPreferencesUtil.getString(KEY, DEFAULT.toString()))

    /**
     * 这条弹幕该不该被等级屏蔽丢掉。
     *
     * @param weight   弹幕自带的档位（`DanmakuElem.weight`，0-10）
     * @param minLevel 用户设定的阈值；`<= 0` 表示不屏蔽
     */
    @JvmStatic
    fun isBlocked(weight: Int, minLevel: Int): Boolean {
        val min = sanitize(minLevel)
        if (min <= 0) return false
        return weight < min
    }

    /**
     * 过滤一个分段。
     *
     * 没有任何弹幕需要丢掉时**原样返回入参**（不白建一批对象）；否则返回新的
     * [DmSegMobileReply]，不改入参——调用方（窗口加载器 / 缓存）可能还持有同一份数据。
     */
    @JvmStatic
    fun filterSegment(segment: DmSegMobileReply, minLevel: Int): DmSegMobileReply {
        val min = sanitize(minLevel)
        if (min <= 0) return segment
        val elems = segment.elems ?: return segment
        val kept = ArrayList<DanmakuElem>(elems.size)
        var dropped = 0
        for (elem in elems) {
            if (elem != null && isBlocked(elem.weight, min)) {
                dropped++
            } else if (elem != null) {
                kept.add(elem)
            }
        }
        return if (dropped == 0) segment else DmSegMobileReply(kept)
    }

    /** 过滤一批分段（阈值 `<= 0` 时原样返回）。 */
    @JvmStatic
    fun filterSegments(segments: List<DmSegMobileReply>, minLevel: Int): List<DmSegMobileReply> {
        val min = sanitize(minLevel)
        if (min <= 0 || segments.isEmpty()) return segments
        var changed = false
        val result = ArrayList<DmSegMobileReply>(segments.size)
        for (segment in segments) {
            val filtered = filterSegment(segment, min)
            if (filtered !== segment) changed = true
            result.add(filtered)
        }
        return if (changed) result else segments
    }
}
