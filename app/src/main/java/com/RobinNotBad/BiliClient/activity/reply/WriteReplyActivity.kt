package com.RobinNotBad.BiliClient.activity.reply

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.util.Pair
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImagePickerActivity
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.api.ApiErrorText
import com.RobinNotBad.BiliClient.api.EmoteApi
import com.RobinNotBad.BiliClient.api.ImageApi
import com.RobinNotBad.BiliClient.api.PrivateMsgApi
import com.RobinNotBad.BiliClient.api.ReplyApi
import com.RobinNotBad.BiliClient.event.ReplyEvent
import com.RobinNotBad.BiliClient.model.PrivateMessage
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.SplashTextPolicy
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.view.ComposeInputTools
import com.google.android.material.card.MaterialCardView
import org.greenrobot.eventbus.EventBus
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale

class WriteReplyActivity : BaseActivity() {

    companion object {
        private val msgMap = mapOf(
            -101 to ApiErrorText.loginRequired(),
            -102 to UiText.of("账号被封禁！"),
            -509 to UiText.of("请求过于频繁！"),
            12015 to UiText.of("需要评论验证码...？"),
            12016 to UiText.of("包含敏感内容！"),
            12025 to UiText.of("字数过多啦QAQ"),
            12035 to UiText.of("被拉黑了..."),
            12051 to UiText.of("重复评论，请勿刷屏！"),
            // 评论区关闭的两种原因：当前视频评论功能关闭（12002）与 UP 主主动关闭（12061）
            12002 to UiText.of("当前视频的评论功能已关闭"),
            12061 to UiText.of("UP主已关闭评论区"),
            // 12066 是服务端对带图评论的拒绝码，本地快照与上游 collector 都没有收录
            //（上游 action.md 该表末尾写「其他错误码有待补充」），此处只保证不再显示裸数字
            12066 to UiText.of("图片信息异常，请重新选图后再试")
        )

        // 单张图片的绝对上限，超过就不传了（手表上传大文件基本必失败，还容易 OOM）
        private const val MAX_IMAGE_SIZE = 25L * 1024 * 1024
        // GIF 不能重新编码，只能原样透传，所以额外给一个更小的上限，避免动图把上传拖垮
        private const val GIF_MAX_SIZE = 20L * 1024 * 1024
        // PNG 原样透传的上限；超过这个体积还是压成 JPEG，否则上传体验会崩
        private const val PNG_MAX_SIZE = 8L * 1024 * 1024
        // 压缩时的最长边上限，避免手表直接解码原图就 OOM
        private const val MAX_COMPRESS_EDGE = 2048

        /**
         * 私信模式的接收方 uid。
         *
         * 写私信和写评论的界面、表情、选图、发送流程几乎一样，所以共用这一个页面：
         * 带了这个 extra（> 0）就是「写私信」，否则照旧是写评论。
         */
        const val EXTRA_PRIVATE_UID = "private_uid"

        /**
         * 反馈的「追加说明」模式：带上这条 extra 就是给反馈补充说明，不再当评论区用。
         *
         * 为什么复用这个页面（26.12.05 用户点名）：追加说明原来是一个 TerminalDialog 输入框，
         * 既不能换行、也不能选图，跟评论区的发送体验差一截。这里只把页面当**编辑器**用：
         * 文字与选好的图原样回传给调用方，提交仍由发出方页面自己做（见 RESULT_NOTE_TEXT / IMAGES）。
         */
        const val EXTRA_FEEDBACK_ID = "feedback_id"

        /** 允许在追加说明里选图。由调用方按服务端开关决定，关着时整块图入口不露出。 */
        const val EXTRA_ALLOW_IMAGES = "allow_images"

        /** 预填正文（发送失败后重开时用，别让用户白打一遍）。 */
        const val EXTRA_INITIAL_TEXT = "initial_text"

        /** 精选/筛选评论时输入框要显示的提示（主楼首页响应里的 root_input_text）。 */
        const val EXTRA_INPUT_HINT = "input_hint"

        /** 预选图，uri 字符串数组（同上）。 */
        const val EXTRA_INITIAL_IMAGES = "initial_images"

        /** 正文长度上限，0 表示不限。 */
        const val EXTRA_MAX_LENGTH = "max_length"

        /** 回传模式允许选图的最大张数。 */
        const val EXTRA_NOTE_MAX_IMAGES = "note_max_images"
        const val EXTRA_NOTE_TITLE = "note_title"
        const val EXTRA_NOTE_HINT = "note_hint"
        const val EXTRA_NOTE_EMPTY_MSG = "note_empty_msg"
        const val EXTRA_NOTE_IMAGE_LIMIT_MSG = "note_image_limit_msg"
        const val EXTRA_NOTE_IMAGE_COUNT_FMT = "note_image_count_fmt"
        const val EXTRA_NOTE_REMOVE_TITLE = "note_remove_title"
        const val EXTRA_NOTE_REMOVE_BODY = "note_remove_body"

        /** 回传的正文。 */
        const val RESULT_NOTE_TEXT = "note_text"

        /** 回传的图（uri 字符串数组），交给调用方自己压、自己传。 */
        const val RESULT_NOTE_IMAGES = "note_images"

        /**
         * 开屏文字编辑模式（反馈 #471）：带这条 extra 就是「设置 → 开屏文字」的编辑器。
         *
         * 为什么复用写评论页：手表输入法把回车当「完成」，正文里根本敲不出换行，而设置页的
         * 行内输入框更不行；这个页面已经有「换行」卡、多行编辑框和发送按钮，等于现成的编辑器。
         * 这个模式**不发任何请求**（也不需要登录态），只把文字写进
         * [SettingsKeys.SPLASH_TEXT]，所以登录闸门要给它让路。
         */
        const val EXTRA_SPLASH_TEXT = "edit_splash_text"

        /**
         * 判断当前编辑模式是否需要 B 站登录态。
         */
        internal fun requiresLogin(isSplashText: Boolean, feedbackId: Int): Boolean =
            !isSplashText && feedbackId <= 0
    }

