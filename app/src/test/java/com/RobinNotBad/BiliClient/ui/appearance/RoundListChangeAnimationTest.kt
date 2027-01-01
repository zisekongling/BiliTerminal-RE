package com.RobinNotBad.BiliClient.ui.appearance

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 反馈 #928：评论区点赞（`notifyItemChanged`）时圆屏列表叠出两条相同评论、整屏抽搐。
 *
 * 根因是 RecyclerView 默认 change 动画会为单条刷新另建 ViewHolder 做交叉淡入，
 * 而 `RoundListEffect` 会把同一位置上的旧/新两个 holder 当成两行写入缩放与透明度，
 * `closeGaps` 还会把幽灵行算进行距。这里钉死两处防线：
 * 1. 圆屏列表开启时，参与列表必须关闭 change 动画；
 * 2. `ReplyAdapter` 无论圆屏列表开不开，都不允许评论条目做 change 交叉淡入。
 *
 * 路径约定同 `ConventionGuardTest`：Gradle 单测工作目录是 `app/`。
 */
class RoundListChangeAnimationTest {

    private fun source(path: String): String {
        val file = File("src/main/java/com/RobinNotBad/BiliClient/$path")
        assertTrue("源文件不存在：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /** 注释里的说明文字不算实现，先抹掉再匹配。 */
    private fun stripComments(text: String): String =
        text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("//[^\n]*"), " ")

    @Test
    fun 圆屏列表开启时关闭参与列表的change动画() {
        val body = stripComments(source("ui/appearance/RoundListEffect.kt"))
        val assignment = Regex(
            """if\s*\(\s*listEffect\s*\)\s*\{\s*""" +
                """\(\s*view\.itemAnimator\s+as\?\s+SimpleItemAnimator\s*\)\s*\?\.""" +
                """supportsChangeAnimations\s*=\s*false\s*\}"""
        )
        assertTrue(
            "RoundListEffect.classify 必须在 listEffect 为 true 时关闭 RecyclerView 的 supportsChangeAnimations",
            assignment.containsMatchIn(body)
        )
    }

    @Test
    fun 评论适配器关闭change动画() {
        val body = stripComments(source("adapter/ReplyAdapter.kt"))
        val override = Regex(
            """override\s+fun\s+onAttachedToRecyclerView\s*\(\s*recyclerView\s*:\s*RecyclerView\s*\)"""
        )
        assertTrue("ReplyAdapter 必须重写 onAttachedToRecyclerView", override.containsMatchIn(body))
        val assignment = Regex(
            """\(\s*recyclerView\.itemAnimator\s+as\?\s+SimpleItemAnimator\s*\)\s*\?\.""" +
                """supportsChangeAnimations\s*=\s*false"""
        )
        assertTrue(
            "ReplyAdapter 必须在挂载列表时关闭 supportsChangeAnimations",
            assignment.containsMatchIn(body)
        )
    }
}
