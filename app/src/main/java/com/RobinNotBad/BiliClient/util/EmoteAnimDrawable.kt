package com.RobinNotBad.BiliClient.util

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable

/**
 * 动图表情的 Drawable 包装：给 ImageSpan 用，负责把动画的「启动 / 停止」与尺寸、回调转发给内层。
 *
 * 为什么不直接把 AnimatedImageDrawable 塞进 ImageSpan：
 * 1. ImageSpan 绘制时只调 {@code drawable.draw(canvas)}，**不会**给 Drawable 设 callback；
 *    而 AnimatedImageDrawable 靠 {@code invalidateSelf()} 推进下一帧，callback 为 null 时
 *    invalidateSelf 什么也不做，画面上就永远停在第一帧——这正是「动图看起来还是静态」的直接原因。
 * 2. 需要一个「这是我们自己的动图」的标记，好让绑定时只对它们做件事（见 [EmoteAnimBinder]），
 *    不去误启动别的 Drawable。
 * 3. 顺带把 setBounds 同时转给内层：ImageSpan 用 bounds 决定占位，内层也要按同样大小绘制。
 *
 * 本类不持有 Bitmap、不参与 Glide 的引用计数，纯转发。
 */
class EmoteAnimDrawable internal constructor(private val inner: Drawable) : Drawable() {

    private var started = false

    /** 内层已经画不出来（解码失败/源文件没了），此后一律不画，也不再尝试重启。 */
    private var dead = false

    override fun draw(canvas: Canvas) {
        if (dead) return
        try {
            inner.draw(canvas)
        } catch (e: Throwable) {
            // 内层解码失败（典型：动图文件所在位置已不可读，后续帧取不到）只让这一张表情消失。
            // 绝不能把异常抛进 TextView.onDraw——那会把整页列表带崩。
            dead = true
            started = false
        }
    }

    override fun setAlpha(alpha: Int) {
        inner.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        inner.colorFilter = colorFilter
    }

    @Deprecated("Drawable.getOpacity 在 API 29 起被标记废弃，这里沿用旧契约给 ImageSpan 用")
    override fun getOpacity(): Int = inner.opacity

    override fun setBounds(left: Int, top: Int, right: Int, bottom: Int) {
        super.setBounds(left, top, right, bottom)
        inner.setBounds(left, top, right, bottom)
    }

    override fun getIntrinsicWidth(): Int = inner.intrinsicWidth

    override fun getIntrinsicHeight(): Int = inner.intrinsicHeight

    /**
     * 把宿主的 callback 交给内层 —— 这是动图能动起来的**唯一**开关。
     *
     * <p>为什么不在 {@code setCallback} 里转发：{@code Drawable.setCallback} 在 AOSP 里是 {@code final}
     * （Drawable.java，公开 API，子类覆写会直接编译失败），所以只能在 [EmoteAnimBinder] 里显式调这一步。
     * AnimatedImageDrawable 靠 {@code invalidateSelf()} 推进下一帧，callback 为 null 时什么也不做，
     * 画面就停在第一帧。
     */
    fun bindHost(host: Callback?) {
        inner.callback = host
    }

    /** 幂等：重复绑定（同一个 TextView 反复 setText）不会重启已播放的动画。 */
    fun start() {
        if (started || dead) return
        try {
            (inner as? Animatable)?.start()
            started = true
        } catch (e: Throwable) {
            dead = true
        }
    }

    /** 幂等：列表回收、页面不可见时停掉，避免看不见的表情还在每帧 invalidate。 */
    fun stop() {
        if (!started) return
        (inner as? Animatable)?.stop()
        started = false
    }
}
