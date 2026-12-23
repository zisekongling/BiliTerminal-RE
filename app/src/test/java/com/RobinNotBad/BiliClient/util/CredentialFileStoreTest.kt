package com.RobinNotBad.BiliClient.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CredentialFileStoreTest {

    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("cred-store-test").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `默认文件名含UID与时间戳并带json后缀`() {
        val nameWithMid = CredentialFileStore.defaultExportFileName(123456L, 1_700_000_000_000L)
        assertTrue(nameWithMid.startsWith("rebili-account-123456-"))
        assertTrue(nameWithMid.endsWith(".json"))

        val nameNoMid = CredentialFileStore.defaultExportFileName(0L, 1_700_000_000_000L)
        assertTrue(nameNoMid.startsWith("rebili-account-"))
        assertTrue(nameNoMid.endsWith(".json"))
    }

    @Test
    fun `文件名校验与自动补全后缀`() {
        assertEquals("backup.json", CredentialFileStore.sanitizeFileName("backup"))
        assertEquals("backup.JSON", CredentialFileStore.sanitizeFileName("  backup.JSON  "))
        assertNull(CredentialFileStore.sanitizeFileName(""))
        assertNull(CredentialFileStore.sanitizeFileName(".json"))
        assertNull(CredentialFileStore.sanitizeFileName(".."))
        assertNull(CredentialFileStore.sanitizeFileName("../evil.json"))
        assertNull(CredentialFileStore.sanitizeFileName("a/b.json"))
        assertNull(CredentialFileStore.sanitizeFileName("a\\b.json"))
        assertNull(CredentialFileStore.sanitizeFileName("bad:name.json"))
    }

    @Test
    fun `原子写入与覆盖`() {
        val first = CredentialFileStore.writeText(root, "acc", """{"cookies":"a=1"}""")
        assertTrue(first.isSuccess)
        val file = first.getOrThrow()
        assertEquals("acc.json", file.name)
        assertEquals("""{"cookies":"a=1"}""", file.readText(Charsets.UTF_8))

        val overwritten = CredentialFileStore.writeText(root, "acc.json", """{"cookies":"b=2"}""")
        assertTrue(overwritten.isSuccess)
        assertEquals("""{"cookies":"b=2"}""", file.readText(Charsets.UTF_8))
    }
}
