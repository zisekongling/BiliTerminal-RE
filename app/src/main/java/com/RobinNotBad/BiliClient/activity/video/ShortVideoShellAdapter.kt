package com.RobinNotBad.BiliClient.activity.video

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentPagerAdapter

/**
 * 外壳 pager 的适配器：第 0 页是短视频流（[ShortVideoFeedFragment]），
 * 第 1~3 页是视频详情 / 评论 / 相关推荐（[ShortVideoDetailPageFragment]）。
 *
 * **页码与 itemId 都不能跟着 aid 变**：26.10.21 真机上试过把 aid 编进 `getItemId`
 * 再 `notifyItemRangeChanged`，旧 Fragment 的视图被摘掉后新视图挂不回来，整页只剩背景色。
 * 现在 id 恒等于页码，换视频时由 [refreshDetailPages] 直接通知三个页面壳自己换内容。
 */
@Suppress("DEPRECATION")
class ShortVideoShellAdapter(
    activity: ShortVideoPlayerActivity,
    private val relatedEnabled: Boolean
) : FragmentPagerAdapter(
    activity.supportFragmentManager,
    BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT
) {

    /** 右侧详情三页当前的锚点 aid；0 表示短视频还没加载出来。 */
    var detailAid: Long = 0L
        private set

    /** 与 [detailAid] 配套的 bvid，详情页问接口时要用。 */
    var detailBvid: String? = null
        private set

    /** 页码 -> 页面壳。页面壳自己持有渲染节流，换视频只通知它换内容，不换 Fragment 实例。 */
    private val shells = HashMap<Int, Fragment>()

    /** 短视频流那页；外壳从这里取「当前这条视频」并转交播放完成回调。 */
    var feedFragment: ShortVideoFeedFragment? = null
        private set

    /** 只在还挂在页面里时可用：Fragment 被回收后引用会失效。 */
    val activeFeedFragment: ShortVideoFeedFragment?
        get() = feedFragment?.takeIf { it.isAdded }

    /** 不调用 getItem 创建新页面，未挂载时保持静止。 */
    internal fun pageView(position: Int) = shells[position]?.view

    override fun getCount(): Int = if (relatedEnabled) 4 else 3

    override fun getItem(position: Int): Fragment = shells.getOrPut(position) {
        if (position == 0) {
            ShortVideoFeedFragment().also { feedFragment = it }
        } else {
            ShortVideoDetailPageFragment.newInstance(position, detailAid, detailBvid)
        }
    }

    /** 页码与实例都保持稳定：换视频不走重建，避免滑到一半整页被移除再挂回来。 */
    override fun getItemPosition(obj: Any): Int = POSITION_UNCHANGED

    /**
     * 当前短视频换了：把右侧三页的页面壳热更新到新 aid。
     *
     * 不调用 `notifyDataSetChanged`：页面壳自己会节流重建子 Fragment，屏幕上的页面
     * 不会经历「移除 → 重建」的中间态。
     */
    fun refreshDetailPages(aid: Long, bvid: String?) {
        if (aid == detailAid && bvid == detailBvid) return
        detailAid = aid
        detailBvid = bvid
        for ((position, fragment) in shells) {
            if (position == 0) continue
            if (fragment.isAdded) {
                (fragment as ShortVideoDetailPageFragment).updateItem(aid, bvid)
            }
        }
    }

    /** 横向切换到详情/评论/相关推荐页时，唤醒该页按当前 aid 懒加载。 */
    fun onDetailPageSelected(position: Int) {
        if (position == 0) return
        val fragment = shells[position] as? ShortVideoDetailPageFragment ?: return
        fragment.onHostPageSelected()
    }
}
