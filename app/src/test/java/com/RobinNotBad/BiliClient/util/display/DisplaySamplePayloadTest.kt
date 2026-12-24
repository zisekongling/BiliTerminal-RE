package com.RobinNotBad.BiliClient.util.display

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 载荷构造 + 本地自校验的单测（口径：`docs/display-samples.md` §0/§1/§2）。
 *
 * 只测纯函数：不碰 android.*，不需要模拟器。
 */
class DisplaySamplePayloadTest {

    private fun input(
        device: DisplayDeviceInfo = DisplayDeviceInfo("watch", "HUAWEI", "Watch GT 4", 30),
        bounds: InsetsBox = InsetsBox(6, 3, 6, 9),
        shape: String = "circle",
        radii: List<Int> = listOf(0, 0, 0, 0),
        physW: Int = 466,
        physH: Int = 466,
        windowW: Int = 466,
        windowH: Int = 466,
        auto: AutoDetectedShape? = null,
        result: SampleResult = SampleResult(),
        layout: LayoutPrefs = LayoutPrefs(true, true, 48),
        padding: PaddingPercents = PaddingPercents(0, 0, 0)
    ) = SampleInput(
        client = DisplayClientInfo("26.12.24", 26122401, "standard"),
        device = device,
        display = DisplayMetricsInfo(
            physicalWidthPx = physW,
            physicalHeightPx = physH,
            windowWidthPx = windowW,
            windowHeightPx = windowH,
            densityDpi = 320,
            density = 2.0f,
            fontScale = 1.0f,
            uiScale = 1.0f,
            rotation = 0,
            systemReportsRound = true,
            insets = InsetsBox(0, 0, 0, 0),
            cutout = null
        ),
        calibration = CalibrationShape("manual", shape, bounds, radii, true, auto),
        padding = padding,
        layout = layout,
        result = result
    )

    private fun feedback(
        device: DisplayDeviceInfo = DisplayDeviceInfo("watch", "HUAWEI", "Watch GT 4", 30),
        page: String = "player",
        issues: List<String> = listOf("clipped", "unclickable"),
        rating: Int = 2,
        comment: String = "进度条两端被圆角吃掉",
        sampleId: String? = "6f1c0f0e2b7a4d1c9a3e5b7d8f0a1c2e"
    ) = FeedbackInput(
        client = DisplayClientInfo("26.12.24", 26122401, "standard"),
        device = device,
        page = page,
        issues = issues,
        rating = rating,
        comment = comment,
        sampleId = sampleId
    )

    // ==================== 构造 ====================

