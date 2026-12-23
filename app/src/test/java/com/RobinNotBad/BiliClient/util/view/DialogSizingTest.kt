package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 弹窗尺寸预算（26.10.20「低分辨率设备弹窗显示不全」）。
 *
 * 断言里用的像素值都是 380×380 / 320×320 表盘上 `uiautomator` 实测出来的真实高度：
 * 默认密度下标题 80 / 分隔线 2 / 固定底栏 88 / 提示行 66 / 一行 88（`dialog_item_min_height`）；
 * 「界面大小」调到 1.8 倍时这些值整体 ×1.8（标题 142 / 分隔线 4 / 底栏 158 / 提示 108 / 行 158）。
 */
class DialogSizingTest {

    /** 默认密度、无「界面边距」的 380×380 手表。 */
    private val parts380 = DialogSizing.Parts(
        padding = 0, title = 80, divider = 2, buttonBar = 88, hint = 66, minScroll = 88
    )

    /** 同上，但界面被「界面大小」放大到 1.8 倍（dp 全放大，屏幕还是 380×380）。 */
    private val parts380Zoom = DialogSizing.Parts(
        padding = 0, title = 142, divider = 4, buttonBar = 158, hint = 108, minScroll = 158
    )

    private val frame380 = DialogSizing.Frame(380, 380)

    @Test
    fun HWARC仅在危险确认时分隔按钮() {
        assertTrue(DialogSizing.needsSeparatedActions(true, "HUAWEI", "HWARC"))
        assertTrue(DialogSizing.needsSeparatedActions(true, "huawei", "hwarc"))
        assertFalse(DialogSizing.needsSeparatedActions(false, "HUAWEI", "HWARC"))
        assertFalse(DialogSizing.needsSeparatedActions(true, "HUAWEI", "HWGLL"))
        assertFalse(DialogSizing.needsSeparatedActions(true, "other", "HWARC"))
        assertFalse(DialogSizing.needsSeparatedActions(true, null, null))
    }

    @Test
    fun 堆叠的取消和移除放得下时仍固定在底部() {
        val stacked = parts380.copy(buttonBar = 176)
        assertFalse(DialogSizing.scrollSeparatedActions(stacked, 264))
        assertTrue(DialogSizing.scrollSeparatedActions(stacked, 263))
    }

    @Test
    fun 大字号小圆屏会让两行操作随正文滚动而非超出屏幕() {
        val box = DialogSizing.roundBox(DialogSizing.available(320, 320, 5, 3), 320)
        val stacked = parts380Zoom.copy(buttonBar = 316)
        assertTrue(DialogSizing.scrollSeparatedActions(stacked, box.heightBudget))
        val moved = stacked.copy(buttonBar = 0)
        val scrollContent = stacked.minScroll + stacked.buttonBar
        val viewport = DialogSizing.Frame(box.width, box.heightBudget)
        val plan = DialogSizing.plan(viewport, scrollContent, moved, box.width)
        assertTrue(plan.scrollHeight!! in 1 until scrollContent)
        assertTrue(DialogSizing.contentHeight(moved, plan, scrollContent) <= box.heightBudget)
    }

    // ---------- 可用区域与宽度 ----------

    @Test
    fun 可用区域等于屏幕扣掉界面边距() {
        // 圆屏适配（横 5% / 纵 3%）= 长按屏幕设置里的那档，与 BaseActivity 同一套整数算法
        val frame = DialogSizing.available(380, 380, 5, 3)
        assertEquals(DialogSizing.Frame(342, 358), frame)
    }

    @Test
    fun 界面边距百分比越界时按上下限夹() {
        // 负值当 0；超过 30% 按 30% 算（设置页输入框的上限也是 30）
        assertEquals(DialogSizing.Frame(380, 380), DialogSizing.available(380, 380, -5, 0))
        assertEquals(DialogSizing.Frame(152, 380), DialogSizing.available(380, 380, 200, 0))
    }

