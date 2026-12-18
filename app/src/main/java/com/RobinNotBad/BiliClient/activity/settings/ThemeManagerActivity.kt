package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.file.FileBrowserActivity
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeModuleExportError
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeModuleSlot
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppThemeStore
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppearanceScope
import com.RobinNotBad.BiliClient.ui.appearance.theme.ScreenProfileFactory
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeDefinition
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSource
import com.RobinNotBad.BiliClient.ui.appearance.theme.TrialState
import com.RobinNotBad.BiliClient.ui.appearance.theme.themeTrials
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import java.io.File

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
                if (res.isSuccess && res.definition != null) {
                    val warn = if (res.validation.warnings.isNotEmpty()) {
                        "\n" + res.validation.warnings.joinToString("\n")
                    } else ""
                    MsgUtil.showMsg(getString(R.string.msg_theme_import_ok, res.definition.manifest.name) + warn)
                    renderAll()
                } else {
                    TerminalDialog.alert(
                        this,
                        getString(R.string.text_theme_import_rejected),
                        res.validation.errors.joinToString("\n") { moduleValidationMessage(it) }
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
            importPicker.launch(FileBrowserActivity.browse(this).putExtra("mode", "pick"))
        }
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
        val activeDef = store.registry.get(cfg.effectiveThemeId)
        findViewById<TextView>(R.id.currentThemeTitle).text =
            getString(R.string.text_theme_current, activeDef?.manifest?.name ?: cfg.effectiveThemeId)
        findViewById<TextView>(R.id.currentThemeMeta).text = getString(
            R.string.text_theme_current_meta,
            cfg.pageThemeOverrides.size,
            cfg.componentMixins.size,
            store.registry.all().count { it.manifest.source != ThemeSource.BUILTIN }
        )

        renderTrialBanner()
        uiHandler.removeCallbacks(trialTicker)
        if (cfg.trial != null) {
            uiHandler.postDelayed(trialTicker, 1000L)
        }

        val container = findViewById<LinearLayout>(R.id.themeListContainer)
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val themes = store.registry.all().sortedByDescending { it.manifest.source != ThemeSource.BUILTIN }
        for (def in themes) {
            val card = inflater.inflate(R.layout.cell_setting_list_choose, container, false)
            val isCurrent = def.manifest.id == cfg.effectiveThemeId
            val sourceTag = if (def.manifest.source == ThemeSource.BUILTIN) {
                getString(R.string.text_theme_tag_builtin)
            } else {
                getString(R.string.text_theme_tag_imported)
            }
            card.findViewById<TextView>(R.id.setting_list_choose_name).text = def.manifest.name
            card.findViewById<TextView>(R.id.setting_list_choose_value).text =
                if (isCurrent) "$sourceTag · ${getString(R.string.text_theme_tag_active)}" else sourceTag
            card.findViewById<TextView>(R.id.setting_list_choose_desc).text =
                "${def.manifest.id} · v${def.manifest.version} · ${def.manifest.author}"
            card.setOnClickListener { openThemeActionMenu(def) }
            container.addView(card)
        }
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

    private fun openThemeActionMenu(def: ThemeDefinition) {
        val actions = ArrayList<String>()
        val keys = ArrayList<String>()
        val danger = HashSet<Int>()

        actions.add(getString(R.string.btn_theme_action_preview)); keys.add("preview")
        actions.add(getString(R.string.btn_theme_action_trial)); keys.add("trial")
        if (def.settings.isNotEmpty()) {
            actions.add(getString(R.string.btn_theme_action_settings)); keys.add("settings")
        }
        actions.add(getString(R.string.btn_theme_action_export)); keys.add("export")
        if (def.manifest.source != ThemeSource.BUILTIN) {
            danger.add(actions.size)
            actions.add(getString(R.string.btn_theme_action_uninstall)); keys.add("uninstall")
        }

        TerminalDialog.menu(this, def.manifest.name, actions, danger) { which ->
            when (keys.getOrNull(which)) {
                "preview" -> showThemePreview(def)
                "trial" -> startThemeTrial(def)
                "settings" -> startActivity(ThemeSettingsActivity.createIntent(this, def.manifest.id))
                "export" -> exportTheme(def)
                "uninstall" -> confirmUninstall(def)
            }
        }.show()
    }

    private fun showThemePreview(def: ThemeDefinition) {
        val snap = AppThemeStore.get(filesDir).preview(
            candidateThemeId = def.manifest.id,
            scope = AppearanceScope.Global,
            isLightMode = ColorMode.isLight(),
            screen = ScreenProfileFactory.fromContext(this)
        )
        val msg = getString(
            R.string.text_theme_preview_summary,
            String.format("#%08X", snap.primaryColor.value),
            snap.cardRadiusDp.value,
            snap.cardStrokeDp.value,
            snap.pageTitleSp.value,
            if (snap.degradedReasons.isEmpty()) getString(R.string.text_theme_no_degrade)
            else snap.degradedReasons.joinToString("; ")
        )
        TerminalDialog.alert(this, def.manifest.name, msg).show()
    }

    private fun startThemeTrial(def: ThemeDefinition) {
        if (themeTrials.start(filesDir, def.manifest.id)) {
            MsgUtil.showMsg(getString(R.string.msg_theme_trial_started, def.manifest.name))
        }
    }

    private fun exportTheme(def: ThemeDefinition) {
        CenterThreadPool.run {
            try {
                val bytes = AppThemeStore.exportPackage(filesDir, def.manifest.id)
                val exportDir = File(filesDir, "exported_themes").apply { if (!exists()) mkdirs() }
                val safeName = def.manifest.id.replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".rebtheme"
                val outFile = File(exportDir, safeName)
                outFile.writeBytes(bytes)
                runOnUiThread {
                    MsgUtil.showMsg(getString(R.string.msg_theme_export_ok, outFile.name))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    MsgUtil.showMsg(getString(R.string.msg_theme_export_failed, e.message ?: ""))
                }
            }
        }
    }

    private fun confirmUninstall(def: ThemeDefinition) {
        TerminalDialog.confirm(
            this,
            getString(R.string.btn_theme_action_uninstall),
            getString(R.string.desc_theme_uninstall_confirm, def.manifest.name),
            getString(R.string.btn_theme_action_uninstall),
            getString(R.string.btn_theme_safe_close),
            true
        ) {
            AppThemeStore.currentTrial()?.takeIf { it.candidateThemeId == def.manifest.id }?.let(themeTrials::cancel)
            val (ok, deps) = AppThemeStore.uninstallAndPersist(filesDir, def.manifest.id)
            if (ok) {
                val extra = if (deps.isNotEmpty()) " (${deps.joinToString()})" else ""
                MsgUtil.showMsg(getString(R.string.msg_theme_uninstalled, def.manifest.name) + extra)
                renderAll()
            }
        }.show()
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
            TerminalDialog.singleChoice(this, title, names, checked) { _, chosen ->
                val targetId = if (chosen == 0) null else allThemes[chosen - 1].manifest.id
                store.setPageTheme(pageId, targetId)
                AppThemeStore.persistCurrent(filesDir)
                renderAll()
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
            TerminalDialog.singleChoice(this, title, names, checked) { _, chosen ->
                val targetId = if (chosen == 0) null else allThemes[chosen - 1].manifest.id
                store.setComponentMixin(compId, targetId)
                AppThemeStore.persistCurrent(filesDir)
                renderAll()
            }.show()
        }.show()
    }
}
