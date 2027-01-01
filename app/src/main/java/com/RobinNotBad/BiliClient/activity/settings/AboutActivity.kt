package com.RobinNotBad.BiliClient.activity.settings

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.util.Log
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.LinkUrlUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.google.android.material.card.MaterialCardView

class AboutActivity : BaseActivity() {
    override val allowEdgeToEdgeRoundBottom: Boolean get() = true
    private var eggClickAuthorWords: Int = 0
    private var eggClickToUncle: Int = 0
    private var eggClickDev: Int = 0

    /** 一位开发者：名字、简介（或简介资源）、头像资源（-1 表示没有头像）、B 站 UID。 */
    private data class Developer(
        val name: String,
        val desc: String,
        val avatarRes: Int,
        val uid: Long,
        val descRes: Int = 0,
    )

    companion object {
        /** 关于页「本次更新」默认显示的条数：超过这个数就默认收起，点「展开全部」再看全。 */
        private const val COLLAPSED_LOG_LINES = 15

        /** RE 版（当前这版）的主要开发者。身份由列名 `about_dev_trae` 与卡片简介位共同表达。 */
        private val DEVELOPERS_RE = listOf(
            Developer("紫色空灵", "", R.mipmap.avatar_zise, 591904067L, R.string.about_dev_trae_desc),
            Developer("千awa", "", R.mipmap.avatar_qianawa, 1786791133L, R.string.about_dev_qianawa),
            Developer("Kuinone", "", R.mipmap.avatar_kuinone, 475731079L, R.string.about_dev_kuinone_desc),
            Developer("Steve1623", "", R.mipmap.avatar_steve1623, 3493088974605157L, R.string.about_dev_steve1623_desc),
            Developer("跃迁信绪", "", R.mipmap.avatar_yueqianxinxu, 3493286641666133L, R.string.about_dev_yueqianxinxu_desc),
        )

        /** 主要开发者。 */
        private val DEVELOPERS_MAIN = listOf(
            Developer("RobinNotBad", "", R.mipmap.avatar_robin, 646521226L, R.string.settingtext_aboutactivity_001),
            Developer("爅峫（moye）", "", R.mipmap.avatar_moye, 394675616L, R.string.settingtext_aboutactivity_003),
        )

        /** 联合开发者。 */
        private val DEVELOPERS_JOINT = listOf(
            Developer("silent碎月", "", R.mipmap.avatar_silent, 40140732L, R.string.settingtext_aboutactivity_005),
            Developer("dudu", "", R.mipmap.avatar_dudu, 517053179L, R.string.settingtext_aboutactivity_006),
            Developer("达达", "", -1, 432128342L, R.string.settingtext_aboutactivity_008),
            Developer("huanli233", "", R.mipmap.avatar_huanli, 673815151L, R.string.settingtext_aboutactivity_009),
            Developer("Jank000.h", "", R.mipmap.avatar_jank, 661403494L, R.string.settingtext_aboutactivity_010),
        )
    }

    /** 测试员。界元宝没有小字，descRes 给 0、简介位留空。 */
    private fun testers() = listOf(
        Developer("一只可爱的小傅", "", R.mipmap.avatar_xiaofu, 3546844961442428L, R.string.about_tester_xiaofu_desc),
        Developer("界元宝", "", R.mipmap.avatar_jieyuanbao, 3632318879107813L),
        Developer("纯洁のkekewhere", "", R.mipmap.avatar_kekewhere, 1320389496L, R.string.about_tester_kekewhere_desc),
        Developer(getString(R.string.about_tester_314_name), "", R.mipmap.avatar_314, 1824213492L, R.string.about_tester_314_desc),
        Developer(getString(R.string.about_tester_bing_name), "", R.mipmap.avatar_bing, 3632299587405912L, R.string.about_tester_bing_desc),
    )

