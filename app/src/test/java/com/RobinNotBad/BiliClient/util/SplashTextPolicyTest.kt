package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.util.SplashTextPolicy.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 开屏文字的整理与校验（反馈 #471）。
 *
 * 关注点是「边界到底算不算超」：48 字 / 4 行必须能过，49 字 / 5 行必须被拒，
 * 而行尾空白和 \r\n 混入不该把用户挡在门外（手表输入法、剪贴板都可能带进来）。
 */
class SplashTextPolicyTest {

    @Test
    fun blankInputBecomesEmpty() {
        assertEquals("", SplashTextPolicy.normalize(null))
        assertEquals("", SplashTextPolicy.normalize(""))
        assertEquals("", SplashTextPolicy.normalize("   "))
        // 纯换行也是空：首尾的空行整理完什么都不剩
        assertEquals("", SplashTextPolicy.normalize("\n\n\n"))
    }

    @Test
    fun normalizeDropsTrailingSpacesButKeepsInnerIndent() {
        assertEquals("第一行\n第二行", SplashTextPolicy.normalize("第一行   \n第二行\t\n"))
        assertEquals("  缩进\n第二行", SplashTextPolicy.normalize("  缩进\n第二行"))
    }

    @Test
    fun normalizeUnifiesLineEndings() {
        assertEquals("甲\n乙", SplashTextPolicy.normalize("甲\r\n乙"))
        assertEquals("甲\n乙", SplashTextPolicy.normalize("甲\r乙"))
        // 中间的空行是用户要的空行，保留
        assertEquals("甲\n\n乙", SplashTextPolicy.normalize("\n甲\n\n乙\n"))
    }

    @Test
    fun exactlyMaxLengthPasses() {
        val text = "字".repeat(SplashTextPolicy.MAX_LENGTH)
        assertEquals(SplashTextPolicy.MAX_LENGTH, text.length)
        assertNull(SplashTextPolicy.validate(text))
    }

    @Test
    fun overMaxLengthIsRejected() {
        val text = "字".repeat(SplashTextPolicy.MAX_LENGTH + 1)
        assertEquals(Reason.TOO_LONG, SplashTextPolicy.validate(text))
    }

    @Test
    fun newlineDoesNotCountAsCharacter() {
        // 两行各 24 字：可见字正好 48，换行符不该把它顶成 49
        val text = "字".repeat(24) + "\n" + "字".repeat(24)
        assertNull(SplashTextPolicy.validate(text))
    }

    @Test
    fun exactlyMaxLinesPasses() {
        val text = (1..SplashTextPolicy.MAX_LINES).joinToString("\n") { "第$it 行" }
        assertNull(SplashTextPolicy.validate(text))
    }

    @Test
    fun overMaxLinesIsRejected() {
        val text = (1..SplashTextPolicy.MAX_LINES + 1).joinToString("\n") { "第$it 行" }
        assertEquals(Reason.TOO_MANY_LINES, SplashTextPolicy.validate(text))
    }

    @Test
    fun tooLongWinsOverTooManyLines() {
        // 两条都超时先说字数：删字比删行直观
        val text = (1..SplashTextPolicy.MAX_LINES + 1).joinToString("\n") { "字".repeat(20) }
        assertEquals(Reason.TOO_LONG, SplashTextPolicy.validate(text))
    }

    @Test
    fun resolveFallsBackToDefault() {
        val default = "欢迎使用\nRE:哔哩终端"
        assertEquals(default, SplashTextPolicy.resolve(null, default))
        assertEquals(default, SplashTextPolicy.resolve("  ", default))
        assertEquals("甲\n乙", SplashTextPolicy.resolve("甲\r\n乙", default))
    }

    @Test
    fun displayLineCompressesNewlines() {
        assertEquals("", SplashTextPolicy.displayLine("\n\n"))
        assertEquals("欢迎使用 ⏎ RE:哔哩终端", SplashTextPolicy.displayLine("欢迎使用\nRE:哔哩终端"))
        assertEquals("甲 ⏎  ⏎ 乙", SplashTextPolicy.displayLine("甲\n\n乙"))
        // 单行原样返回，不加多余的箭头
        assertEquals("就一行", SplashTextPolicy.displayLine("就一行"))
    }
}
