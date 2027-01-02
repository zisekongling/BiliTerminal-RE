package com.RobinNotBad.BiliClient.activity.reply

import com.RobinNotBad.BiliClient.activity.reply.ReplyCardFiles.Destination
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReplyCardFilesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun saveDestinationUsesSystemPickerBeforeAndroidTen() {
        for (api in listOf(19, 21, 28, 29, 34)) {
            assertEquals(Destination.SHARE, ReplyCardFiles.destination(false, api))
            assertEquals(if (api < 29) Destination.DOCUMENT else Destination.GALLERY,
                ReplyCardFiles.destination(true, api))
        }
    }

    @Test fun shareAndDocumentHaveIndependentFilesAndNoGalleryPublication() {
        fun stage(dest: Destination) = ReplyCardFiles.stage(temp.root, dest, { it.writeText("image") }) {
            error("不应发布")
        }
        val a = stage(Destination.SHARE)
        val b = stage(Destination.DOCUMENT)
        assertNotEquals(a, b)
        assertTrue(a.isFile && b.isFile)
        assertEquals(File(temp.root, "terminal/reply-cards"), a.parentFile)
        assertEquals("png", a.extension)
        assertTrue(a.setLastModified(1))
        stage(Destination.SHARE)
        assertFalse(a.exists())
        assertTrue(b.exists())
    }

    @Test fun galleryPublishesOnlyCompleteDataAndRemovesTemporaryCopy() {
        val file = ReplyCardFiles.stage(temp.root, Destination.GALLERY, { it.writeText("complete") }) {
            assertEquals("complete", it.readText())
            "Pictures"
        }
        assertFalse(file.exists())
    }

    @Test fun failedWriteDeniedPublicationAndEmptyFileLeaveNoPartialImages() {
        for (failure in 0..3) {
            val result = runCatching {
                ReplyCardFiles.stage(temp.root, Destination.GALLERY, {
                    if (failure != 0) it.writeText("data")
                    if (failure == 1) error("中断")
                }) {
                    if (failure == 2) throw SecurityException()
                    null
                }
            }
            assertTrue(result.isFailure)
            assertTrue(File(temp.root, ReplyCardFiles.DIRECTORY).listFiles()!!.isEmpty())
        }
    }

    @Test fun cancelledRenderNeverPublishesOrRetainsTheDraft() {
        val result = runCatching {
            ReplyCardFiles.stage(temp.root, Destination.DOCUMENT, {
                it.writeText("partial")
                throw java.util.concurrent.CancellationException()
            }) { error("取消后不应发布") }
        }
        assertTrue(result.exceptionOrNull() is java.util.concurrent.CancellationException)
        assertTrue(File(temp.root, ReplyCardFiles.DIRECTORY).listFiles()!!.isEmpty())
    }
}
