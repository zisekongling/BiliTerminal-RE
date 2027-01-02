package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 外部链接路由的回归测试。
 *
 * 背景（26.11.29）：以前「这个链接指向什么」写在两处——GetIntentActivity 自己 switch 自定义 scheme 的
 * host，LinkUrlUtil 从 URL 里抠最后一段路径。于是同一批链接在两个入口表现不一致，而且都有一批
 * 「代码里有分支、点进去啥也没有」的情况：
 * - `bilibili://video/BV1…` 被「必须是纯数字」挡掉，提示「不支持打开」；
 * - `space.bilibili.com/123/video` 取最后一段拿到 `UIDvideo`，永远打不开；
 * - 直播 / 番剧 / story / 话题 压根没有分支。
 *
 * [DeepLinkRoute] 是不碰 Android API 的纯函数，所以每条分支都能在这里锁住。
 */
class DeepLinkRouteTest {

    // ---------------- 主站 http(s)：视频 ----------------

    @Test fun sharedVideoCommentRoutePreservesIdsAndRejectsBrokenParameters() {
        val target = DeepLinkRoute.Target.VideoComment(170001, 400000000000L, 400000000001L)
        assertEquals(target, DeepLinkRoute.resolve(target.url))
        val video = DeepLinkRoute.Target.Video(aid = 170001)
        val base = "https://www.bilibili.com/video/av170001/"
        listOf("", "?bt_root=1", "?bt_rpid=2", "?bt_root=0&bt_rpid=2",
            "?bt_root=1&bt_rpid=-2", "?bt_root=1&bt_rpid=9223372036854775808",
            "?bt_root=1&bt_root=2&bt_rpid=3", "?bt_root=1&bt_rpid=2&bt_rpid=3").forEach {
            assertEquals(it, video, DeepLinkRoute.resolve(base + it))
        }
        assertEquals(video, DeepLinkRoute.resolve(target.url.replace("www.", "m.")))
        assertEquals(video, DeepLinkRoute.resolve(target.url.replace("https:", "http:")))
        assertNull(DeepLinkRoute.resolve(target.url.replace("www.bilibili.com", "example.com")))
        assertTrue(target.matches(170001, 400000000000L, 400000000001L))
        assertFalse(target.matches(170002, 400000000000L, 400000000001L))
        assertFalse(target.matches(170001, 400000000002L, 400000000001L))
        assertFalse(target.matches(170001, 400000000000L, 400000000000L))
        assertFalse(target.matches(170001, 0, 400000000001L))
        assertTrue(DeepLinkRoute.Target.VideoComment(170001, 42, 42).matches(170001, 0, 42))
    }

    @Test
    fun resolve_wwwVideoBv() {
        assertEquals(
            DeepLinkRoute.Target.Video(bvid = "BV1xx411c7mD"),
            DeepLinkRoute.resolve("https://www.bilibili.com/video/BV1xx411c7mD")
        )
        // 带查询串与末尾斜杠都要认
        assertEquals(
            DeepLinkRoute.Target.Video(bvid = "BV1xx411c7mD"),
            DeepLinkRoute.resolve("https://www.bilibili.com/video/BV1xx411c7mD/?spm_id_from=333.999")
        )
    }

    @Test
    fun resolve_wwwVideoAv() {
        assertEquals(
            DeepLinkRoute.Target.Video(aid = 170001L),
            DeepLinkRoute.resolve("https://www.bilibili.com/video/av170001")
        )
    }

    @Test
    fun resolve_mobileHostAndMobilePathPrefix() {
        // m 站
        assertEquals(
            DeepLinkRoute.Target.Video(bvid = "BV1xx411c7mD"),
            DeepLinkRoute.resolve("https://m.bilibili.com/video/BV1xx411c7mD")
        )
        // 官方清单里 www 站还有 /mobile/video/* 这种形态
        assertEquals(
            DeepLinkRoute.Target.Video(aid = 170001L),
            DeepLinkRoute.resolve("https://www.bilibili.com/mobile/video/av170001")
        )
    }

