package com.RobinNotBad.BiliClient.ui.appearance.theme

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class MessageComposerCodecTest {
    private fun bytes(payload: String, req: String = """["message.composer_v1"]"""): ByteArray {
        val result = ByteArrayOutputStream()
        ZipOutputStream(result).use { zip ->
            val manifest = """{"schemaVersion":1,"id":"org.example.checkdm","name":"check","author":"test","version":"1","requires":$req}"""
            for ((p, s) in listOf("manifest.json" to manifest, "theme.json" to payload)) {
                zip.putNextEntry(ZipEntry(p)); zip.write(s.toByteArray()); zip.closeEntry()
            }
        }
        return result.toByteArray()
    }
    @Test fun packageRoundTripPreservesAuthoredChoices() {
        val body = """{"messageComposer":{"launcher":"center","controls":"row","tools":["emote","image","newline","phrases"],"jumpOnNew":true}}"""
        val imported = ThemePackageCodec.decodeZip(bytes(body).inputStream())
        assertTrue(imported.validation.errors.joinToString(), imported.isSuccess)
        val definition = imported.definition!!
        val again = ThemePackageCodec.decodeZip(ThemePackageCodec.encodeZip(definition).inputStream())
        assertEquals(definition.messageComposer, again.definition?.messageComposer)
    }
    @Test fun invalidTypesActionsUnknownKeysCannotImport() {
        for (bad in listOf("""{"bind":"private.body"}""", """{"action":"send"}""", """{"jumpOnNew":"true"}""",
                """{"launcher":false}""", """{"tools":["image","image","image","image"]}""", "null")) {
            assertFalse(ThemePackageCodec.decodeZip(bytes("""{"messageComposer":$bad}""").inputStream()).isSuccess)
        }
        assertFalse(ThemePackageCodec.decodeZip(bytes("""{"messageComposer":{}}""", "[]").inputStream()).isSuccess)
        assertFalse(ThemePackageCodec.decodeZip(bytes("{}", """["message.composer_v1"]""").inputStream()).isSuccess)
        assertTrue(ThemePackageCodec.decodeZip(bytes("{}", "[]").inputStream()).isSuccess)
    }
}
