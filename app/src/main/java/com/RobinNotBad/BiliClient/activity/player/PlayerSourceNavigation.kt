package com.RobinNotBad.BiliClient.activity.player

import android.app.Activity
import android.view.View
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.MultiPageResumePolicy
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.model.Collection
import com.RobinNotBad.BiliClient.model.LocalPageMedia
import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.player.CollectionResumeStore
import com.RobinNotBad.BiliClient.player.DashPreloadManager
import com.RobinNotBad.BiliClient.player.DashRequest
import com.RobinNotBad.BiliClient.player.VodRequest
import com.RobinNotBad.BiliClient.player.PlayQueueSource
import com.RobinNotBad.BiliClient.player.PlayerQueueAuthorPolicy
import com.RobinNotBad.BiliClient.util.CacheAudioRepair
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.LocalAudioOnlyPolicy
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import java.io.File

/**
 * 重算"当前这条能不能进得去"。**必须在主线程调用**（选集卡片直接读这两个字段）。
 *
 * <p>合集优先于分P：合集是外层"一系列视频"，分P 是内层"一个视频的段落"。
 * 传 null（普通单视频 / 分P层内部）即清空。
 */
internal fun PlayerActivity.updateEnterable(videoInfo: VideoInfo?) {
    val collection = videoInfo?.collection
    // 只有一集的"合集"不值得套一层，否则用户会莫名看到选集卡片换了个标题
    enterableCollection = collection?.takeIf { Collection.toPlaylist(it).size > 1 }
    enterableMultiPage = if (enterableCollection == null &&
        videoInfo != null && videoInfo.cids.size > 1
    ) videoInfo else null
}

/** 懒创建覆盖层（挂上 host 才可用）；创建不出来就一直走「没有标注」那条路。 */
internal fun PlayerActivity.ensureSegmentOverlay(): OptionalFeatures.SegmentOverlay? {
    if (segmentOverlay == null && !destroyed) {
        val created = OptionalFeatures.createSegmentOverlay() ?: return null
        created.attach(segmentOverlayHost)
        segmentOverlay = created
    }
    return segmentOverlay
}

/** 覆盖层状态变了：重画标记、进度文案、看点按钮与顶栏。 */
internal fun PlayerActivity.refreshSegmentOverlayUi() {
    refreshSegmentMarks()
    refreshProgressText()
    refreshViewPointButton()
    renderPlayerTitle()
}

/** 有效 cid：本地缓存优先用 `segments.json` / `.video_meta.json` 里记录的真实 cid。 */
internal fun PlayerActivity.localEffectiveCid(): Long = if (isOnlineVideo) cid else if (localSegmentCid > 0L) localSegmentCid else cid

internal fun PlayerActivity.hasMultiplePages(): Boolean = pagenames != null && pagenames!!.size > 1

/**
 * 选集按钮要不要露出来：有分页，**或者有能进入/返回的层**（本地文件夹连播）。
 *
 * 只看 [hasMultiplePages] 不够：只装了一个多P 视频的文件夹，根层只有 1 条，
 * 按钮不露出来就永远进不到这个视频的 P2..Pn——正是用户报的"文件夹里的多P只能看P1"那个场景。
 */
internal fun PlayerActivity.canOpenPageSelector(): Boolean = hasMultiplePages() ||
        (localPlaylist != null && (localLayerIndex >= 0 || enterableLocalEntry != null))

/**
 * 同步「选集 / 自动下一P」两个按钮（onPrepared、UP 主投稿队列、本地文件夹连播进出层共用）。
 *
 * 本地文件夹连播进出分P 层会整份换掉 [pagenames]，按钮显隐必须跟着重算，
 * 否则从"根层只有 1 条视频的文件夹"进入分P 后会看不到选集按钮。
 */
internal fun PlayerActivity.refreshPageNavButtons() {
    if (canOpenPageSelector()) {
        btn_page_selector.visibility = View.VISIBLE
        btn_page_selector.setOnClickListener { showPageSelectorCard() }
    } else {
        btn_page_selector.visibility = View.GONE
    }
    // 「自动下一P」只在真有分页时才有意义（进入/返回层时它的含义随层变化）
    if (hasMultiplePages()) {
        btn_auto_next.visibility = View.VISIBLE
        updateAutoNextButton()
        btn_auto_next.setOnClickListener { toggleAutoNext() }
    } else {
        btn_auto_next.visibility = View.GONE
    }
}

