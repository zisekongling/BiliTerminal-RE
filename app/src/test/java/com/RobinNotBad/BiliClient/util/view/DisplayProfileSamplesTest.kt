package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * 屏幕样本的 L1 纯 JVM 几何布局单测：每个样本一个参数（契约 `docs/display-samples.md` §6 / §7）。
 *
 * 这里只做「样本 + 规则」的自洽性验证，不碰 `android.*`，不联网，CI 可离线跑。
 * 规则与 `scripts/display_profile_preview.py` 共用 `layout-rules.json`，改规则先改契约 §7。
 *
 * 每个样本的 `expect.notes` 写清这个用例要防什么；失败时先看那条备注再改规则或样本。
 */
@RunWith(Parameterized::class)
class DisplayProfileSamplesTest(
    /** 清单里的相对路径，如 `watches/circle-466.json`。 */
    private val path: String,
    /** 样本原文（由清单一次性读出，避免每个用例重复读资源）。 */
    private val text: String
) {

    private val sample: DisplayProfileSample by lazy {
        DisplayProfileLoader.parse(text, path, RULES)
    }

    // ------------------------------------------------------------ 格式

    @Test
    fun `样本格式符合契约六`() {
        val s = sample
        val stem = path.substringAfterLast('/').removeSuffix(".json")
        val parent = path.substringBeforeLast('/', "")
        assertEquals("name 必须等于文件名（不含扩展名）", stem, s.name)
        assertEquals("category 必须等于所在目录名", parent, s.category)
        assertTrue("category 必须是契约里的四类之一", s.category in RULES.categories)
        assertTrue("source 必须是契约里的来源之一", s.source in RULES.sources)
        assertTrue("expect.notes 必须写清这个用例要防什么", s.expect.notes.isNotBlank())
        assertTrue("expect.scenarios 不能为空", s.expect.scenarios.isNotEmpty())
        assertTrue("index.txt 必须列出 $path", path in DisplayProfileLoader.indexPaths())
        if (s.invalid) {
            assertTrue(
                "非法样本必须写 invalidReason 说明为什么非法",
                !s.expect.invalidReason.isNullOrBlank()
            )
        }
        // 阈值防呆：样本可以自定阈值，但不得低于人类可读下限
        val thresholds = RULES.thresholds(s.expect)
        assertTrue(
            "minUsableWidthPx=${thresholds.minUsableWidthPx} 低于下限 24",
            thresholds.minUsableWidthPx >= 24
        )
        assertTrue(
            "minRowHeightPx=${thresholds.minRowHeightPx} 低于下限 12",
            thresholds.minRowHeightPx >= 12
        )
        assertTrue(
            "minTextWidthPx=${thresholds.minTextWidthPx} 低于下限 24",
            thresholds.minTextWidthPx >= 24
        )
        assertTrue("textInsetPx 必须是正数", thresholds.textInsetPx > 0)
    }

    @Test
    fun `清单路径读出来的样本与参数一致`() {
        // 走一遍「按清单路径读 classpath 资源」的路径，顺带校验 name / category 与路径一致
        assertEquals("按清单路径重新读取的样本必须与参数一致", sample, DisplayProfileLoader.load(path, RULES))
    }

    // ------------------------------------------------------------ 语义与几何

    @Test
    fun `几何与语义自洽`() {
        val report = DisplayProfileLayout.checkSample(sample, RULES)
        assertTrue(
            "样本不自洽：" + report.errors.joinToString("；"),
            report.errors.isEmpty()
        )
    }

    @Test
    fun `场景标签真的成立`() {
        val errors = DisplayProfileLayout.checkScenarios(sample, RULES)
        assertTrue("场景语义不成立：" + errors.joinToString("；"), errors.isEmpty())
    }

    @Test
    fun `编码往返与旋转档位一致`() {
        val p = sample.profile
        assertTrue("encode() 不能为空串", p.encode().isNotEmpty())
        if (sample.invalid) {
            // 故意测异常配置：必须被拒绝，而不是悄悄变成某个合法配置
            assertNull("非法配置 decode(encode()) 必须返回 null", ScreenProfile.decode(p.encode()))
            return
        }
        assertEquals("decode(encode()) 往返必须一致", p, ScreenProfile.decode(p.encode()))
        assertEquals("atRotation(自身档位) 必须恒等", p, p.atRotation(p.rotation))
        if (p.rotation !in 0..3) return
        // 转一档：宽高互换、四边按 left←top / top←right / right←bottom / bottom←left 轮换、radii 左移一位
        val next = p.atRotation((p.rotation + 1) % 4)
        assertEquals("转一档后宽度必须等于原高度", p.height, next.width)
        assertEquals("转一档后高度必须等于原宽度", p.width, next.height)
        assertEquals("转一档后 left 必须等于原 top", p.top, next.left)
        assertEquals("转一档后 top 必须等于原 right", p.right, next.top)
        assertEquals("转一档后 right 必须等于原 bottom", p.bottom, next.right)
        assertEquals("转一档后 bottom 必须等于原 left", p.left, next.bottom)
        assertEquals("转一档后 radii 必须左移一位", p.radii.drop(1) + p.radii.first(), next.radii)
        assertEquals("转一档后 shape 不变", p.shape, next.shape)
        assertEquals("转一档后 rotation 必须 +1", (p.rotation + 1) % 4, next.rotation)
        // 连转四档回到自身
        var q = p
        repeat(4) { q = q.atRotation((q.rotation + 1) % 4) }
        assertEquals("连转四档必须回到自身", p, q)
    }

    // ------------------------------------------------------------ 控件边界（契约 §7）

    @Test
    fun `控件矩形落在 band 横向区间与校准纵向区间内`() {
        if (sample.invalid) return
        val (result, violations) = DisplayProfileLayout.checkGeometry(sample.profile, RULES, sample.expect)
        assertTrue("规则文件自相矛盾：" + result.errors.joinToString("；"), result.errors.isEmpty())
        assertEquals(
            "规则文件里的控件必须都出现在页面上",
            RULES.controls.keys.toSet(),
            result.rects.keys.toSet()
        )
        val expected = sample.expect.expectOutOfBounds.toSet()
        for ((id, rect) in result.rects) {
            if (id in expected) continue
            val mine = violations.filter { it.control == id }
            assertTrue(
                "$id 越界或不可用：" + mine.joinToString("；") { it.kind + "：" + it.detail },
                mine.isEmpty()
            )
            assertTrue("$id 纵向区间必须落在校准纵向可视区内", rect.verticalOk)
            val ctl = RULES.controls.getValue(id)
            if (ctl.source == "band") {
                assertTrue(
                    "$id 横向 [${rect.xLeft},${rect.xRight}] 必须落在 band 区间 " +
                        "[${sample.profile.left},${sample.profile.width - sample.profile.right}] 内",
                    rect.xLeft >= sample.profile.left &&
                        rect.xRight <= sample.profile.width - sample.profile.right
                )
            } else {
                assertTrue(
                    "$id 横向 [${rect.xLeft},${rect.xRight}] 必须落在 safe() 框 " +
                        "[${result.safe.left},${sample.profile.width - result.safe.right}] 内",
                    rect.xLeft >= result.safe.left &&
                        rect.xRight <= sample.profile.width - result.safe.right
                )
            }
            assertTrue(
                "$id 矩形不能退化（宽 ${rect.xRight - rect.xLeft}、高 ${rect.yBottom - rect.yTop}）",
                rect.xRight > rect.xLeft && rect.yBottom > rect.yTop
            )
        }
    }

    @Test
    fun `列表首尾行可读`() {
        if (sample.invalid) return
        val thresholds = RULES.thresholds(sample.expect)
        val (result, _) = DisplayProfileLayout.checkGeometry(sample.profile, RULES, sample.expect)
        val expected = sample.expect.expectOutOfBounds.toSet()
        for (id in listOf("listFirstRow", "listLastRow")) {
            if (id in expected) continue
            val rect = result.rects.getValue(id)
            val rowHeight = rect.yBottom - rect.yTop
            assertTrue(
                "$id 行高 $rowHeight 小于最小可读高度 ${thresholds.minRowHeightPx}",
                rowHeight >= thresholds.minRowHeightPx
            )
            val textWidth = rect.xRight - rect.xLeft - 2 * thresholds.textInsetPx
            assertTrue(
                "$id 文字宽度 $textWidth 小于阈值 ${thresholds.minTextWidthPx}",
                textWidth >= thresholds.minTextWidthPx
            )
            val leftGap = rect.xLeft + thresholds.textInsetPx - sample.profile.left
            assertTrue("$id 文字贴到可视区左缘（间隙 $leftGap）", leftGap >= thresholds.textInsetPx)
            val rightGap = sample.profile.width - sample.profile.right - (rect.xRight - thresholds.textInsetPx)
            assertTrue("$id 文字贴到可视区右缘（间隙 $rightGap）", rightGap >= thresholds.textInsetPx)
        }
    }

    @Test
    fun `极小屏与极端长宽比仍有可用宽度`() {
        if (sample.invalid) return
        val thresholds = RULES.thresholds(sample.expect)
        val (result, _) = DisplayProfileLayout.checkGeometry(sample.profile, RULES, sample.expect)
        val expected = sample.expect.expectOutOfBounds.toSet()
        for ((id, rect) in result.rects) {
            if (id in expected) continue
            assertTrue(
                "$id 可用宽度 ${rect.availableWidth} 小于阈值 ${thresholds.minUsableWidthPx}",
                rect.availableWidth >= thresholds.minUsableWidthPx
            )
        }
    }

    @Test
    fun `有形状切割的样本必须真的需要 band 收进形状`() {
        if (sample.invalid) return
        val p = sample.profile
        val shaped = p.shape == ScreenProfile.Shape.CIRCLE ||
            p.shape == ScreenProfile.Shape.ELLIPSE ||
            p.radii.any { it > 0 }
        if (!shaped) return
        assertTrue(
            "这个样本声称有形状切割，但没有任何 band 控件需要收进形状（样本失去意义）",
            DisplayProfileLayout.needsBand(sample, RULES)
        )
    }

    // ------------------------------------------------------------ 旋转配对

    @Test
    fun `旋转配对档位与 insets 换算一致`() {
        val pair = sample.expect.rotationPair
        if (pair.isNullOrBlank()) return
        val partner = partnerOf(pair)
        assertNotNull("rotationPair 指向不存在的样本 $pair", partner)
        val other = partner!!
        assertEquals("rotationPair 必须双向指回", sample.name, other.expect.rotationPair)
        assertEquals("配对样本必须同属一类", sample.category, other.category)
        assertTrue(
            "配对样本必须是不同旋转档位（${sample.profile.rotation} / ${other.profile.rotation}）",
            sample.profile.rotation != other.profile.rotation
        )
        assertEquals(
            "atRotation(${other.profile.rotation}) 必须等于对方几何",
            other.profile,
            sample.profile.atRotation(other.profile.rotation)
        )
        assertEquals(
            "insets 必须按同一旋转换算",
            other.insets,
            rotateInsets(sample.insets, other.profile.rotation - sample.profile.rotation)
        )
    }

    // ------------------------------------------------------------ 工具

    private fun partnerOf(name: String): DisplayProfileSample? {
        val partnerPath = DisplayProfileLoader.indexPaths().firstOrNull {
            it.substringAfterLast('/').removeSuffix(".json") == name
        } ?: return null
        return DisplayProfileLoader.load(partnerPath, RULES)
    }

    /** 与预览工具 `_rotate_insets` 同一套换算：每档 left←top、top←right、right←bottom、bottom←left。 */
    private fun rotateInsets(insets: RoundInsets.Insets, steps: Int): RoundInsets.Insets {
        var cur = insets
        repeat(Math.floorMod(steps, 4)) {
            cur = RoundInsets.Insets(cur.top, cur.right, cur.bottom, cur.left)
        }
        return cur
    }

    companion object {
        private val RULES = DisplayProfileLoader.rules()

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun samples(): List<Array<Any>> =
            DisplayProfileLoader.indexTexts(RULES).map { arrayOf<Any>(it.first, it.second) }
    }
}
