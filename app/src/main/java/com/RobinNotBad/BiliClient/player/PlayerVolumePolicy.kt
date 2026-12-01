package com.RobinNotBad.BiliClient.player

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 「无极调音」的纯逻辑：播放器软件增益（0~100%）与 ijk `setVolume` 采样级增益（0.0~1.0）互转。
 *
 * 为什么需要它：手表的系统媒体音量通常只有很少几档（`AudioManager.getStreamMaxVolume` 返回值很小），
 * 只靠 `setStreamVolume` 一档一档加减，会出现「20% 直接跳到 33%」的手感，调不出 30% 这种需求；
 * 而 ijk 的 `setVolume(left, right)` 是解码后在采样上做线性乘算，可以 1% 一档地细调，且与系统音量互不干扰。
 *
 * **百分比到增益不是等比的**：采样乘算的增益要换算成分贝才是人耳听到的响度，所以
 * [percentToGain] 把 0~100% 按 [DYNAMIC_RANGE_DB] 等分 dB 再转回幅度（细节见该常量）。
 * 早先按「百分比 ÷ 100」直接当幅度，一档小步进只有不到半个分贝，用户会以为按键没反应（控制台 #326）。
 *
 * 这里只放纯计算与边界钳制，不碰 Android API，方便直接在 JVM 上单测（见 `PlayerVolumePolicyTest`）。
 */
object PlayerVolumePolicy {

    /** 增益百分比的持久化键（int，0~100）。缺失或脏数据都按 [DEFAULT_PERCENT] 处理。 */
    const val KEY_GAIN_PERCENT = "player_volume_gain_percent"

    /**
     * 默认增益：100%（满格）。
     *
     * 选 100 而不是 50 作为默认值，是为了让「没动过这个功能」的用户听感与改造前完全一致：
     * 增益 1.0 时 ijk 只做直通乘算，实际音量仍由系统媒体音量决定。
     */
    const val DEFAULT_PERCENT = 100

    /** 增益下限：0% 才是真静音（采样乘 0），不是把播放器暂停。 */
    const val MIN_PERCENT = 0

    /** 增益上限：100%，不放大，避免超过满刻度后削波失真。 */
    const val MAX_PERCENT = 100

    /** 滑条/细调时 1% 一档。 */
    const val FINE_STEP_PERCENT = 1

    /**
     * 音量键短按粗调时 10% 一档（十下从满格到静音）。
     *
     * 取 10 而不是更细的 1~5：按 [DYNAMIC_RANGE_DB] 摊开后一档 ≈ 2.4 dB，是「按一下就听得出来」的最小步进；
     * 5% 一档只有 ≈ 1.2 dB，在手表这种小扬声器上人耳经常分辨不出（#326 的直接观感）。
     */
    const val COARSE_STEP_PERCENT = 10

    /**
     * 增益曲线的动态范围（分贝）：100% 是 0 dB（采样原样输出），每少 1% 掉 [DYNAMIC_RANGE_DB]/100 dB。
     *
     * 为什么必须按 dB 摊：人耳对响度是对数感知的，幅度上的「一小格」在小音量处几乎听不出来。
     * 24 dB 是从「安静房间里的说话声」到「正常听音乐」的跨度，也是手表扬声器能明显听出层次的范围；
     * 摊到 100 格后细调一档 ≈ 0.24 dB（滑条仍然顺滑），粗调一档（[COARSE_STEP_PERCENT]）≈ 2.4 dB（按键听得出）。
     */
    const val DYNAMIC_RANGE_DB = 24f

