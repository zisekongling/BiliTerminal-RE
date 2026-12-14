package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.BiliApiException
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException

/**
 * 「我的」页加载失败归类与文案的纯函数单测（口径见 `util/MySpaceLoadErrorText.kt`）。
 *
 * 这里守的是反馈 #163 里最容易静默出错的几条：
 * 接口「没给数据」是**不抛异常**的（`UserInfoApi` 返回 mid=0 的占位对象），必须和网络异常分开，
 * 否则掉登录的人看到的还是「网络异常」这种没用的提示；反过来，超时/连接失败都算网络问题，
 * 别被归成「未知错误」。
 *
 * 反馈 #328 之后多守一条：接口回 code≠0 时抛 `BiliApiException`，**只有 -101 算掉登录**，
 * -352/-412 之类的风控/拒绝必须走「请求被拒绝」给重试，不能再告诉用户「登录可能已失效」。
 * 文案侧只断言「每类各有各的说法」，具体措辞改 strings.xml 不影响这里。
 */
class MySpaceLoadErrorTextTest {

    @Test
    fun reasonOf_withoutException_isRejected() {
        // 反馈 #328：接口通了（code==0）却没给 data，只能算「这一次没拿到」。
        // 以前这里归 NO_DATA → 卡片写「登录可能已失效」且点一下跳登录页，而用户其实还登录着。
        assertEquals(
            "code==0 + 空 data 不等于凭证失效，该给重试而不是重新登录",
            MySpaceLoadErrorText.Reason.REJECTED,
            MySpaceLoadErrorText.reasonOf(null)
        )
    }

    @Test
    fun reasonOf_networkFailures() {
        assertEquals(MySpaceLoadErrorText.Reason.NETWORK, MySpaceLoadErrorText.reasonOf(IOException("io")))
        assertEquals(
            MySpaceLoadErrorText.Reason.NETWORK,
            MySpaceLoadErrorText.reasonOf(SocketTimeoutException("timeout"))
        )
        assertEquals(MySpaceLoadErrorText.Reason.NETWORK, MySpaceLoadErrorText.reasonOf(ConnectException("refused")))
        assertEquals(
            MySpaceLoadErrorText.Reason.NETWORK,
            MySpaceLoadErrorText.reasonOf(InterruptedIOException("interrupted"))
        )
    }

    @Test
    fun reasonOf_parseFailure() {
        assertEquals(
            MySpaceLoadErrorText.Reason.PARSE,
            MySpaceLoadErrorText.reasonOf(JSONException("unexpected token"))
        )
    }

    @Test
    fun reasonOf_otherExceptions_areUnknown() {
        assertEquals(
            MySpaceLoadErrorText.Reason.UNKNOWN,
            MySpaceLoadErrorText.reasonOf(IllegalStateException("boom"))
        )
        assertEquals(
            "RuntimeException 不是 IO 也不是 JSON，别硬塞进网络类",
            MySpaceLoadErrorText.Reason.UNKNOWN,
            MySpaceLoadErrorText.reasonOf(NullPointerException())
        )
    }

    @Test
    fun reasonOf_wrappedException_followsTheOuterOne() {
        // 外层是 IO 就是网络问题：包装进去的 JSONException 不该把「连不上」说成「解析失败」
        assertEquals(
            MySpaceLoadErrorText.Reason.NETWORK,
            MySpaceLoadErrorText.reasonOf(IOException("io", JSONException("inner")))
        )
    }

    @Test
    fun reasonOf_apiErrorCode_separatesNeedLoginFromRejected() {
        // 反馈 #328：用户没退出登录却被告知「登录可能已失效」——风控响应被当成了掉登录。
        assertEquals(
            "只有 -101 是真掉登录",
            MySpaceLoadErrorText.Reason.NO_DATA,
            MySpaceLoadErrorText.reasonOf(BiliApiException(MySpaceLoadErrorText.CODE_NEED_LOGIN, "账号未登录"))
        )
        listOf(-352, -412, 22015, -400).forEach { code ->
            assertEquals(
                "code=$code 只是这一次被拒了，登录态还在，不能说成掉登录",
                MySpaceLoadErrorText.Reason.REJECTED,
                MySpaceLoadErrorText.reasonOf(BiliApiException(code, "风控校验失败"))
            )
        }
    }

    @Test
    fun reasonOf_apiErrorCode_winsOverGenericRuntimeException() {
        // BiliApiException 是 RuntimeException，别被后面的 else 分支吞成「未知错误」
        assertNotEquals(
            MySpaceLoadErrorText.Reason.UNKNOWN,
            MySpaceLoadErrorText.reasonOf(BiliApiException(-352, "风控校验失败"))
        )
    }

