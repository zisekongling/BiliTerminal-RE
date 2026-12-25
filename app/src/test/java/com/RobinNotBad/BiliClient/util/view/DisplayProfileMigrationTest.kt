package com.RobinNotBad.BiliClient.util.view

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 异常配置与版本迁移：必须**被拒绝或安全回落，且不许抛异常**。
 *
 * 两层都要钉住：
 * - 样本层（契约 §6）：坏样本不许混进回归矩阵，[DisplayProfileLoader.tryParse] 必须给出可定位的原因；
 * - 编码层（主源码 [ScreenProfile]）：落盘的校准串坏了 / 旧版本字段数不对 / 越界值，必须判
 *   `EMPTY` / `MALFORMED` / `INVALID` 并让上层回退，不能崩、也不能悄悄变成另一个合法配置。
 *
 * 探针样本是**内联**的，不依赖 `display-profiles/` 里的矩阵，改矩阵不会连累这里。
 */
class DisplayProfileMigrationTest {

    private val rules = DisplayProfileLoader.rules()

    // ------------------------------------------------------------ 样本层

    @Test
    fun `探针样本本身必须合法`() {
        // 守卫：下面所有变异都是在这个基准上改的，基准不合法的话整组断言就没意义
        val outcome = DisplayProfileLoader.tryParse(BASE_JSON, PROBE_PATH, rules)
        assertTrue("探针基准必须能解析：" + outcome.errors.joinToString("；"), outcome.errors.isEmpty())
        val sample = outcome.sample
        assertNotNull("探针基准必须给出样本", sample)
        assertEquals("migration-probe", sample!!.name)
        assertEquals(ScreenProfile.Shape.CIRCLE, sample.profile.shape)
        assertEquals(480, sample.profile.width)
    }

    @Test
    fun `非 JSON 与空输入必须安全回落`() {
        assertRejectedAll(
            listOf(
                BadCase("空串", "", "JSON 解析失败"),
                BadCase("纯空白", "   \n\t ", "JSON 解析失败"),
                BadCase("不是 JSON", "这不是 JSON", "JSON 解析失败"),
                BadCase("顶层是数组", "[1,2,3]", "JSON 解析失败"),
                BadCase("截断的 JSON", "{\"profileVersion\": 1", "JSON 解析失败"),
                BadCase("顶层是 null", "null", "JSON 解析失败")
            )
        )
    }

    @Test
    fun `缺字段的旧版本样本必须被拒绝`() {
        assertRejectedAll(
            listOf(
                BadCase("顶层缺 expect", mutate { it.remove("expect") }, "缺字段"),
                BadCase("顶层缺 calibration", mutate { it.remove("calibration") }, "缺字段"),
                BadCase("顶层缺 device", mutate { it.remove("device") }, "缺字段"),
                BadCase("顶层缺 source", mutate { it.remove("source") }, "缺字段"),
                BadCase("顶层缺 profileVersion", mutate { it.remove("profileVersion") }, "缺字段"),
                BadCase("display 缺 insets", mutate { it.getJSONObject("display").remove("insets") }, "display 缺字段"),
                BadCase("display 缺 fontScale", mutate { it.getJSONObject("display").remove("fontScale") }, "display 缺字段"),
                BadCase("display 缺 rotation", mutate { it.getJSONObject("display").remove("rotation") }, "display 缺字段"),
                BadCase(
                    "display.insets 缺 bottom",
                    mutate { it.getJSONObject("display").getJSONObject("insets").remove("bottom") },
                    "display.insets.bottom"
                ),
                BadCase(
                    "calibration.bounds 缺 left",
                    mutate { it.getJSONObject("calibration").getJSONObject("bounds").remove("left") },
                    "calibration.bounds.left"
                ),
                BadCase(
                    "device 缺 sdkInt",
                    mutate { it.getJSONObject("device").remove("sdkInt") },
                    "device.sdkInt"
                ),
                BadCase("expect 缺 notes", mutate { it.getJSONObject("expect").remove("notes") }, "expect.notes"),
                BadCase("expect 缺 scenarios", mutate { it.getJSONObject("expect").remove("scenarios") }, "expect.scenarios")
            )
        )
    }