    @Test
    fun 样本报文字段齐全且圆心直径由边界推导() {
        val root = DisplaySamplePayload.buildSample(input(), "6f1c0f0e2b7a4d1c9a3e5b7d8f0a1c2e")
        assertEquals(1, root.getInt("schemaVersion"))
        assertEquals("6f1c0f0e2b7a4d1c9a3e5b7d8f0a1c2e", root.getString("sampleId"))

        val client = root.getJSONObject("client")
        assertEquals("26.12.24", client.getString("appVersionName"))
        assertEquals(26122401, client.getInt("appVersionCode"))
        assertEquals("standard", client.getString("flavor"))
        assertEquals(DisplaySamplePayload.GEOMETRY_VERSION, client.getInt("geometryVersion"))

        val device = root.getJSONObject("device")
        assertEquals("watch", device.getString("category"))
        assertEquals("HUAWEI", device.getString("brand"))
        assertEquals("Watch GT 4", device.getString("model"))
        assertEquals(30, device.getInt("sdkInt"))

        val display = root.getJSONObject("display")
        assertEquals(466, display.getInt("physicalWidthPx"))
        assertEquals(466, display.getInt("physicalHeightPx"))
        assertEquals(466, display.getInt("windowWidthPx"))
        assertEquals(466, display.getInt("windowHeightPx"))
        assertEquals(320, display.getInt("densityDpi"))
        assertEquals(2.0, display.getDouble("density"), 0.0001)
        assertEquals(1.0, display.getDouble("fontScale"), 0.0001)
        assertEquals(1.0, display.getDouble("uiScale"), 0.0001)
        assertEquals(0, display.getInt("rotation"))
        assertTrue(display.getBoolean("systemReportsRound"))
        assertEquals(0, display.getJSONObject("insets").getInt("left"))
        // 缺口取不到必须是 JSON null，而不是缺键
        assertTrue(display.has("cutout"))
        assertTrue(display.isNull("cutout"))

        val calibration = root.getJSONObject("calibration")
        assertEquals("manual", calibration.getString("source"))
        assertEquals("circle", calibration.getString("shape"))
        val bounds = calibration.getJSONObject("bounds")
        assertEquals(6, bounds.getInt("left"))
        assertEquals(3, bounds.getInt("top"))
        assertEquals(6, bounds.getInt("right"))
        assertEquals(9, bounds.getInt("bottom"))
        assertEquals(4, calibration.getJSONArray("radii").length())
        // 可视区域 454x454（左 6 上 3）：圆心 (6+227, 3+227) = (233,230)、直径 454、半轴 227/227
        assertEquals(233.0, calibration.getJSONObject("center").getDouble("x"), 0.0001)
        assertEquals(230.0, calibration.getJSONObject("center").getDouble("y"), 0.0001)
        assertEquals(454.0, calibration.getDouble("diameterPx"), 0.0001)
        assertEquals(227.0, calibration.getJSONObject("semiAxes").getDouble("a"), 0.0001)
        assertEquals(227.0, calibration.getJSONObject("semiAxes").getDouble("b"), 0.0001)
        assertTrue(calibration.getBoolean("previewConfirmed"))
        assertTrue(calibration.isNull("autoDetected"))
        assertEquals(0, calibration.getJSONObject("paddingPercents").getInt("h"))

        val layout = root.getJSONObject("layout")
        assertTrue(layout.getBoolean("roundMode"))
        assertTrue(layout.getBoolean("immersive"))
        assertEquals(48, layout.getInt("topbarHeightPx"))

        val result = root.getJSONObject("result")
        assertFalse(result.getBoolean("clipped"))
        assertFalse(result.getBoolean("unclickable"))
        assertFalse(result.getBoolean("overWhitespace"))
        assertEquals(0, result.getJSONArray("pages").length())
        assertEquals(0, result.getInt("rating"))
    }

    @Test
    fun 非圆屏的直径填可视区域短边() {
        val root = DisplaySamplePayload.buildSample(
            input(shape = "rounded", bounds = InsetsBox(10, 20, 10, 20), physW = 400, physH = 500)
        )
        val calibration = root.getJSONObject("calibration")
        // 可视区域 380x460，短边 380
        assertEquals(380.0, calibration.getDouble("diameterPx"), 0.0001)
        assertEquals(190.0, calibration.getJSONObject("semiAxes").getDouble("a"), 0.0001)
        assertEquals(230.0, calibration.getJSONObject("semiAxes").getDouble("b"), 0.0001)
        assertEquals(200.0, calibration.getJSONObject("center").getDouble("x"), 0.0001)
        assertEquals(250.0, calibration.getJSONObject("center").getDouble("y"), 0.0001)
    }

    @Test
    fun 关闭包含设备型号时整个字段省略() {
        val root = DisplaySamplePayload.buildSample(input(device = DisplayDeviceInfo.withoutModel("watch", 30)))
        val device = root.getJSONObject("device")
        assertFalse("brand 必须整个省略", device.has("brand"))
        assertFalse("model 必须整个省略", device.has("model"))
        // 省略的是键，不是空串
        assertEquals("watch", device.getString("category"))
        assertEquals(30, device.getInt("sdkInt"))
        val text = root.toString()
        assertFalse(text.contains("\"brand\""))
        assertFalse(text.contains("\"model\""))
    }

    @Test
    fun 型号为空串时同样省略() {
        val root = DisplaySamplePayload.buildSample(input(device = DisplayDeviceInfo("watch", "", "  ", 30)))
        val device = root.getJSONObject("device")
        assertFalse(device.has("brand"))
        assertFalse(device.has("model"))
    }

