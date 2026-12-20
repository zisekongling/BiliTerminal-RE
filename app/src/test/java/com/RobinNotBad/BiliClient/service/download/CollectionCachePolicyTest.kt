package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.service.download.CollectionCachePolicy.Outcome
import com.RobinNotBad.BiliClient.service.download.CollectionCachePolicy.Target
import org.junit.Assert.assertEquals
import org.junit.Test

class CollectionCachePolicyTest {
    @Test fun multipartUsesExactCidNotFirstPart() =
        assertEquals(1, CollectionCachePolicy.pageIndex(22, listOf(11, 22)))

    @Test fun staleCidNeverSilentlyDownloadsAnotherPart() {
        assertEquals(-1, CollectionCachePolicy.pageIndex(23, listOf(11, 22)))
        assertEquals(-1, CollectionCachePolicy.pageIndex(23, listOf(11)))
    }

    @Test fun absentCidOnlyResolvesAnUnambiguousPage() {
        assertEquals(0, CollectionCachePolicy.pageIndex(-1, listOf(22)))
        assertEquals(-1, CollectionCachePolicy.pageIndex(0, listOf(11, 22)))
        assertEquals(-1, CollectionCachePolicy.pageIndex(0, emptyList()))
        assertEquals(-1, CollectionCachePolicy.pageIndex(0, listOf(0)))
    }

    @Test fun sameAidKeepsDifferentPartsButExactDuplicateIsSkipped() {
        val calls = ArrayList<Long>()
        val result = CollectionCachePolicy.submit(listOf(Target(10, 11, ""), Target(10, 12, ""),
            Target(10, 11, "")), { calls += it.cid; Outcome.ADDED }, { _, e -> throw e })
        assertEquals(listOf(11L, 12L), calls)
        assertEquals(CollectionCachePolicy.Summary(2, 1, 0), result)
    }

    @Test fun oneBadItemDoesNotBlockTheNextOrCountAsAdded() {
        val errors = ArrayList<Long>()
        val targets = (0..4).map { Target(it.toLong(), it.toLong(), "") }
        val result = CollectionCachePolicy.submit(targets, {
            when (it.aid) {
                1L -> throw IllegalStateException()
                2L -> Outcome.FAILED
                3L -> Outcome.SKIPPED
                else -> Outcome.ADDED
            }
        }, { target, _ -> errors += target.aid })
        assertEquals(listOf(1L), errors)
        assertEquals(CollectionCachePolicy.Summary(1, 1, 3), result)
    }

    @Test fun audioFromOldButtonDoesNotMaskANewVideoRequest() {
        assertEquals(false, CollectionCachePolicy.meetsRequest("audio.m4a", false))
        assertEquals(true, CollectionCachePolicy.meetsRequest("audio.m4a", true))
        assertEquals(true, CollectionCachePolicy.meetsRequest("video.mp4", false))
        assertEquals(false, CollectionCachePolicy.meetsRequest(null, true))
    }

    @Test fun emptySelectionDoesNotTouchQueue() {
        val result = CollectionCachePolicy.submit(emptyList(), { error("不应入队") }, { _, e -> throw e })
        assertEquals(CollectionCachePolicy.Summary(0, 0, 0), result)
    }
}
