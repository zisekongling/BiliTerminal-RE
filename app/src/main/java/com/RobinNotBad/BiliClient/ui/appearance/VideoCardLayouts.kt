package com.RobinNotBad.BiliClient.ui.appearance

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.theme.ComponentRenderer
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeAssetManager
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeLayoutRenderer
import com.RobinNotBad.BiliClient.util.view.WatchChrome

/**
 * 视频卡片布局的唯一出口（反馈 #481）。
 *
 * <p>列表条目的布局在 `onCreateViewHolder` 里 inflate，一处写死 `R.layout.cell_video_list` 就意味着
 * 换样式必须改遍所有调用点；集中到这里之后，「视频卡片样式」设置只需 [CardStyle] 一个判据。
 *
 * <p>**所有布局的 id 必须完全一致**（`cardView` / `img_cover` / `text_title` / `text_viewcount` /
 * `text_upname` / `text_duration` / `extra_text`）：`adapter/video/VideoCardHolder` 按 id findViewById，
 * 而那些 id 是跨包事实协议（见 `docs/architecture-map.md` 第 7 节），换布局不许换 id。
 * `btn_more`（26.12.10）只有「还原B站」的两份布局有，holder 按可空处理——旧档位没有竖直三点，也就没有这个按钮。
 */
object VideoCardLayouts {
    /**
     * 卡片的两种形态，只有「还原B站」档区分。
     *
     * - [GRID] 对应手机端 B 站推荐页那种卡（封面在上 16:9、标题与作者在封面下方），只在推荐页用；
     * - [LIST] 对应其余列表（左封面、右侧标题与元信息、最右竖直三点）。
     *
     * 紧凑 / 大图两档忽略这个参数，永远按各自那一份布局走。
     */
    enum class Variant { LIST, GRID }

    /**
     * 按当前设置 inflate 一张视频卡片。
     *
     * @param attachToRoot 为 true 时返回的 View **已经挂在** parent 上（投稿页预览就是这种用法），
     *                     此时 [VideoCardHolder] 应拿返回的 View 本身；为 false 时返回游离的条目视图。
     * @param variant      想要的形态，见 [Variant]；默认 [Variant.LIST]，即「除了推荐页都用横向卡」。
     */
    fun inflateCard(
        inflater: LayoutInflater,
        parent: ViewGroup?,
        attachToRoot: Boolean = false,
        variant: Variant = Variant.LIST
    ): View {
        tryInflateDslCard(inflater, parent, attachToRoot, variant)?.let {
            return it.also { WatchChrome.capDescendants(it) }
        }
        val layoutRes = when {
            CardStyle.isBili() && variant == Variant.GRID -> R.layout.cell_video_bili_grid
            CardStyle.isBili() -> R.layout.cell_video_bili_list
            CardStyle.isBig() -> R.layout.cell_video_big
            else -> R.layout.cell_video_list
        }
        return inflater.inflate(layoutRes, parent, attachToRoot).also { WatchChrome.capDescendants(it) }
    }

    /**
     * Layout DSL v2 整卡重画钩子：
     * - 未安装/未启用外部主题包时在第一行零开销短路返回 null；
     * - 支持按形态精准定制 `item.video_card.grid` / `item.video_card.list`，未配置时回落 `item.video_card`；
     * - 解析后的文档取自 [ThemeAssetManager.loadLayout] 内存缓存，列表滚动零磁盘与 JSON 开销。
     */
    private fun tryInflateDslCard(
        inflater: LayoutInflater,
        parent: ViewGroup?,
        attachToRoot: Boolean,
        variant: Variant
    ): View? {
        val ctx = inflater.context ?: return null
        val appearance = ComponentRenderer.activeAppearanceOrNull(ctx) ?: return null
        val layouts = appearance.layoutOverrides
        if (layouts.isEmpty()) return null
        val variantKey = if (variant == Variant.GRID) "item.video_card.grid" else "item.video_card.list"
        val key = if (variantKey in layouts) variantKey else "item.video_card"
        val relPath = layouts[key] ?: return null
        val filesDir = try {
            ctx.filesDir
        } catch (_: Throwable) {
            return null
        } ?: return null
        val doc = ThemeAssetManager.loadLayout(filesDir, appearance.layoutOwner(key), relPath)
            ?.forScreen(appearance.screen) ?: return null
        return ThemeLayoutRenderer.inflateVideoCard(
            context = ctx,
            parent = parent,
            attachToRoot = attachToRoot,
            doc = doc,
            appearance = appearance,
            filesDir = filesDir, layoutOwner = appearance.layoutOwner(key)
        )
    }
}
