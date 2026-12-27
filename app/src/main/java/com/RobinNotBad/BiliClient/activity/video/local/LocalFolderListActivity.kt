package com.RobinNotBad.BiliClient.activity.video.local

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewStub
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.SimpleItemAnimator
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.video.LocalFolderAdapter
import com.RobinNotBad.BiliClient.adapter.video.LocalFolderAdapter.FolderRow
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar
import com.RobinNotBad.BiliClient.util.CacheChangeSignal
import com.RobinNotBad.BiliClient.util.CacheIndexStore
import com.RobinNotBad.BiliClient.util.CacheMigrator
import com.RobinNotBad.BiliClient.util.CachePathResolver
import com.RobinNotBad.BiliClient.util.CacheTitleExistence
import com.RobinNotBad.BiliClient.util.CacheTreeSignature
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.ExternalCacheRoots
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.FolderManager
import com.RobinNotBad.BiliClient.util.FolderPagePrefs
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SerialTaskQueue
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.view.DragSelectTouch
import java.io.File
import java.util.concurrent.Executor

/**
 * 独立的本地缓存文件夹列表页（复刻「我的 → 收藏」的收藏夹列表页）。
 *
 * <h3>为什么单独开一页</h3>
 * 缓存页以前把文件夹铺在列表里（下载列表入口 → 文件夹分区 → 新建文件夹 → 未分类视频），
 * 文件夹一多，光文件夹就占满一屏，未分类视频要滑很久才看得见。设置里打开
 * `util/FolderPagePrefs.ENABLE`（「缓存页文件夹入口」）后，缓存页最上面只留一行
 * 「文件夹 N」，点它进本页；文件夹的增删改排序全在本页做，关掉开关则一切照旧。
 *
 * <h3>数据全部本地</h3>
 * 文件夹本身来自 `FolderManager.getAllFolders()`（`.folders_info.json`），每个夹的视频数按
 * [CacheTitleExistence] 现算（记录条数不可信：外部删掉目录后记录不会同步，反馈 #209），封面取夹内
 * **第一条**视频目录里的 `cover.png`。
 * 都在 [loadFolders] 的后台线程里算好，再一次性交给 adapter——`bindViewHolder` 里不读盘。
 *
 * <h3>刷新口径</h3>
 * 每次加载都**换一个全新 adapter**（与 `FavoriteFolderListActivity` 同一口径）：原地改已挂在
 * RecyclerView 上的那份列表会撞 `IndexOutOfBoundsException: Inconsistency detected`（控制台崩溃 #160）。
 * 从某个夹回来重算（夹内可能删了视频，视频数与封面都会变）；「缓存页自动刷新」关掉时优先复用
 * [CacheIndexStore]（秒开 + 0 次额外磁盘 I/O，反馈 #211，见 [loadFolders]）。
 * 本页改过东西就带着 `RESULT_OK` 退出，缓存页收到后重扫（缓存页自己的未分类分区也受影响）。
 */
class LocalFolderListActivity : RefreshListActivity() {

    /** 当前显示的行（文件夹层改过东西时用来判断「有没有东西可选」）。 */
    private var rows: List<FolderRow> = emptyList()
    /** 最近一次真重算的分阶段耗时；快照复用时不拼进日志。 */
    private var lastRowsDiagnostics = ""

    private var adapter: LocalFolderAdapter? = null

    /** 文件夹扫描与修改共用后台队列，避免重复加载交叠后旧结果覆盖新状态。 */
    private val folderTasks = SerialTaskQueue(
        executor = Executor { task -> CenterThreadPool.run { task.run() } },
        onError = { error ->
            Logu.e("cache-folders", "后台文件夹任务失败", error)
            runOnUiThread { if (!isFinishing && !isDestroyed) setRefreshing(false) }
        }
    )

    /** 挂上去的拖动 helper：换 adapter 时先 detach 旧的，否则同一个 RecyclerView 会叠多个手势监听。 */
    private var touchHelper: ItemTouchHelper? = null

