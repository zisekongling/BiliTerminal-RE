package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CredentialQrCodecTest {

    @Test
    fun `短文本与长凭据JSON往返一致`() {
        val shortJson = """{"cookies":"SESSDATA=abc; DedeUserID=123","refresh_token":"rt"}"""
        val shortEncoded = CredentialQrCodec.encode(shortJson)
        assertNotNull(shortEncoded)
        assertTrue(CredentialQrCodec.isCredentialQr(shortEncoded))
        assertEquals(shortJson, CredentialQrCodec.decode(shortEncoded))

        val longCookie = "SESSDATA=" + "a1b2c3d4".repeat(40) + "; bili_jct=xyz; DedeUserID=123456"
        val longJson = """{"cookies":"$longCookie","refresh_token":"${"r".repeat(64)}","access_key":"${"k".repeat(32)}"}"""
        val longEncoded = CredentialQrCodec.encode(longJson)
        assertNotNull(longEncoded)
        assertTrue(longEncoded!!.startsWith("rebili://cred/v1?z="))
        assertTrue(longEncoded.length < longJson.length)
        assertEquals(longJson, CredentialQrCodec.decode(longEncoded))
    }

    @Test
    fun `非法输入与非本协议返回null`() {
        assertNull(CredentialQrCodec.encode(""))
        assertNull(CredentialQrCodec.encode("   "))
        assertFalse(CredentialQrCodec.isCredentialQr("https://www.bilibili.com/video/BV1xx411c7mD"))
        assertNull(CredentialQrCodec.decode("https://www.bilibili.com"))
        assertNull(CredentialQrCodec.decode("rebili://cred/v1?x=abc"))
        assertNull(CredentialQrCodec.decode("rebili://cred/v1?z=!!!notbase64!!!"))
        assertNull(CredentialQrCodec.decode("rebili://cred/v1?p="))
    }

    @Test
    fun `Base64URL兼容填充与标准字符`() {
        val sample = "hello world 你好世界!".toByteArray(Charsets.UTF_8)
        val encoded = CredentialQrCodec.encodeBase64Url(sample)
        assertFalse(encoded.contains("="))
        assertEquals(
            "hello world 你好世界!",
            String(CredentialQrCodec.decodeBase64Url("$encoded==")!!, Charsets.UTF_8)
        )
    }

    @Test
    fun `超长解压内容被拒绝`() {
        val huge = "x".repeat(CredentialQrCodec.MAX_DECOMPRESSED_BYTES + 1024)
        val encoded = CredentialQrCodec.encode(huge)
        assertNotNull(encoded)
        assertNull(CredentialQrCodec.decode(encoded))
    }
}