    @Test
    fun sampleId每次新生成且不复用() {
        val first = DisplaySamplePayload.buildSample(input())
        val second = DisplaySamplePayload.buildSample(input())
        assertNotEquals(first.getString("sampleId"), second.getString("sampleId"))
        // 32 位十六进制，与设备标识无关
        val id = DisplaySamplePayload.newId()
        assertEquals(32, id.length)
        assertTrue(id.all { it in "0123456789abcdef" })
        assertNotEquals(id, DisplaySamplePayload.newId())
        // 同一份输入连构两次，ID 也不同（不是从内容派生的）
        assertNotEquals(
            DisplaySamplePayload.buildSampleText(input()),
            DisplaySamplePayload.buildSampleText(input())
        )
    }

    @Test
    fun 报文不含禁止收集的内容() {
        val text = DisplaySamplePayload.buildSampleText(input())
        val lower = text.lowercase()
        for (forbidden in listOf(
            "install_id", "device_key", "x-install-id", "cookie", "sessdata",
            "android_id", "imei", "serial", "token", "\"mid\""
        )) {
            assertFalse("报文里不该出现 $forbidden：$text", lower.contains(forbidden))
        }
        // 显式指定的 ID 也不参与构造
        assertFalse(lower.contains("uid"))
    }

    @Test
    fun 请求头不带Cookie与安装标识() {
        val headers = DisplayWire.buildHeaders("UA/1.0", "{\"versionName\":\"26.12.24\"}")
        assertEquals(0, headers.size % 2)
        val keys = (0 until headers.size step 2).map { headers[it].lowercase() }
        assertTrue(keys.contains("user-agent"))
        assertTrue(keys.contains("app-info"))
        for (forbidden in listOf("cookie", "x-install-id", "x-mid", "device-info")) {
            assertFalse("请求头不该带 $forbidden", keys.contains(forbidden))
        }
    }

    @Test
    fun 反馈报文字段齐全且问题去重() {
        val root = DisplaySamplePayload.buildFeedback(
            feedback(issues = listOf("clipped", "clipped", "unclickable")),
            "9b2d0000000000000000000000000000"
        )
        assertEquals(1, root.getInt("schemaVersion"))
        assertEquals("9b2d0000000000000000000000000000", root.getString("feedbackId"))
        assertEquals("6f1c0f0e2b7a4d1c9a3e5b7d8f0a1c2e", root.getString("sampleId"))
        assertEquals("player", root.getString("page"))
        val issues = root.getJSONArray("issues")
        assertEquals(2, issues.length())
        assertEquals("clipped", issues.getString(0))
        assertEquals("unclickable", issues.getString(1))
        assertEquals(2, root.getInt("rating"))
        assertEquals("进度条两端被圆角吃掉", root.getString("comment"))
        assertTrue(root.has("client"))
        assertTrue(root.has("device"))
    }

    @Test
    fun 反馈没有关联样本时省略sampleId() {
        val root = DisplaySamplePayload.buildFeedback(feedback(sampleId = null))
        assertFalse(root.has("sampleId"))
    }

    @Test
    fun 备注里的控制字符被去掉() {
        val root = DisplaySamplePayload.buildFeedback(feedback(comment = "第一行\n第二行\t尾巴"))
        assertEquals("第一行第二行尾巴", root.getString("comment"))
    }

    // ==================== 本地自校验：合法 ====================

    @Test
    fun 合法样本通过自校验() {
        val validation = DisplaySamplePayload.validateSampleText(DisplaySamplePayload.buildSampleText(input()))
        assertTrue("不该有错误：${validation.reason}", validation.ok)
        assertTrue("不该有异常标记：${validation.warnings}", validation.warnings.isEmpty())
    }

    @Test
    fun 合法反馈通过自校验() {
        val validation = DisplaySamplePayload.validateFeedbackText(
            DisplaySamplePayload.buildFeedbackText(feedback())
        )
        assertTrue("不该有错误：${validation.reason}", validation.ok)
    }

    @Test
    fun 缺型号的样本同样合法() {
        val validation = DisplaySamplePayload.validateSampleText(
            DisplaySamplePayload.buildSampleText(input(device = DisplayDeviceInfo.withoutModel("watch", 30)))
        )
        assertTrue("不该有错误：${validation.reason}", validation.ok)
    }

    // ==================== 本地自校验：非法 ====================

