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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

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

    /**
     * Optional Google Books API key. Without one, Google's shared anonymous quota is often used up,
     * so every lookup also asks Open Library.
     */
    @Volatile var googleApiKey: String? = null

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

    /**
     * Looks a barcode/typed ISBN up in several places and merges what they know into one result.
     * If none of them has a cover, searches covers by title and author.
     */
    suspend fun byIsbn(raw: String): List<MetadataCandidate> = coroutineScope {
        val i13 = Isbn.extract(raw) ?: Isbn.clean(raw)
        val i10 = Isbn.to10(i13)
        val g = async { googleBooks("isbn:$i13").ifEmpty { if (i10 != null) googleBooks("isbn:$i10") else emptyList() } }
        val ol = async { openLibraryByIsbn(listOfNotNull(i13, i10)) }
        val ols = async { openLibrary("isbn=$i13") }
        val found = g.await() + ol.await() + ols.await()
        if (found.isEmpty()) return@coroutineScope emptyList()
        // Merge: first non-empty value for each field wins, in source order.
        fun <T> first(f: (MetadataCandidate) -> T?) = found.firstNotNullOfOrNull(f)
        var merged = MetadataCandidate(
            title = found.first().title,
            subtitle = first { it.subtitle },
            authors = found.firstOrNull { it.authors.isNotEmpty() }?.authors ?: emptyList(),
            publisher = first { it.publisher },
            publishedDate = first { it.publishedDate },
            description = first { it.description },
            genres = found.flatMap { it.genres }.distinctBy { it.lowercase() }.take(5),
            isbn10 = i10 ?: first { it.isbn10 },
            isbn13 = i13.takeIf { it.length == 13 } ?: first { it.isbn13 },
            pageCount = first { it.pageCount },
            coverUrl = found.mapNotNull { it.coverUrl }.firstOrNull { coverExists(it) },
            language = first { it.language },
            source = found.map { it.source }.distinct().joinToString(" + "),
        )
        if (merged.coverUrl == null) {
            val olCover = "https://covers.openlibrary.org/b/isbn/$i13-L.jpg?default=false"
            merged = merged.copy(coverUrl = if (coverExists(olCover)) olCover
                else findCover(merged.title, merged.authors.firstOrNull(), ItemKind.BOOK))
        }
        listOf(merged) + found.drop(1).filter { it.title.lowercase() != merged.title.lowercase() }
    }

    /** Finds a cover by title (and author) when the ISBN record has none. */
    suspend fun findCover(title: String, author: String?, kind: ItemKind): String? = coroutineScope {
        if (title.isBlank()) return@coroutineScope null
        if (kind == ItemKind.GAME) return@coroutineScope (wikipedia(title, " (video game)") + wikipedia(title)).firstNotNullOfOrNull { it.coverUrl }
        val a = author?.takeIf { it.isNotBlank() }
        val g = async { googleBooks("intitle:$title" + (a?.let { " inauthor:$it" } ?: "")) }
        val o = async { openLibrary("title=${enc(title)}" + (a?.let { "&author=${enc(it)}" } ?: "")) }
        val all = (g.await() + o.await()).filter { it.coverUrl != null }
        val t = title.lowercase()
        all.sortedByDescending { (if (it.title.lowercase() == t) 2 else 0) + (if (a != null && it.authors.any { x -> x.contains(a, true) }) 1 else 0) }
            .mapNotNull { it.coverUrl }.firstOrNull { coverExists(it) }
    }

    /** True if the URL serves a real image (not Open Library's 1x1 placeholder or a 404). */
    suspend fun coverExists(url: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url).header("User-Agent", "ReadShelf-Android").build()
            Http.client.newCall(req).execute().use { r ->
                val len = r.body?.contentLength() ?: -1
                r.isSuccessful && (r.header("Content-Type")?.startsWith("image") != false) && (len < 0 || len > 1000)
            }
        }.getOrDefault(false)
    }

    private suspend fun openLibraryByIsbn(isbns: List<String>): List<MetadataCandidate> {
        val keys = isbns.joinToString(",") { "ISBN:$it" }
        val body = Http.getString("https://openlibrary.org/api/books?bibkeys=$keys&format=json&jscmd=data") ?: return emptyList()
        val root = runCatching { Http.json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        return root.values.mapNotNull { el ->
            val d = el as? JsonObject ?: return@mapNotNull null
            val ids = d["identifiers"] as? JsonObject
            val cover = (d["cover"] as? JsonObject)?.let { it.str("large") ?: it.str("medium") }
            MetadataCandidate(
                title = d.str("title") ?: return@mapNotNull null,
                subtitle = d.str("subtitle"),
                authors = (d["authors"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.str("name") } ?: emptyList(),
                publisher = (d["publishers"] as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonObject)?.str("name") },
                publishedDate = d.str("publish_date"),
                genres = cleanSubjects((d["subjects"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.str("name") } ?: emptyList()),
                isbn10 = ids?.strList("isbn_10")?.firstOrNull(),
                isbn13 = ids?.strList("isbn_13")?.firstOrNull(),
                pageCount = d["number_of_pages"]?.jsonPrimitive?.intOrNull,
                coverUrl = cover?.replace("http://", "https://"),
                source = "Open Library",
            )
        }
    }

    /** Recommendations from the internet for a genre the user reads a lot. */
    suspend fun discover(genre: String, exclude: Set<String>): List<MetadataCandidate> =
        googleBooks("subject:\"$genre\"", orderBy = "relevance", max = 20)
            .filter { it.title.lowercase() !in exclude && it.coverUrl != null }

    private suspend fun googleBooks(
        q: String, printType: String = "books", orderBy: String = "relevance", max: Int = 10,
    ): List<MetadataCandidate> {
        val url = "https://www.googleapis.com/books/v1/volumes?q=${enc(q)}&printType=$printType&orderBy=$orderBy&maxResults=$max" +
            (googleApiKey?.takeIf { it.isNotBlank() }?.let { "&key=${enc(it)}" } ?: "")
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
