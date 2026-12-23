package homedashboard

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Radar page logic. No network: the map services are replaced by [FakeMaps]; the capabilities fixture is hand-written. */
class RadarTest {
    private val tampaLat = 27.95
    private val tampaLon = -82.46
    private val conus = Radar.MOSAICS.first { it.id == "conus" }

    private fun t(s: String) = Instant.parse(s)

    /** Picture times every two minutes (12 seconds past), like the real service: [count] of them ending at [newest]. */
    private fun everyTwoMinutes(newest: Instant, count: Int = 60) = (0 until count).map { newest.minusSeconds(120L * it) }.reversed()

    private fun capabilities(times: List<Instant>) =
        """<WMS_Capabilities xmlns="http://www.opengis.net/wms"><Capability><Layer><Layer><Dimension name="time">${times.joinToString(",")}</Dimension></Layer></Layer></Capability></WMS_Capabilities>"""

    /** The first bytes of a PNG file (signature + header chunk) with the given size; enough for the checks. */
    private fun png(width: Int = RadarView.REGIONAL.pixelWidth, height: Int = RadarView.REGIONAL.pixelHeight, tag: Int = 0): ByteArray {
        fun int(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
        return byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + int(13) + "IHDR".toByteArray() +
            int(width) + int(height) + byteArrayOf(8, 6, 0, 0, 0) + int(tag) + ByteArray(8)
    }

    private val errorPage = """<?xml version="1.0"?><ServiceExceptionReport><ServiceException>no</ServiceException></ServiceExceptionReport>""".toByteArray()

    /** Stands in for the radar and map services and records every request. */
    private class FakeMaps(var times: List<Instant>, private val caps: (List<Instant>) -> String, private val picture: (Int, Int) -> ByteArray, private val errorPage: ByteArray) :
        HomeApi(createHttpClient()) {
        val requests = CopyOnWriteArrayList<String>()
        /** Substrings of URLs that answer with the service's error page instead of a picture. */
        val broken = CopyOnWriteArrayList<String>()
        var offline = false

        override suspend fun text(url: String, accept: String?): String {
            requests += url
            if (offline) throw IOException("No network connection (cannot reach ${Radar.HOST})")
            return caps(times)
        }

        override suspend fun bytes(url: String): ByteArray {
            requests += url
            if (offline) throw IOException("No network connection (cannot reach ${Radar.HOST})")
            if (broken.any { it in url }) return errorPage
            // a picture of the size the URL asks for (the background map says size=w,h)
            val w = Regex("[?&]width=(\\d+)").find(url)?.groupValues?.get(1)?.toInt() ?: Regex("size=(\\d+),").find(url)!!.groupValues[1].toInt()
            val h = Regex("[?&]height=(\\d+)").find(url)?.groupValues?.get(1)?.toInt() ?: Regex("size=\\d+,(\\d+)").find(url)!!.groupValues[1].toInt()
            return picture(w, h)
        }

        fun count(part: String) = requests.count { part in it }
    }

    private fun maps(newest: Instant = t("2025-06-01T18:14:12Z")) = FakeMaps(everyTwoMinutes(newest), ::capabilities, { w, h -> png(w, h) }, errorPage)

    // ---- where and what to ask

    @Test fun mosaicByLocation() {
        assertEquals("conus", Radar.mosaicFor(tampaLat, tampaLon)?.id)
        assertEquals("conus", Radar.mosaicFor(24.55, -81.78)?.id)        // Key West is inside two boxes: mainland wins
        assertEquals("alaska", Radar.mosaicFor(61.22, -149.90)?.id)
        assertEquals("hawaii", Radar.mosaicFor(21.31, -157.86)?.id)
        assertEquals("carib", Radar.mosaicFor(18.47, -66.11)?.id)
        assertEquals("guam", Radar.mosaicFor(13.44, 144.79)?.id)
        assertNull(Radar.mosaicFor(51.5074, -0.1278))                    // London
        assertNull(Radar.mosaicFor(-33.87, 151.21))                      // Sydney
        assertEquals("alaska_bref_qcd", Radar.mosaicFor(61.22, -149.90)?.layer)
    }

    @Test fun mapCentreIsRounded() {
        assertEquals(27.95 to -82.46, Radar.centre(27.9506, -82.4572))
        assertEquals(27.95 to -82.46, Radar.centre(27.9461, -82.4639))
        assertEquals(-33.87 to 151.21, Radar.centre(-33.8688, 151.2093))
    }

    @Test fun boxAroundHome() {
        for (view in RadarView.entries) {
            val b = Radar.box(tampaLat, tampaLon, view)
            val width = b.maxX - b.minX; val height = b.maxY - b.minY
            // the requested real-world width, stretched by the map projection
            assertEquals(2 * view.halfWidthKm * 1000 / cos(tampaLat * PI / 180), width, 1.0)
            assertEquals(1 / Radar.ASPECT, height / width, 1e-9)
            assertEquals(Radar.ASPECT, view.pixelWidth.toDouble() / view.pixelHeight, 1e-9)
            // home is in the middle
            val x = (b.minX + b.maxX) / 2; val y = (b.minY + b.maxY) / 2
            assertEquals(tampaLon, x / 20037508.34 * 180, 1e-6)
            assertEquals(tampaLat, atan(exp(y / 20037508.34 * PI)) * 360 / PI - 90, 1e-6)
        }
        val local = Radar.box(tampaLat, tampaLon, RadarView.LOCAL)
        assertEquals(-9349213.0, local.minX, 2.0); assertEquals(-9009598.0, local.maxX, 2.0)
        assertTrue(Radar.box(tampaLat, tampaLon, RadarView.REGIONAL).let { it.minX < local.minX && it.maxY > local.maxY })
        assertEquals(190, RadarView.LOCAL.widthMiles); assertEquals(300, RadarView.LOCAL.widthKm)
        assertEquals(1120, RadarView.REGIONAL.widthMiles); assertEquals(1800, RadarView.REGIONAL.widthKm)
        // the poles do not break the maths
        assertTrue(Radar.box(90.0, 0.0, RadarView.LOCAL).let { it.minY.isFinite() && it.maxY.isFinite() })
    }

    @Test fun urls() {
        val box = Radar.Box(-9349212.4, 3106825.1, -9009598.2, 3378516.9)
        assertEquals("-9349212,3106825,-9009598,3378517", box.param())
        assertEquals("https://opengeo.ncep.noaa.gov/geoserver/conus/conus_bref_qcd/ows?service=WMS&version=1.3.0&request=GetCapabilities",
            Radar.capabilitiesUrl(conus))
        assertEquals("https://opengeo.ncep.noaa.gov/geoserver/conus/conus_bref_qcd/ows?service=WMS&version=1.1.1&request=GetMap&format=image/png8" +
            "&transparent=true&srs=EPSG:3857&layers=conus_bref_qcd&styles=&bbox=-9349212,3106825,-9009598,3378517&width=800&height=640&time=2025-06-01T18:14:07Z",
            Radar.frameUrl(conus, RadarView.REGIONAL, box, t("2025-06-01T18:14:07Z")))
        assertTrue("&width=400&height=320&" in Radar.frameUrl(conus, RadarView.LOCAL, box, t("2025-06-01T18:14:07Z")))
        assertTrue("format=image/png&" in Radar.frameUrl(conus, RadarView.REGIONAL, box, t("2025-06-01T18:14:07Z"), "image/png"))
        assertEquals("https://basemap.nationalmap.gov/arcgis/rest/services/USGSTopo/MapServer/export?bbox=-9349212,3106825,-9009598,3378517" +
            "&bboxSR=3857&imageSR=3857&size=1200,960&format=png&f=image", Radar.baseMapUrl(box))
        // only the rounded centre ever appears in a request
        val all = Radar.frameUrl(conus, RadarView.LOCAL, Radar.box(27.95, -82.46, RadarView.LOCAL), t("2025-06-01T18:14:07Z")) + Radar.baseMapUrl(Radar.box(27.95, -82.46, RadarView.REGIONAL))
        assertFalse("27.9" in all || "82.4" in all)
    }

    // ---- frame times

    @Test fun timesFromCapabilities() {
        val times = Radar.parseTimes(RadarTest::class.java.getResource("/fixtures/radar_capabilities.xml")!!.readText())
        assertEquals(listOf("2025-06-01T18:06:10Z", "2025-06-01T18:08:11Z", "2025-06-01T18:10:12Z", "2025-06-01T18:12:09Z", "2025-06-01T18:14:07Z").map(::t), times)
        assertEquals(emptyList(), Radar.parseTimes("<WMS_Capabilities><Capability/></WMS_Capabilities>"))
        // WMS 1.1.1 calls the element Extent
        assertEquals(listOf(t("2025-06-01T18:00:00Z")), Radar.parseTimes("""<WMT_MS_Capabilities><Extent name="time">2025-06-01T18:00:00Z</Extent></WMT_MS_Capabilities>"""))
        assertFailsWith<Exception> { Radar.parseTimes("<html>Service unavailable") }
    }

    @Test fun framesFollowTheClockMarks() {
        val first = Radar.pickFrames(everyTwoMinutes(t("2025-06-01T18:14:12Z")))
        assertEquals(listOf("17:20:12", "17:30:12", "17:40:12", "17:50:12", "18:00:12", "18:10:12", "18:14:12").map { t("2025-06-01T${it}Z") }, first)
        // four minutes later only the newest frame is different, so only that one is downloaded
        val later = Radar.pickFrames(everyTwoMinutes(t("2025-06-01T18:18:12Z")))
        assertEquals(first.dropLast(1) + t("2025-06-01T18:18:12Z"), later)
        // exactly on a mark: no duplicate
        val onMark = Radar.pickFrames(everyTwoMinutes(t("2025-06-01T18:20:00Z")))
        assertEquals(7, onMark.size); assertEquals(onMark.distinct(), onMark); assertEquals(t("2025-06-01T18:20:00Z"), onMark.last())
        // gaps in the list simply give fewer frames; never more than the limit, always oldest first
        assertEquals(listOf(t("2025-06-01T17:31:00Z"), t("2025-06-01T18:14:12Z")), Radar.pickFrames(listOf(t("2025-06-01T18:14:12Z"), t("2025-06-01T17:31:00Z"), t("2025-06-01T15:00:00Z"))))
        assertEquals(listOf(t("2025-06-01T18:14:12Z")), Radar.pickFrames(listOf(t("2025-06-01T18:14:12Z"))))
        assertEquals(emptyList(), Radar.pickFrames(emptyList()))
        val dense = Radar.pickFrames((0 until 7200).map { t("2025-06-01T16:00:00Z").plusSeconds(it.toLong()) })
        assertTrue(dense.size <= Radar.MAX_FRAMES); assertEquals(dense.sorted(), dense)
    }

    @Test fun downloadsAreChecked() {
        assertTrue(Radar.isFrame(png(), RadarView.REGIONAL)); assertTrue(Radar.isFrame(png(400, 320), RadarView.LOCAL))
        assertFalse(Radar.isFrame(png(), RadarView.LOCAL))               // not the size that was asked for
        assertFalse(Radar.isFrame(png(width = 1, height = 1), RadarView.REGIONAL))   // a placeholder is not a frame
        assertFalse(Radar.isFrame(errorPage, RadarView.REGIONAL)); assertFalse(Radar.isPicture(errorPage))
        assertFalse(Radar.isFrame(ByteArray(0), RadarView.LOCAL)); assertFalse(Radar.isPicture(ByteArray(0)))
        assertTrue(Radar.isPicture(png(1200, 960)))
        assertTrue(Radar.isPicture(byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ByteArray(64)))   // JPEG
    }

    // ---- never look current when old

    @Test fun health() {
        val now = t("2025-06-01T18:20:00Z")
        fun loop(newest: Instant) = RadarLoop(conus, tampaLat, tampaLon, listOf(RadarFrame(newest, png(), png())), null, null)
        val fresh = Loadable(loop(now.minusSeconds(300)), updated = now.minusSeconds(60))
        assertEquals(RadarHealth.CURRENT, Radar.health(fresh, now, 5))
        // a failed refresh: the old pictures stay, marked
        assertEquals(RadarHealth.FAILED, Radar.health(fresh.copy(error = "No network connection"), now, 5))
        // not refreshed for more than two intervals (page was closed, computer asleep)
        assertEquals(RadarHealth.CURRENT, Radar.health(fresh.copy(updated = now.minusSeconds(10 * 60)), now, 5))
        assertEquals(RadarHealth.NOT_REFRESHED, Radar.health(fresh.copy(updated = now.minusSeconds(10 * 60 + 1)), now, 5))
        // the download worked but the service has nothing recent
        assertEquals(RadarHealth.CURRENT, Radar.health(Loadable(loop(now.minus(Radar.OLD_PICTURE)), updated = now), now, 5))
        assertEquals(RadarHealth.OLD_PICTURE, Radar.health(Loadable(loop(now.minus(Radar.OLD_PICTURE).minusSeconds(1)), updated = now), now, 5))
        assertEquals(RadarHealth.OLD_PICTURE, Radar.health(Loadable(RadarLoop(conus, tampaLat, tampaLon, emptyList(), null, null), updated = now), now, 5))
        // a picture that was recent when it came and grew old while waiting for the next refresh: not the service's fault
        val waiting = Loadable(loop(now.minusSeconds(21 * 60)), updated = now.minusSeconds(9 * 60))
        assertEquals(RadarHealth.AGED, Radar.health(waiting, now, 5))
        assertEquals(now.plusSeconds(60), Radar.nextRefresh(waiting, 10))
        // nothing loaded yet: nothing to distrust
        assertEquals(RadarHealth.CURRENT, Radar.health(Loadable(), now, 5))
        assertEquals(RadarHealth.FAILED, Radar.health(Loadable(error = "HTTP 503 from ${Radar.HOST}"), now, 5))
    }

    /** An interval from an older config (the slider once went to 30) must not grey a healthy radar between refreshes. */
    @Test fun longIntervalFromAnOldConfigIsCapped() {
        assertEquals(10, Radar.MAX_INTERVAL_MINUTES)
        assertEquals(10, Radar.intervalMinutes(30)); assertEquals(5, Radar.intervalMinutes(5)); assertEquals(1, Radar.intervalMinutes(0))
        val now = t("2025-06-01T18:20:00Z")
        fun at(pictureAgeAtRefresh: Long, sinceRefresh: Long): RadarHealth {
            val updated = now.minusSeconds(sinceRefresh * 60)
            val l = RadarLoop(conus, tampaLat, tampaLon, listOf(RadarFrame(updated.minusSeconds(pictureAgeAtRefresh * 60), png(), png())), null, null)
            return Radar.health(Loadable(l, updated = updated), now, 30)
        }
        // refreshed every 10 minutes at most, a normal picture (up to 6 minutes old on arrival) stays current all the way
        for (age in 2L..6L) for (since in 0L..10L) assertEquals(RadarHealth.CURRENT, at(age, since), "picture $age min old, $since min after the refresh")
        // the reported case: 4 minutes old on arrival, 17 minutes later. Not current, but never blamed on the service
        assertEquals(RadarHealth.AGED, at(4, 17))
        // a refresh that is really overdue says so
        assertEquals(RadarHealth.NOT_REFRESHED, at(4, 21))
        // the worst wait that still counts as refreshed, with the slowest normal picture, stays inside the limit
        assertTrue(Duration.ofMinutes(Radar.MAX_INTERVAL_MINUTES + 6L) < Radar.OLD_PICTURE)
    }

    @Test fun rangeRings() {
        // 50 miles on a map that is 300 km wide
        assertEquals(80.4672 / 300, RadarView.LOCAL.ringRadius(50), 1e-9)
        for (v in RadarView.entries) for (m in v.ringMiles) {
            // the whole ring is on the map: its diameter is less than the map's height (width / ASPECT)
            assertTrue(v.ringRadius(m) * 2 < 1 / Radar.ASPECT, "$m mi on $v")
        }
    }

    // ---- downloading

    @Test fun refreshDownloadsOnlyNewFrames() = runBlocking<Unit> {
        val api = maps()
        val first = api.radar(tampaLat, tampaLon)
        assertEquals(7, first.frames.size); assertEquals(t("2025-06-01T18:14:12Z"), first.newest)
        assertEquals(first.frames.map { it.time }.sorted(), first.frames.map { it.time })
        assertNotNull(first.baseLocal); assertNotNull(first.baseRegional)
        assertEquals(1, api.count("GetCapabilities")); assertEquals(14, api.count("GetMap")); assertEquals(2, api.count("basemap"))
        assertTrue(api.requests.filter { "GetMap" in it }.all { "format=image/png8" in it })

        api.requests.clear()
        api.times = everyTwoMinutes(t("2025-06-01T18:18:12Z"))
        val second = api.radar(tampaLat, tampaLon, first)
        assertEquals(t("2025-06-01T18:18:12Z"), second.newest); assertEquals(7, second.frames.size)
        assertEquals(1, api.count("GetCapabilities")); assertEquals(2, api.count("GetMap")); assertEquals(0, api.count("basemap"))
        assertSame(first.frames[0], second.frames[0]); assertSame(first.baseLocal, second.baseLocal)
        // the frame that fell out of the loop is gone: the loop cannot grow
        assertFalse(second.frames.any { it.time == first.newest })

        // another place: nothing is reused
        api.requests.clear()
        val miami = api.radar(25.77, -80.19, second)
        assertEquals(14, api.count("GetMap")); assertEquals(2, api.count("basemap"))
        assertEquals(25.77, miami.lat)
    }

    @Test fun errorPageInsteadOfAPictureIsAFailure() = runBlocking<Unit> {
        val api = maps()
        api.broken += "time=2025-06-01T18:14:12Z"
        val e = assertFailsWith<IOException> { api.radar(tampaLat, tampaLon) }
        assertEquals("The radar service (opengeo.ncep.noaa.gov) did not send a picture", e.message)
        // it stopped at the newest frame (asked in both formats) instead of loading the rest first
        assertEquals(2, api.count("GetMap"))

        // an older frame that fails is left out; the loop still works
        api.broken.clear(); api.broken += "time=2025-06-01T17:40:12Z"
        val loop = api.radar(tampaLat, tampaLon)
        assertEquals(6, loop.frames.size); assertFalse(loop.frames.any { it.time == t("2025-06-01T17:40:12Z") })

        // no times at all
        api.times = emptyList()
        assertEquals("The radar service (opengeo.ncep.noaa.gov) lists no pictures", assertFailsWith<IOException> { api.radar(tampaLat, tampaLon) }.message)
        // outside coverage nothing is requested
        api.requests.clear()
        assertEquals(Radar.OUTSIDE_COVERAGE, assertFailsWith<IOException> { api.radar(51.5074, -0.1278) }.message)
        assertEquals(0, api.requests.size)
    }

    @Test fun fallsBackToPlainPngAndWorksWithoutBackgroundMap() = runBlocking<Unit> {
        val api = maps()
        api.broken += "format=image/png8"; api.broken += "basemap"
        val loop = api.radar(tampaLat, tampaLon)
        assertEquals(7, loop.frames.size)
        assertEquals(14, api.count("format=image/png8")); assertEquals(14, api.count("format=image/png&"))
        assertNull(loop.baseLocal); assertNull(loop.baseRegional)
        // the background map is tried again with the next refresh
        api.broken.clear(); api.requests.clear()
        val next = api.radar(tampaLat, tampaLon, loop)
        assertEquals(0, api.count("GetMap")); assertEquals(2, api.count("basemap"))
        assertNotNull(next.baseLocal); assertNotNull(next.baseRegional)
    }

    // ---- controller

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!check()) { if (System.currentTimeMillis() > end) error("timed out waiting for $what"); Thread.sleep(10) }
    }

    private fun withController(loc: HomeLocation = HomeLocation("Tampa", tampaLat, tampaLon, "America/New_York"), clock: () -> Instant = Instant::now,
                               block: suspend CoroutineScope.(DashboardController, FakeMaps) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val api = maps()
        val ctl = DashboardController(api, scope, null, DashboardConfig(location = loc, feeds = emptyList()), clock)
        try { runBlocking { block(ctl, api) } } finally { ctl.stop(); scope.cancel() }
    }

    @Test fun radarIsOnlyDownloadedWhileItsPageIsOpen() {
        var now = t("2025-06-01T18:15:00Z")
        withController(clock = { now }) { ctl, api ->
            ctl.start()
            delay(300)
            assertEquals(0, api.count("GetCapabilities"))                // page closed: nothing
            ctl.refreshAll().join()
            assertEquals(0, api.count("GetCapabilities"))                // not by F5 either
            ctl.setRadarActive(true)
            waitFor("first load") { ctl.radar.value.value != null }
            assertEquals(1, api.count("GetCapabilities")); assertEquals(now, ctl.radar.value.updated)
            ctl.setRadarActive(true)                                     // no change, no restart
            // leaving and coming straight back does not ask again
            ctl.setRadarActive(false); ctl.setRadarActive(true)
            delay(300)
            assertEquals(1, api.count("GetCapabilities"))
            // coming back later refreshes at once
            ctl.setRadarActive(false)
            now = now.plus(DashboardController.RADAR_MIN_GAP).plusSeconds(1)
            ctl.setRadarActive(true)
            waitFor("refresh on return") { api.count("GetCapabilities") == 2 }
            // F5 includes the radar while the page is open
            now = now.plusSeconds(60)
            ctl.refreshAll().join()
            assertEquals(3, api.count("GetCapabilities"))
            assertEquals(14, api.count("GetMap"))                        // frames were reused throughout
        }
    }

    @Test fun failedRadarRefreshKeepsTheOldLoopWithItsAge() {
        var now = t("2025-06-01T18:15:00Z")
        withController(clock = { now }) { ctl, api ->
            assertTrue(ctl.refreshRadar())
            val first = ctl.radar.value
            assertEquals(RadarHealth.CURRENT, Radar.health(first, now, 5))
            now = now.plusSeconds(300)
            api.offline = true
            assertFalse(ctl.refreshRadar())
            val failed = ctl.radar.value
            assertEquals("No network connection (cannot reach opengeo.ncep.noaa.gov)", failed.error)
            assertSame(first.value, failed.value); assertEquals(first.updated, failed.updated)
            assertEquals(RadarHealth.FAILED, Radar.health(failed, now, 5))
            // back online: current again
            api.offline = false
            api.times = everyTwoMinutes(t("2025-06-01T18:18:12Z"))
            assertTrue(ctl.refreshRadar())
            assertNull(ctl.radar.value.error); assertEquals(RadarHealth.CURRENT, Radar.health(ctl.radar.value, now, 5))
        }
    }

    @Test fun noRadarOutsideCoverageOrWhenSwitchedOff() = withController(HomeLocation("London", 51.5074, -0.1278, "Europe/London")) { ctl, api ->
        ctl.setRadarActive(true)
        assertTrue(ctl.refreshRadar())                                   // not a failure to retry
        delay(200)
        assertEquals(0, api.requests.size)
        assertNull(ctl.radar.value.value); assertNull(ctl.radar.value.error)
        // a covered place loads at once (the page is open)
        ctl.setLocation(Place("Tampa", "Florida", "United States", tampaLat, tampaLon, "America/New_York", null))
        waitFor("load after the move") { ctl.radar.value.value != null }
        // moving again clears the old pictures immediately
        ctl.setLocation(Place("Miami", "Florida", "United States", 25.77, -80.19, "America/New_York", null))
        waitFor("pictures for the new place") { ctl.radar.value.value?.lat == 25.77 }
        // switched off in Settings: pictures dropped, nothing more requested
        ctl.updateConfig(ctl.config.value.copy(radar = false))
        assertNull(ctl.radar.value.value)
        fun mapRequests() = api.count("geoserver") + api.count("basemap")      // the forecast loops also use this fake
        val before = mapRequests()
        assertTrue(ctl.refreshRadar())
        delay(200)
        assertEquals(before, mapRequests())
    }

    @Test fun radarIntervalAndDefaults() {
        assertTrue(DashboardConfig().radar)
        assertEquals(5, Refresh().radarMinutes)
        assertEquals(Duration.ofMinutes(20), Radar.OLD_PICTURE)
        // after a failure the radar is tried again after a minute, like every other source
        assertEquals(60_000L, Backoff.delayMillis(Refresh().radarMinutes, 1))
        assertEquals(300_000L, Backoff.delayMillis(Refresh().radarMinutes, 0))
    }
}
