package com.RobinNotBad.BiliClient.activity.player

import android.content.Intent
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.api.FavoriteApi
import com.RobinNotBad.BiliClient.api.LikeCoinFavApi
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.model.Stats
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.PageOrderStore
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.google.android.material.R as MaterialR

/**
 * 接线 7 个动作类按钮（26.11.15）。
 *
 * 显隐不在这里定：它们是「点了才有用」的按钮，摆进槽位就该看得见。能不能用由点击时判断——
 * 直播、本地文件、未登录会直接给一句提示。这样不会出现「设置页摆了按钮、播放页却一片空白」，
 * 也不会让 slot 渲染逻辑再多一套隐藏规则。
 */
internal fun PlayerActivity.initActionButtons() {
    btn_sleep_timer.visibility = View.VISIBLE
    btn_like.visibility = View.VISIBLE
    btn_coin.visibility = View.VISIBLE
    btn_favorite.visibility = View.VISIBLE
    btn_download.visibility = View.VISIBLE
    btn_prev_video.visibility = View.VISIBLE
    btn_next_video.visibility = View.VISIBLE
    btn_zoom.visibility = View.VISIBLE
    btn_cast.visibility = View.VISIBLE
    btn_sleep_timer.setOnClickListener { showSleepTimerCard() }
    btn_like.setOnClickListener { toggleLike() }
    btn_coin.setOnClickListener { showCoinCard() }
    btn_favorite.setOnClickListener { showFavoriteCard() }
    btn_download.setOnClickListener { startDownloadCurrentVideo() }
    btn_prev_video.setOnClickListener { playPreviousVideo() }
    btn_next_video.setOnClickListener { playNextVideo() }
    btn_zoom.setOnClickListener { toggleVideoZoom() }
    btn_cast.setOnClickListener { startCastCurrentVideo() }

    // 听视频 / 视频信息 / 分P / 自动连播在 initUI 阶段就能判定可用性，避免加载期间一直隐藏
    if (!isLiveMode && !isLocalAudioFile) {
        updateAudioOnlyButton()
        btn_audio_only.setOnClickListener { toggleAudioOnlyMode() }
        btn_audio_only.visibility = View.VISIBLE
    } else {
        btn_audio_only.visibility = View.GONE
    }
    if (isOnlineVideo && !isLiveMode && aid > 0) {
        btn_video_info.visibility = View.VISIBLE
        btn_video_info.setOnClickListener {
            val intent = Intent(this, VideoInfoActivity::class.java)
            intent.putExtra("aid", aid)
            startActivity(intent)
        }
    } else {
        btn_video_info.visibility = View.GONE
    }
    refreshPageNavButtons()

    refreshSleepTimerIcon()
    refreshLikeIcon()
    refreshZoomIcon()
    if (hasBound_button_pool) buttonSlots?.syncMirrors()
}

/** 点赞 / 投币 / 收藏 / 下载只对在线视频有意义：直播没有稿件，本地文件没有 aid。 */
private fun PlayerActivity.canUseVideoActions(): Boolean {
    if (!isOnlineVideo || isLiveMode || aid <= 0) {
        MsgUtil.showMsg(getString(R.string.player_action_unavailable))
        return false
    }
    return true
}

/** 这些动作都要 Cookie；未登录时接口只会返回空结果，先说清楚原因。 */
private fun PlayerActivity.ensureLoggedIn(): Boolean {
    if (SharedPreferencesUtil.getLong("mid", 0) != 0L) return true
    MsgUtil.showMsg(getString(R.string.player_action_need_login))
    return false
}

/**
 * 动作类按钮共用的页内卡片。
 *
 * 睡眠定时 / 投币 / 收藏都只有「标题 + 若干整行按钮」，给它们各写一张 XML 卡片会让
 * `activity_player.xml` 再涨两百行，而三者永远不同时出现，所以共用一个壳子，
 * 行内容在代码里填（收藏夹有几个、定时给几档，都是运行时才知道的）。
 */
private fun PlayerActivity.showActionCard(title: CharSequence) {
    // 先全关：同一时刻只留一张卡片，否则两张会叠在屏幕正中
    batteryUi.hideBanner()
    hideAllCards()
    action_card_title.text = title
    action_card_options.removeAllViews()
    layout_card_bg.visibility = View.VISIBLE
    action_card.visibility = View.VISIBLE
    autohideReset()
}

