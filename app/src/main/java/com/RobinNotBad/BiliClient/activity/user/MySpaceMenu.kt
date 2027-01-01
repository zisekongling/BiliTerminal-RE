package com.RobinNotBad.BiliClient.activity.user

import com.RobinNotBad.BiliClient.util.UiText

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.user.favorite.FavoriteFolderListActivity
import com.RobinNotBad.BiliClient.util.OptionalFeatures

/**
 * 「我的」页面的功能入口定义：key → 图标 / 文案 / 跳转。
 *
 * 主列表（[MySpaceActivity]）与更多列表（[MySpaceMoreActivity]）共用同一份定义，
 * 避免跳转逻辑写两遍；顺序与分区由 `MySpaceConfig` 决定。
 */
object MySpaceMenu {

    data class Item(val key: String, val iconRes: Int, val label: String)

    /**
     * 内置入口定义。
     *
     * 可选功能追加的入口不在这里：它们由 [OptionalFeatures.mySpaceEntries] 提供、经 [itemsOf]
     * 拼在后面，公开构建（没有可选功能）下 [itemsOf] 就是这份表。
     */
    val ITEMS: List<Item> = listOf(
        Item("follow", R.drawable.icon_menu_follow, UiText.of("关注")),
        Item("watch_later", R.drawable.icon_menu_bookmark, UiText.of("稍后再看")),
        Item("recent_likes", R.drawable.icon_like_0, UiText.of("最近点赞")),
        Item("recent_coins", R.drawable.icon_coin_0, UiText.of("最近投币")),
        Item("favorite", R.drawable.icon_star, UiText.of("收藏")),
        Item("bangumi", R.drawable.icon_menu_movie, UiText.of("追番列表")),
        Item("history", R.drawable.icon_history, UiText.of("历史记录")),
        // 观看报告（26.12.06）：数据全在本机算，入口紧跟「历史记录」
        Item("watch_report", R.drawable.icon_menu_bars, UiText.of("观看报告")),
        // 黑名单（26.12.12）：看自己拉黑了谁、逐条解除；与「关注」是同一类关系管理
        Item("black_list", R.drawable.icon_setting_person_blocked, UiText.of("黑名单")),
        Item("creative", R.drawable.icon_creative_center, UiText.of("创作中心")),
        Item("vip", R.drawable.icon_vip_crown, UiText.of("大会员")),
        Item("login_record", R.drawable.icon_menu_clock, UiText.of("登录记录")),
        Item("coin_log", R.drawable.icon_coin_0, UiText.of("硬币变化记录")),
        Item("exp_log", R.drawable.icon_menu_trend, UiText.of("经验变化记录")),
        Item("edit_profile", R.drawable.icon_setting_idcard, UiText.of("编辑个人资料"))
    )

    private val BY_KEY: Map<String, Item> = ITEMS.associateBy { it.key }

    /** 内置项 + 可选功能追加的入口；公开构建里就是 [ITEMS]。 */
    fun itemsOf(context: Context): List<Item> {
        val extra = OptionalFeatures.mySpaceEntries(context)
        if (extra.isEmpty()) return ITEMS
        return ITEMS + extra.map { Item(it.key, it.iconRes, it.label) }
    }

    fun itemOf(context: Context, key: String): Item? =
        BY_KEY[key] ?: itemsOf(context).firstOrNull { it.key == key }

    /**
     * 取某个入口的图标：私有构建里若带了 `icon_myspace_<key>` 就用它，
     * 否则回退到 [Item.iconRes]（公开仓库里的那套）。
     *
     * 这样公开构建不依赖私有资源，缺私有功能时图标也不会空。
     */
    fun iconOf(context: Context, item: Item): Int =
        context.resources.getIdentifier("icon_myspace_${item.key}", "drawable", context.packageName)
            .takeIf { it != 0 } ?: item.iconRes

    fun labelOf(context: Context, key: String): String = itemOf(context, key)?.label ?: key

    /** 执行功能入口，两个页面共用；[mid] 供「关注」使用。 */
    fun open(activity: Activity, key: String, mid: Long) {
        // 可选功能的入口由私有侧自己跳页面；它不认这个 key 时才走下面的内置分支
        if (OptionalFeatures.openMySpaceEntry(activity, key, mid)) return
        when (key) {
            "follow" -> activity.startActivity(
                Intent(activity, FollowUsersActivity::class.java)
                    .putExtra("mid", mid)
                    .putExtra("mode", 0)
            )

            "watch_later" -> activity.startActivity(Intent(activity, WatchLaterActivity::class.java))
            "recent_likes", "recent_coins" -> activity.startActivity(
                Intent(activity, RecentInteractionActivity::class.java)
                    .putExtra(RecentInteractionActivity.EXTRA_KIND, key)
            )
            "favorite" -> activity.startActivity(Intent(activity, FavoriteFolderListActivity::class.java))
            "bangumi" -> activity.startActivity(Intent(activity, FollowingBangumisActivity::class.java))
            "history" -> activity.startActivity(Intent(activity, HistoryActivity::class.java))
            "watch_report" -> activity.startActivity(Intent(activity, WatchReportActivity::class.java))
            "black_list" -> activity.startActivity(Intent(activity, BlackListActivity::class.java))
            "creative" -> activity.startActivity(Intent(activity, CreativeCenterActivity::class.java))
            "vip" -> activity.startActivity(Intent(activity, VipActivity::class.java))
            "login_record" -> activity.startActivity(Intent(activity, LoginRecordActivity::class.java))
            "coin_log" -> activity.startActivity(Intent(activity, CoinLogActivity::class.java))
            "exp_log" -> activity.startActivity(Intent(activity, ExpLogActivity::class.java))
            "edit_profile" -> activity.startActivity(Intent(activity, EditProfileActivity::class.java))
        }
    }
}
