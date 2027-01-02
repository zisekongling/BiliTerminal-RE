package com.RobinNotBad.BiliClient.api;

import com.RobinNotBad.BiliClient.model.PageInfo;
import com.RobinNotBad.BiliClient.model.Series;
import com.RobinNotBad.BiliClient.model.VideoCard;
import com.RobinNotBad.BiliClient.util.DurationText;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.PerformanceManager;
import com.RobinNotBad.BiliClient.util.StringUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

//我宣布：
//在此之后：series统一叫系列，collection统一叫合集
//我看b站他们自己都没搞明白，全都叫合集，请允许我在此问候下他们的开发者……
//2024-10-20
//我靠怎么还有season

public class SeriesApi {


    public static int getUserSeries(long mid, int page, List<Series> seasonList) throws IOException, JSONException {
        String url = "https://api.bilibili.com/x/polymer/web-space/seasons_series_list?";
        // 26.10.04 批次 3（B1+B5）：页大小按设备档位取（低端 10 / 其余 20）
        url += "mid=" + mid + "&page_num=" + page + "&page_size=" + PerformanceManager.getPageSize();
        JSONObject all = NetWorkUtil.getJson(ConfInfoApi.signWBI(url), NetWorkUtil.webHeaders);

        if (all.has("data") && !all.isNull("data")) {
            JSONObject data = all.getJSONObject("data");
            if (data.has("items_lists") && !data.isNull("items_lists")) {
                JSONObject itemsLists = data.getJSONObject("items_lists");
                boolean finished = false;
                if (itemsLists.has("seasons_list")) {
                    JSONArray seasons = itemsLists.getJSONArray("seasons_list");
                    for (int i = 0; i < seasons.length(); i++)
                        seasonList.add(getSeriesByJson(seasons.getJSONObject(i)));
                    if (seasons.length() > 0) finished = true;
                }
                if (itemsLists.has("series_list")) {
                    JSONArray series = itemsLists.getJSONArray("series_list");
                    for (int i = 0; i < series.length(); i++)
                        seasonList.add(getSeriesByJson(series.getJSONObject(i)));
                    if (series.length() > 0) finished = true;
                }
                if (finished) return 0;
                else return 1;
            }
        }
        return -1;
    }

    /**
     * 获取合集信息
     *
     * @param mid  mid（或许可以为任意）
     * @param id   合集id
     * @param page 页数
     * @return Collection对象与分页信息
     */
    public static PageInfo getSeriesInfo(String type, long mid, int id, int page, ArrayList<VideoCard> videoList) throws JSONException, IOException {
        String url;
        switch (type) {
            case "series":
                url = "https://api.bilibili.com/x/series/archives" + new NetWorkUtil.FormData()
                        .setUrlParam(true)
                        .put("mid", mid)
                        .put("series_id", id)
                        .put("pn", page)
                        .put("ps", 30);
                break;
            case "season":
                url = "https://api.bilibili.com/x/polymer/web-space/seasons_archives_list" + new NetWorkUtil.FormData()
                        .setUrlParam(true)
                        .put("mid", mid)
                        .put("season_id", id)
                        .put("page_num", page)
                        .put("page_size", 30);
                break;
            default:
                throw new JSONException("传入类型有误！");
        }

        JSONObject result = NetWorkUtil.getJson(url);

        PageInfo pageInfo = new PageInfo();

        JSONObject data = result.optJSONObject("data");
        if (data != null) {
            JSONObject pageJson = data.optJSONObject("page");
            if (pageJson != null) {
                switch (type) {
                    case "series":
                        pageInfo.page_num = pageJson.optInt("num", -1);
                        pageInfo.require_ps = pageJson.optInt("size", -1);
                        pageInfo.total = pageJson.optInt("total", -1);
                        break;
                    case "season":
                        pageInfo.page_num = pageJson.optInt("page_num", -1);
                        pageInfo.require_ps = pageJson.optInt("page_size", -1);
                        pageInfo.total = pageJson.optInt("total", -1);
                        break;
                }
            }

            JSONArray archives = data.optJSONArray("archives");
            if (archives != null) {
                pageInfo.return_ps = archives.length();
                for (int i = 0; i < archives.length(); i++) {
                    JSONObject archive = archives.getJSONObject(i);
                    VideoCard videoCard = new VideoCard();
                    videoCard.aid = archive.optLong("aid", 0);
                    videoCard.bvid = archive.optString("bvid", "");
                    videoCard.cover = archive.optString("pic", "");
                    videoCard.view = StringUtil.toWan(archive.getJSONObject("stat").optInt("view", -1));
                    videoCard.title = archive.optString("title", "");
                    videoCard.duration = DurationText.secondsOf(archive);
                    videoList.add(videoCard);
                }
            }
        }
        return pageInfo;
    }

