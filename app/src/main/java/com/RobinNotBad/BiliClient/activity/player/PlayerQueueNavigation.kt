package com.RobinNotBad.BiliClient.activity.player

import android.view.View
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.KEY_PLAY_QUEUE_MODE
import com.RobinNotBad.BiliClient.model.Collection
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.player.CollectionAutoPlayPolicy
import com.RobinNotBad.BiliClient.player.PlayQueueItem
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.player.PlayQueueSource
import com.RobinNotBad.BiliClient.player.PlaySessionStore
import com.RobinNotBad.BiliClient.player.PlayerQueueAuthorPolicy
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText

/**
 * 把当前 [pagenames]/[cids] 映射成队列项。
 *
 * 三种列表的语义不同，不能一律按 cids[i] 当 cid：
 * - 虚拟合集（收藏夹/UP 主投稿）：cids 里存的是 **aid**，cid 等切页时再解析首个分P（传 0）；
 * - 本地缓存：cids 里是本地序号，aid 无意义（传原始值）；
 * - 真实多P：aid 是同一个视频，cids 里是真 cid。
 */
private fun PlayerActivity.playlistQueueItems(): List<PlayQueueItem> = PlayerQueueSession.playlistItems(pagenames, cids, aid, isVirtualCollectionMode || !isOnlineVideo)

/** 当前播放列表的来源（只用于会话记录与队列 token 的元信息）。 */
internal fun PlayerActivity.detectQueueSource(): PlayQueueSource = when {
    isLiveMode -> PlayQueueSource.SINGLE
    !isOnlineVideo -> PlayQueueSource.LOCAL_CACHE
    isVirtualCollectionMode -> PlayQueueSource.FAVORITE
    else -> PlayQueueSource.COLLECTION
}

/**
 * 按当前播放列表重建队列；只有一项时队列置空（单条视频没有"下一个"）。
 *
 * 模式从 [KEY_PLAY_QUEUE_MODE] 读，跨视频记忆用户上次选的顺序/倒序/随机/单曲。
 */
internal fun PlayerActivity.rebuildQueueFromPlaylist(source: PlayQueueSource, index: Int) {
    val items = playlistQueueItems()
    if (items.size <= 1) {
        queueSession.clear()
        updateQueueModeButton()
        return
    }
    queueSession.replace(
        items, index.coerceIn(items.indices),
        PlayQueueMode.fromStorage(SharedPreferencesUtil.getString(KEY_PLAY_QUEUE_MODE, null)),
        source
    )
    updateQueueModeButton()
    persistQueueToken()
}

internal fun PlayerActivity.restoreQueueTokenIfMatches() {
    when (val result = queueSession.restore(currentPageIndex, ::playlistQueueItems)) {
        PlayerQueueSession.RestoreResult.Ignored -> Unit
        is PlayerQueueSession.RestoreResult.Mismatch ->
            Logu.d("连播队列", "token 与当前播放列表不对齐（${result.savedSize} vs ${result.playlistSize}），忽略")
        is PlayerQueueSession.RestoreResult.Restored -> {
            updateQueueModeButton()
            Logu.d("连播队列", "从 token 恢复：${result.queue.size} 项，模式=${result.queue.mode}")
        }
    }
}

/** 队列 token 只在队列变化/退出时写，不跟会话心跳每次写。 */
internal fun PlayerActivity.persistQueueToken() = PlaySessionStore.saveQueueToken(queueSession.tokenForPersistence())

/**
 * 连播按钮：有队列时点一下切模式（模式名走 toast），没队列但知道 UP 主时点了懒加载 UP 主投稿。
 *
 * 26.11.06 起按钮从文字改成图标（lucide corner-down-right），所以「当前是哪一档」不再常显，
 * 只在点按的 toast 与 contentDescription 里给出（见 [updateQueueModeButton]）。
 */
