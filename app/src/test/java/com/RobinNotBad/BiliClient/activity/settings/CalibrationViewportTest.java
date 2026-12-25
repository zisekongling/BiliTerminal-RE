package com.RobinNotBad.BiliClient.activity.settings;

import org.junit.Test;
import static org.junit.Assert.*;

public class CalibrationViewportTest {
    private CalibrationViewport measure(int x, int y, int w, int h, int l, int t, int r, int b, boolean multi) {
        return CalibrationViewport.measure(466,466,x,y,w,h,l,t,r,b,multi);
    }
    @Test public void fullAndOnePixelRoundingKeepPhysicalPixels() {
        for (int i = 0; i <= 2; i++) {
            CalibrationViewport v = measure(i,0,466-i,465,0,0,0,0,false);
            assertEquals(CalibrationViewport.Mode.PHYSICAL,v.mode);
            assertEquals(-i,v.dx,0); assertEquals(1,v.scale,0);
        }
    }
    @Test public void permanentBottomBarFitsEntirePhysicalOutline() {
        CalibrationViewport v=measure(0,0,466,418,0,0,0,48,false);
        assertEquals(CalibrationViewport.Mode.FITTED,v.mode);
        assertEquals(24f,v.dx,.001f);
        assertEquals(418f,v.scale*466+v.dy,.001f);
        assertEquals(50,v.physicalDrag(50*v.scale));
    }
    @Test public void topAndSideInsetsRequireCorrectSideEvidence() {
        assertEquals(CalibrationViewport.Mode.FITTED,measure(20,24,446,442,20,24,0,0,false).mode);
        assertEquals(CalibrationViewport.Mode.OFFER_FITTED,measure(20,24,446,442,0,0,20,24,false).mode);
    }
    @Test public void rejectsSmallAndMultiWindowEvenIfReportedInsetsHuge() {
        assertEquals(CalibrationViewport.Mode.RESTRICTED,measure(0,0,466,210,0,0,0,256,false).mode);
        assertEquals(CalibrationViewport.Mode.RESTRICTED,measure(0,0,466,466,0,0,0,0,true).mode);
    }
    @Test public void ignoresUnmeasuredAndOffscreenWindows() {
        assertEquals(CalibrationViewport.Mode.RESTRICTED,measure(0,0,0,0,0,0,0,0,false).mode);
        assertEquals(CalibrationViewport.Mode.RESTRICTED,measure(-30,0,466,466,0,0,0,0,false).mode);
    }
}
