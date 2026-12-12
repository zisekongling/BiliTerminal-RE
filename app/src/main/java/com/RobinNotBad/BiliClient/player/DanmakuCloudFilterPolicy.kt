package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.DanmakuFilterRule
import com.RobinNotBad.BiliClient.model.DanmakuFilterRuleType
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.json.JSONArray

/**
 * 弹幕云屏蔽（26.12.12）：**账号云屏蔽规则** + **智能云屏蔽等级**。
 *
 * 两套东西都来自 PiliPlus，字段与语义按原样搬：
 *
 * 1. 规则（`lib/models/user/danmaku_rule.dart` 的 `RuleFilter`）：服务端一组 `SimpleRule`
 *    按 type 分成三桶——关键词（`contains`，**区分大小写**）、正则（剥掉 `/…/` 外壳后
 *    **不区分大小写**）、用户（比对弹幕的 `midHash`）。命中任一即不显示。
 * 2. 等级（`lib/pages/danmaku/view.dart`）：弹幕自带的 `weight`（0~10）低于设定等级就不显示，
 *    取 0 表示关闭。这一条**不需要联网**，只读设置。
 *
 * ## 为什么又是"快照 + 纯对象"
 *
 * 与 [DanmakuBlockWordPolicy] 同一套理由：判定跑在 DFM 渲染线程与逐条追加路径上，
 * 那里绝不能读 SharedPreferences / 编译正则。于是 [load] 只在
 * [DanmakuManager.configureAndPrepare]（调用方主线程）里调一次，之后只读不可变快照。
 *
 * 规则本身缓存在本地（`player_danmaku_cloud_filter_rules`，一段 JSON 数组，元素结构与服务端一致），
 * 所以**断网 / 未登录 / 接口挂了都不影响已有的屏蔽效果**——与 PiliPlus 拿 Hive 本地缓存
 * 兜住是同一个考虑。
 *
 * ## 与"弹幕屏蔽词"的分工
 *
 * 屏蔽词是本地随手填的一串词，归一化后不区分大小写地包含匹配，谁都能用；
 * 云规则是账号级的、跨端同步的，语义要和服务端保持一致（关键词**不**做归一化），
 * 两者互不干扰，各自独立生效。
 */
object DanmakuCloudFilterPolicy {

    /** 总开关：关掉时既不读规则也不按等级过滤（[load] 直接返回 [Snapshot.NONE]）。 */
    const val KEY_ENABLED: String = SettingsKeys.PLAYER_DANMAKU_CLOUD_FILTER_ENABLED

    /** 规则本地缓存（JSON 数组）。 */
    const val KEY_RULES: String = SettingsKeys.PLAYER_DANMAKU_CLOUD_FILTER_RULES

    /** 智能云屏蔽等级（0~10，0 = 关闭）。 */
    const val KEY_WEIGHT: String = SettingsKeys.PLAYER_DANMAKU_CLOUD_FILTER_WEIGHT

    /** 等级上限，与 B 站弹幕 weight 的取值范围（0~10）一致。 */
    const val MAX_WEIGHT = 10

    const val DEFAULT_WEIGHT = 0

    const val DEFAULT_ENABLED = true

    /**
     * 单条正则的最大长度。
     *
     * 手表上一条正则要跑过每条弹幕，写得又长又回溯的表达式能把渲染线程拖住；
     * 超长的直接不编译（规则仍然留在列表里，用户自己看得见），比默默卡顿好。
     */
    const val MAX_REGEX_LENGTH = 200

    /**
     * "weight 未知"的哨兵值。
     *
     * 解析层（[DanmakuCloudFilterParser]）拿到的 `BaseDanmaku` 只有文本和发送者 hash，
     * 没有 weight 字段，那里按这个值传入——等级过滤会跳过一个负值，
     * 于是"解析阶段只按规则过滤、追加阶段才按等级过滤"，两条路径不会互相误伤。
     */
    const val WEIGHT_UNKNOWN = -1

