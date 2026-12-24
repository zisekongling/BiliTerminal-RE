package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.util.UiText

import android.content.Intent
import android.text.format.Formatter
import com.RobinNotBad.BiliClient.model.DashData
import com.RobinNotBad.BiliClient.service.download.CacheSizeEstimate
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.adapter.QualityChooseAdapter
import com.RobinNotBad.BiliClient.listener.OnItemClickListener
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.api.VipApi
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import java.util.Arrays

class QualityChooserActivity : BaseActivity() {

    private var qns: IntArray? = null
    private var isAudioOnlyOption = false

    /** 与 [qns] 一一对应的显示文案，回调时用来回填「清晰度：XXX」。 */
    private var qualityLabels: ArrayList<String> = ArrayList()

    /** 只挑不下载：番剧缓存页要的是「选了哪一档」，下载由它自己入队。 */
    private var pickOnly = false

    /**
     * 批量挑一次档位：选集页「下载全部分P」用。
     *
     * 与 [pickOnly] 的差别是来源：这里仍然是投稿视频（走 aid/bvid 取流），只是点完不在这里
     * 下载，而是把 qn 回给调用页，由它逐 P 入队——「选一次清晰度应用到所有分P」。
     * 批量下不追加「仅音频」与三个强制档：那几项要逐 P 再取一次流、还要逐个校验大会员，
     * 一次点击放大成 N 次取流，失败口径也说不清；只列接口这次给出的档位。
     */
    private var batchPick = false

    // 只挑不下载，且挑的是**投稿视频**（多 P 缓存页进来的）：列表要来自投稿取流接口，
    // 不能走番剧那条固定四档的兜底分支。
    // 与 [batchPick] 只差追加档位：多 P 缓存页自己逐 P 入队、每 P 各取一次流，
    // 所以仍要「仅音频」与三个强制档。
    private var pickSubmission = false

    /** 已开始入队并准备关页；挡住离开前的重复点击，失败时复位。 */
    private var submitting = false

    // 强制高分辨率选项：qn值 -> 显示名称
    private val forcedQualityMap = linkedMapOf(
        120 to UiText.of("4K 超清"),
        112 to UiText.of("1080P 高码率"),
        80 to UiText.of("1080P 高清")
    )

    // 每个强制选项对应的 fnval（4048: DASH|HDR|4K|杜比全景声|杜比视界|8K|AV1）
    private val forcedQualityFnval = mapOf(
        120 to 4048,
        112 to 4048,
        80 to 4048
    )

