package com.RobinNotBad.BiliClient.activity.settings
import com.RobinNotBad.BiliClient.util.RoundScreenCompat

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.player.PlayerButtons
import com.RobinNotBad.BiliClient.player.PlayerSettingsGroups
import com.RobinNotBad.BiliClient.player.PlayerUiLayout
import com.RobinNotBad.BiliClient.util.SafeToast
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 「播放与弹幕 → 播放器界面 → 按钮布局」的排布编辑器。
 *
 * 这里不做图形预览，就是一类「点一下改一下」的设置：左边一列、右边一列、底部两侧各一节，
 * 每一格一行，点一行能换按钮 / 改成一组 / 挪位置 / 移除；每列末尾一行「加一组按钮」。
 * 收纳格不是另一种东西——它就是**一个没加成员的组**（26.11.15 统一）。
 * 「画面元素」那一节是进度条、在线人数、播放手势、标题栏、播放与暂停这些没有自己按钮、
 * 但点哪都能调一堆设置的地方。
 *
 * 排布本身存在 [SettingsKeys.PLAYER_UI_LAYOUT]，播放页 [com.RobinNotBad.BiliClient.activity.player.PlayerActivity]
 * 用同一份数据渲染真界面，所以这里改完播放时就是这个样子。
 */
class SettingPlayerUiActivity : BaseActivity() {

    private lateinit var contentList: RecyclerView
    private lateinit var cardPanel: LinearLayout
    private lateinit var cardScrim: View
    private lateinit var cardTitle: TextView
    private lateinit var cardList: RecyclerView

    private var cardSections: List<SettingSection> = emptyList()
    private var cardAdapter: SettingsAdapter? = null
    private val cardStack = ArrayDeque<CardEntry>()

    private var layout: PlayerUiLayout.Layout = PlayerUiLayout.DEFAULT
    private var loadedRaw: String = ""
    private var pendingTarget: String? = null

