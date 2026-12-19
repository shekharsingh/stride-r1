package app.readshelf

import android.content.Context
import app.readshelf.data.LibraryRepository
import app.readshelf.data.SettingsStore
import app.readshelf.data.db.AppDatabase
import app.readshelf.data.sync.GitHubSync

class ServiceLocator private constructor(context: Context) {
    val db = AppDatabase.get(context)
    val repo = LibraryRepository(db)
    val settings = SettingsStore(context)
    val sync = GitHubSync(db, repo, settings)
    val aiNotion = app.readshelf.data.ai.AiNotion(db, app.readshelf.data.ai.AiSettingsStore(context))
    val importer = app.readshelf.data.external.ImportService(context, db, repo)

    companion object {
        @Volatile private var instance: ServiceLocator? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: ServiceLocator(context.applicationContext).also { instance = it }
        }
    }
}
