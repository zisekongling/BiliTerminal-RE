package com.RobinNotBad.BiliClient.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.webkit.WebSettings
import android.webkit.WebView

/**
 * 采集 [WebViewCompatPolicy.Profile]（反馈 #522）。
 *
 * 所有系统查询都吞异常：判定失败不能反过来影响打开链接，最坏退回「按可用处理」。
 */
object WebViewDeviceProfile {
    fun collect(context: Context): WebViewCompatPolicy.Profile {
        val app = context.applicationContext ?: context

        val webViewPackage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { WebView.getCurrentWebViewPackage() }.getOrNull()
        } else {
            null
        }
        val missing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && webViewPackage == null
        val versionName = webViewPackage?.versionName.orEmpty()
        var chromeMajor = WebViewCompatPolicy.chromeMajorFromVersion(versionName)
        if (chromeMajor == 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !missing) {
            val userAgent = runCatching { WebSettings.getDefaultUserAgent(app) }.getOrNull()
            chromeMajor = WebViewCompatPolicy.chromeMajor(userAgent)
        }

        // Build.SUPPORTED_64_BIT_ABIS 是 API 21；minSdk 19 上旧设备一律按 32 位算
        val is64Bit = Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP &&
            Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()

        val lowRam = runCatching {
            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.isLowRamDevice == true
        }.getOrDefault(false)

        // 反馈 #1010：memoryClass 是 isLowRamDevice 之外的堆预算信号（1GB 手表通常 64~96）；
        // 采不到为 0，判定时跳过。
        val memoryClassMb = runCatching {
            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.memoryClass ?: 0
        }.getOrDefault(0)

        return WebViewCompatPolicy.Profile(
            sdkInt = Build.VERSION.SDK_INT,
            is64Bit = is64Bit,
            lowRam = lowRam,
            webViewPackageMissing = missing,
            chromeMajor = chromeMajor,
            webViewVersion = webViewPackage?.versionName.orEmpty(),
            memoryClassMb = memoryClassMb,
        )
    }

    /** 给日志 / 崩溃反馈用的一行设备画像，不含任何凭据。 */
    fun describe(profile: WebViewCompatPolicy.Profile): String =
        "sdk=" + profile.sdkInt +
            " 64bit=" + profile.is64Bit +
            " lowRam=" + profile.lowRam +
            " memoryClass=" + profile.memoryClassMb +
            " webViewMissing=" + profile.webViewPackageMissing +
            " chrome=" + profile.chromeMajor +
            " webViewVersion=" + profile.webViewVersion.ifEmpty { "(未知)" }
}
