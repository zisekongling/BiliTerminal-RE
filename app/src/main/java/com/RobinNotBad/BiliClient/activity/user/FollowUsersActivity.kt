package com.RobinNotBad.BiliClient.activity.user

import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.service.download.SmartCache
import com.RobinNotBad.BiliClient.service.download.SmartCachePolicy
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter

import android.annotation.SuppressLint
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.user.FollowGroupAdapter
import com.RobinNotBad.BiliClient.adapter.user.UserListAdapter
import com.RobinNotBad.BiliClient.api.FollowApi
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.model.FollowTag
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.ui.appearance.SegmentedBarStyle
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog

class FollowUsersActivity : RefreshListActivity() {

    private var mid: Long = 0
    private var pickingCacheAuthors = false

    private fun cacheAuthors() = SharedPreferencesUtil.getString(SettingsKeys.SMART_UP, "").orEmpty()

    private val picked by lazy { SmartCachePolicy.authors(cacheAuthors()).toMutableSet() }
    private fun pickerTitle() = getString(R.string.smart_pick_title, picked.size)

    /** 普通关注、粉丝列表仍走原适配器。选择模式的搜索结果和全部关注共用同一份存档。 */
    private fun usersAdapter(users: List<UserInfo>): UserListAdapter {
        if (!pickingCacheAuthors) return UserListAdapter(this, users, if (selfFans) ::requestFollowBack else null)
        return object : UserListAdapter(this@FollowUsersActivity, users) {
            override fun onBindViewHolder(holder: UserListAdapter.Holder, position: Int) {
                super.onBindViewHolder(holder, position)
                val uid = users[position].mid
                val selected = uid in picked
                // 沿用照片选择器的主题叠色，仅染卡底；复用到未选行时清除滤镜。
                val background = holder.itemView.background?.mutate()
                if (selected) {
                    background?.colorFilter = PorterDuffColorFilter(
                        ColorScheme.withPrimaryAlpha(0x66), PorterDuff.Mode.SRC_OVER
                    )
                } else {
                    background?.clearColorFilter()
                }
                holder.desc.text = getString(R.string.smart_pick_uid, uid)
                holder.itemView.isSelected = selected
                holder.itemView.setOnClickListener {
                    val index = holder.bindingAdapterPosition
                    if (users.getOrNull(index)?.mid != uid) return@setOnClickListener
                    if (uid <= 0) return@setOnClickListener
                    val updated = SmartCachePolicy.toggleAuthor(cacheAuthors(), uid)
                    picked.clear()
                    picked.addAll(SmartCachePolicy.authors(updated))
                    SharedPreferencesUtil.putString(SettingsKeys.SMART_UP, updated)
                    SmartCache.refresh()
                    setPageName(pickerTitle())
                    notifyItemChanged(index)
                }
            }
        }
    }
    private var userList: ArrayList<UserInfo> = ArrayList()
    private var adapter: UserListAdapter? = null
    private var groupAdapter: FollowGroupAdapter? = null
    private var mode: Int = 0
    private var groupMode: Boolean = false

    /**
     * 是不是「自己的粉丝列表」——也就是消息页那个「关注了我」入口进来的。
     *
     * 只有这一种情况下每一行才给「回关」：看别人的粉丝列表时 `attribute` 表达的是
     * 「那个人关注了谁」，跟我没有关系，给「回关」会把人误导到关注一个陌生人。
     */
    private var selfFans: Boolean = false

    /** 正在请求回关的 mid：连点两下时后一下直接忽略，免得服务端回一个 22014「已经关注过」。 */
    private val followBackPending = HashSet<Long>()

    // ---------- 关注列表搜索（26.12.05，服务端 keyword） ----------

    /** 当前生效的搜索关键词；空串 = 没在搜索，列表照常按关注 / 分组展示 */
    private var searchKeyword: String = ""

