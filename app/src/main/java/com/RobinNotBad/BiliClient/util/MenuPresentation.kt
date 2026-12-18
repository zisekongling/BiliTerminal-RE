package com.RobinNotBad.BiliClient.util

/** A single source of ordered, permitted entries for all menu renderers, including native and plugin surfaces. */
object MenuPresentation {
    fun primary(enabled: List<String>, loggedIn: Boolean, hasResume: Boolean, resumeKey: String,
                loginKey: String, requiresLogin: Set<String>): List<String> {
        val keys = ArrayList(enabled)
        val resumeEnabled = keys.remove(resumeKey)
        if (resumeEnabled && hasResume) keys.add(0, resumeKey)
        if (!loggedIn) {
            keys.removeAll(requiresLogin)
            keys.add(0, loginKey)
        }
        return keys
    }
}
