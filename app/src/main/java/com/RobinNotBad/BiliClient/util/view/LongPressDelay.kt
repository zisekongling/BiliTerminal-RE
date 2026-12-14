package com.RobinNotBad.BiliClient.util.view

import android.view.MotionEvent
import android.view.View

/**
 * 列表卡片「长按」的触发延时（反馈 #140）。
 *
 * 原先四处各写一个硬编码 200L：`VideoCardHolder.bindClick`、
 * `HistoryVideoCardAdapter`、`UserVideoAdapter`、`ArticleCardAdapter`。
 * 200ms 在手表上太短——滑列表时手指稍一停顿就会误触长按（弹出菜单、进入多选），
 * 用户往往还没看清就跳走了。统一放到这里，取值 [CARD_MS] = 600ms：
 *
 * - 落在建议区间 500–700ms 的中间，比系统 `ViewConfiguration.getLongPressTimeout()`
 *   （默认 500ms）略长一点，滑动误触基本消失，真长按仍然是「按住不到一秒」的手感。
 * - 只影响这四处卡片；播放器隐藏控件、快捷键等其它 `postDelayed` 与此无关，不要引用它。
 */
object LongPressDelay {
    /** 卡片长按触发延时（毫秒）。 */
    const val CARD_MS = 600L

    /**
     * 给列表条目挂上「点击走 [onClick]、按住 [CARD_MS] 后回调 [onLongPress]，且长按触发后不再补发点击」。
     *
     * <h3>为什么需要吞点击</h3>
     * 触摸监听对 `ACTION_DOWN` 返回 `false`——不吞事件，是为了让条目自己继续处理滚动/点击。
     * 代价是 `View.onTouchEvent` 照样会在 `ACTION_UP` 上补发一次 `performClick()`，于是同一次长按
     * 会走两条路：「按住 [CARD_MS] 后的长按回调」和「抬手时的点击」。长按弹了菜单、抬手又跳进详情页
     * 就是这么来的。所以长按回调一旦真的执行，就把标记立起来，让紧随其后的那次点击自己吞掉。
     * 口径与 `VideoCardHolder.bindClick` 里那套一致，只是抽到这里给不经过 `bindClick` 的条目复用。
     *
     * <h3>调用约定</h3>
     * - **点击回调由本函数装，调用方不要再自己 `setOnClickListener`**：闸门必须包住条目真正的点击
     *   监听，而编译用的 `android.jar` 里 `View` 只有 `setOnClickListener`、没有读出已有监听的公开
     *   方法，所以只能由调用方把点击逻辑传进来。[onClick] 传 `null` 时不装点击监听——
     *   `setOnClickListener` 会顺带把 View 设成 clickable，凭空多出一个点击热区。
     * - 走 `VideoCardHolder.bindClick` 的条目不需要本函数：把长按监听直接传给 `bindClick` 的第四个
     *   参数，那边自带同一套闸门（`HistoryVideoCardAdapter` 就是这么用的）。
     * - 每次绑定都重新调用：延时任务与标记都是本次绑定私有的，ViewHolder 复用时不会带到下一条。
     * - 触摸监听对 `ACTION_DOWN` / `ACTION_UP` 一律返回 `false`，滚动与点击照旧。
     */
    fun attachLongPress(view: View, onClick: (() -> Unit)?, onLongPress: () -> Unit) {
        // 本次绑定私有的状态：延时任务与「长按已经处理过这次触摸」标记
        var longPressRunnable: Runnable? = null
        var suppressClickAfterLongPress = false

        if (onClick != null) {
            view.setOnClickListener {
                if (suppressClickAfterLongPress) {
                    suppressClickAfterLongPress = false
                    return@setOnClickListener
                }
                onClick()
            }
        }

        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    // 新一次手势开始：上一次若没等到抬手 / 取消（窗口被抢焦点等），标记会一直留着，
                    // 表现为下一次真实点击被吞掉。这里清零，标记只在本手势内有效。
                    suppressClickAfterLongPress = false
                    longPressRunnable = Runnable {
                        // 标记必须在回调之前立起来：回调本身可能同步弹出菜单/切换选中态
                        suppressClickAfterLongPress = true
                        onLongPress()
                    }
                    v.postDelayed(longPressRunnable, CARD_MS)
                    false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    longPressRunnable?.let { v.removeCallbacks(it) }
                    longPressRunnable = null
                    // 长按立起的标记只该吞掉「同一次手势抬手时补发的那次点击」。
                    // 这次手势若没有补发点击（被滑动取消、或长按回调把事件接管了），标记要清掉，
                    // 否则会一直留到下一次真实点击上，表现为「长按之后点条目没反应」。
                    // post 让清理排在本次事件分发结束之后：既不提前清掉要吞的那次点击，又不污染后续点击。
                    if (suppressClickAfterLongPress) v.post { suppressClickAfterLongPress = false }
                    false
                }
                else -> false
            }
        }
    }
}
