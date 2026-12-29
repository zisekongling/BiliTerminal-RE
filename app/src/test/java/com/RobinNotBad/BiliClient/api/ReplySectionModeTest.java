package com.RobinNotBad.BiliClient.api;

import org.json.JSONObject;
import org.junit.Test;
import static com.RobinNotBad.BiliClient.api.ReplySectionMode.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 主楼响应的最小夹具；数量、只读、过滤和登录/风控错误都不是精选证据。 */
public class ReplySectionModeTest {
    private static ReplySectionMode parse(String json) throws Exception {
        return ReplySectionMode.fromListResponse(new JSONObject(json));
    }

    private static String hint(String json) throws Exception {
        return ReplySectionMode.inputHintFromListResponse(new JSONObject(json));
    }

    @Test public void literalTrueMeansCuratedEvenWithNoReplies() throws Exception {
        assertEquals(CURATED, parse("{code:0,data:{control:{web_selection:true},replies:[]}}"));
    }
    @Test public void literalFalseMeansNormal() throws Exception {
        assertEquals(NORMAL, parse("{code:0,data:{control:{web_selection:false}}}"));
    }
    @Test public void closeHasItsOwnErrorCodeEvenWithoutData() throws Exception {
        assertEquals(CLOSED, parse("{code:12002,data:null}"));
        assertTrue(CLOSED.isClosed());
    }
    @Test public void upClosingHasItsOwnModeAndMessage() throws Exception {
        assertEquals(CLOSED_BY_UP, parse("{code:12061,data:null}"));
        assertTrue(CLOSED_BY_UP.isClosed());
        assertFalse(NORMAL.isClosed());
        assertFalse(CURATED.isClosed());
        assertFalse(UNKNOWN.isClosed());
    }
    @Test public void curatedInputHintComesFromServerRootText() throws Exception {
        String json = "{code:0,data:{control:{web_selection:true,root_input_text:\"评论被up主精选后，对所有人可见\"}}}";
        assertEquals(CURATED, parse(json));
        assertEquals("评论被up主精选后，对所有人可见", hint(json));
        // 筛选评论走同一字段，不同视频文案可能不同，原样透传
        String filtered = "{code:0,data:{control:{web_selection:true,root_input_text:\"评论将在筛选后显示，对所有人可见\"}}}";
        assertEquals(CURATED, parse(filtered));
        assertEquals("评论将在筛选后显示，对所有人可见", hint(filtered));
    }
    @Test public void inputHintIsOnlyReadForCuratedOrFiltered() throws Exception {
        // 普通视频的 root_input_text 是随机引导语，绝不能拿来当状态或输入提示
        assertNull(hint("{code:0,data:{control:{web_selection:false,root_input_text:\"发一条友善的评论\"}}}"));
        assertNull(hint("{code:0,data:{control:{root_input_text:\"评论被up主精选后，对所有人可见\"}}}"));
        assertNull(hint("{code:12002,data:{control:{web_selection:true,root_input_text:\"x\"}}}"));
        assertNull(hint("{code:0,data:{control:{web_selection:true}}}"));
        assertNull(hint("{code:0,data:{control:{web_selection:true,root_input_text:\"   \"}}}"));
        assertNull(hint("{code:0,data:{control:{web_selection:true,root_input_text:1}}}"));
        assertNull(hint("{code:'0',data:{control:{web_selection:true,root_input_text:\"x\"}}}"));
        assertNull(ReplySectionMode.inputHintFromListResponse(null));
    }
    @Test public void generalDenialDoesNotMeanClosedOrCurated() throws Exception {
        for (int code : new int[]{-352, -101, -403, -404, 12009}) {
            assertEquals(UNKNOWN, parse("{code:" + code + ",data:{control:{web_selection:true}}}"));
        }
    }
    @Test public void missingFieldDoesNotUseOtherSignals() throws Exception {
        assertEquals(UNKNOWN, parse("{code:0,data:{control:{input_disable:true},up_selection:{pending_count:5},replies:[]}}"));
        assertEquals(UNKNOWN, parse("{code:0,data:{count:0,config:{read_only:true}}}"));
    }
    @Test public void malformedEnvelopeOrFlagIsUnknown() throws Exception {
        for (String field : new String[]{"null","1","0","\"true\"","{}"}) {
            assertEquals(UNKNOWN, parse("{code:0,data:{control:{web_selection:" + field + "}}}"));
        }
        assertEquals(UNKNOWN, parse("{code:'12002'}"));
        assertEquals(UNKNOWN, parse("{data:{control:{web_selection:true}}}"));
        assertEquals(UNKNOWN, ReplySectionMode.fromListResponse(null));
    }
}
