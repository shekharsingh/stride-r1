package app.readshelf.data.remote

import app.readshelf.data.db.ItemKind
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

/** A metadata candidate found online. The user picks one when adding an item. */
data class MetadataCandidate(
    val title: String,
    val subtitle: String? = null,
    val authors: List<String> = emptyList(),
    val publisher: String? = null,
    val publishedDate: String? = null,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val isbn10: String? = null,
    val isbn13: String? = null,
    val pageCount: Int? = null,
    val coverUrl: String? = null,
    val language: String? = null,
    val source: String,
)

/**
 * Looks up covers and details with keyless public APIs:
 * Google Books (books, magazines), Open Library (books fallback, covers),
 * Wikipedia (games and anything else).
 */
object MetadataService {

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    suspend fun search(query: String, kind: ItemKind): List<MetadataCandidate> = coroutineScope {
        val q = query.trim()
        if (q.isEmpty()) return@coroutineScope emptyList()
        when (kind) {
            ItemKind.GAME -> wikipedia(q, suffix = " (video game)") + wikipedia(q)
            ItemKind.MAGAZINE -> {
                val g = async { googleBooks("intitle:${q}", printType = "magazines") }
                val w = async { wikipedia(q, suffix = " (magazine)") + wikipedia(q) }
                g.await() + w.await()
            }
            ItemKind.BOOK -> {
                val g = async { googleBooks("intitle:${q}") }
                val o = async { openLibrary("title=${enc(q)}") }
                val google = g.await()
                val ol = o.await()
                // Google Books first; fill missing covers from Open Library by title match.
                val filled = google.map { c ->
                    if (c.coverUrl != null) c else c.copy(
                        coverUrl = ol.firstOrNull { it.title.equals(c.title, true) && it.coverUrl != null }?.coverUrl
                    )
                }
                (filled + ol).distinctBy { (it.isbn13 ?: it.title.lowercase()) + (it.authors.firstOrNull() ?: "") }
            }
        }.distinctBy { it.title.lowercase() + "|" + it.source + "|" + (it.isbn13 ?: it.publishedDate ?: "") }
    }

    /** Free-text search (e.g. words read off a cover photo, mixing title and author). */
    suspend fun searchFreeText(text: String, kind: ItemKind): List<MetadataCandidate> = coroutineScope {
        val q = text.trim()
        if (q.isEmpty()) return@coroutineScope emptyList()
        if (kind == ItemKind.GAME) return@coroutineScope wikipedia(q, " (video game)") + wikipedia(q)
        val g = async { googleBooks(q, printType = if (kind == ItemKind.MAGAZINE) "magazines" else "books") }
        val o = async { if (kind == ItemKind.BOOK) openLibrary("q=${enc(q)}") else emptyList() }
        (g.await() + o.await()).distinctBy { it.title.lowercase() + "|" + (it.authors.firstOrNull() ?: "") }
    }

    suspend fun byIsbn(isbn: String): List<MetadataCandidate> = coroutineScope {
        val clean = isbn.filter { it.isDigit() || it == 'X' || it == 'x' }
        val g = async { googleBooks("isbn:$clean") }
        val o = async { openLibrary("isbn=$clean") }
        val res = g.await() + o.await()
        res.map { c ->
            when {
                clean.length == 13 && c.isbn13 == null -> c.copy(isbn13 = clean)
                clean.length == 10 && c.isbn10 == null -> c.copy(isbn10 = clean)
                else -> c
            }.let { if (it.coverUrl == null) it.copy(coverUrl = "https://covers.openlibrary.org/b/isbn/$clean-L.jpg?default=false") else it }
        }
    }

    /** Recommendations from the internet for a genre the user reads a lot. */
    suspend fun discover(genre: String, exclude: Set<String>): List<MetadataCandidate> =
        googleBooks("subject:\"$genre\"", orderBy = "relevance", max = 20)
            .filter { it.title.lowercase() !in exclude && it.coverUrl != null }

