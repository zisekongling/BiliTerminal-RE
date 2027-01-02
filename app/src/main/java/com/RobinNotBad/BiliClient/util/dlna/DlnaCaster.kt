package com.RobinNotBad.BiliClient.util.dlna

import java.io.IOException

/**
 * 对已发现的 DLNA 设备发 AVTransport 控制指令（阻塞调用，调用方负责放到后台线程）。
 */
object DlnaCaster {

    fun setAvTransportUri(device: DlnaDevice, url: String, title: String) {
        val body = DlnaProtocol.buildSetUriSoap(url, title, device.avTransportServiceType)
        val action = DlnaProtocol.soapAction(device.avTransportServiceType, "SetAVTransportURI")
        LocalHttpClient.postSoap(device.avTransportControlUrl, action, body).also {
            ensureNoUpnpError(it.body)
        }
    }

    fun play(device: DlnaDevice) {
        val body = DlnaProtocol.buildPlaySoap(device.avTransportServiceType)
        val action = DlnaProtocol.soapAction(device.avTransportServiceType, "Play")
        LocalHttpClient.postSoap(device.avTransportControlUrl, action, body).also {
            ensureNoUpnpError(it.body)
        }
    }

    fun pause(device: DlnaDevice) {
        val body = DlnaProtocol.buildPauseSoap(device.avTransportServiceType)
        val action = DlnaProtocol.soapAction(device.avTransportServiceType, "Pause")
        LocalHttpClient.postSoap(device.avTransportControlUrl, action, body).also {
            ensureNoUpnpError(it.body)
        }
    }

    fun stop(device: DlnaDevice) {
        val body = DlnaProtocol.buildStopSoap(device.avTransportServiceType)
        val action = DlnaProtocol.soapAction(device.avTransportServiceType, "Stop")
        LocalHttpClient.postSoap(device.avTransportControlUrl, action, body).also {
            ensureNoUpnpError(it.body)
        }
    }

    /** 少数设备 HTTP 200 里仍带 UPnP 错误码，这里当失败抛出。 */
    private fun ensureNoUpnpError(body: String) {
        val match = Regex("<errorCode>\\s*(\\d+)\\s*</errorCode>").find(body) ?: return
        val code = match.groupValues[1]
        throw IOException("设备返回错误 $code")
    }
}
