package com.RobinNotBad.BiliClient.activity.player

import android.graphics.Color
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.DANMAKU_RETRY_DELAY_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.DANMAKU_RETRY_LIMIT
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.DANMAKU_TAP_MAX_MS
import com.RobinNotBad.BiliClient.api.ConfInfoApi
import com.RobinNotBad.BiliClient.api.DanmakuApi
import com.RobinNotBad.BiliClient.api.LiveDanmakuApi
import com.RobinNotBad.BiliClient.player.FirstWindowResult
import com.RobinNotBad.BiliClient.player.DanmakuLoadPolicy
import com.RobinNotBad.BiliClient.player.DanmakuManager
import com.RobinNotBad.BiliClient.player.DanmakuStreamLoader
import com.RobinNotBad.BiliClient.player.DanmakuTimestampPolicy
import com.RobinNotBad.BiliClient.player.DanmakuXmlCounter
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.CookieDomainPolicy
import com.RobinNotBad.BiliClient.util.DanmakuFileFetcher
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.QuickPhrasePolicy
import com.RobinNotBad.BiliClient.util.QuickPhraseStore
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.view.TextInsertion
import java.io.File
import java.io.IOException
import kotlin.math.abs
import master.flame.danmaku.controller.IDanmakuView
import master.flame.danmaku.danmaku.model.BaseDanmaku
import master.flame.danmaku.danmaku.model.IDanmakuIterator
import master.flame.danmaku.danmaku.model.IDanmakus
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import org.json.JSONObject

/** 直播弹幕连接共用一个客户端；每次重连都 new 会留下各自的调度线程与连接池。 */
private val liveDanmuHttpClient = OkHttpClient()

private fun PlayerActivity.downdanmu(
    manager: DanmakuManager, request: ListenVideoDanmakuWork.Ticket, current: () -> Boolean
) {
    if (danmaku_url.isEmpty() || !current()) return

    val useNewApi = SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.NEW_DANMAKU_API, true)
    if (useNewApi) downdanmuNew(manager, request, current)
    else downdanmuOld(manager, current)
}

/**
 * 弹幕整条链路都失败后按固定间隔再试几次。
 *
 * 26.11.21 反馈：弱网时弹幕会一直失败并反复弹「网络错误」，但网络一恢复其实就没问题了。
 * 这里把「失败」从弹窗改成静默重试；重试上限见 [DANMAKU_RETRY_LIMIT]。
 */
private fun PlayerActivity.scheduleDanmakuRetry() {
    if (isAudioOnlyMode) return
    if (danmakuRetryCid != cid) {
        danmakuRetryCid = cid
        danmakuRetryCount = 0
    }
    if (!hasDanmaku) return
    if (danmakuRetryCount >= DANMAKU_RETRY_LIMIT) {
        Logu.w("弹幕", "重试 " + DANMAKU_RETRY_LIMIT + " 次仍失败，不再自动重试")
        return
    }
    danmakuRetryCount++
    mainHandler?.let {
        it.removeCallbacks(danmakuRetryRunnable)
        it.postDelayed(danmakuRetryRunnable, DANMAKU_RETRY_DELAY_MS)
    }
}

private fun PlayerActivity.downdanmuOld(manager: DanmakuManager, current: () -> Boolean) {
    // 每次使用独立的临时文件，避免旧请求结束时覆盖切回普通模式后新请求的数据。
    val sourceUrl = danmaku_url
    var temp: File? = null
    try {
        if (!current()) return
        val xml = File.createTempFile("danmaku-${cid}-", ".xml", cacheDir).also { temp = it }
        DanmakuFileFetcher.fetchToFile(sourceUrl, xml, NetWorkUtil.webHeaders)
        if (!current() || applyXmlDanmakuGuard(xml, current) || !current()) return
        manager.init()
        manager.loadFromXmlFile(xml.path)
    } catch (e: Exception) {
        if (current()) {
            Logu.w("弹幕", "旧版弹幕获取失败：" + e.message)
            scheduleDanmakuRetry()
        }
    } finally {
        temp?.delete()
    }
}

private fun PlayerActivity.downdanmuNew(
    manager: DanmakuManager, request: ListenVideoDanmakuWork.Ticket, ownsLoad: () -> Boolean
) {
    if (!ownsLoad()) return
    val loader = danmakuStreamLoader ?: return
    val sourceCid = cid
    val sourceUrl = danmaku_url
    val durationMs = runCatching { ijkPlayer?.duration?.plus(dashStartMs) ?: 0L }.getOrDefault(0L)
    val durationSec = if (durationMs > 0) (durationMs / 1000).toInt() else 3600
    val gen = listenVideoDanmakuWork.whileOwned(request) {
        if (ownsLoad()) loader.attach(this, aid, sourceCid, durationSec) else null
    } ?: return
    fun current() = ownsLoad() && cid == sourceCid && danmakuStreamLoader === loader &&
        danmakuManager === manager && loader.stopped(gen) == null

    if (!current()) return
    try {
        manager.init()
        when (loader.prepare(manager, gen)) {
            FirstWindowResult.STALE, FirstWindowResult.SUPPRESSED,
            FirstWindowResult.READY, FirstWindowResult.EMPTY -> return
            FirstWindowResult.FAILED -> {
                // 窗口内每段已各自有限重试。只有全失败，且仍是本次播放，才试一次旧 XML；
                // 不再把同一组失败放大成整片所有分段的并行请求。
                if (!current()) return
                val xml = File.createTempFile("danmaku-${sourceCid}-", ".xml", cacheDir)
                try {
                    if (!current()) return
                    DanmakuFileFetcher.fetchToFile(sourceUrl, xml, NetWorkUtil.webHeaders)
                    if (!current() || applyXmlDanmakuGuard(xml, ::current) || !current()) return
                    manager.loadFromXmlFile(xml.path)
                } finally {
                    // loadFromXmlFile 已把文件读入自己的流；迟到的 XML 也绝不覆盖新片源。
                    xml.delete()
                }
            }
        }
    } catch (e: Exception) {
        if (current()) {
            Logu.w("新版弹幕", "当前弹幕加载失败：" + e.message)
            scheduleDanmakuRetry()
        }
    }
}

