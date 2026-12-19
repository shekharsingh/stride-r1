package app.readshelf.domain

import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.ReadStatus
import app.readshelf.data.db.ReadingSession
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.max

private const val DAY_MS = 86_400_000L
private const val MAX_SESSION_MS = 12 * 60 * 60 * 1000L // ignore absurd open-ended sessions

data class ItemStats(
    val itemId: String,
    val sessions: Int,
    val completedSessions: Int,
    val totalMinutes: Long,
    /** Pages read across sessions (null if neither pages nor pageCount known). */
    val pagesRead: Double?,
    val pagesPerHour: Double?,
    /** Percent points per hour, always available when progress is known. */
    val percentPerHour: Double?,
    /** 0..100, latest known position. */
    val progressPercent: Double?,
    val sessionsPerWeek: Double,
    val distinctDays: Int,
    val firstReadAt: Long?,
    val lastReadAt: Long?,
    val daysSinceLast: Long?,
    val predictedDaysLeft: Int?,
    val predictedFinish: LocalDate?,
    val openSession: ReadingSession?,
    /** Reading time left at this item's own speed. */
    val hoursLeft: Double? = null,
)

data class Recommendation(val item: LibraryItem, val score: Double, val reason: String)

data class OverallStats(
    val totalItems: Int,
    val byKind: Map<ItemKind, Int>,
    val physical: Int,
    val digital: Int,
    val owned: Int,
    val borrowed: Int,
    val finished: Int,
    val reading: Int,
    val wantToRead: Int,
    val totalHours: Double,
    val avgPagesPerHour: Double?,
    val avgSessionMinutes: Double,
    val sessionsLast7: Int,
    val sessionsLast30: Int,
    val currentStreakDays: Int,
    val longestStreakDays: Int,
    /** Minutes per genre, descending. */
    val genreMinutes: List<Pair<String, Long>>,
    /** Count of items per genre in library, descending. */
    val genreCounts: List<Pair<String, Int>>,
    val topAuthors: List<Pair<String, Long>>,
    /** Last 30 days, oldest first. */
    val dailyMinutes: List<Pair<LocalDate, Long>>,
    val minutesByWeekday: Map<DayOfWeek, Long>,
    val minutesByHour: IntArray,
    val finishedPerMonth: List<Pair<String, Int>>,
    val minutesToday: Long = 0,
    val minutesThisWeek: Long = 0,
    val minutesLastWeek: Long = 0,
    val pagesThisWeek: Double = 0.0,
    val neverTouched: Int = 0,
    val finishedThisYear: Int = 0,
    val pagesThisYear: Double = 0.0,
    val minutesThisYear: Long = 0,
    /** Last 12 months, oldest first: "2026-12" to pages read. */
    val pagesPerMonth: List<Pair<String, Long>> = emptyList(),
    /** Last 26 weeks of daily minutes, oldest first, starting on a Monday. */
    val heatmap: List<Pair<LocalDate, Long>> = emptyList(),
    val avgRating: Double? = null,
    val minutesTodayGoalPct: Int = 0,
)

object Analytics {

    fun durationMs(s: ReadingSession): Long? =
        s.endedAt?.let { (it - s.startedAt).coerceIn(0, MAX_SESSION_MS) }

    /** Converts a page/percent position to percent (0..100) if possible. */
    fun toPercent(page: Int?, percent: Double?, pageCount: Int?): Double? = when {
        percent != null -> percent.coerceIn(0.0, 100.0)
        page != null && pageCount != null && pageCount > 0 -> (page * 100.0 / pageCount).coerceIn(0.0, 100.0)
        else -> null
    }

    fun toPage(page: Int?, percent: Double?, pageCount: Int?): Double? = when {
        page != null -> page.toDouble()
        percent != null && pageCount != null && pageCount > 0 -> percent / 100.0 * pageCount
        else -> null
    }

    fun pagesIn(s: ReadingSession, pageCount: Int?): Double? {
        val a = toPage(s.startPage, s.startPercent, pageCount)
        val b = toPage(s.endPage, s.endPercent, pageCount)
        return if (a != null && b != null) max(0.0, b - a) else null
    }

