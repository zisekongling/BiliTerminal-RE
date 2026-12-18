package com.RobinNotBad.BiliClient.activity.dashboard

/** 只保留上次打开原生页面得到的计数，主页不扫描存储、不额外拉收藏；进程退出即丢。 */
object DashboardCounts {
    @Volatile private var downloads: Int? = null
    @Volatile private var folders: Pair<Long, Int>? = null
    fun sawDownloads(count: Int) { downloads = count.takeIf { it >= 0 } }
    fun sawFolders(owner: Long, count: Int) { folders = if (owner > 0 && count >= 0) owner to count else null }
    fun downloads(): Int? = downloads
    fun folders(owner: Long): Int? = folders?.takeIf { it.first == owner && owner > 0 }?.second
}

/** 显隐、可点与目的地由宿主判；点击时也要重新算，不信渲染时的网络/账号。 */
object DashboardPanels {
    enum class State { READY, EMPTY, GUEST, OFFLINE }
    fun state(panel: String, online: Boolean, owner: Long, sessionOwner: Long?, localSession: Boolean): State =
        when (panel) {
            "downloads" -> State.READY
            "favorites" -> when { owner <= 0 -> State.GUEST; !online -> State.OFFLINE; else -> State.READY }
            "continue" -> when { sessionOwner == null || owner != sessionOwner -> State.EMPTY
                !online && !localSession -> State.OFFLINE
                else -> State.READY }
            else -> State.EMPTY
        }
}
