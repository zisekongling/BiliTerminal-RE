package com.RobinNotBad.BiliClient.activity.player

import android.content.Intent
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.InteractionDebugActivity
import com.RobinNotBad.BiliClient.api.InteractionVideoApi
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.InteractionVideoData
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.DashPreloadManager
import com.RobinNotBad.BiliClient.player.DashRequest
import com.RobinNotBad.BiliClient.ui.appearance.GlassStyle
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.NetworkPlaybackQuality
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText

/** 异步换边的提交只属于起点所在的账号、视频和播放器状态。 */
internal class StoryOrigin(p: PlayerActivity, private val bindMedia: Boolean = true) {
    companion object {
        private val requests = InteractionNavigationEpoch<PlayerActivity>()
    }
    private val request = requests.begin(p)
    private val media = java.lang.ref.WeakReference(p.ijkPlayer)
    val generation = NetWorkUtil.getAccountGeneration()
    val aid = p.aid
    val cid = p.cid
    val edge = p.currentEdgeId
    val version = p.interactionGraphVersion
    private val bvid = p.bvid
    private val data = p.interactionData
    fun accepts(p: PlayerActivity, preparingVersion: Long = version) = requests.accepts(p, request) &&
        (!bindMedia || media.get() === p.ijkPlayer) && !p.destroyed && !p.isFinishing && p.aid == aid &&
        p.bvid == bvid && p.cid == cid && p.currentEdgeId == edge && p.interactionData === data &&
        (p.interactionGraphVersion == version || p.interactionGraphVersion == preparingVersion) && NetWorkUtil.getAccountGeneration() == generation
}

internal fun PlayerActivity.loadInteractionVideo(knownGraphVersion: Long = 0L) {
    // 离线包由私有侧从 Intent 里恢复互动状态，不访问互动接口。
    if (OptionalFeatures.loadOfflineInteraction(this)) return
    if (!isOnlineVideo) return
    val origin = StoryOrigin(this, bindMedia = false)
    val requestedEdge = initialEdgeId.takeIf { it > 0 } ?: if (interactionData != null) origin.edge else 0L
    CenterThreadPool.run {
        var version = origin.version
        try {
            version = knownGraphVersion.takeIf { it > 0L } ?: PlayerApi.getInteractionGraphVersion(origin.aid, origin.cid)
            if (!origin.accepts(this)) return@run
            // 拿到图版本就能打开回溯。首边的网络请求尚未返回时也不阻塞已有记录。
            if (version > 0) runOnUiThread {
                if (origin.accepts(this)) interactionGraphVersion = version
            }
            val data = if (version > 0) InteractionVideoApi.getEdgeInfo(origin.aid, null, version, requestedEdge) else null
            runOnUiThread {
                if (!origin.accepts(this, version)) return@runOnUiThread
                if (initialEdgeId == requestedEdge) initialEdgeId = 0
                interactionGraphVersion = version.coerceAtLeast(0L)
                interactionData = data
                currentEdgeId = data?.edgeId ?: 0L
                questionShown = false
                currentQuestion = null
                interactionChoiceLayout?.visibility = View.GONE
                interactionChoiceLayout?.removeAllViews()
                updateDebugButtonVisibility()
                if (data != null) OptionalFeatures.interactionNodeArrived(this, 0, origin.generation)
            }
        } catch (e: Exception) {
            Logu.e("互动视频", "加载失败: " + e.message)
            runOnUiThread {
                if (!origin.accepts(this, version)) return@runOnUiThread
                interactionData = null
                currentEdgeId = 0
                questionShown = false
                currentQuestion = null
                updateDebugButtonVisibility()
            }
        }
    }
}

/** 回溯发生在首边尚未返回时，会以新代次淘汰首边请求；若该回溯失败，恢复原分镜元数据。
 * 不换流、不触碰进度；任何后续操作已取得新代次时，旧失败连提示也不能落地。 */
