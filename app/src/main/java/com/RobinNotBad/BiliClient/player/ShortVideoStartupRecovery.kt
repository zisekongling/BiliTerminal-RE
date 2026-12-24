package com.RobinNotBad.BiliClient.player

import okhttp3.HttpUrl
import java.io.IOException

/** One bounded automatic re-fetch per playback attempt. Explicit user retry starts a new attempt. */
internal class ShortVideoStartupRecovery {
    private var refreshed = false
    private val failed = HashSet<String>()

    fun reset() {
        refreshed = false
        failed.clear()
    }

    fun beginManualRefresh() {
        reset()
        refreshed = true // This click already spends its one fresh-address request.
    }

    fun shouldRefresh(beforeFrame: Boolean, attempted: List<String>): Boolean {
        if (!beforeFrame || refreshed) return false
        failed.addAll(attempted)
        refreshed = true
        return true
    }

    fun remaining(urls: List<String>): List<String> = urls.filterNot { it in failed }
}

/** A quality request owns the next playback even while the old native player still exists. */
internal fun acceptShortVideoNativeFailure(callbackGeneration: Long, currentGeneration: Long,
                                           sourceLoading: Boolean, hasItem: Boolean): Boolean =
    callbackGeneration == currentGeneration && !sourceLoading && hasItem

/** Same server-returned file only; no constructing signatures or accepting arbitrary backup hosts.
 * The existing primary may be an external HTTPS CDN (which the relay already isolates).
 * Additional candidates must be official media hosts; no credentials in URL or port changes.
 */
internal fun shortVideoMediaCandidates(primary: String, backups: List<String>,
                                       trustedBackupHost: (String) -> Boolean): List<String> {
    fun parse(raw: String): HttpUrl? {
        val secured = try { secureVodOrigin(raw) } catch (_: IOException) { return null }
        return HttpUrl.parse(secured)?.takeIf {
            it.isHttps && it.username().isEmpty() &&
                it.password().isEmpty() && it.fragment() == null
        }
    }
    val first = parse(primary) ?: return emptyList()
    val result = linkedSetOf(first.toString())
    for (raw in backups) {
        val b = parse(raw) ?: continue
        if (b.port() == 443 && trustedBackupHost(b.host())) result.add(b.toString())
    }
    return result.toList()
}