    /**
     * 多选态的「长按起手、按住滑动连选」手势（26.12.11）。
     *
     * 整个页面只装一次：它按触摸坐标现算压着哪一行，再问 [adapter] 这一行怎么改，
     * 所以换 adapter 不用重装，只要把钩子重新挂到新 adapter 上。
     */
    private var dragSelect: DragSelectTouch? = null

    // 复用 activity_simple_refresh 的 manageBar 三个槽做本页的操作条：
    // 常态 [多选][排序]、多选态 [退出][全选/全不选][操作]、排序态 [退出]
    private lateinit var manageBar: View
    private lateinit var manageToggle: TextView
    private lateinit var manageSelectAll: TextView
    private lateinit var manageOperate: TextView

    private var sortMode = false
    private var selectionMode = false

    /** 已选文件夹名；与 adapter 共用同一份集合，adapter 只读。 */
    private val selectedNames = LinkedHashSet<String>()

    /** 文件夹层改过东西：退回缓存页时要让它重扫（夹内的改动由 `LocalFolderActivity` 自己标）。 */
    private var dataChanged = false

    /**
     * 从某个夹回来：夹里可能删过视频（视频数 / 封面变）、也可能把视频移回未分类
     * （那连缓存页的未分类分区都要重扫），所以这里重算一遍；只在真的改过时标脏。
     *
     * 「缓存页自动刷新」关着时把复用快照这条路打开（反馈 #211）：夹里真删过视频时 .folders_info.json
     * 的 mtime 会变、指纹对不上，照样会重算；没改动就直接沿用上次的行，退回来不再卡一下。
     */
    private val folderLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) dataChanged = true
            loadFolders(mayUseSnapshot = true)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<ViewStub>(R.id.manageBarStub).inflate()
        setPageName(getString(R.string.pagename_localfolderlist))

        manageBar = findViewById(R.id.manageBar)
        manageToggle = findViewById(R.id.manageToggle)
        manageSelectAll = findViewById(R.id.manageSelectAll)
        manageOperate = findViewById(R.id.manageDelete)
        // 多选条已挪到列表下方：圆屏底部弦宽很窄，不收紧两侧内边距会把「退出」等文字裁掉。
        RoundBottomBar.inset(this, manageBar)

        dragSelect = DragSelectTouch(recyclerView) { adapter }.also { it.attach() }

        manageToggle.setOnClickListener { onManageToggleClick() }
        manageSelectAll.setOnClickListener { onManageSelectAllClick() }
        manageOperate.setOnClickListener { showBatchMenu() }

        // 本页数据在本地，下拉刷新 = 重新读一遍文件夹信息（夹里的改动、外部下载完成都能刷出来）。
        // 下拉是本页唯一的手动刷新入口，所以它永远真重算，不看「自动刷新」开关。
        setOnRefreshListener { loadFolders() }
        // 进页面：开关关着时先看能不能沿用上次结果（反馈 #211，以前这里无条件整页重算）
        loadFolders(mayUseSnapshot = true)
    }

    // ===================== 加载 =====================

    /**
     * 读一遍文件夹信息并重绑列表。
     *
     * @param mayUseSnapshot true = 优先使用 [CacheIndexStore] 内存/私有落盘索引秒开，再按开关与指纹决定是否静默重算
     *        （反馈 #211）。进页面与「从夹里回来」传 true；下拉刷新传 false —— 那个手势本身就是用户明确要求重算。
     */
    private fun loadFolders(mayUseSnapshot: Boolean = false) {
        if (isFinishing || isDestroyed) return
        if (!mayUseSnapshot) setRefreshing(true)
        folderTasks.refresh {
            val startedAt = SystemClock.elapsedRealtime()
            val root = FileUtil.resolveVideoDownloadDir(this) ?: FileUtil.getVideoDownloadPath()

            if (mayUseSnapshot) {
                val hit = CacheIndexStore.loadWithOrigin(root.path)
                val groupExternalNow = FolderPagePrefs.groupExternalVideos()
                if (hit != null &&
                    hit.snapshot.cacheVersion == CacheChangeSignal.snapshot() &&
                    hit.snapshot.groupExternal == groupExternalNow
                ) {
                    val derived = CacheIndexStore.deriveFolderRows(hit.snapshot)
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        rows = derived
                        bindList(derived)
                        setRefreshing(false)
                    }
                    if (hit.fromMemory && !FolderPagePrefs.autoRefresh()) {
                        logFolderPageCost("内存索引秒开", startedAt, derived.size)
                        return@refresh
                    }
                    val externalRoots = ExternalCacheRoots.candidateRoots(root)
                    val signature = CacheTreeSignature.of(root, externalRoots)
                    if (!FolderPagePrefs.autoRefresh() && hit.snapshot.signature == signature) {
                        logFolderPageCost("私有索引+指纹一致", startedAt, derived.size)
                        return@refresh
                    }
                    // 自动刷新开启，或冷启动指纹失配：后台静默重算，仅当行数据真变化时才更新 UI
                    val computed = buildRows(root, externalRoots)
                    if (computed != derived) {
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            rows = computed
                            bindList(computed)
                        }
                    }
                    logFolderPageCost("索引秒开+后台校验", startedAt, computed.size)
                    return@refresh
                }
            }

            // 没有可用索引或下拉手动刷新：走真重算
            runOnUiThread { if (!isFinishing && !isDestroyed) setRefreshing(true) }
            val externalRoots = ExternalCacheRoots.candidateRoots(root)
            val computed = buildRows(root, externalRoots)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                rows = computed
                bindList(computed)
                setRefreshing(false)
            }
            logFolderPageCost("真重算", startedAt, computed.size)
        }
    }

    override fun onDestroy() {
        dragSelect?.detach()
        dragSelect = null
        folderTasks.close()
        super.onDestroy()
    }

    /**
     * 文件夹页每次进页面的耗时，**W 级**（反馈 #368：用户上报的日志只收 W/E，info 进不去，
     * 之前用户发来的日志里一条缓存页记录都没有，性能问题只能靠猜）。
     *
     * 只在每次进页面记一条，不要往这条路径上加更多 W 级日志。
     */
    private fun logFolderPageCost(how: String, startedAt: Long, rowCount: Int) {
        val stages = if (lastRowsDiagnostics.isNotEmpty() && (how == "真重算" || how == "索引秒开+后台校验")) {
            " " + lastRowsDiagnostics
        } else ""
        Logu.w(
            "cache-page",
            "文件夹页 模式=$how 总耗时=${SystemClock.elapsedRealtime() - startedAt}ms 行数=$rowCount$stages"
        )
    }

    /** 算好每一行的数据（文件夹名 / 视频数 / 封面路径）。复用已算好的 [externalRoots]。 */
    private fun buildRows(root: File, externalRoots: List<File>): List<FolderRow> {
        val indexStartedAt = SystemClock.elapsedRealtime()
        val folders = FolderManager.getAllFolders()
        val groupExternal = FolderPagePrefs.groupExternalVideos()
        // 一轮列表只读一次本机 JSON、每个外部根的 JSON 与每个根的目录名。
        val externalIndexes = if (groupExternal) emptyList() else externalRoots.map { CacheMigrator.folderIndex(it) }
        val existence = CacheTitleExistence.prepare(root, externalRoots)
        val indexCost = SystemClock.elapsedRealtime() - indexStartedAt
        var countCost = 0L
        var coverCost = 0L
        val result = ArrayList<FolderRow>(folders.size + 1)
        for (folder in folders) {
            val localTitles: List<String> = folder.videoTitles ?: emptyList()
            val titles = LinkedHashSet<String>()
            for (title in localTitles) if (title.isNotEmpty()) titles.add(title)
            for (index in externalIndexes) {
                for ((title, name) in index) if (name == folder.name) titles.add(title)
            }
            val countStartedAt = SystemClock.elapsedRealtime()
            val count = existence.countExisting(titles)
            countCost += SystemClock.elapsedRealtime() - countStartedAt
            val coverStartedAt = SystemClock.elapsedRealtime()
            val cover = firstCover(root, localTitles, existence)
            coverCost += SystemClock.elapsedRealtime() - coverStartedAt
            result.add(FolderRow(folder.name, count, cover))
        }
        if (groupExternal && externalRoots.isNotEmpty()) {
            val extVideos = ArrayList<com.RobinNotBad.BiliClient.model.LocalVideo>()
            extVideos.addAll(com.RobinNotBad.BiliClient.util.LocalCacheScanner.scan(root).videos)
            LocalCacheScanRows.appendExternalSources(root, extVideos, null, externalRoots) { dir, extRoot, only ->
                extVideos.addAll(com.RobinNotBad.BiliClient.util.LocalCacheScanner.scan(dir, extRoot, only).videos)
            }
            val onlyExt = extVideos.filter { !it.externalRoot.isNullOrEmpty() }
            if (onlyExt.isNotEmpty()) {
                val externalFolderName = getString(R.string.cache_external_folder_name)
                val cover = onlyExt.firstOrNull { !it.cover.isNullOrEmpty() }?.cover
                val existingIdx = result.indexOfFirst { it.name == externalFolderName }
                if (existingIdx >= 0) {
                    val old = result[existingIdx]
                    result[existingIdx] = FolderRow(old.name, old.videoCount + onlyExt.size, old.cover ?: cover, isVirtual = false)
                } else {
                    result.add(FolderRow(externalFolderName, onlyExt.size, cover, isVirtual = true))
                }
            }
        }
        lastRowsDiagnostics = "索引=" + indexCost + "ms 计数=" + countCost + "ms" +
            " 封面=" + coverCost + "ms 外部根=" + externalRoots.size
        return result
    }

    /**
     * 夹内第一条视频目录里的 `cover.png`。
     *
     * 先用 [existence] 过滤掉盘上根本不存在的目录，跳过无谓的 `cover.isFile` stat。
     */
    private fun firstCover(root: File, titles: List<String>, existence: CacheTitleExistence.Index): String? {
        // 第一条可能已被外部删掉，所以往后找第一条真有封面的。
        for (title in titles) {
            if (!existence.exists(title)) continue
            for (path in CachePathResolver.videoDirCandidates(root.path, title)) {
                val cover = File(path, DownloadPathSpec.FILE_COVER)
                if (cover.isFile) return cover.absolutePath
            }
        }
        return null
    }

    private fun bindList(computed: List<FolderRow>) {
        val newAdapter = LocalFolderAdapter(this)
        newAdapter.sortMode = sortMode
        newAdapter.selectionMode = selectionMode
        newAdapter.selectedNames = selectedNames
        newAdapter.onFolderClick = { row -> openFolder(row.name) }
        newAdapter.onFolderMenu = { row -> showFolderMenu(row) }
        newAdapter.onCreateClick = { showNewFolderDialog() }
        newAdapter.onFolderToggle = { row -> toggleSelection(row.name) }
        // 多选态长按起手拖动连选；begin 返回 false（按在「新建文件夹」行等）时回落到原来的勾选
        newAdapter.onSelectionDragStart = { position -> dragSelect?.begin(position) == true }
        newAdapter.onOrderDragFinished = { order ->
            // 拖动落盘的入口只此一处：clearView 里已经 post 过，这里可以安全写盘
            FolderManager.saveFolderOrder(order)
            CacheChangeSignal.markChanged()
            dataChanged = true
        }
        newAdapter.setData(computed)

        adapter = newAdapter
        setAdapter(newAdapter)

        // 勾选态靠引导符 + 主色，变更动画会让引导符从旧标题上「跑」过去（与缓存页同一口径）
        (recyclerView.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false

        touchHelper?.attachToRecyclerView(null)
        val helper = ItemTouchHelper(newAdapter.dragCallback)
        helper.attachToRecyclerView(recyclerView)
        newAdapter.touchHelper = helper
        touchHelper = helper

        pruneSelection()
        updateBars()
    }

    // ===================== 文件夹操作 =====================

    /**
     * 打开某个夹。
     *
     * 用 [LocalFolderActivity]（`LocalListActivity` 的子类）自己撑一页，返回栈独立；
     * `from` 透传下去——菜单页名靠它决定「这还是在缓存链里」。
     */
    private fun openFolder(name: String) {
        if (sortMode) exitSortMode()
        if (selectionMode) exitSelectionMode()
        val intent = Intent(this, LocalFolderActivity::class.java)
            .putExtra(LocalFolderActivity.EXTRA_FOLDER_NAME, name)
        getIntent().getStringExtra("from")?.let { intent.putExtra("from", it) }
        folderLauncher.launch(intent)
    }

    /** 长按文件夹：听全部 / 加入听歌队列 / 重命名 / 多选 / 拆散（虚拟文件夹不给重命名和拆散）。 */
    private fun showFolderMenu(row: FolderRow) {
        val name = row.name
        val ops = ArrayList<Pair<String, () -> Unit>>(5)
        ops.add(getString(R.string.audio_entry_listen_all) to { listenFolders(listOf(name), name) })
        ops.add(getString(R.string.audio_entry_add_to_queue) to { addFoldersToAudioQueue(listOf(name)) })
        if (!row.isVirtual) {
            ops.add(UiText.of("重命名") to { showRenameDialog(name) })
        }
        ops.add(getString(R.string.uitext_favoritevideolistactivity_009) to { enterSelectionMode() })
        val danger = if (!row.isVirtual) {
            ops.add(UiText.of("拆散文件夹") to { showDisbandConfirmDialog(name) })
            setOf(ops.lastIndex)
        } else {
            emptySet()
        }
        TerminalDialog.menu(this, name, ops.map { it.first }, danger = danger) { which ->
            ops.getOrNull(which)?.second?.invoke()
        }.show()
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
                    folderTasks.execute {
                        val created = FolderManager.createFolder(name)
                        if (created) CacheChangeSignal.markChanged()
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            if (created) {
                                dataChanged = true
                                MsgUtil.showMsg(UiText.of("文件夹创建成功"))
                                loadFolders()
                            } else {
                                MsgUtil.showMsg(UiText.of("文件夹名称已存在或创建失败"))
                            }
                        }
                    }
                }
            }
        ).show()
    }

    private fun showRenameDialog(oldName: String) {
        TerminalDialog.input(
            context = this,
            title = UiText.of("重命名文件夹"),
            initialText = oldName,
            // 沿用旧输入页写死的 30：本地文件夹名的上限在 FolderManager.isValidFolderName 里（30 字符 + 特殊字符），那边没有公开常量
            maxLength = 30,
            confirmText = getString(R.string.uitext_favoritevideolistactivity_016),
            onConfirm = { newName ->
                if (!FolderManager.isValidFolderName(newName)) {
                    MsgUtil.showMsg(UiText.of("名称无效"))
                } else {
                    folderTasks.execute {
                        val renamed = FolderManager.renameFolder(oldName, newName)
                        if (renamed) CacheChangeSignal.markChanged()
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            if (renamed) {
                                dataChanged = true
                                MsgUtil.showMsg(UiText.of("重命名成功"))
                                loadFolders()
                            } else {
                                MsgUtil.showMsg(UiText.of("重命名失败（名称可能已存在）"))
                            }
                        }
                    }
                }
            }
        ).show()
    }

    private fun showDisbandConfirmDialog(name: String) {
        TerminalDialog.confirm(
            this,
            UiText.of("拆散文件夹"),
            UiText.of("视频会移回未分类区域。"),
            UiText.of("拆散")
        ) {
            disbandFolder(name)
        }.show()
    }

    private fun disbandFolder(name: String) {
        folderTasks.execute {
            if (FolderManager.deleteFolder(name)) {
                CacheChangeSignal.markChanged()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    dataChanged = true
                    MsgUtil.showMsg(UiText.of("文件夹已拆散"))
                    loadFolders()
                }
            }
        }
    }

    // ===================== 多选 / 排序 =====================

    private fun onManageToggleClick() {
        when {
            selectionMode -> exitSelectionMode()
            sortMode -> exitSortMode()
            else -> enterSelectionMode()
        }
    }

    /** 常态下这一格是「排序」，多选态下是「全选 / 全不选」。 */
    private fun onManageSelectAllClick() {
        if (selectionMode) {
            if (rows.isNotEmpty() && selectedNames.size >= rows.size) {
                selectedNames.clear()
            } else {
                selectedNames.clear()
                rows.forEach { selectedNames.add(it.name) }
            }
            adapter?.notifyDataSetChanged()
            updateBars()
        } else {
            enterSortMode()
        }
    }

    private fun enterSelectionMode() {
        if (rows.isEmpty()) return
        if (sortMode) exitSortMode()
        selectionMode = true
        adapter?.selectionMode = true
        adapter?.selectedNames = selectedNames
        adapter?.notifyDataSetChanged()
        updateBars()
    }

    private fun exitSelectionMode() {
        selectionMode = false
        selectedNames.clear()
        // 拖动到一半点了「退出」：手势与自动滚动一起收掉，别让它在列表上继续勾
        dragSelect?.cancel()
        adapter?.selectionMode = false
        adapter?.notifyDataSetChanged()
        updateBars()
    }

    private fun toggleSelection(name: String) {
        if (!selectedNames.remove(name)) selectedNames.add(name)
        adapter?.notifyRowChanged(name)
        updateBars()
    }

    /** 重新加载后勾选集合跟着收缩，底部计数才不会虚高。 */
    private fun pruneSelection() {
        if (selectedNames.isEmpty()) return
        selectedNames.retainAll(rows.map { it.name }.toSet())
    }

    private fun enterSortMode() {
        if (rows.size < 2) {
            // 一个文件夹没有可排的东西；直接进排序态反而让人找不到「退出」
            MsgUtil.showMsg(UiText.of("至少要有两个文件夹才能排序"))
            return
        }
        if (selectionMode) exitSelectionMode()
        sortMode = true
        adapter?.sortMode = true
        updateBars()
        MsgUtil.showMsg(getString(R.string.text_cache_sort_hint))
    }

    private fun exitSortMode() {
        sortMode = false
        dragSelect?.cancel()
        adapter?.sortMode = false
        updateBars()
    }

    /**
     * 操作条三格的内容按当前模式切换。
     *
     * 没有文件夹时整条藏起来：本页唯一可点的就是「新建文件夹」，留着一条点不动的工具条
     * 只会让人以为界面坏了。
     */
    private fun updateBars() {
        if (rows.isEmpty()) {
            manageBar.visibility = View.GONE
            return
        }
        manageBar.visibility = View.VISIBLE
        when {
            selectionMode -> {
                manageToggle.text = getString(R.string.uitext_locallistactivity_025) // 退出
                manageSelectAll.visibility = View.VISIBLE
                manageSelectAll.text = if (selectedNames.size >= rows.size) {
                    getString(R.string.btn_unselect_all) // 全不选
                } else {
                    getString(R.string.btn_select_all) // 全选
                }
                manageOperate.visibility = View.VISIBLE
                manageOperate.text = getString(R.string.uitext_locallistactivity_023) // 操作
                manageOperate.alpha = if (selectedNames.isEmpty()) 0.5f else 1f
            }

            sortMode -> {
                manageToggle.text = getString(R.string.uitext_locallistactivity_025) // 退出
                manageSelectAll.visibility = View.GONE
                manageOperate.visibility = View.GONE
            }

            else -> {
                manageToggle.text = getString(R.string.uitext_favoritevideolistactivity_009) // 多选
                manageSelectAll.visibility = View.VISIBLE
                manageSelectAll.text = getString(R.string.btn_cache_sort) // 排序
                manageOperate.visibility = View.GONE
            }
        }
    }

    // ===================== 批量操作 =====================

    private fun showBatchMenu() {
        val count = selectedNames.size
        if (count == 0) {
            MsgUtil.showMsg(getString(R.string.uitext_locallistactivity_026)) // 点条目勾选，再点「操作」
            return
        }
        val virtualNames = rows.filter { it.isVirtual }.map { it.name }.toHashSet()
        val hasRealSelected = selectedNames.any { it !in virtualNames }
        val ops = ArrayList<Pair<String, () -> Unit>>(2)
        ops.add(
            getString(R.string.audio_entry_add_to_queue) to {
                addFoldersToAudioQueue(selectedNames.toList(), exitSelectionAfter = true)
            }
        )
        val danger = if (hasRealSelected) {
            ops.add(UiText.of("拆散文件夹") to { confirmBatchDisband() })
            setOf(ops.lastIndex)
        } else {
            emptySet()
        }
        TerminalDialog.menu(this, UiText.fmt("已选 %1\$d 项", count), ops.map { it.first }, danger = danger) { which ->
            ops.getOrNull(which)?.second?.invoke()
        }.show()
    }

    private fun listenFolders(folderNames: List<String>, title: String) {
        collectTracksForFolders(folderNames) { tracks ->
            if (tracks.isEmpty()) {
                MsgUtil.showMsg(getString(R.string.uitext_locallistactivity_033))
                return@collectTracksForFolders
            }
            val source = com.RobinNotBad.BiliClient.player.audio.AudioPlaylistSource.localFolder(title, false)
            com.RobinNotBad.BiliClient.service.AudioPlayerService.startQueue(
                context = this,
                tracks = tracks,
                startIndex = 0,
                source = source,
                tryResume = true,
                openPlayerUi = true
            )
        }
    }

    private fun addFoldersToAudioQueue(folderNames: List<String>, exitSelectionAfter: Boolean = false) {
        collectTracksForFolders(folderNames) { tracks ->
            com.RobinNotBad.BiliClient.ui.audio.AudioQueuePickerHelper.showAddToQueueDialog(this, tracks) {
                if (exitSelectionAfter) exitSelectionMode()
            }
        }
    }

    private fun collectTracksForFolders(
        folderNames: List<String>,
        onReady: (List<com.RobinNotBad.BiliClient.player.audio.AudioTrack>) -> Unit
    ) {
        folderTasks.execute {
            val folderSet = folderNames.toHashSet()
            val wantedTitles = LinkedHashSet<String>()
            for (folder in FolderManager.getAllFolders()) {
                if (folder.name !in folderSet) continue
                val list = folder.videoTitles
                if (list != null) {
                    for (t in list) {
                        if (t.isNotEmpty()) wantedTitles.add(FileUtil.stringToFile(t))
                    }
                }
            }
            val tracks = ArrayList<com.RobinNotBad.BiliClient.player.audio.AudioTrack>()
            val root = FileUtil.getVideoDownloadPath()
            val virtualNames = rows.filter { it.isVirtual }.map { it.name }.toHashSet()
            val includeVirtualExternal = folderSet.any { it in virtualNames }
            val collectedVideos = ArrayList<com.RobinNotBad.BiliClient.model.LocalVideo>()
            if (wantedTitles.isNotEmpty() && root.isDirectory) {
                collectedVideos.addAll(com.RobinNotBad.BiliClient.util.LocalCacheScanner.scan(root, onlyTitles = wantedTitles).videos)
            }
            if (includeVirtualExternal) {
                val externalRoots = ExternalCacheRoots.candidateRoots(root)
                if (externalRoots.isNotEmpty()) {
                    val allForDedupe = ArrayList<com.RobinNotBad.BiliClient.model.LocalVideo>()
                    if (root.isDirectory) allForDedupe.addAll(com.RobinNotBad.BiliClient.util.LocalCacheScanner.scan(root).videos)
                    LocalCacheScanRows.appendExternalSources(root, allForDedupe, null, externalRoots) { dir, extRoot, only ->
                        allForDedupe.addAll(com.RobinNotBad.BiliClient.util.LocalCacheScanner.scan(dir, extRoot, only).videos)
                    }
                    collectedVideos.addAll(allForDedupe.filter { !it.externalRoot.isNullOrEmpty() })
                }
            }
            if (collectedVideos.isNotEmpty()) {
                for (v in collectedVideos) {
                    val entry = com.RobinNotBad.BiliClient.model.LocalPlaylistEntry.build(
                        v.title, v.pageList, v.videoFileList, v.danmakuFileList, v.cover
                    ) ?: continue
                    val first = entry.mediaAt(0) ?: continue
                    val subs = if (entry.pageCount() > 1) {
                        (0 until entry.pageCount()).mapNotNull { idx ->
                            val m = entry.mediaAt(idx) ?: return@mapNotNull null
                            com.RobinNotBad.BiliClient.player.audio.AudioTrack(
                                title = entry.pageNames.getOrElse(idx) { "P${idx + 1}" },
                                cover = entry.cover,
                                localAudioPath = m.audioFile.ifEmpty { m.videoFile },
                                localMediaDir = File(m.videoFile).parent ?: "",
                                localReadOnly = !v.externalRoot.isNullOrEmpty()
                            )
                        }
                    } else emptyList()
                    tracks.add(
                        com.RobinNotBad.BiliClient.player.audio.AudioTrack(
                            title = entry.title,
                            cover = entry.cover,
                            localAudioPath = first.audioFile.ifEmpty { first.videoFile },
                            localMediaDir = File(first.videoFile).parent ?: "",
                            localReadOnly = !v.externalRoot.isNullOrEmpty(),
                            subTracks = subs,
                            enterableLabel = if (subs.size > 1) getString(R.string.audio_enter_pages, subs.size) else "",
                            enterableKind = if (subs.size > 1) com.RobinNotBad.BiliClient.player.audio.AudioTrack.ENTERABLE_LOCAL_PAGES
                            else com.RobinNotBad.BiliClient.player.audio.AudioTrack.ENTERABLE_NONE
                        )
                    )
                }
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) onReady(tracks)
            }
        }
    }

    private fun confirmBatchDisband() {
        val virtualNames = rows.filter { it.isVirtual }.map { it.name }.toHashSet()
        val realNames = selectedNames.filter { it !in virtualNames }
        val count = realNames.size
        if (count == 0) return
        TerminalDialog.confirm(
            this,
            UiText.of("拆散文件夹"),
            UiText.fmt("确定拆散选中的 %1\$d 个文件夹吗？视频会移回未分类区域。", count),
            UiText.of("拆散")
        ) {
            performBatchDisband(realNames)
        }.show()
    }

    private fun performBatchDisband(names: List<String>) {
        if (names.isEmpty()) return
        folderTasks.execute {
            for (name in names) FolderManager.deleteFolder(name)
            CacheChangeSignal.markChanged()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                dataChanged = true
                exitSelectionMode()
                loadFolders()
                MsgUtil.showMsg(UiText.of("文件夹已拆散"))
            }
        }
    }

    // ===================== 返回 / 退出 =====================

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // 排序 / 多选态下按返回只退出该模式，不直接离开页面（拖到一半误按返回不该直接退出）
        if (sortMode) {
            exitSortMode()
            return
        }
        if (selectionMode) {
            exitSelectionMode()
            return
        }
        super.onBackPressed()
    }

    override fun finish() {
        // 文件夹层改过东西才让缓存页重扫：只是进来看看再退出去，没必要整表重绑一遍封面
        if (dataChanged) setResult(RESULT_OK)
        super.finish()
    }
}
