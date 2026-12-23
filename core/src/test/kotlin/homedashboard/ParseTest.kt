package homedashboard

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Weather, alert and geocoding fixtures are real responses recorded 2026-12-10 for Tampa FL (27.95,-82.46); NHC storm/outlook
 * from the 2024-09-27 web archive. geocode_tampa.json is cut down to the Florida match. The news feed fixtures (rss_sample,
 * rss_html_sample, atom_sample) are hand-written.
 */
class ParseTest {
    private fun fx(name: String) = ParseTest::class.java.getResource("/fixtures/$name")!!.readText()

    @Test fun openMeteoForecast() {
        val f = OpenMeteo.parseForecast(fx("openmeteo_forecast.json"))
        assertEquals(ZoneId.of("America/New_York"), f.zone)
        val c = assertNotNull(f.current)
        assertEquals(71.9, c.temp); assertEquals(76.8, c.feels); assertEquals(91, c.humidity)
        assertEquals("Overcast", c.text); assertEquals(210, c.windDir); assertEquals(14.8, c.gust); assertFalse(c.isDay)
        assertEquals(240, f.hours.size)                  // 10 days hourly
        assertEquals(10, f.days.size)
        assertEquals(LocalDate.of(2026, 12, 10), f.days[0].date)
        assertEquals(Instant.ofEpochSecond(1796904611), f.days[0].sunrise)
        assertEquals(8, f.quarters.size)
        assertTrue(f.hours.all { it.temp != null && it.pop != null && it.gust != null })
        assertTrue(f.days.all { (it.hi ?: 0.0) >= (it.lo ?: 0.0) })
    }

    @Test fun openMeteoAirAndGeocode() {
        val a = OpenMeteo.parseAir(fx("openmeteo_air.json"))
        assertEquals(63, a.usAqi); assertEquals(5.6, a.pm25)
        assertTrue(a.pollen.isEmpty(), "CAMS pollen is Europe-only: all null for Florida")
        val g = OpenMeteo.parseGeocode(fx("geocode_tampa.json"))
        assertEquals("Tampa, Florida, United States", g[0].label)
        assertEquals(27.94752, g[0].lat); assertEquals("America/New_York", g[0].timezone)
        assertEquals("Tampa", OpenMeteo.parseGeocode(fx("geocode_zip.json")).single().name)
        assertTrue(OpenMeteo.geocodeUrl("33602").endsWith("&countryCode=US"))
        assertFalse(OpenMeteo.geocodeUrl("Tampa").contains("countryCode"))
    }

    @Test fun nwsPointHourlyDaily() {
        val p = Nws.parsePoint(fx("nws_points.json"))
        assertEquals("https://api.weather.gov/gridpoints/TBW/71,98/forecast/hourly", p.hourlyUrl)
        assertEquals("Tampa", p.city); assertEquals(ZoneId.of("America/New_York"), p.zone)
        val h = Nws.parseHourly(fx("nws_forecast_hourly.json"), Units())
        assertTrue(h.size >= 72, "NWS hourly covers 3+ days (${h.size})")
        assertEquals(72.0, h[0].temp); assertEquals(8, h[0].pop); assertEquals(6.0, h[0].wind); assertEquals(203, h[0].windDir)
        val hc = Nws.parseHourly(fx("nws_forecast_hourly.json"), Units(temperature = "celsius", wind = "kmh"))
        assertTrue(abs(hc[0].temp!! - 22.22) < 0.01); assertTrue(abs(hc[0].wind!! - 9.656) < 0.01)
        val d = Nws.parseDaily(fx("nws_forecast.json"), Units(), p.zone)
        assertTrue(d.size in 7..8)
        assertTrue(d.dropLast(1).all { it.hi != null && it.lo != null }); assertEquals(54.0, d[0].lo); assertEquals(76.0, d[0].hi)
    }

    @Test fun nwsAlerts() {
        val point = Nws.parseAlerts(fx("nws_alerts_point.json"))
        assertEquals("Rip Current Statement", point.single().event)
        assertEquals(AlertLevel.STATEMENT, point.single().level)
        assertTrue(point.single().description.startsWith("* WHAT"))
        val all = Nws.parseAlerts(fx("nws_alerts_sample.json"))
        assertTrue(all.size >= 20)
        assertTrue(all.none { it.event == "Test Message" }, "status=Test is filtered")
        // the end of the event and the end of the message are two different times
        val wind = all.first { it.event == "High Wind Warning" }
        assertEquals(Instant.parse("2026-12-11T15:00:00Z"), wind.ends); assertEquals(Instant.parse("2026-12-10T23:30:00Z"), wind.expires)
        // no end of the event given: the time the message runs out is not passed off as one
        val statement = all.first { it.event == "Special Weather Statement" }
        assertNull(statement.ends); assertEquals(Instant.parse("2026-12-10T10:00:00Z"), statement.expires); assertFalse(statement.untilFurtherNotice)
    }

    @Test fun windParsing() {
        assertEquals(10.0, Nws.parseWind("5 to 10 mph", Units()))
        assertNull(Nws.parseWind("", Units()))
        assertEquals(203, Compass.toDegrees("SSW")); assertNull(Compass.toDegrees("bogus"))
        assertEquals("SSW", Compass.name(203)); assertEquals("N", Compass.name(355.0)); assertEquals("N", Compass.name(-5.0))
    }

