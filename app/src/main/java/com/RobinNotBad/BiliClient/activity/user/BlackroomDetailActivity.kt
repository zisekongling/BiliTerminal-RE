package com.RobinNotBad.BiliClient.activity.user

import android.os.Bundle
import android.view.View
import android.widget.ImageView
import androidx.fragment.app.Fragment
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.reply.ReplyFragment
import com.RobinNotBad.BiliClient.adapter.viewpager.ViewPagerFragmentAdapter
import com.RobinNotBad.BiliClient.api.BlackroomApi
import com.RobinNotBad.BiliClient.api.ReplyApi
import com.RobinNotBad.BiliClient.model.BlockedUser
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * 社区小黑屋（封禁公示）详情页（26.12.12 新增；同日加评论页签）。
 *
 * 两页左右滑：第 0 页是处罚详情（[BlackroomDetailFragment]），第 1 页是评论区
 * （复用 [ReplyFragment]，`type = 6` = 小黑屋封禁信息、`oid` = 公示 id，
 * 出处 bilibili-API 公开快照 `docs/comment/readme.md`「评论区类型代码」表）。
 *
 * 结构与视频 / 动态 / 专栏详情同一套：`activity_simple_viewpager` + [ViewPagerFragmentAdapter]。
 * 评论数用详情接口的 `commentSum` 交给 [ReplyFragment]——它据此决定首屏空了要不要兜底重拉。
 *
 * 页面参数：`id`（公示 id，必需）、`title`（用户名，仅用于顶栏标题，缺省用页面名）。
 */
class BlackroomDetailActivity : BaseActivity() {

    private lateinit var loadingView: ImageView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple_viewpager)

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
        val fragments = ArrayList<Fragment>()

        val detail = BlackroomDetailFragment()
        detail.user = user
        fragments.add(detail)

        // 评论页：小黑屋评论区 type=6，oid 就是公示 id；没有「UP 主」概念，up_mid 传 0。
        // useWbi=false：小黑屋评论区只有不带 wbi 的 `x/v2/reply/main` 能拿到完整一页
        // （wbi/main 匿名 -403、旧接口只裁剪给 3 条，26.12.12 实测）。
        fragments.add(
            ReplyFragment.newInstance(
                user.id,
                ReplyApi.REPLY_TYPE_BLACKROOM,
                user.commentSum,
                -1L,
                0L,
                useWbi = false
            )
        )

        findViewById<ViewPager>(R.id.viewPager).adapter =
            ViewPagerFragmentAdapter(supportFragmentManager, fragments)
        loadingView.visibility = View.GONE
    }

    private fun showLoadError() {
        loadingView.setImageResource(R.mipmap.loading_2233_error)
        MsgUtil.showMsg(getString(R.string.blackroom_detail_load_failed))
    }
}
