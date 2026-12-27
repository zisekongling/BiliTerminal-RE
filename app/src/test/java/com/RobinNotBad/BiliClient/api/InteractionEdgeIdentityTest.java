package com.RobinNotBad.BiliClient.api;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

/** Root lookup omits edge_id on the request; history must never substitute a sibling with the same cid. */
public class InteractionEdgeIdentityTest {
    private long edge(String input) throws Exception {
        return InteractionVideoApi.parseInteractionData(new JSONObject(input)).edgeId;
    }

    @Test public void canonicalResponseEdgeWins() throws Exception {
        assertEquals(7L, edge("{edge_id:7,story_list:[{edge_id:8,cid:12,is_current:1}]}"));
    }
    @Test public void rootResolvesOnlyFromExplicitCurrentStoryEntry() throws Exception {
        assertEquals(8L, edge("{story_list:[{edge_id:7,cid:12},{edge_id:8,cid:12,is_current:1}]}"));
    }
    @Test public void unknownOrConflictingRootStaysUnresolved() throws Exception {
        assertEquals(0L, edge("{story_list:[{edge_id:7,cid:12},{edge_id:8,cid:12}]}"));
        assertEquals(0L, edge("{story_list:[{edge_id:7,is_current:1},{edge_id:8,is_current:1}]}"));
    }
}
