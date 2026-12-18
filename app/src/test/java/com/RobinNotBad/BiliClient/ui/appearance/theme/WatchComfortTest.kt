package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.*
import org.junit.Test

class WatchComfortTest {
    private val id = "org.example.comfort"
    private val def = ThemeDefinition(
        manifest = ThemeManifest(id=id,name="测试",author="t",version="1",source=ThemeSource.IMPORTED,
            optional=listOf(WatchComfort.CAPABILITY)),
        darkTokens = DesignTokens(
            typography = TypographyTokens(fontAssetPath = TokenValue.Explicit("assets/fonts/demo.ttf")),
            effects = EffectTokens(glassEnabled = TokenValue.Explicit(true),
                backgroundAssetPath = TokenValue.Explicit("assets/backgrounds/demo.png"),
                ambientGlowEnabled = TokenValue.Explicit(true))),
        watchComfort=WatchComfort(24), layoutOverrides=mapOf("page.default" to "layouts/page.json")
    )
    private fun resolver() = ThemeResolver(ThemeRegistry().also { assertTrue(it.register(def).isValid) })
    private val screen = ScreenProfile.defaultRoundWatch()

    @Test fun definitionAndCodecRejectInvalidHints() {
        assertFalse(ThemeRegistry().register(def.copy(watchComfort=WatchComfort(25))).isValid)
        assertFalse(ThemeRegistry().register(def.copy(manifest=def.manifest.copy(optional=emptyList()))).isValid)
        val original = def.copy(layoutOverrides=emptyMap(), watchComfort=WatchComfort(12, true, true))
        val decoded = ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(original))
        assertTrue(decoded.validation.errors.toString(), decoded.isSuccess)
        assertEquals(original.watchComfort, decoded.definition?.watchComfort)
    }

    @Test fun roundInsetIsBoundedAndOptIn() {
        assertEquals(48, WatchComfortPlan.resolve(def.watchComfort,screen,true).minRoundInsetPx)
        assertEquals(0, WatchComfortPlan.resolve(def.watchComfort,screen.copy(roundAdaptEnabled=false),true).minRoundInsetPx)
        assertEquals(0, WatchComfortPlan.resolve(def.watchComfort,screen.copy(shape=ScreenShape.RECT),true).minRoundInsetPx)
        assertEquals(10, WatchComfortPlan.resolve(def.watchComfort,screen.copy(availableHeightPx=80),true).minRoundInsetPx)
        assertEquals(0, WatchComfortPlan.resolve(null,screen,true).minRoundInsetPx)
    }

    @Test fun moderateTextAllowsVariantsSevereTextReturnsNative() {
        val r = resolver()
        val request=ThemeResolveRequest(activeThemeId=id,screen=screen.copy(fontScale=1.3f))
        val moderate = r.resolve(request)
        assertEquals(12f,moderate.watchComfort.readableSp(8f))
        assertTrue(moderate.layoutOverrides.isNotEmpty())
        assertTrue(r.resolve(request.copy(screen=screen.copy(fontScale=1.6f))).layoutOverrides.isEmpty())
        assertTrue(r.resolve(request.copy(screen=screen.copy(touchExploration=true))).layoutOverrides.isEmpty())
    }

    @Test fun externalMixinCannotBypassTheHostGuard() {
        val r = resolver()
        val stock = ThemeResolveRequest(screen = screen.copy(highContrast = true))
        assertFalse(r.resolve(stock).watchComfort.highContrast)
        val mixed = stock.copy(componentMixins = mapOf("video.card" to id))
        assertTrue(r.resolve(mixed).watchComfort.highContrast)
    }

    @Test fun privacyIsolationAndContrastOverride() {
        val r = resolver()
        val req = ThemeResolveRequest(activeThemeId=id,screen=screen.copy(highContrast=true),
            userOverrides=DesignTokens(colors=ColorTokens(textPrimary=TokenValue.Explicit(0xff232323.toInt()))))
        assertEquals("assets/fonts/demo.ttf", r.resolve(req.copy(screen=screen)).fontAssetPath.value)
        assertEquals("assets/backgrounds/demo.png", r.resolve(req.copy(screen=screen)).backgroundAssetPath.value)
        assertEquals("", r.resolve(req).fontAssetPath.value)
        assertEquals("", r.resolve(req).backgroundAssetPath.value)
        assertEquals(-1, r.resolve(req).textPrimaryColor.value)
        assertEquals(0xff000000.toInt(),r.resolve(req).backgroundColor.value)
        assertEquals(-1,r.resolve(req.copy(isLightMode=true)).backgroundColor.value)
        assertEquals(ResolutionLayer.HOST_GUARD,r.resolve(req).textPrimaryColor.winner.layer)
        assertFalse(r.resolve(req.copy(scope=AppearanceScope.Page("disguise.bluetooth"))).watchComfort.highContrast)
    }

    @Test fun cacheDoesNotRetainUnsafeStateAcrossBatteryOrContrastChanges() {
        PageAppearanceContext.clearCache()
        val r=resolver()
        val req=ThemeResolveRequest(activeThemeId=id,screen=screen)
        fun go(s: ScreenProfile)=PageAppearanceContext.resolveCached(r, req.copy(screen=s), 20, 1)
        assertFalse(go(screen).watchComfort.staticEffects)
        val low=go(screen.copy(lowBattery=true)); assertTrue(low.watchComfort.staticEffects); assertFalse(low.glassEnabled.value)
        assertTrue(go(screen.copy(reducedMotion=true)).watchComfort.staticEffects)
        assertTrue(go(screen.copy(highContrast=true)).watchComfort.highContrast)
        assertFalse(go(screen).watchComfort.staticEffects)
    }
}
