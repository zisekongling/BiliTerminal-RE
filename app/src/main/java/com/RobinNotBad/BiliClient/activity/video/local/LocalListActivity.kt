package com.RobinNotBad.BiliClient.activity.video.local

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.view.View
import android.view.ViewStub
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.activity.video.QualityChooserActivity
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.adapter.video.CacheListAdapter
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoFolder
import com.RobinNotBad.BiliClient.model.VideoMeta
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import com.RobinNotBad.BiliClient.util.AllFilesAccessHelper
import com.RobinNotBad.BiliClient.util.CacheAudioExporter
import com.RobinNotBad.BiliClient.util.CacheAudioRepair
import com.RobinNotBad.BiliClient.util.CacheChangeSignal
import com.RobinNotBad.BiliClient.util.CacheCollectionOrder
import com.RobinNotBad.BiliClient.util.CacheCollectionOrderStore
import com.RobinNotBad.BiliClient.util.CacheDeletePlan
import com.RobinNotBad.BiliClient.util.CacheFolderResolver
import com.RobinNotBad.BiliClient.util.CacheIndexStore
import com.RobinNotBad.BiliClient.util.CacheListOrderStore
import com.RobinNotBad.BiliClient.util.CacheMigrator
import com.RobinNotBad.BiliClient.util.CachePageSources
import com.RobinNotBad.BiliClient.util.CachePathResolver
import com.RobinNotBad.BiliClient.util.CacheSortOrder
import com.RobinNotBad.BiliClient.util.CacheSortStore
import com.RobinNotBad.BiliClient.util.CacheTreeSignature
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.DownloadFailSummary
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
import com.RobinNotBad.BiliClient.util.SerialTaskQueue
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import com.RobinNotBad.BiliClient.util.view.DragSelectTouch
import java.io.File
import java.lang.ref.WeakReference
import java.util.IdentityHashMap
import java.util.concurrent.Executor

open class LocalListActivity : InstanceActivity() {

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
    private var resumeVersionAtDisplay = CacheIndexStore.resumeVersion()
    private var showResumeMarkersAtDisplay: Boolean? = null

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

    /** 进页面时「外部视频装入同一文件夹」开关的状态，用于 onResume 检测变化后重扫。 */
    private var groupExternalAtLoad: Boolean = false

    /** 本轮扫描是否在内存中生成了虚拟文件夹（为空表示未生成或与真实文件夹重名）。 */
    private var virtualExternalFolderName: String = ""

    private val externalFolderDisplayName: String by lazy {
        getString(R.string.cache_external_folder_name)
    }

    /** 缓存顶层页的「所有文件访问权限」提示横幅（Android 11+ 未授权且未长按关闭时显示）。 */
    private var allFilesAccessBanner: View? = null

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
    private var collectionRanks: Map<Long, CacheCollectionOrder.Rank> = emptyMap()
    private var collectionSyncRequest = 0L
    private var collectionSyncInProgress = false
    private var lastCollectionScope: Set<Long>? = null
    private var pendingCollectionRanks: Map<Long, CacheCollectionOrder.Rank>? = null

    /** 未分类视频的持久化顺序（标题列表）；进页面时从 [CacheListOrderStore] 读，拖动后由适配器就地更新。 */
    private var unclassifiedOrder: List<String> = emptyList()

    /** 当前搜索词（已归一化，空串 = 不过滤）。不持久化：下次进页面先看到完整缓存更符合预期。 */
    private var searchKeyword = ""

    private val playback = LocalCachePlayback(this, videoList, { folderPageName }, ::playbackFolderIndices) { index ->
        val target = adapter
        if (target == null) {
            false
        } else {
            MsgUtil.showMsg(getString(R.string.uitext_locallistactivity_047))
            target.playSingleAt(index)
            true
        }
    }

    private val cacheActions = LocalCacheActions(
        activity = this,
        cacheTasks = cacheTasks,
        videoList = videoList,
        selectedFolderNames = selectedFolderNames,
        selectedVideoTitles = selectedVideoTitles,
        currentFolder = { adapter?.currentFolderName.orEmpty() },
        readVideoMeta = ::readVideoMeta,
        videoDirectory = { video -> resolveVideoDir(rootOf(video), video) },
        deleteVideoFiles = ::deleteVideoFiles,
        confirmMigrate = ::confirmMigrate,
        buildAudioTracks = playback::buildAudioTracks,
        exitSelectionMode = ::exitSelectionMode,
        markFolderPageDirty = ::markFolderPageDirty,
        refresh = ::refresh,
    )

