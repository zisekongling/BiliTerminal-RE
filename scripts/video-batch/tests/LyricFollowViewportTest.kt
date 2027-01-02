package com.RobinNotBad.BiliClient.activity.player

import android.app.Activity
import android.app.Application
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 真实歌词行布局 + 高亮换行 + RecyclerView；用合成文字，不需要音源或账号。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34], qualifiers = "w240dp-h240dp-round-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricFollowViewportTest {
    private class Holder(view: View) : RecyclerView.ViewHolder(view)

    private class Screen(val fixed: Boolean, val text: String, val translation: String) {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val list = RecyclerView(activity)
        var following = true
        var active = 0
        val layout = if (fixed) LyricFollowLayoutManager(activity) { following && it == active }
            else LinearLayoutManager(activity)
        init {
            list.layoutManager = layout
            list.adapter = object : RecyclerView.Adapter<Holder>() {
                override fun getItemCount() = 30
                override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(
                    LayoutInflater.from(parent.context).inflate(R.layout.item_audio_lyric, parent, false))
                override fun onBindViewHolder(holder: Holder, position: Int) {
                    holder.itemView.findViewById<TextView>(R.id.item_lyric_main).apply {
                        this.text = if (position == 11) this@Screen.text else "测试"
                        textSize = if (position == active) 14f else 11.5f
                    }
                    holder.itemView.findViewById<TextView>(R.id.item_lyric_trans).apply {
                        text = if (position == 11) translation else ""
                        visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
                    }
                }
            }
            list.setPadding(0, 3, 0, 4)
        }
        fun layoutOnly(height: Int = 106) {
            fun spec(i: Int) = View.MeasureSpec.makeMeasureSpec(i, View.MeasureSpec.EXACTLY)
            list.measure(spec(144), spec(height))
            list.layout(0, 0, 144, height)
        }
        fun advance() {
            layoutOnly()
            active = 11
            list.adapter!!.notifyItemChanged(active)
            if (layout is LyricFollowLayoutManager) layout.follow(active)
            else layout.scrollToPositionWithOffset(active, (list.height * 0.36f).toInt().coerceAtLeast(16))
            layoutOnly()
        }
        fun row() = checkNotNull(layout.findViewByPosition(active))
    }

    @Test fun 双语长句放得下时原文译文同屏且旧锚点裁掉译文() {
        for (fixed in listOf(false, true)) {
            val s = Screen(fixed, "Alpha beta gamma delta epsilon", "测试译文甲乙丙丁戊己庚辛壬癸".repeat(2))
            s.advance()
            val row = s.row()
            val trans = row.findViewById<TextView>(R.id.item_lyric_trans)
            val bottom = row.top + trans.bottom
            val end = s.list.height - s.list.paddingBottom
            println("API=${android.os.Build.VERSION.SDK_INT} fixed=$fixed row=${row.top}..${row.bottom} " +
                "translation=${row.top + trans.top}..$bottom lines=${trans.lineCount} viewport=${s.list.paddingTop}..$end")
            assertTrue("夹具必须产生真实换行", trans.lineCount >= 2)
            assertTrue("整行能够放进视口：${row.height}/$end", row.height <= end - s.list.paddingTop)
            if (fixed) {
                assertTrue(row.top >= s.list.paddingTop && bottom <= end)
                val y = row.top
                s.list.requestLayout(); s.layoutOnly()
                assertEquals(y, s.row().top)
            } else assertTrue("原锚点必须裁到译文：$bottom / $end", bottom > end)
        }
    }

    @Test fun 原文多行时旧锚点会把整条短译文藏起来() {
        for (fixed in listOf(false, true)) {
            val s = Screen(fixed, "Alpha beta gamma delta epsilon zeta eta theta iota kappa", "测试译文")
            s.advance()
            val row = s.row()
            val trans = row.findViewById<TextView>(R.id.item_lyric_trans)
            val end = s.list.height - s.list.paddingBottom
            assertTrue(row.height <= end - s.list.paddingTop)
            println("API=${android.os.Build.VERSION.SDK_INT} shortTranslation fixed=$fixed " +
                "translation=${row.top + trans.top}..${row.top + trans.bottom} viewportEnd=$end")
            if (fixed) assertTrue(row.top + trans.bottom <= end)
            else assertTrue("旧实现应裁掉整条译文", row.top + trans.top >= end)
        }
    }

    @Test fun 短句保持原锚点且超高句保住原文开头() {
        val short = Screen(true, "测试", "")
        short.advance()
        val viewport = short.list.height - short.list.paddingTop - short.list.paddingBottom
        assertEquals(short.list.paddingTop + (viewport * 0.36f).toInt(), short.row().top)
        val tall = Screen(true, "较长的原文".repeat(16), "译文")
        tall.advance()
        assertTrue(tall.row().height > viewport)
        assertEquals(tall.list.paddingTop, tall.row().top)
    }

    @Test fun 同一句重排后仅按新视口纠偏() {
        val s = Screen(true, "Alpha beta gamma delta epsilon", "测试译文甲乙丙丁戊己庚辛壬癸".repeat(2))
        s.advance()
        val rowHeight = s.row().height
        val height = rowHeight + s.list.paddingTop + s.list.paddingBottom + 2
        s.layoutOnly(height)
        assertTrue(s.row().top >= s.list.paddingTop)
        assertTrue(s.row().bottom <= height - s.list.paddingBottom)
    }

    @Test fun 手动翻看期间布局不额外纠正滚动() {
        val s = Screen(true, "较长的原文".repeat(16), "译文")
        s.layoutOnly()
        val start = s.layout.findFirstVisibleItemPosition()
        val top = s.layout.findViewByPosition(start)!!.top
        s.active = 11
        (s.layout as LyricFollowLayoutManager).follow(11)
        // 自动跟行已发出、尚未布局，手指先按下或页面离开。
        s.following = false
        s.layoutOnly()
        assertEquals(start, s.layout.findFirstVisibleItemPosition())
        assertEquals(top, s.layout.findViewByPosition(start)!!.top)
    }

    @Test fun 布局前跳词只跟最后一个时间位置() {
        val s = Screen(true, "测试", "译文")
        s.layoutOnly()
        val lm = s.layout as LyricFollowLayoutManager
        s.active = 11
        lm.follow(11)
        s.active = 21
        lm.follow(21)
        s.layoutOnly()
        assertNotNull(lm.findViewByPosition(21))
        assertNull(lm.findViewByPosition(11))
    }
}
