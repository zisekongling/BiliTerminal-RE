package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10

/**
 * 「无极调音」纯逻辑：只测百分比与采样级增益的换算、步进和边界钳制，
 * 不把 Android/ijk 桩当作实际播放测试（真机听感仍要装机验证）。
 */
class PlayerVolumePolicyTest {

    private val delta = 1e-6f

    @Test
    fun 默认增益是满格一百且键名稳定() {
        assertEquals(100, PlayerVolumePolicy.DEFAULT_PERCENT)
        assertEquals("player_volume_gain_percent", PlayerVolumePolicy.KEY_GAIN_PERCENT)
    }

    @Test
    fun 零与一百分别对应静音和不放大() {
        assertEquals(0f, PlayerVolumePolicy.percentToGain(0), delta)
        assertEquals(1f, PlayerVolumePolicy.percentToGain(100), delta)
    }

    @Test
    fun 中间百分比按分贝等分换算() {
        // 0~100% 摊在 DYNAMIC_RANGE_DB（24 dB）上：一半是 -12 dB ≈ 0.251，不是线性换算的 0.5
        assertEquals(0.0649f, PlayerVolumePolicy.percentToGain(1), 1e-4f)
        assertEquals(0.2512f, PlayerVolumePolicy.percentToGain(50), 1e-4f)
        assertEquals(0.9727f, PlayerVolumePolicy.percentToGain(99), 1e-4f)
    }

    @Test
    fun 粗调一档约二点四分贝细调一档约零点二分贝() {
        // #326 的回归防线：粗调若退回「线性百分比」（旧 5% 一档只有 0.45 dB）人耳就分辨不出，
        // 用户看到的是「提示在变、声音没变」。这里锁住两档分贝差，改步长或改曲线都会撞到它。
        val top = PlayerVolumePolicy.percentToGain(PlayerVolumePolicy.MAX_PERCENT)
        val coarse = PlayerVolumePolicy.percentToGain(
            PlayerVolumePolicy.MAX_PERCENT - PlayerVolumePolicy.COARSE_STEP_PERCENT
        )
        val coarseDb = 20f * log10(top / coarse)
        assertEquals(PlayerVolumePolicy.DYNAMIC_RANGE_DB / 10f, coarseDb, 1e-3f)
        assertTrue("粗调一档要明显大于 1 dB 才听得出（目标 2.4 dB，实际 $coarseDb dB）", coarseDb > 1f)

        val fineDb = 20f * log10(
            PlayerVolumePolicy.percentToGain(50) / PlayerVolumePolicy.percentToGain(50 - PlayerVolumePolicy.FINE_STEP_PERCENT)
        )
        assertEquals(PlayerVolumePolicy.DYNAMIC_RANGE_DB / 100f, fineDb, 1e-3f)
    }

    @Test
    fun 增益与百分比互为反函数() {
        // 反向换算要能还原每一个档位，否则回显滑条会「点一下跳两格」
        for (percent in 1..PlayerVolumePolicy.MAX_PERCENT) {
            assertEquals(
                "percent=$percent",
                percent,
                PlayerVolumePolicy.gainToPercent(PlayerVolumePolicy.percentToGain(percent))
            )
        }
    }

    @Test
    fun 旧线性存档迁移到新曲线时响度不变() {
        // 旧 40% 是 -8 dB，新曲线要写到 67% 才还是 -8 dB；不迁移就会「更新完声音小一大截」
        assertEquals(67, PlayerVolumePolicy.migrateLinearPercent(40))
        assertEquals(75, PlayerVolumePolicy.migrateLinearPercent(50))
        assertEquals(100, PlayerVolumePolicy.migrateLinearPercent(100))
        assertEquals(0, PlayerVolumePolicy.migrateLinearPercent(0))
        // 迁移结果落到新曲线上必须还原出旧增益。比较用分贝而不是幅度：百分比取整到整数最多差半档（0.12 dB），
        // 而同样的相对误差在高增益处的绝对差会超过 1%，拿固定幅度容差验会误报
        for (legacy in 10..95) {
            val expectedGain = legacy / 100f
            val actualGain = PlayerVolumePolicy.percentToGain(PlayerVolumePolicy.migrateLinearPercent(legacy))
            val diffDb = 20f * log10(actualGain / expectedGain)
            assertEquals("legacy=$legacy 相差 $diffDb dB", 0f, diffDb, 0.13f)
        }
    }

