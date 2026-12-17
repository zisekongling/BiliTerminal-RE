package com.RobinNotBad.BiliClient.activity.player

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.COVER_TINT_SAMPLE_PX
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.DENSITY_FALLBACK_DELAY_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.VIEWPOINT_TYPE_EXT
import com.RobinNotBad.BiliClient.adapter.ViewPointAdapter
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.ViewPoint
import com.RobinNotBad.BiliClient.player.CoverTintPolicy
import com.RobinNotBad.BiliClient.player.DanmakuDensityHighEnergy
import com.RobinNotBad.BiliClient.player.SkipCancelPolicy
import com.RobinNotBad.BiliClient.player.SkipOpEdPolicy
import com.RobinNotBad.BiliClient.player.SkipOpEdPrefs
import com.RobinNotBad.BiliClient.player.ViewPointSkip
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import com.RobinNotBad.BiliClient.ui.widget.HighEnergyProgressBar
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CacheSegmentStore
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.google.android.material.snackbar.Snackbar

/**
 * 本次播放是否为**番剧/影视（PGC）**——自动跳过片头片尾只对 PGC 生效（反馈 #99 的首道闸）。
 *
 * 为什么必须有这道闸：`x/player/wbi/v2` 的 `view_points` 在 **UGC 稿件上是分段章节**，
 * 不是片头片尾——普通投稿（反馈 #99 里的 `BV1U74w6XEbB`）每个章节的 `type` 都恒为 2，
 * 而 2 恰好是番剧的「片尾」类型，于是每个分段都被当片尾跳，「一直跳过片尾」。
 * 只能靠「这条稿件本来就不该有片头片尾」来挡，不能指望 `type` 字段自己会区分。
 *
 * 判据以 Intent 里的 PGC 标记（[pgcPlaybackFlag]）为准，** epid 兜底**：
 * 标记由 `PlayerApi.buildTerminalPlayerIntent` 从 `PlayerData.isBangumi` 写入（所有入口自动带上），
 * 缺标记时退回看 epid——它只有番剧才非 0。两个都不看 seasonId（缺季信息时番剧也可能只有 epid）。
 * 「两个都没有按 UGC」是 fail-closed——判错方向宁可不跳，也不能把普通投稿跳飞。
 *
 * 直播与本地文件同样恒为非 PGC（它们的 [PlayerData.type] 是 TYPE_LIVE / TYPE_LOCAL）。
 */
internal fun PlayerActivity.isPgcPlayback(): Boolean = pgcPlaybackFlag

/**
 * 是否需要 `view_points` 数据：「显示视频分段」与「自动跳过片头片尾」都用得到。
 *
 * 26.10.10 撤回期间这里只有分段显示一项（撤回后没人消费片段表，白拉接口）；
 * 26.10.22 恢复后把 `PLAYER_SKIP_OP_ED` 加回来——**按存档原文判断，不要包一层
 * [SkipOpEdPrefs.isEnabled]**：那会把总开关状态也算进来，将来一旦再撤回，
 * 老用户存档里的 `true` 仍会让接口白拉一次。
 */
internal fun PlayerActivity.needViewPoints(): Boolean = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SHOW_VIEWPOINTS, true) ||
            SkipOpEdPrefs.storedMode() != SkipOpEdPolicy.MODE_OFF

/**
 * 当前五档档位（0=关 / 1=仅头 / 2=仅尾 / 3=都跳 / 4=询问）。
 *
 * 每次判定都重读：设置页改完档位回到播放器就该生效，不缓存。
 * 总开关（[SkipOpEdPrefs.FEATURE_ENABLED]）为假时 [SkipOpEdPrefs.currentMode] 直接返回「关」。
 */
private fun PlayerActivity.skipOpEdMode(): Int = SkipOpEdPrefs.currentMode()

/**
 * 自动跳过片头片尾当前是否生效。
 *
 * 是否生效 = [SkipOpEdPrefs.FEATURE_ENABLED]（与存档无关的总否决位）**且** 用户档位不是「关」。
 * 档位与迁移判据统一走 [SkipOpEdPrefs]/[SkipOpEdPolicy]，别在调用点写死字面量。
 */