    @Test
    fun `多字段与禁字段必须被拒绝`() {
        assertRejectedAll(
            listOf(
                BadCase("顶层多一个字段", mutate { it.put("extra", 1) }, "契约 §6 之外的字段"),
                BadCase("顶层带 sampleId", mutate { it.put("sampleId", "abc") }, "禁字段"),
                BadCase("顶层带 raw", mutate { it.put("raw", "{}") }, "禁字段"),
                BadCase("顶层带 layout", mutate { it.put("layout", "{}") }, "禁字段"),
                BadCase("device 带 uid", mutate { it.getJSONObject("device").put("uid", 1) }, "device 出现禁字段"),
                BadCase(
                    "display 带 result",
                    mutate { it.getJSONObject("display").put("result", "{}") },
                    "display 出现禁字段"
                ),
                BadCase(
                    "calibration 带 raw",
                    mutate { it.getJSONObject("calibration").put("raw", "{}") },
                    "calibration 出现禁字段"
                ),
                BadCase(
                    "display.insets 多一个字段",
                    mutate { it.getJSONObject("display").getJSONObject("insets").put("x", 1) },
                    "display.insets 出现未知字段"
                ),
                BadCase(
                    "calibration.bounds 多一个字段",
                    mutate { it.getJSONObject("calibration").getJSONObject("bounds").put("x", 1) },
                    "calibration.bounds 出现未知字段"
                ),
                BadCase("expect 多一个字段", mutate { it.getJSONObject("expect").put("foo", 1) }, "expect 出现未知字段")
            )
        )
    }

    @Test
    fun `版本号不匹配必须被拒绝而不是猜`() {
        assertRejectedAll(
            listOf(
                BadCase("未来版本 2", mutate { it.put("profileVersion", 2) }, "profileVersion"),
                BadCase("旧版本 0", mutate { it.put("profileVersion", 0) }, "profileVersion"),
                BadCase("版本号是字符串", mutate { it.put("profileVersion", "1") }, "profileVersion"),
                BadCase("版本号是小数", mutate { it.put("profileVersion", 1.5) }, "profileVersion"),
                BadCase("版本号是 null", mutate { it.put("profileVersion", JSONObject.NULL) }, "profileVersion")
            )
        )
    }

    @Test
    fun `枚举越界必须被拒绝`() {
        assertRejectedAll(
            listOf(
                BadCase("category 越界", mutate { it.put("category", "tablets") }, "category"),
                BadCase("source 越界", mutate { it.put("source", "unknown") }, "source"),
                BadCase(
                    "shape 越界",
                    mutate { it.getJSONObject("calibration").put("shape", "hexagon") },
                    "calibration.shape"
                ),
                BadCase("name 是空串", mutate { it.put("name", "") }, "name"),
                BadCase("name 不是字符串", mutate { it.put("name", 123) }, "name")
            )
        )
    }