    @Test
    fun 弹窗宽度是可用宽度的九成() {
        assertEquals(342, DialogSizing.width(frame380))
        // 窗口永远不比可用宽度宽，再窄的屏也至少留 1px
        assertEquals(9, DialogSizing.width(DialogSizing.Frame(10, 10)))
        assertEquals(1, DialogSizing.width(DialogSizing.Frame(1, 1)))
    }

    @Test
    fun 高度预算是可用高度的九成四() {
        // 380 上留 23px：上下各约 11px 能点到「窗口外」（点空白取消靠它）
        assertEquals(357, DialogSizing.heightBudget(frame380))
        assertEquals(300, DialogSizing.heightBudget(DialogSizing.Frame(320, 320)))
        // 预算永远不会超过可用高度，再矮的屏也至少留 1px
        assertEquals(1, DialogSizing.heightBudget(DialogSizing.Frame(1, 1)))
    }

    // ---------- 正常屏幕：不改动 ----------

    @Test
    fun 放得下时一条都不舍也不撑高() {
        // 隐私说明正文自然高度 140px：80 + 2 + 140 + 88 + 66 = 376 ≤ 380
        val plan = DialogSizing.plan(frame380, natural = 140, parts = parts380)
        assertEquals(342, plan.width)
        assertFalse(plan.hideHint)
        assertFalse(plan.hideTitle)
        // null = wrap_content：以前固定撑到屏高 45%（171px），两三行正文下方留一大片空白
        assertNull(plan.scrollHeight)
    }

    @Test
    fun 长正文在正常屏幕上保留提示行并滚动() {
        // 236 + 88 ≤ 380，给正文留得出的滚动区够大 → 提示行留着（它正是用来告诉用户能滚）
        val plan = DialogSizing.plan(frame380, natural = 500, parts = parts380)
        assertFalse(plan.hideHint)
        assertFalse(plan.hideTitle)
        assertEquals(380 - 236, plan.scrollHeight)
    }

    @Test
    fun 手机宽屏不被撑到整屏宽() {
        val parts = DialogSizing.Parts(
            padding = 0, title = 120, divider = 3, buttonBar = 132, hint = 59, minScroll = 132
        )
        val plan = DialogSizing.plan(DialogSizing.Frame(1080, 1920), natural = 224, parts = parts)
        assertEquals(972, plan.width)
        assertNull(plan.scrollHeight)
    }

    // ---------- 低分辨率：本次修的正是这里 ----------

    @Test
    fun 三百二十的表盘舍掉提示行就能全放下() {
        // 320 上：236 + 122 > 320，可舍掉 66px 的提示行后 292 ≤ 320
        val plan = DialogSizing.plan(DialogSizing.Frame(320, 320), natural = 122, parts = parts380)
        assertEquals(288, plan.width)
        assertTrue(plan.hideHint)
        assertFalse(plan.hideTitle)
        assertNull(plan.scrollHeight)
    }

    @Test
    fun 三百的表盘同样靠舍提示行收口() {
        // 300 上：236 + 122 > 300，舍掉提示行后 292 ≤ 300（旧实现要 353px，底部按钮与提示行都落到屏外）
        val plan = DialogSizing.plan(DialogSizing.Frame(300, 300), natural = 122, parts = parts380)
        assertTrue(plan.hideHint)
        assertNull(plan.scrollHeight)
    }

    @Test
    fun 二百四十的表盘连标题一起舍() {
        // 240 上：连 170 都放不下 122+170=292 > 240 → 只剩底栏 88 时 122+88=210 ≤ 240
        val plan = DialogSizing.plan(DialogSizing.Frame(240, 240), natural = 122, parts = parts380)
        assertTrue(plan.hideHint)
        assertTrue(plan.hideTitle)
        assertNull(plan.scrollHeight)
    }

