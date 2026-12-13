package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.ui.appearance.BackgroundImage
import com.RobinNotBad.BiliClient.ui.appearance.CardStrokeStyle
import com.RobinNotBad.BiliClient.ui.appearance.CardStyle
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.util.UiText

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Build
import android.os.Bundle
import android.view.View
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.BuildConfig
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.FeedbackActivity
import com.RobinNotBad.BiliClient.activity.ImagePickerActivity
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.activity.feedback.FeedbackListActivity
import com.RobinNotBad.BiliClient.activity.file.FileBrowserActivity
import com.RobinNotBad.BiliClient.activity.reply.WriteReplyActivity
import com.RobinNotBad.BiliClient.activity.settings.login.AccountAuditActivity
import com.RobinNotBad.BiliClient.activity.settings.login.AccountSwitchActivity
import com.RobinNotBad.BiliClient.activity.settings.login.LoginActivity
import com.RobinNotBad.BiliClient.activity.settings.login.SpecialLoginActivity
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.api.DanmakuFilterApi
import com.RobinNotBad.BiliClient.api.TerminalApi
import com.RobinNotBad.BiliClient.model.DanmakuFilterRule
import com.RobinNotBad.BiliClient.model.DanmakuFilterRuleType
import com.RobinNotBad.BiliClient.player.DanmakuCloudFilterPolicy
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.player.TextureFilterPolicy
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.ui.appearance.AmbientGlow
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.widget.IslandPolicy
import com.RobinNotBad.BiliClient.ui.widget.TopbarHeightPolicy
import com.RobinNotBad.BiliClient.ui.appearance.CornerStyle
import com.RobinNotBad.BiliClient.ui.appearance.FontStyle
import com.RobinNotBad.BiliClient.ui.appearance.GlassPreset
import com.RobinNotBad.BiliClient.ui.appearance.GlassStyle
import com.RobinNotBad.BiliClient.ui.appearance.MenuStyle
import com.RobinNotBad.BiliClient.ui.appearance.TextLineSpacing
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.appearance.ImmersiveMode
import com.RobinNotBad.BiliClient.ui.appearance.RoundListSwitchPolicy
import com.RobinNotBad.BiliClient.util.AccountAuditLog
import com.RobinNotBad.BiliClient.util.AccountStateStore
import com.RobinNotBad.BiliClient.util.Aria2Util
import com.RobinNotBad.BiliClient.util.BangumiAutoJumpPolicy
import com.RobinNotBad.BiliClient.util.BetaUpdate
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.DisguisePrefs
import com.RobinNotBad.BiliClient.util.FeedbackUnread
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.FolderPagePrefs
import com.RobinNotBad.BiliClient.util.FontDownloadPolicy
import com.RobinNotBad.BiliClient.util.FontDownloader
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.PageMotion
import com.RobinNotBad.BiliClient.util.PerformanceManager
import com.RobinNotBad.BiliClient.util.PowerSaveManager
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.SplashTextPolicy
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.TerminalReportPrefs
import com.RobinNotBad.BiliClient.util.TranslatePrefs
import com.RobinNotBad.BiliClient.util.UiScaleInput
import com.RobinNotBad.BiliClient.util.UpdateChannel
import com.RobinNotBad.BiliClient.util.UpdateManager
import com.RobinNotBad.BiliClient.util.VipDailyExperience
import com.RobinNotBad.BiliClient.util.VirtualCollectionPrefs
import com.RobinNotBad.BiliClient.util.recommend.BlockedAuthorStore
import com.RobinNotBad.BiliClient.util.recommend.BlockedKeywordStore
import com.RobinNotBad.BiliClient.util.recommend.RecommendPrefs
import com.RobinNotBad.BiliClient.util.shortvideo.ShortVideoSourcePolicy
import java.io.File

/**
 * 「灵动岛设置」分组的 group_type 取值（26.11.14）。
 *
 * <p>用户要求 5 个信息筛选开关 + 轮换间隔收进一个独立分区，并且老的总开关
 * `TOPBAR_ISLAND` 也搬进来——**同一设置项只挂一处**，所以它不再出现在「布局适配」页。
 */
const val GROUP_ISLAND = "island"

/**
 * 「反馈与统计」分组的 group_type 取值。`SettingsIndex` 里跳转该分组时也用这个常量。
 *
 * <p>26.10.16：这 5 个项原先**平铺在「关于与帮助」页上**，把那一页撑得很长。
 * 改成与「外观设置」同样的形态——本页的另一个 `group_type` 分组，
 * 上级只留一个入口卡片，点进去才是这些项（对用户同样是独立一屏）。
 */
const val GROUP_FEEDBACK = "feedback"

/** 「通知设置」分组的 group_type 取值。`SettingsIndex` 里跳转该分组时也用这个常量。 */
const val GROUP_NOTIFY = "notify"

/** 「伪装与安全」分组的 group_type 取值（issue #22）。`SettingsIndex` / `SettingMainActivity` 共用。 */
const val GROUP_DISGUISE = "disguise"

/**
 * 「番剧设置」分组的 group_type 取值（26.11.07）。
 *
 * <p>用户要求「番剧设置加到设置页里」：原先两个入口只长在换源面板 / 播放页里，
 * 不触发一次换源就根本找不到。现在按其它分组的形态挂到第一层级，点进去是两行
 * 「管理源」「管理弹幕」。
 *
 * <p>两个子页面**都在私有注入里**，所以整组只在 [OptionalFeatures.thirdPartySettingsAvailable]
 * 为 true 时出现——公开构建不显示，否则入口点了没反应。
 */
const val GROUP_BANGUMI = "bangumi"

/**
 * 「屏蔽的作者」子页的 group_type 取值（26.11.21，对齐 bilibili-margin 的「不看该作者」）。
 *
 * <p>名单存在本地（[com.RobinNotBad.BiliClient.util.recommend.BlockedAuthorStore]），入口在
 * 「高级与实验 → 推荐」里；按既有约定做成**本页的另一个 group_type**，不需要独立 Activity
 * 与清单注册（这页只有若干行「点一下解除屏蔽」，没有任何自定义交互）。
 */
const val GROUP_RECOMMEND_BLOCK = "recommend_block"

/** 「翻译设置」分组的 group_type 取值（26.12.08）。入口在评论区设置页及设置搜索。 */
const val GROUP_TRANSLATE = "translate"

/**
 * 「推荐屏蔽词」子页的 group_type 取值（反馈 #467）。
 *
 * <p>与「屏蔽的作者」同构：名单存在本地（[com.RobinNotBad.BiliClient.util.recommend.BlockedKeywordStore]），
 * 入口也在「高级与实验 → 推荐」里，做成**本页的另一个 group_type**——这一页只有「加一个词」与
 * 「点一行删一个词」两种行，没有任何自定义交互，不值得独立 Activity 与清单注册。
 */
const val GROUP_RECOMMEND_KEYWORDS = "recommend_keywords"

/**
 * 「弹幕云屏蔽」子页的 group_type 取值（26.12.12，参考 PiliPlus 的 danmakuFilter / danmakuWeight）。
 *
 * <p>规则是**账号级**的（`/x/dm/filter/user`），跨端同步，所以这一页必须联网增删；
 * 本地只缓存一份规则副本供断网时继续过滤，判定在
 * [com.RobinNotBad.BiliClient.player.DanmakuCloudFilterPolicy]。
 *
 * <p>同样做成**本页的另一个 group_type**：这一页只有开关、等级、几个「点一行删一条」的行，
 * 不值得独立 Activity 与清单注册。入口在播放器设置「弹幕」组（见 PlayerSettingsGroups.danmaku）。
 */
const val GROUP_DANMAKU_CLOUD = "danmaku_cloud"

/**
 * 开关行重建的延迟（反馈 #447）。
 *
 * <p>M3 开关轨道/圆点过渡的量级在 200ms 上下，留到 280ms 兜住最长一档，
 * 又短到用户察觉不出「点了没反应」。
 */
private const val SWITCH_ANIM_REBUILD_DELAY_MS = 280L

/**
 * 分组设置页：统一使用声明式 SettingSection 列表 + SettingsAdapter 渲染。
 * 各分组的设置项全部以数据驱动，与详情页/评论区/偏好等设置页共用同一套渲染体系。
 */
class SettingGroupActivity : RefreshListActivity() {

    private var eggClick: Int = 0
    private var adapter: SettingsAdapter? = null
    private val sections = ArrayList<SettingSection>()

    /**
     * 云屏蔽规则缓存：null 表示还没拉过，首屏会自动拉一次。
     *
     * 页面状态放在字段而不是 rebuild 的入参里：拉取、增删、重建三步是异步交错的，
     * 只有一份状态才能保证「拉取回来重建时看到的还是同一份数据」。
     */
    private var cloudRules: List<DanmakuFilterRule>? = null
    private var cloudLoading = false
    private var cloudError: String? = null

    /** 已经排过一次延迟重建：280ms 内连点两下开关也只重建一次（#447）。 */
    private var pendingRecreate = false

    /**
     * 「大会员每日自动领取经验」那一行的会员状态是否已经向服务端问过一次（26.12.12）。
     *
     * 每个页面实例只问一次：这行建的时候会自动触发一次后台刷新，刷新回来若状态有变就重建整页，
     * 而重建又会再走一遍建行逻辑——不设这道闸门就会无限「重建 → 请求 → 重建」。
     */
    private var vipStateRefreshed = false

    /** 正在等选择结果的存储路径设置项（缓存路径 / 图片下载路径），一个 launcher 服务两行。 */
    private var pendingPathKey: String? = null
    private var pendingPathMsg: Int = 0

