package com.RobinNotBad.BiliClient.service.download

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 多 P 缓存批量入队：纯音频与视频的 download_type / .quality 口径不能互相串味。
 *
 * 这两处口径被缓存目录扫描与下载取流双向依赖——写错了界面上看不出错，只会把纯音频当视频
 * （或反过来），所以单独守一遍。
 */
class MultiPageCacheQualityTest {

    @Test
    fun videoBatchKeepsVideoDownloadType() {
        assertEquals("video", MultiPageCacheQuality.downloadType(false))
        assertEquals(MultiPageCacheQuality.DOWNLOAD_TYPE_VIDEO, MultiPageCacheQuality.downloadType(false))
    }

    @Test
    fun videoBatchWritesQnIntoQualityFile() {
        assertEquals("80", MultiPageCacheQuality.qualityFileContent(80, false))
        assertEquals("127", MultiPageCacheQuality.qualityFileContent(127, false))
    }

    @Test
    fun audioBatchWritesAudioOnlyDownloadType() {
        assertEquals(DownloadPathSpec.TYPE_AUDIO_ONLY, MultiPageCacheQuality.downloadType(true))
    }

    @Test
    fun audioBatchWritesAudioOnlyIntoQualityFile() {
        assertEquals(DownloadPathSpec.TYPE_AUDIO_ONLY, MultiPageCacheQuality.qualityFileContent(80, true))
    }

    @Test
    fun audioBatchIgnoresQnEvenWhenZero() {
        // 仅音频没有画质可言，qn 会以 0 传下来；.quality 仍必须是纯音频字面量，不能被写成 "0"
        assertEquals(DownloadPathSpec.TYPE_AUDIO_ONLY, MultiPageCacheQuality.qualityFileContent(0, true))
    }

    @Test
    fun audioOnlyConstantKeepsItsLiteral() {
        // 扫描缓存目录、DownloadSection.isAudioOnly() 都按这个字面量判断，改值会静默失效
        assertEquals("audio_only", DownloadPathSpec.TYPE_AUDIO_ONLY)
        assertEquals(DownloadPathSpec.TYPE_AUDIO_ONLY, MultiPageCacheQuality.downloadType(true))
    }
}
