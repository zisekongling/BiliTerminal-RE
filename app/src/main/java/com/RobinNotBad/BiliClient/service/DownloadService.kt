package com.RobinNotBad.BiliClient.service

import com.RobinNotBad.BiliClient.service.download.BatchQuality
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.activity.video.local.DownloadListActivity
import com.RobinNotBad.BiliClient.activity.video.local.LocalListActivity
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.service.DownloadBatchCoordinator.Batch
import com.RobinNotBad.BiliClient.service.DownloadBatchCoordinator.Finish
import com.RobinNotBad.BiliClient.service.DownloadBatchCoordinator.Result as BatchResult
import com.RobinNotBad.BiliClient.service.download.BangumiCacheSeason
import com.RobinNotBad.BiliClient.service.download.DownloadAttachments
import com.RobinNotBad.BiliClient.service.download.DownloadEngineFallbackPolicy
import com.RobinNotBad.BiliClient.service.download.DownloadEnqueueWork
import com.RobinNotBad.BiliClient.service.download.DownloadHttpSession
import com.RobinNotBad.BiliClient.service.download.DownloadFileArtifacts.safeReplaceTemp
import com.RobinNotBad.BiliClient.service.download.DownloadFileArtifacts.replaceDashPair
import com.RobinNotBad.BiliClient.service.download.DownloadFileArtifacts.cleanFailedResidue
import com.RobinNotBad.BiliClient.service.download.DownloadFileArtifacts.resetFile
import com.RobinNotBad.BiliClient.service.download.DownloadFileArtifacts.readResumeRecord
import com.RobinNotBad.BiliClient.service.download.DownloadFileArtifacts.writeResumeRecord
import com.RobinNotBad.BiliClient.service.download.DownloadFileArtifacts.clearResumeRecord
import com.RobinNotBad.BiliClient.service.download.DownloadNotifier
import com.RobinNotBad.BiliClient.service.download.DownloadPathResolver
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import com.RobinNotBad.BiliClient.service.download.DownloadProgressMath
import com.RobinNotBad.BiliClient.service.download.DownloadStreamTransfer
import com.RobinNotBad.BiliClient.service.download.DownloadAudioSelection
import com.RobinNotBad.BiliClient.service.download.DownloadHostHealth
import com.RobinNotBad.BiliClient.service.download.DownloadUrlCandidates
import com.RobinNotBad.BiliClient.service.download.DownloadSegmentMerger
import com.RobinNotBad.BiliClient.service.download.DownloadSegmentPlan
import com.RobinNotBad.BiliClient.service.download.DownloadProgressStore
import com.RobinNotBad.BiliClient.service.download.DownloadProgressInfo
import com.RobinNotBad.BiliClient.service.download.DownloadReconnectBudget
import com.RobinNotBad.BiliClient.service.download.DownloadReconnectPolicy
import com.RobinNotBad.BiliClient.service.download.DownloadReconnectSettings
import com.RobinNotBad.BiliClient.service.download.SerialPageRunner
import com.RobinNotBad.BiliClient.service.download.GroupedDownloadNotices
import com.RobinNotBad.BiliClient.service.download.SerialPageQueue
import com.RobinNotBad.BiliClient.service.download.DownloadRepository
import com.RobinNotBad.BiliClient.service.download.LegacyMediaDownload
import com.RobinNotBad.BiliClient.service.download.DownloadResumePolicy
import com.RobinNotBad.BiliClient.service.download.DownloadTraffic
import com.RobinNotBad.BiliClient.util.DownloadNotificationPolicy
import com.RobinNotBad.BiliClient.util.SerialTaskQueue
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.service.download.SegmentDownloadPolicy
import com.RobinNotBad.BiliClient.service.download.MultiPageCacheEntry
import com.RobinNotBad.BiliClient.model.Bangumi
import com.RobinNotBad.BiliClient.model.DownloadSection
import com.RobinNotBad.BiliClient.model.DownloadSegment
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.util.Aria2Util
import com.RobinNotBad.BiliClient.util.CacheMediaPolicy
import com.RobinNotBad.BiliClient.util.CacheChangeSignal
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.DownloadWakeLock
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MediaMerger
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import okhttp3.Response
import org.json.JSONException
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Timer

/** release 包里 Logu 是关死的（BuildConfig.DEBUG 编译期折叠），真正出事的现场只有这条 logcat 能看到。 */
private const val TAG = "DownloadService"

/**
 * 内部哨兵：分片线程没能在预算内退出，本次既不能重试也不能回退。
 *
 * 只在 [DownloadService.downFileOnce] 内部流转，绝不会交给上层当任务结果——
 * 上层看到的仍然是 [DownloadPathSpec.ERR_NETWORK]。
 */
private const val ERR_ABANDON = -5
private const val ERR_REJECTED = -9
private const val ERR_LIMITED = -10

/**
 * 一次单连接尝试的结果载体。
 *
 * 结果码只能说明「失败了」，重连还要知道**为什么**失败：HTTP 403 重发同一个请求只会再 403，
 * 而连接超时、流读到一半断开才值得重连。这个字段在拿到响应时写入，没拿到响应就保持 0。
 */
private class SingleAttemptOutcome {
    var httpStatus: Int = 0
}

/** 等待类操作的结果：等到了 / 等超时 / 被暂停 / 服务已停。 */
private enum class WaitOutcome { READY, TIMEOUT, PAUSED, STOPPED }

class DownloadService : Service() {

    companion object {
        // 合一 MP4/flv 下载的进度起点：附件（封面/字幕/弹幕）已经占掉前 20%，
        // 与原来单文件分支里 `downFile(..., 0.2f)` 的写法一致（反馈 #87/#90 的分段下载沿用同一口径）。
        private const val START_BYTES_BASE = 0.2f

        // 保留列表等调用方观察的进程快照。它不能判断旧实例是否仍允许运行，见 batchActive。
        @JvmStatic @Volatile var started: Boolean = false
        // 与 @Synchronized start() 共用 Companion 监视器；调度、异常清理、下一批恢复在后台按序执行。
        private val batches = DownloadBatchCoordinator(this) { started = it }
        private val batchQueue = SerialTaskQueue({ CenterThreadPool.run(it) }) {
            Log.e(TAG, "下载调度队列异常", it)
        }

        /**
         * 当前下载引擎档位（分片 → 单流 → 旧版），规则见 [DownloadEngineFallbackPolicy]。
         *
         * 分片失败一次就降到单流并记在本进程内，后面的文件不再先卡一轮 HEAD + 看门狗；
         * 降级之后仍然失败才落盘（[persistEngineLevel]），下次启动直接从该档位开始。
         * 用户在设置里改「下载引擎」的任一开关时清空（[resetEngineFallback]），
         * 另有 [DownloadEngineFallbackPolicy.PERSIST_TTL_MS] 过期兜底。
         *
         * null = 还没读过持久化记录。不能在这里直接初始化：companion 初始化早于
         * Application 的 onCreate，那时 SharedPreferences 可能还取不到。
         */
        @Volatile private var engineLevel: DownloadEngineFallbackPolicy.Engine? = null

        /** 当前档位；首次调用时从持久化记录还原（过期或脏记录一律按分片处理）。 */
        private fun currentEngineLevel(): DownloadEngineFallbackPolicy.Engine {
            val cached = engineLevel
            if (cached != null) return cached
            val restored = DownloadEngineFallbackPolicy.resolvePersisted(
                SharedPreferencesUtil.getString(DownloadEngineFallbackPolicy.PREF_ENGINE, ""),
                SharedPreferencesUtil.getLong(DownloadEngineFallbackPolicy.PREF_SAVED_AT, 0L),
                System.currentTimeMillis()
            )
            engineLevel = restored
            if (restored != DownloadEngineFallbackPolicy.Engine.SEGMENT) {
                Logu.i(TAG, "沿用上次的下载引擎档位：${DownloadEngineFallbackPolicy.name(restored)}")
            }
            return restored
        }

        /** 记下这一次降级；该落盘时连档位带时间戳一起写。 */
        private fun degradeEngine(failed: DownloadEngineFallbackPolicy.Engine,
                                  next: DownloadEngineFallbackPolicy.Engine) {
            engineLevel = next
            val persist = DownloadEngineFallbackPolicy.shouldPersistAfterFailure(failed)
            if (persist) persistEngineLevel(next)
            Logu.e(TAG, "下载引擎回退：${DownloadEngineFallbackPolicy.name(failed)} → " +
                "${DownloadEngineFallbackPolicy.name(next)}" +
                if (persist) "（已记录，下次启动仍从这一档开始）" else "（仅本次运行）")
        }

        private fun persistEngineLevel(engine: DownloadEngineFallbackPolicy.Engine) {
            try {
                SharedPreferencesUtil.putStringSync(DownloadEngineFallbackPolicy.PREF_ENGINE,
                    DownloadEngineFallbackPolicy.value(engine))
                SharedPreferencesUtil.putLongSync(DownloadEngineFallbackPolicy.PREF_SAVED_AT,
                    System.currentTimeMillis())
            } catch (e: Exception) {
                Logu.e(TAG, "记录下载引擎档位失败：${e.message}")
            }
        }

        /**
         * 清掉降级记录，回到分片。
         *
         * 用户在设置里改「启用高速下载模式 / 使用旧版下载器」，就是在说"重新试一次"；
         * 不把上次落盘的降级一起忘掉，就会出现"开关动了却没生效"这种最难解释的状态。
         */
        @JvmStatic
        fun resetEngineFallback() {
            engineLevel = DownloadEngineFallbackPolicy.Engine.SEGMENT
            try {
                SharedPreferencesUtil.putStringSync(DownloadEngineFallbackPolicy.PREF_ENGINE, "")
                SharedPreferencesUtil.putLongSync(DownloadEngineFallbackPolicy.PREF_SAVED_AT, 0L)
            } catch (e: Exception) {
                Logu.e(TAG, "清除下载引擎降级记录失败：${e.message}")
            }
        }

        @JvmStatic @Volatile var exitCode: Int = 0
        @JvmStatic @Volatile var percent: Float = -1f
        @JvmStatic @Volatile var state: String? = null
        @JvmStatic @Volatile var section: DownloadSection? = null
        // 速度不再是一个全局字符串：每条任务各自一份速度（DownloadProgressInfo.speedBps），
        // 总速度由 DownloadProgressStore.getTotalSpeedBps() 现算。
        // 这里只留"是否高速模式"的门面，Java/Kotlin 侧照旧写 DownloadService.isSpeedMode。
        // 刻意保持非 volatile：UI 线程直接读、下载线程直接写是既有数据竞争，加 volatile 属于行为变更。
        @JvmStatic
        var isSpeedMode: Boolean
            get() = DownloadProgressStore.isSpeedMode
            set(value) {
                DownloadProgressStore.isSpeedMode = value
            }

        // 用户指定优先下载的那一集（firstDown）已搬到 DownloadRepository，与 DB 查询放在一起

        // 本次下载批次的总体统计（总进度条、通知栏使用）
        @JvmStatic val batchStats = DownloadBatchStats()

        @JvmStatic var activeDownloadsCount: Int = 0
            private set

        // 被用户暂停的任务：key=section.id。暂停后该任务的下载循环会尽快退出，状态置为 paused，
        // 调度器（只取 state="none"）不会重新拾取；恢复时清除标志并置回 none。
        // 用带 getter 的 val 暴露（Java 侧是 getPausedMap() 静态方法）：调用方直接对返回的 map
        // add/remove（DownloadListActivity），必须仍是同一个 map 实例，不能在这里复制。
        @JvmStatic
        val pausedMap: java.util.concurrent.ConcurrentHashMap<Long, Boolean>
            get() = DownloadProgressStore.pausedMap

        // ---------- 以下为 DownloadProgressStore 的门面：实现全部搬到 service/download/ ----------

        @JvmStatic
        fun isPaused(id: Long): Boolean = DownloadProgressStore.isPaused(id)

        @JvmStatic
        fun pauseDownload(id: Long) = DownloadProgressStore.pauseDownload(id)

        /** 标记「这条任务已被删除」：让在跑的 worker 立刻退出且不记失败。见 [DownloadProgressStore.abandon]。 */
        @JvmStatic
        fun abandonDownload(id: Long) = DownloadProgressStore.abandon(id)

        @JvmStatic
        fun resumeDownload(id: Long) = DownloadProgressStore.resumeDownload(id)

        @JvmStatic
        fun getDownloadProgress(id: Long): DownloadProgressInfo? {
            return DownloadProgressStore.getDownloadProgress(id)
        }

        @JvmStatic
        fun getDownloadProgressMap(): java.util.concurrent.ConcurrentHashMap<Long, DownloadProgressInfo> {
            return DownloadProgressStore.getDownloadProgressMap()
        }

        @JvmStatic
        fun setDownloadProgress(id: Long, progress: Float, state: String) {
            DownloadProgressStore.setDownloadProgress(id, progress, state)
        }

        @JvmStatic
        fun setDownloadProgress(id: Long, progress: Float, state: String,
                                downloadedBytes: Long, totalBytes: Long) {
            DownloadProgressStore.setDownloadProgress(id, progress, state, downloadedBytes, totalBytes)
        }

        @JvmStatic
        fun removeDownloadProgress(id: Long) {
            DownloadProgressStore.removeDownloadProgress(id)
        }
        /** 只换状态文案，进度与字节数不动（阶段切换：视频→音频→合并） */
        @JvmStatic
        fun setDownloadState(id: Long, state: String) {
            DownloadProgressStore.setDownloadState(id, state)
        }

        /** 给一条任务建立字节预算（视频流 + 音频流的大小）；<=0 表示探测失败、走阶段权重兜底 */
        @JvmStatic
        fun beginSectionBytes(id: Long, budgetBytes: Long) {
            DownloadProgressStore.beginSectionBytes(id, budgetBytes)
        }

        /**
         * 上报当前文件已下字节数（进度与速度都由此推进，见 DownloadSectionBytes）。
         *
         * [fallbackState] 只在这条任务还没有进度记录时兜底：状态文案以 setDownloadState 写进去的为准，
         * 别再传全局 state，否则并行下载时会把别的任务的文案显示到这一行。
         */
        @JvmStatic
        fun reportFileProgress(id: Long, fallbackState: String, downloadedInFile: Long, fileTotal: Long,
                               baseProgress: Float, endProgress: Float, pseudoProgress: Float) {
            DownloadProgressStore.reportFileProgress(
                id, fallbackState, downloadedInFile, fileTotal, baseProgress, endProgress, pseudoProgress
            )
        }

        /** 一个文件下完了：把它实际的字节数并进该任务的累计量 */
        @JvmStatic
        fun finishFileProgress(id: Long, actualBytes: Long) {
            DownloadProgressStore.finishFileProgress(id, actualBytes)
        }

        /** 数据部分全部下完（只剩合并）：进度顶到 100% */
        @JvmStatic
        fun finishAllProgress(id: Long, state: String) {
            DownloadProgressStore.finishAllProgress(id, state)
        }

        /** 所有活跃任务的速度之和（字节/秒），0 表示暂时测不出来 */
        @JvmStatic
        fun getTotalSpeedBps(): Long = DownloadProgressStore.getTotalSpeedBps()

        /**
         * 根据当前数据库中的下载项与进度映射，计算本次批次的总体进度。
         */
        @JvmStatic
        fun computeOverallProgress(sections: List<DownloadSection>): Float {
            return DownloadProgressStore.computeOverallProgress(sections)
        }

        /** 当前仍在下载中的项目剩余字节数合计（用于预估剩余时间） */
        @JvmStatic
        fun getActiveRemainingBytes(sections: List<DownloadSection>): Long {
            return DownloadProgressStore.getActiveRemainingBytes(sections)
        }

        // 下载结果码（含"任务被暂停不算失败"）统一见 DownloadPathSpec

        // ---------- 以下为 DownloadRepository 的门面：DB 访问全部搬到 service/download/ ----------

        @JvmStatic
        fun getFirst(): DownloadSection? = DownloadRepository.getFirst()

        @JvmStatic
        fun getAll(): ArrayList<DownloadSection>? = DownloadRepository.getAll()

        @JvmStatic
        fun deleteSection(id: Long) {
            DownloadRepository.deleteSection(id)
            com.RobinNotBad.BiliClient.service.download.SmartCache.forget(id)
        }

        @JvmStatic
        fun clear() = DownloadRepository.clear()

        @JvmStatic
        fun setState(id: Long, state: String) = DownloadRepository.setState(id, state)

        @JvmStatic
        @JvmOverloads
        fun startDownload(title: String, aid: Long, cid: Long, cover: String, qn: Int, downloadType: String,
                          audioUrl: String, audioReference: String = audioUrl) =
            DownloadEnqueueWork.startDownload(title, aid, cid, cover, qn, downloadType, audioUrl, audioReference)

        @JvmStatic
        fun startDownload(parent: String, child: String, aid: Long, cid: Long, cover: String, qn: Int,
                          downloadType: String, audioUrl: String) =
            DownloadEnqueueWork.startDownload(parent, child, aid, cid, cover, qn, downloadType, audioUrl)

        /** 批量入队番剧缓存；去重、落盘与提示见 [DownloadEnqueueWork.startDownloadBangumi]。 */
        @JvmStatic
        fun startDownloadBangumi(qn: Int, seasons: List<BangumiCacheSeason>) =
            DownloadEnqueueWork.startDownloadBangumi(qn, seasons)

        /** 批量入队投稿分 P；目录、页序与纯音频规则见 [DownloadEnqueueWork.startDownloadMultiPage]。 */
        @JvmStatic
        fun startDownloadMultiPage(
            aid: Long,
            title: String,
            cover: String,
            qn: Int,
            pages: List<MultiPageCacheEntry>,
            pageNames: List<String>,
            audioOnly: Boolean,
            pageIds: List<Long>
        ) = DownloadEnqueueWork.startDownloadMultiPage(aid, title, cover, qn, pages, pageNames, audioOnly, pageIds)

        @JvmStatic
        @Synchronized
        fun start(first: Long) {
            // 合并请求时也记下唤醒：调度器可能刚查空，尚未来得及退出。
            if (!batches.requestStart()) {
                // 不重复启动，但要给出可感知的反馈，避免用户点了"继续下载"以为没生效
                MsgUtil.showMsg(BiliTerminal.context!!.getString(R.string.text_download_queue_running))
                return
            }
            Logu.d("start")
            DownloadRepository.setFirstDown(first)

            val context = BiliTerminal.context!!
            try {
                // 26.11.17（崩溃 #354 / #212 / #365）：优先走普通 startService，不再给这次启动
                // 记「5 秒内必须 startForeground」的义务——低配手表上主线程被占满时，
                // 服务还没轮到 onCreate 就超时崩进程。前台通知仍由 ensureForeground() 在
                // onStartCommand 开头挂上，行为不变。
                // 若被判定为后台启动（IllegalStateException：系统重建、通知栏“继续”等无可见界面
                // 的入口），退回 startForegroundService——那种情形下义务重新出现，同样由
                // onStartCommand 第一行的 ensureForeground() 立刻兑现。
                try {
                    context.startService(Intent(context, DownloadService::class.java))
                } catch (e: IllegalStateException) {
                    Logu.w("DownloadService.start", "startService 被拒（判成后台启动），退回 startForegroundService：" + (e.message ?: ""))
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                        context.startForegroundService(Intent(context, DownloadService::class.java))
                    else
                        throw e
                }
            } catch (e: Exception) {
                batches.startFailed()
                Logu.e("start", e.message ?: "启动下载服务失败")
                CenterThreadPool.runOnUiThread {
                    MsgUtil.showMsg(BiliTerminal.context!!.getString(R.string.text_download_service_start_failed))
                }
            }
        }

        /**
         * 扫一遍数据库里所有失败任务，收拾它们的目录残留（反馈 #136）。
         *
         * 失败收尾现在会当场清残留，但**升级前就已经失败**的任务还留着 `.DOWNLOADING`：视频详情页的
         * 下载入口只看「任务目录在不在」，看到就只弹一句「已在下载队列」（26.12.10 起长按下载按钮
         * 只清状态与任务行、不删文件），于是同一个视频点多少次都进不了下载流程。
         * 进下载列表时扫一遍，让这些老任务重新可下。
         */
        @JvmStatic
        fun cleanupFailedResidues() {
            val all = DownloadRepository.getAll() ?: return
            for (section in all) {
                if (section.state != "error") continue
                cleanFailedResidue(section.getPath())
            }
        }
    }

