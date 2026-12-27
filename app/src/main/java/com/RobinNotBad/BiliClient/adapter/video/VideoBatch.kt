package com.RobinNotBad.BiliClient.adapter.video

import com.RobinNotBad.BiliClient.model.VideoCard

/** 确认后只处理冻结的稿件编号。中断只阻止下一次调用，不重试结果不明的写请求。 */
internal object VideoBatch {
    fun eligible(card: VideoCard) = card.aid > 0 && card.epid <= 0 && card.favType == 2 &&
        (card.type.isNullOrEmpty() || card.type == "video")

    sealed class Action {
        object Like : Action()
        data class Save(val folder: Long) : Action()
        data class Download(val quality: Int) : Action()
    }

    enum class Result { DONE, EXISTS, UNSUPPORTED, QUALITY, FAILED, STOPPED }

    class Rejected(val code: Int) : Exception()
    private val stopCodes = setOf(-101, -111, -352, -412, -509, 429)

    interface Gateway {
        fun liked(aid: Long): Boolean
        fun like(aid: Long): Int
        fun saved(aid: Long, folder: Long): Boolean
        fun save(aid: Long, folder: Long): Int
        fun enqueue(aid: Long, quality: Int, active: () -> Boolean): Result
    }

    data class Report(val counts: Map<Result, Int>, val code: Int?) {
        operator fun get(result: Result) = counts[result] ?: 0
    }

    fun execute(ids: List<Long>, action: Action, api: Gateway, active: () -> Boolean): Report {
        val counts = mutableMapOf<Result, Int>()
        var error: Int? = null
        fun record(result: Result) { counts[result] = (counts[result] ?: 0) + 1 }
        fun write(exists: Boolean, submit: () -> Int): Result {
            if (!active()) return Result.STOPPED
            if (exists) return Result.EXISTS
            val code = submit()
            if (code == 0) return Result.DONE
            error = code
            return Result.FAILED
        }
        val unique = ids.distinct()
        for (aid in unique) {
            if (!active()) break
            val result = try {
                if (aid <= 0) Result.UNSUPPORTED else when (action) {
                    Action.Like -> write(api.liked(aid)) { api.like(aid) }
                    is Action.Save -> write(api.saved(aid, action.folder)) { api.save(aid, action.folder) }
                    is Action.Download -> api.enqueue(aid, action.quality, active)
                }
            } catch (e: Rejected) {
                error = e.code
                Result.FAILED
            } catch (_: Exception) {
                Result.FAILED
            }
            if (result == Result.STOPPED) break
            record(result)
            if (error in stopCodes) break
        }
        counts[Result.STOPPED] = unique.size - counts.values.sum()
        return Report(counts, error)
    }
}