internal fun PlayerActivity.reportInteractionNavigationFailure(origin: StoryOrigin, message: String) {
    runOnUiThread {
        if (!origin.accepts(this)) return@runOnUiThread
        MsgUtil.showMsg(message)
        if (shouldRestoreInteractionMetadata(
                currentRequest = true,
                onlineVideo = isOnlineVideo,
                graphVersion = interactionGraphVersion,
                currentEdge = currentEdgeId,
                metadataPresent = interactionData != null
            )) {
            loadInteractionVideo(knownGraphVersion = interactionGraphVersion)
        }
    }
}

internal fun PlayerActivity.updateDebugButtonVisibility() {
    val debugEnabled = SharedPreferencesUtil.getBoolean("player_interaction_debug", false)
    if (debugEnabled && interactionData != null && interactionData!!.hiddenVars != null && !interactionData!!.hiddenVars!!.isEmpty() && !isLiveMode && !isAudioOnlyMode) {
        btn_debug.visibility = layout_top.visibility
        // 刚由 GONE 变 VISIBLE 时还没量过高度，等这一帧布完再贴到左列上方
        if (btn_debug.visibility == View.VISIBLE) {
            btn_debug.post { alignDebugButtonAboveLeftControl() }
        }
    } else {
        btn_debug.visibility = View.GONE
    }
}

internal fun PlayerActivity.checkEndInteractionQuestions() {
    if (interactionData == null || interactionData!!.edges == null ||
        interactionData!!.edges!!.questions == null || questionShown) return

    for (question in interactionData!!.edges!!.questions!!) {
        if (question.type == 0) {
            if (question.choices != null && question.choices!!.isNotEmpty()) {
                for (choice in question.choices!!) {
                    if (choice.isHidden == 1) continue

                    if (choice.condition != null && choice.condition!!.isNotEmpty()) {
                        if (!interactionExpressions.evaluateCondition(choice.condition!!)) continue
                    }

                    handleChoiceSelection(choice)
                    break
                }
            }
            continue
        }
        showInteractionQuestion(question)
    }
}

private fun PlayerActivity.showInteractionQuestion(question: InteractionVideoData.InteractionQuestion) {
    if (questionShown || question.choices == null || question.choices!!.isEmpty()) return

    runOnUiThread {
        questionShown = true
        currentQuestion = question

        if (question.pauseVideo == 1 && isPlaying) {
            ijkPlayer!!.pause()
            isPlaying = false
            btn_control.setImageResource(R.drawable.btn_player_play)
        }

        if (interactionChoiceLayout == null) createInteractionChoiceLayout()

        interactionChoiceLayout!!.removeAllViews()

        for (choice in question.choices!!) {
            if (choice.isHidden == 1) continue

            if (choice.condition != null && choice.condition!!.isNotEmpty()) {
                if (!interactionExpressions.evaluateCondition(choice.condition!!)) continue
            }

            val choiceView = createChoiceView(choice)
            interactionChoiceLayout!!.addView(choiceView)
        }

        if (interactionChoiceLayout!!.childCount > 0) {
            // 私有构建里给手表换成紧凑选项板；公开构建/私有注入不在场时保持原样式。
            OptionalFeatures.styleInteractionChoices(this, interactionChoiceLayout!!)
            interactionChoiceLayout!!.visibility = View.VISIBLE
        }
    }
}

private fun PlayerActivity.createChoiceView(choice: InteractionVideoData.InteractionChoice): TextView {
    val choiceView = LayoutInflater.from(this).inflate(R.layout.cell_interaction_choice, null) as TextView
    choiceView.text = choice.option
    // 玻璃质感：互动选项原是写死粉色按下态的 background_interaction_choice，换成玻璃选项（圆角沿用原件 12dp）
    if (GlassStyle.isEnabled()) {
        choiceView.background = GlassStyle.choiceBackground(this, false, 12f * resources.displayMetrics.density)
    }
    val fontSize = SharedPreferencesUtil.getFloat(
        SettingsKeys.PLAYER_INTERACTION_CHOICE_SIZE,
        SettingsKeys.PLAYER_INTERACTION_CHOICE_SIZE_DEFAULT
    )
    choiceView.textSize = fontSize
    choiceView.setOnClickListener { handleChoiceSelection(choice) }
    return choiceView
}