    @Test fun nhcCurrentStorms() {
        assertTrue(Tropics.parseCurrentStorms(fx("nhc_current_storms.json")).isEmpty())
        val s = Tropics.parseCurrentStorms(fx("nhc_current_storms_2024-09-27.json"))
        assertTrue(s.size >= 3)
        val helene = s.first { it.name == "Helene" }
        assertEquals(50, helene.intensityKt); assertEquals(58, helene.windMph); assertEquals(972, helene.pressureMb)
        assertEquals("Tropical Storm", helene.typeName); assertNull(helene.category)
        assertEquals(34.2, helene.lat); assertEquals(-83.0, helene.lon)
        assertTrue(helene.hasWatchesWarnings)
        assertEquals("https://www.nhc.noaa.gov/storm_graphics/AT09/AL092024_5day_cone_with_line_and_wind.png", helene.coneImageUrl)
        val isaac = s.first { it.name == "Isaac" }
        assertEquals("HU", isaac.classification); assertEquals(1, isaac.category); assertFalse(isaac.hasWatchesWarnings)
        assertEquals("https://www.nhc.noaa.gov/storm_graphics/EP10/EP102024_5day_cone_with_line_and_wind.png", s.first { it.name == "John" }.coneImageUrl)
    }

    @Test fun nhcOutlook() {
        val o = Tropics.parseOutlook(fx("nhc_gtwo_2024-09-27.xml"))
        val atl = o.first { it.basin == "atl" }
        assertTrue(atl.text.contains("Tropical Weather Outlook"))
        assertEquals("https://www.nhc.noaa.gov/xgtwo/two_atl_7d0.png", atl.image7d)
        assertEquals(2, atl.systems.size)
        assertEquals("Eastern and Central Tropical Atlantic", atl.systems[0].title)
        assertEquals(10, atl.systems[0].chance48h); assertEquals(40, atl.systems[0].chance7d)
        assertEquals(0, atl.systems[1].chance48h); assertEquals(30, atl.systems[1].chance7d)
        // off-season (live 2026-12-10): items exist but carry no text
        val off = Tropics.parseOutlook(fx("nhc_gtwo.xml"))
        assertTrue(off.any { it.basin == "atl" }); assertTrue(off.all { it.systems.isEmpty() })
    }

    @Test fun feedsRssAtom() {
        // the three feed fixtures below are hand-written (made-up stories on example.* hosts)
        val plain = Feeds.parse("Radio", fx("rss_sample.xml"))
        assertEquals(7, plain.size)
        assertTrue(plain.all { it.title.isNotBlank() && it.link.startsWith("https://") && it.published != null })
        assertEquals("Old clock tower's bell rings again after repairs", plain[0].title)
        assertEquals(Instant.parse("2026-12-10T07:13:14Z"), plain[0].published)
        val wire = Feeds.parse("Wire", fx("rss_html_sample.xml"))
        assertEquals(6, wire.size)
        assertEquals("https://news.example.com/article/footbridge-mill-creek-1000", wire[0].link, "tracking parameters dropped")
        assertFalse(wire[0].summary.contains("<"), "HTML stripped")
        assertFalse(wire[0].summary.contains("var x"), "script dropped")
        assertTrue(wire[0].summary.length <= 321); assertTrue(wire[0].summary.endsWith("…"))
        val atom = Feeds.parse("Gadgets", fx("atom_sample.xml"))
        assertEquals(4, atom.size); assertTrue(atom.all { it.link.startsWith("https://") && it.published != null })
        assertEquals("https://gadgets.example.net/tech/2000/pocket-weather-station", atom[0].link, "rel=alternate link wins")
        assertEquals(Instant.parse("2026-12-09T21:00:00Z"), atom[0].published)
        val spc = Feeds.parse("SPC", fx("rss_spc.xml")); assertTrue(spc.isNotEmpty())
        val nhc = Feeds.parse("NHC", fx("nhc_index_at.xml")); assertEquals(1, nhc.size)
        assertNotNull(Feeds.parseDate("Thu, 10 Dec 2026 08:20:06 UTC"))
        assertNotNull(Feeds.parseDate("Thu, 10 Dec 2026 08:20:06 GMT"))
        assertNotNull(Feeds.parseDate("2026-12-10T08:20:06-05:00"))
    }

    @Test fun trackingParamsStripped() {
        assertEquals("https://ex.com/a?id=5#top", Feeds.cleanUrl("https://ex.com/a?utm_source=rss&id=5&fbclid=XYZ&utm_medium=feed#top"))
        assertEquals("https://ex.com/a", Feeds.cleanUrl("https://ex.com/a?utm_campaign=x&gclid=1"))
        assertEquals("https://ex.com/a?q=1", Feeds.cleanUrl("https://ex.com/a?q=1"))
        assertEquals("https://ex.com/a", Feeds.cleanUrl("https://ex.com/a"))
        assertTrue(Feeds.isSafeLink("https://x.org")); assertFalse(Feeds.isSafeLink("javascript:alert(1)")); assertFalse(Feeds.isSafeLink("file:///c:/x"))
    }

    @Test fun xxeIsNotExpanded() {
        val evil = """<?xml version="1.0"?><!DOCTYPE r [<!ENTITY x SYSTEM "file:///c:/windows/win.ini">]><rss><channel><item><title>a&x;</title><link>https://a.b</link></item></channel></rss>"""
        val r = runCatching { Feeds.parse("x", evil) }
        r.onSuccess { assertFalse(it.single().title.contains("fonts", ignoreCase = true)) }  // parsed without the file, or rejected
    }

    @Test fun htmlToText() {
        assertEquals("a & b\nc’d", Html.toText("<p>a &amp; b<br>c&#8217;d</p>"))
    }
}
