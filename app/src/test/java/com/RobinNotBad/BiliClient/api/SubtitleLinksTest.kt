package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.activity.player.hasHumanSubtitle
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SubtitleLinksTest {
    @Test
    fun 缺少字幕列表时只保留关闭项() {
        for (data in listOf("{}", """{"subtitle":{"subtitles":null}}""")) {
            assertEquals(-1L, PlayerApi.parseSubtitleLinks(JSONObject(data)).single().id)
        }
    }

    @Test
    fun 缺编号的多条AI字幕可以播放且不算人工字幕() {
        val data = JSONObject("""{"subtitle":{"subtitles":[
            {"lan_doc":"中文","type":1,"subtitle_url":"//example.com/a"},
            {"lan":"en","type":1,"subtitle_url":"http://example.com/b"},
            {"lan_doc":"异常","subtitle_url":"file:///bad"},
            {"lan_doc":"空","subtitle_url":null}
        ]}}""")
        val links = PlayerApi.parseSubtitleLinks(data)
        assertEquals(3, links.size)
        assertEquals("https://example.com/a", links[0].url)
        assertEquals("https://example.com/b", links[1].url)
        assertEquals(1, links.count { it.id == -1L })
        assertFalse(links.hasHumanSubtitle())
        links[1].isAI = false
        assertTrue(links.hasHumanSubtitle())
    }
}
