package com.RobinNotBad.BiliClient.player

import android.content.Context
import android.content.Intent
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.util.LocalCacheScanner
import com.RobinNotBad.BiliClient.util.Logu
import java.io.File

/**
 * 把一条**本地/缓存**会话还原成播放器 Intent（反馈 #324）。
 *
 * ## 为什么不复用 JumpToPlayerActivity
 *
 * 那个中转页只认 aid / cid / epid，进去就按 aid 走 getVideo / getBangumi 网络取流，
 * 本地文件没有 aid 可用，走进去必然播不到东西。所以本地会话在 [PlayerApi.buildResumeIntent]
 * 里直接分派到这里，一步构造出播放器 Intent。
 *
 * ## 为什么只存目录、不存条目表
 *
 * 缓存条目（分 P 列表、每页文件、仅音频标记）全都能由目录现场重建
 * （[LocalCacheScanner.readEntry] + [LocalPlaylistEntry.build]），而会话每 15 秒落盘一次，
 * 把几十条路径塞进 SharedPreferences 既慢又会在删缓存后指向不存在的东西。
 * 目录一删，这里返回 null，上层顺手把会话清掉 —— 入口自己消失，不留死链。
 *
 * ## 续播位置本来就在盘上
 *
 * 每个缓存目录的 .video_meta.json 里存着上次位置，播放器进本地视频时会自己读
 * （见 PlayerActivity 的 localMediaDir 段）。这里仍然显式写 data.progress：
 * 会话里的位置比 meta 更近（退出时最后一次落盘），显式传能少回退几秒。
 */
object LocalResumeSource {

    private const val TAG = "local-resume"

    /** 还原失败一律返回 null（目录没了 / 里面没有成品 / 还在下载中），由调用方决定怎么收拾。 */
    fun buildIntent(context: Context, session: PlaySession): Intent? {
        val dirPath = session.localMediaDir
        if (dirPath.isEmpty()) {
            Logu.d(TAG, "本地会话没有目录，跳过")
            return null
        }
        val dir = File(dirPath)
        // 外部根（别的分支的缓存目录）只读：扫描器拿这个参数决定「这一页能不能改盘面」
        // （转正合并临时文件会真的改名），它不做任何路径拼接，所以传目录自身就够
        val readOnlyMarker = if (session.localReadOnly) dir.absolutePath else null
        val video = LocalCacheScanner.readEntry(dir, readOnlyMarker)
        if (video == null) {
            Logu.i(TAG, "缓存目录已不可用，入口失效 dir=" + dirPath)
            return null
        }
        // 与缓存页起播走同一套归一逻辑：扁平文件表折叠成「页」，DASH 双文件配上音轨
        val entry = LocalPlaylistEntry.build(
            video.title, video.pageList, video.videoFileList, video.danmakuFileList, video.cover
        )
        val media = entry?.mediaAt(0)
        if (media == null) {
            Logu.i(TAG, "目录里没有可播文件，入口失效 dir=" + dirPath)
            return null
        }

        val data = PlayerData(PlayerData.TYPE_LOCAL)
        data.videoUrl = media.videoFile
        if (media.danmakuFile.isNotEmpty()) data.danmakuUrl = media.danmakuFile
        // 标题优先用会话里那个：它在播放器里已经带上了合集后缀等修饰，与用户上次看到的一致
        data.title = if (session.title.isNotEmpty()) session.title else video.title
        // progress 的单位是**毫秒**（见 buildTerminalPlayerIntent），除 1000 会变成从头播
        data.progress = session.positionMs.toInt()

        val intent = try {
            PlayerApi.jumpToPlayer(data)
        } catch (e: Exception) {
            Logu.e(TAG, "构造播放器 Intent 失败 dir=" + dirPath, e)
            return null
        }
        // DASH 未合并的缓存：主文件只有视频轨，声音在这条外部音轨里（与缓存页起播同一个 extra）
        if (media.audioFile.isNotEmpty()) {
            intent.putExtra("audio_track_url", media.audioFile)
        } else if (media.videoFile.endsWith("audio.m4a")) {
            // 仅音频缓存：不告诉播放器就会当视频页起一个黑屏窗口（反馈 #325 同一条链）
            intent.putExtra("audio_only", true)
        }
        if (session.localReadOnly) intent.putExtra("external_read_only", true)
        Logu.i(
            TAG, "本地会话已还原 dir=" + dirPath + " 文件=" + media.videoFile
                    + " 位置=" + session.positionMs + "ms 只读=" + session.localReadOnly
        )
        return intent
    }
}
