package com.RobinNotBad.BiliClient.adapter

/** 编辑器和提交表单使用同一组三元组：评论区、主楼、直接回复对象。 */
internal data class ReplyComposerAddress(val oid: Long, val root: Long, val parent: Long)

/** 每个适配器持有自己的目标；切回同一集也不能复活旧行的点击。仅主线程使用。 */
internal class ReplyComposerRoute(private val oid: Long, private val threadRoot: Long) {
    private var active = oid > 0

    fun retire() { active = false }

    fun header(): ReplyComposerAddress? =
        if (active) ReplyComposerAddress(oid, threadRoot, threadRoot) else null

    fun row(detail: Boolean, rootRow: Boolean, clickedId: Long): ReplyComposerAddress? {
        if (!active) return null
        val root = if (detail) threadRoot else clickedId
        return ReplyComposerAddress(oid, root, if (detail && rootRow) threadRoot else clickedId)
    }
}
