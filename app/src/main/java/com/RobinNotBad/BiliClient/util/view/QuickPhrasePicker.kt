package com.RobinNotBad.BiliClient.util.view

import android.content.Context
import android.widget.EditText
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.QuickPhrasePolicy
import com.RobinNotBad.BiliClient.util.QuickPhraseStore
import com.RobinNotBad.BiliClient.util.TerminalDialog

/**
 * 常用快捷短语的选择与管理弹窗（26.12.08）。
 *
 * 复用全仓统一的 [TerminalDialog]，让「写评论 / 写私信 / 发动态」共享同一套交互：
 * 点一条短语直接插到光标处，点「管理常用短语」增删或恢复默认。
 */
object QuickPhrasePicker {

    fun show(context: Context, target: EditText) {
        val phrases = QuickPhraseStore.load()
        val items = ArrayList<String>(phrases.size + 1)
        items.addAll(phrases)
        items.add(context.getString(R.string.dialog_quick_phrase_manage))

        TerminalDialog.menu(
            context = context,
            title = context.getString(R.string.dialog_quick_phrase_title),
            items = items
        ) { index ->
            if (index < phrases.size) {
                TextInsertion.insertAtCursor(target, phrases[index])
            } else {
                showManageDialog(context, target)
            }
        }.show()
    }

    fun showManageDialog(context: Context, target: EditText? = null) {
        val phrases = QuickPhraseStore.load()
        val items = ArrayList<String>(phrases.size + 2)
        items.add(context.getString(R.string.dialog_quick_phrase_add))
        items.addAll(phrases)
        items.add(context.getString(R.string.dialog_quick_phrase_reset))
        val resetIndex = items.lastIndex

        TerminalDialog.menu(
            context = context,
            title = context.getString(R.string.dialog_quick_phrase_manage),
            items = items,
            danger = setOf(resetIndex)
        ) { index ->
            when (index) {
                0 -> showAddDialog(context, target)
                resetIndex -> {
                    QuickPhraseStore.reset()
                    MsgUtil.showMsg(context.getString(R.string.msg_quick_phrase_reset))
                    if (target != null) show(context, target)
                }
                else -> {
                    val phraseIndex = index - 1
                    val phrase = phrases.getOrNull(phraseIndex) ?: return@menu
                    TerminalDialog.confirm(
                        context = context,
                        title = context.getString(R.string.dialog_quick_phrase_delete_title),
                        message = phrase,
                        confirmText = context.getString(R.string.btn_quick_phrase_delete),
                        cancelText = context.getString(R.string.btn_cancel),
                        confirmIsDanger = true
                    ) {
                        val updated = QuickPhrasePolicy.removeAt(phrases, phraseIndex)
                        QuickPhraseStore.save(updated)
                        MsgUtil.showMsg(context.getString(R.string.msg_quick_phrase_deleted))
                        showManageDialog(context, target)
                    }.show()
                }
            }
        }.show()
    }

    private fun showAddDialog(context: Context, target: EditText?) {
        TerminalDialog.input(
            context = context,
            title = context.getString(R.string.dialog_quick_phrase_add),
            hint = context.getString(R.string.dialog_quick_phrase_add_hint),
            maxLength = QuickPhrasePolicy.MAX_LENGTH,
            confirmText = context.getString(R.string.dialog_quick_phrase_add_confirm),
            cancelText = context.getString(R.string.btn_cancel)
        ) { text ->
            val current = QuickPhraseStore.load()
            val result = QuickPhrasePolicy.add(current, text)
            when (result.status) {
                QuickPhrasePolicy.AddStatus.ADDED -> {
                    QuickPhraseStore.save(result.phrases)
                    MsgUtil.showMsg(context.getString(R.string.msg_quick_phrase_added))
                    if (target != null) show(context, target)
                }
                QuickPhrasePolicy.AddStatus.DUPLICATE ->
                    MsgUtil.showMsg(context.getString(R.string.msg_quick_phrase_duplicate))
                QuickPhrasePolicy.AddStatus.LIMIT_REACHED ->
                    MsgUtil.showMsg(
                        context.getString(
                            R.string.msg_quick_phrase_limit,
                            QuickPhrasePolicy.MAX_COUNT
                        )
                    )
                QuickPhrasePolicy.AddStatus.EMPTY -> Unit
            }
        }.show()
    }
}
