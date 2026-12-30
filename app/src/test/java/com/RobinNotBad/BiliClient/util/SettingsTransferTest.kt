package com.RobinNotBad.BiliClient.util

import android.content.SharedPreferences
import com.RobinNotBad.BiliClient.player.PlayerUiLayout
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.lang.reflect.Proxy

class SettingsTransferTest {
    private class Store(initial: Map<String, Any?> = emptyMap()) : SettingsTransfer.Store {
        val values = initial.toMutableMap()
        val reads = mutableListOf<String>()
        val updates = mutableListOf<Map<String, Any?>>()
        var failures = 0
        override fun read(key: String): Any? = values[key].also { reads += key }
        override fun commit(changes: Map<String, Any?>): Boolean {
            updates += changes.toMap()
            for ((key, value) in changes) if (value == null) values.remove(key) else values[key] = value
            return if (failures > 0) {
                failures--
                false // 模拟 Android commit() 先改内存、磁盘失败。
            } else true
        }
    }

    private fun json(vararg fields: Pair<String, Any?>): String = JSONObject()
        .put("format", SettingsTransfer.FORMAT).put("version", SettingsTransfer.VERSION)
        .put("settings", JSONObject().also { obj ->
            fields.forEach { (key, value) -> obj.put(key, value ?: JSONObject.NULL) }
        }).toString()

    private fun invalid(reason: SettingsTransfer.Failure, block: () -> Unit) {
        try {
            block()
            fail("应拒绝非法设置文件")
        } catch (e: SettingsTransfer.Invalid) {
            assertEquals(reason, e.reason)
        }
    }

    @Test fun exportOnlyReadsReviewedKeysAndNeverSerializesIdentityOrUserContent() {
        val privateKeys = listOf("cookies", "csrf", "mid", "access_key", "refresh_token",
            SettingsKeys.SCREEN_PROFILE, SettingsKeys.DPI, SettingsKeys.DISGUISE_CODE,
            SettingsKeys.SAVE_PATH_VIDEO, SettingsKeys.UI_FONT_PATH, SettingsKeys.UI_BACKGROUND_LIST,
            "terminal_install_id", "terminal_device_key",
            "terminal_privacy_consent_version", "terminal_feedback_attach_mid",
            SettingsKeys.PLAYER_DANMAKU_BLOCK_WORDS, SettingsKeys.QUICK_PHRASES,
            SettingsKeys.SPLASH_TEXT, SettingsKeys.DEV_LOG_FILE, "private_unreviewed_key",
            "search_history", "myspace_pins")
        val source = Store(privateKeys.associateWith { "synthetic-not-portable" } +
            (SettingsKeys.THEME to "theme_bilibili_pink") +
            (SettingsKeys.MARQUEE_ENABLE to false))
        val exported = SettingsTransfer.export(source)
        assertEquals(2, exported.count)
        assertEquals(0, exported.skipped)
        assertFalse(exported.json.contains("synthetic-not-portable"))
        assertTrue(source.reads.none { it in privateKeys })
        assertTrue(SettingsTransfer.supportedKeys.none { it in privateKeys })
        assertTrue(source.updates.isEmpty())
    }

    @Test fun roundTripMergesTypesAndLeavesMissingValuesAndAccountsAlone() {
        val source = Store(mapOf(
            SettingsKeys.MARQUEE_ENABLE to false,
            SettingsKeys.PLAYER_SUBTITLE_SIZE to 13,
            SettingsKeys.FONT_SIZE_SCALE to 1.25f,
            SettingsKeys.UI_STYLE to "m3_strict",
            SettingsKeys.PLAYER_UI_LAYOUT to PlayerUiLayout.encode(PlayerUiLayout.DEFAULT)
        ))
        val imported = SettingsTransfer.decode(SettingsTransfer.export(source).json)
        val target = Store(mapOf("cookies" to "destination-cookie", "mid" to 123L,
            SettingsKeys.UI_STYLE to "classic",
            SettingsKeys.RELATED_ENABLE to false,
            AppearanceManager.PREF_KEY_VERSION to 4))
        val plan = SettingsTransfer.plan(imported, target)
        assertEquals(5, plan.changedCount)
        assertTrue(target.updates.isEmpty())
        assertEquals(SettingsTransfer.WriteResult.APPLIED, SettingsTransfer.apply(plan, target))
        assertEquals(1, target.updates.size)
        source.values.forEach { (key, value) -> assertEquals(value, target.values[key]) }
        assertEquals(false, target.values[SettingsKeys.RELATED_ENABLE])
        assertEquals("destination-cookie", target.values["cookies"])
        assertEquals(123L, target.values["mid"])
        assertEquals(5, target.values[AppearanceManager.PREF_KEY_VERSION])
    }