    @Test
    fun resolve_schemeAndHostCaseInsensitive_pathCasePreserved() {
        assertEquals(
            DeepLinkRoute.Target.Video(bvid = "BV1xx411c7mD"),
            DeepLinkRoute.resolve("HTTPS://WWW.BILIBILI.COM/video/BV1xx411c7mD")
        )
        // 带端口的写法
        assertEquals(
            DeepLinkRoute.Target.Video(bvid = "BV1xx411c7mD"),
            DeepLinkRoute.resolve("https://www.bilibili.com:443/video/BV1xx411c7mD")
        )
    }

    // ---------------- 主站 http(s)：专栏 / 图文 ----------------

    @Test
    fun resolve_readCv() {
        assertEquals(
            DeepLinkRoute.Target.Article(123456L),
            DeepLinkRoute.resolve("https://www.bilibili.com/read/cv123456")
        )
        // /read/mobile/123 这类移动端形态按同一个专栏 id 处理
        assertEquals(
            DeepLinkRoute.Target.Article(1024L),
            DeepLinkRoute.resolve("https://www.bilibili.com/read/mobile/1024")
        )
    }

    @Test
    fun resolve_opus() {
        assertEquals(
            DeepLinkRoute.Target.Opus(987654321L),
            DeepLinkRoute.resolve("https://www.bilibili.com/opus/987654321")
        )
        // 旧写法 /opus/detail/123 也要认
        assertEquals(
            DeepLinkRoute.Target.Opus(123L),
            DeepLinkRoute.resolve("https://www.bilibili.com/opus/detail/123")
        )
    }

    // ---------------- 子域：直播 / 空间 / 搜索 ----------------

    @Test
    fun resolve_live() {
        assertEquals(
            DeepLinkRoute.Target.Live(21452505L),
            DeepLinkRoute.resolve("https://live.bilibili.com/21452505")
        )
        assertEquals(
            DeepLinkRoute.Target.Live(21452505L),
            DeepLinkRoute.resolve("https://live.bilibili.com/21452505?broadcast_type=0&is_room_feed=1")
        )
    }

    @Test
    fun resolve_space_onlyFirstSegmentCounts() {
        assertEquals(
            DeepLinkRoute.Target.Space(208259L),
            DeepLinkRoute.resolve("https://space.bilibili.com/208259")
        )
        // 子路径以前被「取最后一段」判成 UIDvideo，永远打不开；现在只认首段 mid
        assertEquals(
            DeepLinkRoute.Target.Space(208259L),
            DeepLinkRoute.resolve("https://space.bilibili.com/208259/video")
        )
        assertEquals(
            DeepLinkRoute.Target.Space(208259L),
            DeepLinkRoute.resolve("https://space.bilibili.com/208259/dynamic")
        )
    }

    @Test
    fun resolve_search_keywordOnly() {
        // 多参数时不能把 "&page=2" 粘进关键词（旧实现只做 replace("keyword=", "")）
        assertEquals(
            DeepLinkRoute.Target.Search("灵魂"),
            DeepLinkRoute.resolve("https://search.bilibili.com/all?keyword=%E7%81%B5%E9%AD%82&page=2")
        )
        assertEquals(
            DeepLinkRoute.Target.Search("bilibili"),
            DeepLinkRoute.resolve("https://search.bilibili.com/all?spm_id_from=x&keyword=bilibili")
        )
    }

    // ---------------- 番剧：media / season / episode ----------------

