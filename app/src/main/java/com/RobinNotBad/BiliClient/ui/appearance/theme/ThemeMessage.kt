package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.content.Context
import androidx.annotation.StringRes

/**
 * 主题领域层返回的资源化提示：只携带资源 ID 与参数，不读取资源。
 * 由界面层调用 [format]，纯 JVM 校验器不依赖 Context。
 */
data class ThemeMessage(
    @StringRes val resourceId: Int,
    val args: List<String> = emptyList()
) {
    fun format(context: Context): String =
        if (args.isEmpty()) context.getString(resourceId)
        else context.getString(resourceId, *args.toTypedArray())
}
