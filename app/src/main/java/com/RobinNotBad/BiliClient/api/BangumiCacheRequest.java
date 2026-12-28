package com.RobinNotBad.BiliClient.api;

import com.RobinNotBad.BiliClient.player.PlayUrlFallbackPolicy;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;

/** 仅用于缓存：先确认本次响应允许整集落盘，只有格式确实缺失时才试旧端点。 */
final class BangumiCacheRequest {
    interface Reader { JSONObject get(String url) throws IOException, JSONException; }

    static JSONObject read(String query, boolean dash, long epid, long cid, int qn, Reader reader)
            throws IOException, JSONException {
        for (boolean v2 : new boolean[]{true, false}) {
            JSONObject body = reader.get(v2 ? PlayUrlFallbackPolicy.bangumiV2Url(query)
                    : PlayUrlFallbackPolicy.bangumiV1Url(query));
            JSONObject result = body == null ? null : body.optJSONObject("result");
            if (result == null || !"0".equals(String.valueOf(body.opt("code")))) throw denied();
            JSONObject payload = v2 ? result.optJSONObject("video_info") : result;
            // v1 若夹带第二份播放载荷，后续通用解析器可能选中另一份；不要验证一份、下载另一份。
            if (payload == null || (!v2 && result.has("video_info"))
                    || (result.has("arc") && !result.isNull("arc") && result.optJSONObject("arc") == null)
                    || blocked(body) || blocked(result) || (v2 && blocked(payload))
                    || blocked(result.optJSONObject("arc"))) throw denied();

            JSONObject business = result.optJSONObject("play_view_business_info");
            JSONObject episode = business == null ? null : business.optJSONObject("episode_info");
            if (episode != null && (mismatch(episode, "ep_id", epid) || mismatch(episode, "cid", cid)))
                throw denied();

            if (dash) {
                if (payload.has("dash")) {
                    if (payload.optJSONObject("dash") == null) throw denied();
                    return body;
                }
            } else if (payload.has("durl")) {
                JSONArray durl = payload.optJSONArray("durl");
                if (durl == null) throw denied();
                if (durl.length() > 0) {
                    for (int i = 0; i < durl.length(); i++) {
                        JSONObject part = durl.optJSONObject(i);
                        if (part == null) throw denied();
                        Object primary = part.opt("url");
                        if (primary instanceof String && !((String) primary).isEmpty()) continue;
                        // 不跳过坏段拼出残片。仅对一段、清晰度及集身份一致的全片提升 HTTPS 备用线路。
                        JSONObject check = result.optJSONObject("play_check");
                        boolean sameEpisode = episode != null && ((epid > 0 && exact(episode, "ep_id", epid))
                                || (cid > 0 && exact(episode, "cid", cid)));
                        if ((!part.isNull("url") && !"".equals(primary)) || durl.length() != 1 || !sameEpisode
                                || qn <= 0 || !exact(payload, "quality", qn) || check == null
                                || !"PLAY_WHOLE".equals(check.opt("play_detail"))) throw denied();
                        JSONArray safe = safeBackups(part.optJSONArray("backup_url"));
                        if (safe.length() == 0) throw denied();
                        part.put("url", safe.getString(0)).put("backup_url", safe);
                    }
                    return body;
                }
            }
        }
        throw new PlayerApi.NoPlayUrlException("未取得可缓存的整集媒体");
    }

    private static PlayerApi.NoPlayUrlException denied() {
        return new PlayerApi.NoPlayUrlException("无法确认该集允许完整缓存");
    }

    private static boolean mismatch(JSONObject node, String key, long expected) {
        return expected > 0 && node.has(key) && !exact(node, key, expected);
    }

    private static boolean exact(JSONObject node, String key, long expected) {
        return Long.toString(expected).equals(String.valueOf(node.opt(key)));
    }

    private static boolean blocked(JSONObject node) {
        if (node == null) return false;
        if ((node.has("code") && !"0".equals(String.valueOf(node.opt("code"))))
                || (!node.isNull("not_playable_reason") && !"".equals(node.opt("not_playable_reason")))
                || flagDenied(node, "allow_download", "1", "true")
                || flagDenied(node, "is_preview", "0", "false")
                || flagDenied(node, "is_drm", "0", "false")) return true;
        // has_paid 只是购买状态：免费集也可为 false；不能据它放行或拒绝。
        if (!node.has("play_check")) return false;
        JSONObject check = node.optJSONObject("play_check");
        return check == null || (check.has("can_play") && !Boolean.TRUE.equals(check.opt("can_play")))
                || (check.has("play_detail") && !"PLAY_WHOLE".equals(check.opt("play_detail")))
                || (!check.isNull("limit_play_reason") && !"".equals(check.opt("limit_play_reason")));
    }

    private static boolean flagDenied(JSONObject node, String key, String number, String bool) {
        if (!node.has(key)) return false;
        String value = String.valueOf(node.opt(key));
        return !number.equals(value) && !bool.equals(value);
    }

    private static JSONArray safeBackups(JSONArray raw) {
        JSONArray safe = new JSONArray();
        if (raw == null) return safe;
        for (int i = 0; i < raw.length(); i++) {
            Object value = raw.opt(i);
            if (!(value instanceof String)) continue;
            try {
                URI uri = new URI((String) value);
                if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getRawUserInfo() == null
                        && (uri.getPort() == -1 || uri.getPort() == 443) && uri.getRawFragment() == null
                        && NetWorkUtil.isBilibiliHost(uri.getHost())) safe.put(value);
            } catch (URISyntaxException ignored) { /* 无效候选不下发给下载器。 */ }
        }
        return safe;
    }

    private BangumiCacheRequest() {}
}
