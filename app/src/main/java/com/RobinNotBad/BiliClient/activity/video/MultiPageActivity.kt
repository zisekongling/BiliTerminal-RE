package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.adapter.video.PageChooseAdapter
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.player.SilentPlayEntry
import com.RobinNotBad.BiliClient.listener.OnItemClickListener
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CacheMediaPolicy
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import java.io.File

class MultiPageActivity : BaseActivity() {
    private var videoInfo: VideoInfo? = null
    private var playerData: PlayerData? = null

    /**
     * 批量缓存：清晰度页挑完一档，回这里逐 P 入队。
     *
     * 用 startActivityForResult 而不是在清晰度页里直接下：「选一次档位应用到所有分P」要求
     * 挑档与入队分开——挑档那页只是回一个 qn，跳过判据（已缓存 / 已在队列）在选集页这边
     * 逐 P 判，才能既复用单 P 点击那套判据，又不把「哪几 P 下过」的知识塞进清晰度页。
     */
    private val batchQualityLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val qn = data.getIntExtra(QualityChooserActivity.EXTRA_PICK_QN, 0)
            if (qn <= 0) return@registerForActivityResult
            startBatchDownload(qn)
        }

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple_list)
        val recyclerView = findViewById<RecyclerView>(R.id.recyclerView)
        findViewById<View>(R.id.top).setOnClickListener { finish() }

        val textView = findViewById<TextView>(R.id.pageName)
        textView.text = UiText.of("请选择分页")

        val intent = intent
        playerData = intent.getParcelableExtra("data")

        TerminalContext.getInstance().getVideoInfoByAidOrBvId(playerData!!.aid, "").observe(this) { result ->
            result.onSuccess { videoInfo ->
                this.videoInfo = videoInfo
                // 每集时长：详情接口 pages[].duration 存在 VideoInfo.pageDurations 里（与 pagenames 同下标），
                // 未知的项是 0，适配器会留空（用户要求：选集界面在每一集旁边单独标注时长）
                val adapter = PageChooseAdapter(this, videoInfo.pagenames, videoInfo.pageDurations)

                if (intent.getIntExtra("download", 0) == 1) {
                    // 首行「下载全部分P」：点它先挑一次清晰度，回来再逐 P 入队。
                    adapter.headerText =
                        getString(R.string.multi_page_download_all_page, videoInfo.pagenames.size)
                    adapter.onHeaderClickListener = { pickBatchQuality() }
                    adapter.onItemClickListener = OnItemClickListener { position ->
                        val rootPath = File(FileUtil.getVideoDownloadPath(), FileUtil.stringToFile(videoInfo.title))
                        val downPath = File(rootPath, FileUtil.stringToFile(videoInfo.pagenames[position]))
                        // 反馈 #164：以前只判「这个页目录存不存在」。目录里只剩封面、`.page_order.json`
                        // 或一次失败留下的空壳时，也会说「已下载完成」——用户既在缓存页找不到这一集，
                        // 又永远重下不了。改成和缓存列表同一套判据：有成品算已下载，正在下载算排队，
                        // 都不是就放行（残留由 DownloadResiduePolicy 那条链路清）。
                        val names = downPath.list()?.toList()
                        if (CacheMediaPolicy.isDownloading(names)) {
                            MsgUtil.showMsg(UiText.of("已在下载队列"))
                        } else if (CacheMediaPolicy.isCachedFolder(names)) {
                            MsgUtil.showMsg(UiText.of("已下载完成"))
                        } else {
                            startActivity(
                                Intent()
                                    .putExtra("page", position)
                                    .setClass(this, QualityChooserActivity::class.java)
                                    .putExtra("aid", videoInfo.aid)
                                    .putExtra("bvid", videoInfo.bvid)
                            )
                        }
                    }
                } else {
                    adapter.onItemClickListener = OnItemClickListener { position ->
                        // #83：无论点的是不是「上次看的那个P」，都必须按**点中的分P** 重建 PlayerData。
                        // 旧实现写的是「点中的 cid != cidHistory 才重建」，于是点上次那一P 时会沿用
                        // 详情页预取的 P1，播出来是第 1P（cidHistory 现在会随 Intent 传过来了，这个坑更容易踩到）。
                        // 进度归属仍然只由 PlayerApi 按服务端 last_play_cid 判定，这里不插手。
                        if (MultiPageResumePolicy.isValidPageIndex(videoInfo.cids, position)) {
                            val lastPlayTimeMs = playerData?.lastPlayTimeMs ?: 0L
                            val pageData = videoInfo.toPlayerData(position)
                            pageData.lastPlayTimeMs = lastPlayTimeMs
                            // 「静音播放」从详情页一路带到这里：pageData 是新建对象，静音标记得单独拷一次；
                            // 否则「点静音播放 → 进分P 选择页 → 点某一P」会变成有声起播。
                            pageData.muteOnStart = playerData?.muteOnStart == true
                            // 分页起播同样要把 videoInfo 带进播放器：这一P 属于合集时，
                            // 选集卡片上才有「进入合集」，跳转页也靠它记合集续看。
                            if (videoInfo.collection != null) pageData.enterableInfo = videoInfo
                            // 归零：让 JumpToPlayerActivity 重拉 playurl，续播位置按这个分P 现算
                            pageData.timeStamp = 0
                            PlayerApi.startGettingUrl(pageData)
                        }
                    }
                }

                recyclerView.layoutManager = CustomLinearManager(this)
                recyclerView.adapter = adapter

                // 「进分P 选择层默认选中上次的P」：把这个列表滚到上次观看的分P 上，
                // 用户一进来就看得见自己上次看到哪儿（真正起播由详情页「播放」直接走，见 VideoInfoFragment）。
                val resumeIndex = MultiPageResumePolicy.resumePageIndex(
                    videoInfo.cids,
                    playerData?.cidHistory ?: 0L,
                    playerData?.lastPlayTimeMs ?: 0L
                )
                // 下载模式首行是「下载全部分P」表头，按行号滚动要把它算进去
                if (resumeIndex > 0) recyclerView.scrollToPosition(adapter.positionOfPage(resumeIndex))
            }
        }
    }

    /** 起清晰度页挑一次档位（批量模式：只回 qn，不下载），由本页逐 P 入队。 */
    private fun pickBatchQuality() {
        val info = videoInfo ?: return
        batchQualityLauncher.launch(
            Intent()
                .setClass(this, QualityChooserActivity::class.java)
                .putExtra("aid", info.aid)
                .putExtra("bvid", info.bvid)
                .putExtra(QualityChooserActivity.EXTRA_BATCH_PICK, true)
        )
    }

    /**
     * 把选中的档位应用到所有分P。
     *
     * 已缓存、已在下载队列里的分P 直接跳过并计数：不跳过的话点一次「下载全部」会重新排队
     * N-1 个本该跳过的东西，下载服务把它们当新任务（重复建目录、重复占带宽）。
     * 判据与单 P 点击完全一致（CacheMediaPolicy），只是把「提示」换成「计数」。
     * 逐 P 入队跑在 [CenterThreadPool] 里，单 P 失败只记日志并计数，不中断整批。
     */
    private fun startBatchDownload(qn: Int) {
        val info = videoInfo ?: return
        val pages = info.pagenames
        if (pages.isEmpty()) return

        CenterThreadPool.run {
            var queued = 0
            var skipped = 0
            var failed = 0
            for (index in pages.indices) {
                try {
                    val rootPath = File(FileUtil.getVideoDownloadPath(), FileUtil.stringToFile(info.title))
                    val downPath = File(rootPath, FileUtil.stringToFile(pages[index]))
                    val cached = downPath.list()?.toList()
                    if (CacheMediaPolicy.isDownloading(cached) || CacheMediaPolicy.isCachedFolder(cached)) {
                        skipped++
                        continue
                    }
                    PlayerApi.startDownloading(info, index, qn)
                    queued++
                } catch (e: Exception) {
                    failed++
                    Logu.e("MultiPageActivity", "批量缓存第 " + (index + 1) + " P 加入失败：" + e.message)
                }
            }

            val message = when {
                queued == 0 && failed == 0 -> getString(R.string.multi_page_download_all_nothing)
                failed > 0 -> getString(R.string.multi_page_download_all_result, queued, skipped) +
                    "，" + getString(R.string.multi_page_download_all_failed, failed)
                else -> getString(R.string.multi_page_download_all_result, queued, skipped)
            }
            CenterThreadPool.runOnUiThread { MsgUtil.showMsg(message) }
        }
    }
}
