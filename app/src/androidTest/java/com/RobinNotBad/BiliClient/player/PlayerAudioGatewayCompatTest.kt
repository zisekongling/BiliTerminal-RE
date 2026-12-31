package com.RobinNotBad.BiliClient.player

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.util.BluetoothOutput
import org.junit.Assert.*
import org.junit.Test

/** 在 API19/21 上实际遍历所有公开签名，等价触发 EventBus 发现订阅时的类型解析。 */
class PlayerAudioGatewayCompatTest {
    @Test fun playerPublicSignaturesResolveOnPlatform() {
        assertTrue(PlayerActivity::class.java.methods.isNotEmpty())
        listOf(PlayerActivity::class.java, BluetoothOutput::class.java).forEach { owner ->
            owner.declaredMethods.forEach { method ->
                (method.parameterTypes.toList() + method.returnType).forEach {
                    assertFalse(it.name == "android.media.AudioDeviceCallback" || it.name == "android.media.AudioDeviceInfo")
                }
            }
        }
    }

    @Test fun watchIsUnavailableOnOldDevicesAndCanCloseOnModernDevices() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val handle = BluetoothOutput.watch(ctx) {}
        if (Build.VERSION.SDK_INT < 23) assertNull(handle)
        else {
            assertNotNull(handle)
            handle!!.close()
        }
    }
}
