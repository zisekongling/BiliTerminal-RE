package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.api.FavoriteApi
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import java.io.Serializable
import kotlin.random.Random

/**
 * 听歌队列的来源类型。
 *
 * 用于按列表隔离断点续播（每个收藏夹 / 缓存文件夹 / 合集独立记住上次听到哪首哪秒），
 * 以及决定队列页的标题文案与后台自动续拉分页能力。
 */
enum class AudioSourceType(val storageValue: String) {
    FAVORITE("favorite"),
    LOCAL_FOLDER("local_folder"),
    COLLECTION("collection"),
    VIDEO_PAGES("video_pages"),
    SINGLE("single");

    companion object {
        fun fromStorage(value: String?): AudioSourceType =
            entries.firstOrNull { it.storageValue == value } ?: SINGLE
    }
}

/**
 * 一首可进入听歌队列的曲目（在线稿件 / 分P / 合集集 / 音频区 au / 本地缓存音频或视频）。
 *
 * 与「虚拟合集两层树」的关系：
 * - 根层条目若是本地多P缓存，[subTracks] 直接带上各分P（本地无服务端可查）；
 * - 根层条目若是在线多P或属于某个真实合集，起播/拉取 `VideoInfo` 后再按需补填
 *   [enterableLabel] / [enterableKind]，点「进入分P / 进入合集」时再切换进子层。
 *
 * 音频区 au 曲目只填 [audioSid]（可附带展示用元数据），[aid]/[cid] 对应的视频稿件信息不得用于取流。
 */
data class AudioTrack(
    val aid: Long = 0L,
    val cid: Long = 0L,
    val bvid: String = "",
    val title: String = "",
    val artist: String = "",
    val cover: String = "",
    val durationSec: Int = 0,
    /** 本地可直接播放的文件路径（优先纯音频 `audio.m4a`，其次本地视频走 `vn=1` 仅解码音频）。 */
    val localAudioPath: String = "",
    /** 本地缓存条目目录（用于离线字幕/歌词查找）。 */
    val localMediaDir: String = "",
    /** 本地缓存是否为只读外部分支（只读时不向对方目录写回任何进度/文件）。 */
    val localReadOnly: Boolean = false,
    /** 收藏夹资源类型（2=视频稿件，21=视频合集）。 */
    val favType: Int = 2,
    /** 本地多P预组装子层；在线条目留空、按需进入时加载。 */
    val subTracks: List<AudioTrack> = emptyList(),
    /** 队列页顶部可进入子层的提示（空串表示无可进入子层）。 */
    val enterableLabel: String = "",
    /** 子层类型：0=无，1=分P，2=在线合集，3=本地分P。 */
    val enterableKind: Int = ENTERABLE_NONE,
    /** B 站音频区 auid（au{数字}）；大于 0 时整首按音频区接口解析、取流与加载歌词。 */
    val audioSid: Long = 0L
) : Serializable {

    val isLocal: Boolean get() = localAudioPath.isNotEmpty()
    /** 收藏卡的 id 是多类型资源号。兼容只有 type=12 和资源号的队列，不把它猜成视频。 */
    val effectiveAudioSid: Long get() = when {
        audioSid > 0L -> audioSid
        favType == FavoriteApi.FAV_TYPE_AUDIO -> aid.coerceAtLeast(0L)
        else -> 0L
    }
    val isAu: Boolean get() = effectiveAudioSid > 0L

    /** 当前播放对象能否代表视频稿件执行操作。旧队列里 AU 可能同时带 aid，不能据此操作同号视频。 */
    val videoActionAid: Long? get() = aid.takeIf { !isAu && it > 0L }
    /** 已落盘的本地稿件仍可收藏/点赞，但不重复走视频音轨下载。 */
    val videoDownloadAid: Long? get() = if (isLocal) null else videoActionAid

    /** 用于断点匹配与去重的稳定标识。 */
    fun stableKey(): String = when {
        localAudioPath.isNotEmpty() -> "local:$localAudioPath"
        isAu -> "au:$effectiveAudioSid"
        aid > 0L && cid > 0L -> "bili:$aid:$cid"
        aid > 0L -> "aid:$aid"
        bvid.isNotEmpty() -> "bvid:$bvid"
        else -> "title:$title"
    }

    /** 预缓存文件主键：cid 优先（URL 会过期，cid 不会），本地文件不走网络预缓存。 */
    fun cacheKey(): String = when {
        isLocal -> ""
        isAu -> "au_$effectiveAudioSid"
        cid > 0L -> "cid_$cid"
        aid > 0L -> "aid_$aid"
        else -> ""
    }

    companion object {
        private const val serialVersionUID = 1L

        const val ENTERABLE_NONE = 0
        const val ENTERABLE_ONLINE_PAGES = 1
        const val ENTERABLE_ONLINE_COLLECTION = 2
        const val ENTERABLE_LOCAL_PAGES = 3
    }
}