    @Test
    fun `非数字与非布尔必须被拒绝`() {
        assertRejectedAll(
            listOf(
                BadCase(
                    "宽度是字符串",
                    mutate { it.getJSONObject("display").put("physicalWidthPx", "480") },
                    "display.physicalWidthPx"
                ),
                BadCase(
                    "宽度是小数",
                    mutate { it.getJSONObject("display").put("physicalWidthPx", 480.5) },
                    "display.physicalWidthPx"
                ),
                BadCase(
                    "宽度是布尔",
                    mutate { it.getJSONObject("display").put("physicalWidthPx", true) },
                    "display.physicalWidthPx"
                ),
                BadCase(
                    "dpi 不是数字",
                    mutate { it.getJSONObject("display").put("densityDpi", "x") },
                    "display.densityDpi"
                ),
                BadCase(
                    "fontScale 不是数值",
                    mutate { it.getJSONObject("display").put("fontScale", "big") },
                    "display.fontScale"
                ),
                BadCase(
                    "uiScale 是布尔",
                    mutate { it.getJSONObject("display").put("uiScale", false) },
                    "display.uiScale"
                ),
                BadCase(
                    "systemReportsRound 不是布尔",
                    mutate { it.getJSONObject("display").put("systemReportsRound", "yes") },
                    "display.systemReportsRound"
                ),
                BadCase(
                    "rotation 是字符串",
                    mutate { it.getJSONObject("display").put("rotation", "0") },
                    "display.rotation"
                ),
                BadCase(
                    "sdkInt 是字符串",
                    mutate { it.getJSONObject("device").put("sdkInt", "30") },
                    "device.sdkInt"
                ),
                BadCase(
                    "insets.top 是小数",
                    mutate { it.getJSONObject("display").getJSONObject("insets").put("top", 1.5) },
                    "display.insets.top"
                ),
                BadCase(
                    "bounds.left 是字符串",
                    mutate { it.getJSONObject("calibration").getJSONObject("bounds").put("left", "0") },
                    "calibration.bounds.left"
                ),
                BadCase(
                    "bounds.left 是 null",
                    mutate { it.getJSONObject("calibration").getJSONObject("bounds").put("left", JSONObject.NULL) },
                    "calibration.bounds.left"
                )
            )
        )
    }

    @Test
    fun `数组长度不对必须被拒绝`() {
        assertRejectedAll(
            listOf(
                BadCase(
                    "radii 只有 3 个",
                    mutate { it.getJSONObject("calibration").put("radii", JSONArray().put(0).put(0).put(0)) },
                    "calibration.radii"
                ),
                BadCase(
                    "radii 有 5 个",
                    mutate {
                        it.getJSONObject("calibration")
                            .put("radii", JSONArray().put(0).put(0).put(0).put(0).put(0))
                    },
                    "calibration.radii"
                ),
                BadCase(
                    "radii 含字符串",
                    mutate { it.getJSONObject("calibration").put("radii", JSONArray().put(0).put("0").put(0).put(0)) },
                    "calibration.radii"
                ),
                BadCase(
                    "radii 不是数组",
                    mutate { it.getJSONObject("calibration").put("radii", JSONObject().put("a", 1)) },
                    "calibration.radii"
                ),
                BadCase(
                    "scenarios 是空数组",
                    mutate { it.getJSONObject("expect").put("scenarios", JSONArray()) },
                    "expect.scenarios"
                ),
                BadCase(
                    "scenarios 不是数组",
                    mutate { it.getJSONObject("expect").put("scenarios", "shape-circle") },
                    "expect.scenarios"
                ),
                BadCase(
                    "scenarios 含非字符串",
                    mutate { it.getJSONObject("expect").put("scenarios", JSONArray().put(1)) },
                    "expect.scenarios"
                )
            )
        )
    }

