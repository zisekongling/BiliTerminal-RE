package com.RobinNotBad.BiliClient.activity.video

/** 短视频详情子页的提交判据；保持零 Android 依赖，便于覆盖生命周期边界。 */
object ShortVideoDetailRenderPolicy {
    /** 仅新锚点且宿主尚未保存状态时才允许同步提交子 Fragment。 */
    fun shouldCommit(anchorAid: Long, renderedAid: Long, stateSaved: Boolean): Boolean =
        anchorAid > 0L && anchorAid != renderedAid && !stateSaved
}
