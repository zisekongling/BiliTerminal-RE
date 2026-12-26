package com.RobinNotBad.BiliClient.uitest

import android.os.Build
import android.content.Context
import android.content.res.Configuration
import android.util.Log
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import com.RobinNotBad.BiliClient.activity.ListChooseActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.adapter.message.MessageSettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.model.message.MessageSettingItem
import com.RobinNotBad.BiliClient.ui.appearance.StandardTypography
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.SubtitleAdapter
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.adapter.video.VideoCardHolder
import com.RobinNotBad.BiliClient.adapter.video.CacheListAdapter
import com.RobinNotBad.BiliClient.adapter.video.DownloadAdapter
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoFolder
import com.RobinNotBad.BiliClient.util.FolderPagePrefs
import com.RobinNotBad.BiliClient.model.SubtitleLink
import com.RobinNotBad.BiliClient.tutorial.PlayerButtonGuideActivity
import com.RobinNotBad.BiliClient.ui.appearance.CardStyle
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.appearance.VideoCardLayouts
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.view.WatchChrome
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

/** 测实际资源、View 和绑定后的字号，不请求网络。只有紧屏视频卡遵从封顶，不压缩正文/弹窗。 */
class TypographyRoleDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val prefs get() = SharedPreferencesUtil.getSharedPreferences()

    private fun withStyle(block: (String) -> Unit) {
        assertEquals("仅限隔离的测试设备", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val old = prefs.all
        try {
            for (style in UiStyle.VALUES) {
                assertTrue(prefs.edit().putString(UiStyle.KEY, style).commit())
                block(style)
            }
        } finally {
            val edit = prefs.edit()
            for (key in listOf(UiStyle.KEY, CardStyle.KEY)) {
                val value = old[key] as? String
                if (value == null) edit.remove(key) else edit.putString(key, value)
            }
            assertTrue(edit.commit())
        }
    }

    private fun context(style: String, width: Int, scale: Float, round: Boolean, light: Boolean = false): Context {
        val base = inst.targetContext
        val conf = Configuration(base.resources.configuration).apply {
            screenWidthDp = width; smallestScreenWidthDp = width; screenHeightDp = width
            fontScale = scale
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (light) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES
            screenLayout = (screenLayout and Configuration.SCREENLAYOUT_ROUND_MASK.inv()) or
                if (round) Configuration.SCREENLAYOUT_ROUND_YES else Configuration.SCREENLAYOUT_ROUND_NO
        }
        val ctx = ContextThemeWrapper(base.createConfigurationContext(conf),
            if (light) R.style.Theme_BiliClient_Light else R.style.Theme_BiliClient_Dark)
        val palette = UiStyle.paletteResId(style = style)
        if (palette != 0) ctx.theme.applyStyle(palette, true)
        val overlay = UiStyle.overlayResId(style, light)
        if (overlay != 0) ctx.theme.applyStyle(overlay, true)
        return ctx
    }

    private class Samples {
        var checked = 0
        val wrong = mutableListOf<String>()
        fun check(label: String, expected: Float, actual: Float) {
            checked++
            // XML 尺寸会先取整；个别设备密度再变换，允许最多 1px 舍入。
            if (abs(expected - actual) > 1.01f)
                wrong += "$label 期望=$expected px，实际=$actual px"
        }
        fun finish() {
            Log.i("TypographyMatrix", "samples=$checked mismatches=${wrong.size}")
            wrong.forEach { Log.i("TypographyMatrix", it) }
            assertTrue("共 $checked 项，${wrong.size} 项不符\n" + wrong.take(18).joinToString("\n"), wrong.isEmpty())
        }
    }

    private fun attrPx(ctx: Context, attr: Int): Float {
        val a = ctx.obtainStyledAttributes(intArrayOf(attr))
        return try { a.getDimension(0, -1f).also { assertTrue("主题缺少字号角色 $attr", it > 0f) } } finally { a.recycle() }
    }

    /** 逐风格取真实资源；没被要求遵守紧屏卡片收字的文本不能被误封顶。 */
    @Test fun finalRowSizesMatchTheirOwnRoles() {
        val samples = Samples()
        val views = listOf(
            Triple(R.layout.item_menu_setting, R.id.item_name, R.attr.reBiliTextSizeCardTitle),
            Triple(R.layout.item_menu_setting, R.id.item_fixed, R.attr.reBiliTextSizeCardCaption),
            Triple(R.layout.item_menu_setting, R.id.myspace_pin_remove, R.attr.reBiliTextSizeCardCaption),
            Triple(R.layout.item_menu_setting_header, R.id.section_title, R.attr.reBiliTextSizeCardTitle),
            Triple(R.layout.item_menu_setting_footer, R.id.footer_text, R.attr.reBiliTextSizeCardCaption),
            Triple(R.layout.item_menu_setting_help_restore, R.id.help_restore_text, R.attr.reBiliTextSizeSegmentedLabel),
            Triple(R.layout.cell_setting_note, R.id.setting_note_text, R.attr.reBiliTextSizeCardCaption),
            Triple(R.layout.item_player_button_guide, R.id.guide_title, R.attr.reBiliTextSizeCardTitle),
            Triple(R.layout.item_player_button_guide, R.id.guide_body, R.attr.reBiliTextSizeCardCaption),
            Triple(R.layout.cell_group_header, R.id.group_title, R.attr.reBiliTextSizeCardTitle),
            Triple(R.layout.cell_group_header, R.id.group_desc, R.attr.reBiliTextSizeCardCaption),
            Triple(R.layout.cell_setting_nav, R.id.nav_title, R.attr.reBiliTextSizeCardTitle),
            Triple(R.layout.cell_setting_nav, R.id.nav_desc, R.attr.reBiliTextSizeCardCaption)
        )
        withStyle { style ->
            inst.runOnMainSync {
                for ((width, round) in listOf(189 to true, 233 to false, 320 to false, 320 to true)) {
                    for (scale in listOf(.75f, 1f, 2f)) {
                        val ctx = context(style, width, scale, round)
                        // 三个曾退回正文样式的顶栏：验实际布局、主题角色和紧屏封顶后的字号。
                        if ((width == 189 && scale == 2f) || (width == 233 && scale == 1f) ||
                            (width == 320 && !round && scale == .75f)) {
                            val role = R.attr.reBiliTextSizePageClock
                            val raw = attrPx(ctx, role)
                            val capped = if (width == 189 && scale == 2f)
                                attrPx(context(style, width, 1f, round), role) * 1.25f else raw
                            for (layout in listOf(R.layout.activity_setting_menu, R.layout.activity_key_binding,
                                                  R.layout.activity_image_viewer)) {
                                val page = LayoutInflater.from(ctx).inflate(layout, FrameLayout(ctx), false)
                                val clock = page.findViewById<TextView>(R.id.timeText)
                                val label = "$style ${ctx.resources.getResourceEntryName(layout)} ${width}dp ×$scale"
                                samples.check("$label 布局字号", raw, clock.textSize)
                                WatchChrome.capText(clock)
                                samples.check("$label 紧屏字号", capped, clock.textSize)
                            }
                        }
                        // “我的”是整页布局，只抽查默认字号；菜单帮助是 MaterialButton，
                        // 严格档还有挂载后的按钮角色覆盖，不拿裸 inflate 误判。
                        if (width == 233 && scale == 1f) {
                            val mine = LayoutInflater.from(ctx).inflate(R.layout.activity_myspace, FrameLayout(ctx), false)
                            samples.check("$style 我的页提示", attrPx(ctx, R.attr.reBiliTextSizeCardCaption),
                                mine.findViewById<TextView>(R.id.myspaceMenuPinHint).textSize)
                            if (style != UiStyle.STRICT) {
                                val help = LayoutInflater.from(ctx).inflate(R.layout.item_menu_setting_help, FrameLayout(ctx), false)
                                samples.check("$style 菜单帮助按钮", attrPx(ctx, R.attr.reBiliTextSizeCardTitle),
                                    help.findViewById<TextView>(R.id.help_button).textSize)
                            }
                        }
                        for ((layout, id, role) in views) {
                            val root = LayoutInflater.from(ctx).inflate(layout, FrameLayout(ctx), false)
                            val final = root.findViewById<TextView>(id)
                            samples.check("$style ${width}dp round=$round ×$scale ${ctx.resources.getResourceEntryName(id)}",
                                attrPx(ctx, role), final.textSize)
                        }
                    }
                }
            }
        }
        samples.finish()
    }

    @Test fun finalCardTitlesAndDurationsHonorTightCapInEveryStyle() {
        val samples = Samples()
        withStyle { style ->
            inst.runOnMainSync {
                for ((width, round) in listOf(189 to true, 233 to false, 320 to false, 320 to true)) {
                    for ((card, variant) in listOf(
                        CardStyle.COMPACT to VideoCardLayouts.Variant.LIST,
                        CardStyle.BIG to VideoCardLayouts.Variant.LIST,
                        CardStyle.BILI to VideoCardLayouts.Variant.GRID,
                        CardStyle.BILI to VideoCardLayouts.Variant.LIST)) {
                        assertTrue(prefs.edit().putString(CardStyle.KEY, card).commit())
                        for (scale in listOf(.75f, 1f, 2f)) {
                            val ctx = context(style, width, scale, round)
                            val inflater = LayoutInflater.from(ctx)
                            // 对照来自相同风格、相同布局的原始角色。不是拿修后的控件作期望。
                            val layout = when {
                                card == CardStyle.COMPACT -> R.layout.cell_video_list
                                card == CardStyle.BIG -> R.layout.cell_video_big
                                variant == VideoCardLayouts.Variant.GRID -> R.layout.cell_video_bili_grid
                                else -> R.layout.cell_video_bili_list
                            }
                            val raw = inflater.inflate(layout, FrameLayout(ctx), false)
                            val tight = width < 260 || (round && Build.VERSION.SDK_INT >= 23)
                            // 标尺来自同一风格、同一布局的真实 1× 角色：Android 14 以后 sp 非线性，
                            // 不可拿 2× 的 px 简单除以 2，也不复用生产端的收字算法。
                            val unit = if (tight && scale > 1.25f) context(style, width, 1f, round) else null
                            val unitRow = if (unit != null && style != UiStyle.STRICT)
                                LayoutInflater.from(unit).inflate(layout, FrameLayout(unit), false) else null
                            val holder = VideoCardHolder(VideoCardLayouts.inflateCard(inflater, FrameLayout(ctx), variant = variant))
                            for ((id, token) in listOf(R.id.text_title to R.dimen.strict_title_medium,
                                                      R.id.text_duration to R.dimen.strict_body_small)) {
                                val original = if (style == UiStyle.STRICT) ctx.resources.getDimension(token)
                                    else raw.findViewById<TextView>(id).textSize
                                val expected = when {
                                    unit == null -> original
                                    style == UiStyle.STRICT -> unit.resources.getDimension(token) * 1.25f
                                    else -> requireNotNull(unitRow).findViewById<TextView>(id).textSize * 1.25f
                                }
                                val view = holder.itemView.findViewById<TextView>(id)
                                val label = "$style ${width}dp round=$round ×$scale $card/$variant ${ctx.resources.getResourceEntryName(id)}"
                                samples.check(label, expected, view.textSize)
                                if (tight && style == UiStyle.STRICT && scale > 1.25f) {
                                    // 再收一次字不能重新使用 inflate 时的旧 XML 基准，也不能累乘。
                                    WatchChrome.capText(view)
                                    samples.check("$label 再次收字", expected, view.textSize)
                                }
                            }
                        }
                    }
                }
            }
        }
        samples.finish()
    }


    /** 真正设置列表的数据绑定；覆盖回收复用后可能重新赋字号的路径。 */
    @Test fun settingsFormControlsKeepRolesAfterHolderCreation() {
        val samples = Samples()
        data class Role(val id: Int, val attr: Int, val strict: Int = 0)
        val title = R.attr.reBiliTextSizeCardTitle
        val cap = R.attr.reBiliTextSizeCardCaption
        val body = R.attr.reBiliTextSizeBody
        val groupTitle = R.dimen.strict_label_medium
        val inputSize = R.dimen.strict_body_medium
        val smallLabel = R.dimen.strict_label_small
        val key = "typography_test_"
        val groups = listOf(
            SettingSection("nav", "导航", "", "说明", "", SettingsAdapter.NavExtra(R.drawable.icon_setting_ui, {}))
                to listOf(Role(R.id.nav_title, title, groupTitle), Role(R.id.nav_desc, cap, smallLabel)),
            SettingSection("choose", "二选一", key + "choose", "说明", "true", arrayOf("一", "二"))
                to listOf(Role(R.id.setting_choose_name, title, groupTitle), Role(R.id.setting_choose_chocola, body, groupTitle),
                    Role(R.id.setting_choose_vanilla, body, groupTitle), Role(R.id.setting_choose_desc, cap)),
            SettingSection("input_int", "输入", key + "input", "说明", "10")
                to listOf(Role(R.id.setting_input_name, title, groupTitle), Role(R.id.setting_input_edittext, body, inputSize),
                    Role(R.id.setting_input_desc, cap)),
            SettingSection("pair_input", "双输入", key + "pair", "说明", "",
                SettingsAdapter.PairInputExtra(key + "a", key + "b", 1, 2) { _, _ -> })
                to listOf(Role(R.id.setting_pair_name, title, groupTitle), Role(R.id.setting_pair_first, body, inputSize),
                    Role(R.id.setting_pair_second, body, inputSize), Role(R.id.setting_pair_desc, cap)),
            SettingSection("triple_input", "三输入", key + "triple", "说明", "",
                SettingsAdapter.TripleInputExtra(key + "a", key + "b", key + "c", 1, 2, 3) { _, _ -> })
                to listOf(Role(R.id.setting_triple_name, title, groupTitle), Role(R.id.setting_triple_first, body, inputSize),
                    Role(R.id.setting_triple_second, body, inputSize), Role(R.id.setting_triple_third, body, inputSize),
                    Role(R.id.setting_triple_desc, cap)),
            SettingSection("switch", "开关", key + "switch", "说明", "false", SettingsAdapter.SwitchExtra(readValue = { false }))
                to listOf(Role(R.id.setting_switch, title, groupTitle), Role(R.id.setting_switch_desc, cap, smallLabel)),
            SettingSection("list_choose", "列表选项", key + "list", "说明", "a",
                SettingsAdapter.ListChooseHolder.ListChooseExtra(listOf("一", "二"), listOf("a", "b")))
                to listOf(Role(R.id.setting_list_choose_name, title, groupTitle), Role(R.id.setting_list_choose_value, cap, smallLabel),
                    Role(R.id.setting_list_choose_desc, cap)),
            SettingSection("note", "", "", "辅助说明", "") to listOf(Role(R.id.setting_note_text, cap))
        )
        withStyle { style ->
            inst.runOnMainSync {
                data class Profile(val width: Int, val round: Boolean, val scale: Float, val light: Boolean)
                for ((width, round, scale, light) in listOf(
                    Profile(189, true, .75f, false), Profile(233, false, 1f, false),
                    Profile(233, true, 2f, true), Profile(320, false, 1f, true),
                    Profile(189, true, 2f, false), Profile(320, false, 2f, false))) {
                    val ctx = context(style, width, scale, round, light)
                    val standard = style == UiStyle.M3 || style == UiStyle.CLASSIC
                    if (standard) {
                        for ((attr, dimen) in listOf(title to R.dimen.text_subtitle,
                            body to R.dimen.text_body, cap to R.dimen.text_caption)) {
                            // 独立的尺寸标尺，不以各风格自己的角色为预期，否则经典仍可能整体偏小。
                            samples.check("$style role=$attr ${width}dp ×$scale light=$light",
                                ctx.resources.getDimension(dimen), attrPx(ctx, attr))
                        }
                    }
                    val rows = groups.map { it.first } + SettingSection("button", "按钮", "", "", "",
                        SettingsAdapter.ButtonExtra {})
                    val adapter = SettingsAdapter(ctx, rows)
                    val parent = FrameLayout(ctx)
                    for ((index, group) in groups.withIndex()) {
                        val holder = adapter.onCreateViewHolder(parent, adapter.getItemViewType(index))
                        adapter.onBindViewHolder(holder, index)
                        // 再绑定一遍同型 holder（滚动复用），避免只验证 inflate 的临时值。
                        adapter.onBindViewHolder(holder, index)
                        for ((id, attr, strict) in group.second) {
                            val t = holder.itemView.findViewById<TextView>(id)
                            val expected = if (style == UiStyle.STRICT && strict != 0) ctx.resources.getDimension(strict)
                                else attrPx(ctx, attr)
                            samples.check("$style 设置行 ${width}dp ×$scale light=$light ${ctx.resources.getResourceEntryName(id)}",
                                expected, t.textSize)
                        }
                    }
                    val msg = MessageSettingsAdapter(ctx, listOf(MessageSettingItem(key + "msg",
                        "消息开关", "说明", MessageSettingItem.TYPE_SWITCH, false, null)), null)
                    val mh = msg.onCreateViewHolder(parent, msg.getItemViewType(0))
                    msg.onBindViewHolder(mh, 0)
                    samples.check("$style 消息开关 ×$scale", if (style == UiStyle.STRICT)
                        ctx.resources.getDimension(groupTitle) else attrPx(ctx, title),
                        mh.itemView.findViewById<TextView>(R.id.setting_switch).textSize)
                    if (standard) {
                        val index = rows.lastIndex
                        val btn = adapter.onCreateViewHolder(parent, adapter.getItemViewType(index))
                        adapter.onBindViewHolder(btn, index)
                        val button = btn.itemView as TextView
                        assertEquals(TextViewCompat.AUTO_SIZE_TEXT_TYPE_UNIFORM, TextViewCompat.getAutoSizeTextType(button))
                        val sizes = TextViewCompat.getAutoSizeTextAvailableSizes(button)
                        assertTrue("保留自动缩字候选", sizes.first() < sizes.last())
                        samples.check("$style 设置按钮上限 ×$scale", attrPx(ctx, title), sizes.last().toFloat())
                        val select = ListChooseActivity.Adapter(ctx, 0)
                        select.setNameList(listOf("选项"))
                        val holder = select.onCreateViewHolder(parent, 0)
                        select.onBindViewHolder(holder, 0)
                        samples.check("$style 实际选择项 ×$scale", attrPx(ctx, title), holder.folder_name.textSize)
                    }
                }
            }
        }
        samples.finish()
    }

    /** 同一个缓存列表实际生成两种卡，绑定后统一主/辅标签并保持紧屏封顶。 */
    @Test fun boundCacheAndDownloadCardsUseStandardRoles() {
        val samples = Samples()
        val key = FolderPagePrefs.ENABLE
        val before = prefs.all[key] as? Boolean
        try {
            assertTrue(prefs.edit().putBoolean(key, false).commit())
            withStyle { style ->
                if (style != UiStyle.CLASSIC && style != UiStyle.M3) return@withStyle
                inst.runOnMainSync {
                    for ((width, round) in listOf(189 to true, 233 to false, 320 to false)) {
                        for (scale in listOf(.75f, 1f, 2f)) {
                            val ctx = context(style, width, scale, round)
                            val parent = FrameLayout(ctx)
                            val adapter = CacheListAdapter(ctx)
                            val local = LocalVideo().apply { title = "演示视频"; folderName = ""; cover = ""; size = 1024L }
                            adapter.setData(arrayListOf(VideoFolder("演示文件夹")), arrayListOf(local))
                            var folders = 0
                            var videos = 0
                            val tight = width < 260 || round
                            val unit = if (tight && scale > 1.25f) context(style, width, 1f, round) else null
                            fun expected(dimen: Int) = unit?.resources?.getDimension(dimen)?.times(1.25f)
                                ?: ctx.resources.getDimension(dimen)
                            for (pos in 0 until adapter.itemCount) {
                                val holder = adapter.onCreateViewHolder(parent, adapter.getItemViewType(pos))
                                when (holder) {
                                    is CacheListAdapter.FolderItemHolder -> {
                                        adapter.onBindViewHolder(holder, pos)
                                        folders++
                                        samples.check("$style 文件夹标题 ×$scale", expected(R.dimen.text_subtitle), holder.folderName.textSize)
                                        samples.check("$style 文件夹计数 ×$scale", expected(R.dimen.text_caption), holder.folderCount.textSize)
                                    }
                                    is CacheListAdapter.VideoItemHolder -> {
                                        adapter.onBindViewHolder(holder, pos)
                                        videos++
                                        samples.check("$style 缓存标题 ×$scale", expected(R.dimen.text_subtitle), holder.title.textSize)
                                        samples.check("$style 缓存说明 ×$scale", expected(R.dimen.text_caption), holder.extra.textSize)
                                    }
                                }
                            }
                            assertEquals("文件夹已绑定", 1, folders)
                            assertEquals("本地视频已绑定", 1, videos)
                            val downloads = DownloadAdapter(ctx, arrayListOf())
                            val d = downloads.onCreateViewHolder(parent, 0)
                            downloads.onBindViewHolder(d, 0)
                            samples.check("$style 下载占位标题 ×$scale", ctx.resources.getDimension(R.dimen.text_subtitle), d.title.textSize)
                        }
                    }
                }
            }
        } finally {
            val edit = prefs.edit()
            if (before == null) edit.remove(key) else edit.putBoolean(key, before)
            assertTrue(edit.commit())
        }
        samples.finish()
    }

    /** 通过真实设置入口验证首页异步挂载后的卡片，而不仅检查裸 XML。 */
    @Test fun boundSettingsHomeUsesStandardRoles() {
        val samples = Samples()
        withStyle { style ->
            if (style == UiStyle.M3 || style == UiStyle.CLASSIC) {
                ActivityScenario.launch(SettingMainActivity::class.java).use { scene ->
                    var ready = false
                    repeat(30) {
                        if (!ready) {
                            scene.onActivity { a ->
                                val label = a.findViewById<TextView>(R.id.group_title)
                                val caption = a.findViewById<TextView>(R.id.group_desc)
                                if (label != null && caption != null) {
                                    samples.check("$style 首页绑定标题", a.resources.getDimension(R.dimen.text_subtitle), label.textSize)
                                    samples.check("$style 首页绑定说明", a.resources.getDimension(R.dimen.text_caption), caption.textSize)
                                    ready = true
                                }
                            }
                            if (!ready) Thread.sleep(100)
                        }
                    }
                    assertTrue("设置分类已挂载 $style", ready)
                }
            }
        }
        samples.finish()
    }

    /** 真正已绑定的播放器字幕行、显示后的窗口条目；对有意不同的角色分别断言。 */
    @Test fun dialogAndPlayerChoiceKeepTheirSeparateRoles() {
        val samples = Samples()
        withStyle { style ->
            ActivityScenario.launch(PlayerButtonGuideActivity::class.java).use { scene ->
                scene.onActivity { a ->
                    val dlg = TerminalDialog.menu(a, "字号检查", listOf("短条目")) {}
                    try {
                        dlg.show()
                        val t = requireNotNull(dlg.findViewById<TextView>(R.id.terminal_item_text))
                        val h = requireNotNull(dlg.findViewById<TextView>(R.id.terminal_dialog_hint))
                        val r = t.resources
                        fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, r.displayMetrics)
                        samples.check("$style 弹窗选项", if (style == UiStyle.STRICT) r.getDimension(R.dimen.strict_body_medium) else sp(13f), t.textSize)
                        samples.check("$style 弹窗提示", r.getDimension(if (style == UiStyle.STRICT) R.dimen.strict_body_small else R.dimen.text_caption), h.textSize)
                        val parent = FrameLayout(a)
                        val adapter = SubtitleAdapter()
                        adapter.setData(arrayOf(SubtitleLink(1L, "测试", "", false)))
                        val holder = adapter.onCreateViewHolder(parent, 0)
                        adapter.onBindViewHolder(holder, 0)
                        val choice = holder.itemView.findViewById<TextView>(R.id.btn)
                        samples.check("$style 播放器字幕选择", if (style == UiStyle.STRICT)
                            choice.resources.getDimension(R.dimen.strict_label_medium) else sp(13f), choice.textSize)
                    } finally { dlg.dismiss() }
                }
            }
        }
        samples.finish()
    }
}
