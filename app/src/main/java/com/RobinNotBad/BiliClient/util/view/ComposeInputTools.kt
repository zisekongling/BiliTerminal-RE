package com.RobinNotBad.BiliClient.util.view

import android.app.Activity
import android.content.Intent
import android.view.View
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.EmoteActivity

/**
 * 评论 / 私信 / 动态等文本输入页的公共辅助组件（26.12.08）。
 *
 * 配合 `res/layout/include_compose_tools.xml` 使用，把「换行 / 快捷短语 / 表情」三张卡片的
 * 绑定与回调收成一处，新页面或复用输入框只需 include 布局后调用 [bind] 即可随时接入。
 */
object ComposeInputTools {

    /**
     * 在 Activity 字段初始化阶段注册表情选择回调；选中表情后自动插到当前光标处。
     */
    fun registerEmoteLauncher(
        activity: ComponentActivity,
        editTextProvider: () -> EditText
    ): ActivityResultLauncher<Intent> =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null && data.hasExtra("text")) {
                TextInsertion.insertAtCursor(
                    editTextProvider(),
                    data.getStringExtra("text").orEmpty()
                )
            }
        }

    /**
     * 绑定 `include_compose_tools.xml` 里的「换行」「快捷短语」「表情」卡片。
     * 任何一项传 `false` 时会把对应卡片设为 `View.GONE`，适配楼中楼 / 反馈追加说明等精简输入场景。
     */
    fun bind(
        activity: Activity,
        root: View,
        editText: EditText,
        emoteBusiness: String,
        emoteLauncher: ActivityResultLauncher<Intent>,
        showNewline: Boolean = true,
        showQuickPhrase: Boolean = true,
        showEmote: Boolean = true
    ) {
        root.findViewById<View>(R.id.newline)?.let { card ->
            if (showNewline) {
                card.visibility = View.VISIBLE
                card.setOnClickListener { TextInsertion.insertNewline(editText) }
            } else {
                card.visibility = View.GONE
            }
        }

        root.findViewById<View>(R.id.quick_phrase)?.let { card ->
            if (showQuickPhrase) {
                card.visibility = View.VISIBLE
                card.setOnClickListener { QuickPhrasePicker.show(activity, editText) }
            } else {
                card.visibility = View.GONE
            }
        }

        root.findViewById<View>(R.id.emote)?.let { card ->
            if (showEmote) {
                card.visibility = View.VISIBLE
                card.setOnClickListener {
                    emoteLauncher.launch(
                        Intent(activity, EmoteActivity::class.java).putExtra("from", emoteBusiness)
                    )
                }
            } else {
                card.visibility = View.GONE
            }
        }
    }
}
