package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.pow

class InAppNoticePresentationTest {
    @Test fun onlyOpaqueColorsAndClosedEnums() {
        val v = InAppNoticePresentation("capsule")
        assertTrue(v.valid())
        assertTrue(v.copy(form="banner", edge="top", timing="reading", background="#aBc9f0").valid())
        for (c in listOf("#00234567", "red", "#fff", " #102030", "@off", "message.body"))
            assertFalse(v.copy(background=c).valid())
        assertFalse(v.copy(form="invisible").valid())
        assertFalse(v.copy(timing="immediate").valid())
        assertFalse(v.copy(edge="fullScreen").valid())
    }

    @Test fun readingTimeCannotShortenOrResurrectTheOldNotification() {
        val v = InAppNoticePresentation("capsule", timing="reading")
        assertEquals(2000, v.remainingMs(0, 0, 1950))
        assertEquals(4500, v.remainingMs(10, 0, 4500))
        assertEquals(3450, v.remainingMs(10, 1050, 4500))
        assertEquals(7400, v.remainingMs(Int.MAX_VALUE, 0, 1950))
        assertEquals(0, v.remainingMs(0, 5000, 1950))
        assertEquals(2500, v.copy(timing="host").remainingMs(150, 0, 2500))
    }

    @Test fun nativeTextAlwaysMeetsNormalTextContrast() {
        for (n in 0..255) for (rgb in listOf(n * 0x010101, n shl 16, n shl 8, n)) {
            fun linear(i: Int): Double = ((i and 255) / 255.0).let { if(it <= .04045) it / 12.92 else ((it + .055)/1.055).pow(2.4) }
            val l = .2126 * linear(rgb shr 16) + .7152 * linear(rgb shr 8) + .0722 * linear(rgb)
            val contrast = if (InAppNoticePresentation.foreground(rgb) == -1) 1.05 / (l + .05) else (l + .05) / .05
            assertTrue(contrast >= 4.5)
        }
    }

    @Test fun unknownAndSensitivePagesUseTheNativeHost() {
        for (id in listOf(null, "settings.appearance", "message.private", "message.center", "login",
                          "disguise.calculator", "player", "video.player", "arbitrary.future.page"))
            assertFalse(InAppNoticePresentation.supportsPage(id))
        assertTrue(InAppNoticePresentation.supportsPage("menu.main"))
        assertTrue(InAppNoticePresentation.supportsPage("video.detail"))
    }

    @Test fun shakeNeedsANativeNoticeAndSurvivesTwoHostImports() {
        val manifest = ThemeManifest(id = "org.example.shake", name = "demo", author = "demo", version = "1",
            requires = listOf(InAppNoticePresentation.CAPABILITY), optional = listOf(InAppNoticePresentation.SHAKE))
        val theme = ThemeDefinition(manifest = manifest, noticePresentation = InAppNoticePresentation("banner"))
        val first = ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(theme))
        assertTrue(first.validation.errors.toString(), first.isSuccess)
        val second = ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(first.definition!!))
        assertEquals(manifest.optional, second.definition!!.manifest.optional)
        val withoutNotice = ThemeDefinition(manifest.copy(requires = emptyList()))
        assertFalse(ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(withoutNotice)).isSuccess)
    }

    @Test fun actualPackageCodecRoundTripAndTypeRejection() {
        val feature = InAppNoticePresentation.CAPABILITY
        val source = ThemeDefinition(
            ThemeManifest(id="org.example.fixture",name="demo",author="demo",version="1",requires=listOf(feature)),
            noticePresentation=InAppNoticePresentation("capsule","top","reading","#204552",true))
        val result = ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(source))
        assertTrue(result.validation.errors.toString(), result.validation.isValid)
        assertEquals(source.noticePresentation, result.definition?.noticePresentation)
        for (invalid in listOf("""{"form":"banner","onClick":"send"}""", """{"form":"banner","unreadHint":"true"}""",
                """{"form":"capsule","background":"#00000001"}""","null","{}")) {
            val theme = JSONObject("""{"noticePresentation":$invalid}""")
            assertTrue(runCatching { InAppNoticePresentation.decode(theme) }.isFailure)
        }
        assertFalse(ThemeValidator.validateDefinition(source.copy(noticePresentation=null)).isValid)
        assertFalse(ThemeValidator.validateDefinition(source.copy(manifest=source.manifest.copy(requires=emptyList()))).isValid)
    }
}
