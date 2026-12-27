package com.RobinNotBad.BiliClient.util.view

/**
 * 契约 §7 的控件边界规则：摆放、越界判定、场景语义。
 *
 * 与 `scripts/display_profile_preview.py` 的 `layout` / `check_geometry` /
 * `check_semantics` / `check_scenarios` / `needs_band` **逐条对应**，
 * 规则参数都来自 `layout-rules.json`。要改规则先改 `docs/display-samples.md` §7。
 *
 * 关键约定（契约 §7）：
 * - 纵向：控件落在 `safe()` 框里；是否越出**校准纵向区间**用 `containsVertical` 判
 *   （`band()` 越界不抛异常而是先夹取，所以不能靠抛异常判越界）。
 * - 横向：每个控件只吃一个来源——`band`（按纵向区间收进形状）或 `safe`（页面级），**不叠加**。
 */

/** 一个控件在某档屏幕上的矩形（屏幕坐标，px）。 */
data class ControlRect(
    val id: String,
    val title: String,
    val source: String,
    val page: String,
    val yTop: Int,
    val yBottom: Int,
    val xLeft: Int,
    val xRight: Int,
    /** 横向可用宽度（band / safe 区间宽度，窄按钮按实际宽度算之前）。 */
    val availableWidth: Int,
    /** 纵向区间被 `expect.controlOverrides` 覆盖过。 */
    val overridden: Boolean,
    /** 纵向区间是否整体落在校准纵向可视区内。 */
    val verticalOk: Boolean
)

/** 一条越界 / 不可用记录。 */
data class Violation(val control: String, val kind: String, val detail: String)

data class LayoutResult(
    val rects: Map<String, ControlRect>,
    val safe: RoundInsets.Insets,
    /** 规则文件自相矛盾（同一控件在不同页面算出不同矩形）时非空。 */
    val errors: List<String>
)

data class SemanticReport(val errors: List<String>, val warnings: List<String>, val notes: List<String>)

data class SampleReport(
    val errors: List<String>,
    val warnings: List<String>,
    val notes: List<String>,
    val rects: Map<String, ControlRect>,
    val safe: RoundInsets.Insets?,
    val violations: List<Violation>
)

object DisplayProfileLayout {

    // ------------------------------------------------------------ 摆放

