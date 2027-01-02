package tv.danmaku.ijk.media.player;

import org.junit.Test;
import static org.junit.Assert.*;

public class CodecSelectorFailureTest {
    private String select(IjkMediaPlayer.OnMediaCodecSelectListener listener) {
        return IjkMediaPlayer.selectCodecSafely(listener, null, "video/avc", 0, 0);
    }

    @Test public void invalidCodecListReturnsNoHardwareDecoder() {
        assertNull(select((mp, mime, profile, level) -> { throw new IllegalStateException(); }));
    }

    @Test public void missingSystemMethodReturnsNoHardwareDecoder() {
        assertNull(select((mp, mime, profile, level) -> { throw new NoSuchMethodError(); }));
    }

    @Test public void workingHardwareRemainsSelected() {
        assertEquals("OMX.test", select((mp, mime, profile, level) -> "OMX.test"));
    }
}
