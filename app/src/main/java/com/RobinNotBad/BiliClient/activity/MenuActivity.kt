package com.RobinNotBad.BiliClient.activity

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.util.Pair
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.lifecycle.Lifecycle
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.activity.dynamic.DynamicActivity
import com.RobinNotBad.BiliClient.activity.live.RecommendLiveActivity
import com.RobinNotBad.BiliClient.activity.message.MessageActivity
import com.RobinNotBad.BiliClient.activity.search.SearchActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.activity.settings.login.LoginActivity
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
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.MenuConfig
import com.RobinNotBad.BiliClient.util.MessageUnreadRefresh
import com.RobinNotBad.BiliClient.util.MessageUnreadRefresher
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.ui.appearance.MenuStyle
import com.google.android.material.button.MaterialButton
import java.util.LinkedHashMap

class MenuActivity : BaseActivity() {

    private var from: String? = null
    private var dynamicButton: MaterialButton? = null
    private var messageButton: MaterialButton? = null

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
            put("search", Pair(UiText.of("搜索"), SearchActivity::class.java))
            put("dynamic", Pair(UiText.of("动态"), DynamicActivity::class.java))
            put("myspace", Pair(UiText.of("我的"), MySpaceActivity::class.java))
            // 稍后再看（26.11.25 新增，默认关闭；「我的」里的旧入口同时保留）
            put(MenuConfig.WATCH_LATER, Pair(UiText.of("稍后再看"), WatchLaterActivity::class.java))
            put("message", Pair(UiText.of("消息"), MessageActivity::class.java))
            put("local", Pair(UiText.of("缓存"), LocalListActivity::class.java))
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

