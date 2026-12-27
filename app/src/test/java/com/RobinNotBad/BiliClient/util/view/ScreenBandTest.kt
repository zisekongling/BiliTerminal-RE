package com.RobinNotBad.BiliClient.util.view

import com.RobinNotBad.BiliClient.util.view.ScreenProfile.Shape
import org.junit.Assert.*
import org.junit.Test

/**
 * 按带适配（`docs/display-samples.md` §7）的纯 JVM 边界：
 *
 * - [BandTraversal.collect] 决定「谁该吃 band」，这里钉死**不叠加**（一个区域只有一层吃 band）；
 * - [ScreenBand.horizontalFor] 决定「吃多少」，这里钉死它是 band 与用户「界面边距」的较大值。
 *
 * 落地部分（挂监听、量屏幕坐标、写 padding）要真机看，这里不碰。
 */
class ScreenBandTest {

    /** 假的控件树节点：类名 + 子节点 + 是否可见 + 是否手动豁免。 */
    private class Node(
        val name: String,
        val kids: List<Node> = emptyList(),
        val visible: Boolean = true,
        val exempt: Boolean = false
    )

    private fun collect(root: Node): List<String> {
        val out = ArrayList<Node>()
        BandTraversal.collect(
            root,
            { it.name },
            { it.visible },
            { it.exempt || BandTraversal.isFullBleed(it.name) },
            { it.kids },
            out
        )
        return out.map { it.name }
    }

    // ------------------------------------------------------------ 判定：不叠加

    @Test fun plainGroupShrinksAsOneBlock() {
        // 页面 > 顶栏（标题 + 两个按钮）：整块按顶栏自己的纵向区间收，不是每个字各收一次
        val topbar = Node("TopBar", listOf(Node("Title"), Node("Btn1"), Node("Btn2")))
        assertEquals(listOf("TopBar"), collect(topbar))
    }

    @Test fun leafIsTheTarget() {
        assertEquals(listOf("Text"), collect(Node("Text")))
    }

    @Test fun listRowsShrinkIndividuallyAndScrollerDoesNot() {
        // 列表：容器自己不吃 band，每一行按自己的纵向区间吃——首尾行窄、中间行宽
        val row1 = Node("Row1", listOf(Node("Title1"), Node("Sub1")))
        val row2 = Node("Row2", listOf(Node("Title2"), Node("Sub2")))
        val list = Node("androidx.recyclerview.widget.RecyclerView", listOf(row1, row2))
        assertEquals(listOf("Row1", "Row2"), collect(list))
    }

    @Test fun pageWithTopbarListAndBottomBar() {
        val page = Node("Page", listOf(
            Node("TopBar", listOf(Node("Title"))),
            Node("RecyclerView", listOf(Node("Row1"), Node("Row2"))),
            Node("BottomBar", listOf(Node("Btn")))
        ))
        // 页面根与列表容器都不吃（否则整页收一次、行再收一次就叠了两层）
        assertEquals(listOf("TopBar", "Row1", "Row2", "BottomBar"), collect(page))
    }

    @Test fun nestedScrollersDescendToInnermostRows() {
        val inner = Node("ScrollView", listOf(Node("Row")))
        val outer = Node("RecyclerView", listOf(Node("Header", listOf(Node("Title"))), inner))
        assertEquals(listOf("Header", "Row"), collect(outer))
    }

    @Test fun horizontalScrollerCountsAsPlainGroup() {
        // 横向滚动容器的子项各有自己的纵向区间，但它自己跨的纵向区间很窄，整块收即可
        val strip = Node("HorizontalScrollView", listOf(Node("Chip1"), Node("Chip2")))
        assertEquals(listOf("HorizontalScrollView"), collect(strip))
    }

    @Test fun videoSubtreeIsExemptAndParentDescends() {
        val frame = Node("Frame", listOf(Node("TextureView"), Node("ControlBar", listOf(Node("Play")))))
        // 画面铺满；含画面的父容器不能再整块收，否则会把画面一起收窄
        assertEquals(listOf("ControlBar"), collect(frame))
    }

    @Test fun manualExemptBehavesLikeVideo() {
        val frame = Node("Frame", listOf(Node("Backdrop", exempt = true), Node("Bar")))
        assertEquals(listOf("Bar"), collect(frame))
    }

