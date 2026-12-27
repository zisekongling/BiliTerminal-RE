package com.RobinNotBad.BiliClient.uitest

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.platform.view.inspector.WindowInspectorCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.AudioPlayerActivity
import com.RobinNotBad.BiliClient.player.audio.AudioPlaybackSnapshot
import com.RobinNotBad.BiliClient.player.audio.AudioTrack
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test

/** 从服务快照驱动真实听歌页并点开工具箱；不启动取流，不需要账号，也不执行任何远程动作。 */
class AudioFavoriteIdentityDeviceTest {
    @Test fun 同号旧收藏音频和普通视频显示不同操作() {
        val inst = InstrumentationRegistry.getInstrumentation()
        require(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        check(AudioPlayerService.instance() == null)
        @Suppress("UNCHECKED_CAST")
        val state = AudioPlayerService::class.java.getDeclaredField("_snapshot").run {
            isAccessible = true
            get(null) as MutableStateFlow<AudioPlaybackSnapshot>
        }
        val old = state.value
        try {
            for (au in listOf(true, false)) {
                val track = AudioTrack(aid = 4242L, audioSid = if (au) 4242L else 0L, title = "离线测试")
                state.value = AudioPlaybackSnapshot(active = true, track = track)
                ActivityScenario.launch(AudioPlayerActivity::class.java).use { scene ->
                    val deadline = SystemClock.uptimeMillis() + 8000
                    var opened = false
                    while (!opened && SystemClock.uptimeMillis() < deadline) {
                        scene.onActivity { activity ->
                            val like = activity.findViewById<View>(R.id.audio_btn_like) ?: return@onActivity
                            val more = activity.findViewById<View>(R.id.audio_btn_more) ?: return@onActivity
                            if (!more.isShown) return@onActivity
                            assertEquals(if (au) 0.45f else 1f, like.alpha, 0.01f)
                            opened = more.performClick()
                        }
                        if (!opened) SystemClock.sleep(60)
                    }
                    assertTrue("真实工具箱已打开", opened)
                    val ctx = inst.targetContext
                    val texts = linkedSetOf<String>()
                    val bottom = ctx.getString(R.string.audio_tool_stop_service)
                    val tools = ctx.getString(R.string.audio_tools_title)
                    inst.waitForIdleSync()
                    // 只检查当前进程实际弹出的窗口，不把模拟器的系统弹窗误当成听歌工具箱。
                    inst.runOnMainSync {
                        fun visit(view: View, labels: MutableSet<String>) {
                            if (view is TextView) labels.add(view.text.toString())
                            if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i), labels)
                        }
                        WindowInspectorCompat.getGlobalWindowViews().forEach { root ->
                            val labels = linkedSetOf<String>()
                            visit(root, labels)
                            if (tools in labels && bottom in labels) texts.addAll(labels)
                        }
                    }
                    assertTrue("菜单首尾均可读到：$texts", tools in texts && bottom in texts)
                    assertEquals(!au, ctx.getString(R.string.audio_tool_favorite) in texts)
                    assertEquals(!au, ctx.getString(R.string.audio_tool_download_audio) in texts)
                }
            }
        } finally { state.value = old }
    }
}
