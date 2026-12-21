package com.RobinNotBad.BiliClient.ui

import com.RobinNotBad.BiliClient.adapter.message.PrivateMsgSessionsAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 私信会话条目（`cell_private_session.xml`）的**结构**防回归，两轮反馈叠在一起：
 *
 * 1) 反馈 #397（OPPO Watch SE 圆屏 + 系统缩放 0.87）：角标原先被拼进昵称的 Spannable
 *    （`PrivateMsgSessionsAdapter` 里那个 `RadiusBackgroundSpan`），而昵称是 `singleLine` +
 *    `ellipsize="end"` 的，名字一长角标就跟着一起被省略，界面上只剩一竖。所以角标现在是
 *    条目右端独立的一列 View，不能落在昵称的子树里，也不能拼成 Span。
 * 2) 反馈 #490「私信页名字凭空消失」：名字原先与时间挤同一行，时间在最坏情况下是跨年格式
 *    `yyyy-MM-dd HH:mm`，圆屏上（左右各留 18% 屏宽）把 `weight=1` 的名字压成 0 宽。
 *    所以现在**名字独占一行**（满宽 + 跑马灯），时间挪到下面「预览 + 角标」那一行。
 *
 * 这里守的是结构不是像素，三条硬口径：
 * 1) 名字那一行除名字之外不许有别的 View（否则名字又会被挤小）；
 * 2) 时间是预览那一行的兄弟，默认 `GONE`，不占位；
 * 3) 角标仍是独立一列、`wrap_content`，预览让位、角标不让。
 *
 * 纯 JVM 单测：Gradle 单测的工作目录是 `app/`，直接读 `src/main/res` 与 `src/main/java`。
 */
class PrivateSessionCellLayoutTest {

    private val layout = File("src/main/res/layout/cell_private_session.xml")
    private val adapter =
        File("src/main/java/com/RobinNotBad/BiliClient/adapter/message/PrivateMsgSessionsAdapter.kt")
    private val strings = File("src/main/res/values/strings.xml")

