package com.RobinNotBad.BiliClient.activity.base

import com.RobinNotBad.BiliClient.util.UiText

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.DisplayMetrics
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ListView
import android.widget.RelativeLayout
import android.widget.TextView

import androidx.activity.result.ActivityResultLauncher
import androidx.annotation.Nullable
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.RecyclerView

import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.activity.dynamic.DynamicActivity
import com.RobinNotBad.BiliClient.event.SnackEvent
import com.RobinNotBad.BiliClient.tutorial.TutorialHints
import com.RobinNotBad.BiliClient.tutorial.TutorialPagerActivity
import com.RobinNotBad.BiliClient.tutorial.TutorialStore
import com.RobinNotBad.BiliClient.tutorial.Tutorials
import androidx.fragment.app.Fragment
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.adapter.viewpager.ViewPagerFragmentAdapter
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper
import com.RobinNotBad.BiliClient.ui.widget.TopbarHeightPolicy
import com.RobinNotBad.BiliClient.ui.widget.TopbarCornerInset
import com.RobinNotBad.BiliClient.ui.widget.TopbarIsland
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomGridManager
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceApplier
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.RoundListEffect
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.GlassStyle
import com.RobinNotBad.BiliClient.ui.appearance.ClassicSwitchFactory
import com.RobinNotBad.BiliClient.ui.appearance.ImmersiveMode
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.util.AsyncLayoutInflaterX
import com.RobinNotBad.BiliClient.util.CrashTrail
import com.RobinNotBad.BiliClient.util.DisguiseGesture
import com.RobinNotBad.BiliClient.util.DisguisePrefs
import com.RobinNotBad.BiliClient.util.KeyActionBinder
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.PageMotion
import com.RobinNotBad.BiliClient.util.ReboundMotion
import com.RobinNotBad.BiliClient.util.RightSwipeBack
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.TopbarLongPressPrefs
import com.RobinNotBad.BiliClient.util.UiScaleInput
import com.RobinNotBad.BiliClient.util.ViewCapabilityProbe
import com.RobinNotBad.BiliClient.util.view.EditorEnterKeyGuard
import com.RobinNotBad.BiliClient.util.view.PaddingSettings
import com.RobinNotBad.BiliClient.util.view.ReadingContour
import com.RobinNotBad.BiliClient.util.view.ScreenBand
import com.RobinNotBad.BiliClient.util.view.RoundGeometry
import com.RobinNotBad.BiliClient.util.view.RoundInsets
import com.RobinNotBad.BiliClient.util.view.WatchChrome

import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode


/**
 * 「顶栏居中」的标题几何：距顶边距离、标题块目标宽度、右侧按钮预留宽度（dp）。
 *
 * 19dp 是设计稿 `design/watch-bars/spec.html` 定的两行布局：时钟行占 0~16dp、标题行 19~33dp。
 * 块宽目标 116dp，实际取「该行弦宽」（180dp 圆盘上第 19dp 处弦宽约 110dp）；顶栏右侧另有关闭 /
 * 分享 / 刷新按钮的页面再把块宽减掉 [ROUND_TITLE_SIBLING_DP]，避免标题居中后压到按钮上。
 */
private const val ROUND_TITLE_TOP_DP = 19f
private const val ROUND_TITLE_BLOCK_DP = 116f
private const val ROUND_TITLE_SIBLING_DP = 48f

/** 圆屏下时钟距窗口顶的距离（dp）：圆盘最顶一行的弦宽是 0，时钟不能贴边。 */
private const val ROUND_CLOCK_TOP_DP = 4f

/** 圆屏下标题与时钟之间的间距（dp）。 */
private const val ROUND_TITLE_GAP_DP = 3f

