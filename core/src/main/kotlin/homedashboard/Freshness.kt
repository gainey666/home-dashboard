package homedashboard

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant

/** Is the data on screen still trustworthy? Used to mark alerts / storms / weather that could not be refreshed. */
object Freshness {
    /** Older than [factor] refresh intervals (or never loaded). */
    fun isStale(updated: Instant?, now: Instant, intervalMinutes: Int, factor: Int): Boolean {
        if (updated == null) return true
        val limit = Duration.ofMinutes(intervalMinutes.coerceAtLeast(1).toLong() * factor.coerceAtLeast(1))
        return Duration.between(updated, now) > limit
    }

    /** True when the last refresh failed or the data is older than [factor] intervals: do not present it as current. */
    fun <T> suspect(l: Loadable<T>, now: Instant, intervalMinutes: Int, factor: Int): Boolean =
        l.error != null || (l.value != null && isStale(l.updated, now, intervalMinutes, factor))
}

/** Wait between two fetches of one source: the normal interval, or a short doubling wait after failures. */
object Backoff {
    private const val FIRST_RETRY_MS = 60_000L

    /** [failures] = failed attempts in a row (0 = the last one worked). 1 min, 2, 4, ... never above the interval. */
    fun delayMillis(intervalMinutes: Int, failures: Int): Long {
        val interval = intervalMinutes.coerceAtLeast(1) * 60_000L
        if (failures <= 0) return interval
        val retry = FIRST_RETRY_MS shl (failures - 1).coerceAtMost(20)
        return retry.coerceAtMost(interval)
    }
}

/** Plain words for the usual network failures (the raw exception text is often just a host name). */
object NetErrors {
    fun describe(e: Throwable, host: String): String {
        val chain = generateSequence(e) { it.cause }.take(6).toList()
        return when {
            chain.any { it is SocketTimeoutException || it.javaClass.simpleName.contains("Timeout") } -> "$host did not answer (timed out)"
            chain.any { it is UnknownHostException || it is ConnectException || it is NoRouteToHostException } ->
                "No network connection (cannot reach $host)"
            else -> e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        }
    }
}

/** Keeps the [max] most recently used entries (reads count as use). Not thread-safe on its own. */
class RecentMap<K, V>(private val max: Int) : LinkedHashMap<K, V>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > max
}