/** 往当前动作卡片里加一整行按钮，样式跟「跳到指定时间」的确认键一致。 */
private fun PlayerActivity.addActionRow(text: CharSequence, enabled: Boolean = true, onClick: () -> Unit) {
    val row = Button(this)
    row.text = text
    if (strictStyle) {
        row.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.strict_label_medium))
        row.setTextColor(ThemeAttrs.color(row.context, MaterialR.attr.colorOnSurface))
    } else {
        row.textSize = 13f
    }
    row.isAllCaps = false
    row.gravity = Gravity.CENTER
    row.isEnabled = enabled
    row.alpha = if (enabled) 1f else 0.6f
    // 按压态底色跟界面风格走：M3 取 player_m3_action_background，经典取 background_card_borderless
    val actionBackground = ThemeAttrs.drawableRes(this, R.attr.playerActionBackground)
    if (actionBackground != 0) row.setBackgroundResource(actionBackground)
    row.layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        if (strictStyle) ViewGroup.LayoutParams.WRAP_CONTENT else resources.getDimensionPixelSize(R.dimen.touch_min)
    ).apply {
        if (strictStyle) row.minHeight = resources.getDimensionPixelSize(R.dimen.strict_button_height)
        if (strictStyle && action_card_options.childCount > 0) {
            topMargin = resources.getDimensionPixelSize(R.dimen.space_xs)
        }
    }
    if (enabled) row.setOnClickListener { onClick() }
    action_card_options.addView(row)
}

/**
 * 睡眠定时卡片。
 *
 * 为什么要这个按钮：手表场景基本是躺着戴耳机听，听完一集就睡着，没人会再抬手点暂停——
 * 让它自己停，比什么播放增强都实用。档位取整刻钟，够细又不用滑条。
 */
private fun PlayerActivity.showSleepTimerCard() {
    showActionCard(getString(R.string.player_action_card_sleep_timer))
    for (minutes in intArrayOf(15, 30, 60, 90)) {
        addActionRow(getString(R.string.player_sleep_timer_minutes, minutes)) {
            startSleepTimer(minutes)
            hideAllCards()
        }
    }
    if (sleepTimerMinutes > 0) {
        addActionRow(getString(R.string.player_sleep_timer_off)) {
            cancelSleepTimer()
            MsgUtil.showMsg(getString(R.string.player_sleep_timer_cancelled))
            hideAllCards()
        }
    }
}

private fun PlayerActivity.startSleepTimer(minutes: Int) {
    cancelSleepTimer()
    sleepTimerMinutes = minutes
    val task = Runnable {
        sleepTimerRunnable = null
        sleepTimerMinutes = 0
        refreshSleepTimerIcon()
        if (isPlaying) {
            playerPause()
            updateMediaSessionPlaybackState()
        }
        MsgUtil.showMsg(getString(R.string.player_sleep_timer_fired))
        // 到点后的去向与上游一致：听视频只暂停、播放队列留着（睡着后再点开继续还在原处）；
        // 看视频则直接离开播放页——否则人已经睡了，屏幕还停在播放器上耗电。
        // finish() 内部会先 pause 再上报进度，锁定期间被拦下时也已经停声。
        if (!isAudioOnlyMode) finish()
    }
    sleepTimerRunnable = task
    mainHandler?.postDelayed(task, minutes * 60_000L)
    refreshSleepTimerIcon()
    MsgUtil.showMsg(getString(R.string.player_sleep_timer_set, minutes))
}

internal fun PlayerActivity.cancelSleepTimer() {
    sleepTimerRunnable?.let { mainHandler?.removeCallbacks(it) }
    sleepTimerRunnable = null
    sleepTimerMinutes = 0
    refreshSleepTimerIcon()
}

/** 定时生效时换成「走时」图标，一眼能看出它还开着。影子靠 400ms 的镜像同步跟着换。 */
private fun PlayerActivity.refreshSleepTimerIcon() {
    if (!hasBound_btn_sleep_timer) return
    btn_sleep_timer.setImageResource(
        if (sleepTimerMinutes > 0) R.drawable.icon_player_clock_fading else R.drawable.ic_player_more_moon
    )
}

