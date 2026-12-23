package com.RobinNotBad.BiliClient.activity.video.local

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.adapter.video.PageChooseAdapter
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.listener.OnItemClickListener
import com.RobinNotBad.BiliClient.listener.OnItemLongClickListener
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CacheChangeSignal
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.LocalDurationStore
import com.RobinNotBad.BiliClient.util.LocalPageFileIndexPolicy
import com.RobinNotBad.BiliClient.util.LocalResumeMarkPolicy
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.ResumeMark
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import java.io.File

class LocalPageChooseActivity : BaseActivity() {

    private var longClickPosition = -1
    private var longClickTimestamp: Long = 0

    /** 选集列表本体与适配器：进页、从播放器回来都要重算「上次看到」标在哪一行（反馈 #309）。 */
    private var pageAdapter: PageChooseAdapter? = null
    private var pageRecyclerView: RecyclerView? = null
    private var markerRequest = 0L

    /**
     * 每一页的媒体文件（主文件, 音频文件）。删掉某个分 P 后会重建，
     * 所以「上次看到」的计算必须读这份**当前**映射，不能读 onCreate 那一刻的局部变量。
     */
    private var pageMediaFiles: List<Pair<String, String>> = emptyList()

    /**
     * 是否真的删掉过分 P：见 [onDestroy]，用来通知缓存页重扫。
     *
     * 现在由后台删除线程写、[onDestroy] 主线程读，所以加 `@Volatile`（原实现是在主线程先置真再删，
     * 不删掉也照样置真——正是"提示删了、文件还在"的一部分）。
     */
    @Volatile
    private var deleted = false

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple_list)
        val recyclerView = findViewById<RecyclerView>(R.id.recyclerView)
        findViewById<View>(R.id.top).setOnClickListener { finish() }

        val textView = findViewById<TextView>(R.id.pageName)
        textView.text = UiText.of("请选择分页")

        val intent = intent
        val title = intent.getStringExtra("title")!!
        val pageList = intent.getStringArrayListExtra("pageList")!!
        val videoFileList = intent.getStringArrayListExtra("videoFileList")!!
        val danmakuFileList = intent.getStringArrayListExtra("danmakuFileList")!!

        // 每一页各自落在哪个根（反馈 #217 / #214）：空串 = 本机下载根，非空 = 外部只读来源。
        // 老调用方不带这两个 extra（那时一条条目只可能在同一根上），这时靠 externalRoot 兜底：
        // 整条外部 → 每一页都算外部；其余 → 每一页都算本机。
        val pageRootList = intent.getStringArrayListExtra("pageRootList")
        val externalRoot = intent.getStringExtra("externalRoot")?.takeIf { it.isNotEmpty() }
        val pageRoots = ArrayList<String>(pageList.size)
        for (i in pageList.indices) {
            pageRoots.add(pageRootList?.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: externalRoot ?: "")
        }

        // 构建每个分页的播放文件映射，处理DASH双文件情况。
        // 必须可变：删掉一个分 P 后列表会变短，映射要跟着重建，否则点剩下的分 P 会播到已删除的文件。
        pageMediaFiles = buildPageMediaFiles(pageList, videoFileList, title, pageRoots)

        // 每一集的时长（用户要求：选集界面在每一集旁边标注时长）。数据来自缓存页扫盘时写下的
        // 私有索引与 .video_meta.json（LocalDurationStore）。这里只读一次，没探到的先留空显示，
        // 随后由 probeMissingPageDurations 在后台补探并刷新那一行——不能在主线程读文件。
        val pageDurations = ArrayList<Long>(pageList.size)
        for (i in pageList.indices) {
            pageDurations.add(pageDurationSeconds(pageMediaFiles.getOrNull(i)?.first))
        }

        val adapter = PageChooseAdapter(this, pageList, pageDurations)
        pageAdapter = adapter
        adapter.onItemClickListener = OnItemClickListener { position ->
            // 删除跑在后台线程：列表可能已经短了而 RecyclerView 还没重绑，旧行上的下标就是越界值
            // （与 26.11.07 线上崩溃 #230 同形，见 docs/review/fix-progress.md）
            val mediaInfo = pageMediaFiles.getOrNull(position)
            val pageTitle = pageList.getOrNull(position)
            if (mediaInfo == null || pageTitle == null) return@OnItemClickListener
            val playerData = PlayerData(PlayerData.TYPE_LOCAL)
            playerData.videoUrl = mediaInfo.first
            if (position < danmakuFileList.size) {
                playerData.danmakuUrl = danmakuFileList[position]
            }
            playerData.title = pageTitle
            // 反馈 #178：多P 缓存选集之后应该顺着 P2、P3 自己播下去。
            // 播放器的「自动下一P」只认 pagenames（见 PlayerActivity 的 onCompletionListener：
            // `auto_next_enabled && hasMultiplePages() && currentPageIndex < pagenames.size - 1`），
            // 以前这里只塞了当前这一P 的文件，播放器不知道后面还有P，播完就停。
            val multiPage = pageList.size > 1
            if (multiPage) {
                playerData.pagenames = ArrayList(pageList)
                playerData.cids = ArrayList() // 本地缓存没有 cid，换P 直接按文件切
                playerData.currentPageIndex = position
            }
            try {
                val player = PlayerApi.jumpToPlayer(playerData)
                if (multiPage) {
                    // 播放器换P 走的是「老路径」（PlayerActivity#resolveLocalPageMedia），
                    // 三条列表按**同一页下标**取文件。所以这里必须给按页对齐的表，
                    // 不能把缓存页传进来的扁平表原样转交：DASH 未合并的页在扁平表里占两个下标，
                    // 一错位 P3 就会被播成 P2 的音轨（与 #164 / #51 同形）。
                    player.putStringArrayListExtra(
                        "videoFileList",
                        ArrayList(pageMediaFiles.map { it.first })
                    )
                    player.putStringArrayListExtra(
                        "audioFileList",
                        ArrayList(pageMediaFiles.map { it.second })
                    )
                    player.putStringArrayListExtra(
                        "danmakuFileList",
                        ArrayList(pageList.indices.map { danmakuFileList.getOrElse(it) { "" } })
                    )
                }
                if (mediaInfo.first.endsWith("audio.m4a")) {
                    player.putExtra("audio_only", true)
                }
                // DASH双文件：传递外部音频轨道
                if (mediaInfo.second.isNotEmpty()) {
                    player.putExtra("audio_track_url", mediaInfo.second)
                }
                // 外部只读来源的分 P 不往对方目录写续播进度
                if (pageRoots.getOrNull(position).orEmpty().isNotEmpty()) {
                    player.putExtra("external_read_only", true)
                }
                startActivity(player)
            } catch (e: ActivityNotFoundException) {
                MsgUtil.showMsg(UiText.of("没有找到播放器，请检查是否安装"))
            } catch (e: Exception) {
                MsgUtil.err(e)
            }
        }
        adapter.onItemLongClickListener = OnItemLongClickListener { position ->
            val timestamp = System.currentTimeMillis()
            if (longClickPosition == position && timestamp - longClickTimestamp < 4000) {
                longClickPosition = -1
                // 要删的目录名用点击这一刻的快照：删除跑在后台线程，期间列表可能已被刷新
                val pageName = pageList.getOrNull(position)
                val pageRoot = pageRoots.getOrNull(position) ?: ""
                if (pageName != null && pageRoot.isNotEmpty()) {
                    // 外部来源的页只播不删（与缓存页「外部条目只读」同一条红线）：
                    // 删的是另一个分支的缓存目录，对方未必知道（反馈 #217 / #214）
                    MsgUtil.showMsgLong(getString(R.string.msg_cache_external_readonly))
                } else if (pageName != null) {
                    CenterThreadPool.run {
                        val videoPath = File(FileUtil.getVideoDownloadPath(), title)
                        val pagePath = File(videoPath, pageName)

                        // 分 P 目录和（删掉最后一个分 P 后的）合集目录都要按返回值判断成败。
                        // 旧实现不看结果就把它从列表里摘掉并提示「删除成功」——删不掉的目录下次
                        // 进来又"复活"，与缓存页 #58「提示删了、文件还在」是同一类问题。
                        val pageDeleted = FileUtil.deleteFolderRecursively(pagePath)
                        val lastPage = pageList.size <= 1
                        // 合集根目录里还有封面、元数据、空目录等残留，删完最后一个分 P 一起清；
                        // 它删不掉同样算失败（否则合集目录原地留着，用户看到的还是"没删干净"）
                        val parentDeleted = if (pageDeleted && lastPage) {
                            FileUtil.deleteFolderRecursively(videoPath)
                        } else {
                            true
                        }
                        val failure: File? = when {
                            !pageDeleted -> pagePath
                            !parentDeleted -> videoPath
                            else -> null
                        }

                        // 只有在磁盘上真的删掉了才从模型里摘：失败时保持列表原样，用户能看到它确实还在
                        if (failure == null) {
                            // 双文件页（video.mp4 + audio.m4a 同时存在）在 videoFileList 里占两个下标，
                            // 旧实现只 removeAt(position) 一项：删中间页会把 audio.m4a 留给下一页、
                            // 点剩下的分 P 就播到已删文件。这里按目录名找出该页的全部下标，
                            // 再从大到小删（调研清单第 7 条 B2）。
                            val fileIndices = LocalPageFileIndexPolicy.indicesOfPage(videoFileList, pageName)
                                .ifEmpty {
                                    val fallback = LocalPageFileIndexPolicy.fallbackStartIndex(
                                        position, pageList.size, videoFileList.size
                                    )
                                    if (fallback >= 0) listOf(fallback) else emptyList()
                                }
                            for (i in LocalPageFileIndexPolicy.removalOrder(fileIndices)) {
                                if (i in videoFileList.indices) videoFileList.removeAt(i)
                            }
                            if (position in pageList.indices) pageList.removeAt(position)
                            if (position in danmakuFileList.indices) danmakuFileList.removeAt(position)
                            // 每页的根与其它三条「每页一项」的列表同增同减，否则页根会错位
                            if (position in pageRoots.indices) pageRoots.removeAt(position)
                            deleted = true
                        }

                        runOnUiThread {
                            if (failure == null) {
                                adapter.notifyItemRemoved(position)
                                // 起点必须是被删的那一项：删掉下标 p（长度 n → n-1）后要重绑的是
                                // p..n-2，从 0 起取「size - position」个只覆盖 0..n-2-p，尾段 holder
                                // 不重绑、仍握着旧 position，点它就是越界（同 #230 的成因）
                                adapter.notifyItemRangeChanged(position, (pageList.size - position).coerceAtLeast(0))
                                // 列表短了一项，分页→播放文件的映射要一起重建
                                pageMediaFiles = buildPageMediaFiles(pageList, videoFileList, title, pageRoots)
                                // 时长表与 pageList 同下标，同样要摘掉这一项，否则下面几 P 的时长会错位一格
                                if (position in pageDurations.indices) pageDurations.removeAt(position)
                                // 标记是旧下标；先清掉，再在新的媒体映射里选。保留用户删除时的位置。
                                adapter.setResumeMarker(-1, null)
                                markResumePage(scrollToMarker = false)
                                MsgUtil.showMsg(UiText.of("删除成功"))
                                CacheChangeSignal.markChanged()
                                // 缓存页还停在旧列表上（它是本页下面那层），直接让它重扫——别只靠
                                // onDestroy 的通知：用户删完立刻退出时后台删除可能还没跑完，
                                // 通知就漏了，缓存页会一直显示已经删掉的条目（与 #58 同一类现象）。
                                val listPage = BiliTerminal.getInstanceActivityOnTop()
                                if (listPage is LocalListActivity && !listPage.isDestroyed) {
                                    listPage.refreshAfterExternalChange()
                                    // 已经直接通知过上层了，onDestroy 里不必再刷一次
                                    deleted = false
                                }
                            } else {
                                // 手表屏幕窄，只报目录名不报完整路径；与缓存页删除失败共用同一条文案
                                MsgUtil.showMsgLong(getString(R.string.msg_cache_delete_failed, failure.name))
                            }
                        }
                    }
                }
            } else {
                longClickPosition = position
                longClickTimestamp = timestamp
                MsgUtil.showMsg(UiText.of("再次长按删除"))
            }
        }

        recyclerView.layoutManager = CustomLinearManager(this)
        recyclerView.adapter = adapter
        pageRecyclerView = recyclerView
        // 崩溃 #351（OPPO OWW202 / 26.11.01）：长按删分 P 时先 notifyItemRemoved(position)（:171）、
        // 再 notifyItemRangeChanged(position, ...)（:175），这两次通知之间 adapter 的记账处于中间态；
        // GapWorker 的预取正是在这个窗口里按旧位置去预取，tryGetViewHolderForPositionByDeadline
        // 取不到对应 holder 就直接抛「Inconsistency detected. Invalid view holder adapter position」。
        // 它崩在预取回调里，CustomLinearManager.onLayoutChildren 的 try/catch（只包布局）兜不到。
        // 本页列表只有几个分 P，预取换不来滑动手感，关掉这条路径没有任何代价。
        // 必须写在 :202 之后：那之前 layoutManager 还是 null，赋值会静默失效。
        recyclerView.layoutManager?.isItemPrefetchEnabled = false

        probeMissingPageDurations(pageList, pageMediaFiles, pageRoots, pageDurations, adapter)
    }

    /** 后台补探用的一个待办：哪一页、读哪个文件、这个根上的文件能不能写元数据 */
    private class PageDurationJob(val pageName: String, val file: File, val persist: Boolean)

    /**
     * 一页的时长（秒）：只从扫盘索引/元数据里读，未知返回 0。
     * 不在这里探测——读文件是耗时操作，统一交给 [probeMissingPageDurations] 串行跑在后台线程。
     */
    private fun pageDurationSeconds(mediaPath: String?): Long {
        if (mediaPath.isNullOrEmpty()) return 0L
        return LocalDurationStore.cachedSeconds(File(mediaPath))
    }

    /**
     * 把还不知道时长的分 P 补探一遍，探到就刷新那一行。
     *
     * 为什么需要：缓存页的扫盘是异步的，用户可能在一屏卡片刚出来、探测还没跑完时就点了进来；
     * 另外从外部缓存根进来的页只有第一次扫盘才有机会探到。
     *
     * 纪律：串行逐个探（MediaMetadataRetriever 并发开多个实例在低端手表上容易失败）；
     * 外部根上的文件只记进内存索引（persist=false）——那是另一个分支的缓存目录，一个字节都不写。
     * 卡片时长开关关着时整批跳过，与卡片角标的开关口径保持一致。
     */
    private fun probeMissingPageDurations(
        pageList: ArrayList<String>,
        pageMediaFiles: List<Pair<String, String>>,
        pageRoots: List<String>,
        pageDurations: ArrayList<Long>,
        adapter: PageChooseAdapter
    ) {
        if (!SharedPreferencesUtil.getBoolean(
                SettingsKeys.SHOW_VIDEO_DURATION,
                SettingsKeys.SHOW_VIDEO_DURATION_DEFAULT
            )
        ) {
            Logu.i("选集页时长探测跳过：卡片时长开关关着")
            return
        }

        val jobs = ArrayList<PageDurationJob>()
        for (i in pageList.indices) {
            if ((pageDurations.getOrNull(i) ?: 0L) > 0L) continue
            val path = pageMediaFiles.getOrNull(i)?.first
            if (path.isNullOrEmpty()) continue
            val file = File(path)
            if (!file.isFile) continue
            jobs.add(PageDurationJob(pageList[i], file, (pageRoots.getOrNull(i) ?: "").isEmpty()))
        }
        if (jobs.isEmpty()) return

        CenterThreadPool.run {
            var done = 0
            for (job in jobs) {
                val seconds = LocalDurationStore.probeAndStore(job.file, job.persist)
                if (seconds <= 0L) continue
                done++
                CenterThreadPool.runOnUiThread {
                    // 探测期间用户可能删过分 P：按页名重新定位，找不到就当这条已经作废
                    val index = pageList.indexOf(job.pageName)
                    if (index < 0) return@runOnUiThread
                    while (pageDurations.size <= index) pageDurations.add(0L)
                    pageDurations[index] = seconds
                    adapter.notifyItemChanged(index)
                }
            }
            Logu.i("选集页时长探测完成，成功=" + done + "/" + jobs.size)
        }
    }

    /**
     * 一季/一部合集的落盘父目录：[root] 为空串时是本机下载根下的 [title]，否则是那个外部根下的 [title]。
     */
    private fun videoRootDir(root: String, title: String): File =
        if (root.isEmpty()) File(FileUtil.getVideoDownloadPath(), title) else File(root, title)

    /**
     * 构建分页媒体文件映射，处理DASH双文件（video.mp4 + audio.m4a）情况
     * @return 每个分页对应的 Pair<主文件路径, 音频文件路径(可能为空)>
     */
    private fun buildPageMediaFiles(
        pageList: ArrayList<String>,
        videoFileList: ArrayList<String>,
        title: String,
        pageRoots: List<String>
    ): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        // 第三方外部缓存（如 Orbit 同目录平铺、腕上哔哩数字 cid 目录）的页名与磁盘目录名不同，
        // 预先用 LocalPlaylistEntry 按同一套页→文件规则建好兜底表，避免混源或双文件时错位。
        val fallbackEntry = com.RobinNotBad.BiliClient.model.LocalPlaylistEntry.build(
            title, pageList, videoFileList, null, null
        )

        for (i in pageList.indices) {
            val pageName = pageList[i]
            // 每一页按**自己的根**定位：改过缓存位置之后，同一季的集分落在两个根上，
            // 一律按本机根拼路径会让外部那几页永远走「兼容旧格式」那条兜底（反馈 #217 / #214）
            val pageDir = File(videoRootDir(pageRoots.getOrNull(i) ?: "", title), pageName)
            val videoFile = File(pageDir, "video.mp4")
            val audioFile = File(pageDir, "audio.m4a")

            if (videoFile.exists() && audioFile.exists()) {
                // DASH双文件：主文件为视频，音频作为外部轨道
                result.add(Pair(videoFile.toString(), audioFile.toString()))
            } else if (videoFile.exists()) {
                result.add(Pair(videoFile.toString(), ""))
            } else if (audioFile.exists()) {
                result.add(Pair(audioFile.toString(), ""))
            } else {
                val mapped = fallbackEntry?.mediaAt(i)
                if (mapped != null && mapped.videoFile.isNotEmpty()) {
                    result.add(Pair(mapped.videoFile, mapped.audioFile))
                } else {
                    // 兼容旧格式：直接从列表取。优先按目录名反查（双文件页占两项也不会错位），
                    // 匹配不到才退回「第几页 = 第几项」的老口径（调研清单第 7 条 B2）
                    val idx = LocalPageFileIndexPolicy.indicesOfPage(videoFileList, pageName).firstOrNull()
                        ?: result.size
                    if (idx < videoFileList.size) {
                        result.add(Pair(videoFileList[idx], ""))
                    } else {
                        result.add(Pair("", ""))
                    }
                }
            }
        }
        return result
    }

    /**
     * 从播放器回到选集页时也要重来一遍：刚才那一 P 的进度已经变了，「上次看到」
     * 该跟着挪到新的那一集（反馈 #309）。
     */
    override fun onResume() {
        super.onResume()
        markResumePage()
    }

    /**
     * 标出「上次看到」是哪一 P，并滚到那一行（反馈 #309）。
     *
     * 不另存任何东西：每 P 的进度本来就落在自己目录的 .video_meta.json 里，
     * 这里只是逐页读一遍、挑「看得最靠后」的那一页。因此外部只读缓存根也能标，
     * 删掉某一集之后自然就不再有它的记录。
     *
     * 读文件必须离开主线程（R21）；关掉「从历史位置播放」时干脆不标——不续播还标会误导。
     */
    private fun markResumePage(scrollToMarker: Boolean = true) {
        val request = ++markerRequest
        val adapter = pageAdapter ?: return
        if (pageMediaFiles.isEmpty()) {
            adapter.setResumeMarker(-1, null)
            return
        }
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_FROM_LAST, true)) {
            adapter.setResumeMarker(-1, null)
            return
        }
        val mediaFiles = pageMediaFiles
        CenterThreadPool.run {
            val candidates = ArrayList<LocalResumeMarkPolicy.Candidate>()
            for (i in mediaFiles.indices) {
                VideoMetaManager.readResumePage(mediaFiles[i].first, i)?.let(candidates::add)
            }
            val chosen = LocalResumeMarkPolicy.pick(candidates)
            CenterThreadPool.runOnUiThread {
                if (isFinishing || isDestroyed || request != markerRequest ||
                    mediaFiles !== pageMediaFiles || mediaFiles.size != adapter.itemCount
                ) return@runOnUiThread
                if (chosen == null || chosen.pageIndex >= adapter.itemCount) {
                    adapter.setResumeMarker(-1, null)
                    return@runOnUiThread
                }
                adapter.setResumeMarker(
                    chosen.pageIndex,
                    ResumeMark.cacheTime(this@LocalPageChooseActivity, chosen.positionMs, chosen.durationMs)
                )
                if (scrollToMarker) pageRecyclerView?.scrollToPosition(chosen.pageIndex)
            }
        }
    }

    override fun onDestroy() {
        val instance = BiliTerminal.getInstanceActivityOnTop()
        if (deleted && instance is LocalListActivity && !instance.isDestroyed)
            instance.refreshAfterExternalChange()
        super.onDestroy()
    }
}
