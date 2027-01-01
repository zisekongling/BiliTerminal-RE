package com.RobinNotBad.BiliClient.uitest

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.collection.CollectionCacheActivity
import com.RobinNotBad.BiliClient.activity.video.collection.CollectionInfoActivity
import com.RobinNotBad.BiliClient.adapter.video.MultiPageCacheAdapter
import com.RobinNotBad.BiliClient.model.Collection
import com.RobinNotBad.BiliClient.model.Stats
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.service.download.DownloadRepository
import com.RobinNotBad.BiliClient.util.TerminalContext
import org.junit.Assert.*
import org.junit.Test

/** 合成已有合集走真实信息卡入口；不发下载请求，不依赖 B 站账号。 */
class CollectionCacheEntryTest {
    @Test fun opensChooserWithoutEnqueueAndBackLeavesQueueUnchanged() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val aid = 974632001L
        val fixture = VideoInfo().apply {
            this.aid = aid
            title = "测试合集"
            collection = Collection().apply {
                title = "测试合集"; cover = ""; intro = ""; view = "0"
                sections = listOf(Collection.Section().apply {
                    title = "测试分区"
                    episodes = (1..2).map { i -> Collection.Episode().apply {
                        this.aid = aid + i; cid = aid + 10 + i; title = "分集$i"
                        arc = VideoInfo().apply {
                            this.aid = aid + i; title = "分集$i"; cover = ""; stats = Stats()
                        }
                    } }
                })
            }
        }
        val ids = fixture.collection.sections[0].episodes.map { it.cid }
        fun queue() = DownloadRepository.getAll().orEmpty().filter { it.cid in ids }.map { it.id }
        val before = queue()
        inst.runOnMainSync { TerminalContext.getInstance().refreshCachedVideo(fixture, com.RobinNotBad.BiliClient.util.NetWorkUtil.getAccountGeneration()) }
        val monitor = inst.addMonitor(CollectionCacheActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch<CollectionInfoActivity>(Intent(inst.targetContext,
                CollectionInfoActivity::class.java).putExtra("fromVideo", aid)).use { scene ->
                inst.waitForIdleSync()
                scene.onActivity {
                    assertTrue(it.findViewById<View>(R.id.btn_listen_collection).isShown)
                    val button = it.findViewById<TextView>(R.id.btn_collection_download_all)
                    assertEquals("下载全部", button.text.toString())
                    button.performClick()
                }
                val page = inst.waitForMonitorWithTimeout(monitor, 5000) as CollectionCacheActivity
                try {
                    waitReady(inst, page)
                    inst.runOnMainSync {
                        val list = page.findViewById<RecyclerView>(R.id.recyclerView)
                        val adapter = list.adapter as MultiPageCacheAdapter
                        assertEquals(2, adapter.selectedCount())
                        assertEquals(4, adapter.itemCount) // 清晰度、全选、两集
                        val row = adapter.createViewHolder(list, adapter.getItemViewType(2))
                        adapter.bindViewHolder(row, 2)
                        row.itemView.performClick()
                        assertEquals(listOf(1), adapter.selectedIndices())
                        assertTrue(page.findViewById<View>(R.id.btn_start).isEnabled)
                    }
                } finally {
                    inst.runOnMainSync { page.finish() }
                }
            }
            assertEquals(before, queue())
        } finally {
            inst.removeMonitor(monitor)
        }
    }

    private fun waitReady(inst: Instrumentation, page: CollectionCacheActivity) {
        val deadline = SystemClock.uptimeMillis() + 5000
        do {
            var ready = false
            inst.runOnMainSync { ready = page.findViewById<View>(R.id.btn_start).isEnabled }
            if (ready) return
            SystemClock.sleep(30)
        } while (SystemClock.uptimeMillis() < deadline)
        fail("缓存列表没有就绪")
    }
}
