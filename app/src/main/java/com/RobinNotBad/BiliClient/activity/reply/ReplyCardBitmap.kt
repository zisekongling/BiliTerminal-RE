package com.RobinNotBad.BiliClient.activity.reply

import android.content.Context
import android.graphics.*
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.bumptech.glide.Glide
import java.io.File
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.google.android.material.R as MaterialR

internal fun replyCardColors(context: Context): CardColors {
    val strict = if (UiStyle.isStrict()) StrictCardRoles(
        ThemeAttrs.color(context, MaterialR.attr.colorSurface),
        ThemeAttrs.color(context, MaterialR.attr.colorSurfaceContainer),
        ThemeAttrs.color(context, MaterialR.attr.colorSurfaceContainerHigh),
        ThemeAttrs.color(context, MaterialR.attr.colorOnSurface),
        ThemeAttrs.color(context, MaterialR.attr.colorOnSurfaceVariant),
        ThemeAttrs.color(context, MaterialR.attr.colorPrimary),
        ThemeAttrs.color(context, MaterialR.attr.colorPrimaryContainer),
        ThemeAttrs.color(context, MaterialR.attr.colorOnPrimaryContainer)
    ) else null
    return CardColors(ColorScheme.PRIMARY, ColorScheme.SECONDARY, ColorScheme.BACKGROUND,
        ColorMode.isLight(), strict)
}

/** 工作线程一次只持有一张输出图。Glide 资源只在同步绘制期间借用。 */
internal class ReplyCardBitmap(private val context: Context, private val card: ReplyCard) : ReplyCard.Page {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private lateinit var canvas: Canvas
    private var bitmap: Bitmap? = null

    fun write(file: File) {
        try {
            card.draw(this)
            file.outputStream().buffered().use {
                check(checkNotNull(bitmap).compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap?.recycle()
            bitmap = null
        }
    }

    override fun start(height: Int) {
        val result = Bitmap.createBitmap(1080, height, Bitmap.Config.RGB_565)
        bitmap = result
        canvas = Canvas(result)
        if (card.colors.strict != null) {
            canvas.drawColor(card.colors.start or Color.BLACK)
            return
        }
        paint.isDither = true
        paint.shader = LinearGradient(0f, 0f, 1080f, height.toFloat(),
            intArrayOf(card.colors.start or Color.BLACK, card.colors.end or Color.BLACK), null, Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        paint.shader = null
    }

    override fun box(x: Int, y: Int, w: Int, h: Int, radius: Int, color: Int) {
        paint.color = color or Color.BLACK
        rect.set(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
        if (radius == 0) canvas.drawRect(rect, paint)
        else canvas.drawRoundRect(rect, radius.toFloat(), radius.toFloat(), paint)
    }

    private fun type(size: Int, bold: Boolean) {
        paint.textSize = size.toFloat()
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    override fun width(text: String, size: Int, bold: Boolean): Float {
        type(size, bold)
        return paint.measureText(text)
    }

    override fun text(value: String, x: Int, baseline: Int, size: Int, color: Int, bold: Boolean) {
        type(size, bold)
        paint.color = color or Color.BLACK
        canvas.drawText(value, x.toFloat(), baseline.toFloat(), paint)
    }

    override fun logo(x: Int, y: Int, side: Int) {
        val icon = context.packageManager.getApplicationIcon(context.applicationInfo)
        val scale = side.toFloat() / maxOf(1, icon.intrinsicWidth, icon.intrinsicHeight)
        val dx = (side - (icon.intrinsicWidth * scale).toInt()) / 2
        val dy = (side - (icon.intrinsicHeight * scale).toInt()) / 2
        icon.setBounds(x + dx, y + dy, x + side - dx, y + side - dy)
        icon.draw(canvas)
    }

    override fun image(avatar: Boolean, x: Int, y: Int, w: Int, h: Int, radius: Int): Boolean {
        val source = (if (avatar) card.avatar else card.video?.cover)?.takeIf { it.isNotBlank() } ?: return false
        val manager = Glide.with(context)
        val url = if (avatar) GlideUtil.url(source) else GlideUtil.url_hq(source)
        val target = manager.asBitmap().load(url).onlyRetrieveFromCache(true).disallowHardwareConfig()
            .centerCrop().submit(w, h)
        return try {
            val image = target.get()
            val shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shader.setLocalMatrix(Matrix().apply { setTranslate(x.toFloat(), y.toFloat()) })
            paint.shader = shader
            box(x, y, w, h, radius, 0xffffff)
            true
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw e
        } catch (_: Exception) {
            false
        } finally {
            paint.shader = null
            manager.clear(target)
        }
    }
}
