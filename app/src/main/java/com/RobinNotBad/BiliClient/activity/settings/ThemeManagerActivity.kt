package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.file.FileBrowserActivity
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeModuleExportError
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeModuleSlot
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppThemeStore
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeDefinition
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeMessage
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeValidationResult
import com.RobinNotBad.BiliClient.ui.appearance.theme.TrialState
import com.RobinNotBad.BiliClient.ui.appearance.theme.themeTrials
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog

/**
 * P6 手表端本地主题包管理页：
 * - 查看当前主题、内置主题与已导入 `.rebtheme` 主题包；
 * - 导入 → 安全校验 → 预览摘要 → 15 秒试用（超时自动撤销）→ 原子确认；
 * - 管理单页主题（不污染全局）、组件级混搭、主题专属设置与脱敏导出；
 * - 提供直达独立无依赖安全恢复页 [ThemeSafeRecoveryActivity] 的入口。
 */
class ThemeManagerActivity : BaseActivity() {

    /** 主题管理页禁止被外部 DSL 改写骨架，防止异常主题造成自锁无法卸载/恢复。 */
    override val allowDslPageRewrite: Boolean = false

    private val uiHandler = Handler(Looper.getMainLooper())
    private var displayedTrial: TrialState? = null
    // 只负责刷新本页横幅。真正的截止时间由进程级控制器执行，与此页面无关。
    private val trialTicker = object : Runnable {
        override fun run() {
            renderTrialBanner()
            if (displayedTrial != null) uiHandler.postDelayed(this, 1000L)
        }
    }