internal fun PlayerActivity.showPageSelectorCard() {
    // 只有 1 条、但那条能进入分P 时也要能打开。
    if (!canOpenPageSelector()) return

    runOnUiThread {
        // 根层可能只有进入分P的入口，没有可列出的页。
        PlayerPagePicker.render(
            host = this,
            names = pagenames ?: arrayListOf(),
            currentIndex = { currentPageIndex },
            backdrop = layout_card_bg,
            card = card_page_selector,
            title = { suffix ->
                when {
                    collectionId != 0L -> PlayerPagePicker.collectionTitle(collectionTitle, suffix)
                    multiPageAid != 0L -> PlayerPagePicker.multiPageTitle(this, multiPageTitle, suffix)
                    localPlaylist != null && localLayerIndex >= 0 ->
                        PlayerPagePicker.multiPageTitle(this, localPlaylist!![localLayerIndex].title, suffix)
                    localPlaylist != null -> PlayerPagePicker.rootTitle(rootTitle, videoTitle, true, suffix)
                    isVirtualCollectionMode -> PlayerPagePicker.rootTitle(rootTitle, videoTitle, false, suffix)
                    else -> UiText.of("选择分P")
                }
            },
            nest = {
                // 这一项记录的是展示时所处的本地层；其它状态在点击时重新读取。
                val inLocalLayer = localPlaylist != null && localLayerIndex >= 0
                val enterable = when {
                    returnPlaylist != null -> null
                    enterableCollection != null -> PlayerPagePicker.enterCollection(
                        this,
                        enterableCollection!!.title,
                        Collection.toPlaylist(enterableCollection!!).size
                    )
                    enterableMultiPage != null ->
                        PlayerPagePicker.enterMultiPage(this, enterableMultiPage!!.cids.size)
                    localPlaylist != null && enterableLocalEntry != null ->
                        PlayerPagePicker.enterMultiPage(this, enterableLocalEntry!!.pageCount())
                    else -> null
                }
                PlayerPagePicker.NestRow(
                    visible = returnPlaylist != null || inLocalLayer || enterable != null,
                    label = when {
                        returnPlaylist != null || inLocalLayer -> getString(R.string.text_player_back_to_root)
                        else -> enterable
                    },
                    onClick = {
                        if (returnPlaylist != null) {
                            returnToCallerPlaylist(advance = false)
                        } else if (inLocalLayer) {
                            returnToLocalRoot(advance = false)
                        } else if (localPlaylist != null && enterableLocalEntry != null) {
                            enterLocalLayer(localPlaylist!!.indexOf(enterableLocalEntry!!))
                        } else {
                            enterCurrentNestLayer()
                        }
                    }
                )
            },
            newUi = { newPlayerUi },
            onPageSelected = { switchToPage(it) }
        )
    }
}

internal fun PlayerActivity.switchToPage(pageIndex: Int, autoAdvance: Boolean = false) {
    // 硬件按键和自动前进也从主线程一次性取得当前队列和片源。
    runOnUiThread {
        if (!destroyed && !isFinishing) switchToPageImpl(pageIndex, autoAdvance)
    }
}

private fun PlayerActivity.switchToPageImpl(pageIndex: Int, autoAdvance: Boolean) {
    if (!hasMultiplePages() || pageIndex < 0 || pageIndex >= pagenames!!.size) return
    if (pageIndex == currentPageIndex) return
    val localSwitch = if (isOnlineVideo) null else {
        prepareLocalPageSwitch(resolveLocalPageMedia(pageIndex), autoAdvance) ?: return
    }

    if (localSwitch == null) {
        reportProgressNow(true, UiText.of("切P前"), rememberLocal = false)
    } else {
        playQueue?.select(pageIndex)
        currentPageIndex = pageIndex
        liked = null
        refreshLikeIcon()
    }
    val newTitle = pagenames!![pageIndex]

    // 本地文件夹连播的根层切的是"下一条视频"，说「切换到 P2」会让人以为在切分P
    if (localPlaylist != null && localLayerIndex < 0) {
        MsgUtil.showMsg(newTitle)
    } else {
        MsgUtil.showMsg(UiText.fmt(UiText.of("切换到 P%1\$s"), pageIndex + 1))
    }

    if (localSwitch == null) {
        switchToOnlinePage(pageIndex, newTitle)
    } else {
        switchToLocalPage(pageIndex, newTitle, localSwitch)
    }
}

/**
 * 切换到在线视频的指定分页
 * 支持两种场景：
 * 1. 多P视频：cids中存储的是真实cid，直接使用
 * 2. 虚拟合集（收藏夹）：cids中存储的是aid，需要通过aid获取视频信息
 */
