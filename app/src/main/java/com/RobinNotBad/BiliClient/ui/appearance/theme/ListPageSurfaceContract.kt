package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject

/** 列表页整页插槽。宿主继续持有列表、翻页、工具条、返回入口及所有交互。 */
object ListPageSurfaceContract {
    const val PREFIX = "list.surface."
    const val CAPABILITY = "list.surface_v1"
    val pages = setOf("home.recommend", "dynamic.feed", "favorite.folders", "favorite.videos", "user.history",
        "home.live", "home.hotsearch", "home.follow", "home.watch_later")
    val regions = setOf("header", "tools", "body", "footer")
    val states = setOf("loading", "empty", "error")
    private val colors = setOf("primary", "secondary", "background", "surface", "card")
    // 扩展 ID 只是一段稳定数据，不是包名、类名或可执行入口。
    private val extensionId = Regex("""ext\.[a-z][a-z0-9_]{0,31}\.[a-z][a-z0-9_]{0,47}""")
    fun target(page: String?): String? =
        page?.takeIf { it in pages || extensionId.matches(it) }?.let { PREFIX + it }
    fun defaultPage(id: String?): String? = id?.takeIf { it in pages }

    /** 在宽松 DSL 归一化之前解析；不能让未知字段、透明度或不合理尺寸静默生效。 */
    fun checkRaw(doc: JSONObject, key: String): List<String> {
        if (!key.startsWith(PREFIX)) return emptyList()
        return try {
            fun keys(o: JSONObject, vararg allowed: String) {
                val it = o.keys()
                while (it.hasNext()) require(it.next() in allowed) { "有未授权字段" }
            }
            fun number(o: JSONObject, name: String, low: Int, high: Int) {
                if (!o.has(name)) return
                val v = o.opt(name) as? Number
                require(v != null && v.toDouble() in low.toDouble()..high.toDouble()) { "$name 数值越界" }
            }
            fun color(o: JSONObject) {
                if (o.has("bg")) require(o.opt("bg") in colors.map { "\$$it" }) { "bg 只接受语义色" }
            }
            require(target(key.removePrefix(PREFIX)) == key && doc.opt("target") == key &&
                (doc.opt("dslVersion") as? Number)?.toDouble() == 2.0) { "非法目标或版本" }
            keys(doc, "target", "dslVersion", "root")
            val r = doc.getJSONObject("root")
            keys(r, "type", "children", "paddingDp", "bg")
            require(r.opt("type") == "column") { "整页必须是 column" }
            number(r, "paddingDp", 0, 12); color(r)
            val rows = r.getJSONArray("children")
            require(rows.length() == regions.size) { "须恰有四个不同的宿主区域" }
            val seen = mutableSetOf<String>()
            for (i in 0 until rows.length()) {
                val row = requireNotNull(rows.optJSONObject(i)) { "区域必须为对象" }
                val slot = row.optString("slot")
                require(row.opt("type") == "slot" && slot in regions && seen.add(slot)) { "缺少或重复区域" }
                keys(row, *if (slot == "body") arrayOf("type", "slot", "bg", "children") else arrayOf("type", "slot", "bg"))
                color(row)
                if (row.has("children")) {
                    val templates = row.getJSONArray("children")
                    require(templates.length() <= states.size) { "状态过多" }
                    val distinct = mutableSetOf<String>()
                    for (j in 0 until templates.length()) {
                        val state = requireNotNull(templates.optJSONObject(j)) { "状态必须为对象" }
                        keys(state, "type", "slot", "gravity", "paddingDp", "textSizeSp", "bold")
                        require(state.opt("type") == "slot" && state.optString("slot") in states &&
                            distinct.add(state.optString("slot"))) { "非法或重复状态" }
                        if (state.has("gravity")) require(state.opt("gravity") in setOf("top", "center", "bottom")) { "非法对齐" }
                        if (state.has("bold")) require(state.opt("bold") is Boolean) { "bold 须为布尔值" }
                        number(state, "paddingDp", 0, 16); number(state, "textSizeSp", 12, 24)
                    }
                }
            }
            emptyList()
        } catch (e: Exception) { listOf("$key: ${e.message}") }
    }

    fun checkMapping(doc: LayoutDocument, key: String, def: ThemeDefinition): List<String> {
        if (!key.startsWith(PREFIX) && !doc.target.startsWith(PREFIX)) return emptyList()
        return if (doc.target == key && CAPABILITY in def.manifest.requires) emptyList()
            else listOf("$key: 须声明 $CAPABILITY 且映射目标与文件一致")
    }
}

/** 仅对没有内容的首屏显示加载或失败；翻页错误不能盖住已加载的内容。 */
enum class ListSurfaceState { CONTENT, LOADING, EMPTY, ERROR;
    companion object {
        fun resolve(loading: Boolean, failed: Boolean, emptyShown: Boolean, hasContent: Boolean): ListSurfaceState =
            when {
                failed && (!hasContent || emptyShown) -> ERROR
                loading && (!hasContent || emptyShown) -> LOADING
                emptyShown -> EMPTY
                else -> CONTENT
            }
    }
}
