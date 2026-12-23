package com.RobinNotBad.BiliClient.activity.settings.login

/** Zoom belongs to this activity, not to whichever document happened to be loaded on tap. */
internal class CaptchaViewportZoom(private val evaluate: (String) -> Unit) {
    private var percent = 100
    private var revision = 0L

    fun zoomIn() = select(percent + 25)
    fun zoomOut() = select(percent - 25)
    fun reset() = select(100)

    private fun select(requested: Int) {
        val next = requested.coerceIn(50, 300)
        if (percent != next) {
            percent = next
            revision++
        }
        // The document might already be usable before the WebView finished loading all resources.
        applyLatest()
    }

    fun documentReady() = applyLatest()

    private val content: String
        get() = "width=device-width, initial-scale=${percent / 100.0}, maximum-scale=3.0, user-scalable=yes"

    fun metaTag() = """<meta id="re-captcha-viewport" name="viewport" data-re-zoom-rev="$revision" content="$content">"""

    private fun applyLatest() {
        // Taps can precede creation of the viewport; page-finish replays the latest choice.
        // A queued evaluation must not undo a newer tap on the same document. Keep the guard
        // on the element so an entirely new document can receive the same choice on reload.
        evaluate("""
            (function() {
              var m = document.getElementById('re-captcha-viewport');
              if (!m || Number(m.getAttribute('data-re-zoom-rev')) > $revision) return;
              m.setAttribute('data-re-zoom-rev', '$revision');
              if (m.getAttribute('content') !== '$content') m.setAttribute('content', '$content');
            })();
        """.trimIndent())
    }
}
