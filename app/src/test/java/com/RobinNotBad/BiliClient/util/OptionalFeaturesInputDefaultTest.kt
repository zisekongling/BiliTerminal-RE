package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 表冠参数迁入公有 [CrownTuning] 后，确认默认基线与旧倍率回退仍符合预期。
 */
class OptionalFeaturesInputDefaultTest {

    @Test
    fun publicCrownParametersMatchBaseline() {
        assertEquals(1f, CrownTuning.scrollScale(), 0.0001f)
        assertFalse(CrownTuning.compat())
        assertTrue(CrownTuning.rotationHapticsEnabled())
        assertEquals(CrownTuning.IMAGE_DEFAULT_STEP, CrownTuning.zoomStep(CrownTuning.KIND_IMAGE), 0.0001f)
        assertEquals(CrownTuning.VIDEO_DEFAULT_STEP, CrownTuning.zoomStep(CrownTuning.KIND_VIDEO), 0.0001f)
    }

    @Test
    fun crownSpeedSettingDefaultsToSystemBaseline() {
        assertEquals(100, CrownSpeedPrefs.percent())
        assertEquals(1f, CrownSpeedPrefs.scale(), 0.0001f)
    }
}