    @Test fun invisibleSubtreeIsSkippedAndDoesNotBlockAncestor() {
        val frame = Node("Frame", listOf(Node("Gone", visible = false), Node("Shown")))
        // 不可见的整棵跳过；父容器照常整块收
        assertEquals(listOf("Frame"), collect(frame))
        assertEquals(emptyList<String>(), collect(Node("Gone", visible = false)))
    }

    @Test fun handledFlagDoesNotDependOnWhetherPaddingChanged() {
        // 「已处理」只看层级关系：就算算出来的内缩等于现有 padding（一个像素都不用动），
        // 父级也不能再收一次——这条靠 collect 的返回值保证，与落地实现无关
        val list = Node("RecyclerView", listOf(Node("Row")))
        val out = ArrayList<Node>()
        val flags = BandTraversal.collect(
            list, { it.name }, { true }, { false }, { it.kids }, out
        )
        assertEquals(BandTraversal.HANDLED or BandTraversal.SPECIAL, flags)
        assertEquals(1, out.size)
    }

    @Test fun scrollerClassNames() {
        assertTrue(BandTraversal.isVerticalScroller("androidx.recyclerview.widget.RecyclerView"))
        assertTrue(BandTraversal.isVerticalScroller("android.widget.ListView"))
        assertTrue(BandTraversal.isVerticalScroller("android.widget.ScrollView"))
        assertTrue(BandTraversal.isVerticalScroller("androidx.core.widget.NestedScrollView"))
        assertFalse(BandTraversal.isVerticalScroller("android.widget.HorizontalScrollView"))
        assertFalse(BandTraversal.isVerticalScroller("android.widget.LinearLayout"))
        assertTrue(BandTraversal.isFullBleed("android.view.TextureView"))
        assertTrue(BandTraversal.isFullBleed("android.view.SurfaceView"))
        assertFalse(BandTraversal.isFullBleed("android.widget.TextView"))
        // ScreenBand 只是转发，不另立一套
        assertEquals(BandTraversal.isVerticalScroller("RecyclerView"), ScreenBand.isVerticalScroller("RecyclerView"))
        assertEquals(BandTraversal.isFullBleed("TextureView"), ScreenBand.isFullBleed("TextureView"))
    }

    // ------------------------------------------------------------ 取值：band 与下界

    private val circle = ScreenProfile(466, 466, 0, Shape.CIRCLE, 6, 3, 6, 9)

    @Test fun middleOfCircleIsWiderThanTopEdge() {
        val floor = ScreenProfile.Horizontal(0, 0)
        val middle = ScreenBand.horizontalFor(circle, 220, 246, floor)
        val top = ScreenBand.horizontalFor(circle, 3, 40, floor)
        assertTrue("中部应比上沿宽得多", middle.left + 50 < top.left)
        assertEquals(middle.left, middle.right)
    }

    @Test fun userPaddingActsAsFloor() {
        val band = circle.band(220, 246)
        val floor = ScreenProfile.Horizontal(band.left + 20, band.right + 5)
        val got = ScreenBand.horizontalFor(circle, 220, 246, floor)
        // 用户显式设的留白是下限，band 不能把它收回去
        assertEquals(floor.left, got.left)
        assertEquals(floor.right, got.right)
    }

    @Test fun bandWinsWhenLargerThanFloor() {
        val floor = ScreenProfile.Horizontal(0, 0)
        val got = ScreenBand.horizontalFor(circle, 3, 40, floor)
        assertEquals(circle.band(3, 40).left, got.left)
    }

    @Test fun asymmetricProfileKeepsSidesApart() {
        val p = ScreenProfile(390, 450, 0, Shape.ROUNDED, 2, 4, 6, 8, listOf(60, 10, 0, 10))
        val got = ScreenBand.horizontalFor(p, 4, 30, ScreenProfile.Horizontal(0, 0))
        // 左上角 R60、右上角 R10：贴上沿的一段左边应明显宽于右边
        assertTrue("左侧应比右侧宽", got.left > got.right + 20)
    }

    @Test fun bandOutsideVisibleAreaIsClampedNotThrown() {
        // 列表行滚出屏幕上沿：夹进可视区后算，不抛
        val got = ScreenBand.horizontalFor(circle, -200, -100, ScreenProfile.Horizontal(0, 0))
        assertTrue(got.left >= circle.left)
    }
}
