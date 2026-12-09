package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 联动按键的绑定表解析 / 序列化 / 增删。
 *
 * 这里钉的是**容错**：这份字符串是偏好里的一个普通字符串，会被人手改、被旧版本写过、被备份
 * 工具弄坏，而解析结果直接喂给每一个按键事件，所以坏片段只能被丢掉、绝不许抛异常。
 * 另一半钉的是「纯函数」：增删都返回新表、不改原表，设置页才敢直接换引用。
 */
class KeyBindingMapTest {

    @Test
    fun 空串与null解析成空表() {
        assertTrue(KeyBindingMap.parse(null).isEmpty())
        assertTrue(KeyBindingMap.parse("").isEmpty())
        assertTrue(KeyBindingMap.parse("   ").isEmpty())
        assertTrue(KeyBindingMap.parse(";;;").isEmpty())
    }

    @Test
    fun 正常解析保持写入顺序() {
        val map = KeyBindingMap.parse("24:refresh;82:menu;25:top")
        assertEquals(listOf(24, 82, 25), map.keys.toList())
        assertEquals("refresh", map[24])
        assertEquals("menu", map[82])
        assertEquals("top", map[25])
    }

    @Test
    fun 片段两侧的空白会被忽略() {
        val map = KeyBindingMap.parse(" 24 : refresh ; 82:menu ")
        assertEquals(mapOf(24 to "refresh", 82 to "menu"), map)
    }

    @Test
    fun 冒号在末位的片段被丢弃() {
        // 「12:」没有动作，是坏片段
        assertTrue(KeyBindingMap.parse("12:").isEmpty())
        assertEquals(mapOf(82 to "menu"), KeyBindingMap.parse("12:;82:menu"))
    }

    @Test
    fun 冒号在首位的片段被丢弃() {
        assertTrue(KeyBindingMap.parse(":back").isEmpty())
    }

    @Test
    fun 键码不是数字的片段被丢弃() {
        assertTrue(KeyBindingMap.parse("abc:back").isEmpty())
        assertTrue(KeyBindingMap.parse("12a:back").isEmpty())
    }

    @Test
    fun 缺冒号的片段被丢弃() {
        assertTrue(KeyBindingMap.parse("12").isEmpty())
        assertTrue(KeyBindingMap.parse("back").isEmpty())
    }

    @Test
    fun 多一个冒号的片段整条丢弃() {
        // 不做猜测性截断：「12:back:x」既可能是键码 12、也可能是别的格式，一律当坏的
        assertTrue(KeyBindingMap.parse("12:back:x").isEmpty())
    }

    @Test
    fun 键码非正数被丢弃() {
        assertTrue(KeyBindingMap.parse("0:back").isEmpty())
        assertTrue(KeyBindingMap.parse("-3:back").isEmpty())
    }

    @Test
    fun 未知动作被丢弃() {
        assertTrue(KeyBindingMap.parse("24:nope").isEmpty())
        // 大小写敏感：白名单里只有小写的 back，BACK 不算
        assertTrue(KeyBindingMap.parse("24:BACK").isEmpty())
        assertEquals(mapOf(24 to "back"), KeyBindingMap.parse("24:nope;24:back"))
    }

    @Test
    fun 重复键码后写覆盖() {
        val map = KeyBindingMap.parse("24:refresh;82:menu;24:top")
        assertEquals(2, map.size)
        assertEquals("top", map[24])
        // 位置留在首次出现处（LinkedHashMap.put 的语义），设置页列表不会跳来跳去
        assertEquals(listOf(24, 82), map.keys.toList())
    }

    @Test
    fun 序列化空表得到空串() {
        assertEquals("", KeyBindingMap.serialize(LinkedHashMap<Int, String>()))
    }

    @Test
    fun 序列化与解析往返一致() {
        val raw = "24:refresh;82:menu;25:top"
        val once = KeyBindingMap.parse(raw)
        val again = KeyBindingMap.parse(KeyBindingMap.serialize(once))
        assertEquals(once, again)
        assertEquals(raw, KeyBindingMap.serialize(once))
    }

    @Test
    fun 序列化会顺手跳过坏项() {
        val map = linkedMapOf(24 to "refresh", 0 to "back", 82 to "nope")
        assertEquals("24:refresh", KeyBindingMap.serialize(map))
    }

    @Test
    fun 同键绑定覆盖成新动作() {
        val map = KeyBindingMap.parse("24:refresh;82:menu")
        val next = KeyBindingMap.withBinding(map, 24, "top")
        assertEquals("top", next[24])
        assertEquals("menu", next[82])
        assertEquals(2, next.size)
        // 原表不变（纯函数）
        assertEquals("refresh", map[24])
    }

    @Test
    fun 绑定新键追加在末尾() {
        val map = KeyBindingMap.parse("24:refresh")
        val next = KeyBindingMap.withBinding(map, 82, "menu")
        assertEquals(listOf(24, 82), next.keys.toList())
    }

    @Test
    fun 绑定非正键码或未知动作时不写入() {
        val map = KeyBindingMap.parse("24:refresh")
        assertEquals(map, KeyBindingMap.withBinding(map, 0, "back"))
        assertEquals(map, KeyBindingMap.withBinding(map, -1, "back"))
        assertEquals(map, KeyBindingMap.withBinding(map, 82, "nope"))
    }

    @Test
    fun 解绑只去掉指定的键() {
        val map = KeyBindingMap.parse("24:refresh;82:menu;25:top")
        val next = KeyBindingMap.withoutBinding(map, 82)
        assertEquals(listOf(24, 25), next.keys.toList())
        // 原表不变
        assertEquals(3, map.size)
    }

    @Test
    fun 解绑不存在的键时表原样复制() {
        val map = KeyBindingMap.parse("24:refresh")
        assertEquals(map, KeyBindingMap.withoutBinding(map, 999))
    }

    @Test
    fun 白名单覆盖十一个动作() {
        // 动作 id 是存进绑定表的稳定值，改动会让老用户的绑定失效，因此定死个数与内容
        assertEquals(11, KeyBindingMap.ACTIONS.size)
        assertEquals(KeyBindingMap.ACTIONS.size, KeyBindingMap.ACTIONS.toSet().size)
        for (action in KeyBindingMap.ACTIONS) {
            assertEquals(
                "动作 " + action + " 应能正常解析",
                mapOf(24 to action),
                KeyBindingMap.parse("24:" + action)
            )
        }
    }
}
