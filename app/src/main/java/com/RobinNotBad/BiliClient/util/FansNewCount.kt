package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.FollowApi
import com.RobinNotBad.BiliClient.model.UserInfo

/**
 * 消息页「关注了我」旁边的**新增粉丝数**（26.12.12，用户要求）。
 *
 * <p>为什么不用 `x/relation/followers/unread/count`：那个接口确实直接给「自上次访问后新增的
 * 粉丝个数」，但文档写明**调用一次就重置未读**——为了在消息页显示一个数字就替用户把 B 站自己的
 * 「新粉丝」红点吃掉，代价太大（`docs/user/relation.md` §获取自己粉丝列表的未读状态）。
 *
 * <p>所以这里走**本地口径**：粉丝明细每条都带 `mtime`（对方关注我的时间，秒级、服务端时间），
 * 把「上次打开粉丝列表时看到的最新一条的 mtime」存下来，之后 `mtime` 比它大的人数就是新增。
 * 好处：不碰会重置的接口、不受设备时钟影响（两端都是服务端时间）。
 *
 * <p>代价（也是已和用户确认过的取舍）：
 * - 只翻前 [MAX_PAGES] 页（20 条/页，最多 100 人），超过 [DISPLAY_CAP] 就显示「99+」；
 * - 从没打开过「关注了我」的人没有基准，不显示数字（第一次打开即建立基准）；
 * - 换设备 / 清数据后基准丢失，从头再算。
 */
object FansNewCount {

    private const val TAG = "FansNewCount"

    /** 未知（没有基准 / 请求失败）：界面上不显示数字。 */
    const val UNKNOWN = -1

    /** 最多翻几页（每页 [FollowApi.RELATION_PAGE_SIZE] 条）。 */
    const val MAX_PAGES = 5

    /** 展示上限：超过它一律写「99+」。 */
    const val DISPLAY_CAP = 99

    /** 缓存有效期：10 分钟。消息页反复进出时不至于每次都发请求，又不至于让数字太陈旧。 */
    const val CACHE_TTL_MS = 10 * 60 * 1000L

    /** 基准：上次打开粉丝列表时看到的**最新一条** `mtime`（秒，服务端时间）。 */
    private const val KEY_SEEN_MTIME = "fans_seen_mtime"

    /** 上次算出来的新增数（内部缓存，不是用户设置）。 */
    private const val KEY_CACHE_COUNT = "fans_new_count"

    /** 上次计算的时刻（毫秒，本机时钟只用于「多久前算的」，不参与新旧判断）。 */
    private const val KEY_CACHE_AT = "fans_new_count_at"

    /**
     * 纯函数：列表里比 [sinceSec] 更晚关注我的人数。
     *
     * `mtime == 0`（字段缺失 / 解析不到）不参与计数——宁可少数一个，也不能把脏数据当成「刚刚关注」。
     */
    @JvmStatic
    fun countNew(users: List<UserInfo>?, sinceSec: Long): Int {
        if (users == null || sinceSec <= 0L) return 0
        var count = 0
        for (user in users) {
            if (user.mtime > 0L && user.mtime > sinceSec) count++
        }
        return count
    }

    /** 纯函数：这一批粉丝里最新的关注时间；都没有就返回 0。 */
    @JvmStatic
    fun maxMtime(users: List<UserInfo>?): Long {
        if (users == null) return 0L
        var newest = 0L
        for (user in users) {
            if (user.mtime > newest) newest = user.mtime
        }
        return newest
    }

    /**
     * 纯函数：卡片文字后面的角标内容。
     *
     * @return `null` = 不显示（未知或没有新增）；`"99+"` = 超过上限；否则是阿拉伯数字
     */
    @JvmStatic
    fun badgeText(count: Int): String? = when {
        count == UNKNOWN || count <= 0 -> null
        count > DISPLAY_CAP -> "99+"
        else -> count.toString()
    }