internal fun PlayerActivity.switchToOnlinePage(pageIndex: Int, newTitle: String) {
    val list = cids ?: return
    val cidValue = list.getOrNull(pageIndex) ?: return
    val collection = isVirtualCollectionMode
    val current = vodRequest(startupDefaultQn())
    val generation = ++vodRouting.navigationToken
    fun valid() = !destroyed && !isFinishing && generation == vodRouting.navigationToken &&
        list === cids && list.getOrNull(pageIndex) == cidValue
    CenterThreadPool.run {
        try {
            val playerData = if (collection) PlayerData() else current.playerData()

            // 这条能不能"进得去"（多P 视频 / 属于某个真实合集）。**只记录，不自动进**——
            // 用户明确要求"点击后主动进入"（26.10.16）：自动进会在你只想顺着收藏夹听的时候
            // 突然被换成一门 105 讲课程的分P 列表，收藏夹里后面的条目全被跳过。
            // 这一次 getVideoInfo 本来就要发（为了拿首个 cid），响应里的 ugc_season 是白拿的。
            var videoInfoForEnter: VideoInfo? = null
            // 这条新条目的作者：null = 没有换视频（真实多P 换P），沿用当前作者；
            // 非 null = 换了一条视频，**原样采用（允许 0）**，不许退回上一条的作者
            var newVideoAuthorMid: Long? = null

            if (collection) {
                // 虚拟合集模式：cids 里存的是每个视频的 **aid**，要拿它反查该视频的首个 cid
                playerData.aid = cidValue
                playerData.cid = 0 // 需要从API获取
                val videoInfo = com.RobinNotBad.BiliClient.api.VideoInfoApi.getVideoInfo(cidValue)
                videoInfoForEnter = videoInfo
                // 换到另一条视频了：作者按新条目重算。staff 为空（UP 已注销等）就是 0 = 未知，
                // 点连播时按 aid 现查；沿用上一条作者会变成"连播拉到别人的投稿"
                newVideoAuthorMid = videoInfo?.uploaderMid() ?: 0L
                if (videoInfo != null && videoInfo.cids.isNotEmpty()) {
                    // 不进去时只播第 1 个分P——想听其它分P 就点选集卡片上的「进入分P」
                    playerData.cid = videoInfo.cids[0]
                }
            } else {
                // 同稿件分 P 继承登录账号和番剧信息。
                playerData.cid = cidValue
            }
            playerData.title = newTitle
            playerData.mid = current.mid
            playerData.qn = current.qn
            DashPreloadManager.prepare(DashRequest.current(VodRequest.from(playerData)))
            PlayerApi.getNativeVodForPlayback(playerData, false)

            runOnUiThread {
                if (!valid()) return@runOnUiThread
                playQueue?.select(pageIndex)
                currentPageIndex = pageIndex
                liked = null
                refreshLikeIcon()
                videoInfoForEnter?.collection?.let { CollectionResumeStore.save(it.id.toLong(), playerData.aid) }
                CollectionResumeStore.save(collectionId, playerData.aid)
                // 必须把 Activity 的 cid 字段同步到新分P：doSwitchPage 之后拉弹幕/字幕/看点
                // 都用这个字段，finish() 回传给上一页的也是它。不同步的话切P后弹幕、
                // 字幕、看点以及观看进度上报全都还挂在切P前的那个 cid 上。
                if (playerData.cid > 0) cid = playerData.cid
                // 换集换了 cid，缩略图要重新取（同一 cid 重复调用会被 seekThumbCid 挡住）
                loadSeekThumbIfNeeded()
                // aid 同理，而且**虚拟合集下必须同步**：cids 装的是 aid，切到第 N 个视频后
                // aid 还停在第一个视频上，进度上报就会变成 reportHistory(视频1, 视频N的cid)——
                // 把 N 的进度写到 1 的记录里（26.10.15 修）
                if (playerData.aid > 0) aid = playerData.aid
                // 新条目的作者：换了视频就按新条目定稿（拿不到就是 0 = 未知，点连播时按 aid 现查）；
                // 只是换P 则沿用。判据在 PlayerQueueAuthorPolicy.authorAfterSwitch（有单测）。
                val settledUploaderMid = PlayerQueueAuthorPolicy.authorAfterSwitch(newVideoAuthorMid, uploaderMid)
                if (settledUploaderMid != uploaderMid) {
                    uploaderMid = settledUploaderMid
                    updateQueueModeButton()
                }
                // 虚拟合集换稿件要重算「进入合集 / 分 P」。同一稿件内换 P 保留入口。
                if (collection) {
                    updateEnterable(videoInfoForEnter)
                    pgcPlaybackFlag = false
                    epid = 0L
                    seasonId = 0L
                    seasonType = 0
                }
                doSwitchPage(newTitle, playerData.videoUrl, playerData.danmakuUrl, "", pageIndex,
                    online = playerData)
            }
        } catch (e: Exception) {
            runOnUiThread {
                if (!valid()) return@runOnUiThread
                MsgUtil.err(e)
                MsgUtil.showMsg(UiText.of("切换失败"))
            }
        }
    }
}

