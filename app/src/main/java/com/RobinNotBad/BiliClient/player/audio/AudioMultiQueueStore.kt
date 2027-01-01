package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import java.util.UUID

/**
 * 听歌多队列槽位：每个队列独立保存名称、来源、曲目列表、当前播放位置与播放顺序。
 *
 * 用户可以在播放器第一页或收藏夹/缓存多选列表里创建多个主题歌单队列（如「通勤歌单」「学习白噪音」），
 * 切换队列时自动保存并恢复各队列自己的进度与播放模式。
 */
data class AudioQueueSlot(
    val id: String,
    val name: String,
    val source: AudioPlaylistSource,
    val tracks: List<AudioTrack>,
    val currentIndex: Int = 0,
    val mode: PlayQueueMode = PlayQueueMode.SEQUENTIAL,
    val updatedAt: Long = 0L
)

/** 新建与追加共用的曲目接纳结果。播放树只追加 accepted，不能再使用原始输入。 */
data class AudioTrackAdmission(
    val accepted: List<AudioTrack>,
    val duplicateCount: Int,
    val overLimitCount: Int
)

sealed class AudioQueueWriteResult {
    data class Success(val slot: AudioQueueSlot, val admission: AudioTrackAdmission) : AudioQueueWriteResult()
    object QueueLimit : AudioQueueWriteResult()
    object MissingQueue : AudioQueueWriteResult()
    object Failed : AudioQueueWriteResult()
}

/**
 * 多队列纯函数编解码器（零 Android SP 依赖，可 JVM 单元测试）。
 *
 * 注意：Android 单元测试环境下的 `org.json` 需要 `testOptions.unitTests.returnDefaultValues = true`
 * 或自研无依赖编码；为避免纯 JVM 环境下 `org.json` 桩实现返回 null/空值，这里采用稳定的
 * 行/字段转义编码（与 [AudioResumeCodec] 同源），确保在真实 Android 与纯 JVM 单测中行为 100% 一致。
 */
object AudioMultiQueueCodec {
    private const val FORMAT_HEADER = "AUDIOMQ1"
    private const val QUEUE_SEP = "\u001D"   // ASCII GS（组分隔符）
    private const val FIELD_SEP = "\u001E"   // ASCII RS（记录分隔符）
    private const val TRACK_SEP = "\u001F"   // ASCII US（单元分隔符）
    private const val SUB_SEP = "\u001C"     // ASCII FS（子曲目分隔符）

    fun encode(queues: List<AudioQueueSlot>): String {
        val sb = StringBuilder()
        sb.append(FORMAT_HEADER)
        for (q in queues) {
            sb.append(QUEUE_SEP)
            sb.append(esc(q.id)).append(FIELD_SEP)
            sb.append(esc(q.name)).append(FIELD_SEP)
            sb.append(esc(q.source.sourceType.storageValue)).append(FIELD_SEP)
            sb.append(esc(q.source.sourceKey)).append(FIELD_SEP)
            sb.append(esc(q.source.title)).append(FIELD_SEP)
            sb.append(q.source.mediaId).append(FIELD_SEP)
            sb.append(esc(q.source.favOrder)).append(FIELD_SEP)
            sb.append(esc(q.source.favKeyword)).append(FIELD_SEP)
            sb.append(q.currentIndex).append(FIELD_SEP)
            sb.append(q.mode.name).append(FIELD_SEP)
            sb.append(q.updatedAt).append(FIELD_SEP)
            sb.append(encodeTracks(q.tracks, includeSubs = true))
        }
        return sb.toString()
    }

    fun decode(raw: String?): List<AudioQueueSlot> {
        if (raw.isNullOrBlank()) return emptyList()
        val groups = raw.split(QUEUE_SEP)
        if (groups.isEmpty() || groups[0] != FORMAT_HEADER) return emptyList()
        val result = ArrayList<AudioQueueSlot>(groups.size - 1)
        for (i in 1 until groups.size) {
            val f = groups[i].split(FIELD_SEP)
            if (f.size < 12) continue
            val id = unesc(f[0])
            if (id.isEmpty()) continue
            val name = unesc(f[1]).ifEmpty { "默认队列" }
            val source = AudioPlaylistSource(
                sourceType = AudioSourceType.fromStorage(unesc(f[2])),
                sourceKey = unesc(f[3]).ifEmpty { "queue:$id" },
                title = unesc(f[4]).ifEmpty { name },
                mediaId = f[5].toLongOrNull() ?: 0L,
                favOrder = unesc(f[6]).ifEmpty { "mtime" },
                favKeyword = unesc(f[7])
            )
            val currentIndex = (f[8].toIntOrNull() ?: 0).coerceAtLeast(0)
            val mode = PlayQueueMode.entries.firstOrNull { it.name == f[9] } ?: PlayQueueMode.SEQUENTIAL
            val updatedAt = f[10].toLongOrNull() ?: 0L
            val tracks = decodeTracks(f[11], hasSubs = true)
            val safeIndex = if (tracks.isEmpty()) 0 else currentIndex.coerceIn(0, tracks.lastIndex)
            result.add(
                AudioQueueSlot(
                    id = id,
                    name = name,
                    source = source,
                    tracks = tracks,
                    currentIndex = safeIndex,
                    mode = mode,
                    updatedAt = updatedAt
                )
            )
        }
        return result
    }

