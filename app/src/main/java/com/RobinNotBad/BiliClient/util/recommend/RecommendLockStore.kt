package com.RobinNotBad.BiliClient.util.recommend

import android.content.Context
import android.util.AtomicFile
import com.RobinNotBad.BiliClient.model.VideoCard
import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** 锁定的是当前批次，不使用或覆盖「上一批」的存档。写入和解锁按提交顺序落盘。 */
internal object RecommendLockStore {
    private const val NAME = "recommend_locked_batch"
    private const val FORMAT = 1
    private val worker = Executors.newSingleThreadExecutor()
    private val pending = AtomicInteger()

    private val sessions = RecommendLockSessions()

    fun open(owner: Long) = sessions.open(owner)

    fun isCurrent(session: RecommendLockSessions.Session) = sessions.isCurrent(session)

    private fun file(context: Context, session: RecommendLockSessions.Session): AtomicFile =
        AtomicFile(File(context.filesDir, "${NAME}_${session.owner}.bin"))

    fun hasSnapshot(context: Context, session: RecommendLockSessions.Session): Boolean {
        val target = file(context, session).baseFile
        return pending.get() > 0 || target.isFile || File(target.path + ".bak").isFile
    }

    fun load(context: Context, session: RecommendLockSessions.Session, onLoaded: (RecommendBatchStore.Snapshot?) -> Unit) {
        val target = file(context, session)
        submit { onLoaded(read(target)) }
    }

    class Activation {
        // Only read/written on the single disk worker, not from the Activity callback.
        internal var persisted = false
    }

    fun save(
        context: Context,
        session: RecommendLockSessions.Session,
        snapshot: RecommendBatchStore.Snapshot,
        activation: Activation,
        onSaved: (Boolean) -> Unit,
    ) {
        val target = file(context, session)
        sessions.ifCurrent(session) {
            submit {
                activation.persisted = write(target, snapshot)
                onSaved(activation.persisted)
            }
        }
    }

    fun update(
        context: Context,
        session: RecommendLockSessions.Session,
        snapshot: RecommendBatchStore.Snapshot,
        activation: Activation?,
    ) {
        val target = file(context, session)
        sessions.ifCurrent(session) {
            submit {
                // Queued behind the initial write even if the old Activity is gone by then.
                // Never create a lock on a subsequent update if the initial write failed.
                if (activation == null || activation.persisted) write(target, snapshot)
            }
        }
    }

    fun clear(context: Context, session: RecommendLockSessions.Session, onCleared: (Boolean) -> Unit) {
        val target = file(context, session)
        sessions.ifCurrent(session) {
            submit {
                val cleared = runCatching {
                    target.delete()
                    !target.baseFile.exists() && !File(target.baseFile.path + ".bak").exists()
                }.getOrDefault(false)
                onCleared(cleared)
            }
        }
    }

    private fun submit(task: () -> Unit) {
        pending.incrementAndGet()
        worker.execute {
            try {
                task()
            } finally {
                pending.decrementAndGet()
            }
        }
    }

    internal fun encode(s: RecommendBatchStore.Snapshot): Array<Any> =
        arrayOf(FORMAT, s.savedAt, s.nextPage, s.appCursor, s.freshType, ArrayList(s.cards))

    internal fun decode(payload: Any?): RecommendBatchStore.Snapshot? {
        val data = payload as? Array<*> ?: return null
        if (data.size != 6 || data[0] != FORMAT) return null
        val savedAt = data[1] as? Long ?: return null
        val nextPage = data[2] as? Int ?: return null
        val cursor = data[3] as? String ?: return null
        val freshType = data[4] as? Int ?: return null
        val cards = data[5] as? List<*> ?: return null
        if (cards.any { it !is VideoCard }) return null
        return RecommendBatchStore.Snapshot(cards.filterIsInstance<VideoCard>(), nextPage, cursor, freshType, savedAt)
    }

    private fun read(target: AtomicFile): RecommendBatchStore.Snapshot? =
        runCatching { ObjectInputStream(target.openRead()).use { decode(it.readObject()) } }.getOrNull()

    private fun write(target: AtomicFile, snapshot: RecommendBatchStore.Snapshot): Boolean {
        val raw = runCatching { target.startWrite() }.getOrNull() ?: return false
        return try {
            val out = ObjectOutputStream(raw)
            out.writeObject(encode(snapshot))
            out.flush()
            target.finishWrite(raw)
            true
        } catch (_: Exception) {
            target.failWrite(raw)
            false
        }
    }
}
