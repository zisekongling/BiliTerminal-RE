package com.RobinNotBad.BiliClient.activity.settings

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.WearShapes
import com.RobinNotBad.BiliClient.activity.FeedbackActivity
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.adapter.WearSettingRows
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.google.android.material.card.MaterialCardView

class SettingMainActivity : InstanceActivity() {

    private lateinit var settingsContainer: LinearLayout
    private lateinit var searchInput: EditText
    /**
     * 搜索索引（把全工程的设置项拍平成一张表，见 [SettingsIndex]）。
     *
     * <p>以前是字段初始化就 [SettingsIndex.build]，也就是 Activity 一构造就无条件建整张表，
     * 哪怕用户根本不用搜索框——首层设置页打开会卡，这份构建是其中一块。改成首次搜索时才建。
     */
    private val entries: List<SettingsIndex.Entry> by lazy { SettingsIndex.build() }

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
            // 首屏这 13 张卡片允许在后台建（页面此刻还处在淡入里，看不见空窗）
            buildGroups(useBackground = true)
            // 搜索索引顺手也在后台建好：它是 [entries] 的懒加载，真要等用户敲第一个字才建，
            // 那一次输入就会明显掉帧（以前是构造期同步建，代价落在打开设置页上，见 [entries] 注释）。
            CenterThreadPool.run { entries }
            findViewById<View>(R.id.scrollView).requestFocus()
        }
    }

    /** 根据搜索词重新渲染设置项列表：空则显示分组，否则显示匹配项。 */
    private fun filter(query: String) {
        // 清空列表会让正在后台建的那批卡片作废（见 flushGroups 的 generation 判断）
        groupsGeneration++
        settingsContainer.removeAllViews()
        val q = query.trim()
        if (q.isEmpty()) {
            // 走同步路径：同一帧内清空又填满，用户看不到「空一下」的闪烁
            buildGroups(useBackground = false)
            return
        }
        var hit = 0
        for (entry in entries) {
            // name / desc 是界面上能看到的字，keywords 是「用户口语里的另一种叫法」（26.11.15 新增，
            // 见 SettingsIndex.Entry）。三处都忽略大小写，省得为了搜「density」去猜大小写。
            if (entry.name.contains(q, ignoreCase = true) ||
                entry.desc.contains(q, ignoreCase = true) ||
                entry.keywords.contains(q, ignoreCase = true)
            ) {
                addResult(entry)
                hit++
            }
        }
        // 反馈 #213：一条都没命中时以前什么都不加，removeAllViews() 之后整块空白，
        // 用户看不出是「没搜到」还是「界面卡了」。
        if (hit == 0) addNoResult()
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
        bindHeader(header, R.drawable.icon_menu_search, entry.name, SettingText.resolve(this, entry.desc))
        header.setOnClickListener { entry.open(this) }
        settingsContainer.addView(header)
    }

    private fun buildGroups(useBackground: Boolean) {
        pendingGroups.clear()
        buildPlayerGroup()
        buildAccountGroup()
        buildUIGroup()
        buildContentGroup()
        buildBangumiGroup()
        buildNotifyGroup()
        buildDisguiseGroup()
        buildDownloadGroup()
        buildMigrationGroup()
        buildLabGroup()
        buildFeedbackEntry()
        buildAboutGroup()
        buildDevGroup()
        flushGroups(useBackground)
    }

    /**
     * 一张待装载的分组卡片：主线程只收集规格，卡片本身交给 [flushGroups] 去建。
     *
     * <p>13 张 MaterialCardView 一起在主线程 inflate + 取主题属性，慢机上就是几十毫秒的一次性卡顿；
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
                // 私有注入里的页面：公开侧拿不到那个 Class，只能走 OptionalFeatures 门面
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
            "播放与播放器",
            "选择播放器、清晰度与内置播放器设置",
            // 注意：这个 "player" 是分组 id / 跳转标记，**不是** SharedPreferences 的
            // SettingsKeys.PLAYER 键，两者只是字面量碰巧相同，别顺手替换。
            "player",
            SettingPlayerChooseActivity::class.java
        )
    }

    private fun buildAccountGroup() {
        addGroup(
            R.drawable.icon_setting_account,
            "账号与登录",
            "登录、切换账号与查看登录信息",
            "account"
        )
    }

    private fun buildUIGroup() {
        addGroup(
            R.drawable.icon_setting_ui,
            "界面与外观",
            getString(R.string.settingtext_settingmainactivity_006),
            "ui"
        )
    }

    private fun buildContentGroup() {
        addGroup(
            R.drawable.icon_setting_content,
            "内容与浏览",
            "菜单、搜索、详情页、评论区与偏好",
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
            "通知设置",
            "新消息、追番更新等通知栏提醒的开关",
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
            getString(R.string.text_setting_disguise_group),
            getString(R.string.desc_setting_disguise_index),
            GROUP_DISGUISE
        )
    }

    private fun buildDownloadGroup() {
        addGroup(
            R.drawable.icon_setting_download,
            "缓存与下载",
            "下载引擎、下载选项与存储路径",
            "download"
        )
    }

    private fun buildLabGroup() {
        addGroup(
            R.drawable.icon_setting_lab,
            "高级与实验",
            "不保证能用或者用于开发调试的功能",
            "lab"
        )
    }

    /**
     * 「反馈与建议」直达入口（26.12.12 用户要求「反馈放到设置的首页」）。
     *
     * 原先它埋在「关于与帮助 → 反馈与统计」二级分组里，发一条反馈要点三层；现在设置首页第一层
     * 就能直接进。分组页里那条已删掉（两个入口会让人猜哪个才是「真」的），「我的反馈」与
     * 匿名统计 / 崩溃上报那几个开关仍留在原分组。
     */
    private fun buildFeedbackEntry() {
        addGroup(
            R.drawable.icon_setting_send,
            getString(R.string.pagename_feedback),
            getString(R.string.feedback_entry_desc),
            // 点击走 target 直接起页面，这个分组 id 只为占位（不会被拿去开 SettingGroupActivity）
            "feedback_direct",
            FeedbackActivity::class.java
        )
    }

    private fun buildAboutGroup() {
        addGroup(
            R.drawable.icon_setting_about,
            "关于与帮助",
            "版本信息、更新、公告与教程",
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
}
