package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.local.LocalFolderActivity
import com.RobinNotBad.BiliClient.adapter.video.CacheListAdapter
import com.RobinNotBad.BiliClient.util.CacheChangeSignal
import com.RobinNotBad.BiliClient.util.CacheCollectionOrder
import com.RobinNotBad.BiliClient.util.CacheCollectionOrderStore
import com.RobinNotBad.BiliClient.util.CacheSortOrder
import com.RobinNotBad.BiliClient.util.CacheSortStore
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

/** 真实分类文件夹入口和适配器：用下载后的顺序快照，不联网，不播放、不触碰用户真实缓存。 */
class LocalCollectionSortEntryTest {
    @Test fun cachedCollectionOrderPreservesManualFolderOrder() {
        val inst = InstrumentationRegistry.getInstrumentation()
        require(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val root = FileUtil.resolveVideoDownloadDir(inst.targetContext)
            ?: error("缓存根不可写")
        require(root == FileUtil.getVideoDownloadPath())
        val index = File(root, ".folders_info.json")
        check(!index.exists()) { "已有文件夹索引，拒绝覆盖" }
        val prefix = "测试合集排序-${UUID.randomUUID().toString().take(8)}"
        val folder = "$prefix-夹"
        val titles = listOf("$prefix-第三集", "$prefix-独立视频", "$prefix-第一集", "$prefix-第二集")
        val aids = listOf(103L, 90L, 101L, 102L).map { 998800000000L + it }
        val prefs = SharedPreferencesUtil.getSharedPreferences()!!
        val keys = listOf("cache_collection_order_v1", SettingsKeys.CACHE_SORT_FIELD, SettingsKeys.CACHE_SORT_ASCENDING)
        val old = prefs.all.filterKeys { it in keys }
        val created = ArrayList<File>()
        val indexContent = JSONArray().put(JSONObject().put("name", folder).put("videoTitles", JSONArray(titles))).toString()
        var indexOwned = false
        try {
            indexOwned = index.createNewFile()
            check(indexOwned)
            index.writeText(indexContent)
            for ((i, title) in titles.withIndex()) {
                val dir = File(root, title)
                check(dir.mkdir())
                created.add(dir)
                File(dir, "video.mp4").writeBytes(byteArrayOf(0))
                File(dir, ".video_meta.json").writeText(JSONObject().put("title", title)
                    .put("folderName", folder).put("aid", aids[i]).put("durationProbedMs", 20_000L).toString())
            }
            CacheCollectionOrderStore.resetMemoryOnlyForTest()
            CacheCollectionOrderStore.remember(CacheCollectionOrder.Group(998800001L, listOf(aids[2], aids[3], aids[0])))
            // 独立视频已确认单独一组，测试无需发出任何真实网络请求。
            CacheCollectionOrderStore.remember(CacheCollectionOrder.Group(998800002L, listOf(aids[1])))
            CacheChangeSignal.markChanged()
            val intent = Intent(inst.targetContext, LocalFolderActivity::class.java)
                .putExtra(LocalFolderActivity.EXTRA_FOLDER_NAME, folder)

            fun checkOrder(spec: CacheSortOrder.Spec?, expected: List<String>) {
                if (spec == null) {
                    check(prefs.edit().remove(SettingsKeys.CACHE_SORT_FIELD).remove(SettingsKeys.CACHE_SORT_ASCENDING).commit())
                } else CacheSortStore.save(spec)
                ActivityScenario.launch<LocalFolderActivity>(intent).use { scene ->
                    val deadline = SystemClock.uptimeMillis() + 10_000L
                    var actual = emptyList<String>()
                    do {
                        scene.onActivity { page ->
                            val adapter = page.findViewById<RecyclerView>(R.id.recyclerView).adapter as? CacheListAdapter
                            actual = adapter?.displayedVideoTitles.orEmpty()
                        }
                        if (actual == expected) break
                        SystemClock.sleep(40)
                    } while (SystemClock.uptimeMillis() < deadline)
                    assertEquals(expected, actual)
                }
            }
            // 用户不必选择排序档位，打开分类文件夹即按原合集顺序。
            checkOrder(null, listOf(titles[2], titles[1], titles[3], titles[0]))
            check(!prefs.contains(SettingsKeys.CACHE_SORT_FIELD)) { "自动排序不能写成用户手动选择" }
            checkOrder(CacheSortOrder.Spec.MANUAL, titles)
            checkOrder(null, listOf(titles[2], titles[1], titles[3], titles[0]))
            assertEquals(indexContent, index.readText())
        } finally {
            val editor = prefs.edit()
            for (key in keys) {
                when (val value = old[key]) {
                    is String -> editor.putString(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    else -> editor.remove(key)
                }
            }
            assertTrue(editor.commit())
            CacheCollectionOrderStore.resetMemoryOnlyForTest()
            for (dir in created) {
                File(dir, "video.mp4").delete()
                File(dir, ".video_meta.json").delete()
                check(dir.delete()) { "夹具未清理" }
            }
            if (indexOwned) check(index.delete())
            CacheChangeSignal.markChanged()
        }
    }
}
