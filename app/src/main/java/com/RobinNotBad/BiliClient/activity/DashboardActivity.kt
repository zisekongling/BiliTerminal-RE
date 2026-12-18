package com.RobinNotBad.BiliClient.activity

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.activity.dashboard.DashboardCounts
import com.RobinNotBad.BiliClient.activity.dashboard.DashboardPanels
import com.RobinNotBad.BiliClient.activity.dashboard.DashboardPanels.State
import com.RobinNotBad.BiliClient.activity.user.favorite.FavoriteFolderListActivity
import com.RobinNotBad.BiliClient.activity.video.local.LocalListActivity
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.*
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppThemeStore
import com.RobinNotBad.BiliClient.ui.appearance.theme.DashboardLayout
import com.RobinNotBad.BiliClient.util.*
import com.google.android.material.button.MaterialButton

/** 主题仅选择卡片及位置；文案、数据和用户点击后的原生导航完全由终端生成。 */
class DashboardActivity : InstanceActivity() {
    private var generation = 0
    private var opening = false
    // 顶栏包含主菜单退路；这里的结构只由专属、受限 dashboard 契约控制。
    override val allowDslPageRewrite: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dashboard)
        setPageName(getString(R.string.dashboard_name))
        setMenuClick()
    }

    override fun onResume() { super.onResume(); render() }

    override fun onPause() { generation++; opening = false; super.onPause() }

    private fun owner() = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)

    private fun session() = PlaySessionStore.last()?.takeIf {
        it.mid == owner() && ResumeEligibility.isResumable(it, System.currentTimeMillis())
    }

    private fun state(id: String, last: PlaySession?) = DashboardPanels.state(
        id, NetWorkUtil.isNetworkAvailable(this), owner(), last?.mid, last?.type == PlayerData.TYPE_LOCAL
    )

    private fun appearance(): DashboardLayout {
        if (!AppThemeStore.hasActivePluginOverrides(filesDir)) return DashboardLayout.NATIVE
        val store = AppThemeStore.get(filesDir)
        // 支持主题继承；循环、缺父和无配置按内置卡片顺序显示。
        var id: String? = store.currentConfig().effectiveThemeId
        val seen = mutableSetOf<String>()
        while (id != null && seen.size < 9 && seen.add(id)) {
            val def = store.registry.get(id) ?: break
            def.dashboard?.let { return it }
            id = def.manifest.extendsThemeId
        }
        return DashboardLayout.NATIVE
    }

    private fun render() {
        val form = appearance()
        val parent = findViewById<LinearLayout>(R.id.dashboard_panels)
        parent.removeAllViews()
        val config = resources.configuration
        val columns = form.columns(config.screenWidthDp, config.fontScale)
        val last = session()
        for (group in form.panels.chunked(columns)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            parent.addView(row, LinearLayout.LayoutParams(-1, -2))
            for (id in group) {
                val available = state(id, last)
                val button = MaterialButton(this).apply {
                    text = label(id, available, last)
                    minHeight = (48 * resources.displayMetrics.density + 0.5f).toInt()
                    isAllCaps = false
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    // 原生按钮读出不可用状态；文案解释原因，保持标准触控和焦点行为。
                    isEnabled = available == State.READY
                    setOnClickListener { openPanel(id) }
                }
                row.addView(button, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
    }

    private fun label(id: String, availability: State, last: PlaySession?): String = when (id) {
        "continue" -> when {
            availability == State.EMPTY -> getString(R.string.dashboard_no_resume)
            availability == State.OFFLINE -> getString(R.string.dashboard_resume_offline)
            !last?.title.isNullOrBlank() -> getString(R.string.dashboard_continue_named, last?.title)
            else -> getString(R.string.dashboard_continue)
        }
        "favorites" -> when (availability) {
            State.GUEST -> getString(R.string.dashboard_login_needed)
            State.OFFLINE -> getString(R.string.dashboard_offline)
            else -> DashboardCounts.folders(owner())?.second?.let { getString(R.string.dashboard_folders_count, it) }
                ?: getString(R.string.dashboard_favorites)
        }
        else -> DashboardCounts.downloads()?.let { getString(R.string.dashboard_downloads_count, it) }
            ?: getString(R.string.dashboard_downloads)
    }

    private fun openPanel(id: String) {
        val now = session()
        if (state(id, now) != State.READY || opening) { render(); return }
        when (id) {
            "downloads" -> {
                // 缓存是一级页（InstanceActivity），和从主菜单切栏目一样，不在它下面压一层旧主页。
                startActivity(Intent(this, LocalListActivity::class.java).putExtra("from", MenuConfig.OFFLINE_START))
                finish()
            }
            "favorites" -> startActivity(Intent(this, FavoriteFolderListActivity::class.java))
            "continue" -> {
                val expected = now ?: return
                val ticket = ++generation
                opening = true
                CenterThreadPool.run {
                    // 本地缓存重建/番剧定位可能涉及磁盘或网络，只有用户点击时才执行。
                    val destination = runCatching {
                        if (session() != expected) null else ResumeEntryResolver.resolve(this)
                    }.getOrNull()
                    val intent = runCatching {
                        when (destination) {
                            is ResumeEntry.Play -> destination.intent
                            is ResumeEntry.MediaDetail -> ResumeDetailIntents.build(this, destination.target)
                            else -> null
                        }
                    }.getOrNull()
                    runOnUiThread {
                        if (ticket != generation || isFinishing || isDestroyed) return@runOnUiThread
                        opening = false
                        if (owner() != expected.mid || state("continue", expected) != State.READY || session() != expected) {
                            render(); return@runOnUiThread
                        }
                        when {
                            intent != null -> startActivity(intent)
                            destination is ResumeEntry.LiveRoom -> TerminalContext.getInstance().enterLiveDetailPage(this, destination.roomId)
                            else -> { MsgUtil.showMsg(getString(R.string.msg_resume_detail_fail)); render() }
                        }
                    }
                }
            }
        }
    }
}