    @Test
    fun resolve_bangumiThreeIdForms() {
        // 详情页认 media_id
        assertEquals(
            DeepLinkRoute.Target.Bangumi(mediaId = 28228397L),
            DeepLinkRoute.resolve("https://www.bilibili.com/bangumi/media/md28228397")
        )
        // 季链接：季号要换成 media_id 才能开详情页
        assertEquals(
            DeepLinkRoute.Target.Bangumi(seasonId = 28747L),
            DeepLinkRoute.resolve("https://www.bilibili.com/bangumi/play/ss28747")
        )
        assertEquals(
            DeepLinkRoute.Target.Bangumi(seasonId = 28747L),
            DeepLinkRoute.resolve("https://m.bilibili.com/bangumi/play/ss28747")
        )
        // 集链接：ep_id
        assertEquals(
            DeepLinkRoute.Target.Bangumi(epid = 374717L),
            DeepLinkRoute.resolve("https://www.bilibili.com/bangumi/play/ep374717")
        )
    }

    // ---------------- 短视频 ----------------

    @Test
    fun resolve_story() {
        assertEquals(
            DeepLinkRoute.Target.Story(123L),
            DeepLinkRoute.resolve("https://www.bilibili.com/story/123")
        )
    }

    // ---------------- 短链：5 个域，统一强制 https ----------------

    @Test
    fun resolve_allShortLinkHosts() {
        val hosts = listOf("b23.tv", "bili22.cn", "bili23.cn", "bili33.cn", "bili2233.cn")
        for (host in hosts) {
            assertEquals(
                "短链域 $host 应识别为 ShortLink",
                DeepLinkRoute.Target.ShortLink("https://$host/abc"),
                DeepLinkRoute.resolve("https://$host/abc")
            )
        }
        // 短链的查询串对我们是噪声，规范成 https + host + path
        assertEquals(
            DeepLinkRoute.Target.ShortLink("https://b23.tv/abc"),
            DeepLinkRoute.resolve("http://b23.tv/abc?share_source=qq")
        )
    }

    // ---------------- bilibili:// 自定义 scheme ----------------

    @Test
    fun resolve_customSchemeVideo() {
        assertEquals(
            DeepLinkRoute.Target.Video(aid = 170001L),
            DeepLinkRoute.resolve("bilibili://video/170001")
        )
        // 官方既发 aid 也发 BV，两种都要认（以前只认纯数字，BV 直接被判「不支持」）
        assertEquals(
            DeepLinkRoute.Target.Video(bvid = "BV1xx411c7mD"),
            DeepLinkRoute.resolve("bilibili://video/BV1xx411c7mD")
        )
    }

    @Test
    fun resolve_customSchemeArticleAndOpus() {
        assertEquals(
            DeepLinkRoute.Target.Article(123L),
            DeepLinkRoute.resolve("bilibili://article/123")
        )
        assertEquals(
            DeepLinkRoute.Target.Opus(123L),
            DeepLinkRoute.resolve("bilibili://opus/123")
        )
        assertEquals(
            DeepLinkRoute.Target.Opus(123L),
            DeepLinkRoute.resolve("bilibili://opus/detail/123")
        )
    }

    @Test
    fun resolve_customSchemeLiveSpaceStory() {
        assertEquals(
            DeepLinkRoute.Target.Live(1234L),
            DeepLinkRoute.resolve("bilibili://live/1234")
        )
        assertEquals(
            DeepLinkRoute.Target.Space(208259L),
            DeepLinkRoute.resolve("bilibili://space/208259")
        )
        assertEquals(
            DeepLinkRoute.Target.Story(555L),
            DeepLinkRoute.resolve("bilibili://story/555")
        )
    }

    @Test
    fun resolve_customSchemeBangumi() {
        assertEquals(
            DeepLinkRoute.Target.Bangumi(seasonId = 28747L),
            DeepLinkRoute.resolve("bilibili://bangumi/season/28747")
        )
        assertEquals(
            DeepLinkRoute.Target.Bangumi(epid = 374717L),
            DeepLinkRoute.resolve("bilibili://bangumi/ep/374717")
        )
    }

