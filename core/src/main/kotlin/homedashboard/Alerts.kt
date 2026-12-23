package homedashboard

import java.time.Instant

data class Alert(
    val id: String,
    val event: String,
    val headline: String,
    val nwsHeadline: String,
    val severity: String,
    val certainty: String,
    val urgency: String,
    val areaDesc: String,
    val description: String,
    val instruction: String,
    val sent: Instant?,
    val onset: Instant?,
    /** When the event itself is expected to be over. Null = the weather service gives no end time. */
    val ends: Instant?,
    val sender: String,
    val url: String,
    /** When the text of this message runs out. That is not the end of the event: a longer one is re-issued before that. */
    val expires: Instant? = null,
    /** No end time because the event lasts "until further notice" (a flood on a slow river, a hurricane warning). */
    val untilFurtherNotice: Boolean = false,
) {
    val level: AlertLevel get() = AlertLevel.of(event, severity, urgency)
    val hazard: Hazard get() = Hazard.of(event)

    /** Its own end time has passed. Never true for an alert without one, whatever [expires] says. */
    fun endPassed(now: Instant): Boolean = ends != null && !ends.isAfter(now)

    /** No end time, and the message has run out: only a newer message could say whether the alert goes on. */
    fun mayStillApply(now: Instant): Boolean = ends == null && (expires == null || !expires.isAfter(now))
}

/** Banner order + colour: warnings > watches > advisories > statements/other. */
enum class AlertLevel(val label: String) {
    WARNING("Warning"), WATCH("Watch"), ADVISORY("Advisory"), STATEMENT("Statement"), OTHER("Alert");

    companion object {
        /**
         * Mostly from the event name. Events without one of the usual endings ("Evacuation Immediate") would
         * otherwise rank last and never notify, so urgent ones are treated as warnings.
         */
        fun of(event: String, severity: String = "", urgency: String = ""): AlertLevel {
            val e = event.lowercase()
            return when {
                e.endsWith("warning") || e.contains("emergency") -> WARNING
                e.endsWith("watch") -> WATCH
                e.endsWith("advisory") -> ADVISORY
                e.endsWith("statement") || e.endsWith("outlook") || e.endsWith("message") -> STATEMENT
                "immediate" in e || "evacuat" in e -> WARNING
                severity.lowercase() in URGENT_SEVERITY && urgency.equals("immediate", ignoreCase = true) -> WARNING
                else -> OTHER
            }
        }

        private val URGENT_SEVERITY = setOf("extreme", "severe")
    }
}

/** Hazards the owner wants highlighted (hurricane area). */
enum class Hazard(val label: String) {
    TROPICAL("Tropical"), SURGE("Storm surge"), TORNADO("Tornado"), FLOOD("Flood"), WIND("Wind"), OTHER("");

    companion object {
        fun of(event: String): Hazard {
            val e = event.lowercase()
            return when {
                "storm surge" in e -> SURGE
                "hurricane" in e || "tropical" in e || "typhoon" in e -> TROPICAL
                "tornado" in e -> TORNADO
                "flood" in e -> FLOOD
                "extreme wind" in e || "high wind" in e -> WIND
                else -> OTHER
            }
        }
    }
}

object AlertSort {
    private val SEVERITY = listOf("extreme", "severe", "moderate", "minor", "unknown")

    /** Life-safety first within a level (subset of NWS's own event priority list). */
    private val EVENT_PRIORITY = listOf(
        "tsunami warning", "tornado emergency", "flash flood emergency", "extreme wind warning", "tornado warning",
        "storm surge warning", "hurricane warning", "flash flood warning", "typhoon warning", "severe thunderstorm warning",
        "tropical storm warning", "flood warning", "high wind warning",
        "storm surge watch", "hurricane watch", "tornado watch", "flash flood watch", "tropical storm watch",
        "severe thunderstorm watch", "flood watch",
    )

    private fun eventRank(e: String): Int = EVENT_PRIORITY.indexOf(e.lowercase()).let { if (it < 0) EVENT_PRIORITY.size else it }
    private fun sevRank(s: String): Int = SEVERITY.indexOf(s.lowercase()).let { if (it < 0) SEVERITY.size else it }

    val comparator: Comparator<Alert> = compareBy<Alert> { it.level.ordinal }
        .thenBy { eventRank(it.event) }
        .thenBy { sevRank(it.severity) }
        .thenBy { it.onset ?: Instant.MAX }
        .thenBy { it.id }

    fun sort(alerts: List<Alert>): List<Alert> = alerts.sortedWith(comparator)

    /** Same event re-issued for several zones/segments shows once (keeps the first after sorting). */
    fun dedupe(alerts: List<Alert>): List<Alert> = sort(alerts).distinctBy { it.event to it.headline }

    /** Without alerts whose end time has passed. Used when the list could not be refreshed and may be old. */
    fun stillActive(alerts: List<Alert>, now: Instant): List<Alert> = alerts.filterNot { it.endPassed(now) }

    /**
     * The alerts to count and to colour by (tab label, home banner). A list that could not be refreshed, or is older
     * than [factor] refresh intervals, may hold alerts that are over: those are left out. An alert without an end time
     * stays in until a newer list says otherwise. Null while nothing is loaded.
     */
    fun inEffect(alerts: Loadable<List<Alert>>, now: Instant, intervalMinutes: Int, factor: Int): List<Alert>? =
        alerts.value?.let { if (Freshness.suspect(alerts, now, intervalMinutes, factor)) stillActive(it, now) else it }

    /** Warnings not notified before (by id). */
    fun newWarnings(alerts: List<Alert>, seen: Set<String>): List<Alert> =
        alerts.filter { it.level == AlertLevel.WARNING && it.id !in seen }
}
