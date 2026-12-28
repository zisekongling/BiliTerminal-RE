package com.RobinNotBad.BiliClient.player.audio

import org.json.JSONException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** 只记录固定类别，不读取异常原文、原因链或地址。没有键名的签名或私有路径也不能泄漏。 */
internal enum class AudioSourceFailure {
    TIMEOUT, DNS, TLS, IO, RESPONSE, ACCESS, INVALID_ARGUMENT, INVALID_STATE, OTHER;

    companion object {
        fun from(error: Throwable): AudioSourceFailure = when (error) {
            is SocketTimeoutException -> TIMEOUT
            is UnknownHostException -> DNS
            is SSLException -> TLS
            is IOException -> IO
            is JSONException -> RESPONSE
            is SecurityException -> ACCESS
            is IllegalArgumentException -> INVALID_ARGUMENT
            is IllegalStateException -> INVALID_STATE
            else -> OTHER
        }
    }
}