    /** 合集求和时每页取多少条（与 [getSeriesInfo] 的 season 分支保持一致）。 */
    private static final int SEASON_SUM_PAGE_SIZE = 30;

    /** 合集求和最多翻多少页（=300 个视频）；再大就不求和，免得为一个角标发几十次请求。 */
    private static final int SEASON_SUM_MAX_PAGES = 10;

    /**
     * 求一个合集（season）里所有分 P 的时长总和，<b>单位秒</b>。
     *
     * <p>为什么要单独求：合集的条目接口（收藏夹的 type=21 这类条目）只给
     * `media_count`，不给总时长；合集详情用的 `seasons_archives_list` 每页带
     * `archives[].duration`，只能逐页拉完再求和。
     *
     * <p>口径与限制（26.11.29 实测）：
     * <ul>
     *   <li>`mid` 传 0 即可，服务端在只给 season_id 时忽略它，返回内容与传真实 mid 一致；</li>
     *   <li>未登录也能求（公开合集），无效 season_id 返回 `code=-404`；</li>
     *   <li>最多翻 [SEASON_SUM_MAX_PAGES] 页，合集超过 300 个视频就<b>不给合计</b>；</li>
     *   <li>任何一集拿不到时长也<b>不给合计</b>——少算几集写上去比不显示更误导。</li>
     * </ul>
     *
     * <p>返回 -1 表示「求不出来」（无权限 / 不存在 / 太大 / 数据不全），<b>不能当成 0 秒</b>。
     * 同步阻塞，必须在 [com.RobinNotBad.BiliClient.util.CenterThreadPool] 的后台线程里调用；
     * 结果建议走 [com.RobinNotBad.BiliClient.util.CollectionDurationStore] 缓存，别每次进页面都重求。
     */
    public static long getSeasonTotalDurationSeconds(long seasonId) throws IOException, JSONException {
        if (seasonId <= 0) return -1;
        long sum = 0;
        int total = -1;
        for (int page = 1; page <= SEASON_SUM_MAX_PAGES; page++) {
            String url = "https://api.bilibili.com/x/polymer/web-space/seasons_archives_list" + new NetWorkUtil.FormData()
                    .setUrlParam(true)
                    .put("mid", 0)
                    .put("season_id", seasonId)
                    .put("page_num", page)
                    .put("page_size", SEASON_SUM_PAGE_SIZE);
            JSONObject result = NetWorkUtil.getJson(url);
            if (result.optInt("code", 0) != 0) return -1;
            JSONObject data = result.optJSONObject("data");
            if (data == null) return -1;
            if (total < 0) {
                JSONObject pageJson = data.optJSONObject("page");
                if (pageJson != null) total = pageJson.optInt("total", -1);
            }
            JSONArray archives = data.optJSONArray("archives");
            int count = archives == null ? 0 : archives.length();
            if (count <= 0) break;
            for (int i = 0; i < count; i++) {
                long seconds = DurationText.secondsOf(archives.getJSONObject(i));
                if (seconds <= 0) return -1;
                sum += seconds;
            }
            if (total > 0 && page * SEASON_SUM_PAGE_SIZE >= total) break;
            if (count < SEASON_SUM_PAGE_SIZE) break;
        }
        if (total > SEASON_SUM_MAX_PAGES * SEASON_SUM_PAGE_SIZE) return -1;
        return sum > 0 ? sum : -1;
    }

    public static Series getSeriesByJson(JSONObject data) throws JSONException {
        Series series = new Series();
        JSONObject meta = data.getJSONObject("meta");

        if (meta.has("season_id")) {
            series.type = "season";
            series.id = meta.getInt("season_id");
        } else {
            series.type = "series";
            series.id = meta.getInt("series_id");
        }
        series.title = meta.getString("name");
        series.cover = meta.optString("cover", "");
        series.mid = meta.getLong("mid");
        series.intro = meta.getString("description");
        // total 是合集内视频个数（反馈 #1015），用 optString 而不是 getString：
        // 真实接口下发的是数字（"total": 10），Android 平台的 org.json.getString
        // 恰好能容错，但 Maven 版 org.json（单测）对数字直接抛
        // "not a string"——optString 两边一致（数字转字符串），不靠平台运气。
        series.total = meta.isNull("total") ? "0" : meta.optString("total", "0");

        return series;
    }
}
