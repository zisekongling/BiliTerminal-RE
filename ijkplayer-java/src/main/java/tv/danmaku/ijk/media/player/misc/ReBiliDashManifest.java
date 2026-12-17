package tv.danmaku.ijk.media.player.misc;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.Charset;
import java.util.Arrays;

/** Only the small static MPD crosses IMediaDataSource. Native DASH reads both media streams. */
public final class ReBiliDashManifest implements IMediaDataSource {
    private byte[] bytes;
    private static String track(String kind, String url) {
        if (url == null || url.length() > 8192) throw new IllegalArgumentException("Invalid DASH URL");
        URI u;
        try { u = URI.create(url); }
        catch (IllegalArgumentException invalid) { throw new IllegalArgumentException("Invalid DASH URL"); }
        if (!"https".equals(u.getScheme()) || u.getHost() == null || u.getRawUserInfo() != null ||
                u.getRawFragment() != null) throw new IllegalArgumentException("Expected signed HTTPS URL");
        return "<AdaptationSet contentType=\"" + kind + "\" mimeType=\"" + kind + "/mp4\">"
            + "<Representation id=\"" + kind + "\" bandwidth=\"1\"><BaseURL>"
            + u.toASCIIString().replace("&", "&amp;") + "</BaseURL></Representation></AdaptationSet>";
    }
    public ReBiliDashManifest(String video, String audio, long durationMs) {
        if (durationMs <= 0 || durationMs > 604800000L || video == null || video.equals(audio))
            throw new IllegalArgumentException("Expected distinct VOD tracks and duration in ms");
        String duration = "PT" + ((durationMs+999)/1000) + "S";
        String mpd = "<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\" type=\"static\" "
            + "profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\" mediaPresentationDuration=\""
            + duration + "\"><Period start=\"PT0S\" duration=\"" + duration + "\">"
            + track("video",video) + track("audio",audio) + "</Period></MPD>";
        bytes = mpd.getBytes(Charset.forName("UTF-8"));
    }
    @Override public synchronized long getSize() { return bytes==null ? 0 : bytes.length; }
    @Override public synchronized int readAt(long pos, byte[] b, int off, int n) throws IOException {
        if (bytes == null || pos < 0 || n < 0) throw new IOException("Invalid MPD read");
        if (n == 0) return 0;
        if (pos >= bytes.length) return -1;
        int len = Math.min(n,bytes.length-(int)pos);
        System.arraycopy(bytes,(int)pos,b,off,len);
        return len;
    }
    @Override public synchronized void close() {
        if (bytes != null) Arrays.fill(bytes,(byte)0);
        bytes = null;
    }
}
