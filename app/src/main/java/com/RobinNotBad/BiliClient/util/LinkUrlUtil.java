package com.RobinNotBad.BiliClient.util;

import android.content.Context;
import android.util.Pair;

import com.RobinNotBad.BiliClient.BiliTerminal;

import java.net.URLDecoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LinkUrlUtil {
    public static final int TYPE_USER = -1;
    public static final int TYPE_WEB_URL = 0;
    public static final int TYPE_BVID = 1;
    public static final int TYPE_AVID = 2;
    public static final int TYPE_CVID = 3;
    public static final int TYPE_UID = 4;
    /** 话题（{@code #话题名#}）。val 形如 {@code https://m.bilibili.com/topic-detail?topic_id=1305890}。 */
    public static final int TYPE_TOPIC = 5;
    /** 音频区 au 号（{@code au123}）。 */
    public static final int TYPE_AU = 6;
    public static final Pattern BV_PATTERN = Pattern.compile("BV[A-Za-z0-9]{10}");
    /**
     * av/cv 号早已不是 10 位：实测 av117626000967610 共 15 位数字，早期写的 {1,10} 只吃到前 10 位，
     * 拿着截断后的号去请求，服务端回 -404「啥都木有」，用户看到「获取信息失败」（26.11.29 实测）。
     * 上限放宽到 15 位：现网号段最长 12 位，留 3 位余量，同时不会把号后面的非数字字符吞进来。
     */
    public static final Pattern AV_PATTERN = Pattern.compile("av\\d{1,15}");
    /**
     * 音频区 au 号。用字母数字边界避免从普通英文单词里误抠出 au 号；
     * 大小写都认，长度上限与 av/cv 一致。
     */
    public static final Pattern AU_PATTERN = Pattern.compile("(?i)(?<![A-Za-z0-9])au\\d{1,15}(?!\\d)");
    public static final Pattern CV_PATTERN = Pattern.compile("cv\\d{1,15}");
    public static final Pattern UID_PATTERN = Pattern.compile("^(?i)uid\\d+$");
    /** 从话题跳转链接里抠出 topic_id，形如 {@code .../topic-detail?topic_id=1305890&topic_name=xx}。 */
    public static final Pattern TOPIC_ID_PATTERN = Pattern.compile("[?&]topic_id=(\\d+)");
    /** 动态正文话题节点的跳转域名：26.10.19 实测全站动态列表/动态详情下发的都是这个站内搜索链接。 */
    public static final String TOPIC_SEARCH_DOMAIN = "search.bilibili.com";
    /** 从站内搜索链接里抠出 keyword 参数（未解码，形如 {@code keyword=%E7%BB%9D%E5%8C%BA%E9%9B%B6}）。 */
    public static final Pattern SEARCH_KEYWORD_PATTERN = Pattern.compile("[?&]keyword=([^&]*)");

    /**
     * 从话题跳转链接里解析 topic_id。
     *
     * 话题的 {@code jump_url} 形如
     * {@code https://m.bilibili.com/topic-detail?topic_id=1305890&topic_name=%E5%A4%A9%E4%BE%9D...}，
     * 我们只需要 {@code topic_id} 就能进站内话题页（{@code DynamicTopicActivity}）。
     * 解析不出来返回 0，调用方据此退化处理。
     */
    public static long parseTopicId(String jumpUrl) {
        if (jumpUrl == null) return 0L;
        Matcher matcher = TOPIC_ID_PATTERN.matcher(jumpUrl);
        if (!matcher.find()) return 0L;
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /** 从文本或链接里抠出音频区 auid；解析不出来返回 0。纯函数，便于 JVM 单测。 */
    public static long parseAudioId(String text) {
        if (text == null) return 0L;
        Matcher matcher = AU_PATTERN.matcher(text);
        if (!matcher.find()) return 0L;
        String value = matcher.group();
        try {
            return Long.parseLong(value.substring(2));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /**
     * 从话题节点的 jump_url 里解析「去搜索」用的关键词。
     *
     * <p><b>为什么需要它</b>：26.10.19 用真实登录态把 {@code feed/all} 与 {@code detail} 两条接口
     * 的富文本节点全扫了一遍，{@code RICH_TEXT_NODE_TYPE_TOPIC} 的 jump_url **只有一种形态**
     * {@code //search.bilibili.com/all?keyword=%E7%BB%9D%E5%8C%BA%E9%9B%B6}——既没有 topic_id
     * 也没有 rid。所以 {@link #parseTopicId} 必然返回 0，光靠它话题永远点不动。
     * 取不出 topic_id 时按服务端给的语义去站内搜索，是唯一与网页行为一致的落点
     * （"话题名反查 topic_id"实测不可行：{@code x/topic/pub/search} 只有模糊搜索，绝区零/星塔旅人
     * 这类主话题都搜不到精确同名；{@code x/topic/web/details/top} 必须传 id）。
     *
     * <p>解析不出（空串、不是 search.bilibili.com 的链接、没有 keyword、解码失败）统一返回空串，
     * 调用方据此退化成「只上色不可点」。
     */
    public static String parseTopicSearchKeyword(String jumpUrl) {
        if (jumpUrl == null || jumpUrl.isEmpty()) return "";
        if (!jumpUrl.contains(TOPIC_SEARCH_DOMAIN)) return "";
        Matcher matcher = SEARCH_KEYWORD_PATTERN.matcher(jumpUrl);
        if (!matcher.find()) return "";
        try {
            String keyword = URLDecoder.decode(matcher.group(1), "UTF-8").trim();
            return keyword;
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 解析网页链接并跳进站内页面；解析不出来时交给系统浏览器（页面内点击的既有行为）。
     *
     * @see #handleWebURL(Context, String, boolean)
     */
    public static void handleWebURL(Context context, String text) {
        handleWebURL(context, text, true);
    }

    /**
     * 解析外部链接并跳进站内页面。
     *
     * <p>判定在 util/DeepLinkRoute、执行在 util/DeepLinkDispatcher：深链入口（GetIntentActivity）与
     * 页面内点击（私信、评论、搜索框）从此共用同一套解析，不再各自维护一份「把 URL 最后一段当 id」的
     * 逻辑——那正是 bilibili://video/BV… 打不开、space.bilibili.com/123/video 变成 UIDvideo 的根因。
     *
     * @param fallbackToBrowser 解析不出来时是否退化成「交给系统浏览器打开」。
     *                          页面内点击要 true；**导出的深链入口必须 false**——那边本来就在响应
     *                          ACTION_VIEW，再 startActivity 一次会把我们自己的 intent-filter 再命中一遍，
     *                          用户看到的只会是「点了没反应」（反馈 #322）。
     * @return true = 已跳进站内页面，或已交给短链解析（稍后在回调里再跳）；false = 这个链接没能识别
     */
    public static boolean handleWebURL(Context context, String text, boolean fallbackToBrowser) {
        return DeepLinkDispatcher.open(context, text, fallbackToBrowser);
    }

    /**
     * 搜索框长按的「识别并跳转」。
     *
     * 顺序是**链接优先、裸 ID 兜底**：先用 [DeepLinkInput] 从整段文本里抠出链接（bilibili:// 原生 scheme、
     * 带协议 / 省掉协议的站内地址与短链、`【标题-哔哩哔哩】 https://b23.tv/…` 这种分享文案），
     * 交 [DeepLinkDispatcher] 走与外部深链入口同一套路由；抠不出链接才退回裸 ID（BV / av / cv / uid）。
     *
     * 26.11.30 之前这里先抠 BV 号、链接那条正则只认 `(https?|ftp|file)://`，于是
     * `bilibili://space/123`、`b23.tv/xxx`、带中文的整段分享文案粘进搜索框都**毫无反应、也没有提示**。
     *
     * @return true = 已跳转（或已交给短链解析 / 系统浏览器）；false = 这段文本里没有可识别的目标
     */
    public static boolean handleId(Context context, String text) {
        String link = DeepLinkInput.extractLink(text);
        // 传 true：这是页面内的长按入口，认不出的站外网址交系统浏览器（与改动前的两参版本行为一致）
        if (link != null && handleWebURL(context, link, true)) return true;

        Pair<String, Integer> parse = parseId(text);
        if (parse == null) return false;

        String val = parse.first;
        int type = parse.second;
        switch (type) {
            case TYPE_BVID:
                TerminalContext.getInstance().enterVideoDetailPage(context, val);
                return true;
            case TYPE_AVID:
                TerminalContext.getInstance().enterVideoDetailPage(context, Long.parseLong(val.replace("av", "")));
                return true;
            case TYPE_CVID:
                TerminalContext.getInstance().enterArticleDetailPage(context, Long.parseLong(val.replace("cv", "")));
                return true;
            case TYPE_UID:
                BiliTerminal.jumpToUser(context, Long.parseLong(val.replaceFirst("(?i)^uid", "")));
                return true;
            case TYPE_AU: {
                long sid = parseAudioId(val);
                if (sid <= 0L) return false;
                TerminalContext.getInstance().enterAudioPage(context, sid);
                return true;
            }
            case TYPE_WEB_URL:
                return handleWebURL(context, val, true);
            default:
                return false;
        }
    }

    private static Pair<String, Integer> parseId(String item) {
        Matcher matcher;

        matcher = BV_PATTERN.matcher(item);
        if (matcher.find()) {
            return new Pair<>(matcher.group(), TYPE_BVID);
        }

        matcher = AV_PATTERN.matcher(item);
        if (matcher.find()) {
            return new Pair<>(matcher.group(), TYPE_AVID);
        }

        matcher = AU_PATTERN.matcher(item);
        if (matcher.find()) {
            return new Pair<>(matcher.group(), TYPE_AU);
        }

        matcher = CV_PATTERN.matcher(item);
        if (matcher.find()) {
            return new Pair<>(matcher.group(), TYPE_CVID);
        }

        matcher = UID_PATTERN.matcher(item);
        if (matcher.find()) {
            return new Pair<>(matcher.group(), TYPE_UID);
        }

        matcher = Pattern.compile("(https?|ftp|file)://[-A-Za-z0-9+&@#/%?=~_|!:,.;]+[-A-Za-z0-9+&@#/%=~_|]").matcher(item);
        if (matcher.find()) {
            return new Pair<>(matcher.group(), TYPE_WEB_URL);
        }

        return null;
    }
}
