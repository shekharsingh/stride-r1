package app.readshelf.data.external

/** A book as another reading service sees it. */
data class ExternalBook(
    /** "kindle" or "kobo". */
    val source: String,
    /** ASIN for Kindle, ContentID for Kobo, or the title for clippings. */
    val externalId: String,
    val title: String,
    val author: String? = null,
    val isbn: String? = null,
    val publisher: String? = null,
    /** 0..100 when known. */
    val percent: Double? = null,
    val finished: Boolean = false,
    val started: Boolean = false,
    val lastReadAt: Long? = null,
    /** Total time the service says was spent reading, in seconds. */
    val secondsSpent: Long? = null,
    val pageCount: Int? = null,
)

/** A timed reading session reported by another service (Kindle export). */
data class ExternalSession(
    val source: String,
    val externalBookId: String,
    val startedAt: Long,
    val endedAt: Long,
)

data class ExternalData(
    val books: List<ExternalBook> = emptyList(),
    val sessions: List<ExternalSession> = emptyList(),
    val warnings: List<String> = emptyList(),
) {
    operator fun plus(o: ExternalData) =
        ExternalData(books + o.books, sessions + o.sessions, warnings + o.warnings)
}
