package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 覆盖矩阵：样本集合必须覆盖契约要求的全部场景，**缺一个就失败**。
 *
 * 这条测试是防「样本被误删」的闸门：删样本、改 `index.txt`、把规则文件里的必测场景删掉，
 * 都会在这里红掉。规则与 `scripts/display_profile_preview.py --check` 的目录级校验同一套口径。
 */
class DisplayProfileCoverageTest {

    private val rules = DisplayProfileLoader.rules()
    private val samples = DisplayProfileLoader.loadAll(rules)

    // ------------------------------------------------------------ 清单

    @Test
    fun `样本清单与实际文件一致`() {
        val index = DisplayProfileLoader.indexPaths()
        assertTrue("index.txt 不能为空", index.isNotEmpty())
        assertEquals("index.txt 不能有重复项", index.size, index.toSet().size)
        val actual = DisplayProfileLoader.listResourceFiles()
        if (actual == null) {
            // 打成 jar 之后列不了目录：退化成「清单里每个路径都读得到」
            for (path in index) {
                assertNotNull(
                    "classpath 里读不到 $path",
                    DisplayProfileLoader.resourceText("${DisplayProfileLoader.ROOT}/$path")
                )
            }
        } else {
            assertEquals(
                "index.txt 与实际文件不一致（漏列或多列都会让样本悄悄失去回归能力）",
                actual.sorted(),
                index.sorted()
            )
        }
    }

    @Test
    fun `样本名唯一且与路径一致`() {
        val names = samples.map { it.name }
        assertEquals("样本名重复：" + names.groupingBy { it }.eachCount().filter { it.value > 1 }.keys,
            names.size, names.toSet().size)
        for (sample in samples) {
            val stem = sample.path.substringAfterLast('/').removeSuffix(".json")
            val parent = sample.path.substringBeforeLast('/', "")
            assertEquals("${sample.path}：name 必须等于文件名", stem, sample.name)
            assertEquals("${sample.path}：category 必须等于所在目录名", parent, sample.category)
        }
    }

    @Test
    fun `四个类别都有样本`() {
        for (category in rules.categories) {
            assertTrue("目录 $category 一个样本都没有", samples.any { it.category == category })
        }
    }

    @Test
    fun `样本总数不少于二十四个`() {
        assertTrue("样本只有 ${samples.size} 个，至少要 24 个", samples.size >= 24)
    }

    // ------------------------------------------------------------ 场景矩阵

    @Test
    fun `必测场景一个都不能缺`() {
        val counts = HashMap<String, Int>()
        for (sample in samples) {
            for (tag in sample.scenarios) counts[tag] = (counts[tag] ?: 0) + 1
        }
        // 契约要求必测的场景：规则文件不许删，样本集合不许缺
        for (tag in MUST_COVER) {
            assertTrue("规则文件漏了必测场景 $tag", tag in rules.requiredScenarios)
            assertTrue(
                "样本集合缺场景 $tag（覆盖矩阵被破坏，回归能力下降）",
                (counts[tag] ?: 0) >= 1
            )
        }
        for (tag in rules.requiredScenarios) {
            assertTrue("场景 $tag 没有定义语义（规则文件不完整）", rules.scenarioRules.containsKey(tag))
            assertTrue("规则文件要求的场景 $tag 没有任何样本", (counts[tag] ?: 0) >= 1)
        }
        // 样本用到的每个标签都必须有语义，否则 checkScenarios 会直接抛
        for (tag in counts.keys) {
            assertTrue("样本用到了未定义语义的场景 $tag", rules.scenarioRules.containsKey(tag))
        }
    }

    @Test
    fun `极小屏两种尺寸都要有`() {
        assertTrue(
            "缺 240×240 极小屏样本",
            samples.any {
                it.profile.width == 240 && it.profile.height == 240 && "tiny-screen" in it.scenarios
            }
        )
        assertTrue(
            "缺 320×320 极小屏样本",
            samples.any {
                it.profile.width == 320 && it.profile.height == 320 && "tiny-screen" in it.scenarios
            }
        )
    }

