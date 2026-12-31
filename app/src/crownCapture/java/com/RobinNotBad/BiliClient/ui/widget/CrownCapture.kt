package com.RobinNotBad.BiliClient.ui.widget

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.util.CrownCaptureStore
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import kotlin.concurrent.thread

/** 只有浮钮开关落盘。即使上次采集中途退出，也不会在下次启动时自动记录。 */
internal class CrownCapturePreference {
    val enabled: Boolean
        get() = SharedPreferencesUtil.getBoolean(SettingsKeys.CROWN_CAPTURE_ENABLED, true)
    private var dismissed = false
    val visible: Boolean get() = !dismissed && enabled

    fun close() {
        SharedPreferencesUtil.putBoolean(SettingsKeys.CROWN_CAPTURE_ENABLED, false)
    }

    fun show() { dismissed = false }
    fun saved() { dismissed = true }
}

/** 采集会话跟进程，浮钮和滚动监听只跟当前窗口。主线程收事件，文件线程不持有 Activity。 */
internal object CrownCapture {
    const val AVAILABLE = true
    val title get() = R.string.crown_capture_title
    val description get() = R.string.crown_capture_desc
    private val main = Handler(Looper.getMainLooper())
    private val position = CrownCapturePanel.Position()
    private var host: Activity? = null
    private var panel: CrownCapturePanel? = null
    private var page = ""
    private val preference = CrownCapturePreference()
    private var pendingMessage: String? = null
    private var pendingPermission: Boolean? = null
    private val observers = mutableMapOf<View, CrownScrollObserver>()

    private class Session(free: Boolean) {
        val start = SystemClock.uptimeMillis()
        val wall = System.currentTimeMillis()
        val log = CrownCaptureLog(start, wall)
        val stream = if (free) CrownScrollStream(start, wall) else null
    }

    private var active: Session? = null
    private var retry: Session? = null
    private var saving = false

    fun resume(activity: Activity) {
        // 跳转壳、启动页和伪装页没有表冠分发入口，不往上面挂浮钮。
        if (activity !is BaseActivity && activity !is PlayerActivity) return
        if (activity.isFinishing || activity.isDestroyed) return
        if (!preference.enabled) {
            disable()
            return
        }
        host?.let { pause(it) }
        host = activity
        page = activity.componentName.shortClassName.substringAfterLast('.')
        pendingMessage?.let { pendingMessage = null; MsgUtil.toastLong(it) }
        val request = pendingPermission
        if (request != null) {
            pendingPermission = null
            if (!needsPermission(activity)) {
                begin(request)
                return
            }
            notifyUser(activity.getString(R.string.crown_capture_permission))
        }
        render()
        observe(activity.window.decorView, page)
    }

    fun pause(activity: Activity) {
        if (host !== activity) return
        unmount()
        detachObservers()
        host = null
    }

    fun background() {
        val session = active ?: return
        if (session.stream != null) finishFree(CrownScrollStream.End.BACKGROUND)
        else cancelGuide()
    }

    /** 设置行已先写入存档。停用时立即放行输入，正在写的文件仍由原线程收尾。 */
    fun applySetting(activity: Activity, enabled: Boolean) {
        if (enabled) {
            preference.show()
            resume(activity)
        } else {
            disable()
        }
    }

    private fun disable() {
        pendingMessage = null
        pendingPermission = null
        retry = null
        host?.let { pause(it) }
        if (active?.stream != null) finishFree(CrownScrollStream.End.MANUAL)
        else active = null
    }

    private fun close() {
        val settings = host as? SettingGroupActivity
        preference.close()
        disable()
        settings?.refreshSwitch(SettingsKeys.CROWN_CAPTURE_ENABLED)
    }

    private fun unmount() {
        main.removeCallbacks(tick)
        panel?.let { (it.parent as? ViewGroup)?.removeView(it) }
        panel = null
    }

    private fun render() {
        unmount()
        val activity = host ?: return
        if (!preference.visible) return
        val root = activity.window.decorView as? ViewGroup ?: return
        val view = CrownCapturePanel(activity, position)
        panel = view
        when {
            saving -> view.button(R.string.crown_capture_saving, {}, null, null)
            retry != null -> view.button(R.string.crown_capture_retry, { begin(false) }, null, ::close)
            active?.stream != null -> view.button(R.string.crown_capture_free, ::freeHint,
                { finishFree(CrownScrollStream.End.MANUAL) }, null)
            active != null -> view.guide(::cancelGuide)
            else -> view.button(R.string.crown_capture_open, { begin(false) }, { begin(true) }, ::close)
        }
        root.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        if (active != null && active?.stream == null) tick.run()
    }

    private fun needsPermission(activity: Activity) = Build.VERSION.SDK_INT in 23..28 &&
        activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

