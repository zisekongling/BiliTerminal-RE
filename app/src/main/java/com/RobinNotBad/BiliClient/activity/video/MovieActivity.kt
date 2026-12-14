package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.api.BangumiIndexApi

/**
 * 电影分区页（反馈 #291，26.11.29）：与番剧页共用一套实现，只把内容类型换成电影。
 *
 * 为什么是子类、而不是给 [BangumiActivity] 加一个 Intent 参数：菜单页（[com.RobinNotBad.BiliClient.activity.MenuActivity]
 * 的 `btnNames`）与启动页（同样按 `btnNames` 里的 Class 起页）都只认 Class、只额外传一个 `from`。
 * 用子类这两个入口一行都不用改，也不会出现「点击进电影、设成启动页却进了番剧」这种分叉。
 *
 * 与番剧页的差异由父类按 [BangumiIndexApi.SEASON_TYPE_MOVIE] 自动处理：
 * 只有「推荐 + 索引」两个页签（追番接口把 type=1 写死，拉回来全是番剧），
 * 推荐排序从「最多追番」换成「综合」，筛选默认键只铺电影那 4 组，
 * 页内搜索改走影视接口（`search_type=media_ft`）并且只留 `season_type=2` 的电影，
 * 不再沿用番剧搜索接口——那样搜出来的全是番剧（用户反馈的那个 bug）。
 */
class MovieActivity : BangumiActivity() {

    override val seasonType: Int get() = BangumiIndexApi.SEASON_TYPE_MOVIE
}