open class BaseActivity : AppCompatActivity() {
    /** Subpixel carry belongs to one scope, target, direction and sensitivity. */
    private val rotaryPixels = RotaryScrollHelper.ScrollAccumulator()

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) rotaryPixels.reset()
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (com.RobinNotBad.BiliClient.util.OptionalFeatures.dispatchOptionalMotion(window.decorView, ev, this)) return true
        val isRotary = RotaryScrollHelper.isRotaryScroll(ev)
        if (!isRotary) rotaryPixels.reset()
        // 表冠判定/轴常量均已编译期内联、API 19+ 安全：不再卡 API 26
        val sdkOk = true
        val enabled = RotaryScrollHelper.isRotaryEnabled(this)
        val pageHandles = rotaryHandledByPage()

        // 分页容器可能保留可见状态的离屏子页。先锁定当前页 scope，避免焦点控件或整棵视图树搜索
        // 先把事件交给别的页；正在编辑时仍按系统方式分发。
        val root: View? = rotaryScrollScope() ?: window?.decorView?.rootView
        // Only inspect editor focus for crown events. Keep single-line input on Android's path.
        // TextView.isSingleLine() is not public before API 29; getMaxLines() is available on API 19.
        val focused: View? = if (isRotary && root != null) root.findFocus() else null
        val editor = focused as? android.widget.EditText
        if (editor != null && editor.maxLines == 1) {
            rotaryPixels.reset()
            return super.dispatchGenericMotionEvent(ev)
        }

        // 普通页面独占消费表冠：只滚竖直目标，不再交给 super，避免水平+竖直同时滚。
        if (RotaryScrollHelper.shouldConsumeRotaryAlone(isRotary, sdkOk, enabled, pageHandles)) {
            val axis = RotaryScrollHelper.rotaryAxisValue(ev)
            if (axis == 0f) {
                rotaryPixels.reset()
                return true
            }
            val direction = if (axis > 0f) -1 else 1
            var target: View? = if (editor != null) {
                RotaryScrollHelper.findEditorScrollTarget(root, editor, direction)
            } else {
                RotaryScrollHelper.findScrollTarget(root, direction)
            }
            val pageEdgeAllowed = editor == null
            val atBoundary = target == null
            if (atBoundary && pageEdgeAllowed) target = rotaryBoundaryTarget(root, direction)
            if (target == null) {
                rotaryPixels.reset()
                return true
            }
            val page = RotaryScrollHelper.pageOfScrollTarget(target, currentRotaryPage(root))
            val percent = RotaryScrollHelper.sensitivityPercent(page)
            val delta = RotaryScrollHelper.rotaryDeltaPx(ev, this, percent / 100f)
            val dy = rotaryPixels.take(editor ?: root, target, percent, delta)
            if (dy == 0) return true
            if (!atBoundary) {
                RotaryScrollHelper.scrollBy(target, dy)
            }
            if (pageEdgeAllowed) onRotaryTargetScrolled(target, dy)
            return true
        }

        // 非表冠事件、未开启表冠滚动或页面自行处理：走系统默认分发
        rotaryPixels.reset()
        return super.dispatchGenericMotionEvent(ev)
    }

    /** Optional terminal scroll target, only after normal page routing found no movable target. */
    protected open fun rotaryBoundaryTarget(root: View?, dy: Int): View? = null

    /** Observes one nonzero, page-owned crown movement (or its selected terminal target). */
    protected open fun onRotaryTargetScrolled(target: View, dy: Int) {}

    /** Classify the selected scope, not another attached/resumed off-screen fragment. */
    private fun currentRotaryPage(selectedRoot: View?): RotaryScrollHelper.RotaryPage {
        for (f in supportFragmentManager.fragments) {
            if (selectedRoot != null && f.view === selectedRoot &&
                f.javaClass.name.endsWith(".reply.ReplyFragment")
            ) {
                return RotaryScrollHelper.RotaryPage.COMMENT
            }
        }
        return RotaryScrollHelper.pageOf(this)
    }

    /**
     * These detail screens keep multiple pager fragments attached. The current item is
     * authoritative even during loading or at its scroll boundary. Never use pager itself
     * as a fallback because that would include off-screen siblings.
     */
    protected fun selectedPagerRotaryScope(pager: ViewPager?, loading: View?): View? {
        val tutorial = findViewById<View>(R.id.text_tutorial_pager)
        if (tutorial != null && tutorial.visibility == View.VISIBLE) return tutorial
        val adapter = pager?.adapter as? ViewPagerFragmentAdapter
        if (adapter != null) {
            val current: Fragment? = adapter.getFragment(pager.currentItem)
            val page = current?.view
            if (page != null && page.isShown) return page
        }
        return loading ?: findViewById(R.id.pageName)
    }

    /** 若页面主动限定表冠范围，只搜索此子树，到列表边界时也不滚动其他子页。 */
    protected open fun rotaryScrollScope(): View? = null

    /**
     * 这些页面自行处理表冠（缩放/换条/翻页/音量），基类让位走 super。
     */
    protected open fun rotaryHandledByPage(): Boolean {
        val name = javaClass.name
        return name.endsWith(".player.PlayerActivity") ||
            name.endsWith(".ImageViewerActivity") ||
            name.endsWith(".video.ShortVideoPlayerActivity") ||
            name.endsWith(".tutorial.TutorialPagerActivity") ||
            name.endsWith(".player.AudioPlayerActivity")
    }

    @JvmField var window_width: Int = 0
    @JvmField var window_height: Int = 0
    // 物理屏幕的宽高（未经「界面边距」裁剪）。圆屏底栏要按真实屏幕的椭圆算弦宽：
    // window_width/window_height 已经减掉了边距，拿它们当表盘直径会把底栏越算越窄。
    @JvmField var screen_width: Int = 0
    @JvmField var screen_height: Int = 0
    @JvmField var old_context: Context? = null
    @JvmField val relayDynamicLauncher: ActivityResultLauncher<Intent> = DynamicActivity.getRelayDynamicLauncher(this)
    @JvmField val editDynamicLauncher: ActivityResultLauncher<Intent> = DynamicActivity.getEditDynamicLauncher(this)
    @JvmField val shareFriendLauncher: ActivityResultLauncher<Intent> = DynamicActivity.getShareFriendLauncher(this)

    /**
     * 编辑动态的结果回调槽。
     *
     * <p>ActivityResultLauncher 只能在 Activity 上注册一次，没有 per-holder 的回调注册点，
     * 而「编辑完怎么刷新这条动态」只有发起方（列表适配器 / 详情页）知道。
     * 于是发起前把回调放这里，结果回来时由 [editDynamicLauncher] 取走并清空。
     */
    @JvmField var pendingDynamicEdit: ((String) -> Unit)? = null

    /**
     * 「分享至消息」选好友的结果回调槽。
     *
     * <p>与 [pendingDynamicEdit] 同一个理由：ActivityResultLauncher 只能在 Activity 上注册一次，
     * 而「选到人之后把哪条动态发给他」只有发起方（列表里的 Holder、详情页）知道。
     * 于是发起前把回调放这里，结果回来时由 [shareFriendLauncher] 取走并清空。
     */
    @JvmField var pendingShareToFriend: ((Long, String) -> Unit)? = null

    @JvmField var force_single_column: Boolean = false

    /**
     * 子类是否**强制**使用带 `windowSwipeToDismiss=false` 的 NoSwipe 主题。
     *
     * 为什么做成钩子而不是让子类在 `onCreate` 里自己 `setTheme`：主题统一在本类
     * [onCreate] 里设置（在 `super.onCreate` 之前），窗口属性在窗口创建时就已生效，
     * 子类事后再调 `setTheme` 既会被这里覆盖、也改不动已经在用的窗口属性。
     *
     * 需要它的场景：短视频页要在应用层实现「右滑进 UP 主页 / 左滑返回」，
     * 必须先吃掉系统窗口层的右滑返回（它直接 `finish()`，不走 `onBackPressed`）。
     */
    protected open val forceNoSwipeTheme: Boolean
        get() = false

    // 记录本 Activity 创建时的「外观版本号」，用于返回前台时检测配色/圆角/字体任一项变更并即时重建。
    // 用单个 Int 而不是逐个比对各设置项：将来再加第 4 个外观模块时不需要改这里。
    private var appliedAppearanceVersion: Int = -1
    private val rightSwipeBack = RightSwipeBack()
    private var blockedRightSwipeOnCreate = false

    // 记录本页面尚未完成的异步 inflate，供 onDestroy 取消。
    // asyncInflate 的布局是在后台线程池里解析的，页面可能在此之前就被关掉；
    // 不持有这个引用就没法在 onDestroy 里调用 AsyncLayoutInflaterX.cancel()，
    // 回调会打到已销毁的页面上（AGENTS.md 记录的坑：cancel() 从未被调用）。
    private var pendingAsyncInflater: AsyncLayoutInflaterX? = null

    override fun attachBaseContext(newBase: Context) {
        old_context = newBase
        super.attachBaseContext(BiliTerminal.getFitDisplayContext(newBase))
    }

    // 用户「界面边距」换算出的像素（左右对称，上下可不同；全 0 表示不启用）。
    // 26.11.02 起不再加在 DecorView 上，见 applyUserPadding 的推导。
    protected open val protectReadingContent: Boolean get() = false
    protected open val allowEdgeToEdgeRoundBottom: Boolean get() = false
    private var readingBounds = false
    private var userPaddingRight = 0
    private var userPaddingH = 0
    private var userPaddingT = 0
    private var userPaddingB = 0

    /**
     * 需要全幅绘制背景的页面可自行把「界面边距」移到内容层。
     * 默认仍给内容容器加边距；系统栏和刘海避让不受此钩子影响。
     */
    protected open val applyUserPaddingToContentContainer: Boolean
        get() = true

    protected fun userContentInsets(): RoundInsets.Insets =
        RoundInsets.Insets(userPaddingH, userPaddingT, userPaddingRight, userPaddingB)

    /**
     * 整页圆屏列表的留白随内容滚动。顶栏仍按用户设置下移，固定底栏和系统栏继续避让。
     * 每次从设置的原值计算，不能把上次布局留下的边距再次累加。
     */
    internal fun prepareRoundViewport(root: View, top: View, fixedBottom: Boolean): Int {
        val content = root.parent as? ViewGroup ?: return 0
        if (content.id != android.R.id.content || !applyUserPaddingToContentContainer || readingBounds) return 0
        val lp = top.layoutParams as? RelativeLayout.LayoutParams ?: return 0
        if (lp.topMargin != userPaddingT) {
            lp.topMargin = userPaddingT
            top.layoutParams = lp
        }
        val bottom = if (fixedBottom) userPaddingB else 0
        if (content.paddingTop != 0 || content.paddingBottom != bottom) {
            content.setPadding(content.paddingLeft, 0, content.paddingRight, bottom)
        }
        return if (fixedBottom) 0 else userPaddingB
    }

    override fun onCreate(@Nullable savedInstanceState: Bundle?) {
        val theme = SharedPreferencesUtil.getString(ColorScheme.PREF_KEY_THEME, ColorScheme.THEME_DEFAULT)
        // 「禁用返回键」为的是拦住手表自带的右滑返回；那只手势在窗口层直接 finish，不走 onBackPressed，
        // 所以这里必须同时换到带 windowSwipeToDismiss=false 的 NoSwipe 主题。
        // 此前只改了 onBackPressed，右滑返回照旧生效——这就是 issue #1 里「全局屏蔽右滑返回失效」。
        blockedRightSwipeOnCreate = RightSwipeBack.isBlocked()
        setTheme(
            ColorScheme.themeResId(
                theme,
                noSwipe = forceNoSwipeTheme || blockedRightSwipeOnCreate ||
                    SharedPreferencesUtil.getBoolean(SettingsKeys.BACK_DISABLE, false)
            )
        )

        // 「横屏模式」只是偏好：Android 8.0 起，窗口不是全屏（分屏 / 悬浮 / 部分手表 ROM 的
        // 卡片式窗口）时调 setRequestedOrientation 会抛 IllegalStateException
        // 「Only fullscreen activities can request orientation」，异常直接打在 onCreate，
        // 页面连开都开不了（26.11.09 反馈：华为 LEO-DLXXU 打开收藏夹分 P 列表连崩 8 次）。
        // 拿不到方向就按系统当前方向走，不能因此让页面打不开。
        try {
            setRequestedOrientation(
                if (SharedPreferencesUtil.getBoolean("ui_landscape", false))
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            )
        } catch (e: IllegalStateException) {
            Logu.w("BaseActivity", "设置屏幕方向失败（窗口非全屏），按系统方向显示：${e.message}")
        }

        super.onCreate(savedInstanceState)

        appliedAppearanceVersion = AppearanceManager.version()

        ColorScheme.applyWindowTheme(this)
        // 界面风格：经典套把卡片 / 按钮 / 单选样式与播放器皮肤换成 PR #48 之前的取值。
        // 必须叠在玻璃质感**之前**——玻璃预设是最外层的观感，仍要盖住卡片与按钮。
        // Material 3（默认）不叠任何覆盖层，applyTo 直接 return。
        UiStyle.applyTo(this)
        // 玻璃质感：给主题叠卡片 / 按钮的覆盖层，必须早于子类的 setContentView（关闭时直接 return）
        GlassStyle.applyTo(this)

        refreshWindowBoundsAndUserPadding()

        applySystemBarInsets()

        // 沉浸式全屏（26.11.14）：隐藏状态栏与导航栏。开关关着时这里把系统栏放回来，
        // 与改造前完全一致，所以不需要在外面判开关。
        ImmersiveMode.apply(this)

        // 部分机型创建缩放上下文失败。兜底仍从 attach 前的系统密度计算，避免重复缩放。
        old_context?.let { original ->
            val target = UiScaleInput.resolveDensityDpi(
                original.resources.displayMetrics.densityDpi,
                SharedPreferencesUtil.getInt(SettingsKeys.DENSITY, UiScaleInput.DENSITY_UNSET),
                SharedPreferencesUtil.getFloat(SettingsKeys.DPI, 1f)
            )
            if (target > 0) setDensity(target)
        }

        // 圆屏列表效果（实验性）：开关关闭时内部直接 return，零开销。
        // 设置在 onCreate 读取，改开关后重新进入页面生效。
        RoundListEffect.install(this)

        // 全局转场动画开关（O7）：关闭时压掉窗口动画并改写 overridePendingTransition。
        // 开关默认关闭，此时 PageMotion.apply 什么都不做，既有行为不变。
        PageMotion.apply(this)
    }

    /** 自行处理方向变化的页面也必须按新窗口尺寸重算用户边距与内容区域。 */
    protected fun refreshWindowBoundsAndUserPadding() {
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val display: Display = windowManager.defaultDisplay
        val metrics = DisplayMetrics()
        if (Build.VERSION.SDK_INT >= 17) display.getRealMetrics(metrics)
        else display.getMetrics(metrics)

        val scrW = metrics.widthPixels
        val scrH = metrics.heightPixels
        screen_width = scrW
        screen_height = scrH
        // 「界面边距」+ 圆屏适配的统一算法（伪装页用的是同一份，别再各抄一遍）
        // 三格（横向 / 上 / 下）与旧「纵向」值的迁移都在 PaddingSettings 里，见反馈 #480
        val padding = PaddingSettings.readPercents()
        val profile = if (protectReadingContent) ReadingContour.current(this) else null
        readingBounds = profile != null
        val insets = if (profile == null) {
            RoundInsets.compute(
                scrW,
                scrH,
                padding.h,
                padding.top,
                padding.bottom,
                RoundScreenCompat.isRoundModeEnabled(this) && !allowEdgeToEdgeRoundBottom
            )
        } else {
            val full = profile.safe(padding)
            RoundInsets.Insets(0, full.top, 0, full.bottom)
        }
        if (profile != null) {
            findViewById<ViewGroup>(android.R.id.content)?.let { ScreenBand.install(it, profile, padding) }
        }
        // 判据必须用 isEmpty：圆屏适配只让出底部（extraBottom）而「界面边距」留默认 0 时，
        // left/top 都是 0，旧写法会把整段跳过，底部补偿与窗口尺寸一起失效。
        val hadPadding = userPaddingRight != 0 || userPaddingH != 0 || userPaddingT != 0 || userPaddingB != 0
        if (!insets.isEmpty) {
            Logu.d("debug", "调整边距")
            window_width = scrW - insets.left - insets.right
            window_height = scrH - insets.top - insets.bottom
            // 边距交给 [applyUserPadding] 加到内容容器上（26.11.02 起不再塞 DecorView 根，
            // 推导见那个方法的注释）。
            userPaddingRight = insets.right
            userPaddingH = insets.left
            userPaddingT = insets.top
            userPaddingB = insets.bottom
        } else {
            window_width = scrW
            window_height = scrH
            userPaddingRight = 0
            userPaddingH = 0
            userPaddingT = 0
            userPaddingB = 0
        }

        // 如果上次有边距、本次为零，也要清掉旧值；首次零边距仍不碰内容容器。
        applyUserPadding(clearOldPadding = hadPadding)
    }

    /**
     * 把用户「界面边距」加到**内容容器** `android.R.id.content` 上（而不是窗口的 DecorView）。
     *
     * <h3>先给推导：标准框架下 padding 本身不会造成触摸偏移</h3>
     * `ViewGroup.dispatchTouchEvent` 判命中走 `isTransformedTouchPointInView`，用的是子 View 的
     * `mLeft / mTop`（= 父 left + padding + margin）与 `dispatchTransformedTouchEvent` 里同一个
     * 偏移量；子 View 的绘制位置也是 `mLeft / mTop`。也就是说 **padding 加在任何 ViewGroup 上，
     * 「画到哪」和「点到哪」永远是同一套坐标**，`setPadding` 的算术不可能把触摸点挪到旁边。
     * 所以反馈 #54（边距>0 时按钮命中偏移、图片双击只抖动）不是这里的加法写错了。
     *
     * <h3>那为什么还要换地方</h3>
     * `DecorView` 是**窗口根**，不是普通布局：它还参与 `setDecorFitsSystemWindows(false)` 的
     * outsets / insets 处理、系统边缘手势区，以及 OEM 的窗口兼容层（反馈设备 HWARC 是 HarmonyOS
     * 手表，Android 应用还要过一层兼容层）。给窗口根塞 padding 属于「非设计用法」，个别框架上
     * 完全可能出现「视觉位置与命中位置对不上」的观感。把边距下沉到普通 FrameLayout 后，窗口根
     * 只保留系统栏 inset（见 [applySystemBarInsets]），边距走的就是标准 ViewGroup 布局与命中路径。
     *
     * <h3>为什么是 content 而不是它的子 View</h3>
     * `android.R.id.content` 是框架的 `ContentFrameLayout`，本身没有布局里声明的 padding；
     * 而它的子 View 是各页面自己的根布局（经常自带 `android:paddingHorizontal` 等），
     * 直接 `setPadding` 会覆盖页面自己的内边距。content 容器在 `setContentView`（含 `asyncInflate`
     * 的二次替换）时**不会被换掉、只换它的子 View**，所以边距只设一次就够；[onContentChanged]
     * 里再兜一次，防止个别 AppCompat 版本在换内容时重排 content 的 padding。
     */
    private fun applyUserPadding(clearOldPadding: Boolean = false) {
        if (!applyUserPaddingToContentContainer) return
        if (!clearOldPadding && userPaddingRight == 0 && userPaddingH == 0 && userPaddingT == 0 && userPaddingB == 0) return
        val content = findViewById<ViewGroup>(android.R.id.content) ?: return
        content.setPadding(userPaddingH, userPaddingT, userPaddingRight, userPaddingB)
        Logu.d(
            "debug",
            "界面边距已应用到内容容器：h=${userPaddingH} t=${userPaddingT} b=${userPaddingB}"
        )
    }

    /**
     * 系统栏避让。
     *
     * [ColorScheme.applyWindowTheme] 里调用了 `setDecorFitsSystemWindows(false)`，内容会绘制到
     * 系统栏（状态栏/导航栏/刘海）下方。此前全工程没有任何 insets 处理，结果是贴底控件与列表
     * 最后一项被导航栏压住。这里把系统栏 inset 叠加到**窗口根**已有的 padding 上；用户自定义的
     * 「界面边距」自 26.11.02 起加在内容容器上（见 [applyUserPadding]），两者互不覆盖。
     *
     * 26.11.14 起系统栏默认被 [ImmersiveMode] 隐藏，此时 systemBars() 的 inset 应为 0，
     * 内容不该再被顶一截——判据见方法内注释。
     */
    private fun applySystemBarInsets() {
        val root = window.decorView.rootView
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            // 沉浸式全屏开着时系统栏是隐藏的，按语义 systemBars() 的 inset 就是 0；但个别 ROM
            // （含 HarmonyOS 兼容层）在栏隐藏后仍会报回栏高，真照它加 padding 就等于在底部
            // 留一条空白——所以这里按开关显式只取 displayCutout（横屏/挖孔仍要避让）。
            val types = if (ImmersiveMode.isEnabled())
                WindowInsetsCompat.Type.displayCutout()
            else
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            val bars = insets.getInsets(types)
            // 阅读页的安全区相对物理屏幕测量，系统栏只补超出已有留白的部分。
            fun extra(bar: Int, pad: Int) = if (readingBounds) maxOf(0, bar - pad) else bar
            view.setPadding(
                baseLeft + extra(bars.left, userPaddingH),
                baseTop + extra(bars.top, userPaddingT),
                baseRight + extra(bars.right, userPaddingRight),
                baseBottom + extra(bars.bottom, userPaddingB)
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    override fun onBackPressed() {
        if (!SharedPreferencesUtil.getBoolean("back_disable", false)) super.onBackPressed()
    }

    /**
     * startActivity 系列统一兜底（26.11.27）。
     *
     * 背景：精简 ROM 与手表上「Intent 认识、但没人能处理它」是常态——没有相册、没有文件管理器、
     * 没有安装器、没有浏览器都出现过（线上崩溃 #63 就是 ACTION_PICK 没人接，见
     * [com.RobinNotBad.BiliClient.activity.user.EditProfileActivity] 的注释）。这类崩溃都发生在
     * 「用户点一下」的回调里，栈顶看不出任何业务逻辑，只有一句
     * ActivityNotFoundException: No Activity found to handle Intent。
     *
     * 这里在基类接住它：提示一句、留一条面包屑，业务代码照常往下走。
     *
     * **只接 [ActivityNotFoundException]**：SecurityException（目标页存在但没导出）是我们自己的
     * 配置错误，吞掉只会把问题藏起来，照常抛。
     *
     * 两个已知边界，写在这里免得后来人以为已经全覆盖：
     * 1. 用 Context 而不是 Activity 起 Intent 的调用点（如
     *    [com.RobinNotBad.BiliClient.util.UpdateManager]），以及 Fragment.startActivityForResult
     *    （走的是另一条内部重载）都不受这里保护，仍需各自兜；
     * 2. 靠捕获本异常来「探测有没有可用目标」的调用点会被这里吞掉，必须改用 [probeStartActivity]。
     */
    override fun startActivity(intent: Intent) {
        try {
            super.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            onNoActivityFor(intent, e)
        }
    }

    override fun startActivity(intent: Intent, @Nullable options: Bundle?) {
        try {
            super.startActivity(intent, options)
        } catch (e: ActivityNotFoundException) {
            onNoActivityFor(intent, e)
        }
    }

    override fun startActivityForResult(intent: Intent, requestCode: Int) {
        try {
            super.startActivityForResult(intent, requestCode)
        } catch (e: ActivityNotFoundException) {
            onNoActivityFor(intent, e)
        }
    }

    override fun startActivityForResult(intent: Intent, requestCode: Int, @Nullable options: Bundle?) {
        try {
            super.startActivityForResult(intent, requestCode, options)
        } catch (e: ActivityNotFoundException) {
            onNoActivityFor(intent, e)
        }
    }

    /**
     * 与 [startActivity] 完全一致，但把「有没有起得来」交回调用方。
     *
     * 给「先打一下、起不来就换招」的调用点用——典型是
     * [com.RobinNotBad.BiliClient.util.ShareSheet] 的「其它app打开 / 系统分享」：起不来就复制链接
     * 兜底。它们若走被兜底的 [startActivity]，会以为已经打开成功，于是**静默地什么都不做**，
     * 那比崩溃更让人摸不着头脑。未找到处理者或外部应用拒绝启动时返回 false。
     *
     * @return true 表示 Intent 已交给系统；false 表示无可用组件或启动被拒绝。
     */
    fun probeStartActivity(intent: Intent): Boolean = try {
        // 不能调用 super.startActivity：Activity.startActivity(Intent) 会继续虚调用本类
        // 的 startActivityForResult 覆写，后者会把 ActivityNotFoundException 吞掉，导致
        // 这里把「没有处理者」误判成 true。直接调用父类的三参重载，绕过本类兜底。
        super.startActivityForResult(intent, -1, null)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        // 外部应用可能存在但不允许当前调用方启动；探测调用点应当把它当成失败继续兜底。
        false
    }

    private fun onNoActivityFor(intent: Intent, e: ActivityNotFoundException) {
        val action = intent.action ?: ""
        val type = intent.type ?: ""
        Logu.w("start", "本机没有能处理该 Intent 的组件：action=" + action + " type=" + type + "（" + e.message + "）")
        // 面包屑：万一页面上还有别的坑一起崩了，崩溃报告里能看到这里先失败过一次
        CrashTrail.record("无处理者: " + action + " / " + type)
        MsgUtil.showMsg(UiText.of(getString(R.string.msg_start_no_handler)))
    }

    fun setPageName(name: String) {
        val textView = findViewById<TextView>(R.id.pageName)
        textView?.text = name
    }

    fun setTopbarExit() {
        val view = findViewById<View>(R.id.top) ?: return
        // 首选框架能力：部分手表框架裁掉了 hasOnClickListeners()，探测失败就退回自己的标志位。
        // 两条路都保证「同一个 Activity 实例只装一次监听器」。
        val installed = ViewCapabilityProbe.probeBoolean(view, "hasOnClickListeners") { name, e ->
            Logu.d("view-probe", "$name 在本机不可用，已降级：${e.javaClass.simpleName}")
        } ?: topbarExitInstalled
        if (installed) return
        topbarExitInstalled = true
        view.setOnClickListener {
            if (Build.VERSION.SDK_INT < 17 || !isDestroyed) {
                finish()
            }
        }
        Logu.d("debug", "set_exit")
    }

    /** 自绘顶栏可覆盖此值，让标题和该页的专用按钮使用同一套布局。 */
    protected open val roundTopbarEnabled: Boolean
        get() = RoundScreenCompat.isTopbarRoundEnabled(this)

    // 只处理共用顶栏。播放器和短视频也有 top，但使用独立布局。
    protected fun applyTopbarCornerInset(roundMode: Boolean = roundTopbarEnabled) {
        val bar = findViewById<ViewGroup>(R.id.top) ?: return
        if (bar.findViewById<View>(R.id.pageName)?.parent !== bar) return
        val raw = SharedPreferencesUtil.getInt(SettingsKeys.TOPBAR_CORNER_INSET, 0)
        // onStart 和设置页实时预览都会调用，只增减本设置贡献的部分。
        val previous = bar.getTag(R.id.tag_topbar_corner_inset) as? Int ?: 0
        val next = TopbarCornerInset.nextPadding(
            bar.paddingLeft,
            bar.paddingRight,
            previous,
            raw,
            resources.displayMetrics.density,
            roundMode
        )
        if (next.appliedPx == previous) return
        bar.setPadding(next.left, bar.paddingTop, next.right, bar.paddingBottom)
        bar.setTag(R.id.tag_topbar_corner_inset, next.appliedPx)
    }

    fun setRound() {
        WatchChrome.apply(this)
        val roundMode = roundTopbarEnabled
        applyTopbarCornerInset(roundMode)
        // 正文的发布时间也叫 timeText。顶栏置前后，整窗查找会先命中正文。
        val bar = findViewById<ViewGroup>(R.id.top)
        val pagename = bar?.findViewById<TextView>(R.id.pageName)
        val clock = bar?.findViewById<TextView>(R.id.timeText)
        if (pagename != null) {
            pagename.maxLines = 1
            pagename.ellipsize = TextUtils.TruncateAt.END
            if (roundMode) {
                try {
                    // 时钟的宿主容器：现在所有布局里 top 都是 RelativeLayout、时钟直接挂在它下面。
                    // 但这里仍按【真实父容器】决定 LayoutParams 类型 —— 26.11.01 之前首页
                    // (`activity_simple_main_refresh`) 把时钟套在 menuArea(LinearLayout) 里，
                    // 拿到的是 LinearLayout.LayoutParams，加不了 RelativeLayout 规则，圆屏模式下
                    // 时钟就一直钉在最右、被圆盘切掉；那层多余的 LinearLayout 已删掉。
                    // 保留按父容器判型是为了防将来再出现同样的嵌套：给 LinearLayout 的子 View 塞
                    // RelativeLayout.LayoutParams，LinearLayout.measureHorizontal 强转时必崩
                    // （ClassCastException，且抛在 measure 阶段，外面的 try 根本兜不住）。
                    clock?.let { clockView ->
                        val clockParams = newTopbarParams(clockView)
                        if (clockParams is RelativeLayout.LayoutParams) {
                            clockParams.removeRule(RelativeLayout.START_OF)
                            clockParams.removeRule(RelativeLayout.LEFT_OF)
                            clockParams.removeRule(RelativeLayout.END_OF)
                            clockParams.removeRule(RelativeLayout.RIGHT_OF)
                            clockParams.removeRule(RelativeLayout.ALIGN_PARENT_END)
                            clockParams.removeRule(RelativeLayout.ALIGN_PARENT_RIGHT)
                            clockParams.removeRule(RelativeLayout.CENTER_VERTICAL)
                            clockParams.addRule(RelativeLayout.CENTER_HORIZONTAL)
                            // 圆盘最顶上一行的弦宽只有 0：把时钟往下挪一点点，别让它的大字上半截
                            // 落在弧外。灵动岛开着时它自己还会按胶囊宽度再下沉一次（两处都只往下推）
                            clockParams.topMargin = ToolsUtil.dp2px(ROUND_CLOCK_TOP_DP)
                        }
                        clockView.alpha = 0.85f
                        clockView.layoutParams = clockParams
                        // 只调整位置，字号与非圆屏模式一样沿用布局和主题。
                    }

                    // 标题块按「标题行所在高度的弦宽」限宽（26.12.11 圆屏适配 A 方案）。
                    // 以前是 WRAP_CONTENT + 居中、不设宽度上限：长标题直接长出圆外、两端一起被切，
                    // 连省略号都没有；上面那几行 padding 又被这里的 setPadding 整个覆盖，从来没生效过。
                    val titleTopPx = ToolsUtil.dp2px(ROUND_TITLE_TOP_DP)
                    val wantedPx = if (hasTopbarRightSibling(pagename, clock))
                        ToolsUtil.dp2px(ROUND_TITLE_BLOCK_DP - ROUND_TITLE_SIBLING_DP)
                    else ToolsUtil.dp2px(ROUND_TITLE_BLOCK_DP)
                    val pnParams = newTopbarParams(pagename)
                    val shareVisible = bar.findViewById<View>(R.id.btn_share)?.visibility == View.VISIBLE
                    if (pnParams is RelativeLayout.LayoutParams) {
                        // 有 5 份顶栏把标题约束在右侧按钮（分享 / 刷新 / 全屏）左边；圆屏下改成整体居中，
                        // 这些约束必须摘掉，否则 CENTER_HORIZONTAL 与 toStartOf 打架、位置随厂商实现漂移。
                        pnParams.removeRule(RelativeLayout.START_OF)
                        pnParams.removeRule(RelativeLayout.END_OF)
                        if (shareVisible) {
                            // 圆屏分享在时钟下一行靠右；标题同一行靠左，不居中压到分享。
                            pnParams.removeRule(RelativeLayout.CENTER_HORIZONTAL)
                            pnParams.addRule(RelativeLayout.ALIGN_PARENT_START)
                        } else {
                            pnParams.addRule(RelativeLayout.CENTER_HORIZONTAL)
                        }
                    }
                    pnParams.width = ViewGroup.LayoutParams.WRAP_CONTENT
                    pnParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    val screenW = if (screen_width > 0) screen_width else window_width
                    val screenH = if (screen_height > 0) screen_height else screenW
                    pnParams.marginStart = if (shareVisible) {
                        RoundGeometry.sideInsetPx(screenW, screenH, titleTopPx.toFloat())
                    } else {
                        0
                    }
                    pnParams.marginEnd = 0
                    pnParams.topMargin = titleTopPx
                    pnParams.bottomMargin = 0
                    pagename.layoutParams = pnParams
                    // 限宽交给 maxWidth：短标题仍按内容宽度居中，长标题到块宽为止出省略号。
                    pagename.maxWidth =
                        RoundGeometry.fitWidthPx(window_width, wantedPx, titleTopPx.toFloat())
                    pagename.setPadding(0, 0, 0, 0)
                    // 时钟的真实高度由字体 / 主题决定（同一份布局在经典风格里时钟更大），
                    // 固定 19dp 只是「时钟在最矮时」的下限：排完版再按时钟底边把标题往下推一次。
                    pagename.post {
                        val clockView = clock ?: return@post
                        val lp = pagename.layoutParams as? RelativeLayout.LayoutParams ?: return@post
                        // 标题下推要看整条顶栏的最下边，而不只是时钟：紧屏大字号时分享按钮
                        // 可能比时钟高。topbarAction 本来就排在标题下面，不能反过来推高标题。
                        var lowest = clockView.bottom
                        if (pagename.parent !== bar || clockView.parent !== bar || !bar.isAttachedToWindow) return@post
                        for (i in 0 until bar.childCount) {
                            val child = bar.getChildAt(i)
                            if (child === pagename || child.id == R.id.topbarAction ||
                                child.id == R.id.refresh_btn || child.visibility != View.VISIBLE) continue
                            lowest = maxOf(lowest, child.bottom)
                        }
                        val share = bar.findViewById<View>(R.id.btn_share)
                        val shareRow = shareVisible && share != null && share.visibility == View.VISIBLE
                        if (shareRow) {
                            // 分享与标题同一行：下边只以时钟为准，左右内缩均按该行在物理屏上的实际
                            // 纵坐标求弦宽，避免 round-466-240 等低密度大 dp 圆屏下硬编码 46dp/56dp 裁切。
                            val gap = ToolsUtil.dp2px(ROUND_TITLE_GAP_DP)
                            val want = maxOf(lp.topMargin, clockView.bottom + gap)
                            val barLoc = IntArray(2)
                            bar.getLocationOnScreen(barLoc)
                            val titleInset = RoundGeometry.relativeSideInsetPx(
                                screenW, screenH, (barLoc[1] + want).toFloat(),
                                barLoc[0], bar.width, isEnd = false
                            )
                            val shareTopInBar = if (share.top > 0) share.top else clockView.bottom + gap
                            val shareInset = RoundGeometry.relativeSideInsetPx(
                                screenW, screenH, (barLoc[1] + shareTopInBar).toFloat(),
                                barLoc[0], bar.width, isEnd = true
                            )
                            var lpChanged = false
                            if (want > lp.topMargin) {
                                lp.topMargin = want
                                lpChanged = true
                            }
                            if (lp.marginStart != titleInset) {
                                lp.marginStart = titleInset
                                lpChanged = true
                            }
                            if (lpChanged) {
                                pagename.layoutParams = lp
                            }
                            val shareLp = share.layoutParams as? RelativeLayout.LayoutParams
                            if (shareLp != null && shareLp.marginEnd != shareInset) {
                                shareLp.marginEnd = shareInset
                                share.layoutParams = shareLp
                            }
                            val available = if (bar.width > 0) {
                                (bar.width - shareInset - share.width - gap - titleInset).coerceAtLeast(0)
                            } else {
                                (share.left - gap - pagename.left).coerceAtLeast(0)
                            }
                            if (available > 0 && pagename.maxWidth != available) {
                                pagename.maxWidth = available
                            }
                            return@post
                        }
                        val want = maxOf(lp.topMargin, lowest + ToolsUtil.dp2px(ROUND_TITLE_GAP_DP))
                        if (want > lp.topMargin) {
                            lp.topMargin = want
                            pagename.layoutParams = lp
                            Logu.d("round", "title pushed to $want (lowest=$lowest)")
                        }
                    }
                    Logu.d(
                        "round",
                        "ok w=$window_width h=$window_height top=$titleTopPx wanted=$wantedPx max=${pagename.maxWidth} sib=${hasTopbarRightSibling(pagename, clock)}"
                    )
                } catch (e: Throwable) {
                    MsgUtil.err(UiText.of("圆屏适配执行错误："), e)
                }
            } else if (pagename.maxWidth != Int.MAX_VALUE) {
                // 圆屏适配关掉后要把限宽摘掉，否则方屏仍按圆盘的窄块截标题
                pagename.maxWidth = Int.MAX_VALUE
            }
        }
        // 顶栏高度是独立设置项（默认 0 = 跟随内容），开没开圆屏都要跑
        applyTopbarHeight(roundMode)
    }

    /**
     * 「顶栏高度」设置项（`SettingsKeys.TOPBAR_HEIGHT`，26.11.11 新增）。
     *
     * <h3>为什么是最小高度</h3>
     * 50 份布局里的 `R.id.top` 都是 `wrap_content`，内容也不都只有标题和时钟
     * （`activity_setting_player_ui` 还多一个 btnFull）。写死高度会在小屏 / 大字号下压扁内容，
     * 所以这里只设 `minimumHeight`：0 = 不干预（默认，与改动前像素级一致），大于 0 才补空白。
     *
     * <h3>为什么触摸范围不用额外代码</h3>
     * 三套顶栏手势（单击 `setTopbarExit`、长按 `setupTopbarLongPressToHome`、双击伪装
     * [DisguiseGesture]）都装在整条 `R.id.top` 上，top 一变高，可点区域自动跟着变。
     *
     * <h3>为什么放在 [setRound] 末尾</h3>
     * 这是「top 一定已经 inflate 完」的两个落点之一：普通布局在 `onStart` 走一次，
     * asyncInflate 的页面在 inflate 回调里补走一次（见 [asyncInflate]）。
     */
    private fun applyTopbarHeight(roundMode: Boolean) {
        val topBar = findViewById<View>(R.id.top) ?: return
        val rawDp = SharedPreferencesUtil.getInt(SettingsKeys.TOPBAR_HEIGHT, TopbarHeightPolicy.DEFAULT_DP)
        val minHeightPx = TopbarHeightPolicy.resolveMinHeightPx(rawDp, resources.displayMetrics.density)
        if (topBar.minimumHeight != minHeightPx) {
            topBar.minimumHeight = minHeightPx
            topBar.requestLayout()
        }
        val center = TopbarHeightPolicy.shouldCenterVertically(
            minHeightPx,
            roundMode
        )
        applyTopbarVerticalCenter(topBar, center)
    }

    /**
     * 顶栏加高后把子 View（标题 / 时钟 / btnFull）竖直居中；关掉设置时再摘掉规则。
     *
     * **为什么圆屏模式不居中**：圆屏适配已经按「时钟在上、标题在下」排好版
     * （[setRound] 给标题算了一个按屏高比例的 topMargin），再叠 `CENTER_VERTICAL`
     * 会让两者重叠。顶栏高度在圆屏下只从下方补空白，不影响原有排版。
     *
     * 只在「当前状态与目标状态不一致」时才改 layoutParams：默认值下每页 `onStart`
     * 都会走这里，无脑重设会白触发一次重布局。
     */
    private fun applyTopbarVerticalCenter(topBar: View, center: Boolean) {
        if (topBar !is ViewGroup) return
        for (i in 0 until topBar.childCount) {
            val child = topBar.getChildAt(i)
            // 只处理能加 RelativeLayout 规则的容器；其余父容器（理论上已不存在）原样不动
            val params = child.layoutParams as? RelativeLayout.LayoutParams ?: continue
            // getRules() 返回的是 IntArray，取出来是原始 int，与 null 比较恒为 true：
            // 旧写法导致 center=false 时每页都白摘一次规则、center=true 时反而永远加不上，
            // 方屏顶栏加高后的竖直居中其实一直没生效。
            val rules = params.getRules()
            val centered = rules.size > RelativeLayout.CENTER_VERTICAL && rules[RelativeLayout.CENTER_VERTICAL] != 0
            if (centered == center) continue
            if (center) params.addRule(RelativeLayout.CENTER_VERTICAL)
            else params.removeRule(RelativeLayout.CENTER_VERTICAL)
            child.layoutParams = params
        }
    }

    /**
     * 顶栏里除标题和时钟之外，还有没有别的可见控件（分享 / 刷新 / 全屏按钮）。
     *
     * 5 份布局把标题约束在右侧按钮左边（`layout_toStartOf`）：`activity_live_info`、
     * `activity_opus_info`（btn_share）、`activity_private_msg`（refresh_btn）、
     * `activity_setting_player_ui`（btnFull）、`activity_simple_refresh`（topbarAction / btn_share）。
     * 圆屏下标题改成整体居中、那几条约束被摘掉，必须同时把块宽留出按钮的位置，否则长标题
     * 会直接压在按钮上。判定放在这里而不是按布局枚举，是为了以后加按钮的页面不用再改 setRound。
     */
    private fun hasTopbarRightSibling(title: View, clock: View?): Boolean {
        val bar = findViewById<ViewGroup>(R.id.top) ?: return false
        for (i in 0 until bar.childCount) {
            val child = bar.getChildAt(i)
            if (child === title || child === clock) continue
            if (child.visibility == View.VISIBLE) return true
        }
        return false
    }

    /**
     * 按顶栏 View 的【真实父容器】类型造一份 LayoutParams。
     *
     * 圆屏适配要把 pageName / timeText 改成 WRAP_CONTENT + 居中，前提是能拿到
     * `RelativeLayout.LayoutParams` 才加得上 `CENTER_HORIZONTAL`。26.11.01 之前
     * `activity_simple_main_refresh` 把时钟套在 `@id/menuArea`(LinearLayout) 里，拿到的是
     * LinearLayout.LayoutParams，规则加不上去，圆屏模式下时钟就留在最右被圆盘切掉 ——
     * 那层多余的 LinearLayout 已经删掉，现在所有顶栏的时钟都是 `@id/top` 的直系子 View。
     *
     * 仍然按【真实父容器】造 params：直接把 RelativeLayout.LayoutParams 塞给 LinearLayout
     * 的子 View，会在下一帧 `LinearLayout.measureHorizontal` 强转时抛 ClassCastException ——
     * 那是 measure 阶段，调用处的 try/catch 兜不住，直接崩（线上崩溃 #68）。
     *
     * 这里只覆盖工程里实际存在的两种容器，其余（FrameLayout 等）退化为 MarginLayoutParams，
     * 至少不会崩。
     */
    private fun newTopbarParams(view: View): ViewGroup.MarginLayoutParams {
        val width = ViewGroup.LayoutParams.WRAP_CONTENT
        val height = ViewGroup.LayoutParams.WRAP_CONTENT
        val current = view.layoutParams
        return when (view.parent) {
            is RelativeLayout -> RelativeLayout.LayoutParams(current ?: RelativeLayout.LayoutParams(width, height))
            is android.widget.LinearLayout -> android.widget.LinearLayout.LayoutParams(
                current ?: android.widget.LinearLayout.LayoutParams(width, height)
            )
            else -> ViewGroup.MarginLayoutParams(current ?: ViewGroup.MarginLayoutParams(width, height))
        }
    }

    /**
     * 兜住平台在「回车推进焦点」时自己抛的 ISE（线上崩溃 #66；成因与判据不一致的两端都在
     * [EditorEnterKeyGuard] 里）。
     *
     * <h3>为什么覆写 dispatchKeyEvent 而不是 onKeyDown / onKeyUp</h3>
     * 崩溃发生在**视图**的 `TextView.onKeyUp` 里，而它是被 `super.dispatchKeyEvent(event)`
     * 一路调到的（`Activity.dispatchKeyEvent` → `PhoneWindow.superDispatchKeyEvent` →
     * `DecorView` → 视图树），只有在这一层包住才能赶在异常冒泡回 `ViewRootImpl`（那里会直接
     * 崩进程）之前接住；`onKeyDown` / `onKeyUp` 是视图消费不掉后才轮到的回调，根本走不到。
     *
     * 只吞「消息原文等于平台那句」的 ISE，其它异常照旧抛出——同名的 ISE 别处可能是真 bug。
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 联动按键（设置项：联动按键 / 绑定表）：命中绑定就在这一层先吃掉，不再往下传。
        // 必须排在 super 之前——音量键在视图树/窗口那一层就被消费了，晚一步永远吃不到。
        // 开关关着或该键没绑定时 handle 立刻返回 false，事件原样走下面的老路径。
        try {
            if (KeyActionBinder.handle(this, event.keyCode, event)) return true
        } catch (t: Throwable) {
            // 动作抛异常只记日志，不许把按键路径上的异常抛给 ViewRootImpl（会崩进程）
            Logu.e("联动按键", "dispatchKeyEvent 处理失败：" + t.message)
        }
        return try {
            super.dispatchKeyEvent(event)
        } catch (e: IllegalStateException) {
            if (!EditorEnterKeyGuard.swallowFocusSearchFailure("BaseActivity", e)) throw e
            true
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (Build.VERSION.SDK_INT < 17 || !isDestroyed) {
                finish()
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    fun report(e: Exception) {
        runOnUiThread { MsgUtil.err(getClassName(), e) }
    }

    private var eventBusInit: Boolean = false
    private var tutorialAutoTriggered: Boolean = false

    // 顶栏两个监听器的「降级标志位」。
    // View.hasOnClickListeners() / hasOnLongClickListeners() 虽然是 API 15+ 的公开 API，
    // 但部分杂牌手表的框架把方法裁掉了，裸调直接 NoSuchMethodError 闪退。现在统一走
    // ViewCapabilityProbe：能调就走框架判断，调不了就退回这两个标志位，功能不受影响。
    private var topbarExitInstalled: Boolean = false
    private var topbarLongPressInstalled: Boolean = false

    /** 顶栏双击伪装延迟装载已重试的次数（见 [installTopbarDisguise]，必须封顶）。 */
    private var topbarDisguiseRetries: Int = 0

    override fun onStart() {
        super.onStart()
        if (this !is InstanceActivity) setTopbarExit()
        setRound()
        // 圆屏适配下把顶栏时钟换成灵动岛；非圆屏开关关闭时内部立即 detach。
        TopbarIsland.attach(this)
        if (eventBusEnabled() && !eventBusInit) {
            EventBus.getDefault().register(this)
            eventBusInit = true
        }
        autoTriggerTutorial()
        setupTopbarLongPressToHome()
        setupTopbarDoubleTapDisguise()
    }

    override fun onStop() {
        // 页面不可见后灵动岛定时器必须停：手表上不能留每秒唤醒。
        TopbarIsland.detach(this)
        super.onStop()
    }

    /**
     * 长按顶栏（整条 `R.id.top`，不只是右侧时间区域）快速打开菜单列表。
     *
     * readme 与 `docs/FEATURES.md` 一直承诺了这个手势，但代码里此前只有视频详情页实现了类似行为
     * （见 `VideoInfoActivity.setupLongPressToRoot`），这里补齐通用实现。
     * 子类若自己接管了顶栏长按（视频详情页），[handlesTopbarLongPress] 返回 true，此处不再安装。
     *
     * 手势本身受 `SettingsKeys.TOPBAR_LONG_PRESS_MODE`（`util/TopbarLongPressPrefs`）控制：
     * 只有「全部页面」模式下普通页面才打开菜单列表；其余模式监听器**仍然安装**，
     * 只是在按下的回调里返回 true 把手势吞掉。
     *
     * 吞手势同样不能让顶栏震一下（反馈 #153）：`View.performLongClick()` 只要监听器返回 true
     * 就会 `performHapticFeedback(LONG_PRESS)`，框架不区分「真执行了动作」还是「只是把长按吃掉」。
     * 所以震动开关必须提前按「本页是否响应」同步，见下方 [syncTopbarLongPressHaptic]。
     */
    private fun setupTopbarLongPressToHome() {
        val topBar = findViewById<View>(R.id.top) ?: return
        syncTopbarLongPressHaptic(topBar)
        // 子类自己接管顶栏长按（视频详情页的「关闭所有详情页」）时，基类不安装通用监听器。
        // 不能只靠 hasOnLongClickListeners() 探测：部分手表框架没有这个方法，探测失败（返回 null）
        // 时这里会覆盖掉子类刚装好的监听器，视频详情页的长按就会莫名变成「打开菜单」。
        if (handlesTopbarLongPress()) return
        // 同上：这个 hasOnLongClickListeners() 就是在手表上抛 NoSuchMethodError 的那个方法
        val installed = ViewCapabilityProbe.probeBoolean(topBar, "hasOnLongClickListeners") { name, e ->
            Logu.d("view-probe", "$name 在本机不可用，已降级：${e.javaClass.simpleName}")
        } ?: topbarLongPressInstalled
        if (installed) return
        if (this is MenuActivity) return
        topbarLongPressInstalled = true
        topBar.setOnLongClickListener {
            // 模式在按下这一刻才读：用户可能在别的页面改完设置再回来，监听器不必重装。
            // 「不响应」与「仅视频详情页」两种模式下本页都必须返回 true 把手势吃掉，不能返回 false——
            // 长按回调返回 false 时 Android 会在抬手时把它回落成一次单击，而顶栏单击是
            // 「退出当前页 / 打开菜单」，等于把用户想关掉的手势换成了另一种误触。
            if (!TopbarLongPressPrefs.isEnabledForNormalPages()) return@setOnLongClickListener true
            val intent = Intent(this, MenuActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            startActivity(intent)
            true
        }
    }

    /**
     * 让顶栏的长按震动跟随「本页此刻是否响应这条手势」（反馈 #153）。
     *
     * **为什么必须由 App 关掉**：长按回调返回 true（吞手势正是靠这个返回值）时，
     * `View.performLongClick()` 会无条件 `performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)`，
     * 于是「模式不适用、什么动作都不执行」的页面照样震一下，用户以为操作生效了。
     * 这个震动没有单独的开关，只能提前改 View 自己的 `isHapticFeedbackEnabled`。
     *
     * **为什么放在 onStart 而不是按下那一刻**：View 的震动开关只能在长按触发**之前**设，
     * 回调里再改已经晚了（框架在回调返回后立刻发震动）。模式只会从别的页面（设置页）改回来，
     * 回到本页必然重走一遍 `onStart` → 本函数，所以与「按下时读模式」等效。
     * 按下时的动作判定仍走 [TopbarLongPressPrefs]，本函数只管震动。
     */
    private fun syncTopbarLongPressHaptic(topBar: View) {
        topBar.isHapticFeedbackEnabled = if (handlesTopbarLongPress())
            TopbarLongPressPrefs.isEnabledForVideoPages()
        else TopbarLongPressPrefs.isEnabledForNormalPages()
    }

    /**
     * 双击顶栏 → 打开伪装页（issue #22，建在 Gitee 侧，GitHub 镜像上没有该编号）。
     *
     * 实现见 [DisguiseGesture]，需求与验收见 `docs/superpowers/specs/2026-10-22-disguise-mode.md`，
     * 本节只处理**本页的安装时序**。
     *
     * 每次 `onStart` 都重新判断一遍：开关可能在别的页面被改过，用户也可能刚关掉它。
     */
    private fun setupTopbarDoubleTapDisguise() {
        topbarDisguiseRetries = 0
        installTopbarDisguise()
    }

    /**
     * 真正的安装逻辑，必要时延迟重试一次。
     *
     * **为什么要重试**：异步 inflate 的页面（`asyncInflate`，20 处）在 `onStart` 时
     * `setContentView` 还没执行完，`findViewById(R.id.top)` 返回 null；直接 return 会让这些页面
     * 首次进入时手势完全无效（退出再进才生效）。
     *
     * **为什么必须限次数**：有 9 个 `BaseActivity` 页面**布局里本来就没有** `R.id.top`
     * （Dialog / ListDialog / Catch / Tutorial / TutorialPager / CaptchaWebView /
     * QRLoginRegister / JumpToPlayer / Download）。无上限的 `post` 会让这些页面
     * 每帧投递一次、一直耗电到页面结束——所以这里封顶 [DISGUISE_INSTALL_MAX_RETRIES] 次、
     * 每次间隔 [DISGUISE_INSTALL_RETRY_MS]，并在页面已经开始销毁时立刻停。
     */
    private fun installTopbarDisguise() {
        if (isFinishing || isDestroyed) return
        val enabled = DisguisePrefs.isEnabled()
        val topBar = findViewById<View?>(R.id.top)
        if (topBar == null) {
            if (enabled && topbarDisguiseRetries < DISGUISE_INSTALL_MAX_RETRIES) {
                topbarDisguiseRetries++
                window?.decorView?.postDelayed(
                    { installTopbarDisguise() },
                    DISGUISE_INSTALL_RETRY_MS
                )
            } else if (enabled) {
                // 本页布局里没有顶栏（11 个页面如此），或视图一直没装好。
                // 留一条痕迹：用户报"这页双击没反应"时，先看这句就知道是"页面没有顶栏"而不是手势坏了。
                Logu.d("disguise", "${getClassName()} 没有 R.id.top，本页不安装双击伪装")
            }
            return
        }
        if (!enabled) {
            DisguiseGesture.detach(topBar)
            return
        }
        DisguiseGesture.install(this, topBar)
    }

    /**
     * 子类是否自己接管了顶栏（`R.id.top`）长按。
     *
     * 视频详情页长按顶栏是「关闭所有详情页」（见 `VideoInfoActivity.setupLongPressToRoot`），
     * 与普通页面的「打开菜单列表」不是同一件事，所以它在 `onCreate` 里自己装监听器、
     * 并让本方法返回 true，基类就不再安装通用监听器。
     *
     * **不要**再靠 `hasOnLongClickListeners()` 探测来避免覆盖：那套探测在裁掉该方法的杂牌手表上
     * 返回 null，基类照样会覆盖子类监听器（视频详情页长按变成打开菜单）。
     */
    protected open fun handlesTopbarLongPress(): Boolean = false

    /**
     * 集中式教程触发：按当前页面类名去 [Tutorials] 注册表里找未读教程。
     *
     * 新增教程只需改注册表，页面本身不用动。旧实现靠每个页面手写
     * `TutorialHelper.showTutorialList(...)` / `showPagerTutorial(...)`，漏写就永不展示
     * （`tutorial_article` 就是这么漏掉的）。
     *
     * 两类教程在这里分流：
     * - 全屏教程（GUIDE / NOTICE）：交给 [TutorialPagerActivity] 分页展示；
     * - 页面滑动提示（HINT）：交给 [TutorialHints] 在宿主页上显示一层文字。
     * 两者可以同页共存（视频详情页就有），提示会避让到全屏教程关闭之后再出现。
     *
     * 每个 Activity 实例只检查一次；教程页自身覆写 [tutorialAutoTriggerEnabled] 返回 false，避免递归。
     */
    private fun autoTriggerTutorial() {
        if (tutorialAutoTriggered) return
        tutorialAutoTriggered = true
        // Debug 包整体静默：全屏教程会把刚拉起的页面盖住，自动化与手测都走不到目标页
        // （判据与完整范围见 BiliTerminal.isAutoPopupSuppressed）。
        // 教程管理页的「重看」直接调 TutorialPagerActivity.start，不经过这里。
        if (BiliTerminal.isAutoPopupSuppressed()) return
        if (!tutorialAutoTriggerEnabled()) return

        val pending = Tutorials.forPage(javaClass).filter { !TutorialStore.isRead(it) }
        if (pending.isEmpty()) return

        val fullScreen = pending.filter { it.isFullScreen }
        val hints = pending.filterNot { it.isFullScreen }
        if (fullScreen.isNotEmpty()) TutorialPagerActivity.start(this, fullScreen)
        // 有全屏教程时先让教程页起来，提示由 TutorialHints 自己避让，不必在这里判断时序
        val hintDelay = if (fullScreen.isEmpty()) 0L else HINT_AFTER_TUTORIAL_DELAY_MS
        hints.forEach { TutorialHints.show(this, it, hintDelay) }
    }

    /** 是否参与教程自动触发。 */
    protected open fun tutorialAutoTriggerEnabled(): Boolean = true

    override fun onResume() {
        super.onResume()
        val blocked = RightSwipeBack.isBlocked()
        // 窗口主题只能在创建时切换。已强制 NoSwipe 的看图、短视频、音频页无需重建。
        if (blocked != blockedRightSwipeOnCreate && !forceNoSwipeTheme &&
            !SharedPreferencesUtil.getBoolean(SettingsKeys.BACK_DISABLE, false)) {
            recreate()
            return
        }
        rightSwipeBack.update(window, blocked)
        // 转场动画开关：窗口属性在回前台时可能被系统重置，这里再按一次开关状态（默认关闭时零开销）。
        PageMotion.apply(this)
        // 沉浸式全屏：系统栏可能已经被系统重新显示出来（弹过系统对话框、从别的页面回来），
        // 回前台按当前开关状态再压一次；开关刚被关掉时这一步也负责把系统栏放回去。
        ImmersiveMode.apply(this)
        // 外观（配色/圆角/字体任一项）在别处被修改后，返回本页时即时重建以应用新外观。
        // 只比一个 Int：三个模块共用一个版本号，详见 AppearanceManager。
        if (appliedAppearanceVersion >= 0 && appliedAppearanceVersion != AppearanceManager.version()) {
            recreate()
            return
        }
        if (eventBusEnabled() && !isFinishing && !isDestroyed) {
            try {
                EventBus.getDefault().getStickyEvent(SnackEvent::class.java)?.let { onEvent(it) }
            } catch (e: Exception) {
                Logu.e("BaseActivity", "Error processing snack event in onResume: ${e.message}")
            }
        }
    }

    override fun onDestroy() {
        rightSwipeBack.clear()
        super.onDestroy()
        // 释放转场动画记录（windowAnimations 是每个窗口各自的属性，记录随页面一起丢）
        PageMotion.forget(this)
        // 取消这个页面还没走完的回弹动画，清掉静态状态里的视图引用
        ReboundMotion.cancel(this)
        TopbarIsland.detach(this)
        // 取消还没交付的异步 inflate：布局在线程池里已经跑起来时无法中断，
        // 但可以让它到达主线程后丢弃结果，避免 setContentView / finishInflate 打在已销毁的页面上。
        pendingAsyncInflater?.cancel()
        pendingAsyncInflater = null
        if (eventBusInit) {
            try {
                EventBus.getDefault().unregister(this)
            } catch (e: Exception) {
                Logu.e("BaseActivity", "Error unregistering event bus: ${e.message}")
            }
            eventBusInit = false
        }
    }

    /**
     * `setContentView` 之后必被触发的钩子，用来套用自定义字体与圆角档位。
     *
     * 选这里是因为它能**同时覆盖**普通布局与 `asyncInflate` 的替换布局，
     * 且只在内容变化时跑一次。两项都未启用/默认时 [AppearanceApplier] 立即返回，零开销。
     */
    override fun onContentChanged() {
        super.onContentChanged()
        AppearanceApplier.applyToContentView(this)
        // 经典风格下开关要换成旧控件：MaterialSwitch 与 SwitchMaterial 是两个类，样式换不了形状。
        // 只能等内容视图 inflate 完再就地换（不能在 super.onCreate 之后装 LayoutInflater.Factory2，
        // AppCompat 已经装过，再装会抛 IllegalStateException）。
        ClassicSwitchFactory.applyTo(findViewById(android.R.id.content))
        // 内容容器若被重排过 padding（个别 AppCompat 版本 / OEM 会在 setContentView 后重置），
        // 这里再兜一次；幂等、只在边距非 0 时才动。
        applyUserPadding()
        // 非线性回弹动画（默认关闭）：新的内容根视图做一次带过冲的入场缩放
        ReboundMotion.animatePageEntrance(this)
    }

    /**
     * 非线性回弹动画（开关默认关闭）：只旁听触摸事件做按压/越界回弹，不消费、不改写事件；
     * 关闭时 [ReboundMotion.observe] 直接返回，行为与之前完全一致。
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) rotaryPixels.reset()
        ReboundMotion.observe(this, ev)
        return super.dispatchTouchEvent(ev)
    }

    @Subscribe(threadMode = ThreadMode.MAIN, sticky = true)
    fun onEvent(event: SnackEvent) {
        if (isDestroyed || isFinishing) return
        try {
            val rootView = window.decorView.rootView
            if (rootView != null) {
                MsgUtil.processSnackEvent(event, rootView)
            }
        } catch (e: Exception) {
            Logu.e("BaseActivity", "Error processing snack event: ${e.message}")
        }
    }

    protected open fun eventBusEnabled(): Boolean {
        return SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.SNACKBAR_ENABLE, true)
    }

    /**
     * 把本页 Resources 的密度改成 [targetDensityDpi]（绝对值）。
     *
     * **正常路径上不该有活干**：密度与字号现在统一由 [BiliTerminal.getFitDisplayContext]
     * （BiliTerminal.kt:207 起）在 `attachBaseContext` 时一次算清，本页 `resources.configuration`
     * 已经是目标值，第一行就早退。留着它是给两种边角兜底：`createConfigurationContext` 抛异常
     * 回落旧 context 的机型，以及 attach 之后设置又被改过。
     *
     * **不许再就地改 `resources.configuration`**（反馈 #225 的核心）：那是 ResourcesImpl 内部的
     * **活**配置对象，改完再 `updateConfiguration(它自己, …)` 时 `Configuration.updateFrom`
     * 是拿它自己跟自己比，`DENSITY_DPI_CHANGED` 这类 changed 位算不出来；而 ResourcesImpl 正是
     * 靠 changed 位决定要不要失效已解析的资源缓存。后果是「配置显示 220、早就缓存下来的尺寸
     * 还是 189」——同一页面上新老两套尺寸并存。`BiliTerminal.kt` 里同类代码早就因为同一个坑
     * 改成「先拷贝再改」（那处注释写明了原因），这里一直是旧写法。
     * （AOSP 源码这次抓不到：raw.githubusercontent.com / android.googlesource.com 都被本机
     * 出网策略拦了，所以依据是仓库内既有注释 + `util/view/ScreenMetrics.kt:7-19` 记录的
     * 「updateConfiguration 后有的 ROM 只改 density 不重算 widthPixels/heightPixels」。）
     *
     * fontScale 与密度**绑定**：接管了密度就不再跟系统字体缩放，口径与
     * [BiliTerminal.getFitDisplayContext] 一致；否则本页 sp 与 [ToolsUtil.sp2px] 会差一个倍数。
     */
    fun setDensity(targetDensityDpi: Int) {
        if (Build.VERSION.SDK_INT < 17) return
        val current: Configuration = resources.configuration
        if (current.densityDpi == targetDensityDpi) return
        // 拷贝一份再改：见上面 KDoc 第二段（不要就地改活配置对象）
        val configuration = Configuration(current)
        BiliTerminal.applyDisplayDensity(configuration, resources.displayMetrics.densityDpi, targetDensityDpi)
        configuration.fontScale = UiScaleInput.resolveFontScale(
            current.fontScale,
            densityChanged = true,
            multiplier = SharedPreferencesUtil.getFloat(SettingsKeys.FONT_SIZE_SCALE, UiScaleInput.FONT_SCALE_DEFAULT)
        )
        @Suppress("DEPRECATION")
        resources.updateConfiguration(configuration, resources.displayMetrics)
    }

    protected fun asyncInflate(id: Int, callBack: InflateCallBack) {
        pendingAsyncInflater?.cancel()
        val inflater = AsyncLayoutInflaterX(this)
        pendingAsyncInflater = inflater
        inflater.inflate(id, null) { view, layoutId, _ ->
            // 布局是在后台线程池里解析的，完成时页面可能已经销毁（本基类有 20 个页面在用）。
            // 对已销毁的页面 setContentView 会失败，而且 onDestroy 里已经 cancel 过，
            // 这里再兜一层守卫，保证回调不会跑到宿主上。
            if (isDestroyed || isFinishing || pendingAsyncInflater !== inflater) return@inflate
            pendingAsyncInflater = null
            setContentView(view)

            // 直接 setContentView 是「硬切」：loading 页被内容页瞬间替换，
            // 低性能手表上转场早已结束，观感就是白屏跳变；这里做一次约 3 帧 / 300ms 的淡入。
            // 实现放在 AsyncLayoutInflaterX.fadeIn（纯代码，不依赖系统动画缩放，也不新增任何 res 资源）。
            AsyncLayoutInflaterX.fadeIn(view) { isDestroyed }

            if (this is InstanceActivity) (this as InstanceActivity).setMenuClick()
            else setTopbarExit()

            setRound()
            // asyncInflate 页面在 onStart 时还没有 R.id.top，这里补一次绑定。
            TopbarIsland.attach(this)
            callBack.finishInflate(view, layoutId)
        }
        // 回调统一投递到主线程。先提交正文解析，让它与主线程创建加载页重叠。
        setContentView(R.layout.activity_loading)
    }

    protected fun interface InflateCallBack {
        fun finishInflate(view: View, id: Int)
    }

    fun getLayoutManager(): RecyclerView.LayoutManager {
        return if (SharedPreferencesUtil.getBoolean("ui_landscape", false) && !force_single_column)
            CustomGridManager(this, landscapeSpanCount())
        else
            CustomLinearManager(this)
    }

    /**
     * 横屏列数。
     *
     * 原来固定 3 列：窄屏（横屏 640dp 左右）上每列不到 210dp，视频卡封面被压得很扁；
     * 平板/大屏又太空。改成按「每列至少 220dp」换算，下限 2 列。
     */
    private fun landscapeSpanCount(): Int {
        val widthDp = resources.configuration.screenWidthDp
            .takeIf { it > 0 }
            ?: (window_width / resources.displayMetrics.density).toInt()
        return maxOf(2, widthDp / 220)
    }

    fun setForceSingleColumn() {
        force_single_column = true
    }

    override fun isDestroyed(): Boolean {
        return lifecycle.currentState == Lifecycle.State.DESTROYED || isFinishing
    }

    fun getClassName(): String {
        return this.javaClass.simpleName
    }

    private companion object {
        /**
         * 顶栏伪装延迟装载的最大重试次数。
         *
         * 有 11 个页面布局里根本没有 `R.id.top`，与「asyncInflate 还没 inflate 完」外观一致，
         * 只能靠重试封顶来区分：20 次 × 50ms = 1 秒，足够慢设备把布局装完，
         * 又没有 top 的页面最多耗 1 秒就彻底停手。
         */
        const val DISGUISE_INSTALL_MAX_RETRIES = 20

        /** 顶栏伪装延迟装载的重试间隔（毫秒）。 */
        const val DISGUISE_INSTALL_RETRY_MS = 50L

        /**
         * 同页既有全屏教程、又有页面滑动提示时，提示的首次尝试延迟（毫秒）。
         *
         * 教程分页页是另一个 Activity，先等它 `onCreate` 把 `isShowing` 置起来，
         * 提示才不会显示在它底下（用户看不到，还会被误记成「已展示」）。
         */
        const val HINT_AFTER_TUTORIAL_DELAY_MS = 500L
    }
}