    @Test
    fun `expect 段异常必须被拒绝`() {
        assertRejectedAll(
            listOf(
                BadCase("notes 是空串", mutate { it.getJSONObject("expect").put("notes", "") }, "expect.notes"),
                BadCase("notes 不是字符串", mutate { it.getJSONObject("expect").put("notes", 123) }, "expect.notes"),
                BadCase(
                    "scenarios 含未定义场景",
                    mutate { it.getJSONObject("expect").put("scenarios", JSONArray().put("不存在的场景")) },
                    "未定义场景"
                ),
                BadCase("invalid 不是布尔", mutate { it.getJSONObject("expect").put("invalid", "true") }, "expect.invalid"),
                BadCase(
                    "invalidReason 不是字符串",
                    mutate { it.getJSONObject("expect").put("invalidReason", 5) },
                    "expect.invalidReason"
                ),
                BadCase(
                    "rotationPair 不是字符串",
                    mutate { it.getJSONObject("expect").put("rotationPair", 5) },
                    "expect.rotationPair"
                ),
                BadCase(
                    "minUsableWidthPx 是 0",
                    mutate { it.getJSONObject("expect").put("minUsableWidthPx", 0) },
                    "expect.minUsableWidthPx"
                ),
                BadCase(
                    "minUsableWidthPx 是负数",
                    mutate { it.getJSONObject("expect").put("minUsableWidthPx", -1) },
                    "expect.minUsableWidthPx"
                ),
                BadCase(
                    "minRowHeightPx 是字符串",
                    mutate { it.getJSONObject("expect").put("minRowHeightPx", "24") },
                    "expect.minRowHeightPx"
                ),
                BadCase(
                    "expectOutOfBounds 不是数组",
                    mutate { it.getJSONObject("expect").put("expectOutOfBounds", "topbar") },
                    "expect.expectOutOfBounds"
                ),
                BadCase(
                    "expectOutOfBounds 引用未知控件",
                    mutate { it.getJSONObject("expect").put("expectOutOfBounds", JSONArray().put("不存在的控件")) },
                    "未知控件"
                ),
                BadCase(
                    "controlOverrides 引用未知控件",
                    mutate {
                        it.getJSONObject("expect").put(
                            "controlOverrides",
                            JSONObject().put("不存在的控件", JSONObject().put("yTop", 1).put("yBottom", 2))
                        )
                    },
                    "未知控件"
                ),
                BadCase(
                    "controlOverrides 的 yTop 不是整数",
                    mutate {
                        it.getJSONObject("expect").put(
                            "controlOverrides",
                            JSONObject().put("topbar", JSONObject().put("yTop", "a").put("yBottom", 2))
                        )
                    },
                    "controlOverrides.topbar"
                ),
                BadCase(
                    "controlOverrides 不是对象",
                    mutate { it.getJSONObject("expect").put("controlOverrides", JSONArray().put(1)) },
                    "expect.controlOverrides"
                ),
                BadCase("expect 不是对象", mutate { it.put("expect", JSONArray().put(1)) }, "expect 必须是对象"),
                BadCase("device 不是对象", mutate { it.put("device", "Probe") }, "device 必须是对象"),
                BadCase("display 不是对象", mutate { it.put("display", JSONArray().put(1)) }, "display 必须是对象"),
                BadCase("calibration 不是对象", mutate { it.put("calibration", 1) }, "calibration 必须是对象")
            )
        )
    }

    @Test
    fun `脱敏：顶层字符串里的 IP 必须被拒绝`() {
        assertRejectedAll(
            listOf(
                BadCase("name 带 IP", mutate { it.put("name", "192.168.1.5") }, "IP"),
                BadCase("name 带内网 IP", mutate { it.put("name", "probe-10.0.0.1") }, "IP")
            )
        )
    }

    @Test
    fun `被拒绝的样本不许混进清单`() {
        // 清单里的每个样本都必须能严格解析（坏样本只应该出现在迁移测试的内联探针里）
        val paths = DisplayProfileLoader.indexPaths()
        assertTrue("样本清单不能为空", paths.isNotEmpty())
        for (path in paths) {
            val text = DisplayProfileLoader.resourceText("${DisplayProfileLoader.ROOT}/$path")
            assertNotNull("classpath 里没有 $path", text)
            val outcome = DisplayProfileLoader.tryParse(text!!, path, rules)
            assertTrue("$path 不合法：" + outcome.errors.joinToString("；"), outcome.errors.isEmpty())
            assertNotNull("$path 没解析出样本", outcome.sample)
        }
    }

    // ------------------------------------------------------------ 编码层（主源码）

    @Test
    fun `合法编码往返一致`() {
        assertEquals("encode 必须是 12 个字段", 12, BASE.encode().split(",").size)
        assertEquals(BASE, ScreenProfile.decode(BASE.encode()))
        val parsed = ScreenProfile.parse(BASE.encode())
        assertNotNull("合法串必须解析出配置", parsed.profile)
        assertNull("合法串不能带错误原因", parsed.error)
    }