/**
 * 点赞：一键切换。
 *
 * 状态口径：第一次点先查 `archive/relation`（[liked] 还是 `null` 的时候），之后按本地值翻转，
 * 这样「点一下就变」的手感不用等网络，且不会出现「连点两下把赞点掉又点回来还显示已赞」。
 */
private fun PlayerActivity.toggleLike() {
    if (!canUseVideoActions() || !ensureLoggedIn()) return
    val targetAid = aid
    CenterThreadPool.run {
        val code: Int = try {
            val current = liked ?: queryLiked().also { liked = it }
            LikeCoinFavApi.like(targetAid, if (current) 0 else 1)
        } catch (e: Exception) {
            MsgUtil.err(UiText.of("点赞"), e)
            -1
        }
        if (code == 0) liked = liked != true
        val ok = code == 0
        val nowLiked = liked == true
        runOnUiThread {
            if (destroyed) return@runOnUiThread
            refreshLikeIcon()
            MsgUtil.showMsg(
                getString(
                    when {
                        !ok -> R.string.player_action_failed
                        nowLiked -> R.string.player_like_done
                        else -> R.string.player_like_cancelled
                    }
                )
            )
        }
    }
}

/** 查「当前账号是否已点赞」。`getVideoStats` 要求 VideoInfo 带 stats 对象，这里现造一个壳。 */
private fun PlayerActivity.queryLiked(): Boolean {
    val probe = VideoInfo()
    probe.aid = aid
    probe.stats = Stats()
    val result = LikeCoinFavApi.getVideoStats(probe)
    if (result.code != 0) return false
    return probe.stats.liked
}

internal fun PlayerActivity.refreshLikeIcon() {
    if (!hasBound_btn_like) return
    btn_like.setImageResource(if (liked == true) R.drawable.icon_like_1 else R.drawable.icon_like_0)
}

private fun PlayerActivity.showCoinCard() {
    if (!canUseVideoActions() || !ensureLoggedIn()) return
    showActionCard(getString(R.string.player_action_card_coin))
    addActionRow(getString(R.string.player_coin_one)) {
        hideAllCards()
        sendCoin(1)
    }
    addActionRow(getString(R.string.player_coin_two)) {
        hideAllCards()
        sendCoin(2)
    }
}

private fun PlayerActivity.sendCoin(multiply: Int) {
    val targetAid = aid
    CenterThreadPool.run {
        val code: Int = try {
            LikeCoinFavApi.coin(targetAid, multiply)
        } catch (e: Exception) {
            MsgUtil.err(UiText.of("投币"), e)
            -1
        }
        runOnUiThread {
            if (destroyed) return@runOnUiThread
            MsgUtil.showMsg(
                getString(if (code == 0) R.string.player_coin_done else R.string.player_action_failed)
            )
        }
    }
}

/**
 * 收藏卡片：列出「我的收藏夹」并标出这个视频已经在哪些夹子里。
 *
 * 用的是 `x/v3/fav/folder/created/list-all?rid=` 一次拉全（[FavoriteApi.getFavoriteState]），
 * 不先取用户信息再拼地址——手表上一次请求就能出结果，少一轮等待。
 */
private fun PlayerActivity.showFavoriteCard() {
    if (!canUseVideoActions() || !ensureLoggedIn()) return
    showActionCard(getString(R.string.player_action_card_favorite))
    addActionRow(getString(R.string.player_favorite_loading), enabled = false) {}
    val targetAid = aid
    CenterThreadPool.run {
        val names = ArrayList<String>()
        val fids = ArrayList<Long>()
        val mediaIds = ArrayList<Long>()
        val states = ArrayList<Boolean>()
        val counts = ArrayList<Int>()
        val maxCounts = ArrayList<Int>()
        val ok: Boolean = try {
            FavoriteApi.getFavoriteState(targetAid, names, fids, mediaIds, states, counts, maxCounts)
            true
        } catch (e: Exception) {
            MsgUtil.err(UiText.of("收藏夹"), e)
            false
        }
        runOnUiThread {
            // 读列表期间用户可能已经把卡片关掉/换成别的卡片，别把迟到结果塞进去
            if (destroyed || !hasBound_action_card || action_card.visibility != View.VISIBLE) return@runOnUiThread
            action_card_options.removeAllViews()
            if (!ok || names.isEmpty()) {
                addActionRow(getString(R.string.player_favorite_empty), enabled = false) {}
                return@runOnUiThread
            }
            names.forEachIndexed { index, name ->
                val collected = states.getOrElse(index) { false }
                val mediaId = mediaIds.getOrElse(index) { 0L }
                addActionRow(
                    if (collected) getString(R.string.player_favorite_in_folder, name) else name
                ) {
                    hideAllCards()
                    toggleFavorite(targetAid, mediaId, collected)
                }
            }
        }
    }
}

