package com.RobinNotBad.BiliClient.util

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.view.WatchChrome
import rikka.shizuku.Shizuku
import java.lang.reflect.Method

/**
 * 「所有文件访问权限（MANAGE_EXTERNAL_STORAGE）」的检测、横幅显隐与多通道授权入口。
 *
 * 支持三种授权途径（仅 Android 11 / API 30+ 存在该权限）：
 * 1. 系统设置页（`FileUtil.requestStoragePermission`）
 * 2. Shizuku 一键执行 `appops set --uid <pkg> MANAGE_EXTERNAL_STORAGE allow`
 * 3. 复制 ADB 命令到剪贴板
 *
 * 低版本（API < 30）不显示相关横幅，直接沿用旧的读写存储权限申请。
 */
object AllFilesAccessHelper {

    private const val REQUEST_CODE_SHIZUKU = 261226
    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    /** 当前系统版本是否存在「所有文件访问」权限。 */
    @JvmStatic
    fun supportsAllFilesAccess(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= 30

    /**
     * 缓存页是否应显示权限提示横幅（纯函数，便于单测）。
     *
     * 仅在 Android 11+、未授权、用户未长按关闭、且处于缓存顶层页时显示。
     */
    @JvmStatic
    fun shouldShowBanner(
        sdkInt: Int,
        granted: Boolean,
        dismissed: Boolean,
        isFolderPage: Boolean
    ): Boolean = supportsAllFilesAccess(sdkInt) && !granted && !dismissed && !isFolderPage

    /** 生成可复制到剪贴板的 ADB 授权命令。 */
    @JvmStatic
    fun adbGrantCommand(packageName: String): String =
        "adb shell appops set --uid $packageName MANAGE_EXTERNAL_STORAGE allow"

    /** 生成供 Shizuku shell 执行的授权命令（不带 `adb shell` 前缀）。 */
    @JvmStatic
    fun shizukuGrantCommand(packageName: String): String =
        "appops set --uid $packageName MANAGE_EXTERNAL_STORAGE allow"

    /** 当前进程是否已获得「所有文件访问」权限；API < 30 视为不需要此权限（返回 true）。 */
    @JvmStatic
    fun isGranted(): Boolean {
        if (!supportsAllFilesAccess()) return true
        return try {
            Environment.isExternalStorageManager()
        } catch (_: Throwable) {
            false
        }
    }

    /** 用户是否已在缓存页长按关闭过横幅（持久化）。 */
    @JvmStatic
    fun isBannerDismissed(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.CACHE_ALL_FILES_BANNER_DISMISSED, false)

    /** 持久化记录「不再显示缓存页权限横幅」。 */
    @JvmStatic
    fun dismissBanner() {
        SharedPreferencesUtil.putBoolean(SettingsKeys.CACHE_ALL_FILES_BANNER_DISMISSED, true)
    }

    /** 按当前状态判断是否应显示缓存页横幅。 */
    @JvmStatic
    fun shouldShowCacheBanner(isFolderPage: Boolean): Boolean =
        shouldShowBanner(
            sdkInt = Build.VERSION.SDK_INT,
            granted = isGranted(),
            dismissed = isBannerDismissed(),
            isFolderPage = isFolderPage
        )

    /** 绑定缓存顶层页的「所有文件访问权限」提示横幅：点击弹授权方式，长按持久化关闭。 */
    @JvmStatic
    fun bindCacheBanner(
        activity: Activity,
        banner: android.view.View?,
        isFolderPage: Boolean,
        onGranted: () -> Unit
    ) {
        if (banner == null) return
        // 横幅仅在缓存顶层页显示；紧屏/圆屏大字号下与页面其他文案一样封顶 1.25 倍，避免撑高挤占列表。
        WatchChrome.capDescendants(banner)
        banner.setOnClickListener {
            showGrantDialog(activity) {
                updateCacheBanner(banner, isFolderPage)
                onGranted()
            }
        }
        banner.setOnLongClickListener {
            dismissBanner()
            updateCacheBanner(banner, isFolderPage)
            MsgUtil.showMsg(activity.getString(R.string.msg_all_files_banner_dismissed))
            true
        }
        updateCacheBanner(banner, isFolderPage)
    }

    /** 按当前权限与关闭状态更新横幅可见性。 */
    @JvmStatic
    fun updateCacheBanner(banner: android.view.View?, isFolderPage: Boolean) {
        banner ?: return
        banner.visibility = if (shouldShowCacheBanner(isFolderPage)) {
            android.view.View.VISIBLE
        } else {
            android.view.View.GONE
        }
    }

    /**
     * 弹出授权方式选择对话框。
     *
     * Android 11+ 提供：去系统设置授权 / 使用 Shizuku 授权 / 复制 ADB 命令；
     * Android 10 及以下直接请求旧存储运行时权限。
     */
    @JvmStatic
    @JvmOverloads
    fun showGrantDialog(activity: Activity, onGranted: (() -> Unit)? = null) {
        if (!supportsAllFilesAccess()) {
            FileUtil.requestStoragePermission(activity)
            return
        }
        val items = listOf(
            activity.getString(R.string.all_files_action_settings),
            activity.getString(R.string.all_files_action_shizuku),
            activity.getString(R.string.all_files_action_copy_adb)
        )
        TerminalDialog.actionList(
            context = activity,
            title = activity.getString(R.string.all_files_dialog_title),
            message = activity.getString(R.string.all_files_dialog_message),
            items = items
        ) { which ->
            when (which) {
                0 -> FileUtil.requestStoragePermission(activity)
                1 -> grantViaShizuku(activity, onGranted)
                2 -> copyAdbCommand(activity)
            }
        }.show()
    }

    /** 将 ADB 授权命令复制到剪贴板并提示用户。 */
    @JvmStatic
    fun copyAdbCommand(activity: Activity) {
        val cmd = adbGrantCommand(activity.packageName)
        StringUtil.copyText(activity, cmd)
        MsgUtil.showMsgLong(activity.getString(R.string.msg_all_files_adb_copied, cmd))
    }

    /** 尝试通过 Shizuku 申请并执行 `appops set --uid <pkg> MANAGE_EXTERNAL_STORAGE allow`。 */
    private fun grantViaShizuku(activity: Activity, onGranted: (() -> Unit)?) {
        if (!supportsAllFilesAccess()) return
        val binderAlive = try {
            Shizuku.pingBinder()
        } catch (t: Throwable) {
            Logu.w("storage-perm", "Shizuku pingBinder 失败: " + t.javaClass.simpleName)
            false
        }
        if (!binderAlive) {
            val installed = isShizukuInstalled(activity)
            val msgRes = if (installed) {
                R.string.msg_all_files_shizuku_not_running
            } else {
                R.string.msg_all_files_shizuku_not_installed
            }
            MsgUtil.showMsgLong(activity.getString(msgRes))
            return
        }

        val permissionState = try {
            Shizuku.checkSelfPermission()
        } catch (t: Throwable) {
            Logu.w("storage-perm", "Shizuku checkSelfPermission 失败: " + t.javaClass.simpleName)
            MsgUtil.showMsgLong(activity.getString(R.string.msg_all_files_shizuku_error))
            return
        }

        if (permissionState == PackageManager.PERMISSION_GRANTED) {
            executeShizukuGrant(activity, onGranted)
            return
        }

        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                if (requestCode != REQUEST_CODE_SHIZUKU) return
                try {
                    Shizuku.removeRequestPermissionResultListener(this)
                } catch (_: Throwable) {
                }
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    if (grantResult == PackageManager.PERMISSION_GRANTED) {
                        executeShizukuGrant(activity, onGranted)
                    } else {
                        MsgUtil.showMsg(activity.getString(R.string.msg_all_files_shizuku_denied))
                    }
                }
            }
        }
        try {
            Shizuku.addRequestPermissionResultListener(listener)
            Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
        } catch (t: Throwable) {
            try {
                Shizuku.removeRequestPermissionResultListener(listener)
            } catch (_: Throwable) {
            }
            Logu.w("storage-perm", "Shizuku requestPermission 失败: " + t.javaClass.simpleName)
            MsgUtil.showMsgLong(activity.getString(R.string.msg_all_files_shizuku_error))
        }
    }

    private fun executeShizukuGrant(activity: Activity, onGranted: (() -> Unit)?) {
        val pkg = activity.packageName
        val cmd = shizukuGrantCommand(pkg)
        CenterThreadPool.run {
            var exitCode = -1
            var unsupported = false
            var errMsg = ""
            try {
                val method: Method = Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java
                )
                method.isAccessible = true
                val process = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
                // 先读空输出流再 waitFor，防止子进程阻塞在缓冲区
                try {
                    process.inputStream.bufferedReader().readText()
                } catch (_: Throwable) {
                }
                errMsg = try {
                    process.errorStream.bufferedReader().readText().trim()
                } catch (_: Throwable) {
                    ""
                }
                exitCode = process.waitFor()
            } catch (e: NoSuchMethodException) {
                unsupported = true
                Logu.w("storage-perm", "Shizuku 不支持 newProcess: " + e.message)
            } catch (t: Throwable) {
                Logu.w("storage-perm", "Shizuku 执行授权命令异常: " + t.javaClass.simpleName + ": " + t.message)
                errMsg = t.message.orEmpty()
            }
            val grantedNow = isGranted()
            if (!grantedNow && errMsg.isNotEmpty()) {
                Logu.w("storage-perm", "Shizuku 授权未生效 exit=$exitCode err=$errMsg")
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                when {
                    grantedNow -> {
                        FileUtil.invalidateVideoDirProbeCache()
                        MsgUtil.showMsg(activity.getString(R.string.msg_all_files_granted))
                        onGranted?.invoke()
                    }
                    unsupported -> {
                        MsgUtil.showMsgLong(activity.getString(R.string.msg_all_files_shizuku_unsupported))
                    }
                    else -> {
                        MsgUtil.showMsgLong(
                            activity.getString(R.string.msg_all_files_shizuku_failed, exitCode)
                        )
                    }
                }
            }
        }
    }

    private fun isShizukuInstalled(activity: Activity): Boolean {
        return try {
            activity.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Throwable) {
            false
        }
    }
}