/**
 * 按当前片源装载弹幕：首播、切分P（[doSwitchPage]）、换源/换清晰度重建三条路径共用一个入口。
 *
 * 26.11.28（反馈 #314）：切分P 那条路径原本只写了「在线视频」一支，本地缓存的番剧切完 P 之后
 * 弹幕永远是空的——`releaseDanmaku()` 已经把旧弹幕释放了，却没人重新装填；等用户再点弹幕按钮，
 * onClick 只做 show/hide（见 onPrepared 里那段），于是一直没有弹幕。三处各写一份正是漏改的来源，
 * 这里收成一份，后续再改动也不会只改到其中一处。
 *
 * **必须在后台线程调用**（三个调用点都在 CenterThreadPool.run 里）。
 */
internal fun PlayerActivity.loadDanmakuForCurrentSource() {
    if (destroyed) return
    if (thirdPartyDanmaku) {
        // 弹弹play 弹幕：没有「发送弹幕」入口，也不碰 B 站弹幕接口；
        // 真正的装填由私有侧异步回灌（见 attachThirdPartyDanmaku）
        Logu.d("弹幕", "按当前片源装填：第三方弹幕，等私有侧回灌")
        runOnUiThread { btn_danmaku_send.visibility = View.GONE }
        return
    }
    if (isOnlineVideo) {
        // hasDanmaku 跟着「这一支」的弹幕地址走：首播在 onCreate 里算过一次（见 hasDanmaku = danmaku_url.isNotEmpty()），
        // 切分P / 换源之后地址变了就得重算，否则从「没有弹幕的上一P」切过来会被 loadDanmakuWithGuard 的入口判定直接挡掉。
        hasDanmaku = danmaku_url.isNotEmpty()
        danmakuFile = File(cacheDir, "danmaku.xml")
        if (isAudioOnlyMode) return
        // 上一支视频留下的缓存弹幕直接清掉：旧接口每次都是整份覆盖下载（DanmakuFileFetcher.fetchToFile），
        // 留着的旧文件既不会被复用，还会被数量保护的流式计数读到。
        if (danmakuFile!!.exists()) danmakuFile!!.delete()
        Logu.d("弹幕", "按当前片源装填：在线，弹幕地址=" + danmaku_url)
        loadDanmakuWithGuard()
        return
    }
    // 本地/缓存视频：弹幕是视频目录里现成的 xml（多P 时每 P 一份），有就直接读，没有就当没有弹幕。
    // hasDanmaku 必须跟着这一 P 的实际情况走：它决定 onPrepared 里要不要 start、暂停/seek 要不要跟。
    runOnUiThread { btn_danmaku_send.visibility = View.GONE }
    danmakuFile = File(danmaku_url)
    val exists = danmakuFile!!.exists()
    hasDanmaku = exists
    // 成功装填 DFM 不留日志（DanmakuManager.loadFromXmlFile 只在抑制与异常时说话），
    // 切P 之后到底有没有装填只能靠这一行读出来，别删。
    Logu.d("弹幕", "按当前片源装填：本地，文件=" + danmaku_url + " 存在=" + exists)
    if (exists && !isAudioOnlyMode) {
        prepareDanmaku { it.loadFromXmlFile(danmakuFile!!.toString()) }
    }
}

/**
 * 带「弹幕数量保护」的弹幕加载入口（任务 3）。
 *
 * 流程：先查总数 → 超过阈值就不加载并提示（可手动强制）→ 否则走原有 [downdanmu]。
 * **必须在后台线程调用**（三个调用点都在 CenterThreadPool.run 里）。
 */