internal fun PlayerActivity.setupQueueButton() {
    updateQueueModeButton()
    queue_mode_btn.setOnClickListener {
        val queue = playQueue
        if (queue != null && queue.size > 1) {
            val mode = queue.cycleMode()
            SharedPreferencesUtil.putString(KEY_PLAY_QUEUE_MODE, mode.storageValue)
            persistQueueToken()
            updateQueueModeButton()
            MsgUtil.showMsg(getString(R.string.player_queue_mode_toast, queueModeLabel(mode)))
            return@setOnClickListener
        }
        // 反馈 #399：先认这条视频所属的真实合集——合集里的第 5 集点连播，应该接着放第 6 集，
        // 而不是拉一堆 UP 主的别的投稿。认不出来（不是合集/只有一集）才退回 UP 主投稿那条老路。
        if (startOwnCollectionQueue()) return@setOnClickListener
        if (canLoadUploaderQueue()) loadUploaderQueue()
        else MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_empty)))
    }
    // 长按总是尝试拉 UP 主投稿队列（即便手里已有收藏夹/合集队列），给用户一个"换成 UP 主连播"的入口
    queue_mode_btn.setOnLongClickListener {
        if (canLoadUploaderQueue()) {
            loadUploaderQueue()
            true
        } else false
    }
}

/**
 * 能不能「按 UP 主投稿」拉队列（判据在 [PlayerQueueAuthorPolicy.canLoadUploader]）。
 *
 * 判据不是「有没有登录」：作者 mid 未知（旧会话 / 只拿到 aid 的入口）时也能点，
 * [loadUploaderQueue] 会按 aid 现查一次真实作者。直播与本地文件没有 UP 主投稿可拉；
 * 番剧（PGC）同理——它连的是剧集列表、不是某个 UP 主的投稿，给这个按钮只会点了报错。
 */
internal fun PlayerActivity.canLoadUploaderQueue(): Boolean = PlayerQueueAuthorPolicy.canLoadUploader(
    isLive = isLiveMode,
    isPgc = pgcPlaybackFlag,
    isOnline = isOnlineVideo,
    uploaderMid = uploaderMid,
    aid = aid
)

internal fun PlayerActivity.updateQueueModeButton() {
    val queue = playQueue
    val hasQueue = queue != null && queue.size > 1
    val canLoadUploader = canLoadUploaderQueue()
    if (isLiveMode || (!hasQueue && !canLoadUploader)) {
        queue_mode_btn.visibility = View.GONE
        return
    }
    queue_mode_btn.visibility = View.VISIBLE
    // 26.11.06 起按钮只画图标，没有文字可写：当前模式改由点按后的 toast（[setupQueueButton]）
    // 与这里写进 contentDescription 的描述传达，读屏/长按提示也能知道现在是哪一档。
    queue_mode_btn.contentDescription = if (hasQueue) {
        getString(R.string.player_queue_mode_toast, queueModeLabel(queue!!.mode))
    } else {
        getString(R.string.player_queue_btn_label)
    }
}

private fun PlayerActivity.queueModeLabel(mode: PlayQueueMode): String = getString(
    when (mode) {
        PlayQueueMode.SEQUENTIAL -> R.string.player_queue_mode_sequential
        PlayQueueMode.REVERSE -> R.string.player_queue_mode_reverse
        PlayQueueMode.SHUFFLE -> R.string.player_queue_mode_shuffle
        PlayQueueMode.REPEAT_ONE -> R.string.player_queue_mode_repeat_one
    }
)

/**
 * 手动「下一个」（按键/耳机线控）：队列优先，队列走不动时返回 false 交给调用方回落多P逻辑。
 *
 * 先判 [hasMultiplePages]：切页依赖 pagenames/cids，队列虽然存在但当前列表不可切时不能白移游标。
 */
internal fun PlayerActivity.playNextFromQueue(): Boolean {
    val index = queueSession.manualTarget(currentPageIndex, forward = true, canSwitch = ::hasMultiplePages) ?: return false
    switchToPage(index)
    return true
}

internal fun PlayerActivity.playPreviousFromQueue(): Boolean {
    val index = queueSession.manualTarget(currentPageIndex, forward = false, canSwitch = ::hasMultiplePages) ?: return false
    switchToPage(index)
    return true
}

