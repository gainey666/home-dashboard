package homedashboard

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

object Insights {
    /**
     * Zone every clock and time label is drawn in: the home location's zone, not the computer's.
     * Order: zone saved with the location (city/ZIP search) -> zone the forecast reports for the coordinates ->
     * the computer's zone (only until one of the first two is known).
     */
    fun displayZone(location: HomeLocation, forecast: Forecast?, fallback: ZoneId = ZoneId.systemDefault()): ZoneId =
        location.timezone.trim().takeIf { it.isNotEmpty() }?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: forecast?.zone ?: fallback

    /**
     * Hours starting with the one that contains [now] (e.g. 14:37 -> the 14:00 slot), [count] long.
     * Hours entirely in the past are dropped; gaps in the data are kept as-is.
     */
    fun hourlyWindow(hours: List<Hour>, now: Instant, count: Int): List<Hour> {
        val start = now.truncatedTo(ChronoUnit.HOURS)
        return hours.asSequence().filter { !it.time.isBefore(start) }.sortedBy { it.time }.take(count.coerceAtLeast(0)).toList()
    }

    /** Daily rows from today (in the forecast's zone) onwards. */
    fun dailyWindow(days: List<Day>, now: Instant, zone: ZoneId, count: Int): List<Day> {
        val today = now.atZone(zone).toLocalDate()
        return days.filter { !it.date.isBefore(today) }.take(count)
    }

    private fun clock(t: Instant, zone: ZoneId) = DateTimeFormatter.ofPattern("h:mm a", Locale.US).withZone(zone).format(t)

    /**
     * "Rain in the next hour" from Open-Meteo's 15-minute data (falls back to the hourly POP).
     * Null = nothing worth saying.
     */
    fun rainHint(f: Forecast, now: Instant): String? {
        val threshold = if (f.units.precipitation == "mm") 0.1 else 0.004
        val q = f.quarters.filter { it.time.plusSeconds(15 * 60).isAfter(now) && it.time.isBefore(now.plusSeconds(3600)) }
        if (q.isNotEmpty()) {
            val wetIdx = q.indexOfFirst { (it.precip ?: 0.0) >= threshold }
            val nowWet = (f.current?.precip ?: 0.0) >= threshold
            if (nowWet) {
                val dry = q.indexOfFirst { (it.precip ?: 0.0) < threshold }
                return if (dry < 0) "Rain continuing through the next hour" else "Rain ending around ${clock(q[dry].time, f.zone)}"
            }
            if (wetIdx >= 0) {
                val mins = ((q[wetIdx].time.epochSecond - now.epochSecond) / 60).coerceAtLeast(0)
                return if (mins < 10) "Rain starting now" else "Rain likely in about $mins min (${clock(q[wetIdx].time, f.zone)})"
            }
            val maxP = q.mapNotNull { it.pop }.maxOrNull() ?: 0
            if (maxP >= 40) return "Rain possible within the hour ($maxP%)"
            return "No rain expected in the next hour"
        }
        val h = hourlyWindow(f.hours, now, 2)
        val p = h.mapNotNull { it.pop }.maxOrNull() ?: return null
        return when {
            p >= 60 -> "Rain likely within the hour ($p%)"
            p >= 30 -> "Rain possible within the hour ($p%)"
            else -> "No rain expected in the next hour"
        }
    }

    /** One line: what to wear / bring for the next ~12 hours. */
    fun wearHint(f: Forecast, now: Instant, air: AirQuality? = null): String {
        val next = hourlyWindow(f.hours, now, 12)
        val u = f.units
        val feels = next.mapNotNull { it.feels ?: it.temp }.map { UnitConv.toF(it, u.temperature) } +
            listOfNotNull((f.current?.feels ?: f.current?.temp)?.let { UnitConv.toF(it, u.temperature) })
        val parts = ArrayList<String>()
        if (feels.isNotEmpty()) {
            val lo = feels.min(); val hi = feels.max()
            parts += when {
                lo < 25 -> "Heavy coat, hat & gloves"
                lo < 40 -> "Warm coat"
                lo < 52 -> "Jacket"
                lo < 62 -> "Light jacket or sweater"
                hi >= 95 -> "Light clothes, stay hydrated (heat)"
                hi >= 78 -> "Shorts & T-shirt weather"
                else -> "T-shirt, maybe long sleeves"
            }
            if (lo < 62 && hi >= 78) parts[parts.lastIndex] = parts.last() + " (warming to ${UnitConv.tempFromF(hi, u.temperature).roundToInt()}${u.tempLabel} feels-like)"
        }
        val wet = next.filter { (it.pop ?: 0) >= 40 || UnitConv.precipToInch(it.precip ?: 0.0, u.precipitation) >= 0.02 }
        if (wet.isNotEmpty()) {
            val first = wet.first()
            parts += "Bring an umbrella (${first.pop ?: "?"}% at ${DateTimeFormatter.ofPattern("h a", Locale.US).withZone(f.zone).format(first.time)})"
        }
        val gust = next.mapNotNull { it.gust ?: it.wind }.maxOrNull()?.let { UnitConv.windToMph(it, u.wind) }
        if (gust != null && gust >= 30) parts += "Windy (gusts ${UnitConv.windFromMph(gust, u.wind).roundToInt()} ${u.windLabel})"
        val uv = (next.mapNotNull { it.uv } + listOfNotNull(air?.uv)).maxOrNull()
        if (uv != null && uv >= 6) parts += "Sunscreen (UV ${uv.roundToInt()})"
        air?.usAqi?.let { if (it > 100) parts += "Air quality ${AirText.aqiLabel(it).lowercase()} (AQI $it)" }
        return parts.joinToString(" · ").ifEmpty { "—" }
    }
}

object AirText {
    fun aqiLabel(aqi: Int): String = when {
        aqi <= 50 -> "Good"
        aqi <= 100 -> "Moderate"
        aqi <= 150 -> "Unhealthy for sensitive groups"
        aqi <= 200 -> "Unhealthy"
        aqi <= 300 -> "Very unhealthy"
        else -> "Hazardous"
    }

    fun uvLabel(uv: Double): String = when {
        uv < 3 -> "Low"
        uv < 6 -> "Moderate"
        uv < 8 -> "High"
        uv < 11 -> "Very high"
        else -> "Extreme"
    }

    /** grains/m³, rough bands */
    fun pollenLabel(v: Double): String = when {
        v < 1 -> "None"
        v < 20 -> "Low"
        v < 80 -> "Moderate"
        v < 200 -> "High"
        else -> "Very high"
    }
}
