package com.RobinNotBad.BiliClient.util

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.net.SocketTimeoutException
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 用合成的反射目标覆盖公共门面，不依赖任何可选实现，也不发网络请求。 */
class OptionalFeaturesReplyTranslationTest {
    private fun method(name: String): Method = Fixture::class.java.getMethod(
        name, Integer.TYPE, java.lang.Long.TYPE, java.lang.Long.TYPE, String::class.java,
        java.lang.Boolean.TYPE
    )

    private fun invoke(method: Method?): String? =
        OptionalFeatures.invokeReplyTranslation(method, 1, 2L, 3L, "测试文本", true)

    @Test
    fun successPreservesResultAndArguments() {
        assertEquals("1/2/3/测试文本/true", invoke(method("success")))
    }

    @Test
    fun emptyStringIsNormalResult() {
        assertEquals("", invoke(method("empty")))
    }

    @Test
    fun nullResultRemainsNormalResult() {
        assertNull(invoke(method("none")))
    }

    @Test
    fun timeoutPropagatesInsteadOfLookingEmpty() {
        val failure = assertThrows(SocketTimeoutException::class.java) {
            invoke(method("timeout"))
        }
        assertSame(Fixture.timeoutFailure, failure)
    }

    @Test
    fun cancellationKindIsPreserved() {
        assertThrows(CancellationException::class.java) {
            invoke(method("cancel"))
        }
    }

    @Test
    fun targetErrorKeepsExceptionWrapperForCaller() {
        val failure = assertThrows(InvocationTargetException::class.java) {
            invoke(method("fatal"))
        }
        assertTrue(failure.targetException is LinkageError)
    }

    @Test
    fun malformedReturnTypeIsFailureNotEmpty() {
        assertThrows(ClassCastException::class.java) {
            invoke(method("malformed"))
        }
    }

    @Test
    fun absentMethodStillReturnsNull() {
        assertNull(invoke(null))
    }

    @Test
    fun publicEntryWithoutOptionalImplementationIsUnavailable() {
        // 注入了真实实现的调试构建不调用真实引擎；上面的合成目标测试仍完整执行。
        if (!OptionalFeatures.available) {
            assertFalse(OptionalFeatures.replyTranslateEnabled())
            assertNull(OptionalFeatures.translateReply(1, 2L, 3L, "测试文本", true))
        }
    }

    @Suppress("UNUSED_PARAMETER")
    class Fixture {
        companion object {
            val timeoutFailure = SocketTimeoutException("合成详情，不应进入诊断日志")

            @JvmStatic
            fun success(type: Int, oid: Long, rpid: Long, message: String, isTop: Boolean): String =
                "$type/$oid/$rpid/$message/$isTop"

            @JvmStatic
            fun empty(type: Int, oid: Long, rpid: Long, message: String, isTop: Boolean): String = ""

            @JvmStatic
            fun none(type: Int, oid: Long, rpid: Long, message: String, isTop: Boolean): String? = null

            @JvmStatic
            fun timeout(type: Int, oid: Long, rpid: Long, message: String, isTop: Boolean): String =
                throw timeoutFailure

            @JvmStatic
            fun cancel(type: Int, oid: Long, rpid: Long, message: String, isTop: Boolean): String =
                throw CancellationException("合成取消")

            @JvmStatic
            fun fatal(type: Int, oid: Long, rpid: Long, message: String, isTop: Boolean): String =
                throw LinkageError("合成链接异常")

            @JvmStatic
            fun malformed(type: Int, oid: Long, rpid: Long, message: String, isTop: Boolean): Int = 42
        }
    }
}