internal fun PlayerActivity.loadDanmakuWithGuard() {
    if (destroyed || isAudioOnlyMode) return
    val manager = danmakuManager ?: return
    val request = listenVideoDanmakuWork.claim(manager) ?: return
    val sourceCid = cid
    val sourceUrl = danmaku_url
    fun current() = !destroyed && !isAudioOnlyMode &&
        danmakuManager === manager && cid == sourceCid && danmaku_url == sourceUrl &&
        listenVideoDanmakuWork.owns(request)

    try {
        if (!current()) return
        val policy = danmakuLoadPolicy
        if (hasDanmaku && !isLiveMode && policy != null) {
            if (danmakuPolicyCid != sourceCid) {
                policy.resetCount()
                danmakuPolicyCid = sourceCid
            }
            if (policy.needsCount()) {
                val count = if (aid > 0) DanmakuApi.getVideoDanmakuCount(aid)
                else DanmakuLoadPolicy.COUNT_UNKNOWN
                if (!current()) return
                knownDanmakuCount = count
                if (count >= 0) policy.setCount(count) else policy.setCountUnavailable()
            }
            if (!policy.shouldLoad()) {
                if (current() && policy.isSuppressed()) showDanmakuGuardHintOnce()
                return
            }
        }
        downdanmu(manager, request, ::current)
    } finally {
        listenVideoDanmakuWork.finish(request)
    }
}

/** 聆听期间不加载或绘制弹幕。切回时恢复现有窗口，首次未完成才重新加载。 */
internal fun PlayerActivity.updateDanmakuForListenVideo() {
    listenVideoDanmakuWork.setSuspended(isAudioOnlyMode)
    val loader = danmakuStreamLoader
    loader?.suspendForAudioOnly(isAudioOnlyMode)
    if (isAudioOnlyMode) {
        mainHandler?.removeCallbacks(danmakuRetryRunnable)
        mDanmakuView?.pause()
        return
    }
    refreshDanmakuDrawing()
    if (loader?.canRebuildWindow() == true) {
        // 听视频期间进度可能已经跨过多个弹幕分段，按当前位置重建而非直接继续原窗口。
        seekDanmakuTo(video_now.toLong())
        if (!rebuildDanmakuTimeline(video_now.toLong())) loader.ensureWindow(video_now.toLong())
    } else if (thirdPartyDanmaku) {
        val file = danmakuFile
        if (file != null && file.exists()) applyThirdPartyDanmakuImpl(file)
        else attachThirdPartyDanmaku()
    } else {
        val manager = danmakuManager
        val sourceCid = cid
        CenterThreadPool.run {
            if (!destroyed && !isAudioOnlyMode && danmakuManager === manager && cid == sourceCid) {
                loadDanmakuForCurrentSource()
            }
        }
    }
}

/**
 * 老接口/本地 XML 的兜底计数：下载完 XML 后流式数一遍（超阈值立即停）。
 *
 * @return true = 已因数量保护跳过加载（调用方直接 return）
 */
private fun PlayerActivity.applyXmlDanmakuGuard(
    file: File? = danmakuFile,
    current: () -> Boolean = { true }
): Boolean {
    val policy = danmakuLoadPolicy ?: return false
    if (!policy.shouldLoad()) return true
    if (file == null) return false
    val count = DanmakuXmlCounter.count(file, DanmakuLoadPolicy.AUTO_LOAD_LIMIT + 1)
    if (!current()) return true
    if (count < 0) {
        // 读不出数量就放行（失败开放）：宁可多花内存，也别让用户以为视频没弹幕
        policy.setCountUnavailable()
        return false
    }
    knownDanmakuCount = count
    policy.setCount(count)
    if (policy.isSuppressed()) {
        showDanmakuGuardHintOnce()
        return true
    }
    return false
}

/** 只在用户实际按了弹幕按钮（含手动强制加载）时记录；自动保护和面板遮挡不是用户选择。 */
internal fun PlayerActivity.chooseDanmakuVisibility(visible: Boolean) {
    danmakuChoice.choose(visible)
    setDanmakuVisibility(visible)
    SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_LAST_DANMAKU, visible)
}

internal fun PlayerActivity.setDanmakuVisibility(visible: Boolean) {
    isDanmakuVisible = visible
    refreshDanmakuDrawing()
    if (hasBound_btn_danmaku) {
        btn_danmaku.setImageResource(if (visible) R.mipmap.danmakuon else R.mipmap.danmakuoff)
    }
}

internal fun PlayerActivity.refreshDanmakuDrawing() {
    if (!isAudioOnlyMode && danmakuChoice.shouldDraw(isDanmakuVisible)) mDanmakuView?.show()
    else mDanmakuView?.hide()
}

/**
 * 「弹幕过多已跳过」的一次性提示，同时把弹幕视图与按钮同步成「关」。
 *
 * 任意线程可调（内部回主线程）。
 */
private fun PlayerActivity.showDanmakuGuardHintOnce() {
    runOnUiThread {
        if (destroyed || isFinishing || isAudioOnlyMode) return@runOnUiThread
        setDanmakuVisibility(false)
        if (danmakuGuardHintShown) return@runOnUiThread
        danmakuGuardHintShown = true
        // 用实际查到的条数提示（查不到时（理论上不会走到这里）退回阈值文案）
        val shownCount = if (knownDanmakuCount > 0) knownDanmakuCount else DanmakuLoadPolicy.AUTO_LOAD_LIMIT
        MsgUtil.showMsg(getString(R.string.player_port_danmaku_guard_hint, shownCount))
    }
}