/**
 * 听歌列表来源描述（附带在线收藏夹后台续拉分页所需的参数）。
 */
data class AudioPlaylistSource(
    val sourceType: AudioSourceType,
    val sourceKey: String,
    val title: String,
    val mediaId: Long = 0L,
    val favOrder: String = "mtime",
    val favKeyword: String = "",
    val nextPage: Int = 2,
    val hasMore: Boolean = false
) : Serializable {
    companion object {
        private const val serialVersionUID = 1L

        fun favorite(
            mediaId: Long,
            title: String,
            order: String = "mtime",
            keyword: String = "",
            nextPage: Int = 2,
            hasMore: Boolean = false
        ): AudioPlaylistSource = AudioPlaylistSource(
            sourceType = AudioSourceType.FAVORITE,
            sourceKey = "fav_$mediaId",
            title = title,
            mediaId = mediaId,
            favOrder = order,
            favKeyword = keyword,
            nextPage = nextPage,
            hasMore = hasMore
        )

        fun localFolder(folderName: String, audioOnlyFilter: Boolean): AudioPlaylistSource = AudioPlaylistSource(
            sourceType = AudioSourceType.LOCAL_FOLDER,
            sourceKey = "local_${if (audioOnlyFilter) "audio_" else "all_"}$folderName",
            title = folderName
        )

        fun collection(seasonId: Long, title: String): AudioPlaylistSource = AudioPlaylistSource(
            sourceType = AudioSourceType.COLLECTION,
            sourceKey = "season_$seasonId",
            title = title
        )

        fun videoPages(aid: Long, title: String): AudioPlaylistSource = AudioPlaylistSource(
            sourceType = AudioSourceType.VIDEO_PAGES,
            sourceKey = "video_$aid",
            title = title
        )

        fun single(aid: Long, title: String): AudioPlaylistSource = AudioPlaylistSource(
            sourceType = AudioSourceType.SINGLE,
            sourceKey = "single_$aid",
            title = title
        )

        fun singleAudio(sid: Long, title: String): AudioPlaylistSource = AudioPlaylistSource(
            sourceType = AudioSourceType.SINGLE,
            sourceKey = "audio_$sid",
            title = title
        )
    }
}

/** 一次切歌动作的计算结果。 */
data class AudioTreeStep(
    val track: AudioTrack,
    val replayCurrent: Boolean = false,
    val exitedNestedLayer: Boolean = false
)

/**
 * 支持「虚拟合集两层目录树」的纯逻辑听歌队列引擎（零 Android 依赖，可完整 JVM 单测）。
 *
 * 目录树语义完全对齐本仓库既有的虚拟合集交互：
 * ```
 * 根目录（收藏夹 / 本地缓存文件夹 / 合集）
 * ├── 单曲 / 单视频
 * ├── 多P视频 ──[手动进入]──> 分P子层（播完自动弹回根目录继续下一首）
 * └── 合集     ──[手动进入]──> 合集子层（播完自动弹回根目录继续下一首）
 * ```
 *
 * 相比参考仓库（扁平列表）的核心优势：
 * 1. 保留两层进出而不被 100 讲课程冲掉后续收藏夹歌曲；
 * 2. 支持在线收藏夹后台自动续拉后续分页，随机模式下平滑追加且不打乱已播历史；
 * 3. 支持「下一首插队」「从队列移除」「历史栈上一首原路返回」；
 * 4. 顺序 / 倒序 / 随机（固定 seed）/ 单曲循环 四种模式均在根目录与子层一致生效。
 */
