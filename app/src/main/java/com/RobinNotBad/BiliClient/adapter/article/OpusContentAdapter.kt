package com.RobinNotBad.BiliClient.adapter.article

import com.RobinNotBad.BiliClient.ui.appearance.ThemeTint
import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.LeadingMarginSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.constraintlayout.utils.widget.ImageFilterView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import com.RobinNotBad.BiliClient.api.ApiErrorText
import com.RobinNotBad.BiliClient.api.ArticleApi
import com.RobinNotBad.BiliClient.api.CoinActionError
import com.RobinNotBad.BiliClient.activity.vote.VoteInfoActivity
import com.RobinNotBad.BiliClient.api.OpusApi
import com.RobinNotBad.BiliClient.api.VoteApi
import com.RobinNotBad.BiliClient.model.Opus
import com.RobinNotBad.BiliClient.model.OpusParagraph
import com.RobinNotBad.BiliClient.util.EmoteAnimBinder
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.CoinAmountPolicy
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.DetailEntryPrefs
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestOptions
import com.google.android.material.card.MaterialCardView
import java.util.ArrayList
import java.util.Arrays
import java.util.Locale

class OpusContentAdapter(
    private val context: Activity,
    private val article: Opus
) : RecyclerView.Adapter<OpusContentAdapter.ArticleLineHolder>() {

    private val paragraphs: Array<OpusParagraph>? = article.paragraphs
    private var coinAdd = 0

    /**
     * 投币请求进行中的标志。投币接口不幂等，连点会真的重复扣币，
     * 而弹窗之后回调仍在子线程里跑，所以同样要用 @Volatile 保证跨线程可见。
     */
    @Volatile
    private var isCoinRequesting = false

    /**
     * 点投币先选数量，选完才发请求（反馈 #308），口径与视频详情页完全一致。
     *
     * 选项由 [CoinAmountPolicy.options] 算：动态/专栏的投币上限同样是服务端给的 1 或 2，
     * 只剩 1 枚时只出一个按钮并独占整行（转载/已投过一次），一枚也投不了就直接提示上限。
     * 取消不用额外代码：TerminalDialog 默认点空白处与返回键都只是 dismiss，没有回调就不会发请求。
     */
    private fun showCoinAmountDialog(coin: ImageView, coinLabel: TextView) {
        if (isCoinRequesting) {
            context.runOnUiThread { MsgUtil.showMsg(UiText.of("正在处理中…")) }
            return
        }
        if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) == 0L) {
            context.runOnUiThread { MsgUtil.showMsg(ApiErrorText.loginRequired()) }
            return
        }
        val options = CoinAmountPolicy.options(article.stats.coin_limit, article.stats.coined)
        if (options.isEmpty()) {
            context.runOnUiThread { MsgUtil.showMsg(UiText.of("投币数量到达上限")) }
            return
        }
        if (options.size == 1) {
            TerminalDialog.confirm(
                context = context,
                title = UiText.of("投币"),
                message = context.getString(R.string.text_coin_dialog_one),
                confirmText = UiText.of("投 1 枚硬币"),
                cancelText = "",
                confirmIsDanger = false,
                hint = context.getString(R.string.uitext_terminaldialog_001)
            ) { requestCoin(1, coin, coinLabel) }.show()
        } else {
            TerminalDialog.choice(
                context = context,
                title = UiText.of("投币"),
                message = context.getString(R.string.text_coin_dialog_choose),
                primaryText = UiText.of("投 2 枚硬币"),
                secondaryText = UiText.of("投 1 枚硬币"),
                hint = context.getString(R.string.uitext_terminaldialog_001),
                onPrimary = { requestCoin(2, coin, coinLabel) },
                onSecondary = { requestCoin(1, coin, coinLabel) }
            ).show()
        }
    }

    /** 真正发投币请求，数量由弹窗选定。复位放 finally，异常也要能继续下一次操作。 */
    private fun requestCoin(count: Int, coin: ImageView, coinLabel: TextView) {
        if (isCoinRequesting) {
            context.runOnUiThread { MsgUtil.showMsg(UiText.of("正在处理中…")) }
            return
        }
        isCoinRequesting = true
        CenterThreadPool.run {
            try {
                val result = ArticleApi.addCoin(article.id, article.upInfo.mid, count)
                if (result == 0) {
                    coinAdd += count
                    article.stats.coined += count
                    // 别让本地计数超过服务端给的上限（coin_limit 为 0 表示接口没给，跳过）。
                    if (article.stats.coin_limit > 0) {
                        article.stats.coined = article.stats.coined.coerceAtMost(article.stats.coin_limit)
                    }
                    article.stats.coin += count
                    context.runOnUiThread {
                        MsgUtil.showMsg(UiText.of("投币成功！"))
                        coinLabel.text = StringUtil.toWan(article.stats.coin.toLong())
                        ThemeTint.setActiveIcon(coin, R.drawable.icon_coin_1)
                    }
                } else {
                    val finalMsg = CoinActionError.coinMessage(result) ?: ApiErrorText.opFailed(result)
                    if (result == 34005) {
                        // 34005 说明远端已投满：就地记满并点亮图标，避免弹窗继续给出投币选项
                        article.stats.coined = if (article.stats.coin_limit > 0) article.stats.coin_limit else CoinAmountPolicy.MAX_COIN
                        context.runOnUiThread {
                            ThemeTint.setActiveIcon(coin, R.drawable.icon_coin_1)
                            MsgUtil.showMsg(finalMsg)
                        }
                    } else {
                        context.runOnUiThread { MsgUtil.showMsg(finalMsg) }
                    }
                }
            } catch (e: Exception) {
                context.runOnUiThread { MsgUtil.err(e) }
            } finally {
                isCoinRequesting = false
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ArticleLineHolder {
        val view: View
        when (viewType) {
            -1 -> view = LayoutInflater.from(this.context).inflate(R.layout.cell_article_head, parent, false)
            -2 -> view = LayoutInflater.from(this.context).inflate(R.layout.cell_article_end, parent, false)
            OpusParagraph.TYPE_PIC, OpusParagraph.TYPE_DIVIDER -> view =
                LayoutInflater.from(this.context).inflate(R.layout.cell_article_image, parent, false)
            OpusParagraph.TYPE_ARTICLE -> view =
                LayoutInflater.from(this.context).inflate(R.layout.cell_article_list, parent, false)
            OpusParagraph.TYPE_VIDEO -> view =
                LayoutInflater.from(this.context).inflate(R.layout.cell_dynamic_video, parent, false)
            OpusParagraph.TYPE_DYNAMIC -> view =
                LayoutInflater.from(this.context).inflate(R.layout.cell_dynamic_child, parent, false)
            OpusParagraph.TYPE_LINK_CARD -> view =
                LayoutInflater.from(this.context).inflate(R.layout.cell_dynamic_vote, parent, false)
            // 非投票链接卡没有卡片布局可用，降级成一行「[卡片] 标题」文字（见 getItemViewType 的重映射）
            OpusParagraph.TYPE_LINK_CARD_TEXT -> view =
                LayoutInflater.from(this.context).inflate(R.layout.cell_article_linkcard, parent, false)
            OpusParagraph.TYPE_CODE -> view =
                LayoutInflater.from(this.context).inflate(R.layout.cell_article_code, parent, false)
            else ->
                view = LayoutInflater.from(this.context).inflate(R.layout.cell_article_textview, parent, false)
        }
        return ArticleLineHolder(view)
    }

    @SuppressLint("SetTextI18n")
    override fun onBindViewHolder(holder: ArticleLineHolder, position: Int) {
        if (position < 0)
            return
        val viewType = getItemViewType(position)
        val paras = paragraphs
        val parasSize = paras?.size ?: 0
        // 仅正文段落（非 head/end）需要做越界检查；head(-1)/end(-2) 必须放行，
        // 否则 end 的 position=paragraphs.size+1 会被误判越界而跳过，导致底部信息无法渲染
        if (viewType != -1 && viewType != -2 && (position - 1 < 0 || position - 1 >= parasSize))
            return
        val realPosition = position - 1

        when (viewType) {
            OpusParagraph.TYPE_PIC, OpusParagraph.TYPE_DIVIDER -> {
                if (paras == null || realPosition < 0 || realPosition >= parasSize)
                    return
                val imageView = holder.itemView.findViewById<ImageFilterView>(R.id.imageView)
                val imageCount = holder.itemView.findViewById<TextView>(R.id.imageCount)

                if (paras!![realPosition].content is Array<*>) {
                    val urls = paras[realPosition].content as Array<*>
                    val length = urls.size
                    if (length > 0 && urls[0] != null) {
                        val imageUrl = GlideUtil.url_hq(urls[0] as String)
                        if (imageUrl != holder.lastImageUrl) {
                            holder.lastImageUrl = imageUrl
                            GlideUtil.with(imageView).asDrawable().load(imageUrl)
                                .apply(GlideUtil.thumbOptions(imageView))
                                .apply(GlideUtil.withPlaceholder(imageView.context, R.mipmap.placeholder))
                                .transition(GlideUtil.getTransitionOptions())
                                .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                                .into(imageView)
                        }

                        imageView.setOnClickListener {
                            val intent = Intent()
                            intent.setClass(context, ImageViewerActivity::class.java)
                            intent.putExtra("imageList", ArrayList(Arrays.asList(*urls)))
                            context.startActivity(intent)
                        }

                        if (length > 1)
                            imageCount.text = String.format(Locale.CHINA, UiText.of("共%d张图片"), length)
                    }
                }
            }

            -1 -> {
                val title = holder.itemView.findViewById<TextView>(R.id.text_title)
                val topImage = holder.itemView.findViewById<ImageView>(R.id.topImage)
                val topCount = holder.itemView.findViewById<TextView>(R.id.topCount)
                val upIcon = holder.itemView.findViewById<ImageView>(R.id.upInfo_Icon)
                val upName = holder.itemView.findViewById<TextView>(R.id.upInfo_Name)
                val upCard = holder.itemView.findViewById<MaterialCardView>(R.id.upInfo)

                if (!TextUtils.isEmpty(article.title)) {
                    title.visibility = View.VISIBLE
                    title.text = article.title
                    StringUtil.setCopy(title)
                } else
                    title.visibility = View.GONE

                if (!TextUtils.isEmpty(article.cover)) {
                    val coverUrl = GlideUtil.url_hq(article.cover)
                    if (coverUrl != holder.lastTopImageUrl) {
                        holder.lastTopImageUrl = coverUrl
                        GlideUtil.with(topImage).asDrawable().load(coverUrl)
                            .apply(GlideUtil.thumbOptions(topImage))
                            .apply(GlideUtil.withPlaceholder(topImage.context, R.mipmap.placeholder))
                            .transition(GlideUtil.getTransitionOptions())
                            .apply(RequestOptions.bitmapTransform(RoundedCorners(ToolsUtil.dp2px(4f))))
                            .format(DecodeFormat.PREFER_RGB_565)
                            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                            .into(topImage)
                    }
                    topCount.visibility = View.GONE
                } else if (article.topImages != null && article.topImages!!.size > 0) {
                    val firstImageUrl = GlideUtil.url_hq(article.topImages!![0])
                    if (firstImageUrl != holder.lastTopImageUrl) {
                        holder.lastTopImageUrl = firstImageUrl
                        GlideUtil.with(topImage).asDrawable().load(firstImageUrl)
                            .apply(GlideUtil.thumbOptions(topImage))
                            .apply(GlideUtil.withPlaceholder(topImage.context, R.mipmap.placeholder))
                            .transition(GlideUtil.getTransitionOptions())
                            .apply(RequestOptions.bitmapTransform(RoundedCorners(ToolsUtil.dp2px(4f))))
                            .format(DecodeFormat.PREFER_RGB_565)
                            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                            .into(topImage)
                    }
                    topImage.setOnClickListener {
                        val intent = Intent()
                        intent.setClass(context, ImageViewerActivity::class.java)
                        intent.putExtra("imageList", article.topImages)
                        context.startActivity(intent)
                    }
                    if (article.topImages!!.size > 1) {
                        topCount.text = String.format(Locale.CHINA, UiText.of("共%d张图片"), article.topImages!!.size)
                        topCount.visibility = View.VISIBLE
                    } else
                        topCount.visibility = View.GONE
                } else
                    holder.itemView.findViewById<View>(R.id.topImageLayout).visibility = View.GONE

                // 防御：upInfo / avatar / name 可能为 null（抓取残缺），避免 NPE 阻止整个列表渲染
                val upInfo = article.upInfo
                upName.text = upInfo?.name ?: ""
                val avatarUrl = upInfo?.avatar?.let { GlideUtil.url(it) } ?: ""
                if (avatarUrl != holder.lastAvatarUrl) {
                    holder.lastAvatarUrl = avatarUrl
                    GlideUtil.with(upIcon).asDrawable().load(avatarUrl)
                        .apply(GlideUtil.thumbOptionsCover(upIcon))
                        .apply(GlideUtil.withPlaceholder(upIcon.context, R.mipmap.akari))
                        .transition(GlideUtil.getTransitionOptions())
                        .apply(RequestOptions.circleCropTransform())
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .into(upIcon)
                }
                upCard.setOnClickListener {
                    BiliTerminal.jumpToUser(context, upInfo?.mid ?: 0L)
                }

            }

            -2 -> {
                val viewCount = holder.itemView.findViewById<TextView>(R.id.viewCount)
                val timeText = holder.itemView.findViewById<TextView>(R.id.timeText)
                val cvidText = holder.itemView.findViewById<TextView>(R.id.cvidText)
                val viewIcon = holder.itemView.findViewById<ImageView>(R.id.viewIcon)
                val timeIcon = holder.itemView.findViewById<ImageView>(R.id.timeIcon)
                val cvidIcon = holder.itemView.findViewById<ImageView>(R.id.cvidIcon)

                // cv号、字数、阅读数、日期：默认按文章展示（动态内容末尾再统一隐藏）
                cvidText.text = "cv" + article.id + (if (article.wordCount > 0) " | " + article.wordCount + UiText.of("字") else "")
                StringUtil.setCopy(cvidText, "cv" + article.id)
                viewCount.text = StringUtil.toWan(article.stats.view.toLong()) + UiText.of("阅读")
                timeText.text = article.pubTime

                val like = holder.itemView.findViewById<ImageButton>(R.id.btn_like)
                val coin = holder.itemView.findViewById<ImageButton>(R.id.btn_coin)
                val likeLabel = holder.itemView.findViewById<TextView>(R.id.like_label)
                val coinLabel = holder.itemView.findViewById<TextView>(R.id.coin_label)
                val favLabel = holder.itemView.findViewById<TextView>(R.id.fav_label)
                val fav = holder.itemView.findViewById<ImageButton>(R.id.btn_fav)
                // 反馈 #112：文章/动态末尾用的是同款动作卡片（cell_article_end），必须跟详情页
                // 那个开关一起走，否则会出现「视频页关掉描边、文章页还留一圈粉边」的不一致。
                val likeCoinFavCard = holder.itemView.findViewById<MaterialCardView>(R.id.like_coin_fav)
                if (!DetailEntryPrefs.isLikeCardRingEnabled()) likeCoinFavCard.strokeWidth = 0

                likeLabel.text = StringUtil.toWan(article.stats.like.toLong())
                coinLabel.text = StringUtil.toWan(article.stats.coin.toLong())
                favLabel.text = StringUtil.toWan(article.stats.favorite.toLong())
                ThemeTint.setToggleIcon(like, article.stats.liked, R.drawable.icon_like_1, R.drawable.icon_like_0)
                ThemeTint.setToggleIcon(coin, article.stats.coined > 0, R.drawable.icon_coin_1, R.drawable.icon_coin_0)
                ThemeTint.setToggleIcon(fav, article.stats.favoured, R.drawable.icon_fav_1, R.drawable.icon_fav_0)

                val likeLayout = holder.itemView.findViewById<View>(R.id.layout_like)
                likeLayout.visibility =
                    if (article.stats.like_disabled) View.GONE else View.VISIBLE
                holder.itemView.findViewById<View>(R.id.layout_coin).visibility =
                    if (article.stats.coin_disabled) View.GONE else View.VISIBLE
                holder.itemView.findViewById<View>(R.id.layout_fav).visibility =
                    if (article.stats.fav_disabled) View.GONE else View.VISIBLE

                // 点赞的热区挂在整格 layout_like 上（与视频详情页一致）：ImageButton 构造时自己
                // setClickable(true)，ACTION_DOWN 就把事件吃掉，监听留在图标上时点旁边的数字没反应。
                // 所以让图标不再吞点击、也不再占焦点（否则会留下一个点了没动作的焦点）。
                like.isClickable = false
                like.isFocusable = false
                likeLayout.setOnClickListener {
                    android.util.Log.e("debug-底部", "点击点赞: commentType=${article.commentType} id=${article.id} liked=${article.stats.liked} mid=${SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)}")
                    CenterThreadPool.run {
                        try {
                            if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) == 0L) {
                                context.runOnUiThread { MsgUtil.showMsg(ApiErrorText.loginRequired()) }
                                return@run
                            }
                            // 文章（评论类型 12）用专栏点赞接口，动态用 Opus 点赞接口
                            val result = if (article.commentType == 12)
                                ArticleApi.like(article.id, !article.stats.liked)
                            else
                                OpusApi.likeOpus(article.id, !article.stats.liked)
                            android.util.Log.e("debug-底部", "点赞接口返回: $result")
                            if (result == 0) {
                                article.stats.liked = !article.stats.liked
                                context.runOnUiThread {
                                    MsgUtil.showMsg((if (article.stats.liked) UiText.of("点赞成功") else UiText.of("取消成功")))

                                    if (article.stats.liked)
                                        likeLabel.text = StringUtil.toWan((++article.stats.like).toLong())
                                    else
                                        likeLabel.text = StringUtil.toWan((--article.stats.like).toLong())
                                    ThemeTint.setToggleIcon(like, article.stats.liked, R.drawable.icon_like_1, R.drawable.icon_like_0)
                                }
                            } else {
                                context.runOnUiThread {
                                    // 失败提示与视频详情页同一套特判（-403 风控 / 65006 已经点过）。
                                    var msg = ApiErrorText.opFailedWithDetail(result)
                                    when (result) {
                                        -403 -> msg = context.getString(R.string.uitext_videoinfofragment_019)
                                        65006 -> {
                                            msg = context.getString(R.string.uitext_videoinfofragment_017)
                                            article.stats.liked = true
                                            ThemeTint.setActiveIcon(like, R.drawable.icon_like_1)
                                        }
                                    }
                                    MsgUtil.showMsg(msg)
                                }
                            }
                        } catch (e: Exception) {
                            context.runOnUiThread { MsgUtil.err(e) }
                        }
                    }
                }

                coin.setOnClickListener {
                    // 先选数量再投（反馈 #308），与视频详情页同一套口径。
                    showCoinAmountDialog(coin, coinLabel)
                }

                fav.setOnClickListener {
                    android.util.Log.e("debug-底部", "点击收藏: id=${article.id} favoured=${article.stats.favoured} mid=${SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)}")
                    CenterThreadPool.run {
                        try {
                            if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) == 0L) {
                                context.runOnUiThread { MsgUtil.showMsg(ApiErrorText.loginRequired()) }
                                return@run
                            }
                            // 专栏（comment_type=12）走专栏收藏接口；动态的 id 不是 cvid，
                            // 走社区通用动作接口（biz=2，3=收藏 / 4=取消），否则必定「收藏失败」（反馈 #348）
                            val favResult = if (article.stats.favoured) {
                                if (article.commentType == 12) ArticleApi.delFavorite(article.id)
                                else OpusApi.favoriteOpus(article.id, false)
                            } else {
                                if (article.commentType == 12) ArticleApi.favorite(article.id)
                                else OpusApi.favoriteOpus(article.id, true)
                            }
                            android.util.Log.e("debug-底部", "收藏接口返回: $favResult")
                            if (article.stats.favoured) {
                                if (favResult == 0) {
                                    article.stats.favoured = false
                                    article.stats.favorite--
                                    context.runOnUiThread {
                                        ThemeTint.setInactiveIcon(fav, R.drawable.icon_fav_0)
                                        favLabel.text = StringUtil.toWan(article.stats.favorite.toLong())
                                        MsgUtil.showMsg(UiText.of("已取消收藏~"))
                                    }
                                } else {
                                    context.runOnUiThread { MsgUtil.showMsg(UiText.of("取消收藏失败")) }
                                }
                            } else {
                                if (favResult == 0) {
                                    article.stats.favoured = true
                                    article.stats.favorite++
                                    context.runOnUiThread {
                                        ThemeTint.setActiveIcon(fav, R.drawable.icon_fav_1)
                                        favLabel.text = StringUtil.toWan(article.stats.favorite.toLong())
                                        MsgUtil.showMsg(UiText.of("收藏成功~"))
                                    }
                                } else {
                                    context.runOnUiThread { MsgUtil.showMsg(UiText.of("收藏失败")) }
                                }
                            }
                        } catch (e: Exception) {
                            context.runOnUiThread { MsgUtil.err(e) }
                        }
                    }
                }

                // 动态内容隐藏 cv号与阅读数
                if (article.type == Opus.TYPE_DYNAMIC) {
                    viewIcon.visibility = View.GONE
                    viewCount.visibility = View.GONE
                    cvidIcon.visibility = View.GONE
                    cvidText.visibility = View.GONE
                }

                // 正文末尾的扩展入口：公开构建里恒为 false，容器保持隐藏、不占高度
                // 按 id 区间认动态（图文动态 > 1 亿，专栏 cv 更小）：getOpus 对两种载体都标 TYPE_DYNAMIC，
                // 只看 type 会把专栏也当成动态去探测。
                val optionalFooter = holder.itemView.findViewById<ViewGroup>(R.id.optionalFooter)
                if (optionalFooter != null) {
                    optionalFooter.removeAllViews()
                    // 标题用这条动态自己的：详情页里按 id 反查视图会命中别的片段的标题
                    val footerAttached = article.id > 100000000L &&
                        OptionalFeatures.attachDynamicDetailFooter(
                            optionalFooter, article.id.toString(), article.title
                        )
                    optionalFooter.visibility = if (footerAttached) View.VISIBLE else View.GONE
                }
            }

            OpusParagraph.TYPE_VIDEO -> {
            }

            OpusParagraph.TYPE_ARTICLE -> {
            }

            OpusParagraph.TYPE_LINK_CARD -> {
                if (paras != null && realPosition >= 0 && realPosition < parasSize) {
                    val voteId = paras[realPosition].voteId
                    if (voteId != 0L) {
                        val titleView = holder.itemView.findViewById<TextView>(R.id.vote_title)
                        val joinView = holder.itemView.findViewById<TextView>(R.id.vote_join_num)
                        val statusView = holder.itemView.findViewById<TextView>(R.id.vote_status)
                        titleView?.text = UiText.of("投票")
                        joinView?.text = ""
                        statusView?.text = UiText.of("点击参与")
                        // 异步拉取投票标题
                        CenterThreadPool.run {
                            try {
                                val info = VoteApi.getVoteInfo(voteId)
                                if (info != null) {
                                    context.runOnUiThread {
                                        titleView?.text = if (info.title.isNotEmpty()) info.title else UiText.of("投票")
                                        joinView?.text = "${info.join_num}人参与"
                                        statusView?.text = if (info.isExpired()) UiText.of("已结束") else UiText.of("投票")
                                    }
                                }
                            } catch (e: Exception) {
                                // 忽略，保留占位
                            }
                        }
                        holder.itemView.findViewById<View>(R.id.voteCardView)?.setOnClickListener {
                            val intent = Intent()
                            intent.setClass(context, VoteInfoActivity::class.java)
                            intent.putExtra(VoteInfoActivity.EXTRA_VOTE_ID, voteId)
                            context.startActivity(intent)
                        }
                    } else {
                        // 非投票卡片由 getItemViewType 重映射到 TYPE_LINK_CARD_TEXT，正常走不到这里；
                        // 真走到了也只把标题写进卡片标题位，绝不再整块 GONE（以前正文中间会凭空少一块）
                        holder.itemView.findViewById<TextView>(R.id.vote_title)?.text =
                            paras[realPosition].content as? CharSequence ?: ""
                        holder.itemView.findViewById<View>(R.id.voteCardView)?.setOnClickListener(null)
                    }
                }
            }

            OpusParagraph.TYPE_CODE -> {
                if (paras != null && realPosition >= 0 && realPosition < parasSize) {
                    val content = paras[realPosition].content
                    if (content is CharSequence) {
                        val codeText = holder.itemView.findViewById<TextView>(R.id.codeText)
                        // 代码正文前后常有空行，去掉再显示，省掉手表上一整行空白
                        codeText?.text = content.toString().trim('\n', '\r')
                        StringUtil.setCopy(codeText)
                    }
                }
            }

            OpusParagraph.TYPE_LINK_CARD_TEXT -> {
                if (paras != null && realPosition >= 0 && realPosition < parasSize) {
                    val paragraph = paras[realPosition]
                    val textView = holder.itemView.findViewById<TextView>(R.id.textView)
                    val cardContainer = holder.itemView.findViewById<ViewGroup>(R.id.linkCardContainer)
                    // ViewHolder 会被复用：先清掉上一条挂进来的卡片，再问扩展实现认不认识这一张
                    cardContainer?.removeAllViews()
                    val cardRendered = cardContainer != null && OptionalFeatures.attachOpusLinkCard(
                        cardContainer, article.id.toString(), paragraph.linkCardJson
                    )
                    // 扩展实现画出了真卡片，那一行占位文字就不必再显示
                    textView?.visibility = if (cardRendered) View.GONE else View.VISIBLE
                    if (!cardRendered) {
                        val title = paragraph.linkTitle
                        textView?.text =
                            if (title.isNullOrEmpty()) context.getString(R.string.uitext_opuscontentadapter_013)
                            else context.getString(R.string.uitext_opuscontentadapter_014, title)
                        StringUtil.setCopy(textView)
                        // 有跳转地址就点开网页（卡片本身没有可点区域，只能靠这一行当入口）
                        val url = paragraph.linkUrl
                        if (url.isNullOrEmpty()) {
                            textView?.setOnClickListener(null)
                            textView?.isClickable = false
                        } else {
                            textView?.isClickable = true
                            textView?.setOnClickListener { view ->
                                try {
                                    view.context.startActivity(
                                        Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                                    )
                                } catch (e: Exception) {
                                    MsgUtil.showMsg(context.getString(R.string.uitext_opuscontentadapter_015))
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                if (paras != null && realPosition >= 0 && realPosition < parasSize && paras[realPosition].content != null) {
                    val textView = holder.itemView.findViewById<TextView>(R.id.textView)
                    val paragraph = paras[realPosition]
                    if (paragraph.content is CharSequence) {
                        val display = if (paragraph.type == OpusParagraph.TYPE_LIST)
                            withListIndent(paragraph.content as CharSequence, paragraph.listLevel)
                        else paragraph.content as CharSequence
                        textView.text = display
                        EmoteAnimBinder.bind(textView)
                        StringUtil.setCopy(textView)
                        StringUtil.setLink(textView)
                    }
                }
            }
        }
    }

    /**
     * 给列表项挂悬挂缩进：层级越深缩进越多，换行后的行再比首行深一级。
     *
     * 以前整张列表挤在同一个 TextView 里、用换行分行，换行后直接回到屏幕最左边，
     * 几项连成一片；现在每项一个段落（OpusParagraph.expandListParagraphs），
     * 靠这里还原「符号挂左边、正文对齐」的层次。
     */
    private fun withListIndent(content: CharSequence, level: Int): CharSequence {
        val builder = SpannableStringBuilder(content)
        val safeLevel = if (level < 0) 0 else level
        builder.setSpan(
            LeadingMarginSpan.Standard(
                ToolsUtil.dp2px(12f * safeLevel),
                ToolsUtil.dp2px(12f * (safeLevel + 1))
            ),
            0, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        return builder
    }

    override fun getItemCount(): Int {
        if (paragraphs == null)
            return 2
        return paragraphs.size + 2
    }

    override fun onViewRecycled(holder: ArticleLineHolder) {
        holder.lastTopImageUrl = null
        holder.lastAvatarUrl = null
        holder.lastImageUrl = null
        super.onViewRecycled(holder)
    }

    override fun getItemViewType(position: Int): Int {
        if (paragraphs == null)
            return -1
        if (position == 0)
            return -1
        else if (position == paragraphs.size + 1)
            return -2
        else {
            val realPosition = position - 1
            if (realPosition >= 0 && realPosition < paragraphs.size) {
                val paragraph = paragraphs[realPosition]
                // 非投票的链接卡没有卡片布局（cell_dynamic_vote 是投票样式），重映射到文字形态，
                // 否则适配器只能把它整块 GONE，正文中间凭空少一块
                if (paragraph.type == OpusParagraph.TYPE_LINK_CARD && paragraph.voteId == 0L)
                    return OpusParagraph.TYPE_LINK_CARD_TEXT
                return paragraph.type
            }
            return -1
        }
    }

    class ArticleLineHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        var lastTopImageUrl: String? = null
        var lastAvatarUrl: String? = null
        var lastImageUrl: String? = null
    }
}
