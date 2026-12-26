package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.util.MySpaceConfig
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecentInteractionApiTest {
    private val card = """{"aid":123,"bvid":"BVexample","title":"示例","duration":42,"owner":{"mid":8,"name":"作者"}}"""

    @Test fun likedObjectAndCoinArrayBothOpenAsVideoCards() {
        val liked = RecentInteractionApi.parse(JSONObject("""{"code":0,"data":{"list":[$card]}}""")).single()
        val coined = RecentInteractionApi.parse(JSONObject("""{"code":0,"data":[$card]}""")).single()
        for (row in listOf(liked, coined)) {
            assertEquals(123L, row.aid)
            assertEquals("BVexample", row.bvid)
            assertEquals("示例", row.title)
            assertEquals("作者", row.upName)
            assertEquals(8L, row.upMid)
            assertEquals(42L, row.duration)
        }
    }

    @Test fun trueEmptyIsNotPrivateOrInvalid() {
        for (data in listOf("[]", """{"list":[]}"""))
            assertTrue(RecentInteractionApi.parse(JSONObject("""{"code":0,"data":$data}""")).isEmpty())
        for (data in listOf("null", "{}", """[{}]"""))
            assertThrows(JSONException::class.java) { RecentInteractionApi.parse(JSONObject("""{"code":0,"data":$data}""")) }
    }

    @Test fun identityAndPermissionFailuresAreNotEmptyHistory() {
        for (code in listOf(-101, 53013, -403, -352)) {
            val e = assertThrows(BiliApiException::class.java) {
                RecentInteractionApi.parse(JSONObject("""{"code":$code,"data":null}"""))
            }
            assertEquals(code, e.code)
        }
    }

    @Test fun resultOrderIsPreservedAndDuplicateCardsCannotCollide() {
        val other = card.replace("123", "321")
        val rows = RecentInteractionApi.parse(JSONObject("""{"code":0,"data":[$other,{},$card,$other]}"""))
        assertEquals(listOf(321L, 123L), rows.map { it.aid })
    }

    @Test fun onlyCurrentAuthenticatedAccountMayLoad() {
        assertTrue(RecentInteractionApi.ownsSession(1, 1L, true))
        assertFalse(RecentInteractionApi.ownsSession(1, 2L, true))
        assertFalse(RecentInteractionApi.ownsSession(0, 0L, true))
        assertFalse(RecentInteractionApi.ownsSession(1, null, true))
        assertFalse(RecentInteractionApi.ownsSession(1, 1L, false))
    }

    @Test fun addsEntryPointsWithoutResettingExistingLayout() {
        val keys = RecentInteractionApi.Kind.values().map { it.key }
        val previous = MySpaceConfig.allItems() - keys.toSet()
        val layout = MySpaceConfig.resolve(previous.first(), MySpaceConfig.serialize(previous.drop(1)))
        assertEquals(listOf(previous.first()) + keys, layout.main)
        assertEquals(previous.drop(1), layout.more)
    }
}
