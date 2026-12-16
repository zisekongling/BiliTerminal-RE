package com.RobinNotBad.BiliClient.debug

import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.AppearancePerfStats
import com.RobinNotBad.BiliClient.ui.appearance.CardStrokeStyle
import com.RobinNotBad.BiliClient.ui.appearance.CardStyle
import com.RobinNotBad.BiliClient.ui.appearance.ClassicSwitchFactory
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.CornerStyle
import com.RobinNotBad.BiliClient.ui.appearance.GlassPreset
import com.RobinNotBad.BiliClient.ui.appearance.GlassStyle
import com.RobinNotBad.BiliClient.ui.appearance.SegmentedBarStyle
import com.RobinNotBad.BiliClient.ui.appearance.TextLineSpacing
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.appearance.VideoCardLayouts
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import org.json.JSONObject
import java.io.File

/**
 * P1 Debug 专属真实组件主题展示与审计采样页。
 *
 * - 仅存在于 `app/src/debug/` 源集，Release 构建彻底不包含。
 * - 继承 [BaseActivity] 完整走线上主题/风格/玻璃/遍历/开关替换链路。
 * - 全部组件直接 inflate 生产布局或复用生产样式工具，不另写假控件。
 * - 支持一键切换单个外观变量并导出结构化采样 JSON（含 T04 分段耗时与计数）。
 */
class AppearanceShowcaseActivity : BaseActivity() {

