package app.readshelf.data.ai

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.aiStore by preferencesDataStore("ai")

enum class AiProvider(val label: String) { CLAUDE("Claude"), OPENAI("ChatGPT (OpenAI)") }

/** Claude models offered in Settings. The first is the default. */
val CLAUDE_MODELS = listOf(
    "claude-opus-5-5" to "Claude Opus 5.5 (best)",
    "claude-sonnet-5-5" to "Claude Sonnet 5.5 (faster, cheaper)",
    "claude-haiku-5-5" to "Claude Haiku 5.5 (fastest, cheapest)",
)

data class AiSettings(
    val provider: AiProvider = AiProvider.CLAUDE,
    val anthropicKey: String = "",
    val claudeModel: String = CLAUDE_MODELS.first().first,
    val openaiKey: String = "",
    val openaiModel: String = "gpt-5-mini",
    /** Notion internal integration secret (starts with ntn_ or secret_). */
    val notionToken: String = "",
    /** Link to the Notion page the user shared with the integration. ReadShelf lives under it. */
    val notionParentUrl: String = "",
    /** Filled in by the app: the ReadShelf page and its Books database. */
    val notionRootId: String = "",
    val notionDbId: String = "",
    val notionRootUrl: String = "",
    val lastNotionSyncAt: Long = 0,
    val lastNotionResult: String = "",
) {
    val aiConfigured get() = when (provider) {
        AiProvider.CLAUDE -> anthropicKey.isNotBlank()
        AiProvider.OPENAI -> openaiKey.isNotBlank()
    }
    val notionConfigured get() = notionToken.isNotBlank() && (notionParentUrl.isNotBlank() || notionRootId.isNotBlank())
}

class AiSettingsStore(private val context: Context) {
    private object K {
        val provider = stringPreferencesKey("provider")
        val anthropicKey = stringPreferencesKey("anthropic_key")
        val claudeModel = stringPreferencesKey("claude_model")
        val openaiKey = stringPreferencesKey("openai_key")
        val openaiModel = stringPreferencesKey("openai_model")
        val notionToken = stringPreferencesKey("notion_token")
        val notionParent = stringPreferencesKey("notion_parent")
        val notionRoot = stringPreferencesKey("notion_root")
        val notionDb = stringPreferencesKey("notion_db")
        val notionRootUrl = stringPreferencesKey("notion_root_url")
        val lastAt = longPreferencesKey("notion_last_at")
        val lastResult = stringPreferencesKey("notion_last_result")
    }

    val flow: Flow<AiSettings> = context.aiStore.data.map { p ->
        val d = AiSettings()
        AiSettings(
            provider = AiProvider.entries.firstOrNull { it.name == p[K.provider] } ?: d.provider,
            anthropicKey = p[K.anthropicKey] ?: "",
            claudeModel = p[K.claudeModel] ?: d.claudeModel,
            openaiKey = p[K.openaiKey] ?: "",
            openaiModel = p[K.openaiModel] ?: d.openaiModel,
            notionToken = p[K.notionToken] ?: "",
            notionParentUrl = p[K.notionParent] ?: "",
            notionRootId = p[K.notionRoot] ?: "",
            notionDbId = p[K.notionDb] ?: "",
            notionRootUrl = p[K.notionRootUrl] ?: "",
            lastNotionSyncAt = p[K.lastAt] ?: 0,
            lastNotionResult = p[K.lastResult] ?: "",
        )
    }

    suspend fun current() = flow.first()

    suspend fun save(s: AiSettings) = context.aiStore.edit { p ->
        p[K.provider] = s.provider.name
        p[K.anthropicKey] = s.anthropicKey.trim()
        p[K.claudeModel] = s.claudeModel
        p[K.openaiKey] = s.openaiKey.trim()
        p[K.openaiModel] = s.openaiModel.trim().ifEmpty { "gpt-5-mini" }
        p[K.notionToken] = s.notionToken.trim()
        // A new parent page means a new ReadShelf folder.
        val old = p[K.notionParent] ?: ""
        p[K.notionParent] = s.notionParentUrl.trim()
        if (old != s.notionParentUrl.trim()) { p.remove(K.notionRoot); p.remove(K.notionDb); p.remove(K.notionRootUrl) }
    }

    suspend fun saveNotionTarget(rootId: String, dbId: String, rootUrl: String) = context.aiStore.edit { p ->
        p[K.notionRoot] = rootId; p[K.notionDb] = dbId; p[K.notionRootUrl] = rootUrl
    }

    suspend fun recordNotion(result: String) = context.aiStore.edit { p ->
        p[K.lastAt] = System.currentTimeMillis(); p[K.lastResult] = result
    }
}