    /** 按契约 §7 摆放控件：纵向落在 safe() 框内，横向只取一个来源。 */
    fun layout(profile: ScreenProfile, rules: DisplayProfileRules, expect: SampleExpect): LayoutResult {
        val safe = profile.safe(rules.paddingPercents)
        val safeTop = safe.top
        val safeBottom = safe.bottom
        val safeH = profile.height - safeTop - safeBottom
        val rects = LinkedHashMap<String, ControlRect>()
        val errors = ArrayList<String>()
        for (page in rules.pages) {
            var topCursor = safeTop
            var bottomCursor = profile.height - safeBottom
            // 稳定排序：先 top 锚后 bottom 锚，同锚按 order（与预览工具一致）
            val controls = page.controls.mapNotNull { rules.controls[it] }
                .sortedWith(compareBy<ControlRule> { if (it.anchor == "top") 0 else 1 }.thenBy { it.order })
            for (ctl in controls) {
                val height = maxOf(
                    1,
                    minOf(ctl.heightPx, Math.floorDiv(safeH * ctl.heightFracMaxPercent, 100))
                )
                var yTop: Int
                var yBottom: Int
                if (ctl.anchor == "top") {
                    yTop = topCursor
                    yBottom = topCursor + height
                    topCursor = yBottom
                } else {
                    yBottom = bottomCursor
                    yTop = bottomCursor - height
                    bottomCursor = yTop
                }
                if (ctl.marginPx != 0) {
                    if (ctl.anchor == "bottom") {
                        yBottom -= ctl.marginPx
                        yTop -= ctl.marginPx
                    } else {
                        yTop += ctl.marginPx
                        yBottom += ctl.marginPx
                    }
                }
                val override = expect.controlOverrides[ctl.id]
                val overridden = override != null
                if (override != null) {
                    yTop = override.first
                    yBottom = override.second
                }
                // band() 越界不抛异常而是夹取，越界判定交给 containsVertical（契约 §7.3）
                val verticalOk = profile.containsVertical(yTop, yBottom)
                val xLeft: Int
                val xRight: Int
                val availableWidth: Int
                if (ctl.source == "band") {
                    val ins = profile.band(yTop, yBottom)
                    xLeft = ins.left
                    xRight = profile.width - ins.right
                    availableWidth = maxOf(0, profile.width - ins.left - ins.right)
                } else {
                    // 未按 band 适配的控件只吃页面级 safe()，不得再叠加 band
                    xLeft = safe.left
                    xRight = profile.width - safe.right
                    availableWidth = maxOf(0, profile.width - safe.left - safe.right)
                }
                var left = xLeft
                var right = xRight
                if (ctl.widthPx != 0 && ctl.align != "fill") {
                    val want = minOf(ctl.widthPx, maxOf(0, right - left))
                    if (ctl.align == "end") {
                        left = right - want
                    } else if (ctl.align == "center") {
                        left += Math.floorDiv(right - left - want, 2)
                    }
                    right = left + want
                }
                val rect = ControlRect(
                    id = ctl.id, title = ctl.title, source = ctl.source, page = page.id,
                    yTop = yTop, yBottom = yBottom, xLeft = left, xRight = right,
                    availableWidth = availableWidth, overridden = overridden, verticalOk = verticalOk
                )
                val previous = rects[ctl.id]
                if (previous == null) {
                    rects[ctl.id] = rect
                } else if (previous.yTop != rect.yTop || previous.yBottom != rect.yBottom ||
                    previous.xLeft != rect.xLeft || previous.xRight != rect.xRight
                ) {
                    errors += "控件 ${ctl.id} 在不同页面算出的矩形不一致，规则文件有误"
                }
            }
        }
        return LayoutResult(rects, safe, errors)
    }

    // ------------------------------------------------------------ 几何检查

    fun checkGeometry(
        profile: ScreenProfile,
        rules: DisplayProfileRules,
        expect: SampleExpect
    ): Pair<LayoutResult, List<Violation>> {
        val result = layout(profile, rules, expect)
        val thresholds = rules.thresholds(expect)
        val violations = ArrayList<Violation>()
        for ((cid, rect) in result.rects) {
            val ctl = rules.controls.getValue(cid)
            if (!rect.verticalOk) {
                violations += Violation(
                    cid, "vertical-out",
                    "纵向 [${rect.yTop},${rect.yBottom}] 越出校准纵向区间 " +
                        "[${profile.top},${profile.height - profile.bottom}]"
                )
            }
            if (rect.yTop < result.safe.top || rect.yBottom > profile.height - result.safe.bottom) {
                violations += Violation(
                    cid, "outside-safe",
                    "纵向 [${rect.yTop},${rect.yBottom}] 越出 safe() 框 " +
                        "[${result.safe.top},${profile.height - result.safe.bottom}]"
                )
            }
            if (rect.availableWidth < thresholds.minUsableWidthPx) {
                violations += Violation(
                    cid, "unusable-width",
                    "可用宽度 ${rect.availableWidth} < 阈值 ${thresholds.minUsableWidthPx}"
                )
            }
            if (rect.availableWidth <= 0 || rect.yBottom - rect.yTop <= 0) {
                violations += Violation(
                    cid, "degenerate",
                    "矩形退化：可用宽度 ${rect.availableWidth}、高度 ${rect.yBottom - rect.yTop}"
                )
            }
            if (ctl.source == "band" &&
                (rect.xLeft < profile.left || rect.xRight > profile.width - profile.right)
            ) {
                violations += Violation(
                    cid, "horizontal-out",
                    "横向 [${rect.xLeft},${rect.xRight}] 越出 band 区间"
                )
            }
            if (ctl.source == "safe" &&
                (rect.xLeft < result.safe.left || rect.xRight > profile.width - result.safe.right)
            ) {
                violations += Violation(
                    cid, "horizontal-out",
                    "横向 [${rect.xLeft},${rect.xRight}] 越出 safe() 框"
                )
            }
            if (ctl.readable) {
                val rowHeight = rect.yBottom - rect.yTop
                if (rowHeight < thresholds.minRowHeightPx) {
                    violations += Violation(
                        cid, "row-too-short",
                        "行高 $rowHeight < 最小可读高度 ${thresholds.minRowHeightPx}"
                    )
                }
                val textWidth = (rect.xRight - rect.xLeft) - 2 * thresholds.textInsetPx
                if (textWidth < thresholds.minTextWidthPx) {
                    violations += Violation(
                        cid, "text-too-narrow",
                        "文字宽度 $textWidth < 阈值 ${thresholds.minTextWidthPx}"
                    )
                }
                if (rect.xLeft + thresholds.textInsetPx - profile.left < thresholds.textInsetPx) {
                    violations += Violation(cid, "text-flush", "文字贴到可视区边缘")
                }
            }
        }
        if (!expect.allowOverlap) {
            val expected = expect.expectOutOfBounds.toSet()
            for (page in rules.pages) {
                val items = page.controls.mapNotNull { result.rects[it] }
                    .sortedWith(
                        compareBy<ControlRect> { it.yTop }.thenBy { it.yBottom }.thenBy { it.id }
                    )
                for (i in 0 until items.size - 1) {
                    val a = items[i]
                    val b = items[i + 1]
                    if (a.yBottom > b.yTop) {
                        // 记在「被标注为预期越界」的那一方身上，方便回归定位
                        if (b.id in expected && a.id !in expected) {
                            violations += Violation(b.id, "overlap", "与 ${a.id} 纵向重叠")
                        } else {
                            violations += Violation(a.id, "overlap", "与 ${b.id} 纵向重叠")
                        }
                    }
                }
            }
        }
        return result to violations
    }