private fun PlayerActivity.toggleFavorite(targetAid: Long, mediaId: Long, collected: Boolean) {
    CenterThreadPool.run {
        val code: Int = try {
            if (collected) FavoriteApi.deleteFavorite(targetAid, mediaId)
            else FavoriteApi.addFavorite(targetAid, mediaId)
        } catch (e: Exception) {
            MsgUtil.err(UiText.of("收藏"), e)
            -1
        }
        runOnUiThread {
            if (destroyed) return@runOnUiThread
            MsgUtil.showMsg(
                getString(
                    when {
                        code != 0 -> R.string.player_action_failed
                        collected -> R.string.player_favorite_cancelled
                        else -> R.string.player_favorite_done
                    }
                )
            )
        }
    }
}

/**
 * 下载当前这一集：走 [DownloadService] 的后台下载队列，和详情页「下载」按钮完全同一条链路。
 *
 * 为什么不用 [DownloadActivity] 那条老的前台链路：它要我们先把 `video_url` / `danmaku_url` 摘到手，
 * 而这两个地址是带时效签名的 —— 用户可能压根没等到起播就点了，或者地址已经过期；
 * 后台队列则是自己按 aid/cid 取流、失败能续传、还能在通知栏看到进度，手表上更合适。
 *
 * 封面是唯一拿不到的东西：`PlayerApi.jumpToPlayer` 不往播放页塞 `cover`，所以先看 Intent，
 * 没有就按 aid 补查一次（与 [resolveBvid] 同一口径，只查一次、不落缓存 —— 封面只有下载时用得上）。
 */
private fun PlayerActivity.startDownloadCurrentVideo() {
    if (!canUseVideoActions()) return
    val targetAid = aid
    val targetCid = cid
    val parentTitle = playerTitleRaw.ifBlank { "av$targetAid" }
    val multiPage = hasMultiplePages()
    val names = pagenames?.toList()
    val pageIds = cids.orEmpty().toList()
    val pageIndex = currentPageIndex
    val childTitle = if (multiPage && names != null && pageIndex in names.indices) names[pageIndex] else ""
    // 按当前清晰度入队；没定过清晰度就用设置里的起播默认值，别拿 0 去请求（0 等于「最低」）
    val qn = if (currentQuality > 0) currentQuality else startupDefaultQn()
    val cachedCover = intent?.getStringExtra("cover").orEmpty()
    CenterThreadPool.run {
        val cover = cachedCover.ifEmpty {
            try {
                VideoInfoApi.getVideoInfo(targetAid)?.cover.orEmpty()
            } catch (e: Exception) {
                Logu.w("Download", "查封面失败: " + e.message)
                ""
            }
        }
        if (cover.isEmpty()) {
            runOnUiThread {
                if (!destroyed) MsgUtil.showMsg(getString(R.string.player_download_need_cover))
            }
            return@run
        }
        if (childTitle.isNotEmpty()) {
            // 分P/合集：带上父标题，落盘结构与详情页下载的多P目录一致
            // 播放页逐集下载也要记页序（与 PlayerApi 的多P入口同口径），否则这条链路下的合集
            // 没有 .page_order.json，缓存页只能按文件系统顺序排 —— 用户看到的就是「合集不按分P排序」
            if (multiPage && names != null) PageOrderStore.remember(parentTitle, names, targetAid, pageIds)
            DownloadService.startDownload(parentTitle, childTitle, targetAid, targetCid, cover, qn, "video", "")
        } else {
            DownloadService.startDownload(parentTitle, targetAid, targetCid, cover, qn, "video", "")
        }
    }
}
