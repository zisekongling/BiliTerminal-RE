package com.RobinNotBad.BiliClient.activity.video.local

import com.RobinNotBad.BiliClient.util.UiText

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.QualityChooserActivity
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.adapter.video.CacheListAdapter
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.player.audio.AudioPlaylistSource
import com.RobinNotBad.BiliClient.player.audio.AudioTrack
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.model.VideoMeta
import com.RobinNotBad.BiliClient.model.VideoFolder
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar
import com.RobinNotBad.BiliClient.util.CacheAudioExporter
import com.RobinNotBad.BiliClient.util.CacheAudioRepair
import com.RobinNotBad.BiliClient.util.CacheChangeSignal
import com.RobinNotBad.BiliClient.util.CacheDeletePlan
import com.RobinNotBad.BiliClient.util.CacheFolderResolver
import com.RobinNotBad.BiliClient.util.CacheIndexStore
import com.RobinNotBad.BiliClient.util.CacheListOrderStore
import com.RobinNotBad.BiliClient.util.DownloadFailSummary
import com.RobinNotBad.BiliClient.util.CacheMigrator
import com.RobinNotBad.BiliClient.util.CachePageSources
import com.RobinNotBad.BiliClient.util.CachePathResolver
import com.RobinNotBad.BiliClient.util.CacheSegmentFetcher
import com.RobinNotBad.BiliClient.util.CacheSortOrder
import com.RobinNotBad.BiliClient.util.CacheSortStore
import com.RobinNotBad.BiliClient.util.CacheTreeSignature
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.DanmakuFileFetcher
import com.RobinNotBad.BiliClient.util.ExternalCacheRoots
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.FolderManager
import com.RobinNotBad.BiliClient.util.FolderPagePrefs
import com.RobinNotBad.BiliClient.util.LocalAudioOnlyPolicy
import com.RobinNotBad.BiliClient.util.LocalCacheScanner
import com.RobinNotBad.BiliClient.util.LocalDurationStore
import com.RobinNotBad.BiliClient.util.LocalListSort
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.SerialTaskQueue
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import com.RobinNotBad.BiliClient.util.VirtualCollectionStart
import com.RobinNotBad.BiliClient.util.view.DragSelectTouch
import com.RobinNotBad.BiliClient.util.view.ScrollRetractDecider
import java.io.File
import java.lang.ref.WeakReference
import java.util.IdentityHashMap
import java.util.concurrent.Executor

open class LocalListActivity : InstanceActivity() {

    override val appearancePageId: String = "downloads.list"

    override fun requiredDslPageSlots(): Set<String> = setOf("cache_list")

    override fun provideDslPageSlots(): Map<String, View> {
        val body = packRefreshBodySlot() ?: return emptyMap()
        return mapOf("cache_list" to body)
    }

    override fun onDslRefreshRequested() {
        refresh()
    }

    companion object {
        /**
         * 当前存活的缓存顶层页。
         *
         * [InstanceActivity] 记的「最近创建的实例」会被文件夹页顶掉，而文件夹页一关就销毁了；
         * 不还回去的话 `BiliTerminal.getInstanceActivityOnTop()` 会指向一个已销毁的页面——
         * 长按顶栏切栏目时就不会再顺手关掉缓存页（旧主页留在返回栈里），下载完成也刷不到它。
         * 所以文件夹页销毁时把「最近实例」还给下面这层缓存页。
         */
        private var cachePageRef: WeakReference<LocalListActivity>? = null

        /** 底部条收放动画时长（毫秒）。与顶部工具条同款：手表屏小，收放要快，拖久了像卡顿。 */
        private const val BAR_ANIM_MS = 180L

        /**
         * 结束「本地缓存」这一整条页面链（缓存页 → 文件夹页）。
         *
         * 菜单切换栏目（`MenuActivity.killAndJump`）只 finish 当时的顶层实例：顶层是文件夹页时，
         * 下面的缓存页会留在返回栈里，从新栏目返回就掉回一张没人要的旧缓存页。父子关系只有这里知道，
         * 所以判据放这里，调用方不必判断 `isFolderPage`。
         *
         * @return true = 顶层是文件夹页，已经连缓存页一起收掉；false = 不是这条链，调用方按原来的
         *         单层 finish 处理。
         */
        @JvmStatic
        fun finishLocalCacheChain(top: InstanceActivity?): Boolean {
            if (top !is LocalFolderActivity) return false
            val cachePage = cachePageRef?.get()
            top.finish()
            if (cachePage != null && cachePage !== top && !cachePage.isDestroyed) cachePage.finish()
            return true
        }
    }

    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private lateinit var recyclerView: RecyclerView

    private val folderList = ArrayList<VideoFolder>()
    private val videoList = ArrayList<LocalVideo>()
    private var adapter: CacheListAdapter? = null

    /**
     * 多选态的「长按起手、按住滑动连选」手势（26.12.11）。
     *
     * 本页 adapter 会随扫描整份重建（见 [setupAdapter]），所以手势只装一次、每个新 adapter
     * 各自挂钩子；这里持有它只为退出多选 / 销毁时收尾。
     */
    private var dragSelect: DragSelectTouch? = null

    /** 本页的首载、扫描和删除共用一条后台队列：删除完成后的重扫不会被旧扫描覆盖。 */
    private val cacheTasks = SerialTaskQueue(
        executor = Executor { task -> CenterThreadPool.run { task.run() } },
        onError = { error ->
            Logu.e("cache-page", "后台缓存任务失败", error)
            runOnUiThread {
                if (!isFinishing && !isDestroyed && ::swipeRefreshLayout.isInitialized) {
                    swipeRefreshLayout.setRefreshing(false)
                }
            }
        }
    )

    /**
     * 这一轮扫描里「时长还不知道」的文件，等列表画完再排后台探测（26.11.29，见 [fillDurations]）。
     *
     * 只在 [loadData] 那个后台线程里读写：扫描时登记、末尾一次性取走，没有跨线程问题。
     */
    private val pendingDurationProbes = ArrayList<LocalCacheScanner.DurationProbe>()

    /** 扫描阶段顺手读好的目录与元数据，供列表构建直接复用，避免再扫盘/二次读 .video_meta.json。 */
    private val scannedMetas = IdentityHashMap<LocalVideo, LocalCacheScanner.ScannedMeta>()


    /**
     * 本页展示的文件夹名；空串表示这是缓存顶层页。
     *
     * 缓存页与文件夹页共用这一份列表实现（文件夹页见 [LocalFolderActivity]）：顶层页画文件夹区 +
     * 未分类视频，文件夹页只画该夹内的视频。以前文件夹是同一个 Activity 里可来回切的
     * `adapter.currentFolderName` 状态，右滑 / 返回退出文件夹只能就地把整张表重建一遍，
     * 大列表上会卡；改成独立页面后退出就是 `finish()`，不碰缓存页的列表。
     */
    private val folderPageName: String by lazy {
        intent.getStringExtra(LocalFolderActivity.EXTRA_FOLDER_NAME).orEmpty()
    }

    private val isFolderPage: Boolean get() = folderPageName.isNotEmpty()

    /**
     * 文件夹页里发生过改动（删 / 移走视频、重扫到下载完成等），退回缓存页时要让它重扫。
     *
     * 缓存页保留着自己那份扫描结果，不重扫就会一直显示已经不存在的条目；反过来没改动就不重扫，
     * 免得每次退回都把整表重绑一遍封面（那正是本反馈里「退出时卡住」的观感来源）。
     */
    private var folderPageDirty = false

