package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 公共构建（没有私有 FeatureHolder、也没有设置页开关）下表冠适配默认启用。
 *
 * 启用后由 `CrownScrollController` 在 Activity 顶层统一接管，所有容器走同一套滚动基准，
 * 不再经过框架按主题行高换算的 `NestedScrollView` 路径。
 */
class OptionalFeaturesInputDefaultTest {

    @Test
    fun rotaryInputEnabledByDefaultInPublicBuild() {
        if (OptionalFeatures.available) return // 私有构建由 FeatureHolder 决定，允许用户手动关闭
        assertTrue(OptionalFeatures.inputEnabled())
    }

    @Test
    fun neutralInputParametersInPublicBuild() {
        if (OptionalFeatures.available) return
        assertEquals(1f, OptionalFeatures.inputScrollScale(), 0.0001f)
        assertEquals(1f, OptionalFeatures.inputSensitivity(OptionalFeatures.INPUT_KIND_LIST, 1f), 0.0001f)
        assertEquals(false, OptionalFeatures.inputCompatMode())
    }

    @Test
    fun crownSpeedSettingDefaultsToSystemBaseline() {
        if (OptionalFeatures.available) return
        assertEquals(100, CrownSpeedPrefs.percent())
        assertEquals(1f, CrownSpeedPrefs.scale(), 0.0001f)
        // 公共构建没有私有灵敏度档位，设置页那一行倍率才显示
        assertEquals(false, OptionalFeatures.inputSensitivityInjected())
    }
}