    @SuppressLint("MissingInflatedId", "InflateParams")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_menu)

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

        buildMenu()

        Log.e("debug", "MenuActivity onCreate in: ${System.currentTimeMillis() - time}")
    }

    // ==================== 菜单按钮构建 ====================

    private lateinit var menuLayout: LinearLayout
    private lateinit var menuScroll: com.RobinNotBad.BiliClient.ui.widget.RotaryScrollView
    private lateinit var hiddenGroup: LinearLayout
    private lateinit var hiddenButtons: LinearLayout

    /** 列表末尾那个「更多 / 收起」按钮（由 [buildMenu] 现造，没有可折叠项时是 null）。 */
    private var moreButton: MaterialButton? = null

    /** 本轮的「继续播放」意图（构建按钮与点击回调共用一份，避免每次点都重算）。 */
    private var resumeIntent: Intent? = null

    /** 折叠区当前是否展开（纯界面状态，不持久化；重建按钮时保留）。 */
    private var hiddenExpanded = false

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
        val enabledMenu = SharedPreferencesUtil.loadMenuEnabled()
        val loggedIn = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) != 0L
        resumeIntent = PlayerApi.buildResumeIntent(this)

        // 会话哨兵：上次有没看完的视频时，主页顶部给一个「继续播放」入口。
        // 这里刻意不做「一启动就续播」——手表上打开应用往往是想去别处，被播放器抢前台很烦；
        // 菜单项既不打扰又比藏在二级页好找。会话在 PlayerApi.buildResumeIntent 里做过期/过短过滤。
        //
        // 26.11.07：这一项和「退出」同待遇，进菜单配置（见 MenuConfig.RESUME）——默认不启用，
        // 用户想留就在「菜单设置」里打开；启用且有会话时依旧置顶，没会话时连空位都不留。
        val btnList = ArrayList(enabledMenu)
        btnList.remove(MenuConfig.RESUME)
        if (resumeIntent != null && MenuConfig.RESUME in enabledMenu) btnList.add(0, MenuConfig.RESUME)

        if (!loggedIn) {
            btnList.add(0, "login")
            btnList.remove("dynamic")
            btnList.remove("message")
            btnList.remove("myspace")
            btnList.remove(MenuConfig.WATCH_LATER)
        }

        val showMore = SharedPreferencesUtil.loadMenuMoreButton()
        val hidden = hiddenCandidates(enabledMenu, loggedIn)

        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        dynamicButton = null
        messageButton = null
        moreButton = null

        menuLayout.removeAllViews()
        for (key in btnList) menuLayout.addView(createButton(key, hiddenItem = false), params)

        // 折叠区排在主列表之后（同一滚动区里），展开时滚到它
        if (hidden.isEmpty()) hiddenExpanded = false
        hiddenButtons.removeAllViews()
        for (key in hidden) hiddenButtons.addView(createButton(key, hiddenItem = true), params)
        hiddenGroup.visibility = if (hiddenExpanded) View.VISIBLE else View.GONE
        menuLayout.addView(hiddenGroup)

        // 「更多」就是列表里的最后一个普通按钮：尺寸、行高、滚动行为都跟上面那些完全一样，
        // 只是落在列表末尾（要翻到底才看得见），不是浮在屏幕上的悬浮条。
        if (showMore && hidden.isNotEmpty()) {
            val more = menuRow(R.drawable.icon_menu)
            more.text = getString(if (hiddenExpanded) R.string.btn_menu_more_collapse else R.string.btn_menu_more)
            more.setOnClickListener { toggleHidden() }
            menuLayout.addView(more, params)
            moreButton = more
        }
    }

    /**
     * 可折叠的隐藏项：配置里未启用、且当前确实能渲染出来的菜单 key。
     *
     * <p>过滤口径与主列表一致——没登录时「动态/消息/我的」进不去，不该在折叠区里出现；
     * 「继续播放」只有存在会话时才有意义；固定项本来就不会被藏，天然不在其中。
     */
    private fun hiddenCandidates(enabledMenu: List<String>, loggedIn: Boolean): List<String> =
        MenuConfig.disabledFrom(enabledMenu).filter { key ->
            when (key) {
                MenuConfig.EXIT -> true
                MenuConfig.RESUME -> resumeIntent != null
                "dynamic", "message", "myspace", MenuConfig.WATCH_LATER -> loggedIn && btnNames.containsKey(key)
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
        hiddenGroup.visibility = if (hiddenExpanded) View.VISIBLE else View.GONE
        moreButton?.text = getString(if (hiddenExpanded) R.string.btn_menu_more_collapse else R.string.btn_menu_more)
        if (hiddenExpanded) {
            hiddenGroup.post {
                if (!isFinishing && !isDestroyed) menuScroll.smoothScrollTo(0, hiddenGroup.top)
            }
        }
    }

    /**
     * 造一个菜单按钮。「退出」「继续播放」是动作项，不走 [killAndJump]（它要往页面栈里跳）。
     *
     * @param hiddenItem 折叠区里的按钮：不接管动态/消息的未读文案刷新（那两个只能有一个实例）
     */
    private fun createButton(btn: String, hiddenItem: Boolean): MaterialButton {
        val materialButton = menuRow(iconFor(btn))
        when (btn) {
            "login" -> materialButton.text = UiText.of("登录")
            MenuConfig.EXIT -> materialButton.text = getString(R.string.btn_exit)
            MenuConfig.RESUME -> materialButton.text = getString(R.string.player_queue_resume_last)
            "dynamic" -> {
                var btnText = btnNames[btn]!!.first
                if (!hiddenItem) {
                    dynamicButton = materialButton
                    val updateNum = SharedPreferencesUtil.getInt(SharedPreferencesUtil.DYNAMIC_UPDATE_NUM, 0)
                    if (updateNum > 0) {
                        btnText = "$btnText ($updateNum)"
                    }
                }
                materialButton.text = btnText
            }
            "message" -> {
                if (!hiddenItem) messageButton = materialButton
                materialButton.text =
                    messageLabel(SharedPreferencesUtil.getInt(SharedPreferencesUtil.MESSAGE_UPDATE_NUM, 0))
            }
            else -> materialButton.text = btnNames[btn]?.first ?: btn
        }
        materialButton.setOnClickListener {
            when {
                btn == MenuConfig.EXIT -> exitAppCompletely()
                btn == MenuConfig.RESUME -> {
                    resumeIntent?.let { startActivity(it) }
                    finish()
                }
                else -> killAndJump(btn)
            }
        }
        return materialButton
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
        "recommend" -> R.drawable.icon_menu_home
        "short_video" -> R.drawable.icon_menu_short
        "popular" -> R.drawable.icon_menu_flame
        "ranking" -> R.drawable.icon_menu_bars
        "hotsearch" -> R.drawable.icon_menu_trend
        "search" -> R.drawable.icon_menu_search
        MenuConfig.BANGUMI -> R.drawable.icon_menu_bangumi
        MenuConfig.MOVIE -> R.drawable.icon_menu_movie
        "live" -> R.drawable.icon_menu_live
        "login", "myspace" -> R.drawable.icon_menu_person
        "dynamic" -> R.drawable.icon_menu_rss
        "message" -> R.drawable.icon_menu_message
        "local" -> R.drawable.icon_menu_folder
        "settings" -> R.drawable.icon_menu_settings
        "timeline" -> R.drawable.icon_menu_clock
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
    private fun menuRow(icon: Int): MaterialButton =
        if (MenuStyle.showsIcon()) navigationRow(icon) else textRow()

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
    private fun textRow(): MaterialButton = MaterialButton(this)

    override fun onStart() {
        super.onStart()
        Log.e("debug", "MenuActivity onStart in: ${System.currentTimeMillis() - time}")
    }

    override fun onResume() {
        super.onResume()
        Log.e("debug", "MenuActivity onResume in: ${System.currentTimeMillis() - time}")
        // 从「菜单设置」改完编排回来：这个实例可能压根没重建过（长按顶栏回菜单走
        // CLEAR_TOP|SINGLE_TOP，栈里有实例就直接复用），留着旧的按钮顺序就是用户报的
        // 「拖完回到菜单顺序没变」。所以每次回到前台都无条件按存档重排一次——
        // 按钮总共十几枚 MaterialButton，重排的开销可以忽略，胜过任何「指纹比对」的判据缺口。
        buildMenu()
        if (dynamicButton != null) {
            var btnText = btnNames["dynamic"]!!.first
            val updateNum = SharedPreferencesUtil.getInt(SharedPreferencesUtil.DYNAMIC_UPDATE_NUM, 0)
            if (updateNum > 0) {
                btnText = "$btnText ($updateNum)"
            }
            dynamicButton!!.text = btnText
        }
        if (messageButton != null) {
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

    /** 「消息」按钮的文案：无未读时是按钮名，有未读时是「消息 (3)」。 */
    private fun messageLabel(count: Int): String = MessageUnreadRefresh.formatCountLabel(
        btnNames["message"]!!.first,
        count,
        getString(R.string.social_menu_unread_label)
    )

    /** 把未读数画到按钮上。异步回调进来时页面可能已经在收尾，先判活再写 View。 */
    private fun applyMessageButtonText(count: Int) {
        if (isFinishing || isDestroyed) return
        messageButton?.text = messageLabel(count)
    }

    /** 按 SP 里当前的未读数刷新按钮文案（进消息页会清零，所以返回菜单要重读）。 */
    private fun updateMessageButtonText() {
        applyMessageButtonText(SharedPreferencesUtil.getInt(SharedPreferencesUtil.MESSAGE_UPDATE_NUM, 0))
    }

    private fun killAndJump(name: String) {
        if (btnNames.containsKey(name) && name != from) {
            // 可选菜单项（目前只有私有功能「扫一扫」这类工具页）跳转前不杀下层页面。
            // 这类页是用完就退的工具，用户从它（或它扫出来的页面）返回时应该回到原来在看的
            // 那一页；一旦把下层 finish 掉，工具页就成了任务栈里唯一的一页，它一退出整个任务
            // 就结束，用户看到的是「按返回直接退出应用」。
            // 其余菜单项仍按既有语义当成主页切换：旧主页不再保留。
            if (name !in MenuConfig.OPTIONAL_ITEMS) {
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
