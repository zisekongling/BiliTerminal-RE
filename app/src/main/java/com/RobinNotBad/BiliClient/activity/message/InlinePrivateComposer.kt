package com.RobinNotBad.BiliClient.activity.message

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.theme.MessageComposerSpec
import com.RobinNotBad.BiliClient.ui.appearance.theme.MessageComposerState
import com.RobinNotBad.BiliClient.util.view.QuickPhrasePicker
import com.RobinNotBad.BiliClient.util.view.TextInsertion
import kotlin.math.roundToInt

/** Only the spec is authored by a plugin. All text, actions, picker results and widgets belong to the host. */
internal class InlinePrivateComposer(
    private val activity: Activity,
    private val root: RelativeLayout,
    private val list: View,
    private val launcher: TextView,
    private val spec: MessageComposerSpec,
    private val jump: () -> Unit,
    pickImage: () -> Unit,
    pickEmote: () -> Unit,
    send: (String, String?) -> Unit
) {
    private fun dp(v: Int) = (v * root.resources.displayMetrics.density).roundToInt()
    private val stockBottomPadding = list.paddingBottom
    private val state = MessageComposerState(spec.jumpOnNew)
    private val edit = EditText(activity).apply {
        id = R.id.dm_inline_edit
        setHint(R.string.hint_private_message)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        minHeight = dp(48); maxLines = 4
        setHorizontallyScrolling(false)
    }
    // Bounded and scrollable even when the keyboard occupies most of the screen. No floating layer over chat rows.
    private val panel = object : ScrollView(activity) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val max = MeasureSpec.getSize(heightMeasureSpec)
            val h = if (max <= 0 || MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) heightMeasureSpec
                    else MeasureSpec.makeMeasureSpec((max * .70f).roundToInt().coerceAtLeast(1), MeasureSpec.AT_MOST)
            super.onMeasure(widthMeasureSpec, h)
        }
    }
    private val toolBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val more = button(R.string.dm_compose_more) { state.toggleTools(); render() }
    private var imageUri: String? = null
    private val imageButton = button(R.string.btn_image, pickImage)
    private val sendButton = button(R.string.btn_send) { send(edit.text.toString(), imageUri) }
    private val collapseButton = button(R.string.dm_compose_collapse) { collapse() }
    private fun button(label: Int, action: () -> Unit) = Button(activity).apply {
        setText(label); minHeight = dp(48); minimumHeight = dp(48)
        setOnClickListener { action() }
    }

    init {
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = root.resources.getDimensionPixelSize(R.dimen.activity_padding_horizontal)
            setPadding(pad, dp(2), pad, dp(4))
            addView(edit, MATCH_PARENT, WRAP_CONTENT)
        }
        // Real controls stay reachable at large font sizes and on very small displays.
        val cfg = activity.resources.configuration
        val horizontal = spec.controls == "row" && cfg.screenWidthDp >= 210 && cfg.fontScale <= 1.25f
        if (horizontal) {
            val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            for (b in listOf(more, sendButton)) row.addView(b, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            column.addView(row)
        } else {
            column.addView(sendButton, MATCH_PARENT, WRAP_CONTENT)
            column.addView(more, MATCH_PARENT, WRAP_CONTENT)
        }
        val tools = mapOf("image" to imageButton, "emote" to button(R.string.btn_emote, pickEmote),
            "newline" to button(R.string.btn_newline) { TextInsertion.insertNewline(edit) },
            "phrases" to button(R.string.btn_quick_phrase) { QuickPhrasePicker.show(activity, edit) })
        for (key in spec.tools) toolBox.addView(tools.getValue(key), MATCH_PARENT, WRAP_CONTENT)
        column.addView(toolBox); column.addView(collapseButton, MATCH_PARENT, WRAP_CONTENT)
        panel.visibility = View.GONE
        panel.id = R.id.dm_inline_panel
        panel.addView(column)
        root.addView(panel, RelativeLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { addRule(RelativeLayout.ALIGN_PARENT_BOTTOM) })
        if (spec.launcher == "center") {
            val lp = launcher.layoutParams as RelativeLayout.LayoutParams
            lp.width = WRAP_CONTENT; lp.addRule(RelativeLayout.CENTER_HORIZONTAL); launcher.layoutParams = lp
        }
        launcher.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        launcher.minHeight = maxOf(launcher.minHeight, dp(48))
        launcher.setOnLongClickListener { jump(); state.reachedBottom(); render(); true }
        render()
    }

    val expanded get() = state.expanded

    fun launcherClick() {
        if (state.jumpPending) { jump(); reachedBottom(); return }
        state.open(); render()
        edit.requestFocus()
        edit.post {
            if (edit.isShown && edit.hasFocus()) (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun onListGesture() {
        // 提交中不更改控件；辅助功能用户保留显式收起键，不因探索手势丢失编辑焦点。
        val service = activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager
        if (sendButton.isEnabled && service?.isTouchExplorationEnabled != true) collapse()
    }

    fun collapse() {
        if (!state.expanded) return
        (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(edit.windowToken, 0)
        edit.clearFocus(); state.collapse(); render()
    }

    fun incoming(wasAtBottom: Boolean): Boolean {
        val hold = state.onNewItems(wasAtBottom)
        render()
        return hold
    }

    fun reachedBottom() {
        if (state.jumpPending) { state.reachedBottom(); render() }
    }

    fun setImage(uri: String?) {
        imageUri = uri
        imageButton.setText(if (uri == null) R.string.btn_image else R.string.dm_compose_image_selected)
    }

    fun insertEmote(text: String) { TextInsertion.insertAtCursor(edit, text) }

    fun sending(value: Boolean) {
        edit.isEnabled = !value; sendButton.isEnabled = !value; more.isEnabled = !value
        launcher.isEnabled = !value; collapseButton.isEnabled = !value
        for (i in 0 until toolBox.childCount) toolBox.getChildAt(i).isEnabled = !value
    }

    fun sent() { edit.text?.clear(); setImage(null); collapse(); reachedBottom() }

    fun save(out: Bundle) {
        out.putBoolean("dm.compose.jumpPending", state.jumpPending)
        out.putBoolean("dm.compose.hasDraft", edit.length() > 0 || imageUri != null)
        out.putBoolean("dm.compose.expanded", expanded); out.putBoolean("dm.compose.tools", state.toolsVisible)
        imageUri?.let { out.putString("dm.compose.image", it) }
        // Android saves text, selection and composing spans on the stable native EditText ID, not in the theme.
    }

    fun restore(saved: Bundle?) {
        if (saved == null) return
        setImage(saved.getString("dm.compose.image"))
        if (saved.getBoolean("dm.compose.expanded")) {
            state.open()
            if (saved.getBoolean("dm.compose.tools")) state.toggleTools()
        }
        state.restoreJump(saved.getBoolean("dm.compose.jumpPending"))
        render()
    }

    private fun render() {
        val label = activity.getString(if (state.jumpPending) R.string.dm_compose_new else R.string.pagename_write_private)
        if (launcher.text != label) launcher.text = label
        launcher.visibility = if (expanded) View.GONE else View.VISIBLE
        panel.visibility = if (expanded) View.VISIBLE else View.GONE
        toolBox.visibility = if (state.toolsVisible) View.VISIBLE else View.GONE
        more.setText(if (state.toolsVisible) R.string.dm_compose_fewer else R.string.dm_compose_more)
        list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, if (expanded) dp(4) else stockBottomPadding)
        val lp = list.layoutParams as RelativeLayout.LayoutParams
        lp.addRule(RelativeLayout.ABOVE, if (expanded) panel.id else 0); list.layoutParams = lp
    }
}
