package com.RobinNotBad.BiliClient.activity.video.local

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LocalCacheFileBudgetTest {
    @Test
    fun cacheListAndItsComponentsStayBelowTwoThousandLines() {
        val directory = File("src/main/java/com/RobinNotBad/BiliClient/activity/video/local")
        val files = listOf(
            "LocalListActivity.kt",
            "LocalCacheActions.kt",
            "LocalCacheBottomBar.kt",
            "LocalCachePlayback.kt"
        ).map { directory.resolve(it) }
        val failures = files.mapNotNull { file ->
            if (!file.isFile) return@mapNotNull "${file.name}（文件不存在）"
            val lines = file.useLines { it.count() }
            if (lines >= 2_000) "${file.name}（$lines 行）" else null
        }
        assertTrue(
            failures.joinToString("、", prefix = "缓存列表及其组件须少于 2,000 行："),
            failures.isEmpty()
        )
    }
}
