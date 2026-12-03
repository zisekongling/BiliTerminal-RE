package com.RobinNotBad.BiliClient.model;

import java.util.List;

public class MessageCard {

    public static final int GET_TYPE_REPLY = 0;
    public static final int GET_TYPE_AT = 1;
    public static final int GET_TYPE_LIKE = 2;

    public long id;
    public List<UserInfo> user;
    public long timeStamp = 0;
    public String timeDesc = "";
    public String content;
    public VideoCard videoCard = null;
    public Reply replyInfo = null;
    public Reply dynamicInfo = null;
    public long subjectId;
    public int businessId;
    public String itemType;
    public int getType;
    public long sourceId;
    public long rootId;
    public long targetId;

    /**
     * 消息条目自带的跳转链接（msgfeed 的 `uri` / `native_uri`）。
     * 26.12.03 修「动态条目点详情跳不过去」时加的：动态评论条目的 subject_id 是评论主体 oid，
     * 与新式图文动态的 opus id 不是一个数，跳转目标只能以这两条链接为准（见 MessageJumpTarget）。
     */
    public String jumpUri = "";
    public String jumpNativeUri = "";

    /**
     * 系统通知的已读游标（sys-msg 的 cursor）。
     * 26.11.23：原来没解析，系统消息只能看不能标已读。
     */
    public long cursor = 0;

    public static class Cursor {
        public final boolean is_end;
        public final long id;
        public final long time;

        public Cursor(boolean is_end, long id, long time) {
            this.is_end = is_end;
            this.id = id;
            this.time = time;
        }
    }
}
