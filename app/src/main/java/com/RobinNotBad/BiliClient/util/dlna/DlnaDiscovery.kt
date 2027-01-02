package com.RobinNotBad.BiliClient.util.dlna

import android.content.Context
import android.net.wifi.WifiManager
import com.RobinNotBad.BiliClient.util.Logu
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * 局域网 DLNA 设备发现（SSDP M-SEARCH）。
 *
 * 流程与 PiliPlus 使用的 `dlna_dart` 等价：
 * 1. 向 239.255.255.250:1900 发 MediaRenderer 与 ssdp:all 两种 M-SEARCH；
 * 2. 收 200 响应里的 LOCATION，拉取设备描述 XML；
 * 3. 过滤出带 AVTransport 服务的设备（只有它们才能接收推送）。
 *
 * 需要在后台线程调用；[cancel] 可随时打断。发现期间持有 Wi-Fi MulticastLock，
 * 否则不少机型收不到组播/单播响应（需要 CHANGE_WIFI_MULTICAST_STATE 普通权限）。
 */
class DlnaDiscovery(context: Context) {

    private val appContext = context.applicationContext

    @Volatile
    private var cancelled = false

    fun cancel() {
        cancelled = true
    }

    /**
     * 扫描一轮（最长 [SCAN_MS] 毫秒）。每发现一台可用设备就回调 [onDevice]。
     *
     * @return 扫描到的设备列表；被取消时返回已发现的部分
     * @throws Exception 网络权限/套接字异常（调用方据此显示「搜索设备失败」）
     */
    @Throws(Exception::class)
    fun discover(onDevice: (DlnaDevice) -> Unit): List<DlnaDevice> {
        val found = LinkedHashMap<String, DlnaDevice>()
        var multicastLock: WifiManager.MulticastLock? = null
        try {
            multicastLock = runCatching {
                val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wifi?.createMulticastLock("rebili-dlna")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }.getOrNull()

            DatagramSocket().use { socket ->
                socket.soTimeout = RECEIVE_TIMEOUT_MS
                val group = InetAddress.getByName(DlnaProtocol.SSDP_HOST)
                val targets = listOf(DlnaProtocol.ST_MEDIA_RENDERER, DlnaProtocol.ST_ALL)
                val payloads = targets.map { DlnaProtocol.buildMSearch(it).toByteArray(Charsets.UTF_8) }
                val locationsChecked = HashSet<String>()
                val start = System.currentTimeMillis()
                val deadline = start + SCAN_MS
                var nextSendAt = 0L
                val buffer = ByteArray(4096)

                while (!cancelled && System.currentTimeMillis() < deadline) {
                    val now = System.currentTimeMillis()
                    if (now >= nextSendAt) {
                        for (payload in payloads) {
                            try {
                                socket.send(DatagramPacket(payload, payload.size, group, DlnaProtocol.SSDP_PORT))
                            } catch (e: Exception) {
                                Logu.w("DLNA", "发送 M-SEARCH 失败: ${e.message}")
                            }
                        }
                        nextSendAt = now + SEND_INTERVAL_MS
                    }

                    val packet = DatagramPacket(buffer, buffer.size)
                    val raw = try {
                        socket.receive(packet)
                        String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                    } catch (e: SocketTimeoutException) {
                        null
                    }
                    if (raw == null) continue

                    val response = DlnaProtocol.parseSsdpResponse(raw) ?: continue
                    if (!locationsChecked.add(response.location)) continue
                    val device = fetchDevice(response.location) ?: continue
                    if (found.put(device.key, device) == null) {
                        onDevice(device)
                    }
                }
            }
        } finally {
            runCatching { multicastLock?.release() }
        }
        return found.values.toList()
    }

    private fun fetchDevice(location: String): DlnaDevice? {
        return try {
            val response = LocalHttpClient.get(location, DESCRIPTION_TIMEOUT_MS)
            DlnaProtocol.parseDeviceDescription(response.body, location)
        } catch (e: Exception) {
            Logu.w("DLNA", "读取设备描述失败 $location: ${e.message}")
            null
        }
    }

    companion object {
        /** 一轮扫描总时长。与 PiliPlus 的 20 秒上限相比缩短，手表上不至于干等。 */
        const val SCAN_MS = 5000L
        private const val SEND_INTERVAL_MS = 1500L
        private const val RECEIVE_TIMEOUT_MS = 400
        private const val DESCRIPTION_TIMEOUT_MS = 2500
    }
}
