package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.pow

class QuickPanelV1Test {
    private val module = QuickPanelV1("optIn")
    private val actions = QuickPanelV1.DEFAULT_ACTIONS
    private val size = 240

    @Test fun specStrictAndRoundTrips() {
        assertEquals(module, QuickPanelV1.decode(JSONObject().put("enabledSetting", "optIn")))
        val custom = module.copy(corner = "both", actions = actions.reversed(), distanceDp = 64,
            labels = false, labelSizeSp = 20, slotStepDeg = 30, crownScroll = true, safeInsetDp = 24, edgeFade = false)
        assertEquals(custom, QuickPanelV1.decode(JSONObject(custom.toJson().toString())))
        val bad = listOf("enabledSetting" to "x ".repeat(33), "corner" to "left", "actions" to JSONArray(),
            "actions" to JSONArray().put("@shortcut/menu").put("@shortcut/menu"), "actions" to JSONArray().put("intent://other"),
            "distanceDp" to "32", "distanceDp" to 32.5, "distanceDp" to 65, "safeInsetDp" to -1,
            "slotStepDeg" to 31, "labelSizeSp" to 9, "labels" to 1, "edgeFade" to "true", "other" to false)
        for ((key,value) in bad) assertThrows(key, IllegalArgumentException::class.java) {
            QuickPanelV1.decode(JSONObject().put("enabledSetting", "optIn").put(key, value))
        }
        assertThrows(IllegalArgumentException::class.java) { QuickPanelV1.decode(JSONObject()) }
    }

    @Test fun offUntilUserEnablesSwitchInOwningPackage() {
        val s = ThemeSettingDef("optIn", "启用角滑面板", ThemeSettingType.SWITCH, "false")
        val manifest = ThemeManifest(id="org.example.panel", name="面板", author="测试", version="1")
        val d = ThemeDefinition(manifest=manifest, settings=listOf(s), nativeModules=NativeThemeModules(quickPanel=module))
        val store = ThemeSettingsStore()
        store.reconcilePanelBinding(d)
        assertFalse(module.enabled(d, store))
        assertNull(store.write("org.example.child", s, "true"))
        assertFalse(module.enabled(d, store))
        assertNull(store.write(manifest.id, s, "true"))
        assertTrue(module.enabled(d, store))
        assertFalse(module.enabled(d.copy(settings=listOf(s.copy(defaultValue="true"))), store))
        assertFalse(module.enabled(d.copy(settings=listOf(s.copy(bindTarget="global.enable"))), store))
        assertFalse(module.enabled(d.copy(settings=emptyList()), store))
        assertFalse(module.enabled(d.copy(settings=listOf(s, s)), store))
    }

    @Test fun explicitLegacyDistanceIsOptionalAndSameOwnerOnly() {
        val old = CornerShortcuts("upper", null, "drag")
        val consent = ThemeSettingDef("optIn","面板",ThemeSettingType.SWITCH,"false")
        val upper = ThemeSettingDef("upper","上角",ThemeSettingType.SINGLE_CHOICE,CornerShortcuts.OFF,
            options=listOf(CornerShortcuts.OFF,"@shortcut/menu"))
        val drag = ThemeSettingDef("drag","距离",ThemeSettingType.SLIDER,"27",20f,64f)
        val id = "org.example.drag"
        val manifest = ThemeManifest(id=id,name="面板",author="测试",version="1",requires=listOf(CornerShortcuts.CAPABILITY))
        val owner = ThemeDefinition(manifest=manifest,settings=listOf(consent, upper, drag),cornerShortcuts=old)
        val st = ThemeSettingsStore()
        assertEquals(32f,module.userDistance(owner.copy(cornerShortcuts=null),st),0f)
        assertNull(st.write("org.example.child",drag,"60")); assertEquals(27f,module.userDistance(owner,st),0f)
        assertNull(st.write(id,drag,"42")); assertEquals(42f,module.userDistance(owner,st),0f)
        assertEquals(32f,module.userDistance(owner.copy(settings=listOf(consent,upper,drag.copy(max=65f))),st),0f)
    }