    fun percentIn(s: ReadingSession, pageCount: Int?): Double? {
        val a = toPercent(s.startPage, s.startPercent, pageCount)
        val b = toPercent(s.endPage, s.endPercent, pageCount)
        return if (a != null && b != null) max(0.0, b - a) else null
    }

    private fun lastActivity(item: LibraryItem, sessions: List<ReadingSession>): Long =
        sessions.filter { it.itemId == item.id }.maxOfOrNull { it.endedAt ?: it.startedAt } ?: item.updatedAt

    fun itemStats(
        item: LibraryItem,
        sessions: List<ReadingSession>,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): ItemStats {
        val mine = sessions.filter { it.itemId == item.id }.sortedBy { it.startedAt }
        val closed = mine.filter { !it.isOpen }
        val totalMs = closed.sumOf { durationMs(it) ?: 0 }
        val hours = totalMs / 3_600_000.0

        val pages = closed.mapNotNull { pagesIn(it, item.pageCount) }.takeIf { it.isNotEmpty() }?.sum()
        val pct = closed.mapNotNull { percentIn(it, item.pageCount) }.takeIf { it.isNotEmpty() }?.sum()

        // Latest known position: last session's end, else its start.
        val progress = mine.asReversed().firstNotNullOfOrNull {
            toPercent(it.endPage, it.endPercent, item.pageCount) ?: toPercent(it.startPage, it.startPercent, item.pageCount)
        } ?: if (item.status == ReadStatus.FINISHED) 100.0 else null

        val first = mine.firstOrNull()?.startedAt
        val last = mine.lastOrNull()?.let { it.endedAt ?: it.startedAt }
        val days = mine.map { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }.toSet()
        val spanWeeks = if (first == null) 0.0 else max(1.0, (now - first) / (7.0 * DAY_MS))
        val perWeek = if (first == null) 0.0 else mine.size / spanWeeks

        // Prediction: percent per calendar day over the active window (capped to last 30 days of activity).
        var daysLeft: Int? = null
        var finish: LocalDate? = null
        if (progress != null && progress < 100.0 && item.status != ReadStatus.FINISHED && closed.isNotEmpty()) {
            val windowStart = max(first!!, now - 30 * DAY_MS)
            val recent = closed.filter { it.startedAt >= windowStart }.ifEmpty { closed }
            val gained = recent.mapNotNull { percentIn(it, item.pageCount) }.sum()
            val spanDays = max(1.0, (now - recent.first().startedAt) / DAY_MS.toDouble())
            val perDay = gained / spanDays
            if (perDay > 0.0) {
                daysLeft = ceil((100.0 - progress) / perDay).toInt()
                finish = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(daysLeft.toLong())
            }
        }

        return ItemStats(
            itemId = item.id,
            sessions = mine.size,
            completedSessions = closed.size,
            totalMinutes = totalMs / 60_000,
            pagesRead = pages,
            pagesPerHour = if (pages != null && hours > 0.01) pages / hours else null,
            percentPerHour = if (pct != null && hours > 0.01) pct / hours else null,
            progressPercent = progress,
            sessionsPerWeek = perWeek,
            distinctDays = days.size,
            firstReadAt = first,
            lastReadAt = last,
            daysSinceLast = last?.let { (now - it) / DAY_MS },
            predictedDaysLeft = daysLeft,
            predictedFinish = finish,
            openSession = mine.lastOrNull { it.isOpen },
            hoursLeft = if (progress != null && progress < 100 && pct != null && hours > 0.01 && pct > 0)
                (100.0 - progress) / (pct / hours) else null,
        )
    }

