package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * [PlayerUiLayout]（播放器按钮槽位布局）的纯 JVM 单测。
 *
 * 这里钉住的是几条**一旦破了就会让用户按钮静默消失**的口径：
 * 1. 结构非法整体回退默认（宁可回默认，也不要丢一半）；
 * 2. 单个未知 key 只丢自己，不连坐（旧版本删按钮、手改脏数据都会走到这条路）；
 * 3. 组里全部 key 都不认识才丢整组；只剩 1 个也保留成组（建组中途的合法状态）；
 * 4. 超容量截断，不能让脏数据把 5 格变 50 格；
 * 5. 默认布局能原样往返编解码——[DEFAULT_SERIALIZED] 只是「落盘格式快照」（写回路径的用例对照它），
 *    真正的行为断言是 encode 之后还能 parse 回同一份布局。
 */
class PlayerUiLayoutTest {

    private val layout = PlayerUiLayout

    companion object {
        /** 默认布局的规范编码串（改格式或改默认布局都必须同步这里）。 */
        const val DEFAULT_SERIALIZED =
            "1;lock,speed;danmaku,rotate," +
                "{danmaku_send+subtitle+loop+audio_only+auto_next+viewpoint+video_info+jump_time+queue_mode+seek_back+seek_forward};" +
                "quality,sound_cut;sound_add,page_selector"
    }

    // ==================== 默认布局 ====================

    @Test
    fun `default matches confirmed layout`() {
        val d = layout.default()
        assertEquals(
            listOf<PlayerUiLayout.Slot>(
                PlayerUiLayout.Slot.Button("lock"),
                PlayerUiLayout.Slot.Button("speed")
            ),
            d.left
        )
        assertEquals(3, d.right.size)
        assertEquals(PlayerUiLayout.Slot.Button("danmaku"), d.right[0])
        assertEquals(PlayerUiLayout.Slot.Button("rotate"), d.right[1])
        assertEquals(PlayerUiLayout.Slot.Group(PlayerButtons.DEFAULT_RIGHT_GROUP), d.right[2])
        assertEquals(
            listOf<PlayerUiLayout.Slot>(
                PlayerUiLayout.Slot.Button("quality"),
                PlayerUiLayout.Slot.Button("sound_cut")
            ),
            d.bottomLeft
        )
        assertEquals(
            listOf<PlayerUiLayout.Slot>(
                PlayerUiLayout.Slot.Button("sound_add"),
                PlayerUiLayout.Slot.Button("page_selector")
            ),
            d.bottomRight
        )
    }

    @Test
    fun `default layout survives encode parse round trip`() {
        // 行为口径：encode 出来的串必须能原样 parse 回去（默认布局里含一个组，正好覆盖组的编解码）。
        // 落盘串的具体字面量见 [DEFAULT_SERIALIZED]，那是格式快照，不是行为断言。
        val d = layout.default()
        assertEquals(d, layout.parse(layout.encode(d)))
    }

    @Test
    fun `default group holds the old second row in order`() {
        val group = layout.default().right[2] as PlayerUiLayout.Slot.Group
        assertEquals(
            listOf(
                "danmaku_send", "subtitle", "loop", "audio_only", "auto_next",
                "viewpoint", "video_info", "jump_time", "queue_mode",
                // 26.11.13：±N 秒两个文字按钮默认收在组里，不占可见槽位
                "seek_back", "seek_forward"
            ),
            group.keys
        )
    }

    @Test
    fun `isDefault only true for exact default`() {
        assertTrue(layout.isDefault(layout.default()))
        assertFalse(layout.isDefault(layout.removeAt(layout.default(), PlayerUiLayout.Region.LEFT, 0)))
    }

    // ==================== 编解码 ====================

    @Test
    fun `parse of missing or blank falls back to default`() {
        assertSame(layout.default(), layout.parse(null))
        assertSame(layout.default(), layout.parse(""))
        assertSame(layout.default(), layout.parse("   "))
    }

