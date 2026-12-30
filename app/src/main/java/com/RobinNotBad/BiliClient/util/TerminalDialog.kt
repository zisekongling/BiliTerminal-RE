package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.ui.crown.CrownPlan
import com.RobinNotBad.BiliClient.ui.crown.CrownTurn
import com.RobinNotBad.BiliClient.ui.crown.CrownWindow
import com.RobinNotBad.BiliClient.util.UiText

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.TextViewCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.MonetColorEditor
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.appearance.WearShapes
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.view.DialogDragSelect
import com.RobinNotBad.BiliClient.util.view.DialogSizing
import com.RobinNotBad.BiliClient.util.view.MultiSelectGroup
import com.RobinNotBad.BiliClient.util.view.MultiSelectItem
import com.RobinNotBad.BiliClient.util.view.PaddingSettings
import com.RobinNotBad.BiliClient.util.view.MultiSelectModel
import com.RobinNotBad.BiliClient.util.view.ToggleResult
import com.RobinNotBad.BiliClient.util.view.physicalScreenSizePx

/**
 * 弹窗的唯一构造入口（终端列表方案 B，设计稿 `docs/archive/design/dialog-redesign-v2.html`）。
 *
 * <h3>为什么有这个文件</h3>
 * 全工程曾有 **17 处**裸 `AlertDialog.Builder(...)` 直接内联在业务代码里（7 个 `setItems` 菜单型、
 * 2 个 `setSingleChoiceItems` 单选型、8 个 `setMessage` 确认型）。样式问题不在调用点，而在主题层：
 * 7 族主题此前**都没有** `alertDialogTheme`，于是弹窗走 `Theme.MaterialComponents` 自带的
 * alert overlay，而不是本主题的颜色 overlay。后果三连：
 * - 正文/标题色取自 `colorOnSurface` —— 全工程 **0 处**声明，回退到 Material 默认近白 → 「白字」
 *   （主题里的 `android:colorForeground` 救不了它，Material 正文不读 colorForeground）
 * - 破坏性按钮色取自 `colorError` —— 同样 **0 处**声明 → 删除类操作没有危险语义
 * - 按钮文字色取自 `colorAccent` —— 这是**唯一**跟随主题的一项，恰好是 `#FF6699` 荧光粉 → 「粉按钮」
 * - 背景是方角无描边 → 「像安卓原生的一样」
 *
 * <h3>修复分两层，本文件是第二层</h3>
 * 1. `themes.xml` 给 7 族主题各加 `alertDialogTheme` → `ThemeOverlay.<X>.Dialog`，补上
 *    `colorSurface`/`colorOnSurface`/`colorError` 与圆角描边背景。这一层让**已有的** 17 个裸
 *    Builder 立刻变正常，调用点零改动。
 * 2. 本文件提供统一的**终端列表**外观（无按钮行、点空白处关闭；26.11.25 起条目左侧不再有
 *    `›`/`▸` 引导符，选中态改由「主色 + 加粗 + 右侧 ✓」表达，见反馈 #265），
 *    并把「二次确认」「纯提示」也收口进来。新代码一律走这里。
 *
 * <h3>颜色从哪来</h3>
 * 全部读 `?attr/`（`colorPrimary` / `colorOnSurface` / `colorError`），由当前主题的 dialog
 * overlay 解析，因此 7 套主题各自成立，**本文件不写任何色值常量**。
 *
 * <h3>不要做的事</h3>
 * - 不要在业务代码里裸写 `AlertDialog.Builder(...).setItems(...)`，见 `AGENTS.md` 禁令。
 * - 不要把按钮行加回菜单/单选：手表 300×300 表盘上纵向空间比一个「确定」值钱。
 *
 * 纯视图构造，无网络、不持有 Context 引用（Dialog 自己持有）。会**读**（不写）用户的两项界面
 * 设置：`SettingsKeys.PADDING_H/PADDING_TOP/PADDING_BOTTOM`（「界面边距」三格，与宿主页面同一套安全区，见
 * [Sheet.prepareLayout]）。尺寸预算的算术在 `util/view/DialogSizing.kt`（纯函数，有 JVM 单测）
 * ——「低分辨率设备上弹窗显示不全」（26.10.20 用户反馈）的根因就在那几行。
 */
object TerminalDialog {

    /**
     * 单选 / 多选型右侧的选中标记。
     *
     * 26.11.25 起条目左侧不再有 `›` / `▸` 引导符（反馈 #265：U+25B8 在部分手表系统字体里
     * 缺字形，行首显示成方块），选中态改由「主色 + 加粗」表达，这个 ✓ 是唯一的图标型指示。
     */
    const val GLYPH_CHECK = "✓"

    /**
     * 菜单型：一串「点一下执行一个动作」的条目。
     *
     * 对应原来的 `AlertDialog.Builder(context).setItems(...)` 7 处调用点。
     *
     * @param title  标题；null 或空则不显示标题行
     * @param items  条目文字，保持调用方原有顺序与措辞，不要在这里改写业务文案
     * @param danger 哪些下标是破坏性操作（删除/取消收藏之类），用 `colorError` 着色
     * @param onPick 选中回调，参数是条目下标
     */
    fun menu(
        context: Context,
        title: String? = null,
        items: List<String>,
        danger: Set<Int> = emptySet(),
        onPick: (Int) -> Unit
    ): AlertDialog {
        val sheet = Sheet(context, title)

        items.forEachIndexed { index, text ->
            val on = index in danger
            val row = sheet.addItem(text, danger = on) {
                // 先关再回调：回调里常会再弹一个框（「删除评论」→ 二次确认），
                // 不关的话两个弹窗会叠在一起。原裸 Builder 由系统自动 dismiss，行为一致。
                sheet.dialog.dismiss()
                onPick(index)
            }
            // 菜单项没有「选中」概念，26.11.25 起也不挂引导符（反馈 #265）：
            // 非破坏性条目走普通文字色，破坏性的保持 addItem 里的 error 色。
            if (!on) {
                row.text.setTextColor(sheet.onSurfaceColor())
            }
        }

        sheet.setHint(UiText.of("点空白处取消"))
        sheet.prepareLayout()
        return sheet.dialog
    }

    /** 实时采样与试滚继续使用统一弹窗。状态优先固定在标题栏，草稿只对这个窗口生效。 */
    internal fun crownPanel(
        context: Context,
        plan: CrownPlan,
        title: String,
        message: String,
        status: String,
        examples: List<String> = emptyList(),
        secondary: String,
        primary: String,
        retry: () -> Unit,
        ready: () -> Boolean = { true },
        next: () -> Unit,
        onTurn: (CrownTurn, ScrollView, (String) -> Unit) -> Unit
    ) {
        val sheet = Sheet(context, status)
        val instructions = "$title\n$message"
        sheet.addCrownInstructions(instructions)
        fun update(value: String) = sheet.setStatus(value, instructions)
        for (example in examples) sheet.makeReadOnly(sheet.addItem(example) {})
        sheet.addButton(secondary, sheet.secondaryColor()) {
            sheet.dialog.dismiss()
            retry()
        }
        sheet.addButton(primary, sheet.primaryColor()) {
            if (ready()) {
                sheet.dialog.dismiss()
                next()
            } else update(context.getString(R.string.rotary_continue))
        }
        val dialog = sheet.dialog as SafeAlertDialog
        dialog.crownDraft = plan
        dialog.crownHandler = { turn ->
            onTurn(turn, sheet.scrollArea, ::update)
            true
        }
        sheet.prepareLayout()
        update(status)
        dialog.show()
    }

    /**
     * 带正文的菜单型：一句说明 + 一串动作用户可选（26.11.30 播放器报错引导）。
     *
     * 与 [menu] 的唯一差别是多一行正文。有些场景必须先说清「出了什么事、为什么下面这几个
     * 是可选项」——播放器报错给「重试 / 换清晰度 / 退出」时，不解释的话用户只能瞎试。
     * 条目语义、危险着色、点空白取消都与 [menu] 一致，**同样不加按钮行**。
     *
     * @param message 正文，可含换行；放在标题与条目之间
     */
    fun actionList(
        context: Context,
        title: String? = null,
        message: CharSequence,
        items: List<String>,
        danger: Set<Int> = emptySet(),
        onPick: (Int) -> Unit
    ): AlertDialog {
        val sheet = Sheet(context, title)
        sheet.addMessage(message)
        items.forEachIndexed { index, text ->
            val on = index in danger
            val row = sheet.addItem(text, danger = on) {
                sheet.dialog.dismiss()
                onPick(index)
            }
            if (!on) row.text.setTextColor(sheet.onSurfaceColor())
        }
        sheet.setHint(UiText.of("点空白处取消"))
        sheet.prepareLayout()
        return sheet.dialog
    }

