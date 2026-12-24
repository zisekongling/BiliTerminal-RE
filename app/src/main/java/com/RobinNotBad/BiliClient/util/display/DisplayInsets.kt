package com.RobinNotBad.BiliClient.util.display

import android.content.Context
import android.os.Build
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * 系统栏与刘海内缩。
 *
 * 纯函数部分（[barBox] / [clamp] / [merge] / [isAllZero]）不碰 android.*，可单测；
 * 取值入口按 API 分支：API 23+ 优先问窗口要真实 Insets，拿不到再退到资源尺寸（API 19 只能这样）。
 * 任何一步抛异常都退化成「没有内缩」——采集失败只是这次不上传，绝不能连累本地校准。
 */
object DisplayInsets {

    /** 由「状态栏高度 + 导航栏高度 + 有没有导航栏」推出四边内缩（左右恒为 0）。 */
    fun barBox(statusBarPx: Int, navBarPx: Int, hasNavBar: Boolean): InsetsBox {
        val status = statusBarPx.coerceAtLeast(0)
        val nav = if (hasNavBar) navBarPx.coerceAtLeast(0) else 0
        return InsetsBox(0, status, 0, nav)
    }

    /** 单边不超过物理边长，且不为负。 */
    fun clamp(box: InsetsBox, widthPx: Int, heightPx: Int): InsetsBox {
        val w = widthPx.coerceAtLeast(0)
        val h = heightPx.coerceAtLeast(0)
        return InsetsBox(
            box.left.coerceIn(0, w),
            box.top.coerceIn(0, h),
            box.right.coerceIn(0, w),
            box.bottom.coerceIn(0, h)
        )
    }

    /** 两个来源取每边的较大值（窗口 Insets 与资源尺寸口径不一致时用）。 */
    fun merge(a: InsetsBox, b: InsetsBox?): InsetsBox {
        if (b == null) return a
        return InsetsBox(
            maxOf(a.left, b.left),
            maxOf(a.top, b.top),
            maxOf(a.right, b.right),
            maxOf(a.bottom, b.bottom)
        )
    }

    fun isAllZero(box: InsetsBox?): Boolean =
        box == null || (box.left == 0 && box.top == 0 && box.right == 0 && box.bottom == 0)

    // ==================== Android 侧入口 ====================

    fun statusBarHeightPx(context: Context): Int = dimenPx(context, "status_bar_height")

    fun navigationBarHeightPx(context: Context): Int = dimenPx(context, "navigation_bar_height")

    /** 有没有导航栏：靠实体菜单键判断（API 14+ 的公开方法，不依赖 SDK_INT）。 */
    fun hasNavigationBar(context: Context): Boolean = try {
        !ViewConfiguration.get(context).hasPermanentMenuKey()
    } catch (t: Throwable) {
        false
    }

    /**
     * 读当前窗口的系统栏内缩。
     *
     * API 23+ 且给了 [rootView] 才问窗口；低版本显式挡掉，免得撞上 compat 库没覆盖的分支。
     * 拿不到就退到资源尺寸。
     */
    fun read(context: Context, rootView: View? = null): InsetsBox {
        val fromWindow = readWindowSystemBars(rootView)
        if (fromWindow != null) return fromWindow
        val nav = navigationBarHeightPx(context)
        return barBox(statusBarHeightPx(context), nav, nav > 0 && hasNavigationBar(context))
    }

    /** 刘海内缩；API 28 以下恒为 null（契约允许整个字段省略）。 */
    fun readCutout(rootView: View?): InsetsBox? {
        if (rootView == null) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return try {
            val insets = ViewCompat.getRootWindowInsets(rootView) ?: return null
            val cutout = insets.displayCutout ?: return null
            val box = InsetsBox(
                cutout.safeInsetLeft,
                cutout.safeInsetTop,
                cutout.safeInsetRight,
                cutout.safeInsetBottom
            )
            if (isAllZero(box)) null else box
        } catch (t: Throwable) {
            null
        }
    }

    private fun readWindowSystemBars(rootView: View?): InsetsBox? {
        if (rootView == null) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        return try {
            val insets = ViewCompat.getRootWindowInsets(rootView) ?: return null
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            InsetsBox(bars.left, bars.top, bars.right, bars.bottom)
        } catch (t: Throwable) {
            null
        }
    }

    private fun dimenPx(context: Context, name: String): Int = try {
        val id = context.resources.getIdentifier(name, "dimen", "android")
        if (id > 0) context.resources.getDimensionPixelSize(id).coerceAtLeast(0) else 0
    } catch (t: Throwable) {
        0
    }
}
