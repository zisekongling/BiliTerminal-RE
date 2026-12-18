package com.RobinNotBad.BiliClient.uitest

import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.DashboardActivity
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.util.MenuConfig
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemePackageCodec
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

/** 从菜单与启动共用的真实目的地进入，不模拟账号、不发请求、不改启动设置。 */
class DashboardJourneyTest {
    @Test fun dashboardPackageIsDataOnlyAndRoundTripsThroughInstalledImporter() {
        fun decode(form: String) = ByteArrayOutputStream().let { data ->
            ZipOutputStream(data).use { zip ->
                fun add(name: String, text: String) {
                    zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray(Charsets.UTF_8)); zip.closeEntry()
                }
                add("manifest.json", """{"schemaVersion":1,"id":"org.example.dashboard_test","name":"测试","author":"SDK","version":"1","optional":["home.dashboard_v1"]}""")
                add("theme.json", """{"dashboard":$form}""")
            }
            ThemePackageCodec.decodeZipBytes(data.toByteArray())
        }
        val valid = decode("""{"layout":"pairs","panels":["downloads","favorites"]}""")
        assertTrue(valid.validation.errors.toString(), valid.isSuccess)
        val definition = requireNotNull(valid.definition)
        val restored = ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(definition))
        assertEquals(listOf("downloads", "favorites"), restored.definition?.dashboard?.panels)
        assertEquals("pairs", restored.definition?.dashboard?.layout)
        assertFalse(decode("""{"panels":["downloads","downloads"]}""").isSuccess)
        assertFalse(decode("""{"panels":["favorites"],"intent":"other"}""").isSuccess)
    }

    @Test fun nativeDashboardAlwaysHasNavigationAndCards() {
        val route = MenuActivity.btnNames[MenuConfig.DASHBOARD]?.second
        assertEquals(DashboardActivity::class.java, route)
        ActivityScenario.launch(DashboardActivity::class.java).use { s -> s.onActivity { page ->
            assertTrue(page.findViewById<android.view.View>(R.id.top).isClickable)
            val panels = page.findViewById<LinearLayout>(R.id.dashboard_panels)
            assertTrue(panels.childCount >= 1)
            assertTrue((panels.getChildAt(0) as LinearLayout).childCount >= 1)
        } }
    }
}
