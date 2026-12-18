package com.RobinNotBad.BiliClient.activity.message

import android.app.Activity
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.ApiErrorText
import com.RobinNotBad.BiliClient.api.ImageApi
import com.RobinNotBad.BiliClient.api.PrivateMsgApi
import com.RobinNotBad.BiliClient.model.PrivateMessage
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.UiText
import org.json.JSONObject

/**
 * 两种原生私信编辑区共用的发送控制器。主题对象或主题提供的回调不进入这条链路。
 *
 * 发送中状态和待交付结果放在进程级静态表里，页面重建后新的编辑区重新绑定观察者即可接上；
 * 所有状态只在主线程读写，后台线程完成后统一 post 回主线程。
 */
internal class NativePrivateSender {
    data class SendResult(val success: Boolean, val imageDelivered: Boolean)

    interface Observer {
        fun onSendingChanged(sending: Boolean)
        fun onSendResult(result: SendResult)
    }

    private data class Key(val sender: Long, val peer: Long)
    private class InFlight(
        val key: Key,
        val onDone: ((Boolean, Boolean) -> Unit)?,
        val host: Activity?
    )
    private data class Pending(val result: SendResult, val message: String)

    private companion object {
        val deliveries = PrivateDeliveryGate()
        val inFlight = mutableMapOf<Key, InFlight>()
        val pending = mutableMapOf<Key, Pending>()
        val observers = mutableMapOf<Key, MutableList<Observer>>()
        val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    }

    private fun keyOf(peer: Long): Key? {
        val sender = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        return if (sender > 0 && peer > 0) Key(sender, peer) else null
    }

    private fun notifySending(key: Key, sending: Boolean) {
        observers[key]?.toList()?.forEach { it.onSendingChanged(sending) }
    }

    /** 注册当前页面的观察者；若已有待交付结果会立即补发，重建后的新页面不会漏掉成功或失败。 */
    fun observe(peer: Long, observer: Observer) {
        val key = keyOf(peer) ?: run {
            observer.onSendingChanged(false)
            return
        }
        observers.getOrPut(key) { mutableListOf() }.add(observer)
        observer.onSendingChanged(inFlight.containsKey(key))
        pending.remove(key)?.let { result ->
            MsgUtil.showMsg(result.message)
            observer.onSendResult(result.result)
        }
    }

    fun removeObserver(observer: Observer) {
        observers.values.forEach { it.remove(observer) }
        observers.entries.removeAll { it.value.isEmpty() }
    }

    fun isSending(peer: Long): Boolean {
        val key = keyOf(peer) ?: return false
        return inFlight.containsKey(key)
    }

    fun send(
        activity: Activity, peer: Long, text: String, image: String?,
        onStarted: () -> Unit = {},
        onDone: ((success: Boolean, imageDelivered: Boolean) -> Unit)? = null
    ) {
        val key = keyOf(peer) ?: run {
            MsgUtil.showMsg(ApiErrorText.loginRequired())
            return
        }
        if (inFlight.containsKey(key)) { MsgUtil.showMsg(UiText.of("正在发送中")); return }
        if (!SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.cookie_refresh, true)) {
            TerminalDialog.alert(activity, activity.getString(R.string.text_cannot_send),
                activity.getString(R.string.msg_cookie_refresh_failed)).show()
            return
        }
        if (text.isEmpty() && image == null) { MsgUtil.showMsg(UiText.of("还没输入内容呢~")); return }
        if (!deliveries.begin(key.sender, key.peer)) { MsgUtil.showMsg(UiText.of("正在发送中")); return }
        val appContext = activity.applicationContext
        val request = InFlight(key, onDone, if (onDone != null) activity else null)
        inFlight[key] = request
        pending.remove(key)
        notifySending(key, true)
        onStarted()
        MsgUtil.showMsg(if (image == null) UiText.of("正在发送…") else UiText.of("正在上传图片喵…"))
        CenterThreadPool.run {
            var imageDelivered = false
            var success = false
            var error: Exception? = null
            try {
                fun sendPart(type: Int, payload: String) {
                    check(key.sender == SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)) { ApiErrorText.loginRequired() }
                    val r = PrivateMsgApi.sendMsg(key.sender, key.peer, type, System.currentTimeMillis() / 1000L, payload)
                    val code = r.optInt("code", -1)
                    check(code == 0) { r.optString("message").ifEmpty { code.toString() } }
                }
                if (image != null) {
                    val prepared = ImageApi.prepareImage(appContext, Uri.parse(image))
                    val uploaded = ImageApi.uploadImage(prepared.data, prepared.fileName, prepared.mimeType, ImageApi.BIZ_MESSAGE).getOrThrow()
                    val content = PrivateMsgApi.buildImageContentOfKb(uploaded.url, uploaded.width, uploaded.height, uploaded.size,
                        PrivateMsgApi.imageTypeOf(prepared.mimeType))
                    sendPart(PrivateMessage.TYPE_PIC, content.toString())
                    imageDelivered = true
                }
                if (text.isNotEmpty()) sendPart(PrivateMessage.TYPE_TEXT, JSONObject().put("content", text).toString())
                success = true
            } catch (e: Exception) { error = e }
            mainHandler.post {
                deliveries.end(key.sender, key.peer)
                inFlight.remove(key)
                val result = SendResult(success, imageDelivered)
                val message = if (success) UiText.of("发送成功")
                    else UiText.of(appContext.getString(R.string.uitext_writereplyactivity_024, error?.localizedMessage.orEmpty()))
                val callback = request.onDone
                if (callback != null) {
                    val host = request.host
                    if (host != null && !host.isFinishing && !host.isDestroyed) {
                        MsgUtil.showMsg(message)
                        callback(success, imageDelivered)
                    }
                    notifySending(key, false)
                } else {
                    val current = observers[key]?.toList().orEmpty()
                    if (current.isEmpty()) {
                        pending[key] = Pending(result, message)
                    } else {
                        MsgUtil.showMsg(message)
                        current.forEach { it.onSendResult(result) }
                    }
                    notifySending(key, false)
                }
            }
        }
    }
}
