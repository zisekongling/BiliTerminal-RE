package com.RobinNotBad.BiliClient.api;

import org.json.JSONObject;

/** 当前评论主题的公开展示规则；只认主楼列表的明确字段，不从计数、空列表或输入框文案推测。 */
public enum ReplySectionMode {
    UNKNOWN, NORMAL, CURATED, CLOSED;

    public static ReplySectionMode fromListResponse(JSONObject envelope) {
        if (envelope == null) return UNKNOWN;
        Object code = envelope.opt("code");
        if (!(code instanceof Integer || code instanceof Long)) return UNKNOWN;
        long value = ((Number) code).longValue();
        if (value == 12002) return CLOSED;
        if (value != 0) return UNKNOWN;
        JSONObject data = envelope.optJSONObject("data");
        JSONObject control = data == null ? null : data.optJSONObject("control");
        Object selected = control == null ? null : control.opt("web_selection");
        if (Boolean.TRUE.equals(selected)) return CURATED;
        if (Boolean.FALSE.equals(selected)) return NORMAL;
        return UNKNOWN;
    }
}
