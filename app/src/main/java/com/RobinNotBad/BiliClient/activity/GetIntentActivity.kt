package com.RobinNotBad.BiliClient.activity

import android.app.Activity
import android.os.Bundle
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.util.DeepLinkDispatcher
import com.RobinNotBad.BiliClient.util.DeepLinkPolicy
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.UiText

/**
 * 外链入口（Release 包三个导出组件之一，见 docs/agents/security.md）。
 *
 * 两种入口形态：
 * 1. **带 extra 的显式调用**（`type` + `content`）：应用内或其他应用明确指定的跳转目标；
 * 2. **`Intent.data` 深链**：浏览器/分享面板拉起来的 URL，可能是 `bilibili://…`、`https://…`、
 *    短链，也可能是任意应用塞进来的垃圾——所以必须过白名单。
 *
 * 解析规则全部在 [DeepLinkPolicy]（白名单）+ [DeepLinkDispatcher]（路由与跳转）里，本页只做
 * 「先看 extra，再看 data」的分派和失败提示。
 */
class GetIntentActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val intent = intent
        // 本页面 exported=true 且注册了 scheme，外部可传任意 Intent，所有解析必须防崩溃
        val type = intent.getStringExtra("type")
        val uri = intent.data

        if (type != null) {
            // extra 与 data 同时存在时只认 extra：以前两个独立 if 会把两个页面连着开出来
            handleTyped(intent, type)
        } else if (uri != null) {
            // 审计 P2-7：scheme/host 都由调用方决定，不可信。先过 DeepLinkPolicy 白名单
            // （http/https 只认 bilibili.com 及其子域与 5 个短链域；bilibili:// 自定义 scheme 放行），
            // 不通过就提示后直接结束——不能把任意 host 当路径段分派。
            when (DeepLinkPolicy.decisionOf(uri.scheme, uri.host)) {
                DeepLinkPolicy.Decision.REJECTED -> MsgUtil.showMsgLong(UiText.of("不支持打开该链接"))

                // 必须关掉浏览器兜底：本页面自己就注册了 ACTION_VIEW，兜底那次 startActivity 会把
                // 我们自己的 intent-filter 再命中一遍，等于什么都没发生（反馈 #322）。
                else -> if (!DeepLinkDispatcher.open(this, uri.toString(), false)) {
                    MsgUtil.showMsgLong(UiText.of("暂时无法识别这个链接"))
                }
            }
        }

        finish()
    }

    /** `type` + `content` 的显式跳转。参数缺失或非法时提示，不再带着 0 号去开一个空壳页。 */
    private fun handleTyped(intent: android.content.Intent, type: String) {
        when (type) {
            "video_av" -> {
                val aid = intent.getLongExtra("content", 0L)
                if (aid > 0) BiliTerminal.jumpToVideo(this, aid)
                else MsgUtil.showMsgLong(UiText.of("链接无效：缺少视频参数"))
            }

            "video_bv" -> {
                val bvid = intent.getStringExtra("content")
                if (!bvid.isNullOrEmpty()) BiliTerminal.jumpToVideo(this, bvid)
                else MsgUtil.showMsgLong(UiText.of("链接无效：缺少视频参数"))
            }

            "article" -> {
                val cvid = intent.getLongExtra("content", 0L)
                if (cvid > 0) BiliTerminal.jumpToArticle(this, cvid)
                else MsgUtil.showMsgLong(UiText.of("链接无效：缺少必要参数"))
            }

            "user" -> {
                val mid = intent.getLongExtra("content", 0L)
                if (mid > 0) BiliTerminal.jumpToUser(this, mid)
                else MsgUtil.showMsgLong(UiText.of("链接无效：缺少必要参数"))
            }

            else -> MsgUtil.showMsgLong(UiText.fmt("不支持打开：%1\$s", type))
        }
    }
}
