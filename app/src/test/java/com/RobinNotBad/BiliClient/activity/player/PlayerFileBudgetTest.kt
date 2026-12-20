package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlayerFileBudgetTest {
    @Test
    fun ordinaryPlayerFilesStayBelowTwoThousandLines() {
        // Gradle 的应用模块单测从 app/ 执行。听歌页与短视频各有自己的入口，不套用普通播放器的门槛。
        val dir = File("src/main/java/com/RobinNotBad/BiliClient/activity/player")
        val sharedPlayerDir = File("src/main/java/com/RobinNotBad/BiliClient/player")
        val sharedFiles = listOf("PlayerNewUiController.kt", "PlayerMorePanel.kt").map { File(sharedPlayerDir, it) }
        val files = dir.walkTopDown().filter {
            it.isFile && it.name.startsWith("Player") && it.extension == "kt"
        }.toList() + sharedFiles
        assertTrue("普通播放器源文件目录不可读：$dir", files.any { it.name == "PlayerActivity.kt" })
        assertTrue("找不到普通播放器的新版控制层或更多面板", sharedFiles.all { it.isFile })
        val overBudget = files.map { it.name to it.useLines { lines -> lines.count() } }
            .filter { (_, lines) -> lines >= 2_000 }
        assertTrue(
            overBudget.joinToString(prefix = "普通播放器文件须少于 2,000 行：", separator = "、") { (path, lines) ->
                "$path（$lines 行）"
            },
            overBudget.isEmpty()
        )
    }
}
