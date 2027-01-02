package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.DownloadActivity
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.api.HistoryApi
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.CollectionResumeStore
import com.RobinNotBad.BiliClient.player.DashPreloadManager
import com.RobinNotBad.BiliClient.player.DashRequest
import com.RobinNotBad.BiliClient.player.VodRequest
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.AccountStateStore
import com.RobinNotBad.BiliClient.util.BangumiExitJump
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetworkPlaybackQuality
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.json.JSONException
import java.io.IOException

class JumpToPlayerActivity : BaseActivity() {
    private var title: String? = null
    private lateinit var textView: TextView

    private var playerData: PlayerData? = null

    private var download: Int = 0

    private val launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { o ->
        // 播放器一返回就立刻关掉等待页，不再让"上报进度"这个网络请求把关闭动作挡住。
        // 旧实现是「先上报、再 finish」且整体包在 if (RESULT_OK) 里，结果是：
        //  · 上报慢时页面要挂着等网络；
        //  · 外部播放器（MTV/Alang）不 setResult、或设置里没选播放器时跳的「播放器选择页」
        //    返回 RESULT_CANCELED —— 这两种情况连 finish() 都不会执行，页面永远出不去。
        val resultIntent = o.data
        val isOk = o.resultCode == RESULT_OK && resultIntent != null
        val fallbackProgress = playerData?.progress ?: 0
        val fallbackCid = playerData?.cid ?: 0L
        // 外部播放器（MTV/Alang）不会回传 RESULT_OK，这时用进入播放前已加载的续播进度兜底：
        // 旧实现一律取 0，导致外部播放器场景下进度整个丢失（普通视频被详情页那次上报掩盖了问题，番剧就彻底没了）
        val progress = if (isOk) resultIntent!!.getIntExtra("progress", fallbackProgress) else fallbackProgress
        // 播放器内可能切换过分P：最终观看的 cid 以播放器回传为准，不能沿用进入时的旧 cid，
        // 否则会拿新P的进度去覆盖旧P的记录，把正确的续播位置冲掉
        val finalCid = if (isOk && resultIntent!!.hasExtra("cid")) {
            resultIntent.getLongExtra("cid", fallbackCid)
        } else fallbackCid
        val data = playerData
        // 内置播放器退出时已经自己上报过一次（并在结果里回传 progressReported=true），
        // 这里再报一遍就是同一个进度写两次，所以直接跳过；外部播放器不会回传该标记，照旧由本页兜底上报
        val reportedByPlayer = isOk && resultIntent!!.getBooleanExtra("progressReported", false)
        finish()
        if (!reportedByPlayer) reportProgressAsync(data, progress, finalCid)
        openBangumiDetailAfterPlay(data, progress)
    }

    /**
     * 后台异步上报观看进度，不阻塞页面关闭。
     * 本页此时已经 finish，这里只碰 [PlayerData] 与全局 Context，不再引用任何已销毁的 View。
     *
     * @param cid 最终观看的分P cid，由播放器回传而不是进入时的旧值
     */
    private fun reportProgressAsync(data: PlayerData?, progressMs: Int, cid: Long) {
        if (data == null || data.mid == 0L || data.aid == 0L) return
        // progress<=0 的上报零信息量且有害：服务端会把观看记录覆盖成"0 进度"，
        // 续播位置因此失效。旧实现只在 progressMs<=0 时早退，播了不到 1 秒（如 500ms）
        // 会被截成 0 秒发出去，这里改成按秒判断。
        val progressSec = (progressMs / 1000).toLong()
        if (progressSec <= 0) return
        CenterThreadPool.run {
            try {
                // 番剧必须走专用心跳接口：x/v2/history/report 只有 aid/cid 两个维度，
                // 拿它上报番剧不会被记成番剧记录（观看历史里不出现，续播位置也拿不到）。
                // 缺 seasonId 时不冒险走心跳（sid=0 会被服务端判参数错误 -400），退回投稿视频的上报方式。
                if (data.epid != 0L && data.seasonId != 0L) {
                    HistoryApi.reportHistoryPgc(data.aid, cid, data.epid, data.seasonId, data.seasonType, progressSec)
                } else {
                    HistoryApi.reportHistory(data.aid, cid, progressSec)
                }
            } catch (e: Exception) {
                MsgUtil.err(UiText.of("进度上报："), e)
            }
        }
    }

