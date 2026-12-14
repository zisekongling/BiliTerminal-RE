package com.RobinNotBad.BiliClient.activity.user

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.model.BlockedUser
import com.RobinNotBad.BiliClient.util.BlockedHtmlText
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TimeUtil

/**
 * 小黑屋详情页的「处罚详情」页（26.12.12；评论页签加进来后从 Activity 拆出）。
 *
 * 数据由宿主 [BlackroomDetailActivity] 拉好后直接赋值（同 `OpusInfoFragment` 的做法），
 * 不走 arguments——详情接口字段多、`BlockedUser` 也不是 Parcelable，没必要为传参再序列化一遍。
 *
 * 文案口径与列表页（`BlockedUserAdapter`）一致：永久封禁直接用接口给的类型名，
 * 有期限的补上天数。
 */
class BlackroomDetailFragment : Fragment() {

    /** 由宿主在 add 之前赋值；视图已就绪时立即渲染，否则等 [onViewCreated]。 */
    var user: BlockedUser? = null
        set(value) {
            field = value
            if (view != null && value != null) render(value)
        }

    private lateinit var nameView: TextView
    private lateinit var punishView: TextView
    private lateinit var punishTitleView: TextView
    private lateinit var metaView: TextView
    private lateinit var contentView: TextView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_blackroom_detail, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        nameView = view.findViewById(R.id.detailName)
        punishView = view.findViewById(R.id.detailPunish)
        punishTitleView = view.findViewById(R.id.detailPunishTitle)
        metaView = view.findViewById(R.id.detailMeta)
        contentView = view.findViewById(R.id.detailContent)
        // 裁决正文很长，允许长按复制——用户有时会想把处罚事由转给别人看
        StringUtil.setCopy(contentView)
        user?.let { render(it) }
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

    /** 处理手段：`永久封禁` 直接用接口给的类型名；有期限的补上天数。 */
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
