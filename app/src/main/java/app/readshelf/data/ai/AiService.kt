package app.readshelf.data.ai

import app.readshelf.data.db.LibraryItem
import app.readshelf.data.remote.Http
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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
import java.util.concurrent.TimeUnit

data class AiResult(val summary: String, val learnings: List<String>, val themes: List<String> = emptyList())

/** Writes a summary and key learnings for a book with Claude or ChatGPT, using the user's own API key. */
object AiService {
    const val SYSTEM = "You are a well-read librarian helping someone understand the books on their shelf. " +
        "For the book described, reply with only a JSON object with these keys: " +
        "\"summary\" (a 120 to 180 word plain-English summary of what the book is about and why it matters), " +
        "\"learnings\" (an array of 5 to 7 key learnings or takeaways, each one sentence; for fiction, the themes and lessons), " +
        "\"themes\" (an array of 3 to 5 one- or two-word themes). " +
        "If you don't recognise the book, say so in the summary and base everything only on the details given. Don't invent facts."

    fun prompt(i: LibraryItem): String = buildString {
        append("Title: ").append(i.title).append('\n')
        i.subtitle?.let { append("Subtitle: ").append(it).append('\n') }
        i.authors?.let { append("Author: ").append(it).append('\n') }
        i.publisher?.let { append("Publisher: ").append(it).append('\n') }
        i.publishedDate?.let { append("Published: ").append(it).append('\n') }
        i.genres?.let { append("Genres: ").append(it).append('\n') }
        i.pageCount?.let { append("Pages: ").append(it).append('\n') }
        i.isbn13?.let { append("ISBN: ").append(it).append('\n') }
        append("Kind: ").append(i.kind.name.lowercase()).append('\n')
        i.description?.let { append("Publisher description: ").append(it.take(3000)).append('\n') }
    }

    /** Pulls the JSON object out of a reply, even if the model wrapped it in text or a code fence. */
    fun parse(text: String): AiResult {
        val start = text.indexOf('{'); val end = text.lastIndexOf('}')
        require(start >= 0 && end > start) { "The AI reply had no JSON in it." }
        val o = Json.parseToJsonElement(text.substring(start, end + 1)).jsonObject
        fun list(k: String) = (o[k] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val summary = o["summary"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        require(summary.isNotEmpty()) { "The AI reply had no summary." }
        return AiResult(summary, list("learnings"), list("themes"))
    }

    suspend fun generate(item: LibraryItem, s: AiSettings): AiResult = withContext(Dispatchers.IO) {
        when (s.provider) {
            AiProvider.CLAUDE -> claude(item, s)
            AiProvider.OPENAI -> openAi(item, s)
        }
    }

    private fun claude(item: LibraryItem, s: AiSettings): AiResult {
        require(s.anthropicKey.isNotBlank()) { "Add your Anthropic API key in Settings > AI first." }
        val client = AnthropicOkHttpClient.builder().apiKey(s.anthropicKey).build()
        try {
            val b = MessageCreateParams.builder()
                .model(s.claudeModel)
                .maxTokens(8000L)
                .system(SYSTEM)
                .addUserMessage(prompt(item))
            // If a safety check declines the request, let the server retry on a suitable model.
            if (!s.claudeModel.contains("haiku")) {
                b.putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
                b.putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
            }
            val msg = client.messages().create(b.build())
            if (msg.stopReason().map { it.toString() }.orElse("") == "refusal") error("Claude declined to summarise this book.")
            val text = msg.content().mapNotNull { block -> block.text().map { it.text() }.orElse(null) }.joinToString("")
            return parse(text)
        } finally {
            client.close()
        }
    }

    private val openAiHttp by lazy { Http.client.newBuilder().readTimeout(120, TimeUnit.SECONDS).build() }

    private fun openAi(item: LibraryItem, s: AiSettings): AiResult {
        require(s.openaiKey.isNotBlank()) { "Add your OpenAI API key in Settings > AI first." }
        val body = buildJsonObject {
            put("model", s.openaiModel)
            put("response_format", buildJsonObject { put("type", "json_object") })
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", SYSTEM) })
                add(buildJsonObject { put("role", "user"); put("content", prompt(item)) })
            })
        }
        val req = Request.Builder().url("https://api.openai.com/v1/chat/completions")
            .header("Authorization", "Bearer ${s.openaiKey}")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        openAiHttp.newCall(req).execute().use { r ->
            val txt = r.body?.string().orEmpty()
            if (!r.isSuccessful) error("OpenAI error ${r.code}: ${txt.take(200)}")
            val content = Json.parseToJsonElement(txt).jsonObject["choices"]!!.jsonArray[0]
                .jsonObject["message"]!!.jsonObject["content"]!!.jsonPrimitive.content
            return parse(content)
        }
    }
}