    private suspend fun googleBooks(
        q: String, printType: String = "books", orderBy: String = "relevance", max: Int = 10,
    ): List<MetadataCandidate> {
        val url = "https://www.googleapis.com/books/v1/volumes?q=${enc(q)}&printType=$printType&orderBy=$orderBy&maxResults=$max"
        val body = Http.getString(url) ?: return emptyList()
        val root = runCatching { Http.json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        val items = root["items"] as? JsonArray ?: return emptyList()
        return items.mapNotNull { el ->
            val v = el.jsonObject["volumeInfo"]?.jsonObject ?: return@mapNotNull null
            val ids = (v["industryIdentifiers"] as? JsonArray)?.map { it.jsonObject } ?: emptyList()
            fun id(type: String) = ids.firstOrNull { it.str("type") == type }?.str("identifier")
            val links = v["imageLinks"] as? JsonObject
            val cover = (links?.str("thumbnail") ?: links?.str("smallThumbnail"))
                ?.replace("http://", "https://")?.replace("&edge=curl", "")?.replace("zoom=1", "zoom=2")
            MetadataCandidate(
                title = v.str("title") ?: return@mapNotNull null,
                subtitle = v.str("subtitle"),
                authors = v.strList("authors"),
                publisher = v.str("publisher"),
                publishedDate = v.str("publishedDate"),
                description = v.str("description"),
                genres = v.strList("categories").flatMap { it.split('/') }.map { it.trim() }.distinct(),
                isbn10 = id("ISBN_10"),
                isbn13 = id("ISBN_13"),
                pageCount = (v["pageCount"])?.jsonPrimitive?.intOrNull,
                coverUrl = cover,
                language = v.str("language"),
                source = "Google Books",
            )
        }
    }

    private suspend fun openLibrary(param: String): List<MetadataCandidate> {
        val url = "https://openlibrary.org/search.json?$param&limit=8" +
            "&fields=title,subtitle,author_name,publisher,first_publish_year,subject,isbn,number_of_pages_median,cover_i,language"
        val body = Http.getString(url) ?: return emptyList()
        val root = runCatching { Http.json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        val docs = root["docs"] as? JsonArray ?: return emptyList()
        return docs.mapNotNull { el ->
            val d = el.jsonObject
            val isbns = d.strList("isbn")
            val coverId = d["cover_i"]?.jsonPrimitive?.intOrNull
            MetadataCandidate(
                title = d.str("title") ?: return@mapNotNull null,
                subtitle = d.str("subtitle"),
                authors = d.strList("author_name"),
                publisher = d.strList("publisher").firstOrNull(),
                publishedDate = d["first_publish_year"]?.jsonPrimitive?.contentOrNull,
                genres = cleanSubjects(d.strList("subject")),
                isbn10 = isbns.firstOrNull { it.length == 10 },
                isbn13 = isbns.firstOrNull { it.length == 13 },
                pageCount = d["number_of_pages_median"]?.jsonPrimitive?.intOrNull,
                coverUrl = coverId?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg" },
                language = d.strList("language").firstOrNull(),
                source = "Open Library",
            )
        }
    }

    private suspend fun wikipedia(q: String, suffix: String = ""): List<MetadataCandidate> {
        val title = (q + suffix).replace(' ', '_')
        val body = Http.getString("https://en.wikipedia.org/api/rest_v1/page/summary/${enc(title).replace("+", "_")}")
            ?: return emptyList()
        val o = runCatching { Http.json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        if (o.str("type") == "disambiguation") return emptyList()
        val img = (o["originalimage"] as? JsonObject)?.str("source") ?: (o["thumbnail"] as? JsonObject)?.str("source")
        return listOf(
            MetadataCandidate(
                title = o.str("title") ?: q,
                subtitle = o.str("description"),
                description = o.str("extract"),
                genres = o.str("description")?.let { listOf(it) } ?: emptyList(),
                coverUrl = img,
                source = "Wikipedia",
            )
        )
    }

    /** Open Library subjects are noisy ("Dune (Imaginary place)", "New York Times reviewed"). */
    private fun cleanSubjects(raw: List<String>): List<String> = raw
        .filter { '(' !in it && ':' !in it && !it.contains("reviewed", true) && !it.contains("award", true) && it.length <= 30 }
        .map { it.trim().replaceFirstChar { c -> c.uppercase() } }
        .distinctBy { it.lowercase() }
        .take(4)

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonElement)
        ?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
    private fun JsonObject.strList(key: String): List<String> = (this[key] as? JsonArray)
        ?.mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() } ?: emptyList()
}
