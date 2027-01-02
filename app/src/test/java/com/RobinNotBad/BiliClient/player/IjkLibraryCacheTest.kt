package com.RobinNotBad.BiliClient.player

import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IjkLibraryCacheTest {
    @get:Rule val temp = TemporaryFolder()
    private val abi = "armeabi-v7a"
    private val names = PlayerNativeLibPolicy.NATIVE_LIB_FILES
    private fun apk(version: Int, count: Int = 3): File = temp.newFile().also { apk ->
        ZipOutputStream(apk.outputStream()).use { zip ->
            names.take(count).forEach {
                zip.putNextEntry(ZipEntry("lib/$abi/$it"))
                zip.write(byteArrayOf(1, version.toByte()))
                zip.closeEntry()
            }
        }
    }

    @Test fun sameSizeUpgradeReplacesOldLibraries() {
        val dir = temp.newFolder()
        IjkLibraryCache.extract(apk(1), abi, dir)
        IjkLibraryCache.extract(apk(2), abi, dir)
        names.forEach { assertArrayEquals(byteArrayOf(1, 2), File(dir, it).readBytes()) }
    }

    @Test fun truncatedCacheIsRebuilt() {
        val apk = apk(1)
        val dir = IjkLibraryCache.extract(apk, abi, temp.newFolder())
        File(dir, names.first()).writeBytes(byteArrayOf(5))
        IjkLibraryCache.extract(apk, abi, dir)
        assertEquals(2L, File(dir, names.first()).length())
    }

    @Test(expected = IOException::class) fun incompletePackageCannotReuseOldFiles() {
        val dir = IjkLibraryCache.extract(apk(1), abi, temp.newFolder())
        IjkLibraryCache.extract(apk(2, 2), abi, dir)
    }
}