    @Test fun physicalCornersAndRoundArcsAreDistinctAndOnlyConfiguredCornerMatches() {
        assertEquals(Corner.TOP, QuickPanelArc.corner(235f, 5f, size,size,false))
        assertNull(QuickPanelArc.corner(235f, 5f,size,size,true))
        assertEquals(Corner.BOTTOM, QuickPanelArc.corner(204f, 202f,size,size,true))
        assertNull(QuickPanelArc.corner(0f, 0f,size,size,false))
        assertNull(QuickPanelArc.corner(235f,120f,size,size,false))
        assertTrue(module.handles(Corner.TOP)); assertFalse(module.handles(Corner.BOTTOM))
        assertTrue(module.copy(corner="both").handles(Corner.BOTTOM))
    }

    @Test fun allIdsReachableAndFullHitBoxesWithinSafeAreaRoundAndSquare() {
        val inset = SafeInsetsPx(5,7,8,9)
        for ((w,h) in listOf(180 to 180, 240 to 240, 193 to 242)) for (round in listOf(true,false)) {
            for ((i,id) in actions.withIndex()) for (labels in listOf(true,false)) {
                val slots = QuickPanelArc.slots(w,h,1f,inset,round,module.copy(labels=labels),actions,i.toFloat())
                val center = slots.single { it.id == id }
                assertEquals(1f, center.opacity, 0.001f)
                for (slot in slots) {
                    assertTrue(slot.x >= 11 && slot.y >= 13 && slot.x + slot.width <= w - 14 && slot.y + slot.height <= h - 15)
                    assertTrue(slot.height >= 48 && slot.width >= 48)
                    if (round) for (x in listOf(slot.x, slot.x+slot.width)) for (y in listOf(slot.y, slot.y+slot.height))
                        assertTrue(((x-w/2.0)/(w/2.0-6)).pow(2) + ((y-h/2.0)/(h/2.0-6)).pow(2) <= 1.0001)
                }
                for ((a,b) in slots.zipWithNext()) assertTrue(a.y + a.height <= b.y)
            }
        }
        assertTrue(QuickPanelArc.slots(60,60,1f,SafeInsetsPx(),true,module.copy(safeInsetDp=24),actions,0f).isEmpty())
    }

    @Test fun filtersKeepIdAndScrollingNeverNavigatesOnRelease() {
        val p = QuickPanelPosition()
        p.replace(actions); p.moveTo(2f)
        p.replace(listOf(actions[2], actions[3])); assertEquals(0f,p.index,0f)
        p.moveTo(100f); assertEquals(1f,p.index,0f)
        val t = QuickPanelTouch()
        t.begin(100f,100f,p.index,actions[3])
        t.motion(99f,155f,6f,50f,p)
        assertEquals(0f,p.index,0.001f)
        assertEquals(QuickPanelFinish.CANCEL,t.finish(99f,155f,actions[2],6f,30f))
        p.replace(emptyList()); assertEquals(0f,p.index,0f)
    }

    @Test fun clickSameTargetOnlyAndCancelIsSticky() {
        val t = QuickPanelTouch()
        t.begin(25f,25f,0f,actions[0]); assertEquals(QuickPanelFinish.CANCEL,t.finish(25f,25f,actions[1],5f,30f))
        t.begin(25f,25f,0f,actions[0]); t.cancel()
        assertEquals(QuickPanelFinish.CANCEL,t.finish(25f,25f,actions[0],5f,30f))
        t.begin(25f,25f,0f,actions[0]); assertEquals(QuickPanelFinish.ACTION,t.finish(27f,26f,actions[0],5f,30f))
        assertEquals(QuickPanelFinish.CANCEL,t.finish(27f,26f,actions[0],5f,30f))
        t.begin(25f,25f,0f,actions[0]); assertEquals(QuickPanelFinish.DISMISS,t.finish(70f,26f,actions[0],5f,30f))
    }

    @Test fun fadeAndSpacingAreConfigurableWithoutChangingActions() {
        val plain = module.copy(edgeFade=false, slotStepDeg=30)
        val a = QuickPanelArc.slots(300,300,1f,SafeInsetsPx(),false,module,actions,1.5f)
        val b = QuickPanelArc.slots(300,300,1f,SafeInsetsPx(),false,plain,actions,1.5f)
        assertTrue(a.any { it.opacity < 1f }); assertTrue(b.all { it.opacity == 1f })
        assertTrue(QuickPanelArc.pitch(300,300,1f,plain) > QuickPanelArc.pitch(300,300,1f,module))
    }
}