    @Test
    fun 界面放大一八倍时只保底栏和可滚动的正文() {
        // 380×380 放大 1.8 倍：仅标题+底栏+提示行就 412 > 380，旧实现把底栏挤成 63px、提示行整个消失
        val plan = DialogSizing.plan(frame380, natural = 400, parts = parts380Zoom)
        assertTrue(plan.hideHint)
        assertTrue(plan.hideTitle)
        assertEquals(380 - 158, plan.scrollHeight)
    }

    @Test
    fun 滚动区高度不会被算成负数() {
        // 连底栏都比屏幕高（界面放大到离谱）：只能给 0，不能给负值（会把布局撑乱）
        val parts = DialogSizing.Parts(
            padding = 0, title = 200, divider = 0, buttonBar = 400, hint = 0, minScroll = 200
        )
        val plan = DialogSizing.plan(DialogSizing.Frame(320, 320), natural = 50, parts = parts)
        assertEquals(0, plan.scrollHeight)
    }

    @Test
    fun 方案里的宽度永远等于宽度函数的结果() {
        val frames = listOf(
            DialogSizing.Frame(380, 380),
            DialogSizing.Frame(320, 320),
            DialogSizing.Frame(1080, 1920),
            DialogSizing.Frame(1, 1)
        )
        frames.forEach { frame ->
            assertEquals(DialogSizing.width(frame), DialogSizing.plan(frame, 0, parts380).width)
        }
    }

    // ---------- 加上高度预算后：整体一定收在屏内 ----------

    @Test
    fun 三百八的表盘按高度预算收口且不超屏() {
        // 380×380 真实跑下来的那一帧：正文自然高 600 > 能给的 121，弹窗整体 357 ≤ 380
        val budget = DialogSizing.Frame(380, DialogSizing.heightBudget(frame380))
        val plan = DialogSizing.plan(budget, natural = 600, parts = parts380)
        assertFalse(plan.hideHint)
        assertFalse(plan.hideTitle)
        assertEquals(357 - 236, plan.scrollHeight)
        // 固定行 + 滚动区 = 预算高度，不会把底栏/提示行挤到屏外
        assertEquals(budget.height, 236 + plan.scrollHeight!!)
    }

    @Test
    fun 界面放大一八倍时加上预算也不超屏() {
        // 380×380 放大 1.8 倍：标题 + 底栏 + 提示行 412 已经比 357 的预算还高，
        // 全让位后只剩底栏 158 + 正文 199 = 357，底栏永远在屏内
        val budget = DialogSizing.Frame(380, DialogSizing.heightBudget(frame380))
        val plan = DialogSizing.plan(budget, natural = 1573, parts = parts380Zoom)
        assertTrue(plan.hideHint)
        assertTrue(plan.hideTitle)
        assertEquals(357 - 158, plan.scrollHeight)
    }

    // ---------- 圆屏：弹窗四角必须落在表盘圆内 ----------

    @Test
    fun 圆屏硬判据就是勾股定理() {
        // 内接正方形（260×260 在 380 圆上）在圈里；常规的 0.9 × 0.94 在圈外
        assertTrue(DialogSizing.fitsInRoundScreen(260, 260, 380))
        assertFalse(DialogSizing.fitsInRoundScreen(307, 336, 380))
    }

    @Test
    fun 圆屏窗口框按内接矩形收窄() {
        // 380 表盘 + 圆屏适配（横 5% / 纵 3%）：可用 342×358 → 常规 307×336 在圆外
        val frame = DialogSizing.available(380, 380, 5, 3)
        val box = DialogSizing.roundBox(frame, 380)
        // 有效直径 380 × 0.97 = 368 → 内接正方形边长 368 / √2 = 260
        assertEquals(260, box.width)
        assertEquals(260, box.heightBudget)
        assertTrue(DialogSizing.fitsInRoundScreen(box.width, box.heightBudget, 380))
        // 没有边距时同样收在内接正方形里
        val plain = DialogSizing.roundBox(frame380, 380)
        assertEquals(260, plain.width)
        assertEquals(260, plain.heightBudget)
        assertTrue(DialogSizing.fitsInRoundScreen(plain.width, plain.heightBudget, 380))
    }