    @Test fun roundListIsPortableButRoundAdaptationAndMissingKeysStayLocal() {
        val list = SettingsKeys.UI_ROUND_LIST_EFFECT
        val videoFit = SettingsKeys.PLAYER_UI_ROUND_VIDEO_FIT
        val round = SettingsKeys.UI_ROUND
        val source = Store(mapOf(
            list to false,
            videoFit to true,
            round to true
        ))
        val decoded = SettingsTransfer.decode(SettingsTransfer.export(source).json)
        val target = Store(mapOf(
            list to true,
            videoFit to false,
            round to false
        ))
        val plan = SettingsTransfer.plan(decoded, target)
        assertEquals(2, plan.changedCount)
        assertEquals(SettingsTransfer.WriteResult.APPLIED, SettingsTransfer.apply(plan, target))
        assertEquals(false, target.values[list])
        assertEquals(true, target.values[videoFit])
        assertEquals(false, target.values[round])
        assertFalse(round in source.reads)
        val oldDump = SettingsTransfer.decode(json(SettingsKeys.MARQUEE_ENABLE to false))
        val oldPlan = SettingsTransfer.plan(oldDump, target)
        assertEquals(SettingsTransfer.WriteResult.APPLIED, SettingsTransfer.apply(oldPlan, target))
        assertEquals(false, target.values[list])
        assertEquals(true, target.values[videoFit])
        assertEquals(false, target.values[round])
    }

    @Test fun actualQualityNoticeIsPortableAndMissingKeyKeepsDestinationChoice() {
        val key = SettingsKeys.PLAYER_ACTUAL_QUALITY_NOTIFY_ENABLE
        val source = Store(mapOf(key to false))
        val target = Store(mapOf(key to true))
        val plan = SettingsTransfer.plan(SettingsTransfer.decode(SettingsTransfer.export(source).json), target)
        assertEquals(1, plan.changedCount)
        assertEquals(SettingsTransfer.WriteResult.APPLIED, SettingsTransfer.apply(plan, target))
        assertEquals(false, target.values[key])
        val oldPlan = SettingsTransfer.plan(SettingsTransfer.decode(json()), target)
        assertEquals(SettingsTransfer.WriteResult.UNCHANGED, SettingsTransfer.apply(oldPlan, target))
        assertEquals(false, target.values[key])
    }

    @Test fun pageRoundOptionsAreNeitherExportedNorImported() {
        val keys = listOf(
            SettingsKeys.UI_ROUND_TOPBAR,
            SettingsKeys.UI_ROUND_REPLY,
            SettingsKeys.UI_ROUND_IMAGE,
            "player_ui_round_controls", "media_ui_round_layout"
        )
        val source = Store(keys.associateWith { true })
        val exported = SettingsTransfer.export(source)
        assertEquals(0, exported.count)
        assertTrue(source.reads.none { it in keys })
        assertTrue(SettingsTransfer.supportedKeys.none { it in keys })

        // 即使其他版本的设置文件显式包含这些键，也不能覆盖本机状态。
        val incoming = SettingsTransfer.decode(json(*keys.map { it to true }.toTypedArray()))
        val target = Store(keys.associateWith { false })
        val plan = SettingsTransfer.plan(incoming, target)
        assertEquals(keys.size, plan.skipped)
        assertEquals(SettingsTransfer.WriteResult.UNCHANGED, SettingsTransfer.apply(plan, target))
        assertTrue(target.reads.none { it in keys })
        assertTrue(target.updates.isEmpty())
        for (key in keys) assertEquals(key, false, target.values[key])
    }