    private fun begin(free: Boolean) {
        val activity = host ?: return
        if (!preference.visible || active != null || saving || pendingPermission != null) return
        if (Build.VERSION.SDK_INT in 23..28 && needsPermission(activity)) {
            // 旧系统的权限页会暂停宿主；回到前台后再次核对授权再开始计时。
            pendingPermission = free
            try {
                activity.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 0x4c31)
            } catch (_: RuntimeException) {
                pendingPermission = null
                notifyUser(activity.getString(R.string.crown_capture_permission))
            }
            return
        }
        val app = activity.applicationContext
        retry?.let { saveGuide(app, it); return }
        val session = Session(free)
        active = session
        render()
        if (free) {
            observe(activity.window.decorView, page)
            freeHint()
            writeFree(app, session)
        }
    }

    private fun freeHint() {
        host?.let { notifyUser(it.getString(R.string.crown_capture_free_hint)) }
    }

    /** 引导模式拦截滚动；自由采集始终透传，包括边界上没有产生位移的滚动。 */
    fun onMotion(root: View, event: MotionEvent): Boolean {
        val session = active ?: return false
        if (host == null) return false
        val now = SystemClock.uptimeMillis()
        if (session.stream != null) {
            session.log.recordFree(event, now, if (observers.containsKey(root) && root !== host?.window?.decorView)
                "$page/dialog" else page, session.stream::offer)
            return false
        }
        session.log.record(event, now)
        return event.actionMasked == MotionEvent.ACTION_SCROLL || CrownCaptureLog.isAllowedSource(event.actionMasked, event.source)
    }

    private val tick = object : Runnable {
        override fun run() {
            val session = active ?: return
            val activity = host ?: return
            if (session.stream != null) return
            val elapsed = SystemClock.uptimeMillis() - session.start
            if (elapsed >= CrownCapturePlan.END_MS) {
                saveGuide(activity.applicationContext, session)
                return
            }
            val index = CrownCapturePlan.promptRound(elapsed)
            panel?.update(elapsed, index, session.log.count(index))
            main.postAtTime(this, session.start + (elapsed / 50 + 1) * 50)
        }
    }

    private fun cancelGuide() {
        val session = active ?: return
        if (session.stream != null) return
        active = null
        if (host == null) pendingMessage = com.RobinNotBad.BiliClient.BiliTerminal.context?.getString(R.string.crown_capture_stopped)
        render()
    }

    private fun saveGuide(app: Context, session: Session) {
        active = null
        retry = null
        saving = true
        render()
        thread(name = "CrownRounds") {
            val result = runCatching { CrownCaptureStore.save(app, session.wall, write = session.log::writeTo) }
            main.post {
                saving = false
                retry = if (result.isFailure && preference.enabled) session else null
                if (result.isSuccess) preference.saved()
                render()
                val name = result.getOrNull()
                notifyUser(if (name == null) app.getString(R.string.crown_capture_failed) else
                    app.getString(R.string.crown_capture_result, session.log.count(1), session.log.count(2), session.log.count(3)) +
                        "\n" + app.getString(R.string.crown_capture_saved, name))
            }
        }
    }

    fun dialogStarted(root: View) {
        if (active?.stream != null) observe(root, "$page/dialog")
    }
    fun dialogStopped(root: View) { observers.remove(root)?.stop() }

    private fun observe(root: View, name: String) {
        val stream = active?.stream ?: return
        if (host == null || observers.containsKey(root)) return
        val observer = CrownScrollObserver(root) { target, dx, dy, x, y ->
            stream.movement(SystemClock.uptimeMillis(), name, target, dx, dy, x, y)
        }
        observers[root] = observer
        observer.start()
    }

    private fun detachObservers() {
        observers.values.forEach { it.stop() }
        observers.clear()
    }

    private fun finishFree(reason: CrownScrollStream.End) {
        val stream = active?.stream ?: return
        detachObservers()
        active = null
        saving = true
        stream.finish(reason)
        render()
    }

    private fun writeFree(app: Context, session: Session) {
        val stream = checkNotNull(session.stream)
        thread(name = "CrownScroll") {
            var stats: CrownScrollStream.Result? = null
            val result = runCatching {
                CrownCaptureStore.save(app, session.wall, free = true) { writer ->
                    stats = stream.writeTo(writer, session.log.freeHeader())
                }
            }
            main.post {
                // 达到限额或磁盘异常时，写线程可能先于第二次长按结束。
                detachObservers()
                active = null
                saving = false
                if (result.isSuccess) preference.saved()
                render()
                val name = result.getOrNull()
                notifyUser(if (name == null) app.getString(R.string.crown_capture_interrupted) else buildString {
                    if (stats?.reason == CrownScrollStream.End.LIMIT) appendLine(app.getString(R.string.crown_capture_limit))
                    if ((stats?.dropped ?: 0) > 0) appendLine(app.getString(R.string.crown_capture_dropped))
                    append(app.getString(R.string.crown_capture_saved, name))
                })
            }
        }
    }

    private fun notifyUser(message: String) {
        if (host != null || !preference.enabled) MsgUtil.toastLong(message) else pendingMessage = message
    }
}
