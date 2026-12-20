package com.RobinNotBad.BiliClient.ui.appearance.theme

import java.io.File
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test

/** 离线构建工具。只导出编译期公开契约，不打入 APK；不读取设备、账户或可选模块。 */
object AuthorPreviewInventory {
    private val stableId = Regex("[A-Za-z0-9._@/-]{1,128}")

    // 来自宿主注册表的稳定 ID 均为 ASCII；按键排序，确保快照可跨机器逐字节比较。
    private fun json(value: Any): String = when (value) {
        is String -> { require(stableId.matches(value)); "\"$value\"" }
        is Int, is Boolean -> value.toString()
        is Collection<*> -> value.map { it as String }.sorted().joinToString(", ", "[", "]") { json(it) }
        is Map<*, *> -> value.entries.sortedBy { it.key as String }
            .joinToString(",\n", "{\n", "\n}") { json(it.key as String) + ": " + json(it.value!!) }
        else -> error("未知的字段类型")
    }

    // 相邻版本在公共注册表之外定义了带前缀的布局目标。不反射、不扫描模块；
    // 只对已声明能力，用固定的合成主题向生产导入器询问公开 pageId 和唯一虚构提供方。
    private fun accepts(target: String, capability: String, slots: List<String>): Boolean {
        val nodes = slots.joinToString(",") { """{"type":"slot","slot":"$it"}""" }
        val input = mapOf(
            "manifest.json" to """{"schemaVersion":1,"id":"org.example.fixture","name":"Fixture","author":"SDK","version":"1","requires":["$capability"]}""",
            "theme.json" to """{"layouts":{"$target":"layouts/view.json"}}""",
            "layouts/view.json" to """{"dslVersion":2,"target":"$target","root":{"type":"column","children":[$nodes]}}"""
        )
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, text) in input) {
                zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
        }
        return ThemePackageCodec.decodeZipBytes(bytes.toByteArray()).isSuccess
    }

    fun render(): String {
        val registry = DefaultHostExtensionRegistry
        val pages = registry.allPages().filterNot { it.isolatedTheme }.associate { page ->
            page.pageId to mapOf(
                "components" to page.allowedComponents, "module" to page.moduleId, "regions" to page.allowedRegions,
                "required" to page.requiredComponents,
                "templates" to page.allowedTemplates,
                "actions" to registry.allActionIds().filter { registry.isActionAllowedOnPage(page.pageId, it) },
                "forceDark" to page.forceDark
            )
        }
        // 两个真实挂载点都调用 roundSupported；这里使用合成屏幕，绝不探测当前设备。
        val shapes = ScreenShape.values().filter {
            PlayerHudContract.roundSupported(ScreenProfile(it, 320, 320, 320, apiLevel = 34))
        }.map { it.name.lowercase(java.util.Locale.ROOT) }
        val surfaces = mutableMapOf(
            PlayerHudContract.TARGET to mapOf("page" to "player.main", "requires" to PlayerHudContract.CAPABILITY,
                "shapes" to shapes, "actions" to PlayerHudContract.actions),
            MenuSurfaceContract.TARGET to mapOf("page" to "menu.main", "requires" to MenuSurfaceContract.CAPABILITY,
                "shapes" to shapes, "actions" to emptyList<String>())
        )
        // The multi-scene renderer accepts rectangular and square screens as well. The locked
        // scene is display-only: never list a host playback action there, including unlock.
        for (scene in PlayerControlScene.values()) {
            surfaces[scene.target] = mapOf("page" to "player.main", "requires" to PlayerControlScene.CAPABILITY,
                "shapes" to listOf("round", "square", "rect"), "actions" to
                    if (scene == PlayerControlScene.LOCKED) emptySet() else PlayerHudContract.actions + PlayerControlScene.extraActions)
        }
        val synthetic = mutableSetOf<String>()
        val fixtures = listOf(
            Triple("native.frame.", "page.native_frame_v1", listOf("header", "body")),
            Triple("list.surface.", "list.surface_v1", listOf("header", "tools", "body", "footer"))
        )
        for ((prefix, capability, slots) in fixtures) {
            if (capability !in ThemeValidator.KNOWN_HOST_CAPABILITIES) continue
            // 一个没有专用校验器的宽松宿主可能忽略挂载点并接受任意结构，不能据此宣称支持。
            if (accepts(prefix + "org.example.unregistered", capability, slots)) continue
            for (page in pages.keys + "ext.example.catalog") {
                if (!accepts(prefix + page, capability, slots)) continue
                if (page == "ext.example.catalog") synthetic.add(page)
                surfaces[prefix + page] = mapOf("page" to page, "requires" to capability,
                    "shapes" to listOf("round", "square", "rect"), "actions" to emptyList<String>())
            }
        }
        return json(mapOf(
            "inventoryVersion" to 1, "themeSchema" to ThemeValidator.SUPPORTED_SCHEMA_VERSION,
            "capabilities" to ThemeValidator.KNOWN_HOST_CAPABILITIES,
            "hostGlyphs" to ThemeHostGlyphs.resources.keys, "nativeModules" to mapOf(NativeThemeModules.PLAYER to "player", NativeThemeModules.MENU to "menu",
                NativeThemeModules.QUICK_PANEL to "quickPanel", NativeThemeModules.MESSAGE to "message")
                .mapValues { (_, role) -> mapOf("field" to NativeThemeModules.FIELD, "role" to role) },
            "pages" to pages, "nodes" to ThemeLayoutParser.ALLOWED_NODE_TYPES, "actions" to ThemeLayoutParser.ALLOWED_ACTIONS,
            "surfaces" to surfaces, "syntheticPages" to synthetic
        )) + "\n"
    }

    @JvmStatic fun main(args: Array<String>) { print(render()) }
}

class AuthorPreviewInventoryTest {
    @Test fun exportedPublicContractMatchesPackagedSnapshot() {
        val actual = AuthorPreviewInventory.render()
        if (System.getenv("REBILI_EXPORT_PREVIEW_INVENTORY") == "1") {
            File("build/outputs/theme-preview/host-inventory.json").apply {
                parentFile.mkdirs(); writeText(actual)
            }
        }
        val expected = requireNotNull(javaClass.getResourceAsStream("/theme-preview/host-inventory.json"))
            .bufferedReader().use { it.readText() }
        assertEquals("公开契约变更时，请重导出并同步到独立 SDK", expected, actual)
    }
}
