package app.readshelf.domain

import app.readshelf.data.db.ItemFormat
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.Ownership
import app.readshelf.data.db.ReadStatus
import app.readshelf.data.db.ReadingSession

/** Facts about the collection itself (not reading activity), for the dashboard. */
data class LibraryInsights(
    val totalPages: Long = 0,
    val unreadPages: Long = 0,
    val unreadBooks: Int = 0,
    val avgPages: Int? = null,
    val statusCounts: List<Pair<String, Long>> = emptyList(),
    val genres: List<Pair<String, Long>> = emptyList(),
    val authors: List<Pair<String, Long>> = emptyList(),
    val publishers: List<Pair<String, Long>> = emptyList(),
    val decades: List<Pair<String, Long>> = emptyList(),
    val lengths: List<Pair<String, Long>> = emptyList(),
    val longest: LibraryItem? = null,
    val shortest: LibraryItem? = null,
    val oldest: Pair<LibraryItem, Int>? = null,
    val newest: Pair<LibraryItem, Int>? = null,
    val missingCovers: Int = 0,
    val missingPages: Int = 0,
    val withSeries: Int = 0,
    val lentOut: Int = 0,
    /** Height of all books stacked, in centimetres (about 0.1 mm per leaf). */
    val stackCm: Double = 0.0,
    val physical: Int = 0,
    val digital: Int = 0,
    val owned: Int = 0,
    val borrowed: Int = 0,
    val books: Int = 0,
    val magazines: Int = 0,
    val games: Int = 0,
    val addedThisMonth: Int = 0,
    val longestSessionMin: Long = 0,
    val totalSessions: Int = 0,
    val bestDayMinutes: Long = 0,
    val recentlyAdded: List<LibraryItem> = emptyList(),
)

object Insights {
    private val yearRx = Regex("(1[5-9]|20)\\d{2}")

    fun year(item: LibraryItem): Int? = item.publishedDate?.let { yearRx.find(it)?.value?.toIntOrNull() }

    fun compute(items: List<LibraryItem>, sessions: List<ReadingSession> = emptyList(), now: Long = System.currentTimeMillis()): LibraryInsights {
        if (items.isEmpty()) return LibraryInsights()
        val books = items.filter { it.kind != ItemKind.GAME }
        val withPages = books.filter { (it.pageCount ?: 0) > 0 }
        val unread = books.filter { it.status != ReadStatus.FINISHED && it.status != ReadStatus.ABANDONED }
        fun top(seq: Sequence<String>, n: Int) = seq.map { it.trim() }.filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(n).map { it.key to it.value.toLong() }

        val years = books.mapNotNull { b -> year(b)?.let { b to it } }
        val decades = years.groupingBy { (it.second / 10) * 10 }.eachCount().toSortedMap()
            .let { m -> m.entries.toList().takeLast(8).map { "${it.key.toString().takeLast(2)}s" to it.value.toLong() } }

        val buckets = listOf("<150" to 0..149, "150-299" to 150..299, "300-449" to 300..449, "450-599" to 450..599, "600+" to 600..100_000)
        val lengths = buckets.map { (l, r) -> l to withPages.count { it.pageCount!! in r }.toLong() }

        val status = listOf(
            "Want to read" to items.count { it.status == ReadStatus.WANT_TO_READ },
            "Reading" to items.count { it.status == ReadStatus.READING },
            "Finished" to items.count { it.status == ReadStatus.FINISHED },
            "Abandoned" to items.count { it.status == ReadStatus.ABANDONED },
        ).filter { it.second > 0 }.map { it.first to it.second.toLong() }

        val closed = sessions.filter { it.endedAt != null }
        val longestSession = closed.maxOfOrNull { (Analytics.durationMs(it) ?: 0) / 60_000 } ?: 0
        val byDay = closed.groupBy { it.startedAt / 86_400_000L }.mapValues { e -> e.value.sumOf { (Analytics.durationMs(it) ?: 0) / 60_000 } }
        val monthAgo = now - 30L * 86_400_000L

        return LibraryInsights(
            totalPages = withPages.sumOf { it.pageCount!!.toLong() },
            unreadPages = unread.sumOf { (it.pageCount ?: 0).toLong() },
            unreadBooks = unread.size,
            avgPages = withPages.takeIf { it.isNotEmpty() }?.let { l -> (l.sumOf { it.pageCount!! } / l.size) },
            statusCounts = status,
            genres = top(items.asSequence().flatMap { it.genreList.take(1) }, 7),
            authors = top(books.asSequence().flatMap { it.authorList }, 6),
            publishers = top(books.asSequence().mapNotNull { it.publisher?.substringBefore(';')?.substringBefore(',') }, 5),
            decades = decades,
            lengths = lengths,
            longest = withPages.maxByOrNull { it.pageCount!! },
            shortest = withPages.minByOrNull { it.pageCount!! },
            oldest = years.minByOrNull { it.second },
            newest = years.maxByOrNull { it.second },
            missingCovers = items.count { it.coverUrl.isNullOrBlank() },
            missingPages = books.count { (it.pageCount ?: 0) <= 0 },
            withSeries = items.count { !it.series.isNullOrBlank() },
            lentOut = items.count { !it.lentTo.isNullOrBlank() },
            stackCm = withPages.sumOf { it.pageCount!! } * 0.005 + withPages.size * 0.3,
            physical = items.count { it.format == ItemFormat.PHYSICAL },
            digital = items.count { it.format == ItemFormat.DIGITAL },
            owned = items.count { it.ownership == Ownership.OWNED },
            borrowed = items.count { it.ownership == Ownership.BORROWED },
            books = items.count { it.kind == ItemKind.BOOK },
            magazines = items.count { it.kind == ItemKind.MAGAZINE },
            games = items.count { it.kind == ItemKind.GAME },
            addedThisMonth = items.count { it.addedAt >= monthAgo },
            longestSessionMin = longestSession,
            totalSessions = closed.size,
            bestDayMinutes = byDay.values.maxOrNull() ?: 0,
            recentlyAdded = items.sortedByDescending { it.addedAt }.take(12),
        )
    }
}