/** 懒加载 UP 主投稿当连播队列（第一页 40 条）。 */
private fun PlayerActivity.loadUploaderQueue() {
    if (isLiveMode || !isOnlineVideo) {
        MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_empty)))
        return
    }
    if (queueSources.uploaderLoading) return
    val currentAid = aid
    queueSources.loadUploader(currentAid, uploaderMid, onStarted = {
        MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_loading)))
    }) result@{ authorMid, cards, ok ->
        if (destroyed) return@result
        if (!ok) {
            MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_failed)))
            return@result
        }
        // 只装到发起请求时的稿件，避免把过期队列接到用户刚切换的新稿件。
        if (aid != currentAid) {
            Logu.d("连播队列", "期间切到了别的视频（$currentAid → $aid），丢弃这次 UP 主投稿队列")
            return@result
        }
        uploaderMid = authorMid
        applyUploaderQueue(cards)
    }
}

/**
 * 把 UP 主投稿列表装成虚拟合集层 + 队列。
 *
 * 与 [enterCollectionPlaylist] 一样先压 [returnPlaylist]（这样"返回主合集"仍能回到原来的播放列表），
 * 区别是**不立刻切页**：用户点「连播」时正在看的这条不该被换掉，只是把"下一个是谁"接上。
 */
private fun PlayerActivity.applyUploaderQueue(cards: List<VideoCard>) {
    val items = ArrayList<PlayQueueItem>(cards.size + 1)
    for (card in cards) {
        if (card.aid <= 0L) continue
        items.add(PlayQueueItem(card.aid, 0L, card.title ?: ""))
    }
    if (items.isEmpty()) {
        MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_failed)))
        return
    }
    // 当前视频不在投稿第一页（老视频）时插到队首：保证它自己仍是"当前项"，
    // 而"下一个"是投稿列表的最新一条。
    var index = items.indexOfFirst { it.aid == aid }
    if (index < 0) {
        items.add(0, PlayQueueItem(aid, 0L, videoTitle ?: ""))
        index = 0
    }
    if (items.size <= 1) {
        MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_empty)))
        return
    }

    // 与进入合集同语义：当前层压进返回栈（只压一层），再换成本层列表
    if (pagenames != null && pagenames!!.isNotEmpty()) {
        val back = PlayerData()
        back.title = rootTitle ?: videoTitle ?: ""
        back.pagenames = ArrayList(pagenames!!)
        back.cids = ArrayList(cids ?: emptyList())
        back.currentPageIndex = currentPageIndex
        back.virtualCollection = isVirtualCollectionMode
        returnPlaylist = back
    }
    collectionId = 0L
    collectionTitle = null
    multiPageAid = 0L
    multiPageTitle = null
    enterableCollection = null
    enterableMultiPage = null
    clearLocalPlaylistLayer()
    val uploaderName = cards.firstOrNull { !it.upName.isNullOrEmpty() }?.upName
    if (!uploaderName.isNullOrEmpty()) rootTitle = uploaderName
    pagenames = ArrayList(items.map { it.title })
    cids = ArrayList(items.map { it.aid })
    isVirtualCollectionMode = true
    currentPageIndex = index
    queueSession.replace(
        items = items,
        index = index,
        mode = PlayQueueMode.fromStorage(SharedPreferencesUtil.getString(KEY_PLAY_QUEUE_MODE, null)),
        source = PlayQueueSource.UPLOADER
    )
    // 用户明确点了「连播」：本次会话自动前进，即使用户全局关了「自动连播」（不改全局设置）
    auto_next_enabled = true
    updateAutoNextButton()
    // 列表换了，选集按钮/自动下一P 按钮要重新可见。规则集中在 refreshPageNavButtons
    // （onPrepared、本函数、本地文件夹连播进出分P 层共用同一套；漏绑监听就是「看得见、点不动」）
    refreshPageNavButtons()
    updateQueueModeButton()
    persistQueueToken()
    MsgUtil.showMsg(getString(R.string.player_queue_loaded, items.size.toString(), queueModeLabel(playQueue!!.mode)))
    Logu.d("连播队列", "UP 主投稿队列已载入：${items.size} 项，当前下标=$index，作者 mid=$uploaderMid")
}

