package com.RobinNotBad.BiliClient.activity.video.local

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.DeviceVideoFormat
import com.RobinNotBad.BiliClient.util.FileBrowserPolicy
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.IncomingMediaResolver
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.view.TextButtonColors
import com.google.android.material.button.MaterialButton
import java.io.IOException

/**
 * 本机视频（反馈 #485）：缓存页底栏「本机」进来的页面，直接列 MediaStore 里的视频。
 *
 * <p>为什么需要这一页：反馈里大量「找不到存储权限 / 看不了本地视频」。缓存页只能看到本应用
 * 自己缓存的文件，用户从浏览器或别的应用下载的视频根本不在那里；手表上又没有能用的文件管理器，
 * 结果就是「本机明明有视频却打不开」。
 *
 * <p>权限口径（上一轮和用户谈定，别再改）：
 * - 清单里**不加** READ_MEDIA_VIDEO。Android 13 起没有媒体权限的应用，MediaStore 只返回它
 *   自己产出的文件，所以本页在 13+ 只列得到本应用保存的视频——这一点写在页内提示里，
 *   而不是假装能看全部；
 * - 12 及以下能拿到 READ_EXTERNAL_STORAGE 就列全量，进页面时申请一次；
 * - 不论哪个版本，「选片」都走系统选择器（OpenDocument / SAF，零权限），选中即播。
 *
 * <p>播放链路：MediaStore 的 content:// Uri 交给 IncomingMediaResolver 换成能喂 ijk 的本地路径
 * （分区存储下常常是复制一份到 cacheDir/incoming_video/，上限 4GiB、TTL 一天、不留进缓存列表）。
 * 复制几百 MB 要几十秒，所以期间盖一条「正在准备视频…」并挡住重复点击。
 */
class DeviceVideoListActivity : BaseActivity() {

    private companion object {
        const val TAG = "DeviceVideo"
    }

    /** MediaStore 的一行。uri 现算，避免把 content:// 字符串塞进数据里再解析回来。 */
    private data class DeviceVideo(
        val id: Long,
        val displayName: String,
        val durationMs: Long,
        val sizeBytes: Long,
        val modifiedMs: Long
    ) {
        val uri: Uri
            get() = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
    }

    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyText: TextView
    private lateinit var hintText: TextView
    private lateinit var preparingText: TextView

    private val adapter = VideoAdapter()

    /** 准备中：挡住重复点击，否则连点几次会把同一部片子复制好几份进缓存目录。 */
    private var preparing = false

    /** 运行时权限只影响「列表里能看到哪些」，给了就重新查一遍。 */
    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { loadVideos() }

