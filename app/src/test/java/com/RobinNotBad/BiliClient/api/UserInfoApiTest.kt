package com.RobinNotBad.BiliClient.api

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 空间投稿列表请求参数的纯函数单测。
 *
 * 26.11.07 加「用户主页 → TA 的投稿」的空间内搜索与排序：`order` 会直接拼进 WBI 签名串，
 * 所以只放行白名单；`keyword` 是用户输入，必须先编码再签名（含 `&` / `=` 的关键词
 * 会破坏 query 结构并让签名失配）。两条规则都抽成了静态纯函数，在这里钉住。
 */
class UserInfoApiTest {

    @Test
    fun normalizeOrder_keepsWhitelistedOrders() {
        assertEquals(UserInfoApi.ORDER_PUBDATE, UserInfoApi.normalizeOrder(UserInfoApi.ORDER_PUBDATE))
        assertEquals(UserInfoApi.ORDER_CLICK, UserInfoApi.normalizeOrder(UserInfoApi.ORDER_CLICK))
        assertEquals(UserInfoApi.ORDER_STOW, UserInfoApi.normalizeOrder(UserInfoApi.ORDER_STOW))
    }

    @Test
    fun normalizeOrder_fallsBackToPubdateForAnythingElse() {
        assertEquals(UserInfoApi.ORDER_PUBDATE, UserInfoApi.normalizeOrder(null))
        assertEquals(UserInfoApi.ORDER_PUBDATE, UserInfoApi.normalizeOrder(""))
        assertEquals(UserInfoApi.ORDER_PUBDATE, UserInfoApi.normalizeOrder("fans"))
        // 带 query 分隔符的输入不能原样透传，否则等于让调用方改请求结构
        assertEquals(UserInfoApi.ORDER_PUBDATE, UserInfoApi.normalizeOrder("pubdate&pn=2"))
    }

    @Test
    fun buildUserVideoUrl_encodesKeyword() {
        val url = UserInfoApi.buildUserVideoUrl(2L, 3, "a&b=c d", UserInfoApi.ORDER_CLICK)

        // 空格按 encodeURIComponent 编成 %20（不是表单编码的 +）、& 编成 %26、= 编成 %3D：
        // 编码后的参数串才是服务端签名校验的那一份
        assertTrue(url, url.contains("keyword=a%26b%3Dc%20d"))
        assertFalse(url, url.contains("keyword=a&b=c"))
        assertTrue(url, url.contains("&mid=2&"))
        assertTrue(url, url.contains("&order=click&"))
        assertTrue(url, url.contains("&pn=3&"))
    }

    @Test
    fun buildUserVideoUrl_blankKeywordAndUnknownOrder() {
        val url = UserInfoApi.buildUserVideoUrl(9L, 1, "", "whatever")

        assertTrue(url, url.contains("keyword=&"))
        assertTrue(url, url.contains("&order=pubdate&"))
    }

    /**
     * 拉黑 / 解除拉黑的关系操作码。
     *
     * 与关注走同一个端点 x/relation/modify，act 不同：1 关注、2 取消关注、5 拉黑、6 解除拉黑。
     */
    @Test
    fun actForBlock_拉黑是5解除是6() {
        assertEquals(5, UserInfoApi.actForBlock(true))
        assertEquals(6, UserInfoApi.actForBlock(false))
        assertEquals(UserInfoApi.RELATION_ACT_BLOCK, UserInfoApi.actForBlock(true))
        assertEquals(UserInfoApi.RELATION_ACT_UNBLOCK, UserInfoApi.actForBlock(false))
        // 私信入口的来源标识：公开快照「操作用户关系」的 re_src 表里 118 = 私信、11 = 个人空间。
        // 26.12.12 修正：旧值写的是 11（来自第三方客户端口径），服务端只会把它记成「从空间发起」，
        // 不影响功能，但既然是公开快照有表，就按表来。
        assertEquals(118, UserInfoApi.RELATION_RE_SRC_IM)
    }

    /**
     * 关键词编码口径：WBI 要的是 `encodeURIComponent`，`URLEncoder`（表单编码）的差异项必须掰回来。
     * 26.11.07 实测：`a~b` 用 `a%7Eb` 签 WBI 会被服务端判 -352「风控校验失败」。
     */
    @Test
    fun encodeKeyword_matchesEncodeUriComponent() {
        assertEquals("", UserInfoApi.encodeKeyword(null))
        assertEquals("", UserInfoApi.encodeKeyword(""))
        assertEquals("%E4%B8%AD%E6%96%87", UserInfoApi.encodeKeyword("中文"))
        assertEquals("a%20b", UserInfoApi.encodeKeyword("a b"))
        // encodeURIComponent 不编码这几个：~ ! ' ( ) * - _ .
        assertEquals("a~b!c'd(e)f*g-h_i.j", UserInfoApi.encodeKeyword("a~b!c'd(e)f*g-h_i.j"))
        assertEquals("a%26b%3Dc%23d%2Be", UserInfoApi.encodeKeyword("a&b=c#d+e"))
    }

    // ==================== 空间专栏分页响应解析（x/space/wbi/article） ====================

    /** 无专栏账号实测返回 {"code":0,"message":"OK","ttl":1,"data":{"pn":1,"ps":30}}（省略 articles 与 count）。 */
    @Test
    fun parseUserArticlePage_noArticlesWithoutCount_returnsEmptyPage() {
        val json = JSONObject("""{"code":0,"message":"OK","ttl":1,"data":{"pn":1,"ps":30}}""")

        val page = UserInfoApi.parseUserArticlePage(json, 1)

        assertNotNull("无专栏应返回空页而不是 null（避免后台 Tab 误弹加载失败）", page)
        assertTrue(page!!.articles.isEmpty())
        assertEquals(0, page.count)
    }

    @Test
    fun parseUserArticlePage_explicitZeroCountWithoutList_returnsEmptyPage() {
        val json = JSONObject("""{"code":0,"message":"OK","ttl":1,"data":{"pn":1,"ps":30,"count":0}}""")

        val page = UserInfoApi.parseUserArticlePage(json, 1)

        assertNotNull(page)
        assertTrue(page!!.articles.isEmpty())
        assertEquals(0, page.count)
    }

    /** 翻超末页实测返回 {"code":0,"data":{"pn":2,"ps":30,"count":1}}。 */
    @Test
    fun parseUserArticlePage_beyondLastPageWithoutList_returnsEmptyPage() {
        val json = JSONObject("""{"code":0,"message":"OK","ttl":1,"data":{"pn":2,"ps":30,"count":1}}""")

        val page = UserInfoApi.parseUserArticlePage(json, 2)

        assertNotNull("翻超末页应视为空页", page)
        assertTrue(page!!.articles.isEmpty())
        assertEquals(1, page.count)
    }

    @Test
    fun parseUserArticlePage_errorOrInvalidShape_returnsNull() {
        assertNull(UserInfoApi.parseUserArticlePage(null, 1))
        assertNull(UserInfoApi.parseUserArticlePage(JSONObject("""{"code":-352,"message":"风控"}"""), 1))
        assertNull(UserInfoApi.parseUserArticlePage(JSONObject("""{"code":0,"data":null}"""), 1))
        assertNull(UserInfoApi.parseUserArticlePage(JSONObject("""{"code":0,"data":{}}"""), 1))
        // 第一页声称有 1 篇文章却没返回 articles 数组，仍按异常响应处理
        assertNull(
            UserInfoApi.parseUserArticlePage(
                JSONObject("""{"code":0,"data":{"pn":1,"ps":30,"count":1}}"""),
                1
            )
        )
    }
}
