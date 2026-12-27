package com.RobinNotBad.BiliClient.api;

import org.json.JSONObject;
import org.junit.Test;
import static com.RobinNotBad.BiliClient.api.ReplySectionMode.*;
import static org.junit.Assert.assertEquals;

/** 主楼响应的最小夹具；数量、只读、过滤和登录/风控错误都不是精选证据。 */
public class ReplySectionModeTest {
    private static ReplySectionMode parse(String json) throws Exception {
        return ReplySectionMode.fromListResponse(new JSONObject(json));
    }

    @Test public void literalTrueMeansCuratedEvenWithNoReplies() throws Exception {
        assertEquals(CURATED, parse("{code:0,data:{control:{web_selection:true},replies:[]}}"));
    }
    @Test public void literalFalseMeansNormal() throws Exception {
        assertEquals(NORMAL, parse("{code:0,data:{control:{web_selection:false}}}"));
    }
    @Test public void closeHasItsOwnErrorCodeEvenWithoutData() throws Exception {
        assertEquals(CLOSED, parse("{code:12002,data:null}"));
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
