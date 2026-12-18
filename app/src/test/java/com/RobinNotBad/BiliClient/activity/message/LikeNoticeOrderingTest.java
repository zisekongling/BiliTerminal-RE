package com.RobinNotBad.BiliClient.activity.message;

import com.RobinNotBad.BiliClient.model.MessageCard;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LikeNoticeOrderingTest {
    private static MessageCard card(long id, long likedAt) {
        MessageCard card = new MessageCard();
        card.id = id;
        card.timeStamp = likedAt;
        return card;
    }

    private static List<Long> ids(List<MessageCard> cards) {
        List<Long> ids = new ArrayList<>();
        for (MessageCard card : cards) ids.add(card.id);
        return ids;
    }

    @Test
    public void firstPageOrdersByLikeTimeNotId() {
        List<MessageCard> loaded = new ArrayList<>();
        List<MessageCard> incoming = Arrays.asList(card(10, 100), card(2, 300), card(8, 200));
        assertFalse(LikeNoticeOrdering.appendPage(loaded, incoming));
        assertEquals(Arrays.asList(2L, 8L, 10L), ids(loaded));
        assertEquals(Arrays.asList(10L, 2L, 8L), ids(incoming));
    }

    @Test
    public void newerCardFromLaterPageMovesUpAndTiesStayStable() {
        List<MessageCard> loaded = new ArrayList<>(Arrays.asList(card(1, 300), card(4, 200)));
        assertTrue(LikeNoticeOrdering.appendPage(loaded, Arrays.asList(card(3, 200), card(2, 400))));
        assertEquals(Arrays.asList(2L, 1L, 4L, 3L), ids(loaded));
    }

    @Test
    public void olderPageOnlyNeedsTailInsertion() {
        List<MessageCard> loaded = new ArrayList<>(Arrays.asList(card(1, 300), card(2, 200)));
        assertFalse(LikeNoticeOrdering.appendPage(loaded, Arrays.asList(card(3, 100), card(4, 200))));
        assertEquals(Arrays.asList(1L, 2L, 4L, 3L), ids(loaded));
        assertFalse(LikeNoticeOrdering.appendPage(loaded, Collections.emptyList()));
        assertEquals(4, loaded.size());
    }
}
