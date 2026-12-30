package com.RobinNotBad.BiliClient.activity.settings

import android.annotation.SuppressLint
import android.content.Intent
import android.media.MediaScannerConnection
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.RobinNotBad.BiliClient.util.FileUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.Bundle
import android.util.Log
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay
import com.RobinNotBad.BiliClient.util.LongPressPrefs
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TopbarLongPressPrefs

class SettingPrefActivity : RefreshListActivity() {
    override val allowEdgeToEdgeRoundBottom: Boolean get() = true

    private var refreshingGallery = false

    /** 设置项全表。`list_choose` 的选择结果要靠它按 position 反查回写（见 [onActivityResult]）。 */
    private var sections: List<SettingSection> = emptyList()

    private fun refreshGallery() {
        if (refreshingGallery) return
        refreshingGallery = true
        lifecycleScope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    FileUtil.invalidateNoMediaCache()
                    val root = FileUtil.getVideoDownloadPath()
                    val hidden = SharedPreferencesUtil.getBoolean(SettingsKeys.SAVE_BAN_GALLERY, true)
                    check(root.isDirectory && root.canRead() && root.resolve(".nomedia").exists() == hidden)
                    val paths = root.walkTopDown().onFail { _, error -> throw error }
                        .filter { it.isFile && it.name.equals("video.mp4", true) }
                        .map { it.absolutePath }.toList()
                    // 目录标记变化后，通知系统重新检查已有视频，不移动文件。
                    MediaScannerConnection.scanFile(applicationContext,
                        (listOf(root.absolutePath) + paths).toTypedArray(), null, null)
                    paths.size
                }
                Toast.makeText(this@SettingPrefActivity, "已请求系统刷新 $count 个视频，相册更新可能有延迟", Toast.LENGTH_LONG).show()
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@SettingPrefActivity, "刷新失败，请检查下载目录和存储权限", Toast.LENGTH_LONG).show()
            } finally {
                refreshingGallery = false
            }
        }
    }

    private var settingsAdapter: SettingsAdapter? = null

    /** 长按顶部标题栏三模式的显示名与取值，顺序一一对应。显示名只是「键」，真正的文案在 strings.xml。 */
    private val topbarModeNames = listOf("不响应", "仅视频详情页", "全部页面")
    private val topbarModeValues = listOf(
        TopbarLongPressPrefs.MODE_OFF,
        TopbarLongPressPrefs.MODE_VIDEO_ONLY,
        TopbarLongPressPrefs.MODE_ALL
    )

    /**
     * 造一个「点进去选一项」的设置行。
     *
     * 用 `list_choose` 而不是 `choose`：后者是两选一的 RadioButton、存 Boolean，承载不了三态，
     * 也存不了字符串值。回写走 [applyListChooseResult]，和分组页共用同一套。
     */
    private fun listChoose(
        name: String,
        key: String,
        desc: String,
        default: String,
        displayNames: List<String>,
        actualValues: List<String>
    ) = SettingSection(
        "list_choose", name, key, desc, default,
        SettingsAdapter.ListChooseHolder.ListChooseExtra(displayNames, actualValues)
    )

    @SuppressLint("MissingInflatedId", "SetTextI18n", "InflateParams")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setPageName(getString(R.string.pagename_settingprefactivity_001))
        Log.e("debug", "进入偏好设置")

        sections = ArrayList<SettingSection>().apply {
            add(SettingSection("title", "功能", "", "", ""))
            add(SettingSection("switch", "长按复制", SettingsKeys.COPY_ENABLE, getString(R.string.desc_copy_enable), "true"))
            // 默认值引用 LongPressPrefs.DEFAULT_ENABLED，别再写死字面量：这个默认值一旦
            // 与适配器里读的默认值不一致，症状是「设置页显示开着、长按却不是面板」。
            add(SettingSection("switch", "长按打开操作面板", SettingsKeys.LONG_PRESS_PANEL_ENABLE,
                getString(R.string.desc_long_press_panel_enable), LongPressPrefs.DEFAULT_ENABLED.toString()))
            // 长按顶部标题栏三模式：不响应 / 仅视频详情页 / 全部页面。
            // 默认值取 TopbarLongPressPrefs.mode()——它已经处理了 26.10.19 旧布尔开关的迁移，
            // 老用户升级后设置页显示的仍是「实际生效」的那一档，不会出现「显示开着、实际关着」。
            add(listChoose("长按顶部标题栏", SettingsKeys.TOPBAR_LONG_PRESS_MODE,
                getString(R.string.desc_topbar_long_press_mode),
                TopbarLongPressPrefs.mode(), topbarModeNames, topbarModeValues))
            add(SettingSection("switch", "创作中心", SettingsKeys.CREATIVE_ENABLE, getString(R.string.desc_creative_enable), "true"))
            add(SettingSection("switch", "搜索建议", SettingsKeys.SEARCH_SUGGESTIONS_ENABLE,
                getString(R.string.desc_search_suggestions_enable), "true"))
            // 26.11.21 反馈：没有关闭搜索历史的入口。26.11.23 起这个开关只控制**显示**
            // （用户口径：关掉仅隐藏历史区，该记录的还是记录），所以这里不再挂 clear() 回调——
            // 早先「关掉即清空」的做法已随 SearchHistoryStore 一起撤掉。
            add(SettingSection("switch", getString(R.string.setting_search_history_name), SettingsKeys.SEARCH_HISTORY_ENABLE,
                getString(R.string.desc_search_history_enable), "true"))
            add(SettingSection("switch", "默认搜索内容", SharedPreferencesUtil.SEARCH_DEFAULT_CONTENT_ENABLE,
                getString(R.string.desc_search_default_content_enable), "false"))
            add(SettingSection("switch", "识别链接", SharedPreferencesUtil.LINK_ENABLE, getString(R.string.desc_link_enable), "true"))
            add(SettingSection("switch", "隐私模式", SharedPreferencesUtil.PRIVACY_MODE,
                getString(R.string.desc_privacy_mode), "false"))

            add(SettingSection("title", "更新提醒", "", "", ""))
            add(SettingSection("switch", "新动态数量检查", SharedPreferencesUtil.DYNAMIC_UPDATE_CHECK_ENABLE,
                getString(R.string.desc_dynamic_update_check_enable), "true"))
            add(SettingSection("switch", "消息数量检查", SharedPreferencesUtil.MESSAGE_UPDATE_CHECK_ENABLE,
                getString(R.string.desc_message_update_check_enable), "true"))
            // 注意：「新消息通知」「追番更新提醒」两项已移到第一层级的「通知设置」分组
            // （`SettingGroupActivity.buildNotifyGroup()`）。别在这里加回来——两个入口指向
            // 同一个键，用户在一处改了、另一处不会刷新，看起来就像设置没生效。
            add(SettingSection("switch", "最近更新的UP主", SharedPreferencesUtil.RECENT_UP_DISPLAY_ENABLE,
                getString(R.string.desc_recent_up_display_enable), "true"))
            add(SettingSection("switch", "私信自动已读", SharedPreferencesUtil.PRIVATE_MSG_AUTO_READ_ENABLE,
                getString(R.string.desc_private_msg_auto_read_enable), "true"))
            // 反馈 #121：进私信页那句「私信有可能被拦截」的提示，默认仍然显示
            add(SettingSection("switch", getString(R.string.settingtext_settingprefactivity_033),
                SettingsKeys.PRIVATE_MSG_INTERCEPT_TIP_ENABLE,
                getString(R.string.desc_private_msg_intercept_tip), "true"))
            add(SettingSection("switch", "夜深了", SharedPreferencesUtil.NIGHT_REMINDER_ENABLE,
                getString(R.string.desc_night_reminder), "true"))
            add(SettingSection("switch", "后台自动检查更新", SharedPreferencesUtil.AUTO_UPDATE_CHECK_ENABLE,
                getString(R.string.text_update_background_check_desc), "true"))

            add(SettingSection("title", "交互优化", "", "", ""))
            add(SettingSection("switch", getString(R.string.setting_block_right_swipe_back),
                SettingsKeys.BLOCK_RIGHT_SWIPE_BACK, getString(if (android.os.Build.VERSION.SDK_INT >= 29)
                    R.string.desc_block_right_swipe_back else R.string.desc_block_right_swipe_legacy),
                "false", SettingsAdapter.SwitchExtra { recreate() }))
            add(SettingSection("switch", "禁用返回键", SettingsKeys.BACK_DISABLE, getString(R.string.desc_back_disable), "false"))
            add(NonPlayerSettings.row(SettingsKeys.BACK_TO_MENU).switch(this@SettingPrefActivity))
            add(SettingSection("switch", getString(R.string.setting_back_double_exit), SettingsKeys.BACK_DOUBLE_EXIT, getString(R.string.desc_back_double_exit), "false"))
            add(SettingSection("switch", getString(R.string.setting_exit_to_background), SettingsKeys.EXIT_TO_BACKGROUND, getString(R.string.desc_exit_to_background), "true"))
            // 默认值必须与消费方 OptionalFeatures.toySwipeBackDisabled() 一致（那边是 true）：
            // 写 "false" 会显示「关」实际按「开」走，与「翻动时不加载图片」同款的坑。
            add(SettingSection("switch", getString(R.string.setting_toy_no_swipe), SettingsKeys.TOY_NO_SWIPE,
                getString(R.string.desc_toy_no_swipe), "true"))
            // 联动按键入口（26.12.08）：绑定逻辑在 util/KeyActionBinder，配置页单独一个列表页。
            // 这里只是跳转，行内不显示当前绑了几项——绑定的键名太长，塞进描述会把整行挤爆。
            add(SettingSection("nav", getString(R.string.setting_key_binding_name), "",
                getString(R.string.desc_key_binding), "",
                SettingsAdapter.NavExtra(R.drawable.icon_setting_key, {
                    this@SettingPrefActivity.startActivity(
                        Intent(this@SettingPrefActivity, KeyBindingActivity::class.java)
                    )
                })))
            add(SettingSection("switch", "禁止视频在相册中显示", SettingsKeys.SAVE_BAN_GALLERY, getString(R.string.desc_ban_gallery), "true"))
            add(SettingSection("nav", "刷新已下载视频的相册显示", "",
                "按上方开关重新扫描当前下载目录，实际显示取决于系统相册", "",
                SettingsAdapter.NavExtra(R.drawable.icon_setting_download, { refreshGallery() })))
            add(SettingSection("switch", "请求JPG格式图片", SettingsKeys.IMAGE_REQUEST_JPG,
                getString(R.string.desc_img_request_jpg), "false"))
            // 默认值必须与消费方 ImageAutoLoadScrollListener 一致（那边是 getBoolean(..., true)）：
            // 写 "false" 时界面显示「关」、实际却按「开」在省图，用户会以为图片加载不出来（26.11.08 修）。
            add(SettingSection("switch", "翻动时不加载图片", SettingsKeys.IMAGE_NO_LOAD_ONSCROLL,
                getString(R.string.desc_img_no_load_onscroll), "true"))
            // 26.12.12：长图（分块路径）打开时按宽填满屏宽，一进来就是可读宽度、上下滑着看；
            // 关掉即回到「整图适配」的旧样子（先看整张缩略图，长图基本是一条细线）。
            // 默认值必须与消费方 ImageViewerActivity 读的 SettingsKeys.UI_LONG_IMAGE_WIDTH_FILL_DEFAULT 一致。
            add(SettingSection("switch", getString(R.string.setting_long_image_width_fill_name),
                SettingsKeys.UI_LONG_IMAGE_WIDTH_FILL, getString(R.string.desc_long_image_width_fill), "true"))
            // 26.12.12：评论区 / 动态首图默认按图片自身宽高比完整预览（不再被压成横幅）；
            // 关掉即回到原来的封面式预览。默认值必须与消费方（ReplyAdapter / DynamicHolder 读的
            // SettingsKeys.UI_IMAGE_PREVIEW_ORIGINAL_DEFAULT）一致。
            add(SettingSection("switch", getString(R.string.setting_image_preview_original_name),
                SettingsKeys.UI_IMAGE_PREVIEW_ORIGINAL, getString(R.string.desc_image_preview_original), "true"))
            add(SettingSection("switch", "异步加载布局", SharedPreferencesUtil.ASYNC_INFLATE_ENABLE,
                getString(R.string.desc_async_inflate_enable), "true"))
            add(SettingSection("switch", "新提示信息显示方式", SharedPreferencesUtil.SNACKBAR_ENABLE,
                "打开此选项，会启用新提示信息显示方式", "true"))

            add(SettingSection("title", "视觉", "", "", ""))
            add(SettingSection("switch", "我的关注列表分组", SharedPreferencesUtil.FOLLOW_GROUP_MODE,
                getString(R.string.desc_follow_group_mode), "true"))
        }

        // 可选输入项只在手表分组展示。旧链接仅在本页未命中、且目标行仍可用时转发。
        val highlight = intent.getStringExtra("highlight")
        val highlightId = intent.getStringExtra(SettingTargets.HIGHLIGHT_ID)
        if ((!highlight.isNullOrBlank() || !highlightId.isNullOrBlank()) &&
            SettingTargets.highlight(sections, highlightId, highlight) < 0 &&
            SettingTargets.highlight(OptionalFeatures.inputSettingsSections(this), highlightId, highlight) >= 0) {
            startActivity(Intent(this, SettingGroupActivity::class.java).apply {
                putExtra("group_type", "watch_input")
                putExtra("group_title", getString(R.string.reorganize_groups_watch_input))
                putExtra("highlight", highlight)
                putExtra(SettingTargets.HIGHLIGHT_ID, highlightId)
            })
            finish()
            return
        }

        recyclerView.setHasFixedSize(true)

        val adapter = SettingsAdapter(this, sections)
        settingsAdapter = adapter
        setAdapter(adapter)

        setRefreshing(false)
        RoundChoiceListOverlay.install(this, recyclerView, useNearestEdge = true)

        scrollToHighlight(sections, highlight)
    }

    /**
     * 承接 list_choose 的选择结果（本页以前没有 `list_choose`，所以没这个回调；不写就是「点了没反应」）。
     *
     * SettingsAdapter 用 `REQUEST_CODE_LIST_CHOOSE` 打开 [com.RobinNotBad.BiliClient.activity.ListChooseActivity]，
     * 回写逻辑与分组页共用 [applyListChooseResult]。
     */
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        applyListChooseResult(requestCode, resultCode, data, sections) { settingsAdapter?.notifyItemChanged(it) }
    }
}