/**
 * 当前正在播的那一条的 aid。
 *
 * <p>虚拟合集/投稿队列那一层的 `cids` 里装的是 aid，所以按当前页取；普通单视频就是 [aid]。
 * 播完自动接下一集时要用它复核「查的还是同一条」，避免查询回来时用户已经换片。
 */
private fun PlayerActivity.currentQueueAid(): Long {
    if (isVirtualCollectionMode) {
        val list = cids
        if (list != null && currentPageIndex in list.indices) return list[currentPageIndex]
    }
    return aid
}

/**
 * 值不值得为当前这条去查一次它所属的合集（判据在 [CollectionAutoPlayPolicy.shouldLookupCollection]）。
 *
 * <p>已经在合集/投稿队列层里时不查：那层的顺序本来就是对的；收藏夹层也不查
 * （26.10.16 的约定：不替用户偷偷把收藏夹换成合集）。
 */
internal fun PlayerActivity.canLookupOwnCollection(): Boolean = CollectionAutoPlayPolicy.shouldLookupCollection(
        isOnline = isOnlineVideo,
        isLive = isLiveMode,
        isPgc = pgcPlaybackFlag,
        inCollection = collectionId != 0L || isVirtualCollectionMode || returnPlaylist != null
    ) && currentQueueAid() > 0L

/**
 * 点「连播」时的第一选择：查这条视频所属的真合集，查到了就把队列换成合集顺序。
 *
 * @return true = 这次点击已经由这里接手（查到并换了列表），调用方不要再走 UP 主投稿那条路；
 *         false = 这条不是合集视频，调用方按原逻辑继续。
 */
private fun PlayerActivity.startOwnCollectionQueue(): Boolean {
    if (!canLookupOwnCollection()) return false
    if (queueSources.collectionLoading) return true
    val queryAid = currentQueueAid()
    queueSources.loadCollection(queryAid, "合集查询失败") result@{ collection, items ->
        if (destroyed || currentQueueAid() != queryAid) return@result
        if (collection != null && CollectionAutoPlayPolicy.shouldFollowCollection(
                isOnline = isOnlineVideo,
                isLive = isLiveMode,
                isPgc = pgcPlaybackFlag,
                inCollection = collectionId != 0L || returnPlaylist != null,
                episodeCount = items.size,
                currentAid = queryAid
            )
        ) {
            if (applyCollectionQueue(collection, items, queryAid, advance = false)) return@result
        }
        // 不是合集 / 只有一集：退回 UP 主投稿那条老路，别让按钮点了没反应
        if (canLoadUploaderQueue()) loadUploaderQueue()
        else MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_empty)))
    }
    return true
}

/**
 * 把播放列表换成这条视频所属的真合集（`ugc_season`），从 [startAid] 那一集（或它的下一集）开始。
 *
 * <p>与 [enterCollectionPlaylist] 的区别：这里**不进层压栈**——用户是在某条独立视频上点
 * 「连播」，手里没有「主播放列表」要回去，压一层空栈只会让返回按钮指向不存在的层。
 * 其余数据形状完全一致（`cids` 装 aid、[isVirtualCollectionMode]=true），所以切集逻辑不用改。
 *
 * @param advance false = 从 [startAid] 这一集本身开始（点「连播」）；
 *                true = 播完了，接它的下一集（播完自动连播）。
 * @return false = 列表里定位不到这条 / 已经是最后一集，调用方按「没有下一集」处理。
 */
