package com.RobinNotBad.BiliClient.ui.appearance.theme

/** Local presentation state only. A package never receives this object or any conversation data. */
internal class MessageComposerState(private val jumpOnNew: Boolean) {
    var expanded = false; private set
    var toolsVisible = false; private set
    var jumpPending = false; private set

    fun open() { expanded = true; toolsVisible = false; jumpPending = false }
    fun collapse() { expanded = false; toolsVisible = false }
    fun toggleTools() { if (expanded) toolsVisible = !toolsVisible }
    fun reachedBottom() { jumpPending = false }
    /** True means preserve the current reading position instead of auto-scrolling on a refresh. */
    fun onNewItems(wasAtBottom: Boolean): Boolean {
        if (expanded) return true
        if (wasAtBottom || !jumpOnNew) return false
        jumpPending = true
        return true
    }
}