    @Test fun quickScaleSwitchAndHoldRoundTripButUnknownHoldIsRejected() {
        val fields = mapOf(SettingsKeys.PLAYER_QUICK_SCALE to false, SettingsKeys.PLAYER_QUICK_SCALE_HOLD_MS to "750")
        val store = Store()
        val plan = SettingsTransfer.plan(SettingsTransfer.decode(SettingsTransfer.export(Store(fields)).json), store)
        assertEquals(2, plan.changedCount)
        assertEquals(SettingsTransfer.WriteResult.APPLIED, SettingsTransfer.apply(plan, store))
        for ((key, value) in fields) assertEquals(value, store.values[key])
        invalid(SettingsTransfer.Failure.INVALID_SETTING) {
            SettingsTransfer.decode(json(SettingsKeys.PLAYER_QUICK_SCALE_HOLD_MS to "30000"))
        }
    }

    @Test fun unknownAndSensitiveInputKeysIgnoredAndNeverReadFromTarget() {
        val decoded = SettingsTransfer.decode(json("cookies" to "foreign-cookie", "mid" to 999L,
            "some_future_key" to JSONObject().put("nested", 1), SettingsKeys.SCREEN_PROFILE to "foreign-calibration",
            SettingsKeys.MARQUEE_ENABLE to false))
        val target = Store(mapOf("cookies" to "local-cookie", "mid" to 1L,
            SettingsKeys.SCREEN_PROFILE to "local-calibration"))
        val plan = SettingsTransfer.plan(decoded, target)
        assertEquals(4, plan.skipped)
        assertEquals(1, plan.changedCount)
        assertEquals(SettingsTransfer.WriteResult.APPLIED, SettingsTransfer.apply(plan, target))
        assertEquals("local-cookie", target.values["cookies"])
        assertEquals("local-calibration", target.values[SettingsKeys.SCREEN_PROFILE])
        assertFalse("cookies" in target.reads)
        assertFalse("mid" in target.reads)
    }

    @Test fun onlyAnImportThatEnablesGlassNeedsAWarning() {
        val key = SettingsKeys.UI_LIQUID_GLASS
        for (old in listOf(null, false, true)) {
            for (requested in listOf(null, false, true)) {
                val store = Store(if (old == null) emptyMap() else mapOf(key to old))
                val input = if (requested == null) json() else json(key to requested)
                val plan = SettingsTransfer.plan(SettingsTransfer.decode(input), store)
                assertEquals(old != true && requested == true, plan.enablesLiquidGlass)
                assertTrue(store.updates.isEmpty())
            }
        }
    }

    @Test fun oneBadKnownValueRejectsBeforeAnyWrites() {
        val store = Store(mapOf(SettingsKeys.MARQUEE_ENABLE to true))
        invalid(SettingsTransfer.Failure.INVALID_SETTING) {
            SettingsTransfer.plan(SettingsTransfer.decode(json(SettingsKeys.MARQUEE_ENABLE to false,
                SettingsKeys.PLAYER_SUBTITLE_SIZE to "123")), store)
        }
        assertTrue(store.updates.isEmpty())
        assertTrue(store.reads.isEmpty())
        assertEquals(true, store.values[SettingsKeys.MARQUEE_ENABLE])
    }

