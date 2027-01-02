package com.RobinNotBad.BiliClient.activity.reply

import com.RobinNotBad.BiliClient.util.DeepLinkInput
import com.RobinNotBad.BiliClient.util.DeepLinkRoute
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.*
import org.junit.Test

class ReplyCardTest {
    private val video = ReplyCard.Video(123456, "标题", "https://example.invalid/cover?token=hidden")
    private fun card(text: String) = ReplyCard("昵称", "2026", 3, text, null, video, CardColors(0xff6699, 0xffb3ca, 0xffffff, true))

    private class Page : ReplyCard.Page {
        var height = 0
        val body = mutableListOf<String>()
        val pixels = IntArray(246 * 246) { -1 }
        var logo = false
        val availableEmotes = mutableSetOf<String>()
        val drawnAssets = mutableListOf<Triple<String, Boolean, List<Int>>>()
        val drawnText = mutableListOf<String>()
        val metricRuns = mutableListOf<Triple<String, Int, Int>>()
        override fun hasEmote(url: String) = url in availableEmotes
        override fun asset(url: String, emote: Boolean, x: Int, y: Int, w: Int, h: Int): Boolean {
            assertTrue(x >= 92 && x + w <= 986)
            assertTrue(y > 280 && y + h < height - 370)
            drawnAssets.add(Triple(url, emote, listOf(x, y, w, h)))
            return emote || url != "missing"
        }
        override fun width(text: String, size: Int, bold: Boolean) = text.length * size.toFloat()
        override fun start(height: Int) { this.height = height }
        override fun logo(x: Int, y: Int, side: Int) { logo = true }
        override fun image(avatar: Boolean, x: Int, y: Int, w: Int, h: Int, radius: Int) = false
        override fun text(value: String, x: Int, baseline: Int, size: Int, color: Int, bold: Boolean) {
            drawnText.add(value)
            if (value.contains("人赞过") || value.endsWith("条回复")) metricRuns.add(Triple(value, x, size))
            if (!bold && x == 92) {
                assertTrue(baseline < height - 410)
                body.add(value)
            }
        }
        override fun box(x: Int, y: Int, w: Int, h: Int, radius: Int, color: Int) {
            if (h == 1) {
                val row = y - (height - 355)
                for (i in x until x + w) pixels[row * 246 + i - 741] = color
            }
        }
    }

