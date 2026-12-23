package homedashboard.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.jetbrains.skia.Bitmap
import homedashboard.AirQuality
import homedashboard.DashboardConfig
import homedashboard.DashboardController
import homedashboard.Forecast
import homedashboard.HomeApi
import homedashboard.HomeLocation
import homedashboard.Loadable
import homedashboard.OpenMeteo
import homedashboard.createHttpClient
import homedashboard.ui.DarkPalette
import homedashboard.ui.DashboardPlatform
import homedashboard.ui.DashboardTheme
import homedashboard.ui.DashboardUiState
import homedashboard.ui.HomeDashboard
import homedashboard.ui.Tab
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals

/** The pages drawn without a window, from a recorded forecast. */
class WeatherPagesTest {
    private val log = FileLog(File.createTempFile("hd-credit-test", ".log").apply { deleteOnExit() })
    private fun recorded(name: String) = File("../core/src/test/resources/fixtures/$name").readText()
    private val forecast: Forecast = OpenMeteo.parseForecast(recorded("openmeteo_forecast.json"))
    private val air: AirQuality = OpenMeteo.parseAir(recorded("openmeteo_air.json"))

    /** Draws a page and hands [use] the scene and a function that draws it again. */
    private fun page(tab: Tab, width: Int, height: Int, forecast: Forecast, air: AirQuality?, textScale: Float, platform: DashboardPlatform, use: (ImageComposeScene, () -> Bitmap) -> Unit) {
        val now = forecast.current!!.time
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val ctl = DashboardController(HomeApi(createHttpClient()), scope, null, DashboardConfig(location = HomeLocation("Tampa", 27.95, -82.46, "America/New_York"), textScale = textScale), { now })
        try {
            ctl.forecast.value = Loadable(forecast, updated = now)
            ctl.air.value = Loadable(air, updated = now)
            val scene = ImageComposeScene(width, height, Density(1f)) { DashboardTheme(DarkPalette, textScale) { HomeDashboard(ctl, platform, DashboardUiState(tab)) } }
            val began = System.nanoTime()
            use(scene) { repeat(5) { scene.render(System.nanoTime() - began); Thread.sleep(30) }; Bitmap.makeFromImage(scene.render(System.nanoTime() - began)) }
            scene.close()
        } finally { ctl.stop(); scope.cancel() }
    }

    /** What a click on the link of a page opens. Empty = the page shows no link. The link is found by its colour. */
    @OptIn(ExperimentalComposeUiApi::class)
    private fun clickLink(tab: Tab, width: Int, height: Int, forecast: Forecast, air: AirQuality? = null, textScale: Float = 1f): List<String> {
        val opened = ArrayList<String>()
        val platform = object : DashboardPlatform by DesktopPlatform(log) { override fun openUrl(url: String) { opened += url } }
        page(tab, width, height, forecast, air, textScale, platform) { scene, draw ->
            val page = draw()
            // the link colour (6CB6FF) appears nowhere else on these pages
            val link = (0 until width * height).map { it % width to it / width }.filter { (x, y) ->
                val c = page.getColor(x, y); abs((c shr 16 and 0xFF) - 0x6C) < 12 && abs((c shr 8 and 0xFF) - 0xB6) < 12 && (c and 0xFF) > 0xF4
            }
            if (link.size > 30) {
                val at = Offset((link.minOf { it.first } + link.maxOf { it.first }) / 2f, (link.minOf { it.second } + link.maxOf { it.second }) / 2f)
                scene.sendPointerEvent(PointerEventType.Move, at)
                scene.sendPointerEvent(PointerEventType.Press, at, buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary)
                scene.sendPointerEvent(PointerEventType.Release, at, button = PointerButton.Primary)
                draw()
            }
        }
        return opened
    }

    /** Open-Meteo's licence requires a link to it next to every place that shows its data. */
    @Test fun everyPageWithOpenMeteoDataLinksToIt() {
        assertEquals("Open-Meteo", forecast.source)
        for (tab in listOf(Tab.HOME, Tab.HOURLY, Tab.DAILY)) {
            assertEquals(listOf("https://open-meteo.com/"), clickLink(tab, 1920, 1080, forecast, air), "$tab")
            // the link stays when the window is too small for the rest
            assertEquals(listOf("https://open-meteo.com/"), clickLink(tab, 1024, 600, forecast, air), "$tab, small window")
            assertEquals(listOf("https://open-meteo.com/"), clickLink(tab, 1024, 600, forecast, air, textScale = 1.6f), "$tab, small window, large text")
        }
        // no hourly values left to show: the home page still has the link, next to the current weather
        assertEquals(listOf("https://open-meteo.com/"), clickLink(Tab.HOME, 1920, 1080, forecast.copy(hours = emptyList()), air), "home page without the next hours")
    }

    /** With the weather service as the source only the air quality and the UV index come from Open-Meteo. */
    @Test fun otherForecastsAreNotCreditedToOpenMeteo() {
        val nws = forecast.copy(source = "NWS")
        for (tab in listOf(Tab.HOURLY, Tab.DAILY)) assertEquals(emptyList(), clickLink(tab, 1920, 1080, nws, air), "$tab")
        assertEquals(emptyList(), clickLink(Tab.HOME, 1920, 1080, nws), "home page without air quality")
        assertEquals(listOf("https://open-meteo.com/"), clickLink(Tab.HOME, 1920, 1080, nws, air), "home page with air quality")
    }

    /** An exception while a page is drawn closes the app. The hourly graph threw one at 800 x 480, and at 1024 x 768 with large text. */
    @Test fun everyPageCanBeDrawnInASmallWindow() {
        for ((w, h) in listOf(1024 to 600, 800 to 480, 480 to 800, 320 to 160)) for (scale in listOf(1f, 1.6f)) for (tab in Tab.entries)
            try { page(tab, w, h, forecast, air, scale, DesktopPlatform(log)) { _, draw -> draw() } }
            catch (e: Exception) { throw AssertionError("$tab in a window of $w x $h with text at ${(scale * 100).toInt()} %: $e", e) }
    }
}
