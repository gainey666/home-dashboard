package homedashboard

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LogicTest {
    private fun alert(event: String, severity: String = "Moderate", onset: Long = 0, id: String = event) =
        Alert(id, event, "", "", severity, "", "", "", "", "", null, Instant.ofEpochSecond(onset), null, "", "")

    @Test fun alertLevels() {
        assertEquals(AlertLevel.WARNING, AlertLevel.of("Hurricane Warning"))
        assertEquals(AlertLevel.WARNING, AlertLevel.of("Tornado Emergency"))
        assertEquals(AlertLevel.WATCH, AlertLevel.of("Storm Surge Watch"))
        assertEquals(AlertLevel.ADVISORY, AlertLevel.of("Heat Advisory"))
        assertEquals(AlertLevel.STATEMENT, AlertLevel.of("Hurricane Local Statement"))
        assertEquals(Hazard.SURGE, Hazard.of("Storm Surge Warning"))
        assertEquals(Hazard.TROPICAL, Hazard.of("Tropical Storm Watch"))
        assertEquals(Hazard.TORNADO, Hazard.of("Tornado Watch"))
        assertEquals(Hazard.FLOOD, Hazard.of("Flash Flood Warning"))
    }

    @Test fun alertSeveritySorting() {
        val input = listOf(
            alert("Rip Current Statement", "Moderate"),
            alert("Small Craft Advisory", "Minor"),
            alert("Hurricane Watch", "Severe"),
            alert("Flood Warning", "Severe"),
            alert("Heat Advisory", "Moderate"),
            alert("Tornado Warning", "Extreme"),
            alert("Storm Surge Warning", "Extreme"),
            alert("Tornado Watch", "Severe"),
            alert("Gale Warning", "Moderate"),
            alert("Hurricane Warning", "Extreme"),
        )
        val sorted = AlertSort.sort(input).map { it.event }
        assertEquals(listOf(
            "Tornado Warning", "Storm Surge Warning", "Hurricane Warning", "Flood Warning", "Gale Warning",
            "Hurricane Watch", "Tornado Watch",
            "Heat Advisory", "Small Craft Advisory",
            "Rip Current Statement",
        ), sorted)
        // same level & event: severity, then earlier onset first
        val a = AlertSort.sort(listOf(alert("Wind Advisory", "Minor", 10, "a"), alert("Wind Advisory", "Moderate", 50, "b"), alert("Wind Advisory", "Moderate", 20, "c")))
        assertEquals(listOf("c", "b", "a"), a.map { it.id })
        // real sample (25 event types): every warning before every watch before every advisory
        val real = AlertSort.sort(Nws.parseAlerts(LogicTest::class.java.getResource("/fixtures/nws_alerts_sample.json")!!.readText()))
        assertEquals(real.map { it.level.ordinal }.sorted(), real.map { it.level.ordinal })
    }

    @Test fun newWarningsOnlyOnce() {
        val list = listOf(alert("Hurricane Warning", id = "1"), alert("Hurricane Watch", id = "2"), alert("Tornado Warning", id = "3"))
        assertEquals(listOf("1", "3"), AlertSort.newWarnings(list, emptySet()).map { it.id })
        assertEquals(listOf("3"), AlertSort.newWarnings(list, setOf("1")).map { it.id })
    }

    @Test fun distanceAndBearing() {
        // Tampa -> Miami: ~ 205 statute miles, toward the SE
        val d = Geo.distanceMiles(27.95, -82.46, 25.77, -80.19)
        assertTrue(abs(d - 204.5) < 3, "got $d")
        val b = Geo.bearingDeg(27.95, -82.46, 25.77, -80.19)
        assertTrue(abs(b - 136) < 2, "got $b"); assertEquals("SE", Compass.name(b))
        // cardinal directions and degenerate cases
        assertEquals(0.0, Geo.bearingDeg(0.0, 0.0, 10.0, 0.0), 1e-9)
        assertEquals(90.0, Geo.bearingDeg(0.0, 0.0, 0.0, 10.0), 1e-9)
        assertEquals(180.0, Geo.bearingDeg(10.0, 0.0, 0.0, 0.0), 1e-9)
        assertEquals(270.0, Geo.bearingDeg(0.0, 10.0, 0.0, 0.0), 1e-9)
        assertEquals(0.0, Geo.distanceMiles(27.95, -82.46, 27.95, -82.46), 1e-9)
        // one degree of latitude ~ 69.1 miles
        assertEquals(69.09, Geo.distanceMiles(0.0, 0.0, 1.0, 0.0), 0.05)
        assertEquals(-83.0, Geo.parseNhcCoord("83.0W")); assertEquals(34.2, Geo.parseNhcCoord("34.2N"))
    }

    @Test fun stormFromHome() {
        val s = Tropics.parseCurrentStorms(LogicTest::class.java.getResource("/fixtures/nhc_current_storms_2024-09-27.json")!!.readText())
        val helene = s.first { it.name == "Helene" }   // 34.2N 83.0W (NE Georgia) seen from Tampa
        val r = assertNotNull(Tropics.fromHome(helene, 27.95, -82.46))
        assertTrue(abs(r.miles - 432) < 5, "got ${r.miles}")
        assertEquals("N", r.compass)
    }

    @Test fun categories() {
        assertEquals(null, Tropics.category(63)); assertEquals(1, Tropics.category(64)); assertEquals(2, Tropics.category(83))
        assertEquals(3, Tropics.category(96)); assertEquals(4, Tropics.category(113)); assertEquals(5, Tropics.category(137))
        assertEquals("Major Hurricane (Cat 4)", Tropics.typeName("HU", 120))
    }

    @Test fun nextAdvisorySchedule() {
        val s = Tropics.parseCurrentStorms(LogicTest::class.java.getResource("/fixtures/nhc_current_storms_2024-09-27.json")!!.readText())
        val helene = s.first { it.name == "Helene" }   // watches/warnings -> 3-hourly
        val isaac = s.first { it.name == "Isaac" }     // none -> 6-hourly at 03/09/15/21Z
        val now = Instant.parse("2024-09-27T13:10:00Z")
        assertEquals(Instant.parse("2024-09-27T15:00:00Z"), Tropics.nextAdvisory(isaac, now))
        assertEquals(Instant.parse("2024-09-27T15:00:00Z"), Tropics.nextAdvisory(helene, now))
        assertEquals(Instant.parse("2024-09-27T18:00:00Z"), Tropics.nextAdvisory(helene, Instant.parse("2024-09-27T15:00:00Z")))
        assertEquals(Instant.parse("2024-09-28T03:00:00Z"), Tropics.nextAdvisory(isaac, Instant.parse("2024-09-27T22:30:00Z")))
    }

    @Test fun hourlyWindow() {
        val f = OpenMeteo.parseForecast(LogicTest::class.java.getResource("/fixtures/openmeteo_forecast.json")!!.readText())
        val first = f.hours.first().time
        // 14:37 into the 3rd hour -> window starts at that hour
        val now = first.plusSeconds(2 * 3600 + 37 * 60)
        val w = Insights.hourlyWindow(f.hours, now, 12)
        assertEquals(12, w.size)
        assertEquals(first.plusSeconds(2 * 3600), w.first().time)
        assertTrue(w.zipWithNext().all { (a, b) -> b.time.epochSecond - a.time.epochSecond == 3600L })
        // exactly on the hour -> that hour included
        assertEquals(first.plusSeconds(3600), Insights.hourlyWindow(f.hours, first.plusSeconds(3600), 3).first().time)
        // near the end: shorter, never past data
        assertEquals(2, Insights.hourlyWindow(f.hours, f.hours.last().time.minusSeconds(3600), 12).size)
        assertTrue(Insights.hourlyWindow(f.hours, now, 0).isEmpty())
        // 3+ days available
        assertTrue(Insights.hourlyWindow(f.hours, now, 96).size == 96)
        val days = Insights.dailyWindow(f.days, now, f.zone, 10)
        assertEquals(LocalDate.of(2026, 12, 10), days.first().date)
    }

    @Test fun displayZoneFollowsTheLocation() {
        val f = OpenMeteo.parseForecast(LogicTest::class.java.getResource("/fixtures/openmeteo_forecast.json")!!.readText())
        val tampa = ZoneId.of("America/New_York")
        val fallback = ZoneId.of("UTC")
        // zone stored with the location (picked from the city search) wins
        assertEquals(tampa, Insights.displayZone(HomeLocation("Tampa", 27.95, -82.46, "America/New_York"), null, fallback))
        // location typed as coordinates: the zone the weather service reports for that point
        assertEquals(tampa, Insights.displayZone(HomeLocation("27.95, -82.46", 27.95, -82.46), f, fallback))
        assertEquals(tampa, Insights.displayZone(HomeLocation("x", 27.95, -82.46, "Not/AZone"), f, fallback))
        // nothing known yet: the computer's zone
        assertEquals(fallback, Insights.displayZone(HomeLocation(), null, fallback))
        // 2026-12-10 23:30 UTC is 6:30 PM on the 10th in Tampa
        val t = Instant.parse("2026-12-10T23:30:00Z")
        assertEquals(18, t.atZone(Insights.displayZone(HomeLocation("x", 27.95, -82.46), f, fallback)).hour)
    }

    @Test fun hintsAndSun() {
        val f = OpenMeteo.parseForecast(LogicTest::class.java.getResource("/fixtures/openmeteo_forecast.json")!!.readText())
        val now = f.current!!.time
        assertNotNull(Insights.rainHint(f, now))
        assertTrue(Insights.wearHint(f, now).isNotBlank())
        // our solar calc agrees with Open-Meteo's sunrise/sunset for Tampa within 3 minutes
        val (sr, ss) = Astro.sunTimes(LocalDate.of(2026, 12, 10), 27.95, -82.46)
        assertTrue(abs(sr!!.epochSecond - f.days[0].sunrise!!.epochSecond) < 180, "sunrise $sr vs ${f.days[0].sunrise}")
        assertTrue(abs(ss!!.epochSecond - f.days[0].sunset!!.epochSecond) < 180, "sunset $ss vs ${f.days[0].sunset}")
        // a known full moon: 2024-10-17 11:26 UTC
        val m = Astro.moon(Instant.parse("2024-10-17T11:26:00Z"))
        assertEquals("Full moon", m.name); assertTrue(m.illumination > 0.99)
        assertEquals("New moon", Astro.moon(Instant.parse("2024-10-02T18:49:00Z")).name)
    }

    @Test fun prepList() {
        val p = PrepList.defaults()
        assertTrue(p.items.size > 20 && p.sections.size == 5)
        val first = p.items.first()
        val t = p.toggle(first.id)
        assertEquals(1, t.doneCount)
        val added = t.add("Documents", "Passport")
        assertEquals("Passport", added.items[added.items.indexOfLast { it.section == "Documents" }].text)
        assertEquals(p.items.size, added.remove(added.items.first { it.text == "Passport" }.id).items.size)
        assertEquals(0, t.uncheckAll().doneCount)
        val json = prettyJson.encodeToString(PrepList.serializer(), added)
        assertEquals(added, prettyJson.decodeFromString(PrepList.serializer(), json))
    }

    @Test fun configDefaultsLeaveLocationEmpty() {
        val c = DashboardConfig()
        assertTrue(!c.location.isSet)
        val json = prettyJson.encodeToString(DashboardConfig.serializer(), c)
        assertTrue(json.contains("\"lat\": null"))
        assertEquals("mph", c.units.wind); assertEquals("fahrenheit", c.units.temperature); assertEquals("inch", c.units.precipitation)
        assertTrue(c.hourlyHours >= 72)
    }

    /** The name of a feed is the credit next to its headlines: the BBC's terms ask for "BBC News", NPR's for "NPR". */
    @Test fun defaultFeedsHaveTheNamesTheirPublishersAskFor() {
        assertEquals("BBC News", DEFAULT_FEEDS.single { "bbc" in it.url }.name)
        assertTrue("NPR" in DEFAULT_FEEDS.single { "npr.org" in it.url }.name)
    }

    @Test fun urgentEventsWithoutAUsualEndingAreWarnings() {
        assertEquals(AlertLevel.WARNING, AlertLevel.of("Evacuation Immediate"))
        assertEquals(AlertLevel.WARNING, AlertLevel.of("Extreme Fire Danger", "Extreme", "Immediate"))
        assertEquals(AlertLevel.OTHER, AlertLevel.of("Extreme Fire Danger", "Moderate", "Expected"))
        assertEquals(AlertLevel.OTHER, AlertLevel.of("Short Term Forecast", "Minor", "Immediate"))
        // named levels are not changed by severity
        assertEquals(AlertLevel.WATCH, AlertLevel.of("Hurricane Watch", "Extreme", "Immediate"))
        assertEquals(AlertLevel.STATEMENT, AlertLevel.of("Special Weather Statement", "Severe", "Immediate"))
        val evac = Alert("e", "Evacuation Immediate", "", "", "Extreme", "", "Immediate", "", "", "", null, null, null, "", "")
        val list = listOf(alert("Rip Current Statement"), alert("Heat Advisory"), evac)
        assertEquals("Evacuation Immediate", AlertSort.sort(list).first().event)
        assertEquals(listOf("e"), AlertSort.newWarnings(list, emptySet()).map { it.id })
    }

    @Test fun endedAlertsCanBeDropped() {
        val now = Instant.parse("2025-06-01T20:00:00Z")
        fun a(id: String, ends: String?) = Alert(id, "Tornado Warning", "", "", "", "", "", "", "", "", null, null, ends?.let(Instant::parse), "", "")
        val list = listOf(a("over", "2025-06-01T14:30:00Z"), a("running", "2025-06-01T21:00:00Z"), a("open", null))
        assertEquals(listOf("running", "open"), AlertSort.stillActive(list, now).map { it.id })
    }

    /** Tab label and home banner: a list that could not be refreshed is counted and coloured without its ended alerts. */
    @Test fun staleListCountsOnlyAlertsStillInEffect() {
        val now = Instant.parse("2025-06-01T20:00:00Z")
        fun a(id: String, event: String, ends: String?) = Alert(id, event, "", "", "", "", "", "", "", "", null, null, ends?.let(Instant::parse), "", "")
        val list = AlertSort.sort(listOf(a("over", "Tornado Warning", "2025-06-01T14:30:00Z"), a("running", "Heat Advisory", "2025-06-01T21:00:00Z"), a("open", "Flood Watch", null)))
        // current list: everything the service sent, the warning on top
        val fresh = AlertSort.inEffect(Loadable(list, updated = now.minusSeconds(60)), now, 2, 3)!!
        assertEquals(3, fresh.size); assertEquals(AlertLevel.WARNING, fresh.first().level)
        // refresh failed: the ended warning neither counts nor sets the colour
        val failed = AlertSort.inEffect(Loadable(list, error = "x", updated = now.minusSeconds(60)), now, 2, 3)!!
        assertEquals(listOf("open", "running"), failed.map { it.id }); assertEquals(AlertLevel.WATCH, failed.first().level)
        // no error, but older than three intervals: the same
        assertEquals(2, AlertSort.inEffect(Loadable(list, updated = now.minusSeconds(3600)), now, 2, 3)!!.size)
        // every alert of a stale list is over: nothing to count
        assertEquals(0, AlertSort.inEffect(Loadable(listOf(a("over", "Tornado Warning", "2025-06-01T14:30:00Z")), error = "x", updated = now.minusSeconds(60)), now, 2, 3)!!.size)
        // nothing loaded yet
        assertEquals(null, AlertSort.inEffect(Loadable(), now, 2, 3))
    }

    /**
     * The weather service gives some alerts no end ("until further notice": floods, hurricane warnings), only a time at
     * which the message runs out. When the connection is down at that time, the alert must not be taken for over.
     */
    @Test fun alertWithoutAnEndTimeKeepsCountingOffline() {
        val runsOut = Instant.parse("2025-06-01T19:00:00Z")
        fun parsed(ends: String, vtec: String) = Nws.parseAlerts("""{"features":[{"properties":{"id":"a","event":"Flood Warning","status":"Actual",
            "messageType":"Update","severity":"Severe","onset":"2025-06-01T09:00:00-04:00","ends":$ends,"expires":"2025-06-01T15:00:00-04:00",
            "parameters":{$vtec}}}]}""")
        fun counted(list: List<Alert>, now: Instant) = AlertSort.inEffect(Loadable(list, error = "No network connection", updated = runsOut.minusSeconds(1800)), now, 2, 3)!!.size

        val open = parsed("null", """"VTEC":["/O.CON.KXXX.FL.W.0006.000000T0000Z-000000T0000Z/"]""")
        val noCode = parsed("null", "")
        for (list in listOf(open, noCode)) {
            val a = list.single()
            assertEquals(null, a.ends); assertEquals(runsOut, a.expires)
            // until the message runs out it simply stands; after that it is counted on, with a note that it may still be in effect
            assertEquals(1, counted(list, runsOut.minusSeconds(60))); assertTrue(!a.mayStillApply(runsOut.minusSeconds(60)))
            for (later in listOf(runsOut, runsOut.plusSeconds(300), runsOut.plusSeconds(3 * 86400))) {
                assertEquals(1, counted(list, later), "$later"); assertTrue(a.mayStillApply(later) && !a.endPassed(later), "$later")
            }
        }
        assertTrue(open.single().untilFurtherNotice && !noCode.single().untilFurtherNotice)
        // the same warning with an end time: over when that time has passed, not when the message runs out
        val ending = parsed("\"2025-06-01T18:00:00-04:00\"", """"VTEC":["/O.CON.KXXX.FL.W.0006.000000T0000Z-250601T2200Z/"]""")
        assertEquals(1, counted(ending, runsOut.plusSeconds(300)))
        assertEquals(0, counted(ending, Instant.parse("2025-06-01T22:00:00Z")))
        ending.single().let { assertTrue(!it.untilFurtherNotice && !it.mayStillApply(runsOut.plusSeconds(300)) && it.endPassed(Instant.parse("2025-06-01T22:00:00Z"))) }
    }

    @Test fun freshness() {
        val now = Instant.parse("2025-06-01T12:00:00Z")
        assertTrue(Freshness.isStale(null, now, 2, 3))
        assertTrue(!Freshness.isStale(now.minusSeconds(6 * 60), now, 2, 3))
        assertTrue(Freshness.isStale(now.minusSeconds(6 * 60 + 1), now, 2, 3))
        assertTrue(!Freshness.suspect(Loadable(listOf(1), updated = now.minusSeconds(60)), now, 2, 3))
        assertTrue(Freshness.suspect(Loadable(listOf(1), updated = now.minusSeconds(3600)), now, 2, 3))
        assertTrue(Freshness.suspect(Loadable(listOf(1), error = "x", updated = now), now, 2, 3))
        assertTrue(Freshness.suspect(Loadable<List<Int>>(error = "x"), now, 2, 3))
        assertTrue(!Freshness.suspect(Loadable<List<Int>>(), now, 2, 3))     // nothing loaded yet, no error: just loading
    }

    @Test fun retryDelayAfterFailures() {
        val min = 60_000L
        assertEquals(15 * min, Backoff.delayMillis(15, 0))
        assertEquals(listOf(1L, 2, 4, 8, 15, 15), (1..6).map { Backoff.delayMillis(15, it) / min })
        assertEquals(listOf(1L, 2, 2), (1..3).map { Backoff.delayMillis(2, it) / min })
        assertEquals(60 * min, Backoff.delayMillis(60, 500))
        assertEquals(min, Backoff.delayMillis(0, 0))
    }

    @Test fun networkErrorsInPlainWords() {
        val host = "api.weather.gov"
        assertEquals("No network connection (cannot reach $host)", NetErrors.describe(java.net.UnknownHostException(host), host))
        assertEquals("No network connection (cannot reach $host)", NetErrors.describe(java.io.IOException("x", java.net.ConnectException("refused")), host))
        assertEquals("$host did not answer (timed out)", NetErrors.describe(java.net.SocketTimeoutException("timeout"), host))
        assertEquals("unexpected end of stream", NetErrors.describe(java.io.IOException("unexpected end of stream"), host))
    }

    @Test fun wearHintUsesTheConfiguredUnits() {
        val now = Instant.parse("2025-06-01T12:00:00Z")
        fun hour(i: Long, feelsC: Double, gustKmh: Double) = Hour(now.plusSeconds(i * 3600), feelsC, feelsC, 0, 0.0, 0, "", gustKmh, 0, gustKmh, null, true)
        val metric = Units("celsius", "kmh", "mm")
        val f = Forecast("test", ZoneId.of("UTC"), null, listOf(hour(0, 14.0, 20.0), hour(1, 28.0, 64.4)), emptyList(), units = metric)
        val hint = Insights.wearHint(f, now)
        assertTrue(hint.contains("warming to 28°C"), hint)
        assertTrue(hint.contains("gusts 64 km/h"), hint)
        assertTrue(!hint.contains("°F") && !hint.contains("mph"), hint)
        val us = Forecast("test", ZoneId.of("UTC"), null, listOf(hour(0, 57.0, 10.0), hour(1, 82.0, 40.0)), emptyList())
        assertTrue(Insights.wearHint(us, now).contains("warming to 82°F") && Insights.wearHint(us, now).contains("gusts 40 mph"))
    }

    @Test fun recentMapKeepsOnlyTheLastUsed() {
        val m = RecentMap<String, Int>(3)
        m["a"] = 1; m["b"] = 2; m["c"] = 3
        m["a"]                      // used: "b" is now the oldest
        m["d"] = 4
        assertEquals(setOf("c", "a", "d"), m.keys.toSet())
        repeat(100) { m["k$it"] = it }
        assertEquals(3, m.size)
    }
}
