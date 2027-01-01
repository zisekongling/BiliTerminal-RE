package com.RobinNotBad.BiliClient.activity.player

import android.util.TypedValue
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.player.PlayerDefaults
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.model.SubtitleLink
import java.io.File

internal fun Array<SubtitleLink>.hasHumanSubtitle(): Boolean = any { it.id != -1L && !it.isAI }

/** 普通播放器的字幕轨选择、加载和显示。视频切换和进度节拍仍由播放页掌管。 */
internal class PlayerSubtitleController(
    private val activity: PlayerActivity,
    private val isOnlineVideo: () -> Boolean,
    private val aid: () -> Long,
    private val cid: () -> Long,
    private val danmakuFile: () -> File?,
    private val subtitleText: () -> TextView,
    private val subtitleButton: () -> ImageButton,
    private val card: () -> View,
    private val cardScrim: () -> View
) {
    private val timeline = PlayerSubtitleTimeline()
    private val sourceLock = Any()
    private val preference = PlayerSubtitlePreference()
    @Volatile private var sourceGeneration = 0
    private var subtitleLinks: Array<SubtitleLink>? = null
    private var selectedIndex = -1
    @Volatile private var timingOffset = 0f
    @Volatile private var userOff = false
    private var aiOnlyHintShown = false

    val isEnabled: Boolean
        get() = timeline.hasTrack && !userOff

    fun resetForNewVideo() = resetSource(interactionBranch = false)

    fun resetForInteractionBranch() = resetSource(interactionBranch = true)

    private fun resetSource(interactionBranch: Boolean) {
        synchronized(sourceLock) {
            sourceGeneration++
            aiOnlyHintShown = false
            timeline.resetForNewVideo()
            subtitleLinks = null
            selectedIndex = -1
            preference.resetSource(interactionBranch)
            userOff = preference.carriedChoice == PlayerSubtitlePreference.Choice.Off
        }
        // 换分支时立刻隐藏上一段的字幕；新轨加载成功后再显示。
        subtitleText().visibility = View.GONE
        subtitleButton().setImageResource(R.drawable.icon_player_cc_off)
    }

    fun hideWhenNoTrack() {
        if (!timeline.hasTrack) subtitleText().visibility = View.GONE
    }

    fun render(positionSeconds: Float) {
        if (!timeline.hasTrack) return
        when (val change = timeline.advance(positionSeconds + timingOffset)) {
            PlayerSubtitleTimeline.Change.Unchanged -> Unit
            PlayerSubtitleTimeline.Change.Hide -> subtitleText().visibility = View.GONE
            is PlayerSubtitleTimeline.Change.Show -> {
                subtitleText().text = change.content
                subtitleText().visibility = View.VISIBLE
            }
        }
    }

    /** 仅 AI 字幕被自动弹框开关跳过时提示一次，告诉用户还能点字幕按钮手动选。 */
    private fun notifyAiOnlySubtitleHint(generation: Int) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            synchronized(sourceLock) {
                if (generation != sourceGeneration || aiOnlyHintShown || userOff ||
                    !preference.mayPromptAutomatically) return@runOnUiThread
                aiOnlyHintShown = true
            }
            MsgUtil.showMsg(activity.getString(R.string.msg_subtitle_ai_only_hint))
        }
    }

    /** 调用者持 sourceLock。在线状态与请求令牌在排队前捕获。 */
    private fun queueSubtitle(link: SubtitleLink, generation: Int, online: Boolean) {
        val url = link.url
        if (url.isNullOrEmpty() || generation != sourceGeneration || userOff) return
        val token = timeline.beginLoad()
        CenterThreadPool.run {
            var lastError: Exception? = null
            // 字幕 JSON 是一次独立 HTTPS 请求，偶发失败很常见；重试一次再报错，避免偶发漏字幕。
            repeat(if (online) 2 else 1) {
                if (!timeline.isCurrentLoad(token)) return@run
                try {
                    val loaded = if (online) PlayerApi.getSubtitle(url) else PlayerApi.getSubtitle(File(url))
                    if (timeline.finishLoad(token, loaded)) {
                        activity.runOnUiThread {
                            if (generation == sourceGeneration && isEnabled) {
                                subtitleButton().setImageResource(R.drawable.icon_player_cc_on)
                            }
                        }
                    }
                    return@run
                } catch (e: Exception) {
                    lastError = e
                }
            }
            if (timeline.isCurrentLoad(token)) lastError?.let { MsgUtil.err(it) }
        }
    }

    /**
     * 按设置刷新字幕字号。
     *
     * 钳制放在读取侧：设置页的 `input_int` 只校验「能解析成整数」，0、负数、999 都会原样落盘，
     * 直接交给 `setTextSize` 会让字幕消失或把布局撑爆。未设置时读 [SettingsKeys.PLAYER_SUBTITLE_SIZE_DEFAULT]，
     * 与 `activity_player.xml` 里的 11sp 一致。
     */
    fun refreshTextSize() {
        val size = PlayerDefaults.clampSubtitleSize(
            SharedPreferencesUtil.getInt(
                SettingsKeys.PLAYER_SUBTITLE_SIZE,
                SettingsKeys.PLAYER_SUBTITLE_SIZE_DEFAULT
            )
        )
        subtitleText().setTextSize(TypedValue.COMPLEX_UNIT_SP, size.toFloat())
    }

    /**
     * 「播放默认值 → 字幕」的入口：决定开播时怎么处理字幕。
     *
     * - 关闭：不加载字幕、不弹框，按钮摆成已关闭（反馈 #268）；
     * - 中文：自动选中文字幕（优先人工，其次 AI），**不弹**选择框；
     * - 自行选择：沿用既有「自动弹出字幕选择」开关（开才弹选择框）。
     *
     * 三个调用点原本都跑在 `CenterThreadPool` 后台线程里，这里不做线程切换
     * （视图那一小段由 [turnOff] 自己切 UI 线程）。
     */
    fun applyDefault() {
        // 用户在这一P里已经选了「不显示字幕」：换画质/换线路会再走一遍这里，不能再自动打开（反馈 #202）
        val (generation, carried) = synchronized(sourceLock) {
            if (userOff || preference.hasExplicitChoiceOnSource) return
            sourceGeneration to preference.carriedChoice
        }
        if (carried is PlayerSubtitlePreference.Choice.Track) {
            openPickerInternal(false, false, generation, carried)
            return
        }
        val mode = SharedPreferencesUtil.getString(
            SettingsKeys.PLAYER_DEFAULT_SUBTITLE, SettingsKeys.PLAYER_DEFAULT_SUBTITLE_MANUAL
        )
        val autoshow = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SUBTITLE_AUTOSHOW, true)
        when (PlayerDefaults.subtitleStartAction(mode, autoshow)) {
            PlayerDefaults.SubtitleStartAction.OFF -> turnOff(generation, fromDefault = true)
            PlayerDefaults.SubtitleStartAction.CHINESE -> openPickerInternal(false, true, generation)
            PlayerDefaults.SubtitleStartAction.PICK -> openPickerInternal(false, false, generation)
            PlayerDefaults.SubtitleStartAction.NONE -> Unit
        }
    }

    /**
     * 在本 P 关字幕并作废在途加载。暂停时也立刻抹掉最后一句，不能等下一次进度变化。
     */
    private fun turnOff(generation: Int, fromDefault: Boolean = false) {
        synchronized(sourceLock) {
            if (generation != sourceGeneration || (fromDefault && preference.hasExplicitChoiceOnSource)) return
            timeline.turnOff()
            userOff = true
        }
        activity.runOnUiThread {
            if (generation == sourceGeneration && userOff) {
                subtitleText().visibility = View.GONE
                subtitleButton().setImageResource(R.drawable.icon_player_cc_off)
            }
        }
    }

    /**
     * 拉取字幕列表并按需展示选择框。
     *
     * @param fromBtn 用户点了字幕按钮（true 时无字幕要提示；且忽略「允许仅AI字幕」限制）
     * @param autoChinese 「播放默认值 → 字幕 = 中文」：自动选中文字幕（优先人工，其次 AI），
     *   **不弹选择框**。此时不走下面那段选择框逻辑。
     */
    fun openPicker(fromBtn: Boolean, autoChinese: Boolean = false) =
        openPickerInternal(fromBtn, autoChinese, sourceGeneration)

    private fun openPickerInternal(
        fromBtn: Boolean,
        autoChinese: Boolean,
        generation: Int,
        carried: PlayerSubtitlePreference.Choice.Track? = null
    ) {
        val online = isOnlineVideo()
        val requestAid = aid()
        val requestCid = cid()
        if (online && (requestAid <= 0L || requestCid <= 0L)) {
            if (fromBtn) MsgUtil.showMsg(UiText.of("本视频无字幕"))
            return
        }
        try {
            val cached = synchronized(sourceLock) {
                if (generation != sourceGeneration ||
                    (!fromBtn && !autoChinese && carried == null && !preference.mayPromptAutomatically)) return
                subtitleLinks
            }
            val fetched = cached ?: if (online) PlayerApi.getSubtitleLinks(requestAid, requestCid)
                else PlayerApi.getSubtitleLinks(File(danmakuFile()?.parentFile ?: return, "subtitles"))
            val links = synchronized(sourceLock) {
                if (generation != sourceGeneration || (online && (aid() != requestAid || cid() != requestCid))) return
                subtitleLinks ?: fetched.also { subtitleLinks = it }
            }
            if (links.none { it.id != -1L }) {
                if (fromBtn) MsgUtil.showMsg(UiText.of("本视频无字幕"))
                return
            }
            timingOffset = SharedPreferencesUtil.getFloat("player_subtitle_delta", 0.3f)

            if (carried != null || autoChinese) {
                synchronized(sourceLock) {
                    if (generation != sourceGeneration || userOff || preference.hasExplicitChoiceOnSource) return
                    // 找不到所选语言时这一段安静留空；后续分支仍可找回原选择。
                    val index = if (carried != null) {
                        if (preference.carriedChoice != carried) return
                        links.indexOfFirst { it.id != -1L && carried.matches(it.lang, it.isAI) }
                    } else {
                        if (preference.carriedChoice != null) return
                        PlayerDefaults.pickChineseSubtitleIndex(links.map {
                            PlayerDefaults.SubtitleCandidate(it.lang, it.isAI)
                        })
                    }
                    if (index < 0) return
                    selectedIndex = index
                    queueSubtitle(links[index], generation, online)
                }
                return
            }

            val aiAllowed = fromBtn || SharedPreferencesUtil.getBoolean("player_subtitle_ai_allowed", false)
            if (!aiAllowed && !links.hasHumanSubtitle()) {
                // 反馈 #909：自动弹框被「仅AI字幕」抑制时不能静默什么都不做，
                // 否则只有 AI 字幕的视频看起来就是「有时候不显示字幕」。
                notifyAiOnlySubtitleHint(generation)
                return
            }
            activity.runOnUiThread {
                val selection = synchronized(sourceLock) {
                    if (generation != sourceGeneration ||
                        (!fromBtn && (userOff || !preference.mayPromptAutomatically))) return@runOnUiThread
                    preference.notePickerShown()
                    if (selectedIndex == -1) selectedIndex = links.size
                    selectedIndex
                }
                val subtitleRecycler = activity.findViewById<RecyclerView>(R.id.subtitle_list)
                val adapter = SubtitleAdapter()
                adapter.setData(links)
                adapter.selectedItemIndex = selection
                adapter.setOnItemClickListener { index ->
                    synchronized(sourceLock) {
                        // 旧分支的选择框不能把列表下标误用到新分支上。
                        if (generation != sourceGeneration || index !in links.indices) return@setOnItemClickListener
                        cardScrim().visibility = View.GONE
                        card().visibility = View.GONE
                        selectedIndex = index
                        val link = links[index]
                        preference.choose(link.lang, link.isAI, link.id == -1L)
                        if (link.id == -1L) turnOff(generation) else {
                            userOff = false
                            queueSubtitle(link, generation, online)
                        }
                    }
                }
                subtitleRecycler.layoutManager = CustomLinearManager(activity, LinearLayoutManager.HORIZONTAL, false)
                subtitleRecycler.setHasFixedSize(true)
                subtitleRecycler.adapter = adapter
                cardScrim().visibility = View.VISIBLE
                card().visibility = View.VISIBLE
            }
        } catch (e: Exception) {
            if (generation == sourceGeneration) MsgUtil.err(e)
        }
    }
}
