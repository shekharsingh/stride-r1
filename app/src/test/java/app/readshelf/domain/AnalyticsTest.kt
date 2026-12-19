package app.readshelf.domain

import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.ReadStatus
import app.readshelf.data.db.ReadingSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class AnalyticsTest {
    private val hour = 3_600_000L
    private val day = 24 * hour
    private val now = 1_800_000_000_000L
    private val utc = ZoneOffset.UTC

    private val book = LibraryItem(id = "b", title = "Dune", pageCount = 400, genres = "Science Fiction",
        authors = "Frank Herbert", status = ReadStatus.READING)

    private fun s(id: String, daysAgo: Int, mins: Long, from: Int?, to: Int?) =
        ReadingSession(id, "b", now - daysAgo * day, now - daysAgo * day + mins * 60_000, startPage = from, endPage = to)

    @Test fun pagesPerHourAndPrediction() {
        val sessions = listOf(s("1", 4, 60, 0, 40), s("2", 2, 60, 40, 80))
        val st = Analytics.itemStats(book, sessions, now, utc)
        assertEquals(80.0, st.pagesRead!!, 0.001)
        assertEquals(40.0, st.pagesPerHour!!, 0.001)
        assertEquals(20.0, st.progressPercent!!, 0.001)
        // 20% over 4 days = 5%/day, 80% left = 16 days
        assertEquals(16, st.predictedDaysLeft)
        assertEquals(2, st.distinctDays)
    }

    @Test fun percentOnlySessionsWithoutPageCount() {
        val item = book.copy(pageCount = null)
        val sessions = listOf(ReadingSession("1", "b", now - day, now - day + hour, startPercent = 10.0, endPercent = 30.0))
        val st = Analytics.itemStats(item, sessions, now, utc)
        assertNull(st.pagesPerHour)
        assertEquals(20.0, st.percentPerHour!!, 0.001)
        assertEquals(30.0, st.progressPercent!!, 0.001)
        assertNotNull(st.predictedDaysLeft)
    }

    @Test fun openSessionIsReportedAndNotCountedInTime() {
        val sessions = listOf(s("1", 1, 30, 0, 20), ReadingSession("2", "b", now - hour, startPage = 20))
        val st = Analytics.itemStats(book, sessions, now, utc)
        assertEquals("2", st.openSession?.id)
        assertEquals(30L, st.totalMinutes)
    }

    @Test fun streaksAndGenres() {
        val sessions = listOf(s("1", 0, 30, 0, 10), s("2", 1, 30, 10, 20), s("3", 2, 30, 20, 30), s("4", 5, 30, 30, 40))
        val o = Analytics.overall(listOf(book), sessions, now, utc)
        assertEquals(3, o.currentStreakDays)
        assertEquals(3, o.longestStreakDays)
        assertEquals("Science Fiction", o.genreMinutes.first().first)
        assertEquals(120L, o.genreMinutes.first().second)
    }

    @Test fun recommendsFavouriteGenreFromShelf() {
        val fav = LibraryItem(id = "x", title = "Hyperion", genres = "Science Fiction")
        val other = LibraryItem(id = "y", title = "Cookbook", genres = "Cooking")
        val sessions = listOf(s("1", 1, 60, 0, 40))
        val recs = Analytics.recommend(listOf(book, fav, other), sessions, now)
        assertTrue(recs.indexOfFirst { it.item.id == "x" } < recs.indexOfFirst { it.item.id == "y" })
    }
}
