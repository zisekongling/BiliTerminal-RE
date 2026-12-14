package com.RobinNotBad.BiliClient.activity.disguise

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.CalculatorEngine
import com.RobinNotBad.BiliClient.util.DisguisePrefs
import com.RobinNotBad.BiliClient.util.DisguiseSilencer
import com.RobinNotBad.BiliClient.util.Logu

/**
 * 伪装成计算器（issue #22，双击顶栏触发，见 `BaseActivity.setupTopbarDoubleTapDisguise`）。
 *
 * <h3>两件事同时成立</h3>
 * 1. **它必须真的是个计算器**：老师/同学走近时看到的、甚至上手指的，都得是正常的加减乘除，
 *    所以求值走 [CalculatorEngine]（纯函数、有单测），不是随便回显；
 * 2. **它是退出伪装唯一的门**：输入配置里的数字暗号（[DisguisePrefs.code]，默认 1234）后按 `=`，
 *    才会 `finish()` 回到原来的页面；暗号不对就照常算给你看。
 *
 * <h3>为什么返回键只当清空</h3>
 * 手表上的返回键太容易顺手按。若它退出伪装，这层伪装就形同不存在（旁观者按一下就看到 B 站）。
 * 所以 `KEYCODE_BACK` 只当作 `C`（清空当前输入）。代价是**忘了暗号只能强杀应用**——
 * 这一点写在设置的说明文案里，改文案时别删。
 *
 * <h3>为什么不用 BaseActivity</h3>
 * 本页要长得完全不像哔哩终端：BaseActivity 会套主题、DPI 适配、圆角、教程触发、EventBus、
 * 顶栏手势……任何一项都可能把「这是 B 站客户端」暴露出来。所以直接用 [AppCompatActivity] +
 * 专用主题 `Theme.BiliClient.Disguise`（在清单里声明）。
 */
class CalculatorDisguiseActivity : AppCompatActivity() {

    private lateinit var display: TextView

    /** 每个键的原始字号（px）。缩放系数每次都乘在它上面，重复调用不会累积。 */
    private val baseTextSizes = HashMap<TextView, Float>()

    /** 当前输入的表达式（同时就是"暗号"的比对对象）。 */
    private var expression: String = ""

