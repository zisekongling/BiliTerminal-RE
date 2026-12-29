package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.annotation.Keep

import com.RobinNotBad.BiliClient.util.PerformanceManager
import com.RobinNotBad.BiliClient.util.SettingsKeys

/**
 * 支持表冠滚动的 `RecyclerView`。
 * 表冠判定与滚动逻辑见 [RotaryEncoderSupport]（三份重复实现已合并到那里）。
 *
 * 开关与灵敏度每次事件现读（26.10.17），理由同 [RotaryScrollView]。
 *
 * 覆写 `onGenericMotionEvent` 而不是用 `setOnGenericMotionListener`（26.11.07.1）：总开关关闭时
 * 走「系统优先、App 补位」那条路，需要先跑 `super` 看框架滚没滚，而监听器拿不到 `super`。
 * 框架的 `RecyclerView.onGenericMotionEvent` 滚完**仍然 return false**（只认 `AXIS_SCROLL`），
 * 所以「滚了却说自己没处理」必须靠滚动位置判断，否则事件会冒泡到 DecorView 兜底再滚一遍。
 */
class RotaryRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RoundRecyclerView(context, attrs, defStyleAttr) {

    init {
        setItemViewCacheSize(PerformanceManager.getRecyclerViewCacheSize())
    }

    // 长短评论混排时，默认的 FOCUS_AFTER_DESCENDANTS 会在每格表冠滚动后重新找子控件，
    // RecyclerView 为了让新焦点可见发起另一段动画，可能把正在读的评论又拉回去。
    // 仅评论阅读列表开启；普通列表及用户主动的焦点导航不改变。
    internal var preserveReadingPositionOnRotary = false

    /** 自动接续页面表冠焦点时只选容器，不让某个列表子控件触发自动滚动。 */
    internal fun requestPageReadingFocus(): Boolean {
        if (hasFocus()) return true
        val previous = descendantFocusability
        return try {
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            requestFocus()
        } finally {
            descendantFocusability = previous
        }
    }

    internal var canLoadNext: () -> Boolean = { false }
    internal var onRotaryEnd: (() -> Unit)? = null

    /** 分页是否可接续；外部输入策略可查询不满一屏、但还有下一页的列表。 */
    @Keep
    fun canRequestRotaryPage(): Boolean =
        onRotaryEnd != null && canLoadNext() && isShown && hasWindowFocus() && isLaidOut &&
            !isComputingLayout && !hasPendingAdapterUpdates() && !canScrollVertically(1) &&
            (adapter?.itemCount ?: 0) > 0 && layoutManager?.canScrollVertically() == true &&
            getGlobalVisibleRect(android.graphics.Rect())

    /** 已经到底时再往下转没有 onScrolled 回调。只让当前、稳定、有数据的列表补发请求。
     * 外部输入策略同样走这一入口，复用页面自己的分页防重/结束判断。
     */
    @Keep
    fun requestRotaryPage(dy: Int): Boolean {
        val load = onRotaryEnd ?: return false
        if (dy <= 0 || !canRequestRotaryPage()) return false
        load()
        return true
    }

    internal fun requestNextPage(dy: Int): Boolean = requestRotaryPage(dy)

    // 长短评论交替时，滚动条按当前可见行的平均高度估算偏移，会把一格算成反向滚动。
    // 只比较框架调用前后的差值，用实际消费的像素判断是否还需要补滚。
    private var consumedPixels = 0

    override fun onScrolled(dx: Int, dy: Int) {
        super.onScrolled(dx, dy)
        consumedPixels += dx + dy
    }

    private fun dispatchFrameworkScroll(event: MotionEvent): Boolean {
        val before = consumedPixels
        return super.onGenericMotionEvent(event) || before != consumedPixels
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (com.RobinNotBad.BiliClient.util.OptionalFeatures.dispatchOptionalMotion(rootView, event)) return true
        // 自己是 ViewPager 离屏页里的控件时不接这一格（反馈 #228）。焦点会留在切走的那一页上，
        // 编码器事件顺着旧焦点路径先落到这里；拦不住的话下面的 `super`（RecyclerView 本身就认
        // 表冠源）照样会滚，用户看到的是「当前页纹丝不动、看不见的那页在后台滚」。让路之后
        // 事件冒泡到 DecorView 兜底，由它按当前页重新选目标（见 isOffscreenPageWidget 的注释）。
        if (RotaryEncoderSupport.isOffscreenPageWidget(this)) return false
        if (RotaryEncoderSupport.isSystemFirstMode()) {
            return RotaryEncoderSupport.handleSystemFirst(
                this, event,
                RotaryEncoderSupport.sensitivityOf(com.RobinNotBad.BiliClient.util.OptionalFeatures.INPUT_KIND_LIST, this),
                { consumedPixels },
                { dispatchFrameworkScroll(event) }
            ) { smoothScrollBy(0, it) }
        }
        if (handleAppRotaryEvent(event, RotaryEncoderSupport.multipleOf(
                com.RobinNotBad.BiliClient.util.OptionalFeatures.INPUT_KIND_LIST, this))) return true
        return dispatchFrameworkScroll(event)
    }

    internal fun handleAppRotaryEvent(event: MotionEvent, multiple: Float): Boolean =
        RotaryEncoderSupport.handle(this, event, multiple,
            requestFocus = !preserveReadingPositionOnRotary) { smoothScrollBy(0, it) }
}
