package com.RobinNotBad.BiliClient.activity.settings

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewStub
import androidx.core.view.doOnPreDraw
import com.RobinNotBad.BiliClient.util.view.ScreenCalibration
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.WearShapes
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.adapter.WearSettingRows
import com.RobinNotBad.BiliClient.ui.appearance.StandardTypography
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.google.android.material.card.MaterialCardView

class SettingMainActivity : InstanceActivity() {

    private lateinit var settingsContainer: LinearLayout
    private lateinit var searchInput: EditText
    private var entries: List<SettingsIndex.Entry>? = null
    private var indexGeneration = 0
    private var refreshOnReturn = false
    private var savedScroll = 0
    private var guide: View? = null

    @SuppressLint("MissingInflatedId", "InflateParams")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
            // 首屏先装分类。恢复上次搜索时，在索引完成后再定位滚动位置。
            buildGroups(useBackground = true)
            savedInstanceState?.getString(STATE_QUERY)?.let { searchInput.setText(it) }
            savedScroll = savedInstanceState?.getInt(STATE_SCROLL) ?: 0
            installCalibrationGuide()
            refreshIndex()
            findViewById<View>(R.id.scrollView).requestFocus()
        }
    }

    private fun installCalibrationGuide() {
        val prefs = getSharedPreferences(CalibrationGuidePolicy.PREFS, MODE_PRIVATE)
        if (!CalibrationGuidePolicy.offer(prefs.getBoolean(CalibrationGuidePolicy.SEEN, false),
                ScreenCalibration.raw, ScreenCalibration.pending, ScreenCalibration.notice, ScreenCalibration.backup) ||
            searchInput.text.isNotBlank() || savedScroll != 0) return
        val card = findViewById<ViewStub>(R.id.cal_guide_stub).inflate()
        StandardTypography.applyRole(card.findViewById(R.id.cal_guide_title), R.attr.reBiliTextSizeCardTitle)
        StandardTypography.applyRole(card.findViewById(R.id.cal_guide_desc), R.attr.reBiliTextSizeCardCaption)
        guide = card
        fun seen() { prefs.edit().putBoolean(CalibrationGuidePolicy.SEEN, true).apply() }
        card.doOnPreDraw {
            if (card.isShown && card.getGlobalVisibleRect(android.graphics.Rect())) seen()
        }
        card.findViewById<View>(R.id.cal_guide_skip).setOnClickListener {
            seen(); dismissGuide()
        }
        card.findViewById<View>(R.id.cal_guide_open).setOnClickListener {
            seen(); dismissGuide()
            startActivity(Intent(this, SettingGroupActivity::class.java).apply {
                putExtra("group_type", AppearanceTree.GROUP_LAYOUT)
                putExtra("group_title", getString(R.string.setting_group_layout_size))
                putExtra(CalibrationGuidePolicy.OPEN, true)
            })
        }
    }

    private fun dismissGuide() {
        guide?.visibility = View.GONE
        guide = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::searchInput.isInitialized) {
            outState.putString(STATE_QUERY, searchInput.text.toString())
            outState.putInt(STATE_SCROLL, findViewById<View>(R.id.scrollView).scrollY)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        dismissGuide()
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
        if (::searchInput.isInitialized) reload()
    }

    private fun reload() {
        savedScroll = findViewById<View>(R.id.scrollView).scrollY
        if (searchInput.text.isBlank()) filter("")
        refreshIndex()
    }

    /** 返回时能力、存档和可见行都可能改变。只接收最后一次构建的结果。 */
    private fun refreshIndex() {
        val generation = ++indexGeneration
        entries = null
        CenterThreadPool.run {
            val next = SettingsIndex.build()
            CenterThreadPool.runOnUiThread {
                if (generation == indexGeneration && !isFinishing && !isDestroyed) {
                    entries = next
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
        if (q.isNotEmpty()) dismissGuide()
        val index = entries
        if (q.isNotEmpty() && index == null) return
        // 清空列表会让正在后台建的那批卡片作废（见 flushGroups 的 generation 判断）
        groupsGeneration++
        settingsContainer.removeAllViews()
        if (q.isEmpty()) {
            // 走同步路径：同一帧内清空又填满，用户看不到「空一下」的闪烁
            buildGroups(useBackground = false)
            return
        }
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

    private fun buildGroups(useBackground: Boolean) {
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
        flushGroups(useBackground)
    }

    /**
     * 一张待装载的分组卡片：主线程只收集规格，卡片本身交给 [flushGroups] 去建。
     *
     * <p>多张 MaterialCardView 一起在主线程 inflate + 取主题属性，慢机上就是几十毫秒的一次性卡顿；
     * 改成「先收规格、再统一建」之后，后台建好的那批和同步建的共用同一段装载逻辑。
     */
    private class GroupSpec(
        val iconRes: Int,
        val title: String,
        val desc: String,
        val groupType: String,
        val target: Class<*>?,
        val onClick: (() -> Unit)?
    )

    private val pendingGroups = ArrayList<GroupSpec>(13)

    /** 批次号：清空列表 / 重新搜索会让在途的那批作废，避免旧卡片插到新列表里。 */
    private var groupsGeneration = 0

    /**
     * 把 [pendingGroups] 里的卡片建出来并装进列表。
     *
     * @param useBackground 是否允许在后台线程 inflate。首屏为 true；搜索框清空时走 false
     *（那条路径要同一帧填回去，否则先空一下再蹦出来）。6.0 以下一律同步：
     * 后台与主线程并发 inflate 会共享 StateListAnimator 克隆用的临时槽位、稳定复现 NPE，
     * 口径与 [com.RobinNotBad.BiliClient.util.AsyncLayoutInflaterX] 一致。
     */
    @SuppressLint("InflateParams")
    private fun flushGroups(useBackground: Boolean) {
        if (pendingGroups.isEmpty()) return
        val generation = ++groupsGeneration
        val specs = ArrayList(pendingGroups)
        pendingGroups.clear()
        val background = useBackground &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.ASYNC_INFLATE_ENABLE, true)
        if (!background) {
            inflateGroups(specs, generation, layoutInflater, 0)
            return
        }
        // 主线程先把 inflater 抓在手里：LayoutInflater 的 mConstructorArgs 是实例字段，
        // 复制一份在后台用，别碰 Activity 自己那一个。
        val source = layoutInflater
        CenterThreadPool.run {
            val inflater = source.cloneInContext(this)
            inflateGroups(specs, generation, inflater, System.currentTimeMillis())
        }
    }

    /**
     * 建卡片 + 回主线程装载。
     *
     * @param startMs 后台路径传开始时间（用于把「建」与「装」两段耗时分开记日志）；0 表示同步路径
     */
    @SuppressLint("InflateParams")
    private fun inflateGroups(
        specs: List<GroupSpec>,
        generation: Int,
        inflater: LayoutInflater,
        startMs: Long
    ) {
        val views = ArrayList<View>(specs.size)
        for (spec in specs) {
            views.add(inflater.inflate(R.layout.cell_group_header, settingsContainer, false))
        }
        if (startMs == 0L) {
            attachGroups(specs, views, generation)
            return
        }
        val inflateCost = System.currentTimeMillis() - startMs
        CenterThreadPool.runOnUiThread { attachGroups(specs, views, generation, inflateCost) }
    }

    /** 主线程：逐张绑字、挂点击、插进列表；批次已作废就整批丢掉。 */
    private fun attachGroups(
        specs: List<GroupSpec>,
        views: List<View>,
        generation: Int,
        inflateCost: Long = 0L
    ) {
        if (generation != groupsGeneration || isFinishing || isDestroyed) return
        if (inflateCost > 0L) Log.e("debug-perf", "settings groups: ${specs.size} headers inflated in ${inflateCost}ms")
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
