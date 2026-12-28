package com.RobinNotBad.BiliClient.util;

import com.RobinNotBad.BiliClient.service.download.DownloadHttpSession;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

/** Offline responses after the production redirect interceptor; no actual network or credentials. */
public class NetWorkUtilRedirectChainTest {
    private static final String START = "https://api.bilibili.com/start";
    private static Response synthetic(Request request, int code, String location) {
        Response.Builder r = new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(code).message("fixture").body(ResponseBody.create(null, new byte[code == 206 ? 1 : 0]));
        if (location != null) r.header("Location", location);
        if (code == 206) r.header("Content-Range", "bytes 2-2/3");
        return r.build();
    }
    @Test public void downloadFollowsTwoAllowedRedirectsAndPreservesRange() throws Exception {
        List<String> hits = new ArrayList<>();
        OkHttpClient client = new OkHttpClient.Builder().followRedirects(false)
                .addInterceptor(NetWorkUtil::followRedirects).addInterceptor(chain -> {
                    Request request = chain.request();
                    hits.add(request.url().toString());
                    assertEquals("bytes=2-2", request.header("Range"));
                    if (hits.size() == 1) return synthetic(request,302,"/hop");
                    if (hits.size() == 2) return synthetic(request,302,"https://test.bilivideo.com/end");
                    return synthetic(request,206,null);
                }).build();
        DownloadHttpSession session = new DownloadHttpSession();
        try (Response r = session.executeGet(START, client, new ArrayList<>(Arrays.asList("User-Agent","fixture")), 2, 3)) {
            assertEquals(206,r.code());
            assertEquals(3,session.contentRangeTotal(r));
            assertEquals(1,r.body().bytes().length);
        }
        assertEquals(Arrays.asList(START,"https://api.bilibili.com/hop","https://test.bilivideo.com/end"), hits);
    }
    @Test public void repeatedRedirectStopsAfterFiveHops() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        OkHttpClient client = new OkHttpClient.Builder().followRedirects(false)
                .addInterceptor(NetWorkUtil::followRedirects).addInterceptor(chain -> {
                    hits.incrementAndGet();
                    return synthetic(chain.request(),302,"/loop");
                }).build();
        try (Response r=client.newCall(new Request.Builder().url(START).build()).execute()) {
            assertEquals(302,r.code());
            assertEquals(6,hits.get());
        }
    }
    @Test public void laterHopCannotGoOutsideAllowlistOrDowngrade() throws Exception {
        for (String blocked : Arrays.asList("https://outside.invalid/path", "http://api.bilibili.com/plain")) {
            AtomicInteger hits = new AtomicInteger();
            OkHttpClient client=new OkHttpClient.Builder().followRedirects(false)
                    .addInterceptor(NetWorkUtil::followRedirects).addInterceptor(chain -> {
                        int n=hits.incrementAndGet();
                        return synthetic(chain.request(),302,n==1?"/hop":blocked);
                    }).build();
            try (Response r=client.newCall(new Request.Builder().url(START).build()).execute()) {
                assertEquals(302,r.code());
                assertEquals(blocked,r.header("Location"));
                assertEquals(2,hits.get());
            }
        }
    }
    @Test public void shortLinkCallbackStillOwnsLocation() throws Exception {
        List<String> callbacks=new ArrayList<>();
        AtomicInteger hits=new AtomicInteger();
        OkHttpClient client=new OkHttpClient.Builder().followRedirects(false)
                .addInterceptor(NetWorkUtil::followRedirects).addInterceptor(chain -> {
                    hits.incrementAndGet();
                    return synthetic(chain.request(),302,"https://www.bilibili.com/video/BV1xx411c7mD");
                }).build();
        try(Response r=client.newCall(new Request.Builder().url("https://b23.tv/test")
                .tag(NetWorkUtil.RedirectHandler.class, callbacks::add).build()).execute()) {
            assertEquals(302,r.code());
            assertEquals(1,hits.get());
            assertEquals(Arrays.asList("https://www.bilibili.com/video/BV1xx411c7mD"),callbacks);
        }
    }
    @Test public void missingLocationRemainsOriginalResponse() throws Exception {
        OkHttpClient client=new OkHttpClient.Builder().followRedirects(false)
                .addInterceptor(NetWorkUtil::followRedirects).addInterceptor(chain -> synthetic(chain.request(),302,null)).build();
        try(Response r=client.newCall(new Request.Builder().url(START).build()).execute()) {
            assertEquals(302,r.code());
            assertNull(r.header("Location"));
        }
    }
}
