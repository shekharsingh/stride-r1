package app.readshelf.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class ItemKind { BOOK, MAGAZINE, GAME }
enum class ItemFormat { PHYSICAL, DIGITAL }
enum class Ownership { OWNED, BORROWED }
enum class ReadStatus { WANT_TO_READ, READING, FINISHED, ABANDONED }

/** A book, magazine or game in the user's library. */
@Entity(
    tableName = "items",
    indices = [Index("title"), Index("isbn13"), Index("kind")],
)
data class LibraryItem(
    @PrimaryKey val id: String,
    val kind: ItemKind = ItemKind.BOOK,
    val title: String,
    val subtitle: String? = null,
    /** Comma separated. */
    val authors: String? = null,
    val publisher: String? = null,
    val publishedDate: String? = null,
    val description: String? = null,
    /** Comma separated genres / categories. */
    val genres: String? = null,
    val isbn10: String? = null,
    val isbn13: String? = null,
    val pageCount: Int? = null,
    val coverUrl: String? = null,
    val language: String? = null,
    val format: ItemFormat = ItemFormat.PHYSICAL,
    val ownership: Ownership = Ownership.OWNED,
    /** Who it was borrowed from / library name. */
    val borrowedFrom: String? = null,
    val dueDate: Long? = null,
    val status: ReadStatus = ReadStatus.WANT_TO_READ,
    /** Magazine issue (e.g. "Jan 2026") or game platform (e.g. "PS5"). */
    val edition: String? = null,
    val location: String? = null,
    val rating: Int? = null,
    val notes: String? = null,
    /** How many times the detail page was opened (for "most viewed"). */
    val viewCount: Int = 0,
    val lastViewedAt: Long? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val authorList: List<String> get() = authors.splitCsv()
    val genreList: List<String> get() = genres.splitCsv()
}

fun String?.splitCsv(): List<String> =
    this?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

/**
 * One reading / playing session. Start is spoken first; end may arrive hours later.
 * Progress is either a page number or a percentage.
 */
@Entity(
    tableName = "sessions",
    foreignKeys = [ForeignKey(
        entity = LibraryItem::class,
        parentColumns = ["id"],
        childColumns = ["itemId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("itemId"), Index("startedAt")],
)
data class ReadingSession(
    @PrimaryKey val id: String,
    val itemId: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val startPage: Int? = null,
    val endPage: Int? = null,
    val startPercent: Double? = null,
    val endPercent: Double? = null,
    /** "r1" or "android". */
    val source: String = "android",
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val isOpen: Boolean get() = endedAt == null
}

/** Records a local delete so it can be pushed to the R1 as a soft delete. */
@Entity(tableName = "tombstones")
data class Tombstone(
    @PrimaryKey val id: String,
    /** "item" or "session". */
    val type: String,
    val title: String? = null,
    val deletedAt: Long = System.currentTimeMillis(),
)