/**
 * 把播放列表整体换成某个真实合集（`ugc_season`），从 [startAid] 那一集开始播。
 *
 * <p>与"收藏夹虚拟合集"共用同一套数据形状（`cids` 里装 aid、切集时反查 cid），
 * 所以切页逻辑一行都不用改；差别只在于多了 [collectionId] 这个身份，用来防止
 * "正在放合集 C 的第 5 集时又切进 C"把位置重置。
 *
 * <p>切进来时把**收藏夹那条播放列表**压进 [returnPlaylist]（只压一层）：
 * 否则合集动辄上百集，收藏夹里排在后面的条目永远轮不到，等于被吞了。
 *
 * @param triggeringIndex 触发这次切换的条目在**收藏夹那条列表**里的下标
 */
internal fun PlayerActivity.enterCollectionPlaylist(
    collection: Collection,
    items: List<Collection.PlaylistItem>,
    startAid: Long,
    triggeringIndex: Int
) {
    if (collectionId == 0L) {
        val back = PlayerData()
        back.title = videoTitle ?: ""
        back.pagenames = ArrayList(pagenames ?: emptyList())
        back.cids = ArrayList(cids ?: emptyList())
        // 记住触发的那一条：手动"返回主合集"回到它，合集播完自动返回则用它 +1
        back.currentPageIndex = triggeringIndex
        back.virtualCollection = true
        returnPlaylist = back
    }
    collectionId = collection.id.toLong()
    collectionTitle = collection.title
    multiPageAid = 0L
    multiPageTitle = null
    // 已经进层了，选集卡片那一行该换成「← 返回主合集」
    enterableCollection = null
    enterableMultiPage = null
    clearLocalPlaylistLayer()
    pagenames = ArrayList(items.map { it.title })
    cids = ArrayList(items.map { it.aid })
    isVirtualCollectionMode = true
    val target = items.indexOfFirst { it.aid == startAid }.coerceAtLeast(0)
    currentPageIndex = target
    // 进入合集 = 换了一条播放列表：连播队列跟着换成合集条目，
    // 否则「合集播完」时队列还在按收藏夹那层的顺序算。
    rebuildQueueFromPlaylist(PlayQueueSource.COLLECTION, target)
    MsgUtil.showMsg(getString(R.string.msg_player_entered_collection, collection.title ?: ""))
    switchToOnlinePage(target, pagenames!![target])
}

/**
 * 用户点了选集卡片上的「进入分P / 进入合集」——把当前这条"文件夹"打开。
 *
 * <p>合集优先于分P（外层"一系列视频" vs 内层"一个视频的段落"），与 [enterableCollection]
 * 的判定顺序保持一致。
 */
private fun PlayerActivity.enterCurrentNestLayer() {
    val collection = enterableCollection
    val multiPage = enterableMultiPage
    when {
        collection != null ->
            enterCollectionPlaylist(collection, Collection.toPlaylist(collection), aid, currentPageIndex)
        multiPage != null -> enterMultiPageLayer(multiPage, currentPageIndex)
    }
}

/**
 * 进入"分P层"：把播放列表换成某个多P视频的各分P，从第 1 个分P 起播。
 *
 * <p>这是第二类"文件夹"。用户的心智模型是一棵目录树：虚拟合集是根目录，单视频是根目录下的
 * MP4，而**多P视频本身是个可进入的目录**——进去看它的各分P，退出来回根目录。
 *
 * <p>与合集层的差别：这一层的 `cids` 是**真 cid**（同一个 aid 的多个分P），所以
 * [isVirtualCollectionMode] 置 false，切页走普通多P 分支（`aid` 不变、`cid = cids[i]`）。
 * 也正因如此，`aid` 必须在这里换成该视频的 aid——它此前是"收藏夹里的第 N 条"那个概念。
 *
 * @param triggeringIndex 触发这次进入的条目在**收藏夹那条列表**里的下标
 */
