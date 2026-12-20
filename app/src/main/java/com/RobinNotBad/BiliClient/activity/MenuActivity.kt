package com.RobinNotBad.BiliClient.activity

import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeModuleSlot
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppThemeStore
import com.RobinNotBad.BiliClient.ui.appearance.theme.MenuSurfaceView
import com.RobinNotBad.BiliClient.ui.appearance.theme.MenuSurfaceContract
import com.RobinNotBad.BiliClient.ui.appearance.theme.SurfaceMenuEntry

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.util.Pair
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.activity.dynamic.DynamicActivity
import com.RobinNotBad.BiliClient.activity.follow.FollowActivity
import com.RobinNotBad.BiliClient.activity.live.RecommendLiveActivity
import com.RobinNotBad.BiliClient.activity.message.MessageActivity
import com.RobinNotBad.BiliClient.activity.search.SearchActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.activity.settings.login.LoginActivity
import com.RobinNotBad.BiliClient.activity.user.BlackroomActivity
import com.RobinNotBad.BiliClient.activity.user.MySpaceActivity
import com.RobinNotBad.BiliClient.activity.user.WatchLaterActivity
import com.RobinNotBad.BiliClient.activity.video.BangumiActivity
import com.RobinNotBad.BiliClient.activity.video.HotSearchActivity
import com.RobinNotBad.BiliClient.activity.video.MovieActivity
import com.RobinNotBad.BiliClient.activity.video.PopularActivity
import com.RobinNotBad.BiliClient.activity.video.PreciousActivity
import com.RobinNotBad.BiliClient.activity.video.RankingActivity
import com.RobinNotBad.BiliClient.activity.video.RecommendActivity
import com.RobinNotBad.BiliClient.activity.video.ShortVideoPlayerActivity
import com.RobinNotBad.BiliClient.activity.video.TimelineActivity
import com.RobinNotBad.BiliClient.activity.video.local.LocalListActivity
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.PlaySession
import com.RobinNotBad.BiliClient.player.PlaySessionStore
import com.RobinNotBad.BiliClient.player.ResumeDetailIntents
import com.RobinNotBad.BiliClient.player.ResumeDetailTarget
import com.RobinNotBad.BiliClient.player.ResumeEntry
import com.RobinNotBad.BiliClient.player.ResumeEntryResolver
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.MenuConfig
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.MessageUnreadRefresh
import com.RobinNotBad.BiliClient.util.MessageUnreadRefresher
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.ui.appearance.MenuStyle
import com.RobinNotBad.BiliClient.ui.appearance.FocusPickerPolicy
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.google.android.material.button.MaterialButton
import java.util.LinkedHashMap
import kotlin.math.abs

class MenuActivity : BaseActivity() {

    override val appearancePageId: String = "menu.main"

    override fun requiredDslPageSlots(): Set<String> = setOf("menu_items")

    override fun provideDslPageSlots(): Map<String, View> {
        val slot = findViewById<View>(R.id.menu_surface_slot) ?: return emptyMap()
        return mapOf("menu_items" to slot)
    }

    private var from: String? = null

    /** 「动态」「消息」两项跟着未读数变；其余项建完就不再动。折叠区里的同名项不登记（同时只能有一个实例）。 */
    private var dynamicItem: MenuItem? = null
    private var messageItem: MenuItem? = null

    /**
     * 未读刷新回到主线程后的回调。
     *
     * <p>必须是**稳定的同一个对象**：它既是回调也可能是观察者表里的键，
     * `MessageUnreadRefresher.unobserve` 按标识移除它。写成字段而不是每次现造 lambda，
     * 就是为了 onPause 里能撤干净（否则静态表会留住已销毁的 Activity）。
     */
    private val unreadObserver: (Int) -> Unit = { total -> applyMessageButtonText(total) }

    companion object {
        val btnNames: Map<String, Pair<String, Class<out InstanceActivity>>> = LinkedHashMap<String, Pair<String, Class<out InstanceActivity>>>().apply {
            put("recommend", Pair(UiText.of("推荐"), RecommendActivity::class.java))
            put("short_video", Pair(UiText.of("短视频"), ShortVideoPlayerActivity::class.java))
            put("popular", Pair(UiText.of("热门"), PopularActivity::class.java))
            // 番剧分区（推荐 / 追番 / 索引 + 动态筛选，26.11.07 新增）
            put(MenuConfig.BANGUMI, Pair(UiText.of("番剧"), BangumiActivity::class.java))
            // 电影分区（复用番剧页实现，只有推荐 + 索引两页签，反馈 #291）
            put(MenuConfig.MOVIE, Pair(UiText.of("电影"), MovieActivity::class.java))
            put("precious", Pair(UiText.of("入站必刷"), PreciousActivity::class.java))
            put("ranking", Pair(UiText.of("全站排行榜"), RankingActivity::class.java))
            put("hotsearch", Pair(UiText.of("热搜"), HotSearchActivity::class.java))
            put("live", Pair(UiText.of("直播"), RecommendLiveActivity::class.java))
            put("timeline", Pair(UiText.of("时间线"), TimelineActivity::class.java))
            // 社区小黑屋 = 封禁公示（26.12.12，内容型栏目；与「我的 → 黑名单」是两回事）
            put(MenuConfig.BLACKROOM, Pair(UiText.of("小黑屋"), BlackroomActivity::class.java))
            put("search", Pair(UiText.of("搜索"), SearchActivity::class.java))
            put("dynamic", Pair(UiText.of("动态"), DynamicActivity::class.java))
            // 关注 UP 的视频投稿（反馈 #513；与「动态」并存，各走各的）
            put(MenuConfig.FOLLOW, Pair(UiText.of("关注"), FollowActivity::class.java))
            put("myspace", Pair(UiText.of("我的"), MySpaceActivity::class.java))
            // 稍后再看（26.11.25 新增，默认关闭；「我的」里的旧入口同时保留）
            put(MenuConfig.WATCH_LATER, Pair(UiText.of("稍后再看"), WatchLaterActivity::class.java))
            put("message", Pair(UiText.of("消息"), MessageActivity::class.java))
            put("local", Pair(UiText.of("缓存"), LocalListActivity::class.java))
            // 短链跳转（26.12.12 用户要求：与私有「扫一扫」分开、入口放到一级页面）
            put(MenuConfig.SHORT_LINK, Pair(UiText.of("短链跳转"), ShortLinkActivity::class.java))
            put(
                MenuConfig.DASHBOARD,
                Pair(BiliTerminal.context?.getString(R.string.dashboard_name).orEmpty(), DashboardActivity::class.java)
            )
            put("settings", Pair(UiText.of("设置"), SettingMainActivity::class.java))
        }

        /**
         * 反射注入可选的私有菜单项（没有私有注入时一项都不加）。
         *
         * 公共构建里 [OptionalFeatures.menuKeys] 为空列表，这里**一项都不加**，
         * 于是 btnNames 与公开构建的 16 项完全一致；菜单设置页（SettingMenuActivity）和
         * 启动页（SplashActivity）都从 btnNames 取显示名与 Class，所以这里注入一次即可全链路生效。
         * 机制见 `docs/optional-features.md`。
         *
         * 26.11.27 起支持**多个**入口（私有侧提供 `menuKeys()` 即可）；老版本私有注入没有
         * 那个方法时，[OptionalFeatures.menuKeys] 会回退成单入口，行为与从前一致。
         */
        init {
            try {
                val context = BiliTerminal.context
                for (key in OptionalFeatures.menuKeys()) {
                    val label = if (context != null) OptionalFeatures.menuLabel(context, key) else null
                    @Suppress("UNCHECKED_CAST")
                    val page = OptionalFeatures.menuActivity(key) as? Class<out InstanceActivity>
                    if (label != null && page != null) {
                        @Suppress("UNCHECKED_CAST")
                        (btnNames as MutableMap<String, Pair<String, Class<out InstanceActivity>>>)[key] =
                            Pair(label, page)
                    }
                }
            } catch (e: Throwable) {
                // 私有功能不可用绝不能影响菜单本身
            }
        }
    }

    private var time: Long = 0

