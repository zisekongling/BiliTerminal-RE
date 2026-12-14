package com.RobinNotBad.BiliClient.adapter.message

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.adapter.video.VideoCardHolder
import com.RobinNotBad.BiliClient.api.ReplyApi
import com.RobinNotBad.BiliClient.model.MessageCard
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.MessageJumpTarget
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.TimeUtil
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions

class NoticeHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
    lateinit var avaterList: LinearLayout
    lateinit var action: TextView
    lateinit var pubdate: TextView
    lateinit var extraCard: ConstraintLayout

    private val pooledAvatars = ArrayList<ImageView>()
    private val pooledSpacers = ArrayList<View>()

    init {
        avaterList = itemView.findViewById(R.id.avatar_list)
        action = itemView.findViewById(R.id.action)
        pubdate = itemView.findViewById(R.id.pubdate)
        extraCard = itemView.findViewById(R.id.extraCard)
    }

    private fun obtainAvatar(index: Int): ImageView {
        if (index < pooledAvatars.size) return pooledAvatars[index]
        val imageView = ImageView(itemView.context)
        val imageLp = LinearLayout.LayoutParams(avatarSize, avatarSize)
        imageView.layoutParams = imageLp
        imageView.left = avatarSpacing
        pooledAvatars.add(imageView)
        return imageView
    }

    private fun obtainSpacer(index: Int): View {
        if (index < pooledSpacers.size) return pooledSpacers[index]
        val view = View(itemView.context)
        val viewLp = LinearLayout.LayoutParams(avatarSpacing, avatarSize)
        view.layoutParams = viewLp
        pooledSpacers.add(view)
        return view
    }

    @SuppressLint("SetTextI18n")
    fun showMessage(message: MessageCard, context: Context) {
        avaterList.removeAllViews()
        if (message.user.isEmpty()) avaterList.visibility = View.GONE
        else avaterList.visibility = View.VISIBLE
        for (i in message.user.indices) {
            val imageView = obtainAvatar(i)
            GlideUtil.with(imageView)
                .asDrawable()
                .load(GlideUtil.url(message.user[i].avatar))
                .apply(GlideUtil.thumbOptionsCover(imageView))
                .transition(GlideUtil.getTransitionOptions())
                .apply(GlideUtil.withPlaceholder(imageView.context, R.mipmap.akari))
                .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                .apply(CIRCLE_OPTIONS)
                .into(imageView)
            val finalI = i
            imageView.setOnClickListener {
                BiliTerminal.jumpToUser(context, message.user[finalI].mid)
            }
            avaterList.addView(imageView)

            avaterList.addView(obtainSpacer(i))
        }

        if (message.timeStamp != 0L) {
            pubdate.text = TimeUtil.formatDateTime(message.timeStamp * 1000)
        } else pubdate.text = message.timeDesc

        action.text = message.content
        StringUtil.setCopy(action)

        if (message.videoCard != null) {
            val childVideoCard: VideoCard = message.videoCard
            val holder = VideoCardHolder(View.inflate(context, R.layout.cell_dynamic_video, extraCard))
            holder.showVideoCard(childVideoCard, context)
            holder.itemView.findViewById<View>(R.id.videoCardView).setOnClickListener {
                TerminalContext.getInstance().enterVideoDetailPage(context, 0, childVideoCard.bvid)
            }
        }
        if (message.replyInfo != null || message.dynamicInfo != null) {
            val childReply: Reply = message.replyInfo ?: message.dynamicInfo!!
            val holder = ReplyCardHolder(View.inflate(context, R.layout.cell_message_reply, extraCard))
            holder.showReplyCard(childReply)
            holder.itemView.findViewById<View>(R.id.cardView).setOnClickListener {
                try {
                    // 可选私有功能可能认得这一类消息：有些条目既没有 business_id、也没有可定位的
                    // rpid，只能跳到它所在的视频。返回 true 表示已处理，公共侧不需要知道是哪一类。
                    if (OptionalFeatures.openOptionalMessage(context, message.itemType, childReply.ofBvid))
                        return@setOnClickListener
                    // 26.12.03：先按消息自带的 uri / native_uri 解析跳转目标。动态类条目的 subject_id
                    // 是评论主体 oid（对 opus 动态，它与动态 id 不是同一个数），拿它当动态 id 打开只会
                    // 得到「动态不存在」+ 1970 年；链接才是 B 站自己分发的真实落点。
                    val target = MessageJumpTarget.resolve(
                        message.jumpUri, message.jumpNativeUri,
                        message.subjectId, message.itemType, message.businessId
                    )
                    if (target.isKnown) {
                        val seekReply =
                            if (message.getType == MessageCard.GET_TYPE_LIKE) -1L
                            else if (message.rootId == 0L) message.sourceId else message.rootId
                        when (target.kind) {
                            MessageJumpTarget.KIND_VIDEO -> {
                                // 老行为保留：视频的子评论只能落在视频页，提示一句
                                if (message.businessId == ReplyApi.REPLY_TYPE_VIDEO_CHILD)
                                    MsgUtil.showMsg(UiText.of("视频的子评论暂时无法定位，也许以后会做吧……"))
                                TerminalContext.getInstance().enterVideoDetailPage(
                                    context, target.id, target.bvid.ifEmpty { childReply.ofBvid }, null, seekReply
                                )
                            }
                            MessageJumpTarget.KIND_OPUS, MessageJumpTarget.KIND_DYNAMIC -> {
                                TerminalContext.getInstance().enterDynamicDetailPage(context, target.id, 0, seekReply)
                            }
                            MessageJumpTarget.KIND_ARTICLE -> {
                                TerminalContext.getInstance().enterArticleDetailPage(context, target.id, seekReply)
                            }
                        }
                        return@setOnClickListener
                    }
                    if (message.itemType == "reply" || message.getType == MessageCard.GET_TYPE_REPLY) {
                        val seekReply = if (message.rootId == 0L) message.sourceId else message.rootId
                        when (message.businessId) {
                            ReplyApi.REPLY_TYPE_VIDEO_CHILD -> {
                                MsgUtil.showMsg(UiText.of("视频的子评论暂时无法定位，也许以后会做吧……"))
                                TerminalContext.getInstance().enterVideoDetailPage(context, 0, childReply.ofBvid, null, seekReply)
                            }
                            ReplyApi.REPLY_TYPE_VIDEO -> {
                                TerminalContext.getInstance().enterVideoDetailPage(context, 0, childReply.ofBvid, null, seekReply)
                            }
                            ReplyApi.REPLY_TYPE_DYNAMIC_CHILD -> {
                                TerminalContext.getInstance().enterDynamicDetailPage(context, message.subjectId, 0, seekReply)
                            }
                            ReplyApi.REPLY_TYPE_DYNAMIC -> {
                                TerminalContext.getInstance().enterDynamicDetailPage(context, message.subjectId, 0, seekReply)
                            }
                            ReplyApi.REPLY_TYPE_ARTICLE -> {
                                TerminalContext.getInstance().enterArticleDetailPage(context, message.subjectId, seekReply)
                            }
                            else -> {
                                MsgUtil.showMsg(UiText.fmt(UiText.of("不支持这个类型喵：%1\$s"), message.businessId))
                            }
                        }
                    } else {
                        when (message.getType) {
                            MessageCard.GET_TYPE_LIKE, MessageCard.GET_TYPE_AT -> {
                                when (message.itemType) {
                                    "video" -> {
                                        TerminalContext.getInstance().enterVideoDetailPage(context, 0, childReply.ofBvid)
                                    }
                                    "dynamic" -> {
                                        TerminalContext.getInstance().enterDynamicDetailPage(context, message.subjectId)
                                    }
                                    "article" -> {
                                        TerminalContext.getInstance().enterArticleDetailPage(context, message.subjectId)
                                    }
                                    else -> {
                                        MsgUtil.showMsg(UiText.fmt(UiText.of("不支持这个类型喵：%1\$s"), message.itemType))
                                    }
                                }
                            }
                        }
                    }
        } catch (e: Exception) {
            MsgUtil.err(UiText.of("跳转出错？"), e)
        }
            }
        }
    }

    companion object {
        private val CIRCLE_OPTIONS = RequestOptions.circleCropTransform()

        private val avatarSize: Int = ToolsUtil.dp2px(32f)
        private val avatarSpacing: Int = ToolsUtil.dp2px(3f)
    }
}
