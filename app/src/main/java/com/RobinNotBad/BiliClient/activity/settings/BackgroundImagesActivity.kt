package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImagePickerActivity
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.BackgroundImage
import com.RobinNotBad.BiliClient.ui.appearance.ImageGridAdapter
import com.RobinNotBad.BiliClient.ui.appearance.loadThumbnail
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomGridManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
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

        /** true = 本页改过背景图列表（加入 / 删除）。调用方据此决定要不要 `recreate()`。 */
        const val EXTRA_CHANGED = "extra_changed"
    }

    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyText: TextView
    private val adapter = ImageGridAdapter<String>(this, SPAN_COUNT, { window_width }) { path, _, image ->
        bindItem(path, image)
    }

    /** 本页是否改过列表；每次 `finish()` 都回报给设置页。 */
    private var changed = false

    /** 当前列表（顺序 = 加入顺序，也是轮换顺序）。 */
    private var paths: List<String> = emptyList()

    private val pickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val picked: List<Uri> = ImagePickerActivity.pickedUris(result.data)
        if (picked.isEmpty()) return@registerForActivityResult
        // 拷图（最多 16MB / 张）+ 尺寸校验都在后台，别卡手表 UI 线程
        CenterThreadPool.run {
            val addResult = BackgroundImage.installMany(this, picked)
            val added = addResult.added
            val error = addResult.firstError
            runOnUiThread {
                if (added > 0) changed = true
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

        val addBtn = findViewById<View>(R.id.btn_add)
        addBtn.setOnClickListener {
            try {
                pickerLauncher.launch(ImagePickerActivity.intentMulti(this))
            } catch (e: Throwable) {
                // 选图页就在本包内，正常不会触发；留兜底避免个别 ROM 的 Activity 启动限制
                MsgUtil.showMsg(getString(R.string.appearance_background_no_picker))
            }
        }
        com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar.inset(this, addBtn)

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
                changed = true
                MsgUtil.showMsg(getString(R.string.appearance_background_removed))
                refresh()
            }
        ).show()
    }

    private fun bindItem(path: String, image: ImageView) {
        loadThumbnail(image, File(path))
        image.setOnClickListener { confirmRemove(path) }
    }

    override fun finish() {
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_CHANGED, changed))
        super.finish()
    }
}
