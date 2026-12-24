package com.RobinNotBad.BiliClient

import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewTreeObserver
import androidx.multidex.MultiDex
import com.RobinNotBad.BiliClient.activity.SplashActivity
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.activity.feedback.FeedbackDetailActivity
import com.RobinNotBad.BiliClient.activity.feedback.FeedbackListActivity
import com.RobinNotBad.BiliClient.activity.settings.UpdateActivity
import com.RobinNotBad.BiliClient.activity.user.info.UserInfoActivity
import com.RobinNotBad.BiliClient.api.DynamicApi
import com.RobinNotBad.BiliClient.api.TerminalApi
import com.RobinNotBad.BiliClient.model.UpdateConfig
import com.RobinNotBad.BiliClient.player.PlayerDisplayModePolicy
import com.RobinNotBad.BiliClient.tutorial.TutorialStore
import com.RobinNotBad.BiliClient.util.BangumiUpdateChecker
import com.RobinNotBad.BiliClient.util.BatteryLowAlert
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.CookieRefreshScheduler
import com.RobinNotBad.BiliClient.util.CrashReporter
import com.RobinNotBad.BiliClient.util.CrashTrail
import com.RobinNotBad.BiliClient.util.DisguiseSilencer
import com.RobinNotBad.BiliClient.util.display.DisplayContribution
import com.RobinNotBad.BiliClient.util.FeedbackReplyPrompt
import com.RobinNotBad.BiliClient.util.FeedbackUnread
import com.RobinNotBad.BiliClient.util.ResumedHost
import com.RobinNotBad.BiliClient.player.MediaVolumeRestorer
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MessageUnreadRefresh
import com.RobinNotBad.BiliClient.util.MessageUnreadRefresher
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.PublicLogRecorder
import com.RobinNotBad.BiliClient.util.SafeToast
import com.RobinNotBad.BiliClient.util.NetworkPlaybackQuality
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.PerformanceManager
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.UiScaleInput
import com.RobinNotBad.BiliClient.util.UpdateManager
import com.RobinNotBad.BiliClient.util.VipDailyExperience
import com.RobinNotBad.BiliClient.util.usage.AppUsageTracker
import me.ele.uetool.UETool
import org.json.JSONException
import java.io.IOException
import java.lang.ref.WeakReference

/**
 * 应用入口（AndroidManifest.xml 的 `android:name=".BiliTerminal"` 指向本类）。
 *
 * 全局 Context 取 [context]，它是**静态字段**而非 getter——这样 Java 侧依旧是
 * `BiliTerminal.context` 的字段读法（零方法调用、零入口判空），Kotlin 侧按需 `!!`。
 */
class BiliTerminal : Application() {