    @Test
    fun `round trip keeps groups and order`() {
        val custom = PlayerUiLayout.Layout(
            left = listOf(PlayerUiLayout.Slot.Button("speed"), PlayerUiLayout.Slot.Group(listOf("loop", "auto_next"))),
            right = emptyList(),
            bottomLeft = listOf(PlayerUiLayout.Slot.Button("quality")),
            bottomRight = listOf(PlayerUiLayout.Slot.Button("sound_add"), PlayerUiLayout.Slot.Button("sound_add"))
        )
        assertEquals(custom, layout.parse(layout.encode(custom)))
    }

    @Test
    fun `empty sections are legal`() {
        val empty = PlayerUiLayout.Layout(emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(empty, layout.parse(layout.encode(empty)))
        assertEquals("1;;;;", layout.encode(empty))
    }

    // ==================== 结构非法 → 整体回退默认 ====================

    @Test
    fun `wrong section count falls back to default`() {
        assertSame(layout.default(), layout.parse("1;lock,speed;danmaku"))
        assertSame(layout.default(), layout.parse("1;lock,speed;danmaku;quality;sound_add;extra"))
    }

    @Test
    fun `unknown version falls back to default`() {
        assertSame(layout.default(), layout.parse("2;lock;;;"))
        assertSame(layout.default(), layout.parse(";lock;;;"))
        assertSame(layout.default(), layout.parse("v1;lock;;;"))
    }

    @Test
    fun `unbalanced braces fall back to default`() {
        assertSame(layout.default(), layout.parse("1;{lock,speed;;;"))
        assertSame(layout.default(), layout.parse("1;{lock;;;"))
        assertSame(layout.default(), layout.parse("1;{;;;"))
    }

    @Test
    fun `empty token falls back to default`() {
        assertSame(layout.default(), layout.parse("1;lock,,speed;;;"))
        assertSame(layout.default(), layout.parse("1;,lock;;;"))
    }

    // ==================== 脏数据只丢自己 ====================

    @Test
    fun `unknown key is dropped alone`() {
        val parsed = layout.parse("1;lock,nosuch,speed;;;")
        assertEquals(
            listOf<PlayerUiLayout.Slot>(
                PlayerUiLayout.Slot.Button("lock"),
                PlayerUiLayout.Slot.Button("speed")
            ),
            parsed.left
        )
    }

    @Test
    fun `group with single known key stays a group`() {
        // 用户是先建组再往里加成员的，单成员组是合法中间态
        val parsed = layout.parse("1;{loop};;;")
        assertEquals(listOf<PlayerUiLayout.Slot>(PlayerUiLayout.Slot.Group(listOf("loop"))), parsed.left)
    }

    @Test
    fun `group with no known key is dropped`() {
        val parsed = layout.parse("1;{nosuch},{loop+auto_next};;;")
        assertEquals(
            listOf<PlayerUiLayout.Slot>(PlayerUiLayout.Slot.Group(listOf("loop", "auto_next"))),
            parsed.left
        )
    }

    @Test
    fun `group keeps known keys only`() {
        val parsed = layout.parse("1;{loop+nosuch+auto_next};;;")
        assertEquals(
            listOf<PlayerUiLayout.Slot>(PlayerUiLayout.Slot.Group(listOf("loop", "auto_next"))),
            parsed.left
        )
    }

    @Test
    fun `overflow is truncated from the tail`() {
        // 只断 size 是不够的：从**头部**截断同样能得到正确长度，却会把用户排在前面的按钮全砍掉。
        // 这里把「保住靠前的、从尾部丢弃」这条口径连具体槽位一起钉住。
        val sixButtons = "lock,speed,danmaku,rotate,subtitle,loop"
        assertEquals(
            listOf<PlayerUiLayout.Slot>(
                PlayerUiLayout.Slot.Button("lock"),
                PlayerUiLayout.Slot.Button("speed"),
                PlayerUiLayout.Slot.Button("danmaku"),
                PlayerUiLayout.Slot.Button("rotate"),
                PlayerUiLayout.Slot.Button("subtitle")
            ),
            layout.parse("1;$sixButtons;;;").left
        )
        val fiveBottom = "quality,sound_cut,sound_add,page_selector,lock"
        assertEquals(
            listOf<PlayerUiLayout.Slot>(
                PlayerUiLayout.Slot.Button("quality"),
                PlayerUiLayout.Slot.Button("sound_cut"),
                PlayerUiLayout.Slot.Button("sound_add")
            ),
            layout.parse("1;;;$fiveBottom;").bottomLeft
        )
    }

    // ==================== 区域操作 ====================

    @Test
    fun `add appends and stops at capacity`() {
        var current = layout.withSlots(
            layout.default(), PlayerUiLayout.Region.BOTTOM_LEFT, emptyList()
        )
        repeat(PlayerUiLayout.Region.BOTTOM_LEFT.capacity) {
            current = layout.add(current, PlayerUiLayout.Region.BOTTOM_LEFT, PlayerUiLayout.Slot.Button("loop"))
        }
        assertEquals(3, layout.slots(current, PlayerUiLayout.Region.BOTTOM_LEFT).size)
        assertTrue(layout.isFull(current, PlayerUiLayout.Region.BOTTOM_LEFT))
        // 满了之后再 add 原样返回
        val full = current
        assertSame(full, layout.add(full, PlayerUiLayout.Region.BOTTOM_LEFT, PlayerUiLayout.Slot.Button("lock")))
    }

    @Test
    fun `duplicate buttons are allowed`() {
        val twice = layout.add(layout.default(), PlayerUiLayout.Region.LEFT, PlayerUiLayout.Slot.Button("lock"))
        assertEquals(2, twice.left.count { it == PlayerUiLayout.Slot.Button("lock") })
        assertEquals(twice, layout.parse(layout.encode(twice)))
    }

    @Test
    fun `empty group is the collector and survives round trip`() {
        // 26.11.15 统一：收纳格＝空组。它对布局格式而言就是一格普通槽位，可单格、可多份。
        val twice = layout.add(layout.default(), PlayerUiLayout.Region.LEFT, PlayerUiLayout.Slot.Group(emptyList()))
        val thrice = layout.add(twice, PlayerUiLayout.Region.RIGHT, PlayerUiLayout.Slot.Group(emptyList()))
        assertEquals(1, twice.left.count { it == PlayerUiLayout.Slot.Group(emptyList()) })
        assertEquals(1, thrice.right.count { it == PlayerUiLayout.Slot.Group(emptyList()) })
        // 空组落盘就是 `{}`（老存档的 `more` 也读成它）
        assertTrue(layout.encode(thrice).contains("{}"))
        assertEquals(thrice, layout.parse(layout.encode(thrice)))
    }

    @Test
    fun `empty group token parses as collector`() {
        val parsed = layout.parse("1;{};;;")
        assertEquals(listOf<PlayerUiLayout.Slot>(PlayerUiLayout.Slot.Group(emptyList())), parsed.left)
    }

    @Test
    fun `legacy more slot migrates to empty group`() {
        // 老存档里独立的「更多」单格：不迁移成空组的话，这一格连同里面的收纳内容一起消失
        val parsed = layout.parse("1;more;;;")
        assertEquals(listOf<PlayerUiLayout.Slot>(PlayerUiLayout.Slot.Group(emptyList())), parsed.left)
    }

    @Test
    fun `more inside a group is dropped on parse`() {
        // 收纳格没有真身：组里再套一个「更多」在播放页拿不到可展开的东西。
        // 旧版设置页能从「更多」格改成一组写出 {more}，所以解析这一层直接清掉。
        val parsed = layout.parse("1;{lock+more};;;")
        assertEquals(listOf<PlayerUiLayout.Slot>(PlayerUiLayout.Slot.Group(listOf("lock"))), parsed.left)
    }

    @Test
    fun `group made only of more becomes the collector`() {
        // 老存档的 {more}＝那个年代的空收纳格，跟 {} 是同一个东西
        val parsed = layout.parse("1;{more};;;")
        assertEquals(listOf<PlayerUiLayout.Slot>(PlayerUiLayout.Slot.Group(emptyList())), parsed.left)
    }

    @Test
    fun `unplaced keys are what the collector would show`() {
        // 收纳格展开的内容＝没摆进布局的按钮；空组自己不算「已摆放」
        val layout0 = layout.default()
        val placed = layout.placedKeys(layout0)
        assertTrue("lock" in placed)
        assertTrue("loop" in placed) // 默认右列那组里的成员
        val unplaced = layout.unplacedKeys(layout0)
        // 默认布局没摆出去的只有 26.11.15 那 7 个动作类按钮 + 收藏等零散项
        assertTrue("like" in unplaced)
        assertTrue("sleep_timer" in unplaced)
        assertTrue(unplaced.none { it in placed })
        // 加一个空组不会改变这份清单
        val withCollector = layout.add(layout0, PlayerUiLayout.Region.LEFT, PlayerUiLayout.Slot.Group(emptyList()))
        assertEquals(unplaced, layout.unplacedKeys(withCollector))
    }

    @Test
    fun `hidden buttons stay out of the collector until placed`() {
        // 26.11.29 放大按钮（反馈 #293）：默认既不占槽位，也不进收纳格（overflowHidden）；
        // 用户亲手摆进槽位之后就照常出现——槽位渲染只认 key，不看这个标记。
        val layout0 = layout.default()
        assertTrue("zoom" in layout.unplacedKeys(layout0))
        assertFalse("zoom" in layout.overflowKeys(layout0))
        // 其它没摆放的按钮仍在收纳格里，别把收纳格整体清空
        assertTrue("like" in layout.overflowKeys(layout0))
        val placed = layout.add(layout0, PlayerUiLayout.Region.LEFT, PlayerUiLayout.Slot.Button("zoom"))
        assertFalse("zoom" in layout.unplacedKeys(placed))
        assertFalse("zoom" in layout.overflowKeys(placed))
    }

    @Test
    fun `duplicate member inside a group is collapsed`() {
        // 同一按钮在组里出现两次会渲染出两个影子、互相抢状态，解析时去重只留一份
        val parsed = layout.parse("1;{lock+lock+speed};;;")
        assertEquals(
            listOf<PlayerUiLayout.Slot>(PlayerUiLayout.Slot.Group(listOf("lock", "speed"))),
            parsed.left
        )
    }

    @Test
    fun `removeAt out of range returns same layout`() {
        val d = layout.default()
        assertSame(d, layout.removeAt(d, PlayerUiLayout.Region.LEFT, 5))
        assertSame(d, layout.removeAt(d, PlayerUiLayout.Region.LEFT, -1))
    }

    @Test
    fun `replaceAt swaps one slot`() {
        val replaced = layout.replaceAt(
            layout.default(), PlayerUiLayout.Region.LEFT, 1, PlayerUiLayout.Slot.Button("danmaku")
        )
        assertEquals(
            listOf<PlayerUiLayout.Slot>(
                PlayerUiLayout.Slot.Button("lock"),
                PlayerUiLayout.Slot.Button("danmaku")
            ),
            replaced.left
        )
        assertSame(layout.default(), layout.replaceAt(layout.default(), PlayerUiLayout.Region.LEFT, 9, PlayerUiLayout.Slot.Button("lock")))
    }

    @Test
    fun `move reorders within region`() {
        val moved = layout.move(layout.default(), PlayerUiLayout.Region.RIGHT, 2, 0)
        assertEquals(PlayerUiLayout.Slot.Button("danmaku"), moved.right[1])
        assertEquals(PlayerUiLayout.Slot.Button("rotate"), moved.right[2])
        assertTrue(moved.right[0] is PlayerUiLayout.Slot.Group)
        assertSame(layout.default(), layout.move(layout.default(), PlayerUiLayout.Region.RIGHT, 2, 9))
    }

    @Test
    fun `uses sees buttons inside groups`() {
        val d = layout.default()
        assertTrue(layout.uses(d, "lock"))
        assertTrue(layout.uses(d, "jump_time"))
        assertFalse(layout.uses(d, "nosuch"))
    }

    // ==================== 存取 ====================

    @Test
    fun `load normalizes dirty raw and writes back`() {
        val writes = HashMap<String, String>()
        val stored = "1;lock,nosuch,speed;;;"
        val loaded = layout.load({ stored }, { k, v -> writes[k] = v })
        assertEquals(listOf<PlayerUiLayout.Slot>(PlayerUiLayout.Slot.Button("lock"), PlayerUiLayout.Slot.Button("speed")), loaded.left)
        assertEquals("1;lock,speed;;;", writes[PlayerUiLayout.KEY])
    }

    @Test
    fun `load of missing key writes default`() {
        val writes = HashMap<String, String>()
        val loaded = layout.load({ null }, { k, v -> writes[k] = v })
        assertSame(layout.default(), loaded)
        assertEquals(DEFAULT_SERIALIZED, writes[PlayerUiLayout.KEY])
    }

    @Test
    fun `load of already canonical raw does not write`() {
        var wrote = false
        layout.load({ DEFAULT_SERIALIZED }, { _, _ -> wrote = true })
        assertFalse(wrote)
    }

    @Test
    fun `save writes canonical string`() {
        val writes = HashMap<String, String>()
        layout.save(layout.default(), { k, v -> writes[k] = v })
        assertEquals(DEFAULT_SERIALIZED, writes[PlayerUiLayout.KEY])
    }

    // ==================== 注册表自检 ====================

    @Test
    fun `default layout only uses registered keys`() {
        val d = layout.default()
        val keys = buildList {
            d.left.forEach { add(it) }
            d.right.forEach { add(it) }
            d.bottomLeft.forEach { add(it) }
            d.bottomRight.forEach { add(it) }
        }
        for (slot in keys) {
            when (slot) {
                is PlayerUiLayout.Slot.Button -> assertTrue(slot.key, PlayerButtons.isKnown(slot.key))
                is PlayerUiLayout.Slot.Group -> slot.keys.forEach { assertTrue(it, PlayerButtons.isKnown(it)) }
            }
        }
    }

    @Test
    fun `registry keys are unique`() {
        // 重名会让 byKey 静默吞掉后一个按钮：布局里放出来的其实是另一个按钮，用户找不到它。
        val keys = PlayerButtons.ALL.map { it.key }
        assertEquals("候选列表里不能有重名 key：$keys", keys.size, keys.toSet().size)
    }

    @Test
    fun `every registered key survives a layout round trip`() {
        // 比「key 全小写」更有行为意义的口径：注册表里的每个 key 都必须能编进布局串再原样解析回来。
        // key 里混进分隔符（; , + {}）、带首尾空格、大小写与注册表不一致，都会在这里被抓住——
        // 在界面上表现为「点了添加按钮，布局里却什么都没出现」。
        PlayerButtons.ALL.forEach { button ->
            val single = PlayerUiLayout.Layout(
                left = listOf(PlayerUiLayout.Slot.Button(button.key)),
                right = emptyList(),
                bottomLeft = emptyList(),
                bottomRight = emptyList()
            )
            assertEquals(button.key, single, layout.parse(layout.encode(single)))
        }
    }

    @Test
    fun `registry has no separator characters in keys`() {
        // 编码格式用 ; , + {} 做分隔，key 里出现任何一个都会把布局切坏
        val forbidden = charArrayOf(';', ',', '+', '{', '}')
        PlayerButtons.ALL.forEach { button ->
            forbidden.forEach { c -> assertFalse(button.key, button.key.contains(c)) }
        }
    }

    @Test
    fun `byKey returns null for unknown`() {
        assertNull(PlayerButtons.byKey("nosuch"))
        assertEquals(PlayerButtons.QUALITY, PlayerButtons.byKey("quality")?.key)
        assertEquals(PlayerButtons.Action.OPEN_QUALITY, PlayerButtons.byKey("quality")?.action)
        assertEquals(PlayerSettingsGroups.DANMAKU, PlayerButtons.byKey("danmaku")?.settingsGroup)
    }

    @Test
    fun `button settingsGroup mappings match PlayerSettingsGroups`() {
        val validGroups = setOf(
            PlayerSettingsGroups.GESTURE,
            PlayerSettingsGroups.DEFAULTS,
            PlayerSettingsGroups.SILENT,
            PlayerSettingsGroups.SKIP,
            PlayerSettingsGroups.DISPLAY,
            PlayerSettingsGroups.DECODE,
            PlayerSettingsGroups.DANMAKU,
            PlayerSettingsGroups.SUBTITLE,
            PlayerSettingsGroups.TOOLBAR
        )
        PlayerButtons.ALL.forEach { button ->
            val group = button.settingsGroup
            if (group != null) {
                assertTrue("${button.key} 的 settingsGroup=$group 不在合法分组里", group in validGroups)
            }
        }
        assertEquals(PlayerSettingsGroups.GESTURE, PlayerButtons.byKey(PlayerButtons.SEEK_BACK)?.settingsGroup)
        assertEquals(PlayerSettingsGroups.GESTURE, PlayerButtons.byKey(PlayerButtons.SEEK_FORWARD)?.settingsGroup)
        assertEquals(PlayerSettingsGroups.SILENT, PlayerButtons.byKey(PlayerButtons.SOUND_CUT)?.settingsGroup)
        assertEquals(PlayerSettingsGroups.SILENT, PlayerButtons.byKey(PlayerButtons.SOUND_ADD)?.settingsGroup)
        assertEquals(PlayerSettingsGroups.DISPLAY, PlayerButtons.byKey(PlayerButtons.ZOOM)?.settingsGroup)
        assertEquals(PlayerSettingsGroups.DEFAULTS, PlayerButtons.byKey(PlayerButtons.ROTATE)?.settingsGroup)
    }

    private fun findPlayerLayoutXml(): File {
        val candidates = listOf(
            File("src/main/res/layout/activity_player.xml"),
            File("app/src/main/res/layout/activity_player.xml")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("找不到 activity_player.xml")
    }

    @Test
    fun `action zoom and speed buttons in pool do not declare visibility gone`() {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(findPlayerLayoutXml())
        val androidNs = "http://schemas.android.com/apk/res/android"
        val targetIds = setOf(
            "@+id/text_speed",
            "@+id/text_seek_back",
            "@+id/text_seek_forward",
            "@+id/button_page_selector",
            "@+id/audio_only_btn",
            "@+id/auto_next_btn",
            "@+id/video_info_btn",
            "@+id/jump_time_btn",
            "@+id/queue_mode_btn",
            "@+id/btn_sleep_timer",
            "@+id/btn_like",
            "@+id/btn_coin",
            "@+id/btn_favorite",
            "@+id/btn_download",
            "@+id/btn_prev_video",
            "@+id/btn_next_video",
            "@+id/btn_zoom"
        )
        val found = HashSet<String>()
        val nodes = doc.getElementsByTagName("*")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val id = el.getAttributeNS(androidNs, "id")
            if (id in targetIds) {
                found += id
                val vis = el.getAttributeNS(androidNs, "visibility")
                assertFalse("$id 在 button_pool 里不能写 android:visibility=\"gone\"，否则添加到槽位或加载阶段不显示", vis == "gone")
            }
        }
        assertEquals("应找到全部 17 个按钮", targetIds, found)
    }

    @Test
    fun `seek back forward and jump time use distinct icons`() {
        val jumpIcon = PlayerButtons.byKey(PlayerButtons.JUMP_TIME)?.iconRes
        val backIcon = PlayerButtons.byKey(PlayerButtons.SEEK_BACK)?.iconRes
        val forwardIcon = PlayerButtons.byKey(PlayerButtons.SEEK_FORWARD)?.iconRes
        assertNotNull(jumpIcon)
        assertNotNull(backIcon)
        assertNotNull(forwardIcon)
        assertNotEquals("快退不能与跳到指定时间共用同一图标", jumpIcon, backIcon)
        assertNotEquals("快进不能与跳到指定时间共用同一图标", jumpIcon, forwardIcon)
        assertNotEquals("快进与快退必须使用不同方向图标", backIcon, forwardIcon)
        assertNotEquals(R.drawable.icon_player_clock_fading, backIcon)
        assertNotEquals(R.drawable.icon_player_clock_fading, forwardIcon)
    }

    @Test
    fun `player buttons avoid shadowed legacy mipmaps`() {
        assertEquals(R.drawable.icon_player_rotate, PlayerButtons.byKey(PlayerButtons.ROTATE)?.iconRes)
        assertEquals(R.drawable.icon_player_loop_off, PlayerButtons.byKey(PlayerButtons.LOOP)?.iconRes)
        assertEquals(R.drawable.icon_player_cc_off, PlayerButtons.byKey(PlayerButtons.SUBTITLE)?.iconRes)
        assertEquals(R.drawable.icon_player_danmaku_off, PlayerButtons.byKey(PlayerButtons.DANMAKU)?.iconRes)
        val legacyShadowed = setOf(
            R.mipmap.morehide
        )
        PlayerButtons.ALL.forEach { button ->
            assertFalse(
                "${button.key} 不得使用带写死灰影的旧 mipmap（亮色模式着色会糊成黑块）",
                button.iconRes in legacyShadowed
            )
        }
    }

    @Test
    fun `audio only button default xml drawable matches off state`() {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(findPlayerLayoutXml())
        val androidNs = "http://schemas.android.com/apk/res/android"
        val appNs = "http://schemas.android.com/apk/res-auto"
        val nodes = doc.getElementsByTagName("*")
        var matched: Element? = null
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            if (el.getAttributeNS(androidNs, "id") == "@+id/audio_only_btn") {
                matched = el
                break
            }
        }
        assertNotNull("找不到 audio_only_btn", matched)
        assertEquals(
            "@drawable/icon_audio_only_off",
            matched!!.getAttributeNS(appNs, "srcCompat")
        )
    }

