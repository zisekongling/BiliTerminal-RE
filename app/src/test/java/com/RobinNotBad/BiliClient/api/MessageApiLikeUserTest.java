package com.RobinNotBad.BiliClient.api;
import com.RobinNotBad.BiliClient.model.UserInfo;
import org.json.JSONObject;
import org.json.JSONException;
import org.junit.Test;
import static org.junit.Assert.*;

/** Likes identity remains strict; unused profile metadata must not abort a complete page. */
public class MessageApiLikeUserTest {
    private JSONObject author() throws Exception {
        return new JSONObject("{\"mid\":123,\"nickname\":\"fixture\",\"avatar\":\"https://i0.hdslb.com/fixture.jpg\",\"follow\":true}");
    }
    @Test public void existingFanCountIsPreserved() throws Exception {
        UserInfo result = MessageApi.parseLikeUser(author().put("fans",72));
        assertEquals(72,result.fans);
        assertTrue(result.followed);
        assertEquals(123L,result.mid);
    }
    @Test public void absentAndNullFanCountKeepVerifiedIdentity() throws Exception {
        for (JSONObject user : new JSONObject[]{author(),author().put("fans",JSONObject.NULL)}) {
            UserInfo result = MessageApi.parseLikeUser(user);
            assertEquals(123L,result.mid);
            assertEquals("fixture",result.name);
            assertEquals("https://i0.hdslb.com/fixture.jpg",result.avatar);
            assertTrue(result.followed);
            assertEquals(0,result.fans);
        }
    }
    @Test(expected=JSONException.class) public void missingMidStillRejectsUnknownIdentity() throws Exception {
        JSONObject user=author().put("fans",1);
        user.remove("mid");
        MessageApi.parseLikeUser(user);
    }
}
