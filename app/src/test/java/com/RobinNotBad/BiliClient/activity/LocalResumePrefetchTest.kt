package com.RobinNotBad.BiliClient.activity

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalResumePrefetchTest {
    private data class Session(val path: String, val revision: Long)

    @Test
    fun rebuiltMenuReceivesInFlightResultWithoutStartingAnotherScan() {
        val scans = LocalResumePrefetch<Session>()
        val session = Session("/local/video", 1)
        assertTrue(scans.begin(session))
        // 菜单 onResume 从存档解码的是另一个等值对象。
        assertFalse(scans.begin(session.copy()))
        assertTrue(scans.complete(session, session.copy()))
        assertFalse(scans.complete(session, session.copy()))
    }

    @Test
    fun rejectsAnOldSessionWithoutCancelingTheNewSession() {
        val scans = LocalResumePrefetch<Session>()
        val old = Session("/local/video", 1)
        val current = old.copy(revision = 2)
        assertTrue(scans.begin(old))
        assertTrue(scans.begin(current))
        assertFalse(scans.complete(old, current))
        assertFalse(scans.begin(current.copy()))
        assertTrue(scans.complete(current, current))
    }

    @Test
    fun disablingResumeOrDestroyingMenuDiscardsResultButReleasesTheScan() {
        val scans = LocalResumePrefetch<Session>()
        val session = Session("/local/video", 1)
        assertTrue(scans.begin(session))
        assertFalse(scans.complete(session, null))
        assertTrue(scans.begin(session))
        assertTrue(scans.complete(session, session))
    }
}
