package com.RobinNotBad.BiliClient.activity.settings

import android.Manifest
import android.content.Intent
import android.graphics.PorterDuff
import android.graphics.drawable.LayerDrawable
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.RobinNotBad.BiliClient.BuildConfig
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.file.FileBrowserActivity
import com.RobinNotBad.BiliClient.model.UpdateConfig
import com.RobinNotBad.BiliClient.util.ApkDownloadStore
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UpdateChannel
import com.RobinNotBad.BiliClient.util.UpdateManager
import com.RobinNotBad.BiliClient.util.WeiseMarket
import com.RobinNotBad.BiliClient.util.view.WatchChrome
import java.io.File

class UpdateActivity : BaseActivity() {

    private companion object {
        const val TAG = "微思下载"
    }

    private lateinit var tipTitle: TextView
    private lateinit var versionNameText: TextView
    private lateinit var contentText: TextView
    private lateinit var buttonContainer: View
    private lateinit var progressContainer: View
    private lateinit var loadingOverlay: View
    private lateinit var loadingText: TextView
    private lateinit var downloadProgress: ProgressBar
    private lateinit var progressText: TextView
    private lateinit var cancelBtn: View
    private lateinit var downloadBtn: View
    private lateinit var cancelDownloadBtn: View
    private lateinit var retryBtn: View
    private lateinit var descScroll: View
    private lateinit var weseeBtn: View
    private lateinit var saveBtn: View

    private var updateConfig: UpdateConfig? = null
    private var isDownloading: Boolean = false
    private var downloadFinished: Boolean = false
    private var downloadedFile: File? = null

    /** 26.12.13：最近一次长按选过的保存目录；下次打开文件选择器从这里起，省得每次从头翻。 */
    private var lastChosenDir: File? = null

    /** 「只保存」时 downloadApk 顺手另存到 Download 的路径；为空说明那份没存成。 */
    private var savedPath: String? = null

    /** 正在把缓存包复制到用户选的目录，避免连点两次并行写同一个文件。 */
    private var isSaving: Boolean = false

    /**
     * 26.12.13：失败后点「重试下载」要按**上次那次**的意图重来——从「保存」起头的不能变成直接安装。
     * 两个值都在 [startDownload] 入口刷新，内测模式重解析地址时也会带过去。
     */
    private var retryOnlySave: Boolean = false
    private var retryTargetDir: File? = null