    private var switchCheckedCard: MaterialCardView? = null
    private var switchCheckedView: SwitchCompat? = null
    private var listChooseCard: MaterialCardView? = null
    private var selectedSegIndex = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        // 本页进入时自动开启 T04 探针，统计本次渲染全链路耗时与遍历次数
        AppearancePerfStats.enabled = true
        AppearancePerfStats.reset()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_appearance_showcase)

        setupControls()
        setupSegmentedBar()
        mountRealComponents()
        setupPlayerDarkSwatch()

        val root = window.decorView
        root.post {
            refreshMetricsView()
            if (intent.getStringExtra("export_json") == "yes") {
                val file = exportSnapshotJson()
                Logu.i("AppearanceShowcase", "自动导出采样完成：${file.absolutePath}")
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            AppearancePerfStats.enabled = false
        }
    }

    private fun setupControls() {
        val schemes = listOf(
            ColorScheme.THEME_CLASSIC_TERMINAL,
            ColorScheme.THEME_BILIBILI_PINK,
            ColorScheme.THEME_ZHIHU_BLUE,
            ColorScheme.THEME_IQIYI_GREEN,
            ColorScheme.THEME_PURPLE_FANTASY,
            ColorScheme.THEME_RAINBOW_FANTASY,
            ColorScheme.THEME_CLASSIC_GRAY
        )
        findViewById<View>(R.id.btnCycleScheme).setOnClickListener {
            val next = nextIn(schemes, ColorScheme.getCurrentThemeName())
            AppearanceManager.setTheme(next)
            recreate()
        }
        findViewById<View>(R.id.btnCycleStyle).setOnClickListener {
            val next = nextIn(UiStyle.VALUES, UiStyle.current())
            AppearanceManager.setUiStyle(next)
            recreate()
        }
        findViewById<View>(R.id.btnCycleMode).setOnClickListener {
            val next = nextIn(ColorMode.VALUES, ColorMode.current())
            AppearanceManager.setColorMode(next)
            BiliTerminal.context = BiliTerminal.getFitDisplayContext(applicationContext)
            ColorMode.applyGlobal()
            recreate()
        }
        findViewById<View>(R.id.btnCycleGlass).setOnClickListener {
            if (!GlassStyle.isEnabled()) {
                AppearanceManager.setGlassComponents(true)
                AppearanceManager.setGlassPreset(GlassPreset.BALANCED)
            } else {
                val idx = GlassPreset.VALUES.indexOf(GlassPreset.current())
                if (idx < 0 || idx + 1 >= GlassPreset.VALUES.size) {
                    AppearanceManager.setGlassComponents(false)
                } else {
                    AppearanceManager.setGlassPreset(GlassPreset.VALUES[idx + 1])
                }
            }
            recreate()
        }
        findViewById<View>(R.id.btnCycleStroke).setOnClickListener {
            AppearanceManager.setCardStroke(nextIn(CardStrokeStyle.VALUES, CardStrokeStyle.current()))
            recreate()
        }
        findViewById<View>(R.id.btnCycleCorner).setOnClickListener {
            AppearanceManager.setCornerRadius(nextIn(CornerStyle.VALUES, CornerStyle.current()))
            recreate()
        }
        findViewById<View>(R.id.btnCycleSpacing).setOnClickListener {
            AppearanceManager.setTextLineSpacing(nextIn(TextLineSpacing.VALUES, TextLineSpacing.current()))
            recreate()
        }
        findViewById<View>(R.id.btnResetDefaults).setOnClickListener {
            AppearanceManager.setTheme(ColorScheme.THEME_DEFAULT)
            AppearanceManager.setUiStyle(UiStyle.DEFAULT)
            AppearanceManager.setColorMode(ColorMode.DEFAULT)
            AppearanceManager.setGlassComponents(GlassStyle.DEFAULT)
            AppearanceManager.setGlassPreset(GlassPreset.DEFAULT)
            AppearanceManager.setCardStroke(CardStrokeStyle.DEFAULT)
            AppearanceManager.setCornerRadius(CornerStyle.DEFAULT)
            AppearanceManager.setTextLineSpacing(TextLineSpacing.DEFAULT)
            BiliTerminal.context = BiliTerminal.getFitDisplayContext(applicationContext)
            ColorMode.applyGlobal()
            recreate()
        }
        findViewById<View>(R.id.btnExportSample).setOnClickListener {
            val out = exportSnapshotJson()
            MsgUtil.showMsg("已导出：${out.name}")
        }
        findViewById<View>(R.id.sampleDialogBtn).setOnClickListener {
            TerminalDialog.confirm(
                this,
                "弹窗主题样本",
                "核对 colorSurface / colorOnSurface / colorError 与按钮整行宽度。",
                "危险操作",
                "取消",
                true
            ) {}.show()
        }
    }

    private fun setupSegmentedBar() {
        val bar = findViewById<LinearLayout>(R.id.showcaseSegmentedBar)
        val items = listOf<TextView>(
            findViewById(R.id.segItem1),
            findViewById(R.id.segItem2),
            findViewById(R.id.segItem3)
        )
        SegmentedBarStyle.applyTrack(bar)
        fun refresh() {
            items.forEachIndexed { idx, tv -> SegmentedBarStyle.applyItem(tv, idx == selectedSegIndex) }
        }
        items.forEachIndexed { idx, tv ->
            tv.setOnClickListener {
                selectedSegIndex = idx
                refresh()
            }
        }
        refresh()
    }

    private fun mountRealComponents() {
        val host = findViewById<ViewGroup>(R.id.realComponentHost)
        val inflater = LayoutInflater.from(this)

        // 1. 生产设置开关卡：选中 / 未选 / 禁用 三态
        val switchSpecs = listOf(
            Triple("开关样本（选中态）", "核对 MaterialSwitch vs SwitchMaterial 与描边圆角", Pair(true, true)),
            Triple("开关样本（未选态）", "核对未选中轨道色与层级明暗", Pair(false, true)),
            Triple("开关样本（禁用态）", "核对不可交互态文字与控件辨识度", Pair(true, false))
        )
        switchSpecs.forEachIndexed { idx, (title, desc, state) ->
            val card = inflater.inflate(R.layout.cell_setting_switch, host, false) as MaterialCardView
            ClassicSwitchFactory.applyTo(card)
            val sw = card.findViewById<SwitchCompat>(R.id.setting_switch)
            sw.text = title
            sw.isChecked = state.first
            sw.isEnabled = state.second
            card.findViewById<TextView>(R.id.setting_switch_desc).text = desc
            if (idx == 0) {
                switchCheckedCard = card
                switchCheckedView = sw
            }
            host.addView(card)
        }

        // 2. 生产设置单选行
        val choose = inflater.inflate(R.layout.cell_setting_list_choose, host, false) as MaterialCardView
        choose.findViewById<TextView>(R.id.setting_list_choose_name).text = "设置选择行样本"
        choose.findViewById<TextView>(R.id.setting_list_choose_value).text =
            "${UiStyle.current()} / ${CardStrokeStyle.current()} / ${TextLineSpacing.current()}"
        choose.findViewById<TextView>(R.id.setting_list_choose_desc).text =
            "两行说明样本：核对紧凑行距 0.92 倍与圆角描边在实际设置卡片上的生效结果。"
        listChooseCard = choose
        host.addView(choose)

        // 3. 生产视频卡片（按当前 CardStyle 走 VideoCardLayouts.inflateCard）
        val videoCard = VideoCardLayouts.inflateCard(inflater, host, attachToRoot = false)
        videoCard.findViewById<TextView>(R.id.text_title)?.text =
            "固定离线视频标题样本：用于核对不同风格与卡片布局下的截断、行距与字号"
        videoCard.findViewById<TextView>(R.id.text_viewcount)?.text = "12.3万"
        videoCard.findViewById<TextView>(R.id.text_upname)?.text = "离线测试UP主"
        videoCard.findViewById<TextView>(R.id.text_duration)?.apply {
            text = "04:32"
            visibility = View.VISIBLE
        }
        host.addView(videoCard)

        // 4. 生产用户列表行（走 GlassStyle.applyCardBackground）
        val userRow = inflater.inflate(R.layout.cell_user_list, host, false)
        GlassStyle.applyCardBackground(userRow)
        userRow.findViewById<TextView>(R.id.userName)?.text = "离线用户样本"
        userRow.findViewById<TextView>(R.id.userDesc)?.text = "核对 cell_user_list 玻璃卡片与普通模式底色"
        host.addView(userRow)
    }

    private fun setupPlayerDarkSwatch() {
        val dark = ColorScheme.darkColors()
        val box = findViewById<View>(R.id.playerDarkSwatch)
        val label = findViewById<TextView>(R.id.playerDarkLabel)
        box.setBackgroundColor(dark.PLAYER_BG)
        label.setTextColor(dark.TEXT_PRIMARY)
    }

    private fun buildSampleJson(): JSONObject {
        val dm = resources.displayMetrics
        val cfg = resources.configuration
        val title = findViewById<TextView>(R.id.pageName)
        val primaryBtn = findViewById<MaterialButton>(R.id.samplePrimaryBtn)
        val perf = AppearancePerfStats.snapshot()
        val declaredTitlePx = TypedValue().let { tv ->
            if (theme.resolveAttribute(R.attr.reBiliTextSizePageTitle, tv, true) && tv.type == TypedValue.TYPE_DIMENSION) {
                tv.getDimension(dm)
            } else -1f
        }

        val json = JSONObject()
        json.put("api", Build.VERSION.SDK_INT)
        json.put("model", Build.MODEL)
        json.put("dpi", dm.densityDpi)
        json.put("density", dm.density)
        json.put("widthDp", cfg.screenWidthDp)
        json.put("heightDp", cfg.screenHeightDp)
        json.put("fontScale", cfg.fontScale)
        json.put("nightMask", cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        json.put("config", JSONObject().apply {
            put("scheme", ColorScheme.getCurrentThemeName())
            put("uiStyle", UiStyle.current())
            put("colorMode", ColorMode.current())
            put("glassEnabled", GlassStyle.isEnabled())
            put("glassPreset", GlassPreset.current())
            put("cardStroke", CardStrokeStyle.current())
            put("cornerRadius", CornerStyle.current())
            put("textLineSpacing", TextLineSpacing.current())
            put("videoCardStyle", CardStyle.current())
            put("appearanceVersion", AppearanceManager.version())
        })
        json.put("measured", JSONObject().apply {
            put("titleDeclaredPx", declaredTitlePx)
            put("titleActualPx", title.textSize)
            put("titleColor", title.currentTextColor)
            put("titleLineSpacing", title.lineSpacingMultiplier)
            put("primaryBtnRadiusPx", primaryBtn.cornerRadius)
            put("primaryBtnLineSpacing", primaryBtn.lineSpacingMultiplier)
            switchCheckedCard?.let { c ->
                put("switchCardRadiusPx", c.radius)
                put("switchCardStrokePx", c.strokeWidth)
                put("switchCardBgColor", c.cardBackgroundColor.defaultColor)
            }
            switchCheckedView?.let { sw ->
                put("switchWidgetClass", sw.javaClass.simpleName)
                put("switchChecked", sw.isChecked)
            }
            listChooseCard?.findViewById<TextView>(R.id.setting_list_choose_desc)?.let { desc ->
                put("bodyLineSpacing", desc.lineSpacingMultiplier)
            }
        })
        json.put("perfT04", JSONObject().apply {
            put("applyCalls", perf.applyCalls)
            put("skippedDefaultCalls", perf.skippedDefaultCalls)
            put("resolveTotalNs", perf.resolveTotalNs)
            put("traverseTotalNs", perf.traverseTotalNs)
            put("visitedViews", perf.visitedViews)
            put("hookedGroups", perf.hookedGroups)
            put("dynamicChildCallbacks", perf.dynamicChildCallbacks)
            put("replacedSwitches", perf.replacedSwitches)
            put("totalRuntimeNs", perf.totalRuntimeNs)
        })
        return json
    }

    private fun refreshMetricsView() {
        val data = buildSampleJson()
        val cfg = data.getJSONObject("config")
        val m = data.getJSONObject("measured")
        val p = data.getJSONObject("perfT04")
        val text = buildString {
            append("配置: ").append(cfg.getString("scheme")).append(" | ")
                .append(cfg.getString("uiStyle")).append(" | ")
                .append(cfg.getString("colorMode")).append(" | glass=")
                .append(if (cfg.getBoolean("glassEnabled")) cfg.getString("glassPreset") else "off")
                .append("\n覆盖: stroke=").append(cfg.getString("cardStroke"))
                .append(" corner=").append(cfg.getString("cornerRadius"))
                .append(" spacing=").append(cfg.getString("textLineSpacing"))
                .append("\n标题: 声明=").append(m.optDouble("titleDeclaredPx"))
                .append("px 实测=").append(m.optDouble("titleActualPx")).append("px")
                .append("\n卡片: 圆角=").append(m.optDouble("switchCardRadiusPx"))
                .append("px 描边=").append(m.optInt("switchCardStrokePx"))
                .append("px 开关=").append(m.optString("switchWidgetClass"))
                .append("\nT04探针: 遍历节点=").append(p.optLong("visitedViews"))
                .append(" 监听=").append(p.optLong("hookedGroups"))
                .append(" 换开关=").append(p.optLong("replacedSwitches"))
                .append(" 总耗时=").append(p.optLong("totalRuntimeNs") / 1000L).append("us")
        }
        findViewById<TextView>(R.id.metricsSummary).text = text
    }

    private fun exportSnapshotJson(): File {
        val dir = File(filesDir, "appearance-showcase")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "sample-${System.currentTimeMillis()}.json")
        file.writeText(buildSampleJson().toString(2), Charsets.UTF_8)
        return file
    }

    private fun <T> nextIn(list: List<T>, current: T): T {
        val idx = list.indexOf(current)
        return if (idx < 0 || idx + 1 >= list.size) list.first() else list[idx + 1]
    }
}
