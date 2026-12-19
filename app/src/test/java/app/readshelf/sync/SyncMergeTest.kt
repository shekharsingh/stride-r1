package app.readshelf.sync

import app.readshelf.data.db.ItemFormat
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.ReadStatus
import app.readshelf.data.db.ReadingSession
import app.readshelf.data.db.Tombstone
import app.readshelf.data.sync.SyncDoc
import app.readshelf.data.sync.SyncItem
import app.readshelf.data.sync.SyncMerge
import app.readshelf.data.sync.SyncSession
import app.readshelf.data.sync.iso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergeTest {
    private val now = 1_800_000_000_000L

    @Test fun createsItemsSpokenOnR1AndImportsSessions() {
        val remote = SyncDoc(
            items = listOf(SyncItem("r1-item", "Project Hail Mary", kind = "BOOK", updatedAt = iso(now - 1000))),
            sessions = listOf(SyncSession("s1", "r1-item", "Project Hail Mary", iso(now - 7_200_000), iso(now - 3_600_000),
                startPage = 10, endPage = 50, updatedAt = iso(now - 3_600_000))),
        )
        val r = SyncMerge.merge(emptyList(), emptyList(), remote, now)
        assertEquals(1, r.newItems.size)
        assertEquals(1, r.sessionsToUpsert.size)
        assertEquals(50, r.sessionsToUpsert[0].endPage)
        assertEquals(1, r.outgoing.items.size)
        assertEquals(1, r.outgoing.sessions.size)
    }

    @Test fun matchesExistingItemByTitleAndKeepsLocalId() {
        val local = listOf(LibraryItem(id = "local", title = "Dune", updatedAt = now))
        val remote = SyncDoc(
            items = listOf(SyncItem("remote", "dune", updatedAt = iso(now - 5000))),
            sessions = listOf(SyncSession("s1", "remote", "Dune", iso(now - 1000), updatedAt = iso(now - 1000))),
        )
        val r = SyncMerge.merge(local, emptyList(), remote, now)
        assertTrue(r.newItems.isEmpty())
        assertEquals("local", r.sessionsToUpsert.single().itemId)
    }

    @Test fun newerRemoteWinsAndOlderLoses() {
        val local = listOf(LibraryItem(id = "a", title = "Dune", updatedAt = now - 10_000))
        val sess = ReadingSession("s1", "a", now - 50_000, null, startPage = 5, updatedAt = now - 100)
        val remote = SyncDoc(
            items = listOf(SyncItem("a", "Dune", status = "FINISHED", format = "DIGITAL", updatedAt = iso(now - 1))),
            sessions = listOf(SyncSession("s1", "a", "Dune", iso(now - 50_000), iso(now - 10_000), endPage = 99, updatedAt = iso(now - 5_000))),
        )
        val r = SyncMerge.merge(local, listOf(sess), remote, now)
        assertEquals(ReadStatus.FINISHED, r.updatedItems.single().status)
        assertEquals(ItemFormat.DIGITAL, r.updatedItems.single().format)
        assertTrue(r.sessionsToUpsert.isEmpty()) // local session edit is newer
    }

    @Test fun localDeletePropagatesAsTombstone() {
        val remote = SyncDoc(items = listOf(SyncItem("a", "Dune", updatedAt = iso(now - 10_000))))
        val r = SyncMerge.merge(emptyList(), emptyList(), remote, now, listOf(Tombstone("a", "item", "Dune", now - 1000)))
        assertTrue(r.newItems.isEmpty())
        assertEquals(true, r.outgoing.items.single().deleted)
    }

    @Test fun remoteDeleteRemovesLocal() {
        val local = listOf(LibraryItem(id = "a", title = "Dune", updatedAt = now - 10_000))
        val remote = SyncDoc(items = listOf(SyncItem("a", "Dune", deleted = true, updatedAt = iso(now - 1))))
        val r = SyncMerge.merge(local, emptyList(), remote, now)
        assertEquals(setOf("a"), r.deletedItemIds)
    }
}