    @Test
    fun resolve_customSchemeSearchAndTag() {
        assertEquals(
            DeepLinkRoute.Target.Search("测试"),
            DeepLinkRoute.resolve("bilibili://search?keyword=%E6%B5%8B%E8%AF%95&page=2")
        )
        // bilibili://search/关键词 这种路径形态
        assertEquals(
            DeepLinkRoute.Target.Search("bilibili"),
            DeepLinkRoute.resolve("bilibili://search/bilibili")
        )
        // 话题名 → 站内搜索
        assertEquals(
            DeepLinkRoute.Target.Search("#原神"),
            DeepLinkRoute.resolve("bilibili://tag/%E5%8E%9F%E7%A5%9E")
        )
    }

    @Test
    fun resolve_customSchemePlainPages() {
        assertEquals(DeepLinkRoute.Target.Page(DeepLinkRoute.PageId.HISTORY), DeepLinkRoute.resolve("bilibili://history"))
        assertEquals(
            DeepLinkRoute.Target.Page(DeepLinkRoute.PageId.WATCH_LATER),
            DeepLinkRoute.resolve("bilibili://main/playset/watch-later")
        )
        assertEquals(DeepLinkRoute.Target.Page(DeepLinkRoute.PageId.MESSAGE), DeepLinkRoute.resolve("bilibili://im"))
    }

    // ---------------- 认不出来的要明确返回 null ----------------

    @Test
    fun resolve_foreignHosts_returnNull() {
        assertNull(DeepLinkRoute.resolve("https://evil.com/video/BV1xx411c7mD"))
        // 伪装域：后缀匹配必须看完整的 label 边界
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com.evil.com/video/BV1xx411c7mD"))
        assertNull(DeepLinkRoute.resolve("https://evilbilibili.com/video/BV1xx411c7mD"))
        // 站外短链域不能当短链处理
        assertNull(DeepLinkRoute.resolve("https://b23.tv.evil.com/abc"))
    }

