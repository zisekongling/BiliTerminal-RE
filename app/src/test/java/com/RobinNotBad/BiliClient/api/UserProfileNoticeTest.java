package com.RobinNotBad.BiliClient.api;

import com.RobinNotBad.BiliClient.model.UserInfo;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;

import static org.junit.Assert.*;

/** 主资料卡有效时不应被非必需的空间公告拖垮；主接口失败和请求取消仍需上报。 */
public class UserProfileNoticeTest {
    private static JSONObject card(long ignored) throws JSONException {
        return new JSONObject("{\"code\":0,\"data\":{\"following\":false,\"follower\":8,\"card\":{" +
                "\"name\":\"测试用户\",\"face\":\"\",\"sign\":\"签名\",\"level_info\":{\"current_level\":3}," +
                "\"attention\":1,\"Official\":{\"role\":0,\"title\":\"\"},\"vip\":{\"status\":0},\"is_senior_member\":0}}}");
    }

    private UserInfo read(UserInfoApi.ProfileRequest notice) throws Exception {
        return UserInfoApi.getUserInfo(7L, UserProfileNoticeTest::card, notice, mid -> null);
    }

    @Test public void noticeTimeoutKeepsExistingCardAndDoesNotRetry() throws Exception {
        int[] expectedCalls = {0};
        UserInfo info = read(mid -> {
            assertEquals(7L, mid);
            expectedCalls[0]++;
            throw new SocketTimeoutException();
        });
        assertEquals("测试用户", info.name);
        assertEquals("签名", info.sign);
        assertEquals("", info.notice);
        assertEquals(1, expectedCalls[0]);
    }

    @Test public void noticeIoAndMalformedBodyKeepCard() throws Exception {
        assertEquals("", read(mid -> { throw new IOException(); }).notice);
        assertEquals("", read(mid -> { throw new JSONException("无效响应"); }).notice);
    }

    @Test public void invalidOrDeniedNoticeDoesNotLeakErrorData() throws Exception {
        for (String response : new String[]{"{\"code\":-403,\"data\":\"拒绝\"}", "{\"code\":0,\"data\":null}",
                "{\"code\":0,\"data\":{}}", "{\"code\":0}"}) {
            assertEquals("", read(mid -> new JSONObject(response)).notice);
        }
    }

    @Test public void validNoticeRemainsUnchanged() throws Exception {
        assertEquals("第一行\n第二行", read(mid -> new JSONObject().put("code", 0).put("data", "第一行\n第二行")).notice);
    }

    @Test public void missingOrFailedCardDoesNotLoadNotice() throws Exception {
        UserInfoApi.ProfileRequest unexpected = mid -> { throw new AssertionError("主资料未取得时不应发附加请求"); };
        assertNull(UserInfoApi.getUserInfo(7L, mid -> new JSONObject().put("code", -404), unexpected, unexpected));
        IOException denied = new IOException("主资料不可用");
        try {
            UserInfoApi.getUserInfo(7L, mid -> { throw denied; }, unexpected, unexpected);
            fail("不能把主接口失败降级为成功");
        } catch (IOException e) {
            assertSame(denied, e);
        }
    }

    @Test public void cancellingNoticeDoesNotReturnStaleSuccess() throws Exception {
        InterruptedIOException cancelled = new InterruptedIOException();
        try {
            read(mid -> { throw cancelled; });
            fail("中断必须上抛");
        } catch (IOException e) {
            assertSame(cancelled, e);
        }
    }
}