    /**
     * 打开文件夹页；它带着 [RESULT_OK] 回来才说明里面删过 / 移走过视频，缓存页才需要重扫。
     *
     * 不能无条件 `refresh()`：退出文件夹时缓存页要立刻可用，重扫会把整表重绑一遍封面，
     * 用户看到的还是「退出时卡一下」。
     */
    private val folderLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) CacheChangeSignal.markChanged()
    }

    /**
     * 顶部「文件夹 N」入口 → 独立文件夹页（设置里打开 `FolderPagePrefs.ENABLE` 后才有这一行）。
     *
     * 那页改的是同一份 `.folders_info.json`（改名 / 拆散 / 排序 / 新建），所以带 [RESULT_OK] 回来时
     * 标脏版本号，随后的 onResume 会统一只重扫一次。
     */
    private val folderListLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            markFolderPageDirty()
            CacheChangeSignal.markChanged()
        }
    }

    private var started: Boolean = false

    /** 进页面时用的目录是否处于降级状态；onResume 据此判断「用户刚授完权回来，要换回正式目录」。 */
    private var fallbackAtLoad: Boolean = false
    private var configuredRootAtLoad: String? = null
    private var allFilesAccessAtLoad: Boolean = false

    /**
     * 最近一次重扫时用的缓存根目录。
     *
     * 光看 [fallbackAtLoad] 不够：用户在设置里把「缓存路径」改到另一个可写目录时，降级标记不会变，
     * 但根目录已经换了。这时列表里显示的仍是旧根目录扫出来的条目，而删除会按新根目录拼路径，
     * 就去删一个不存在的路径——删除静默失败、列表再把整批旧缓存"刷没"（反馈 #58 的现场之一）。
     * 所以根目录路径本身也要参与「要不要重扫」的判定。
     */
    private var rootAtLoad: String? = null

    /**
     * 进页面时「缓存页文件夹入口」开关（[FolderPagePrefs]）的状态。
     *
     * 这个开关决定本页是「文件夹平铺在缓存页」还是「顶部一行文件夹入口 + 独立文件夹页」，
     * 用户从设置回来时它可能已经变了，onResume 据此决定要不要重排整张表。
     */
    private var folderPageEnabledAtLoad: Boolean = false

    /**
     * 最近一次扫描用的根目录对象。
     *
     * 删除必须按「这个条目是哪个根扫出来的」下手，而不是「当前 getVideoDownloadPath() 是哪个」：
     * 用户刚改过缓存路径 / 降级标记刚翻转、列表还没重扫时，两者会不一致，按当前根删就又回到
     * 「删一个不存在的路径」的老坑（反馈 #58）。
     */
    private var scannedRoot: File? = null
    /** 本次加载的分阶段诊断，只含模式、数量与耗时，不含路径或标题。 */
    private var lastLoadDiagnostics = "模式=快照复用"

    /**
     * 上一次重扫时 [CacheChangeSignal] 的版本号（反馈 #162）。
     *
     * 详情页「长按清缓存」删的是磁盘文件，那时最上层是详情页，本页的 [refreshAfterExternalChange]
     * 够不着；而 [onResume] 只认降级状态 / 根目录 / 文件夹入口开关，文件变了它不会重扫。于是条目
     * 赖着不走、计数（`VideoFolder.getVideoCount()`）虚高、封面文件已删显示成黑块。记下扫描时的版本号，
     * 回来时对不上就重扫。
     */
    private var cacheVersionAtLoad: Long = 0L

    /**
     * 本轮扫描发现的「音轨分离」缓存目录（`video.mp4` + `audio.m4a` 并存，反馈 #231）。
     *
     * 扫描本身只读，收集起来等整页扫完再一次性交给 [CacheAudioRepair]：合并耗时几秒到几十秒，
     * 不能挂在扫描路径上；而且排进队列即刻返回，列表照旧显示这一条。
     */
    private val pendingAudioRepairDirs = LinkedHashSet<File>()

    // ===================== 多选（26.11.02） =====================

    /** 是否处于多选模式。打开后列表点击/长按都变成勾选，底部条换成「已选 N 项 / 操作 / 退出」。 */
    private var selectionMode = false

    /** 勾中的视频，按标题（= 缓存目录名，同一次扫描里唯一）记，刷新后仍能对上。 */
    private val selectedVideoTitles = LinkedHashSet<String>()

    /** 勾中的文件夹，按名称记。 */
    private val selectedFolderNames = LinkedHashSet<String>()

    private lateinit var multiSelectBar: ViewGroup

    /** 圆屏下的底部条收敛器；方屏为 null（见 [RoundBottomBar]）。 */
    private var selectionBarOverflow: RoundBottomBar.Overflow? = null

    private lateinit var textSelectedCount: TextView
    private lateinit var btnMultiSelect: TextView

    /** 多选态的「全选 / 全不选」（26.11.11，反馈 #94）。 */
    private lateinit var btnMultiSelectAll: TextView
    private lateinit var btnMultiOperate: TextView
    private lateinit var btnMultiExit: TextView

    // ============ 排序与搜索（26.11.02 反馈 #94；26.11.05 改为拖动；26.12.03 加字段排序） ============

    /**
     * 拖动模式：打开后条目不响应点击，长按可以上下拖动，松手即把顺序写回文件夹 / 未分类顺序记录。
     *
     * 26.12.03（反馈 #385）起它只管「拖动」一件事：底部「排序」改成了弹字段菜单，
     * 「拖动」是新拆出来的独立按钮（见 [setupSelectionBar]）。字段档下点「拖动」会先接管成手动顺序，
     * 否则松手重排时字段排序仍然生效，刚拖的位置等于白拖（见 [enterSortMode]）。
     */
    private var sortMode = false

    /**
     * 字段排序口径（26.12.03 反馈 #385）。[CacheSortOrder.Spec.MANUAL] = 用户拖出来的顺序，也是默认。
     *
     * 全局只记一份（[CacheSortStore]），不跟缓存根目录走：进页面读一次，选完立刻落盘。
     */
    private var cacheSortSpec = CacheSortOrder.Spec.MANUAL

    /** 未分类视频的持久化顺序（标题列表）；进页面时从 [CacheListOrderStore] 读，拖动后由适配器就地更新。 */
    private var unclassifiedOrder: List<String> = emptyList()

    /** 当前搜索词（已归一化，空串 = 不过滤）。不持久化：下次进页面先看到完整缓存更符合预期。 */
    private var searchKeyword = ""

    private lateinit var btnSort: TextView
    private lateinit var btnDrag: TextView
    private lateinit var btnSearch: TextView
    private lateinit var btnSearchClear: TextView

    /** 底栏「本机」（反馈 #485）：进本机视频页。缓存页之外没人用这个 id，布局里默认 gone。 */
    private lateinit var btnDeviceVideo: TextView
    /** 底栏「听全部」：在缓存根目录与缓存文件夹内直接可见，一键进入听歌模式。 */
    private lateinit var btnListenAll: TextView

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 诊断日志：缓存页在 Android 5 上曾经整页崩且没有 Java 栈（用户反馈 26.11），
        // 这里把进页面到扫描完成的每一步都记进全量日志（Debug + -PdiagLog 才落盘，见 PublicLogRecorder）。
        // 先记一行不碰 intent 的：下面取 folderPageName 要解析 Intent，万一坏在解析上也能留下「进过页面」。
        Logu.i("cache-page", "onCreate 进入")
        setContentView(R.layout.activity_simple_main_refresh)

        // 记下这层缓存页，文件夹页销毁时把「最近实例」还回来（见 companion 里的 cachePageRef）
        if (!isFolderPage) cachePageRef = WeakReference(this)

        recyclerView = findViewById(R.id.recyclerView)
        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)
        // 下拉刷新 = 真正的重扫（[refresh] → loadData），也是「自动刷新」关掉之后唯一的手动刷新入口。
        // 注意本类继承 InstanceActivity 而**不是** RefreshListActivity（同目录的文件夹列表页才是），
        // 所以没有基类的 setOnRefreshListener、也没有 RefreshListActivity.kt:96 那句
        // `swipeRefreshLayout.isEnabled = false`——这里直接给字段挂 listener 就是本类的正确写法，
        // 不要"顺手改成基类方法"（26.11.18 试过，编译不过）。
        swipeRefreshLayout.setOnRefreshListener { refresh() }
        // 多选拖动连选（26.12.11）：长按由适配器回调起手，之后的 MOVE 由这里接管
        dragSelect = DragSelectTouch(recyclerView) { adapter }.also { it.attach() }

        val pageName = findViewById<TextView>(R.id.pageName)
        if (isFolderPage) {
            pageName.text = folderPageName
            // 文件夹页是二级页：顶栏箭头指向「退回缓存页」，点它就是 finish。
            // 图标走 TextViewCompat + StringUtil.getDrawable：传资源 id 的重载是原生加载，
            // API<21 遇到矢量箭头会崩
            TextViewCompat.setCompoundDrawablesRelativeWithIntrinsicBounds(
                pageName, StringUtil.getDrawable(pageName.context, R.drawable.arrow_back), null, null, null
            )
        } else {
            pageName.text = UiText.of("缓存")
        }

        Logu.i("cache-page", "onCreate 页面信息 folderPage=" + isFolderPage + " name=" + folderPageName)

        setupSelectionBar()

        // 底部条随列表收回：判据与顶部工具条共用 ScrollRetractDecider（见 handleSelectionBarScroll）
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                handleSelectionBarScroll(dy)
            }
        })

        findViewById<View>(R.id.top).setOnClickListener {
            if (isFolderPage) finish() else menuClick.run()
        }

        folderPageEnabledAtLoad = FolderPagePrefs.enabled()

        cacheTasks.execute {
            val taskStartedAt = SystemClock.elapsedRealtime()
            Logu.i("cache-page", "后台扫描任务开始")
            // 放到后台线程再解析根目录：带进程级写探针缓存，命中时几乎 0ms 且不再触盘改 mtime
            val resolvedDir = FileUtil.resolveVideoDownloadDir(this)
            Logu.i("cache-page", "解析缓存根 -> " + (resolvedDir?.absolutePath ?: "null")
                    + " fallback=" + FileUtil.isVideoFallbackActive())
            if (resolvedDir == null) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) MsgUtil.showMsg(UiText.of("存储目录当前不可写，下载会失败"))
                }
            }
            val root = resolvedDir ?: FileUtil.getVideoDownloadPath()
            fallbackAtLoad = FileUtil.isVideoFallbackActive()
            rootAtLoad = root.path
            scannedRoot = root
            configuredRootAtLoad = FileUtil.getConfiguredVideoDownloadPath().path
            allFilesAccessAtLoad = hasAllFilesAccess()

            // 先尝试用共享索引秒开（热切页面走内存 < 5ms，冷启动走应用私有 JSON < 20ms）
            val hit = CacheIndexStore.loadWithOrigin(root.path)
            if (hit != null) {
                folderList.clear()
                folderList.addAll(hit.snapshot.folders)
                videoList.clear()
                videoList.addAll(hit.snapshot.videos)
                unclassifiedOrder = CacheListOrderStore.load(root.path)
                cacheVersionAtLoad = hit.snapshot.cacheVersion
                setupAdapter()
                started = true
                val firstFrameMs = SystemClock.elapsedRealtime() - taskStartedAt

                val versionMatches = hit.snapshot.cacheVersion == CacheChangeSignal.snapshot()
                if (hit.fromMemory && versionMatches && !FolderPagePrefs.autoRefresh()) {
                    lastLoadDiagnostics = "模式=内存索引秒开"
                    Logu.w(
                        "cache-page",
                        "进入缓存页 " + lastLoadDiagnostics +
                            " 首帧=" + firstFrameMs + "ms" +
                            " 总耗时=" + (SystemClock.elapsedRealtime() - taskStartedAt) + "ms" +
                            " 条目数=" + videoList.size + " 夹数=" + folderList.size
                    )
                    return@execute
                }

                val externalRoots = ExternalCacheRoots.candidateRoots(root)
                val signature = CacheTreeSignature.of(root, externalRoots)
                if (versionMatches && !FolderPagePrefs.autoRefresh() && hit.snapshot.signature == signature) {
                    lastLoadDiagnostics = "模式=私有索引+指纹一致"
                    Logu.w(
                        "cache-page",
                        "进入缓存页 " + lastLoadDiagnostics +
                            " 首帧=" + firstFrameMs + "ms" +
                            " 总耗时=" + (SystemClock.elapsedRealtime() - taskStartedAt) + "ms" +
                            " 条目数=" + videoList.size + " 夹数=" + folderList.size
                    )
                    return@execute
                }

                // 自动刷新开启，或冷启动/版本变化发现指纹失配：后台静默重扫校验，真有变动才局部/整表刷新
                val oldFolders = ArrayList(folderList)
                val oldVideos = ArrayList(videoList)
                val oldOrder = unclassifiedOrder
                loadData(preResolvedRoot = root, preResolvedExternalRoots = externalRoots)
                if (hasSnapshotDifference(oldFolders, oldVideos, oldOrder, folderList, videoList, unclassifiedOrder)) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        adapter?.setUnclassifiedOrder(unclassifiedOrder)
                        adapter?.setData(ArrayList(folderList), ArrayList(videoList), folderPageName)
                        pruneSelection()
                        updateSelectionBar()
                    }
                }
                Logu.w(
                    "cache-page",
                    "进入缓存页 模式=索引秒开+后台校验 首帧=" + firstFrameMs + "ms" +
                        " " + lastLoadDiagnostics +
                        " 总耗时=" + (SystemClock.elapsedRealtime() - taskStartedAt) + "ms" +
                        " 条目数=" + videoList.size + " 夹数=" + folderList.size
                )
                return@execute
            }

            // 无可用索引（首次使用 / 索引已被失效）：显示转圈并首次全量扫描
            runOnUiThread {
                if (!isFinishing && !isDestroyed) swipeRefreshLayout.setRefreshing(true)
            }
            loadData(preResolvedRoot = root)
            setupAdapter()
            started = true
            Logu.i("cache-page", "后台扫描任务结束")
            Logu.w(
                "cache-page",
                "进入缓存页 模式=首次扫描 " + lastLoadDiagnostics +
                    " 总耗时=" + (SystemClock.elapsedRealtime() - taskStartedAt) + "ms" +
                    " 条目数=" + videoList.size + " 夹数=" + folderList.size
            )
        }
    }

    override fun onResume() {
        super.onResume()
        if (!started) return
        // 纯内存/SP 轻量检查，主线程 0 磁盘 I/O；真有变化再进后台 refresh() 探测与重扫
        val versionChanged = CacheChangeSignal.snapshot() != cacheVersionAtLoad
        val folderPageChanged = FolderPagePrefs.enabled() != folderPageEnabledAtLoad
        val configuredNow = FileUtil.getConfiguredVideoDownloadPath().path
        val configuredChanged = configuredNow != configuredRootAtLoad
        val allFilesNow = hasAllFilesAccess()
        val allFilesChanged = allFilesNow != allFilesAccessAtLoad
        if (configuredChanged || allFilesChanged) {
            Logu.i("cache-page", "onResume 重扫：配置路径或全盘权限变化")
            configuredRootAtLoad = configuredNow
            allFilesAccessAtLoad = allFilesNow
            FileUtil.invalidateVideoDirProbeCache()
            refresh()
            return
        }
        if (versionChanged) {
            Logu.i("cache-page", "onResume 重扫：缓存改动版本变化")
            refresh()
            return
        }
        if (folderPageChanged) {
            Logu.i("cache-page", "onResume 重扫：文件夹入口开关变化")
            folderPageEnabledAtLoad = FolderPagePrefs.enabled()
            refresh()
        }
    }

    private fun hasAllFilesAccess(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        return try {
            Environment.isExternalStorageManager()
        } catch (_: Throwable) {
            false
        }
    }

    private fun loadData(
        preResolvedRoot: File? = null,
        preResolvedExternalRoots: List<File>? = null
    ) {
        Logu.i("cache-page", "loadData 开始 folderPage=" + isFolderPage + " name=" + folderPageName)
        val loadStartedAt = SystemClock.elapsedRealtime()
        // 加载文件夹
        folderList.clear()
        folderList.addAll(FolderManager.getAllFolders())

        // 扫描视频（根目录只取一次：getVideoDownloadPath 会顺带维护 .nomedia，扫描和后续解析必须同一个根）
        val root = preResolvedRoot ?: FileUtil.resolveVideoDownloadDir(this) ?: FileUtil.getVideoDownloadPath()
        val externalRoots = preResolvedExternalRoots ?: ExternalCacheRoots.candidateRoots(root)
        Logu.i("cache-page", "loadData 根目录=" + root.absolutePath + " 夹数=" + folderList.size)
        // 「自动刷新」关着时靠这个指纹判断磁盘有没有变过（反馈 #211，见 CacheTreeSignature）。
        // 必须在扫描**之前**算：扫描过程中才发生的改动会让指纹偏掉，下次进页面宁可再扫一遍，
        // 也不要把半新半旧的结果当成「缓存没变」留着。
        val signatureAtStart = CacheTreeSignature.of(root, externalRoots)
        // 记下这次真正扫描的是哪个根，onResume 才能判断「根目录换了要重扫」
        rootAtLoad = root.path
        scannedRoot = root
        fallbackAtLoad = FileUtil.isVideoFallbackActive()
        configuredRootAtLoad = FileUtil.getConfiguredVideoDownloadPath().path
        allFilesAccessAtLoad = hasAllFilesAccess()
        // 记下扫描开始时的缓存改动版本：扫描期间 / 之后别处改了文件，回来时好重扫（反馈 #162）
        cacheVersionAtLoad = CacheChangeSignal.snapshot()
        videoList.clear()
        scannedMetas.clear()
        // 上一轮扫描登记的探测请求随列表一起作废（它们指向的条目已经不在这个列表里了）
        pendingDurationProbes.clear()
        // 文件夹页整页只显示这一个夹的条目，全量扫等于把机器上所有缓存的目录都 stat + 读一遍
        // 元数据：夹多、缓存多时每次点进来都要卡几秒（反馈 #211）。所以夹页只扫记录里属于本夹的
        // 那些目录名（见 folderScanTitles）；缓存根页仍全量扫。
        val indexStartedAt = SystemClock.elapsedRealtime()
        val onlyTitles = if (isFolderPage) folderScanTitles(root, externalRoots) else null
        val indexCost = SystemClock.elapsedRealtime() - indexStartedAt
        Logu.i("cache-page", "loadData 限定目录数=" + (onlyTitles?.size ?: -1))
        val localScanStartedAt = SystemClock.elapsedRealtime()
        scanVideos(root, onlyTitles = onlyTitles)
        val localScanCost = SystemClock.elapsedRealtime() - localScanStartedAt
        Logu.i("cache-page", "loadData 本机根扫描后条目数=" + videoList.size)

        // 别的分支的缓存目录：包名改没改都认，判据只看目录里有没有成品（见 ExternalCacheRoots）
        val externalScanStartedAt = SystemClock.elapsedRealtime()
        appendExternalSources(root, onlyTitles, externalRoots)
        val externalScanCost = SystemClock.elapsedRealtime() - externalScanStartedAt
        Logu.i("cache-page", "loadData 含外部根扫描后条目数=" + videoList.size)

        // 兜底：已知非空夹的记录与盘面不一致时保留全量恢复；合法空夹绝不再全扫。
        val recoveredFull = LocalCacheScanner.shouldRecoverFull(onlyTitles, videoList.size)
        var recoveryCost = 0L
        if (recoveredFull) {
            val recoveryStartedAt = SystemClock.elapsedRealtime()
            Logu.i("cache-page", "loadData 夹页结果为空，退回全量扫描")
            scanVideos(root)
            appendExternalSources(root, null, externalRoots)
            recoveryCost = SystemClock.elapsedRealtime() - recoveryStartedAt
        }

        // 加载每个视频的元数据（目录要按实际落盘位置解析，不能假设「根/标题」）
        // 注意顺序：外部条目的夹名要等这一轮读完（含退回元数据那条路）才全，建夹必须在它之后
        //
        // 夹名归属按「记录优先、元数据兜底」解析（反馈 #254）：夹卡上的「N 个视频」、夹的封面、
        // 夹页扫描白名单全部取自 .folders_info.json，而夹内页的可见判据取的是 .video_meta.json 的
        // folderName。两边一旦不一致（老版本只往 json 里写过归属、改夹名时目录没找到、
        // 手改过 json），就变成「外面写着 N 个、点进去一条都没有」。所以这里让记录当主口径，
        // 并把不一致的两边顺手写回一致——只在这一轮写一次，盘面一致后不再写。
        val metadataStartedAt = SystemClock.elapsedRealtime()
        Logu.i("cache-page", "loadData 开始读元数据，条目数=" + videoList.size)
        val folderNames = HashSet<String>(folderList.size * 2)
        for (folder in folderList) {
            val name = folder.name
            if (!name.isNullOrEmpty()) folderNames.add(name)
        }
        val recordIndex = CacheFolderResolver.titleIndex(folderList)
        // 夹表为空时还得知道是「用户真的没有夹」还是「json 读不出来」：前者允许自愈元数据，
        // 后者一律不写（反馈 #254 残留，见 CacheFolderResolver.needsMetaHeal）
        val foldersFileIntact = FolderManager.isFoldersFileIntact()
        val recordHeals = HashMap<String, MutableList<String>>()
        var metaIndex = 0
        for (video in videoList) {
            metaIndex++
            try {
                // 优先直接复用 LocalCacheScanner 阶段已经顺手读出的目录与元数据，免去二次 resolveVideoDir 与读盘
                val scanned = scannedMetas[video]
                val dir = scanned?.dir ?: resolveVideoDir(rootOf(video), video)
                Logu.d("cache-page", "读元数据 " + metaIndex + "/" + videoList.size + " " + video.title + " -> " + dir.absolutePath)
                val meta = scanned?.meta ?: VideoMetaManager.readMeta(dir)
                if (video.externalRoot.isNullOrEmpty()) {
                    val recordName = recordIndex[FileUtil.stringToFile(video.title)] ?: ""
                    val resolved = CacheFolderResolver.resolve(recordName, meta.folderName, folderNames)
                    video.folderName = resolved
                    if (CacheFolderResolver.needsMetaHeal(
                            resolved, meta.folderName, folderNames, foldersFileIntact
                        )
                    ) {
                        VideoMetaManager.updateFolderNameIn(dir, resolved)
                    }
                    if (CacheFolderResolver.needsRecordHeal(resolved, recordName)) {
                        recordHeals.getOrPut(resolved) { ArrayList() }.add(video.title)
                    }
                } else {
                    video.folderName = ""
                    // 对方根目录没有 .folders_info.json（或被删过）时，退回到这条视频自己的元数据
                    if (video.externalFolder.isNullOrEmpty()) {
                        video.externalFolder = meta.folderName
                    }
                }
                video.aid = meta.aid
                video.cid = meta.cid
            } catch (e: Exception) {
                Logu.w("cache-page", "读元数据失败 " + video.title + " -> " + e.javaClass.simpleName + ": " + e.message)
            }
        }
        Logu.i("cache-page", "loadData 元数据读完，条目数=" + videoList.size)

        // 元数据里有夹名、夹记录里没有这条标题：补进 .folders_info.json（整批读一次写一次）
        var recordHealCount = 0
        if (recordHeals.isNotEmpty()) recordHealCount = FolderManager.adoptTitles(recordHeals)

        // 对方的文件夹在本机侧先建一份，再让外部条目归进去（见 ensureExternalFolders）
        ensureExternalFolders()
        val metadataCost = SystemClock.elapsedRealtime() - metadataStartedAt

        // 未分类视频没有「列表本身」可以写顺序，单独存在 SharedPreferences 里，按缓存根目录分键。
        // 必须在第一次 setData 之前读出来，否则进页面会先按扫描顺序画一遍再跳一下。
        unclassifiedOrder = CacheListOrderStore.load(root.path)

        // 存一份本次全量结果到共享内存 + 私有索引，供下次秒开（反馈 #211）。
        // 单夹限定扫描的结果只含一个夹的子集，不能覆盖全局全量索引，但可以局部合并回已有的全量索引。
        val snapshotSignature = if (recordHealCount > 0) CacheTreeSignature.of(root, externalRoots) else signatureAtStart
        val snapshotStartedAt = SystemClock.elapsedRealtime()
        val isFullScan = !isFolderPage || onlyTitles == null || recoveredFull
        if (isFullScan) {
            CacheIndexStore.save(
                CacheIndexStore.CacheIndexSnapshot(
                    rootPath = root.path,
                    signature = snapshotSignature,
                    cacheVersion = cacheVersionAtLoad,
                    folders = folderList,
                    videos = videoList,
                    externalRootPaths = externalRoots.map { it.absolutePath }
                )
            )
        } else {
            CacheIndexStore.getInMemory(root.path)?.let { existing ->
                val mergedVideos = ArrayList<LocalVideo>(existing.videos.size + videoList.size)
                for (v in existing.videos) {
                    if (v.folderName != folderPageName) mergedVideos.add(v)
                }
                mergedVideos.addAll(videoList)
                CacheIndexStore.save(
                    CacheIndexStore.CacheIndexSnapshot(
                        rootPath = root.path,
                        signature = snapshotSignature,
                        cacheVersion = cacheVersionAtLoad,
                        folders = folderList,
                        videos = mergedVideos,
                        externalRootPaths = externalRoots.map { it.absolutePath }
                    )
                )
            }
        }
        val snapshotCost = SystemClock.elapsedRealtime() - snapshotStartedAt
        val scanMode = when {
            !isFolderPage -> "全量"
            onlyTitles == null -> "索引恢复"
            recoveredFull -> "全量恢复"
            onlyTitles.isEmpty() -> "限定空夹"
            else -> "限定扫描"
        }
        lastLoadDiagnostics = "模式=" + scanMode +
            " 白名单=" + (onlyTitles?.size ?: -1) +
            " 索引=" + indexCost + "ms" +
            " 本机扫描=" + localScanCost + "ms" +
            " 外部扫描=" + externalScanCost + "ms" +
            " 全量恢复=" + recoveryCost + "ms" +
            " 元数据=" + metadataCost + "ms" +
            " 快照=" + snapshotCost + "ms"

        // 整页扫完再排后台重封装（反馈 #231）：这一步不阻塞、不改上面的列表
        Logu.i("cache-page", "loadData 完成 条目数=" + videoList.size + " 后台重封装=" + pendingAudioRepairDirs.size)
        // W 级能看到「真扫一遍花多久」（反馈 #368：用户日志只收 W/E，info 进不去）
        Logu.w(
            "cache-page",
            "loadData " + lastLoadDiagnostics +
                " 总耗时=" + (SystemClock.elapsedRealtime() - loadStartedAt) + "ms" +
                " 条目数=" + videoList.size + " 夹页=" + isFolderPage
        )
        flushAudioRepairs(root)
        // 列表已经可以看了，时长再慢慢补（26.11.29）
        fillDurations()
    }

    /**
     * 把这一轮扫描里「时长还不知道」的文件排进后台串行探测（26.11.29，卡片时长功能）。
     *
     * 探测要打开视频文件读容器头，几十条缓存一起在主线程读会直接卡住列表，所以：
     *
     * - 扫的时候先用 [LocalDurationStore.cachedSeconds] 查一次（查表 + 偶尔读个小 JSON），
     *   老缓存第二次进来就都命中了；
     * - 剩下的等列表画出来之后才交给 [CenterThreadPool]，**一次一个文件串行**读，
     *   同一视频各页合并回填，只更新该行的副标题和时长角标。
     *
     * 开关关着时整批跳过：用户不要这个角标，就没必要为了它把所有缓存文件读一遍。
     */
    private fun fillDurations() {
        if (pendingDurationProbes.isEmpty()) return
        val jobs = ArrayList(pendingDurationProbes)
        pendingDurationProbes.clear()
        if (!SharedPreferencesUtil.getBoolean(
                SettingsKeys.SHOW_VIDEO_DURATION, SettingsKeys.SHOW_VIDEO_DURATION_DEFAULT
            )
        ) {
            Logu.i("cache-page", "时长探测跳过：卡片时长开关关着")
            return
        }
        Logu.i("cache-page", "开始后台探测时长，待探=" + jobs.size)
        CenterThreadPool.run {
            val probed = LocalCacheScanner.probeDurations(jobs, LocalDurationStore::probeAndStore) { video, pages ->
                CenterThreadPool.runOnUiThread {
                    // 扫描之后列表可能已被重扫整份换掉：对象还在才回填，否则改的是一份没人看的对象
                    if (videoList.none { it === video }) return@runOnUiThread
                    val durations = video.durationList ?: ArrayList<Long>().also { video.durationList = it }
                    for ((page, seconds) in pages) {
                        while (durations.size <= page) durations.add(0L)
                        durations[page] = seconds
                    }
                    adapter?.notifyVideoDurationChanged(video)
                    CacheIndexStore.updateDurationInMemory(currentScanRoot().path, video, flushDisk = false)
                }
            }
            // 同一主线程队列里排在全部回填之后，再把快照复制和写盘交回后台。
            if (probed > 0) CenterThreadPool.runOnUiThread {
                CenterThreadPool.run { CacheIndexStore.flushToDisk(async = false) }
            }
            Logu.i("cache-page", "时长探测完成，成功=" + probed + "/" + jobs.size)
        }
    }

    /**
     * 把这一轮扫到的双文件目录交给 [CacheAudioRepair] 后台重封装（反馈 #231）。
     *
     * 只认本机下载根下的目录：外部缓存根属于别的分支，替换/删除那里的文件等于改别人的数据
     * （扫描侧已经挡了一道，这里再按绝对路径核一遍，防止有人把外部目录塞进来）。
     * 队列自己去重、跳过正在播放的目录，重复调用没有副作用。
     */
    private fun flushAudioRepairs(root: File) {
        if (pendingAudioRepairDirs.isEmpty()) return
        val rootPrefix = root.absolutePath + File.separator
        val dirs = pendingAudioRepairDirs.filter { it.absolutePath.startsWith(rootPrefix) }
        pendingAudioRepairDirs.clear()
        if (dirs.isNotEmpty()) CacheAudioRepair.enqueueAll(dirs)
    }

    /** 判断后台静默校验后列表数据是否真有变化，无变化时不动已渲染的列表（防封面整屏闪烁）。 */
    private fun hasSnapshotDifference(
        oldFolders: List<VideoFolder>,
        oldVideos: List<LocalVideo>,
        oldOrder: List<String>,
        newFolders: List<VideoFolder>,
        newVideos: List<LocalVideo>,
        newOrder: List<String>
    ): Boolean {
        if (oldOrder != newOrder) return true
        if (oldFolders.size != newFolders.size) return true
        for (i in oldFolders.indices) {
            if (oldFolders[i].name != newFolders[i].name ||
                oldFolders[i].videoTitles != newFolders[i].videoTitles
            ) return true
        }
        if (oldVideos.size != newVideos.size) return true
        val oldMap = HashMap<String, LocalVideo>(oldVideos.size * 2)
        for (v in oldVideos) {
            oldMap[(v.title ?: "") + "|" + (v.externalRoot ?: "")] = v
        }
        for (v in newVideos) {
            val prev = oldMap[(v.title ?: "") + "|" + (v.externalRoot ?: "")] ?: return true
            if (prev.folderName != v.folderName ||
                prev.externalFolder != v.externalFolder ||
                prev.size != v.size ||
                prev.lastModified != v.lastModified ||
                prev.resumeMs != v.resumeMs ||
                prev.pageList != v.pageList ||
                prev.durationList != v.durationList
            ) return true
        }
        return false
    }

    /**
     * 扫一个根目录下的缓存视频，结果追加进 [videoList]。
     *
     * 扫描本体在 [LocalCacheScanner]（反馈 #324：「继续播放」还原缓存时要按同一套判据重建条目，
     * 这套逻辑不能只长在本页）。这里只把它的三个副作用接回本页的字段：条目、待探测时长、待重封装目录。
     *
     * @param externalRoot 非空 = 这是别的分支的目录（只读来源）
     * @param onlyTitles 非空 = 只认这些目录名（文件夹页用，见 [folderScanTitles]）
     */
    private fun scanVideos(folder: File, externalRoot: String? = null, onlyTitles: Set<String>? = null) {
        val result = LocalCacheScanner.scan(folder, externalRoot, onlyTitles)
        videoList.addAll(result.videos)
        pendingDurationProbes.addAll(result.durationProbes)
        pendingAudioRepairDirs.addAll(result.audioRepairDirs)
        scannedMetas.putAll(result.metaByVideo)
    }

    /**
     * 追加「别的分支的缓存目录」里的视频（只读）。
     *
     * 目录怎么找、为什么不认包名，见 [ExternalCacheRoots]。这里只做两件事：
     * 挨个扫（判据、多 P 折叠、画质文本全部复用 [scanVideos]，不另写一套），
     * 以及**按标题去重** —— 从那个分支导入到本机的视频会同时出现在两边，列两遍最容易
     * 让人以为「没导干净」，所以本机已有同标题时保留本机那条。合集之间是例外：
     * 同名的两边都是合集时按**页**合并（见 [CachePageSources.mergePages]），因为番剧与多 P
     * 合集的落盘结构是「父目录 + 集名子目录」，改过缓存位置之后同一季的集常常一半在这边、
     * 一半留在那边，整条丢掉就是「第一季点开只有 6、7 两集」（反馈 #217）。
     */
    private fun appendExternalSources(
        mainRoot: File,
        onlyTitles: Set<String>? = null,
        preResolvedExternalRoots: List<File>? = null
    ) {
        // 标题 → 已在 videoList 里的下标。以前这里只记标题（HashSet），同名条目一律丢掉 ——
        // 反馈 #217 / #214 的根因就在这里：番剧与合集的落盘结构是「季名父目录 + 集名子目录」，
        // 改过缓存位置后一半集在本机根、一半留在旧根（判成外部来源），整条丢掉就只剩本机那几集。
        // 现在合集之间按**页**合并（页名重复才跳过），其它情况仍按老规矩只留本机那条。
        val indexByTitle = HashMap<String, Int>()
        for (index in videoList.indices) {
            val title = videoList[index].title
            if (!title.isNullOrEmpty() && !indexByTitle.containsKey(title)) indexByTitle[title] = index
        }
        val externalRoots = preResolvedExternalRoots ?: ExternalCacheRoots.candidateRoots(mainRoot)
        Logu.i("cache-page", "appendExternalSources 候选根数=" + externalRoots.size)
        for (dir in externalRoots) {
            Logu.i("cache-page", "appendExternalSources 扫描外部根 " + dir.absolutePath)
            // scanVideos 只往 videoList 尾巴追加，记下起点就能只处理这一批
            val before = videoList.size
            scanVideos(dir, dir.path, onlyTitles)
            // 对方也按文件夹整理过：把它的 .folders_info.json 读成「标题 → 夹名」，
            // 只用来显示和迁移时还原分类，不写进本机的 folderName（见 LocalVideo.externalFolder）
            val folderIndex = CacheMigrator.folderIndex(dir)
            var i = before
            while (i < videoList.size) {
                val video = videoList[i]
                val title = video.title
                if (title.isNullOrEmpty()) {
                    videoList.removeAt(i)
                    continue
                }
                val existing = indexByTitle[title]
                if (existing == null) {
                    video.externalFolder = CacheMigrator.folderOf(folderIndex, title)
                    indexByTitle[title] = i
                    i++
                    continue
                }
                // 同名：两边都是合集就按页并到本机那条尾巴上（页根一起记，删除 / 写弹幕才知道
                // 这几页不能按本机根算）；并进去之后外部这条不再单独显示（存量下标不受影响：
                // existing 一定小于 i，removeAt(i) 不会让它左移）
                videoList.getOrNull(existing)?.let { CachePageSources.mergePages(it, video) }
                videoList.removeAt(i)
            }
        }
    }

    /**
     * 文件夹页要扫的目录名集合，返回 null 表示不限（按全量扫）。
     *
     * 记录的来源有两个：本机 `.folders_info.json`（[FolderManager.getFolderVideos]），以及别的
     * 分支的缓存根（[CacheMigrator.folderIndex]，只要夹名对得上的）。本机记录存的是原始标题，
     * 磁盘目录名是清洗过的，所以统一按 [FileUtil.stringToFile] 归一。
     *
     * 已知夹记录为空时返回空集合：只列根目录，不读取任何视频目录，也不触发全量恢复。
     * 本机索引没有当前夹、或外部索引文件损坏时返回 null，保留旧缓存的全量恢复能力。
     */
    private fun folderScanTitles(root: File, externalRoots: List<File>): Set<String>? {
        val titles = HashSet<String>()
        val localFolder = folderList.firstOrNull { it.name == folderPageName }
        for (title in localFolder?.videoTitles.orEmpty()) {
            if (!title.isNullOrEmpty()) titles.add(FileUtil.stringToFile(title))
        }
        for (external in externalRoots) {
            val index = CacheMigrator.readFolderIndex(external)
            if (!index.usable) {
                Logu.w("cache-page", "外部夹索引损坏，保留全量恢复")
                return null
            }
            for ((title, name) in index.titles) {
                if (name == folderPageName) titles.add(title)
            }
        }
        if (localFolder == null && titles.isEmpty()) return null
        Logu.i("cache-page", "folderScanTitles 命中目录数=" + titles.size + " 已知本机夹=" + (localFolder != null))
        return titles
    }

    /**
     * 对方的文件夹在本机侧先建一份（口径：有文件夹数据就先建夹，点进去就能播）。
     *
     * 只建夹、**不写本机的视频记录**：这些条目仍然是外部只读条目，夹内成员靠
     * `video.folderName` 过滤（见 [orderedVideosInFolder]）；等用户把它们「迁移到本应用」时，
     * [FolderManager.ensureFolderAndAdd] 才会把夹记录正式补上。
     *
     * 必须在元数据读完**之后**调用：外部条目的夹名可能来自对方根目录的 .folders_info.json，
     * 也可能来自它自己的元数据（见 loadData），后者只有这一轮读完才知道。
     */
    private fun ensureExternalFolders() {
        val wanted = ArrayList<String>()
        for (video in videoList) {
            if (video.externalRoot.isNullOrEmpty()) continue
            val name = video.externalFolder
            if (!name.isNullOrEmpty()) wanted.add(name)
        }
        if (wanted.isEmpty()) return
        Logu.i("cache-page", "ensureExternalFolders 需要夹数=" + wanted.size)
        val existing = HashSet<String>(folderList.size * 2)
        for (folder in folderList) existing.add(folder.name)
        // 夹名不合法 / 建夹失败的不会进 existing，那些条目最后留在未分类，不会凭空消失
        for (name in CacheMigrator.foldersToCreate(existing, wanted)) {
            if (FolderManager.createFolder(name)) {
                folderList.add(VideoFolder(name))
                existing.add(name)
            }
        }
        for (video in videoList) {
            if (video.externalRoot.isNullOrEmpty()) continue
            val name = video.externalFolder
            video.folderName = if (!name.isNullOrEmpty() && existing.contains(name)) name else ""
        }
    }

    /** 这条条目是哪个根扫出来的：外部只读来源有自己的根，其余用本次扫描的本机根。 */
    private fun rootOf(video: LocalVideo): File =
        video.externalRoot?.takeIf { it.isNotEmpty() }?.let { File(it) } ?: currentScanRoot()

    /**
     * 算一下下载列表里有几条失败 / 中断，写到「下载列表」入口行上（反馈 #468）。
     *
     * **必须在后台线程调用**（要读下载库）；本页的两个调用点都在扫盘的后台块里。
     * 结果回到 UI 线程再交给适配器，适配器只刷那一行。
     */
    private fun refreshDownloadFailCount() {
        val summary = DownloadFailSummary.count(DownloadService.getAll().orEmpty(), DownloadService.started)
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            adapter?.downloadFailCount = summary.failed
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun setupAdapter() {
        if (!isFolderPage) com.RobinNotBad.BiliClient.activity.dashboard.DashboardCounts.sawDownloads(videoList.size)
        Logu.i("cache-page", "setupAdapter 夹数=" + folderList.size + " 条目数=" + videoList.size)
        // 进页面读一次排序方式：全局一份（[CacheSortStore]），与夹内 / 未分类那两套按根路径存的顺序不同
        cacheSortSpec = CacheSortStore.load()
        adapter = CacheListAdapter(this)

        // 文件夹操作回调
        adapter!!.onFolderClick = { idx -> openFolder(idx) }
        adapter!!.onNewFolderClick = { showNewFolderDialog() }
        // 顶部「文件夹 N」入口（仅开关打开时存在）：用 launcher 起独立页，回来能重扫
        adapter!!.onFolderListClick = {
            folderListLauncher.launch(Intent(this, LocalFolderListActivity::class.java))
        }
        adapter!!.onFolderMenu = { idx -> showFolderMenu(idx) }
        // 26.11.25（反馈 #307）：夹内分区标题行不再承担「返回」（它紧贴第一条视频，小屏上误触即退出本页），
        // 所以也不再绑 onBackFromFolder。文件夹页的返回走顶栏箭头（onCreate 里 R.id.top 的点击）、
        // 返回键、手表右滑，三条都还在。

        adapter!!.onVideoMenu = { idx -> showVideoMenu(idx) }
        adapter!!.onVideoPlayInVirtualCollection = { folderName, videoIdx -> playVirtualCollection(folderName, videoIdx) }
        adapter!!.onVideoToggle = { idx -> toggleVideoSelection(idx) }
        adapter!!.onFolderToggle = { idx -> toggleFolderSelection(idx) }
        // 多选态长按起手拖动连选（26.12.11）：起不来（分区标题行等）就回落到原来的勾选。
        // 滑过条目的翻转由 CacheListAdapter.dragSelectAt 直接调上面两个 toggle，不走基类那条通用路径
        adapter!!.onSelectionDragStart = { position -> dragSelect?.begin(position) == true }

        // 先把持久化的顺序 / 搜索状态交给适配器：setData 重建列表时就直接按用户的顺序画，
        // 不会出现「先按扫描顺序画一遍、再跳成拖出来的顺序」的闪动
        adapter!!.setUnclassifiedOrder(unclassifiedOrder)
        adapter!!.setSearchKeyword(searchKeyword)
        // 排序口径也要在 setData 之前交进去：首帧就按上次选的档位画，不会先闪一遍手动序再跳
        adapter!!.sortSpec = cacheSortSpec
        adapter!!.onOrderDragFinished = { foldersChanged, videosChanged ->
            persistOrderChange(foldersChanged, videosChanged)
        }
        // 列表后续会在后台原地重扫，交给 RecyclerView 的必须是本轮不可变快照。
        adapter!!.setData(ArrayList(folderList), ArrayList(videoList), folderPageName)
        // 首帧就把「下载列表」入口行上的失败数带上，别等第一次刷新才出现（反馈 #468）
        refreshDownloadFailCount()

        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            recyclerView.layoutManager = getLayoutManager()
            recyclerView.adapter = adapter
            // 拖动排序和菜单设置页同一套：ItemTouchHelper 挂在 RecyclerView 上，长按条目时由适配器 startDrag
            val touchHelper = ItemTouchHelper(adapter!!.dragCallback)
            touchHelper.attachToRecyclerView(recyclerView)
            adapter!!.touchHelper = touchHelper
            updateSelectionBar()
            swipeRefreshLayout.setRefreshing(false)
        }
    }

    // ===================== 手动排序与搜索（26.11.02 反馈 #94；26.11.05 改为拖动排序） =====================

    /**
     * 进入排序模式：底部「排序」变「完成」，左边提示「长按条目拖动排序」，条目点击失效、长按可拖。
     *
     * 排序模式下不搜索：拖动只能在「看得见的子集」里排，过滤之后无法表达被隐藏条目的相对位置，
     * 所以先把搜索词清掉，并告诉用户现在看到的是全部缓存。
     */
    private fun enterSortMode() {
        if (sortMode) return
        if (selectionMode) exitSelectionMode()
        if (searchKeyword.isNotEmpty()) {
            applySearchKeyword("")
            MsgUtil.showMsg(getString(R.string.msg_cache_sort_show_all))
        }
        // 字段档下点「拖动」= 接管：先把眼前这个顺序固化成手动顺序，再开始拖。
        // 不接管的话松手落盘的是「旧手动序 + 这一拖」，回到列表又按字段重排，用户看到的是白拖一场。
        if (cacheSortSpec.field != CacheSortOrder.Field.MANUAL) {
            adoptCurrentOrderAsManual()
            applyCacheSort(CacheSortOrder.Spec.MANUAL)
            persistOrderChange(foldersChanged = false, videosChanged = true)
        }
        sortMode = true
        adapter?.sortMode = true
        updateSelectionBar()
    }

    private fun exitSortMode() {
        if (!sortMode) return
        sortMode = false
        adapter?.sortMode = false
        updateSelectionBar()
    }

    /**
     * 把「现在看到的顺序」固化成手动顺序（字段档 -> 手动档的接管）。
     *
     * 只改内存里的顺序记录，落盘交给 [persistOrderChange]，与拖动结束走同一条路——
     * 免得出现「拖出来的顺序存了、接管出来的顺序没存」两套路径。
     */
    private fun adoptCurrentOrderAsManual() {
        val ad = adapter ?: return
        val titles = ad.displayedVideoTitles
        if (titles.isEmpty()) return
        val inFolder = ad.currentFolderName
        if (inFolder.isEmpty()) {
            unclassifiedOrder = titles
            ad.setUnclassifiedOrder(titles)
        } else {
            // videoTitles 是 ArrayList（Java 字段），这里给的是只读 List，包一层再赋
            folderList.find { it.name == inFolder }?.videoTitles = ArrayList(titles)
        }
    }

    /**
     * 应用一种排序口径：落盘 + 交给适配器 + 立刻按新口径重排。
     *
     * 只影响「怎么画」，不动任何数据，也不改手动顺序记录：切回手动档时列表回到用户拖出来的次序。
     * 新下载的条目在字段档里按字段自然落位（「下载时间 新→旧」就排在最前），
     * 手动档仍然由 orderByStoredTitles 按扫描序补在末尾，不会丢条目。
     */
    private fun applyCacheSort(spec: CacheSortOrder.Spec) {
        cacheSortSpec = spec
        CacheSortStore.save(spec)
        val ad = adapter ?: return
        ad.sortSpec = spec
        ad.setData(ArrayList(folderList), ArrayList(videoList), ad.currentFolderName)
        pruneSelection()
        updateSelectionBar()
    }

    /**
     * 底部「排序」：弹字段单选（26.12.03 反馈 #385）。
     *
     * 一项一档，方向直接写进文案（「名字 A→Z」），手表上比另挂一个 ↑↓ 标记好读；
     * 点当前档位 = 切方向，点别的档位 = 换过去并回到该字段的默认方向（见 [CacheSortOrder.pick]）。
     * 排序是「看的顺序」，所以不额外进多选 / 拖动那种模式。
     *
     * 用 [TerminalDialog.singleChoice] 而不是 [TerminalDialog.menu]：当前档位要有选中态（主色 + 加粗 + ✓），
     * 跟其余页面的「选排序」一致；singleChoice 不自动关窗，选完在这里自己 dismiss。
     */
    private fun showSortMenu() {
        val fields = sortMenuFields()
        val items = fields.map { sortMenuItemText(cacheSortSpec, it) }
        // TerminalDialog 的工厂方法只 create 不 show：漏掉 .show() 就是「点了完全没反应」，
        // 26.12.03 反馈 #385 那版正是这样（76c33299 引入，本函数补回）。
        TerminalDialog.singleChoice(
            context = this,
            title = getString(R.string.text_cache_sort_menu_title),
            items = items,
            checked = fields.indexOf(cacheSortSpec.field)
        ) { sheet, which ->
            val field = fields.getOrNull(which) ?: return@singleChoice
            sheet.dialog.dismiss()
            applyCacheSort(CacheSortOrder.pick(cacheSortSpec, field))
        }.show()
    }

    /** 菜单档位顺序：手动在最前，其余按「名字 / 下载时间 / 大小 / 时长」——与反馈原文列的顺序一致。 */
    private fun sortMenuFields(): List<CacheSortOrder.Field> = listOf(
        CacheSortOrder.Field.MANUAL,
        CacheSortOrder.Field.NAME,
        CacheSortOrder.Field.TIME,
        CacheSortOrder.Field.SIZE,
        CacheSortOrder.Field.DURATION
    )

    /**
     * 一档菜单的文案。
     *
     * 当前档位显示「它现在的方向」，其它档位显示「点下去会变成的方向」（都从默认方向起步），
     * 用户不用先点一遍才知道某一档是升还是降。
     */
    private fun sortMenuItemText(current: CacheSortOrder.Spec, field: CacheSortOrder.Field): String {
        val ascending = if (current.field == field) current.ascending else field.defaultAscending
        return when (field) {
            CacheSortOrder.Field.MANUAL -> getString(R.string.text_cache_sort_manual)
            CacheSortOrder.Field.NAME ->
                getString(if (ascending) R.string.text_cache_sort_name_asc else R.string.text_cache_sort_name_desc)

            CacheSortOrder.Field.TIME ->
                getString(if (ascending) R.string.text_cache_sort_time_asc else R.string.text_cache_sort_time_desc)

            CacheSortOrder.Field.SIZE ->
                getString(if (ascending) R.string.text_cache_sort_size_asc else R.string.text_cache_sort_size_desc)

            CacheSortOrder.Field.DURATION ->
                getString(
                    if (ascending) R.string.text_cache_sort_duration_asc
                    else R.string.text_cache_sort_duration_desc
                )
        }
    }

    /**
     * 一次拖动结束，把当前顺序落盘。
     *
     * 只在松手时写一次（适配器在 clearView 里 post 回调），不在拖动过程中写：onMove 每挪一格都落盘
     * 既费 I/O，又可能被后台线程乱序覆盖。这里的写都是几百字节的小文件 / SharedPreferences，
     * 文件写入统一交给页面后台队列，避免列表扫描与排序落盘交叉。
     */
    private fun persistOrderChange(foldersChanged: Boolean, videosChanged: Boolean) {
        val folderNames = if (foldersChanged) folderList.map { it.name } else null
        val inFolder = adapter?.currentFolderName ?: ""
        val rootPath = currentScanRoot().path
        val order = adapter?.unclassifiedVideoOrder?.toList() ?: emptyList()
        val titles = folderList.find { it.name == inFolder }?.videoTitles?.toList() ?: emptyList()
        cacheTasks.execute {
            if (folderNames != null) {
                FolderManager.saveFolderOrder(folderNames)
                CacheChangeSignal.markChanged()
                cacheVersionAtLoad = CacheChangeSignal.snapshot()
            }
            if (!videosChanged) return@execute
            if (inFolder.isEmpty()) {
                CacheListOrderStore.save(rootPath, order)
            } else {
                FolderManager.saveFolderVideoOrder(inFolder, titles)
                CacheChangeSignal.markChanged()
                cacheVersionAtLoad = CacheChangeSignal.snapshot()
            }
        }
    }

    /**
     * 某个文件夹里的视频，按用户拖出来的顺序返回。
     *
     * 虚拟合集是「整夹连播」，播放顺序必须和列表里看到的一致，否则拖完排序再点进合集又按扫描顺序播了。
     * 夹内顺序的唯一载体是 [VideoFolder.videoTitles]；扫描到了但记录里没有的视频，由
     * [LocalListSort.orderByStoredTitles] 按扫描顺序补在末尾，不会因为没记录就漏播。
     */
    private fun orderedVideosInFolder(folderName: String): List<LocalVideo> {
        val scanIndices = videoList.indices.filter { videoList[it].folderName == folderName }
        val stored = folderList.find { it.name == folderName }?.videoTitles ?: emptyList()
        val manualOrder = LocalListSort.orderByStoredTitles(scanIndices, stored) { videoList[it].title }
        // 播放顺序必须跟列表里看到的走（26.12.03 反馈 #385）：字段档下按同一口径再排一遍，
        // 否则「按大小」排好的夹子，点进合集又按拖出来的顺序播了
        val order = CacheSortOrder.order(
            scanIndices = manualOrder,
            spec = cacheSortSpec,
            titleAt = { videoList[it].title },
            timeAt = { videoList[it].lastModified },
            sizeAt = { videoList[it].size },
            durationAt = { videoList[it].totalDurationSeconds() }
        )
        return order.map { videoList[it] }
    }

    /** 搜索：与「新建文件夹」同一套输入弹窗；留空确认 = 清除搜索（沿用旧输入页的行为，26.12.10）。 */
    private fun showSearchDialog() {
        TerminalDialog.input(
            context = this,
            title = getString(R.string.text_cache_search_title),
            hint = getString(R.string.text_cache_search_hint),
            // 带出当前词，用户想在原词上改一个字时不用重新敲
            initialText = searchKeyword,
            // 沿用旧输入页写死的 30
            maxLength = 30,
            confirmText = getString(R.string.uitext_favoritevideolistactivity_016),
            // 留空确认 = 清除搜索：旧输入页空串也返回成功，这里必须放行（底部条的「清除」入口也留着）
            allowEmpty = true,
            onConfirm = { text -> applySearchKeyword(text) }
        ).show()
    }

    private fun applySearchKeyword(raw: String) {
        searchKeyword = LocalListSort.normalizeKeyword(raw)
        adapter?.setSearchKeyword(searchKeyword)
        // 搜出 0 条时列表里只剩一句「没有匹配的缓存」，但底部条必须留着，
        // 否则「清除」入口消失，用户只能退页面再进来才能恢复全量
        updateSelectionBar()
    }

    private fun clearSearch() {
        if (searchKeyword.isEmpty()) return
        applySearchKeyword("")
    }

    /**
     * 长按文件夹：整夹迁移（只有整夹都是外部条目时才给）/ 重命名 / 拆散。
     *
     * 夹内成员按 `video.folderName` 过滤（见 [orderedVideosInFolder]）。整夹都是外部条目时
     * 才值得整夹搬：混了本机条目就只搬一部分，剩下的还得留在这儿，不如让用户进夹后自己勾。
     */
    private fun showFolderMenu(folderIndex: Int) {
        if (folderIndex < 0 || folderIndex >= folderList.size) return
        val folder = folderList[folderIndex]
        val members = videoList.filter { it.folderName == folder.name }
        val externalOnly = members.isNotEmpty() && members.all { !it.externalRoot.isNullOrEmpty() }
        // 用「文案 + 动作」列表而不是按下标 when 分发：这夹里有几首纯音频是现算的，
        // 菜单项数量不再固定，一旦按下标分发就得跟着改三处（改漏就会把「随机播放」点成「拆散」）
        val ops = ArrayList<Pair<String, () -> Unit>>(5)
        if (externalOnly) {
            ops.add(
                UiText.fmt("迁移整个文件夹到本应用（%1\$d 条）", members.size) to {
                    confirmMigrate(members)
                }
            )
        }
        // 缓存里的音乐（下载时选了「仅音频」）与整夹视频均可直接进手表听歌模式（两层多P树 + 离线歌词）
        val audioOnlyCount = LocalAudioOnlyPolicy.countAudioOnly(members)
        if (audioOnlyCount >= 1) {
            ops.add(
                getString(R.string.audio_entry_listen_folder_audio, audioOnlyCount) to {
                    listenFolderInAudioPlayer(folder.name, audioOnlyFilter = true, shuffle = false)
                }
            )
        }
        if (audioOnlyCount >= 2) {
            ops.add(
                getString(R.string.audio_entry_listen_folder_shuffle, audioOnlyCount) to {
                    listenFolderInAudioPlayer(folder.name, audioOnlyFilter = true, shuffle = true)
                }
            )
            ops.add(
                getString(R.string.cache_audio_play_all, audioOnlyCount) to {
                    playAudioOnlyCollection(folder.name, shuffle = false)
                }
            )
            ops.add(
                getString(R.string.cache_audio_play_shuffle, audioOnlyCount) to {
                    playAudioOnlyCollection(folder.name, shuffle = true)
                }
            )
        }
        if (members.isNotEmpty() && members.size > audioOnlyCount) {
            ops.add(
                getString(R.string.audio_entry_listen_folder_all, members.size) to {
                    listenFolderInAudioPlayer(folder.name, audioOnlyFilter = false, shuffle = false)
                }
            )
        }
        ops.add(UiText.of("重命名") to { showRenameDialog(folderIndex) })
        // 「多选」与底栏同一个入口（不预勾）；危险项「拆散文件夹」仍在最后一位，danger 下标不用动
        ops.add(getString(R.string.uitext_favoritevideolistactivity_009) to { enterSelectionMode() })
        ops.add(UiText.of("拆散文件夹") to { showDisbandConfirmDialog(folderIndex) })
        TerminalDialog.menu(this, folder.name, ops.map { it.first }, danger = setOf(ops.lastIndex)) { which ->
            ops.getOrNull(which)?.second?.invoke()
        }.show()
    }

    /** 长按视频：原来的右滑设置面板改成一次长按弹出功能菜单，删除也并进菜单。 */
    private fun showVideoMenu(videoIndex: Int) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        val video = videoList[videoIndex]
        if (!video.externalRoot.isNullOrEmpty()) {
            // 别的分支的目录只读（见 LocalVideo.externalRoot）：删除 / 换分辨率 / 更新弹幕全都要往
            // 对方目录写文件，所以这里只有一条路——把它搬进本应用，搬完就是本机条目，功能自然齐全。
            TerminalDialog.menu(
                this,
                video.title,
                listOf(UiText.of("迁移到本应用"), getString(R.string.uitext_favoritevideolistactivity_009))
            ) { which ->
                when (which) {
                    0 -> confirmMigrate(listOf(video))
                    // 「多选」与底栏同一个入口（不预勾）
                    1 -> enterSelectionMode()
                }
            }.show()
            return
        }
        val isInFolder = adapter?.currentFolderName?.isNotEmpty() == true
        // 纯音频条目既没有弹幕、也没有第二个分辨率（只有一个「仅音频」画质项）：
        // 留着这两项只会让人点了没反应（控制台反馈 #325）。条目数随内容变，所以照样用
        // 「文案 + 动作」列表，删除仍在最后一位
        val audioOnly = LocalAudioOnlyPolicy.isAudioOnly(video)
        val ops = ArrayList<Pair<String, () -> Unit>>(6)
        ops.add(getString(R.string.audio_entry_listen_single) to { listenSingleLocalVideo(video) })
        if (!audioOnly) {
            ops.add(UiText.of("更新弹幕") to { updateDanmaku(videoIndex) })
            ops.add(UiText.of("切换分辨率") to { switchQuality(videoIndex) })
        }
        ops.add(getString(R.string.cache_update_segments) to { updateSegments(videoIndex) })
        ops.add(
            (if (isInFolder) UiText.of("移出文件夹") else UiText.of("添加到文件夹")) to {
                if (isInFolder) removeVideoFromFolder(videoIndex) else showMoveToFolderDialog(videoIndex)
            }
        )
        // 「导出音频」只在这条缓存里真有 audio.m4a 时才出现：DASH 双文件的普通视频也算，
        // 合并过的视频没有独立音轨，菜单里不出现（点了也没东西可导）。
        val audioDirs = CacheAudioExporter.audioPageDirs(video.videoFileList)
        if (audioDirs.isNotEmpty()) {
            ops.add(getString(R.string.cache_audio_export) to { exportAudio(videoIndex, audioDirs) })
        }
        ops.add(UiText.of("查看详情") to { viewVideoDetail(videoIndex) })
        // 「多选」与底栏同一个入口（不预勾）；危险项「删除视频」仍在最后一位，danger 下标不用动
        ops.add(getString(R.string.uitext_favoritevideolistactivity_009) to { enterSelectionMode() })
        ops.add(UiText.of("删除视频") to { deleteVideo(videoIndex) })
        TerminalDialog.menu(
            this,
            video.title,
            ops.map { it.first },
            danger = setOf(ops.lastIndex)
        ) { which ->
            ops.getOrNull(which)?.second?.invoke()
        }.show()
    }

    /**
     * 把这条缓存里的音频导出到公共音乐目录（见 [CacheAudioExporter]）。
     *
     * 走 cacheTasks：导出要读磁盘、还要往 MediaStore 里写，跟本页的刷新/删除排同一队，
     * 免得导出到一半列表正在扫盘、或者同一条缓存正被删。结果回 UI 线程再提示。
     *
     * 原缓存不动：导出只是复制一份出去，删不删由用户自己在菜单里决定。
     */
    private fun exportAudio(videoIndex: Int, pageDirs: List<File>) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        val video = videoList[videoIndex]
        MsgUtil.showMsg(getString(R.string.cache_audio_export_started))
        cacheTasks.execute {
            val result = try {
                CacheAudioExporter.export(this, video.title, video.pageList, pageDirs)
            } catch (e: Exception) {
                Logu.e("音频导出失败", e.toString())
                null
            }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                when {
                    result == null || result.exported == 0 ->
                        MsgUtil.showMsg(getString(R.string.cache_audio_export_failed))
                    result.failed > 0 ->
                        MsgUtil.showMsg(
                            getString(
                                R.string.cache_audio_export_partial,
                                result.exported,
                                result.failed
                            )
                        )
                    else ->
                        MsgUtil.showMsg(
                            getString(
                                R.string.cache_audio_export_done,
                                result.exported,
                                CacheAudioExporter.DISPLAY_DIR
                            )
                        )
                }
            }
        }
    }

    // ===================== 迁移（别的分支 → 本应用） =====================
    //
    // 外部条目只读（见 LocalVideo.externalRoot）：想删、想换分辨率、想进文件夹，都得先「搬过来」。
    // 搬 = 把对方目录里那条视频目录整个挪到本机下载根（[CacheMigrator]），并把它在对方所属的
    // 文件夹在本机还原一份（[FolderManager.ensureFolderAndAdd]）。搬完源目录里就没有了，所以先确认。

    private fun confirmMigrate(videos: List<LocalVideo>) {
        val targets = videos.filter { !it.externalRoot.isNullOrEmpty() }
        if (targets.isEmpty()) return
        val message = if (targets.size == 1) {
            getString(R.string.msg_cache_migrate_confirm_one, targets[0].title ?: "")
        } else {
            getString(R.string.msg_cache_migrate_confirm_many, targets.size)
        }
        TerminalDialog.confirm(this, UiText.of("迁移到本应用"), message, UiText.of("迁移"), confirmIsDanger = false) {
            performMigrate(targets)
        }.show()
    }

    /**
     * 真的搬：整目录挪进本机 + 还原对方的文件夹分类。
     *
     * 失败只算「这条没搬成」，源目录原封不动；搬成了但源目录没删干净的单独提示一句，
     * 免得用户以为那个分支里已经没这份缓存了。
     */
    private fun performMigrate(videos: List<LocalVideo>) {
        if (videos.isEmpty()) return
        MsgUtil.showMsg(getString(R.string.msg_cache_migrating))
        cacheTasks.execute {
            val destRoot = FileUtil.getVideoDownloadPath()
            var moved = 0
            var failed = 0
            var leftover = 0
            var foldered = 0
            for (video in videos) {
                val rootPath = video.externalRoot
                if (rootPath.isNullOrEmpty()) continue
                val source = resolveVideoDir(File(rootPath), video)
                val result = CacheMigrator.moveDir(source, destRoot)
                val dest = result.dest
                if (dest == null) {
                    failed++
                    continue
                }
                moved++
                if (!result.sourceCleaned) leftover++
                // 落地目录名可能与标题不同（重名时加了后缀），文件夹记录要按实际目录名写，
                // VideoMetaManager.updateFolderName 也是按目录名找的
                val folderName = video.externalFolder ?: ""
                if (folderName.isNotEmpty() && FolderManager.ensureFolderAndAdd(dest.name, folderName)) {
                    foldered++
                }
            }
            if (moved > 0) CacheChangeSignal.markChanged()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                exitSelectionMode()
                markFolderPageDirty()
                refresh()
                when {
                    failed > 0 -> MsgUtil.showMsgLong(
                        getString(R.string.msg_cache_migrated_with_failed, moved, failed)
                    )
                    leftover > 0 -> MsgUtil.showMsgLong(
                        getString(R.string.msg_cache_migrated_leftover, moved, leftover)
                    )
                    foldered > 0 -> MsgUtil.showMsg(
                        getString(R.string.msg_cache_migrated_foldered, moved, foldered)
                    )
                    else -> MsgUtil.showMsg(getString(R.string.msg_cache_migrated, moved))
                }
            }
        }
    }

    // ===================== 文件夹操作 =====================

    /**
     * 打开文件夹：起一个独立的 [LocalFolderActivity]，不再在缓存页里就地换 scope。
     *
     * 以前是把当前 Activity 的适配器切到夹内，退出文件夹只能整表重建回顶层；右滑 / 返回时那一下
     * 重建（含封面重读）就是反馈里的「退出卡住」。独立页面有自己的返回栈，退出 = finish。
     * 需要带回什么：夹里删过 / 移走过视频，`folderLauncher` 收到 [RESULT_OK] 才重扫缓存页。
     */
    private fun openFolder(folderIndex: Int) {
        if (folderIndex < 0 || folderIndex >= folderList.size) return
        if (sortMode) exitSortMode()
        if (selectionMode) exitSelectionMode()
        val folder = folderList[folderIndex]
        val intent = Intent(this, LocalFolderActivity::class.java)
            .putExtra(LocalFolderActivity.EXTRA_FOLDER_NAME, folder.name)
        // 菜单页名靠这个 extra 决定（InstanceActivity.menuClick / MenuActivity）：不透传的话，
        // 从文件夹页长按顶栏打开的菜单不再标「缓存」，killAndJump 里 name != from 也会恒真。
        getIntent().getStringExtra("from")?.let { intent.putExtra("from", it) }
        folderLauncher.launch(intent)
    }

    private fun showNewFolderDialog() {
        TerminalDialog.input(
            context = this,
            title = UiText.of("新建文件夹"),
            hint = UiText.of("请输入文件夹名称"),
            // 沿用旧输入页写死的 30：本地文件夹名的上限在 FolderManager.isValidFolderName 里（30 字符 + 特殊字符），那边没有公开常量
            maxLength = 30,
            confirmText = getString(R.string.uitext_favoritevideolistactivity_016),
            onConfirm = { name ->
                if (!FolderManager.isValidFolderName(name)) {
                    MsgUtil.showMsg(UiText.of("名称无效（不能为空、超过30字符或包含特殊字符）"))
                } else {
                    cacheTasks.execute {
                        val created = FolderManager.createFolder(name)
                        if (created) CacheChangeSignal.markChanged()
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            MsgUtil.showMsg(UiText.of(if (created) "文件夹创建成功" else "文件夹名称已存在或创建失败"))
                            if (created) refresh()
                        }
                    }
                }
            }
        ).show()
    }

    private fun showRenameDialog(folderIndex: Int) {
        if (folderIndex < 0 || folderIndex >= folderList.size) return
        val folder = folderList[folderIndex]
        TerminalDialog.input(
            context = this,
            title = UiText.of("重命名文件夹"),
            initialText = folder.name,
            // 沿用旧输入页写死的 30：本地文件夹名的上限在 FolderManager.isValidFolderName 里（30 字符 + 特殊字符），那边没有公开常量
            maxLength = 30,
            confirmText = getString(R.string.uitext_favoritevideolistactivity_016),
            onConfirm = { newName ->
                if (!FolderManager.isValidFolderName(newName)) {
                    MsgUtil.showMsg(UiText.of("名称无效"))
                } else {
                    val oldName = folder.name
                    cacheTasks.execute {
                        val renamed = FolderManager.renameFolder(oldName, newName)
                        if (renamed) CacheChangeSignal.markChanged()
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            MsgUtil.showMsg(UiText.of(if (renamed) "重命名成功" else "重命名失败（名称可能已存在）"))
                            if (renamed) refresh()
                        }
                    }
                }
            }
        ).show()
    }

    private fun showDisbandConfirmDialog(folderIndex: Int) {
        if (folderIndex < 0 || folderIndex >= folderList.size) return
        TerminalDialog.confirm(
            this,
            UiText.of("拆散文件夹"),
            UiText.of("视频会移回未分类区域。"),
            UiText.of("拆散")
        ) {
            disbandFolder(folderIndex)
        }.show()
    }

    private fun disbandFolder(folderIndex: Int) {
        if (folderIndex < 0 || folderIndex >= folderList.size) return
        val name = folderList[folderIndex].name
        cacheTasks.execute {
            if (FolderManager.deleteFolder(name)) {
                CacheChangeSignal.markChanged()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    MsgUtil.showMsg(UiText.of("文件夹已拆散"))
                    refresh()
                }
            }
        }
    }

    // ===================== 视频操作 =====================

    private fun updateDanmaku(videoIndex: Int) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        val video = videoList[videoIndex]

        MsgUtil.showMsg(UiText.of("正在更新弹幕..."))
        cacheTasks.execute {
            // 读元数据也放在后台；缺少信息时沿用原来的专用提示，不走异常提示。
            val meta = readVideoMeta(video)
            if (meta.aid <= 0 || meta.cid <= 0) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) MsgUtil.showMsg(UiText.of("缺少视频信息，无法更新弹幕"))
                }
                return@execute
            }
            try {
                if (updateDanmakuFor(video)) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) MsgUtil.showMsg(UiText.of("弹幕更新成功"))
                    }
                } else {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) MsgUtil.showMsg(UiText.of("弹幕地址获取失败"))
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) MsgUtil.showMsg(UiText.fmt("弹幕更新失败: %1\$s", e.message))
                }
            }
        }
    }

    /**
     * 把一条缓存的弹幕拉到本地（合集连每个分 P 一起更新），成功返回 true。
     *
     * 单条菜单与批量更新共用：自身不切线程、不弹提示，异常原样抛给调用方决定怎么报。
     * 返回 false 只有一种情况——线上取不到弹幕地址（对应旧实现的「弹幕地址获取失败」）。
     */
    private fun updateDanmakuFor(video: LocalVideo): Boolean {
        val meta = readVideoMeta(video)
        if (meta.aid <= 0 || meta.cid <= 0) {
            throw IllegalStateException(UiText.of("缺少视频信息，无法更新弹幕"))
        }

        val playerData = PlayerData()
        playerData.aid = meta.aid
        playerData.cid = meta.cid
        playerData.qn = meta.qn
        PlayerApi.getVideo(playerData, true)

        val danmakuUrl = playerData.danmakuUrl
        if (danmakuUrl.isEmpty()) return false

        // 下载弹幕到本地（外部条目按它自己的根算：写进对方目录是不允许的，调用方已经拦下了）
        val videoDir = resolveVideoDir(rootOf(video), video)
        val danmakuFile = File(videoDir, DownloadPathSpec.FILE_DANMAKU)
        downloadDanmakuFile(danmakuUrl, danmakuFile)

        // 更新合集内的每个分页
        if (video.pageList != null && video.pageList!!.isNotEmpty()) {
            for (i in 0 until video.pageList!!.size) {
                val pageName = video.pageList!![i]
                // 混合来源的合集（反馈 #217）：外部分支里那几页写不得——那是在别人的数据上动手，
                // 只更新落在本机根下的页
                if (CachePageSources.rootOfPage(video, i).isNotEmpty()) continue
                val pageDir = File(videoDir, pageName)
                val pageDanmakuFile = File(pageDir, DownloadPathSpec.FILE_DANMAKU)

                val pagePlayerData = PlayerData()
                pagePlayerData.aid = meta.aid
                // 使用cid列表（如果有的话）
                pagePlayerData.cid = meta.cid
                pagePlayerData.qn = meta.qn
                PlayerApi.getVideo(pagePlayerData, true)

                if (pagePlayerData.danmakuUrl.isNotEmpty()) {
                    downloadDanmakuFile(pagePlayerData.danmakuUrl, pageDanmakuFile)
                }
            }
        }
        return true
    }

    private fun downloadDanmakuFile(url: String, file: File) {
        // 统一走 DanmakuFileFetcher：非 2xx 时 404/412 的错误页会被当成弹幕正文写进 danmaku.xml，
        // 用户看到的是「更新成功」但播放时依旧没有弹幕 —— 和下载服务里的审计 M11-f 是同一类坑，
        // 现在失败即抛 IOException、由上层提示「弹幕更新失败」（调研清单第 1 条收口 4 份副本）。
        DanmakuFileFetcher.fetchToFile(url, file)
    }

    private data class SegmentUpdateSummary(
        val hasValidTarget: Boolean,
        val anySucceeded: Boolean,
        val extCount: Int,
        val viewPointCount: Int,
    )

    private fun updateSegments(videoIndex: Int) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        val video = videoList[videoIndex]

        MsgUtil.showMsg(getString(R.string.msg_cache_segments_updating))
        cacheTasks.execute {
            val summary = try {
                updateSegmentsFor(video)
            } catch (_: Exception) {
                SegmentUpdateSummary(hasValidTarget = true, anySucceeded = false, extCount = 0, viewPointCount = 0)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    !summary.hasValidTarget ->
                        MsgUtil.showMsg(getString(R.string.msg_cache_segments_missing_meta))
                    !summary.anySucceeded ->
                        MsgUtil.showMsg(getString(R.string.msg_cache_segments_failed))
                    summary.extCount == 0 && summary.viewPointCount == 0 ->
                        MsgUtil.showMsg(getString(R.string.msg_cache_segments_updated_empty))
                    else ->
                        MsgUtil.showMsg(
                            getString(
                                R.string.msg_cache_segments_updated,
                                summary.extCount,
                                summary.viewPointCount
                            )
                        )
                }
            }
        }
    }

    /**
     * 拉取并落盘一条缓存的片段标记（可选功能给的标注 + B站官方分段 `view_points`）。
     *
     * 多 P / 番剧多集逐页读各自子目录的 `.video_meta.json`（每页有自己的 cid，番剧每集连 aid 也不同），
     * 并跳过外部分支的只读页，避免改动对方目录。
     */
    private fun updateSegmentsFor(video: LocalVideo): SegmentUpdateSummary {
        val videoDir = resolveVideoDir(rootOf(video), video)
        val pages = video.pageList
        if (pages.isNullOrEmpty()) {
            val meta = VideoMetaManager.readMeta(videoDir)
            if (meta.aid <= 0L || meta.cid <= 0L) {
                return SegmentUpdateSummary(hasValidTarget = false, anySucceeded = false, extCount = 0, viewPointCount = 0)
            }
            val isPgc = meta.downloadType == DownloadPathSpec.TYPE_VIDEO_PGC || meta.mediaId > 0L || meta.epid > 0L
            val result = CacheSegmentFetcher.fetchAndSave(videoDir, meta.aid, meta.cid, isPgc)
            return SegmentUpdateSummary(
                hasValidTarget = true,
                anySucceeded = result.anySucceeded,
                extCount = result.extCount,
                viewPointCount = result.viewPointCount,
            )
        }

        val entryMeta = readVideoMeta(video)
        var hasValidTarget = false
        var anySucceeded = false
        var totalExt = 0
        var totalViewPoints = 0
        for (i in 0 until pages.size) {
            if (CachePageSources.rootOfPage(video, i).isNotEmpty()) continue
            val pageDir = File(videoDir, pages[i])
            val pageMeta = VideoMetaManager.readMeta(pageDir)
            val pageAid = if (pageMeta.aid > 0L) pageMeta.aid else entryMeta.aid
            val pageCid = pageMeta.cid
            if (pageAid <= 0L || pageCid <= 0L) continue
            hasValidTarget = true
            val pageIsPgc = pageMeta.downloadType == DownloadPathSpec.TYPE_VIDEO_PGC ||
                pageMeta.mediaId > 0L ||
                pageMeta.epid > 0L ||
                entryMeta.downloadType == DownloadPathSpec.TYPE_VIDEO_PGC ||
                entryMeta.mediaId > 0L
            val result = CacheSegmentFetcher.fetchAndSave(pageDir, pageAid, pageCid, pageIsPgc)
            if (result.anySucceeded) {
                anySucceeded = true
                totalExt += result.extCount
                totalViewPoints += result.viewPointCount
            }
        }
        return SegmentUpdateSummary(
            hasValidTarget = hasValidTarget,
            anySucceeded = anySucceeded,
            extCount = totalExt,
            viewPointCount = totalViewPoints,
        )
    }

    /**
     * 切换视频清晰度，参照 QualityChooserActivity 的实现，直接启动该 Activity 完成清晰度选择与下载
     */
    private fun switchQuality(videoIndex: Int) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        val video = videoList[videoIndex]
        val meta = readVideoMeta(video)

        // 番剧 / 影视条目没有「可换清晰度的 aid+cid」：分集 meta 里那个 aid 是这一集的，
        // 拿它开投稿视频的清晰度页，切出来的流和这一集对不上。这类条目的分辨率要到
        // 番剧缓存页重新勾选下载（那边按季、按集走番剧自己的取流）。
        if (meta.downloadType == DownloadPathSpec.TYPE_VIDEO_PGC || meta.mediaId > 0L) {
            MsgUtil.showMsg(UiText.of("番剧下载请在番剧缓存页切换分辨率"))
            return
        }

        if (meta.aid <= 0) {
            MsgUtil.showMsg(UiText.of("缺少视频信息，无法切换分辨率"))
            return
        }

        val intent = Intent(this, QualityChooserActivity::class.java)
            .putExtra("aid", meta.aid)
        startActivity(intent)
    }

    /**
     * 跳转到视频详情页
     *
     * 番剧 / 影视（多集）优先跳番剧详情：条目 meta 里存着详情页真正认的 media_id，
     * 拿它开「番剧详情」才是一整部作品。老缓存没有 media_id（读侧只借到了分集的 aid）、
     * 普通投稿也没有 media_id，都走稿件详情那条老路。
     */
    private fun viewVideoDetail(videoIndex: Int) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        val video = videoList[videoIndex]
        val meta = readVideoMeta(video)

        if (meta.mediaId > 0L) {
            val intent = Intent(this, VideoInfoActivity::class.java)
                .putExtra("type", "media")
                .putExtra("aid", meta.mediaId)
                .putExtra("seekReply", -1L)
            // epid 让详情页直接定位到缓存的这一集（BangumiInfoFragment 认宿主 Intent 里的 epid）
            if (meta.epid > 0L) intent.putExtra("epid", meta.epid)
            startActivity(intent)
            return
        }

        if (meta.aid <= 0) {
            MsgUtil.showMsg(UiText.of("缺少视频信息，无法跳转详情页"))
            return
        }

        val intent = Intent(this, VideoInfoActivity::class.java)
            .putExtra("aid", meta.aid)
        startActivity(intent)
    }

    /**
     * 虚拟合集播放：把文件夹内的缓存视频组成**两层嵌套**的连播，与在线收藏夹的虚拟合集同构。
     *
     * ```
     * 根层   [视频A] [视频B(3个P)] [视频C]
     *                       └─ 选集卡片「进入分P（3）」→ [P1] [P2] [P3]，播完/返回回根层
     * ```
     *
     * 根层一项 = 夹里的一个缓存视频（[LocalPlaylistEntry]），多P 的那一项才能"进得去"。
     * 播放器按 [LocalPlaylistEntry.EXTRA_LOCAL_PLAYLIST] 里的文件组换页/换条。
     *
     * 26.11.13 之前根层每条只塞了一个文件（`pagenames.add(v.title)` + 取第一个 mp4），
     * `LocalVideo.pageList` 完全没用上，于是文件夹里的多P 缓存只能播 P1（用户报的问题）。
     *
     * @param folderName 文件夹名称
     * @param startVideoIdx 点击的视频在 videoList 中的索引（作为合集的起始播放位置）
     */
    private fun playVirtualCollection(folderName: String, startVideoIdx: Int) {
        // 根层条目表（顺序即合集顺序）与各条在 videoList（全量列表）里的下标
        val entries = ArrayList<LocalPlaylistEntry>()
        val collectionIndices = ArrayList<Int>()
        var folderCount = 0

        // 一次遍历同时决定"合集有哪些条"与"按钮下标换算表"：
        // 没有文件的条目整条不进合集，否则下标会指到别的视频上（反馈 #104）。
        for ((i, v) in videoList.withIndex()) {
            if (v.folderName != folderName) continue
            folderCount++

            // 归一逻辑（扁平文件表 → 每页一组）在模型里做成纯函数，单测盖得到
            val entry = LocalPlaylistEntry.build(
                v.title, v.pageList, v.videoFileList, v.danmakuFileList, v.cover
            ) ?: continue
            entries.add(entry)
            collectionIndices.add(i)
        }

        if (folderCount == 0) {
            fallbackToSingle(startVideoIdx, R.string.uitext_locallistactivity_004,
                "夹内没有任何条目 folder=" + folderName)
            return
        }
        if (entries.isEmpty()) {
            fallbackToSingle(startVideoIdx, R.string.uitext_locallistactivity_033,
                "夹内 " + folderCount + " 条但都构建不出可播条目 folder=" + folderName)
            return
        }

        // 起播位置：startVideoIdx 是 videoList 的全局索引，必须换算成合集下标。
        // 换算不出来就明说，不再静默从第一条开始（反馈 #104）
        val startPageIndex = VirtualCollectionStart.resolveLocal(startVideoIdx, collectionIndices)
        if (startPageIndex < 0) {
            fallbackToSingle(startVideoIdx, R.string.uitext_locallistactivity_034,
                "起始下标换算失败 start=" + startVideoIdx + " 可用下标表=" + collectionIndices)
            return
        }

        // 根层每一条都有至少一页（LocalPlaylistEntry.build 已过滤），起播取它的第一页
        val startMedia = entries[startPageIndex].mediaAt(0)
        if (startMedia == null) {
            fallbackToSingle(startVideoIdx, R.string.uitext_locallistactivity_033,
                "起始条目 mediaAt(0) 为空 合集下标=" + startPageIndex)
            return
        }

        startLocalCollection(folderName, entries, startPageIndex)
    }

    /** 把一条本地缓存虚拟合集项折成听歌曲目（优先取独立音轨 audio.m4a，保留本地多 P 子层）。 */
    private fun toLocalAudioTrack(entry: LocalPlaylistEntry, readOnly: Boolean): AudioTrack? {
        val first = entry.mediaAt(0) ?: return null
        val primaryPath = first.audioFile.ifEmpty { first.videoFile }
        val mediaDir = File(first.videoFile).parent ?: ""
        val subs = if (entry.pageCount() > 1) {
            (0 until entry.pageCount()).mapNotNull { idx ->
                val m = entry.mediaAt(idx) ?: return@mapNotNull null
                AudioTrack(
                    title = entry.pageNames.getOrElse(idx) { "P${idx + 1}" },
                    cover = entry.cover,
                    localAudioPath = m.audioFile.ifEmpty { m.videoFile },
                    localMediaDir = File(m.videoFile).parent ?: "",
                    localReadOnly = readOnly
                )
            }
        } else emptyList()
        return AudioTrack(
            title = entry.title,
            cover = entry.cover,
            localAudioPath = primaryPath,
            localMediaDir = mediaDir,
            localReadOnly = readOnly,
            subTracks = subs,
            enterableLabel = if (subs.size > 1) getString(R.string.audio_enter_pages, subs.size) else "",
            enterableKind = if (subs.size > 1) AudioTrack.ENTERABLE_LOCAL_PAGES else AudioTrack.ENTERABLE_NONE
        )
    }

    /** 文件夹整夹/纯音频进入独立手表听歌模式（离线零流量 + 按文件夹独立断点 + 两层多 P 树）。 */
    private fun listenFolderInAudioPlayer(folderName: String, audioOnlyFilter: Boolean, shuffle: Boolean) {
        val tracks = ArrayList<AudioTrack>()
        for (v in videoList) {
            if (v.folderName != folderName) continue
            if (audioOnlyFilter && !LocalAudioOnlyPolicy.isAudioOnly(v)) continue
            val entry = LocalPlaylistEntry.build(
                v.title, v.pageList, v.videoFileList, v.danmakuFileList, v.cover
            ) ?: continue
            val track = toLocalAudioTrack(entry, !v.externalRoot.isNullOrEmpty()) ?: continue
            tracks.add(track)
        }
        if (tracks.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.uitext_locallistactivity_033))
            return
        }
        val source = AudioPlaylistSource.localFolder(folderName, audioOnlyFilter)
        AudioPlayerService.startQueue(
            context = this,
            tracks = tracks,
            startIndex = 0,
            source = source,
            tryResume = !shuffle,
            initialMode = if (shuffle) PlayQueueMode.SHUFFLE else null,
            openPlayerUi = true
        )
    }

    /** 单条本地缓存视频/纯音频进入手表听歌模式（多 P 自动带子层）。 */
    private fun listenSingleLocalVideo(video: LocalVideo) {
        val entry = LocalPlaylistEntry.build(
            video.title, video.pageList, video.videoFileList, video.danmakuFileList, video.cover
        )
        val track = entry?.let { toLocalAudioTrack(it, !video.externalRoot.isNullOrEmpty()) }
        if (track == null) {
            MsgUtil.showMsg(getString(R.string.uitext_locallistactivity_033))
            return
        }
        val list = if (track.subTracks.size > 1) track.subTracks else listOf(track)
        val source = AudioPlaylistSource.localFolder(video.title, LocalAudioOnlyPolicy.isAudioOnly(video))
        AudioPlayerService.startQueue(
            context = this,
            tracks = list,
            startIndex = 0,
            source = source,
            tryResume = true,
            openPlayerUi = true
        )
    }

    /**
     * 纯音频缓存连播：只把这一夹里「只有音轨」的条目串成一条队列。
     *
     * 缓存里的音乐以前只能一条条点、播完就停；给一条队列才谈得上听歌（反馈 #220 / #324）。
     * 判据见 [LocalAudioOnlyPolicy]：夹里混着视频时不会把视频也拉进来，只挑纯音频那几条。
     *
     * @param shuffle 为 true 时先打乱再起播（每点一次重新洗牌）
     */
    private fun playAudioOnlyCollection(folderName: String, shuffle: Boolean) {
        val picked = ArrayList<LocalPlaylistEntry>()
        for (v in videoList) {
            if (v.folderName != folderName) continue
            if (!LocalAudioOnlyPolicy.isAudioOnly(v)) continue
            val entry = LocalPlaylistEntry.build(
                v.title, v.pageList, v.videoFileList, v.danmakuFileList, v.cover
            ) ?: continue
            picked.add(entry)
        }
        if (picked.isEmpty()) {
            Logu.w("cache-page", "仅音频连播没有可用条目 folder=" + folderName)
            MsgUtil.showMsg(getString(R.string.uitext_locallistactivity_033))
            return
        }
        if (shuffle) picked.shuffle()
        Logu.i(
            "cache-page",
            "仅音频" + (if (shuffle) "随机" else "连播") + " folder=" + folderName + " 首数=" + picked.size
        )
        startLocalCollection(folderName, picked, 0)
    }

    /**
     * 本地合集起播：缓存页所有「一夹连播」入口都从这里走。
     *
     * 收在一处是因为多 P 连播与纯音频连播要的 extras 完全一样（local_playlist /
     * local_playlist_title / audio_track_url / audio_only），漏一个就是「点了没反应」
     * 或「仅音频按视频模式起播」这类反馈（#307 / #325）。
     */
    private fun startLocalCollection(
        folderName: String,
        entries: ArrayList<LocalPlaylistEntry>,
        startIndex: Int
    ) {
        if (entries.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.uitext_locallistactivity_033))
            return
        }
        val startPageIndex = startIndex.coerceIn(0, entries.size - 1)
        // 根层每一条都有至少一页（LocalPlaylistEntry.build 已过滤），起播取它的第一页
        val startMedia = entries[startPageIndex].mediaAt(0)
        if (startMedia == null) {
            MsgUtil.showMsg(getString(R.string.uitext_locallistactivity_033))
            return
        }
        // 构建 PlayerData。根层的 pagenames 是各条标题（= 选集卡片与自动连播用的「集」），
        // 换条时读哪个文件由 local_playlist 里那条自己的 mediaAt 决定。
        val playerData = PlayerData(PlayerData.TYPE_LOCAL)
        playerData.title = getString(R.string.uitext_locallistactivity_035, folderName)
        // 起播地址必须跟 currentPageIndex 走同一个下标（反馈 #51）：原先固定取 [0]，
        // 点第 2 条时选集高亮在第 2 条、实际播的却是第 1 条
        playerData.videoUrl = startMedia.videoFile
        playerData.danmakuUrl = startMedia.danmakuFile
        playerData.pagenames = entries.mapTo(ArrayList()) { it.title }
        // cids 只给连播队列占位：本地条目没有 cid，填 0 即可（队列项里 aid 才是身份）。
        // 留空的话 playlistQueueItems 直接返回空表，缓存文件夹里就没有队列，
        // 「随机 / 倒序 / 单曲循环」也就永远用不上（反馈 #220 要的正是这几种）
        playerData.cids = ArrayList(entries.map { 0L })
        playerData.currentPageIndex = startPageIndex

        try {
            val player = PlayerApi.jumpToPlayer(playerData)
            // 根层条目表：播放器靠它判断「这条有几个P / 能否进入分P 层」并换到正确的文件
            player.putExtra(LocalPlaylistEntry.EXTRA_LOCAL_PLAYLIST, entries)
            // 合集标题另传一份纯文件夹名：playerData.title 带「合集」后缀，只适合播放页标题
            player.putExtra(LocalPlaylistEntry.EXTRA_LOCAL_PLAYLIST_TITLE, folderName)
            // DASH 未合并的缓存：主文件只有视频轨，起播这一页的声音在这条外部音轨里
            if (startMedia.audioFile.isNotEmpty()) {
                player.putExtra("audio_track_url", startMedia.audioFile)
            }
            // 纯音频缓存（下载时只留了音轨）必须显式告诉播放器：不然按视频模式起播，
            // 用户看到的是一块没有画面的黑屏（控制台反馈 #325）
            if (LocalAudioOnlyPolicy.isAudioOnlyFile(startMedia.videoFile)) {
                player.putExtra("audio_only", true)
            }
            startActivity(player)
            Logu.i(
                "cache-page",
                "本地合集起播 folder=" + folderName + " 条数=" + entries.size +
                        " 起播下标=" + startPageIndex + " 文件=" + startMedia.videoFile
            )
            MsgUtil.showMsg(
                getString(R.string.uitext_locallistactivity_032, folderName, entries.size)
            )
        } catch (e: Exception) {
            MsgUtil.err(e)
        }
    }

    /**
     * 合集起播失败时的降级：改播点中的那一条，并留下可诊断的日志（反馈 #307）。
     *
     * 以前三种失败都只弹一句提示就停在原地，用户看到的就是「点了没反应 / 被弹回」；
     * 而合集是「夹内连播」的附加能力，构不出来不该连单条都播不了。
     * 只有点中那条自己也不可用（下标越界）时，才沿用原来的提示放弃。
     */
    private fun fallbackToSingle(startVideoIdx: Int, reasonRes: Int, detail: String) {
        Logu.w("cache-page", "虚拟合集起播失败，降级单条：" + detail + " start=" + startVideoIdx)
        val target = adapter
        if (target == null || startVideoIdx < 0 || startVideoIdx >= videoList.size) {
            MsgUtil.showMsg(getString(reasonRes))
            return
        }
        MsgUtil.showMsg(getString(R.string.uitext_locallistactivity_047))
        target.playSingleAt(startVideoIdx)
    }

    private fun deleteVideo(videoIndex: Int) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        val video = videoList[videoIndex]

        TerminalDialog.confirm(
            this,
            UiText.of("删除视频"),
            UiText.of("此操作不可恢复。"),
            UiText.of("删除")
        ) {
            performDelete(video)
        }.show()
    }

    /**
     * 真正把缓存从磁盘上删掉，并把结果**如实**反馈给用户（反馈 #58）。
     *
     * 旧实现的两处硬伤：
     * 1. 路径靠 `File(根目录, 标题)` 硬拼——只要目录名和标题不一致（下载侧清洗过标题、多 P 合集
     *    的子目录、根目录被用户改过），删的就是一个不存在的路径，`deleteFolder` 第一行
     *    `if (!folder.exists()) return;` 直接返回，什么也没发生；
     * 2. `deleteFolder` 是 void、所有 `delete()` 的返回值都被丢弃，于是无论删没删掉都提示
     *    「删除成功」，列表刷新后视频原样还在——这就是用户看到的「视频没消失，文件也没删」。
     *
     * 现在：候选目录来自 [CachePathResolver]（优先用模型里 `videoFileList` 的真实文件路径反推），
     * 逐个删；只要还有候选目录残留就明确提示失败（含目录名），成功才提示成功；两种情况都强制重扫。
     */
    private fun performDelete(video: LocalVideo) {
        if (!video.externalRoot.isNullOrEmpty()) {
            MsgUtil.showMsgLong(getString(R.string.msg_cache_external_readonly))
            return
        }
        cacheTasks.execute {
            val failed = deleteVideoFiles(video)

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (failed == null) {
                    MsgUtil.showMsg(UiText.of("删除成功"))
                } else {
                    // 手表屏幕窄，只报目录名不报完整路径；原因给最常见的两种（Android 11+ 公共目录
                    // 文件不属于本应用 / SD 卡只读 / 文件被占用），让用户自己去文件管理器动手
                    MsgUtil.showMsgLong(getString(R.string.msg_cache_delete_failed, failed.name))
                }
                // 不管成败都重扫：成功要让条目立刻消失，失败要让用户看到它确实还在（而不是骗他删掉了）
                markFolderPageDirty()
                refresh()
            }
        }
    }

    /**
     * 真的把一条缓存从磁盘上删掉，返回第一个没删掉的候选目录（全删掉返回 null）。
     *
     * 单条删除与批量删除共用：自身不切线程、不弹提示。路径一律按「这条条目被扫出来时用的根」算，
     * 只删真实存在的**目录**；只有真的删掉了才摘文件夹记录（失败时视频还在磁盘上，
     * 顺手把它移出文件夹等于又加一次意外）。
     */
    private fun deleteVideoFiles(video: LocalVideo): File? {
        // 外部目录只读：删掉的是别的分支的缓存，对方未必知道，一律不动
        if (!video.externalRoot.isNullOrEmpty()) return File(video.externalRoot)

        // 一条合集可能拆在几个根上（反馈 #217：本机几集 + 旧缓存根的几集），所以按页根分组算。
        // 但只删本机根那一组：外部那几页属于别的分支的目录，与「外部条目只读」同一条红线
        // （见 [LocalVideo.externalRoot]），不动它们；删完刷新时它们会以外部条目的形式重新出现。
        val localRootPath = rootOf(video).path
        val targets = CachePageSources.deleteTargets(video, localRootPath)
        var firstFailed: File? = null
        var partial = false
        for (target in targets) {
            if (target.rootPath != localRootPath) continue
            // 删除计划与详情页共用一份（反馈 #162）：候选目录怎么定位、真实结果怎么分级都收在
            // CacheDeletePlan 里，这里只做「摘文件夹记录 + 返回第一个失败目录」这两件本页的事
            val result = CacheDeletePlan.execute(target.rootPath, video.title, target.mediaFilePath)
            if (result.outcome == CacheDeletePlan.Outcome.PARTIAL_FAILED) {
                partial = true
                if (firstFailed == null) firstFailed = result.firstFailedDir
            }
        }

        // 用 removeVideoFromAllFolders 而不是 removeVideoFromFolder——文件夹里存的标题可能是
        // 早期版本写入的原始标题，与磁盘目录名（清洗过）只差几个全角符号，按原文匹配会漏。
        // 判据与原来一致：没有「删不掉的候选目录」就算这条删掉了（含一个候选都没找到的情况，
        // 那条本来就已经不在磁盘上，正好顺手摘掉记录）。
        if (!partial) {
            FolderManager.removeVideoFromAllFolders(video.title)
        }
        if (firstFailed == null || partial) CacheChangeSignal.markChanged()
        return firstFailed
    }

    private fun showMoveToFolderDialog(videoIndex: Int) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        val title = videoList[videoIndex].title

        // 文件夹记录包含读盘与统计，先排队取完再回 UI 弹菜单。
        cacheTasks.execute {
            val folders = FolderManager.getAllFolders()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (folders.isEmpty()) {
                    MsgUtil.showMsg(UiText.of("请先创建文件夹"))
                    return@runOnUiThread
                }
                val folderNames = folders.map {
                    UiText.fmt("%1\$s (%2\$d个视频)", it.name, it.getVideoCount())
                }
                // menu 没有选中态，当前所在位置写进标题：这两个入口只在顶层触发，
                // 顶层只列未分类条目（见 CacheListAdapter 的 scopeIndices），所以「未分类视频」是实情。
                TerminalDialog.menu(
                    this,
                    getString(R.string.text_cache_move_to_folder_title, UiText.of("未分类视频")),
                    folderNames
                ) { which ->
                    val target = folders.getOrNull(which) ?: return@menu
                    cacheTasks.execute {
                        if (FolderManager.addVideoToFolder(title, target.name)) {
                            CacheChangeSignal.markChanged()
                            runOnUiThread {
                                if (isFinishing || isDestroyed) return@runOnUiThread
                                MsgUtil.showMsg(UiText.fmt("已移动到「%1\$s」", target.name))
                                markFolderPageDirty()
                                refresh()
                            }
                        }
                    }
                }.show()
            }
        }
    }

    private fun removeVideoFromFolder(videoIndex: Int) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        val title = videoList[videoIndex].title

        cacheTasks.execute {
            if (FolderManager.removeVideoFromFolder(title)) {
                CacheChangeSignal.markChanged()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    MsgUtil.showMsg(UiText.of("已移出文件夹"))
                    markFolderPageDirty()
                    refresh()
                }
            }
        }
    }

    // ===================== 多选（26.11.02） =====================
    //
    // 用户诉求：缓存页（含文件夹页）最底部放按钮，支持缓存页菜单里的所有批量功能。
    // 拍板结果：底部条非多选态只有一个「多选」，多选态是「已选 N 项 / 操作 / 退出」；
    // 批量操作只做 删除视频 / 更新弹幕 / 移动到文件夹（文件夹内是移出）/ 拆散文件夹；
    // 文件夹与视频可以分别勾选，但一次只做同类操作（混选直接提示先统一类型）。

    private fun setupSelectionBar() {
        multiSelectBar = findViewById(R.id.multiSelectBar)
        textSelectedCount = findViewById(R.id.textSelectedCount)
        btnMultiSelect = findViewById(R.id.btnMultiSelect)
        btnMultiSelectAll = findViewById(R.id.btnMultiSelectAll)
        btnMultiOperate = findViewById(R.id.btnMultiOperate)
        btnMultiExit = findViewById(R.id.btnMultiExit)
        btnSort = findViewById(R.id.btnSort)
        btnDrag = findViewById(R.id.btnDrag)
        btnSearch = findViewById(R.id.btnSearch)
        btnSearchClear = findViewById(R.id.btnSearchClear)
        btnListenAll = findViewById(R.id.btnListenAll)
        btnDeviceVideo = findViewById(R.id.btnDeviceVideo)

        btnMultiSelect.setOnClickListener { enterSelectionMode() }
        btnMultiSelectAll.setOnClickListener { toggleSelectAllVisible() }
        btnMultiExit.setOnClickListener { exitSelectionMode() }
        btnMultiOperate.setOnClickListener { showBatchMenu() }
        // 26.12.03（反馈 #385）：「排序」弹字段菜单，「拖动」才进长按拖动模式（原来一个按钮兼两件事）
        btnSort.setOnClickListener { showSortMenu() }
        btnDrag.setOnClickListener { if (sortMode) exitSortMode() else enterSortMode() }
        btnSearch.setOnClickListener { showSearchDialog() }
        btnSearchClear.setOnClickListener { clearSearch() }
        btnListenAll.setOnClickListener { listenCurrentPageAll() }
        // 反馈 #485：从浏览器或别的应用下载的视频不在缓存目录里，这条路是它们唯一的入口
        btnDeviceVideo.setOnClickListener {
            startActivity(Intent(this, DeviceVideoListActivity::class.java))
        }
        // 圆屏下这条通栏要收进圆内、按钮要收敛，方屏也按实际宽度折叠。优先级按状态排：
        // 多选态只有「全选 / 操作 / 退出」三颗可见，它们排最前就正好全留（「退出」再靠前一位——
        // 万一真放不下，进 ⋯ 的应该是「全选」而不是它）；平态是「多选 / 排序 / 拖动 / 搜索 /
        // 听全部 / 本机」，前两颗是主操作，其余按常用度排进 ⋯。
        selectionBarOverflow = RoundBottomBar.Overflow.install(
            this,
            multiSelectBar,
            intArrayOf(
                R.id.btnMultiExit,
                R.id.btnMultiOperate,
                R.id.btnMultiSelectAll,
                R.id.btnMultiSelect,
                R.id.btnSort,
                R.id.btnDrag,
                R.id.btnSearch,
                R.id.btnSearchClear,
                R.id.btnListenAll,
                R.id.btnDeviceVideo
            ),
            maxPrimary = if (RoundBottomBar.isRound()) 3 else Int.MAX_VALUE,
            includeSquare = true
        )
    }

    /**
     * 按当前数据、多选态、排序模式、搜索状态刷新底部条。
     *
     * - 多选态但已经没得勾了（比如在文件夹里删完最后一条）：先退出多选。
     * - 拖动模式：左边提示「长按条目拖动排序」，右边「拖动」变「完成」，其余按钮全藏，避免误触。
     * - 没有任何可选项、也没在搜索：只剩「本机」——缓存空着的时候，用户来这一页多半就是想看
     *   本机视频（反馈 #485），整条藏掉等于把唯一出口堵了；只是别留「多选」那种点了没反应的死按钮。
     * - 搜索中即使 0 条也要显示：列表里只剩「没有匹配的缓存」，底部「清除」是唯一出口。
     * - 非多选：多选 / 排序 / 拖动 / 搜索 / 清除（只有搜索中才亮）同排；多选态把它们全藏起来，避免误触。
     */
    private fun updateSelectionBar() {
        applySelectionBarVisibility()
        // 圆屏下条上排不下 6~7 颗按钮（180dp 表盘只有约 134dp 宽）：按优先级留几颗、其余压进 ⋯。
        // 方屏和圆屏都要在按钮显隐变化后重新计算宽度
        selectionBarOverflow?.refresh()
    }

    /** [updateSelectionBar] 的本体：只按数据决定每颗按钮的可见性，不管圆屏怎么收敛。 */
    private fun applySelectionBarVisibility() {
        val canSelect = hasSelectableItems()
        if (selectionMode && !canSelect) {
            exitSelectionMode()
            return
        }
        if (sortMode && !canSelect) {
            // 拖动模式下没有可拖的东西了（缓存被清空 / 在空文件夹里）：直接退出，别留一个点不动的「完成」
            exitSortMode()
            return
        }
        // 从「整条藏起来」变回可见时先把高度还原：收回时被压成 0 的高度会留在 LayoutParams 上，
        // 不还原就是一条 0 高度、点不到的隐形条
        val wasHidden = multiSelectBar.visibility != View.VISIBLE
        multiSelectBar.visibility = View.VISIBLE
        // 多选 / 排序 / 搜索中用户正在用这条，收起来就点不到了（与顶部条「别把正在用的操作条放进来」
        // 同一考虑）；搜索中尤其如此——列表可能一条都没有，底部「清除」是唯一出口
        if (wasHidden || selectionMode || sortMode || searchKeyword.isNotEmpty()) expandSelectionBarNow()
        if (sortMode) {
            // 拖动模式只需要「提示 + 完成」两个东西：左边复用计数 TextView 显示提示，
            // 右边把「拖动」换成「完成」（26.12.03 起「排序」腾给了字段菜单）
            textSelectedCount.visibility = View.VISIBLE
            textSelectedCount.text = getString(R.string.text_cache_sort_hint)
            btnMultiSelect.visibility = View.GONE
            btnMultiSelectAll.visibility = View.GONE
            btnMultiOperate.visibility = View.GONE
            btnMultiExit.visibility = View.GONE
            btnSort.visibility = View.GONE
            btnDrag.visibility = View.VISIBLE
            btnDrag.text = getString(R.string.btn_cache_sort_done)
            btnSearch.visibility = View.GONE
            btnSearchClear.visibility = View.GONE
            btnListenAll.visibility = View.GONE
            btnDeviceVideo.visibility = View.GONE
            return
        }
        if (!selectionMode) {
            // 退出拖动模式后把「拖动」的文字恢复（进拖动模式时被改成了「完成」）
            btnDrag.text = getString(R.string.btn_cache_drag)
            textSelectedCount.visibility = View.GONE
            btnMultiOperate.visibility = View.GONE
            btnMultiExit.visibility = View.GONE
            btnMultiSelect.visibility = if (canSelect) View.VISIBLE else View.GONE
            btnMultiSelectAll.visibility = View.GONE
            btnSort.visibility = if (canSelect) View.VISIBLE else View.GONE
            btnDrag.visibility = if (canSelect) View.VISIBLE else View.GONE
            btnSearch.visibility = if (canSelect) View.VISIBLE else View.GONE
            btnSearchClear.visibility = if (searchKeyword.isNotEmpty()) View.VISIBLE else View.GONE
            // 无论在缓存文件夹内（LocalFolderActivity）还是缓存顶层页，只要有可听条目就显式亮出「听全部」
            btnListenAll.visibility = if (videoList.isNotEmpty()) View.VISIBLE else View.GONE
            // 「本机」与缓存内容无关：一条缓存都没有时它才是唯一有用的入口（反馈 #485）
            btnDeviceVideo.visibility = if (isFolderPage) View.GONE else View.VISIBLE
            return
        }

        val count = selectedVideoTitles.size + selectedFolderNames.size
        textSelectedCount.visibility = View.VISIBLE
        textSelectedCount.text = UiText.fmt("已选 %1\$d 项", count)
        btnMultiSelect.visibility = View.GONE
        // 全选 / 全不选（反馈 #94）：只作用于「当前看得见」的条目——搜索过滤后就是过滤结果那几条
        btnMultiSelectAll.visibility = View.VISIBLE
        btnMultiSelectAll.text = if (isAllVisibleSelected()) {
            getString(R.string.btn_unselect_all)
        } else {
            getString(R.string.btn_select_all)
        }
        btnMultiOperate.visibility = View.VISIBLE
        btnMultiExit.visibility = View.VISIBLE
        btnSort.visibility = View.GONE
        btnDrag.visibility = View.GONE
        btnSearch.visibility = View.GONE
        btnSearchClear.visibility = View.GONE
        btnListenAll.visibility = View.GONE
        btnDeviceVideo.visibility = View.GONE
        // 一条都没勾时「操作」压暗，点了也只会提示「先选几条吧~」（收藏夹多选的同款处理）
        btnMultiOperate.alpha = if (count == 0) 0.5f else 1f
    }

    // ---------- 底部条随列表收回（26.11.14 反馈） ----------

    /** 底部条的自然高度。条是 wrap_content，压成 0 之后就量不出来了，所以要记第一次量到的值。 */
    private var selectionBarHeight = 0

    /** 底部条当前是否处于收回状态。 */
    private var selectionBarCollapsed = false

    /** 正在跑的收放动画；新手势到来时先取消，免得两条动画抢同一个 height。 */
    private var selectionBarAnimator: ValueAnimator? = null

    /** 同向累计的滚动量，交给 [ScrollRetractDecider] 判断，避免手一抖条就来回闪。 */
    private var selectionBarAccum = 0

    /**
     * 列表滚动时把底部条收走，滚回顶部再展开。
     *
     * 「多选 / 排序 / 搜索」这一排和列表不是一个整体（布局里它是 [R.id.swipeRefreshLayout] 的兄弟
     * 节点，见 activity_simple_main_refresh.xml 的注释），不手动收就会一直钉在屏幕底部吃掉一行高度
     * ——正是反馈里的「这一常驻栏太占底下的空间」（26.11.14）。判据复用顶部工具条那套
     * [ScrollRetractDecider]：累计到阈值才动、**只有滚不动了（回到顶部）才展开**，否则条的高度一变
     * 就把列表内容顶走、和手指打架（26.10.05 的现场）。动画本身在单测里跑不了（View 全是 Android
     * 桩），所以判断留在纯函数里、这里只负责照着做。
     *
     * 多选 / 排序 / 搜索中**不参与**收回：用户正在用这条（与顶部条「别把正在用的操作条放进来」
     * 同一考虑）。搜索中更得留着——列表可能一条都没有，「清除」是退出去的唯一出口。
     */
    private fun handleSelectionBarScroll(dy: Int) {
        if (!::multiSelectBar.isInitialized) return
        if (multiSelectBar.visibility != View.VISIBLE || selectionMode || sortMode) return
        if (searchKeyword.isNotEmpty()) return
        selectionBarAccum += dy
        when (ScrollRetractDecider.action(
            accumulated = selectionBarAccum,
            collapsed = selectionBarCollapsed,
            canScrollUp = recyclerView.canScrollVertically(-1)
        )) {
            ScrollRetractDecider.COLLAPSE -> {
                selectionBarAccum = 0
                animateSelectionBar(collapse = true)
            }

            ScrollRetractDecider.EXPAND -> {
                selectionBarAccum = 0
                animateSelectionBar(collapse = false)
            }
        }
    }

    /** 收回（高度压到 0 并淡出）或展开。单条，不用像顶部工具条那样多条同步。 */
    private fun animateSelectionBar(collapse: Boolean) {
        if (collapse == selectionBarCollapsed) return
        val natural = naturalSelectionBarHeight()
        if (natural <= 0) return

        // 先摘掉引用再 cancel：cancel() 会**同步**回调旧动画的 onAnimationEnd，
        // 那时它若还指着旧动画，收尾就会把刚定下的新状态改回去
        stopSelectionBarAnimator()

        selectionBarCollapsed = collapse
        val animator = ValueAnimator.ofFloat(if (collapse) 0f else 1f, if (collapse) 1f else 0f)
        animator.duration = BAR_ANIM_MS
        animator.addUpdateListener { animation ->
            val fraction = animation.animatedValue as Float
            setSelectionBarHeight((natural * (1f - fraction)).toInt())
            multiSelectBar.alpha = 1f - fraction
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                // 被新手势取消掉的旧动画不要收尾，否则会把新状态改成旧的
                if (selectionBarAnimator !== animation) return
                selectionBarAnimator = null
                if (collapse) {
                    // 收完只留 0 高度，不设 GONE：可见性归 updateSelectionBar 管，
                    // 这里替它做主（GONE）会和「本该显示」的状态打架
                    setSelectionBarHeight(0)
                    multiSelectBar.alpha = 0f
                } else {
                    expandSelectionBarNow()
                }
            }
        })
        selectionBarAnimator = animator
        animator.start()
    }

    /**
     * 立刻还原成自然高度（不带动画，幂等）。
     *
     * 用在「用户要操作这条」和「条刚从隐藏变回可见」两种场合：收回的高度留在 LayoutParams 上，
     * 不还原就是一条 0 高度、点不到的隐形条。
     */
    private fun expandSelectionBarNow() {
        stopSelectionBarAnimator()
        selectionBarCollapsed = false
        selectionBarAccum = 0
        multiSelectBar.alpha = 1f
        resetSelectionBarHeight()
    }

    private fun stopSelectionBarAnimator() {
        val running = selectionBarAnimator
        selectionBarAnimator = null
        running?.cancel()
    }

    /** 把条的高度改成指定值（保留其它 LayoutParams）。 */
    private fun setSelectionBarHeight(height: Int) {
        val lp = multiSelectBar.layoutParams ?: return
        lp.height = height
        multiSelectBar.layoutParams = lp
    }

    /** 还原成 `wrap_content`。 */
    private fun resetSelectionBarHeight() {
        val lp = multiSelectBar.layoutParams ?: return
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
        multiSelectBar.layoutParams = lp
    }

    /** 条的自然高度：只在它正常显示时量得到，所以第一次量到就缓存。 */
    private fun naturalSelectionBarHeight(): Int {
        if (selectionBarHeight > 0) return selectionBarHeight
        val measured = if (multiSelectBar.height > 0) multiSelectBar.height else multiSelectBar.measuredHeight
        if (measured > 0) selectionBarHeight = measured
        return measured
    }

    private fun hasSelectableItems(): Boolean {
        val inFolder = adapter?.currentFolderName ?: ""
        return if (inFolder.isEmpty()) {
            folderList.isNotEmpty() || videoList.any { it.folderName.isNullOrEmpty() }
        } else {
            videoList.any { it.folderName == inFolder }
        }
    }

    // ---------- 全选 / 全不选（26.11.11，反馈 #94） ----------

    /**
     * 当前列表里「看得见、能勾」的条目：顶层是未分类视频（一条都没有时退化成全部文件夹），
     * 文件夹内是夹内视频；搜索中只算匹配关键词的那几条（与适配器 `LocalListSort.matches` 同一口径）。
     *
     * 顶层为什么不同时勾文件夹和视频：批量操作一次只做同类（[showBatchMenu] 遇到混选直接
     * 提示「先取消一种」），一次勾满两类会让用户点「操作」先吃一句拒绝。所以视频优先，
     * 一条未分类视频都没有时才勾文件夹。
     */
    private fun visibleSelectableItems(): Pair<Set<String>, Set<String>> {
        val inFolder = adapter?.currentFolderName ?: ""
        val folders = LinkedHashSet<String>()
        val videos = LinkedHashSet<String>()
        if (inFolder.isEmpty()) {
            for (video in videoList) {
                if (!video.folderName.isNullOrEmpty()) continue
                if (LocalListSort.matches(video.title, searchKeyword)) videos.add(video.title)
            }
            if (videos.isEmpty()) {
                for (folder in folderList) {
                    if (LocalListSort.matches(folder.name, searchKeyword)) folders.add(folder.name)
                }
            }
        } else {
            for (video in videoList) {
                if (video.folderName != inFolder) continue
                if (LocalListSort.matches(video.title, searchKeyword)) videos.add(video.title)
            }
        }
        return folders to videos
    }

    private fun isAllVisibleSelected(): Boolean {
        val (folders, videos) = visibleSelectableItems()
        if (folders.isEmpty() && videos.isEmpty()) return false
        return selectedFolderNames.containsAll(folders) && selectedVideoTitles.containsAll(videos)
    }

    /** 全选 / 全不选：已经全勾中时清空勾选，否则把看得见的条目一次勾上。 */
    private fun toggleSelectAllVisible() {
        if (!selectionMode) return
        val (folders, videos) = visibleSelectableItems()
        if (folders.isEmpty() && videos.isEmpty()) return
        if (selectedFolderNames.containsAll(folders) && selectedVideoTitles.containsAll(videos)) {
            selectedFolderNames.clear()
            selectedVideoTitles.clear()
        } else {
            selectedFolderNames.addAll(folders)
            selectedVideoTitles.addAll(videos)
        }
        adapter?.notifyDataSetChanged()
        updateSelectionBar()
    }

    private fun enterSelectionMode() {
        if (selectionMode) return
        if (sortMode) exitSortMode()
        selectionMode = true
        selectedVideoTitles.clear()
        selectedFolderNames.clear()
        adapter?.let { ad ->
            ad.selectionMode = true
            // 直接把 Activity 的集合交给适配器，勾选时两边看到的是同一份数据，不用来回同步
            ad.selectedVideoTitles = selectedVideoTitles
            ad.selectedFolderNames = selectedFolderNames
            ad.notifyDataSetChanged()
        }
        updateSelectionBar()
        MsgUtil.showMsg(UiText.of("点条目勾选，再点「操作」"))
    }

    private fun exitSelectionMode() {
        if (!selectionMode) return
        selectionMode = false
        // 拖动到一半退出多选：手势与自动滚动一起收掉
        dragSelect?.cancel()
        selectedVideoTitles.clear()
        selectedFolderNames.clear()
        adapter?.let { ad ->
            ad.selectionMode = false
            ad.notifyDataSetChanged()
        }
        updateSelectionBar()
    }

    private fun toggleVideoSelection(videoIndex: Int) {
        if (!selectionMode) return
        val video = videoList.getOrNull(videoIndex) ?: return
        if (!selectedVideoTitles.remove(video.title)) selectedVideoTitles.add(video.title)
        adapter?.notifyVideoSelectionChanged(videoIndex)
        updateSelectionBar()
    }

    private fun toggleFolderSelection(folderIndex: Int) {
        if (!selectionMode) return
        val folder = folderList.getOrNull(folderIndex) ?: return
        if (!selectedFolderNames.remove(folder.name)) selectedFolderNames.add(folder.name)
        adapter?.notifyFolderSelectionChanged(folderIndex)
        updateSelectionBar()
    }

    /** 重扫后把已经不在列表里的勾选项摘掉（删掉 / 移走 / 改名之后集合不能留着旧名字）。 */
    private fun pruneSelection() {
        if (!selectionMode) return
        selectedVideoTitles.retainAll(videoList.map { it.title }.toSet())
        selectedFolderNames.retainAll(folderList.map { it.name }.toSet())
    }

    private fun selectedVideos(): List<LocalVideo> =
        videoList.filter { selectedVideoTitles.contains(it.title) }

    /** 「操作」菜单：按勾中的是文件夹还是视频给不同入口；混选直接拦下来。 */
    private fun showBatchMenu() {
        val count = selectedVideoTitles.size + selectedFolderNames.size
        if (count == 0) {
            MsgUtil.showMsg(UiText.of("先选几条吧~"))
            return
        }
        if (selectedVideoTitles.isNotEmpty() && selectedFolderNames.isNotEmpty()) {
            MsgUtil.showMsg(UiText.of("文件夹和视频不能一起操作，先取消一种"))
            return
        }

        val inFolder = adapter?.currentFolderName?.isNotEmpty() == true
        // 勾选里混了外部条目：它们唯一能做的就是「迁移到本应用」（见 LocalVideo.externalRoot），
        // 所以菜单第一条按需给出来，其余批量操作照旧只作用于本机条目
        val externalSelected = if (selectedFolderNames.isEmpty()) {
            selectedVideos().filter { !it.externalRoot.isNullOrEmpty() }
        } else {
            emptyList()
        }
        val ops = ArrayList<Pair<String, () -> Unit>>()
        var dangerIdx = -1
        if (selectedFolderNames.isNotEmpty()) {
            ops.add(getString(R.string.audio_entry_add_to_queue) to { addSelectedFoldersToAudioQueue() })
            dangerIdx = ops.size
            ops.add(UiText.of("拆散文件夹") to { confirmBatchDisband() })
        } else {
            ops.add(getString(R.string.audio_entry_add_to_queue) to { addSelectedVideosToAudioQueue() })
            if (externalSelected.isNotEmpty()) {
                ops.add(
                    UiText.fmt("迁移到本应用（%1\$d 条）", externalSelected.size) to {
                        confirmMigrate(externalSelected)
                    }
                )
            }
            dangerIdx = ops.size
            ops.add(UiText.of("删除视频") to { confirmBatchDelete() })
            // 纯音频条目没有弹幕可更新（反馈 #325）；只要勾选里有一条带画面，这项就还留着
            if (selectedVideos().any { !LocalAudioOnlyPolicy.isAudioOnly(it) }) {
                ops.add(UiText.of("更新弹幕") to { performBatchUpdateDanmaku() })
            }
            if (selectedVideos().any { it.externalRoot.isNullOrEmpty() }) {
                ops.add(getString(R.string.cache_update_segments) to { performBatchUpdateSegments() })
            }
            ops.add(
                (if (inFolder) UiText.of("移出文件夹") else UiText.of("添加到文件夹")) to {
                    if (inFolder) performBatchRemoveFromFolder() else showBatchMoveDialog()
                }
            )
        }
        val danger = if (dangerIdx >= 0) setOf(dangerIdx) else emptySet()

        TerminalDialog.menu(
            this,
            UiText.fmt("已选 %1\$d 项", count),
            ops.map { it.first },
            danger = danger
        ) { which ->
            ops.getOrNull(which)?.second?.invoke()
        }.show()
    }

    /** 缓存文件夹内或缓存根目录直接点底栏「听全部」。 */
    private fun listenCurrentPageAll() {
        if (isFolderPage) {
            listenFolderInAudioPlayer(folderPageName, audioOnlyFilter = false, shuffle = false)
            return
        }
        val tracks = buildAudioTracks(videoList)
        if (tracks.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.uitext_locallistactivity_033))
            return
        }
        val source = AudioPlaylistSource.localFolder(getString(R.string.audio_all_local_cache_title), false)
        AudioPlayerService.startQueue(
            context = this,
            tracks = tracks,
            startIndex = 0,
            source = source,
            tryResume = true,
            openPlayerUi = true
        )
    }

    private fun buildAudioTracks(videos: List<LocalVideo>): List<AudioTrack> {
        val tracks = ArrayList<AudioTrack>(videos.size)
        for (v in videos) {
            val entry = LocalPlaylistEntry.build(
                v.title, v.pageList, v.videoFileList, v.danmakuFileList, v.cover
            ) ?: continue
            val track = toLocalAudioTrack(entry, !v.externalRoot.isNullOrEmpty()) ?: continue
            tracks.add(track)
        }
        return tracks
    }

    private fun addSelectedVideosToAudioQueue() {
        val tracks = buildAudioTracks(selectedVideos())
        com.RobinNotBad.BiliClient.ui.audio.AudioQueuePickerHelper.showAddToQueueDialog(this, tracks) {
            exitSelectionMode()
        }
    }

    private fun addSelectedFoldersToAudioQueue() {
        val names = selectedFolderNames.toSet()
        val matched = videoList.filter { it.folderName in names }
        val tracks = buildAudioTracks(matched)
        com.RobinNotBad.BiliClient.ui.audio.AudioQueuePickerHelper.showAddToQueueDialog(this, tracks) {
            exitSelectionMode()
        }
    }

    // ---------- 批量删除 ----------

    private fun confirmBatchDelete() {
        val count = selectedVideoTitles.size
        if (count == 0) return
        TerminalDialog.confirm(
            this,
            UiText.of("删除视频"),
            UiText.fmt("确定删除选中的 %1\$d 个视频吗？此操作不可恢复。", count),
            UiText.of("删除")
        ) {
            performBatchDelete()
        }.show()
    }

    private fun performBatchDelete() {
        val videos = selectedVideos()
        if (videos.isEmpty()) return
        // 外部条目只读（见 LocalVideo.externalRoot）：整批都是外部的就当没这回事，混选里跳过它们，
        // 免得「删除」按到别的分支的数据上、对方还不知道
        val targets = videos.filter { it.externalRoot.isNullOrEmpty() }
        val skipped = videos.size - targets.size
        if (targets.isEmpty()) {
            MsgUtil.showMsgLong(getString(R.string.msg_cache_external_readonly))
            return
        }
        cacheTasks.execute {
            var ok = 0
            var failed = 0
            for (video in targets) {
                if (deleteVideoFiles(video) == null) ok++ else failed++
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                exitSelectionMode()
                markFolderPageDirty()
                refresh()
                when {
                    failed == 0 && skipped == 0 -> MsgUtil.showMsg(UiText.fmt("已删除 %1\$d 条", ok))
                    failed == 0 -> MsgUtil.showMsg(
                        getString(R.string.msg_cache_deleted_skipped_external, ok, skipped)
                    )
                    skipped == 0 -> MsgUtil.showMsgLong(UiText.fmt("已删除 %1\$d 条，%2\$d 条失败", ok, failed))
                    else -> MsgUtil.showMsgLong(
                        getString(R.string.msg_cache_deleted_failed_skipped_external, ok, failed, skipped)
                    )
                }
            }
        }
    }

    // ---------- 批量更新弹幕 ----------

    private fun performBatchUpdateDanmaku() {
        // 外部目录只读：更新弹幕要往对方目录写 danmaku.xml，与删除同一口径，跳过
        val videos = selectedVideos().filter { it.externalRoot.isNullOrEmpty() }
        if (videos.isEmpty()) return
        MsgUtil.showMsg(UiText.of("正在更新弹幕..."))
        cacheTasks.execute {
            var ok = 0
            var failed = 0
            for (video in videos) {
                try {
                    if (updateDanmakuFor(video)) ok++ else failed++
                } catch (_: Exception) {
                    failed++
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                exitSelectionMode()
                refresh()
                if (failed == 0) {
                    MsgUtil.showMsg(UiText.of("弹幕更新成功"))
                } else {
                    MsgUtil.showMsgLong(UiText.fmt("弹幕更新完成：成功 %1\$d 个，失败 %2\$d 个", ok, failed))
                }
            }
        }
    }

    // ---------- 批量更新片段标记 ----------

    private fun performBatchUpdateSegments() {
        // 外部目录只读：片段标记要写入视频目录的 segments.json，与更新弹幕同一口径，跳过外部条目
        val videos = selectedVideos().filter { it.externalRoot.isNullOrEmpty() }
        if (videos.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.msg_cache_segments_batch_skipped_external))
            return
        }
        MsgUtil.showMsg(getString(R.string.msg_cache_segments_batch_updating, videos.size))
        cacheTasks.execute {
            var ok = 0
            var failed = 0
            for (video in videos) {
                try {
                    if (updateSegmentsFor(video).anySucceeded) ok++ else failed++
                } catch (_: Exception) {
                    failed++
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                exitSelectionMode()
                if (failed == 0) {
                    MsgUtil.showMsg(getString(R.string.msg_cache_segments_batch_done, ok))
                } else {
                    MsgUtil.showMsgLong(getString(R.string.msg_cache_segments_batch_partial, ok, failed))
                }
            }
        }
    }

    // ---------- 批量移动到文件夹 / 移出文件夹 ----------

    private fun showBatchMoveDialog() {
        // 外部条目只读（见 LocalVideo.externalRoot）：文件夹记录是按标题存的，把对方的标题写进来
        // 只会在本机凭空造出一条「夹里有、列表里没有」的记录，以后同名的本机视频还会被它拽进夹里
        val externalTitles = videoList.filter { !it.externalRoot.isNullOrEmpty() }.map { it.title }.toSet()
        val titles = selectedVideoTitles.filter { !externalTitles.contains(it) }
        if (titles.isEmpty()) {
            MsgUtil.showMsgLong(getString(R.string.msg_cache_external_move_blocked))
            return
        }

        cacheTasks.execute {
            val folders = FolderManager.getAllFolders()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (folders.isEmpty()) {
                    MsgUtil.showMsg(UiText.of("请先创建文件夹"))
                    return@runOnUiThread
                }
                val folderNames = folders.map {
                    UiText.fmt("%1\$s (%2\$d个视频)", it.name, it.getVideoCount())
                }
                // 同单条：menu 无选中态，当前所在位置（未分类）写进标题。
                TerminalDialog.menu(
                    this,
                    getString(R.string.text_cache_move_to_folder_title, UiText.of("未分类视频")),
                    folderNames
                ) { which ->
                    val target = folders.getOrNull(which) ?: return@menu
                    cacheTasks.execute {
                        for (title in titles) FolderManager.addVideoToFolder(title, target.name)
                        CacheChangeSignal.markChanged()
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            exitSelectionMode()
                            markFolderPageDirty()
                            refresh()
                            MsgUtil.showMsg(UiText.fmt("已移动到「%1\$s」", target.name))
                        }
                    }
                }.show()
            }
        }
    }

    private fun performBatchRemoveFromFolder() {
        val titles = selectedVideoTitles.toList()
        if (titles.isEmpty()) return
        cacheTasks.execute {
            for (title in titles) FolderManager.removeVideoFromFolder(title)
            CacheChangeSignal.markChanged()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                exitSelectionMode()
                markFolderPageDirty()
                refresh()
                MsgUtil.showMsg(UiText.of("已移出文件夹"))
            }
        }
    }

    // ---------- 批量拆散文件夹 ----------

    private fun confirmBatchDisband() {
        val count = selectedFolderNames.size
        if (count == 0) return
        TerminalDialog.confirm(
            this,
            UiText.of("拆散文件夹"),
            UiText.fmt("确定拆散选中的 %1\$d 个文件夹吗？视频会移回未分类区域。", count),
            UiText.of("拆散")
        ) {
            performBatchDisband()
        }.show()
    }

    private fun performBatchDisband() {
        val names = selectedFolderNames.toList()
        if (names.isEmpty()) return
        cacheTasks.execute {
            for (name in names) FolderManager.deleteFolder(name)
            CacheChangeSignal.markChanged()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                exitSelectionMode()
                // 文件夹行只在顶层出现，拆散期间不可能正停在某个被拆的夹里，这里不用 exitFolder
                refresh()
                MsgUtil.showMsg(UiText.of("文件夹已拆散"))
            }
        }
    }

    // ===================== 辅助方法 =====================

    /**
     * 这个缓存条目所有可能的落盘目录（按可信度排序，见 [CachePathResolver]）。
     *
     * 优先用 `videoFileList[0]` 这个**真实绝对路径**反推：多 P 合集的文件在
     * `<根>/<标题>/<分P>/video.mp4`，反推出来是合集根 `<根>/<标题>`，正好是列表里那一条。
     */
    private fun videoDirCandidates(root: File, video: LocalVideo): List<File> =
        CachePathResolver
            .videoDirCandidates(root.path, video.title, video.videoFileList?.firstOrNull())
            .map { File(it) }

    /** 列表里这些条目是哪个根扫出来的：元数据读写/删除都该按它走，而不是「此刻的根」。 */
    private fun currentScanRoot(): File = scannedRoot ?: FileUtil.getVideoDownloadPath()

    /**
     * 解析这个缓存条目的真实目录：优先返回真实存在的那个候选目录。
     *
     * 都不存在时（目录刚被删掉、或旧数据里根本没有这个目录）退回下载侧的拼法 `根/清洗(标题)`，
     * 让 `VideoMetaManager.readMeta` / `updateFolderName` 在不存在时走它们自己的空实现。
     */
    private fun resolveVideoDir(root: File, video: LocalVideo): File {
        return videoDirCandidates(root, video).firstOrNull { it.isDirectory }
            ?: File(root, FileUtil.stringToFile(video.title))
    }

    private fun readVideoMeta(video: LocalVideo): VideoMeta {
        // 多 P / 合集的元数据只在分 P 子目录里，条目目录（根/父）本身没有，直接 readMeta 只会拿到
        // 一份 aid=0 的空 meta，于是详情页那边判「缺少视频信息」。所以这里按条目读，缺了就从分 P 借 aid。
        return VideoMetaManager.readEntryMeta(resolveVideoDir(rootOf(video), video), video.pageList)
    }

    fun refresh() {
        // 页面正在退出（例如切栏目时整条链被收掉）就不要再起后台扫描：结果只会打在一张要销毁的页面上
        if (!started || isFinishing || isDestroyed) return
        Logu.i("cache-page", "refresh 触发重扫")
        cacheTasks.refresh {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) swipeRefreshLayout.setRefreshing(true)
            }
            folderPageEnabledAtLoad = FolderPagePrefs.enabled()
            loadData()
            // 每次重扫顺手更新入口行的失败数：下载状态在这期间可能变过（反馈 #468）
            refreshDownloadFailCount()

            val currentFolder = adapter?.currentFolderName ?: ""
            // loadData 已经重读过未分类顺序；这里先交给适配器（磁盘上新增的缓存会被补到末尾），
            // 再 setData 重建，否则新条目可能插在中间、看起来像顺序被打乱了
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                adapter?.setUnclassifiedOrder(unclassifiedOrder)
                adapter?.setData(ArrayList(folderList), ArrayList(videoList), currentFolder)
                // 重扫后可能有条目已经不在了（删掉 / 被移走）：勾选集合跟着收缩，底部计数才不会虚高
                pruneSelection()
                updateSelectionBar()
                // 重扫完再强制展开一次：收起 / 展开全靠滚动事件驱动，而「列表内容整批换掉」未必
                // 产生滚动事件，条就会停在 0 高度（RefreshListActivity 顶部条也记过同一条教训）
                if (::multiSelectBar.isInitialized && multiSelectBar.visibility == View.VISIBLE) {
                    expandSelectionBarNow()
                }
                swipeRefreshLayout.setRefreshing(false)
            }
        }
    }

    /**
     * 外部入口（下载完成、分 P 页删除）改了缓存数据后调用：重扫本页，并记下「有改动」。
     *
     * 与 [refresh] 分开：[refresh] 本身不代表数据变了（下拉刷新、onResume 里换根目录都不是），
     * 只有真正改过数据的路径才该让缓存页在退回时重扫，否则「有改动才重扫」的口径就失效了。
     */
    fun refreshAfterExternalChange() {
        markFolderPageDirty()
        refresh()
    }

    /** 文件夹页里真的改了数据（删 / 移走视频等）：退回缓存页时要让它重扫。顶层页不需要。 */
    private fun markFolderPageDirty() {
        if (isFolderPage) folderPageDirty = true
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // 排序模式下按返回只退出排序模式（拖到一半误按返回不该直接离开缓存页）
        if (sortMode) {
            exitSortMode()
            return
        }
        // 多选态下按返回只退出多选，不离开缓存页——和收藏夹多选的行为一致
        if (selectionMode) {
            exitSelectionMode()
            return
        }
        // 文件夹页与缓存顶层页都走这里：右滑 / 返回键就是离开本页，
        // 不再需要在同一个 Activity 里把列表换回顶层（那正是反馈里「退出卡住」的来源）
        super.onBackPressed()
    }

    /**
     * 文件夹页带着「有没有改动」退回缓存页。
     *
     * 右滑返回、返回键、顶栏箭头最后都走 [finish]（夹内分区标题行自 26.11.25 起不再管返回，
     * 见 CacheListAdapter 里 TYPE_SECTION_VIDEO_HEADER 的注释），所以结果在这里统一设置，
     * 不用在每条退出路径上各写一遍：有改动才让缓存页重扫，没改动就直接显示它原来那张表。
     */
    override fun finish() {
        if (isFolderPage && folderPageDirty) setResult(RESULT_OK)
        super.finish()
    }

    override fun onDestroy() {
        dragSelect?.detach()
        dragSelect = null
        // 删除若已入队仍要完成；未开始的冗余刷新丢弃，后台结果不再回填销毁后的界面。
        cacheTasks.close()
        // 文件夹页关掉后，把「最近实例」还给下面那层缓存页：菜单切换、下载完成都靠
        // BiliTerminal.getInstanceActivityOnTop() 找当前缓存页，留着已销毁的文件夹页会让它们全部落空。
        // 必须确认「最近实例」还是自己：切栏目 / recreate() 时新页面会先登记自己，
        // 这里再无条件写回缓存页就会把新页面的登记覆盖掉（DownloadService 会去刷那张不可见的页）。
        if (isFolderPage && BiliTerminal.getInstanceActivityOnTop() === this) {
            cachePageRef?.get()?.takeIf { !it.isDestroyed }?.let { BiliTerminal.setInstance(it) }
        }
        super.onDestroy()
    }
}
