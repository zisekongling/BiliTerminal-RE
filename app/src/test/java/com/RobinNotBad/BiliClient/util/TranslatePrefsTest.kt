package com.RobinNotBad.BiliClient.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * [TranslatePrefs] 纯配置读取、校验与默认值回退单测。
 */
class TranslatePrefsTest {

    @Before
    fun setUp() {
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
    }

    @After
    fun tearDown() {
        SharedPreferencesUtil.sharedPreferences = null
    }

    @Test
    fun defaults_matchExpectedValues() {
        val cfg = TranslatePrefs.currentConfig()
        assertTrue("评论区翻译总开关默认必须开启", TranslatePrefs.isReplyTranslateEnabled())
        assertEquals(TranslatePrefs.ENGINE_INDEX, cfg.engine)
        assertEquals(TranslatePrefs.DEFAULT_MODEL, cfg.model)
        assertEquals(TranslatePrefs.SOURCE_AUTO, cfg.sourceLang)
        assertEquals(TranslatePrefs.DEFAULT_TARGET_LANG, cfg.targetLang)
        assertEquals("", cfg.instruction)
        assertEquals("", cfg.glossary)
        assertEquals(TranslatePrefs.DEFAULT_MAX_TOKENS, cfg.maxTokens)
        assertEquals(TranslatePrefs.DEFAULT_TEMPERATURE, cfg.temperature, 0.0001f)
        assertEquals("支持语言总数应与脚本一致为 32 种", 32, TranslatePrefs.LANGUAGES.size)
    }

    @Test
    fun toggleReplyTranslateEnabled_persistsChoice() {
        SharedPreferencesUtil.putBoolean(SettingsKeys.REPLY_TRANSLATE_ENABLE, false)
        assertFalse(TranslatePrefs.isReplyTranslateEnabled())
        SharedPreferencesUtil.putBoolean(SettingsKeys.REPLY_TRANSLATE_ENABLE, true)
        assertTrue(TranslatePrefs.isReplyTranslateEnabled())
    }

    @Test
    fun invalidValues_fallbackSafely() {
        SharedPreferencesUtil.putString(SettingsKeys.TRANSLATE_ENGINE, "unknown")
        SharedPreferencesUtil.putString(SettingsKeys.TRANSLATE_MODEL, "GPT-999")
        SharedPreferencesUtil.putString(SettingsKeys.TRANSLATE_SOURCE_LANG, "xx_invalid")
        SharedPreferencesUtil.putString(SettingsKeys.TRANSLATE_TARGET_LANG, "yy_invalid")
        SharedPreferencesUtil.putInt(SettingsKeys.TRANSLATE_MAX_TOKENS, -10)
        SharedPreferencesUtil.putFloat(SettingsKeys.TRANSLATE_TEMPERATURE, Float.NaN)

        assertEquals(TranslatePrefs.DEFAULT_ENGINE, TranslatePrefs.engine())
        assertEquals(TranslatePrefs.DEFAULT_MODEL, TranslatePrefs.model())
        assertEquals(TranslatePrefs.SOURCE_AUTO, TranslatePrefs.sourceLang())
        assertEquals(TranslatePrefs.DEFAULT_TARGET_LANG, TranslatePrefs.targetLang())
        assertEquals(TranslatePrefs.DEFAULT_MAX_TOKENS, TranslatePrefs.maxTokens())
        assertEquals(TranslatePrefs.DEFAULT_TEMPERATURE, TranslatePrefs.temperature(), 0.0001f)
    }

