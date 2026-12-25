package com.RobinNotBad.BiliClient.service.download

/** 纯分段批次只在结束时发一次汇总；混有普通下载时保留普通任务的原有提醒。 */
internal class GroupedDownloadNotices {
    private var sawGroup = false
    private var sawOrdinary = false
    private var success = 0
    private var lastTitle = ""
    private var sent = false

    @Synchronized fun reset() { sawGroup = false; sawOrdinary = false; success = 0; lastTitle = ""; sent = false }
    @Synchronized fun begin(group: Boolean) { if (group) sawGroup = true else sawOrdinary = true }
    @Synchronized fun complete(title: String) { success++; lastTitle = title }
    @Synchronized fun onlyGroups() = sawGroup && !sawOrdinary

    data class Result(val count: Int, val title: String, val failed: Int)
    /** 单一出口；暂停/删除不是成功，未完成任何项便不报“全部完成”。 */
    @Synchronized fun take(failures: Int): Result? {
        if (sent || !sawGroup) return null
        sent = true
        if (success == 0 && failures == 0) return null
        return Result(success, lastTitle, failures)
    }
}