class AudioPlaylistTree(
    rootTracks: List<AudioTrack>,
    startIndex: Int = 0,
    val source: AudioPlaylistSource,
    mode: PlayQueueMode = PlayQueueMode.SEQUENTIAL,
    val seed: Long = System.currentTimeMillis()
) {
    private val rootList = ArrayList<AudioTrack>(rootTracks)
    private var rootIndex: Int = if (rootList.isEmpty()) -1 else startIndex.coerceIn(0, rootList.lastIndex)

    private var nestedList: MutableList<AudioTrack>? = null
    private var nestedTitle: String = ""
    private var nestedIndex: Int = -1
    private var nestedParentRootIndex: Int = -1

    var mode: PlayQueueMode = mode
        private set

    private var rootShuffleOrder: MutableList<Int> = buildShuffleOrder(rootList.size, seed, rootIndex)
    private var rootShuffleCursor: Int = 0
    private val rootHistory = ArrayList<Int>()

    private var nestedShuffleOrder: MutableList<Int> = ArrayList()
    private var nestedShuffleCursor: Int = 0
    private val nestedHistory = ArrayList<Int>()

    /** 用户通过「下一首播放」插队的待播曲目栈（FIFO）。 */
    private val upNextQueue = ArrayList<AudioTrack>()

    val isInNestedLayer: Boolean get() = nestedList != null
    val currentLayerTitle: String get() = if (isInNestedLayer) nestedTitle else source.title
    val currentLayerTracks: List<AudioTrack> get() = (nestedList ?: rootList).toList()
    fun rootTracksSnapshot(): List<AudioTrack> = rootList.toList()
    val rootCurrentIndex: Int get() = rootIndex
    val currentIndex: Int get() = if (isInNestedLayer) nestedIndex else rootIndex
    val currentLayerSize: Int get() = (nestedList ?: rootList).size
    val rootSize: Int get() = rootList.size
    val upNextCount: Int get() = upNextQueue.size

    fun isEmpty(): Boolean = currentLayerSize == 0

    fun current(): AudioTrack? {
        val list = nestedList ?: rootList
        val idx = if (isInNestedLayer) nestedIndex else rootIndex
        return list.getOrNull(idx)
    }

    /** 预测下一首（供预取/预缓存使用，不修改任何状态）。 */
    fun peekNext(auto: Boolean = true): AudioTrack? {
        if (upNextQueue.isNotEmpty()) return upNextQueue.first()
        if (isInNestedLayer) {
            val nList = nestedList ?: return null
            if (mode == PlayQueueMode.REPEAT_ONE && auto) return nList.getOrNull(nestedIndex)
            val nextIdx = computeNextIndex(nList.size, nestedIndex, mode, nestedShuffleOrder, nestedShuffleCursor, auto)
            if (nextIdx >= 0) return nList.getOrNull(nextIdx)
            // 子层播完将弹回根目录的下一首
            val rootNext = computeNextIndex(rootList.size, nestedParentRootIndex, mode, rootShuffleOrder, rootShuffleCursor, auto)
            return if (rootNext >= 0) rootList.getOrNull(rootNext) else null
        } else {
            if (mode == PlayQueueMode.REPEAT_ONE && auto) return rootList.getOrNull(rootIndex)
            val nextIdx = computeNextIndex(rootList.size, rootIndex, mode, rootShuffleOrder, rootShuffleCursor, auto)
            return if (nextIdx >= 0) rootList.getOrNull(nextIdx) else null
        }
    }

    fun canNext(auto: Boolean = false): Boolean = peekNext(auto) != null

    fun canPrevious(): Boolean {
        if (isInNestedLayer) {
            val nList = nestedList ?: return false
            if (nestedHistory.isNotEmpty()) return true
            return computePrevIndex(nList.size, nestedIndex, mode, nestedShuffleOrder, nestedShuffleCursor) >= 0
        }
        if (rootHistory.isNotEmpty()) return true
        return computePrevIndex(rootList.size, rootIndex, mode, rootShuffleOrder, rootShuffleCursor) >= 0
    }

    /** 切换播放模式，并保持当前曲目打头。 */
    fun setMode(newMode: PlayQueueMode) {
        if (mode == newMode) return
        mode = newMode
        if (newMode == PlayQueueMode.SHUFFLE) {
            if (rootList.isNotEmpty()) {
                rootShuffleOrder = buildShuffleOrder(rootList.size, seed, rootIndex)
                rootShuffleCursor = 0
            }
            val nList = nestedList
            if (nList != null && nList.isNotEmpty()) {
                nestedShuffleOrder = buildShuffleOrder(nList.size, seed xor 0x5A5A5A5AL, nestedIndex)
                nestedShuffleCursor = 0
            }
        }
    }

    fun cycleMode(): PlayQueueMode {
        val next = mode.cycle()
        setMode(next)
        return next
    }

    /** 推进到下一首；[auto] 表示曲目自然播完自动切歌。 */
    fun advance(auto: Boolean): AudioTreeStep? {
        if (isEmpty()) return null
        // 手动切歌或自然播完（非单曲循环）优先消费「下一首插队」
        if (upNextQueue.isNotEmpty() && !(auto && mode == PlayQueueMode.REPEAT_ONE)) {
            val queued = upNextQueue.removeAt(0)
            // 如果队列中正好有这首歌，顺带把光标移过去；否则把它插到当前位置后面
            val list = nestedList ?: rootList
            val existing = list.indexOfFirst { it.stableKey() == queued.stableKey() }
            if (existing >= 0) {
                val jumped = jumpTo(existing)
                if (jumped != null) return AudioTreeStep(jumped)
            } else {
                val insertAt = (currentIndex + 1).coerceIn(0, list.size)
                list.add(insertAt, queued)
                rebuildShuffleKeepingCurrent()
                val jumped = jumpTo(insertAt)
                if (jumped != null) return AudioTreeStep(jumped)
            }
        }

        if (isInNestedLayer) {
            val nList = nestedList ?: return null
            if (auto && mode == PlayQueueMode.REPEAT_ONE) {
                val cur = nList.getOrNull(nestedIndex) ?: return null
                return AudioTreeStep(cur, replayCurrent = true)
            }
            val nextIdx = computeNextIndex(nList.size, nestedIndex, mode, nestedShuffleOrder, nestedShuffleCursor, auto)
            if (nextIdx >= 0) {
                pushHistory(nestedHistory, nestedIndex)
                nestedIndex = nextIdx
                if (mode == PlayQueueMode.SHUFFLE && nestedShuffleCursor + 1 < nestedShuffleOrder.size) {
                    nestedShuffleCursor++
                }
                return AudioTreeStep(nList[nestedIndex])
            }
            // 子层结束：弹回根目录并前进到根目录下一首
            val parentIdx = nestedParentRootIndex
            exitNestedLayerInternal()
            rootIndex = parentIdx.coerceIn(0, (rootList.size - 1).coerceAtLeast(0))
            val rootNext = computeNextIndex(rootList.size, rootIndex, mode, rootShuffleOrder, rootShuffleCursor, auto)
            if (rootNext >= 0) {
                pushHistory(rootHistory, rootIndex)
                rootIndex = rootNext
                if (mode == PlayQueueMode.SHUFFLE && rootShuffleCursor + 1 < rootShuffleOrder.size) {
                    rootShuffleCursor++
                }
                return AudioTreeStep(rootList[rootIndex], exitedNestedLayer = true)
            }
            return null
        } else {
            if (auto && mode == PlayQueueMode.REPEAT_ONE) {
                val cur = rootList.getOrNull(rootIndex) ?: return null
                return AudioTreeStep(cur, replayCurrent = true)
            }
            val nextIdx = computeNextIndex(rootList.size, rootIndex, mode, rootShuffleOrder, rootShuffleCursor, auto)
            if (nextIdx < 0) return null
            pushHistory(rootHistory, rootIndex)
            rootIndex = nextIdx
            if (mode == PlayQueueMode.SHUFFLE && rootShuffleCursor + 1 < rootShuffleOrder.size) {
                rootShuffleCursor++
            }
            return AudioTreeStep(rootList[rootIndex])
        }
    }

    /** 回到上一首：优先走播放历史栈（随机模式下原路返回）。 */
    fun previous(): AudioTrack? {
        if (isEmpty()) return null
        if (isInNestedLayer) {
            val nList = nestedList ?: return null
            val target = if (nestedHistory.isNotEmpty()) {
                nestedHistory.removeAt(nestedHistory.lastIndex)
            } else {
                val p = computePrevIndex(nList.size, nestedIndex, mode, nestedShuffleOrder, nestedShuffleCursor)
                if (p < 0) return null
                if (mode == PlayQueueMode.SHUFFLE && nestedShuffleCursor > 0) nestedShuffleCursor--
                p
            }
            if (target !in nList.indices) return null
            nestedIndex = target
            syncShuffleCursor(nestedShuffleOrder, nestedIndex) { nestedShuffleCursor = it }
            return nList[nestedIndex]
        } else {
            val target = if (rootHistory.isNotEmpty()) {
                rootHistory.removeAt(rootHistory.lastIndex)
            } else {
                val p = computePrevIndex(rootList.size, rootIndex, mode, rootShuffleOrder, rootShuffleCursor)
                if (p < 0) return null
                if (mode == PlayQueueMode.SHUFFLE && rootShuffleCursor > 0) rootShuffleCursor--
                p
            }
            if (target !in rootList.indices) return null
            rootIndex = target
            syncShuffleCursor(rootShuffleOrder, rootIndex) { rootShuffleCursor = it }
            return rootList[rootIndex]
        }
    }

    /** 直接跳转到当前层的指定下标。 */
    fun jumpTo(index: Int): AudioTrack? {
        val list = nestedList ?: rootList
        if (index !in list.indices) return null
        if (isInNestedLayer) {
            if (index != nestedIndex && nestedIndex in list.indices) pushHistory(nestedHistory, nestedIndex)
            nestedIndex = index
            syncShuffleCursor(nestedShuffleOrder, nestedIndex) { nestedShuffleCursor = it }
            return list[nestedIndex]
        } else {
            if (index != rootIndex && rootIndex in list.indices) pushHistory(rootHistory, rootIndex)
            rootIndex = index
            syncShuffleCursor(rootShuffleOrder, rootIndex) { rootShuffleCursor = it }
            return list[rootIndex]
        }
    }

    /** 手动进入当前根条目的子层（分P / 在线合集 / 本地分P）。 */
    fun enterNestedLayer(title: String, tracks: List<AudioTrack>, startIndex: Int = 0): AudioTrack? {
        if (tracks.isEmpty()) return null
        nestedParentRootIndex = rootIndex.coerceIn(0, (rootList.size - 1).coerceAtLeast(0))
        nestedList = ArrayList(tracks)
        nestedTitle = title
        nestedIndex = startIndex.coerceIn(0, tracks.lastIndex)
        nestedHistory.clear()
        nestedShuffleOrder = buildShuffleOrder(tracks.size, seed xor 0x5A5A5A5AL, nestedIndex)
        nestedShuffleCursor = 0
        return tracks[nestedIndex]
    }

    /** 手动返回根目录（回到进入前的根条目）。 */
    fun exitNestedLayer(): AudioTrack? {
        if (!isInNestedLayer) return current()
        val restoreIdx = nestedParentRootIndex
        exitNestedLayerInternal()
        if (restoreIdx in rootList.indices) {
            rootIndex = restoreIdx
            syncShuffleCursor(rootShuffleOrder, rootIndex) { rootShuffleCursor = it }
        }
        return rootList.getOrNull(rootIndex)
    }

    private fun exitNestedLayerInternal() {
        nestedList = null
        nestedTitle = ""
        nestedIndex = -1
        nestedParentRootIndex = -1
        nestedHistory.clear()
        nestedShuffleOrder.clear()
        nestedShuffleCursor = 0
    }

    /** 更新当前曲目元数据（如解析完 cid / 封面 / UP主 / 可进入分P或合集提示后回填）。 */
    fun updateCurrent(transform: (AudioTrack) -> AudioTrack): AudioTrack? {
        val list = nestedList ?: rootList
        val idx = if (isInNestedLayer) nestedIndex else rootIndex
        if (idx !in list.indices) return null
        val updated = transform(list[idx])
        list[idx] = updated
        return updated
    }

    /** 更新根目录某一条（例如预解析到下一首 cid 后写回）。 */
    fun updateRootAt(index: Int, transform: (AudioTrack) -> AudioTrack) {
        if (index in rootList.indices) {
            rootList[index] = transform(rootList[index])
        }
    }

    /** 收藏夹后台续拉后续分页时追加到根目录尾部（自动按 stableKey 去重，随机序平滑续接）。 */
    fun appendRootTracks(more: List<AudioTrack>): Int {
        if (more.isEmpty()) return 0
        val existing = HashSet<String>(rootList.size)
        for (t in rootList) existing.add(t.stableKey())
        val addedIndices = ArrayList<Int>()
        for (t in more) {
            if (existing.add(t.stableKey())) {
                rootList.add(t)
                addedIndices.add(rootList.lastIndex)
            }
        }
        if (addedIndices.isEmpty()) return 0
        if (rootIndex < 0) rootIndex = 0
        // 随机模式下把新追加的索引打散后接到剩余未播尾巴，不打乱已播序列
        if (addedIndices.size > 1) {
            val rng = Random(seed xor rootList.size.toLong())
            for (i in addedIndices.lastIndex downTo 1) {
                val j = rng.nextInt(i + 1)
                val tmp = addedIndices[i]
                addedIndices[i] = addedIndices[j]
                addedIndices[j] = tmp
            }
        }
        rootShuffleOrder.addAll(addedIndices)
        return addedIndices.size
    }

    /** 插队到「下一首播放」。 */
    fun enqueueNext(track: AudioTrack) {
        upNextQueue.removeAll { it.stableKey() == track.stableKey() }
        upNextQueue.add(0, track)
    }

    /** 批量删除结果（供多选一键删除使用）。 */
    data class BatchRemoveResult(
        val removedCount: Int,
        val currentWasRemoved: Boolean,
        val nextCurrent: AudioTrack?
    )

    /** 批量移除当前层的多个下标（支持同时删掉正在播放的那一首，自动定位新的当前曲目）。 */
    fun removeIndices(indices: Set<Int>): BatchRemoveResult {
        val list = nestedList ?: rootList
        val valid = indices.filter { it in list.indices }.sortedDescending()
        if (valid.isEmpty()) return BatchRemoveResult(0, false, current())

        val curIdx = if (isInNestedLayer) nestedIndex else rootIndex
        val currentRemoved = curIdx in indices
        var newIdx = curIdx
        for (idx in valid) {
            list.removeAt(idx)
            if (idx < newIdx) newIdx--
        }
        if (list.isEmpty()) {
            newIdx = -1
        } else {
            newIdx = newIdx.coerceIn(0, list.lastIndex)
        }

        if (isInNestedLayer) {
            nestedIndex = newIdx
            nestedHistory.clear()
            nestedShuffleOrder = if (list.isEmpty()) ArrayList() else buildShuffleOrder(list.size, seed xor 0x5A5A5A5AL, nestedIndex)
            nestedShuffleCursor = 0
        } else {
            rootIndex = newIdx
            rootHistory.clear()
            rootShuffleOrder = if (list.isEmpty()) ArrayList() else buildShuffleOrder(list.size, seed, rootIndex)
            rootShuffleCursor = 0
        }
        return BatchRemoveResult(valid.size, currentRemoved, current())
    }

    /** 从当前层移除一条曲目（不允许删掉当前正在播的那一首，避免空指针与突变错位）。 */
    fun removeAt(index: Int): Boolean {
        val list = nestedList ?: rootList
        val cur = currentIndex
        if (index !in list.indices || index == cur) return false
        list.removeAt(index)
        if (isInNestedLayer) {
            if (index < nestedIndex) nestedIndex--
            nestedHistory.clear()
        } else {
            if (index < rootIndex) rootIndex--
            rootHistory.clear()
        }
        rebuildShuffleKeepingCurrent()
        return true
    }

    /** 按断点 key 在根目录中查找下标（返回 -1 表示未找到）。 */
    fun findRootIndexByKey(trackKey: String, aid: Long = 0L, cid: Long = 0L): Int {
        if (trackKey.isNotEmpty()) {
            val byKey = rootList.indexOfFirst { it.stableKey() == trackKey }
            if (byKey >= 0 || trackKey.startsWith("au:")) return byKey
        }
        if (aid > 0L && cid > 0L) {
            val exact = rootList.indexOfFirst { it.videoActionAid == aid && it.cid == cid }
            if (exact >= 0) return exact
        }
        if (aid > 0L) {
            val byAid = rootList.indexOfFirst { it.videoActionAid == aid }
            if (byAid >= 0) return byAid
        }
        return -1
    }

    private fun rebuildShuffleKeepingCurrent() {
        if (isInNestedLayer) {
            val nList = nestedList ?: return
            nestedShuffleOrder = buildShuffleOrder(nList.size, seed xor 0x5A5A5A5AL, nestedIndex)
            nestedShuffleCursor = 0
        } else {
            rootShuffleOrder = buildShuffleOrder(rootList.size, seed, rootIndex)
            rootShuffleCursor = 0
        }
    }

    private fun computeNextIndex(
        size: Int,
        cur: Int,
        mode: PlayQueueMode,
        shuffleOrder: List<Int>,
        shuffleCursor: Int,
        auto: Boolean
    ): Int {
        if (size <= 0 || cur < 0) return -1
        return when (mode) {
            PlayQueueMode.REPEAT_ONE -> if (auto) cur else if (cur + 1 < size) cur + 1 else 0
            PlayQueueMode.SEQUENTIAL -> if (cur + 1 < size) cur + 1 else -1
            PlayQueueMode.REVERSE -> if (cur - 1 >= 0) cur - 1 else -1
            PlayQueueMode.SHUFFLE ->
                if (shuffleCursor + 1 < shuffleOrder.size) shuffleOrder[shuffleCursor + 1] else -1
        }
    }

    private fun computePrevIndex(
        size: Int,
        cur: Int,
        mode: PlayQueueMode,
        shuffleOrder: List<Int>,
        shuffleCursor: Int
    ): Int {
        if (size <= 0 || cur < 0) return -1
        return when (mode) {
            PlayQueueMode.REVERSE -> if (cur + 1 < size) cur + 1 else -1
            PlayQueueMode.SHUFFLE -> if (shuffleCursor > 0) shuffleOrder[shuffleCursor - 1] else -1
            PlayQueueMode.SEQUENTIAL, PlayQueueMode.REPEAT_ONE -> if (cur - 1 >= 0) cur - 1 else -1
        }
    }

    private fun pushHistory(stack: MutableList<Int>, index: Int) {
        if (index < 0) return
        if (stack.size >= MAX_HISTORY) stack.removeAt(0)
        stack.add(index)
    }

    private fun syncShuffleCursor(order: List<Int>, targetIndex: Int, setCursor: (Int) -> Unit) {
        val pos = order.indexOf(targetIndex)
        if (pos >= 0) setCursor(pos)
    }

    companion object {
        private const val MAX_HISTORY = 100

        /** 固定 seed 洗牌，并把 [headIndex] 旋转到第 0 位，保证从当前首顺着听完剩余所有曲目。 */
        internal fun buildShuffleOrder(size: Int, seed: Long, headIndex: Int): MutableList<Int> {
            if (size <= 0) return ArrayList()
            val list = MutableList(size) { it }
            val rng = Random(seed)
            for (i in size - 1 downTo 1) {
                val j = rng.nextInt(i + 1)
                val tmp = list[i]
                list[i] = list[j]
                list[j] = tmp
            }
            val pos = list.indexOf(headIndex.coerceIn(0, size - 1))
            if (pos > 0) {
                val rotated = ArrayList<Int>(size)
                for (i in pos until size) rotated.add(list[i])
                for (i in 0 until pos) rotated.add(list[i])
                return rotated
            }
            return ArrayList(list)
        }
    }
}
