package com.RobinNotBad.BiliClient.activity.settings

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.WearShapes
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.adapter.WearSettingRows
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.google.android.material.card.MaterialCardView

class SettingMainActivity : InstanceActivity() {
    override val allowEdgeToEdgeRoundBottom: Boolean get() = true

    private lateinit var settingsContainer: LinearLayout
    private lateinit var searchInput: EditText
    private var entries: List<SettingsIndex.Entry>? = null
    private var indexGeneration = 0
    private var indexLoading = false
    private var refreshOnReturn = false
    private var savedScroll = 0

    @SuppressLint("MissingInflatedId", "InflateParams")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val groups = groupSpecs()
        val cards = SettingsCards(this, R.layout.cell_group_header, groups.size)
        asyncInflate(R.layout.activity_setting_main) { _, _ ->
            settingsContainer = findViewById(R.id.settings_container)
            searchInput = findViewById(R.id.search_input)
            WearShapes.search(searchInput)
            searchInput.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable) {
                    filter(s.toString())
                }
            })
            val scrollView = findViewById<ScrollView>(R.id.scrollView)
            RoundChoiceListOverlay.installScrollView(
                this,
                scrollView,
                horizontalInsetRatio = 0f,
                fisheyeContainer = settingsContainer
            )
            // 首屏先装分类。恢复上次搜索时，在索引完成后再定位滚动位置。
            savedScroll = savedInstanceState?.getInt(STATE_SCROLL) ?: 0
            val generation = ++groupsGeneration
            cards.bind { views ->
                if (generation == groupsGeneration) attachGroups(groups, views)
            }
            savedInstanceState?.getString(STATE_QUERY)?.takeIf { it.isNotEmpty() }?.let { searchInput.setText(it) }
            scrollView.requestFocus()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::searchInput.isInitialized) {
            outState.putString(STATE_QUERY, searchInput.text.toString())
            outState.putInt(STATE_SCROLL, findViewById<View>(R.id.scrollView).scrollY)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        refreshOnReturn = true
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (refreshOnReturn && ::searchInput.isInitialized) reload()
        refreshOnReturn = false
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        displayedGroups = null
        if (::searchInput.isInitialized) reload()
    }

    private fun reload() {
        savedScroll = findViewById<View>(R.id.scrollView).scrollY
        indexGeneration++
        entries = null
        indexLoading = false
        filter(searchInput.text.toString())
    }

    /** 搜索才需要索引。连续输入共用一次构建，设置变更后丢弃旧批次。 */
    private fun loadIndex() {
        if (indexLoading) return
        val generation = ++indexGeneration
        indexLoading = true
        CenterThreadPool.run {
            val next = SettingsIndex.build()
            CenterThreadPool.runOnUiThread {
                if (generation == indexGeneration && !isFinishing && !isDestroyed) {
                    entries = next
                    indexLoading = false
                    if (searchInput.text.isNotBlank()) filter(searchInput.text.toString())
                }
            }
        }
    }

    private fun restoreScroll() {
        if (savedScroll <= 0) return
        val y = savedScroll
        savedScroll = 0
        val generation = groupsGeneration
        val scroll = findViewById<View>(R.id.scrollView)
        scroll.post { if (generation == groupsGeneration) scroll.scrollTo(0, y) }
    }

    /** 根据搜索词重新渲染设置项列表：空则显示分组，否则显示匹配项。 */
    private fun filter(query: String) {
        val q = query.trim()
        val index = entries
        if (q.isNotEmpty() && index == null) {
            loadIndex()
            return
        }
        // 清空搜索时同步填回分组。仅从子页返回时，内容相同就沿用当前卡片和滚动位置。
        groupsGeneration++
        if (q.isEmpty()) {
            val groups = groupSpecs()
            if (groups == displayedGroups) {
                savedScroll = 0
                return
            }
            val views = List(groups.size) { layoutInflater.inflate(R.layout.cell_group_header, settingsContainer, false) }
            attachGroups(groups, views)
            return
        }
        displayedGroups = null
        settingsContainer.removeAllViews()
        val matches = SettingsIndex.search(index.orEmpty(), q)
        if (matches.isEmpty()) addNoResult() else matches.forEach(::addResult)
        restoreScroll()
    }

    /**
     * 搜索无结果时的占位行（反馈 #213）。
     *
     * <p>复用缓存页那行空态（[R.layout.cell_empty_tip]）：随列表一起滚动、颜色走系统主题，
     * 不另造一套样式，也不挡住搜索框。
     */
    private fun addNoResult() {
        val tip = layoutInflater.inflate(R.layout.cell_empty_tip, settingsContainer, false) as TextView
        tip.text = getString(R.string.text_setting_search_empty)
        settingsContainer.addView(tip)
    }

    /** 添加一条搜索结果卡片，点击跳转到对应设置页/分组并定位。 */
    private fun addResult(entry: SettingsIndex.Entry) {
        val header = layoutInflater.inflate(R.layout.cell_group_header, settingsContainer, false) as MaterialCardView
        val path = entry.path.ifBlank { SettingText.resolve(this, entry.desc) }
        bindHeader(header, R.drawable.icon_menu_search, entry.name, path)
        header.setOnClickListener {
            if (!SettingsIndex.openCurrent(this, entry)) reload()
        }
        settingsContainer.addView(header)
    }

    private fun groupSpecs(): List<GroupSpec> {
        pendingGroups.clear()
        buildPlayerGroup()
        buildUIGroup()
        buildContentGroup()
        buildBangumiGroup()
        addGroup(R.drawable.icon_setting_sliders, getString(R.string.reorganize_groups_watch),
            getString(R.string.reorganize_groups_watch_desc), "watch")
        buildDownloadGroup()
        buildMigrationGroup()
        addGroup(R.drawable.icon_setting_migration, getString(R.string.pagename_settings_transfer),
            getString(R.string.desc_settings_transfer_entry), "settings_transfer", SettingsTransferActivity::class.java)
        buildNotifyGroup()
        buildAccountGroup()
        buildDisguiseGroup()
        if (SettingsPlugins.managementOrNull() != null) {
            addGroup(R.drawable.icon_setting_group_box, getString(R.string.reorganize_plugin_title),
                getString(R.string.reorganize_plugin_desc), "plugins") {
                SettingsPlugins.managementOrNull()?.open(this) ?: reload()
            }
        }
        buildFeedbackEntry()
        buildAboutGroup()
        buildDevGroup()
        return pendingGroups.toList()
    }

    private data class GroupSpec(
        val iconRes: Int,
        val title: String,
        val desc: String,
        val groupType: String,
        val target: Class<*>?,
        val onClick: (() -> Unit)?
    )

    private val pendingGroups = ArrayList<GroupSpec>(13)

    private var displayedGroups: List<GroupSpec>? = null
    // 搜索或配置变更后丢弃旧批次，避免晚到的卡片覆盖搜索结果。
    private var groupsGeneration = 0

    private fun attachGroups(specs: List<GroupSpec>, views: List<View>) {
        displayedGroups = specs
        settingsContainer.removeAllViews()
        for (i in specs.indices) {
            val header = views[i] as MaterialCardView
            bindGroupHeader(header, specs[i])
            settingsContainer.addView(header)
        }
        if (searchInput.text.isBlank()) restoreScroll()
    }

    /** 设置分组和搜索结果共用一套行布局，所有改动都在主线程完成。 */
    private fun bindHeader(header: MaterialCardView, iconRes: Int, title: String, description: String) {
        val icon = header.findViewById<ImageView>(R.id.group_icon)
        val label = header.findViewById<TextView>(R.id.group_title)
        val caption = header.findViewById<TextView>(R.id.group_desc)
        val arrow = header.findViewById<ImageView>(R.id.group_arrow)
        icon.setImageResource(iconRes)
        label.text = SettingText.resolve(this, title)
        caption.text = description
        if (UiStyle.isStrict()) {
            WearSettingRows.navigation(header, icon, label, caption, arrow)
        } else {
            arrow.setImageResource(R.drawable.arrow_forward)
        }
    }

    private fun bindGroupHeader(header: MaterialCardView, spec: GroupSpec) {
        bindHeader(header, spec.iconRes, spec.title, spec.desc)
        header.setOnClickListener {
            if (spec.onClick != null) {
                // 由能力提供方负责跳转，点击时再次核对可用性。
                spec.onClick.invoke()
            } else if (spec.target != null) {
                startActivity(Intent(this, spec.target))
            } else {
                val intent = Intent(this, SettingGroupActivity::class.java)
                intent.putExtra("group_type", spec.groupType)
                intent.putExtra("group_title", SettingText.resolve(this, spec.title))
                startActivity(intent)
            }
        }
    }

    /**
     * 添加第一层级分组入口 —— 点击后跳转到 SettingGroupActivity
     */
    private fun addGroup(
        iconRes: Int,
        title: String,
        desc: String,
        groupType: String,
        target: Class<*>? = null,
        onClick: (() -> Unit)? = null
    ) {
        pendingGroups.add(GroupSpec(iconRes, title, desc, groupType, target, onClick))
    }

    // ==================== 各分组入口构建 ====================

    private fun buildPlayerGroup() {
        addGroup(
            R.drawable.icon_setting_player,
            getString(R.string.reorganize_player_root),
            getString(R.string.reorganize_player_root_desc),
            // 注意：这个 "player" 是分组 id / 跳转标记，**不是** SharedPreferences 的
            // SettingsKeys.PLAYER 键，两者只是字面量碰巧相同，别顺手替换。
            "player",
            SettingTerminalPlayerActivity::class.java
        )
    }

    private fun buildAccountGroup() {
        addGroup(
            R.drawable.icon_setting_account,
            getString(R.string.reorganize_account),
            getString(R.string.reorganize_account_desc),
            "account"
        )
    }

    private fun buildUIGroup() {
        addGroup(
            R.drawable.icon_setting_ui,
            getString(R.string.reorganize_ui),
            getString(R.string.reorganize_ui_desc),
            "ui"
        )
    }

    private fun buildContentGroup() {
        addGroup(
            R.drawable.icon_setting_content,
            getString(R.string.reorganize_content),
            getString(R.string.reorganize_content_desc),
            "content"
        )
    }

    /**
     * 「番剧设置」分组（26.11.07）。
     *
     * <p>两个子页面（管理源 / 管理弹幕）都在私有注入里，所以整张卡片按
     * [OptionalFeatures.thirdPartySettingsAvailable] 条件挂载——公开构建下设置页与从前完全一致。
     */
    private fun buildBangumiGroup() {
        if (!OptionalFeatures.thirdPartySettingsAvailable) return
        addGroup(
            R.drawable.icon_setting_bangumi,
            getString(R.string.setting_bangumi_group),
            getString(R.string.desc_setting_bangumi_group),
            GROUP_BANGUMI
        )
    }

    /**
     * 「数据迁移」分组（26.11）。
     *
     * <p>整页都在私有注入里（private/），所以按 [OptionalFeatures.migrationAvailable] 条件挂载；
     * 公开构建下设置页与从前完全一致。点击直接拉起私有 Activity，不走 SettingGroupActivity。
     */
    private fun buildMigrationGroup() {
        if (!OptionalFeatures.migrationAvailable) return
        addGroup(
            R.drawable.icon_setting_migration,
            getString(R.string.setting_migration_entry),
            getString(R.string.desc_setting_migration_entry),
            // 这个分组 id 不会被用到（点击走 onClick 直接起私有页），只为占位
            "migration"
        ) { OptionalFeatures.openMigration(this) }
    }

    /**
     * 「通知设置」分组。
     *
     * 用户反馈「各种新加的通知应该在设置里新增一个大类-通知设置来关闭他」。原先这些开关埋在
     * 「内容与浏览 → 通用偏好 → 更新提醒」深处，等于没有入口。这里提到第一层级。
     */
    private fun buildNotifyGroup() {
        addGroup(
            R.drawable.icon_setting_notify,
            getString(R.string.reorganize_notify),
            getString(R.string.reorganize_notify_desc),
            GROUP_NOTIFY
        )
    }

    /**
     * 「伪装与安全」分组（issue #22）。
     *
     * 放第一层级而不是塞进「高级与实验」：这是给"被人走近"这种**需要立刻找到**的场景用的，
     * 埋太深等于没有。
     */
    private fun buildDisguiseGroup() {
        addGroup(
            R.drawable.icon_disguise,
            getString(R.string.reorganize_disguise),
            getString(R.string.reorganize_disguise_desc),
            GROUP_DISGUISE
        )
    }

    private fun buildDownloadGroup() {
        addGroup(
            R.drawable.icon_setting_download,
            getString(R.string.reorganize_download),
            getString(R.string.reorganize_download_desc),
            "download"
        )
    }

    private fun buildFeedbackEntry() {
        val title = OptionalFeatures.optionalMainFeedbackTitle(this) ?: return
        addGroup(
            R.drawable.icon_setting_send,
            title,
            OptionalFeatures.optionalMainFeedbackDesc(this).orEmpty(),
            "feedback_direct"
        ) {
            OptionalFeatures.openOptionalFeedbackForm(this)
        }
    }

    private fun buildAboutGroup() {
        addGroup(
            R.drawable.icon_setting_about,
            getString(R.string.reorganize_about),
            getString(R.string.reorganize_about_desc),
            "about"
        )
    }

    /**
     * 开发者工具分组 —— 仅在 Debug 构建下显示
     */
    private fun buildDevGroup() {
        if (!BiliTerminal.isDebugBuild()) return

        addGroup(
            R.drawable.icon_setting_dev,
            "开发者工具",
            "功能测试、待办清单与调试日志",
            "dev"
        )
    }

    private companion object {
        const val STATE_QUERY = "settings_query"
        const val STATE_SCROLL = "settings_scroll"
    }
}
