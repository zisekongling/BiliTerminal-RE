package com.RobinNotBad.BiliClient.adapter.video

import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.ui.appearance.StandardTypography

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.local.DownloadListActivity
import com.RobinNotBad.BiliClient.activity.video.local.LocalFolderListActivity
import com.RobinNotBad.BiliClient.activity.video.local.LocalPageChooseActivity
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.VideoFolder
import com.RobinNotBad.BiliClient.util.CacheSortOrder
import com.RobinNotBad.BiliClient.util.CacheCollectionOrder
import com.RobinNotBad.BiliClient.util.view.SelectionStyle
import com.RobinNotBad.BiliClient.util.CacheSubtitle
import com.RobinNotBad.BiliClient.util.DurationText
import com.RobinNotBad.BiliClient.util.FolderPagePrefs
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.LocalCacheResumeState
import com.RobinNotBad.BiliClient.util.LocalListSort
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.ResumeMark
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.VirtualCollectionPrefs
import com.bumptech.glide.RequestManager
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestOptions
import java.util.Locale

/**
 * 统一缓存列表适配器，管理以下项目类型：
 * - 「文件夹 N」入口（仅设置里打开 `FolderPagePrefs.ENABLE` 时出现，点它进独立文件夹页）
 * - 下载列表入口
 * - 文件夹区域标题
 * - 文件夹项（点击进入、长按弹功能菜单）
 * - 新建文件夹按钮
 * - 未分类视频区域标题
 * - 视频项（点击播放、长按弹功能菜单）
 * - 空态提示行（某个分区一个视频都没有时占位，替代盖住整页的居中空态）
 *
 * 多选：底部那条「多选 / 已选 N 项 / 操作 / 退出」由 Activity 提供（见 activity_simple_main_refresh.xml），
 * 适配器只负责两件事：勾选态怎么画（[applySelection]）、点了哪一项（[onVideoToggle] / [onFolderToggle]）。
 * [selectionMode] 打开后，条目点击与长按都变成勾选，不再播放 / 弹菜单。
 *
 * 手动排序（26.11.05，反馈 #94 返工）：用户要的是「缓存自己排序」，所以排序不再按字段排，
 * 而是进 [sortMode] 后长按条目拖动，顺序即时写回 Model，松手由 Activity 落盘。这里只保存
 * 「原始下标」的显示顺序（[flatItems]），Activity 的多选 / 删除 / 刷新逻辑一行都不用改。
 *
 * 字段排序（26.12.03，反馈 #385 追加）：[sortSpec] 指定按名字 / 下载时间 / 大小 / 时长排。
 * 它只是「怎么画」，不写任何顺序——切回手动档时列表立刻回到用户拖出来的那套次序。
 * 只排视频，文件夹之间仍然只能拖（夹的顺序存在 .folders_info.json，字段排序没有「夹名」这一档）。
 */
