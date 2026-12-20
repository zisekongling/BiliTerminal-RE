package com.RobinNotBad.BiliClient.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 某位作者当前未读通知的聚合结果。
 *
 * <p>一条通知只有一个作者时计 1；点赞卡片里聚合了多位作者时，每位作者各计各的
 * 那一条赞。{@link #keys} 是尚未点开的具体通知，既用于本地已读去重，也用于
 * 详情页加载成功后只登记这一位作者的这些通知。
 */
public final class MessageAuthorUnread {
    public final long mid;
    public final String name;
    public final String avatar;
    public final int count;
    public final long latestTime;
    public final List<MessageCard> notices;
    public final List<String> keys;

    private MessageAuthorUnread(MutableGroup group) {
        this.mid = group.author.mid;
        this.name = group.author.name == null || group.author.name.trim().isEmpty()
                ? String.valueOf(group.author.mid) : group.author.name;
        this.avatar = group.author.avatar == null ? "" : group.author.avatar;
        this.count = group.keys.size();
        this.latestTime = group.latestTime;
        this.notices = group.notices;
        this.keys = group.keys;
    }

    /**
     * 聚合三类未读。传入集合只读，不会修改调用方数据。
     *
     * <p>回复、@ 的响应没有单条已读字段，按各自 unread 数量取最新 N 条；
     * 点赞以 {@code like_time > lastViewAt} 判新（时间单位均为秒）。
     * 缺少 lastViewAt 时退回按点赞 unread 数量取最新条目，避免整段点赞丢失。
     */
    public static List<MessageAuthorUnread> build(
            int replyUnread, List<MessageCard> replies,
            int atUnread, List<MessageCard> ats,
            int likeUnread, long likeLastViewAt, List<MessageCard> likes,
            Set<String> acknowledged) {
        Map<Long, MutableGroup> grouped = new LinkedHashMap<>();

        int replyTake = Math.max(0, replyUnread);
        if (replies != null) {
            for (int i = 0; i < replies.size() && replyTake > 0; i++) {
                MessageCard card = replies.get(i);
                if (card == null) continue;
                UserInfo author = firstUser(card);
                if (author == null) continue;
                // 条数窗口由服务端 unread 决定，本地已读只影响是否展示，不能把窗口往后挪。
                replyTake--;
                add(grouped, author, card, "r:" + card.id + ":" + author.mid, acknowledged);
            }
        }

        int atTake = Math.max(0, atUnread);
        if (ats != null) {
            for (int i = 0; i < ats.size() && atTake > 0; i++) {
                MessageCard card = ats.get(i);
                if (card == null) continue;
                UserInfo author = firstUser(card);
                if (author == null) continue;
                atTake--;
                add(grouped, author, card, "a:" + card.id + ":" + author.mid, acknowledged);
            }
        }

        int likeTake = Math.max(0, likeUnread);
        if (likes != null) {
            for (int i = 0; i < likes.size() && likeTake > 0; i++) {
                MessageCard card = likes.get(i);
                if (card == null || card.user == null) continue;
                if (likeLastViewAt >= 0 && card.timeStamp <= likeLastViewAt) continue;
                for (int j = 0; j < card.user.size() && likeTake > 0; j++) {
                    UserInfo author = card.user.get(j);
                    if (author == null) continue;
                    likeTake--;
                    // 点赞卡片会随新增点赞更新聚合名单与时间；把时间纳入 key，
                    // 避免点过一次后，同一条卡片的新点赞也被旧本地账本一起压掉。
                    add(grouped, author, card,
                            "l:" + card.id + ":" + author.mid + ":" + card.timeStamp, acknowledged);
                }
            }
        }

        List<MessageAuthorUnread> result = new ArrayList<>();
        for (MutableGroup group : grouped.values()) {
            if (group.keys.isEmpty()) continue;
            Collections.sort(group.notices, new Comparator<MessageCard>() {
                @Override
                public int compare(MessageCard left, MessageCard right) {
                    int byTime = Long.compare(right.timeStamp, left.timeStamp);
                    return byTime != 0 ? byTime : Long.compare(right.id, left.id);
                }
            });
            result.add(new MessageAuthorUnread(group));
        }
        Collections.sort(result, new Comparator<MessageAuthorUnread>() {
            @Override
            public int compare(MessageAuthorUnread left, MessageAuthorUnread right) {
                int byCount = Integer.compare(right.count, left.count);
                if (byCount != 0) return byCount;
                int byTime = Long.compare(right.latestTime, left.latestTime);
                return byTime != 0 ? byTime : Long.compare(left.mid, right.mid);
            }
        });
        return result;
    }

    private static UserInfo firstUser(MessageCard card) {
        if (card.user == null) return null;
        for (UserInfo user : card.user) {
            if (user != null) return user;
        }
        return null;
    }

    private static boolean add(Map<Long, MutableGroup> grouped, UserInfo author,
                               MessageCard card, String key, Set<String> acknowledged) {
        if (acknowledged != null && acknowledged.contains(key)) return false;
        MutableGroup group = grouped.get(author.mid);
        if (group == null) {
            group = new MutableGroup(author);
            grouped.put(author.mid, group);
        }
        if (group.keys.contains(key)) return false;
        group.keys.add(key);
        group.notices.add(card.copyForAuthor(author));
        if (card.timeStamp > group.latestTime) group.latestTime = card.timeStamp;
        return true;
    }

    private static final class MutableGroup {
        final UserInfo author;
        final List<String> keys = new ArrayList<>();
        final List<MessageCard> notices = new ArrayList<>();
        long latestTime = 0;

        MutableGroup(UserInfo author) {
            this.author = author;
        }
    }
}
