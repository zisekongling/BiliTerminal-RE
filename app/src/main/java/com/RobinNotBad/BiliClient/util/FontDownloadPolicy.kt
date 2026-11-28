package com.RobinNotBad.BiliClient.util

/**
 * 字体链接下载的纯逻辑层：只管「这条链接能不能下」「进度算到百分之几」「是不是超了大小上限」。
 *
 * 拆出来的理由与 FontStyle.rejectReason 同一套：真实网络与文件系统在单测里跑不动，
 * 但「http 一律拒、超长拒、空链接拒」这些边界必须被钉住，
 * 否则以后改一行判断就可能让 http 链接悄悄放行。
 *
 * 用户口径（反馈 #272，26.11.28 拍板）：只接受 https 直链，http 直接拒绝并提示；
 * 下载过程要有百分比进度。
 */
object FontDownloadPolicy {

    /**
     * 下载上限，与 FontStyle.MAX_BYTES 对齐。
     *
     * 两处都写 32MB 是有意的：这里管「下到一半就停」，FontStyle 管「装的时候再核一次」。
     * 手表存储紧张，超限的字体本来就装不进去，别白下。
     */
    const val MAX_BYTES = 32L * 1024 * 1024

    /** 链接长度上限。超过基本是把整段 HTML 或聊天记录粘进来了，早拒早提示。 */
    const val MAX_URL_LENGTH = 2048

    /** 链接被拒的原因；返回 null 表示通过。 */
    enum class Reject {
        /** 空字符串或只有空白。 */
        EMPTY,

        /** 超过 MAX_URL_LENGTH。 */
        TOO_LONG,

        /** 不是 https（含 http、ftp、裸域名、file:// 等）。 */
        NOT_HTTPS,

        /** 是 https 但后面没东西，例如只有 https://。 */
        NO_HOST
    }

    /**
     * 校验用户填的链接。
     *
     * 只做语法层判断：不联网、不查 DNS、不判文件类型——离线也能给出确定结论。
     * 真正能不能下（404、证书、超时）由 FontDownloader 负责。
     */
    @JvmStatic
    fun check(raw: String?): Reject? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return Reject.EMPTY
        if (text.length > MAX_URL_LENGTH) return Reject.TOO_LONG
        // 大小写不敏感：从别处复制来的链接可能写成 HTTPS://
        if (!text.regionMatches(0, "https://", 0, 8, ignoreCase = true)) return Reject.NOT_HTTPS
        val rest = text.substring(8)
        val host = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (host.isEmpty() || host == ":") return Reject.NO_HOST
        return null
    }

    /**
     * 进度百分比。
     *
     * @return 0..100；total 未知（服务器没给 Content-Length，OkHttp 返回 -1）时返回 -1，
     *         界面据此只显示「正在下载…」而不显示一个假的百分比。
     */
    @JvmStatic
    fun percent(read: Long, total: Long): Int {
        if (total <= 0L) return -1
        if (read <= 0L) return 0
        if (read >= total) return 100
        return (read * 100 / total).toInt()
    }

    /** 已收到 bytes 字节时是否已经越过上限。写盘循环每轮问一次，越界立刻停。 */
    @JvmStatic
    fun exceedsLimit(bytes: Long): Boolean = bytes > MAX_BYTES
}
