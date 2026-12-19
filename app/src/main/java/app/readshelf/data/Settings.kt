package app.readshelf.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.readshelf.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore("settings")

data class SyncSettings(
    /** "owner/repo" holding the shared reading log. */
    val repo: String = "shekharsingh/reading-data",
    val path: String = "sync/reading-log.json",
    val branch: String = "main",
    /** Fine-grained GitHub token with Contents read/write on [repo] (and the update repo). */
    val token: String = "",
    val updateRepo: String = BuildConfig.UPDATE_REPO,
    /** Optional Google Books API key; makes ISBN and cover lookups much more reliable. */
    val googleBooksKey: String = "",
    val lastSyncAt: Long = 0,
    val lastSyncResult: String = "",
) {
    val configured get() = repo.contains('/') && token.isNotBlank()
}

class SettingsStore(private val context: Context) {
    private object K {
        val repo = stringPreferencesKey("sync_repo")
        val path = stringPreferencesKey("sync_path")
        val branch = stringPreferencesKey("sync_branch")
        val token = stringPreferencesKey("token")
        val updateRepo = stringPreferencesKey("update_repo")
        val googleKey = stringPreferencesKey("google_books_key")
        val lastSyncAt = longPreferencesKey("last_sync_at")
        val lastSyncResult = stringPreferencesKey("last_sync_result")
    }

    val flow: Flow<SyncSettings> = context.store.data.map { p ->
        val d = SyncSettings()
        SyncSettings(
            repo = p[K.repo] ?: d.repo,
            path = p[K.path] ?: d.path,
            branch = p[K.branch] ?: d.branch,
            token = p[K.token] ?: d.token,
            updateRepo = p[K.updateRepo] ?: d.updateRepo,
            googleBooksKey = p[K.googleKey] ?: "",
            lastSyncAt = p[K.lastSyncAt] ?: 0,
            lastSyncResult = p[K.lastSyncResult] ?: "",
        )
    }

    suspend fun current() = flow.first()

    suspend fun save(s: SyncSettings) = context.store.edit { p ->
        p[K.repo] = s.repo.trim()
        p[K.path] = s.path.trim().ifEmpty { "sync/reading-log.json" }
        p[K.branch] = s.branch.trim().ifEmpty { "main" }
        p[K.token] = s.token.trim()
        p[K.updateRepo] = s.updateRepo.trim()
        p[K.googleKey] = s.googleBooksKey.trim()
    }

    suspend fun recordSync(result: String) = context.store.edit { p ->
        p[K.lastSyncAt] = System.currentTimeMillis()
        p[K.lastSyncResult] = result
    }
}