    /**
     * 整份测试只解析一次：DOM 的 parentNode 是同一份文档里的对象引用，
     * 每次重新 parse 会得到另一棵树，兄弟关系就永远对不上。
     */
    private val root: Element by lazy {
        assertTrue("找不到 ${layout.path}", layout.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(layout)
        doc.documentElement
    }

    private fun all(e: Element): List<Element> {
        val out = mutableListOf<Element>()
        fun walk(node: Element) {
            out += node
            val kids = node.childNodes
            for (i in 0 until kids.length) {
                val child = kids.item(i)
                if (child is Element) walk(child)
            }
        }
        walk(e)
        return out
    }

    private fun byId(id: String): Element? =
        all(root).firstOrNull { it.getAttribute("android:id") == "@+id/$id" }

    /** 直接子元素（跳过注释与文本节点），用来数「这一行里还塞了谁」。 */
    private fun childElements(e: Element): List<Element> {
        val out = mutableListOf<Element>()
        val kids = e.childNodes
        for (i in 0 until kids.length) {
            val child = kids.item(i)
            if (child is Element) out += child
        }
        return out
    }

    /**
     * 名字独占一行（反馈 #490）：满宽 + 单行省略 + 跑马灯，且这一行除名字之外没有别的 View。
     * 只要时间或角标再回到这一行，长名字在圆屏上就又会变回 0 宽。
     */
    @Test
    fun userNameOwnsItsRow() {
        val name = byId("userName")
        assertNotNull("cell_private_session.xml 里找不到 userName", name)
        name!!
        assertTrue(
            "昵称必须换成 MarqueeTextView（反馈 #490）：长名字要能滚动，否则圆屏上看不到后半截",
            name.tagName.endsWith("MarqueeTextView"),
        )
        assertEquals("昵称独占一行，宽度取满父容器", "match_parent", name.getAttribute("android:layout_width"))
        assertEquals("昵称超长必须省略（跑马灯关掉时的兜底）", "end", name.getAttribute("android:ellipsize"))
        assertEquals("昵称必须单行", "true", name.getAttribute("android:singleLine"))
        // 昵称自己就是一个整行 View（不再是「一行里放昵称 + 时间」），
        // 它直接挂在竖向信息列下；时间必须是另一个兄弟行，不能挤回这一行。
        val column = name.parentNode as Element
        assertEquals(
            "昵称必须直接挂在竖向信息列下（自己独占一行）",
            "vertical",
            column.getAttribute("android:orientation"),
        )
        assertTrue(
            "昵称必须是这一行里唯一的 View：旁边再放时间，长名字在圆屏上又会被挤成 0 宽（反馈 #490）",
            childElements(column).any { it === name },
        )
        assertFalse(
            "sessionTime 不能与 userName 同一行",
            childElements(column).any { it.getAttribute("android:id") == "@+id/sessionTime" },
        )
    }

    /**
     * 时间挪到预览那一行（反馈 #490），仍是 #295 的排布口径：默认 GONE，不占位。
     */
    @Test
    fun sessionTimeMovedToPreviewRow() {
        val name = byId("userName")
        val desc = byId("userDesc")
        val time = byId("sessionTime")
        assertNotNull("cell_private_session.xml 里找不到 sessionTime", time)
        time!!
        assertNotSame(
            "sessionTime 不能再和 userName 同一行：那一行已经满宽给名字了（反馈 #490）",
            name!!.parentNode,
            time.parentNode,
        )
        assertSame(
            "sessionTime 必须落在「预览 + 角标」那一行，才能与预览、角标共享同一段宽度",
            desc!!.parentNode,
            time.parentNode,
        )
        assertEquals(
            "预览那一行必须是水平排布",
            "horizontal",
            (time.parentNode as Element).getAttribute("android:orientation"),
        )
        assertEquals("没有 session_ts 的会话不显示时间", "gone", time.getAttribute("android:visibility"))
    }

    /** 角标压在头像右上角：在 avatarContainer 内作为 userAvatar 的兄弟，不再占预览行，也不落在昵称子树里。 */
    @Test
    fun unreadBadgeOverlaysAvatarTopEnd() {
        val name = byId("userName")
        val avatar = byId("userAvatar")
        val container = byId("avatarContainer")
        val badge = byId("unreadBadge")
        assertNotNull("cell_private_session.xml 里找不到 avatarContainer", container)
        assertNotNull("cell_private_session.xml 里找不到 userAvatar", avatar)
        assertNotNull("cell_private_session.xml 里找不到 unreadBadge", badge)
        badge!!
        assertTrue("unreadBadge 必须是 TextView", badge.tagName.endsWith("TextView"))
        assertFalse(
            "unreadBadge 不能落在 userName 的子树里：那样又会被昵称的 ellipsize 一起省略",
            badge in all(name!!),
        )
        assertSame(
            "unreadBadge 必须与 userAvatar 同在 avatarContainer 里",
            avatar!!.parentNode,
            badge.parentNode,
        )
        assertSame(
            "avatarContainer 必须是 unreadBadge 的直接父容器",
            container,
            badge.parentNode,
        )
        assertEquals(
            "unreadBadge 必须压在头像右上角",
            "top|end",
            badge.getAttribute("android:layout_gravity"),
        )
    }

    /** 预览让位、时间不让：预览 0dp + weight=1。 */
    @Test
    fun previewYieldsWidthAndTimeDoesNot() {
        val desc = byId("userDesc")
        val badge = byId("unreadBadge")
        assertNotNull("cell_private_session.xml 里找不到 userDesc", desc)
        desc!!
        assertEquals("最后一条消息的预览必须让位（0dp）", "0dp", desc.getAttribute("android:layout_width"))
        assertEquals("最后一条消息的预览必须占用剩余宽度", "1", desc.getAttribute("android:layout_weight"))
        assertEquals("角标宽度必须由自己决定，好兼容一位/两位/99+", "wrap_content", badge!!.getAttribute("android:layout_width"))
        assertEquals(
            "时间宽度也必须由自己决定（不参与让位），否则会被挤成 0 宽",
            "wrap_content",
            byId("sessionTime")!!.getAttribute("android:layout_width"),
        )
    }

    /** 没有未读时不占位：默认 GONE；数字由适配器动态填入，布局里不写 android:text。 */
    @Test
    fun badgeIsGoneByDefaultAndHasNoHardcodedText() {
        val badge = byId("unreadBadge")
        assertNotNull("cell_private_session.xml 里找不到 unreadBadge", badge)
        badge!!
        assertEquals("没有未读时角标必须 GONE（GONE 才不占位）", "gone", badge.getAttribute("android:visibility"))
        assertEquals("布局里不许写死角标文案，值由适配器按未读数填入", "", badge.getAttribute("android:text"))
        assertEquals("角标必须单行", "1", badge.getAttribute("android:maxLines"))
    }

    /**
     * 适配器必须真的绑上这些 id，并且：
     * 1) 不再把角标拼进昵称的 Spannable（#397 的旧做法）；
     * 2) 绑定时按「私信名字跑马灯」开关决定昵称要不要滚（#490）；
     * 3) 角标开关默认开启。
     */
    @Test
    fun adapterBindsBadgeAndMarqueeSwitch() {
        assertTrue("找不到 ${adapter.path}", adapter.isFile)
        val src = adapter.readText()
        assertTrue("适配器必须绑定 R.id.unreadBadge，否则角标永远不可见", src.contains("R.id.unreadBadge"))
        assertFalse(
            "角标不能再拼进昵称的 Spannable：昵称 ellipsize 时它会被一起省略（反馈 #397）",
            src.contains("RadiusBackgroundSpan("),
        )
        assertTrue(
            "适配器必须在绑定时调 setMarqueeEnabled，否则名字换成跑马灯也没人开它（反馈 #490）",
            src.contains("setMarqueeEnabled("),
        )
        assertTrue(
            "跑马灯开关必须走 SharedPreferencesUtil.PRIVATE_MSG_NAME_MARQUEE，别在调用点写死字符串键",
            src.contains("SharedPreferencesUtil.PRIVATE_MSG_NAME_MARQUEE"),
        )
        assertTrue(
            "私信未读角标开关必须默认开启",
            src.contains("PRIVATE_MSG_UNREAD_BADGE_ENABLE, true"),
        )
    }

    /** 未读数文案超过 99 时截断为 99+。 */
    @Test
    fun formatUnreadCountCapsAt99Plus() {
        assertEquals("1", PrivateMsgSessionsAdapter.formatUnreadCount(1))
        assertEquals("12", PrivateMsgSessionsAdapter.formatUnreadCount(12))
        assertEquals("99", PrivateMsgSessionsAdapter.formatUnreadCount(99))
        assertEquals("99+", PrivateMsgSessionsAdapter.formatUnreadCount(100))
        assertEquals("99+", PrivateMsgSessionsAdapter.formatUnreadCount(999))
    }
}