    private fun mutated(mutate: (JSONObject) -> Unit): Validation {
        val root = DisplaySamplePayload.buildSample(input())
        mutate(root)
        return DisplaySamplePayload.validateSample(root)
    }

    @Test
    fun 窗口像素大于物理像素被拒() {
        val v = mutated { it.getJSONObject("display").put("windowWidthPx", 467) }
        assertFalse(v.ok)
        assertTrue(v.reason.contains("windowWidthPx"))
    }

    @Test
    fun 物理尺寸越界被拒() {
        val v = mutated { it.getJSONObject("display").put("physicalWidthPx", 8) }
        assertFalse(v.ok)
        assertTrue(v.reason.contains("physicalWidthPx"))
    }

    @Test
    fun 边界不小于物理边被拒() {
        val v = mutated { it.getJSONObject("calibration").getJSONObject("bounds").put("left", 466) }
        assertFalse(v.ok)
        assertTrue(v.reason.contains("bounds.left"))
    }

    @Test
    fun 可视区域小于物理一半被拒() {
        val v = DisplaySamplePayload.validateSample(
            DisplaySamplePayload.buildSample(input(bounds = InsetsBox(200, 3, 200, 9)))
        )
        assertFalse(v.ok)
        assertTrue(v.reason.contains("一半"))
    }

    @Test
    fun 可视区域低于百分之七十被拒() {
        // 466 - 100 - 100 = 266，占 57%：高于一半但低于 70%，客户端自己就不该出现
        val v = DisplaySamplePayload.validateSample(
            DisplaySamplePayload.buildSample(input(bounds = InsetsBox(100, 3, 100, 9)))
        )
        assertFalse(v.ok)
        assertTrue(v.reason.contains("70"))
    }

    @Test
    fun 圆角数量不是四个被拒() {
        val v = mutated { it.getJSONObject("calibration").put("radii", org.json.JSONArray(listOf(0, 0, 0))) }
        assertFalse(v.ok)
        assertTrue(v.reason.contains("radii"))
    }

    @Test
    fun 圆角超过上限被拒() {
        // 可视区域 454x454，圆角上限 227
        val v = DisplaySamplePayload.validateSample(
            DisplaySamplePayload.buildSample(input(radii = listOf(300, 0, 0, 0)))
        )
        assertFalse(v.ok)
        assertTrue(v.reason.contains("radii"))
    }

    @Test
    fun 圆心落在物理屏幕外被拒() {
        val v = mutated { it.getJSONObject("calibration").getJSONObject("center").put("x", 9999.0) }
        assertFalse(v.ok)
        assertTrue(v.reason.contains("center"))
    }

    @Test
    fun 半轴超过物理半边长被拒() {
        val v = mutated { it.getJSONObject("calibration").getJSONObject("semiAxes").put("a", 400.0) }
        assertFalse(v.ok)
        assertTrue(v.reason.contains("semiAxes"))
    }

    @Test
    fun 字符串数字被拒() {
        val v = mutated { it.getJSONObject("display").put("physicalWidthPx", "466") }
        assertFalse(v.ok)
        assertTrue(v.reason.contains("physicalWidthPx"))
    }

    @Test
    fun 字符串布尔被拒() {
        val v = mutated { it.getJSONObject("display").put("systemReportsRound", "true") }
        assertFalse(v.ok)
        assertTrue(v.reason.contains("systemReportsRound"))
    }

    @Test
    fun 小数写在整数字段上被拒() {
        val v = mutated { it.getJSONObject("display").put("densityDpi", 320.5) }
        assertFalse(v.ok)
        assertTrue(v.reason.contains("densityDpi"))
    }

    @Test
    fun schemaVersion缺失或超前被拒() {
        assertFalse(mutated { it.remove("schemaVersion") }.ok)
        val ahead = mutated { it.put("schemaVersion", 2) }
        assertFalse(ahead.ok)
        assertTrue(ahead.reason.contains("schemaVersion"))
    }

    @Test
    fun sampleId缺失被拒() {
        val v = mutated { it.put("sampleId", "  ") }
        assertFalse(v.ok)
        assertTrue(v.reason.contains("sampleId"))
    }

