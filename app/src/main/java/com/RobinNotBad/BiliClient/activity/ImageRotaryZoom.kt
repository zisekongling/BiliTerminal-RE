package com.RobinNotBad.BiliClient.activity

import android.graphics.Matrix
import com.RobinNotBad.BiliClient.util.Logu
import com.github.chrisbanes.photoview.PhotoView
import kotlin.math.abs

/** 普通图片的表冠缩放：以当前视口中心为锚点，而不是按绝对倍率重新生成矩阵。 */
internal class ImageRotaryZoom {
    private var pendingView: PhotoView? = null
    private var pendingVerify: Runnable? = null

    fun cancel() {
        pendingVerify?.let { pendingView?.removeCallbacks(it) }
        pendingView = null
        pendingVerify = null
    }

    fun cancelFor(photo: PhotoView) {
        if (pendingView === photo) cancel()
    }

    fun apply(photo: PhotoView, target: Float, stillCurrent: () -> Boolean): Boolean {
        val current = photo.scale
        if (!current.isFinite() || current <= 0f || !target.isFinite() ||
            abs(target - current) <= ImageViewerZoomPolicy.EPSILON || photo.width <= 0 || photo.height <= 0
        ) return false

        cancel()
        if (!scaleAtCenter(photo, target)) return false
        // PhotoView 的边缘限位已处理过，记录限位后的矩阵，供同一张图偶发重置时恢复。
        val snapshot = Matrix().also { photo.getSuppMatrix(it) }
        val drawable = photo.drawable
        val width = photo.width
        val height = photo.height
        val verify = object : Runnable {
            override fun run() {
                if (pendingVerify !== this) return
                pendingVerify = null
                pendingView = null
                if (!photo.isAttachedToWindow || !stillCurrent() || photo.drawable == null) return
                // 只补真正回到原比例的重置，不覆盖后续平移、捏合或其他倍率变化。
                if (abs(photo.scale - photo.minimumScale) > ImageViewerZoomPolicy.EPSILON ||
                    abs(target - photo.scale) <= ImageViewerZoomPolicy.EPSILON
                ) return
                Logu.d("image-zoom", "表冠缩放回到原比例，恢复一次")
                if (photo.drawable === drawable && photo.width == width && photo.height == height) {
                    photo.setSuppMatrix(snapshot)
                } else {
                    // 同一页异步图像加载或尺寸改变，旧矩阵不再适用，以新视口中心为锚点。
                    scaleAtCenter(photo, target)
                }
            }
        }
        pendingView = photo
        pendingVerify = verify
        photo.postDelayed(verify, 240L)
        return true
    }

    private fun scaleAtCenter(photo: PhotoView, target: Float): Boolean {
        val current = photo.scale
        if (!current.isFinite() || current <= 0f) return false
        val bounded = target.coerceIn(photo.minimumScale, photo.maximumScale)
        if (photo.drawable == null) {
            // 图像尚未到达：没有可见的平移需要保留，仍记录用户要求的倍率，
            // 让同页真实图片到达并重置矩阵后，下面的一次性校验能够补回。
            photo.setScale(bounded, photo.width / 2f, photo.height / 2f, false)
            return true
        }
        val ratio = bounded / current
        val matrix = Matrix()
        photo.getSuppMatrix(matrix)
        // PhotoView 的 setScale(..., false) 调用 Matrix.setScale，会抹掉已有的平移。
        // 在补充矩阵上追加相对缩放，由 PhotoView 的 setSuppMatrix 统一处理边缘限位。
        matrix.postScale(
            ratio, ratio,
            (photo.width - photo.paddingLeft - photo.paddingRight) / 2f,
            (photo.height - photo.paddingTop - photo.paddingBottom) / 2f
        )
        return photo.setSuppMatrix(matrix)
    }
}
