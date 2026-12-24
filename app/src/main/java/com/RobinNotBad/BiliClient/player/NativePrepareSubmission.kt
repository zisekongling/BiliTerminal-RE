package com.RobinNotBad.BiliClient.player

/**
 * JNI prepareAsync can synchronously fail to allocate its native resources. Do not let that
 * be confused with the asynchronous media-error path (which can automatically retry).
 * Other exceptions and JVM Errors retain their previous behavior.
 */
internal inline fun submitNativePrepare(submit: () -> Unit, allocationFailed: () -> Unit): Boolean {
    try {
        submit()
    } catch (_: OutOfMemoryError) {
        allocationFailed()
        return false
    }
    return true
}
