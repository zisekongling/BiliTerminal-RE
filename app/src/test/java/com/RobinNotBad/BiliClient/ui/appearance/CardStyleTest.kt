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
        assertEquals(CardStyle.BILI, CardStyle.normalize(CardStyle.BILI))
    }

    @Test
    fun isBili_onlyForBili() {
        assertTrue(CardStyle.isBili(CardStyle.BILI))
        assertFalse(CardStyle.isBili(CardStyle.COMPACT))
        assertFalse(CardStyle.isBili(CardStyle.BIG))
        // 「还原B站」是新增档、不是默认档：老用户存档不变，读到野值也不许落到这里
        assertFalse(CardStyle.isBili("garbage"))
        assertFalse(CardStyle.isBili())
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
        // 顺序即设置页里的显示顺序；「还原B站」排最后，默认档仍是第一项「紧凑」
        assertEquals(listOf(CardStyle.COMPACT, CardStyle.BIG, CardStyle.BILI), CardStyle.VALUES)
    }
}
