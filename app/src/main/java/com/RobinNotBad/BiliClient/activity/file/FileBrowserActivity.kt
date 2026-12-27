package com.RobinNotBad.BiliClient.activity.file

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.adapter.file.FileEntryAdapter
import com.RobinNotBad.BiliClient.adapter.file.FileRow
import com.RobinNotBad.BiliClient.listener.OnItemClickListener
import com.RobinNotBad.BiliClient.listener.OnItemLongClickListener
import com.RobinNotBad.BiliClient.ui.appearance.FontStyle
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FileBrowserPolicy
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import java.io.File

/**
 * 通用文件管理器：既能当「浏览」用，也能当「选择」用，一个页面两种模式。
 *
 * 浏览模式：「存储位置」一层列出内部存储根、应用专属目录、外置卡/OTG，点进去就是普通目录浏览。
 * 点到视频进播放器、点音频进音频播放（audio_only）、点图片进看图页；点到字体问一句要不要装成应用字体。
 *
 * 选择模式：只列某一类文件（字体 / 媒体），点中就把结果回给调用方。字体这类选择结果用
 * Uri.fromFile(file) 回传，调用方照旧用 contentResolver.openInputStream 读，
 * 所以设置页原来的安装链路一行都不用改。
 *
 * 选目录模式：只列目录，列表第一行是「选择这个文件夹」，点中把 dir.absolutePath 回给调用方。
 * 设置页的「缓存路径」「图片下载路径」用它——那两处存的是绝对路径字符串而不是 SAF URI
 * （见 FileUtil.getConfiguredVideoDownloadPath 那一套读法），所以这里回传的也得是路径。
 *
 * 为什么自己写而不是调系统的 DocumentsUI：Galaxy Watch 一类手表根本没有 DocumentsUI，
 * ACTION_GET_CONTENT 弹不出来（见 SettingGroupActivity 里「反馈 #272」那条注释），
 * 字体入口需要一个自带文件浏览的兜底页面。
 *
 * 权限：Android 11+ 读内部存储根与外置卡要「所有文件访问」。没给也不挡着用——先落在
 * 「存储位置」这一层，列表顶上给一条授权入口；手表 ROM 常打不开系统设置页，
 * FileUtil.requestStoragePermission 自带「此设备打不开」的兜底提示。Android 10 及以下首次进入会申请读存储权限。
 */
class FileBrowserActivity : BaseActivity() {

    private enum class Mode { BROWSE, PICK, PICK_DIR }

    private lateinit var pageName: TextView
    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyHint: TextView
    private lateinit var adapter: FileEntryAdapter

    private var mode = Mode.BROWSE
    private var filter = FileBrowserPolicy.Filter.ANY

    /** 页面标题（「文件管理器」/「选择字体文件」），进到子目录后顶栏换成目录名。 */
    private var pageTitle: String = ""

    /** 当前目录；null 表示停在「存储位置」这一层。 */
    private var currentDir: File? = null

    private var showHidden = false
    private var loading = false

    /** 上一次读目录是否抛了异常：失败态要跟「目录为空」区分开（权限被拒、外置卷掉线时用户要能判断并重试）。 */
    private var loadFailed = false

    /**
     * 每次加载自增。读目录在后台线程上跑，连点两次可能两个任务都在飞——
     * 只让最后一次的结果落到界面上，否则列表会停在先发后到的那个目录。
     */
    private var loadToken = 0

