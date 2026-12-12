package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.BiliApiException
import org.json.JSONException
import java.io.IOException

/**
 * 「我的」页账号信息加载失败的原因分类与文案（纯逻辑，JVM 单测直接调用）。
 *
 * 背景（反馈 #163）：`MySpaceActivity.loadUserInfo()` 原来只有 `catch (e) { report(e) }`——
 * 请求一失败就永远停在「加载中...」，用户只看到无限转圈，既不知道为什么、也没有重试入口。
 * 现在失败会落到卡片上的「加载失败，点我重试」，这里负责「异常 / 空数据 → 原因」与「原因 → 文案」。
 *
 * 只区分**用户据此能采取不同动作**的几类：网络不通 → 检查网络；服务端明确要求登录（-101）→
 * 重新登录；请求被拒绝（-352/-412 风控或其它 code≠0）、解析失败、其它 → 稍后重试。
 *
 * 错误码来自 `api/BiliApiException`：`UserInfoApi.getCurrentUserInfo()` 在 data 缺失且 code≠0 时
 * 抛出它（见反馈 #328——用户没退出登录，却被告知退出登录了：风控响应被当成了掉登录）。
 * **只有 -101 才算真掉登录**，其余 code 都是「这一次请求被拒绝」，给重试而不是给登录页。
 * code==0 却没有 data 时 API 层仍返回 `mid=0` 的占位对象且不抛异常，那种情形用 `e == null` 表示。
 *
 * **「接口通了但没给账号数据」不算掉登录**（反馈 #328 的复现路径就是它）：服务端风控降级、接口偶发
 * 异常都可能给出 `code==0` + 空 `data`，而用户其实还登录着（收藏、播放、720P 全都正常）。真失效时
 * 接口会回 -101，走 `BiliApiException` 那条分支，这才是唯一能给「重新登录」的理由。
 */
object MySpaceLoadErrorText {

    /** 失败原因类别。 */
    enum class Reason {
        /** 网络请求失败（`IOException` 一族：超时、DNS、连接被断、HTTP 错误码）。 */
        NETWORK,

        /** 响应解析失败（`JSONException`）。 */
        PARSE,

        /** 真掉登录：服务端明确回 code = -101。除此之外任何情形都不归这一类。 */
        NO_DATA,

        /** 请求被服务端拒绝的其它 code（-352/-412 风控、普通业务错误）：这一次没成，但登录态还在。 */
        REJECTED,

        /** 其它异常（未预期的运行时异常）。 */
        UNKNOWN
    }

    /** 接口「要求登录」的错误码：只有它才算真掉登录，其余 code 一律按「请求被拒绝」处理。 */
    const val CODE_NEED_LOGIN = -101

    /**
     * 把加载时抛出的异常归类。
     *
     * @param e 加载时的异常；`null` 表示**没抛异常**，即接口返回了没有账号数据的占位对象
     */
    @JvmStatic
    fun reasonOf(e: Throwable?): Reason = when (e) {
        // 反馈 #328：code==0 却没给 data（API 层返回 mid=0 占位对象）以前被归成掉登录，用户明明
        // 还能刷收藏、看 720P，却被告知「登录可能已失效」，点一下还被踢去登录页。这种响应只能说明
        // 「这一次没拿到账号数据」，断言不了凭证失效——真失效时接口回的是 -101，走下一行。
        null -> Reason.REJECTED
        // 必须排在 IOException / else 之前：拿到了 code 就比「未知错误」具体得多，
        // 只有 -101 是真掉登录（反馈 #328：风控 -352/-412 曾被说成「登录可能已失效」）。
        is BiliApiException -> if (e.code == CODE_NEED_LOGIN) Reason.NO_DATA else Reason.REJECTED
        is IOException -> Reason.NETWORK
        is JSONException -> Reason.PARSE
        else -> Reason.UNKNOWN
    }

    /**
     * 失败原因对应的文案（`UiText.of()` 的字面量键，值在 `strings.xml` 的 `text_myspace_load_reason_*`）。
     *
     * 这里返回字面量而不是资源 id，是为了能在 JVM 单测里直接断言：本仓库没有 Robolectric，
     * 纯函数里拿不到 Context。显示时由界面侧 `UiText.of(textOf(reason))` 换成资源里的值。
     */
    @JvmStatic
    fun textOf(reason: Reason): String = when (reason) {
        Reason.NETWORK -> "网络异常"
        Reason.PARSE -> "数据解析失败"
        Reason.NO_DATA -> "登录可能已失效"
        Reason.REJECTED -> "请求被拒绝，稍后再试"
        Reason.UNKNOWN -> "未知错误"
    }

    /** 失败态下点卡片该做什么。 */
    enum class TapAction {
        /** 跳登录页。 */
        LOGIN,

        /** 重新请求一次。 */
        RETRY
    }

    /**
     * 失败原因 → 点卡片的动作。
     *
     * 不能一律「点我重试」：真掉登录时（[Reason.NO_DATA]）重试永远不会成功，用户会一直卡在失败页；
     * 而改动前点卡片本来能跳登录页，这条恢复路径不能丢。反过来，网络/解析/其它异常只是「这一次
     * 没成」，重试才有意义。动作与文案必须成对（见 [titleOf]），否则卡片会写着「重试」却跳登录页。
     */
    @JvmStatic
    fun tapActionOf(reason: Reason): TapAction = when (reason) {
        Reason.NO_DATA -> TapAction.LOGIN
        Reason.NETWORK, Reason.PARSE, Reason.REJECTED, Reason.UNKNOWN -> TapAction.RETRY
    }

    /**
     * 失败态首行那句动作提示（`UiText.of()` 的字面量键，值在 `strings.xml` 的
     * `text_myspace_load_failed_*`）。与 [tapActionOf] 一一对应，别各写各的。
     */
    @JvmStatic
    fun titleOf(action: TapAction): String = when (action) {
        TapAction.LOGIN -> "加载失败，点我重新登录"
        TapAction.RETRY -> "加载失败，点我重试"
    }
}