    /**
     * 历史卡片点番剧：照旧直接播放，退出播放器后跳到该番剧的详情页（反馈 #516）。
     *
     * 只有那一条来路会带 [EXTRA_OPEN_BANGUMI_DETAIL]；详情页里点播放不带，退出照旧回详情页。
     * 本页此时已经 finish，详情页直接压在历史页上面，按返回键回到历史页。
     * 放在兜底上报之后调用，不影响 [reportProgressAsync]。
     */
    private fun openBangumiDetailAfterPlay(data: PlayerData?, progressMs: Int) {
        if (data == null) return
        val mediaId = intent.getLongExtra(EXTRA_BANGUMI_MEDIA_ID, 0L)
        if (!BangumiExitJump.shouldOpenDetail(
                intent.getBooleanExtra(EXTRA_OPEN_BANGUMI_DETAIL, false), data.epid, mediaId
            )
        ) return
        val detail = Intent(this, VideoInfoActivity::class.java)
        detail.putExtra("aid", mediaId)
        detail.putExtra("type", "media")
        detail.putExtra("epid", data.epid)
        // 键名带 _sec 后缀，理由同 VideoCardHolder：播放器读的 "progress" 单位是毫秒，别混
        detail.putExtra("progress_sec", progressMs / 1000)
        startActivity(detail)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_player_jump)

        textView = findViewById(R.id.text_title)

        val intent = intent
        Log.e("debug-哔哩终端-跳转页", "已接收数据")

        playerData = intent.getParcelableExtra("data")

        // 本页在 Manifest 里是 exported="true"，脏 Intent 完全可能不带 data，
        // 旧实现直接 playerData!!.title 会 NPE 崩溃。缺数据时只提示并允许点击退出，不再往下走。
        val data = playerData
        if (data == null) {
            setClickExit(UiText.of("视频信息缺失，无法播放\n（点击返回）"))
            return
        }

        title = data.title

        download = intent.getIntExtra("download", 0)

        // 起播清晰度：Intent 显式指定的优先；否则按「当前网络类型 + 默认清晰度」决定
        // （Wi-Fi / 移动数据可分别设置，判定统一在 NetworkPlaybackQuality）
        data.qn = if (data.qn != -1) data.qn else NetworkPlaybackQuality.defaultQn(this)
        // 下载不受清晰度权限影响（可用性由服务端决定）；播放要把请求档位夹到账号权限内，
        // 否则超权请求会被服务端降级，反而可能拿到比权限内最高档更低的流
        if (download == 0) data.qn = AccountStateStore.clampMediaQuality(data.qn)

