package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.util.SettingsKeys

/** 设置元数据只描述原生表单。排序组复用 number 的值，播放器等消费者无需读取新协议。 */
object ThemeSettingsForm {
    const val CAPABILITY = "settings.form_v1"
    val scopes = listOf("global", "list", SettingsKeys.PLAYER)
    private val groupId = Regex("[a-zA-Z0-9_-]{1,32}")
    fun validate(defs: List<ThemeSettingDef>, requires: List<String>): List<String> {
        if (CAPABILITY !in requires) return if (defs.any { it.scope != null || it.orderGroup != null })
            listOf("专属设置 scope/orderGroup 需要声明 $CAPABILITY") else emptyList()
        val errors = mutableListOf<String>()
        if (defs.size > 64) errors += "专属设置最多 64 项"
        for (d in defs) {
            if (d.scope != null && d.scope !in scopes) errors += "设置 ${d.id} 的 scope 非法"
            if (d.title.isBlank() || d.title.length > 128 || d.id.length > 64) errors += "设置标题或 ID 过长或为空"
        }
        for ((key, group) in defs.filter { it.orderGroup != null }.groupBy { it.orderGroup!! }) {
            val ranks = group.mapNotNull { it.defaultValue.toIntOrNull() }
            if (!groupId.matches(key) || group.size !in 2..12 || group.map { it.scope ?: "global" }.distinct().size != 1 ||
                ranks.toSet().size != group.size || ranks.any { it !in 0..1000 } ||
                group.any { d -> d.type != ThemeSettingType.NUMBER || d.bindTarget != null ||
                    d.min == null || d.max == null || !d.min.isFinite() || !d.max.isFinite() ||
                    ranks.any { it < d.min || it > d.max } }) errors += "专属设置排序组 $key 非法"
        }
        return errors
    }
}

/** 生命周期限定于一个原生编辑页：返回、取消或进程消失均不向宿主配置写入任何内容。 */
class ThemeSettingsDraft(val definition: ThemeDefinition, source: ThemeSettingsStore) {
    private val id = definition.manifest.id
    private val defs = definition.settings.associateBy { it.id }
    private val initial = defs.mapValues { source.explicit(id, it.key) }
    val preview = ThemeSettingsStore().also { copy ->
        for ((key, value) in initial) if (value != null) copy.write(id, defs.getValue(key), value)
    }
    private val touched = linkedSetOf<String>()
    fun value(d: ThemeSettingDef) = preview.readValidated(id, d).first
    fun set(d: ThemeSettingDef, value: String): String? {
        if (defs[d.id] != d || d.type == ThemeSettingType.SECTION) return "设置项不存在"
        val error = preview.write(id, d, value)
        if (error == null) touched += d.id
        return error
    }
    fun reset(d: ThemeSettingDef) {
        if (defs[d.id] != d || d.type == ThemeSettingType.SECTION) return
        preview.resetOne(id, d)
        touched += d.id
    }
    fun sorted(group: String) = definition.settings.filter { it.orderGroup == group }.sortedWith(
        compareBy({ value(it).toFloatOrNull() ?: 0f }, { it.defaultValue.toInt() })
    )
    /** 排序只在同组内生效；以作者的不同默认序号重新排列，而非用任意外部数值写入。 */
    fun move(group: String, fromId: String, to: Int): Boolean {
        val rows = sorted(group).toMutableList()
        val from = rows.indexOfFirst { it.id == fromId }
        if (from < 0 || to !in rows.indices || from == to) return false
        val ranks = rows.map { it.defaultValue.toInt() }.sorted()
        rows.add(to, rows.removeAt(from))
        rows.forEachIndexed { i, d -> if (ranks[i] == d.defaultValue.toInt()) reset(d) else set(d, ranks[i].toString()) }
        return true
    }
    fun resetPosition(d: ThemeSettingDef) {
        val group = d.orderGroup ?: return reset(d)
        val defaults = sorted(group).sortedBy { it.defaultValue.toInt() }
        move(group, d.id, defaults.indexOf(d))
        reset(d)
    }
    private fun changes() = touched.filter { initial[it] != preview.explicit(id, it) }
    val dirty get() = changes().isNotEmpty()
    internal fun canApply(target: ThemeSettingsStore): Boolean {
        val changed = changes()
        val groups = changed.mapNotNull { defs.getValue(it).orderGroup }.toSet()
        val related = defs.values.filter { it.orderGroup in groups }.map { it.id }
        return (changed + related).all { target.explicit(id, it) == initial[it] }
    }
    internal fun applyChanges(target: ThemeSettingsStore) {
        for (key in changes()) {
            val d = defs.getValue(key)
            val v = preview.explicit(id, key)
            if (v == null) target.resetOne(id, d) else check(target.write(id, d, v) == null)
        }
    }
}
