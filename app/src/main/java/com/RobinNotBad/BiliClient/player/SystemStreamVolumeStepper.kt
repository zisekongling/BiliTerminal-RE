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

    /** 重新允许试探系统音量（重新进入听歌页时调用；被吞过的设备下次进来再试一次）。 */
    fun reset() {
        blocked = false
    }

    /**
     * 按一下：加/减一档，并读回校验。
     *
     * @return 生效后的系统音量百分比（0~100，[PlayerVolumePolicy.streamPercent]）；
     *         返回 null 表示这次没调成系统音量（本页已被钉在软件音量、系统档位不可用，
     *         或写入被静默丢弃），调用方应退回 App 内软件音量。
     */
    fun step(up: Boolean): Int? {
        if (blocked) return null
        val max = readMax()
        if (max <= 0) {
            // 档位都拿不到，系统音量这条路走不通：钉住，别让按键变成没反应
            blocked = true
            return null
        }
        val current = readCurrent()
        val target = PlayerVolumePolicy.stepStream(current, max, if (up) 1 else -1)
        if (target != current) {
            try {
                write(target)
            } catch (_: Throwable) {
                // 某些 ROM 会直接抛异常：下面读回同样对不上，一并按「被吞」处理
            }
        }
        val applied = readCurrent()
        if (target != current && applied != target) {
            blocked = true
            return null
        }
        return PlayerVolumePolicy.streamPercent(applied, max)
    }
}
