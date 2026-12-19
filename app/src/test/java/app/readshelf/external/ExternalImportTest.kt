package app.readshelf.external

import app.readshelf.data.db.ItemFormat
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.ReadStatus
import app.readshelf.data.external.Csv
import app.readshelf.data.external.ExternalImport
import app.readshelf.data.external.KindleParser
import app.readshelf.data.external.KoboRow
import app.readshelf.data.remote.CoverPhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class ExternalImportTest {
    private val now = 1_800_000_000_000L

    @Test fun csvHandlesQuotesAndCommas() {
        val rows = Csv.parse("a,b\n\"Dune, Messiah\",\"say \"\"hi\"\"\"\n")
        assertEquals(listOf("Dune, Messiah", "say \"hi\""), rows[1])
    }

    @Test fun kindleExportSessionsAndTitles() {
        val files = mapOf(
            "Kindle.Devices.ReadingSession/Kindle.Devices.ReadingSession.csv" to
                "start_timestamp,end_timestamp,ASIN,device_family,total_reading_millis\n" +
                "2026-12-01T10:00:00Z,2026-12-01T10:45:00Z,B00ABC,Kindle,2700000\n" +
                "2026-12-02T21:00:00Z,2026-12-02T21:30:00Z,B00ABC,Kindle,1800000\n" +
                "2026-12-03T21:00:00Z,2026-12-03T21:30:00Z,B00XYZ,Kindle,1800000\n",
            "Digital.Content.Ownership/Kindle.UnifiedLibraryIndex.csv" to
                "ASIN,Title,Authors\nB00ABC,\"Dune (Dune Chronicles, Book 1)\",Frank Herbert\n",
        )
        val data = KindleParser.parseExport(files)
        assertEquals(1, data.books.size)
        assertEquals(2, data.sessions.size)
        assertTrue(data.warnings.any { it.contains("no title") })

        val existing = listOf(LibraryItem(id = "d", title = "Dune"))
        val plan = ExternalImport.plan(existing, emptyList(), data, now)
        assertTrue(plan.newItems.isEmpty())                 // matched "Dune (Dune Chronicles, Book 1)" to "Dune"
        assertEquals(2, plan.newSessions.size)
        assertEquals(ReadStatus.READING, plan.updatedItems.single().status)
        // Idempotent
        val again = ExternalImport.plan(existing, plan.newSessions, data, now)
        assertTrue(again.newSessions.isEmpty())
    }

    @Test fun kindleClippings() {
        val text = "\uFEFFDune (Herbert, Frank)\n- Your Highlight on page 12 | Location 180-181 | Added on Monday, 1 December 2026 10:00:00\n\nFear is the mind-killer.\n==========\n" +
            "Dune (Herbert, Frank)\n- Your Note on page 20 | Added on Tuesday, 2 December 2026 11:00:00\n\nnote\n==========\n"
        val data = KindleParser.parseClippings(text, ZoneOffset.UTC)
        assertEquals(1, data.books.size)
        assertEquals("Frank Herbert", data.books[0].author)
        assertNotNull(data.books[0].lastReadAt)
    }

    @Test fun koboProgressBecomesCatchUpSession() {
        val book = KoboRow("abc-123", "Project Hail Mary", "Andy Weir", "9780593135204", "Ballantine",
            "42", "1", "2026-12-10 20:00:00.000+00:00", "3600", null).toBook()
        assertEquals(42.0, book.percent!!, 0.01)
        val plan = ExternalImport.plan(emptyList(), emptyList(), app.readshelf.data.external.ExternalData(listOf(book)), now)
        val item = plan.newItems.single()
        assertEquals(ItemFormat.DIGITAL, item.format)
        assertEquals("Kobo", item.location)
        val s = plan.newSessions.single()
        assertEquals(42.0, s.endPercent!!, 0.01)
        assertEquals(3_600_000L, s.endedAt!! - s.startedAt)
        // Same file again adds nothing
        assertTrue(ExternalImport.plan(plan.newItems, plan.newSessions,
            app.readshelf.data.external.ExternalData(listOf(book)), now).newSessions.isEmpty())
    }

    @Test fun finishedKoboBook() {
        val b = KoboRow("x", "Dune", null, null, null, "0", "2", null, null, null).toBook()
        assertTrue(b.finished)
        assertEquals(100.0, b.percent!!, 0.01)
    }

    @Test fun photoQueryUsesBiggestLinesAndSkipsBlurbs() {
        val pt = CoverPhoto.fromLines(listOf(
            "#1 NEW YORK TIMES BESTSELLER" to 20, "PROJECT" to 90, "HAIL MARY" to 88, "ANDY WEIR" to 50,
            "author of The Martian" to 18,
        ))!!
        assertEquals("PROJECT HAIL MARY ANDY WEIR", pt.query)
    }
}
