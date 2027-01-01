package com.RobinNotBad.BiliClient.activity.search

import com.RobinNotBad.BiliClient.util.UiText

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import com.RobinNotBad.BiliClient.util.view.ScrollRetractDecider
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView

import android.text.TextUtils

import androidx.annotation.NonNull
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.PageSegmentPreferences
import com.RobinNotBad.BiliClient.ui.appearance.PageSegmentStrip
import com.RobinNotBad.BiliClient.ui.appearance.WearShapes
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.adapter.SearchHistoryAdapter
import com.RobinNotBad.BiliClient.adapter.SearchSuggestionsAdapter
import com.RobinNotBad.BiliClient.api.SearchApi
import com.RobinNotBad.BiliClient.ui.widget.RoundSearchBar
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.SearchDropdownPolicy
import com.RobinNotBad.BiliClient.util.SearchHistoryStore
import com.RobinNotBad.BiliClient.util.SearchKeywordCleaner
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.LinkUrlUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil

import java.util.Objects

class SearchActivity : InstanceActivity() {
    private var lastKeyword = "≠~`"
    private lateinit var dropdownScrim: View
    private lateinit var historyPanel: View
    private lateinit var suggestionsPanel: View
    private lateinit var historyRecyclerview: RecyclerView
    private lateinit var suggestionsRecyclerview: RecyclerView

    /** 历史区头部（左「搜索历史」标题 + 右「收起」「清空记录」入口），跟着历史浮层一起显隐。 */
    private lateinit var historyHeader: View
    private lateinit var historyCollapseButton: TextView
    private lateinit var historyClearButton: TextView
    private lateinit var suggestionsCollapseButton: TextView
    private lateinit var searchClearButton: ImageView
    lateinit var searchHistoryAdapter: SearchHistoryAdapter
    lateinit var searchSuggestionsAdapter: SearchSuggestionsAdapter
    lateinit var viewPager: ViewPager2
    lateinit var keywordInput: EditText
    private lateinit var searchBar: ConstraintLayout
    private lateinit var categoryStrip: PageSegmentStrip

    /** 搜索框是否展开。滚动收起时的动画见 [onScrolled]（26.10.26 起与「没加排序之前」逐字一致）。 */
    private var searchBarVisible = true

    // 搜索结果排序入口：搜索框内部左侧的图标按钮（视频 / 专栏）。控件在本页而不是 fragment 里：
    // fragment 的 ViewPager 只对齐到顶栏下方、搜索框压在 fragment 上面，控件放进去会被搜索框盖住
    // （26.10.24 模拟器实测）。
    private lateinit var sortButton: ImageView

    /** 输入框没给排序图标让位时的 paddingStart（XML 里是 8dp），收起图标时还原成它。 */
    private var keywordPaddingStart = 0

    /** 输入框没给清空图标让位时的 paddingEnd（XML 里是 8dp），收起图标时还原成它。 */
    private var keywordPaddingEnd = 0

    /** 至少搜过一次才显示排序入口：还没搜索时页面上是历史记录，给「排序」没有意义。 */
    private var hasSearched = false

    /** 主动收起 / 搜索交还焦点期间置位，挡住系统 clearFocus() 反弹导致的误弹历史。 */
    private var suppressFocusDropdown = false

    /** 在已有搜索结果时点击框内「清空搜索框」按钮，跳过当次 afterTextChanged 的自动弹历史。 */
    private var suppressEmptyHistory = false

    private var refreshing = false
    private var searchBarAnimator: ObjectAnimator? = null
    private var searchScrollAccum = 0
    private var searchCooldownUntilMs = 0L
    private var searchBarHeightCache = 0
    lateinit var handler: Handler
    lateinit var searchHistory: ArrayList<String>
    lateinit var searchSuggestions: ArrayList<String>
    private var suggestionRunnable: Runnable? = null

    // 搜索建议的「代际令牌」：每次输入自增，异步返回的建议回调只认自己那一代。
    // 为什么需要：removeCallbacks 只能取消还没开始跑的延时任务，已经派发进 Thread 的请求取消不掉，
    // 慢响应返回时会覆盖新响应（建议乱序）；用令牌可以在回调落地时把过期结果整包丢掉。
    private var suggestionGeneration = 0
    private var suggestionsKeyword: String? = null
    private var suggestionsEnabled: Boolean = false

    /**
     * 「搜索历史」开关（26.11.21 反馈）。26.11.23 起只影响**显示**：关掉只是不显示历史区与「清空」入口，
     * 记录照常读写（用户口径：关掉仅隐藏，该记录的还是记录），读写统一走 [SearchHistoryStore]。
     */
    private var historyEnabled: Boolean = true
    private var defaultSearchContent: String? = null
    private var defaultSearchContentEnabled: Boolean = false

    // 搜索类别动态列表：根据用户设置动态管理启用的搜索类别及排序
    private lateinit var categoryList: ArrayList<String>

    // 默认搜索类别顺序（番剧紧跟视频，与上游一致）
    private val defaultCategoryOrder = arrayOf("video", "bangumi", "article", "user", "live")

    // 这组是「关键词匹配表」，不是展示文案：它只参与 keyword.contains 判定，
    // 一旦被 UiText 包成资源文案，判定键就跟着改名一起漂，彩蛋会静默失效。
    // 依据 docs/copy-inventory/STRINGS-MIGRATION.md §4「用作 key 的字符串不要迁移」。
    var specialList = arrayOf("心理疾病", "自杀", "自尽", "自残", "抑郁", "双相", "安眠药")