    @Test fun shapeTypeRangesAndUnknownVersionsAreRejected() {
        invalid(SettingsTransfer.Failure.FORMAT) { SettingsTransfer.decode("{\"cookies\":\"fake\"}") }
        invalid(SettingsTransfer.Failure.VERSION) {
            SettingsTransfer.decode(JSONObject(json()).put("version", 2).toString())
        }
        invalid(SettingsTransfer.Failure.FORMAT) {
            SettingsTransfer.decode(JSONObject(json()).put("version", "1").toString())
        }
        for ((key, value) in listOf(
            SettingsKeys.MARQUEE_ENABLE to "false", SettingsKeys.MARQUEE_ENABLE to null,
            SettingsKeys.PLAYER_SUBTITLE_SIZE to 0, SettingsKeys.PLAYER_SUBTITLE_SIZE to 13.5,
            SettingsKeys.PLAYER_SUBTITLE_SIZE to Long.MAX_VALUE, SettingsKeys.FONT_SIZE_SCALE to 999,
            SettingsKeys.UI_STYLE to "unrecognized", SettingsKeys.PLAYER_UI_LAYOUT to "not-layout",
            SettingsKeys.PLAYER_DANMAKU_TRANSPARENCY to -0.1
        )) invalid(SettingsTransfer.Failure.INVALID_SETTING) { SettingsTransfer.decode(json(key to value)) }
    }

    @Test fun malformedAndDuplicateKeysRejectedAcrossAndroidAndJvmParsers() {
        for (text in listOf(json() + "garbage", json() + "\u0000", json().replace('\"', '\''),
            """{"format":"rebili-settings","version":1,"settings":{"marquee_enable":false,"marquee_enable":true}}""",
            """{"format":"rebili-settings","version":1,"settings":{"marquee_enable":false,"marquee_\u0065nable":true}}""",
            """{"format":"rebili-settings","version":1,"settings":{"x":[[[[[[[]]]]]]]}}""",
            """{"format":"rebili-settings","version":1,"settings":{"x":01}}""",
            """{"format":"rebili-settings","version":1,"settings":{} ,}""",
            json() + " ".repeat(SettingsTransfer.MAX_IMPORT_BYTES)
        )) invalid(SettingsTransfer.Failure.FORMAT) { SettingsTransfer.decode(text) }
    }

    @Test fun wrongTypedStoredSettingsAreSkippedNotCoercedOnExport() {
        val export = SettingsTransfer.export(Store(mapOf(
            SettingsKeys.FONT_SIZE_SCALE to "1.3",
            SettingsKeys.UI_STYLE to "https://fake.invalid",
            SettingsKeys.PLAYER_SUBTITLE_SIZE to -1,
            SettingsKeys.MARQUEE_ENABLE to true)))
        assertEquals(1, export.count)
        assertEquals(3, export.skipped)
        assertFalse(export.json.contains("fake.invalid"))
    }

    @Test fun menuAndMySpaceTransferDoNotLeakOrRemoveLocalEntries() {
        val menu = SharedPreferencesUtil.MENU_ENABLED
        val source = Store(mapOf(menu to "recommend;source-only-private;search;local;settings;resume",
            SharedPreferencesUtil.MENU_START to "recommend",
            MySpaceConfig.KEY_MAIN to "favorite;source-only-private",
            MySpaceConfig.KEY_MORE to "history;source-only-more"))
        val exported = SettingsTransfer.export(source)
        assertFalse(exported.json.contains("source-only"))
        val target = Store(mapOf(menu to "recommend;target-only-private;search;local;settings",
            SharedPreferencesUtil.MENU_OPTIONAL_STATE_PREFIX + "target-only-private" to "1",
            MySpaceConfig.KEY_MAIN to "favorite;target-only-private",
            MySpaceConfig.KEY_MORE to "history;target-only-more"))
        val plan = SettingsTransfer.plan(SettingsTransfer.decode(exported.json), target)
        assertEquals(SettingsTransfer.WriteResult.APPLIED, SettingsTransfer.apply(plan, target))
        assertEquals("recommend;target-only-private;search;local;settings;resume", target.values[menu])
        assertTrue((target.values[MySpaceConfig.KEY_MAIN] as String).contains("target-only-private"))
        assertTrue((target.values[MySpaceConfig.KEY_MORE] as String).contains("target-only-more"))
        assertEquals("1", target.values[SharedPreferencesUtil.MENU_OPTIONAL_STATE_PREFIX + "target-only-private"])
        assertEquals("0", target.values[SharedPreferencesUtil.MENU_EXIT_STATE])
        assertFalse(target.updates.single().keys.any { it.startsWith(SharedPreferencesUtil.MENU_OPTIONAL_STATE_PREFIX) })
    }

