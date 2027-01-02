package com.RobinNotBad.BiliClient.api;

import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 投屏（DLNA）取流：电视端 playurl 接口 {@code /x/tv/playurl}。
 *
 * <p>参考公开项目 PiliPlus 的投屏实现（{@code lib/http/video.dart} 的 {@code tvPlayUrl} 与
 * {@code lib/pages/video/controller.dart} 的 {@code onCast}）：投稿视频带 {@code playurl_type=1}
 * 与 {@code object_id=aid}，番剧带 {@code playurl_type=2} 与 {@code object_id=epid}；接口返回的
 * {@code data.durl} 是同一条可直接交给电视播放的完整流（不是 DASH 分离音视频），取第一段即可。
 *
 * <p>签名沿用 {@link LoginApi#tvSign(Map)}（TV appkey，与扫码登录同一套），不新增任何凭据。
 */
public class CastApi {

    private static final String TV_PLAY_URL = "https://api.bilibili.com/x/tv/playurl";

    /** 投稿视频（UGC）的 playurl_type。 */
    public static final int PLAYURL_TYPE_UGC = 1;
    /** 番剧 / 影视（PGC）的 playurl_type。 */
    public static final int PLAYURL_TYPE_PGC = 2;

    /**
     * 取一条可投屏的流地址。
     *
     * @param cid         当前分P / 集的 cid
     * @param objectId    投稿视频填 aid，番剧填 epid
     * @param playurlType {@link #PLAYURL_TYPE_UGC} 或 {@link #PLAYURL_TYPE_PGC}
     * @param qn          期望清晰度（0 以下按 80 处理）
     * @return 可播放 URL；接口成功但没给 durl 时返回 null（调用方提示「不支持投屏」）
     * @throws IOException   网络错误
     * @throws JSONException 接口返回非 0（message 为用户可读原因）或响应无法解析
     */
    public static String fetchCastUrl(long cid, long objectId, int playurlType, int qn)
            throws IOException, JSONException {
        if (cid <= 0 || objectId <= 0) return null;

        Map<String, String> params = new LinkedHashMap<>();
        params.put("cid", String.valueOf(cid));
        params.put("object_id", String.valueOf(objectId));
        params.put("playurl_type", String.valueOf(playurlType));
        params.put("platform", "android");
        params.put("mobi_app", "android");
        params.put("protocol", "0");
        params.put("fourk", "1");
        params.put("is_proj", "1");
        params.put("qn", String.valueOf(qn > 0 ? qn : 80));

        String accessKey = SharedPreferencesUtil.getString(SharedPreferencesUtil.access_key, "");
        if (accessKey != null && !accessKey.isEmpty()) {
            params.put("access_key", accessKey);
            params.put("mobile_access_key", accessKey);
        }

        // tvSign 内部按 key 排序并补 appkey / ts / sign，返回值可直接拼进 GET query
        String url = TV_PLAY_URL + "?" + LoginApi.tvSign(params);
        JSONObject response = NetWorkUtil.getJson(url);
        return parseCastUrl(response);
    }

    /**
     * 纯解析：从 tv playurl 响应里取第一条 durl 地址（主地址为空时退到 backup_url）。
     *
     * <p>抽成静态纯函数便于 JVM 单测；不依赖 Android。
     *
     * @return 可播放地址；接口成功但没有 durl / 地址全空时返回 null
     * @throws JSONException 响应为空或接口返回非 0 业务码（异常信息是给用户看的原因）
     */
    static String parseCastUrl(JSONObject response) throws JSONException {
        if (response == null) throw new JSONException("响应为空");
        int code = response.optInt("code", 0);
        if (code != 0) {
            String message = response.optString("message", "");
            if (message.isEmpty()) message = "接口返回 " + code;
            throw new JSONException(message);
        }
        JSONObject data = response.optJSONObject("data");
        if (data == null) return null;
        JSONArray durl = data.optJSONArray("durl");
        if (durl == null || durl.length() == 0) return null;
        JSONObject first = durl.optJSONObject(0);
        if (first == null) return null;

        String url = first.optString("url", "");
        if (!url.isEmpty()) return url;

        JSONArray backups = first.optJSONArray("backup_url");
        if (backups != null) {
            for (int i = 0; i < backups.length(); i++) {
                String backup = backups.optString(i, "");
                if (!backup.isEmpty()) return backup;
            }
        }
        return null;
    }
}
