package com.RobinNotBad.BiliClient.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 「长昵称把未读角标挤没」防回归（反馈 #397，OPPO Watch SE 圆屏 + 系统缩放 0.87）。
 *
 * 根因不是角标画得太小，而是它原先根本不是独立的 View：它被拼进昵称的 Spannable
 * （`PrivateMsgSessionsAdapter` 里那个 `RadiusBackgroundSpan`），而昵称是
 * `singleLine` + `ellipsize="end"` 的，名字一长，角标跟着一起被省略，界面上只剩一竖。
 *
 * 所以这里守的是「结构」，不是像素：
 * 1) 角标必须是条目右端独立的一列，不能落在昵称的子树里，也不能跑进昵称那一行；
 * 2) 昵称自己必须被宽度约束（`0dp` + `weight=1` + `ellipsize="end"`），长名字只省略自己；
 * 3) 预览让位（`weight=1`）、角标不让（`wrap_content`）；没有未读时 `GONE`，不占位。
 *
 * 纯 JVM 单测，Gradle 单测的工作目录是 `app/`，直接读 `src/main/res` 与 `src/main/java`。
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

    /** 昵称被宽度约束、单行省略：名字再长也只省略自己，撑不开也挤不走右边。 */
    @Test
    fun userNameIsConstrainedAndEllipsized() {
        val name = byId("userName")
        assertNotNull("cell_private_session.xml 里找不到 userName", name)
        name!!
        assertEquals("昵称宽度必须由布局分配（0dp + weight=1），不能靠 wrap_content 撑开", "0dp", name.getAttribute("android:layout_width"))
        assertEquals("昵称必须占用剩余宽度", "1", name.getAttribute("android:layout_weight"))
        assertEquals("昵称超长必须省略", "end", name.getAttribute("android:ellipsize"))
        assertEquals("昵称必须单行", "true", name.getAttribute("android:singleLine"))
    }

    /** 时间仍贴在昵称右侧那一行（#295 的排布不能被 #397 挤掉）。 */
    @Test
    fun sessionTimeStillSharesTheNameRow() {
        val name = byId("userName")
        val time = byId("sessionTime")
        assertNotNull("cell_private_session.xml 里找不到 sessionTime", time)
        assertEquals(
            "sessionTime 必须与 userName 在同一个水平容器里（时间贴右、昵称让位）",
            name!!.parentNode,
            time!!.parentNode,
        )
        assertEquals("没有 session_ts 的会话不显示时间", "gone", time.getAttribute("android:visibility"))
    }

    /** 角标是独立的一列：不在昵称子树里，也不与时间共用一行。 */
    @Test
    fun unreadBadgeIsIndependentColumn() {
        val name = byId("userName")
        val time = byId("sessionTime")
        val badge = byId("unreadBadge")
        assertNotNull("cell_private_session.xml 里找不到 unreadBadge", badge)
        badge!!
        assertTrue("unreadBadge 必须是 TextView", badge.tagName.endsWith("TextView"))
        assertFalse(
            "unreadBadge 不能落在 userName 的子树里：那样又会被昵称的 ellipsize 一起省略",
            badge in all(name!!),
        )
        assertFalse(
            "unreadBadge 不能与 sessionTime 挤在同一行：那一行已经要放昵称了",
            badge.parentNode === time!!.parentNode,
        )
    }

    /** 预览让位、角标不让：预览 0dp + weight=1，角标 wrap_content，两者同一行。 */
    @Test
    fun previewYieldsWidthAndBadgeDoesNot() {
        val desc = byId("userDesc")
        val badge = byId("unreadBadge")
        assertNotNull("cell_private_session.xml 里找不到 userDesc", desc)
        desc!!
        assertEquals("最后一条消息的预览必须让位（0dp）", "0dp", desc.getAttribute("android:layout_width"))
        assertEquals("最后一条消息的预览必须占用剩余宽度", "1", desc.getAttribute("android:layout_weight"))
        assertEquals("角标宽度必须由自己决定，不能被预览挤掉", "wrap_content", badge!!.getAttribute("android:layout_width"))
        assertEquals(
            "userDesc 与 unreadBadge 必须是同一个水平 LinearLayout 的兄弟（预览让位、角标贴右）",
            desc.parentNode,
            badge.parentNode,
        )
    }

    /** 没有未读时不占位：默认 GONE；文案从 strings.xml 取，布局里不写 android:text。 */
    @Test
    fun badgeIsGoneByDefaultAndTextComesFromResources() {
        val badge = byId("unreadBadge")
        assertNotNull("cell_private_session.xml 里找不到 unreadBadge", badge)
        badge!!
        assertEquals("没有未读时角标必须 GONE（GONE 才不占位，INVISIBLE 会留一段空白）", "gone", badge.getAttribute("android:visibility"))
        assertEquals("布局里不许写死角标文案，值由适配器从 strings.xml 取", "", badge.getAttribute("android:text"))
        assertEquals("角标必须单行", "1", badge.getAttribute("android:maxLines"))
    }

    /** 适配器必须真的绑上这个 id，并且不再把角标拼进昵称的 Spannable（#397 的旧做法）。 */
    @Test
    fun adapterBindsBadgeViewInsteadOfSpanningTheName() {
        assertTrue("找不到 ${adapter.path}", adapter.isFile)
        val src = adapter.readText()
        assertTrue("适配器必须绑定 R.id.unreadBadge，否则角标永远不可见", src.contains("R.id.unreadBadge"))
        assertFalse(
            "角标不能再拼进昵称的 Spannable：昵称 ellipsize 时它会被一起省略（反馈 #397）",
            src.contains("RadiusBackgroundSpan("),
        )
    }

    /** 角标文案必须存在于 values/strings.xml（用户可见文案不许硬编码在代码里）。 */
    @Test
    fun badgeTextExistsInStringsXml() {
        assertTrue("找不到 ${strings.path}", strings.isFile)
        val text = strings.readText()
        val key = "text_private_session_unread_badge"
        val value = Regex("<string name=\"$key\"[^>]*>([^<]*)</string>").find(text)?.groupValues?.get(1)
        assertNotNull("values/strings.xml 缺少 $key", value)
        assertTrue("$key 不能是空串", value!!.isNotBlank())
    }
}