private fun PlayerActivity.skipOpEdEnabled(): Boolean = SkipOpEdPolicy.isEnabled(skipOpEdMode())

/**
 * 自动跳过片头/片尾（五档）。
 *
 * 触发条件：当前位置落在一段**还没处理过**的片头/片尾里，且当前档位允许该类型。
 * 「该不该跳、跳完记哪个片段」全部由 [SkipDecider] 决定（每个片段只跳一次、
 * 换P 后旧片段不参与判定），这里只负责档位分支、时间兜底的静默期与真正的跳转。
 *
 * 「询问」档**绝不自动 seek**：只弹一次 Snack，由用户点「跳过」才动。
 */
internal fun PlayerActivity.maybeAutoSkipOpEd(positionSec: Double) {
    if (skipDecider.segments.isEmpty()) return
    val mode = skipOpEdMode()
    if (!SkipOpEdPolicy.isEnabled(mode)) return
    // 刚跳过一次：等 IJK 的异步 seek 落地再判，否则 video_now 回弹到旧位置会再判一次
    if (android.os.SystemClock.elapsedRealtime() < skipQuietUntilMs) return
    val segment = ViewPointSkip.segmentAt(positionSec, skipDecider.segments) ?: return
    // 两道护栏（与参考实现同口径，自动跳与询问两档都受约束）：
    // ① 离片段结束不足 15 秒：跳了几乎没收益，却会打断缓冲让画面抖一下——续播落在片头中段时
    //    最常触发（例如从 84s 继续播 0–89s 的片头，只剩 5 秒）。
    // ② 片段终点超出视频总时长（上游脏数据）：照它跳会直接落到播放器末尾，等于「一开播就播完」。
    //    总时长取 video_all（毫秒）优先，它没就绪时退回播放器自己的 duration。
    val totalDurationSec = if (video_all > 0) video_all / 1000.0 else (ijkPlayer?.duration ?: 0L) / 1000.0
    if (!ViewPointSkip.hasEnoughRemaining(positionSec, segment)) return
    if (ViewPointSkip.isBeyondDuration(segment, totalDurationSec)) {
        Logu.w("跳过片头片尾", "片段终点超出总时长，忽略：" + segment.fromSec + "s -> " + segment.toSec + "s / 总时长 " + totalDurationSec + "s")
        return
    }
    if (SkipOpEdPolicy.shouldAutoSkip(mode, segment.type)) {
        val decided = skipDecider.decide(positionSec) ?: return
        Logu.d("跳过片头片尾", "跳过 type=" + decided.type + " " + decided.fromSec + "s -> " + decided.toSec + "s")
        // 落点是区间的右端点（右开区间之外），所以不会被自己再次判定
        seekToPosition((decided.toSec * 1000.0).toLong(), userInitiated = false)
        showSkipUndoSnack(decided)
        return
    }
    if (SkipOpEdPolicy.shouldAsk(mode, segment.type)) {
        // 每集（每次 reset）同一片段只问一次：不点就继续播，别 250ms 弹一条
        if (askedSkipKeys.add(ViewPointSkip.keyOf(segment))) showSkipAskSnack(segment)
    }
}

/**
 * 「询问」档的提示：检测到片头/片尾，问用户跳不跳。
 *
 * 这里刻意不调 [SkipDecider.decide]（那会把片段记成已处理），只在用户点「跳过」时才决定并跳转；
 * 不操作则本轮不再问（[askedSkipKeys] 已记）。
 */
