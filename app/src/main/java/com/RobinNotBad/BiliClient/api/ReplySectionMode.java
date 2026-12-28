package com.RobinNotBad.BiliClient.api;

import org.json.JSONObject;

/**
 * 当前评论主题的公开展示规则；只认主楼列表的明确字段，不从计数、空列表或输入框文案推测。
 *
 * <p>{@link #CLOSED} 对应当前视频的评论功能关闭（服务端 12002），
 * {@link #CLOSED_BY_UP} 对应 UP 主主动关闭评论区（服务端 12061），两者在评论页要给不同提示。
 */
public enum ReplySectionMode {
    UNKNOWN, NORMAL, CURATED, CLOSED, CLOSED_BY_UP;

    public static ReplySectionMode fromListResponse(JSONObject envelope) {
        if (envelope == null) return UNKNOWN;
        Object code = envelope.opt("code");
        if (!(code instanceof Integer || code instanceof Long)) return UNKNOWN;
        long value = ((Number) code).longValue();
        if (value == 12002) return CLOSED;
        if (value == 12061) return CLOSED_BY_UP;
        if (value != 0) return UNKNOWN;
        JSONObject data = envelope.optJSONObject("data");
        JSONObject control = data == null ? null : data.optJSONObject("control");
        Object selected = control == null ? null : control.opt("web_selection");
        if (Boolean.TRUE.equals(selected)) return CURATED;
        if (Boolean.FALSE.equals(selected)) return NORMAL;
        return UNKNOWN;
    }

    /** 评论区是否已经关闭（平台关闭当前视频评论功能，或 UP 主关闭评论区）。 */
    public boolean isClosed() {
        return this == CLOSED || this == CLOSED_BY_UP;
    }

    /**
     * 精选/筛选评论时，输入框应显示的服务端提示（data.control.root_input_text）。
     *
     * <p>只在 {@code web_selection} 明确为 true 时读取：普通视频的 root_input_text 是随机引导语，
     * 不能拿来当评论状态；服务端没给或为空白时返回 null，由界面决定是否使用默认文案。
     */
    public static String inputHintFromListResponse(JSONObject envelope) {
        if (envelope == null) return null;
        Object code = envelope.opt("code");
        if (!(code instanceof Integer || code instanceof Long)) return null;
        if (((Number) code).longValue() != 0) return null;
        JSONObject data = envelope.optJSONObject("data");
        JSONObject control = data == null ? null : data.optJSONObject("control");
        if (control == null || !Boolean.TRUE.equals(control.opt("web_selection"))) return null;
        Object text = control.opt("root_input_text");
        if (!(text instanceof String)) return null;
        String trimmed = ((String) text).trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
