package com.RobinNotBad.BiliClient.util.view

/**
 * 圆屏底栏的竖向压缩规则（与 Android View 解耦，便于纯 JVM 单测）。
 *
 * 列表操作条的 `minHeight` 是给方屏保留触控热区用的；宽屏档（≥200dp）会把它抬到 48dp。
 * 但圆屏的底栏本身已经被弧线收窄，文字居中时这 48dp 里上下各有十几 dp 的空白，视觉上
 * 就是一条「虚高」的底栏。圆屏下只压缩 **高度为 wrap_content 的按钮**：去掉额外的最小
 * 高度，让按钮回到「文字行高 + 原有上下 padding」的自然高度；固定高度的自定义条不动。
 */
object RoundBottomBarPolicy {
    /**
     * 圆屏下按钮实际应使用的最小高度（px）。
     *
     * @param minHeightPx 当前解析出的 `minHeight`（已含资源分档换算）
     * @param wrapContent 按钮高度是否是 `wrap_content`
     * @return 圆屏压缩后的 `minHeight`；非 wrap_content 原样返回，避免把固定高度的条压扁
     */
    fun compactedMinHeightPx(minHeightPx: Int, wrapContent: Boolean): Int {
        if (!wrapContent || minHeightPx <= 0) return minHeightPx
        return 0
    }

    /**
     * 圆屏底栏求弦宽时采用的垂直边界来源。
     *
     * 自动缩字（`autoSize`）按钮的文字行高会随可用宽度变化：如果按 `lineTop/lineBottom`
     * 反推左右 `padding`，会出现「窄 → 字小 → 行框离开底边 → 弦变宽 → 字大 → 行框贴近底边
     * → 弦变窄」的反馈振荡死循环（例如更新页 `44dp` 固定高度 `MaterialButton` 叠加
     * `WatchChrome.fitSingleLine`）。按按钮自身或栏内容盒求弦即可彻底打破闭环。
     */
    enum class VerticalBoundsMode {
        /** 取整条栏的内容盒上下沿（紧凑行或横向基线对齐容器最稳）。 */
        BAR_CONTENT_BOX,

        /** 取子按钮自身上下沿（固定高度自动缩字按钮不随文字行高跳动）。 */
        VIEW_BOUNDS,

        /** 取文字实际行框上下沿（普通静态字号 TextView，贴合文字最精确）。 */
        LINE_BOX,
    }

    /**
     * 选择求圆弦宽时的垂直边界策略。
     *
     * @param fixedLineBox 是否已被 `compactTextButtons` 固定为紧凑单行
     * @param autoSized 是否启用了平台/Compat 自动缩字
     * @param horizontalBaselineAligned 父容器是否是启用了 `baselineAligned` 的横向 `LinearLayout`
     */
    fun verticalBoundsMode(
        fixedLineBox: Boolean,
        autoSized: Boolean,
        horizontalBaselineAligned: Boolean = false
    ): VerticalBoundsMode = when {
        fixedLineBox -> VerticalBoundsMode.BAR_CONTENT_BOX
        autoSized && horizontalBaselineAligned -> VerticalBoundsMode.BAR_CONTENT_BOX
        autoSized -> VerticalBoundsMode.VIEW_BOUNDS
        else -> VerticalBoundsMode.LINE_BOX
    }

    /**
     * 按按钮文案估算圆屏/紧屏多选底栏的横向 `layout_weight`。
     *
     * 「退出多选」（4 个汉字）与「全选 / 删除」（2 个汉字）等宽平分时，在圆屏底边弦宽内
     * 长文案会被压成只有半个字宽而省略。按 CJK=2、ASCII=1 计权并保留最小权重 4，
     * 即可把多余空白让给「退出多选」，同时保住短按钮的可点热区。
     */
    fun selectionBarWeight(label: CharSequence?): Float {
        if (label.isNullOrEmpty()) return 4f
        var units = 0
        for (i in 0 until label.length) {
            units += if (label[i].code > 0x7F) 2 else 1
        }
        return units.coerceAtLeast(4).toFloat()
    }
}