    @Test
    fun `空串与空白必须判 EMPTY`() {
        for (raw in listOf("", "   ", "\n\t")) {
            val parsed = safeParse(raw)
            assertEquals("「$raw」应判 EMPTY", ScreenProfile.DecodeError.EMPTY, parsed.error)
            assertNull("「$raw」不能给出配置", parsed.profile)
            assertNull("decode 必须返回 null", ScreenProfile.decode(raw))
        }
    }

    @Test
    fun `字段数不对必须判 MALFORMED`() {
        val encoded = BASE.encode()
        val cases = listOf(
            "少一个字段" to encoded.substringBeforeLast(","),
            "多一个字段" to "$encoded,7",
            "只有 3 个字段" to "1,2,3",
            "只有 1 个字段" to "1",
            "全是逗号" to ",,,,,,,,,,,",
            "11 个字段但很长" to (1..11).joinToString(",") { "480" }
        )
        for ((label, raw) in cases) {
            val parsed = safeParse(raw)
            assertEquals("$label 应判 MALFORMED", ScreenProfile.DecodeError.MALFORMED, parsed.error)
            assertNull("$label 不能给出配置", parsed.profile)
            assertNull("$label 的 decode 必须返回 null", ScreenProfile.decode(raw))
        }
    }

    @Test
    fun `非数字必须判 MALFORMED`() {
        val fields = BASE.encode().split(",").toMutableList()
        for (index in fields.indices) {
            val broken = fields.toMutableList()
            broken[index] = "x"
            val raw = broken.joinToString(",")
            val parsed = safeParse(raw)
            assertEquals("第 $index 个字段非数字应判 MALFORMED", ScreenProfile.DecodeError.MALFORMED, parsed.error)
            assertNull("第 $index 个字段非数字不能给出配置", parsed.profile)
        }
        // 整串都不是数字
        val parsed = safeParse("x".repeat(BASE.encode().length))
        assertEquals("整串非数字应判 MALFORMED", ScreenProfile.DecodeError.MALFORMED, parsed.error)
    }

    @Test
    fun `形状序号越界必须判 MALFORMED`() {
        val fields = BASE.encode().split(",").toMutableList()
        // 正向对照：0..3 都能解析（证明拒绝确实是因为序号越界）
        for (ordinal in 0..3) {
            val ok = fields.toMutableList()
            ok[SHAPE_INDEX] = ordinal.toString()
            val parsed = safeParse(ok.joinToString(","))
            assertNull("形状序号 $ordinal 应该合法", parsed.error)
            assertNotNull("形状序号 $ordinal 应该给出配置", parsed.profile)
        }
        for (bad in listOf("4", "-1", "99", "9999")) {
            val broken = fields.toMutableList()
            broken[SHAPE_INDEX] = bad
            val raw = broken.joinToString(",")
            val parsed = safeParse(raw)
            assertEquals("形状序号 $bad 应判 MALFORMED", ScreenProfile.DecodeError.MALFORMED, parsed.error)
            assertNull("形状序号 $bad 不能给出配置", parsed.profile)
            assertNull("形状序号 $bad 的 decode 必须返回 null", ScreenProfile.decode(raw))
        }
    }

    @Test
    fun `越界值必须判 INVALID`() {
        val cases = listOf(
            "rotation 为负" to replaceField(2, "-1"),
            "rotation 越界" to replaceField(2, "4"),
            "left 超过宽度" to replaceField(4, "481"),
            "right 为负" to replaceField(6, "-1"),
            "圆角超过 maxRadius" to replaceField(9, "241"),
            "可视区不足 70%" to replaceFields(mapOf(5 to "200", 7 to "200")),
            "圆屏但不是正方" to replaceFields(mapOf(SHAPE_INDEX to "2", 5 to "1"))
        )
        for ((label, raw) in cases) {
            val parsed = safeParse(raw)
            assertEquals("$label 应判 INVALID", ScreenProfile.DecodeError.INVALID, parsed.error)
            assertNull("$label 不能给出配置", parsed.profile)
            assertNull("$label 的 decode 必须返回 null", ScreenProfile.decode(raw))
        }
    }

