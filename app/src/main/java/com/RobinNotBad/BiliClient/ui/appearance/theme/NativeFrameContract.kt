package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject

/** 原生页面的外框，不向主题传递 View、控件资源 ID、数据或操作。 */
object NativeFrameContract {
    const val CAPABILITY = "page.native_frame_v1"
    const val PREFIX = "native.frame."
    const val PROVIDER_TAG = "theme-native-frame:"
    val publicPages = setOf(
        "video.detail", "search.main", "message.center", "user.profile", "user.myspace", "downloads.list",
        "home.recommend", "dynamic.feed", "favorite.folders", "favorite.videos", "user.history",
        "home.popular", "home.ranking", "home.precious", "home.hotsearch", "home.live", "home.bangumi",
        "home.follow", "home.watch_later", "home.timeline", "dynamic.detail", "reply.detail", "article.detail", "live.detail"
    )
    // 只有整个主体直接依赖顶栏的原生布局可以将其停靠到底部。安装时还会检查真实布局。
    val dockable = setOf("video.detail", "user.profile", "user.myspace", "message.center", "dynamic.detail")
    private val provider = Regex("""ext\.[a-z][a-z0-9_]{0,31}\.[a-z][a-z0-9_]{0,47}""")
    private val colors = setOf("\$background", "\$surface", "\$card")
    fun supported(id: String) = id in publicPages || provider.matches(id)
    /** 只信任已编译原生根视图的自愿声明；已登记的其他页（如伪装、登录）不能借标记改身份。 */
    fun pageId(publicId: String?, rootTag: Any?): String? {
        if (publicId != null) return publicId.takeIf { it in publicPages }
        val tag = rootTag as? String ?: return null
        return if (tag.startsWith(PROVIDER_TAG)) tag.removePrefix(PROVIDER_TAG).takeIf(provider::matches) else null
    }

    fun checkRaw(doc: JSONObject, target: String): List<String> {
        if (!target.startsWith(PREFIX)) return emptyList()
        return try {
            fun fields(o: JSONObject, vararg names: String) {
                val iter = o.keys()
                while (iter.hasNext()) require(iter.next() in names) { "有不支持的字段" }
            }
            fun style(o: JSONObject) {
                if (o.has("paddingHDp")) {
                    val n = o.opt("paddingHDp") as? Number
                    require(n != null && n.toDouble() in 0.0..12.0) { "水平留白须为 0–12dp" }
                }
                if (o.has("bg")) require(o.opt("bg") in colors) { "只接受语义背景色" }
            }
            val page = target.removePrefix(PREFIX)
            require(supported(page) && doc.opt("target") == target && (doc.opt("dslVersion") as? Number)?.toString() == "2") { "页面或版本不支持" }
            fields(doc, "dslVersion", "target", "root")
            val root = doc.getJSONObject("root")
            fields(root, "type", "bg", "paddingHDp", "children"); style(root)
            val nodes = root.getJSONArray("children")
            require(root.opt("type") == "column" && nodes.length() == 2) { "须保留 header 和 body" }
            val order = (0 until 2).map { i ->
                val node = nodes.getJSONObject(i)
                require(node.opt("type") == "slot") { "子节点必须是原生槽位" }
                val id = node.optString("slot")
                if (id == "header") {
                    fields(node, "type", "slot", "bg", "paddingHDp", "minHeightDp", "gravity")
                    style(node)
                    if (node.has("minHeightDp")) {
                        val h = node.opt("minHeightDp") as? Number
                        require(h != null && h.toDouble() in 28.0..48.0) { "页头最小高度须为 28–48dp" }
                    }
                    if (node.has("gravity")) require(node.optString("gravity") in setOf("start","center","end")) { "标题对齐不支持" }
                }
                else { require(id == "body") { "未知槽位" }; fields(node,"type","slot") }
                id
            }
            require(order.toSet() == setOf("header","body") && (order.first() == "header" || page in dockable)) { "槽位重复或目标页不支持底部停靠" }
            emptyList()
        } catch (e: Exception) { listOf("$target: ${e.message}") }
    }

    fun checkMapping(doc: LayoutDocument, key: String, def: ThemeDefinition): List<String> {
        if (!key.startsWith(PREFIX) && !doc.target.startsWith(PREFIX)) return emptyList()
        return if (doc.target == key && CAPABILITY in def.manifest.requires) emptyList()
        else listOf("$key: 目标须一致并显式声明 $CAPABILITY")
    }
}
