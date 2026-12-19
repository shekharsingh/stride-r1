package app.readshelf.data.ai

import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.Quote
import app.readshelf.data.remote.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.ZoneId

/**
 * Keeps a "ReadShelf" page with a "Books" database in the user's Notion up to date, through the Notion API
 * and an internal integration secret the user creates at notion.so/profile/integrations.
 */
class NotionService(private val token: String) {
    private val base = "https://api.notion.com/v1"
    private val json = "application/json".toMediaType()

    class NotionException(val code: Int, msg: String) : Exception(msg)

    private suspend fun call(method: String, path: String, body: JsonObject? = null): JsonObject = withContext(Dispatchers.IO) {
        repeat(5) { attempt ->
            val rb = Request.Builder().url(base + path)
                .header("Authorization", "Bearer $token")
                .header("Notion-Version", "2022-06-28")
            when (method) {
                "GET" -> rb.get()
                "DELETE" -> rb.delete()
                else -> rb.method(method, (body ?: JsonObject(emptyMap())).toString().toRequestBody(json))
            }
            Http.client.newCall(rb.build()).execute().use { r ->
                val txt = r.body?.string().orEmpty()
                if (r.code == 429 || r.code >= 500) {
                    val wait = r.header("Retry-After")?.toLongOrNull() ?: (attempt + 1L)
                    delay(wait * 1000)
                    return@repeat
                }
                if (!r.isSuccessful) {
                    val m = runCatching { Json.parseToJsonElement(txt).jsonObject["message"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                    throw NotionException(r.code, "Notion ${r.code}: ${m ?: txt.take(200)}")
                }
                delay(340) // stay under Notion's ~3 requests a second
                return@withContext Json.parseToJsonElement(txt).jsonObject
            }
        }
        throw NotionException(429, "Notion is busy. Try again in a minute.")
    }

    data class Target(val rootId: String, val dbId: String, val rootUrl: String)

    /** Finds or creates ReadShelf (page) > Books (database) under the page the user linked. */
    suspend fun ensureTarget(s: AiSettings): Target {
        if (s.notionDbId.isNotBlank() && s.notionRootId.isNotBlank()) {
            val ok = runCatching { call("GET", "/databases/${s.notionDbId}") }.isSuccess
            if (ok) return Target(s.notionRootId, s.notionDbId, s.notionRootUrl)
        }
        val linked = pageId(s.notionParentUrl) ?: error("That doesn't look like a Notion page link.")
        val linkedPage = try { call("GET", "/pages/$linked") } catch (e: NotionException) {
            if (e.code == 404) error("ReadShelf can't see that page. In Notion, open it, then ••• > Connections > add your integration.") else throw e
        }
        val root: JsonObject = if (titleOf(linkedPage).equals("ReadShelf", true)) linkedPage
            else children(linked).firstOrNull { it["type"]?.jsonPrimitive?.content == "child_page" &&
                it["child_page"]?.jsonObject?.get("title")?.jsonPrimitive?.content.equals("ReadShelf", true) }
                ?.let { call("GET", "/pages/${it.str("id")}") }
            ?: call("POST", "/pages", buildJsonObject {
                put("parent", buildJsonObject { put("page_id", linked) })
                put("icon", emoji("📚"))
                put("properties", buildJsonObject { put("title", titleProp("ReadShelf")) })
                put("children", buildJsonArray {
                    add(paragraph("Your ReadShelf library, kept up to date by the ReadShelf app: every book with its AI summary and key learnings."))
                })
            })
        val rootId = root.str("id")
        val db = children(rootId).firstOrNull { it["type"]?.jsonPrimitive?.content == "child_database" &&
            it["child_database"]?.jsonObject?.get("title")?.jsonPrimitive?.content.equals("Books", true) }?.str("id")
            ?: call("POST", "/databases", buildJsonObject {
                put("parent", buildJsonObject { put("type", "page_id"); put("page_id", rootId) })
                put("icon", emoji("📖"))
                put("title", buildJsonArray { add(text("Books")) })
                put("properties", schema())
            }).str("id")
        return Target(rootId, db, root["url"]?.jsonPrimitive?.contentOrNull ?: "")
    }

    /** Creates or updates one book. Returns its Notion page id. [withContent] rewrites the page body. */
    suspend fun upsert(t: Target, item: LibraryItem, quotes: List<Quote>, progress: Double?, withContent: Boolean): String {
        val props = properties(item, progress)
        val existing = item.notionPageId?.let { id ->
            try { call("PATCH", "/pages/$id", buildJsonObject { put("properties", props); cover(item)?.let { put("cover", it) } }); id }
            catch (e: NotionException) { if (e.code == 404 || e.code == 400) null else throw e }
        }
        if (existing == null) {
            return call("POST", "/pages", buildJsonObject {
                put("parent", buildJsonObject { put("database_id", t.dbId) })
                put("icon", emoji(when (item.kind.name) { "GAME" -> "🎮"; "MAGAZINE" -> "📰"; else -> "📕" }))
                cover(item)?.let { put("cover", it) }
                put("properties", props)
                put("children", JsonArray(body(item, quotes)))
            }).str("id")
        }
        if (withContent) {
            children(existing).forEach { runCatching { call("DELETE", "/blocks/${it.str("id")}") } }
            body(item, quotes).chunked(90).forEach { part -> call("PATCH", "/blocks/$existing/children", buildJsonObject { put("children", JsonArray(part)) }) }
        }
        return existing
    }

    private suspend fun children(id: String): List<JsonObject> {
        val out = mutableListOf<JsonObject>(); var cursor: String? = null
        do {
            val r = call("GET", "/blocks/$id/children?page_size=100" + (cursor?.let { "&start_cursor=$it" } ?: ""))
            out += r["results"]!!.jsonArray.map { it.jsonObject }
            cursor = r["next_cursor"]?.jsonPrimitive?.contentOrNull
        } while (r["has_more"]?.jsonPrimitive?.content == "true" && cursor != null)
        return out
    }

    companion object {
        /** The 32-hex-digit id at the end of a Notion link, as a dashed UUID. */
        fun pageId(link: String): String? {
            val hex = Regex("[0-9a-fA-F]{32,}").findAll(link.substringBefore('?').replace("-", "")).lastOrNull()?.value?.takeLast(32) ?: return null
            return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}".lowercase()
        }

        private fun JsonObject.str(k: String) = this[k]!!.jsonPrimitive.content
        private fun titleOf(page: JsonObject): String = page["properties"]?.jsonObject?.values
            ?.firstOrNull { it.jsonObject["type"]?.jsonPrimitive?.content == "title" }
            ?.jsonObject?.get("title")?.jsonArray?.joinToString("") { it.jsonObject["plain_text"]?.jsonPrimitive?.content ?: "" } ?: ""

        private fun emoji(e: String) = buildJsonObject { put("type", "emoji"); put("emoji", e) }
        private fun text(s: String) = buildJsonObject { put("type", "text"); put("text", buildJsonObject { put("content", s) }) }
        private fun rich(s: String?): JsonArray = buildJsonArray { s.orEmpty().chunked(1900).take(50).forEach { add(text(it)) } }
        private fun titleProp(s: String) = buildJsonObject { put("title", rich(s)) }
        private fun block(type: String, s: String) = buildJsonObject { put("object", "block"); put("type", type); put(type, buildJsonObject { put("rich_text", rich(s)) }) }
        fun paragraph(s: String) = block("paragraph", s)
        private fun heading(s: String) = block("heading_2", s)
        private fun date(ms: Long?): JsonElement = if (ms == null) buildJsonObject { put("date", kotlinx.serialization.json.JsonNull) }
            else buildJsonObject { put("date", buildJsonObject { put("start", Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toString()) }) }
        private fun opt(name: String) = name.replace(",", " ").trim().take(100)
        private fun select(v: String?) = buildJsonObject { put("select", if (v.isNullOrBlank()) kotlinx.serialization.json.JsonNull else buildJsonObject { put("name", opt(v)) }) }
        private fun multi(v: List<String>) = buildJsonObject { put("multi_select", buildJsonArray { v.map(::opt).filter { it.isNotEmpty() }.distinct().take(20).forEach { add(buildJsonObject { put("name", it) }) } }) }
        private fun richProp(v: String?) = buildJsonObject { put("rich_text", rich(v)) }
        private fun num(v: Number?) = buildJsonObject { put("number", v?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull) }

        private fun cover(i: LibraryItem) = i.coverUrl?.takeIf { it.startsWith("https://") }?.let { u ->
            buildJsonObject { put("type", "external"); put("external", buildJsonObject { put("url", u) }) }
        }

        /** The Books database columns. The R1 thread's Notion page uses the same names. */
        fun schema() = buildJsonObject {
            put("Name", buildJsonObject { put("title", JsonObject(emptyMap())) })
            listOf("Author", "Publisher", "Year", "ISBN", "AI summary", "ReadShelf ID").forEach { put(it, buildJsonObject { put("rich_text", JsonObject(emptyMap())) }) }
            listOf("Status", "Kind", "Format", "Ownership").forEach { put(it, buildJsonObject { put("select", JsonObject(emptyMap())) }) }
            listOf("Genres", "Tags").forEach { put(it, buildJsonObject { put("multi_select", JsonObject(emptyMap())) }) }
            put("Pages", buildJsonObject { put("number", JsonObject(emptyMap())) })
            put("Rating", buildJsonObject { put("number", JsonObject(emptyMap())) })
            put("Progress", buildJsonObject { put("number", buildJsonObject { put("format", "percent") }) })
            put("Cover", buildJsonObject { put("url", JsonObject(emptyMap())) })
            listOf("Added", "Finished").forEach { put(it, buildJsonObject { put("date", JsonObject(emptyMap())) }) }
        }

        fun properties(i: LibraryItem, progress: Double?) = buildJsonObject {
            put("Name", titleProp(i.title))
            put("Author", richProp(i.authors))
            put("Publisher", richProp(i.publisher))
            put("Year", richProp(i.publishedDate))
            put("ISBN", richProp(i.isbn13 ?: i.isbn10))
            put("AI summary", richProp(i.aiSummary?.take(1900)))
            put("ReadShelf ID", richProp(i.id))
            put("Status", select(i.status.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }))
            put("Kind", select(i.kind.name.lowercase().replaceFirstChar { it.uppercase() }))
            put("Format", select(i.format.name.lowercase().replaceFirstChar { it.uppercase() }))
            put("Ownership", select(i.ownership.name.lowercase().replaceFirstChar { it.uppercase() }))
            put("Genres", multi(i.genreList))
            put("Tags", multi(i.tagList))
            put("Pages", num(i.pageCount))
            put("Rating", num(i.rating?.let { it / 2.0 }))
            put("Progress", num(progress?.let { it / 100.0 }))
            put("Cover", buildJsonObject { put("url", i.coverUrl?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull) })
            put("Added", date(i.addedAt))
            put("Finished", date(i.finishedAt))
        }

        fun body(i: LibraryItem, quotes: List<Quote>): List<JsonObject> = buildList {
            if (!i.aiSummary.isNullOrBlank()) { add(heading("AI summary")); i.aiSummary.split("\n\n").forEach { add(paragraph(it)) } }
            if (i.learningList.isNotEmpty()) { add(heading("Key learnings")); i.learningList.forEach { add(block("bulleted_list_item", it)) } }
            if (!i.description.isNullOrBlank()) { add(heading("About the book")); add(paragraph(i.description)) }
            if (!i.review.isNullOrBlank()) { add(heading("My review")); add(paragraph(i.review)) }
            val mine = quotes.filter { it.itemId == i.id }
            if (mine.isNotEmpty()) { add(heading("Quotes and notes")); mine.forEach { q -> add(block(if (q.type == "quote") "quote" else "paragraph", q.text + (q.page?.let { " (p. $it)" } ?: ""))) } }
            if (!i.notes.isNullOrBlank()) { add(heading("Notes")); add(paragraph(i.notes)) }
            if (isEmpty()) add(paragraph("No summary yet. Generate one in the ReadShelf app."))
        }
    }
}