private fun PlayerActivity.enterMultiPageLayer(videoInfo: VideoInfo, triggeringIndex: Int) {
    if (returnPlaylist == null) {
        val back = PlayerData()
        back.title = videoTitle ?: ""
        back.pagenames = ArrayList(pagenames ?: emptyList())
        back.cids = ArrayList(cids ?: emptyList())
        back.currentPageIndex = triggeringIndex
        back.virtualCollection = true
        returnPlaylist = back
    }
    collectionId = 0L
    collectionTitle = null
    multiPageAid = videoInfo.aid
    multiPageTitle = videoInfo.title
    // 已经进层了，选集卡片那一行该换成「← 返回主合集」
    enterableCollection = null
    enterableMultiPage = null
    clearLocalPlaylistLayer()
    pagenames = ArrayList(videoInfo.pagenames)
    cids = ArrayList(videoInfo.cids)
    isVirtualCollectionMode = false
    aid = videoInfo.aid
    // 进了某个多P视频 = 当前这条换成了它，作者跟着换（**允许 0**：拿不到就是未知，
    // 点连播时按 aid 现查；沿用上一个作者会变成"连播拉到别人的投稿"）
    uploaderMid = PlayerQueueAuthorPolicy.authorAfterSwitch(videoInfo.uploaderMid(), uploaderMid)
    updateQueueModeButton()
    // 从第 1 个分P 起：这是用户主动点「进入分P」进目录，语义是"从这一层的第一集开始看"，
    // 不是"继续上次看的"。真正处理 #83「再次打开续到上次那个P」的是详情页入口
    // （VideoInfoFragment.playClick → MultiPageResumePolicy），那一条走的是直接起播上次的P。
    currentPageIndex = 0
    // 分P层同样是一条新列表：队列换成这一层的分P（顺序模式下等价于原来的"自动下一P"）
    rebuildQueueFromPlaylist(PlayQueueSource.COLLECTION, 0)
    MsgUtil.showMsg(getString(R.string.msg_player_entered_multi_page, videoInfo.title ?: ""))
    switchToOnlinePage(0, pagenames!![0])
}

/**
 * 弹出一层返回栈，回到切进合集之前的那条播放列表。
 *
 * @param advance true 用于"合集播完了"（接着放触发条的**下一条**）；
 *                false 用于用户在选集卡片里点「返回主合集」（回到触发的那一条本身）
 */
internal fun PlayerActivity.returnToCallerPlaylist(advance: Boolean) {
    val back = returnPlaylist ?: return
    val backPages = back.pagenames
    val backCids = back.cids
    if (backPages.isNullOrEmpty() || backCids.isNullOrEmpty()) return

    // 先记下"正要离开的是哪一层"：下面会把两个层字段都清零，之后再判断就只能看到 0 了
    val leavingCollection = collectionId != 0L

    val resume = (back.currentPageIndex + if (advance) 1 else 0)
        .coerceIn(0, backPages.size - 1)

    reportProgressNow(true, UiText.of("返回主合集前"), rememberLocal = false)

    // 返回栈里存的就是根目录层那条列表，它的 title 就是收藏夹名——拿它当根层标题，
    // 否则卡片会退化成"当前条目名"（见 rootTitle 的注释）
    rootTitle = back.title
    pagenames = ArrayList(backPages)
    cids = ArrayList(backCids)
    isVirtualCollectionMode = back.virtualCollection
    collectionId = 0L
    collectionTitle = null
    // 两个嵌套层都要清：返回后我们回到的是根目录（收藏夹虚拟合集），不在任何"文件夹"里
    multiPageAid = 0L
    multiPageTitle = null
    returnPlaylist = null
    currentPageIndex = resume

    // 回到上一层 = 又换了一条播放列表：队列跟着换回这一层（虚拟合集 → FAVORITE，其它 → COLLECTION）
    rebuildQueueFromPlaylist(
        if (back.virtualCollection) PlayQueueSource.FAVORITE else PlayQueueSource.COLLECTION,
        resume
    )

    MsgUtil.showMsg(
        when {
            !advance -> UiText.of("返回主合集")
            leavingCollection -> UiText.of("合集播放完毕，继续收藏夹")
            else -> UiText.of("分P播放完毕，继续收藏夹")
        }
    )
    switchToOnlinePage(resume, backPages[resume])
}

/**
 * 切换到本地播放的指定分页。
 *
 * 两种来源共用这里：
 * 1. **本地文件夹连播**（[localPlaylist] 非空）：`pageIndex` 在当前这一层（根层 = 各条，
 *    分P 层 = 某一项的 P1..Pn）的 pagenames 里，文件组由 [LocalPlaylistEntry.mediaAt] 给出；
 * 2. 老入口（单条多P 由 `LocalPageChooseActivity` 起播，或只有三条扁平列表的旧调用）：
 *    仍按 intent 里 `videoFileList` / `danmakuFileList` / `audioFileList` 的同下标取。
 */
private fun PlayerActivity.switchToLocalPage(
    pageIndex: Int,
    newTitle: String,
    localSwitch: LocalPageSwitchProgress.Prepared
) {
    val media = localSwitch.media
    // 换条/换页都重算一次"这条能不能进入分P"：自动连播切到下一条时若不重算，
    // 选集卡片上会留着上一条的「进入分P」，点进去播的是错的视频
    if (localPlaylist != null) {
        enterableLocalEntry = if (localLayerIndex >= 0) {
            null
        } else {
            localPlaylist!!.getOrNull(pageIndex)?.takeIf { it.pageCount() > 1 }
        }
    }
    doSwitchPage(newTitle, media.videoFile, media.danmakuFile, media.audioFile, pageIndex, localSwitch)
}

