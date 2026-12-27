package com.RobinNotBad.BiliClient.ui.appearance

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.RadioButton
import android.widget.ScrollView
import androidx.annotation.RequiresApi
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.BuildConfig
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.PowerSaveManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.R as MaterialR
import java.lang.ref.WeakReference
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 背景相同的窗口共享降采样位图。透镜由最近的滚动容器绘制，跟随行缩放和越界回弹。
 * 背景来自本应用的壁纸和光晕层，避免读回整个窗口或把上一帧的玻璃反复折射进去。
 */
internal class LiquidGlass private constructor(
    private val content: ViewGroup,
    private val backdrop: Drawable,
    private val backgroundKey: BackgroundKey,
    /** 当前窗口是否按亮色夜间位绘制：决定玻璃底色与描边取亮色还是暗色主题角色。 */
    private val light: Boolean
) : ViewTreeObserver.OnPreDrawListener {
    private data class BackgroundKey(
        val wallpaper: BackgroundImage.TextureKey?, val theme: String?, val glowSource: String?, val light: Boolean
    )

    private data class Snapshot(
        val background: BackgroundKey, val width: Int, val height: Int, val image: WeakReference<Bitmap>
    )

    companion object {
        // 只在主线程预绘制时读写。上一窗口释放后允许系统回收；各窗口的采样矩阵独立。
        private var snapshot: Snapshot? = null

        fun install(activity: Activity, wallpaper: Drawable?, glowSource: String?, light: Boolean) {
            val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
            val image = wallpaper ?: Aurora(light)
            val theme = if (glowSource != null) ColorScheme.getCurrentThemeName() else null
            val glow = if (theme != null && glowSource != null) {
                AmbientGlow.createOverlayDrawable(theme, light, glowSource)
            } else null
            val backdrop = if (glow == null) image else LayerDrawable(arrayOf(image, glow))
            activity.window.setBackgroundDrawable(backdrop)
            val key = BackgroundKey(BackgroundImage.textureKey(wallpaper), theme, glowSource, light)
            val glass = LiquidGlass(content, backdrop, key, light)
            content.background = glass.rootLayer
            content.viewTreeObserver.addOnPreDrawListener(glass)
        }
    }

    private val density = content.resources.displayMetrics.density
    private val choiceRadius = content.resources.getDimension(R.dimen.strict_corner_large)
    private val rootLayer = PanelLayer(content)
    private val location = IntArray(2)
    private val visible = Rect()
    private val boundsInContent = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val matrix = Matrix()
    private var texture: BitmapShader? = null
    private var lens: Lens? = null
    private var textureScale = 1f
    private var windowWidth = 0
    private var windowHeight = 0
    private var textureVersion = 0
    private var powerSaveAtPrepare = false

    // 兼容路径（Canvas / 省电 / 旧系统）的底色与描边取当前主题角色：暗色压暗背景保住浅色文字，
    // 亮色提亮背景保住深色文字——不再写死深紫底 + 淡紫描边，否则亮色主题下正文对比度不足。
    // 窗口底图先安装，风格和系统动态色随后才叠加，首次绘制时再取色。
    private val panelTint by lazy { ThemeAttrs.color(content.context, MaterialR.attr.colorSurfaceContainer) }
    private val rimBase by lazy { ThemeAttrs.color(content.context, MaterialR.attr.colorOnSurface) }
    private val glassTint = if (light) floatArrayOf(0.58f, 0.58f, 0.62f)
        else floatArrayOf(0.085f, 0.077f, 0.125f)
    private val glassGleam = if (light) floatArrayOf(1f, 0.99f, 1f)
        else floatArrayOf(0.96f, 0.95f, 1f)
    // 暗色把亮度压到 0.40 保住浅色字；亮色不压暗（上限放大到不起作用），保住深色字。
    private val glassLumaCap = if (light) 4f else 0.40f

    // 只缓存几何信息，列表回收后不再持有原来的 View。
    private class Panel {
        val rect = RectF()
        val clip = Rect()
        var radius = 0f
        var alpha = 0
        var pressed = false
    }

    override fun onPreDraw(): Boolean {
        val decor = content.rootView
        if (decor.width <= 0 || decor.height <= 0) return true
        // 省电模式可能在页面开着时被切换：透镜模式（AGSL / Canvas）随之重建，不等下一次改尺寸。
        val powerSave = PowerSaveManager.isEnabled()
        val modeChanged = powerSave != powerSaveAtPrepare
        powerSaveAtPrepare = powerSave
        if (modeChanged || decor.width != windowWidth || decor.height != windowHeight) {
            prepareTexture(decor.width, decor.height)
            textureVersion++
        }
        rootLayer.update(content.scaleX, content.scaleY)
        return true
    }

    private fun backdropBitmap(width: Int, height: Int, scale: Float): Bitmap {
        val saved = snapshot
        if (saved != null && saved.width == width && saved.height == height && saved.background == backgroundKey) {
            saved.image.get()?.takeUnless { it.isRecycled }?.let { return it }
        }
        val image = Bitmap.createBitmap(
            (width * scale).roundToInt().coerceAtLeast(1),
            (height * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        // 沿用窗口的坐标和长宽比，不能按缩图重新计算「适应 / 填满」。
        val canvas = Canvas(image)
        canvas.scale(scale, scale)
        backdrop.setBounds(0, 0, width, height)
        backdrop.draw(canvas)
        snapshot = Snapshot(backgroundKey, width, height, WeakReference(image))
        return image
    }

    private fun prepareTexture(width: Int, height: Int) {
        windowWidth = width
        windowHeight = height
        val scale = min(0.5f, 400f / maxOf(width, height))
        val image = backdropBitmap(width, height, scale)
        val sampler = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        texture = sampler
        textureScale = scale
        lens = if (Build.VERSION.SDK_INT >= 33 && content.isHardwareAccelerated && !powerSaveAtPrepare) {
            try {
                AgslLens(content, sampler, scale, density, glassTint, glassGleam, glassLumaCap)
            } catch (e: RuntimeException) {
                android.util.Log.w("LiquidGlass", "透镜初始化失败，使用兼容绘制", e)
                null
            }
        } else null
        if (BuildConfig.DEBUG) {
            val mode = if (lens == null) "Canvas" else "AGSL"
            android.util.Log.d("LiquidGlass", "绘制=$mode 纹理=${image.width}x${image.height}")
        }
    }

    // Android 12 起，边缘拉伸发生在滚动容器的 RenderNode 上，控件窗口坐标不一定变化。
    // 把这部分玻璃画在同一节点里，系统合成时就能同时拉伸玻璃和内容。
    private fun layerFor(host: ViewGroup): PanelLayer {
        val background = host.background
        if (background is PanelLayer) return background
        if (background is LayerDrawable && background.numberOfLayers > 0) {
            val last = background.getDrawable(background.numberOfLayers - 1)
            if (last is PanelLayer) return last
        }
        val layer = PanelLayer(host)
        if (background == null) {
            host.background = layer
        } else {
            // 搜索建议列表等已有底图，先解除旧回调，再由组合背景转发状态及重绘。
            host.background = null
            host.background = LayerDrawable(arrayOf(background, layer))
        }
        return layer
    }

    private inner class PanelLayer(private val host: ViewGroup) : Drawable() {
        private val panels = ArrayList<Panel>()
        private val origin = IntArray(2)
        private var hostScaleX = 1f
        private var hostScaleY = 1f
        private var count = 0
        private var version = -1
        private var dirty = false

        private var sampledScrollX = 0
        private var sampledScrollY = 0
        private val viewport = Rect()
        private val clips = ArrayList<Rect>()

        fun update(scaleX: Float, scaleY: Float) {
            if (scaleX <= 0f || scaleY <= 0f) return
            val previousCount = count
            host.getLocationInWindow(location)
            dirty = version != textureVersion || origin[0] != location[0] || origin[1] != location[1] ||
                hostScaleX != scaleX || hostScaleY != scaleY
            version = textureVersion
            hostScaleX = scaleX
            hostScaleY = scaleY
            origin[0] = location[0]
            origin[1] = location[1]
            collectPanels()
            if (dirty || previousCount != count) invalidateSelf()
        }

        private fun collectPanels() {
            sampledScrollX = host.scrollX
            sampledScrollY = host.scrollY
            count = 0
            // 普通滚动只移动原点。逐层传递裁剪区，每层复用一个 Rect，避免每个控件都向根回溯两次。
            // 带动画、旋转、圆屏缩放的分支继续由框架换算，宿主的回弹仍由系统合成。
            val simple = Build.VERSION.SDK_INT >= 21 && hostScaleX == 1f && hostScaleY == 1f &&
                host.matrix.isIdentity && host.getGlobalVisibleRect(viewport)
            // 宿主及其祖先的透明度由系统在合成时处理，层内只累乘子节点。
            collectChildren(host, 1f, hostScaleX, hostScaleY, origin[0], origin[1], if (simple) viewport else null, 0)
        }

        private fun collectChildren(
            group: ViewGroup, alpha: Float, scaleX: Float, scaleY: Float,
            left: Int, top: Int, parentClip: Rect?, depth: Int
        ) {
            val clip = if (parentClip != null && Build.VERSION.SDK_INT >= 21 && group.clipChildren &&
                group.clipBounds == null) {
                if (clips.size == depth) clips.add(Rect())
                val current = clips[depth]
                val right = left + group.width
                val bottom = top + group.height
                if (group.clipToPadding) {
                    current.set(left + group.paddingLeft, top + group.paddingTop,
                        right - group.paddingRight, bottom - group.paddingBottom)
                } else {
                    current.set(left, top, right, bottom)
                }
                if (!current.intersect(parentClip)) return
                current
            } else null
            val x = left - group.scrollX
            val y = top - group.scrollY
            for (index in 0 until group.childCount) {
                val child = group.getChildAt(index)
                if (child.visibility != View.VISIBLE || child.alpha <= 0f || child.width == 0 || child.height == 0) continue
                if (child !is ViewGroup && child !is MaterialButton && child !is RadioButton && child !is EditText) continue
                val localClip = if (clip != null && child.matrix.isIdentity) clip else null
                if (localClip != null && !localClip.intersects(
                        x + child.left, y + child.top, x + child.right, y + child.bottom)) continue
                collect(child, alpha, scaleX, scaleY, x + child.left, y + child.top, localClip, depth + 1)
            }
        }

        private fun collect(
            view: View, parentAlpha: Float, parentScaleX: Float, parentScaleY: Float,
            left: Int, top: Int, clip: Rect?, depth: Int
        ) {
            val alpha = parentAlpha * view.alpha
            // 圆屏和聚焦动画可能作用于整行，行内按钮的实际尺寸还包含父布局的缩放。
            val scaleX = parentScaleX * view.scaleX
            val scaleY = parentScaleY * view.scaleY
            when (view) {
                is RecyclerView, is ScrollView, is NestedScrollView, is HorizontalScrollView ->
                    layerFor(view as ViewGroup).update(scaleX, scaleY)
                is MaterialCardView -> addPanel(view, view.radius, alpha, scaleX, scaleY, left, top, clip)
                is MaterialButton -> {
                    val tint = view.backgroundTintList ?: return
                    if (Color.alpha(tint.defaultColor) in 1..254) {
                        addPanel(view, view.cornerRadius.toFloat(), alpha, scaleX, scaleY, left, top, clip,
                            view.insetTop, view.insetBottom)
                    }
                }
                is RadioButton -> if (view.id == R.id.text) addPanel(view, choiceRadius, alpha, scaleX, scaleY, left, top, clip)
                is EditText -> when (view.id) {
                    R.id.search_input, R.id.keywordInput, R.id.short_link_input, R.id.bangumiSearchInput ->
                        addPanel(view, view.height / 2f, alpha, scaleX, scaleY, left, top, clip)
                }
                is ViewGroup -> collectChildren(view, alpha, scaleX, scaleY, left, top, clip, depth)
            }
        }

        private fun addPanel(
            view: View, radius: Float, alpha: Float, scaleX: Float, scaleY: Float,
            xInWindow: Int, yInWindow: Int, clip: Rect?,
            top: Int = 0, bottom: Int = 0
        ) {
            if (clip != null) {
                visible.set(xInWindow, yInWindow, xInWindow + view.width, yInWindow + view.height)
                if (!visible.intersect(clip)) return
                location[0] = xInWindow
                location[1] = yInWindow
            } else {
                if (!view.getGlobalVisibleRect(visible)) return
                view.getLocationInWindow(location)
            }
            val left = location[0].toFloat()
            val y = location[1].toFloat()
            boundsInContent.set(left, y + top * scaleY, left + view.width * scaleX, y + (view.height - bottom) * scaleY)
            if (boundsInContent.isEmpty) return
            val r = min(radius * min(scaleX, scaleY), min(boundsInContent.width(), boundsInContent.height()) / 2f)
            val opacity = (255 * alpha).roundToInt().coerceIn(0, 255)
            if (count == panels.size) panels.add(Panel())
            val panel = panels[count++]
            if (panel.rect != boundsInContent || panel.clip != visible || panel.pressed != view.isPressed ||
                panel.alpha != opacity || panel.radius != r) {
                panel.rect.set(boundsInContent)
                panel.clip.set(visible)
                panel.pressed = view.isPressed
                panel.alpha = opacity
                panel.radius = r
                dirty = true
            }
        }

        override fun draw(canvas: Canvas) {
            val bitmap = texture ?: return
            // 惯性滚动的 computeScroll 可能在预绘制之后才推进位置。按本帧实际位置
            // 重取可见面板和裁剪区，单纯平移旧矩形会漏掉刚进入视口的按钮。
            if (sampledScrollX != host.scrollX || sampledScrollY != host.scrollY) collectPanels()
            val shader = if (canvas.isHardwareAccelerated) lens else null
            val save = canvas.save()
            // 从窗口坐标还原到宿主可视区，滚动偏移已计入，宿主自身的变换交给系统合成。
            canvas.scale(1f / hostScaleX, 1f / hostScaleY)
            canvas.translate(-origin[0].toFloat(), -origin[1].toFloat())
            for (index in 0 until count) {
                val panel = panels[index]
                val rect = panel.rect
                val checkpoint = canvas.save()
                canvas.clipRect(panel.clip)
                if (shader != null) {
                    paint.shader = shader.forPanel(panel)
                    paint.alpha = panel.alpha
                    canvas.drawRoundRect(rect, panel.radius, panel.radius, paint)
                } else {
                    // 老设备与省电模式用同一张纹理，围绕每块玻璃的中心做局部放大。
                    matrix.setScale(1f / textureScale, 1f / textureScale)
                    val zoom = if (panel.pressed) 1.14f else 1.07f
                    matrix.postScale(zoom, zoom, rect.centerX(), rect.centerY())
                    bitmap.setLocalMatrix(matrix)
                    paint.shader = bitmap
                    paint.alpha = panel.alpha
                    canvas.drawRoundRect(rect, panel.radius, panel.radius, paint)
                    paint.shader = null
                    paint.color = panelTint
                    paint.alpha = panel.alpha * (if (light) 160 else 112) / 255
                    canvas.drawRoundRect(rect, panel.radius, panel.radius, paint)
                    rim.color = Color.argb(
                        panel.alpha * 90 / 255,
                        Color.red(rimBase), Color.green(rimBase), Color.blue(rimBase)
                    )
                    canvas.drawRoundRect(rect, panel.radius, panel.radius, rim)
                }
                canvas.restoreToCount(checkpoint)
            }
            canvas.restoreToCount(save)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private interface Lens {
        fun forPanel(panel: Panel): Shader
    }

    // 与 prepareTexture 里的运行时判断对齐（Build.VERSION.SDK_INT >= 33）：AGSL 透镜只在 33+ 才构造。
    @RequiresApi(33)
    private class AgslLens(
        view: View,
        texture: BitmapShader,
        scale: Float,
        density: Float,
        tint: FloatArray,
        gleam: FloatArray,
        lumaCap: Float
    ) : Lens {
        companion object {
            private var source: String? = null
        }

        private val shader = RuntimeShader(source ?: view.resources.openRawResource(R.raw.liquid_lens)
            .bufferedReader().use { it.readText() }.also { source = it }).apply {
            setInputShader("backdrop", texture)
            setFloatUniform("textureScale", scale, scale)
            setFloatUniform("density", density)
            setFloatUniform("tint", tint[0], tint[1], tint[2])
            setFloatUniform("gleamColor", gleam[0], gleam[1], gleam[2])
            setFloatUniform("lumaCap", lumaCap)
        }

        override fun forPanel(panel: Panel): Shader = shader.apply {
            val rect = panel.rect
            setFloatUniform("panel", rect.left, rect.top, rect.right, rect.bottom)
            setFloatUniform("radius", panel.radius)
            setFloatUniform("pressed", if (panel.pressed) 1f else 0f)
        }
    }

    /** 没有自选图片时，交错的冷暖色带为边缘折射提供参照。 */
    private class Aurora(private val light: Boolean) : Drawable() {
        private val base = Paint(Paint.DITHER_FLAG)
        private val blue = Paint(Paint.DITHER_FLAG)
        private val violet = Paint(Paint.DITHER_FLAG)

        override fun onBoundsChange(bounds: Rect) {
            if (bounds.isEmpty) return
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            val colors = if (light) {
                intArrayOf(0xFFF6EFFB.toInt(), 0xFFE5E2F8.toInt(), 0xFFE7F3F8.toInt(), 0xFFFAF2E9.toInt())
            } else {
                intArrayOf(0xFF17142D.toInt(), 0xFF342752.toInt(), 0xFF101A30.toInt(), 0xFF050912.toInt())
            }
            base.shader = LinearGradient(0f, 0f, w, h, colors, null, Shader.TileMode.CLAMP)
            blue.shader = RadialGradient(w * 0.94f, h * 0.34f, w * 0.64f,
                if (light) 0x502D99B4 else 0xC02D99B4.toInt(), 0x002D99B4, Shader.TileMode.CLAMP)
            violet.shader = RadialGradient(w * 0.03f, h * 0.73f, w * 0.7f,
                if (light) 0x488C4DC0 else 0xC48C4DC0.toInt(), 0x008C4DC0, Shader.TileMode.CLAMP)
        }

        override fun draw(canvas: Canvas) {
            canvas.drawRect(bounds, base)
            canvas.drawRect(bounds, blue)
            canvas.drawRect(bounds, violet)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        override fun getOpacity() = PixelFormat.OPAQUE
    }
}