    /**
     * Android 9 及以下的存储权限申请（26.11.18：更新包另存到 Download 需要它）。
     *
     * 拿到与否都不改变下载流程——没给只是那份拷贝不落 Download，缓存里照旧、安装照旧（见 [ApkDownloadStore]）。
     */
    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) Logu.i(TAG, "未授予存储权限，本次不另存到 Download")
        }

    /**
     * 长按「保存到下载文件夹」→ 应用内文件选择器（[FileBrowserActivity] 的选目录模式）。
     *
     * 结果两种：带 [FileBrowserActivity.EXTRA_RESULT_PATH] 的是用户选的目录；
     * 带 [FileBrowserActivity.EXTRA_RESULT_DEFAULT] 的是「恢复默认路径」，按存系统 Download 处理。
     */
    private val folderPickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            if (data.getBooleanExtra(FileBrowserActivity.EXTRA_RESULT_DEFAULT, false)) {
                Logu.i(TAG, "选择器回了「恢复默认路径」，按存系统 Download 处理")
                saveCachedOrDownload(null)
                return@registerForActivityResult
            }
            val path = data.getStringExtra(FileBrowserActivity.EXTRA_RESULT_PATH)
            val dir = path?.trim().orEmpty().takeIf { it.isNotEmpty() }?.let { File(it) }
            if (dir == null) {
                Logu.i(TAG, "选择器没有回路径，视为取消")
                return@registerForActivityResult
            }
            lastChosenDir = dir
            Logu.i(TAG, "选定保存目录：" + dir.absolutePath)
            saveCachedOrDownload(dir)
        }

    /** 可选更新口令模式。 */
    private var betaCode: String? = null

    @SuppressLint("SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_update)

        tipTitle = findViewById(R.id.tip_title)
        versionNameText = findViewById(R.id.version_name)
        contentText = findViewById(R.id.content)
        buttonContainer = findViewById(R.id.button_container)
        progressContainer = findViewById(R.id.progress_container)
        loadingOverlay = findViewById(R.id.loading_overlay)
        loadingText = findViewById(R.id.loading_text)
        downloadProgress = findViewById(R.id.download_progress)
        // progress_horizontal 的进度层写死 @color/pink：只给进度层着主题主色，底槽不动
        (downloadProgress.progressDrawable?.mutate() as? LayerDrawable)
            ?.findDrawableByLayerId(android.R.id.progress)
            // 用 colorFilter 而非 DrawableCompat.wrap：API < 23 上 wrap 会返回新包装对象，改不到层里的原件
            ?.setColorFilter(ColorScheme.PRIMARY, PorterDuff.Mode.SRC_IN)
        progressText = findViewById(R.id.progress_text)
        cancelBtn = findViewById(R.id.cancel_btn)
        downloadBtn = findViewById(R.id.download_btn)
        cancelDownloadBtn = findViewById(R.id.cancel_download_btn)
        retryBtn = findViewById(R.id.retry_btn)
        descScroll = findViewById(R.id.desc_scroll)
        weseeBtn = findViewById(R.id.wesee_btn)
        saveBtn = findViewById(R.id.save_btn)
        val round = RoundScreenCompat.isRoundModeEnabled(this)
        if (WatchChrome.isTight(this) || round) {
            // 更新页底部是通栏 MaterialButton：大字号下长文案会省略或顶出圆弦，
            // 紧屏/圆屏按与其他页相同的 1.25 倍封顶并按按钮宽度自动缩字。
            listOf(cancelBtn, downloadBtn, saveBtn, cancelDownloadBtn, retryBtn).forEach { button ->
                (button as? TextView)?.let {
                    WatchChrome.capText(it)
                    WatchChrome.fitSingleLine(it)
                }
            }
        }
        if (round) {
            // 圆弦在屏幕下缘收得最快：除了抬高底部 margin，再做圆屏水平内缩，
            // 让「取消 / 下载」两枚半宽按钮的文字角落也严格落在圆内。
            listOf(buttonContainer, progressContainer).forEach { container ->
                val params = container.layoutParams as android.view.ViewGroup.MarginLayoutParams
                params.bottomMargin = (24f * resources.displayMetrics.density).toInt()
                container.layoutParams = params
                com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar.inset(this, container)
            }
            // RoundBottomBar.inset 只扫描直接子 TextView，两行容器里的 cancel_btn/download_btn
            // 必须对其直接父容器 button_row 再算一次弦内缩。
            com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar.inset(this, findViewById(R.id.button_row))
        }

        cancelBtn.setOnClickListener { finish() }
        // 26.12.13：「只保存」下完一版后这个按钮变成「立即安装」——包已经验过签，直接装，不必重下几十兆
        downloadBtn.setOnClickListener {
            val cached = downloadedFile
            if (downloadFinished && cached != null && cached.exists()) {
                installApk(cached)
            } else {
                startDownload()
            }
        }
        cancelDownloadBtn.setOnClickListener {
            UpdateManager.cancelDownload()
            isDownloading = false
            if (updateConfig?.isForceUpdate == true) {
                showUpdateInfo()
            } else {
                finish()
            }
        }
        retryBtn.setOnClickListener {
            // 内测模式下重试要重新解析：分享站的下载地址带签名/时间窗，旧地址可能已经失效
            if (betaCode != null) {
                resolveBeta(retry = true)
            } else {
                startDownload(retryOnlySave, retryTargetDir)
            }
        }

        // 26.12.13：点＝下完只保存到系统 Download；长按＝用应用内文件选择器换个保存位置
        saveBtn.setOnClickListener { saveCachedOrDownload(null) }
        saveBtn.setOnLongClickListener {
            if (isDownloading) {
                // 下载中换目录没有意义：包还没下完，这次下载的保存目标在点「保存」时就定了
                return@setOnLongClickListener true
            }
            try {
                folderPickerLauncher.launch(FileBrowserActivity.pickDirectory(this, pickerStartPath()))
            } catch (e: Exception) {
                Logu.w(TAG, "打开文件选择器失败：" + e.message)
                MsgUtil.showMsg(getString(R.string.msg_update_save_picker_failed))
            }
            true
        }

        findViewById<View>(R.id.top).setOnClickListener { onBackPressed() }

        val hasConfig = intent.getBooleanExtra("has_config", false)
        val betaCodeExtra = intent.getStringExtra("beta_code")

        when {
            !betaCodeExtra.isNullOrBlank() -> {
                betaCode = betaCodeExtra
                // 内测包与普通更新包共用同一个缓存文件，先清掉可能残留的旧包，
                // 否则 Range 续传会把两份不同的 APK 拼在一起
                UpdateManager.deleteOldApkFile()
                resolveBeta()
            }

            hasConfig -> {
                val versionCode = intent.getIntExtra("version_code", 0)
                val versionName = intent.getStringExtra("version_name")
                val description = intent.getStringExtra("description")
                val downloadUrl = intent.getStringExtra("download_url")
                val forceUpdate = intent.getBooleanExtra("force_update", false)

                updateConfig = UpdateConfig(versionCode, versionName, description, downloadUrl, forceUpdate)
                showUpdateInfo()
            }

            else -> {
                showLoading(true)
                checkUpdate()
            }
        }
    }

    /** 可选口令模式：解析后展示操作选项或文本，只有重试才继续上一次下载。 */
    private fun resolveBeta(retry: Boolean = false) {
        val code = betaCode ?: return
        showLoading(true, OptionalFeatures.optionalBetaCheckingText(this))
        val handled = OptionalFeatures.resolveOptionalBetaShare(
            this,
            code,
            object : OptionalFeatures.OptionalBetaShareCallback {
                override fun onApk(
                    title: String,
                    versionLine: String,
                    desc: String,
                    fileName: String,
                    downloadUrl: String
                ) {
                    showLoading(false)
                    if (isFinishing || isDestroyed) return
                    updateConfig = UpdateConfig(0, fileName, null, downloadUrl, false)
                    showBetaInfo(title, versionLine, desc)
                    if (retry) startDownload(retryOnlySave, retryTargetDir)
                }

                override fun onText(title: String, loadingText: String, downloadUrl: String) {
                    showLoading(false)
                    if (isFinishing || isDestroyed) return
                    openBetaText(title, loadingText, downloadUrl)
                }

                override fun onError(message: String) {
                    showLoading(false)
                    MsgUtil.showMsg(message)
                    finish()
                }
            }
        )
        if (!handled) {
            showLoading(false)
            finish()
        }
    }

    private fun openBetaText(title: String, loadingText: String, downloadUrl: String) {
        showLoading(true, loadingText)
        val handled = OptionalFeatures.downloadOptionalBetaText(
            downloadUrl,
            object : OptionalFeatures.OptionalTextCallback {
                override fun onText(text: String) {
                    if (isFinishing || isDestroyed) return
                    showLoading(false)
                    MsgUtil.showText(title, text)
                    finish()
                }

                override fun onError(message: String) {
                    showLoading(false)
                    MsgUtil.showMsg(message)
                    finish()
                }
            }
        )
        if (!handled) {
            showLoading(false)
            finish()
        }
    }

    @SuppressLint("SetTextI18n")
    private fun showBetaInfo(title: String, versionLine: String, desc: String) {
        tipTitle.text = title
        versionNameText.text = versionLine
        contentText.text = desc

        findViewById<TextView>(R.id.pageName).apply {
            setText(R.string.btn_exit)
            // 圆屏顶栏默认居中，让退出按钮靠安全区域左侧，避免贴到圆弧外。
            if (maxWidth in 1 until Int.MAX_VALUE) minWidth = maxWidth
            gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
        }
        descScroll.visibility = View.VISIBLE
        buttonContainer.visibility = View.VISIBLE
        progressContainer.visibility = View.GONE
        cancelBtn.visibility = View.GONE
        downloadBtn.visibility = View.VISIBLE
        (downloadBtn as TextView).setText(R.string.btn_download)
        (downloadBtn.layoutParams as android.view.ViewGroup.MarginLayoutParams).marginStart = 0
        saveBtn.visibility = View.VISIBLE
    }

    private fun showLoading(show: Boolean, text: String? = null) {
        loadingOverlay.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            loadingText.text = text ?: getString(R.string.text_update_checking)
        }
    }

    private fun checkUpdate() {
        UpdateManager.checkUpdate(
            { config ->
                showLoading(false)
                if (UpdateManager.hasUpdate(config)) {
                    updateConfig = config
                    showUpdateInfo()
                } else {
                    // 26.11.21（反馈 #237）：已是最新时不再「弹一句就关页」。
                    // 用户特意点了「检查更新」却只看到一闪而过的提示、页面自己关掉，
                    // 会以为点错了或检查没跑；改成留在本页展示**当前版本**的更新说明。
                    showLatestInfo()
                }
                kotlin.Unit
            },
            { error ->
                showLoading(false)
                MsgUtil.showMsg(getString(R.string.text_update_check_failed, error))
                finish()
                kotlin.Unit
            }
        )
    }

    /**
     * 「已是最新」时的页面形态（26.11.21，反馈 #237）。
     *
     * 和 [showUpdateInfo] 共用同一套控件，只把动作从「下载」换成「返回」：
     * 标题带上通道名（三通道下「已是最新」本身有歧义，不写通道用户会以为检查坏了），
     * 正文放本机更新日志里**当前版本**那一段，来源与更新日志页一致（见 [UpdateHistoryActivity]）。
     */
    @SuppressLint("SetTextI18n")
    private fun showLatestInfo() {
        tipTitle.text = getString(
            R.string.text_update_latest_channel,
            getString(UpdateChannel.nameRes(UpdateManager.currentChannel()))
        )
        versionNameText.text =
            getString(R.string.text_update_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        contentText.text = currentVersionLog()

        descScroll.visibility = View.VISIBLE
        buttonContainer.visibility = View.VISIBLE
        progressContainer.visibility = View.GONE
        downloadBtn.visibility = View.GONE
        retryBtn.visibility = View.GONE
        cancelDownloadBtn.visibility = View.GONE
        weseeBtn.visibility = View.GONE
        saveBtn.visibility = View.GONE
        (cancelBtn as TextView).text = getString(R.string.btn_update_latest_close)
        cancelBtn.setOnClickListener { finish() }
    }

    /**
     * 本机更新日志里**当前版本**那一段的正文；取不到时给一句兜底文案。
     *
     * 数据源是 strings.xml 的 `update_log_current`（首行是「【26.11.18 本次更新】」这类标题），
     * 解析复用 [UpdateHistoryActivity.parseVersions]，不另写一份规则。
     */
    private fun currentVersionLog(): String {
        val versions = UpdateHistoryActivity.parseVersions(
            resources.getStringArray(R.array.update_log_current),
            emptyArray()
        )
        val lines = versions.firstOrNull()?.lines.orEmpty().filter { it.isNotBlank() }
        return if (lines.isEmpty()) getString(R.string.text_update_no_log) else lines.joinToString("\n")
    }

    @SuppressLint("SetTextI18n")
    private fun showUpdateInfo() {
        tipTitle.text = getString(R.string.text_new_version_released)
        versionNameText.text = getString(R.string.text_update_version, updateConfig!!.versionName, updateConfig!!.versionCode)
        contentText.text = updateConfig!!.description

        SharedPreferencesUtil.putInt("update_last_new_version", updateConfig!!.versionCode)

        descScroll.visibility = View.VISIBLE
        buttonContainer.visibility = View.VISIBLE
        progressContainer.visibility = View.GONE
        // 26.12.13：强制更新只留「下载更新 / 退出应用」，不提供「只保存」这条岔路
        saveBtn.visibility = if (updateConfig!!.isForceUpdate) View.GONE else View.VISIBLE
        downloadBtn.visibility = View.VISIBLE
        (downloadBtn as TextView).text = getString(R.string.btn_download_update)

        if (updateConfig!!.isForceUpdate) {
            (cancelBtn as TextView).text = getString(R.string.btn_exit_app)
            cancelBtn.setOnClickListener { exitApp() }
        } else {
            (cancelBtn as TextView).text = getString(R.string.btn_cancel)
            cancelBtn.setOnClickListener { finish() }
        }

        // 26.11.16：去微思下载只有在「商店版本号 == 本次检测到的版本号」且剪贴板可写时才露出来，
        // 校验要走一次网络，放在后台，这里只是发个探查
        setupWeiseDownload()
    }

    /**
     * 「去微思下载」（26.11.16，仅共存版）。
     *
     * 两个条件都成立才显示按钮：
     * 1. 微思商店那条应用的 versionCode（接口里的 `verid`）与本次检测到的更新版本号**完全一致**——
     *    商店上的包是人手动传的，落后一版时点进去会把用户「更新」回旧版本，比不给按钮更糟；
     * 2. 剪贴板可写——这个按钮的约定动作是「复制链接 + 跳商店」，写不进去就不显示。
     *
     * 查版本号是网络请求，放后台；写剪贴板必须在主线程，所以分两段切回来。
     */
    private fun setupWeiseDownload() {
        weseeBtn.visibility = View.GONE
        if (!BuildConfig.COEXIST) return
        val config = updateConfig ?: return
        val targetVersion = config.versionCode
        if (targetVersion <= 0) return
        CenterThreadPool.run {
            val verid = WeiseMarket.fetchVerid()
            if (!WeiseMarket.versionMatches(verid, targetVersion)) {
                Logu.i(TAG, "商店版本 $verid 与更新版本 $targetVersion 不一致，不显示去微思下载")
                return@run
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (weseeBtn.visibility == View.VISIBLE) return@runOnUiThread
                // 能不能写剪贴板只能试着写一次（部分 ROM 会静默失败），顺便就把链接放进去了
                if (!WeiseMarket.copyPageUrl(this)) {
                    Logu.w(TAG, "剪贴板不可写，不显示去微思下载")
                    return@runOnUiThread
                }
                weseeBtn.visibility = View.VISIBLE
                weseeBtn.setOnClickListener { openWeise() }
            }
        }
    }

    /**
     * 把商店链接再写一遍剪贴板（防被别处覆盖），然后打开微思商店。
     *
     * 商店**没有**注册 apk.wysteam.cn 的 VIEW 过滤器（26.11.16 实测只落到浏览器），
     * 所以这里按包名显式启动；没有商店或系统拒绝启动时，退回浏览器。
     */
    private fun openWeise() {
        val copied = WeiseMarket.copyPageUrl(this)
        // 装了商店就以商店为准；包损坏、启动被系统拒绝或没有商店，均退浏览器。
        val marketStarted = try {
            WeiseMarket.buildOpenIntent(this)?.let { probeStartActivity(it) } == true
        } catch (e: Exception) {
            Logu.w(TAG, "启动微思商店失败：" + e.message)
            false
        }
        if (marketStarted) return

        val browserStarted = try {
            probeStartActivity(WeiseMarket.buildBrowserFallbackIntent())
        } catch (e: Exception) {
            Logu.w(TAG, "打开商店网页失败：" + e.message)
            false
        }
        if (!browserStarted) {
            MsgUtil.showMsg(getString(R.string.msg_weise_open_failed))
        } else if (copied) {
            MsgUtil.showMsg(getString(R.string.msg_weise_open_browser))
        }
    }

    /**
     * 下载更新包。
     *
     * @param onlySave  true 表示只保存不安装（「保存到下载文件夹」走这条）：下完不跳系统安装器，
     *                  而是把按钮区恢复成「立即安装」，并按 [targetDir] 另存一份
     * @param targetDir 长按选定的保存目录；null 表示系统 Download——那份由 [UpdateManager.downloadApk]
     *                  顺手另存，这里不再重复复制
     */
    private fun startDownload(onlySave: Boolean = false, targetDir: File? = null) {
        if (isDownloading) return
        // 26.12.13：记下这次的意图，失败后「重试下载」照原样再来一次（别在保存请求后跳安装器）
        retryOnlySave = onlySave
        retryTargetDir = targetDir
        // 下载地址可能为空：强制更新拦截是从 SP 里取 force_update_download_url 再塞进 intent 的，
        // 那个键没有值时读出 null（BiliTerminal.kt 的 getString(..., null)），页面照样会显示
        // 「下载」按钮。旧代码在这里 `updateConfig!!.downloadUrl!!` 直接 NPE（线上实测 5 例，
        // 消息为 null，正是 Kotlin `!!` 的特征）。宁可就地提示，也不要崩掉整个更新页。
        val downloadUrl = updateConfig?.downloadUrl
        if (downloadUrl.isNullOrBlank()) {
            MsgUtil.showMsg(getString(R.string.msg_update_no_download_url))
            return
        }
        // 26.11.18：更新包要另存一份到系统 Download。Android 10+ 走 MediaStore 免权限；
        // Android 6–9 得先拿到 WRITE_EXTERNAL_STORAGE，这里问一次——用户拒绝也**照常下载安装**，
        // 只是那份拷贝不落 Download（用户 26.11.18 选定：申请一次、拒绝才跳过）。
        // 放在开始下载之前问，是因为下载要几十秒到几分钟，等权限回来基本赶得上复制那一刻。
        savedPath = null
        // 26.12.13：长按选了别的目录时这次不碰系统 Download（由 saveApkAsync 直接写用户目录），也不用问权限
        if (targetDir == null && Build.VERSION.SDK_INT in Build.VERSION_CODES.M until Build.VERSION_CODES.Q &&
            !ApkDownloadStore.canSave(this)
        ) {
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

        isDownloading = true
        downloadFinished = false

        buttonContainer.visibility = View.GONE
        progressContainer.visibility = View.VISIBLE
        retryBtn.visibility = View.GONE
        cancelDownloadBtn.visibility = View.VISIBLE
        downloadProgress.visibility = View.VISIBLE
        downloadProgress.progress = 0
        progressText.text = getString(R.string.text_update_download_preparing)

        UpdateManager.downloadApk(
            downloadUrl,
            this,
            { progress ->
                val percent = (progress.progress * 100).toInt()
                downloadProgress.progress = percent
                val downloadedMB = progress.bytesDownloaded / (1024 * 1024)
                val totalMB = progress.totalBytes / (1024 * 1024)
                if (totalMB > 0) {
                    progressText.text = getString(R.string.text_update_progress, percent, downloadedMB, totalMB)
                } else {
                    progressText.text = getString(R.string.text_update_downloaded_mb, downloadedMB)
                }
                kotlin.Unit
            },
            { file ->
                downloadFinished = true
                downloadedFile = file
                progressText.text = getString(R.string.text_update_download_complete)
                downloadProgress.progress = 100
                cancelDownloadBtn.visibility = View.GONE
                retryBtn.visibility = View.GONE
                isDownloading = false
                if (onlySave) {
                    // 26.12.13「只保存」：不跳系统安装器。存系统 Download 的那份已经由 downloadApk 顺手做完
                    // （onSaved 提示过了），存用户目录的这里补做一次，然后把按钮区恢复成「立即安装」
                    if (targetDir != null) {
                        saveApkAsync(file, targetDir)
                    } else if (savedPath == null) {
                        MsgUtil.showMsg(getString(R.string.msg_update_save_failed))
                    }
                    showSavedReady()
                } else {
                    installApk(file)
                }
                kotlin.Unit
            },
            { error ->
                isDownloading = false
                progressText.text = getString(R.string.text_update_download_failed, error)
                // 380×380 手表上「进度条 + 三行错误文案 + 两个 44dp 按钮」比屏幕还高，
                // 底栏会被 RelativeLayout 顶到屏幕顶部、压住标题栏。错误态进度条已无意义、
                // 「取消下载」又与返回键重复，只留「重试下载」这一个按钮。
                downloadProgress.visibility = View.GONE
                cancelDownloadBtn.visibility = View.GONE
                retryBtn.visibility = View.VISIBLE
                kotlin.Unit
            },
            versionName = updateConfig?.versionName,
            onSaved = { path ->
                // 只在真的存下来了才提示，且不打断安装流程（这条 Toast 会和「下载完成」前后脚出现）
                savedPath = path
                MsgUtil.showMsg(getString(R.string.msg_update_saved_to_download, path))
            },
            // 26.12.13：保存目标由用户指定时不碰系统 Download，免得同一版本存两份
            saveToDownloads = targetDir == null
        )
    }

    /** 安装包在 Download / 用户目录里用的文件名，口径与静默下载那份一致（见 [ApkDownloadStore.fileName]）。 */
    private fun apkFileName(): String =
        ApkDownloadStore.fileName(updateConfig?.versionName, BuildConfig.COEXIST)

    /**
     * 文件选择器的首屏落点：上次选过的目录 → 系统 Download → 交给选择器自己落到存储根。
     *
     * getExternalStoragePublicDirectory 在 Android 10 起被标记废弃（公共目录改走 MediaStore），
     * 但这里只要一个**给用户看的起点路径**，读它不涉及写入，各版本都还能用。
     */
    @Suppress("DEPRECATION")
    private fun pickerStartPath(): String? {
        lastChosenDir?.takeIf { it.isDirectory }?.let { return it.absolutePath }
        return try {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
        } catch (e: Throwable) {
            Logu.w(TAG, "取下载目录失败：" + e.message)
            null
        }
    }

    /**
     * 「保存到下载文件夹」的统一入口：手上已经有下完并验过签的包就直接存，
     * 没有就先走一遍下载（[startDownload] 的只保存模式），下完再存。
     *
     * @param dir 用户长按选的目录；null 表示系统 Download
     */
    private fun saveCachedOrDownload(dir: File?) {
        if (isDownloading || isSaving) return
        val cached = downloadedFile
        if (downloadFinished && cached != null && cached.exists()) {
            saveApkAsync(cached, dir)
            return
        }
        startDownload(onlySave = true, targetDir = dir)
    }

    /**
     * 把已经验签通过的包复制到 [dir]（null = 系统 Download），复制放后台，结果用 Toast 报。
     *
     * 存系统 Download 走 [ApkDownloadStore.saveToDownloads]（Android 10+ 是 MediaStore，免权限）；
     * 存用户选的目录先过一遍 [FileUtil.ensureDirectoryWritable]——它自己会拉起授权页，
     * 用户回来再点一次即可，这里不排队等那个回调。
     */
    private fun saveApkAsync(file: File, dir: File?) {
        if (dir == null) {
            isSaving = true
            CenterThreadPool.run {
                val path = ApkDownloadStore.saveToDownloads(this@UpdateActivity, file, apkFileName())
                CenterThreadPool.runOnUiThread {
                    isSaving = false
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (path != null) {
                        MsgUtil.showMsg(getString(R.string.msg_update_saved_to_download, path))
                    } else {
                        MsgUtil.showMsg(getString(R.string.msg_update_save_failed))
                    }
                }
            }
            return
        }
        if (!FileUtil.ensureDirectoryWritable(this, dir)) {
            Logu.i(TAG, "目标目录还写不了，已拉起授权页：" + dir.absolutePath)
            MsgUtil.showMsg(getString(R.string.msg_update_save_need_permission))
            return
        }
        isSaving = true
        CenterThreadPool.run {
            val saved = ApkDownloadStore.saveToDirectory(this@UpdateActivity, file, dir, apkFileName())
            CenterThreadPool.runOnUiThread {
                isSaving = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (saved != null) {
                    MsgUtil.showMsg(getString(R.string.msg_update_saved_to_folder, saved))
                } else {
                    MsgUtil.showMsg(getString(R.string.msg_update_save_failed))
                }
            }
        }
    }

    /**
     * 「只保存」下完后的页面形态：进度条收掉、按钮区回来，主按钮改成「立即安装」。
     * 保存按钮留着，用户可以再存一份到别的目录（缓存里的包还在）。
     */
    private fun showSavedReady() {
        buttonContainer.visibility = View.VISIBLE
        progressContainer.visibility = View.GONE
        downloadBtn.visibility = View.VISIBLE
        cancelDownloadBtn.visibility = View.GONE
        retryBtn.visibility = View.GONE
        saveBtn.visibility = if (updateConfig?.isForceUpdate == true) View.GONE else View.VISIBLE
        (downloadBtn as TextView).text = getString(R.string.btn_silent_update_install)
    }

    private fun installApk(apkFile: File) {
        UpdateManager.installApk(this, apkFile)
        // 不在此处解除强制更新：待用户完成安装、下次启动检测版本号后再解除，
        // 避免用户在系统安装器弹窗点「取消」后绕过强制更新
        finish()
    }

    /** 强制更新下的「退出应用」：关闭 Activity 栈并结束进程，避免被重新拉起后继续拦截。 */
    private fun exitApp() {
        finishAffinity()
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /**
     * 本页**必须始终能退出**（26.11.21，反馈 #237）。
     *
     * 用户在设置里开了「禁用返回键」（[SettingsKeys.BACK_DISABLE]）时，
     * [BaseActivity.onBackPressed] 会直接把返回吞掉；本页顶部返回按钮又转调 onBackPressed()，
     * 于是系统返回与顶部返回**一起失灵**，页面成了死胡同。这里不再转调 super：
     * 非强制更新时直接 finish()，强制更新仍走 [exitApp]。
     */
    override fun onBackPressed() {
        if (updateConfig != null && updateConfig!!.isForceUpdate) {
            exitApp()
        } else {
            if (isDownloading) {
                UpdateManager.cancelDownload()
            }
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!downloadFinished && isDownloading) {
            UpdateManager.cancelDownload()
        }
    }
}