    /** onResume 每次都重读当前目录（权限可能刚给上、别的应用可能刚写了文件），首次跳过（onCreate 已读过）。 */
    private var resumedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_file_browser)

        mode = when (intent.getStringExtra(EXTRA_MODE)) {
            MODE_PICK -> Mode.PICK
            MODE_PICK_DIR -> Mode.PICK_DIR
            else -> Mode.BROWSE
        }
        filter = when (intent.getStringExtra(EXTRA_FILTER)) {
            FILTER_FONT -> FileBrowserPolicy.Filter.FONT
            FILTER_JSON -> FileBrowserPolicy.Filter.JSON
            FILTER_MEDIA -> FileBrowserPolicy.Filter.MEDIA
            else -> FileBrowserPolicy.Filter.ANY
        }
        pageTitle = intent.getStringExtra(EXTRA_TITLE) ?: defaultTitle()

        pageName = findViewById(R.id.pageName)
        recyclerView = findViewById(R.id.recyclerView)
        emptyHint = findViewById(R.id.empty_hint)

        adapter = FileEntryAdapter()
        adapter.onItemClickListener = OnItemClickListener { position -> open(adapter.rowAt(position)) }
        adapter.onItemLongClickListener = OnItemLongClickListener { position -> showEntryMenu(adapter.rowAt(position)) }
        recyclerView.layoutManager = CustomLinearManager(this)
        recyclerView.adapter = adapter

        val top = findViewById<View>(R.id.top)
        top.setOnClickListener { navigateUp() }
        // 隐藏文件开关、跳回存储位置、刷新这三件都不是高频操作，不占列表行，挂在顶栏长按上
        top.setOnLongClickListener {
            showPageMenu()
            true
        }

        pageName.text = pageTitle

        // Android 10 及以下没有「所有文件访问」这一说，读外部存储靠运行时权限
        // （判定统一走 FileUtil.hasReadStorage：Android 13+ 没有媒体权限，那里恒为 false，反馈 #485）
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && !FileUtil.hasReadStorage(this)) {
            FileUtil.requestStoragePermission(this)
        }

        load(startDir())
    }

    override fun onResume() {
        super.onResume()
        if (resumedOnce) load(currentDir) else resumedOnce = true
    }

    override fun onBackPressed() {
        // BaseActivity 的返回键受「禁用返回键」设置控制，覆写时必须先照它判一次
        if (SharedPreferencesUtil.getBoolean("back_disable", false)) return
        navigateUp()
    }

    // ---------------- 导航 ----------------

    /** 返回上一层；已经在「存储位置」这一层就关页面。 */
    private fun navigateUp() {
        val dir = currentDir
        if (dir == null) {
            finish()
            return
        }
        val parent = dir.parentFile
        if (parent == null || isNearRoot(parent) || isAppDataBoundary(dir)) {
            load(null)
            return
        }
        load(parent)
    }

    /**
     * 再往上一层就出了「能读的范围」：/storage/emulated、某个卷的 /Android 或 /Android/data。
     * 这些位置列出来只会是一张空表或读不到，不如直接回「存储位置」。
     */
    private fun isNearRoot(dir: File): Boolean {
        val path = dir.absolutePath
        val internalRoot = runCatching { Environment.getExternalStorageDirectory().absolutePath }.getOrNull()
        if (internalRoot != null && path == internalRoot) return true
        return path == "/storage" ||
            path == "/storage/emulated" ||
            path.endsWith("/Android") ||
            path.endsWith("/Android/data")
    }

    /** 应用专属目录再往上就是别的应用的数据目录（Android 11+ 读不到），别把用户扔进死路。 */
    private fun isAppDataBoundary(dir: File): Boolean {
        val appData = applicationInfo?.dataDir ?: return false
        if (appData.isEmpty() || !dir.absolutePath.startsWith(appData)) return false
        val parent = dir.parentFile ?: return true
        return !parent.absolutePath.startsWith(appData)
    }

    private fun defaultTitle(): String = getString(
        when {
            mode == Mode.PICK_DIR -> R.string.file_browser_pick_dir_title
            filter == FileBrowserPolicy.Filter.FONT -> R.string.file_browser_pick_font_title
            filter == FileBrowserPolicy.Filter.JSON -> R.string.file_browser_pick_json_title
            else -> R.string.file_browser_title
        }
    )

    // ---------------- 加载 ----------------

    /**
     * 没有「所有文件访问」时读内部存储根只会拿到空表，先在「存储位置」这一层落地，
     * 顺便把授权入口露出来。
     */
    private fun initialDir(): File? {
        if (needsAllFilesAccess()) return null
        return runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
    }

    /**
     * 选目录模式的落点：调用方给的当前路径（用户已经设置过的那个目录）读得到就直接进去，
     * 读不到再退回 [initialDir]。应用专属目录不受「所有文件访问」限制，所以这里能在没授权时也落到正确位置。
     */
    private fun startDir(): File? {
        if (mode != Mode.PICK_DIR) return initialDir()
        return FileBrowserPolicy.existingDir(intent.getStringExtra(EXTRA_START_PATH)) ?: initialDir()
    }

    private fun load(dir: File?) {
        val token = ++loadToken
        loading = true
        loadFailed = false
        updateEmptyHint()
        CenterThreadPool.run {
            var failed = false
            val rows = try {
                if (dir == null) rootRows() else dirRows(dir)
            } catch (e: Throwable) {
                Logu.e(TAG, "读目录失败：" + dir, e)
                failed = true
                ArrayList<FileRow>()
            }
            CenterThreadPool.runOnUiThread {
                if (isFinishing || token != loadToken) return@runOnUiThread
                currentDir = dir
                loading = false
                loadFailed = failed
                adapter.submit(rows)
                updateTitle()
                updateEmptyHint()
            }
        }
    }

    private fun updateTitle() {
        val dir = currentDir
        pageName.text = if (dir == null) {
            pageTitle
        } else {
            dir.name.ifEmpty { dir.absolutePath }
        }
    }

    private fun updateEmptyHint() {
        val count = adapter.itemCount
        when {
            loading && count == 0 -> {
                emptyHint.setText(R.string.file_browser_loading)
                emptyHint.isClickable = false
                emptyHint.setOnClickListener(null)
                emptyHint.visibility = View.VISIBLE
            }
            loadFailed && count == 0 -> {
                // 读目录失败必须跟「目录为空」长得不一样：权限被拒、外置卷掉线时用户要能判断并重试
                emptyHint.setText(R.string.file_browser_load_failed)
                emptyHint.isClickable = true
                emptyHint.setOnClickListener { load(currentDir) }
                emptyHint.visibility = View.VISIBLE
            }
            count == 0 -> {
                emptyHint.setText(R.string.file_browser_empty)
                emptyHint.isClickable = false
                emptyHint.setOnClickListener(null)
                emptyHint.visibility = View.VISIBLE
            }
            else -> {
                emptyHint.isClickable = false
                emptyHint.setOnClickListener(null)
                emptyHint.visibility = View.GONE
            }
        }
    }

    // ---------------- 行构造（后台线程调用） ----------------

    private class StorageRoot(val label: String, val dir: File)

    /** 「存储位置」这一层：授权入口 + 各个可浏览的根。 */
    private fun rootRows(): List<FileRow> {
        val rows = ArrayList<FileRow>()
        if (needsAllFilesAccess()) rows.add(permissionRow())
        for (root in storageRoots()) {
            rows.add(
                FileRow.Action(
                    title = root.label,
                    subtitle = root.dir.absolutePath,
                    iconRes = R.drawable.icon_file_folder,
                    onClick = { load(root.dir) }
                )
            )
        }
        return rows
    }

    private fun storageRoots(): List<StorageRoot> {
        val roots = ArrayList<StorageRoot>()
        val seen = HashSet<String>()
        fun add(label: String, dir: File?) {
            if (dir == null) return
            val path = dir.absolutePath
            if (path.isEmpty() || !seen.add(path)) return
            roots.add(StorageRoot(label, dir))
        }

        add(getString(R.string.file_browser_root_internal), runCatching { Environment.getExternalStorageDirectory() }.getOrNull())
        add(getString(R.string.file_browser_root_app_external), getExternalFilesDir(null))
        add(getString(R.string.file_browser_root_app_internal), filesDir)

        // 外置卡 / OTG：getExternalFilesDirs 每个卷给一个应用专属目录，
        // 卷根就是路径里 /Android/ 之前那一截，不必再猜 /storage/XXXX-XXXX 的命名
        val internalRoot = runCatching { Environment.getExternalStorageDirectory().absolutePath }.getOrNull()
        runCatching { getExternalFilesDirs(null) }.getOrNull()?.forEach { dir ->
            val path = dir?.absolutePath ?: return@forEach
            val marker = path.indexOf("/Android/")
            if (marker <= 0) return@forEach
            val rootPath = path.substring(0, marker)
            if (rootPath == internalRoot) return@forEach
            add(getString(R.string.file_browser_root_removable, File(rootPath).name), File(rootPath))
        }
        return roots
    }

    private fun dirRows(dir: File): List<FileRow> {
        val rows = ArrayList<FileRow>()
        // 选目录模式：确认按钮就是列表第一行——手表屏幕只有 300px 高，别让用户滚到目录末尾再找它。
        // 紧接着是「手动输入路径」「恢复默认路径」两个入口：手写那条路在设置页已经撤了（26.12.09），
        // 但老用户改路径、或者在选目录页里想直接贴一段路径时，只剩这一页能用，所以留在这里。
        if (mode == Mode.PICK_DIR) {
            rows.add(pickCurrentRow(dir))
            rows.add(pickManualRow(dir))
            if (!intent.getBooleanExtra(EXTRA_NO_RESET, false)) rows.add(pickResetRow())
        }
        if (needsAllFilesAccess()) rows.add(permissionRow())

        val children = dir.listFiles()
        if (children == null) {
            rows.add(unreadableRow())
            return rows
        }

        val entries = ArrayList<FileRow>()
        val shown = children.filter { showHidden || !FileBrowserPolicy.isHidden(it) }
            .filter { if (mode == Mode.PICK_DIR) it.isDirectory else matchesFilter(it) }
        for (file in FileBrowserPolicy.sortFiles(shown)) {
            val kind = FileBrowserPolicy.kindOf(file)
            entries.add(
                FileRow.Entry(
                    file = file,
                    kind = kind,
                    title = file.name,
                    subtitle = subtitleOf(file, kind),
                    iconRes = iconOf(kind)
                )
            )
        }
        rows.addAll(entries)
        return rows
    }

    /** 选择模式只留目标类型，但目录一律放行——用户得能一路点进去找文件。 */
    private fun matchesFilter(file: File): Boolean {
        val kind = FileBrowserPolicy.kindOf(file)
        if (kind == FileBrowserPolicy.Kind.DIRECTORY) return true
        return FileBrowserPolicy.matches(kind, filter)
    }

    private fun subtitleOf(file: File, kind: FileBrowserPolicy.Kind): String {
        return if (kind == FileBrowserPolicy.Kind.DIRECTORY) {
            getString(R.string.file_browser_kind_folder)
        } else {
            FileBrowserPolicy.formatSize(file.length())
        }
    }

    private fun iconOf(kind: FileBrowserPolicy.Kind): Int {
        return when (kind) {
            FileBrowserPolicy.Kind.DIRECTORY -> R.drawable.icon_file_folder
            FileBrowserPolicy.Kind.FONT -> R.drawable.icon_file_font
            FileBrowserPolicy.Kind.JSON -> R.drawable.icon_file_unknown
            FileBrowserPolicy.Kind.VIDEO -> R.drawable.icon_file_video
            FileBrowserPolicy.Kind.AUDIO -> R.drawable.icon_music_note
            FileBrowserPolicy.Kind.IMAGE -> R.drawable.icon_file_image
            FileBrowserPolicy.Kind.OTHER -> R.drawable.icon_file_unknown
        }
    }

    private fun permissionRow(): FileRow.Action {
        return FileRow.Action(
            title = getString(R.string.file_browser_permission_title),
            subtitle = getString(R.string.file_browser_permission_desc),
            iconRes = R.drawable.icon_warning,
            onClick = { FileUtil.requestStoragePermission(this) }
        )
    }

    /** 选目录模式列表第一行：把当前目录作为结果交回去。 */
    private fun pickCurrentRow(dir: File): FileRow.Action {
        return FileRow.Action(
            title = getString(R.string.file_browser_menu_pick_dir),
            subtitle = dir.absolutePath,
            iconRes = R.drawable.icon_file_folder,
            onClick = { pickDirResult(dir) }
        )
    }

    /** 选目录模式第二行：手写一个完整路径。 */
    private fun pickManualRow(dir: File): FileRow.Action {
        return FileRow.Action(
            title = getString(R.string.file_browser_pick_manual),
            subtitle = getString(R.string.file_browser_pick_manual_desc),
            iconRes = R.drawable.icon_setting_key,
            onClick = { askManualPath(dir) }
        )
    }

    /**
     * 手写路径：初值给当前目录，用户可以整段改掉。
     *
     * 这一页只判「像不像绝对路径」——目录存不存在、写不写得进去交给调用方
     * （[FileUtil.canWriteDirectory] 会顺手把目录建出来），这里不替它下结论。
     */
    private fun askManualPath(dir: File) {
        TerminalDialog.input(
            this,
            getString(R.string.file_browser_pick_manual),
            getString(R.string.file_browser_pick_manual_hint),
            initialText = dir.absolutePath,
            confirmText = getString(R.string.file_browser_pick_manual_confirm)
        ) { text ->
            val target = File(text.trim())
            if (!target.isAbsolute) {
                MsgUtil.showMsg(getString(R.string.msg_storage_path_not_absolute))
                return@input
            }
            pickDirResult(target)
        }.show()
    }

    /**
     * 选目录模式第三行：只说「用默认目录」，具体默认值由调用方按设置项算——
     * 缓存路径与图片下载路径的默认目录不一样，这一页不该知道那套规则。
     */
    private fun pickResetRow(): FileRow.Action {
        return FileRow.Action(
            title = getString(R.string.file_browser_pick_reset),
            subtitle = getString(R.string.file_browser_pick_reset_desc),
            iconRes = R.drawable.icon_setting_reset,
            onClick = { pickDefaultResult() }
        )
    }

    private fun unreadableRow(): FileRow.Action {
        return FileRow.Action(
            title = getString(R.string.file_browser_unreadable),
            subtitle = getString(R.string.file_browser_unreadable_desc),
            iconRes = R.drawable.icon_warning,
            onClick = { FileUtil.requestStoragePermission(this) }
        )
    }

    private fun needsAllFilesAccess(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()
    }

    // ---------------- 点击 ----------------

    private fun open(row: FileRow?) {
        when (row) {
            null -> return
            is FileRow.Action -> row.onClick()
            is FileRow.Entry -> openEntry(row)
        }
    }

    private fun openEntry(entry: FileRow.Entry) {
        when (entry.kind) {
            FileBrowserPolicy.Kind.DIRECTORY -> load(entry.file)
            // 选择模式下点字体就是选它；浏览模式下多问一句要不要装
            FileBrowserPolicy.Kind.FONT -> if (mode == Mode.PICK) pickResult(entry.file) else askInstallFont(entry.file)
            FileBrowserPolicy.Kind.JSON -> if (mode == Mode.PICK) pickResult(entry.file) else showFileInfo(entry.file)
            FileBrowserPolicy.Kind.VIDEO -> play(entry.file, audioOnly = false)
            FileBrowserPolicy.Kind.AUDIO -> play(entry.file, audioOnly = true)
            FileBrowserPolicy.Kind.IMAGE -> openImage(entry.file)
            FileBrowserPolicy.Kind.OTHER -> showFileInfo(entry.file)
        }
    }

    private fun pickResult(file: File) {
        setResult(RESULT_OK, Intent().setData(Uri.fromFile(file)))
        finish()
    }

    /**
     * 选目录的结果同时放进 data(Uri)（照 file:// 的惯例）和 [EXTRA_RESULT_PATH]（字符串）。
     * 调用方要的是路径原文，直接读 extra 就行，不用再拆 Uri。
     */
    private fun pickDirResult(dir: File) {
        setResult(
            RESULT_OK,
            Intent().setData(Uri.fromFile(dir)).putExtra(EXTRA_RESULT_PATH, dir.absolutePath)
        )
        finish()
    }

    /** 「恢复默认路径」的结果：不带路径，只有一个标记，让调用方自己回到默认目录。 */
    private fun pickDefaultResult() {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT_DEFAULT, true))
        finish()
    }

    private fun askInstallFont(file: File) {
        TerminalDialog.confirm(
            this,
            getString(R.string.file_browser_install_font_title),
            getString(R.string.file_browser_install_font_message, file.name),
            confirmText = getString(R.string.file_browser_install_font_confirm),
            confirmIsDanger = false
        ) { installFont(file) }.show()
    }

    private fun installFont(file: File) {
        CenterThreadPool.run {
            // 校验（魔数、体积上限）与落盘都由 FontStyle 负责，这里只负责把结果说给用户
            val error = FontStyle.install(this, file)
            runOnUiThread {
                if (error != null) {
                    MsgUtil.showMsg(getString(R.string.msg_font_apply_failed, error))
                } else {
                    MsgUtil.showMsg(getString(R.string.file_browser_install_font_done))
                    // 字体在主题里应用，换字体要重建界面才看得到效果
                    recreate()
                }
            }
        }
    }

    private fun play(file: File, audioOnly: Boolean) {
        val intent = Intent(this, PlayerActivity::class.java)
            .putExtra("url", file.absolutePath)
            .putExtra("title", file.name)
            .putExtra("danmaku", "")
        if (audioOnly) intent.putExtra("audio_only", true)
        try {
            startActivity(intent)
        } catch (e: Throwable) {
            Logu.e(TAG, "调起播放器失败：" + file.absolutePath, e)
            MsgUtil.showMsg(getString(R.string.file_browser_play_failed))
        }
    }

    private fun openImage(file: File) {
        val intent = Intent(this, ImageViewerActivity::class.java)
            .putStringArrayListExtra("imageList", arrayListOf(file.absolutePath))
        try {
            startActivity(intent)
        } catch (e: Throwable) {
            Logu.e(TAG, "调起看图页失败：" + file.absolutePath, e)
            MsgUtil.showMsg(getString(R.string.file_browser_play_failed))
        }
    }

    private fun showFileInfo(file: File) {
        val size = if (file.isDirectory) {
            getString(R.string.file_browser_kind_folder)
        } else {
            FileBrowserPolicy.formatSize(file.length())
        }
        TerminalDialog.alert(
            this,
            getString(R.string.file_browser_info_title),
            getString(R.string.file_browser_info_message, file.absolutePath, size)
        ).show()
    }

    // ---------------- 菜单 ----------------

    private fun showEntryMenu(row: FileRow?) {
        if (row !is FileRow.Entry) return
        val items = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()

        if (mode == Mode.PICK && FileBrowserPolicy.matches(row.kind, filter)) {
            items.add(getString(R.string.file_browser_menu_pick))
            actions.add { pickResult(row.file) }
        }
        if (mode == Mode.PICK_DIR && row.kind == FileBrowserPolicy.Kind.DIRECTORY) {
            items.add(getString(R.string.file_browser_menu_pick_dir))
            actions.add { pickDirResult(row.file) }
        }
        if (row.kind == FileBrowserPolicy.Kind.FONT) {
            items.add(getString(R.string.file_browser_menu_install_font))
            actions.add { askInstallFont(row.file) }
        }
        items.add(getString(R.string.file_browser_menu_info))
        actions.add { showFileInfo(row.file) }

        TerminalDialog.menu(this, row.title, items) { index ->
            actions.getOrNull(index)?.invoke()
        }.show()
    }

    private fun showPageMenu() {
        val items = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()

        items.add(
            getString(
                if (showHidden) R.string.file_browser_menu_hide_hidden else R.string.file_browser_menu_show_hidden
            )
        )
        actions.add {
            showHidden = !showHidden
            load(currentDir)
        }
        // 新建文件夹只在选目录模式下给：停在「存储位置」这一层时没有落点，不给这条
        if (mode == Mode.PICK_DIR && currentDir != null) {
            items.add(getString(R.string.file_browser_menu_new_folder))
            actions.add { createFolder() }
        }
        items.add(getString(R.string.file_browser_menu_roots))
        actions.add { load(null) }
        items.add(getString(R.string.file_browser_menu_refresh))
        actions.add { load(currentDir) }

        TerminalDialog.menu(this, null, items) { index ->
            actions.getOrNull(index)?.invoke()
        }.show()
    }

    /** 在当前目录下建一个空文件夹，建完留在原地刷新，用户接着点进去选它。 */
    private fun createFolder() {
        val dir = currentDir ?: return
        TerminalDialog.input(
            this,
            getString(R.string.file_browser_new_folder_title),
            getString(R.string.file_browser_new_folder_hint),
            confirmText = getString(R.string.file_browser_new_folder_confirm)
        ) { name ->
            // 名字里带分隔符或写成 . / .. 会建到当前目录外面去，直接拒掉
            if (name.any { it == '/' || it == '\\' } || name == "." || name == "..") {
                MsgUtil.showMsg(getString(R.string.file_browser_new_folder_failed, name))
                return@input
            }
            CenterThreadPool.run {
                val target = File(dir, name)
                val ok = runCatching { target.mkdir() || target.isDirectory }.getOrDefault(false)
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    if (ok) {
                        load(dir)
                    } else {
                        MsgUtil.showMsg(getString(R.string.file_browser_new_folder_failed, name))
                    }
                }
            }
        }.show()
    }

    companion object {
        private const val TAG = "FileBrowserActivity"

        private const val EXTRA_MODE = "mode"
        private const val EXTRA_FILTER = "filter"
        private const val EXTRA_TITLE = "title"
        private const val MODE_PICK = "pick"
        private const val MODE_PICK_DIR = "pick_dir"
        private const val FILTER_FONT = "font"
        private const val FILTER_JSON = "json"
        private const val FILTER_MEDIA = "media"
        private const val EXTRA_START_PATH = "start_path"
        private const val EXTRA_NO_RESET = "no_reset"

        /** 选目录结果里的路径原文（同一份也在 data(Uri) 里给了 file:// 形式）。 */
        const val EXTRA_RESULT_PATH = "picked_path"

        /** 选目录页里点了「恢复默认路径」：为 true 时没有路径，调用方把该项交回默认目录。 */
        const val EXTRA_RESULT_DEFAULT = "picked_default"

        /** 设置页那条入口：纯浏览。 */
        fun browse(context: Context): Intent = Intent(context, FileBrowserActivity::class.java)

        /**
         * 字体选择入口。结果是一个指向所选文件的 file:// Uri，
         * 用 ActivityResultContracts.StartActivityForResult 接回来即可，与原来接
         * ACTION_GET_CONTENT 的代码完全一致。
         */
        fun pickFont(context: Context): Intent = Intent(context, FileBrowserActivity::class.java)
            .putExtra(EXTRA_MODE, MODE_PICK)
            .putExtra(EXTRA_FILTER, FILTER_FONT)
            .putExtra(EXTRA_TITLE, context.getString(R.string.file_browser_pick_font_title))

        /** JSON 文件选择入口（用于特殊登录导入凭据 JSON），结果是 file:// Uri。 */
        fun pickJson(context: Context): Intent = Intent(context, FileBrowserActivity::class.java)
            .putExtra(EXTRA_MODE, MODE_PICK)
            .putExtra(EXTRA_FILTER, FILTER_JSON)
            .putExtra(EXTRA_TITLE, context.getString(R.string.file_browser_pick_json_title))

        /**
         * 选目录入口（设置页的缓存路径 / 图片下载路径用它）。
         * 结果取 [EXTRA_RESULT_PATH] 是绝对路径字符串，与那两处设置项原来的存法一致。
         *
         * @param startPath 首屏落点，一般传当前设置里的那个路径；读不到就退回「存储位置」那一层
         */
        fun pickDirectory(context: Context, startPath: String? = null): Intent =
            Intent(context, FileBrowserActivity::class.java)
                .putExtra(EXTRA_MODE, MODE_PICK_DIR)
                .putExtra(EXTRA_START_PATH, startPath)
                .putExtra(EXTRA_TITLE, context.getString(R.string.file_browser_pick_dir_title))

        /** 导出文件只选实际目录，不提供“恢复默认设置”动作。 */
        fun pickExportDirectory(context: Context, startPath: String): Intent =
            pickDirectory(context, startPath)
                .putExtra(EXTRA_NO_RESET, true)
                .putExtra(EXTRA_TITLE, context.getString(R.string.settings_transfer_export_directory))

        /** 媒体选择入口（给以后「导入本地媒体」这类功能留的），选中的同样是 file:// Uri。 */
        fun pickMedia(context: Context): Intent = Intent(context, FileBrowserActivity::class.java)
            .putExtra(EXTRA_MODE, MODE_PICK)
            .putExtra(EXTRA_FILTER, FILTER_MEDIA)
            .putExtra(EXTRA_TITLE, context.getString(R.string.file_browser_pick_media_title))
    }
}
