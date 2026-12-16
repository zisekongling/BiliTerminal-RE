package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.Xml
import androidx.annotation.ColorInt
import androidx.core.graphics.PathParser
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 轻量零第三方依赖 SVG 矢量解析与绘制器（API 19 兼容，手表端绘制零分配）。
 *
 * 支持标准矢量子集：`<svg viewBox>`、`<path d>`（经 AndroidX [PathParser]）、
 * `<circle>`、`<ellipse>`、`<rect rx/ry>`、`<line>`、`<polygon>`、`<polyline>`，
 * 以及动态主题色令牌 `currentColor` / `$primary` / `$secondary` / `$textPrimary`。
 *
 * 安全红线：
 * - 单文件上限 128 KB、图元上限 256；
 * - 严格拦截 `<!DOCTYPE`、`<!ENTITY`、`<script`、`<foreignObject`、`javascript:`。
 */
object MiniSvgParser {

    const val MAX_SVG_BYTES = 128 * 1024
    private const val MAX_SHAPES = 256

    enum class DynamicColorRef { NONE, PRIMARY, SECONDARY, TEXT_PRIMARY }

    data class SvgPaintSpec(
        val hasColor: Boolean = false,
        @ColorInt val fixedColor: Int = Color.TRANSPARENT,
        val dynamicRef: DynamicColorRef = DynamicColorRef.NONE,
        val opacity: Float = 1f
    )

    data class SvgShape(
        val path: Path,
        val fill: SvgPaintSpec,
        val stroke: SvgPaintSpec,
        val strokeWidth: Float
    )

    data class SvgModel(
        val viewBoxLeft: Float,
        val viewBoxTop: Float,
        val viewBoxWidth: Float,
        val viewBoxHeight: Float,
        val shapes: List<SvgShape>
    )

    /** 纯函数安全预检：拦截 XXE、脚本、外部嵌入与超大文本。 */
    fun isSafeSvgText(svgText: String): Boolean {
        if (svgText.isBlank() || svgText.length > MAX_SVG_BYTES) return false
        val lower = svgText.lowercase(Locale.US)
        if (!lower.contains("<svg")) return false
        val forbidden = listOf("<!doctype", "<!entity", "<script", "<foreignobject", "javascript:", "xlink:href=\"http")
        return forbidden.none { lower.contains(it) }
    }

    /** 将 `.svg` 文本解析为不可变 [SvgModel]（安装/首次加载时跑一次，绘制期零解析）。 */
    fun parse(svgText: String): SvgModel? {
        if (!isSafeSvgText(svgText)) return null
        return try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(svgText))