private fun PlayerActivity.showSkipAskSnack(segment: ViewPointSkip.Segment) {
    val isOpening = segment.type == ViewPointSkip.TYPE_OP
    val action = MsgUtil.Action(UiText.of(getString(R.string.player_s_skip_action)), View.OnClickListener {
        val decided = skipDecider.decide(segment.fromSec) ?: return@OnClickListener
        seekToPosition((decided.toSec * 1000.0).toLong(), userInitiated = false)
        showSkipUndoSnack(decided)
    })
    val anchor = findViewById<View>(android.R.id.content) ?: return
    MsgUtil.createSnack(
        anchor,
        UiText.of(
            getString(if (isOpening) R.string.player_s_skip_ask_op else R.string.player_s_skip_ask_ed)
        ),
        Snackbar.LENGTH_LONG,
        action
    ).show()
}

/** 跳过后给一次反悔机会：屏幕下方留一个「撤回」按钮，点一下回到被跳过的地方。 */
private fun PlayerActivity.showSkipUndoSnack(segment: ViewPointSkip.Segment) {
    val isOpening = segment.type == ViewPointSkip.TYPE_OP
    val action = MsgUtil.Action(UiText.of("撤回"), View.OnClickListener {
        // 期间又跳过别的片段、或用户自己拖过进度，这条「撤回」就过期了，别把人拽回去
        if (!skipDecider.isUndoValid(segment)) return@OnClickListener
        skipDecider.clearUndo()
        // 跳回片段起点；此时该片段已在已处理集合里，不会再被自动跳过
        seekToPosition((segment.fromSec * 1000.0).toLong())
        MsgUtil.showMsg(if (isOpening) UiText.of("已回到片头") else UiText.of("已回到片尾"))
    })
    val anchor = findViewById<View>(android.R.id.content) ?: return
    MsgUtil.createSnack(anchor, if (isOpening) UiText.of("已跳过片头") else UiText.of("已跳过片尾"), Snackbar.LENGTH_LONG, action).show()
}

/**
 * 每次进度回调时把当前进度交给附加标注覆盖层（片头片尾之外的另一路数据源）。
 *
 * 与 [maybeAutoSkipOpEd] 完全平行、互不干扰；覆盖层不在场时什么都不做，
 * 等价于「没有这一路标注」。
 */
internal fun PlayerActivity.maybeAutoSkipSegment(positionSec: Double) {
    ensureSegmentOverlay()?.onTick(positionSec)
}

/**
 * 从设置页返回播放页时（包括暂停态）立即把最新的标注设置同步到界面上。
 */
internal fun PlayerActivity.syncSegmentSettingsOnResume() {
    if (isLiveMode || !hasBound_seekbar_progress) return
    segmentOverlay?.refresh()
    refreshViewPointButton()
}

/**
 * 读取本地缓存目录中的 `segments.json`（附加标注载荷 + B站官方分段 `view_points`）。
 *
 * 严格只读本地文件、不主动联网；加载完成后直接套用用户当前的跳过 / 询问 / 标记渲染设置。
 * 必须在后台线程或由调用方切后台执行（内部已包 [CenterThreadPool.run]）。
 */
internal fun PlayerActivity.loadLocalSegments() {
    val targetDir = localMediaDir ?: return
    CenterThreadPool.run {
        val cached = CacheSegmentStore.read(targetDir) ?: return@run
        val meta = VideoMetaManager.readMeta(targetDir)
        val effectiveCid = if (cached.cid > 0L) cached.cid else meta.cid
        val effectiveIsPgc = cached.isPgc ||
            meta.downloadType == DownloadPathSpec.TYPE_VIDEO_PGC ||
            meta.mediaId > 0L ||
            meta.epid > 0L

        val loadedViewPoints = ArrayList(cached.viewPoints)
        val opEdSegments = if (SkipOpEdPrefs.FEATURE_ENABLED && loadedViewPoints.isNotEmpty()) {
            ViewPointSkip.buildSegments(
                loadedViewPoints.map {
                    ViewPointSkip.Segment(it.type, it.from.toDouble(), it.to.toDouble(), it.content)
                },
                allowAutoSkip = effectiveIsPgc
            )
        } else {
            emptyList()
        }

        runOnUiThread {
            if (destroyed || isOnlineVideo || isLiveMode || localMediaDir != targetDir) {
                return@runOnUiThread
            }
            localSegmentCid = effectiveCid
            localSegmentIsPgc = effectiveIsPgc
            localSegmentsLoadedDir = targetDir

            if (loadedViewPoints.isNotEmpty()) {
                viewPoints = loadedViewPoints
                skipDecider.applyLoaded(opEdSegments)
                if (effectiveIsPgc) maybeShowSkipGuide()
            }

            if (!effectiveIsPgc) {
                // 载荷本身可空（这一路从没拉到过 / 拉过但为空），空就不必交给覆盖层
                val payload = cached.extPayload
                if (payload != null) {
                    segmentOverlay?.onOfflinePayload(payload, effectiveCid, false)
                }
            }

            refreshViewPointButton()
            Logu.d(
                "本地片段标记",
                "加载完成 dir=${targetDir.name} cid=$effectiveCid pgc=$effectiveIsPgc " +
                    "ext=${cached.extPayload?.length ?: 0} viewPoints=${loadedViewPoints.size}"
            )
        }
    }
}

