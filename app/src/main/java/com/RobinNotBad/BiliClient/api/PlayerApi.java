package com.RobinNotBad.BiliClient.api;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.content.FileProvider;

import com.RobinNotBad.BiliClient.BiliTerminal;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity;
import com.RobinNotBad.BiliClient.activity.settings.SettingPlayerChooseActivity;
import com.RobinNotBad.BiliClient.activity.video.JumpToPlayerActivity;
import com.RobinNotBad.BiliClient.model.BgmInfo;
import com.RobinNotBad.BiliClient.model.DashAudioStream;
import com.RobinNotBad.BiliClient.model.DashData;
import com.RobinNotBad.BiliClient.model.DashVideoStream;
import com.RobinNotBad.BiliClient.model.DownloadSegment;
import com.RobinNotBad.BiliClient.model.HighEnergyData;
import com.RobinNotBad.BiliClient.model.PlayerData;
import com.RobinNotBad.BiliClient.model.Subtitle;
import com.RobinNotBad.BiliClient.model.SubtitleLink;
import com.RobinNotBad.BiliClient.model.VideoInfo;
import com.RobinNotBad.BiliClient.player.BangumiProgressStore;
import com.RobinNotBad.BiliClient.player.DashRoutingPolicy;
import com.RobinNotBad.BiliClient.player.MultiPageProgress;
import com.RobinNotBad.BiliClient.player.MultiPageProgressCodec;
import com.RobinNotBad.BiliClient.player.MultiPageProgressStore;
import com.RobinNotBad.BiliClient.player.LocalResumeSource;
import com.RobinNotBad.BiliClient.player.PgcResumePolicy;
import com.RobinNotBad.BiliClient.player.PlaySession;
import com.RobinNotBad.BiliClient.player.PlaySessionStore;
import com.RobinNotBad.BiliClient.player.PlayUrlFallbackPolicy;
import com.RobinNotBad.BiliClient.player.ResumeEligibility;
import com.RobinNotBad.BiliClient.player.SilentPlayPolicy;
import com.RobinNotBad.BiliClient.service.DownloadService;
import com.RobinNotBad.BiliClient.service.download.DownloadUrlCandidates;
import com.RobinNotBad.BiliClient.service.download.DownloadAudioSelection;
import com.RobinNotBad.BiliClient.util.CenterThreadPool;
import com.RobinNotBad.BiliClient.util.FileUtil;
import com.RobinNotBad.BiliClient.util.LocalFileProvider;
import com.RobinNotBad.BiliClient.util.Logu;
import com.RobinNotBad.BiliClient.util.MsgUtil;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.OptionalFeatures;
import com.RobinNotBad.BiliClient.util.PageOrderStore;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import com.RobinNotBad.BiliClient.util.ToolsUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PlayerApi {
    //续播进度的合理上限（24h）：超过它一定是脏数据/单位错误，宁可从头播也不能跳到离谱位置
    private static final long MAX_PROGRESS_MS = 24L * 60 * 60 * 1000;

    public static void startGettingUrl(PlayerData playerData) {
        Context context = BiliTerminal.context;

        Intent intent = new Intent()
                .setClass(context, JumpToPlayerActivity.class)
                .putExtra("data", playerData)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        // 「从指定位置起播」（AI 总结的章节跳转）：直接写 playerData.progress 没用——取流时
        // getVideo/getBangumi 会用服务端 last_play_time 覆盖它（见 JumpToPlayerActivity#requestVideo）。
        // 这里改走中转页已有的 resume_progress_ms 通道：它取流之后再补回 progress，
        // 其它入口不带这个值（seekToMs=0）时行为完全不变。
        if (playerData != null && playerData.seekToMs > 0) {
            intent.putExtra(JumpToPlayerActivity.EXTRA_RESUME_PROGRESS_MS, playerData.seekToMs);
        }
        context.startActivity(intent);
    }

    public static void startDownloading(VideoInfo videoInfo, int page, int qn) {
        if (SharedPreferencesUtil.getBoolean("dev_download_old", false)) {
            Context context = BiliTerminal.context;

            Intent intent = new Intent(context, JumpToPlayerActivity.class)
                    .putExtra("data", videoInfo.toPlayerData(page))
                    .putExtra("download", (videoInfo.pagenames.size() == 1 ? 1 : 2)) // 1：单页 2：分页
                    .putExtra("cover", videoInfo.cover)
                    .putExtra("parent_title", videoInfo.title)
                    .putExtra("qn", qn)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return;
        }

        if (videoInfo.cids.size() == 1)
            DownloadService.startDownload(videoInfo.title,
                    videoInfo.aid, videoInfo.cids.get(0),
                    videoInfo.cover,
                    qn, "video", "");
        else {
            // 反馈 #98：多P/合集下载落盘后缓存页按 listFiles() 顺序排，和 UP 主发布的顺序对不上。
            // 入队时把服务端下发的 pagenames（合集顺序）记到合集的 .page_order.json，扫描时按它排。
            CenterThreadPool.run(() -> PageOrderStore.remember(videoInfo.title, videoInfo.pagenames, videoInfo.aid, videoInfo.cids));
            DownloadService.startDownload(videoInfo.title, videoInfo.pagenames.get(page),
                    videoInfo.aid, videoInfo.cids.get(page),
                    videoInfo.cover,
                    qn, "video", "");
        }
    }

    /**
     * 开始仅音频下载
     *
     * @param videoInfo 视频信息
     * @param page      页码
     * @param qn        清晰度
     * @param audioUrl  音频流URL
     */
    public static void startDownloadingAudioOnly(VideoInfo videoInfo, int page, int qn, String audioUrl) {
        enqueueAudioOnly(videoInfo, page, qn, audioUrl, audioUrl);
    }

    /** 保存的是选中音轨的身份；签名地址只供本次入口使用，队列执行时重新取同轨的主备线路。 */
    public static void startDownloadingSelectedAudio(VideoInfo videoInfo, int page, int qn, PlayerData selection) {
        String track = DownloadAudioSelection.reference(selection.dashData == null ? null : selection.dashData.getBestAudioStream());
        enqueueAudioOnly(videoInfo, page, qn, selection.audioUrl, track);
    }

    private static void enqueueAudioOnly(VideoInfo videoInfo, int page, int qn, String audioUrl, String reference) {
        if (videoInfo.cids.size() == 1)
            DownloadService.startDownload(videoInfo.title,
                    videoInfo.aid, videoInfo.cids.get(0),
                    videoInfo.cover,
                    qn, "audio_only", audioUrl, reference);
        else {
            // 同 startDownloading：仅音频下载也是按页落盘，页顺序同样要记下来（反馈 #98）
            CenterThreadPool.run(() -> PageOrderStore.remember(videoInfo.title, videoInfo.pagenames, videoInfo.aid, videoInfo.cids));
            DownloadService.startDownload(videoInfo.title, videoInfo.pagenames.get(page),
                    videoInfo.aid, videoInfo.cids.get(page),
                    videoInfo.cover,
                    qn, "audio_only", reference);
        }
    }

    /**
     * 记下这次取流拿到的候选线路（主线路 + playurl 的 `backup_url`），供下载器换线重试。
     *
     * <p>为什么需要它：upos 的某条 CDN 线会在下载途中把连接掐断——服务端声明的
     * `Content-Length` 还没传完就 EOF，OkHttp 报 `unexpected end of stream`。反馈 #136
     * （26.11.09，OPPO OW20W2）的日志里，分片下载与整文件下载两条链路都失败在同一偏移处，
     * 说明不是偶发抖动而是这条线路/节点的问题；重试次数用尽后任务变 error，用户再点下载
     * 走的还是同一条线，于是「一旦下载出错就再也下不动」。按这里的顺序换线即可绕开。
     *
     * <p>播放器不消费这份列表（它有自己的失败重连），所以只在成功取到地址后记一次。
     */
    private static void rememberUrlCandidates(PlayerData playerData, String videoPrimary,
                                              List<String> videoBackups,
                                              String audioPrimary, List<String> audioBackups) {
        playerData.videoUrlCandidates = new ArrayList<>(
                DownloadUrlCandidates.of(videoPrimary, videoBackups));
        playerData.audioUrlCandidates = new ArrayList<>(
                DownloadUrlCandidates.of(audioPrimary, audioBackups));
    }

    /** durl 单段里的 `backup_url`：老接口的合一 MP4 也可能带备用线路，同样交给下载器重试用。 */
    private static List<String> readDurlBackups(JSONObject durlPart) {
        List<String> backups = new ArrayList<>();
        if (durlPart == null) return backups;
        JSONArray array = durlPart.optJSONArray("backup_url");
        if (array == null) return backups;
        for (int i = 0; i < array.length(); i++) {
            String url = array.optString(i);
            if (url != null && !url.isEmpty()) backups.add(url);
        }
        return backups;
    }

    /**
     * 把 playurl 的 `durl` 数组解析成**完整分段清单**（反馈 #87/#90）。
     *
     * <p>为什么要有这一步：老接口（`fnval=1`，720P 及以下的合一 MP4/flv）在文件较大时会把
     * 同一份文件切成多段，`durl` 里每段一个地址。以前下载链路只取 `durl.getJSONObject(0)`，
     * 于是服务端给几段就只下第一段，落盘是一个能打开、但只有开头的残片。
     *
     * <p>顺序以**数组下标**为准（`order` 重排成 0..n-1 连续），拼接顺序就是它；
     * 段内没有 `url` 的项直接跳过（跳过之后 order 仍然连续，不留空洞）。
     * `size` / `length` 缺失时记 -1 = 未知，不要当成 0。
     *
     * <p>纯函数：只读 JSON，不碰网络也不碰 Android，可直接单测。
     */
    public static List<DownloadSegment> parseDurlSegments(JSONArray durl) {
        List<DownloadSegment> segments = new ArrayList<>();
        if (durl == null) return segments;
        for (int i = 0; i < durl.length(); i++) {
            JSONObject part = durl.optJSONObject(i);
            if (part == null) continue;
            String url = part.optString("url");
            if (url == null || url.isEmpty()) continue;
            DownloadSegment segment = new DownloadSegment();
            segment.order = segments.size();
            segment.url = url;
            segment.backupUrls = new ArrayList<>(readDurlBackups(part));
            segment.sizeBytes = part.optLong("size", -1L);
            segment.lengthMs = part.optLong("length", -1L);
            segments.add(segment);
        }
        return segments;
    }

    /** 在线点播只请求轨道。清晰度菜单和续播进度由独立的合流请求提供。 */
    public static DashData getNativeVodDash(PlayerData playerData) throws JSONException, IOException {
        boolean pgc = playerData.isBangumi() || playerData.epid > 0;
        JSONObject response = pgc ? requestBangumiDashBody(playerData, false) : requestVideoDashData(playerData);
        return parseNativeVodDash(response, pgc);
    }

    static DashData parseNativeVodDash(JSONObject response, boolean pgc) throws JSONException {
        if (response == null) return null;
        JSONObject dash = pgc ? PlayUrlFallbackPolicy.bangumiDashJson(response) : response.optJSONObject("dash");
        return dash == null ? null : DashData.fromJson(dash);
    }

    private static JSONObject requestVideoDashData(PlayerData playerData) throws JSONException, IOException {
        String query = "?avid=" + playerData.aid
                + "&cid=" + playerData.cid
                + "&qn=" + playerData.qn
                + "&fnval=4048&fnver=0" // 4048: DASH|HDR|4K|杜比全景声|杜比视界|8K|AV1
                + "&platform=pc"
                + "&fourk=1"
                + "&voice_balance=1"
                + "&gaia_source=pre-load"
                + "&isGaiaAvoided=true";
        return requestVideoPlayData(query, true);
    }

    private static JSONObject requestBangumiDashBody(PlayerData playerData, boolean cache) throws JSONException, IOException {
        int seasonType = playerData.seasonType != 0 ? playerData.seasonType : 1;
        NetWorkUtil.FormData reqData = new NetWorkUtil.FormData()
                .setUrlParam(true)
                .put("aid", playerData.aid)
                .put("cid", playerData.cid)
                .put("fnval", 4048)
                .put("fnver", 0)
                .put("qn", playerData.qn)
                .put("season_type", seasonType)
                .put("fourk", 1)
                .put("session",
                        ToolsUtil.md5(
                                String.valueOf(System.currentTimeMillis() - SystemClock.currentThreadTimeMillis())))
                .put("platform", "pc");
        if (playerData.epid > 0) reqData.put("ep_id", playerData.epid);
        if (playerData.seasonId > 0) reqData.put("season_id", playerData.seasonId);
        return cache ? requestBangumiCacheBody(reqData.toString(), true, playerData)
                : requestBangumiDashPlayData(reqData.toString());
    }

    /** 清晰度列表是可选元数据。番剧优先读 result，缺失时再读 video_info。 */
    static void readQualities(PlayerData playerData, JSONObject meta, JSONObject fallback) {
        JSONArray values = meta == null ? null : meta.optJSONArray("accept_quality");
        if ((values == null || values.length() == 0) && fallback != null) {
            meta = fallback;
            values = fallback.optJSONArray("accept_quality");
        }
        playerData.qnStrList = null;
        playerData.qnValueList = null;
        if (values == null || values.length() == 0) return;

        JSONArray names = meta.optJSONArray("accept_description");
        int[] qualities = new int[values.length()];
        String[] labels = new String[values.length()];
        int count = 0;
        for (int i = 0; i < values.length(); i++) {
            int qn = values.optInt(i);
            if (qn <= 0) continue;
            String label = names == null || names.isNull(i) ? "" : names.optString(i).trim();
            qualities[count] = qn;
            labels[count] = label.isEmpty() ? DashRoutingPolicy.INSTANCE.qnName(qn, 0) : label;
            count++;
        }
        if (count == 0) return;
        playerData.qnStrList = count == labels.length ? labels : Arrays.copyOf(labels, count);
        playerData.qnValueList = count == qualities.length ? qualities : Arrays.copyOf(qualities, count);
    }

    /**
     * 解析视频（DASH格式）
     *
     * @param playerData 传入aid、cid、qn等必要数据
     */
    public static void getVideoDash(PlayerData playerData) throws JSONException, IOException {
        getVideoDash(playerData, false);
    }

    /**
     * 同上，额外决定要不要按「本次请求的 cid」补一次续播进度兜底。
     *
     * <p>当前没有任何调用方传 true（DASH 只用于下载/预取/清晰度选择，不在起播路径上），
     * 保留这个重载只是与 {@link #getVideo(PlayerData, boolean, boolean)} 保持对称。
     *
     * @param resolvePageProgress 见 {@link #resolvePageProgressByCid}
     */
    public static void getVideoDash(PlayerData playerData, boolean resolvePageProgress) throws JSONException, IOException {
        // 番剧/影视与投稿视频是两套 playurl 端点：PGC 必须带 ep_id/season_type 并走 pgc 接口。
        // 26.12.17：之前番剧一律走 x/player 会拿到 -404 空地址，高分辨率直接 -10000。
        if (playerData.isBangumi() || playerData.epid > 0) {
            getBangumiDash(playerData, resolvePageProgress);
            return;
        }
        playerData.danmakuUrl = "https://comment.bilibili.com/" + playerData.cid + ".xml";

        JSONObject data = requestVideoDashData(playerData);

        // 解析DASH数据
        if (data != null && data.has("dash")) {
            JSONObject dashJson = data.getJSONObject("dash");
            playerData.dashData = DashData.fromJson(dashJson);

            // 设置视频URL（选择指定清晰度的视频流）
            DashVideoStream videoStream = playerData.dashData.getVideoStream(playerData.qn);
            if (videoStream != null) {
                playerData.videoUrl = videoStream.baseUrl;
            }

            // 设置音频URL（选择最高质量的音频流）
            DashAudioStream audioStream = playerData.dashData.getBestAudioStream();
            if (audioStream != null) {
                playerData.audioUrl = audioStream.baseUrl;
            }
            rememberUrlCandidates(playerData, playerData.videoUrl,
                    videoStream == null ? null : videoStream.backupUrl,
                    playerData.audioUrl,
                    audioStream == null ? null : audioStream.backupUrl);
        } else {
            getVideo(playerData, true, resolvePageProgress);
            return;
        }

        //last_play_cid/last_play_time 是 aid 级"上次播放"数据：进度只属于 last_play_cid 那一P。
        //请求的 cid 与上次播放的 cid 不一致时（多P视频换P续播）不能把别的P的进度套在本P上，应从 0 开始
        long rawLastPlayCid = data.optLong("last_play_cid", 0);
        long rawLastPlayTime = data.optLong("last_play_time", 0);
        playerData.cidHistory = rawLastPlayCid;
        playerData.progress = adoptLastPlayTime(rawLastPlayCid, playerData.cid, rawLastPlayTime);
        // 「有没有上次观看记录」不能看 progress：上面那行在 last_play_cid != cid 时会把它丢成 0。
        // 多P 视频"续到上次那个P"要的就是这个原值（反馈 #83），判据见 MultiPageResumePolicy。
        playerData.lastPlayTimeMs = Math.max(0L, rawLastPlayTime);

        if (playerData.cidHistory == 0) {
            playerData.cidHistory = playerData.cid;
            playerData.progress = 0;
        }
        Logu.d("history", playerData.progress + "," + playerData.cidHistory);

        if (resolvePageProgress) {
            resolvePageProgressByCid(playerData, data.optLong("timelength", 0), rawLastPlayCid, rawLastPlayTime);
        }

        readQualities(playerData, data, null);
    }

    /**
     * 番剧/影视 DASH 取流（pgc playurl，fnval=4048 才会回 dash）。
     *
     * <p>26.12.17：番剧/电影高分辨率（1080P 及以上）之前只走 fnval=1 的合流接口，
     * 服务端对高清晰度只回试看/空 durl，播放器报 -10000。这里与 [getVideoDash] 对称：
     * 解析 dash → 选视频流 → 选最佳音频 → 记住候选地址；不在这里处理续播进度
     * （番剧进度由心跳与 [getBangumi] 管）。
     *
     * @param playerData 传入 aid、cid、qn；番剧还应有 epid/seasonId/seasonType
     */
    public static void getBangumiDash(PlayerData playerData, boolean resolvePageProgress) throws JSONException, IOException {
        resolveBangumiDash(playerData, false);
    }

    /** 仅缓存入口要求整集授权；线上播放器仍可按服务端允许的范围播放试看。 */
    public static void getCacheDash(PlayerData data) throws JSONException, IOException {
        if (data.isBangumi() || data.epid > 0) resolveBangumiDash(data, true);
        else getVideoDash(data, false);
    }

    private static void resolveBangumiDash(PlayerData playerData, boolean cache) throws JSONException, IOException {
        playerData.danmakuUrl = "https://comment.bilibili.com/" + playerData.cid + ".xml";
        JSONObject body = requestBangumiDashBody(playerData, cache);
        JSONObject dashJson = PlayUrlFallbackPolicy.bangumiDashJson(body);
        if (dashJson == null) {
            String detail = describePlayUrlFailure(body);
            Logu.e("PlayerApi", "番剧 DASH 取流失败：" + detail
                    + "；aid=" + playerData.aid + " cid=" + playerData.cid
                    + " epid=" + playerData.epid + " qn=" + playerData.qn);
            throw playUrlException(body);
        }
        playerData.dashData = DashData.fromJson(dashJson);

        DashVideoStream videoStream = playerData.dashData.getVideoStream(playerData.qn);
        if (videoStream != null) {
            playerData.videoUrl = videoStream.baseUrl;
        }
        DashAudioStream audioStream = playerData.dashData.getBestAudioStream();
        if (audioStream != null) {
            playerData.audioUrl = audioStream.baseUrl;
        }
        rememberUrlCandidates(playerData, playerData.videoUrl,
                videoStream == null ? null : videoStream.backupUrl,
                playerData.audioUrl,
                audioStream == null ? null : audioStream.backupUrl);
        playerData.lastPlayTimeMs = 0;

        readQualities(playerData, body.optJSONObject("result"), PlayUrlFallbackPolicy.bangumiPayload(body));
    }

    /**
     * 番剧 DASH 取流：先试 v2（dash 在 result.video_info），不可用再回退 v1（在 result）。
     * 判据见 PlayUrlFallbackPolicy.classifyBangumiDashBody。
     */
    private static JSONObject requestBangumiDashPlayData(String query) throws JSONException, IOException {
        JSONObject primaryBody = null;
        Exception primaryError = null;
        PlayUrlFallbackPolicy.Failure primaryFailure = null;
        try {
            primaryBody = NetWorkUtil.getJsonForScope(
                    OptionalFeatures.REQUEST_SCOPE_MEDIA, PlayUrlFallbackPolicy.bangumiV2Url(query));
            primaryFailure = PlayUrlFallbackPolicy.classifyBangumiDashBody(primaryBody);
            if (primaryFailure == null) return primaryBody;
        } catch (IOException | JSONException e) {
            primaryError = e;
        }
        Logu.w("PlayerApi", "番剧 DASH v2 取流不可用（"
                + (primaryError != null ? primaryError.getMessage() : String.valueOf(primaryFailure))
                + "），回退 v1");

        try {
            JSONObject legacyBody = NetWorkUtil.getJsonForScope(
                    OptionalFeatures.REQUEST_SCOPE_MEDIA, PlayUrlFallbackPolicy.bangumiV1Url(query));
            PlayUrlFallbackPolicy.Failure legacyFailure =
                    PlayUrlFallbackPolicy.classifyBangumiDashBody(legacyBody);
            if (legacyFailure == null) return legacyBody;
            String detail = describePlayUrlFailure(legacyBody);
            Logu.e("PlayerApi", "番剧 DASH 取流失败：" + detail + "；已尝试 v2 与 v1");
            throw playUrlException(legacyBody);
        } catch (IOException | JSONException e) {
            if (primaryError != null) e.addSuppressed(primaryError);
            throw e;
        }
    }

    /**
     * 尝试以指定清晰度和fnval获取视频URL，用于强制高分辨率下载
     * @param playerData 传入aid、cid、qn等必要数据
     * @param fnval 视频流格式标识（如 16=DASH, 144=DASH+4K）
     * @return 是否成功获取到视频URL
     */
    public static boolean tryGetVideoWithFnval(PlayerData playerData, int fnval) {
        try {
            if (tryGetVideoWithFnvalOnce(playerData, fnval, true)) return true;
        } catch (Exception e) {
            Logu.w("PlayerApi", "高画质 WBI 取流失败，回退旧接口：" + e.getMessage());
        }
        try {
            return tryGetVideoWithFnvalOnce(playerData, fnval, false);
        } catch (Exception e) {
            Logu.e("PlayerApi", "tryGetVideoWithFnval error: " + e.getMessage());
            return false;
        }
    }

    /**
     * [tryGetVideoWithFnval] 的单次尝试：主/回退端点共用同一套解析。
     *
     * @param useWbi true = WBI 端点（需要签名）；false = 旧接口
     */
    private static boolean tryGetVideoWithFnvalOnce(PlayerData playerData, int fnval, boolean useWbi)
            throws JSONException, IOException {
        String query = "?avid=" + playerData.aid
                + "&cid=" + playerData.cid
                + "&qn=" + playerData.qn
                + "&fnval=" + fnval + "&fnver=0"
                + "&platform=pc"
                + "&fourk=1"
                + "&voice_balance=1"
                + "&gaia_source=pre-load"
                + "&isGaiaAvoided=true";

        String url = useWbi
                ? ConfInfoApi.signWBI(PlayUrlFallbackPolicy.videoWbiUrl(query))
                : PlayUrlFallbackPolicy.videoLegacyUrl(query);

        JSONObject body = NetWorkUtil.getJsonForScope(OptionalFeatures.REQUEST_SCOPE_MEDIA, url);
        JSONObject data = body.optJSONObject("data");
        if (data == null) return false;

        // 尝试解析DASH数据
        if (data.has("dash")) {
            JSONObject dashJson = data.getJSONObject("dash");
            playerData.dashData = DashData.fromJson(dashJson);

            DashVideoStream videoStream = playerData.dashData.getVideoStream(playerData.qn);
            if (videoStream != null) {
                playerData.videoUrl = videoStream.baseUrl;
            }

            DashAudioStream audioStream = playerData.dashData.getBestAudioStream();
            if (audioStream != null) {
                playerData.audioUrl = audioStream.baseUrl;
            }
            rememberUrlCandidates(playerData, playerData.videoUrl,
                    videoStream == null ? null : videoStream.backupUrl,
                    playerData.audioUrl,
                    audioStream == null ? null : audioStream.backupUrl);

            if (playerData.videoUrl != null && !playerData.videoUrl.isEmpty()) {
                return true;
            }
        }

        // 回退：尝试MP4格式
        List<DownloadSegment> segments = parseDurlSegments(data.optJSONArray("durl"));
        if (!segments.isEmpty()) {
            DownloadSegment videoUrlObj = segments.get(0);
            // 完整清单交给下载器（#87/#90）：多段 durl 只下第一段就是残片
            playerData.videoSegments = new ArrayList<>(segments);
            playerData.videoUrl = videoUrlObj.url;
            playerData.videoUrlCandidates = new ArrayList<>(
                    DownloadUrlCandidates.of(playerData.videoUrl, videoUrlObj.backupUrls));
            if (playerData.videoUrl != null && !playerData.videoUrl.isEmpty()) {
                return true;
            }
        }

        return false;
    }

    /**
     * 解析视频
     *
     * @param playerData 传入aid、cid、qn等必要数据，可以使用VideoInfo.toPlayerData
     * @param download   是否下载
     */
    public static void getVideo(PlayerData playerData, boolean download) throws JSONException, IOException {
        getVideo(playerData, download, false);
    }

    /**
     * 同上，额外决定要不要按「本次请求的 cid」补一次续播进度兜底（多P 投稿专用）。
     *
     * <p>只有真正起播的入口（JumpToPlayerActivity）传 true；详情页预取、下载、清晰度选择
     * 一律走两参版本，不给这些路径新增任何请求。
     *
     * @param resolvePageProgress 见 {@link #resolvePageProgressByCid}
     */
    public static void getVideo(PlayerData playerData, boolean download, boolean resolvePageProgress) throws JSONException, IOException {
        getVideo(playerData, download, resolvePageProgress, playerData.qn);
    }

    /** 投稿和番剧共用实际可取的合流档位，保留独立的 DASH 请求档位。 */
    public static void getNativeVod(PlayerData playerData, boolean resolvePageProgress) throws JSONException, IOException {
        int muxedQn = DashRoutingPolicy.muxedRequestQn(playerData.qn);
        if (playerData.isBangumi() || playerData.epid > 0) getBangumi(playerData, false, muxedQn);
        else getVideo(playerData, false, resolvePageProgress, muxedQn);
    }

    public static void getNativeVodForPlayback(PlayerData data, boolean progress) throws JSONException, IOException {
        try {
            getNativeVod(data, progress);
            if (!data.incompleteMuxed) return;
        } catch (NoPlayUrlException e) {
            // 只有响应没有合流时才改取官方双轨；风控、付费、地域与其它非零业务错误原样上抛。
            if (e.code != 0) throw e;
        }
        if (!com.RobinNotBad.BiliClient.player.DashSettings.INSTANCE.enabled()) {
            data.timeStamp = 0;
            throw new NoPlayUrlException("没有可播放的完整合流视频");
        }
        data.videoUrl = DashRoutingPolicy.DASH_ONLY_SOURCE;
        data.servedMuxedQn = 0;
        data.videoUrlCandidates = new ArrayList<>();
        // 不完整合流已写入的 timeStamp 必须清零，防止关闭 DASH 或下载复读时 10 分钟内误命中占位地址。
        data.timeStamp = 0;
    }

    private static void getVideo(PlayerData playerData, boolean download, boolean resolvePageProgress, int muxedQn)
            throws JSONException, IOException {
        // 如果上一次获取在十分钟内就无需再次获取了
        if (System.currentTimeMillis() - playerData.timeStamp < 600000)
            return;

        playerData.danmakuUrl = "https://comment.bilibili.com/" + playerData.cid + ".xml";

        boolean html5 = !download && SharedPreferencesUtil.getString(SettingsKeys.PLAYER, "").equals("mtvPlayer");
        // html5方式现在已经仅对小电视播放器保留了

        String query = "?avid=" + playerData.aid
                + "&cid=" + playerData.cid
                + (html5 ? "&high_quality=1" : "")
                + "&qn=" + muxedQn
                + "&fnval=1&fnver=0"
                + "&platform=" + (html5 ? "html5" : "pc")
                + "&voice_balance=1"
                + "&gaia_source=pre-load"
                + "&isGaiaAvoided=true";

        // WBI 失败/只回非 durl 时自动回退旧接口，两次都失败才把可读原因抛给调用方。
        JSONObject data = requestVideoPlayData(query, false);
        JSONArray durl = data == null ? null : data.optJSONArray("durl");
        if (durl == null || durl.length() == 0) {
            // 反馈 #80：部分稿件（付费/充电专属、地区限制、需要登录、互动视频走错接口……）
            // 的 playurl 不带 durl，或者干脆把错误码放在 data 里。原来直接
            // data.getJSONArray("durl") 会抛 JSONException("No value for durl")，
            // 而详情页的取流预取（VideoInfoFragment）会把它原样弹给用户。
            String detail = "无法获取播放地址（播放接口未返回可用的 durl，该视频可能为付费/充电专属、地区限制或需要登录）";
            Logu.e("PlayerApi", "取播放地址失败：" + detail
                    + "；aid=" + playerData.aid + " cid=" + playerData.cid
                    + " dataKeys=" + (data == null ? "null" : data.names().toString()));
            throw new NoPlayUrlException(detail);
        }
        // #87/#90：老接口会把一份较大的文件切成多段 durl，以前只取第 0 段，于是下载落盘的是残片。
        // 这里把完整清单挂到 playerData 上，下载器按清单逐段下再拼接；播放器仍用第 0 段起播。
        List<DownloadSegment> segments = parseDurlSegments(durl);
        if (segments.isEmpty()) {
            throw new NoPlayUrlException("无法获取播放地址（该视频可能为付费/充电专属、地区限制或需要登录）");
        }
        DownloadSegment firstDurl = segments.get(0);
        playerData.videoSegments = new ArrayList<>(segments);
        playerData.videoUrl = firstDurl.url;
        if (playerData.videoUrl == null || playerData.videoUrl.isEmpty()) {
            throw new NoPlayUrlException("无法获取播放地址（该视频可能为付费/充电专属、地区限制或需要登录）");
        }
        playerData.videoUrlCandidates = new ArrayList<>(
                DownloadUrlCandidates.of(playerData.videoUrl, firstDurl.backupUrls));
        // data.quality 才是服务端实际给出的档位（请求 1080P、稿件最高 720P 时这里会是 64）。
        playerData.servedMuxedQn = data.optInt("quality", 0);
        playerData.incompleteMuxed = !DashRoutingPolicy.completeMuxed(
                data.optString("format", ""), durl.length(), playerData.videoUrl);
        // 只有成功拿到地址才记缓存时间：失败请求若也写时间戳，10 分钟内重试会被直接跳过，
        // 弱网/WBI 风控的偶发失败就变成「这个视频十分钟都打不开」。
        playerData.timeStamp = System.currentTimeMillis();
        //last_play_cid/last_play_time 是 aid 级"上次播放"数据：进度只属于 last_play_cid 那一P。
        //请求的 cid 与上次播放的 cid 不一致时（多P视频换P续播）不能把别的P的进度套在本P上，应从 0 开始
        long rawLastPlayCid = data.optLong("last_play_cid", 0);
        long rawLastPlayTime = data.optLong("last_play_time", 0);
        playerData.cidHistory = rawLastPlayCid;
        playerData.progress = adoptLastPlayTime(rawLastPlayCid, playerData.cid, rawLastPlayTime);
        // 「有没有上次观看记录」不能看 progress：上面那行在 last_play_cid != cid 时会把它丢成 0。
        // 多P 视频"续到上次那个P"要的就是这个原值（反馈 #83），判据见 MultiPageResumePolicy。
        playerData.lastPlayTimeMs = Math.max(0L, rawLastPlayTime);

        if (playerData.cidHistory == 0) {
            playerData.cidHistory = playerData.cid;
            playerData.progress = 0;
        }
        Logu.d("history", playerData.progress + "," + playerData.cidHistory);

        // 只在起播路径补兜底：详情页预取 / 下载取流都不传 true，否则每次打开多P 详情页都要多打一串请求
        if (resolvePageProgress) {
            resolvePageProgressByCid(playerData, data.optLong("timelength", 0), rawLastPlayCid, rawLastPlayTime);
        }

        readQualities(playerData, data, null);
    }

    /**
     * 解析番剧，和普通视频的api不一样
     *
     * @param playerData 传入aid、cid、qn等必要数据
     */
    public static void getBangumi(PlayerData playerData) throws JSONException, IOException {
        getBangumi(playerData, false);
    }

    /** 缓存前只查媒体分段，不查播放进度或观看记录。 */
    public static List<DownloadSegment> getBangumiCacheSegments(PlayerData playerData) throws JSONException, IOException {
        getBangumi(playerData, true);
        return playerData.videoSegments;
    }

    private static JSONObject requestBangumiCacheBody(String query, boolean dash, PlayerData data)
            throws IOException, JSONException {
        return BangumiCacheRequest.read(query, dash, data.epid, data.cid, data.qn,
                url -> NetWorkUtil.getJsonForScope(OptionalFeatures.REQUEST_SCOPE_MEDIA, url));
    }

    private static void getBangumi(PlayerData playerData, boolean segmentsOnly) throws JSONException, IOException {
        getBangumi(playerData, segmentsOnly, playerData.qn);
    }

    private static void getBangumi(PlayerData playerData, boolean segmentsOnly, int muxedQn) throws JSONException, IOException {
        // season_type 不能写死 1：番剧=1、电影=2、国创/电视剧/综艺/纪录片各有自己的值，
        // 传错时服务端可能直接不返回 v2 的 play_view_business_info（于是「本集进度」整段缺失，
        // 续播只能退回季级的 last_play_time）。调用方没带季类型时才回落到 1。
        int seasonType = playerData.seasonType != 0 ? playerData.seasonType : 1;
        NetWorkUtil.FormData reqData = new NetWorkUtil.FormData()
                .setUrlParam(true)
                .put("aid", playerData.aid)
                .put("cid", playerData.cid)
                .put("fnval", 1)
                .put("fnvar", 0)
                .put("qn", muxedQn)
                .put("season_type", seasonType)
                .put("session",
                        ToolsUtil.md5(
                                String.valueOf(System.currentTimeMillis() - SystemClock.currentThreadTimeMillis())))
                .put("platform", "pc");
        // ep_id / season_id 只在番剧/影视里有值：带上它们，服务端才会按「这一集」回
        // play_view_business_info.user_status.watch_progress（本集进度），而不是只给季级数据。
        if (playerData.epid > 0) reqData.put("ep_id", playerData.epid);
        if (playerData.seasonId > 0) reqData.put("season_id", playerData.seasonId);

        // 先试 v2（播放数据在 result.video_info），不可用再回退 v1（播放数据在 result）。
        // 回退判据见 PlayUrlFallbackPolicy 的 classifyBangumiBody。
        JSONObject body = segmentsOnly ? requestBangumiCacheBody(reqData.toString(), false, playerData)
                : requestBangumiPlayData(reqData.toString());
        if (Logu.LOGV_ENABLED) Logu.v(body.toString());

        // v2 的播放数据在 result.video_info，v1 在 result 本身；统一由策略类取出。
        JSONObject data = PlayUrlFallbackPolicy.bangumiPayload(body);
        JSONArray durl = data == null ? null : data.optJSONArray("durl");
        if (durl == null || durl.length() == 0) {
            // 同 getVideo：番剧/影视的 pgc 取流也可能只回错误码而没有 durl
            // （未登录、地区限制、大会员专享）。给一句能看懂的话，别把 org.json 的异常弹给用户。
            String detail = describePlayUrlFailure(body);
            Logu.e("PlayerApi", "番剧取播放地址失败：" + detail
                    + "；aid=" + playerData.aid + " cid=" + playerData.cid
                    + " dataKeys=" + (data == null ? "null" : data.names().toString()));
            throw playUrlException(body);
        }
        // 番剧的 durl 同样可能分多段（#87/#90），清单完整交出去，下载器才能拼成整片
        List<DownloadSegment> bangumiSegments = parseDurlSegments(durl);
        if (bangumiSegments.isEmpty()) {
            throw new NoPlayUrlException("无法获取播放地址（该番剧可能为大会员专享、地区限制或需要登录）");
        }
        DownloadSegment firstBangumiDurl = bangumiSegments.get(0);
        playerData.videoSegments = new ArrayList<>(bangumiSegments);
        playerData.videoUrl = firstBangumiDurl.url;
        if (playerData.videoUrl == null || playerData.videoUrl.isEmpty()) {
            throw new NoPlayUrlException("无法获取播放地址（该番剧可能为大会员专享、地区限制或需要登录）");
        }
        playerData.videoUrlCandidates = new ArrayList<>(
                DownloadUrlCandidates.of(playerData.videoUrl, firstBangumiDurl.backupUrls));
        // 同 getVideo：记录实际返回档位，播放器据此决定合流 MP4 还是 DASH。
        playerData.servedMuxedQn = data.optInt("quality", 0);
        playerData.incompleteMuxed = !DashRoutingPolicy.completeMuxed(
                data.optString("format", ""), durl.length(), playerData.videoUrl);

        playerData.danmakuUrl = "https://comment.bilibili.com/" + playerData.cid + ".xml";
        if (segmentsOnly) {
            readQualities(playerData, body.optJSONObject("result"), data);
            return;
        }

        //番剧取流接口(pgc/player/web/playurl)的 result 不返回 last_play_*，续播进度必须单独查询，
        //否则 playerData.progress 一直是 0 —— 这正是"番剧每次进去都从头播"的原因
        playerData.cidHistory = playerData.cid;
        // 番剧不走「续到上次那个分P」的判据（那是分P 维度，番剧是季/集维度，由 PGC 心跳负责），
        // 这里显式置 0，避免调用方复用一个带脏值的 PlayerData。
        playerData.lastPlayTimeMs = 0;
        // 本集自己的进度：只有 v2 响应的 result.play_view_business_info.user_status.watch_progress
        // 里才有（老 v1 的 result 完全没有这些字段），判据与常量口径见 PgcResumePolicy。
        long timelength = data.optLong("timelength", 0);
        PgcResumePolicy.WatchProgress watchProgress = PgcResumePolicy.extractWatchProgress(body);
        // 这条进度必须属于本次请求的这一集：切集时 aid 不变、cid 变，上游若把隔壁那集的进度
        // 塞进来，直接采用就成了「点第 5 集从第 3 集的位置开始播」。判据在 PgcResumePolicy。
        long responseCid = PgcResumePolicy.episodeCid(body);
        if (watchProgress != null && !PgcResumePolicy.cidMatches(responseCid, playerData.cid)) {
            Logu.w("history-last", "watch_progress 属于 cid=" + responseCid
                    + "，与本次 cid=" + playerData.cid + " 不符，已丢弃");
            watchProgress = null;
        }
        PgcResumePolicy.Choice episodeChoice = watchProgress == null ? null
                : PgcResumePolicy.select(
                        watchProgress.getCurrentMs(),
                        watchProgress.getLastEpid(),
                        watchProgress.getLastTimeMs(),
                        playerData.epid,
                        timelength);
        long serverEpisodeMs = episodeChoice == null ? 0L : episodeChoice.getMs();
        if (episodeChoice != null && episodeChoice.getOverDurationDiscarded()) {
            Logu.w("history-last", "服务端按集进度超过总时长已丢弃："
                    + watchProgress.getCurrentMs() + " / " + timelength);
        }
        if (episodeChoice != null && episodeChoice.getSource() != null) {
            Logu.d("history-last", "本集进度来源=" + episodeChoice.getSource() + " → " + serverEpisodeMs + "ms");
        }

        // 取数顺序（服务端为准，本地兜底）：
        //   ① v2 的 watch_progress（本集真值）→ ② 季级 last_play_time（last_play_cid 配对才采纳）
        //   → ③ 观看记录列表扫描 → ④ 调用方传入值 → ⑤ 本地 epid 记录（只有前几步都没有时才用）
        long lastProgress = serverEpisodeMs;
        if (lastProgress <= 0) lastProgress = getLastPlayProgress(playerData.aid, playerData.cid);
        if (lastProgress <= 0) {
            //WBI 接口(密钥/风控/未登录)取不到时兜底走观看记录列表，否则续播会永远从 0 开始。
            //带上 epid 一起校验：观看记录里的 oid 只是剧集 avid，光按 aid 匹配会把别的集的进度套过来。
            //但「服务端确认本集没有记录」时不必再扫一遍：多集共享 aid 的番剧切集后 current 会被清零，
            //这时扫出来的记录属于别的集。
            boolean serverSaysNoRecord = PgcResumePolicy.serverConfirmsNoRecord(
                    watchProgress == null ? 0L : watchProgress.getCurrentMs(),
                    watchProgress == null ? 0L : watchProgress.getLastEpid(),
                    playerData.epid);
            if (!serverSaysNoRecord) {
                lastProgress = HistoryApi.findProgressMsByAid(playerData.aid, playerData.epid);
                if (lastProgress > 0) Logu.w("history-last", "服务端进度不可用，使用观看记录兜底: " + lastProgress + "ms");
            } else {
                Logu.d("history-last", "服务端确认本集无记录，跳过观看记录扫描, epid=" + playerData.epid);
            }
        }

        // 本地按 epid 记的一份只做兜底（服务端读不到时才用）：
        // resumePositionMs：>0 续播位置，-1 表示这一集已看完。合并判据在 PgcResumePolicy.resolve。
        long localEpidProgress = BangumiProgressStore.resumePositionMs(playerData.epid);
        long chosenProgress = PgcResumePolicy.resolve(
                normalizeProgress(lastProgress, timelength),
                Math.max(0L, localEpidProgress),
                localEpidProgress < 0,
                Math.max(0, playerData.progress),
                timelength);
        playerData.progress = (int) chosenProgress;
        Logu.d("history-last", "续播位置=" + chosenProgress + "ms（服务端本集=" + serverEpisodeMs
                + " 季级/兜底=" + lastProgress + " 本地=" + localEpidProgress
                + " 时长=" + timelength + " epid=" + playerData.epid + "）");

        readQualities(playerData, body.optJSONObject("result"), data);
    }

    /**
     * 视频取流：先打 WBI 端点，失败再回退旧端点（旧端点不需要签名）。
     *
     * 回退判据见 {@link PlayUrlFallbackPolicy}；请求头始终是 {@link NetWorkUtil#webHeaders}，
     * **不改变 Cookie/Referer 的发放规则**——流地址本身的防盗链由播放侧
     * {@link com.RobinNotBad.BiliClient.player.PlayerRequestPolicy} 负责。
     *
     * @param query       以 `?` 开头的 playurl 查询串
     * @param requireDash true = 要 DASH（1080P 及以上）；false = 要 durl 合一 MP4
     * @return 可用响应的 `data`；仅当「两次都只回了 durl 而调用方要 DASH」时返回 null（调用方降级到合一 MP4）
     */
    private static JSONObject requestVideoPlayData(String query, boolean requireDash)
            throws JSONException, IOException {
        JSONObject primaryBody = null;
        Exception primaryError = null;
        PlayUrlFallbackPolicy.Failure primaryFailure = null;
        try {
            String primaryUrl = ConfInfoApi.signWBI(PlayUrlFallbackPolicy.videoWbiUrl(query));
            primaryBody = NetWorkUtil.getJsonForScope(OptionalFeatures.REQUEST_SCOPE_MEDIA, primaryUrl);
            primaryFailure = PlayUrlFallbackPolicy.classifyVideoBody(primaryBody, requireDash);
            if (primaryFailure == null) return PlayUrlFallbackPolicy.videoData(primaryBody);
        } catch (IOException | JSONException e) {
            primaryError = e;
        }

        // 主端点只回 durl 时仍有救：旧接口有时能给出 DASH，所以先回退；两次都只给 durl 才降级。
        boolean primaryHadDurl = primaryBody != null
                && PlayUrlFallbackPolicy.classifyVideoBody(primaryBody, false) == null;
        Logu.w("PlayerApi", "视频 WBI 取流不可用（"
                + (primaryError != null ? primaryError.getMessage() : String.valueOf(primaryFailure))
                + "），回退旧接口");

        try {
            JSONObject legacyBody = NetWorkUtil.getJsonForScope(
                    OptionalFeatures.REQUEST_SCOPE_MEDIA, PlayUrlFallbackPolicy.videoLegacyUrl(query));
            PlayUrlFallbackPolicy.Failure legacyFailure =
                    PlayUrlFallbackPolicy.classifyVideoBody(legacyBody, requireDash);
            if (legacyFailure == null) return PlayUrlFallbackPolicy.videoData(legacyBody);
            if (legacyFailure == PlayUrlFallbackPolicy.Failure.NO_DASH) {
                // 旧接口也只给 durl：调用方降级到合一 MP4（与加入回退前的行为一致）
                return null;
            }
            String detail = describePlayUrlFailure(legacyBody);
            Logu.e("PlayerApi", "取播放地址失败：" + detail + "；aid 已尝试 WBI 与旧接口");
            throw playUrlException(legacyBody);
        } catch (IOException | JSONException e) {
            if (primaryError != null) e.addSuppressed(primaryError);
            // 旧接口网络失败但主接口已经拿到 durl 时，宁可降级也不要让整次播放失败
            if (primaryHadDurl && requireDash) return null;
            throw e;
        }
    }

    /**
     * 番剧取流：先试 v2（播放数据在 `result.video_info`），不可用再回退 v1（`result`）。
     *
     * v2 是新端点，个别地区/账号会回 -404 或空 durl；此时继续用 v1，
     * 而不是把「接口改版」变成用户看到的「这集放不了」。
     */
    private static JSONObject requestBangumiPlayData(String query) throws JSONException, IOException {
        JSONObject primaryBody = null;
        Exception primaryError = null;
        PlayUrlFallbackPolicy.Failure primaryFailure = null;
        try {
            primaryBody = NetWorkUtil.getJsonForScope(
                    OptionalFeatures.REQUEST_SCOPE_MEDIA, PlayUrlFallbackPolicy.bangumiV2Url(query));
            primaryFailure = PlayUrlFallbackPolicy.classifyBangumiBody(primaryBody);
            if (primaryFailure == null) return primaryBody;
        } catch (IOException | JSONException e) {
            primaryError = e;
        }
        Logu.w("PlayerApi", "番剧 v2 取流不可用（"
                + (primaryError != null ? primaryError.getMessage() : String.valueOf(primaryFailure))
                + "），回退 v1");

        try {
            JSONObject legacyBody = NetWorkUtil.getJsonForScope(
                    OptionalFeatures.REQUEST_SCOPE_MEDIA, PlayUrlFallbackPolicy.bangumiV1Url(query));
            PlayUrlFallbackPolicy.Failure legacyFailure =
                    PlayUrlFallbackPolicy.classifyBangumiBody(legacyBody);
            if (legacyFailure == null) return legacyBody;
            String detail = describePlayUrlFailure(legacyBody);
            Logu.e("PlayerApi", "番剧取播放地址失败：" + detail + "；已尝试 v2 与 v1");
            throw playUrlException(legacyBody);
        } catch (IOException | JSONException e) {
            if (primaryError != null) e.addSuppressed(primaryError);
            throw e;
        }
    }

    /**
     * 查询某个稿件/剧集的"上次播放进度"（毫秒）。
     *
     * 为什么番剧要单独查：pgc/player/web/playurl 的 result 不返回 last_play_*，
     * 沿用投稿视频那套读法只会永远得到 0。
     * 这是"锦上添花"的查询，任何异常都退化为 0，由调用方再用观看记录兜底。
     */
    public static long getLastPlayProgress(long aid, long cid) {
        try {
            String url = "https://api.bilibili.com/x/player/wbi/v2?aid=" + aid + "&cid=" + cid;
            url = ConfInfoApi.signWBI(url);
            JSONObject body = NetWorkUtil.getJson(url, NetWorkUtil.webHeaders);
            JSONObject data = body.optJSONObject("data");
            if (data == null) return 0;
            long lastPlayTime = data.optLong("last_play_time", 0);
            if (lastPlayTime <= 0) return 0;
            //last_play_time 与 last_play_cid 是一对：番剧按"季"维护这份记录，last_play_cid 才代表
            //它属于哪一集。请求的 cid 与它不一致时必须丢弃，否则"看着这一集点开另一集"会从上一集的
            //位置开始播（远端 v1.2.0fix 修的就是这个）。取不到该字段(0)时也按"不属于这一集"处理，
            //由调用方回落到观看记录兜底——宁可查一次列表，也不能给一个错的续播位置
            long lastPlayCid = data.optLong("last_play_cid", 0);
            if (lastPlayCid != cid) {
                Logu.w("history-last", "aid=" + aid + " 丢弃跨集的 last_play_time=" + lastPlayTime
                        + "ms（last_play_cid=" + lastPlayCid + " 请求 cid=" + cid + "）");
                return 0;
            }
            Logu.d("history-last", "aid=" + aid + " cid=" + cid + " last_play_time=" + lastPlayTime);
            return lastPlayTime;
        } catch (Exception e) {
            Logu.e("history-last", "查询上次播放进度失败: " + e.getMessage());
            return 0;
        }
    }

    /**
     * last_play_time 是与 last_play_cid 配对的"上次播放"进度，只属于那一 P。
     * 请求的 cid 与 last_play_cid 不一致时必须丢弃：否则在 P3 上会从 P2 的进度位置继续播。
     */
    private static int adoptLastPlayTime(long lastPlayCid, long requestCid, long lastPlayTime) {
        if (lastPlayCid != requestCid || lastPlayTime <= 0) return 0;
        return (int) lastPlayTime;
    }

    /**
     * 是不是「多P 投稿」——即本次请求的这一 P 值得做续播兜底。
     *
     * <p>单P 视频（cids 只有一个）、番剧（有 epid）、收藏夹虚拟合集（virtualCollection）一律不算：
     * 它们要么本来就没有「跨 P」这回事，要么已经有自己的进度链路（番剧见 getBangumi）。
     */
    private static boolean isMultiPageSubmission(PlayerData playerData) {
        if (playerData == null) return false;
        if (playerData.aid <= 0 || playerData.cid <= 0) return false;
        if (playerData.virtualCollection || playerData.epid != 0) return false;
        List<Long> cids = playerData.cids;
        return cids != null && cids.size() > 1 && cids.contains(playerData.cid);
    }

    /**
     * 多P 投稿的起播进度兜底（反馈 #517：分P 视频除了第一P，退出详情页后历史位置播放失效）。
     *
     * <p>playurl 的 last_play_* 只在「上次播的正好是本次请求这一 P」时才给得出进度，
     * 其余情况 {@link #adoptLastPlayTime} 一律归 0。这里在归 0 时依次再问三层，
     * **每一层都校验 cid**：任何情况下都不把别的分P 的进度套到这一 P 上
     * （「换 P 播放一律从头」是既定语义）。
     * <ol>
     *   <li>{@link #getLastPlayProgress}：x/player/wbi/v2 的 last_play_time，内部已按
     *       last_play_cid != cid 丢弃跨 P 进度；</li>
     *   <li>{@link HistoryApi#findProgressMsByAidAndCid}：观看记录里 oid == aid 且
     *       cid == 本次请求 cid 的那一条；</li>
     *   <li>{@link MultiPageProgressStore}：本地按 aid:cid 记的进度（退出前强制上报那次也写了）。</li>
     * </ol>
     *
     * <p>合并规则见 {@link MultiPageProgressCodec#resolveResumeMs}：服务端两层都没给出这一 cid 的进度
     * 就用本地（本地已看完则从头）；服务端有值则取两者较大者（本地已看完按 0 参与比较）；
     * 观看记录明确记着这一 cid 已看完（progress < 0）时一律从头，并清掉本地旧位置。
     *
     * <p>只在起播路径调用；详情页预取、下载、播放器内切 P 都不走这里。
     *
     * @param durationMs playurl 的 timelength，进度取值统一走 {@link #normalizeProgress}
     */
    private static void resolvePageProgressByCid(PlayerData playerData, long durationMs,
                                                 long rawLastPlayCid, long rawLastPlayTime) {
        if (playerData.progress > 0) return;            // playurl 已经对上这一 P，不动
        if (!isMultiPageSubmission(playerData)) return; // 单P / 番剧 / 虚拟合集不兜底，也不新增请求
        long aid = playerData.aid;
        long cid = playerData.cid;
        Logu.d("history-last", "起播兜底 aid=" + aid + " cid=" + cid
                + " playurl原始 last_play_cid=" + rawLastPlayCid + " last_play_time=" + rawLastPlayTime);

        long wbiMs = normalizeProgress(getLastPlayProgress(aid, cid), durationMs);
        long historyMs = 0;
        boolean serverFinished = false;
        if (wbiMs <= 0) {
            long historyRaw = HistoryApi.findProgressMsByAidAndCid(aid, cid);
            if (historyRaw < 0) {
                // 观看记录明确记着这一 P 已看完（progress < 0，见 HistoryApi.PROGRESS_FINISHED）：
                // 不能当成「没有进度」而回落本地旧位置，否则别的设备 / 网页看完后本机还会从旧位置续播
                serverFinished = true;
            } else {
                historyMs = normalizeProgress(historyRaw, durationMs);
            }
        }
        long serverMs = Math.max(wbiMs, historyMs);

        MultiPageProgress local = MultiPageProgressStore.progress(aid, cid);
        long localMs = 0;
        boolean localCompleted = false;
        if (local != null) {
            localCompleted = local.getCompleted();
            localMs = normalizeProgress(local.getPositionMs(), durationMs);
        }

        long resolved = MultiPageProgressCodec.resolveResumeMs(serverMs, localMs, localCompleted, serverFinished);
        if (resolved > 0) playerData.progress = (int) resolved;
        if (serverFinished) MultiPageProgressStore.forget(aid, cid);

        String layer;
        if (serverFinished) {
            layer = "服务端已看完（从头播，已清本地）";
        } else if (resolved <= 0) {
            layer = "无（从头播）";
        } else if (localMs > serverMs) {
            layer = "本地 aid:cid";
        } else {
            layer = wbiMs >= historyMs ? "wbi/v2" : "观看记录";
        }
        Logu.d("history-last", "起播兜底结果 aid=" + aid + " cid=" + cid
                + " wbi/v2=" + wbiMs + " 观看记录=" + historyMs
                + " 本地=" + localMs + (localCompleted ? "(已看完)" : "")
                + (serverFinished ? " 服务端=已看完" : "")
                + " 采用=" + layer + " progress=" + playerData.progress);
    }

    /**
     * 视频挂的背景音乐（BGM）信息，取自 x/player/wbi/v2 响应的 data.bgm_info。
     *
     * 字段口径见公开接口快照 bilibili-API/docs/video/player.md 的 bgm_info 小节：
     * 没挂 BGM 的稿件这一项是 null，挂了才有 music_id / music_title / jump_url。
     *
     * 这是"锦上添花"的查询：任何异常（风控、未登录、网络、没有这个字段）都返回 null，
     * 绝不打断详情页的其它内容。
     */
    public static BgmInfo getBgmInfo(long aid, long cid) {
        if (aid <= 0 || cid <= 0) return null;
        try {
            String url = "https://api.bilibili.com/x/player/wbi/v2?aid=" + aid + "&cid=" + cid;
            url = ConfInfoApi.signWBI(url);
            JSONObject body = NetWorkUtil.getJson(url, NetWorkUtil.webHeaders);
            JSONObject data = body.optJSONObject("data");
            if (data == null) return null;
            JSONObject bgm = data.optJSONObject("bgm_info");
            if (bgm == null) return null;
            String musicId = bgm.optString("music_id", "");
            if (musicId.isEmpty()) return null;
            BgmInfo info = new BgmInfo(
                    musicId,
                    bgm.optString("music_title", ""),
                    bgm.optString("jump_url", ""));
            Logu.d("bgm-info", "aid=" + aid + " cid=" + cid + " music_id=" + musicId);
            return info;
        } catch (Exception e) {
            Logu.e("bgm-info", "取背景音乐信息失败: " + e.getMessage());
            return null;
        }
    }

    /**
     * 归一化续播进度。
     * last_play_time 官方文档标注为毫秒，但该字段单位并未被文档确证，
     * 因此按"明显超过视频时长"来探测秒单位；最后再挡掉越界值，
     * 避免把 -1(已看完) 或脏数据当进度传给播放器。
     */
    private static int normalizeProgress(long raw, long durationMs) {
        if (raw <= 0) return 0;
        long ms = raw;
        if (durationMs > 0 && ms > durationMs) {
            long asSeconds = raw * 1000L;
            if (asSeconds <= durationMs) {
                ms = asSeconds;
                Logu.d("history-last", "last_play_time 疑似单位为秒：" + raw);
            } else {
                Logu.e("history-last", "last_play_time 越界已丢弃：" + raw + " / " + durationMs);
                return 0;
            }
        }
        if (ms > MAX_PROGRESS_MS) {
            Logu.e("history-last", "last_play_time 超出合理范围已丢弃：" + ms);
            return 0;
        }
        return (int) ms;
    }

    /**
     * 跳转到播放器
     *
     * @param playerData 传入aid、cid、qn等必要数据
     * @return 播放器跳转Intent
     */
    public static Intent jumpToPlayer(PlayerData playerData) {
        Context context = BiliTerminal.context;
        Logu.v("准备跳转", "--------");
        Logu.v("视频标题", playerData.title);
        Logu.v("视频地址", playerData.videoUrl);
        Logu.v("弹幕地址", playerData.danmakuUrl);
        Logu.v("准备跳转", "--------");

        Intent intent = new Intent();
        switch (SharedPreferencesUtil.getString(SettingsKeys.PLAYER, "null")) {
            case "terminalPlayer":
                intent = buildTerminalPlayerIntent(playerData);
                break;

            case "mtvPlayer":
                intent.setClassName(context.getString(R.string.player_package_mtv),
                        "com.xinxiangshicheng.wearbiliplayer.cn.player.PlayerActivity");
                intent.setAction(Intent.ACTION_VIEW);
                intent.putExtra("cookie", buildPlayerCookie());
                intent.putExtra("mode", (playerData.isLocal() ? "2" : "0"));
                intent.putExtra("url", playerData.videoUrl);
                intent.putExtra("danmaku", playerData.danmakuUrl);
                intent.putExtra("title", playerData.title);
                intent.putExtra("live_mode", playerData.isLive());
                break;

            case "aliangPlayer":
                intent.setClassName(context.getString(R.string.player_package_aliang),
                        "com.aliangmaker.media.PlayVideoActivity");
                intent.putExtra("name", playerData.title);
                intent.putExtra("danmaku", playerData.danmakuUrl);
                intent.putExtra("live_mode", playerData.isLive());

                if (playerData.isLocal()) {
                    //本地文件不能直接 Uri.parse(裸路径)：scoped storage 下外部播放器读不到文件，
                    //必须走 content:// 并显式授予一次性只读权限，否则对方打开就报错。
                    //先试 FileProvider；外置卷（SD 卡）上的缓存路径不在它的配置根里会抛
                    //IllegalArgumentException，此时 getVideoUri 会改走本应用自己的只读 provider。
                    Uri localUri = getVideoUri(context, playerData.videoUrl);
                    if (localUri == null) {
                        //连自建 provider 都给不出可读 URI（路径不在任何存储卷内等极端情况）：
                        //退回内置播放器并提示，绝不让「分享文件失败」把缓存页崩掉。
                        Logu.e("PlayerApi", "无法把本地文件交给凉腕播放器，改用内置播放器：" + playerData.videoUrl);
                        MsgUtil.showMsg(context.getString(R.string.msg_player_local_share_fallback));
                        return buildTerminalPlayerIntent(playerData);
                    }
                    intent.setData(localUri);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } else {
                    intent.setData(Uri.parse(playerData.videoUrl));

                    Map<String, String> headers = new HashMap<>();
                    headers.put("Cookie", buildPlayerCookie());
                    headers.put("Referer", "https://www.bilibili.com/");
                    intent.putExtra("cookie", (Serializable) headers);
                    intent.putExtra("agent", NetWorkUtil.USER_AGENT_WEB);
                    intent.putExtra("progress", playerData.progress * 1000L);
                }
                intent.setAction(Intent.ACTION_VIEW);

                break;

            default:
                intent.setClass(context, SettingPlayerChooseActivity.class);
                break;
        }
        return intent;
    }

    /**
     * 只把视频交给「用户已选定的外部播放器」的 Intent；没选外部播放器时返回 null。
     *
     * 内置内核（ijk）加载失败时（例如 64 位设备装到只带 32 位播放器组件的包），直接复用
     * {@link #jumpToPlayer} 会按设置跳回内置播放器＝原地打转，所以这里先判设置，
     * 只认 MTV / 凉腕这两个真正的第三方播放器。
     */
    public static Intent buildExternalPlayerIntent(PlayerData playerData) {
        String player = SharedPreferencesUtil.getString(SettingsKeys.PLAYER, "null");
        if ("mtvPlayer".equals(player) || "aliangPlayer".equals(player)) {
            return jumpToPlayer(playerData);
        }
        return null;
    }

    /**
     * 内置播放器（terminalPlayer）的跳转 Intent。
     *
     * 单独抽成方法是因为它现在有两个入口：用户本来就选的内置播放器，以及「外部播放器拿不到
     * 可读 URI 时」的兜底（见 {@link #getVideoUri} 与 aliangPlayer 分支）。两处必须完全一致，
     * 否则兜底播放会丢弹幕、番剧维度、多P/合集信息。
     */
    private static Intent buildTerminalPlayerIntent(PlayerData playerData) {
        Context context = BiliTerminal.context;
        Intent intent = new Intent();
        intent.setClass(context, PlayerActivity.class);
        intent.putExtra("url", playerData.videoUrl);
        intent.putExtra("danmaku", playerData.danmakuUrl);
        intent.putExtra("title", playerData.title);
        intent.putExtra("aid", playerData.aid);
        intent.putExtra("cid", playerData.cid);
        intent.putExtra("mid", playerData.mid);
        // 作者 mid 必须单独带进去：mid 是登录账号（直播弹幕 uid），连播要的是视频作者，
        // 两者混用会让「按 UP 主投稿续播」拉到登录账号自己的投稿（见 PlayerData#uploaderMid）
        intent.putExtra("uploader_mid", playerData.uploaderMid);
        // BVID 也必须带进去：可选功能按 BVID 查片段标注与分段（播放接口只给 aid/cid），
        // 顺带让播放器的高能进度条不必再按 aid 反查。空串时播放器自己兜底查。
        if (playerData.bvid != null && !playerData.bvid.isEmpty()) {
            intent.putExtra("bvid", playerData.bvid);
        }
        intent.putExtra("progress", playerData.progress);
        // 「从指定位置起播」（AI 总结章节、评论区时间戳）单独走一条 extra，不与 progress 混用：
        // progress 既可能是观看历史、也可能已被服务端 last_play_time 覆盖，播放器那边分不清来源，
        // 没法只挑出「用户这一次明确点的位置」。显式定位要压过上面两者（包括"从上次位置播放"开关关闭时）。
        if (playerData.seekToMs > 0) {
            intent.putExtra("seek_to_ms", playerData.seekToMs);
        }
        intent.putExtra("live_mode", playerData.isLive());
        // 直播的候选地址表随 Intent 一起进播放器：弱网/线路故障时播放器要能在不改请求的前提下换线路。
        if (playerData.liveUrlCandidates != null && !playerData.liveUrlCandidates.isEmpty()) {
            intent.putStringArrayListExtra("live_url_candidates", playerData.liveUrlCandidates);
        }
        // 点播的候选线路表（同一次 playurl 的主线路 + backup_url）也随 Intent 进播放器（反馈 #381）：
        // 日志里连续 6 次 -10000 全落在同一台 akamai 上，而旧的重试只会「重新取流」——服务端再分配时
        // 很容易还指回同一台。把这次取流自带的备用线路交给播放器，重试才有得换。
        if (playerData.videoUrlCandidates != null && playerData.videoUrlCandidates.size() > 1) {
            intent.putStringArrayListExtra("url_candidates", playerData.videoUrlCandidates);
        }
        //番剧维度必须随 Intent 一起进播放器：缺了这三个值，播放器只能按投稿视频上报，
        //服务端的观看记录与续播进度都不会更新。放在这里而不是各调用点，是为了让
        //所有入口（详情页、历史列表、缓存列表等）都自动带上。
        if (playerData.epid != 0) {
            intent.putExtra("epid", playerData.epid);
            intent.putExtra("seasonId", playerData.seasonId);
            intent.putExtra("seasonType", playerData.seasonType);
        }
        //「这条是不是番剧/影视（PGC）」的显式标记，放在这里同样是为了让所有入口自动带上。
        // 播放器用它当自动跳过片头片尾的首道闸（反馈 #99：UGC 的 view_points 是分段章节、
        // type 恒为 2，被当成片尾一路跳过）。不复用上面的 epid： epid 是「进度上报走心跳」的
        // 维度，与「该不该有片头片尾」不是同一件事，由 type 标记单独承载更直白。
        intent.putExtra("is_bangumi", playerData.isBangumi());
        // 「静音播放」：详情页点了静音（muteOnStart），或用户开了「默认静音播放」。
        // 判定放在这里而不是各调用点——详情页、历史、缓存、本地文件、继续播放等所有入口
        // 走内置播放器时都自动带上；真正的置零在播放页 initVolumePanel 里按
        // 「静音播放方式」做（软件增益置零 / 系统媒体音量置零）。
        if (SilentPlayPolicy.shouldStartMuted(playerData.muteOnStart,
                SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_DEFAULT_MUTE, false))) {
            intent.putExtra(PlayerData.EXTRA_START_MUTED, true);
        }
        if (playerData.qnStrList != null && playerData.qnValueList != null) {
            intent.putExtra("qnStrList", playerData.qnStrList);
            intent.putExtra("qnValueList", playerData.qnValueList);
        }
        // fnval=1 的合流档位经常封顶 720P；它不是同一个视频的 DASH 档位上限。
        intent.putExtra("requestedQuality", playerData.qn);
        intent.putExtra("muxedQuality", playerData.servedMuxedQn);
        intent.putExtra("currentQuality", playerData.servedMuxedQn > 0 ? playerData.servedMuxedQn : playerData.qn);
        if (playerData.pagenames != null && playerData.pagenames.size() > 1) {
            intent.putStringArrayListExtra("pagenames", playerData.pagenames);
            if (playerData.cids != null) {
                long[] cidArray = new long[playerData.cids.size()];
                for (int i = 0; i < playerData.cids.size(); i++) {
                    cidArray[i] = playerData.cids.get(i);
                }
                intent.putExtra("cids", cidArray);
            }
            intent.putExtra("currentPageIndex", playerData.currentPageIndex);
            // cids 里装的是 cid 还是 aid 必须显式告诉播放器：两种模式的切P 逻辑完全不同，
            // 靠 aid != cids[i] 猜在真实多P 下恒真（av 号永不等于 cid），会把 cid 当 aid 查
            intent.putExtra("virtual_collection", playerData.virtualCollection);
            // 起播那一条的 videoInfo：播放器靠它决定选集卡片上要不要显示「进入分P/进入合集」
            // 必须显式转 Parcelable——VideoInfo 同时实现了 Parcelable 和 Serializable，
            // 不转的话 putExtra 两个重载都匹配，编译报"引用不明确"
            // 同样要瘦身（崩溃 #201）：这条 extra 也会过 binder，合集一大就 TransactionTooLargeException。
            // 播放器侧 updateEnterable() 只用 collection 与 cids，剥掉每集的 arc 不影响选集卡片。
            VideoInfo enterable = playerData.enterableInfo;
            intent.putExtra("enterable_info", (android.os.Parcelable) (enterable == null ? null : enterable.slimForTransfer()));
        }
        return intent;
    }

    /**
     * 「继续播放」的播放型入口：把会话哨兵（{@link PlaySessionStore}）里上次的播放会话还原成一次
     * 进播放器的跳转（投稿视频 / 本地缓存）。
     *
     * <p>番剧/电影/纪录片与直播不再走这里：{@link com.RobinNotBad.BiliClient.player.ResumeEntryResolver}
     * 会按类型把 PGC 分流到详情页、把直播分流回直播间页面。本方法仍能构造 PGC 的续播 Intent，
     * 作为脏会话（缺 season_id/epid）的兜底。
     *
     * <p>入口在 {@link com.RobinNotBad.BiliClient.activity.MenuActivity} 的「继续播放」菜单项。
     * 走 {@link JumpToPlayerActivity} 而不是直接起播放器，是因为续播时还没有 playurl：
     * 跳转页会按 PlayerData 的类型重新取流，再进播放器；progress 一并带过去，起播就落在上次的位置。
     *
     * @return 没有可续播的会话时返回 null（调用方不要起 Activity）
     */
    public static Intent buildResumeIntent(Context context) {
        PlaySession session = PlaySessionStore.INSTANCE.last();
        return buildResumeIntent(context, session, true);
    }

    /**
     * 使用已读取的 {@link PlaySession} 快照构造续播 Intent，避免重复解码会话存储。
     *
     * @param clearOnInvalidLocal 本地目录不可用时是否原子清理仍是同一会话的记录
     */
    public static Intent buildResumeIntent(Context context, PlaySession session, boolean clearOnInvalidLocal) {
        // 能不能续播的口径统一在 ResumeEligibility（短按/长按/直播/本地共用同一套规则）
        if (!ResumeEligibility.INSTANCE.isResumable(session, System.currentTimeMillis())) return null;
        // 直播没有可续播的进度：回直播间而不是播放器，类型分流由 ResumeEntryResolver 负责
        if (session.getType() == PlayerData.TYPE_LIVE) return null;

        // 本地/缓存会话不能走下面那条 PlayerData + JumpToPlayerActivity 的路：跳转页只会按 aid
        // 调 getVideo/getBangumi 现取流，而缓存文件没有 aid 可查，进去必然播不到东西（反馈 #324）。
        // 这里直接按目录重建条目、构造播放器 Intent；目录已被删/清空时还原器返回 null，
        // 若允许清理则按会话原子核对后清掉，免得首页挂着一个点不开的「继续播放」或误删新记录。
        if (session.getType() == PlayerData.TYPE_LOCAL) {
            Intent localIntent = LocalResumeSource.INSTANCE.buildIntent(context, session);
            if (localIntent == null && clearOnInvalidLocal) {
                if (PlaySessionStore.INSTANCE.clearIfSame(session)) {
                    Logu.i("继续播放", "本地缓存会话已失效（目录或文件不在了），已清除");
                }
            }
            return localIntent;
        }

        PlayerData data = new PlayerData();
        data.aid = session.getAid();
        data.cid = session.getCid();
        data.mid = session.getMid();
        // 续播也要把作者带回来，否则「继续播放」之后点连播只能按 aid 现查（多一次请求）
        data.uploaderMid = session.getUploaderMid();
        data.epid = session.getEpid();
        data.seasonId = session.getSeasonId();
        data.seasonType = session.getSeasonType();
        data.type = session.getType();
        data.title = session.getTitle();
        // PlayerData.progress 的单位是毫秒（与 buildTerminalPlayerIntent 直传、PlayerActivity 的
        // progress_history 一致；HistoryApi/卡片入口都是先把秒乘 1000 再赋值的）。这里除以 1000
        // 会把 13662ms 变成 13，播放器 seekTo(13) 等于从头开始——续播看似没生效。
        data.progress = (int) session.getPositionMs();
        data.qn = -1; // 交给 JumpToPlayerActivity 按网络/设备档位决定
        Logu.d("继续播放", "aid=" + data.aid + " cid=" + data.cid + " progress=" + data.progress);
        Intent intent = new Intent(context, JumpToPlayerActivity.class).putExtra("data", data);
        // 取流时 PlayerApi.getVideo/getBangumi 会用服务端 last_play_time 覆盖 data.progress
        // （匿名态/无记录时归零），所以本地会话进度另存一份，由跳转页在取流完成后补回。
        intent.putExtra(JumpToPlayerActivity.EXTRA_RESUME_PROGRESS_MS, (int) session.getPositionMs());
        return intent;
    }

    /**
     * 允许跨进程传给外部播放器的 Cookie 键（白名单）。
     *
     * 审计 S9：原来直接把 SharedPreferences 里的完整 Cookie 串塞进 Intent extra，
     * 而 Intent extra 会跨进程交给用户安装的任意第三方播放器。完整 Cookie 里含
     * · {@code SESSDATA} —— 长期有效的账号凭证；
     * · {@code bili_jct} —— 写操作（发评论、改收藏、改设置）用的 CSRF token。
     * 也就是说任何被选作播放器的应用读一下 extra 就能完整接管账号。
     * 这与本项目 {@code allowBackup="false"}` + 备份规则专门排除 SharedPreferences
     * （理由写明"一旦导出等于账号被接管"）的安全约定自相矛盾。
     *
     * 播放只需要过 CDN 鉴权，下列几个键足够；{@code bili_jct} 与 {@code DedeUserID}
     * 对播放没有任何作用，一律不外传。
     */
    private static final String[] PLAYBACK_COOKIE_KEYS = {
            "SESSDATA", "buvid3", "buvid4", "bili_ticket"
    };

    /** 按白名单裁剪出最小播放凭证串（见 {@link #PLAYBACK_COOKIE_KEYS}）。 */
    private static String buildPlayerCookie() {
        String scoped = OptionalFeatures.optionalScopeCookies(OptionalFeatures.REQUEST_SCOPE_MEDIA);
        String all = (scoped != null && !scoped.isEmpty())
                ? scoped
                : SharedPreferencesUtil.getString("cookies", "");
        StringBuilder sb = new StringBuilder();
        for (String key : PLAYBACK_COOKIE_KEYS) {
            String value = NetWorkUtil.getInfoFromCookie(key, all);
            if (value.isEmpty()) continue;
            if (sb.length() > 0) sb.append("; ");
            sb.append(key).append('=').append(value);
        }
        return sb.toString();
    }

    /**
     * 为本地文件生成可交给外部播放器读取的 content:// URI。
     *
     * 分两级：
     * ① 先走 androidx 的 FileProvider —— 主卷外部存储、应用外部缓存目录这些都在它的配置根里，
     *    也是最常见的情形；
     * ② FileProvider 抛 {@code IllegalArgumentException} 时改走 {@link LocalFileProvider}。
     *
     * 为什么必须有第二级：FileProvider 的根来自编译期资源 {@code res/xml/file_paths.xml}，
     * 而它支持的所有 tag 都只认**主卷**（{@code <external-path>} 取
     * {@code Environment.getExternalStorageDirectory()}，{@code <external-media-path>} 只取
     * {@code getExternalMediaDirs()[0]}）。用户把设置里的「缓存路径」改到外置 SD 卡后，缓存文件在
     * {@code /storage/5C00-1D0E/Android/media/<包名>/<标题>/video.mp4}，一个根都匹配不到，
     * FileProvider 直接抛 "Failed to find configured root"，点缓存视频用凉腕播放器播放就崩在
     * 这里（26.11.01 用户现场，Android 6.0）。XML 是静态资源，没法按当前挂载的卷动态长根，
     * 所以外置卷这条路改由 {@link LocalFileProvider} 运行时按所有卷算。
     *
     * @return 可读的 content:// URI；两级都失败时返回 null —— 调用方**必须**降级（改用内置
     * 播放器），不能把 null 塞进 Intent。
     */
    public static Uri getVideoUri(Context context, String path) {
        File file = new File(path);
        //authority 必须与 AndroidManifest.xml 里声明的完全一致（大写 F 的 .FileProvider），
        //老代码写死的 ".fileprovider" 与之不符，调用即抛 IllegalArgumentException 找不到 provider
        try {
            return FileProvider.getUriForFile(context, context.getPackageName() + ".FileProvider", file);
        } catch (IllegalArgumentException outsideFileProviderRoots) {
            // 只吞 IllegalArgumentException。FileProvider 在这两种情况下抛的就是它：
            // ① 路径不在任何配置根内（Failed to find configured root，本 bug 的现场）；
            // ② authority 对不上/没声明（Couldn't find meta-data for provider…）。
            // 两种都正好应该走自建 provider，所以一起接住；其它异常类型仍向上抛，别悄悄掩盖。
            Logu.w("PlayerApi", "文件不在 FileProvider 配置根内（多为外置卷），改走 LocalFileProvider："
                    + path + " -> " + outsideFileProviderRoots.getMessage());
            return LocalFileProvider.getUriForFile(context, file);
        }

        // 因为在文件夹里放了.nomedia标识，现在不能用这个了
        /*
         * Cursor cursor = context.getContentResolver().query(MediaStore.Video.Media.
         * EXTERNAL_CONTENT_URI,
         * new String[]{MediaStore.Video.Media._ID},
         * MediaStore.Video.Media.DATA + "=? ",
         * new String[]{path}, null);
         * if (cursor != null && cursor.moveToFirst()) {
         *
         * @SuppressLint("Range") int id =
         * cursor.getInt(cursor.getColumnIndex(MediaStore.Video.VideoColumns._ID));
         * Uri baseUri = Uri.parse("content://media/external/video/media");
         * cursor.close();
         * return Uri.withAppendedPath(baseUri, String.valueOf(id));
         * } else {
         * if (cursor != null) cursor.close();
         * ContentValues values = new ContentValues();
         * values.put(MediaStore.Video.Media.DATA, path);
         * return context.getContentResolver().insert(MediaStore.Video.Media.
         * EXTERNAL_CONTENT_URI, values);
         * }
         */
    }

    /**
     * 通过本地文件获取字幕
     *
     * @param folder 字幕文件夹
     * @return 字幕列表
     */
    public static SubtitleLink[] getSubtitleLinks(File folder) {
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".json"));
        SubtitleLink[] links = new SubtitleLink[files != null ? (files.length + 1) : 1];
        if (files != null)
            for (int i = 0; i < files.length; i++) {
                links[i] = new SubtitleLink(i, files[i].getName(), files[i].toString(), false);
            }
        links[links.length - 1] = new SubtitleLink(-1, "不显示字幕", "null", false);
        return links;
    }

    /**
     * 获取视频的字幕链接列表
     *
     * @param aid aid
     * @param cid cid
     * @return 链接列表
     */
    public static SubtitleLink[] getSubtitleLinks(long aid, long cid) throws JSONException, IOException {
        String url = "https://api.bilibili.com/x/player/wbi/v2?aid=" + aid
                + "&cid=" + cid;
        url = ConfInfoApi.signWBI(url);
        JSONObject data = NetWorkUtil.getJson(url).getJSONObject("data");
        // 无字幕稿件可能不带 subtitle 字段或 subtitles 为 null：按「仅不显示字幕」返回，别抛异常打断播放流程。
        return parseSubtitleLinks(data);
    }

    static SubtitleLink[] parseSubtitleLinks(JSONObject data) {
        JSONObject subtitleObject = data.optJSONObject("subtitle");
        JSONArray subtitles = subtitleObject == null ? null : subtitleObject.optJSONArray("subtitles");

        java.util.List<SubtitleLink> links = new java.util.ArrayList<>();
        if (subtitles != null) {
            for (int i = 0; i < subtitles.length(); i++) {
                JSONObject subtitle = subtitles.optJSONObject(i);
                if (subtitle == null) continue;
                String rawUrl = subtitle.optString("subtitle_url", "");
                if (subtitle.isNull("subtitle_url")) continue;
                // -1 只用于末尾的关闭项，缺少编号时仍允许按地址加载。
                long id = Math.max(0L, subtitle.optLong("id", 0L));
                boolean isAI = subtitle.optInt("type", 0) == 1;
                String lang = subtitle.optString("lan_doc", "").trim();
                if (lang.isEmpty()) lang = subtitle.optString("lan", "").trim();
                if (lang.isEmpty() || lang.contains("/") || lang.contains("\\")) continue;
                String subtitleUrl = rawUrl.startsWith("//") ? "https:" + rawUrl : rawUrl;
                if (subtitleUrl.startsWith("http://")) {
                    subtitleUrl = "https://" + subtitleUrl.substring(7);
                }
                okhttp3.HttpUrl parsed = okhttp3.HttpUrl.parse(subtitleUrl);
                if (parsed == null || !parsed.isHttps()) continue;
                links.add(new SubtitleLink(id, lang, parsed.toString(), isAI));
            }
        }
        links.add(new SubtitleLink(-1, "不显示字幕", "null", false));
        return links.toArray(new SubtitleLink[0]);
    }

    public static java.util.List<com.RobinNotBad.BiliClient.model.ViewPoint> getViewPoints(long aid, long cid) throws JSONException, IOException {
        String url = "https://api.bilibili.com/x/player/wbi/v2?aid=" + aid
                + "&cid=" + cid;
        url = ConfInfoApi.signWBI(url);
        JSONObject data = NetWorkUtil.getJson(url).getJSONObject("data");

        java.util.List<com.RobinNotBad.BiliClient.model.ViewPoint> viewPoints = new java.util.ArrayList<>();
        
        if (data.has("view_points")) {
            JSONArray viewPointsArray = data.getJSONArray("view_points");
            for (int i = 0; i < viewPointsArray.length(); i++) {
                JSONObject vp = viewPointsArray.getJSONObject(i);
                String content = vp.optString("content", "");
                int from = vp.optInt("from", 0);
                int to = vp.optInt("to", 0);
                int type = vp.optInt("type", 0);
                String imgUrl = vp.optString("imgUrl", "");
                String logoUrl = vp.optString("logoUrl", "");
                
                viewPoints.add(new com.RobinNotBad.BiliClient.model.ViewPoint(content, from, to, type, imgUrl, logoUrl));
            }
        }
        
        return viewPoints;
    }

    public static long getInteractionGraphVersion(long aid, long cid) throws JSONException, IOException {
        String url = "https://api.bilibili.com/x/player/wbi/v2?aid=" + aid
                + "&cid=" + cid;
        url = ConfInfoApi.signWBI(url);
        JSONObject data = NetWorkUtil.getJson(url).getJSONObject("data");
        
        if (data.has("interaction") && !data.isNull("interaction")) {
            JSONObject interaction = data.getJSONObject("interaction");
            if (interaction.has("graph_version")) {
                return interaction.getLong("graph_version");
            }
        }
        
        return 0;
    }

    /**
     * 通过链接获取字幕
     *
     * @param url 传入链接，可通过getSubtitleLinks()获取
     * @return 逐条字幕的列表，每条包含文本和始末时间，时间以秒为单位
     */
    public static Subtitle[] getSubtitle(String url) throws JSONException, IOException {
        JSONArray body = NetWorkUtil.getJson(url).getJSONArray("body");
        Subtitle[] subtitles = new Subtitle[body.length()];
        for (int i = 0; i < body.length(); i++) {
            JSONObject single = body.getJSONObject(i);
            subtitles[i] = new Subtitle(
                    single.getString("content"),
                    single.getDouble("from"),
                    single.getDouble("to"));
        }
        return subtitles;
    }

    /**
     * 通过本地文件获取字幕
     *
     * @param file 传入json文件
     * @return 逐条字幕的列表，每条包含文本和始末时间，时间以秒为单位
     */
    public static Subtitle[] getSubtitle(File file) throws JSONException {
        String str = FileUtil.readString(file);
        if (str == null)
            return null;

        JSONArray body = new JSONObject(str).getJSONArray("body");
        Subtitle[] subtitles = new Subtitle[body.length()];
        for (int i = 0; i < body.length(); i++) {
            JSONObject single = body.getJSONObject(i);
            subtitles[i] = new Subtitle(
                    single.getString("content"),
                    single.getDouble("from"),
                    single.getDouble("to"));
        }
        return subtitles;
    }

    /**
     * 获取高能进度条数据
     *
     * @param cid  视频分P的cid，全局唯一，接口靠它定位
     * @param aid  稿件avid；番剧、直播等场景可能为0
     * @param bvid 稿件bvid；拿不到就传空串，Referer 会退回 av 号
     */
    public static HighEnergyData getHighEnergyData(long cid, long aid, String bvid) {
        try {
            StringBuilder url = new StringBuilder("https://bvc.bilivideo.com/pbp/data?cid=").append(cid);
            if (aid > 0) url.append("&aid=").append(aid);
            if (bvid != null && !bvid.isEmpty()) url.append("&bvid=").append(bvid);
            // r=loader 是 web 播放器加载本接口时固定带的标记。
            // 2026-10 前后服务端改了行为：少了它（以及落在视频页上的 Referer），
            // 返回体里不再有 events 段，曲线就是空白的。
            url.append("&r=loader");

            JSONObject response = NetWorkUtil.getJson(url.toString(), pbpHeaders(bvid, aid));

            HighEnergyData data = parseHighEnergyData(response);
            if (data == null) {
                Logu.w("高能进度条", "未取得响应 code 或响应为空");
            } else if (!data.hasValidData()) {
                Logu.w("高能进度条", "返回体里没有 events.default");
            } else {
                Logu.d("高能进度条", "成功获取 " + data.events.length + " 个数据点，采样间隔: " + data.stepSec + "秒");
            }
            return data;
        } catch (Exception e) {
            Logu.e("高能进度条", "获取失败: " + e.getMessage());
            e.printStackTrace();
            return null;
        }
    }

    /** 兼容旧调用点：不知道 bvid 时用 av 号拼 Referer */
    public static HighEnergyData getHighEnergyData(long cid, long aid) {
        return getHighEnergyData(cid, aid, "");
    }

    /**
     * 纯解析：把 pbp 接口响应转成 {@link HighEnergyData}，不发请求、不打日志。
     * <p>
     * 响应体有两个已知形态：
     * 旧形态把数据直接摊在根上（{@code {"step_sec":3,"events":{"default":[...]}}}）；
     * 新形态多包了一层 {@code {"modules":[{"params":{"data":{...}}}]}}。
     * 这里两种都认，并且按"谁真的带 events.default"来挑层，
     * 免得结构猜错就静默画出一条空曲线。
     *
     * @return 响应为 null、或 code 非 0/缺失时返回 null；其余情况返回对象（可能没有 events）
     */
    public static HighEnergyData parseHighEnergyData(JSONObject response) {
        if (response == null) return null;

        int code = response.optInt("code", -1);
        if (code != 0 && code != -1) return null;

        HighEnergyData data = new HighEnergyData();
        JSONObject payload = pickPbpPayload(response);
        if (payload == null) {
            data.events = new float[0];
            return data;
        }

        data.stepSec = payload.optInt("step_sec", 10);
        data.tagStr = payload.optString("tagstr", "");
        data.debug = payload.optString("debug", "");

        JSONObject events = payload.optJSONObject("events");
        JSONArray defaultArray = events == null ? null : events.optJSONArray("default");
        if (defaultArray == null || defaultArray.length() == 0) {
            data.events = new float[0];
            return data;
        }

        float[] eventData = new float[defaultArray.length()];
        for (int i = 0; i < defaultArray.length(); i++) {
            eventData[i] = (float) defaultArray.optDouble(i, 0.0);
        }
        data.events = eventData;
        return data;
    }

    /**
     * 依次尝试四种位置：根上的 modules、data 里的 modules、data 本身、根自己。
     * 挑到多个候选时优先返回真正带 events.default 的那个，都不带才退回第一个候选
     * （这样至少能把 step_sec / debug 取出来，便于排查）。
     */
    private static JSONObject pickPbpPayload(JSONObject root) {
        if (root == null) return null;
        JSONObject data = root.optJSONObject("data");
        JSONObject[] candidates = {
                modulePayload(root),
                modulePayload(data),
                data,
                root
        };
        JSONObject first = null;
        for (JSONObject candidate : candidates) {
            if (candidate == null) continue;
            if (first == null) first = candidate;
            if (hasDefaultEvents(candidate)) return candidate;
        }
        return first;
    }

    /** 新形态 {"modules":[{"params":{"data":{...}}}] }，取第一个带 data 的模块 */
    private static JSONObject modulePayload(JSONObject obj) {
        if (obj == null) return null;
        JSONArray modules = obj.optJSONArray("modules");
        if (modules == null) return null;
        for (int i = 0; i < modules.length(); i++) {
            JSONObject module = modules.optJSONObject(i);
            if (module == null) continue;
            JSONObject params = module.optJSONObject("params");
            if (params == null) continue;
            JSONObject nested = params.optJSONObject("data");
            if (nested != null) return nested;
        }
        return null;
    }

    private static boolean hasDefaultEvents(JSONObject obj) {
        if (obj == null) return false;
        JSONObject events = obj.optJSONObject("events");
        if (events == null) return false;
        JSONArray defaultArray = events.optJSONArray("default");
        return defaultArray != null && defaultArray.length() > 0;
    }

    /**
     * pbp 接口要求 Referer 落在具体视频页上（站点根会被风控挡掉）。
     * 这里在全局请求头快照上复制一份，只替换 Referer——不改动全局表。
     */
    private static ArrayList<String> pbpHeaders(String bvid, long aid) {
        ArrayList<String> headers = new ArrayList<>(NetWorkUtil.webHeaders);
        String referer = buildPbpReferer(bvid, aid);
        for (int i = 0; i + 1 < headers.size(); i += 2) {
            if ("Referer".equalsIgnoreCase(headers.get(i))) {
                headers.set(i + 1, referer);
                return headers;
            }
        }
        headers.add("Referer");
        headers.add(referer);
        return headers;
    }

    /** 视频页 Referer，优先级：bvid &gt; av号 &gt; 站点根 */
    public static String buildPbpReferer(String bvid, long aid) {
        if (bvid != null && !bvid.isEmpty()) return "https://www.bilibili.com/video/" + bvid;
        if (aid > 0) return "https://www.bilibili.com/video/av" + aid;
        return "https://www.bilibili.com/";
    }

    /** 87008：充电专属视频未充电，取流接口不给播放地址。 */
    public static final int CODE_UPOWER_EXCLUSIVE = 87008;

    /**
     * playurl 没给出可播地址时，把响应翻成一句用户能看懂的话（反馈 #80）。
     *
     * 判定顺序：服务端 message 优先（B 站 message 本来就是中文，比如「大会员专享」），
     * 其次只说接口码，最后给通用原因。**不要**把 org.json 的
     * `No value for durl` 这类库内部文案直接弹给用户。
     *
     * @param body playurl 的完整响应体，可为 null
     */
    public static String describePlayUrlFailure(JSONObject body) {
        if (body == null) return "无法获取播放地址（响应为空，请稍后重试）";
        int code = body.optInt("code", 0);
        String message = body.optString("message", "");
        // 87008：充电专属视频，未给 UP 主充电不给播放地址；优先于服务端 message 直接说清原因
        if (code == CODE_UPOWER_EXCLUSIVE) return "该视频为充电专属，未充电无法播放";
        if (code != 0 && !message.isEmpty()) return "无法获取播放地址（" + message + "）";
        if (code != 0) return "无法获取播放地址（接口返回 " + code + "）";
        return "无法获取播放地址（该视频可能为付费/充电专属、地区限制或需要登录）";
    }

    /**
     * 同 {@link #describePlayUrlFailure}，并把响应里的原始 code 一起带进异常，
     * 供下载/批量缓存按错误码决定跳过（如 87008 充电专属）。
     */
    public static NoPlayUrlException playUrlException(JSONObject body) {
        return new NoPlayUrlException(describePlayUrlFailure(body),
                body == null ? 0 : body.optInt("code", 0));
    }

    /**
     * playurl 没返回可播放地址（付费/充电专属、地区限制、需登录、番剧走错接口等）。
     *
     * 继承 {@link JSONException}：`getVideo` / `getBangumi` 的签名本来就声明抛它，
     * 所有调用点已有的 `catch (JSONException)` 分支不用改，只是文案从
     * `No value for durl` 变成本类的可读提示。
     */
    public static class NoPlayUrlException extends JSONException {
        /** 播放接口返回的原始错误码；无法从响应取得时为 0。 */
        public final int code;

        public NoPlayUrlException(String message) {
            this(message, 0);
        }

        public NoPlayUrlException(String message, int code) {
            super(message);
            this.code = code;
        }
    }
}