    @Test
    fun `超长串必须安全回落`() {
        val cases = listOf(
            "200 个 9" to "9".repeat(200),
            "100 组 1," to "1,".repeat(100),
            "12 个超长数字" to (1..12).joinToString(",") { "999999999" }
        )
        for ((label, raw) in cases) {
            val parsed = safeParse(raw)
            assertEquals("$label 应判 MALFORMED", ScreenProfile.DecodeError.MALFORMED, parsed.error)
            assertNull("$label 不能给出配置", parsed.profile)
        }
    }

    @Test
    fun `分辨率换算不合法必须返回 null`() {
        // 正常换算：等比缩小，形状与朝向不变，圆角不超新屏幕半边长
        val scaled = BASE.scaledTo(240, 240)
        assertNotNull("240×240 换算应该合法", scaled)
        assertEquals(240, scaled!!.width)
        assertEquals(240, scaled.height)
        assertEquals(BASE.rotation, scaled.rotation)
        assertEquals(BASE.shape, scaled.shape)
        assertTrue("换算结果必须 valid()", scaled.valid())
        assertTrue("圆角不得超过新屏幕半边长", scaled.radii.all { it <= scaled.maxRadius })
        // 换算后不合法：原配置本来就窄，缩小后可视区跌破 70%
        val narrow = BASE.copy(left = 200, right = 200)
        assertNull("换算后不合法必须返回 null", narrow.scaledTo(240, 240))
        // 非法入参：必须返回 null 而不是抛异常
        assertNull("宽高为 0 必须返回 null", BASE.scaledTo(0, 0))
        assertNull("宽高为负必须返回 null", BASE.scaledTo(-1, 100))
        assertNull("宽高为 0 必须返回 null", BASE.scaledTo(100, 0))
    }

    @Test
    fun `非法配置必须触发自动回退`() {
        // 合法配置不该回退
        assertNull("合法配置不应触发回退", CalibrationRecoveryPolicy.rollbackReason(BASE))
        // 两条当前真的会触发的判据
        assertEquals(
            "valid() 不过必须判 INVALID",
            CalibrationRecoveryPolicy.Reason.INVALID,
            CalibrationRecoveryPolicy.rollbackReason(BASE.copy(rotation = -1))
        )
        assertEquals(
            "可视区最短边过小必须判 SHORT_EDGE_TOO_SMALL",
            CalibrationRecoveryPolicy.Reason.SHORT_EDGE_TOO_SMALL,
            CalibrationRecoveryPolicy.rollbackReason(ScreenProfile(16, 16, 0, ScreenProfile.Shape.RECT))
        )
        // 合法但回退的样本不能被当成「配置坏了」：valid() 仍为真
        val tiny = ScreenProfile(16, 16, 0, ScreenProfile.Shape.RECT)
        assertTrue("16×16 本身 valid()", tiny.valid())
        // 回退判据不许抛异常
        val weird = listOf(
            BASE.copy(rotation = 4),
            BASE.copy(left = -1),
            BASE.copy(radii = listOf(0, 999, 0, 0)),
            // 圆屏但宽高不等：valid() 直接不过（16×16 的圆屏是 valid 的，只会判 SHORT_EDGE_TOO_SMALL）
            ScreenProfile(16, 32, 0, ScreenProfile.Shape.CIRCLE),
            ScreenProfile(1, 1, 0, ScreenProfile.Shape.RECT)
        )
        for (profile in weird) {
            val reason = try {
                CalibrationRecoveryPolicy.rollbackReason(profile)
            } catch (t: Throwable) {
                throw AssertionError("回退判据不许抛异常：$profile -> $t")
            }
            assertEquals("$profile 应判 INVALID", CalibrationRecoveryPolicy.Reason.INVALID, reason)
        }
    }

