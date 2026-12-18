package com.RobinNotBad.BiliClient.activity.dashboard

import com.RobinNotBad.BiliClient.ui.appearance.theme.DashboardLayout
import com.RobinNotBad.BiliClient.util.MenuConfig
import org.junit.Assert.*
import org.junit.Test

class DashboardPanelsTest {
    @Test fun userAloneCanChooseDashboardIncludingOffline() {
        val chosen = MenuConfig.DASHBOARD
        assertFalse(chosen in MenuConfig.DEFAULT_ENABLED)
        val enabled = MenuConfig.DEFAULT_ENABLED + chosen
        assertEquals(chosen, MenuConfig.resolveLaunchStart(enabled, chosen, true))
        assertEquals(chosen, MenuConfig.resolveLaunchStart(enabled, chosen, false))
        assertEquals("local", MenuConfig.resolveLaunchStart(MenuConfig.DEFAULT_ENABLED, chosen, false))
        assertEquals("recommend", MenuConfig.resolveLaunchStart(MenuConfig.DEFAULT_ENABLED, chosen, true))
        assertEquals("local", MenuConfig.resolveLaunchStart(enabled, "recommend", false))
    }

    @Test fun fixedNativeDestinationsHonorHostState() {
        val p = DashboardPanels
        assertEquals(DashboardPanels.State.GUEST, p.state("favorites", true, 0, null, false))
        assertEquals(DashboardPanels.State.OFFLINE, p.state("favorites", false, 9, null, false))
        assertEquals(DashboardPanels.State.EMPTY, p.state("continue", true, 9, 8, true))
        assertEquals(DashboardPanels.State.EMPTY, p.state("continue", true, 9, null, false))
        assertEquals(DashboardPanels.State.OFFLINE, p.state("continue", false, 9, 9, false))
        assertEquals(DashboardPanels.State.READY, p.state("continue", false, 9, 9, true))
        assertEquals(DashboardPanels.State.READY, p.state("downloads", false, 0, null, false))
        assertEquals(DashboardPanels.State.EMPTY, p.state("other", true, 9, 9, true))
    }

    @Test fun metricsAreLastVisitedAndNeverCrossUsers() {
        DashboardCounts.sawFolders(42, 3)
        assertNull(DashboardCounts.folders(41)); assertNull(DashboardCounts.folders(0))
        assertEquals(3, DashboardCounts.folders(42))
        DashboardCounts.sawFolders(42, 0); assertEquals(0, DashboardCounts.folders(42))
        DashboardCounts.sawDownloads(0); assertEquals(0, DashboardCounts.downloads())
    }

    @Test fun pairsHaveSafeFallbackAndCardOrderIsPreserved() {
        val form = DashboardLayout(listOf("favorites", "downloads"), "pairs")
        assertEquals(1, form.columns(180, 1f))
        assertEquals(1, form.columns(320, 1.5f))
        assertEquals(2, form.columns(320, 1f))
        assertEquals("favorites", form.panels.first())
    }
}
