package homedashboard

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Controller behaviour with a fake API: no network. */
class ControllerTest {
    private class FakeApi : HomeApi(createHttpClient()) {
        val forecasts = AtomicInteger(); val alertCalls = AtomicInteger(); val airs = AtomicInteger()
        val stormCalls = AtomicInteger(); val feedCalls = AtomicInteger()
        var alertsAnswer: suspend () -> List<Alert> = { emptyList() }
        var forecastAnswer: suspend (DashboardConfig) -> Forecast = { c -> Forecast(c.location.name, ZoneId.of("UTC"), null, emptyList(), emptyList()) }

        override suspend fun forecast(cfg: DashboardConfig): Forecast { forecasts.incrementAndGet(); return forecastAnswer(cfg) }
        override suspend fun air(lat: Double, lon: Double): AirQuality { airs.incrementAndGet(); return AirQuality(null, null, null, null, null, emptyMap()) }
        override suspend fun alerts(lat: Double, lon: Double): List<Alert> { alertCalls.incrementAndGet(); return alertsAnswer() }
        override suspend fun storms(): List<Storm> { stormCalls.incrementAndGet(); return emptyList() }
        override suspend fun outlook(): List<Outlook> = emptyList()
        override suspend fun feed(f: Feed, max: Int): List<NewsItem> { feedCalls.incrementAndGet(); return emptyList() }
    }

