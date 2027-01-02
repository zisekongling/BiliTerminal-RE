package com.RobinNotBad.BiliClient.api

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * tv playurl（投屏取流）响应解析测试。
 *
 * 参考 PiliPlus：投屏只取 `data.durl` 第一段的完整流地址；主地址为空时退回 backup_url。
 * 业务码非 0 要抛出带服务端 message 的异常，供页面直接展示原因。
 */
class CastApiTest {

    @Test
    fun parseCastUrl_returnsFirstDurlUrl() {
        val json = JSONObject(
            """{"code":0,"message":"0","data":{"quality":80,"durl":[
                {"order":1,"length":1000,"size":123,"url":"https://example.bilivideo.com/a.mp4?x=1\u0026y=2",
                 "backup_url":["https://backup.bilivideo.com/a.mp4"]}
            ]}}"""
        )
        assertEquals("https://example.bilivideo.com/a.mp4?x=1&y=2", CastApi.parseCastUrl(json))
    }

    @Test
    fun parseCastUrl_fallsBackToFirstBackupWhenPrimaryEmpty() {
        val json = JSONObject(
            """{"code":0,"data":{"durl":[
                {"url":"","backup_url":["","https://backup1.bilivideo.com/b.mp4","https://backup2.bilivideo.com/b.mp4"]}
            ]}}"""
        )
        assertEquals("https://backup1.bilivideo.com/b.mp4", CastApi.parseCastUrl(json))
    }

    @Test
    fun parseCastUrl_noDurl_returnsNull() {
        val json = JSONObject("""{"code":0,"data":{"dash":{"video":[]}}}""")
        assertNull(CastApi.parseCastUrl(json))
    }

    @Test
    fun parseCastUrl_emptyDurl_returnsNull() {
        assertNull(CastApi.parseCastUrl(JSONObject("""{"code":0,"data":{"durl":[]}}""")))
        assertNull(CastApi.parseCastUrl(JSONObject("""{"code":0,"data":{}}""")))
    }

    @Test
    fun parseCastUrl_businessError_throwsWithServerMessage() {
        val json = JSONObject("""{"code":-404,"message":"啥都木有"}""")
        try {
            CastApi.parseCastUrl(json)
            throw AssertionError("应当抛 JSONException")
        } catch (e: JSONException) {
            assertEquals("啥都木有", e.message)
        }
    }

    @Test
    fun parseCastUrl_businessErrorWithoutMessage_includesCode() {
        val json = JSONObject("""{"code":-101}""")
        try {
            CastApi.parseCastUrl(json)
            throw AssertionError("应当抛 JSONException")
        } catch (e: JSONException) {
            assertEquals("接口返回 -101", e.message)
        }
    }

    @Test
    fun parseCastUrl_nullResponse_throws() {
        try {
            CastApi.parseCastUrl(null)
            throw AssertionError("应当抛 JSONException")
        } catch (e: JSONException) {
            assertEquals("响应为空", e.message)
        }
    }
}