/** 先确认目标缓存能读，再落盘当前页；失败不改变页号、队列或正在读的目录。 */
private fun PlayerActivity.prepareLocalPageSwitch(
    media: LocalPageMedia?,
    autoAdvance: Boolean
): LocalPageSwitchProgress.Prepared? {
    if (destroyed || isFinishing || isOnlineVideo || isLiveMode) return null
    val prepared = LocalPageSwitchProgress.prepare(
        media = media,
        previousReady = isPrepared && ijkPlayer != null,
        autoAdvance = autoAdvance,
        resumeEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_FROM_LAST, true),
        savePrevious = { saveLocalProgressNow("切本地分P前") },
        readTarget = VideoMetaManager::readResumeMs,
    )
    if (prepared == null) {
        MsgUtil.showMsg(getString(R.string.text_load_failed))
        if (autoAdvance && finishWatching) stopAfterCompletion()
    }
    return prepared
}

/**
 * 按**当前所在的层**算出 [pageIndex] 这一页该读哪几个文件；取不到返回 null（调用方直接不动）。
 *
 * 根层与分P 层的下标语义不同：根层 `pageIndex` 数的是"夹里第几条"，分P 层数的是"这条的第几个P"。
 * 混用会把 P3 播成第 3 条视频——这正是多P 只能看 P1 那类问题的近亲，所以下标语义集中在这里判。
 */
private fun PlayerActivity.resolveLocalPageMedia(pageIndex: Int): LocalPageMedia? {
    val playlist = localPlaylist
    if (playlist != null) return PlayerLocalPageFiles.fromFolder(playlist, localLayerIndex, pageIndex)

    // 旧入口仍按页对齐视频、外部音轨和弹幕；缺失的可选文件保持空串。
    return PlayerLocalPageFiles.fromFlatLists(
        pageIndex, intent.getStringArrayListExtra("videoFileList"),
        danmakuFiles = { intent.getStringArrayListExtra("danmakuFileList") },
        audioFiles = { intent.getStringArrayListExtra("audioFileList") },
    )
}

/**
 * 丢掉"本地文件夹连播"这条会话的全部第二层状态。
 *
 * 一旦换到在线会话（进合集 / 进分P / 按 UP 主连播），[localPlaylist] 那套条目就失效了：
 * 留着的话选集卡片的 nestEntry 会照旧显示「进入分P」，点下去把本地文件塞进在线会话。
 * 今天这几条路对本地播放都进不去（`canLoadUploaderQueue` 对 `!isOnline` 返回 false），
 * 属于防御性清理，代价为零。
 */
internal fun PlayerActivity.clearLocalPlaylistLayer() {
    localPlaylist = null
    localLayerIndex = -1
    localRootResumeIndex = -1
    enterableLocalEntry = null
}

/**
 * 进入本地文件夹连播里某一项的**分P 层**（用户点选集卡片的「进入分P（N）」）。
 *
 * 与在线 [enterMultiPageLayer] 对称：根层位置记进 [localRootResumeIndex]，这一项播完再弹回根层。
 * 进入仍然**必须用户点**，不自动——理由同 [enterableCollection] 的注释。
 */
private fun PlayerActivity.enterLocalLayer(entryIndex: Int) {
    val playlist = localPlaylist ?: return
    val entry = playlist.getOrNull(entryIndex) ?: return
    val localSwitch = prepareLocalPageSwitch(entry.mediaAt(0), autoAdvance = false) ?: return

    localRootResumeIndex = currentPageIndex.coerceIn(0, playlist.size - 1)
    localLayerIndex = entryIndex
    enterableLocalEntry = null
    // 分P 层播的是这一项自己的 P1..Pn；根层标题留在 rootTitle 里给返回后显示
    pagenames = ArrayList(entry.pageNames.subList(0, entry.pageCount()))
    currentPageIndex = 0
    refreshPageNavButtons()
    MsgUtil.showMsg(getString(R.string.msg_player_entered_multi_page, entry.title))
    switchToLocalPage(0, pagenames!![0], localSwitch)
}

/**
 * 从分P 层弹回本地文件夹连播的根层。
 *
 * @param advance true = 这一项播完了自动前进到下一条（受自动连播开关管）；
 *                false = 用户点「← 返回主合集」，原地回到进来时那一条
 */
