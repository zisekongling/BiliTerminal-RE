package com.RobinNotBad.BiliClient.api

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MessageSystemAckTest {
    private fun response(cursor: Long) = JSONObject(
        """{"code":0,"data":{"system_notify_list":[{"cursor":"$cursor"}]}}"""
    )

    @Test fun usesMaxCursorFromBothListsAndActualAckCode() {
        val queries = ArrayList<String>()
        val code = MessageApi.acknowledgeSystem(true, { true }, {
            queries.add(it)
            response(if (queries.size == 1) 10 else 20)
        }, {
            assertEquals(20L, it)
            JSONObject("""{"code":-111}""")
        })
        assertEquals(2, queries.size)
        assertEquals(-111, code)
    }

    @Test fun failureInEitherListDoesNotSendWriteOrReportSuccess() {
        for (failedIndex in listOf(1, 2)) {
            var called = 0
            assertEquals(-101, MessageApi.acknowledgeSystem(true, { true }, {
                if (++called == failedIndex) JSONObject("""{"code":-101}""") else response(20)
            }, { error("读列表失败，不应写游标") }))
        }
    }

    @Test fun knownUnreadWithoutCursorIsNotSuccess() {
        assertEquals(-1, MessageApi.acknowledgeSystem(true, { true }, { response(0) },
            { error("没有有效游标") }))
        // 普通页面读取空列表仍可无事可做。
        assertEquals(0, MessageApi.acknowledgeSystem(false, { true }, { response(0) },
            { error("没有有效游标") }))
    }

    @Test fun incompleteListResponseDoesNotAuthorizeWrite() {
        var queried = 0
        assertEquals(-1, MessageApi.acknowledgeSystem(true, { true }, {
            if (++queried == 1) response(20) else JSONObject("""{"code":0,"data":null}""")
        }, { error("未知列表不能确认已读") }))
    }

    @Test fun noticeCategoryNormalizationPreservesUnknown() {
        val counts = MessageApi.noticeCounts(JSONObject("""{"like":1,"reply":0,"sys_msg":null}"""))
        assertEquals(1, counts.getInt("like"))
        assertEquals(0, counts.getInt("reply"))
        assertEquals(-1, counts.getInt("at"))
        assertEquals(-1, counts.getInt("system"))
        assertEquals(1, MessageApi.sumUnread(JSONObject("""{"like":1}""")))
    }

    @Test fun knownPrivateCountRejectsIncompleteAndAcceptsZero() {
        assertEquals(0, MessageApi.requirePrivateUnread(JSONObject("""{"follow_unread":0,"unfollow_unread":0}""")))
        assertEquals(1, MessageApi.requirePrivateUnread(JSONObject("""{"follow_unread":0,"unfollow_unread":1}""")))
        try {
            MessageApi.requirePrivateUnread(JSONObject("""{"follow_unread":0}"""))
            fail("缺失的未读字段不能算成零")
        } catch (_: org.json.JSONException) { }
    }

    @Test fun accountChangedMidQueryCannotWriteCursor() {
        var current = true
        var queried = 0
        assertEquals(-1, MessageApi.acknowledgeSystem(true, { current }, {
            ++queried
            current = false
            response(20)
        }, { error("账号已切换，不应写游标") }))
        assertEquals(1, queried)
    }

    @Test fun aWriteSuccessAfterAccountChangesIsNotAccepted() {
        var current = true
        assertEquals(-1, MessageApi.acknowledgeSystem(true, { current }, { response(20) }, {
            current = false
            JSONObject("""{"code":0}""")
        }))
    }
}
