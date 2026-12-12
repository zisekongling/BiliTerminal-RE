package com.RobinNotBad.BiliClient.activity.user

import android.os.Bundle
import android.view.View
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.api.BlackroomApi
import com.RobinNotBad.BiliClient.model.BlockedUser
import com.RobinNotBad.BiliClient.util.BlockedHtmlText
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TimeUtil

/**
 * 社区小黑屋（封禁公示）详情页（26.12.12 新增）。
 *
 * 列表页（[BlackroomActivity]）只给了摘要，**裁决正文只有详情接口才有**
 * （`GET x/credit/blocked/info?id=`，出处 bilibili-API 公开快照 `docs/blackroom/banlist.md`
 * 「封禁处理公示详情」一节）。正文是 HTML，交给 [BlockedHtmlText] 洗成纯文本再显示。
 *
 * 页面参数：`id`（公示 id，必需）、`title`（用户名，仅用于顶栏标题，缺省用页面名）。
 */
class BlackroomDetailActivity : BaseActivity() {

    private lateinit var nameView: TextView
    private lateinit var punishView: TextView
    private lateinit var punishTitleView: TextView
    private lateinit var metaView: TextView
    private lateinit var contentView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_blackroom_detail)

        val id = intent.getLongExtra("id", 0)
        val name = intent.getStringExtra("title").orEmpty()
        setPageName(name.ifEmpty { getString(R.string.pagename_blackroom_detail) })

        nameView = findViewById(R.id.detailName)
        punishView = findViewById(R.id.detailPunish)
        punishTitleView = findViewById(R.id.detailPunishTitle)
        metaView = findViewById(R.id.detailMeta)
        contentView = findViewById(R.id.detailContent)
        // 裁决正文很长，允许长按复制——用户有时会想把处罚事由转给别人看
        StringUtil.setCopy(contentView)

        if (id <= 0) {
            MsgUtil.showMsg(getString(R.string.blackroom_detail_load_failed))
            return
        }
        load(id)
    }

    private fun load(id: Long) {
        CenterThreadPool.run {
            var user: BlockedUser? = null
            var error: Exception? = null
            try {
                user = BlackroomApi.getBlockedDetail(id)
            } catch (e: Exception) {
                error = e
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (error != null) {
                    report(error)
                    MsgUtil.showMsg(getString(R.string.blackroom_detail_load_failed))
                    return@runOnUiThread
                }
                if (user == null) {
                    MsgUtil.showMsg(getString(R.string.blackroom_detail_load_failed))
                    return@runOnUiThread
                }
                render(user)
            }
        }
    }

    private fun render(user: BlockedUser) {
        nameView.text = user.name.ifEmpty { getString(R.string.blackroom_anonymous) }
        punishView.text = punishText(user)
        punishTitleView.text = user.punishTitle
        punishTitleView.visibility = if (user.punishTitle.isEmpty()) View.GONE else View.VISIBLE

        metaView.text = metaText(user)

        val content = BlockedHtmlText.toPlainText(user.originContent)
        contentView.text = content.ifEmpty { getString(R.string.blackroom_detail_no_content) }
    }

    /**
     * 处理手段：`永久封禁` 直接用接口给的类型名；有期限的补上天数。
     * 与列表页 [com.RobinNotBad.BiliClient.adapter.BlockedUserAdapter] 的口径一致。
     */
    private fun punishText(user: BlockedUser): String {
        val typeName = user.punishTypeName.ifEmpty {
            getString(if (user.blockedForever) R.string.blackroom_punish_forever
            else R.string.blackroom_punish)
        }
        return if (!user.blockedForever && user.blockedDays > 0) {
            getString(R.string.blackroom_punish_with_days, typeName, user.blockedDays)
        } else {
            typeName
        }
    }

    /** 若干信息行；空字段整行不出现，避免「原因：」后面空着。 */
    private fun metaText(user: BlockedUser): String {
        val lines = ArrayList<String>()
        if (user.reasonTypeName.isNotEmpty()) {
            lines.add(getString(R.string.blackroom_reason, user.reasonTypeName))
        }
        if (user.originTypeName.isNotEmpty()) {
            lines.add(getString(R.string.blackroom_origin, user.originTypeName))
        }
        if (user.originTitle.isNotEmpty()) {
            lines.add(getString(R.string.blackroom_detail_origin_title, user.originTitle))
        }
        val punishTime = timeText(user.punishTime)
        if (punishTime.isNotEmpty()) {
            lines.add(getString(R.string.blackroom_punish_time, punishTime))
        }
        val ctime = timeText(user.ctime)
        if (ctime.isNotEmpty()) {
            lines.add(getString(R.string.blackroom_detail_ctime, ctime))
        }
        if (user.commentSum > 0) {
            lines.add(getString(R.string.blackroom_detail_comment, user.commentSum))
        }
        return lines.joinToString("\n")
    }

    private fun timeText(seconds: Long): String =
        if (seconds > 0) TimeUtil.formatDateTime(seconds * 1000) else ""
}
