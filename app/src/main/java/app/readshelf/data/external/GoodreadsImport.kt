package app.readshelf.data.external

import app.readshelf.data.db.ItemFormat
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.Ownership
import app.readshelf.data.db.ReadStatus
import app.readshelf.data.remote.Isbn
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/** Imports a Goodreads ("Export library") or StoryGraph CSV: books, shelves, ratings, reviews, dates. */
object GoodreadsImport {
    private fun get(r: Map<String, String>, vararg keys: String) =
        keys.firstNotNullOfOrNull { k -> r[k]?.trim()?.takeIf { it.isNotEmpty() } }

    private fun date(s: String?, zone: ZoneId): Long? = s?.let { v ->
        listOf("yyyy/MM/dd", "yyyy-MM-dd", "yyyy/M/d").firstNotNullOfOrNull { p ->
            runCatching { LocalDate.parse(v, DateTimeFormatter.ofPattern(p)).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull()
        }
    }

    fun plan(existing: List<LibraryItem>, csv: String, now: Long = System.currentTimeMillis(),
             zone: ZoneId = ZoneId.systemDefault()): ImportPlan = planRecords(existing, Csv.records(csv), now, zone)

    private inline fun <reified E : Enum<E>> enumOf(v: String?): E? =
        v?.let { s -> enumValues<E>().firstOrNull { it.name.equals(s.trim().replace(' ', '_'), true) } }

    /** Rows keyed by lower-case header: Goodreads, StoryGraph, or ReadShelf's own CSV/Excel export. */
    fun planRecords(existing: List<LibraryItem>, recs: List<Map<String, String>>, now: Long = System.currentTimeMillis(),
                    zone: ZoneId = ZoneId.systemDefault()): ImportPlan {
        val byIsbn = existing.flatMap { i -> listOfNotNull(i.isbn13, i.isbn10).map { it to i } }.toMap()
        val byTitle = existing.associateBy { ExternalImport.normTitle(it.title) }
        val created = mutableListOf<LibraryItem>()
        val updated = mutableListOf<LibraryItem>()
        val seen = mutableSetOf<String>()
        for (r in recs) {
            val title = get(r, "title") ?: continue
            val key = ExternalImport.normTitle(title)
            if (!seen.add(key)) continue
            val author = get(r, "author", "authors")
            val isbn13 = get(r, "isbn13")?.let { Isbn.extract(it) } ?: get(r, "isbn", "isbn/uid")?.let { Isbn.extract(it) }
            val shelf = get(r, "exclusive shelf", "read status")?.lowercase()
            val status = enumOf<ReadStatus>(get(r, "status")) ?: when {
                shelf == null -> ReadStatus.WANT_TO_READ
                shelf.contains("currently") -> ReadStatus.READING
                shelf == "read" -> ReadStatus.FINISHED
                shelf.contains("did-not-finish") || shelf.contains("did not finish") -> ReadStatus.ABANDONED
                else -> ReadStatus.WANT_TO_READ
            }
            val stars = get(r, "my rating", "star rating")?.toDoubleOrNull()?.takeIf { it > 0 }
            val tags = get(r, "bookshelves", "tags")?.split(',', ';')?.map { it.trim() }
                ?.filter { it.isNotEmpty() && it !in setOf("read", "to-read", "currently-reading") }
                ?.takeIf { it.isNotEmpty() }?.joinToString(", ")
            val finishedAt = date(get(r, "date read", "last date read"), zone)
            val match = isbn13?.let { byIsbn[it] } ?: byTitle[key]
            if (match == null) {
                created += LibraryItem(
                    id = UUID.nameUUIDFromBytes("goodreads:$key".toByteArray()).toString(),
                    title = title.replace(Regex("""\s*\(.*?#\d+.*?\)\s*$"""), "").trim(),
                    authors = author, isbn13 = isbn13?.takeIf { it.length == 13 }, isbn10 = Isbn.to10(isbn13 ?: ""),
                    publisher = get(r, "publisher"), pageCount = get(r, "number of pages")?.toIntOrNull(),
                    publishedDate = get(r, "original publication year", "year published"),
                    kind = enumOf<ItemKind>(get(r, "kind")) ?: ItemKind.BOOK,
                    genres = get(r, "genres"), location = get(r, "location"), coverUrl = get(r, "cover"),
                    borrowedFrom = get(r, "borrowed from"), lentTo = get(r, "lent to"),
                    format = enumOf<ItemFormat>(get(r, "format")) ?: if (get(r, "binding", "format")?.contains("kindle", true) == true ||
                        get(r, "binding", "format")?.contains("ebook", true) == true) ItemFormat.DIGITAL else ItemFormat.PHYSICAL,
                    ownership = enumOf<Ownership>(get(r, "ownership")) ?: Ownership.OWNED, status = status,
                    rating = stars?.let { (it * 2).toInt().coerceIn(1, 10) }, review = get(r, "my review", "review"),
                    tags = tags, series = get(r, "series") ?: Regex("""\((.+?),?\s*#([\d.]+)\)""").find(title)?.groupValues?.get(1),
                    seriesNumber = get(r, "series number")?.toDoubleOrNull() ?: Regex("""#([\d.]+)\)""").find(title)?.groupValues?.get(1)?.toDoubleOrNull(),
                    notes = get(r, "private notes"),
                    finishedAt = if (status == ReadStatus.FINISHED) finishedAt else null,
                    addedAt = date(get(r, "date added"), zone) ?: now, updatedAt = now,
                )
            } else {
                val next = match.copy(
                    status = if (status.ordinal > match.status.ordinal) status else match.status,
                    rating = match.rating ?: stars?.let { (it * 2).toInt().coerceIn(1, 10) },
                    review = match.review ?: get(r, "my review", "review"),
                    tags = match.tags ?: tags,
                    finishedAt = match.finishedAt ?: finishedAt,
                    updatedAt = now,
                )
                if (next.copy(updatedAt = match.updatedAt) != match) updated += next
            }
        }
        return ImportPlan(created, updated, emptyList())
    }
}