    @Test fun rejectMissingFixedMenusActionStartAndPartialMySpace() {
        invalid(SettingsTransfer.Failure.INVALID_SETTING) {
            SettingsTransfer.decode(json(SharedPreferencesUtil.MENU_ENABLED to "local;settings"))
        }
        invalid(SettingsTransfer.Failure.INVALID_SETTING) {
            SettingsTransfer.decode(json(SharedPreferencesUtil.MENU_START to "exit"))
        }
        invalid(SettingsTransfer.Failure.INVALID_SETTING) {
            SettingsTransfer.decode(json(MySpaceConfig.KEY_MAIN to "favorite"))
        }
        invalid(SettingsTransfer.Failure.INVALID_SETTING) {
            SettingsTransfer.decode(json(MySpaceConfig.KEY_MAIN to "favorite", MySpaceConfig.KEY_MORE to "favorite"))
        }
    }

    @Test fun stalePreviewNeverWrites() {
        val decoded = SettingsTransfer.decode(json(SettingsKeys.MARQUEE_ENABLE to false,
            SettingsKeys.UI_STYLE to "classic"))
        val store = Store(mapOf(SettingsKeys.MARQUEE_ENABLE to true))
        val plan = SettingsTransfer.plan(decoded, store)
        store.values[SettingsKeys.UI_STYLE] = "energy"
        assertEquals(SettingsTransfer.WriteResult.STALE, SettingsTransfer.apply(plan, store))
        assertTrue(store.updates.isEmpty())
    }

    @Test fun noChangeProducesNoWriteNorAppearanceVersionBump() {
        val store = Store(mapOf(SettingsKeys.MARQUEE_ENABLE to true, AppearanceManager.PREF_KEY_VERSION to 7))
        val plan = SettingsTransfer.plan(SettingsTransfer.decode(json(SettingsKeys.MARQUEE_ENABLE to true)), store)
        assertFalse(plan.hasChanges)
        assertEquals(SettingsTransfer.WriteResult.UNCHANGED, SettingsTransfer.apply(plan, store))
        assertTrue(store.updates.isEmpty())
    }

    @Test fun emptyOrOnlyUnknownNeverClears() {
        val store = Store(mapOf(SettingsKeys.MARQUEE_ENABLE to true, "mid" to 1))
        for (input in listOf(json(), json("unknown" to "value"))) {
            val plan = SettingsTransfer.plan(SettingsTransfer.decode(input), store)
            assertEquals(SettingsTransfer.WriteResult.UNCHANGED, SettingsTransfer.apply(plan, store))
        }
        assertTrue(store.updates.isEmpty())
    }

    @Test fun failedCommitRestoresOnlyChangedValuesIncludingWrongLegacyType() {
        val initial = mapOf(SettingsKeys.MARQUEE_ENABLE to "legacy-wrong-type", "mid" to 17L,
            AppearanceManager.PREF_KEY_VERSION to 3)
        val store = Store(initial)
        val plan = SettingsTransfer.plan(SettingsTransfer.decode(json(SettingsKeys.MARQUEE_ENABLE to false,
            SettingsKeys.UI_STYLE to "classic")), store)
        store.failures = 1
        assertEquals(SettingsTransfer.WriteResult.FAILED_RESTORED, SettingsTransfer.apply(plan, store))
        assertEquals(initial, store.values)
        assertEquals(2, store.updates.size)
        assertFalse(store.updates.any { "mid" in it })
    }

    @Test fun failedRollbackNeverClaimsRestored() {
        val store = Store()
        val plan = SettingsTransfer.plan(SettingsTransfer.decode(json(SettingsKeys.MARQUEE_ENABLE to false)), store)
        store.failures = 2
        assertEquals(SettingsTransfer.WriteResult.FAILED_RESTORE, SettingsTransfer.apply(plan, store))
    }