    /** 不做 band 适配（直接吃校准四边）会不会越出形状——用来证明样本真的在考 band。 */
    fun needsBand(sample: DisplayProfileSample, rules: DisplayProfileRules): Boolean {
        val p = sample.profile
        if (p.shape == ScreenProfile.Shape.CIRCLE || p.shape == ScreenProfile.Shape.ELLIPSE ||
            p.radii.any { it > 0 }
        ) {
            val result = layout(p, rules, sample.expect)
            return result.rects.values.any { it.source == "band" && it.availableWidth < p.w }
        }
        return false
    }

    // ------------------------------------------------------------ 语义检查

    fun checkSemantics(sample: DisplayProfileSample, rules: DisplayProfileRules): SemanticReport {
        val errors = ArrayList<String>()
        val warnings = ArrayList<String>()
        val notes = ArrayList<String>()
        val p = sample.profile
        val invalid = sample.invalid
        if (!invalid) {
            if (!(p.width in 16..16384 && p.height in 16..16384)) {
                errors += "物理尺寸 ${p.width}x${p.height} 超出 16..16384"
            }
            if (sample.densityDpi !in 40..1280) errors += "densityDpi ${sample.densityDpi} 超出 40..1280"
            if (!(sample.fontScale >= 0.5 && sample.fontScale <= 3.0)) {
                errors += "fontScale ${sample.fontScale} 超出 0.5..3"
            }
            if (!(sample.uiScale >= 0.25 && sample.uiScale <= 4.0)) {
                errors += "uiScale ${sample.uiScale} 超出 0.25..4"
            }
            if (p.rotation !in 0..3) errors += "rotation ${p.rotation} 超出 0..3"
            if (sample.sdkInt !in 1..40) errors += "sdkInt ${sample.sdkInt} 超出 1..40"
            val insetsSides = listOf(
                "left" to sample.insets.left, "top" to sample.insets.top,
                "right" to sample.insets.right, "bottom" to sample.insets.bottom
            )
            val boundsSides = listOf("left" to p.left, "top" to p.top, "right" to p.right, "bottom" to p.bottom)
            for (i in 0..3) {
                val side = insetsSides[i].first
                val inset = insetsSides[i].second
                val limit = if (side == "left" || side == "right") p.width else p.height
                if (inset < 0 || inset > limit) errors += "insets.$side=$inset 超出 0..$limit"
                val bound = boundsSides[i].second
                if (bound < 0 || bound >= limit) errors += "bounds.$side=$bound 超出 0..$limit（不含）"
                if (bound < inset) {
                    notes += "bounds.$side=$bound 小于 insets.$side=$inset（内容可能被系统栏压住）"
                }
            }
            if (p.w < 1 || p.h < 1) errors += "可视区域 ${p.w}x${p.h} 至少要 1x1"
            p.radii.forEachIndexed { index, radius ->
                if (radius < 0 || radius > p.maxRadius) {
                    errors += "radii[$index]=$radius 超出 0..${p.maxRadius}"
                }
            }
            if (p.shape == ScreenProfile.Shape.CIRCLE && p.w != p.h) {
                warnings += "shape=circle 但可视区域 ${p.w}x${p.h} 不是正方（shape_mismatch）"
            }
            if (p.shape == ScreenProfile.Shape.RECT && p.radii.any { it != 0 }) {
                warnings += "shape=rect 但半径非全 0（shape_mismatch）"
            }
            if (sample.systemReportsRound &&
                p.shape != ScreenProfile.Shape.CIRCLE && p.shape != ScreenProfile.Shape.ELLIPSE
            ) {
                notes += "系统报告圆屏但校准形状是 ${p.shape.name.lowercase()}（以用户校准为准）"
            }
        }
        val ratioIssue = when {
            p.w * 2 < p.width || p.h * 2 < p.height -> "可视区域不足物理屏的 50%"
            p.w * 10 < p.width * 7 || p.h * 10 < p.height * 7 -> "可视区域不足物理屏的 70%（small_visible）"
            else -> null
        }
        if (ratioIssue != null) {
            if (invalid) {
                notes += "预期：$ratioIssue（样本故意如此，valid() 必须拒绝）"
            } else if (p.valid()) {
                // valid() 已把 70% 当硬下限，合法样本不该走到这里
                errors += "$ratioIssue，但 valid() 仍为 true（主源码与契约 §1.2 不一致）"
            }
            // valid() 为 false 的情况（可视区过小只是原因之一）由下面「expect.invalid 与 valid() 不一致」统一报
        }
        if (p.valid() == invalid) {
            errors += "expect.invalid=$invalid 与 ScreenProfile.valid()=${p.valid()} 不一致"
        }
        if (!invalid && ScreenProfile.decode(p.encode()) != p) {
            errors += "decode(encode()) 往返不一致"
        }
        if (invalid && ScreenProfile.decode(p.encode()) != null) {
            errors += "非法配置竟然能 decode 回来"
        }
        // 主源码（不属于契约 §7）：合法样本不该触发开机自动回退；非法样本必须被判 INVALID
        val reason = CalibrationRecoveryPolicy.rollbackReason(p)
        if (invalid) {
            if (reason != CalibrationRecoveryPolicy.Reason.INVALID) {
                errors += "非法样本的回退原因应为 INVALID，实际 $reason"
            }
        } else if (reason != null) {
            errors += "合法样本不应触发自动回退（CalibrationRecoveryPolicy）：$reason"
        }
        return SemanticReport(errors, warnings, notes)
    }