private fun PlayerActivity.createInteractionChoiceLayout() {
    val rootLayout = findViewById<RelativeLayout>(R.id.root_layout)
    interactionChoiceLayout = LinearLayout(this)
    interactionChoiceLayout!!.orientation = LinearLayout.VERTICAL
    interactionChoiceLayout!!.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL

    val params = RelativeLayout.LayoutParams(
        RelativeLayout.LayoutParams.MATCH_PARENT,
        RelativeLayout.LayoutParams.WRAP_CONTENT
    )
    params.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
    params.setMargins(0, 0, 0, 100)

    interactionChoiceLayout!!.layoutParams = params
    interactionChoiceLayout!!.visibility = View.GONE
    rootLayout.addView(interactionChoiceLayout)
}

private fun PlayerActivity.handleChoiceSelection(choice: InteractionVideoData.InteractionChoice) {
    hideInteractionChoices()

    // 离线包内跳转只读本地文件；私有侧返回 false 时继续原来的在线流程。
    if (OptionalFeatures.handleOfflineInteractionChoice(this, choice)) return

    if (choice.nativeAction != null && choice.nativeAction!!.isNotEmpty()) {
        interactionExpressions.executeNativeAction(choice.nativeAction!!)
    }

    val origin = StoryOrigin(this)
    val token = ++vodRouting.navigationToken
    CenterThreadPool.run {
        try {
            val targetEdgeId = choice.id
            val newData = InteractionVideoApi.getEdgeInfo(origin.aid, null, origin.version, targetEdgeId)
            if (!origin.accepts(this) || token != vodRouting.navigationToken) return@run

            if (newData == null) {
                runOnUiThread { MsgUtil.showMsg(UiText.of("获取互动视频数据失败")) }
                return@run
            }

            val targetCid = choice.cid
            if (targetCid > 0 && targetCid != origin.cid) {
                // 解析边成功不等于换片成功；新流装入之前不能把新边配到旧片段上。
                installStoryPage(targetCid, newData, origin, origin.edge, token)
            } else runOnUiThread {
                if (!origin.accepts(this) || token != vodRouting.navigationToken) return@runOnUiThread
                interactionData = newData
                currentEdgeId = newData.edgeId
                OptionalFeatures.interactionNodeArrived(this, origin.edge, origin.generation)
                resumePlaybackIfPaused()
            }
        } catch (e: Exception) {
            Logu.e("互动视频", "处理选择失败: " + e.message)
            runOnUiThread { MsgUtil.showMsg("处理选择失败: " + e.message) }
        }
    }
}

private fun PlayerActivity.hideInteractionChoices() {
    runOnUiThread {
        interactionChoiceLayout?.visibility = View.GONE
        questionShown = false
        currentQuestion = null
    }
}

internal fun PlayerActivity.jumpToInteractionPage(targetCid: Long, newData: InteractionVideoData, origin: StoryOrigin) =
    installStoryPage(targetCid, newData, origin, 0L, ++vodRouting.navigationToken)