/**
 * 把覆盖层给出的区间 / 点画到进度条上（含圆屏的弧形进度条）。
 */
internal fun PlayerActivity.refreshSegmentMarks() {
    if (!hasBound_seekbar_progress) return
    val marks = segmentOverlay?.marks().orEmpty()
    val points = segmentOverlay?.points().orEmpty()
    if (marks.isEmpty()) {
        seekbar_progress.clearMarks()
    } else {
        seekbar_progress.setMarks(marks.map { HighEnergyProgressBar.Mark(it.fromMs, it.toMs, it.color) })
    }
    if (points.isEmpty()) {
        seekbar_progress.clearPointMarks()
    } else {
        seekbar_progress.setPointMarks(points.map { HighEnergyProgressBar.PointMark(it.posMs, it.color) })
    }
    newPlayerUi?.arcProgress()?.let { arcView ->
        arcView.setMarks(seekbar_progress.segmentMarks)
        arcView.setPointMarks(seekbar_progress.jumpPointMarks)
    }
}

/** 看点卡片里点过某条附加标注后交给覆盖层记住（本次播放不再出现）。 */
private fun PlayerActivity.markSegmentHighlightSeen(key: String) {
    segmentOverlay?.markHighlightSeen(key)
    refreshSegmentOverlayUi()
}

/**
 * 用户主动拖动/按键跳转时，把落点所在的片头/片尾标记成「已处理」。
 *
 * 用户主动拖进片头，说明他就是想看看片头，不能被下一轮定时器又弹走。
 * 自动跳过自己跳到区间右端点（区间之外），所以不会误伤这里。
 *
 * @param userInitiated 只有用户发起时才标记。自动跳过自己、以及自动流程调用 seekToVideo 时
 *   必须传 false——传错了会让片段被误标，真正该跳的片段反而被吃掉
 *   （26.10.22「乱跳」的成因之一，判据收敛在 [SkipCancelPolicy.cancelKeyFor]）。
 */
internal fun PlayerActivity.onUserSeekTo(positionMs: Long, userInitiated: Boolean) {
    // 判据在 SkipDecider.onUserSeek（内部保留 SkipCancelPolicy.cancelKeyFor 的语义）：
    // 自动跳过自己传 false 进来时一律不算「用户反悔」。
    if (!userInitiated) return
    skipDecider.onUserSeek(positionMs)
    // 广告片段同理：用户主动拖进某段广告里，就当他想看这一段
    segmentOverlay?.onUserSeek(positionMs)
}

/**
 * 第一次在「有片头片尾」的视频里播放时提示一次。
 *
 * **判据是「引导过没有」，不是「开关开着没有」**（见 [SkipOpEdPrefs.shouldShowGuide]）：
 * 26.10.22 恢复后默认关闭，所以「首次遇到有片头片尾的视频」正是告诉用户「这功能存在」的时机，
 * 界面上带一个「开启」按钮；若还按「开关开着就不引导」，没主动开过的用户永远不会知道有它。
 * 开关已开时文案改为「已自动跳过、可撤回」，不再劝用户「开启」。
 */