    /**
     * 存储路径选择结果。走内置 [FileBrowserActivity] 的选目录模式——回传的是目录绝对路径字符串，
     * 因为这两项设置存的就是路径本身（不是 SAF URI，见 FileUtil 那套读法）。
     * 手表上没有系统的目录选择器（反馈 #272），系统选择器不参与。
     */
    private val pathPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val key = pendingPathKey ?: return@registerForActivityResult
        val switchedMsg = pendingPathMsg
        pendingPathKey = null
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        // 选目录页里点了「恢复默认路径」：没有路径，把这一项交回默认目录
        if (result.data?.getBooleanExtra(FileBrowserActivity.EXTRA_RESULT_DEFAULT, false) == true) {
            resetStoragePath(key)
            return@registerForActivityResult
        }
        val path = result.data?.getStringExtra(FileBrowserActivity.EXTRA_RESULT_PATH)
        if (path.isNullOrBlank()) return@registerForActivityResult
        applyStoragePath(key, path, switchedMsg)
    }

    /**
     * 自定义字体：从内置文件管理器挑一个字体文件。
     *
     * 以前直接发 `ACTION_GET_CONTENT`，但手表上经常根本没有能处理它的文件选择器
     * （反馈 #272：Galaxy Watch 一类没有 DocumentsUI，弹不出来）——现在改走本应用的
     * [FileBrowserActivity]（选择模式，只列 ttf/otf/ttc），系统选择器不再参与。
     * 选完仍把文件拷进私有目录，所以**不需要**持久化 URI 权限；
     * 真正的合法性由 [FontStyle.rejectReason] 按文件头判定。
     */
    private val fontPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || uri == null) return@registerForActivityResult
        // 拷贝 + 校验放后台：字体文件可能几 MB，手表上不能占主线程
        CenterThreadPool.run {
            val error = FontStyle.install(this, uri)
            runOnUiThread {
                if (error != null) {
                    MsgUtil.showMsg(getString(R.string.msg_font_apply_failed, error))
                } else {
                    MsgUtil.showMsg(getString(R.string.msg_settinggroupactivity_001))
                    rebuild(AppearanceTree.GROUP_BACKDROP)
                    recreate()
                }
            }
        }
    }

    /**
     * 背景图选择。走内置选图页（反馈 #53；与私信 / 带图评论 / 发动态 / 换头像同一套），
     * 页内仍可退回系统选择器，结果格式与 `ACTION_GET_CONTENT` 相同（`data.data` 为 content Uri）。
     * 拿到图后立刻拷进 `filesDir/appearance/`（[BackgroundImage.install]），拷完就不需要原 URI 了，
     * 所以**不申请存储权限**（内置选图页自己按需申请读图权限）。
     * 拷完要 `recreate()`，因为窗口背景是在 `onCreate` 里画的。
     */
    private val backgroundPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        // 多选模式回 EXTRA_RESULT_URIS，单选（系统选择器那条老路径）仍可能只给 data.data
        val picked: List<Uri> = ImagePickerActivity.pickedUris(result.data)
        if (picked.isEmpty()) return@registerForActivityResult
        // 拷贝（最多 16MB）+ 尺寸校验放后台，别卡手表的 UI 线程
        CenterThreadPool.run {
            val addResult = BackgroundImage.installMany(this, picked)
            val added = addResult.added
            val error = addResult.firstError
            runOnUiThread {
                // 张数一律用真实成功数：部分 / 全部失败时不能说「已加入 N 张」
                MsgUtil.showMsg(
                    when {
                        error == null -> getString(R.string.appearance_background_added, added)
                        added > 0 -> getString(R.string.appearance_background_added_partial, added, error)
                        else -> getString(R.string.appearance_background_failed, error)
                    }
                )
                rebuild(AppearanceTree.GROUP_BACKDROP)
                recreate()
            }
        }
    }

    /**
     * 管理页回来要刷新张数摘要与窗口背景（删过图就变了，且可能删掉的正是本次轮换到的那张）。
     * 没改过就什么都不做：这一页能只进不出，无脑 `recreate()` 会把回来变成一次闪屏重建。
     */
    private val backgroundManageLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val changed = result.data?.getBooleanExtra(BackgroundImagesActivity.EXTRA_CHANGED, false) == true
        if (result.resultCode != Activity.RESULT_OK || !changed) return@registerForActivityResult
        rebuild(AppearanceTree.GROUP_BACKDROP)
        recreate()
    }

    /**
     * 开屏文字编辑（反馈 #471）。借用写评论页当编辑器：那里有「换行」卡、多行输入与确认按钮，
     * 而设置页的行内输入框在手表上既敲不出换行、也没有「确定」这个动作。
     * 回来只需刷新这一行的摘要（描述里的当前文案）。
     */
    private val splashTextLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        rebuild(AppearanceTree.GROUP_DETAILS)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val groupType = intent.getStringExtra("group_type")
        val groupTitle = intent.getStringExtra("group_title") ?: ""
        if (groupType == null) {
            finish()
            return
        }
        setPageName(SettingText.resolve(this, groupTitle))

        buildContent(groupType)

        recyclerView.setHasFixedSize(true)
        adapter = SettingsAdapter(this, sections)
        setAdapter(adapter!!)
        setRefreshing(false)

        // 从全局搜索跳转进来时，滚动定位到目标设置项并高亮（与另外 4 个设置页共用基类实现）
        scrollToHighlight(sections, intent.getStringExtra("highlight"))
    }

    private fun buildContent(groupType: String) {
        when (groupType) {
            "account" -> buildAccountGroup()
            // 「界面与外观」：一级只放 5 个入口，条目全在树里
            AppearanceTree.GROUP_UI -> buildUiEntryGroup()
            AppearanceTree.GROUP_THEME,
            AppearanceTree.GROUP_VISUAL,
            AppearanceTree.GROUP_BACKDROP,
            AppearanceTree.GROUP_LAYOUT,
            AppearanceTree.GROUP_DETAILS -> buildTreeGroup(groupType)
            GROUP_ISLAND -> buildIslandGroup()
            GROUP_NOTIFY -> buildNotifyGroup()
            GROUP_DISGUISE -> buildDisguiseGroup()
            GROUP_FEEDBACK -> buildFeedbackGroup()
            GROUP_BANGUMI -> buildBangumiGroup()
            GROUP_RECOMMEND_BLOCK -> buildBlockedAuthorsGroup()
            GROUP_TRANSLATE -> buildTranslateGroup()
            GROUP_RECOMMEND_KEYWORDS -> buildBlockedKeywordsGroup()
            GROUP_DANMAKU_CLOUD -> buildDanmakuCloudGroup()
            "content" -> buildContentGroup()
            "download" -> buildDownloadGroup()
            "lab" -> buildLabGroup()
            "about" -> buildAboutGroup()
            "dev" -> buildDevGroup()
        }
    }

    private fun refresh() {
        adapter?.notifyDataSetChanged()
    }

    /** 清空并重建当前分组（用于开关联动显示/隐藏其它设置项）。 */
    private fun rebuild(groupType: String) {
        sections.clear()
        buildContent(groupType)
        refresh()
    }

    // ==================== 单元格构造（薄封装，写入 SettingSection 列表） ====================

    /**
     * 「存储路径」分组里的一行：点开内置文件管理器选目录，选完立刻落盘并重建本页。
     *
     * 26.12.09 起这一页不再提供手写输入框，也没有长按手写入口——手写与「恢复默认」都挪到了选目录页里
     * （那两行是这一项的入口，各给一份，见 FileBrowserActivity 的 pickManualRow / pickResetRow）；
     * 两项路径原有的长说明保留在描述里，另外补上「当前」与「本机默认」两条——反馈 #450 里用户把
     * 路径改坏后不知道该填什么。
     *
     * @param current 这一项当前的配置/默认目录，同时作为选择页的首屏落点
     * @param defaultPath 本机默认目录，只用于展示
     */
    private fun storagePathRow(
        name: String,
        key: String,
        detail: String,
        current: File,
        defaultPath: File,
        switchedMsg: Int
    ) {
        val desc = getString(R.string.setting_lab_path_current, current.toString()) + "\n" +
            getString(R.string.setting_lab_path_default, defaultPath.toString()) + "\n" +
            detail + "\n" +
            getString(R.string.setting_lab_path_pick_hint)
        nav(R.drawable.icon_setting_folder_plain, name, desc) {
            pendingPathKey = key
            pendingPathMsg = switchedMsg
            pathPickerLauncher.launch(FileBrowserActivity.pickDirectory(this, current.toString()))
        }
    }

    /**
     * 落盘新选中的目录。
     *
     * 先在后台探一次可写性（[FileUtil.canWriteDirectory] 顺手会把还不存在的目录建出来）：
     * 写得进去就静默保存；写不进去**也照样保存**，只提示一句——下载链路会自己降级到应用专属目录
     * （FileUtil.resolveVideoDownloadDir），路径不该被应用悄悄改掉。
     */
    private fun applyStoragePath(key: String, path: String, switchedMsg: Int) {
        CenterThreadPool.run {
            val writable = FileUtil.canWriteDirectory(File(path))
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                SharedPreferencesUtil.putString(key, path)
                if (key == SettingsKeys.SAVE_PATH_VIDEO) {
                    // 缓存根换了：把「上次进程实际用的目录」和写探针缓存一起作废，否则下次启动
                    // 还按旧降级目录处理（与「恢复默认存储路径」按钮同一处理方式）
                    SharedPreferencesUtil.putString(SettingsKeys.SAVE_PATH_VIDEO_ACTIVE, "")
                    FileUtil.invalidateVideoDirProbeCache()
                }
                // 只弹一个提示：不可写时把「已切换」与「会自动降级」合并成一条长提示，
                // 免得连着两条 toast 排队、在手表上先看到后一条看不到前一条
                if (writable) {
                    MsgUtil.showMsg(getString(switchedMsg, path))
                } else {
                    MsgUtil.showMsgLong(
                        getString(switchedMsg, path) + "\n" + getString(R.string.msg_storage_path_unwritable)
                    )
                }
                rebuild("download")
            }
        }
    }

    /**
     * 恢复这一项的默认目录：**删掉键**而不是写死默认字符串。
     * 两项的「默认目录」本来就不是一个常量（缓存按 API 分档、图片在 Android 10+ 是应用专属目录），
     * 交给 [FileUtil.getConfiguredVideoDownloadPath] / getConfiguredPictureDownloadPath 现算才对；
     * 描述里的「当前」读的也是那两个方法，键为空时会自己回落到默认值，不会显示成一片空白。
     *
     * 视频这一项还要清掉「上次进程实际用的根」并作废写探针缓存，否则下次启动会以为还在降级目录、
     * 去搬文件（与 [applyStoragePath] 同一套收尾）。
     */
    private fun resetStoragePath(key: String) {
        val defaultPath = if (key == SettingsKeys.SAVE_PATH_PICTURES) {
            FileUtil.getDefaultPictureDownloadPath()
        } else {
            FileUtil.getDefaultVideoDownloadPath()
        }
        SharedPreferencesUtil.putString(key, "")
        if (key == SettingsKeys.SAVE_PATH_VIDEO) {
            SharedPreferencesUtil.putString(SettingsKeys.SAVE_PATH_VIDEO_ACTIVE, "")
            FileUtil.invalidateVideoDirProbeCache()
        }
        MsgUtil.showMsg(getString(R.string.msg_storage_path_reset, defaultPath.toString()))
        rebuild("download")
    }

    private fun nav(
        iconRes: Int,
        title: String,
        desc: String,
        onLongClick: ((View) -> Boolean)? = null,
        onClick: (View) -> Unit
    ) {
        sections.add(SettingSection("nav", title, "", desc, "", SettingsAdapter.NavExtra(iconRes, onClick, onLongClick)))
    }

    private fun title(text: String) {
        sections.add(SettingSection("title", text, "", "", ""))
    }

    private fun note(desc: String) {
        sections.add(SettingSection("note", "", "", desc, ""))
    }

    /**
     * 一行开关。
     *
     * [enabled] 是「当前能不能动」的展示判断（默认能动）：false 时整行灰掉、不许勾，但**不改存档值**
     * ——典型用法是非大会员时的「每日自动领取大会员经验」，会员续回来后用户原来的选择还在。
     * 参数顺序把 [onChange] 留在最后：全仓既有写法都是尾随 lambda，中间插一个带默认值的参数不会打断它。
     */
    private fun switch(
        name: String,
        desc: String?,
        key: String,
        default: Boolean,
        enabled: Boolean = true,
        onChange: ((Boolean) -> Unit)? = null
    ) {
        val extra = if (onChange != null) SettingsAdapter.SwitchExtra(onChange = onChange) else null
        val section = SettingSection("switch", name, key, desc ?: "", default.toString(), extra)
        section.enabled = enabled
        sections.add(section)
    }

    private fun input(name: String, desc: String?, key: String, type: String, default: String, save: ((String) -> Unit)? = null) {
        val extra = if (save != null) SettingsAdapter.InputExtra(save) else null
        sections.add(SettingSection(type, name, key, desc ?: "", default, extra))
    }

    private fun listChoose(
        name: String,
        desc: String?,
        key: String,
        default: String,
        displayNames: List<String>,
        actualValues: List<String>,
        onSelect: ((String, String) -> Unit)? = null
    ) {
        sections.add(
            SettingSection(
                "list_choose", name, key, desc ?: "", default,
                SettingsAdapter.ListChooseHolder.ListChooseExtra(displayNames, actualValues, onSelect)
            )
        )
    }

    private fun button(text: String, onClick: (View) -> Unit) {
        sections.add(SettingSection("button", text, "", "", "", SettingsAdapter.ButtonExtra(onClick)))
    }

    // ==================== 各分组构建方法 ====================

    private fun buildAccountGroup() {
        val mid = SharedPreferencesUtil.getLong(SettingsKeys.MID, 0)
        if (mid == 0L) {
            nav(R.drawable.icon_menu_person, "登录", "使用哔哩哔哩账号登录") {
                val intent = Intent()
                if (Build.VERSION.SDK_INT >= 19)
                    intent.setClass(this, LoginActivity::class.java)
                else {
                    intent.setClass(this, SpecialLoginActivity::class.java)
                    intent.putExtra("login", true)
                }
                startActivity(intent)
            }
        }
        nav(R.drawable.icon_setting_people, "账号切换", "管理已保存的账号，快速切换登录") {
            startActivity(Intent(this, AccountSwitchActivity::class.java))
        }
        if (mid != 0L) {
            nav(R.drawable.icon_setting_idcard, "查看登录信息", "查看当前账号的登录信息，用于在另外的哔哩终端中特殊登录") {
                val intent = Intent()
                intent.setClass(this, SpecialLoginActivity::class.java)
                intent.putExtra("login", false)
                startActivity(intent)
            }
        }
        nav(R.drawable.icon_setting_key, "登录凭证状态", "查看 Cookie、Token 等登录凭证状态") {
            showCredentialsStatus()
        }
        // 26.11.29（P3）：本地审计日志。只记「什么动作、哪个账号、什么时候」，不记任何凭据
        nav(
            R.drawable.icon_setting_history,
            getString(R.string.settingtext_settinggroupactivity_095),
            getString(R.string.settingtext_settinggroupactivity_096)
        ) {
            startActivity(Intent(this, AccountAuditActivity::class.java))
        }
        nav(
            R.drawable.icon_setting_trash,
            getString(R.string.settingtext_settinggroupactivity_097),
            getString(R.string.settingtext_settinggroupactivity_098)
        ) {
            TerminalDialog.confirm(
                this,
                getString(R.string.account_audit_clear_title),
                getString(R.string.account_audit_clear_message),
                confirmText = getString(R.string.account_audit_clear_confirm)
            ) {
                AccountAuditLog.clear()
                MsgUtil.showMsg(getString(R.string.account_audit_cleared))
            }.show()
        }

        // ==================== 大会员（26.12.12） ====================
        // 「每日自动领取大会员经验」：非大会员时这一行**灰掉、不许勾**（用户明确要求）。
        // 判据与清晰度锁态同源（AccountStateStore，nav 的 vip.status）；先按本地缓存画，
        // 再在后台问一次真实状态，变了才重建这一页——打开设置页不该等网络。
        title(getString(R.string.setting_vip_group_title))
        val vip = AccountStateStore.cached().vip
        switch(
            getString(R.string.setting_vip_experience_auto_name),
            getString(
                if (vip) R.string.desc_vip_experience_auto_claim
                else R.string.desc_vip_experience_auto_claim_not_vip
            ),
            SettingsKeys.VIP_EXPERIENCE_AUTO_CLAIM,
            VipDailyExperience.DEFAULT_ENABLED,
            enabled = vip
        )
        refreshVipExperienceRow()
    }

    /**
     * 后台问一次真实的大会员状态，和本地缓存不一致时重建「账号与登录」这一页。
     *
     * 每个页面实例只问一次（[vipStateRefreshed]）：否则开关一勾就 `rebuild("account")`，
     * 又会再进这里、再发一次 nav 请求。
     *
     * 未登录时直接不问——`AccountStateStore.refresh` 没有凭证本来就会退成未登录。
     */
    private fun refreshVipExperienceRow() {
        if (vipStateRefreshed) return
        if (SharedPreferencesUtil.getLong(SettingsKeys.MID, 0L) == 0L) return
        vipStateRefreshed = true
        val before = AccountStateStore.cached().vip
        CenterThreadPool.run {
            val after = AccountStateStore.refresh()
            if (after.vip == before) return@run
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                rebuild("account")
            }
        }
    }

    /** 以对话框展示当前登录凭证状态（调试信息，原在个人页底部，已迁移至此）。 */
    private fun showCredentialsStatus() {
        val cookies = SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, "")
        val accessToken = SharedPreferencesUtil.getString(SharedPreferencesUtil.access_key, "")
        val mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)
        // 显示"当前有效"的 csrf，而不是登录时的快照，否则这里的自检结果会误导排查
        val csrf = NetWorkUtil.currentCsrf()
        val refreshToken = SharedPreferencesUtil.getString(SharedPreferencesUtil.refresh_token, "")

        val sb = StringBuilder()
        sb.append(if (cookies.isNotEmpty()) "Cookie：已获取" + if (cookies.contains("SESSDATA=")) "（含SESSDATA）" else "" else "Cookie：未获取").append("\n")
        sb.append(if (accessToken.isNotEmpty()) "Access Token：已获取（${accessToken.take(8)}...）" else "Access Token：未获取（请使用TV端扫码登录）").append("\n")
        sb.append(if (mid > 0) "UID：$mid" else "UID：未登录").append("\n")
        sb.append(if (csrf.isNotEmpty()) "CSRF Token：已获取" else "CSRF Token：未获取").append("\n")
        sb.append(if (refreshToken.isNotEmpty()) "Refresh Token：已获取（${refreshToken.take(8)}...）" else "Refresh Token：未获取")
        MsgUtil.showText(SettingText.resolve(this, "登录凭证状态"), sb.toString())
    }

    // ==================== 界面与外观（数据树驱动） ====================

    /**
     * 「界面与外观」页：只有 5 个入口。
     *
     * 以前这一页把「外观设置 / 布局适配」两个二级入口和 5 个开关混排，用户分不清哪行是二级页、哪行是就地开关。
     * 现在一层只做一件事：这一页只回答「想改哪一块」，条目全在 [AppearanceTree] 里，
     * 页面、搜索索引都从那张表派生。
     */
    private fun buildUiEntryGroup() {
        for (group in AppearanceTree.GROUPS) {
            val groupTitle = getString(group.title)
            nav(group.icon, groupTitle, getString(group.desc)) {
                startActivity(Intent(this, SettingGroupActivity::class.java).apply {
                    putExtra("group_type", group.id)
                    putExtra("group_title", groupTitle)
                })
            }
        }
    }

    /** 树里任一分组页的条目，全部来自 [AppearanceTree.nodesOf]。 */
    private fun buildTreeGroup(groupId: String) {
        for (node in AppearanceTree.nodesOf(groupId)) {
            if (gateOpen(node.gate)) renderNode(node)
        }
    }

    private fun gateOpen(gate: AppearanceTree.Gate): Boolean = when (gate) {
        AppearanceTree.Gate.ALWAYS -> true
        AppearanceTree.Gate.ISLAND_ENABLED -> IslandPolicy.FEATURE_ENABLED
    }

    private fun renderNode(node: AppearanceTree.Node) {
        val name = getString(node.title)
        val desc = descOf(node)
        when (node.kind) {
            AppearanceTree.Kind.TITLE -> title(name)
            AppearanceTree.Kind.SWITCH -> switch(name, desc, node.key, node.default.toBoolean()) { checked ->
                onSwitchEffect(node, checked)
            }
            AppearanceTree.Kind.LIST -> {
                val options = optionsOf(node.options)
                listChoose(
                    name, desc, node.key, node.default,
                    options.first, options.second
                ) { oldValue, newValue -> onListEffect(node, oldValue, newValue) }
            }
            AppearanceTree.Kind.INPUT_INT,
            AppearanceTree.Kind.INPUT_FLOAT,
            AppearanceTree.Kind.INPUT_TEXT -> {
                // 没有 effect 的输入框交给 SettingsAdapter 直接落盘；有 effect 的自己接管（要夹取值范围）
                val save: ((String) -> Unit)? = if (node.effect == AppearanceTree.Effect.NONE) null
                else { raw: String -> onInputEffect(node, raw) }
                input(name, desc, node.key, node.kind.sectionType, defaultOf(node), save)
            }
            AppearanceTree.Kind.PAIR_INT -> sections.add(
                SettingSection(
                    "pair_input", name, node.key, desc ?: "", "0",
                    SettingsAdapter.PairInputExtra(node.key, node.key2, 0, 0) { which, raw ->
                        onPairInput(node, which, raw)
                    }
                )
            )
            AppearanceTree.Kind.TRIPLE_INT -> sections.add(
                SettingSection(
                    "triple_input", name, node.key, desc ?: "", "0",
                    SettingsAdapter.TripleInputExtra(
                        node.key, node.key2, node.key3, 0, 0, 0
                    ) { which, raw -> onTripleInput(node, which, raw) }
                )
            )
            AppearanceTree.Kind.NAV -> nav(node.icon, name, desc ?: "") { onNavEffect(node) }
            AppearanceTree.Kind.BUTTON -> button(name) { onButtonEffect(node) }
        }
    }

    private fun descOf(node: AppearanceTree.Node): String? = when (node.dynDesc) {
        AppearanceTree.DynDesc.FONT_SIZE_SCALE ->
            getString(R.string.setting_font_size_scale_current, currentFontSizeScale().toString())
        AppearanceTree.DynDesc.CURRENT_FONT -> FontStyle.currentFileName()
            ?.let { getString(R.string.setting_font_current, it) }
            ?: getString(R.string.settingtext_settinggroupactivity_039)
        AppearanceTree.DynDesc.BACKGROUND_STATE -> {
            val count = BackgroundImage.paths().size
            when {
                count <= 0 -> getString(R.string.appearance_background_current_off)
                // 只有一张时谈不上「每次启动换一张」，说了就是假话
                count == 1 -> getString(R.string.appearance_background_current_on_single)
                else -> getString(R.string.appearance_background_current_on_multi, count)
            }
        }
        // 开屏文字这一行不再显示固定的说明，而是「当前文案」压成一行（换行显示为 ⏎），
        // 用户点进去之前就能确认自己上次写了什么（反馈 #471）
        AppearanceTree.DynDesc.SPLASH_TEXT -> SplashTextPolicy.displayLine(
            SharedPreferencesUtil.getString(
                SettingsKeys.SPLASH_TEXT,
                getString(R.string.setting_splash_text_default)
            )
        )
        AppearanceTree.DynDesc.NONE -> if (node.desc != 0) getString(node.desc) else null
    }

    private fun defaultOf(node: AppearanceTree.Node): String = when (node.effect) {
        // 开屏文字的默认值原先写死在代码里，现在收进 strings.xml
        AppearanceTree.Effect.SPLASH_TEXT -> getString(R.string.setting_splash_text_default)
        else -> node.default
    }

    /** 各 list_choose 的（显示名, 实际值）。 */
    private fun optionsOf(options: AppearanceTree.Options): Pair<List<String>, List<String>> = when (options) {
        AppearanceTree.Options.COLOR_MODE -> ColorMode.DISPLAY_NAMES to ColorMode.VALUES
        AppearanceTree.Options.THEME -> listOf(
            UiText.of("B站粉"), "知乎蓝", "爱奇艺绿", "紫色空灵", "五彩斑斓", "经典灰", "经典终端"
        ) to listOf(
            ColorScheme.THEME_BILIBILI_PINK,
            ColorScheme.THEME_ZHIHU_BLUE,
            ColorScheme.THEME_IQIYI_GREEN,
            ColorScheme.THEME_PURPLE_FANTASY,
            ColorScheme.THEME_RAINBOW_FANTASY,
            ColorScheme.THEME_CLASSIC_GRAY,
            ColorScheme.THEME_CLASSIC_TERMINAL
        )
        AppearanceTree.Options.UI_STYLE -> UiStyle.DISPLAY_NAMES to UiStyle.VALUES
        AppearanceTree.Options.MENU_STYLE -> MenuStyle.DISPLAY_NAMES to MenuStyle.VALUES
        AppearanceTree.Options.CORNER -> CornerStyle.DISPLAY_NAMES to CornerStyle.VALUES
        AppearanceTree.Options.CARD_STROKE -> CardStrokeStyle.DISPLAY_NAMES to CardStrokeStyle.VALUES
        AppearanceTree.Options.TEXT_SPACING -> TextLineSpacing.DISPLAY_NAMES to TextLineSpacing.VALUES
        AppearanceTree.Options.CARD_STYLE -> CardStyle.DISPLAY_NAMES to CardStyle.VALUES
        AppearanceTree.Options.AMBIENT_SOURCE ->
            resources.getStringArray(R.array.ambient_glow_source_names).toList() to AmbientGlow.SOURCE_VALUES
        AppearanceTree.Options.GLASS_PRESET -> GlassPreset.DISPLAY_NAMES to GlassPreset.VALUES
        AppearanceTree.Options.BG_FIT -> listOf(
            getString(R.string.appearance_background_fit_cover),
            getString(R.string.appearance_background_fit_contain)
        ) to listOf(BackgroundImage.FIT_COVER, BackgroundImage.FIT_CONTAIN)
        AppearanceTree.Options.BG_SCRIM -> listOf(
            getString(R.string.appearance_background_scrim_0),
            getString(R.string.appearance_background_scrim_25),
            getString(R.string.appearance_background_scrim_50),
            getString(R.string.appearance_background_scrim_75)
        ) to BackgroundImage.SCRIM_PERCENTS.map { it.toString() }
        AppearanceTree.Options.NONE -> emptyList<String>() to emptyList()
    }

    // ---- 节点副作用：落盘由 SettingsAdapter / applyListChooseResult 负责，这里只做联动 ----

    /**
     * 开关行专用重建（反馈 #447）。
     *
     * `recreate()` 会销毁整棵视图树，连 M3 开关自己那 200ms 上下的轨道/圆点过渡一起吞掉，
     * 用户看到的就是「瞬开瞬关 + 一个白色刷新圈」。推迟到过渡播完再重建。
     *
     * 连点保护写在 [pendingRecreate] 上而不是 `removeCallbacks`：两个开关在 280ms 内各点一下时，
     * 应当只重建一次、按第二次的值渲染；撤销前一次反而会让第一次的重建彻底丢掉。
     */
    private fun recreateAfterSwitchAnim() {
        if (pendingRecreate) return
        pendingRecreate = true
        window.decorView.postDelayed({
            pendingRecreate = false
            if (!isFinishing && !isDestroyed) {
                Logu.d("settings", "recreate after switch anim")
                recreate()
            }
        }, SWITCH_ANIM_REBUILD_DELAY_MS)
    }

    private fun onSwitchEffect(node: AppearanceTree.Node, checked: Boolean) {
        when (node.effect) {
            // 开关本身已由 SettingsAdapter 落盘；再走一次门面是为了递增外观版本号，让返回栈里的页面一起重建
            AppearanceTree.Effect.AMBIENT_GLOW -> {
                AppearanceManager.setAmbientGlow(checked)
                recreateAfterSwitchAnim()
            }
            AppearanceTree.Effect.GLASS -> {
                AppearanceManager.setGlassComponents(checked)
                recreateAfterSwitchAnim()
            }
            // 圆屏开关会连带改边距，而边距现在和开关同页（同一行的两个输入框），必须刷新
            AppearanceTree.Effect.ROUND_MODE -> {
                applyRoundMode(checked)
                refresh()
                if (checked) MsgUtil.showMsg(getString(R.string.msg_settinggroupactivity_003))
            }
            AppearanceTree.Effect.ROUND_LIST -> {
                onRoundListToggled(checked)
                refresh()
            }
            AppearanceTree.Effect.IMMERSIVE -> ImmersiveMode.apply(this)
            AppearanceTree.Effect.PAGE_MOTION -> PageMotion.apply(this)
            else -> Unit
        }
    }

    private fun onListEffect(node: AppearanceTree.Node, oldValue: String, newValue: String) {
        when (node.effect) {
            AppearanceTree.Effect.COLOR_MODE -> if (oldValue != newValue) {
                AppearanceManager.setColorMode(newValue)
                // 全局 context（Toast / Glide 占位图等用它取资源）按新模式重建
                BiliTerminal.context = BiliTerminal.getFitDisplayContext(applicationContext)
                // 通知 AppCompat 切换夜间位：所有 AppCompat 页面（含本页）会被它自动重建
                ColorMode.applyGlobal()
            }
            AppearanceTree.Effect.THEME -> if (oldValue != newValue) {
                AppearanceManager.setTheme(newValue)
                recreate()
            }
            AppearanceTree.Effect.UI_STYLE -> if (oldValue != newValue) {
                AppearanceManager.setUiStyle(newValue)
                recreate()
            }
            AppearanceTree.Effect.MENU_STYLE -> if (oldValue != newValue) {
                AppearanceManager.setMenuStyle(newValue)
                recreate()
            }
            AppearanceTree.Effect.CORNER -> if (oldValue != newValue) {
                AppearanceManager.setCornerRadius(newValue)
                recreate()
            }
            AppearanceTree.Effect.CARD_STROKE -> if (oldValue != newValue) {
                AppearanceManager.setCardStroke(newValue)
                recreate()
            }
            AppearanceTree.Effect.TEXT_SPACING -> if (oldValue != newValue) {
                AppearanceManager.setTextLineSpacing(newValue)
                recreate()
            }
            AppearanceTree.Effect.CARD_STYLE -> if (oldValue != newValue) {
                // 卡片布局在条目 inflate 时决定，改完必须重建页面；其它已创建的列表靠外观版本号在 onResume 重建
                AppearanceManager.setVideoCardStyle(newValue)
                recreate()
            }
            AppearanceTree.Effect.AMBIENT_GLOW_SOURCE -> if (oldValue != newValue) {
                AppearanceManager.setAmbientGlowSource(newValue)
                recreate()
            }
            AppearanceTree.Effect.GLASS_PRESET -> if (oldValue != newValue) {
                AppearanceManager.setGlassPreset(newValue)
                recreate()
            }
            AppearanceTree.Effect.BG_FIT -> {
                AppearanceManager.setBackgroundFit(newValue)
                recreate()
            }
            AppearanceTree.Effect.BG_SCRIM -> {
                AppearanceManager.setBackgroundScrim(BackgroundImage.coerceScrimPercent(newValue))
                recreate()
            }
            else -> Unit
        }
    }

    private fun onInputEffect(node: AppearanceTree.Node, raw: String) {
        when (node.effect) {
            AppearanceTree.Effect.TOPBAR_HEIGHT -> UiScaleInput.parseTopbarHeight(raw)?.let {
                SharedPreferencesUtil.putInt(SettingsKeys.TOPBAR_HEIGHT, TopbarHeightPolicy.clampDp(it))
            }
            // 界面大小（倍率）与设置 Density（绝对值）各写各的键，和改造前逐字一致：
            // 渲染层绝对 Density 优先于倍率（`UiScaleInput.resolveDensityDpi`），所以这里不做任何归位。
            AppearanceTree.Effect.UI_SIZE -> {
                val dpiScale = raw.toFloatOrNull() ?: return
                if (dpiScale in 0.25f..5.0f) {
                    SharedPreferencesUtil.putFloat(SettingsKeys.DPI, dpiScale)
                    BiliTerminal.DPI_FORCE_CHANGE = true
                }
            }
            // -1 是「恢复默认」的哨兵值，必须放行：这个框的默认值本身就是 -1，以前这里只认
            // `>= 72`，于是用户照着默认值输入 -1 会被静默丢弃、存档永远停在旧值（线上反馈
            // 「默认是 -1，可是设置不回去了」）。取值口径统一由 UiScaleInput.parseDensity 判定。
            AppearanceTree.Effect.UI_DENSITY -> UiScaleInput.parseDensity(raw)?.let { density ->
                // 不置 DPI_FORCE_CHANGE：换算结果与基线不同本来就会重建（与改造前一致）
                SharedPreferencesUtil.putInt(SettingsKeys.DENSITY, density)
            }
            else -> Unit
        }
    }

    /** 边距一行两个输入框：which=0 横向、1 纵向。超过 30 不保存（与旧实现一致，另挡掉负数）。 */
    /**
     * 启动开屏文字编辑器（反馈 #471）。
     *
     * 这一页只是本地编辑器：不请求接口、不读登录态（[WriteReplyActivity] 的登录闸门给这个模式让路），
     * 确定后由它自己把文字写进 [SettingsKeys.SPLASH_TEXT]，回来重画这一行。
     */
    private fun launchSplashTextEditor() {
        splashTextLauncher.launch(
            Intent(this, WriteReplyActivity::class.java)
                .putExtra(WriteReplyActivity.EXTRA_SPLASH_TEXT, true)
        )
    }

    private fun onPairInput(node: AppearanceTree.Node, which: Int, raw: String) {
        val value = raw.toIntOrNull() ?: return
        if (value !in 0..30) return
        SharedPreferencesUtil.putInt(if (which == 0) node.key else node.key2, value)
    }

    /**
     * 「界面边距」一行三个输入框（反馈 #480）：which=0 横向、1 上边距、2 下边距。
     *
     * 与 [onPairInput] 同一套门槛：超过 30 不保存（另挡掉负数与解析失败），三格各写各的键。
     */
    private fun onTripleInput(node: AppearanceTree.Node, which: Int, raw: String) {
        val value = raw.toIntOrNull() ?: return
        if (value !in 0..30) return
        val key = when (which) {
            0 -> node.key
            1 -> node.key2
            else -> node.key3
        }
        SharedPreferencesUtil.putInt(key, value)
    }

    private fun onNavEffect(node: AppearanceTree.Node) {
        when (node.effect) {
            AppearanceTree.Effect.PICK_FONT -> pickFontFile()
            AppearanceTree.Effect.FONT_SIZE_SCALE -> showFontSizeScaleDialog()
            AppearanceTree.Effect.FONT_DOWNLOAD -> showFontDownloadDialog()
            AppearanceTree.Effect.PICK_BACKGROUND -> pickBackgroundImage()
            AppearanceTree.Effect.MANAGE_BACKGROUND ->
                backgroundManageLauncher.launch(Intent(this, BackgroundImagesActivity::class.java))
            AppearanceTree.Effect.OPEN_ISLAND -> startActivity(
                Intent(this, SettingGroupActivity::class.java).apply {
                    putExtra("group_type", GROUP_ISLAND)
                    putExtra("group_title", getString(node.title))
                }
            )
            // 开屏文字改走写评论页那套编辑器（能换行、有确定），见 launchSplashTextEditor
            AppearanceTree.Effect.SPLASH_TEXT -> launchSplashTextEditor()
            else -> Unit
        }
    }

    private fun onButtonEffect(node: AppearanceTree.Node) {
        when (node.effect) {
            AppearanceTree.Effect.CLEAR_BACKGROUND -> clearBackgroundImage()
            AppearanceTree.Effect.RESTORE_FONT -> restoreSystemFont()
            AppearanceTree.Effect.RESET_LAYOUT -> resetLayout()
            AppearanceTree.Effect.OPEN_PREVIEW -> startActivity(Intent(this, UIPreviewActivity::class.java))
            else -> Unit
        }
    }

    private fun currentFontSizeScale(): Float = UiScaleInput.validFontScale(
        SharedPreferencesUtil.getFloat(SettingsKeys.FONT_SIZE_SCALE, UiScaleInput.FONT_SCALE_DEFAULT)
    )

    private fun showFontSizeScaleDialog() {
        TerminalDialog.input(
            this,
            title = getString(R.string.setting_font_size_scale),
            hint = getString(R.string.setting_font_size_scale_hint),
            initialText = currentFontSizeScale().toString(),
            confirmText = getString(android.R.string.ok),
            validate = { raw ->
                if (UiScaleInput.parseFontScale(raw) == null) getString(R.string.setting_font_size_scale_invalid)
                else null
            }
        ) { raw ->
            val newValue = UiScaleInput.parseFontScale(raw) ?: return@input
            if (newValue != currentFontSizeScale()) {
                SharedPreferencesUtil.putFloat(SettingsKeys.FONT_SIZE_SCALE, newValue)
                BiliTerminal.context = BiliTerminal.getFitDisplayContext(applicationContext)
                recreate()
            }
        }.show()
    }

    /** 「布局与尺寸」页底的恢复默认：尺寸类全部回默认，灵动岛与外观类不动。 */
    private fun resetLayout() {
        val fontChanged = currentFontSizeScale() != UiScaleInput.FONT_SCALE_DEFAULT
        SharedPreferencesUtil.putInt(SettingsKeys.PADDING_H, 0)
        SharedPreferencesUtil.putInt(SettingsKeys.PADDING_TOP, 0)
        SharedPreferencesUtil.putInt(SettingsKeys.PADDING_BOTTOM, 0)
        SharedPreferencesUtil.putFloat(SettingsKeys.DPI, 1.0f)
        SharedPreferencesUtil.putFloat(SettingsKeys.FONT_SIZE_SCALE, UiScaleInput.FONT_SCALE_DEFAULT)
        SharedPreferencesUtil.putInt(SettingsKeys.DENSITY, -1)
        SharedPreferencesUtil.putBoolean(SettingsKeys.UI_ROUND, false)
        SharedPreferencesUtil.putInt(SettingsKeys.TOPBAR_HEIGHT, TopbarHeightPolicy.DEFAULT_DP)
        SharedPreferencesUtil.putBoolean(SettingsKeys.UI_IMMERSIVE_FULLSCREEN, true)
        BiliTerminal.DPI_FORCE_CHANGE = true
        rebuild(AppearanceTree.GROUP_LAYOUT)
        ImmersiveMode.apply(this)
        if (fontChanged) {
            BiliTerminal.context = BiliTerminal.getFitDisplayContext(applicationContext)
            recreate()
        }
        MsgUtil.showMsg(getString(R.string.msg_settinggroupactivity_002))
    }

    /**
     * 打开 / 关闭「圆屏适配」（`player_ui_round`）的**全部**副作用：开关本身 + 配套边距。
     *
     * 本页的「圆屏适配」开关与「实验室 → 圆屏列表」的联动都走这里，别各写一份。
     * 边距不是可选项：`RoundInsets.compute` 只按「界面边距」的百分比算留白，圆屏开关本身
     * 只多让出底部 3%，只写 `putBoolean` 的话页面几乎看不出变化——那正是「开了和没开一样」
     * 的一半来源。
     *
     * 配套边距（反馈 #480 起三格）：横向 5、上边距 3、下边距 0。下边距刻意留 0——圆屏开关
     * 自己已经让出底部 3%（ROUND_EXTRA_BOTTOM_RATIO），再叠一个 3 就是重复算一次。
     */
    private fun applyRoundMode(enabled: Boolean) {
        SharedPreferencesUtil.putBoolean(SettingsKeys.UI_ROUND, enabled)
        SharedPreferencesUtil.putInt(SettingsKeys.PADDING_H, if (enabled) 5 else 0)
        SharedPreferencesUtil.putInt(SettingsKeys.PADDING_TOP, if (enabled) 3 else 0)
        SharedPreferencesUtil.putInt(SettingsKeys.PADDING_BOTTOM, 0)
    }

    /**
     * 「实验室 → 圆屏列表」开关的联动（反馈 #172）。
     *
     * 打开「圆屏列表」时顺带打开「圆屏适配」——后者是 `RoundListEffect.isEnabled` 的前置条件，
     * 用户只开前者时效果恒不生效。**关掉「圆屏列表」不回退「圆屏适配」**（用户可能本来就要圆屏）。
     * 判据在 [RoundListSwitchPolicy]（纯函数，有单测），这里只负责写盘与提示。
     *
     * 两个开关现在同处「布局与尺寸」页（圆屏列表已从「高级与实验」挪过来），所以开关回调里会 `refresh()`，
     * 让另一行跟着变。
     */
    private fun onRoundListToggled(enabled: Boolean) {
        val roundMode = SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROUND, false)
        if (!RoundListSwitchPolicy.turnsOnRoundMode(roundMode, enabled)) return
        applyRoundMode(true)
        MsgUtil.showMsg(getString(R.string.msg_round_list_enable_round_mode))
    }

    /**
     * 「灵动岛设置」二级页（26.11.14，入口在「布局与尺寸」页末尾）。
     *
     * 三层优先级由 `IslandPolicy` 管：播放/下载常驻，未读/公告/低电短播，平时时间 + 电量并排。
     * 这里只管「显示哪几类」与「轮换多少秒」，状态机规则一律不进设置页。
     */
    private fun buildIslandGroup() {
        title(getString(R.string.island_setting_section_switch))
        switch(
            getString(R.string.setting_topbar_island),
            getString(R.string.desc_setting_topbar_island),
            SettingsKeys.TOPBAR_ISLAND,
            false
        )

        title(getString(R.string.island_setting_section_filter))
        switch(
            getString(R.string.island_setting_playing),
            getString(R.string.island_setting_playing_desc),
            SettingsKeys.ISLAND_PLAYING,
            true
        )
        switch(
            getString(R.string.island_setting_downloading),
            getString(R.string.island_setting_downloading_desc),
            SettingsKeys.ISLAND_DOWNLOADING,
            true
        )
        switch(
            getString(R.string.island_setting_unread),
            getString(R.string.island_setting_unread_desc),
            SettingsKeys.ISLAND_UNREAD,
            true
        )
        switch(
            getString(R.string.island_setting_battery),
            getString(R.string.island_setting_battery_desc),
            SettingsKeys.ISLAND_BATTERY,
            true
        )
        switch(
            getString(R.string.island_setting_announcement),
            getString(R.string.island_setting_announcement_desc),
            SettingsKeys.ISLAND_ANNOUNCEMENT,
            true
        )

        title(getString(R.string.island_setting_section_rotate))
        listChoose(
            getString(R.string.island_setting_rotate_name),
            getString(R.string.island_setting_rotate_desc),
            SettingsKeys.ISLAND_ROTATE,
            IslandPolicy.ROTATE_DEFAULT_MS.toString(),
            listOf(
                getString(R.string.island_setting_rotate_off),
                getString(R.string.island_setting_rotate_3s),
                getString(R.string.island_setting_rotate_5s),
                getString(R.string.island_setting_rotate_10s)
            ),
            IslandPolicy.ROTATE_OPTIONS_MS.map { it.toString() }
        )
    }

    /** 打开内置文件管理器挑选字体文件（只列 ttf/otf/ttc）。 */
    private fun pickFontFile() {
        try {
            fontPickerLauncher.launch(FileBrowserActivity.pickFont(this))
        } catch (e: Throwable) {
            // 理论上内置页面一定起得来；留着兜底，避免个别 ROM 拦了 activity 启动导致直接崩
            MsgUtil.showMsg(getString(R.string.msg_settinggroupactivity_004))
        }
    }

    /** 删除已安装字体并回到系统字体。未装字体时只提示，不做多余的重建。 */
    private fun restoreSystemFont() {
        if (!FontStyle.hasCustomFont()) {
            MsgUtil.showMsg(getString(R.string.msg_settinggroupactivity_005))
            return
        }
        FontStyle.clear(this)
        MsgUtil.showMsg(getString(R.string.msg_settinggroupactivity_006))
        rebuild(AppearanceTree.GROUP_BACKDROP)
        recreate()
    }

    // ==================== 从链接下载字体（反馈 #272） ====================

    /** 正在下载时挡住重复入口：两次并发写同一个临时文件会把半截文件装成字体。 */
    private var fontDownloadRunning = false

    /** 进度弹窗句柄；下载结束前一直是这一个，避免回调打到已关闭的旧弹窗上。 */
    private var fontDownloadProgress: TerminalDialog.Progress? = null

    /**
     * 取消标志。UI 线程（点空白 / 返回键）置位，下载线程每读一块前读一次。
     *
     * 用 volatile 而不是加锁：只有一个布尔位，读到自己人写的值就够了，不值得为它引入同步开销。
     */
    @Volatile
    private var fontDownloadCanceled = false

    /** 弹输入框让用户填字体直链。 */
    private fun showFontDownloadDialog() {
        if (fontDownloadRunning) {
            MsgUtil.showMsg(getString(R.string.font_download_err_busy))
            return
        }
        TerminalDialog.input(
            this,
            title = getString(R.string.font_download_title),
            hint = getString(R.string.font_download_hint),
            confirmText = getString(R.string.font_download_confirm)
        ) { text -> startFontDownload(text) }.show()
    }

    /** 校验链接 → 起进度弹窗 → 子线程下载 → 回主线程装字体。 */
    private fun startFontDownload(raw: String) {
        when (FontDownloadPolicy.check(raw)) {
            null -> Unit
            FontDownloadPolicy.Reject.EMPTY -> {
                MsgUtil.showMsg(getString(R.string.font_download_err_empty))
                return
            }
            FontDownloadPolicy.Reject.TOO_LONG -> {
                MsgUtil.showMsg(getString(R.string.font_download_err_too_long))
                return
            }
            FontDownloadPolicy.Reject.NOT_HTTPS -> {
                MsgUtil.showMsg(getString(R.string.font_download_err_https))
                return
            }
            FontDownloadPolicy.Reject.NO_HOST -> {
                MsgUtil.showMsg(getString(R.string.font_download_err_host))
                return
            }
        }
        val url = raw.trim()
        fontDownloadRunning = true
        fontDownloadCanceled = false
        val progress = TerminalDialog.progress(
            this,
            title = getString(R.string.font_download_title),
            message = getString(R.string.font_download_connecting)
        ) { fontDownloadCanceled = true }
        fontDownloadProgress = progress
        progress.show()

        CenterThreadPool.run {
            val temp = File(cacheDir, "font_download.tmp")
            temp.delete()
            var lastPercent = -2
            val fail = FontDownloader.download(
                url = url,
                dest = temp,
                onProgress = { percent ->
                    if (percent != lastPercent) {
                        lastPercent = percent
                        val text = if (percent < 0) {
                            getString(R.string.font_download_progress_unknown)
                        } else {
                            getString(R.string.font_download_progress, percent)
                        }
                        CenterThreadPool.runOnUiThread { fontDownloadProgress?.update(text) }
                    }
                },
                isCanceled = { fontDownloadCanceled }
            )
            // 下载成功就交给 FontStyle 原有的安装链：它自己读文件头验魔数、限 32MB、
            // 拷进私有目录并落盘路径。ContentResolver 支持 file:// 方案，所以 Uri.fromFile 就够，
            // 不需要为一个临时文件再写一个 provider。
            val installError = if (fail == null) FontStyle.install(this, Uri.fromFile(temp)) else null
            temp.delete()
            CenterThreadPool.runOnUiThread {
                fontDownloadProgress?.dismiss()
                fontDownloadProgress = null
                fontDownloadRunning = false
                val message = when {
                    fail == FontDownloader.Fail.CANCELED -> getString(R.string.font_download_canceled)
                    fail == FontDownloader.Fail.SERVER -> getString(R.string.font_download_err_server)
                    fail == FontDownloader.Fail.NETWORK -> getString(R.string.font_download_err_network)
                    fail == FontDownloader.Fail.EMPTY -> getString(R.string.font_download_err_empty_file)
                    fail == FontDownloader.Fail.TOO_LARGE -> getString(R.string.font_download_err_too_large)
                    installError != null -> getString(R.string.font_download_failed, installError)
                    else -> getString(R.string.font_download_done)
                }
                MsgUtil.showMsg(message)
                // 与「选择字体文件」成功后同一条路：重建分组 + 重建界面，让新字体立刻生效
                if (fail == null && installError == null) {
                    rebuild(AppearanceTree.GROUP_BACKDROP)
                    recreate()
                }
            }
        }
    }

    /**
     * 打开内置选图页挑选背景图（页内「系统选择器」仍可退回原来的 `ACTION_GET_CONTENT`）。
     *
     * **不要再直接拉 `ACTION_GET_CONTENT`**：手表上它多半落到文件管理器，要从存储根目录
     * 一层层点进 DCIM / Pictures，缩略图很小甚至没有——背景图这一入口漏掉了 #53 的统一改造，
     * 26.11.07 之后补齐。
     */
    private fun pickBackgroundImage() {
        try {
            // 多选：一次挑多张，加入列表（上限 10 张，超出淘汰最早的）
            backgroundPickerLauncher.launch(ImagePickerActivity.intentMulti(this))
        } catch (e: Throwable) {
            // 选图页就在本包内，正常不会触发；留兜底避免个别 ROM 的 Activity 启动限制
            MsgUtil.showMsg(getString(R.string.appearance_background_no_picker))
        }
    }

    /** 删除背景图并回到纯色 / 弥散光晕背景。没设置时只提示。 */
    private fun clearBackgroundImage() {
        if (!BackgroundImage.isEnabled()) {
            MsgUtil.showMsg(getString(R.string.appearance_background_none))
            return
        }
        BackgroundImage.clear(this)
        MsgUtil.showMsg(getString(R.string.appearance_background_cleared))
        rebuild(AppearanceTree.GROUP_BACKDROP)
        recreate()
    }

    private fun buildContentGroup() {
        nav(R.drawable.icon_menu_more, "菜单设置", "调整菜单顺序、将菜单项移入未启用") {
            startActivity(Intent(this, SettingMenuActivity::class.java))
        }
        nav(R.drawable.icon_setting_person_list, "我的页面设置", "调整「我的」页面入口顺序、将入口移入更多") {
            startActivity(Intent(this, SettingMySpaceActivity::class.java))
        }
        nav(R.drawable.icon_menu_search, "搜索设置", "搜索类别显示与排序") {
            startActivity(Intent(this, SettingSearchActivity::class.java))
        }
        nav(R.drawable.icon_setting_detail_page, "详情页设置", "视频详情页、专栏详情页等相关设置") {
            startActivity(Intent(this, SettingInfoActivity::class.java))
        }
        nav(R.drawable.icon_menu_message, "评论区设置", "关于评论区的一些设置选项") {
            startActivity(Intent(this, SettingRepliesActivity::class.java))
        }
        nav(R.drawable.icon_setting_sliders, "通用偏好", "一些特殊适配和特殊需求选项") {
            startActivity(Intent(this, SettingPrefActivity::class.java))
        }
    }

    /**
     * 通知设置。
     *
     * 用户反馈「各种新加的通知应该在设置里新增一个大类-通知设置来关闭他」——原先这两项埋在
     * 「内容与浏览 → 通用偏好 → 更新提醒」里，用户根本找不到，于是以为「新加的通知没法关」。
     *
     * **两个开关的键是既有的，没有新增 SP 键**（`private_msg_notify_enable` /
     * `bangumi_update_notify_enable`，两者默认值本来就是 `true`），所以老用户升级后不需要任何迁移：
     * 既不会丢设置，也不会被重新打开。旧位置（`SettingPrefActivity` 的「更新提醒」段）
     * 已同步移除，避免两个入口指向同一开关、状态还不同步。
     *
     * 这里只放「会让通知栏响」的开关；「新动态数量检查」「消息数量检查」等只影响应用内红点、
     * 不产生系统通知的项仍留在通用偏好，不搬过来——搬了会让用户以为关掉它们就不会有通知了。
     */
    private fun buildNotifyGroup() {
        title("通知开关")
        switch("新消息通知", getString(R.string.desc_private_msg_notify_enable),
            SettingsKeys.PRIVATE_MSG_NOTIFY_ENABLE, true)
        switch("追番更新提醒", getString(R.string.desc_bangumi_update_notify_enable),
            SettingsKeys.BANGUMI_UPDATE_NOTIFY_ENABLE, true)
        // 下载失败提示也会在通知栏响，与上面两项同属「通知开关」（原先误放在「低电量」组末尾）
        switch(getString(R.string.setting_download_fail_notify_name), getString(R.string.desc_download_fail_notify),
            SettingsKeys.DOWNLOAD_FAIL_NOTIFY_ENABLE, true)

        // 低电量提醒（26.12.08，语义对齐 cyq114514/Re-BiliTerminal）：电量掉到阈值以下发一条通知，
        // 插上电或回到「阈值+5%」以上才重置，避免在阈值边缘反复响。
        // 阈值以档位字符串存（"5".."30"），与参考实现一致；新功能默认开、默认 20%。
        title(getString(R.string.setting_battery_low_group_title))
        switch(getString(R.string.setting_battery_low_name), getString(R.string.desc_battery_low),
            SettingsKeys.BATTERY_LOW_ALERT_ENABLE, true)
        listChoose(getString(R.string.setting_battery_low_threshold_name),
            getString(R.string.desc_battery_low_threshold),
            SettingsKeys.BATTERY_LOW_THRESHOLD, "20",
            listOf(
                getString(R.string.battery_low_percent_5),
                getString(R.string.battery_low_percent_10),
                getString(R.string.battery_low_percent_15),
                getString(R.string.battery_low_percent_20),
                getString(R.string.battery_low_percent_30)
            ),
            listOf("5", "10", "15", "20", "30"))
    }

    /**
     * 伪装与安全（issue #22）。
     *
     * 三件事：总开关、样式、退出暗号。**默认全关**——开启后顶栏单击要等一个双击判定窗口
     * （见 `BaseActivity.setupTopbarDoubleTapDisguise`），不该让所有用户承担这个代价。
     *
     * 暗号必须走 `input_string` + 自校验后再落盘：`input_int` 会把 `1234` 存成 Int、
     * 读的时候又按 String 取，取不到就回退默认值——设置页显示的和实际用的会悄悄不一致。
     */
    private fun buildDisguiseGroup() {
        title(getString(R.string.text_setting_disguise_group))

        switch(
            getString(R.string.text_setting_disguise_enabled),
            getString(R.string.desc_setting_disguise_enabled),
            SettingsKeys.DISGUISE_ENABLED,
            DisguisePrefs.DEFAULT_ENABLED
        ) { isChecked ->
            if (isChecked) MsgUtil.showMsg(getString(R.string.msg_setting_disguise_hint))
        }

        // 静音 + 隐藏通知（26.12.13，默认开）：进入伪装页时把媒体音量置 0 并撤掉本应用通知。
        // 与总开关并列而不是套在里面：样式/暗号也都是平铺的，套一层会让这一项看起来要求"先开总开关"。
        switch(
            getString(R.string.text_setting_disguise_silent),
            getString(R.string.desc_setting_disguise_silent),
            SettingsKeys.DISGUISE_SILENT_ENABLED,
            DisguisePrefs.DEFAULT_SILENT_ENABLED
        )

        listChoose(
            getString(R.string.text_setting_disguise_style),
            getString(R.string.desc_setting_disguise_style),
            SettingsKeys.DISGUISE_STYLE,
            DisguisePrefs.DEFAULT_STYLE,
            listOf(
                getString(R.string.text_setting_disguise_style_calculator),
                getString(R.string.text_setting_disguise_style_bluetooth)
            ),
            listOf(DisguisePrefs.STYLE_CALCULATOR, DisguisePrefs.STYLE_BLUETOOTH)
        )

        input(
            getString(R.string.text_setting_disguise_code),
            getString(
                R.string.desc_setting_disguise_code,
                DisguisePrefs.CODE_MIN_LENGTH,
                DisguisePrefs.CODE_MAX_LENGTH
            ),
            SettingsKeys.DISGUISE_CODE,
            "input_digits",
            DisguisePrefs.DEFAULT_CODE
        ) { value ->
            // 只在合法时落盘；**不弹 toast**：这个回调是逐键触发的（SettingsAdapter 的 TextWatcher），
            // 每敲一下弹一次提示会糊满屏幕。非法输入的纠正靠说明文案 + 不回写。
            val normalized = DisguisePrefs.normalizeCode(value)
            if (normalized != null) {
                SharedPreferencesUtil.putString(SettingsKeys.DISGUISE_CODE, normalized)
            }
        }
    }

    private fun buildDownloadGroup() {
        title("下载引擎")
        // 改这两个开关就是在重新挑引擎：把上次自动降级的记录一起清掉，否则会出现"开关动了却没效果"
        switch(getString(R.string.aria2_enable), getString(R.string.aria2_enable_desc), SettingsKeys.ARIA2_ENABLED, true) {
            DownloadService.resetEngineFallback()
        }
        switch("使用旧版下载器", getString(R.string.setting_lab_download_old), SettingsKeys.DEV_DOWNLOAD_OLD, false) {
            DownloadService.resetEngineFallback()
        }
        // 断线自动重连（26.12.09）：下载中断后原地重连续传，断网时最多等 60 秒网络恢复。
        // 放在「下载引擎」组而不是「缓存选项」：它改的是下载器怎么应对失败，与画质、并行数无关；
        // 关掉即回到旧行为（一次失败直接返回，换线路由上层负责），不需要清引擎降级记录。
        switch(
            getString(R.string.download_auto_reconnect),
            getString(R.string.download_auto_reconnect_desc),
            SettingsKeys.DOWNLOAD_AUTO_RECONNECT,
            true
        )
        input(getString(R.string.aria2_split), getString(R.string.aria2_split_desc), SettingsKeys.ARIA2_SPLIT, "input_int", "5")

        title("缓存选项")
        switch(getString(R.string.cache_quick_mode), getString(R.string.cache_quick_mode_desc), SettingsKeys.CACHE_QUICK_MODE, true) {
            rebuild("download")
        }
        input("并行下载视频数", getString(R.string.desc_parallel_download), SettingsKeys.PARALLEL_DOWNLOAD_VIDEOS, "input_int", Aria2Util.DEFAULT_PARALLEL_DOWNLOAD_VIDEOS.toString())
        // 26.11.08：这项不再跟着「启用长按快捷操作」开关隐藏——长按菜单里的「缓存到本地」
        // 和收藏夹的批量下载（FavoriteAggregatePolicy）都读它，关掉长按快捷操作的人照样要设画质。
        listChoose(
            getString(R.string.cache_default_quality),
            getString(R.string.cache_default_quality_desc),
            SettingsKeys.CACHE_DEFAULT_QUALITY,
            "dialog",
            listOf(
                getString(R.string.cache_quality_highest),
                getString(R.string.cache_quality_720p),
                getString(R.string.cache_quality_360p),
                getString(R.string.cache_quality_audio_only),
                getString(R.string.cache_quality_dialog)
            ),
            listOf("highest", "64", "16", "audio_only", "dialog")
        )
        switch("强制高分辨率选项", getString(R.string.desc_force_high_quality), SettingsKeys.FORCE_HIGH_QUALITY, true)
        // 反馈 #211：缓存页 / 文件夹页每次进入都在 onCreate 里整盘重扫（LocalListActivity.onCreate 的
        // CenterThreadPool.run、LocalFolderListActivity.onCreate 的 loadFolders），夹一多、缓存一多
        // 就要卡好几秒。用户要的是「可选自动刷新」，所以这里给一个开关，默认仍为自动
        // （FolderPagePrefs.DEFAULT_AUTO_REFRESH = true，既有行为不变），
        // 不想等的人自己关掉；关掉后进页面先比一次缓存树指纹（util/FolderPagePrefs.kt 的 CacheTreeSignature），
        // 指纹没变就用上次结果，真下过新视频仍会重扫，另有下拉刷新兜底。
        // 放在「缓存与下载 → 缓存选项」而不是「高级与实验」：它直接影响缓存页的打开速度，
        // 是普通用户会主动来找的开关，不该埋在实验区。
        switch(
            getString(R.string.storage_refresh_auto_title),
            getString(R.string.storage_refresh_auto_desc),
            FolderPagePrefs.AUTO_REFRESH,
            FolderPagePrefs.DEFAULT_AUTO_REFRESH
        )

        title("存储路径")
        // 「存储空间」页（批次 1 移植）：统计图片缓存 / 临时文件 / 更新安装包占用，按白名单清理。
        // 放在「存储路径」分组：用户想知道「占了多少、怎么清」时，路径与清理在同一屏最自然。
        nav(
            R.drawable.icon_setting_storage,
            getString(R.string.storage_entry_title),
            getString(R.string.storage_entry_desc)
        ) { startActivity(Intent(this, StorageActivity::class.java)) }
        // 文件管理器：手表上没有系统的文件选择器（反馈 #272），字体安装、翻缓存目录、
        // 播放存储卡里的本地视频都指望这一页，所以从设置里给一个可发现的入口。
        nav(
            R.drawable.icon_setting_folder_plain,
            getString(R.string.file_browser_entry_title),
            getString(R.string.file_browser_entry_desc)
        ) { startActivity(FileBrowserActivity.browse(this)) }
        // 这里显示「用户配置/按 API 分档的默认目录」，不是运行时降级目录：降级时设置页
        // 不该预填一个临时的应用专属路径，否则用户会以为自己配置的路径被覆盖了。
        // 26.12.09：这两项从手写输入框改成「点开内置文件管理器选目录」（手表上没有系统的
        // 目录选择器，见 FileBrowserActivity 的类注释）。手写入口整条去掉，只剩选目录这一条路。
        storagePathRow(
            "下载路径",
            SettingsKeys.SAVE_PATH_VIDEO,
            getString(R.string.setting_lab_path_video),
            FileUtil.getConfiguredVideoDownloadPath(),
            FileUtil.getDefaultVideoDownloadPath(),
            R.string.msg_storage_path_switched
        )
        // 图片默认目录在 Android 10+ 是应用专属（安全审计 P2-2：公共 Pictures/ 要全盘权限，
        // 手表 ROM 往往又打不开授权页），下载完成会经 MediaStore 发布进相册；
        // 这里展示的是「配置/默认」，用户手动改成公共目录时仍可走下面的授权页。
        storagePathRow(
            "图片下载路径",
            SettingsKeys.SAVE_PATH_PICTURES,
            getString(R.string.setting_lab_path_pictures),
            FileUtil.getConfiguredPictureDownloadPath(),
            FileUtil.getDefaultPictureDownloadPath(),
            R.string.msg_picture_path_switched
        )
        // 「恢复默认」和「手动输入」从这一页挪进了选目录页（26.12.09 用户要求）：两项路径各自
        // 有一条自己的恢复默认、一份自己的手写入口，都在 FileBrowserActivity 的选目录模式里，
        // 这一页只留两行入口，不再放第三个按钮。
        // 公共目录在 Android 11+ 需要「所有文件访问」权限；手机一般能直达授权页，
        // 手表 ROM 往往没有该页面（issue #42），打不开时会提示，而下载链路已能自动降级。
        nav(
            R.drawable.icon_setting_shield_check,
            getString(R.string.setting_btn_storage_permission),
            getString(R.string.setting_desc_storage_permission)
        ) { FileUtil.requestStoragePermission(this) }
    }

    private fun buildLabGroup() {
        title("性能")
        switch(
            "高性能模式",
            getString(R.string.desc_high_performance),
            PerformanceManager.KEY_HIGH_PERFORMANCE_MODE,
            // 用户设过就显示他设的值，没设过才显示设备自动判定的结果。
            // 26.11.08 前这里是写死的 false，而引擎侧却按「高档 || 开关」算，
            // 于是高档设备上开关显示「关」、实际一直按高档跑，怎么关都没用。
            PerformanceManager.isEffectiveHighPerf()
        ) { isChecked ->
            PerformanceManager.setHighPerformanceMode(isChecked)
            MsgUtil.showMsg(
                getString(
                    if (isChecked) R.string.msg_settinggroupactivity_007
                    else R.string.msg_settinggroupactivity_008
                )
            )
            if (isChecked) recyclerView.post { rebuild("lab") }
        }
        switch(
            getString(R.string.setting_power_save_mode),
            getString(R.string.desc_power_save_mode),
            SettingsKeys.POWER_SAVE_MODE,
            false
        ) { isChecked ->
            PowerSaveManager.setEnabled(isChecked)
            MsgUtil.showMsg(
                getString(
                    if (isChecked) R.string.msg_power_save_enabled
                    else R.string.msg_power_save_disabled
                )
            )
            if (isChecked) recyclerView.post { rebuild("lab") }
        }

        title("推荐")
        switch("推荐视频去重", getString(R.string.desc_recommend_dedup), SharedPreferencesUtil.RECOMMEND_DEDUP_ENABLE, true)
        // 「回到上一批」卡片（26.12.01 用户要求）：默认**不隐藏**，与之前一样显示。
        switch(
            getString(R.string.setting_recommend_restore_hide),
            getString(R.string.desc_recommend_restore_hide),
            SharedPreferencesUtil.RECOMMEND_RESTORE_HIDE,
            false
        )
        listChoose(
            "推荐源",
            "选择使用哪个API获取推荐视频",
            SharedPreferencesUtil.RECOMMEND_SOURCE,
            SharedPreferencesUtil.RECOMMEND_SOURCE_WEB,
            listOf(UiText.of("网页源"), "APP源", "混合使用"),
            listOf(
                SharedPreferencesUtil.RECOMMEND_SOURCE_WEB,
                SharedPreferencesUtil.RECOMMEND_SOURCE_APP,
                SharedPreferencesUtil.RECOMMEND_SOURCE_BOTH
            )
        )
        // 短视频来源（控制台反馈 #344）：默认「推荐页视频」，与自己首页推荐同源、跟随上面的「推荐源」；
        // 想刷原来的竖屏信息流可以切回「短视频流」。下次进短视频页生效（源在 Fragment 创建时按设置选）。
        listChoose(
            getString(R.string.setting_short_video_source),
            getString(R.string.desc_short_video_source),
            ShortVideoSourcePolicy.KEY,
            ShortVideoSourcePolicy.VALUE_RECOMMEND_PAGE,
            ShortVideoSourcePolicy.displayNameRes.map { getString(it) },
            ShortVideoSourcePolicy.storedValues
        )
        // X 式重排（26.11.21，对齐参考实现 rank.ts）：默认**关**，用户自己去开。
        // 关着时推荐页与以前完全一样（只多一层屏蔽过滤），开了才读历史画像重排。
        switch(
            getString(R.string.setting_recommend_rerank),
            getString(R.string.desc_recommend_rerank),
            SettingsKeys.RECOMMEND_RERANK_ENABLE,
            RecommendPrefs.RERANK_DEFAULT
        )

        title("详情页")
        // 视频详情页自动跳番剧详情（控制台反馈 #515）：默认**开** = 与现在完全一样，
        // 老用户升级后行为不变；关掉后停在视频自己的详情页（评论、数据、播放都走这个视频本身），
        // 详情页留一个「所属番剧」入口，想去番剧时手动点。判据在 util/BangumiAutoJumpPolicy.kt。
        switch(
            getString(R.string.setting_detail_auto_jump_bangumi),
            getString(R.string.desc_detail_auto_jump_bangumi),
            SettingsKeys.DETAIL_AUTO_JUMP_BANGUMI,
            BangumiAutoJumpPolicy.DEFAULT_ENABLED
        )

        nav(
            R.drawable.icon_setting_person_blocked,
            getString(R.string.setting_blocked_authors),
            getString(R.string.desc_blocked_authors)
        ) {
            startActivity(Intent(this, SettingGroupActivity::class.java).apply {
                putExtra("group_type", GROUP_RECOMMEND_BLOCK)
                putExtra("group_title", getString(R.string.setting_blocked_authors))
            })
        }
        // 「推荐屏蔽词」（反馈 #467）：与上面的屏蔽作者并列放，用户找「不想看这类标题」时
        // 天然会翻到「推荐」这一节，不必再往别处找。
        nav(
            R.drawable.icon_sort_filter,
            getString(R.string.setting_blocked_keywords),
            getString(R.string.desc_blocked_keywords)
        ) {
            startActivity(Intent(this, SettingGroupActivity::class.java).apply {
                putExtra("group_type", GROUP_RECOMMEND_KEYWORDS)
                putExtra("group_title", getString(R.string.setting_blocked_keywords))
            })
        }

        title("功能开关")
        // 26.11.22 起新版播放器下线观察：三个入口（新版播放器 / 沉浸细进度线 / 界面形态）已整体移除，
        // 强制走旧播放器。判据收在 player/PlayerUiSwitch.kt 的总闸里，留着 player_ui_new=true 的
        // 旧存档一律不生效。恢复入口前先看那份文件顶部的说明。
        switch("新版弹幕获取方式", getString(R.string.desc_new_danmaku_api), SharedPreferencesUtil.NEW_DANMAKU_API, true)
        switch("私信未读标记", getString(R.string.desc_private_msg_unread_badge_enable), SharedPreferencesUtil.PRIVATE_MSG_UNREAD_BADGE_ENABLE, false)
        // 私信名字跑马灯（反馈 #490）：默认开；关掉则名字过长时回落省略号，
        // 但全局「文字跑马灯」总开关关着时本项依旧点不亮（见 ui/widget/MarqueeTextView.setMarqueeEnabled）。
        switch(
            getString(R.string.setting_private_msg_name_marquee),
            getString(R.string.desc_private_msg_name_marquee),
            SharedPreferencesUtil.PRIVATE_MSG_NAME_MARQUEE,
            true
        )
        // 虚拟合集拆成两个独立功能（26.11.01，用户要求）：
        // 「虚拟合集」= 只负责把同一文件夹/收藏夹的视频组成合集（选集切换 + 自动联播）；
        // 「收藏夹视频点击即播」= 点卡片直接起播（关着时点卡片进视频详情页）。
        switch(
            "虚拟合集",
            getString(R.string.desc_virtual_collection),
            VirtualCollectionPrefs.ENABLE,
            VirtualCollectionPrefs.DEFAULT_ENABLE
        )
        switch(
            "收藏夹视频点击即播",
            getString(R.string.desc_virtual_collection_click_play),
            VirtualCollectionPrefs.CLICK_PLAY,
            VirtualCollectionPrefs.DEFAULT_CLICK_PLAY
        )
        // 「圆屏列表」已挪进「界面与外观 → 布局与尺寸」（同一个 key 只能有一个入口）。
        // 缓存页的文件夹从列表里搬到独立页（26.11.13；26.11.17 起默认开）：关着是原来的样子，
        // 开着缓存页顶部只多一行「文件夹 N」，点它进独立文件夹页
        switch(
            "缓存页文件夹入口",
            getString(R.string.desc_cache_folder_page),
            FolderPagePrefs.ENABLE,
            FolderPagePrefs.DEFAULT_ENABLE
        )
        // 「弹窗按钮并排」「弹窗标题跑马灯」已挪进「界面与外观 → 界面细节」（同一个 key 只能有一个入口）。

        title("播放器兼容")
        switch("播放器旋屏兼容方案", getString(R.string.desc_player_rotate_software), SettingsKeys.DEV_PLAYER_ROTATE_SOFTWARE, false)
        // 4.x 的纹理最近邻采样对策：只在 5.0 以下 + TextureView 时生效（判定在 TextureFilterPolicy）。
        // 默认值随系统版本走：4.x 默认开（这台机器一定画糊），5.0 起默认关（系统本来就做线性过滤）。
        switch(
            getString(R.string.setting_player_texture_linear_filter_name),
            getString(R.string.desc_player_texture_linear_filter),
            SettingsKeys.PLAYER_TEXTURE_LINEAR_FILTER,
            TextureFilterPolicy.defaultEnabled(Build.VERSION.SDK_INT)
        )
        switch("显示视频分段", getString(R.string.desc_player_viewpoints), SettingsKeys.PLAYER_SHOW_VIEWPOINTS, true)
        switch("系统媒体控件", getString(R.string.setting_lab_media_session), SharedPreferencesUtil.PLAYER_MEDIA_SESSION_ENABLE, false)
        switch("互动视频调试", getString(R.string.desc_player_interaction_debug), SettingsKeys.PLAYER_INTERACTION_DEBUG, false)
    }

    private fun buildAboutGroup() {
        nav(
            R.drawable.icon_setting_about,
            "关于",
            "版本号、开发团队、联系方式、开源信息",
            onClick = { startActivity(Intent(this, AboutActivity::class.java)) },
            onLongClick = {
                val eggList = resources.getStringArray(R.array.eggs)
                MsgUtil.showText(SettingText.resolve(this, "回声洞"), eggList[eggClick])
                if (eggClick < eggList.size - 1) eggClick++
                true
            }
        )
        nav(
            R.drawable.icon_setting_update,
            "检查更新",
            "检查新版本并更新",
            onClick = { startActivity(Intent(this, UpdateActivity::class.java)) },
            onLongClick = {
                showBetaCodeDialog()
                true
            }
        )
        // 26.11.16 静默下载（默认关）：开了以后启动检查到更新就在 Wi-Fi 下先把安装包下好，
        // 下完才弹「已下载」，用户点确认再安装。蜂窝网络与下载失败都退回原来的更新页。
        switch(
            getString(R.string.setting_silent_update),
            getString(R.string.desc_setting_silent_update),
            SettingsKeys.SILENT_UPDATE_DOWNLOAD,
            false
        )
        // 三通道（docs/version-channels.md §5）：没选过的人默认测试版（26.11.08 用户拍板），
        // 装实验包的人默认实验版，显式选过的值优先——默认规则全在 UpdateChannel.current() 里，
        // 这里只把它的结果当 defaultValue 显示，别在这儿另写一份。
        // 选项是渠道名的中文名，落盘存英文值（stable/beta/exp）——那三个字符串同时是 tag
        // 后缀与后台上报字段，必须与 CI 保持一致。
        listChoose(
            getString(R.string.setting_update_channel),
            getString(R.string.desc_update_channel),
            SharedPreferencesUtil.UPDATE_CHANNEL,
            UpdateChannel.current(),
            listOf(
                getString(R.string.update_channel_stable),
                getString(R.string.update_channel_beta),
                getString(R.string.update_channel_exp)
            ),
            UpdateChannel.ALL
        ) { _, value ->
            val channel = UpdateChannel.normalize(value)
            // 切通道要连带清掉「上一条强制更新」与「已提示过的版本」，否则换了通道还在被旧通道的
            // 规则拦着（原因见 UpdateManager.onChannelChanged 注释）。
            UpdateManager.onChannelChanged(channel)
            MsgUtil.showMsg(
                getString(
                    R.string.msg_update_channel_changed,
                    getString(UpdateChannel.nameRes(channel))
                )
            )
        }
        nav(R.drawable.icon_setting_megaphone, "公告列表", "查看哔哩终端发布公告") {
            startActivity(Intent(this, AnnouncementsActivity::class.java))
        }
        nav(R.drawable.icon_setting_tutorial, "教程管理", "管理各页面的新手教程进度") {
            startActivity(Intent(this, TutorialManagerActivity::class.java))
        }

        // 26.10.09：自建反馈通道 + 匿名统计/崩溃上报。
        // 26.10.16：这 5 项原先平铺在本页，把「关于与帮助」撑得很长。改成与「外观设置」
        // 同样的形态——上级只留一个入口卡片，点进去才是那些项（对用户同样是独立一屏）。
        nav(
            R.drawable.icon_setting_chat_bars,
            "反馈与统计",
            // 26.12.12：反馈与建议本身已提到设置首页第一层，这里只剩「我的反馈」与几个上报开关
            "我的反馈、匿名统计与崩溃上报开关"
        ) {
            startActivity(Intent(this, SettingGroupActivity::class.java).apply {
                putExtra("group_type", GROUP_FEEDBACK)
                putExtra("group_title", "反馈与统计")
            })
        }
    }

    /**
     * 26.10.21：长按「检查更新」输入内测码，直接从内测分享站下载内测包。
     *
     * 内测码是纯数字（校验 + 数字键盘 + InputFilter 三层），拼成
     * `https://share.lanol.cn/#/?code=<码>` 这种分享链接后由 [UpdateManager.resolveBetaShare]
     * 解析出真实下载地址。解析、下载、安装都在 [UpdateActivity] 的 `beta_code` 模式里完成。
     */
    private fun showBetaCodeDialog() {
        TerminalDialog.input(
            this,
            title = getString(R.string.text_update_beta_code_title),
            hint = getString(R.string.text_update_beta_code_hint),
            maxLength = 20,
            digitsOnly = true,
            confirmText = getString(R.string.btn_update_beta_download)
        ) { raw ->
            val code = BetaUpdate.normalizeCode(raw)
            if (code == null) {
                MsgUtil.showMsg(getString(R.string.msg_update_beta_code_invalid))
            } else {
                startActivity(
                    Intent(this, UpdateActivity::class.java)
                        .putExtra("beta_code", code)
                )
            }
        }.show()
    }

    /**
     * 「反馈与统计」分组：我的反馈 + 匿名统计 / 崩溃上报的三个开关。
     *
     * <p>26.10.16 从 [buildAboutGroup] 整体迁来。**三个开关都能在这里关掉**——默认开是
     * 用户拍板的取舍（真实留存数据），但「默认开」必须配一条明确的关闭路径，
     * 否则就是偷偷摸摸收集。
     *
     * <p>26.12.12：「反馈与建议」（[FeedbackActivity]）提到设置首页第一层去了（用户要求
     * 「反馈放到设置的首页」），这里那条已删——两个入口会让人猜哪个才是真的。
     */
    private fun buildFeedbackGroup() {
        // 26.10.16：「我的反馈」——看自己发过的反馈、与开发者一来一回的对话，并可追加说明。
        // 挂在这里而不是加菜单项：菜单结构对老用户是缓存的，新菜单项不会自动出现
        // （见 AGENTS.md「新增菜单页改三处」那条）。
        nav(
            R.drawable.icon_setting_chat_lines,
            getString(R.string.feedback_mine_entry_title),
            // 26.11.16：有开发者新回复时在描述后追加「· N 条新回复」（缓存值，打开列表会重算）
            getString(R.string.feedback_mine_entry_desc) + FeedbackUnread.badgeSuffix()
        ) {
            startActivity(Intent(this, FeedbackListActivity::class.java))
        }
        switch(
            getString(R.string.setting_telemetry),
            getString(R.string.desc_setting_telemetry),
            SettingsKeys.TELEMETRY_ENABLE,
            TerminalReportPrefs.DEFAULT_TELEMETRY_ENABLED
        ) { on ->
            // 用户主动打开开关就是一次明确的意思表示，等同于重新同意隐私说明——
            // 否则会出现「开关打开着、但因为之前点过不同意而一直不上报」这种说不通的状态。
            // 只在打开时记；关掉开关纯粹是撤回，不该改变同意记录（关了就自然不再上报）。
            if (on) TerminalApi.recordPrivacyConsentFromSettings()
        }
        switch(
            getString(R.string.setting_crash_auto),
            getString(R.string.desc_setting_crash_auto),
            SettingsKeys.CRASH_REPORT_AUTO,
            TerminalReportPrefs.DEFAULT_CRASH_REPORT_ENABLED
        ) { on ->
            if (on) TerminalApi.recordPrivacyConsentFromSettings()
        }
        switch(
            getString(R.string.setting_feedback_attach_mid),
            getString(R.string.desc_setting_feedback_attach_mid),
            SettingsKeys.FEEDBACK_ATTACH_MID,
            false
        )
    }

    /**
     * 「番剧设置」分组（26.11.07）：管理源 / 管理弹幕两行。
     *
     * <p>两页本身在私有注入里（第三方番剧源、第三方弹幕），公开构建下整组直接跳过，
     * 不留空分组。行名与 [SettingsIndex] 里的搜索条目取同一批字符串资源，
     * 全局搜索点进来才能按 highlight 定位（见 [SettingsIndex] 的注释）。
     */
    private fun buildBangumiGroup() {
        if (!OptionalFeatures.thirdPartySettingsAvailable) return
        nav(
            R.drawable.icon_menu_bangumi,
            getString(R.string.setting_bangumi_source_entry),
            getString(R.string.desc_setting_bangumi_source_entry)
        ) {
            OptionalFeatures.openThirdPartySourceSettings(this)
        }
        nav(
            R.drawable.icon_setting_danmaku,
            getString(R.string.setting_bangumi_danmaku_entry),
            getString(R.string.desc_setting_bangumi_danmaku_entry)
        ) {
            OptionalFeatures.openThirdPartyDanmakuSettings(this)
        }
    }

    /**
     * 开发者工具分组 —— 仅在 Debug 构建下显示
     */
    /**
     * 「屏蔽的作者」子页（26.11.21）。
     *
     * <p>列表直接来自 [BlockedAuthorStore]：它只是 SharedPreferences 里的一段 JSON，没有网络请求，
     * 所以不需要 [CenterThreadPool]（这页秒开）。点一行弹确认框解除屏蔽——**只解除本地名单**，
     * 当初顺带发给 B 站的那条「不想看此 UP 主」不会撤回（接口侧没有对应撤回语义，也没必要）。
     *
     * <p>名单为空时给一行说明性标题，免得用户看到一个纯空页，以为哪坏了。
     */
    private fun buildBlockedAuthorsGroup() {
        val blocked = BlockedAuthorStore.list()
        if (blocked.isEmpty()) {
            title(getString(R.string.text_blocked_authors_empty))
            return
        }
        title(getString(R.string.setting_blocked_authors))
        for (author in blocked) {
            val displayName = if (author.name.isEmpty()) author.mid.toString() else author.name
            nav(
                R.drawable.icon_menu_person,
                displayName,
                getString(R.string.desc_blocked_authors_item, author.mid.toString())
            ) {
                TerminalDialog.confirm(
                    this,
                    title = getString(R.string.btn_blocked_authors_unblock),
                    message = displayName,
                    confirmIsDanger = false
                ) {
                    val removed = BlockedAuthorStore.unblock(author.mid)
                    MsgUtil.showMsg(
                        getString(
                            if (removed) R.string.msg_blocked_authors_unblocked
                            else R.string.msg_blocked_authors_unblock_failed
                        )
                    )
                    rebuild(GROUP_RECOMMEND_BLOCK)
                }.show()
            }
        }
    }

    /**
     * 「翻译设置」分组（26.12.08）：评论区翻译的双引擎、语言、模型、指令约束、术语表与采样参数。
     *
     * <p>切到旧 gRPC 引擎时收起 Index-Translate 专属参数并给出提示，减少手表屏上的无效干扰项。
     */
    private fun buildTranslateGroup() {
        title(getString(R.string.setting_translate_group_basic))
        listChoose(
            getString(R.string.setting_translate_engine),
            getString(R.string.desc_translate_engine),
            SettingsKeys.TRANSLATE_ENGINE,
            TranslatePrefs.DEFAULT_ENGINE,
            listOf(
                getString(R.string.translate_engine_index),
                getString(R.string.translate_engine_grpc)
            ),
            listOf(TranslatePrefs.ENGINE_INDEX, TranslatePrefs.ENGINE_GRPC)
        ) { oldValue, newValue ->
            if (oldValue != newValue) rebuild(GROUP_TRANSLATE)
        }

        val langNames = TranslatePrefs.LANGUAGES.map { "${it.name} (${it.code})" }
        val langCodes = TranslatePrefs.LANGUAGES.map { it.code }
        listChoose(
            getString(R.string.setting_translate_target_lang),
            getString(R.string.desc_translate_target_lang),
            SettingsKeys.TRANSLATE_TARGET_LANG,
            TranslatePrefs.DEFAULT_TARGET_LANG,
            langNames,
            langCodes
        )

        if (TranslatePrefs.engine() == TranslatePrefs.ENGINE_GRPC) {
            note(getString(R.string.desc_translate_grpc_note))
        } else {
            val sourceNames = listOf("${getString(R.string.translate_lang_auto)} (${TranslatePrefs.SOURCE_AUTO})") + langNames
            val sourceCodes = listOf(TranslatePrefs.SOURCE_AUTO) + langCodes
            listChoose(
                getString(R.string.setting_translate_source_lang),
                getString(R.string.desc_translate_source_lang),
                SettingsKeys.TRANSLATE_SOURCE_LANG,
                TranslatePrefs.SOURCE_AUTO,
                sourceNames,
                sourceCodes
            )

            listChoose(
                getString(R.string.setting_translate_model),
                getString(R.string.desc_translate_model),
                SettingsKeys.TRANSLATE_MODEL,
                TranslatePrefs.DEFAULT_MODEL,
                TranslatePrefs.MODELS,
                TranslatePrefs.MODELS
            )

            title(getString(R.string.setting_translate_group_advanced))
            input(
                getString(R.string.setting_translate_instruction),
                getString(R.string.desc_translate_instruction),
                SettingsKeys.TRANSLATE_INSTRUCTION,
                "input_string",
                ""
            )
            input(
                getString(R.string.setting_translate_glossary),
                getString(R.string.desc_translate_glossary),
                SettingsKeys.TRANSLATE_GLOSSARY,
                "input_string",
                ""
            )
            input(
                getString(R.string.setting_translate_max_tokens),
                getString(R.string.desc_translate_max_tokens),
                SettingsKeys.TRANSLATE_MAX_TOKENS,
                "input_int",
                TranslatePrefs.DEFAULT_MAX_TOKENS.toString()
            ) { value ->
                // 逐键回调：只在合法范围内写盘，不弹 toast
                TranslatePrefs.normalizeMaxTokens(value)?.let {
                    SharedPreferencesUtil.putInt(SettingsKeys.TRANSLATE_MAX_TOKENS, it)
                }
            }
            input(
                getString(R.string.setting_translate_temperature),
                getString(R.string.desc_translate_temperature),
                SettingsKeys.TRANSLATE_TEMPERATURE,
                "input_float",
                TranslatePrefs.DEFAULT_TEMPERATURE.toString()
            ) { value ->
                TranslatePrefs.normalizeTemperature(value)?.let {
                    SharedPreferencesUtil.putFloat(SettingsKeys.TRANSLATE_TEMPERATURE, it)
                }
            }
        }

        button(getString(R.string.btn_translate_reset)) {
            TerminalDialog.confirm(
                this,
                title = getString(R.string.title_translate_reset_confirm),
                message = getString(R.string.msg_translate_reset_confirm)
            ) {
                TranslatePrefs.resetToDefaults()
                MsgUtil.showMsg(getString(R.string.msg_translate_reset_done))
                rebuild(GROUP_TRANSLATE)
            }.show()
        }
    }

    /**
     * 「推荐屏蔽词」子页（反馈 #467）。
     *
     * <p>与「屏蔽的作者」同构：名单在 [BlockedKeywordStore]（SP 里一段 JSON），没有网络请求，
     * 所以不绕 [CenterThreadPool]，这页秒开。首行固定是「添加屏蔽词」——手表上没有能在列表里
     * 直接打字的地方，用 [TerminalDialog.input] 弹一个单行输入框（与改昵称同一套），
     * 限长取 [BlockedKeywordStore.MAX_LENGTH]，与落库时的截断一致，
     * 免得用户打了 30 个字只存进 20 个还以为自己没输全。
     *
     * <p>命中规则（包含即命中 / 忽略大小写 / 多词任一命中）写在入口那行的 desc 里，
     * 列表每一行只用「点我删除」，不逐行重复解释。
     *
     * <p>名单为空时仍然保留「添加」行，底下补一句说明——否则用户看到一个只有一行入口的页面，
     * 会以为是没做完。
     */
    private fun buildBlockedKeywordsGroup() {
        nav(
            R.drawable.icon_sort_filter,
            getString(R.string.btn_blocked_keywords_add),
            getString(R.string.desc_blocked_keywords_add)
        ) {
            TerminalDialog.input(
                this,
                title = getString(R.string.btn_blocked_keywords_add),
                hint = getString(R.string.hint_blocked_keywords_add),
                maxLength = BlockedKeywordStore.MAX_LENGTH,
                confirmText = getString(R.string.btn_blocked_keywords_add_confirm)
            ) { text ->
                val added = BlockedKeywordStore.add(text)
                MsgUtil.showMsg(
                    getString(
                        if (added) R.string.msg_blocked_keywords_added
                        else R.string.msg_blocked_keywords_added_failed
                    )
                )
                // 不论成没成功都重建：失败时列表内容没变，重建一次也不会闪
                rebuild(GROUP_RECOMMEND_KEYWORDS)
            }.show()
        }
        val keywords = BlockedKeywordStore.list()
        if (keywords.isEmpty()) {
            title(getString(R.string.text_blocked_keywords_empty))
            return
        }
        title(getString(R.string.setting_blocked_keywords))
        for (word in keywords) {
            nav(R.drawable.icon_search, word, getString(R.string.desc_blocked_keywords_item)) {
                TerminalDialog.confirm(
                    this,
                    title = getString(R.string.btn_blocked_keywords_remove),
                    message = word
                ) {
                    val removed = BlockedKeywordStore.remove(word)
                    MsgUtil.showMsg(
                        getString(
                            if (removed) R.string.msg_blocked_keywords_removed
                            else R.string.msg_blocked_keywords_removed_failed
                        )
                    )
                    rebuild(GROUP_RECOMMEND_KEYWORDS)
                }.show()
            }
        }
    }

    // ==================== 弹幕云屏蔽（26.12.12） ====================

    /**
     * 「弹幕云屏蔽」子页：总开关 + 账号规则列表（智能等级不在这页，见下）。
     *
     * <p>两套东西在用户眼里是一个功能，所以放一页：
     * - **账号云屏蔽规则**（关键词 / 正则 / 用户）：离线也可以增删不了，但**过滤照常生效**
     *   （用的是本地缓存，见 [DanmakuCloudFilterPolicy.cachedRules]），
     *   否则一断网就"屏蔽失效"会让人以为设置没保存；
     * - **智能云屏蔽等级**：纯本地的 weight 阈值，与网络无关。**入口不在这一页**——
     *   它在播放器设置 →「弹幕」分组（同一条 [DanmakuCloudFilterPolicy.KEY_WEIGHT]），
     *   两处各摆一份只会让人怀疑哪份算数。
     *
     * <p>页面状态（[cloudRules] / [cloudLoading] / [cloudError]）在拉取、增删、重建之间共享，
     * 每次变更后统一 `rebuild(GROUP_DANMAKU_CLOUD)` 重画，不再就地改行——行是声明式的，改起来只会错位。
     */
    private fun buildDanmakuCloudGroup() {
        switch(
            getString(R.string.setting_danmaku_cloud_enable),
            getString(R.string.desc_danmaku_cloud_enable),
            DanmakuCloudFilterPolicy.KEY_ENABLED,
            DanmakuCloudFilterPolicy.DEFAULT_ENABLED
        ) {
            // 与其它播放器设置一致：快照在下次 prepare 时刷新，这里只提示生效时机
            MsgUtil.showMsg(getString(R.string.msg_danmaku_cloud_effective_next_load))
        }
        // 智能等级不在这页：入口在播放器设置 →「弹幕」（DanmakuCloudFilterPolicy.KEY_WEIGHT），
        // 这里只留开关与规则列表，免得同一个阈值有两处写法。
        title(getString(R.string.text_danmaku_cloud_rules))
        nav(
            R.drawable.icon_sort_filter,
            getString(R.string.btn_danmaku_cloud_add),
            getString(R.string.desc_danmaku_cloud_add)
        ) { promptAddCloudRule() }
        nav(
            R.drawable.icon_menu,
            getString(R.string.btn_danmaku_cloud_refresh),
            getString(R.string.desc_danmaku_cloud_refresh)
        ) { reloadCloudRules() }

        val rules = cloudRules
        if (rules == null) {
            // 首屏：先显示"加载中"，同时起一次拉取；拉回来会 rebuild 成本页
            if (!cloudLoading) reloadCloudRules()
            title(getString(R.string.text_danmaku_cloud_loading))
            return
        }
        if (cloudLoading) note(getString(R.string.text_danmaku_cloud_loading))
        val error = cloudError
        if (error != null) note(error)
        if (rules.isEmpty()) {
            title(getString(R.string.text_danmaku_cloud_empty))
            return
        }
        appendCloudRuleRows(rules)
    }

    /** 按类型分三节列出规则，每行点一下删一条（与服务端类型顺序一致：关键词 / 正则 / 用户）。 */
    private fun appendCloudRuleRows(rules: List<DanmakuFilterRule>) {
        // 局部变量别叫 sections：本类有个同名字段（行列表），撞上只会让人读错
        val groups = listOf(
            DanmakuFilterRuleType.KEYWORD to getString(R.string.btn_danmaku_cloud_add_keyword),
            DanmakuFilterRuleType.REGEX to getString(R.string.btn_danmaku_cloud_add_regex),
            DanmakuFilterRuleType.UID to getString(R.string.btn_danmaku_cloud_add_uid)
        )
        for ((type, label) in groups) {
            val group = rules.filter { it.type == type }
            if (group.isEmpty()) continue
            title(getString(R.string.text_danmaku_cloud_section, label, group.size))
            for (rule in group) {
                nav(R.drawable.icon_search, rule.filter, getString(R.string.desc_danmaku_cloud_rule_delete)) {
                    TerminalDialog.confirm(
                        this,
                        title = getString(R.string.title_danmaku_cloud_delete),
                        message = rule.filter
                    ) { deleteCloudRule(rule) }.show()
                }
            }
        }
    }

    /** 从账号重新拉一轮规则；失败时退回本地缓存并保留错误提示（不把已有列表清空）。 */
    private fun reloadCloudRules() {
        if (cloudLoading) return
        cloudLoading = true
        cloudError = null
        // 先把"加载中"画出来：这一步 rebuild 不会再次触发拉取（cloudLoading 已为 true）
        rebuild(GROUP_DANMAKU_CLOUD)
        val failedTip = getString(R.string.msg_danmaku_cloud_fetch_failed)
        CenterThreadPool.run {
            var fetched: List<DanmakuFilterRule>? = null
            var error: String? = null
            try {
                val response = DanmakuFilterApi.fetch()
                if (response.isSuccess) fetched = response.rules
                else error = response.message.ifBlank { failedTip }
            } catch (e: Exception) {
                error = e.message ?: failedTip
                Logu.w("云屏蔽", "拉取规则失败：" + e.message)
            }
            runOnUiThread {
                cloudLoading = false
                val list = fetched
                if (list != null) {
                    cloudRules = list
                    DanmakuCloudFilterPolicy.cache(list)
                } else {
                    cloudError = error
                    // 断网 / 未登录时也要有东西看：本地缓存就是"上次拉到的规则"，
                    // 过滤用的也是它，所以这里不清空、只补一句"这是缓存"。
                    if (cloudRules == null) {
                        cloudRules = DanmakuCloudFilterPolicy.cachedRules()
                        cloudError = getString(R.string.text_danmaku_cloud_offline)
                    }
                }
                if (!isDestroyed) rebuild(GROUP_DANMAKU_CLOUD)
            }
        }
    }

    /** 三选一后弹输入框；UID 走数字键盘并要求能转成合法 hash（服务端只认 CRC32 十六进制）。 */
    private fun promptAddCloudRule() {
        val items = listOf(
            getString(R.string.btn_danmaku_cloud_add_keyword),
            getString(R.string.btn_danmaku_cloud_add_regex),
            getString(R.string.btn_danmaku_cloud_add_uid)
        )
        TerminalDialog.menu(this, title = getString(R.string.title_danmaku_cloud_add), items = items) { index ->
            when (index) {
                0 -> TerminalDialog.input(
                    this,
                    title = getString(R.string.btn_danmaku_cloud_add_keyword),
                    hint = getString(R.string.hint_danmaku_cloud_keyword)
                ) { text -> submitCloudRule(DanmakuFilterRuleType.KEYWORD, text) }.show()

                1 -> TerminalDialog.input(
                    this,
                    title = getString(R.string.btn_danmaku_cloud_add_regex),
                    hint = getString(R.string.hint_danmaku_cloud_regex),
                    maxLength = DanmakuCloudFilterPolicy.MAX_REGEX_LENGTH
                ) { text -> submitCloudRule(DanmakuFilterRuleType.REGEX, text) }.show()

                else -> TerminalDialog.input(
                    this,
                    title = getString(R.string.btn_danmaku_cloud_add_uid),
                    hint = getString(R.string.hint_danmaku_cloud_uid),
                    digitsOnly = true,
                    maxLength = 20,
                    validate = { raw ->
                        if (DanmakuCloudFilterPolicy.uidToFilter(raw) == null) {
                            getString(R.string.msg_danmaku_cloud_uid_invalid)
                        } else {
                            null
                        }
                    }
                ) { text -> submitCloudRule(DanmakuFilterRuleType.UID, text) }.show()
            }
        }.show()
    }

    /** 提交一条新规则；成功后重新拉一次列表（新增接口不回 id，服务端列表才是权威）。 */
    private fun submitCloudRule(type: Int, raw: String) {
        val filter = if (type == DanmakuFilterRuleType.UID) {
            // 服务端存的是 mid 的 CRC32 十六进制，不是 mid 本身（PiliPlus 同样先转再提交）
            DanmakuCloudFilterPolicy.uidToFilter(raw) ?: return
        } else {
            raw
        }
        CenterThreadPool.run {
            var error: String? = null
            var latest: List<DanmakuFilterRule>? = null
            try {
                val response = DanmakuFilterApi.add(type, filter)
                if (response.isSuccess) {
                    val refreshed = DanmakuFilterApi.fetch()
                    if (refreshed.isSuccess) latest = refreshed.rules
                    else error = refreshed.message.ifBlank { "code=" + refreshed.code }
                } else {
                    error = response.message.ifBlank { "code=" + response.code }
                }
            } catch (e: Exception) {
                error = e.message ?: "code=-1"
                Logu.w("云屏蔽", "新增规则失败：" + e.message)
            }
            val failure = error
            val updated = latest
            runOnUiThread {
                if (failure != null) {
                    MsgUtil.showMsg(getString(R.string.msg_danmaku_cloud_add_failed, failure))
                    return@runOnUiThread
                }
                if (updated != null) {
                    cloudRules = updated
                    DanmakuCloudFilterPolicy.cache(updated)
                }
                MsgUtil.showMsg(getString(R.string.msg_danmaku_cloud_added))
                if (!isDestroyed) rebuild(GROUP_DANMAKU_CLOUD)
            }
        }
    }

    /** 删一条规则：服务端成功才动本地列表，避免"界面删了、下次进来又回来"。 */
    private fun deleteCloudRule(rule: DanmakuFilterRule) {
        CenterThreadPool.run {
            var error: String? = null
            try {
                val response = DanmakuFilterApi.delete(rule.id)
                if (!response.isSuccess) error = response.message.ifBlank { "code=" + response.code }
            } catch (e: Exception) {
                error = e.message ?: "code=-1"
                Logu.w("云屏蔽", "删除规则失败：" + e.message)
            }
            val failure = error
            runOnUiThread {
                if (failure != null) {
                    MsgUtil.showMsg(getString(R.string.msg_danmaku_cloud_delete_failed, failure))
                    return@runOnUiThread
                }
                val remain = (cloudRules ?: emptyList()).filter { it.id != rule.id }
                cloudRules = remain
                DanmakuCloudFilterPolicy.cache(remain)
                MsgUtil.showMsg(getString(R.string.msg_danmaku_cloud_deleted))
                if (!isDestroyed) rebuild(GROUP_DANMAKU_CLOUD)
            }
        }
    }

    private fun buildDevGroup() {
        // TestActivity 只应存在于 Debug 包：这里用编译期常量而非运行期判断，
        // release 下 R8 会把整个分支折叠掉，类随之被 strip（清单声明在 src/debug）。
        if (BuildConfig.DEBUG) {
            nav(R.drawable.icon_setting_lab, "功能测试", "测试各项功能是否正常") {
                startActivity(Intent(this, TestActivity::class.java))
            }
        }
        nav(R.drawable.icon_setting_todo, "TO DO清单", "开发者的愿望清单") {
            startActivity(Intent(this, TodoListActivity::class.java))
        }

        title("调试日志")
        val debugBuild = BiliTerminal.isDebugBuild()
        switch(getString(R.string.setting_dev_logv_name), getString(R.string.setting_lab_logv), SettingsKeys.DEV_LOGV, debugBuild) { applyLogSwitchesNow() }
        switch(getString(R.string.setting_dev_logd_name), "", SettingsKeys.DEV_LOGD, debugBuild) { applyLogSwitchesNow() }
        switch(getString(R.string.setting_dev_logi_name), "", SettingsKeys.DEV_LOGI, debugBuild) { applyLogSwitchesNow() }
        switch("详细显示数据解析报错", getString(R.string.setting_lab_jsonerr_detailed), SettingsKeys.DEV_JSONERR_DETAILED, debugBuild)
        switch("详细显示列表报错", getString(R.string.setting_lab_recyclererr_detailed), SettingsKeys.DEV_RECYCLERERR_DETAILED, debugBuild)

        // 26.10.14：Agent 测试模式。此前日志开关改完要重启应用才生效（applyLogSwitches 只在
        // Application.onCreate 跑一次），人工调试能忍、自动化不能忍——所以这里的每个开关都
        // 回调 applyLogSwitchesNow() 立即生效。
        title("Agent 测试")
        switch("Agent 测试模式", getString(R.string.desc_dev_agent_mode), SettingsKeys.DEV_AGENT_MODE, false) { applyLogSwitchesNow() }
        switch("日志落盘", getString(R.string.desc_dev_log_file), SettingsKeys.DEV_LOG_FILE, true) { applyLogSwitchesNow() }
    }

    /**
     * 立即把日志/追踪开关写进运行期状态。
     *
     * 让「改设置」与「生效」之间不需要重启：agent 通过调试桥改完开关后同样会调 [BiliTerminal.applyLogSwitches]。
     */
    private fun applyLogSwitchesNow() {
        BiliTerminal.applyLogSwitches()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // 回写逻辑与播放器设置页共用 applyListChooseResult：各页只提供自己的适配器刷新方式
        applyListChooseResult(requestCode, resultCode, data, sections) { adapter?.notifyItemChanged(it) }
    }
}
