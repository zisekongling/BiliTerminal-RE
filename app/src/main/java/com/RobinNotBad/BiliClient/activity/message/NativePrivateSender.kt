package com.RobinNotBad.BiliClient.activity.message

import android.app.Activity
import android.net.Uri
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

/** Shared by both native editors. No theme object or callback supplied by a theme enters this path. */
internal class NativePrivateSender {
    private companion object { val deliveries = PrivateDeliveryGate() }

    // Accessed on the UI thread only. Set before queueing work, reset on UI delivery.
    var busy = false
        private set

    fun send(
        activity: Activity, peer: Long, text: String, image: String?,
        onStarted: () -> Unit = {}, onDone: (success: Boolean, imageDelivered: Boolean) -> Unit
    ) {
        if (busy) { MsgUtil.showMsg(UiText.of("正在发送中")); return }
        val sender = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        if (sender <= 0 || peer <= 0) { MsgUtil.showMsg(ApiErrorText.loginRequired()); return }
        if (!SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.cookie_refresh, true)) {
            TerminalDialog.alert(activity, activity.getString(R.string.text_cannot_send),
                activity.getString(R.string.msg_cookie_refresh_failed)).show()
            return
        }
        if (text.isEmpty() && image == null) { MsgUtil.showMsg(UiText.of("还没输入内容呢~")); return }
        if (!deliveries.begin(sender, peer)) { MsgUtil.showMsg(UiText.of("正在发送中")); return }
        busy = true
        onStarted()
        MsgUtil.showMsg(if (image == null) UiText.of("正在发送…") else UiText.of("正在上传图片喵…"))
        CenterThreadPool.run {
            var imageDelivered = false
            var success = false
            var error: Exception? = null
            try {
                fun sendPart(type: Int, payload: String) {
                    check(sender == SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)) { ApiErrorText.loginRequired() }
                    val r = PrivateMsgApi.sendMsg(sender, peer, type, System.currentTimeMillis() / 1000L, payload)
                    val code = r.optInt("code", -1)
                    check(code == 0) { r.optString("message").ifEmpty { code.toString() } }
                }
                if (image != null) {
                    val prepared = ImageApi.prepareImage(activity, Uri.parse(image))
                    val uploaded = ImageApi.uploadImage(prepared.data, prepared.fileName, prepared.mimeType, ImageApi.BIZ_MESSAGE).getOrThrow()
                    val content = PrivateMsgApi.buildImageContentOfKb(uploaded.url, uploaded.width, uploaded.height, uploaded.size,
                        PrivateMsgApi.imageTypeOf(prepared.mimeType))
                    sendPart(PrivateMessage.TYPE_PIC, content.toString())
                    imageDelivered = true
                }
                if (text.isNotEmpty()) sendPart(PrivateMessage.TYPE_TEXT, JSONObject().put("content", text).toString())
                success = true
            } catch (e: Exception) { error = e }
            activity.runOnUiThread {
                deliveries.end(sender, peer)
                busy = false
                if (!activity.isFinishing && !activity.isDestroyed) {
                    if (success) MsgUtil.showMsg(UiText.of("发送成功"))
                    else MsgUtil.showMsg(activity.getString(R.string.uitext_writereplyactivity_024, error?.localizedMessage.orEmpty()))
                    onDone(success, imageDelivered)
                }
            }
        }
    }
}
