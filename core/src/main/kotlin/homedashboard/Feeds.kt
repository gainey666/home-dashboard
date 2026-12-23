package homedashboard

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLDecoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/** RSS 2.0 / RSS 1.0 (RDF) / Atom reader. No external entities, no DTD fetching. */
object Feeds {
    data class RawItem(val title: String, val link: String, val descriptionHtml: String, val published: Instant?)

    internal fun factory(): DocumentBuilderFactory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
        for ((f, v) in listOf(
            XMLConstants.FEATURE_SECURE_PROCESSING to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
            "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
        )) runCatching { setFeature(f, v) }
    }

    private fun Element.children(local: String): List<Element> {
        val out = ArrayList<Element>()
        var n = firstChild
        while (n != null) {
            if (n.nodeType == Node.ELEMENT_NODE && (n.localName ?: n.nodeName.substringAfter(':')) == local) out += n as Element
            n = n.nextSibling
        }
        return out
    }

    private fun Element.childText(vararg locals: String): String? {
        for (l in locals) children(l).firstOrNull()?.textContent?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return null
    }

    private fun Element.descendants(local: String): List<Element> {
        val nl = getElementsByTagNameNS("*", local)
        return (0 until nl.length).map { nl.item(it) as Element }
    }

    fun parseRaw(xml: String): List<RawItem> {
        val bytes = xml.trimStart('﻿', ' ', '\n', '\r', '\t').toByteArray(Charsets.UTF_8)
        val doc = factory().newDocumentBuilder().apply { setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) } }
            .parse(ByteArrayInputStream(bytes))
        val root = doc.documentElement
        val rootName = root.localName ?: root.nodeName
        return if (rootName == "feed") {
            root.children("entry").map { e ->
                val links = e.children("link")
                val link = (links.firstOrNull { it.getAttribute("rel").let { r -> r.isEmpty() || r == "alternate" } } ?: links.firstOrNull())
                    ?.getAttribute("href") ?: ""
                RawItem(e.childText("title") ?: "", link.trim(), e.childText("summary", "content") ?: "",
                    parseDate(e.childText("published", "updated")))
            }
        } else {
            root.descendants("item").map { e ->
                val link = e.childText("link") ?: e.childText("guid")?.takeIf { it.startsWith("http") } ?: ""
                RawItem(e.childText("title") ?: "", link.trim(), e.childText("description", "encoded", "summary") ?: "",
                    parseDate(e.childText("pubDate", "date", "published", "updated")))
            }
        }
    }

    fun parse(feedName: String, xml: String, max: Int = 50): List<NewsItem> = parseRaw(xml).take(max).map {
        NewsItem(feedName, Html.toText(it.title).replace('\n', ' ').trim(), cleanUrl(it.link), summarize(it.descriptionHtml), it.published)
    }

    private fun summarize(html: String): String {
        val t = Html.toText(html).replace(Regex("""\s+"""), " ").trim()
        return if (t.length <= 320) t else t.take(320).substringBeforeLast(' ') + "…"
    }

    private val rfc1123Loose = listOf(
        DateTimeFormatter.RFC_1123_DATE_TIME,
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss zzz", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm zzz", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss Z", Locale.ENGLISH),
    )

    fun parseDate(s: String?): Instant? {
        if (s.isNullOrBlank()) return null
        val t = s.trim()
        runCatching { return OffsetDateTime.parse(t).toInstant() }
        runCatching { return Instant.parse(t) }
        for (f in rfc1123Loose) runCatching { return ZonedDateTime.parse(t, f).toInstant() }
        // "Thu, 10 Dec 2026 08:20:06 UTC" and other zone names RFC_1123 rejects
        runCatching { return ZonedDateTime.parse(t.replace(" UTC", " GMT"), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }
        return null
    }

    private val TRACKING = Regex("""^(utm_.*|fbclid|gclid|dclid|gbraid|wbraid|msclkid|mc_cid|mc_eid|igshid|yclid|_ga|_gl|ocid|ncid|cmpid|""" +
        """s_cid|smid|sr_share|at_medium|at_campaign|at_custom\d*|taid|ref|ref_src|ref_url|partner|""" +
        """mbid|spm|xtor|__twitter_impression|vero_.*|mkt_tok|oly_.*|rb_clickid|wt\.mc_id|wt_mc_id|icid|intcmp)$""", RegexOption.IGNORE_CASE)

    /** Drops tracking query parameters (utm_*, fbclid, ...); keeps everything else, including the fragment. */
    fun cleanUrl(url: String): String {
        val u = url.trim()
        val qStart = u.indexOf('?')
        if (qStart < 0 || !u.startsWith("http", true)) return u
        val hashIdx = u.indexOf('#', qStart)
        val base = u.substring(0, qStart)
        val query = if (hashIdx < 0) u.substring(qStart + 1) else u.substring(qStart + 1, hashIdx)
        val frag = if (hashIdx < 0) "" else u.substring(hashIdx)
        val kept = query.split('&').filter { p ->
            if (p.isEmpty()) return@filter false
            val key = runCatching { URLDecoder.decode(p.substringBefore('='), Charsets.UTF_8) }.getOrDefault(p.substringBefore('='))
            !TRACKING.matches(key)
        }
        return base + (if (kept.isEmpty()) "" else "?" + kept.joinToString("&")) + frag
    }

    fun isSafeLink(url: String): Boolean = runCatching { URI(url).scheme?.lowercase() in setOf("http", "https") }.getOrDefault(false)
}

/** Minimal HTML -> plain text (feeds and NHC products). */
object Html {
    private val ENT = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "#39" to "'",
        "mdash" to "—", "ndash" to "–", "hellip" to "…", "rsquo" to "’", "lsquo" to "‘", "rdquo" to "”", "ldquo" to "“", "deg" to "°",
        "copy" to "©", "reg" to "®", "trade" to "™", "middot" to "·", "bull" to "•")

    fun decodeEntities(s: String): String = Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+\d*);""").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
            else -> ENT[e] ?: ENT[e.lowercase()] ?: m.value
        }
    }

    fun toText(html: String): String {
        var s = html
        s = s.replace(Regex("""(?is)<(script|style)[^>]*>.*?</\1>"""), "")
        s = s.replace(Regex("""(?i)<br\s*/?>"""), "\n")
        s = s.replace(Regex("""(?i)</(p|div|li|h\d|tr)>"""), "\n")
        s = s.replace(Regex("""<[^>]*>"""), "")
        s = decodeEntities(s)
        s = s.replace(' ', ' ').replace("\r", "")
        s = s.lines().joinToString("\n") { it.trimEnd() }
        return s.replace(Regex("""\n{3,}"""), "\n\n").trim()
    }
}
