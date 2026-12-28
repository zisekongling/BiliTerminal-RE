package com.RobinNotBad.BiliClient.api;

import com.RobinNotBad.BiliClient.player.PlayUrlFallbackPolicy;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/** 离线注入官方响应形状，走下载器使用的真实取流入口；不访问账号、端点或媒体。 */
public class BangumiCacheRequestTest {
    private static final String FILE = "{quality:64,durl:[{url:'https://cdn.invalid/file',size:123}]}";
    private static final String DASH = "{quality:64,dash:{video:[],audio:[]}}";
    private static final String URL = "https://unit-test.bilivideo.com/f.mp4";
    private static JSONObject v2(String payload) throws Exception {
        return new JSONObject().put("code", 0).put("result", new JSONObject()
                .put("video_info", new JSONObject(payload))
                .put("play_view_business_info", new JSONObject("{episode_info:{ep_id:11,cid:22}}")));
    }
    private static JSONObject v1(String payload) throws Exception {
        return new JSONObject().put("code", 0).put("result", new JSONObject(payload));
    }
    private static JSONObject request(boolean dash, List<Boolean> calls, JSONObject... bodies) throws Exception {
        return BangumiCacheRequest.read("?test=1", dash, 11, 22, 64, url -> {
            boolean modern = url.equals(PlayUrlFallbackPolicy.bangumiV2Url("?test=1"));
            if (!modern) assertEquals(PlayUrlFallbackPolicy.bangumiV1Url("?test=1"), url);
            int index = calls.size();
            calls.add(modern);
            assertTrue("不能向错误端点再次请求", index < bodies.length);
            return bodies[index];
        });
    }
    private static void reject(boolean dash, JSONObject... bodies) {
        List<Boolean> calls = new ArrayList<>();
        assertThrows(PlayerApi.NoPlayUrlException.class, () -> request(dash, calls, bodies));
        assertEquals(bodies.length == 1 ? Collections.singletonList(true) : Arrays.asList(true,false), calls);
    }

    @Test public void restrictionsPrecedeBothFormatAndFallback() throws Exception {
        for (boolean dash : new boolean[]{false, true}) {
            for (String stream : new String[]{dash ? DASH : FILE, "{}"}) {
                for (String gate : new String[]{"{can_play:false}", "{play_detail:'PLAY_PREVIEW'}",
                        "{play_detail:'PLAY_NONE'}","{can_play:true,play_detail:'PLAY_WHOLE',limit_play_reason:'LIMIT'}"}) {
                    JSONObject body = v2(stream);
                    body.getJSONObject("result").put("play_check", new JSONObject(gate));
                    reject(dash, body);
                }
                for (String extra : new String[]{"{is_preview:1}","{is_drm:true}","{allow_download:false}",
                        "{not_playable_reason:'LIMIT'}","{code:-10403}","{is_preview:null}"}) {
                    for (int level = 0; level < 3; level++) {
                        JSONObject body = v2(stream), result = body.getJSONObject("result");
                        JSONObject node = level == 0 ? result : level == 1 ? result.getJSONObject("video_info")
                                : result.put("arc", new JSONObject()).getJSONObject("arc");
                        JSONObject data = new JSONObject(extra);
                        String key = data.keys().next();
                        node.put(key, data.get(key));
                        reject(dash, body);
                    }
                }
                reject(dash, v2(stream).put("code", -10403));
                reject(dash, v2(stream).put("code", JSONObject.NULL));
                JSONObject incorrect = v2(stream);
                incorrect.getJSONObject("result").getJSONObject("play_view_business_info")
                        .getJSONObject("episode_info").put("cid", 99);
                reject(dash, incorrect);
            }
            JSONObject deniedLegacy = v1(dash ? DASH : FILE);
            deniedLegacy.getJSONObject("result").put("is_preview", 1);
            reject(dash, v2("{}"), deniedLegacy);
        }
    }

