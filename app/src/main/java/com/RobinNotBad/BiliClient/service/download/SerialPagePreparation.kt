package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.model.DownloadSection

/** 尚未生成计划的任务只在列表展示，不交给调度器。进程退出不会留下无法恢复的占位行。 */
internal object SerialPagePreparation {
    private var nextId = -1L
    private val rows = LinkedHashMap<Long, DownloadSection>()

    @Synchronized
    fun begin(aid: Long, title: String, cover: String, label: String): Long? {
        if (contains(aid)) return null
        val token = --nextId
        rows[token] = DownloadSection().apply {
            id = token
            this.aid = aid
            this.title = title
            name_short = title
            url_cover = cover
            state = "preparing"
            downloadState = label
        }
        return token
    }

    @Synchronized
    fun contains(aid: Long) = rows.values.any { it.aid == aid }

    @Synchronized
    fun active(token: Long) = rows.containsKey(token)

    @Synchronized
    fun remove(token: Long) = rows.remove(token) != null

    /** 取消与提交互斥，旧任务的回调也不能提交后来同一稿件的新计划。 */
    @Synchronized
    fun <T> submit(token: Long, action: () -> T): T {
        check(active(token))
        return action().also { remove(token) }
    }

    @Synchronized
    fun appendTo(list: ArrayList<DownloadSection>) {
        for (row in rows.values) {
            if (list.none { it.aid == row.aid && it.partCount > 0 }) list.add(row)
        }
    }
}