    private val bottomBar = LocalCacheBottomBar(
        activity = this,
        selectionMode = { selectionMode },
        sortMode = { sortMode },
        searchKeyword = { searchKeyword },
        isFolderPage = { isFolderPage },
        hasSelectableItems = ::hasSelectableItems,
        isAllVisibleSelected = ::isAllVisibleSelected,
        hasVideos = { videoList.isNotEmpty() },
        selectedCount = { selectedVideoTitles.size + selectedFolderNames.size },
        canScrollUp = { recyclerView.canScrollVertically(-1) },
        enterSelectionMode = ::enterSelectionMode,
        exitSelectionMode = ::exitSelectionMode,
        toggleSelectAllVisible = ::toggleSelectAllVisible,
        showBatchMenu = cacheActions::showBatchMenu,
        showSortMenu = ::showSortMenu,
        enterSortMode = ::enterSortMode,
        exitSortMode = ::exitSortMode,
        showSearchDialog = ::showSearchDialog,
        clearSearch = ::clearSearch,
        listenCurrentPageAll = playback::listenCurrentPageAll,
    )

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 诊断日志：缓存页在 Android 5 上曾经整页崩且没有 Java 栈（用户反馈 26.11），
        // 这里把进页面到扫描完成的每一步都记进全量日志（Debug + -PdiagLog 才落盘，见 PublicLogRecorder）。
        // 先记一行不碰 intent 的：下面取 folderPageName 要解析 Intent，万一坏在解析上也能留下「进过页面」。
        Logu.i("cache-page", "onCreate 进入")
        setContentView(R.layout.activity_simple_main_refresh)
        findViewById<ViewStub>(R.id.multiSelectBarStub).inflate()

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

        bottomBar.setupSelectionBar()
        setupAllFilesBanner()