        requestVideo()
    }

    @SuppressLint("SetTextI18n")
    private fun requestVideo() {
        CenterThreadPool.run {
            try {
                if (download == 0 && SharedPreferencesUtil.getString(SettingsKeys.PLAYER, "null") == "terminalPlayer") {
                    val data = playerData!!
                    // 合流负责进度和兜底，清单独立请求，播放页按相同请求接手。
                    DashPreloadManager.prepare(DashRequest.current(VodRequest.from(data)))
                    PlayerApi.getNativeVodForPlayback(data, true)
                } else if (playerData!!.isBangumi) PlayerApi.getBangumi(playerData!!)
                // 第三个参数：只有真正起播（download == 0）才按「本次请求的 cid」补续播进度兜底
                // （多P 投稿反馈 #517）；下载取流、详情页预取、播放器内切 P 都不传，不新增请求。
                else PlayerApi.getVideo(playerData!!, download != 0, download == 0)

                // 「继续播放」入口带来的本地会话进度必须在取流之后补回：getVideo/getBangumi 会
                // 用服务端 last_play_time 覆盖 playerData.progress（匿名态或没有观看记录时直接
                // 变 0），覆盖后播放器拿到的续播位置就是 0，表现为"续播没生效"。
                // 只有明确带了该 extra 的入口才生效，其它入口行为不变。
                val resumeMs = intent.getIntExtra(EXTRA_RESUME_PROGRESS_MS, 0)
                if (resumeMs > 0) playerData!!.progress = resumeMs

                Logu.d("history", playerData!!.progress.toString())
                jump()
            } catch (e: PlayerApi.NoPlayUrlException) {
                // 取流被拒：原因已经由 PlayerApi.describePlayUrlFailure 翻成中文（大会员专享 / 地区限制 /
                // 需要登录…）。旧实现把它拼在一串"清除应用数据也许可以解决"后面，用户照着做全是无用功，
                // 真正的信息（比如"大会员专享"）反而被埋掉了。
                val loggedIn = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) != 0L
                val hint = if (loggedIn) getString(R.string.player_port_fetch_retry_hint)
                else getString(R.string.player_port_fetch_login_hint)
                setClickExit((e.message ?: getString(R.string.player_port_fetch_no_url)) + "\n\n" + hint)
                e.printStackTrace()
            } catch (e: IOException) {
                setClickExit(UiText.of("网络错误！\n请检查你的网络连接是否正常"))
            } catch (e: JSONException) {
                // 接口通了、但响应里解析不出播放地址：这不是用户能修的问题，别引导去清应用数据
                setClickExit(getString(R.string.player_port_fetch_broken) + "\n" + (e.message ?: ""))
                e.printStackTrace()
            } catch (e: ActivityNotFoundException) {
                setClickExit(UiText.of("跳转失败！\n请安装对应的播放器\n或在设置中选择正确的播放器\n或将哔哩终端和播放器同时更新到最新版本"))
                e.printStackTrace()
            }
        }
    }

    private fun jump() {
        if (isDestroyed) return
        if (download == 0) {
            val data = playerData!!
            val intent = PlayerApi.jumpToPlayer(data)
            // PlayerApi.jumpToPlayer 只把 url/aid/cid/mid/progress 这些放进了 Intent，没有番剧维度
            // （见 api/PlayerApi.java:426-451）。内置播放器的进度上报要靠 epid/seasonId/seasonType
            // 才能走对番剧心跳接口，缺了这三个 extra 会退化成投稿上报，观看记录与续播进度都不会更新。
            // 外部播放器与「播放器选择页」会忽略多余的 extra，所以在这里统一补上，不改 PlayerApi。
            intent.putExtra("epid", data.epid)
            intent.putExtra("seasonId", data.seasonId)
            intent.putExtra("seasonType", data.seasonType)
            launcher.launch(intent)
            // 合集续看：「上次看到这个合集的哪一集」原先只在详情页按播放时写，从分页 /
            // 收藏夹 / 其它入口起播就漏记。记在**真正交给播放器之后**，避免只取到流、
            // 用户秒退也把记录挪到这一集；拿不到 ugc_season.id 的合集由 save 内部写降级槽。
            data.enterableInfo?.collection?.let {
                CollectionResumeStore.save(it.id.toLong(), data.aid)
            }
            setClickExit(UiText.of("等待退出播放后上报进度\n（点击跳过）"))
        } else {
            val intent = Intent()
            intent.setClass(this, DownloadActivity::class.java)
            intent.putExtra("type", download)
            intent.putExtra("link", playerData!!.videoUrl)
            intent.putExtra("danmaku", playerData!!.danmakuUrl)
            intent.putExtra("title", title)
            intent.putExtra("cover", getIntent().getStringExtra("cover"))
            if (download == 2)
                intent.putExtra("parent_title", getIntent().getStringExtra("parent_title"))
            startActivity(intent)
            finish()
        }
    }

    override fun onBackPressed() {
        finish()
    }

    private fun setClickExit(reason: String) {
        runOnUiThread {
            textView.text = reason
            textView.setOnClickListener { finish() }
        }
    }

    companion object {
        /** 本地会话续播进度（毫秒）：只有「继续播放」入口会带，见 PlayerApi.buildResumeIntent。 */
        const val EXTRA_RESUME_PROGRESS_MS = "resume_progress_ms"
        /** 历史卡片的番剧起播时带：退出播放器后跳到该番剧的详情页（反馈 #516）。 */
        const val EXTRA_OPEN_BANGUMI_DETAIL = "open_bangumi_detail"
        /** 上面那条来路要跳的详情页入口（番剧 media_id）。 */
        const val EXTRA_BANGUMI_MEDIA_ID = "bangumi_media_id"
    }
}