    /** 读缓存（不发请求）：[UNKNOWN] 表示没有可用的结果。 */
    @JvmStatic
    fun cached(): Int {
        if (SharedPreferencesUtil.sharedPreferences == null) return UNKNOWN
        if (SharedPreferencesUtil.getLong(KEY_SEEN_MTIME, 0L) <= 0L) return UNKNOWN
        val at = SharedPreferencesUtil.getLong(KEY_CACHE_AT, 0L)
        val count = SharedPreferencesUtil.getInt(KEY_CACHE_COUNT, UNKNOWN)
        if (count < 0) return UNKNOWN
        // 过期了也先把旧数画上，真正的重算由 refresh 去做（别让角标在刷新期间消失）
        return if (at > 0L) count else UNKNOWN
    }

    /** 正在算的闸：消息页下拉刷新与卡片刷新会同时进来，翻页循环重复发请求既慢又容易被风控。 */
    @Volatile
    private var inFlight = false

    /**
     * 算一次新增粉丝数（会发网络请求，必须在后台线程调）。
     *
     * 同一时刻只算一次：已经在算就直接返回缓存值（没有缓存返回 [UNKNOWN]），
     * 不排队、不等待，调用方拿到的是「上次的数字」，不会有重复请求。
     *
     * @param force true = 忽略缓存直接重算（下拉刷新用）
     * @return 新增人数；[UNKNOWN] 表示没有基准或这次没算出来
     */
    @JvmStatic
    fun refresh(force: Boolean): Int {
        if (SharedPreferencesUtil.sharedPreferences == null) return UNKNOWN
        val now = System.currentTimeMillis()
        if (!force) {
            val at = SharedPreferencesUtil.getLong(KEY_CACHE_AT, 0L)
            val cached = SharedPreferencesUtil.getInt(KEY_CACHE_COUNT, UNKNOWN)
            if (cached >= 0 && at > 0L && now - at in 0 until CACHE_TTL_MS) return cached
        }

        val since = SharedPreferencesUtil.getLong(KEY_SEEN_MTIME, 0L)
        if (since <= 0L) return UNKNOWN
        val mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        if (mid <= 0L) return UNKNOWN

        if (inFlight) return cached()
        inFlight = true
        return try {
            var count = 0
            var page = 1
            val users = ArrayList<UserInfo>()
            while (page <= MAX_PAGES) {
                users.clear()
                // 1 = 这一页没有结果（到底了）；0 = 拿到了
                val done = FollowApi.getFollowerList(mid, page, users)
                count += countNew(users, since)
                // 超过展示上限就没必要再翻了：卡片上写「99+」即可
                if (count > DISPLAY_CAP) break
                if (done == 1 || users.size < FollowApi.RELATION_PAGE_SIZE) break
                page++
            }
            SharedPreferencesUtil.putInt(KEY_CACHE_COUNT, count)
            SharedPreferencesUtil.putLong(KEY_CACHE_AT, now)
            count
        } catch (e: Exception) {
            // 隐私设置（22118）、断网、风控都会走到这里：保留上次的数字，别把角标抹掉
            Logu.w(TAG, "新增粉丝计算失败：${e.message}")
            UNKNOWN
        } finally {
            inFlight = false
        }
    }

    /**
     * 记下「这个列表我看过了」：把基准推到这批粉丝里**最新的关注时间**。
     *
     * <p>用 `mtime` 而不是本机当前时间当基准：两端都是服务端时间，设备时钟快/慢都不会算错。
     * 只往前走不后退——翻页拿到的是更早的一页，`maxMtime` 不会变小，但多一层保护省得哪天接口顺序变了。
     *
     * @return 是否真的更新了基准（列表为空 / 全缺 mtime 时为 false）
     */
    @JvmStatic
    fun markSeen(users: List<UserInfo>?): Boolean {
        if (SharedPreferencesUtil.sharedPreferences == null) return false
        val newest = maxMtime(users)
        if (newest <= 0L) return false
        val old = SharedPreferencesUtil.getLong(KEY_SEEN_MTIME, 0L)
        if (newest > old) SharedPreferencesUtil.putLong(KEY_SEEN_MTIME, newest)
        // 刚看过的这些都不算「新增」，缓存直接归零；下次重算会以新基准去数
        SharedPreferencesUtil.putInt(KEY_CACHE_COUNT, 0)
        SharedPreferencesUtil.putLong(KEY_CACHE_AT, System.currentTimeMillis())
        return true
    }
}
