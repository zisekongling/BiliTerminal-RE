package com.RobinNotBad.BiliClient.util;

import android.content.SharedPreferences;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * 消息页「未读通知作者」的本地已读账本。
 *
 * <p>B 站没有按作者标读的接口；点开某位作者的未读详情后，把实际展示过的通知 key
 * 记在这里，之后同账号再聚合时排除它们。key 里同时带通知类型、条目 id 与作者 mid，
 * 因而清零一位作者不会影响同一条聚合通知里的其他作者。账本按账号 mid 隔离。
 */
public final class MessageAuthorReadStore {
    private static final String PREFIX = "message_author_read_v1_";

    private MessageAuthorReadStore() {
    }

    private static String storageKey() {
        long mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L);
        return PREFIX + mid;
    }

    /** 返回可修改的副本；SharedPreferences 返回的 Set 不允许直接改动。 */
    public static synchronized Set<String> getAcknowledged() {
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        if (prefs == null) return new HashSet<>();
        try {
            Set<String> saved = prefs.getStringSet(storageKey(), null);
            return saved == null ? new HashSet<String>() : new HashSet<>(saved);
        } catch (ClassCastException corrupt) {
            // 偏好类型损坏视作没有本地已读记录，不让消息页因此打不开。
            return new HashSet<>();
        }
    }

    public static synchronized void acknowledge(Collection<String> keys) {
        if (keys == null || keys.isEmpty()) return;
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        if (prefs == null) return;
        Set<String> saved = getAcknowledged();
        if (!saved.addAll(keys)) return;
        prefs.edit().putStringSet(storageKey(), saved).apply();
    }

    public static synchronized void clear() {
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        if (prefs != null) prefs.edit().remove(storageKey()).apply();
    }
}