    // 标记哪些位置是强制添加的（非API返回）
    private val forcedPositions = mutableSetOf<Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_simple_list)
        val recyclerView = findViewById<RecyclerView>(R.id.recyclerView)
        findViewById<View>(R.id.top).setOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }

        (findViewById<TextView>(R.id.pageName)).text = UiText.of("请选择清晰度")

        // 番剧缓存页过来的：只挑不下载，列表来自 pgc 取流接口的 accept_quality。
        // 缓存页刚打开、还没拉完剧集时拿不到采样集，这时 epid 为 0 也走这条，
        // 里面对不上采样就直接给固定四档——绝不能落到下面投稿视频那条分支上
        val bgmEpid = intent.getLongExtra(EXTRA_BGM_EPID, 0)
        pickOnly = intent.getBooleanExtra(EXTRA_PICK_ONLY, false)
        batchPick = intent.getBooleanExtra(EXTRA_BATCH_PICK, false)
        pickSubmission = intent.getBooleanExtra(EXTRA_PICK_SUBMISSION, false)
        if (bgmEpid > 0 || (pickOnly && !batchPick && !pickSubmission)) {
            setupBangumiQuality(recyclerView)
            return
        }

        val aid = intent.getLongExtra("aid", 0)
        val bvid = intent.getStringExtra("bvid")

        TerminalContext.getInstance().getVideoInfoByAidOrBvId(aid, bvid).observe(this) { result ->
            result.onSuccess { videoInfo ->
                val adapter = QualityChooseAdapter(this)
                val sampleCid = intent.getLongExtra(EXTRA_SUBMISSION_CID, 0L)
                val page = if (sampleCid > 0L) videoInfo.cids.indexOf(sampleCid) else intent.getIntExtra("page", 0)
                if (page !in videoInfo.cids.indices) {
                    MsgUtil.showMsg(getString(R.string.text_load_failed))
                    finish()
                    return@onSuccess
                }
                var sample: DashData? = null
                CenterThreadPool.run {
                    try {
                        val playerData = videoInfo.toPlayerData(page)
                        // 以最高画质请求，确保1080P等高清选项出现在列表中
                        playerData.qn = 127
                        // 一次取流拿到可用档位的码率，不逐档请求，也不额外查询续播进度。
                        PlayerApi.getVideoDash(playerData, false)
                        qns = playerData.qnValueList

                        val qualityList = ArrayList(Arrays.asList(*playerData.qnStrList))

                        // 如果开启了强制高分辨率选项，添加API未返回的高分辨率选项
                        val forceHighQuality = SharedPreferencesUtil.getBoolean(
                            "force_high_quality_options", true
                        )
                        forcedPositions.clear()
                        // 批量挑档时不追加强制档与「仅音频」：见 batchPick 的注释。
                        if (forceHighQuality && !batchPick) {
                            val existingQns = qns?.toSet() ?: emptySet()
                            for ((qn, name) in forcedQualityMap) {
                                if (qn !in existingQns) {
                                    qualityList.add("$name [强制]")
                                    forcedPositions.add(qualityList.size - 1)
                                }
                            }
                        }

                        if (!batchPick) {
                            qualityList.add(UiText.of("仅音频"))
                            isAudioOnlyOption = true
                        }

                        qualityLabels = qualityList
                        val rows = sizeRows(qualityList, playerData.qnValueList, playerData.dashData,
                            sample = batchPick || pickSubmission, audioLast = !batchPick)
                        runOnUiThread {
                            sample = playerData.dashData
                            adapter.nameList = rows.names
                            adapter.trailingList = rows.sizes
                        }
                    } catch (e: Exception) {
                        runOnUiThread { MsgUtil.showMsg(UiText.of("清晰度列表获取失败！")) }
                        e.printStackTrace()
                    }
                }
                adapter.onItemClickListener = OnItemClickListener { position ->
                    if (qns == null) return@OnItemClickListener

                    if (isAudioOnlyOption && position == qns!!.size + forcedPositions.size) {
                        // 仅音频选项。pickOnly 有两种来路，处理不一样：
                        // - 番剧缓存页：只给 qn 的固定几档，列表里压根没有这一项，真冒出来就守卫掉，
                        //   免得悄悄替用户下了个音频；
                        // - 投稿视频批量挑（pickSubmission，多 P 缓存页）：这一项要在，而且必须能选。
                        //   以前这里只认 pickOnly、一律 return，于是多 P 缓存页点「仅音频」毫无反应。
                        if (pickOnly) {
                            if (!pickSubmission) return@OnItemClickListener
                            // 顺手把「列表首档」当取流请求档带回去：仅音频不是画质，下载时仍要拿一个
                            // 合法 qn 去请求 DASH（单 P 那条路就是用 qns[0]），不能传 0
                            finishWithAudioOnly(qns!![0])
                            return@OnItemClickListener
                        }
                        if (submitting || isFinishing || isDestroyed) return@OnItemClickListener
                        submitting = true
                        val audioSample = sample
                        CenterThreadPool.run {
                            try {
                                val playerData = videoInfo.toPlayerData(page)
                                playerData.qn = qns!![0]
                                val audio = audioSample?.bestAudioStream?.baseUrl
                                if (audio.isNullOrEmpty()) {
                                    PlayerApi.getVideoDash(playerData)
                                } else {
                                    playerData.dashData = audioSample
                                    playerData.audioUrl = audio
                                }

                                if (playerData.audioUrl == null || playerData.audioUrl!!.isEmpty()) {
                                    runOnUiThread {
                                        submitting = false
                                        MsgUtil.showMsg(UiText.of("该视频没有可用的音频流"))
                                    }
                                    return@run
                                }

                                val qn = playerData.qn
                                runOnUiThread {
                                    if (isFinishing || isDestroyed) return@runOnUiThread
                                    PlayerApi.startDownloadingSelectedAudio(videoInfo, page, qn, playerData)
                                    finish()
                                }
                            } catch (e: Exception) {
                                runOnUiThread {
                                    submitting = false
                                    MsgUtil.showMsg(UiText.fmt("获取音频信息失败：%1\$s", e.message))
                                    e.printStackTrace()
                                }
                            }
                        }
                    } else if (position in forcedPositions) {
                        // 强制高分辨率选项：需要先验证该分辨率是否可用
                        // 接口已返回的档位不会追加，按实际缺档顺序取值。
                        val forcedIndex = forcedPositions.toList().indexOf(position)
                        val forcedEntry = forcedQualityMap.entries.filter { it.key !in qns!! }.getOrNull(forcedIndex)
                        if (forcedEntry == null) return@OnItemClickListener

                        val targetQn = forcedEntry.key
                        val fnval = forcedQualityFnval[targetQn] ?: 16
                        val qualityName = forcedEntry.value

                        if (pickOnly || batchPick || pickSubmission) {
                            finishWithPick(targetQn, qualityName)
                            return@OnItemClickListener
                        }

                        if (submitting || isFinishing || isDestroyed) return@OnItemClickListener
                        submitting = true
                        CenterThreadPool.run {
                            try {
                                // 1080P高码率(112)与4K(120)仅大会员可下载，其余强制项无需校验
                                if (targetQn >= 112) {
                                    val mediaMask = com.RobinNotBad.BiliClient.util.OptionalFeatures.optionalMediaState(true)
                                    val isMediaVip = if (mediaMask >= 0) {
                                        (mediaMask and com.RobinNotBad.BiliClient.util.OptionalFeatures.MEDIA_STATE_LOGGED_IN) != 0 &&
                                            (mediaMask and com.RobinNotBad.BiliClient.util.OptionalFeatures.MEDIA_STATE_VIP) != 0
                                    } else {
                                        VipApi.getVipInfo().isVip
                                    }
                                    if (!isMediaVip) {
                                        runOnUiThread {
                                            submitting = false
                                            MsgUtil.showMsg("${qualityName}仅大会员可下载喵~")
                                        }
                                        return@run
                                    }
                                }

                                val playerData = videoInfo.toPlayerData(page)
                                playerData.qn = targetQn

                                val success = PlayerApi.tryGetVideoWithFnval(playerData, fnval)
                                if (success) {
                                    // 获取成功，使用DASH格式下载
                                    runOnUiThread {
                                        if (isFinishing || isDestroyed) return@runOnUiThread
                                        PlayerApi.startDownloading(videoInfo, page, targetQn)
                                        finish()
                                    }
                                } else {
                                    runOnUiThread {
                                        submitting = false
                                        MsgUtil.showMsg("该视频不支持${qualityName}分辨率，下载失败")
                                    }
                                }
                            } catch (e: Exception) {
                                runOnUiThread {
                                    submitting = false
                                    MsgUtil.showMsg("获取${qualityName}失败：${e.message}")
                                    e.printStackTrace()
                                }
                            }
                        }
                    } else {
                        // 正常API返回的分辨率选项
                        val qn = qns!![position]
                        if (pickOnly || batchPick || pickSubmission) {
                            finishWithPick(qn, qualityLabels.getOrNull(position))
                            return@OnItemClickListener
                        }
                        if (submitting || isFinishing || isDestroyed) return@OnItemClickListener
                        submitting = true
                        PlayerApi.startDownloading(videoInfo, page, qn)
                        finish()
                    }
                }

                recyclerView.layoutManager = CustomLinearManager(this)
                recyclerView.adapter = adapter
            }
        }
    }

    /** 档位名称放左侧、预计大小放每行最右侧；大小只用于展示，点击后直接按原始档位入队。 */
    private fun sizeRows(labels: List<String>, values: IntArray, dash: DashData?,
                         sample: Boolean, audioLast: Boolean = false): QualityRows {
        val template = if (sample) R.string.text_cache_size_sample else R.string.text_cache_size_row
        val sizes = labels.mapIndexed { index, _ ->
            val audio = audioLast && index == labels.lastIndex
            val bytes = CacheSizeEstimate.row(dash, values.getOrNull(index), audio)
            if (bytes == null) getString(R.string.text_cache_size_missing)
                else getString(template, Formatter.formatFileSize(this, bytes))
        }
        return QualityRows(labels, sizes)
    }

    private data class QualityRows(val names: List<String>, val sizes: List<String>)

    /**
     * 番剧清晰度列表：走 pgc 取流接口自己带回来的 accept_quality / accept_description。
     *
     * 与投稿视频的区别：番剧只有 durl（音视频合一的 mp4），没有「仅音频」也没有
     * DASH 的强制高码率档，所以这里不追加那些项；拿到列表就直接一档对一档地列出来。
     *
     * 会员集、地区限制等情况下取流可能直接失败（[PlayerApi.NoPlayUrlException]），
     * 此时退回固定四档：反正这一刻只是让用户先挑一个值，真正下载时会再取一次流，
     * 到那时失败会按失败原因显示在下载列表里。
     */
    private fun setupBangumiQuality(recyclerView: RecyclerView) {
        val adapter = QualityChooseAdapter(this)
        CenterThreadPool.run {
            var labels = ArrayList<String>()
            var values = intArrayOf()
            var sampleDash: DashData? = null
            try {
                val epid = intent.getLongExtra(EXTRA_BGM_EPID, 0)
                if (epid <= 0) throw IllegalStateException("没有可采样的剧集，直接用固定四档")
                val data = PlayerData(PlayerData.TYPE_BANGUMI)
                data.aid = intent.getLongExtra(EXTRA_BGM_AID, 0)
                data.cid = intent.getLongExtra(EXTRA_BGM_CID, 0)
                data.epid = epid
                data.seasonId = intent.getLongExtra(EXTRA_BGM_SEASON_ID, 0)
                data.seasonType = intent.getIntExtra(EXTRA_BGM_SEASON_TYPE, 0).takeIf { it > 0 } ?: 1
                data.qn = 127
                PlayerApi.getBangumiDash(data, false)
                val names = data.qnStrList
                val valueList = data.qnValueList
                if (names == null || valueList == null || valueList.isEmpty()) {
                    throw IllegalStateException("番剧清晰度列表为空")
                }
                labels = ArrayList(Arrays.asList(*names))
                values = valueList
                sampleDash = data.dashData
            } catch (e: Exception) {
                labels = ArrayList(
                    Arrays.asList(
                        getString(R.string.cache_quality_1080p),
                        getString(R.string.cache_quality_720p),
                        getString(R.string.cache_quality_480p),
                        getString(R.string.cache_quality_360p)
                    )
                )
                values = intArrayOf(80, 64, 32, 16)
                // 会员集 / 地区限制时取流会直接失败：这时退回四档就够用了，别弹红字吓人，
                // 真正下载时会再取一次流，失败原因那时显示在下载列表里
                Logu.e("QualityChooser", "番剧清晰度获取失败，回落固定四档：" + e.message)
            }
            qns = values
            qualityLabels = labels
            val rows = sizeRows(labels, values, sampleDash, sample = true)
            runOnUiThread {
                adapter.nameList = rows.names
                adapter.trailingList = rows.sizes
            }
        }
        adapter.onItemClickListener = OnItemClickListener { position ->
            val qn = qns?.getOrNull(position) ?: return@OnItemClickListener
            finishWithPick(qn, qualityLabels.getOrNull(position))
        }
        recyclerView.layoutManager = CustomLinearManager(this)
        recyclerView.adapter = adapter
    }

    /** 只挑不下载：把选中的档位回给调用方（番剧缓存页靠它回填「清晰度：XXX」）。 */
    private fun finishWithPick(qn: Int, label: CharSequence?) {
        val text = label?.toString()?.takeIf { it.isNotEmpty() } ?: LocalVideo.getQualityLabel(qn)
        setResult(
            RESULT_OK,
            Intent().putExtra(EXTRA_PICK_QN, qn).putExtra(EXTRA_PICK_LABEL, text)
        )
        finish()
    }

    /**
     * 把「仅音频」回传给调用方。
     *
     * 不复用 [finishWithPick]：光有 qn 无法区分「选了某一档画质」与「选了仅音频」，所以另给一个
     * [EXTRA_PICK_AUDIO_ONLY] 让调用方（多 P 缓存页）把整批任务按 audio_only 入队，取流与落盘
     * 都走仅音频那条分支。
     *
     * [qn] 只是取流请求档（照单 P 仅音频取清晰度列表首档）：纯音频落盘不写它，下载表里留着它
     * 才有合法值可用——写 0 会让下载侧发出 `qn=0` 的 playurl 请求。
     */
    private fun finishWithAudioOnly(qn: Int) {
        setResult(
            RESULT_OK,
            Intent()
                .putExtra(EXTRA_PICK_AUDIO_ONLY, true)
                .putExtra(EXTRA_PICK_QN, qn)
                .putExtra(EXTRA_PICK_LABEL, getString(R.string.cache_quality_audio_only))
        )
        finish()
    }

    companion object {
        /** 只挑不下载模式：点任意档位只回 qn，不触发任何下载。 */
        const val EXTRA_PICK_ONLY = "pick_only"

        /** 批量挑档模式：点任意档位只回 qn，由调用页（选集页「下载全部分P」）逐 P 入队。 */
        const val EXTRA_BATCH_PICK = "batch_pick"

        /** 与 [EXTRA_PICK_ONLY] 一起用：挑的是投稿视频（多 P 缓存页），走 aid/bvid 的取流列表。 */
        const val EXTRA_PICK_SUBMISSION = "pick_submission"
        const val EXTRA_SUBMISSION_CID = "submission_sample_cid"

        /** 当前选中的清晰度（进页面时传进去、选完回传给调用方）。 */
        const val EXTRA_PICK_QN = "pick_qn"
        const val EXTRA_PICK_LABEL = "pick_label"

        /**
         * 这一批选的是「仅音频」：调用方按 audio_only 入队（download_type 与 .quality 都写 audio_only）。
         *
         * 同时也会带上 [EXTRA_PICK_QN]（清晰度列表首档）供下载时请求流用——别把它当成画质。
         */
        const val EXTRA_PICK_AUDIO_ONLY = "pick_audio_only"

        /** 番剧模式：给了 epid 就走 pgc 取流拿清晰度列表，且永不下载。 */
        const val EXTRA_BGM_AID = "bgm_aid"
        const val EXTRA_BGM_CID = "bgm_cid"
        const val EXTRA_BGM_EPID = "bgm_epid"
        const val EXTRA_BGM_SEASON_ID = "bgm_season_id"
        const val EXTRA_BGM_SEASON_TYPE = "bgm_season_type"
    }
}
