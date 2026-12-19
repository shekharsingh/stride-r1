package app.readshelf.data.external

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Kindle has no public API. Two things can be imported:
 * 1. The Amazon "Request your data" export (Kindle files are CSVs). Reading-session files have a start
 *    and end time and an ASIN per row; other Kindle CSVs that pair ASIN with a title give the names.
 *    Columns are matched loosely because Amazon's names vary between exports.
 * 2. "My Clippings.txt" from a Kindle e-reader (USB), which lists every book highlighted with dates.
 */
object KindleParser {

    private fun col(rec: Map<String, String>, vararg patterns: Regex): String? =
        rec.entries.firstOrNull { (k, v) -> v.isNotBlank() && patterns.any { it.containsMatchIn(k) } }?.value

    private val asinCol = Regex("^asin$|^product_?asin$|^content_?asin$|asin")
    private val titleCol = Regex("^title$|product_?name|^book_?title$|content_?title|^title_?name$")
    private val authorCol = Regex("^authors?$|author_?name|contributor")
    private val startCol = Regex("start.*(time|date)|^start$")
    private val endCol = Regex("end.*(time|date)|^end$")
    private val millisCol = Regex("total.*(millis|ms)|duration.*(millis|ms)|reading.*millis")

    fun parseTimestamp(raw: String?): Long? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() && it != "Not Available" } ?: return null
        s.toLongOrNull()?.let { return if (it > 10_000_000_000L) it else it * 1000 }
        runCatching { return Instant.parse(s).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        val patterns = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd HH:mm:ss.SSS",
            "MM/dd/yyyy HH:mm:ss", "M/d/yyyy H:mm", "EEE MMM dd HH:mm:ss zzz yyyy")
        for (p in patterns) {
            runCatching {
                val f = DateTimeFormatter.ofPattern(p, Locale.ENGLISH)
                return if (p.contains("zzz")) ZonedDateTime.parse(s, f).toInstant().toEpochMilli()
                else LocalDateTime.parse(s, f).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
            }
        }
        return null
    }

    /** [files] maps file name -> CSV text, for every CSV in the export (or the one the user picked). */
    fun parseExport(files: Map<String, String>): ExternalData {
        val titles = mutableMapOf<String, Pair<String, String?>>()
        val sessions = mutableListOf<ExternalSession>()
        var sessionFiles = 0
        for ((name, text) in files) {
            val recs = runCatching { Csv.records(text) }.getOrDefault(emptyList())
            if (recs.isEmpty()) continue
            val keys = recs.first().keys
            val hasAsin = keys.any { asinCol.containsMatchIn(it) }
            if (!hasAsin) continue
            if (keys.any { titleCol.containsMatchIn(it) }) recs.forEach { r ->
                val asin = col(r, asinCol) ?: return@forEach
                val title = col(r, titleCol) ?: return@forEach
                if (title.isNotBlank() && !title.equals("Not Available", true)) titles.putIfAbsent(asin, title to col(r, authorCol))
            }
            val looksLikeSessions = name.contains("ReadingSession", true) ||
                (keys.any { startCol.containsMatchIn(it) } && keys.any { endCol.containsMatchIn(it) })
            if (looksLikeSessions) {
                sessionFiles++
                recs.forEach { r ->
                    val asin = col(r, asinCol) ?: return@forEach
                    val start = parseTimestamp(col(r, startCol)) ?: return@forEach
                    val end = parseTimestamp(col(r, endCol))
                        ?: col(r, millisCol)?.toLongOrNull()?.let { start + it } ?: return@forEach
                    if (end > start) sessions += ExternalSession("kindle", asin, start, end)
                }
            }
        }
        val warnings = mutableListOf<String>()
        if (sessionFiles == 0) warnings += "No Kindle reading-session file found in what you picked."
        val unnamed = sessions.map { it.externalBookId }.distinct().filter { it !in titles }
        if (unnamed.isNotEmpty()) warnings += "${unnamed.size} Kindle books had no title in the export and were skipped."
        val named = sessions.filter { it.externalBookId in titles }
        val lastRead = named.groupBy { it.externalBookId }.mapValues { (_, v) -> v.maxOf { it.endedAt } }
        val secs = named.groupBy { it.externalBookId }.mapValues { (_, v) -> v.sumOf { it.endedAt - it.startedAt } / 1000 }
        val books = titles.map { (asin, ta) ->
            ExternalBook("kindle", asin, ta.first, ta.second, lastReadAt = lastRead[asin], secondsSpent = secs[asin],
                started = asin in lastRead)
        }
        return ExternalData(books, named, warnings)
    }

    private val clipDate = Regex("""Added on (.+)$""")
    // Weekday is stripped before parsing, so a mismatched weekday never drops a date.
    private val clipFormats = listOf("d MMMM yyyy H:mm:ss", "MMMM d, yyyy h:mm:ss a", "MMMM d, yyyy, h:mm:ss a").map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    /** Parses Kindle "My Clippings.txt". */
    fun parseClippings(text: String, zone: ZoneId = ZoneId.systemDefault()): ExternalData {
        val byTitle = linkedMapOf<String, ExternalBook>()
        text.removePrefix("\uFEFF").split("==========").forEach { block ->
            val lines = block.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.size < 2) return@forEach
            val head = lines[0].removePrefix("\uFEFF")
            val m = Regex("""^(.*)\(([^()]*)\)\s*$""").find(head)
            val title = (m?.groupValues?.get(1) ?: head).trim()
            val author = m?.groupValues?.get(2)?.trim()?.let { a ->
                // "Herbert, Frank" -> "Frank Herbert"
                if (a.count { it == ',' } == 1 && !a.contains(';')) a.split(',').map { it.trim() }.reversed().joinToString(" ") else a
            }
            if (title.isEmpty()) return@forEach
            val date = clipDate.find(lines[1])?.groupValues?.get(1)?.trim()?.replace(Regex("^[A-Za-z]+,\\s*"), "")?.let { d ->
                clipFormats.firstNotNullOfOrNull { f -> runCatching { LocalDateTime.parse(d, f).atZone(zone).toInstant().toEpochMilli() }.getOrNull() }
            }
            val prev = byTitle[title.lowercase()]
            byTitle[title.lowercase()] = ExternalBook("kindle", "clip:" + title.lowercase(), title, author ?: prev?.author,
                started = true, lastReadAt = listOfNotNull(prev?.lastReadAt, date).maxOrNull())
        }
        return ExternalData(byTitle.values.toList())
    }
}