    private fun encodeTracks(tracks: List<AudioTrack>, includeSubs: Boolean): String {
        if (tracks.isEmpty()) return ""
        val sb = StringBuilder()
        for (idx in tracks.indices) {
            if (idx > 0) sb.append(if (includeSubs) TRACK_SEP else SUB_SEP)
            val t = tracks[idx]
            sb.append(t.aid).append('|')
            sb.append(t.cid).append('|')
            sb.append(escPipe(t.bvid)).append('|')
            sb.append(escPipe(t.title)).append('|')
            sb.append(escPipe(t.artist)).append('|')
            sb.append(escPipe(t.cover)).append('|')
            sb.append(t.durationSec).append('|')
            sb.append(escPipe(t.localAudioPath)).append('|')
            sb.append(escPipe(t.localMediaDir)).append('|')
            sb.append(if (t.localReadOnly) '1' else '0').append('|')
            sb.append(t.favType).append('|')
            sb.append(escPipe(t.enterableLabel)).append('|')
            sb.append(t.enterableKind)
            if (includeSubs) {
                sb.append('|')
                sb.append(escPipe(encodeTracks(t.subTracks, includeSubs = false)))
            }
            // 追加在原有字段之后，避免把旧队列的子曲目列误读为 auid；普通曲目保持原格式。
            if (t.isAu) sb.append('|').append(t.effectiveAudioSid)
        }
        return sb.toString()
    }

    private fun decodeTracks(raw: String, hasSubs: Boolean): List<AudioTrack> {
        if (raw.isEmpty()) return emptyList()
        val sep = if (hasSubs) TRACK_SEP else SUB_SEP
        val parts = raw.split(sep)
        val out = ArrayList<AudioTrack>(parts.size)
        for (p in parts) {
            if (p.isEmpty()) continue
            val cols = p.split('|')
            if (cols.size < 13) continue
            val subs = if (hasSubs && cols.size >= 14) {
                decodeTracks(unescPipe(cols[13]), hasSubs = false)
            } else {
                emptyList()
            }
            out.add(
                AudioTrack(
                    aid = cols[0].toLongOrNull() ?: 0L,
                    cid = cols[1].toLongOrNull() ?: 0L,
                    bvid = unescPipe(cols[2]),
                    title = unescPipe(cols[3]),
                    artist = unescPipe(cols[4]),
                    cover = unescPipe(cols[5]),
                    durationSec = cols[6].toIntOrNull() ?: 0,
                    localAudioPath = unescPipe(cols[7]),
                    localMediaDir = unescPipe(cols[8]),
                    localReadOnly = cols[9] == "1",
                    favType = cols[10].toIntOrNull() ?: 2,
                    enterableLabel = unescPipe(cols[11]),
                    enterableKind = cols[12].toIntOrNull() ?: AudioTrack.ENTERABLE_NONE,
                    subTracks = subs,
                    audioSid = cols.getOrNull(if (hasSubs) 14 else 13)
                        ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                )
            )
        }
        return out
    }

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace(QUEUE_SEP, "\\g")
        .replace(FIELD_SEP, "\\r")
        .replace(TRACK_SEP, "\\u")
        .replace(SUB_SEP, "\\f")

