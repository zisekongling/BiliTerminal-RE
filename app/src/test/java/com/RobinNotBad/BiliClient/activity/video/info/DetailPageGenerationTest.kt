package com.RobinNotBad.BiliClient.activity.video.info

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailPageGenerationTest {
    @Test fun 前台首次加载续期_详情与子页晚到只重建一次() {
        val page = DetailPageGeneration(10L)
        var reloads = 0
        assertFalse(page.rejectStale(10L, true) { reloads++ })
        assertEquals(0, reloads)
        assertTrue(page.rejectStale(11L, true) { reloads++ })
        assertTrue(page.rejectStale(11L, true) { reloads++ })
        assertEquals(1, reloads)
    }

    @Test fun 后台拦住过期结果_恢复前台时再重建() {
        val page = DetailPageGeneration(1L)
        assertTrue(page.rejectStale(2L, false) { error("后台不应重建") })
        var reloads = 0
        assertTrue(page.rejectStale(3L, true) { reloads++ })
        assertEquals(1, reloads)
    }

    @Test fun 只恢复同代页面_切回原账号也不复用旧页签() {
        val page = DetailPageGeneration(3L)
        assertTrue(page.canRestore(null))
        assertTrue(page.canRestore(3L))
        assertFalse(page.canRestore(1L))
    }
}
