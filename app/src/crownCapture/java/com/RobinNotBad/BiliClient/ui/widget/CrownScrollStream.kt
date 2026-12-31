package com.RobinNotBad.BiliClient.ui.widget

import org.json.JSONObject
import java.io.Writer
import java.util.concurrent.ArrayBlockingQueue

/** 一个主线程生产者、一个文件线程消费者。队列末尾永远为停止信号留一个位置。 */
internal class CrownScrollStream(
    private val startUptimeMs: Long,
    private val startWallMs: Long,
    private val maxBytes: Long = 100_000_000L,
    capacity: Int = 1024
) {
    enum class End { MANUAL, BACKGROUND, LIMIT }
    data class Result(val reason: End, val dropped: Long)

    private val queue = ArrayBlockingQueue<() -> String>(capacity + 1)
    private val stop: () -> String = { "" }
    @Volatile private var end: End? = null
    @Volatile private var dropped = 0L

    fun offer(line: () -> String) {
        if (end != null) return
        // 闪存拥塞不能阻塞输入线程，溢出在末行和完成提示里明确告知。
        if (queue.remainingCapacity() <= 1 || !queue.offer(line)) dropped++
    }

    fun movement(now: Long, page: String, target: String, dx: Int, dy: Int, x: Int?, y: Int?) {
        offer {
            JSONObject().put("type", "scroll").put("page", page).put("target", target)
                .put("eventUptimeMs", now).put("elapsedMs", now - startUptimeMs)
                .put("eventWallMs", startWallMs + (now - startUptimeMs))
                .put("dx", dx).put("dy", dy).put("x", x ?: JSONObject.NULL).put("y", y ?: JSONObject.NULL)
                .toString()
        }
    }

    fun finish(reason: End) {
        if (end != null) return
        end = reason
        queue.offer(stop)
    }

    /** 只在后台执行。按 UTF-8 字节数限长，换行也计入，最后始终是一条完整汇总。 */
    fun writeTo(writer: Writer, header: String): Result {
        var bytes = 0L
        var records = 0L
        fun append(line: String, reserve: Int): Boolean {
            val size = line.toByteArray(Charsets.UTF_8).size + 1L
            if (bytes + size + reserve > maxBytes) return false
            writer.write(line)
            writer.write('\n'.code)
            bytes += size
            return true
        }
        check(append(header, SUMMARY_BYTES))
        var reason = End.LIMIT
        while (bytes + SUMMARY_BYTES < maxBytes) {
            val next = queue.take()
            if (next === stop) {
                reason = checkNotNull(end)
                break
            }
            if (!append(next(), SUMMARY_BYTES)) break
            records++
        }
        end = reason
        queue.clear()
        val result = Result(reason, dropped)
        val summary = JSONObject().put("type", "summary").put("reason", reason.name)
            .put("records", records).put("dropped", result.dropped).put("maxBytes", maxBytes)
        check(append(summary.toString(), 0))
        writer.flush()
        return result
    }

    private companion object { const val SUMMARY_BYTES = 256 }
}
