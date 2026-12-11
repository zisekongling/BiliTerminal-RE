package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.api.SponsorBlockApi
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.player.SponsorSkipPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioV3FeaturesTest {

    // ==================== 多队列编解码与去重 ====================

    @Test
    fun multiQueueCodec_roundTripPreservesQueuesTracksAndSubTracks() {
        val sub1 = AudioTrack(aid = 10L, cid = 101L, title = "P1 | 前奏", durationSec = 120)
        val sub2 = AudioTrack(aid = 10L, cid = 102L, title = "P2 \\ 尾声", durationSec = 180)
        val mainTrack = AudioTrack(
            aid = 10L,
            cid = 101L,
            bvid = "BV1xx411c7mD",
            title = "主标题 | 含特殊符号\\",
            artist = "UP主",
            cover = "https://example.com/a.jpg",
            durationSec = 300,
            localAudioPath = "/storage/a/audio.m4a",
            localMediaDir = "/storage/a",
            localReadOnly = true,
            favType = 2,
            subTracks = listOf(sub1, sub2),
            enterableLabel = "本地多P（2集）",
            enterableKind = AudioTrack.ENTERABLE_LOCAL_PAGES
        )
        val q1 = AudioQueueSlot(
            id = "default",
            name = "通勤歌单",
            source = AudioPlaylistSource(
                sourceType = AudioSourceType.FAVORITE,
                sourceKey = "fav:12345",
                title = "我的收藏",
                mediaId = 12345L,
                favOrder = "view",
                favKeyword = "日语"
            ),
            tracks = listOf(mainTrack),
            currentIndex = 0,
            mode = PlayQueueMode.SHUFFLE,
            updatedAt = 1700000000000L
        )
        val q2 = AudioQueueSlot(
            id = "q_sleep",
            name = "助眠白噪音",
            source = AudioPlaylistSource(AudioSourceType.LOCAL_FOLDER, "local:助眠", "助眠"),
            tracks = listOf(AudioTrack(aid = 99L, cid = 999L, title = "雨声", durationSec = 600)),
            currentIndex = 99, // 越界应自动夹紧到 0
            mode = PlayQueueMode.REPEAT_ONE,
            updatedAt = 1700000001000L
        )

        val encoded = AudioMultiQueueCodec.encode(listOf(q1, q2))
        val decoded = AudioMultiQueueCodec.decode(encoded)

        assertEquals(2, decoded.size)
        assertEquals("default", decoded[0].id)
        assertEquals("通勤歌单", decoded[0].name)
        assertEquals(PlayQueueMode.SHUFFLE, decoded[0].mode)
        assertEquals(12345L, decoded[0].source.mediaId)
        assertEquals("日语", decoded[0].source.favKeyword)
        assertEquals(1, decoded[0].tracks.size)
        val dt = decoded[0].tracks[0]
        assertEquals("主标题 | 含特殊符号\\", dt.title)
        assertTrue(dt.localReadOnly)
        assertEquals(2, dt.subTracks.size)
        assertEquals("P1 | 前奏", dt.subTracks[0].title)
        assertEquals("P2 \\ 尾声", dt.subTracks[1].title)

        assertEquals("q_sleep", decoded[1].id)
        assertEquals(0, decoded[1].currentIndex) // 越界已夹紧
        assertEquals(PlayQueueMode.REPEAT_ONE, decoded[1].mode)
    }

    @Test
    fun multiQueueCodec_mergeTracksDedup_skipsExistingStableKeys() {
        val t1 = AudioTrack(aid = 1L, cid = 11L, title = "A")
        val t2 = AudioTrack(aid = 2L, cid = 22L, title = "B")
        val t3 = AudioTrack(aid = 3L, cid = 33L, title = "C")

        val (merged, added) = AudioMultiQueueCodec.mergeTracksDedup(
            existing = listOf(t1, t2),
            incoming = listOf(t2.copy(title = "B重复"), t3, t3)
        )
        assertEquals(1, added)
        assertEquals(3, merged.size)
        assertEquals("A", merged[0].title)
        assertEquals("B", merged[1].title)
        assertEquals("C", merged[2].title)
    }

    // ==================== A-B 复读状态机 ====================

    @Test
    fun abLoopPolicy_fullCycleAndLoopBack() {
        var state = AudioAbLoopPolicy.reset()
        assertEquals(AbLoopStage.OFF, state.stage)
        assertFalse(state.isActive)

        // 1. 设 A 点
        state = AudioAbLoopPolicy.cycle(state, positionMs = 30_000L, durationMs = 200_000L)
        assertEquals(AbLoopStage.POINT_A, state.stage)
        assertEquals(30_000L, state.pointAMs)
        assertFalse(AudioAbLoopPolicy.shouldLoopBack(state, 50_000L))

        // 2. 设 B 点
        state = AudioAbLoopPolicy.cycle(state, positionMs = 60_000L, durationMs = 200_000L)
        assertEquals(AbLoopStage.ACTIVE, state.stage)
        assertTrue(state.isActive)
        assertEquals(30_000L, state.pointAMs)
        assertEquals(60_000L, state.pointBMs)

        // 检查回跳与比例
        assertFalse(AudioAbLoopPolicy.shouldLoopBack(state, 59_999L))
        assertTrue(AudioAbLoopPolicy.shouldLoopBack(state, 60_000L))
        val range = AudioAbLoopPolicy.fractionRange(state, 200_000L)
        assertNotNull(range)
        assertEquals(0.15f, range!!.first, 0.001f)
        assertEquals(0.30f, range.second, 0.001f)

        // 3. 再次点击关闭
        state = AudioAbLoopPolicy.cycle(state, positionMs = 45_000L, durationMs = 200_000L)
        assertEquals(AbLoopStage.OFF, state.stage)
        assertNull(AudioAbLoopPolicy.fractionRange(state, 200_000L))
    }

    @Test
    fun abLoopPolicy_swapsWhenPointBBeforePointA() {
        val afterA = AudioAbLoopPolicy.cycle(AudioAbLoopPolicy.reset(), 80_000L, 200_000L)
        val active = AudioAbLoopPolicy.cycle(afterA, 20_000L, 200_000L)
        assertEquals(AbLoopStage.ACTIVE, active.stage)
        assertEquals(20_000L, active.pointAMs)
        assertEquals(80_000L, active.pointBMs)
    }

    // ==================== 音效 EQ 预设 ====================

    @Test
    fun eqPreset_gainCurvesAndClamping() {
        val minLv: Short = -1500
        val maxLv: Short = 1500
        assertEquals(0.toShort(), AudioEqPreset.ORIGINAL.bandLevelForHz(60, minLv, maxLv))
        assertTrue(AudioEqPreset.BASS_BOOST.bandLevelForHz(60, minLv, maxLv) > 500)
        assertTrue(AudioEqPreset.VOCAL_CLEAR.bandLevelForHz(2000, minLv, maxLv) > 500)
        assertTrue(AudioEqPreset.NIGHT_SOFT.bandLevelForHz(8000, minLv, maxLv) < -500)

        for (preset in AudioEqPreset.entries) {
            assertEquals(preset, AudioEqPreset.fromStorage(preset.storageValue))
            val lv = preset.bandLevelForHz(1000, minLv, maxLv)
            assertTrue(lv in minLv..maxLv)
        }
    }

    // ==================== 歌词延迟偏移与持久化编解码 ====================

    @Test
    fun lyricDelayCodec_effectivePositionAndRoundTrip() {
        // 正延迟：歌词延后 → 匹配时间减小
        assertEquals(9_500L, AudioLyricDelayCodec.effectivePositionMs(10_000L, 500L))
        // 负延迟：歌词提前 → 匹配时间增大
        assertEquals(10_500L, AudioLyricDelayCodec.effectivePositionMs(10_000L, -500L))
        // 下界保护
        assertEquals(0L, AudioLyricDelayCodec.effectivePositionMs(200L, 1_000L))

        assertEquals("+0.5s", AudioLyricDelayCodec.formatOffsetSeconds(500L))
        assertEquals("-1.2s", AudioLyricDelayCodec.formatOffsetSeconds(-1200L))
        assertEquals("0.0s", AudioLyricDelayCodec.formatOffsetSeconds(0L))

        val encoded = AudioLyricDelayCodec.encode(listOf("abc" to 800L, "def" to -1500L, "clamped" to 999_999L))
        val decoded = AudioLyricDelayCodec.decode(encoded)
        assertEquals(800L, decoded["abc"])
        assertEquals(-1500L, decoded["def"])
        assertEquals(AudioLyricDelayCodec.MAX_OFFSET_MS, decoded["clamped"])
    }

    // ==================== 圆屏 112° 表圈弧度验证 ====================

    @Test
    fun arcFraction_v3BezelAngles() {
        // 圆心 (100, 100)，半径 90，正下方 (100, 190) 对应 270° → 比例 0.5
        val mid = AudioUiSpec.arcFraction(100f, 190f, 100f, 100f, 90f, 24f, dragging = false)
        assertNotNull(mid)
        assertEquals(0.5f, mid!!, 0.02f)

        // 圆心正上方 (100, 10) 对应 90° → 不在底部弧内
        val top = AudioUiSpec.arcFraction(100f, 10f, 100f, 100f, 90f, 24f, dragging = false)
        assertNull(top)
    }

    // ==================== 在线曲目歌词键兼容（cid 解析前后） ====================

    @Test
    fun lyricMatchesTrack_bridgesAidOnlyAndResolvedCidKey() {
        val unresolved = AudioTrack(aid = 12345L, cid = 0L, title = "曲目A")
        val resolved = AudioTrack(aid = 12345L, cid = 67890L, title = "曲目A")
        val other = AudioTrack(aid = 99999L, cid = 67890L, title = "曲目B")
        val local = AudioTrack(
            aid = 12345L,
            cid = 0L,
            title = "本地曲目",
            localAudioPath = "/storage/song/audio.m4a",
            localMediaDir = "/storage/song"
        )

        assertTrue(AudioLyricProvider.matchesTrack(resolved, "aid:12345"))
        assertTrue(AudioLyricProvider.matchesTrack(unresolved, "bili:12345:67890"))
        assertTrue(AudioLyricProvider.matchesTrack(resolved, resolved.stableKey()))
        assertFalse(AudioLyricProvider.matchesTrack(other, "aid:12345"))
        assertFalse(AudioLyricProvider.matchesTrack(other, "bili:12345:67890"))
        // 本地曲目只能按自身 local stableKey 匹配，不误串在线 aid
        assertFalse(AudioLyricProvider.matchesTrack(local, "aid:12345"))
        assertTrue(AudioLyricProvider.matchesTrack(local, local.stableKey()))
    }

    // ==================== 队列批量删除（含当前曲目与全删） ====================

    @Test
    fun playlistTree_removeIndices_handlesNonCurrentCurrentAndAll() {
        val tracks = (1..5).map { i ->
            AudioTrack(aid = i.toLong(), cid = i * 10L, title = "第${i}首")
        }
        val tree = AudioPlaylistTree(
            rootTracks = tracks,
            startIndex = 2, // 第3首
            source = AudioPlaylistSource(AudioSourceType.SINGLE, "q:test", "测试歌单"),
            seed = 7L
        )

        // 1. 删除非当前曲目（第1首、第5首），当前应仍是第3首（下标前移到 1）
        val r1 = tree.removeIndices(setOf(0, 4))
        assertEquals(2, r1.removedCount)
        assertFalse(r1.currentWasRemoved)
        assertEquals(3L, r1.nextCurrent?.aid)
        assertEquals(1, tree.currentIndex)
        assertEquals(listOf(2L, 3L, 4L), tree.currentLayerTracks.map { it.aid })

        // 2. 删除包含当前曲目（第3首）→ 应切到顺延的第4首
        val r2 = tree.removeIndices(setOf(1))
        assertEquals(1, r2.removedCount)
        assertTrue(r2.currentWasRemoved)
        assertEquals(4L, r2.nextCurrent?.aid)
        assertEquals(listOf(2L, 4L), tree.currentLayerTracks.map { it.aid })

        // 3. 全部删空 → nextCurrent 为 null 且列表为空
        val r3 = tree.removeIndices(setOf(0, 1))
        assertEquals(2, r3.removedCount)
        assertTrue(r3.currentWasRemoved)
        assertNull(r3.nextCurrent)
        assertTrue(tree.isEmpty())
    }

    // ==================== 跳广告插件「非音乐段（music_offtopic）」跳过 ====================

    @Test
    fun musicSkipPolicy_modeFilteringAndHitDecision() {
        // 1. 开关与 SponsorSkipPolicy 三档联动
        assertFalse(AudioMusicSkipPolicy.isEnabledFromModes(emptyMap()))
        assertFalse(
            AudioMusicSkipPolicy.isEnabledFromModes(
                mapOf(SponsorSkipPolicy.CAT_MUSIC_OFFTOPIC to SponsorSkipPolicy.MODE_OFF)
            )
        )
        assertTrue(
            AudioMusicSkipPolicy.isEnabledFromModes(
                mapOf(SponsorSkipPolicy.CAT_MUSIC_OFFTOPIC to SponsorSkipPolicy.MODE_AUTO)
            )
        )
        assertTrue(
            AudioMusicSkipPolicy.isEnabledFromModes(
                mapOf(SponsorSkipPolicy.CAT_MUSIC_OFFTOPIC to SponsorSkipPolicy.MODE_ASK)
            )
        )

        // 2. 只提取 music_offtopic + skip 且过滤 ignoredUuids 与不匹配 cid
        val raw = listOf(
            SponsorBlockApi.RawSegment(
                cid = 100L,
                category = SponsorSkipPolicy.CAT_SPONSOR,
                actionType = "skip",
                fromSec = 5.0,
                toSec = 15.0,
                videoDuration = 200.0,
                votes = 5,
                uuid = "u_sponsor"
            ),
            SponsorBlockApi.RawSegment(
                cid = 100L,
                category = SponsorSkipPolicy.CAT_MUSIC_OFFTOPIC,
                actionType = "skip",
                fromSec = 0.0,
                toSec = 25.0,
                videoDuration = 200.0,
                votes = 3,
                uuid = "u_intro_chat"
            ),
            SponsorBlockApi.RawSegment(
                cid = 100L,
                category = SponsorSkipPolicy.CAT_MUSIC_OFFTOPIC,
                actionType = "skip",
                fromSec = 80.0,
                toSec = 95.0,
                videoDuration = 200.0,
                votes = 3,
                uuid = "u_ignored"
            ),
            SponsorBlockApi.RawSegment(
                cid = 999L, // 其他分 P
                category = SponsorSkipPolicy.CAT_MUSIC_OFFTOPIC,
                actionType = "skip",
                fromSec = 40.0,
                toSec = 55.0,
                videoDuration = 200.0,
                votes = 3,
                uuid = "u_wrong_cid"
            ),
            SponsorBlockApi.RawSegment(
                cid = 100L,
                category = SponsorSkipPolicy.CAT_MUSIC_OFFTOPIC,
                actionType = "skip",
                fromSec = 185.0,
                toSec = 199.5,
                videoDuration = 200.0,
                votes = 3,
                uuid = "u_outro_chat"
            )
        )
        val segs = AudioMusicSkipPolicy.extractSegments(
            raw = raw,
            cid = 100L,
            currentDurationSec = 200.0,
            ignoredUuids = setOf("u_ignored")
        )
        assertEquals(2, segs.size)
        assertEquals(0L, segs[0].fromMs)
        assertEquals(25_000L, segs[0].toMs)
        assertEquals(185_000L, segs[1].fromMs)
        assertEquals(199_500L, segs[1].toMs)

        // 3. 命中前奏非音乐段 → 跳到 25s，不切歌；记录 key 后用户手动拖回不再反复跳过
        val hit1 = AudioMusicSkipPolicy.findHit(segs, positionMs = 3_000L, durationMs = 200_000L, skippedKeys = emptySet())
        assertNotNull(hit1)
        assertFalse(hit1!!.skipToNextTrack)
        assertEquals(25_000L, hit1.targetMs)
        assertNull(
            AudioMusicSkipPolicy.findHit(segs, positionMs = 3_000L, durationMs = 200_000L, skippedKeys = setOf(hit1.segment.key))
        )

        // 4. 命中片尾非音乐段（距曲尾 ≤ 1.5s）→ 直接切下一首避免卡尾
        val hit2 = AudioMusicSkipPolicy.findHit(segs, positionMs = 186_000L, durationMs = 200_000L, skippedKeys = emptySet())
        assertNotNull(hit2)
        assertTrue(hit2!!.skipToNextTrack)
    }
}
