package com.RobinNotBad.BiliClient.util.view

import com.RobinNotBad.BiliClient.util.SettingsKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「界面边距」+ 圆屏适配的留白算法（26.11.02：伪装页未做圆屏适配）。
 *
 * 断言里用的 380×380 / 320×320 与 [DialogSizingTest] 一致，都是圆形手表上的常见面板。
 * 这套算术原先只存在于 `BaseActivity.onCreate`，伪装页另抄了一份还把百分比当 dp——
 * 这里把它钉死，两边以后都只能走 [RoundInsets]。
 *
 * 26.12（反馈 #480）起纵向拆成上 / 下两格：本文件既钉「上下各算各的」，也钉「老用户的纵向值
 * 只迁移一次」，后者用假 Map 替掉 SharedPreferences。
 */
class RoundInsetsTest {

    @Test
    fun 界面边距按百分比算而不是按dp() {
        // 380 屏、横 5% / 上下各 3%：19 / 11（伪装页原来算的是 5 / 3）
        assertEquals(
            RoundInsets.Insets(left = 19, top = 11, right = 19, bottom = 11),
            RoundInsets.compute(380, 380, 5, 3, 3, round = false)
        )
    }

    @Test
    fun 只设上边距时底部不跟着变() {
        // 反馈 #480 的正题：大 R 角挡住时间和左上角时，只想把内容往下挪
        val onlyTop = RoundInsets.compute(380, 380, 0, 10, 0, round = false)
        assertEquals(0, onlyTop.left)
        assertEquals(38, onlyTop.top)
        assertEquals(0, onlyTop.bottom)

        // 反过来只设下边距，上边距也必须留在 0
        val onlyBottom = RoundInsets.compute(380, 380, 0, 0, 10, round = false)
        assertEquals(0, onlyBottom.top)
        assertEquals(38, onlyBottom.bottom)
    }

    @Test
    fun 上下边距可以取不同的值() {
        val insets = RoundInsets.compute(380, 380, 5, 3, 1, round = false)
        assertEquals(19, insets.left)
        assertEquals(11, insets.top)
        assertEquals(19, insets.right)
        assertEquals(3, insets.bottom)
        // 圆屏那 3% 仍然只叠在底部，顶部不受影响
        val roundInsets = RoundInsets.compute(380, 380, 5, 3, 1, round = true)
        assertEquals(11, roundInsets.top)
        assertEquals(14, roundInsets.bottom)
    }

    @Test
    fun 圆屏适配在底部多让三个百分点() {
        // 圆形表盘底部被表冠/下巴压住一段：380 × 3% = 11，叠在纵边距 11 之上
        assertEquals(
            RoundInsets.Insets(left = 19, top = 11, right = 19, bottom = 22),
            RoundInsets.compute(380, 380, 5, 3, 3, round = true)
        )
        // 只开了圆屏、没设边距：底部仍然让（这一档原先被 `边距全 0 就整段跳过` 挡掉了）
        assertEquals(
            RoundInsets.Insets(left = 0, top = 0, right = 0, bottom = 11),
            RoundInsets.compute(380, 380, 0, 0, 0, round = true)
        )
    }

    @Test
    fun 边距百分比越界时按上下限夹() {
        // 负值当 0；超过 30% 按 30% 算（设置页输入框上限 30，改库/恢复备份可能塞进更大的值）
        assertEquals(
            RoundInsets.Insets(left = 0, top = 0, right = 0, bottom = 0),
            RoundInsets.compute(380, 380, -5, -1, -1, round = false)
        )
        assertEquals(
            RoundInsets.Insets(left = 114, top = 114, right = 114, bottom = 114),
            RoundInsets.compute(380, 380, 200, 200, 200, round = false)
        )
        // 只有一格越界时也只夹那一格
        assertEquals(
            RoundInsets.Insets(left = 19, top = 114, right = 19, bottom = 0),
            RoundInsets.compute(380, 380, 5, 200, -1, round = false)
        )
    }

    @Test
    fun 全零边距与非零边距的判据() {
        assertTrue(RoundInsets.compute(380, 380, 0, 0, 0, round = false).isEmpty)
        assertFalse(RoundInsets.compute(380, 380, 5, 0, 0, round = false).isEmpty)
        assertFalse(RoundInsets.compute(380, 380, 0, 5, 0, round = false).isEmpty)
        assertFalse(RoundInsets.compute(380, 380, 0, 0, 5, round = false).isEmpty)
        // 只有圆屏底部那 3%：也不能当成"全零"跳过（伪装页/页面的门槛就靠它）
        assertFalse(RoundInsets.compute(380, 380, 0, 0, 0, round = true).isEmpty)
    }

    // ---------- readPercents：三键读取 + 旧「纵向」迁移 ----------

