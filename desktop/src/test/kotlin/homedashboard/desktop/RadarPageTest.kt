package homedashboard.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
import homedashboard.ui.LightPalette
import homedashboard.ui.Palette
import homedashboard.ui.RadarLayout
import homedashboard.ui.RadarPlayback
import homedashboard.ui.RadarPictures
import homedashboard.ui.Tab
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.lang.management.ManagementFactory
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    /** A made-up background map of the real size: light, with a grid of grey "roads". */
    private val baseMap: ByteArray by lazy {
        val img = BufferedImage(Radar.BASE_WIDTH, Radar.BASE_HEIGHT, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply {
            color = Color(236, 236, 228); fillRect(0, 0, img.width, img.height)
            color = Color(150, 150, 150)
            for (x in 0 until img.width step 40) drawLine(x, 0, x, img.height)
            for (y in 0 until img.height step 40) drawLine(0, y, img.width, y)
            dispose()
        }
        ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }
    private fun loopWithMaps(frames: List<RadarFrame>) = RadarLoop(conus, 27.95, -82.46, frames, baseMap, baseMap)

    /** Counts what is made (decoded, or copied with a colour filter) and what is given back. */
    private class Counting(private val real: DashboardPlatform, private val beforeDecode: () -> Unit = {}) : DashboardPlatform by real {
        val decoded = AtomicInteger(); val released = AtomicInteger()
        val alive: Int get() = decoded.get() - released.get()
        override fun decodeImage(bytes: ByteArray): ImageBitmap? { beforeDecode(); return real.decodeImage(bytes)?.also { decoded.incrementAndGet() } }
        override fun filteredCopy(image: ImageBitmap, filter: ColorFilter): ImageBitmap = real.filteredCopy(image, filter).also { decoded.incrementAndGet() }
        override fun releaseImage(image: ImageBitmap) { released.incrementAndGet(); real.releaseImage(image) }
    }

    /** Leaving the page (or a newer loop arriving) while pictures are being decoded must not leave them to the garbage collector. */
    @Test fun cancelledWhileDecodingGivesEveryPictureBack() = runBlocking<Unit> {
        val start = Instant.parse("2025-06-01T18:00:00Z")
        val frames = (0 until 7).map { frame(start.plusSeconds(600L * it)) }
        // called from one thread of its own (like the window's thread), and from the pool that also does the decoding:
        // the two take different ways through the coroutine library
        val ownThread = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            for (caller in listOf(ownThread, Dispatchers.Default)) {
                val started = CountDownLatch(1); val go = CountDownLatch(1)
                val platform = Counting(DesktopPlatform(log)) { started.countDown(); go.await(20, TimeUnit.SECONDS) }
                val pictures = RadarPictures(platform, releaseDelayMs = 0)
                val job = launch(caller) { pictures.show(loopWithMaps(frames), darkMap = true, greyNewest = true) }
                assertTrue(started.await(20, TimeUnit.SECONDS), "decoding started")
                job.cancel()
                go.countDown()
                job.join()
                assertTrue(job.isCancelled)
                // decoding ran to its end (14 radar pictures, 2 maps and their 2 dark copies, 2 grey copies of the newest
                // picture), nothing was shown, everything was given back
                assertEquals(20, platform.decoded.get(), "$caller")
                assertEquals(0, pictures.decoded, "$caller"); assertEquals(0, platform.alive, "$caller")
            }
        } finally { ownThread.close() }
        val platform = Counting(DesktopPlatform(log))
        val pictures = RadarPictures(platform, releaseDelayMs = 0)
        // the page works normally afterwards; the light originals of the dark maps are not kept
        pictures.show(loopWithMaps(frames), darkMap = true)
        assertEquals(16, pictures.decoded); assertEquals(16, platform.alive)
        val before = platform.decoded.get()
        pictures.show(loopWithMaps(frames), darkMap = true)
        assertEquals(before, platform.decoded.get(), "nothing is made again for the same loop and theme")
        // switching the theme makes the two maps again and frees the old ones; the radar pictures are kept
        pictures.show(loopWithMaps(frames), darkMap = false)
        assertEquals(before + 2, platform.decoded.get()); assertEquals(16, platform.alive)
        // not current any more: one colourless copy of the newest picture per map, made once, freed when current again
        pictures.show(loopWithMaps(frames), greyNewest = true)
        assertEquals(18, pictures.decoded); assertEquals(18, platform.alive); assertEquals(before + 4, platform.decoded.get())
        pictures.show(loopWithMaps(frames), greyNewest = true)
        assertEquals(before + 4, platform.decoded.get())
        pictures.show(loopWithMaps(frames))
        assertEquals(16, pictures.decoded); assertEquals(16, platform.alive)
        pictures.clear()
        assertEquals(0, platform.alive)
    }

    @Test fun loopCutsBackToTheOldestPictureWithoutBlending() {
        val n = 7
        // forward steps blend two neighbouring pictures
        for (i in 0 until n - 1) { assertEquals(i + 1, RadarPlayback.next(i, n)); assertTrue(RadarPlayback.fadesInto(i + 1, i)) }
        // newest back to oldest: a cut, pictures an hour apart are never blended
        assertEquals(0, RadarPlayback.next(n - 1, n)); assertFalse(RadarPlayback.fadesInto(0, n - 1))
        assertEquals(0, RadarPlayback.next(0, 1)); assertFalse(RadarPlayback.fadesInto(0, 0))
        // the time label and the tick stand for the picture that is drawn stronger
        assertEquals(2, RadarPlayback.labelled(2, 3, 0.1f)); assertEquals(2, RadarPlayback.labelled(2, 3, 0.49f))
        assertEquals(3, RadarPlayback.labelled(2, 3, 0.5f)); assertEquals(3, RadarPlayback.labelled(2, 3, 1f))
    }

    @Test fun layoutFitsEveryWindowShape() {
        val gap = RadarLayout.GAP
        // 1920x1080 and 1366x768 (page area without tab bar, heading and padding): the close map at full height, the rest beside it
        for ((w, h) in listOf(1888f to 896f, 1334f to 584f)) {
            val p = RadarLayout.plan(w, h)
            assertEquals(RadarLayout.Kind.BESIDE, p.kind, "$w x $h")
            assertEquals(h * 1.25f, p.localWidth, 0.5f)
            assertTrue(p.localWidth + gap + p.regionalWidth <= w + 0.5f)
            // the text block fits under the wider map
            assertTrue(p.regionalWidth / 1.25f + RadarLayout.INFO_HEIGHT <= h + 0.5f, "$w x $h")
        }
        // 2560x1080: three in a row, no empty band between the maps, and the text keeps its column
        val wide = RadarLayout.plan(2528f, 896f)
        assertEquals(RadarLayout.Kind.ACROSS, wide.kind)
        assertTrue(wide.regionalWidth > 900f, "wider map is ${wide.regionalWidth} wide")
        assertTrue(wide.localWidth + gap + wide.regionalWidth + gap + RadarLayout.INFO_WIDTH <= 2528f + 0.5f)
        // 1280x1024, 1600x1200, 1920x1200, 1680x1050: the close map cannot have the full height. Its time and loop
        // marks go under it, so no empty band is left there, and the wider map keeps the colour key under it.
        for ((w, h) in listOf(1248f to 840f, 1568f to 1016f, 1888f to 1050f, 1648f to 900f)) {
            val square = RadarLayout.plan(w, h)
            assertEquals(RadarLayout.Kind.BESIDE_SPLIT, square.kind, "$w x $h")
            val used = square.localWidth / 1.25f + RadarLayout.TEXT_GAP + RadarLayout.TIME_HEIGHT
            assertTrue(used <= h + 0.5f && used >= h - 60f, "$w x $h: close map and its text use $used of $h")
            assertTrue(square.regionalWidth >= 360f, "$w x $h: wider map is ${square.regionalWidth} wide")
            assertTrue(square.localWidth + gap + square.regionalWidth <= w + 0.5f)
            assertTrue(square.regionalWidth / 1.25f + RadarLayout.TEXT_GAP + RadarLayout.KEY_HEIGHT <= h + 0.5f)
        }
        // the close map gives up at most 5 % of its width for that; 1280x800 would lose more and keeps the text beside it
        assertTrue(RadarLayout.plan(1888f, 1050f).localWidth >= 1888f * 0.62f * 0.95f && RadarLayout.plan(1648f, 900f).localWidth >= 1648f * 0.62f * 0.95f)
        assertEquals(RadarLayout.Kind.BESIDE, RadarLayout.plan(1248f, 650f).kind)
        // a larger text size keeps more room under the close map
        assertTrue(RadarLayout.plan(1248f, 840f, 1.5f).let { it.kind == RadarLayout.Kind.BESIDE_SPLIT && it.localWidth / 1.25f + 16f + 150f <= 840.5f })
        // 1080x1920 upright: stacked, both maps large, the text keeps its height
        val tall = RadarLayout.plan(1048f, 1736f)
        assertEquals(RadarLayout.Kind.STACKED, tall.kind)
        assertTrue(tall.localWidth > 900f && tall.regionalWidth > 700f, "$tall")
        assertTrue((tall.localWidth + tall.regionalWidth) / 1.25f + RadarLayout.INFO_HEIGHT + 2 * gap <= 1736f + 0.5f)
        // a larger text size keeps more room for the text
        assertTrue(RadarLayout.plan(1888f, 896f, 1.5f).regionalWidth < RadarLayout.plan(1888f, 896f).regionalWidth)
        // a small upright window with large text: the close map keeps a useful size, there is no wider map
        RadarLayout.plan(568f, 750f, 1.6f).let { assertTrue(it.kind == RadarLayout.Kind.STACKED && it.localWidth > 350f && it.regionalWidth == 0f, "$it") }
        // whatever the window and the text size: nothing wider than the page, and no third column for a map of a few pixels
        for (scale in listOf(0.8f, 1f, 1.4f, 1.6f)) for (w in 300..2600 step 20) for (h in 100..1500 step 20) RadarLayout.plan(w.toFloat(), h.toFloat(), scale).let {
            assertTrue(it.localWidth in 0f..w + 0.5f && it.localWidth / 1.25f <= h + 0.5f, "$w x $h at $scale: $it")
            if (it.kind == RadarLayout.Kind.ACROSS) assertTrue(it.regionalWidth / 1.25f >= RadarLayout.LEAST_MAP_HEIGHT * scale - 0.5f, "$w x $h at $scale: $it")
            if (it.kind != RadarLayout.Kind.STACKED) assertTrue(it.localWidth + gap + it.regionalWidth <= w + 0.5f, "$w x $h at $scale: $it")
        }
        // tiny windows do not produce negative sizes
        for ((w, h) in listOf(300f to 200f, 200f to 300f, 0f to 0f)) RadarLayout.plan(w, h).let { assertTrue(it.localWidth >= 0f && it.regionalWidth >= 0f, "$w x $h: $it") }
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

    /** A drawn page. [loading] = the same page before any of its pictures was decoded. */
    private class Rendered(val image: org.jetbrains.skia.Image, val frameMillis: List<Long> = emptyList(), val loading: Rendered? = null) {
        private val bitmap = Bitmap.makeFromImage(image)

        /** Share of the page that looks different from [other]; one pixel in 16 x 16 is compared. */
        fun differsFrom(other: Rendered): Double {
            val spots = (8 until image.height step 16).flatMap { y -> (8 until image.width step 16).map { x -> x to y } }
            return spots.count { (x, y) -> bitmap.getColor(x, y) != other.bitmap.getColor(x, y) }.toDouble() / spots.size
        }

        /** Every frame is a copy of the whole page outside the Java heap: not left to the garbage collector. */
        fun close() { bitmap.close(); image.close() }

        fun rgb(x: Int, y: Int): Triple<Int, Int, Int> { val c = bitmap.getColor(x, y); return Triple((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF) }
        fun count(xs: IntRange, ys: IntRange, test: (Triple<Int, Int, Int>) -> Boolean): Int = ys.sumOf { y -> xs.count { x -> test(rgb(x, y)) } }

        /** The colour of the made-up radar pictures as drawn on the close map: the most frequent colour there that is not page background. */
        private val radarColour: Triple<Int, Int, Int> by lazy {
            (0 until image.height).flatMap { y -> (20 until image.width * 2 / 5).map { x -> rgb(x, y) } }
                .filter { (r, g, b) -> r + g + b > 150 }.groupingBy { it }.eachCount().maxBy { it.value }.key
        }
        /** The first row, from the top, in which a map is drawn between [xs]. Null = there is none. */
        fun topOfMap(xs: IntRange): Int? = (0 until image.height).firstOrNull { y -> xs.count { x -> rgb(x, y) == radarColour } >= 10 }
    }

    /**
     * Renders the Radar page without a window (drawn by the processor, like the app with software rendering) and
     * saves the last frame to build/radar-test. The pictures are decoded on other threads, which can take long on a
     * busy computer: the page is drawn until they are on it, not for a fixed time. [timedMs] > 0: keeps drawing for
     * that long afterwards and reports how long each frame took.
     */
    private fun render(name: String, loaded: Instant, now: Instant, fail: Boolean = false, width: Int = 1920, height: Int = 1080,
                       palette: Palette = DarkPalette, animate: Boolean = false, maps: Boolean = false, timedMs: Long = 0, textScale: Float = 1f): Rendered {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val frames = (0 until 7).map { frame(loaded.minusSeconds(120 + 600L * (6 - it))) }
        val api = StillApi { if (maps) loopWithMaps(frames) else loop(frames) }
        var clock = loaded
        val ctl = DashboardController(api, scope, null, DashboardConfig(location = HomeLocation("Tampa", 27.95, -82.46, "America/New_York"), textScale = textScale), { clock })
        try {
            runBlocking { assertTrue(ctl.refreshRadar()) }
            clock = now
            if (fail) { api.answer = { throw IOException("No network connection (cannot reach ${Radar.HOST})") }; runBlocking { ctl.refreshRadar() } }
            val ui = DashboardUiState(Tab.RADAR).apply { radarAnimate = animate }
            // nothing is decoded before the page was drawn without its pictures
            val decode = CountDownLatch(1)
            val platform = Counting(DesktopPlatform(log)) { decode.await(WAIT_SECONDS, TimeUnit.SECONDS) }
            val scene = ImageComposeScene(width, height, Density(1f)) { DashboardTheme(palette, textScale) { HomeDashboard(ctl, platform, ui) } }
            val began = System.nanoTime()
            fun draw(frames: Int) = repeat(frames) { scene.render(System.nanoTime() - began).close(); Thread.sleep(30) }
            draw(3)
            val loading = Rendered(scene.render(System.nanoTime() - began))
            decode.countDown()
            val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS)
            do {
                Thread.sleep(30)
                val page = Rendered(scene.render(System.nanoTime() - began))
                val drawn = page.differsFrom(loading) > PICTURES_SHARE
                page.close()
                assertTrue(drawn || System.nanoTime() < limit, "$name: the pictures are not on the page after $WAIT_SECONDS s (${platform.decoded.get()} decoded)")
            } while (!drawn)
            draw(5)
            val times = ArrayList<Long>()
            val timedUntil = System.currentTimeMillis() + timedMs
            while (System.currentTimeMillis() < timedUntil) {
                val t0 = System.nanoTime()
                val frame = scene.render(t0 - began)
                times += (System.nanoTime() - t0) / 1_000_000
                frame.close()
                Thread.sleep(15)
            }
            val img = scene.render(System.nanoTime() - began)
            File("build/radar-test").apply { mkdirs() }.resolve("$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
            return Rendered(img, times, loading)
        } finally { ctl.stop(); scope.cancel() }
    }

    @Test fun oldRadarLosesItsColour() {
        val loaded = Instant.parse("2025-06-01T18:15:00Z")
        // a point of the big map away from the labels, the rings and the home marker
        val (r, g, b) = render("current", loaded, loaded.plusSeconds(60)).rgb(200, 900)
        assertTrue(g > r + 60 && g > b + 60, "current radar is drawn in colour, was $r,$g,$b")
        // the refresh failed: same pictures, but grey
        val failed = render("failed", loaded, loaded.plusSeconds(360), fail = true).rgb(200, 900)
        assertTrue(abs(failed.first - failed.second) < 12 && abs(failed.second - failed.third) < 12, "radar that could not be refreshed is grey, was $failed")
    }

    /** "Background map not available" is for a loop without a map. It used to stand there while the pictures were still being decoded. */
    @Test fun missingMapIsOnlyReportedWhenThereIsNone() {
        val loaded = Instant.parse("2025-06-01T18:15:00Z")
        val withMaps = render("maps", loaded, loaded.plusSeconds(60), maps = true)
        val withoutMaps = render("no-maps", loaded, loaded.plusSeconds(60))
        // the message is grey text in the lower right corner of the close map; there is nothing else in that corner
        fun message(page: Rendered) = page.count(960..1170, 1030..1058) { (r, g, b) -> r > 110 && b > r && b > 130 }
        assertTrue(message(withoutMaps) > 200, "a loop without a map: the page does not say so (${message(withoutMaps)} grey pixels)")
        assertEquals(0, message(withMaps), "grey pixels on a page with maps")
        for (page in listOf(withMaps, withoutMaps)) assertEquals(0, message(page.loading!!), "a map is called missing before anything was decoded")
    }

    /** The page must stay cheap to draw without a graphics card (software rendering: Raspberry Pi, virtual machines). */
    @Test fun pageIsCheapToDrawWithoutAGraphicsCard() {
        val loaded = Instant.parse("2025-06-01T18:15:00Z")
        for ((name, palette) in listOf("dark" to DarkPalette, "light" to LightPalette)) {
            // playing: 4.5 s covers the pause on the newest picture, the cut back and several cross-fades
            val times = render("timed-$name", loaded, loaded.plusSeconds(60), palette = palette, animate = true, maps = true, timedMs = 4500).frameMillis.sorted()
            val median = times[times.size / 2]
            println("radar frame time, $name, playing: median $median ms, slowest ${times.last()} ms, ${times.size} frames")
            // was about 3,000 to 4,600 ms with bicubic smoothing and the dark-map colour filter applied on every frame
            assertTrue(median < FRAME_LIMIT_MS, "$name: a frame of the playing Radar page took $median ms (median of ${times.size})")
        }
        // not current (grey, standing still)
        val stale = render("timed-failed", loaded, loaded.plusSeconds(360), fail = true, maps = true, timedMs = 1500).frameMillis.sorted()
        println("radar frame time, not current: median ${stale[stale.size / 2]} ms, slowest ${stale.last()} ms, ${stale.size} frames")
        assertTrue(stale[stale.size / 2] < FRAME_LIMIT_MS, "a frame of the stale Radar page took ${stale[stale.size / 2]} ms")
    }

    /** Every window shape shows both maps, the whole colour key and the credit line. */
    @Test fun nothingIsCutOffInOtherWindowShapes() {
        val loaded = Instant.parse("2025-06-01T18:15:00Z")
        for ((w, h) in listOf(1920 to 1080, 1366 to 768, 2560 to 1080, 1280 to 1024, 1920 to 1200, 1080 to 1920)) {
            val page = render("shape-${w}x$h", loaded, loaded.plusSeconds(60), width = w, height = h, maps = true)
            // the last entry of the colour key ("extreme or hail", magenta) is on the page as a whole swatch of 36 x 20
            val magenta = page.count(0 until w, 0 until h) { (r, g, b) -> r == 0xD9 && g == 0x57 && b == 0xE8 }
            assertTrue(magenta >= 36 * 20 * 9 / 10, "$w x $h: colour key cut off ($magenta magenta pixels)")
            // green "rain" of both maps: the close map and a wider map of a useful size
            val green = page.count(0 until w, 0 until h) { (r, g, b) -> g > r + 50 && g > b + 50 }
            assertTrue(green > w * h * 35 / 100, "$w x $h: the maps cover only ${green * 100 / (w * h)} % of the window")
            // the credit line (light text on the dark page) is inside the window; in the upright layout it follows the text block
            if (h == 1024 || h == 1200) {
                // nothing but page background in the lower left corner would be the empty band under the close map
                val bg = page.rgb(w - 3, h - 3)
                fun used(y: Int) = (20 until 600).any { x -> page.rgb(x, y).let { (r, g, b) -> abs(r - bg.first) > 24 || abs(g - bg.second) > 24 || abs(b - bg.third) > 24 } }
                val lowest = (h - 1 downTo 0).first { used(it) }
                // was about 255 px (1280x1024) and 114 px (1920x1200) before the time moved under the map
                assertTrue(lowest >= h - 16 - 100, "$w x $h: ${h - 16 - lowest} px of empty page under the close map")
            }
            if (w > h) {
                val credit = page.count(w / 2 until w - 16, h - 42 until h - 16) { (r, g, b) -> r > 140 && g > 140 && b > 140 }
                assertTrue(credit > 40, "$w x $h: credit line not at the bottom of the page ($credit light pixels)")
            }
        }
    }

    /**
     * A small window with large text has no room for everything. The wider map must not be drawn over the tab bar, the
     * heading and the warning above it (its shape is fixed, so it used to do that when no height was left for it), and
     * the warning, the buttons, the whole colour key and the credit line must stay.
     */
    @Test fun smallWindowsWithLargeTextKeepWhatMatters() {
        val loaded = Instant.parse("2025-06-01T18:15:00Z")
        fun inAccent(page: Rendered, w: Int): Int = page.count(0 until w, 0 until page.topOfMap(20 until w * 2 / 5)!!) { (r, g, b) -> g > r + 60 && b > r + 80 }
        val key = mapOf("very light" to 0x5A86C8, "light" to 0x22A022, "moderate" to 0xF2D21A, "heavy" to 0xD9261C, "extreme or hail" to 0xD957E8)
        for ((scale, windows) in listOf(1.4f to listOf(1024 to 600, 1024 to 768, 600 to 1024), 1.6f to listOf(1024 to 600, 1024 to 768), 1f to listOf(800 to 480))) {
            // the tab bar and the heading with room to spare: the selected tab, both buttons and the link, all in the accent colour
            val whole = inAccent(render("small-reference-$scale", loaded, loaded.plusSeconds(60), textScale = scale), 1920)
            for ((w, h) in windows) for (old in listOf(false, true)) {
                val name = "$w x $h, text ${(scale * 100).toInt()} %" + if (old) ", not refreshed for 3 hours" else ""
                val page = render("small-${w}x$h-$scale${if (old) "-old" else ""}", loaded, loaded.plusSeconds(if (old) 3 * 3600 + 600 else 60), fail = old, width = w, height = h, textScale = scale)
                val close = page.topOfMap(20 until w * 2 / 5)!!
                val wider = page.topOfMap(w * 72 / 100 until w - 20)
                assertTrue(wider == null || wider >= close, "$name: the wider map starts at $wider, over what is above the maps (the close map starts at $close)")
                val accent = inAccent(page, w)
                assertTrue(accent in whole * 85 / 100..whole * 115 / 100, "$name: a tab, a button or the link is cut off or covered ($accent of $whole pixels)")
                for ((entry, rgb) in key) {
                    val n = page.count(0 until w, 0 until h) { (r, g, b) -> (r shl 16) + (g shl 8) + b == rgb }
                    assertTrue(n >= 36 * 20 * 9 / 10, "$name: '$entry' of the colour key is cut off ($n pixels)")
                }
                val credit = page.count(w / 2 until w - 16, h - 42 until h - 16) { (r, g, b) -> r > 140 && g > 140 && b > 140 }
                if (w > h) assertTrue(credit > 40, "$name: credit line not at the bottom of the page ($credit light pixels)")
                // the frame of the warning: two pixels at its top and two at its bottom, from one side of the page to the other
                val frame = (0 until close).count { y -> page.count(16 until w - 16, y..y) { (r, g, b) -> r == 0xF5 && g == 0x7C && b == 0 } >= (w - 32) * 9 / 10 }
                assertEquals(if (old) 4 else 0, frame, "$name: rows of the warning's frame")
            }
        }
    }

    private companion object {
        /** Generous: a busy build machine must not fail this, the old page (seconds per frame) must. */
        const val FRAME_LIMIT_MS = 700L

        /** Longest wait for the pictures, and the share of the page that has changed when they are drawn (the close map alone is more). */
        const val WAIT_SECONDS = 30L
        const val PICTURES_SHARE = 0.1
    }
}
