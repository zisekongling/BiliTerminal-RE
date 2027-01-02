package com.RobinNotBad.BiliClient.activity.video.series

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.video.VideoCardHolder
import com.RobinNotBad.BiliClient.adapter.video.VideoCardMenu
import com.RobinNotBad.BiliClient.api.SeriesApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.player.CollectionResumePolicy
import com.RobinNotBad.BiliClient.player.CollectionResumeStore
import com.RobinNotBad.BiliClient.ui.appearance.VideoCardLayouts
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.ResumeMark
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestOptions

class SeriesInfoActivity : RefreshListActivity() {

    private var seriesType: String = ""
    private var seriesMid: Long = 0
    private var seriesId: Int = 0
    private var seriesName: String = ""
    private var seriesCover: String = ""
    private var seriesIntro: String = ""
    private var seriesTotal: String = ""
    private var adapter: SeriesVideoAdapter? = null
    /** 「上次在这个系列里看到的那一集」；0 表示没有可用记录（不标、不定位）。 */
    private var resumeAid = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        seriesType = intent.getStringExtra("type") ?: "series"
        seriesMid = intent.getLongExtra("mid", 0)
        seriesId = intent.getIntExtra("sid", 0)
        seriesName = intent.getStringExtra("name") ?: UiText.of("系列详情")
        seriesCover = intent.getStringExtra("cover") ?: ""
        seriesIntro = intent.getStringExtra("intro") ?: ""
        seriesTotal = intent.getStringExtra("total") ?: ""

        setPageName(seriesName)

