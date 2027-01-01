package com.RobinNotBad.BiliClient.activity

import com.RobinNotBad.BiliClient.util.UiText

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.FragmentPagerAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.api.EmoteApi
import com.RobinNotBad.BiliClient.model.Emote
import com.RobinNotBad.BiliClient.model.EmotePackage
import com.RobinNotBad.BiliClient.ui.appearance.SegmentedBarStyle
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomGridManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayout.OnTabSelectedListener
import androidx.appcompat.widget.TooltipCompat

class EmoteActivity : BaseActivity() {

    private var iconRequests: EmoteIconRequests<CustomTarget<Drawable>>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_emote)

        val loading = findViewById<ImageView>(R.id.loading)
        val tabLayout = findViewById<TabLayout>(R.id.tl_tab)
        val viewPager = findViewById<ViewPager>(R.id.viewPager)
        // TabLayout 刻意不设背景色，让它继承页面主题底色（正例见 UpdateHistoryActivity 的 TabLayout：
        // 全工程只有它另一个 TabLayout，也从不设背景，天然跟主题）。
        // 原先这里用 ColorScheme.getPlayerBg() 刷底色，那是**播放器的纯黑播放区**颜色，
        // 在全部 7 套主题里恒为 0xFF000000（亮色模式也照抄暗色表），于是知乎蓝这类浅底色主题下
        // 表情标题栏成了一条突兀的黑带（反馈 #113）。默认主题看不出来，是因为页面底色本身就是黑。
        val onScrollListener = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
            }
        }

        CenterThreadPool.run {
            try {
                var from = intent.getStringExtra("from")
                if (from == null) from = EmoteApi.BUSINESS_REPLY

                // business=im（私信）面板不一定对网页 Cookie 开放：空包/非 0 码时由 API 层回落到 reply
                val packages = EmoteApi.getEmotesWithFallback(from)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    loading.visibility = View.GONE
                    if (packages.isEmpty()) {
                        // 面板为空时不要拿 null 去建 adapter（原实现会在这里 NPE）
                        MsgUtil.showMsg(getString(R.string.social_emote_panel_empty))
                        finish()
                        return@runOnUiThread
                    }
                    viewPager.adapter = PagerAdapter(supportFragmentManager, packages) { origin ->
                        origin.setOnListScroll(onScrollListener)
                        origin
                    }
                    tabLayout.setupWithViewPager(viewPager)
                    tabLayout.isInlineLabel = true
                    tabLayout.addOnTabSelectedListener(object : OnTabSelectedListener {
                        override fun onTabSelected(tab: TabLayout.Tab) {
                            tab.tabLabelVisibility = TabLayout.TAB_LABEL_VISIBILITY_LABELED
                        }

                        override fun onTabUnselected(tab: TabLayout.Tab) {
                            // 图标没加载出来时继续显示文字，避免非选中页签既无图标又无文字。
                            tab.tabLabelVisibility = if (tab.icon != null)
                                TabLayout.TAB_LABEL_VISIBILITY_UNLABELED else TabLayout.TAB_LABEL_VISIBILITY_LABELED
                        }

                        override fun onTabReselected(tab: TabLayout.Tab) {
                            tab.tabLabelVisibility = TabLayout.TAB_LABEL_VISIBILITY_LABELED
                        }
                    })
                    tabLayout.tabIconTint = null
                    // 表情分类页签：玻璃轨道 + 选中格子的主色胶囊（设计稿 E 方案）
                    SegmentedBarStyle.styleTabs(tabLayout)
                    loadTabIcons(tabLayout, packages)
                }
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (e: Exception) {
                runOnUiThread { if (!isFinishing && !isDestroyed) MsgUtil.err(e) }
            }
        }
    }

    private fun loadTabIcons(layout: TabLayout, packages: List<EmotePackage>) {
        // 在主线程取得跟随页面的请求管理器。图标仅用于页签，按栏高限制解码尺寸。
        val manager = GlideUtil.with(layout)
        val requests = EmoteIconRequests<CustomTarget<Drawable>> { manager.clear(it) }
        iconRequests = requests
        val size = resources.getDimensionPixelSize(R.dimen.segmented_bar_min)
        packages.forEachIndexed { index, pack ->
            val tab = layout.getTabAt(index) ?: return@forEachIndexed
            tab.text = pack.text
            val target = object : CustomTarget<Drawable>(size, size) {
                override fun onResourceReady(resource: Drawable, transition: Transition<in Drawable>?) {
                    if (requests.closed || isFinishing || isDestroyed || layout.getTabAt(index) !== tab) return
                    tab.setIcon(resource)
                    if (index != layout.selectedTabPosition)
                        tab.tabLabelVisibility = TabLayout.TAB_LABEL_VISIBILITY_UNLABELED
                }

                override fun onLoadCleared(placeholder: Drawable?) {
                    // Glide 回收前先解除显示引用，不能让页签继续绘制已回池的位图。
                    if (layout.getTabAt(index) !== tab) return
                    tab.setIcon(null)
                    tab.tabLabelVisibility = TabLayout.TAB_LABEL_VISIBILITY_LABELED
                }

                override fun onLoadFailed(errorDrawable: Drawable?) {
                    onLoadCleared(null)
                    Logu.w("EmoteActivity", "加载表情列表图标失败")
                }
            }
            try {
                requests.start(target) { manager.asDrawable().load(pack.url).into(it) }
            } catch (e: RuntimeException) {
                Logu.w("EmoteActivity", "启动表情列表图标请求失败")
            }
        }
    }

    override fun onDestroy() {
        iconRequests?.close()
        iconRequests = null
        super.onDestroy()
    }

    class PagerAdapter(
        fm: FragmentManager,
        private val emotes: List<EmotePackage>,
        private val handler: FragmentHandler
    ) : FragmentPagerAdapter(fm) {

        fun interface FragmentHandler {
            fun handleCreateFragment(origin: EmoteFragment): Fragment
        }

        override fun getItem(position: Int): Fragment {
            return handler.handleCreateFragment(EmoteFragment.newInstance(emotes[position]))
        }

        override fun getCount(): Int {
            return emotes.size
        }
    }

    class EmoteFragment : Fragment() {
        private var emotePackage: EmotePackage? = null
        private var recyclerView: RecyclerView? = null
        private var hasListener: Boolean = false
        private var onListScroll: RecyclerView.OnScrollListener? = null

        companion object {
            @JvmStatic
            fun newInstance(emotePackage: EmotePackage): EmoteFragment {
                val emoteFragment = EmoteFragment()
                val bundle = Bundle()
                bundle.putParcelable("emotePackage", emotePackage)
                emoteFragment.arguments = bundle
                return emoteFragment
            }
        }

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val bundle = arguments
            if (bundle != null) {
                this.emotePackage = bundle.getParcelable("emotePackage")
            }
        }

        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
            return inflater.inflate(R.layout.fragment_simple_list, container, false)
        }

        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)

            this.recyclerView = view.findViewById(R.id.recyclerView)
            val layoutManager = CustomGridManager(requireContext(), 4, RecyclerView.VERTICAL, false)
            layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    return if (emotePackage!!.type == 4) 2 else emotePackage!!.emotes[position].size
                }
            }
            recyclerView!!.layoutManager = layoutManager
            if (onListScroll != null) {
                hasListener = true
                recyclerView!!.addOnScrollListener(onListScroll!!)
            }

            val adapter = EmoteAdapter(emotePackage!!, requireContext())
            adapter.setOnClickEmote { emote ->
                requireActivity().setResult(RESULT_OK, Intent().putExtra("text", emote.name))
                requireActivity().finish()
            }
            recyclerView!!.addItemDecoration(
                GridSpacingItemDecoration(
                    4,
                    resources.getDimensionPixelSize(R.dimen.grid_spacing),
                    true
                )
            )
            recyclerView!!.adapter = adapter
        }

        fun setOnListScroll(onScrollListener: RecyclerView.OnScrollListener?) {
            if (this.onListScroll == null) this.onListScroll = onScrollListener
        }

        override fun onDestroyView() {
            super.onDestroyView()
            if (this.onListScroll != null && hasListener)
                recyclerView!!.removeOnScrollListener(onListScroll!!)
        }
    }

    class GridSpacingItemDecoration(
        private val spanCount: Int,
        private val spacing: Int,
        private val includeEdge: Boolean
    ) : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
            val position = parent.getChildAdapterPosition(view)
            val column = position % spanCount

            if (includeEdge) {
                outRect.left = spacing - column * spacing / spanCount
                outRect.right = (column + 1) * spacing / spanCount

                if (position < spanCount) {
                    outRect.top = spacing
                }
                outRect.bottom = spacing
            } else {
                outRect.left = column * spacing / spanCount
                outRect.right = spacing - (column + 1) * spacing / spanCount
                if (position >= spanCount) {
                    outRect.top = spacing
                }
            }
        }
    }

    class EmoteAdapter(
        private val emotePackage: EmotePackage,
        private val context: Context
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private var listener: OnClickEmoteListener? = null

        fun interface OnClickEmoteListener {
            fun onClickEmote(emote: Emote)
        }

        fun setOnClickEmote(listener: OnClickEmoteListener?) {
            this.listener = listener
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return if (viewType == 1) Holder(ImageView(context)) else TextHolder(TextView(context))
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val emote = emotePackage.emotes[position]
            if (holder is Holder) {
                // 26.11.16 崩溃 #356：这里原本是 Glide.with(context)，context 是 requireContext() 给的
                // Activity，面板销毁后仍被复用的行再绑一次就抛「You cannot start a load for a
                // destroyed activity」。改走 GlideUtil.with(view)：宿主 Activity 还活着就绑它的生命周期，
                // 已销毁 / 正在 finish 时回落 Application 级，与 UserListAdapter 同一套防护。
                GlideUtil.with(holder.itemView).asDrawable()
                    .transition(GlideUtil.getTransitionOptions())
                    .load(GlideUtil.url(emote.url))
                    .into(holder.itemView)
                holder.itemView.setOnClickListener {
                    listener?.onClickEmote(emote)
                }
            } else {
                val textHolder = holder as TextHolder
                textHolder.itemView.isSingleLine = true
                textHolder.itemView.ellipsize = TextUtils.TruncateAt.END
                textHolder.itemView.text = emote.name
                textHolder.itemView.setOnClickListener {
                    listener?.onClickEmote(emote)
                }
            }
            TooltipCompat.setTooltipText(
                holder.itemView,
                emote.alias ?: emote.name
            )
        }

        override fun getItemCount(): Int {
            return emotePackage.emotes.size
        }

        override fun getItemViewType(position: Int): Int {
            return if (emotePackage.type == 4) 0 else 1
        }

        class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val itemView: ImageView = itemView as ImageView
        }

        class TextHolder(itemView: TextView) : RecyclerView.ViewHolder(itemView) {
            val itemView: TextView = itemView
        }
    }
}