    /**
     * 单选型：选中项走「主色 + 加粗 + 右侧 ✓」，未选中保持常态色（反馈 #265 起不再有行首引导符）。
     *
     * 对应原来的 `setSingleChoiceItems` 2 处调用点（选季 / 选集）。系统单选样式在这个深色主题下
     * 选中态几乎不可见，这里改成两重指示。
     *
     * **不自动关闭**：选集场景的回调要先做越界校验再自行决定关不关
     * （见 `BangumiInfoFragment` 拒绝切到空季的逻辑），所以由调用方 dismiss。
     *
     * @param checked 初始选中下标，越界会被夹到合法范围
     * @param onPick  选中回调；如需改变选中态，调 [Sheet.setChecked] 或重新 [paintSelection]
     */
    fun singleChoice(
        context: Context,
        title: String? = null,
        items: List<String>,
        checked: Int = 0,
        onPick: (Sheet, Int) -> Unit
    ): AlertDialog {
        val sheet = Sheet(context, title)
        items.forEach { text -> sheet.addItem(text) {} }
        sheet.rows.forEachIndexed { index, row ->
            row.root.setOnClickListener { onPick(sheet, index) }
        }
        sheet.paintSelection(checked.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
        sheet.setHint(UiText.of("点空白处取消"))
        sheet.prepareLayout()
        return sheet.dialog
    }


    /**
     * 分组单选的一组规格：[header] 为不可点击的组头说明，[items] 为组内单选项，[checked] 为初始选中下标。
     */
    data class SingleChoiceGroup(
        val header: CharSequence,
        val items: List<String>,
        val checked: Int = 0
    )

    /**
     * 分组单选型：若干组「组头（[Sheet.addMessage]）+ 单选条目」，每组各自维护一个选中态。
     *
     * <p>用于空间投稿「排序 + 年份」合在一个弹窗里的场景：手表表盘放不下两个独立入口，
     * 组头不可点击、次级灰，选中项走与 [singleChoice] 相同的「主色 + 加粗 + 右侧 ✓」。
     * **不自动关闭**，由调用方在 [onPick] 里自行决定是否 dismiss。
     */
    fun singleGroupChoice(
        context: Context,
        title: String? = null,
        groups: List<SingleChoiceGroup>,
        onPick: (Sheet, groupIndex: Int, itemIndex: Int) -> Unit
    ): AlertDialog {
        val sheet = Sheet(context, title)
        val groupRows = groups.map { group ->
            if (group.header.isNotEmpty()) {
                sheet.addMessage(group.header)
            }
            group.items.map { text -> sheet.addItem(text) {} }
        }
        fun paintGroup(groupIdx: Int, selectedIdx: Int) {
            val rows = groupRows.getOrNull(groupIdx) ?: return
            rows.forEachIndexed { index, row ->
                val on = index == selectedIdx
                row.text.setTextColor(if (on) sheet.primaryColor() else sheet.onSurfaceColor())
                row.text.setTypeface(row.text.typeface, if (on) Typeface.BOLD else Typeface.NORMAL)
                row.state.text = if (on) GLYPH_CHECK else ""
            }
        }
        groups.forEachIndexed { groupIdx, group ->
            val rows = groupRows[groupIdx]
            rows.forEachIndexed { itemIdx, row ->
                row.root.setOnClickListener {
                    paintGroup(groupIdx, itemIdx)
                    onPick(sheet, groupIdx, itemIdx)
                }
            }
            if (rows.isNotEmpty()) {
                paintGroup(groupIdx, group.checked.coerceIn(0, rows.size - 1))
            }
        }
        sheet.setHint(UiText.of("点空白处取消"))
        sheet.prepareLayout()
        return sheet.dialog
    }

    /** 分组多选时每组要记的界面状态：组头行、「全选本组」行、折叠时要一起藏起来的行。 */
    private class GroupUi(
        val indices: IntArray,
        val selectableTotal: Int,
        var collapsed: Boolean,
        var header: Row? = null,
        var groupAllRow: Row? = null,
        val hideOnCollapse: MutableList<View> = ArrayList()
    )

    /**
     * 多选型（扁平）：勾选列表 + 顶部「已选 N 项」计数行 + 「全选/取消全选」行 + 底部按钮。
     *
     * <h3>为什么要有这一型</h3>
     * 26.12.05 之前「勾选列表」在各页面手写：`HistoryActivity` 的批量删除自己拼 `Sheet`、自己维护
     * `BooleanArray`、自己算全选、自己挡上限。同一种交互写了多份，口径各不相同（比如「全选」在
     * 有条目因上限没勾上时该显示「取消全选」还是「全选」）。状态收进 [MultiSelectModel]，
     * 界面只读状态，调用方只需要给条目和回调。
     *
     * <h3>交互</h3>
     * 点条目切换勾选；计数行只读；「全选」行按 [MultiSelectModel.allSelected] 在「全选 / 取消全选」
     * 之间切换；勾到 [limit] 再点会回调 [onLimitReached]；确认时一条没勾会回调 [onEmptyConfirm]
     * 且**不关窗**（关掉再重选更烦）。
     *
     * @param title          标题；null 或空则不显示标题行
     * @param items          条目，顺序保持调用方给的顺序
     * @param limit          上限，<=0 表示不限；列表比上限长时全选只勾到上限
     * @param initialChecked 初始勾选下标（按 [items] 下标），超出上限的部分静默忽略
     * @param confirmText    确认按钮文字
     * @param cancelText     取消按钮文字；传 null 则不放取消按钮
     * @param confirmIsDanger true 时确认按钮用危险色（删除类操作用）
     * @param hint           底部提示行；null 用通用提示
     * @param onLimitReached 触到上限时的提示回调（参数是上限值）；null 时组件自己把提示行换成上限说明
     * @param onEmptyConfirm 一条没勾就点确认时的回调
     * @param onConfirm      确认回调，参数是勾中的条目（升序，与 [items] 顺序一致）
     */
    fun multiChoice(
        context: Context,
        title: String? = null,
        items: List<MultiSelectItem>,
        limit: Int = 0,
        initialChecked: Set<Int> = emptySet(),
        confirmText: String = UiText.of("确定"),
        cancelText: String? = UiText.of("取消"),
        confirmIsDanger: Boolean = false,
        hint: String? = null,
        onLimitReached: ((Int) -> Unit)? = null,
        onEmptyConfirm: (() -> Unit)? = null,
        onConfirm: (List<MultiSelectItem>) -> Unit
    ): AlertDialog = buildMultiChoice(
        context = context,
        title = title,
        groups = listOf(MultiSelectGroup(title = null, items = items, expanded = true)),
        limit = limit,
        initialChecked = initialChecked,
        confirmText = confirmText,
        cancelText = cancelText,
        confirmIsDanger = confirmIsDanger,
        hint = hint,
        onLimitReached = onLimitReached,
        onEmptyConfirm = onEmptyConfirm,
        onConfirm = onConfirm
    )

    /**
     * 多选型（分组）：在 [multiChoice] 之上加「组头可折叠」与「全选本组 / 取消本组」。
     *
     * 番剧选集 / 缓存选集那两处是同一形态：几十集按季分成几组，用户既要「一次勾完这一季」，
     * 也要把不看的季折起来（300×300 表盘一屏只装得下三四行，不折叠就得一路划）。
     *
     * 组头右侧显示「展开 / 收起」，标题里带「已选 3/12」；[MultiSelectGroup.title] 为 null 的组
     * 不画组头，也就没有「全选本组」这一行（只有一个组时就是扁平形态，直接用 [multiChoice]）。
     *
     * @param groups           分组，组内条目按给定顺序排列
     * @param initialChecked   初始勾选下标（把所有组的条目按顺序拼成一个数组后的下标）
     * @param startExpanded    是否初始全部展开；默认全部收起，由调用方按场景决定
     * @param onConfirm        确认回调，参数是勾中的条目（按拼接顺序升序）
     */
    fun multiGroupChoice(
        context: Context,
        title: String? = null,
        groups: List<MultiSelectGroup>,
        limit: Int = 0,
        initialChecked: Set<Int> = emptySet(),
        startExpanded: Boolean = false,
        confirmText: String = UiText.of("确定"),
        cancelText: String? = UiText.of("取消"),
        confirmIsDanger: Boolean = false,
        hint: String? = null,
        onLimitReached: ((Int) -> Unit)? = null,
        onEmptyConfirm: (() -> Unit)? = null,
        onConfirm: (List<MultiSelectItem>) -> Unit
    ): AlertDialog = buildMultiChoice(
        context = context,
        title = title,
        groups = if (startExpanded) groups.map { MultiSelectGroup(it.title, it.items, true) } else groups,
        limit = limit,
        initialChecked = initialChecked,
        confirmText = confirmText,
        cancelText = cancelText,
        confirmIsDanger = confirmIsDanger,
        hint = hint,
        onLimitReached = onLimitReached,
        onEmptyConfirm = onEmptyConfirm,
        onConfirm = onConfirm
    )

    /** [multiChoice] 与 [multiGroupChoice] 的公共实现：扁平与分组只在「有没有组头行」上不同。 */
    private fun buildMultiChoice(
        context: Context,
        title: String?,
        groups: List<MultiSelectGroup>,
        limit: Int,
        initialChecked: Set<Int>,
        confirmText: String,
        cancelText: String?,
        confirmIsDanger: Boolean,
        hint: String?,
        onLimitReached: ((Int) -> Unit)?,
        onEmptyConfirm: (() -> Unit)?,
        onConfirm: (List<MultiSelectItem>) -> Unit
    ): AlertDialog {
        val sheet = Sheet(context, title)

        // 扁平化：组内条目按组的顺序拼成一个数组，界面和状态机都按这个下标走
        val flat = ArrayList<MultiSelectItem>()
        val ranges = ArrayList<IntArray>(groups.size)
        groups.forEach { group ->
            val start = flat.size
            flat.addAll(group.items)
            ranges.add(IntArray(group.items.size) { start + it })
        }
        if (flat.isEmpty()) {
            // 空列表不该走到这里（调用方都先判过），真走到了也别给一个点不动的空窗
            sheet.addMessage(context.getString(R.string.dialog_multi_empty_list))
            sheet.prepareLayout()
            return sheet.dialog
        }

        val model = MultiSelectModel(BooleanArray(flat.size) { flat[it].selectable }, limit)
        initialChecked.forEach { model.setChecked(it, true) }

        val countRow = sheet.addItem("", onClick = {})
        val allRow = sheet.addItem("", onClick = {})
        val groupUi = ArrayList<GroupUi>(groups.size)
        val itemRows = arrayOfNulls<Row>(flat.size)

        /** 上限提示：调用方给了回调就交给它（它能带业务措辞），没给就把提示行换成上限说明，别静默失败。 */
        fun warnLimit() {
            val cap = model.cap
            if (onLimitReached != null) onLimitReached.invoke(cap)
            else sheet.setHint(context.getString(R.string.dialog_multi_limit_reached, cap))
        }

        /** 重绘某一条：与单选同一套——选中「主色 + 加粗 + 右侧 ✓」，未选中常态色（反馈 #265）。 */
        fun paintItem(index: Int) {
            val row = itemRows[index] ?: return
            val item = flat[index]
            if (!item.selectable) {
                row.text.setTextColor(sheet.secondaryColor())
                row.text.setTypeface(Typeface.DEFAULT, Typeface.NORMAL)
                row.state.setTextColor(sheet.secondaryColor())
                row.state.text = item.state ?: ""
                return
            }
            val on = model.isChecked(index)
            row.text.setTextColor(if (on) sheet.primaryColor() else sheet.onSurfaceColor())
            row.text.setTypeface(Typeface.DEFAULT, if (on) Typeface.BOLD else Typeface.NORMAL)
            row.state.setTextColor(if (on) sheet.primaryColor() else sheet.secondaryColor())
            row.state.text = if (on) GLYPH_CHECK else (item.state ?: "")
        }

        /** 重绘全部：条目状态 + 计数行 + 全选行 + 每组的组头与「全选本组」。 */
        fun refresh() {
            for (i in flat.indices) paintItem(i)
            countRow.text.text = context.getString(R.string.dialog_multi_selected, model.count())
            allRow.text.text = context.getString(
                if (model.allSelected()) R.string.dialog_multi_deselect_all else R.string.btn_select_all
            )
            groups.forEachIndexed { gi, group ->
                val ui = groupUi[gi]
                val header = ui.header
                val groupTitle = group.title
                if (header != null && groupTitle != null) {
                    header.text.text = context.getString(
                        R.string.dialog_multi_group_title,
                        groupTitle,
                        model.countIn(ui.indices),
                        ui.selectableTotal
                    )
                    header.state.text = context.getString(
                        if (ui.collapsed) R.string.dialog_multi_expand else R.string.dialog_multi_collapse
                    )
                }
                ui.groupAllRow?.text?.text = context.getString(
                    if (model.groupAllSelected(ui.indices)) R.string.dialog_multi_group_clear
                    else R.string.dialog_multi_group_select
                )
            }
        }

        countRow.text.setTextColor(sheet.secondaryColor())
        sheet.makeReadOnly(countRow)

        allRow.root.setOnClickListener {
            if (model.toggleAll()) warnLimit()
            refresh()
        }

        // 拖动连选（26.12.11）：长按某一条起手，按住滑过的条目按开关语义翻一遍。翻的动作用与点击
        // 同一套 model.toggle，勾选数、上限提示、组头文案仍然只有一处真相。
        fun applyDragToggle(index: Int) {
            if (index !in flat.indices || !flat[index].selectable) return
            when (model.toggle(index)) {
                ToggleResult.CHECKED, ToggleResult.UNCHECKED -> refresh()
                // 到上限了：这一条没勾上，提示一下继续走
                ToggleResult.BLOCKED -> warnLimit()
                ToggleResult.NOT_SELECTABLE -> Unit
            }
        }

        /** 长按落点：只加不减。返回 false = 这一条不参与连选，行会退回普通点击。 */
        fun applyDragAnchor(index: Int): Boolean {
            if (index !in flat.indices || !flat[index].selectable) return false
            if (!model.isChecked(index)) applyDragToggle(index)
            return true
        }

        val dragSelect = DialogDragSelect(
            scroll = sheet.scrollArea,
            onAnchor = { index -> applyDragAnchor(index) },
            onToggle = { index -> applyDragToggle(index) }
        )

        groups.forEachIndexed { gi, group ->
            val indices = ranges[gi]
            val ui = GroupUi(
                indices = indices,
                selectableTotal = indices.count { model.isSelectable(it) },
                collapsed = !group.expanded
            )
            groupUi.add(ui)

            val groupTitle = group.title
            if (groupTitle != null) {
                val header = sheet.addItem(groupTitle, onClick = {})
                header.text.setTextColor(sheet.secondaryColor())
                ui.header = header
                header.root.setOnClickListener {
                    ui.collapsed = !ui.collapsed
                    ui.hideOnCollapse.forEach { view ->
                        view.visibility = if (ui.collapsed) View.GONE else View.VISIBLE
                    }
                    refresh()
                    // 折叠后可见行变少：GONE 的行不计入 measure，高度预算必须重算一次
                    sheet.prepareLayout()
                }

                val groupAll = sheet.addItem("", onClick = {})
                groupAll.text.setTextColor(sheet.secondaryColor())
                ui.groupAllRow = groupAll
                groupAll.root.setOnClickListener {
                    if (model.groupAllSelected(indices)) {
                        model.clearGroup(indices)
                    } else if (model.selectGroup(indices)) {
                        warnLimit()
                    }
                    refresh()
                }
                ui.hideOnCollapse.add(groupAll.root)
                if (ui.collapsed) groupAll.root.visibility = View.GONE
            }

            for (i in indices) {
                val item = flat[i]
                val row = sheet.addItem(item.text, onClick = {})
                itemRows[i] = row
                if (item.selectable) {
                    row.root.setOnClickListener {
                        when (model.toggle(i)) {
                            ToggleResult.CHECKED, ToggleResult.UNCHECKED -> refresh()
                            ToggleResult.BLOCKED -> warnLimit()
                            ToggleResult.NOT_SELECTABLE -> Unit
                        }
                    }
                    // 同一条目再挂上「长按起手、按住滑动连选」；不可选的行不挂，长按在那里没有意义
                    dragSelect.bind(row.root, i)
                } else {
                    sheet.makeReadOnly(row)
                }
                ui.hideOnCollapse.add(row.root)
                if (ui.collapsed) row.root.visibility = View.GONE
            }
        }

        if (cancelText != null) {
            sheet.addButton(cancelText, sheet.secondaryColor()) {
                sheet.dialog.dismiss()
            }
        }
        sheet.addButton(confirmText, if (confirmIsDanger) sheet.errorColor() else sheet.primaryColor()) {
            val picked = model.selectedIndices()
            if (picked.isEmpty()) {
                // 一条没勾就不关窗：关掉再重选更烦
                onEmptyConfirm?.invoke()
            } else {
                sheet.dialog.dismiss()
                onConfirm(picked.map { flat[it] })
            }
        }

        refresh()
        sheet.setHint(hint ?: context.getString(R.string.dialog_multi_drag_hint))
        sheet.prepareLayout()
        return sheet.dialog
    }

    /**
     * 确认型：一句话 + 危险操作。
     *
     * 对应原来的 8 处 `setMessage` + `setPositiveButton`。原实现里「取消」与「删除」同为
     * `colorAccent` 粉，误触代价看起来一样；这里取消走次级灰、确认走 `colorError`。
     *
     * **保留按钮行**：终端列表方案在菜单/单选上去掉了按钮行，但确认框没有按钮就没有明确的
     * 「确认/放弃」语义，必须留。两个按钮都撑到 44dp 触控下限。
     *
     * @param confirmIsDanger true 时确认按钮用危险色；纯提示型传 false
     * @param hint 底部提示行（如「点空白处取消」）；null 不显示
     */
    fun confirm(
        context: Context,
        title: String? = null,
        message: CharSequence,
        confirmText: String = UiText.of("确定"),
        cancelText: String = UiText.of("取消"),
        confirmIsDanger: Boolean = true,
        hint: String? = null,
        onConfirm: () -> Unit
    ): AlertDialog = updatingConfirmation(
        context, title, message, confirmText, cancelText, confirmIsDanger, hint, onConfirm
    ).dialog

    /** 与确认框共用按钮与退出语义；正文可在异步拿到估算值后更新。 */
    internal fun updatingConfirmation(
        context: Context,
        title: String?,
        message: CharSequence,
        confirmText: String,
        cancelText: String = UiText.of("取消"),
        confirmIsDanger: Boolean = false,
        hint: String? = null,
        onConfirm: () -> Unit
    ): Progress {
        val sheet = Sheet(context, title, destructiveConfirmation = confirmIsDanger)
        sheet.addMessage(message)

        if (cancelText.isNotEmpty()) {
            sheet.addButton(cancelText, sheet.secondaryColor()) { sheet.dialog.dismiss() }
        }
        sheet.addButton(
            confirmText,
            if (confirmIsDanger) sheet.errorColor() else sheet.primaryColor()
        ) {
            sheet.dialog.dismiss()
            onConfirm()
        }

        if (!hint.isNullOrEmpty()) sheet.setHint(hint)
        sheet.prepareLayout()
        return Progress(sheet)
    }

    /**
     * 两选一，**两个按钮各带自己的回调**。
     *
     * 与 [confirm] 的唯一区别就在这里：[confirm] 的「取消」被写死成单纯 `dismiss()`，
     * 调用方没法在「用户选了取消」时做别的事。用 `setOnDismissListener` 也补不了——
     * `confirm` 内部是先 `dismiss()` 再 `onConfirm()`，dismiss 回调触发时还拿不到
     * 「用户其实点了确定」这个信息，两边都会走一遍。
     *
     * 场景：启动时的隐私说明确认。「不同意」不是「取消这个操作」，而是一次同样有效的
     * 回答（要继续启动流程、只是不上报），所以必须能挂回调。
     *
     * 按钮顺序与 [confirm] 一致：[secondaryText] 在左、[primaryText] 在右。
     * 调用方若想禁止返回键/点空白关掉，自己 `setCancelable(false)`。
     *
     * <p>按钮用**固定底栏**（滚动区外面）：这个方法的正文通常偏长，按钮跟着正文滚就会被顶到
     * 看不见的地方。配上 `setCancelable(false)` 就是死锁——用户既关不掉弹窗也点不到按钮。
     * 滚动区的高度由 [Sheet.prepareLayout] 按「屏幕装得下」算（26.10.20 之前是硬钉屏高 45%，
     * 小屏上标题 + 45% + 底栏 + 提示行必然超屏，正是「低分辨率设备弹窗显示不全」的成因之一）。
     */
    fun choice(
        context: Context,
        title: String? = null,
        message: CharSequence,
        primaryText: String,
        secondaryText: String,
        hint: String? = null,
        onPrimary: () -> Unit,
        onSecondary: () -> Unit
    ): AlertDialog {
        val sheet = Sheet(context, title)
        sheet.addMessage(message)
        sheet.addButton(secondaryText, sheet.secondaryColor()) {
            sheet.dialog.dismiss()
            onSecondary()
        }
        sheet.addButton(primaryText, sheet.primaryColor()) {
            sheet.dialog.dismiss()
            onPrimary()
        }
        // 内容超出滚动区时给一句提示：滚动条是隐藏的（scrollbars="none"），
        // 不提示的话用户只会看到一段被截断的文字。
        if (!hint.isNullOrEmpty()) sheet.setHint(hint)
        sheet.prepareLayout()
        return sheet.dialog
    }

    /**
     * 输入型：一个多行输入框 + 「取消 / 发送」按钮（26.10.16 新增）。
     *
     * 场景：反馈详情页的「追加说明」。收在这里而不是让调用方裸写
     * `AlertDialog.Builder(...).setView(EditText(...))` —— 那样又要各自处理主题色、键盘弹出、
     * 按钮位置这三件重复的事，正是本文件存在的意义（见类注释）。
     *
     * **按钮永远在滚动区外面**（26.11.13 起所有弹窗都这样）：输入框会随内容长高，
     * 按钮跟在正文后面会被顶出可视区，而这时用户正打着字。
     *
     * @param maxLength 0 表示不限
     * @param digitsOnly 只允许输入数字（内测码等纯数字输入用）；会同时换数字键盘并过滤粘贴内容
     * @param allowEmpty 为 true 时空内容也回调并关窗（缓存搜索「留空确认 = 清除」用，26.12.10）；默认 false
     * @param validate 校验钩子（界面一致性审查 D10）：返回 null = 通过，照常关窗并回调；返回一句错误文案 =
     *   **不关窗、不动输入框**，只把它显示在输入框下面那行只读错误提示里。默认 null = 不校验，
     *   现有调用点（尾随 lambda / `onConfirm =`）不受影响
     * @param onConfirm 回调拿到的是**已 trim 过**的内容；内容为空时既不回调也不关窗（[allowEmpty] 为 true 时照常回调）
     */
    fun input(
        context: Context,
        title: String? = null,
        hint: String? = null,
        initialText: String = "",
        maxLength: Int = 0,
        digitsOnly: Boolean = false,
        confirmText: String = UiText.of("发送"),
        cancelText: String = UiText.of("取消"),
        // 放在末尾：前面的参数已有按位置传的调用方，不能插队
        allowEmpty: Boolean = false,
        // 同理：校验钩子也排在 onConfirm 之前（onConfirm 永远是最后一个参数，尾随 lambda 才不会错位）
        validate: ((String) -> String?)? = null,
        onConfirm: (String) -> Unit
    ): AlertDialog {
        val sheet = Sheet(context, title)
        val edit = sheet.addInput(hint, initialText, maxLength)
        // 校验失败时显示错误的那一行；没给校验钩子就不建（不加行 = 不占高度预算）
        val errorRow: Row? = if (validate == null) null else sheet.addErrorRow()

        if (digitsOnly) {
            // 数字键盘只能挡住软键盘，粘贴/外接键盘照样能进非数字字符，所以要再加一层 InputFilter。
            edit.inputType = InputType.TYPE_CLASS_NUMBER
            val filters = ArrayList<InputFilter>(2)
            if (maxLength > 0) filters.add(InputFilter.LengthFilter(maxLength))
            filters.add(InputFilter { source, start, end, _, _, _ ->
                val kept = StringBuilder(end - start)
                for (i in start until end) {
                    val c = source[i]
                    if (c in '0'..'9') kept.append(c)
                }
                // 返回 null 表示原文照收；有字符被过滤掉才返回新串
                if (kept.length == end - start) null else kept.toString()
            })
            edit.filters = filters.toTypedArray()
        }

        if (cancelText.isNotEmpty()) {
            sheet.addButton(cancelText, sheet.secondaryColor()) { sheet.dialog.dismiss() }
        }
        sheet.addButton(confirmText, sheet.primaryColor()) {
            val text = edit.text?.toString()?.trim().orEmpty()
            // 空内容默认不关窗也不回调：用户多半是手滑点了发送，把输入框一起关掉就得重打一遍
            // （allowEmpty 的调用方自己把「空」当有效输入，例如缓存搜索的「留空 = 清除」）
            if (text.isEmpty() && !allowEmpty) return@addButton
            val error = validate?.invoke(text)
            if (error != null) {
                // 校验失败：不关窗、不清输入框，只把错误写进那一行并重排一次
                // （错误行从 GONE 变可见，滚动区自然高度变了，面板高度要跟着重算）
                errorRow?.let { sheet.showError(it, error) }
                return@addButton
            }
            sheet.dialog.dismiss()
            onConfirm(text)
        }

        sheet.prepareLayout()
        // 输入型也走同一套预算：滚动区该钉就钉（26.11.16 之前这里改成 wrap_content，
        // 面板比可见区高时被切掉的正是按钮区）。输入框再多行也只在框内滚动（maxLines = 6）。
        sheet.prepareForTyping(edit)
        return sheet.dialog
    }

    /** 旧系统的莫奈调色板，拖动与输入只改预览，点应用后才回传种子色。 */
    fun monetPalette(context: Context, initialColor: Int, onApply: (Int) -> Unit): AlertDialog {
        val sheet = Sheet(context, context.getString(R.string.setting_monet_palette))
        val editor = MonetColorEditor(sheet, initialColor)
        sheet.addButton(context.getString(R.string.btn_cancel), sheet.secondaryColor()) { sheet.dialog.dismiss() }
        sheet.addButton(context.getString(R.string.btn_monet_apply), sheet.primaryColor()) {
            val color = editor.validatedColor() ?: return@addButton
            sheet.dialog.dismiss()
            onApply(color)
        }
        sheet.dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        sheet.prepareLayout()
        return sheet.dialog
    }

    /** 纯提示型（只有一个按钮），如「该季暂无剧集」。 */
    fun alert(
        context: Context,
        title: String? = null,
        message: CharSequence,
        buttonText: String = UiText.of("知道了")
    ): AlertDialog = confirm(
        context = context,
        title = title,
        message = message,
        confirmText = buttonText,
        cancelText = "",
        confirmIsDanger = false,
        onConfirm = {}
    )

    /**
     * 进度型（26.11.28 新增，反馈 #272 字体下载）。
     *
     * 只有一个不可点的正文行，**没有按钮行**——纯进度提示加一个「取消」按钮会白占一行高度，
     * 手表上这一行很贵；而本仓库的取消语义早已统一成「点空白 / 返回键」（[Sheet] 初始化时
     * 就开了 setCanceledOnTouchOutside + FLAG_WATCH_OUTSIDE_TOUCH）。需要感知取消的调用方
     * 传 [onCancel]，两条取消路径都会走到它。
     *
     * 返回 [Progress]：调用方用 [Progress.update] 改百分比。
     */
    fun progress(
        context: Context,
        title: String? = null,
        message: CharSequence,
        onCancel: (() -> Unit)? = null
    ): Progress {
        val sheet = Sheet(context, title)
        sheet.addMessage(message)
        if (onCancel != null) sheet.dialog.setOnCancelListener { onCancel() }
        sheet.prepareLayout()
        return Progress(sheet)
    }

    /** 可更新正文的句柄，不暴露按钮；确认/取消动作仍由建窗时绑定的回调负责。 */
    class Progress internal constructor(private val sheet: Sheet) {

        val dialog: AlertDialog get() = sheet.dialog

        /** 改正文。下载线程算出的百分比由调用方切到主线程再调这里。 */
        fun update(text: CharSequence) {
            sheet.setMessageText(text)
        }

        fun show() {
            if (!sheet.dialog.isShowing) sheet.dialog.show()
        }

        fun dismiss() {
            if (sheet.dialog.isShowing) sheet.dialog.dismiss()
        }
    }

    /**
     * 弹窗本体：比 [AlertDialog] 只多一件「show 之前先判活」。
     *
     * 崩溃簇（26.11.01 / 26.11.02 / 26.11.07 / 26.11.16 等多个版本、sdk 25–27，共 2 条为例）：
     * `WindowManager$BadTokenException: Unable to add window -- token android.os.BinderProxy@… is not
     * valid; is your activity running?`，栈落在点击回调里。原因是本文件的约定——工厂方法只
     * 「构造 + 排版」，真正的 `show()` 由调用方自己发（全仓约 100 处，形如
     * `TerminalDialog.confirm(...).show()`），而这些调用常常发生在网络回来、定时触发的回调里，
     * 等它执行时宿主 Activity 已经 finish，窗口没有地方可挂。
     *
     * 守卫放在**唯一的构造点**（[Sheet.dialog]），所以所有调用点零改动都受保护；[Progress]
     * 内部那次 `show()` 也一并覆盖。
     *
     * 为什么不用 `AlertDialog.Builder(context).create()`：那样拿不到 show 的入口。appcompat 的
     * `AlertDialog(context, themeResId)` 是 protected，子类可调，内部与 Builder 走的是同一个三参
     * 构造、同样按 `alertDialogTheme` 解析主题；而 [Sheet] 的标题 / 正文 / 按钮全是自绘的，没有
     * 依赖 Builder 的任何内容 setter。
     */
    private class SafeAlertDialog(context: Context) : AlertDialog(context, 0) {

        private val hostContext = context
        private val crown = CrownWindow()
        var crownDraft: CrownPlan? = null
        var crownHandler: ((CrownTurn) -> Boolean)? = null

        override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
            val root = window?.decorView ?: return super.dispatchGenericMotionEvent(event)
            if (crown.dispatch(root, event, crownDraft) { turn ->
                    crownHandler?.invoke(turn) ?: turn.scroll(root)
                }) return true
            return super.dispatchGenericMotionEvent(event)
        }

        override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
            crown.touch(event)
            return super.dispatchTouchEvent(event)
        }