    @Test fun actualPreferencesAdapterReadsAndWritesTypedValuesWithoutEnumeratingAccounts() {
        // 复用共享 JVM 假存档；代理给 getXxx 补上真实 Android 的跨类型抛错语义。
        val raw = FakeSharedPreferences()
        raw.edit().putString("cookies", "do-not-read")
            .putBoolean(SettingsKeys.MARQUEE_ENABLE, true)
            .putInt(SettingsKeys.PLAYER_SUBTITLE_SIZE, 11)
            .putFloat(SettingsKeys.FONT_SIZE_SCALE, 1f)
            .putString(SettingsKeys.THEME, "theme_bilibili_pink").commit()
        val expectedTypes = mapOf("getString" to String::class.java, "getBoolean" to Boolean::class.javaObjectType,
            "getInt" to Int::class.javaObjectType, "getFloat" to Float::class.javaObjectType,
            "getLong" to Long::class.javaObjectType, "getStringSet" to Set::class.java)
        val guarded = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { _, method, args ->
            check(method.name != "getAll")
            check(args?.firstOrNull() != "cookies")
            if (method.name in expectedTypes) {
                val stored = raw.getAll()[requireNotNull(args)[0] as String]
                if (stored != null && !expectedTypes.getValue(method.name).isInstance(stored))
                    throw ClassCastException()
            }
            method.invoke(raw, *(args ?: emptyArray()))
        } as SharedPreferences
        val store = SettingsTransfer.PreferenceStore(guarded)
        val exported = SettingsTransfer.decode(SettingsTransfer.export(store).json)
        assertEquals(4, SettingsTransfer.plan(exported, Store()).incomingCount)
        val transfer = SettingsTransfer.decode(json(SettingsKeys.MARQUEE_ENABLE to false,
            SettingsKeys.PLAYER_SUBTITLE_SIZE to 16, SettingsKeys.FONT_SIZE_SCALE to 1.5,
            SettingsKeys.THEME to "theme_classic_gray"))
        assertEquals(SettingsTransfer.WriteResult.APPLIED,
            SettingsTransfer.apply(SettingsTransfer.plan(transfer, store), store))
        assertEquals(false, raw.getBoolean(SettingsKeys.MARQUEE_ENABLE, true))
        assertEquals(16, raw.getInt(SettingsKeys.PLAYER_SUBTITLE_SIZE, 0))
        assertEquals(1.5f, raw.getFloat(SettingsKeys.FONT_SIZE_SCALE, 0f), 0f)
        assertEquals("theme_classic_gray", raw.getString(SettingsKeys.THEME, null))
        assertEquals("do-not-read", raw.getString("cookies", null))
    }

    @Test fun fileRoundTripDoesNotOverwriteExistingBackup() {
        val dir = Files.createTempDirectory("rebili-settings-transfer").toFile()
        try {
            val source = Store(mapOf(SettingsKeys.UI_STYLE to "energy"))
            val first = SettingsTransferFiles.write(dir, SettingsTransfer.export(source).json, 0)
            val next = SettingsTransferFiles.write(dir, json(SettingsKeys.UI_STYLE to "classic"), 0)
            assertNotEquals(first, next)
            assertEquals(2, dir.listFiles()?.size)
            val target = Store()
            val plan = SettingsTransfer.plan(SettingsTransfer.decode(SettingsTransferFiles.read(first.inputStream())), target)
            assertEquals(SettingsTransfer.WriteResult.APPLIED, SettingsTransfer.apply(plan, target))
            assertEquals("energy", target.values[SettingsKeys.UI_STYLE])
            assertTrue(next.readText().contains("classic"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun streamingFileSizeLimitAndInvalidUtf8AreRejected() {
        val excessive = ByteArrayInputStream(ByteArray(SettingsTransfer.MAX_IMPORT_BYTES + 1))
        invalid(SettingsTransfer.Failure.FORMAT) { SettingsTransferFiles.read(excessive) }
        try {
            SettingsTransferFiles.read(ByteArrayInputStream(byteArrayOf(0xc3.toByte(), 0x28)))
            fail("不应接纳损坏 UTF-8")
        } catch (_: java.nio.charset.CharacterCodingException) { }
    }
}
