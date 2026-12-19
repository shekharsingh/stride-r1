package app.readshelf.data.external

import app.readshelf.data.db.LibraryItem
import java.time.Instant

/** Library as CSV (opens in Excel / Google Sheets; same columns Goodreads understands where possible). */
object LibraryExport {
    private fun esc(v: Any?): String {
        val s = v?.toString() ?: ""
        return if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    fun csv(items: List<LibraryItem>): String =
        rows(items).joinToString("\n") { r -> r.joinToString(",") { esc(it) } } + "\n"

    fun rows(items: List<LibraryItem>): List<List<Any?>> {
        val header = listOf("Title", "Author", "ISBN13", "ISBN", "Kind", "Format", "Ownership", "Borrowed From", "Lent To",
            "Status", "My Rating", "Number of Pages", "Publisher", "Year Published", "Genres", "Tags", "Series", "Series Number",
            "Location", "Date Added", "Date Read", "My Review", "Private Notes", "Cover")
        val rows = items.sortedBy { it.title.lowercase() }.map { i ->
            listOf<Any?>(i.title, i.authors, i.isbn13, i.isbn10, i.kind.name, i.format.name, i.ownership.name, i.borrowedFrom, i.lentTo, i.status.name,
                i.rating?.let { it / 2.0 }, i.pageCount, i.publisher, i.publishedDate, i.genres, i.tags, i.series, i.seriesNumber,
                i.location, Instant.ofEpochMilli(i.addedAt).toString().take(10), i.finishedAt?.let { Instant.ofEpochMilli(it).toString().take(10) },
                i.review, i.notes, i.coverUrl)
        }
        return listOf(header) + rows
    }

    fun sessionRows(sessions: List<app.readshelf.data.db.ReadingSession>, items: List<LibraryItem>): List<List<Any?>> {
        val titles = items.associate { it.id to it.title }
        val header = listOf("Title", "Started", "Ended", "Minutes", "Start page", "End page", "Start %", "End %", "Source")
        return listOf(header) + sessions.sortedBy { it.startedAt }.map { s ->
            listOf(titles[s.itemId], Instant.ofEpochMilli(s.startedAt).toString(), s.endedAt?.let { Instant.ofEpochMilli(it).toString() },
                s.endedAt?.let { (it - s.startedAt) / 60_000 }, s.startPage, s.endPage, s.startPercent, s.endPercent, s.source)
        }
    }
}
