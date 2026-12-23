package homedashboard.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import homedashboard.DashboardConfig
import homedashboard.DashboardController
import homedashboard.HomeApi
import homedashboard.HomeLocation
import homedashboard.Radar
import homedashboard.RadarFrame
import homedashboard.RadarLoop
import homedashboard.RadarView
import homedashboard.createHttpClient
import homedashboard.ui.DarkPalette
import homedashboard.ui.DashboardPlatform
import homedashboard.ui.DashboardTheme
import homedashboard.ui.DashboardUiState
import homedashboard.ui.HomeDashboard
import homedashboard.ui.RadarPictures
import homedashboard.ui.Tab
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.lang.management.ManagementFactory
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Radar page with made-up pictures (plain green "rain" everywhere): memory stays bounded, old radar never looks live. */
class RadarPageTest {
    private val conus = Radar.MOSAICS.first()
    private val log = FileLog(File.createTempFile("hd-radar-test", ".log").apply { deleteOnExit() })

    private fun picture(view: RadarView): ByteArray {
        val img = BufferedImage(view.pixelWidth, view.pixelHeight, BufferedImage.TYPE_INT_ARGB)
        img.createGraphics().apply { color = Color(0, 200, 0); fillRect(0, 0, img.width, img.height); dispose() }
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    private val local = picture(RadarView.LOCAL)
    private val regional = picture(RadarView.REGIONAL)
    private fun frame(time: Instant) = RadarFrame(time, local, regional)
    private fun loop(frames: List<RadarFrame>) = RadarLoop(conus, 27.95, -82.46, frames, null, null)

    /** Counts what is decoded and what is given back. */
    private class Counting(private val real: DashboardPlatform) : DashboardPlatform by real {
        val decoded = AtomicInteger(); val released = AtomicInteger()
        override fun decodeImage(bytes: ByteArray): ImageBitmap? = real.decodeImage(bytes)?.also { decoded.incrementAndGet() }
        override fun releaseImage(image: ImageBitmap) { released.incrementAndGet(); real.releaseImage(image) }
    }

    @Test fun weeksOfRefreshesKeepOnlyTheCurrentLoopInMemory() = runBlocking<Unit> {
        val platform = Counting(DesktopPlatform(log))
        val pictures = RadarPictures(platform, releaseDelayMs = 0)
        val os = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
        val start = Instant.parse("2025-06-01T18:00:00Z")
        var frames = (0 until 7).map { frame(start.plusSeconds(600L * it)) }
        pictures.show(loop(frames))
        assertEquals(14, pictures.decoded); assertEquals(14, platform.decoded.get())
        val before = os.committedVirtualMemorySize
        // 2,000 refreshes that each bring one new frame: about a week with the page always open
        repeat(2000) { i ->
            frames = frames.drop(1) + frame(start.plusSeconds(600L * (7 + i)))
            pictures.show(loop(frames))
            assertEquals(14, pictures.decoded)
            assertEquals(14, platform.decoded.get() - platform.released.get())
        }
        assertEquals(14 + 2000 * 2, platform.decoded.get())          // only the new frame was decoded each time
        val grownMb = (os.committedVirtualMemorySize - before) / 1048576
        println("radar soak: 2000 refreshes, process memory changed by $grownMb MB")
        // without giving the old pictures back this is about 5,000 MB (2,000 times 2.5 MB of pixels)
        assertTrue(grownMb < 200, "memory grew by $grownMb MB")
        // a loop that the service suddenly lists much longer is still cut to the limit
        pictures.show(loop((0 until 40).map { frame(start.plusSeconds(60L * it)) }))
        assertEquals(Radar.MAX_FRAMES * 2, pictures.decoded)
        // closing the page gives everything back
        pictures.clear()
        assertEquals(0, pictures.decoded); assertEquals(platform.decoded.get(), platform.released.get())
        // pictures that cannot be decoded are left out, not shown as blanks
        pictures.show(loop(listOf(RadarFrame(start, ByteArray(40), ByteArray(40)), frame(start.plusSeconds(600)))))
        assertEquals(2, pictures.decoded)
        pictures.clear()
    }

    private class StillApi(var answer: () -> RadarLoop) : HomeApi(createHttpClient()) {
        override suspend fun radar(lat: Double, lon: Double, prev: RadarLoop?): RadarLoop = answer()
    }

    /** Renders the Radar page and returns the colour of a point of the big map (away from labels and the home ring). */
    private fun render(name: String, loaded: Instant, now: Instant, fail: Boolean): Triple<Int, Int, Int> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val frames = (0 until 7).map { frame(loaded.minusSeconds(120 + 600L * (6 - it))) }
        val api = StillApi { loop(frames) }
        var clock = loaded
        val ctl = DashboardController(api, scope, null, DashboardConfig(location = HomeLocation("Tampa", 27.95, -82.46, "America/New_York")), { clock })
        try {
            runBlocking { assertTrue(ctl.refreshRadar()) }
            clock = now
            if (fail) { api.answer = { throw IOException("No network connection (cannot reach ${Radar.HOST})") }; runBlocking { ctl.refreshRadar() } }
            val ui = DashboardUiState(Tab.RADAR).apply { radarAnimate = false }
            val scene = ImageComposeScene(1920, 1080, Density(1f)) { DashboardTheme(DarkPalette) { HomeDashboard(ctl, DesktopPlatform(log), ui) } }
            var t = 0L
            val until = System.currentTimeMillis() + 1500
            do { scene.render(t); t += 50_000_000; Thread.sleep(50) } while (System.currentTimeMillis() < until)
            val img = scene.render(t)
            File("build/radar-test").apply { mkdirs() }.resolve("$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            val c = Bitmap.makeFromImage(img).getColor(300, 700)
            scene.close()
            return Triple((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)
        } finally { ctl.stop(); scope.cancel() }
    }

    @Test fun oldRadarLosesItsColour() {
        val loaded = Instant.parse("2025-06-01T18:15:00Z")
        val (r, g, b) = render("current", loaded, loaded.plusSeconds(60), fail = false)
        assertTrue(g > r + 60 && g > b + 60, "current radar is drawn in colour, was $r,$g,$b")
        // the refresh failed: same pictures, but grey
        val failed = render("failed", loaded, loaded.plusSeconds(360), fail = true)
        assertTrue(abs(failed.first - failed.second) < 12 && abs(failed.second - failed.third) < 12, "radar that could not be refreshed is grey, was $failed")
    }
}
