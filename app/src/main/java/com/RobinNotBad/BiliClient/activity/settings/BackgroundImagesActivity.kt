package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImagePickerActivity
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.BackgroundImage
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomGridManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import java.io.File

/**
 * 已选背景图管理页（26.12.14）：三列缩略图，点一张删一张，底部「添加图片」继续加。
 *
 * 只被设置页「背景与字体 → 管理已选背景图」拉起，不导出（见 AndroidManifest）。
 * 与内置选图页共用 [ImagePickerActivity] 的多选模式，结果同样是一次拷进私有目录，
 * 所以本页也不申请存储权限。
 */
class BackgroundImagesActivity : BaseActivity() {

    companion object {
        private const val SPAN_COUNT = 3
    }

    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyText: TextView
    private val adapter = ImageAdapter()

    /** 当前列表（顺序 = 加入顺序，也是轮换顺序）。 */
    private var paths: List<String> = emptyList()

    private val pickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        @Suppress("DEPRECATION")
        val picked: List<Uri> = data.getParcelableArrayListExtra<Uri>(ImagePickerActivity.EXTRA_RESULT_URIS)
            ?: listOfNotNull(data.data)
        if (picked.isEmpty()) return@registerForActivityResult
        // 拷图（最多 16MB / 张）+ 尺寸校验都在后台，别卡手表 UI 线程
        CenterThreadPool.run {
            val addResult = BackgroundImage.installMany(this, picked)
            val added = addResult.added
            val error = addResult.firstError
            runOnUiThread {
                // 张数一律用真实成功数：部分 / 全部失败时不能说「已加入 N 张」
                MsgUtil.showMsg(
                    when {
                        error == null -> getString(R.string.appearance_background_added, added)
                        added > 0 -> getString(R.string.appearance_background_added_partial, added, error)
                        else -> getString(R.string.appearance_background_failed, error)
                    }
                )
                refresh()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_background_images)

        recyclerView = findViewById(R.id.recyclerView)
        emptyText = findViewById(R.id.empty)
        recyclerView.layoutManager = CustomGridManager(this, SPAN_COUNT)
        recyclerView.adapter = adapter

        findViewById<View>(R.id.btn_add).setOnClickListener {
            try {
                pickerLauncher.launch(ImagePickerActivity.intentMulti(this))
            } catch (e: Throwable) {
                // 选图页就在本包内，正常不会触发；留兜底避免个别 ROM 的 Activity 启动限制
                MsgUtil.showMsg(getString(R.string.appearance_background_no_picker))
            }
        }

        refresh()
    }

    private fun refresh() {
        paths = BackgroundImage.paths()
        adapter.submit(paths)
        val hasImage = paths.isNotEmpty()
        emptyText.visibility = if (hasImage) View.GONE else View.VISIBLE
        recyclerView.visibility = if (hasImage) View.VISIBLE else View.GONE
    }

    /** 点一张就删一张，删之前确认一次（不可恢复）。 */
    private fun confirmRemove(path: String) {
        TerminalDialog.confirm(
            this,
            message = getString(R.string.appearance_background_remove_confirm),
            onConfirm = {
                BackgroundImage.remove(this, path)
                MsgUtil.showMsg(getString(R.string.appearance_background_removed))
                refresh()
            }
        ).show()
    }

    private inner class ImageAdapter : RecyclerView.Adapter<ImageAdapter.Holder>() {

        private var items: List<String> = emptyList()

        fun submit(list: List<String>) {
            items = list
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        inner class Holder(val image: ImageView) : RecyclerView.ViewHolder(image)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            // 正方形格子：边长 = 可用宽度 / 列数（RecyclerView 的左右 padding 要扣掉）
            val width = parent.width.takeIf { it > 0 } ?: window_width
            val size = ((width - parent.paddingLeft - parent.paddingRight) / SPAN_COUNT).coerceAtLeast(1)
            val image = ImageView(parent.context)
            image.layoutParams = ViewGroup.MarginLayoutParams(size, size)
            image.scaleType = ImageView.ScaleType.CENTER_CROP
            image.setPadding(2, 2, 2, 2)
            image.contentDescription = getString(R.string.text_image_picker_item)
            return Holder(image)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val path = items[position]
            val size = holder.image.layoutParams.width.coerceAtLeast(1)
            GlideUtil.with(holder.image)
                .asDrawable()
                .load(File(path))
                .override(size, size)
                .centerCrop()
                // 手表内存小：缩略图用 RGB_565，与选图页一致
                .format(DecodeFormat.PREFER_RGB_565)
                .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
                .into(holder.image)
            holder.image.setOnClickListener { confirmRemove(path) }
        }

        override fun getItemCount(): Int = items.size
    }
}