    fun overall(
        items: List<LibraryItem>,
        sessions: List<ReadingSession>,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): OverallStats {
        val byId = items.associateBy { it.id }
        val closed = sessions.filter { !it.isOpen && byId.containsKey(it.itemId) }
        val totalMs = closed.sumOf { durationMs(it) ?: 0 }
        val pageSessions = closed.mapNotNull { s ->
            pagesIn(s, byId[s.itemId]?.pageCount)?.let { it to (durationMs(s) ?: 0) }
        }.filter { it.second > 0 }
        val pageHours = pageSessions.sumOf { it.second } / 3_600_000.0

        fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val readDays = sessions.map { date(it.startedAt) }.toSortedSet()

        var current = 0
        var d = if (today in readDays) today else today.minusDays(1)
        while (d in readDays) { current++; d = d.minusDays(1) }
        var longest = 0; var run = 0; var prev: LocalDate? = null
        for (day in readDays) {
            run = if (prev != null && ChronoUnit.DAYS.between(prev, day) == 1L) run + 1 else 1
            longest = max(longest, run); prev = day
        }

        val genreMin = mutableMapOf<String, Long>()
        val authorMin = mutableMapOf<String, Long>()
        closed.forEach { s ->
            val it = byId[s.itemId] ?: return@forEach
            val m = (durationMs(s) ?: 0) / 60_000
            it.genreList.ifEmpty { listOf("Uncategorised") }.forEach { g -> genreMin.merge(g, m, Long::plus) }
            it.authorList.forEach { a -> authorMin.merge(a, m, Long::plus) }
        }
        val genreCounts = items.flatMap { it.genreList }.groupingBy { it }.eachCount()
            .toList().sortedByDescending { it.second }

        val daily = (29 downTo 0).map { back ->
            val day = today.minusDays(back.toLong())
            day to closed.filter { date(it.startedAt) == day }.sumOf { (durationMs(it) ?: 0) / 60_000 }
        }
        val weekday = DayOfWeek.entries.associateWith { wd ->
            closed.filter { date(it.startedAt).dayOfWeek == wd }.sumOf { (durationMs(it) ?: 0) / 60_000 }
        }
        val hours = IntArray(24)
        closed.forEach { s ->
            val h = Instant.ofEpochMilli(s.startedAt).atZone(zone).hour
            hours[h] += ((durationMs(s) ?: 0) / 60_000).toInt()
        }
        val finishedPerMonth = items.filter { it.status == ReadStatus.FINISHED }
            .map { item -> item.finishedAt ?: lastActivity(item, sessions) }
            .groupingBy { date(it).withDayOfMonth(1).toString().substring(0, 7) }.eachCount()
            .toList().sortedBy { it.first }.takeLast(12)

        val weekAgo = now - 7 * DAY_MS
        val twoWeeksAgo = now - 14 * DAY_MS
        fun mins(f: (ReadingSession) -> Boolean) = closed.filter(f).sumOf { (durationMs(it) ?: 0) / 60_000 }
        val touched = sessions.map { it.itemId }.toSet()

        val year = today.year
        val yearStart = today.withDayOfYear(1)
        val heatStart = today.minusWeeks(25).with(DayOfWeek.MONDAY)
        val minsByDay = closed.groupBy { date(it.startedAt) }.mapValues { (_, v) -> v.sumOf { (durationMs(it) ?: 0) / 60_000 } }
        val months = (11 downTo 0).map { today.withDayOfMonth(1).minusMonths(it.toLong()) }
        val pagesByMonth = closed.groupBy { date(it.startedAt).withDayOfMonth(1) }
            .mapValues { (_, v) -> v.sumOf { pagesIn(it, byId[it.itemId]?.pageCount) ?: 0.0 }.toLong() }

        return OverallStats(
            finishedThisYear = items.count { it.status == ReadStatus.FINISHED &&
                date(it.finishedAt ?: lastActivity(it, sessions)).year == year },
            pagesThisYear = closed.filter { !date(it.startedAt).isBefore(yearStart) }.sumOf { pagesIn(it, byId[it.itemId]?.pageCount) ?: 0.0 },
            minutesThisYear = mins { !date(it.startedAt).isBefore(yearStart) },
            pagesPerMonth = months.map { it.toString().substring(0, 7) to (pagesByMonth[it] ?: 0L) },
            heatmap = generateSequence(heatStart) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }
                .map { it to (minsByDay[it] ?: 0L) }.toList(),
            avgRating = items.mapNotNull { it.rating }.takeIf { it.isNotEmpty() }?.average()?.div(2.0),
            minutesToday = mins { date(it.startedAt) == today },
            minutesThisWeek = mins { it.startedAt >= weekAgo },
            minutesLastWeek = mins { it.startedAt in twoWeeksAgo until weekAgo },
            pagesThisWeek = closed.filter { it.startedAt >= weekAgo }.sumOf { pagesIn(it, byId[it.itemId]?.pageCount) ?: 0.0 },
            neverTouched = items.count { it.id !in touched && it.viewCount == 0 },
            totalItems = items.size,
            byKind = ItemKind.entries.associateWith { k -> items.count { it.kind == k } },
            physical = items.count { it.format == app.readshelf.data.db.ItemFormat.PHYSICAL },
            digital = items.count { it.format == app.readshelf.data.db.ItemFormat.DIGITAL },
            owned = items.count { it.ownership == app.readshelf.data.db.Ownership.OWNED },
            borrowed = items.count { it.ownership == app.readshelf.data.db.Ownership.BORROWED },
            finished = items.count { it.status == ReadStatus.FINISHED },
            reading = items.count { it.status == ReadStatus.READING },
            wantToRead = items.count { it.status == ReadStatus.WANT_TO_READ },
            totalHours = totalMs / 3_600_000.0,
            avgPagesPerHour = if (pageHours > 0.01) pageSessions.sumOf { it.first } / pageHours else null,
            avgSessionMinutes = if (closed.isEmpty()) 0.0 else totalMs / 60_000.0 / closed.size,
            sessionsLast7 = sessions.count { now - it.startedAt <= 7 * DAY_MS },
            sessionsLast30 = sessions.count { now - it.startedAt <= 30 * DAY_MS },
            currentStreakDays = current,
            longestStreakDays = longest,
            genreMinutes = genreMin.toList().sortedByDescending { it.second },
            genreCounts = genreCounts,
            topAuthors = authorMin.toList().sortedByDescending { it.second }.take(5),
            dailyMinutes = daily,
            minutesByWeekday = weekday,
            minutesByHour = hours,
            finishedPerMonth = finishedPerMonth,
        )
    }

    /**
     * Suggests what to read next from the user's own shelf, scored by how much time
     * they spend on each genre/author and by how long a started item has been idle.
     */
    fun recommend(
        items: List<LibraryItem>,
        sessions: List<ReadingSession>,
        now: Long = System.currentTimeMillis(),
        limit: Int = 5,
    ): List<Recommendation> {
        val o = overall(items, sessions, now)
        val totalG = o.genreMinutes.sumOf { it.second }.coerceAtLeast(1)
        val gAff = o.genreMinutes.associate { it.first.lowercase() to it.second.toDouble() / totalG }
        val totalA = o.topAuthors.sumOf { it.second }.coerceAtLeast(1)
        val aAff = o.topAuthors.associate { it.first.lowercase() to it.second.toDouble() / totalA }
        val lastByItem = sessions.groupBy { it.itemId }.mapValues { (_, v) -> v.maxOf { it.endedAt ?: it.startedAt } }

        return items.filter { it.status == ReadStatus.WANT_TO_READ || it.status == ReadStatus.READING }
            .map { item ->
                val g = item.genreList.maxOfOrNull { gAff[it.lowercase()] ?: 0.0 } ?: 0.0
                val a = item.authorList.maxOfOrNull { aAff[it.lowercase()] ?: 0.0 } ?: 0.0
                val idleDays = lastByItem[item.id]?.let { (now - it) / DAY_MS } ?: 0
                val resume = if (item.status == ReadStatus.READING && idleDays >= 3) 0.5 + minOf(idleDays, 30) / 60.0 else 0.0
                val due = item.dueDate?.let { if (it > now && it - now < 14 * DAY_MS) 0.8 else 0.0 } ?: 0.0
                val score = g * 2 + a * 1.5 + resume + due + (if (item.kind == ItemKind.BOOK) 0.05 else 0.0)
                val reason = when {
                    due > 0 -> "Borrowed and due soon"
                    resume > 0 -> "You started this $idleDays days ago"
                    a > 0 && a >= g -> "You enjoy ${item.authorList.first()}"
                    g > 0 -> "Matches your favourite genre: ${item.genreList.maxBy { gAff[it.lowercase()] ?: 0.0 }}"
                    else -> "Waiting on your shelf"
                }
                Recommendation(item, score, reason)
            }
            .sortedByDescending { it.score }
            .take(limit)
    }
}