    @Test public void missingOrMalformedResponsesNeverRequestAnotherEndpoint() throws Exception {
        reject(false, new JSONObject("{code:0,result:{}}"));
        reject(false, v2("{durl:'bad'}"));
        JSONObject mixed = v1(FILE);
        mixed.getJSONObject("result").put("video_info", new JSONObject("{is_preview:1,durl:[{}]}"));
        reject(false, v2("{}"), mixed);
        reject(true, v2("{dash:'bad'}"));
        reject(false, v2("{durl:[null]}"));
        reject(false, v2("{durl:[{url:'https://cdn.invalid/1'},{}]}"));
        final int[] count = {0};
        assertThrows(IOException.class, () -> BangumiCacheRequest.read("", false, 11, 22, 64, url -> {
            count[0]++; throw new IOException("offline");
        }));
        assertEquals(1, count[0]);
    }

    @Test public void validFreePaidAndLegacyResponsesKeepTheirExistingStreams() throws Exception {
        for (boolean dash : new boolean[]{false, true}) for (boolean paid : new boolean[]{false, true}) {
            String shape = dash ? DASH : FILE;
            JSONObject modern = v2(shape), legacy = v1(shape);
            modern.getJSONObject("result").put("play_check", new JSONObject("{can_play:true,play_detail:'PLAY_WHOLE'}"))
                    .getJSONObject("video_info").put("has_paid", paid).put("is_preview", 0);
            legacy.getJSONObject("result").put("has_paid", paid).put("is_preview", 0);
            List<Boolean> calls = new ArrayList<>();
            assertSame(modern, request(dash, calls, modern));
            assertEquals(Collections.singletonList(true), calls);
            calls.clear();
            assertSame(legacy, request(dash, calls, v2("{}"), legacy));
            assertEquals(Arrays.asList(true,false), calls);
        }
    }

    private static JSONObject backup() throws Exception {
        JSONObject body = v2("{quality:64,durl:[{length:90,size:123}]}");
        body.getJSONObject("result").put("play_check", new JSONObject("{play_detail:'PLAY_WHOLE'}"))
                .getJSONObject("video_info").getJSONArray("durl").getJSONObject(0).put("backup_url",
                        new JSONArray().put("file:///no").put("http://unit-test.bilivideo.com/no")
                                .put("https://unit-test.bilivideo.com.evil.invalid/no").put(URL));
        return body;
    }
    @Test public void authorizedSingleBackupIsParsedWithoutChangingOrdinaryPlayback() throws Exception {
        JSONObject body = backup();
        JSONArray durl = PlayUrlFallbackPolicy.bangumiPayload(body).getJSONArray("durl");
        assertTrue(PlayerApi.parseDurlSegments(durl).isEmpty()); // 旧入口：没有主地址会被跳过。
        List<Boolean> calls = new ArrayList<>();
        assertSame(body, request(false, calls, body));
        assertEquals(Collections.singletonList(true), calls);
        assertEquals(URL, PlayerApi.parseDurlSegments(durl).get(0).url);
        assertEquals(Collections.singletonList(URL), PlayerApi.parseDurlSegments(durl).get(0).backupUrls);
        assertEquals(123, PlayerApi.parseDurlSegments(durl).get(0).sizeBytes);
        assertTrue(PlayerApi.parseDurlSegments(PlayUrlFallbackPolicy.bangumiPayload(backup())
                .getJSONArray("durl")).isEmpty()); // 普通解析器没有改动，也没自行扩展备用线路。
    }

    @Test public void backupWithoutFullPermissionQualityOrIdentityIsNotPromoted() throws Exception {
        for (int i=0; i<8; i++) {
            JSONObject body = backup(), result = body.getJSONObject("result"), info = result.getJSONObject("video_info");
            switch(i) {
                case 0: result.remove("play_check"); break;
                case 1: info.put("is_preview", 1); break;
                case 2: info.put("is_drm", true); break;
                case 3: info.put("quality", 32); break;
                case 4: result.remove("play_view_business_info"); break;
                case 5: info.getJSONArray("durl").put(new JSONObject()); break;
                case 6: info.getJSONArray("durl").getJSONObject(0).put("backup_url", new JSONArray()); break;
                default: result.getJSONObject("play_view_business_info").getJSONObject("episode_info").put("ep_id", 99);
            }
            reject(false, body);
        }
    }
}
