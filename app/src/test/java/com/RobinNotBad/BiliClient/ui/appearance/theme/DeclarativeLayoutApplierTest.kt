package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 声明式页面布局（模板 / 非必要组件显隐 / 同容器安全重排）守门单测。
 */
class DeclarativeLayoutApplierTest {

    @Test
    fun safeLayoutPlanBlocksRequiredAndProtectedComponentsAndIsolatedPages() {
        val downloadsDesc = DefaultHostExtensionRegistry.getPage("downloads.list")
        val plan = DeclarativeLayoutApplier.computeSafeLayoutPlan(
            pageDesc = downloadsDesc,
            rawHidden = setOf("topbar_back", "topbar_title", "topbar_clock", "bottom_bar"),
            rawOrder = listOf("action_bar", "download_card", "nonexistent_widget"),
            rawTemplate = "compact"
        )
        assertEquals("compact", plan.layoutTemplate)
        assertFalse("必留返回键绝不能被隐藏", "topbar_back" in plan.hiddenComponents)
        assertFalse("顶栏标题绝不能被隐藏", "topbar_title" in plan.hiddenComponents)
        assertTrue("非必要时钟允许隐藏", "topbar_clock" in plan.hiddenComponents)
        assertTrue("允许隐藏非必要底栏", "bottom_bar" in plan.hiddenComponents)
        assertEquals(listOf("action_bar", "download_card"), plan.reorderedComponents)

        // 伪装页强制隔离：任何布局覆写必须被清空
        val disguiseDesc = DefaultHostExtensionRegistry.getPage("disguise.calculator")
        val disguisePlan = DeclarativeLayoutApplier.computeSafeLayoutPlan(
            pageDesc = disguiseDesc,
            rawHidden = setOf("topbar_clock"),
            rawOrder = listOf("a", "b"),
            rawTemplate = "compact"
        )
        assertTrue(disguisePlan.isEmpty)
        assertNull(disguisePlan.layoutTemplate)
    }

    @Test
    fun computeReorderedIdsKeepsUnmentionedSiblingsInRelativeOrder() {
        val current = listOf("header", "cardA", "cardB", "footer")
        val reordered = DeclarativeLayoutApplier.computeReorderedIds(
            currentIds = current,
            requestedOrder = listOf("cardB", "unknown", "cardA", "cardB")
        )
        assertEquals(listOf("cardB", "cardA", "header", "footer"), reordered)
    }

    @Test
    fun resolverPropagatesDeclarativePageLayoutFromThemePackage() {
        val theme = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.test.layoutpack",
                name = "紧凑缓存页",
                author = "tester",
                version = "1.0.0",
                supportedScopes = setOf("global", "page"),
                source = ThemeSource.IMPORTED
            ),
            pageOverrides = listOf(
                PageOverrideDef(
                    pageId = "downloads.list",
                    layoutTemplate = "compact",
                    hiddenComponents = setOf("topbar_clock"),
                    reorderedComponents = listOf("action_bar", "download_card")
                )
            )
        )
        val decoded = ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(theme))
        assertTrue(decoded.isSuccess)
        val reg = ThemeRegistry()
        assertTrue(reg.register(decoded.definition!!).isValid)

        val resolvedDownloads = ThemeResolver(reg).resolve(
            ThemeResolveRequest(
                activeThemeId = theme.manifest.id,
                styleThemeId = null,
                scope = AppearanceScope.Page("downloads.list")
            )
        )
        assertEquals("compact", resolvedDownloads.pageLayout.layoutTemplate)
        assertTrue("topbar_clock" in resolvedDownloads.pageLayout.hiddenComponents)
        assertEquals(listOf("action_bar", "download_card"), resolvedDownloads.pageLayout.reorderedComponents)

        // 非目标页面不受影响
        val resolvedHome = ThemeResolver(reg).resolve(
            ThemeResolveRequest(
                activeThemeId = theme.manifest.id,
                styleThemeId = null,
                scope = AppearanceScope.Page("home.recommend")
            )
        )
        assertTrue(resolvedHome.pageLayout.isEmpty)
    }
}
