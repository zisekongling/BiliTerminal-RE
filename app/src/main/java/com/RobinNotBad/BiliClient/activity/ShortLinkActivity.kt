package com.RobinNotBad.BiliClient.activity

import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.WearShapes
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.util.DeepLinkDispatcher
import com.RobinNotBad.BiliClient.util.DeepLinkInput
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.google.android.material.button.MaterialButton

/**
 * 「短链跳转」页（26.12.12，用户要求：短链跳转与扫一扫**分开**，入口放到一级页面）。
 *
 * 为什么需要这一页：短链（`b23.tv` / `bili22.cn` `/` `bili23.cn` / `bili33.cn` / `bili2233.cn`）
 * 此前只有两条路进得来——外部应用点链接拉起 [GetIntentActivity]，或者在搜索框里长按识别。
 * 想主动「贴一条短链打开」的用户没有任何入口（那是私有「扫一扫」页里顺带做的一半）。
 *
 * **解析不另写一份**：输入框里的整段文本先交给 [DeepLinkInput.extractLink]（能处理
 * 「【标题-哔哩哔哩】 https://b23.tv/xxx 点击链接直接打开」这种整段分享文案），再交给
 * [DeepLinkDispatcher.open] —— 与深链入口、搜索框长按走的是同一条链路，包括短链跟随 3xx。
 *
 * `fallbackToBrowser` 传 false：本页就在应用内，识别不了就提示，不要把用户甩去浏览器。
 */
class ShortLinkActivity : InstanceActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_short_link)
        setPageName(getString(R.string.menu_short_link))
        // 顶栏点击「打开菜单」必须自己挂：BaseActivity 只在 asyncInflate 那条路径里自动挂
        // （见 BaseActivity.asyncInflate 里的 `if (this is InstanceActivity) setMenuClick()`），
        // 本页是普通 setContentView，漏了这一行就表现为「点最上面的菜单键没反应」。
        setMenuClick()

        val input = findViewById<EditText>(R.id.short_link_input)
        WearShapes.search(input)
        val openButton = findViewById<MaterialButton>(R.id.btn_short_link_open)

        // 预留：别的页面以后要「带着一条链接直接进本页」时用 EXTRA_LINK，无需再改这里
        intent.getStringExtra(EXTRA_LINK)?.takeIf { it.isNotBlank() }?.let { input.setText(it) }

        openButton.setOnClickListener { openTypedLink(input) }
        // 键盘「完成」等于点「打开」（手表上多半用键盘的完成键，少一次点击）
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                openTypedLink(input)
                true
            } else {
                false
            }
        }
    }

    /**
     * 把输入框里的内容当链接打开。
     *
     * 三种失败各自有话说，不能静默：输入为空 / 抠不出链接 / 抠出来但认不出目标。
     * 成功（含短链已交给后台跟随）就关掉本页，让用户直接看到跳过去的页面。
     */
    private fun openTypedLink(input: EditText) {
        val raw = input.text?.toString().orEmpty().trim()
        if (raw.isEmpty()) {
            MsgUtil.showMsgLong(getString(R.string.msg_short_link_empty))
            return
        }
        val link = DeepLinkInput.extractLink(raw)
        if (link == null) {
            MsgUtil.showMsgLong(getString(R.string.uitext_searchactivity_013))
            return
        }
        if (!DeepLinkDispatcher.open(this, link, false)) {
            MsgUtil.showMsgLong(getString(R.string.uitext_getintentactivity_002))
            return
        }
        finish()
    }

    companion object {
        /** 预填进输入框的链接（可选）。 */
        const val EXTRA_LINK = "link"
    }
}
