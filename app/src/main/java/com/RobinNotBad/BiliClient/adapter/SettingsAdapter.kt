package com.RobinNotBad.BiliClient.adapter

import com.RobinNotBad.BiliClient.util.UiText

import com.RobinNotBad.BiliClient.activity.settings.SettingText
import com.RobinNotBad.BiliClient.activity.settings.SettingTargets

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.graphics.drawable.GradientDrawable
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ListChooseActivity
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.ui.appearance.ClassicSwitchFactory
import com.RobinNotBad.BiliClient.ui.appearance.StandardTypography
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.ui.appearance.ThemeTint
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.util.view.SettingsHighlight
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import androidx.appcompat.widget.SwitchCompat
import java.io.Serializable

internal fun inflateSettingSwitch(context: Context, parent: ViewGroup): View {
    val row = LayoutInflater.from(context).inflate(R.layout.cell_setting_switch, parent, false)
    if (UiStyle.current() == UiStyle.M3) {
        // 标题与说明各自已有 6dp 缩进，去掉外层重复留白，保留开关的最小触控高度。
        val content = row.findViewById<View>(R.id.setting_switch).parent as View
        content.setPaddingRelative(0, 0, 0, 0)
    } else {
        ClassicSwitchFactory.applyTo(row)
    }
    return row
}

