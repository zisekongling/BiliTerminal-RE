package com.RobinNotBad.BiliClient.activity.settings

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ListChooseActivity
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.util.KeyActionBinder
import com.RobinNotBad.BiliClient.util.KeyBindingMap
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog

import android.widget.CompoundButton

/**
 * 联动按键的绑定管理子页。
 *
 * <h3>流程</h3>
 * 点「添加按键」→ 进入捕获状态（[dispatchKeyEvent] 抢在一切之前吃掉按键）→ 按下实体键 →
 * 立刻打开 [ListChooseActivity] 选动作 → 选中后落盘、列表刷新。选动作这一步**在落盘之前**，
 * 所以中途退出（选动作页按返回）不会留下半截绑定。
 *
 * <h3>交互</h3>
 * - 点已绑定的一行：换动作（同样走 [ListChooseActivity]，带当前动作作为原位置）
 * - 长按已绑定的一行：确认解绑（[TerminalDialog.confirm]）
 * - 已经绑过的键：提示「这个键已经绑定过了」，不覆盖
 * - 返回键只用来取消捕获，不会被绑成「返回上一级」
 *
 * <h3>为什么捕获要覆写 dispatchKeyEvent</h3>
 * 捕获的按键必须吃掉：否则按音量键会改音量、按菜单键会让页面关掉。dispatchKeyEvent 是唯一
 * 早于视图树与窗口消费的那一层（理由同 [BaseActivity.dispatchKeyEvent] 的注释）。
 */