private fun PlayerActivity.maybeShowSkipGuide() {
    // 总开关为假（再次紧急撤回）时连引导都不能出现：引导上带「开启」按钮，点了会往存档里写 true，
    // 等于给了用户一条绕过闸门的路（虽然闸门仍然拦得住，但弹一条已经下线的功能提示本身就是骚扰）。
    if (!SkipOpEdPrefs.FEATURE_ENABLED) return
    // Debug 包不弹首次引导（见 BiliTerminal.isAutoPopupSuppressed）。早退放在写
    // PLAYER_SKIP_OP_ED_GUIDED 之前，debug 里不会把「已引导」记账位吃掉。
    if (BiliTerminal.isAutoPopupSuppressed()) return
    val enabled = skipOpEdEnabled()
    if (!SkipOpEdPrefs.shouldShowGuide(
            skipDecider.segments.isNotEmpty(),
            SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SKIP_OP_ED_GUIDED, false)
        )
    ) return
    SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_SKIP_OP_ED_GUIDED, true)
    val action = MsgUtil.Action(SkipOpEdPrefs.guideActionText(enabled), View.OnClickListener {
        if (!enabled) {
            // 引导只负责「一键开启」：写都跳（与升级前布尔开关打开的行为一致）
            SkipOpEdPrefs.storeMode(SkipOpEdPrefs.GUIDE_ENABLE_MODE)
            MsgUtil.showMsg(UiText.of("已开启自动跳过片头片尾"))
        }
    })
    val anchor = findViewById<View>(android.R.id.content) ?: return
    MsgUtil.createSnack(
        anchor, SkipOpEdPrefs.guideText(enabled), Snackbar.LENGTH_LONG, action
    ).show()
}

/**
 * G06：封面取色，把视频封面里最有代表性的颜色染到高能曲线 / 进度条上。
 *
 * 封面地址来自 `intent` 的 `cover`（由 `PlayerApi.jumpToPlayer` 塞入），取不到就什么都不做——
 * 直播、本地视频、第三方源都没有这个 extra，此时保持主题主色，行为与以前完全一致。
 *
 * 为什么用 Glide 解一张 48×48 的小图：取色算法对分辨率不敏感，而封面原图常常是 1080p，
 * 为了一个颜色去解全尺寸纯属浪费手表的内存。解析失败（无网 / 图挂了）也只是静默保持原色。
 */
internal fun PlayerActivity.applyCoverTint() {
    val cover = intent?.getStringExtra("cover")
    if (cover.isNullOrEmpty()) return

    // 先清上一次的：同一页面可能因为换分P/换清晰度重建两次，旧 target 留着同样会积累未回收资源。
    coverTintTarget?.let { runCatching { Glide.with(applicationContext).clear(it) } }

    val target = object : CustomTarget<Bitmap>() {
        override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
            if (destroyed) return
            val width = resource.width
            val height = resource.height
            if (width <= 0 || height <= 0) return
            val pixels = IntArray(width * height)
            resource.getPixels(pixels, 0, width, 0, 0, width, height)
            val color = CoverTintPolicy.fromPixels(pixels) ?: return
            seekbar_progress.setAccentColor(color)
            // 新版：方屏进度行被自绘渲染器接管、圆屏走弧形进度，旧 setAccentColor 都画不到，
            // 封面色必须转交给新版控制器（覆盖主题进度色，语义仍是「封面取色优先」）。
            newPlayerUi?.setCoverAccent(color)
        }

        override fun onLoadCleared(placeholder: Drawable?) {
            // onDestroy 主动 clear 时回调到这里。
        }
    }
    coverTintTarget = target

    Glide.with(applicationContext)
        .asBitmap()
        .load(cover)
        .override(COVER_TINT_SAMPLE_PX, COVER_TINT_SAMPLE_PX)
        .centerCrop()
        .into(target)
}