    // ------------------------------------------------------------ 场景语义

    fun checkScenarios(sample: DisplayProfileSample, rules: DisplayProfileRules): List<String> {
        val errors = ArrayList<String>()
        for (tag in sample.scenarios) {
            val rule = rules.scenarioRules[tag]
            if (rule == null) {
                errors += "场景 $tag 没有定义语义"
                continue
            }
            for ((key, want) in rule) {
                if (!scenarioHolds(key, want, sample)) errors += "场景 $tag 不满足 $key=$want"
            }
        }
        return errors
    }

    /** 场景谓词：标签必须真的具备它声称的特征，防止样本被改坏后仍然通过。 */
    fun scenarioHolds(key: String, want: Any, sample: DisplayProfileSample): Boolean {
        val p = sample.profile
        return when (key) {
            "shape" -> p.shape.name.equals(want as String, ignoreCase = true)
            "shapeNot" -> !p.shape.name.equals(want as String, ignoreCase = true)
            "widthPx" -> p.width == intOf(want)
            "heightPx" -> p.height == intOf(want)
            "maxSidePxMax" -> maxOf(p.width, p.height) <= intOf(want)
            "minSidePxMin" -> minOf(p.width, p.height) >= intOf(want)
            "aspectRatioMinPercent" ->
                maxOf(p.width, p.height) * 100 >= intOf(want) * minOf(p.width, p.height)
            "densityDpiMax" -> sample.densityDpi <= intOf(want)
            "densityDpiMin" -> sample.densityDpi >= intOf(want)
            "fontScaleMin" -> sample.fontScale >= doubleOf(want)
            "uiScaleNot" -> sample.uiScale != doubleOf(want)
            "insetsNonZero" ->
                sample.insets.left > 0 || sample.insets.top > 0 ||
                    sample.insets.right > 0 || sample.insets.bottom > 0
            "boundsAsymmetric" -> !(p.left == p.right && p.top == p.bottom)
            "radiiUneven" -> p.radii.toSet().size > 1
            "square" -> p.width == p.height
            "radiusRatioMinPercent" ->
                (p.radii.maxOrNull() ?: 0) * 100 >= intOf(want) * minOf(p.w, p.h)
            "rotationPairRequired" -> !sample.expect.rotationPair.isNullOrBlank()
            "invalid" -> sample.invalid == (want as Boolean)
            "systemReportsRound" -> sample.systemReportsRound == (want as Boolean)
            "expectOutOfBoundsRequired" -> sample.expect.expectOutOfBounds.isNotEmpty()
            else -> throw IllegalArgumentException("规则文件里出现未知场景谓词 $key")
        }
    }

