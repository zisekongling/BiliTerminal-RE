package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuConfigTest {
    @Test
    fun searchAndShortVideoReturnToExistingMenu() {
        for (enabled in listOf(false, true)) {
            assertTrue(MenuConfig.opensAsMenuChild("search", enabled))
            assertTrue(MenuConfig.opensAsMenuChild("short_video", enabled))
        }
    }

    @Test
    fun mainSectionsFollowBackPreferenceAndToolsKeepOriginalPage() {
        assertTrue(MenuConfig.opensAsMenuChild("recommend", true))
        assertFalse(MenuConfig.opensAsMenuChild("recommend", false))
        assertFalse(MenuConfig.opensAsMenuChild(MenuConfig.SHORT_LINK, true))
    }


    @Test
    fun keepsPreviousPage_onlyToolPages() {
        assertTrue(MenuConfig.keepsPreviousPage(MenuConfig.SHORT_LINK))
        assertFalse(MenuConfig.keepsPreviousPage("settings"))
        assertFalse(MenuConfig.keepsPreviousPage("search"))
    }

    @Test
    fun defaultEnabled_matchesSpec() {
        // 可选私有项（OPTIONAL_ITEMS）在私有构建里会追加到末尾；公开构建里它是空列表，
        // 所以这条断言对两种构建都成立，不需要分叉。
        assertEquals(
            listOf(
                "recommend", "short_video", "popular", "bangumi", "movie", "hotsearch",
                MenuConfig.BLACKROOM, "search",
                "dynamic", MenuConfig.FOLLOW, "myspace", "message", "local", MenuConfig.AUDIO,
                MenuConfig.SHORT_LINK, "settings"
            ) + MenuConfig.OPTIONAL_ITEMS + MenuConfig.EXIT,
            MenuConfig.DEFAULT_ENABLED
        )
    }

    @Test
    fun resolve_noOldData_returnsDefaults() {
        assertEquals(MenuConfig.DEFAULT_ENABLED, MenuConfig.resolveEnabledList(null, emptyMap()))
    }

    @Test
    fun resolve_validOldSort_preservesOrderAndFiltersBySwitches() {
        val oldSort = "recommend;short_video;popular;precious;ranking;hotsearch;live;timeline;search;dynamic;myspace;message;local;settings"
        val switches = mapOf(
            "popular" to true, "short_video" to true, "precious" to false,
            "ranking" to false, "live" to true, "timeline" to false
        )
        assertEquals(
            listOf(
                "recommend", "short_video", "popular", "hotsearch", "live",
                "search", "dynamic", "myspace", "message", "local", "settings"
            ) + MenuConfig.OPTIONAL_ITEMS + MenuConfig.EXIT,
            MenuConfig.resolveEnabledList(oldSort, switches)
        )
    }

    @Test
    fun resolve_invalidOldSort_fallsBackToCanonicalOrder() {
        assertEquals(
            MenuConfig.DEFAULT_ENABLED,
            MenuConfig.resolveEnabledList("recommend;not_a_key", emptyMap())
        )
    }

    @Test
    fun resolve_missingSwitchKeys_useDefaults() {
        val oldSort = "recommend;short_video;popular;bangumi;movie;precious;ranking;hotsearch;live;timeline;blackroom;search;dynamic;follow;myspace;message;local;audio;short_link;settings"
        assertEquals(MenuConfig.DEFAULT_ENABLED, MenuConfig.resolveEnabledList(oldSort, emptyMap()))
    }

    @Test
    fun resolve_fixedItemsAlwaysPresent_missingFixedAppendedLast() {
        val oldSort = "recommend;short_video;popular;precious;ranking;hotsearch;live;timeline;search;dynamic;myspace;message;local"
        val switches = mapOf(
            "popular" to true, "short_video" to true, "precious" to true,
            "ranking" to true, "live" to true, "timeline" to true
        )
        val result = MenuConfig.resolveEnabledList(oldSort, switches)
        assertTrue("固定项必须全部在结果中", MenuConfig.FIXED_ITEMS.all { it in result })
        // 缺失项（固定项与可选私有项）追加在末尾；固定项排在可选私有项之前；
        // 「退出」是动作项，永远压在整份列表最后（所以固定项前面还要多让一格）
        assertEquals(
            "缺失的固定项追加到末尾（其后只剩可选的私有项与退出项）",
            "settings",
            result[result.size - 2 - MenuConfig.OPTIONAL_ITEMS.size]
        )
        assertEquals(MenuConfig.EXIT, result.last())
    }

    @Test
    fun serialize_parse_roundTrip() {
        val list = listOf("recommend", "search", "local", "settings")
        assertEquals("recommend;search;local;settings", MenuConfig.serialize(list))
        assertEquals(list, MenuConfig.parse(MenuConfig.serialize(list)))
    }

    @Test
    fun parse_rejectsBlank() {
        assertNull(MenuConfig.parse(""))
        assertNull(MenuConfig.parse(null))
        assertNull(MenuConfig.parse("   "))
    }

    @Test
    fun parse_rejectsUnknownKey() {
        assertNull(MenuConfig.parse("recommend;bogus"))
    }

    @Test
    fun parse_rejectsDuplicate() {
        assertNull(MenuConfig.parse("recommend;recommend"))
    }

    // ---- 容错解析：本版本不认识的菜单 key（旧/新构建、私有构建特有项）不能连累整份配置 ----

    @Test
    fun parseLenient_dropsUnknownKeysAndDuplicates() {
        assertEquals(
            listOf("settings", "recommend", "local"),
            MenuConfig.parseLenient("settings;bogus;recommend;settings;local")
        )
    }

    @Test
    fun parseLenient_keepsOptionalPrivateKey() {
        val raw = (listOf("recommend", "search") + MenuConfig.OPTIONAL_ITEMS).joinToString(";")
        assertEquals(listOf("recommend", "search") + MenuConfig.OPTIONAL_ITEMS, MenuConfig.parseLenient(raw))
    }

    @Test
    fun parseLenient_blankOrAllUnknown_returnsNull() {
        assertNull(MenuConfig.parseLenient(null))
        assertNull(MenuConfig.parseLenient("  "))
        assertNull(MenuConfig.parseLenient("bogus;another_bogus"))
    }

    @Test
    fun loadEnabled_unknownKey_keepsUserOrderInsteadOfResettingToDefaults() {
        // 用户的真实顺序 + 一个本版本不认识的 key（模拟从带私有功能的构建切到公开构建）
        val stored = "settings;recommend;bogus_key;local;search"
        var written: String? = null
        val result = MenuConfig.loadEnabled(
            readString = { key -> if (key == SharedPreferencesUtil.MENU_ENABLED) stored else null },
            readBoolean = { null },
            writeString = { _, value -> written = value }
        )
        // 认识的 key 按用户原顺序保留；缺失的可选私有项补在末尾；未知 key 被清掉；
        // 「退出」是老数据里没有的项，也在末尾补上；
        // 「番剧」是 26.11.07 新增项，按规范顺序插到「推荐」之后（不是甩到列表最前面）；
        // 「电影」是 26.11.29 新增项，规范位置在番剧之后；
        // 「听歌」在规范表里排在「搜索」「缓存」之后，按 insertAtCanonicalPosition 落在最后一个前驱之后；
        // 「关注」（反馈 #513）在规范表里排在「动态」之后，这里同样落在最后一个前驱（search）之后、听歌之前；
        // 「短链跳转」（26.12.12）规范位置在「设置」之前，这里按「最后一个前驱」插在听歌之后；
        // 「小黑屋」（26.12.12）规范位置在「时间线」之后、「搜索」之前，这里按「最后一个前驱」插在电影之后
        assertEquals(
            listOf(
                "settings", "recommend", "bangumi", "movie", MenuConfig.BLACKROOM, "local", "search",
                MenuConfig.FOLLOW, MenuConfig.AUDIO, MenuConfig.SHORT_LINK
            ) + MenuConfig.OPTIONAL_ITEMS + MenuConfig.EXIT,
            result
        )
        assertEquals(MenuConfig.serialize(result), written)
        // 关键：没有被重置成默认顺序（默认顺序以 recommend 开头）
        assertTrue("用户顺序被保留", result.first() == "settings")
    }

    @Test
    fun loadEnabled_unknownKeyWithoutFixedItems_stillMigratesToDefaults() {
        var written: String? = null
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> "bogus_key;recommend"
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, value -> written = value }
        )
        assertEquals(MenuConfig.DEFAULT_ENABLED, result)
        assertEquals(MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED), written)
    }

    @Test
    fun loadEnabled_restoredMangaAndToyKeys_areKnownAndKeepTheirPlace() {
        // 26.12.06 把漫画搜索与玩具广场挂回菜单（26.11.30 摘过一轮）：这两个 key 重新是
        // 「可选私有项」，老配置里本来就带着它们，恢复后要原样留在原位，不能再被当成未知 key 丢掉。
        // 私有项用参数注入，公共构建与带私有注入的构建跑出来的结果一致。
        val optional = listOf("scan_qr", "manga_search", "toy_plaza")
        val store = FakeStore()
        store.prefs[SharedPreferencesUtil.MENU_ENABLED] =
            "recommend;manga_search;search;toy_plaza;local;settings"
        val first = MenuConfig.loadEnabled(store.readString, { null }, store.writeString, optional)
        assertTrue("漫画入口要留下来", "manga_search" in first)
        assertTrue("玩具广场入口要留下来", "toy_plaza" in first)
        // 相对顺序随用户原配置（漫画在「搜索」前、玩具广场在「搜索」后）
        assertEquals(
            listOf("manga_search", "toy_plaza"),
            first.filter { it == "manga_search" || it == "toy_plaza" }
        )
        assertTrue("缺失的可选项（扫一扫）照旧补回来", "scan_qr" in first)

        val writesBefore = store.writes.size
        val second = MenuConfig.loadEnabled(store.readString, { null }, store.writeString, optional)
        assertEquals(first, second)
        assertEquals("已规范化的配置不该再写回", writesBefore, store.writes.size)
    }

    @Test
    fun disabledFrom_returnsCanonicalComplement() {
        // 未启用区 = 全量顺序减去已启用项；「继续播放」（26.11.07 起是默认关闭的动作项）
        // 排在最后，用户在菜单设置里能把它拖回已启用区。
        // 「稍后再看」（26.11.25 起是默认关闭的页面项）同样落在未启用区，位置按 BASE_ITEMS 顺序
        // 排在 timeline 之后、message 之前（动作项恒在最后）。
        assertEquals(
            listOf("precious", "ranking", "live", "timeline", MenuConfig.WATCH_LATER, MenuConfig.RESUME),
            MenuConfig.disabledFrom(MenuConfig.DEFAULT_ENABLED)
        )
    }

    @Test
    fun watchLater_defaultsToDisabled_notBackfilled() {
        // 反馈 #304：稍后再看要能从主菜单进，但入口本来就在「我的」里，菜单项变多是负担。
        // 所以它默认不启用；老用户已有的 menu_enabled 里没有这个 key，loadEnabled 原样返回
        // （严格 parse 成功即不迁移），等于不回填——想用的人自己去菜单设置里打开。
        assertTrue(MenuConfig.WATCH_LATER in MenuConfig.ALL_ITEMS)
        assertTrue(MenuConfig.WATCH_LATER in MenuConfig.SWITCHABLE_KEYS)
        assertFalse(MenuConfig.WATCH_LATER in MenuConfig.DEFAULT_ENABLED)
        assertFalse(MenuConfig.WATCH_LATER in MenuConfig.FIXED_ITEMS)
        assertFalse(MenuConfig.WATCH_LATER in MenuConfig.ACTION_ITEMS)
        // 它是页面项，可以当启动页；序列化能原样往返
        assertEquals(
            listOf("recommend", "search", "local", "settings", MenuConfig.WATCH_LATER),
            MenuConfig.parse(MenuConfig.serialize(
                listOf("recommend", "search", "local", "settings", MenuConfig.WATCH_LATER)
            ))
        )
    }

    @Test
    fun loadEnabled_existingValidValue_returnsWithoutWrite() {
        var wrote = false
        // 「合法」的定义包含可选私有项：私有构建下缺了它们要走一次迁移（见 MenuConfig.loadEnabled）。
        val valid = MenuConfig.serialize(
            listOf(
                "recommend", "short_video", "popular", "bangumi", "movie", "hotsearch",
                MenuConfig.BLACKROOM, "search",
                "dynamic", MenuConfig.FOLLOW, "myspace", "message", "local", MenuConfig.AUDIO,
                MenuConfig.SHORT_LINK, "settings"
            ) + MenuConfig.OPTIONAL_ITEMS + MenuConfig.EXIT
        )
        val result = MenuConfig.loadEnabled(
            readString = { if (it == SharedPreferencesUtil.MENU_ENABLED) valid else null },
            readBoolean = { false },
            writeString = { _, _ -> wrote = true }
        )
        assertEquals(valid.split(";"), result)
        assertEquals(false, wrote)
    }

    @Test
    fun loadEnabled_oldDataWithoutExit_appendsExitAndWritesBack() {
        // 26.11.02 之前「退出」是硬编码在菜单最下方的固定按钮，老用户存下的
        // menu_enabled 里没有这个 key；不补的话升级后菜单里再也找不到退出按钮
        val old = MenuConfig.serialize(
            MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.EXIT }
        )
        var written: String? = null
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> old
                    // 从没保存过菜单配置：读出来是空串（SharedPreferencesUtil 的缺省值）
                    SharedPreferencesUtil.MENU_EXIT_STATE -> ""
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, value -> written = value }
        )
        assertEquals(MenuConfig.DEFAULT_ENABLED, result)
        assertEquals(MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED), written)
    }

    @Test
    fun loadEnabled_userDisabledExit_doesNotAddItBack() {
        // 用户自己把「退出」拖进未启用区：保存时写过 MENU_EXIT_STATE，
        // 于是"缺项"不再被当成老数据，别偷偷加回来
        val stored = MenuConfig.serialize(
            MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.EXIT }
        )
        var wrote = false
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> stored
                    SharedPreferencesUtil.MENU_EXIT_STATE -> "0"
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, _ -> wrote = true }
        )
        assertEquals(false, MenuConfig.EXIT in result)
        assertEquals(false, wrote)
    }

    @Test
    fun saveEnabled_recordsExitStateMarker() {
        val written = HashMap<String, String>()
        MenuConfig.saveEnabled(listOf("recommend", MenuConfig.EXIT), { key, value ->
            written[key] = value
        })
        assertEquals("1", written[SharedPreferencesUtil.MENU_EXIT_STATE])
        written.clear()
        MenuConfig.saveEnabled(listOf("recommend"), { key, value ->
            written[key] = value
        })
        assertEquals("0", written[SharedPreferencesUtil.MENU_EXIT_STATE])
    }

    // ---- 番剧分区（26.11.07 新增菜单项）：老用户回填一次 ----

    @Test
    fun loadEnabled_oldDataWithoutBangumi_backfillsAfterRecommend() {
        // 26.11.07 之前存下的 menu_enabled 里没有 bangumi：不回填的话，新装的用户能看见
        // 「番剧」、老用户反而看不见（提需求的人自己就是老用户）
        val old = MenuConfig.serialize(
            MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.BANGUMI }
        )
        var written: String? = null
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> old
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, value -> written = value }
        )
        // 回填后就是规范顺序本身（番剧被插回「热门」之后，而不是甩到末尾）
        assertEquals(MenuConfig.DEFAULT_ENABLED, result)
        assertEquals(MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED), written)
    }

    @Test
    fun loadEnabled_userDisabledBangumi_doesNotAddItBack() {
        // 用户在菜单设置里把它拖进「未启用」：保存时写过 MENU_BANGUMI_STATE，
        // 于是"缺项"不再被当成老数据
        val stored = MenuConfig.serialize(
            MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.BANGUMI }
        )
        var wrote = false
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> stored
                    SharedPreferencesUtil.MENU_BANGUMI_STATE -> "0"
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, _ -> wrote = true }
        )
        assertEquals(false, MenuConfig.BANGUMI in result)
        assertEquals(false, wrote)
    }

    @Test
    fun saveEnabled_recordsBangumiStateMarker() {
        val written = HashMap<String, String>()
        MenuConfig.saveEnabled(listOf("recommend", MenuConfig.BANGUMI, MenuConfig.EXIT), { key, value ->
            written[key] = value
        })
        assertEquals("1", written[SharedPreferencesUtil.MENU_BANGUMI_STATE])
        written.clear()
        MenuConfig.saveEnabled(listOf("recommend", MenuConfig.EXIT), { key, value ->
            written[key] = value
        })
        assertEquals("0", written[SharedPreferencesUtil.MENU_BANGUMI_STATE])
    }

    // ---- 电影分区（26.11.29 新增菜单项）：与番剧同一套回填口径 ----

    @Test
    fun loadEnabled_oldDataWithoutMovie_backfillsAfterBangumi() {
        // 老用户存下的 menu_enabled 里没有 movie：不回填的话，新装用户看得见「电影」、
        // 老用户反而看不见。回填必须落在规范位置（番剧之后），不能甩到末尾。
        val old = MenuConfig.serialize(
            MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.MOVIE }
        )
        var written: String? = null
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> old
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, value -> written = value }
        )
        assertEquals(MenuConfig.DEFAULT_ENABLED, result)
        assertEquals(MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED), written)
        assertEquals(true, result.indexOf(MenuConfig.MOVIE) == result.indexOf(MenuConfig.BANGUMI) + 1)
    }

    @Test
    fun loadEnabled_userDisabledMovie_doesNotAddItBack() {
        // 用户自己在菜单设置里把电影关掉：保存时写过 MENU_MOVIE_STATE，缺项不再是老数据
        val stored = MenuConfig.serialize(
            MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.MOVIE }
        )
        var wrote = false
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> stored
                    SharedPreferencesUtil.MENU_MOVIE_STATE -> "0"
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, _ -> wrote = true }
        )
        assertEquals(false, MenuConfig.MOVIE in result)
        assertEquals(false, wrote)
    }

    @Test
    fun saveEnabled_recordsMovieStateMarker() {
        val written = HashMap<String, String>()
        MenuConfig.saveEnabled(listOf("recommend", MenuConfig.MOVIE, MenuConfig.EXIT), { key, value ->
            written[key] = value
        })
        assertEquals("1", written[SharedPreferencesUtil.MENU_MOVIE_STATE])
        written.clear()
        MenuConfig.saveEnabled(listOf("recommend", MenuConfig.EXIT), { key, value ->
            written[key] = value
        })
        assertEquals("0", written[SharedPreferencesUtil.MENU_MOVIE_STATE])
    }

    // ---- 关注分区（反馈 #513 新增菜单项）：与番剧 / 电影同一套回填口径 ----

    @Test
    fun follow_isSwitchablePageItemEnabledByDefault() {
        // 「关注」与「动态」并存：两者都在全量表里、都能在菜单设置里排序 / 关掉、默认启用
        assertTrue(MenuConfig.FOLLOW in MenuConfig.ALL_ITEMS)
        assertTrue(MenuConfig.FOLLOW in MenuConfig.SWITCHABLE_KEYS)
        assertTrue(MenuConfig.FOLLOW in MenuConfig.DEFAULT_ENABLED)
        assertFalse(MenuConfig.FOLLOW in MenuConfig.FIXED_ITEMS)
        assertFalse(MenuConfig.FOLLOW in MenuConfig.ACTION_ITEMS)
        assertEquals(
            true,
            MenuConfig.DEFAULT_ENABLED.indexOf(MenuConfig.FOLLOW) == MenuConfig.DEFAULT_ENABLED.indexOf("dynamic") + 1
        )
        assertTrue("「动态」要保留", "dynamic" in MenuConfig.DEFAULT_ENABLED)
    }

    @Test
    fun loadEnabled_oldDataWithoutFollow_backfillsAfterDynamic() {
        // 老用户存下的 menu_enabled 里没有 follow：不回填的话，新装用户看得见「关注」、
        // 老用户反而看不见（提这条反馈的人自己就是老用户）。回填必须落在规范位置（动态之后）。
        val old = MenuConfig.serialize(
            MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.FOLLOW }
        )
        var written: String? = null
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> old
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, value -> written = value }
        )
        assertEquals(MenuConfig.DEFAULT_ENABLED, result)
        assertEquals(MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED), written)
        assertEquals(true, result.indexOf(MenuConfig.FOLLOW) == result.indexOf("dynamic") + 1)
    }

    @Test
    fun loadEnabled_userDisabledFollow_doesNotAddItBack() {
        // 用户自己在菜单设置里把关注关掉：保存时写过 MENU_FOLLOW_STATE，缺项不再是老数据
        val stored = MenuConfig.serialize(
            MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.FOLLOW }
        )
        var wrote = false
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> stored
                    SharedPreferencesUtil.MENU_FOLLOW_STATE -> "0"
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, _ -> wrote = true }
        )
        assertEquals(false, MenuConfig.FOLLOW in result)
        assertEquals(false, wrote)
    }

    @Test
    fun saveEnabled_recordsFollowStateMarker() {
        val written = HashMap<String, String>()
        MenuConfig.saveEnabled(listOf("recommend", MenuConfig.FOLLOW, MenuConfig.EXIT), { key, value ->
            written[key] = value
        })
        assertEquals("1", written[SharedPreferencesUtil.MENU_FOLLOW_STATE])
        written.clear()
        MenuConfig.saveEnabled(listOf("recommend", MenuConfig.EXIT), { key, value ->
            written[key] = value
        })
        assertEquals("0", written[SharedPreferencesUtil.MENU_FOLLOW_STATE])
    }

    @Test
    fun loadEnabled_invalidValue_migratesFromOldAndWritesBack() {
        var written: String? = null
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> "recommend;short_video"
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, value -> written = value }
        )
        assertEquals(MenuConfig.DEFAULT_ENABLED, result)
        assertEquals(MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED), written)
    }

    // ---- 启动页（打开应用时直接进入的菜单页） ----

    @Test
    fun resolveStart_noStored_returnsRecommend() {
        assertEquals("recommend", MenuConfig.resolveStart(MenuConfig.DEFAULT_ENABLED, null))
    }

    @Test
    fun resolveStart_storedStillEnabled_keepsItEvenIfReordered() {
        assertEquals("search", MenuConfig.resolveStart(MenuConfig.DEFAULT_ENABLED, "search"))
        assertEquals("local", MenuConfig.resolveStart(listOf("settings", "local", "recommend"), "local"))
    }

    @Test
    fun resolveStart_storedDisabled_fallsBackToRecommend() {
        assertEquals("recommend", MenuConfig.resolveStart(MenuConfig.DEFAULT_ENABLED, "precious"))
        assertEquals("recommend", MenuConfig.resolveStart(MenuConfig.DEFAULT_ENABLED, "not_a_key"))
    }

    @Test
    fun resolveStart_exitIsNeverAStartPage() {
        // 启动页指向退出项 → 改回默认；连"列表首项兜底"也不能落到退出项上，
        // 否则开机就直接收摊
        assertEquals("recommend", MenuConfig.resolveStart(MenuConfig.DEFAULT_ENABLED, MenuConfig.EXIT))
        assertEquals("recommend", MenuConfig.resolveStart(listOf(MenuConfig.EXIT), null))
    }

    @Test
    fun resolveStart_recommendMissing_fallsBackToFirstEnabled() {
        // 推荐是固定项，正常不会缺失；这里只验证表达式本身的兜底顺序
        assertEquals("search", MenuConfig.resolveStart(listOf("search", "local"), null))
        assertEquals("recommend", MenuConfig.resolveStart(emptyList(), "search"))
    }

    @Test
    fun loadStart_neverSet_returnsDefaultWithoutWrite() {
        var wrote = false
        val result = MenuConfig.loadStart(
            enabled = MenuConfig.DEFAULT_ENABLED,
            readString = { null },
            writeString = { _, _ -> wrote = true }
        )
        assertEquals("recommend", result)
        assertEquals(false, wrote)
    }

    @Test
    fun loadStart_blankStored_treatedAsNeverSet() {
        var wrote = false
        val result = MenuConfig.loadStart(
            enabled = MenuConfig.DEFAULT_ENABLED,
            readString = { "" },
            writeString = { _, _ -> wrote = true }
        )
        assertEquals("recommend", result)
        assertEquals(false, wrote)
    }

    @Test
    fun loadStart_validStored_returnsWithoutWrite() {
        var wrote = false
        val result = MenuConfig.loadStart(
            enabled = MenuConfig.DEFAULT_ENABLED,
            readString = { "myspace" },
            writeString = { _, _ -> wrote = true }
        )
        assertEquals("myspace", result)
        assertEquals(false, wrote)
    }

    @Test
    fun loadStart_storedDisabled_rewritesDefault() {
        var written: String? = null
        val result = MenuConfig.loadStart(
            enabled = MenuConfig.DEFAULT_ENABLED,
            readString = { key -> if (key == SharedPreferencesUtil.MENU_START) "timeline" else null },
            writeString = { key, value -> if (key == SharedPreferencesUtil.MENU_START) written = value }
        )
        assertEquals("recommend", result)
        assertEquals("recommend", written)
    }

    @Test
    fun loadStart_storedExit_rewritesDefault() {
        // 旧版本可能把退出项存成了启动页（它当时还是固定按钮，不该被选），读到就改回来
        var written: String? = null
        val result = MenuConfig.loadStart(
            enabled = MenuConfig.DEFAULT_ENABLED,
            readString = { key ->
                if (key == SharedPreferencesUtil.MENU_START) MenuConfig.EXIT else null
            },
            writeString = { key, value ->
                if (key == SharedPreferencesUtil.MENU_START) written = value
            }
        )
        assertEquals("recommend", result)
        assertEquals("recommend", written)
    }

    // ---- 断网启动兜底：网络不可用时一律进缓存页 ----

    @Test
    fun resolveLaunchStart_online_usesUserSetting() {
        assertEquals(
            "myspace",
            MenuConfig.resolveLaunchStart(MenuConfig.DEFAULT_ENABLED, "myspace", true)
        )
        // 在线且从未设置过 → 默认推荐
        assertEquals(
            "recommend",
            MenuConfig.resolveLaunchStart(MenuConfig.DEFAULT_ENABLED, null, true)
        )
    }

    @Test
    fun resolveLaunchStart_offline_alwaysGoesToCache() {
        // 无论用户把启动页设成了哪一页，断网都进缓存页
        for (stored in listOf(null, "recommend", "search", "myspace", "settings")) {
            assertEquals(
                "local",
                MenuConfig.resolveLaunchStart(MenuConfig.DEFAULT_ENABLED, stored, false)
            )
        }
        // 启用列表异常（比如连推荐都缺）也不影响断网兜底
        assertEquals("local", MenuConfig.resolveLaunchStart(emptyList(), "recommend", false))
    }

    @Test
    fun resolveLaunchStart_offlineKeyIsFixedItem() {
        // 缓存是固定项：不存在「断网目标页被移入未启用」这种组合
        assertTrue(MenuConfig.OFFLINE_START in MenuConfig.FIXED_ITEMS)
        assertTrue(MenuConfig.OFFLINE_START in MenuConfig.ALL_ITEMS)
    }

    // ---- 动作项「继续播放」（26.11.07：默认不启用，用户可自己打开）----

    @Test
    fun resume_isActionItemButNotEnabledByDefault() {
        // 26.11.07 之前它是有会话就硬插到第一位的固定按钮，用户关不掉；
        // 现在进菜单配置、能排序能关掉，但默认必须是关的
        assertTrue(MenuConfig.RESUME in MenuConfig.ALL_ITEMS)
        assertTrue(MenuConfig.RESUME in MenuConfig.ACTION_ITEMS)
        assertTrue(MenuConfig.RESUME !in MenuConfig.DEFAULT_ENABLED)
        assertEquals(MenuConfig.EXIT, MenuConfig.DEFAULT_ENABLED.last())
    }

    @Test
    fun loadEnabled_oldDataWithoutResume_keepsItDisabled() {
        // 老用户存下的 menu_enabled 里没有 resume，升级后菜单不该突然多出「继续播放」
        val old = MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED)
        var wrote = false
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                if (key == SharedPreferencesUtil.MENU_ENABLED) old else null
            },
            readBoolean = { null },
            writeString = { _, _ -> wrote = true }
        )
        assertTrue(MenuConfig.RESUME !in result)
        // 配置本身合法（固定项齐全），不该被当成老数据改写
        assertEquals(false, wrote)
    }

    @Test
    fun loadEnabled_userEnabledResume_isPreserved() {
        // 用户在菜单设置里把「继续播放」放回已启用（并排在最前）：读回来顺序不能动
        val stored = MenuConfig.serialize(listOf(MenuConfig.RESUME) + MenuConfig.DEFAULT_ENABLED)
        var wrote = false
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                if (key == SharedPreferencesUtil.MENU_ENABLED) stored else null
            },
            readBoolean = { null },
            writeString = { _, _ -> wrote = true }
        )
        assertEquals(0, result.indexOf(MenuConfig.RESUME))
        assertEquals(stored, MenuConfig.serialize(result))
        assertEquals(false, wrote)
    }

    @Test
    fun resolveStart_resumeIsNeverAStartPage() {
        assertEquals(
            "recommend",
            MenuConfig.resolveStart(MenuConfig.DEFAULT_ENABLED, MenuConfig.RESUME)
        )
        // 连推荐都缺时跳过动作项，取第一个真正的页面
        assertEquals(
            "search",
            MenuConfig.resolveStart(listOf(MenuConfig.RESUME, MenuConfig.EXIT, "search"), null)
        )
        // 只剩动作项时退回默认启动页，不能返回 resume
        assertEquals("recommend", MenuConfig.resolveStart(listOf(MenuConfig.RESUME), null))
    }

    // ---- 可选私有项（如「扫一扫」）：用户关掉后不许再被加回来（反馈 118）----

    /**
     * 假的可选私有项 key。
     *
     * 本机同步了 `private/` 时 [MenuConfig.OPTIONAL_ITEMS] 就是真的 `scan_qr`，公共构建里它是空列表；
     * 两种情况都要能测，所以假 key 与真实私有项并存、互不干扰。
     */
    private val fakeOptional = "mock_optional"

    /** 假的「第二个可选私有项」，用来模拟私有构建以后再加新菜单项。 */
    private val fakeOptionalNew = "mock_optional_new"

    /** 传给 loadEnabled / saveEnabled 的可选项列表：真实私有项 + 假 key（与真实构建保持一致）。 */
    private val optionalWithFake = MenuConfig.OPTIONAL_ITEMS + fakeOptional

    /** 内存版 SharedPreferences：预置若干键，并收集写回。 */
    private class FakeStore(base: List<String>? = null, markers: Map<String, String> = emptyMap()) {
        val prefs = HashMap<String, String>()
        val writes = mutableListOf<Pair<String, String>>()

        init {
            if (base != null) prefs[SharedPreferencesUtil.MENU_ENABLED] = MenuConfig.serialize(base)
            prefs.putAll(markers)
        }

        val readString: (String) -> String? = { prefs[it] }
        val writeString: (String, String) -> Unit = { key, value ->
            prefs[key] = value
            writes.add(key to value)
        }
    }

    @Test
    fun loadEnabled_userDisabledOptionalItem_doesNotAddItBack() {
        // 用户在菜单设置里把可选项拖进未启用区：saveEnabled 写过 menu_optional_state_<key>，
        // 于是"缺项"不再被当成老数据补回来
        val store = FakeStore(
            MenuConfig.DEFAULT_ENABLED,
            mapOf(MenuConfig.optionalStateKey(fakeOptional) to "0")
        )
        val result = MenuConfig.loadEnabled(
            store.readString,
            { null },
            store.writeString,
            optionalWithFake
        )
        assertEquals(MenuConfig.DEFAULT_ENABLED, result)
        assertEquals(false, fakeOptional in result)
        assertEquals("缺项是用户自己关的，不该写回", emptyList<Pair<String, String>>(), store.writes)
    }

    @Test
    fun loadEnabled_userDisabledRealOptionalItem_doesNotAddItBack() {
        if (MenuConfig.OPTIONAL_ITEMS.isEmpty()) return // 公共构建没有可选私有项，跳过
        // 私有项（如「扫一扫」）：这就是反馈 118 的场景本身
        for (key in MenuConfig.OPTIONAL_ITEMS) {
            val withoutKey = MenuConfig.DEFAULT_ENABLED - key
            val store = FakeStore(withoutKey, mapOf(MenuConfig.optionalStateKey(key) to "0"))
            val result = MenuConfig.loadEnabled(store.readString, { null }, store.writeString)
            assertEquals(withoutKey, result)
            assertEquals(false, key in result)
            assertEquals(emptyList<Pair<String, String>>(), store.writes)
        }
    }

    @Test
    fun loadEnabled_oldDataWithoutOptionalItem_backfillsAtCanonicalPosition() {
        // 装私有功能之前存下的 menu_enabled 里没有这个 key、也没有标记：补一次，
        // 但要按规范位置插（「设置」之后），不是甩到菜单最底下
        val store = FakeStore(MenuConfig.DEFAULT_ENABLED)
        val result = MenuConfig.loadEnabled(
            store.readString,
            { null },
            store.writeString,
            optionalWithFake
        )
        // 除了新补进来的这一项，其余启用项与顺序都不该动
        assertEquals(MenuConfig.DEFAULT_ENABLED, result - fakeOptional)
        // 插在「设置」之后（规范位置），而不是被追到「退出」后面 —— 反馈 118 的症状
        assertTrue(result.indexOf(fakeOptional) > result.indexOf("settings"))
        assertEquals(MenuConfig.EXIT, result.last())
        assertEquals(MenuConfig.serialize(result), store.prefs[SharedPreferencesUtil.MENU_ENABLED])
    }

    @Test
    fun loadEnabled_userEnabledOptionalItem_isPreservedInPlace() {
        // 用户在菜单设置里显式启用了它并挪到「搜索」之后：读回来的顺序不能动
        val withOptional = MenuConfig.DEFAULT_ENABLED.toMutableList().also {
            it.add(it.indexOf("search") + 1, fakeOptional)
        }
        val store = FakeStore(
            withOptional,
            mapOf(MenuConfig.optionalStateKey(fakeOptional) to "1")
        )
        val result = MenuConfig.loadEnabled(
            store.readString,
            { null },
            store.writeString,
            optionalWithFake
        )
        assertEquals(withOptional, result)
        assertEquals(emptyList<Pair<String, String>>(), store.writes)
    }

    @Test
    fun saveEnabled_thenLoad_disabledOptionalItemStaysHidden() {
        // 端到端复现反馈 118：菜单设置里关掉它并保存，重进菜单不能又出现在最底下
        val store = FakeStore()
        val optional = optionalWithFake

        // 1) 首次读取：没有任何旧数据 → 可选项被补进来一次
        val first = MenuConfig.loadEnabled(store.readString, { null }, store.writeString, optional)
        assertTrue("首次读取应补入可选私有项", fakeOptional in first)

        // 2) 用户在菜单设置里把它拖进未启用区并保存
        MenuConfig.saveEnabled(first - fakeOptional, store.writeString, optional)

        // 3) 再读一次：必须保持隐藏（修复前这里会把它追加回末尾）
        val second = MenuConfig.loadEnabled(store.readString, { null }, store.writeString, optional)
        assertEquals(first - fakeOptional, second)
        assertEquals(false, fakeOptional in second)
    }

    @Test
    fun loadEnabled_newOptionalItemStillBackfilledAfterAnotherWasDisabled() {
        // 私有构建以后再加可选菜单项时，新 key 没有标记、仍然要补一次；
        // 已被用户关掉的老 key 不能因为「同批都有标记」被一起带进来
        val store = FakeStore(
            MenuConfig.DEFAULT_ENABLED,
            mapOf(MenuConfig.optionalStateKey(fakeOptional) to "0")
        )
        val result = MenuConfig.loadEnabled(
            store.readString,
            { null },
            store.writeString,
            optionalWithFake + fakeOptionalNew
        )
        assertEquals(false, fakeOptional in result)
        assertTrue("新可选项没有标记，应补入", fakeOptionalNew in result)
        assertEquals(MenuConfig.EXIT, result.last())
        assertEquals(MenuConfig.serialize(result), store.prefs[SharedPreferencesUtil.MENU_ENABLED])
    }

    @Test
    fun saveEnabled_recordsOptionalItemStateMarkers() {
        val written = HashMap<String, String>()
        val optional = optionalWithFake
        MenuConfig.saveEnabled(listOf("recommend", fakeOptional, MenuConfig.EXIT), { key, value ->
            written[key] = value
        }, optionalItems = optional)
        assertEquals("1", written[MenuConfig.optionalStateKey(fakeOptional)])

        written.clear()
        MenuConfig.saveEnabled(listOf("recommend", MenuConfig.EXIT), { key, value ->
            written[key] = value
        }, optionalItems = optional)
        assertEquals("0", written[MenuConfig.optionalStateKey(fakeOptional)])
    }

    @Test
    fun loadStart_storedResume_rewritesDefault() {
        var written: String? = null
        val result = MenuConfig.loadStart(
            enabled = MenuConfig.DEFAULT_ENABLED,
            readString = { key ->
                if (key == SharedPreferencesUtil.MENU_START) MenuConfig.RESUME else null
            },
            writeString = { key, value ->
                if (key == SharedPreferencesUtil.MENU_START) written = value
            }
        )
        assertEquals("recommend", result)
        assertEquals("recommend", written)
    }

    // ---- 动作项「听歌」（默认启用，位于缓存之后，不能当启动页，老用户回填一次） ----

    @Test
    fun loadEnabled_oldDataWithoutAudio_backfillsAfterLocal() {
        val old = MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.AUDIO })
        var written: String? = null
        val result = MenuConfig.loadEnabled(
            readString = { key -> if (key == SharedPreferencesUtil.MENU_ENABLED) old else null },
            readBoolean = { null },
            writeString = { _, value -> written = value }
        )
        assertEquals(MenuConfig.DEFAULT_ENABLED, result)
        assertEquals(MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED), written)
        assertEquals(result.indexOf("local") + 1, result.indexOf(MenuConfig.AUDIO))
    }

    @Test
    fun loadEnabled_userDisabledAudio_doesNotAddItBack() {
        val stored = MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.AUDIO })
        var wrote = false
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> stored
                    SharedPreferencesUtil.MENU_AUDIO_STATE -> "0"
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, _ -> wrote = true }
        )
        assertFalse(MenuConfig.AUDIO in result)
        assertFalse(wrote)
    }

    @Test
    fun resolveStart_audioIsNeverAStartPage() {
        assertTrue(MenuConfig.AUDIO in MenuConfig.ACTION_ITEMS)
        assertEquals("recommend", MenuConfig.resolveStart(MenuConfig.DEFAULT_ENABLED, MenuConfig.AUDIO))
        assertEquals("recommend", MenuConfig.resolveStart(listOf(MenuConfig.AUDIO), null))
    }

    // ---- 「短链跳转」（26.12.12：与私有「扫一扫」分开、入口放到一级页面） ----

    @Test
    fun shortLink_sitsRightBeforeSettingsInCanonicalOrder() {
        assertTrue(MenuConfig.SHORT_LINK in MenuConfig.ALL_ITEMS)
        assertTrue(MenuConfig.SHORT_LINK in MenuConfig.DEFAULT_ENABLED)
        // 工具类项聚在「缓存 / 设置」之间：短链跳转排在「设置」前一格
        assertEquals(
            MenuConfig.DEFAULT_ENABLED.indexOf("settings") - 1,
            MenuConfig.DEFAULT_ENABLED.indexOf(MenuConfig.SHORT_LINK)
        )
    }

    @Test
    fun loadEnabled_oldDataWithoutShortLink_backfillsBeforeSettings() {
        val old = MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.SHORT_LINK })
        var written: String? = null
        val result = MenuConfig.loadEnabled(
            readString = { key -> if (key == SharedPreferencesUtil.MENU_ENABLED) old else null },
            readBoolean = { null },
            writeString = { _, value -> written = value }
        )
        assertEquals(MenuConfig.DEFAULT_ENABLED, result)
        assertEquals(MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED), written)
        assertEquals(result.indexOf("settings") - 1, result.indexOf(MenuConfig.SHORT_LINK))
    }

    @Test
    fun loadEnabled_userDisabledShortLink_doesNotAddItBack() {
        val stored = MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.SHORT_LINK })
        var wrote = false
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> stored
                    SharedPreferencesUtil.MENU_SHORT_LINK_STATE -> "0"
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, _ -> wrote = true }
        )
        assertFalse(MenuConfig.SHORT_LINK in result)
        assertFalse(wrote)
    }

    @Test
    fun saveEnabled_recordsShortLinkState() {
        val written = HashMap<String, String>()
        MenuConfig.saveEnabled(
            listOf("recommend", "search", "local", "settings"),
            writeString = { key, value -> written[key] = value }
        )
        assertEquals("0", written[SharedPreferencesUtil.MENU_SHORT_LINK_STATE])
    }

    // ---- 「小黑屋」（26.12.12：主菜单加社区封禁公示入口） ----

    @Test
    fun blackroom_sitsRightAfterTimelineInCanonicalOrder() {
        assertTrue(MenuConfig.BLACKROOM in MenuConfig.ALL_ITEMS)
        assertTrue(MenuConfig.BLACKROOM in MenuConfig.DEFAULT_ENABLED)
        assertTrue(MenuConfig.BLACKROOM in MenuConfig.SWITCHABLE_KEYS)
        // 规范顺序（ALL_ITEMS）里紧跟「时间线」
        assertEquals(
            MenuConfig.ALL_ITEMS.indexOf("timeline") + 1,
            MenuConfig.ALL_ITEMS.indexOf(MenuConfig.BLACKROOM)
        )
        // 默认启用列表里「时间线」是关的，所以小黑屋直接排在「搜索」之前
        assertEquals(
            MenuConfig.DEFAULT_ENABLED.indexOf("search") - 1,
            MenuConfig.DEFAULT_ENABLED.indexOf(MenuConfig.BLACKROOM)
        )
    }

    @Test
    fun loadEnabled_oldDataWithoutBlackroom_backfillsAfterTimeline() {
        val old = MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.BLACKROOM })
        var written: String? = null
        val result = MenuConfig.loadEnabled(
            readString = { key -> if (key == SharedPreferencesUtil.MENU_ENABLED) old else null },
            readBoolean = { null },
            writeString = { _, value -> written = value }
        )
        assertEquals(MenuConfig.DEFAULT_ENABLED, result)
        assertEquals(MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED), written)
        assertEquals(result.indexOf("search") - 1, result.indexOf(MenuConfig.BLACKROOM))
    }

    @Test
    fun loadEnabled_userDisabledBlackroom_doesNotAddItBack() {
        val stored = MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED.filter { it != MenuConfig.BLACKROOM })
        var wrote = false
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> stored
                    SharedPreferencesUtil.MENU_BLACKROOM_STATE -> "0"
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, _ -> wrote = true }
        )
        assertFalse(MenuConfig.BLACKROOM in result)
        assertFalse(wrote)
    }

    @Test
    fun saveEnabled_recordsBlackroomState() {
        val written = HashMap<String, String>()
        MenuConfig.saveEnabled(
            listOf("recommend", "search", "local", "settings"),
            writeString = { key, value -> written[key] = value }
        )
        assertEquals("0", written[SharedPreferencesUtil.MENU_BLACKROOM_STATE])
    }
}
