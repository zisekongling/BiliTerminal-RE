package com.RobinNotBad.BiliClient.tutorial

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingPlayerUiActivity
import com.RobinNotBad.BiliClient.player.PlayerButtons
import com.RobinNotBad.BiliClient.ui.appearance.ThemeTint

/** 图标和名称与布局编辑器共用，说明按按钮键匹配。 */
internal object PlayerButtonGuide {
    val descriptions = mapOf(
        PlayerButtons.LOCK to R.string.player_guide_lock,
        PlayerButtons.SPEED to R.string.player_guide_speed,
        PlayerButtons.DANMAKU to R.string.player_guide_danmaku,
        PlayerButtons.ROTATE to R.string.player_guide_rotate,
        PlayerButtons.DANMAKU_SEND to R.string.player_guide_danmaku_send,
        PlayerButtons.SUBTITLE to R.string.player_guide_subtitle,
        PlayerButtons.LOOP to R.string.player_guide_loop,
        PlayerButtons.AUDIO_ONLY to R.string.player_guide_audio_only,
        PlayerButtons.AUTO_NEXT to R.string.player_guide_auto_next,
        PlayerButtons.VIEWPOINT to R.string.player_guide_viewpoint,
        PlayerButtons.VIDEO_INFO to R.string.player_guide_video_info,
        PlayerButtons.JUMP_TIME to R.string.player_guide_jump_time,
        PlayerButtons.QUEUE_MODE to R.string.player_guide_queue_mode,
        PlayerButtons.QUALITY to R.string.player_guide_quality,
        PlayerButtons.SEEK_BACK to R.string.player_guide_seek_back,
        PlayerButtons.SEEK_FORWARD to R.string.player_guide_seek_forward,
        PlayerButtons.SOUND_CUT to R.string.player_guide_sound_cut,
        PlayerButtons.SOUND_ADD to R.string.player_guide_sound_add,
        PlayerButtons.PAGE_SELECTOR to R.string.player_guide_page_selector,
        PlayerButtons.SLEEP_TIMER to R.string.player_guide_sleep_timer,
        PlayerButtons.LIKE to R.string.player_guide_like,
        PlayerButtons.COIN to R.string.player_guide_coin,
        PlayerButtons.FAVORITE to R.string.player_guide_favorite,
        PlayerButtons.DOWNLOAD to R.string.player_guide_download,
        PlayerButtons.PREV_VIDEO to R.string.player_guide_prev_video,
        PlayerButtons.NEXT_VIDEO to R.string.player_guide_next_video,
        PlayerButtons.ZOOM to R.string.player_guide_zoom,
        PlayerButtons.CAST to R.string.player_guide_cast,
    )
}

class PlayerButtonGuideActivity : RefreshListActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setPageName(getString(R.string.player_guide_title))
        setAdapter(GuideAdapter())
        setRefreshing(false)
        TutorialStore.markRead(Tutorials.playerButtons)
    }

    private class Row(val icon: Int, val title: Int, val body: Int, val openEditor: Boolean = false)

    private class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.guide_icon)
        val title: TextView = view.findViewById(R.id.guide_title)
        val body: TextView = view.findViewById(R.id.guide_body)
    }

    private class GuideAdapter : RecyclerView.Adapter<Holder>() {
        private val rows = listOf(
            Row(R.drawable.icon_setting_layout_fit, R.string.player_guide_edit, R.string.player_guide_path, true),
            Row(R.drawable.icon_setting_add, R.string.player_guide_add, R.string.player_guide_steps),
            Row(R.drawable.icon_player_more, R.string.player_guide_more, R.string.player_guide_overflow),
            Row(R.drawable.btn_player_play, R.string.audio_notif_play, R.string.player_guide_play),
            Row(R.drawable.btn_player_pause, R.string.audio_notif_pause, R.string.player_guide_pause),
        ) + PlayerButtons.ALL.map { button ->
            Row(button.iconRes, button.nameRes, PlayerButtonGuide.descriptions.getValue(button.key))
        } + Row(0, R.string.player_live_refresh, R.string.player_guide_live_refresh)

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_player_button_guide, parent, false)
        )

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = rows[position]
            holder.title.setText(row.title)
            holder.body.setText(row.body)
            val view = holder.itemView
            holder.icon.visibility = if (row.icon == 0) View.GONE else View.VISIBLE
            if (row.icon != 0) {
                holder.icon.setImageDrawable(ThemeTint.tinted(view.context, row.icon, holder.title.currentTextColor))
            }
            view.setOnClickListener(if (row.openEditor) View.OnClickListener {
                it.context.startActivity(Intent(it.context, SettingPlayerUiActivity::class.java))
            } else null)
            view.isClickable = row.openEditor
        }
    }
}
