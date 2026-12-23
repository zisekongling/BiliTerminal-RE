package com.RobinNotBad.BiliClient.activity.settings.login

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.SplashActivity
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.file.FileBrowserActivity
import com.RobinNotBad.BiliClient.util.AccountManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.CredentialFileStore
import com.RobinNotBad.BiliClient.util.CredentialQrCodec
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.SpecialLoginParser
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.google.android.material.card.MaterialCardView
import java.io.File

/**
 * 特殊登录：把另一台设备导出的登录信息搬过来，或者把本机**当前账号**的登录信息导出去。
 *
 * <p>两种模式由 intent 的 `login` 决定：true=导入（默认），false=导出。
 * 数据格式与校验逻辑都在 [SpecialLoginParser]，本页只负责「拿到文本、交给它、根据结果提示」。
 *
 * <p>导出模式保持 26.11.02 的单条三字段格式（cookies / refresh_token / access_key），
 * 一份 JSON 只代表当前账号；**全部账号的导出**在独立的
 * [ExportAllAccountsActivity]（账号切换页底部入口），不在这里做。
 *
 * <p>**单账号与多账号的区别**（这是「不会乱」的关键，指导入侧）：
 * <ul>
 *     <li>单账号 = 一次完整登录：写当前凭证 + 跳启动页；</li>
 *     <li>多账号 = 只往账号列表里塞人，**不切换当前账号**，导完去「账号切换」里自己选。</li>
 * </ul>
 * 多账号若也顺手切号，用户会莫名其妙被踢到另一个身份上——所以这里刻意分开。
 */
class SpecialLoginActivity : BaseActivity() {

    private lateinit var textInput: EditText

