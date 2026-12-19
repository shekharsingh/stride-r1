package app.readshelf.data.sync

import app.readshelf.data.db.ItemFormat
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.Ownership
import app.readshelf.data.db.ReadStatus
import app.readshelf.data.db.ReadingSession
import app.readshelf.data.db.Tombstone
import java.time.Instant

fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString()
fun parseIso(s: String?): Long? = s?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

/** Result of merging the remote log with the local database. Pure, so it can be unit tested. */
data class MergeResult(
    /** Items the phone doesn't know yet (often only a title from the R1); created then enriched online. */
    val newItems: List<LibraryItem>,
    /** Known items whose remote copy is newer. */
    val updatedItems: List<LibraryItem>,
    val deletedItemIds: Set<String>,
    val sessionsToUpsert: List<ReadingSession>,
    val deletedSessionIds: Set<String>,
    val outgoing: SyncDoc,
)

object SyncMerge {
    private fun statusFrom(s: String?) = when (s?.uppercase()) {
        "WANT", "WANT_TO_READ" -> ReadStatus.WANT_TO_READ
        "READING" -> ReadStatus.READING
        "FINISHED" -> ReadStatus.FINISHED
        "ABANDONED" -> ReadStatus.ABANDONED
        else -> null
    }
    private fun statusTo(s: ReadStatus) = if (s == ReadStatus.WANT_TO_READ) "WANT" else s.name
    private inline fun <reified E : Enum<E>> enumOrNull(s: String?): E? =
        s?.let { v -> enumValues<E>().firstOrNull { it.name.equals(v, true) } }

    private fun LibraryItem.withRemote(r: SyncItem, updated: Long): LibraryItem = copy(
        title = r.title.trim().ifEmpty { title },
        authors = r.author ?: authors,
        kind = enumOrNull<ItemKind>(r.kind) ?: kind,
        pageCount = r.totalPages ?: pageCount,
        genres = (listOfNotNull(r.genre) + (r.subjects ?: emptyList())).distinct()
            .takeIf { it.isNotEmpty() }?.joinToString(", ") ?: genres,
        format = enumOrNull<ItemFormat>(r.format) ?: format,
        ownership = enumOrNull<Ownership>(r.ownership) ?: ownership,
        isbn13 = r.isbn?.takeIf { it.length == 13 } ?: isbn13,
        isbn10 = r.isbn?.takeIf { it.length == 10 } ?: isbn10,
        coverUrl = r.coverUrl ?: coverUrl,
        publisher = r.publisher ?: publisher,
        publishedDate = r.publishedYear?.toString() ?: publishedDate,
        status = statusFrom(r.status) ?: status,
        updatedAt = updated,
    )

