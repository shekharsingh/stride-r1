package app.readshelf.domain

import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.ReadStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class InsightsTest {
    private fun b(id: String, pages: Int?, year: String?, genre: String, author: String, status: ReadStatus = ReadStatus.WANT_TO_READ) =
        LibraryItem(id = id, title = id, pageCount = pages, publishedDate = year, genres = genre, authors = author, status = status, addedAt = 0)

    @Test fun collectionFacts() {
        val items = listOf(
            b("a", 100, "1965", "Fiction", "Frank Herbert"),
            b("b", 500, "June 2001", "Science, Physics", "Stephen Hawking", ReadStatus.FINISHED),
            b("c", 320, null, "Fiction", "Frank Herbert"),
            b("d", null, "2019", "Mythology", "Amish"),
            LibraryItem(id = "g", title = "Game", kind = ItemKind.GAME, addedAt = 0),
        )
        val i = Insights.compute(items, now = 10L * 86_400_000L)
        assertEquals(920L, i.totalPages)
        assertEquals(420L, i.unreadPages)
        assertEquals(306, i.avgPages)
        assertEquals("Fiction" to 2L, i.genres.first())
        assertEquals("Frank Herbert" to 2L, i.authors.first())
        assertEquals(listOf("60s" to 1L, "00s" to 1L, "10s" to 1L), i.decades)
        assertEquals(1965, i.oldest!!.second)
        assertEquals("b", i.longest!!.id)
        assertEquals(listOf(1L, 0L, 1L, 1L, 0L), i.lengths.map { it.second })
        assertEquals(1, i.games)
        assertEquals(1, i.missingPages)
    }
}
