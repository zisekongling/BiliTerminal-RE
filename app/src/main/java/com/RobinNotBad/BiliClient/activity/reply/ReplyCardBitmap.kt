package com.RobinNotBad.BiliClient.activity.reply

import android.content.Context
import com.RobinNotBad.BiliClient.R
import android.graphics.*
import android.os.SystemClock
import java.net.URI
import java.util.concurrent.TimeUnit
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.bumptech.glide.Glide
import com.bumptech.glide.request.FutureTarget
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
    private val assets = mutableMapOf<Pair<Boolean, String>, Bitmap>()

    /** 仅取 B 站图床的 HTTPS 图片；最终静态 PNG 中不包含请求地址。 */
    private fun assetUrl(source: String): String? {
        val https = when {
            source.startsWith("//") -> "https:$source"
            source.startsWith("http://") -> "https://" + source.removePrefix("http://")
            else -> source
        }
        val uri = try { URI(https) } catch (_: Exception) { return null }
        val host = uri.host?.lowercase(java.util.Locale.ROOT) ?: return null
        if (uri.scheme != "https" || uri.userInfo != null || uri.port !in listOf(-1, 443) ||
            !(host == "hdslb.com" || host.endsWith(".hdslb.com") ||
                host == "biliimg.com" || host.endsWith(".biliimg.com"))) return null
        return https
    }

    private fun prepareAssets() {
        val manager = Glide.with(context)
        val deadline = SystemClock.elapsedRealtime() + 15000
        val emotes = card.emotes.filter { it.name.isNotEmpty() && card.body.contains(it.name) }
            .map { it.url }.distinct().take(24).map { true to it }
        val pictures = card.pictures.distinct().take(9).map { false to it }
        val (picW, picH) = ReplyCard.imageSlotSize(card.pictures.size)
        // 交错排队，图片和表情都能尽快启动；每批最多四张，并共享总截止时间。
        val requests = (0 until maxOf(emotes.size, pictures.size)).flatMap { i ->
            listOfNotNull(emotes.getOrNull(i), pictures.getOrNull(i))
        }
        for (batch in requests.chunked(4)) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val batchDeadline = minOf(deadline, SystemClock.elapsedRealtime() + 4000)
            if (batchDeadline <= SystemClock.elapsedRealtime()) break
            val targets = mutableListOf<Pair<Pair<Boolean, String>, FutureTarget<Bitmap>>>()
            try {
                for ((emote, source) in batch) {
                    val raw = assetUrl(source) ?: continue
                    val url = if (emote) raw else GlideUtil.url_hq(raw)
                    val target = manager.asBitmap().load(url).disallowHardwareConfig()
                        .skipMemoryCache(true).fitCenter().submit(if (emote) 128 else picW, if (emote) 128 else picH)
                    targets.add((emote to source) to target)
                }
                for ((key, target) in targets) {
                    try {
                        val remaining = (batchDeadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)
                        val decoded = target.get(remaining, TimeUnit.MILLISECONDS)
                        // 只持有自有位图，归还 Glide target 后仍能安全绘制。
                        decoded.copy(Bitmap.Config.ARGB_8888, false)?.let { assets[key] = it }
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw e
                    } catch (_: Exception) {
                        // 表情回退原文字，附图绘制失败占位，其余资源继续。
                    }
                }
            } finally {
                targets.forEach { (_, target) -> manager.clear(target) }
            }
        }
    }

    override fun missingImage() = context.getString(R.string.reply_card_attachment_missing)

    override fun hasEmote(url: String) = assets.containsKey(true to url)

    override fun asset(url: String, emote: Boolean, x: Int, y: Int, w: Int, h: Int): Boolean {
        val image = assets[emote to url] ?: return false
        val scale = minOf(w.toFloat() / image.width, h.toFloat() / image.height)
        val dw = image.width * scale
        val dh = image.height * scale
        rect.set(x + (w - dw) / 2, y + (h - dh) / 2, x + (w + dw) / 2, y + (h + dh) / 2)
        paint.shader = null
        paint.color = Color.WHITE
        canvas.drawBitmap(image, null, rect, paint)
        return true
    }

    fun write(file: File) {
        try {
            if (card.body.length > 4096 || card.pictures.size > 9) throw ReplyCard.TooLong()
            prepareAssets()
            card.draw(this)
            file.outputStream().buffered().use {
                check(checkNotNull(bitmap).compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap?.recycle()
            bitmap = null
            assets.values.forEach { it.recycle() }
            assets.clear()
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