class SettingsAdapter(
    val context: Context,
    val list: List<SettingSection>
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private var listChooseLauncher: ActivityResultLauncher<Intent>? = null
    var onSettingChanged: ((String, Boolean) -> Unit)? = null

    /**
     * 全局搜索命中的行（[RecyclerView.NO_POSITION] = 没有）。
     *
     * 只是「哪一行该高亮」的记号，绑到这一行时由 [SettingsHighlight] 播一次动画，
     * 播完自动还原，不需要再回来清它。滚动定位在
     * [com.RobinNotBad.BiliClient.activity.base.RefreshListActivity.scrollToHighlight]。
     */
    private var highlightPosition: Int = RecyclerView.NO_POSITION

    /** 标出全局搜索命中的那一行；已经绑上去的 view 要立即重绑才看得到高亮。 */
    fun highlight(position: Int) {
        if (position < 0 || position >= list.size) return
        highlightPosition = position
        notifyItemChanged(position)
    }

    fun setListChooseLauncher(launcher: ActivityResultLauncher<Intent>) {
        this.listChooseLauncher = launcher
    }

    // ---- 自定义单元格附加数据（通过 SettingSection.extra 传递）----
    class NavExtra(
        val iconRes: Int,
        val onClick: (View) -> Unit,
        val onLongClick: ((View) -> Boolean)? = null
    )

    class ButtonExtra(val onClick: (View) -> Unit)

    /**
     * switch 行的附加参数。
     *
     * 参数顺序刻意把 [onChange] 放最后：全仓既有调用都是尾随 lambda 写法
     * `SwitchExtra { … }`，lambda 绑定到最后一个参数，顺序一动就全部编译不过。
     *
     * [swatchColor]：名字左边的参考色（26.11.14）。非 0 才在开关文字左边画一颗圆角小方块，
     * 颜色就是这一项在播放页进度条上的颜色（与进度条标记用的类别色同值）。
     * 目前只有可选功能的类别标记页用到——那一页每一行就是一个类别，色块说明这条会画成什么色。
     */
    class SwitchExtra(
        val swatchColor: Int = 0,
        /**
         * 开关回显值的来源（26.12.17 云控）：不传则沿用 SharedPreferences 存档；
         * DASH 设置组传它来显示「本机值 → 云端默认值」合并后的实际生效值。
         * 放在 onChange 之前，尾随 lambda 仍绑定到最后的 onChange。
         */
        val readValue: (() -> Boolean)? = null,
        val onChange: (Boolean) -> Unit = { _ -> }
    ) {
        /** 开启前可选的确认步骤：只有明确确认才允许写入；取消不需要回滚。 */
        var confirmEnable: ((() -> Unit) -> Unit)? = null
    }

    class InputExtra(
        val save: (String) -> Unit,
        /** input_int 回显值来源（26.12.17 云控）：不传则读 SharedPreferences 存档。 */
        val readInt: (() -> Int)? = null
    )

    /**
     * pair_input 行的附加参数：一行里两个输入框，各自对应一个 int 键。
     *
     * 为什么合并成一行：原先「界面边距」是两个独立的 input_int（横向 / 纵向），
     * 两行只表达一件事（一个边距的 x / y），却要占两张卡片、手表上就是两屏高度；
     * 并成一行后标题只写一次、高度接近单行 switch。
     *
     * [save] 的第一个参数 which：0 = 第一个输入框，1 = 第二个。
     *
     * 为什么不在 Holder 里自己落盘：取值范围（0~? 的夹取）、两个键之间的联动、
     * 以及「要不要顺手刷新某个界面」的副作用都属于调用方的业务语义，
     * Holder 只负责把「哪个框、改成了什么文本」如实报上去；
     * 而且输入过程中文本可能是空的 / 半截数字（""、"1"），由调用方决定此时写不写。
     */
    class PairInputExtra(
        val firstKey: String,
        val secondKey: String,
        val firstDefault: Int,
        val secondDefault: Int,
        val save: (Int, String) -> Unit
    ) : Serializable {
        companion object {
            private const val serialVersionUID = 1L
        }
    }

    /**
     * triple_input 行的附加参数：一行里三个输入框，各自对应一个 int 键（反馈 #480 的「界面边距」）。
     *
     * 与 [PairInputExtra] 同一套口径：Holder 只报「哪个框、改成了什么文本」，取值范围校验与
     * 写盘交给 [save]；三个键来自 extra 而不是 SettingSection.id（id 只用于复用兜底比对）。
     */
    class TripleInputExtra(
        val firstKey: String,
        val secondKey: String,
        val thirdKey: String,
        val firstDefault: Int,
        val secondDefault: Int,
        val thirdDefault: Int,
        val save: (Int, String) -> Unit
    ) : Serializable {
        companion object {
            private const val serialVersionUID = 1L
        }
    }

    override fun getItemViewType(position: Int): Int {
        if (list.isEmpty() || position < 0 || position >= list.size) {
            return 0
        }
        val section = list[position]
        val type = Companion.typeMap[section.type]
        return type ?: 0
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        when (viewType) {
            TYPE_CHOOSE -> return ChooseHolder(
                LayoutInflater.from(this.context).inflate(R.layout.cell_setting_choose, parent, false)
            )
            TYPE_INPUT_INT, TYPE_INPUT_FLOAT, TYPE_INPUT_STRING -> return InputHolder(
                LayoutInflater.from(this.context).inflate(R.layout.cell_setting_input, parent, false)
            )
            TYPE_PAIR_INPUT -> return PairInputHolder(
                LayoutInflater.from(this.context).inflate(R.layout.cell_setting_pair_input, parent, false)
            )
            TYPE_TRIPLE_INPUT -> return TripleInputHolder(
                LayoutInflater.from(this.context).inflate(R.layout.cell_setting_triple_input, parent, false)
            )
            TYPE_LIST_CHOOSE -> return ListChooseHolder(
                LayoutInflater.from(this.context).inflate(R.layout.cell_setting_list_choose, parent, false)
            )
            TYPE_NAV -> return NavHolder(
                LayoutInflater.from(this.context).inflate(R.layout.cell_setting_nav, parent, false)
            )
            TYPE_BUTTON -> {
                val button = MaterialButton(this.context)
                // 与相邻的导航、开关等设置卡片同属主标签；保留按钮长文案自动收字。
                StandardTypography.applyRole(button, R.attr.reBiliTextSizeCardTitle)
                val lp = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                )
                val density = button.resources.displayMetrics.density
                lp.setMargins((6 * density).toInt(), (3 * density).toInt(), (6 * density).toInt(), (3 * density).toInt())
                button.layoutParams = lp
                return ButtonHolder(button)
            }
            TYPE_DIVIDER -> return DividerHolder(
                LayoutInflater.from(this.context).inflate(R.layout.cell_divider, parent, false)
            )
            TYPE_TITLE -> return TitleHolder(
                LayoutInflater.from(this.context).inflate(R.layout.cell_setting_title, parent, false)
            )
            TYPE_NOTE -> return NoteHolder(
                LayoutInflater.from(this.context).inflate(R.layout.cell_setting_note, parent, false)
            )
            else -> {
                return SwitchHolder(inflateSettingSwitch(context, parent))
            }
        }
    }

    @SuppressLint("SetTextI18n")
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (position < 0 || position >= list.size)
            return
        val settingSection = list[position]

        // 按 Holder 实际类型分派，不做盲转。
        // 之前是 `when (holder.itemViewType) { ... else -> holder as SwitchHolder }`：
        // 一旦 viewType 与 Holder 不同步（例如列表被 ConcatAdapter 包装后 viewType 被重映射，
        // 而 SettingsAdapter 的 viewType 是负数 -1/-2），就会抛
        // ClassCastException: NavHolder cannot be cast to SwitchHolder 并让设置页报错。
        when (holder) {
            is TitleHolder -> holder.bind(settingSection)
            is NoteHolder -> holder.bind(settingSection)
            is DividerHolder -> {}
            is ChooseHolder -> holder.bind(settingSection)
            is InputHolder -> holder.bind(settingSection)
            is PairInputHolder -> holder.bind(settingSection)
            is TripleInputHolder -> holder.bind(settingSection)
            is ListChooseHolder -> holder.bind(settingSection, position)
            is NavHolder -> holder.bind(settingSection)
            is ButtonHolder -> holder.bind(settingSection)
            is SwitchHolder -> {
                holder.adapter = this
                holder.bind(settingSection)
            }
            else -> {}
        }

        // 搜索命中的目标行：绑定时播一次主色高亮。非目标行也要调——复用过来的 itemView
        // 上可能还带着上一行的高亮样式，得在这里还回去。
        SettingsHighlight.bind(holder.itemView, position == highlightPosition)
    }

    override fun getItemCount(): Int {
        return if (list != null) list.size else 0
    }

    companion object {
        // viewType 全部取非负值：负数 viewType（原为 -1 分割线 / -2 标题）一旦被
        // ConcatAdapter 之类的包装 adapter 重映射就会错配 Holder，见 onBindViewHolder 注释
        const val TYPE_SWITCH = 0
        const val TYPE_CHOOSE = 1
        const val TYPE_INPUT_INT = 2
        const val TYPE_INPUT_FLOAT = 3
        const val TYPE_INPUT_STRING = 4
        const val TYPE_LIST_CHOOSE = 5
        const val TYPE_NAV = 6
        const val TYPE_BUTTON = 7
        const val TYPE_DIVIDER = 8
        const val TYPE_TITLE = 9

        /** 一段说明文字（灰色小字，不可点、不是分组标题）。26.11.15 起供播放器界面设置页的区首说明用。 */
        const val TYPE_NOTE = 10

        /** 一行两个输入框（pair_input）。合并的是「界面边距」那种 x / y 成对的设置，见 [PairInputExtra]。 */
        const val TYPE_PAIR_INPUT = 11

        /** 一行三个输入框（triple_input）：反馈 #480 的「界面边距」横向 / 上 / 下三格，见 [TripleInputExtra]。 */
        const val TYPE_TRIPLE_INPUT = 12

        /** list_choose 用 [ListChooseActivity] 选值时的请求码；承接结果的页面统一走 applyListChooseResult。 */
        const val REQUEST_CODE_LIST_CHOOSE = 1001

        /**
         * 「这一行当前不可用」时整行的透明度（[SettingSection.enabled] = false）。
         *
         * 0.45 与设置页既有的「不可点」观感一致：文字仍读得清，但一眼能看出点不动。
         */
        const val DISABLED_ALPHA = 0.45f

        val typeMap: Map<String, Int> = mapOf(
            "switch" to TYPE_SWITCH,
            "choose" to TYPE_CHOOSE,
            "input_int" to TYPE_INPUT_INT,
            "input_float" to TYPE_INPUT_FLOAT,
            "input_string" to TYPE_INPUT_STRING,
            "input_digits" to TYPE_INPUT_STRING,
            "list_choose" to TYPE_LIST_CHOOSE,
            "nav" to TYPE_NAV,
            "button" to TYPE_BUTTON,
            "divider" to TYPE_DIVIDER,
            "title" to TYPE_TITLE,
            "note" to TYPE_NOTE,
            "pair_input" to TYPE_PAIR_INPUT,
            "triple_input" to TYPE_TRIPLE_INPUT
        )
    }

    class NavHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val icon: ImageView = itemView.findViewById(R.id.nav_icon)
        val title: TextView = itemView.findViewById(R.id.nav_title)
        val desc: TextView = itemView.findViewById(R.id.nav_desc)

        init {
            if (UiStyle.isStrict()) {
                WearSettingRows.navigation(
                    itemView as MaterialCardView, icon, title, desc, itemView.findViewById(R.id.nav_arrow)
                )
            }
        }

        fun bind(settingSection: SettingSection) {
            val extra = settingSection.extra as? NavExtra ?: return
            val ctx = itemView.context
            // 统一按当前主题前景色着色（兼容 API 19+，且不污染原 Drawable 的 ConstantState），
            // 避免播放器按钮等原为视频遮罩设计的纯白图标或无亮色覆盖图标在浅色卡片上发白消失。
            val tintColor = ThemeAttrs.color(
                ctx,
                android.R.attr.colorForeground,
                ContextCompat.getColor(ctx, R.color.text_primary)
            )
            icon.setImageDrawable(ThemeTint.tinted(ctx, extra.iconRes, tintColor))
            title.text = SettingText.resolve(ctx, settingSection.name)
            desc.text = SettingText.resolve(ctx, settingSection.desc)
            itemView.setOnClickListener { extra.onClick(it) }
            itemView.setOnLongClickListener { extra.onLongClick?.invoke(it) ?: false }
        }
    }

    class ButtonHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val button: MaterialButton = itemView as MaterialButton

        fun bind(settingSection: SettingSection) {
            button.text = SettingText.resolve(itemView.context, settingSection.name)
            button.setOnClickListener { (settingSection.extra as? ButtonExtra)?.onClick?.invoke(it) }
        }
    }

    class SwitchHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val desc: TextView = itemView.findViewById(R.id.setting_switch_desc)
        val switchMaterial: SwitchCompat = itemView.findViewById(R.id.setting_switch)
        private val strict = UiStyle.isStrict()

        init {
            if (strict) WearSettingRows.toggle(itemView as MaterialCardView, switchMaterial as MaterialSwitch, desc)
        }
        private var settingSection: SettingSection? = null
        var adapter: SettingsAdapter? = null

        fun bind(settingSection: SettingSection) {
            this.settingSection = settingSection
            if (SettingText.resolve(itemView.context, settingSection.desc).isNullOrEmpty())
                desc.visibility = View.GONE
            else {
                desc.text = SettingText.resolve(itemView.context, settingSection.desc)
                desc.visibility = View.VISIBLE
            }
            switchMaterial.text = SettingText.resolve(itemView.context, settingSection.name)
            bindSwatch((settingSection.extra as? SwitchExtra)?.swatchColor ?: 0)
            // 禁用行（例如非大会员时的「每日自动领取大会员经验」）：整行灰掉、开关不可勾。
            // **只改展示，不碰存档值**——会员到期后开关仍保留原值，续费回来照常生效。
            // 每次 bind 两个分支都写一遍，避免 RecyclerView 复用把灰态带到别的行上。
            val rowEnabled = settingSection.enabled
            itemView.alpha = if (rowEnabled) 1f else SettingsAdapter.DISABLED_ALPHA
            switchMaterial.isEnabled = rowEnabled
            switchMaterial.setOnCheckedChangeListener(null)
            val extra = settingSection.extra as? SwitchExtra
            switchMaterial.isChecked = extra?.readValue?.invoke() ?: SharedPreferencesUtil.getBoolean(
                settingSection.id,
                settingSection.defaultValue.toBoolean()
            )
            if (strict) itemView.isActivated = switchMaterial.isChecked
            fun commit(isChecked: Boolean) {
                SharedPreferencesUtil.putBoolean(settingSection.id, isChecked)
                if (isChecked && settingSection.oppositeKey != null) {
                    SharedPreferencesUtil.putBoolean(settingSection.oppositeKey, false)
                }
                adapter?.onSettingChanged?.invoke(settingSection.id, isChecked)
                extra?.onChange?.invoke(isChecked)
            }
            switchMaterial.setOnCheckedChangeListener { _, isChecked ->
                val confirm = extra?.confirmEnable
                if (isChecked && confirm != null) {
                    // 控件先自行切换才会回调；立刻按原值回显，不写盘、不刷新主题。
                    bind(settingSection)
                    confirm {
                        commit(true)
                        // 弹窗期间视图可能已复用，不能改到别的开关。
                        if (this.settingSection === settingSection) bind(settingSection)
                    }
                } else {
                    if (strict) itemView.isActivated = isChecked
                    commit(isChecked)
                }
            }
        }

        /**
         * 画开关文字左边那颗参考色方块：圆角小方，颜色就是这一项在播放页进度条上的颜色。
         *
         * 用 [SwitchCompat] 自己的 compound drawable 实现，不动布局——开关文字本来就是
         * `switchMaterial.text`，色块只要贴在它左边即可。`color == 0` 时清掉 drawable 与内边距，
         * 免得绝大多数没有颜色概念的 switch 行凭空多出一段缩进。
         */
        private fun bindSwatch(color: Int) {
            val density = itemView.resources.displayMetrics.density
            if (color == 0) {
                switchMaterial.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
                switchMaterial.compoundDrawablePadding = 0
                return
            }
            val size = (10 * density).toInt()
            val drawable = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(color)
                cornerRadius = size / 3f
                setSize(size, size)
            }
            switchMaterial.setCompoundDrawablesRelativeWithIntrinsicBounds(drawable, null, null, null)
            switchMaterial.compoundDrawablePadding = (6 * density).toInt()
        }
    }

    class ChooseHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val chocola: RadioButton = itemView.findViewById(R.id.setting_choose_chocola)
        val vanilla: RadioButton = itemView.findViewById(R.id.setting_choose_vanilla)
        val name: TextView = itemView.findViewById(R.id.setting_choose_name)
        val desc: TextView = itemView.findViewById(R.id.setting_choose_desc)

        init {
            if (UiStyle.isStrict()) WearSettingRows.form(itemView as MaterialCardView, name, chocola, vanilla)
        }

        /** 当前这一次 bind 绑的是哪个键；监听器里据此跳过「别的行留下的旧监听器」触发。 */
        private var boundId: String? = null

        fun bind(settingSection: SettingSection) {
            if (SettingText.resolve(itemView.context, settingSection.desc).isNullOrEmpty())
                desc.visibility = View.GONE
            else {
                desc.text = SettingText.resolve(itemView.context, settingSection.desc)
                desc.visibility = View.VISIBLE
            }
            name.text = SettingText.resolve(itemView.context, settingSection.name)
            val strings = settingSection.extra as Array<String>
            chocola.text = SettingText.resolve(itemView.context, strings[0])
            vanilla.text = SettingText.resolve(itemView.context, strings[1])

            // RecyclerView 复用：上一行留下的监听器还挂在同一个 RadioButton 上，直接给
            // isChecked 赋值会触发它，把**上一行的键**写成这一行的值（跨键污染）。
            // 26.10.18 的 InputHolder 就是这个坑（滚到底把所有行写成最后一行），这里对齐
            // SwitchHolder.bind 的做法：先摘监听器、再回填界面、最后装本行监听器。
            chocola.setOnCheckedChangeListener(null)
            boundId = settingSection.id
            val value = SharedPreferencesUtil.getBoolean(
                settingSection.id,
                settingSection.defaultValue.toBoolean()
            )
            chocola.isChecked = value
            vanilla.isChecked = !value

            chocola.setOnCheckedChangeListener { _, isChecked ->
                // 兜底：万一还是被旧监听器串到了别的行，宁可本次不写，也不污染存档
                if (boundId != settingSection.id) return@setOnCheckedChangeListener
                SharedPreferencesUtil.putBoolean(settingSection.id, isChecked)
            }
        }
    }

    class InputHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val input: EditText = itemView.findViewById(R.id.setting_input_edittext)
        val name: TextView = itemView.findViewById(R.id.setting_input_name)
        val desc: TextView = itemView.findViewById(R.id.setting_input_desc)

        init {
            if (UiStyle.isStrict()) WearSettingRows.form(itemView as MaterialCardView, name, input)
        }

        /**
         * 当前绑定的设置项。`null` = 正在灌值（`setText` / 切 `inputType`），此时不写回。
         *
         * 26.10.18 修掉一处把值**写进别的键**的 bug：此前每个分支都 `addTextChangedListener`
         * 一个新监听器，旧的既不摘除、又闭包捕获了旧行，于是 RecyclerView 复用 holder 时
         * `setText` 会逐个触发全部历史监听器，把新行的值写进旧行的键。典型现象（用户报的）：
         * 首次进「内置播放器设置」时所有键都还是默认值，一路滚到底，弹幕字号 / 弹幕不透明度 /
         * 弹幕速度 / 字幕校准全被写成最后一行的 `17.0`，而「互动选项字体大小」又被前一行的
         * `1.0` 顶掉，看起来就是「自己会变成 17.0」。
         * 现在监听器只在 [init] 装一次，写回目标由 [boundSection] 决定。
         */
        private var boundSection: SettingSection? = null
        private val enterGuard = NumericSettingEnterGuard(input)

        private val watcher = object : TextWatcher {
            override fun beforeTextChanged(charSequence: CharSequence, i: Int, i1: Int, i2: Int) {}
            override fun onTextChanged(charSequence: CharSequence, i: Int, i1: Int, i2: Int) {}
            override fun afterTextChanged(editable: Editable) {
                val section = boundSection ?: return
                val text = editable.toString()
                val custom = section.extra as? InputExtra
                if (custom != null) {
                    custom.save(text)
                    return
                }
                try {
                    when (section.type) {
                        "input_int" -> SharedPreferencesUtil.putInt(section.id, text.toInt())
                        "input_float" -> SharedPreferencesUtil.putFloat(section.id, text.toFloat())
                        else -> SharedPreferencesUtil.putString(section.id, text)
                    }
                } catch (ignored: Exception) {
                }
            }
        }

        init {
            input.addTextChangedListener(watcher)
        }

        fun bind(settingSection: SettingSection) {
            if (SettingText.resolve(itemView.context, settingSection.desc).isNullOrEmpty())
                desc.visibility = View.GONE
            else {
                desc.text = SettingText.resolve(itemView.context, settingSection.desc)
                desc.visibility = View.VISIBLE
            }
            name.text = SettingText.resolve(itemView.context, settingSection.name)

            // 灌值与切 inputType 之前先摘掉绑定：否则 watcher 会把「显示出来的值」当用户输入落盘，
            // 首次进入就悄悄写满默认值（原本「不改就不写」的语义会被打破）。
            enterGuard.rebind()
            boundSection = null
            val text: String
            when (settingSection.type) {
                "input_int" -> {
                    input.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
                    text = ((settingSection.extra as? InputExtra)?.readInt?.invoke()
                        ?: SharedPreferencesUtil.getInt(
                            settingSection.id,
                            settingSection.defaultValue.toInt()
                        )).toString()
                }
                "input_float" -> {
                    input.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                    text = SharedPreferencesUtil.getFloat(
                        settingSection.id,
                        settingSection.defaultValue.toFloat()
                    ).toString()
                }
                "input_digits" -> {
                    // 纯数字串（如伪装页的退出暗号）：文本键盘上敲不出数字以外的字符，
                    // 也就不会出现「存了非法值但界面显示得像存了」
                    input.inputType = InputType.TYPE_CLASS_NUMBER
                    text = SharedPreferencesUtil.getString(settingSection.id, settingSection.defaultValue)
                }
                else -> {
                    input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    text = SharedPreferencesUtil.getString(settingSection.id, settingSection.defaultValue)
                }
            }
            input.setText(text)
            boundSection = settingSection
        }
    }

    /**
     * 一行两个输入框的 Holder。
     *
     * 与 [InputHolder] 对齐两点：
     * 1. 监听器只在 [init] 装一次，不在 bind 里反复 add（历史 bug：复用 holder 时旧监听器
     *    还挂着，setText 会逐个触发它们，把新行的值写进旧行的键）；
     * 2. 灌值前把 [boundSection] / [boundId] 置空，灌完再绑上——否则 setText 触发的
     *    回调会把「显示出来的当前值」当成用户输入报上去。
     *
     * 不落盘：取值范围校验、联动与副作用都交给 [PairInputExtra.save]，这里只报「哪个框、改成了什么」。
     */
    class PairInputHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val first: EditText = itemView.findViewById(R.id.setting_pair_first)
        val second: EditText = itemView.findViewById(R.id.setting_pair_second)
        val name: TextView = itemView.findViewById(R.id.setting_pair_name)
        val desc: TextView = itemView.findViewById(R.id.setting_pair_desc)

        init {
            if (UiStyle.isStrict()) WearSettingRows.form(itemView as MaterialCardView, name, first, second)
        }

        /** 当前绑定的设置项；`null` = 正在灌值，此时两个 watcher 都不上报。 */
        private var boundSection: SettingSection? = null
        private val enterGuards = listOf(first, second).map(::NumericSettingEnterGuard)

        /** 兜底（对齐 [ChooseHolder]）：万一被旧监听器串到别的行，宁可本次不报，也不写错键。 */
        private var boundId: String? = null

        private fun makeWatcher(which: Int) = object : TextWatcher {
            override fun beforeTextChanged(charSequence: CharSequence, i: Int, i1: Int, i2: Int) {}
            override fun onTextChanged(charSequence: CharSequence, i: Int, i1: Int, i2: Int) {}
            override fun afterTextChanged(editable: Editable) {
                val section = boundSection ?: return
                if (boundId != section.id) return
                val extra = section.extra as? PairInputExtra ?: return
                extra.save(which, editable.toString())
            }
        }

        private val firstWatcher = makeWatcher(0)
        private val secondWatcher = makeWatcher(1)

        init {
            first.addTextChangedListener(firstWatcher)
            second.addTextChangedListener(secondWatcher)
        }

        fun bind(settingSection: SettingSection) {
            if (SettingText.resolve(itemView.context, settingSection.desc).isNullOrEmpty())
                desc.visibility = View.GONE
            else {
                desc.text = SettingText.resolve(itemView.context, settingSection.desc)
                desc.visibility = View.VISIBLE
            }
            name.text = SettingText.resolve(itemView.context, settingSection.name)

            // 先摘绑定再灌值：setText 会触发 watcher，不能让「显示出来的值」被当成用户输入报上去。
            // 顺带把上一行彻底解绑——即使本行 extra 不合法，也不能再往上一行的键上写。
            enterGuards.forEach { it.rebind() }
            boundSection = null
            boundId = null

            val extra = settingSection.extra as? PairInputExtra ?: return
            // 两个键来自 extra 而不是 settingSection.id：一行管两个键，id 只用来做复用兜底比对。
            first.setText(SharedPreferencesUtil.getInt(extra.firstKey, extra.firstDefault).toString())
            second.setText(SharedPreferencesUtil.getInt(extra.secondKey, extra.secondDefault).toString())

            boundId = settingSection.id
            boundSection = settingSection
        }
    }

    /**
     * triple_input 行的 Holder：三个输入框各自绑一个 key，口径与 [PairInputHolder] 完全一致
     * （监听器只在 init 装一次；灌值前先解绑，免得把「显示出来的当前值」当成用户输入报上去）。
     */
    class TripleInputHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val first: EditText = itemView.findViewById(R.id.setting_triple_first)
        val second: EditText = itemView.findViewById(R.id.setting_triple_second)
        val third: EditText = itemView.findViewById(R.id.setting_triple_third)
        val name: TextView = itemView.findViewById(R.id.setting_triple_name)
        val desc: TextView = itemView.findViewById(R.id.setting_triple_desc)

        init {
            if (UiStyle.isStrict()) WearSettingRows.form(itemView as MaterialCardView, name, first, second, third)
        }

        /** 当前绑定的设置项；`null` = 正在灌值，此时三个 watcher 都不上报。 */
        private var boundSection: SettingSection? = null
        private val enterGuards = listOf(first, second, third).map(::NumericSettingEnterGuard)

        /** 兜底（对齐 [ChooseHolder]）：万一被旧监听器串到别的行，宁可本次不报，也不写错键。 */
        private var boundId: String? = null

        private fun makeWatcher(which: Int) = object : TextWatcher {
            override fun beforeTextChanged(charSequence: CharSequence, i: Int, i1: Int, i2: Int) {}
            override fun onTextChanged(charSequence: CharSequence, i: Int, i1: Int, i2: Int) {}
            override fun afterTextChanged(editable: Editable) {
                val section = boundSection ?: return
                if (boundId != section.id) return
                val extra = section.extra as? TripleInputExtra ?: return
                extra.save(which, editable.toString())
            }
        }

        private val firstWatcher = makeWatcher(0)
        private val secondWatcher = makeWatcher(1)
        private val thirdWatcher = makeWatcher(2)

        init {
            first.addTextChangedListener(firstWatcher)
            second.addTextChangedListener(secondWatcher)
            third.addTextChangedListener(thirdWatcher)
        }

        fun bind(settingSection: SettingSection) {
            if (SettingText.resolve(itemView.context, settingSection.desc).isNullOrEmpty())
                desc.visibility = View.GONE
            else {
                desc.text = SettingText.resolve(itemView.context, settingSection.desc)
                desc.visibility = View.VISIBLE
            }
            name.text = SettingText.resolve(itemView.context, settingSection.name)

            // 先摘绑定再灌值：setText 会触发 watcher，不能让「显示出来的值」被当成用户输入报上去。
            enterGuards.forEach { it.rebind() }
            boundSection = null
            boundId = null

            val extra = settingSection.extra as? TripleInputExtra ?: return
            first.setText(SharedPreferencesUtil.getInt(extra.firstKey, extra.firstDefault).toString())
            second.setText(SharedPreferencesUtil.getInt(extra.secondKey, extra.secondDefault).toString())
            third.setText(SharedPreferencesUtil.getInt(extra.thirdKey, extra.thirdDefault).toString())

            boundId = settingSection.id
            boundSection = settingSection
        }
    }

    class DividerHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView)

    class TitleHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val titleText: TextView = itemView.findViewById(R.id.setting_title_text)

        fun bind(settingSection: SettingSection) {
            titleText.text = SettingText.resolve(itemView.context, settingSection.name)
        }
    }

    /** 说明文字：用 description 而不是 name，方便和其它 Holder 一样把长句放进 desc 字段。 */
    class NoteHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val noteText: TextView = itemView as TextView

        fun bind(settingSection: SettingSection) {
            val text = SettingText.resolve(itemView.context, settingSection.desc)
            noteText.text = text
            noteText.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
    }

    class ListChooseHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val name: TextView = itemView.findViewById(R.id.setting_list_choose_name)
        val value: TextView = itemView.findViewById(R.id.setting_list_choose_value)
        val desc: TextView = itemView.findViewById(R.id.setting_list_choose_desc)

        init {
            if (UiStyle.isStrict()) WearSettingRows.choice(itemView as MaterialCardView, name, value)
        }

        class ListChooseExtra(
            var displayNames: List<String>,
            var actualValues: List<String>,
            var onSelect: ((String, String) -> Unit)? = null,
            /** 当前选中值的来源（26.12.17 云控）：不传则读 SharedPreferences 存档的字符串。 */
            var readValue: (() -> String)? = null,
            /** 选中值的写回方式（26.12.17 云控）：不传则写 SharedPreferences 字符串；DASH 清晰度写 Int。 */
            var saveValue: ((String) -> Unit)? = null
        ) : Serializable {
            companion object {
                private const val serialVersionUID = 1L
            }
        }

        @SuppressLint("SetTextI18n")
        fun bind(settingSection: SettingSection, position: Int) {
            if (SettingText.resolve(itemView.context, settingSection.desc).isNullOrEmpty())
                desc.visibility = View.GONE
            else {
                desc.text = SettingText.resolve(itemView.context, settingSection.desc)
                desc.visibility = View.VISIBLE
            }
            name.text = SettingText.resolve(itemView.context, settingSection.name)

            val extra = settingSection.extra as ListChooseExtra
            if (extra.displayNames != null && extra.actualValues != null) {
                val currentValue = extra.readValue?.invoke()
                    ?: SharedPreferencesUtil.getString(settingSection.id, settingSection.defaultValue)
                val currentIndex = extra.actualValues.indexOf(currentValue)
                if (currentIndex >= 0 && currentIndex < extra.displayNames.size) {
                    value.text = SettingText.resolve(itemView.context, extra.displayNames[currentIndex])
                } else {
                    value.text = UiText.of("点击选择")
                }

                itemView.setOnClickListener {
                    if (it.context is ComponentActivity) {
                        val activity = it.context as ComponentActivity
                        val intent = Intent(activity, ListChooseActivity::class.java)
                        intent.putExtra("title", SettingText.resolve(itemView.context, settingSection.name))
                        intent.putExtra("items", ArrayList(extra.displayNames))
                        intent.putExtra("values", ArrayList(extra.actualValues))
                        intent.putExtra("selectedIndex", currentIndex)
                        intent.putExtra(SettingTargets.CHOICE_ID, settingSection.id)
                        intent.putExtra("position", position)
                        activity.startActivityForResult(intent, SettingsAdapter.REQUEST_CODE_LIST_CHOOSE)
                    }
                }
            }
        }
    }
}
