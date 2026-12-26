package com.RobinNotBad.BiliClient.api;

import android.annotation.SuppressLint;
import android.text.SpannableStringBuilder;
import android.util.Pair;

import com.RobinNotBad.BiliClient.model.At;
import com.RobinNotBad.BiliClient.model.Collection;
import com.RobinNotBad.BiliClient.model.Stats;
import com.RobinNotBad.BiliClient.model.UserInfo;
import com.RobinNotBad.BiliClient.model.VideoInfo;
import com.RobinNotBad.BiliClient.util.Logu;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import com.RobinNotBad.BiliClient.util.StringUtil;
import com.RobinNotBad.BiliClient.util.TimeUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;


//视频信息API 自己写的


public class VideoInfoApi {
    public static VideoInfo getVideoInfo(String bvid) throws IOException, JSONException {  //通过bvid获取json
        String url = "https://api.bilibili.com/x/web-interface/view?bvid=" + bvid;
        boolean privacyMode = SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.PRIVACY_MODE, false);
        JSONObject result = privacyMode ? NetWorkUtil.getJsonPrivacy(url) : NetWorkUtil.getJson(url);
        if (!result.has("data")) return null;
        VideoInfo videoInfo = getInfoByJson(result.getJSONObject("data"));
        LikeCoinFavApi.getVideoStats(videoInfo);
        return videoInfo;
    }

    public static VideoInfo getVideoInfo(long aid) throws IOException, JSONException {  //通过aid获取json
        VideoInfo info = getVideoForDownload(aid);
        if (info != null) LikeCoinFavApi.getVideoStats(info);
        return info;
    }

    // 批量下载不需要逐条查询点赞、投币、收藏关系。
    public static VideoInfo getVideoForDownload(long aid) throws IOException, JSONException {
        String url = "https://api.bilibili.com/x/web-interface/view?aid=" + aid;
        boolean privacyMode = SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.PRIVACY_MODE, false);
        JSONObject result = privacyMode ? NetWorkUtil.getJsonPrivacy(url) : NetWorkUtil.getJson(url);
        if (!result.has("data")) return null;
        VideoInfo videoInfo = getInfoByJson(result.getJSONObject("data"));
        return videoInfo;
    }


    public static String getTags(String bvid) throws IOException, JSONException {  //通过bvid获取tag
        String url = "https://api.bilibili.com/x/tag/archive/tags?bvid=" + bvid;
        JSONObject result = NetWorkUtil.getJson(url);
        return analyzeTags(result.getJSONArray("data"));
    }

    public static String getTags(long aid) throws IOException, JSONException {  //通过aid获取tag
        String url = "https://api.bilibili.com/x/tag/archive/tags?aid=" + aid;
        JSONObject result = NetWorkUtil.getJson(url);
        return analyzeTags(result.getJSONArray("data"));
    }

    public static String analyzeTags(JSONArray tagJson) throws JSONException {
        StringBuilder tags = new StringBuilder();
        for (int i = 0; i < tagJson.length(); i++) {
            if (i > 0) tags.append("/");
            tags.append(((JSONObject) tagJson.get(i)).getString("tag_name"));
        }
        return tags.toString();
    }

    public static Collection analyzeUgcSeason(JSONObject json) throws JSONException {
        Collection collection = new Collection();
        collection.id = json.optInt("id", -1);
        collection.title = json.optString("title");
        collection.intro = json.optString("intro");
        collection.cover = json.optString("cover");
        collection.mid = json.optLong("mid");
        // stat 缺失时以前直接 getJSONObject 抛异常；播放量只用于显示，降级成 0 即可
        JSONObject seasonStat = json.optJSONObject("stat");
        collection.view = StringUtil.toWan(seasonStat == null ? 0L : seasonStat.optLong("view"));
        JSONArray sections = json.optJSONArray("sections");
        if (sections != null) {
            List<Collection.Section> sectionList = new ArrayList<>();
            for (int i = 0; i < sections.length(); i++) {
                JSONObject sectionJson = sections.getJSONObject(i);
                Collection.Section section = new Collection.Section();
                section.season_id = sectionJson.optInt("season_id", -1);
                section.id = sectionJson.optInt("id", -1);
                section.title = sectionJson.optString("title");
                JSONArray episodes = sectionJson.optJSONArray("episodes");
                if (episodes != null) {
                    List<Collection.Episode> episodeList = new ArrayList<>();
                    for (int j = 0; j < episodes.length(); j++) {
                        JSONObject episodeJson = episodes.getJSONObject(j);
                        Collection.Episode episode = new Collection.Episode();
                        episode.season_id = episodeJson.optInt("season_id", -1);
                        episode.section_id = episodeJson.optInt("section_id", -1);
                        episode.id = episodeJson.optInt("id", -1);
                        episode.aid = episodeJson.optLong("aid", -1);
                        episode.cid = episodeJson.optLong("cid", -1);
                        episode.title = episodeJson.optString("title");
                        JSONObject arc = episodeJson.optJSONObject("arc");
                        if (arc != null) {
                            episode.arc = getInfoByJson(arc);
                        }
                        episode.bvid = episodeJson.optString("bvid");
                        episodeList.add(episode);
                    }
                    section.episodes = episodeList;
                }
                sectionList.add(section);
            }
            collection.sections = sectionList;
        }
        return collection;
    }

    public static VideoInfo getInfoByJson(JSONObject data) throws JSONException {  //项目实在太多qwq 拆就完事了
        VideoInfo videoInfo = new VideoInfo();
        Logu.v("视频信息", "--------");
        videoInfo.title = data.getString("title");
        Logu.v("标题", videoInfo.title);
        videoInfo.cover = data.getString("pic");
        Logu.v("封面", videoInfo.cover);
        if (data.has("desc_v2") && !data.isNull("desc_v2")) {
            SpannableStringBuilder sb = new SpannableStringBuilder();
            JSONArray descArray = data.getJSONArray("desc_v2");
            ArrayList<At> ats = new ArrayList<>();
            for (int i = 0; i < descArray.length(); i++) {
                JSONObject curObj = descArray.getJSONObject(i);
                int type = curObj.getInt("type");
                switch (type) {
                    case 2:
                        Pair<Integer, Integer> indexs = StringUtil.appendString(sb, "@" + curObj.getString("raw_text"));
                        ats.add(new At(curObj.getLong("biz_id"), indexs.first, indexs.second));
                        break;
                    default:
                        sb.append(curObj.getString("raw_text"));
                        break;
                }
            }
            videoInfo.description = sb.toString();
            videoInfo.descAts = ats;
        } else {
            videoInfo.description = data.getString("desc");
        }
        Logu.v("简介", videoInfo.description);

        videoInfo.bvid = data.optString("bvid");
        videoInfo.aid = data.getLong("aid");

        videoInfo.timeDesc = TimeUtil.formatDateTimeSec(data.getLong("pubdate") * 1000);
        Logu.v("发布时间", String.valueOf(videoInfo.timeDesc));

        videoInfo.duration = StringUtil.toTime(data.getInt("duration"));
        Logu.v("视频时长", videoInfo.duration);

        if (data.has("copyright") && !data.isNull("copyright"))
            videoInfo.copyright = data.getInt("copyright");

        JSONObject stat = data.getJSONObject("stat");
        Stats stats = new Stats();
        stats.view = stat.getInt("view");
        stats.like = stat.getInt("like");
        stats.coin = stat.getInt("coin");
        stats.reply = stat.getInt("reply");
        stats.danmaku = stat.getInt("danmaku");
        stats.favorite = stat.optInt("favorite", -1);
        stats.coin_limit = (videoInfo.copyright == VideoInfo.COPYRIGHT_REPRINT) ? 1 : 2;
        videoInfo.stats = stats;

        JSONArray pages = data.optJSONArray("pages");
        if (pages != null) {
            ArrayList<String> pagenames = new ArrayList<>();
            ArrayList<Long> cids = new ArrayList<>();
            ArrayList<Long> pageDurations = new ArrayList<>();
            for (int i = 0; i < pages.length(); i++) {
                JSONObject page = pages.getJSONObject(i);
                // part 只用于显示分P标题：缺字段没必要让整个详情页抛异常
                String pagename = page.optString("part");
                pagenames.add(pagename);
                Logu.v("第" + i + "个视频的标题", pagename);
                long cid = page.getLong("cid");
                cids.add(cid);
                Logu.v("第" + i + "个视频的cid", String.valueOf(cid));
                // 每 P 时长（秒）：选集界面要在每一集旁边标出来。缺字段按 0（未知）处理，
                // 界面那边 0 就不显示，不至于让整个详情页抛异常。
                long pageDuration = page.optLong("duration", 0L);
                pageDurations.add(pageDuration);
                Logu.v("第" + i + "个视频的时长", String.valueOf(pageDuration));
            }
            videoInfo.pagenames = pagenames;
            videoInfo.cids = cids;
            videoInfo.pageDurations = pageDurations;
        }

        videoInfo.upowerExclusive = data.optBoolean("is_upower_exclusive", true);

        JSONObject rights = data.optJSONObject("rights");
        if (rights != null) {
            videoInfo.isCooperation = (rights.optInt("is_cooperation", 0) == 1);
            videoInfo.isSteinGate = (rights.optInt("is_stein_gate", 0) == 1);
            videoInfo.is360 = (rights.optInt("is_360", 0) == 1);
        }

        ArrayList<UserInfo> staff_list = new ArrayList<>();
        if (videoInfo.isCooperation) { //如果是联合投稿就存储联合UP列表
            // 「is_cooperation=1 但 staff 缺失/为 null」的响应出现过：getJSONArray 会直接抛，
            // 把整个详情页打挂。缺列表按「没有联合 UP」处理，页面本来就有空列表兜底。
            JSONArray staff = data.optJSONArray("staff");
            if (staff != null) {
                for (int i = 0; i < staff.length(); i++) {
                    JSONObject staff_info = staff.optJSONObject(i);
                    if (staff_info == null) continue;
                    UserInfo staff_member = new UserInfo();

                    staff_member.mid = staff_info.optLong("mid");
                    staff_member.sign = staff_info.optString("title"); //卡片的简介用来显示参与的事物
                    staff_member.name = staff_info.optString("name");
                    staff_member.avatar = staff_info.optString("face");
                    staff_member.fans = staff_info.optInt("follower");
                    staff_member.level = 6;
                    staff_member.followed = false;
                    staff_member.notice = "";
                    // official 在部分联合投稿成员上缺失；以前这里两次 getJSONObject 都会抛
                    JSONObject official = staff_info.optJSONObject("official");
                    if (official != null) {
                        staff_member.official = official.optInt("role");
                        staff_member.officialDesc = official.optString("title");
                    }

                    staff_list.add(staff_member);
                }
            }
        } else {
            JSONObject owner = data.optJSONObject("owner");
            if (owner != null) {
                UserInfo userInfo = new UserInfo();
                userInfo.name = owner.optString("name");
                userInfo.avatar = owner.optString("face");
                userInfo.mid = owner.optLong("mid");
                userInfo.sign = "UP主";
                staff_list.add(userInfo);
            }
        }
        videoInfo.staff = staff_list;

        videoInfo.argueMsg = parseArgueMsg(data);

        try {
            if (data.has("redirect_url") && (!data.getString("redirect_url").isEmpty()) && (data.getString("redirect_url").contains("bangumi")))
                videoInfo.epid = Long.parseLong(data.getString("redirect_url").replace("https://www.bilibili.com/bangumi/play/ep", ""));
            else videoInfo.epid = -1;
        } catch (Exception e) {
            e.printStackTrace();
            videoInfo.epid = -1;
        }

        JSONObject ugc_season = data.optJSONObject("ugc_season");
        if (ugc_season != null) {
            videoInfo.collection = analyzeUgcSeason(ugc_season);
        }

        return videoInfo;
    }

    /**
     * 纯解析「争议信息」。
     *
     * <p>原实现是「判了 {@code argue_info} 非空，却用 {@code getString("argue_msg")}」：
     * 服务端出现过「有 {@code argue_info} 对象但缺 {@code argue_msg}」的形态，这时
     * {@code getString} 抛 {@code JSONException}，整页详情直接加载失败（Revival 1.2.5-BETA
     * 修过同一处崩溃）。这里缺字段一律按「没有争议信息」处理，返回空串而不是 null——
     * {@code VideoInfoFragment} 直接对 {@code argueMsg} 调 {@code isNotEmpty()}，null 会 NPE。
     *
     * @return 争议信息正文；无争议信息或字段缺失时返回空串（永不为 null）
     */
    public static String parseArgueMsg(JSONObject data) {
        if (data == null) return "";
        JSONObject argueInfo = data.optJSONObject("argue_info");
        if (argueInfo == null) return "";
        return argueInfo.optString("argue_msg");
    }

    public static String getWatching(long aid, long cid) throws IOException, JSONException {
        String url = "https://api.bilibili.com/x/player/online/total?aid=" + aid + "&cid=" + cid;
        JSONObject result = NetWorkUtil.getJson(url);
        if (result.has("data") && !result.isNull("data")) {
            JSONObject data = result.getJSONObject("data");
            if (data.has("total") && !data.isNull("total")) {
                if (data.get("total") instanceof String) return data.getString("total");
                else return StringUtil.toWan(data.getLong("total"));
            }
        }
        return "";
    }

    /**
     * 视频 AI 摘要的结果类别（反馈 #127）。
     *
     * <p>原先 {@code getVideoConclusion} 把四种互不相同的情况（HTTP/解析失败、{@code code != 0}、
     * 该视频本来就没有摘要、摘要是空串）压成同一个 {@code return null}，界面只能统一弹
     * 「获取视频摘要失败」——用户既分不清是账号被风控、这个视频不支持，还是网络出了问题，
     * 报障时也说不清。这里把类别单独拿出来，文案交给界面按类别决定。
     */
    public enum ConclusionKind {
        /** 成功，{@link ConclusionResult#text} 里有摘要正文。 */
        OK,
        /** 接口正常（code=0），但这个视频没有 AI 摘要：没有 model_result / result_type &lt; 1 / summary 为空。 */
        NO_SUMMARY,
        /** 接口拒绝：code 非 0（风控 -352/-412、未登录 -101、无权限、接口未开放等），原始码在 {@link ConclusionResult#code}。 */
        REJECTED,
        /** 拿到了响应但不是这个接口该有的形状（没有 code、code=0 却没有 data、data 不是对象）。 */
        FAILED
    }

    /**
     * 结构化返回：类别 + 原始 code + 摘要正文 + 服务端原话。
     *
     * <p>刻意不在这里放「给人看的文案」：API 层是纯函数，跟随 {@code app/src/test} 的 JVM 单测量跑，
     * 那个环境没有 Context（同 {@code ApiErrorText} 的说明）。文案统一在界面侧走
     * {@code UiText.of(...)} → {@code strings.xml}。
     */
    public static final class ConclusionResult {
        public final ConclusionKind kind;
        /** 服务端原始 code；{@link ConclusionKind#OK} / {@link ConclusionKind#NO_SUMMARY} 时为 0，{@link ConclusionKind#FAILED} 时为 -1。 */
        public final int code;
        /** 摘要正文，仅 {@link ConclusionKind#OK} 非空。 */
        public final String text;
        /** 服务端 message 原话（可能为空串，服务端多半不给中文原因）。 */
        public final String message;
        /** 章节提纲，可能为空列表（从来不返回 null）；只有 {@link ConclusionKind#OK} 才可能非空。 */
        public final List<ConclusionSection> sections;

        public ConclusionResult(ConclusionKind kind, int code, String text, String message) {
            this(kind, code, text, message, null);
        }

        public ConclusionResult(ConclusionKind kind, int code, String text, String message, List<ConclusionSection> sections) {
            this.kind = kind;
            this.code = code;
            this.text = text == null ? "" : text;
            this.message = message == null ? "" : message;
            this.sections = sections == null ? new ArrayList<>() : sections;
        }

        public boolean isSuccess() {
            return kind == ConclusionKind.OK;
        }

        /** 有没有可以展示的章节提纲（{@link #sections} 非空）。 */
        public boolean hasSections() {
            return !sections.isEmpty();
        }

        @Override
        public String toString() {
            return "ConclusionResult{kind=" + kind + ", code=" + code + ", message=" + message + "}";
        }
    }

    /**
     * AI 摘要的一个章节（{@code data.model_result.outline[]} 的元素）。
     *
     * <p>字段口径来自仓库内的公开接口快照 {@code bilibili-API/docs/video/summary.md}：
     * {@code title} 是分段标题、{@code timestamp} 是该段起始时间（秒）、
     * {@code part_outline} 是段内的要点数组。
     */
    public static final class ConclusionSection {
        /** 分段标题，服务端没给时是空串。 */
        public final String title;
        /** 本段起始时间，单位秒；服务端没给时为 0。 */
        public final int timestamp;
        /** 段内要点，可能为空列表（不会是 null）。 */
        public final List<ConclusionPoint> points;

        public ConclusionSection(String title, int timestamp, List<ConclusionPoint> points) {
            this.title = title == null ? "" : title;
            this.timestamp = timestamp;
            this.points = points == null ? new ArrayList<>() : points;
        }
    }

    /**
     * 章节里的一个带时间戳的要点（{@code outline[].part_outline[]} 的元素）。
     *
     * <p>{@link #timestamp} 是跳播用的时间点，单位秒。
     */
    public static final class ConclusionPoint {
        /** 要点内容（服务端写的一两句小结）。 */
        public final String content;
        /** 要点起始时间，单位秒；服务端没给时为 0。 */
        public final int timestamp;

        public ConclusionPoint(String content, int timestamp) {
            this.content = content == null ? "" : content;
            this.timestamp = timestamp;
        }
    }

    /**
     * 纯解析：接口 JSON → 结果类别。不碰网络、不碰 Android，可直接跑 JVM 单测。
     *
     * <p>全程 {@code opt*}：字段缺失 / 类型不对只降级、不抛 {@code JSONException}——
     * 旧实现里 {@code getJSONObject("model_result")} 遇到非对象会直接抛出去，整次点击只剩一个错误弹窗。
     *
     * @param result 接口原始响应；{@code null} 与「不是本接口形状」的响应都算 {@link ConclusionKind#FAILED}
     */
    public static ConclusionResult parseConclusion(JSONObject result) {
        if (result == null || !result.has("code") || result.isNull("code")) {
            return new ConclusionResult(ConclusionKind.FAILED, -1, "", "");
        }
        // 顶层 code 才是「请求本身」的结果：风控（-352/-412）、未登录（-101）都在这一层，
        // 且这时往往连 data 都没有。旧实现完全忽略它，于是这些情况都被误当成「没有摘要」。
        int code = result.optInt("code", -1);
        String message = result.optString("message", "");
        if (code != 0) {
            return new ConclusionResult(ConclusionKind.REJECTED, code, "", message);
        }

        JSONObject data = result.optJSONObject("data");
        if (data == null) {
            // code=0 却说没有 data（或 data 不是对象）：响应形状不对，不是「这个视频没摘要」
            return new ConclusionResult(ConclusionKind.FAILED, 0, "", message);
        }

        int dataCode = data.optInt("code", 0);
        if (dataCode != 0) {
            String detail = data.optString("message", "");
            return new ConclusionResult(ConclusionKind.REJECTED, dataCode, "", detail.isEmpty() ? message : detail);
        }

        JSONObject modelResult = data.optJSONObject("model_result");
        if (modelResult == null) {
            return new ConclusionResult(ConclusionKind.NO_SUMMARY, 0, "", message);
        }
        int resultType = modelResult.optInt("result_type", 0);
        String summary = modelResult.optString("summary", "");
        if (resultType < 1 || summary.trim().isEmpty()) {
            return new ConclusionResult(ConclusionKind.NO_SUMMARY, 0, "", message);
        }
        // result_type=1 只有摘要、没有提纲（outline 是空数组）；=2 才有提纲。
        // 两种都算 OK，界面按 sections 空不空决定要不要画章节区。
        return new ConclusionResult(ConclusionKind.OK, 0, summary, message,
                parseConclusionSections(modelResult.optJSONArray("outline")));
    }

    /**
     * 解析章节提纲 {@code model_result.outline}。
     *
     * <p>字段口径见公开快照 {@code bilibili-API/docs/video/summary.md}：每个元素
     * {@code {title, timestamp, part_outline}}，{@code part_outline} 的元素是
     * {@code {timestamp, content}}，两处 timestamp 都是<b>秒</b>。
     *
     * <p>降级策略：不用 {@code get*()}(遇到类型不对会抛)，缺字段按默认值走——
     * 提要被服务端改成别的形状时，界面最多少几行，不能整次点击变成错误弹窗。
     * {@code content} 为空的要点直接丢掉（没法点也没法读）。
     */
    private static List<ConclusionSection> parseConclusionSections(JSONArray outline) {
        List<ConclusionSection> sections = new ArrayList<>();
        if (outline == null || outline.length() == 0) return sections;
        for (int i = 0; i < outline.length(); i++) {
            JSONObject item = outline.optJSONObject(i);
            if (item == null) continue;
            String title = item.optString("title", "");
            int sectionTime = item.optInt("timestamp", 0);
            List<ConclusionPoint> points = new ArrayList<>();
            JSONArray partOutline = item.optJSONArray("part_outline");
            if (partOutline != null) {
                for (int j = 0; j < partOutline.length(); j++) {
                    JSONObject point = partOutline.optJSONObject(j);
                    if (point == null) continue;
                    String content = point.optString("content", "");
                    if (content.trim().isEmpty()) continue;
                    points.add(new ConclusionPoint(content, point.optInt("timestamp", 0)));
                }
            }
            // 标题和要点都空的一段没有任何可展示内容，扔掉
            if (title.trim().isEmpty() && points.isEmpty()) continue;
            sections.add(new ConclusionSection(title, sectionTime, points));
        }
        return sections;
    }

    /**
     * 取视频 AI 摘要。
     *
     * <p>网络层异常（{@link IOException}）与真正的 JSON 解析异常仍然往外抛，交给界面的
     * {@code MsgUtil.err(...)} 按「网络错误 / 数据解析错误」分别提示（那里还能带上堆栈与证书时间提示）；
     * 拿到了响应但内容不是预期的形状，则由 {@link #parseConclusion(JSONObject)} 归到
     * {@link ConclusionKind#FAILED}。
     */
    public static ConclusionResult getVideoConclusion(long aid, String bvid, long cid, long upMid) throws IOException, JSONException {
        // 公开快照里 aid / bvid 是二选一，up_mid 可选；实测可用的请求也只带这三样，
        // 所以有 bvid 就只发 bvid，不把 aid 一起塞进去。
        StringBuilder url = new StringBuilder("https://api.bilibili.com/x/web-interface/view/conclusion/get?");
        if (bvid != null && !bvid.isEmpty()) {
            url.append("bvid=").append(bvid);
        } else {
            url.append("aid=").append(aid);
        }
        url.append("&cid=").append(cid);
        if (upMid > 0) url.append("&up_mid=").append(upMid);
        return parseConclusion(NetWorkUtil.getJsonWithTimeoutRetry(ConfInfoApi.signWBI(url.toString())));
    }

}