            var vbL = 0f
            var vbT = 0f
            var vbW = 24f
            var vbH = 24f
            val shapes = ArrayList<SvgShape>()

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && shapes.size < MAX_SHAPES) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name.lowercase(Locale.US)) {
                        "svg" -> {
                            val vb = parser.getAttributeValue(null, "viewBox")
                            if (!vb.isNullOrBlank()) {
                                val nums = vb.trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
                                if (nums.size == 4 && nums[2] > 0f && nums[3] > 0f) {
                                    vbL = nums[0]; vbT = nums[1]; vbW = nums[2]; vbH = nums[3]
                                }
                            } else {
                                vbW = parseDim(parser.getAttributeValue(null, "width"), 24f)
                                vbH = parseDim(parser.getAttributeValue(null, "height"), 24f)
                            }
                        }
                        "path" -> {
                            val d = parser.getAttributeValue(null, "d")
                            val p = if (!d.isNullOrBlank()) {
                                try { PathParser.createPathFromPathData(d) } catch (_: Throwable) { null }
                            } else null
                            if (p != null) shapes.add(buildShape(p, parser))
                        }
                        "circle" -> {
                            val cx = parseDim(parser.getAttributeValue(null, "cx"), 0f)
                            val cy = parseDim(parser.getAttributeValue(null, "cy"), 0f)
                            val r = parseDim(parser.getAttributeValue(null, "r"), 0f)
                            if (r > 0f) {
                                val p = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
                                shapes.add(buildShape(p, parser))
                            }
                        }
                        "ellipse" -> {
                            val cx = parseDim(parser.getAttributeValue(null, "cx"), 0f)
                            val cy = parseDim(parser.getAttributeValue(null, "cy"), 0f)
                            val rx = parseDim(parser.getAttributeValue(null, "rx"), 0f)
                            val ry = parseDim(parser.getAttributeValue(null, "ry"), 0f)
                            if (rx > 0f && ry > 0f) {
                                val p = Path().apply { addOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), Path.Direction.CW) }
                                shapes.add(buildShape(p, parser))
                            }
                        }
                        "rect" -> {
                            val x = parseDim(parser.getAttributeValue(null, "x"), 0f)
                            val y = parseDim(parser.getAttributeValue(null, "y"), 0f)
                            val w = parseDim(parser.getAttributeValue(null, "width"), 0f)
                            val h = parseDim(parser.getAttributeValue(null, "height"), 0f)
                            val rx = parseDim(parser.getAttributeValue(null, "rx"), 0f)
                            val ry = parseDim(parser.getAttributeValue(null, "ry"), rx)
                            if (w > 0f && h > 0f) {
                                val p = Path().apply {
                                    addRoundRect(RectF(x, y, x + w, y + h), rx, ry, Path.Direction.CW)
                                }
                                shapes.add(buildShape(p, parser))
                            }
                        }
                        "line" -> {
                            val x1 = parseDim(parser.getAttributeValue(null, "x1"), 0f)
                            val y1 = parseDim(parser.getAttributeValue(null, "y1"), 0f)
                            val x2 = parseDim(parser.getAttributeValue(null, "x2"), 0f)
                            val y2 = parseDim(parser.getAttributeValue(null, "y2"), 0f)
                            val p = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
                            shapes.add(buildShape(p, parser, defaultFillNone = true))
                        }
                        "polygon", "polyline" -> {
                            val pts = parser.getAttributeValue(null, "points")
                            if (!pts.isNullOrBlank()) {
                                val nums = pts.trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
                                if (nums.size >= 4) {
                                    val p = Path()
                                    p.moveTo(nums[0], nums[1])
                                    var i = 2
                                    while (i + 1 < nums.size) {
                                        p.lineTo(nums[i], nums[i + 1])
                                        i += 2
                                    }
                                    if (parser.name.equals("polygon", ignoreCase = true)) p.close()
                                    shapes.add(buildShape(p, parser, defaultFillNone = parser.name.equals("polyline", true)))
                                }
                            }
                        }
                    }
                }
                event = parser.next()
            }
            if (shapes.isEmpty()) null else SvgModel(vbL, vbT, vbW, vbH, shapes)
        } catch (_: Throwable) {
            null
        }
    }

    private fun buildShape(path: Path, parser: XmlPullParser, defaultFillNone: Boolean = false): SvgShape {
        val groupOpacity = parseFloat(parser.getAttributeValue(null, "opacity"), 1f).coerceIn(0f, 1f)
        val fillAttr = parser.getAttributeValue(null, "fill")
        val fillOpacity = (parseFloat(parser.getAttributeValue(null, "fill-opacity"), 1f) * groupOpacity).coerceIn(0f, 1f)
        val strokeAttr = parser.getAttributeValue(null, "stroke")
        val strokeOpacity = (parseFloat(parser.getAttributeValue(null, "stroke-opacity"), 1f) * groupOpacity).coerceIn(0f, 1f)
        val strokeWidth = parseDim(parser.getAttributeValue(null, "stroke-width"), 1.5f).coerceAtLeast(0f)

        val fill = if (fillAttr == null) {
            if (defaultFillNone) SvgPaintSpec(hasColor = false)
            else SvgPaintSpec(hasColor = true, dynamicRef = DynamicColorRef.PRIMARY, opacity = fillOpacity)
        } else {
            parsePaintSpec(fillAttr, fillOpacity)
        }
        val stroke = if (strokeAttr == null) {
            SvgPaintSpec(hasColor = false)
        } else {
            parsePaintSpec(strokeAttr, strokeOpacity)
        }
        return SvgShape(path, fill, stroke, strokeWidth)
    }

    internal fun parsePaintSpec(raw: String, opacity: Float): SvgPaintSpec {
        val s = raw.trim()
        if (s.isEmpty() || s.equals("none", ignoreCase = true) || s.equals("transparent", ignoreCase = true)) {
            return SvgPaintSpec(hasColor = false)
        }
        return when (s.lowercase(Locale.US)) {
            "currentcolor", "\$primary" -> SvgPaintSpec(true, 0, DynamicColorRef.PRIMARY, opacity)
            "\$secondary" -> SvgPaintSpec(true, 0, DynamicColorRef.SECONDARY, opacity)
            "\$textprimary" -> SvgPaintSpec(true, 0, DynamicColorRef.TEXT_PRIMARY, opacity)
            "white" -> SvgPaintSpec(true, 0xFFFFFFFF.toInt(), DynamicColorRef.NONE, opacity)
            "black" -> SvgPaintSpec(true, 0xFF000000.toInt(), DynamicColorRef.NONE, opacity)
            else -> {
                val parsed = parseHexColorOrNull(s)
                if (parsed != null) SvgPaintSpec(true, parsed, DynamicColorRef.NONE, opacity)
                else SvgPaintSpec(hasColor = false)
            }
        }
    }

    internal fun parseHexColorOrNull(raw: String): Int? {
        val clean = raw.trim().removePrefix("#")
        return when (clean.length) {
            3 -> {
                val r = clean[0]; val g = clean[1]; val b = clean[2]
                ("FF$r$r$g$g$b$b").toLongOrNull(16)?.toInt()
            }
            6 -> ("FF$clean").toLongOrNull(16)?.toInt()
            8 -> clean.toLongOrNull(16)?.toInt()
            else -> null
        }
    }

    private fun parseDim(raw: String?, fallback: Float): Float {
        if (raw.isNullOrBlank()) return fallback
        val clean = raw.trim().removeSuffix("px").removeSuffix("dp")
        return clean.toFloatOrNull() ?: fallback
    }

    private fun parseFloat(raw: String?, fallback: Float): Float =
        raw?.trim()?.toFloatOrNull() ?: fallback
}

