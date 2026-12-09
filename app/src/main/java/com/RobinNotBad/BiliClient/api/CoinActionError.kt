package com.RobinNotBad.BiliClient.api

/**
 * 投币 / 一键三连接口错误码 → 用户可读提示的纯函数映射。
 *
 * 为什么单独抽成纯函数：
 * 1. 保持在 JVM 单测（无 Android Context）下可测，不依赖 `strings.xml`；
 * 2. 视频投币、视频三连、专栏投币共用同一套 B 站返回码（依据公开快照
 *    `bilibili-API/docs/video/action.md` 与 `bilibili-API/docs/article/action.md`），
 *    统一收口避免各处只认 34002、其余只弹冷冰冰的错误码（尤其是 34005）。
 */
object CoinActionError {

    /**
     * 投币返回码转提示文案；返回 `null` 表示 `code == 0`（成功）。
     */
    @JvmStatic
    fun coinMessage(code: Int): String? = commonMessage(code)

    /**
     * 一键三连返回码转提示文案；返回 `null` 表示 `code == 0`（成功）。
     */
    @JvmStatic
    fun tripleMessage(code: Int): String? = commonMessage(code)

    private fun commonMessage(code: Int): String? = when (code) {
        0 -> null
        -101 -> ApiErrorText.loginRequired()
        -102, -111 -> ApiErrorText.tokenExpired()
        -104 -> "硬币不够了"
        -400 -> ApiErrorText.requestIllegal()
        -403 -> "当前请求触发了 B 站风控，过一会儿再试"
        10003 -> "稿件不存在或已被删除"
        34002 -> "不能给自己投币哦"
        34003 -> "投币数量不合法"
        34004 -> "投币太快了，过一会儿再试"
        34005 -> "这稿子已经投满币了"
        else -> ApiErrorText.opFailed(code)
    }
}