    @Test fun squareCardDecodesToTheVideoWithoutImageParameters() {
        val page = Page()
        card("你好").draw(page)
        assertEquals(1080, page.height)
        assertTrue(page.logo)
        val raw = RGBLuminanceSource(246, 246, page.pixels)
        val url = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(raw))).text
        assertEquals("https://www.bilibili.com/video/av123456/", url)
        assertEquals(DeepLinkRoute.Target.Video(aid = 123456), DeepLinkRoute.resolve(DeepLinkInput.extractLink(url)))
    }

    @Test fun sharedQrRoundTripsToTheExactRootAndChildIds() {
        // Large real-world IDs must survive QR encoding, decoding and the same route used by scanner.
        val target = DeepLinkRoute.Target.VideoComment(video.aid, Long.MAX_VALUE - 1, Long.MAX_VALUE)
        val page = Page()
        card("分享楼中楼").copy(comment = target).draw(page)
        val url = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(
            RGBLuminanceSource(246, 246, page.pixels)))).text
        assertEquals(target.url, url)
        assertEquals(target, DeepLinkRoute.resolve(DeepLinkInput.extractLink(url)))
        assertTrue(page.drawnText.contains("使用哔哩终端扫码查看评论"))
        assertFalse(url.contains("token"))
    }

    @Test fun rootCommentQrAndMismatchedVideoFallback() {
        val root = DeepLinkRoute.Target.VideoComment(video.aid, 99, 99)
        val page = Page()
        card("主评论").copy(comment = root).draw(page)
        assertEquals(root, DeepLinkRoute.resolve(QRCodeReader().decode(
            BinaryBitmap(HybridBinarizer(RGBLuminanceSource(246, 246, page.pixels)))).text))
        val other = Page()
        card("其他视频").copy(comment = root.copy(aid = 987)).draw(other)
        val url = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(
            RGBLuminanceSource(246, 246, other.pixels)))).text
        assertEquals(video.url, url)
    }

    @Test fun rootAndThreadReplyCountsShowAlongsideLikesWithoutChangingQr() {
        val baseline = Page()
        card("原评论").draw(baseline)
        val root = Page()
        card("原评论").copy(replies = ReplyCard.ReplyCount(24)).draw(root)
        assertTrue(root.drawnText.contains("24 条回复"))
        assertTrue(root.drawnText.contains("♥  3 人赞过"))
        assertArrayEquals(baseline.pixels, root.pixels)
        val child = Page()
        card("楼中楼").copy(replies = ReplyCard.ReplyCount(24, entireThread = true)).draw(child)
        assertTrue(child.drawnText.contains("楼层共 24 条回复"))
        val zero = Page()
        card("暂时无人回复").copy(replies = ReplyCard.ReplyCount(0)).draw(zero)
        assertTrue(zero.drawnText.contains("0 条回复"))
        val unknown = Page()
        card("未知").copy(replies = ReplyCard.ReplyCount(-1)).draw(unknown)
        assertTrue(unknown.drawnText.none { it.endsWith("条回复") })
    }

    @Test fun maximumCountsKeepMetricsSeparatedAndInsideCard() {
        val page = Page()
        card("正文").copy(likes = Int.MAX_VALUE, replies = ReplyCard.ReplyCount(Int.MAX_VALUE, true)).draw(page)
        val (left, right) = page.metricRuns
        assertTrue(left.second + page.width(left.first, left.third, true) + 30 <= right.second)
        assertTrue(right.second + page.width(right.first, right.third, true) <= 986)
    }

    @Test fun themesChangeInkAndBackgroundButNotVideo() {
        val light = card("示例")
        val dark = light.copy(colors = CardColors(0x056de8, 0x6db0ff, 0x1b1b24, false))
        assertNotEquals(light.colors.start, dark.colors.start)
        assertNotEquals(light.colors.accent, dark.colors.accent)
        assertNotEquals(light.colors.ink, dark.colors.ink)
        val a = Page()
        val b = Page()
        light.draw(a)
        dark.draw(b)
        assertArrayEquals(a.pixels, b.pixels)
    }

    @Test fun noQrForUnrelatedOrUnknownObjects() {
        assertNull(ReplyCard.videoFor(false, video.aid, video.aid, video))
        assertNull(ReplyCard.videoFor(true, 0, 0, video))
        assertNull(ReplyCard.videoFor(true, 5, 6, video))
        val page = Page()
        card("动态").copy(video = null).draw(page)
        assertTrue(page.pixels.all { it == -1 })
    }

    @Test fun ignoresStaleCoverAndKeepsKnownParent() {
        assertEquals(ReplyCard.Video(42, null, null), ReplyCard.videoFor(true, 42, 42, video))
        assertEquals(video, ReplyCard.videoFor(true, video.aid, 0, video))
    }

    @Test fun longBodySurvivesWrappingAndNewlines() {
        val text = "春天🌸".repeat(220)
        val page = Page()
        card("开头\n\n$text").draw(page)
        assertTrue(page.height in 1081..3200)
        assertEquals("", page.body[1])
        assertEquals("开头$text", page.body.joinToString(""))
        assertFalse(page.body.any { it.lastOrNull()?.isHighSurrogate() == true })
    }

    @Test(expected = ReplyCard.TooLong::class)
    fun excessiveHeightDoesNotProducePartialImage() {
        card("行\n".repeat(100)).draw(Page())
    }

    @Test fun inlineEmotesAndAttachmentsUseTheirOwnAssetsWithoutBreakingQr() {
        val page = Page()
        page.availableEmotes.add("smile")
        card("你好[微笑]再见[微笑][未加载]").copy(
            emotes = listOf(ReplyCard.Emote("[微笑]", "smile", 2),
                ReplyCard.Emote("[未加载]", "missingEmote", 1)),
            pictures = listOf("picture1", "picture2")
        ).draw(page)
        assertEquals(listOf("smile", "smile", "picture1", "picture2"), page.drawnAssets.map { it.first })
        assertEquals(listOf(true, true, false, false), page.drawnAssets.map { it.second })
        assertTrue(page.drawnText.joinToString("").contains("[未加载]"))
        assertFalse(page.drawnText.joinToString("").contains("[微笑]"))
        assertEquals("https://www.bilibili.com/video/av123456/", QRCodeReader().decode(
            BinaryBitmap(HybridBinarizer(RGBLuminanceSource(246, 246, page.pixels)))).text)
    }

    @Test fun imageOnlyAndNinePicturesFitWithFailurePlaceholder() {
        val page = Page()
        card("").copy(pictures = listOf("missing") + (2..9).map { "picture$it" }).draw(page)
        assertEquals(9, page.drawnAssets.size)
        assertTrue(page.drawnText.contains("图片加载失败"))
        assertTrue(page.height <= 3200)
        assertEquals(3, page.drawnAssets.map { it.third[1] }.distinct().size)
    }

    @Test fun emoteAtLineBoundaryMovesAsOneElement() {
        val page = Page()
        page.availableEmotes.add("smile")
        card("春".repeat(18) + "[笑]").copy(
            emotes = listOf(ReplyCard.Emote("[笑]", "smile", 2))
        ).draw(page)
        assertEquals(92, page.drawnAssets.single().third[0])
    }

    @Test fun strictRolesReplaceGradientWithoutChangingTheQr() {
        val roles = StrictCardRoles(1, 2, 3, 4, 5, 6, 7, 8)
        val colors = CardColors(9, 10, 11, false, roles)
        assertEquals(roles.surface, colors.start)
        assertEquals(colors.start, colors.end)
        assertEquals(roles.container, colors.paper)
        assertEquals(roles.onSurface, colors.ink)
        assertEquals(roles.primary, colors.accent)
        val normal = card("示例")
        assertNotEquals(normal.colors.start, normal.colors.end)
        val a = Page()
        val b = Page()
        normal.draw(a)
        normal.copy(colors = colors).draw(b)
        assertArrayEquals(a.pixels, b.pixels)
    }
}
