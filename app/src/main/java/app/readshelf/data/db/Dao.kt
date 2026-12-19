package app.readshelf.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ItemDao {
    @Query("SELECT * FROM items ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<LibraryItem>>

    @Query("SELECT * FROM items")
    suspend fun all(): List<LibraryItem>

    @Query("SELECT * FROM items WHERE id = :id")
    fun observe(id: String): Flow<LibraryItem?>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun get(id: String): LibraryItem?

    @Query("SELECT * FROM items WHERE lower(title) = lower(:title) LIMIT 1")
    suspend fun findByTitle(title: String): LibraryItem?

    @Upsert
    suspend fun upsert(item: LibraryItem)

    /** Doesn't touch updatedAt, so viewing an item never wins a sync merge. */
    @Query("UPDATE items SET viewCount = viewCount + 1, lastViewedAt = :at WHERE id = :id")
    suspend fun markViewed(id: String, at: Long)

    @Delete
    suspend fun delete(item: LibraryItem)
}

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<ReadingSession>>

    @Query("SELECT * FROM sessions")
    suspend fun all(): List<ReadingSession>

    @Query("SELECT * FROM sessions WHERE itemId = :itemId ORDER BY startedAt DESC")
    fun observeForItem(itemId: String): Flow<List<ReadingSession>>

    @Query("SELECT * FROM sessions WHERE itemId = :itemId AND endedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun openFor(itemId: String): ReadingSession?

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun get(id: String): ReadingSession?

    @Upsert
    suspend fun upsert(session: ReadingSession)

    @Delete
    suspend fun delete(session: ReadingSession)
}

@Dao
interface TombstoneDao {
    @Query("SELECT * FROM tombstones")
    suspend fun all(): List<Tombstone>

    @Upsert
    suspend fun upsert(t: Tombstone)
}

@Dao
interface QuoteDao {
    @Query("SELECT * FROM quotes")
    suspend fun all(): List<Quote>

    @Query("SELECT * FROM quotes ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<Quote>>

    @Upsert
    suspend fun upsert(q: Quote)

    @Delete
    suspend fun delete(q: Quote)
}