    // ==================== 容量（反馈 #453） ====================

    @Test
    fun `capacity follows the available size`() {
        // 一格 56dp 时：215dp 放得下 3 格、300dp 放得下 5 格（硬上限）、60dp 只放得下 1 格
        assertEquals(3, layout.capacityFor(PlayerUiLayout.Region.LEFT, 215f, 56f))
        assertEquals(5, layout.capacityFor(PlayerUiLayout.Region.LEFT, 300f, 56f))
        assertEquals(1, layout.capacityFor(PlayerUiLayout.Region.LEFT, 60f, 56f))
    }

    @Test
    fun `capacity clamps to the hard limit`() {
        // 大屏上算出来再多也不能超过硬上限（否则脏缓存能把 5 格变 50 格）
        assertEquals(
            PlayerUiLayout.Region.LEFT.capacity,
            layout.capacityFor(PlayerUiLayout.Region.LEFT, 4000f, 28f)
        )
        // 算出来放不下任何一格时仍保留 1 格，别让整列消失
        assertEquals(1, layout.capacityFor(PlayerUiLayout.Region.RIGHT, 0f, 28f))
        assertEquals(1, layout.capacityFor(PlayerUiLayout.Region.RIGHT, -50f, 28f))
    }

    @Test
    fun `unknown cell size falls back to the hard limit`() {
        // 没量到格子尺寸（0 或负数）＝不知道可用尺寸，按改动前的行为保留硬上限
        assertEquals(
            PlayerUiLayout.Region.BOTTOM_LEFT.capacity,
            layout.capacityFor(PlayerUiLayout.Region.BOTTOM_LEFT, 200f, 0f)
        )
        assertEquals(
            PlayerUiLayout.Region.BOTTOM_RIGHT.capacity,
            layout.capacityFor(PlayerUiLayout.Region.BOTTOM_RIGHT, 200f, -8f)
        )
    }