    private data class CardContent(val title: String, val sections: List<SettingSection>)
    private class CardEntry(val build: () -> CardContent)

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            pendingTarget = intent.getStringExtra(PlayerSettingsCatalog.EXTRA_LAYOUT)
            val legacyName = intent.getStringExtra("highlight")
            if (pendingTarget == null && !legacyName.isNullOrBlank()) {
                pendingTarget = PlayerSettingsCatalog.layoutElements.entries.firstOrNull {
                    getString(it.value) == legacyName
                }?.key ?: PlayerButtons.ALL.firstOrNull { getString(it.nameRes) == legacyName }?.let { "button.${it.key}" }
            }
        }

        asyncInflate(R.layout.activity_setting_player_ui) { _, _ ->
            contentList = findViewById(R.id.contentList)
            cardPanel = findViewById(R.id.cardPanel)
            cardTitle = findViewById(R.id.cardTitle)
            cardList = findViewById(R.id.cardList)
            cardScrim = findViewById(R.id.cardScrim)
            adaptRoundTopbar()
            cardScrim.setOnClickListener { hideCard() }
            findViewById<View>(R.id.cardClose).setOnClickListener { hideCard() }
            cardTitle.setOnClickListener {
                if (cardStack.size > 1) popCard()
            }

            findViewById<View>(R.id.pageName).setOnClickListener { finish() }
            findViewById<View>(R.id.btnFull).setOnClickListener { openFullSettings() }

            contentList.layoutManager = getLayoutManager()
            cardList.layoutManager = getLayoutManager()
            limitCardHeight()

            reloadLayout()
        }
    }

    /**
     * 圆屏下右上角已被圆弦收掉，「完整设置」不能再贴着 alignParentEnd 放。
     * 把它挪到标题下方居中：既保留与标题不重叠，也保证整段文字落在圆内、点击中心可达。
     * 仅在圆屏适配开启时改布局，方屏与其他页面的顶栏保持不变。
     */
    private fun adaptRoundTopbar() {
        if (!RoundScreenCompat.isRoundModeEnabled(this)) return
        val density = resources.displayMetrics.density
        val title = findViewById<TextView>(R.id.pageName)
        val full = findViewById<TextView>(R.id.btnFull)
        val titleParams = title.layoutParams as RelativeLayout.LayoutParams
        titleParams.removeRule(RelativeLayout.CENTER_VERTICAL)
        titleParams.removeRule(RelativeLayout.START_OF)
        titleParams.removeRule(RelativeLayout.LEFT_OF)
        titleParams.marginEnd = (8f * density).toInt()
        title.layoutParams = titleParams

        val fullParams = full.layoutParams as RelativeLayout.LayoutParams
        fullParams.removeRule(RelativeLayout.ALIGN_PARENT_END)
        fullParams.removeRule(RelativeLayout.ALIGN_PARENT_RIGHT)
        fullParams.removeRule(RelativeLayout.CENTER_VERTICAL)
        fullParams.addRule(RelativeLayout.BELOW, R.id.pageName)
        fullParams.addRule(RelativeLayout.CENTER_HORIZONTAL)
        fullParams.marginEnd = 0
        fullParams.rightMargin = 0
        fullParams.topMargin = (2f * density).toInt()
        full.layoutParams = fullParams
    }

    /**
     * 卡片限高：布局里写死 240dp，可手表屏幕本来就矮，240dp 能直接顶到状态栏、
     * 把遮罩区整块盖掉——那样手指没地方点、只剩返回键一条退路。
     * 这里取「240dp 与屏高六成」的较小值，上方永远留出能看见也能点掉的遮罩。
     */
    private fun limitCardHeight() {
        val metrics = resources.displayMetrics
        val maxByDp = (240 * metrics.density).toInt()
        val maxByScreen = (metrics.heightPixels * 0.6f).toInt()
        val height = maxByDp.coerceAtMost(maxByScreen)
        if (height <= 0) return
        val params = cardPanel.layoutParams ?: return
        params.height = height
        cardPanel.layoutParams = params
    }

    override fun onResume() {
        super.onResume()
        if (::contentList.isInitialized) {
            val currentRaw = SharedPreferencesUtil.getString(PlayerUiLayout.KEY, "")
            if (currentRaw != loadedRaw) {
                reloadLayout()
            }
        }
    }

    override fun onBackPressed() {
        if (::cardPanel.isInitialized && cardPanel.visibility == View.VISIBLE) {
            popCard()
            return
        }
        super.onBackPressed()
    }

    /** 承接 `list_choose`（下拉选择项）的回写。与「完整设置」页共用同一个顶层函数。 */
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val available = cardStack.lastOrNull()?.build?.invoke()?.sections.orEmpty()
        applyListChooseResult(requestCode, resultCode, data, available) { index ->
            val key = available[index].id
            val position = cardSections.indexOfFirst { it.id == key }
            if (position >= 0) cardAdapter?.notifyItemChanged(position)
        }
    }

    /** 这一区在这台机器上实际放几格（播放页量过就按缓存，没量到回落 3，见 [PlayerUiLayout.effectiveCapacity]）。 */
    private fun regionCapacity(region: PlayerUiLayout.Region): Int =
        PlayerUiLayout.effectiveCapacity(
            region,
            SharedPreferencesUtil.getInt(PlayerUiLayout.capacityCacheKey(region), 0)
        )

    private fun reloadLayout() {
        layout = PlayerUiLayout.load(
            { key -> SharedPreferencesUtil.getString(key, "") },
            { key, value -> SharedPreferencesUtil.putString(key, value) }
        )
        loadedRaw = PlayerUiLayout.encode(layout)
        rebuildRows()
    }

    // ---- 主列表 ----

    /**
     * 把当前排布摊成一张列表：四个区各一节，每格一行，末尾一行是「加一个按钮」。
     *
     * 列标题里带上容量（「左列（最多 5 格）」），行里的 desc 写第几格，全部走 [R.string]。
     */
    private fun rebuildRows() {
        val rows = ArrayList<SettingSection>()
        val targets = mutableMapOf<String, Int>()
        for (region in PlayerUiLayout.Region.values()) {
            // 容量按这台机器的实际值显示（反馈 #453）：播放页量过一次就按缓存，没量到回落 3 格
            val capacity = regionCapacity(region)
            rows += noteSection(
                getString(
                    R.string.setting_player_ui_region_title,
                    getString(regionNameRes(region)),
                    capacity
                )
            )
            // 底部两区紧贴着中间那个播放/暂停键，光看「中间暂停键左侧」这几个字还是容易懵，
            // 所以区首再补一句它到底贴在哪儿（26.11.15）
            regionNoteRes(region)?.let { rows += hintSection(getString(it)) }
            val slots = PlayerUiLayout.slots(layout, region)
            if (slots.isEmpty()) {
                rows += noteSection(getString(R.string.setting_player_ui_region_empty))
            }
            slots.forEachIndexed { index, slot ->
                // 搜索成员按钮时，先定位当前布局里装着它的格子，不直接执行换位或重置。
                when (slot) {
                    is PlayerUiLayout.Slot.Button -> targets["button.${slot.key}"] = rows.size
                    is PlayerUiLayout.Slot.Group -> for (key in slot.keys) targets["button.$key"] = rows.size
                }
                rows += when (slot) {
                    is PlayerUiLayout.Slot.Button -> {
                        val button = PlayerButtons.byKey(slot.key)
                        navRow(
                            button?.let { getString(it.nameRes) } ?: slot.key,
                            slotDesc(region, index, button),
                            button?.iconRes ?: R.drawable.icon_menu
                        ) { showSlotMenu(region, index) }
                    }
                    is PlayerUiLayout.Slot.Group -> if (slot.keys.isEmpty()) {
                        // 空组＝收纳格（26.11.15 统一）：成员是「没摆进布局的按钮」，布局一变
                        // 内容就变，所以副标题写它的性质，而不是列成员。
                        navRow(
                            getString(R.string.setting_player_ui_group_empty),
                            getString(R.string.setting_player_ui_more_desc),
                            R.drawable.icon_setting_group_box
                        ) { openGroupCard(region, index) }
                    } else {
                        navRow(
                            getString(R.string.setting_player_ui_group_count, slot.keys.size),
                            slot.keys.joinToString("、") { key ->
                                PlayerButtons.byKey(key)?.let { getString(it.nameRes) } ?: key
                            },
                            R.drawable.icon_setting_group_box
                        ) { openGroupCard(region, index) }
                    }
                }
            }
            if (slots.size > capacity) {
                // 这台机器放不下这么多格：多出来的槽位不渲染，里面的按钮进了「更多」收纳格
                rows += hintSection(
                    getString(R.string.setting_player_ui_region_overflow, slots.size - capacity)
                )
            }
            // 「加一组」按这台机器的实际容量判满：放了也显示不出来的格子不该让人往里加
            if (slots.size < capacity) {
                targets.getOrPut("add") { rows.size }
                // 26.11.15 统一：每区末尾只剩这一个入口。加「一组按钮」就是加一格容器——
                // 不选成员时它就是收纳格（自动收没摆进布局的按钮），选了成员就是固定组；
                // 想摆单个按钮也是走这里（组里只放 1 个，照样不拆散）。
                rows += navRow(
                    getString(R.string.setting_player_ui_add_slot),
                    getString(R.string.setting_player_ui_add_slot_desc),
                    R.drawable.icon_setting_add
                ) { openPicker(region, -1, PickMode.AddSlot) }
            }
        }

        rows += noteSection(getString(R.string.setting_player_ui_label_elements))
        targets["topbar"] = rows.size
        rows += navRow(
            getString(R.string.setting_player_ui_label_topbar),
            getString(R.string.setting_player_ui_element_desc),
            R.drawable.icon_setting_ui
        ) { onElementClick("topbar") }
        targets["progress"] = rows.size
        rows += navRow(
            getString(R.string.setting_player_ui_label_progress),
            getString(R.string.setting_player_ui_element_desc),
            R.drawable.icon_setting_progress
        ) { onElementClick("progress") }
        targets["online"] = rows.size
        rows += navRow(
            getString(R.string.setting_player_ui_label_online),
            getString(R.string.setting_player_ui_element_desc),
            R.drawable.icon_setting_people
        ) { onElementClick("online") }
        targets["blank"] = rows.size
        rows += navRow(
            getString(R.string.setting_player_ui_label_blank),
            getString(R.string.setting_player_ui_element_desc),
            R.drawable.icon_setting_blank_slot
        ) { onElementClick("blank") }
        targets["play"] = rows.size
        rows += navRow(
            getString(R.string.setting_player_ui_label_play),
            getString(R.string.setting_player_ui_element_desc),
            R.drawable.icon_setting_play_pause
        ) { onElementClick("play") }

        rows += navRow(
            getString(R.string.setting_player_ui_choose_player),
            "",
            R.drawable.icon_setting_player
        ) { startActivity(Intent(this, SettingPlayerChooseActivity::class.java)) }
        targets["reset"] = rows.size
        rows += navRow(
            getString(R.string.setting_player_ui_reset),
            "",
            R.drawable.icon_setting_reset
        ) { resetLayout() }

        val scrollState = contentList.layoutManager?.onSaveInstanceState()
        contentList.adapter = SettingsAdapter(this, rows)
        if (scrollState != null) {
            contentList.layoutManager?.onRestoreInstanceState(scrollState)
        }
        pendingTarget?.let { key ->
            pendingTarget = null
            val index = targets[key] ?: targets["add"]?.takeIf { key.startsWith("button.") }?.also {
                toast(getString(R.string.reorganize_player_placement_missing))
            } ?: return@let
            contentList.post {
                (contentList.adapter as? SettingsAdapter)?.highlight(index)
                contentList.scrollToPosition(index)
            }
        }
    }

    private fun regionNameRes(region: PlayerUiLayout.Region) = when (region) {
        PlayerUiLayout.Region.LEFT -> R.string.setting_player_ui_region_left
        PlayerUiLayout.Region.RIGHT -> R.string.setting_player_ui_region_right
        PlayerUiLayout.Region.BOTTOM_LEFT -> R.string.setting_player_ui_region_bottom_left
        PlayerUiLayout.Region.BOTTOM_RIGHT -> R.string.setting_player_ui_region_bottom_right
    }

    /** 只有底部两区需要额外解释「它相对中间暂停键在哪儿」。 */
    private fun regionNoteRes(region: PlayerUiLayout.Region): Int? = when (region) {
        PlayerUiLayout.Region.BOTTOM_LEFT -> R.string.setting_player_ui_region_note_bottom_left
        PlayerUiLayout.Region.BOTTOM_RIGHT -> R.string.setting_player_ui_region_note_bottom_right
        else -> null
    }

    private fun resetLayout() {
        applyLayout(PlayerUiLayout.DEFAULT)
        hideCard()
    }

    private fun openFullSettings() {
        startActivity(Intent(this, SettingTerminalPlayerActivity::class.java))
    }

    // ---- 点按钮 ----

    private fun showSlotMenu(region: PlayerUiLayout.Region, index: Int) {
        openRootCard(slotMenuEntry(region, index))
    }

    private fun slotMenuEntry(region: PlayerUiLayout.Region, index: Int): CardEntry = CardEntry {
        val slots = PlayerUiLayout.slots(layout, region)
        val key = (slots.getOrNull(index) as? PlayerUiLayout.Slot.Button)?.key
            ?: return@CardEntry CardContent("", emptyList())
        val button = PlayerButtons.byKey(key)
        val name = button?.let { getString(it.nameRes) } ?: key
        val rows = ArrayList<SettingSection>()
        if (button != null && (button.settingsGroup != null || button.action != null)) {
            rows += navRow(
                getString(R.string.setting_player_ui_group_member_settings, name),
                if (button.mayHide) getString(R.string.setting_player_ui_may_hide) else "",
                button.iconRes
            ) { showButtonCard(key) }
            rows += dividerSection()
        }
        rows += editRow(getString(R.string.setting_player_ui_replace)) {
            pushPicker(region, index, PickMode.ReplaceSlot)
        }
        rows += editRow(getString(R.string.setting_player_ui_make_group)) {
            applyLayout(PlayerUiLayout.replaceAt(layout, region, index, PlayerUiLayout.Slot.Group(listOf(key))))
            replaceTopCard(groupCardEntry(region, index))
        }
        if (index > 0) {
            rows += editRow(getString(R.string.setting_player_ui_move_up)) {
                applyLayout(PlayerUiLayout.move(layout, region, index, index - 1))
                replaceTopCard(slotMenuEntry(region, index - 1))
            }
        }
        if (index < slots.lastIndex) {
            rows += editRow(getString(R.string.setting_player_ui_move_down)) {
                applyLayout(PlayerUiLayout.move(layout, region, index, index + 1))
                replaceTopCard(slotMenuEntry(region, index + 1))
            }
        }
        rows += editRow(getString(R.string.setting_player_ui_remove)) {
            applyLayout(PlayerUiLayout.removeAt(layout, region, index))
            hideCard()
        }
        CardContent(name, rows)
    }

    /**
     * 一组按钮的管理卡：点成员进它的设置，另有加成员、移成员、单成员拆回单按钮、挪位置、整组移除。
     *
     * 组成员为空时这一格就是**收纳格**（成员＝没摆进布局的按钮，跟着布局自动变），
     * 所以空组不给「移成员」（没成员可移），改成提示它的性质。
     */
    private fun openGroupCard(region: PlayerUiLayout.Region, index: Int) {
        openRootCard(groupCardEntry(region, index))
    }

    private fun groupCardEntry(region: PlayerUiLayout.Region, index: Int): CardEntry = CardEntry {
        val slots = PlayerUiLayout.slots(layout, region)
        val slot = slots.getOrNull(index) as? PlayerUiLayout.Slot.Group
            ?: return@CardEntry CardContent(getString(R.string.setting_player_ui_group_title), emptyList())
        val rows = ArrayList<SettingSection>()
        if (slot.keys.isEmpty()) {
            rows += hintSection(getString(R.string.setting_player_ui_more_desc))
        } else {
            rows += noteSection(getString(R.string.setting_player_ui_group_members))
            slot.keys.forEach { key ->
                val button = PlayerButtons.byKey(key)
                val name = button?.let { getString(it.nameRes) } ?: key
                rows += navRow(
                    getString(R.string.setting_player_ui_group_member_settings, name),
                    if (button?.mayHide == true) getString(R.string.setting_player_ui_may_hide) else "",
                    button?.iconRes ?: R.drawable.icon_menu
                ) { showButtonCard(key) }
            }
        }
        rows += dividerSection()
        rows += editRow(getString(R.string.setting_player_ui_group_add_member)) {
            pushPicker(region, index, PickMode.AddGroupMember)
        }
        if (slot.keys.isNotEmpty()) {
            rows += editRow(getString(R.string.setting_player_ui_group_drop_member)) {
                pushGroupRemoveCard(region, index)
            }
        }
        if (slot.keys.size == 1) {
            rows += editRow(getString(R.string.setting_player_ui_unpack_group)) {
                val singleKey = slot.keys.first()
                applyLayout(PlayerUiLayout.replaceAt(layout, region, index, PlayerUiLayout.Slot.Button(singleKey)))
                replaceTopCard(slotMenuEntry(region, index))
            }
        }
        if (index > 0) {
            rows += editRow(getString(R.string.setting_player_ui_move_up)) {
                applyLayout(PlayerUiLayout.move(layout, region, index, index - 1))
                replaceTopCard(groupCardEntry(region, index - 1))
            }
        }
        if (index < slots.lastIndex) {
            rows += editRow(getString(R.string.setting_player_ui_move_down)) {
                applyLayout(PlayerUiLayout.move(layout, region, index, index + 1))
                replaceTopCard(groupCardEntry(region, index + 1))
            }
        }
        rows += editRow(getString(R.string.setting_player_ui_remove)) {
            applyLayout(PlayerUiLayout.removeAt(layout, region, index))
            hideCard()
        }
        CardContent(getString(R.string.setting_player_ui_group_title), rows)
    }

    /**
     * 组内成员逐条移除（单独一张卡，免得和「点进去看设置」抢同一条）。
     *
     * 移掉最后一个成员时**这一格留着**、变成空组＝收纳格（26.11.15，用户定下的：
     * 组里 0 个按钮也不拆散）。用户想彻底删掉这一格，回上一张卡点「移除这一格」。
     */
    private fun pushGroupRemoveCard(region: PlayerUiLayout.Region, index: Int) {
        pushCard(CardEntry {
            val slot = PlayerUiLayout.slots(layout, region).getOrNull(index) as? PlayerUiLayout.Slot.Group
                ?: return@CardEntry CardContent(getString(R.string.setting_player_ui_group_drop_member), emptyList())
            val rows = slot.keys.map { key ->
                val name = PlayerButtons.byKey(key)?.let { getString(it.nameRes) } ?: key
                editRow(getString(R.string.setting_player_ui_group_remove_member, name)) {
                    val nextKeys = slot.keys - key
                    applyLayout(
                        PlayerUiLayout.replaceAt(
                            layout, region, index,
                            PlayerUiLayout.Slot.Group(nextKeys)
                        )
                    )
                    if (nextKeys.isEmpty()) {
                        popCard()
                    } else {
                        renderTopCard()
                    }
                }
            }
            CardContent(getString(R.string.setting_player_ui_group_drop_member), rows)
        })
    }

    /** 选按钮卡：新增单按钮或空组 / 换掉某一格 / 往组里加成员，三种模式共用一张卡。 */
    private fun openPicker(region: PlayerUiLayout.Region, index: Int, mode: PickMode) {
        if (mode == PickMode.AddSlot && PlayerUiLayout.isFull(layout, region)) {
            toast(getString(R.string.setting_player_ui_region_full))
            return
        }
        openRootCard(pickerEntry(region, index, mode))
    }

    private fun pushPicker(region: PlayerUiLayout.Region, index: Int, mode: PickMode) {
        pushCard(pickerEntry(region, index, mode))
    }

    private fun pickerEntry(region: PlayerUiLayout.Region, index: Int, mode: PickMode): CardEntry = CardEntry {
        val title = when (mode) {
            PickMode.AddSlot -> getString(R.string.setting_player_ui_pick_button)
            PickMode.ReplaceSlot -> getString(R.string.setting_player_ui_pick_button_replace)
            PickMode.AddGroupMember -> getString(R.string.setting_player_ui_group_add_member)
        }
        val rows = ArrayList<SettingSection>()
        // 加一格时第一行是「新建一组按钮（空着就是收纳格）」
        if (mode == PickMode.AddSlot) {
            rows += editRow(getString(R.string.setting_player_ui_add_group_empty)) {
                val newIndex = PlayerUiLayout.slots(layout, region).size
                applyLayout(PlayerUiLayout.add(layout, region, PlayerUiLayout.Slot.Group(emptyList())))
                if (newIndex < region.capacity) {
                    openRootCard(groupCardEntry(region, newIndex))
                } else {
                    hideCard()
                }
            }
            rows += dividerSection()
        }
        PlayerButtons.ALL.map { button ->
            navRow(
                getString(button.nameRes),
                if (button.mayHide) getString(R.string.setting_player_ui_may_hide) else "",
                button.iconRes
            ) {
                when (mode) {
                    PickMode.AddSlot -> {
                        applyLayout(
                            PlayerUiLayout.add(layout, region, PlayerUiLayout.Slot.Button(button.key))
                        )
                        hideCard()
                    }
                    PickMode.ReplaceSlot -> {
                        applyLayout(
                            PlayerUiLayout.replaceAt(layout, region, index, PlayerUiLayout.Slot.Button(button.key))
                        )
                        hideCard()
                    }
                    PickMode.AddGroupMember -> {
                        val group = PlayerUiLayout.slots(layout, region).getOrNull(index) as? PlayerUiLayout.Slot.Group
                        when {
                            group == null -> popCard()
                            // 同一按钮在一个组里只留一份：多份会渲染出多个影子，点了互相抢状态
                            button.key in group.keys -> toast(
                                getString(R.string.setting_player_ui_group_member_exists, getString(button.nameRes))
                            )
                            else -> {
                                applyLayout(
                                    PlayerUiLayout.replaceAt(
                                        layout, region, index,
                                        PlayerUiLayout.Slot.Group(group.keys + button.key)
                                    )
                                )
                                popCard()
                            }
                        }
                    }
                }
            }
        }.forEach { rows += it }
        CardContent(title, rows)
    }

    /** 布局改了就保存 + 重排列表（保留当前滚动位置）；卡片显隐由调用方决定。 */
    private fun applyLayout(newLayout: PlayerUiLayout.Layout) {
        if (newLayout == layout) return
        layout = newLayout
        loadedRaw = PlayerUiLayout.encode(layout)
        PlayerUiLayout.save(layout) { key, value -> SharedPreferencesUtil.putString(key, value) }
        rebuildRows()
    }

    private enum class PickMode { AddSlot, ReplaceSlot, AddGroupMember }

    private fun showButtonCard(key: String) {
        val button = PlayerButtons.byKey(key) ?: return
        if (button.action == PlayerButtons.Action.OPEN_QUALITY) {
            startActivity(Intent(this, SettingQualityActivity::class.java))
            return
        }
        pushCard(CardEntry {
            val groupKey = button.settingsGroup
            val sections = if (groupKey != null) {
                PlayerSettingsGroups.group(this, groupKey)?.sections.orEmpty()
            } else {
                emptyList()
            }
            CardContent(
                getString(button.nameRes),
                sections.ifEmpty { listOf(noteSection(getString(R.string.setting_player_btn_nosettings))) }
            )
        })
    }

    // ---- 点没有按钮对应的元素 ----

    private fun onElementClick(element: String) {
        val entry = when (element) {
            "topbar" -> CardEntry {
                CardContent(
                    getString(R.string.setting_player_ui_label_topbar),
                    pick(
                        R.string.setting_player_ui_show_title,
                        R.string.setting_player_ui_show_battery,
                        R.string.setting_player_ui_battery_percent,
                        R.string.setting_player_ui_show_clock,
                        R.string.setting_player_ui_status_when_hidden,
                        R.string.setting_player_ui_status_scale
                    )
                )
            }
            "progress" -> CardEntry {
                CardContent(
                    getString(R.string.setting_player_ui_label_progress),
                    pick(
                        R.string.setting_player_high_energy,
                        R.string.setting_player_swipe_seek,
                        R.string.setting_player_swipe_seek_scale_name
                    )
                )
            }
            "online" -> CardEntry {
                CardContent(
                    getString(R.string.setting_player_ui_label_online),
                    pick(R.string.setting_player_show_online)
                )
            }
            "blank" -> CardEntry {
                CardContent(
                    getString(R.string.setting_player_ui_label_blank),
                    PlayerSettingsGroups.group(this, PlayerSettingsGroups.GESTURE)?.sections.orEmpty() +
                        pick(R.string.setting_player_scale, R.string.setting_player_double_move)
                )
            }
            "play" -> CardEntry {
                CardContent(
                    getString(R.string.setting_player_ui_label_play),
                    PlayerSettingsGroups.group(this, PlayerSettingsGroups.DEFAULTS)?.sections.orEmpty()
                )
            }
            else -> return
        }
        openRootCard(entry)
    }

    /**
     * 从全部设置项里挑几项，返回它们**所在的整个分组**——即定位到某个设置项后，
     * 把它的上下文（同组其它项）一并显示出来，用户改完还能看到相关项。
     *
     * <p>按字符串资源定位而不是按中文字面量：`SettingSection.name` 本来就是落地文案，
     * 拿它当键的话，改一个字就静默匹配不上、卡片变成空的。
     */
    private fun pick(@StringRes vararg nameRes: Int): List<SettingSection> {
        val all = PlayerSettingsGroups.flatten(this)
        return nameRes.flatMap { res ->
            val name = getString(res)
            all.filter { it.name == name }
        }
    }

    private fun noteSection(text: String) = SettingSection("title", text, "", "", "")

    /** 一段灰字说明（不是分组标题）：用在区首解释、收纳格性质这种地方。 */
    private fun hintSection(text: String) = SettingSection("note", "", "", text, "")

    private fun dividerSection() = SettingSection("divider", "", "", "", "")

    /** 一行「位置 → 按钮」：左边图标、上面标题、下面一行说明，点整行进它自己的卡。 */
    private fun navRow(title: String, desc: String, @DrawableRes iconRes: Int, onClick: () -> Unit) =
        SettingSection("nav", title, "", desc, "", SettingsAdapter.NavExtra(iconRes, { onClick() }))

    /** 槽位行的副标题：先写「哪一列第几格」，按钮在某些视频里会被收起时再加一句注意。 */
    private fun slotDesc(region: PlayerUiLayout.Region, index: Int, button: PlayerButtons.Button?): String {
        val base = getString(R.string.setting_player_ui_region_desc, getString(regionNameRes(region)), index + 1)
        return if (button?.mayHide == true) {
            base + " · " + getString(R.string.setting_player_ui_may_hide)
        } else {
            base
        }
    }

    /** 一行可点的动作（`button` 类型，标题就是动作名）。 */
    private fun editRow(text: String, onClick: () -> Unit) =
        SettingSection("button", text, "", "", "", SettingsAdapter.ButtonExtra { onClick() })

    private fun toast(text: String) {
        // 反馈 #511：不再用 Activity 上下文建 Toast（页面收尾时令牌失效会抛 BadTokenException）
        SafeToast.show(text)
    }

    // ---- 卡片（带返回栈，支持二级卡回退且切换不闪屏） ----

    private fun openRootCard(entry: CardEntry) {
        cardStack.clear()
        cardStack.addLast(entry)
        renderTopCard()
    }

    private fun pushCard(entry: CardEntry) {
        cardStack.addLast(entry)
        renderTopCard()
    }

    private fun replaceTopCard(entry: CardEntry) {
        if (cardStack.isNotEmpty()) cardStack.removeLast()
        cardStack.addLast(entry)
        renderTopCard()
    }

    private fun popCard() {
        if (cardStack.size > 1) {
            cardStack.removeLast()
            renderTopCard()
        } else {
            hideCard()
        }
    }

    private fun renderTopCard() {
        val top = cardStack.lastOrNull() ?: run {
            hideCard()
            return
        }
        val content = top.build()
        if (content.sections.isEmpty()) {
            popCard()
            return
        }
        val titleText = if (cardStack.size > 1) "← ${content.title}" else content.title
        showCard(titleText, content.sections)
    }

    private fun showCard(title: String, sections: List<SettingSection>) {
        cardTitle.text = title
        cardTitle.isClickable = cardStack.size > 1
        cardSections = sections
        val adapter = SettingsAdapter(this, sections)
        cardAdapter = adapter
        cardList.adapter = adapter
        val alreadyVisible = cardPanel.visibility == View.VISIBLE
        // 上一次收起动画可能还在跑，它的 withEndAction 会把卡片设成 GONE，必须先掐掉
        cardPanel.animate().cancel()
        cardPanel.visibility = View.VISIBLE
        cardScrim.visibility = View.VISIBLE
        if (!alreadyVisible) {
            cardScrim.bringToFront()
            cardPanel.bringToFront()
            // 卡片初始在屏幕外，量到高度后滑上来（GONE 期间 height 是 0，不能在 showCard 之前算）
            cardPanel.post {
                if (cardPanel.visibility != View.VISIBLE) return@post
                cardPanel.translationY = cardPanel.height.toFloat()
                cardPanel.animate().translationY(0f).setDuration(180L).start()
            }
        } else {
            cardPanel.translationY = 0f
        }
    }

    private fun hideCard() {
        cardStack.clear()
        if (cardPanel.visibility != View.VISIBLE) return
        cardPanel.animate().cancel()
        cardScrim.visibility = View.GONE
        cardPanel.animate().translationY(cardPanel.height.toFloat()).setDuration(160L)
            .withEndAction {
                cardPanel.visibility = View.GONE
                cardList.adapter = null
                cardAdapter = null
                cardSections = emptyList()
            }.start()
    }


}