    /** 正则的外壳：服务端存的是 `/pattern/`（PiliPlus 也用同一条正则剥）。 */
    private val REGEX_SHELL = Regex("^/(.*)/$")

    /** 把 `/pattern/` 剥成 `pattern`；没有外壳时原样返回（只去首尾空白）。 */
    fun stripRegexShell(raw: String): String {
        val trimmed = raw.trim()
        val match = REGEX_SHELL.matchEntire(trimmed)
        return match?.groupValues?.get(1) ?: trimmed
    }

    fun clampWeight(value: Int): Int = when {
        value < 0 -> 0
        value > MAX_WEIGHT -> MAX_WEIGHT
        else -> value
    }

    /**
     * 一份编译好的云屏蔽快照。
     *
     * @param keywords 关键词（原样，不做归一化——服务端语义就是区分大小写的包含）
     * @param regexes  已编译、不区分大小写的正则
     * @param uids     发送者 hash（[DanmakuSelfStylePolicy.normalize] 归一化后的十六进制）
     * @param weightThreshold 智能云屏蔽等级，`<= 0` 表示不按等级过滤
     * @param ownHashes 本人弹幕的 hash 写法（十进制 + 十六进制）；命中者**一律不屏蔽**，
     *                  与 PiliPlus `if (!element.isSelf)` 只过滤别人的弹幕一致
     */
    class Snapshot(
        val keywords: List<String>,
        val regexes: List<Regex>,
        val uids: Set<String>,
        val weightThreshold: Int,
        val ownHashes: Set<String> = emptySet()
    ) {

        /** 有没有云端规则（关键词 / 正则 / 用户）；等级不算规则。 */
        val rulesEmpty: Boolean get() = keywords.isEmpty() && regexes.isEmpty() && uids.isEmpty()

        /** 整套云屏蔽是否什么都不做——此时调用方省掉包装 parser 的开销。 */
        val isEmpty: Boolean get() = rulesEmpty && weightThreshold <= 0

        /**
         * 这条弹幕是否应该**不显示**。
         *
         * @param text       弹幕正文（可为 null）
         * @param senderHash 弹幕的发送者 hash（`BaseDanmaku.userHash` / `DanmakuElem.midHash`）
         * @param weight     弹幕的 weight；传 [WEIGHT_UNKNOWN] 表示这条来源拿不到等级
         */
        fun shouldDrop(text: CharSequence?, senderHash: String?, weight: Int): Boolean {
            if (isEmpty) return false
            val hash = DanmakuSelfStylePolicy.normalize(senderHash)
            if (hash.isNotEmpty()) {
                // 自己发的弹幕不参与云屏蔽：屏蔽规则是给"别人刷屏"用的，
                // 把自己的弹幕也吞掉只会让人以为发送失败（PiliPlus 同样放过 isSelf）。
                if (ownHashes.isNotEmpty() && ownHashes.contains(hash)) return false
                if (uids.isNotEmpty() && uids.contains(hash)) return true
            }
            if (weightThreshold > 0 && weight >= 0 && weight < weightThreshold) return true
            if (rulesEmpty) return false
            val raw = text?.toString() ?: return false
            if (raw.isEmpty()) return false
            for (keyword in keywords) {
                if (raw.contains(keyword)) return true
            }
            for (regex in regexes) {
                if (regex.containsMatchIn(raw)) return true
            }
            return false
        }

        companion object {
            /** 空快照（什么都不屏蔽）。 */
            val NONE = Snapshot(emptyList(), emptyList(), emptySet(), 0)
        }
    }

