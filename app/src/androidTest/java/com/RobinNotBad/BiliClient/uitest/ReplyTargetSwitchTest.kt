package com.RobinNotBad.BiliClient.uitest

import android.content.ContextWrapper
import android.content.Intent
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import com.RobinNotBad.BiliClient.activity.reply.ReplyFragment
import com.RobinNotBad.BiliClient.activity.settings.UIPreviewActivity
import com.RobinNotBad.BiliClient.adapter.ReplyAdapter
import com.RobinNotBad.BiliClient.api.ReplySectionMode
import com.RobinNotBad.BiliClient.event.ReplyEvent
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.model.UserInfo
import org.junit.Assert.*
import org.junit.Test

/** 用本地事件喂真实列表；写评论 Intent 由测试截获，不登录、不发评论。 */
class ReplyTargetSwitchTest {
    private fun reply(id: Long) = Reply().apply {
        rpid = id
        message = "测试"
        pubTime = ""
        sender = UserInfo().apply { mid = 123; name = "测试用户"; avatar = "" }
    }

    @Test fun changeDetachesOldHeaderBeforeResponseButRefreshKeepsIt() {
        ActivityScenario.launch(UIPreviewActivity::class.java).use { scene ->
            scene.onActivity { host ->
                val f = ReplyFragment.newInstance(77, 1, true)
                host.supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
                f.notifyReplyInserted(ReplyEvent(1, reply(101), 77))
                val old = requireNotNull(f.replyAdapter)
                assertSame(old, f.recyclerView.adapter)
                val first = f.beginReplyRefresh(77)
                assertSame(old, f.recyclerView.adapter)
                val next = f.beginReplyRefresh(88)
                assertTrue(first < next)
                assertNull(f.recyclerView.adapter)
                assertNull(f.replyAdapter)
                assertTrue(f.replyList!!.isEmpty())
                f.notifyReplyInserted(ReplyEvent(1, reply(102), 77))
                assertNull(f.replyAdapter)
                f.notifyReplyInserted(ReplyEvent(1, reply(202), 88))
                assertEquals(88L, f.replyAdapter!!.oid)
                f.beginReplyRefresh(77)
                assertNull(f.recyclerView.adapter)
                f.notifyReplyInserted(ReplyEvent(1, reply(103), 77))
                assertNotSame(old, f.replyAdapter)
                assertEquals(listOf(103L), f.replyList!!.map { it.rpid })
            }
        }
    }

    @Test fun closedSectionDisablesWriteAndReplyButtons() {
        ActivityScenario.launch(UIPreviewActivity::class.java).use { scene ->
            scene.onActivity { host ->
                var launch: Intent? = null
                val ctx = object : ContextWrapper(host) {
                    override fun startActivity(intent: Intent) { launch = intent }
                }
                val rows = arrayListOf(reply(101))
                val adapter = ReplyAdapter(ctx, rows, 77, 0, 0, 1, 1, 1)
                val parent = FrameLayout(host)
                fun bind(position: Int) =
                    adapter.onCreateViewHolder(parent, adapter.getItemViewType(position)).also {
                        adapter.onBindViewHolder(it, position)
                    }

                // 关闭状态下写评论按钮与每条评论的回复按钮都不可点，也进不去写评论页
                adapter.sectionMode = ReplySectionMode.CLOSED_BY_UP
                val closedWrite = bind(0) as ReplyAdapter.WriteReply
                assertFalse(closedWrite.write_reply.isEnabled)
                closedWrite.write_reply.performClick()
                assertNull(launch)
                val closedReply = bind(1) as ReplyAdapter.ReplyHolder
                assertFalse(closedReply.replyBtn.isEnabled)
                closedReply.replyBtn.performClick()
                assertNull(launch)

                // 恢复普通状态后入口重新可用
                adapter.sectionMode = ReplySectionMode.NORMAL
                val openWrite = bind(0) as ReplyAdapter.WriteReply
                assertTrue(openWrite.write_reply.isEnabled)
                openWrite.write_reply.performClick()
                assertEquals(77L, launch!!.getLongExtra("oid", -1))
                launch = null
                val openReply = bind(1) as ReplyAdapter.ReplyHolder
                assertTrue(openReply.replyBtn.isEnabled)
                openReply.replyBtn.performClick()
                assertEquals(77L, launch!!.getLongExtra("oid", -1))
            }
        }
    }

    @Test fun actualChildAndRootButtonsLaunchCorrectComposerExtras() {
        ActivityScenario.launch(UIPreviewActivity::class.java).use { scene ->
            scene.onActivity { host ->
                var launch: Intent? = null
                val ctx = object : ContextWrapper(host) {
                    override fun startActivity(intent: Intent) { launch = intent }
                }
                val rows = arrayListOf(reply(101), reply(202))
                val adapter = ReplyAdapter(ctx, rows, 77, 0, 101, 1, 1, 1).apply { isDetail = true }
                val parent = FrameLayout(host)
                fun click(position: Int) {
                    val holder = adapter.onCreateViewHolder(parent, adapter.getItemViewType(position))
                    adapter.onBindViewHolder(holder, position)
                    when (holder) {
                        is ReplyAdapter.ReplyHolder -> holder.replyBtn.performClick()
                        is ReplyAdapter.WriteReply -> holder.write_reply.performClick()
                    }
                }
                click(2)
                assertEquals(77L, launch!!.getLongExtra("oid", -1))
                assertEquals(101L, launch!!.getLongExtra("rpid", -1))
                assertEquals(202L, launch!!.getLongExtra("parent", -1))
                assertEquals(123L, launch!!.getLongExtra("parentSenderMid", -1))
                for (position in listOf(0, 1)) {
                    click(position)
                    assertEquals(101L, launch!!.getLongExtra("rpid", -1))
                    assertEquals(101L, launch!!.getLongExtra("parent", -1))
                }
                adapter.retireWriteTarget()
                launch = null
                click(1)
                click(2)
                assertNull(launch)
            }
        }
    }
}