/**
 * 用户手动强制加载被数量保护跳过的弹幕（播放器弹幕按钮进入）。
 *
 * 手动选择优先：同一视频后续不再抑制；[DanmakuLoadPolicy.resetCount] 也不清这个选择。
 */
internal fun PlayerActivity.forceLoadDanmaku() {
    val policy = danmakuLoadPolicy ?: return
    policy.forceLoad()
    danmakuGuardHintShown = true
    chooseDanmakuVisibility(true)
    MsgUtil.showMsg(getString(R.string.player_port_danmaku_force_loading))
    CenterThreadPool.run {
        if (!destroyed) loadDanmakuWithGuard()
    }
}

/**
 * 让私有侧准备第三方弹幕：私有侧按 bgm 条目 / 标题去弹弹play 拉取、转换、写 B 站格式 XML，
 * 就绪后回调 [applyThirdPartyDanmaku]。
 *
 * 凭据缺失、功能关闭或私有功能不存在时门户返回 false：静默无弹幕，不影响播放。
 */
internal fun PlayerActivity.attachThirdPartyDanmaku() {
    if (destroyed || isAudioOnlyMode) return
    val ok = OptionalFeatures.attachThirdPartyDanmaku(
        this,
        thirdPartyDanmakuTitle,
        thirdPartyDanmakuAltTitle,
        thirdPartyDanmakuBgmId,
        thirdPartyDanmakuEpisode
    )
    if (!ok) {
        hasDanmaku = false
        Logu.d("弹幕", "第三方弹幕不可用（私有侧未提供）")
    }
}

/** 私有侧写好弹幕 XML 后的回灌入口：在本页自己的弹幕管理器上加载。 */
internal fun PlayerActivity.applyThirdPartyDanmakuImpl(file: File) {
    if (destroyed) return
    runOnUiThread {
        if (!file.exists() || file.length() <= 0L) {
            hasDanmaku = false
            Logu.w("弹幕", "第三方弹幕文件无效：" + file.absolutePath)
            return@runOnUiThread
        }
        danmakuFile = file
        hasDanmaku = true
        if (isAudioOnlyMode) return@runOnUiThread
        prepareDanmaku { it.loadFromXmlFile(file.absolutePath) }
        Logu.d("弹幕", "第三方弹幕已载入：" + file.absolutePath)
    }
}

/**
 * 弹幕链路已统一到 [DanmakuManager]（方案 B：两个播放器共用一套弹幕栈）。
 * 保留同名公开方法只是为了不改动 `PlayerDanmuClientListener` 等既有调用方。
 */
internal fun PlayerActivity.addDanmakuImpl(text: String?, color: Int) = addDanmaku(text, color, 25, 1, 0)

internal fun PlayerActivity.addDanmakuImpl(text: String?, color: Int, textSize: Int, type: Int, backgroundColor: Int) {
    if (text == null || destroyed) return
    if (Looper.myLooper() != Looper.getMainLooper()) {
        // 第三方调用方可能从后台线程直接调；切到主线程后还要再查一次页面是否已销毁。
        runOnUiThread { addDanmakuImpl(text, color, textSize, type, backgroundColor) }
        return
    }
    if (destroyed) return
    danmakuManager?.addDanmaku(text, color, textSize, type, backgroundColor)
}

/**
 * 把弹幕视口收进视频画面（仅新版播放器）。弹幕按容器尺寸分配轨道，
 * 缩到画面大小后它就不会滚过顶栏与底栏了。
 *
 * 收的是 [R.id.danmaku_container] 而不是 DanmakuView 本身：DanmakuView 是普通 View，
 * 根布局又是 clipChildren=false，滚出画布的弹幕会被画到自身 bounds 之外（画面左右黑边上
 * 能看到半条弹幕）。给容器设画面尺寸 + clipChildren=true，裁剪就落在容器上。
 */
internal fun PlayerActivity.applyNewUiDanmakuViewport() {
    if (newPlayerUi == null) return
    if (!hasBound_layout_video) return
    val container = findViewById<View>(R.id.danmaku_container) ?: return
    val width = layout_video.width
    val height = layout_video.height
    if (width <= 0 || height <= 0) return
    val params = container.layoutParams
    if (params != null && params.width == width && params.height == height) return
    container.layoutParams = RelativeLayout.LayoutParams(width, height).apply {
        addRule(RelativeLayout.CENTER_IN_PARENT, RelativeLayout.TRUE)
    }
}