    /**
     * 搜索结果的平铺列表，与 [userList] **分开存**。
     *
     * <p>分开是为了「清空搜索」能原样回到刚才的视图：分组模式回分组（适配器还在，展开状态也还在），
     * 普通模式重拉第一页。共用一张表的话，退出去就得把关注列表整份重拉一遍。
     */
    private val searchResults: ArrayList<UserInfo> = ArrayList()
    private var searchAdapter: UserListAdapter? = null
    private var searchBar: TextView? = null

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        mode = intent.getIntExtra("mode", 0)
        mid = intent.getLongExtra("mid", -1)

        if (mode < 0 || mode > 1 || mid == -1L) {
            finish()
            return
        }

        val currentUserMid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)
        pickingCacheAuthors = mode == 0 && mid > 0 && mid == currentUserMid && intent.getBooleanExtra("smart_pick", false)
        groupMode = !pickingCacheAuthors && mode == 0 && mid == currentUserMid && SharedPreferencesUtil.getBoolean("follow_group_mode", false)
        selfFans = mode == 1 && mid == currentUserMid && currentUserMid > 0

        // 标题：自己的粉丝列表从消息页进来叫「关注了我」，别人的仍叫「粉丝列表」
        setPageName(
            when {
                pickingCacheAuthors -> pickerTitle()
                mode == 0 -> UiText.of("关注列表")
                selfFans -> getString(R.string.text_message_fans)
                else -> UiText.of("粉丝列表")
            }
        )

        recyclerView.setHasFixedSize(true)

        userList = ArrayList()

        // 只有关注列表能搜：粉丝列表没有对应的服务端接口（bilibili-API 公开快照
        // `docs/user/relation.md` 只有 `followings/search`，没有 `followers/search`），
        // 硬做只能本地过滤已加载的那几页，行为与关注列表不一致，索性不加。
        if (mode == 0) {
            val stub = if (groupMode) R.id.groupBarStub else R.id.filterBarStub
            findViewById<ViewStub>(stub).inflate()
            setupSearchBar()
        }

        if (groupMode) {
            setupGroupBar()
            loadGroupMode()
        } else {
            loadNormalMode()
        }
    }

    /** 分组管理条只在分组模式下点亮（其它列表页看不到这一行） */
    private fun setupGroupBar() {
        findViewById<View>(R.id.groupBar).visibility = View.VISIBLE
        findViewById<TextView>(R.id.groupCreate).setOnClickListener { showCreateGroupDialog() }
    }

    // ==================== 关注列表搜索（26.12.05，服务端 keyword） ====================

    /**
     * 搜索入口：**不新增布局**，复用页面上已有的那一行。
     *
     * <p>普通模式借公共布局的 `filterBar`——把它自带的三个「稍后再看」筛选项藏掉，只留一个占满
     * 整行的搜索格；分组模式把搜索格塞进 `groupBar` 那行，与「新建分组」各占一半。分组模式再单开
     * 一行搜索条的话，手表屏上（顶栏 + 两行工具条）列表就只剩一条的高度了。
     *
     * <p>搜索走**服务端**：`x/relation/followings/search` 的 `name` 参数（bilibili-API 公开快照
     * `docs/user/relation.md`「搜索关注明细」一节，见 [FollowApi.searchFollowings]），所以能搜到
     * 全部关注而不是"已加载的那几页"；代价是服务端只让翻 5 页（[FollowApi.SEARCH_MAX_PAGES]）。
     */
    private fun setupSearchBar() {
        val bar = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            gravity = Gravity.CENTER
            isSingleLine = true
            // 有关键词时那一格会变成「搜索：<关键词>」，长关键词必须带省略号截断——
            // 只设 isSingleLine 是硬裁，会切掉半个字（同 BaseActivity.setRound 的老坑）
            ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { promptSearch() }
        }
        searchBar = bar

        if (groupMode) {
            // 行高 / 字号 / 内距跟同一行的「新建分组」取同一套 token（按屏宽分档的 action_bar_*）
            bar.minHeight = resources.getDimensionPixelSize(R.dimen.action_bar_min_height)
            bar.setPadding(
                0, resources.getDimensionPixelSize(R.dimen.action_bar_padding_v),
                0, resources.getDimensionPixelSize(R.dimen.action_bar_padding_v)
            )
            // px 单位：这些 dimen 本身就是 sp，getDimension 已按系统字体缩放换算成像素
            bar.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.action_bar_text))

            val groupBar = findViewById<LinearLayout>(R.id.groupBar)
            if (groupBar != null) {
                // 这行原本只有「新建分组」一格（match_parent），改成两格各占一半并铺同一套玻璃轨道，
                // 看起来才是一整条，而不是拼出来的两块。
                SegmentedBarStyle.applyTrack(groupBar)
                groupBar.addView(bar, 0)
                val groupCreate = findViewById<TextView>(R.id.groupCreate)
                groupCreate.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                // 用同一套格子外观，两格的按压反馈与文字色才一致
                SegmentedBarStyle.applyItem(groupCreate, false)
            }
        } else {
            // 这一行是 `filterBar`：兄弟格都是 segmented_bar_min（40dp）+ text_body（12sp）+ 无上下内距
            bar.minHeight = resources.getDimensionPixelSize(R.dimen.segmented_bar_min)
            bar.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.text_body))

            val filterBar = findViewById<LinearLayout>(R.id.filterBar)
            if (filterBar != null) {
                filterBar.visibility = View.VISIBLE
                SegmentedBarStyle.applyTrack(filterBar)
                // filterBar 自带三项是「稍后再看」的筛选项，关注列表没有对应的数据含义，必须藏掉
                findViewById<View>(R.id.filterAll)?.visibility = View.GONE
                findViewById<View>(R.id.filterUnfinished)?.visibility = View.GONE
                findViewById<View>(R.id.clearWatched)?.visibility = View.GONE
                filterBar.addView(bar)
            }
            // 搜索行跟着列表「一滚就收起」；分组模式那行不参与（它得一直露出「新建分组」）
            setupAutoHideBars(findViewById(R.id.filterBar))
        }

        updateSearchBar()
    }

    private fun updateSearchBar() {
        val bar = searchBar ?: return
        bar.text =
            if (searchKeyword.isEmpty()) getString(R.string.follow_port_search_entry)
            else getString(R.string.follow_port_search_active, searchKeyword)
        // 有关键词 = 正在生效的筛选，按选中格子的样子画（胶囊 + 亮文字）
        SegmentedBarStyle.applyItem(bar, searchKeyword.isNotEmpty())
    }

    private fun promptSearch() {
        if (searchKeyword.isEmpty()) showSearchInput() else showSearchMenu()
    }

    private fun showSearchInput() {
        TerminalDialog.input(
            context = this,
            title = getString(R.string.follow_port_search_dialog_title),
            hint = getString(R.string.follow_port_search_hint),
            initialText = searchKeyword,
            confirmText = getString(R.string.follow_port_search_confirm),
            cancelText = getString(R.string.btn_cancel)
        ) { keyword -> applyKeyword(keyword) }.show()
    }

    /**
     * 已有关键词时的菜单：修改 / 清除。
     *
     * <p>清除不能靠"输入框留空点搜索"——[TerminalDialog.input] 对空文本既不回调也不关窗。
     */
    private fun showSearchMenu() {
        TerminalDialog.menu(
            context = this,
            title = getString(R.string.follow_port_search_current, searchKeyword),
            items = listOf(
                getString(R.string.follow_port_search_edit),
                getString(R.string.follow_port_search_clear)
            )
        ) { which ->
            if (which == 0) showSearchInput() else applyKeyword("")
        }.show()
    }

    /**
     * 换关键词：搜索是**服务端参数**，必须从第一页重拉（不是本地过滤），所以页号与"到底了"一起复位。
     *
     * <p>关键词为空 = 退出搜索，回到原来的视图：分组模式回分组，普通模式重拉第一页关注。
     */
    private fun applyKeyword(keyword: String) {
        val normalized = keyword.trim()
        // 同一个关键词原样再提交 = 用户想重搜一次（上一轮可能加载失败、列表是空的）；
        // 已有结果时就不重复请求，省一次风控额度
        if (normalized == searchKeyword && (normalized.isEmpty() || searchResults.isNotEmpty())) return
        searchKeyword = normalized
        updateSearchBar()
        showSearchRow()
        page = 1
        bottom = false
        if (normalized.isEmpty()) exitSearch() else enterSearch()
    }

    /** 搜索行本身也可能正被"一滚就收起"压成 GONE，改关键词时先确保它看得见 */
    private fun showSearchRow() {
        if (groupMode) return
        val filterBar = findViewById<View>(R.id.filterBar) ?: return
        if (filterBar.visibility != View.VISIBLE) {
            filterBar.alpha = 1f
            val lp = filterBar.layoutParams
            if (lp != null) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                filterBar.layoutParams = lp
            }
            filterBar.visibility = View.VISIBLE
        }
        expandAutoHideBars()
    }

    /** 进入搜索：结果以平铺用户列表展示，分组视图（含「新建分组」）先收起 */
    private fun enterSearch() {
        // 搜索期间「新建分组」要藏起来：它建完会整页重拉分组（loadGroupMode），把搜索结果顶掉
        findViewById<TextView>(R.id.groupCreate)?.visibility = View.GONE
        setRefreshing(true)
        loadSearchFirstPage()
    }

    /** 退出搜索：把原来的视图放回来（分组模式回分组，普通模式重拉第一页关注） */
    private fun exitSearch() {
        // 搜索结果的空态是「没有匹配的关注：xx」，回普通视图必须复位成公共那句
        emptyView?.text = getString(R.string.text_list_empty)
        hideEmptyView()
        if (groupMode) {
            findViewById<TextView>(R.id.groupCreate)?.visibility = View.VISIBLE
            // 分组视图本来就不吃"滑到底翻页"，别把搜索结果留下的翻页监听挂着
            listener = null
            val adapter = groupAdapter
            if (adapter != null) setAdapter(adapter) else loadGroupMode()
            setRefreshing(false)
        } else {
            userList.clear()
            loadNormalMode()
        }
    }

    /**
     * 搜索第一页。
     *
     * <p>关键词在请求发出时先捕获一份（`keyword`），回包时比对当前关键词：连改两次关键词时，
     * 先发的那一轮回来不能把新关键词的结果盖掉（与番剧索引页的"代际"同一个道理，
     * 这里用关键词本身当代际就够了）。
     */
    private fun loadSearchFirstPage() {
        val keyword = searchKeyword
        CenterThreadPool.run {
            try {
                val list = ArrayList<UserInfo>()
                val result = FollowApi.searchFollowings(mid, keyword, 1, list)
                runOnUiThread {
                    if (keyword != searchKeyword) return@runOnUiThread
                    searchResults.clear()
                    searchResults.addAll(list)
                    // 适配器绑搜索视图：分组模式此时被它顶掉，清空关键词时再把 groupAdapter 放回来
                    searchAdapter = usersAdapter(searchResults)
                    setOnLoadMoreListener { p -> continueLoading(p) }
                    setAdapter(searchAdapter!!)
                    bottom = result == 1
                    setRefreshing(false)
                    renderSearchEmpty()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (keyword != searchKeyword) return@runOnUiThread
                    handleSearchFail(1, e)
                }
            }
        }
    }

    /** 搜索翻页（page 已由基类自增；服务端只接受 1~[FollowApi.SEARCH_MAX_PAGES] 页） */
    private fun loadSearchMore(page: Int) {
        val keyword = searchKeyword
        if (!FollowApi.isSearchPageAvailable(page)) {
            // 本地先掐：服务端对 pn > 5 直接回 22007，与其等一个错误再把列表打成"加载失败"，
            // 不如就停在最后一页，并说清楚只能看到多少人
            bottom = true
            setRefreshing(false)
            MsgUtil.showMsg(getString(R.string.follow_port_search_limit, FollowApi.searchMaxItems()))
            return
        }
        CenterThreadPool.run {
            try {
                val list = ArrayList<UserInfo>()
                val result = FollowApi.searchFollowings(mid, keyword, page, list)
                runOnUiThread {
                    if (keyword != searchKeyword) return@runOnUiThread
                    if (list.isNotEmpty()) {
                        val start = searchResults.size
                        searchResults.addAll(list)
                        searchAdapter?.notifyItemRangeInserted(start, list.size)
                    }
                    if (result == 1) {
                        bottom = true
                    } else if (page >= FollowApi.SEARCH_MAX_PAGES) {
                        // 这一页满了、按服务端口径后面可能还有人，但翻不动了：说清楚，
                        // 别让用户以为"我的关注就这些人"
                        bottom = true
                        MsgUtil.showMsg(getString(R.string.follow_port_search_limit, FollowApi.searchMaxItems()))
                    }
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (keyword != searchKeyword) return@runOnUiThread
                    handleSearchFail(page, e)
                }
            }
        }
    }

    /**
     * 搜索失败：风控码与"翻到头"都比普通列表常见，不能一律走 [loadFail] 的"加载失败"。
     *
     * <p>- `22007`：服务端页数上限（本地会先掐，这里兜底）——当"没有更多了"收尾；
     * <p>- `22115` / `22118`：隐私 / 风控，与普通关注列表同一套处理（关页并提示）；
     * <p>- 其它：第一页失败才值得说"加载失败"（列表是空的，用户需要知道为什么）；
     * 后续页失败只是这一页没拿到，列表保持原样、提示一句即可。
     */
    private fun handleSearchFail(page: Int, e: Exception) {
        val message = e.message
        if (FollowApi.isSearchEndError(message)) {
            bottom = true
            setRefreshing(false)
        } else if (message != null && (message.startsWith("22115") || message.startsWith("22118"))) {
            finish()
            MsgUtil.showMsg(message)
        } else if (page <= 1) {
            loadFail(e)
            showEmptyView()
        } else {
            setRefreshing(false)
            MsgUtil.err(getString(R.string.text_load_failed), e)
        }
    }

    /** 搜索结果的空态：关键词打错很常见，必须说清是"没匹配"，而不是"你没关注人" */
    private fun renderSearchEmpty() {
        if (searchKeyword.isEmpty() || searchResults.isNotEmpty()) {
            hideEmptyView()
            return
        }
        emptyView?.text = getString(R.string.follow_port_search_empty, searchKeyword)
        showEmptyView()
    }

    /**
     * 「回关」：对自己的粉丝列表里「我还没关注」的人发一次 `x/relation/modify`（act=1）。
     *
     * <p>来源标识带 `re_src=107`（H5 粉丝列表，取值见 bilibili-API 公开快照
     * `docs/user/relation.md`「操作用户关系」一节），与服务端看到的入口一致。
     *
     * <p>成功后就地把这一行改成「已关注 + 互关」并只刷这一行，**不整页重拉**：
     * 重拉会丢滚动位置，而粉丝列表可能上千人。他本来就是我的粉丝，回关之后就是互关，
     * 所以两个字段一起置 true 才是真实状态；服务端真值下次进页面自然会校准。
     */
    private fun requestFollowBack(user: UserInfo) {
        if (!followBackPending.add(user.mid)) return
        CenterThreadPool.run {
            try {
                val code = UserInfoApi.relationModify(
                    user.mid, UserInfoApi.RELATION_ACT_FOLLOW, UserInfoApi.RELATION_RE_SRC_FANS_LIST
                )
                runOnUiThread {
                    followBackPending.remove(user.mid)
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    // 22014「已经关注过」按成功处理：本地状态旧了而已，结果就是已经关注
                    if (code == 0 || code == 22014) {
                        user.followed = true
                        user.mutualFollow = true
                        val index = userList.indexOf(user)
                        if (index >= 0) adapter?.notifyItemChanged(index)
                        MsgUtil.showMsg(getString(R.string.msg_follow_back_done, user.name))
                    } else {
                        MsgUtil.showMsg(UserInfoApi.relationErrorMsg(code))
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    followBackPending.remove(user.mid)
                    MsgUtil.err(getString(R.string.msg_follow_back_failed, user.name), e)
                }
            }
        }
    }

    private fun loadNormalMode() {
        CenterThreadPool.run {
            try {
                val result = if (mode == 0) FollowApi.getFollowingList(mid, page, userList) else FollowApi.getFollowerList(mid, page, userList)
                // 回包时用户可能已经在搜索：首屏往返中点「搜索关注」、或清掉搜索后立刻改搜新词，
                // 这批普通列表都是过期数据。不拦的话它会 setAdapter 把搜索结果整表顶掉，而
                // searchAdapter 又已经挂上，后面翻页会往一份脱离的 searchResults 里追加。
                // 搜索侧同样用关键词比对丢弃过期回包（loadSearchFirstPage / loadSearchMore）。
                if (searchKeyword.isNotEmpty()) {
                    setRefreshing(false)
                    return@run
                }
                adapter = usersAdapter(userList)
                setOnLoadMoreListener { page -> continueLoading(page) }
                setRefreshing(false)
                setAdapter(adapter!!)

                // 「关注了我」这一页看过了：把「新增粉丝数」的基准推到现在看到的最新一条。
                // 具体口径与判据在可选私有功能里，公开侧只负责通知「这一页看过了」。
                if (selfFans) OptionalFeatures.fansNewCountMarkSeen(userList)

                if (result == 1) {
                    Log.e("debug", "到底了")
                    bottom = true
                }
            } catch (e: Exception) {
                // 搜索期间失败也不在这里报「加载失败」：列表上现在是搜索结果，不是这一批
                if (searchKeyword.isNotEmpty()) {
                    setRefreshing(false)
                    return@run
                }
                if (e.message != null && (e.message!!.startsWith("22115") || e.message!!.startsWith("22118"))) {
                    finish()
                    MsgUtil.showMsg(e.message!!)
                } else {
                    loadFail(e)
                }
            }
        }
    }

    private fun loadGroupMode() {
        CenterThreadPool.run {
            try {
                val tagList = FollowApi.getFollowTags()
                runOnUiThread {
                    groupAdapter = FollowGroupAdapter(this@FollowUsersActivity)
                    groupAdapter!!.setOnGroupExpandListener { tagid -> loadGroupUsers(tagid) }
                    groupAdapter!!.setOnGroupLongClickListener { tag -> showGroupMenu(tag) }
                    groupAdapter!!.setOnUserLongClickListener { tag, user -> showMoveUserDialog(tag, user) }
                    setAdapter(groupAdapter!!)
                    // 空分组也要列出来，否则刚建好的分组在列表里看不到、也就没法改名/删除
                    for (tag in tagList) {
                        groupAdapter!!.addGroup(tag, ArrayList())
                    }
                    groupAdapter!!.notifyDataSetChanged()
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                if (e.message != null && (e.message!!.startsWith("22115") || e.message!!.startsWith("22118"))) {
                    finish()
                    MsgUtil.showMsg(e.message!!)
                } else {
                    loadFail(e)
                }
            }
        }
    }

    // ==================== 分组增删改（26.10.04 批次 7 的 C21） ====================

    /** 默认分组（tagid 0）与特别关注（-10）是系统分组，不能改名/删除 */
    private fun isEditableTag(tag: FollowTag): Boolean = tag.tagid > 0

    private fun showGroupMenu(tag: FollowTag) {
        if (!isEditableTag(tag)) {
            MsgUtil.showMsg(UiText.of("默认分组和特别关注不能改名或删除"))
            return
        }
        // 「删除分组」是破坏性操作（索引 1），用危险色标出来
        TerminalDialog.menu(
            context = this,
            title = tag.name,
            items = listOf(UiText.of("重命名分组"), UiText.of("删除分组")),
            danger = setOf(1)
        ) { which ->
            when (which) {
                0 -> showRenameGroupDialog(tag)
                1 -> showDeleteGroupDialog(tag)
            }
        }.show()
    }

    // ==================== 移动成员到其它分组（26.10.04 批次 7 的 C22） ====================

    /**
     * 长按分组里的成员 → 选一个目标分组 → 调 `x/relation/tags/moveUsers` 移过去。
     *
     * 目标分组列表排除**当前分组**（移到自己等于什么都没做），但**保留默认分组**
     * （tagid 0）——那是把成员移出分组、而不是取关的唯一办法。
     */
    private fun showMoveUserDialog(fromTag: FollowTag, user: UserInfo) {
        val targets = groupAdapter?.groupList
            ?.map { it.tag }
            ?.filter { it.tagid != fromTag.tagid }
            ?: emptyList()

        if (targets.isEmpty()) {
            MsgUtil.showMsg(UiText.of("还没有别的分组可以移过去"))
            return
        }

        val items = targets.map { it.name }
        // 目标列表恒排除当前分组，不存在「当前选中项」，所以用普通菜单而不是单选列表：
        // singleChoice 必须给一个 checked 下标，会把第 0 项误标成已勾选，像是默认要移去那一组。
        TerminalDialog.menu(
            context = this,
            title = UiText.fmt("把「%1\$s」移动到", user.name),
            items = items
        ) { which ->
            val target = targets.getOrNull(which) ?: return@menu
            confirmMoveUser(fromTag, target, user)
        }.show()
    }

    /** 移动是写操作、会改变分组归属，先确认一次再发请求 */
    private fun confirmMoveUser(fromTag: FollowTag, toTag: FollowTag, user: UserInfo) {
        TerminalDialog.confirm(
            context = this,
            title = UiText.of("移动分组"),
            message = UiText.fmt("把「%1\$s」从「%2\$s」移动到「%3\$s」？", user.name, fromTag.name, toTag.name),
            confirmText = UiText.of("移动"),
            confirmIsDanger = false
        ) {
            CenterThreadPool.run {
                try {
                    val code = FollowApi.moveFollowTagUsers(fromTag.tagid, toTag.tagid, listOf(user.mid))
                    runOnUiThread {
                        if (code == 0) {
                            MsgUtil.showMsg(UiText.fmt("已移动到「%1\$s」", toTag.name))
                            // 分组归属和人数都变了，整页重拉最稳（服务端才是唯一真相）
                            loadGroupMode()
                        } else {
                            MsgUtil.showMsg(FollowApi.tagErrorMsg(code))
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread { MsgUtil.err(UiText.of("移动分组失败"), e) }
                }
            }
        }.show()
    }

    private fun showCreateGroupDialog() {
        TerminalDialog.input(
            context = this,
            title = UiText.of("新建分组"),
            hint = UiText.fmt("请输入分组名（最多 %1\$d 个字）", FollowApi.TAG_NAME_MAX_LENGTH),
            maxLength = FollowApi.TAG_NAME_MAX_LENGTH,
            confirmText = getString(R.string.uitext_favoritevideolistactivity_016),
            onConfirm = { name ->
                val check = FollowApi.checkTagName(name)
                if (check.isNotEmpty()) {
                    MsgUtil.showMsg(check)
                } else {
                    CenterThreadPool.run {
                        try {
                            val code = FollowApi.createFollowTag(name)
                            runOnUiThread {
                                if (code == 0) {
                                    MsgUtil.showMsg(UiText.of("分组已创建"))
                                    loadGroupMode()
                                } else {
                                    MsgUtil.showMsg(FollowApi.tagErrorMsg(code))
                                }
                            }
                        } catch (e: Exception) {
                            runOnUiThread { MsgUtil.err(UiText.of("创建分组失败"), e) }
                        }
                    }
                }
            }
        ).show()
    }

    private fun showRenameGroupDialog(tag: FollowTag) {
        TerminalDialog.input(
            context = this,
            title = UiText.of("重命名分组"),
            initialText = tag.name,
            maxLength = FollowApi.TAG_NAME_MAX_LENGTH,
            confirmText = getString(R.string.uitext_favoritevideolistactivity_016),
            onConfirm = { name ->
                val check = FollowApi.checkTagName(name)
                if (check.isNotEmpty()) {
                    MsgUtil.showMsg(check)
                } else if (name.trim() == tag.name) {
                    // 名字没变就别浪费一次请求
                } else {
                    CenterThreadPool.run {
                        try {
                            val code = FollowApi.renameFollowTag(tag.tagid, name)
                            runOnUiThread {
                                if (code == 0) {
                                    MsgUtil.showMsg(UiText.fmt("已重命名为「%1\$s」", name.trim()))
                                    loadGroupMode()
                                } else {
                                    MsgUtil.showMsg(FollowApi.tagErrorMsg(code))
                                }
                            }
                        } catch (e: Exception) {
                            runOnUiThread { MsgUtil.err(UiText.of("重命名分组失败"), e) }
                        }
                    }
                }
            }
        ).show()
    }

    private fun showDeleteGroupDialog(tag: FollowTag) {
        TerminalDialog.confirm(
            context = this,
            title = UiText.of("删除分组"),
            message = UiText.fmt("确定删除「%1\$s」吗？\n分组里的关注不会取关，只是回到默认分组。", tag.name),
            confirmText = UiText.of("删除")
        ) {
            CenterThreadPool.run {
                try {
                    val code = FollowApi.deleteFollowTag(tag.tagid)
                    runOnUiThread {
                        if (code == 0) {
                            MsgUtil.showMsg(UiText.of("分组已删除"))
                            loadGroupMode()
                        } else {
                            MsgUtil.showMsg(FollowApi.tagErrorMsg(code))
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread { MsgUtil.err(UiText.of("删除分组失败"), e) }
                }
            }
        }.show()
    }

    fun loadGroupUsers(tagid: Int) {
        CenterThreadPool.run {
            try {
                val tagUsers: MutableList<UserInfo> = ArrayList()
                val result = FollowApi.getFollowTagUsers(tagid, 1, tagUsers)
                runOnUiThread {
                    groupAdapter!!.updateGroupUsers(tagid, tagUsers)
                }
                if (result == 0 && tagUsers.size == 20) {
                    loadMoreGroupUsers(tagid, tagUsers.size)
                }
            } catch (e: Exception) {
                Log.e("debug", "加载分组用户失败", e)
            }
        }
    }

    private fun loadMoreGroupUsers(tagid: Int, currentCount: Int) {
        CenterThreadPool.run {
            try {
                val page = (currentCount / 20) + 1
                val tagUsers: MutableList<UserInfo> = ArrayList()
                val result = FollowApi.getFollowTagUsers(tagid, page, tagUsers)
                runOnUiThread {
                    groupAdapter!!.addGroupUsers(tagid, tagUsers)
                }
                if (result == 0 && tagUsers.size == 20) {
                    loadMoreGroupUsers(tagid, currentCount + tagUsers.size)
                }
            } catch (e: Exception) {
                Log.e("debug", "加载分组用户失败", e)
            }
        }
    }

    private fun continueLoading(page: Int) {
        // 搜索中是另一条链路：带关键词、有页数上限、错误处理也不同（见 loadSearchMore）
        if (searchKeyword.isNotEmpty()) {
            loadSearchMore(page)
            return
        }
        if (groupMode) {
            setRefreshing(false)
            return
        }
        CenterThreadPool.run {
            try {
                val list: MutableList<UserInfo> = ArrayList()
                val result = if (mode == 0) FollowApi.getFollowingList(mid, page, list) else FollowApi.getFollowerList(mid, page, list)
                Log.e("debug", "下一页")
                runOnUiThread {
                    userList.addAll(list)
                    adapter!!.notifyItemRangeInserted(userList.size - list.size, list.size)
                }
                if (result == 1) {
                    Log.e("debug", "到底了")
                    bottom = true
                }
                setRefreshing(false)
            } catch (e: Exception) {
                if (e.message != null && (e.message!!.startsWith("22115") || e.message!!.startsWith("22118"))) {
                    finish()
                    MsgUtil.showMsg(e.message!!)
                } else {
                    loadFail(e)
                }
            }
        }
    }
}