internal fun PlayerActivity.returnToLocalRoot(advance: Boolean) {
    val playlist = localPlaylist ?: return
    if (localLayerIndex < 0) return

    val resumeIndex = (localRootResumeIndex + if (advance) 1 else 0)
        .coerceIn(0, playlist.size - 1)
    val localSwitch = prepareLocalPageSwitch(playlist[resumeIndex].mediaAt(0), autoAdvance = advance) ?: return
    localLayerIndex = -1
    localRootResumeIndex = -1
    pagenames = playlist.mapTo(ArrayList()) { it.title }
    currentPageIndex = resumeIndex
    enterableLocalEntry = playlist.getOrNull(resumeIndex)?.takeIf { it.pageCount() > 1 }
    refreshPageNavButtons()
    switchToLocalPage(resumeIndex, pagenames!![resumeIndex], localSwitch)
}

/**
 * 执行分页切换的通用UI操作
 */
internal fun PlayerActivity.doSwitchPage(
    newTitle: String,
    newVideoUrl: String,
    newDanmakuUrl: String,
    newAudioTrackUrl: String,
    pageIndex: Int,
    localSwitch: LocalPageSwitchProgress.Prepared? = null,
    online: PlayerData? = null
) {
    if (destroyed) return

    if (localSwitch != null || online != null) {
        // 旧页已经保存。新页 prepare 前不再持有旧页的播放时间或一次性定位。
        isPrepared = false
        isPlaying = false
        video_now = 0
        video_all = 0
        pendingExplicitSeekMs = 0L
        pendingInternalResumeMs = -1L
        restoredFromSaveState = false
        pendingLocalPageResumeMs = localSwitch?.historyMs ?: 0L
    }

    resetDashState()
    releaseAudioTrack()
    // 上一页的锁定随音轨一起作废，新一P 由 onPrepared → initAudioTrack 重新判定（反馈 #231）
    unlockExternalAudioSpeed()
    // 换了文件就是新的一次起播，锁 1x 的提示该重新说一遍
    externalAudioSpeedHintShown = false
    // 新分页不能继续复用上一页的外部音轨，但要用**本页**的音轨（没有则置空）
    audioTrackUrl = newAudioTrackUrl.takeIf { it.isNotEmpty() }
    val oldPlayer = ijkPlayer
    ijkPlayer = null
    runCatching { oldPlayer?.stop() }
    releaseIjkPlayerAsync(oldPlayer)
    releaseDanmaku()

    video_url = newVideoUrl
    // 换了分P/文件就是另一条流：旧候选表与"已试线路"作废（新页面的地址由调用方重新给进来）；
    // 死 host 的记忆保留——它是"这台机器本次播放内不给数据"，与哪一分P 无关
    videoUrlCandidates = ArrayList(online?.videoUrlCandidates.orEmpty())
    videoLineTried.clear()
    if (online != null) {
        videoLineTried.add(newVideoUrl)
        vodRouting.quality = VodRouteQuality(online.qn, online.servedMuxedQn)
        currentQuality = vodRouting.quality.muxedDisplay
        qnStrList = online.qnStrList
        qnValueList = online.qnValueList
    }
    danmaku_url = newDanmakuUrl
    // 切P 后本地视频的目录与落盘去重都要跟着换：每个分P 各有自己的 `.video_meta.json`，
    // 沿用上一P 的目录会把这一P 的位置写进别人的文件
    localMediaDir = localSwitch?.directory
        ?: if (online != null || newVideoUrl.contains("http")) null else File(newVideoUrl).absoluteFile.parentFile
    // 正在播放的目录随之换人：缓存页的「双文件机会式重封装」据此跳过它（见 CacheAudioRepair）
    CacheAudioRepair.setPlayingDir(localMediaDir)
    lastSavedLocalProgressMs = -1L
    setPlayerTitle(newTitle)
    videoTitle = newTitle

    // 换条/换页后「这一份文件是不是纯音频」必须重算（控制台反馈 #325）：
    // 缓存文件夹连播时上一条是音乐、下一条可能是视频，模式与按钮都得跟着变。
    // 只有「文件本身只有音轨」才自动进听视频模式；也只有这种自动进入的模式才自动退出——
    // 用户自己点开听视频模式看普通视频的，换页不替他做主。
    val switchedAudioOnly =
        (localSwitch != null || !newVideoUrl.contains("http")) && LocalAudioOnlyPolicy.isAudioOnlyFile(newVideoUrl)
    isLocalAudioFile = switchedAudioOnly
    if (switchedAudioOnly) {
        audioOnlyForcedByFile = true
        if (!isAudioOnlyMode) {
            isAudioOnlyMode = true
            updateAudioOnlyButton()
            updateAudioOnlyUI()
        }
    } else if (audioOnlyForcedByFile) {
        audioOnlyForcedByFile = false
        isAudioOnlyMode = false
        updateAudioOnlyButton()
        updateAudioOnlyUI()
    }
    if (hasBound_btn_audio_only) {
        // 纯音频文件没有「切回视频」可言，这个按钮整条隐掉（起播时也是这么处理的）
        btn_audio_only.visibility = if (isLocalAudioFile) View.GONE else View.VISIBLE
    }

    loading_info.visibility = View.VISIBLE
    anim_loading!!.start()
    loading_text0.text = UiText.fmt(UiText.of("加载P%1\$s"), pageIndex + 1)
    isPrepared = false
    isPlaying = false
    isBuffering = false
    danmakuPausedForBackground = false
    finishWatching = false
    syncKeepScreenOn()
    pauseOnlineTimer()
    progress_history = 0
    // 新的一P要从头开始计时：不重置的话旧P的位置（比如 300000ms）会一直满足 15 秒差值条件，
    // 新P播到 1 秒就被上报一次，把该P原本的续播进度冲掉
    lastReportedProgressMs = -1L
    lastReportedProgressSec = -1L
    // 同一个互动离线包的分支也走这里；普通选集/缓存列表才开启新的一次选择。
    val retainInteractionChoices = localSwitch == null && !isOnlineVideo && OptionalFeatures.isOfflineInteraction(this)
    if (retainInteractionChoices) {
        subtitleController.resetForInteractionBranch()
    } else {
        danmakuChoice.resetForNewVideo()
        subtitleController.resetForNewVideo()
    }
    // 26.11.16 崩溃 #352 的同源问题：字幕选择框要是还开着，它挂着的是上一P 的列表，
    // 点下去会加载上一P 的字幕（回调已加边界保护，不会崩，但行为仍是错的）。换P 统一收起卡片。
    hideAllCards()
    viewPoints = null
    viewPointAdapter = null
    btn_viewpoint.visibility = View.GONE
    // #34：**换P 必须立刻清空自动跳过状态**，不能等新一P 的 view_points 回来再覆盖。
    // 旧实现只清 viewPoints（那是"分段列表"的 UI 数据），`skipSegments` 还是上一P 的，
    // 于是新一P 播到上一P 的片头秒数时会被 250ms 定时器命中 → 在新的一P 里凭空跳一下。
    // reset() 同时让在途的旧请求作废（见 loadViewPoints 的代次令牌）。
    skipDecider.reset()
    skipQuietUntilMs = 0L
    // 「询问」档的已问集合跟着上一次 reset 一起清，保证每集都能重新问一次
    askedSkipKeys.clear()
    // 附加标注按 cid 落，换P 后整张作废；下一次 tick 会按新的一P 重新要
    segmentOverlay?.reset()
    localSegmentCid = 0L
    localSegmentIsPgc = false
    localSegmentsLoadedDir = null
    // 进度条上的片段标记也是按 cid 画的，跟着一起清（含圆屏弧形进度条，否则新一P 会带着上一P 的色块起播）
    refreshSegmentMarks()
    renderPlayerTitle()

    interactionData = null
    currentEdgeId = 0
    currentQuestion = null
    questionShown = false
    interactionChoiceLayout?.visibility = View.GONE
    interactionChoiceLayout?.removeAllViews()

    // 原生库不可用时 helper 自己提示并 finish，这里只需停下重建
    ijkPlayer = createIjkPlayerOrBail() ?: return
    bindDanmakuView()

    setDisplay()

    val sourceGeneration = vodRouting.navigationToken
    layout_control.postDelayed({
        if (destroyed || sourceGeneration != vodRouting.navigationToken) return@postDelayed
        CenterThreadPool.run {
            if (destroyed || sourceGeneration != vodRouting.navigationToken) return@run

            runOnUiThread {
                if (destroyed || sourceGeneration != vodRouting.navigationToken) return@runOnUiThread
                loading_text0.text = UiText.of("装填弹幕中")
                loading_text1.text = "(≧∇≦)"
            }

            loadDanmakuForCurrentSource()

            if (!destroyed) {
                subtitleController.applyDefault()
            }

            if (!destroyed && isOnlineVideo && aid > 0 && cid > 0) {
                loadHighEnergyData()
            }

            if (!destroyed && isOnlineVideo && aid > 0 && cid > 0 && needViewPoints()) {
                loadViewPoints()
            } else if (!destroyed && !isOnlineVideo && !isLiveMode) {
                loadLocalSegments()
            }

            if (!destroyed && isOnlineVideo && aid > 0 && cid > 0) {
                loadInteractionVideo()
            }
        }
    }, 60)
}
