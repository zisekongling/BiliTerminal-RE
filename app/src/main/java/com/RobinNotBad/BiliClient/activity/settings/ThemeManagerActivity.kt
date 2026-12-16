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
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppThemeStore
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppearanceScope
import com.RobinNotBad.BiliClient.ui.appearance.theme.ScreenProfileFactory
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeDefinition
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSettingDef
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSettingType
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSource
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

    private val uiHandler = Handler(Looper.getMainLooper())
    private val trialTicker = object : Runnable {
        override fun run() {
            val store = AppThemeStore.get(filesDir)
            val recovered = store.checkAutoRecovery(System.currentTimeMillis(), isColdStart = false)
            if (recovered) {
                AppThemeStore.persistCurrent(filesDir)
                MsgUtil.showMsg(getString(R.string.msg_theme_trial_expired))
                renderAll()
                return
            }
            if (store.currentConfig().trial != null) {
                renderTrialBanner()
                uiHandler.postDelayed(this, 1000L)
            }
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
                        res.validation.errors.joinToString("\n")
                    ).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_theme_manager)

        findViewById<View>(R.id.btnImportTheme).setOnClickListener {
            importPicker.launch(FileBrowserActivity.browse(this).putExtra("mode", "pick"))
        }
        findViewById<View>(R.id.btnPageThemes).setOnClickListener { openPageThemeDialog() }
        findViewById<View>(R.id.btnComponentMixins).setOnClickListener { openComponentMixinDialog() }
        findViewById<View>(R.id.btnSafeRecovery).setOnClickListener {
            startActivity(Intent(this, ThemeSafeRecoveryActivity::class.java))
        }
        findViewById<View>(R.id.btnConfirmTrial).setOnClickListener {
            val store = AppThemeStore.get(filesDir)
            if (store.confirmTrial()) {
                AppThemeStore.persistCurrent(filesDir)
                syncLegacyThemeIfBuiltin(store.currentConfig().activeThemeId)
                MsgUtil.showMsg(getString(R.string.msg_theme_trial_confirmed))
                renderAll()
            }
        }
        findViewById<View>(R.id.btnCancelTrial).setOnClickListener {
            val store = AppThemeStore.get(filesDir)
            store.rollbackToLastKnownGood()
            AppThemeStore.persistCurrent(filesDir)
            syncLegacyThemeIfBuiltin(store.currentConfig().activeThemeId)
            MsgUtil.showMsg(getString(R.string.msg_theme_trial_cancelled))
            renderAll()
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
        if (store.checkAutoRecovery(System.currentTimeMillis(), isColdStart = false)) {
            AppThemeStore.persistCurrent(filesDir)
        }
        val cfg = store.currentConfig()
        val activeDef = store.registry.get(cfg.activeThemeId)
        findViewById<TextView>(R.id.currentThemeTitle).text =
            getString(R.string.text_theme_current, activeDef?.manifest?.name ?: cfg.activeThemeId)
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
            val isCurrent = def.manifest.id == cfg.activeThemeId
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
        val card = findViewById<View>(R.id.trialBannerCard)
        if (trial == null) {
            card.visibility = View.GONE
            return
        }
        val remainSec = ((trial.expiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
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
                "settings" -> openThemeSettingsDialog(def)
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
        val store = AppThemeStore.get(filesDir)
        if (store.startTrial(def.manifest.id, nowMs = System.currentTimeMillis(), durationMs = 15_000L)) {
            AppThemeStore.persistCurrent(filesDir)
            syncLegacyThemeIfBuiltin(def.manifest.id)
            MsgUtil.showMsg(getString(R.string.msg_theme_trial_started, def.manifest.name))
            renderAll()
        }
    }

    private fun openThemeSettingsDialog(def: ThemeDefinition) {
        val store = AppThemeStore.get(filesDir)
        val labels = def.settings.map { s ->
            val cur = store.settingsStore.readValidated(def.manifest.id, s).first
            "${s.title}: $cur${s.unit ?: ""}"
        } + getString(R.string.btn_theme_settings_reset)
        TerminalDialog.menu(this, def.manifest.name, labels, emptySet()) { idx ->
            if (idx == def.settings.size) {
                store.settingsStore.resetTheme(def.manifest.id, def.settings)
                AppThemeStore.persistCurrent(filesDir)
                MsgUtil.showMsg(getString(R.string.msg_theme_settings_reset))
            } else {
                editSingleThemeSetting(def, def.settings[idx])
            }
        }.show()
    }

    private fun editSingleThemeSetting(def: ThemeDefinition, setting: ThemeSettingDef) {
        val store = AppThemeStore.get(filesDir)
        val cur = store.settingsStore.readValidated(def.manifest.id, setting).first
        when (setting.type) {
            ThemeSettingType.SWITCH -> {
                val next = if (cur == "true") "false" else "true"
                store.settingsStore.write(def.manifest.id, setting, next)
                AppThemeStore.persistCurrent(filesDir)
                MsgUtil.showMsg("${setting.title}: $next")
            }
            ThemeSettingType.SINGLE_CHOICE -> {
                val checked = setting.options.indexOf(cur).coerceAtLeast(0)
                TerminalDialog.singleChoice(this, setting.title, setting.options, checked) { _, which ->
                    val chosen = setting.options.getOrNull(which) ?: return@singleChoice
                    store.settingsStore.write(def.manifest.id, setting, chosen)
                    AppThemeStore.persistCurrent(filesDir)
                    MsgUtil.showMsg("${setting.title}: $chosen")
                }.show()
            }
            ThemeSettingType.SLIDER, ThemeSettingType.NUMBER -> {
                val lo = (setting.min ?: 0f).toInt()
                val hi = (setting.max ?: 100f).toInt()
                val step = ((hi - lo) / 4).coerceAtLeast(1)
                val candidates = (lo..hi step step).map { it.toString() }.distinct().let { list ->
                    if (list.lastOrNull() == hi.toString()) list else list + hi.toString()
                }
                val checked = candidates.indexOf(cur).coerceAtLeast(0)
                TerminalDialog.singleChoice(
                    this,
                    setting.title,
                    candidates.map { "$it${setting.unit ?: ""}" },
                    checked
                ) { _, which ->
                    val chosen = candidates.getOrNull(which) ?: return@singleChoice
                    store.settingsStore.write(def.manifest.id, setting, chosen)
                    AppThemeStore.persistCurrent(filesDir)
                    MsgUtil.showMsg("${setting.title}: $chosen${setting.unit ?: ""}")
                }.show()
            }
            else -> MsgUtil.showMsg("${setting.title}: $cur")
        }
    }

    private fun exportTheme(def: ThemeDefinition) {
        CenterThreadPool.run {
            try {
                val bytes = AppThemeStore.get(filesDir).exportPackage(def.manifest.id)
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
            "settings.appearance" to getString(R.string.text_theme_page_settings)
        )
        val pages = com.RobinNotBad.BiliClient.ui.appearance.theme.DefaultHostExtensionRegistry
            .allPages()
            .filter { !it.isolatedTheme && !it.forceDark }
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

    private fun syncLegacyThemeIfBuiltin(themeId: String) {
        val def = AppThemeStore.get(filesDir).registry.get(themeId) ?: return
        def.legacySchemeKey?.let { AppearanceManager.setTheme(it) }
        def.legacyUiStyleKey?.let { AppearanceManager.setUiStyle(it) }
    }
}