internal fun PlayerActivity.loadHighEnergyData() {
    if (!SharedPreferencesUtil.getBoolean("player_high_energy", false)) {
        Logu.d("高能进度条", "功能已禁用")
        return
    }

    CenterThreadPool.run {
        try {
            // bvid 不是每个入口都会传（PlayerData 里就没有这个字段），
            // 拿不到就交给 getHighEnergyData 用 av 号拼 Referer
            val bvid = intent?.getStringExtra("bvid") ?: ""
            Logu.d("高能进度条", "开始加载数据 aid=" + aid + " cid=" + cid + " bvid=" + bvid)
            val data = PlayerApi.getHighEnergyData(cid, aid, bvid)

            if (data != null && data.hasValidData()) {
                runOnUiThread {
                    if (!destroyed) {
                        applyHighEnergyCurve(data.events, data.stepSec)
                        Logu.d("高能进度条", "数据加载成功并设置到进度条")
                    }
                }
            } else {
                Logu.w("高能进度条", "未获取到有效数据")
                // G07（26.11.13）：官方接口拿不到数据时不再让曲线整片空白，
                // 改用本地已加载弹幕的密度兜底（见 applyDensityHighEnergyFallback）。
                applyDensityHighEnergyFallback()
            }
        } catch (e: Exception) {
            Logu.e("高能进度条", "加载失败: " + e.message)
            e.printStackTrace()
            applyDensityHighEnergyFallback()
        }
    }
}

/**
 * G07：高能曲线的**本地兜底**（弹幕密度）。
 *
 * 官方 `pbp/data` 对不少视频返回空/失败，旧实现只是打日志，进度条上那条曲线就没了。
 * 这里用已经加载进内存的弹幕时间点自己算一条密度曲线——弹幕密集的段落基本就是高能片段。
 *
 * **时序**：高能数据在 `:1249` 就请求了，而弹幕要等 prepare 之后才陆续装载，
 * 所以这里延迟 [DENSITY_FALLBACK_DELAY_MS] 再取快照（一次性，不轮询、不重试）。
 * 样本不够（弹幕太少 / 时长未知）就直接放弃：画一条噪声曲线比空白更误导。
 */
private fun PlayerActivity.applyDensityHighEnergyFallback() {
    mainHandler?.postDelayed({
        if (destroyed) return@postDelayed
        try {
            val times = danmakuManager?.loadedDanmakuTimes() ?: LongArray(0)
            val durationSec = video_all / 1000
            val curve = DanmakuDensityHighEnergy.build(
                times.toList(), durationSec, DanmakuDensityHighEnergy.STEP_SEC
            )
            if (curve == null) {
                Logu.d(
                    "高能进度条",
                    "本地兜底跳过：弹幕 " + times.size + " 条 / 时长 " + durationSec + "s 不满足条件"
                )
                return@postDelayed
            }
            applyHighEnergyCurve(curve, DanmakuDensityHighEnergy.STEP_SEC)
            Logu.d(
                "高能进度条",
                "本地兜底生效：弹幕 " + times.size + " 条，曲线 " + curve.size + " 个桶"
            )
        } catch (e: Exception) {
            Logu.e("高能进度条", "本地兜底失败: " + e.message)
        }
    }, DENSITY_FALLBACK_DELAY_MS)
}

/**
 * 高能曲线的统一入口：方屏进度条与圆屏弧共用同一份数据。
 *
 * 圆屏下 [seekbar_progress] 被藏起来、只靠弧形进度显示，不把曲线同步过去的话
 * 弧内侧的热度刻度会一直停在设计稿的示意波形上。
 */
private fun PlayerActivity.applyHighEnergyCurve(events: FloatArray, stepSec: Int) {
    seekbar_progress.setHighEnergyData(events, stepSec)
    newPlayerUi?.arcProgress()?.setHeat(events)
}