/** 将 [MiniSvgParser.SvgModel] 绘制为 Android [Drawable]（缓存矩阵与 Paint，draw 零分配）。 */
class MiniSvgDrawable(
    private val model: MiniSvgParser.SvgModel,
    @ColorInt private val primaryColor: Int,
    @ColorInt private val secondaryColor: Int,
    @ColorInt private val textPrimaryColor: Int,
    @ColorInt private val overrideTint: Int? = null,
    private val baseAlpha: Float = 1f,
    private val intrinsicPx: Int = 48
) : Drawable() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val drawMatrix = Matrix()
    private val transformedPath = Path()
    private var alphaByte: Int = (baseAlpha.coerceIn(0f, 1f) * 255f).roundToInt()
    private var scaleFactor: Float = 1f

    override fun getIntrinsicWidth(): Int = intrinsicPx

    override fun getIntrinsicHeight(): Int = intrinsicPx

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        val bw = bounds.width().toFloat()
        val bh = bounds.height().toFloat()
        if (bw <= 0f || bh <= 0f) return
        val sx = bw / model.viewBoxWidth
        val sy = bh / model.viewBoxHeight
        scaleFactor = min(sx, sy)
        val dx = bounds.left + (bw - model.viewBoxWidth * scaleFactor) / 2f - model.viewBoxLeft * scaleFactor
        val dy = bounds.top + (bh - model.viewBoxHeight * scaleFactor) / 2f - model.viewBoxTop * scaleFactor
        drawMatrix.reset()
        drawMatrix.setScale(scaleFactor, scaleFactor)
        drawMatrix.postTranslate(dx, dy)
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty || alphaByte <= 0) return
        for (shape in model.shapes) {
            transformedPath.reset()
            shape.path.transform(drawMatrix, transformedPath)
            if (shape.fill.hasColor) {
                val c = resolveSpecColor(shape.fill)
                val a = (((c ushr 24) and 0xFF) * shape.fill.opacity * (alphaByte / 255f)).roundToInt().coerceIn(0, 255)
                if (a > 0) {
                    fillPaint.color = (c and 0x00FFFFFF) or (a shl 24)
                    canvas.drawPath(transformedPath, fillPaint)
                }
            }
            if (shape.stroke.hasColor && shape.strokeWidth > 0f) {
                val c = resolveSpecColor(shape.stroke)
                val a = (((c ushr 24) and 0xFF) * shape.stroke.opacity * (alphaByte / 255f)).roundToInt().coerceIn(0, 255)
                if (a > 0) {
                    strokePaint.color = (c and 0x00FFFFFF) or (a shl 24)
                    strokePaint.strokeWidth = (shape.strokeWidth * scaleFactor).coerceAtLeast(1f)
                    canvas.drawPath(transformedPath, strokePaint)
                }
            }
        }
    }

    private fun resolveSpecColor(spec: MiniSvgParser.SvgPaintSpec): Int {
        if (overrideTint != null) return overrideTint
        return when (spec.dynamicRef) {
            MiniSvgParser.DynamicColorRef.PRIMARY -> primaryColor
            MiniSvgParser.DynamicColorRef.SECONDARY -> secondaryColor
            MiniSvgParser.DynamicColorRef.TEXT_PRIMARY -> textPrimaryColor
            MiniSvgParser.DynamicColorRef.NONE -> spec.fixedColor
        }
    }

    override fun setAlpha(alpha: Int) {
        alphaByte = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        strokePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * 卡片 SVG 装饰叠加层：挂载到 `View.overlay`（API 18+ 原生），不增删子 View、不破坏任何卡片布局约束。
 */
class CardSvgOverlayDrawable(
    private val inner: Drawable,
    private val gravity: String,
    private val sizePx: Int,
    private val marginPx: Int
) : Drawable() {

    fun updateHostBounds(hostWidth: Int, hostHeight: Int) {
        if (hostWidth <= 0 || hostHeight <= 0) {
            setBounds(0, 0, 0, 0)
            return
        }
        setBounds(0, 0, hostWidth, hostHeight)
        if (gravity == "fill") {
            inner.setBounds(0, 0, hostWidth, hostHeight)
            return
        }
        val sz = min(sizePx, min(hostWidth, hostHeight)).coerceAtLeast(1)
        val left: Int
        val top: Int
        when (gravity) {
            "top_start" -> {
                left = marginPx
                top = marginPx
            }
            "bottom_start" -> {
                left = marginPx
                top = (hostHeight - sz - marginPx).coerceAtLeast(0)
            }
            "bottom_end" -> {
                left = (hostWidth - sz - marginPx).coerceAtLeast(0)
                top = (hostHeight - sz - marginPx).coerceAtLeast(0)
            }
            "center" -> {
                left = (hostWidth - sz) / 2
                top = (hostHeight - sz) / 2
            }
            else -> { // top_end 默认右上角
                left = (hostWidth - sz - marginPx).coerceAtLeast(0)
                top = marginPx
            }
        }
        inner.setBounds(left, top, left + sz, top + sz)
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        inner.draw(canvas)
    }

    override fun setAlpha(alpha: Int) {
        inner.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        inner.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