    private val importJsonLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
            val uri = result.data?.data ?: return@registerForActivityResult
            importFromJsonUri(uri)
        }

    private val exportDirLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
            val data = result.data
            val targetDir = when {
                data?.getBooleanExtra(FileBrowserActivity.EXTRA_RESULT_DEFAULT, false) == true ->
                    defaultExportDir()
                else -> {
                    val path = data?.getStringExtra(FileBrowserActivity.EXTRA_RESULT_PATH)
                        ?: data?.data?.path
                    if (path.isNullOrBlank()) null else File(path)
                }
            }
            if (targetDir == null) {
                MsgUtil.showMsg(getString(R.string.msg_credential_export_dir_invalid))
                return@registerForActivityResult
            }
            promptExportFileName(targetDir)
        }

    @SuppressLint("MissingInflatedId", "SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login_special)
        Logu.i("debug", "使用特殊登录方式")

        textInput = findViewById(R.id.loginInput)
        val confirm = findViewById<MaterialCardView>(R.id.confirm)
        val importJson = findViewById<MaterialCardView>(R.id.importJson)
        val optionalImport = findViewById<MaterialCardView>(R.id.optionalImport)
        val optionalImportText = findViewById<TextView>(R.id.optionalImportText)
        val pasteLogin = findViewById<MaterialCardView>(R.id.pasteLogin)
        val pasteDesc = findViewById<TextView>(R.id.pasteDesc)
        val refuse = findViewById<MaterialCardView>(R.id.refuse)
        val copy = findViewById<MaterialCardView>(R.id.copy)
        val exportJson = findViewById<MaterialCardView>(R.id.exportJson)
        val showQr = findViewById<MaterialCardView>(R.id.showQr)
        val desc = findViewById<TextView>(R.id.desc)

        val intent = intent

        if (intent.getBooleanExtra("login", true)) {
            importJson.visibility = View.VISIBLE
            importJson.setOnClickListener {
                try {
                    importJsonLauncher.launch(FileBrowserActivity.pickJson(this))
                } catch (t: Throwable) {
                    Logu.e("debug", "打开文件管理器导入 JSON 失败：${t.message}")
                    MsgUtil.showMsg(getString(R.string.msg_credential_file_picker_failed))
                }
            }

            val extraImportLabel = OptionalFeatures.credentialImportEntryLabel(this)
            if (!extraImportLabel.isNullOrEmpty()) {
                optionalImportText.text = extraImportLabel
                optionalImport.visibility = View.VISIBLE
                optionalImport.setOnClickListener {
                    OptionalFeatures.openCredentialImportEntry(this)
                }
            }

            refuse.setOnClickListener {
                when (LoginRefusePolicy.decide(isTaskRoot, intent.getBooleanExtra("from_setup", false))) {
                    LoginRefusePolicy.Action.START_SPLASH_KEEP_TASK -> {
                        // 首启向导：保持原样，只起闪屏页、不结束本页
                        startActivity(Intent(this, SplashActivity::class.java))
                    }
                    LoginRefusePolicy.Action.START_SPLASH_CLEAR_TASK -> {
                        // 只有退出登录（我的页 finish 自己）会让登录页成为栈底唯一一层；其余来路下面还有页面。
                        // 栈底这一层只 finish() 就直接退回手机桌面了（反馈 #519），
                        // 所以清掉整个任务栈再进闪屏页，由它按用户设置的启动页分发（默认推荐页）。
                        val splashIntent = Intent(this, SplashActivity::class.java)
                        splashIntent.flags = Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK
                        startActivity(splashIntent)
                        finish()
                    }
                    LoginRefusePolicy.Action.FINISH_ONLY -> {
                        // 下面还有页面（菜单「登录」入口、账号切换、设置页、番剧页 openLogin）：
                        // 保持原来非首启的 else finish()——回到下层页面，本来就在软件内
                        finish()
                    }
                }
            }

            confirm.setOnClickListener {
                importFrom(textInput.text.toString())
            }

            // 直接读剪贴板登录：先过 SpecialLoginParser 校验（单账号或多账号都认），
            // 不通过就只提示、绝不写任何登录态。
            pasteLogin.setOnClickListener {
                val clipText = readClipboardText()
                if (clipText.isNullOrBlank()) {
                    MsgUtil.showMsg(getString(R.string.msg_specialloginactivity_001))
                    return@setOnClickListener
                }
                importFrom(clipText)
            }
        } else {
            desc.setText(R.string.special_login_export)

            val exported = AccountManager.exportCurrentAccount()
            if (exported.isEmpty()) {
                // 没账号可导出时不要把提示文案塞进输入框：那是一个可编辑、可全选复制的文本框，
                // 提示混进去会被当成「导出的数据」贴到别的设备上。输入框留空，提示写回说明栏。
                textInput.setText("")
                desc.setText(R.string.msg_specialloginactivity_009)
            } else {
                textInput.setText(exported)
            }
            textInput.clearFocus()

            exportJson.visibility = View.VISIBLE
            exportJson.setOnClickListener {
                val text = AccountManager.exportCurrentAccount()
                if (text.isEmpty()) {
                    MsgUtil.showMsg(getString(R.string.msg_specialloginactivity_009))
                    return@setOnClickListener
                }
                try {
                    exportDirLauncher.launch(
                        FileBrowserActivity.pickDirectory(this, defaultExportDir().absolutePath)
                    )
                } catch (t: Throwable) {
                    Logu.e("debug", "打开文件管理器选择导出目录失败：${t.message}")
                    MsgUtil.showMsg(getString(R.string.msg_credential_file_picker_failed))
                }
            }

            showQr.visibility = View.VISIBLE
            showQr.setOnClickListener {
                val text = AccountManager.exportCurrentAccount()
                if (text.isEmpty()) {
                    MsgUtil.showMsg(getString(R.string.msg_specialloginactivity_009))
                    return@setOnClickListener
                }
                startActivity(Intent(this, CredentialQrActivity::class.java))
            }

            // 导出模式下没有「登录」这件事，粘贴登录按钮一并隐藏
            pasteLogin.visibility = View.GONE
            pasteDesc.visibility = View.GONE

            refuse.visibility = View.GONE
            if (BiliTerminal.isDebugBuild()) {
                // 调试用：把框里的内容当导入数据直接写进去，方便在两台设备之间来回试
                confirm.setOnClickListener {
                    applyForDebug(textInput.text.toString())
                }
            } else confirm.visibility = View.GONE
            copy.setOnClickListener {
                val text = AccountManager.exportCurrentAccount()
                if (text.isEmpty()) {
                    MsgUtil.showMsg(getString(R.string.msg_specialloginactivity_009))
                    return@setOnClickListener
                }
                val clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clipData = ClipData.newPlainText("label", text)
                clipboardManager.setPrimaryClip(clipData)
                MsgUtil.showMsg(getString(R.string.msg_specialloginactivity_004))
            }
        }
    }

    private fun defaultExportDir(): File {
        // 默认落在应用专属的外部文档目录：无需存储权限，也不会把明文凭据放进公共下载目录。
        // 用户仍可在文件选择器里显式挑选其他目录。
        val base = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: filesDir
        return File(base, "credentials")
    }

    private fun promptExportFileName(targetDir: File) {
        val mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        val initialName = CredentialFileStore.defaultExportFileName(mid)
        TerminalDialog.input(
            context = this,
            title = getString(R.string.credential_export_filename_title),
            hint = getString(R.string.credential_export_filename_hint),
            initialText = initialName,
            confirmText = getString(R.string.credential_export_filename_confirm),
            validate = { input ->
                if (CredentialFileStore.sanitizeFileName(input) == null) {
                    getString(R.string.msg_credential_export_filename_invalid)
                } else {
                    null
                }
            }
        ) { fileName ->
            val content = AccountManager.exportCurrentAccount()
            if (content.isEmpty()) {
                MsgUtil.showMsg(getString(R.string.msg_specialloginactivity_009))
                return@input
            }
            CenterThreadPool.run {
                val saved = CredentialFileStore.writeText(targetDir, fileName, content)
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    saved.onSuccess { file ->
                        MsgUtil.showMsg(getString(R.string.msg_credential_export_ok, file.absolutePath))
                    }.onFailure { err ->
                        val reason = err.message ?: err.javaClass.simpleName
                        MsgUtil.showMsg(getString(R.string.msg_credential_export_failed, reason))
                    }
                }
            }
        }.show()
    }

    private fun importFromJsonUri(uri: Uri) {
        CenterThreadPool.run {
            val loaded = CredentialFileStore.readText(this, uri)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                loaded.onSuccess { content ->
                    importFrom(content)
                }.onFailure { err ->
                    val reason = err.message ?: err.javaClass.simpleName
                    MsgUtil.showMsg(getString(R.string.msg_credential_import_failed, reason))
                }
            }
        }
    }

    /**
     * 统一导入入口：文本框输入、剪贴板内容、JSON 文件共用同一条链路，校验失败不写任何登录态。
     *
     * <p>若输入是单步凭据二维码载荷（[CredentialQrCodec]），先解码后再交给 [SpecialLoginParser]。
     *
     * <p>多账号导入后**停在当前页**：用户的当前账号没变，不存在"跳启动页"的必要，
     * 也方便连着导两份。提示里会告诉用户去「账号切换」选。
     */
    private fun importFrom(loginInfo: String) {
        val decoded = if (CredentialQrCodec.isCredentialQr(loginInfo)) {
            CredentialQrCodec.decode(loginInfo) ?: run {
                MsgUtil.showMsg(getString(R.string.msg_credential_qr_corrupt))
                return
            }
        } else {
            loginInfo
        }
        when (val parsed = SpecialLoginParser.parseAny(decoded)) {
            is SpecialLoginParser.ParseResult.Failure -> MsgUtil.showMsg(parsed.message)

            is SpecialLoginParser.ParseResult.Single -> {
                if (!applySingle(parsed.account)) {
                    MsgUtil.showMsg(getString(R.string.msg_specialloginactivity_006))
                    return
                }
                MsgUtil.showMsg(getString(R.string.msg_specialloginactivity_005))
                startActivity(Intent(this, SplashActivity::class.java))
                finish()
            }

            is SpecialLoginParser.ParseResult.Batch -> {
                val result = AccountManager.importAccounts(
                    parsed.accounts.map { it.toAccountInfo() }
                )
                if (result.total() == 0) {
                    MsgUtil.showMsg(getString(R.string.msg_specialloginactivity_007))
                } else {
                    MsgUtil.showMsg(
                        getString(
                            R.string.msg_specialloginactivity_008,
                            result.total(), result.added, result.updated
                        )
                    )
                    textInput.setText("")
                }
            }
        }
    }

    /** 调试版导出页的确认按钮：只写数据，不跳页。 */
    private fun applyForDebug(loginInfo: String) {
        val decoded = if (CredentialQrCodec.isCredentialQr(loginInfo)) {
            CredentialQrCodec.decode(loginInfo) ?: run {
                MsgUtil.showMsg(getString(R.string.msg_credential_qr_corrupt))
                return
            }
        } else {
            loginInfo
        }
        when (val parsed = SpecialLoginParser.parseAny(decoded)) {
            is SpecialLoginParser.ParseResult.Failure -> {
                MsgUtil.showMsg(getString(R.string.msg_specialloginactivity_003))
            }

            is SpecialLoginParser.ParseResult.Single -> {
                val ok = applySingle(parsed.account)
                MsgUtil.showMsg(
                    getString(
                        if (ok) R.string.msg_specialloginactivity_002
                        else R.string.msg_specialloginactivity_006
                    )
                )
            }

            is SpecialLoginParser.ParseResult.Batch -> {
                val result = AccountManager.importAccounts(
                    parsed.accounts.map { it.toAccountInfo() }
                )
                MsgUtil.showMsg(
                    getString(
                        if (result.total() > 0) R.string.msg_specialloginactivity_002
                        else R.string.msg_specialloginactivity_007
                    )
                )
            }
        }
    }

    private fun applySingle(account: SpecialLoginParser.Result.Success): Boolean {
        return AccountManager.applyCredentials(
            account.mid,
            account.name,
            account.cookies,
            account.refreshToken,
            account.accessKey,
            account.avatar
        )
    }

    /**
     * 解析结果 → 账号列表条目。
     *
     * csrf 用 Cookie 里的实时值兜底：导出的 JSON 里可能没有 csrf 字段（老版本导出的），
     * 而 Cookie 里几乎总带 bili_jct，不能因为缺字段就把这条判成无效。
     */
    private fun SpecialLoginParser.Result.Success.toAccountInfo(): AccountManager.AccountInfo {
        return AccountManager.AccountInfo(
            mid,
            name,
            cookies,
            refreshToken,
            accessKey,
            NetWorkUtil.pickCsrf(cookies, ""),
            avatar
        )
    }

    /** 读取剪贴板纯文本；剪贴板为空或系统拒绝读取（无焦点等）时返回 null。 */
    private fun readClipboardText(): String? {
        val clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        return try {
            val clip = clipboardManager.primaryClip ?: return null
            if (clip.itemCount == 0) return null
            clip.getItemAt(0).coerceToText(this)?.toString()
        } catch (e: Exception) {
            Logu.e("debug", "读取剪贴板失败：${e.message}")
            null
        }
    }

}
