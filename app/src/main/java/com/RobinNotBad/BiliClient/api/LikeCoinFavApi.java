package com.RobinNotBad.BiliClient.api;

import android.util.Log;

import com.RobinNotBad.BiliClient.model.ApiResult;
import com.RobinNotBad.BiliClient.model.Stats;
import com.RobinNotBad.BiliClient.model.VideoInfo;
import com.RobinNotBad.BiliClient.util.MsgUtil;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Objects;

public class LikeCoinFavApi {

    public static int triple(long aid) throws IOException, JSONException {
        return triple(aid, null);
    }

    /**
     * 一键三连并在成功时把服务端实际命中的 like / fav / coin 写回本地 stats，
     * 避免界面与 LRU 缓存保留未投币/未点赞的旧状态。
     */
    public static int triple(long aid, Stats stats) throws IOException, JSONException {
        return triple(aid, stats, NetWorkUtil.getAccountGeneration());
    }

    public static int triple(long aid, Stats stats, long generation) throws IOException, JSONException {
        String url = "https://api.bilibili.com/x/web-interface/archive/like/triple";
        String per = "aid=" + aid;

        JSONObject result = new JSONObject(Objects.requireNonNull(NetWorkUtil.postAccountForm(url, per, generation).body()).string());
        Log.e("debug-三联", result.toString());
        int code = result.getInt("code");
        if (code == 0 && stats != null) {
            JSONObject data = result.optJSONObject("data");
            if (data != null) {
                boolean liked = data.optBoolean("like", false);
                boolean coined = data.optBoolean("coin", false);
                boolean favored = data.optBoolean("fav", false);
                int multiply = data.optInt("multiply", 2);
                if (liked) {
                    if (!stats.liked) stats.like += 1;
                    stats.liked = true;
                }
                if (favored) {
                    if (!stats.favoured) stats.favorite += 1;
                    stats.favoured = true;
                }
                if (coined) {
                    stats.coined += multiply;
                    if (stats.coin_limit > 0) {
                        stats.coined = Math.min(stats.coined, stats.coin_limit);
                    }
                    stats.coin += multiply;
                }
            }
        }
        return code;
    }

    public static int like(long aid, int likeState) throws IOException, JSONException {
        return like(aid, likeState, NetWorkUtil.getAccountGeneration());
    }

    public static int like(long aid, int likeState, long generation) throws IOException, JSONException {  //likeState 1点赞0取消
        String url = "https://api.bilibili.com/x/web-interface/archive/like";
        String per = "aid=" + aid + "&like=" + likeState;

        JSONObject result = new JSONObject(Objects.requireNonNull(NetWorkUtil.postAccountForm(url, per, generation).body()).string());
        Log.e("debug-点赞", result.toString());
        return result.getInt("code");
    }

    public static int coin(long aid, int multiply) throws IOException, JSONException {
        return coin(aid, multiply, NetWorkUtil.getAccountGeneration());
    }

    public static int coin(long aid, int multiply, long generation) throws IOException, JSONException {
        String url = "https://api.bilibili.com/x/web-interface/coin/add";
        String per = "aid=" + aid + "&multiply=" + multiply;

        JSONObject result = new JSONObject(Objects.requireNonNull(NetWorkUtil.postAccountForm(url, per, generation).body()).string());
        Log.e("debug-投币", result.toString());
        return result.getInt("code");
    }

    public static ApiResult getVideoStats(VideoInfo videoInfo) {
        ApiResult apiResult = new ApiResult();
        if (SharedPreferencesUtil.getLong("mid", 0) == 0) return apiResult;
        try {
            String url = "https://api.bilibili.com/x/web-interface/archive/relation?aid=" + videoInfo.aid;
            JSONObject result = NetWorkUtil.getJson(url);
            apiResult.fromJson(result);
            JSONObject data = result.getJSONObject("data");
            videoInfo.stats.followed = data.optBoolean("attention");
            videoInfo.stats.liked = data.optBoolean("like");
            videoInfo.stats.disliked = data.optBoolean("dislik");
            videoInfo.stats.favoured = data.optBoolean("favorite");
            videoInfo.stats.coined = data.optInt("coin");
        } catch (Exception e) {
            // 网络或解析异常时保证 code 非 0，避免调用方误判为查询成功
            if (apiResult.code == 0) apiResult.code = -1;
            MsgUtil.err(apiResult.message, e);
        }
        return apiResult;
    }

}
