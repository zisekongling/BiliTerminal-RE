package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** [CardStyle] 的纯函数用例（反馈 #481：视频卡片样式两档）。 */
class CardStyleTest {

    @Before
    fun setUp() {
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
    }

    @Test
    fun default_isCompact() {
        assertEquals(CardStyle.COMPACT, CardStyle.DEFAULT)
        assertEquals(CardStyle.COMPACT, CardStyle.current())
    }

    @Test
    fun unknownValue_fallsBackToDefault() {
        assertEquals(CardStyle.COMPACT, CardStyle.normalize(null))
        assertEquals(CardStyle.COMPACT, CardStyle.normalize(""))
        assertEquals(CardStyle.COMPACT, CardStyle.normalize("huge"))
    }

    @Test
    fun knownValue_isKept() {
        assertEquals(CardStyle.BIG, CardStyle.normalize(CardStyle.BIG))
        assertEquals(CardStyle.COMPACT, CardStyle.normalize(CardStyle.COMPACT))
    }

    @Test
    fun isBig_onlyForBig() {
        assertTrue(CardStyle.isBig(CardStyle.BIG))
        assertFalse(CardStyle.isBig(CardStyle.COMPACT))
        // 野值按默认档处理，不能因为存档被手改就换成大图
        assertFalse(CardStyle.isBig("garbage"))
    }

    @Test
    fun current_readsSavedValue() {
        SharedPreferencesUtil.putStringSync(CardStyle.KEY, CardStyle.BIG)
        assertEquals(CardStyle.BIG, CardStyle.current())
        assertTrue(CardStyle.isBig())
    }

    @Test
    fun valuesAndDisplayNames_matchOneToOne() {
        assertEquals(CardStyle.VALUES.size, CardStyle.DISPLAY_NAMES.size)
        assertEquals(listOf(CardStyle.COMPACT, CardStyle.BIG), CardStyle.VALUES)
    }
}