    @Test
    fun `effective capacity reads the cache and falls back to three`() {
        // 缓存里有值就按它（仍夹在 1..硬上限）
        assertEquals(4, layout.effectiveCapacity(PlayerUiLayout.Region.LEFT, 4))
        // 没量到（0 / 负数）时回落 3 格——手表上左右两列通常只放得下 3 格
        assertEquals(3, layout.effectiveCapacity(PlayerUiLayout.Region.LEFT, 0))
        assertEquals(3, layout.effectiveCapacity(PlayerUiLayout.Region.RIGHT, -1))
        // 缓存里留着旧版本写在更大屏幕上的值时夹回硬上限
        assertEquals(
            PlayerUiLayout.Region.BOTTOM_LEFT.capacity,
            layout.effectiveCapacity(PlayerUiLayout.Region.BOTTOM_LEFT, 99)
        )
        // 底部区硬上限本来就是 3，回落值与它相同
        assertEquals(3, layout.effectiveCapacity(PlayerUiLayout.Region.BOTTOM_RIGHT, 0))
    }

    @Test
    fun `capacity cache key is stable per region`() {
        // 键名是播放页与设置页之间的约定（player_ui_cap_<region>），改名会让设置页永远读到回落值
        assertEquals("player_ui_cap_left", layout.capacityCacheKey(PlayerUiLayout.Region.LEFT))
        assertEquals("player_ui_cap_right", layout.capacityCacheKey(PlayerUiLayout.Region.RIGHT))
        assertEquals("player_ui_cap_bottom_left", layout.capacityCacheKey(PlayerUiLayout.Region.BOTTOM_LEFT))
        assertEquals("player_ui_cap_bottom_right", layout.capacityCacheKey(PlayerUiLayout.Region.BOTTOM_RIGHT))
    }

