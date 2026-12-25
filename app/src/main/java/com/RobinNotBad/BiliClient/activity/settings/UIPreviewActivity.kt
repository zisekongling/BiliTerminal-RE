package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.util.view.ReadingViewport
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.ui.widget.RotaryRecyclerView
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.view.CalibratedFisheye
import android.annotation.SuppressLint
import android.os.Bundle
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity

class UIPreviewActivity : BaseActivity() {

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setting_ui_preview)
        val scroll = findViewById<ScrollView>(R.id.readingViewport)
        if (!CalibratedFisheye.eligible(this)) {
            ReadingViewport.rows(scroll, findViewById(R.id.previewList))
            return
        }
        // 预览与推荐/评论走同一真实列表路径，不用静态样例近似鱼眼效果。
        val list = RotaryRecyclerView(this)
        val parent = scroll.parent as ViewGroup
        val pos = parent.indexOfChild(scroll)
        parent.removeView(scroll)
        // 与旧 ScrollView 用不同 ID，重建跨两种布局时不能互读不兼容的 SavedState。
        list.id = R.id.recyclerView
        list.layoutManager = CustomLinearManager(this)
        list.adapter = Samples()
        parent.addView(list, pos, scroll.layoutParams)
    }

    private class Samples : RecyclerView.Adapter<SampleHolder>() {
        private val layouts = intArrayOf(R.layout.cell_user_list, R.layout.cell_video_list,
            R.layout.cell_article_list, R.layout.cell_reply_list)
        override fun getItemCount() = layouts.size
        override fun getItemViewType(position: Int) = layouts[position]
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            SampleHolder(LayoutInflater.from(parent.context).inflate(viewType, parent, false))
        override fun onBindViewHolder(holder: SampleHolder, position: Int) = Unit
    }

    private class SampleHolder(view: View) : RecyclerView.ViewHolder(view)
}