    companion object {

        @SuppressLint("StaticFieldLeak")
        @JvmField
        var context: Context? = null

        /**
         * Agent 测试模式总开关（26.10.14）。
         *
         * <p>由 [applyLogSwitches] 按「Debug 构建 + `dev_agent_mode`」计算，Release 下恒为 false。
         * 打开后的效果：日志与 HTTP 追踪全量打开并落盘、启动时跳过 UETool 悬浮窗的权限跳转与界面遮挡。
         *
         * <p>它解决的是「agent 没法点 UI」这件事：手表屏幕上要进设置页翻三四个层级才能开日志，
         * 自动化点击既慢又不可靠；现在一条 adb 命令即可。
         *
         * <p>标 `@Volatile`：这个值可能在后台线程（调试桥的 `agent` 命令）被改，而主线程的
         * `SplashActivity` 要立刻读到——不加就可能"改了但这次启动没生效"。
         */
        @JvmField
        @Volatile
        var AGENT_TEST_MODE = false

        /** 当前恢复的页面，供前台提示和调试桥使用；回后台后不再提供旧窗口。 */
        private val resumedActivity = ResumedHost<Activity>()

        /** 取当前前台 Activity；应用不在前台时返回 null。 */
        @JvmStatic
        fun getCurrentActivity(): Activity? = resumedActivity.current

        private var instance: WeakReference<InstanceActivity> = WeakReference(null)

        @Volatile
        private var forceUpdateBlocking = false

        @Volatile
        private var forceUpdateVersionCode = 0

        @Volatile
        private var forceUpdateVersionName: String? = null

        @Volatile
        private var forceUpdateDescription: String? = null

        @Volatile
        private var forceUpdateDownloadUrl: String? = null

        @JvmStatic
        fun clearForceUpdate() {
            forceUpdateBlocking = false
            forceUpdateVersionCode = 0
            forceUpdateVersionName = null
            forceUpdateDescription = null
            forceUpdateDownloadUrl = null
            SharedPreferencesUtil.removeValue("force_update_required")
            SharedPreferencesUtil.removeValue("force_update_version_code")
            SharedPreferencesUtil.removeValue("force_update_version_name")
            SharedPreferencesUtil.removeValue("force_update_description")
            SharedPreferencesUtil.removeValue("force_update_download_url")
        }

        /**
         * 非强制更新时「待自动打开更新页」的版本信息（26.10.25）。
         *
         * 检查更新是异步的，结果可能在**启动页还在播动画时**返回：此刻直接 startActivity，
         * 启动页随后拉起首屏的动作会把它盖在下面，用户根本看不到。所以先记下，
         * 等前台页就绪（[onActivityResumed] 回调）再打开。
         */
        @Volatile
        private var pendingAutoOpenUpdate: UpdateConfig? = null

        /**
         * 静默下载完成、等着问用户「现在装吗」的版本（26.11.16）。
         *
         * 与 [pendingAutoOpenUpdate] 同样的道理：静默下载可能在启动页期间就下完了，
         * 那一刻弹窗会被随后的首屏盖住，所以先记下、等前台页就绪再问。
         */
        @Volatile
        private var pendingSilentInstall: UpdateConfig? = null

        /**
         * 静默下载那次另存到 Download 的路径（26.11.18）。
         *
         * 只活在本进程里：进程重启后即使安装包还在缓存里，也确实说不出它当初存到 Download 的哪个位置，
         * 那时提示词退回不带路径的旧文案（不编造路径）。
         */
        @Volatile
        private var silentSavedPath: String? = null

        /**
         * 上次检查「我的反馈」新回复的时间戳（26.11.27）。
         *
         * 只活在内存里：进程重启后归零，正好让新进程启动时立刻查一次。
         */
        @Volatile
        private var lastFeedbackCheckAt: Long = 0L

        /**
         * 回到前台时检查反馈回复的节流间隔（26.11.27 用户拍板「按 30 分钟节流」）。
         *
         * 手表上应用常驻不退出，只在启动时查一次的话，用户可能一整天都收不到回复提醒；
         * 但每次 resume 都拉一次又太费电——30 分钟是用户选的折中。
         */
        private const val FEEDBACK_CHECK_INTERVAL_MS = 30L * 60L * 1000L

        /** 静默下载已下完的版本号；用来避免同一版本反复下载（文件还在就不重下）。 */
        private const val KEY_SILENT_UPDATE_VERSION = "silent_update_version_code"

        /**
         * 记下「发现新版本（非强制）」并尝试立刻打开更新页。
         *
         * 「一个版本只自动跳一次」由调用方按 `update_last_new_version` 过滤（该键在更新页
         * 打开时写入）；页面拉不起来时才退回原来那条「发现新版本」Toast，至少让用户知道有新版。
         */
        private fun requestAutoOpenUpdatePage(config: UpdateConfig) {
            pendingAutoOpenUpdate = config
            tryShowAutoOpenUpdatePage()
        }

        /**
         * 前台页就绪时打开挂起的更新页。
         *
         * 启动页（[SplashActivity]）不算就绪：它稍后还会 startActivity(首屏)，此时打开的
         * 更新页会被盖住；已在更新页时也不再叠一层。
         */
        private fun tryShowAutoOpenUpdatePage() {
            val config = pendingAutoOpenUpdate ?: return
            val activity = getCurrentActivity() ?: return
            if (activity is SplashActivity) return
            pendingAutoOpenUpdate = null
            if (activity is UpdateActivity) return
            try {
                val intent = Intent(activity, UpdateActivity::class.java)
                intent.putExtra("has_config", true)
                intent.putExtra("version_code", config.versionCode)
                intent.putExtra("version_name", config.versionName)
                intent.putExtra("description", config.description)
                intent.putExtra("download_url", config.downloadUrl)
                intent.putExtra("force_update", false)
                activity.startActivity(intent)
                Logu.i("更新检查", "发现新版本 ${config.versionName}，已自动打开更新页")
            } catch (e: Exception) {
                Logu.w("更新检查", "自动打开更新页失败：${e.message}")
                MsgUtil.showMsg(UiText.of("发现新版本 ") + config.versionName)
            }
        }

        @JvmStatic
        fun setInstance(instanceActivity: InstanceActivity) {
            instance = WeakReference(instanceActivity)
        }

        @JvmStatic
        fun getInstanceActivityOnTop(): InstanceActivity? = instance.get()

        /**
         * 重写attachBaseContext方法，用于调整应用内dpi
         * 尝试下这种风格代码是否会导致低版本设备异常
         *
         * 参数/返回保持可空：旧 Java 版无 `@Nullable`/`@NonNull` 注解，是平台类型，
         * 而 `SplashActivity.attachBaseContext` 把入参声明成了 `Context?`。写成非空会编译失败。
         *
         * **密度与字号在这里一次算清**（反馈 #225）。这里以前只认「界面大小」倍数，
         * 绝对 DPI 留给 `BaseActivity.onCreate` 里的 `setDensity` 事后补，于是同一个进程里
         * 两套答案：页面按绝对值、Application context（Toast / `ToolsUtil.dp2px`）按倍数，
         * 表现为「有的字跟界面缩放走、有的跟着系统 DPI 走」。现在两边都问
         * `UiScaleInput.resolveDensityDpi`，并且**在任何主题 / DecorView 创建之前**
         * （`attachBaseContext` 早于 `onCreate` 的 `setTheme`）就定型，
         * 不再出现「页面渲染到一半才改密度」那种一半新一半旧的情况。
         *
         * @param old The origin context.
         * @param forceDark 强制暗色（`SplashActivity` / `PlayerActivity` 用导航栏配色时传 true）
         */
        @JvmStatic
        @JvmOverloads
        fun getFitDisplayContext(old: Context?, forceDark: Boolean = false): Context? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR1) return old
            if (old == null) return null
            // 基线取 old 自己的 displayMetrics：它是系统发给这个 context 的原始值，本应用还没动过，
            // 所以反复调用（Application / 每个 Activity / Splash / Player）不会把倍数乘两次。
            val baseDensityDpi = old.resources.displayMetrics.densityDpi
            val targetDensityDpi = UiScaleInput.resolveDensityDpi(
                baseDensityDpi,
                SharedPreferencesUtil.getInt(SettingsKeys.DENSITY, UiScaleInput.DENSITY_UNSET),
                SharedPreferencesUtil.getFloat(SettingsKeys.DPI, 1.0F)
            )
            val densityChanged = targetDensityDpi != baseDensityDpi
            val systemFontScale = old.resources.configuration.fontScale
            val targetFontScale = UiScaleInput.resolveFontScale(
                systemFontScale,
                densityChanged,
                SharedPreferencesUtil.getFloat(SettingsKeys.FONT_SIZE_SCALE, UiScaleInput.FONT_SCALE_DEFAULT)
            )
            val needRebuild = densityChanged || targetFontScale != systemFontScale
            // 暗色 / 亮色模式：由我们决定 uiMode 的夜间位（亮色命中 -notnight 资源），见 ColorMode。
            // 手表系统普遍报 NIGHT_NO，所以暗色模式也必须显式写 NIGHT_YES。
            val night = ColorMode.nightBits(forceDark)
            val nightMatches = (old.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == night
            if (!needRebuild && nightMatches) return old
            return try {
                // 拷贝一份再改：此前直接改 resources.configuration（宿主 Resources 的活配置对象）
                val configuration = Configuration(old.resources.configuration)
                applyDisplayDensity(configuration, baseDensityDpi, targetDensityDpi)
                // 在原有字号基准上应用倍率；只缩放 sp，不改布局的 dp。
                configuration.fontScale = targetFontScale
                configuration.uiMode = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
                old.createConfigurationContext(configuration)
            } catch (e: Exception) {
                //MsgUtil.err(e,old);
                old
            }
        }

