package com.RobinNotBad.BiliClient.util

import java.text.Collator
import java.util.Locale

/**
 * 缓存页「按字段排序」的规则（26.12.03 控制台反馈 #385）。
 *
 * 与 [LocalListSort] 分工：
 * - [LocalListSort] 管**手动顺序**：用户长按拖出来的次序，靠持久化的标题序还原；
 * - 本对象管**字段排序**：名字 / 下载时间 / 大小 / 时长；原合集顺序另用已知 rank，不改手动顺序。
 *
 * 与那份一样是纯函数、只碰下标与数值，能在没有 Robolectric 的 JVM 单测里跑；
 * 偏好存取在 [CacheSortStore]，弹窗与按钮在 LocalListActivity。
 *
 * 三条口径（26.12.03 与用户逐条定下）：
 * 1. 未知值固定排末尾，不随方向翻转——时长没探全、修改时间为 0 的条目如果混进排序里，
 *    每切一次方向就会有一批「看起来随机」的东西窜到最前面。
 * 2. 值相等时保持扫描顺序（[sortedWith] 是稳定排序），一次重排不会让整张表抖动。
 * 3. 只排视频：夹与夹之间仍然只靠长按拖动（见 CacheListAdapter.rebuildFlatList 的注释）。
 */
object CacheSortOrder {

    /** 排序字段。[MANUAL] 表示「用户拖出来的顺序」，不在本对象的排序范围内。 */
    enum class Field {
        MANUAL,
        NAME,
        TIME,
        SIZE,
        DURATION,
        COLLECTION;

        /**
         * 默认方向：名字从 A 到 Z，其余「新的 / 大的 / 长的」在前。
         *
         * 这几个方向不是随手定的：反馈原文列的就是「下载时间升降序 / 名字升降序 / 大小升降 / 时长升降」，
         * 而用户第一次点进来最想看到的通常是最近下的、最大的那几条。
         */
        val defaultAscending: Boolean
            get() = this == NAME || this == COLLECTION

        /** 持久化用的短名。不直接用 enum name：偏好是长期存档，改名会静默失效。 */
        val key: String
            get() = when (this) {
                MANUAL -> "manual"
                NAME -> "name"
                TIME -> "time"
                SIZE -> "size"
                DURATION -> "duration"
                COLLECTION -> "collection"
            }

        companion object {
            /** 存档值 -> 字段。认不出（旧版本、手改过的偏好）一律回落到手动顺序。 */
            fun fromKey(key: String?): Field = when (key) {
                "name" -> NAME
                "time" -> TIME
                "size" -> SIZE
                "duration" -> DURATION
                "collection" -> COLLECTION
                else -> MANUAL
            }
        }
    }

    /** 一次排序的完整口径：按什么排 + 方向。 */
    data class Spec(val field: Field, val ascending: Boolean) {
        companion object {
            /** 默认口径：手动顺序，与加这个功能之前的行为完全一致。 */
            val MANUAL = Spec(Field.MANUAL, true)

            /** 指定字段 + 该字段的默认方向。 */
            fun of(field: Field): Spec = Spec(field, field.defaultAscending)
        }
    }

    /** 没有选择过排序时：分类夹默认原合集，根页保持原来的手动顺序；已选择的档位不覆盖。 */
    fun fieldForScope(savedKey: String?, classifiedFolder: Boolean): Field =
        if (savedKey == null && classifiedFolder) Field.COLLECTION else Field.fromKey(savedKey)

    /**
     * 菜单里点了一项之后的新口径。
     *
     * 点的是当前字段 = 切方向（A→Z 变 Z→A）；点的是别的字段 = 换过去并回到该字段的默认方向。
     * 「再点同一项切方向」让手表上少一个方向按钮、少一次误触。
     */
    fun pick(current: Spec, field: Field): Spec {
        if (field == Field.MANUAL) return Spec.MANUAL
        if (field == Field.COLLECTION) return Spec.of(field) // 原合集只有自然顺序。
        return if (current.field == field) Spec(field, !current.ascending) else Spec.of(field)
    }

    /**
     * 按 [spec] 排列一组扫描下标。
     *
     * @param scanIndices 待排序的原始下标（调用方已按扫描顺序收好，也决定了「值相等」时的先后）
     * @param titleAt / timeAt / sizeAt / durationAt 取该下标的字段值；用不到的那几个不会被调用
     * @return 排好的原始下标（新列表）；未知值追加在末尾，MANUAL 原样返回
     */
    fun order(
        scanIndices: List<Int>,
        spec: Spec,
        titleAt: (Int) -> String,
        timeAt: (Int) -> Long,
        sizeAt: (Int) -> Long,
        durationAt: (Int) -> Long,
        collectionRankAt: (Int) -> CacheCollectionOrder.Rank? = { null }
    ): List<Int> {
        if (spec.field == Field.MANUAL || scanIndices.size <= 1) return ArrayList(scanIndices)
        if (spec.field == Field.COLLECTION) return CacheCollectionOrder.order(scanIndices, collectionRankAt)

        // 中文标题按拼音排：Collator(Locale.CHINA) 认拼音次序；直接 compareTo 是按 UTF-16 码位排，
        // 用户看到的就是「按字的 Unicode 编号」那种乱序。Collator 不是线程安全的，这里每次现建一个。
        val collator = if (spec.field == Field.NAME) Collator.getInstance(Locale.CHINA) else null
        val comparator: Comparator<Int> = when (spec.field) {
            Field.NAME -> Comparator { a, b -> collator!!.compare(titleAt(a), titleAt(b)) }
            Field.TIME -> Comparator { a, b -> timeAt(a).compareTo(timeAt(b)) }
            Field.SIZE -> Comparator { a, b -> sizeAt(a).compareTo(sizeAt(b)) }
            Field.DURATION -> Comparator { a, b -> durationAt(a).compareTo(durationAt(b)) }
            Field.MANUAL, Field.COLLECTION -> Comparator { _, _ -> 0 }
        }

        val isKnown: (Int) -> Boolean = when (spec.field) {
            Field.NAME -> { index -> titleAt(index).isNotBlank() }
            Field.TIME -> { index -> timeAt(index) > 0L }
            Field.SIZE -> { index -> sizeAt(index) > 0L }
            Field.DURATION -> { index -> durationAt(index) > 0L }
            Field.MANUAL, Field.COLLECTION -> { _ -> true }
        }

        val known = ArrayList<Int>(scanIndices.size)
        val unknown = ArrayList<Int>()
        for (index in scanIndices) {
            if (isKnown(index)) known.add(index) else unknown.add(index)
        }

        // 降序用 reversed() 而不是反向比较里再包一层：相等项仍然比较为 0，稳定排序照样保持扫描顺序
        val ordered = ArrayList<Int>(scanIndices.size)
        ordered.addAll(if (spec.ascending) known.sortedWith(comparator) else known.sortedWith(comparator.reversed()))
        ordered.addAll(unknown)
        return ordered
    }
}