    private fun unesc(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> sb.append('\\')
                    'g' -> sb.append(QUEUE_SEP)
                    'r' -> sb.append(FIELD_SEP)
                    'u' -> sb.append(TRACK_SEP)
                    'f' -> sb.append(SUB_SEP)
                    else -> sb.append(s[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private fun escPipe(s: String): String = esc(s).replace("|", "\\p")

    private fun unescPipe(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> sb.append('\\')
                    'p' -> sb.append('|')
                    'g' -> sb.append(QUEUE_SEP)
                    'r' -> sb.append(FIELD_SEP)
                    'u' -> sb.append(TRACK_SEP)
                    'f' -> sb.append(SUB_SEP)
                    else -> sb.append(s[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    /** 按输入顺序先去重再占余量。同批重复的超限曲目也只计一次超限，三类数量之和等于输入数。 */
    fun admitTracks(existing: List<AudioTrack>, incoming: List<AudioTrack>): AudioTrackAdmission {
        val seen = existing.mapTo(HashSet()) { it.stableKey() }
        val accepted = ArrayList<AudioTrack>()
        var duplicates = 0
        var overLimit = 0
        for (track in incoming) {
            when {
                !seen.add(track.stableKey()) -> duplicates++
                existing.size + accepted.size >= AudioMultiQueueStore.MAX_TRACKS_PER_QUEUE -> overLimit++
                else -> accepted.add(track)
            }
        }
        return AudioTrackAdmission(accepted, duplicates, overLimit)
    }
}

/**
 * 持久化多队列管理器（读写 `SharedPreferencesUtil`）。
 */
object AudioMultiQueueStore {
    private const val TAG = "AudioMultiQueueStore"
    private const val KEY_QUEUES = "audio_multi_queues_v1"
    private const val KEY_ACTIVE_ID = "audio_active_queue_id_v1"
    const val DEFAULT_QUEUE_ID = "default"
    const val MAX_QUEUES = 12
    const val MAX_TRACKS_PER_QUEUE = 400

    private val lock = Any()

    fun listQueues(): List<AudioQueueSlot> = synchronized(lock) {
        val raw = SharedPreferencesUtil.getString(KEY_QUEUES, "")
        val decoded = try {
            AudioMultiQueueCodec.decode(raw)
        } catch (t: Throwable) {
            Logu.e(TAG, "解析多队列失败，回退默认空队列：${t.message}")
            emptyList()
        }
        if (decoded.isEmpty()) {
            val def = createDefaultSlot()
            persistLocked(listOf(def))
            listOf(def)
        } else {
            decoded
        }
    }

    fun activeQueueId(): String = synchronized(lock) {
        activeSlotLocked(listQueues()).id
    }

    fun setActiveQueueId(id: String): Boolean = synchronized(lock) {
        if (getQueue(id) == null) return false
        SharedPreferencesUtil.putString(KEY_ACTIVE_ID, id)
        true
    }

    fun getQueue(id: String): AudioQueueSlot? = synchronized(lock) {
        listQueues().firstOrNull { it.id == id }
    }

    fun getActiveQueue(): AudioQueueSlot = synchronized(lock) {
        activeSlotLocked(listQueues())
    }

    private fun activeSlotLocked(queues: List<AudioQueueSlot>): AudioQueueSlot {
        val stored = SharedPreferencesUtil.getString(KEY_ACTIVE_ID, DEFAULT_QUEUE_ID)
        return queues.firstOrNull { it.id == stored } ?: queues.first()
    }

    /** 只更新已有槽位；只有显式新建才能增加队列数。非用户追加的整夹播放仍只持久化前 400 首。 */
    fun saveQueue(slot: AudioQueueSlot): Boolean = synchronized(lock) {
        val current = listQueues().toMutableList()
        val idx = current.indexOfFirst { it.id == slot.id }
        if (idx < 0) return false
        val cappedTracks = if (slot.tracks.size > MAX_TRACKS_PER_QUEUE) {
            slot.tracks.take(MAX_TRACKS_PER_QUEUE)
        } else {
            slot.tracks
        }
        val safeIdx = if (cappedTracks.isEmpty()) 0 else slot.currentIndex.coerceIn(0, cappedTracks.lastIndex)
        current[idx] = slot.copy(
            tracks = cappedTracks,
            currentIndex = safeIdx,
            updatedAt = if (slot.updatedAt > 0L) slot.updatedAt else System.currentTimeMillis()
        )
        persistLocked(current)
    }

    /** 创建新队列并落盘。 */
    fun createQueue(
        name: String,
        initialTracks: List<AudioTrack> = emptyList(),
        source: AudioPlaylistSource? = null,
        mode: PlayQueueMode = PlayQueueMode.SEQUENTIAL
    ): AudioQueueWriteResult = synchronized(lock) {
        val current = listQueues()
        if (current.size >= MAX_QUEUES) return AudioQueueWriteResult.QueueLimit
        val admission = AudioMultiQueueCodec.admitTracks(emptyList(), initialTracks)
        val cleanName = name.trim().ifEmpty { "歌单 ${current.size + 1}" }
        val id = "q_${UUID.randomUUID()}"
        val effectiveSource = source ?: AudioPlaylistSource(
            sourceType = AudioSourceType.SINGLE,
            sourceKey = "queue:$id",
            title = cleanName
        )
        val slot = AudioQueueSlot(
            id = id,
            name = cleanName,
            source = effectiveSource,
            tracks = admission.accepted,
            currentIndex = 0,
            mode = mode,
            updatedAt = System.currentTimeMillis()
        )
        if (!persistLocked(current + slot)) return AudioQueueWriteResult.Failed
        AudioQueueWriteResult.Success(slot, admission)
    }

    /** 重命名队列。 */
    fun renameQueue(id: String, newName: String): Boolean = synchronized(lock) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        val current = listQueues().toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val old = current[idx]
        current[idx] = old.copy(
            name = trimmed,
            source = old.source.copy(title = trimmed),
            updatedAt = System.currentTimeMillis()
        )
        persistLocked(current)
    }

    /** 删除队列（至少保留 1 个队列；删的是当前活跃队列时自动切回首个队列）。 */
    fun deleteQueue(id: String): Boolean = synchronized(lock) {
        val current = listQueues().toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return false
        // 必须在移除前读取：移除后再查活跃 ID 会自动回退，无法判断旧 ID 是否已经失效。
        val activeId = activeSlotLocked(current).id
        if (current.size == 1) {
            val only = current.first()
            current[0] = only.copy(tracks = emptyList(), currentIndex = 0, updatedAt = System.currentTimeMillis())
        } else {
            current.removeAt(index)
        }
        persistLocked(current, if (activeId == id) current.first().id else activeId)
    }

    /** 活跃树可能已续拉收藏分页或补齐 cid，以当前根层计算余量，不能用旧快照或退回其他队列。 */
    fun appendTracks(
        queueId: String,
        incoming: List<AudioTrack>,
        playingTracks: List<AudioTrack>? = null
    ): AudioQueueWriteResult = synchronized(lock) {
        val current = listQueues().toMutableList()
        val idx = current.indexOfFirst { it.id == queueId }
        if (idx < 0) return AudioQueueWriteResult.MissingQueue
        val target = current[idx]
        if (playingTracks != null) {
            if (activeSlotLocked(current).id != queueId || playingTracks.size < target.tracks.size) {
                return AudioQueueWriteResult.Failed
            }
            if (target.tracks.isEmpty() && playingTracks.isNotEmpty()) return AudioQueueWriteResult.Failed
        }
        val existing = playingTracks ?: target.tracks
        val admission = AudioMultiQueueCodec.admitTracks(existing, incoming)
        val merged = if (admission.accepted.isEmpty()) {
            // 续拉补齐了最后几个名额时，即便本批全被拒绝，也要让队列页读到实际持久化的条数。
            val capped = if (existing.size > MAX_TRACKS_PER_QUEUE) existing.take(MAX_TRACKS_PER_QUEUE) else existing
            if (capped == target.tracks) return AudioQueueWriteResult.Success(target, admission)
            capped
        } else existing + admission.accepted
        val updated = target.copy(tracks = merged, updatedAt = System.currentTimeMillis())
        current[idx] = updated
        if (!persistLocked(current)) return AudioQueueWriteResult.Failed
        AudioQueueWriteResult.Success(updated, admission)
    }

    /** 进度只更新现有槽位；空槽首次装入播放树必须来自明确起播，不能由旧树的迟到同步填回。 */
    fun syncProgress(
        queueId: String,
        currentIndex: Int,
        mode: PlayQueueMode,
        tracks: List<AudioTrack>? = null,
        source: AudioPlaylistSource? = null,
        name: String? = null,
        startingQueue: Boolean = false
    ): Boolean = synchronized(lock) {
        val base = getQueue(queueId) ?: return false
        if (!startingQueue && base.tracks.isEmpty() && !tracks.isNullOrEmpty()) return false
        val updatedTracks = tracks ?: base.tracks
        val safeIdx = if (updatedTracks.isEmpty()) 0 else currentIndex.coerceIn(0, updatedTracks.lastIndex)
        saveQueue(
            base.copy(
                name = name?.takeIf { it.isNotBlank() } ?: base.name,
                source = source ?: base.source,
                tracks = updatedTracks,
                currentIndex = safeIdx,
                mode = mode,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private fun createDefaultSlot(id: String = DEFAULT_QUEUE_ID): AudioQueueSlot = AudioQueueSlot(
        id = id,
        name = "默认队列",
        source = AudioPlaylistSource(
            sourceType = AudioSourceType.SINGLE,
            sourceKey = "queue:$id",
            title = "默认队列"
        ),
        tracks = emptyList(),
        currentIndex = 0,
        mode = PlayQueueMode.SEQUENTIAL,
        updatedAt = System.currentTimeMillis()
    )

    private fun persistLocked(queues: List<AudioQueueSlot>, activeId: String? = null): Boolean {
        return try {
            SharedPreferencesUtil.edit { editor ->
                editor.putString(KEY_QUEUES, AudioMultiQueueCodec.encode(queues))
                if (activeId != null) editor.putString(KEY_ACTIVE_ID, activeId)
            }
            true
        } catch (t: Throwable) {
            Logu.e(TAG, "保存多队列失败：${t.message}")
            false
        }
    }
}
