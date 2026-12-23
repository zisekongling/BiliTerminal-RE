package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.player.DashAudioFollower

/** Muxed MP4 and DASH are separate playurl responses: never use one container's cap to gate the other. */
internal data class VodRouteQuality(val requested: Int, val servedMuxed: Int) {
    val muxedDisplay: Int get() = servedMuxed.takeIf { it > 0 } ?: requested
}

internal class VodRoutingState {
    var audioFollower: DashAudioFollower? = null
    @Volatile var quality = VodRouteQuality(0, 0)
    var switchToken = 0
    var bypassRelayFor: String? = null
}
