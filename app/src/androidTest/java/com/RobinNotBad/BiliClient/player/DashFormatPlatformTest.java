package com.RobinNotBad.BiliClient.player;
import static android.media.MediaCodecInfo.CodecProfileLevel.*;
import static org.junit.Assert.*;
import android.media.MediaCodecInfo.CodecCapabilities;
import org.junit.Test;
import org.junit.runner.RunWith;

import androidx.test.filters.SdkSuppress;


@SdkSuppress(minSdkVersion=29)
public class DashFormatPlatformTest {
    private boolean veto(String mime,int advertisedP,int advertisedL,int actualP,int actualL) {
        CodecCapabilities cap=CodecCapabilities.createFromProfileLevel(mime,advertisedP,advertisedL);
        assertNotNull(cap);
        return DashCodecFormatGuard.rulesOut(cap,mime,actualP,actualL,1920,1080);
    }
    @Test public void avcBaseline42canDo1080p60ButNotHigh() {
        CodecCapabilities cap=CodecCapabilities.createFromProfileLevel("video/avc",AVCProfileBaseline,AVCLevel42);
        assertTrue(cap.getVideoCapabilities().areSizeAndRateSupported(1920,1080,60));
        assertTrue(DashCodecFormatGuard.rulesOut(cap,"video/avc",100,42,1920,1080));
    }
    @Test public void avcHigh42AndHigherSupported() {
        assertFalse(veto("video/avc",AVCProfileHigh,AVCLevel42,100,42));
        assertFalse(veto("video/avc",AVCProfileHigh,AVCLevel51,100,42));
    }
    @Test public void avcHigherLevelRejected() {assertTrue(veto("video/avc",AVCProfileHigh,AVCLevel42,100,51));}
    @Test public void hevcMain41canDo1080p60ButNotMain10() {
        CodecCapabilities cap=CodecCapabilities.createFromProfileLevel("video/hevc",HEVCProfileMain,HEVCMainTierLevel41);
        assertTrue(cap.getVideoCapabilities().areSizeAndRateSupported(1920,1080,60));
        assertTrue(DashCodecFormatGuard.rulesOut(cap,"video/hevc",2,123,1920,1080));
    }
    @Test public void hevcMain10SameLevelSupported() {assertFalse(veto("video/hevc",HEVCProfileMain10,HEVCMainTierLevel41,2,123));}
    @Test public void unsupportedOrMissingProfileNotGuessed() {
        assertFalse(veto("video/hevc",HEVCProfileMain,HEVCMainTierLevel41,-99,123));
        assertFalse(veto("video/avc",AVCProfileBaseline,AVCLevel42,100,-99));
        assertFalse(veto("video/avc",AVCProfileBaseline,AVCLevel42,44,42));
    }
    @Test public void baseProfileSupportsConstrainedStream() {assertFalse(veto("video/avc",AVCProfileBaseline,AVCLevel42,578,42));}
    @Test public void uhd60NeverTreatsMainAsMain10AndNeedsLevel51() {
        String mime="video/hevc";
        CodecCapabilities main=CodecCapabilities.createFromProfileLevel(mime,HEVCProfileMain,HEVCMainTierLevel51);
        CodecCapabilities low=CodecCapabilities.createFromProfileLevel(mime,HEVCProfileMain10,HEVCMainTierLevel41);
        CodecCapabilities enough=CodecCapabilities.createFromProfileLevel(mime,HEVCProfileMain10,HEVCMainTierLevel51);
        assertTrue(main.getVideoCapabilities().areSizeAndRateSupported(3840,2160,60));
        assertTrue(DashCodecFormatGuard.rulesOut(main,mime,2,153,3840,2160));
        assertTrue(DashCodecFormatGuard.rulesOut(low,mime,2,153,3840,2160));
        assertFalse(DashCodecFormatGuard.rulesOut(enough,mime,2,153,3840,2160));
    }
}
