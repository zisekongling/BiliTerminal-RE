package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpecialLoginParserTest {

    private val fullInfo = """
        {"cookies":"SESSDATA=abc; bili_jct=csrf; DedeUserID=12345; buvid3=x","refresh_token":"rt","access_key":"ak"}
    """.trimIndent()

    @Test
    fun parse_fullInfo_success() {
        val result = SpecialLoginParser.parse(fullInfo)
        assertTrue("完整登录信息应解析成功：$result", result is SpecialLoginParser.Result.Success)
        result as SpecialLoginParser.Result.Success
        assertEquals("SESSDATA=abc; bili_jct=csrf; DedeUserID=12345; buvid3=x", result.cookies)
        assertEquals("rt", result.refreshToken)
        assertEquals("ak", result.accessKey)
        assertEquals(12345L, result.mid)
    }

    @Test
    fun parse_withoutAccessKey_successAndAccessKeyNull() {
        val result = SpecialLoginParser.parse("{\"cookies\":\"DedeUserID=1\",\"refresh_token\":\"rt\"}")
        assertTrue(result is SpecialLoginParser.Result.Success)
        assertEquals(null, (result as SpecialLoginParser.Result.Success).accessKey)
    }

    @Test
    fun parse_surroundingWhitespace_trimmed() {
        val result = SpecialLoginParser.parse("  \n$fullInfo \n ")
        assertTrue("前后空白应被容忍：$result", result is SpecialLoginParser.Result.Success)
    }

    @Test
    fun parse_emptyOrNull_failure() {
        assertTrue(SpecialLoginParser.parse(null) is SpecialLoginParser.Result.Failure)
        assertTrue(SpecialLoginParser.parse("") is SpecialLoginParser.Result.Failure)
        assertTrue(SpecialLoginParser.parse("   ") is SpecialLoginParser.Result.Failure)
    }

    @Test
    fun parse_notJson_failure() {
        assertTrue(SpecialLoginParser.parse("随便一段文字") is SpecialLoginParser.Result.Failure)
        assertTrue(SpecialLoginParser.parse("[1,2,3]") is SpecialLoginParser.Result.Failure)
        assertTrue(SpecialLoginParser.parse("cookies=abc;DedeUserID=1") is SpecialLoginParser.Result.Failure)
    }

    @Test
    fun parse_missingCookiesField_failure() {
        val result = SpecialLoginParser.parse("{\"refresh_token\":\"rt\"}")
        assertTrue(result is SpecialLoginParser.Result.Failure)
    }

    @Test
    fun parse_emptyCookies_failure() {
        assertTrue(
            SpecialLoginParser.parse("{\"cookies\":\"  \",\"refresh_token\":\"rt\"}")
                    is SpecialLoginParser.Result.Failure
        )
    }

    @Test
    fun parse_missingRefreshToken_failure() {
        val result = SpecialLoginParser.parse("{\"cookies\":\"DedeUserID=1\"}")
        assertTrue(result is SpecialLoginParser.Result.Failure)
    }

    @Test
    fun parse_accessKeyOnly_success() {
        // 只搬 access_key 也是合法输入：App 端令牌 30 天内可直用，到期需重新登录。
        // 旧实现强制要 refresh_token，会把这种「只有 app 令牌」的包直接拒掉。
        val result = SpecialLoginParser.parse("{\"cookies\":\"DedeUserID=1\",\"access_key\":\"ak\"}")
        assertTrue("只有 access_key 也应导入成功：$result", result is SpecialLoginParser.Result.Success)
        result as SpecialLoginParser.Result.Success
        assertEquals("", result.refreshToken)
        assertEquals("ak", result.accessKey)
        assertEquals(1L, result.mid)
    }

    @Test
    fun parse_noRenewableCredential_failureMessageMentionsBoth() {
        // 两样都没有 = 过期后无法自救，必须拒绝，且提示里要点明缺的是哪两样
        val result = SpecialLoginParser.parse("{\"cookies\":\"DedeUserID=1\"}")
        assertTrue(result is SpecialLoginParser.Result.Failure)
        val message = (result as SpecialLoginParser.Result.Failure).message.toString()
        assertTrue("提示应提到 refresh_token：$message", message.contains("refresh_token"))
        assertTrue("提示应提到 access_key：$message", message.contains("access_key"))
    }

    @Test
    fun parse_cookiesWithoutDedeUserId_failure() {
        val result = SpecialLoginParser.parse("{\"cookies\":\"SESSDATA=abc\",\"refresh_token\":\"rt\"}")
        assertTrue("cookies 里没有 DedeUserID 应失败", result is SpecialLoginParser.Result.Failure)
    }

    @Test
    fun parse_dedeUserIdNotANumber_failure() {
        val result = SpecialLoginParser.parse("{\"cookies\":\"DedeUserID=abc\",\"refresh_token\":\"rt\"}")
        assertTrue("DedeUserID 不是数字应失败而不是崩溃", result is SpecialLoginParser.Result.Failure)
    }

    @Test
    fun parse_jsonNullTokens_areTreatedAsMissing() {
        // org.json 的 optString 对 JSON null 返回字符串 "null"，若不挡掉，
        // 会把字面量 "null" 存成 Cookie / refresh_token（看着有值，实则每次鉴权都失败）
        val nullCookies = SpecialLoginParser.parse(
            "{\"cookies\":null,\"refresh_token\":\"rt\"}"
        )
        assertTrue("cookies 是 JSON null 应判缺失：$nullCookies", nullCookies is SpecialLoginParser.Result.Failure)

        val nullToken = SpecialLoginParser.parse(
            "{\"cookies\":\"DedeUserID=1\",\"refresh_token\":null}"
        )
        assertTrue("refresh_token 是 JSON null 应判缺失：$nullToken", nullToken is SpecialLoginParser.Result.Failure)
    }

    @Test
    fun parse_jsonNullOptionalFields_becomeEmptyOrNull() {
        val result = SpecialLoginParser.parse(
            "{\"cookies\":\"DedeUserID=1\",\"refresh_token\":\"rt\",\"access_key\":null,\"name\":null,\"avatar\":null}"
        )
        assertTrue(result is SpecialLoginParser.Result.Success)
        result as SpecialLoginParser.Result.Success
        assertEquals("字面量 null 不能当 access_key 存下来", null, result.accessKey)
        assertEquals("", result.name)
        assertEquals("", result.avatar)
    }

    @Test
    fun parse_failureMessagesAreNotEmpty() {
        val cases = listOf(
            "",
            "不是json",
            "{\"refresh_token\":\"rt\"}",
            "{\"cookies\":\"SESSDATA=abc\",\"refresh_token\":\"rt\"}",
        )
        for (case in cases) {
            val result = SpecialLoginParser.parse(case)
            assertTrue("应失败：$case", result is SpecialLoginParser.Result.Failure)
            assertTrue("失败原因不能为空", (result as SpecialLoginParser.Result.Failure).message.isNotBlank())
        }
    }

    // ==================== parseAny：单账号 / 多账号 / 裸数组 ====================
    // 多账号格式是本机「一键导出全部账号」后换设备搬家的载体。这组用例锁的是
    // 「导出的东西必须能被自己读回来」以及「一条坏数据不能让整批静默半成功」。

    @Test
    fun parseAny_singleAccount_returnsSingle() {
        val parsed = SpecialLoginParser.parseAny(fullInfo)
        assertTrue("单账号输入应走 Single：$parsed", parsed is SpecialLoginParser.ParseResult.Single)
        assertEquals(12345L, (parsed as SpecialLoginParser.ParseResult.Single).account.mid)
    }

    @Test
    fun parseAny_bareArray_returnsBatch() {
        val raw = """
            [
              {"cookies":"SESSDATA=a; DedeUserID=1","refresh_token":"r1"},
              {"cookies":"SESSDATA=b; DedeUserID=2","refresh_token":"r2"}
            ]
        """.trimIndent()

        val parsed = SpecialLoginParser.parseAny(raw)
        assertTrue(parsed is SpecialLoginParser.ParseResult.Batch)
        parsed as SpecialLoginParser.ParseResult.Batch
        assertEquals(listOf(1L, 2L), parsed.accounts.map { it.mid })
        assertEquals(0, parsed.deduped)
    }

    @Test
    fun parseAny_exportEnvelope_returnsBatchAndKeepsNameAndAvatar() {
        val raw = """
            {"format":"rebili.accounts","version":1,"exported_at":123,
             "accounts":[
               {"mid":1,"name":"甲","avatar":"https://a/1.png","cookies":"SESSDATA=a; DedeUserID=1","refresh_token":"r1","access_key":"k1"},
               {"mid":2,"name":"乙","cookies":"SESSDATA=b; DedeUserID=2","refresh_token":"r2"}
             ]}
        """.trimIndent()

        val parsed = SpecialLoginParser.parseAny(raw) as SpecialLoginParser.ParseResult.Batch
        assertEquals(2, parsed.accounts.size)
        assertEquals("甲", parsed.accounts[0].name)
        assertEquals("https://a/1.png", parsed.accounts[0].avatar)
        assertEquals("k1", parsed.accounts[0].accessKey)
        // 第二条没有 access_key → null（而不是字符串 "null"）
        assertEquals(null, parsed.accounts[1].accessKey)
    }

    @Test
    fun parseAny_duplicateMidInBatch_keepsLastAndCountsDeduped() {
        val raw = """
            [
              {"cookies":"SESSDATA=old; DedeUserID=1","refresh_token":"r-old"},
              {"cookies":"SESSDATA=new; DedeUserID=1","refresh_token":"r-new"}
            ]
        """.trimIndent()

        val parsed = SpecialLoginParser.parseAny(raw) as SpecialLoginParser.ParseResult.Batch

        assertEquals(1, parsed.accounts.size)
        assertEquals(1, parsed.deduped)
        assertEquals("后出现的那条应胜出", "r-new", parsed.accounts[0].refreshToken)
        assertEquals("SESSDATA=new; DedeUserID=1", parsed.accounts[0].cookies)
    }

    @Test
    fun parseAny_declaredMidMismatchCookie_failure() {
        val raw = """{"mid":2,"cookies":"SESSDATA=a; DedeUserID=1","refresh_token":"r"}"""

        val parsed = SpecialLoginParser.parseAny(raw)

        assertTrue("mid 与 Cookie 不一致必须整条拒绝：$parsed", parsed is SpecialLoginParser.ParseResult.Failure)
    }

    @Test
    fun parseAny_oneBrokenAccount_failsWholeBatch() {
        val raw = """
            [
              {"cookies":"SESSDATA=a; DedeUserID=1","refresh_token":"r1"},
              {"cookies":"SESSDATA=b","refresh_token":"r2"}
            ]
        """.trimIndent()

        val parsed = SpecialLoginParser.parseAny(raw)

        assertTrue("不许写半截：只要有一条坏数据就整批失败", parsed is SpecialLoginParser.ParseResult.Failure)
        assertTrue(
            "错误提示要指出是第几个账号",
            (parsed as SpecialLoginParser.ParseResult.Failure).message.contains("第 2 个账号")
        )
    }

    @Test
    fun parseAny_emptyAccountsArray_failure() {
        assertTrue(
            SpecialLoginParser.parseAny("[]") is SpecialLoginParser.ParseResult.Failure
        )
        assertTrue(
            SpecialLoginParser.parseAny("""{"format":"rebili.accounts","accounts":[]}""")
                    is SpecialLoginParser.ParseResult.Failure
        )
    }

    @Test
    fun parseAny_accountsFieldNotArray_failure() {
        assertTrue(
            SpecialLoginParser.parseAny("""{"accounts":"oops"}""")
                    is SpecialLoginParser.ParseResult.Failure
        )
    }

    @Test
    fun parseAny_explicitNullNameAndAvatar_becomeEmptyStrings() {
        val raw = """{"cookies":"SESSDATA=a; DedeUserID=1","refresh_token":"r","name":null,"avatar":null}"""

        val parsed = SpecialLoginParser.parseAny(raw) as SpecialLoginParser.ParseResult.Single

        assertEquals("", parsed.account.name)
        assertEquals("", parsed.account.avatar)
    }

    @Test
    fun parseAny_emptyInput_failure() {
        assertTrue(SpecialLoginParser.parseAny(null) is SpecialLoginParser.ParseResult.Failure)
        assertTrue(SpecialLoginParser.parseAny("   ") is SpecialLoginParser.ParseResult.Failure)
    }

    // ==================== 非 JSON 输入：直接粘贴的 Cookie ====================
    // 用户手上多半不是本机导出的 JSON，而是浏览器里复制的一整段 Cookie。
    // 这组用例锁两件事：常见几种粘贴形态都能认出来；认不出来的要给出能照着做的原因。

    /** 解析并断言成功，省掉各用例重复的类型判断与转换。 */
    private fun successOf(raw: String): SpecialLoginParser.Result.Success {
        val result = SpecialLoginParser.parse(raw)
        assertTrue("应解析成功：" + raw + " -> " + result, result is SpecialLoginParser.Result.Success)
        return result as SpecialLoginParser.Result.Success
    }

    @Test
    fun parse_cookieHeader_success() {
        val result = successOf("Cookie: SESSDATA=abc; bili_jct=csrf; DedeUserID=12345")

        assertEquals(12345L, result.mid)
        assertEquals("SESSDATA=abc; bili_jct=csrf; DedeUserID=12345", result.cookies)
        assertEquals("粘贴进来的 Cookie 没有续期凭证", "", result.refreshToken)
        assertEquals(null, result.accessKey)
        assertTrue("必须标记成「只能用到自然过期」：" + result, result.pastedOnly)
    }

    @Test
    fun parse_plainCookieString_success() {
        val result = successOf("SESSDATA=abc; DedeUserID=99")

        assertEquals(99L, result.mid)
        assertEquals("SESSDATA=abc; DedeUserID=99", result.cookies)
        assertTrue(result.pastedOnly)
    }

    @Test
    fun parse_urlEncodedForm_success() {
        // 从 URL 里抄出来的 a=1&b=2：值不能在 & 处粘成一串
        val result = successOf("SESSDATA=abc&bili_jct=csrf&DedeUserID=42")

        assertEquals(42L, result.mid)
        assertTrue("值应被 & 切开：" + result.cookies, result.cookies.contains("SESSDATA=abc;"))
        assertTrue("值应被 & 切开：" + result.cookies, result.cookies.contains("bili_jct=csrf"))
        assertTrue("值应被 & 切开：" + result.cookies, result.cookies.contains("DedeUserID=42"))
    }

    @Test
    fun parse_netscapeCookiesTxt_success() {
        // curl / wget 用的 cookies.txt：七列制表符分隔，整行没有等号，键值正则匹配不到
        val raw = "# Netscape HTTP Cookie File\n" +
                ".bilibili.com\tTRUE\t/\tTRUE\t1893456000\tSESSDATA\tabc%2Cdef\n" +
                ".bilibili.com\tTRUE\t/\tFALSE\t0\tDedeUserID\t777\n"

        val result = successOf(raw)

        assertEquals(777L, result.mid)
        assertEquals("SESSDATA=abc%2Cdef; DedeUserID=777", result.cookies)
    }

    @Test
    fun parse_lowercaseAndMixedCaseKeys_normalized() {
        val result = successOf("sessdata=abc; dedeuserid=7; BILI_JCT=csrf")

        assertEquals(7L, result.mid)
        assertEquals("SESSDATA=abc; bili_jct=csrf; DedeUserID=7", result.cookies)
    }

    @Test
    fun parse_fullWidthColonAndQuotedValues_success() {
        // 中文输入法下打出来的全角冒号，以及 JSON 风格带引号的值
        val result = successOf("SESSDATA：\"abc\" ; DedeUserID：'8'")

        assertEquals(8L, result.mid)
        assertEquals("SESSDATA=abc; DedeUserID=8", result.cookies)
    }

    @Test
    fun parse_headerNoise_dropped() {
        // 整段请求头复制过来时混着这些：它们不是 Cookie，塞进 Cookie 串会把请求弄脏
        val raw = "GET /x HTTP/1.1\n" +
                "Host: api.bilibili.com\n" +
                "Referer: https://www.bilibili.com/\n" +
                "Cookie: SESSDATA=abc; DedeUserID=5\n" +
                "Set-Cookie: path=/; domain=.bilibili.com; expires=Wed, 01 Jan 2025 00:00:00 GMT; HttpOnly"

        val result = successOf(raw)

        assertEquals("SESSDATA=abc; DedeUserID=5", result.cookies)
    }

    @Test
    fun parse_unknownKeysDropped_knownKeysKept() {
        val result = successOf("SESSDATA=abc; DedeUserID=5; my_own_key=zzz; buvid3=b3")

        assertEquals("SESSDATA=abc; DedeUserID=5; buvid3=b3", result.cookies)
    }

    @Test
    fun parse_withoutSessdata_failureMessageMentionsSessdata() {
        val result = SpecialLoginParser.parse("DedeUserID=12345; bili_jct=csrf")

        assertTrue(result is SpecialLoginParser.Result.Failure)
        val message = (result as SpecialLoginParser.Result.Failure).message.toString()
        assertTrue("提示应点名 SESSDATA：" + message, message.contains("SESSDATA"))
    }

    @Test
    fun parse_withoutDedeUserId_failureMessageMentionsDedeUserId() {
        val result = SpecialLoginParser.parse("SESSDATA=abc; bili_jct=csrf")

        assertTrue(result is SpecialLoginParser.Result.Failure)
        val message = (result as SpecialLoginParser.Result.Failure).message.toString()
        assertTrue("提示应点名 DedeUserID：" + message, message.contains("DedeUserID"))
    }

    @Test
    fun parse_pastedDedeUserIdNotANumber_failure() {
        val result = SpecialLoginParser.parse("SESSDATA=abc; DedeUserID=zzz")

        assertTrue("DedeUserID 不是数字应失败而不是崩溃", result is SpecialLoginParser.Result.Failure)
    }

    @Test
    fun parse_pastedDedeUserIdZeroOrNegative_failure() {
        assertTrue(SpecialLoginParser.parse("SESSDATA=abc; DedeUserID=0") is SpecialLoginParser.Result.Failure)
        assertTrue(SpecialLoginParser.parse("SESSDATA=abc; DedeUserID=-1") is SpecialLoginParser.Result.Failure)
    }

    @Test
    fun parse_pastedEmptySessdata_failure() {
        // 半截内容里的空值不能当成有效登录态
        val result = SpecialLoginParser.parse("SESSDATA=; DedeUserID=5")

        assertTrue("SESSDATA 为空应判失败：" + result, result is SpecialLoginParser.Result.Failure)
    }

    @Test
    fun parse_pastedFailureMessagesAreNotEmpty() {
        val cases = listOf(
            "随便一段文字",
            "SESSDATA=abc",
            "DedeUserID=1",
            "SESSDATA=abc; DedeUserID=zzz"
        )
        for (case in cases) {
            val result = SpecialLoginParser.parse(case)
            assertTrue("应失败：" + case, result is SpecialLoginParser.Result.Failure)
            assertTrue("失败原因不能为空", (result as SpecialLoginParser.Result.Failure).message.isNotBlank())
        }
    }

    @Test
    fun parseAny_pastedCookie_returnsSingle() {
        val parsed = SpecialLoginParser.parseAny("SESSDATA=abc; bili_jct=csrf; DedeUserID=321")

        assertTrue("粘贴的 Cookie 应走单条导入：" + parsed, parsed is SpecialLoginParser.ParseResult.Single)
        val account = (parsed as SpecialLoginParser.ParseResult.Single).account
        assertEquals(321L, account.mid)
        assertEquals("", account.refreshToken)
        assertTrue(account.pastedOnly)
    }

    @Test
    fun parseAny_pastedCookieWithBadMid_failure() {
        val parsed = SpecialLoginParser.parseAny("SESSDATA=abc; DedeUserID=oops")

        assertTrue("解析不出账号时应整条拒绝：" + parsed, parsed is SpecialLoginParser.ParseResult.Failure)
    }
}