private fun PlayerActivity.installStoryPage(
    targetCid: Long, newData: InteractionVideoData, origin: StoryOrigin, fromEdge: Long, token: Int
) {
    val source = vodRequest(getTargetQuality()).copy(cid = targetCid)
    DashPreloadManager.prepare(DashRequest.current(source))
    CenterThreadPool.run {
        try {
            val playerData = PlayerData()
            if (!origin.accepts(this) || token != vodRouting.navigationToken) return@run
            playerData.aid = origin.aid
            playerData.cid = targetCid
            playerData.title = newData.title
            playerData.mid = mid
            playerData.uploaderMid = uploaderMid
            playerData.qn = getTargetQuality()

            if (pagenames != null && cids != null) {
                playerData.pagenames = pagenames
                playerData.cids = cids
                val newPageIndex = cids!!.indexOf(targetCid)
                if (newPageIndex >= 0) {
                    playerData.currentPageIndex = newPageIndex
                }
            }

            PlayerApi.getNativeVodForPlayback(playerData, false)
            if (playerData.videoUrl.isNullOrBlank()) {
                reportInteractionNavigationFailure(origin, "未取得互动视频播放地址")
                return@run
            }

            runOnUiThread {
                if (!origin.accepts(this) || token != vodRouting.navigationToken) return@runOnUiThread
                cids?.indexOf(targetCid)?.takeIf { it >= 0 }?.let { currentPageIndex = it }
                isPrepared = false
                isPlaying = false
                pendingExplicitSeekMs = 0L
                pendingInternalResumeMs = -1L
                restoredFromSaveState = false
                video_now = 0
                video_all = 0

                releaseAudioTrack()
                audioTrackUrl = null
                val oldPlayer = ijkPlayer
                ijkPlayer = null
                runCatching { oldPlayer?.stop() }
                releaseIjkPlayerAsync(oldPlayer)
                releaseDanmaku()

                resetDashState()
                cid = targetCid
                video_url = playerData.videoUrl
                // 互动视频跳转换了 cid：候选表整批换新，"已试"记录作废
                videoUrlCandidates = if (playerData.videoUrlCandidates != null) ArrayList(playerData.videoUrlCandidates) else ArrayList()
                videoLineTried.clear()
                playerData.videoUrl?.let { videoLineTried.add(it) }
                danmaku_url = playerData.danmakuUrl
                setPlayerTitle(newData.title)
                videoTitle = newData.title
                currentEdgeId = newData.edgeId

                // 互动视频跳转换了 cid：不重取的话缩略图会一直用上一个分支的时间表
                // （loadSeekThumbIfNeeded 内部按 cid 去重，同一集重复调用不会多发请求）
                loadSeekThumbIfNeeded()

                qnStrList = playerData.qnStrList
                qnValueList = playerData.qnValueList
                vodRouting.quality = VodRouteQuality(playerData.qn, playerData.servedMuxedQn)
                currentQuality = vodRouting.quality.muxedDisplay

                loading_info.visibility = View.VISIBLE
                anim_loading!!.start()
                loading_text0.text = UiText.of("加载互动分P")
                isBuffering = false
                danmakuPausedForBackground = false
                finishWatching = false
                syncKeepScreenOn()
                pauseOnlineTimer()
                progress_history = 0
                subtitleController.resetForInteractionBranch()
                // 同上（#352）：换互动分P 时也把还开着的字幕选择框收起来
                hideAllCards()
                viewPoints = null
                viewPointAdapter = null
                btn_viewpoint.visibility = View.GONE

                interactionData = newData
                currentQuestion = null
                questionShown = false
                interactionChoiceLayout?.visibility = View.GONE
                interactionChoiceLayout?.removeAllViews()

                ijkPlayer = createIjkPlayerOrBail() ?: return@runOnUiThread
                bindDanmakuView()

                // 元数据已入装；等待同一原生实例成功准备才标记路径。
                OptionalFeatures.interactionNodeArrived(this, fromEdge, origin.generation)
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
                        }
                    }
                }, 60)
            }
        } catch (e: Exception) {
            Logu.e("互动视频", "跳转失败: " + e.message)
            reportInteractionNavigationFailure(origin, "跳转失败: " + e.message)
        }
    }
}

private fun PlayerActivity.resumePlaybackIfPaused() {
    runOnUiThread {
        if (currentQuestion != null && currentQuestion!!.pauseVideo == 1 && !isPlaying && !awaitingSpeakerConfirm) {
            ijkPlayer!!.start()
            isPlaying = true
            btn_control.setImageResource(R.drawable.btn_player_pause)
        }
    }
}

private fun PlayerActivity.getTargetQuality(): Int =
    vodRouting.quality.requested.takeIf { it > 0 } ?: startupDefaultQn()

internal fun PlayerActivity.showInteractionDebugDialog() {
    if (interactionData == null || interactionData!!.hiddenVars == null || interactionData!!.hiddenVars!!.isEmpty()) {
        MsgUtil.showMsg(UiText.of("当前没有互动视频变量"))
        return
    }

    InteractionDebugActivity.setInteractionData(interactionData!!)
    val intent = Intent(this, InteractionDebugActivity::class.java)
    startActivity(intent)
}
