package com.RobinNotBad.BiliClient.util

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 字体文件下载器（反馈 #272：Galaxy Watch 这类没有 DocumentsUI 的手表，
 * 系统选择器根本弹不出来，用链接把字体送进来才是可行路径）。
 *
 * ## 为什么不用全局客户端
 * NetWorkUtil.getOkHttpInstance 是给 B 站接口用的：关了自动重定向 + 手写拦截器
 * 只跟随落在 B 站域名白名单内的 3xx。而字体站几乎都会 302 到 CDN
 * （githubusercontent / jsdelivr / 各家对象存储），拿那个客户端只会得到一个裸 3xx，下载必失败。
 * 所以这里自建一个：正常跟随重定向，但每一跳都要求 https。
 *
 * 跟随重定向发生在 OkHttp 内部的 RetryAndFollowUpInterceptor 里，应用层拦截器只看得到
 * 第一次请求，只有网络层拦截器是逐跳生效的——这是「只收 https」在跳转后仍然成立的唯一办法。
 *
 * ## 边界
 * - 只下 FontDownloadPolicy.MAX_BYTES 以内的文件：先看 Content-Length，边下边数，越界立刻停；
 * - 下到调用方给的临时文件，装不装由调用方决定（本类不碰字体目录）；
 * - 必须子线程调用（整段下载是阻塞的）。
 */
object FontDownloader {

    /** 失败原因；返回 null 表示下载成功。 */
    enum class Fail {
        /** 用户点了取消（点空白 / 返回键）。 */
        CANCELED,

        /** 服务器返回非 2xx。 */
        SERVER,

        /** 连接中断、超时、证书问题、链接语法错等。 */
        NETWORK,

        /** 收到 0 字节（常见于把网页地址当直链）。 */
        EMPTY,

        /** 超过 FontDownloadPolicy.MAX_BYTES。 */
        TOO_LARGE
    }

    /**
     * 下载专用客户端。
     *
     * 用 lazy 与解析字体时同一个理由：只有真正用过链接下载的用户才付这份内存。
     * 超时比全局客户端宽松（手表网络慢），且有意不设 callTimeout：整段下载可能几分钟。
     */
    private val client: OkHttpClient by lazy {
        NetWorkUtil.setOkHttpSsl(OkHttpClient.Builder())
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                if (!chain.request().url().isHttps) {
                    throw IOException("拒绝非 https 跳转：" + chain.request().url())
                }
                chain.proceed(chain.request())
            }
            .build()
    }

    /**
     * 把 url 下载到 dest。
     *
     * @param onProgress 进度回调，参数是 FontDownloadPolicy.percent 的结果（-1 = 总长未知）。
     *                   在下载线程回调，调用方自己切主线程。
     * @param isCanceled 每读一块前问一次；返回 true 立刻停手，半截文件会被删掉。
     * @return null 表示成功（dest 已完整落盘）；否则是失败原因。
     */
    @JvmStatic
    fun download(
        url: String,
        dest: File,
        onProgress: (Int) -> Unit,
        isCanceled: () -> Boolean
    ): Fail? {
        dest.parentFile?.mkdirs()
        val fail: Fail? = try {
            val request = Request.Builder()
                .url(url)
                // 部分字体站（尤其 GitHub 的 raw）对空 UA 直接 403
                .header("User-Agent", "ReBiliClient")
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body()
                when {
                    !response.isSuccessful -> Fail.SERVER
                    body == null -> Fail.EMPTY
                    body.contentLength() > FontDownloadPolicy.MAX_BYTES -> Fail.TOO_LARGE
                    else -> copyBody(body, dest, onProgress, isCanceled)
                }
            }
        } catch (e: Throwable) {
            // 链接语法错（IllegalArgumentException）、TLS、DNS、断流都落这里：
            // 对用户来说都是「下不下来」，没必要区分
            Fail.NETWORK
        }
        if (fail != null) dest.delete()
        return fail
    }

    /** 流式拷贝；任何提前返回的失败分支都让调用方把 dest 删掉。 */
    private fun copyBody(
        body: ResponseBody,
        dest: File,
        onProgress: (Int) -> Unit,
        isCanceled: () -> Boolean
    ): Fail? {
        val total = body.contentLength()
        var lastPercent = -2
        var written = 0L
        try {
            body.byteStream().use { input ->
                dest.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (isCanceled()) return Fail.CANCELED
                        val read = input.read(buffer)
                        if (read < 0) break
                        written += read
                        if (FontDownloadPolicy.exceedsLimit(written)) return Fail.TOO_LARGE
                        output.write(buffer, 0, read)
                        val percent = FontDownloadPolicy.percent(written, total)
                        // 只在百分比变化时回调：手表上每 64KB 刷一次文字没必要
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                    output.flush()
                }
            }
        } catch (e: IOException) {
            return Fail.NETWORK
        }
        return if (written <= 0L) Fail.EMPTY else null
    }
}
