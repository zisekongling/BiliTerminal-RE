package com.RobinNotBad.BiliClient.player

import okhttp3.HttpUrl
import org.junit.Assert.*
import org.junit.Test

class CdnHistoryTest {
    private fun url(host: String, query: String = "a", port: Int = 443): HttpUrl =
        HttpUrl.parse("https://$host:$port/opaque.m4s?sign=$query")!!
    private val a = url("a.example")
    private val b = url("b.example")
    private val c = url("c.example")
    private val sources = listOf(a,b,c)
    private val wifi = "wifi:1"

    @Test fun 冷序保持包括签名且不会修改输入() {
        val h = CdnHistory { 0L }
        assertEquals(sources, h.order(sources, wifi))
        assertEquals(listOf(c,b,a), h.order(listOf(c,b,a), wifi))
        h.begin(wifi, b).accepted(256 * 1024L, 250, 30)
        val revised = url("b.example", "replacement")
        assertEquals(listOf(revised,a,c), h.order(listOf(a,revised,c), wifi))
        assertEquals(sources, listOf(a,b,c))
        val differentPort = url("b.example", "replacement", 8443)
        assertEquals(listOf(a,differentPort,c), h.order(listOf(a,differentPort,c), wifi))
    }

    @Test fun 无权限确认网络时不建立共享记录() {
        val h = CdnHistory { 0L }
        h.order(sources, null)
        repeat(5) { h.begin(null,b).accepted(1024 * 1024L, 100, 10) }
        assertEquals(sources, h.order(sources, null))
        assertEquals(sources, h.order(sources, wifi))
    }

    @Test fun 明确运输失败后串行试下一条而非触发竞速() {
        val h = CdnHistory { 0L }
        h.order(sources, wifi)
        repeat(2) { h.begin(wifi,b).accepted(512 * 1024L,500,100) }
        val calls = mutableListOf<HttpUrl>()
        val ranked = h.order(sources,wifi)
        val selected = ranked.firstOrNull { u ->
            calls.add(u)
            val attempt = h.begin(wifi,u)
            if (u == b) { attempt.failed(); false } else {
                attempt.accepted(512 * 1024L,500,100); true
            }
        }
        assertEquals(a, selected)
        assertEquals(listOf(b,a), calls)
        assertEquals(listOf(a,c,b), h.order(sources,wifi))
        calls.clear()
        h.order(sources, wifi).firstOrNull {
            calls.add(it)
            h.begin(wifi,it).accepted(512 * 1024L,500,100)
            true
        }
        assertEquals(listOf(a), calls)
    }

    @Test fun 探针取消与同一票据重复关闭不计分() {
        val h = CdnHistory { 0L }
        h.order(sources,wifi)
        repeat(8) {
            h.begin(wifi,b).accepted(1L,100,0)
            h.begin(wifi,c).also { a -> a.cancelled(); a.failed(); a.accepted(100000L,50) }
        }
        assertEquals(sources, h.order(sources,wifi))
        val one = h.begin(wifi,b)
        one.accepted(1024 * 1024L,100)
        repeat(8) { one.failed(); one.accepted(300000,50) }
        assertEquals(listOf(b,a,c), h.order(sources,wifi))
    }

    @Test fun 网络切换后丢弃旧记录和旧在途且旧连接不能切回profile() {
        val h = CdnHistory { 0L }
        h.order(sources,wifi)
        h.begin(wifi,b).accepted(128 * 1024,200)
        val old = h.begin(wifi,c)
        h.activate("mobile:2")
        old.accepted(1024 * 1024,100,10)
        h.begin(wifi,b).also { it.failed() }
        assertEquals(sources, h.order(sources,"mobile:2"))
        val after = h.begin("mobile:2",c)
        after.accepted(128 * 1024,200)
        assertEquals(listOf(c,a,b), h.order(sources,"mobile:2"))
        assertEquals(sources, h.order(sources,"wifi:3"))
    }

    @Test fun 传输吞吐有足够样本才影响已成功节点排名() {
        val h = CdnHistory { 0L }
        h.order(sources,wifi)
        h.begin(wifi,a).accepted(1024 * 1024,3000,500)
        h.begin(wifi,b).accepted(1024 * 1024,300,500)
        assertEquals(listOf(a,b,c), h.order(sources,wifi))
        h.begin(wifi,a).accepted(1024 * 1024,3000,500)
        h.begin(wifi,b).accepted(1024 * 1024,300,500)
        assertEquals(listOf(b,a,c), h.order(sources,wifi))
    }

    @Test fun 首包只在真实交付且不是单个样本时参与评分() {
        val h = CdnHistory { 0L }
        h.order(sources,wifi)
        repeat(2) {
            h.begin(wifi,a).accepted(64 * 1024L,200,2000)
            h.begin(wifi,b).accepted(64 * 1024L,200,100)
        }
        assertEquals(listOf(b,a,c), h.order(sources,wifi))
    }

    @Test fun 一次近期失败能拉低长期赢家但健康实测可重新加分() {
        var now = 0L
        val h = CdnHistory { now }
        h.order(sources,wifi)
        repeat(30) { h.begin(wifi,b).accepted(512 * 1024,500,200) }
        assertEquals(b,h.order(sources,wifi).first())
        h.begin(wifi,b).failed()
        assertEquals(a,h.order(sources,wifi).first())
        now += 60_000
        h.begin(wifi,b).accepted(512 * 1024,500,100)
        assertEquals(b,h.order(sources,wifi).first())
    }

    @Test fun 陈旧历史衰减并过期且排名不会延长保留期() {
        var now = 0L
        val h = CdnHistory { now }
        h.order(sources,wifi)
        repeat(2) { h.begin(wifi,b).accepted(512 * 1024,500,200) }
        now += 60 * 60 * 1000
        h.order(sources,wifi) // 不刷新时间
        now += 60 * 60 * 1000
        assertEquals(sources,h.order(sources,wifi))
    }

    @Test fun 历史容量有界且当前排名快照不会随后台结果变动() {
        val h = CdnHistory { 0L }
        h.order(sources,wifi)
        h.begin(wifi,c).accepted(128 * 1024,250)
        val ranked = h.order(sources,wifi)
        assertEquals(listOf(c,a,b),ranked)
        for (i in 1..65) {
            h.begin(wifi,url("node$i.example")).accepted(128 * 1024,250)
        }
        assertEquals(sources,h.order(sources,wifi))
        assertEquals(listOf(c,a,b),ranked)
    }
}