    val NOTIFICATION_CHANNEL_ID = DownloadNotificationPolicy.CHANNEL_ID
    /** 失败提醒的独立通道（反馈 #468）：与上面那条静音通道分开，这条带提示音与振动。 */
    val NOTIFICATION_CHANNEL_ID_FAIL = "biliterminal_download_fail"
    val FOREGROUND_ID = 1027
    lateinit var statusBuilder: NotificationCompat.Builder
    lateinit var completionBuilder: NotificationCompat.Builder
    lateinit var notifyManager: NotificationManager

    /** 通知逻辑统一见 service/download/DownloadNotifier.kt。
     *  这里只放"持有者"：notifier 是 Service 的实例字段，随 Service 一起创建与回收。
     *  绝不能塞进 companion——object 会跨批次抓住第一个 Service 的 Context 与 Timer。
     *  上面几个 Builder / Manager / Timer 之所以还声明在这里，就是为了让状态只有一处。 */
    private lateinit var notifier: DownloadNotifier
    @Volatile private var currentBatch: Batch? = null
    // 服务被销毁后即使新实例已把全局 started 置回 true，旧调度器和传输线程也只能退出。
    private val batchActive: Boolean get() = currentBatch != null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var foregrounded = false
    private var notificationVisibleApplied = true
    private val notificationPrefListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == DownloadNotificationPolicy.KEY) {
                mainHandler.post { applyDownloadNotificationPreference() }
            }
        }
    private val groupedNotices = GroupedDownloadNotices()
    private val httpSession = DownloadHttpSession()
    private var splitLimit = 1

    private fun awaitCooldown(id: Long): Int {
        while (true) {
            if (!batchActive) return DownloadPathSpec.ERR_UNKNOWN
            if (isPaused(id)) return DownloadPathSpec.ERR_PAUSED
            val delay = httpSession.traffic.remainingMs()
            if (delay == 0L) return DownloadPathSpec.NORMAL
            if (id > 0) setDownloadState(id, getString(R.string.text_download_cooling))
            when (sleepBeforeReconnect(id, delay)) {
                WaitOutcome.PAUSED -> return DownloadPathSpec.ERR_PAUSED
                WaitOutcome.STOPPED -> return DownloadPathSpec.ERR_UNKNOWN
                else -> restoreDownloadingState(id)
            }
        }
    }

    private var exitMessage: String? = null

    private var toastTimer: Timer? = null

    // 由 DownloadNotifier 读写（进度通知的幂等守卫），故不再是 private
    internal var notifyTimer: Timer? = null

    /**
     * 每个任务这次失败的**可读原因**（反馈 #87/#90：「下载出错」旁边要写清为什么）。
     *
     * 为什么按 id 存而不是一个字段：并行下载（[parallelDownload]）时多个任务在同一个 Service
     * 实例里同时跑，单个 `lastFailReason` 会让 A 的失败原因被 B 覆盖。由
     * [processDownloadSection] 的失败点写入，[runDownloadSection] 落库后取走并移除。
     */
    private val failReasons: java.util.concurrent.ConcurrentHashMap<Long, String> =
        java.util.concurrent.ConcurrentHashMap()

    /**
     * 每条任务一份重连预算（26.12.10）：整条任务最多重连 [DownloadReconnectBudget.MAX_RECONNECTS] 次、
     * 断网等待合计最多一分钟，候选线路 / 引擎档 / 分段 / 视频流 / 音频流 / 附件**共享**这一份。
     *
     * 由 [runDownloadSection] 在开跑前创建、跑完移除。带 sectionId 的下载在
     * [downFileSpeedSingle] 里按 id 取；附件（sectionId <= 0）由调用方显式传进去。
     */
    private val reconnectBudgets: java.util.concurrent.ConcurrentHashMap<Long, DownloadReconnectBudget> =
        java.util.concurrent.ConcurrentHashMap()

    /** 记下这次失败的原因（同时打日志），列表里会直接显示它。 */
    private fun recordFailReason(sectionId: Long, reason: String) {
        if (sectionId <= 0) return
        failReasons[sectionId] = reason
        Logu.e("DownloadService", "任务 $sectionId 失败：$reason")
    }

    /** 取走这个任务的失败原因（取一次就没了，避免下次失败还显示旧原因）。 */
    private fun takeFailReason(sectionId: Long): String =
        failReasons.remove(sectionId) ?: getString(R.string.text_download_failed_unknown)

    /** 把异常压成一行可读原因：类名 + message（Error 常常没有 message，只留类名）。 */
    private fun describeThrowable(t: Throwable): String {
        val name = t.javaClass.name
        val message = t.message
        return if (message.isNullOrBlank()) name else "$name: $message"
    }

    /**
     * 把任务当场标成失败并落库原因。
     *
     * 给 [parallelDownload] 的兜底用：那一层只负责「这个任务完了」，不写数据库；
     * 一旦异常越过 [runDownloadSection]（Error 就会），任务会永远留在「下载中 0.0%」。
     */
    private fun failSection(sectionId: Long, t: Throwable) {
        try {
            DownloadProgressStore.retireSection(sectionId, false)
            removeDownloadProgress(sectionId)
            DownloadRepository.setState(sectionId, "error")
            com.RobinNotBad.BiliClient.service.download.SmartCache.forget(sectionId)
            DownloadRepository.setFailReason(sectionId, describeThrowable(t))
        } catch (e: Throwable) {
            Log.e(TAG, "标记任务 $sectionId 失败时又出错", e)
        }
    }

    override fun onCreate() {
        super.onCreate()

        Logu.d("onCreate")

        notifier = DownloadNotifier(this)
        notifier.init()
        SharedPreferencesUtil.getSharedPreferences()
            ?.registerOnSharedPreferenceChangeListener(notificationPrefListener)
    }

    override fun onBind(intent: Intent): IBinder? {
        return null
    }

    @SuppressLint("MutatingSharedPrefs")
    override fun onStartCommand(serviceIntent: Intent?, flags: Int, startId: Int): Int {
        Logu.d("onStartCommand")
        // 正常启动、重复投递和 START_STICKY 重建都先兑现前台义务。重复投递只更新启动号，
        // 不再跑一次 recoverStuckSections()，避免把正在下载的文件交给第二个写者（审计 S6）。
        ensureForeground()
        val batch = batches.begin(startId) ?: return START_STICKY
        currentBatch = batch
        groupedNotices.reset()
        exitMessage = null
        notifier.startNotifyProgress()
        runBatch(batch, recover = true, isStickyRestart = serviceIntent == null)
        return START_STICKY
    }

    private fun runBatch(batch: Batch, recover: Boolean, isStickyRestart: Boolean = false) {
        batchQueue.execute {
            if (currentBatch !== batch) return@execute
            // 反馈 #91：这一整段代码才是真在下载的。屏幕熄灭后 CPU 会休眠，网络 read() 被挂起、
            // 下载原地停住，所以真正进下载分支前拿一把「下载期间不休眠」锁（只保 CPU，不亮屏）。
            // 只在别的下载入口也没持锁时才真正申请；批次结束在 finally 里放掉，空闲时不持有。
            var wakeLockHeld = false
            var result = BatchResult.FAILED
            try {
                // 服务可能不与入口 Activity 同批被拉起（START_STICKY 恢复、下载页"继续"、批量重试），
                // 而「降级到应用专属目录」是进程级标记：新进程里它是空的。这里先解析一次根目录，
                // 保证恢复的任务与新任务看到同一个可写目录（写不进去时 resolve 会降级并提示）。
                if (recover) {
                    exitCode = DownloadPathSpec.ERR_UNKNOWN
                    batchStats.reset()
                    DownloadProgressStore.resetBatchState()
                    activeDownloadsCount = 0
                    FileUtil.resolveVideoDownloadDir(BiliTerminal.context)
                    recoverStuckSections()
                }

                // START_STICKY 重启的续跑决策（修复前 null Intent 直接 return，队列永远不会续跑）。
                // recoverStuckSections() 已把新进程里遗留的 "downloading" 重置为 "none"，
                // 所以这里统计到的就是全部可恢复任务；paused/error 不算（见 DownloadServiceRecovery）。
                val resumable = if (isStickyRestart)
                    DownloadServiceRecovery.countResumable(DownloadRepository.getAll()?.map { it.state })
                else
                    0
                val action = DownloadServiceRecovery.decide(isStickyRestart, resumable)

                if (action == DownloadServiceRecovery.Action.STOP) {
                    // 重启后队列已空：前台义务已在 onStartCommand 里兑现，这里直接收摊，
                    // 避免服务空转被系统反复重建。刻意不设 exitMessage、不走 notifyExit：
                    // 这不是用户可见的「下载结束」。
                    Logu.d("START_STICKY 重启后没有可恢复任务，停止下载服务")
                    section = null
                    refreshDownloadList()
                    result = BatchResult.STICKY_EMPTY
                } else {
                    if (action == DownloadServiceRecovery.Action.RESUME) {
                        Logu.d("START_STICKY 重启：续跑 $resumable 个可恢复任务")
                    }

                    // 反馈 #91：队列里确实有活要干，从这里开始持锁到本段 finally 释放。
                    // START_STICKY 重启后队列为空（Action.STOP）的路径不会走到这里，不碰锁；
                    // 用户暂停的任务 state 不是 "none"，getFirst() 取不到，批次会自然结束并放锁。
                    wakeLockHeld = DownloadWakeLock.acquire(applicationContext)

                    val plan = DownloadTraffic.Plan(
                        SharedPreferencesUtil.getInt(SettingsKeys.DOWNLOAD_CONNECTIONS, DownloadTraffic.DEFAULT_CONNECTIONS),
                        Aria2Util.getParallelDownloadVideos(), Aria2Util.getSplit()
                    )
                    val parallelCount = plan.tasks
                    splitLimit = plan.split
                    val end = if (parallelCount <= 1)
                        sequentialDownload()
                    else
                        parallelDownload(parallelCount)

                    section = null
                    refreshDownloadList()
                    result = end
                }
            } catch (e: Throwable) {
                // 必须捕 Throwable：NoClassDefFoundError / OutOfMemoryError 这类 Error 不是
                // Exception，修复前从这里逃出去会让批次线程直接死掉——stopSelf() 不执行、
                // 队列停在「准备中 0.0%」，用户只看到一行类名（反馈现场即如此）。
                reportBatchError(e)
            } finally {
                if (wakeLockHeld) DownloadWakeLock.release()
                // 与 onStartCommand / onDestroy 串行，避免旧通知或状态清理跨到下一轮。
                mainHandler.post { finishBatch(batch, result) }
            }
        }
    }

    private fun finishBatch(batch: Batch, result: BatchResult) {
        var recheck = false
        synchronized(Companion) {
            when (batches.finish(batch, result)) {
                Finish.STALE -> return
                Finish.RECHECK -> {
                    // 同一批：不重复恢复、不重置统计或分段汇总，也不提前发结束通知。
                    recheck = true
                }
                Finish.STOP -> {
                    // started 置回 false、清理共享进度和 stopSelfResult 必须是一个原子退出段；
                    // 否则另一个线程可在 batches.finish 后立刻 start，新批次随后被旧清理抹掉。
                    currentBatch = null
                    finishBatchStateAndStop(batch, result)
                }
            }
        }
        if (recheck) runBatch(batch, recover = false)
    }

    /** 只在 Companion 监视器内调用，避免旧批次的收尾越过新批次的启动。 */
    private fun finishBatchStateAndStop(batch: Batch, result: BatchResult) {
        try {
            if (result == BatchResult.DRAINED || result == BatchResult.HALTED) {
                exitCode = DownloadPathSpec.NORMAL
                notifyBatchFinished()
            }
        } catch (e: Throwable) {
            reportBatchError(e)
        } finally {
            try {
                clearBatchState()
            } finally {
                // 新请求可能已到系统而尚未投递给本实例。无参 stopSelf 会把它一起停掉。
                stopSelfResult(batch.startId)
            }
        }
    }

    private fun reportBatchError(e: Throwable) {
        Log.e(TAG, "下载批次异常终止", e)
        MsgUtil.err(e)
        exitCode = DownloadPathSpec.ERR_UNKNOWN
        exitMessage = getString(R.string.text_download_failed_unknown)
    }

    private fun notifyBatchFinished() {
        // 纯分段批次只走一次收尾；混合批次按原流程提醒普通任务，
        // 已成功的分段任务额外汇为一条，不按子段弹窗。
        val groupsOnly = groupedNotices.onlyGroups()
        val grouped = groupedNotices.take(if (groupsOnly) batchStats.failed else 0)
        if (grouped != null) {
            val message = when {
                grouped.failed > 0 -> getString(R.string.text_download_some_failed, grouped.failed)
                grouped.count == 1 -> getString(R.string.text_download_success, grouped.title)
                else -> getString(R.string.text_serial_jobs_complete, grouped.count)
            }
            if (groupsOnly) notifier.notifyExit(message, grouped.failed)
            else notifier.notifyGroupedCompletion(message)
        }
        if (groupsOnly) {
            // 仅暂停或删除且没有成品时静默结束。
            exitMessage = getString(R.string.text_download_service_exit)
        } else if (batchStats.failed > 0) {
            exitMessage = getString(R.string.text_download_some_failed, batchStats.failed)
            // 反馈 #468：有失败才补发有声提醒。
            notifier.notifyBatchFailure(exitMessage!!)
        } else {
            exitMessage = getString(R.string.text_download_all_complete)
        }
    }

    /**
     * 兑现前台服务义务。
     *
     * Android 8+ 由 `startForegroundService()` 拉起的服务必须在 5 秒内调用 startForeground，
     * 否则系统抛 `RemoteServiceException` 并杀掉进程（26.10.10 线上崩溃的同类问题，
     * 详见 PlaybackService 的「前台义务」注释）。所有进入 onStartCommand 的路径都必须走到这里，
     * 包括 START_STICKY 系统重启（Intent == null）和重复投递的早退分支。
     */
    private fun ensureForeground() {
        val enabled = notifier.isProgressNotifyEnabled()
        if (!DownloadNotificationPolicy.shouldEnterForeground(enabled, Build.VERSION.SDK_INT)) {
            // Android 8 以下没有静默渠道：关通知就不上前台，服务退成普通后台服务继续下载
            foregrounded = false
            notificationVisibleApplied = false
            return
        }
        val notification = notifier.buildStatusNotification(enabled)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(FOREGROUND_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(FOREGROUND_ID, notification)
        }
        foregrounded = true
        notificationVisibleApplied = enabled
    }

    /** 设置页切换「下载进度与完成通知」开关时立即生效（下载批次不中断）。 */
    private fun applyDownloadNotificationPreference() {
        val enabled = notifier.isProgressNotifyEnabled()
        if (foregrounded && enabled == notificationVisibleApplied) return
        if (!enabled) {
            notifier.stopNotifyProgress()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                try {
                    stopForeground(true)
                } catch (_: Throwable) {
                }
                try {
                    notifyManager.cancel(FOREGROUND_ID)
                } catch (_: Throwable) {
                }
                foregrounded = false
                notificationVisibleApplied = false
                return
            }
        }
        try {
            ensureForeground()
        } catch (t: Throwable) {
            Logu.w("DownloadService", "切换下载通知状态失败：${t.message}")
        }
        if (enabled && currentBatch != null) {
            notifier.startNotifyProgress()
        }
    }

    private fun sequentialDownload(): BatchResult {
        while (batchActive) {
            val next = DownloadRepository.getFirst() ?: return BatchResult.DRAINED
            if (!batchActive) break
            section = next
            // 串行模式：遇到失败即停止，剩余任务保持排队，可再次启动续传
            if (!runDownloadSection(next)) return BatchResult.HALTED
        }
        return BatchResult.HALTED
    }

    private fun parallelDownload(parallelCount: Int): BatchResult {
        val activeCount = java.util.concurrent.atomic.AtomicInteger(0)
        try {
            return dispatchParallel(parallelCount, activeCount)
        } finally {
            // 异常退出或实例销毁也必须等旧写者放手，才能让 batchQueue 交给下一批恢复。
            while (activeCount.get() > 0) {
                try { Thread.sleep(300) } catch (_: InterruptedException) { }
            }
        }
    }

    private fun dispatchParallel(parallelCount: Int, activeCount: java.util.concurrent.atomic.AtomicInteger): BatchResult {
        val semaphore = java.util.concurrent.Semaphore(parallelCount)
        // 快速暂停再恢复会把旧 worker 尚未退出的任务重置为 none；不允许同一父任务有两个写者。
        val groupWorkers = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Long, Boolean>())

        while (batchActive) {
            // 等待一个空闲槽位
            try {
                semaphore.acquire()
            } catch (e: InterruptedException) {
                break
            }

            if (!batchActive) {
                semaphore.release()
                break
            }

            val sectionToProcess = DownloadRepository.getFirst()
            if (!batchActive) break
            if (sectionToProcess == null) {
                // 没有可下载的任务了
                semaphore.release()
                if (activeCount.get() == 0)
                    return BatchResult.DRAINED  // 查空且无活跃下载，退出前还要检查有没有新唤醒。
                // 还有活跃下载在跑，等待后再试（允许新加入的任务被拾取）
                try {
                    Thread.sleep(500)
                } catch (ignored: InterruptedException) {
                }
                continue
            }

            // 立即标记为下载中，防止竞态条件导致同一任务被重复调度
            if (sectionToProcess.partCount > 0) {
                if (!groupWorkers.add(sectionToProcess.id)) {
                    semaphore.release()
                    try { Thread.sleep(100) } catch (_: InterruptedException) { break }
                    continue
                }
                if (!SerialPageQueue.markActive(sectionToProcess)) {
                    groupWorkers.remove(sectionToProcess.id)
                    semaphore.release()
                    continue
                }
            }
            if (sectionToProcess.partCount == 0) DownloadRepository.setState(sectionToProcess.id, "downloading")
            setDownloadProgress(sectionToProcess.id, 0f, getString(R.string.text_download_preparing))

            section = sectionToProcess
            state = getString(R.string.text_download_preparing)
            percent = 0f

            val taskSection = sectionToProcess
            val worker = Runnable {
                try {
                    // 单个任务失败不会中止整个批次，其余任务继续下载
                    runDownloadSection(taskSection)
                } catch (e: Throwable) {
                    // 同上：Error 不能让任务一直停在「准备中 0.0%」，当场标成失败。
                    Log.e(TAG, "任务 ${taskSection.id} 线程异常", e)
                    MsgUtil.err(e)
                    failSection(taskSection.id, e)
                } finally {
                    if (taskSection.partCount > 0) groupWorkers.remove(taskSection.id)
                    val remaining = activeCount.decrementAndGet()
                    if (batchActive) activeDownloadsCount = remaining
                    semaphore.release()
                    refreshDownloadList()
                }
            }
            activeDownloadsCount = activeCount.incrementAndGet()
            try {
                CenterThreadPool.run(worker)
            } catch (e: Throwable) {
                activeCount.decrementAndGet()
                throw e
            }
        }
        return BatchResult.HALTED
    }

    /**
     * 处理单个视频下载并统计成功/失败。
     * 失败项目会被置为终态(error)：不会被再次拾取，也不会卡在"下载中"。
     */
    private fun runDownloadSection(downloadSection: DownloadSection): Boolean {
        groupedNotices.begin(downloadSection.partCount > 0)
        reconnectBudgets[downloadSection.id] = if (downloadSection.partCount > 0)
            DownloadReconnectBudget(maxReconnects = 0)
        else
            DownloadReconnectBudget(maxReconnects = DownloadReconnectSettings.getMaxReconnects())
        try {
            return runDownloadSectionLocked(downloadSection)
        } finally {
            // 「已删除」标记只对当时在跑的这个 worker 有效：退出即失效，
            // 否则 id 万一被复用，新任务会在第一个检查点就被误判成已删除。
            com.RobinNotBad.BiliClient.service.download.SmartCache.finished(downloadSection.id)
            DownloadProgressStore.clearAbandon(downloadSection.id)
            httpSession.clearProbes()
            reconnectBudgets.remove(downloadSection.id)
            // 并行批次里 `section` 是共享字段（最后写入者胜出）：这条任务已经收尾
            // （成功 / 失败已落库 / 用户暂停）就别再让它指向自己。否则服务随后被销毁时，
            // onDestroy 会把这条**已经失败**的任务复位成 "none"，下次启动又被自动重跑——
            // 用户看到的就是「永远失败的重试」。
            // 旧 Service 可能晚于新批次的启动才退出；它不能再清掉新批次的共享 section。
            if (batchActive && section?.id == downloadSection.id) section = null
        }
    }

    private fun runDownloadSectionLocked(first: DownloadSection): Boolean {
        var downloadSection = first
        val success = try {
            if (first.partCount <= 0) {
                com.RobinNotBad.BiliClient.service.download.SmartCache.allow(first) &&
                    processDownloadSection(first)
            } else {
                if (!SerialPageQueue.markActive(first)) return true
                val retries = SerialPageRunner.Retries()
                var networkFailure = false
                fun switched(next: SerialPageRunner.Next<DownloadSection>): SerialPageRunner.Next<DownloadSection> {
                    if (next is SerialPageRunner.Next.Page) {
                        DownloadProgressStore.nextPage(first.id)
                        httpSession.clearProbes()
                        refreshDownloadList()
                    }
                    return next
                }
                val result = SerialPageRunner.run(first, active = { page ->
                    batchActive && !isPaused(page.id) && SerialPageQueue.markActive(page)
                }, transfer = { page ->
                    downloadSection = page
                    section = page
                    networkFailure = false
                    failReasons.remove(page.id)
                    reconnectBudgets[page.id]?.retryPage = retries.isRetry(page.cid)
                    val reason = retries.failure(page.cid)
                    if (reason != null) {
                        recordFailReason(page.id, reason)
                        false
                    } else if (SerialPageQueue.hasReceipt(page)) true
                    else SerialPageQueue.prepare(page) && !isPaused(page.id) &&
                        processDownloadSection(page) { networkFailure = true }
                }, commit = { switched(SerialPageQueue.advance(it)) }, defer = { page ->
                    if (!networkFailure) null else {
                        retries.defer(page.cid, takeFailReason(page.id))
                        switched(SerialPageQueue.defer(page))
                    }
                })
                when (result) {
                    SerialPageRunner.Result.COMPLETE -> {
                        groupedNotices.complete(first.title)
                        true
                    }
                    SerialPageRunner.Result.FAILED -> false
                    SerialPageRunner.Result.STOPPED -> {
                        DownloadProgressStore.nextPage(first.id)
                        if (!batchActive && !isPaused(first.id)) SerialPageQueue.endActive(first.id, "none")
                        return true // 暂停和删除均不算下载失败。
                    }
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "下载异常: ${downloadSection.id}", e)
            MsgUtil.err(e)
            recordFailReason(downloadSection.id, getString(R.string.text_download_failed_exception, describeThrowable(e)))
            if (first.partCount == 0) removeDownloadProgress(downloadSection.id)
            false
        }

        if (success) {
            // 字节预算在这里交给批次统计：成功任务随后会被从数据库删掉，
            // 不在这时记账的话总进度会在它出队的瞬间往回掉一格。
            DownloadProgressStore.retireSection(downloadSection.id, true)
            if (first.partCount > 0) removeDownloadProgress(first.id)
        } else {
            // 用户暂停的任务：不记为失败，状态保持"paused"，等待用户恢复
            if (isPaused(downloadSection.id) ||
                (first.partCount > 0 && !SerialPageQueue.endActive(first.id, "error"))) {
                DownloadProgressStore.retireSection(downloadSection.id, false)
                removeDownloadProgress(downloadSection.id)
                return true // 让串行/并行批次继续，不中断其他任务
            }
            batchStats.recordFailure()
            DownloadProgressStore.retireSection(downloadSection.id, false)
            removeDownloadProgress(downloadSection.id)
            if (first.partCount == 0) {
                DownloadRepository.setState(downloadSection.id, "error")
                com.RobinNotBad.BiliClient.service.download.SmartCache.forget(downloadSection.id)
            }
            // 顺手把"为什么失败"落库（#87/#90）：列表不再只显示一句「下载出错」。
            // 原因由 processDownloadSection 的各个失败点写入（HTTP 码 / 第几段失败 / 校验不过）；
            // 没写过的回落到通用文案，与改动前的显示完全一致。
            val failReason = takeFailReason(downloadSection.id)
            // 失败收尾必须收拾目录残留（反馈 #136）：留下来的 `.DOWNLOADING` 会让视频详情页
            // 一直以为"已在下载队列"，同一个视频从此再也点不进来。
            cleanFailedResidue(downloadSection.getPath())
            // 收拾完再判「旧成品还在不在」（26.12.10 用户口径）：目录里已有能播的旧文件时，
            // 这次失败只是没换成新文件，原因后面注明一句，免得用户以为缓存丢了。
            DownloadRepository.setFailReason(downloadSection.id, annotateKeptFile(downloadSection, failReason))
        }
        return success
    }

    /**
     * 失败原因后注明「已下载的旧文件仍在」（26.12.10 用户口径）。
     *
     * 任务目录里已经有能播的成品（`video.mp4` / `audio.m4a`）时，这次失败只是没换成新文件——
     * 成品只会由「临时文件 → 替换」产生，不会是半截，所以它一定完整。缓存列表那边照常显示它
     * （见 `CacheMediaPolicy.pagesWithMedia`），这里只是让下载列表的失败原因别吓人。
     */
    private fun annotateKeptFile(downloadSection: DownloadSection, reason: String): String {
        return try {
            val folder: File? = downloadSection.getPath()
            val kept = folder != null && (File(folder, DownloadPathSpec.FILE_VIDEO).isFile ||
                File(folder, DownloadPathSpec.FILE_AUDIO).isFile)
            if (kept) "$reason（${getString(R.string.text_download_fail_old_file_kept)}）" else reason
        } catch (e: Exception) {
            reason
        }
    }

    /** 恢复上次会话遗留的"下载中"记录、清理残留进度，并收拾历史失败任务的目录残留 */
    private fun recoverStuckSections() {
        val all = DownloadRepository.getAll() ?: return
        for (s in all) {
            // 只重置「本进程没有线程在下载」的遗留记录：downloadProgressMap 里有条目的，
            // 说明有活跃下载线程正在写这个 section，改回 "none" 会让调度器二次拾取、
            // 双线程写同一文件（审计 S6）。同时顺手清掉它的残留进度，避免列表显示假进度。
            // 注意判据不是恒真：进程被杀重启后映射必然为空，此时所有 "downloading" 记录都会被重置，
            // 这正是想要的（旧进程的线程已经没了）；同进程内重复进入则由 onStartCommand 的幂等守卫挡住。
            if (s.state == "downloading" && !DownloadProgressStore.hasProgress(s.id)) {
                DownloadRepository.setState(s.id, "none")
                removeDownloadProgress(s.id)
                // 进程被杀（更新、被系统回收）时留下的 .DOWNLOADING 标记必须一起清：
                // 缓存页见到这个标记会整条跳过，于是「早就下好了、只是标记没删」的视频
                // 在更新后再也不出现在缓存列表里（反馈 #187）。
                clearStaleDownloadMarker(s.getPath())
            } else if (s.state == "error") {
                // 历史失败任务（反馈 #136）：视频详情页只看「任务目录还在不在」，目录不清掉就
                // 永远弹「已在下载队列」、再也进不了下载流程。这里趁批次启动把它们一并收拾了，
                // 有成品时只清临时产物，不会动已经下好的视频。
                cleanFailedResidue(s.getPath())
            }
        }
    }

    /**
     * 清掉「已经下好、标记却没清」的 `.DOWNLOADING`。
     *
     * 只按 [CacheMediaPolicy.isStaleDownloadMarker] 动手：目录里既有成品、又有下载标记，
     * 说明那一轮真正写完了（成品是下载的最后一步才被转正的），标记只是没来得及删。
     * 没有成品时保留标记，失败收尾还要照它做残留判定。
     *
     * 多 P 任务的 `.DOWNLOADING` 写在页目录里，所以任务目录的一级子目录也判一遍。
     */
    private fun clearStaleDownloadMarker(dir: File?) {
        if (dir == null) return
        val targets = ArrayList<File>(1 + 8)
        targets.add(dir)
        dir.listFiles()?.forEach { if (it.isDirectory) targets.add(it) }
        for (d in targets) {
            val names = d.list()?.toList() ?: continue
            if (!CacheMediaPolicy.isStaleDownloadMarker(names)) continue
            if (File(d, DownloadPathSpec.FILE_DOWNLOADING).delete()) {
                Logu.d("DownloadService", "清掉陈旧的下载标记：" + d.absolutePath)
            }
        }
    }

    /**
     * 处理单个视频的下载流程，返回是否成功
     */
    private fun processDownloadSection(downloadSection: DownloadSection, onNetworkFailure: () -> Unit = {}): Boolean {
        // 固定本次执行目录。旧队列缺少元数据时只向新身份目录恢复，不认领无主成品；
        // 分段目录由 SerialPageQueue 在事务内准备，不能在撤销之后擅自重建。
        val targetDir = try {
            with(downloadSection) {
                val folder = peekPath()
                when {
                    DownloadPathResolver.owns(folder, aid, cid) -> folder
                    partCount > 0 -> null
                    type == DownloadPathSpec.TASK_VIDEO_SINGLE ->
                        DownloadPathResolver.prepareSingle(title, aid, cid, qn, downloadType)
                    type == DownloadPathSpec.TASK_VIDEO_MULTI ->
                        DownloadPathResolver.preparePage(title, child, aid, cid, qn, downloadType)
                    else -> null
                }
            }
        } catch (e: Exception) {
            Logu.e("DownloadService", "准备缓存目录失败：${e.message}")
            null
        } ?: run {
            exitCode = DownloadPathSpec.ERR_FILE
            return false
        }
        fun stillOwned(): Boolean {
            if (DownloadPathResolver.owns(targetDir, downloadSection.aid, downloadSection.cid)) return true
            exitCode = DownloadPathSpec.ERR_FILE
            return false
        }
        val url_video: String
        val url_danmaku: String
        var selectedAudioResumeTag: String? = null
        val useDash: Boolean // 是否使用DASH格式（需要合并音视频）
        // 每条流的候选线路（主线路在前，备用线路在后）：主线路被 CDN 掐断时换线重试，
        // 见 DownloadUrlCandidates 与 downFile(List)。
        val videoUrls: List<String>
        val audioUrls: List<String>
        // 老接口（合一 MP4/flv）的多段 durl **完整分段清单**（反馈 #87/#90）。
        // 只有 qn<=64 的老接口链路会填；DASH / 纯音频链路恒为空。
        val videoSegments: List<DownloadSegment>
        try {
            if (awaitCooldown(downloadSection.id) != DownloadPathSpec.NORMAL) return false
            val data = downloadSection.toPlayerData()
            fun checkOwner() {
                downloadSection.batchOwner?.let { owner ->
                    if (owner != com.RobinNotBad.BiliClient.util.SharedPreferencesUtil.getLong("mid", 0L))
                        throw PlayerApi.NoPlayUrlException(getString(R.string.batch_video_account))
                }
            }
            checkOwner()

            if (downloadSection.isAudioOnly) {
                PlayerApi.getCacheDash(data)
                val selected = DownloadAudioSelection.resolve(downloadSection.audioUrl, data.dashData)
                    ?: throw PlayerApi.NoPlayUrlException(getString(R.string.audio_err_no_stream))
                audioUrls = selected.urls
                selectedAudioResumeTag = selected.identity?.let { resumeTagFor(downloadSection, it) }
                videoUrls = emptyList()
                videoSegments = emptyList()
                url_video = ""
                useDash = false // 纯音频不需要合并
            } else if (downloadSection.isBangumi()) {
                // 番剧（pgc）：走 pgc/player/web/v2/playurl，且 fnval 只申请 durl ——
                // 拿到的是音视频合一的 mp4（服务端可能切成多段），没有 DASH、没有独立音轨，
                // 所以下面这一支和投稿视频 qn<=64 的老接口链路完全同构，落盘也复用同一段代码。
                PlayerApi.getBangumiCacheSegments(data)
                url_video = data.videoUrl
                videoUrls = data.videoUrlCandidates.ifEmpty { listOf(url_video) }
                videoSegments = data.videoSegments.orEmpty()
                audioUrls = emptyList()
                useDash = false
            } else {
                // 720P及以下用旧方法(MP4单文件)，1080P及以上用DASH新方法
                if (downloadSection.qn <= 64) {
                    PlayerApi.getVideo(data, true, false)
                    url_video = data.videoUrl
                    videoUrls = data.videoUrlCandidates.ifEmpty { listOf(url_video) }
                    // #87/#90：服务端可能把这一份文件切成多段，清单照收，下载器逐段下再拼
                    videoSegments = data.videoSegments.orEmpty()
                    audioUrls = emptyList()
                    useDash = false
                } else {
                    PlayerApi.getVideoDash(data, false)
                    url_video = data.videoUrl
                    val url_audio = data.audioUrl
                    videoUrls = data.videoUrlCandidates.ifEmpty { listOf(url_video) }
                    audioUrls = data.audioUrlCandidates.ifEmpty { listOf(url_audio) }
                    videoSegments = emptyList()
                    // DASH下载需要音视频流都存在；无音轨视频（audio=null）只下视频流，不走合并
                    useDash = url_video.isNotEmpty() && url_audio.isNotEmpty()
                }
            }
            checkOwner()
            if (downloadSection.batchOwner != null && !BatchQuality.matches(data, downloadSection.qn))
                throw PlayerApi.NoPlayUrlException(getString(R.string.batch_video_quality_missing))
            url_danmaku = data.danmakuUrl

            // 保存画质列表到元数据文件
            if (!stillOwned()) return false
            DownloadRepository.updateVideoMetaQualityLists(targetDir, data.qnStrList, data.qnValueList)
        } catch (e: JSONException) {
            // 87008：充电专属视频拿不到播放地址。智能缓存的自动任务直接跳过本视频
            // （记 7 天跳过、删任务与残留、不弹失败提示），返回 true 让串行队列继续取下一个；
            // 手动下载仍走下面的原失败路径，保留「充电专属」提示。
            if (downloadSection.partCount == 0 &&
                (e as? PlayerApi.NoPlayUrlException)?.code == PlayerApi.CODE_UPOWER_EXCLUSIVE &&
                com.RobinNotBad.BiliClient.service.download.SmartCache.skipExclusive(
                    downloadSection, PlayerApi.CODE_UPOWER_EXCLUSIVE)) {
                removeDownloadProgress(downloadSection.id)
                section = null
                refreshDownloadList()
                return true
            }
            // NoPlayUrlException 的消息本身就点明了原因（大会员专享 / 地区限制 / 需要登录），
            // 直接把它写进失败原因，比笼统的"取流失败"有用得多——番剧会员集就靠它说清楚为什么下不动
            val reason = (e as? PlayerApi.NoPlayUrlException)?.message?.takeIf { it.isNotEmpty() }
                ?: getString(R.string.text_download_fail_fetch_url)
            recordFailReason(downloadSection.id, reason)
            if (downloadSection.partCount == 0) {
                DownloadRepository.setState(downloadSection.id, "error")
                com.RobinNotBad.BiliClient.service.download.SmartCache.forget(downloadSection.id)
            }
            // 反馈 #468：失败要用会响的提醒，别再用静音的成功/完成通道
            if (downloadSection.partCount == 0 && downloadSection.batchOwner == null) notifier.notifyFailure(getString(R.string.text_download_link_failed, downloadSection.name_short), downloadSection.id.toInt())
            section = null
            refreshDownloadList()
            return false
        } catch (e: IOException) {
            // 取流阶段的网络失败也置 "error"（以前置 "none"，而调用方 runDownloadSection 紧接着
            // 又置 "error"，两个口径打架：列表一会儿是"等待下载"一会儿是"下载出错"）。
            // 统一成 "error"：这条任务这次失败了，需要用户/调度器重新排队才会再试。
            exitCode = DownloadPathSpec.ERR_NETWORK
            onNetworkFailure()
            recordFailReason(downloadSection.id, getString(R.string.text_download_fail_network))
            if (downloadSection.partCount == 0) {
                DownloadRepository.setState(downloadSection.id, "error")
                com.RobinNotBad.BiliClient.service.download.SmartCache.forget(downloadSection.id)
            }
            return false
        }

        // 给这条任务建"字节预算"：先把视频流/音频流的大小探出来，之后整条进度条就按
        // 「已下字节 / 预算字节」走（见 DownloadSectionBytes）。探测失败（<=0）时不建预算，
        // 进度退回按阶段权重摊派的老算法 —— 探测只影响进度显示，不影响能不能下载。
        // 多段 durl 时清单自己就带总字节（各段 size 之和），比"只探第一段"准得多；
        // 服务端没给 size 才退回探测。
        val planTotalBytes = if (!useDash && !downloadSection.isAudioOnly)
            DownloadSegmentPlan.totalBytes(videoSegments) else -1L
        val routes = reconnectBudgets[downloadSection.id]
        val plannedTotal = if (planTotalBytes > 0) planTotalBytes
            else httpSession.probeSectionBytes(routes?.candidates(videoUrls) ?: videoUrls,
                routes?.candidates(audioUrls) ?: audioUrls, useDash, downloadSection.isAudioOnly)
        if (!com.RobinNotBad.BiliClient.service.download.SmartCache.allow(downloadSection, plannedTotal)) return false
        beginSectionBytes(downloadSection.id, plannedTotal)

        // 剩余空间前置检查（26.11.22 审查发现）：分片下载先 setLength 预分配整个文件，
        // 空间不足时每一片都写失败，随后回退成「整文件清空重下」——同一份空间再写一遍，
        // 几乎必然再失败，白丢已经下好的进度。这里在动手前挡一次。
        // usableSpace 为 0 说明目录不可用/未知，不在这里判（后面的写失败会给出具体原因）。
        if (plannedTotal > 0) {
            val usableBytes = targetDir.usableSpace
            // 留 10% + 32 MB 余量：合流要 .tmp/.bak 双份，块对齐也会多吃一点。
            val requiredBytes = plannedTotal + plannedTotal / 10 + 32L * 1024 * 1024
            if (usableBytes in 1 until requiredBytes) {
                val reason = getString(
                    R.string.text_download_fail_no_space,
                    (requiredBytes / (1024 * 1024)).toInt(),
                    (usableBytes / (1024 * 1024)).toInt()
                )
                recordFailReason(downloadSection.id, reason)
                if (downloadSection.partCount == 0) {
                    DownloadRepository.setState(downloadSection.id, "error")
                    com.RobinNotBad.BiliClient.service.download.SmartCache.forget(downloadSection.id)
                }
                // 反馈 #468：同上，失败走会响的提醒
                if (downloadSection.partCount == 0 && downloadSection.batchOwner == null) notifier.notifyFailure(
                    getString(R.string.text_download_link_failed, downloadSection.name_short),
                    downloadSection.id.toInt()
                )
                section = null
                refreshDownloadList()
                return false
            }
        }

        try {
            if (downloadSection.partCount > 0) {
                if (!SerialPageQueue.markActive(downloadSection)) return false
            } else DownloadRepository.setState(downloadSection.id, "downloading")
            // 重新开始下载就清掉上一次的失败原因，否则这一轮还在下、列表却挂着旧原因（#87/#90）
            DownloadRepository.setFailReason(downloadSection.id, "")

            // 更新进度追踪
            setDownloadProgress(downloadSection.id, 0f, getString(R.string.text_download_start))

            // 更新当前显示的section
            section = downloadSection
            percent = 0f
            state = getString(R.string.text_download_start)
            refreshDownloadList()

            var file_sign: File? = null
            var result: Int

            if (!stillOwned()) return false
            when (downloadSection.type) {
                DownloadPathSpec.TASK_VIDEO_SINGLE -> {
                    val path_single = targetDir

                    file_sign = File(path_single, DownloadPathSpec.FILE_DOWNLOADING)
                    if (!file_sign.exists() && !file_sign.createNewFile()) {
                        exitCode = DownloadPathSpec.ERR_FILE
                        return false
                    }

                    if (!attachments.download(
                            downloadSection, url_danmaku,
                            File(path_single, DownloadPathSpec.FILE_COVER), path_single,
                            File(path_single, DownloadPathSpec.FILE_DANMAKU)
                        )) {
                        return false
                    }

                    if (downloadSection.isAudioOnly) {
                        // 音频下载：先写临时文件，成功后替换，避免失败破坏旧文件
                        val audioTmp = File(path_single, DownloadPathSpec.FILE_AUDIO_TMP)
                        state = getString(R.string.text_download_audio)
                        setDownloadState(downloadSection.id, getString(R.string.text_download_audio))
                        result = downFile(audioUrls, audioTmp, downloadSection.id, 0.2f,
                            resumeTag = selectedAudioResumeTag)
                        if (result != DownloadPathSpec.NORMAL) {
                            exitCode = result
                            return false
                        }
                        if (!replaceTempOrFail(audioTmp, File(path_single, DownloadPathSpec.FILE_AUDIO), downloadSection.aid, downloadSection.cid)) return false
                    } else if (useDash) {
                        // DASH：视频流与音频流依次下完，进度按「已下字节 / 预算字节」走，
                        // 不再按阶段权重摊派（视频/音频大小在 processDownloadSection 开头探测）。
                        // 下载完成后把音视频重新封装成一个 MP4（同 720P 的单文件形态）；合并失败保留双文件，
                        // 不判定下载失败。合并阶段进度已到 100%，只把状态文案换成"合并中"。
                        // 先下载到临时文件，全部成功后再替换正式文件（重新下载/切换清晰度时不破坏旧视频）
                        val videoTmp = File(path_single, DownloadPathSpec.FILE_VIDEO_TMP)
                        val audioTmp = File(path_single, DownloadPathSpec.FILE_AUDIO_TMP)
                        state = getString(R.string.text_download_video)
                        setDownloadState(downloadSection.id, getString(R.string.text_download_video))
                        result = downFile(videoUrls, videoTmp, downloadSection.id, DownloadProgressMath.DASH_ATTACH_END, DownloadProgressMath.DASH_VIDEO_END,
                            resumeTagFor(downloadSection, DownloadResumePolicy.STREAM_VIDEO))
                        if (result != DownloadPathSpec.NORMAL) {
                            exitCode = result
                            return false
                        }
                        state = getString(R.string.text_download_audio)
                        setDownloadState(downloadSection.id, getString(R.string.text_download_audio))
                        result = downFile(audioUrls, audioTmp, downloadSection.id, DownloadProgressMath.DASH_VIDEO_END, DownloadProgressMath.DASH_AUDIO_END,
                            resumeTagFor(downloadSection, DownloadResumePolicy.STREAM_AUDIO))
                        if (result != DownloadPathSpec.NORMAL) {
                            exitCode = result
                            return false
                        }
                        val videoFinal = File(path_single, DownloadPathSpec.FILE_VIDEO)
                        val audioFinal = File(path_single, DownloadPathSpec.FILE_AUDIO)
                        if (!replaceDashPairOrFail(videoTmp, videoFinal, audioTmp, audioFinal, downloadSection.aid, downloadSection.cid)) return false
                        // 合并阶段只做容器重封装，几秒内完成，期间不响应暂停；但服务停止（started=false）要中止。
                        // 合并失败/跳过时双文件仍可正常播放，下载照常算成功。
                        if (isPaused(downloadSection.id)) return false
                        if (mergeDashPair(downloadSection.id, videoFinal, audioFinal, downloadSection.aid, downloadSection.cid) == MediaMerger.RESULT_STOPPED) return false
                    } else {
                        // MP4格式或无音轨DASH：直接下载单个文件（音视频已合并/无音轨）
                        // 多段 durl 时由 downFileOrSegments 逐段下载再拼接（#87/#90）
                        val videoTmp = File(path_single, DownloadPathSpec.FILE_VIDEO_TMP)
                        state = getString(R.string.text_download_video)
                        setDownloadState(downloadSection.id, getString(R.string.text_download_video))
                        result = downFileOrSegments(downloadSection, videoSegments, videoUrls, videoTmp)
                        if (result != DownloadPathSpec.NORMAL) {
                            exitCode = result
                            return false
                        }
                        if (!replaceTempOrFail(videoTmp, File(path_single, DownloadPathSpec.FILE_VIDEO), downloadSection.aid, downloadSection.cid)) return false
                        // 清理旧 DASH 音频残留：从 DASH（video.mp4+audio.m4a）切换到普通 MP4 时，
                        // 旧的 audio.m4a 不会随新下载被覆盖，残留会导致播放器误判双文件、旧音频继续播放
                        val staleAudio = File(path_single, DownloadPathSpec.FILE_AUDIO)
                        if (staleAudio.exists()) staleAudio.delete()
                    }
                }
                DownloadPathSpec.TASK_VIDEO_MULTI -> {
                    val path_page = targetDir
                    val path_parent = path_page.parentFile

                    file_sign = File(path_page, DownloadPathSpec.FILE_DOWNLOADING)
                    if (!file_sign.exists() && !file_sign.createNewFile()) {
                        exitCode = DownloadPathSpec.ERR_FILE
                        return false
                    }

                    if (!attachments.download(
                            downloadSection, url_danmaku,
                            File(path_parent, DownloadPathSpec.FILE_COVER), path_page,
                            File(path_page, DownloadPathSpec.FILE_DANMAKU)
                        )) {
                        return false
                    }

                    if (downloadSection.isAudioOnly) {
                        // 音频下载：先写临时文件，成功后替换，避免失败破坏旧文件
                        val audioTmp = File(path_page, DownloadPathSpec.FILE_AUDIO_TMP)
                        state = getString(R.string.text_download_audio)
                        setDownloadState(downloadSection.id, getString(R.string.text_download_audio))
                        result = downFile(audioUrls, audioTmp, downloadSection.id, 0.2f,
                            resumeTag = selectedAudioResumeTag)
                        if (result != DownloadPathSpec.NORMAL) {
                            if (result == DownloadPathSpec.ERR_NETWORK) onNetworkFailure()
                            exitCode = result
                            return false
                        }
                        if (!replaceTempOrFail(audioTmp, File(path_page, DownloadPathSpec.FILE_AUDIO), downloadSection.aid, downloadSection.cid)) return false
                    } else if (useDash) {
                        // DASH：视频流与音频流依次下完，进度按「已下字节 / 预算字节」走，
                        // 不再按阶段权重摊派（视频/音频大小在 processDownloadSection 开头探测）。
                        // 下载完成后把音视频重新封装成一个 MP4（同 720P 的单文件形态）；合并失败保留双文件，
                        // 不判定下载失败。合并阶段进度已到 100%，只把状态文案换成"合并中"。
                        // 先下载到临时文件，全部成功后再替换正式文件（重新下载/切换清晰度时不破坏旧视频）
                        val videoTmp = File(path_page, DownloadPathSpec.FILE_VIDEO_TMP)
                        val audioTmp = File(path_page, DownloadPathSpec.FILE_AUDIO_TMP)
                        state = getString(R.string.text_download_video)
                        setDownloadState(downloadSection.id, getString(R.string.text_download_video))
                        result = downFile(videoUrls, videoTmp, downloadSection.id, DownloadProgressMath.DASH_ATTACH_END, DownloadProgressMath.DASH_VIDEO_END,
                            resumeTagFor(downloadSection, DownloadResumePolicy.STREAM_VIDEO))
                        if (result != DownloadPathSpec.NORMAL) {
                            if (result == DownloadPathSpec.ERR_NETWORK) onNetworkFailure()
                            exitCode = result
                            return false
                        }
                        state = getString(R.string.text_download_audio)
                        setDownloadState(downloadSection.id, getString(R.string.text_download_audio))
                        result = downFile(audioUrls, audioTmp, downloadSection.id, DownloadProgressMath.DASH_VIDEO_END, DownloadProgressMath.DASH_AUDIO_END,
                            resumeTagFor(downloadSection, DownloadResumePolicy.STREAM_AUDIO))
                        if (result != DownloadPathSpec.NORMAL) {
                            if (result == DownloadPathSpec.ERR_NETWORK) onNetworkFailure()
                            exitCode = result
                            return false
                        }
                        val videoFinal = File(path_page, DownloadPathSpec.FILE_VIDEO)
                        val audioFinal = File(path_page, DownloadPathSpec.FILE_AUDIO)
                        if (!replaceDashPairOrFail(videoTmp, videoFinal, audioTmp, audioFinal, downloadSection.aid, downloadSection.cid)) return false
                        // 合并阶段只做容器重封装，几秒内完成，期间不响应暂停；但服务停止（started=false）要中止。
                        // 合并失败/跳过时双文件仍可正常播放，下载照常算成功。
                        if (isPaused(downloadSection.id)) return false
                        if (mergeDashPair(downloadSection.id, videoFinal, audioFinal, downloadSection.aid, downloadSection.cid) == MediaMerger.RESULT_STOPPED) return false
                    } else {
                        // MP4格式或无音轨DASH：直接下载单个文件（音视频已合并/无音轨）
                        // 多段 durl 时由 downFileOrSegments 逐段下载再拼接（#87/#90）
                        val videoTmp = File(path_page, DownloadPathSpec.FILE_VIDEO_TMP)
                        state = getString(R.string.text_download_video)
                        setDownloadState(downloadSection.id, getString(R.string.text_download_video))
                        result = downFileOrSegments(downloadSection, videoSegments, videoUrls, videoTmp)
                        if (result != DownloadPathSpec.NORMAL) {
                            if (result == DownloadPathSpec.ERR_NETWORK) onNetworkFailure()
                            exitCode = result
                            return false
                        }
                        if (!replaceTempOrFail(videoTmp, File(path_page, DownloadPathSpec.FILE_VIDEO), downloadSection.aid, downloadSection.cid)) return false
                        // 清理旧 DASH 音频残留：从 DASH（video.mp4+audio.m4a）切换到普通 MP4 时，
                        // 旧的 audio.m4a 不会随新下载被覆盖，残留会导致播放器误判双文件、旧音频继续播放
                        val staleAudio = File(path_page, DownloadPathSpec.FILE_AUDIO)
                        if (staleAudio.exists()) staleAudio.delete()
                    }
                }
            }

            if (!stillOwned()) return false
            // 数据部分全部下完：进度顶到 100%（此后的合并/替换不再占进度区间）
            finishAllProgress(downloadSection.id, getString(R.string.text_update_download_complete))

            if (downloadSection.partCount == 0) {
                // 智能缓存是后台自动任务，成功时静默落盘，不弹 toast 也不发完成通知；
                // 用户自己点的缓存仍照常提醒。
                notifier.notifyCompletion(
                    getString(R.string.text_download_success, downloadSection.name_short),
                    downloadSection.id.toInt(),
                    automatic = com.RobinNotBad.BiliClient.service.download.SmartCache.isAutomatic(downloadSection)
                )
                removeDownloadProgress(downloadSection.id)
            }

            if (file_sign != null && file_sign.exists())
                file_sign.delete()

            if (downloadSection.partCount == 0) {
                com.RobinNotBad.BiliClient.service.download.SmartCache.completed(downloadSection)
                DownloadRepository.deleteSection(downloadSection.id)
            }
            refreshLocalList()

            return true
        } catch (e: IOException) {
            exitCode = DownloadPathSpec.ERR_FILE
            if (downloadSection.partCount == 0) {
                DownloadRepository.setState(downloadSection.id, "error")
                com.RobinNotBad.BiliClient.service.download.SmartCache.forget(downloadSection.id)
            }
            return false
        }
    }

    /**
     * [safeReplaceTemp] 的调用方包装（审计 M11-c）。
     * 只负责置错误码并让调用方 return false —— 失败后的状态收敛
     * （recordFailure / setState "error" / exitMessage）统一由 runDownloadSection 处理，
     * 这里不要重复设置，也不要用共享的 section 字段去猜当前任务。
     */
    private fun replaceTempOrFail(tmpFile: File, finalFile: File, aid: Long, cid: Long): Boolean {
        if (safeReplaceTemp(tmpFile, finalFile, expectedAid = aid, expectedCid = cid)) return true
        exitCode = DownloadPathSpec.ERR_FILE
        return false
    }

    /** [replaceDashPair] 的调用方包装，语义同 [replaceTempOrFail]。 */
    private fun replaceDashPairOrFail(videoTmp: File, videoFinal: File, audioTmp: File, audioFinal: File, aid: Long, cid: Long): Boolean {
        if (replaceDashPair(videoTmp, videoFinal, audioTmp, audioFinal, aid, cid)) return true
        exitCode = DownloadPathSpec.ERR_FILE
        return false
    }

    /**
     * DASH 音视频合并（双文件替换到位之后调用）。
     *
     * 把 `video.mp4` + `audio.m4a` 重新封装成一个 MP4：成功时用合并产物替换 `video.mp4` 并删掉
     * `audio.m4a`；失败/跳过时**原样保留双文件**（播放器仍能挂外部音轨正常播放），下载照常算成功。
     * 合并只换容器、不重新编码，所以画质无损、耗时通常只有几秒。
     *
     * @return [MediaMerger.RESULT_OK] 合并成功；[MediaMerger.RESULT_STOPPED] 服务停止导致中止，
     *         调用方应按"下载未完成"处理；其它值表示没合并，调用方继续走成功收尾
     */
    private fun mergeDashPair(sectionId: Long, videoFile: File, audioFile: File, aid: Long, cid: Long): Int {
        if (!videoFile.isFile || !audioFile.isFile) {
            Logu.w("DownloadService", "DASH 合并跳过：成品缺失（video=${videoFile.exists()} audio=${audioFile.exists()}）")
            return MediaMerger.RESULT_FAILED
        }
        val mergedTmp = File(videoFile.parentFile, DownloadPathSpec.FILE_VIDEO_MERGING)
        val mergeState = getString(R.string.text_download_merging)
        state = mergeState
        // 合并只换容器、不产生新字节：进合并就说明数据部分已下完，进度直接顶到 100%，
        // 期间只把状态文案保持为"合并中"（用户看到的是"100% + 合并中"）
        finishAllProgress(sectionId, mergeState)
        val mergeStartAt = System.currentTimeMillis()
        val result = MediaMerger.mergeAv(
            videoFile = videoFile,
            audioFile = audioFile,
            mergedFile = mergedTmp,
            // 进度已到 100%，合并阶段不再推进进度条
            onProgress = { _ -> },
            // 合并只做容器重封装，不响应暂停；本实例被销毁时必须停手。
            shouldStop = { !batchActive }
        )
        val cost = System.currentTimeMillis() - mergeStartAt
        if (result != MediaMerger.RESULT_OK) {
            Logu.w("DownloadService", "DASH 合并未完成（result=$result，耗时${cost}ms），保留双文件")
            return result
        }
        if (!safeReplaceTemp(mergedTmp, videoFile, expectedAid = aid, expectedCid = cid)) {
            Logu.e("DownloadService", "DASH 合并产物替换失败，保留双文件")
            return MediaMerger.RESULT_FAILED
        }
        audioFile.delete()
        Logu.i("DownloadService", "DASH 合并完成：${videoFile.name}（耗时${cost}ms，${videoFile.length()} 字节）")
        return MediaMerger.RESULT_OK
    }

    private val attachments = DownloadAttachments(
        context = this,
        setServiceState = { state = it },
        setDownloadState = { id, value -> setDownloadState(id, value) },
        setExitCode = { exitCode = it },
        canFetchSegments = { id -> batchActive && !isPaused(id) },
        reconnectBudget = { id -> reconnectBudgets[id] },
        downloadFile = { url, file, budget -> downFile(url, file, taskBudget = budget) }
    )

    private fun refreshDownloadList() {
        if (DownloadListActivity.weakRef != null && DownloadListActivity.weakRef!!.get() != null) {
            DownloadListActivity.weakRef!!.get()!!.refreshList(true)
        }
    }

    private fun refreshLocalList() {
        CacheChangeSignal.markChanged()
        val instance = BiliTerminal.getInstanceActivityOnTop()
        if (instance is LocalListActivity && !instance.isDestroyed)
            (instance as LocalListActivity).refreshAfterExternalChange()
    }

    @Throws(IOException::class)
    private fun downFile(
        url: String, file: File, sectionId: Long = -1,
        baseProgress: Float = 0f, endProgress: Float = 1.0f,
        resumeTag: String? = null, taskBudget: DownloadReconnectBudget? = null
    ): Int = downFile(listOf(url), file, sectionId, baseProgress, endProgress, resumeTag, taskBudget)

    /**
     * 断点续传的身份标识：**由内容派生**，不能用 sectionId。
     *
     * 重新入队时 [startDownload] 会把 state=="error" 的旧行删掉再 insert 一条新行（id 就变了），
     * 于是"上次下到一半"的那份存档按 id 根本认不回来。aid+cid+qn 唯一确定一条流，
     * [stream] 再区分视频流 / 音频流 / 合一 MP4（见 [DownloadResumePolicy.STREAM_VIDEO] 等）。
     */
    private fun resumeTagFor(downloadSection: DownloadSection, stream: String): String =
        DownloadResumePolicy.tag(downloadSection.aid, downloadSection.cid, downloadSection.qn, stream)

    /**
     * 按候选线路顺序下载，一条线失败就换下一条。
     *
     * 背景见 [DownloadUrlCandidates]：upos 的某条线会在下载途中掐断连接（服务端声明的
     * Content-Length 没传完就 EOF），而 playurl 早已把备用线路一起给了我们。原实现只用主线路、
     * 重试也打同一条线，坏节点上就等于「这个视频永远下不完」（反馈 #136）。
     *
     * 只对网络类失败换线：本地写文件失败（ERR_FILE）、用户暂停、服务已停都不该再白打一遍。
     * 每条线路内部仍走原来的分片重试与退化逻辑（[downFileOnce] 语义不变）。
     */
    @Throws(IOException::class)
    private fun downFile(
        urls: List<String>, file: File, sectionId: Long = -1,
        baseProgress: Float = 0f, endProgress: Float = 1.0f,
        resumeTag: String? = null, taskBudget: DownloadReconnectBudget? = null
    ): Int {
        val budget = taskBudget ?: reconnectBudgets[sectionId]
        val rawAvailable = urls.filter { it.isNotEmpty() }
        val available = if (rawAvailable.isEmpty()) {
            listOf("")
        } else {
            DownloadUrlCandidates.prioritizeHealthy(DownloadUrlCandidates.filterPreferred(rawAvailable))
        }
        val candidates = budget?.candidates(available) ?: available
        var lastResult = DownloadPathSpec.ERR_NETWORK
        for ((index, url) in candidates.withIndex()) {
            // 换线前先看服务是否还活着、用户有没有暂停：这两件事换哪条线都救不回来
            if (!batchActive) return DownloadPathSpec.ERR_UNKNOWN
            if (sectionId > 0 && isPaused(sectionId)) return DownloadPathSpec.ERR_PAUSED
            if (index > 0) {
                Logu.w("DownloadService", "下载失败，换备用线路重试（${index + 1}/${candidates.size}）：${file.name}")
            }
            var retriedLimit = false
            while (true) {
                val ready = awaitCooldown(sectionId)
                if (ready != DownloadPathSpec.NORMAL) return ready
                lastResult = downFileOnce(url, file, sectionId, baseProgress, endProgress, resumeTag, taskBudget)
                if (lastResult == DownloadPathSpec.NORMAL) {
                    DownloadHostHealth.reportSuccess(url)
                } else if (lastResult == DownloadPathSpec.ERR_NETWORK || lastResult == ERR_REJECTED) {
                    DownloadHostHealth.reportFailure(url)
                }
                if (budget?.deferNetworkFailure == true) {
                    if (lastResult == ERR_LIMITED) recordFailReason(sectionId, getString(R.string.text_download_cooling))
                    // 分片线程未退出时保留 ERR_ABANDON，不能把它重新排队写同一文件。
                    return when (lastResult) {
                        ERR_LIMITED, ERR_REJECTED -> DownloadPathSpec.ERR_NETWORK
                        else -> lastResult
                    }
                }
                if (lastResult != ERR_LIMITED) break
                recordFailReason(sectionId, getString(R.string.text_download_cooling))
                if (retriedLimit || !DownloadReconnectSettings.isEnabled()) return DownloadPathSpec.ERR_NETWORK
                retriedLimit = true
            }
            // 旧线程未排空时，备用线路也不能碰同一个文件。
            if (lastResult == ERR_ABANDON) return DownloadPathSpec.ERR_NETWORK
            if (lastResult == ERR_REJECTED) lastResult = DownloadPathSpec.ERR_NETWORK
            if (lastResult != DownloadPathSpec.ERR_NETWORK) return lastResult
        }
        return lastResult
    }

    /**
     * 下载一条"合一 MP4/flv"的视频流：服务端把文件切成多段时**逐段下载再拼接**（反馈 #87/#90）。
     *
     * 背景：老接口（qn<=64）在文件较大时会在 `durl` 里回多段，以前只下第 0 段，落盘就是一个
     * 能打开、但只有开头的残片。现在按清单顺序逐段落到临时分片（[DownloadSegmentPlan.partFileName]），
     * 全部下完再交给 [DownloadSegmentMerger] 拼成整片。
     *
     * 单段/没有清单时**完全走原来的**[downFile] 路径，行为一个字不变。
     *
     * 分片复用的前提是"这次清单和上次一样"（[DownloadSegmentPlan.isSamePlan]）：服务端换了切法
     * 或地址后，旧分片一律作废——拿两套不同切法的字节拼起来只会得到一堆错位数据。
     *
     * @return [DownloadPathSpec.NORMAL] 或错误码（失败原因已由 [recordFailReason] 写好）
     */
    @Throws(IOException::class)
    private fun downFileOrSegments(
        downloadSection: DownloadSection,
        segments: List<DownloadSegment>,
        urls: List<String>,
        videoTmp: File
    ): Int {
        val sectionId = downloadSection.id
        // 单段（绝大多数高清视频就是一份整文件）：可以按续传存档接着下。
        // 多段分片走下面逐段下载，段内不续传——那套已经有 part+done 的整段复用，
        // 再做片内续传会让"这次清单和上次一样吗"的判断变复杂，收益也不大。
        if (segments.size <= 1) return downFile(urls, videoTmp, sectionId, START_BYTES_BASE, 1.0f,
            resumeTagFor(downloadSection, DownloadResumePolicy.STREAM_MERGED))

        val folder = videoTmp.parentFile ?: return DownloadPathSpec.ERR_FILE
        val stored = DownloadSegmentPlan.fromJson(DownloadRepository.getSegments(sectionId))
        if (!DownloadSegmentPlan.isSamePlan(stored, segments)) {
            DownloadSegmentPlan.clearTempParts(folder)
        }
        // 清单先落库：进程被系统杀掉后重启，才能确认"磁盘上这些分片还算不算数"
        DownloadRepository.setSegments(sectionId, DownloadSegmentPlan.toJson(segments))

        val parts = ArrayList<File>(segments.size)
        val span = 1.0f - START_BYTES_BASE
        segments.forEachIndexed { index, segment ->
            val partFile = File(folder, DownloadSegmentPlan.partFileName(index))
            val doneFile = File(folder, DownloadSegmentPlan.partDoneFileName(index))
            parts.add(partFile)
            if (DownloadSegmentPlan.isReusablePart(partFile, doneFile, segment)) {
                Logu.i("DownloadService", "第 ${index + 1}/${segments.size} 段上次已下完，跳过：${partFile.name}")
                return@forEachIndexed
            }
            if (doneFile.exists()) doneFile.delete()
            val segmentState = getString(R.string.text_download_segment, index + 1, segments.size)
            state = segmentState
            setDownloadState(sectionId, segmentState)
            val candidates = DownloadUrlCandidates.of(segment.url, segment.backupUrls)
            val result = downFile(
                candidates, partFile, sectionId,
                START_BYTES_BASE + span * index / segments.size,
                START_BYTES_BASE + span * (index + 1) / segments.size
            )
            if (result != DownloadPathSpec.NORMAL) {
                // 具体原因（HTTP 码等）可能已被 downFileNormal/downFileSpeedSingle 写得更细；
                // 这里只在没有更细原因时补一句"第几段失败"，不覆盖它。
                if (!failReasons.containsKey(sectionId)) {
                    recordFailReason(
                        sectionId,
                        getString(R.string.text_download_fail_segment, index + 1, segments.size)
                    )
                }
                return result
            }
            // 写完才落"完成标记"：Aria2 分片模式会先把文件 setLength 预分配满长度，
            // 只看文件长度会把"刚开头"误判成"已经下完"（见 DownloadSegmentPlan.isReusablePart）
            doneFile.createNewFile()
        }

        val joinState = getString(R.string.text_download_join_segments)
        state = joinState
        setDownloadState(sectionId, joinState)
        return try {
            DownloadSegmentMerger.merge(parts, videoTmp)
            DownloadSegmentPlan.clearTempParts(folder)
            // 清单用完即清：下次重新下载时这些地址/切法都已过期，留着只会误导"能不能复用分片"
            DownloadRepository.setSegments(sectionId, "")
            DownloadPathSpec.NORMAL
        } catch (e: IOException) {
            recordFailReason(sectionId, getString(R.string.text_download_fail_join, e.message ?: ""))
            DownloadPathSpec.ERR_FILE
        }
    }

    /**
     * 下载一个文件，按引擎档位逐级回退：分片 → 单流 → 旧版。
     *
     * 规则见 [DownloadEngineFallbackPolicy]：一次失败就降一级，并在本进程内记住档位，
     * 后面的文件不再先卡一轮；降级之后仍然失败才落盘（下次启动直接从该档位开始）。
     * 暂停与服务销毁不降级——那是用户/系统的决定，不是这条网络不行；磁盘类失败也不降级，
     * 换引擎解决不了写不进去。
     */
    @Throws(IOException::class)
    private fun downFileOnce(
        url: String, file: File, sectionId: Long = -1,
        baseProgress: Float = 0f, endProgress: Float = 1.0f,
        resumeTag: String? = null, taskBudget: DownloadReconnectBudget? = null
    ): Int {
        // 用户手动关掉「启用高速下载模式」：单连接就是他要的引擎，不进回退链。
        if (!Aria2Util.isEnabled()) {
            isSpeedMode = false
            return downFileNormal(url, file, sectionId, baseProgress, endProgress, resumeTag, taskBudget)
        }
        isSpeedMode = true

        val client = httpSession.downloadClient()
        val headers = NetWorkUtil.webHeaders
        val budget = taskBudget ?: reconnectBudgets[sectionId]
        var engine = if (budget?.retryPage == true) DownloadEngineFallbackPolicy.Engine.SINGLE
            else currentEngineLevel()
        // 从分片降到单流时，只强制首个请求从 0 开始，不能让整个单流重试循环禁用续传。
        var degraded = false
        while (true) {
            val segAttempt = SegmentAttempt()
            val result = when (engine) {
                DownloadEngineFallbackPolicy.Engine.SEGMENT ->
                    downFileSpeed(url, file, client, headers, segAttempt, sectionId, baseProgress, endProgress,
                        resumeTag, taskBudget)

                DownloadEngineFallbackPolicy.Engine.SINGLE ->
                    downFileSpeedSingle(url, file, client, headers, -1L, sectionId, baseProgress, endProgress,
                        // 从分片降下来的这次是整文件重下：分片留下的文件是 setLength 出来的稀疏文件，
                        // 拿它的长度当断点只会写出错位字节（续传存档在分片失败时已经清掉）。
                        resumeTag, taskBudget, fromSegment = degraded)

                DownloadEngineFallbackPolicy.Engine.LEGACY ->
                    downFileLegacy(url, file, sectionId, baseProgress, endProgress, resumeTag)
            }
            // 成功、暂停、服务销毁：到此为止，不降级也不重试
            if (result == DownloadPathSpec.NORMAL || result == DownloadPathSpec.ERR_PAUSED ||
                result == DownloadPathSpec.ERR_UNKNOWN
            ) return result
            // 分片线程还没退出：再起一次下载就是两拨线程写同一个文件，只能认这次失败
            // 只有网络类失败才值得换一档引擎重试
            if (result != DownloadPathSpec.ERR_NETWORK) return result
            if (budget?.deferNetworkFailure == true) return result
            if (httpSession.traffic.remainingMs() > 0) return ERR_LIMITED
            // 分片档位这次压根没切到片（小文件 / 不支持 Range）：失败的其实是单连接，
            // 再走一遍单流只是白重下，也不该因此降档
            if (engine == DownloadEngineFallbackPolicy.Engine.SEGMENT && !segAttempt.segmented) return result

            val next = DownloadEngineFallbackPolicy.next(engine) ?: return result
            degradeEngine(engine, next)
            engine = next
            degraded = true
            if (sectionId > 0) {
                setDownloadState(sectionId, getString(
                    if (next == DownloadEngineFallbackPolicy.Engine.LEGACY)
                        R.string.text_download_fallback_legacy
                    else R.string.text_download_fallback_single
                ))
            }
        }
    }

    /**
     * 把分片进度写进续传存档：**先 fsync 数据，再写存档**。
     *
     * 顺序反过来的话，进程被系统杀掉后存档会声称某些字节已经落好，而它们其实还在页缓存里，
     * 下次续传就会跳过这些字节，文件中间留下零字节窟窿——那比"从头下载"坏得多。
     */
    private fun flushSegmentResume(file: File, tag: String, totalSize: Long, shared: SegmentSharedState) {
        if (totalSize <= 0) return
        try {
            java.io.RandomAccessFile(file, "rw").use { it.fd.sync() }
        } catch (e: Exception) {
            Logu.w("DownloadService", "分片数据落盘失败：${file.name} ${e.message}")
        }
        val offsets = LongArray(shared.segments) { shared.progress.get(it) }
        writeResumeRecord(file, DownloadResumePolicy.Record(tag, totalSize, offsets.toList()))
    }

    /**
     * 单连接下载（Aria2 关闭时的入口）。
     *
     * 实体实现已合并到 [downFileSpeedSingle]：这两条路径本来就是一回事（一个 GET 顺序写盘），
     * 分开写只会让断点续传的判定存在两份、迟早走偏。这里只做转发。
     */
    @Throws(IOException::class)
    private fun downFileNormal(url: String, file: File, sectionId: Long = -1,
                               baseProgress: Float = 0f, endProgress: Float = 1.0f,
                               resumeTag: String? = null,
                               taskBudget: DownloadReconnectBudget? = null): Int =
        downFileSpeedSingle(url, file, httpSession.downloadClient(), NetWorkUtil.webHeaders,
            -1L, sectionId, baseProgress, endProgress, resumeTag, taskBudget)

    /**
     * 一次分片档位尝试的痕迹。
     *
     * 只有真的切了片，失败才算"分片失败"，才值得降档：小文件、服务端不给 Range、HEAD 挂了
     * 都会在单连接里下完，那次失败跟分片无关——拿一张封面图的失败去关掉整台机子的高速下载
     * 是明显的错判。
     */
    private class SegmentAttempt {
        var segmented = false
    }

    /**
     * 回退链第一档：分片（高速）下载。
     *
     * 先探一次 Range 支持判断能不能分片。小文件、服务端不支持 Range、探测失败都直接在单连接里下完——
     * 这不算分片失败，不降级（否则每个小封面都会把引擎降一级）。真分片失败时这里不再自己
     * 换成单连接，而是把失败码交回 [downFileOnce]，由它降一档重试并记住这个决定。
     */
    @Throws(IOException::class)
    private fun downFileSpeed(
        url: String, file: File, client: okhttp3.OkHttpClient, headers: ArrayList<String>,
        attempt: SegmentAttempt,
        sectionId: Long = -1, baseProgress: Float = 0f, endProgress: Float = 1.0f,
        resumeTag: String? = null, taskBudget: DownloadReconnectBudget? = null
    ): Int {
        // 这里不再 resetFile：能不能接着写由两个下游各自按续传存档判断（#250/#252/#253）。
        // 无条件清空正是"进度清零重下"的源头——暂停、断网、进程被杀之后，下次一进来就先删文件。
        // 用 `Range: bytes=0-0` 探长度与 Range 支持，不再发 HEAD：B 站 CDN 的两条线都不认 HEAD
        // （主线路 403、备用线路 567），HEAD 探不到就会把每条流都当成「不知道长度、不支持 Range」，
        // 于是永远走单连接、分片形同虚设。探测失败按「不知道长度」处理，退回单连接。
        val (totalSize, supportsRange) = httpSession.probeRange(url)

        if (httpSession.traffic.remainingMs() > 0) return ERR_LIMITED
        return if (!supportsRange || DownloadProgressMath.segmentCount(totalSize, splitLimit) <= 1) {
            // 小文件 / 不支持 Range：这一趟本来就是单连接，失败不算分片失败
            downFileSpeedSingle(url, file, client, headers, totalSize, sectionId, baseProgress, endProgress,
                resumeTag, taskBudget)
        } else {
            attempt.segmented = true
            downFileSpeedSeg(url, file, client, headers, totalSize, sectionId, baseProgress, endProgress, resumeTag)
        }
    }

    /**
     * 单连接下载（带**断线自动重连**）：Aria2 关闭时的唯一实现，也是分片模式失败后的退化路径。
     *
     * 重连语义（26.12.09）：一次尝试因网络原因失败时**不清空文件、不丢断点**，退避后从断点原地重发
     * 同一个请求；断网时先等网络恢复，等不到就按失败结束，不在后台空转。判定与节奏全在
     * [DownloadReconnectPolicy]，这里只负责循环、状态文案，以及让暂停 / 停止在一秒内生效。
     *
     * 重连次数是**任务级**的（26.12.10）：整条任务所有线路 / 引擎档 / 分段 / 音视频流共用一份
     * [DownloadReconnectBudget]——最多 [DownloadReconnectBudget.MAX_RECONNECTS] 次重连、断网等待合计
     * 最多 [DownloadReconnectPolicy.OFFLINE_WAIT_MS]。用尽即落失败态，半成品与断点存档照旧保留——
     * 交给上层换线路，或用户点继续、几天后重新入队时接着下。
     *
     * 每次尝试的续传语义见 [singleAttempt]。
     */
    @Throws(IOException::class)
    private fun downFileSpeedSingle(url: String, file: File, client: okhttp3.OkHttpClient,
                                     headers: ArrayList<String>, totalSize: Long,
                                     sectionId: Long = -1, baseProgress: Float = 0f, endProgress: Float = 1.0f,
                                     resumeTag: String? = null,
                                     taskBudget: DownloadReconnectBudget? = null,
                                     fromSegment: Boolean = false): Int {
        val attempts = DownloadResumePolicy.SingleAttempts(fromSegment)
        val autoReconnect = DownloadReconnectSettings.isEnabled()
        // 带 sectionId 的下载按任务 id 取预算；附件（sectionId <= 0）由调用方显式传进来
        val budget = taskBudget ?: if (sectionId > 0) reconnectBudgets[sectionId] else null
        while (true) {
            val ready = awaitCooldown(sectionId)
            if (ready != DownloadPathSpec.NORMAL) return ready
            val outcome = SingleAttemptOutcome()
            val result = singleAttempt(
                url, file, client, headers, totalSize,
                sectionId, baseProgress, endProgress, resumeTag, outcome, attempts
            )
            // 参考 Bili23-Downloader：本次尝试确实有新数据落盘时，把任务级重连配额归零
            if (budget != null && file.isFile) {
                budget.onProgress(file.length(), file.absolutePath)
            }
            if (budget == null || !budget.canReconnect(autoReconnect, result, outcome.httpStatus)) {
                if (result == DownloadPathSpec.ERR_NETWORK && budget != null && budget.usedReconnects > 0) {
                    Logu.e("DownloadService", "任务已重连 ${budget.usedReconnects} 次仍未成功，放弃：${file.name}")
                }
                return result
            }
            // 断网时先等网络回来：空转重试会在几毫秒内把重连机会烧光，用户还看不到任何原因。
            // 等待时长从任务预算里扣（合计最多一分钟），扣完就按失败结束。
            if (!NetWorkUtil.isNetworkAvailable(this)) {
                val waitMs = budget.remainingOfflineWaitMs()
                if (waitMs <= 0L) {
                    Logu.e("DownloadService", "断网等待预算已用完，本次下载结束：${file.name}")
                    recordFailReason(sectionId, getString(R.string.text_download_reconnect_offline_timeout))
                    return DownloadPathSpec.ERR_NETWORK
                }
                Logu.w("DownloadService", "网络已断开，等待恢复（本次最多 ${waitMs / 1000} 秒）：${file.name}")
                if (sectionId > 0) setDownloadState(sectionId, getString(R.string.text_download_reconnect_offline))
                when (awaitNetwork(sectionId, waitMs, budget)) {
                    WaitOutcome.PAUSED -> return DownloadPathSpec.ERR_PAUSED
                    WaitOutcome.STOPPED -> return DownloadPathSpec.ERR_UNKNOWN
                    WaitOutcome.TIMEOUT -> {
                        Logu.e("DownloadService", "等待网络恢复超时，本次下载结束：${file.name}")
                        recordFailReason(sectionId, getString(R.string.text_download_reconnect_offline_timeout))
                        return DownloadPathSpec.ERR_NETWORK
                    }
                    WaitOutcome.READY -> restoreDownloadingState(sectionId)
                }
            }
            val reconnects = budget.consumeReconnect()
            val delayMs = DownloadReconnectPolicy.delayFor(reconnects)
            Logu.w("DownloadService", "下载中断，$delayMs 毫秒后第 $reconnects/${budget.maxReconnects} 次重连：${file.name}")
            if (sectionId > 0) {
                setDownloadState(
                    sectionId,
                    getString(R.string.text_download_reconnecting, reconnects, budget.maxReconnects)
                )
            }
            when (sleepBeforeReconnect(sectionId, delayMs)) {
                WaitOutcome.PAUSED -> return DownloadPathSpec.ERR_PAUSED
                WaitOutcome.STOPPED -> return DownloadPathSpec.ERR_UNKNOWN
                // 退避本身没有「超时失败」语义，等够了就重试
                WaitOutcome.READY, WaitOutcome.TIMEOUT -> restoreDownloadingState(sectionId)
            }
        }
    }

    /** 重连 / 等网结束后把状态文案改回「下载中」：进度上报不会覆盖 setDownloadState 写进去的文案。 */
    private fun restoreDownloadingState(sectionId: Long) {
        if (sectionId > 0) setDownloadState(sectionId, getString(R.string.text_download_in_progress))
    }

    /**
     * 断网时等网络恢复：每秒查一次，最多 [timeoutMs]；实际等了多久记进 [budget]（任务级合计上限）。
     *
     * 暂停与服务停止优先于等待——用户在等网期间点暂停，要立刻停，不能等满一分钟。
     */
    private fun awaitNetwork(sectionId: Long, timeoutMs: Long, budget: DownloadReconnectBudget): WaitOutcome {
        if (NetWorkUtil.isNetworkAvailable(this)) return WaitOutcome.READY
        var waited = 0L
        while (waited < timeoutMs) {
            if (isPaused(sectionId)) return WaitOutcome.PAUSED
            if (!batchActive) return WaitOutcome.STOPPED
            if (!sleepQuietly(DownloadReconnectPolicy.POLL_INTERVAL_MS)) return WaitOutcome.STOPPED
            waited += DownloadReconnectPolicy.POLL_INTERVAL_MS
            budget.addOfflineWait(DownloadReconnectPolicy.POLL_INTERVAL_MS)
            if (NetWorkUtil.isNetworkAvailable(this)) return WaitOutcome.READY
        }
        return WaitOutcome.TIMEOUT
    }

    /** 重连前的退避等待；期间暂停 / 停止照样一秒内生效。 */
    private fun sleepBeforeReconnect(sectionId: Long, delayMs: Long): WaitOutcome {
        var slept = 0L
        while (slept < delayMs) {
            if (isPaused(sectionId)) return WaitOutcome.PAUSED
            if (!batchActive) return WaitOutcome.STOPPED
            val step = minOf(DownloadReconnectPolicy.POLL_INTERVAL_MS, delayMs - slept)
            if (!sleepQuietly(step)) return WaitOutcome.STOPPED
            slept += step
        }
        return WaitOutcome.READY
    }

    /** 可被中断的睡眠；返回 false 表示线程被中断（服务要停了），调用方应尽快退出。 */
    private fun sleepQuietly(ms: Long): Boolean = try {
        Thread.sleep(ms)
        true
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    /**
     * 一次单连接尝试（不带重连），结果码与 HTTP 状态见 [SingleAttemptOutcome]。
     *
     * 断点续传（反馈 #250/#252/#253）：临时文件旁边有一份 [DownloadResumePolicy] 存档时，按文件长度
     * 算出断点，用 `Range: bytes=<断点>-` 接着下、以追加方式写盘。服务端忽略 Range（回 200 整份文件）
     * 或总长与存档对不上（换线路换了文件）时**立刻清空重下**，绝不把两段不同来源的字节拼在一起。
     *
     * 失败**不删文件**：半成品 + 存档一起留着，换线路重试、用户点继续、几天后重新入队都从断点接着下。
     * 只有不续传的调用（封面 / 字幕 / 多段分片，即 resumeTag == null）才保持老的"失败即删残片"语义。
     */
    @Throws(IOException::class)
    private fun singleAttempt(url: String, file: File, client: okhttp3.OkHttpClient,
                              headers: ArrayList<String>, totalSize: Long,
                              sectionId: Long, baseProgress: Float, endProgress: Float,
                              resumeTag: String?, outcome: SingleAttemptOutcome,
                              attempts: DownloadResumePolicy.SingleAttempts): Int {
        // 1) 续传判定（见 DownloadResumePolicy）：能接上断点就接着写，接不上才清空重来
        val savedRecord = readResumeRecord(file)
        val plan = attempts.plan(savedRecord, resumeTag, file.length())
        if (plan.action == DownloadResumePolicy.Action.COMPLETE) {
            // 文件已经是完整长度：上次下完却停在收尾阶段（替换成品前被系统杀掉）时就是这个状态
            Logu.i("DownloadService", "临时文件已是完整长度，跳过下载：${file.name}（${plan.offset} 字节）")
            clearResumeRecord(file)
            if (sectionId > 0) {
                finishFileProgress(sectionId, plan.offset)
                percent = getDownloadProgress(sectionId)?.progress ?: endProgress
            } else {
                percent = endProgress
            }
            return DownloadPathSpec.NORMAL
        }
        var startBytes = if (plan.action == DownloadResumePolicy.Action.APPEND) plan.offset else 0L
        if (startBytes <= 0L) {
            if (!resetFile(file)) return DownloadPathSpec.ERR_FILE
        } else {
            Logu.i("DownloadService", "断点续传：${file.name} 从 $startBytes 字节接着下")
        }

        // 有界 Range 需要总长：上游没探到（-1）时在这里补一次 1 字节探测，
        // 否则会退回裸 GET，被 CDN 拒成 403/567（见 [DownloadRangeSpec] 的类注释）。
        val knownTotal = if (totalSize > 0L) totalSize else httpSession.probeRange(url).first
        if (httpSession.traffic.remainingMs() > 0) return ERR_LIMITED
        var effectiveTotalSize = -1L
        var etag: String? = null
        var downloaded = startBytes
        var singleResult = DownloadPathSpec.ERR_NETWORK
        try {
            var response: Response
            try {
                response = httpSession.executeGet(url, client, headers, startBytes, knownTotal)
            } catch (e: IOException) {
                Logu.e("DownloadService", "下载连接失败：${file.name}")
                singleResult = DownloadStreamTransfer.failureCode(batchActive, isPaused(sectionId), DownloadPathSpec.ERR_NETWORK)
                return singleResult
            }
            // 记下这次拿到的状态码：重连判定要知道失败在「没连上」还是「服务器明确拒绝」
            outcome.httpStatus = response.code()
            if (startBytes > 0L && (response.isSuccessful || response.code() == 416)) {
                // 续传请求必须落在 206 且总长对得上：200 说明服务端忽略了 Range（整份文件重发），
                // 总长对不上说明这条线路给的是另一个文件。两种都不能接着写，关掉响应、清空、重发一次。
                val rangeTotal = httpSession.contentRangeTotal(response)
                val freshEtag = LegacyMediaDownload.strongEtag(response.header("ETag"))
                val etagMismatch = savedRecord?.etag != null && freshEtag != null && freshEtag != savedRecord.etag
                if (!DownloadResumePolicy.canAppend(response.code(), savedRecord?.total, knownTotal,
                        startBytes, rangeTotal, response.header("Content-Range"), response.body()?.contentLength() ?: -1L) ||
                    etagMismatch) {
                    Logu.w("DownloadService", "续传不可用（HTTP ${response.code()}，总长 $rangeTotal），改为从头下载：${file.name}")
                    try { response.close() } catch (_: Exception) {}
                    if (!resetFile(file)) return DownloadPathSpec.ERR_FILE
                    startBytes = 0L
                    downloaded = 0L
                    try {
                        response = httpSession.executeGet(url, client, headers, 0L, knownTotal)
                    } catch (e: IOException) {
                        Logu.e("DownloadService", "下载连接失败：${file.name}")
                        singleResult = DownloadStreamTransfer.failureCode(batchActive, isPaused(sectionId), DownloadPathSpec.ERR_NETWORK)
                        return singleResult
                    }
                    outcome.httpStatus = response.code()
                }
            }
            response.use {
                if (!response.isSuccessful || response.body() == null) {
                    Logu.e("DownloadService", "下载失败，HTTP ${response.code()}：${file.name}")
                    recordFailReason(sectionId, getString(R.string.text_download_fail_http, response.code()))
                    if (httpSession.traffic.remainingMs() > 0) return ERR_LIMITED
                    if (SegmentDownloadPolicy.rejectStatus(response.code())) return ERR_REJECTED
                    singleResult = DownloadStreamTransfer.failureCode(batchActive, isPaused(sectionId), DownloadPathSpec.ERR_NETWORK)
                    return singleResult
                }
                val body = response.body()!!
                // 206 时 body.contentLength() 只是"剩余长度"，整份文件的总长只能从 Content-Range 里取；
                // 取不到就回落到 HEAD 给的 totalSize（HEAD 也没给就是 -1，走伪进度）。
                effectiveTotalSize = if (response.code() == 206)
                    httpSession.contentRangeTotal(response).takeIf { it > 0 } ?: knownTotal
                else
                    DownloadStreamTransfer.expectedBytes(knownTotal, body.contentLength())
                // 断点存档立刻写下来：进程被系统杀掉（onDestroy 都跑不到）时，恢复就靠它 + 文件长度
                if (response.code() == 206 && ((knownTotal > 0 && effectiveTotalSize != knownTotal) ||
                        !SegmentDownloadPolicy.matches(response.header("Content-Range"), startBytes,
                            effectiveTotalSize - 1, effectiveTotalSize, body.contentLength()))) return ERR_REJECTED
                etag = LegacyMediaDownload.strongEtag(response.header("ETag"))
                    ?.takeIf { startBytes == 0L || it == savedRecord?.etag }
                if (resumeTag != null && effectiveTotalSize > 0) {
                    writeResumeRecord(file, DownloadResumePolicy.Record(resumeTag, effectiveTotalSize, etag = etag))
                }
                val progressGate = DownloadProgressMath.TransferProgressGate(
                    startBytes, android.os.SystemClock.elapsedRealtime())
                var pseudoProgress = 0f
                singleResult = DownloadPathSpec.ERR_FILE // 在 copy() 返回前失败，说明开流/开文件未完成。
                body.byteStream().use { inputStream ->
                    FileOutputStream(file, startBytes > 0L).use { fos ->
                        val transfer = DownloadStreamTransfer.copy(inputStream, fos, effectiveTotalSize,
                            isRunning = { batchActive }, isPaused = { isPaused(sectionId) },
                            onBytesWritten = { total, _ ->
                                downloaded = total
                                val update = progressGate.onBytesWritten(
                                    total, effectiveTotalSize, android.os.SystemClock.elapsedRealtime())
                                if (update != DownloadProgressMath.TransferProgressGate.Update.NONE) {
                                    if (effectiveTotalSize <= 0 && update == DownloadProgressMath.TransferProgressGate.Update.BYTES) {
                                        pseudoProgress = DownloadProgressMath.pseudoProgressStep(pseudoProgress)
                                    }
                                    // 进度与速度都由 store 按真实字节算（见 DownloadSectionBytes）；
                                    // 续传时 total 从断点起算，所以进度接着上次的走，不归零
                                    if (sectionId > 0) {
                                        reportFileProgress(sectionId, getString(R.string.text_download_in_progress),
                                            total, effectiveTotalSize, baseProgress, endProgress, pseudoProgress)
                                        percent = getDownloadProgress(sectionId)?.progress ?: percent
                                    }
                                }
                            },
                            startBytes = startBytes)
                        downloaded = transfer.downloadedBytes
                        singleResult = transfer.code
                    }
                }
            }
        } catch (e: IOException) {
            // 网络读取失败由 copy() 返回 ERR_NETWORK；开文件/关闭异常保留已有失败及暂停语义。
            val errorCode = if (singleResult == DownloadPathSpec.NORMAL) DownloadPathSpec.ERR_FILE else singleResult
            singleResult = DownloadStreamTransfer.failureCode(batchActive, isPaused(sectionId), errorCode)
            Logu.e("DownloadService", "下载文件写入或关闭失败：${file.name}")
        }
        if (singleResult != DownloadPathSpec.NORMAL) {
            if (resumeTag != null) {
                // 半成品留着续传：文件长度就是断点，存档只补上"整份应该多大"
                if (effectiveTotalSize > 0) {
                    writeResumeRecord(file, DownloadResumePolicy.Record(resumeTag, effectiveTotalSize, etag = etag))
                }
            } else if (singleResult != DownloadPathSpec.ERR_PAUSED) {
                // 不续传的调用（封面 / 字幕 / 多段分片）保持老语义：删掉残片，免得被当成完整文件
                try {
                    if (file.exists() && !file.delete()) {
                        Logu.e("DownloadService", "清理未完成下载失败：${file.name}")
                    }
                } catch (e: Exception) {
                    Logu.e("DownloadService", "清理未完成下载异常：${file.name}")
                }
            }
        }
        if (singleResult == DownloadPathSpec.ERR_NETWORK) {
            Logu.e("DownloadService", "下载未完成：${file.name} $downloaded/$effectiveTotalSize")
            // 把"收到/应得字节数"显式报出来：用户报问题时这个数字最有信息量（#87/#90/#250）
            if (effectiveTotalSize > 0 && downloaded < effectiveTotalSize) {
                recordFailReason(sectionId,
                    getString(R.string.text_download_fail_incomplete, downloaded, effectiveTotalSize))
            }
        }
        // 只有读到 EOF 且字节校验通过、文件关闭成功，才把本文件字节并进任务累计量、允许调用方替换成品。
        if (singleResult == DownloadPathSpec.NORMAL) {
            clearResumeRecord(file)
            if (sectionId > 0) {
                finishFileProgress(sectionId, downloaded)
                percent = getDownloadProgress(sectionId)?.progress ?: endProgress
            } else {
                percent = endProgress
            }
        }
        return singleResult
    }

    /** 保留旧版统一网络栈，恢复已校验的顺序断点；不增加重试预算。 */
    private fun downFileLegacy(url: String, file: File, sectionId: Long,
                               baseProgress: Float, endProgress: Float, resumeTag: String?): Int {
        val progressGate = DownloadProgressMath.TransferProgressGate(-1L, android.os.SystemClock.elapsedRealtime())
        var pseudo = 0f
        val result = LegacyMediaDownload.attempt(file, resumeTag,
            fetch = { range, validator ->
                val headers = ArrayList(NetWorkUtil.webHeaders)
                if (range != null && validator != null) {
                    headers.add("Range"); headers.add(range)
                    headers.add("If-Range"); headers.add(validator)
                }
                val reqBuilder = okhttp3.Request.Builder().url(url).get()
                var i = 0
                while (i + 1 < headers.size) {
                    reqBuilder.addHeader(headers[i], headers[i + 1])
                    i += 2
                }
                httpSession.downloadClient().newCall(reqBuilder.build()).execute()
            },
            onHttpError = { code, retryAfter ->
                httpSession.traffic.observe(code, retryAfter)
                recordFailReason(sectionId, getString(R.string.text_download_fail_http, code))
                if (httpSession.traffic.remainingMs() > 0) ERR_LIMITED else DownloadPathSpec.ERR_NETWORK
            },
            isRunning = { batchActive }, isPaused = { isPaused(sectionId) },
            onProgress = { total, expected ->
                val update = progressGate.onBytesWritten(total, expected, android.os.SystemClock.elapsedRealtime())
                if (update != DownloadProgressMath.TransferProgressGate.Update.NONE) {
                    if (expected <= 0 && update == DownloadProgressMath.TransferProgressGate.Update.BYTES) {
                        pseudo = DownloadProgressMath.pseudoProgressStep(pseudo)
                    }
                    if (sectionId > 0) {
                        reportFileProgress(sectionId, getString(R.string.text_download_in_progress),
                            total, expected, baseProgress, endProgress, pseudo)
                        percent = getDownloadProgress(sectionId)?.progress ?: percent
                    }
                }
            })
        if (result.code == DownloadPathSpec.NORMAL) {
            if (sectionId > 0) {
                finishFileProgress(sectionId, result.downloaded)
                percent = getDownloadProgress(sectionId)?.progress ?: endProgress
            } else percent = endProgress
        } else if (result.code == DownloadPathSpec.ERR_NETWORK && result.expected > 0 &&
            result.downloaded < result.expected) {
            Logu.e(TAG, "旧版下载未完成：${file.name} ${result.downloaded}/${result.expected}")
            recordFailReason(sectionId,
                getString(R.string.text_download_fail_incomplete, result.downloaded, result.expected))
        }
        return result.code
    }

    @Throws(IOException::class)
    private fun downFileSpeedSeg(url: String, file: File, client: okhttp3.OkHttpClient,
                                  headers: ArrayList<String>, totalSize: Long,
                                  sectionId: Long = -1, baseProgress: Float = 0f, endProgress: Float = 1.0f,
                                  resumeTag: String? = null): Int {
        // 动态分片：约每 2MB 一片，上限受用户配置的分片数约束
        val segments = DownloadProgressMath.segmentCount(totalSize, splitLimit)
        val segmentLen = DownloadProgressMath.segmentLen(totalSize, segments)
        // 续传：只有"文件已经是预分配好的整长"时才敢信存档里的逐片进度——
        // 文件被删/被清缓存后 setLength 只会补出一片空洞，照着旧进度写就会留下一段零字节窟窿。
        val resumeOffsets = if (resumeTag != null && file.length() == totalSize)
            DownloadResumePolicy.segmentOffsets(readResumeRecord(file), resumeTag, totalSize, segments)
        else null

        // 预分配整个文件长度：分片线程各自 seek 到自己的区间写入，不预分配就无从随机写。
        java.io.RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(totalSize)
        }

        val shared = SegmentSharedState(segments, totalSize)
        if (resumeOffsets != null) {
            shared.seed(resumeOffsets)
            Logu.i("DownloadService", "分片断点续传：${file.name} 已有 ${resumeOffsets.sum()} / $totalSize 字节")
        }

        val threads = java.util.ArrayList<Thread>(segments)

        for (i in 0 until segments) {
            val segmentRange = DownloadProgressMath.segmentRange(i, segments, totalSize, segmentLen)
            val start = segmentRange.first
            val end = segmentRange.last
            val idx = i

            val thread = Thread({
                downloadSegment(url, file, client, headers, start, end, idx, sectionId, shared)
            }, "DL-Segment-$idx")
            threads.add(thread)
            thread.start()
        }
        Logu.d("DownloadService", "分片下载开始：$segments 片 / $totalSize 字节：${file.name}")

        // 轮询进度，直到全部分片结束、失败、暂停、停滞或取消
        var stalled = false
        // 上次把逐片进度落进续传存档的时刻与字节数（每 10 秒且有新写入时刷盘；暂停/退出/收尾仍立即落盘）
        var lastResumeFlush = 0L
        var lastFlushedBytes = 0L
        while (completedSegments(threads) < segments && batchActive && !shared.anyFailed.get() && !isPaused(sectionId)) {
            // #786：单片迟迟未出字节并不等于整个下载停滞。其他分片仍在写入时，
            // 让慢分片继续走自身的请求超时和重试；整个下载无进度时仍取消在飞 Call 并回退。
            // 真实 Range / HTTP / 重试失败照旧处理，不能为保速度放宽完整性校验。
            if (shared.stalled(threads)) {
                stalled = true
                Logu.e("DownloadService", "分片下载停滞 ${SegmentDownloadPolicy.STALL_TIMEOUT_MS}ms，改用单连接：${file.name}")
                break
            }
            val downloadedNow = shared.totalDownloaded.get()
            if (sectionId > 0) {
                reportFileProgress(sectionId, getString(R.string.text_download_in_progress),
                    downloadedNow, totalSize, baseProgress, endProgress, 0f)
                percent = getDownloadProgress(sectionId)?.progress ?: percent
            } else {
                percent = DownloadProgressMath.progressForBytes(downloadedNow, totalSize, baseProgress, endProgress)
            }

            // 每约 10 秒（且有新写入）把逐片进度落进续传存档：兼顾进程被强杀时的续传能力与手表闪存 fsync 开销。
            val nowMs = System.currentTimeMillis()
            if (resumeTag != null && downloadedNow > lastFlushedBytes && nowMs - lastResumeFlush >= 10_000L) {
                lastResumeFlush = nowMs
                lastFlushedBytes = downloadedNow
                flushSegmentResume(file, resumeTag, totalSize, shared)
            }

            try {
                Thread.sleep(200)
            } catch (ignored: InterruptedException) {
            }
        }

        // 没收齐就退出轮询（停滞 / 失败 / 暂停 / 服务销毁）：先把分片线程彻底停掉。
        // 用 cancel() 而不是干等：阻塞中的 socket 读只有取消能立刻打断。
        val needAbort = stalled || shared.anyFailed.get() || !batchActive || isPaused(sectionId)
        if (needAbort) shared.abort()

        // 等待线程结束（带超时），避免遗留写盘。
        // 超时是"整批分片"的总预算而不是每个线程各 30s（审计 M11-g）：
        // 原来逐个 t.join(30000)，32 个分片最坏会阻塞 16 分钟。
        // 取消场景只给 3s（线程还在写就不能重下），正常收尾仍是 30s。
        val joinBudget = if (needAbort) SegmentDownloadPolicy.ABORT_JOIN_TIMEOUT_MS
                         else SegmentDownloadPolicy.FINISH_JOIN_TIMEOUT_MS
        val joinDeadline = System.currentTimeMillis() + joinBudget
        for (t in threads) {
            val remain = joinDeadline - System.currentTimeMillis()
            if (remain <= 0) break
            try {
                t.join(remain)
            } catch (ignored: InterruptedException) {
            }
        }

        // 用户暂停：把逐片进度落盘后返回暂停信号，下次从原处接着下、不回退重下（#252）
        if (isPaused(sectionId)) {
            if (resumeTag != null) flushSegmentResume(file, resumeTag, totalSize, shared)
            return DownloadPathSpec.ERR_PAUSED
        }
        // 本实例已销毁，不必再走单连接重下。
        if (!batchActive) {
            if (resumeTag != null) flushSegmentResume(file, resumeTag, totalSize, shared)
            return DownloadPathSpec.ERR_UNKNOWN
        }
        // 分片线程没能在预算内退出：绝不能起单线程重下，两拨线程写同一个文件必然损坏。
        // 宁可这次任务失败（上层会清掉进度映射并置 error），也不要写出一份坏文件。
        if (threads.any { it.isAlive }) {
            Logu.e("DownloadService", "分片线程 ${joinBudget}ms 内未退出，放弃本次下载：${file.name}")
            // 用哨兵而不是 ERR_NETWORK：后者会让回退链再起一次下载，两拨线程写同一个文件
            return ERR_ABANDON
        }

        // 完整性校验：任一分片失败、Range 不可用、停滞、下载字节不足、或落盘尺寸与总长不符都算
        // 失败。最后那项（file.length()）是兜底：`setLength` 在某些 FUSE/exFAT 存储上可能静默
        // 失败，此时即使每片都写满 expectLen，文件的实际尺寸也未必对。
        //
        // 这里不再自己换成单连接重下（那是回退链的事，见 [downFileOnce]）：只清掉续传存档、把
        // "这次分片没成"作为 ERR_NETWORK 交回去，由链决定降到单流还是旧版，并把降级记下来。
        // 不用回滚任何计数：分片阶段的字节只是"在飞量"，只有 finishFileProgress() 才会把它并进
        // 任务累计量（见 DownloadSectionBytes），所以重下不会把同一批字节算两遍。
        // 存档必须清掉：setLength 出来的稀疏文件不能当"已下字节"用——单连接是按顺序追加写的，
        // 拿它续传只会得到一份错位文件，回退仍然是整文件重下。
        if (shared.limited.get() || shared.rejected.get() != 0) {
            if (resumeTag != null) flushSegmentResume(file, resumeTag, totalSize, shared)
            if (shared.limited.get()) return ERR_LIMITED
            recordFailReason(sectionId, getString(R.string.text_download_fail_http, shared.rejected.get()))
            return ERR_REJECTED
        }
        if (stalled || shared.rangeUnsupported.get() || shared.anyFailed.get() ||
            shared.totalDownloaded.get() < totalSize || file.length() != totalSize
        ) {
            if (SegmentDownloadPolicy.shouldDisableSegmentMode(shared.rangeUnsupported.get(), stalled)) {
                Logu.e("DownloadService", "分片在这条网络上不可用（Range 不可用或链路停滞）：${file.name}")
            }
            clearResumeRecord(file)
            return DownloadPathSpec.ERR_NETWORK
        }

        val segResult = if (batchActive) DownloadPathSpec.NORMAL else DownloadPathSpec.ERR_UNKNOWN
        // 分片全部写完：把这个文件的实际字节并进任务累计量
        if (segResult == DownloadPathSpec.NORMAL) {
            clearResumeRecord(file)
            if (sectionId > 0) {
                finishFileProgress(sectionId, totalSize)
                percent = getDownloadProgress(sectionId)?.progress ?: endProgress
            }
        }
        return segResult
    }

    /**
     * 一次分片下载的线程间共享状态。
     * 只放必须跨线程共享的原子量与并发容器，避免把 Service 的实例字段牵进分片线程。
     */
    private class SegmentSharedState(val segments: Int, val totalSize: Long) {
        val limited = java.util.concurrent.atomic.AtomicBoolean(false)
        val rejected = java.util.concurrent.atomic.AtomicInteger(0)
        /** 全部分片累计写入的字节（含续传起点；重试从断点接着写，不再回滚）。 */
        val totalDownloaded = java.util.concurrent.atomic.AtomicLong(0)

        /** 任一分片 3 次重试都拿不到完整数据。 */
        val anyFailed = java.util.concurrent.atomic.AtomicBoolean(false)

        /** 服务端忽略 Range（返回 200 全量，或 Content-Range 与请求分片对不上）。 */
        val rangeUnsupported = java.util.concurrent.atomic.AtomicBoolean(false)

        /** 看门狗判定停滞、或用户暂停 / 服务销毁：分片线程据此尽快退出。 */
        val aborted = java.util.concurrent.atomic.AtomicBoolean(false)

        /** 每个分片当前在飞的 Call，卡住时 cancel() 能立刻打断阻塞中的 socket 读。 */
        val calls = java.util.concurrent.CopyOnWriteArrayList<okhttp3.Call>()

        /** 任一分片仍写入字节就续期；睡眠、墙钟调整不会造成时钟倒退。 */
        private val watchdog = SegmentDownloadPolicy.ProgressWatchdog(android.os.SystemClock.elapsedRealtime())

        /**
         * 每个分片**已经落盘**的字节数。既是续传的起点，也是失败重试的起点：
         * 写进文件的字节是真的在文件里了，重试接着往下写，不再整片重下（#250/#252）。
         */
        val progress = java.util.concurrent.atomic.AtomicLongArray(segments)

        /** 续传起点：把上次已经落盘的逐片字节装进来，并把它们算进总量（否则永远凑不满 totalSize）。 */
        fun seed(offsets: LongArray) {
            for (i in 0 until segments) {
                val value = if (i < offsets.size) offsets[i].coerceAtLeast(0L) else 0L
                progress.set(i, value)
                if (value > 0) totalDownloaded.addAndGet(value)
            }
        }

        fun markByte() {
            watchdog.markByte(android.os.SystemClock.elapsedRealtime())
        }

        /** 先置 aborted 再取消在飞请求：分片线程看到 aborted 就不会把取消当成"该重试"。 */
        fun abort() {
            aborted.set(true)
            for (call in calls) {
                try {
                    call.cancel()
                } catch (_: Exception) {
                }
            }
        }

        /** 有分片仍在运行，但整个下载超过看门狗预算没有新字节。 */
        fun stalled(threads: List<Thread>): Boolean =
            watchdog.hasStalled(android.os.SystemClock.elapsedRealtime(), threads.any { it.isAlive })
    }

    /**
     * 下载单个分片（参考 Bili23-Downloader：最多重试 5 次，有字节推进不计入重试次数）。
     *
     * 起点取 [SegmentSharedState.progress] 里"本片已落盘字节"，而不是固定从分片起点开始：
     * 续传（存档里记着的进度）与同一次运行内的失败重试都从那里接着写，
     * 已经写进文件的字节不再重下一遍。
     */
    private fun downloadSegment(url: String, file: File, client: okhttp3.OkHttpClient,
                                headers: ArrayList<String>, start: Long, end: Long, idx: Int,
                                sectionId: Long,
                                shared: SegmentSharedState) {
        val segmentTotal = end - start + 1
        val limit = if (reconnectBudgets[sectionId]?.deferNetworkFailure == true) 1 else 5
        val maxRounds = 64
        var attempts = 0
        var rounds = 0
        while (attempts < limit && rounds < maxRounds && batchActive && !shared.anyFailed.get() && !isPaused(sectionId) && !shared.aborted.get()) {
            rounds++
            if (httpSession.traffic.remainingMs() > 0) {
                shared.limited.set(true)
                shared.anyFailed.set(true)
                return
            }
            val begin = shared.progress.get(idx)
            // 本片已经满了（续传存档里就是完整的）：直接当成功返回，别白下一个字节
            if (begin >= segmentTotal) return
            val from = start + begin
            val expectLen = segmentTotal - begin
            var written = 0L
            var ok = false
            var call: okhttp3.Call? = null
            try {
                val reqBuilder = okhttp3.Request.Builder()
                    .url(url)
                    .header("Range", "bytes=$from-$end")
                    .get()
                var j = 0
                while (j < headers.size) {
                    reqBuilder.addHeader(headers[j], headers[j + 1])
                    j += 2
                }
                val newCall = client.newCall(reqBuilder.build())
                call = newCall
                shared.calls.add(newCall)
                // 加入在飞列表后再查一次 aborted：取消方可能刚好在上一步扫过列表，
                // 漏掉这条请求就会白等到读超时。
                if (shared.aborted.get()) newCall.cancel()
                newCall.execute().use { resp ->
                    // 服务端忽略 Range 会回 200 + 整个文件：此时绝不能按分片读，
                    // 否则每片都把整个文件读一遍（5 片 = 5 倍流量），慢网下看起来就是下载不动。
                    if (SegmentDownloadPolicy.rejectStatus(resp.code()) ||
                        (!resp.isSuccessful && httpSession.traffic.remainingMs() > 0)) {
                        if (httpSession.traffic.remainingMs() > 0) shared.limited.set(true)
                        shared.rejected.compareAndSet(0, resp.code())
                        shared.anyFailed.set(true)
                        return
                    }
                    if (SegmentDownloadPolicy.isRangeIgnored(resp.code())) {
                        shared.rangeUnsupported.set(true)
                        throw IOException("服务器忽略 Range（HTTP 200）")
                    }
                    if (!resp.isSuccessful || resp.body() == null) throw IOException("HTTP ${resp.code()}")
                    // 分片响应必须是 206：不是 206 就说明拿到的不是我们要的那一段。
                    if (!SegmentDownloadPolicy.isPartialContent(resp.code())) throw IOException("HTTP ${resp.code()}")
                    if (!SegmentDownloadPolicy.matches(resp.header("Content-Range"), from, end,
                            shared.totalSize, resp.body()!!.contentLength())) {
                        shared.rangeUnsupported.set(true)
                        throw IOException("Content-Range 与请求的分片不符")
                    }
                    val buffer = ByteArray(65536)
                    resp.body()!!.byteStream().use { inputStream ->
                        java.io.RandomAccessFile(file, "rw").use { rafInner ->
                            rafInner.seek(from)
                            while (written < expectLen && batchActive && !isPaused(sectionId) && !shared.aborted.get()) {
                                val read = inputStream.read(buffer)
                                if (read == -1) break
                                // 只写本片范围内的字节：服务端若超出 Range 多发了数据，
                                // 多出来的部分绝不能覆盖下一片已经写好的内容。
                                val toWrite = if (read.toLong() > expectLen - written) (expectLen - written).toInt() else read
                                if (toWrite <= 0) break
                                rafInner.write(buffer, 0, toWrite)
                                written += toWrite
                                // 分片内**逐块**计入进度，而不是等整片写完才加一次（审计 A2）：
                                // 2MB 一片时整片完成前进度纹丝不动，进度条就是 2MB 一跳，
                                // 剩余时间也跟着虚高。
                                shared.totalDownloaded.addAndGet(toWrite.toLong())
                                shared.progress.addAndGet(idx, toWrite.toLong())
                                shared.markByte()
                            }
                        }
                    }
                }
                ok = batchActive && written == expectLen && !shared.aborted.get()
            } catch (e: Exception) {
                ok = false
                // 分片失败原因必须留痕：不看日志的话，"服务端忽略 Range / 区间对不上"
                // 只表现为"多线程慢、退回单连接"，根本查不出来。
                if (written == 0L && attempts == limit - 1) {
                    Logu.e("DownloadService", "分片 $idx（$from-$end）$limit 次尝试失败：${e.message}")
                }
            } finally {
                call?.let { shared.calls.remove(it) }
            }
            if (ok) {
                // 字节已在循环里逐块计入 totalDownloaded / progress，这里不能再加一次
                return
            }
            // Range 被判不可用或整体已中止时，重试没有任何意义
            if (shared.rangeUnsupported.get() || shared.aborted.get()) break
            // 参考 Bili23-Downloader：本轮确实推进了断点就不耗重试次数，直接带新 Range 续传
            if (written > 0L) {
                continue
            }
            attempts++
            if (attempts < limit) {
                try {
                    Thread.sleep(DownloadReconnectPolicy.delayFor(attempts) + idx * 100L)
                } catch (ignored: InterruptedException) {
                }
            }
        }
        // 暂停 / 整体中止直接返回，不标记失败（避免整体回退重下被误判为"分片失败"）
        if (isPaused(sectionId) || shared.aborted.get()) return
        shared.anyFailed.set(true)
    }

    /** 已结束的分片线程数（用于进度轮询退出条件）。 */
    private fun completedSegments(threads: java.util.ArrayList<Thread>): Int {
        var n = 0
        for (t in threads) if (!t.isAlive) n++
        return n
    }

    override fun onDestroy() {
        Logu.d("结束")

        mainHandler.removeCallbacksAndMessages(null)
        try {
            SharedPreferencesUtil.getSharedPreferences()
                ?.unregisterOnSharedPreferenceChangeListener(notificationPrefListener)
        } catch (_: Throwable) {
        }
        foregrounded = false
        toastTimer?.cancel()
        toastTimer = null
        notifier.stopNotifyProgress()

        // 正常收尾已释放本批次。此时即使下一个 start 尚未收到 onStartCommand，
        // 也不能再动进程共享的 started、section 和进度。
        synchronized(Companion) {
            val interrupted = currentBatch
            currentBatch = null
            if (batches.destroy(interrupted)) clearBatchState()
        }
        super.onDestroy()
    }

    /** 只由成功取得退出权的主线程调用，在下一次 onStartCommand 之前完成共享状态清理。 */
    private fun clearBatchState() {
        percent = -1f
        state = null
        getDownloadProgressMap().clear()
        // 收尾通知要不要响取决于本批次失败了几条（反馈 #468）：必须在这里先取走，
        // 下一行就把统计清零了，等 notifyExit 时已经读不到。
        val failCount = batchStats.failed
        batchStats.reset()
        DownloadProgressStore.resetBatchState()
        activeDownloadsCount = 0

        Logu.d("退出下载服务")
        val interrupted = section ?: return
        section = null
        val abnormal = exitCode != DownloadPathSpec.NORMAL
        // 旧调度器及并行写者退出后再清理，下一批的恢复在此之后；主线程不等写者，也不查库或读目录。
        batchQueue.execute {
            if (abnormal) {
                val id = interrupted.id
                // 只复位仍在「下载中」的行，绝不重跑已失败或暂停的任务。
                if (DownloadRepository.getState(id) == "downloading") {
                    DownloadRepository.setState(id, "none")
                }
                // 只摘掉 .DOWNLOADING 标记，不能删整个任务目录：上次成品和可续传的半成品都要保留。
                cleanFailedResidue(if (interrupted.partCount > 0) interrupted.peekPath() else interrupted.getPath())
            }
            refreshDownloadList()
        }
        // notifyExit 会撤掉共用的前台通知，不能留给异步清理线程跨批次撤销。
        if (!groupedNotices.onlyGroups()) {
            notifier.notifyExit(exitMessage ?: getString(R.string.text_download_service_exit), failCount)
        }
    }
}