    @Test
    fun 评分与页面类型越界被拒() {
        assertFalse(mutated { it.getJSONObject("result").put("rating", 6) }.ok)
        assertFalse(mutated { it.getJSONObject("result").put("pages", org.json.JSONArray(listOf("home"))) }.ok)
        assertFalse(mutated { it.getJSONObject("result").put("pages", org.json.JSONArray(listOf("player", "list", "reply", "dialog", "settings", "disguise", "shortvideo", "other", "player"))) }.ok)
    }

    @Test
    fun 百分比边距越界被拒() {
        val v = mutated { it.getJSONObject("calibration").getJSONObject("paddingPercents").put("h", 31) }
        assertFalse(v.ok)
        assertTrue(v.reason.contains("paddingPercents"))
    }

    @Test
    fun 设备类别与sdk越界被拒() {
        assertFalse(mutated { it.getJSONObject("device").put("category", "tablet") }.ok)
        assertFalse(mutated { it.getJSONObject("device").put("sdkInt", 41) }.ok)
    }

    @Test
    fun 型号超长被拒() {
        val v = DisplaySamplePayload.validateSample(
            DisplaySamplePayload.buildSample(
                input(device = DisplayDeviceInfo("watch", "HUAWEI", "M".repeat(70), 30))
            )
        )
        // 构造时会截断到 64，所以这里断言的是「构造后仍然合法、不靠服务端兜底」
        assertTrue("构造应当已经截断：${v.reason}", v.ok)
        val root = DisplaySamplePayload.buildSample(
            input(device = DisplayDeviceInfo("watch", "HUAWEI", "M".repeat(70), 30))
        )
        assertEquals(64, root.getJSONObject("device").getString("model").length)
    }

    @Test
    fun 备注超过两百字被拒() {
        val v = DisplaySamplePayload.validateFeedback(
            DisplaySamplePayload.buildFeedback(feedback(comment = "字".repeat(201)))
        )
        assertFalse(v.ok)
        assertTrue(v.reason.contains("200"))
    }

    @Test
    fun 反馈问题类型非法或重复被拒() {
        assertFalse(
            DisplaySamplePayload.validateFeedback(
                DisplaySamplePayload.buildFeedback(feedback(issues = listOf("闪烁")))
            ).ok
        )
        // 构造时已去重，所以重复项要靠手改报文才测得到
        val root = DisplaySamplePayload.buildFeedback(feedback())
        root.put("issues", org.json.JSONArray(listOf("clipped", "clipped")))
        val v = DisplaySamplePayload.validateFeedback(root)
        assertFalse(v.ok)
        assertTrue(v.reason.contains("重复"))
    }

    @Test
    fun 反馈问题超过六个被拒() {
        val root = DisplaySamplePayload.buildFeedback(feedback(issues = listOf("clipped")))
        root.put(
            "issues",
            org.json.JSONArray(
                listOf("clipped", "unclickable", "over_whitespace", "misaligned", "text_too_small", "other", "clipped2")
            )
        )
        assertFalse(DisplaySamplePayload.validateFeedback(root).ok)
    }

    // ==================== 只标记不拒绝 ====================

    @Test
    fun 形状与几何不符只标记不拒绝() {
        // circle 但可视宽高相差 3（454 x 457）
        val circle = DisplaySamplePayload.validateSample(
            DisplaySamplePayload.buildSample(input(shape = "circle", bounds = InsetsBox(6, 3, 6, 6)))
        )
        assertTrue("只标记不该拒绝：${circle.reason}", circle.ok)
        assertTrue(circle.warnings.any { it.startsWith("shape_mismatch") })

        // rect 但有非零圆角
        val rect = DisplaySamplePayload.validateSample(
            DisplaySamplePayload.buildSample(input(shape = "rect", radii = listOf(10, 0, 0, 0)))
        )
        assertTrue("只标记不该拒绝：${rect.reason}", rect.ok)
        assertTrue(rect.warnings.any { it.startsWith("shape_mismatch") })
    }

