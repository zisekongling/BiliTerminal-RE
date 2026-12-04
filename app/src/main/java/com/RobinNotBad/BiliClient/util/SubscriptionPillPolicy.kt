package com.RobinNotBad.BiliClient.util

/**
 * 顶栏「订阅胶囊」的显示判定，收藏夹页与合集详情页共用，只此一处。
 *
 * <p>为什么单独抽出来：26.12.04 用户报「我的订阅 → 点进收藏夹，顶栏空着，没有已订阅按钮」。
 * 查下来收藏夹页是好的，空的是**合集**详情页——那一页当时压根没有订阅入口（19/20 条订阅都是
 * 合集 type=21，用户点到的就是它）。补入口时把「该不该显示」「查到的是不是已订阅」这两条判断
 * 收进这里，避免两页各写一份、日后又只改一边。
 *
 * <p>口径（与收藏夹页 39ef431d 一致）：**只有「未登录」和「没有有效 id」才不给入口**；
 * 状态查不到不算不给入口——退回「订阅」态让用户点一下拿服务端提示，比整颗胶囊消失好。
 */
object SubscriptionPillPolicy {

    /**
     * 该不该在顶栏放订阅胶囊。
     *
     * @param itemId 收藏夹 media_id 或合集 season_id
     * @param mid 当前登录账号；0 表示未登录
     */
    fun shouldShowPill(itemId: Long, mid: Long): Boolean = itemId > 0L && mid != 0L

    /**
     * 查到的状态算不算「已订阅」。
     *
     * <p>只看 fav_state 不看 code 会把失败响应（fav_state 默认 0、code 却非 0）错当成未订阅，
     * 所以两个条件都要满足；[com.RobinNotBad.BiliClient.api.SubscriptionApi.getSeasonFavState]
     * 拿不到 fav_state 时回退翻「我的订阅」，两条路都失败也返回 code=0 + state=0（按未订阅处理）。
     */
    fun isSubscribed(code: Int, favState: Int): Boolean = code == 0 && favState == 1
}