class CacheListAdapter(
    private val context: Context
) : SelectionAdapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val TYPE_GOTO_DOWNLOAD = 0
        private const val TYPE_SECTION_FOLDER_HEADER = 1
        private const val TYPE_FOLDER_ITEM = 2
        private const val TYPE_ACTION_NEW_FOLDER = 3
        private const val TYPE_SECTION_VIDEO_HEADER = 4
        private const val TYPE_VIDEO_ITEM = 5
        private const val TYPE_EMPTY_TIP = 6

        /**
         * 「文件夹 N」入口行（26.11.13，设置里打开 `FolderPagePrefs.ENABLE` 后才出现）。
         *
         * 加在末尾而不是插在中间：中间那些 0~6 的类型序是历史约定，别动。
         */
        private const val TYPE_GOTO_FOLDERS = 7
        private val selectionChanged = Any()
        private val detailsChanged = Any()

    }

    // 数据
    private var folderList: ArrayList<VideoFolder> = ArrayList()
    private var videoList: ArrayList<LocalVideo> = ArrayList()
    /** 按 (externalRoot, title) 缓存互动视频判定结果，避免列表滑动时在主线程反复查盘；setData 时清空。 */
    private val interactiveCacheMemo = HashMap<String, Boolean>()

    var currentFolderName: String = ""

    /**
     * 排序模式：打开后条目可以长按拖动；关闭时点击播放 / 进夹，长按弹功能菜单。
     *
     * 只影响手势，不需要 notifyDataSetChanged：绑定时的点击/长按回调每次都读这个字段，
     * 进入/退出排序模式不会重绑整屏封面（封面用 DiskCacheStrategy.NONE，整屏重绑会明显闪）。
     */
    var sortMode: Boolean = false

    /** 虚拟文件夹名集合（不写入 `.folders_info.json`），拖动排序时跳过。 */
    var virtualFolderNames: Set<String> = emptySet()

    /**
     * 字段排序口径（26.12.03 反馈 #385），默认手动顺序。
     *
     * 只影响 [rebuildFlatList] 里视频的排列，不落盘、不改 Model：Activity 选完当场 setData 重排一次即可，
     * 切回手动档时还是原来那套顺序（拖动接管那条路在 Activity 侧，见 LocalListActivity.enterSortMode）。
     */
    var sortSpec: CacheSortOrder.Spec = CacheSortOrder.Spec.MANUAL
    var collectionRanks: Map<Long, CacheCollectionOrder.Rank> = emptyMap()

    /** 同步范围取当前夹的完整数据快照，不受搜索过滤影响；后台不读正在变化的扫描列表。 */
    fun scopeVideoAids(): List<Long> = videoList.filter {
        it.folderName.orEmpty() == currentFolderName
    }.map { it.aid }

    /** 只在实际改变列表时通知；保留同一张缓存卡片的可见锚点供 Activity 恢复位置。 */
    fun videoTitleAtPosition(position: Int): String? =
        flatItems.getOrNull(position)?.takeIf { it.type == TYPE_VIDEO_ITEM }
            ?.let { videoList.getOrNull(it.videoIndex)?.title }

    fun positionOfVideoTitle(title: String): Int = flatItems.indexOfFirst {
        it.type == TYPE_VIDEO_ITEM && videoList.getOrNull(it.videoIndex)?.title == title
    }

    fun updateCollectionRanks(ranks: Map<Long, CacheCollectionOrder.Rank>) {
        val before = displayedVideoTitles
        collectionRanks = ranks
        rebuildFlatList()
        if (before != displayedVideoTitles) notifyDataSetChanged()
    }

    /** 使用已经展示的同代快照，后台重扫期间也不接触 Activity 正在改动的列表。 */
    fun updateSortSpec(spec: CacheSortOrder.Spec, ranks: Map<Long, CacheCollectionOrder.Rank>) {
        sortSpec = spec
        collectionRanks = ranks
        rebuildFlatList()
        notifyDataSetChanged()
    }

    /**
     * 当前 scope 下视频的实际显示顺序（标题）。
     *
     * 「拖动接管」用它：字段档下列表是重排过的，用户点「拖动」那一刻得把眼前这个顺序存成手动顺序，
     * 否则松手重排又回到字段序，刚拖的位置等于白拖。只取视频项，文件夹项与分区标题不计入。
     */
    val displayedVideoTitles: List<String>
        get() {
            val titles = ArrayList<String>(videoList.size)
            for (item in flatItems) {
                if (item.type != TYPE_VIDEO_ITEM) continue
                val video = videoList.getOrNull(item.videoIndex) ?: continue
                titles.add(video.title)
            }
            return titles
        }

    /** 由 Activity 在 attach ItemTouchHelper 后回填，长按条目时用它启动拖动（同 MenuSettingAdapter）。 */
    var touchHelper: ItemTouchHelper? = null

    /** 已归一化的搜索词；空串 = 不过滤。同时匹配视频标题与文件夹名（忽略大小写）。 */
    var searchKeyword: String = ""
        private set

    /**
     * 未分类视频的持久化顺序（标题列表），由 Activity 从 [com.RobinNotBad.BiliClient.util.CacheListOrderStore] 读出来交进来。
     *
     * 拖动时会就地更新这份内存态（[moveVideo]），保证重新进/出文件夹后还是用户拖出来的顺序；
     * 真正落盘由 Activity 在拖动结束时做，适配器不碰文件、也不读 SharedPreferences。
     */
    private var unclassifiedOrder: List<String> = emptyList()

    /** 当前未分类视频的顺序，拖动结束后 Activity 拿去落盘。 */
    val unclassifiedVideoOrder: List<String>
        get() = unclassifiedOrder

    /** 一次拖动结束（离手）时回调，参数表示这次拖过哪一类。Activity 收到后把当前顺序落盘。 */
    var onOrderDragFinished: ((foldersChanged: Boolean, videosChanged: Boolean) -> Unit)? = null

    private var folderOrderDirty = false
    private var videoOrderDirty = false

    /** 当前实际画出来的文件夹 / 视频条数。搜索时分区标题上的「N个」要跟着变，不能再直接数原始列表。 */
    private var visibleFolderCount = 0
    private var visibleVideoCount = 0

    /**
     * 获取所有items的扁平化列表类型
     */
    private data class FlatItem(
        val type: Int,
        val folderIndex: Int = -1,    // 只在TYPE_FOLDER_ITEM时有效
        val videoIndex: Int = -1       // 只在TYPE_VIDEO_ITEM时有效
    )

    private val flatItems = mutableListOf<FlatItem>()

    var onFolderClick: ((Int) -> Unit)? = null
    var onNewFolderClick: (() -> Unit)? = null

    /**
     * 点「文件夹 N」入口行（仅 [FolderPagePrefs] 开关打开时有这一行）。
     *
     * 不接的话（默认 null）适配器自己 `startActivity` 去独立文件夹页；接了就完全交给 Activity，
     * 由它用 `registerForActivityResult` 起页并在回来时重扫——缓存页的未分类分区也可能被改到。
     */
    var onFolderListClick: (() -> Unit)? = null
    var onVideoPlayInVirtualCollection: ((String, Int) -> Unit)? = null

    /** 长按文件夹：由 Activity 弹功能菜单（重命名 / 拆散）。 */
    var onFolderMenu: ((Int) -> Unit)? = null

    /** 长按视频：由 Activity 弹功能菜单（更新弹幕 / 切换分辨率 / 移动文件夹 / 详情 / 删除）。 */
    var onVideoMenu: ((Int) -> Unit)? = null

    /**
     * 勾中的视频，按标题记。
     *
     * 标题就是缓存目录名，同一次扫描里唯一；不用下标是因为刷新（删除 / 移动）后下标会整体挪位，
     * 用标题才能在重扫后仍然对得上，[setData] 里也靠它重新画出勾选态。
     */
    var selectedVideoTitles: Set<String> = emptySet()

    /** 勾中的文件夹，按名称记。 */
    var selectedFolderNames: Set<String> = emptySet()

    /** 多选态点了视频：由 Activity 翻转勾选。 */
    var onVideoToggle: ((Int) -> Unit)? = null

    /** 多选态点了文件夹：由 Activity 翻转勾选。 */
    var onFolderToggle: ((Int) -> Unit)? = null

    fun setData(folders: ArrayList<VideoFolder>, videos: ArrayList<LocalVideo>, currentFolder: String = "") {
        folderList = folders
        videoList = videos
        currentFolderName = currentFolder
        interactiveCacheMemo.clear()
        rebuildFlatList()
        notifyDataSetChanged()
    }

    private fun isInteractiveCache(video: LocalVideo, hostContext: Context): Boolean {
        val root = video.externalRoot ?: return false
        val key = root + "\u0000" + video.title
        interactiveCacheMemo[key]?.let { return it }
        val host = hostContext.hostActivityOrNull() ?: return false
        val interactive = OptionalFeatures.isOfflineInteractionCache(host, video.title, root)
        interactiveCacheMemo[key] = interactive
        return interactive
    }

    /**
     * 换搜索词后重建列表。
     *
     * 必须整体重建而不是逐条 notifyItemXXX：搜索可能把整个文件夹区域藏掉，条目集合和分组数量都会变，
     * 逐条刷得自己算一大堆位移。勾选状态按标题记（[selectedVideoTitles] / [selectedFolderNames]），
     * 重建后由 [applySelection] 重新画出来，过滤不会丢勾选。
     */
    fun setSearchKeyword(keyword: String) {
        val normalized = LocalListSort.normalizeKeyword(keyword)
        if (searchKeyword == normalized) return
        searchKeyword = normalized
        rebuildFlatList()
        notifyDataSetChanged()
    }

    /**
     * 设置未分类视频的持久化顺序（进页面 / 重扫后由 Activity 调，拖动中途不要调）。
     *
     * 顺序变化后要重建 flatItems，因为顶层「未分类视频」区就是按它画的。
     */
    fun setUnclassifiedOrder(order: List<String>) {
        if (unclassifiedOrder == order) return
        unclassifiedOrder = order
        if (currentFolderName.isEmpty()) {
            rebuildFlatList()
            notifyDataSetChanged()
        }
    }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        // 勾选态是用 notifyItemChanged + alpha 画的：默认的交叉淡入动画会在动画期间把 alpha
        // 复位成 1f，取消勾选看起来像没生效（收藏夹多选踩过同一个坑，见 VideoCardAdapter）。
        (recyclerView.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
    }

    /**
     * 勾选状态变了，只重绘这一条。
     *
     * 不能整体 `notifyDataSetChanged()`：封面加载用的是 `DiskCacheStrategy.NONE`，整体重绑会让
     * 每勾一下都把整屏封面重新读一遍，手表上肉眼可见地闪。
     */
    fun notifyVideoSelectionChanged(videoIndex: Int) {
        val position = flatItems.indexOfFirst { it.type == TYPE_VIDEO_ITEM && it.videoIndex == videoIndex }
        if (position >= 0) notifyItemChanged(position, selectionChanged)
    }

    fun notifyFolderSelectionChanged(folderIndex: Int) {
        val position = flatItems.indexOfFirst { it.type == TYPE_FOLDER_ITEM && it.folderIndex == folderIndex }
        if (position >= 0) notifyItemChanged(position)
    }

    /**
     * 某条缓存的时长探测完成，重绘这一行（26.11.29）。
     *
     * 按**对象身份**找下标：探测是在后台线程跑的，回来时列表可能已经被重扫替换过，
     * 存下来的下标会指到别的条目上；对象还是原来那个才说明这条还在列表里。
     * 与 [notifyVideoSelectionChanged] 一样只刷这一行（封面用 DiskCacheStrategy.NONE，整屏重绑会闪）。
     */
    fun notifyVideoDurationChanged(video: LocalVideo) {
        val videoIndex = videoList.indexOfFirst { it === video }
        if (videoIndex < 0) return
        val position = flatItems.indexOfFirst { it.type == TYPE_VIDEO_ITEM && it.videoIndex == videoIndex }
        if (position >= 0) notifyItemChanged(position, detailsChanged)
    }

    internal fun applyResumeChanges(
        updates: Map<String, LocalCacheResumeState.Progress>,
        visibilityChanged: Boolean
    ) {
        if (updates.isEmpty() && !visibilityChanged) return
        val changed = LocalCacheResumeState.applyToRows(videoList, updates).toHashSet()
        if (changed.isEmpty() && !visibilityChanged) return
        flatItems.forEachIndexed { position, item ->
            if (item.type != TYPE_VIDEO_ITEM) return@forEachIndexed
            val video = videoList.getOrNull(item.videoIndex) ?: return@forEachIndexed
            if (video in changed || (visibilityChanged && video.resumeMs > 0L)) {
                notifyItemChanged(position, detailsChanged)
            }
        }
    }

    private fun rebuildFlatList() {
        flatItems.clear()

        // 显示顺序 = 用户手动拖出来的顺序（[sortSpec] 不是 MANUAL 时，视频这一段之后再按字段重排）：
        // 夹与夹之间看 folderList 的顺序（已持久化在 .folders_info.json），
        // 视频看各自存着的标题序（夹内 = VideoFolder.videoTitles，未分类 = unclassifiedOrder）。
        // flatItems 里仍然只放「原始下标」，Activity 侧的下标语义不用换。
        val visibleFolders = ArrayList<Int>()
        if (currentFolderName.isEmpty()) {
            for (i in folderList.indices) {
                if (LocalListSort.matches(folderList[i].name, searchKeyword)) visibleFolders.add(i)
            }
        }

        // 先把当前 scope 的扫描下标收齐，再按持久化的标题序排；没记录的新条目由
        // orderByStoredTitles 按扫描顺序补到最后，不会因为「记录里没有」就消失。
        val scopeIndices = ArrayList<Int>()
        if (currentFolderName.isEmpty()) {
            for (i in videoList.indices) {
                // 文件夹内的视频在文件夹里显示
                if (videoList[i].folderName.isNullOrEmpty()) scopeIndices.add(i)
            }
        } else {
            for (i in videoList.indices) {
                if (videoList[i].folderName == currentFolderName) scopeIndices.add(i)
            }
        }
        val storedTitles: List<String> = if (currentFolderName.isEmpty()) {
            unclassifiedOrder
        } else {
            folderList.find { it.name == currentFolderName }?.videoTitles ?: emptyList()
        }
        // 手动顺序先算出来：MANUAL 档直接用它；字段档拿它当兜底次序传下去，
        // 这样值相等、或字段未知的条目之间仍按用户拖过的顺序排，不会退回扫描顺序乱跳。
        val manualOrder = LocalListSort.orderByStoredTitles(scopeIndices, storedTitles) { videoList[it].title }
        val videoOrder = if (sortSpec.field == CacheSortOrder.Field.MANUAL) {
            manualOrder
        } else {
            CacheSortOrder.order(
                scanIndices = manualOrder,
                spec = sortSpec,
                titleAt = { videoList[it].title },
                timeAt = { videoList[it].lastModified },
                sizeAt = { videoList[it].size },
                durationAt = { videoList[it].totalDurationSeconds() },
                collectionRankAt = { collectionRanks[videoList[it].aid] }
            )
        }

        // 再把「这一屏真的要画的」筛出来，然后才决定分区标题 / 空态画不画。
        // 不能边扫边画：搜索只命中文件夹时，未分类视频是 0 条，边扫边判断会多补一句
        // 「没有匹配的缓存」，可实际上列表里明明有命中的文件夹。
        val visibleVideos = ArrayList<Int>()
        for (i in videoOrder) {
            if (!LocalListSort.matches(videoList[i].title, searchKeyword)) continue
            visibleVideos.add(i)
        }
        visibleFolderCount = visibleFolders.size
        visibleVideoCount = visibleVideos.size

        if (currentFolderName.isEmpty()) {
            // 「缓存页文件夹入口」开关（默认关）：开 = 顶部只留一行「文件夹 N」，文件夹分区与
            // 「新建文件夹」全搬到独立文件夹页去；关 = 下面这堆一行都不变，与改动前完全一致。
            // 每次重建都现读开关，改完设置回来（重扫时）就生效，不需要重启。
            val folderPageEnabled = FolderPagePrefs.enabled()
            if (folderPageEnabled) {
                flatItems.add(FlatItem(TYPE_GOTO_FOLDERS))
            }
            flatItems.add(FlatItem(TYPE_GOTO_DOWNLOAD))

            if (!folderPageEnabled) {
                // 文件夹区域：标题只在这一区至少有一条命中时才画
                if (visibleFolders.isNotEmpty()) {
                    flatItems.add(FlatItem(TYPE_SECTION_FOLDER_HEADER))
                    for (i in visibleFolders) flatItems.add(FlatItem(TYPE_FOLDER_ITEM, folderIndex = i))
                }

                flatItems.add(FlatItem(TYPE_ACTION_NEW_FOLDER))
            }

            // 「未分类视频」：不搜索时保持原样（标题 + 标题下的空态行，空态放这里是因为浮层
            // 会和「新建文件夹」按钮重合，且不参与滚动，见 26.10.20 用户反馈）；
            // 搜索时 0 条就先不画这个分区，整页都没命中时再在末尾补一句「没有匹配的缓存」。
            if (visibleVideos.isNotEmpty()) {
                flatItems.add(FlatItem(TYPE_SECTION_VIDEO_HEADER))
                for (i in visibleVideos) flatItems.add(FlatItem(TYPE_VIDEO_ITEM, videoIndex = i))
            } else if (searchKeyword.isEmpty()) {
                flatItems.add(FlatItem(TYPE_SECTION_VIDEO_HEADER))
                flatItems.add(FlatItem(TYPE_EMPTY_TIP))
            }
            // 开关打开时文件夹不在本页画，搜索是否命中文件夹也就跟本页无关了：
            // 只看视频有没有命中，免得「只命中文件夹」时补一句误导人的「没有匹配的缓存」。
            val nothingMatched = if (folderPageEnabled) {
                visibleVideos.isEmpty()
            } else {
                visibleFolders.isEmpty() && visibleVideos.isEmpty()
            }
            if (searchKeyword.isNotEmpty() && nothingMatched) {
                flatItems.add(FlatItem(TYPE_EMPTY_TIP))
            }
        } else {
            flatItems.add(FlatItem(TYPE_SECTION_VIDEO_HEADER))
            for (i in visibleVideos) flatItems.add(FlatItem(TYPE_VIDEO_ITEM, videoIndex = i))
            if (visibleVideos.isEmpty()) {
                flatItems.add(FlatItem(TYPE_EMPTY_TIP))
            }
        }
    }

    /**
     * 拖动排序的实现。
     *
     * 复用菜单设置页那套写法（`MenuSettingAdapter.dragCallback`）：
     * `isLongPressDragEnabled = false` + 条目长按里手动 `startDrag`，这样常态长按仍然是功能菜单，
     * 只有排序模式才变成拖动手势。
     *
     * 拖动范围只到「同一分区内」：分区标题 / 新建文件夹 / 下载列表入口 / 空态都不是可拖类型，
     * `onMove` 直接返回 false，ItemTouchHelper 会停在原地，不用自己算上下边界。
     */
    val dragCallback: ItemTouchHelper.Callback = object : ItemTouchHelper.Callback() {
        override fun isLongPressDragEnabled(): Boolean = false

        override fun getMovementFlags(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder
        ): Int {
            if (!sortMode) return 0
            val position = viewHolder.bindingAdapterPosition
            if (position < 0 || position >= flatItems.size) return 0
            return when (flatItems[position].type) {
                TYPE_FOLDER_ITEM -> {
                    val folder = folderList.getOrNull(flatItems[position].folderIndex)
                    if (folder != null && folder.name in virtualFolderNames) 0
                    else makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0)
                }
                TYPE_VIDEO_ITEM ->
                    makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0)
                else -> 0
            }
        }

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder
        ): Boolean {
            if (!sortMode) return false
            // 搜索过滤后拖动只会在「可见子集」里排，落盘时无法表达被隐藏条目的相对位置；
            // Activity 进排序模式前会先清空搜索词，这里再兜一层底。
            if (searchKeyword.isNotEmpty()) return false
            val from = viewHolder.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (from < 0 || to < 0 || from == to) return false
            val fromItem = flatItems.getOrNull(from) ?: return false
            val toItem = flatItems.getOrNull(to) ?: return false
            if (fromItem.type != toItem.type) return false
            return when (fromItem.type) {
                TYPE_FOLDER_ITEM -> {
                    val fromName = folderList.getOrNull(fromItem.folderIndex)?.name
                    val toName = folderList.getOrNull(toItem.folderIndex)?.name
                    if (fromName in virtualFolderNames || toName in virtualFolderNames) false
                    else moveFolder(from, to, fromItem, toItem)
                }
                TYPE_VIDEO_ITEM -> moveVideo(from, to)
                else -> false
            }
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            if (!folderOrderDirty && !videoOrderDirty) return
            val foldersChanged = folderOrderDirty
            val videosChanged = videoOrderDirty
            folderOrderDirty = false
            videoOrderDirty = false
            // 与 MenuSettingAdapter.clearView 同一个理由：这里还在 RecyclerView 的 scroll/layout 回调里，
            // 当场写文件 / notify 会撞上 "Cannot call this method while RecyclerView is computing a layout
            // or scrolling"（线上踩过 6 例），post 到下一帧再交给 Activity 落盘。
            recyclerView.post { onOrderDragFinished?.invoke(foldersChanged, videosChanged) }
        }
    }

    /**
     * 把文件夹从 [from] 拖到 [to]。
     *
     * 顺序载体就是 folderList 本身（对应 .folders_info.json 的数组顺序），所以直接在上面做
     * removeAt/add。FlatItem.folderIndex 存的是 folderList 下标，列表挪过之后旧值会整体错位，
     * 这里按文件夹条目当前的先后重编号一次（排序模式下不搜索，文件夹条目就是全部文件夹）。
     */
    private fun moveFolder(from: Int, to: Int, fromItem: FlatItem, toItem: FlatItem): Boolean {
        val fromIndex = fromItem.folderIndex
        val toIndex = toItem.folderIndex
        if (fromIndex !in folderList.indices || toIndex !in folderList.indices) return false
        val moved = folderList.removeAt(fromIndex)
        folderList.add(toIndex, moved)

        flatItems.add(to, flatItems.removeAt(from))
        var index = 0
        for (i in flatItems.indices) {
            val item = flatItems[i]
            if (item.type != TYPE_FOLDER_ITEM) continue
            if (item.folderIndex != index) {
                flatItems[i] = FlatItem(TYPE_FOLDER_ITEM, folderIndex = index)
            }
            index++
        }
        notifyItemMoved(from, to)
        folderOrderDirty = true
        return true
    }

    /**
     * 把视频从 [from] 拖到 [to]。
     *
     * 视频相对顺序没有「列表本身」可写，所以拖完从 flatItems 里按出现顺序取标题，
     * 合并进持久化顺序的内存态（未分类写 [unclassifiedOrder]，夹内写 VideoFolder.videoTitles）。
     * 真正落盘在 [onOrderDragFinished] 里由 Activity 做，避免 onMove 高频写文件。
     */
    private fun moveVideo(from: Int, to: Int): Boolean {
        flatItems.add(to, flatItems.removeAt(from))
        notifyItemMoved(from, to)

        val titles = ArrayList<String>(flatItems.size)
        for (item in flatItems) {
            if (item.type != TYPE_VIDEO_ITEM) continue
            val index = item.videoIndex
            if (index in videoList.indices) titles.add(videoList[index].title)
        }
        if (currentFolderName.isEmpty()) {
            unclassifiedOrder = LocalListSort.mergeOrder(titles, unclassifiedOrder)
        } else {
            val folder = folderList.find { it.name == currentFolderName }
            if (folder != null) {
                // 夹内顺序的唯一载体就是 videoTitles，内存态要同步改，否则退出再进夹会跳回旧顺序；
                // 旧记录里可能还有这次没显示出来的标题，mergeOrder 会按原相对顺序排在后面。
                folder.videoTitles = ArrayList(LocalListSort.mergeOrder(titles, folder.videoTitles ?: emptyList()))
            }
        }
        videoOrderDirty = true
        return true
    }

    override fun getItemViewType(position: Int): Int {
        return if (position < flatItems.size) flatItems[position].type else TYPE_EMPTY_TIP
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return when (viewType) {
            TYPE_GOTO_DOWNLOAD -> {
                val view = LayoutInflater.from(context).inflate(R.layout.cell_goto, parent, false)
                com.RobinNotBad.BiliClient.util.view.WatchChrome.capDescendants(view)
                GotoHolder(view)
            }
            TYPE_SECTION_FOLDER_HEADER, TYPE_SECTION_VIDEO_HEADER -> {
                val view = LayoutInflater.from(context).inflate(R.layout.cell_section_header, parent, false)
                com.RobinNotBad.BiliClient.util.view.WatchChrome.capDescendants(view)
                SectionHeaderHolder(view)
            }
            TYPE_FOLDER_ITEM -> {
                val view = LayoutInflater.from(context).inflate(R.layout.cell_video_folder, parent, false)
                // 文件夹与普通缓存视频同级。先统一语义，再走紧屏原有 1.25 倍封顶。
                StandardTypography.applyRole(view.findViewById(R.id.folderName), R.attr.reBiliTextSizeCardTitle)
                StandardTypography.applyRole(view.findViewById(R.id.folderCount), R.attr.reBiliTextSizeCardCaption)
                com.RobinNotBad.BiliClient.util.view.WatchChrome.capDescendants(view)
                FolderItemHolder(view)
            }
            TYPE_GOTO_FOLDERS -> {
                val view = LayoutInflater.from(context).inflate(R.layout.cell_goto, parent, false)
                com.RobinNotBad.BiliClient.util.view.WatchChrome.capDescendants(view)
                FolderEntryHolder(view)
            }
            TYPE_ACTION_NEW_FOLDER -> {
                val view = LayoutInflater.from(context).inflate(R.layout.cell_action_button, parent, false)
                com.RobinNotBad.BiliClient.util.view.WatchChrome.capDescendants(view)
                ActionButtonHolder(view)
            }
            TYPE_VIDEO_ITEM -> {
                val view = LayoutInflater.from(context).inflate(R.layout.cell_video_local, parent, false)
                StandardTypography.applyRole(view.findViewById(R.id.text_title), R.attr.reBiliTextSizeCardTitle)
                com.RobinNotBad.BiliClient.util.view.WatchChrome.capDescendants(view)
                VideoItemHolder(view)
            }
            else -> {
                val view = LayoutInflater.from(context).inflate(R.layout.cell_empty_tip, parent, false)
                com.RobinNotBad.BiliClient.util.view.WatchChrome.capDescendants(view)
                EmptyTipHolder(view)
            }
        }
    }

    /**
     * 「下载列表」入口行上要显示的失败任务数（反馈 #468），由 Activity 在后台线程算好交进来。
     *
     * 适配器自己不读数据库：绑定发生在主线程，查 DB 会卡列表；而这一行只是个入口，
     * 犯不着为它把 DB 访问搬进 bind。值变化时**只刷这一行**——封面用 DiskCacheStrategy.NONE，
     * 整屏重绑会让所有封面闪一下。
     */
    var downloadFailCount: Int = 0
        set(value) {
            if (field == value) return
            field = value
            val index = flatItems.indexOfFirst { it.type == TYPE_GOTO_DOWNLOAD }
            if (index >= 0) notifyItemChanged(index)
        }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is VideoItemHolder) holder.recycle()
        super.onViewRecycled(holder)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
        // 多次勾选和时长回填可被合并。换行、复用或收到未知通知时仍走完整绑定。
        if (holder !is VideoItemHolder || payloads.isEmpty() ||
            payloads.any { it !== selectionChanged && it !== detailsChanged }
        ) return onBindViewHolder(holder, position)

        val item = flatItems.getOrNull(position)
        val video = holder.boundVideo
        if (video == null || item?.type != TYPE_VIDEO_ITEM || item.videoIndex != holder.boundIndex ||
            videoList.getOrNull(item.videoIndex) !== video
        ) return onBindViewHolder(holder, position)

        if (detailsChanged in payloads) holder.showDetails(video, isInteractiveCache(video, holder.itemView.context))
        if (selectionChanged in payloads) {
            applySelection(holder, holder.title, selectionMode && selectedVideoTitles.contains(video.title))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (position >= flatItems.size) return
        val item = flatItems[position]

        when (item.type) {
            TYPE_GOTO_DOWNLOAD -> {
                // 排序模式是「专心的整理态」：入口类点击先不响应，免得拖到一半跳去下载列表
                (holder as GotoHolder).show(context, downloadFailCount) { !sortMode }
            }
            TYPE_GOTO_FOLDERS -> {
                // 文件夹数量取的是「全部文件夹」，不是搜索命中数：这一行是进独立页的入口，
                // 搜索的是视频/夹名，入口上的总数不该跟着过滤变。
                val entry = holder as FolderEntryHolder
                entry.show(context.getString(R.string.text_cache_folder_entry, folderList.size))
                entry.itemView.setOnClickListener {
                    // 排序模式里入口先不响应（与「下载列表」入口同一口径），免得拖到一半跳页
                    if (sortMode) return@setOnClickListener
                    val callback = onFolderListClick
                    if (callback != null) {
                        // 接了回调就完全交给 Activity：它用 launcher 起页并在回来时重扫
                        callback.invoke()
                    } else {
                        context.startActivity(Intent(context, LocalFolderListActivity::class.java))
                    }
                }
            }
            TYPE_SECTION_FOLDER_HEADER -> {
                (holder as SectionHeaderHolder).apply {
                    sectionTitle.text = UiText.of("文件夹")
                    sectionCount.text = "${visibleFolderCount}个"
                }
            }
            TYPE_SECTION_VIDEO_HEADER -> {
                (holder as SectionHeaderHolder).apply {
                    sectionTitle.text =
                        if (currentFolderName.isEmpty()) UiText.of("未分类视频") else currentFolderName
                    sectionCount.text = "${visibleVideoCount}个"
                    // 26.11.25（反馈 #307）：这一行**不再**当「返回」用。
                    // 夹内它紧贴第一条视频，300×300 的表上手指很容易连带压到这一行，一点就是 finish()，
                    // 用户看到的现象就是「点文件夹里的视频却退回上一层」（反馈原话「退回到选择文件」）。
                    // 返回入口本来就够用（顶栏箭头 / 返回键 / 手表右滑），所以它只当分区标题。
                    // 监听器必须显式清掉：holder 在两种 viewType 之间复用，残留的点击会在别的行上触发。
                    itemView.setOnClickListener(null)
                }
            }
            TYPE_FOLDER_ITEM -> {
                bindFolderItem(holder as FolderItemHolder, item.folderIndex)
            }
            TYPE_ACTION_NEW_FOLDER -> {
                (holder as ActionButtonHolder).apply {
                    text.text = UiText.of("新建文件夹")
                    text.setCompoundDrawablesWithIntrinsicBounds(0, 0, 0, 0)
                    text.compoundDrawablePadding = 0
                    itemView.setOnClickListener { if (!sortMode) onNewFolderClick?.invoke() }
                }
            }
            TYPE_VIDEO_ITEM -> {
                bindVideoItem(holder as VideoItemHolder, item.videoIndex)
            }
            TYPE_EMPTY_TIP -> {
                // 搜索没命中时给一句「没有匹配的缓存」，别让用户以为缓存被清空了
                (holder as EmptyTipHolder).apply {
                    text.text = context.getString(
                        if (searchKeyword.isEmpty()) R.string.text_list_empty
                        else R.string.text_cache_search_empty
                    )
                }
            }
        }
    }

    /** 本页实际扫到、归在 [folderName] 名下的条目数（理由见 bindFolderItem 里那段注释）。 */
    private fun scannedVideoCount(folderName: String): Int =
        videoList.count { it.folderName == folderName }

    private fun bindFolderItem(holder: FolderItemHolder, folderIndex: Int) {
        if (folderIndex < 0 || folderIndex >= folderList.size) return
        val folder = folderList[folderIndex]

        holder.folderName.text = folder.name
        // 计数按「本次真扫到的条目」算，不用 VideoFolder.getVideoCount()：那个数字来自
        // .folders_info.json 的记录条数，外部（文件管理器 / 另一台设备 / 卸载重装）删掉目录后
        // 记录不会跟着变，于是夹上写「5个视频」、点进去只有 4 条（反馈 #209）。
        // 夹内列表本来就按 video.folderName 过滤，两边同源，数字才和点进去看到的一致。
        holder.folderCount.text = "${scannedVideoCount(folder.name)}个视频"
        applySelection(holder, holder.folderName, selectionMode && selectedFolderNames.contains(folder.name))

        // 多选 / 排序两种「临时态」进入和退出都只翻字段、不重绑列表（重绑会重读封面、明显闪一下），
        // 所以监听器里要在点击发生的那一刻再读状态，不能把当前状态烤进闭包：
        // - 多选：点击 / 长按都是勾选（避免「长按弹菜单、松手又跳进文件夹」）
        // - 排序：点击不动作（防误触进夹），长按抓起拖动
        // - 常态：点击进夹，长按弹功能菜单
        holder.itemView.setOnClickListener {
            when {
                selectionMode -> onFolderToggle?.invoke(folderIndex)
                sortMode -> Unit
                else -> onFolderClick?.invoke(folderIndex)
            }
        }
        holder.itemView.setOnLongClickListener {
            // 多选态长按起手拖动连选（26.12.11），没装拖动连选时回落为切换这一条的勾选。
            // 行下标用现算的 bindingAdapterPosition：拖动排序会挪行，绑定时捕获的位置会过时
            handleLongPress(holder.bindingAdapterPosition) {
                when {
                    selectionMode -> onFolderToggle?.invoke(folderIndex)
                    sortMode -> touchHelper?.startDrag(holder)
                    else -> onFolderMenu?.invoke(folderIndex)
                }
            }
            true
        }
    }

    private fun bindVideoItem(holder: VideoItemHolder, videoIndex: Int) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        val video = videoList[videoIndex]

        holder.showVideo(video, videoIndex, isInteractiveCache(video, holder.itemView.context))
        applySelection(holder, holder.title, selectionMode && selectedVideoTitles.contains(video.title))

        // 同文件夹条目：监听器里现读多选 / 排序状态（理由见 bindFolderItem）
        holder.itemView.setOnClickListener {
            when {
                selectionMode -> onVideoToggle?.invoke(videoIndex)
                sortMode -> Unit
                else -> playVideo(video)
            }
        }
        holder.itemView.setOnLongClickListener {
            // 同 bindFolderItem：多选态长按起手拖动连选
            handleLongPress(holder.bindingAdapterPosition) {
                when {
                    selectionMode -> onVideoToggle?.invoke(videoIndex)
                    sortMode -> touchHelper?.startDrag(holder)
                    else -> onVideoMenu?.invoke(videoIndex)
                }
            }
            true
        }
    }

    // ==================== 拖动连选（26.12.11） ====================

    /**
     * 拖动连选碰到第 position 行。
     *
     * 这里没法用基类那套「按行下标调 toggle」——本页的行下标是 [flatItems] 的位置，
     * 而页面要的是原始下标（videoIndex / folderIndex，见文件头那段说明），所以在适配器里
     * 自己翻译一层：分组头、入口行、空态行一概不参与，勾选动作仍交回页面的 toggle
     * （选中集合、删除后的清理、提示栏都在那边维护）。
     */
    override fun dragSelectAt(position: Int, anchor: Boolean): Boolean {
        if (!selectionMode) return false
        val item = flatItems.getOrNull(position) ?: return false
        return when (item.type) {
            TYPE_FOLDER_ITEM -> {
                val folder = folderList.getOrNull(item.folderIndex) ?: return false
                val selected = selectedFolderNames.contains(folder.name)
                // 锚点只加不减：长按落在已选中的条目上就保持，绝不把它取消了
                if (!(anchor && selected)) onFolderToggle?.invoke(item.folderIndex)
                true
            }
            TYPE_VIDEO_ITEM -> {
                val video = videoList.getOrNull(item.videoIndex) ?: return false
                val selected = selectedVideoTitles.contains(video.title)
                if (!(anchor && selected)) onVideoToggle?.invoke(item.videoIndex)
                true
            }
            else -> false
        }
    }

    // 勾选态的绘制统一在 SelectionStyle（口径与理由见那边注释），这里只在绑定时按集合调用。

    private fun playVideo(video: LocalVideo) {
        // 互动视频缓存和普通视频放在同一个缓存列表里，但播放要交给私有侧的离线互动流程：
        // 直接起根分镜、带着原始图数据，不能进普通多 P 选页（那些分镜不是「第 1 P / 第 2 P」）。
        val host = context as? Activity
        if (host != null && OptionalFeatures.openOfflineInteractionCache(host, video.title, video.externalRoot)) return
        // 缓存页「点了就播」：功能一（虚拟合集）只决定播单条还是整夹连播。
        // 功能二（收藏夹视频点击即播）只管收藏夹——本地文件没有「视频详情页」这个主流程，
        // 点缓存视频却弹出详情页/什么都不做都很怪，所以这里不看功能二。
        val clickAction = VirtualCollectionPrefs.cacheClickAction(
            inFolder = currentFolderName.isNotEmpty(),
            collectionEnabled = VirtualCollectionPrefs.collectionEnabled()
        )
        val videoIndex = videoList.indexOf(video)
        // 反馈 #307「点文件夹里的视频会退回上一层」：静态代码里没有任何会自动退回的路径，
        // 只能靠这条日志分诊——命中哪条分支、合集是不是起播失败降级了、还是真进了播放器
        Logu.i(
            "cache-page",
            "点视频 folder=" + currentFolderName + " idx=" + videoIndex + "/" + videoList.size +
                    " 动作=" + clickAction.name + " 页数=" + (video.pageList?.size ?: 0) +
                    " 文件数=" + video.videoFileList.size + " 标题=" + video.title
        )
        if (clickAction == VirtualCollectionPrefs.ClickAction.PLAY_COLLECTION) {
            onVideoPlayInVirtualCollection?.invoke(currentFolderName, videoIndex)
            return
        }
        playSingleVideo(video)
    }

    /** 把点中的这条按下标播出去（合集起播失败时 Activity 走这个降级入口）。 */
    fun playSingleAt(videoIndex: Int) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        playSingleVideo(videoList[videoIndex])
    }

    /**
     * 起播单条缓存：单页直接起播，多页进选页页。
     *
     * 从 [playVideo] 里拆出来的原因是反馈 #307：合集起播的分支失败时也要能播，
     * 两条路必须共用同一份「怎么把一条本机缓存播出去」的实现，别再各写一遍。
     */
    fun playSingleVideo(video: LocalVideo) {
        val host = context as? Activity
        if (host != null && OptionalFeatures.openOfflineInteractionCache(host, video.title, video.externalRoot)) return
        // 反馈 #164：以前这里按**扁平文件数**猜布局——1 个当单文件、2 个当 DASH 双文件、
        // 更多才开选页。问题在于「两个已缓存的分 P、每页各一个合并好的 mp4」也正好是 2 个文件，
        // 于是被当成一页的 video+audio：第 2 集永远点不到，还会被当音轨塞给第 1 集配音。
        // 现在先用 LocalPlaylistEntry 按**页目录名**折叠出「页」，页数 >1 一律进选页。
        val entry = LocalPlaylistEntry.build(
            video.title,
            video.pageList,
            video.videoFileList,
            video.danmakuFileList,
            video.cover
        )
        if (entry == null) {
            MsgUtil.showMsg(UiText.of("没有可播放的缓存文件"))
            return
        }

        if (entry.pageCount() > 1) {
            val intent = Intent(context, LocalPageChooseActivity::class.java)
            intent.putExtra("pageList", entry.pageNames)
            intent.putExtra("videoFileList", video.videoFileList)
            intent.putExtra("danmakuFileList", video.danmakuFileList)
            intent.putExtra("title", video.title)
            // 每页各自落在哪个根（反馈 #217 / #214）：选页页要用它决定「这一页在哪个目录」
            // 以及「这一页能不能删」——外部那几页只播不删。
            // 必须**按页名对齐**再传：entry.pageNames 会丢掉一个文件都没有的页，
            // 直接转发 video.pageRootList 会让根错位（页根一错，删的就是别的页的目录）
            val pageRoots = ArrayList<String>(entry.pageNames.size)
            for (pageName in entry.pageNames) {
                val index = video.pageList?.indexOf(pageName) ?: -1
                pageRoots.add(if (index >= 0) video.pageRootList?.getOrNull(index).orEmpty() else "")
            }
            intent.putStringArrayListExtra("pageRootList", pageRoots)
            intent.putExtra("externalRoot", video.externalRoot)
            context.startActivity(intent)
            return
        }

        // 单页：直接起播这一页的主文件；DASH 未合并时把外部音轨一起带上
        val media = entry.mediaAt(0) ?: return
        val playerData = PlayerData(PlayerData.TYPE_LOCAL)
        playerData.videoUrl = media.videoFile
        if (media.danmakuFile.isNotEmpty()) playerData.danmakuUrl = media.danmakuFile
        playerData.title = video.title
        try {
            val player = PlayerApi.jumpToPlayer(playerData)
            if (media.audioFile.isNotEmpty()) {
                player.putExtra("audio_track_url", media.audioFile)
            } else if (media.videoFile.endsWith("audio.m4a")) {
                player.putExtra("audio_only", true)
            }
            // 别的分支目录里的缓存：只播，不往对方目录写续播位置（同名 extra 在 PlayerActivity 读）
            if (!video.externalRoot.isNullOrEmpty()) player.putExtra("external_read_only", true)
            context.startActivity(player)
        } catch (e: ActivityNotFoundException) {
            MsgUtil.showMsg(UiText.of("跳转失败"))
        }
    }

    override fun getItemCount(): Int = flatItems.size

    // ========== ViewHolder Classes ==========

    /**
     * 下载列表入口。
     *
     * @param clickEnabled 排序模式下传 `{ !sortMode }`：整理过程中不跳页，避免拖到一半滑走。
     */
    class GotoHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val textView: TextView = itemView.findViewById(R.id.text)

        /**
         * @param failCount 失败任务数；大于 0 时把数字写进行文案（反馈 #468），
         *   让用户不进页面也能看到"有几条坏了"。
         */
        fun show(context: Context, failCount: Int = 0, clickEnabled: () -> Boolean = { true }) {
            textView.text = if (failCount > 0)
                context.getString(R.string.text_cache_entry_fail, failCount)
            else
                UiText.of("下载列表")
            itemView.setOnClickListener {
                if (clickEnabled()) context.startActivity(Intent(context, DownloadListActivity::class.java))
            }
        }
    }

    /**
     * 「文件夹 N」入口行（设置里打开 [FolderPagePrefs.ENABLE] 才有）。
     *
     * 复用 `cell_goto` 的样式：与下面那条「下载列表」入口同一行观感，只换文案；
     * 点它进独立文件夹页，本页就不再铺文件夹分区。
     */
    class FolderEntryHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val textView: TextView = itemView.findViewById(R.id.text)

        fun show(label: String) {
            textView.text = label
        }
    }

    class SectionHeaderHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val sectionTitle: TextView = itemView.findViewById(R.id.sectionTitle)
        val sectionCount: TextView = itemView.findViewById(R.id.sectionCount)
    }

    class ActionButtonHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val text: TextView = itemView.findViewById(R.id.text)
    }

    /**
     * 空态提示行。布局里的默认文案是 @string/text_list_empty，
     * 搜索无结果时由 [onBindViewHolder] 换成「没有匹配的缓存」（反馈 #94）。
     */
    class EmptyTipHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val text: TextView = itemView.findViewById(R.id.text)
    }

    class FolderItemHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val folderContent: View = itemView.findViewById(R.id.folderContent)
        val folderName: TextView = itemView.findViewById(R.id.folderName)
        val folderCount: TextView = itemView.findViewById(R.id.folderCount)
    }

    class VideoItemHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val title: TextView = itemView.findViewById(R.id.text_title)
        val extra: TextView = itemView.findViewById(R.id.text_extra)
        val cover: ImageView = itemView.findViewById(R.id.img_cover)

        /** 封面右下角的时长角标（26.11.29）。布局里新增的，找不到就当没有，不抛。 */
        val duration: TextView? = itemView.findViewById(R.id.text_duration)

        var boundVideo: LocalVideo? = null
            private set
        var boundIndex = RecyclerView.NO_POSITION
            private set
        private var coverLoader: RequestManager? = null

        fun showVideo(video: LocalVideo, videoIndex: Int, interactive: Boolean = false) {
            boundVideo = video
            boundIndex = videoIndex
            title.text = video.title
            showDetails(video, interactive)
            showCover(video)
        }

        @SuppressLint("SetTextI18n")
        fun showDetails(video: LocalVideo, interactive: Boolean = false) {
            val size = String.format(Locale.CHINA, "%.1f", video.size / 1000000f) + "MB"
            val qualityTag = if (video.qualityList != null && video.qualityList!!.isNotEmpty())
                " [" + video.qualityList!![0] + "]" else ""
            // 互动缓存的每个分镜都是独立 cid，扫出来的 pageList 不是普通合集的分 P；
            // 只用来展示「互动视频」，不能让剧情分支数量伪装成页数（判定结果由 Adapter 缓存，避免滑动重复查盘）。
            // 反馈 #164：合集在列表里只有一条，不标页数用户会以为后面几集没缓存上。
            // 页数以磁盘上真扫到的 pageList 为准（下载中/没成品的那页不算）。
            val pageTag = if (!interactive && video.pageList != null && video.pageList!!.size > 1)
                " · " + UiText.fmt("共%1\$sP", video.pageList!!.size) else ""
            val interactiveTag = if (interactive)
                " · " + itemView.context.getString(R.string.cache_interactive_tag) else ""
            // 只读的「外部」来源（别的分支的目录，见 util/ExternalCacheRoots）：必须标出来，
            // 否则用户会以为这条能删、能换分辨率，长按发现菜单少了一大半
            // 外部条目再带上它在对方分支所属的夹：用户能看出这条搬过来会落到哪个分组
            val externalTag = if (!video.externalRoot.isNullOrEmpty()) {
                val externalFolder = video.externalFolder
                " · " + itemView.context.getString(R.string.cache_external_tag) +
                    if (!externalFolder.isNullOrEmpty()) " · " + externalFolder else ""
            } else ""
            // 时长角标（26.11.29）：与在线卡片共用同一个开关、同一套样式。
            // 合集取各页之和，且**要求每页都探到了**才显示（见 LocalVideo.totalDurationSeconds）——
            // 只把探到的几页加起来会比真实值短一截，比不显示更容易误导。
            // 先算出来再拼副标题：下面的「上次看到」标记要靠它判断总时长是不是已经重复了（反馈 #357）。
            val seconds = if (SharedPreferencesUtil.getBoolean(
                    SettingsKeys.SHOW_VIDEO_DURATION,
                    SettingsKeys.SHOW_VIDEO_DURATION_DEFAULT
                )
            ) video.totalDurationSeconds() else 0L

            // 反馈 #324：条目上标出「上次看到哪」。措辞与拼接统一走 util/ResumeMark，
            // 与合集详情用的是同一份文案（这里是带进度的完整形态）。
            // 显示与否跟「从历史位置播放」开关走：关掉以后点进去本来就不会续播，
            // 还标着上次看到只会让人以为点了能接着看。
            // 反馈 #357：角标已经写着同一个总时长时，标记里只给位置——同一个数不在卡片上写两遍。
            val resumeTag = if (video.resumeMs > 0L &&
                SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_FROM_LAST, true)
            ) {
                if (CacheSubtitle.durationRepeatsBadge(seconds, video.resumeDurationMs)) {
                    ResumeMark.cacheTagBrief(itemView.context, video.resumeMs, video.resumePageIndex)
                } else {
                    ResumeMark.cacheTag(
                        itemView.context, video.resumeMs, video.resumeDurationMs, video.resumePageIndex
                    )
                }
            } else ""
            // 标记放最前面：副标题一行放不下时尾部先被裁，而「上次看到」正是这条卡片最该被看到的信息。
            // 标记与后面的体积之间要留「·」：原来直接黏成「…12:34 / 45:10125.3MB」（反馈 #357）。
            extra.text = resumeTag + CacheSubtitle.separatorAfter(resumeTag) +
                size + qualityTag + interactiveTag + pageTag + externalTag

            // holder 会复用，所以两条分支都必须显式设置可见性。
            duration?.let { badge ->
                if (seconds > 0L) {
                    badge.text = DurationText.format(seconds)
                    badge.visibility = View.VISIBLE
                } else {
                    badge.visibility = View.GONE
                }
            }
        }

        fun recycle() {
            boundVideo = null
            boundIndex = RecyclerView.NO_POSITION
            itemView.setOnClickListener(null)
            itemView.setOnLongClickListener(null)
            clearCover()
        }

        private fun clearCover() {
            // 这里只加载本地文件。先解除旧请求，避免迟到的解码结果覆盖下一行的占位图。
            coverLoader?.clear(cover)
            coverLoader = null
            cover.setImageDrawable(null)
        }

        private fun showCover(video: LocalVideo) {
            if (video.cover.isNullOrEmpty()) {
                clearCover()
                cover.setImageDrawable(GlideUtil.placeholderDrawable(itemView.context, R.mipmap.placeholder))
            } else {
                try {
                    val loader = GlideUtil.with(cover)
                    coverLoader = loader
                    loader.asDrawable().load(video.cover)
                        .apply(GlideUtil.thumbOptions(cover))
                        .transition(GlideUtil.getTransitionOptions())
                        .apply(RequestOptions.bitmapTransform(RoundedCorners(ToolsUtil.dp2px(5f))))
                        .diskCacheStrategy(DiskCacheStrategy.NONE)
                        .into(cover)
                } catch (_: Exception) {
                    clearCover()
                    cover.setImageDrawable(GlideUtil.placeholderDrawable(itemView.context, R.mipmap.placeholder))
                }
            }
        }
    }
}

/** RecyclerView 的 context 可能是主题包装层，沿 baseContext 找到宿主才能查需要 Activity 的门面。 */
private fun Context.hostActivityOrNull(): Activity? {
    var current: Context? = this
    while (current != null) {
        if (current is Activity) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}
