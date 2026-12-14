package com.RobinNotBad.BiliClient.model;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 视频元数据模型，存储在视频文件夹内的 .video_meta.json 中
 * 用于持久化视频的文件夹归属、画质、弹幕等额外信息
 */
public class VideoMeta {
    public String folderName;       // 所属文件夹名称，空字符串表示未分类
    public long aid;                // B站视频aid
    public long cid;                // B站视频cid
    /**
     * 番剧 / 影视（多集）按整部作品聚合时用的 media_id —— 番剧详情页认的就是它。
     *
     * 与 aid 是不同号段：缓存分集子目录里存的是「这一集」的 aid，拿它开投稿详情只会打开一个
     * 不相干的页面。0 表示不是番剧条目，或老缓存还没写过这个字段。
     */
    public long mediaId;
    /** 番剧 / 影视条目的代表集 epid（条目下的第一集），详情页用它定位到这一集；0 表示没有 */
    public long epid;
    public int qn;                  // 当前画质值
    public String title;            // 视频标题
    public String[] qnStrList;      // 可选画质标签列表，如 ["4K", "1080P", "720P"]
    public int[] qnValueList;       // 可选画质值列表，如 [120, 80, 64]
    public String downloadType;     // 下载类型："video" 或 "audio_only"
    /**
     * 上次播放到的位置（毫秒）。0 表示"从头播/已看完"。
     * 与 aid/cid 不同，这个值只给本地播放器用（本地视频没有服务端历史可读）。
     */
    public long progressMs;
    /**
     * 上次播放时读到的视频总时长（毫秒）。0 表示未知。
     * 存它是为了下次进入时能判断"上次停在距结尾几秒"——只看位置无法知道是看到一半还是快看完了。
     */
    public long durationMs;
    /**
     * 扫盘探测到的本页视频时长（毫秒）。0 表示探测过但失败 / 还没探测。
     *
     * 与上面的 [durationMs] 分工不同：那个是**播放时**才写、且只代表「播到过的那一页」；
     * 这个由缓存列表扫描时用 MediaMetadataRetriever 读出来（见 util/LocalDurationStore），
     * 下载完没点开过的缓存也能有值，多 P 合集每一页各自一份。
     *
     * 单独开字段而不是复用 durationMs：复用会让「未播放的缓存」和「播到一半的进度」
     * 互相覆盖——保存进度时读到的是探测值，续播判断就会以为快看完了。
     */
    public long durationProbedMs;

    public VideoMeta() {
        this.folderName = "";
        this.aid = 0;
        this.cid = 0;
        this.mediaId = 0;
        this.epid = 0;
        this.qn = 0;
        this.title = "";
        this.qnStrList = null;
        this.qnValueList = null;
        this.downloadType = "video";
        this.progressMs = 0;
        this.durationMs = 0;
        this.durationProbedMs = 0;
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("folderName", folderName != null ? folderName : "");
            json.put("aid", aid);
            json.put("cid", cid);
            json.put("mediaId", mediaId);
            json.put("epid", epid);
            json.put("qn", qn);
            json.put("title", title != null ? title : "");
            json.put("downloadType", downloadType != null ? downloadType : "video");
            json.put("progressMs", progressMs);
            json.put("durationMs", durationMs);
            json.put("durationProbedMs", durationProbedMs);

            // 保存画质列表
            if (qnStrList != null) {
                JSONArray strArr = new JSONArray();
                for (String s : qnStrList) strArr.put(s);
                json.put("qnStrList", strArr);
            }
            if (qnValueList != null) {
                JSONArray valArr = new JSONArray();
                for (int v : qnValueList) valArr.put(v);
                json.put("qnValueList", valArr);
            }
        } catch (Exception ignored) {}
        return json;
    }

    public static VideoMeta fromJson(JSONObject json) {
        VideoMeta meta = new VideoMeta();
        try {
            meta.folderName = json.optString("folderName", "");
            meta.aid = json.optLong("aid", 0);
            meta.cid = json.optLong("cid", 0);
            meta.mediaId = json.optLong("mediaId", 0);
            meta.epid = json.optLong("epid", 0);
            meta.qn = json.optInt("qn", 0);
            meta.title = json.optString("title", "");
            meta.downloadType = json.optString("downloadType", "video");
            meta.progressMs = json.optLong("progressMs", 0);
            meta.durationMs = json.optLong("durationMs", 0);
            meta.durationProbedMs = json.optLong("durationProbedMs", 0);

            // 读取画质列表
            if (json.has("qnStrList")) {
                JSONArray strArr = json.getJSONArray("qnStrList");
                meta.qnStrList = new String[strArr.length()];
                for (int i = 0; i < strArr.length(); i++) {
                    meta.qnStrList[i] = strArr.optString(i);
                }
            }
            if (json.has("qnValueList")) {
                JSONArray valArr = json.getJSONArray("qnValueList");
                meta.qnValueList = new int[valArr.length()];
                for (int i = 0; i < valArr.length(); i++) {
                    meta.qnValueList[i] = valArr.optInt(i);
                }
            }
        } catch (Exception ignored) {}
        return meta;
    }
}
