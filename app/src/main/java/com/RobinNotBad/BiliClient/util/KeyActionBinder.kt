package com.RobinNotBad.BiliClient.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView

import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.activity.base.RefreshMainActivity
import com.RobinNotBad.BiliClient.activity.disguise.DisguiseLauncher
import com.RobinNotBad.BiliClient.activity.search.SearchActivity
import com.RobinNotBad.BiliClient.activity.user.MySpaceActivity
import com.RobinNotBad.BiliClient.activity.user.MySpaceMenu

/**
 * 联动按键的绑定表：**纯逻辑**，不碰 Context / 不碰偏好，全部可 JVM 单测。
 *
 * <h3>存储格式</h3>
 * `"键码:动作;键码:动作"`，键码是十进制的 [KeyEvent.getKeyCode]，动作是 [ACTIONS] 里的固定 id
 * （存 id、不存显示名：改文案不会让老绑定失效）。
 *
 * <h3>为什么解析必须容错</h3>
 * 这份字符串是用户偏好里的一个普通字符串，会被人手改、被旧版本写过、被同步/备份工具弄坏。
 * 解析结果直接喂给**每一个按键事件**（`BaseActivity.dispatchKeyEvent`），所以这里一条都不许抛：
 * 坏片段丢掉就行，剩下的照常生效——比整表作废友好，也比抛异常崩掉强。
 *
 * <h3>顺序与重复</h3>
 * 用 [LinkedHashMap]：设置页列表顺序 = 字符串里的顺序。同一个键码出现两次时**后写覆盖**
 * （[Map.put] 语义，位置留在首次出现处）。
 */
internal object KeyBindingMap {

    const val ACTION_BACK = "back"
    const val ACTION_MENU = "menu"
    const val ACTION_EXIT = "exit"
    const val ACTION_DISGUISE = "disguise"
    const val ACTION_SEARCH = "search"
    const val ACTION_MINE = "mine"
    const val ACTION_FAVORITE = "favorite"
    const val ACTION_HISTORY = "history"
    const val ACTION_WATCHING = "watching"
    const val ACTION_TOP = "top"
    const val ACTION_REFRESH = "refresh"

    /** 全部可用动作 id；顺序即设置页里的显示顺序。文案见 R.string.key_action_*。 */
    val ACTIONS: List<String> = listOf(
        ACTION_BACK,
        ACTION_MENU,
        ACTION_EXIT,
        ACTION_DISGUISE,
        ACTION_SEARCH,
        ACTION_MINE,
        ACTION_FAVORITE,
        ACTION_HISTORY,
        ACTION_WATCHING,
        ACTION_TOP,
        ACTION_REFRESH
    )

    private val ACTION_SET: Set<String> = ACTIONS.toSet()

    /**
     * 解析绑定表。null / 空串 / 全是坏片段都返回空表，绝不抛异常。
     *
     * 单条片段的判据：只认 `键码:动作` 恰好两段；键码必须解析成正整数（0 与负数丢弃——
     * [KeyEvent.KEYCODE_UNKNOWN] 是 0，绑它没有意义）；动作必须在 [ACTIONS] 里。
     */
    fun parse(raw: String?): LinkedHashMap<Int, String> {
        val map = LinkedHashMap<Int, String>()
        if (raw.isNullOrEmpty()) return map
        for (fragment in raw.split(';')) {
            val text = fragment.trim()
            if (text.isEmpty()) continue
            val colon = text.indexOf(':')
            // 冒号在首位（":back"）或在末尾（"12:"）都算坏片段
            if (colon <= 0 || colon == text.length - 1) continue
            // 多一个冒号（"12:back:x"）同样算坏，整条丢掉，不做猜测性截断
            if (text.indexOf(':', colon + 1) >= 0) continue
            val keyCode = text.substring(0, colon).trim().toIntOrNull() ?: continue
            if (keyCode <= 0) continue
            val action = text.substring(colon + 1).trim()
            if (action !in ACTION_SET) continue
            map[keyCode] = action
        }
        return map
    }

    /** 序列化为存储字符串；空表返回空串。坏项顺手跳过，不与 [parse] 打架。 */
    fun serialize(map: Map<Int, String>): String {
        val builder = StringBuilder()
        for ((keyCode, action) in map) {
            if (keyCode <= 0 || action !in ACTION_SET) continue
            if (builder.isNotEmpty()) builder.append(';')
            builder.append(keyCode).append(':').append(action)
        }
        return builder.toString()
    }

