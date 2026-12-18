package com.RobinNotBad.BiliClient.activity.message

/** UI-thread process-local guard. It holds no draft, URI or text and is never visible to the theme. */
internal class PrivateDeliveryGate {
    private val inFlight = mutableSetOf<Pair<Long, Long>>()
    fun begin(sender: Long, recipient: Long) = inFlight.add(sender to recipient)
    fun end(sender: Long, recipient: Long) { inFlight.remove(sender to recipient) }
}
