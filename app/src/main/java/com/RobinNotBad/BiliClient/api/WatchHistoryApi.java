package com.RobinNotBad.BiliClient.api;

import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.watch.WatchRecord;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 观看记录的「观看报告投影」：同一个接口、只取报告要的字段。
 *
 * <h3>为什么不用 {@link HistoryApi#getHistory}</h3>
 * 那边是「给用户看的记录列表」，两个字段口径对不上报告：
 * - `VideoCard.progress` **只在番剧分支被赋值**（投稿视频恒为 0），报告要拿它算时长；
 * - 那边不保留 `author_mid`，而报告要按 UP 聚合、还要用 mid 去回填昵称。
 *
 * 两者取数目的不同，就不该互相迁就 —— 与 {@link RecommendTasteApi} 对
 * {@code x/web-interface/history/cursor} 的处理是同一个思路（同接口、不同投影，各自成类）。
 * **不改 {@code HistoryApi}**：它的 {@code card.progress} 会被
 * {@code VideoCardHolder} 当作「续播位置」用，替投稿视频填上会改变续播行为。
 *
 * <h3>翻页与提前停</h3>
 * 报告只统计最近 30 天，而接口按时间倒序返回，所以一旦某一页的最旧一条已经超过 30 天
 * 就立刻停 —— 常态下一两页就够，不必把 {@link #MAX_PAGES} 翻满。
 */
public class WatchHistoryApi {

    private static final String URL_HISTORY = "https://api.bilibili.com/x/web-interface/history/cursor";

    /** 最多翻几页（防脏游标 / 防把一次进页面变成十几次请求）。 */
    public static final int MAX_PAGES = 6;

    /** 每页条数。 */
    public static final int PAGE_SIZE = 20;

    /** 报告只关心最近这么多天。 */
    public static final long WINDOW_DAYS = 30L;

    private static final String BUSINESS_ARCHIVE = "archive";
    private static final String BUSINESS_PGC = "pgc";

    /**
     * 一次补档的结果。
     *
     * @param records 观看记录（只含投稿与番剧）
     * @param upNames mid → 昵称；本地记录只有 mid，靠它补名字
     */
    public static class Backfill {
        public final List<WatchRecord> records = new ArrayList<>();
        public final Map<Long, String> upNames = new HashMap<>();
    }

    /**
     * 拉最近 30 天的观看记录。
     *
     * <p>未登录时接口返回 {@code code=-101}，这里返回空结果而不是抛 ——
     * 报告页在没有历史补档时仍要能用本地记录出内容。
     */
    public static Backfill fetch() throws IOException, JSONException {
        Backfill backfill = new Backfill();
        long viewAt = 0L;
        String business = "";
        long max = 0L;
        long nowMs = System.currentTimeMillis();
        long cutoffMs = nowMs - WINDOW_DAYS * 24L * 60L * 60L * 1000L;

        for (int page = 0; page < MAX_PAGES; page++) {
            String url = URL_HISTORY + "?type=all&ps=" + PAGE_SIZE
                    + "&view_at=" + viewAt + "&business=" + business + "&max=" + max;
            JSONObject result = NetWorkUtil.getJson(url);
            if (result == null || result.optInt("code", -1) != 0) break;

            JSONObject data = result.optJSONObject("data");
            if (data == null) break;
            JSONArray list = data.optJSONArray("list");
            if (list == null || list.length() == 0) break;

            long oldestViewAtMs = Long.MAX_VALUE;
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) continue;

                long itemViewAt = item.optLong("view_at", 0L);
                long itemViewAtMs = itemViewAt * 1000L;
                if (itemViewAtMs > 0L && itemViewAtMs < oldestViewAtMs) oldestViewAtMs = itemViewAtMs;

                WatchRecord record = parse(item, itemViewAtMs);
                if (record == null) continue;
                backfill.records.add(record);

                long upMid = item.optLong("author_mid", 0L);
                String upName = item.optString("author_name", "");
                if (upMid > 0L && !upName.isEmpty()) backfill.upNames.put(upMid, upName);
            }

            // 这一页最旧的一条已经在窗口之外：后面的只会更旧，没必要再翻
            if (oldestViewAtMs != Long.MAX_VALUE && oldestViewAtMs < cutoffMs) break;

            JSONObject cursor = data.optJSONObject("cursor");
            if (cursor == null) break;
            long nextMax = cursor.optLong("max", 0L);
            long nextViewAt = cursor.optLong("view_at", 0L);
            String nextBusiness = cursor.optString("business", "");
            // 游标没前进就停，别在脏游标上死循环
            if (nextMax == max && nextViewAt == viewAt && nextBusiness.equals(business)) break;
            max = nextMax;
            viewAt = nextViewAt;
            business = nextBusiness;
        }
        return backfill;
    }

    /**
     * 把一条历史记录转成 {@link WatchRecord}；不认识的业务类型（直播 / 专栏等）返回 null。
     *
     * <p>抽成 public static 是为了让「字段怎么取」能被 JVM 单测覆盖：
     * 番剧的 {@code progress=-1} 表示已看完、投稿的 {@code progress} 是秒数，
     * 这两条口径光看代码很难发现写反了。
     */
    public static WatchRecord parse(JSONObject item, long viewAtMs) {
        if (item == null || viewAtMs <= 0L) return null;

        JSONObject history = item.optJSONObject("history");
        String business = (history != null && !history.isNull("business"))
                ? history.optString("business", BUSINESS_ARCHIVE)
                : item.optString("business", BUSINESS_ARCHIVE);
        boolean pgc = BUSINESS_PGC.equals(business);
        if (!BUSINESS_ARCHIVE.equals(business) && !pgc) return null;

        long progress = item.optLong("progress", 0L);
        long duration = item.optLong("duration", 0L);
        boolean finished = progress < 0L;
        // 已看完时接口不给位置，按整段时长记，否则「看完」的条目在时长统计里会变成 0
        long seconds = finished ? Math.max(duration, 0L) : Math.max(progress, 0L);

        String title = item.optString("title", "");
        if (pgc) {
            String longTitle = item.optString("long_title", "");
            if (!longTitle.isEmpty()) title = title + " " + longTitle;
        }

        // bvid / oid 在真实响应里位于 history 子对象，但**不能只认那一条路**：
        // 少了 history 的条目（番剧部分场景、以及精简过的响应）会因此丢掉稿件身份，
        // 报告里这条就只能按标题去重。两处都取，history 优先。
        String bvid = history != null ? history.optString("bvid", "") : "";
        if (bvid.isEmpty()) bvid = item.optString("bvid", "");
        long oid = history != null ? history.optLong("oid", 0L) : 0L;
        if (oid <= 0L) oid = item.optLong("oid", 0L);

        return new WatchRecord(
                viewAtMs,
                seconds,
                Math.max(duration, 0L),
                item.optLong("author_mid", 0L),
                title,
                oid,
                bvid,
                pgc,
                finished
        );
    }
}