    @Test
    fun 偏心屏只标记不拒绝() {
        val root = DisplaySamplePayload.buildSample(input())
        root.getJSONObject("calibration").getJSONObject("center").put("x", 100.0)
        val v = DisplaySamplePayload.validateSample(root)
        assertTrue("偏心屏真实存在，不该拒绝：${v.reason}", v.ok)
        assertTrue(v.warnings.any { it.startsWith("eccentric") })
    }

    @Test
    fun 与自动识别差太多只标记不拒绝() {
        val v = DisplaySamplePayload.validateSample(
            DisplaySamplePayload.buildSample(
                input(auto = AutoDetectedShape("circle", InsetsBox(200, 3, 6, 9), listOf(0, 0, 0, 0)))
            )
        )
        assertTrue("只标记不该拒绝：${v.reason}", v.ok)
        assertTrue(v.warnings.any { it.startsWith("auto_mismatch") })
    }

    // ==================== 体积上限 ====================

    @Test
    fun 体积超过六十四KiB不上传() {
        val root = DisplaySamplePayload.buildSample(input())
        // 服务端会忽略未知字段，但体积上限是硬闸：本地必须先拦住
        root.put("extra", "x".repeat(DisplaySamplePayload.MAX_BYTES + 1024))
        val text = root.toString()
        assertTrue(text.toByteArray(Charsets.UTF_8).size > DisplaySamplePayload.MAX_BYTES)
        val v = DisplaySamplePayload.validateSampleText(text)
        assertFalse(v.ok)
        assertTrue(v.reason.contains("体积"))
    }

    @Test
    fun 体积刚好在上限内可以上传() {
        val root = DisplaySamplePayload.buildSample(input())
        val base = root.toString()
        val room = DisplaySamplePayload.MAX_BYTES - base.toByteArray(Charsets.UTF_8).size - 32
        assertTrue("基线报文应该远小于上限", room > 0)
        root.put("extra", "x".repeat(room.coerceAtLeast(1)))
        val v = DisplaySamplePayload.validateSampleText(root.toString())
        assertTrue("不该有错误：${v.reason}", v.ok)
    }

    // ==================== 去重键 ====================

    @Test
    fun 同一份几何的去重键相同() {
        val a = DisplaySamplePayload.contentKey(input())
        val b = DisplaySamplePayload.contentKey(input())
        assertEquals(a, b)
        // 个人偏好不参与去重：layout / result 变了键也不变
        val c = DisplaySamplePayload.contentKey(
            input(layout = LayoutPrefs(false, false, 0), result = SampleResult(true, true, true, listOf("player"), 5))
        )
        assertEquals(a, c)
    }

    @Test
    fun 几何或型号变了去重键就变() {
        val base = DisplaySamplePayload.contentKey(input())
        assertNotEquals(base, DisplaySamplePayload.contentKey(input(bounds = InsetsBox(8, 3, 6, 9))))
        assertNotEquals(base, DisplaySamplePayload.contentKey(input(shape = "ellipse")))
        assertNotEquals(
            base,
            DisplaySamplePayload.contentKey(input(device = DisplayDeviceInfo.withoutModel("watch", 30)))
        )
        assertNotEquals(base, DisplaySamplePayload.contentKey(input(physW = 480)))
    }

    @Test
    fun 反馈去重键按内容算() {
        val base = DisplaySamplePayload.feedbackKey(feedback())
        assertEquals(base, DisplaySamplePayload.feedbackKey(feedback(issues = listOf("unclickable", "clipped"))))
        assertNotEquals(base, DisplaySamplePayload.feedbackKey(feedback(rating = 3)))
        assertNotEquals(base, DisplaySamplePayload.feedbackKey(feedback(comment = "别的")))
    }

    @Test
    fun sha256是六十四位小写十六进制() {
        val hex = DisplaySamplePayload.sha256Hex("abc")
        assertEquals(64, hex.length)
        assertTrue(hex.all { it in "0123456789abcdef" })
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            hex
        )
    }

    @Test
    fun 报文不是合法JSON时给出可读原因() {
        val v = DisplaySamplePayload.validateSampleText("{不是 json")
        assertFalse(v.ok)
        assertTrue(v.reason.contains("JSON"))
        assertNull(DisplaySamplePayload.validateSampleText("{}").errors.firstOrNull { it.contains("JSON") })
    }
}