        /** 同步更新窗口尺寸，让 w200dp、w300dp 等资源按缩放后的可用宽度选档。只修改配置副本。 */
        internal fun applyDisplayDensity(config: Configuration, sourceDpi: Int, targetDpi: Int) {
            config.densityDpi = targetDpi
            config.screenWidthDp = UiScaleInput.windowSizeDp(config.screenWidthDp, sourceDpi, targetDpi)
            config.screenHeightDp = UiScaleInput.windowSizeDp(config.screenHeightDp, sourceDpi, targetDpi)
            config.smallestScreenWidthDp = UiScaleInput.windowSizeDp(config.smallestScreenWidthDp, sourceDpi, targetDpi)
        }

        @JvmStatic
        @Throws(PackageManager.NameNotFoundException::class)
        @Suppress("DEPRECATION")
        fun getVersion(): Int =
            context!!.packageManager.getPackageInfo(context!!.packageName, 0).versionCode

        /**
         * 是否 Debug 构建。
         * 用 BuildConfig.DEBUG（编译期常量）而不是比较 BUILD_TYPE 字符串：前者能被 R8
         * 常量折叠，从而把 debug-only 分支整体 strip；后者是运行期判断，永远消除不掉（审计 M12-d）。
         */
        @JvmStatic
        fun isDebugBuild(): Boolean = BuildConfig.DEBUG

        /**
         * 是否抑制「自动弹出的教程与信息提示」。
         *
         * Debug 构建下返回 true：调试包每次冷启动都会被一串弹窗按固定顺序糊满屏幕
         * （更新日志 → 公告 → 全屏教程 → 隐私说明 → 免责声明），手测与页面自动化都得先
         * 手动点掉它们才看得到目标页——`docs/review/fix-progress.md` §1 那条
         * 「26.11.16 反馈页顶栏补返回箭头（#174）」的 L1 就是因为「首启弹窗串行占屏」
         * 没能在模拟器里打开目标页。这里收一个统一门面，各调用点自己判一次。
         *
         * 命中范围（括号里是调用点）：
         * - 教程：全屏 GUIDE / NOTICE 与页面滑动 HINT（BaseActivity.autoTriggerTutorial）；
         *   「设置 → 教程」里的教程管理页走的是点击，不经过这里，debug 下仍能手动看；
         * - 启动信息：升级后的更新日志页（SplashActivity）、自建公告（TerminalApi.checkAnnouncement）、
         *   免责声明与「夜深了」提醒（AppInfoApi.showStartupNotices）、BETA 通道包的警告
         *   （AppInfoApi.check，那一行用的 ToolsUtil.isDebugBuild 判的其实是「非 stable 通道」）；
         * - 隐私说明闸门（SplashActivity.proceedSplashFlowWithPrivacyGate）：debug 直接进主流程。
         *   刻意**不写**「已同意」——匿名统计因此仍按未同意处理，不会上报；
         * - 首次使用引导：播放器片头片尾跳过引导（PlayerActivity.maybeShowSkipGuide）、
         *   视频详情页第一次点播放时的说明（VideoInfoFragment.playClick）。
         *
         * 不在范围内、刻意保留：强制更新拦截（功能性拦截，不是弹窗）、首启初始化向导
         * （SetupUIActivity，整页向导）、下载时请求通知权限（系统能力，测权限流程要用）。
         *
         * 与 [isDebugBuild] 一样用 BuildConfig.DEBUG（编译期常量），Release 里整段被折叠掉。
         */
        @JvmStatic
        fun isAutoPopupSuppressed(): Boolean = BuildConfig.DEBUG

        /**
         * UETool 悬浮窗请求码（入口 Activity onActivityResult 使用）。
         *
         * 原先这几个 UETool 辅助方法挂在 [BiliTerminalApp] 上——那是个从未被实例化的
         * Application 死类（Manifest 的 Application 一直是 [BiliTerminal]），
         * 只有 SplashActivity 借它的 companion 当工具类用（审计 M13-e）。
         * 现收拢到真正的 Application 类里，死类已删除。
         */
        @JvmStatic
        val REQUEST_OVERLAY_PERMISSION_FOR_UETOOL = 10086

        /**
         * 检查是否拥有系统悬浮窗绘制权限（兼容 Android M 以下）。
         * @param context 任意可用 Context（通常传 Activity）
         */
        @JvmStatic
        fun canDrawOverlaysCompat(context: Context): Boolean {
            return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
        }

