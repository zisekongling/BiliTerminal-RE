package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.*
import org.junit.Test

class CornerShortcutsTest {
    private fun swipe(c: Corner = Corner.TOP, threshold: Float = 32f) = CornerSwipe().also {
        it.begin(c, 80f, 50f, 100L, threshold, 6f, 500L)
    }
    @Test fun arcsNotSquareCorners() {
        assertEquals(Corner.TOP, CornerSwipe.origin(170f,32f,200,200))
        assertEquals(Corner.BOTTOM, CornerSwipe.origin(170f,168f,200,200))
        for ((x,y) in listOf(100 to 100,198 to 100,195 to 12,25 to 32,104 to 15,172 to 65))
            assertNull(CornerSwipe.origin(x.toFloat(),y.toFloat(),200,200))
    }
    @Test fun nativeTapScrollAndLongPress() {
        assertEquals(SwipeRoute.NATIVE,swipe().sample(79f,51f,130,true))
        for ((x,y) in listOf(79 to 65,62 to 50,86 to 62,70 to 44)) {
            val s=swipe(); assertEquals(SwipeRoute.NATIVE,s.sample(x.toFloat(),y.toFloat(),140,false))
            assertEquals(SwipeRoute.NATIVE,s.sample(48f,82f,200,false))
        }
        assertEquals(SwipeRoute.NATIVE,swipe().sample(48f,82f,600,false))
        assertEquals(SwipeRoute.NATIVE,swipe().sample(48f,82f,200,true))
    }
    @Test fun cancelOnceThenCommitOnReleaseAtEitherCorner() {
        for (c in Corner.values()) {
            val sign=if (c==Corner.TOP) 1 else -1
            val s=swipe(c)
            assertEquals(SwipeRoute.NATIVE,s.sample(78f,50f+sign*2,110,false))
            assertEquals(SwipeRoute.CANCEL_NATIVE,s.sample(54f,50f+sign*26,150,false))
            assertEquals(SwipeRoute.EAT,s.sample(52f,50f+sign*28,155,false))
            assertEquals(SwipeRoute.INVOKE,s.sample(50f,50f+sign*30,160,true))
            assertNotEquals(SwipeRoute.INVOKE,s.sample(50f,50f+sign*30,161,true))
        }
    }
    @Test fun abortRetreatAndUserThreshold() {
        val before=swipe(); assertEquals(SwipeRoute.NATIVE,before.abort())
        assertEquals(SwipeRoute.NATIVE,before.sample(45f,85f,190,true))
        val after=swipe(); after.sample(48f,82f,155,false)
        assertEquals(SwipeRoute.EAT,after.abort()); assertEquals(SwipeRoute.EAT,after.sample(45f,85f,160,true))
        val retreat=swipe(); retreat.sample(48f,82f,155,false)
        assertEquals(SwipeRoute.EAT,retreat.sample(77f,53f,160,true))
        assertEquals(SwipeRoute.NATIVE,swipe(threshold=64f).sample(50f,80f,160,false))
    }
    @Test fun pageAllowlist() {
        assertTrue(CornerShortcuts.eligiblePage("home.recommend"))
        for (p in listOf(null,"settings.main","player.main","message.private","search.main","disguise.calculator","menu.main"))
            assertFalse(CornerShortcuts.eligiblePage(p))
    }
    private fun def()=ThemeDefinition(manifest=ThemeManifest(schemaVersion=1,id="org.example.testcorners",name="Test",version="1",author="Test",requires=listOf(CornerShortcuts.CAPABILITY)),
        settings=listOf(ThemeSettingDef("top","上角",ThemeSettingType.SINGLE_CHOICE,CornerShortcuts.OFF,options=listOf(CornerShortcuts.OFF,"@shortcut/menu")),
            ThemeSettingDef("bottom","下角",ThemeSettingType.SINGLE_CHOICE,CornerShortcuts.OFF,options=listOf(CornerShortcuts.OFF,"@shortcut/favorites")),
            ThemeSettingDef("length","距离",ThemeSettingType.SLIDER,"32",20f,64f)), cornerShortcuts=CornerShortcuts("top","bottom","length"))
    @Test fun bindOffIndependentBounded() {
        val d=def(); val s=d.cornerShortcuts!!; val st=ThemeSettingsStore()
        assertTrue(s.validate(d).isEmpty()); assertNull(s.resolve(d,st))
        assertNull(st.write(d.manifest.id,d.settings[0],"@shortcut/menu"))
        assertEquals(CornerBindings("@shortcut/menu",null,32f),s.resolve(d,st))
        assertNull(st.write(d.manifest.id,d.settings[1],"@shortcut/favorites")); assertNull(st.write(d.manifest.id,d.settings[2],"46"))
        assertEquals(CornerBindings("@shortcut/menu","@shortcut/favorites",46f),s.resolve(d,st))
        assertNotNull(st.write(d.manifest.id,d.settings[0],"@shortcut/disguise"))
        assertNotNull(st.write(d.manifest.id,d.settings[2],"10"))
    }
    @Test fun rejectUnscopedDuplicatedOrUnbounded() {
        val d=def(); val s=d.cornerShortcuts!!
        assertTrue(s.validate(d.copy(manifest=d.manifest.copy(requires=emptyList()))).isNotEmpty())
        assertTrue(CornerShortcuts("top","top",null).validate(d).isNotEmpty())
        assertTrue(CornerShortcuts(null,null,"length").validate(d).isNotEmpty())
        assertTrue(s.validate(d.copy(settings=d.settings.map { if(it.id=="top") it.copy(defaultValue="@shortcut/menu") else it })).isNotEmpty())
        assertTrue(s.validate(d.copy(settings=d.settings.map { if(it.id=="length") it.copy(max=120f) else it })).isNotEmpty())
    }
    @Test fun packageRoundTrip() {
        val d=def(); val result=ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(d))
        assertTrue(result.validation.errors.toString(),result.isSuccess)
        assertEquals(d.cornerShortcuts,result.definition!!.cornerShortcuts)
    }
}
