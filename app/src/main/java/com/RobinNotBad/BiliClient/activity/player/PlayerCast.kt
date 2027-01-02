package com.RobinNotBad.BiliClient.activity.player

import android.content.Intent
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.CastApi
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * 投屏入口：向比翼（tv playurl）取一条完整流地址，再打开 [CastActivity] 让用户选设备。
 *
 * 参照 PiliPlus `VideoController.onCast`：投稿视频按 aid 取流（playurl_type=1），
 * 番剧按 epid 取流（playurl_type=2）；取不到 durl 时提示「不支持投屏」。
 * 清晰度优先用播放页当前值，避免电视端画质与本地差太多。
 */
internal fun PlayerActivity.startCastCurrentVideo() {
    if (castPreparing) return
    val isPgc = isPgcPlayback() && epid > 0L
    val objectId = if (isPgc) epid else aid
    if (!isOnlineVideo || isLiveMode || cid <= 0L || objectId <= 0L) {
        MsgUtil.showMsg(getString(R.string.player_action_unavailable))
        return
    }
    castPreparing = true
    MsgUtil.showMsg(getString(R.string.player_cast_fetching))

    val targetCid = cid
    val playurlType = if (isPgc) CastApi.PLAYURL_TYPE_PGC else CastApi.PLAYURL_TYPE_UGC
    val qn = if (currentQuality > 0) currentQuality else startupDefaultQn()
    val title = (videoTitle ?: playerTitleRaw).orEmpty()

    CenterThreadPool.run {
        try {
            val url = CastApi.fetchCastUrl(targetCid, objectId, playurlType, qn)
            runOnUiThread {
                castPreparing = false
                if (destroyed) return@runOnUiThread
                if (url.isNullOrEmpty()) {
                    MsgUtil.showMsg(getString(R.string.player_cast_unsupported))
                    return@runOnUiThread
                }
                startActivity(
                    Intent(this, CastActivity::class.java)
                        .putExtra(CastActivity.EXTRA_URL, url)
                        .putExtra(CastActivity.EXTRA_TITLE, title)
                )
            }
        } catch (e: Exception) {
            Logu.w("Cast", "获取投屏地址失败: ${e.message}")
            runOnUiThread {
                castPreparing = false
                if (destroyed) return@runOnUiThread
                MsgUtil.showMsg(
                    getString(
                        R.string.player_cast_failed,
                        e.message ?: getString(R.string.player_cast_failed_unknown)
                    )
                )
            }
        }
    }
}