    // ==================== 一帧的渲染计划（用户反馈：有的机器按键装不下） ====================

    @Test
    fun `render plan leaves a layout that fits untouched`() {
        // 容量够用（手机 / 平板）时计划必须与改动前完全一致：原样返回、什么都不算丢
        val plan = layout.renderPlan(layout.default(), PlayerUiLayout.Region.RIGHT, 5)
        assertEquals(layout.default().right, plan.slots)
        assertTrue(plan.droppedKeys.isEmpty())
    }

    @Test
    fun `clipped slot hands its keys to the collector`() {
        // 小屏手表（用户反馈照片那台）：右列只放得下 2 格，默认布局第 3 格是 9 颗的组。
        // 原来第 3 格直接不渲染，那 9 颗既不在槽位里、也不进收纳格，用户再也点不到。
        val plan = layout.renderPlan(layout.default(), PlayerUiLayout.Region.RIGHT, 2)
        assertEquals(
            listOf<PlayerUiLayout.Slot>(
                PlayerUiLayout.Slot.Button("danmaku"),
                PlayerUiLayout.Slot.Group(emptyList())
            ),
            plan.slots
        )
        // 被挤掉的那颗（rotate）和被裁掉的整组都要交出来，顺序：先被换掉的、再被裁的
        assertEquals(listOf("rotate") + PlayerButtons.DEFAULT_RIGHT_GROUP, plan.droppedKeys)
    }

