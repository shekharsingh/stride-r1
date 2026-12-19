package app.readshelf.data

import app.readshelf.data.db.AppDatabase
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.ReadStatus
import app.readshelf.data.db.ReadingSession
import app.readshelf.data.db.Tombstone
import app.readshelf.data.remote.MetadataCandidate
import app.readshelf.data.remote.MetadataService
import java.util.UUID

class LibraryRepository(private val db: AppDatabase) {
    val items = db.items().observeAll()
    val sessions = db.sessions().observeAll()
    fun item(id: String) = db.items().observe(id)
    fun sessionsFor(id: String) = db.sessions().observeForItem(id)

    suspend fun markViewed(id: String) = db.items().markViewed(id, System.currentTimeMillis())
    suspend fun save(item: LibraryItem) {
        val old = db.items().get(item.id)
        val finishedAt = when {
            item.status == ReadStatus.FINISHED && old?.status != ReadStatus.FINISHED -> item.finishedAt ?: System.currentTimeMillis()
            item.status != ReadStatus.FINISHED -> null
            else -> item.finishedAt
        }
        db.items().upsert(item.copy(updatedAt = System.currentTimeMillis(), finishedAt = finishedAt))
    }

    /** Finds covers for every item whose cover is missing or broken. Returns how many were fixed. */
    suspend fun fixMissingCovers(onProgress: (Int, Int) -> Unit = { _, _ -> }): Int {
        val all = db.items().all()
        var fixed = 0
        all.forEachIndexed { i, item ->
            onProgress(i + 1, all.size)
            val ok = item.coverUrl != null && MetadataService.coverExists(item.coverUrl)
            if (!ok) {
                val byIsbn = (item.isbn13 ?: item.isbn10)?.let { MetadataService.byIsbn(it).firstOrNull()?.coverUrl }
                val url = byIsbn ?: MetadataService.findCover(item.title, item.authorList.firstOrNull(), item.kind)
                if (url != null) { db.items().upsert(item.copy(coverUrl = url)); fixed++ }
            }
        }
        return fixed
    }

    val quotes = db.quotes().observeAll()
    suspend fun saveQuote(q: app.readshelf.data.db.Quote) = db.quotes().upsert(q)
    suspend fun deleteQuote(q: app.readshelf.data.db.Quote) = db.quotes().delete(q)
    suspend fun delete(item: LibraryItem) {
        db.sessions().all().filter { it.itemId == item.id }.forEach { deleteSession(it) }
        db.tombstones().upsert(Tombstone(item.id, "item", item.title))
        db.items().delete(item)
    }
    suspend fun deleteSession(s: ReadingSession) {
        db.tombstones().upsert(Tombstone(s.id, "session"))
        db.sessions().delete(s)
    }
    suspend fun saveSession(s: ReadingSession) = db.sessions().upsert(s.copy(updatedAt = System.currentTimeMillis()))

    /** Creates an item from just a title, filling cover and details from the internet. */
    suspend fun addByTitle(title: String, kind: ItemKind): LibraryItem {
        val existing = db.items().findByTitle(title.trim())
        if (existing != null) return existing
        val best = MetadataService.search(title, kind).firstOrNull()
        val item = newItem(title.trim(), kind).let { if (best != null) it.applyCandidate(best, keepTitle = true) else it }
        db.items().upsert(item)
        return item
    }

    /** Refreshes cover and missing details for an item from the internet. */
    suspend fun enrich(item: LibraryItem): LibraryItem {
        val c = (item.isbn13 ?: item.isbn10)?.let { MetadataService.byIsbn(it).firstOrNull() }
            ?: MetadataService.search(item.title, item.kind).firstOrNull()
            ?: return item.also { i ->
                MetadataService.findCover(i.title, i.authorList.firstOrNull(), i.kind)?.let { save(i.copy(coverUrl = it)) }
            }
        var merged = item.applyCandidate(c, keepTitle = true, onlyMissing = true)
        if (merged.coverUrl == null || !MetadataService.coverExists(merged.coverUrl!!)) {
            merged = merged.copy(coverUrl = MetadataService.findCover(merged.title, merged.authorList.firstOrNull(), merged.kind)
                ?: merged.coverUrl)
        }
        save(merged)
        return merged
    }

    suspend fun startSession(item: LibraryItem, page: Int?, percent: Double?, source: String = "android"): ReadingSession {
        db.sessions().openFor(item.id)?.let { open ->
            // Starting again without closing: close the stale one at its start position.
            db.sessions().upsert(open.copy(endedAt = open.startedAt, endPage = open.startPage,
                endPercent = open.startPercent, updatedAt = System.currentTimeMillis()))
        }
        val s = ReadingSession(UUID.randomUUID().toString(), item.id, System.currentTimeMillis(),
            startPage = page, startPercent = percent, source = source)
        db.sessions().upsert(s)
        if (item.status == ReadStatus.WANT_TO_READ) save(item.copy(status = ReadStatus.READING))
        return s
    }

    suspend fun endSession(item: LibraryItem, page: Int?, percent: Double?): ReadingSession? {
        val open = db.sessions().openFor(item.id) ?: return null
        val ended = open.copy(endedAt = System.currentTimeMillis(), endPage = page, endPercent = percent,
            updatedAt = System.currentTimeMillis())
        db.sessions().upsert(ended)
        val done = (percent != null && percent >= 99.5) ||
            (page != null && item.pageCount != null && page >= item.pageCount)
        if (done) save(item.copy(status = ReadStatus.FINISHED))
        return ended
    }

    companion object {
        fun newItem(title: String, kind: ItemKind) =
            LibraryItem(id = UUID.randomUUID().toString(), kind = kind, title = title)
    }
}

fun LibraryItem.applyCandidate(c: MetadataCandidate, keepTitle: Boolean = false, onlyMissing: Boolean = false): LibraryItem {
    fun <T> pick(cur: T?, new: T?): T? = if (onlyMissing) cur ?: new else new ?: cur
    return copy(
        title = if (keepTitle && title.isNotBlank()) title else c.title,
        subtitle = pick(subtitle, c.subtitle),
        authors = pick(authors, c.authors.takeIf { it.isNotEmpty() }?.joinToString(", ")),
        publisher = pick(publisher, c.publisher),
        publishedDate = pick(publishedDate, c.publishedDate),
        description = pick(description, c.description),
        genres = pick(genres, c.genres.map { it.trim() }.filter { it.isNotEmpty() && !it.equals("general", true) }
            .distinctBy { it.lowercase() }.take(5).takeIf { it.isNotEmpty() }?.joinToString(", ")),
        isbn10 = pick(isbn10, c.isbn10),
        isbn13 = pick(isbn13, c.isbn13),
        pageCount = pick(pageCount, c.pageCount),
        coverUrl = pick(coverUrl, c.coverUrl),
        language = pick(language, c.language),
    )
}
