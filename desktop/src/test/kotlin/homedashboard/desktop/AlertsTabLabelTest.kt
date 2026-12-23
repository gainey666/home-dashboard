package homedashboard.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import homedashboard.Alert
import homedashboard.AlertSort
import homedashboard.DashboardConfig
import homedashboard.DashboardController
import homedashboard.HomeApi
import homedashboard.HomeLocation
import homedashboard.Loadable
import homedashboard.createHttpClient
import homedashboard.ui.DarkPalette
import homedashboard.ui.DashboardTheme
import homedashboard.ui.DashboardUiState
import homedashboard.ui.HomeDashboard
import homedashboard.ui.Tab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.jetbrains.skia.Bitmap
import java.io.File
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The "Alerts (n)" label of the tab bar, drawn without a window. A list that could not be refreshed must not keep
 * counting, or keep the colour of, an alert that has ended since.
 */
class AlertsTabLabelTest {
    private val now = Instant.parse("2025-06-01T20:00:00Z")
    private val log = FileLog(File.createTempFile("hd-tab-test", ".log").apply { deleteOnExit() })

    private fun alert(id: String, event: String, ends: String?) =
        Alert(id, event, "$event for the test", "", "Severe", "Likely", "Expected", "Test County", "", "", null, null, ends?.let(Instant::parse), "NWS Test", "")

    private val ended = alert("over", "Tornado Warning", "2025-06-01T14:30:00Z")
    private val running = alert("running", "Flood Watch", "2025-06-01T23:00:00Z")

    /** The pixels of the tab bar (top 56 rows) with [alerts] loaded, on the Prep page, which shows no alerts itself. */
    private fun tabBar(alerts: Loadable<List<Alert>>): IntArray {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val ctl = DashboardController(HomeApi(createHttpClient()), scope, null, DashboardConfig(location = HomeLocation("Tampa", 27.95, -82.46, "America/New_York")), { now })
        try {
            ctl.alerts.value = alerts
            val scene = ImageComposeScene(1280, 400, Density(1f)) { DashboardTheme(DarkPalette) { HomeDashboard(ctl, DesktopPlatform(log), DashboardUiState(Tab.PREP)) } }
            val began = System.nanoTime()
            repeat(6) { scene.render(System.nanoTime() - began); Thread.sleep(40) }
            val bitmap = Bitmap.makeFromImage(scene.render(System.nanoTime() - began))
            scene.close()
            return IntArray(1280 * 56) { bitmap.getColor(it % 1280, it / 1280) }
        } finally { ctl.stop(); scope.cancel() }
    }

    private fun red(pixels: IntArray) = pixels.count { c -> ((c shr 16) and 0xFF) > 170 && ((c shr 8) and 0xFF) < 90 && (c and 0xFF) < 90 }

    @Test fun staleListDoesNotCountOrColourEndedAlerts() {
        val both = AlertSort.sort(listOf(ended, running))
        // current list: the warning is counted and the label has its red
        val current = tabBar(Loadable(both, updated = now.minusSeconds(30)))
        assertTrue(red(current) > 40, "a current warning colours the Alerts tab red (${red(current)} red pixels)")
        // the same list after a failed refresh: drawn exactly like a current list with only the alert that is still running
        val stale = tabBar(Loadable(both, error = "No network connection", updated = now.minusSeconds(30)))
        val onlyRunning = tabBar(Loadable(listOf(running), updated = now.minusSeconds(30)))
        assertTrue(red(stale) == 0, "an ended warning of a stale list still colours the tab (${red(stale)} red pixels)")
        assertTrue(stale.contentEquals(onlyRunning), "stale list: the tab label differs from 'Alerts (1)' in the colour of the running alert")
        assertFalse(stale.contentEquals(current))
        // a stale list whose alerts are all over: same as no alerts at all
        val allOver = tabBar(Loadable(listOf(ended), error = "No network connection", updated = now.minusSeconds(30)))
        assertTrue(allOver.contentEquals(tabBar(Loadable(emptyList(), updated = now.minusSeconds(30)))), "stale list with only ended alerts: the tab still shows a count or a colour")
    }
}
