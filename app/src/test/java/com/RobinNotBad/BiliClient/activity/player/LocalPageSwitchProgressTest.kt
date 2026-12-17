package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.model.LocalPageMedia
import com.RobinNotBad.BiliClient.util.LocalVideoProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalPageSwitchProgressTest {
    @get:Rule val root = TemporaryFolder()

    private fun media(page: String): LocalPageMedia =
        LocalPageMedia(File(root.newFolder(page), "video.mp4").apply { createNewFile() }.path, "", "")

    @Test
    fun `切 P 先保存旧页 12 秒再读取新页 22 秒`() {
        val old = File(root.newFolder("P1"), "progress").apply { writeText("1000") }
        val next = media("P2")
        val new = File(File(next.videoFile).parentFile, "progress").apply { writeText("22000") }

        val result = LocalPageSwitchProgress.prepare(
            next, previousReady = true, autoAdvance = false, resumeEnabled = true,
            savePrevious = { old.writeText("12000") },
            readTarget = { directory ->
                assertEquals("12000", old.readText()) // 必须写在读新页之前。
                File(directory, new.name).readText().toLong()
            },
        )!!

        assertEquals(new.parentFile, result.directory)
        assertEquals(22_000L, result.historyMs)
        assertEquals("22000", new.readText())
    }

    @Test
    fun `从根层进入同一文件时也读取刚落盘的位置`() {
        val next = media("P1")
        val saved = File(File(next.videoFile).parentFile, "progress").apply { writeText("1000") }
        val result = LocalPageSwitchProgress.prepare(
            next, previousReady = true, autoAdvance = false, resumeEnabled = true,
            savePrevious = { saved.writeText("12000") },
            readTarget = { File(it, saved.name).readText().toLong() },
        )
        assertEquals(12_000L, result?.historyMs)
    }

    @Test
    fun `关闭从历史位置播放仍保存旧页但从头起播`() {
        var saved = false
        val result = LocalPageSwitchProgress.prepare(
            media("P2"), previousReady = true, autoAdvance = false, resumeEnabled = false,
            savePrevious = { saved = true }, readTarget = { error("开关关闭时不读历史") },
        )
        assertEquals(true, saved)
        assertEquals(0L, result?.historyMs)
    }

    @Test
    fun `自动下一 P 即使打开续播也从头播放`() {
        val result = LocalPageSwitchProgress.prepare(
            media("P2"), previousReady = true, autoAdvance = true, resumeEnabled = true,
            savePrevious = {}, readTarget = { error("自动连播不能读取历史") },
        )
        assertEquals(0L, result?.historyMs)
    }

    @Test
    fun `快速连点时不把尚未就绪的中间页写入磁盘`() {
        val result = LocalPageSwitchProgress.prepare(
            media("P3"), previousReady = false, autoAdvance = false, resumeEnabled = true,
            savePrevious = { error("不能将旧页时间写入未就绪的中间页") },
            readTarget = { 22_000L },
        )
        assertEquals(22_000L, result?.historyMs)
    }

    @Test
    fun `目标文件缺失时不保存也不取断点`() {
        val missing = LocalPageMedia(File(root.root, "missing.mp4").path, "", "")
        val result = LocalPageSwitchProgress.prepare(
            missing, previousReady = true, autoAdvance = false, resumeEnabled = true,
            savePrevious = { error("切换未确认") }, readTarget = { error("目标不可用") },
        )
        assertNull(result)
    }

    @Test
    fun `时长变化后只接受离片尾超过 5 秒的续播断点`() {
        val result = LocalPageSwitchProgress.prepare(
            media("P2"), previousReady = false, autoAdvance = false, resumeEnabled = true,
            savePrevious = {}, readTarget = { 22_000L },
        )!!
        assertEquals(0L, LocalVideoProgress.resumeTargetMs(result.historyMs, 27_000L))
        assertEquals(22_000L, LocalVideoProgress.resumeTargetMs(result.historyMs, 27_001L))
    }
}