        /**
         * 跳转到系统设置页申请悬浮窗权限。
         *
         * <p>26.10.18：和 [com.RobinNotBad.BiliClient.util.FileUtil.requestStoragePermission] 同一个坑——
         * 手表 ROM 可能**根本没有**这个设置页，裸 `startActivityForResult` 抛
         * `ActivityNotFoundException` 会把启动页带崩。拉不起来就只提示，并返回 false 让调用方
         * **继续启动流程**（否则启动页会一直等一个永远不会到来的 `onActivityResult`）。
         *
         * @return 是否成功拉起设置页
         */
        @JvmStatic
        fun requestOverlayPermission(activity: Activity): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !canDrawOverlaysCompat(activity)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${activity.packageName}")
                )
                try {
                    activity.startActivityForResult(intent, REQUEST_OVERLAY_PERMISSION_FOR_UETOOL)
                    return true
                } catch (e: Exception) {
                    // 不只 ActivityNotFoundException：该页存在但未导出时抛 SecurityException，处理方式相同
                    Logu.w("overlay-perm", "悬浮窗设置页拉不起来：${e.javaClass.simpleName}")
                    MsgUtil.showMsgLong(UiText.of("此设备打不开悬浮窗权限设置页，UETool 调试悬浮窗不可用"))
                    return false
                }
            }
            return false
        }

        /**
         * 显示 UETool 调试悬浮窗（仅 Debug 构建有真实实现；Release 依赖 uetool-no-op 空实现）。
         */
        @JvmStatic
        fun showUEToolMenu() {
            if (isDebugBuild()) {
                try {
                    UETool.showUETMenu()
                } catch (e: Exception) {
                    // 兜底：防止 WindowManager / Context 异常导致应用崩溃
                    e.printStackTrace()
                }
            }
        }

        @JvmStatic
        fun jumpToVideo(context: Context, aid: Long) {
            TerminalContext.getInstance().enterVideoDetailPage(context, aid)
        }

        @JvmStatic
        fun jumpToVideo(context: Context, bvid: String) {
            TerminalContext.getInstance().enterVideoDetailPage(context, bvid)
        }

        @JvmStatic
        fun jumpToArticle(context: Context, cvid: Long) {
            TerminalContext.getInstance().enterArticleDetailPage(context, cvid)
        }

        @JvmStatic
        fun jumpToUser(context: Context, mid: Long) {
            val intent = Intent()
            intent.setClass(context, UserInfoActivity::class.java)
            intent.putExtra("mid", mid)
            // 非 Activity 的 Context 必须带 NEW_TASK：深链的异步落点用的是应用 Context
            // （入口页 GetIntentActivity 在 onCreate 里就 finish 了，见反馈 #478），不带会直接抛
            if (context !is android.app.Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        /**
         * 日志开关（两个进程都要设：崩溃页自己也会打日志）
         *
         * <p>26.10.14 起这里同时负责「Agent 测试模式」的落地：开关本身只是 SharedPreferences 里的一个布尔，
         * 真正影响行为的三处（[Logu] 的日志级别与落盘、[NetWorkUtil.HTTP_TRACE]、[AGENT_TEST_MODE]）
         * 都在这里一次性写入，保证「改开关」与「生效」是同一处代码——agent 通过调试桥改完立即调本方法即可。
         */
        @JvmStatic
        fun applyLogSwitches() {
            val debugBuild = isDebugBuild()
            // -PdiagLog=true 的诊断包：Debug 构建里强制全级别 + 公共 Download 全量落盘。
            // release 分支 DIAG_FULL_LOG 恒 false，R8 会把整个分支折叠掉。
            val diagFullLog = debugBuild && BuildConfig.DIAG_FULL_LOG

            // Agent 模式只在 Debug 构建下有意义：release 里 debugBuild 是编译期常量 false，
            // R8 会把整段折叠掉，开关即使被写进 SharedPreferences 也不产生任何效果。
            val agentMode = diagFullLog || (debugBuild && SharedPreferencesUtil.getBoolean(SettingsKeys.DEV_AGENT_MODE, false))
            AGENT_TEST_MODE = agentMode

            Logu.AGENT_MODE = agentMode
            Logu.LOGV_ENABLED = agentMode || SharedPreferencesUtil.getBoolean(SettingsKeys.DEV_LOGV, debugBuild)
            Logu.LOGD_ENABLED = agentMode || SharedPreferencesUtil.getBoolean(SettingsKeys.DEV_LOGD, debugBuild)
            Logu.LOGI_ENABLED = agentMode || SharedPreferencesUtil.getBoolean(SettingsKeys.DEV_LOGI, debugBuild)

            // 诊断包改写公共 Download 的 rebili-full.log；此时不再双写应用专属 rebili.log。
            Logu.FULL_LOG_TO_PUBLIC = diagFullLog

            // 落盘默认随 Agent 模式打开（dev_log_file 默认 true）：agent 常在没有 adb 连接的场景下
            // 事后取证，只靠 logcat 会什么都拿不到。release 下 agentMode 恒 false，永不落盘。
            Logu.LOG_TO_FILE = !diagFullLog && agentMode && SharedPreferencesUtil.getBoolean(SettingsKeys.DEV_LOG_FILE, true)

            // HTTP 追踪只在 Agent 模式下开：它会给每次请求做一次响应体 peek，属于纯观测开销。
            // 诊断包也开，保证崩溃前的请求上下文完整（内容仍走脱敏与单行 4000 字上限）。
            NetWorkUtil.HTTP_TRACE = agentMode

            if (agentMode) {
                Logu.i("BiliTerminal", "Agent 测试模式已开启：日志全量+落盘=${Logu.LOG_TO_FILE}，HTTP追踪=${NetWorkUtil.HTTP_TRACE}")
            }
        }
    }

    /**
     * 崩溃页 `CatchActivity` 所在进程的后缀（见 AndroidManifest 里它的 `android:process`）
     */
    private val errorProcessSuffix = ":error_activity"

    /**
     * 取当前进程名。
     *
     * 26.10.04 批次 3（B8）：minSdk 19 用不了 API 28 才有的 `Application.getProcessName()`，
     * 只能读 `/proc/self/cmdline`——内核把进程名按 NUL 结尾写进去，`readLine` 会把那个 NUL 一起带回来。
     */
    private fun currentProcessName(): String = try {
        java.io.RandomAccessFile("/proc/self/cmdline", "r").use { file ->
            file.readLine()?.trimEnd('\u0000') ?: packageName
        }
    } catch (e: Exception) {
        packageName
    }

    /**
     * minSdk 19（< 21）时 Dalvik 只加载 `classes.dex`，剩下的 dex 必须在 `attachBaseContext`
     * 阶段手动装进 ClassLoader，否则一碰后面的类就是 `ClassNotFoundException`。
     * minSdk 提回 21 后连同 `androidx.multidex` 依赖一起删掉。
     */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        MultiDex.install(this)
    }

    private val feedbackPrompt = FeedbackReplyPrompt(resumedActivity, ::showFeedbackPrompt)
    private var lastFeedbackDialog = WeakReference<Dialog>(null)
    private var lastFeedbackDialogCount = 0

    // resume 不代表窗口已经获得焦点；在分发焦点事件之后再尝试，届时重新验证宿主。
    private val feedbackWindowFocus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        if (focused && feedbackPrompt.hasPending) {
            CenterThreadPool.runOnUiThread { feedbackPrompt.tryDeliver() }
        }
    }

    override fun onCreate() {
        super.onCreate()

        // 反馈 #511：Toast 的「有没有可见前台」判据靠生命周期回调，必须在任何页面创建前装上；
        // 错误进程分支也要装（崩溃页 CatchActivity 同样会弹提示），install 幂等。
        SafeToast.install(this)

        // 26.10.04 批次 3（B8）：崩溃页跑在独立进程 :error_activity 里，这里只做**最小初始化**——
        // 够让崩溃页把堆栈显示出来即可。其余（教程键迁移、性能检测、强制更新、未读轮询、
        // 自动更新检查、全局异常捕获）全部不碰：主进程刚崩溃、随时会被 killProcess，
        // 错误进程里再跑网络与磁盘逻辑，只会把"崩溃页都打不开"变成第二种崩溃。
        if (currentProcessName().endsWith(errorProcessSuffix)) {
            if (context == null) {
                SharedPreferencesUtil.sharedPreferences = getSharedPreferences("default", MODE_PRIVATE)
                // 暗色 / 亮色模式：错误进程同样要在任何 Activity 创建前告诉 AppCompat。
                // 少这一句时 AppCompat 在 attachBaseContext2 里按**系统**夜间位重写 uiMode
                // （手表与大部分手机报 NIGHT_NO），资源就落到 values-notnight 的亮色取值；
                // 而 ColorScheme.applyWindowTheme 仍按用户偏好取暗色底色，于是「黑底 + 亮卡片 +
                // 深色文字」混搭，崩溃页在暗色下几乎看不清（26.11.29 实测复现）。
                ColorMode.applyGlobal()
                context = getFitDisplayContext(this)
                applyLogSwitches()
            }
            return
        }

        if (context == null) {
            SharedPreferencesUtil.sharedPreferences = getSharedPreferences("default", MODE_PRIVATE)
            // 暗色 / 亮色模式：在任何 Activity 创建前告诉 AppCompat（否则它会按系统夜间位重写）
            ColorMode.applyGlobal()
            context = getFitDisplayContext(this)

            // 教程系统重构：一次性把旧键迁移到新 id（旧系统拿数组下标当 tag 且错位，详见 docs/tutorial-system-redesign.md）
            TutorialStore.migrateLegacyKeys()

            // 播放器「显示方式」旧存档迁移：早期设置页按布尔写、播放器按字符串读，
            // 老用户的存档是 Boolean，`getString` 会撞 SharedPreferencesUtil 的类型保险丝拿到空串、
            // 静默回落默认值（用户观感就是「设置失效」）。这里在启动时一次性改成规范字符串，
            // 已经是规范串或认不出来的原样不动（迁移规则见 PlayerDisplayModePolicy.migrateLegacy）。
            val displayRaw = SharedPreferencesUtil.readForStringMigration(SettingsKeys.PLAYER_DISPLAY)
            val displayMigrated = PlayerDisplayModePolicy.migrateLegacy(displayRaw)
            // Debug 包留一行取证：现场（用户日志/调试桥 logs）能看到这个键当初是什么类型、有没有迁成功
            if (BuildConfig.DEBUG) {
                Logu.d("BiliTerminal", "显示方式存档：raw=${displayRaw?.javaClass?.simpleName} 迁移结果=$displayMigrated")
            }
            if (displayMigrated != null) {
                SharedPreferencesUtil.putString(SettingsKeys.PLAYER_DISPLAY, displayMigrated)
            }

            // 静音播放「系统音量置零」的启动兜底：待还原记录还在 = 上次退出播放页没还原成
            // （进程被杀/崩溃/直接 killProcess 都不会走 onDestroy）。记录是同步落盘的，
            // 所以这里越早试越好，且失败不清记录、下次启动还能再试。
            val muteVolumeRestored = MediaVolumeRestorer.restoreIfPending(this)
            if (muteVolumeRestored >= 0) {
                Logu.i("BiliTerminal", "静音播放遗留的系统媒体音量已还原到 $muteVolumeRestored")
            }

            // 伪装静音的同款兜底（26.12.13）：伪装页被杀/崩溃时它的 onDestroy 不会跑，
            // 媒体音量就停在 0。记录同样是同步落盘的，这里尽早还原一次。
            DisguiseSilencer.resetOnProcessStart(this)

            // 初始化性能管理器 - 设备检测与自适应优化
            PerformanceManager.init(this)

            // 低电量提醒（26.12.08）：只注册 ACTION_BATTERY_CHANGED 粘性广播，不轮询、不加权限；install 幂等
            BatteryLowAlert.install(this)

            // 使用时长统计（26.12.12）：「观看报告」里的「用 App 的时间」靠它，前台计时、按小时落格。
            // 装在主进程（错误进程在上面就 return 了），崩溃页的时间不算使用；install 幂等
            AppUsageTracker.install(this)

            forceUpdateBlocking = SharedPreferencesUtil.getBoolean("force_update_required", false)
            if (forceUpdateBlocking) {
                forceUpdateVersionCode = SharedPreferencesUtil.getInt("force_update_version_code", 0)
                forceUpdateVersionName = SharedPreferencesUtil.getString("force_update_version_name", null)
                forceUpdateDescription = SharedPreferencesUtil.getString("force_update_description", null)
                forceUpdateDownloadUrl = SharedPreferencesUtil.getString("force_update_download_url", null)
                // 已更新到强制要求的版本（安装完成重启后），解除拦截
                try {
                    if (forceUpdateVersionCode > 0 && getVersion() >= forceUpdateVersionCode) {
                        clearForceUpdate()
                    }
                } catch (ignored: PackageManager.NameNotFoundException) {
                }
            }

            registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {

                override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
                    if (forceUpdateBlocking && activity !is UpdateActivity) {
                        val intent = Intent(activity, UpdateActivity::class.java)
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        intent.putExtra("has_config", true)
                        intent.putExtra("version_code", forceUpdateVersionCode)
                        intent.putExtra("version_name", forceUpdateVersionName)
                        intent.putExtra("description", forceUpdateDescription)
                        intent.putExtra("download_url", forceUpdateDownloadUrl)
                        intent.putExtra("force_update", true)
                        activity.startActivity(intent)
                        activity.finish()
                    }
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityResumed(activity: Activity) {
                    // 26.10.09（自建崩溃报告）：崩溃报告里最有用的一条是「崩溃前用户在干什么」，
                    // 而 Android 10 起应用读不到 logcat（READ_LOGS 是系统权限），只能自己记页面轨迹
                    // （见 CrashTrail）。记在 resumed 而不是 created：从返回栈重入某个页面时
                    // created 不会重放，记在 created 会让轨迹断掉。
                    CrashTrail.record(activity.javaClass.simpleName)
                    // 26.10.14：同时留一个弱引用给调试桥——agent 靠它回答「现在停在哪个页面」，
                    // 这是纯 UI 自动化做不到的（手表上 uiautomator 又慢又常拿不到窗口）。
                    resumedActivity.onResumed(activity)
                    activity.window.decorView.viewTreeObserver.addOnWindowFocusChangeListener(feedbackWindowFocus)
                    // 26.10.25：检查更新结果可能在启动页期间就返回，那时不能直接跳更新页
                    // （会被启动页随后的首屏盖住），挂起到这里——首屏 resumed 后再打开。
                    tryShowAutoOpenUpdatePage()
                    // 26.11.16：静默下载完成的提示、以及「我的反馈有新回复」的提示，
                    // 同样要等前台页就绪——启动页期间弹出来会被首屏盖掉。
                    tryPromptSilentInstall()
                    feedbackPrompt.tryDeliver()
                    // 26.11.27：回到前台也顺手查一次新回复（30 分钟节流），否则常驻不重启的
                    // 手表要等到下次冷启动才知道开发者回复了
                    checkFeedbackRepliesIfDue(activity)
                }

                override fun onActivityPaused(activity: Activity) {
                    resumedActivity.onPaused(activity)
                    activity.window.peekDecorView()?.viewTreeObserver?.takeIf { it.isAlive }
                        ?.removeOnWindowFocusChangeListener(feedbackWindowFocus)
                    val dialog = lastFeedbackDialog.get()
                    if (dialog != null && dialog.ownerActivity === activity && dialog.isShowing) {
                        // 先退后台再回包、先弹窗再退后台：两种顺序都不留下后台弹窗。
                        lastFeedbackDialog.clear()
                        try {
                            dialog.dismiss()
                        } catch (e: IllegalArgumentException) {
                            Logu.w("反馈提醒", "宿主窗口已移除：" + e.message)
                        }
                        feedbackPrompt.onPresentationInterrupted()
                    }
                }
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            })

            val errorCatch = ErrorCatch.getInstance()
            errorCatch.init(context)

            applyLogSwitches()

            // 诊断包：把全量日志写入器拉起来（写 Download/rebili-full.log）。
            // 必须在 applyLogSwitches 之后，否则 Logu 还不会把日志路由过来。
            if (BuildConfig.DEBUG && BuildConfig.DIAG_FULL_LOG) {
                PublicLogRecorder.start(this)
                Logu.i("BiliTerminal", "全量诊断日志已开启：" + PublicLogRecorder.filePath())
                Logu.i("BiliTerminal", "版本=" + BuildConfig.VERSION_NAME + " SDK=" + android.os.Build.VERSION.SDK_INT +
                        " 机型=" + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
            }

            // 26.11.20（崩溃记录加固）：上次崩溃如果赶上网络不通、或者用户在崩溃页那 3 秒窗口里点了
            // 「退出」，报告已经落在 filesDir/crash_pending/ 里，这里在后台补传最多 3 条。
            // 隐私同意与「自动上报」开关的判定在 retryPending 内部——关掉开关就一个字节都不往外发。
            CenterThreadPool.run { CrashReporter.retryPending(context) }

            // 屏幕数据贡献的冷启动补传：同样在后台、同样限量（每次启动最多 3 条），
            // 授权闸在 retryPendingOnStart 内部——没单独同意过就一条都不传，失败也不影响启动。
            CenterThreadPool.run { DisplayContribution.retryPendingOnStart(context) }

            // #60 老是掉登录：原先只有 SplashActivity 在启动时刷一次 Cookie，而手表常年不冷启动，
            // 进程一直活着就再也没人续期 SESSDATA。这里起一条进程级后台调度（每 5 分钟扫一次，
            // 真正发请求的间隔由 CookieRefreshPolicy 决定：正常 30 分钟，失败指数退避封顶 4 小时），
            // 不阻塞主线程、不引入 WorkManager。放在 context == null 块内，保证一个进程只起一次。
            CookieRefreshScheduler.start()

            // 私有功能在后台静默预热自己的数据（现在是第三方片源规则的静默检查/同步）。
            // 门面只调一声就返回：拉不拉、多久拉一次、要不要发请求都由私有侧自己决定并自带节流；
            // 没有私有功能时是空操作。同样放在 context == null 块内，一个进程只叫一次。
            OptionalFeatures.warmUpOptionalData()

            if (SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.DYNAMIC_UPDATE_CHECK_ENABLE, true)
                && SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) != 0L
            ) {
                CenterThreadPool.run {
                    try {
                        val updateBaseline = SharedPreferencesUtil.getLong("dynamic_update_baseline", 0)
                        val updateNum = DynamicApi.checkDynamicUpdate("all", updateBaseline)
                        SharedPreferencesUtil.putInt(SharedPreferencesUtil.DYNAMIC_UPDATE_NUM, updateNum)
                    } catch (e: IOException) {
                        SharedPreferencesUtil.putInt(SharedPreferencesUtil.DYNAMIC_UPDATE_NUM, 0)
                    } catch (e: JSONException) {
                        SharedPreferencesUtil.putInt(SharedPreferencesUtil.DYNAMIC_UPDATE_NUM, 0)
                    }
                }
            }

            // 未读检查（E）：判据（登录态 / 开关 / 最小间隔 / 单飞）全在 MessageUnreadRefresh 里，
            // 这里只在冷启动踢一脚；回到菜单时的增量刷新由 MenuActivity.onResume 触发。
            // 仍然**不起后台定时器**——手表上后台唤醒的耗电代价远大于「晚几秒看到角标」。
            // 检查失败保留旧值不清零的语义也搬进了 MessageUnreadRefresher.fetch（理由同上）。
            if (MessageUnreadRefresh.shouldCheck(
                    SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.MESSAGE_UPDATE_CHECK_ENABLE, true),
                    SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)
                )
            ) {
                CenterThreadPool.run { MessageUnreadRefresher.checkOnStartup() }
            }

            // C16：追番更新提醒。只在这里检查（用户拍板不做后台定时），失败保持旧快照不清空。
            if (SharedPreferencesUtil.getBoolean(SettingsKeys.BANGUMI_UPDATE_NOTIFY_ENABLE, true)
                && SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) != 0L
            ) {
                CenterThreadPool.run {
                    try {
                        context?.let { BangumiUpdateChecker.checkAndNotify(it) }
                    } catch (e: IOException) {
                        Logu.w("BiliTerminal", "追番更新检查失败: ${e.message}")
                    } catch (e: JSONException) {
                        Logu.w("BiliTerminal", "追番更新检查失败: ${e.message}")
                    }
                }
            }

            // 大会员每日经验自动领取（26.12.12，开关默认关）：同样只在冷启动勾一次、一天最多领一次。
            // 开关 / 登录态 / 大会员判定 / 「今天是否已经领过」全在 VipDailyExperience 里，
            // 未开启时这行只是一次 SP 读 + 立刻返回，不会碰网络。
            CenterThreadPool.run { VipDailyExperience.runOnStartup() }

            checkAppUpdate()
            // 26.11.16：开发者回复后用户完全不知情（反馈详情只能自己点进去看），
            // 所以启动时拉一次「我的反馈」算未读，首屏弹一次提示。
            checkFeedbackReplies()
        }
    }

    private fun checkAppUpdate() {
        if (!SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.AUTO_UPDATE_CHECK_ENABLE, true)) {
            return
        }
        // 强制更新生效中：不重复检查更新，避免网络返回异常或配置变更时误解除拦截
        if (forceUpdateBlocking) {
            return
        }
        CenterThreadPool.run {
            try {
                UpdateManager.checkUpdate(
                    onResult = { config ->
                        if (UpdateManager.hasUpdate(config)) {
                            if (config.isForceUpdate) {
                                forceUpdateVersionCode = config.versionCode
                                forceUpdateVersionName = config.versionName
                                forceUpdateDescription = config.description
                                forceUpdateDownloadUrl = config.downloadUrl
                                forceUpdateBlocking = true
                                SharedPreferencesUtil.putBoolean("force_update_required", true)
                                SharedPreferencesUtil.putInt("force_update_version_code", config.versionCode)
                                SharedPreferencesUtil.putString("force_update_version_name", config.versionName)
                                SharedPreferencesUtil.putString("force_update_description", config.description)
                                SharedPreferencesUtil.putString("force_update_download_url", config.downloadUrl)
                                CenterThreadPool.runOnUiThread {
                                    val intent = Intent(context, UpdateActivity::class.java)
                                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    intent.putExtra("has_config", true)
                                    intent.putExtra("version_code", config.versionCode)
                                    intent.putExtra("version_name", config.versionName)
                                    intent.putExtra("description", config.description)
                                    intent.putExtra("download_url", config.downloadUrl)
                                    intent.putExtra("force_update", true)
                                    context!!.startActivity(intent)
                                }
                            } else {
                                clearForceUpdate()
                                val lastNewVersion = SharedPreferencesUtil.getInt("update_last_new_version", 0)
                                // 26.10.25 用户要求：发现新版本时不再只弹一条 Toast（手表上很容易错过），
                                // 而是直接跳到「检查更新/下载」页，用户点「下载更新」即可。
                                // 26.11.16 静默下载（默认关）：开关打开且当前是 Wi-Fi 时，
                                // 先把包下好再弹「已下载」，否则保持原来的「直接跳更新页」。
                                // 26.11.19 debug 包不弹任何自动提示：连「发现新版本直接跳更新页」也一并免掉，
                                // 否则自动化刚进主页就被拽去更新页；静默下载完成后那条「已下载」提示同理。
                                // 强制更新拦截走上面的 if 分支，是功能性拦截，不受这道门影响。
                                val suppressAutoTips = isAutoPopupSuppressed()
                                if (!suppressAutoTips
                                    && !trySilentUpdateDownload(config)
                                    && UpdateManager.shouldAutoOpenUpdatePage(
                                        config,
                                        UpdateManager.getCurrentVersion(),
                                        lastNewVersion
                                    )
                                ) {
                                    CenterThreadPool.runOnUiThread { requestAutoOpenUpdatePage(config) }
                                }
                            }
                        } else {
                            clearForceUpdate()
                        }
                    },
                    onError = { }
                )
            } catch (e: Exception) {
            }
        }
    }

    /**
     * 静默下载（26.11.16 新增，默认关，开关在「设置 → 关于 → 静默下载更新」）。
     *
     * <p>返回 true 表示这次更新由静默流程接管，调用方不要再走「发现新版本就跳更新页」那条路。
     * 三个前提：
     * 1. 开关打开（默认关——不替用户决定要不要往缓存里塞一个 APK）；
     * 2. 当前是 Wi-Fi——蜂窝下绝不偷偷下安装包，花的是用户的钱，直接退回原来的弹页流程；
     * 3. 更新地址有效。
     *
     * <p>下完之后不自动拉起安装器（用户拍板：先提示「已下载」，点了确认再装）。下载失败的
     * 处理是「退回更新页」，用户至少还能手动重试，不会因为静默流程挂了就永远看不到更新。
     */
    private fun trySilentUpdateDownload(config: UpdateConfig): Boolean {
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.SILENT_UPDATE_DOWNLOAD, false)) return false
        val ctx = context ?: return false
        if (NetworkPlaybackQuality.detectKind(ctx) != NetworkPlaybackQuality.NetworkKind.WIFI) {
            Logu.i("静默更新", "当前不是 Wi-Fi，跳过静默下载")
            return false
        }
        val url = config.downloadUrl
        if (url.isNullOrBlank()) return false

        // 上一次已经下完（进程被杀、或用户当时没点安装）：文件还在就不重下一遍，直接提示装
        if (SharedPreferencesUtil.getInt(KEY_SILENT_UPDATE_VERSION, 0) == config.versionCode) {
            val apk = UpdateManager.currentUpdatePackageFile()
            if (apk != null) {
                promptInstallDownloadedApk(config)
                return true
            }
            // 包被清掉了（存储空间页删过、或系统清了缓存）：按没下过处理
            SharedPreferencesUtil.putInt(KEY_SILENT_UPDATE_VERSION, 0)
        }

        Logu.i("静默更新", "开始静默下载 " + config.versionName)
        silentSavedPath = null
        UpdateManager.downloadApk(
            url = url,
            context = ctx,
            onProgress = { },
            onComplete = { file ->
                SharedPreferencesUtil.putInt(KEY_SILENT_UPDATE_VERSION, config.versionCode)
                Logu.i("静默更新", "静默下载完成：" + file.absolutePath)
                promptInstallDownloadedApk(config)
            },
            onError = { msg ->
                Logu.w("静默更新", "静默下载失败，退回更新页：" + msg)
                requestAutoOpenUpdatePage(config)
            },
            versionName = config.versionName,
            onSaved = { path ->
                silentSavedPath = path
                Logu.i("静默更新", "安装包已另存到 " + path)
            }
        )
        return true
    }

    /** 静默下载完成：先记下，再立刻试一次（可能正卡在启动页，那就等首屏就绪）。 */
    private fun promptInstallDownloadedApk(config: UpdateConfig) {
        pendingSilentInstall = config
        tryPromptSilentInstall()
    }

    /**
     * 前台页就绪时提示「新版本已下载」。
     *
     * <p>用户点「立即安装」才拉起系统安装器——这是用户明确要求的交互：静默下载省掉的是
     * 「等下载」，不是「装不装」这个决定。已经在更新页时不弹（那页自己有下载与进度，叠一个
     * 「已下载」只会互相打脸）。
     */
    private fun tryPromptSilentInstall() {
        val config = pendingSilentInstall ?: return
        val activity = getCurrentActivity() ?: return
        if (activity is SplashActivity) return
        pendingSilentInstall = null
        if (activity is UpdateActivity) return
        val apk = UpdateManager.currentUpdatePackageFile()
        if (apk == null) {
            Logu.w("静默更新", "静默下载的安装包不见了，退回更新页")
            requestAutoOpenUpdatePage(config)
            return
        }
        // 有另存路径就说清楚在哪儿（用户要的就是「装完还能在文件管理器里找到」），没有就用旧文案
        val savedPath = silentSavedPath
        val message = if (savedPath.isNullOrBlank()) {
            activity.getString(R.string.msg_silent_update_ready_body, config.versionName)
        } else {
            activity.getString(R.string.msg_silent_update_ready_body_saved, config.versionName, savedPath)
        }
        try {
            TerminalDialog.confirm(
                context = activity,
                title = activity.getString(R.string.msg_silent_update_ready_title),
                message = message,
                confirmText = activity.getString(R.string.btn_silent_update_install),
                cancelText = activity.getString(R.string.btn_cancel),
                confirmIsDanger = false,
                onConfirm = { UpdateManager.installApk(activity, apk) }
            ).show()
        } catch (e: Exception) {
            Logu.w("静默更新", "提示安装失败：" + e.message)
        }
    }

    /**
     * 启动时查一次「我的反馈」有没有开发者新回复（26.11.16）。
     *
     * <p>用户的原话是「我回复了但用户不知道」——手表上没有可靠的通知权限，所以按用户拍板的方案
     * 走站内提示：首屏弹一次、「我的反馈」入口显示条数、列表项标「新回复」。
     * 失败一律静默：这只是提醒，不能因为它挂了影响启动。
     */
    private fun checkFeedbackReplies() {
        lastFeedbackCheckAt = System.currentTimeMillis()
        CenterThreadPool.run {
            try {
                val list = TerminalApi.getMyFeedback()
                val unread = FeedbackUnread.refreshCount(list)
                // 零也是有效结果，可以撤掉已过期的待提醒条数。
                CenterThreadPool.runOnUiThread { onFeedbackUnreadCount(unread) }
            } catch (e: Exception) {
                Logu.w("反馈提醒", "启动检查反馈回复失败：" + e.message)
            }
        }
    }

    /**
     * 前台页 resumed 时按 30 分钟节流检查一次（26.11.27 新增）。
     *
     * <p>两处直接跳过：
     * - 用户正停在反馈页里 —— 他刚看完，再拉一次只是白耗电（下次离开后补查）；
     * - 距上次检查不足 [FEEDBACK_CHECK_INTERVAL_MS]。
     *
     * <p>跳过时**不刷新时间戳**，所以离开反馈页之后的那次 resume 会立刻补上检查。
     */
    private fun checkFeedbackRepliesIfDue(activity: Activity) {
        if (activity is FeedbackListActivity || activity is FeedbackDetailActivity) return
        if (System.currentTimeMillis() - lastFeedbackCheckAt < FEEDBACK_CHECK_INTERVAL_MS) return
        checkFeedbackReplies()
    }

    /** 后台检查的结果在主线程交给窗口；设备回归可从同一入口送入确定的条数。 */
    internal fun onFeedbackUnreadCount(count: Int) = feedbackPrompt.onUnreadCount(count)

    /** 只在提醒已显示，或用户已在反馈页时消费；失去焦点 / token 则保留到下次。 */
    private fun showFeedbackPrompt(activity: Activity, count: Int): Boolean {
        if (activity.isFinishing || activity.isDestroyed || activity is SplashActivity) return false
        if (activity is FeedbackListActivity || activity is FeedbackDetailActivity) return true
        // 自己的弹窗会拿走焦点。同一条数已送达；不同条数保留到关窗，不叠第二层。
        val previous = lastFeedbackDialog.get()
        if (previous != null && previous.isShowing) {
            return previous.ownerActivity === activity && lastFeedbackDialogCount == count
        }
        val decor = activity.window.peekDecorView() ?: return false
        if (!decor.isAttachedToWindow || !decor.hasWindowFocus()) return false
        return try {
            val dialog = TerminalDialog.confirm(
                context = activity,
                title = activity.getString(R.string.msg_feedback_unread_title),
                message = activity.getString(R.string.msg_feedback_unread_body, count),
                confirmText = activity.getString(R.string.btn_feedback_unread_open),
                cancelText = activity.getString(R.string.btn_cancel),
                confirmIsDanger = false,
                onConfirm = {
                    try {
                        activity.startActivity(Intent(activity, FeedbackListActivity::class.java))
                    } catch (e: Exception) {
                        Logu.w("反馈提醒", "打开我的反馈失败：" + e.message)
                    }
                }
            )
            dialog.setOwnerActivity(activity)
            dialog.show()
            // SafeAlertDialog 遇到失效 token 会静默返回，并不等于提醒已送达。
            if (dialog.isShowing) {
                lastFeedbackDialog = WeakReference(dialog)
                lastFeedbackDialogCount = count
                true
            } else false
        } catch (e: Exception) {
            Logu.w("反馈提醒", "弹出反馈提醒失败：" + e.message)
            false
        }
    }
}