    private val previewPicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val id = result.data?.getStringExtra(ThemeLibraryPreviewActivity.THEME_ID)
            ?: return@registerForActivityResult
        val registry = AppThemeStore.get(filesDir).registry
        val def = registry.get(id) ?: return@registerForActivityResult
        if (themeTrials.start(filesDir, id)) {
            MsgUtil.showMsg(getString(R.string.msg_theme_trial_started, def.manifest.name))
            // The result can arrive before onResume registers the Activity's observer.
            renderAll()
        } else {
            registry.unavailableReason(id)?.let { MsgUtil.showMsg(it.format(this@ThemeManagerActivity)) }
        }
    }

    private fun inspectTheme(theme: ThemeDefinition) {
        previewPicker.launch(ThemeLibraryPreviewActivity.intentFor(this, theme.manifest.id))
    }

    private fun formatMessages(legacy: List<String>, messages: List<ThemeMessage>): List<String> =
        legacy + messages.map { it.format(this) }

    private fun formatErrors(validation: ThemeValidationResult): List<String> =
        formatMessages(validation.errors, validation.messageErrors)

    private fun formatWarnings(validation: ThemeValidationResult): List<String> =
        formatMessages(validation.warnings, validation.messageWarnings)

    private val importPicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || uri == null) return@registerForActivityResult
        CenterThreadPool.run {
            val bytes = try {
                contentResolver.openInputStream(uri)?.use { it.readBytes() }
            } catch (_: Exception) {
                null
            }
            if (bytes == null) {
                runOnUiThread { MsgUtil.showMsg(getString(R.string.msg_theme_import_read_failed)) }
                return@run
            }
            val res = AppThemeStore.importAndPersist(filesDir, bytes)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val def = res.definition
                if (res.isSuccess && def != null) {
                    renderAll()
                    val warnings = formatWarnings(res.validation)
                    if (warnings.isEmpty()) {
                        MsgUtil.showMsg(getString(R.string.msg_theme_import_ok, def.manifest.name))
                        inspectTheme(def)
                    } else {
                        TerminalDialog.actionList(
                            this, getString(R.string.msg_theme_import_ok, def.manifest.name),
                            warnings.joinToString("\n"),
                            listOf(getString(R.string.pagename_theme_library_preview))
                        ) { inspectTheme(def) }.show()
                    }
                } else {
                    TerminalDialog.alert(
                        this,
                        getString(R.string.text_theme_import_rejected),
                        formatErrors(res.validation).joinToString("\n") { moduleValidationMessage(it) }
                    ).show()
                }
            }
        }
    }

    private fun moduleValidationMessage(raw: String): String {
        val (error, detail) = ThemeModuleExportError.decode(raw) ?: return raw
        return when (error) {
            ThemeModuleExportError.DUPLICATE -> getString(R.string.theme_mix_error_duplicate)
            ThemeModuleExportError.UNKNOWN -> getString(R.string.theme_mix_error_unknown, detail)
            ThemeModuleExportError.MISSING_PAYLOAD -> getString(R.string.theme_mix_error_missing, detail)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_theme_manager)

        findViewById<View>(R.id.btnImportTheme).setOnClickListener {
            importPicker.launch(FileBrowserActivity.pickTheme(this))
        }
        findViewById<View>(R.id.btnChooseTheme).setOnClickListener { chooseTheme() }
        findViewById<View>(R.id.btnThemeAdvanced).setOnClickListener { openAdvanced() }
        findViewById<View>(R.id.btnModuleMix).setOnClickListener { openModuleMix() }
        findViewById<View>(R.id.btnPageThemes).setOnClickListener { openPageThemeDialog() }
        findViewById<View>(R.id.btnComponentMixins).setOnClickListener { openComponentMixinDialog() }
        findViewById<View>(R.id.btnSafeRecovery).setOnClickListener {
            startActivity(Intent(this, ThemeSafeRecoveryActivity::class.java))
        }
        findViewById<View>(R.id.btnConfirmTrial).setOnClickListener {
            displayedTrial?.let { trial ->
                if (themeTrials.confirm(filesDir, trial)) MsgUtil.showMsg(getString(R.string.msg_theme_trial_confirmed))
            }
        }
        findViewById<View>(R.id.btnCancelTrial).setOnClickListener {
            displayedTrial?.let { trial ->
                if (themeTrials.cancel(trial)) MsgUtil.showMsg(getString(R.string.msg_theme_trial_cancelled))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        renderAll()
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(trialTicker)
    }

    private fun renderAll() {
        val store = AppThemeStore.get(filesDir)
        val cfg = store.currentConfig()
        val library = ThemeLibraryPresentation(store.registry.all(), cfg)
        val saved = library.saved
        findViewById<TextView>(R.id.currentThemeTitle).text =
            getString(R.string.text_theme_current, saved?.manifest?.name ?: cfg.activeThemeId)
        findViewById<TextView>(R.id.currentThemeMeta).text = saved?.let {
            getString(R.string.text_theme_library_source, getString(ThemeLibraryPresentation.sourceLabel(it)))
        }
        findViewById<View>(R.id.btnCurrentSettings).apply {
            visibility = if (saved != null && saved.settings.isNotEmpty()) View.VISIBLE else View.GONE
            setOnClickListener {
                if (saved != null) startActivity(ThemeSettingsActivity.createIntent(this@ThemeManagerActivity, saved.manifest.id))
            }
        }
        // The two trial decisions and independent recovery stay within reach on a small dial.
        findViewById<View>(R.id.themeLibraryActions).visibility =
            if (cfg.trial == null) View.VISIBLE else View.GONE

        renderTrialBanner()
        uiHandler.removeCallbacks(trialTicker)
        if (cfg.trial != null) uiHandler.postDelayed(trialTicker, 1000L)
    }

    private fun chooseTheme() {
        val store = AppThemeStore.get(filesDir)
        val library = ThemeLibraryPresentation(store.registry.all(), store.currentConfig())
        val duplicateNames = library.choices.groupBy { it.manifest.name }.filterValues { it.size > 1 }.keys
        val names = library.choices.map { def ->
            val name = if (def.manifest.name in duplicateNames) "${def.manifest.name} (${def.manifest.id})" else def.manifest.name
            val label = getString(R.string.text_theme_library_choice, name, getString(ThemeLibraryPresentation.sourceLabel(def)))
            if (def.manifest.id == library.saved?.manifest?.id) getString(R.string.text_theme_library_applied_choice, label)
            else label
        }
        TerminalDialog.actionList(this, getString(R.string.btn_theme_library_choose),
            getString(R.string.text_theme_library_picker_hint), names) { which ->
            library.choices.getOrNull(which)?.let(::inspectTheme)
        }.show()
    }

    private fun openAdvanced() {
        val cfg = AppThemeStore.get(filesDir).currentConfig()
        val items = listOf(getString(R.string.text_theme_library_page_count, cfg.pageThemeOverrides.size),
            getString(R.string.text_theme_library_mixin_count, cfg.componentMixins.size))
        TerminalDialog.actionList(this, getString(R.string.btn_theme_library_advanced),
            getString(R.string.text_theme_library_advanced_hint), items) { which ->
            when (which) {
                0 -> openPageThemeDialog()
                1 -> openComponentMixinDialog()
            }
        }.show()
    }

    private fun renderTrialBanner() {
        val trial = AppThemeStore.get(filesDir).currentConfig().trial
        displayedTrial = trial
        val card = findViewById<View>(R.id.trialBannerCard)
        if (trial == null) {
            card.visibility = View.GONE
            return
        }
        val remainSec = (themeTrials.remainingMs(trial) + 999L) / 1000L
        val name = AppThemeStore.get(filesDir).registry.get(trial.candidateThemeId)?.manifest?.name
            ?: trial.candidateThemeId
        card.visibility = View.VISIBLE
        findViewById<TextView>(R.id.trialBannerText).text =
            getString(R.string.text_theme_trial_countdown, name, remainSec.toInt())
    }

    private fun openPageThemeDialog() {
        val labelMap = mapOf(
            "home.recommend" to getString(R.string.text_theme_page_home),
            "video.detail" to getString(R.string.text_theme_page_video_detail),
            "downloads.list" to getString(R.string.text_theme_page_downloads),
            "settings.appearance" to getString(R.string.text_theme_page_settings),
            "settings.main" to getString(R.string.text_theme_page_settings_main),
            "menu.main" to getString(R.string.text_theme_page_menu),
            "search.main" to getString(R.string.text_theme_page_search),
            "user.history" to getString(R.string.text_theme_page_history),
            "favorite.videos" to getString(R.string.text_theme_page_favorite_videos),
            "favorite.folders" to getString(R.string.text_theme_page_favorite_folders),
            "message.center" to getString(R.string.text_theme_page_message),
            "message.private" to getString(R.string.text_theme_page_message_private),
            "dynamic.feed" to getString(R.string.text_theme_page_dynamic),
            "dynamic.detail" to getString(R.string.text_theme_page_dynamic_detail),
            "reply.detail" to getString(R.string.text_theme_page_reply),
            "user.profile" to getString(R.string.text_theme_page_user_profile),
            "user.myspace" to getString(R.string.text_theme_page_myspace),
            "home.popular" to getString(R.string.text_theme_page_popular),
            "home.ranking" to getString(R.string.text_theme_page_ranking),
            "home.precious" to getString(R.string.text_theme_page_precious),
            "home.hotsearch" to getString(R.string.text_theme_page_hotsearch),
            "home.live" to getString(R.string.text_theme_page_live),
            "live.detail" to getString(R.string.text_theme_page_live_detail),
            "home.bangumi" to getString(R.string.text_theme_page_bangumi),
            "home.follow" to getString(R.string.text_theme_page_follow),
            "home.watch_later" to getString(R.string.text_theme_page_watch_later),
            "home.timeline" to getString(R.string.text_theme_page_timeline),
            "article.detail" to getString(R.string.text_theme_page_article_detail)
        )
        val pages = com.RobinNotBad.BiliClient.ui.appearance.theme.DefaultHostExtensionRegistry
            .allPages()
            .filter { !it.isolatedTheme && !it.forceDark && it.moduleId != "generic" }
            .map { it.pageId to (labelMap[it.pageId] ?: it.pageId) }
        val store = AppThemeStore.get(filesDir)
        val overrides = store.currentConfig().pageThemeOverrides
        val items = pages.map { (pid, title) ->
            val bound = overrides[pid]?.let { store.registry.get(it)?.manifest?.name ?: it }
                ?: getString(R.string.text_theme_follow_global)
            "$title: $bound"
        }
        TerminalDialog.menu(this, getString(R.string.btn_theme_page_scope), items, emptySet()) { idx ->
            val (pageId, title) = pages[idx]
            val allThemes = store.registry.all()
            val names = listOf(getString(R.string.text_theme_follow_global)) + allThemes.map { it.manifest.name }
            val currentId = overrides[pageId]
            val checked = if (currentId == null) 0 else (allThemes.indexOfFirst { it.manifest.id == currentId } + 1).coerceAtLeast(0)
            TerminalDialog.singleChoice(this, title, names, checked) { sheet, chosen ->
                sheet.dialog.dismiss()
                val targetId = if (chosen == 0) null else allThemes[chosen - 1].manifest.id
                if (store.setPageTheme(pageId, targetId)) {
                    AppThemeStore.persistCurrent(filesDir)
                    renderAll()
                } else {
                    targetId?.let(store.registry::unavailableReason)?.let {
                        MsgUtil.showMsg(it.format(this@ThemeManagerActivity))
                    }
                }
            }.show()
        }.show()
    }

    private fun openModuleMix() {
        val store = AppThemeStore.get(filesDir)
        if (store.currentConfig().trial != null) {
            MsgUtil.showMsg(getString(R.string.theme_mix_finish_trial))
            return
        }
        val labels = listOf(ThemeModuleSlot.PLAYER to R.string.theme_mix_player,
            ThemeModuleSlot.MENU to R.string.theme_mix_menu, ThemeModuleSlot.PALETTE to R.string.theme_mix_palette)
        fun source(id: String?) = when (id) {
            null -> getString(R.string.theme_mix_follow)
            ThemeModuleSlot.NATIVE -> getString(R.string.theme_mix_native)
            else -> store.registry.get(id)?.manifest?.name ?: getString(R.string.theme_mix_native)
        }
        val choices = store.currentConfig().moduleChoices
        val items = labels.map { (slot, label) -> getString(R.string.theme_mix_summary, getString(label), source(choices[slot])) }
        TerminalDialog.menu(this, getString(R.string.theme_mix_title), items, emptySet()) { pos ->
            val (slot, label) = labels[pos]
            val options = listOf<String?>(null, ThemeModuleSlot.NATIVE) +
                store.registry.all().filter(slot::offeredBy).map { it.manifest.id }
            val names = options.map { id ->
                if (id == null || id == ThemeModuleSlot.NATIVE) source(id)
                else getString(R.string.theme_mix_summary, source(id), id)
            }
            TerminalDialog.singleChoice(this, getString(label), names, options.indexOf(choices[slot]).coerceAtLeast(0)) { _, i ->
                if (AppThemeStore.selectModule(filesDir, slot, options[i])) {
                    renderAll()
                } else MsgUtil.showMsg(getString(R.string.theme_mix_unavailable))
            }.show()
        }.show()
    }

    private fun openComponentMixinDialog() {
        val comps = listOf(
            "card" to getString(R.string.text_theme_comp_card),
            "button" to getString(R.string.text_theme_comp_button),
            "switch" to getString(R.string.text_theme_comp_switch),
            "video_card" to getString(R.string.text_theme_comp_video_card)
        )
        val store = AppThemeStore.get(filesDir)
        val mixins = store.currentConfig().componentMixins
        val items = comps.map { (cid, title) ->
            val bound = mixins[cid]?.let { store.registry.get(it)?.manifest?.name ?: it }
                ?: getString(R.string.text_theme_follow_global)
            "$title: $bound"
        }
        TerminalDialog.menu(this, getString(R.string.btn_theme_component_mixin), items, emptySet()) { idx ->
            val (compId, title) = comps[idx]
            val allThemes = store.registry.all()
            val names = listOf(getString(R.string.text_theme_follow_global)) + allThemes.map { it.manifest.name }
            val currentId = mixins[compId]
            val checked = if (currentId == null) 0 else (allThemes.indexOfFirst { it.manifest.id == currentId } + 1).coerceAtLeast(0)
            TerminalDialog.singleChoice(this, title, names, checked) { sheet, chosen ->
                sheet.dialog.dismiss()
                val targetId = if (chosen == 0) null else allThemes[chosen - 1].manifest.id
                if (store.setComponentMixin(compId, targetId)) {
                    AppThemeStore.persistCurrent(filesDir)
                    renderAll()
                } else {
                    targetId?.let(store.registry::unavailableReason)?.let {
                        MsgUtil.showMsg(it.format(this@ThemeManagerActivity))
                    }
                }
            }.show()
        }.show()
    }
}
