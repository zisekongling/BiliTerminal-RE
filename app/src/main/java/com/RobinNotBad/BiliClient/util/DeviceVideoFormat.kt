package com.RobinNotBad.BiliClient.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 「本机视频」页（反馈 #485）用到的纯格式化逻辑。
 *
 * 单独抽出来是为了能用 JVM 单测卡住三件事：时长格式、标题去扩展名、时间格式——
 * 它们都出现在列表行的次要信息里，真机上看一眼只能判断「像不像」，边界（0 秒、单秒、
 * 超过一小时、没有扩展名的文件）只能靠断言。
 */
object DeviceVideoFormat {

    /**
     * 时长：毫秒 → m:ss 或 h:mm:ss。
     *
     * 未知时长（MediaStore 里没有 DURATION，读出来是 0）返回空串，由调用方换成「未知」，
     * 而不是显示一个 0:00 骗人。
     */
    fun duration(millis: Long): String {
        if (millis <= 0) return ""
        val totalSeconds = millis / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    /**
     * 展示用的标题：MediaStore 的 DISPLAY_NAME 带扩展名（如 xxx.mp4），
     * 播放器标题与列表行只要文件名本身。
     *
     * 只去掉**最后一个**扩展名；.nomedia 这种整名就是扩展名的隐藏文件保持原样。
     */
    fun title(displayName: String?): String {
        val name = displayName?.trim().orEmpty()
        if (name.isEmpty()) return ""
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) else name
    }

    /** 修改时间：毫秒 → yyyy-MM-dd；未知返回空串。 */
    fun date(millis: Long): String {
        if (millis <= 0) return ""
        return SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(millis))
    }
}
