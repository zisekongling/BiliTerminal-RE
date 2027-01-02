package com.RobinNotBad.BiliClient.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.Build
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.util.NetworkPlaybackQuality
import okhttp3.HttpUrl

/** Process-only generation, never stores SSID, BSSID, IP or user/connection identifiers on disk. */
internal object PlaybackNetworkProfile {
    private var generation = 0L
    private var registered = false
    private var active: String? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            synchronized(this@PlaybackNetworkProfile) {
                // Conservatively discard even on same-transport reconnect. Legacy devices
                // cannot reliably distinguish two Wi-Fi networks by activeNetworkInfo.type.
                generation++
                active = null
                PlaybackCdnHistory.activate(null)
            }
        }
    }

    @Synchronized fun current(): String? {
        val context = BiliTerminal.context?.applicationContext ?: return null
        val next = try {
            if (!registered) {
                @Suppress("DEPRECATION")
                val filter = IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION)
                if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                else context.registerReceiver(receiver, filter)
                registered = true
            }
            val kind = NetworkPlaybackQuality.detectKind(context)
            if (kind == NetworkPlaybackQuality.NetworkKind.UNKNOWN) null
            else {
                val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val network = if (Build.VERSION.SDK_INT >= 23) manager?.activeNetwork?.hashCode() else 0
                if (network == null) null else "transport:${kind.name}:$generation:$network"
            }
        } catch (_: Exception) { null }
        active = next
        PlaybackCdnHistory.activate(next)
        return next
    }

    /** A late-created track from an obsolete proxy must not reactivate a discarded profile. */
    @Synchronized fun rank(urls: List<HttpUrl>, profile: String?): List<HttpUrl> =
        if (profile != null && profile == active) PlaybackCdnHistory.order(urls, profile) else urls
}
