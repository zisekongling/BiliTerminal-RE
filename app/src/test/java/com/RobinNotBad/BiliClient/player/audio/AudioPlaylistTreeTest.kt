package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.player.PlayQueueMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPlaylistTreeTest {

    private fun track(id: Long, title: String = "曲目 $id", cid: Long = id * 10): AudioTrack =
        AudioTrack(aid = id, cid = cid, title = title)

    @Test
    fun `顺序与倒序切歌及边界判定`() {
        val tree = AudioPlaylistTree(
            rootTracks = listOf(track(1), track(2), track(3)),
            startIndex = 0,
            source = AudioPlaylistSource.favorite(100L, "测试收藏夹"),
            mode = PlayQueueMode.SEQUENTIAL
        )
        assertEquals(1L, tree.current()?.aid)
        assertFalse(tree.canPrevious())
        assertTrue(tree.canNext(auto = true))

        val s1 = tree.advance(auto = true)
        assertEquals(2L, s1?.track?.aid)
        val s2 = tree.advance(auto = true)
        assertEquals(3L, s2?.track?.aid)
        assertNull(tree.advance(auto = true))

        // 历史栈回退
        assertEquals(2L, tree.previous()?.aid)
        assertEquals(1L, tree.previous()?.aid)

        // 倒序
        tree.jumpTo(2)
        tree.setMode(PlayQueueMode.REVERSE)
        assertEquals(2L, tree.advance(auto = true)?.track?.aid)
        assertEquals(1L, tree.advance(auto = true)?.track?.aid)
        assertNull(tree.advance(auto = true))
    }

    @Test
    fun `单曲循环自动重播而手动切下一首`() {
        val tree = AudioPlaylistTree(
            rootTracks = listOf(track(1), track(2)),
            startIndex = 0,
            source = AudioPlaylistSource.favorite(100L, "循环测试"),
            mode = PlayQueueMode.REPEAT_ONE
        )
        val autoStep = tree.advance(auto = true)
        assertNotNull(autoStep)
        assertTrue(autoStep!!.replayCurrent)
        assertEquals(1L, autoStep.track.aid)

        val manualStep = tree.advance(auto = false)
        assertNotNull(manualStep)
        assertFalse(manualStep!!.replayCurrent)
        assertEquals(2L, manualStep.track.aid)
    }

    @Test
    fun `虚拟合集两层目录树手动进出与播完自动回根目录`() {
        val tree = AudioPlaylistTree(
            rootTracks = listOf(track(1, "单曲1"), track(2, "多P视频"), track(3, "单曲3")),
            startIndex = 1,
            source = AudioPlaylistSource.favorite(200L, "音乐收藏夹")
        )
        assertFalse(tree.isInNestedLayer)
        assertEquals("音乐收藏夹", tree.currentLayerTitle)

        // 进入第 2 条的分 P 子层
        val sub = listOf(
            AudioTrack(aid = 2, cid = 201, title = "P1"),
            AudioTrack(aid = 2, cid = 202, title = "P2")
        )
        val entered = tree.enterNestedLayer("多P视频（分P）", sub, 0)
        assertTrue(tree.isInNestedLayer)
        assertEquals(201L, entered?.cid)
        assertEquals("多P视频（分P）", tree.currentLayerTitle)

        // 子层内推进到 P2
        val p2 = tree.advance(auto = true)
        assertEquals(202L, p2?.track?.cid)
        assertFalse(p2!!.exitedNestedLayer)

        // 子层播完后自动弹回根目录，继续播「单曲3」
        val backToRoot = tree.advance(auto = true)
        assertNotNull(backToRoot)
        assertTrue(backToRoot!!.exitedNestedLayer)
        assertFalse(tree.isInNestedLayer)
        assertEquals(3L, backToRoot.track.aid)
    }

    @Test
    fun `手动退出子层回到进入前的根条目`() {
        val tree = AudioPlaylistTree(
            rootTracks = listOf(track(1), track(2), track(3)),
            startIndex = 1,
            source = AudioPlaylistSource.localFolder("车载音乐", true)
        )
        tree.enterNestedLayer("子层", listOf(track(20), track(21)), 1)
        assertTrue(tree.isInNestedLayer)
        val restored = tree.exitNestedLayer()
        assertFalse(tree.isInNestedLayer)
        assertEquals(2L, restored?.aid)
        assertEquals(1, tree.currentIndex)
    }

    @Test
    fun `收藏夹分页追加自动去重且随机模式平滑续接`() {
        val tree = AudioPlaylistTree(
            rootTracks = listOf(track(1), track(2), track(3)),
            startIndex = 0,
            source = AudioPlaylistSource.favorite(300L, "大收藏夹", hasMore = true),
            mode = PlayQueueMode.SHUFFLE,
            seed = 42L
        )
        val added = tree.appendRootTracks(listOf(track(2), track(4), track(5)))
        assertEquals(2, added) // track(2) 被去重
        assertEquals(5, tree.rootSize)

        val visited = HashSet<Long>()
        visited.add(tree.current()!!.aid)
        while (true) {
            val step = tree.advance(auto = true) ?: break
            visited.add(step.track.aid)
        }
        assertEquals(setOf(1L, 2L, 3L, 4L, 5L), visited)
    }

    @Test
    fun `下一首插队与移除曲目`() {
        val tree = AudioPlaylistTree(
            rootTracks = listOf(track(1), track(2), track(3), track(4)),
            startIndex = 0,
            source = AudioPlaylistSource.collection(99L, "合集")
        )
        tree.enqueueNext(track(4))
        assertEquals(4L, tree.peekNext()?.aid)
        assertEquals(4L, tree.advance(auto = true)?.track?.aid)

        // 不能删除正在播的那一首
        assertFalse(tree.removeAt(tree.currentIndex))
        assertTrue(tree.removeAt(1))
        assertEquals(3, tree.currentLayerSize)
    }
}