    @Test
    fun 圆屏窗口框在常见表盘尺寸与边距下都在圆内() {
        // 圆形手表实测尺寸 320/360/380/400/450/466 + 边距 0/5/15/30 全组合
        for (d in intArrayOf(320, 360, 380, 400, 450, 466)) {
            for (pad in intArrayOf(0, 5, 15, 30)) {
                val frame = DialogSizing.available(d, d, pad, pad)
                val box = DialogSizing.roundBox(frame, d)
                assertTrue(
                    "直径 $d、边距 $pad%：${box.width}×${box.heightBudget} 落在圆外",
                    DialogSizing.fitsInRoundScreen(box.width, box.heightBudget, d)
                )
                // 再窄也不能把窗口收成 0：布局会直接看不见
                assertTrue(box.width >= 1 && box.heightBudget >= 1)
                // 不会因为"圆屏"反而比常规宽度还宽
                assertTrue(box.width <= DialogSizing.width(frame))
            }
        }
    }

    @Test
    fun 圆屏方案用收回来的宽度而不是重新算一遍() {
        // 长按缓存视频那条菜单：标题 80 + 5 行 + 提示行，是全屏最高的二级菜单
        val frame = DialogSizing.available(380, 380, 5, 3)
        val box = DialogSizing.roundBox(frame, 380)
        val budget = DialogSizing.Frame(box.width, box.heightBudget)
        val plan = DialogSizing.plan(budget, natural = 440, parts = parts380, windowWidth = box.width)
        // 不显式传宽度的话这里会退回 0.9 × 260 = 234，把收窄又算了一遍
        assertEquals(260, plan.width)
        // 260 的高度塞不下「标题 + 5 行 + 提示行」→ 让位提示行后正文滚动，整体仍收在圆内
        assertTrue(plan.hideHint)
        assertTrue(plan.scrollHeight!! > 0)
        assertEquals(box.heightBudget, 170 + plan.scrollHeight!!)
    }

    // ---------- 软键盘：预算必须收到键盘上沿以上（26.11.16「输入弹窗没有确定键」） ----------

    /** 380×380 上「面板至少值得收」的高度：padding 0 + 按钮区 88 + 一个条目 88。 */
    private val minUsable380 = parts380.padding + parts380.buttonBar + parts380.minScroll

    @Test
    fun 键盘没弹时预算原样返回() {
        // imeBottomPx = 0 是常态（非输入型弹窗、或键盘已收起），一分都不许动
        assertEquals(
            357,
            DialogSizing.budgetAboveIme(357, 380, 0, minUsable380)
        )
        // 负值同样当「没弹」，避免 insets 上报异常值时把面板压小
        assertEquals(
            357,
            DialogSizing.budgetAboveIme(357, 380, -30, minUsable380)
        )
    }

    @Test
    fun 键盘弹起后预算收到键盘上沿以上() {
        // 380×380 表盘，键盘占掉底部 120px：可见 260 < 预算 357 → 收到 260
        assertEquals(260, DialogSizing.budgetAboveIme(357, 380, 120, minUsable380))
        // 键盘只盖住一点点（可见 320 仍比预算矮）也要收
        assertEquals(320, DialogSizing.budgetAboveIme(357, 380, 60, minUsable380))
        // 键盘矮到可见区比预算还高：预算不必变
        assertEquals(357, DialogSizing.budgetAboveIme(357, 380, 10, minUsable380))
    }

    @Test
    fun 键盘大到连按钮区都放不下时放弃收缩() {
        // 466×466 + 系统键盘（实测 306px）：可见 160 连「按钮区 88 + 一行 88」都放不下，
        // 硬收只会把输入框压成 0 高。此时原样返回，等用户收起键盘——不制造新问题。
        assertEquals(438, DialogSizing.budgetAboveIme(438, 466, 306, 176))
        // ime insets 异常（比屏幕还高）时也不能把预算算成 0
        assertEquals(438, DialogSizing.budgetAboveIme(438, 466, 600, 176))
    }

