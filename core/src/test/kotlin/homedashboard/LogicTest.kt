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
}