internal fun PlayerActivity.bindDanmakuView() {
    listenVideoDanmakuWork.setSuspended(isAudioOnlyMode)
    mDanmakuView = findViewById(R.id.sv_danmaku)
    danmakuManager = DanmakuManager(mDanmakuView!!, isLiveMode).also { manager ->
        // 数量保护：同一个状态机注入管理器，作为「到底要不要真加载」的最后一道守卫。
        // 第三方弹幕（私有侧回灌的 XML）不归数量保护管，避免换源播放时被误抑制。
        manager.setLoadPolicy(if (thirdPartyDanmaku) null else danmakuLoadPolicy)
        // 弹幕时间轴跟随播放器位置（而不是墙钟）。**直播没有有意义的播放位置**，不绑。
        //
        // 两个 provider 都在 DFM 渲染线程上被每帧调用，只能读主线程采样好的内存值：
        // video_now 就是 progressChange 每 250ms 从 ijkPlayer 读一次的那个 @Volatile 字段。
        if (!isLiveMode) {
            manager.bindMediaClock(
                { if (isPrepared && !destroyed) video_now.toLong() else -1L },
                { isPrepared && isPlaying && !destroyed && !isAudioOnlyMode }
            )
        }
    }
    // 弹幕窗口加载器：与 manager 同生命周期。切 P 会重建 manager，所以这里一并重建；
    // 数量保护注入给它，保证「大视频不自动加载」在拉段这一层就生效（不是在拿到数据后才拦）。
    danmakuStreamLoader = DanmakuStreamLoader().also {
        it.setLoadPolicy(if (thirdPartyDanmaku) null else danmakuLoadPolicy)
        it.suspendForAudioOnly(isAudioOnlyMode)
    }
    // 弹幕关闭再打开会重建视图，视口要重新收进画面（onCreate 时布局还没算完）
    if (hasBound_layout_video) layout_video.post { applyNewUiDanmakuViewport() }
}

/** 释放弹幕视图与管理器。 */
internal fun PlayerActivity.releaseDanmaku() {
    // 先停窗口加载，避免 release 后还有 worker 把分段追加到已释放的 manager 上
    danmakuStreamLoader?.release()
    danmakuStreamLoader = null
    danmakuManager?.release()
    danmakuManager = null
    mDanmakuView = null
}

/**
 * 先停掉直播弹幕监听（含心跳），再立即拆掉本地 WebSocket。
 *
 * `close()` 只是发起关闭握手，OkHttp 仍可能继续在回调线程上派发事件；销毁页面的路径不能用它。
 * 必须在 [releaseDanmaku] 与播放器释放之前调用，避免回调碰到已经拆掉的弹幕栈。
 */
internal fun PlayerActivity.releaseLiveDanmuConnection() {
    liveDanmuSession.stop()
    liveDanmuRetry?.let { mainHandler?.removeCallbacks(it) }
    liveDanmuRetry = null
    detachLiveDanmuSocket()
}

private fun PlayerActivity.detachLiveDanmuSocket() {
    val listener = liveDanmuClientListener
    liveDanmuClientListener = null
    listener?.release()
    val socket = liveWebSocket
    liveWebSocket = null
    socket?.cancel()
}

/**
 * 加载弹幕前的统一入口：先重新读一遍弹幕设置，再执行具体的加载。
 * 与原实现"每次 streamDanmaku 都重建 DanmakuContext"的语义一致（设置改动即时生效）。
 */
internal fun PlayerActivity.prepareDanmaku(block: (DanmakuManager) -> Unit) {
    val manager = danmakuManager
    if (manager == null) {
        // 静默失败会让"弹幕不显示"完全无从排查，这里必须留下痕迹
        Logu.e("弹幕", "danmakuManager 为空，弹幕未加载")
        return
    }
    manager.init()
    block(manager)
}

internal fun PlayerActivity.danmuSocketConnect() {
    runOnUiThread {
        if (!isLiveMode || !liveDanmuResumed || !isPlaying || destroyed || isFinishing) {
            releaseLiveDanmuConnection()
            return@runOnUiThread
        }
        val token = liveDanmuSession.start(aid) ?: return@runOnUiThread
        detachLiveDanmuSocket()
        openLiveDanmuSocket(token, aid)
    }
}

/** 只重建弹幕链路，绝不触发 IJK 重载。迟到的失败/取凭据任务不可替换新房间。 */
internal fun PlayerActivity.liveDanmuFailed(token: Long) {
    runOnUiThread {
        if (!liveDanmuSession.current(token)) return@runOnUiThread
        detachLiveDanmuSocket()
        val retry = liveDanmuSession.failed(token)
        if (retry == null) {
            MsgUtil.showMsg(UiText.of("直播弹幕连接失败"))
            return@runOnUiThread
        }
        val next = Runnable {
            if (liveDanmuSession.current(retry.token) && !destroyed && !isFinishing && liveDanmuResumed && isPlaying)
                openLiveDanmuSocket(retry.token, aid)
        }
        liveDanmuRetry = next
        mainHandler?.postDelayed(next, retry.delayMs)
    }
}

