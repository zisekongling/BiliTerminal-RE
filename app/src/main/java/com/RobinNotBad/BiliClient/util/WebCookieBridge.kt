package com.RobinNotBad.BiliClient.util

import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebView

/**
 * 把 App 网络层的登录 Cookie 灌进 WebView 的 CookieManager（反馈 #482）。
 *
 * <h3>为什么需要这个桥</h3>
 * App 的所有请求走 OkHttp，Cookie 是 [NetWorkUtil] 往全局请求头里塞的（值来自存档）；
 * WebView 用的是系统 [CookieManager] 的另一套存储，**两者互不相通**。所以私有侧的玩具页
 * 即使 App 已登录，H5 也一律按未登录处理——「明明登录了还要我登录」就是这个成因。
 *
 * <h3>调用时机</h3>
 * 必须在 **WebView 加载该 URL 之前** 调用（例如 `applyTo(webView, url)` 之后紧接着
 * `webView.loadUrl(url)`）。已经发出去的请求不会因为后补的 Cookie 重新带凭证；刷新一次页面
 * 才会带上。
 *
 * <h3>分层</h3>
 * 核心 [apply] 只做「该不该灌、灌给哪些域、灌哪几条」的决定，真正的落库动作由调用方以
 * `sink` 传进来（[CookieManager.setCookie] 的适配），于是核心逻辑不依赖 Android 也能测；
 * Android 侧用便利方法 [applyTo]。
 *
 * 注意：本类**不打印任何 Cookie 内容**（凭证不进日志，口径见 docs/agents/security.md）。
 */
object WebCookieBridge {

    /** 支持范围的下限（minSdk 19）。更老的系统上 WebView 的 Cookie 行为没有可验证的口径。 */
    private const val MIN_SDK = 19

    /** `flush()` 是 API 21 才有的接口。 */
    private const val SDK_LOLLIPOP = 21

    /** 日志 tag（与既有玩具入口日志同一条线，方便 `adb logcat -s toy` 一次抓全）。 */
    private const val TAG = "toy"

    /**
     * 核心：把 [cookies] 按域灌出去。
     *
     * 白名单口径（哪些主机该灌、灌给哪两条域）全在 [WebCookiePolicy]；这里只做三件事：
     * 1. 从 [url] 取 host，判定这次要不要注入（未登录 / 站外页一律不灌）；
     * 2. 清洗 Cookie 串，逐条加上 `Domain` / `Path` 属性——**不带 `Domain` 时 CookieManager
     *    只会把 Cookie 记在 URL 的精确主机上**，`www.` / `api.` 这些子域就读不到，等于白灌；
     * 3. 每个域 × 每条 Cookie 调一次 [sink]，把 `(cookieUrl, cookie)` 交给调用方的 setCookie 适配。
     *
     * 两个白名单族**都灌**：玩具页跑在 `bilitoy` 域上，页面自己要调 `bilibili` 域的接口，
     * 两边的 Cookie 都得在 CookieManager 里，否则页面能开、接口仍判未登录。
     *
     * @param cookies 存档里的原始 Cookie 串（[NetWorkUtil.getCachedCookies] 的返回值）
     * @param url 即将加载的页面 URL；只取它的 host 做判定
     * @param sdkInt `Build.VERSION.SDK_INT`（由调用方读一次传进来，避免多处判断分叉）
     * @param sink 落库动作：`(cookieUrl, cookie)`，Android 侧就是
     *             `{ u, c -> CookieManager.getInstance().setCookie(u, c) }`
     * @return 实际灌出去的条数（0 = 没灌；调用方可据此打日志，**别打内容**）
     */
    @JvmStatic
    fun apply(
        cookies: String?,
        url: String?,
        sdkInt: Int,
        sink: (cookieUrl: String, cookie: String) -> Unit
    ): Int {
        if (sdkInt < MIN_SDK) return 0
        val host = hostOf(url) ?: return 0
        if (!WebCookiePolicy.shouldInject(cookies, host)) return 0
        val list = WebCookiePolicy.cookieList(cookies)
        if (list.isEmpty()) return 0
        var count = 0
        for (domain in WebCookiePolicy.injectableDomains()) {
            // cookieUrl 只用来告诉 CookieManager「这条 Cookie 属于哪个站点」，
            // 真正的域范围由下面拼进 cookie 串的 Domain 属性决定。
            val cookieUrl = "https://" + domain.trimStart('.') + "/"
            for (one in list) {
                sink(cookieUrl, one + "; Domain=" + domain + "; Path=/")
                count++
            }
        }
        return count
    }

    /**
     * Android 侧便利方法：把 App 的登录 Cookie 灌进 [webView] 的 CookieManager。
     *
     * **必须在 `webView.loadUrl(url)` 之前调用**（见类注释）。
     *
     * `flush()` 是 API 21 起的接口，minSdk 19 上必须判版本再调：4.4 不调也能对本次加载生效，
     * 只是不落盘。整段包了 try/catch——注入失败不该把页面搞崩，最多是照旧按未登录处理。
     */
    @JvmStatic
    fun applyTo(webView: WebView, url: String) {
        val sdkInt = Build.VERSION.SDK_INT
        try {
            val manager = CookieManager.getInstance()
            manager.setAcceptCookie(true)
            if (sdkInt >= SDK_LOLLIPOP) {
                // 玩具页在 bilitoy 域上、接口在 bilibili 域上，是跨站请求：第三方 Cookie 必须收
                manager.setAcceptThirdPartyCookies(webView, true)
            }
            val count = apply(NetWorkUtil.getCachedCookies(), url, sdkInt) { cookieUrl, cookie ->
                manager.setCookie(cookieUrl, cookie)
            }
            if (sdkInt >= SDK_LOLLIPOP) manager.flush()
            Logu.d(TAG, "WebView Cookie 注入：" + count + " 条，host=" + (hostOf(url) ?: "(无host)"))
        } catch (e: Throwable) {
            Logu.w(TAG, "WebView Cookie 注入失败：" + e.message)
        }
    }

    /**
     * 从 URL 里取主机名（含端口，交给 [CookieDomainPolicy.normalizeHost] 去规范化）。
     *
     * 不用 `java.net.URI`：它遇到空格、中文或反斜杠会直接抛异常，玩具链接来自网页复制，
     * 不该因为一个字符就整段跳过注入。这里只做「剥 scheme → 切 path/query/fragment → 去
     * userinfo」三步，合法性由 [CookieDomainPolicy.normalizeHost] 兜底（含端口、大小写、
     * 前后导点、`host@evil.com` 之类的伪装）。
     */
    private fun hostOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        var rest = url.trim()
        val schemeEnd = rest.indexOf("://")
        if (schemeEnd >= 0) rest = rest.substring(schemeEnd + 3)
        val cut = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        if (cut >= 0) rest = rest.substring(0, cut)
        val at = rest.lastIndexOf('@')
        if (at >= 0) rest = rest.substring(at + 1)
        return rest.ifEmpty { null }
    }
}
