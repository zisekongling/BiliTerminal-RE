package com.RobinNotBad.BiliClient.api;

import com.RobinNotBad.BiliClient.util.NetWorkUtil;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** 乐曲详情提供的无账号静态 LRC；不继承站内请求头、会话拦截器或 Cookie 储存。 */
final class AuLyricCdn {
    private static final int MAX_REDIRECTS = 3;
    static final int MAX_BYTES = 256 * 1024;

    private AuLyricCdn() {}

    static OkHttpClient.Builder anonymousBuilder() {
        return new OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
                .followRedirects(false).followSslRedirects(false).callTimeout(8, TimeUnit.SECONDS);
    }

    // 命中主接口时不创建额外的客户端；保留终端已有的旧 Android TLS 适配。
    private static final class Client {
        static final OkHttpClient INSTANCE = NetWorkUtil.setOkHttpSsl(anonymousBuilder()).build();
    }

    static String read(String raw) throws IOException {
        return read(raw, Client.INSTANCE);
    }

    static String read(String raw, Call.Factory calls) throws IOException {
        String link = raw.trim();
        HttpUrl url = HttpUrl.parse(link.startsWith("//") ? "https:" + link : link);
        if (!isCdnUrl(url)) return "";
        // 接口文档的歌词示例仍返回 http://i0.hdslb.com/bfs/music/*.lrc；首个请求就用 HTTPS。
        if (!url.isHttps()) url = url.newBuilder().scheme("https").port(443).build();
        for (int hops = 0; hops <= MAX_REDIRECTS; hops++) {
            Request request = new Request.Builder().url(url).get().build();
            try (Response response = calls.newCall(request).execute()) {
                if (response.isRedirect()) {
                    String location = response.header("Location");
                    url = location == null ? null : url.resolve(location);
                    if (!isCdnUrl(url) || !url.isHttps()) return "";
                    continue;
                }
                ResponseBody body = response.body();
                if (!response.isSuccessful() || body == null || body.contentLength() > MAX_BYTES) return "";
                // 同时限制分块或透明解压后的实际正文，避免把意外的大文件整体装进手表内存。
                return body.source().request(MAX_BYTES + 1L) ? "" : body.string();
            }
        }
        return "";
    }

    private static boolean isCdnUrl(HttpUrl url) {
        // bilibili-API/docs/audio/info.md：音乐静态资源来自 *.hdslb.com，不接受任意详情外链。
        return url != null && url.host().endsWith(".hdslb.com")
                && url.port() == HttpUrl.defaultPort(url.scheme())
                && url.username().isEmpty() && url.password().isEmpty();
    }
}
