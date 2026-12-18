package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppThemeStore
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppearanceScope
import com.RobinNotBad.BiliClient.ui.appearance.theme.ScreenProfileFactory
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeDefinition
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeMessage
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSource
import com.RobinNotBad.BiliClient.ui.appearance.theme.themeTrials
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.google.android.material.card.MaterialCardView
import java.io.File
import kotlin.math.roundToInt

/** Only the noninteractive sample uses candidate tokens. Back never starts a trial. */
class ThemeLibraryPreviewActivity : BaseActivity() {
    override val allowDslPageRewrite: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_theme_library_preview)
    }

    private fun displayDegradeReasons(reasons: List<String>, fallback: ThemeMessage?): List<String> =
        fallback?.let {
            reasons + getString(R.string.msg_theme_fallback_to_builtin, it.format(this))
        } ?: reasons

    override fun onResume() {
        super.onResume()
        val store = AppThemeStore.get(filesDir)
        val id = intent.getStringExtra(THEME_ID).orEmpty()
        val def = store.registry.get(id)
        if (def == null) {
            MsgUtil.showMsg(getString(R.string.msg_theme_settings_not_found))
            finish()
            return
        }
        findViewById<TextView>(R.id.previewThemeTitle).text = def.manifest.name
        findViewById<TextView>(R.id.themePreviewHint).text = getString(
            if (id == store.currentConfig().activeThemeId) R.string.text_theme_library_saved_hint
            else R.string.text_theme_library_try_hint
        )
        val snap = store.preview(id, AppearanceScope.Global, ColorMode.isLight(), ScreenProfileFactory.fromContext(this))
        val degradeReasons = displayDegradeReasons(snap.degradedReasons, snap.fallbackReason)
        findViewById<TextView>(R.id.themePreviewCompatibility).apply {
            visibility = if (degradeReasons.isEmpty()) View.GONE else View.VISIBLE
            text = degradeReasons.joinToString("\n")
        }
        val density = resources.displayMetrics.density
        findViewById<MaterialCardView>(R.id.themeSampleCard).apply {
            setCardBackgroundColor(snap.cardColor.value)
            radius = snap.cardRadiusDp.value * density
            strokeWidth = (snap.cardStrokeDp.value * density).roundToInt()
            strokeColor = snap.primaryColor.value
        }
        findViewById<View>(R.id.themeSampleAccent).setBackgroundColor(snap.primaryColor.value)
        findViewById<TextView>(R.id.themeSampleText).apply {
            setTextColor(snap.textPrimaryColor.value)
            textSize = snap.cardTitleSp.value
        }
        findViewById<View>(R.id.btnTryTheme).apply {
            // 与上方的兼容性提示一致；管理器在结果返回后仍会重新确认依赖。
            isEnabled = store.registry.unavailableReason(id) == null
            setOnClickListener {
                setResult(Activity.RESULT_OK, Intent().putExtra(THEME_ID, id))
                finish()
            }
        }
        findViewById<View>(R.id.btnPreviewSettings).apply {
            visibility = if (def.settings.isEmpty()) View.GONE else View.VISIBLE
            setOnClickListener { startActivity(ThemeSettingsActivity.createIntent(this@ThemeLibraryPreviewActivity, id)) }
        }
        findViewById<View>(R.id.btnThemeMore).setOnClickListener { openManagement(def) }
    }

    private fun openManagement(def: ThemeDefinition) {
        val items = mutableListOf(getString(R.string.btn_theme_action_preview), getString(R.string.btn_theme_action_export))
        val danger = if (def.manifest.source != ThemeSource.BUILTIN) {
            items += getString(R.string.btn_theme_action_uninstall)
            setOf(items.lastIndex)
        } else emptySet()
        val info = getString(R.string.text_theme_library_package_info,
            getString(ThemeLibraryPresentation.sourceLabel(def)), def.manifest.version, def.manifest.author, def.manifest.id)
        TerminalDialog.actionList(this, def.manifest.name, info, items, danger) { which ->
            when (which) {
                0 -> showThemePreview(def)
                1 -> exportTheme(def)
                2 -> if (which in danger) confirmUninstall(def)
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
        val degradeReasons = displayDegradeReasons(snap.degradedReasons, snap.fallbackReason)
        val msg = getString(
            R.string.text_theme_preview_summary,
            String.format("#%08X", snap.primaryColor.value),
            snap.cardRadiusDp.value,
            snap.cardStrokeDp.value,
            snap.pageTitleSp.value,
            if (degradeReasons.isEmpty()) getString(R.string.text_theme_no_degrade)
            else degradeReasons.joinToString("; ")
        )
        TerminalDialog.alert(this, def.manifest.name, msg).show()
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
                    if (!isFinishing && !isDestroyed) MsgUtil.showMsg(getString(R.string.msg_theme_export_ok, outFile.name))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) MsgUtil.showMsg(getString(R.string.msg_theme_export_failed, e.message ?: ""))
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
                finish()
            }
        }.show()
    }

    companion object {
        internal const val THEME_ID = "theme.library.id"

        internal fun intentFor(context: Context, id: String): Intent =
            Intent(context, ThemeLibraryPreviewActivity::class.java).putExtra(THEME_ID, id)
    }
}