class KeyBindingActivity : BaseActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var addCard: View
    private lateinit var emptyTip: TextView
    private lateinit var captureHint: TextView

    /** 当前绑定表；每次改动都换成新表（[KeyBindingMap] 全是纯函数，不原地改）。 */
    private var bindingMap: LinkedHashMap<Int, String> = LinkedHashMap()

    /** 是否正处于「等用户按一个键」的捕获状态。 */
    private var capturing: Boolean = false

    /** 选动作页打开的键码（结果回来时靠它知道是给谁绑）。 */
    private var pendingKeyCode: Int = 0

    private val adapter = BindingAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_key_binding)
        setTopbarExit()
        setPageName(getString(R.string.pagename_key_binding))

        captureHint = findViewById(R.id.captureHint)
        emptyTip = findViewById(R.id.emptyTip)
        recyclerView = findViewById(R.id.recyclerView)
        addCard = findViewById(R.id.addCard)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter
        addCard.setOnClickListener { startCapture() }
        setUpEnableSwitch()

        // 进程被回收 / 转屏重建后把这两个状态接回来：否则用户在选动作页里选完，
        // 回来的新实例不知道是给哪个键绑的，选择会被静默丢掉。
        if (savedInstanceState != null) {
            pendingKeyCode = savedInstanceState.getInt(STATE_PENDING_KEY, 0)
            if (savedInstanceState.getBoolean(STATE_CAPTURING, false)) startCapture()
        }

        reload()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PENDING_KEY, pendingKeyCode)
        outState.putBoolean(STATE_CAPTURING, capturing)
    }

    override fun onPause() {
        // 页面不在前台时不再拦截按键（否则用户离开这个页面后第一个键会被白白吃掉）
        stopCapture()
        super.onPause()
    }

    // ---------- 总开关 ----------

    /**
     * 总开关（[SettingsKeys.KEY_BINDING_ENABLE]，默认关）。
     *
     * 关着时绑定表**不删**（用户随时能开回来），只是不再拦截按键；同时把「添加按键」置灰，
     * 免得用户在功能关着时白绑一堆键。
     */
    private fun setUpEnableSwitch() {
        // 经典样式会替换布局里的开关，两种实现共用 CompoundButton。
        val switch = findViewById<CompoundButton>(R.id.enableSwitch)
        switch.isChecked = KeyActionBinder.isEnabled()
        applyEnabled(switch.isChecked)
        switch.setOnCheckedChangeListener { _, checked ->
            SharedPreferencesUtil.putBoolean(SettingsKeys.KEY_BINDING_ENABLE, checked)
            applyEnabled(checked)
        }
    }

    private fun applyEnabled(enabled: Boolean) {
        addCard.isEnabled = enabled
        addCard.alpha = if (enabled) 1f else 0.5f
        if (!enabled) stopCapture()
    }

    // ---------- 按键捕获 ----------

    /**
     * 捕获状态下抢在 [BaseActivity.dispatchKeyEvent]（以及一切视图/系统消费）之前接管按键。
     *
     * 长按产生的重复 ACTION_DOWN（repeatCount > 0）一律吞掉但不重复处理；ACTION_UP 也吞掉，
     * 免得抬起事件再被系统按原意义走一遍（音量键会出现「按一下跳两格」那种残留）。
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!capturing) return super.dispatchKeyEvent(event)
        try {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0) onCaptured(event.keyCode)
                    return true
                }

                KeyEvent.ACTION_UP -> return true
            }
        } catch (t: Throwable) {
            Logu.e(TAG, "捕获按键失败：" + t.message)
        }
        return super.dispatchKeyEvent(event)
    }

    private fun startCapture() {
        // 总开关关着时不进捕获态（添加按键已置灰，这里再兜一层）
        if (!KeyActionBinder.isEnabled()) return
        capturing = true
        captureHint.visibility = View.VISIBLE
    }

    private fun stopCapture() {
        capturing = false
        captureHint.visibility = View.GONE
    }

    /** 捕获到一个按键。返回键只用来取消；已绑过的键不覆盖。 */
    private fun onCaptured(keyCode: Int) {
        stopCapture()
        if (keyCode == KeyEvent.KEYCODE_BACK) return
        // KEYCODE_UNKNOWN（0）绑了没有意义，且绑定表约定键码必须为正
        if (keyCode <= 0) return
        if (bindingMap.containsKey(keyCode)) {
            MsgUtil.showMsg(getString(R.string.key_binding_already_bound))
            return
        }
        chooseAction(keyCode)
    }

    // ---------- 选动作 / 解绑 ----------

    /** 打开动作选择页。复用仓库既有的 [ListChooseActivity]（title / items / values / position 那套参数）。 */
    private fun chooseAction(keyCode: Int) {
        val labels = ArrayList<String>()
        val values = ArrayList<String>()
        for (action in KeyBindingMap.ACTIONS) {
            labels.add(KeyActionBinder.actionLabel(this, action))
            values.add(action)
        }
        val current = bindingMap[keyCode]
        val position = if (current == null) 0 else values.indexOf(current).coerceAtLeast(0)
        pendingKeyCode = keyCode

        val intent = Intent(this, ListChooseActivity::class.java)
        intent.putExtra("title", getString(R.string.pagename_key_binding))
        intent.putExtra("items", labels)
        intent.putExtra("values", values)
        intent.putExtra("position", position)
        startActivityForResult(intent, REQUEST_CHOOSE_ACTION)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CHOOSE_ACTION) return
        val keyCode = pendingKeyCode
        pendingKeyCode = 0
        // 用户在选择页按了返回：什么都不落盘
        if (resultCode != RESULT_OK) return
        val action = data?.getStringExtra("value") ?: return
        if (keyCode <= 0 || action !in KeyBindingMap.ACTIONS) return
        bindingMap = KeyBindingMap.withBinding(bindingMap, keyCode, action)
        KeyActionBinder.saveBindings(bindingMap)
        reload()
    }

    /** 长按一行：确认后解绑。 */
    private fun confirmUnbind(keyCode: Int) {
        val action = bindingMap[keyCode] ?: return
        val message = KeyActionBinder.describeKey(this, keyCode) +
            " → " + KeyActionBinder.actionLabel(this, action)
        TerminalDialog.confirm(this, getString(R.string.key_binding_unbind_title), message) {
            bindingMap = KeyBindingMap.withoutBinding(bindingMap, keyCode)
            KeyActionBinder.saveBindings(bindingMap)
            reload()
        }.show()
    }

    // ---------- 列表 ----------

    /** 从偏好重新读一遍绑定表并刷新列表（[KeyActionBinder] 内部有缓存，改完保存就会失效）。 */
    private fun reload() {
        bindingMap = LinkedHashMap(KeyActionBinder.bindings())
        adapter.submit(bindingMap.keys.toList())
        val empty = bindingMap.isEmpty()
        emptyTip.visibility = if (empty) View.VISIBLE else View.GONE
        recyclerView.visibility = if (empty) View.GONE else View.VISIBLE
    }

    private inner class BindingAdapter : RecyclerView.Adapter<BindingHolder>() {

        private var keyCodes: List<Int> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Int>) {
            keyCodes = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BindingHolder =
            BindingHolder(LayoutInflater.from(parent.context).inflate(R.layout.cell_key_binding, parent, false))

        override fun onBindViewHolder(holder: BindingHolder, position: Int) {
            val keyCode = keyCodes[position]
            holder.keyName.text = KeyActionBinder.describeKey(holder.itemView.context, keyCode)
            holder.actionName.text =
                KeyActionBinder.actionLabel(holder.itemView.context, bindingMap[keyCode] ?: "")
            holder.itemView.setOnClickListener { chooseAction(keyCode) }
            holder.itemView.setOnLongClickListener {
                confirmUnbind(keyCode)
                true
            }
        }

        override fun getItemCount(): Int = keyCodes.size
    }

    /** 一行两个 TextView：左键名、右动作名。 */
    private class BindingHolder(view: View) : RecyclerView.ViewHolder(view) {
        val keyName: TextView = view.findViewById(R.id.keyBindingKey)
        val actionName: TextView = view.findViewById(R.id.keyBindingAction)
    }

    private companion object {
        private const val TAG = "联动按键"
        private const val REQUEST_CHOOSE_ACTION = 1208
        private const val STATE_PENDING_KEY = "pending_key_code"
        private const val STATE_CAPTURING = "capturing"
    }
}