    @Test
    fun resolve_knownButUnsupportedPaths_returnNull() {
        // 课程（cheese）等本仓库没有页面的类型：宁可提示「暂时无法识别」，也不要开错页
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/cheese/play/ss1000"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/cheese/play/ep1000"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/tensou/xyz"))
        assertNull(DeepLinkRoute.resolve("https://mall.bilibili.com/detail.html?id=1"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/"))
    }

    @Test
    fun resolve_malformedIds_returnNull() {
        // 没有 id 的分支不能落到「0 号视频」
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/video/"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/video/123"))
        assertNull(DeepLinkRoute.resolve("https://live.bilibili.com/abc"))
        assertNull(DeepLinkRoute.resolve("https://space.bilibili.com/"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/opus/"))
        assertNull(DeepLinkRoute.resolve("bilibili://video/"))
        assertNull(DeepLinkRoute.resolve("bilibili://video/0"))
        assertNull(DeepLinkRoute.resolve("bilibili://opus/detail/"))
        assertNull(DeepLinkRoute.resolve("bilibili://"))
    }

    @Test
    fun resolve_otherSchemesAndGarbage_returnNull() {
        assertNull(DeepLinkRoute.resolve(null))
        assertNull(DeepLinkRoute.resolve(""))
        assertNull(DeepLinkRoute.resolve("   "))
        assertNull(DeepLinkRoute.resolve("tbopen://m.taobao.com/tbopen/index.html"))
        assertNull(DeepLinkRoute.resolve("javascript:alert(1)"))
        assertNull(DeepLinkRoute.resolve("file:///sdcard/a.html"))
        // 不带 scheme 的裸串由 Dispatcher 补 https，路由层只认完整 URL
        assertNull(DeepLinkRoute.resolve("b23.tv/abc"))
    }

    // ---------------- 真实分享链接（26.11.29 用户给的 QQ 分享短链） ----------------

    /**
     * QQ 分享出来的一条 b23.tv 短链：`b23.tv/<code>?share_medium=android&share_source=qq&bbid=…&ts=…`。
     * 短链层只认 https + host + path，查询串整个丢掉——curl 实测带不带查询串的 302 目标完全一样。
     */
    @Test
    fun resolve_qqShareShortLink_keepsOnlyPath() {
        assertEquals(
            DeepLinkRoute.Target.ShortLink("https://b23.tv/RlwkgbV"),
            DeepLinkRoute.resolve(
                "https://b23.tv/RlwkgbV?share_medium=android&share_source=qq" +
                    "&bbid=XU109EB13A204EE270DFF2CDBB092CAA1DD23&ts=1795958018157"
            )
        )
    }

    /** 这条短链 302 的真实 Location（curl 实测），要能被解析成视频页认的 BV 号。 */
    @Test
    fun resolve_shortLinkTarget_isVideo() {
        assertEquals(
            DeepLinkRoute.Target.Video(bvid = "BV1ZJFfzCEkR"),
            DeepLinkRoute.resolve(
                "https://www.bilibili.com/video/BV1ZJFfzCEkR?buvid=XU109EB13A204EE270DFF2CDBB092CAA1DD23" +
                    "&from_spmid=search.search-result.0.0&is_story_h5=false&mid=nB41p7lqkOvJZPd4aGQBDg%3D%3D" +
                    "&p=1&plat_id=116&share_from=ugc&share_medium=android&share_plat=android" +
                    "&share_session_id=a445345c-a13b-44fe-a9e9-08d2733ab197&share_source=QQ&share_tag=s_i" +
                    "&spmid=united.player-video-detail.0.0&timestamp=1795958016&unique_k=RlwkgbV&up_id=574059691"
            )
        )
    }

    // ---------------- 创作玩具（toy，26.11.30） ----------------

    /**
     * 单个玩具的详情页：`/toy/<slug>/index.html`。
     *
     * 这是列表项 `url` 字段原样给的地址，也是用户分享出去的那条；查询串（spm 埋点）不影响打开，
     * 但整条都留着——详情页要拿它去开实例，少一段就可能开错页。
     */
    @Test
    fun resolve_toyDetail() {
        assertEquals(
            DeepLinkRoute.Target.Toy("https://www.bilibili.com/toy/bilibilios/index.html"),
            DeepLinkRoute.resolve("https://www.bilibili.com/toy/bilibilios/index.html")
        )
        assertEquals(
            DeepLinkRoute.Target.Toy(
                "https://www.bilibili.com/toy/bilibilios/index.html?spm_id_from=333.788.recommend_more_video.0"
            ),
            DeepLinkRoute.resolve(
                "https://www.bilibili.com/toy/bilibilios/index.html?spm_id_from=333.788.recommend_more_video.0"
            )
        )
        // 不带 index.html、只有 slug 的形态同样要认（站内分享会这么给）；
        // 末尾斜杠原样保留，不在这里改写 URL——页面自己认得出
        assertEquals(
            DeepLinkRoute.Target.Toy("https://www.bilibili.com/toy/bilibilios/"),
            DeepLinkRoute.resolve("https://www.bilibili.com/toy/bilibilios/")
        )
        // m 站
        assertEquals(
            DeepLinkRoute.Target.Toy("https://m.bilibili.com/toy/bilibilios/index.html"),
            DeepLinkRoute.resolve("https://m.bilibili.com/toy/bilibilios/index.html")
        )
    }

    /** 广场那一套 H5：`/btoy/...`，子路径交给页面自己处理。 */
    @Test
    fun resolve_toyPlaza() {
        assertEquals(
            DeepLinkRoute.Target.Toy("https://www.bilibili.com/btoy/square/"),
            DeepLinkRoute.resolve("https://www.bilibili.com/btoy/square/")
        )
        assertEquals(
            DeepLinkRoute.Target.Toy("https://www.bilibili.com/btoy/square/mine?tab=fav"),
            DeepLinkRoute.resolve("https://www.bilibili.com/btoy/square/mine?tab=fav")
        )
        // 搜索页的关键词在查询串里，不能被裁掉
        assertEquals(
            DeepLinkRoute.Target.Toy("https://www.bilibili.com/btoy/search?keyword=toy"),
            DeepLinkRoute.resolve("https://www.bilibili.com/btoy/search?keyword=toy")
        )
    }

    /** 这些不该被认成玩具：空 slug、纯数字 slug、路径只是「toy」这个词的一半。 */
    @Test
    fun resolve_toyNegative() {
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/toy/"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/toy/123456/index.html"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/toys/abc"))
        // 站外域名就算路径长得一样也不认
        assertNull(DeepLinkRoute.resolve("https://example.com/toy/bilibilios/index.html"))
    }

    /**
     * 玩具实例域：[DeepLinkPolicy] 放行了 `bilibilitoy.com`，但这里只接 `/toy/<slug>/…`。
     *
     * 实例地址自带 toyId（`<id>-v<ver>`），详情页不用再抓外壳页就能直接开，所以这类链接认得越早越好；
     * 而这个域上并没有视频页、直播间，别的路径不能顺着 `resolveMainSitePath` 蹭进去。
     */
    @Test
    fun resolve_toyInstanceDomain() {
        assertEquals(
            DeepLinkRoute.Target.Toy(
                "https://www.bilibilitoy.com/toy/bilibilios/57497486367744-v57095/index.html"
            ),
            DeepLinkRoute.resolve(
                "https://www.bilibilitoy.com/toy/bilibilios/57497486367744-v57095/index.html"
            )
        )
        // 查询串（spm 埋点）照旧整条留着
        assertEquals(
            DeepLinkRoute.Target.Toy(
                "https://www.bilibilitoy.com/toy/bilibilios/57497486367744-v57095/index.html" +
                    "?spm_id_from=333.1007.0.0"
            ),
            DeepLinkRoute.resolve(
                "https://www.bilibilitoy.com/toy/bilibilios/57497486367744-v57095/index.html" +
                    "?spm_id_from=333.1007.0.0"
            )
        )
        // 裸域、只有 slug 的形态也认
        assertEquals(
            DeepLinkRoute.Target.Toy("https://bilibilitoy.com/toy/bilibilios/"),
            DeepLinkRoute.resolve("https://bilibilitoy.com/toy/bilibilios/")
        )
    }

    @Test
    fun resolve_toyInstanceDomainNegative() {
        // 根路径、别的站内页面（这个域上不存在）都不是玩具
        assertNull(DeepLinkRoute.resolve("https://www.bilibilitoy.com/"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibilitoy.com/video/BV1xx411c7mD"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibilitoy.com/space/123"))
        // 没有 slug 的 /toy/
        assertNull(DeepLinkRoute.resolve("https://www.bilibilitoy.com/toy/"))
        // 相似域不算（白名单只在域边界上认）
        assertNull(DeepLinkRoute.resolve("https://bilibilitoy.com.evil.com/toy/x/1-v1/index.html"))
    }

    /**
     * 官方 H5 在 App 内跳站内页面时包的那层壳：`bilibili://browser?url=<encode>`。
     *
     * 这层不拆的话，凡是「在官方网页里点出来」的链接到了终端全是「不支持」。
     * 拆开后走的是同一套白名单与路由，并没有放宽任何东西（见下面两条负例）。
     */
    @Test
    fun resolve_browserWrapper() {
        assertEquals(
            DeepLinkRoute.Target.Toy("https://www.bilibili.com/toy/bilibilios/index.html"),
            DeepLinkRoute.resolve(
                "bilibili://browser?url=https%3A%2F%2Fwww.bilibili.com%2Ftoy%2Fbilibilios%2Findex.html"
            )
        )
        // 壳里装的不是玩具也照常解析，说明拆壳是通用能力
        assertEquals(
            DeepLinkRoute.Target.Video(bvid = "BV1xx411c7mD"),
            DeepLinkRoute.resolve(
                "bilibili://browser?url=https%3A%2F%2Fwww.bilibili.com%2Fvideo%2FBV1xx411c7mD"
            )
        )
    }

    @Test
    fun resolve_browserWrapperNegative() {
        // 没有 url 参数
        assertNull(DeepLinkRoute.resolve("bilibili://browser"))
        // 套娃：里面还是浏览器壳，只拆一层，构造出来的链不能在这里来回递归
        assertNull(
            DeepLinkRoute.resolve(
                "bilibili://browser?url=bilibili%3A%2F%2Fbrowser%3Furl%3Dhttps%253A%252F%252Fwww.bilibili.com%252Ftoy%252Fx%252F"
            )
        )
        // 壳里是站外域
        assertNull(
            DeepLinkRoute.resolve("bilibili://browser?url=https%3A%2F%2Fexample.com%2Fa")
        )
    }

    // ---------------- 动态（反馈 #478：t.bilibili.com 与 /dynamic/ 直链） ----------------

    @Test
    fun resolve_dynamicFromTSubdomain() {
        // t.bilibili.com 是动态的分享短域名，路径只有一段 id
        assertEquals(
            DeepLinkRoute.Target.Dynamic(123456L),
            DeepLinkRoute.resolve("https://t.bilibili.com/123456")
        )
        // 分享卡上的链接常带查询串与末尾斜杠，也要认
        assertEquals(
            DeepLinkRoute.Target.Dynamic(123456L),
            DeepLinkRoute.resolve("https://t.bilibili.com/123456/?share_medium=android")
        )
    }

    @Test
    fun resolve_dynamicFromMainSitePath() {
        assertEquals(
            DeepLinkRoute.Target.Dynamic(123456L),
            DeepLinkRoute.resolve("https://www.bilibili.com/dynamic/123456")
        )
        // 移动站由 resolveWeb 的 else 分支转到 resolveMainSitePath，/mobile/ 前缀在那边剥掉
        assertEquals(
            DeepLinkRoute.Target.Dynamic(123456L),
            DeepLinkRoute.resolve("https://m.bilibili.com/dynamic/123456")
        )
        assertEquals(
            DeepLinkRoute.Target.Dynamic(123456L),
            DeepLinkRoute.resolve("https://www.bilibili.com/mobile/dynamic/123456")
        )
    }

    @Test
    fun resolve_dynamicNegative() {
        // 没有 id、id 不是纯数字都不是动态：宁可提示「无法识别」，也别打开一个空页面
        assertNull(DeepLinkRoute.resolve("https://t.bilibili.com/"))
        assertNull(DeepLinkRoute.resolve("https://t.bilibili.com/abc"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/dynamic/"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/dynamic/abc"))
    }

    // ---------------- 音频区 au 号（搜索长按 / 外部链接） ----------------

    @Test
    fun resolve_audioFromWebPaths() {
        assertEquals(
            DeepLinkRoute.Target.Audio(123456L),
            DeepLinkRoute.resolve("https://www.bilibili.com/audio/au123456")
        )
        assertEquals(
            DeepLinkRoute.Target.Audio(67890L),
            DeepLinkRoute.resolve("https://m.bilibili.com/audio/au67890?share_source=copy_web")
        )
        assertEquals(
            DeepLinkRoute.Target.Audio(123L),
            DeepLinkRoute.resolve("https://www.bilibili.com/mobile/audio/au123")
        )
    }

    @Test
    fun resolve_audioFromCustomScheme() {
        assertEquals(
            DeepLinkRoute.Target.Audio(321L),
            DeepLinkRoute.resolve("bilibili://music/detail/321")
        )
        assertEquals(
            DeepLinkRoute.Target.Audio(456L),
            DeepLinkRoute.resolve("bilibili://audio/au456")
        )
    }

    @Test
    fun resolve_audioNegative() {
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/audio/"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/audio/123456"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/audio/au0"))
        assertNull(DeepLinkRoute.resolve("https://www.bilibili.com/audio/av123456"))
        assertNull(DeepLinkRoute.resolve("bilibili://music/detail/abc"))
    }
}
