package app.readshelf.data.external

import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * Kobo has no public API, but every Kobo e-reader keeps its library in `.kobo/KoboReader.sqlite`
 * (visible when the reader is plugged in over USB). Books are rows of the `content` table with
 * ContentType 6. Column names differ a little between firmware versions, so we check what exists.
 */
object KoboParser {
    fun parse(file: File): ExternalData {
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        db.use {
            val cols = mutableSetOf<String>()
            it.rawQuery("PRAGMA table_info(content)", null).use { c -> while (c.moveToNext()) cols += c.getString(1) }
            if ("ContentID" !in cols) return ExternalData(warnings = listOf("That file isn't a Kobo library database."))
            fun pick(vararg names: String) = names.firstOrNull { n -> n in cols }
            val title = pick("Title", "BookTitle") ?: return ExternalData(warnings = listOf("No title column in the Kobo database."))
            val wanted = listOfNotNull("ContentID", title, pick("Attribution"), pick("ISBN"), pick("Publisher"),
                pick("___PercentRead"), pick("ReadStatus"), pick("DateLastRead"), pick("TimeSpentReading"), pick("___NumPages"))
            val books = mutableListOf<ExternalBook>()
            it.rawQuery("SELECT ${wanted.joinToString { c -> "\"$c\"" }} FROM content WHERE ContentType = 6", null).use { c ->
                fun s(n: String) = c.getColumnIndex(n).takeIf { i -> i >= 0 && !c.isNull(i) }?.let { i -> c.getString(i) }
                while (c.moveToNext()) {
                    val id = s("ContentID") ?: continue
                    val t = s(title)?.trim()?.takeIf { x -> x.isNotEmpty() } ?: continue
                    books += KoboRow(id, t, s("Attribution"), s("ISBN"), s("Publisher"), s("___PercentRead"),
                        s("ReadStatus"), s("DateLastRead"), s("TimeSpentReading"), s("___NumPages")).toBook()
                }
            }
            return ExternalData(books)
        }
    }
}

/** Raw Kobo row as strings; pure so it can be unit tested. */
data class KoboRow(
    val contentId: String, val title: String, val author: String?, val isbn: String?, val publisher: String?,
    val percentRead: String?, val readStatus: String?, val dateLastRead: String?, val timeSpent: String?, val numPages: String?,
) {
    fun toBook(): ExternalBook {
        val status = readStatus?.toIntOrNull() ?: 0
        val pct = percentRead?.toDoubleOrNull()?.takeIf { it > 0 }
        return ExternalBook(
            source = "kobo", externalId = contentId, title = title, author = author?.takeIf { it.isNotBlank() },
            isbn = isbn?.filter { it.isDigit() || it == 'X' }?.takeIf { it.length == 10 || it.length == 13 },
            publisher = publisher?.takeIf { it.isNotBlank() },
            percent = if (status == 2) 100.0 else pct,
            finished = status == 2, started = status >= 1 || pct != null,
            lastReadAt = KindleParser.parseTimestamp(dateLastRead?.replace(' ', 'T')?.let { if (it.length == 19) it + "Z" else it })
                ?: KindleParser.parseTimestamp(dateLastRead),
            secondsSpent = timeSpent?.toLongOrNull()?.takeIf { it > 0 },
            pageCount = numPages?.toIntOrNull()?.takeIf { it > 0 },
        )
    }
}