    /** 已经按过 `=` 之后的展示状态；此时再按数字应当开新表达式，而不是接在后面。 */
    private var showingResult = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_disguise_calculator)

        display = findViewById(R.id.disguise_display)
        bindKeypad(findViewById(R.id.disguise_keypad))
        applyDisguiseRoundPadding(findViewById(R.id.disguise_root))
        fitTextSizes()
        render()

        // 静音 + 隐藏通知（设置里可关）。放在布局之后：真出异常时页面没建起来，
        // 但 onDestroy 照样会跑，音量不会卡在 0
        DisguiseSilencer.enter(this)
    }

    /** 退出伪装（暗号命中 / 被系统回收）时把音量还原回去；配置变更（旋转）不算退出。 */
    override fun onDestroy() {
        super.onDestroy()
        if (!isChangingConfigurations) DisguiseSilencer.exit(this)
    }

    /**
     * 按键分发：每个键的 `android:tag` 就是它的输入字符（见布局注释）。
     *
     * 用 tag 而不是给每个键各写一个 `setOnClickListener`：少一堆样板，加键时只改布局。
     */
    private fun bindKeypad(keypad: ViewGroup) {
        for (index in 0 until keypad.childCount) {
            val row = keypad.getChildAt(index) as? ViewGroup ?: continue
            for (keyIndex in 0 until row.childCount) {
                val key = row.getChildAt(keyIndex)
                val tag = key.tag as? String ?: continue
                key.setOnClickListener { onKey(tag) }
            }
        }
    }

    @SuppressLint("SetTextI18n")
    private fun onKey(key: String) {
        when (key) {
            "C" -> {
                expression = ""
                showingResult = false
            }

            "⌫" -> {
                if (showingResult) {
                    expression = ""
                    showingResult = false
                } else if (expression.isNotEmpty()) {
                    expression = expression.substring(0, expression.length - 1)
                }
            }

            "=" -> {
                // 暗号判定放在求值之前：暗号本身就是纯数字，先算的话等于把它原样显示在屏幕上
                if (DisguisePrefs.matchesSecret(expression, DisguisePrefs.code())) {
                    Logu.d("disguise", "暗号命中，退出伪装")
                    finish()
                    return
                }
                expression = CalculatorEngine.evaluate(expression)
                showingResult = true
            }

            "+", "-", "×", "÷" -> {
                if (showingResult) {
                    // 用上次结果继续算（计算器习惯）；此时展示的已经是数字
                    showingResult = false
                }
                if (expression.isEmpty()) return // 以运算符开头没有意义
                if (expression.last() in "+-×÷") {
                    // × ÷ 后面接负号要**追加**（`5×-2` = 乘一个负数），其余情况替换前一个运算符
                    val negateAfterMulDiv = key == "-" && expression.last() in "×÷"
                    if (!negateAfterMulDiv) expression = expression.dropLast(1)
                }
                expression += key
            }

            "." -> {
                if (showingResult) {
                    expression = ""
                    showingResult = false
                }
                val current = expression.takeLastWhile { it.isDigit() || it == '.' }
                if (current.contains('.')) return // 一个数里只能有一个小数点
                expression += if (current.isEmpty()) "0." else "."
            }

            else -> {
                // 只接受单个数字字符：按键的 tag 就是它的输入，未知 tag 不能静默拼进表达式
                // （拼进去的结果是"算出一个看不出哪来的数"，比不响应更糟）
                if (key.length != 1 || !key[0].isDigit()) return
                if (showingResult) {
                    expression = ""
                    showingResult = false
                }
                expression += key
            }
        }
        render()
    }

    private fun render() {
        display.text = expression.ifEmpty { "0" }
    }

    /** 返回键当作 `C`：**绝不能**让它退出本页（见类注释）。 */
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        expression = ""
        showingResult = false
        render()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            onBackPressed()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * 让字号跟着实际可用高度走（反馈 #329「按钮过小且数字被遮挡」）。
     *
     * 布局是按 weight 死比例切的，而手表屏从 200dp 到 400dp 都有：小屏上每行只剩 ~33dp，
     * 19sp 的字会顶出按键、被裁掉一截。系数由 [CalculatorTextScale] 算，这里只负责在键盘
     * 尺寸变化时套用它。
     */
    private fun fitTextSizes() {
        val keypad = findViewById<ViewGroup>(R.id.disguise_keypad)
        keypad.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (isFinishing || isDestroyed) return@addOnLayoutChangeListener
            if (bottom - top == oldBottom - oldTop) return@addOnLayoutChangeListener
            applyTextScale(keypad)
        }
        keypad.post { applyTextScale(keypad) }
    }

    /** 上一次真正套用的系数，避免每次布局都重算重设一遍。 */
    private var appliedTextScale = 1f

    /**
     * 按键盘当前高度套用字号系数。
     *
     * 系数本身由 [CalculatorTextScale] 算（那边可单测）；这里只负责取尺寸、缓存原始字号、
     * 递归套到每个键上。
     */
    private fun applyTextScale(keypad: ViewGroup) {
        if (isFinishing || isDestroyed) return
        // 行数直接读布局：写死常量的话，布局加一行就会静默按错误的行高算系数
        val rowCount = keypad.childCount
        if (rowCount <= 0) return
        val rowHeightPx = keypad.height / rowCount.toFloat()
        if (rowHeightPx <= 0f) return
        val pxPerSp = resources.displayMetrics.scaledDensity
        if (pxPerSp <= 0f) return
        val scale = CalculatorTextScale.fit(rowHeightPx, pxPerSp)
        // 系数没变就不重套；变回 1 时也要套一遍——乘的是原始字号，所以这一步是还原
        if (scale == appliedTextScale) return
        appliedTextScale = scale
        applyScaleTo(display, scale)
        scaleTextSize(keypad, scale)
    }

    private fun scaleTextSize(group: ViewGroup, scale: Float) {
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            if (child is ViewGroup) {
                scaleTextSize(child, scale)
                continue
            }
            val text = child as? TextView ?: continue
            applyScaleTo(text, scale)
        }
    }

    /** 系数乘在原始字号上（不是当前字号），所以反复调用不会累积，缩完也能还原。 */
    private fun applyScaleTo(text: TextView, scale: Float) {
        val base = baseTextSizes.getOrPut(text) { text.textSize }
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, base * scale)
    }
}