    private val tampa = HomeLocation("Tampa", 27.95, -82.46, "America/New_York")
    private val oneFeed = listOf(Feed("Test", "https://example.invalid/rss"))
    private fun config(loc: HomeLocation = tampa) = DashboardConfig(location = loc, feeds = oneFeed)
    private fun warning(id: String) = Alert(id, "Tornado Warning", "", "", "Extreme", "", "Immediate", "", "", "", null, null, null, "", "")

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!check()) { if (System.currentTimeMillis() > end) error("timed out waiting for $what"); Thread.sleep(10) }
    }

    private fun withController(cfg: DashboardConfig = config(), files: DashboardFiles? = null, clock: () -> Instant = Instant::now,
                               block: suspend CoroutineScope.(DashboardController, FakeApi) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val api = FakeApi()
        val ctl = DashboardController(api, scope, files, cfg, clock)
        try { runBlocking { block(ctl, api) } } finally { ctl.stop(); scope.cancel() }
    }

    @Test fun settingsChangeRestartsOnlyTheLoopsItAffects() = withController { ctl, api ->
        fun counts() = listOf(api.forecasts.get(), api.alertCalls.get(), api.airs.get(), api.stormCalls.get(), api.feedCalls.get())
        ctl.start()
        waitFor("first round") { counts() == listOf(1, 1, 1, 1, 1) }
        // news interval: only the news loop refetches
        ctl.updateConfig(ctl.config.value.let { it.copy(refresh = it.refresh.copy(newsMinutes = 45)) })
        waitFor("news refetch") { api.feedCalls.get() == 2 }
        delay(200)
        assertEquals(listOf(1, 1, 1, 1, 2), counts())
        // wind unit: only the forecast
        ctl.updateConfig(ctl.config.value.let { it.copy(units = it.units.copy(wind = "kmh")) })
        waitFor("forecast refetch") { api.forecasts.get() == 2 }
        delay(200)
        assertEquals(listOf(2, 1, 1, 1, 2), counts())
        // display-only settings: nothing
        ctl.updateConfig(ctl.config.value.copy(theme = "dark", clock24h = true))
        delay(200)
        assertEquals(listOf(2, 1, 1, 1, 2), counts())
        // location: forecast, alerts and air, but not tropics or news
        ctl.setLocation(Place("Miami", "Florida", "United States", 25.77, -80.19, "America/New_York", null))
        waitFor("location refetch") { counts() == listOf(3, 2, 2, 1, 2) }
    }

    @Test fun manualRefreshIsIgnoredWhileRecent() {
        var now = Instant.parse("2025-01-01T12:00:00Z")
        withController(clock = { now }) { ctl, api ->
            repeat(50) { ctl.refreshAll() }          // a held F5 key
            ctl.refreshAll().join()
            assertEquals(1, api.forecasts.get()); assertEquals(1, api.feedCalls.get())
            now = now.plusSeconds(5)
            ctl.refreshAll().join()
            assertEquals(1, api.forecasts.get())
            now = now.plusSeconds(6)
            ctl.refreshAll().join()
            assertEquals(2, api.forecasts.get())
        }
    }

    @Test fun locationOutsideAlertCoverageStopsPolling() {
        var now = Instant.parse("2025-01-01T12:00:00Z")
        withController(config(HomeLocation("London", 51.5074, -0.1278, "Europe/London")), clock = { now }) { ctl, api ->
            api.alertsAnswer = { throw HttpError(400, "HTTP 400 from api.weather.gov: out of bounds") }
            assertTrue(ctl.refreshAlerts())                      // not a failure to retry
            assertTrue(ctl.alertsOutsideCoverage.value)
            assertNull(ctl.alerts.value.error); assertNull(ctl.alerts.value.value)
            repeat(5) { ctl.refreshAlerts() }
            assertEquals(1, api.alertCalls.get())                // no more requests
            now = now.plus(DashboardController.OUTSIDE_RECHECK).plusSeconds(1)
            ctl.refreshAlerts()
            assertEquals(2, api.alertCalls.get())                // tried again much later
            ctl.refreshAlerts(manual = true)
            assertEquals(3, api.alertCalls.get())
            // a new location starts clean
            api.alertsAnswer = { listOf(warning("w1")) }
            ctl.updateConfig(config(tampa))
            assertFalse(ctl.alertsOutsideCoverage.value)
            ctl.refreshAlerts(manual = true)
            assertEquals(1, ctl.alerts.value.value?.size)
            // other errors are ordinary failures
            api.alertsAnswer = { throw HttpError(503, "HTTP 503 from api.weather.gov") }
            assertFalse(ctl.refreshAlerts())
            assertFalse(ctl.alertsOutsideCoverage.value)
            assertEquals(1, ctl.alerts.value.value?.size); assertEquals("HTTP 503 from api.weather.gov", ctl.alerts.value.error)
        }
    }

    @Test fun overlappingAlertRefreshesNotifyOnce() = withController { ctl, api ->
        val notified = AtomicInteger()
        ctl.onNewWarnings = { notified.addAndGet(it.size) }
        api.alertsAnswer = { delay(50); listOf(warning("w1")) }
        List(8) { launch(Dispatchers.Default) { ctl.refreshAlerts() } }.joinAll()
        assertEquals(1, notified.get())
    }

    @Test fun resultForAnOldLocationIsDropped() = withController { ctl, api ->
        val gate = CompletableDeferred<Unit>()
        api.forecastAnswer = { c -> if (c.location.name == "Tampa") gate.await(); Forecast(c.location.name, ZoneId.of("UTC"), null, emptyList(), emptyList()) }
        val old = launch(Dispatchers.Default) { ctl.refreshForecast() }
        waitFor("request in flight") { api.forecasts.get() == 1 }
        ctl.setLocation(Place("Miami", "", "", 25.77, -80.19, "America/New_York", null))
        waitFor("new location loaded") { ctl.forecast.value.value?.source == "Miami" }
        gate.complete(Unit)
        old.join()
        assertEquals("Miami", ctl.forecast.value.value?.source)
    }

    @Test fun failedFetchKeepsOldDataAndReportsFailure() = withController { ctl, api ->
        assertTrue(ctl.refreshForecast())
        val first = ctl.forecast.value
        api.forecastAnswer = { throw java.io.IOException(NetErrors.describe(java.net.UnknownHostException("api.open-meteo.com"), "api.open-meteo.com")) }
        assertFalse(ctl.refreshForecast())
        assertEquals("No network connection (cannot reach api.open-meteo.com)", ctl.forecast.value.error)
        assertEquals(first.value, ctl.forecast.value.value); assertEquals(first.updated, ctl.forecast.value.updated)
    }

    @Test fun unreadableConfigAndFailedSaveAreReported() {
        val dir = Files.createTempDirectory("hd-test").toFile()
        try {
            File(dir, "config.json").writeText("{ \"theme\": \"dark\", }")
            val files = DashboardFiles(dir)
            val cfg = files.config.load()
            assertEquals(DashboardConfig(), cfg)
            withController(cfg, files) { ctl, _ ->
                assertTrue(ctl.status.value.startsWith("config.json could not be read"), ctl.status.value)
                assertTrue(ctl.status.value.contains("config.json.bad") && File(dir, "config.json.bad").isFile)
                ctl.dismissStatus()
                assertEquals("", ctl.status.value)
                // make saving impossible: the target is a directory
                val prepFile = File(dir, "prep.json")
                prepFile.delete(); File(prepFile, "x").mkdirs()
                ctl.updatePrep(ctl.prep.value.uncheckAll())
                assertTrue(ctl.status.value.startsWith("Could not save prep.json"), ctl.status.value)
                // saving works again: the message goes away
                File(prepFile, "x").delete(); prepFile.delete()
                ctl.updatePrep(ctl.prep.value.uncheckAll())
                assertEquals("", ctl.status.value)
                assertTrue(prepFile.isFile)
            }
        } finally { dir.deleteRecursively() }
    }
}
