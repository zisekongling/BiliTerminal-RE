package com.RobinNotBad.BiliClient.uitest

import android.content.res.Configuration
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.adapter.WearSettingRows
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.google.android.material.card.MaterialCardView
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

/** 反馈 #814：用真实设置页行、资源和最终绑定结果检查字号缩小时卡片内容是否仍垂直居中。 */
class StrictSettingsCardCenterDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun context(widthDp: Int, scale: Float, round: Boolean, style: String): Context {
        val base = inst.targetContext
        val conf = Configuration(base.resources.configuration).apply {
            screenWidthDp = widthDp
            screenHeightDp = widthDp
            smallestScreenWidthDp = widthDp
            fontScale = scale
            screenLayout = (screenLayout and Configuration.SCREENLAYOUT_ROUND_MASK.inv()) or
                if (round) Configuration.SCREENLAYOUT_ROUND_YES else Configuration.SCREENLAYOUT_ROUND_NO
        }
        return ContextThemeWrapper(base.createConfigurationContext(conf), R.style.Theme_BiliClient_Dark).also { ctx ->
            val overlay = UiStyle.overlayResId(style, false)
            if (overlay != 0) ctx.theme.applyStyle(overlay, true)
        }
    }

    @Test fun settingsRowBodiesRemainCenteredWithoutReducingTouchHeight() {
        assertEquals("仅限隔离的测试设备", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val previous = prefs.getString(UiStyle.KEY, null)
        try {
            for (style in listOf(UiStyle.STRICT, UiStyle.M3)) {
                assertTrue(prefs.edit().putString(UiStyle.KEY, style).commit())
                inst.runOnMainSync {
                    for ((widthDp, round) in listOf(150 to false, 233 to true)) {
                        for (scale in listOf(.5f, 1f, 1.8f)) {
                            val ctx = context(widthDp, scale, round, style)
                            val list = RecyclerView(ctx).apply { layoutManager = LinearLayoutManager(ctx) }
                            val nav = SettingSection("nav", "布局与尺寸", "", "字体字号大小", "", SettingsAdapter.NavExtra(R.drawable.icon_player, {}))
                            val short = SettingSection("list_choose", "字体大小", "", "", "small", SettingsAdapter.ListChooseHolder.ListChooseExtra(listOf("小"), listOf("small")))
                            val tall = SettingSection("list_choose", "屏幕尺寸与字体大小测试多行名称", "", "这是需要换行的设置说明。".repeat(8), "small", SettingsAdapter.ListChooseHolder.ListChooseExtra(listOf("一个较长的值"), listOf("small")))
                            val sections = listOf(nav, short, tall)
                            val adapter = SettingsAdapter(ctx, sections)
                            val w = ((widthDp - 12) * ctx.resources.displayMetrics.density).roundToInt()
                            fun verify(card: MaterialCardView, label: String) {
                                card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                                card.layout(0, 0, card.measuredWidth, card.measuredHeight)
                                val body = card.getChildAt(0)
                                val top = body.top - card.paddingTop
                                val bottom = card.height - card.paddingBottom - body.bottom
                                val info = "$style $widthDp dp ×$scale $label, 留白 $top/$bottom"
                                assertTrue("$info 内容不可裁切", top >= 0 && bottom >= 0)
                                if (style == UiStyle.STRICT) {
                                    assertTrue("$info 仍保留最小触控高度", card.height >= ctx.resources.getDimensionPixelSize(R.dimen.strict_button_height))
                                    assertTrue("$info 应垂直居中", abs(top - bottom) <= 1)
                                }
                            }
                            sections.forEachIndexed { i, section ->
                                val holder = adapter.onCreateViewHolder(list, adapter.getItemViewType(i))
                                adapter.onBindViewHolder(holder, i)
                                verify(holder.itemView as MaterialCardView, section.name)
                            }
                            if (style == UiStyle.STRICT) {
                                val header = LayoutInflater.from(ctx).inflate(R.layout.cell_group_header, FrameLayout(ctx), false) as MaterialCardView
                                WearSettingRows.navigation(header, header.findViewById(R.id.group_icon), header.findViewById(R.id.group_title), header.findViewById(R.id.group_desc), header.findViewById(R.id.group_arrow))
                                verify(header, "设置首页分组")
                            }
                        }
                    }
                }
            }
        } finally {
            val edit = prefs.edit()
            if (previous == null) edit.remove(UiStyle.KEY) else edit.putString(UiStyle.KEY, previous)
            assertTrue(edit.commit())
        }
    }
}
