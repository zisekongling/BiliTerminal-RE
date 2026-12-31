package com.RobinNotBad.BiliClient.activity.video.collection

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.video.CacheSizePreview
import com.RobinNotBad.BiliClient.activity.video.QualityChooserActivity
import com.RobinNotBad.BiliClient.adapter.video.MultiPageCacheAdapter
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.service.download.CollectionCacheDownload
import com.RobinNotBad.BiliClient.service.download.CollectionCachePolicy.Target
import com.RobinNotBad.BiliClient.service.download.DownloadRepository
import com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.CacheCollectionOrder
import com.RobinNotBad.BiliClient.util.CacheCollectionOrderStore
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetworkPlaybackQuality
import com.RobinNotBad.BiliClient.util.TerminalContext

/** 投稿合集缓存：复用番剧缓存布局和投稿多选控件，不将大合集或整份 VideoInfo 放进 Intent。 */
class CollectionCacheActivity : BaseActivity() {
    private lateinit var adapter: MultiPageCacheAdapter
    private var entries: List<Target> = emptyList()
    private var sourceOrder: CacheCollectionOrder.Group? = null
    private var qn = 0
    private var qualityLabel = ""
    private var audioOnly = false
    private var confirming = false

    private val pickQuality = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val data = it.data ?: return@registerForActivityResult
        val quality = data.getIntExtra(QualityChooserActivity.EXTRA_PICK_QN, 0)
        if (quality <= 0) return@registerForActivityResult
        qn = quality
        audioOnly = data.getBooleanExtra(QualityChooserActivity.EXTRA_PICK_AUDIO_ONLY, false)
        qualityLabel = data.getStringExtra(QualityChooserActivity.EXTRA_PICK_LABEL)
            ?: LocalVideo.getQualityLabel(qn)
        adapter.setQualityLabel(qualityLabel)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_bangumi_cache)
        setPageName(getString(R.string.pagename_collection_cache))
        findViewById<View>(R.id.top).setOnClickListener { finish() }
        RoundBottomBar.inset(this, findViewById(R.id.cache_bottom_bar))
        qn = savedInstanceState?.getInt("quality")?.takeIf { it > 0 } ?: NetworkPlaybackQuality.defaultQn(this)
        audioOnly = savedInstanceState?.getBoolean("audioOnly") ?: false
        qualityLabel = savedInstanceState?.getString("label") ?: LocalVideo.getQualityLabel(qn)
        adapter = MultiPageCacheAdapter(::chooseQuality, {
            adapter.selectAll(!adapter.allSelected())
            updateCount()
        }, { index ->
            adapter.togglePage(index)
            updateCount()
        })
        findViewById<RecyclerView>(R.id.recyclerView).apply {
            layoutManager = CustomLinearManager(this@CollectionCacheActivity)
            this.adapter = this@CollectionCacheActivity.adapter
        }
        adapter.setQualityLabel(qualityLabel)
        val start = findViewById<View>(R.id.btn_start)
        start.isEnabled = false
        start.setOnClickListener { confirmSelection() }
        updateCount()
        val from = intent.getLongExtra(EXTRA_FROM_AID, 0)
        if (from <= 0) { finish(); return }
        val saved = savedInstanceState?.getStringArrayList("selection")?.toHashSet()
        TerminalContext.getInstance().getVideoInfoByAidOrBvId(from, null).observe(this) { result ->
            result.onFailure { MsgUtil.err(it); finish() }.onSuccess { info ->
                val originalOrder = CacheCollectionOrderStore.fromCollection(info.collection)
                val rows = info.collection?.sections.orEmpty().flatMap { section ->
                    section.episodes.orEmpty().map { ep ->
                        Target(ep.aid, ep.cid, ep.title.orEmpty().ifBlank {
                            ep.arc?.title.orEmpty().ifBlank { getString(R.string.text_collection_cache_unavailable) }
                        })
                    }
                }
                if (rows.isEmpty()) {
                    MsgUtil.showMsg(getString(R.string.collection_download_all_audio_empty))
                    finish()
                    return@onSuccess
                }
                CenterThreadPool.run {
                    val queued = DownloadRepository.getAll().orEmpty().filter { it.state != "error" }
                        .mapTo(HashSet()) { it.aid to it.cid }
                    val labels = Array<String?>(rows.size) { i ->
                        val ep = rows[i]
                        when {
                            ep.aid <= 0 -> getString(R.string.text_collection_cache_unavailable)
                            (ep.aid to ep.cid) in queued -> getString(R.string.uitext_bangumicache_009)
                            else -> null
                        }
                    }
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        entries = rows
                        sourceOrder = originalOrder
                        adapter.setPages(rows.map { it.title }, labels) { i ->
                            saved == null || key(rows[i]) in saved
                        }
                        updateCount()
                        start.isEnabled = true
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("quality", qn)
        outState.putBoolean("audioOnly", audioOnly)
        outState.putString("label", qualityLabel)
        if (entries.isNotEmpty()) outState.putStringArrayList("selection",
            ArrayList(adapter.selectedIndices().map { key(entries[it]) }))
    }

    private fun key(ep: Target) = "${ep.aid}:${ep.cid}"

    private fun updateCount() {
        findViewById<TextView>(R.id.text_selected).text = getString(R.string.uitext_multipagecache_005,
            adapter.selectedCount(), adapter.selectableCount())
    }

    private fun chooseQuality() {
        val ep = adapter.selectedIndices().firstOrNull()?.let { entries[it] }
            ?: entries.firstOrNull { it.aid > 0 } ?: return
        pickQuality.launch(Intent(this, QualityChooserActivity::class.java)
            .putExtra(QualityChooserActivity.EXTRA_PICK_ONLY, true)
            .putExtra(QualityChooserActivity.EXTRA_PICK_SUBMISSION, true)
            .putExtra(QualityChooserActivity.EXTRA_SUBMISSION_CID, ep.cid)
            .putExtra("aid", ep.aid))
    }

    private fun confirmSelection() {
        if (confirming) return
        val picked = adapter.selectedIndices().map { entries[it] }
        if (picked.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.uitext_bangumicache_006))
            return
        }
        val onlyAudio = audioOnly
        val quality = qn
        val estimates = picked.map { ep ->
            {
                if (ep.cid <= 0) null else CacheSizePreview.read(PlayerData().apply {
                    aid = ep.aid; cid = ep.cid; qn = quality
                }, onlyAudio)
            }
        }
        confirming = true
        CacheSizePreview.confirm(this, qualityLabel, estimates, onClosed = { confirming = false }) {
            CollectionCacheDownload.start(picked, quality, onlyAudio, sourceOrder)
            finish()
        }
    }

    companion object {
        const val EXTRA_FROM_AID = "collection_cache_from_aid"
    }
}
