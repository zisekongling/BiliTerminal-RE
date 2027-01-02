package com.RobinNotBad.BiliClient.util

/**
 * WebView 兼容性判定（反馈 #522）。
 *
 * 纯逻辑、不依赖 Android 框架，便于 JVM 单测；设备信息由 [WebViewDeviceProfile] 采集。
 *
 * 背景：Android 8.0+ 的 WebView 默认把页面放在独立渲染进程里。渲染进程崩溃或被系统
 * 回收时，宿主 WebViewClient 如果没实现 `onRenderProcessGone` 并返回 true，应用会被
 * 系统停止（用户看到「应用已停止运行」，没有 Java 堆栈，也没有崩溃报告）。
 * 低端 32 位旧设备（典型：Android 8.1 + 老 WebView 内核）跑重 H5 页面最容易命中，
 * 所以内置 WebView 页面在进入前先判一次风险，命中就优先交给系统浏览器。
 */
object WebViewCompatPolicy {
    /** 漫画页已经在用的老设备 WebView 内核基线（Chrome 83）。 */
    const val MIN_CHROME_MAJOR = 83

    private val CHROME_MAJOR = Regex("Chrome/(\\d+)")
    private val VERSION_MAJOR = Regex("^(\\d+)\\.")

    /** 设备侧采集到的判定输入。 */
    data class Profile(
        val sdkInt: Int,
        val is64Bit: Boolean,
        val lowRam: Boolean,
        val webViewPackageMissing: Boolean,
        val chromeMajor: Int,
        val webViewVersion: String = "",
    )

    /** 从 WebView 默认 UA 里取 Chrome 主版本；取不到返回 0。 */
    fun chromeMajor(userAgent: String?): Int {
        if (userAgent.isNullOrBlank()) return 0
        val match = CHROME_MAJOR.find(userAgent) ?: return 0
        return match.groupValues[1].toIntOrNull() ?: 0
    }

    /** 从 WebView 包 `versionName`（如 `120.0.6099.230`）取主版本；取不到返回 0。 */
    fun chromeMajorFromVersion(versionName: String?): Int {
        if (versionName.isNullOrBlank()) return 0
        val match = VERSION_MAJOR.find(versionName.trim()) ?: return 0
        return match.groupValues[1].toIntOrNull() ?: 0
    }

    /**
     * 日志脱敏：仅保留 URL 的 `scheme://host/path`（剥离 query 与 fragment），
     * 避免登录页/验证码页中的 token、ticket、challenge 等敏感参数写入日志。
     */
    fun sanitizeUrlForLog(rawUrl: String?): String {
        if (rawUrl.isNullOrBlank()) return "(null)"
        val end = rawUrl.indexOfAny(charArrayOf('?', '#'))
        return if (end >= 0) rawUrl.substring(0, end) else rawUrl
    }

    /**
     * 是否应优先用系统浏览器打开内置 WebView 页面。
     *
     * 命中任意一条即判风险：
     * 1. API 26+ 拿不到 WebView 实现（没有可用的 WebView 包）；
     * 2. 系统低于 Android 8.0（没有 onRenderProcessGone 兜底，内核普遍也旧）；
     * 3. 已确认 Chrome 内核低于 83 基线；
     * 4. 32 位且系统不高于 Android 8.1（本反馈设备所在区间：老内核 + 32 位地址空间 + 低内存压力）；
     * 5. 低内存（Android Go）且 32 位。
     */
    fun shouldPreferExternalBrowser(profile: Profile): Boolean {
        if (profile.webViewPackageMissing) return true
        if (profile.sdkInt < 26) return true
        if (profile.chromeMajor in 1 until MIN_CHROME_MAJOR) return true
        if (profile.sdkInt <= 27 && !profile.is64Bit) return true
        if (profile.lowRam && !profile.is64Bit) return true
        return false
    }
}
