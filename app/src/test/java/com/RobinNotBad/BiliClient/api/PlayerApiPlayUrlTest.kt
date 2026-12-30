package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.PlayerData
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * playurl 失败响应的文案（反馈 #80）。
 *
 * 用户看到的是「进去视频详情页时提示 no valve for durl」——原文是 org.json 的
 * `JSONException: No value for durl`，因为 `getVideo` 直接 `data.getJSONArray("durl")`。
 * 现在统一经 [PlayerApi.describePlayUrlFailure] 翻成一句人话；这个测试钉住三种形态：
 * 服务端给了 message、只给了错误码、以及 code=0 但就是没有 durl。
 */
class PlayerApiPlayUrlTest {

    @Test
    fun 在线清单缺少画质标签或混入空条目时仍有可用音视频轨() {
        val payload = JSONObject("""{"dash":{"duration":22,
            "video":[null,{"id":116,"codecid":7,"base_url":"https://video.test/main"}],
            "audio":[false,{"id":30280,"codecs":"mp4a","baseUrl":"https://audio.test/main"}],
            "dolby":{"type":1,"audio":false}}}""")
        val dash = PlayerApi.parseNativeVodDash(payload, false)
        assertEquals(22, dash.duration)
        assertEquals(116, dash.videoStreams.single().id)
        assertEquals("https://audio.test/main", dash.audioStreams.single().baseUrl)
    }

    @Test
    fun 番剧两种响应层级共用点播清单解析() {
        val v1 = JSONObject("""{"result":{"dash":{"duration":11}}}""")
        val v2 = JSONObject("""{"result":{"video_info":{"dash":{"duration":22}}}}""")
        assertEquals(11, PlayerApi.parseNativeVodDash(v1, true).duration)
        assertEquals(22, PlayerApi.parseNativeVodDash(v2, true).duration)
    }

    @Test
    fun 只有合流时清单返回空由现有线路接手() {
        val muxed = JSONObject("""{"durl":[{"url":"https://media.test/1.mp4"}]}""")
        assertNull(PlayerApi.parseNativeVodDash(muxed, false))
        assertNull(PlayerApi.parseNativeVodDash(JSONObject().put("result", muxed), true))
        assertNull(PlayerApi.parseNativeVodDash(null, false))
    }

    @Test
    fun 清晰度名称缺失或长度不一时档位名称仍配对() {
        val player = PlayerData()
        val response = JSONObject("""{"accept_quality":[116,null,64,32],"accept_description":["高清",null,"标清"]}""")
        PlayerApi.readQualities(player, response, null)
        assertEquals(listOf(116, 64, 32), player.qnValueList.toList())
        assertEquals(listOf("高清", "标清", "480P"), player.qnStrList.toList())
        PlayerApi.readQualities(player, JSONObject(), JSONObject("""{"accept_quality":[116]}"""))
        assertEquals(listOf("1080P60"), player.qnStrList.toList())
        PlayerApi.readQualities(player, JSONObject(), null)
        assertNull(player.qnStrList)
        assertNull(player.qnValueList)
    }

    @Test
    fun serverMessage_isPreferred() {
        val body = JSONObject("""{"code":-404,"message":"啥都木有","ttl":1}""")

        assertEquals(
            "无法获取播放地址（啥都木有）",
            PlayerApi.describePlayUrlFailure(body)
        )
    }

    @Test
    fun codeOnlyWithoutMessage_reportsCode() {
        val body = JSONObject("""{"code":87007,"message":"","ttl":1}""")

        assertEquals(
            "无法获取播放地址（接口返回 87007）",
            PlayerApi.describePlayUrlFailure(body)
        )
    }

    @Test
    fun code87008_meansNotChargedForExclusiveVideo() {
        // 87008 是充电专属视频未充电的取流码，不要露出裸码或含糊的「充电专属/付费」猜测
        assertEquals(
            "该视频为充电专属，未充电无法播放",
            PlayerApi.describePlayUrlFailure(JSONObject("""{"code":87008,"message":"","ttl":1}"""))
        )
        assertEquals(
            "该视频为充电专属，未充电无法播放",
            PlayerApi.describePlayUrlFailure(JSONObject("""{"code":87008,"message":"充电专属","ttl":1}"""))
        )
    }

    @Test
    fun successButNoDurl_isGenericReason() {
        // 典型形态：code=0，data 里没有 durl（付费/充电专属、地区限制、需登录……）
        val body = JSONObject("""{"code":0,"message":"0","data":{}}""")

        val text = PlayerApi.describePlayUrlFailure(body)
        assertTrue("必须提到可能的原因，不能只说失败", text.contains("付费"))
        assertTrue("不能被当成接口错误", !text.contains("接口返回"))
    }

    @Test
    fun nullBody_fallsBackToEmptyResponse() {
        assertEquals(
            "无法获取播放地址（响应为空，请稍后重试）",
            PlayerApi.describePlayUrlFailure(null)
        )
    }

    @Test
    fun noPlayUrlException_isAJsonException() {
        val e = PlayerApi.NoPlayUrlException("无法获取播放地址（大会员专享）")

        // 调用点原有 catch (JSONException) 分支必须继续生效，否则异常会漏到 MsgUtil.err 的
        // 「未知错误」分支
        assertTrue(e is JSONException)
        assertEquals("无法获取播放地址（大会员专享）", e.message)
    }

    @Test
    fun rawOrgJsonTextNeverLeaks() {
        val e = PlayerApi.NoPlayUrlException(PlayerApi.describePlayUrlFailure(JSONObject("""{"code":0}""")))

        assertTrue(
            "不能把 org.json 的 No value for durl 弹给用户",
            e.message?.contains("No value for", ignoreCase = true) != true
        )
    }

    @Test
    fun noPlayUrlException_keepsApiErrorCode() {
        // 下载/批量缓存靠异常里的原始错误码识别 87008 并跳过，不能只留文案
        val exclusive = PlayerApi.playUrlException(JSONObject("""{"code":87008,"message":"充电专属"}"""))
        assertEquals(PlayerApi.CODE_UPOWER_EXCLUSIVE, exclusive.code)
        assertEquals(87008, exclusive.code)
        assertEquals("该视频为充电专属，未充电无法播放", exclusive.message)

        val other = PlayerApi.playUrlException(JSONObject("""{"code":-404,"message":"啥都木有"}"""))
        assertEquals(-404, other.code)
        assertEquals(0, PlayerApi.playUrlException(null).code)
        assertEquals(0, PlayerApi.NoPlayUrlException("通用失败").code)
        assertEquals(87008, PlayerApi.NoPlayUrlException("该视频为充电专属，未充电无法播放", 87008).code)
    }

    @Test
    fun malformedBodyDoesNotThrow() {
        // 响应体不是对象（风控返回 HTML 被解析成别的形状）时，文案函数也不能再抛
        val body = JSONObject("""{"code":"-412"}""")
        assertTrue(PlayerApi.describePlayUrlFailure(body).startsWith("无法获取播放地址"))
        assertThrows(JSONException::class.java) {
            // 提示文案本身不吞异常，但也不接受 null message
            throw PlayerApi.NoPlayUrlException(
                PlayerApi.describePlayUrlFailure(JSONObject("""{"code":-101}"""))
            )
        }
    }
}