    fun merge(
        local: List<LibraryItem>,
        localSessions: List<ReadingSession>,
        remote: SyncDoc,
        now: Long,
        tombstones: List<Tombstone> = emptyList(),
    ): MergeResult {
        val deadItems = tombstones.filter { it.type == "item" }.associateBy { it.id }
        val deadSessions = tombstones.filter { it.type == "session" }.associateBy { it.id }
        val localById = local.associateBy { it.id }
        val norm = { t: String -> t.trim().lowercase().replace(Regex("\\s+"), " ") }
        val localByTitle = local.associateBy { norm(it.title) + "|" + it.kind }
        val idMap = mutableMapOf<String, String>()
        val newItems = mutableListOf<LibraryItem>()
        val updated = mutableListOf<LibraryItem>()
        val deletedItems = mutableSetOf<String>()
        val tombstoneItems = mutableListOf<SyncItem>()

        for (ri in remote.items) {
            val kind = enumOrNull<ItemKind>(ri.kind) ?: ItemKind.BOOK
            val rUpdated = parseIso(ri.updatedAt) ?: 0L
            val match = localById[ri.id] ?: localByTitle[norm(ri.title) + "|" + kind]
            val localDead = deadItems[ri.id]
            if (localDead != null && rUpdated <= localDead.deletedAt) {
                tombstoneItems += ri.copy(deleted = true, updatedAt = iso(localDead.deletedAt))
                continue
            }
            if (ri.deleted == true) {
                tombstoneItems += ri
                if (match != null && rUpdated >= match.updatedAt) deletedItems += match.id
                continue
            }
            if (match != null) {
                idMap[ri.id] = match.id
                if (rUpdated > match.updatedAt) updated += match.withRemote(ri, rUpdated)
            } else {
                val created = parseIso(ri.createdAt) ?: rUpdated.takeIf { it > 0 } ?: now
                newItems += LibraryItem(id = ri.id, title = ri.title.trim(), kind = kind, addedAt = created)
                    .withRemote(ri, rUpdated.takeIf { it > 0 } ?: now)
                idMap[ri.id] = ri.id
            }
        }
        // Sessions pointing at an unknown item id but carrying a title.
        val knownTitles = (local + newItems).associateBy { norm(it.title) }.toMutableMap()
        for (rs in remote.sessions) {
            if (rs.deleted == true || rs.itemId in deadItems || idMap.containsKey(rs.itemId) || localById.containsKey(rs.itemId)) continue
            val title = rs.itemTitle?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val existing = knownTitles[norm(title)]
            if (existing != null) idMap[rs.itemId] = existing.id
            else {
                val item = LibraryItem(id = rs.itemId, title = title, updatedAt = now)
                newItems += item; knownTitles[norm(title)] = item; idMap[rs.itemId] = item.id
            }
        }

        val localSess = localSessions.associateBy { it.id }
        val toUpsert = mutableListOf<ReadingSession>()
        val deletedSess = mutableSetOf<String>()
        val tombstoneSess = mutableListOf<SyncSession>()
        for (rs in remote.sessions) {
            val start = parseIso(rs.startedAt) ?: continue
            val remoteUpdated = parseIso(rs.updatedAt) ?: parseIso(rs.endedAt) ?: start
            val mine = localSess[rs.id]
            val localDead = deadSessions[rs.id]
            if (localDead != null && remoteUpdated <= localDead.deletedAt) {
                tombstoneSess += rs.copy(deleted = true, updatedAt = iso(localDead.deletedAt))
                continue
            }
            if (rs.deleted == true) {
                tombstoneSess += rs
                if (mine != null && remoteUpdated >= mine.updatedAt) deletedSess += rs.id
                continue
            }
            val itemId = idMap[rs.itemId] ?: rs.itemId.takeIf { localById.containsKey(it) } ?: continue
            if (itemId in deletedItems) continue
            if (mine == null || remoteUpdated > mine.updatedAt) {
                toUpsert += ReadingSession(rs.id, itemId, start, parseIso(rs.endedAt), rs.startPage, rs.endPage,
                    rs.startPercent, rs.endPercent, rs.source, remoteUpdated)
            }
        }

        // Outgoing document = union of everything (newest wins) plus tombstones so deletes propagate.
        val itemsFinal = (local.associateBy { it.id } + updated.associateBy { it.id } + newItems.associateBy { it.id })
            .filterKeys { it !in deletedItems }
        val sessionsFinal = (localSessions.associateBy { it.id } + toUpsert.associateBy { it.id })
            .filter { (id, s) -> id !in deletedSess && s.itemId in itemsFinal }
        val outgoing = SyncDoc(
            schemaVersion = 1,
            updatedAt = iso(now),
            items = itemsFinal.values.map {
                SyncItem(
                    id = it.id, title = it.title, author = it.authorList.firstOrNull(), kind = it.kind.name,
                    totalPages = it.pageCount, genre = it.genreList.firstOrNull(),
                    subjects = it.genreList.takeIf { g -> g.isNotEmpty() },
                    format = it.format.name, ownership = it.ownership.name, isbn = it.isbn13 ?: it.isbn10,
                    coverUrl = it.coverUrl, publisher = it.publisher,
                    publishedYear = it.publishedDate?.take(4)?.toIntOrNull(), status = statusTo(it.status),
                    createdAt = iso(it.addedAt), updatedAt = iso(it.updatedAt),
                )
            } + tombstoneItems.filter { it.id !in itemsFinal },
            sessions = sessionsFinal.values.sortedBy { it.startedAt }.map {
                SyncSession(it.id, it.itemId, itemsFinal[it.itemId]?.title, iso(it.startedAt), it.endedAt?.let(::iso),
                    it.startPage, it.endPage, it.startPercent, it.endPercent, it.source, iso(it.updatedAt))
            } + tombstoneSess.filter { it.id !in sessionsFinal },
        )
        return MergeResult(newItems, updated, deletedItems, toUpsert, deletedSess, outgoing)
    }
}
