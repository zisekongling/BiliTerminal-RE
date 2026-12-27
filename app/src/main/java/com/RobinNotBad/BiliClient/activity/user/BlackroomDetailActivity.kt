package com.RobinNotBad.BiliClient.activity.user

import android.os.Bundle
import android.view.View
import android.widget.ImageView
import androidx.fragment.app.Fragment
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.adapter.viewpager.ViewPagerFragmentAdapter
import com.RobinNotBad.BiliClient.ui.widget.SafeViewPager
import com.RobinNotBad.BiliClient.api.BlackroomApi
import com.RobinNotBad.BiliClient.model.BlockedUser
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures

/**
 * 社区小黑屋（封禁公示）详情页（26.12.12 新增）。
 *
 * 第 0 页是处罚详情（[BlackroomDetailFragment]）；评论页由
 * [OptionalFeatures.blackroomCommentFragment] 决定要不要加——私有侧提供时多一页，
 * 公开构建返回 null，页面就只有详情一页。
 *
 * 结构与视频 / 动态 / 专栏详情同一套：`activity_simple_viewpager` + [ViewPagerFragmentAdapter]。
 * 评论页要从这里取公示 id 与评论数，所以本 Activity 实现
 * [OptionalFeatures.BlackroomCommentHost]（id 与评论数都是公开接口返回的字段）。
 *
 * 页面参数：`id`（公示 id，必需）、`title`（用户名，仅用于顶栏标题，缺省用页面名）。
 */
class BlackroomDetailActivity : BaseActivity(), OptionalFeatures.BlackroomCommentHost {

    private lateinit var loadingView: ImageView
    private var blockedUser: BlockedUser? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple_viewpager)
        findViewById<SafeViewPager>(R.id.viewPager).roundScrollingPages = true

        val id = intent.getLongExtra("id", 0)
        val name = intent.getStringExtra("title").orEmpty()
        setPageName(name.ifEmpty { getString(R.string.pagename_blackroom_detail) })

        loadingView = findViewById(R.id.loading)
        if (id <= 0) {
            showLoadError()
            return
        }
        load(id)
    }

    private fun load(id: Long) {
        CenterThreadPool.run {
            var user: BlockedUser? = null
            var error: Exception? = null
            try {
                user = BlackroomApi.getBlockedDetail(id)
            } catch (e: Exception) {
                error = e
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (error != null) {
                    report(error)
                    showLoadError()
                    return@runOnUiThread
                }
                if (user == null) {
                    showLoadError()
                    return@runOnUiThread
                }
                render(user)
            }
        }
    }

    private fun render(user: BlockedUser) {
        blockedUser = user
        val fragments = ArrayList<Fragment>()

        val detail = BlackroomDetailFragment()
        detail.user = user
        fragments.add(detail)

        // 评论页（可选私有功能）：公开构建返回 null，这一页就不出现。
        OptionalFeatures.blackroomCommentFragment(this)?.let { fragments.add(it) }

        findViewById<ViewPager>(R.id.viewPager).adapter =
            ViewPagerFragmentAdapter(supportFragmentManager, fragments)
        loadingView.visibility = View.GONE
    }

    override fun blackroomCommentOid(): Long = blockedUser?.id ?: 0L

    override fun blackroomCommentCount(): Int = blockedUser?.commentSum ?: 0

    private fun showLoadError() {
        loadingView.setImageResource(R.mipmap.loading_2233_error)
        MsgUtil.showMsg(getString(R.string.blackroom_detail_load_failed))
    }
}