    private lateinit var editText: EditText
    private lateinit var imageText: TextView

    /** 私信模式的接收方 uid；0 表示这个页面是写评论。 */
    private var privateUid: Long = 0L

    private val isPrivateMsg: Boolean
        get() = privateUid > 0L

    /** 通用编辑回传模式标识；>0 表示走纯编辑回传（不发 B 站评论）。 */
    private var feedbackId: Int = 0

    /** 编辑回传模式允许选图。 */
    private var allowNoteImages: Boolean = false
    private var noteMaxImages: Int = 3
    private var noteEmptyMsg: String = ""
    private var noteImageLimitMsg: String = ""
    private var noteImageCountFmt: String = "%1\$d/%2\$d"
    private var noteRemoveTitle: String = ""
    private var noteRemoveBody: String = ""

    private val isFeedbackNote: Boolean
        get() = feedbackId > 0

    /** 编辑回传模式选好的图 uri。 */
    private val noteImages = ArrayList<String>()

    /** 开屏文字编辑模式（反馈 #471）。登录闸门要按它决定放不放行，所以必须在闸门之前读出来。 */
    private var isSplashText: Boolean = false

    private val emoteLauncher: ActivityResultLauncher<Intent> =
        ComposeInputTools.registerEmoteLauncher(this) { editText }

    private val imageList = ArrayList<String>()
    private val uploadDataList = ArrayList<ReplyApi.UploadImageData>()