    /**
     * 返回**新表**：同一个键码覆盖成新动作，其它项保持原顺序。原表不被修改。
     *
     * 顺带过滤原表里的坏项（键码 <= 0 或动作不在白名单），与 [serialize] 口径一致。
     */
    fun withBinding(map: Map<Int, String>, keyCode: Int, action: String): LinkedHashMap<Int, String> {
        val next = LinkedHashMap<Int, String>(map.size + 1)
        for ((key, value) in map) {
            if (key <= 0 || value !in ACTION_SET) continue
            next[key] = value
        }
        if (keyCode > 0 && action in ACTION_SET) next[keyCode] = action
        return next
    }

    /** 返回**新表**：去掉该键的绑定；本来没有就原样复制。原表不被修改。 */
    fun withoutBinding(map: Map<Int, String>, keyCode: Int): LinkedHashMap<Int, String> {
        val next = LinkedHashMap<Int, String>(map.size)
        for ((key, value) in map) {
            if (key == keyCode) continue
            if (key <= 0 || value !in ACTION_SET) continue
            next[key] = value
        }
        return next
    }
}

/**
 * 联动按键的执行侧（设置项见 [SettingsKeys.KEY_BINDING_ENABLE] / [SettingsKeys.KEY_BINDING_MAP]）。
 *
 * <h3>语义</h3>
 * 用户在设置页把某个实体键绑到一个动作上；**软件在前台**时按这个键就执行动作，并把按键原本的
 * 作用吃掉（音量键不改音量、菜单键不关页面）。总开关关着、或该键没有绑定时，[handle] 返回
 * false，事件原样走原来的路径——行为与没有这个功能时完全一致。
 *
 * <h3>挂点只有一处</h3>
 * [com.RobinNotBad.BiliClient.activity.base.BaseActivity.dispatchKeyEvent]。放在 `super` 之前是必须的：
 * `super` 会把事件交给视图树，音量键在那之前就被系统消费掉了，晚一步就永远吃不到。
 * 不需要任何 Service / 后台监听——软件不在前台时根本收不到按键。
 *
 * <h3>异常策略</h3>
 * 每个动作独立 try/catch（[perform]）；按键路径上再兜一层（[handle]）。动作抛异常只记日志，
 * 但**仍然吞掉按键**：这个键确实已绑定，放行会让它同时又干一遍原来的事。
 */
object KeyActionBinder {

    private const val TAG = "联动按键"

    /** 视图树遍历深度上限。手表上层次不深，限一下免得翻到离屏子树里去。 */
    private const val MAX_VIEW_DEPTH = 24

    /**
     * 合成下拉手势的目标距离（dp）。
     *
     * SwipeRefreshLayout 的触发判据是累计位移 > 64dp（`mTotalDragDistance`），而累计位移是
     * 手指位移乘 [SwipeRefreshLayout] 内部的 DRAG_RATE = 0.5，所以手指要拉过 128dp 才会触发；
     * 这里取 260dp 留足余量。
     */
    private const val PULL_DISTANCE_DP = 260f

    /** 合成手势分几步走完：一次给到位容易被当成跳变，分步更接近真手指。 */
    private const val PULL_STEPS = 6

    /** 缓存的上一次原始字符串与解析结果（按键路径每帧都可能读，不能每次都重新解析）。 */
    @Volatile
    private var cachedRaw: String? = null

    @Volatile
    private var cachedBindings: Map<Int, String> = emptyMap()

    /** 总开关；读不到偏好（早期启动阶段）按「关」处理，等价于功能不存在。 */
    fun isEnabled(): Boolean = try {
        SharedPreferencesUtil.getBoolean(SettingsKeys.KEY_BINDING_ENABLE, false)
    } catch (t: Throwable) {
        false
    }

    /** 当前绑定表（带缓存，偏好里的字符串没变就不重新解析）。 */
    fun bindings(): Map<Int, String> {
        val raw = try {
            SharedPreferencesUtil.getString(SettingsKeys.KEY_BINDING_MAP, "")
        } catch (t: Throwable) {
            null
        }
        if (raw == cachedRaw) return cachedBindings
        val parsed: Map<Int, String> = KeyBindingMap.parse(raw)
        cachedRaw = raw
        cachedBindings = parsed
        return parsed
    }

