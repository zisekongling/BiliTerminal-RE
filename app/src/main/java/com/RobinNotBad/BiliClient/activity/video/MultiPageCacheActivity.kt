package com.RobinNotBad.BiliClient.activity.video

import android.app.Activity
import com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.adapter.video.MultiPageCacheAdapter
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.service.download.BangumiCacheDownloadIndex
import com.RobinNotBad.BiliClient.service.download.MultiPageCacheEntry
import com.RobinNotBad.BiliClient.service.download.VideoCacheClearStore
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetworkPlaybackQuality

/**
 * 多 P 投稿的缓存页（26.12.05）。
 *
 * 用户要求：下载多 P 视频时，缓存页重构为番剧下载所用的那套缓存页形态。
 * 于是版式照抄 [BangumiCacheActivity]（同一个布局 activity_bangumi_cache、同一套行布局、
 * 同一个底栏），差别只在数据形态——番剧是「季 → 集」两层，多 P 只有一层，所以这里是：
 *
 * 1. 第 0 行清晰度入口：点开是投稿视频那套全屏清晰度页，只挑不下载、选完回填；
 * 2. 第 1 行「已选 N/M」，右侧「全选 / 取消全选」；
 * 3. 之后每个分 P 一行：名字 + 勾选标记；已下载 / 队列中的页直接写状态字、勾不动；
 * 4. 底栏「已选 N/M」+「开始缓存」，按页首那个清晰度一次性把勾选的页全部入队。
 *
 * 播放路径不动：进播放器前那张选集页仍然一点即播，本页只接「缓存」入口。
 *
 * 数据来源：宿主收到的 [VideoInfo] 就是详情页已经在用的那一份（title / pagenames / cids），
 * 不再二次请求详情接口。目录名与下载服务共用 [MultiPageCacheEntry.childNameOf]，
 * 所以「这一页是不是下过了」的判定与老入口下的缓存完全一致。
 */
class MultiPageCacheActivity : BaseActivity() {

    private lateinit var adapter: MultiPageCacheAdapter
    private lateinit var textSelected: TextView

    private var videoInfo: VideoInfo? = null

    /** 每页的落盘名（= 下载表 child 列）；名字为空时是 P1 / P2…，列表显示与判重都用它。 */
    private var childNames: Array<String> = emptyArray()

    private var qualityQn: Int = 0
    private var qualityLabel: String = ""

    /**
     * 这一批按纯音频缓存：入队时靠它把 download_type 与 .quality 都写成 audio_only。
     *
     * 它不影响 [qualityQn]：qn 仍是一个合法取流档（清晰度列表首档），下载时要用它请求 DASH，
     * 写 0 会拼出 `qn=0` 的 playurl；纯音频条目显示什么画质只看 .quality，与 qn 无关。
     */
    private var audioOnly: Boolean = false

