package com.RobinNotBad.BiliClient.activity.settings.login

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.SplashActivity
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.util.AccountManager
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SpecialLoginParser
import com.RobinNotBad.BiliClient.util.WebViewRenderGuard

/**
 * 整页 WebView 打开 B 站官方登录页，登录成功后从 Cookie 提取凭证导入账号。
 *
 * 复用 `activity_captcha_webview` 布局（顶部缩放三键 + 运行期动态挂载 WebView 的容器），
 * 避免部分系统/特权进程在 inflate 阶段因 `<WebView>` 崩溃。
 */
class BrowserLoginActivity : BaseActivity() {

    companion object {
        private const val LOGIN_URL = "https://passport.bilibili.com/login"
        private const val COOKIE_DOMAIN_URL = "https://www.bilibili.com"
        private const val ZOOM_STEP = 25
        private const val ZOOM_MIN = 50
        private const val ZOOM_MAX = 300
        private const val ZOOM_DEFAULT = 100
    }

    private var webView: WebView? = null
    private var currentZoom = ZOOM_DEFAULT
    private var loginHandled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 与 CaptchaWebViewActivity 保持一致：先探针检测 WebView 是否可用，不可用直接提示并退出
        if (!isWebViewAvailable()) {
            MsgUtil.showMsgLong(getString(R.string.browser_login_unavailable))
            finish()
            return
        }

        setContentView(R.layout.activity_captcha_webview)
        setPageName(getString(R.string.browser_login_page_name))

        initZoomControls()
        initWebView()
    }

    private fun isWebViewAvailable(): Boolean = try {
        WebView(this).destroy()
        true
    } catch (t: Throwable) {
        Logu.w("BrowserLogin", "WebView 不可用：${t.javaClass.simpleName}: ${t.message}")
        false
    }

    private fun initZoomControls() {
        val btnZoomIn = findViewById<Button>(R.id.btnZoomIn)
        val btnZoomOut = findViewById<Button>(R.id.btnZoomOut)
        val btnZoomReset = findViewById<Button>(R.id.btnZoomReset)

        btnZoomIn.setOnClickListener { zoomIn() }
        btnZoomOut.setOnClickListener { zoomOut() }
        btnZoomReset.setOnClickListener { resetZoom() }
        CaptchaWebViewActivity.adaptZoomToolbarForRound(this)
    }

    private fun zoomIn() {
        if (currentZoom >= ZOOM_MAX) return
        currentZoom += ZOOM_STEP
        applyZoom()
    }

    private fun zoomOut() {
        if (currentZoom <= ZOOM_MIN) return
        currentZoom -= ZOOM_STEP
        applyZoom()
    }

    private fun resetZoom() {
        currentZoom = ZOOM_DEFAULT
        applyZoom()
    }

    private fun applyZoom() {
        webView?.evaluateJavascript(
            "(function(){var m=document.querySelector('meta[name=\"viewport\"]');if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}m.setAttribute('content','width=device-width, initial-scale=${currentZoom / 100.0}, maximum-scale=${ZOOM_MAX / 100.0}, user-scalable=yes');})();",
            null
        )
    }

    @Suppress("SetJavaScriptEnabled")
    private fun initWebView() {
        val container = findViewById<ViewGroup>(R.id.webViewContainer)
        val created = try {
            WebView(this)
        } catch (t: Throwable) {
            Logu.e("BrowserLogin", "WebView 创建失败", t)
            MsgUtil.showMsgLong(getString(R.string.browser_login_unavailable))
            finish()
            return
        }
        created.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        container.addView(created)
        webView = created

        val settings = created.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // 关闭本地文件与内容访问，降低网页登录页的本地攻击面
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.allowUniversalAccessFromFileURLs = false
        settings.allowFileAccessFromFileURLs = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.userAgentString =
            "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36"

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cookieManager.setAcceptThirdPartyCookies(created, true)
        }

        created.webViewClient = LoginWebViewClient()

        // 打开前必须先清掉上一次残留的 WebView Cookie，避免一打开就自动登录成功
        clearWebViewCookies {
            runOnUiThread {
                if (!isFinishing && webView != null) {
                    created.loadUrl(LOGIN_URL)
                }
            }
        }
    }

    private fun clearWebViewCookies(onCleared: (() -> Unit)? = null) {
        val cookieManager = CookieManager.getInstance()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cookieManager.removeAllCookies {
                cookieManager.flush()
                onCleared?.invoke()
            }
        } else {
            @Suppress("DEPRECATION")
            cookieManager.removeAllCookie()
            onCleared?.invoke()
        }
    }

    private fun tryCompleteLogin() {
        if (loginHandled) return
        val cookieString = CookieManager.getInstance().getCookie(COOKIE_DOMAIN_URL) ?: return
        val parsed = SpecialLoginParser.parse(cookieString)
        if (parsed !is SpecialLoginParser.Result.Success) return

        loginHandled = true
        val applied = AccountManager.applyCredentials(
            parsed.mid,
            parsed.name,
            parsed.cookies,
            "",
            null,
            parsed.avatar,
            null
        )
        if (!applied) {
            loginHandled = false
            return
        }

        // 凭证已写入账号体系，收尾清理 WebView Cookie 防止下次复用
        clearWebViewCookies()
        MsgUtil.showMsgLong(getString(R.string.browser_login_success))
        startActivity(Intent(this, SplashActivity::class.java))
        finish()
    }

    private inner class LoginWebViewClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val scheme = request?.url?.scheme?.lowercase() ?: return false
            // 仅允许 WebView 加载 http(s) 网页，拦截自定义 scheme 避免跳出应用
            return scheme != "https" && scheme != "http"
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            tryCompleteLogin()
        }

        /**
         * 反馈 #522：Android 8.0+ 渲染进程被系统回收或 native 崩溃时，不处理会直接把
         * 整个应用停掉。这里销毁失效实例、提示不可用并结束页面，让用户改用扫码/密码登录。
         */
        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            if (view != null) {
                WebViewRenderGuard.handle("BrowserLogin", view, detail)
                if (this@BrowserLoginActivity.webView === view) {
                    this@BrowserLoginActivity.webView = null
                }
            }
            if (!isFinishing && !isDestroyed) {
                MsgUtil.showMsgLong(getString(R.string.browser_login_unavailable))
                finish()
            }
            return true
        }
    }

    override fun onDestroy() {
        webView?.let {
            it.stopLoading()
            it.destroy()
            webView = null
        }
        super.onDestroy()
    }
}