        // 底部条随列表收回：判据与顶部工具条共用 ScrollRetractDecider（见 handleSelectionBarScroll）
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                bottomBar.handleSelectionBarScrollStateChanged(newState)
                if (newState == RecyclerView.SCROLL_STATE_IDLE) recyclerView.post { applyPendingCollectionRanks() }
            }

            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                bottomBar.handleSelectionBarScroll(dy)
            }
        })

        findViewById<View>(R.id.top).setOnClickListener {
            if (isFolderPage) finish() else menuClick.run()
        }

        folderPageEnabledAtLoad = FolderPagePrefs.enabled()
        groupExternalAtLoad = FolderPagePrefs.groupExternalVideos()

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
            val resumeVersionAtLookup = CacheIndexStore.resumeVersion()
            val hit = CacheIndexStore.loadWithOrigin(root.path)
            if (hit != null && hit.snapshot.groupExternal == groupExternalAtLoad) {
                folderList.clear()
                folderList.addAll(hit.snapshot.folders)
                videoList.clear()
                videoList.addAll(hit.snapshot.videos)
                virtualExternalFolderName = hit.snapshot.virtualExternalFolder
                unclassifiedOrder = CacheListOrderStore.load(root.path)
                cacheVersionAtLoad = hit.snapshot.cacheVersion
                setupAdapter(resumeVersionAtLookup)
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
                val scanResumeVersion = loadData(preResolvedRoot = root, preResolvedExternalRoots = externalRoots)
                if (LocalCacheScanRows.hasSnapshotDifference(oldFolders, oldVideos, oldOrder, folderList, videoList, unclassifiedOrder)) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        adapter?.virtualFolderNames = currentVirtualFolderNames()
                        adapter?.setUnclassifiedOrder(unclassifiedOrder)
                        adapter?.setData(ArrayList(folderList), ArrayList(videoList), folderPageName)
                        discoverCollectionOrder()
                        resumeVersionAtDisplay = scanResumeVersion
                        refreshResumeMarkers()
                        pruneSelection()
                        bottomBar.updateSelectionBar()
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
            val scanResumeVersion = loadData(preResolvedRoot = root)
            setupAdapter(scanResumeVersion)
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
        updateAllFilesBanner()
        if (!started) return
        // 纯内存/SP 轻量检查，主线程 0 磁盘 I/O；真有变化再进后台 refresh() 探测与重扫
        val versionChanged = CacheChangeSignal.snapshot() != cacheVersionAtLoad
        val folderPageChanged = FolderPagePrefs.enabled() != folderPageEnabledAtLoad
        val groupExternalChanged = FolderPagePrefs.groupExternalVideos() != groupExternalAtLoad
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
        if (folderPageChanged || groupExternalChanged) {
            Logu.i("cache-page", "onResume 重扫：文件夹入口或外部聚合开关变化")
            folderPageEnabledAtLoad = FolderPagePrefs.enabled()
            groupExternalAtLoad = FolderPagePrefs.groupExternalVideos()
            refresh()
            return
        }
        refreshResumeMarkers()
    }

    /** 绑定缓存顶层页的「所有文件访问权限」提示横幅：点击弹授权方式，长按持久化关闭。 */
    private fun setupAllFilesBanner() {
        allFilesAccessBanner = findViewById(R.id.allFilesAccessBanner)
        AllFilesAccessHelper.bindCacheBanner(this, allFilesAccessBanner, isFolderPage) {
            allFilesAccessAtLoad = hasAllFilesAccess()
            FileUtil.invalidateVideoDirProbeCache()
            refresh()
        }
    }

    private fun updateAllFilesBanner() {
        AllFilesAccessHelper.updateCacheBanner(allFilesAccessBanner, isFolderPage)
    }

    /** 播放位置变化不等于结构变化：正常返回只更新受影响的副标题，不扫盘或重绑封面。 */
    private fun refreshResumeMarkers() {
        val current = adapter ?: return
        val changes = CacheIndexStore.resumeChangesAfter(resumeVersionAtDisplay)
        val showNow = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_FROM_LAST, true)
        val visibilityChanged = showResumeMarkersAtDisplay?.let { it != showNow } ?: false
        showResumeMarkersAtDisplay = showNow
        if (changes.requiresRescan) {
            // 页面在后台太久而增量窗口已淘汰：走现成的后台扫描，不猜旧值。
            refresh()
            return
        }
        resumeVersionAtDisplay = changes.version
        current.applyResumeChanges(changes.byDirectory, visibilityChanged)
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
    ): Long {
        val resumeVersionAtScan = CacheIndexStore.resumeVersion()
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
        groupExternalAtLoad = FolderPagePrefs.groupExternalVideos()
        val onlyTitles = if (isFolderPage && !(groupExternalAtLoad && folderPageName == externalFolderDisplayName)) {
            LocalCacheScanRows.folderScanTitles(folderPageName, folderList, externalRoots)
        } else null
        val indexCost = SystemClock.elapsedRealtime() - indexStartedAt
        Logu.i("cache-page", "loadData 限定目录数=" + (onlyTitles?.size ?: -1))
        val localScanStartedAt = SystemClock.elapsedRealtime()
        scanVideos(root, onlyTitles = onlyTitles)
        val localScanCost = SystemClock.elapsedRealtime() - localScanStartedAt
        Logu.i("cache-page", "loadData 本机根扫描后条目数=" + videoList.size)

        // 别的分支的缓存目录：包名改没改都认，判据只看目录里有没有成品（见 ExternalCacheRoots）
        val externalScanStartedAt = SystemClock.elapsedRealtime()
        LocalCacheScanRows.appendExternalSources(root, videoList, onlyTitles, externalRoots, ::scanVideos)
        val externalScanCost = SystemClock.elapsedRealtime() - externalScanStartedAt
        Logu.i("cache-page", "loadData 含外部根扫描后条目数=" + videoList.size)

        // 兜底：已知非空夹的记录与盘面不一致时保留全量恢复；合法空夹绝不再全扫。
        val recoveredFull = LocalCacheScanner.shouldRecoverFull(onlyTitles, videoList.size)
        var recoveryCost = 0L
        if (recoveredFull) {
            val recoveryStartedAt = SystemClock.elapsedRealtime()
            Logu.i("cache-page", "loadData 夹页结果为空，退回全量扫描")
            scanVideos(root)
            LocalCacheScanRows.appendExternalSources(root, videoList, null, externalRoots, ::scanVideos)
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

        virtualExternalFolderName = LocalCacheScanRows.resolveExternalFolders(
            folderList, videoList, groupExternalAtLoad, externalFolderDisplayName
        )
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
                    externalRootPaths = externalRoots.map { it.absolutePath },
                    groupExternal = groupExternalAtLoad,
                    virtualExternalFolder = virtualExternalFolderName
                ),
                resumeVersionAtScan = resumeVersionAtScan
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
                        externalRootPaths = externalRoots.map { it.absolutePath },
                        groupExternal = groupExternalAtLoad,
                        virtualExternalFolder = virtualExternalFolderName
                    ),
                    resumeVersionAtScan = resumeVersionAtScan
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
        return resumeVersionAtScan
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

    /**
     * 扫一个根目录下的缓存视频，结果追加进 [videoList]。
     *
     * 扫描本体在 [LocalCacheScanner]（反馈 #324：「继续播放」还原缓存时要按同一套判据重建条目，
     * 这套逻辑不能只长在本页）。这里只把它的三个副作用接回本页的字段：条目、待探测时长、待重封装目录。
     *
     * @param externalRoot 非空 = 这是别的分支的目录（只读来源）
     * @param onlyTitles 非空 = 只认这些目录名（文件夹页用，见 [LocalCacheScanRows.folderScanTitles]）
     */
    private fun scanVideos(folder: File, externalRoot: String? = null, onlyTitles: Set<String>? = null) {
        val result = LocalCacheScanner.scan(folder, externalRoot, onlyTitles)
        videoList.addAll(result.videos)
        pendingDurationProbes.addAll(result.durationProbes)
        pendingAudioRepairDirs.addAll(result.audioRepairDirs)
        scannedMetas.putAll(result.metaByVideo)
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
    private fun setupAdapter(sourceResumeVersion: Long) {
        Logu.i("cache-page", "setupAdapter 夹数=" + folderList.size + " 条目数=" + videoList.size)
        // 进页面读一次排序方式：全局一份（[CacheSortStore]），与夹内 / 未分类那两套按根路径存的顺序不同
        cacheSortSpec = CacheSortStore.load(folderPageName.isNotEmpty())
        collectionRanks = CacheCollectionOrderStore.ranks()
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
        adapter!!.onVideoPlayInVirtualCollection = { folderName, videoIdx -> playback.playVirtualCollection(folderName, videoIdx) }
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
        adapter!!.collectionRanks = collectionRanks
        adapter!!.virtualFolderNames = currentVirtualFolderNames()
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
            resumeVersionAtDisplay = sourceResumeVersion
            refreshResumeMarkers()
            // 拖动排序和菜单设置页同一套：ItemTouchHelper 挂在 RecyclerView 上，长按条目时由适配器 startDrag
            val touchHelper = ItemTouchHelper(adapter!!.dragCallback)
            touchHelper.attachToRecyclerView(recyclerView)
            adapter!!.touchHelper = touchHelper
            bottomBar.updateSelectionBar()
            swipeRefreshLayout.setRefreshing(false)
            discoverCollectionOrder()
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
        collectionSyncRequest++ // 用户主动拖动，不让迟到的同步结果接管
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
        } else {
            // 原先就处于手动档的用户明确拖动，也记下偏好，之后不能被默认自动排序覆盖。
            CacheSortStore.save(CacheSortOrder.Spec.MANUAL)
        }
        pendingCollectionRanks = null
        sortMode = true
        adapter?.sortMode = true
        bottomBar.updateSelectionBar()
    }

    private fun exitSortMode() {
        if (!sortMode) return
        sortMode = false
        adapter?.sortMode = false
        bottomBar.updateSelectionBar()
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
        collectionSyncRequest++
        lastCollectionScope = null
        pendingCollectionRanks = null
        cacheSortSpec = spec
        CacheSortStore.save(spec)
        val ad = adapter ?: return
        ad.updateSortSpec(spec, collectionRanks)
        pruneSelection()
        bottomBar.updateSelectionBar()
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
        val fields = LocalCacheBottomBar.sortMenuFields()
        val items = fields.map { LocalCacheBottomBar.sortMenuItemText(this, cacheSortSpec, it) }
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
            discoverCollectionOrder()
        }.show()
    }

    /** 按默认合集档自动补查未知稿件。首帧使用本地快照，不等待网络；只在范围变化时发起。 */
    private fun discoverCollectionOrder() {
        if (cacheSortSpec.field != CacheSortOrder.Field.COLLECTION || collectionSyncInProgress ||
            isFinishing || isDestroyed || sortMode) return
        val ad = adapter ?: return
        val aids = ad.scopeVideoAids().filter { it > 0L }.toSet()
        if (aids.size < 2 || aids == lastCollectionScope) return
        lastCollectionScope = aids
        val request = ++collectionSyncRequest
        val folder = ad.currentFolderName
        collectionSyncInProgress = true
        CenterThreadPool.run {
            val ranks = CacheCollectionOrderStore.sync(aids.toList())
            runOnUiThread {
                collectionSyncInProgress = false
                if (!isFinishing && !isDestroyed && request == collectionSyncRequest &&
                    adapter?.currentFolderName == folder && cacheSortSpec.field == CacheSortOrder.Field.COLLECTION && !sortMode) {
                    pendingCollectionRanks = ranks
                    applyPendingCollectionRanks()
                }
                // 扫描/切档期间新增了条目时，继续处理最新范围；同范围不会重复查。
                discoverCollectionOrder()
            }
        }
    }

    /** 异步结果不打断滚动、拖动或多选；停稳后保持当前可见卡片和像素偏移，顶部保持顶部。 */
    private fun applyPendingCollectionRanks() {
        val ranks = pendingCollectionRanks ?: return
        if (isFinishing || isDestroyed || cacheSortSpec.field != CacheSortOrder.Field.COLLECTION ||
            sortMode || selectionMode || recyclerView.scrollState != RecyclerView.SCROLL_STATE_IDLE) return
        if (recyclerView.isComputingLayout) {
            recyclerView.post { applyPendingCollectionRanks() }
            return
        }
        pendingCollectionRanks = null
        if (collectionRanks == ranks) return
        val ad = adapter ?: return
        val lm = recyclerView.layoutManager as? LinearLayoutManager
        val first = lm?.findFirstVisibleItemPosition() ?: RecyclerView.NO_POSITION
        val view = lm?.findViewByPosition(first)
        val title = if (first > 0) ad.videoTitleAtPosition(first) else null
        val offset = if (view != null && lm != null) lm.getDecoratedTop(view) - recyclerView.paddingTop else 0
        collectionRanks = ranks
        val before = ad.displayedVideoTitles
        ad.updateCollectionRanks(ranks)
        if (before != ad.displayedVideoTitles && title != null && lm != null) {
            val anchor = ad.positionOfVideoTitle(title)
            if (anchor != RecyclerView.NO_POSITION) lm.scrollToPositionWithOffset(anchor, offset)
        }
    }

    /**
     * 一次拖动结束，把当前顺序落盘。
     *
     * 只在松手时写一次（适配器在 clearView 里 post 回调），不在拖动过程中写：onMove 每挪一格都落盘
     * 既费 I/O，又可能被后台线程乱序覆盖。这里的写都是几百字节的小文件 / SharedPreferences，
     * 文件写入统一交给页面后台队列，避免列表扫描与排序落盘交叉。
     */
    private fun currentVirtualFolderNames(): Set<String> =
        if (virtualExternalFolderName.isNotEmpty()) setOf(virtualExternalFolderName) else emptySet()

    private fun isVirtualFolder(name: String?): Boolean =
        !name.isNullOrEmpty() && name == virtualExternalFolderName

    private fun persistOrderChange(foldersChanged: Boolean, videosChanged: Boolean) {
        val folderNames = if (foldersChanged) folderList.map { it.name }.filterNot(::isVirtualFolder) else null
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
     * #955 原合集排序时，夹内连播应遵循同款显示顺序，仍交给播放器原始扫描下标（起播换算不变）。
     * 手动记录缺漏的视频由 [LocalListSort.orderByStoredTitles] 补齐，不会漏播。
     */
    private fun playbackFolderIndices(folderName: String): List<Int> {
        val scanIndices = videoList.indices.filter { videoList[it].folderName.orEmpty() == folderName }
        // #955 原合集排序应与实际连播一致；其它排序的历史播放行为保持不变。
        val spec = if (adapter?.currentFolderName == folderName) cacheSortSpec else CacheSortStore.load(folderName.isNotEmpty())
        if (spec.field != CacheSortOrder.Field.COLLECTION) return scanIndices
        val stored = folderList.find { it.name == folderName }?.videoTitles ?: emptyList()
        val manualOrder = LocalListSort.orderByStoredTitles(scanIndices, stored) { videoList[it].title }
        // 与 CacheListAdapter 共用原合集重排规则，搜索只影响展示，不丢失整夹连播的条目。
        val order = CacheSortOrder.order(
            scanIndices = manualOrder,
            spec = spec,
            titleAt = { videoList[it].title },
            timeAt = { videoList[it].lastModified },
            sizeAt = { videoList[it].size },
            durationAt = { videoList[it].totalDurationSeconds() },
            collectionRankAt = { collectionRanks[videoList[it].aid] }
        )
        return order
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
        bottomBar.updateSelectionBar()
    }

    private fun clearSearch() {
        if (searchKeyword.isEmpty()) return
        applySearchKeyword("")
    }

    /**
     * 长按文件夹：整夹迁移（只有整夹都是外部条目时才给）/ 重命名 / 拆散。
     *
     * 夹内成员按 `video.folderName` 过滤（见 [playbackFolderIndices]）。整夹都是外部条目时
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
                    playback.listenFolderInAudioPlayer(folder.name, audioOnlyFilter = true, shuffle = false)
                }
            )
        }
        if (audioOnlyCount >= 2) {
            ops.add(
                getString(R.string.audio_entry_listen_folder_shuffle, audioOnlyCount) to {
                    playback.listenFolderInAudioPlayer(folder.name, audioOnlyFilter = true, shuffle = true)
                }
            )
            ops.add(
                getString(R.string.cache_audio_play_all, audioOnlyCount) to {
                    playback.playAudioOnlyCollection(folder.name, shuffle = false)
                }
            )
            ops.add(
                getString(R.string.cache_audio_play_shuffle, audioOnlyCount) to {
                    playback.playAudioOnlyCollection(folder.name, shuffle = true)
                }
            )
        }
        if (members.isNotEmpty() && members.size > audioOnlyCount) {
            ops.add(
                getString(R.string.audio_entry_listen_folder_all, members.size) to {
                    playback.listenFolderInAudioPlayer(folder.name, audioOnlyFilter = false, shuffle = false)
                }
            )
        }
        val isVirtual = isVirtualFolder(folder.name)
        if (!isVirtual) {
            ops.add(UiText.of("重命名") to { showRenameDialog(folderIndex) })
        }
        // 「多选」与底栏同一个入口（不预勾）；仅真实文件夹允许「拆散文件夹」并标危险色
        ops.add(getString(R.string.uitext_favoritevideolistactivity_009) to { enterSelectionMode() })
        val dangerSet = if (!isVirtual) {
            ops.add(UiText.of("拆散文件夹") to { showDisbandConfirmDialog(folderIndex) })
            setOf(ops.lastIndex)
        } else {
            emptySet()
        }
        TerminalDialog.menu(this, folder.name, ops.map { it.first }, danger = dangerSet) { which ->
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
        ops.add(getString(R.string.audio_entry_listen_single) to { playback.listenSingleLocalVideo(video) })
        if (!audioOnly) {
            ops.add(UiText.of("更新弹幕") to { cacheActions.updateDanmaku(videoIndex) })
            ops.add(UiText.of("切换分辨率") to { switchQuality(videoIndex) })
        }
        ops.add(getString(R.string.cache_update_segments) to { cacheActions.updateSegments(videoIndex) })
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
        // 在后台判定源目录是否属于 Orbit / 腕上哔哩（复制导入保留原文件），避免主线程触盘
        cacheTasks.execute {
            var thirdPartyCount = 0
            for (video in targets) {
                val rootPath = video.externalRoot ?: continue
                val source = resolveVideoDir(File(rootPath), video)
                if (com.RobinNotBad.BiliClient.util.ExternalCacheMetadataParser.detectFormat(source)
                    != com.RobinNotBad.BiliClient.util.ExternalCacheFormat.STANDARD
                ) {
                    thirdPartyCount++
                }
            }
            val allThirdParty = thirdPartyCount == targets.size
            val mixed = thirdPartyCount > 0 && thirdPartyCount < targets.size
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val message = when {
                    mixed -> getString(R.string.msg_cache_migrate_confirm_mixed, targets.size)
                    allThirdParty && targets.size == 1 ->
                        getString(R.string.msg_cache_migrate_confirm_copy_one, targets[0].title ?: "")
                    allThirdParty ->
                        getString(R.string.msg_cache_migrate_confirm_copy_many, targets.size)
                    targets.size == 1 ->
                        getString(R.string.msg_cache_migrate_confirm_one, targets[0].title ?: "")
                    else ->
                        getString(R.string.msg_cache_migrate_confirm_many, targets.size)
                }
                TerminalDialog.confirm(this, UiText.of("迁移到本应用"), message, UiText.of("迁移"), confirmIsDanger = false) {
                    performMigrate(targets)
                }.show()
            }
        }
    }

    /**
     * 真的搬：同系分叉整目录挪进本机 + 还原对方的文件夹分类；Orbit / 腕上哔哩复制并转换为本应用标准结构（保留原文件）。
     *
     * 失败只算「这条没搬成」，源目录原封不动；同系移动但源目录没删干净的单独提示一句，
     * 免得用户以为那个分支里已经没这份缓存了。
     */
    private fun performMigrate(videos: List<LocalVideo>) {
        if (videos.isEmpty()) return
        MsgUtil.showMsg(getString(R.string.msg_cache_migrating))
        cacheTasks.execute {
            val destRoot = FileUtil.getVideoDownloadPath()
            var moved = 0
            var copied = 0
            var failed = 0
            var leftover = 0
            var foldered = 0
            for (video in videos) {
                val rootPath = video.externalRoot
                if (rootPath.isNullOrEmpty()) continue
                val source = resolveVideoDir(File(rootPath), video)
                val result = CacheMigrator.migrateExternalDir(source, destRoot)
                val dest = result.dest
                if (dest == null) {
                    failed++
                    continue
                }
                moved++
                if (result.copiedOnly) {
                    copied++
                } else if (!result.sourceCleaned) {
                    leftover++
                }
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
                    copied == moved && moved > 0 && foldered == 0 -> MsgUtil.showMsg(
                        getString(R.string.msg_cache_migrated_copied, copied)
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
        bottomBar.updateSelectionBar()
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
        bottomBar.updateSelectionBar()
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
        bottomBar.updateSelectionBar()
        applyPendingCollectionRanks()
    }

    private fun toggleVideoSelection(videoIndex: Int) {
        if (!selectionMode) return
        val video = videoList.getOrNull(videoIndex) ?: return
        if (!selectedVideoTitles.remove(video.title)) selectedVideoTitles.add(video.title)
        adapter?.notifyVideoSelectionChanged(videoIndex)
        bottomBar.updateSelectionBar()
    }

    private fun toggleFolderSelection(folderIndex: Int) {
        if (!selectionMode) return
        val folder = folderList.getOrNull(folderIndex) ?: return
        if (!selectedFolderNames.remove(folder.name)) selectedFolderNames.add(folder.name)
        adapter?.notifyFolderSelectionChanged(folderIndex)
        bottomBar.updateSelectionBar()
    }

    /** 重扫后把已经不在列表里的勾选项摘掉（删掉 / 移走 / 改名之后集合不能留着旧名字）。 */
    private fun pruneSelection() {
        if (!selectionMode) return
        selectedVideoTitles.retainAll(videoList.map { it.title }.toSet())
        selectedFolderNames.retainAll(folderList.map { it.name }.toSet())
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
            groupExternalAtLoad = FolderPagePrefs.groupExternalVideos()
            val scanResumeVersion = loadData()
            // 每次重扫顺手更新入口行的失败数：下载状态在这期间可能变过（反馈 #468）
            refreshDownloadFailCount()

            val currentFolder = adapter?.currentFolderName ?: ""
            // loadData 已经重读过未分类顺序；这里先交给适配器（磁盘上新增的缓存会被补到末尾），
            // 再 setData 重建，否则新条目可能插在中间、看起来像顺序被打乱了
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                adapter?.virtualFolderNames = currentVirtualFolderNames()
                adapter?.setUnclassifiedOrder(unclassifiedOrder)
                adapter?.setData(ArrayList(folderList), ArrayList(videoList), currentFolder)
                lastCollectionScope = null
                discoverCollectionOrder()
                resumeVersionAtDisplay = scanResumeVersion
                refreshResumeMarkers()
                // 重扫后可能有条目已经不在了（删掉 / 被移走）：勾选集合跟着收缩，底部计数才不会虚高
                pruneSelection()
                bottomBar.updateSelectionBar()
                // 重扫完再强制展开一次：收起 / 展开全靠滚动事件驱动，而「列表内容整批换掉」未必
                // 产生滚动事件，条就会停在 0 高度（RefreshListActivity 顶部条也记过同一条教训）
                bottomBar.expandIfVisible()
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