private fun PlayerActivity.openLiveDanmuSocket(token: Long, room: Long) {
    CenterThreadPool.run {
        try {
            var url = "https://api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo?type=0&id=" + room
            val mHeaders = ArrayList<String>().apply {
                add("Cookie")
                add(SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, ""))
                add("Referer")
                add("https://live.bilibili.com/" + room)
                add("Origin")
                add("https://live.bilibili.com")
                add("User-Agent")
                add(NetWorkUtil.USER_AGENT_WEB)
            }
            val response = NetWorkUtil.get(ConfInfoApi.signWBI(url), mHeaders)
            val data = response.use { JSONObject(it.body()!!.string()).getJSONObject("data") }
            val hostInfo = data.getJSONArray("host_list").getJSONObject(0)

            // 审计 P2-6：host_list 由服务端下发，不校验就等于把「携带 Cookie 的握手」送去
            // 任意域名（接口响应被劫持/中间人改包即可实现）。只接受 bilibili.com 及其子域，
            // 端口也做一次范围检查；不通过就提示失败并放弃，不建立连接。
            val wssHost = hostInfo.optString("host", "")
            val wssPort = hostInfo.optInt("wss_port", 0)
            if (!CookieDomainPolicy.isBilibiliDomain(wssHost) || wssPort !in 1..65535) {
                Logu.e("danmuSocket", "弹幕服务器地址非法，已放弃连接：$wssHost:$wssPort")
                liveDanmuFailed(token)
                return@run
            }

            url = "wss://" + wssHost + ":" + wssPort + "/sub"
            Logu.v("连接WebSocket", url)

            val requestBuilder = Request.Builder()
                .url(url)
                .header("Origin", "https://live.bilibili.com")
                .header("User-Agent", NetWorkUtil.USER_AGENT_WEB)
            // 审计 P2-6：握手只需要「我是谁」，不需要写权限。原来把整串 Cookie（含 bili_jct）
            // 发给弹幕服务器，对方若是伪造域就等于交出 csrf；这里只带弹幕必需的 SESSDATA，
            // 取不到就不带 Cookie 头（游客态也能收弹幕，发弹幕本来另有接口）。
            val sessdata = NetWorkUtil.getInfoFromCookie(
                "SESSDATA",
                SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, "")
            )
            if (sessdata.isNotEmpty()) requestBuilder.header("Cookie", "SESSDATA=$sessdata")
            val request = requestBuilder.build()

            val listener = PlayerDanmuClientListener(token)
            listener.mid = mid
            listener.roomid = room
            listener.key = data.getString("token")
            listener.playerActivity = this

            // 新连接必须在主线程与销毁流程串行交接：后台线程若在 destroyed 检查后、
            // 赋值前被销毁，就会漏掉一个已经建立的连接。
            runOnUiThread {
                if (!liveDanmuSession.current(token) || destroyed || isFinishing || !liveDanmuResumed || !isPlaying) {
                    listener.release()
                    return@runOnUiThread
                }
                detachLiveDanmuSocket()
                liveDanmuClientListener = listener
                try {
                    liveWebSocket = liveDanmuHttpClient.newWebSocket(request, listener)
                } catch (e: Exception) {
                    liveDanmuFailed(token)
                    Logu.e("danmuSocket", "建立直播弹幕连接失败：${e.message}")
                }
            }
        } catch (e: Exception) {
            liveDanmuFailed(token)
            e.printStackTrace()
        }
    }
}

/** 刷新发弹幕卡片里的常用短语横条：点击插入，长按直发，为空时隐藏整行。 */
internal fun PlayerActivity.refreshDanmakuPhraseBar() {
    val scroll = findViewById<HorizontalScrollView>(R.id.danmaku_phrase_scroll) ?: return
    val row = findViewById<LinearLayout>(R.id.danmaku_phrase_row) ?: return
    val editText = findViewById<EditText>(R.id.danmaku_send_edit) ?: return
    val phrases = QuickPhraseStore.load()
    row.removeAllViews()
    if (phrases.isEmpty()) {
        scroll.visibility = View.GONE
        return
    }
    val bgRes = ThemeAttrs.drawableRes(this, R.attr.playerActionBackground)
    val padH = ToolsUtil.dp2px(8f)
    val padV = ToolsUtil.dp2px(4f)
    val gap = ToolsUtil.dp2px(4f)
    for (phrase in phrases) {
        val displayPhrase = if (isLiveMode) {
            QuickPhrasePolicy.fitForLimit(phrase, LiveDanmakuApi.MAX_TEXT_LENGTH)
        } else {
            phrase
        }
        if (displayPhrase.isEmpty()) continue
        val chip = TextView(this).apply {
            text = displayPhrase
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(padH, padV, padH, padV)
            maxLines = 1
            if (bgRes != 0) setBackgroundResource(bgRes)
            setOnClickListener { TextInsertion.insertAtCursor(editText, displayPhrase) }
            setOnLongClickListener {
                submitDanmakuText(editText, displayPhrase)
                true
            }
        }
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            marginEnd = gap
        }
        row.addView(chip, lp)
    }
    scroll.visibility = if (row.childCount > 0) View.VISIBLE else View.GONE
}

