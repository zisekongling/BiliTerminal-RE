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
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.SubtitleAdapter
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.adapter.video.VideoCardHolder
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

    private fun context(style: String, width: Int, scale: Float, round: Boolean): Context {
        val base = inst.targetContext
        val conf = Configuration(base.resources.configuration).apply {
            screenWidthDp = width; smallestScreenWidthDp = width; screenHeightDp = width
            fontScale = scale
            screenLayout = (screenLayout and Configuration.SCREENLAYOUT_ROUND_MASK.inv()) or
                if (round) Configuration.SCREENLAYOUT_ROUND_YES else Configuration.SCREENLAYOUT_ROUND_NO
        }
        val ctx = ContextThemeWrapper(base.createConfigurationContext(conf), R.style.Theme_BiliClient)
        val palette = UiStyle.paletteResId(style = style)
        if (palette != 0) ctx.theme.applyStyle(palette, true)
        val overlay = UiStyle.overlayResId(style, false)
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
            Triple(R.layout.cell_setting_nav, R.id.nav_title, R.attr.reBiliTextSizeCardTitle),
            Triple(R.layout.cell_setting_nav, R.id.nav_desc, R.attr.reBiliTextSizeCardCaption)
        )
        withStyle { style ->
            inst.runOnMainSync {
                for ((width, round) in listOf(189 to true, 233 to false, 320 to false, 320 to true)) {
                    for (scale in listOf(.75f, 1f, 2f)) {
                        val ctx = context(style, width, scale, round)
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


    /** 真正的设置行 holder 会在严格 M3 绑定时覆盖 XML；不要把这批有意差异当回归。 */
    @Test fun settingsFormControlsKeepRolesAfterHolderCreation() {
        val samples = Samples()
        data class Role(val id: Int, val attr: Int, val strict: Int = 0)
        val title = R.attr.reBiliTextSizeCardTitle
        val cap = R.attr.reBiliTextSizeCardCaption
        val body = R.attr.reBiliTextSizeBody
        val groupTitle = R.dimen.strict_label_medium
        val inputSize = R.dimen.strict_body_medium
        val groups = listOf(
            SettingsAdapter.TYPE_CHOOSE to listOf(Role(R.id.setting_choose_name, title, groupTitle),
                Role(R.id.setting_choose_chocola, body, groupTitle), Role(R.id.setting_choose_vanilla, body, groupTitle),
                Role(R.id.setting_choose_desc, cap)),
            SettingsAdapter.TYPE_INPUT_INT to listOf(Role(R.id.setting_input_name, title, groupTitle),
                Role(R.id.setting_input_edittext, body, inputSize), Role(R.id.setting_input_desc, cap)),
            SettingsAdapter.TYPE_PAIR_INPUT to listOf(Role(R.id.setting_pair_name, title, groupTitle),
                Role(R.id.setting_pair_first, body, inputSize), Role(R.id.setting_pair_second, body, inputSize),
                Role(R.id.setting_pair_desc, cap)),
            SettingsAdapter.TYPE_TRIPLE_INPUT to listOf(Role(R.id.setting_triple_name, title, groupTitle),
                Role(R.id.setting_triple_first, body, inputSize), Role(R.id.setting_triple_second, body, inputSize),
                Role(R.id.setting_triple_third, body, inputSize), Role(R.id.setting_triple_desc, cap)),
            SettingsAdapter.TYPE_SWITCH to listOf(Role(R.id.setting_switch_desc, cap, R.dimen.strict_label_small))
        )
        withStyle { style ->
            inst.runOnMainSync {
                for (scale in listOf(1f, 2f)) {
                    val ctx = context(style, 233, scale, true)
                    val adapter = SettingsAdapter(ctx, emptyList())
                    for ((type, roles) in groups) {
                        val view = adapter.onCreateViewHolder(FrameLayout(ctx), type).itemView
                        for ((id, attr, strict) in roles) {
                            val t = view.findViewById<TextView>(id)
                            val expected = if (style == UiStyle.STRICT && strict != 0) ctx.resources.getDimension(strict)
                                else attrPx(ctx, attr)
                            samples.check("$style 设置表单 ×$scale ${ctx.resources.getResourceEntryName(id)}", expected, t.textSize)
                        }
                    }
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
