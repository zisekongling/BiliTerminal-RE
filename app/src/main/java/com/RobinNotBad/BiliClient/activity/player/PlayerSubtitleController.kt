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
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.model.SubtitleLink
import java.io.File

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
    private var subtitleLinks: Array<SubtitleLink>? = null
    private var selectedIndex = -1
    private var timingOffset = 0f
    private var userOff = false

    val isEnabled: Boolean
        get() = timeline.hasTrack && !userOff

    fun resetForNewVideo() {
        timeline.resetForNewVideo()
        subtitleLinks = null
        selectedIndex = -1
        // 同一 P 换画质仍保留关闭状态，换 P 才重新按默认设置来。
        userOff = false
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

    private fun getSubtitle(subtitleUrl: String) {
        if (subtitleUrl.isEmpty()) return
        val token = timeline.beginLoad()
        try {
            val loaded = if (isOnlineVideo()) PlayerApi.getSubtitle(subtitleUrl)
            else PlayerApi.getSubtitle(File(subtitleUrl))

            // 关字幕、换 P 或选择另一轨之后，拒绝旧请求返回的数据。
            if (timeline.finishLoad(token, loaded)) {
                activity.runOnUiThread { subtitleButton().setImageResource(R.mipmap.subtitle_on) }
            }
        } catch (e: Exception) {
            MsgUtil.err(e)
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
        if (userOff) return
        val mode = SharedPreferencesUtil.getString(
            SettingsKeys.PLAYER_DEFAULT_SUBTITLE, SettingsKeys.PLAYER_DEFAULT_SUBTITLE_MANUAL
        )
        val autoshow = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SUBTITLE_AUTOSHOW, true)
        when (PlayerDefaults.subtitleStartAction(mode, autoshow)) {
            PlayerDefaults.SubtitleStartAction.OFF -> turnOff()
            PlayerDefaults.SubtitleStartAction.CHINESE -> openPicker(false, autoChinese = true)
            PlayerDefaults.SubtitleStartAction.PICK -> openPicker(false)
            PlayerDefaults.SubtitleStartAction.NONE -> Unit
        }
    }

    /**
     * 在本 P 关字幕并作废在途加载。暂停时也立刻抹掉最后一句，不能等下一次进度变化。
     */
    private fun turnOff() {
        timeline.turnOff()
        userOff = true
        activity.runOnUiThread {
            subtitleText().visibility = View.GONE
            subtitleButton().setImageResource(R.mipmap.subtitle_off)
        }
    }

    /**
     * 拉取字幕列表并按需展示选择框。
     *
     * @param fromBtn 用户点了字幕按钮（true 时无字幕要提示；且忽略「允许仅AI字幕」限制）
     * @param autoChinese 「播放默认值 → 字幕 = 中文」：自动选中文字幕（优先人工，其次 AI），
     *   **不弹选择框**。此时不走下面那段选择框逻辑。
     */
    fun openPicker(fromBtn: Boolean, autoChinese: Boolean = false) {
        // 第三方源直链播放（没有 aid/cid）在 B 站没有对应视频，字幕接口只会返回没有 data 的响应，
        // 进而抛 JSONException 弹「数据解析错误」——这种场景直接跳过，本地文件字幕仍走下面的 File 分支。
        if (isOnlineVideo() && (aid() <= 0L || cid() <= 0L)) {
            // 播放页通常会隐藏按钮，这里只兜底：新版界面被用户摆到槽位、或状态切换瞬间点到的，要有反馈
            if (fromBtn) MsgUtil.showMsg(UiText.of("本视频无字幕"))
            return
        }
        try {
            if (subtitleLinks == null) {
                subtitleLinks = if (isOnlineVideo()) PlayerApi.getSubtitleLinks(aid(), cid())
                else PlayerApi.getSubtitleLinks(File(danmakuFile()!!.parentFile, "subtitles"))
            }

            if (subtitleLinks!!.size == 1) {
                if (fromBtn) MsgUtil.showMsg(UiText.of("本视频无字幕"))
                return
            }

            timingOffset = SharedPreferencesUtil.getFloat("player_subtitle_delta", 0.3f)

            if (autoChinese) {
                val index = PlayerDefaults.pickChineseSubtitleIndex(
                    subtitleLinks!!.map { PlayerDefaults.SubtitleCandidate(it.lang, it.isAI) }
                )
                Logu.d("subtitle", "默认中文字幕自动选择：index=$index")
                if (index < 0) return
                selectedIndex = index
                CenterThreadPool.run { getSubtitle(subtitleLinks!![index].url) }
                return
            }

            val aiNotOnly = (subtitleLinks!!.size > 2 || (subtitleLinks!!.size == 2 && !subtitleLinks!![0].isAI))
            val aiAllowed = (fromBtn || SharedPreferencesUtil.getBoolean("player_subtitle_ai_allowed", false))

            if (aiNotOnly || aiAllowed) {
                if (selectedIndex == -1) selectedIndex = subtitleLinks!!.size

                activity.runOnUiThread {
                    val subtitleRecycler = activity.findViewById<RecyclerView>(R.id.subtitle_list)
                    val adapter = SubtitleAdapter()
                    adapter.setData(subtitleLinks!!)
                    adapter.selectedItemIndex = selectedIndex
                    adapter.setOnItemClickListener { index ->
                        cardScrim().visibility = View.GONE
                        card().visibility = View.GONE
                        // 26.11.16 崩溃 #352（ArrayIndexOutOfBoundsException: length=2, index=2）：
                        // 选择框是异步弹出来的，弹窗还挂着的时候切 P / 换视频，subtitleLinks 会被换成
                        // 更短的数组、或直接置 null（见本文件置 null 的两处），此时回调里再解引用就崩。
                        // 取当前列表并再核一次下标边界；无对应项就当这次点击作废。
                        val links = subtitleLinks
                        if (links == null || index < 0 || index >= links.size) {
                            return@setOnItemClickListener
                        }
                        selectedIndex = index

                        if (links[index].id == -1L) {
                            turnOff()
                        } else {
                            userOff = false
                            CenterThreadPool.run { getSubtitle(links[index].url) }
                        }
                    }
                    subtitleRecycler.layoutManager = CustomLinearManager(activity, LinearLayoutManager.HORIZONTAL, false)
                    subtitleRecycler.setHasFixedSize(true)
                    subtitleRecycler.adapter = adapter
                    cardScrim().visibility = View.VISIBLE
                    card().visibility = View.VISIBLE
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            MsgUtil.err(e)
        }
    }
}