/** 发送弹幕（点击「发送」与长按短语胶囊共用）。 */
internal fun PlayerActivity.submitDanmakuText(editText: EditText, rawText: String) {
    if (rawText.trim().isEmpty()) {
        MsgUtil.showMsg(getString(R.string.msg_player_danmaku_empty))
        return
    }
    layout_card_bg.visibility = View.GONE
    card_danmaku_send.visibility = View.GONE

    // 直播与录播是两个完全不同的接口：#156 之前直播页只有 WebSocket 收弹幕、
    // 没有任何发送路径，点这里会走去视频弹幕接口（拿 aid/cid 当直播房间号用，必失败）
    if (isLiveMode) {
        sendLiveDanmaku(editText, rawText)
        return
    }

    CenterThreadPool.run {
        try {
            MsgUtil.showMsg(UiText.of("正在发送~"))

            // 可选私有功能：带了配色设置时由它整条代发；不在场就走普通发送（白色）
            val result = OptionalFeatures.sendVideoDanmakuExt(
                cid, rawText, aid, video_now.toLong(), 1
            ) ?: DanmakuApi.sendVideoDanmakuByAid(
                cid, rawText, aid, video_now.toLong(),
                ToolsUtil.getRgb888(OptionalFeatures.danmakuSendColor()), 1
            )

            if (result == 0) {
                MsgUtil.showMsg(UiText.of("发送成功喵~"))
                runOnUiThread {
                    // 本地回显按选中的颜色画（渐变档回显白色，真实渐变要客户端渲染）
                    addDanmaku(
                        rawText,
                        OptionalFeatures.danmakuSendEchoColor()
                    )
                    if (editText.text.toString() == rawText) editText.setText("")
                }
            } else {
                MsgUtil.showMsg(UiText.fmt(UiText.of("发送失败：%1\$s"), result))
            }
        } catch (e: Exception) {
            e.printStackTrace()
            MsgUtil.err(e)
        }
    }
}

/**
 * 发送直播文本弹幕（反馈 #156）。
 *
 * 与录播弹幕的三点不同：
 * 1. 接口不同：走 [LiveDanmakuApi] 的 `api.live.bilibili.com/msg/send`，参数是 roomid / msg /
 *    csrf 那一套，没有 progress；录播是 `api.bilibili.com/x/v2/dm/post`。
 * 2. 字数上限不同：直播间是 20 字（录播是 100 字），本地先挡一道，服务端 1003212 再兜底。
 * 3. **不做本地回显**：直播间会用 WebSocket 把刚发的弹幕以 DANMU_MSG 推回来，这里再
 *    `addDanmaku` 一次屏幕上就会出现两条一模一样的。录播没有这个回推，所以才要手动补。
 *
 * 文案全部来自 strings.xml。**成功后清空输入框并给一句轻提示**（对齐 PiliPlus 的 toast 口径）：
 * 直播间虽然会用自己的 DANMU_MSG 把弹幕推回来，但网络差时那条可能延迟甚至丢，静默成功会让
 * 用户完全不知道到底发出去没有；这里是一行 toast，不弹窗、不挡画面。
 */
private fun PlayerActivity.sendLiveDanmaku(editText: EditText, text: String) {
    when (LiveDanmakuApi.checkText(text)) {
        LiveDanmakuApi.TextCheck.EMPTY -> {
            MsgUtil.showMsg(getString(R.string.msg_player_danmaku_empty))
            return
        }

        LiveDanmakuApi.TextCheck.TOO_LONG -> {
            MsgUtil.showMsg(getString(R.string.msg_live_danmaku_too_long, LiveDanmakuApi.MAX_TEXT_LENGTH))
            return
        }

        else -> {}
    }

    CenterThreadPool.run {
        // 可选私有功能：直播的颜色由私有侧保证落在该直播间允许的配色表里
        val result = LiveDanmakuApi.send(
            aid, text, ToolsUtil.getRgb888(OptionalFeatures.danmakuSendColor())
        )
        when (result.kind) {
            LiveDanmakuApi.Kind.SUCCESS -> runOnUiThread {
                if (!destroyed) editText.setText("")
                MsgUtil.showMsg(getString(R.string.msg_live_danmaku_sent))
            }

            LiveDanmakuApi.Kind.LOCAL_THROTTLED -> {
                val remainMs = LiveDanmakuApi.remainingThrottleMs(System.currentTimeMillis())
                val seconds = ((remainMs + 999) / 1000).coerceAtLeast(1L)
                MsgUtil.showMsg(getString(R.string.msg_live_danmaku_throttled, seconds))
            }

            LiveDanmakuApi.Kind.TOO_LONG -> MsgUtil.showMsg(
                getString(R.string.msg_live_danmaku_too_long, LiveDanmakuApi.MAX_TEXT_LENGTH)
            )

            LiveDanmakuApi.Kind.NOT_LOGGED_IN -> MsgUtil.showMsg(
                getString(R.string.msg_live_danmaku_not_logged_in)
            )

            LiveDanmakuApi.Kind.CSRF_INVALID -> MsgUtil.showMsg(
                getString(R.string.msg_live_danmaku_csrf_invalid)
            )

            LiveDanmakuApi.Kind.RATE_LIMITED -> MsgUtil.showMsg(
                getString(R.string.msg_live_danmaku_rate_limited)
            )

            LiveDanmakuApi.Kind.RISK_CONTROL -> MsgUtil.showMsg(
                getString(R.string.msg_live_danmaku_risk_control)
            )

            else -> {
                // 服务端原话优先（多数是中文），没有就退回错误码
                val detail = if (result.message.isEmpty()) result.code.toString() else result.message
                MsgUtil.showMsg(getString(R.string.msg_live_danmaku_failed, detail))
            }
        }
    }
}

