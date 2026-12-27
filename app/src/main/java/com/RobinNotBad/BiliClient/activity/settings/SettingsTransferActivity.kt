package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import android.os.Bundle
import android.os.Environment
import androidx.activity.result.contract.ActivityResultContracts
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.activity.file.FileBrowserActivity
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsTransfer
import com.RobinNotBad.BiliClient.util.SettingsTransferFiles
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import java.io.File

/** 设置文件迁移：只由用户从设置进入，选文件、预检、确认三步，不接收外部 Intent 数据。 */
class SettingsTransferActivity : RefreshListActivity() {
    override val allowEdgeToEdgeRoundBottom: Boolean get() = true
    private var busy = false

    private val importPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            busy = false
            return@registerForActivityResult
        }
        val uri = result.data?.data
        if (uri == null || uri.scheme !in listOf("content", "file")) {
            busy = false
            MsgUtil.showMsg(getString(R.string.msg_settings_transfer_read_failed))
            return@registerForActivityResult
        }
        setRefreshing(true)
        CenterThreadPool.run {
            val preview = runCatching {
                val input = contentResolver.openInputStream(uri) ?: error("Cannot open file")
                val decoded = SettingsTransfer.decode(SettingsTransferFiles.read(input))
                SettingsTransfer.plan(decoded, store())
            }
            runOnUiThread {
                if (!active()) return@runOnUiThread
                busy = false
                setRefreshing(false)
                preview.onSuccess(::showPreview).onFailure(::showImportFailure)
            }
        }
    }

    private val exportPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            busy = false
            return@registerForActivityResult
        }
        val directory = result.data?.getStringExtra(FileBrowserActivity.EXTRA_RESULT_PATH)?.let(::File)
        if (directory == null) {
            busy = false
            MsgUtil.showMsg(getString(R.string.msg_settings_transfer_export_failed))
            return@registerForActivityResult
        }
        setRefreshing(true)
        CenterThreadPool.run {
            val result = runCatching {
                val backup = SettingsTransfer.export(store())
                val file = SettingsTransferFiles.write(directory, backup.json)
                file to backup
            }
            runOnUiThread {
                if (!active()) return@runOnUiThread
                busy = false
                setRefreshing(false)
                result.onSuccess { (file, backup) ->
                    TerminalDialog.alert(this, getString(R.string.settings_transfer_export),
                        getString(R.string.msg_settings_transfer_export_done,
                            backup.count, backup.skipped, file.absolutePath)).show()
                }.onFailure {
                    // 不把异常原文（可能来自文件名或内容）写到日志或 Toast。
                    MsgUtil.showMsg(getString(R.string.msg_settings_transfer_export_failed))
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setPageName(getString(R.string.pagename_settings_transfer))
        val rows = listOf(
            SettingSection("note", "", "", getString(R.string.desc_settings_transfer_scope), ""),
            SettingSection("nav", getString(R.string.settings_transfer_export), "",
                getString(R.string.desc_settings_transfer_export), "",
                SettingsAdapter.NavExtra(R.drawable.icon_setting_folder_plain, { chooseExport() })),
            SettingSection("nav", getString(R.string.settings_transfer_import), "",
                getString(R.string.desc_settings_transfer_import), "",
                SettingsAdapter.NavExtra(R.drawable.icon_setting_migration, { chooseImport() }))
        )
        setAdapter(SettingsAdapter(this, rows))
        setRefreshing(false)
        RoundChoiceListOverlay.install(this, recyclerView, useNearestEdge = true)
    }

    private fun store(): SettingsTransfer.Store =
        SettingsTransfer.PreferenceStore(checkNotNull(SharedPreferencesUtil.getSharedPreferences()))

    private fun active() = !isFinishing && !isDestroyed

    private fun chooseImport() {
        if (busy) return
        busy = true
        runCatching { importPicker.launch(FileBrowserActivity.pickJson(this)) }.onFailure {
            busy = false
            MsgUtil.showMsg(getString(R.string.msg_settings_transfer_picker_failed))
        }
    }

    private fun chooseExport() {
        if (busy) return
        busy = true
        val dir = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: filesDir
        runCatching { exportPicker.launch(FileBrowserActivity.pickExportDirectory(this, dir.absolutePath)) }.onFailure {
            busy = false
            MsgUtil.showMsg(getString(R.string.msg_settings_transfer_picker_failed))
        }
    }

    private fun showImportFailure(error: Throwable) {
        val text = when ((error as? SettingsTransfer.Invalid)?.reason) {
            SettingsTransfer.Failure.VERSION -> R.string.msg_settings_transfer_version
            SettingsTransfer.Failure.INVALID_SETTING -> R.string.msg_settings_transfer_invalid
            else -> R.string.msg_settings_transfer_read_failed
        }
        TerminalDialog.alert(this, getString(R.string.settings_transfer_import), getString(text)).show()
    }

    private fun showPreview(plan: SettingsTransfer.Plan) {
        if (!plan.hasChanges) {
            TerminalDialog.alert(this, getString(R.string.settings_transfer_import),
                getString(R.string.msg_settings_transfer_unchanged, plan.incomingCount, plan.skipped)).show()
            return
        }
        val message = buildString {
            append(getString(R.string.msg_settings_transfer_preview, plan.incomingCount,
                plan.changedCount, plan.skipped))
            for ((group, count) in plan.counts) {
                val label = when (group) {
                    SettingsTransfer.Group.APPEARANCE -> R.string.reorganize_ui
                    SettingsTransfer.Group.CONTENT -> R.string.reorganize_content
                    SettingsTransfer.Group.PLAYBACK -> R.string.reorganize_player_root
                    SettingsTransfer.Group.DOWNLOAD -> R.string.reorganize_download
                    SettingsTransfer.Group.NOTIFICATION -> R.string.reorganize_notify
                }
                append('\n').append(getString(R.string.text_settings_transfer_group_count, getString(label), count))
            }
            append("\n\n").append(getString(R.string.desc_settings_transfer_merge))
            if (plan.enablesLiquidGlass) {
                append("\n\n").append(getString(R.string.liquid_glass_performance_warning))
            }
        }
        TerminalDialog.confirm(this, getString(R.string.settings_transfer_import), message,
            confirmText = getString(R.string.btn_settings_transfer_confirm), confirmIsDanger = false) {
            if (busy || !active()) return@confirm
            busy = true
            setRefreshing(true)
            CenterThreadPool.run {
                val outcome = runCatching { SettingsTransfer.apply(plan, store()) }
                    .getOrDefault(SettingsTransfer.WriteResult.FAILED_RESTORE)
                runOnUiThread {
                    if (outcome == SettingsTransfer.WriteResult.APPLIED) {
                        // 外观全局缓存与旧页面统一跟版本失效；不强杀进程或切换账号。
                        AppearanceManager.onSettingsTransferCommitted()
                        BiliTerminal.context = BiliTerminal.getFitDisplayContext(applicationContext)
                        ColorMode.applyGlobal()
                    }
                    if (!active()) return@runOnUiThread
                    busy = false
                    setRefreshing(false)
                    val text = when (outcome) {
                        SettingsTransfer.WriteResult.APPLIED -> R.string.msg_settings_transfer_applied
                        SettingsTransfer.WriteResult.UNCHANGED -> R.string.msg_settings_transfer_same
                        SettingsTransfer.WriteResult.STALE -> R.string.msg_settings_transfer_stale
                        SettingsTransfer.WriteResult.FAILED_RESTORED -> R.string.msg_settings_transfer_failed_restored
                        SettingsTransfer.WriteResult.FAILED_RESTORE -> R.string.msg_settings_transfer_failed_restore
                    }
                    if (outcome == SettingsTransfer.WriteResult.APPLIED) {
                        MsgUtil.showMsgLong(getString(text))
                        finish()
                    } else {
                        TerminalDialog.alert(this, getString(R.string.settings_transfer_import), getString(text)).show()
                    }
                }
            }
        }.show()
    }
}