    @SuppressLint("MissingInflatedId", "SetTextI18n", "InflateParams")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        asyncInflate(R.layout.activity_setting_about) { _, _ ->
            Log.e("debug", "进入关于页面")

            try {
                // 前两行标签加粗，值不加粗：加粗区间按标签实际长度算，翻译改了字数也不会错位
                val nameLabel = getString(R.string.text_activitysettingabout_07)
                val versionStr = SpannableString(nameLabel + "\n" + packageManager.getPackageInfo(packageName, 0).versionName)
                versionStr.setSpan(StyleSpan(Typeface.BOLD), 0, nameLabel.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
                (findViewById<TextView>(R.id.app_version)).text = versionStr

                val codeLabel = getString(R.string.text_activitysettingabout_06)
                val codeStr = SpannableString(codeLabel + "\n" + packageManager.getPackageInfo(packageName, 0).versionCode)
                codeStr.setSpan(StyleSpan(Typeface.BOLD), 0, codeLabel.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
                (findViewById<TextView>(R.id.app_version_code)).text = codeStr

                // 「本次更新」条目一多就没人翻得完（26.11.16 这一版 38 条），所以默认只显示前
                // COLLAPSED_LOG_LINES 条，末尾给一个展开 / 收起的开关；条目没超过这个数就整条显示、
                // 开关一起隐藏。收起只影响「显示」：长按复制始终给全文，贴到别处时不缺条目。
                val currentLogItems = resources.getStringArray(R.array.update_log_current)
                val updateLogView = findViewById<TextView>(R.id.updatelog_view)
                val logToggle = findViewById<TextView>(R.id.updatelog_toggle)
                val fullLogText = currentLogItems.joinToString("") { "\n" + it }
                val collapsible = currentLogItems.size > COLLAPSED_LOG_LINES
                // 「共 N 条」只数编号条目（首行的【…本次更新】与下面的稳定版说明不算一条）
                val entryCount = currentLogItems.count { it.isNotEmpty() && it[0].isDigit() }
                    .takeIf { it > 0 } ?: currentLogItems.size
                var logExpanded = !collapsible

                fun renderCurrentLog() {
                    // 两个分支都取 List：直接写 Array / List 混着会让类型推断并成 Any，
                    // 后面的 joinToString 就调不到了。
                    val shown = if (logExpanded) currentLogItems.asList() else currentLogItems.take(COLLAPSED_LOG_LINES)
                    updateLogView.text = shown.joinToString("") { "\n" + it }
                    logToggle.text = if (logExpanded) getString(R.string.about_updatelog_collapse)
                    else getString(R.string.about_updatelog_expand, entryCount)
                    logToggle.visibility = if (collapsible) View.VISIBLE else View.GONE
                }

                renderCurrentLog()
                StringUtil.setCopy(updateLogView, fullLogText)
                logToggle.setOnClickListener {
                    logExpanded = !logExpanded
                    renderCurrentLog()
                }

                val versionName = packageManager.getPackageInfo(packageName, 0).versionName
                findViewById<TextView>(R.id.current_update_title).text = getString(R.string.text_update_current_version, versionName)
            } catch (e: PackageManager.NameNotFoundException) {
                e.printStackTrace()
            }

            // 开发者卡片：数据驱动动态创建（模板见 res/layout/cell_developer.xml），
            // 新增开发者只需往下面四个列表里加一项，不用再改布局。
            // 顺序与布局里的四个小标题一致：RE 版主要开发者 → 主要开发者 → 联合开发者 → 测试员。
            bindDevelopers(findViewById(R.id.developer_re_container), DEVELOPERS_RE)
            bindDevelopers(findViewById(R.id.developer_main_container), DEVELOPERS_MAIN)
            bindDevelopers(findViewById(R.id.developer_joint_container), DEVELOPERS_JOINT)
            bindDevelopers(findViewById(R.id.tester_container), testers())

            findViewById<View>(R.id.author_words).setOnClickListener {
                eggClickAuthorWords++
                if (eggClickAuthorWords == 7) {
                    eggClickAuthorWords = 0
                    MsgUtil.showText(SettingText.resolve(this, "作者的话"), getString(R.string.egg_about_author_words))
                }
            }

            findViewById<View>(R.id.toUncle).setOnClickListener {
                eggClickToUncle++
                if (eggClickToUncle == 7) {
                    eggClickToUncle = 0
                    MsgUtil.showText(SettingText.resolve(this, "给叔叔"), getString(R.string.egg_about_to_uncle))
                }
            }

            // 开源协议 / 借鉴项目 / 图标许可已拆到独立页，这里只留入口
            findViewById<View>(R.id.opensource_entry).setOnClickListener {
                startActivity(Intent(this, OpenSourceActivity::class.java))
            }

            // 仓库地址（26.11.08）：地址文字本身就是可点的超链接。
            // 直接挂 LinkClickableSpan、**不走** StringUtil.setLink(TextView...)：那条路径整体受
            // 「识别链接」设置（LINK_ENABLE）管，用户关掉后这条入口就点不动了；而这里是关于页里
            // 唯一的对外链接，要保证永远可点。点击最终交给 LinkUrlUtil.handleWebURL → 系统浏览器。
            val repoUrl = getString(R.string.about_repo_url)
            val repoText = SpannableStringBuilder(repoUrl)
            repoText.setSpan(
                StringUtil.LinkClickableSpan(repoUrl, LinkUrlUtil.TYPE_WEB_URL),
                0, repoText.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            val repoView = findViewById<TextView>(R.id.repo_url)
            repoView.text = repoText
            // ClickableSpan 自己不会收到触摸事件：必须配 MovementMethod 或者本工程的
            // ClickableSpanTouchListener（后者不吞长按，所以下面的长按复制照旧可用）
            repoView.setOnTouchListener(StringUtil.ClickableSpanTouchListener.getInstance())
            StringUtil.setCopy(repoView, repoUrl)

            // 联系方式（26.11.30）：QQ 群与旧聊群各占一张卡，点一下就把群号写进剪贴板并提示。
            // 群号只在 strings.xml 里写一份（about_qq_group_number / about_legacy_group_number），
            // 代码里不留第二份。用 StringUtil.copyText 直接写剪贴板，**不能**用 setCopy ——
            // 后者是「长按打开复制页」，不是点按复制，这里要的是一点就走。
            bindGroupCopyCard(R.id.qq_group_entry, R.string.about_qq_group_number)
            bindGroupCopyCard(R.id.legacy_group_entry, R.string.about_legacy_group_number)

            // 赞赏：先弹免责声明，点「同意」才去看收款码（点「取消」什么都不发生）。
            // 收款码交给图片查看器（能双指放大，手表屏幕小，二维码得看得清）；
            // 地址走 strings.xml 的 about_donate_url，换图不用改代码。
            // 注意 TerminalDialog 只「造」弹窗不负责显示，调用完必须 .show()（漏了就是点了没反应）。
            findViewById<View>(R.id.donate_qr_entry).setOnClickListener {
                TerminalDialog.confirm(
                    context = this,
                    title = getString(R.string.about_donate_entry),
                    message = getString(R.string.about_donate_disclaimer),
                    confirmText = getString(R.string.about_donate_agree),
                    confirmIsDanger = false,
                    onConfirm = { openDonateQr() }
                ).show()
            }

            findViewById<View>(R.id.sponsor_list).setOnClickListener {
                val intent = Intent(this, SponsorActivity::class.java)
                startActivity(intent)
            }

            val feedbackCard = findViewById<View>(R.id.feedback_entry)
            val feedbackTitle = findViewById<TextView>(R.id.feedback_entry_title)
            val feedbackDesc = findViewById<TextView>(R.id.feedback_entry_desc)
            if (!OptionalFeatures.bindOptionalAboutFeedbackEntry(this, feedbackCard, feedbackTitle, feedbackDesc)) {
                feedbackCard.visibility = View.GONE
            }

            findViewById<View>(R.id.history_log_entry).setOnClickListener {
                val intent = Intent(this, UpdateHistoryActivity::class.java)
                startActivity(intent)
            }

            if (!ToolsUtil.isDebugBuild()) findViewById<View>(R.id.debug_tip).visibility = View.GONE
            findViewById<View>(R.id.version_code_card).setOnClickListener {
                if (SharedPreferencesUtil.getBoolean("developer", false)) {
                    MsgUtil.showMsg(SettingText.resolve(this, "已关闭开发者模式！"))
                    SharedPreferencesUtil.putBoolean("developer", false)
                } else {
                    eggClickDev++
                    if (eggClickDev == 7) {
                        SharedPreferencesUtil.putBoolean("developer", true)
                        MsgUtil.showMsg(SettingText.resolve(this, "已启用开发者模式！"))
                        eggClickDev = 0
                    }
                }
            }

            // 反馈 #271②：这段说明里有版本号与群号，用户要能长按复制（跟随「长按复制」开关）。
            StringUtil.setCopy(findViewById(R.id.about_say_text))

            val scrollView = findViewById<View>(R.id.scrollView)
            scrollView.isFocusable = true
            scrollView.isFocusableInTouchMode = true
            scrollView.requestFocus()
        }
    }

    /**
     * 群卡：点按把群号复制到剪贴板，并弹「群号已复制」。
     *
     * 群号从字符串资源取（调用方传资源 id），代码里不留第二份，换群号只改 strings.xml；
     * 提示走 MsgUtil.showMsg，跟随全局的 Snackbar / Toast 开关，与页面里其他提示一个风格。
     */
    private fun bindGroupCopyCard(cardId: Int, numberRes: Int) {
        val number = getString(numberRes)
        findViewById<View>(cardId).setOnClickListener {
            StringUtil.copyText(this, number)
            MsgUtil.showMsg(getString(R.string.about_group_copied))
        }
    }

    /** 打开赞赏用的收款码（图片查看器，可双指放大）。 */
    private fun openDonateQr() {
        startActivity(
            Intent(this, ImageViewerActivity::class.java)
                .putExtra("imageList", arrayListOf(getString(R.string.about_donate_url)))
        )
    }

    /** 把开发者列表渲染成卡片塞进容器。 */
    private fun bindDevelopers(container: LinearLayout, developers: List<Developer>) {
        for (dev in developers) {
            val card = layoutInflater.inflate(R.layout.cell_developer, container, false)

            card.findViewById<TextView>(R.id.dev_name).text = dev.name
            card.findViewById<TextView>(R.id.dev_desc).text =
                if (dev.descRes != 0) getString(dev.descRes) else dev.desc

            // 只认 > 0：模型里的 -1 与 0 都是「没头像」，而 0 直接交给 Glide.load 会退化成 0 号资源
            if (dev.avatarRes > 0) {
                try {
                    Glide.with(this).load(dev.avatarRes)
                        .transition(GlideUtil.getTransitionOptions())
                        .apply(GlideUtil.withPlaceholder(this, R.mipmap.akari))
                        .apply(RequestOptions.circleCropTransform())
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .into(card.findViewById(R.id.dev_avatar))
                } catch (ignored: Exception) {
                }
            }

            if (dev.uid != -1L) {
                card.setOnClickListener {
                    BiliTerminal.jumpToUser(this, dev.uid)
                }
            }

            container.addView(card)
        }
    }
}