    /** 清晰度页选完回填：只改页首那一行，不动勾选状态。 */
    private val qualityPicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        val qn = data.getIntExtra(QualityChooserActivity.EXTRA_PICK_QN, 0)
        if (qn <= 0) return@registerForActivityResult
        // 两个方向都要复位：先选清晰度再改选仅音频、或反过来，都不能带着上一次的标记入队
        audioOnly = data.getBooleanExtra(QualityChooserActivity.EXTRA_PICK_AUDIO_ONLY, false)
        qualityQn = qn
        qualityLabel = if (audioOnly) {
            // 纯音频没有画质可显示：页首那一行照旧写「仅音频」，不写回落的档位名
            getString(R.string.cache_quality_audio_only)
        } else {
            data.getStringExtra(QualityChooserActivity.EXTRA_PICK_LABEL)
                ?.takeIf { it.isNotEmpty() } ?: LocalVideo.getQualityLabel(qn)
        }
        renderQuality()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_bangumi_cache)
        setPageName(getString(R.string.uitext_multipagecache_001))
        findViewById<View>(R.id.top).setOnClickListener { finish() }

        textSelected = findViewById(R.id.text_selected)
        val btnStart = findViewById<View>(R.id.btn_start)
        // 圆屏下把底栏收进圆内（方屏什么都不做）
        RoundBottomBar.inset(this, findViewById(R.id.cache_bottom_bar))

        // 清晰度口径与其它缓存入口一致：默认跟随全局播放清晰度；这里改的只是这一批，
        // 不写回全局设置，退出页面即失效
        qualityQn = NetworkPlaybackQuality.defaultQn(this)
        qualityLabel = LocalVideo.getQualityLabel(qualityQn)

        val info = intent.getParcelableExtra<VideoInfo>(EXTRA_VIDEO)
        if (info == null || info.cids.isEmpty()) {
            // 没有视频信息就没什么可勾的：直接退，别让用户对着空列表点
            finish()
            return
        }
        videoInfo = info

        val fallbackFormat = getString(R.string.uitext_multipagecache_006)
        childNames = Array(info.pagenames.size) { index ->
            MultiPageCacheEntry.childNameOf(
                info.pagenames.getOrNull(index).orEmpty(), index, fallbackFormat
            )
        }

        adapter = MultiPageCacheAdapter(
            onQualityClick = { openQualityPicker() },
            onSelectAllClick = {
                // 全选行的语义随当前状态翻转：没全选就全选，已全选就全不选
                adapter.selectAll(!adapter.allSelected())
                renderBottomBar()
            },
            onTogglePage = { index ->
                adapter.togglePage(index)
                renderBottomBar()
            }
        )

        val recyclerView = findViewById<RecyclerView>(R.id.recyclerView)
        recyclerView.layoutManager = CustomLinearManager(this)
        recyclerView.adapter = adapter

        // 先把分 P 画出来（勾选位全空），已下载 / 队列中的状态在后台查完再补：
        // 查状态要 list 一批缓存目录，不能放主线程
        adapter.setPages(childNames.toList(), arrayOfNulls(childNames.size))
        renderQuality()
        renderBottomBar()
        loadLockStates()

        btnStart.setOnClickListener { enqueue() }
    }

    private fun renderQuality() {
        adapter.setQualityLabel(qualityLabel)
    }

    private fun renderBottomBar() {
        textSelected.text = getString(
            R.string.uitext_multipagecache_005,
            adapter.selectedCount(),
            adapter.selectableCount()
        )
    }

    private fun openQualityPicker() {
        val info = videoInfo ?: return
        val intent = Intent(this, QualityChooserActivity::class.java)
        intent.putExtra(QualityChooserActivity.EXTRA_PICK_ONLY, true)
        // 投稿视频的「只挑不下载」：与番剧那条固定四档的兜底分支区分开
        intent.putExtra(QualityChooserActivity.EXTRA_PICK_SUBMISSION, true)
        intent.putExtra("aid", info.aid)
        intent.putExtra("bvid", info.bvid)
        qualityPicker.launch(intent)
    }

    /**
     * 后台把「已下载 / 队列中」查出来，回主线程只补状态字。
     *
     * 判重口径与下载服务一致：已下载看缓存目录里有没有成品文件（下载表里成功的行会被删掉），
     * 队列中看下载表里还挂着的 cid。
     *
     * 被详情页「下载」按钮长按清过状态的页（[VideoCacheClearStore]，26.12.10）是个例外：
     * 磁盘上就算有成品也当没下过，让用户能重新勾——那次长按只清状态、文件一个没删。
     */
    private fun loadLockStates() {
        val info = videoInfo ?: return
        val names = childNames
        val cids = info.cids
        val title = info.title
        CenterThreadPool.run {
            val downloadedLabel = getString(R.string.uitext_bangumicache_008)
            val queuedLabel = getString(R.string.uitext_bangumicache_009)
            val labels = arrayOfNulls<String>(names.size)
            try {
                val queued = BangumiCacheDownloadIndex.queuedCids()
                // 记号读一次就够（SharedPreferences），别在循环里反复读
                val cleared = VideoCacheClearStore.load()
                for (index in names.indices) {
                    val cid = cids.getOrNull(index) ?: 0L
                    if (cid <= 0L) continue
                    val downloaded = BangumiCacheDownloadIndex.isDownloaded(title, names[index], info.aid, cid)
                    labels[index] = when {
                        // 记过号的页优先当「没下过」：不画状态字、勾得动（文件还在，重下会覆盖）
                        downloaded && cid in cleared -> null
                        downloaded -> downloadedLabel
                        cid in queued -> queuedLabel
                        else -> null
                    }
                }
            } catch (e: Exception) {
                // 查状态失败不该挡路：全部按可勾处理，入队时下载服务还会按 aid+cid 再兜一次
                return@run
            }
            CenterThreadPool.runOnUiThread {
                if (isFinishing) return@runOnUiThread
                adapter.setLockLabels(labels)
                renderBottomBar()
            }
        }
    }

    private fun enqueue() {
        val info = videoInfo ?: return
        val indices = adapter.selectedIndices()
        val pages = ArrayList<MultiPageCacheEntry>(indices.size)
        for (index in indices) {
            val cid = info.cids.getOrNull(index) ?: 0L
            if (cid <= 0L) continue
            pages.add(MultiPageCacheEntry(cid, childNames.getOrNull(index).orEmpty()))
        }
        if (pages.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.uitext_multipagecache_004))
            return
        }
        val qn = qualityQn
        val onlyAudio = audioOnly
        val estimates = pages.map { page ->
            {
                val data = PlayerData().also {
                    it.aid = info.aid
                    it.cid = page.cid
                    it.qn = qn
                }
                CacheSizePreview.read(data, onlyAudio)
            }
        }
        CacheSizePreview.confirm(this, qualityLabel, estimates) {
            // 入队交给下载服务：它在后台线程里做去重、建目录、写标记，最后给一条汇总提示并开跑，
            // 页面这边不等（与番剧缓存页同口径）
            DownloadService.startDownloadMultiPage(
                info.aid, info.title, info.cover, qn, pages, childNames.toList(), onlyAudio, info.cids.toList()
            )
            // 入队成功就撤销这些页的「已清状态」记号：清一次只解锁一次，
            // 下回再进页面按磁盘的真实状态画（与番剧缓存页 BangumiCacheClearStore.restore 同口径）
            VideoCacheClearStore.restore(pages.map { it.cid })
            finish()
        }
    }

    companion object {
        /** 整份 [VideoInfo]（含 title / pagenames / cids）：详情页手上已经有，别再拉一次。 */
        const val EXTRA_VIDEO = "multi_page_cache_video"
    }
}
