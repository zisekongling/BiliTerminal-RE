package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.DashAudioStream
import com.RobinNotBad.BiliClient.model.DashData
import com.RobinNotBad.BiliClient.model.DashVideoStream
import org.junit.Assert.*
import org.junit.Test

class MuxedDashParityTest {
    private fun r(q: Int) = DashRequest(VodRequest(7, 8, 9, q), true, 80, false, explicitThreshold = false)

    @Test fun 同档完整合流无需清单也不预取() {
        for (q in listOf(16, 32, 64, 80)) {
            assertFalse(r(q).wantsDash(q, true))
            assertFalse(r(q).speculative)
            assertEquals(q, DashRoutingPolicy.muxedRequestQn(q))
        }
    }

    @Test fun 请求1080但合流降到720或残片或缺失均需查真实同档双轨() {
        assertTrue(r(80).wantsDash(64, true))
        assertTrue(r(80).wantsDash(80, false))
        assertTrue(r(80).wantsDash(0, false))
        assertTrue(r(64).wantsDash(16, true))
        assertTrue(r(16).wantsDash(0, false))
    }

    @Test fun 高帧率和超清不使用冒充同档的合流() {
        for (q in listOf(112, 116, 120, 125, 126, 127)) {
            assertTrue(r(q).wantsDash(q, true))
            assertTrue(r(q).speculative)
        }
    }

    @Test fun 显式门槛与禁用不可被自动策略覆盖() {
        assertFalse(r(64).copy(enabled = false).wantsDash(0, false))
        assertFalse(r(64).copy(explicitThreshold = true).wantsDash(0, false))
        assertTrue(r(80).copy(explicitThreshold = true).wantsDash(80, true))
        assertFalse(r(116).copy(explicitThreshold = true, threshold = 120).wantsDash(0, false))
    }

    @Test fun 只有单段MP4可以冒充整部影片的情况被挡住() {
        assertTrue(DashRoutingPolicy.completeMuxed("mp4720", 1, "https://v.example/asset?key=x"))
        assertFalse(DashRoutingPolicy.completeMuxed("mp4", 2, "https://v.example/1.mp4"))
        assertFalse(DashRoutingPolicy.completeMuxed("flv", 1, "https://v.example/1.mp4"))
        assertFalse(DashRoutingPolicy.completeMuxed("mp4", 1, ""))
        assertTrue(DashRoutingPolicy.completeMuxed("", 1, "https://v.example/1.MP4?sign"))
        assertFalse(DashRoutingPolicy.completeMuxed(null, 1, "https://v.example/1.m4s"))
    }

    @Test fun 菜单和顶层档位并不代表存在同档带音轨的数据() {
        val d = DashData().apply {
            videoStreams.add(DashVideoStream().apply { id = 32; codecid = 7; baseUrl = "https://v.example/v" })
            audioStreams.add(DashAudioStream().apply { codecs = "mp4a"; baseUrl = "https://a.example/a" })
        }
        assertNull(r(64).select(d).selected)
        assertEquals(32, r(32).select(d).selected!!.servedQn)
        d.audioStreams.clear()
        assertNull(r(32).select(d).selected)
    }

    @Test fun 双轨菜单不应隐藏仅从合流获得的档位() {
        val seen = DashRoutingPolicy.confirmedQualities(listOf(32,16), 64)
        assertEquals(listOf(64,32,16), seen)
        assertEquals(64, DashRoutingPolicy.resolveQn(64, seen))
        assertEquals(64, PlayerErrorPolicy.nextLowerQuality(seen, 80))
        assertEquals(listOf(32,16), DashRoutingPolicy.confirmedQualities(listOf(32,16), 0))
        // 尚无清单时继续使用既有接口声明，不能用已播一档覆盖整个菜单。
        assertTrue(DashRoutingPolicy.confirmedQualities(emptyList(), 64).isEmpty())
    }

    @Test fun 同档失败后才按原预算降档并保留具体网络故障() {
        fun allowed(what: Int, extra: Int, n: Int, failed: Boolean) =
            PlayerErrorPolicy.shouldAutoSwitchQuality(what, extra, true, false, false, n, failed)
        assertFalse(allowed(-10000, 0, 0, false))
        assertTrue(allowed(-10000, 0, 0, true))
        assertTrue(allowed(1, -10000, 1, true))
        assertFalse(allowed(-10000, -5, 0, true))
        assertFalse(allowed(-10000, 0, 2, true))
        assertTrue(allowed(10000, 0, 0, false))
        assertFalse(PlayerErrorPolicy.shouldAutoSwitchQuality(-10000, 0, true, true, false, 0, true))
    }

    @Test fun 拒绝后同档刷新只有一个额度且签名变化不算新地址() {
        val ledger = MuxedRecovery()
        val key = MuxedRecoveryKey(VodRequest(1, 2, 3, 64), 17)
        val original = "https://a.bilivideo.com/media/a.mp4?sign=a"
        val rotated = "http://A.BILIVIDEO.com/media/a.mp4?sign=b"
        val backup = "https://b.bilivideo.com/media/a.mp4?sign=c"
        assertFalse(ledger.beginRefresh(key)) // 健康路径无刷新
        ledger.reject(key, listOf(original))
        assertTrue(ledger.beginRefresh(key))
        assertFalse(ledger.beginRefresh(key))
        assertEquals(listOf(backup), MuxedRecovery.exactNewSources(key, 64, false,
            listOf(original, rotated, backup, backup + "&ge=2"), ledger.rejectedSnapshot(key)))
        assertTrue(ledger.beginDash(key))
        ledger.reject(key, listOf(backup))
        assertFalse(ledger.beginRefresh(key)) // 新签名和备用都不能重置预算
        assertFalse(ledger.beginDash(key))
        assertTrue(MuxedRecovery.exactNewSources(key, 64, false, listOf(rotated, backup),
            ledger.rejectedSnapshot(key)).isEmpty())
    }

    @Test fun 同档实际完整性及请求隔离决定刷新结果能否用() {
        val ledger = MuxedRecovery()
        val key = MuxedRecoveryKey(VodRequest(1, 2, 3, 80), 17)
        val src = "https://a.bilivideo.com/media/a.mp4"
        val fresh = listOf("https://b.bilivideo.com/media/a.mp4", "file:/danger.mp4",
            "https://user@b.bilivideo.com/a.mp4")
        ledger.reject(key, listOf(src))
        val blocked = ledger.rejectedSnapshot(key)
        assertTrue(ledger.beginRefresh(key))
        assertTrue(MuxedRecovery.exactNewSources(key,64,false,fresh,blocked).isEmpty())
        assertTrue(MuxedRecovery.exactNewSources(key,80,true,fresh,blocked).isEmpty())
        assertEquals(listOf(fresh.first()),MuxedRecovery.exactNewSources(key,80,false,fresh,blocked))
        val lower = key.copy(source = key.source.copy(qn = 64))
        assertFalse(MuxedRecovery.allowed(src+"?renew=abc", ledger.rejectedSnapshot(lower)))
        for (other in listOf(key.copy(accountGeneration=18), key.copy(source=key.source.copy(mid=4)),
            key.copy(source=key.source.copy(cid=7)), key.copy(source=key.source.copy(pgc=true,epid=19)))) {
            assertTrue(ledger.rejectedSnapshot(other).isEmpty())
            assertFalse(ledger.beginRefresh(other))
        }
        ledger.clear()
        assertTrue(ledger.rejectedSnapshot(key).isEmpty())
        val high = key.copy(source = key.source.copy(qn = 116))
        ledger.reject(high, listOf(src))
        assertFalse(ledger.beginRefresh(high))
    }
}
