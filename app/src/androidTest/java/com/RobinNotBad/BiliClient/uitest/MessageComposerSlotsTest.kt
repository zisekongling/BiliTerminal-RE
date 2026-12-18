package com.RobinNotBad.BiliClient.uitest

import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.RelativeLayout
import androidx.test.core.app.ActivityScenario
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.message.InlinePrivateComposer
import com.RobinNotBad.BiliClient.debug.AppearanceShowcaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.MessageComposerSpec
import org.junit.Assert.*
import org.junit.Test

/** No login or network. Only explicit Send reaches the test receiver. */
class MessageComposerSlotsTest {
    @Test fun foldKeepsDraftAndCursorNewMessageJumpDoesNotSend() {
        ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                val root = RelativeLayout(a)
                val list = View(a)
                val launch = Button(a)
                root.addView(list, RelativeLayout.LayoutParams(-1, -1)); root.addView(launch, RelativeLayout.LayoutParams(-1, -2))
                a.setContentView(root)
                var jumps = 0
                val sends = mutableListOf<String>()
                val c = InlinePrivateComposer(a, root, list, launch, MessageComposerSpec(jumpOnNew = true),
                    { jumps++ }, {}, {}, { text, _ -> sends.add(text) })
                c.launcherClick()
                val e = root.findViewById<EditText>(R.id.dm_inline_edit)
                e.setText("abcd"); e.setSelection(2)
                fun find(label: Int): Button {
                    val views = ArrayList<View>()
                    root.findViewsWithText(views, a.getString(label), View.FIND_VIEWS_WITH_TEXT)
                    return views.filterIsInstance<Button>().single { it.text == a.getString(label) }
                }
                find(R.string.dm_compose_more).performClick(); find(R.string.btn_newline).performClick()
                assertEquals("ab\ncd", e.text.toString())
                c.collapse(); assertTrue(c.incoming(false)); c.launcherClick()
                assertEquals(1, jumps); assertFalse(c.expanded); assertTrue(sends.isEmpty())
                c.launcherClick(); assertSame(e, root.findViewById<EditText>(R.id.dm_inline_edit))
                assertEquals("ab\ncd", e.text.toString()); assertEquals(3, e.selectionStart)
                assertTrue(c.incoming(false)); assertTrue(c.expanded)
                find(R.string.btn_send).performClick(); assertEquals(listOf("ab\ncd"), sends)
            }
        }
    }
}