        override fun onWindowFocusChanged(hasFocus: Boolean) {
            super.onWindowFocusChanged(hasFocus)
            if (!hasFocus) crown.reset()
        }

        override fun show() {
            val activity = findHostActivity(hostContext)
            if (activity != null && (activity.isFinishing || activity.isDestroyed)) {
                Logu.w("dialog", "宿主页面已结束，弹窗放弃显示")
                return
            }
            try {
                super.show()
            } catch (e: WindowManager.BadTokenException) {
                // 判活到 show 之间还有一小段窗口（页面恰在这一瞬 finish），兜住即可：
                // 用户已经离开页面，弹窗没有出现的意义，但绝不能因此崩掉进程。
                Logu.w("dialog", "窗口 token 已失效，弹窗放弃显示：${e.message}")
            }
        }
    }

    /**
     * 一个弹窗的可变状态。
     *
     * 公开出来只为让 [singleChoice] 的调用方能在回调里改选中态 —— 其余场景不需要碰它。
     */
    class Sheet internal constructor(
        context: Context,
        title: String?,
        destructiveConfirmation: Boolean = false
    ) {

        val dialog: AlertDialog = SafeAlertDialog(context)
        private val strict = UiStyle.isStrict()
        val rows = ArrayList<Row>()

        private val inflater = LayoutInflater.from(context)
        private val content: LinearLayout =
            inflater.inflate(R.layout.layout_dialog_terminal, null) as LinearLayout
        private val container: LinearLayout = content.findViewById(R.id.terminal_dialog_list)
        private val scroll: ScrollView = content.findViewById(R.id.terminal_dialog_scroll)

        /** 滚动区：多选弹窗的拖动连选要在手指压到面板上下边缘时滚它（见 [buildMultiChoice]）。 */
        internal val scrollArea: ScrollView get() = scroll
        private val titleView: TextView = content.findViewById(R.id.terminal_dialog_title)
        private val divider: View = content.findViewById(R.id.terminal_dialog_divider)
        private val hintView: TextView = content.findViewById(R.id.terminal_dialog_hint)
        private val buttonBar: LinearLayout = content.findViewById(R.id.terminal_dialog_buttons)

        /** 待渲染的按钮（文字 / 颜色 / 点击）。渲染推迟到 [prepareLayout]，先知道「一共几个」再决定一行还是两行。 */
        private class ButtonSpec(val label: String, val color: Int, val onClick: () -> Unit)

        // #767 的设备字段来自反馈上报的 Build.DEVICE，并非商品型号；不泛化到其它华为手表。
        private val protectActionRow = DialogSizing.needsSeparatedActions(
            destructiveConfirmation, Build.BRAND, Build.DEVICE
        )
        private val buttons = ArrayList<ButtonSpec>()

        /** 已渲染出来的按钮文字视图，供 [logButtonGeometry] 打日志（并排模式下它们多包了一层）。 */
        private val buttonViews = ArrayList<TextView>()

        /** [buttons] 自上次渲染后有没有变化。输入型弹窗会随键盘高度反复重排，没变化就不重建。 */
        private var buttonsDirty = false

        /** addMessage 加的那一行；进度弹窗靠它反复改文字（见 [setMessageText]）。 */
        private var messageRow: Row? = null

        /** 表冠采样和试滚的滚动区只有只读文字，按钮仍在滚动区外保留完整触控高度。 */
        private var readoutMinHeight: Int? = null

        /** 输入型弹窗的输入框；非空 = 「打字模式」，只用于 show 后补焦点（见 [prepareForTyping]）。 */
        private var typingEdit: EditText? = null

        /**
         * 软键盘占掉的屏幕底部高度（px），0 = 键盘没弹。
         *
         * 键盘盖住的正是面板下半截（按钮区在布局的最后），所以它必须进 [prepareLayout] 的预算，
         * 见 [DialogSizing.budgetAboveIme]。
         */
        private var imeBottomPx = 0

        init {
            // 面板（圆角 + 1dp 描边）只由 content 根视图画**一次**：
            // - 窗口自带的那层底衬必须清成透明，否则 AppCompat 会垫一层方角底衬，把圆角整个盖住
            //   （这正是用户说的「像安卓原生的一样」的直接原因）；
            // - 不再走主题 overlay 的 android:background：那个属性会被框架贴到 window 里的
            //   **每一个**内部视图上。ColorOS Watch（OPPO 手表）的弹窗 DecorView 末尾还有一个
            //   SwipeGlowOverlay，它也被贴上同一份面板 → 整块面板盖在内容**上面**，用户看到的
            //   就是「只有一个方块、一个字都没有」（26.10.25 OPPO Watch X2 Mini 反馈，
            //   诊断包视图树见 docs/review/fix-progress.md）。
            dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            // 先在弹窗主题中解析容器色，再交给背景。API 19 的 shape 不会解析主题属性。
            content.background = AppCompatResources.getDrawable(dialog.context, R.drawable.dialog_background)
                ?.mutate()?.also { panel ->
                    if (panel is GradientDrawable) {
                        if (strict) {
                            panel.setColor(attrColor(com.google.android.material.R.attr.colorSurfaceContainerLow))
                            panel.setStroke(0, Color.TRANSPARENT)
                            panel.cornerRadius = dimen(R.dimen.strict_corner_large).toFloat()
                            titleView.applyWearSize(R.dimen.strict_title_medium)
                            titleView.gravity = Gravity.CENTER
                            hintView.applyWearSize(R.dimen.strict_body_small)
                        } else {
                            panel.setColor(attrColor(com.google.android.material.R.attr.colorSurfaceContainerHigh))
                            panel.setStroke(dividerWidthPx(), attrColor(com.google.android.material.R.attr.colorOutlineVariant))
                        }
                    }
                }
            dialog.setView(content, 0, 0, 0, 0)
            dialog.setCanceledOnTouchOutside(true)
            // 只调 setCanceledOnTouchOutside 不够：窗口除了 DIM_BEHIND 没有 WATCH_OUTSIDE_TOUCH，
            // 系统根本不会把「点窗口外」的 ACTION_OUTSIDE 送进来，等于点空白处永远没反应。
            // 这句有意义的前提是**窗口真的比屏幕窄**——宽度由 prepareLayout() 负责收窄。
            // （26.10.20 加了这句，可当时窗口仍是整屏宽，提示行「点空白处取消」成了空话。）
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
            // 按钮区默认 GONE（XML 里就是 gone），**由 addButton 打开**：
            // 菜单/单选型没有按钮，留一个隐形底栏会白占预算（它那条分割线也算高度）。

            if (title.isNullOrEmpty()) {
                titleView.visibility = View.GONE
                divider.visibility = View.GONE
            } else {
                titleView.text = title
                titleView.visibility = View.VISIBLE
                divider.visibility = if (strict) View.GONE else View.VISIBLE
                applyTitleMarquee(titleView)
            }
            // 先按「空列表」算一次：宽度立刻落地；工厂方法加完条目后会再算一次高度。
            prepareLayout()

            // **真正生效的是 show() 之后这一次**：appcompat 的 AlertDialog 在 onCreate 里
            // installContent() 会把自定义视图重新 addView 进 customPanel（MATCH_PARENT×MATCH_PARENT），
            // 把 init 里落的宽度覆盖回整屏宽 —— 380×380 实测 show() 之前 `dumpsys window` 一直是
            // `mAttrs=(wrapxwrap)`、content 仍是 380 宽，`setLayout()` 写了等于没写。
            // onShowListener 在窗口 attach 完、第一帧 layout 之前回调，这里再落一次同一个尺寸，
            // 第一帧就是对的（不会先画一帧整屏宽再跳回来）。
            dialog.setOnShowListener {
                // 严格 M3 弹窗关闭时去掉系统/AppCompat 默认退场动画，避免动作已生效但窗口仍短暂停留。
                if (strict) {
                    dialog.window?.setWindowAnimations(R.style.Animation_ReBili_Dialog_Strict)
                }
                // 非线性回弹动画（默认关闭）：面板从略小尺寸带过冲弹到原尺寸
                ReboundMotion.animateDialogEntrance(content)
                prepareLayout()
                watchImeInsets()
                // 打开时把正文滚回顶部（26.12.05 反馈 #421）：滚动区高度是算出来的，比内容矮时
                // 首行会被截掉半截——截图里「第一行只剩字形下半截」就是这么来的。放在
                // requestFocus 之前：输入型随后会把光标带回来，不会被这一句冲掉。
                scroll.scrollTo(0, 0)
                // 输入型：弹窗显示前 View 还没 attach，init 里那次 requestFocus 不一定生效，
                // 表现为「弹窗出来了但键盘不弹、光标也不在框里」。
                typingEdit?.let { edit ->
                    edit.requestFocus()
                    edit.setSelection(edit.text?.length ?: 0)
                }
                // 等第一帧的窗口层次齐了再清：ROM 有时在 show 之后才往 DecorView 里挂
                // SwipeGlowOverlay 这类层（见 stripForeignBackgrounds 的说明）。
                dialog.window?.decorView?.post {
                    stripForeignBackgrounds()
                    // 同一帧里把按钮几何记一条：万一还有设备「点不着」，日志就能直接对上
                    // 窗口宽 / 内容宽 / 命中矩形，不用再让用户描述。（见 logButtonGeometry）
                    logButtonGeometry()
                }
            }
        }

        /**
         * 弹窗标题跑马灯（26.11.21，用户要求，默认开启，开关是 [SettingsKeys.DIALOG_TITLE_MARQUEE]）。
         *
         * <p>手表屏窄，稿件名那种长标题（截图里「特朗普访华座驾 空军一号都有哪些秘密？【空军一号详解】」）
         * 会换行成两三行，把下面的列表项与按钮挤下去；开启后标题**最多一行**，放不下的部分横向滚动，
         * 既省高度又不丢字。关掉时什么都不改，仍是原来的自动换行。
         *
         * <p>跑马要同时满足三个条件，少一个都不会动：
         * 1) `maxLines = 1`（多行时 MARQUEE 根本不启动）；
         * 2) `ellipsize = MARQUEE` + `setHorizontallyScrolling(true)`（不横向滚动就没有可滚的宽度）；
         * 3) 控件处于 selected（TextView 只在 selected/focused 时才走跑马的状态机）。
         * 用 selected 而不是 requestFocus()：输入型弹窗的 EditText 还要抢焦点，标题不该抢。
         *
         * <p>高度预算也受益：[measureParts] 里量到的就是一行的高度，长标题不再吃掉列表的空间。
         */
        private fun applyTitleMarquee(view: TextView) {
            val allow = PowerSavePolicy.allowMarquee(
                SharedPreferencesUtil.getBoolean(SettingsKeys.DIALOG_TITLE_MARQUEE, true),
                PowerSaveManager.isEnabled()
            )
            if (!allow) return
            view.maxLines = 1
            view.ellipsize = TextUtils.TruncateAt.MARQUEE
            view.marqueeRepeatLimit = -1
            // 等价于布局里的 android:scrollHorizontally="true"：让这一行按内容宽度排版而不是
            // 被控件宽度裁断，否则「滚动」根本没有可滚的余量。
            view.setHorizontallyScrolling(true)
            // 只靠 selected 启动跑马，不设 focusable：标题一旦可获焦，输入型弹窗的 EditText
            // 初始焦点就可能被它抢走（跑马只需要 selected，见上面第 3 条）。
            view.isSelected = true
        }

        /**
         * 面板只允许由 [content]（`layout_dialog_terminal` 根视图）画**一次**。
         *
         * <p>把弹窗窗口里**不属于我们内容树**的视图背景一律清成 null。原因是 ColorOS Watch
         * （OPPO 手表）会往弹窗 DecorView 末尾挂一个 `SwipeGlowOverlay`，而框架把主题的
         * `android:background` 贴到了窗口里每一个内部视图上 —— 那个 overlay 于是也画一份不透明
         * 面板，且排在内容之后（= 画在最上层），用户看到的就是「只有一个方块、一个字都没有」。
         *
         * <p>清掉之后：内容树自己的背景（[content] 的面板 + 各按钮的 Ripple 等）不受影响，
         * 后面那些装饰层变成纯透明，不再遮挡。
         */
        private fun stripForeignBackgrounds() {
            val decor = dialog.window?.decorView as? ViewGroup ?: return
            fun walk(v: View) {
                if (v === content) return
                if (v is ViewGroup) {
                    for (i in 0 until v.childCount) walk(v.getChildAt(i))
                }
                v.background = null
            }
            for (i in 0 until decor.childCount) walk(decor.getChildAt(i))
        }

        /**
         * 盯住软键盘高度，变了就按新预算重排一次。
         *
         * <p>appcompat 的 `AlertDialog` 窗口是**浮动**的，`SOFT_INPUT_ADJUST_RESIZE` 不会把它
         * 缩小（26.11.16 在 466×466 上实测：键盘弹出后 decor 仍是 419×362、顶端仍在 `y = 0`），
         * 所以只能自己读 ime insets 交给 [DialogSizing.budgetAboveIme]。
         *
         * <p>挂在 decorView 上而不是 [content]：insets 一路下发时，中间层的
         * `fitSystemWindows` 可能已经把 ime 那一项吃掉，只有在 decor 上读到的是完整值。
         * 回调里原样返回 insets（不消费），窗口内部的其它处理不受影响。
         *
         * <p>API 30 起 `Type.ime()` 才给得出精确高度；更老的版本这里恒为 0 —— 行为与改动前
         * 一致（那些设备上 ADJUST_RESIZE 仍有少数 ROM 生效，只是没法在这里算）。
         */
        private fun watchImeInsets() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            val decor = dialog.window?.decorView ?: return
            ViewCompat.setOnApplyWindowInsetsListener(decor) { view, insets ->
                val bottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
                if (bottom != imeBottomPx) {
                    imeBottomPx = bottom
                    // 正在下发 insets，别在这一轮里改布局（键盘弹出/收起是带动画的，会连来几次）
                    view.post { prepareLayout() }
                }
                insets
            }
            // 监听装上时窗口可能已经分发过一轮 insets，主动再要一次
            ViewCompat.requestApplyInsets(decor)
        }

        /**
         * 量一次、把尺寸落下去：窗口宽度 + 滚动区高度 + 该舍哪几行。
         *
         * **调用时机**：`TerminalDialog` 的每个工厂方法在 `return` 前都会调一次（条目、按钮、
         * 提示行都加完之后）。`init` 里也先调一次，只为让宽度立刻生效。
         *
         * **为什么不等 `show()` 之后再调**：那时窗口早已被系统裁到屏幕内，量出来的固定行高度是
         * 被挤过的（380×380 上提示行只剩 6px 那种），按它算预算必然少算；而且第一帧会先画出被切
         * 的界面，低端手表上那一帧能停几百毫秒。View 在 attach 之前就能 `measure()`，不必等 show。
         */
        internal fun prepareLayout() {
            // 先按当前形态把按钮建出来：按钮区高度是下面 measureParts() 的一项，
            // 建晚了就会拿旧形态（两行 vs 一行）的高度去算预算。
            renderButtons()
            val screen = physicalScreenSizePx(dialog.context)
            // 「界面边距」三格（横向 / 上 / 下，反馈 #480 起）：弹窗与它后面那层页面共用同一套安全区
            val padding = PaddingSettings.readPercents()
            val frame = DialogSizing.available(screen[0], screen[1], padding.h, padding.top, padding.bottom)
            // 通用圆屏适配打开时再收一次：0.9 × 0.94 的框在圆形表盘上四角落在圆外，
            // 条目越多、弹窗越高，被表盘切掉的越多（见 DialogSizing.roundBox）。
            val box = if (RoundScreenCompat.isRoundModeEnabled(dialog.context))
                DialogSizing.roundBox(frame, minOf(screen[0], screen[1]))
            else
                DialogSizing.Box(DialogSizing.width(frame), DialogSizing.heightBudget(frame))
            // 26.11.13 起按钮是**整行宽的纵向堆叠行**（26.11.17 又加了「两个按钮并排一行」的
            // 形态，见 renderButtons()），无论哪种宽度都天然等于窗口宽，不会再「放不下」
            // ——先前那套 `fitButtonBar`（事后缩字号 / 把并排按钮改成均分宽度）整段删掉了。
            // 它本身就是 #125 里「按钮的最终几何与窗口测量来自两次不同时机」的嫌疑源：
            // 现在固定行高度、滚动区自然高度、按钮行高度三者都来自同一份尺寸，没有事后改动。
            val measuredParts = measureParts(box.width)
            // 极端字号/边距下，固定两行可能挤掉正文甚至第二个键；仅此兼容布局允许
            // 两行与正文一起纵向滚动。仍然没有共享同一高度的「取消／移除」命中区。
            val parts = if (protectActionRow && buttons.size == 2) {
                val insideScroll = DialogSizing.scrollSeparatedActions(measuredParts, box.heightBudget)
                val parent = if (insideScroll) container else content
                if (buttonBar.parent !== parent) {
                    (buttonBar.parent as ViewGroup).removeView(buttonBar)
                    if (insideScroll) container.addView(buttonBar)
                    else content.addView(buttonBar, content.indexOfChild(hintView))
                }
                if (insideScroll) measuredParts.copy(buttonBar = 0) else measuredParts
            } else measuredParts
            val natural = naturalScrollHeight(box.width)
            // 高度只给预算（可用高度 × 94%），上下各留一点能「点外面取消」的空白；
            // 键盘弹起时再收到键盘上沿以上（ADJUST_RESIZE 对本窗口不生效，见 budgetAboveIme）。
            val budget = DialogSizing.Frame(
                box.width,
                DialogSizing.budgetAboveIme(
                    budget = box.heightBudget,
                    screenHeightPx = screen[1],
                    imeBottomPx = imeBottomPx,
                    minUsableHeightPx = parts.padding + parts.buttonBar + parts.minScroll
                )
            )
            applyPlan(
                box.width,
                DialogSizing.plan(budget, natural, parts, box.width),
                parts,
                natural
            )
        }

        private fun applyPlan(
            winW: Int,
            plan: DialogSizing.Plan,
            parts: DialogSizing.Parts,
            natural: Int
        ) {
            // 顺序是有意的（反馈 #125）：先把所有会改尺寸的事全做完——窗口宽度、该舍哪几行、
            // 滚动区高度、按钮行的字号与权重——最后才 `requestLayout()` + `window.setLayout()`
            // 一次落定，让视觉与命中区来自同一个测量结果。
            // 宽度**必须**落在 content 自己的 layoutParams 上：窗口是 WRAP_CONTENT，会跟着收窄。
            // 光调 `window.setLayout()` 不够 —— appcompat 会把它重置回 wrap×wrap（见 init 里的说明）。
            // 面板高度**也由这里算定**（26.12.05 反馈 #421）：320×360 手表上出现过「面板正好收在
            // 标题 + 正文高度、按钮区整块不见」。按钮区是纵向布局的最后一段，只要内容的最终高度比
            // 各段之和小，被切掉的就必然是它；而窗口高度是系统按内容量的，中途任何一次测量误差
            // （或 ROM 把内容钉成 MATCH_PARENT）都会被放大成「按钮没了」。写成确定值之后，
            // 按钮区有多少高度是算进去的，切不掉。
            val contentHeight = DialogSizing.contentHeight(parts, plan, natural)
            val current = content.layoutParams
            if (current is FrameLayout.LayoutParams) {
                current.width = winW
                current.height = contentHeight
            } else {
                content.layoutParams = FrameLayout.LayoutParams(winW, contentHeight)
            }

            if (plan.hideHint) hintView.visibility = View.GONE
            if (plan.hideTitle) {
                titleView.visibility = View.GONE
                divider.visibility = View.GONE
            }
            // 26.11.16：**打字模式不再开后门**。这里原本是「typingEdit 非空就改成 wrap_content」，
            // 等于把 DialogSizing 的滚动兜底整段放弃 —— 内容一旦比可见区高（界面大小放大、键盘
            // 盖住下半屏），多出来的正好是**底部**：按钮区是纵向布局的最后一段，被切掉的就是
            // 后添加的确认键，用户看到的正是「只有取消、没有确定」。钉住 plan 算出的高度后，
            // 输入框的量由自身 maxLines = 6 兜底（内容再多也在框内滚动），面板永远收在预算内。
            // 滚动区高度也钉成确定值（26.12.05 反馈 #421）：面板高度既然是算定的，滚动区就按
            // 「面板 - 固定行」给它一个视口高度。这样即便某一方量出来的内容比 natural 更高，
            // 多出来的部分也只是在滚动区里滚动，不会把后面的按钮区挤出面板。
            val target = plan.scrollHeight ?: natural.coerceAtLeast(0)
            scroll.layoutParams = scroll.layoutParams.apply { height = target }

            // 面板高度已在上面的 layoutParams 里定稿（见 contentHeight 的说明）。
            // 尺寸全部定稿，统一重排一次并把窗口尺寸落下去。show() 之后 `setLayout()` 是有效的，
            // 窗口不会再被撑成整屏宽。
            content.requestLayout()
            dialog.window?.setLayout(winW, contentHeight)
        }

        /**
         * 把按钮的**布局几何与命中矩形**打一条日志（反馈 #161 的取证口）。
         *
         * <p>26.11.13 起按钮是整行宽的纵向堆叠行，横向命中偏移不再会选错动作——#54 实测的
         * 「点按钮判定到旁边的位置」这类 ROM/输入层偏移对整行按钮无害。但万一还有设备「点不着」，
         * 光靠静态读代码已经查不动了（`TouchDelegate` / `translationX` / drawable inset 全部排除过），
         * 必须拿到实测数字：窗口宽 vs 内容宽、按钮的 `getHitRect`（= 真的会被点到的矩形）vs
         * 它在窗口里的绘制位置。
         *
         * <p>用 `Logu.w` 而不是 `Logu.d`：`w/e/wtf` 恒执行且进内存环形缓冲，用户提交反馈时
         * 会自动随附（`util/Logu.java` 的 `ringSnapshot()`）；`d` 在 release 包里根本不执行。
         * 只在 `onShow` 第一帧后跑一次，正常路径开销可以忽略。
         */
        private fun logButtonGeometry() {
            val sb = StringBuilder()
            // 屏幕坐标系：窗口宽应该略小于它（DialogSizing 给 90%）。两者差一个数量级就说明
            // 窗口被撑成整屏或没落到 setLayout 的宽度上。
            val metrics = dialog.context.resources.displayMetrics
            sb.append("screen=").append(metrics.widthPixels).append('x').append(metrics.heightPixels)
            dialog.window?.decorView?.let { decor ->
                sb.append(" decor=").append(decor.width).append('x').append(decor.height)
            }
            sb.append(" content=").append(content.width).append('x').append(content.height)
            // 键盘高度与滚动区实际高度：查「按钮被挡」时必须能区分「面板没缩」和「预算算错」
            sb.append(" ime=").append(imeBottomPx).append(" scroll=")
                .append(scroll.height).append('/').append(scroll.layoutParams?.height)
            // 滚动位置与按钮区自身的高度/可见性：查「按钮不见了」时要能一眼分出
            // 「按钮区没占位」和「按钮被排到面板外面」两种情况（反馈 #421）。
            sb.append(" scrollY=").append(scroll.scrollY)
            sb.append(" bar=").append(buttonBar.height).append('/').append(buttonBar.visibility)
            val rect = Rect()
            val loc = IntArray(2)
            // 遍历 [buttonViews] 而不是 buttonBar 的子 View：并排模式下按钮多包了一层横向
            // LinearLayout，直接 cast 子 View 会一个都取不到，日志会静默变成「一条按钮都没有」。
            for (label in buttonViews) {
                // getHitRect = 父容器按下时真正用来判定的矩形（含 margins/translation 结果）；
                // getLocationInWindow = 它画在哪。
                label.getHitRect(rect)
                label.getLocationInWindow(loc)
                sb.append(" | \"").append(label.text).append("\" hit=").append(rect.toShortString())
                    .append(" at=").append(loc[0]).append(',').append(loc[1])
                    .append(' ').append(label.width).append('x').append(label.height)
            }
            Logu.w("dialog", sb.toString())
        }

        /** 滚动区内容按最终宽度量出来的自然高度（px）。 */
        private fun naturalScrollHeight(winW: Int): Int {
            val inner = (winW - content.paddingLeft - content.paddingRight -
                scroll.paddingLeft - scroll.paddingRight).coerceAtLeast(0)
            container.measure(
                View.MeasureSpec.makeMeasureSpec(inner, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            return container.measuredHeight + scroll.paddingTop + scroll.paddingBottom
        }

        /** 除滚动区以外的固定行各有多高（px）。GONE 的一律算 0。 */
        private fun measureParts(winW: Int): DialogSizing.Parts {
            val inner = (winW - content.paddingLeft - content.paddingRight).coerceAtLeast(0)
            val widthSpec = View.MeasureSpec.makeMeasureSpec(inner, View.MeasureSpec.EXACTLY)
            fun heightOf(view: View): Int {
                if (view.visibility == View.GONE) return 0
                view.measure(
                    widthSpec,
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                )
                return view.measuredHeight
            }
            // 按钮区高度是**硬预留**的（26.12.05 反馈 #421）：有按钮却量出 0 时按一行触控下限算。
            // 量出 0 只会发生在「按钮区被当成 GONE / 子 View 还没建好」这类时序问题上，
            // 一旦按 0 进预算和面板高度，按钮就会被排到面板外，用户看到的就是「没有同意按键」。
            val barMeasured = heightOf(buttonBar)
            val barHeight = if (buttons.isEmpty()) 0
            else barMeasured.coerceAtLeast(dimen(R.dimen.dialog_item_min_height))
            return DialogSizing.Parts(
                padding = content.paddingTop + content.paddingBottom,
                title = heightOf(titleView),
                divider = heightOf(divider),
                buttonBar = barHeight,
                hint = heightOf(hintView),
                minScroll = readoutMinHeight ?: dimen(R.dimen.dialog_item_min_height)
            )
        }

        /** 加一个条目。返回行对象，方便调用方改文字/状态位。 */
        internal fun addItem(
            text: CharSequence,
            danger: Boolean = false,
            onClick: () -> Unit
        ): Row {
            val root = inflater.inflate(R.layout.item_dialog_terminal, container, false)
            val row = Row(
                root,
                root.findViewById(R.id.terminal_item_text),
                root.findViewById(R.id.terminal_item_state)
            )
            row.text.text = text
            if (strict) {
                row.text.applyWearSize(R.dimen.strict_body_medium)
                row.state.applyWearSize(R.dimen.strict_body_small)
                root.minimumHeight = dimen(R.dimen.strict_button_height)
                root.background = WearShapes.action(
                    attrColor(com.google.android.material.R.attr.colorSurfaceContainer),
                    attrColor(com.google.android.material.R.attr.colorSurfaceContainerHigh)
                )
                (root.layoutParams as LinearLayout.LayoutParams).bottomMargin = dimen(R.dimen.space_xs)
            }
            if (danger) {
                row.text.setTextColor(errorColor())
            }
            root.setOnClickListener { onClick() }
            // 非线性回弹动画：弹窗是独立窗口，Activity 的触摸旁听收不到，条目自己挂按压观察（返回 false）
            root.setOnTouchListener(ReboundMotion.directTouchListener)
            container.addView(root)
            rows.add(row)
            return row
        }

        /** 自定义控件与文字共用经过测量的滚动面板和固定操作栏。 */
        internal fun addContent(view: View) { container.addView(view) }

        /** 只读行：撤掉点击回调与按压反馈，别让用户以为能点（计数行、说明行用）。 */
        internal fun makeReadOnly(row: Row) {
            row.root.setOnClickListener(null)
            row.root.isClickable = false
            row.root.isFocusable = false
        }


        /** 加一段说明文字（确认型用）。不可点、次级灰。 */
        internal fun addMessage(message: CharSequence) {
            val row = addItem(message, onClick = {})
            messageRow = row
            if (strict) row.root.minimumHeight = 0
            row.text.maxLines = Int.MAX_VALUE
            row.text.setTextColor(secondaryColor())
            // 说明文字不是可选项：撤掉点击回调与按压反馈，避免看起来像能点
            row.root.setOnClickListener(null)
            row.root.isClickable = false
            row.root.isFocusable = false
            row.root.background = null
        }

        /**
         * 加一行**只读的错误提示**（[TerminalDialog.input] 的校验钩子用），初始 GONE，不占高度预算。
         *
         * 外观跟 [addMessage] 一样是说明文字（不可点、无按压反馈、可折行），只是换成危险色。
         */
        internal fun addErrorRow(): Row {
            val row = addItem("", danger = true, onClick = {})
            row.text.maxLines = Int.MAX_VALUE
            makeReadOnly(row)
            row.root.background = null
            row.root.visibility = View.GONE
            return row
        }

        /**
         * 显示 [addErrorRow] 那一行并重排一次：错误行从 GONE 变可见，滚动区自然高度变了，
         * 面板高度要跟着重算（见 [prepareLayout]）。
         */
        internal fun showError(row: Row, message: CharSequence) {
            row.text.text = message
            row.root.visibility = View.VISIBLE
            prepareLayout()
        }

        /**
         * 改 [addMessage] 那句话。没有正文行时什么都不做（进度弹窗一定先 addMessage 再改）。
         *
         * 只改文字、不重排：进度百分比位数变化最多差一两个字符，宽高预算早就在
         * [prepareLayout] 里按「整块屏幕装得下」算好了，不需要每 64KB 重算一次布局。
         */
        internal fun setMessageText(text: CharSequence) {
            messageRow?.text?.text = text
        }

        /**
         * 加一个多行输入框。给 [TerminalDialog.input] 用。
         *
         * 外观自己画而不是沿用主题的 `editTextStyle`：7 套主题各有一份
         * `ThemeOverlay.<X>.Dialog`，但都**没有**声明 `editTextBackground`，交给框架解析会落到
         * Material 的默认值上（深色主题里就是一条近白的下划线，与本文件的整体观感不搭）。
         * 这里只从 `?attr/colorOnSurface` 取色，与文件其它部分同一约定。
         */
        internal fun addInput(hint: String?, initial: String, maxLength: Int): EditText {
            val edit = EditText(dialog.context).apply {
                setText(initial)
                this.hint = hint
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                gravity = Gravity.TOP or Gravity.START
                if (strict) applyWearSize(R.dimen.strict_body_medium) else textSize = 13f
                // minLines 给足打字时的视野；maxLines 是**弹窗不被撑出屏幕**的保证
                // （滚动区高度由 DialogSizing 钉住，输入框自己框内滚动，见 applyPlan）
                minLines = 3
                maxLines = 6
                setTextColor(onSurfaceColor())
                setHintTextColor(secondaryColor())
                background = inputBackground()
                val pad = dimen(R.dimen.dialog_item_padding_h)
                setPadding(pad, pad, pad, pad)
            }
            if (maxLength > 0) edit.filters = arrayOf(InputFilter.LengthFilter(maxLength))
            container.addView(edit)
            return edit
        }

        /** 输入框使用比弹窗面板高一级的容器色，描边随主题切换。 */
        private fun inputBackground(): Drawable {
            return GradientDrawable().apply {
                setColor(attrColor(com.google.android.material.R.attr.colorSurfaceContainerHighest))
                setStroke(dividerWidthPx(), attrColor(com.google.android.material.R.attr.colorOutline))
                cornerRadius = 8f * dialog.context.resources.displayMetrics.density
            }
        }

        /**
         * 打字前的准备：弹起软键盘 + 聚焦到文末。
         *
         * <p>26.11.16 之前这里还负责「把滚动区改回 `wrap_content`」——理由是输入型弹窗内容只有一个
         * 输入框，钉高度会在下面留白。代价是**放弃了 DialogSizing 的兜底**：内容比可见区高时被切掉的
         * 是布局最后一段，也就是按钮区（用户反馈的「输入弹窗只有取消、没有确定」）。现在滚动区
         * 一律按 [DialogSizing.plan] 给的高度走，「不留白」由 plan 的第 1 档（放得下就 `null` →
         * `wrap_content`）自己满足，不需要开这个后门。
         */
        internal fun prepareForTyping(edit: EditText) {
            typingEdit = edit
            // 键盘还没弹，这里算的仍是「整屏预算」；真正按键盘高度重排的是 watchImeInsets 那条路。
            prepareLayout()
            dialog.window?.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
            edit.requestFocus()
            edit.setSelection(edit.text?.length ?: 0)
            // show() 之后的那次再补一遍焦点，在 init 的 onShowListener 里统一处理（见那里）。
        }

        /**
         * 加一个**整行宽**的按钮（确认型用），落在滚动区外的按钮区。
         *
         * <p>26.11.13 之前是「一行横向 `LinearLayout` + 两个右对齐的窄 `TextView`」，每个按钮
         * 只有三四个字宽。用户反馈里「点取消却执行删除」（#161，hesc sl8541e）、「得点稍微往左
         * 一点才能点」（#125，HUAWEI HWARC）、「点按钮触控会判定到旁边的位置，界面边距 > 0 时
         * 才有」（#54，同机型）说的是同一件事：**这类设备的命中区与视觉整体有偏移**。
         *
         * <p>窗口内部能造成「视觉 ≠ 命中」的写法已经逐条排除过（`TouchDelegate` 全仓 0 命中、
         * `translationX` 只在 `SwipePageLayout`/`PlayerActivity`、`dialog_background` 是纯
         * `<shape>` 无 inset、`setPadding`/`setLayout` 的算术必然绘制与命中同源），剩下只能是
         * 窗口/输入层（ROM 兼容层），我们改不动。那就让布局本身对偏移免疫：**每个按钮占满整行、
         * 纵向堆叠**，横向偏移再大也落不到隔壁动作上，只会落到同一行的边缘（还是同一个动作）。
         *
         * <p>顺带消灭了两个老问题：右对齐留下的左半行是死区（点上去没反应）、以及按钮行原来
         * 在 ScrollView 内部会被滚动抢走触摸。
         *
         * <p>行高用 `dialog_item_min_height`（44dp，与列表项同一个触控下限），文字居中。颜色由
         * 调用方给：`colorError` = 破坏性，`colorPrimary` / `secondaryColor` = 其它。
         *
         * <p><b>26.11.17 起两个按钮改并排一行</b>（左「取消」右「确定」，各占一半宽度）：纵向堆叠
         * 是**两条** 44dp，共 88dp，而按钮区不参与`DialogSizing` 的压缩——高度预算不够时被切掉的
         * 正好是后添加的确认键，用户只看到「取消」（反馈 #199，小天才 Z8，dpi320）。并排后按钮区
         * 只剩一条 44dp，正好把这条老毛病解掉。形态由 [rowMode] 判定，可用
         * `SettingsKeys.DIALOG_BUTTON_ROW`（实验性开关，默认开）关回纵向堆叠。
         *
         * <p>这里只登记规格，**真正的 View 在 [prepareLayout] 里由 [renderButtons] 建**：
         * 并排与否取决于「一共几个按钮」，加第一个的时候还看不出来。
         */
        internal fun addButton(label: String, color: Int, onClick: () -> Unit) {
            // 按钮区默认 GONE（菜单/单选型没有按钮，不留一条空分割线白占高度预算）。
            buttonBar.visibility = View.VISIBLE
            buttons.add(ButtonSpec(label, color, onClick))
            buttonsDirty = true
        }

        /**
         * 是否把两个按钮并排成一行。
         *
         * <p>只有**恰好两个**按钮才并排：一个按钮（[TerminalDialog.confirm] 传空 `cancelText` 的
         * 提示型）整行宽本来就没得切，三个以上并排又会把三字按钮挤成两行——都不如纵向堆叠。
         */
        private fun rowMode(): Boolean =
            buttons.size == 2 && !protectActionRow &&
                SharedPreferencesUtil.getBoolean(SettingsKeys.DIALOG_BUTTON_ROW, true)

        /**
         * 把 [buttons] 渲染进按钮区。
         *
         * <p>**必须发生在 [measureParts] 之前**：按钮区高度是弹窗高度预算里的一项，建晚了就会拿
         * 旧形态的高度去算预算。所以 [prepareLayout] 第一句就调它，而不是在 `addButton` 里直接建。
         *
         * <p>XML 里按钮区第 0 个子 View 是那根 1dp 分割线（横贯整块面板），这里只清掉它后面的按钮。
         */
        private fun renderButtons() {
            if (!buttonsDirty) return
            buttonsDirty = false
            while (buttonBar.childCount > 1) buttonBar.removeViewAt(buttonBar.childCount - 1)
            buttonViews.clear()
            if (strict) buttonBar.getChildAt(0).visibility = View.GONE
            if (rowMode()) {
                // 并排：外层横向容器用 weight 把两个按钮各分成一半，中间一根竖线分开
                // ——两半同色同字号时没有这根线，用户看不出哪里有边界。
                val row = LinearLayout(dialog.context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    isBaselineAligned = false
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                row.addView(
                    newButton(buttons[0]),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                row.addView(
                    columnDivider(),
                    LinearLayout.LayoutParams(if (strict) dimen(R.dimen.space_xs) else dividerWidthPx(), ViewGroup.LayoutParams.MATCH_PARENT)
                )
                row.addView(
                    newButton(buttons[1]),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                buttonBar.addView(row)
            } else {
                buttons.forEach {
                    buttonBar.addView(
                        newButton(it),
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    )
                }
            }
            // 可见性只由「有没有按钮」决定，不依赖 addButton 那次赋值：只要按钮还在，
            // 按钮区就必须占位（见 measureParts 里那条硬预留的说明）。
            buttonBar.visibility = if (buttons.isEmpty()) View.GONE else View.VISIBLE
        }

        /** 一个按钮的文字视图。并排模式下宽度由外层 weight 决定，所以这里只管文字与触控下限。 */
        private fun newButton(spec: ButtonSpec): TextView = TextView(dialog.context).apply {
            TextViewCompat.setTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_LabelLarge)
            text = spec.label
            setTextColor(spec.color)
            // 与 item_dialog_terminal 的条目同号：整行宽之后不再需要为了塞进半行而缩到 12.5sp。
            if (strict) applyWearSize(R.dimen.strict_label_medium) else textSize = 13f
            gravity = Gravity.CENTER
            minHeight = dimen(if (strict) R.dimen.touch_min else R.dimen.dialog_item_min_height)
            setPadding(
                dimen(R.dimen.dialog_item_padding_h), 0,
                dimen(R.dimen.dialog_item_padding_h), 0
            )
            // 允许折成两行：三字按钮在 1.8 倍界面下整行仍放得下，折行只是极端字号的余地；
            // 真到两行还放不下才截断（截断总比把按钮挤出行外、点不到要好）。
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            isClickable = true
            isFocusable = true
            if (strict) {
                val secondary = spec.color == secondaryColor()
                val fill = if (secondary) attrColor(com.google.android.material.R.attr.colorSurfaceContainerHigh) else spec.color
                setTextColor(when (spec.color) {
                    errorColor() -> attrColor(com.google.android.material.R.attr.colorOnError)
                    primaryColor() -> attrColor(com.google.android.material.R.attr.colorOnPrimary)
                    else -> onSurfaceColor()
                })
                val pressed = if (secondary) primaryContainerColor() else
                    androidx.core.graphics.ColorUtils.blendARGB(fill, Color.BLACK, 0.12f)
                background = WearShapes.action(fill, pressed)
            } else {
                background = selectableItemBackground()
            }
            setOnClickListener { spec.onClick() }
            setOnTouchListener(ReboundMotion.directTouchListener)
        }.also { buttonViews.add(it) }

        /** 并排两键中间的竖线与标题分隔线使用同一弱描边色。 */
        private fun columnDivider(): View = View(dialog.context).apply {
            if (!strict) setBackgroundColor(attrColor(com.google.android.material.R.attr.colorOutlineVariant))
        }

        private fun TextView.applyWearSize(size: Int) {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(size))
        }

        private fun dividerWidthPx(): Int =
            (dialog.context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

        /** 试滚时读数不能随样例滚走。用单行状态和两行采样说明给小圆屏留出固定操作栏。 */
        internal fun addCrownInstructions(instructions: String) {
            val side = dimen(R.dimen.space_sm)
            val gap = dimen(R.dimen.space_xs)
            titleView.apply {
                applyWearSize(if (strict) R.dimen.strict_label_medium else R.dimen.text_subtitle)
                gravity = Gravity.CENTER
                maxLines = 1
                setPaddingRelative(side, gap, side, gap)
            }
            addMessage(instructions)
            messageRow?.apply {
                state.visibility = View.GONE
                root.setPaddingRelative(side, 0, side, 0)
                text.gravity = Gravity.CENTER
                text.setLineSpacing(0f, 1f)
                // 正文至少能读一整行，再小才允许读数退回正文。普通选择弹窗仍保留整项高度。
                readoutMinHeight = text.lineHeight + 2 * gap
            }
        }

        /** 极端字号或边距仍可能隐藏标题，此时把状态放在正文首行，不能挤掉操作栏。 */
        internal fun setStatus(status: String, instructions: String) {
            if (titleView.visibility == View.VISIBLE) titleView.text = status
            else messageRow?.text?.text = "$status\n$instructions"
        }

        internal fun setHint(hint: String) {
            hintView.text = hint
            hintView.visibility = View.VISIBLE
            // 提示行本身也点得动：表盘上弹窗左右两侧留给「点外面」的空白只有二十来像素，
            // 用户更可能直接点这句「点空白处取消」，点它就当取消。
            hintView.setOnClickListener { dialog.dismiss() }
        }

        /** 重绘单选态：选中项「主色 + 加粗 + 右侧 ✓」，未选中常态色与常规字重（反馈 #265）。 */
        fun paintSelection(selected: Int) {
            rows.forEachIndexed { index, row ->
                val on = index == selected
                row.text.setTextColor(if (on) primaryColor() else onSurfaceColor())
                // 加粗走 setTypeface，正常触发重新测量，且保住布局声明的字体族
                row.text.setTypeface(row.text.typeface, if (on) Typeface.BOLD else Typeface.NORMAL)
                // 右侧 ✓：图标型指示只剩它，扫一眼就知道选的是哪个（设计稿方案 B 改法）
                row.state.text = if (on) GLYPH_CHECK else ""
            }
        }

        internal fun primaryColor() = attrColor(androidx.appcompat.R.attr.colorPrimary)

        private fun primaryContainerColor() = attrColor(com.google.android.material.R.attr.colorPrimaryContainer)

        internal fun onSurfaceColor() = attrColor(com.google.android.material.R.attr.colorOnSurface)

        internal fun errorColor() = attrColor(com.google.android.material.R.attr.colorError)

        internal fun secondaryColor() = attrColor(com.google.android.material.R.attr.colorOnSurfaceVariant)

        private fun dimen(resId: Int) = dialog.context.resources.getDimensionPixelSize(resId)

        private fun selectableItemBackground() = dialog.context.obtainStyledAttributes(
            intArrayOf(android.R.attr.selectableItemBackground)
        ).let { ta ->
            val drawable = ta.getDrawable(0)
            ta.recycle()
            drawable
        }

        /**
         * 取主题属性色。
         *
         * **必须给默认值**：`colorOnSurface` / `colorError` 是本次新补的属性，万一日后新增主题
         * 漏了 overlay，拿不到值时抛异常不如退回可读的兜底色。
         */
        private fun attrColor(attr: Int): Int {
            ColorScheme.seedPalette(dialog.context)?.role(attr)?.let { return it }
            val ta = dialog.context.obtainStyledAttributes(intArrayOf(attr))
            val color = ta.getColor(0, Color.WHITE)
            ta.recycle()
            return color
        }

    }

    /** 一个条目的可变部位（26.11.25 起没有引导符那一列）。 */
    class Row internal constructor(
        val root: View,
        val text: TextView,
        val state: TextView
    )
}

/**
 * 沿 ContextWrapper 链找宿主 Activity；挂在 Application 上下文上时返回 null。
 *
 * 与 `GlideUtil` 里那份同口径（那边是 private，这里给弹窗守卫再留一份）。
 */
private fun findHostActivity(context: Context): Activity? = when (context) {
    is Activity -> context
    is ContextWrapper -> findHostActivity(context.baseContext)
    else -> null
}