    @Test
    fun `existing collector absorbs clipped keys without adding a cell`() {
        // 本区已经有收纳格：把被裁的 key 并进去就行，格数保持不变（小屏上不会多一格压到顶栏）
        val withCollector = layout.parse("1;;danmaku,rotate,{},lock;;")
        val plan = layout.renderPlan(withCollector, PlayerUiLayout.Region.RIGHT, 3)
        assertEquals(
            listOf<PlayerUiLayout.Slot>(
                PlayerUiLayout.Slot.Button("danmaku"),
                PlayerUiLayout.Slot.Button("rotate"),
                PlayerUiLayout.Slot.Group(emptyList())
            ),
            plan.slots
        )
        assertEquals(listOf("lock"), plan.droppedKeys)
    }

    @Test
    fun `clipped single member group hands that button over`() {
        // 单成员组在渲染层会被折叠成一颗按钮，被裁时同样要交出来
        val single = layout.parse("1;;danmaku,rotate,{subtitle};;")
        val plan = layout.renderPlan(single, PlayerUiLayout.Region.RIGHT, 2)
        assertEquals(listOf("rotate", "subtitle"), plan.droppedKeys)
    }

    @Test
    fun `bottom region clipping keeps every button reachable`() {
        // 底部只放得下 1 格：默认那两格并成一个收纳格，两颗按钮都在里面，一颗都不能丢
        val plan = layout.renderPlan(layout.default(), PlayerUiLayout.Region.BOTTOM_LEFT, 1)
        assertEquals(listOf<PlayerUiLayout.Slot>(PlayerUiLayout.Slot.Group(emptyList())), plan.slots)
        assertEquals(listOf("quality", "sound_cut"), plan.droppedKeys)
    }
}
