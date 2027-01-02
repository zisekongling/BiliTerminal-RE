package com.RobinNotBad.BiliClient.activity.reply

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException

class ReplyCardFilesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun saveUsesSystemPickerBeforeAndroidTen() {
        for (api in listOf(19, 21, 28, 29, 34)) {
            assertEquals(api >= 29, ReplyCardFiles.useGallery(api))
        }
    }

    @Test fun previewShareAndBothSavePathsReuseTheSameBytes() {
        var renders = 0
        val original = ReplyCardFiles.stage(temp.root) { renders++; it.writeText("image") }
        val preview = requireNotNull(ReplyCardFiles.resolve(temp.root, original.name))
        assertEquals(original, preview)
        val output = ByteArrayOutputStream()
        ReplyCardFiles.copyDocument(preview) { output }
        ReplyCardFiles.publish(preview) {
            assertEquals(original, it)
            assertEquals("image", it.readText())
            "Pictures"
        }
        assertEquals(1, renders)
        assertArrayEquals(output.toByteArray(), original.readBytes())
        assertEquals(preview, ReplyCardFiles.resolve(temp.root, original.name))
    }

    @Test fun viewerRejectsUrlsPathsMissingAndEmptyFiles() {
        val file = ReplyCardFiles.stage(temp.root) { it.writeText("image") }
        val other = File(file.parentFile, "other.png").apply { writeText("test") }
        for (name in listOf(null, "", "../other.png", "https://example.invalid/a.png", other.name,
            file.absolutePath, "./${file.name}", "ReBili-123.jpg")) {
            assertNull(ReplyCardFiles.resolve(temp.root, name))
        }
        file.writeText("")
        assertNull(ReplyCardFiles.resolve(temp.root, file.name))
        assertTrue(file.delete())
        assertNull(ReplyCardFiles.resolve(temp.root, file.name))
    }

    @Test fun cleanupOnlyDeletesOldGeneratedImages() {
        fun stage() = ReplyCardFiles.stage(temp.root) { it.writeText("image") }
        val a = stage()
        val b = stage()
        assertNotEquals(a, b)
        assertEquals(File(temp.root, ReplyCardFiles.DIRECTORY), a.parentFile)
        assertEquals("png", a.extension)
        val other = File(a.parentFile, "other.png").apply { writeText("test") }
        assertTrue(other.setLastModified(1))
        assertTrue(a.setLastModified(1))
        stage()
        assertFalse(a.exists())
        assertTrue(b.exists())
        assertTrue(other.exists())
    }

    @Test fun failedSaveCanBeRetriedWithoutRenderingAgain() {
        val file = ReplyCardFiles.stage(temp.root) { it.writeText("image") }
        assertThrows(SecurityException::class.java) { ReplyCardFiles.publish(file) { throw SecurityException() } }
        assertThrows(IllegalStateException::class.java) { ReplyCardFiles.publish(file) { null } }
        assertThrows(IllegalStateException::class.java) { ReplyCardFiles.copyDocument(file) { null } }
        assertThrows(CancellationException::class.java) {
            ReplyCardFiles.copyDocument(file) { throw CancellationException() }
        }
        val output = ByteArrayOutputStream()
        ReplyCardFiles.copyDocument(file) { output }
        assertEquals("image", output.toString())
        assertEquals("image", file.readText())
    }

    @Test fun failedEmptyAndCancelledRendersLeaveNoPartialFiles() {
        for (failure in 0..2) {
            val result = runCatching {
                ReplyCardFiles.stage(temp.root) {
                    if (failure != 0) it.writeText("partial")
                    if (failure == 1) error("写入失败")
                    if (failure == 2) throw CancellationException()
                }
            }
            assertTrue(result.isFailure)
            if (failure == 2) assertTrue(result.exceptionOrNull() is CancellationException)
            assertTrue(File(temp.root, ReplyCardFiles.DIRECTORY).listFiles()!!.isEmpty())
        }
    }
}
