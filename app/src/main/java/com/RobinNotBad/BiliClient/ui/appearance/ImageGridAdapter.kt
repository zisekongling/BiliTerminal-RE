package com.RobinNotBad.BiliClient.ui.appearance

import android.content.Context
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy

/**
 * 选图页（[com.RobinNotBad.BiliClient.activity.ImagePickerActivity]）与背景图管理页共用的方形缩略图网格。
 *
 * 两页原先各写了一份**近逐字重复**的 adapter：格子边长、缩放、内边距、内容描述、Glide 参数全一样，
 * 只有「数据从哪来」和「点一下干什么」不同。重复的那份改一边忘一边时会静默漂移（比如一边改成
 * RGB_565、另一边忘了），所以收成一个泛型 adapter，差异走 [bind]。
 *
 * @param context 用来取内容描述文案
 * @param spanCount 列数
 * @param windowWidth 列表还没布局完（`parent.width == 0`）时的兜底宽度；传 lambda 是因为
 *   adapter 常在 Activity 字段里构造，那时 `window_width` 还是 0
 * @param bind 绑一项：加载缩略图 + 点按行为
 */
class ImageGridAdapter<T>(
    private val context: Context,
    private val spanCount: Int,
    private val windowWidth: () -> Int,
    private val bind: (item: T, position: Int, image: ImageView) -> Unit
) : RecyclerView.Adapter<ImageGridAdapter.Holder>() {

    private val items = ArrayList<T>()

    fun submit(list: List<T>) {
        items.clear()
        items.addAll(list)
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    class Holder(val image: ImageView) : RecyclerView.ViewHolder(image)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        // 正方形格子：边长 = 可用宽度 / 列数（RecyclerView 的左右 padding 要扣掉）。
        // 列表还没布局完时 width 为 0，退回内容区宽度（BaseActivity 已扣掉界面边距）
        val width = parent.width.takeIf { it > 0 } ?: windowWidth()
        val size = ((width - parent.paddingLeft - parent.paddingRight) / spanCount).coerceAtLeast(1)
        val image = ImageView(parent.context)
        image.layoutParams = ViewGroup.MarginLayoutParams(size, size)
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        image.setPadding(2, 2, 2, 2)
        image.contentDescription = context.getString(R.string.text_image_picker_item)
        return Holder(image)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        bind(items[position], position, holder.image)
    }

    override fun getItemCount(): Int = items.size
}

/**
 * 加载一张缩略图：手表内存小，统一 RGB_565 + 资源级磁盘缓存，边长跟格子走。
 *
 * @param model Glide 能认的数据源（`Uri` / `File` / url 都行）
 */
fun loadThumbnail(image: ImageView, model: Any?) {
    val size = image.layoutParams.width.coerceAtLeast(1)
    GlideUtil.with(image)
        .asDrawable()
        .load(model)
        .override(size, size)
        .centerCrop()
        .format(DecodeFormat.PREFER_RGB_565)
        .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
        .into(image)
}
