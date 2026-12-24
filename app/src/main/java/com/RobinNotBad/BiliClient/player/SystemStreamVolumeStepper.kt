package com.RobinNotBad.BiliClient.player

/**
 * 听歌页「音量键 / ± 按钮改调系统媒体音量」的一步（控制台反馈 #688）。
 *
 * 与短视频的 `ShortVideoPagerAdapter.changeSystemVolume` 同一套规矩：
 * - 每次只走**系统媒体音量**一档（不是 App 内增益的 10% 粗调），档位来自 `getStreamMaxVolume`；
 * - 写完必须 `getStreamVolume` 读回校验：个别手表 ROM（勿扰策略生效时）会**静默丢弃**
 *   `setStreamVolume`，不抛异常也不改音量。读回不符就把本页钉在软件音量（[blocked]），
 *   这次及后续按键直接退回 App 内增益，免得出现「提示里的百分比在变、声音没变」。
 *
 * 只持有读写回调、不碰 Android API，方便在 JVM 单测里直接验证（见 `SystemStreamVolumeStepperTest`）。
 */
class SystemStreamVolumeStepper(
    private val readMax: () -> Int,
    private val readCurrent: () -> Int,
    private val write: (Int) -> Unit,
) {

    /** 本页面实例内是否已确认系统音量写入不可用（被 ROM 静默吞掉或系统档位非法）。 */
    var blocked: Boolean = false
        private set

    /** 上一次从系统成功读取的档位百分比；服务失联不自动变成 0 或预期档位。 */
    var lastConfirmedPercent: Int? = null
        private set

    /** 这次尝试过写入，但无法读回：不能再用软件增益补调一次，避免实际调了两档。 */
    var unconfirmedWrite: Boolean = false
        private set

    /** 重新允许试探系统音量（重新进入听歌页时调用；被吞过的设备下次进来再试一次）。 */
    fun reset() {
        blocked = false
        unconfirmedWrite = false
    }

    /**
     * 按一下：加/减一档，并读回校验。
     *
     * @return 生效后的系统音量百分比（0~100，[PlayerVolumePolicy.streamPercent]）；
     *         返回 null 表示这次没调成系统音量（本页已被钉在软件音量、系统档位不可用，
     *         或无法确认写入），调用方通常退回 App 内软件音量；若 [unconfirmedWrite] 为 true，
     *         则应仅提示无法确认，避免对这次按键追加软件调节。
     */
    fun step(up: Boolean): Int? {
        unconfirmedWrite = false
        if (blocked) return null
        val max = readSafely(readMax)
        if (max == null || max <= 0) return block()
        val current = readSafely(readCurrent)
        if (current == null || current !in 0..max) return block()
        lastConfirmedPercent = PlayerVolumePolicy.streamPercent(current, max)
        val target = PlayerVolumePolicy.stepStream(current, max, if (up) 1 else -1)
        if (target != current) {
            try {
                write(target)
            } catch (_: Throwable) {
                // 某些 ROM 会直接抛异常：下面读回同样对不上，一并按「被吞」处理
            }
        }
        val applied = readSafely(readCurrent)
        if (applied == null || applied !in 0..max) {
            // Binder 异常或非法读回值不代表静音，也不代表写入成功。
            unconfirmedWrite = target != current
            return block()
        }
        val confirmed = PlayerVolumePolicy.streamPercent(applied, max)
        lastConfirmedPercent = confirmed
        if (target != current && applied != target) return block()
        return confirmed
    }

    private fun readSafely(read: () -> Int): Int? = try {
        read()
    } catch (_: RuntimeException) {
        // Android 音量服务不可用、ROM 拒绝访问等都可能在读档位时抛出。
        null
    }

    private fun block(): Int? {
        blocked = true
        return null
    }
}