    @SuppressLint("MissingInflatedId", "NotifyDataSetChanged", "InflateParams")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        asyncInflate(R.layout.activity_search) { _, _ ->
            // 教程（含这页的左右翻页提示）改由 BaseActivity 按 Tutorials 注册表集中触发

            handler = Handler()

            suggestionsEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.SEARCH_SUGGESTIONS_ENABLE, true)
            historyEnabled = SearchHistoryStore.isEnabled()
            defaultSearchContentEnabled = SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.SEARCH_DEFAULT_CONTENT_ENABLE, false)

            if (defaultSearchContentEnabled) {
                Thread {
                    try {
                        defaultSearchContent = SearchApi.getDefaultSearchContent()
                        if (defaultSearchContent != null && defaultSearchContent!!.isNotEmpty()) {
                            runOnUiThread { keywordInput.hint = defaultSearchContent }
                        }
                    } catch (e: Exception) {
                        Log.e("SearchActivity", "获取默认搜索内容失败", e)
                    }
                }.start()
            }

            viewPager = findViewById(R.id.viewPager)

            // 构建启用的搜索类别列表
            buildCategoryList()

            val searchBtn = findViewById<View>(R.id.search)
            keywordInput = findViewById(R.id.keywordInput)
            searchBar = findViewById(R.id.searchbar)
            RoundSearchBar.install(this, searchBar)
            categoryStrip = PageSegmentStrip(findViewById(R.id.headerPageSegments))
            dropdownScrim = findViewById(R.id.dropdown_scrim)
            historyPanel = findViewById(R.id.history_panel)
            suggestionsPanel = findViewById(R.id.suggestions_panel)
            historyRecyclerview = findViewById(R.id.history_recyclerview)
            suggestionsRecyclerview = findViewById(R.id.suggestions_recyclerview)
            // 历史区已改为每条独立圆角横条，不再给整个 RecyclerView 套大底板背景
            WearShapes.search(keywordInput, suggestionsRecyclerview)
            historyHeader = findViewById(R.id.history_header)
            historyCollapseButton = findViewById(R.id.history_collapse_button)
            historyClearButton = findViewById(R.id.history_clear_button)
            suggestionsCollapseButton = findViewById(R.id.suggestions_collapse_button)
            searchClearButton = findViewById(R.id.searchClearButton)
            keywordPaddingEnd = keywordInput.paddingEnd
            dropdownScrim.setOnClickListener { collapseSearchPanel() }
            historyCollapseButton.setOnClickListener { collapseSearchPanel() }
            suggestionsCollapseButton.setOnClickListener { collapseSearchPanel() }
            historyClearButton.setOnClickListener { showClearHistoryConfirm() }
            searchClearButton.setOnClickListener { clearKeywordInput() }
            refreshClearButton(keywordInput.text)
            if (com.RobinNotBad.BiliClient.ui.appearance.UiStyle.isLiquid()) {
                val topBar = findViewById<View>(R.id.top)
                val nightMask = resources.configuration.uiMode and
                    android.content.res.Configuration.UI_MODE_NIGHT_MASK
                val isLight = nightMask == android.content.res.Configuration.UI_MODE_NIGHT_NO
                val scrimColors = if (isLight) {
                    intArrayOf(0xC8FFFFFF.toInt(), 0x70FFFFFF, 0x00FFFFFF)
                } else {
                    intArrayOf(0x88000000.toInt(), 0x38000000, 0x00000000)
                }
                topBar?.background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    scrimColors
                )
            }

            viewPager.offscreenPageLimit = maxOf(1, categoryList.size - 1)
            viewPager.isUserInputEnabled = true

            keywordInput.onFocusChangeListener = View.OnFocusChangeListener { _, b ->
                if (SearchDropdownPolicy.shouldShowDropdownOnFocus(b, suppressFocusDropdown)) {
                    showAppropriateDropdownForCurrentInput()
                } else if (!b) {
                    // 输入框交焦时目标可能尚未获得焦点，等本轮事件结束再判断。
                    // 首屏历史和获得焦点的历史/建议行不应因输入框失焦而瞬间消失。
                    keywordInput.post {
                        if (isFinishing || isDestroyed || suppressFocusDropdown) return@post
                        if (SearchDropdownPolicy.shouldHideOnInputFocusLoss(
                                keywordInput.hasFocus(),
                                historyPanel.hasFocus() || suggestionsPanel.hasFocus(),
                                hasSearched,
                                historyPanel.visibility == View.VISIBLE
                            )
                        ) hideDropdowns()
                    }
                }
            }
            // 动态适配器：根据用户设置决定显示的搜索类别和顺序
            val vpfAdapter: FragmentStateAdapter = object : FragmentStateAdapter(this) {
                override fun getItemCount(): Int {
                    return categoryList.size
                }

                override fun getItemId(position: Int): Long = categoryId(categoryList[position])

                override fun containsItem(itemId: Long): Boolean =
                    categoryList.any { categoryId(it) == itemId }

                @NonNull
                override fun createFragment(position: Int): Fragment {
                    return createFragmentForCategory(categoryList[position])
                }
            }
            viewPager.adapter = vpfAdapter
            bindCategoryStrip()
            // 标题随类别页变化：搜索-视频 / 搜索-番剧 / 搜索-专栏 / 搜索-用户 / 搜索-直播
            updatePageName(viewPager.currentItem)

            viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                private var lastPosition = -1
                private var selectedPosition = viewPager.currentItem

                override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {
                    if (position != 0 && position != lastPosition) {
                        // 这里**不要**再调 onScrolled(...) 去模拟一次滚动：那个方向是「收起搜索框」，
                        // 而空关键词时分类页没有任何内容可滚，收起后再也没有事件把搜索框拉回来
                        // （反馈 #42：输入框隐藏，只能切到别的页面再切回搜索）。搜索框的显隐只由
                        // 列表真实滚动驱动，见 onScrolled()。
                        lastPosition = position
                    }
                    super.onPageScrolled(position, positionOffset, positionOffsetPixels)
                }

                override fun onPageSelected(position: Int) {
                    super.onPageSelected(position)
                    // 首次布局/重新绑定也会收到 onPageSelected，不能误当成切分类。
                    // 未搜索时历史在任何分类都可用；结果态实际切页才收起旧浮层。
                    val shouldCollapse = SearchDropdownPolicy.shouldCollapseOnCategorySelection(
                        selectedPosition, position, hasSearched, historyPanel.visibility == View.VISIBLE
                    )
                    selectedPosition = position
                    if (isAnyDropdownVisible() && shouldCollapse) collapseSearchPanel()
                    updatePageName(position)
                    categoryStrip.render(position)
                    val fragmentCurr = findCategoryFragment(position)
                    if (fragmentCurr != null) {
                        fragmentCurr.refresh()
                    }
                    refreshSortBar()
                    // FragmentStateAdapter 是懒创建的：首次切到某个分类时 findFragmentByTag
                    // 可能还是 null，那一刻 refreshSortBar 只能判成「本分类不支持排序」把图标藏掉。
                    // 下一帧补算一次即可（幂等，按当时的 currentItem 算，不会自旋）。
                    viewPager.post { refreshSortBar() }
                }
            })

            setupSortBar()

            searchBtn.setOnClickListener { searchKeyword(keywordInput.text.toString()) }
            searchBtn.setOnLongClickListener { jumpToTargetId(it) }
            keywordInput.setOnEditorActionListener { textView, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE || event != null &&
                    KeyEvent.KEYCODE_ENTER == event.keyCode && KeyEvent.ACTION_DOWN == event.action) {
                    searchKeyword(keywordInput.text.toString())
                }
                false
            }
            // 首次点击输入框时，系统只会把焦点交还给输入框，不会自动拉起输入法
            // （全工程之前没有一处 showSoftInput），用户会觉得「点了没反应」。
            // 用 post 把拉起动作延后到本轮点击事件处理完之后：否则刚 grant 的焦点会被同一轮事件撤回，键盘仍然不弹。
            // 若输入框已持有焦点但浮层被收起（例如刚在结果态点过「清空搜索框」），
            // onFocusChange 不会再触发，这里顺带重新打开历史/建议浮层，确保历史不会「叫不出来」。
            keywordInput.setOnClickListener { v ->
                if (!isAnyDropdownVisible()) {
                    showAppropriateDropdownForCurrentInput()
                }
                v.post {
                    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
                }
            }

            // 开关只影响显示，这里永远读真实记录：关掉期间记下的关键词，重新打开开关就回来
            // （解析失败也只记日志，不弹窗）
            searchHistory = SearchHistoryStore.read()
            searchHistoryAdapter = SearchHistoryAdapter(this, searchHistory)
            // 回调里的 position 是列表变化前绑定的，点下去那一刻才算数：越界就当没点
            // （26.11.07 线上崩溃 #230：IndexOutOfBoundsException: Index: 1, Size: 1）
            searchHistoryAdapter.setOnClickListener { position ->
                if (position < 0 || position >= searchHistory.size) return@setOnClickListener
                val kw = searchHistory[position]
                keywordInput.clearComposingText()
                keywordInput.setText(kw)
                keywordInput.setSelection(kw.length)
                refreshClearButton(keywordInput.text)
                searchKeyword(kw)
            }
            val deleteHistoryItem = { position: Int ->
                if (position in 0 until searchHistory.size) {
                    MsgUtil.showMsg(UiText.of("删除成功"))
                    searchHistory.removeAt(position)
                    searchHistoryAdapter.notifyItemRemoved(position)
                    searchHistoryAdapter.notifyItemRangeChanged(position, searchHistory.size - position)
                    SearchHistoryStore.save(searchHistory)
                    // 删空了就把「清空记录」入口收掉（已搜索态保留头部里的「收起」）
                    refreshHistoryClearButton()
                }
            }
            searchHistoryAdapter.setOnLongClickListener { deleteHistoryItem(it) }
            searchHistoryAdapter.setOnDeleteClickListener { deleteHistoryItem(it) }
            historyRecyclerview.layoutManager = CustomLinearManager(this)
            historyRecyclerview.adapter = searchHistoryAdapter
            searchSuggestions = ArrayList()
            searchSuggestionsAdapter = SearchSuggestionsAdapter(this, searchSuggestions)
            searchSuggestionsAdapter.setOnClickListener { position ->
                if (position < 0 || position >= searchSuggestions.size) return@setOnClickListener
                val suggestion = searchSuggestions[position]
                // 中文输入法还在组词（composing）状态时直接 setText，会把组合区的半成品和整词叠加，出现串字；
                // 先清掉组合态再整词替换
                keywordInput.clearComposingText()
                keywordInput.setText(suggestion)
                keywordInput.setSelection(suggestion.length)
                searchKeyword(suggestion)
            }
            suggestionsRecyclerview.layoutManager = CustomLinearManager(this)
            suggestionsRecyclerview.adapter = searchSuggestionsAdapter
            // 两组列表都就绪再显示历史，避免初始焦点回调访问尚未创建的列表。
            showHistoryDropdown()

            // 清空按钮显隐不依赖「搜索建议」开关，因此 TextWatcher 无条件注册
            keywordInput.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable) {
                    refreshClearButton(s)
                    // searchKeyword() 内部也会 setText/clearFocus，会再次回调到这里；
                    // 不拦住就会在搜索执行过程中又发起一次建议请求
                    if (refreshing) return

                    val keyword = s.toString()

                    if (suggestionRunnable != null) {
                        handler.removeCallbacks(suggestionRunnable!!)
                    }

                    // 换词就作废旧请求和已显示的建议，不能等新请求成功才清掉旧词。
                    suggestionGeneration++
                    suggestionsKeyword = null
                    if (searchSuggestions.isNotEmpty()) {
                        searchSuggestions.clear()
                        searchSuggestionsAdapter.notifyDataSetChanged()
                    }
                    if (suggestionsPanel.visibility == View.VISIBLE) hideDropdowns()

                    if (keyword.isEmpty()) {
                        val skipEmptyHistory = suppressEmptyHistory
                        suppressEmptyHistory = false
                        runOnUiThread {
                            if (SearchDropdownPolicy.shouldShowHistoryOnEmptyText(
                                    hasFocus = keywordInput.hasFocus(),
                                    suppressEmptyHistory = skipEmptyHistory,
                                    historyEnabled = historyEnabled
                                )
                            ) {
                                showHistoryDropdown()
                            }
                        }
                    } else {
                        suppressEmptyHistory = false
                        if (!suggestionsEnabled) return
                        val gen = suggestionGeneration
                        suggestionRunnable = Runnable {
                            Thread {
                                try {
                                    val suggestions = SearchApi.getSearchSuggestions(keyword)
                                    runOnUiThread {
                                        // 过期请求、刷新中、页面销毁或输入框已失焦时直接丢弃，
                                        // 防止晚到的空建议回调强行把历史重新盖到搜索结果上
                                        if (!SearchDropdownPolicy.shouldApplySuggestionsResult(
                                                genMatch = gen == suggestionGeneration,
                                                refreshing = refreshing,
                                                pageAlive = !isFinishing && !isDestroyed,
                                                inputHasFocus = keywordInput.hasFocus()
                                            )
                                        ) return@runOnUiThread
                                        searchSuggestions.clear()
                                        suggestionsKeyword = keyword
                                        searchSuggestions.addAll(suggestions)
                                        searchSuggestionsAdapter.notifyDataSetChanged()

                                        if (suggestions.isNotEmpty()) {
                                            showSuggestionsDropdown()
                                        } else {
                                            showHistoryDropdown()
                                        }
                                    }
                                } catch (e: Exception) {
                                    Log.e("SearchActivity", "获取搜索建议失败", e)
                                }
                            }.start()
                        }
                        handler.postDelayed(suggestionRunnable!!, 300)
                    }
                }
            })

            val intentKeyword = intent.getStringExtra("keyword")
            if (intentKeyword != null) {
                findViewById<View>(R.id.top).setOnClickListener { finish() }
                keywordInput.setText(intentKeyword)
                MsgUtil.showMsg(UiText.of("可点击标题栏返回详情页"))
                // 从话题等「点一下就期待有结果」的入口进来时直接搜（26.10.19 话题点击落地），
                // 别让用户带着关键词停在空列表上再点一次放大镜。别处只传 keyword 的调用方行为不变。
                if (intent.getBooleanExtra("auto_search", false)) {
                    // 不能在这里直接调：onCreate 阶段 ViewPager 的 fragment 还没创建，
                    // searchKeyword 里的 findFragmentByTag 全是 null，关键词送不到任何一页，
                    // 用户看到的就是「有关键词但没结果」。等页面第一帧布局完成后再搜。
                    viewPager.post {
                        if (!isFinishing && !isDestroyed) searchKeyword(intentKeyword)
                    }
                }
            }
        }
    }

    /**
     * 长按搜索按钮：把输入框里的内容当「链接或 ID」打开，而不是去搜索。
     *
     * 26.11.30 起不再只认 BV 号与 http(s) 链接——`bilibili://` 原生 scheme、省掉协议的短链、
     * `【标题-哔哩哔哩】 https://b23.tv/…` 这种整段分享文案都认，解析与跳转复用外部深链入口那一套
     * （DeepLinkInput → DeepLinkRoute → DeepLinkDispatcher）。一个都认不出时提示一次，
     * 不再像以前那样按下去毫无反应。
     */
    fun jumpToTargetId(view: View): Boolean {
        val text = keywordInput.text.toString()
        if (!LinkUrlUtil.handleId(this, text)) {
            MsgUtil.showMsgLong(UiText.of("这里没有可打开的链接或 ID"))
        }
        return true
    }

    /**
     * 标题随搜索类别页变化（搜索-视频 / 搜索-番剧 / 搜索-专栏 / 搜索-用户 / 搜索-直播）。
     * 仅修改标题文字，不影响标题栏点击（菜单/返回详情）与长按搜索按钮等隐藏功能
     */
    private fun updatePageName(position: Int) {
        val key = categoryList.getOrNull(position) ?: return
        setPageName(getString(R.string.search_category_page_title, categoryLabel(key)))
    }

    private fun categoryLabel(key: String): String = when (key) {
        "video" -> getString(R.string.settingtext_searchsortactivity_001)
        "bangumi" -> getString(R.string.settingtext_searchsortactivity_002)
        "article" -> getString(R.string.settingtext_searchsortactivity_003)
        "user" -> getString(R.string.settingtext_searchsortactivity_004)
        "live" -> getString(R.string.settingtext_searchsortactivity_005)
        else -> key
    }

    // ID 只与类别有关，设置重排时已加载的 Fragment 不会错挂到新标签。
    private fun categoryId(key: String): Long = defaultCategoryOrder.indexOf(key).toLong()

    private fun findCategoryFragment(position: Int): SearchFragment? {
        val key = categoryList.getOrNull(position) ?: return null
        return supportFragmentManager.findFragmentByTag("f${categoryId(key)}") as? SearchFragment
    }

    private fun bindCategoryStrip() {
        categoryStrip.bind(categoryList.map(::categoryLabel)) { index ->
            if (viewPager.currentItem != index && index in categoryList.indices) {
                viewPager.setCurrentItem(index, false)
            }
        }
        refreshCategoryStrip()
    }

    private fun refreshCategoryStrip() {
        categoryStrip.setShown(PageSegmentPreferences.isShown(PageSegmentPreferences.Page.SEARCH))
        categoryStrip.render(viewPager.currentItem)
    }

    /**
     * 根据用户偏好设置构建启用的搜索类别列表
     * 视频始终启用且在第一位；其他类别根据设置决定是否显示及排序
     */
    private fun buildCategoryList() {
        categoryList = ArrayList()

        // 读取已保存的排序配置
        val sortConf = SharedPreferencesUtil.getString(SharedPreferencesUtil.SEARCH_CATEGORY_SORT, "")

        // 旧逻辑要求保存的类别数必须与默认表完全相等，一旦默认表加了新类别（本次加「番剧」），
        // 旧配置就会整份作废，用户在设置页排好的顺序也随之失效（而设置页目前只能写 4 个类别）。
        // 改成：保存的每一项都是已知类别就采用它，默认表里新增、旧配置里还没有的类别补在后面。
        val savedKeys: List<String> = if (TextUtils.isEmpty(sortConf)) emptyList() else sortConf.split(";")
        val savedKeysUsable = savedKeys.isNotEmpty() && savedKeys.all { defaultCategoryOrder.contains(it) }

        if (savedKeysUsable) {
            // 使用已保存的排序顺序
            for (key in savedKeys.distinct()) {
                if (isCategoryEnabled(key)) {
                    categoryList.add(key)
                }
            }
            // 补上保存配置里还没有的类别（版本升级新增、设置页尚未提供开关的 tab）
            for (key in defaultCategoryOrder) {
                if (!savedKeys.contains(key) && isCategoryEnabled(key)) {
                    categoryList.add(key)
                }
            }
        } else {
            // 使用默认排序顺序
            for (key in defaultCategoryOrder) {
                if (isCategoryEnabled(key)) {
                    categoryList.add(key)
                }
            }
        }

        // 确保视频搜索始终存在
        if (!categoryList.contains("video")) {
            categoryList.add(0, "video")
        }
    }

    /**
     * 判断指定搜索类别是否启用
     * 视频搜索始终启用
     */
    private fun isCategoryEnabled(categoryKey: String): Boolean {
        return when (categoryKey) {
            "video" -> true  // 视频始终启用
            "bangumi" -> SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.SEARCH_CATEGORY_BANGUMI_SHOW, true)
            "article" -> SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.SEARCH_CATEGORY_ARTICLE_SHOW, true)
            "user" -> SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.SEARCH_CATEGORY_USER_SHOW, true)
            "live" -> SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.SEARCH_CATEGORY_LIVE_SHOW, true)
            else -> false
        }
    }

    /**
     * 根据类别key创建对应的搜索Fragment
     */
    private fun createFragmentForCategory(categoryKey: String): Fragment {
        return when (categoryKey) {
            "video" -> SearchVideoFragment.newInstance()
            "bangumi" -> SearchBangumiFragment.newInstance()
            "article" -> SearchArticleFragment.newInstance()
            "user" -> SearchUserFragment.newInstance()
            "live" -> SearchLiveFragment.newInstance()
            else -> SearchVideoFragment.newInstance()
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    override fun onResume() {
        super.onResume()
        // 从设置返回时应用历史开关，不使用页面创建时的陈旧值；保留开关只控制显示的语义。
        if (::searchHistoryAdapter.isInitialized) {
            val oldHistoryEnabled = historyEnabled
            historyEnabled = SearchHistoryStore.isEnabled()
            val latestHistory = SearchHistoryStore.read()
            if (searchHistory != latestHistory) {
                searchHistory.clear()
                searchHistory.addAll(latestHistory)
                searchHistoryAdapter.notifyDataSetChanged()
            }
            if (!historyEnabled && historyPanel.visibility == View.VISIBLE) {
                hideDropdowns()
            } else if (historyEnabled && !oldHistoryEnabled && !hasSearched) {
                showHistoryDropdown()
            } else {
                refreshHistoryClearButton()
            }
        }
        // 从设置页返回后，重新加载分类列表以应用最新设置
        if (::categoryList.isInitialized && ::viewPager.isInitialized) {
            val previous = categoryList.toList()
            val active = previous.getOrNull(viewPager.currentItem)
            buildCategoryList()
            if (previous != categoryList) {
                val selected = active?.let { categoryList.indexOf(it) }?.coerceAtLeast(0) ?: 0
                viewPager.adapter?.notifyDataSetChanged()
                viewPager.offscreenPageLimit = maxOf(1, categoryList.size - 1)
                viewPager.setCurrentItem(selected, false)
                bindCategoryStrip()
                refreshSortBar()
            } else {
                refreshCategoryStrip()
            }
            updatePageName(viewPager.currentItem)
        }
    }

    /**
     * 弹出搜索彩蛋，并把输入框清空（反馈 #264）。
     *
     * 原先命中彩蛋只 showText 就 return，输入框里那个词还留着；彩蛋页按返回回到搜索页后，
     * 用户再点一次搜索又会命中同一个词 —— 彩蛋反复弹、搜索永远执行不了。
     * 这里顺手清空输入框，下一次点击走的是「还没输入内容喵~」那条正常路径。
     *
     * 先 clearFocus 再置空：afterTextChanged 里「空关键词 + 有焦点」会把历史面板弹出来，
     * 彩蛋刚关掉就盖一层历史浮层，看起来像是搜索坏了。
     */
    private fun showSearchEgg(content: String) {
        runOnUiThread {
            suppressFocusDropdown = true
            suppressEmptyHistory = false
            // 先作废建议请求、收浮层、交还列表焦点，再清输入框并 clearFocus，
            // 避免系统把焦点反弹回输入框导致历史面板重新弹出
            suggestionGeneration++
            if (suggestionRunnable != null) handler.removeCallbacks(suggestionRunnable!!)
            hideDropdowns()
            focusActiveResultList()
            keywordInput.clearFocus()
            keywordInput.setText("")
            keywordInput.post { suppressFocusDropdown = false }
        }
        MsgUtil.showText(UiText.of("特殊彩蛋"), content)
    }

    @SuppressLint("NotifyDataSetChanged")
    fun searchKeyword(str: String) {
        // 关键词先过一遍清洗：默认搜索内容可能是「韭菜实验室·16小时前更新」这种带更新时间尾巴的
        // 提示词，原样拿去搜会把时间描述算进关键词（搜不出东西），还会被记进搜索历史（反馈的 bug）
        var keyword = SearchKeywordCleaner.clean(str)
        if (keyword.contains("Robin") || keyword.contains("robin")) {
            if (keyword.contains("撅")) {
                showSearchEgg(getString(R.string.egg_special))
                return
            }
            if (keyword.contains("纳西妲")) {
                showSearchEgg(getString(R.string.egg_robin_nahida))
                return
            }
        }
        for (s in specialList) {
            if (keyword.contains(s)) {
                showSearchEgg(getString(R.string.egg_warmwords_warmworld))
                return
            }
        }
        // 「紫色空灵」（RE 版主开发者）的专属彩蛋：要求同时带角色名，避免单搜开发者名误触
        if (keyword.contains("紫色空灵") && keyword.contains("纳西妲")) {
            showSearchEgg(getString(R.string.egg_zisekongling_nahida))
            return
        }

        if (!refreshing) {
            // 空关键词要在收起浮层之前拦下（反馈 #52）：原先先 hideDropdowns() 再判空 return，
            // 搜索没执行、历史记录却被藏起来了，只能切走页面再回来才重新出现。
            if (keyword.isEmpty()) {
                // 默认搜索内容同样要清洗：占位词就是「·16小时前更新」那种形态时，清洗后为空
                // 就按「没输入内容」处理，而不是拿一串时间描述去搜
                keyword = if (defaultSearchContentEnabled) SearchKeywordCleaner.clean(defaultSearchContent) else ""
                if (keyword.isEmpty()) {
                    runOnUiThread { MsgUtil.showMsg(UiText.of("还没输入内容喵~")) }
                    return
                }
            }

            // 搜索一旦真正执行，就要收起浮层并作废还没返回的建议请求：
            // 否则那个请求返回后会把建议卡片或历史面板重新盖在搜索结果上
            suggestionGeneration++
            if (suggestionRunnable != null) handler.removeCallbacks(suggestionRunnable!!)
            hasSearched = true
            runOnUiThread {
                collapseSearchPanel()
                refreshSortBar()
            }

            if (Objects.equals(lastKeyword, keyword)) {
                // 同一个词再点一次搜索也要重搜：网络刚恢复时，用户最自然的动作就是再点一下搜索。
                // 原先这里直接短路返回，失败后只能退出搜索页重进（反馈 #364）。
                runOnUiThread {
                    val fragmentCurr =
                        findCategoryFragment(viewPager.currentItem)
                    fragmentCurr?.retry()
                }
            } else {
                refreshing = true
                lastKeyword = keyword

                // 开关只影响显示：关掉也照记（列表看不见，但换个开关就回来）
                if (!searchHistory.contains(keyword)) {
                    try {
                        searchHistory.add(0, keyword)
                        SearchHistoryStore.save(searchHistory)
                        runOnUiThread {
                            searchHistoryAdapter.notifyItemInserted(0)
                            searchHistoryAdapter.notifyItemRangeChanged(0, searchHistory.size)
                            historyRecyclerview.scrollToPosition(0)
                            // 第一次搜索后历史才从空变非空，「清空」入口要跟着出现
                            refreshHistoryClearButton()
                        }
                    } catch (e: Exception) {
                        runOnUiThread { MsgUtil.err(e) }
                    }
                } else {
                    try {
                        val pos = searchHistory.indexOf(keyword)
                        searchHistory.remove(keyword)
                        searchHistory.add(0, keyword)
                        SearchHistoryStore.save(searchHistory)
                        runOnUiThread {
                            searchHistoryAdapter.notifyItemMoved(pos, 0)
                            searchHistoryAdapter.notifyItemRangeChanged(0, searchHistory.size)
                            historyRecyclerview.scrollToPosition(0)
                            refreshHistoryClearButton()
                        }
                    } catch (e: Exception) {
                        runOnUiThread { MsgUtil.err(e) }
                    }
                }

                try {
                    for (i in 0 until categoryList.size) {
                        val fragmentById = findCategoryFragment(i)
                        if (fragmentById != null)
                            fragmentById.update(keyword)
                    }
                    val fragmentCurr = findCategoryFragment(viewPager.currentItem)
                    if (fragmentCurr != null) {
                        fragmentCurr.refresh()
                        requestFragmentFocus()
                    }
                } catch (e: Exception) {
                    report(e)
                }
                refreshing = false
            }
        }
    }

    /**
     * 绑定排序入口（搜索框最左边的图标）。可见性与点击行为按当前分类在 [refreshSortBar] 里填。
     */
    private fun setupSortBar() {
        sortButton = findViewById(R.id.searchSortButton)
        keywordPaddingStart = keywordInput.paddingStart
        refreshSortBar()
    }

    /**
     * 按当前分类刷新排序入口：支持排序的分类（视频 / 专栏）且已搜过才显示图标，其余隐藏。
     *
     * 图标长在搜索框**内部**，显隐不改变任何布局尺寸（`ViewPager` 一直锚在顶栏下方），
     * 所以这里不联动搜索框的收起动画——那是 [onScrolled] 自己的事。
     *
     * 被风控挡下（`SearchApi.RiskControlException`，wbi 与旧接口都没结果）时图标压暗，
     * 点它会提示「请稍候再试」**并真的重拉一次**（[SearchFragment.retry]）：
     * 风控态下下拉刷新是关的、同关键词再搜也会短路，不给一条真正的重试路径图标就永久锁死了。
     */
    private fun refreshSortBar() {
        if (isFinishing || isDestroyed) return
        if (!::sortButton.isInitialized) return
        val fragment = findCategoryFragment(viewPager.currentItem)
        val options = fragment?.sortOptions().orEmpty()
        if (fragment == null || !hasSearched || options.isEmpty()) {
            applySortIconVisible(false)
            return
        }

        // 风控状态可能在后台线程变化，装一次回调让宿主跟着重画
        fragment.onSortStateChanged = { refreshSortBar() }
        applySortIconVisible(true)

        if (fragment.isSortBlocked()) {
            sortButton.alpha = 0.4f
            sortButton.contentDescription = getString(R.string.text_search_sort_blocked)
            sortButton.setOnClickListener {
                MsgUtil.showMsg(getString(R.string.msg_search_sort_retry_later))
                // 不能只弹提示不干活：风控态下下拉刷新是关的、同关键词再搜也会短路，
                // 不给一条真正的重试路径的话按钮就永久锁死了（26.10.24 审查发现）
                fragment.retry()
            }
        } else {
            sortButton.alpha = 1f
            val current = options.firstOrNull { it.order == fragment.currentSortOrder() } ?: options[0]
            // 图标没有文字，用 contentDescription 把「排序：综合」这句读屏念出来，
            // 顺带让当前档位在无障碍/调试时可见
            sortButton.contentDescription =
                getString(R.string.text_search_sort_button, getString(current.labelRes))
            sortButton.setOnClickListener { showSortDialog(fragment, options, current.order) }
        }
    }

    /**
     * 排序图标显隐 + 给图标让出输入框左侧的内边距。
     *
     * 图标是压在输入框上的（ConstraintLayout 里同起点），不占 `EditText` 的宽度，所以显示时要把
     * 输入框的 `paddingStart` 从 8dp 撑到 [SORT_ICON_SLOT_DP]（3dp 边距 + 30dp 图标 + 5dp 间隙），
     * 否则文字会从图标底下穿过去；隐藏时还原成 XML 里的 8dp。
     */
    private fun applySortIconVisible(visible: Boolean) {
        sortButton.visibility = if (visible) View.VISIBLE else View.GONE
        val paddingStart = if (visible) ToolsUtil.dp2px(SORT_ICON_SLOT_DP) else keywordPaddingStart
        if (keywordInput.paddingStart != paddingStart) {
            keywordInput.setPaddingRelative(
                paddingStart,
                keywordInput.paddingTop,
                keywordInput.paddingEnd,
                keywordInput.paddingBottom
            )
        }
    }

    /** 按输入框是否有内容刷新右侧「清空搜索框」按钮（独立于搜索建议开关）。 */
    private fun refreshClearButton(text: CharSequence?) {
        if (!::searchClearButton.isInitialized || !::keywordInput.isInitialized) return
        applyClearIconVisible(SearchDropdownPolicy.shouldShowClearButton(text))
    }

    /**
     * 清空图标显隐 + 动态调整输入框 `paddingEnd`，避免文字穿到 `×` 图标下面。
     * 只改 `paddingEnd`，保留 [applySortIconVisible] 维护的 `paddingStart`。
     */
    private fun applyClearIconVisible(visible: Boolean) {
        searchClearButton.visibility = if (visible) View.VISIBLE else View.GONE
        val paddingEnd = if (visible) ToolsUtil.dp2px(CLEAR_ICON_SLOT_DP) else keywordPaddingEnd
        if (keywordInput.paddingEnd != paddingEnd) {
            keywordInput.setPaddingRelative(
                keywordInput.paddingStart,
                keywordInput.paddingTop,
                paddingEnd,
                keywordInput.paddingBottom
            )
        }
    }

    /**
     * 点击搜索框内「清空搜索框」（×）按钮：
     * - 绝不触碰本地搜索历史（清空全部历史只走头部「清空记录」+ 二次确认）；
     * - 已搜索态只清文字不强弹整屏历史（保留下方视频可读），同时拉起软键盘方便重输；
     * - 未搜索态（首次进入）照常显示历史浮层。
     */
    private fun clearKeywordInput() {
        suggestionGeneration++
        suggestionRunnable?.let { handler.removeCallbacks(it) }
        searchSuggestions.clear()
        suggestionsKeyword = null
        searchSuggestionsAdapter.notifyDataSetChanged()

        val suppressHistory = SearchDropdownPolicy.shouldSuppressHistoryAfterClear(hasSearched)
        suppressEmptyHistory = suppressHistory
        keywordInput.clearComposingText()
        keywordInput.setText("")
        keywordInput.setSelection(0)
        refreshClearButton(keywordInput.text)

        if (suppressHistory) {
            hideDropdowns()
            // 确保输入焦点留在框内方便继续打字；下次再点输入框仍可手动叫出历史
            if (!keywordInput.hasFocus()) {
                suppressFocusDropdown = true
                keywordInput.requestFocus()
                keywordInput.post { suppressFocusDropdown = false }
            }
        } else {
            showHistoryDropdown()
        }
        keywordInput.post {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(keywordInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    /** 主动收起历史/建议浮层并关闭软键盘，同时把焦点安全交还给当前结果列表。 */
    private fun collapseSearchPanel() {
        suppressFocusDropdown = true
        suppressEmptyHistory = false
        suggestionGeneration++
        suggestionRunnable?.let { handler.removeCallbacks(it) }

        val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val curFocus = currentFocus ?: keywordInput
        manager.hideSoftInputFromWindow(curFocus.windowToken, InputMethodManager.HIDE_NOT_ALWAYS)

        hideDropdowns()
        focusActiveResultList()
        if (keywordInput.hasFocus()) {
            keywordInput.clearFocus()
        }
        keywordInput.post { suppressFocusDropdown = false }
    }

    /** 把焦点交给当前分类的结果列表，防止 clearFocus() 找不到候选者反弹回输入框。 */
    private fun focusActiveResultList() {
        val fragmentCurr = findCategoryFragment(viewPager.currentItem)
        val rv = fragmentCurr?.view?.findViewById<View>(R.id.recyclerView) ?: return
        rv.isFocusable = true
        rv.isFocusableInTouchMode = true
        rv.requestFocus()
    }

    private fun isAnyDropdownVisible(): Boolean {
        if (!::historyPanel.isInitialized || !::suggestionsPanel.isInitialized) return false
        return historyPanel.visibility == View.VISIBLE || suggestionsPanel.visibility == View.VISIBLE
    }

    /** 按当前输入内容决定打开建议还是历史（只有有内容且确实拿到建议才显示建议）。 */
    private fun showAppropriateDropdownForCurrentInput() {
        if (!::searchHistoryAdapter.isInitialized || !::searchSuggestionsAdapter.isInitialized) return
        val keyword = keywordInput.text.toString()
        if (SearchDropdownPolicy.shouldUseSuggestions(
                keyword, suggestionsEnabled, searchSuggestions.isNotEmpty(), suggestionsKeyword,
                if (hasSearched) lastKeyword else null
            )
        ) {
            showSuggestionsDropdown()
        } else {
            showHistoryDropdown()
        }
    }

    /**
     * 按修法 A 动态限制浮层高度：
     * - 未搜索过（`!hasSearched`）或容器尚未完成测量：传 `0` 取消限高，保证历史完整显示不压成 0px；
     * - 已搜索过：限制为搜索栏下方可用高度的 52%，露出 dimmed 结果区供点遮罩收起。
     */
    private fun applyDropdownMaxHeight(panel: View) {
        val lp = panel.layoutParams as? ConstraintLayout.LayoutParams ?: return
        val containerHeight = viewPager.height - searchBar.height
        val minPx = ToolsUtil.dp2px(DROPDOWN_MIN_HEIGHT_DP)
        val maxPx = SearchDropdownPolicy.computeDropdownMaxHeightPx(
            containerHeightPx = containerHeight,
            hasSearched = hasSearched,
            minPx = minPx
        )
        val targetMax = if (maxPx == SearchDropdownPolicy.UNSET_MAX_HEIGHT) 0 else maxPx
        lp.constrainedHeight = true
        if (lp.matchConstraintMaxHeight != targetMax) {
            lp.matchConstraintMaxHeight = targetMax
            panel.layoutParams = lp
        }
    }

    /** 确保浮层弹出时搜索栏在屏内可见，避免浮层锚在滚走的搜索栏底下。 */
    private fun ensureSearchBarVisible() {
        if (!::searchBar.isInitialized) return
        if (!searchBarVisible || searchBar.visibility != View.VISIBLE || searchBar.translationY != 0f) {
            searchBarAnimator?.cancel()
            searchBarAnimator = null
            searchBarVisible = true
            searchBar.translationY = 0f
            searchBar.visibility = View.VISIBLE
        }
    }

    /** 历史 / 建议浮层统一从这里开关（修法 A：包裹高度 + 已搜索态限高 + 防误触遮罩）。 */
    private fun showHistoryDropdown() {
        if (!::historyPanel.isInitialized || !::suggestionsPanel.isInitialized) return
        // 开关关掉只是历史区不显示，记录仍在本地（26.11.23 起「关闭」= 隐藏，不再清空）
        if (!historyEnabled || !::searchHistory.isInitialized || (searchHistory.isEmpty() && !hasSearched)) {
            hideDropdowns()
            return
        }
        ensureSearchBarVisible()
        suggestionsPanel.visibility = View.GONE
        suggestionsRecyclerview.visibility = View.GONE
        historyPanel.visibility = View.VISIBLE
        historyRecyclerview.visibility = View.VISIBLE
        historyRecyclerview.isFocusable = true
        historyRecyclerview.isFocusableInTouchMode = true
        applyDropdownMaxHeight(historyPanel)
        dropdownScrim.visibility = if (hasSearched) View.VISIBLE else View.GONE
        refreshHistoryClearButton()
        // 首次测量前 viewPager.height 可能为 0，布局完成后再补算一次限高
        if (viewPager.height <= 0) {
            viewPager.post {
                if (!isFinishing && !isDestroyed && historyPanel.visibility == View.VISIBLE) {
                    applyDropdownMaxHeight(historyPanel)
                }
            }
        }
    }

    private fun showSuggestionsDropdown() {
        if (!::historyPanel.isInitialized || !::suggestionsPanel.isInitialized) return
        ensureSearchBarVisible()
        historyPanel.visibility = View.GONE
        historyRecyclerview.visibility = View.GONE
        historyRecyclerview.isFocusable = false
        historyRecyclerview.isFocusableInTouchMode = false
        suggestionsPanel.visibility = View.VISIBLE
        suggestionsRecyclerview.visibility = View.VISIBLE
        applyDropdownMaxHeight(suggestionsPanel)
        dropdownScrim.visibility = if (hasSearched) View.VISIBLE else View.GONE
        refreshHistoryClearButton()
    }

    private fun hideDropdowns() {
        if (::historyPanel.isInitialized) historyPanel.visibility = View.GONE
        if (::suggestionsPanel.isInitialized) suggestionsPanel.visibility = View.GONE
        if (::dropdownScrim.isInitialized) dropdownScrim.visibility = View.GONE
        if (::historyRecyclerview.isInitialized) {
            historyRecyclerview.visibility = View.GONE
            historyRecyclerview.isFocusable = false
            historyRecyclerview.isFocusableInTouchMode = false
        }
        if (::suggestionsRecyclerview.isInitialized) {
            suggestionsRecyclerview.visibility = View.GONE
        }
        refreshHistoryClearButton()
    }

    /**
     * 刷新历史区头部（「搜索历史 + 收起 + 清空记录」）：
     * - 「清空记录」只在历史面板显示且确实有记录时出现；
     * - 已搜索态即使暂无历史记录，仍保留头部里的「收起」按钮以便退出。
     */
    private fun refreshHistoryClearButton() {
        if (!::historyClearButton.isInitialized || !::searchHistory.isInitialized) return
        val panelVisible = ::historyPanel.isInitialized && historyPanel.visibility == View.VISIBLE
        val hasItems = searchHistory.isNotEmpty()
        val showHeader = SearchDropdownPolicy.shouldShowHistoryHeader(
            historyEnabled = historyEnabled,
            panelVisible = panelVisible,
            hasHistoryItems = hasItems,
            hasSearched = hasSearched
        )
        val showClear = SearchDropdownPolicy.shouldShowHistoryClearButton(
            historyEnabled = historyEnabled,
            panelVisible = panelVisible,
            hasHistoryItems = hasItems
        )
        if (::historyHeader.isInitialized) {
            historyHeader.visibility = if (showHeader) View.VISIBLE else View.GONE
        }
        historyClearButton.visibility = if (showClear) View.VISIBLE else View.GONE
    }

    /** 清空全部搜索记录前的二次确认（26.11.11 反馈 #123：一键清空，多选不在本批范围）。 */
    private fun showClearHistoryConfirm() {
        // TerminalDialog 只负责拼装，**不会自己 show**，这里必须调 .show()
        TerminalDialog.confirm(
            context = this,
            title = getString(R.string.uitext_searchactivity_010),
            message = getString(R.string.uitext_searchactivity_011),
            confirmText = getString(R.string.uitext_searchactivity_009),
            cancelText = getString(R.string.btn_cancel),
            confirmIsDanger = true
        ) {
            clearSearchHistory()
        }.show()
    }

    /** 清空搜索历史：内存列表、本地存储、列表 UI 三处一起清，清完立刻刷新入口显隐。 */
    private fun clearSearchHistory() {
        if (!::searchHistory.isInitialized) return
        val oldSize = searchHistory.size
        searchHistory.clear()
        SearchHistoryStore.clear()
        // 用 range-removed 而不是 notifyDataSetChanged：本类的 @SuppressLint 只覆盖 onCreate，
        // 这里再引一次会多一条 lint 告警
        if (oldSize > 0) searchHistoryAdapter.notifyItemRangeRemoved(0, oldSize)
        refreshHistoryClearButton()
        MsgUtil.showMsg(getString(R.string.uitext_searchactivity_012))
    }

    /**
     * 排序选择弹窗：与番剧选集（`BangumiInfoFragment.getEposideChooseDialog`）同一款
     * `TerminalDialog.singleChoice`——选中项走「主色 + 加粗 + 右侧 ✓」的单选列表，选中项即当前排序。
     *
     * 这个弹窗**不会自动关闭**（选集场景要在回调里做越界校验），所以这里自己 `dismiss()`。
     */
    private fun showSortDialog(
        fragment: SearchFragment,
        options: List<SearchSortOption>,
        currentOrder: String
    ) {
        val labels = options.map { getString(it.labelRes) }
        val checked = options.indexOfFirst { it.order == currentOrder }.coerceAtLeast(0)
        // TerminalDialog 只负责拼装，**不会自己 show**（与番剧选集同一约定），这里必须调 .show()
        TerminalDialog.singleChoice(
            context = this,
            title = getString(R.string.text_search_sort_title),
            items = labels,
            checked = checked
        ) { sheet, which ->
            sheet.dialog.dismiss()
            options.getOrNull(which)?.let { fragment.selectSort(it.order) }
            refreshSortBar()
        }.show()
    }

    /**
     * 列表滚动时收起 / 展开搜索框。
     *
     * **这段是 26.10.26 按用户要求逐字回退到「没加搜索排序之前」的实现**（当时 `c8764ba^`）：
     * 只对搜索框做 `translationY` 平移，200ms 后置 `GONE`；`ViewPager` 一直锚在顶栏下方，
     * 不参与任何高度动画。加排序功能那版把它换成了「搜索框 + 排序条共用一条 `ValueAnimator`
     * 收放真实高度」（`applyTopChrome`），现在排序入口挪进搜索框内部，不需要那套联动了。
     */
    fun onScrolled(dy: Int) {
        val measured = searchBar.height
        if (measured > 0) searchBarHeightCache = measured
        val height = (if (measured > 0) measured else searchBarHeightCache) + ToolsUtil.dp2px(2f)
        if (height > 0) {
            val nowMs = SystemClock.uptimeMillis()
            val explicitExpand = dy <= -100
            if (explicitExpand) {
                if (!searchBarVisible) {
                    searchScrollAccum = 0
                    animateSearchBar(show = true, height = height)
                }
            } else if (!ScrollRetractDecider.shouldIgnoreScrollEvent(searchBarAnimator != null, nowMs, searchCooldownUntilMs)) {
                val density = resources.displayMetrics.density
                val threshold = ScrollRetractDecider.thresholdPx(density)
                val minSlack = ScrollRetractDecider.minSlackPx(density)
                val activeRv = findCategoryFragment(viewPager.currentItem)?.view?.findViewById<RecyclerView>(R.id.recyclerView)
                val canScrollUp = activeRv?.canScrollVertically(-1) ?: false
                val canCollapse = if (activeRv != null) {
                    ScrollRetractDecider.hasEnoughScrollRoom(
                        scrollRange = activeRv.computeVerticalScrollRange(),
                        scrollExtent = activeRv.computeVerticalScrollExtent(),
                        barHeight = height,
                        minSlackPx = minSlack
                    )
                } else {
                    true
                }
                searchScrollAccum += dy
                if (searchBarVisible) {
                    if (searchScrollAccum > threshold && canCollapse) {
                        searchScrollAccum = 0
                        animateSearchBar(show = false, height = height)
                    } else if (!canCollapse && searchScrollAccum > threshold) {
                        searchScrollAccum = 0
                    } else if (searchScrollAccum < 0) {
                        searchScrollAccum = 0
                    }
                } else {
                    if (!canScrollUp && searchScrollAccum <= 0) {
                        searchScrollAccum = 0
                        animateSearchBar(show = true, height = height)
                    } else if (searchScrollAccum < -threshold) {
                        searchScrollAccum = 0
                        animateSearchBar(show = true, height = height)
                    } else if (searchScrollAccum > threshold) {
                        searchScrollAccum = 0
                    }
                }
            }
        }

        requestFragmentFocus()
    }

    @SuppressLint("ObjectAnimatorBinding")
    private fun animateSearchBar(show: Boolean, height: Int) {
        if (show == searchBarVisible) return
        val running = searchBarAnimator
        searchBarAnimator = null
        running?.cancel()

        searchBarVisible = show
        if (show) {
            searchBar.visibility = View.VISIBLE
        }
        val fromY = searchBar.translationY
        val toY = if (show) 0f else (-height).toFloat()
        val animator = ObjectAnimator.ofFloat(searchBar, "translationY", fromY, toY)
        animator.duration = 180L
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (searchBarAnimator !== animation) return
                searchBarAnimator = null
                searchCooldownUntilMs = SystemClock.uptimeMillis() + ScrollRetractDecider.COOLDOWN_MS
                if (!show) {
                    searchBar.translationY = (-height).toFloat()
                    // 保留测量高度且不触发重排，避免与 200ms postDelayed 竞态
                    searchBar.visibility = View.INVISIBLE
                } else {
                    searchBar.translationY = 0f
                    searchBar.visibility = View.VISIBLE
                }
            }
        })
        searchBarAnimator = animator
        animator.start()
    }

    private fun requestFragmentFocus() {
        // 输入框已经持有焦点或浮层仍在显示时就不要再抢：键盘弹出会改变布局并触发列表滚动回调，
        // 而滚动回调（onScrolled）每次都会走到这里，把刚拉起的键盘或浮层顶掉
        if (keywordInput.hasFocus() || isAnyDropdownVisible()) return
        val fragmentCurr = findCategoryFragment(viewPager.currentItem)
        if (fragmentCurr != null) {
            fragmentCurr.refresh()
            if (fragmentCurr.view != null) {
                val recyclerView = fragmentCurr.view!!.findViewById<View>(R.id.recyclerView)
                recyclerView.isFocusable = true
                recyclerView.isFocusableInTouchMode = true
                recyclerView.requestFocus()
            }
        }
    }

    private companion object {
        /**
         * 排序图标在搜索框里占掉的横向宽度：3dp 左边距 + 30dp 图标 + 5dp 与文字的间隙。
         * 图标显示时输入框的 `paddingStart` 要撑到这么宽，收起时还原成 XML 里的 8dp。
         */
        const val SORT_ICON_SLOT_DP = 38f

        /**
         * 清空图标在搜索框右侧占掉的横向宽度：35dp 搜索按钮区 + 26dp 清空图标 + 3dp 间隙。
         * 图标显示时输入框的 `paddingEnd` 撑到这么宽，收起时还原成 XML 里的 8dp。
         */
        const val CLEAR_ICON_SLOT_DP = 64f

        /** 已搜索态浮层限高的下限（dp），确保超小屏上仍能露出头部与至少一条历史。 */
        const val DROPDOWN_MIN_HEIGHT_DP = 72f
    }
}