    @Test
    fun 旧的极低档位迁移后不会被压成静音() {
        // 旧 1%~6% 反推会落到 0% 以下，抬到 1%：宁可略响，也不能让「本来就小声」的人升级后无声
        for (legacy in 1..6) {
            assertFalse("legacy=$legacy", PlayerVolumePolicy.isMuted(PlayerVolumePolicy.migrateLinearPercent(legacy)))
        }
        assertTrue(PlayerVolumePolicy.migrateLinearPercent(0) == 0)
    }

    @Test
    fun 越界百分比在读取侧被钳制() {
        assertEquals(0, PlayerVolumePolicy.sanitize(-1))
        assertEquals(0, PlayerVolumePolicy.sanitize(-999))
        assertEquals(100, PlayerVolumePolicy.sanitize(101))
        assertEquals(100, PlayerVolumePolicy.sanitize(999))
        assertEquals(50, PlayerVolumePolicy.sanitize(50))
    }

    @Test
    fun 越界百分比换算增益时同样被钳制() {
        assertEquals(0f, PlayerVolumePolicy.percentToGain(-20), delta)
        assertEquals(1f, PlayerVolumePolicy.percentToGain(300), delta)
    }

    @Test
    fun 增益反向换算按四舍五入回百分比() {
        assertEquals(0, PlayerVolumePolicy.gainToPercent(0f))
        // 0.42 ≈ -7.5 dB → 69%；0.5 正好 -6 dB → 75%
        assertEquals(69, PlayerVolumePolicy.gainToPercent(0.42f))
        assertEquals(0, PlayerVolumePolicy.gainToPercent(0.004f))
        assertEquals(75, PlayerVolumePolicy.gainToPercent(0.5f))
        assertEquals(100, PlayerVolumePolicy.gainToPercent(1f))
    }

    @Test
    fun 越界增益反向换算被钳制而不是绕回() {
        assertEquals(0, PlayerVolumePolicy.gainToPercent(-1f))
        assertEquals(100, PlayerVolumePolicy.gainToPercent(2f))
    }

    @Test
    fun 非数字增益退回默认值而不是静音() {
        assertEquals(PlayerVolumePolicy.DEFAULT_PERCENT, PlayerVolumePolicy.gainToPercent(Float.NaN))
    }

    @Test
    fun 步进会在上下界停住() {
        assertEquals(0, PlayerVolumePolicy.step(0, -1))
        assertEquals(100, PlayerVolumePolicy.step(100, 1))
        assertEquals(100, PlayerVolumePolicy.step(99, 1))
        assertEquals(0, PlayerVolumePolicy.step(1, -1))
    }

    @Test
    fun 步进常规加减() {
        assertEquals(60, PlayerVolumePolicy.step(50, 1))
        assertEquals(40, PlayerVolumePolicy.step(50, -1))
        assertEquals(51, PlayerVolumePolicy.step(50, 1, PlayerVolumePolicy.FINE_STEP_PERCENT))
        assertEquals(49, PlayerVolumePolicy.step(50, -1, PlayerVolumePolicy.FINE_STEP_PERCENT))
    }

    @Test
    fun 零或负数步长退化成最小步长() {
        assertEquals(51, PlayerVolumePolicy.step(50, 1, 0))
        assertEquals(51, PlayerVolumePolicy.step(50, 1, -5))
        assertEquals(49, PlayerVolumePolicy.step(50, -1, 0))
    }

    @Test
    fun 过大步长不会绕圈而是贴边() {
        assertEquals(100, PlayerVolumePolicy.step(95, 1, 1000))
        assertEquals(0, PlayerVolumePolicy.step(5, -1, 1000))
    }

