package com.RobinNotBad.BiliClient.activity.settings

import android.content.Intent
import android.os.Bundle
import androidx.recyclerview.widget.LinearLayoutManager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.activity.settings.PlayerSettingsCatalog as Catalog
import com.RobinNotBad.BiliClient.activity.settings.PlayerSettingsPlan.Fold
import com.RobinNotBad.BiliClient.activity.settings.PlayerSettingsPlan.Page
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 原「完整设置」入口。每个任务复用本页，返回时保留上一级位置和已展开的选项。 */
class SettingTerminalPlayerActivity : RefreshListActivity() {
    /** 当前任务子页；不能叫 page，基类 RefreshListActivity 的 page 是分页页码。 */
    private var taskPage: Page? = null
    private val expanded = mutableSetOf<Fold>()
    private var sections = emptyList<SettingSection>()
    private var firstResume = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        taskPage = Page.values().firstOrNull { it.id == intent.getStringExtra(Catalog.EXTRA_PAGE) }
        savedInstanceState?.getStringArrayList("expanded")?.let { saved ->
            expanded.addAll(Fold.values().filter { it.name in saved })
        }
        var target = intent.getStringExtra(Catalog.EXTRA_TARGET)
        val legacy = intent.getStringExtra("highlight")
        if (target == null && !legacy.isNullOrBlank()) {
            if (legacy == getString(R.string.player_s_skip_mode_name)) {
                startActivity(Intent(this, SettingSkipActivity::class.java).putExtra("highlight", legacy))
                finish()
                return
            }
            val item = Catalog.items(this).firstOrNull { it.legacyName == legacy || it.section.name == legacy }
            val fold = Fold.values().firstOrNull { getString(it.title) == legacy }
            taskPage = item?.route?.page ?: fold?.let { f -> PlayerSettingsPlan.rows.first { it.fold == f }.page }
                ?: Catalog.legacyPage(this, legacy)
            target = item?.route?.id ?: fold?.let { Catalog.foldId(it) }
        }
        recyclerView.setHasFixedSize(true)
        setPageName(getString(taskPage?.title ?: R.string.reorganize_player_root))
        render(if (savedInstanceState == null) target else null)
        setRefreshing(false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("expanded", ArrayList(expanded.map { it.name }))
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (!firstResume && !isFinishing) render()
        firstResume = false
    }

    private fun render(target: String? = null) {
        val rows = ArrayList<SettingSection>()
        val current = taskPage
        var focus = -1
        if (current == null) {
            for (task in Page.values()) rows += Catalog.pageRow(this, task)
        } else {
            val items = Catalog.items(this, current)
            val selected = items.firstOrNull { it.route.id == target }
            val required = selected?.let { Catalog.prerequisite(it.route.key) }
            val destination = if (required == null) selected else items.firstOrNull { it.route.key == required }
            destination?.route?.fold?.let { expanded += it }
            for ((fold, group) in items.groupBy { it.route.fold }) {
                if (fold != null) {
                    if (Catalog.foldId(fold) == target) {
                        expanded += fold
                        focus = rows.size
                    }
                    val isExpanded = fold in expanded
                    val state = getString(if (isExpanded) R.string.reorganize_player_collapse else R.string.reorganize_player_expand)
                    val count = group.count { it.section.id.isNotBlank() && SharedPreferencesUtil.contains(it.section.id) }
                    val summary = if (count == 0) state else getString(R.string.reorganize_player_changed, state, count)
                    val trailing = if (isExpanded) R.drawable.icon_setting_chevron_up else R.drawable.icon_setting_chevron_down
                    rows += Catalog.nav(this, fold.title, summary, foldIcon(fold), trailing) {
                        if (!expanded.remove(fold)) expanded.add(fold)
                        render()
                    }
                    if (!isExpanded) continue
                }
                for (item in group) {
                    if (Catalog.prerequisite(item.route.key) != null) continue
                    if (item == destination) {
                        focus = rows.size
                        if (required != null) rows += note(Catalog.requiresText(this, item))
                    }
                    rows += item.section
                    when (item.route.key) {
                        SettingsKeys.PLAYER_BACKGROUND -> if (Catalog.backgroundBlocked()) {
                            rows += Catalog.nav(this, R.string.reorganize_player_blocked,
                                getString(R.string.setting_player_playback_notification), current.icon) {
                                val index = sections.indexOfFirst { it.id == SettingsKeys.PLAYBACK_NOTIFICATION }
                                if (index >= 0) highlight(index)
                            }
                        }
                        SettingsKeys.PLAYBACK_NOTIFICATION -> rows += note(getString(R.string.reorganize_player_permission))
                    }
                }
            }
        }
        val scrollState = recyclerView.layoutManager?.onSaveInstanceState()
        sections = rows
        val adapter = SettingsAdapter(this, rows)
        adapter.onSettingChanged = { _, _ -> recyclerView.post { if (!isFinishing && !isDestroyed) render() } }
        setAdapter(adapter)
        if (focus >= 0) highlight(focus)
        else if (scrollState != null) recyclerView.layoutManager?.onRestoreInstanceState(scrollState)
    }

    private fun foldIcon(fold: Fold): Int = when (fold) {
        Fold.DASH -> R.drawable.icon_setting_updates
        Fold.VOLUME -> R.drawable.icon_setting_sound
        Fold.LISTEN -> R.drawable.icon_setting_habits
        Fold.FILTER -> R.drawable.icon_setting_danmaku
        Fold.SCENE -> R.drawable.icon_setting_player_ui
        Fold.LOAD -> R.drawable.icon_setting_download
        Fold.COLLECTION -> R.drawable.icon_setting_favorites
        Fold.GESTURES -> R.drawable.icon_setting_gesture
        Fold.LONGPRESS -> R.drawable.icon_setting_long_press
        Fold.TOP -> R.drawable.icon_setting_island
        Fold.COMPAT -> R.drawable.icon_setting_engine
        Fold.DEBUG -> R.drawable.icon_setting_lab
    }

    private fun note(text: String) = SettingSection("note", "", "", text, "")

    private fun highlight(index: Int) {
        recyclerView.post {
            (recyclerView.adapter as? SettingsAdapter)?.highlight(index)
            val manager = recyclerView.layoutManager as? LinearLayoutManager
            if (manager != null) manager.scrollToPositionWithOffset(index, 0)
            else recyclerView.scrollToPosition(index)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // 按当前可用项重新核对，选择期间失效的条目不能借用原来的位置写入别处。
        val active = Catalog.items(this, taskPage).filter { Catalog.prerequisite(it.route.key) == null }
        // 选项的 onSelect 回调执行后，onResume 再统一更新展开状态和摘要。
        applyListChooseResult(requestCode, resultCode, data, active.map { it.section }) { }
    }
}