        loadData(1)
        setOnRefreshListener { loadData(1) }
        setOnEmptyRetry { loadData(1) }
        setOnLoadMoreListener {
            loadData(it)
        }
    }

    private fun loadData(page: Int) {
        CenterThreadPool.run {
            try {
                val videoList = ArrayList<VideoCard>()
                val pageInfo = SeriesApi.getSeriesInfo(seriesType, seriesMid, seriesId, page, videoList)

                if (page == 1) {
                    if (videoList.isEmpty()) {
                        runOnUiThread {
                            showEmptyView()
                            setRefreshing(false)
                        }
                        return@run
                    }

                    runOnUiThread {
                        resumeAid = resolveResumeAid(videoList.map { it.aid })
                        adapter = SeriesVideoAdapter(
                            this@SeriesInfoActivity,
                            videoList,
                            { resumeAid },
                            { card -> onCardClicked(card) }
                        )
                        setAdapter(adapter!!)
                        // 定位放在 setAdapter 之后：scrollToPosition 只是登记「下次布局时滚到哪」。
                        scrollToResumePosition()
                        setRefreshing(false)
                        hideEmptyView()
                    }
                } else {
                    runOnUiThread {
                        val oldSize = adapter?.itemCount ?: 0
                        adapter?.addData(videoList)
                        adapter?.notifyItemRangeInserted(oldSize, videoList.size)
                        // 本页是分页加载的：「上次看到」的那一集可能在后一页，翻页后才第一次出现。
                        // 只有目标真的变了才重画（与 onResume 同一口径），否则每次翻页都整表刷新。
                        val current = adapter
                        if (current != null) {
                            val target = resolveResumeAid(current.loadedAids())
                            if (target != resumeAid) {
                                resumeAid = target
                                current.notifyDataSetChanged()
                            }
                        }
                        onLoadComplete()
                        setRefreshing(false)
                    }

                    if (videoList.size < pageInfo.return_ps) {
                        bottom = true
                    }
                }
            } catch (e: Exception) {
                if (page == 1) {
                    runOnUiThread {
                        showEmptyView()
                        setRefreshing(false)
                    }
                } else {
                    loadFail(e)
                }
                e.printStackTrace()
            }
        }
    }

    /**
     * 回到系列页时，只有「上次看到的那一集」真的变了才重新定位（与合集详情同一口径）。
     *
     * 观看动作发生在别的页面（详情页 / 播放器），记录可能已经变了；但用户自己滑到第 20 集、
     * 接个电话再回来时记录没变，不能也被拽回第 5 集。首次进入时数据还没回来，这里是 no-op。
     */
    override fun onResume() {
        super.onResume()
        val current = adapter ?: return
        val target = resolveResumeAid(current.loadedAids())
        if (target == resumeAid) return
        resumeAid = target
        // 「上次看到」标记画在列表项上，目标变了要重画那一行
        current.notifyDataSetChanged()
        scrollToResumePosition()
    }

    /**
     * 进入系列页时该定位到哪一集。
     *
     * 判定逻辑全部在 [CollectionResumePolicy]（纯函数，有单测）：这里只负责把「本地记录」
     * 和「本页已加载的全部 aid」两样现实数据喂进去。系列页没有「从哪个视频点进来」的入参，
     * 回落值一律是 0（不标、不定位）。
     */
    private fun resolveResumeAid(memberAids: List<Long>): Long {
        if (seriesId <= 0) return 0L
        return CollectionResumePolicy.resolveTargetAid(
            fromAid = 0L,
            seasonId = seriesId.toLong(),
            record = CollectionResumeStore.readSeries(seriesType, seriesMid, seriesId),
            memberAids = memberAids
        )
    }

    /** 把列表滚到「上次看到的那一集」；没有数据 / 记录失效 / 不在本系列时不动。 */
    private fun scrollToResumePosition() {
        val position = adapter?.positionOfAid(resumeAid) ?: -1
        if (position >= 0) recyclerView.layoutManager?.scrollToPosition(position)
    }

    /** 点卡片：先记下「这个系列停在 aid 这一集」，再照原样进视频详情页。 */
    private fun onCardClicked(videoCard: VideoCard) {
        CollectionResumeStore.saveSeries(seriesType, seriesMid, seriesId, videoCard.aid)
        TerminalContext.getInstance().enterVideoDetailPage(this, videoCard.aid, videoCard.bvid)
    }

    class SeriesVideoAdapter(
        private val context: Context,
        private val data: MutableList<VideoCard>,
        /** 当前「上次看到」的那一集；每次绑定都重读，页面在前台时记录变了也能重画标记。 */
        private val resumeAidProvider: () -> Long,
        /** 点卡片时执行（宿主页负责记续播 + 跳转）。 */
        private val onCardClick: (VideoCard) -> Unit
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        fun addData(newData: List<VideoCard>) {
            data.addAll(newData)
        }

        /** 本页已加载的全部 aid（按展示顺序）。 */
        fun loadedAids(): List<Long> = data.map { it.aid }

        /**
         * 目标 aid 在 Adapter 里的 item 下标；-1 表示这集不在已加载的列表里。
         *
         * position 0 是系列信息卡，数据从 1 开始——与 [onBindViewHolder] 里的 `position - 1` 对应。
         */
        fun positionOfAid(aid: Long): Int {
            val index = data.indexOfFirst { it.aid == aid }
            return if (index < 0) -1 else index + 1
        }

        override fun getItemViewType(position: Int): Int {
            return if (position == 0) -1 else 0
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return if (viewType == -1) {
                val view = LayoutInflater.from(context).inflate(R.layout.cell_collection_info, parent, false)
                SeriesInfoHolder(view)
            } else {
                val view = VideoCardLayouts.inflateCard(LayoutInflater.from(context), parent)
                VideoCardHolder(view)
            }
        }

        @SuppressLint("SetTextI18n")
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder is VideoCardHolder) {
                val videoCard = data[position - 1]
                holder.showVideoCard(videoCard, context)
                if (videoCard.aid == resumeAidProvider()) {
                    // 标记文案与拼法统一走 ResumeMark（合集详情、缓存列表用的是同一份），
                    // 它内部是 Spannable 拼接：showVideoCard 可能给标题套了颜色 span，转成 String 会丢。
                    holder.title.text = ResumeMark.withTitle(context, holder.title.text)
                }
                // 点击与长按都交给 VideoCardHolder.bindClick：长按回落「长按快捷操作」菜单
                // （稍后再看 / 收藏 / 缓存等），与合集详情、视频列表用的是同一套；
                // 点击改成宿主页的回调（记续播 + 照原样进详情页）。
                holder.bindClick(videoCard, context, position, object : View.OnLongClickListener {
                    override fun onLongClick(v: View): Boolean =
                        VideoCardMenu.availableFor(videoCard) && VideoCardMenu.show(context, videoCard)
                })
                holder.setCustomClickCallback { onCardClick(videoCard) }
                // 右下角三点（26.12.10，「还原B站」布局才有）：与长按弹同一个菜单
                holder.bindMoreButton(VideoCardMenu.availableFor(videoCard)) {
                    VideoCardMenu.show(context, videoCard)
                }
            } else if (holder is SeriesInfoHolder) {
                val activity = context as SeriesInfoActivity
                holder.name.text = activity.seriesName
                holder.desc.text = activity.seriesIntro.ifEmpty { UiText.of("这里没有简介哦") }
                // 反馈 #1015：seriesTotal 是视频个数不是播放量，不再顶着 ▷ 图标显示；
                // 隐藏布局里的 playView 播放图标（布局被收藏夹详情复用，那边是真播放量，不能动布局），
                // 文案改成「共N个视频」。
                holder.playView.visibility = View.GONE
                val normalizedTotal = com.RobinNotBad.BiliClient.adapter.video.SeriesCardAdapter.normalizeSeriesTotal(activity.seriesTotal)
                if (normalizedTotal == null) {
                    holder.playTimes.visibility = View.GONE
                    holder.playTimes.text = ""
                } else {
                    holder.playTimes.visibility = View.VISIBLE
                    holder.playTimes.text = UiText.fmt("共%1\$s个视频", normalizedTotal)
                }
                // 26.11.21（崩溃 #390）：这里原来是 Glide.with(context)，而 context 就是本页 Activity。
                // 页面已经 finish 时 Glide 4 会直接抛 IllegalArgumentException（You cannot start a load for
                // a destroyed activity）——第一次 bind 就可能赶上（从详情页返回、列表在 onDestroy 后还刷新一次）。
                // GlideUtil.with(view) 会判活并在必要时回落 Application 级，同时把请求绑到页面生命周期上。
                GlideUtil.with(holder.cover).asDrawable().load(GlideUtil.url_hq(activity.seriesCover))
                    .apply(GlideUtil.thumbOptions(holder.cover))
                    .transition(GlideUtil.getTransitionOptions())
                    .apply(GlideUtil.withPlaceholder(holder.cover.context, R.mipmap.placeholder))
                    .format(DecodeFormat.PREFER_RGB_565)
                    .apply(RequestOptions.bitmapTransform(RoundedCorners(ToolsUtil.dp2px(5f))).sizeMultiplier(0.85f).dontAnimate())
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .into(holder.cover)
                holder.cover.setOnClickListener {
                    if (activity.seriesCover.isNotEmpty()) {
                        context.startActivity(Intent(context, ImageViewerActivity::class.java).putExtra("imageList", ArrayList(listOf(activity.seriesCover))))
                    }
                }
            }
        }

        override fun getItemCount(): Int {
            return data.size + 1
        }

        class SeriesInfoHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val name: TextView = itemView.findViewById(R.id.name)
            val desc: TextView = itemView.findViewById(R.id.desc)
            val playTimes: TextView = itemView.findViewById(R.id.playTimes)
            // 反馈 #1015：合集的"总数"是视频数不是播放量，本页要把 ▷ 图标藏掉
            val playView: ImageView = itemView.findViewById(R.id.playView)
            val cover: ImageView = itemView.findViewById(R.id.img_cover)
        }
    }
}