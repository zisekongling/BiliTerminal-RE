package com.RobinNotBad.BiliClient.activity.player

/** One monotonically advancing request lease per playback owner. Tokens are minted at the
 * user's navigation intent, never by a slow network response. Weak keys do not retain a page. */
internal class InteractionNavigationEpoch<T : Any> {
    private val active = java.util.WeakHashMap<T, Long>()
    private var counter = 0L
    @Synchronized fun begin(owner: T): Long = (++counter).also { active[owner] = it }
    @Synchronized fun accepts(owner: T, token: Long): Boolean = active[owner] == token
}

/** Only a still-current online navigation that superseded initial edge loading can restore it. */
internal fun shouldRestoreInteractionMetadata(
    currentRequest: Boolean,
    onlineVideo: Boolean,
    graphVersion: Long,
    currentEdge: Long,
    metadataPresent: Boolean
): Boolean = currentRequest && onlineVideo && graphVersion > 0L && currentEdge <= 0L && !metadataPresent
