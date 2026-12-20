package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.RobinNotBad.BiliClient.R
import com.google.android.material.card.MaterialCardView
import java.io.File
import java.util.Locale

/**
 * Layout DSL v2 原生 Android View 树渲染引擎（API 19 兼容、零反射、手表低内存友好）。
 *
 * 支持两种模式：
 * 1. **整卡重画**（[inflateVideoCard]）：按 `bind` 映射到 [VideoCardHolder] 标准 ID，
 *    自动为刻意省略的必填字段补隐藏占位控件，确保 100% 复用 Glide、长按缓存、点击跳转等宿主逻辑。
 * 2. **整页骨架重建**（[inflatePage]）：校验页面必留插槽齐全后，从零构建全新布局树，
 *    将宿主原有业务容器无损移花接木进 `slot` 槽位中，并绑定安全 `@action/<name>` 导航。
 */
object ThemeLayoutRenderer {

    /** 支持固定宽高比的轻量 FrameLayout（让 16:9 / 4:3 / 1:1 封面在任意手表屏宽下零失真）。 */
    private class AspectRatioFrameLayout(
        context: Context,
        private val aspectRatio: Float
    ) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (aspectRatio > 0.05f && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                val width = MeasureSpec.getSize(widthMeasureSpec)
                if (width > 0) {
                    val targetHeight = (width / aspectRatio).toInt().coerceAtLeast(1)
                    super.onMeasure(
                        widthMeasureSpec,
                        MeasureSpec.makeMeasureSpec(targetHeight, MeasureSpec.EXACTLY)
                    )
                    return
                }
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    /** 支持固定宽高比的轻量 ImageView（直接放在 column/row/card 中也能按比例自适应高度）。 */
    private class AspectRatioImageView(
        context: Context,
        private val aspectRatio: Float
    ) : ImageView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (aspectRatio > 0.05f && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                val width = MeasureSpec.getSize(widthMeasureSpec)
                if (width > 0) {
                    val targetHeight = (width / aspectRatio).toInt().coerceAtLeast(1)
                    super.onMeasure(
                        widthMeasureSpec,
                        MeasureSpec.makeMeasureSpec(targetHeight, MeasureSpec.EXACTLY)
                    )
                    return
                }
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    private class RenderContext(
        val context: Context,
        val activity: Activity?,
        val appearance: ResolvedAppearance,
        val filesDir: File,
        val slotViews: Map<String, View>,
        val onRefresh: (() -> Unit)?,
        val pageTitle: String?,
        val onPageTitleBound: ((TextView) -> Unit)?,
        val videoBindMode: Boolean,
        val player: ((LayoutNode, View) -> Unit)? = null,
        val boundIds: HashSet<Int> = HashSet(),
        val mountedSlots: MutableMap<String, Pair<FrameLayout, FrameLayout.LayoutParams>> = linkedMapOf(),
        val layoutOwner: String = appearance.themeId
    ) {
        val density: Float = context.resources.displayMetrics.density
        val customTypeface: Typeface? by lazy {
            val path = appearance.fontAssetPath.value
            if (path.isNotBlank()) ThemeAssetManager.loadFont(filesDir, appearance.fontOwner, path) else null
        }

        fun dp(v: Float): Int = (v * density + 0.5f).toInt()
    }

    /**
     * 渲染整页骨架并将宿主业务控件无损挂入对应 `slot`。
     * 若缺少任一必留插槽或构造异常，返回 `null`，调用方保持原版 XML 布局不动。
     */
    fun inflatePage(
        activity: Activity,
        doc: LayoutDocument,
        appearance: ResolvedAppearance,
        filesDir: File,
        slotViews: Map<String, View>,
        requiredSlots: Set<String>,
        pageTitle: String? = null,
        onPageTitleBound: ((TextView) -> Unit)? = null,
        onRefresh: (() -> Unit)? = null,
        layoutOwner: String = appearance.themeId
    ): View? {
        if (doc.validateRequiredSlots(requiredSlots).isNotEmpty()) return null
        if (requiredSlots.any { !slotViews.containsKey(it) }) return null
        val ctx = RenderContext(
            context = activity,
            activity = activity,
            appearance = appearance,
            filesDir = filesDir,
            slotViews = slotViews,
            onRefresh = onRefresh,
            pageTitle = pageTitle,
            onPageTitleBound = onPageTitleBound,
            videoBindMode = false, layoutOwner = layoutOwner
        )
        return try {
            val rootView = buildNode(doc.root, ctx, parentType = "frame")
            if (!ctx.mountedSlots.keys.containsAll(requiredSlots)) {
                return null
            }
            rootView.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            // 先在离屏树完成节点/插槽验证；构造失败不能从当前画面搬走任何原生控件。
            for ((id, mount) in ctx.mountedSlots) {
                val child = slotViews.getValue(id)
                (child.parent as? ViewGroup)?.removeView(child)
                mount.first.addView(child, mount.second)
            }
            rootView
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 渲染完全自定义的视频卡片 View 树（对接 [com.RobinNotBad.BiliClient.adapter.video.VideoCardHolder]）。
     * 主题包刻意省略的必填绑定项会自动补隐藏占位控件，确保列表滚动与绑定零崩溃。
     */
    fun inflateVideoCard(
        context: Context,
        parent: ViewGroup?,
        attachToRoot: Boolean,
        doc: LayoutDocument,
        appearance: ResolvedAppearance,
        filesDir: File, layoutOwner: String = appearance.themeId
    ): View? {
        val ctx = RenderContext(
            context = context,
            activity = context as? Activity,
            appearance = appearance,
            filesDir = filesDir,
            slotViews = emptyMap(),
            onRefresh = null,
            pageTitle = null,
            onPageTitleBound = null,
            videoBindMode = true, layoutOwner = layoutOwner
        )
        return try {
            val built = buildNode(doc.root, ctx, parentType = "recycler")
            val root = ensureRequiredVideoCardViews(built, ctx)
            val lp = buildRootLayoutParams(doc.root, ctx, parent)
            root.layoutParams = lp
            if (attachToRoot && parent != null) {
                parent.addView(root)
            }
            root
        } catch (_: Throwable) {
            null
        }
    }

    /** Scoped HUD entry point: no Activity navigation, video surface or host slots are handed to the document. */
    fun inflatePlayerHud(activity: Activity, doc: LayoutDocument, appearance: ResolvedAppearance,
                         bind: (LayoutNode, View) -> Unit): View? {
        if (doc.target != PlayerHudContract.TARGET && doc.target !in PlayerControlScene.targets) return null
        if (PlayerHudContract.validate(doc, doc.target).isNotEmpty()) return null
        val ctx = RenderContext(activity, null, appearance, activity.filesDir, emptyMap(),
            null, null, null, videoBindMode = false, player = bind)
        return try { buildNode(doc.root, ctx, "frame") } catch (_: Exception) { null }
    }

    /** Build a styled leaf from a validated menu template; the tap destination is never an author parameter. */
    internal fun menuEntry(activity: Activity, template: LayoutNode, appearance: ResolvedAppearance, label: String): TextView {
        val ctx = RenderContext(activity, null, appearance, activity.filesDir, emptyMap(),
            null, null, null, videoBindMode = false)
        return buildNode(template.copy(text = label, bind = null, action = null), ctx, "frame") as TextView
    }

    /** 补齐 VideoCardHolder 四个 lateinit 必填控件（未绑定的自动以 View.GONE 挂载，杜绝 NPE）。 */
    private fun ensureRequiredVideoCardViews(built: View, ctx: RenderContext): View {
        val missingTextIds = listOf(R.id.text_title, R.id.text_upname, R.id.text_viewcount)
            .filter { it !in ctx.boundIds && built.findViewById<View?>(it) == null }
        val missingCover = (R.id.img_cover !in ctx.boundIds && built.findViewById<View?>(R.id.img_cover) == null)
        if (missingTextIds.isEmpty() && !missingCover) return built

        val hostGroup: ViewGroup = if (built is ViewGroup) {
            built
        } else {
            FrameLayout(ctx.context).apply { addView(built) }
        }
        for (id in missingTextIds) {
            hostGroup.addView(TextView(ctx.context).apply {
                this.id = id
                visibility = View.GONE
            }, ViewGroup.LayoutParams(0, 0))
        }
        if (missingCover) {
            hostGroup.addView(ImageView(ctx.context).apply {
                this.id = R.id.img_cover
                visibility = View.GONE
            }, ViewGroup.LayoutParams(0, 0))
        }
        return hostGroup
    }

    private fun buildNode(node: LayoutNode, ctx: RenderContext, parentType: String): View {
        val view: View = when (node.type) {
            "column" -> LinearLayout(ctx.context).apply {
                orientation = LinearLayout.VERTICAL
                parseGravity(node.gravity)?.let { gravity = it }
                populateLinearChildren(this, node, ctx, isVertical = true)
            }
            "row" -> LinearLayout(ctx.context).apply {
                orientation = LinearLayout.HORIZONTAL
                parseGravity(node.gravity)?.let { gravity = it }
                populateLinearChildren(this, node, ctx, isVertical = false)
            }
            "stack" -> {
                val frame = if (node.aspectRatio > 0.05f) {
                    AspectRatioFrameLayout(ctx.context, node.aspectRatio)
                } else {
                    FrameLayout(ctx.context)
                }
                for (child in node.children) {
                    val cv = buildNode(child, ctx, parentType = "frame")
                    frame.addView(cv, buildLayoutParams(child, ctx, parentType = "frame"))
                }
                frame
            }
            "radial" -> ThemeRadialLayout(ctx.context, node).apply {
                for (child in node.children) {
                    addView(buildNode(child, ctx, "frame"), buildLayoutParams(child, ctx, "frame"))
                }
            }
            "seek" -> HudSeekBar(ctx.context)
            "grid" -> buildGrid(node, ctx)
            "card" -> buildCard(node, ctx)
            "text" -> buildText(node, ctx)
            "image" -> buildImage(node, ctx)
            "svg" -> buildSvg(node, ctx)
            "button" -> buildButton(node, ctx)
            "spacer" -> Space(ctx.context)
            "slot" -> buildSlot(node, ctx)
            else -> FrameLayout(ctx.context)
        }

        // 通用视觉属性
        applyPadding(view, node, ctx)
        if (node.minWidthDp > 0f) view.minimumWidth = ctx.dp(node.minWidthDp)
        if (node.minHeightDp > 0f) view.minimumHeight = ctx.dp(node.minHeightDp)
        if (node.alpha < 1f) view.alpha = node.alpha
        if (node.type != "card") {
            applyBackground(view, node, ctx)
            node.elevationDp?.let { ViewCompat.setElevation(view, it * ctx.density) }
        }
        if (view is ViewGroup) {
            view.clipChildren = node.clipChildren
            view.clipToPadding = node.clipChildren
        }
        // 标记为 DSL 托管节点，防止外层 AppearanceApplier 二次覆写主题精准渐变/反色文字
        if (node.type != "slot") {
            view.setTag(R.id.tag_dsl_owned_view, true)
        }
        node.id?.let { view.tag = "dsl:$it" }

        // 数据绑定 ID 映射
        applyBindMapping(view, node, ctx)
        ctx.player?.invoke(node, view)

        // 宿主安全动作绑定（任意节点均可作为可点击入口，含视觉按压反馈）
        val actionId = node.action
        val activity = ctx.activity
        if (actionId != null && activity != null) {
            view.isClickable = true
            view.isFocusable = true
            installPressFeedback(view)
            view.setOnClickListener {
                ThemeHostActions.execute(activity, actionId, ctx.onRefresh)
            }
        }
        return view
    }

    private fun populateLinearChildren(
        container: LinearLayout,
        node: LayoutNode,
        ctx: RenderContext,
        isVertical: Boolean
    ) {
        val gapPx = if (node.gapDp > 0f) ctx.dp(node.gapDp) else 0
        for ((index, child) in node.children.withIndex()) {
            val cv = buildNode(child, ctx, parentType = "linear")
            val lp = buildLayoutParams(child, ctx, parentType = "linear") as LinearLayout.LayoutParams
            if (gapPx > 0 && index > 0) {
                if (isVertical) lp.topMargin += gapPx else lp.leftMargin += gapPx
            }
            container.addView(cv, lp)
        }
    }

    private fun buildGrid(node: LayoutNode, ctx: RenderContext): View {
        val outer = LinearLayout(ctx.context).apply { orientation = LinearLayout.VERTICAL }
        val cols = node.columns.coerceIn(1, 4)
        val gapPx = if (node.gapDp > 0f) ctx.dp(node.gapDp) else 0
        val chunks = node.children.chunked(cols)
        for ((rowIdx, rowNodes) in chunks.withIndex()) {
            val rowLayout = LinearLayout(ctx.context).apply { orientation = LinearLayout.HORIZONTAL }
            val rowLp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            if (gapPx > 0 && rowIdx > 0) rowLp.topMargin = gapPx
            for ((colIdx, child) in rowNodes.withIndex()) {
                val cv = buildNode(child, ctx, parentType = "linear")
                val lp = buildLayoutParams(child, ctx, parentType = "linear") as LinearLayout.LayoutParams
                lp.width = 0
                lp.weight = if (child.weight > 0f) child.weight else 1f
                if (gapPx > 0 && colIdx > 0) lp.leftMargin += gapPx
                rowLayout.addView(cv, lp)
            }
            // 不足列数时补透明占位，保持网格对齐
            repeat(cols - rowNodes.size) {
                val ph = Space(ctx.context)
                val lp = LinearLayout.LayoutParams(0, 1, 1f)
                if (gapPx > 0) lp.leftMargin = gapPx
                rowLayout.addView(ph, lp)
            }
            outer.addView(rowLayout, rowLp)
        }
        return outer
    }

    private fun buildCard(node: LayoutNode, ctx: RenderContext): View {
        val card = MaterialCardView(ctx.context)
        val radiusDp = node.radiusDp ?: ctx.appearance.cardRadiusDp.value
        card.radius = radiusDp * ctx.density
        card.cardElevation = (node.elevationDp ?: 0f) * ctx.density
        card.useCompatPadding = false
        card.preventCornerOverlap = false

        val gradient = ThemeLayoutParser.resolveGradientSpec(node.bg, ctx.appearance)
        if (gradient != null) {
            card.setCardBackgroundColor(Color.TRANSPARENT)
            card.background = createGradientDrawable(gradient, radiusDp * ctx.density, node, ctx)
        } else {
            val bgColor = ThemeLayoutParser.resolveColorSpec(node.bg, ctx.appearance) ?: ctx.appearance.cardColor.value
            card.setCardBackgroundColor(bgColor)
        }

        val strokeDp = node.strokeDp ?: ctx.appearance.cardStrokeDp.value
        if (strokeDp > 0.05f) {
            card.strokeWidth = ctx.dp(strokeDp).coerceAtLeast(1)
            val strokeColor = ThemeLayoutParser.resolveColorSpec(node.strokeColor, ctx.appearance)
                ?: ctx.appearance.primaryColor.value
            card.setStrokeColor(ColorStateList.valueOf(strokeColor))
        } else {
            card.strokeWidth = 0
        }

        if (node.children.size == 1) {
            val child = node.children[0]
            val cv = buildNode(child, ctx, parentType = "frame")
            card.addView(cv, buildLayoutParams(child, ctx, parentType = "frame"))
        } else if (node.children.size > 1) {
            val inner = LinearLayout(ctx.context).apply { orientation = LinearLayout.VERTICAL }
            populateLinearChildren(inner, node, ctx, isVertical = true)
            card.addView(
                inner,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
        return card
    }

    private fun buildText(node: LayoutNode, ctx: RenderContext): TextView {
        val tv = TextView(ctx.context)
        if (node.text != null) tv.text = node.text
        val sp = node.textSizeSp ?: ctx.appearance.cardTitleSp.value
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, ctx.appearance.watchComfort.readableSp(sp))
        val color = ThemeLayoutParser.resolveColorSpec(node.textColor, ctx.appearance)
            ?: ctx.appearance.textPrimaryColor.value
        tv.setTextColor(color)
        val baseTf = ctx.customTypeface
        if (baseTf != null) {
            tv.setTypeface(baseTf, if (node.bold) Typeface.BOLD else Typeface.NORMAL)
        } else if (node.bold) {
            tv.setTypeface(tv.typeface, Typeface.BOLD)
        }
        if (node.singleLine) {
            tv.isSingleLine = true
            if (node.ellipsize) tv.ellipsize = TextUtils.TruncateAt.END
        } else if (node.maxLines != null) {
            tv.maxLines = node.maxLines
            if (node.ellipsize) tv.ellipsize = TextUtils.TruncateAt.END
        }
        val alignGravity = when (node.textAlign?.lowercase(Locale.ROOT)) {
            "center" -> Gravity.CENTER_HORIZONTAL
            "end", "right" -> Gravity.END
            "start", "left" -> Gravity.START
            else -> null
        }
        val mergedGravity = combineGravity(parseGravity(node.gravity), alignGravity)
        if (mergedGravity != 0) tv.gravity = mergedGravity
        return tv
    }

    private fun buildImage(node: LayoutNode, ctx: RenderContext): ImageView {
        val iv = if (node.aspectRatio > 0.05f) {
            AspectRatioImageView(ctx.context, node.aspectRatio)
        } else {
            ImageView(ctx.context)
        }
        iv.scaleType = when (node.scaleType?.lowercase(Locale.ROOT)) {
            "fit_center" -> ImageView.ScaleType.FIT_CENTER
            "fit_xy" -> ImageView.ScaleType.FIT_XY
            "center_inside" -> ImageView.ScaleType.CENTER_INSIDE
            "center" -> ImageView.ScaleType.CENTER
            else -> ImageView.ScaleType.CENTER_CROP
        }
        iv.adjustViewBounds = node.aspectRatio <= 0.05f && node.height == "wrap"
        return iv
    }

    private fun buildSvg(node: LayoutNode, ctx: RenderContext): ImageView {
        val iv = ImageView(ctx.context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val assetPath = node.svgAsset
        if (!assetPath.isNullOrBlank()) {
            val tintMode = node.svgTint?.lowercase(Locale.ROOT)
            val overrideTint = when (tintMode) {
                null, "", "none", "original" -> null
                else -> ThemeLayoutParser.resolveColorSpec(node.svgTint, ctx.appearance)
            }
            val drawable = ThemeAssetManager.loadIconDrawable(
                resources = ctx.context.resources,
                filesDir = ctx.filesDir,
                themeId = ctx.layoutOwner,
                relativePath = assetPath,
                primaryColor = ctx.appearance.primaryColor.value,
                secondaryColor = ctx.appearance.secondaryColor.value,
                textPrimaryColor = ctx.appearance.textPrimaryColor.value,
                overrideTint = overrideTint,
                alpha = node.alpha
            )
            if (drawable != null) iv.setImageDrawable(drawable)
        }
        return iv
    }

    /** 轻量手表按钮：支持纯文案、SVG+文案，零 MaterialButton 默认 inset 撑爆风险。 */
    private fun buildButton(node: LayoutNode, ctx: RenderContext): View {
        val defaultBg = node.bg ?: "\$primary"
        val bgColor = ThemeLayoutParser.resolveColorSpec(defaultBg, ctx.appearance)
            ?: ctx.appearance.primaryColor.value
        val defaultTextColor = ThemeLayoutParser.resolveColorSpec(node.textColor, ctx.appearance)
            ?: contrastOnColor(bgColor)

        if (!node.svgAsset.isNullOrBlank()) {
            val row = LinearLayout(ctx.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = parseGravity(node.gravity) ?: Gravity.CENTER
            }
            val iconSize = ctx.dp((node.textSizeSp ?: 12f) + 4f)
            val iconView = buildSvg(
                node.copy(svgTint = node.svgTint ?: if (node.textColor != null) node.textColor else formatArgb(defaultTextColor)),
                ctx
            ).apply { setTag(R.id.tag_dsl_owned_view, true) }
            row.addView(iconView, LinearLayout.LayoutParams(iconSize, iconSize))
            if (!node.text.isNullOrBlank()) {
                val tv = buildText(
                    node.copy(
                        textColor = node.textColor ?: formatArgb(defaultTextColor),
                        textSizeSp = node.textSizeSp ?: 11f,
                        singleLine = true
                    ),
                    ctx
                ).apply { setTag(R.id.tag_dsl_owned_view, true) }
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = ctx.dp(4f) }
                row.addView(tv, lp)
            }
            val effectiveNode = node.copy(bg = defaultBg, radiusDp = node.radiusDp ?: ctx.appearance.buttonRadiusDp.value)
            applyBackground(row, effectiveNode, ctx)
            return row
        }

        val tv = buildText(
            node.copy(
                textColor = node.textColor ?: formatArgb(defaultTextColor),
                textSizeSp = node.textSizeSp ?: 11f,
                bold = node.bold || true,
                singleLine = true,
                gravity = node.gravity ?: "center"
            ),
            ctx
        )
        node.hostGlyph?.let(ThemeHostGlyphs.resources::get)?.let { resource ->
            androidx.appcompat.content.res.AppCompatResources.getDrawable(ctx.context, resource)?.let { source ->
                val icon = androidx.core.graphics.drawable.DrawableCompat.wrap(source).mutate()
                androidx.core.graphics.drawable.DrawableCompat.setTint(icon, tv.currentTextColor)
                val side = ctx.dp(14f)
                icon.setBounds(0, 0, side, side)
                tv.compoundDrawablePadding = ctx.dp(3f)
                tv.setCompoundDrawablesRelative(icon, null, null, null)
            }
        }
        val effectiveNode = node.copy(bg = defaultBg, radiusDp = node.radiusDp ?: ctx.appearance.buttonRadiusDp.value)
        applyBackground(tv, effectiveNode, ctx)
        return tv
    }

    /** 将宿主原业务 View 从旧父容器安全摘除并挂入 DSL 槽位容器。 */
    private fun buildSlot(node: LayoutNode, ctx: RenderContext): View {
        val container = FrameLayout(ctx.context)
        val slotId = node.slot ?: return container
        if (slotId !in ctx.slotViews) return container
        val childLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            if (node.height == "wrap") ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT
        )
        ctx.mountedSlots[slotId] = container to childLp
        return container
    }

    private fun applyBindMapping(view: View, node: LayoutNode, ctx: RenderContext) {
        val bind = node.bind ?: return
        if (ctx.videoBindMode) {
            val targetId = when (bind) {
                "video.title" -> if (view is TextView) R.id.text_title else null
                "video.upName" -> if (view is TextView) R.id.text_upname else null
                "video.viewCount" -> if (view is TextView) R.id.text_viewcount else null
                "video.cover" -> if (view is ImageView) R.id.img_cover else null
                "video.duration" -> if (view is TextView) R.id.text_duration else null
                "video.watched" -> if (view is TextView) R.id.text_watched else null
                "video.more" -> if (view is ImageView) R.id.btn_more else null
                "video.card" -> R.id.cardView
                else -> null
            }
            if (targetId != null && ctx.boundIds.add(targetId)) {
                view.id = targetId
            }
            return
        }
        if (bind == "page.title" && view is TextView) {
            if (view.text.isNullOrBlank()) {
                val resolvedTitle = ctx.pageTitle?.takeIf { it.isNotBlank() }
                    ?: ctx.activity?.title?.toString()?.takeIf { it.isNotBlank() }
                if (resolvedTitle != null) view.text = resolvedTitle
            }
            ctx.onPageTitleBound?.invoke(view)
        }
    }

    private fun applyBackground(view: View, node: LayoutNode, ctx: RenderContext) {
        val hasRadius = (node.radiusDp ?: 0f) > 0f
        val hasStroke = (node.strokeDp ?: 0f) > 0f
        val gradient = ThemeLayoutParser.resolveGradientSpec(node.bg, ctx.appearance)
        if (gradient != null) {
            val radiusPx = (node.radiusDp ?: 0f) * ctx.density
            view.background = createGradientDrawable(gradient, radiusPx, node, ctx)
            return
        }
        val bgColor = ThemeLayoutParser.resolveColorSpec(node.bg, ctx.appearance)
        if (bgColor == null && !hasStroke) return
        if (hasRadius || hasStroke) {
            val gd = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = (node.radiusDp ?: 0f) * ctx.density
                setColor(bgColor ?: Color.TRANSPARENT)
                if (hasStroke) {
                    val sc = ThemeLayoutParser.resolveColorSpec(node.strokeColor, ctx.appearance)
                        ?: ctx.appearance.primaryColor.value
                    setStroke(ctx.dp(node.strokeDp!!).coerceAtLeast(1), sc)
                }
            }
            view.background = gd
        } else if (bgColor != null) {
            view.setBackgroundColor(bgColor)
        }
    }

    private fun createGradientDrawable(
        gradient: ResolvedGradientSpec,
        radiusPx: Float,
        node: LayoutNode,
        ctx: RenderContext
    ): GradientDrawable {
        val orientation = when (gradient.direction) {
            "bt" -> GradientDrawable.Orientation.BOTTOM_TOP
            "lr" -> GradientDrawable.Orientation.LEFT_RIGHT
            "rl" -> GradientDrawable.Orientation.RIGHT_LEFT
            "tl_br" -> GradientDrawable.Orientation.TL_BR
            "tr_bl" -> GradientDrawable.Orientation.TR_BL
            else -> GradientDrawable.Orientation.TOP_BOTTOM
        }
        return GradientDrawable(orientation, gradient.colors).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            val strokeDp = node.strokeDp ?: 0f
            if (strokeDp > 0.05f) {
                val sc = ThemeLayoutParser.resolveColorSpec(node.strokeColor, ctx.appearance)
                    ?: ctx.appearance.primaryColor.value
                setStroke(ctx.dp(strokeDp).coerceAtLeast(1), sc)
            }
        }
    }

    private fun applyPadding(view: View, node: LayoutNode, ctx: RenderContext) {
        val base = node.paddingDp ?: 0f
        val h = node.paddingHDp ?: base
        val v = node.paddingVDp ?: base
        val l = ctx.dp(node.paddingStartDp ?: h)
        val t = ctx.dp(node.paddingTopDp ?: v)
        val r = ctx.dp(node.paddingEndDp ?: h)
        val b = ctx.dp(node.paddingBottomDp ?: v)
        if (l != 0 || t != 0 || r != 0 || b != 0) {
            view.setPadding(l, t, r, b)
        }
    }

    private fun buildRootLayoutParams(
        node: LayoutNode,
        ctx: RenderContext,
        parent: ViewGroup?
    ): ViewGroup.MarginLayoutParams {
        val w = parseSize(node.width, ctx, defaultSize = ViewGroup.LayoutParams.MATCH_PARENT)
        val h = parseSize(node.height, ctx, defaultSize = ViewGroup.LayoutParams.WRAP_CONTENT)
        val lp = ViewGroup.MarginLayoutParams(w, h)
        applyMargins(lp, node, ctx)
        return lp
    }

    private fun buildLayoutParams(
        node: LayoutNode,
        ctx: RenderContext,
        parentType: String
    ): ViewGroup.MarginLayoutParams {
        val defaultW = if (node.type == "card" || node.type == "slot" || node.type == "grid") {
            ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            ViewGroup.LayoutParams.WRAP_CONTENT
        }
        val w = parseSize(node.width, ctx, defaultSize = defaultW)
        val h = parseSize(node.height, ctx, defaultSize = ViewGroup.LayoutParams.WRAP_CONTENT)
        return when (parentType) {
            "linear" -> LinearLayout.LayoutParams(w, h, node.weight).apply {
                parseGravity(node.layoutGravity)?.let { gravity = it }
                applyMargins(this, node, ctx)
            }
            else -> FrameLayout.LayoutParams(w, h).apply {
                parseGravity(node.layoutGravity)?.let { gravity = it }
                applyMargins(this, node, ctx)
            }
        }
    }

    private fun applyMargins(lp: ViewGroup.MarginLayoutParams, node: LayoutNode, ctx: RenderContext) {
        val base = node.marginDp ?: 0f
        val h = node.marginHDp ?: base
        val v = node.marginVDp ?: base
        val l = ctx.dp(node.marginStartDp ?: h)
        val t = ctx.dp(node.marginTopDp ?: v)
        val r = ctx.dp(node.marginEndDp ?: h)
        val b = ctx.dp(node.marginBottomDp ?: v)
        lp.setMargins(l, t, r, b)
    }

    private fun parseSize(spec: String, ctx: RenderContext, defaultSize: Int): Int {
        val clean = spec.trim().lowercase(Locale.ROOT)
        return when (clean) {
            "match", "match_parent", "fill" -> ViewGroup.LayoutParams.MATCH_PARENT
            "wrap", "wrap_content" -> ViewGroup.LayoutParams.WRAP_CONTENT
            "0", "0dp" -> 0
            else -> {
                val num = clean.removeSuffix("dp").toFloatOrNull()
                if (num != null) ctx.dp(num.coerceIn(0f, 800f)) else defaultSize
            }
        }
    }

    private fun parseGravity(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        var acc = 0
        for (part in raw.lowercase(Locale.ROOT).split("|", ",", " ")) {
            val flag = when (part.trim()) {
                "center" -> Gravity.CENTER
                "center_horizontal" -> Gravity.CENTER_HORIZONTAL
                "center_vertical" -> Gravity.CENTER_VERTICAL
                "top" -> Gravity.TOP
                "bottom" -> Gravity.BOTTOM
                "start", "left" -> Gravity.START
                "end", "right" -> Gravity.END
                "top_start" -> Gravity.TOP or Gravity.START
                "top_end" -> Gravity.TOP or Gravity.END
                "bottom_start" -> Gravity.BOTTOM or Gravity.START
                "bottom_end" -> Gravity.BOTTOM or Gravity.END
                else -> 0
            }
            acc = acc or flag
        }
        return if (acc != 0) acc else null
    }

    private fun combineGravity(a: Int?, b: Int?): Int = (a ?: 0) or (b ?: 0)

    private fun installPressFeedback(view: View) {
        val baseAlpha = view.alpha
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.alpha = (baseAlpha * 0.72f).coerceIn(0.2f, 1f)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.alpha = baseAlpha
            }
            false
        }
    }

    private fun contrastOnColor(bgColor: Int): Int {
        val r = Color.red(bgColor) / 255.0
        val g = Color.green(bgColor) / 255.0
        val b = Color.blue(bgColor) / 255.0
        val luma = 0.2126 * r + 0.7152 * g + 0.0722 * b
        return if (luma > 0.56) 0xFF10141A.toInt() else 0xFFFFFFFF.toInt()
    }

    private fun formatArgb(color: Int): String = String.format(Locale.ROOT, "#%08X", color)
}
