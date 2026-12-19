package app.readshelf.data.sync

import kotlinx.serialization.Serializable

/**
 * Shared with the Rabbit R1 agent (see the project's sync contract, schemaVersion 1).
 * Everything beyond id/title/kind is optional so either side can add fields.
 */
@Serializable
data class SyncDoc(
    val schemaVersion: Int = 1,
    val updatedAt: String? = null,
    val items: List<SyncItem> = emptyList(),
    val sessions: List<SyncSession> = emptyList(),
)

@Serializable
data class SyncItem(
    val id: String,
    val title: String,
    val author: String? = null,
    val kind: String = "BOOK",
    val totalPages: Int? = null,
    val genre: String? = null,
    val subjects: List<String>? = null,
    val format: String? = null,
    val ownership: String? = null,
    val isbn: String? = null,
    val coverUrl: String? = null,
    val publisher: String? = null,
    val publishedYear: Int? = null,
    /** WANT | READING | FINISHED | ABANDONED */
    val status: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val deleted: Boolean? = null,
)

@Serializable
data class SyncSession(
    val id: String,
    val itemId: String,
    val itemTitle: String? = null,
    val startedAt: String,
    val endedAt: String? = null,
    val startPage: Int? = null,
    val endPage: Int? = null,
    val startPercent: Double? = null,
    val endPercent: Double? = null,
    val source: String = "r1",
    val updatedAt: String? = null,
    val deleted: Boolean? = null,
)