internal fun PlayerActivity.loadViewPoints() {
    // #34：发起前先领一个代次令牌，并把发起时的 aid/cid 固定下来。
    // 换 P 之后（`doSwitchPage` → `skipDecider.reset()`）旧代次的响应会被整条丢弃，
    // 不会把上一P 的片头片尾套到新的一P 上——那是"因为视频分段也跳过"的另一条来源。
    val requestAid = aid
    val requestCid = cid
    val token = skipDecider.beginLoad(requestAid, requestCid)
    CenterThreadPool.run {
        try {
            Logu.d("视频分段", "开始加载分段数据 aid=" + requestAid + " cid=" + requestCid)
            viewPoints = PlayerApi.getViewPoints(requestAid, requestCid)
            // 片头/片尾只是 view_points 的子集（type=1/2），这里单独提炼一份给自动跳过用。
            // **第一道闸（反馈 #99）**：`view_points` 在 UGC 上是**分段章节**不是片头片尾——
            // 普通投稿（如 BV1U74w6XEbB）的每一个章节 type 都恒为 2，把它当片尾就会一路
            // 「一直跳过片尾」。所以非 PGC 一律喂空表：自动跳过彻底不参与，分段按钮照旧可用
            // （viewPoints 本身不动，见下方 showViewPointSelectorCard）。
            // 这里**只**有这一道闸：ViewPointSkip 不再拿 content 做白名单（番剧片段的 content
            // 常是空串或「1-1」「正片」，按标题过滤会把真片头也挡掉，反而让功能失效）。
            // 功能总开关 [SkipOpEdPrefs.FEATURE_ENABLED] 为假（即再次紧急撤回）时同样留空，
            // 不白跑 buildSegments：唯一的消费点 maybeAutoSkipOpEd 已被 SkipOpEdPrefs.isEnabled
            // 拦死，算了也没人看。所以「撤一次/恢复一次」都只需改那个常量，这里不用动。
            val segments = if (SkipOpEdPrefs.FEATURE_ENABLED) {
                ViewPointSkip.buildSegments(
                    (viewPoints ?: emptyList()).map {
                        ViewPointSkip.Segment(it.type, it.from.toDouble(), it.to.toDouble(), it.content)
                    },
                    allowAutoSkip = isPgcPlayback()
                )
            } else {
                emptyList()
            }

            runOnUiThread {
                if (destroyed) return@runOnUiThread
                // #34：迟到的响应直接丢掉 —— 既不能写片段表，也不能清空已处理集合。
                // 旧实现无条件写入，换P 期间上一P 的响应一到，当前这一P 就会按上一P 的
                // 片头片尾去跳；代次/ aid / cid 任一不符即过期（判据在 SkipDecider.isStale）。
                if (skipDecider.isStale(token, aid, cid)) {
                    Logu.d("视频分段", "丢弃过期的分段响应 aid=$requestAid cid=$requestCid")
                    return@runOnUiThread
                }
                // 只有**片段内容真的变了**（换集/换P）才清空已处理集合与撤回位。
                // 原先无条件 clear()：loadViewPoints() 在一次播放里会被调用多次
                // （启动、投屏恢复等），响应晚到时会把「片头已处理」抹掉 → 下一轮定时器
                // 重新命中 → 开播十几秒后自己又往前跳一次，每多拉一次多跳一次。
                // 判据收敛在 SkipCancelPolicy.segmentsChanged（SkipDecider 内部复用它）。
                skipDecider.applyLoaded(segments)

                if (viewPoints != null && viewPoints!!.isNotEmpty()) {
                    // 按钮显隐统一由 refreshViewPointButton 决定（内容来源不止 B站分段）
                    refreshViewPointButton()
                    Logu.d("视频分段", "成功加载 " + viewPoints!!.size + " 个分段")
                    // 引导只在 PGC 上弹：UGC 的分段不是片头片尾，在这里引导「自动跳过」
                    // 等于邀请用户去踩反馈 #99 那个坑
                    if (isPgcPlayback()) maybeShowSkipGuide()
                } else {
                    Logu.d("视频分段", "未获取到分段数据")
                }
            }
        } catch (e: Exception) {
            Logu.e("视频分段", "加载失败: " + e.message)
            e.printStackTrace()
        }
    }
}

