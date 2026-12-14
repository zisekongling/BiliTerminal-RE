package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 某一个听歌列表（收藏夹 / 本地缓存夹 / 合集）的独立断点记录。
 *
 * 与视频侧的 [com.RobinNotBad.BiliClient.player.PlaySessionStore] 完全隔离，
 * 听完收藏夹再去打开视频播放页不会把视频进度覆盖掉。
 */
data class AudioResumeRecord(
    val sourceKey: String,
    val trackKey: String,
    val aid: Long,
    val cid: Long,
    val positionMs: Long,
    val durationMs: Long,
    val title: String,
    val updatedAt: Long
) {
    fun isMeaningful(): Boolean = trackKey.isNotEmpty() || aid > 0L || cid > 0L
}

/** 纯函数编解码（不碰 SharedPreferences，方便 JVM 单测）。 */
object AudioResumeCodec {
    private const val HEADER = "AUDIORESUME1"

    fun encode(record: AudioResumeRecord): String = buildString {
        append(HEADER).append('\t')
        append(escape(record.sourceKey)).append('\t')
        append(escape(record.trackKey)).append('\t')
        append(record.aid).append('\t')
        append(record.cid).append('\t')
        append(record.positionMs.coerceAtLeast(0L)).append('\t')
        append(record.durationMs.coerceAtLeast(0L)).append('\t')
        append(record.updatedAt).append('\t')
        append(escape(record.title))
    }

    fun decode(raw: String?): AudioResumeRecord? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split('\t')
        if (parts.size < 9 || parts[0] != HEADER) return null
        val sourceKey = unescape(parts[1])
        val trackKey = unescape(parts[2])
        val aid = parts[3].toLongOrNull() ?: return null
        val cid = parts[4].toLongOrNull() ?: 0L
        val pos = parts[5].toLongOrNull() ?: return null
        val dur = parts[6].toLongOrNull() ?: 0L
        val updatedAt = parts[7].toLongOrNull() ?: 0L
        val title = unescape(parts[8])
        return AudioResumeRecord(
            sourceKey = sourceKey,
            trackKey = trackKey,
            aid = aid,
            cid = cid,
            positionMs = pos.coerceAtLeast(0L),
            durationMs = dur.coerceAtLeast(0L),
            title = title,
            updatedAt = updatedAt
        )
    }

    /** 若进度已超过曲目 95%（或距结尾不足 3 秒），下次续播回到该首开头而不是立刻跳完。 */
    fun sanitizeResumePositionMs(positionMs: Long, durationMs: Long): Long {
        if (positionMs <= 0L) return 0L
        if (durationMs <= 0L) return positionMs
        val nearEnd = positionMs >= durationMs - 3_000L || positionMs * 100L >= durationMs * 95L
        return if (nearEnd) 0L else positionMs.coerceAtMost(durationMs)
    }

    private fun escape(text: String): String =
        text.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "")

    private fun unescape(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                when (text[i + 1]) {
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    '\\' -> sb.append('\\')
                    else -> sb.append(text[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}

/**
 * 听歌断点的落盘存取（按 `sourceKey` 独立保存，同时维护最近一次全局听歌快照）。
 */
object AudioResumeStore {
    private const val KEY_LIST_PREFIX = "audio_list_resume_v1_"
    private const val KEY_LAST_GLOBAL = "audio_last_resume_v1"

    fun isEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.AUDIO_RESUME_ENABLE, true)

    fun keyFor(sourceKey: String): String = KEY_LIST_PREFIX + stableHash(sourceKey)

    fun save(record: AudioResumeRecord) {
        if (!record.isMeaningful()) return
        val encoded = AudioResumeCodec.encode(record)
        if (record.sourceKey.isNotEmpty()) {
            SharedPreferencesUtil.putString(keyFor(record.sourceKey), encoded)
        }
        SharedPreferencesUtil.putString(KEY_LAST_GLOBAL, encoded)
    }

    fun readForSource(sourceKey: String): AudioResumeRecord? {
        if (sourceKey.isEmpty()) return null
        val rec = AudioResumeCodec.decode(SharedPreferencesUtil.getString(keyFor(sourceKey), null))
            ?: return null
        // 哈希碰撞校验：确保存档里的 sourceKey 与查询一致
        return if (rec.sourceKey == sourceKey) rec else null
    }

    fun readLast(): AudioResumeRecord? =
        AudioResumeCodec.decode(SharedPreferencesUtil.getString(KEY_LAST_GLOBAL, null))

    fun clearForSource(sourceKey: String) {
        if (sourceKey.isEmpty()) return
        SharedPreferencesUtil.removeValue(keyFor(sourceKey))
    }

    /** 简单确定性 64 位 FNV-1a 哈希（纯 Kotlin，跨 JVM/Android 版本稳定）。 */
    internal fun stableHash(text: String): String {
        var h = -3750763034362895579L // 0xcbf29ce484222325
        for (c in text) {
            h = h xor c.code.toLong()
            h *= 1099511628211L // 0x100000001b3
        }
        return java.lang.Long.toHexString(h)
    }
}