    @Test
    fun `atRotation 对 0 到 3 档不抛异常且可逆`() {
        // 只覆盖契约内的 0..3 档：越界 target 不在契约里（主源码用 % 取模，负数会让 repeat 抛
        // IllegalArgumentException），这里不替主源码钉行为，缺口记在交接单里。
        for (target in 0..3) {
            val rotated = try {
                BASE.atRotation(target)
            } catch (t: Throwable) {
                throw AssertionError("atRotation($target) 不许抛异常：$t")
            }
            assertEquals("atRotation($target) 后 rotation 必须等于 target", target, rotated.rotation)
            assertEquals("atRotation($target) 必须可逆", BASE, rotated.atRotation(BASE.rotation))
            assertEquals("atRotation($target) 后再转回自身档位必须恒等", rotated, rotated.atRotation(target))
        }
    }

    // ------------------------------------------------------------ 工具

    private data class BadCase(val label: String, val text: String, val keyword: String)

    private fun mutate(block: (JSONObject) -> Unit): String {
        val obj = JSONObject(BASE_JSON)
        block(obj)
        return obj.toString()
    }

    private fun assertRejectedAll(cases: List<BadCase>) {
        for (case in cases) assertRejected(case.label, case.text, case.keyword)
    }

    /** 断言「被拒绝 + 给出可定位的原因 + 不抛异常」。 */
    private fun assertRejected(label: String, text: String, keyword: String) {
        val outcome = try {
            DisplayProfileLoader.tryParse(text, PROBE_PATH, rules)
        } catch (t: Throwable) {
            throw AssertionError("$label：解析抛了异常（必须安全回落，不许抛）：$t")
        }
        assertNull("$label：必须被拒绝，却解析成功了", outcome.sample)
        assertTrue("$label：必须给出错误原因", outcome.errors.isNotEmpty())
        assertTrue(
            "$label：错误原因里应提到「$keyword」，实际：" + outcome.errors.joinToString("；"),
            outcome.errors.any { it.contains(keyword) }
        )
    }

    /** 主源码解析必须不抛异常。 */
    private fun safeParse(raw: String): ScreenProfile.DecodeResult = try {
        ScreenProfile.parse(raw)
    } catch (t: Throwable) {
        throw AssertionError("ScreenProfile.parse(「$raw」) 不许抛异常：$t")
    }

    private fun replaceField(index: Int, value: String): String {
        val fields = BASE.encode().split(",").toMutableList()
        fields[index] = value
        return fields.joinToString(",")
    }

    private fun replaceFields(replacements: Map<Int, String>): String {
        val fields = BASE.encode().split(",").toMutableList()
        for ((index, value) in replacements) fields[index] = value
        return fields.joinToString(",")
    }

    companion object {
        private const val PROBE_PATH = "edge-cases/migration-probe.json"

        /** 编码串里形状序号所在的字段下标（`encode()` 的第 4 个字段）。 */
        private const val SHAPE_INDEX = 3

        /** 合法基准：480×480 圆角屏，四角 40px。 */
        private val BASE = ScreenProfile(
            width = 480, height = 480, rotation = 0,
            shape = ScreenProfile.Shape.ROUNDED,
            left = 0, top = 0, right = 0, bottom = 0,
            radii = listOf(40, 40, 40, 40)
        )

        /** 内联探针样本（契约 §6 全字段），只用来做变异，不进样本矩阵。 */
        private val BASE_JSON = """
            {
              "profileVersion": 1,
              "name": "migration-probe",
              "category": "watches",
              "source": "synthetic",
              "device": { "brand": "Probe", "model": "P1", "sdkInt": 30 },
              "display": {
                "physicalWidthPx": 480,
                "physicalHeightPx": 480,
                "densityDpi": 320,
                "fontScale": 1.0,
                "uiScale": 1.0,
                "rotation": 0,
                "systemReportsRound": true,
                "insets": { "left": 0, "top": 0, "right": 0, "bottom": 0 }
              },
              "calibration": {
                "shape": "circle",
                "bounds": { "left": 0, "top": 0, "right": 0, "bottom": 0 },
                "radii": [0, 0, 0, 0]
              },
              "expect": {
                "notes": "迁移探针：只用来验证异常配置被拒绝，不进样本矩阵",
                "scenarios": ["shape-circle"]
              }
            }
        """.trimIndent()
    }
}