    private fun intOf(value: Any): Int = (value as Number).toInt()

    private fun doubleOf(value: Any): Double = (value as Number).toDouble()

    // ------------------------------------------------------------ 单样本汇总

    fun checkSample(sample: DisplayProfileSample, rules: DisplayProfileRules): SampleReport {
        val semantics = checkSemantics(sample, rules)
        val errors = ArrayList(semantics.errors)
        errors += checkScenarios(sample, rules)
        val notes = ArrayList(semantics.notes)
        var rects: Map<String, ControlRect> = emptyMap()
        var safe: RoundInsets.Insets? = null
        var violations: List<Violation> = emptyList()
        if (!sample.invalid) {
            val (result, found) = checkGeometry(sample.profile, rules, sample.expect)
            rects = result.rects
            safe = result.safe
            violations = found
            if (result.errors.isNotEmpty()) {
                errors += "布局计算失败：" + result.errors.joinToString("；")
                return SampleReport(errors, semantics.warnings, notes, rects, safe, violations)
            }
            val expected = sample.expect.expectOutOfBounds.toSet()
            for (violation in violations) {
                if (violation.control in expected) {
                    notes += "预期越界（已标注）：${violation.control} ${violation.kind} —— ${violation.detail}"
                } else {
                    errors += "控件 ${violation.control} ${violation.kind}：${violation.detail}"
                }
            }
            for (cid in expected) {
                if (violations.none { it.control == cid }) {
                    errors += "expect.expectOutOfBounds 标了 $cid，但它并没有越界"
                }
            }
            val p = sample.profile
            if (!needsBand(sample, rules) &&
                (p.shape == ScreenProfile.Shape.CIRCLE || p.shape == ScreenProfile.Shape.ELLIPSE ||
                    p.radii.any { it > 0 })
            ) {
                errors += "这个样本声称有形状切割，但没有任何 band 控件需要收进形状（样本失去意义）"
            }
        }
        return SampleReport(errors, semantics.warnings, notes, rects, safe, violations)
    }
}