    @Test
    fun 收到键盘上沿后整块面板恰好填满预算() {
        // 端到端：预算 260、输入框自然高 300 → 舍提示行、正文滚动，面板总高恰好 = 预算，
        // 按钮行永远压在键盘上沿以上（这就是用户反馈里缺「确定」的那一行）
        val budget = DialogSizing.Frame(
            DialogSizing.width(frame380),
            DialogSizing.budgetAboveIme(357, 380, 120, minUsable380)
        )
        val plan = DialogSizing.plan(budget, natural = 300, parts = parts380)
        assertTrue(plan.hideHint)
        assertFalse(plan.hideTitle)
        assertEquals(90, plan.scrollHeight)
        assertEquals(
            budget.height,
            parts380.padding + parts380.title + parts380.divider +
                plan.scrollHeight!! + parts380.buttonBar
        )
        // 滚动区至少还有一个条目高，不然输入框会整个看不见
        assertTrue(plan.scrollHeight!! >= parts380.minScroll)
    }

    // ---------- 面板最终高度（26.12.05 反馈 #421） ----------

    @Test
    fun 固定行高度按该留的算_按钮区永远保留() {
        // 全留：内边距 + 标题 + 分割线 + 按钮区 + 提示行
        assertEquals(
            parts380.padding + parts380.title + parts380.divider + parts380.buttonBar + parts380.hint,
            DialogSizing.fixedHeight(parts380, hideTitle = false, hideHint = false)
        )
        // 标题与提示行都让位时，剩下的必须只有内边距 + 按钮区：按钮区是唯一不会因为放不下
        // 而被舍弃的那一段（用户唯一的出路）。
        assertEquals(
            parts380.padding + parts380.buttonBar,
            DialogSizing.fixedHeight(parts380, hideTitle = true, hideHint = true)
        )
    }

    @Test
    fun 面板高度把按钮区算进去_装不下时恰好等于预算() {
        // 装得下：滚动区按自然高度收着，面板 = 固定行 + 自然高度
        val wrap = DialogSizing.plan(frame380, natural = 100, parts = parts380)
        assertNull(wrap.scrollHeight)
        assertEquals(
            parts380.title + parts380.divider + parts380.buttonBar + parts380.hint + 100,
            DialogSizing.contentHeight(parts380, wrap, natural = 100)
        )
        // 装不下：滚动区拿走剩余高度，面板总高恰好等于预算，按钮区就在预算里
        val budget = DialogSizing.Frame(DialogSizing.width(frame380), 357)
        val tight = DialogSizing.plan(budget, natural = 900, parts = parts380)
        assertEquals(357, DialogSizing.contentHeight(parts380, tight, natural = 900))
        assertTrue(tight.scrollHeight!! >= parts380.minScroll)
    }

    @Test
    fun 按钮区高度为零时面板不会跟着变矮() {
        // 反例钉死：同一条正文、同一份预算，按钮区 0 与 88 差出来的就是按钮区那一行。
        // 修复前这个差值会被「面板按内容 wrap」吞掉，表现正是 #421 截图里
        // 「面板刚好收在正文下面、按钮整块不见」。
        val noBar = DialogSizing.Parts(
            padding = 0, title = 80, divider = 2, buttonBar = 0, hint = 0, minScroll = 88
        )
        val budget = DialogSizing.Frame(342, 357)
        val planNoBar = DialogSizing.plan(budget, natural = 900, parts = noBar)
        val planWithBar = DialogSizing.plan(budget, natural = 900, parts = parts380)
        assertEquals(
            parts380.buttonBar + parts380.hint,
            planNoBar.scrollHeight!! - planWithBar.scrollHeight!!
        )
    }
}