private fun PlayerActivity.showViewPointSelectorCard() {
    val list = buildViewPointDisplayList()
    if (list.isEmpty()) return

    runOnUiThread {
        val viewPointRecycler = findViewById<RecyclerView>(R.id.viewpoint_selector_list)
        if (viewPointAdapter == null) {
            viewPointAdapter = ViewPointAdapter()
            viewPointAdapter!!.setOnItemClickListener { index ->
                layout_card_bg.visibility = View.GONE
                card_viewpoint_selector.visibility = View.GONE
                // 点击回调给的是"当时那一行"，而精彩时刻会在点过之后从列表里消失、
                // 让后面的行整体前移，所以在回调里重新取一次当前列表再按下标访问
                val current = buildViewPointDisplayList()
                if (index >= 0 && index < current.size) {
                    val vp = current[index]
                    seekToPosition(vp.from * 1000L)
                    MsgUtil.showMsg(UiText.of("跳转到: ") + vp.content)
                    if (vp.type == VIEWPOINT_TYPE_EXT) {
                        // 点过的附加标注本次播放不再出现，进度条上那个小三角一起消失
                        segmentHighlightKeys.getOrNull(index - (viewPoints?.size ?: 0))
                            ?.let { markSegmentHighlightSeen(it) }
                    }
                }
            }
            viewPointRecycler.layoutManager = CustomLinearManager(this, LinearLayoutManager.HORIZONTAL, false)
            viewPointRecycler.adapter = viewPointAdapter
        }
        // 每次打开都重灌一次数据：B站的分段是异步到的、精彩时刻还会随点击减少，
        // 只在首次 setData 会让卡片停在旧列表上（改了 B站分段也看不到）
        viewPointAdapter!!.setData(list)
        if (isPrepared) {
            // 看点列表只需要"当前第几秒"这种整秒粒度，直接用 video_now，不必摸 native 锁
            val currentPos = video_now / 1000
            viewPointAdapter!!.updateCurrentPosition(currentPos)
        }
        layout_card_bg.visibility = View.VISIBLE
        card_viewpoint_selector.visibility = View.VISIBLE
    }
}

/**
 * 看点卡片要显示的合并列表 = B站分段（`view_points`）+ 还没点过的附加标注点。
 *
 * 为什么不把附加点直接塞进 [viewPoints]：那批数据同时喂给 [ViewPointSkip.buildSegments]
 * 判断片头片尾，混进"区间为空"的点会让片头片尾判定多出一堆无用片段。
 * 这里只在**展示**时合并，数据源各归各；附加点排在最后，不打乱用户看惯的章节顺序。
 */
private fun PlayerActivity.buildViewPointDisplayList(): List<ViewPoint> {
    val base = viewPoints.orEmpty()
    val highlights = segmentOverlay?.highlights().orEmpty()
    segmentHighlightKeys = highlights.map { it.key }
    if (highlights.isEmpty()) return base
    val pois = highlights.map {
        ViewPoint(
            it.text,
            it.posSec.toInt(),
            it.posSec.toInt(),
            VIEWPOINT_TYPE_EXT,
            "",
            "",
        )
    }
    return base + pois
}

/**
 * 按「有没有可列的内容」决定看点按钮显隐：B站分段 **或** 附加标注点都算内容。
 */
internal fun PlayerActivity.refreshViewPointButton() {
    if (!hasBound_btn_viewpoint) return
    if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SHOW_VIEWPOINTS, true)) {
        // 只开了自动跳过的用户不需要这个按钮
        btn_viewpoint.visibility = View.GONE
        return
    }
    val hasContent = !viewPoints.isNullOrEmpty() || !segmentOverlay?.highlights().isNullOrEmpty()
    btn_viewpoint.visibility = if (hasContent) View.VISIBLE else View.GONE
    if (hasContent) btn_viewpoint.setOnClickListener { showViewPointSelectorCard() }
}
