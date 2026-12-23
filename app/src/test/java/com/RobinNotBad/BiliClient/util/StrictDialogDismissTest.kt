package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 严格 M3 弹窗关闭不延迟的回归守卫。
 *
 * 1. `themes_ui_style_strict.xml` 的 `alertDialogTheme` 必须挂上无退场动画的弹窗样式；
 * 2. `TerminalDialog.kt` 在 `onShowListener` 里对严格 M3 同步设置同一窗口动画样式；
 * 3. 已修正的 `singleChoice` 调用点必须先 `dismiss()` 再执行回调动作。
 */
class StrictDialogDismissTest {

    private fun appRoot(): File {
        val candidates = listOf(File("."), File("app"))
        return candidates.first { File(it, "src/main/res/values/themes_ui_style_strict.xml").isFile }
    }

    private fun loadStyles(file: File): Map<String, Map<String, String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val styles = doc.getElementsByTagName("style")
        val result = LinkedHashMap<String, Map<String, String>>()
        for (i in 0 until styles.length) {
            val style = styles.item(i) as Element
            val items = LinkedHashMap<String, String>()
            val nodes = style.getElementsByTagName("item")
            for (j in 0 until nodes.length) {
                val item = nodes.item(j) as Element
                items[item.getAttribute("name")] = item.textContent.trim()
            }
            result[style.getAttribute("name")] = items
        }
        return result
    }

    @Test
    fun strictThemeDisablesDialogExitAnimation() {
        val styles = loadStyles(File(appRoot(), "src/main/res/values/themes_ui_style_strict.xml"))

        val strictOverlay = styles["ThemeOverlay.ReBili.UiStyle.Strict"]
        assertNotNull("缺少 ThemeOverlay.ReBili.UiStyle.Strict", strictOverlay)
        assertEquals(
            "@style/ThemeOverlay.ReBili.UiStyle.Strict.Dialog",
            strictOverlay!!["alertDialogTheme"]
        )

        val dialogOverlay = styles["ThemeOverlay.ReBili.UiStyle.Strict.Dialog"]
        assertNotNull("缺少 ThemeOverlay.ReBili.UiStyle.Strict.Dialog", dialogOverlay)
        assertEquals(
            "@style/Animation.ReBili.Dialog.Strict",
            dialogOverlay!!["android:windowAnimationStyle"]
        )

        val animation = styles["Animation.ReBili.Dialog.Strict"]
        assertNotNull("缺少 Animation.ReBili.Dialog.Strict", animation)
        assertEquals("@null", animation!!["android:windowExitAnimation"])
    }

    @Test
    fun terminalDialogSetsStrictNoExitAnimationOnShow() {
        val source = File(appRoot(), "src/main/java/com/RobinNotBad/BiliClient/util/TerminalDialog.kt").readText()
        val onShowIndex = source.indexOf("dialog.setOnShowListener {")
        assertTrue("未找到 TerminalDialog 的 setOnShowListener", onShowIndex >= 0)
        val snippet = source.substring(onShowIndex, (onShowIndex + 400).coerceAtMost(source.length))
        assertTrue(
            "严格 M3 应在 onShowListener 中同步应用无退场动画样式",
            snippet.contains("if (strict)") &&
                snippet.contains("dialog.window?.setWindowAnimations(R.style.Animation_ReBili_Dialog_Strict)")
        )
    }

    @Test
    fun singleChoiceCallersDismissBeforeAction() {
        val checks = listOf(
            "src/main/java/com/RobinNotBad/BiliClient/activity/video/info/BangumiInfoFragment.kt" to
                Triple("TerminalDialog.singleChoice(", "dialog?.dismiss()", "positions.getOrNull(which)?.let { selectEpisode"),
            "src/main/java/com/RobinNotBad/BiliClient/ui/shortvideo/ShortVideoNewUi.kt" to
                Triple("TerminalDialog.singleChoice(root.context, UiText.of(\"播放速度\")", "sheet.dialog.dismiss()", "host.setSpeed("),
            "src/main/java/com/RobinNotBad/BiliClient/activity/search/SearchActivity.kt" to
                Triple("TerminalDialog.singleChoice(", "sheet.dialog.dismiss()", "fragment.selectSort("),
            "src/main/java/com/RobinNotBad/BiliClient/activity/FeedbackActivity.kt" to
                Triple("TerminalDialog.singleChoice(", "sheet.dialog.dismiss()", "category = TerminalApi.CATEGORIES"),
            "src/main/java/com/RobinNotBad/BiliClient/activity/player/AudioPlayerActivity.kt" to
                Triple("private fun showSleepTimerDialog()", "sheet.dialog.dismiss()", "AudioPlayerService.dispatchSetSleepTimer("),
            "src/main/java/com/RobinNotBad/BiliClient/activity/player/AudioPlayerActivity.kt" to
                Triple("private fun showSpeedDialog()", "sheet.dialog.dismiss()", "AudioPlayerService.dispatchSetSpeed("),
            "src/main/java/com/RobinNotBad/BiliClient/activity/player/AudioPlayerActivity.kt" to
                Triple("private fun showVolumeDialog()", "sheet.dialog.dismiss()", "AudioPlayerService.dispatchSetVolume(")
        )
        for ((path, spec) in checks) {
            val (anchor, dismissExpr, actionExpr) = spec
            val text = File(appRoot(), path).readText()
            val start = text.indexOf(anchor)
            assertTrue("$path 未找到锚点 $anchor", start >= 0)
            val window = text.substring(start, (start + 1800).coerceAtMost(text.length))
            val dismissPos = window.indexOf(dismissExpr)
            val actionPos = window.indexOf(actionExpr)
            assertTrue("$path 未找到 $dismissExpr", dismissPos >= 0)
            assertTrue("$path 未找到 $actionExpr", actionPos >= 0)
            assertTrue(
                "$path 应在执行动作前先调用 $dismissExpr",
                dismissPos < actionPos
            )
        }
    }
}