    @Test
    fun `466 圆屏与两档词典笔横屏都要有`() {
        assertTrue(
            "缺 466×466 圆屏样本",
            samples.any {
                it.profile.width == 466 && it.profile.height == 466 &&
                    it.profile.shape == ScreenProfile.Shape.CIRCLE
            }
        )
        assertTrue(
            "缺 640×160 词典笔横屏样本",
            samples.any { it.profile.width == 640 && it.profile.height == 160 }
        )
        assertTrue(
            "缺 800×240 词典笔横屏样本",
            samples.any { it.profile.width == 800 && it.profile.height == 240 }
        )
    }

    @Test
    fun `旋转样本必须成对出现`() {
        val byName = samples.associateBy { it.name }
        val paired = samples.filter { !it.expect.rotationPair.isNullOrBlank() }
        assertTrue("至少要有一对横竖屏旋转样本", paired.isNotEmpty())
        for (sample in paired) {
            val other = byName[sample.expect.rotationPair!!]
            assertNotNull("${sample.path}：rotationPair 指向不存在的样本 ${sample.expect.rotationPair}", other)
            assertEquals(
                "${sample.path}：rotationPair 必须双向指回",
                sample.name,
                other!!.expect.rotationPair
            )
            assertTrue(
                "${sample.path}：配对样本必须是不同旋转档位",
                sample.profile.rotation != other.profile.rotation
            )
        }
    }

    // ------------------------------------------------------------ 样本有效性

    @Test
    fun `真的有样本需要 band 收进形状`() {
        val needed = samples.count { !it.invalid && DisplayProfileLayout.needsBand(it, rules) }
        assertTrue(
            "只有 $needed 个样本真的需要 band 收进形状（至少 15 个），样本矩阵失去意义",
            needed >= 15
        )
    }

    @Test
    fun `所有样本的语义与几何都自洽`() {
        val problems = ArrayList<String>()
        for (sample in samples) {
            val report = DisplayProfileLayout.checkSample(sample, rules)
            for (error in report.errors) problems += "${sample.path}：$error"
        }
        assertTrue("样本不自洽：\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun `每个样本都写清了要防什么`() {
        for (sample in samples) {
            assertTrue("${sample.path}：expect.notes 必须写清这个用例要防什么", sample.expect.notes.isNotBlank())
            assertTrue("${sample.path}：expect.scenarios 不能为空", sample.expect.scenarios.isNotEmpty())
            if (sample.invalid) {
                assertTrue(
                    "${sample.path}：非法样本必须写 invalidReason",
                    !sample.expect.invalidReason.isNullOrBlank()
                )
            }
        }
    }

    companion object {
        /**
         * 契约要求必测的场景（与 `docs/display-samples.md` §6 的样本清单一一对应）。
         * 硬编码在这里是有意的：规则文件被改小、样本被删，这条测试都要红。
         */
        private val MUST_COVER = listOf(
            "shape-circle",          // 圆形
            "shape-ellipse",         // 椭圆形
            "shape-rect",            // 方形
            "shape-rounded",         // 圆角矩形
            "eccentric-circle",      // 偏心圆屏
            "radii-uneven",          // 四角半径不一致
            "tiny-screen",           // 极小屏（240×240 / 320×320）
            "circle-466",            // 466×466 圆屏
            "pen-landscape-640x160", // 词典笔横屏 640×160
            "pen-landscape-800x240", // 词典笔横屏 800×240
            "extreme-aspect",        // 极端长宽比
            "low-dpi",               // 低 DPI
            "high-dpi",              // 高 DPI
            "font-scale-large",      // 字体放大
            "ui-scale",              // 界面缩放
            "rotation-pair",         // 横竖屏旋转（同一设备两档）
            "insets-nonzero",        // 系统栏 Insets 非零
            "large-radius-square",   // 大 R 角方屏
            "invalid-config"         // 故意非法的配置
        )
    }
}
