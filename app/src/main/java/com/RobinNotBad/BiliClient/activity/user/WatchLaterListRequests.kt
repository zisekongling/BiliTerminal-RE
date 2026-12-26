package com.RobinNotBad.BiliClient.activity.user

/** 主线程独占的稍后再看请求归属；筛选值相同不代表同一请求。 */
internal class WatchLaterListRequests {
    class Request(val viewed: Int)

    private var pending: Request? = null

    fun begin(viewed: Int): Request = Request(viewed).also { pending = it }

    /** 成功、失败均由当前请求唯一结算；重复或过期回调不影响新列表。 */
    fun finish(request: Request): Boolean {
        if (pending !== request) return false
        pending = null
        return true
    }

    /** 成功删除后撤销所有旧读请求；返回是否需要补发当前筛选档的请求。 */
    fun invalidate(): Boolean {
        val hadPending = pending != null
        pending = null
        return hadPending
    }
}
