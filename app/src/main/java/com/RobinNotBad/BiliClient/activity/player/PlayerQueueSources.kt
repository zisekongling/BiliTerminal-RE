package com.RobinNotBad.BiliClient.activity.player

import android.app.Activity
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.model.Collection
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu

/** 查询连播来源；Activity 仍决定回调是否过期、是否接管当前播放列表。 */
internal class PlayerQueueSources(private val activity: Activity) {
    var uploaderLoading = false
        private set
    var collectionLoading = false
        private set

    fun loadUploader(
        currentAid: Long,
        knownUploaderMid: Long,
        onStarted: () -> Unit,
        onResult: (authorMid: Long, cards: List<VideoCard>, ok: Boolean) -> Unit,
    ) {
        uploaderLoading = true
        onStarted()
        CenterThreadPool.run {
            // 作者必须来自当前视频（旧入口可能没传作者）；不能用登录账号顶替。
            val authorMid = if (knownUploaderMid > 0) knownUploaderMid else resolveUploaderMid(currentAid)
            val cards = ArrayList<VideoCard>()
            var ok = false
            if (authorMid > 0) {
                try {
                    // 0 = 还有下一页，1 = 没有更多，-1 = 出错；这里只要第一页，非空即成功。
                    ok = UserInfoApi.getUserVideos(authorMid, 1, "", cards) >= 0 && cards.isNotEmpty()
                } catch (e: Exception) {
                    Logu.e("连播队列", "UP 主投稿加载失败: " + e.message)
                }
            } else {
                Logu.e("连播队列", "作者 mid 未知（aid=$currentAid），无法拉 UP 主投稿")
            }
            activity.runOnUiThread {
                uploaderLoading = false
                onResult(authorMid, cards, ok)
            }
        }
    }

    fun loadCollection(
        queryAid: Long,
        failureLabel: String,
        onResult: (Collection?, List<Collection.PlaylistItem>) -> Unit,
    ) {
        collectionLoading = true
        CenterThreadPool.run {
            val videoInfo = try {
                VideoInfoApi.getVideoInfo(queryAid)
            } catch (e: Exception) {
                Logu.e("连播队列", "$failureLabel（aid=$queryAid）: " + e.message)
                null
            }
            val collection = videoInfo?.collection
            val items: List<Collection.PlaylistItem> =
                if (collection != null) Collection.toPlaylist(collection) else emptyList()
            activity.runOnUiThread {
                collectionLoading = false
                onResult(collection, items)
            }
        }
    }

    /** 此路径只在工作线程调用。 */
    private fun resolveUploaderMid(aidValue: Long): Long {
        if (aidValue <= 0) return 0
        return try {
            val upMid = VideoInfoApi.getVideoInfo(aidValue)?.uploaderMid() ?: 0L
            Logu.d("连播队列", "按 aid=$aidValue 现查作者 mid=$upMid")
            upMid
        } catch (e: Exception) {
            Logu.e("连播队列", "作者 mid 现查失败（aid=$aidValue）: " + e.message)
            0L
        }
    }
}
