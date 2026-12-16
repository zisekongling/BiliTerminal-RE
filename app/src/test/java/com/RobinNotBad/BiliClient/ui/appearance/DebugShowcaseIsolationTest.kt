package com.RobinNotBad.BiliClient.ui.appearance

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * P1 Debug 主题组件展示页的构建隔离守门测试：
 * 确认展示页源码、布局与清单声明均严格限定在 `src/debug/`，绝不泄漏到 Release 正式包。
 */
class DebugShowcaseIsolationTest {

    @Test
    fun mainManifestAndMainSources_doNotReferenceAppearanceShowcase() {
        val mainManifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse(
            "主清单不得注册 AppearanceShowcaseActivity，必须仅留在 src/debug/AndroidManifest.xml",
            mainManifest.contains("AppearanceShowcaseActivity")
        )
        val mainLayout = File("src/main/res/layout/activity_appearance_showcase.xml")
        assertFalse("展示页布局不得放在 src/main/res/layout/", mainLayout.exists())

        val leakedMainSources = File("src/main/java").walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .filter { it.readText().contains("AppearanceShowcaseActivity") }
            .map { it.path }
            .toList()
        assertTrue(
            "src/main/java 不得引用 Debug 专属展示页：$leakedMainSources",
            leakedMainSources.isEmpty()
        )
    }

    @Test
    fun debugManifest_declaresShowcaseWithDumpPermission() {
        val debugManifest = File("src/debug/AndroidManifest.xml").readText()
        assertTrue(
            "src/debug/AndroidManifest.xml 必须注册 AppearanceShowcaseActivity",
            debugManifest.contains(".debug.AppearanceShowcaseActivity")
        )
        val block = Regex("<activity[^>]*AppearanceShowcaseActivity[^>]*/>", RegexOption.DOT_MATCHES_ALL)
            .find(debugManifest)?.value
        assertTrue("未找到 AppearanceShowcaseActivity 声明块", block != null)
        assertTrue(
            "Debug 展示页必须声明 android.permission.DUMP 防止第三方应用拉起",
            block!!.contains("android:permission=\"android.permission.DUMP\"")
        )
    }
}