    @Test
    fun tapActionOf_rejected_retriesInsteadOfLogin() {
        val reason = MySpaceLoadErrorText.reasonOf(BiliApiException(-412, "请求被拦截"))
        assertEquals(
            "登录态还在，重试才有意义；跳登录页会把用户真的赶去重新登录",
            MySpaceLoadErrorText.TapAction.RETRY,
            MySpaceLoadErrorText.tapActionOf(reason)
        )
    }

    @Test
    fun textOf_rejected_doesNotClaimSessionExpired() {
        val text = MySpaceLoadErrorText.textOf(MySpaceLoadErrorText.Reason.REJECTED)
        assertTrue("被拒绝的文案不能提「登录」，否则又变成 #328 那类误报：$text", !text.contains("登录"))
        assertNotEquals(
            "别和真掉登录说成同一句",
            MySpaceLoadErrorText.textOf(MySpaceLoadErrorText.Reason.NO_DATA),
            text
        )
    }

    @Test
    fun textOf_eachReasonHasItsOwnText() {
        val texts = MySpaceLoadErrorText.Reason.entries.map { MySpaceLoadErrorText.textOf(it) }
        assertEquals(
            "每类原因要各有一句，不能有空的",
            MySpaceLoadErrorText.Reason.entries.size,
            texts.size
        )
        texts.forEach { assertTrue("原因文案不能为空", it.isNotBlank()) }
        assertEquals(
            "每类原因的文案必须互不相同",
            MySpaceLoadErrorText.Reason.entries.size,
            texts.toSet().size
        )
    }

    @Test
    fun textOf_noData_tellsUserToLogInAgain() {
        // 反馈 #163 的场景：登录一段时间后自动掉登录，这时提示里必须出现「登录」，
        // 不能只是「网络异常」——用户会一直去开关 Wi-Fi。
        val text = MySpaceLoadErrorText.textOf(MySpaceLoadErrorText.Reason.NO_DATA)
        assertTrue("没拿到账号数据时要提示登录相关，实际是：$text", text.contains("登录"))
        assertNotEquals(
            "别和网络异常说成同一句",
            MySpaceLoadErrorText.textOf(MySpaceLoadErrorText.Reason.NETWORK),
            text
        )
    }

    @Test
    fun tapActionOf_noData_goesToLogin() {
        // 反馈 #163 的场景：真掉登录时重试永远不会成功，点卡片必须直接给登录页
        assertEquals(
            MySpaceLoadErrorText.TapAction.LOGIN,
            MySpaceLoadErrorText.tapActionOf(MySpaceLoadErrorText.Reason.NO_DATA)
        )
    }

    @Test
    fun tapActionOf_whenRequestDidNotThrow_retries() {
        // 实际调用方就是这么串起来的：e == null → REJECTED → 重试（反馈 #328）
        assertEquals(
            MySpaceLoadErrorText.TapAction.RETRY,
            MySpaceLoadErrorText.tapActionOf(MySpaceLoadErrorText.reasonOf(null))
        )
    }

    @Test
    fun tapActionOf_exceptions_retry() {
        val exceptions = listOf(
            IOException("io"),
            SocketTimeoutException("timeout"),
            JSONException("unexpected token"),
            IllegalStateException("boom")
        )
        exceptions.forEach { e ->
            assertEquals(
                "「${e::class.java.simpleName}」只是这一次没成，应该给重试",
                MySpaceLoadErrorText.TapAction.RETRY,
                MySpaceLoadErrorText.tapActionOf(MySpaceLoadErrorText.reasonOf(e))
            )
        }
    }

    @Test
    fun tapActionOf_coversEveryReason() {
        val actions = MySpaceLoadErrorText.Reason.entries.map { MySpaceLoadErrorText.tapActionOf(it) }
        assertEquals("每个原因都要有动作，不能漏", MySpaceLoadErrorText.Reason.entries.size, actions.size)
        assertEquals(
            "只有「没拿到账号数据」该跳登录，其余的都该重试",
            1,
            actions.count { it == MySpaceLoadErrorText.TapAction.LOGIN }
        )
    }

    @Test
    fun titleOf_matchesTapAction() {
        // 文案和点击行为必须成对：写着「重试」却跳登录页，用户会以为重试没用
        val loginTitle = MySpaceLoadErrorText.titleOf(MySpaceLoadErrorText.TapAction.LOGIN)
        val retryTitle = MySpaceLoadErrorText.titleOf(MySpaceLoadErrorText.TapAction.RETRY)
        assertTrue("跳登录那档必须说「登录」，实际是：$loginTitle", loginTitle.contains("登录"))
        assertTrue("重试那档必须说「重试」，实际是：$retryTitle", retryTitle.contains("重试"))
        assertNotEquals("两档说法不能一样", loginTitle, retryTitle)
    }
}