    private val noteImageLauncher: ActivityResultLauncher<Intent> = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null && data.data != null) {
            if (noteImages.size >= noteMaxImages) {
                MsgUtil.showMsg(noteImageLimitMsg.ifBlank { "最多只能选 $noteMaxImages 张图" })
                return@registerForActivityResult
            }
            noteImages.add(data.data!!.toString())
            renderNoteImages()
        }
    }

    private val imageLauncher: ActivityResultLauncher<Intent> = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val code = result.resultCode
        val data = result.data
        if (code == RESULT_OK && data != null && data.data != null) {
            // 私信一条消息只能带一张图：再选一张是**替换**，所以私信不按上限拦截——
            // 弹一句「只能发一张」再把刚选的图丢掉，等于让人多点一次才能换图；评论才按 9 张拦
            if (!isPrivateMsg && imageList.size >= ImageApi.MAX_IMAGE_COUNT) {
                MsgUtil.showMsg(UiText.of("最多只能添加9张图片喵~"))
                return@registerForActivityResult
            }
            val uri = data.data!!
            // 私信一条消息只能带一张图，且图片在点发送时才压才传（见 sendPrivate），
            // 所以这里只是把选中的图替换进来，不预上传
            if (isPrivateMsg) {
                imageList.clear()
                imageList.add(uri.toString())
                updateImageText()
            } else addImage(uri)
        }
    }

    /**
     * 发送闸门。点下发送的**那一刻**就置位，用来挡住「请求还没回来又点一次」——
     * 原来的 `sent` 是等请求返回后才置 true，等待期里连点会发出两条评论。
     * 在后台线程里读写，所以加 @Volatile。
     */
    @Volatile
    private var sending: Boolean = false

    /**
     * 仍在上传中的图片张数。
     *
     * 选完图 [imageList] 里立刻就有这张图了，但压缩 + 上传还在后台跑。它挡的是一个更隐蔽的问题：
     * 图还没传完就发送时，[buildPictures] 只能拼出已成功的那几张，评论会**少图发出且毫无提示**。
     * 读写在主线程（[addImage] 由选图回调调用、减一也回到主线程），所以不需要加锁。
     */
    private var pendingUploads: Int = 0

    private var dontKyPlease: Boolean = true

    @SuppressLint("SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_write_reply)

        val intent = intent
        // 开屏文字编辑（反馈 #471）与反馈追加说明（反馈 #729）都不需要 B 站登录态；
        // 这两个 extra 必须在登录闸门**之前**读，否则未登录用户点进去会被直接踢回上一页
        isSplashText = intent.getBooleanExtra(EXTRA_SPLASH_TEXT, false)
        feedbackId = intent.getIntExtra(EXTRA_FEEDBACK_ID, 0)

        if (requiresLogin(isSplashText, feedbackId) &&
            SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) == 0L
        ) {
            MsgUtil.showMsg(ApiErrorText.loginRequired())
            // 上面这个 finish 没有 return，onCreate 仍会跑完（历史行为，别在这里顺手改）
            finish()
        }
        val oid = intent.getLongExtra("oid", 0)
        val rpid = intent.getLongExtra("rpid", 0)
        val parent = intent.getLongExtra("parent", 0)
        val replyType = intent.getIntExtra("replyType", ReplyApi.REPLY_TYPE_VIDEO)
        val parentSender = intent.getStringExtra("parentSender")
        val parentSenderMid = intent.getLongExtra("parentSenderMid", 0L)
        val pos = intent.getIntExtra("pos", -1)
        privateUid = intent.getLongExtra(EXTRA_PRIVATE_UID, 0L)

        editText = findViewById(R.id.editText)
        imageText = findViewById(R.id.imageText)
        val send = findViewById<MaterialCardView>(R.id.send)

        // 开屏文字模式：换标题/提示/按钮文案，并把与开屏文字无关的卡片收起来。
        // 放在这里而不是 onCreate 末尾：后面那几段只会在评论/私信/追加说明里把卡片置 GONE，
        // 没有任何一处会把它们再置回 VISIBLE，所以先收起不会被覆盖。
        if (isSplashText) setupSplashTextMode()

        if (isPrivateMsg) {
            // 复用同一个页面：只换标题与输入提示，发送链路在 sendPrivate 里单独走
            findViewById<TextView>(R.id.pageName).setText(R.string.pagename_write_private)
            editText.hint = getString(R.string.hint_private_message)
        }

        if (isFeedbackNote) setupFeedbackNoteMode(intent)

        // 精选/筛选评论：评论页把主楼首页带回的输入提示传进来，直接作为输入框占位文案。
        // 只在写评论模式生效，不覆盖私信、追加说明、开屏文字的专用提示。
        val replyInputHint = intent.getStringExtra(EXTRA_INPUT_HINT)
        if (!isSplashText && !isFeedbackNote && !isPrivateMsg && !replyInputHint.isNullOrBlank()) {
            editText.hint = replyInputHint
        }

        // 公共输入辅助卡片组（换行 / 快捷短语 / 表情）：
        // 私信走 IM 表情集，评论走 reply 表情集；反馈追加说明不需要快捷短语与表情
        val emoteBusiness = if (isPrivateMsg) EmoteApi.BUSINESS_IM else EmoteApi.BUSINESS_REPLY
        ComposeInputTools.bind(
            activity = this,
            root = window.decorView,
            editText = editText,
            emoteBusiness = emoteBusiness,
            emoteLauncher = emoteLauncher,
            showQuickPhrase = !isFeedbackNote,
            showEmote = !isFeedbackNote
        )

        // 开屏文字模式不预填「回复 @某某」：这个页面在这里只是编辑器，没有任何被回复的对象
        if (!isSplashText && parentSender != null && parentSender.isNotEmpty()) {
            // 回复某人本来就该是一条真 @：正文形态与提交参数都由可选功能负责（见 onReplyCompose），
            // 公开构建里没有这套功能，就只留一句普通文字
            editText.setText("回复 @$parentSender :")
            editText.setSelection(editText.text.length)
            OptionalFeatures.onReplyCompose(this)
        }

        send.setOnClickListener {
            // 私信没有 pictures 参数、也不走评论接口，整条链路都在 sendPrivate 里
            if (isPrivateMsg) {
                sendPrivate()
                return@setOnClickListener
            }
            // 追加说明不进评论发送链路：收好内容回传，由详情页提交
            if (isFeedbackNote) {
                submitFeedbackNote()
                return@setOnClickListener
            }
            // 开屏文字：校验后直接落盘（这一页在这里只是本地编辑器，没有服务端可发）
            if (isSplashText) {
                submitSplashText()
                return@setOnClickListener
            }
            if (SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.cookie_refresh, true)) {
                if (sending) {
                    MsgUtil.showMsg(UiText.of("正在发送中"))
                    return@setOnClickListener
                }
                // 图还没传完就发送 = 评论少图且没有任何提示，必须在这里拦住
                if (!ReplyApi.canSendReply(pendingUploads)) {
                    MsgUtil.showMsg(ReplyApi.uploadPendingTip(pendingUploads))
                    return@setOnClickListener
                }
                sending = true
                CenterThreadPool.run {
                    try {
                        val text = editText.text.toString()
                        // 附加参数（例如 @ 提及）由可选功能按正文算出：公开构建里恒为空串
                        val extraParams = OptionalFeatures.replyMentionParams(this@WriteReplyActivity, text)
                        if (text.isEmpty() && imageList.isEmpty()) {
                            runOnUiThread { MsgUtil.showMsg(UiText.of("还没输入内容呢~")) }
                            return@run
                        }
                        if (checkKy(text) && dontKyPlease) {
                            MsgUtil.showDialog("保护措施……", getString(R.string.reply_dont_ky), 15)
                            dontKyPlease = false
                            return@run
                        }
                        // 进后台先给一次反馈：原先这段等待期界面毫无变化，点一下像没反应
                        runOnUiThread { MsgUtil.showMsg(UiText.of("正在发送…")) }
                        try {
                            val pictures = buildPictures()
                            val result = ReplyApi.sendReplyDetailed(
                                oid, rpid, parent, text, replyType, pictures, extraParams
                            )
                            val resultReply = result.reply

                            if (result.code == 0) {
                                // 反馈 #85：/x/v2/reply/add 可能在评论还没进公开列表（审核中 /
                                // 尚未同步）时就回 code=0。以前这里直接报「发送成功」并本地插一条，
                                // 用户一刷新评论区就发现评论没了，体验上就是「发不出去」。
                                // 所以一级评论发出后先回评论区核实；查不到就如实说「暂未确认」，
                                // 并且**不插入本地列表、不关页面**，让用户能稍后自己刷新确认。
                                val isRootComment = rpid == 0L && parent == 0L
                                if (isRootComment && result.rpid > 0
                                    && !ReplyApi.isReplyVisible(oid, result.rpid, replyType)
                                ) {
                                    runOnUiThread {
                                        MsgUtil.showMsgLong(
                                            UiText.of("评论已提交，但评论区暂时查不到（可能正在审核）。稍后刷新看看，先别重复发送")
                                        )
                                    }
                                    return@run
                                }
                                if (resultReply != null) {
                                    runOnUiThread { MsgUtil.showMsg(UiText.of("发送成功>w<")) }
                                    resultReply.forceDelete = true
                                    resultReply.pubTime = UiText.of("刚刚")
                                    synchronized(uploadDataList) {
                                        for (uploadData in uploadDataList) {
                                            resultReply.pictureList.add(uploadData.image_url)
                                        }
                                    }
                                    EventBus.getDefault().post(ReplyEvent(1, resultReply, pos, oid))
                                    finish()
                                } else {
                                    // 服务端成功但没回 reply：评论已经发出去了，别报「失败」让用户重发
                                    runOnUiThread { MsgUtil.showMsg(UiText.of("发送成功>w<")) }
                                    finish()
                                }
                            } else {
                                // 已知码用本地翻译；未收录的码（如 12066）把服务端原话带上，
                                // 不再只显示一个数字
                                val reason = msgMap[result.code]
                                    ?: result.message.ifEmpty { result.code.toString() }
                                runOnUiThread {
                                    MsgUtil.showMsg(UiText.of("评论发送失败：\n") + reason)
                                }
                            }
                        } catch (e: Exception) {
                            runOnUiThread { MsgUtil.err(e) }
                        }
                    } finally {
                        // 成功、失败、还是上面几个提前 return，都要把闸门松开，
                        // 否则用户在这条评论之后再想发就永远被挡
                        sending = false
                    }
                }
            } else
                TerminalDialog.alert(this, getString(R.string.text_cannot_send), getString(R.string.msg_cookie_refresh_failed)).show()
        }

        // 私信没有「评论 @」这回事；公开构建里也没有这套功能，两种情况都不露这张卡
        val atEntry = findViewById<android.view.View>(R.id.at)
        if (isPrivateMsg || !OptionalFeatures.replyMentionAvailable()) {
            atEntry.visibility = android.view.View.GONE
        } else atEntry.setOnClickListener { OptionalFeatures.pickReplyMention(this, editText) }
        // 反馈里没有可 @ 的对象，一起收起来
        if (isFeedbackNote) atEntry.visibility = android.view.View.GONE

        // 图片评论只对「一级评论」开放：B 站的楼中楼回复（root/parent 非 0）不支持 pictures 参数，
        // 传了也会被服务端忽略。早先这里的图片入口对楼中楼同样显示，用户选图、等压缩上传、
        // 发出去却没有图，白等一场还以为是发送失败。所以按 rpid/parent 判一级评论，
        // 不是一级评论就把入口整个收起来（imageText 一并隐藏，否则会留一个孤零零的「图片」）。
        // 私信不受这条限制——私信接口本来就带图，只是上限一张。
        val isRootCommentBox = rpid == 0L && parent == 0L
        val imageEntry = findViewById<android.view.View>(R.id.image)
        if (isFeedbackNote) {
            // 追加说明的图不在这里上传：只挑好存着，由详情页统一压缩上传（那里的重试链路是现成的）。
            // 服务端开关关着就整块不露出入口 —— 入口在、点了却传不上去是最糟的体验
            if (!allowNoteImages) {
                imageEntry.visibility = android.view.View.GONE
                imageText.visibility = android.view.View.GONE
            } else imageEntry.setOnClickListener {
                if (noteImages.size >= noteMaxImages) {
                    MsgUtil.showMsg(noteImageLimitMsg.ifBlank { "最多只能选 $noteMaxImages 张图" })
                } else noteImageLauncher.launch(ImagePickerActivity.intent(this))
            }
        } else if (!isPrivateMsg && !isRootCommentBox) {
            imageEntry.visibility = android.view.View.GONE
            imageText.visibility = android.view.View.GONE
        } else imageEntry.setOnClickListener {
            // 不再按大会员前置拦截：图片评论的权限由服务端判定，客户端拦只会把
            // 「服务端其实允许」的用户挡在门外（26.11.02 用户点名：发图不需要大会员）。
            // 真正被拒时服务端会回错误码，发送失败分支会把码/原话展示出来。
            // 私信一张图是「替换」，所以不做上限拦截；评论满 9 张才提示
            if (!isPrivateMsg && imageList.size >= ImageApi.MAX_IMAGE_COUNT) {
                MsgUtil.showMsg(UiText.of("最多只能添加9张图片喵~"))
            } else {
                // 内置选图页（反馈 #53），页内可退回系统选择器
                imageLauncher.launch(ImagePickerActivity.intent(this))
            }
        }
    }

    /**
     * 进入「开屏文字」编辑模式（反馈 #471）。
     *
     * 以前这一行是 [com.RobinNotBad.BiliClient.adapter.SettingsAdapter.InputHolder] 的行内输入框：
     * 手表输入法把回车当「完成」，敲不出换行；行内输入也没有「确定」这个动作，
     * 加上 [com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity] 的 onInputEffect
     * 根本没有 SPLASH_TEXT 分支，值只在行内活着、**从来没落盘**。
     * 现在改成「点一行 → 进这一页编辑 → 确定」：换行卡、多行编辑、校验、落盘都在这里。
     */
    private fun setupSplashTextMode() {
        findViewById<TextView>(R.id.pageName).setText(R.string.pagename_splash_text)
        editText.hint = getString(R.string.hint_splash_text)
        findViewById<TextView>(R.id.sendText).setText(R.string.btn_confirm_splash)

        // 过滤器的上限比真规则松一档：换行符不占「字」，若卡在 48，
        // 「两行各 24 字」会被提前截掉一个字。真正的判定在 submitSplashText（SplashTextPolicy.validate）。
        editText.filters = arrayOf(
            InputFilter.LengthFilter(SplashTextPolicy.MAX_LENGTH + SplashTextPolicy.MAX_LINES)
        )

        // 预填当前值（没存过就是默认文案），光标放到末尾，接着往下写
        editText.setText(
            SharedPreferencesUtil.getString(
                SettingsKeys.SPLASH_TEXT,
                getString(R.string.setting_splash_text_default)
            )
        )
        editText.setSelection(editText.text.length)

        // 表情 / @ / 图片与开屏文字无关，整块收起（留一个点了没反应的入口比没有更糟）。
        // 「换行」卡保留：这里正是靠它打换行的唯一入口
        for (id in intArrayOf(R.id.emote, R.id.at, R.id.image)) {
            findViewById<android.view.View>(id).visibility = android.view.View.GONE
        }
        imageText.visibility = android.view.View.GONE
        findViewById<android.view.View>(R.id.note_image_row).visibility = android.view.View.GONE
    }

    /**
     * 校验并落盘开屏文字，然后关页（反馈 #471）。
     *
     * 清空 + 确定 = 恢复默认：手表上想把自定义文案去掉，唯一自然的动作就是把字删光，
     * 所以空输入按「恢复默认」处理，而不是拒绝并留一句「不能为空」。
     * 超出上限时**不关页面**，让用户就地删字——关掉再重进等于把刚打的字丢掉。
     */
    private fun submitSplashText() {
        val text = SplashTextPolicy.normalize(editText.text.toString())
        if (text.isBlank()) {
            SharedPreferencesUtil.putStringSync(
                SettingsKeys.SPLASH_TEXT,
                getString(R.string.setting_splash_text_default)
            )
            MsgUtil.showMsg(getString(R.string.msg_splash_text_reset))
            setResult(RESULT_OK)
            finish()
            return
        }
        when (SplashTextPolicy.validate(text)) {
            SplashTextPolicy.Reason.TOO_LONG -> {
                MsgUtil.showMsg(getString(R.string.msg_splash_text_too_long))
                return
            }
            SplashTextPolicy.Reason.TOO_MANY_LINES -> {
                MsgUtil.showMsg(getString(R.string.msg_splash_text_too_many_lines))
                return
            }
            null -> Unit
        }
        SharedPreferencesUtil.putStringSync(SettingsKeys.SPLASH_TEXT, text)
        setResult(RESULT_OK)
        finish()
    }

    private fun setupFeedbackNoteMode(intent: Intent) {
        intent.getStringExtra(EXTRA_NOTE_TITLE)?.takeIf { it.isNotBlank() }?.let {
            findViewById<TextView>(R.id.pageName).text = it
        }
        intent.getStringExtra(EXTRA_NOTE_HINT)?.takeIf { it.isNotBlank() }?.let {
            editText.hint = it
        }
        allowNoteImages = intent.getBooleanExtra(EXTRA_ALLOW_IMAGES, false)
        noteMaxImages = intent.getIntExtra(EXTRA_NOTE_MAX_IMAGES, 3).coerceAtLeast(1)
        noteEmptyMsg = intent.getStringExtra(EXTRA_NOTE_EMPTY_MSG).orEmpty()
        noteImageLimitMsg = intent.getStringExtra(EXTRA_NOTE_IMAGE_LIMIT_MSG).orEmpty()
        noteImageCountFmt = intent.getStringExtra(EXTRA_NOTE_IMAGE_COUNT_FMT)?.takeIf { it.isNotBlank() } ?: "%1\$d/%2\$d"
        noteRemoveTitle = intent.getStringExtra(EXTRA_NOTE_REMOVE_TITLE).orEmpty()
        noteRemoveBody = intent.getStringExtra(EXTRA_NOTE_REMOVE_BODY).orEmpty()

        val maxLength = intent.getIntExtra(EXTRA_MAX_LENGTH, 0)
        if (maxLength > 0) editText.filters = arrayOf(InputFilter.LengthFilter(maxLength))

        val initialText = intent.getStringExtra(EXTRA_INITIAL_TEXT).orEmpty()
        if (initialText.isNotEmpty()) {
            editText.setText(initialText)
            editText.setSelection(editText.text.length)
        }
        intent.getStringArrayListExtra(EXTRA_INITIAL_IMAGES)?.let { noteImages.addAll(it.take(noteMaxImages)) }
        renderNoteImages()
    }

    private fun submitFeedbackNote() {
        val text = editText.text.toString().trim()
        if (text.isEmpty() && noteImages.isEmpty()) {
            MsgUtil.showMsg(noteEmptyMsg.ifBlank { "请先输入内容" })
            return
        }
        val data = Intent()
        data.putExtra(RESULT_NOTE_TEXT, text)
        data.putStringArrayListExtra(RESULT_NOTE_IMAGES, ArrayList(noteImages))
        setResult(RESULT_OK, data)
        finish()
    }

    private fun renderNoteImages() {
        val row = findViewById<LinearLayout>(R.id.note_image_row)
        if (!allowNoteImages) {
            imageText.visibility = android.view.View.GONE
            row.visibility = android.view.View.GONE
            return
        }
        imageText.visibility = android.view.View.VISIBLE
        imageText.text = try {
            String.format(noteImageCountFmt, noteImages.size, noteMaxImages)
        } catch (_: Exception) {
            "${noteImages.size}/$noteMaxImages"
        }
        row.removeAllViews()
        if (noteImages.isEmpty()) {
            row.visibility = android.view.View.GONE
            return
        }
        row.visibility = android.view.View.VISIBLE
        val size = ToolsUtil.dp2px(48f)
        val gap = ToolsUtil.dp2px(6f)
        noteImages.forEachIndexed { index, uri ->
            val thumb = ImageView(this)
            thumb.layoutParams = LinearLayout.LayoutParams(size, size).also { it.marginEnd = gap }
            thumb.scaleType = ImageView.ScaleType.CENTER_CROP
            GlideUtil.request(thumb, uri, 6, 0)
            thumb.setOnClickListener { confirmRemoveNoteImage(index) }
            row.addView(thumb)
        }
    }

    private fun confirmRemoveNoteImage(index: Int) {
        if (index < 0 || index >= noteImages.size) return
        TerminalDialog.confirm(
            this,
            noteRemoveTitle.ifBlank { "移除图片" },
            noteRemoveBody.ifBlank { "确定移除这张已选图片？" },
            onConfirm = {
                if (index < noteImages.size) {
                    noteImages.removeAt(index)
                    renderNoteImages()
                }
            }
        ).show()
    }

    /**
     * 私信发送。
     *
     * 与评论的关键差别：私信接口没有 pictures 参数，一条消息只能带一张图，所以这里是
     * 「先压图先上传 → 发图片消息 → 再发文字消息」，图传不上去就整条不发——
     * 半截发出去（图没发、字发了）用户更难收拾。
     */
    private fun sendPrivate() {
        if (!SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.cookie_refresh, true)) {
            TerminalDialog.alert(this, getString(R.string.text_cannot_send), getString(R.string.msg_cookie_refresh_failed)).show()
            return
        }
        if (sending) {
            MsgUtil.showMsg(UiText.of("正在发送中"))
            return
        }
        sending = true
        CenterThreadPool.run {
            try {
                val text = editText.text.toString()
                val imageUri = imageList.firstOrNull()
                if (text.isEmpty() && imageUri == null) {
                    runOnUiThread { MsgUtil.showMsg(UiText.of("还没输入内容呢~")) }
                    return@run
                }
                runOnUiThread { MsgUtil.showMsg(UiText.of("正在发送…")) }
                val sender = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)

                if (imageUri != null) {
                    runOnUiThread { MsgUtil.showMsg(UiText.of("正在上传图片喵…")) }
                    val prepared = ImageApi.prepareImage(this@WriteReplyActivity, Uri.parse(imageUri))
                    val uploaded = ImageApi.uploadImage(
                        prepared.data, prepared.fileName, prepared.mimeType, ImageApi.BIZ_MESSAGE
                    ).getOrThrow()
                    val content = PrivateMsgApi.buildImageContentOfKb(
                        uploaded.url, uploaded.width, uploaded.height, uploaded.size,
                        PrivateMsgApi.imageTypeOf(prepared.mimeType)
                    )
                    val error = privateSend(sender, PrivateMessage.TYPE_PIC, content.toString())
                    if (error != null) {
                        runOnUiThread { MsgUtil.showMsg(getString(R.string.uitext_writereplyactivity_024, error)) }
                        return@run
                    }
                }

                if (text.isNotEmpty()) {
                    val content = JSONObject().put("content", text).toString()
                    val error = privateSend(sender, PrivateMessage.TYPE_TEXT, content)
                    if (error != null) {
                        runOnUiThread { MsgUtil.showMsg(getString(R.string.uitext_writereplyactivity_024, error)) }
                        return@run
                    }
                }

                runOnUiThread {
                    MsgUtil.showMsg(UiText.of("发送成功"))
                    // 私信页收到 RESULT_OK 就重拉一次消息列表，用户不用自己刷新
                    setResult(RESULT_OK)
                    finish()
                }
            } catch (e: Exception) {
                runOnUiThread { MsgUtil.err(e) }
            } finally {
                sending = false
            }
        }
    }

    /** 发一条私信消息；成功返回 null，失败返回给用户看的原因。 */
    private fun privateSend(senderUid: Long, msgType: Int, content: String): String? {
        val result = PrivateMsgApi.sendMsg(senderUid, privateUid, msgType, System.currentTimeMillis() / 1000, content)
        val code = result.optInt("code", -1)
        if (code == 0) return null
        return result.optString("message").ifEmpty { code.toString() }
    }

    private fun addImage(uri: Uri) {
        imageList.add(uri.toString())
        pendingUploads++
        updateImageText()
        CenterThreadPool.run {
            try {
                val prepared = prepareImage(uri)
                // 文件名与 MIME 都按图片真实格式传，否则服务端一律按 JPEG 解析，
                // GIF 会变成静帧、PNG 透明通道会被填成底色
                // biz 用 BIZ_DYNAMIC（new_dyn）：评论的 pictures 只认这个图床目录
                val uploadResult = ReplyApi.uploadReplyImage(
                    prepared.raw, prepared.fileName, prepared.mimeType, ReplyApi.BIZ_DYNAMIC
                )
                val data = uploadResult.getOrNull()
                if (data == null) {
                    // 服务端失败只给错误码：翻成人话再弹，别让用户对着「图片上传失败」猜
                    var failText = UiText.of("图片上传失败")
                    uploadResult.onFailure { e ->
                        if (e is ReplyApi.UploadException) {
                            failText = ApiErrorText.uploadFailed(e.code)
                        }
                    }
                    runOnUiThread {
                        MsgUtil.showMsg(failText)
                        imageList.remove(uri.toString())
                    }
                    return@run
                }
                synchronized(uploadDataList) {
                    uploadDataList.add(data)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    MsgUtil.showMsg(UiText.of("图片处理失败"))
                    imageList.remove(uri.toString())
                }
            } finally {
                // 不管成功、失败还是提前 return，都要把「上传中」计数放开，
                // 否则这个计数永远回不到 0、发送会被永久拦住
                runOnUiThread {
                    pendingUploads--
                    updateImageText()
                }
            }
        }
    }

    /** 待上传的图片：raw 是原始字节，fileName/mimeType 决定服务端按什么格式解析。 */
    private class PreparedImage(val raw: ByteArray, val fileName: String, val mimeType: String)

    /**
     * 准备要上传的图片。
     *
     * 不能一律解码后压成 JPEG：那样 GIF 动图会变成一张静帧、PNG 的透明通道会被填成黑/白底，
     * 而这两类都是评论里很常见的图。所以这里按真实类型分流：
     * - GIF：动图无法用 [Bitmap] 重新编码，只能原样透传（超过 20MB 才拒绝）
     * - PNG 且不超过 8MB：原样透传，保住透明通道
     * - 其余（过大的 PNG、JPEG、WEBP 等）：按最长边采样后压成 JPEG 90
     */
    private fun prepareImage(uri: Uri): PreparedImage {
        val type = resolveImageType(uri)
        val now = System.currentTimeMillis()

        // 先按文件描述符探一下体积，超大图直接拒绝，避免在手表上把整张图读进内存就 OOM
        val declaredSize = getDeclaredSize(uri)
        if (declaredSize > MAX_IMAGE_SIZE) throw IOException("图片过大（超过25MB）")

        val raw = readAllBytes(uri)
        if (raw.size > MAX_IMAGE_SIZE) throw IOException("图片过大（超过25MB）")

        if (type == "image/gif") {
            if (raw.size > GIF_MAX_SIZE) throw IOException("GIF过大（超过20MB），请换一张")
            return PreparedImage(raw, "img_$now.gif", "image/gif")
        }
        if (type == "image/png" && raw.size <= PNG_MAX_SIZE) {
            return PreparedImage(raw, "img_$now.png", "image/png")
        }

        val bitmap = decodeScaled(raw) ?: throw IOException("解码图片失败")
        val outputStream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, outputStream)
        bitmap.recycle()
        return PreparedImage(outputStream.toByteArray(), "img_$now.jpg", "image/jpeg")
    }

    /**
     * 判断图片真实类型。优先用 content provider 声明的类型；
     * 有些 provider 不返回类型，这时按文件头魔数嗅探兜底。
     */
    private fun resolveImageType(uri: Uri): String {
        val declared = contentResolver.getType(uri)?.lowercase(Locale.ROOT)
        if (declared != null && declared.startsWith("image/") && declared != "image/*") return declared
        return try {
            contentResolver.openInputStream(uri)?.use { input ->
                val head = ByteArray(12)
                val len = input.read(head)
                sniffImageType(head, len)
            } ?: "image/jpeg"
        } catch (e: Exception) {
            "image/jpeg"
        }
    }

    private fun sniffImageType(head: ByteArray, len: Int): String {
        // 用字节值而不是字符字面量比较，避免编码/字符转换带来的歧义。
        // 注意必须 `and 0xFF`：Java 的 byte 是有符号的，0x89 直接 toInt 会变成负数
        fun b(index: Int) = head[index].toInt() and 0xFF

        if (len >= 6 && b(0) == 0x47 && b(1) == 0x49 && b(2) == 0x46)
            return "image/gif"                                  // "GIF"
        if (len >= 8 && b(0) == 0x89 && b(1) == 0x50 && b(2) == 0x4E && b(3) == 0x47)
            return "image/png"                                  // ‰PNG
        if (len >= 3 && b(0) == 0xFF && b(1) == 0xD8 && b(2) == 0xFF)
            return "image/jpeg"                                 // JPEG SOI
        if (len >= 12 && b(8) == 0x57 && b(9) == 0x45 && b(10) == 0x42 && b(11) == 0x50)
            return "image/webp"                                 // RIFF....WEBP
        return "image/jpeg"
    }

    private fun readAllBytes(uri: Uri): ByteArray {
        val inputStream: InputStream = contentResolver.openInputStream(uri) ?: throw IOException("无法读取图片")
        return inputStream.use { it.readBytes() }
    }

    /** 探测文件声明长度，拿不到就返回 -1（表示未知，不做预判）。 */
    private fun getDeclaredSize(uri: Uri): Long {
        return try {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        } catch (e: Exception) {
            -1L
        }
    }

    /** 先按最长边 2048 采样再解码，避免手表直接解码超大原图时 OOM。 */
    private fun decodeScaled(raw: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        var sampleSize = 1
        val longest = Math.max(bounds.outWidth, bounds.outHeight)
        while (longest / sampleSize > MAX_COMPRESS_EDGE) sampleSize *= 2
        val options = BitmapFactory.Options()
        options.inSampleSize = sampleSize
        return BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
    }

    private fun buildPictures(): String {
        // 组装逻辑已抽到 ReplyApi.buildPictures（纯函数，带 JVM 单测），这里只负责加锁取快照
        synchronized(uploadDataList) {
            return ReplyApi.buildPictures(ArrayList(uploadDataList))
        }
    }

    @SuppressLint("SetTextI18n")
    private fun updateImageText() {
        val count = imageList.size
        val base = if (count == 0) getString(R.string.btn_image) else getString(R.string.btn_image) + "($count)"
        // 有图还在上传就在按钮上写明，别让用户以为「图片(1)」= 已经可以发了
        imageText.text = if (pendingUploads > 0) "$base・上传中($pendingUploads)" else base
    }

    /**
     * 这条正文有没有「敏感词」——用于决定是否弹一次提示。
     *
     * 关键词表是判定键不是展示文案：它们只喂给 contains，不能走 UiText 变成资源文案，
     * 否则文案一改名判定就静默失配（依据 STRINGS-MIGRATION.md §4「用作 key 的字符串不要迁移」）。
     */
    private fun checkKy(str: String): Boolean {
        if (str.contains("哔哩终端")) return true
        if (str.contains("终端")) {
            return str.contains("表") || str.contains("b站") || str.contains("B站") ||
                    str.contains("bili") || str.contains("哔")
        }
        return false
    }
}
