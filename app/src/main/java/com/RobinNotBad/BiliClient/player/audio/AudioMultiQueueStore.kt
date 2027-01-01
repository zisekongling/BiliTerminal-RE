package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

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

    /** 合并新增曲目并按 [AudioTrack.stableKey] 去重，返回（合并后列表, 实际新增条数）。 */
    fun mergeTracksDedup(existing: List<AudioTrack>, incoming: List<AudioTrack>): Pair<List<AudioTrack>, Int> {
        if (incoming.isEmpty()) return existing to 0
        val seen = HashSet<String>(existing.size + incoming.size)
        for (t in existing) seen.add(t.stableKey())
        val out = ArrayList<AudioTrack>(existing.size + incoming.size)
        out.addAll(existing)
        var added = 0
        for (t in incoming) {
            val key = t.stableKey()
            if (seen.add(key)) {
                out.add(t)
                added++
            }
        }
        return out to added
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

    /** 保存或更新指定队列（按 id 覆盖；超出最大队列数时保留最近活跃的）。 */
    fun saveQueue(slot: AudioQueueSlot): Boolean = synchronized(lock) {
        val current = listQueues().toMutableList()
        val cappedTracks = if (slot.tracks.size > MAX_TRACKS_PER_QUEUE) {
            slot.tracks.take(MAX_TRACKS_PER_QUEUE)
        } else {
            slot.tracks
        }
        val safeIdx = if (cappedTracks.isEmpty()) 0 else slot.currentIndex.coerceIn(0, cappedTracks.lastIndex)
        val normalized = slot.copy(
            tracks = cappedTracks,
            currentIndex = safeIdx,
            updatedAt = if (slot.updatedAt > 0L) slot.updatedAt else System.currentTimeMillis()
        )
        val idx = current.indexOfFirst { it.id == normalized.id }
        if (idx >= 0) {
            current[idx] = normalized
        } else {
            current.add(normalized)
        }
        while (current.size > MAX_QUEUES) {
            val dropIdx = current.indexOfFirst { it.id != DEFAULT_QUEUE_ID && it.id != normalized.id }
            if (dropIdx >= 0) current.removeAt(dropIdx) else break
        }
        persistLocked(current)
    }

    /** 创建新队列并落盘。 */
    fun createQueue(
        name: String,
        initialTracks: List<AudioTrack> = emptyList(),
        source: AudioPlaylistSource? = null,
        mode: PlayQueueMode = PlayQueueMode.SEQUENTIAL
    ): AudioQueueSlot = synchronized(lock) {
        val cleanName = name.trim().ifEmpty { "歌单 ${listQueues().size + 1}" }
        val id = "q_${System.currentTimeMillis()}_${(Math.random() * 1000).toInt()}"
        val effectiveSource = source ?: AudioPlaylistSource(
            sourceType = AudioSourceType.SINGLE,
            sourceKey = "queue:$id",
            title = cleanName
        )
        val slot = AudioQueueSlot(
            id = id,
            name = cleanName,
            source = effectiveSource,
            tracks = initialTracks.take(MAX_TRACKS_PER_QUEUE),
            currentIndex = 0,
            mode = mode,
            updatedAt = System.currentTimeMillis()
        )
        saveQueue(slot)
        slot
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

    /** 向指定队列追加曲目（按 stableKey 去重），返回（更新后的队列, 实际新增数）。 */
    fun appendTracks(queueId: String, incoming: List<AudioTrack>): Pair<AudioQueueSlot, Int> = synchronized(lock) {
        val target = getQueue(queueId) ?: getActiveQueue()
        val (merged, added) = AudioMultiQueueCodec.mergeTracksDedup(target.tracks, incoming)
        val capped = merged.take(MAX_TRACKS_PER_QUEUE)
        val updated = target.copy(
            tracks = capped,
            updatedAt = System.currentTimeMillis()
        )
        saveQueue(updated)
        updated to added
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
