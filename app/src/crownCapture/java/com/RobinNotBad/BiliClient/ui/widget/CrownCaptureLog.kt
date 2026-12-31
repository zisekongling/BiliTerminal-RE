package com.RobinNotBad.BiliClient.ui.widget

import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent
import com.RobinNotBad.BiliClient.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.Writer

/**
 * 表冠原始事件的有界快照日志。
 *
 * [record] 只在调用线程读取并复制 [MotionEvent]，不保存事件对象；JSON 只在
 * [writeTo] 调用线程构造。事件的历史点会展开为独立样本，所以历史点跨轮次时
 * 不会把整批事件错误地归到最后一帧所在的轮次。
 */
internal class CrownCaptureLog(
    private val startUptimeMs: Long,
    private val startWallMs: Long
) {

    private val lock = Any()
    private val samples = ArrayList<SampleSnapshot>(INITIAL_CAPACITY)
    private val roundCounts = IntArray(ROUND_COUNT + 1)
    private var storedPointerCount = 0L
    private var truncatedSamples = 0L
    private var truncatedPointerCount = 0L

    /** 记录一帧（含当前点和全部历史点）。调用方应在主线程调用。 */
    fun record(event: MotionEvent, receivedUptimeMs: Long) {
        if (!isAllowedEvent(event)) return
        val snapshots = snapshotEvent(event, receivedUptimeMs, classifyRounds = true)
        synchronized(lock) {
            for (sample in snapshots) {
                val pointers = sample.pointers.size.toLong()
                // count 表示实际采到的有效样本，不因日志留存上限而失真；截断量另行追踪。
                if (sample.round in 1..ROUND_COUNT) roundCounts[sample.round]++
                if (samples.size < MAX_SAMPLES &&
                    storedPointerCount + pointers <= MAX_POINTER_SNAPSHOTS
                ) {
                    samples += sample
                    storedPointerCount += pointers
                } else {
                    truncatedSamples++
                    truncatedPointerCount += pointers
                }
            }
        }
    }

    /** 返回某一轮已经保存的有效样本数；准备区和未知轮次返回 0。 */
    fun count(round: Int): Int = synchronized(lock) {
        if (round in 1..ROUND_COUNT) roundCounts[round] else 0
    }

    /**
     * 把完整三轮日志写为 UTF-8 JSON Lines。Writer 的创建、编码与关闭由调用方负责；
     * 此方法只写入并 flush，不关闭流。
     */
    fun writeTo(writer: Writer) {
        val snapshot: List<SampleSnapshot>
        val counts: IntArray
        val dropped: Long
        val droppedPointers: Long
        synchronized(lock) {
            snapshot = samples.toList()
            counts = roundCounts.copyOf()
            dropped = truncatedSamples
            droppedPointers = truncatedPointerCount
        }

        writer.write(headerJson(includeRoundPlan = true).toString())
        writer.write('\n'.code)
        for (sample in snapshot) {
            writer.write(sampleJson(sample, includeRound = true).toString())
            writer.write('\n'.code)
        }
        writer.write(summaryJson(counts, dropped, droppedPointers, snapshot.size).toString())
        writer.write('\n'.code)
        writer.flush()
    }

    /**
     * 自由采集模式的头行。这里不写三轮计划，便于同一窗口连续采集不同页面。
     */
    fun freeHeader(): String = headerJson(includeRoundPlan = false, mode = "free").toString()

    /**
     * 自由采集一帧：快照当前点和全部历史点后，逐条交给 [emit]。
     * lambda 只捕获不可变快照；调用方可在后台线程执行 lambda 生成 JSON，方法本身不缓存样本。
     */
    fun recordFree(
        event: MotionEvent,
        receivedUptimeMs: Long,
        page: String,
        emit: (() -> String) -> Unit
    ) {
        if (!isAllowedEvent(event)) return
        val safePage = page.take(MAX_PAGE_LENGTH)
        val snapshots = snapshotEvent(event, receivedUptimeMs, classifyRounds = false)
        for (sample in snapshots) {
            emit {
                sampleJson(sample, includeRound = false, mode = "free", page = safePage).toString()
            }
        }
    }

    private fun snapshotEvent(
        event: MotionEvent,
        receivedUptimeMs: Long,
        classifyRounds: Boolean
    ): List<SampleSnapshot> {
        val source = event.getSource()
        val action = event.getAction()
        val actionMasked = event.getActionMasked()
        val deviceName = deviceNameOf(event)
        val pointerCount = event.getPointerCount()
        val historySize = event.getHistorySize()
        val result = ArrayList<SampleSnapshot>(historySize + 1)

        // 历史点先于当前点，保持时间顺序；每个点单独按 eventTime 判轮次。
        for (historyIndex in 0 until historySize) {
            result += snapshotAt(
                event = event,
                eventUptimeMs = event.getHistoricalEventTime(historyIndex),
                receivedUptimeMs = receivedUptimeMs,
                source = source,
                action = action,
                actionMasked = actionMasked,
                deviceName = deviceName,
                pointerCount = pointerCount,
                historyIndex = historyIndex,
                pointerCountForHistory = pointerCount,
                classifyRounds = classifyRounds
            )
        }
        result += snapshotAt(
            event = event,
            eventUptimeMs = event.getEventTime(),
            receivedUptimeMs = receivedUptimeMs,
            source = source,
            action = action,
            actionMasked = actionMasked,
            deviceName = deviceName,
            pointerCount = pointerCount,
            historyIndex = null,
            pointerCountForHistory = pointerCount,
            classifyRounds = classifyRounds
        )
        return result
    }

    private fun snapshotAt(
        event: MotionEvent,
        eventUptimeMs: Long,
        receivedUptimeMs: Long,
        source: Int,
        action: Int,
        actionMasked: Int,
        deviceName: String?,
        pointerCount: Int,
        historyIndex: Int?,
        pointerCountForHistory: Int,
        classifyRounds: Boolean
    ): SampleSnapshot {
        val elapsedMs = eventUptimeMs - startUptimeMs
        val pointers = ArrayList<PointerSnapshot>(pointerCountForHistory)
        for (pointerIndex in 0 until pointerCountForHistory) {
            val values = FloatArray(AXIS_COUNT)
            for (axis in 0 until AXIS_COUNT) {
                values[axis] = if (historyIndex == null) {
                    safeAxisValue(event, axis, pointerIndex)
                } else {
                    safeHistoricalAxisValue(event, axis, pointerIndex, historyIndex)
                }
            }
            pointers += PointerSnapshot(
                index = pointerIndex,
                id = safePointerId(event, pointerIndex),
                axes = values
            )
        }
        return SampleSnapshot(
            eventUptimeMs = eventUptimeMs,
            receivedUptimeMs = receivedUptimeMs,
            eventWallMs = safeAdd(startWallMs, elapsedMs),
            receivedWallMs = safeAdd(startWallMs, receivedUptimeMs - startUptimeMs),
            elapsedMs = elapsedMs,
            round = if (classifyRounds) CrownCapturePlan.roundAt(elapsedMs) else 0,
            action = action,
            actionMasked = actionMasked,
            source = source,
            deviceName = deviceName,
            historical = historyIndex != null,
            historyIndex = historyIndex,
            pointers = pointers
        )
    }

    private fun headerJson(includeRoundPlan: Boolean, mode: String? = null): JSONObject {
        val header = JSONObject()
            .put("type", "header")
            .put("format", FORMAT)
            .put("startWallMs", startWallMs)
            .put("startUptimeMs", startUptimeMs)
            .put("device", deviceJson())
            .put("axisMap", axisMapJson())
        if (mode != null) header.put("mode", mode)
        if (includeRoundPlan) {
            val plan = JSONArray()
            for (round in 1..ROUND_COUNT) {
                plan.put(
                    JSONObject()
                        .put("round", round)
                        .put("startMs", CrownCapturePlan.startMs(round))
                        .put("durationMs", CrownCapturePlan.durationMs(round))
                )
            }
            header.put("roundPlan", plan)
        }
        return header
    }

    // JSONObject.put(key, null) 会删除键；系统没有提供的值也保留为显式 JSON null。
    private fun deviceText(value: String?): Any = value ?: JSONObject.NULL

    private fun deviceJson(): JSONObject = JSONObject()
        .put("manufacturer", deviceText(Build.MANUFACTURER))
        .put("brand", deviceText(Build.BRAND))
        .put("model", deviceText(Build.MODEL))
        .put("androidRelease", deviceText(Build.VERSION.RELEASE))
        .put("androidSdk", Build.VERSION.SDK_INT)
        .put("appVersionName", BuildConfig.VERSION_NAME)
        .put("appVersionCode", BuildConfig.VERSION_CODE)

    private fun axisMapJson(): JSONArray {
        val axes = JSONArray()
        for (axis in AXIS_DESCRIPTORS) {
            axes.put(JSONObject().put("id", axis.id).put("name", axis.name))
        }
        return axes
    }

    private fun summaryJson(
        counts: IntArray,
        dropped: Long,
        droppedPointers: Long,
        stored: Int
    ): JSONObject {
        val rounds = JSONArray()
        for (round in 1..ROUND_COUNT) {
            rounds.put(
                JSONObject()
                    .put("round", round)
                    .put("startMs", CrownCapturePlan.startMs(round))
                    .put("durationMs", CrownCapturePlan.durationMs(round))
                    .put("count", counts[round])
            )
        }
        return JSONObject()
            .put("type", "summary")
            .put("storedSamples", stored)
            .put("truncatedSamples", dropped)
            .put("truncatedPointers", droppedPointers)
            .put("rounds", rounds)
    }

    private fun sampleJson(
        sample: SampleSnapshot,
        includeRound: Boolean,
        mode: String? = null,
        page: String? = null
    ): JSONObject {
        val json = JSONObject()
            .put("type", "sample")
            .put("eventUptimeMs", sample.eventUptimeMs)
            .put("receivedUptimeMs", sample.receivedUptimeMs)
            .put("eventWallMs", sample.eventWallMs)
            .put("receivedWallMs", sample.receivedWallMs)
            .put("elapsedMs", sample.elapsedMs)
            .put("action", sample.action)
            .put("actionMasked", sample.actionMasked)
            .put("source", sample.source)
            .put("sourceHex", hex(sample.source))
            .put("deviceName", sample.deviceName ?: JSONObject.NULL)
            .put("historical", sample.historical)
            .put("historyIndex", sample.historyIndex ?: JSONObject.NULL)
            .put("pointers", pointersJson(sample.pointers))
        if (includeRound) json.put("round", sample.round)
        if (mode != null) json.put("mode", mode)
        if (page != null) json.put("page", page)
        return json
    }

    private fun pointersJson(pointers: List<PointerSnapshot>): JSONArray {
        val result = JSONArray()
        for (pointer in pointers) {
            val axes = JSONArray()
            for (axis in AXIS_DESCRIPTORS) {
                val value = pointer.axes[axis.id]
                val finite = !value.isNaN() && !value.isInfinite()
                // axisMap 已在头行给出 id→name 对照；样本只保留定长值数组，零值也保留。
                axes.put(if (finite) value.toDouble() else JSONObject.NULL)
            }
            result.put(
                JSONObject()
                    .put("index", pointer.index)
                    .put("id", pointer.id)
                    .put("axes", axes)
            )
        }
        return result
    }

    private fun isAllowedEvent(event: MotionEvent): Boolean {
        return isAllowedSource(event.getActionMasked(), event.getSource())
    }

    private fun deviceNameOf(event: MotionEvent): String? {
        return try {
            InputDevice.getDevice(event.getDeviceId())?.name?.take(MAX_DEVICE_NAME_LENGTH)
        } catch (_: Throwable) {
            null
        }
    }

    private fun safePointerId(event: MotionEvent, pointerIndex: Int): Int = try {
        event.getPointerId(pointerIndex)
    } catch (_: Throwable) {
        pointerIndex
    }

    private fun safeAxisValue(event: MotionEvent, axis: Int, pointerIndex: Int): Float = try {
        event.getAxisValue(axis, pointerIndex)
    } catch (_: Throwable) {
        Float.NaN
    }

    private fun safeHistoricalAxisValue(
        event: MotionEvent,
        axis: Int,
        pointerIndex: Int,
        historyIndex: Int
    ): Float = try {
        event.getHistoricalAxisValue(axis, pointerIndex, historyIndex)
    } catch (_: Throwable) {
        Float.NaN
    }

    private fun safeAdd(base: Long, delta: Long): Long = base + delta

    private fun hex(value: Int): String =
        "0x" + (value.toLong() and 0xffffffffL).toString(16).padStart(8, '0')

    private data class SampleSnapshot(
        val eventUptimeMs: Long,
        val receivedUptimeMs: Long,
        val eventWallMs: Long,
        val receivedWallMs: Long,
        val elapsedMs: Long,
        val round: Int,
        val action: Int,
        val actionMasked: Int,
        val source: Int,
        val deviceName: String?,
        val historical: Boolean,
        val historyIndex: Int?,
        val pointers: List<PointerSnapshot>
    )

    private data class PointerSnapshot(
        val index: Int,
        val id: Int,
        val axes: FloatArray
    )

    private data class AxisDescriptor(val id: Int, val name: String)

    companion object {
        private const val FORMAT = "crown-capture-jsonl-v1"
        private const val AXIS_COUNT = 64
        private const val ROUND_COUNT = 3
        private const val MAX_SAMPLES = 8192
        /** 每个指针固定保存 64 个轴，按指针总数再设一道内存上限。 */
        private const val MAX_POINTER_SNAPSHOTS = 8192L
        private const val INITIAL_CAPACITY = 64
        private const val MAX_DEVICE_NAME_LENGTH = 128
        private const val MAX_PAGE_LENGTH = 128

        private val AXIS_DESCRIPTORS: List<AxisDescriptor> = (0 until AXIS_COUNT).map { id ->
            AxisDescriptor(id, axisName(id))
        }

        private fun axisName(id: Int): String = try {
            MotionEvent.axisToString(id) ?: "AXIS_$id"
        } catch (_: Throwable) {
            "AXIS_$id"
        }

        /** 输入闸门的纯判定，单测用字面量即可覆盖 ROM 鼠标/编码器/触控来源。 */
        internal fun isAllowedSource(action: Int, source: Int): Boolean {
            // 低八位描述输入类别，可能缺失或被多个来源共享。只按设备来源位排除触控和键盘。
            val excluded = (InputDevice.SOURCE_TOUCHSCREEN or InputDevice.SOURCE_TOUCHPAD or
                InputDevice.SOURCE_TOUCH_NAVIGATION or InputDevice.SOURCE_STYLUS or
                InputDevice.SOURCE_KEYBOARD) and InputDevice.SOURCE_CLASS_MASK.inv()
            if (source and excluded != 0) return false
            val encoder = (source and InputDevice.SOURCE_ROTARY_ENCODER) == InputDevice.SOURCE_ROTARY_ENCODER
            // 普通鼠标/滚轮仅接受 ACTION_SCROLL；编码器设备的其它 generic motion 也保留。
            return action == MotionEvent.ACTION_SCROLL || encoder
        }
    }
}
