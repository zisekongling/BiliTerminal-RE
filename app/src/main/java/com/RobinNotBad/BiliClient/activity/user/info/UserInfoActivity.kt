package com.RobinNotBad.BiliClient.activity.user.info

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.View

import androidx.annotation.Nullable
import androidx.fragment.app.Fragment
import androidx.viewpager.widget.ViewPager

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.adapter.dynamic.DynamicHolder
import com.RobinNotBad.BiliClient.adapter.viewpager.ViewPagerFragmentAdapter
import com.RobinNotBad.BiliClient.ui.appearance.PageSegmentPreferences
import com.RobinNotBad.BiliClient.ui.appearance.PageSegmentStrip

class UserInfoActivity : BaseActivity() {

    lateinit var udFragment: UserDynamicFragment
    private lateinit var strip: PageSegmentStrip
    private lateinit var viewPager: ViewPager

    @SuppressLint("MissingInflatedId", "InflateParams")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_user_detail_pager)

        val intent = intent
        val mid = intent.getLongExtra("mid", 114514)

        setPageName(UiText.of("用户信息"))

        // 教程改由 BaseActivity 按 Tutorials 注册表集中触发

        viewPager = findViewById(R.id.viewPager)

        val fragmentList: MutableList<Fragment> = ArrayList()
        udFragment = UserDynamicFragment.newInstance(mid)
        fragmentList.add(udFragment)
        val uvFragment = UserVideoFragment.newInstance(mid)
        fragmentList.add(uvFragment)
        val acFragment = UserArticleFragment.newInstance(mid)
        fragmentList.add(acFragment)
        val ufFragment = UserFavoriteFragment.newInstance(mid)
        fragmentList.add(ufFragment)
        // 最后一页「更多」（26.12.12）：分享主页 / 拉黑（解除）/ 举报（仅私有构建）
        fragmentList.add(UserMoreFragment.newInstance(mid))
        viewPager.offscreenPageLimit = fragmentList.size

        val vpfAdapter = ViewPagerFragmentAdapter(supportFragmentManager, fragmentList)

        viewPager.adapter = vpfAdapter
        strip = PageSegmentStrip(findViewById(R.id.headerPageSegments))
        strip.bind(pageLabels()) { index ->
            if (viewPager.currentItem != index) viewPager.setCurrentItem(index, false)
        }
        refreshStrip()

        // 标题随页面变化：用户信息-动态 / 用户信息-视频 / 用户信息-专栏 / 用户信息-收藏夹
        viewPager.addOnPageChangeListener(object : ViewPager.OnPageChangeListener {
            override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {}

            override fun onPageSelected(position: Int) {
                updatePageName(position)
                strip.render(position)
            }

            override fun onPageScrollStateChanged(state: Int) {}
        })
        updatePageName(viewPager.currentItem)

        findViewById<View>(R.id.loading).visibility = View.GONE

    }

    override fun onResume() {
        super.onResume()
        if (::strip.isInitialized) refreshStrip()
    }

    private fun refreshStrip() {
        strip.setShown(PageSegmentPreferences.isShown(PageSegmentPreferences.Page.USER_DETAIL))
        strip.render(viewPager.currentItem)
    }

    private fun pageLabels() = listOf(
        getString(R.string.uitext_dynamicactivity_001),
        getString(R.string.settingtext_searchsortactivity_001),
        getString(R.string.settingtext_searchsortactivity_003),
        getString(R.string.key_action_favorite),
        getString(R.string.btn_menu_more)
    )

    private fun updatePageName(position: Int) {
        val sub = pageLabels().getOrNull(position)
        setPageName(if (sub == null) getString(R.string.uitext_userinfoactivity_001)
            else getString(R.string.uitext_userinfoactivity_002, sub))
    }

    override fun rotaryScrollScope(): View? {
        if (!::viewPager.isInitialized || viewPager.adapter !is ViewPagerFragmentAdapter) return null
        val tutorial = findViewById<View>(R.id.text_tutorial_pager)
        if (tutorial != null && tutorial.visibility == View.VISIBLE) return tutorial
        val adapter = viewPager.adapter as ViewPagerFragmentAdapter
        val active = adapter.getFragment(viewPager.currentItem)
        val view = active?.view
        if (view != null && view.isShown) return view
        return findViewById(R.id.loading)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, @Nullable data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == DynamicHolder.GO_TO_INFO_REQUEST && resultCode == RESULT_OK) {
            if (data != null) {
                udFragment.onDynamicRemove(data.getIntExtra("position", 0) - 1)
            }
        }
    }
}