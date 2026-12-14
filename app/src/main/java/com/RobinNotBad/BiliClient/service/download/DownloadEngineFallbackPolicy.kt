package com.RobinNotBad.BiliClient.service.download

/**
 * 下载引擎的回退链，纯逻辑、无 Android 依赖，便于单测。
 *
 * 一档比一档保守：分片（多连接 + Range）→ 单流（单连接 + 断点续传）→ 旧版（单连接、不带 Range、
 * 不读续传存档、失败即删）。分片在这条网络上失败一次就降到单流并记在本进程内；降级之后仍然失败
 * 才把档位落盘，下次启动直接从该档位开始——是退避，不是永久放弃。
 */
object DownloadEngineFallbackPolicy {

    /** 引擎档位。声明顺序就是回退顺序，从最激进到最保守。 */
    enum class Engine {
        /** 多连接分片 + Range 请求，即「启用高速下载模式」。 */
        SEGMENT,

        /** 单连接 + 断点续传，普通下载。 */
        SINGLE,

        /** 旧版下载器的语义：单连接、不带 Range、不读续传存档、失败即删。 */
        LEGACY
    }

    /** 持久化键：当前档位（segment / single / legacy）与写入时刻（毫秒）。 */
    const val PREF_ENGINE = "download_engine_fallback"
    const val PREF_SAVED_AT = "download_engine_fallback_at"

    /**
     * 落盘记录的有效期。
     *
     * 一次坏网络不该让用户永久停在最慢的引擎上：过期后重新从分片试探，
     * 真有问题会再降一次（且这次只在进程内，代价是多卡一轮看门狗）。
     */
    const val PERSIST_TTL_MS = 7L * 24 * 60 * 60 * 1000

    /** 下一档；[Engine.LEGACY] 已是最保守的一档，没有更下一级了。 */
    fun next(failed: Engine): Engine? = when (failed) {
        Engine.SEGMENT -> Engine.SINGLE
        Engine.SINGLE -> Engine.LEGACY
        Engine.LEGACY -> null
    }

    /** 从 [from] 开始依次尝试的完整顺序（日志与单测用；实际执行按 [next] 逐级推进）。 */
    fun chain(from: Engine): List<Engine> {
        val engines = ArrayList<Engine>(3)
        var current: Engine? = from
        while (current != null) {
            engines.add(current)
            current = next(current)
        }
        return engines
    }

    /**
     * 这一级失败后要不要立刻把降级结果写进持久化。
     *
     * 分片失败很常见（服务端忽略 Range、Wi-Fi 抖一下、看门狗超时），每次都落盘会让下一次
     * 冷启动白白丢掉高速下载，所以第一级只在本进程内退避。降级之后仍然失败（单流→旧版）
     * 才说明问题不在分片、而是这条网络压根不适合正常下载，这时候才落盘让下次启动一步到位。
     */
    fun shouldPersistAfterFailure(failed: Engine): Boolean = failed != Engine.SEGMENT

    /** 日志里的中文档位名。 */
    fun name(engine: Engine): String = when (engine) {
        Engine.SEGMENT -> "分片"
        Engine.SINGLE -> "单流"
        Engine.LEGACY -> "旧版"
    }

    /** 落盘用的英文档位名，与 [parse] 成对。 */
    fun value(engine: Engine): String = when (engine) {
        Engine.SEGMENT -> "segment"
        Engine.SINGLE -> "single"
        Engine.LEGACY -> "legacy"
    }

    /** 解析落盘值；认不出来就返回 null（调用方按「没有记录」处理）。 */
    fun parse(raw: String?): Engine? {
        val text = raw?.trim() ?: return null
        return when {
            text.equals("segment", ignoreCase = true) -> Engine.SEGMENT
            text.equals("single", ignoreCase = true) -> Engine.SINGLE
            text.equals("legacy", ignoreCase = true) -> Engine.LEGACY
            else -> null
        }
    }

    /**
     * 把持久化记录还原成起始档位。
     *
     * 记录缺失、解析不出来、时间戳为 0、时间戳在未来（用户改过系统时间）或已过期，
     * 一律回到分片——宁可多试一次高速下载，也不要因为一条脏记录一直跑最慢的引擎。
     */
    fun resolvePersisted(raw: String?, savedAtMs: Long, nowMs: Long): Engine {
        val engine = parse(raw) ?: return Engine.SEGMENT
        if (savedAtMs <= 0L) return Engine.SEGMENT
        if (nowMs < savedAtMs) return Engine.SEGMENT
        if (nowMs - savedAtMs >= PERSIST_TTL_MS) return Engine.SEGMENT
        return engine
    }
}
