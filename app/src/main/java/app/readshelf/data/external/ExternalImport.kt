package app.readshelf.data.external

import app.readshelf.data.db.ItemFormat
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.Ownership
import app.readshelf.data.db.ReadStatus
import app.readshelf.data.db.ReadingSession
import app.readshelf.domain.Analytics
import java.util.UUID

data class ImportPlan(
    val newItems: List<LibraryItem>,
    val updatedItems: List<LibraryItem>,
    val newSessions: List<ReadingSession>,
) {
    val summary get() = "${newItems.size} new, ${updatedItems.size} updated, ${newSessions.size} reading sessions"
}

/**
 * Turns Kindle/Kobo data into library changes. Pure and idempotent: session ids are derived from the
 * source data, so importing the same file twice adds nothing.
 */
object ExternalImport {
    private const val MAX_SESSION_MS = 6 * 3_600_000L

    fun normTitle(t: String) = t.lowercase()
        .replace(Regex("""\s*[(\[].*?[)\]]\s*"""), " ")   // "(Dune Chronicles Book 1)"
        .substringBefore(':')
        .replace(Regex("[^\\p{L}\\p{N} ]"), "")
        .replace(Regex("\\s+"), " ").trim()

    fun plan(
        items: List<LibraryItem>,
        sessions: List<ReadingSession>,
        data: ExternalData,
        now: Long = System.currentTimeMillis(),
    ): ImportPlan {
        val byIsbn = items.filter { it.isbn13 != null || it.isbn10 != null }
            .flatMap { i -> listOfNotNull(i.isbn13, i.isbn10).map { it to i } }.toMap()
        val byTitle = items.associateBy { normTitle(it.title) }.toMutableMap()
        val existingSessionIds = sessions.map { it.id }.toSet()
        val updated = linkedMapOf<String, LibraryItem>()
        val created = linkedMapOf<String, LibraryItem>()
        val newSessions = mutableListOf<ReadingSession>()
        val bookToItem = mutableMapOf<String, String>()
        val tag = { src: String -> if (src == "kobo") "Kobo" else "Kindle" }

        for (b in data.books) {
            val key = normTitle(b.title)
            if (key.isEmpty()) continue
            val match = b.isbn?.let { byIsbn[it] } ?: byTitle[key] ?: created[key]
            val wantStatus = when {
                b.finished -> ReadStatus.FINISHED
                b.started -> ReadStatus.READING
                else -> null
            }
            if (match == null) {
                val item = LibraryItem(
                    id = UUID.nameUUIDFromBytes("${b.source}:${b.externalId}".toByteArray()).toString(),
                    kind = ItemKind.BOOK, title = b.title.trim(), authors = b.author,
                    isbn13 = b.isbn?.takeIf { it.length == 13 }, isbn10 = b.isbn?.takeIf { it.length == 10 },
                    publisher = b.publisher, pageCount = b.pageCount, format = ItemFormat.DIGITAL, ownership = Ownership.OWNED,
                    location = tag(b.source), status = wantStatus ?: ReadStatus.WANT_TO_READ,
                    addedAt = now, updatedAt = now,
                )
                created[key] = item
                byTitle[key] = item
                bookToItem[b.externalId] = item.id
            } else {
                bookToItem[b.externalId] = match.id
                val base = created[key]?.takeIf { it.id == match.id } ?: updated[match.id] ?: match
                val promote = wantStatus != null && wantStatus.ordinal > base.status.ordinal
                val next = base.copy(
                    status = if (promote) wantStatus!! else base.status,
                    location = base.location ?: tag(b.source),
                    pageCount = base.pageCount ?: b.pageCount,
                    authors = base.authors ?: b.author,
                )
                if (next != base) {
                    if (created.containsKey(key) && created[key]!!.id == next.id) created[key] = next
                    else updated[next.id] = next.copy(updatedAt = now)
                }
            }

            // Kobo only reports a running position: record one catch-up session when it moved forward.
            if (b.percent != null && b.lastReadAt != null && b.source == "kobo") {
                val itemId = bookToItem[b.externalId]!!
                val item = created.values.firstOrNull { it.id == itemId } ?: updated[itemId] ?: items.first { it.id == itemId }
                val prev = Analytics.itemStats(item, sessions.filter { it.itemId == itemId }, now).progressPercent ?: 0.0
                val id = "kobo-${b.externalId.hashCode().toUInt()}-${b.percent.toInt()}"
                if (b.percent > prev + 0.5 && id !in existingSessionIds) {
                    val spentBefore = sessions.filter { it.itemId == itemId && it.source == "kobo" }
                        .sumOf { (it.endedAt ?: it.startedAt) - it.startedAt }
                    val dur = b.secondsSpent?.let { (it * 1000 - spentBefore).coerceIn(0, MAX_SESSION_MS) } ?: 0
                    newSessions += ReadingSession(id, itemId, b.lastReadAt - dur, b.lastReadAt,
                        startPercent = prev, endPercent = b.percent, source = "kobo", updatedAt = now)
                }
            }
        }

        for (s in data.sessions) {
            val itemId = bookToItem[s.externalBookId] ?: continue
            val id = "${s.source}-${s.externalBookId}-${s.startedAt}"
            if (id in existingSessionIds) continue
            val end = minOf(s.endedAt, s.startedAt + MAX_SESSION_MS)
            newSessions += ReadingSession(id, itemId, s.startedAt, end, source = s.source, updatedAt = now)
        }
        return ImportPlan(created.values.toList(), updated.values.toList(), newSessions.distinctBy { it.id })
    }
}