    /** 系统选择器（SAF）的结果：与列表里的条目走同一条「解析 → 播放」链路。 */
    private val pickLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) openUri(uri, null)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_device_video)

        recyclerView = findViewById(R.id.recyclerView)
        emptyText = findViewById(R.id.empty)
        hintText = findViewById(R.id.limited_hint)
        preparingText = findViewById(R.id.preparing)

        recyclerView.layoutManager = CustomLinearManager(this)
        recyclerView.adapter = adapter
        adapter.onClick = { openVideo(it) }

        val pickBtn = findViewById<MaterialButton>(R.id.btnPick)
        pickBtn.setOnClickListener { openSystemPicker() }
        // TextButton 状态列表里的 ?attr 在 API 21/22 解析不了（会退成框架哨兵红），在这里统一兜住
        TextButtonColors.apply(pickBtn)
        com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar.inset(this, pickBtn)

        // Android 13 起本应用只列得到自己保存的视频：这条口径在页内明示，不能只在列表为空时说；
        // Android 12 及以下该提示永不显示，改挂到顶栏下让圆屏渐隐能正常从屏幕顶端出发。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hintText.visibility = View.VISIBLE
        } else {
            (recyclerView.layoutParams as? android.widget.RelativeLayout.LayoutParams)?.let { lp ->
                lp.addRule(android.widget.RelativeLayout.BELOW, R.id.top)
                recyclerView.layoutParams = lp
            }
            (emptyText.layoutParams as? android.widget.RelativeLayout.LayoutParams)?.let { lp ->
                lp.addRule(android.widget.RelativeLayout.BELOW, R.id.top)
                emptyText.layoutParams = lp
            }
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && !FileUtil.hasReadStorage(this)) {
            // 6.0 以下安装即授予，checkSelfPermission 恒为 GRANTED，不会走到这里
            permissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        } else {
            loadVideos()
        }
    }

    private fun loadVideos() {
        showEmpty(getString(R.string.device_video_loading))
        CenterThreadPool.run {
            val videos = try {
                queryVideos()
            } catch (e: Exception) {
                // 个别 ROM 的 MediaStore 不完整，查询会直接抛；这时「选片」仍然可用
                Logu.e(TAG, "读取本机视频失败：" + e.message)
                null
            }
            CenterThreadPool.runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    videos == null -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) hintText.visibility = View.VISIBLE
                        showEmpty(getString(R.string.device_video_failed))
                    }
                    videos.isEmpty() -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            // 空态时把口径说明只放在 full-height 的 emptyText 里，避免顶部 hint 占掉小屏一半高度导致裁切
                            hintText.visibility = View.GONE
                        }
                        showEmpty(emptyReason())
                    }
                    else -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) hintText.visibility = View.VISIBLE
                        adapter.submit(videos)
                        emptyText.visibility = View.GONE
                        recyclerView.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    /** 空表的原因分开说：13+ 只看得到自己保存的 / 没给权限 / 这台设备真的没有视频。 */
    private fun emptyReason(): String = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            getString(R.string.device_video_limited_hint)
        !FileUtil.hasReadStorage(this) -> getString(R.string.device_video_no_permission)
        else -> getString(R.string.device_video_empty)
    }

    /**
     * 查 MediaStore.Video（API 19 起就在，老系统走的就是这条兼容路径）。
     *
     * 排序用 DATE_MODIFIED 而不是 DATE_ADDED：用户更关心「最近动过的片子」，
     * 而且部分 ROM 的 DATE_ADDED 对复制进来的文件是 0。
     */
    private fun queryVideos(): List<DeviceVideo> {
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_MODIFIED
        )
        val result = ArrayList<DeviceVideo>()
        contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            MediaStore.Video.Media.DATE_MODIFIED + " DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
            val durationCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
            val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
            val modifiedCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED)
            while (cursor.moveToNext()) {
                result.add(
                    DeviceVideo(
                        id = cursor.getLong(idCol),
                        displayName = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else "",
                        durationMs = if (durationCol >= 0) cursor.getLong(durationCol) else 0L,
                        sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L,
                        // DATE_MODIFIED 的单位是秒（MediaStore 的老坑），换个单位再格式化
                        modifiedMs = if (modifiedCol >= 0) cursor.getLong(modifiedCol) * 1000L else 0L
                    )
                )
            }
        }
        return result
    }

    /** 次要信息：时长 · 大小 · 修改时间；任何一项取不到就写「未知」，不留空段。 */
    private fun subtitleOf(video: DeviceVideo): String {
        val unknown = getString(R.string.device_video_unknown)
        val duration = DeviceVideoFormat.duration(video.durationMs).ifEmpty { unknown }
        val size = if (video.sizeBytes > 0) FileBrowserPolicy.formatSize(video.sizeBytes) else unknown
        val date = DeviceVideoFormat.date(video.modifiedMs).ifEmpty { unknown }
        return getString(R.string.device_video_subtitle, duration, size, date)
    }

    private fun openVideo(video: DeviceVideo) {
        openUri(video.uri, DeviceVideoFormat.title(video.displayName))
    }

    /**
     * 把 Uri 换成能播放的本地路径。复制可能很久，所以放在 [CenterThreadPool] 上跑，
     * 期间只留一条「正在准备视频…」——这里不做可取消，复制中途取消只会留下半截文件。
     */
    private fun openUri(uri: Uri, fallbackTitle: String?) {
        if (preparing) return
        preparing = true
        preparingText.visibility = View.VISIBLE
        CenterThreadPool.run {
            var resolved: IncomingMediaResolver.Resolved? = null
            var reason: String? = null
            try {
                resolved = IncomingMediaResolver.resolve(this@DeviceVideoListActivity, uri)
            } catch (e: IOException) {
                // resolve() 抛的 IOException 文案本身就是给用户看的原因（空间不足 / 没读权限 / 超过上限）
                reason = e.message
                Logu.e(TAG, "准备视频失败：" + e.message, e)
            } catch (e: Exception) {
                reason = e.message
                Logu.e(TAG, "准备视频失败：", e)
            }
            val result = resolved
            val failReason = reason
            CenterThreadPool.runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                preparing = false
                preparingText.visibility = View.GONE
                if (result == null) {
                    MsgUtil.showMsg(
                        getString(
                            R.string.device_video_prepare_failed,
                            failReason ?: getString(R.string.device_video_failed)
                        )
                    )
                    return@runOnUiThread
                }
                play(result.path, result.title.ifEmpty { fallbackTitle.orEmpty() })
            }
        }
    }

    private fun play(path: String, title: String) {
        val intent = Intent(this, PlayerActivity::class.java)
            .putExtra("url", path)
            .putExtra("title", title.ifEmpty { getString(R.string.device_video_untitled) })
            .putExtra("danmaku", "")
        try {
            startActivity(intent)
        } catch (e: Throwable) {
            Logu.e(TAG, "调起播放器失败：" + path, e)
            MsgUtil.showMsg(getString(R.string.device_video_play_failed))
        }
    }

    /** 系统选择器：SAF 只给这一次的临时读权限，本应用不需要任何存储权限。 */
    private fun openSystemPicker() {
        try {
            pickLauncher.launch(arrayOf("video/*"))
        } catch (e: Exception) {
            // 精简手表 ROM 可能连处理 video/* 的页面都没有
            Logu.e(TAG, "拉不起系统选择器", e)
            MsgUtil.showMsg(getString(R.string.device_video_no_picker))
        }
    }

    private fun showEmpty(text: String) {
        emptyText.text = text
        emptyText.visibility = View.VISIBLE
        recyclerView.visibility = View.GONE
    }

    /**
     * 列表适配器。条目最多几百条，整表刷新比为每行算 diff 便宜，也避免切换时的动画开销
     * （手表上动画本身就是成本）。
     */
    private inner class VideoAdapter : RecyclerView.Adapter<VideoAdapter.Holder>() {

        var onClick: ((DeviceVideo) -> Unit)? = null

        private var items: List<DeviceVideo> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<DeviceVideo>) {
            items = list
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.cell_file_entry, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val video = items[position]
            holder.icon.setImageResource(R.drawable.icon_file_video)
            holder.title.text = DeviceVideoFormat.title(video.displayName)
                .ifEmpty { getString(R.string.device_video_untitled) }
            holder.subtitle.text = subtitleOf(video)
            holder.subtitle.visibility = View.VISIBLE
            holder.itemView.setOnClickListener {
                val current = holder.adapterPosition
                if (current == RecyclerView.NO_POSITION) return@setOnClickListener
                items.getOrNull(current)?.let { onClick?.invoke(it) }
            }
        }

        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.icon)
            val title: TextView = view.findViewById(R.id.text)
            val subtitle: TextView = view.findViewById(R.id.text_subtitle)
        }
    }
}
