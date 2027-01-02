package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.platform.view.inspector.WindowInspectorCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import com.RobinNotBad.BiliClient.activity.reply.ReplyCardExport
import com.RobinNotBad.BiliClient.activity.reply.ReplyCardFiles
import com.RobinNotBad.BiliClient.activity.settings.UIPreviewActivity
import com.RobinNotBad.BiliClient.adapter.ReplyAdapter
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** 从真实评论行进入独立看图页，检查授权但不将图片交给外部应用。 */
class ReplyCardViewerDeviceTest {
    private fun reply(id: Long) = Reply().apply {
        oid = 77
        rpid = id
        message = "本地评论测试 $id"
        pubTime = ""
        sender = UserInfo().apply { mid = 123; name = "示例"; avatar = "" }
    }

    @Test fun rootOpensPreview() = openPreview(false)

    @Test fun childOpensPreview() = openPreview(true)

    @Suppress("DEPRECATION")
    private fun openPreview(child: Boolean) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val monitor = inst.addMonitor(ImageViewerActivity::class.java.name, null, false)
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val key = SettingsKeys.LONG_PRESS_PANEL_ENABLE
        val original = prefs.all[key] as? Boolean
        try {
            prefs.edit().putBoolean(key, true).apply()
            ActivityScenario.launch(UIPreviewActivity::class.java).use { scene ->
                scene.onActivity { host ->
                    val row = reply(101).apply {
                        childCount = 1
                        childMsgList.add(reply(102))
                    }
                    val adapter = ReplyAdapter(host, arrayListOf(row), 77, 0, 0, 1, 1, 1)
                    val holder = adapter.onCreateViewHolder(FrameLayout(host), adapter.getItemViewType(1))
                        as ReplyAdapter.ReplyHolder
                    adapter.onBindViewHolder(holder, 1)
                    val text = if (child) holder.childReplies.getChildAt(0) else holder.message
                    assertTrue(text.performLongClick())
                }
                inst.waitForIdleSync()
                scene.onActivity { host ->
                    val label = host.getString(R.string.reply_card_action)
                    val views = ArrayList<View>()
                    WindowInspectorCompat.getGlobalWindowViews().forEach {
                        it.findViewsWithText(views, label, View.FIND_VIEWS_WITH_TEXT)
                    }
                    val item = views.filterIsInstance<TextView>().single { it.text.toString() == label }
                    assertTrue((item.parent as ViewGroup).performClick())
                }
                val viewer = inst.waitForMonitorWithTimeout(monitor, 10000) as ImageViewerActivity
                try {
                    inst.waitForIdleSync()
                    val name = viewer.intent.getStringExtra(ReplyCardExport.EXTRA_CARD)
                    val file = requireNotNull(ReplyCardFiles.resolve(viewer.cacheDir, name))
                    val uri = FileProvider.getUriForFile(viewer, viewer.packageName + ".FileProvider", file)
                    val chooser = ReplyCardExport.chooser(viewer, uri)
                    assertEquals(Intent.ACTION_CHOOSER, chooser.action)
                    val send = requireNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
                    assertEquals("image/png", send.type)
                    assertEquals(uri, send.clipData!!.getItemAt(0).uri)
                    assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                    assertEquals(0, send.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    inst.runOnMainSync {
                        val bar = viewer.findViewById<View>(R.id.image_actions)
                        assertTrue(viewer.findViewById<View>(R.id.btn_download).isShown)
                        assertTrue(viewer.findViewById<View>(R.id.btn_share).isShown)
                        assertFalse(viewer.findViewById<View>(R.id.text_page).isShown)
                        assertTrue(viewer.findViewById<View>(R.id.viewPager).bottom <= bar.top)
                        viewer.findViewById<View>(R.id.top).performClick()
                        assertTrue(viewer.isFinishing)
                    }
                    inst.waitForIdleSync()
                    assertTrue(file.exists())
                    file.delete()
                } finally {
                    inst.runOnMainSync { if (!viewer.isFinishing) viewer.finish() }
                }
            }
        } finally {
            inst.removeMonitor(monitor)
            if (original == null) prefs.edit().remove(key).apply()
            else prefs.edit().putBoolean(key, original).apply()
        }
    }
}
