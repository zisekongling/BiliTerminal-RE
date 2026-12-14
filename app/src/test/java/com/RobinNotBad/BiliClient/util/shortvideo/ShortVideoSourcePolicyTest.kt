package com.RobinNotBad.BiliClient.util.shortvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 控制台反馈 #344：短视频来源默认「推荐页视频」，可切回原竖屏短视频流。
 *
 * 钉住三件事：
 * 1. **默认是推荐页视频**——用户明确要求「这个功能默认开启」，装好/升级后直接生效；
 * 2. 存档值 "story" 才回原竖屏流，别的（没存过 / 旧值 / 乱码 / null）一律按默认；
 * 3. 设置页显示名与存档值一一对应，list_choose 的下标不会串位。
 *
 * ShortVideoSourcePolicy.decide 只读传入的字符串、不读存档也不读资源，所以能直接跑纯 JVM。
 */
class ShortVideoSourcePolicyTest {

    @Test
    fun 默认来源是推荐页视频() {
        assertEquals(ShortVideoSourcePolicy.Source.RECOMMEND_PAGE, ShortVideoSourcePolicy.DEFAULT)
        // 没存过（list_choose 首次打开时的 default）也必须是推荐页视频
        assertEquals(
            ShortVideoSourcePolicy.Source.RECOMMEND_PAGE,
            ShortVideoSourcePolicy.decide(ShortVideoSourcePolicy.VALUE_RECOMMEND_PAGE)
        )
    }

    @Test
    fun 存档值为story时回原竖屏流() {
        assertEquals(
            ShortVideoSourcePolicy.Source.STORY,
            ShortVideoSourcePolicy.decide(ShortVideoSourcePolicy.VALUE_STORY)
        )
    }

    @Test
    fun 没存过或存了无效值一律按默认() {
        val invalid = listOf(
            null,
            "",
            " ",
            "STORY",        // 大小写不认：只认精确存档值，脏数据走默认
            "recommend",    // 半截值
            "story_v2",     // 未来可能出现的旧值
            "\u0000"
        )
        for (stored in invalid) {
            assertEquals(
                "存档值 $stored 应按默认（推荐页视频）处理",
                ShortVideoSourcePolicy.Source.RECOMMEND_PAGE,
                ShortVideoSourcePolicy.decide(stored)
            )
        }
    }

    @Test
    fun 设置页显示名与存档值一一对应() {
        val values = ShortVideoSourcePolicy.storedValues
        val names = ShortVideoSourcePolicy.displayNameRes
        assertEquals(values.size, names.size)
        // 默认值必须在这张表里，否则设置页打开时选不中任何一项
        assertTrue(
            "默认值必须是 list_choose 的候选项之一",
            values.contains(ShortVideoSourcePolicy.VALUE_RECOMMEND_PAGE)
        )
        assertTrue(values.contains(ShortVideoSourcePolicy.VALUE_STORY))
        // 存档值不能重复（重复会让 list_choose 永远选中第一项）
        assertEquals(values.size, values.toSet().size)
        // 每一项都得有真实文案资源，不能是 0
        assertTrue(names.all { it != 0 })
    }
}
