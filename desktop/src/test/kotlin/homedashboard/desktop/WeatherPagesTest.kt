package homedashboard.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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
import homedashboard.Alert
import homedashboard.DashboardConfig
import homedashboard.DashboardController
import homedashboard.Forecast
import homedashboard.HomeApi
import homedashboard.HomeLocation
import homedashboard.Hour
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
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pages drawn without a window, from a recorded forecast. */
class WeatherPagesTest {
    private val log = FileLog(File.createTempFile("hd-credit-test", ".log").apply { deleteOnExit() })
    private fun recorded(name: String) = File("../core/src/test/resources/fixtures/$name").readText()
    private val forecast: Forecast = OpenMeteo.parseForecast(recorded("openmeteo_forecast.json"))
    private val air: AirQuality = OpenMeteo.parseAir(recorded("openmeteo_air.json"))

    /** Draws a page and hands [use] the scene and a function that draws it again. */
    private fun page(tab: Tab, width: Int, height: Int, forecast: Forecast, air: AirQuality?, textScale: Float, platform: DashboardPlatform,
                     alerts: Loadable<List<Alert>> = Loadable(), slot: (@Composable () -> Unit)? = null, use: (ImageComposeScene, () -> Bitmap) -> Unit) {
        val now = forecast.current!!.time
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val ctl = DashboardController(HomeApi(createHttpClient()), scope, null, DashboardConfig(location = HomeLocation("Tampa", 27.95, -82.46, "America/New_York"), textScale = textScale), { now })
        try {
            ctl.forecast.value = Loadable(forecast, updated = now)
            ctl.air.value = Loadable(air, updated = now)
            ctl.alerts.value = alerts
            ctl.storms.value = Loadable(emptyList(), updated = now)
            val scene = ImageComposeScene(width, height, Density(1f)) { DashboardTheme(DarkPalette, textScale) { HomeDashboard(ctl, platform, DashboardUiState(tab), slot) } }
            val began = System.nanoTime()
            use(scene) { repeat(5) { scene.render(System.nanoTime() - began).close(); Thread.sleep(30) }; Bitmap.makeFromImage(scene.render(System.nanoTime() - began)) }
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

    private fun Bitmap.has(x: Int, y: Int, colour: (Int, Int, Int) -> Boolean) = getColor(x, y).let { colour(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) }
    private fun Bitmap.rows(xs: IntRange, ys: IntRange, colour: (Int, Int, Int) -> Boolean) = ys.filter { y -> xs.any { x -> has(x, y, colour) } }

    /** Neighbouring rows as one range each, from the top down. */
    private fun List<Int>.runs(): List<IntRange> = fold(emptyList()) { all, y -> if (all.isNotEmpty() && all.last().last == y - 1) all.dropLast(1) + listOf(all.last().first..y) else all + listOf(y..y) }

    /**
     * Humid hours feel warmer than they are, windy ones colder. The two numbers of an hour used to be printed on top of
     * each other when it felt a few degrees warmer. They must not meet, and none of the two lines may run through one.
     */
    @Test fun temperatureAndFeelsLikeNumbersNeverMeet() {
        // every third hour has its numbers; the hours next to it get the same values, so that the lines are level there.
        // The first pair is the highest of the graph (the icons are above it), the last one the lowest (an axis is below it).
        val pairs = listOf(100 to 108) + listOf(8, 6, 5, 4, 3, 1, -1, -3, -4, -5, -6, -8).map { 70 to 70 + it } + listOf(40 to 32)
        val start = forecast.current!!.time.truncatedTo(ChronoUnit.HOURS)
        val hours = (0 until 72).map { i ->
            val (temp, feels) = pairs[((i + 1) / 3).coerceAtMost(pairs.lastIndex)]
            Hour(start.plusSeconds(3600L * i), temp.toDouble(), feels.toDouble(), null, null, 45, "", null, null, null, null, isDay = true)   // 45: fog, a grey icon
        }
        for (height in listOf(1080, 768, 600)) page(Tab.HOURLY, 1920, height, forecast.copy(hours = hours), air, 1f, DesktopPlatform(log)) { _, draw ->
            val page = draw()
            pairs.forEachIndexed { n, (temp, feels) ->
                val hour = 16 + 46 * 3 * n + 23
                val name = "window height $height, $temp° that feels like $feels°"
                fun rows(colour: (Int, Int, Int) -> Boolean) = page.rows(hour - 16..hour + 16, 180 until height - 60, colour)   // below the hours of the day
                val number = rows { r, g, b -> r > 200 && g > 200 && b > 200 }
                val tempLine = rows { r, g, b -> r > 150 && g < r * 0.64 && b < r / 2 }
                val feelsLineAndNumber = rows { r, g, b -> r > 150 && g > r * 0.68 && b < r * 0.6 }
                assertTrue(number.size in 8..14 && number.runs().size == 1, "$name: the temperature is not one whole number (rows $number)")
                assertEquals(abs(feels - temp) > 2, feelsLineAndNumber.runs().any { it.count() in 7..14 }, "$name: number of the felt temperature (rows $feelsLineAndNumber)")
                assertEquals(emptySet(), number.toSet() intersect feelsLineAndNumber.toSet(), "$name: rows shared with the felt temperature")
                assertEquals(emptySet(), number.toSet() intersect tempLine.toSet(), "$name: rows shared with the line of the temperature")
                if (n == 0) {
                    val icon = rows { r, _, b -> b > 100 && b > r + 10 }.runs().first()
                    assertTrue(icon.last < feelsLineAndNumber.first(), "$name: the highest number runs into the weather icon ($icon, ${feelsLineAndNumber.first()})")
                }
                if (n == pairs.lastIndex) {
                    val axis = (tempLine.last() until height).first { y -> (hour - 16..hour + 16).all { x -> page.has(x, y) { r, _, b -> b > 24 && b > r } } }
                    assertTrue(feelsLineAndNumber.last() < axis, "$name: the lowest number runs into the axis ($axis)")
                }
            }
        }
    }

    /** What a drawn home page shows of its two big cards. */
    private class HomeCards(val clockLine: Pair<Int, Int>, val rainLine: Pair<Int, Int>?, val wearLine: Pair<Int, Int>, val bottomRow: Int)

    /** Finds the cards by the colour of their background, and in them the lowest line of text: width and height in pixels. */
    private fun homeCards(width: Int, height: Int, alerts: Loadable<List<Alert>>): HomeCards {
        var cards: HomeCards? = null
        page(Tab.HOME, width, height, forecast, air, 1f, DesktopPlatform(log), alerts) { _, draw ->
            val page = draw()
            // a column inside the right edge of all cards, where no text is; from the bottom up: tropics, the next hours, clock and weather
            val panels = page.rows(width - 26..width - 26, 0 until height) { r, g, b -> r == 0x13 && g == 0x18 && b == 0x20 }.runs()
            val card = panels[panels.size - 3]
            val split = 16 + ((width - 46) * 0.44).toInt()
            fun box(xs: IntRange, ys: IntRange, colour: (Int, Int, Int) -> Boolean) = xs.filter { x -> ys.any { y -> page.has(x, y, colour) } }.let { it.last() - it.first() + 1 to ys.count() }
            val light = { r: Int, g: Int, b: Int -> r > 170 && g > 170 && b > 170 }
            fun lastLine(xs: IntRange) = box(xs, page.rows(xs, card, light).runs().last(), light)
            val weather = split + 26..width - 30
            val blue = { r: Int, g: Int, b: Int -> r < 130 && g in 110..190 && b > 200 }
            val rain = page.rows(weather, card, blue).runs().lastOrNull { it.count() > 4 }
            cards = HomeCards(lastLine(28..split - 14), rain?.let { box(weather, it, blue) }, lastLine(weather), panels.last().count())
        }
        return cards!!
    }

    /**
     * The clock and the weather get the height that the rest of the home page leaves them. In a laptop window with a
     * warning that is less than they need: they must get smaller then. They used to lose their lower lines (the hint
     * about rain, the sunrise, with old data even the date and the wind).
     */
    @Test fun homePageLosesNoLineInALaptopWindow() {
        val now = forecast.current!!.time
        fun warnings(n: Int) = (1..n).map { Alert("w$it", "Flood Warning", "Flood Warning for the test", "", "Severe", "Likely", "Expected", "Test County", "", "", null, null, null, "NWS Test", "") }
        for ((name, alerts) in listOf(
            "no warning" to Loadable(warnings(0), updated = now),
            "one warning" to Loadable(warnings(1), updated = now),
            "six warnings, not refreshed for 3 hours" to Loadable(warnings(6), error = "No network connection", updated = now.minusSeconds(3 * 3600)),
        )) {
            val whole = homeCards(1366, 1200, alerts)   // room for everything at full size
            for ((window, least) in listOf((1366 to 768) to 0.7, (1366 to 700) to 0.5, DEFAULT_WINDOW to 0.9)) {   // 700: maximised on a screen of 768
                val shown = homeCards(window.first, window.second, alerts)
                fun check(line: String, now: Pair<Int, Int>?, full: Pair<Int, Int>?): Double {
                    assertTrue(now != null && full != null, "$name, $window: $line is missing")
                    val scale = now.first.toDouble() / full.first
                    assertTrue(scale in least..1.01, "$name, $window: $line is drawn at ${(scale * 100).toInt()} % of its size, or is another line")
                    assertTrue(abs(now.second - full.second * scale) <= 2, "$name, $window: $line is cut off (${now.second} pixels high, ${full.second} at full size, scale $scale)")
                    return scale
                }
                check("the last line of the clock (sunrise, sunset, moon)", shown.clockLine, whole.clockLine)
                val rain = check("the line about rain", shown.rainLine, whole.rainLine)
                val wear = check("the last line of the weather (what to wear)", shown.wearLine, whole.wearLine)
                assertEquals(rain, wear, 0.02, "$name, $window: the last two lines of the weather have different scales")
            }
        }
    }

    /** The empty appliances box is left out of a low window. An app that fills it keeps it, whatever the height. */
    @Test fun appliancesBoxGoesFirstUnlessItIsUsed() {
        val quiet = Loadable(emptyList<Alert>(), updated = forecast.current!!.time)
        assertTrue(homeCards(DEFAULT_WINDOW.first, DEFAULT_WINDOW.second, quiet).bottomRow in 106..110, "a row with two boxes")   // less the rounded corners
        assertTrue(homeCards(1366, 768, quiet).bottomRow in 30..60, "the summary of the tropics alone, in one line")
        page(Tab.HOME, 1366, 768, forecast, air, 1f, DesktopPlatform(log), quiet, slot = { Box(Modifier.fillMaxSize().background(Color.Magenta)) }) { _, draw ->
            val page = draw()
            val magenta = (0 until 1366 * 768).count { page.has(it % 1366, it / 1366) { r, g, b -> r == 255 && g == 0 && b == 255 } }
            assertTrue(magenta > 600 * 80, "the filled appliances box is gone or too small ($magenta pixels)")
        }
    }

    /** An exception while a page is drawn closes the app. The hourly graph threw one at 800 x 480, and at 1024 x 768 with large text. */
    @Test fun everyPageCanBeDrawnInASmallWindow() {
        for ((w, h) in listOf(1024 to 600, 800 to 480, 480 to 800, 320 to 160)) for (scale in listOf(1f, 1.6f)) for (tab in Tab.entries)
            try { page(tab, w, h, forecast, air, scale, DesktopPlatform(log)) { _, draw -> draw() } }
            catch (e: Exception) { throw AssertionError("$tab in a window of $w x $h with text at ${(scale * 100).toInt()} %: $e", e) }
    }

    private companion object {
        /** Inside of a window of 1600 x 940 (the size of the app's window when it is not maximised) on Windows. */
        val DEFAULT_WINDOW = 1584 to 901
    }
}
