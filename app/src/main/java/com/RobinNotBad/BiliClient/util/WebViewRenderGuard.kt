package com.RobinNotBad.BiliClient.util

import android.content.Context
import android.os.Build
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import androidx.annotation.RequiresApi

/**
 * WebView 渲染进程终止的统一处置（反馈 #522）。
 *
 * 调用方必须在自己 `WebViewClient.onRenderProcessGone` 里调用 [handle] 并 **return true**：
 * 返回 false（或不重写）时，渲染进程崩溃会让应用崩溃、渲染进程被系统回收会让系统停止应用。
 *
 * 本类只负责记诊断与销毁失效实例；页面如何降级（提示 / 重试 / 改走系统浏览器）由调用方决定。
 */
object WebViewRenderGuard {
    private const val PREFS = "webview_diag"
    private const val KEY_COUNT = "renderer_gone_count"
    private const val KEY_LAST_CRASH = "renderer_gone_did_crash"
    private const val KEY_LAST_OWNER = "renderer_gone_owner"
    private const val KEY_LAST_AT = "renderer_gone_at"

    /**
     * 记录渲染进程终止并销毁失效的 WebView。
     *
     * 调用返回后，调用方必须把自己的 WebView 字段置空并展示兜底页，不能再使用这个实例。
     */
    @RequiresApi(Build.VERSION_CODES.O)
    fun handle(owner: String, webView: WebView, detail: RenderProcessGoneDetail?) {
        val didCrash = detail?.didCrash() == true
        val priority = detail?.rendererPriorityAtExit()?.toString() ?: "(null)"
        val url = WebViewCompatPolicy.sanitizeUrlForLog(runCatching { webView.url }.getOrNull())
        Logu.w(
            "WebViewGuard",
            owner + " 渲染进程终止 didCrash=" + didCrash +
                " priority=" + priority +
                " url=" + url
        )
        record(webView.context, owner, didCrash)
        release(webView)
    }

    /** 失效的 WebView 不可复用：从视图树移除并销毁；任何一步失败都不允许再抛出去。 */
    fun release(webView: WebView) {
        runCatching {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.destroy()
        }
    }

    private fun record(context: Context, owner: String, didCrash: Boolean) {
        runCatching {
            val app = context.applicationContext ?: context
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.edit()
                .putInt(KEY_COUNT, prefs.getInt(KEY_COUNT, 0) + 1)
                .putBoolean(KEY_LAST_CRASH, didCrash)
                .putString(KEY_LAST_OWNER, owner)
                .putLong(KEY_LAST_AT, System.currentTimeMillis())
                .apply()
        }
    }
}
