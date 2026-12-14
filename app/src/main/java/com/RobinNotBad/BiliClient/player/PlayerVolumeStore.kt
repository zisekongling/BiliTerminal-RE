package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 「无极调音」软件增益的读写入口：长视频播放器与短视频页共用同一个存档键，都走这里。
 *
 * 为什么不能直接 `getInt(KEY_GAIN_PERCENT)`：26.11.30 把「百分比 → 采样增益」的换算从线性
 * 改成了按 [PlayerVolumePolicy.DYNAMIC_RANGE_DB] 等分 dB（见该常量，起因是控制台反馈 #326：
 * 旧线性曲线每档只有 0.45 dB，按键听不出变化）。同一个百分比在新旧曲线下的响度差很多——
 * 旧存档写着 40% 的人如果不迁移，升级后会突然被压到 -17 dB，听感就是「更新完声音小了一大截」。
 *
 * 所以读取时顺手迁移并写回版本戳，与 `SkipOpEdPrefs.currentMode()` 是同一套懒迁移：
 * 只在「版本戳落后」时写一次，之后每次读都只是两次 getInt。
 */
object PlayerVolumeStore {

    /** 增益曲线版本戳（int）。缺失按 1 处理（1 = 线性旧曲线，2 = 24 dB 分贝曲线）。 */
    const val KEY_CURVE_VERSION = "player_volume_gain_curve_version"

    /** 当前曲线版本。改了 [PlayerVolumePolicy.percentToGain] 的算法就要把它加一。 */
    const val CURVE_VERSION = 2

    /** 读增益百分比；旧曲线下的存档会先迁移成响度相同的新值并写回。 */
    fun loadPercent(): Int {
        val stored = SharedPreferencesUtil.getInt(
            PlayerVolumePolicy.KEY_GAIN_PERCENT,
            PlayerVolumePolicy.DEFAULT_PERCENT
        )
        if (SharedPreferencesUtil.getInt(KEY_CURVE_VERSION, 1) >= CURVE_VERSION) {
            return PlayerVolumePolicy.sanitize(stored)
        }
        val migrated = PlayerVolumePolicy.migrateLinearPercent(stored)
        persistPercent(migrated)
        return migrated
    }

    /**
     * 读增益百分比但**不按 0~100 钳制**：听歌页有 125% / 150% 的放大档（靠系统响度增强实现），
     * 钳回 100 的话档位一重启就丢。视频播放器仍走 [loadPercent]，读到大于 100 的值会被钳回 100。
     */
    fun loadPercentAllowBoost(): Int {
        val stored = SharedPreferencesUtil.getInt(
            PlayerVolumePolicy.KEY_GAIN_PERCENT,
            PlayerVolumePolicy.DEFAULT_PERCENT
        )
        if (SharedPreferencesUtil.getInt(KEY_CURVE_VERSION, 1) >= CURVE_VERSION) {
            return stored
        }
        val migrated = PlayerVolumePolicy.migrateLinearPercent(stored)
        persistPercent(migrated)
        return migrated
    }

    /** 写入增益百分比但不钳制（听歌页的放大档要原样落盘）；调用方自己负责钳到合法范围。 */
    fun storePercentAllowBoost(percent: Int) {
        persistPercent(percent)
    }

    /** 写入增益百分比（一定落在当前曲线口径上）。 */
    fun storePercent(percent: Int) {
        persistPercent(PlayerVolumePolicy.clampPercent(percent))
    }

    /** 写值 + 版本戳一起落盘，避免「写了新值、版本戳还是旧的」导致下次再迁移一遍。 */
    private fun persistPercent(percent: Int) {
        SharedPreferencesUtil.putInt(PlayerVolumePolicy.KEY_GAIN_PERCENT, percent)
        SharedPreferencesUtil.putInt(KEY_CURVE_VERSION, CURVE_VERSION)
    }
}
