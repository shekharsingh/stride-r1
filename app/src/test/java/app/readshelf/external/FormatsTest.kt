package app.readshelf.external

import app.readshelf.data.db.ItemFormat
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.ReadStatus
import app.readshelf.data.external.Formats
import app.readshelf.data.external.GoodreadsImport
import app.readshelf.data.external.LibraryExport
import app.readshelf.data.external.Backup
import app.readshelf.data.remote.Isbn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatsTest {
    @Test fun isbnConversionsAndExtraction() {
        assertEquals("9780441172719", Isbn.to13("0441172717"))
        assertEquals("0441172717", Isbn.to10("9780441172719"))
        assertEquals("9780441172719", Isbn.extract("ISBN 978-0-441-17271-9"))
        assertEquals("9780441172719", Isbn.extract("0441172717"))
        assertNull(Isbn.extract("4006381333931")) // a pen, not a book
        assertTrue(Isbn.looksLikeIsbn("978 0441 172719"))
    }

    private val items = listOf(
        LibraryItem(id = "1", title = "Dune", authors = "Frank Herbert", isbn13 = "9780441172719", rating = 9,
            format = ItemFormat.DIGITAL, status = ReadStatus.FINISHED, tags = "classics, desert", series = "Dune", seriesNumber = 1.0),
        LibraryItem(id = "2", title = "Hamlet, \"Prince\" of <Denmark>", authors = "Shakespeare"),
    )

    @Test fun excelRoundTrip() {
        val bytes = Formats.xlsx(listOf("Library" to LibraryExport.rows(items)))
        val rows = Formats.readXlsx(bytes)
        assertEquals(3, rows.size)
        assertEquals("Hamlet, \"Prince\" of <Denmark>", rows.first { it[0].startsWith("Hamlet") }[0])
        val plan = GoodreadsImport.planRecords(emptyList(), Formats.recordsFromRows(rows))
        val dune = plan.newItems.first { it.title == "Dune" }
        assertEquals(ItemFormat.DIGITAL, dune.format)
        assertEquals(ReadStatus.FINISHED, dune.status)
        assertEquals(9, dune.rating)
        assertEquals("Dune", dune.series)
        assertEquals("classics, desert", dune.tags)
    }

    @Test fun csvRoundTripMatchesExisting() {
        val plan = GoodreadsImport.plan(items, LibraryExport.csv(items))
        assertTrue(plan.newItems.isEmpty())
    }

    @Test fun goodreadsCsv() {
        val csv = "Book Id,Title,Author,ISBN,ISBN13,My Rating,Number of Pages,Date Read,Date Added,Bookshelves,Exclusive Shelf,My Review\n" +
            "1,\"The Way of Kings (The Stormlight Archive, #1)\",Brandon Sanderson,=\"0765326353\",=\"9780765326355\",5,1007,2025/03/02,2025/01/01,\"fantasy, favorites\",read,Loved it\n" +
            "2,Piranesi,Susanna Clarke,=\"\",=\"\",0,272,,2025/02/01,,to-read,\n"
        val plan = GoodreadsImport.plan(emptyList(), csv)
        val wok = plan.newItems.first { it.title.startsWith("The Way of Kings") }
        assertEquals("The Way of Kings", wok.title)
        assertEquals("The Stormlight Archive", wok.series)
        assertEquals(1.0, wok.seriesNumber!!, 0.0)
        assertEquals(10, wok.rating)
        assertEquals("9780765326355", wok.isbn13)
        assertEquals(ReadStatus.FINISHED, wok.status)
        assertEquals("fantasy, favorites", wok.tags)
        assertEquals(ReadStatus.WANT_TO_READ, plan.newItems.first { it.title == "Piranesi" }.status)
    }

    @Test fun jsonBackupRoundTrip() {
        val b = Formats.fromJson(Formats.toJson(Backup(items = items)))
        assertEquals(items, b.items)
    }
}
