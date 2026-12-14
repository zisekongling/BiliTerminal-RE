package com.RobinNotBad.BiliClient.util

import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target

/**
 * 把「首图按原比例预览」落到控件上（26.12.12）。
 *
 * 三件事一起做才算「原比例」，缺一件就会重新变成被压扁 / 被裁的图：
 * 1. 缩放方式改成 [ImageView.ScaleType.FIT_CENTER]——`fitXY` 会拉伸，`centerCrop` 会裁剪；
 * 2. `adjustViewBounds = true`——让高度跟着位图比例走，而不是跟着占位图（方块）走；
 * 3. 图片到手后按真实比例把**容器**高度钉死（[applyPreviewHeight]）——动态卡片那个图片容器
 *    在布局里是 `match_parent` 高度，父布局给的测量上限会把超高图截掉一段，
 *    `adjustViewBounds` 自己解决不了。
 *
 * 关掉设置项时这些方法不会被调用，对应的 Holder 走的是原来的加载代码（回退开关）。
 */
object ImagePreviewSizing {

    /** 原比例预览用的缩放方式：等比完整显示，不拉伸也不裁剪。 */
    fun useOriginalRatio(view: ImageView) {
        view.scaleType = ImageView.ScaleType.FIT_CENTER
        view.adjustViewBounds = true
    }

    /**
     * 按 [drawable] 的宽高比把 [view] 的高度钉成「宽 × 高/宽」，最多宽 × [ImagePreviewPolicy.MAX_PREVIEW_ASPECT]。
     *
     * 高度用 `layoutParams.height` 的**具体像素**表达（不是 `wrap_content`），父布局才会按
     * 这个尺寸排；图还没量出宽度、比例无效时什么都不做。
     *
     * 超过上限（[ImagePreviewPolicy.previewCropped]）时改成**居中裁剪**：宽度铺满、纵向只看中段。
     * 仍用 `FIT_CENTER` 的话，1:20 的长截图会缩成一条窄柱（高度到顶、宽度只剩两成），
     * 比裁掉一段更难认——想看全图点进看图页。
     *
     * @param image 真正显示位图的那张 [ImageView]；动态卡片钉高度的是**外层容器**，这里必须传进来，
     *              否则缩放方式改了也落不到图片上（[ReplyAdapter] 钉的就是图片自己，可以不传）
     */
    @JvmStatic
    @JvmOverloads
    fun applyPreviewHeight(view: View, drawable: Drawable?, image: ImageView? = null) {
        applyPreviewHeight(view, drawable, image, allowRetry = true)
    }

    /** [applyPreviewHeight] 的本体；[allowRetry] 只允许重试一次，避免控件一直没量出宽度时反复 post。 */
    private fun applyPreviewHeight(
        view: View,
        drawable: Drawable?,
        image: ImageView?,
        allowRetry: Boolean
    ) {
        val d = drawable ?: return
        val width = view.width
        if (width <= 0) {
            // 命中内存缓存时 Glide 的 onResourceReady 是**同步回调**（就在 into() 里），此刻控件
            // 还没量过、width 恒为 0。直接返回就再也不会钉高度了，那张图会被父布局的测量上限截一段
            // ——等一帧量完再算一次。
            if (allowRetry && view.isAttachedToWindow) {
                view.post { applyPreviewHeight(view, d, image, allowRetry = false) }
            }
            return
        }
        val height = ImagePreviewPolicy.previewHeightPx(width, d.intrinsicWidth, d.intrinsicHeight)
        if (height <= 0) return
        val cropped = ImagePreviewPolicy.previewCropped(width, d.intrinsicWidth, d.intrinsicHeight)
        val params = view.layoutParams ?: return
        if (params.height != height) {
            params.height = height
            view.layoutParams = params
        }
        val iv = image ?: (view as? ImageView) ?: return
        if (iv !== view) {
            // 容器高度被钉死之后，里面的图片要撑满容器，裁剪才有意义（布局里它是 wrap_content）
            val lp = iv.layoutParams
            if (lp != null && lp.height != ViewGroup.LayoutParams.MATCH_PARENT) {
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                iv.layoutParams = lp
            }
        }
        iv.scaleType =
            if (cropped) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        iv.adjustViewBounds = !cropped
    }

    /**
     * 「图片到手后按真实比例钉高度」的 Glide 回调。
     *
     * 抽在这里、不在两个 Holder 里各写一个匿名对象：那两处的 bind 方法本来就上千行，
     * 再内联匿名类会把 Kotlin IR 撑到编译期 `IR lowering` 直接 OOM（本机实测踩过一次）。
     *
     * @param container 要钉高度的控件（动态那条链钉的是**容器**，见 [applyPreviewHeight] 的说明）
     * @param image     容器里真正显示位图的 [ImageView]；省略时认为容器自己就是图片
     */
    @JvmStatic
    @JvmOverloads
    fun ratioListener(container: View, image: ImageView? = null): RequestListener<Drawable> =
        object : RequestListener<Drawable> {
            override fun onLoadFailed(
                e: GlideException?,
                model: Any?,
                target: Target<Drawable>,
                isFirstResource: Boolean
            ): Boolean = false

            override fun onResourceReady(
                resource: Drawable,
                model: Any,
                target: Target<Drawable>,
                dataSource: DataSource,
                isFirstResource: Boolean
            ): Boolean {
                applyPreviewHeight(container, resource, image)
                return false
            }
        }
}
