package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.util.GlideUtil.ImageSize
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.NetworkQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 覆盖 [GlideUtil] 中与弱网降档、缩放后缀拼接、过渡动画开关相关的纯逻辑。
 */
class GlideWeakNetworkTest {

    @Test
    fun listProfile_good_keepsBaseParamsAndTransition() {
        val profile = GlideUtil.resolveImageProfile(512, 60, ImageSize.LIST, NetworkQuality.GOOD)
        assertEquals(512, profile.width)
        assertEquals(60, profile.quality)
        assertFalse(profile.skipCrossFade)
    }

    @Test
    fun listProfile_slowAndOffline_capsWidthQualityAndSkipsCrossFade() {
        listOf(NetworkQuality.SLOW, NetworkQuality.OFFLINE).forEach { quality ->
            val profile = GlideUtil.resolveImageProfile(512, 60, ImageSize.LIST, quality)
            assertEquals(WeakNetworkPolicy.SLOW_LIST_IMAGE_MAX_WIDTH, profile.width)
            assertEquals(WeakNetworkPolicy.SLOW_LIST_IMAGE_QUALITY, profile.quality)
            assertTrue(profile.skipCrossFade)

            // 基础值已经低于弱网封顶时不反向放大
            val lowerBase = GlideUtil.resolveImageProfile(160, 30, ImageSize.LIST, quality)
            assertEquals(160, lowerBase.width)
            assertEquals(30, lowerBase.quality)
            assertTrue(lowerBase.skipCrossFade)
        }
    }

    @Test
    fun detailProfile_good_keepsBaseParamsAndTransition() {
        val profile = GlideUtil.resolveImageProfile(1024, 80, ImageSize.DETAIL, NetworkQuality.GOOD)
        assertEquals(1024, profile.width)
        assertEquals(80, profile.quality)
        assertFalse(profile.skipCrossFade)
    }

    @Test
    fun detailProfile_slowAndOffline_capsWidthQualityAndSkipsCrossFade() {
        listOf(NetworkQuality.SLOW, NetworkQuality.OFFLINE).forEach { quality ->
            val profile = GlideUtil.resolveImageProfile(1024, 80, ImageSize.DETAIL, quality)
            assertEquals(WeakNetworkPolicy.SLOW_DETAIL_IMAGE_MAX_WIDTH, profile.width)
            assertEquals(WeakNetworkPolicy.SLOW_DETAIL_IMAGE_QUALITY, profile.quality)
            assertTrue(profile.skipCrossFade)

            val lowerBase = GlideUtil.resolveImageProfile(320, 50, ImageSize.DETAIL, quality)
            assertEquals(320, lowerBase.width)
            assertEquals(50, lowerBase.quality)
            assertTrue(lowerBase.skipCrossFade)
        }
    }

    @Test
    fun zoomProfile_neverDowngradesUnderWeakOrOffline() {
        listOf(NetworkQuality.GOOD, NetworkQuality.SLOW, NetworkQuality.OFFLINE).forEach { quality ->
            val profile = GlideUtil.resolveImageProfile(2048, 85, ImageSize.ZOOM, quality)
            assertEquals(2048, profile.width)
            assertEquals(85, profile.quality)
            assertFalse(profile.skipCrossFade)
        }
    }

    @Test
    fun resolveImageProfile_nullQualityFallsBackToGood() {
        val profile = GlideUtil.resolveImageProfile(512, 60, ImageSize.LIST, null)
        assertEquals(512, profile.width)
        assertEquals(60, profile.quality)
        assertFalse(profile.skipCrossFade)
    }

    @Test
    fun resolveImageProfile_nonPositiveBaseUsesWeakCapOnSlow() {
        val listProfile = GlideUtil.resolveImageProfile(0, 0, ImageSize.LIST, NetworkQuality.SLOW)
        assertEquals(WeakNetworkPolicy.SLOW_LIST_IMAGE_MAX_WIDTH, listProfile.width)
        assertEquals(WeakNetworkPolicy.SLOW_LIST_IMAGE_QUALITY, listProfile.quality)

        val detailProfile = GlideUtil.resolveImageProfile(-1, -1, ImageSize.DETAIL, NetworkQuality.OFFLINE)
        assertEquals(WeakNetworkPolicy.SLOW_DETAIL_IMAGE_MAX_WIDTH, detailProfile.width)
        assertEquals(WeakNetworkPolicy.SLOW_DETAIL_IMAGE_QUALITY, detailProfile.quality)
    }

    @Test
    fun buildResizeSuffix_formatsWebpAndJpeg() {
        assertEquals("@0e_60q_512w.webp", GlideUtil.buildResizeSuffix(512, 60, false))
        assertEquals("@0e_40q_240w.jpeg", GlideUtil.buildResizeSuffix(240, 40, true))
    }

    @Test
    fun buildResizedUrl_appliesWeakNetworkProfileOnlyToListAndDetail() {
        val baseUrl = "https://i0.hdslb.com/bfs/archive/cover.jpg"

        assertEquals(
            "${baseUrl}@0e_60q_512w.webp",
            GlideUtil.buildResizedUrl(baseUrl, 512, 60, ImageSize.LIST, false, NetworkQuality.GOOD)
        )
        assertEquals(
            "${baseUrl}@0e_${WeakNetworkPolicy.SLOW_LIST_IMAGE_QUALITY}q_${WeakNetworkPolicy.SLOW_LIST_IMAGE_MAX_WIDTH}w.webp",
            GlideUtil.buildResizedUrl(baseUrl, 512, 60, ImageSize.LIST, false, NetworkQuality.SLOW)
        )
        assertEquals(
            "${baseUrl}@0e_${WeakNetworkPolicy.SLOW_DETAIL_IMAGE_QUALITY}q_${WeakNetworkPolicy.SLOW_DETAIL_IMAGE_MAX_WIDTH}w.jpeg",
            GlideUtil.buildResizedUrl(baseUrl, 1024, 80, ImageSize.DETAIL, true, NetworkQuality.OFFLINE)
        )
        assertEquals(
            "${baseUrl}@0e_85q_2048w.webp",
            GlideUtil.buildResizedUrl(baseUrl, 2048, 85, ImageSize.ZOOM, false, NetworkQuality.OFFLINE)
        )
    }

    @Test
    fun shouldSkipCrossFade_onlySkipsWhenWeakOrOffline() {
        assertFalse(GlideUtil.shouldSkipCrossFade(null))
        assertFalse(GlideUtil.shouldSkipCrossFade(NetworkQuality.GOOD))
        assertTrue(GlideUtil.shouldSkipCrossFade(NetworkQuality.SLOW))
        assertTrue(GlideUtil.shouldSkipCrossFade(NetworkQuality.OFFLINE))
    }
}
