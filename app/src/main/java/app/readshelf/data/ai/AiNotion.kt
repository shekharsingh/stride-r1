package app.readshelf.data.ai

import app.readshelf.data.db.AppDatabase
import app.readshelf.domain.Analytics

/** Runs AI summaries and Notion syncs against the local library. */
class AiNotion(private val db: AppDatabase, val store: AiSettingsStore) {

    suspend fun summarise(id: String): Result<Unit> = runCatching {
        val s = store.current()
        val item = db.items().get(id) ?: error("Item not found")
        val r = AiService.generate(item, s)
        val now = System.currentTimeMillis()
        db.items().upsert(item.copy(aiSummary = r.summary, aiLearnings = r.learnings.joinToString("\n"),
            aiUpdatedAt = now, updatedAt = now))
    }

    /** Summarises every item that has none yet (or all of them). Stops at the first error after 3 in a row. */
    suspend fun summariseAll(onlyMissing: Boolean, progress: (Int, Int, String) -> Unit): String {
        val todo = db.items().all().filter { !onlyMissing || it.aiSummary.isNullOrBlank() }.sortedBy { it.title.lowercase() }
        var done = 0; var failed = 0; var streak = 0; var last = ""
        todo.forEachIndexed { i, item ->
            progress(i + 1, todo.size, item.title)
            summarise(item.id).onSuccess { done++; streak = 0 }.onFailure { failed++; streak++; last = it.message ?: "error" }
            if (streak >= 3) return "Stopped after 3 errors in a row: $last. $done summaries written."
        }
        return if (todo.isEmpty()) "Every item already has a summary." else "Wrote $done summaries" + (if (failed > 0) ", $failed failed ($last)" else "") + "."
    }

    /** Creates the ReadShelf page and Books database if needed, then pushes new and changed items. */
    suspend fun syncNotion(all: Boolean = false, progress: (Int, Int) -> Unit = { _, _ -> }): String {
        val s = store.current()
        require(s.notionToken.isNotBlank()) { "Add your Notion integration secret first." }
        val notion = NotionService(s.notionToken)
        val t = notion.ensureTarget(s)
        store.saveNotionTarget(t.rootId, t.dbId, t.rootUrl)
        val items = db.items().all()
        val quotes = db.quotes().all()
        val sessions = db.sessions().all()
        val since = if (all) 0L else s.lastNotionSyncAt
        val todo = items.filter { it.notionPageId == null || maxOf(it.updatedAt, it.aiUpdatedAt ?: 0) > since }
        var n = 0
        todo.forEachIndexed { i, item ->
            progress(i + 1, todo.size)
            val pct = Analytics.itemStats(item, sessions).progressPercent
            val content = all || item.notionPageId == null || (item.aiUpdatedAt ?: 0) > since || item.updatedAt > since
            val id = notion.upsert(t, item, quotes, pct, content)
            if (id != item.notionPageId) db.items().upsert(item.copy(notionPageId = id))
            n++
        }
        val msg = if (n == 0) "Notion is up to date." else "Sent $n items to Notion."
        store.recordNotion(msg)
        return msg
    }
}
