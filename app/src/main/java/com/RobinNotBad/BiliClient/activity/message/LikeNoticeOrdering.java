package com.RobinNotBad.BiliClient.activity.message;

import com.RobinNotBad.BiliClient.model.MessageCard;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** 只改变已加载点赞卡片的展示顺序，不参与接口游标计算。 */
public final class LikeNoticeOrdering {
    private static final Comparator<MessageCard> NEWEST_FIRST =
            (left, right) -> Long.compare(right.timeStamp, left.timeStamp);

    private LikeNoticeOrdering() {}

    /**
     * 合并一页到已按点赞时间降序排列的列表。同秒记录保留接口顺序。
     * 返回 true 表示已展示的卡片可能移动，不能只通知尾部插入。
     */
    public static boolean appendPage(List<MessageCard> loaded, List<MessageCard> incoming) {
        if (incoming.isEmpty()) return false;
        int start = loaded.size();
        long previousLastTime = start == 0 ? Long.MAX_VALUE : loaded.get(start - 1).timeStamp;
        boolean reordered = false;
        for (MessageCard card : incoming) {
            if (card.timeStamp > previousLastTime) {
                reordered = true;
                break;
            }
        }
        loaded.addAll(incoming);
        // 通常只排序本页，不重排手表上已经展示的位置。
        Collections.sort(reordered ? loaded : loaded.subList(start, loaded.size()), NEWEST_FIRST);
        return reordered;
    }
}