    /** 造一个假 SharedPreferences：Map 当存储，getInt 取不到就用默认值。 */
    private fun readPercents(initial: Map<String, Int> = emptyMap()): Pair<MutableMap<String, Int>, RoundInsets.PaddingPercents> {
        val store = HashMap(initial)
        val percents = RoundInsets.readPercents(
            getInt = { key, default -> store[key] ?: default },
            putInt = { key, value -> store[key] = value }
        )
        return store to percents
    }

    @Test
    fun 三格各自读自己的键() {
        val (store, percents) = readPercents(
            mapOf(
                SettingsKeys.PADDING_H to 4,
                SettingsKeys.PADDING_TOP to 7,
                SettingsKeys.PADDING_BOTTOM to 2
            )
        )
        assertEquals(RoundInsets.PaddingPercents(h = 4, top = 7, bottom = 2), percents)
        // 键都在，不该写任何东西（尤其不能覆盖用户设过的 0）
        assertEquals(3, store.size)
    }

    @Test
    fun 老用户的纵向边距同时迁移到上下() {
        // 只有旧键、没有新键：纵向 6% 同时写进上、下，升级后观感不变
        val (store, percents) = readPercents(mapOf(SettingsKeys.PADDING_V to 6))
        assertEquals(RoundInsets.PaddingPercents(h = 0, top = 6, bottom = 6), percents)
        assertEquals(Integer.valueOf(6), store[SettingsKeys.PADDING_TOP])
        assertEquals(Integer.valueOf(6), store[SettingsKeys.PADDING_BOTTOM])
        // 旧键保留不删：降级回旧版本时仍读得到（迁移只是读时补齐，不做破坏性清理）
        assertEquals(Integer.valueOf(6), store[SettingsKeys.PADDING_V])

        // 再读一次：新键已存在，迁移分支不再进，值也不变
        val second = RoundInsets.readPercents(
            getInt = { key, default -> store[key] ?: default },
            putInt = { key, value -> store[key] = value }
        )
        assertEquals(RoundInsets.PaddingPercents(h = 0, top = 6, bottom = 6), second)
    }

    @Test
    fun 只写过一格时不再做迁移() {
        // 上写过 10、下没写过、旧纵向还有 6：说明用户已经用过新设置，不能拿旧值去填下
        val (store, percents) = readPercents(
            mapOf(SettingsKeys.PADDING_TOP to 10, SettingsKeys.PADDING_V to 6)
        )
        assertEquals(RoundInsets.PaddingPercents(h = 0, top = 10, bottom = 0), percents)
        assertFalse(store.containsKey(SettingsKeys.PADDING_BOTTOM))
    }

    @Test
    fun 没设过边距时不写键也不迁移() {
        val (store, percents) = readPercents()
        assertEquals(RoundInsets.PaddingPercents(h = 0, top = 0, bottom = 0), percents)
        assertTrue(store.isEmpty())

        // 旧纵向写过 0（老用户点过恢复默认）：同样不算「设过」，不该写新键
        val (zeroStore, zeroPercents) = readPercents(mapOf(SettingsKeys.PADDING_V to 0))
        assertEquals(RoundInsets.PaddingPercents(h = 0, top = 0, bottom = 0), zeroPercents)
        assertTrue(zeroStore.keys.none { it != SettingsKeys.PADDING_V })
    }

    @Test
    fun 读出来的三格也按上下限夹() {
        // 改库/恢复备份能塞进越界值，界面渲染前统一收口
        val (_, percents) = readPercents(
            mapOf(
                SettingsKeys.PADDING_H to -3,
                SettingsKeys.PADDING_TOP to 99,
                SettingsKeys.PADDING_BOTTOM to 30
            )
        )
        assertEquals(RoundInsets.PaddingPercents(h = 0, top = 30, bottom = 30), percents)
    }

    @Test
    fun 内接正方形边距能把整屏内容收进圆内() {
        // 380 表盘：内接正方形边长 380 / √2 = 268.7，边距要 ceil 到 56 才不会差那 0.3px
        assertEquals(56, RoundInsets.inscribedInsetPx(380))
        for (d in intArrayOf(320, 360, 380, 400, 450, 466)) {
            val edge = RoundInsets.inscribedInsetPx(d)
            val side = d - edge * 2
            assertTrue(
                "直径 $d：收进来的 ${side}×${side} 仍落在圆外（边距 $edge）",
                DialogSizing.fitsInRoundScreen(side, side, d)
            )
            // 收得进来，但也不能收得过分：至少留 0.68 × 直径
            assertTrue("直径 $d：边距 $edge 把内容收得太小", side >= (d * 0.68f).toInt())
        }
        // 退化尺寸不能算出负数边距
        assertEquals(0, RoundInsets.inscribedInsetPx(0))
        assertEquals(0, RoundInsets.inscribedInsetPx(-100))
    }
}