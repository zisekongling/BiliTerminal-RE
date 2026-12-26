package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AllFilesAccessHelperTest {

    @Test
    fun `仅 Android 11 及以上支持所有文件访问权限`() {
        assertFalse(AllFilesAccessHelper.supportsAllFilesAccess(19))
        assertFalse(AllFilesAccessHelper.supportsAllFilesAccess(28))
        assertFalse(AllFilesAccessHelper.supportsAllFilesAccess(29))
        assertTrue(AllFilesAccessHelper.supportsAllFilesAccess(30))
        assertTrue(AllFilesAccessHelper.supportsAllFilesAccess(34))
    }

    @Test
    fun `缓存页横幅仅在 API 30+ 且未授权未关闭且非文件夹页显示`() {
        assertTrue(AllFilesAccessHelper.shouldShowBanner(sdkInt = 30, granted = false, dismissed = false, isFolderPage = false))
        assertTrue(AllFilesAccessHelper.shouldShowBanner(sdkInt = 34, granted = false, dismissed = false, isFolderPage = false))

        assertFalse(AllFilesAccessHelper.shouldShowBanner(sdkInt = 29, granted = false, dismissed = false, isFolderPage = false))
        assertFalse(AllFilesAccessHelper.shouldShowBanner(sdkInt = 30, granted = true, dismissed = false, isFolderPage = false))
        assertFalse(AllFilesAccessHelper.shouldShowBanner(sdkInt = 30, granted = false, dismissed = true, isFolderPage = false))
        assertFalse(AllFilesAccessHelper.shouldShowBanner(sdkInt = 30, granted = false, dismissed = false, isFolderPage = true))
    }

    @Test
    fun `ADB 与 Shizuku 授权命令包含传入包名`() {
        val pkg = "com.RobinNotBad.BiliClient.re"
        assertEquals(
            "adb shell appops set --uid com.RobinNotBad.BiliClient.re MANAGE_EXTERNAL_STORAGE allow",
            AllFilesAccessHelper.adbGrantCommand(pkg)
        )
        assertEquals(
            "appops set --uid com.RobinNotBad.BiliClient.re MANAGE_EXTERNAL_STORAGE allow",
            AllFilesAccessHelper.shizukuGrantCommand(pkg)
        )
    }
}
