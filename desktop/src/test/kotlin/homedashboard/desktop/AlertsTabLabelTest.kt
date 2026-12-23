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
 * The "Alerts (n)" label of the tab bar and the banner of the home page, drawn without a window. A list that could not
 * be refreshed must not keep counting, or keep the colour of, an alert whose end time has passed since. An alert for
 * which the weather service gives no end time must stay.
 */
class AlertsTabLabelTest {
    private val now = Instant.parse("2025-06-01T20:00:00Z")
    private val log = FileLog(File.createTempFile("hd-tab-test", ".log").apply { deleteOnExit() })

    private fun alert(id: String, event: String, ends: String?, expires: String? = null) =
        Alert(id, event, "$event for the test", "", "Severe", "Likely", "Expected", "Test County", "", "", null, null, ends?.let(Instant::parse), "NWS Test", "", expires?.let(Instant::parse))

    private val ended = alert("over", "Tornado Warning", "2025-06-01T14:30:00Z")
    private val running = alert("running", "Flood Watch", "2025-06-01T23:00:00Z")

    /** "Until further notice", and the message ran out an hour ago. */
    private val noEnd = alert("open", "Flood Warning", null, expires = "2025-06-01T19:00:00Z")

    /** The pixels of the tab bar (top 56 rows) with [alerts] loaded, on the Prep page, which shows no alerts itself. */
    private fun tabBar(alerts: Loadable<List<Alert>>): IntArray = draw(Tab.PREP, alerts, 1280, 400).copyOf(1280 * 56)

    private fun draw(tab: Tab, alerts: Loadable<List<Alert>>, width: Int, height: Int): IntArray {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val ctl = DashboardController(HomeApi(createHttpClient()), scope, null, DashboardConfig(location = HomeLocation("Tampa", 27.95, -82.46, "America/New_York")), { now })
        try {
            ctl.alerts.value = alerts
            val scene = ImageComposeScene(width, height, Density(1f)) { DashboardTheme(DarkPalette) { HomeDashboard(ctl, DesktopPlatform(log), DashboardUiState(tab)) } }
            val began = System.nanoTime()
            repeat(6) { scene.render(System.nanoTime() - began); Thread.sleep(40) }
            val bitmap = Bitmap.makeFromImage(scene.render(System.nanoTime() - began))
            scene.close()
            return IntArray(width * height) { bitmap.getColor(it % width, it / width) }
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

    /** An outage during a flood or a hurricane: the message on screen runs out, the warning does not. */
    @Test fun warningWithoutAnEndTimeStaysWhenTheListIsStale() {
        val offline = Loadable(listOf(noEnd), error = "No network connection", updated = now.minusSeconds(2 * 3600))
        // the tab label looks exactly as it did while the list was current
        assertTrue(tabBar(offline).contentEquals(tabBar(Loadable(listOf(noEnd), updated = now.minusSeconds(30)))), "the tab no longer counts or colours a warning without an end time")
        // the home page keeps its red banner; a warning whose own end time has passed loses it
        assertTrue(red(draw(Tab.HOME, offline, 1280, 720)) > 20_000, "the home page lost the banner of a warning without an end time")
        assertTrue(red(draw(Tab.HOME, offline.copy(value = listOf(ended)), 1280, 720)) < 2_000, "the home page still shows the banner of an ended warning")
        // the alerts page says so with one more line of text in the colour of a warning strip
        fun orange(pixels: IntArray) = pixels.count { it and 0xFFFFFF == 0xF57C00 }
        val current = orange(draw(Tab.ALERTS, Loadable(listOf(noEnd), updated = now.minusSeconds(30)), 1280, 720))
        val before = orange(draw(Tab.ALERTS, offline.copy(value = listOf(noEnd.copy(expires = now.plusSeconds(60)))), 1280, 720))
        val after = orange(draw(Tab.ALERTS, offline, 1280, 720))
        assertTrue(after > before + 200 && before > current, "no note that the warning may still be in effect ($current, $before, $after orange pixels)")
    }
}