    @Test
    fun 方向为零时不动() {
        assertEquals(50, PlayerVolumePolicy.step(50, 0))
    }

    @Test
    fun 只有零个百分点算静音() {
        assertTrue(PlayerVolumePolicy.isMuted(0))
        assertFalse(PlayerVolumePolicy.isMuted(1))
        assertFalse(PlayerVolumePolicy.isMuted(100))
    }

    @Test
    fun 双声道增益一致() {
        val pair = PlayerVolumePolicy.gainPair(30)
        // 30% 在 24 dB 曲线上是 -16.8 dB ≈ 0.1445
        assertEquals(0.1445f, pair.first, 1e-4f)
        assertEquals(pair.first, pair.second, delta)
    }
    @Test
    fun 系统音量步进按一档加减并在两端停住() {
        assertEquals(6, PlayerVolumePolicy.stepStream(5, 15, 1))
        assertEquals(4, PlayerVolumePolicy.stepStream(5, 15, -1))
        // 到顶再按 + 不绕回 0：手表系统音量只有十几档，绕回等于「按一下静音」
        assertEquals(15, PlayerVolumePolicy.stepStream(15, 15, 1))
        assertEquals(0, PlayerVolumePolicy.stepStream(0, 15, -1))
    }

    @Test
    fun 系统音量步进方向为零时原样返回且不越界() {
        assertEquals(5, PlayerVolumePolicy.stepStream(5, 15, 0))
        assertEquals(15, PlayerVolumePolicy.stepStream(99, 15, 0))
    }

    @Test
    fun 系统音量上限非法时按零处理() {
        // 个别设备的 STREAM_MUSIC 会返回 0，调用方据此跳过，不能算出负数档位
        assertEquals(0, PlayerVolumePolicy.stepStream(3, 0, 1))
        assertEquals(0, PlayerVolumePolicy.stepStream(3, -1, -1))
    }

    @Test
    fun 系统音量档位换算成百分比用于回显() {
        assertEquals(0, PlayerVolumePolicy.streamPercent(0, 15))
        assertEquals(100, PlayerVolumePolicy.streamPercent(15, 15))
        assertEquals(33, PlayerVolumePolicy.streamPercent(5, 15))
        // 上限非法时不显示「0/0」算出的垃圾值，直接按 0% 回显
        assertEquals(0, PlayerVolumePolicy.streamPercent(3, 0))
    }

    @Test
    fun 系统音量被吞时补偿从用户看到的百分比起算() {
        // 手表系统音量 15 档、读到 13 档 → 界面显示 87%，补偿也必须从 87% 起算（控制台 #373）：
        // 从 App 增益存档（比如 30%）起算会一下跳到 40%，用户看到的 87% 与听到的响度对不上
        assertEquals(87, PlayerVolumePolicy.blockedFallbackBase(13, 15, 30))
        assertEquals(100, PlayerVolumePolicy.blockedFallbackBase(15, 15, 30))
        // 起算点算出来后再走一档粗调，结果落在相邻档位，不会越过满格
        assertEquals(
            97,
            PlayerVolumePolicy.step(
                PlayerVolumePolicy.blockedFallbackBase(13, 15, 30),
                1,
                PlayerVolumePolicy.COARSE_STEP_PERCENT
            )
        )
    }

    @Test
    fun 系统音量被吞且档位不可用时退回存档增益() {
        // 上限非法：没有可换算的档位，只能退回用户存档的 App 增益
        assertEquals(30, PlayerVolumePolicy.blockedFallbackBase(3, 0, 30))
        // 系统那头已经是 0：改 App 增益也发不出声，起算点回到存档值，不去算 0%
        assertEquals(30, PlayerVolumePolicy.blockedFallbackBase(0, 15, 30))
        // 存档本身越界（被手改过的脏数据）照样钳到 0~100
        assertEquals(100, PlayerVolumePolicy.blockedFallbackBase(0, 15, 999))
        assertEquals(0, PlayerVolumePolicy.blockedFallbackBase(0, 15, -5))
    }
}
