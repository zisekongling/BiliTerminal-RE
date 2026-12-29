package com.RobinNotBad.BiliClient.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** [PrivateMsgSession.previewText] 纯函数单测，覆盖推送消息与缺失字段兜底。 */
class PrivateMsgSessionPreviewTest {

    @Test
    fun nullContentReturnsEmpty() {
        assertEquals("", PrivateMsgSession.previewText(PrivateMessage.TYPE_TEXT, null))
        assertEquals("", PrivateMsgSession.previewText(PrivateMessage.TYPE_VIDEO_PUSH, null))
    }

    @Test
    fun videoAndArticlePushUseBracketPrefixAndFallbackWithoutTitle() {
        assertEquals(
            "[视频] 测试视频",
            PrivateMsgSession.previewText(
                PrivateMessage.TYPE_VIDEO_PUSH,
                JSONObject("""{"title":"测试视频","bvid":"BV1xx"}""")
            )
        )
        assertEquals(
            "[视频]",
            PrivateMsgSession.previewText(
                PrivateMessage.TYPE_VIDEO_PUSH,
                JSONObject("""{"rid":123,"type":11,"attach_msg":null}""")
            )
        )
        assertEquals(
            "[专栏] 测试专栏",
            PrivateMsgSession.previewText(
                PrivateMessage.TYPE_ARTICLE_PUSH,
                JSONObject("""{"title":"测试专栏","rid":456}""")
            )
        )
        assertEquals(
            "[专栏]",
            PrivateMsgSession.previewText(
                PrivateMessage.TYPE_ARTICLE_PUSH,
                JSONObject("""{"rid":456,"type":12}""")
            )
        )
    }

    @Test
    fun standardMessageTypesPreservePreviewContract() {
        assertEquals(
            "你好",
            PrivateMsgSession.previewText(PrivateMessage.TYPE_TEXT, JSONObject("""{"content":"你好"}"""))
        )
        assertEquals(
            "",
            PrivateMsgSession.previewText(PrivateMessage.TYPE_TEXT, JSONObject("{}"))
        )
        assertEquals(
            "[图片消息]",
            PrivateMsgSession.previewText(PrivateMessage.TYPE_PIC, JSONObject("{}"))
        )
        assertEquals(
            "[撤回消息]",
            PrivateMsgSession.previewText(PrivateMessage.TYPE_RETRACT, JSONObject("{}"))
        )
        assertEquals(
            "卡片标题",
            PrivateMsgSession.previewText(PrivateMessage.TYPE_VIDEO, JSONObject("""{"title":"卡片标题"}"""))
        )
        assertEquals(
            "图文标题",
            PrivateMsgSession.previewText(PrivateMessage.TYPE_PIC_CARD, JSONObject("""{"title":"图文标题"}"""))
        )
        assertEquals(
            "普通卡片",
            PrivateMsgSession.previewText(PrivateMessage.TYPE_NOMAL_CARD, JSONObject("""{"title":"普通卡片"}"""))
        )
        assertEquals(
            "回复正文",
            PrivateMsgSession.previewText(
                PrivateMessage.TYPE_TEXT_WITH_VIDEO,
                JSONObject("""{"reply_content":"回复正文"}""")
            )
        )
        assertEquals("", PrivateMsgSession.previewText(999, JSONObject("""{"title":"ignored"}""")))
    }
}