    /**
     * onCreate 里已经建过一次 [buildMenu]，紧随其后的第一次 onResume 不必再建。
     *
     * <p>以前是「onCreate 建一遍 + 第一次 onResume 再建一遍」，进菜单这一下把十几枚
     * MaterialButton、矢量图标、Ripple 底全造两次，慢机上就是一两帧的纯浪费；
     * 之后每次回到前台照旧无条件重建（菜单编排可能被改过，见 onResume 注释）。
     */
    private var skipNextResumeBuild = false
    private val strictMenu by lazy { UiStyle.isStrict() }

    @SuppressLint("MissingInflatedId", "InflateParams")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        keepNativeMenu = savedInstanceState?.getBoolean("menu_surface_use_stock", false) == true
        setContentView(R.layout.activity_menu)
        if (strictMenu) {
            findViewById<TextView>(R.id.pageName).setTextSize(
                TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.strict_title_medium)
            )
            findViewById<TextView>(R.id.timeText).setTextSize(
                TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.strict_body_small)
            )
        }

        time = System.currentTimeMillis()
        Log.e("debug", "MenuActivity onCreate: $time")

        val intent = intent
        from = intent.getStringExtra("from")
        if (from != null) {
            Log.d("debug-menu", from!!)
            if (btnNames.containsKey(from))
                setPageName(btnNames[from]!!.first)
        }

        findViewById<android.view.View>(R.id.top).setOnClickListener { finish() }

        menuLayout = findViewById(R.id.menu_layout)
        menuScroll = findViewById(R.id.menu_scroll)
        hiddenGroup = findViewById(R.id.menu_hidden_group)
        hiddenButtons = findViewById(R.id.menu_hidden_buttons)

        // 聚焦样式：视口高度一变就重算居中留白（横竖屏切换、软键盘收起都可能改高度）
        menuScroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (focusPickerActive) menuScroll.post { ensureFocusPickerLayout() }
        }

        buildMenu()
        // onCreate 建完紧接着就是第一次 onResume，那一次不用重复建
        skipNextResumeBuild = true

        Log.e("debug", "MenuActivity onCreate in: ${System.currentTimeMillis() - time}")
    }

    // ==================== 菜单按钮构建 ====================

    private var pluginMenu: MenuSurfaceView? = null
    private var keepNativeMenu = false

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("menu_surface_use_stock", keepNativeMenu)
    }

    private lateinit var menuLayout: LinearLayout
    private lateinit var menuScroll: com.RobinNotBad.BiliClient.ui.widget.RotaryScrollView
    private lateinit var hiddenGroup: LinearLayout
    private lateinit var hiddenButtons: LinearLayout

    /** 列表末尾那个「更多 / 收起」（由 [buildMenu] 现造，没有可折叠项时是 null）。 */
    private var moreLabel: TextView? = null

    /** 本轮「继续播放」的目的地（构建按钮、点击、长按共用一份，避免每次点都重算）。 */
    private var resumeEntry: ResumeEntry? = null

    /** 本地续播后台解析缓存：只在当前菜单生命周期内复用，避免主线程扫目录。 */
    private var localResumeSession: PlaySession? = null
    private var localResumeEntry: ResumeEntry? = null
    private var localResumeInFlightSession: PlaySession? = null
    private var menuBuildGeneration: Long = 0L

    /** 折叠区当前是否展开（纯界面状态，不持久化；重建按钮时保留）。 */
    private var hiddenExpanded = false

    /** 折叠区延迟创建的候选键与样式（折叠时不创建隐藏控件）。 */
    private var pendingHiddenKeys: List<String> = emptyList()
    private var pendingHiddenStyle: String = MenuStyle.ICON
    private var hiddenViewsPopulated = false
    private val hiddenFocusRows = ArrayList<View>()

    /** 聚焦样式：参与排队的行、上一帧的焦点项、这一帧是否已排队、监听是否已经挂过。 */
    private val focusRows = ArrayList<View>()
    private var focusedRow: View? = null
    private var focusUpdatePosted = false
    private val focusUpdater = Runnable {
        focusUpdatePosted = false
        applyFocus()
    }
    private var focusListenerInstalled = false

    /** 聚焦样式当前是否采用「聚焦框固定在中央、表冠一格切一项」的取法（[buildMenu] 按样式切换）。 */
    private var focusPickerActive = false

    /** XML 里 [R.id.menu_layout] 的内边距，第一次建菜单时记下（相切样式会临时覆盖它）。 */
    private var basePaddingTop = -1
    private var basePaddingBottom = -1

    /** 未读文案的格式串（`%1$s (%2$d)`）：动态和消息共用。 */
    private val unreadFormat: String by lazy { getString(R.string.social_menu_unread_label) }

    /**
     * 菜单里的一项。
     *
     * <p>五种样式（图标行 / 纯文字 / 素列 / 宫格 / 相切）长相差得远，但对页面只有两件事要管：
     * 「改文案」和「改未读」。原来的写法是页面各处攥着 MaterialButton 再 setText，
     * 加了非按钮的行（素列是自造行、相切干脆没有文字）以后那套就接不上了，收成这个薄壳。
     *
     * @param label 文字控件。图标行/纯文字的按钮本身就是 TextView，所以也走这里。
     * @param badge 数字徽标。有它就说明未读写徽标、文字本身不动（素列 / 宫格 / 相切）。
     */
    private class MenuItem(
        val view: View,
        /** 未读为 0 时该显示的字面量（[setUnread] 拿它拼成「动态 (3)」）。 */
        val base: String,
        val label: TextView?,
        val badge: TextView? = null
    ) {
        fun setUnread(count: Int, format: String) {
            if (badge != null) {
                if (count > 0) {
                    badge.text = if (count > 99) "99+" else count.toString()
                    badge.visibility = View.VISIBLE
                } else {
                    badge.visibility = View.GONE
                }
                return
            }
            label?.text = MessageUnreadRefresh.formatCountLabel(base, count, format)
        }
    }

    /**
     * 按当前配置重建整套按钮：主列表 → 折叠区 → 末尾的「更多」。
     *
     * <p>为什么要重建而不是只在 onCreate 建一次：菜单排序页保存后回到菜单，若栈里这个
     * MenuActivity 实例还活着（长按顶栏回菜单用的是 CLEAR_TOP|SINGLE_TOP，不会重建），
     * 页面上留着的还是旧顺序/旧显隐——用户改完编排回来一看「没变」，就是反馈 #86 那种现象。
     * 所以 onResume 里干脆无条件重建一次：十几枚 MaterialButton 的重排开销可以忽略，
     * 比对指纹那种判据反而容易留缝。
     */
    private fun buildMenu() {
        val buildStart = System.currentTimeMillis()
        val buildGen = ++menuBuildGeneration
        val enabledMenu = SharedPreferencesUtil.loadMenuEnabled()
        val loggedIn = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) != 0L
        val resumeEnabled = MenuConfig.RESUME in enabledMenu
        val session = if (resumeEnabled) PlaySessionStore.last() else null
        resumeEntry = when {
            !resumeEnabled || session == null -> {
                localResumeSession = null
                localResumeEntry = null
                localResumeInFlightSession = null
                null
            }
            session.type == PlayerData.TYPE_LOCAL -> {
                if (localResumeSession == session) {
                    localResumeEntry
                } else {
                    prefetchLocalResume(session, buildGen)
                    null
                }
            }
            else -> {
                localResumeSession = null
                localResumeEntry = null
                localResumeInFlightSession = null
                ResumeEntryResolver.resolve(this, session, clearOnInvalidLocal = false)
            }
        }

        // 会话哨兵：上次有没看完的视频时，主页顶部给一个「继续播放」入口。
        // 这里刻意不做「一启动就续播」——手表上打开应用往往是想去别处，被播放器抢前台很烦；
        // 菜单项既不打扰又比藏在二级页好找。会话的过期/过短过滤在 ResumeEligibility 里，
        // 类型分流（PGC→详情页、直播→直播间、投稿/本地→续播）在 ResumeEntryResolver 里。
        //
        // 26.11.07：这一项和「退出」同待遇，进菜单配置（见 MenuConfig.RESUME）——默认不启用，
        // 用户想留就在「菜单设置」里打开；启用且有会话时依旧置顶，没会话时连空位都不留。
        val btnList = com.RobinNotBad.BiliClient.util.MenuPresentation.primary(
            enabledMenu, loggedIn, resumeEntry != null, MenuConfig.RESUME, "login",
            setOf("dynamic", MenuConfig.FOLLOW, "message", "myspace", MenuConfig.WATCH_LATER)
        )

        val showMore = SharedPreferencesUtil.loadMenuMoreButton()
        val hidden = hiddenCandidates(enabledMenu, loggedIn)
        // 严格档固定用 Wear 图标行，切出后恢复用户原先选的宫格、相切等排版。
        val style = if (strictMenu) MenuStyle.ICON else MenuStyle.resolve()

        dynamicItem = null
        messageItem = null
        moreLabel = null
        focusRows.clear()
        hiddenFocusRows.clear()
        focusedRow = null
        focusUpdatePosted = false
        menuScroll.removeCallbacks(focusUpdater)

        // 主题色每轮只解一次（见 resetThemeColorCache 的注释）
        resetThemeColorCache()
        menuLayout.removeAllViews()
        hiddenButtons.removeAllViews()
        hiddenViewsPopulated = false
        pendingHiddenKeys = hidden
        pendingHiddenStyle = style
        applyMenuFrame(style)

        // 宫格 / 相切是「一屏铺满」的样式，行内切块；其余样式还是一行一项往下排。
        when (style) {
            MenuStyle.GRID -> addGridRows(menuLayout, btnList, hiddenItem = false)
            MenuStyle.CIRCLE -> addCircleRows(menuLayout, btnList, hiddenItem = false)
            else -> addStackedRows(menuLayout, btnList, style, hiddenItem = false)
        }

        // 折叠区排在主列表之后（同一滚动区里），仅在已展开时填充隐藏控件
        if (hidden.isEmpty()) hiddenExpanded = false
        if (hiddenExpanded && hidden.isNotEmpty()) {
            populateHiddenRows()
        }
        hiddenGroup.visibility = if (hiddenExpanded) View.VISIBLE else View.GONE
        menuLayout.addView(hiddenGroup)

        // 「更多」就是列表里的最后一项：尺寸、滚动行为都跟上面那些一样，只是落在末尾
        //（要翻到底才看得见），不是浮在屏幕上的悬浮条。
        if (showMore && hidden.isNotEmpty()) {
            val more = createMoreRow(style)
            more.view.setOnClickListener { toggleHidden() }
            val height = if (more.view is MaterialButton) ViewGroup.LayoutParams.WRAP_CONTENT else dp(44)
            menuLayout.addView(more.view, rowParams(more.view, height, separated = style != MenuStyle.CIRCLE))
            moreLabel = more.label
        }

        focusPickerActive = style == MenuStyle.FOCUS
        if (focusPickerActive) {
            if (!focusListenerInstalled) {
                focusListenerInstalled = true
                menuScroll.viewTreeObserver.addOnScrollChangedListener { scheduleFocus() }
            }
            // 反馈 #651 二轮（用户拍板）：聚焦框固定在中央，表冠一格只切一个按钮。
            // 交给 RotaryScrollView 的「一格一档」接管，不再让表冠事件按像素滚。
            menuScroll.rotaryStepHandler = { direction ->
                moveFocus(direction)
                true
            }
            ensureFocusPickerLayout()
            menuScroll.post { applyFocus() }
        } else {
            menuScroll.rotaryStepHandler = null
            resetFocusPickerLayout()
        }
        renderPluginMenu(btnList, if (showMore) hidden else emptyList())
        Log.e(
            "debug-perf",
            "buildMenu style=$style rows=${btnList.size} hidden=${hidden.size} hiddenCreated=${if (hiddenViewsPopulated) hidden.size else 0} took=${System.currentTimeMillis() - buildStart}ms"
        )
    }

    /** 后台预取并核验本地续播条目，避免菜单主线程扫描缓存目录。 */
    private fun prefetchLocalResume(session: PlaySession, expectedGen: Long) {
        if (localResumeInFlightSession == session) return
        localResumeInFlightSession = session
        val appContext = applicationContext
        CenterThreadPool.run {
            val resolved = ResumeEntryResolver.resolve(appContext, session, clearOnInvalidLocal = false)
            if (resolved == null) {
                PlaySessionStore.clearIfSame(session)
            }
            runOnUiThread {
                if (localResumeInFlightSession == session) {
                    localResumeInFlightSession = null
                }
                if (isFinishing || isDestroyed || menuBuildGeneration != expectedGen) return@runOnUiThread
                val latest = PlaySessionStore.last()
                if (latest != session) {
                    // 会话已变化：忽略旧结果，避免覆盖新记录
                    return@runOnUiThread
                }
                localResumeSession = session
                localResumeEntry = resolved
                if (resolved != null && resumeEntry == null) {
                    val savedScrollY = menuScroll.scrollY
                    buildMenu()
                    menuScroll.post {
                        if (!isFinishing && !isDestroyed) menuScroll.scrollTo(0, savedScrollY)
                    }
                }
            }
        }
    }

    /** 首次展开（或已展开时重建）才按当前样式填充折叠区控件。 */
    private fun populateHiddenRows() {
        if (hiddenViewsPopulated || pendingHiddenKeys.isEmpty()) return
        val start = System.currentTimeMillis()
        hiddenButtons.removeAllViews()
        hiddenFocusRows.clear()
        val beforeFocusCount = focusRows.size
        when (pendingHiddenStyle) {
            MenuStyle.GRID -> addGridRows(hiddenButtons, pendingHiddenKeys, hiddenItem = true)
            MenuStyle.CIRCLE -> addCircleRows(hiddenButtons, pendingHiddenKeys, hiddenItem = true)
            else -> addStackedRows(hiddenButtons, pendingHiddenKeys, pendingHiddenStyle, hiddenItem = true)
        }
        if (pendingHiddenStyle == MenuStyle.FOCUS && focusRows.size > beforeFocusCount) {
            hiddenFocusRows.addAll(focusRows.subList(beforeFocusCount, focusRows.size))
        }
        hiddenViewsPopulated = true
        Log.e(
            "debug-perf",
            "populateHidden style=$pendingHiddenStyle count=${pendingHiddenKeys.size} took=${System.currentTimeMillis() - start}ms"
        )
    }

    private fun restoreNativeMenu() {
        keepNativeMenu = true
        (pluginMenu?.parent as? ViewGroup)?.removeView(pluginMenu)
        pluginMenu = null
        menuScroll.visibility = View.VISIBLE
    }

    /** The stock renderer and plugin consume the same already-filtered lists, order and action handlers. */
    private fun renderPluginMenu(enabled: List<String>, hidden: List<String>) {
        if (keepNativeMenu || !AppThemeStore.hasModuleOverrides(filesDir, ThemeModuleSlot.MENU)) return
        val look = AppThemeStore.get(filesDir).surfaceAppearance(ThemeModuleSlot.MENU, resolvedAppearance()) ?: return
        if (MenuSurfaceContract.TARGET !in look.layoutOverrides) return
        fun entry(key: String, secondary: Boolean): SurfaceMenuEntry {
            val base = initialLabel(key)
            val count = when {
                secondary -> 0
                key == "dynamic" -> SharedPreferencesUtil.getInt(SharedPreferencesUtil.DYNAMIC_UPDATE_NUM, 0)
                key == "message" -> SharedPreferencesUtil.getInt(SharedPreferencesUtil.MESSAGE_UPDATE_NUM, 0)
                else -> 0
            }
            return SurfaceMenuEntry(key, MessageUnreadRefresh.formatCountLabel(base, count, unreadFormat), iconFor(key),
                { onMenuClick(key) }, { onMenuLongClick(key) })
        }
        val items = enabled.map { entry(it, false) }.toMutableList()
        if (hiddenExpanded) items += hidden.map { entry(it, true) }
        if (hidden.isNotEmpty()) {
            items += SurfaceMenuEntry(null, getString(if (hiddenExpanded) R.string.btn_menu_more_collapse else R.string.btn_menu_more),
                R.drawable.icon_menu_more, { toggleHidden(); renderPluginMenu(enabled, hidden) })
        }
        val current = pluginMenu
        if (items.isEmpty()) { if (current != null) restoreNativeMenu(); return }
        if (current != null) { current.submit(items); return }
        val surface = try { MenuSurfaceView.create(this, look, items, ::restoreNativeMenu) {
            (pluginMenu?.parent as? ViewGroup)?.removeView(pluginMenu)
            pluginMenu = null
            menuScroll.visibility = View.VISIBLE
            buildMenu()
        } }
            catch (_: Exception) { null } ?: return
        val slot = findViewById<FrameLayout>(R.id.menu_surface_slot) ?: return
        slot.addView(surface, FrameLayout.LayoutParams(-1, -1))
        pluginMenu = surface
        menuScroll.visibility = View.GONE
    }

    /**
     * 可折叠的隐藏项：配置里未启用、且当前确实能渲染出来的菜单 key。
     *
     * <p>过滤口径与主列表一致——没登录时「动态/关注/消息/我的」进不去，不该在折叠区里出现；
     * 「继续播放」只有存在会话时才有意义；固定项本来就不会被藏，天然不在其中。
     */
    private fun hiddenCandidates(enabledMenu: List<String>, loggedIn: Boolean): List<String> =
        MenuConfig.disabledFrom(enabledMenu).filter { key ->
            when (key) {
                MenuConfig.AUDIO, MenuConfig.EXIT -> true
                MenuConfig.RESUME -> resumeEntry != null
                "dynamic", "message", "myspace", MenuConfig.WATCH_LATER, MenuConfig.FOLLOW -> loggedIn && btnNames.containsKey(key)
                else -> btnNames.containsKey(key)
            }
        }

    /**
     * 展开 / 收起未启用项。
     *
     * <p>折叠区插在主列表末尾那个「更多」按钮之前，展开后列表变长、按钮被顶到更下面，
     * 所以顺手滚到折叠区顶部——否则手表一屏只有四个按钮，用户点了「更多」看不到任何变化。
     */
    private fun toggleHidden() {
        hiddenExpanded = !hiddenExpanded
        if (hiddenExpanded && !hiddenViewsPopulated && pendingHiddenKeys.isNotEmpty()) {
            populateHiddenRows()
        }
        if (focusPickerActive && hiddenFocusRows.isNotEmpty()) {
            if (hiddenExpanded) {
                for (row in hiddenFocusRows) {
                    if (!focusRows.contains(row)) focusRows.add(row)
                }
            } else {
                focusRows.removeAll(hiddenFocusRows)
            }
        }
        hiddenGroup.visibility = if (hiddenExpanded) View.VISIBLE else View.GONE
        moreLabel?.text = getString(if (hiddenExpanded) R.string.btn_menu_more_collapse else R.string.btn_menu_more)
        if (hiddenExpanded && pluginMenu == null) {
            hiddenGroup.post {
                if (!isFinishing && !isDestroyed) menuScroll.smoothScrollTo(0, hiddenGroup.top)
            }
        }
        // 聚焦样式：折叠区的行参与排队的坐标/可见性都变了，重新取一次焦点
        if (focusPickerActive) menuScroll.post { applyFocus() }
    }

    /**
     * 造菜单里的一项，并按档位选长相。
     *
     * @param hiddenItem 折叠区里的项：不接管动态/消息的未读刷新（那两个只能有一个实例）
     */
    private fun createItem(key: String, hiddenItem: Boolean, style: String): MenuItem {
        val base = initialLabel(key)
        val item = when (style) {
            MenuStyle.LINE, MenuStyle.FOCUS -> lineRow(key, base)
            MenuStyle.GRID -> gridCell(key, base)
            MenuStyle.CIRCLE -> circleCell(key, base)
            else -> buttonRow(key, base)
        }
        if (!hiddenItem && (key == "dynamic" || key == "message")) {
            if (key == "dynamic") dynamicItem = item else messageItem = item
            val count = SharedPreferencesUtil.getInt(
                if (key == "dynamic") SharedPreferencesUtil.DYNAMIC_UPDATE_NUM
                else SharedPreferencesUtil.MESSAGE_UPDATE_NUM,
                0
            )
            item.setUnread(count, unreadFormat)
        }
        return item
    }

    /** 未读为 0 时这一项显示什么：「登录」「听歌」「退出」「继续播放」是动作项，其余取 [btnNames]。 */
    private fun initialLabel(key: String): String = when (key) {
        "login" -> UiText.of("登录")
        MenuConfig.AUDIO -> getString(R.string.menu_audio_player)
        MenuConfig.EXIT -> getString(R.string.btn_exit)
        MenuConfig.RESUME -> getString(R.string.player_queue_resume_last)
        else -> btnNames[key]?.first ?: key
    }

    /** 点了一项：「听歌」「退出」「继续播放」是动作，其余按菜单项跳页（[killAndJump]）。 */
    private fun onMenuClick(key: String) {
        when {
            key == MenuConfig.AUDIO -> {
                com.RobinNotBad.BiliClient.service.AudioPlayerService.openPlayerOrRestore(this)
                finish()
            }
            key == MenuConfig.EXIT -> exitAppCompletely()
            key == MenuConfig.RESUME -> {
                when (val entry = resumeEntry) {
                    is ResumeEntry.Play -> {
                        startActivity(entry.intent)
                        finish()
                    }
                    is ResumeEntry.LiveRoom -> {
                        // 回直播间页面而不是直接起播：直播地址会过期，进页面后由用户自己点播放
                        TerminalContext.getInstance().enterLiveDetailPage(this, entry.roomId)
                        finish()
                    }
                    // 番剧/电影/纪录片：先进详情页（定位上次那一集），由用户自己点播放
                    is ResumeEntry.MediaDetail -> openResumeDetail(entry.target)
                    null -> Unit
                }
            }
            else -> killAndJump(key)
        }
    }

    /**
     * 长按一项：只有「继续播放」有第二段语义——看这条视频的详情页（26.12.09 起）。
     *
     * <p>其余项返回 false，长按照旧走系统默认（松手仍算一次点击，与改动前完全一致）。
     * 本地/缓存会话没有在线详情页（见 [ResumeDetailTarget.from]），直播也没有「视频详情」这一说
     * （短按本来就回直播间），这两类同样返回 false，于是长按自然回落成短按——不提示、也不跳别的页。
     */
    private fun onMenuLongClick(key: String): Boolean {
        if (key != MenuConfig.RESUME) return false
        val target = PlaySessionStore.last()?.let { ResumeDetailTarget.from(it) } ?: return false
        openResumeDetail(target)
        return true
    }

    /** 进 PGC 详情页：番剧要先换 media_id（同步网络请求），不能占主线程。 */
    private fun openResumeDetail(target: ResumeDetailTarget) {
        CenterThreadPool.run {
            val intent = ResumeDetailIntents.build(this, target)
            CenterThreadPool.runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (intent == null) {
                    MsgUtil.showMsg(getString(R.string.msg_resume_detail_fail))
                    return@runOnUiThread
                }
                startActivity(intent)
                // 与短按一致：进了下一页就把菜单收掉，返回时直接回上一页
                finish()
            }
        }
    }

    /** 图标行 / 纯文字：还是原来那两种 MaterialButton，文案改由 [initialLabel] 给。 */
    private fun buttonRow(key: String, base: String): MenuItem {
        val button = menuRow(iconFor(key))
        button.text = base
        if (strictMenu && key == from) {
            button.isSelected = true
            button.isActivated = true
        }
        button.setOnClickListener { onMenuClick(key) }
        button.setOnLongClickListener { onMenuLongClick(key) }
        return MenuItem(button, base, button)
    }

    /**
     * 素列 / 聚焦的行：图标 + 文字 + 未读徽标。
     *
     * <p>用自造行而不是 MaterialButton：要的是行间那根 1px 细线（左边从 48dp 起）、整行按下的
     * 13% 粉底——这两样都得落在行自己身上，按钮自带的 M3 底会把按下态盖住。高度由调用方给。
     */
    private fun lineRow(key: String, base: String): MenuItem {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(12), 0)
            isClickable = true
            isFocusable = true
            background = pressable(dp(12), withAlpha(accentColor(), 0x21))
        }
        row.addView(iconView(key), LinearLayout.LayoutParams(dp(20), dp(20)))
        val label = TextView(this).apply {
            text = base
            textSize = 15f
            setTextColor(onSurface())
            includeFontPadding = false
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        row.addView(
            label,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) }
        )
        val badge = unreadBadge()
        row.addView(
            badge,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(18)).apply { marginStart = dp(6) }
        )
        row.setOnClickListener { onMenuClick(key) }
        row.setOnLongClickListener { onMenuLongClick(key) }
        return MenuItem(row, base, label, badge)
    }

    /**
     * 宫格的一格：36dp 圆角底 + 图标 + 下方 12sp 标签，未读徽标压在格的右上角。
     *
     * <p>格子本身是 FrameLayout（徽标要能压在内容上面），里面那层竖排 LinearLayout 才是居中的内容。
     */
    private fun gridCell(key: String, base: String): MenuItem {
        val cell = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            background = pressable(dp(13), withAlpha(accentColor(), 0x2E), baseColor = withAlpha(onSurface(), 0x00))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val well = FrameLayout(this).apply {
            background = roundedRect(dp(13).toFloat(), withAlpha(onSurface(), 0x0C))
        }
        well.addView(iconView(key), FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER))
        // 未读徽标挂在比圆角框更宽的 holder 上，而不是挂在圆角框里。
        // 挂圆角框里时它要越出左边界才不压图标，而子 View 越界会被裁掉半截
        // （2026.12.06 用户截图上「58」左边是齐的直线，就是被裁的）；挂 holder 上，
        // 它整枚都落在 holder 内，既裁不到，也只在圆角框的右上角骑一点点。
        val holder = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        holder.addView(well, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
        val badge = unreadBadge()
        holder.addView(
            badge,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(18), Gravity.TOP or Gravity.END)
        )
        // 高度压到 40dp：格子只有 60dp，还要给下面那行字留出位置（40 + 4 + 一行字）
        content.addView(holder, LinearLayout.LayoutParams(dp(60), dp(40)))
        val label = TextView(this).apply {
            text = base
            textSize = 12f
            setTextColor(withAlpha(onSurface(), 0xE0))
            includeFontPadding = false
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        content.addView(
            label,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(4) }
        )
        cell.addView(
            content,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        cell.setOnClickListener { onMenuClick(key) }
        cell.setOnLongClickListener { onMenuLongClick(key) }
        return MenuItem(cell, base, label, badge)
    }

    /**
     * 相切的圆：只有图标、没有文字；未读徽标贴在圆的右上。
     *
     * <p>圆径见 [circleDiameter]（方屏铺满宽度；圆屏还得让整块的外接圆进屏幕）。
     * 相邻两圆之间**不留间距**——「相切」就是这个样式的全部意思。
     */
    private fun circleCell(key: String, base: String): MenuItem {
        val diameter = circleDiameter()
        val cell = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            // 没有文字，读屏只能靠这一句
            contentDescription = base
            background = pressable(
                0, withAlpha(accentColor(), 0x2E), oval = true, baseColor = withAlpha(onSurface(), 0x0F)
            )
        }
        val iconSize = (diameter * 0.3f).toInt()
        cell.addView(iconView(key), FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
        val inset = (diameter * 0.06f).toInt()
        val badge = unreadBadge()
        cell.addView(
            badge,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(18), Gravity.TOP or Gravity.END)
                .apply {
                    topMargin = inset
                    marginEnd = inset
                }
        )
        cell.setOnClickListener { onMenuClick(key) }
        cell.setOnLongClickListener { onMenuLongClick(key) }
        return MenuItem(cell, base, null, badge)
    }

    /** 行间至少留 4dp。按钮已有的上下内缩也计入间距。 */
    private fun rowParams(row: View, height: Int, separated: Boolean): LinearLayout.LayoutParams {
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
        if (separated) {
            val insets = if (row is MaterialButton) row.insetTop + row.insetBottom else 0
            params.topMargin = (dp(4) - insets).coerceAtLeast(0)
        }
        return params
    }

    /** 一行一项往下排。素列的间距分摊在分隔线两侧，聚焦行的首尾仍按 48dp 行高居中。 */
    private fun addStackedRows(parent: LinearLayout, keys: List<String>, style: String, hiddenItem: Boolean) {
        keys.forEachIndexed { index, key ->
            if (style == MenuStyle.LINE && index > 0) parent.addView(divider())
            val item = createItem(key, hiddenItem, style)
            val height = when (style) {
                MenuStyle.LINE -> dp(50)
                MenuStyle.FOCUS -> dp(48)
                else -> ViewGroup.LayoutParams.WRAP_CONTENT
            }
            parent.addView(item.view, rowParams(item.view, height, separated = index > 0 && style != MenuStyle.LINE))
            if (style == MenuStyle.FOCUS) focusRows.add(item.view)
        }
    }

    /** 宫格：两列，一行一行往 [parent] 里塞（行内两格等宽）。 */
    private fun addGridRows(parent: LinearLayout, keys: List<String>, hiddenItem: Boolean) {
        var row: LinearLayout? = null
        keys.forEachIndexed { index, key ->
            if (index % 2 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    // 不写宽度的话行会缩成 wrap_content，格子里的 weight 就分不到宽度
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                parent.addView(row)
            }
            val item = createItem(key, hiddenItem, MenuStyle.GRID)
            row!!.addView(
                item.view,
                LinearLayout.LayoutParams(0, dp(60), 1f).apply {
                    if (index % 2 == 1) marginStart = dp(8)
                }
            )
        }
    }

    /** 相切：三列，行内三圆紧挨着排（左对齐，圆径已按屏宽算过）。 */
    private fun addCircleRows(parent: LinearLayout, keys: List<String>, hiddenItem: Boolean) {
        val diameter = circleDiameter()
        var row: LinearLayout? = null
        keys.forEachIndexed { index, key ->
            if (index % 3 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                parent.addView(row)
            }
            val item = createItem(key, hiddenItem, MenuStyle.CIRCLE)
            row!!.addView(item.view, LinearLayout.LayoutParams(diameter, diameter))
        }
    }

    /**
     * 相切圆的圆径。
     *
     * <p>方屏就是「三等分整屏宽」，圆点铺满；圆屏还得让 3×3 这一整块的外接圆进得去：
     * 外接圆半径 = (3d/2)·√2，要求它不超过屏幕半径，所以 d ≤ R/2.12——227dp 表盘上约 50dp，
     * 再大四个角的圆就会被弧线切掉一块。
     */
    private fun circleDiameter(): Int {
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        if (!isRoundScreen()) return width / 3
        val radius = minOf(metrics.widthPixels, metrics.heightPixels) / 2f - dp(6)
        return minOf(width / 3f, radius / 2.1213f).toInt()
    }

    /** 圆屏判定：真正圆屏（API 23+ 的 `Configuration.isScreenRound`），或者用户手动开了圆屏适配。 */
    private fun isRoundScreen(): Boolean =
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && resources.configuration.isScreenRound) ||
                SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROUND, false)

    /**
     * 给 [R.id.menu_layout] 配内边距。
     *
     * <p>相切要贴满宽度（圆与圆才真的相切），左右内边距归零、上下把 3×3 居中；
     * 其余样式还原成 XML 里的那一套。
     */
    private fun applyMenuFrame(style: String) {
        if (basePaddingTop < 0) {
            basePaddingTop = menuLayout.paddingTop
            basePaddingBottom = menuLayout.paddingBottom
        }
        if (strictMenu) {
            // 圆屏给末项留出向上滚动的余地，避免标签和图标落在表盘下沿外。
            val side = dp((resources.configuration.screenWidthDp * 0.052f + 0.5f).toInt())
            val bottom = if (isRoundScreen()) dp(26) else dp(4)
            menuLayout.setPadding(side, basePaddingTop, side, basePaddingBottom + bottom)
            return
        }
        if (style != MenuStyle.CIRCLE) {
            val side = resources.getDimensionPixelSize(R.dimen.activity_padding_horizontal)
            menuLayout.setPadding(side, basePaddingTop, side, basePaddingBottom)
            return
        }
        val metrics = resources.displayMetrics
        // 顶栏占掉一条，剩下的高度里把 3×3 这块居中
        val content = metrics.heightPixels - dp(30)
        val top = maxOf(dp(4), (content - circleDiameter() * 3) / 2)
        menuLayout.setPadding(0, top, 0, 0)
    }

    /** 末尾的「更多 / 收起」：图标行/纯文字沿用原来的按钮，新样式做成一枚居中的小字行。 */
    private fun createMoreRow(style: String): MenuItem {
        val caption = getString(if (hiddenExpanded) R.string.btn_menu_more_collapse else R.string.btn_menu_more)
        if (style == MenuStyle.ICON || style == MenuStyle.TEXT) {
            val button = menuRow(R.drawable.icon_menu)
            button.text = caption
            return MenuItem(button, caption, button)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            background = pressable(dp(12), withAlpha(accentColor(), 0x21))
        }
        val label = TextView(this).apply {
            text = caption
            textSize = 13f
            setTextColor(onSurfaceVariant())
            includeFontPadding = false
        }
        row.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return MenuItem(row, caption, label)
    }

    /** 自造行里的图标：按下时跟行一起变粉（duplicateParentState 让它跟上父控件的 pressed 态）。 */
    private fun iconView(key: String): ImageView = ImageView(this).apply {
        setImageResource(iconFor(key))
        scaleType = ImageView.ScaleType.FIT_CENTER
        isDuplicateParentStateEnabled = true
        val tint = iconColors()
        // imageTintList 的 setter 是 API 21 才有的，minSdk 19 上直接调会抛 NoSuchMethodError
        //（26.12.07 在 Android 4.4 手表上打开菜单即崩，控制台 4 例）。低版本退回 colorFilter：
        // 常态色一致，只丢掉「按下时跟行一起变粉」这一层。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            imageTintList = tint
        } else {
            colorFilter = PorterDuffColorFilter(tint.getColorForState(intArrayOf(), Color.TRANSPARENT), PorterDuff.Mode.SRC_IN)
        }
    }

    /**
     * 未读徽标：粉底深字的数字胶囊，一位数是个小圆、两位数自己撑长，超过 99 由 [MenuItem.setUnread] 写成 99+。
     */
    private fun unreadBadge(): TextView = TextView(this).apply {
        visibility = View.GONE
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        includeFontPadding = false
        minWidth = dp(18)
        setPadding(dp(4), 0, dp(4), 0)
        background = roundedRect(dp(9).toFloat(), accentColor())
        setTextColor(onPrimary())
    }

    /** 素列的行间分隔线：从图标右侧起、离右边 12dp，用 9% 的前景色（深浅主题各自跟）。 */
    private fun divider(): View = View(this).apply {
        setBackgroundColor(withAlpha(onSurface(), 0x17))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            marginStart = dp(48)
            marginEnd = dp(12)
            topMargin = dp(2)
            bottomMargin = dp(2)
        }
    }

    /**
     * 菜单行用哪个图标。纯文字档下这份映射用不到——[menuRow] 根本不会去取它。
     *
     * 用的是 `icon_menu_*` 这一套（24 网格 / 2.2 圆头描边的线性图标，按 18dp 的显示尺寸设计的），
     * 几何源在 `design/menu-icons/gen_icons.py`。**不复用** `icon_folder` / `icon_nav_media` 那些旧图标：
     * 它们还被文件列表、收藏页、短视频页共用，换掉会连带改到别的页面。
     *
     * 每个入口给一枚不同的轮廓：推荐＝小电视、番剧＝猫耳屏、电影＝场记板、短视频＝竖屏、热门＝火焰、
     * 热搜＝上升折线、排行榜＝三柱。26.12.04 之前「热门 / 热搜 / 排行榜」共用一枚上升折线，
     * 18dp 下三行几乎一样，用户看不出区别。
     */
    private fun iconFor(btn: String): Int = when (btn) {
        "recommend", MenuConfig.DASHBOARD -> R.drawable.icon_menu_home
        "short_video" -> R.drawable.icon_menu_short
        "popular" -> R.drawable.icon_menu_flame
        "ranking" -> R.drawable.icon_menu_bars
        "hotsearch" -> R.drawable.icon_menu_trend
        "search" -> R.drawable.icon_menu_search
        MenuConfig.BANGUMI -> R.drawable.icon_menu_bangumi
        MenuConfig.MOVIE -> R.drawable.icon_menu_movie
        "live" -> R.drawable.icon_menu_live
        "login", "myspace" -> R.drawable.icon_menu_person
        // 26.12.13 前「关注」借的是上面那枚人像，菜单里「登录 / 我的 / 关注」三行轮廓一样；
        // 现在单独一枚「人像 + 加号」（几何同样在 design/menu-icons/gen_icons.py）
        MenuConfig.FOLLOW -> R.drawable.icon_menu_follow
        "dynamic" -> R.drawable.icon_menu_rss
        "message" -> R.drawable.icon_menu_message
        "local" -> R.drawable.icon_menu_folder
        MenuConfig.AUDIO -> R.drawable.icon_menu_audio
        // 「短链跳转」借链环图标（手写在 drawable/icon_menu_link.xml，见该文件注释）
        MenuConfig.SHORT_LINK -> R.drawable.icon_menu_link
        "settings" -> R.drawable.icon_menu_settings
        "timeline" -> R.drawable.icon_menu_clock
        MenuConfig.BLACKROOM -> R.drawable.icon_menu_blackroom
        MenuConfig.WATCH_LATER -> R.drawable.icon_menu_bookmark
        "precious" -> R.drawable.icon_menu_star
        MenuConfig.RESUME -> R.drawable.icon_menu_play
        MenuConfig.EXIT -> R.drawable.icon_menu_exit
        // 私有注入的入口（目前只有「扫一扫」）不在这张表里：按 icon_menu_<key> 的命名约定找资源。
        // 公共构建里没有这些 drawable，取不到就仍回退「更多」——所以这里不需要认识任何私有 key。
        else -> resources.getIdentifier("icon_menu_$btn", "drawable", packageName)
            .takeIf { it != 0 } ?: R.drawable.icon_menu_more
    }

    /**
     * 造一行菜单按钮：图标行还是纯文字行，由设置里的「菜单样式」决定（见 [MenuStyle]）。
     *
     * 这一步是「切回经典后菜单页没回退」的修复点：PR #48 把图标与 M3 字号写进了
     * `item_menu_destination.xml` 这个布局字面量，界面风格的覆盖层只能换样式引用、换不掉它，
     * 所以行结构必须由页面代码按档位自己选。
     */
    private fun menuRow(icon: Int): MaterialButton = when {
        strictMenu -> (layoutInflater.inflate(R.layout.item_menu_wear, menuLayout, false) as MaterialButton).apply {
            setIconResource(icon)
        }
        MenuStyle.showsIcon() -> navigationRow(icon)
        else -> textRow()
    }

    private fun navigationRow(icon: Int): MaterialButton =
        (layoutInflater.inflate(R.layout.item_menu_destination, menuLayout, false) as MaterialButton).apply {
            setIconResource(icon)
            // 玻璃和经典终端主题可能另定前景色，图标与标签共用同一组状态色。
            iconTint = textColors
        }

    /**
     * 纯文字行：不带图标的整行按钮，也就是 PR #48 之前菜单页的样子。
     *
     * 形状与配色不归这里管——它是主题里 `materialButtonStyle` 的事，经典覆盖层会把它换成
     * PR #48 之前那套按钮；这里只负责「不带图标、不用图标行布局」。
     */
    private fun textRow(): MaterialButton = MaterialButton(this).apply {
        // 反馈 #469：经典风格的菜单要「纯文字居中」。按钮样式回落到主题自带那套之后，
        // 文字默认靠左（MaterialButton 的 inset 与 gravity 一起决定），这里显式居中，
        // 与 PR #48 之前那种整行居中的文字菜单一致。
        gravity = Gravity.CENTER
        textAlignment = View.TEXT_ALIGNMENT_CENTER
    }

    // ==================== 样式底与颜色 ====================

    /**
     * 一个能按下去的底：静止态是 [baseColor]（可以全透明），按下去浮一层 [ripple]。
     *
     * <p>颜色一律在代码里按主题属性取，不走 drawable XML：minSdk 19 的 KitKat 读不了 `?attr/` 颜色，
     * 而深浅色和几套换肤主题都靠 colorOnSurface / colorPrimary 这些属性切换，这样写才跟得上。
     */
    private fun pressable(
        radiusDp: Int,
        ripple: Int,
        oval: Boolean = false,
        baseColor: Int = Color.TRANSPARENT
    ): Drawable {
        val content = roundedRect(radiusDp.toFloat(), baseColor, oval)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return content
        val mask = roundedRect(radiusDp.toFloat(), Color.WHITE, oval)
        return RippleDrawable(ColorStateList.valueOf(ripple), content, mask)
    }

    private fun roundedRect(radiusDp: Float, color: Int, oval: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            setColor(color)
        }

    /**
     * 聚焦行的「选中卡片」：抬起一层底色 + 一圈强调色描边。
     *
     * <p>和别的底一样在代码里按主题属性取色，深浅色与换肤主题都能跟上；描边用 1dp，
     * 再细就看不见、再粗会在手表的小屏上变成一道边。
     */
    private fun focusCard(): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(18).toFloat()
        setColor(withAlpha(onSurface(), 0x14))
        setStroke(dp(1), withAlpha(accentColor(), 0x66))
    }

    private fun themeColor(attr: Int, fallback: Int): Int = ThemeAttrs.color(this, attr, fallback)

    /**
     * 主题色在一轮 [buildMenu] 里只解一次。
     *
     * <p>解析主题属性要 allocate 一个 TypedArray，而竖列/宫格/相切三种样式每建一行都要问
     * [onSurface]、[onSurfaceVariant]、[accentColor]、[onPrimary] 好几遍（十几到二十几行 × 每行数次），
     * 慢机上光这一项就是几十毫秒。值是主题里来的、同一实例内不会变（换外观会 recreate 整个页面），
     * 缓存只在 [buildMenu] 开头清空。
     */
    private var cachedOnSurface = 0
    private var cachedOnSurfaceVariant = 0
    private var cachedAccent = 0
    private var cachedOnPrimary = 0
    private var cachedIconColors: ColorStateList? = null

    private fun resetThemeColorCache() {
        cachedOnSurface = 0
        cachedOnSurfaceVariant = 0
        cachedAccent = 0
        cachedOnPrimary = 0
        cachedIconColors = null
    }

    /** 正文色。 */
    private fun onSurface(): Int {
        if (cachedOnSurface == 0)
            cachedOnSurface = themeColor(com.google.android.material.R.attr.colorOnSurface, 0xFFF0E8EC.toInt())
        return cachedOnSurface
    }

    /** 次级色：图标静止态、行间细线、「更多」的文字都用它。 */
    private fun onSurfaceVariant(): Int {
        if (cachedOnSurfaceVariant == 0)
            cachedOnSurfaceVariant =
                themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFFB0A0AA.toInt())
        return cachedOnSurfaceVariant
    }

    /** 主题强调色：按下态与未读徽标的底色。 */
    private fun accentColor(): Int {
        if (cachedAccent == 0)
            cachedAccent = themeColor(com.google.android.material.R.attr.colorPrimary, 0xFFFF6699.toInt())
        return cachedAccent
    }

    /** 强调色上面的字（徽标里的数字）。 */
    private fun onPrimary(): Int {
        if (cachedOnPrimary == 0)
            cachedOnPrimary = themeColor(com.google.android.material.R.attr.colorOnPrimary, 0xFF2A0713.toInt())
        return cachedOnPrimary
    }

    /** 图标的两档色：常态是次级色，按下跟着主题强调色走。 */
    private fun iconColors(): ColorStateList = cachedIconColors ?: ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()),
        intArrayOf(accentColor(), onSurfaceVariant())
    ).also { cachedIconColors = it }

    private fun withAlpha(color: Int, alpha: Int): Int = ColorUtils.setAlphaComponent(color, alpha)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    // ==================== 聚焦样式 ====================

    /**
     * 每帧随滚动重算焦点（同一帧里的多次滚动回调只排一次）。
     *
     * <p>反馈 #651：原来是等滚动停下 90ms 才算、再走 140ms 动画，表冠滚动期间焦点行纹丝不动，
     * 停下之后还要「追」上去，看起来就是延迟大、不连贯。现在跟着滚动的每一帧取当前最靠近
     * 中线的那一行，焦点立即移动；动画只负责插值，不再承担等待。
     */
    private fun scheduleFocus() {
        if (focusUpdatePosted) return
        focusUpdatePosted = true
        menuScroll.postOnAnimation(focusUpdater)
    }

    /**
     * 聚焦样式二轮（反馈 #651，用户拍板）：聚焦框永远留在视口中央，表冠每滚一格切一个按钮。
     *
     * <p>视口上下各留半屏 padding，第一项/最后一项也能滚到正中；表冠事件走
     * [com.RobinNotBad.BiliClient.ui.widget.RotaryScrollView.rotaryStepHandler] 的「一格一档」，
     * 不经像素平滑滚动，所以不会出现「行滑过去、焦点追上来」的延迟。触摸拖动时仍由滚动监听
     * 逐帧把离中线最近的一行选为焦点。
     */
    private fun ensureFocusPickerLayout() {
        if (!focusPickerActive || isFinishing || isDestroyed) return
        val height = menuScroll.height
        if (height <= 0) return
        // 行高 48dp（见 addStackedRows 的 FOCUS 档），留白让行中心正好落在视口中线
        val pad = maxOf(0, (height - dp(48)) / 2)
        if (menuScroll.paddingTop == pad && menuScroll.paddingBottom == pad) return
        menuScroll.clipToPadding = false
        menuScroll.setPadding(0, pad, 0, pad)
        menuScroll.post { applyFocus() }
    }

    private fun resetFocusPickerLayout() {
        menuScroll.rotaryStepHandler = null
        if (menuScroll.paddingTop != 0 || menuScroll.paddingBottom != 0) {
            menuScroll.setPadding(0, 0, 0, 0)
        }
        menuScroll.clipToPadding = true
    }

    /**
     * 表冠一格：选中项 ±1，并立即把新选中行滚到视口正中。
     *
     * <p>用 `scrollTo` 一帧到位，不做平滑滚动动画——焦点框本身不动，动的是列表。
     */
    private fun moveFocus(direction: Int) {
        if (!focusPickerActive || focusRows.isEmpty() || menuScroll.height <= 0) return
        val current = nearestFocusRow()
        if (current < 0) return
        val visible = ArrayList<Int>(focusRows.size)
        for (index in focusRows.indices) {
            if (isFocusRowVisible(focusRows[index])) visible.add(index)
        }
        val pos = visible.indexOf(current)
        if (pos < 0) return
        val nextIndex = visible[FocusPickerPolicy.step(pos, direction, visible.size)]
        val target = FocusPickerPolicy.centeredScrollY(
            focusRowCenterY(focusRows[nextIndex]), menuScroll.height, menuScroll.paddingTop
        )
        if (menuScroll.scrollY != target) menuScroll.scrollTo(0, target)
        applyFocus()
    }

    /** 行中心在 `menuLayout` 内容坐标里的 y（折叠区的行沿父链累加，不能只看 row.top）。 */
    private fun focusRowCenterY(row: View): Int {
        var y = row.top + row.height / 2
        var parent = row.parent
        while (parent is View && parent !== menuLayout) {
            y += parent.top
            parent = parent.parent
        }
        return y
    }

    /** 行当前是否可见：折叠区收起时它里面的行不参与聚焦选择。 */
    private fun isFocusRowVisible(row: View): Boolean {
        var v: View? = row
        while (v != null && v !== menuLayout) {
            if (v.visibility != View.VISIBLE) return false
            v = v.parent as? View
        }
        return true
    }

    /** 当前离视口中线最近的可见行的下标（[focusRows] 下标）；量不到时为 -1。 */
    private fun nearestFocusRow(): Int {
        val height = menuScroll.height
        if (height <= 0) return -1
        // 内容坐标里的视口中线：屏幕 y = paddingTop + 内容 y − scrollY
        val viewportMiddle = menuScroll.scrollY + height / 2f - menuScroll.paddingTop
        var bestIndex = -1
        var bestDistance = Float.MAX_VALUE
        for (index in focusRows.indices) {
            val row = focusRows[index]
            if (!isFocusRowVisible(row)) continue
            val distance = abs(focusRowCenterY(row) - viewportMiddle)
            if (distance < bestDistance) {
                bestDistance = distance
                bestIndex = index
            }
        }
        return bestIndex
    }

    /**
     * 聚焦：离滚动区中线最近的那一行放大、其余缩小淡出。
     *
     * <p>**只改变换、不重排**——重排会让整串行在滚动时跳位；变换是画的时候套一层矩阵，
     * 滚动位置不受影响。
     */
    private fun applyFocus() {
        if (!focusPickerActive || isFinishing || isDestroyed || focusRows.isEmpty()) return
        val bestIndex = nearestFocusRow()
        if (bestIndex < 0) return
        val best = focusRows[bestIndex]
        if (best === focusedRow) return
        focusedRow = best
        for (row in focusRows) {
            val focused = row === best
            // 选中那行换成卡片底，其余退回只有涟漪的透明底
            row.background = if (focused) focusCard() else pressable(dp(18), withAlpha(accentColor(), 0x21))
            row.animate()
                // 只往竖向放大：横向放大 1.1 倍就会顶出圆屏的弧线，卡片两边被切掉
                .scaleX(if (focused) 1f else 0.94f)
                .scaleY(if (focused) 1.14f else 0.94f)
                .alpha(if (focused) 1f else 0.5f)
                .setDuration(90)
                .start()
        }
    }

    override fun onDestroy() {
        if (::menuScroll.isInitialized) {
            menuScroll.rotaryStepHandler = null
            menuScroll.removeCallbacks(focusUpdater)
        }
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        Log.e("debug", "MenuActivity onStart in: ${System.currentTimeMillis() - time}")
    }

    override fun onResume() {
        super.onResume()
        Log.e("debug", "MenuActivity onResume in: ${System.currentTimeMillis() - time}")
        if (skipNextResumeBuild) {
            // 首次进入：onCreate 刚建完，别再建一遍
            skipNextResumeBuild = false
        } else {
            // 从「菜单设置」改完编排回来：这个实例可能压根没重建过（长按顶栏回菜单走
            // CLEAR_TOP|SINGLE_TOP，栈里有实例就直接复用），留着旧的按钮顺序就是用户报的
            // 「拖完回到菜单顺序没变」。所以每次回到前台都无条件按存档重排一次——
            // 按钮总共十几枚 MaterialButton，重排的开销可以忽略，胜过任何「指纹比对」的判据缺口。
            buildMenu()
        }
        // 未读数在 buildMenu 里已经按存档画过一遍；这里补的是「刚从动态页/消息页回来、那边刚清零」
        // 这种情况——建菜单那会儿读的也可能是新值，但动态页返回不走重建，重读一次最省心。
        updateDynamicButtonText()
        if (messageItem != null) {
            updateMessageButtonText()
        }
        // 未读提示（E）：回到菜单时做一次性的增量刷新——先把 SP 里的值画上（同步、无闪烁），
        // 再让刷新器决定这次要不要真的发请求（最小间隔 5 秒 + 单飞，判据在 MessageUnreadRefresh 里）。
        // 未登录 / 关了「消息数量检查」时刷新器内部直接返回；全程没有后台定时器。
        MessageUnreadRefresher.refreshOnMenuResume(unreadObserver)
    }

    override fun onPause() {
        // 刷新是异步回来的，本页不再前台就撤掉回调，别让静态观察者表留住已销毁的 Activity
        MessageUnreadRefresher.unobserve(unreadObserver)
        super.onPause()
    }

    /** 把未读数画到「动态」上（图标行/纯文字是「动态 (3)」，素列/宫格/相切是行尾的数字徽标）。 */
    private fun updateDynamicButtonText() {
        if (isFinishing || isDestroyed) return
        val count = SharedPreferencesUtil.getInt(SharedPreferencesUtil.DYNAMIC_UPDATE_NUM, 0)
        dynamicItem?.setUnread(count, unreadFormat)
        pluginMenu?.labelChanged("dynamic", MessageUnreadRefresh.formatCountLabel(initialLabel("dynamic"), count, unreadFormat))
    }

    /** 把未读数画到「消息」上。异步回调进来时页面可能已经在收尾，先判活再写 View。 */
    private fun applyMessageButtonText(count: Int) {
        if (isFinishing || isDestroyed) return
        messageItem?.setUnread(count, unreadFormat)
        pluginMenu?.labelChanged("message", MessageUnreadRefresh.formatCountLabel(initialLabel("message"), count, unreadFormat))
    }

    /** 按 SP 里当前的未读数刷新按钮文案（进消息页会清零，所以返回菜单要重读）。 */
    private fun updateMessageButtonText() {
        applyMessageButtonText(SharedPreferencesUtil.getInt(SharedPreferencesUtil.MESSAGE_UPDATE_NUM, 0))
    }

    private fun killAndJump(name: String) {
        if (btnNames.containsKey(name) && name != from) {
            // 工具页（短链跳转、私有功能「扫一扫」这类可选菜单项）跳转前不杀下层页面。
            // 这类页是用完就退的工具，用户从它（或它扫出来的页面）返回时应该回到原来在看的
            // 那一页；一旦把下层 finish 掉，工具页就成了任务栈里唯一的一页，它一退出整个任务
            // 就结束，用户看到的是「按返回直接退出应用」。
            // 其余菜单项仍按既有语义当成主页切换：旧主页不再保留。
            if (!MenuConfig.keepsPreviousPage(name)) {
                val instance = BiliTerminal.getInstanceActivityOnTop()
                if (instance != null && instance.lifecycle.currentState != Lifecycle.State.DESTROYED) {
                    // 缓存页 → 文件夹页是一条链，切栏目要把整条链收掉，否则文件夹页下面那张
                    // 缓存页会留在返回栈里（父子关系与判据都在 LocalListActivity 内部）。
                    if (!LocalListActivity.finishLocalCacheChain(instance)) instance.finish()
                }
            }

            val intent = Intent()
            intent.setClass(this@MenuActivity, btnNames[name]!!.second)
            intent.putExtra("from", name)
            startActivity(intent)
            // 26.11.09：这里原来在低性能设备上 `Glide.get(...).clearMemory()`（「更积极地清理Glide内存」）。
            // 已去掉，与 VideoInfoActivity 那次是同一个理由：
            // 1) 真正占内存的是正在显示 / 还在请求里的位图，它们在 ActiveResources 与请求里（acquired > 0），
            //    MemoryCache 清不到；MemoryCache 本身也有 LruResourceCache 上限，不会无界增长；
            // 2) 清空的时机最糟：紧接着 startActivity 开的这一页就要加载一批图片，缓存被清空只会让它们
            //    重新下载解码，淘汰（onItemEvicted → Engine.onResourceRemoved → forceNextFrame 投递）
            //    反而更密；
            // 3) 这条分支只在低性能设备上走，而低性能手表正是崩溃
            //    `Cannot recycle a resource while it is still acquired` 的集中人群。
            // 旧页面已经在上面被 finish，它的位图会随请求清理自然释放；系统内存紧张时 Glide 自己会走
            // LruResourceCache.trimMemory。
        } else {
            when (name) {
                "login" -> {
                    val intent = Intent()
                    intent.setClass(this@MenuActivity, LoginActivity::class.java)
                    startActivity(intent)
                }
            }
        }
        finish()
    }

    /**
     * 完全关闭应用：先收掉本任务栈里的所有 Activity，再结束进程兜底。
     *
     * 只 [finishAffinity] 会留下一个空转的后台进程——线程池、Glide、播放器引擎都没有
     * 统一的停机口，手表上表现为"退出了还在耗电"。与 [com.RobinNotBad.BiliClient.activity.settings.UpdateActivity]
     * 强制更新页的退出写法一致。
     */
    private fun exitAppCompletely() {
        finishAffinity()
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) finish()
        return super.onKeyDown(keyCode, event)
    }
}