/**
 * 点击弹幕正文里的时间戳（如 `01:23` / `1:23:45`）直接空降。
 *
 * 为什么接在 `layout_control` 而不是 DFM 自己的 [DanmakuView.setOnDanmakuClickListener]：
 * `activity_player.xml` 里 `layout_control` 是后声明的全屏视图、盖在 `sv_danmaku` 上，
 * DFM 的 `DanmakuTouchHelper` 根本收不到触摸（详见 task-14 报告）。
 *
 * 判定用「短促 + 小位移」而不是只认 ACTION_UP：拖动进度条/双击/长按都会经过 UP，
 * 不筛会把它们全误判成空降。命中后返回 true 消费这次触摸，未命中返回 false 让原有点击逻辑照常走。
 */
internal fun PlayerActivity.handleDanmakuTimeJumpTap(event: MotionEvent): Boolean {
    if (isLiveMode || !isPrepared || !hasDanmaku) return false
    when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            danmakuTapDownX = event.x
            danmakuTapDownY = event.y
            danmakuTapDownAt = event.eventTime
        }

        MotionEvent.ACTION_UP -> {
            // 控制栏开着时这次点击是「关控制栏」，不参与空降
            if (onLongClick || layout_top.visibility == View.VISIBLE) return false
            // 长按/拖动松手的事件时长会明显更长，不当作点击
            if (event.eventTime - danmakuTapDownAt > DANMAKU_TAP_MAX_MS) return false
            val slop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
            if (abs(event.x - danmakuTapDownX) > slop || abs(event.y - danmakuTapDownY) > slop) return false
            val view = mDanmakuView ?: return false
            if (!view.isPrepared) return false
            val hit = findTappedDanmaku(readVisibleDanmakus(view), event.x, event.y)
                ?: return false
            val match = DanmakuTimestampPolicy.find(hit.text) ?: return false
            gesture_click_disabled = true
            seekToPosition(match.timeMs)
            MsgUtil.showMsg(
                UiText.of(getString(R.string.player_s_danmaku_jump_done, match.raw))
            )
            Logu.d("danmaku", "点击时间戳空降：${match.raw} -> ${match.timeMs}ms")
            return true
        }
    }
    return false
}

/**
 * 弹幕视图 seek 的唯一入口。
 *
 * 不要直接调 `mDanmakuView.seekTo(...)`：DFM 把 seek 转成渲染线程（HandlerThread）上的
 * SEEK_POS 消息，`DrawTask.seek` 里要取 `Danmakus.last()` 做时间对轴；弹幕还没灌进来时
 * 那次取尾元素抛 `java.util.NoSuchElementException`（线上崩溃：`Danmakus.last` ←
 * `DrawTask.seek` ← `DrawHandler.handleMessage`，26.11.16 及更早版本），而且抛在 DFM
 * 自己的线程上，我们**接不住**。
 *
 * 走 [DanmakuManager.seekTo] 至少有两层好处：它自带 `isPrepared` 守卫（未就绪不发 seek）
 * 与 try/catch；弹幕视图已释放（管理器为 null）时也不会再往死视图上发消息。
 */
internal fun PlayerActivity.seekDanmakuTo(ms: Long) {
    if (isAudioOnlyMode) return
    val manager = danmakuManager
    if (manager != null) {
        manager.seekTo(ms)
        return
    }
    try {
        mDanmakuView?.takeIf { it.isPrepared }?.seekTo(ms)
    } catch (e: Exception) {
        Logu.w("danmaku", "弹幕 seek 失败: ${e.javaClass.simpleName}")
    }
}

/**
 * 读「当前可见弹幕集」，读不到就当没有。
 *
 * DFM 的渲染线程（`DrawTask.getVisibleDanmakusOnTime`）会在同一份 `Danmakus` 上增删条目，
 * 而 `Danmakus.subnew` 内部要对底下的 TreeSet 做 size()/toArray()——与渲染线程并发时直接抛
 * ConcurrentModificationException（线上崩溃 #340：`PlayerActivity.handleDanmakuTimeJumpTap`
 * ← `DanmakuView.getCurrentVisibleDanmakus`，DJI RC 2 / 26.11.07）。
 * 这条路径只是判断「这一下点到了哪条弹幕」，读失败就当作没点中，绝不让一次点击把播放器带崩。
 */
private fun PlayerActivity.readVisibleDanmakus(view: IDanmakuView): IDanmakus? {
    return try {
        view.currentVisibleDanmakus
    } catch (e: RuntimeException) {
        Logu.w("danmaku", "读取可见弹幕失败，本次点击不参与空降: ${e.javaClass.simpleName}")
        null
    }
}

/** 在被点到坐标上找一条可见弹幕；DFM 的命中判定是矩形包围盒，与它自己的 touch helper 一致。 */
private fun PlayerActivity.findTappedDanmaku(danmakus: IDanmakus?, x: Float, y: Float): BaseDanmaku? {
    if (danmakus == null || danmakus.isEmpty) return null
    val iterator: IDanmakuIterator = danmakus.iterator()
    while (iterator.hasNext()) {
        val danmaku = iterator.next() ?: continue
        if (!danmaku.isShown) continue
        if (x >= danmaku.left && x <= danmaku.right && y >= danmaku.top && y <= danmaku.bottom) {
            return danmaku
        }
    }
    return null
}
