package com.RobinNotBad.BiliClient.activity.video.info

/**
 * 视频摘要请求与自动定位的主线程判据。每个详情视图绑定独享一份；
 * 用户后续操作只取消定位，不取消已经发出的摘要请求。
 */
internal class VideoSummaryInteraction {
    class Reveal internal constructor(internal val generation: Long, internal val scrollY: Int)
    class Request internal constructor()

    private var generation = 0L
    private var pending: Request? = null
    private var pendingReveal: Reveal? = null

    fun newReveal(scrollY: Int): Reveal = Reveal(++generation, scrollY)

    fun beginRequest(scrollY: Int): Request? {
        // 加载中再点按钮是再次明确想看总结，更新定位意图即可，不重发网络请求。
        pendingReveal = newReveal(scrollY)
        if (pending != null) return null
        return Request().also { pending = it }
    }

    fun finishRequest(request: Request): Reveal? {
        if (pending !== request) return null
        pending = null
        return pendingReveal.also { pendingReveal = null }
    }

    fun onUserInteraction() {
        generation++
    }

    fun canReveal(reveal: Reveal, scrollY: Int): Boolean =
        reveal.generation == generation && reveal.scrollY == scrollY

    fun dispose() {
        pending = null
        pendingReveal = null
        onUserInteraction()
    }

    companion object {
        /**
         * 头部到摘要首行已经完整可见就不滚动。否则对齐头部，
         * 长总结只定位开头，后续正文留给用户自行滚动。
         * 坐标均为滚动容器的内容坐标，目标由容器自己夹到实际范围。
         */
        fun targetScrollY(
            currentY: Int, height: Int, paddingTop: Int, paddingBottom: Int,
            headerTop: Int, previewBottom: Int
        ): Int? {
            if (height <= paddingTop + paddingBottom || previewBottom <= headerTop) return null
            val top = currentY + paddingTop
            val bottom = currentY + height - paddingBottom
            if (headerTop >= top && previewBottom <= bottom) return null
            val target = (headerTop - paddingTop).coerceAtLeast(0)
            return target.takeUnless { it == currentY }
        }
    }
}