    /** 把任意整数百分比钳到 [MIN_PERCENT]..[MAX_PERCENT]。 */
    fun clampPercent(percent: Int): Int = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)

    /**
     * 读取存档时用：存档可能是旧版本写的负数、被手改过的 999，直接交给 `setVolume` 会静音或爆音，
     * 所以钳制放在读取侧（与 [PlayerDefaults.clampSubtitleSize] 同一套思路），不要信任落盘值。
     */
    fun sanitize(storedPercent: Int): Int = clampPercent(storedPercent)

    /**
     * 百分比 → 采样级增益。0 → 0.0（真静音），100 → 1.0（不放大），中间按 [DYNAMIC_RANGE_DB] 等分 dB。
     *
     * 0% 单独返回 0 而不走曲线：曲线在 0 处是 10^(-24/20) ≈ 0.063（-24 dB），在小扬声器上还能听见，
     * 那就不是「静音」而是「很小声」了；语义与改造前一致，[isMuted] 也只认 0%。
     */
    fun percentToGain(percent: Int): Float {
        val clamped = clampPercent(percent)
        if (clamped == MIN_PERCENT) return 0f
        val db = -DYNAMIC_RANGE_DB * (MAX_PERCENT - clamped) / MAX_PERCENT
        return 10f.pow(db / 20f)
    }

    /**
     * 采样级增益 → 百分比（四舍五入），用于把外部算出的增益回显到滑条。
     *
     * NaN（例如脏第三方库返回值）没有可比较语义，退回 [DEFAULT_PERCENT]，不要当成 0 静音。
     */
    fun gainToPercent(gain: Float): Int {
        if (gain.isNaN()) return DEFAULT_PERCENT
        if (gain <= 0f) return MIN_PERCENT
        // 反解 [percentToGain]：dB = 20·log10(增益)，再按 DYNAMIC_RANGE_DB 摊回 0~100
        val db = 20f * log10(gain.coerceAtMost(1f))
        return clampPercent((MAX_PERCENT + db * MAX_PERCENT / DYNAMIC_RANGE_DB).roundToInt())
    }

    /**
     * 旧曲线（线性 `百分比/100`）下的百分比 → 新曲线（[DYNAMIC_RANGE_DB] 等分 dB）下**响度相同**的百分比。
     *
     * 只在读旧存档时用一次（见 [PlayerVolumeStore.loadPercent]）：不迁移的话，存档里写着 40% 的人
     * 升级后会从 -8 dB 掉到 -17 dB，听感就是「更新完声音小了一大截」。
     *
     * 两端固定：100% → 100%（满格不变）、0% → 0%（静音不变）。中间按 `20·log10(p/100)` 反推；
     * 极小值（旧 1%~6%，即 -40~-24 dB）反推出来会落到 0% 以下，这里抬到 1%——宁可略响一点，
     * 也不能把「本来就小声」的用户升级成无声，那是另一类「声音没了」的报障。
     */
    fun migrateLinearPercent(linearPercent: Int): Int {
        val legacy = clampPercent(linearPercent)
        if (legacy == MIN_PERCENT) return MIN_PERCENT
        if (legacy == MAX_PERCENT) return MAX_PERCENT
        val db = 20f * log10(legacy / MAX_PERCENT.toFloat())
        val percent = (MAX_PERCENT + db * MAX_PERCENT / DYNAMIC_RANGE_DB).roundToInt()
        return clampPercent(percent).coerceAtLeast(MIN_PERCENT + 1)
    }

    /** 步长钳制：0 或负数步长会退化成 [FINE_STEP_PERCENT]，避免「按了没反应」。 */
    fun coerceStep(step: Int): Int = step.coerceIn(FINE_STEP_PERCENT, MAX_PERCENT)

    /**
     * 按方向步进，并在边界处停住（不绕回对侧）。
     *
     * [direction] 大于 0 加、小于 0 减、等于 0 原样返回；[step] 走 [coerceStep]。
     */
    fun step(percent: Int, direction: Int, step: Int = COARSE_STEP_PERCENT): Int {
        val dir = when {
            direction > 0 -> 1
            direction < 0 -> -1
            else -> return clampPercent(percent)
        }
        return clampPercent(clampPercent(percent) + dir * coerceStep(step))
    }

    /** 只有 0% 才算静音。 */
    fun isMuted(percent: Int): Boolean = clampPercent(percent) == MIN_PERCENT

    /** 左右声道用同一个增益；返回 Pair 方便直接 `setVolume(pair.first, pair.second)`。 */
    fun gainPair(percent: Int): Pair<Float, Float> {
        val gain = percentToGain(percent)
        return gain to gain
    }

    /**
     * 系统媒体音量的档位步进（反馈 #191）。
     *
     * [current] 与 [max] 都来自 AudioManager 的 getStreamVolume / getStreamMaxVolume，
     * 方向语义与 [step] 一致：大于 0 加一档、小于 0 减一档、等于 0 原样返回。边界处停住，
     * 不绕回对侧——手表上系统音量常常只有十几档，绕回会变成「按到最大再按一下就静音」。
     *
     * [max] 非法（小于等于 0，个别设备的 STREAM_MUSIC 会返回 0）时按 0 处理，调用方据此跳过。
     */
    fun stepStream(current: Int, max: Int, direction: Int): Int {
        if (max <= 0) return 0
        val dir = when {
            direction > 0 -> 1
            direction < 0 -> -1
            else -> return current.coerceIn(0, max)
        }
        return (current + dir).coerceIn(0, max)
    }

    /** 系统媒体音量档位 → 百分比（0~100，四舍五入），只用于回显。 */
    fun streamPercent(current: Int, max: Int): Int {
        if (max <= 0) return MIN_PERCENT
        return clampPercent((current.toFloat() / max * MAX_PERCENT).roundToInt())
    }

    /**
     * 系统音量写入被 ROM 吞掉、本页改用 App 内增益补偿时，补偿的**起算百分比**（控制台 #373）。
     *
     * 用户按音量键时看到的是「系统档位换算出来的百分比」（[streamPercent] 的回显值），
     * 所以补偿必须从同一个数起算：从别处起算，用户看到的 87% 与听到的响度就对不上。
     *
     * 两个退化情形退回 [fallbackPercent]（存档里的 App 增益），它们都没有可换算的档位可依：
     * [maxStream] 非法（个别设备的 STREAM_MUSIC 返回 0）；[appliedStream] 为 0（系统那头已静音，
     * 这时改 App 增益也发不出声）。
     */
    fun blockedFallbackBase(appliedStream: Int, maxStream: Int, fallbackPercent: Int): Int {
        if (maxStream <= 0) return clampPercent(fallbackPercent)
        val shown = streamPercent(appliedStream, maxStream)
        return if (shown <= MIN_PERCENT) clampPercent(fallbackPercent) else shown
    }
}
