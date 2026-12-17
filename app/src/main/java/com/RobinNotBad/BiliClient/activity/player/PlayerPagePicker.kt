package com.RobinNotBad.BiliClient.activity.player

import android.app.Activity
import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.player.PlayerNewUiController
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.UiText

/** 只负责选集卡片的旧版与新版渲染；换集、进出层仍由调用方决定。 */
internal object PlayerPagePicker {
    data class NestRow(val visible: Boolean, val label: String?, val onClick: () -> Unit)

    fun render(
        host: Activity,
        names: ArrayList<String>,
        currentIndex: () -> Int,
        backdrop: View,
        card: View,
        title: (positionSuffix: String) -> String,
        nest: () -> NestRow,
        newUi: () -> PlayerNewUiController?,
        onPageSelected: (Int) -> Unit
    ) {
        val recycler = host.findViewById<RecyclerView>(R.id.page_selector_list)
        val adapter = PageSelectorAdapter()
        adapter.setData(names, currentIndex())
        adapter.setOnItemClickListener { index ->
            backdrop.visibility = View.GONE
            card.visibility = View.GONE
            if (index != currentIndex()) onPageSelected(index)
        }
        recycler.layoutManager = CustomLinearManager(host)
        recycler.adapter = adapter

        val size = names.size
        val positionSuffix =
            if (size <= 0) "" else host.getString(R.string.text_player_page_position, currentIndex() + 1, size)
        val pageTitle = title(positionSuffix)
        val nestView = host.findViewById<TextView>(R.id.page_selector_nest)
        val row = nest()
        nestView.visibility = if (row.visible) View.VISIBLE else View.GONE
        nestView.text = row.label
        val onNestClick: () -> Unit = {
            backdrop.visibility = View.GONE
            card.visibility = View.GONE
            row.onClick()
        }
        nestView.setOnClickListener { onNestClick() }

        newUi()?.let { ui ->
            val rows = names.toMutableList()
            if (nestView.visibility == View.VISIBLE) rows += nestView.text.toString()
            ui.showList(pageTitle, rows, currentIndex()) { index ->
                if (index < names.size) {
                    if (index != currentIndex()) onPageSelected(index)
                } else onNestClick()
            }
            return
        }
        backdrop.visibility = View.VISIBLE
        card.visibility = View.VISIBLE
    }

    fun collectionTitle(name: String?, suffix: String): String =
        UiText.fmt(UiText.of("合集 · %s"), name ?: "") + suffix

    fun multiPageTitle(context: Context, name: String?, suffix: String): String =
        context.getString(R.string.text_player_multi_page_prefix, name ?: "") + suffix

    fun rootTitle(root: String?, currentVideo: String?, local: Boolean, suffix: String): String =
        (root ?: currentVideo ?: if (local) UiText.of("文件夹连播") else UiText.of("收藏夹连播")) + suffix

    fun enterCollection(context: Context, name: String?, size: Int): String =
        context.getString(R.string.text_player_enter_collection, name ?: "", size)

    fun enterMultiPage(context: Context, size: Int): String =
        context.getString(R.string.text_player_enter_multi_page, size)
}