    /**
     * 把服务端规则编译成快照。
     *
     * 每条规则都是**独立**的：一条正则写坏了只丢这一条（[MAX_REGEX_LENGTH] 或语法错误），
     * 不会让整批规则失效——用户删不掉别人的坏规则，但也不至于因此什么都拦不住。
     *
     * @param rules           服务端规则列表（可来自本地缓存）
     * @param weightThreshold 智能云屏蔽等级，越界会被 [clampWeight] 钳住
     * @param ownMid          本人 mid；`<= 0`（未登录）时不做"放过自己"的判断
     */
    fun build(
        rules: List<DanmakuFilterRule>,
        weightThreshold: Int,
        ownMid: Long = 0L
    ): Snapshot {
        val threshold = clampWeight(weightThreshold)
        if (rules.isEmpty() && threshold <= 0) return Snapshot.NONE
        val keywords = ArrayList<String>()
        val regexes = ArrayList<Regex>()
        val uids = LinkedHashSet<String>()
        for (rule in rules) {
            when (rule.type) {
                DanmakuFilterRuleType.KEYWORD -> {
                    val word = rule.filter.trim()
                    if (word.isNotEmpty()) keywords.add(word)
                }
                DanmakuFilterRuleType.REGEX -> {
                    val pattern = stripRegexShell(rule.filter)
                    if (pattern.isEmpty() || pattern.length > MAX_REGEX_LENGTH) continue
                    val regex: Regex? = try {
                        Regex(pattern, setOf(RegexOption.IGNORE_CASE))
                    } catch (e: Exception) {
                        null
                    }
                    if (regex != null) regexes.add(regex)
                }
                DanmakuFilterRuleType.UID -> {
                    val hash = DanmakuSelfStylePolicy.normalize(rule.filter)
                    if (hash.isNotEmpty()) uids.add(hash)
                }
            }
        }
        val own = LinkedHashSet<String>()
        if (ownMid > 0L) {
            own.add(DanmakuSelfStylePolicy.decimalHash(ownMid))
            own.add(DanmakuSelfStylePolicy.hexHash(ownMid))
        }
        return Snapshot(keywords, regexes, uids, threshold, own)
    }

    /**
     * 读设置并编译快照。**只能在调用方主线程调**（会做一次 SharedPreferences IO），
     * [DanmakuManager.configureAndPrepare] 是唯一入口。
     */
    fun load(): Snapshot {
        if (!isEnabled()) return Snapshot.NONE
        val rules = cachedRules()
        val weight = SharedPreferencesUtil.getInt(KEY_WEIGHT, DEFAULT_WEIGHT)
        return build(rules, weight, SharedPreferencesUtil.getLong(SettingsKeys.MID, 0L))
    }

    fun isEnabled(): Boolean = SharedPreferencesUtil.getBoolean(KEY_ENABLED, DEFAULT_ENABLED)

    /** 本地缓存的规则（规则管理页首屏用它，免得每次进来都先转圈）。 */
    fun cachedRules(): List<DanmakuFilterRule> =
        DanmakuFilterRule.listFromJson(SharedPreferencesUtil.getString(KEY_RULES, ""))

    /** 把最新规则写回本地缓存（规则管理页在拉取 / 增删成功后调用）。 */
    fun cache(rules: List<DanmakuFilterRule>) {
        val array = JSONArray()
        for (rule in rules) array.put(rule.toJson())
        SharedPreferencesUtil.putString(KEY_RULES, array.toString())
    }

    /**
     * 用户输入的 UID → 服务端存的过滤串（发送者 mid 的 CRC32 十六进制）。
     *
     * 服务端只认这个形态：弹幕下发的 `midHash` 就是它，直接存原始 mid 永远匹配不上。
     * 与 PiliPlus `controller.dart` 里 `getCrc32(ascii.encode(filter))` 是同一件事。
     *
     * @return 合法 UID 返回十六进制 hash；非数字 / 非正数返回 null（调用方据此拦下提交）
     */
    fun uidToFilter(raw: String): String? {
        val uid = raw.trim().toLongOrNull() ?: return null
        if (uid <= 0L) return null
        val hash = DanmakuSelfStylePolicy.hexHash(uid)
        return hash.ifEmpty { null }
    }
}
