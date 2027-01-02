package com.RobinNotBad.BiliClient.activity.player

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.dlna.DlnaCaster
import com.RobinNotBad.BiliClient.util.dlna.DlnaDevice
import com.RobinNotBad.BiliClient.util.dlna.DlnaDiscovery
import com.google.android.material.R as MaterialR

/**
 * 投屏设备选择页（DLNA）。
 *
 * 照搬 PiliPlus `pages/dlna/view.dart` 的交互：进页面自动搜索局域网内的 MediaRenderer 设备，
 * 点一台设备就把播放页取好的流地址推给它并开始播放；换设备时先暂停上一台。
 * 区别是这里没有 `dlna_dart`，设备发现与 AVTransport 控制全在 `util/dlna/` 里按 UPnP 规范实现。
 *
 * 页面只负责「把 URL 推出去」，不做进度 / 音量回控（与 PiliPlus 现行能力一致）。
 */
class CastActivity : BaseActivity() {

    companion object {
        const val EXTRA_URL = "cast_url"
        const val EXTRA_TITLE = "cast_title"
    }

    private lateinit var statusView: TextView
    private lateinit var deviceList: LinearLayout

    private var castUrl = ""
    private var castTitle = ""
    private var ready = false

    /** 每轮搜索一个代号，旧线程迟到的回调据此丢弃。 */
    private var scanGeneration = 0

    @Volatile
    private var discovery: DlnaDiscovery? = null

    private val deviceKeys = HashSet<String>()
    private val rows = LinkedHashMap<String, DeviceRow>()
    private var foundCount = 0
    private var lastDevice: DlnaDevice? = null
    private var connecting = false

    private data class DeviceRow(val root: View, val name: TextView, val defaultColor: Int)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        castUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        castTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        if (castUrl.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.player_cast_unsupported))
            finish()
            return
        }
        asyncInflate(R.layout.activity_cast) { _, _ ->
            if (isDestroyed) return@asyncInflate
            statusView = findViewById(R.id.castStatus)
            deviceList = findViewById(R.id.castDeviceList)
            findViewById<View>(R.id.top)?.setOnClickListener { finish() }
            findViewById<View>(R.id.btn_cast_refresh)?.setOnClickListener { startScan() }
            ready = true
            startScan()
        }
    }

    override fun onDestroy() {
        scanGeneration++
        discovery?.cancel()
        discovery = null
        super.onDestroy()
    }

    private fun startScan() {
        if (!ready) return
        scanGeneration++
        val generation = scanGeneration
        discovery?.cancel()

        deviceKeys.clear()
        rows.clear()
        foundCount = 0
        deviceList.removeAllViews()
        statusView.text = getString(R.string.cast_searching)

        val scanner = DlnaDiscovery(this)
        discovery = scanner
        Thread({
            try {
                scanner.discover { device ->
                    runOnUiThread {
                        if (generation != scanGeneration || isDestroyed) return@runOnUiThread
                        addDeviceRow(device)
                    }
                }
                runOnUiThread {
                    if (generation != scanGeneration || isDestroyed || connecting) return@runOnUiThread
                    if (foundCount == 0) {
                        statusView.text = getString(R.string.cast_empty)
                    } else {
                        statusView.text = getString(R.string.cast_found, foundCount)
                    }
                }
            } catch (e: Exception) {
                Logu.w("Cast", "搜索投屏设备失败: ${e.message}")
                runOnUiThread {
                    if (generation != scanGeneration || isDestroyed || connecting) return@runOnUiThread
                    statusView.text = getString(
                        R.string.cast_search_failed,
                        e.message ?: e.javaClass.simpleName
                    )
                }
            }
        }, "dlna-discovery").start()
    }

    private fun addDeviceRow(device: DlnaDevice) {
        if (!deviceKeys.add(device.key)) return
        foundCount++
        val row = LayoutInflater.from(this).inflate(R.layout.item_cast_device, deviceList, false)
        val name = row.findViewById<TextView>(R.id.castDeviceName)
        val detail = row.findViewById<TextView>(R.id.castDeviceDetail)
        name.text = device.friendlyName.ifBlank { getString(R.string.cast_device_unknown) }
        detail.text = device.udn.ifBlank { device.location }
        row.setOnClickListener { castTo(device) }
        deviceList.addView(row)
        rows[device.key] = DeviceRow(row, name, name.currentTextColor)
        if (!connecting) statusView.text = getString(R.string.cast_found, foundCount)
    }

    private fun castTo(device: DlnaDevice) {
        if (connecting) return
        connecting = true
        val displayName = device.friendlyName.ifBlank { getString(R.string.cast_device_unknown) }
        statusView.text = getString(R.string.cast_connecting, displayName)
        val previous = lastDevice?.takeIf { it.key != device.key }

        CenterThreadPool.run {
            try {
                // 与 PiliPlus 一致：换设备前先暂停上一台，暂停失败不挡住新设备
                if (previous != null) runCatching { DlnaCaster.pause(previous) }
                DlnaCaster.setAvTransportUri(device, castUrl, castTitle)
                DlnaCaster.play(device)
                runOnUiThread {
                    connecting = false
                    if (isDestroyed) return@runOnUiThread
                    lastDevice = device
                    highlight(device.key)
                    restoreFoundStatus()
                    MsgUtil.showMsg(getString(R.string.cast_connected, displayName))
                }
            } catch (e: Exception) {
                Logu.w("Cast", "投屏失败: ${e.message}")
                runOnUiThread {
                    connecting = false
                    if (isDestroyed) return@runOnUiThread
                    restoreFoundStatus()
                    MsgUtil.showMsg(
                        getString(
                            R.string.cast_failed,
                            e.message ?: getString(R.string.cast_unknown_error)
                        )
                    )
                }
            }
        }
    }

    private fun highlight(key: String) {
        val primary = ThemeAttrs.color(this, MaterialR.attr.colorPrimary)
        for ((rowKey, row) in rows) {
            row.name.setTextColor(if (rowKey == key) primary else row.defaultColor)
        }
    }

    private fun restoreFoundStatus() {
        statusView.text = if (foundCount == 0) {
            getString(R.string.cast_empty)
        } else {
            getString(R.string.cast_found, foundCount)
        }
    }
}
