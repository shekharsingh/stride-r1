package app.readshelf.data.sync

import android.util.Base64
import app.readshelf.data.LibraryRepository
import app.readshelf.data.SettingsStore
import app.readshelf.data.db.AppDatabase
import app.readshelf.data.remote.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Two-way sync of the reading log with a JSON file in the user's GitHub repo,
 * the same file the Rabbit R1 agent writes to.
 */
class GitHubSync(
    private val db: AppDatabase,
    private val repo: LibraryRepository,
    private val settings: SettingsStore,
) {
    suspend fun sync(): Result<String> = withContext(Dispatchers.IO) {
        val s = settings.current()
        if (!s.configured) return@withContext Result.failure(IllegalStateException("Sync isn't set up yet"))
        val res = runCatching {
            var attempt = 0
            var summary: String
            while (true) {
                val (remoteDoc, sha) = fetch(s.repo, s.path, s.branch, s.token)
                val merge = SyncMerge.merge(db.items().all(), db.sessions().all(), remoteDoc, System.currentTimeMillis(), db.tombstones().all())
                merge.newItems.forEach { db.items().upsert(it) }
                merge.updatedItems.forEach { db.items().upsert(it) }
                merge.sessionsToUpsert.forEach { db.sessions().upsert(it) }
                merge.deletedSessionIds.forEach { id -> db.sessions().get(id)?.let { db.sessions().delete(it) } }
                merge.deletedItemIds.forEach { id -> db.items().get(id)?.let { db.items().delete(it) } }
                val code = put(s.repo, s.path, s.branch, s.token, merge.outgoing, sha)
                summary = "${merge.newItems.size} new, ${merge.updatedItems.size} updated items, ${merge.sessionsToUpsert.size} sessions"
                // Fill covers and details for titles the R1 spoke.
                merge.newItems.forEach { runCatching { repo.enrich(it) } }
                if (code in 200..299) break
                if ((code == 409 || code == 422) && ++attempt < 3) continue
                error("GitHub rejected the update (HTTP $code)")
            }
            summary
        }
        settings.recordSync(res.fold({ "OK: $it" }, { "Failed: ${it.message}" }))
        res
    }

    private fun url(repo: String, path: String) = "https://api.github.com/repos/$repo/contents/$path"

    private fun fetch(repoName: String, path: String, branch: String, token: String): Pair<SyncDoc, String?> {
        val req = Request.Builder().url(url(repoName, path) + "?ref=$branch")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json").build()
        Http.client.newCall(req).execute().use { r ->
            if (r.code == 404) return SyncDoc() to null
            if (!r.isSuccessful) error("Couldn't read the reading log (HTTP ${r.code})")
            val o = Http.json.parseToJsonElement(r.body!!.string()).jsonObject
            val sha = o["sha"]?.jsonPrimitive?.contentOrNull
            val content = o["content"]?.jsonPrimitive?.contentOrNull.orEmpty().replace("\n", "")
            val text = String(Base64.decode(content, Base64.DEFAULT))
            val doc = if (text.isBlank()) SyncDoc() else Http.json.decodeFromString(SyncDoc.serializer(), text)
            return doc to sha
        }
    }

    private fun put(repoName: String, path: String, branch: String, token: String, doc: SyncDoc, sha: String?): Int {
        val text = Http.json.encodeToString(SyncDoc.serializer(), doc)
        val body: JsonObject = buildJsonObject {
            put("message", "ReadShelf sync from Android")
            put("branch", branch)
            put("content", Base64.encodeToString(text.toByteArray(), Base64.NO_WRAP))
            if (sha != null) put("sha", sha)
        }
        val req = Request.Builder().url(url(repoName, path))
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .put(body.toString().toRequestBody("application/json".toMediaType())).build()
        return Http.client.newCall(req).execute().use { it.code }
    }
}
