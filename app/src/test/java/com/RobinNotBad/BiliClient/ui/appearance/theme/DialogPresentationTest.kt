package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DialogPresentationTest {
    private fun archive(block: String, requires: String = "[\"dialog.presentation_v1\"]"): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { z ->
            val files = mapOf("manifest.json" to """{"schemaVersion":1,"id":"org.test.sheet","name":"demo","author":"tester","version":"1","requires":$requires}""",
                "theme.json" to block)
            for ((path, text) in files) {
                z.putNextEntry(ZipEntry(path)); z.write(text.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    @Test fun actualImporterAndExporterPreservePerRoleSlots() {
        val sample = """{"dialogPresentation":{"notice":{"closeLabel":"close","textAlign":"center"},"share":{"icons":"host","layout":"cards"}}}"""
        val parsed = ThemePackageCodec.decodeZipBytes(archive(sample))
        assertTrue(parsed.validation.errors.toString(), parsed.isSuccess)
        val def = parsed.definition!!
        assertEquals("center", def.dialogPresentation!!.variants["notice"]!!.textAlign)
        assertEquals("cards", def.dialogPresentation!!.variants["share"]!!.layout)
        assertFalse("selection" in def.dialogPresentation!!.variants)
        val roundTrip = ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(def))
        assertTrue(roundTrip.validation.errors.toString(), roundTrip.isSuccess)
        assertEquals(def.dialogPresentation, roundTrip.definition!!.dialogPresentation)
    }

    @Test fun oldPackagesRemainNativeAndCapabilityIsExplicit() {
        assertTrue(ThemePackageCodec.decodeZipBytes(archive("{}", "[]")).isSuccess)
        assertFalse(ThemePackageCodec.decodeZipBytes(archive("{}")).isSuccess)
        assertFalse(ThemePackageCodec.decodeZipBytes(archive("""{"dialogPresentation":{"menu":{"layout":"list"}}}""", "[]")).isSuccess)
    }

    @Test fun protectedDataAndUnboundedInputsAreNotPartOfTheContract() {
        for (block in listOf("null", "[]", "{}", """{"confirm":{"layout":"cards"}}""", """{"input":{"layout":"cards"}}""",
            """{"menu":{"action":"send"}}""", """{"share":{"icons":"file:///pic"}}""", """{"menu":{"closeLabel":"close"}}""",
            """{"notice":{"titleAlign":true}}""", """{"share":{"bind":"recipient.name"}}""", """{"notice":{"alpha":"0"}}""")) {
            val result = ThemePackageCodec.decodeZipBytes(archive("""{"dialogPresentation":$block}"""))
            assertFalse(block, result.isSuccess)
        }
    }
}