    @Test
    fun outOfRangeNumbers_areClampedOrNormalized() {
        SharedPreferencesUtil.putInt(SettingsKeys.TRANSLATE_MAX_TOKENS, 999999)
        assertEquals(TranslatePrefs.MAX_MAX_TOKENS, TranslatePrefs.maxTokens())

        SharedPreferencesUtil.putFloat(SettingsKeys.TRANSLATE_TEMPERATURE, 5.5f)
        assertEquals(TranslatePrefs.MAX_TEMPERATURE, TranslatePrefs.temperature(), 0.0001f)

        SharedPreferencesUtil.putFloat(SettingsKeys.TRANSLATE_TEMPERATURE, -1.2f)
        assertEquals(TranslatePrefs.MIN_TEMPERATURE, TranslatePrefs.temperature(), 0.0001f)

        assertEquals(1, TranslatePrefs.normalizeMaxTokens("1"))
        assertEquals(32768, TranslatePrefs.normalizeMaxTokens(" 32768 "))
        assertNull(TranslatePrefs.normalizeMaxTokens("0"))
        assertNull(TranslatePrefs.normalizeMaxTokens("32769"))
        assertNull(TranslatePrefs.normalizeMaxTokens("abc"))

        assertEquals(0.0f, TranslatePrefs.normalizeTemperature("0")!!, 0.0001f)
        assertEquals(1.5f, TranslatePrefs.normalizeTemperature(" 1.5 ")!!, 0.0001f)
        assertEquals(2.0f, TranslatePrefs.normalizeTemperature("2.0")!!, 0.0001f)
        assertNull(TranslatePrefs.normalizeTemperature("-0.1"))
        assertNull(TranslatePrefs.normalizeTemperature("2.1"))
        assertNull(TranslatePrefs.normalizeTemperature("NaN"))
    }

    @Test
    fun toGrpcLocale_mapsStandardAndScriptCodes() {
        assertEquals("zh", TranslatePrefs.toGrpcLocale("zh").language)
        assertEquals("en", TranslatePrefs.toGrpcLocale("en").language)
        assertEquals("ja", TranslatePrefs.toGrpcLocale("ja").language)
        assertEquals("fil", TranslatePrefs.toGrpcLocale("fil").language)
        assertEquals("uk", TranslatePrefs.toGrpcLocale("ukr_cyrl").language)
        assertEquals("fa", TranslatePrefs.toGrpcLocale("fas_arab").language)
        assertEquals("cs", TranslatePrefs.toGrpcLocale("ces_latn").language)
        assertEquals("el", TranslatePrefs.toGrpcLocale("ell_grek").language)
        assertEquals("nb", TranslatePrefs.toGrpcLocale("nob_latn").language)
        assertEquals("bg", TranslatePrefs.toGrpcLocale("bul_cyrl").language)
        assertEquals(Locale.SIMPLIFIED_CHINESE.language, TranslatePrefs.toGrpcLocale("invalid").language)
    }

    @Test
    fun resetToDefaults_clearsParametersButKeepsMasterSwitch() {
        SharedPreferencesUtil.putBoolean(SettingsKeys.REPLY_TRANSLATE_ENABLE, false)
        SharedPreferencesUtil.putString(SettingsKeys.TRANSLATE_ENGINE, TranslatePrefs.ENGINE_GRPC)
        SharedPreferencesUtil.putString(SettingsKeys.TRANSLATE_MODEL, "Index-Translate-2B")
        SharedPreferencesUtil.putString(SettingsKeys.TRANSLATE_SOURCE_LANG, "ja")
        SharedPreferencesUtil.putString(SettingsKeys.TRANSLATE_TARGET_LANG, "en")
        SharedPreferencesUtil.putString(SettingsKeys.TRANSLATE_INSTRUCTION, "口语化")
        SharedPreferencesUtil.putString(SettingsKeys.TRANSLATE_GLOSSARY, "术语:term")
        SharedPreferencesUtil.putInt(SettingsKeys.TRANSLATE_MAX_TOKENS, 1024)
        SharedPreferencesUtil.putFloat(SettingsKeys.TRANSLATE_TEMPERATURE, 0.7f)

        TranslatePrefs.resetToDefaults()

        assertFalse("恢复默认设置不应重置评论区翻译总开关", TranslatePrefs.isReplyTranslateEnabled())
        val cfg = TranslatePrefs.currentConfig()
        assertEquals(TranslatePrefs.DEFAULT_ENGINE, cfg.engine)
        assertEquals(TranslatePrefs.DEFAULT_MODEL, cfg.model)
        assertEquals(TranslatePrefs.SOURCE_AUTO, cfg.sourceLang)
        assertEquals(TranslatePrefs.DEFAULT_TARGET_LANG, cfg.targetLang)
        assertEquals("", cfg.instruction)
        assertEquals("", cfg.glossary)
        assertEquals(TranslatePrefs.DEFAULT_MAX_TOKENS, cfg.maxTokens)
        assertEquals(TranslatePrefs.DEFAULT_TEMPERATURE, cfg.temperature, 0.0001f)
    }
}