private fun PlayerActivity.applyCollectionQueue(
    collection: Collection,
    items: List<Collection.PlaylistItem>,
    startAid: Long,
    advance: Boolean
): Boolean {
    if (items.size <= 1) return false
    val found = CollectionAutoPlayPolicy.episodeIndex(items.map { it.aid }, startAid)
    if (found == CollectionAutoPlayPolicy.NO_INDEX) return false
    val targetIndex = if (advance) found + 1 else found
    if (targetIndex !in items.indices) return false

    collectionId = collection.id.toLong()
    collectionTitle = collection.title
    multiPageAid = 0L
    multiPageTitle = null
    enterableCollection = null
    enterableMultiPage = null
    clearLocalPlaylistLayer()
    pagenames = ArrayList(items.map { it.title })
    cids = ArrayList(items.map { it.aid })
    isVirtualCollectionMode = true
    currentPageIndex = targetIndex
    // 换了一条播放列表：连播队列跟着换成合集条目，否则播完时队列还在按旧顺序算
    rebuildQueueFromPlaylist(PlayQueueSource.COLLECTION, targetIndex)
    // 用户点了「连播」/已经在按合集自动前进：本次会话自动前进，不改全局设置
    auto_next_enabled = true
    updateAutoNextButton()
    refreshPageNavButtons()
    updateQueueModeButton()
    persistQueueToken()
    if (advance) {
        switchToOnlinePage(targetIndex, pagenames!![targetIndex])
    } else {
        MsgUtil.showMsg(
            getString(
                R.string.player_queue_collection_loaded,
                collection.title ?: "",
                items.size.toString()
            )
        )
    }
    Logu.d("连播队列", "已按合集连播：collection=${collection.id}，共 ${items.size} 集，起播下标=$targetIndex，advance=$advance")
    return true
}

/**
 * 一集播完了：属于真合集时接着放下一集；否则按原来的「播完即停」收尾。
 *
 * <p>只在 [auto_next_enabled] 且这条**不在**收藏夹/多P/合集层时被调用（见完成回调的分支顺序），
 * 所以这里不必再判「要不要自动前进」，只管查合集、查不到就停。
 */
internal fun PlayerActivity.followOwnCollectionOnComplete() {
    if (queueSources.collectionLoading || !canLookupOwnCollection()) {
        stopAfterCompletion()
        return
    }
    val queryAid = currentQueueAid()
    queueSources.loadCollection(queryAid, "播完查合集失败") result@{ collection, items ->
        if (destroyed || currentQueueAid() != queryAid) return@result
        if (collection != null && CollectionAutoPlayPolicy.shouldFollowCollection(
                isOnline = isOnlineVideo,
                isLive = isLiveMode,
                isPgc = pgcPlaybackFlag,
                inCollection = collectionId != 0L || returnPlaylist != null,
                episodeCount = items.size,
                currentAid = queryAid
            )
        ) {
            if (applyCollectionQueue(collection, items, queryAid, advance = true)) return@result
        }
        stopAfterCompletion()
    }
}

/**
 * 播完就停：把完成回调里原来那段收尾搬出来，供「没有下一集」的两处复用。
 */
internal fun PlayerActivity.stopAfterCompletion() {
    isPlaying = false
    isBuffering = false
    syncKeepScreenOn()
    pauseOnlineTimer()
    try { audioPlayer?.pause() } catch (_: Exception) {}
    if (hasDanmaku && mDanmakuView != null) mDanmakuView!!.pause()
    btn_control.setImageResource(R.drawable.btn_player_play)
    if (mediaControls.hasSession) {
        updateMediaSessionPlaybackState()
    }
    // 正常播完不再出声，把焦点还给别人（单曲循环/自动连播/互动分支各自继续播或已单独处理）
    abandonAudioFocus()
}

internal fun PlayerActivity.toggleAutoNext() {
    auto_next_enabled = !auto_next_enabled
    updateAutoNextButton()
    // 「播放默认值 → 自动连播 = 沿用上次」的记录位（列表场景记在列表那份，反馈 #417）
    rememberSceneLastUsed(
        SettingsKeys.PLAYER_LAST_AUTONEXT,
        SettingsKeys.PLAYER_LAST_AUTONEXT_LIST,
        auto_next_enabled
    )
    MsgUtil.showMsg(if (auto_next_enabled) UiText.of("已开启自动连播") else UiText.of("已关闭自动连播"))
}

internal fun PlayerActivity.updateAutoNextButton() {
    btn_auto_next.setImageResource(if (auto_next_enabled) R.drawable.icon_auto_next_on else R.drawable.icon_auto_next_off)
}