    /** 落盘绑定表并让缓存失效（设置页改完立刻生效靠这一步）。 */
    fun saveBindings(map: Map<Int, String>) {
        try {
            SharedPreferencesUtil.putString(SettingsKeys.KEY_BINDING_MAP, KeyBindingMap.serialize(map))
        } finally {
            invalidateCache()
        }
    }

    /** 丢弃缓存：偏好被别处改写（例如恢复备份）后调用。 */
    fun invalidateCache() {
        cachedRaw = null
        cachedBindings = emptyMap()
    }

    /**
     * 处理一个按键事件。返回 true 表示**已经吃掉**，调用方应直接 return true 不再往下传。
     *
     * 判据顺序：开关关 → false；该键没绑定 → false；按下（repeatCount 0）→ 执行动作并吞；
     * 长按的重复按下（repeatCount > 0）→ **只吞不重复执行**；抬起 → 吞；其它 action → false。
     *
     * 「抬起也吞」不是多余：只吞按下不吞抬起时，部分机型仍会把抬起交给系统，音量键会出现
     * 「按一下跳两格」这类残留行为。
     */
    fun handle(activity: Activity, keyCode: Int, event: KeyEvent): Boolean {
        if (!isEnabled()) return false
        val action = bindings()[keyCode] ?: return false
        return try {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    // 长按会连续下发 ACTION_DOWN（repeatCount 递增）：只吞，不重复执行
                    if (event.repeatCount == 0) perform(activity, action)
                    true
                }

                KeyEvent.ACTION_UP -> true
                else -> false
            }
        } catch (t: Throwable) {
            Logu.e(TAG, "处理按键 " + keyCode + " 失败：" + t.message)
            true
        }
    }

    /**
     * 只要「这个键被按下」这一个事件的入口，供长按菜单键那类自带手势的页面复用
     * （播放页由 lead 单独挂点，这里先备好，不依赖 [KeyEvent]）。
     *
     * @return true 表示已绑定并已执行（调用方应吞掉这次触发）
     */
    fun handleShortcut(activity: Activity, keyCode: Int): Boolean {
        if (!isEnabled()) return false
        val action = bindings()[keyCode] ?: return false
        try {
            perform(activity, action)
        } catch (t: Throwable) {
            Logu.e(TAG, "处理快捷键 " + keyCode + " 失败：" + t.message)
        }
        return true
    }

    /** 执行一个动作。未知 id 什么都不做；任何异常只记日志，不外抛。 */
    fun perform(activity: Activity, action: String) {
        try {
            when (action) {
                KeyBindingMap.ACTION_BACK -> activity.onBackPressed()
                KeyBindingMap.ACTION_MENU -> openMenu(activity)
                KeyBindingMap.ACTION_EXIT -> exitApp(activity)
                KeyBindingMap.ACTION_DISGUISE -> DisguiseLauncher.launch(activity)
                KeyBindingMap.ACTION_SEARCH ->
                    activity.startActivity(Intent(activity, SearchActivity::class.java))

                KeyBindingMap.ACTION_MINE ->
                    activity.startActivity(Intent(activity, MySpaceActivity::class.java))

                // 收藏夹 / 历史记录 / 稍后再看走「我的」页面同一套入口，参数与图标不会被抄成两份
                KeyBindingMap.ACTION_FAVORITE -> MySpaceMenu.open(activity, "favorite", 0L)
                KeyBindingMap.ACTION_HISTORY -> MySpaceMenu.open(activity, "history", 0L)
                KeyBindingMap.ACTION_WATCHING -> MySpaceMenu.open(activity, "watch_later", 0L)
                KeyBindingMap.ACTION_TOP -> scrollToTop(activity)
                KeyBindingMap.ACTION_REFRESH -> refresh(activity)
            }
        } catch (t: Throwable) {
            // 按键动作一律不许把应用搞崩（启动页面被裁、后台启动限制等都可能抛）
            Logu.e(TAG, "执行动作 " + action + " 失败：" + t.message)
        }
    }

    /** 键码 → 显示名：认识的 10 个键走专用文案，其余显示「键码 N」。 */
    fun describeKey(context: Context, keyCode: Int): String = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP -> context.getString(R.string.key_name_volume_up)
        KeyEvent.KEYCODE_VOLUME_DOWN -> context.getString(R.string.key_name_volume_down)
        KeyEvent.KEYCODE_HEADSETHOOK -> context.getString(R.string.key_name_headset)
        KeyEvent.KEYCODE_MENU -> context.getString(R.string.key_name_menu)
        KeyEvent.KEYCODE_BACK -> context.getString(R.string.key_name_back)
        KeyEvent.KEYCODE_CAMERA -> context.getString(R.string.key_name_camera)
        KeyEvent.KEYCODE_F1 -> context.getString(R.string.key_name_f1)
        KeyEvent.KEYCODE_F2 -> context.getString(R.string.key_name_f2)
        KeyEvent.KEYCODE_F3 -> context.getString(R.string.key_name_f3)
        KeyEvent.KEYCODE_F4 -> context.getString(R.string.key_name_f4)
        else -> context.getString(R.string.key_binding_unknown_key, keyCode)
    }

    /** 动作 id → 显示名。未知 id 原样返回（正常路径不会出现，[KeyBindingMap.parse] 已过滤）。 */
    fun actionLabel(context: Context, action: String): String = when (action) {
        KeyBindingMap.ACTION_BACK -> context.getString(R.string.key_action_back)
        KeyBindingMap.ACTION_MENU -> context.getString(R.string.key_action_menu)
        KeyBindingMap.ACTION_EXIT -> context.getString(R.string.key_action_exit)
        KeyBindingMap.ACTION_DISGUISE -> context.getString(R.string.key_action_disguise)
        KeyBindingMap.ACTION_SEARCH -> context.getString(R.string.key_action_search)
        KeyBindingMap.ACTION_MINE -> context.getString(R.string.key_action_mine)
        KeyBindingMap.ACTION_FAVORITE -> context.getString(R.string.key_action_favorite)
        KeyBindingMap.ACTION_HISTORY -> context.getString(R.string.key_action_history)
        KeyBindingMap.ACTION_WATCHING -> context.getString(R.string.key_action_watching)
        KeyBindingMap.ACTION_TOP -> context.getString(R.string.key_action_top)
        KeyBindingMap.ACTION_REFRESH -> context.getString(R.string.key_action_refresh)
        else -> action
    }

    // ---------- 各动作的实现 ----------

    /**
     * 打开主菜单。主菜单是「一级页」的共同落点：菜单级的页面（[InstanceActivity]）自带
     * `menuClick`（带 from 参数与转场动画），直接复用；其它页面照顶栏长按的既有写法打开。
     */
    private fun openMenu(activity: Activity) {
        if (activity is InstanceActivity) {
            activity.menuClick.run()
            return
        }
        val intent = Intent(activity, MenuActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        activity.startActivity(intent)
    }

    /**
     * 退出软件：`finishAffinity()` 收掉整个任务栈，再杀掉本进程。
     *
     * 这里**不**去碰系统媒体音量：进程被杀之后再由启动流程兜底还原（`BiliTerminal` 启动时那一步），
     * 这条路径与「用户在最近任务里划掉应用」完全一样，不额外依赖播放器侧的静音还原逻辑。
     */
    private fun exitApp(activity: Activity) {
        activity.finishAffinity()
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /** 「返回顶部」：找页面里第一个竖直滚动容器，滚回顶端；找不到就什么都不做。 */
    private fun scrollToTop(activity: Activity) {
        val root = activity.window?.decorView ?: return
        val target = findView(root) { isVerticalScroller(it) } ?: return
        scrollToTopOf(target)
    }

    /**
     * 「刷新」。
     *
     * 仓库的两个列表基类（[RefreshListActivity] / [RefreshMainActivity]）都**没有**「立刻刷新」
     * 的公开方法：`setRefreshing(true)` 只负责转圈，不会回调监听器；监听器本身是
     * `SwipeRefreshLayout` 的私有字段，release 包开了 R8，反射读它不可靠。
     *
     * 所以这里只走公开 API：给页面的 SwipeRefreshLayout **合成一次下拉手势**，让它自己按正常
     * 流程触发既有监听器——刷新逻辑因此仍是页面自己的那一份，不重复实现。
     */
    private fun refresh(activity: Activity) {
        val layout = swipeHost(activity) ?: return
        pullToRefresh(layout)
    }

    /** 页面的下拉刷新容器：优先走两个基类的公开字段，其余页面退回视图树查找（含 Fragment 里的）。 */
    private fun swipeHost(activity: Activity): SwipeRefreshLayout? {
        val fromBase = try {
            when (activity) {
                is RefreshListActivity -> activity.swipeRefreshLayout
                is RefreshMainActivity -> activity.swipeRefreshLayout
                else -> null
            }
        } catch (t: Throwable) {
            // lateinit 还没赋值（onCreate 之前）等情况按「没有」处理
            null
        }
        if (fromBase != null) return fromBase
        val root = activity.window?.decorView ?: return null
        return findView(root) { it is SwipeRefreshLayout } as? SwipeRefreshLayout
    }

    /**
     * 合成一次下拉手势。
     *
     * 两个前置判据都不满足时**什么都不做**，而不是硬拉：
     * - `!isEnabled`：页面没装刷新监听（基类只在 `setOnRefreshListener` 里把 isEnabled 置 true）。
     *   硬拉会留下一个永远转下去的圈。
     * - 列表不在顶部：合成的下拉在列表中部会被列表当成一次普通的向上滚动，看着像「按刷新，
     *   内容莫名滚了一段」。这一次先把列表带回顶部，刷新的语义留给下一次按键。
     */
    private fun pullToRefresh(layout: SwipeRefreshLayout) {
        if (!layout.isEnabled || layout.isRefreshing) return
        if (layout.width <= 0 || layout.height <= 0) return
        val scroller = findView(layout) { isVerticalScroller(it) }
        if (scroller != null && scroller.canScrollVertically(-1)) {
            scrollToTopOf(scroller)
            return
        }
        val downTime = SystemClock.uptimeMillis()
        val density = layout.resources.displayMetrics.density
        val x = (layout.width / 2f).coerceAtLeast(1f)
        val startY = 1f
        val distance = PULL_DISTANCE_DP * density
        sendTouch(layout, downTime, downTime, MotionEvent.ACTION_DOWN, x, startY)
        for (step in 1..PULL_STEPS) {
            val y = startY + distance * step / PULL_STEPS
            sendTouch(layout, downTime, downTime + step * 16L, MotionEvent.ACTION_MOVE, x, y)
        }
        sendTouch(
            layout,
            downTime,
            downTime + (PULL_STEPS + 1) * 16L,
            MotionEvent.ACTION_UP,
            x,
            startY + distance
        )
    }

    /** 派发一个合成触摸事件；事件对象用完必须回收（MotionEvent 是池化的）。 */
    private fun sendTouch(
        target: View,
        downTime: Long,
        eventTime: Long,
        action: Int,
        x: Float,
        y: Float
    ) {
        val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0) ?: return
        try {
            target.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    /** 竖直方向的滚动容器：横向的 RecyclerView（筛选条、分组条之类）不算。 */
    private fun isVerticalScroller(view: View): Boolean = when (view) {
        is RecyclerView -> {
            val manager = view.layoutManager
            manager !is LinearLayoutManager || manager.orientation != RecyclerView.HORIZONTAL
        }

        is ScrollView, is NestedScrollView -> true
        else -> false
    }

    private fun scrollToTopOf(target: View) {
        when (target) {
            is RecyclerView -> {
                val manager = target.layoutManager
                if (manager != null && manager.itemCount > 0) target.smoothScrollToPosition(0)
            }

            is ScrollView -> target.smoothScrollTo(0, 0)
            is NestedScrollView -> target.smoothScrollTo(0, 0)
        }
    }

    /**
     * 广度优先找视图树里第一个满足条件的 View（不是深度优先：越靠近根越可能是页面主容器）。
     * 跳过不可见子树、限制深度与节点数，避免在复杂页面上白跑。
     */
    private fun findView(root: View, accept: (View) -> Boolean): View? {
        val queue = java.util.ArrayDeque<Pair<View, Int>>()
        queue.add(root to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_VISITED_NODES) {
            val (view, depth) = queue.poll() ?: break
            visited++
            if (accept(view)) return view
            if (depth >= MAX_VIEW_DEPTH || view !is ViewGroup) continue
            for (index in 0 until view.childCount) {
                val child = view.getChildAt(index) ?: continue
                if (child.visibility != View.VISIBLE) continue
                queue.add(child to (depth + 1))
            }
        }
        return null
    }

    /** 视图树遍历的节点上限（比深度更早生效的那道闸）。 */
    private const val MAX_VISITED_NODES = 400
}
