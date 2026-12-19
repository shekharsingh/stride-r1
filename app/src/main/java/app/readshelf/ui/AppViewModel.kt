package app.readshelf.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.readshelf.ServiceLocator
import app.readshelf.data.SyncSettings
import app.readshelf.data.applyCandidate
import app.readshelf.data.db.ItemFormat
import app.readshelf.data.external.ImportKind
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.Ownership
import app.readshelf.data.db.ReadStatus
import app.readshelf.data.db.ReadingSession
import app.readshelf.data.remote.MetadataCandidate
import app.readshelf.data.remote.MetadataService
import app.readshelf.domain.Analytics
import app.readshelf.update.AppUpdater
import app.readshelf.ui.theme.Appearance
import app.readshelf.ui.theme.AppearanceStore
import app.readshelf.update.UpdateInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class SortBy(val label: String) {
    RECENTLY_ADDED("Recently added"),
    RECENTLY_READ("Recently read"),
    MOST_READ("Most read (time)"),
    MOST_OFTEN("Read most often"),
    MOST_VIEWED("Most viewed"),
    NEVER_TOUCHED("Never touched"),
    NEARLY_DONE("Nearly finished"),
    SERIES("Series order"),
    RATING("Highest rated"),
    TITLE("Title A–Z"),
    AUTHOR("Author A–Z"),
}

data class LibraryFilter(
    val query: String = "",
    val kinds: Set<ItemKind> = emptySet(),
    val format: ItemFormat? = null,
    val ownership: Ownership? = null,
    val status: ReadStatus? = null,
    val genre: String? = null,
    val author: String? = null,
    val tag: String? = null,
    val lentOnly: Boolean = false,
    val sort: SortBy = SortBy.RECENTLY_ADDED,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val sl = ServiceLocator.get(app)
    val repo = sl.repo

    val items: StateFlow<List<LibraryItem>> = repo.items.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val sessions: StateFlow<List<ReadingSession>> = repo.sessions.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val appearanceStore = AppearanceStore(app)
    val appearance = appearanceStore.flow.stateIn(viewModelScope, SharingStarted.Eagerly, Appearance())
    fun setAppearance(a: Appearance) = viewModelScope.launch { appearanceStore.save(a) }
    fun markViewed(id: String) = viewModelScope.launch { repo.markViewed(id) }

    val settings: StateFlow<SyncSettings> = sl.settings.flow.stateIn(viewModelScope, SharingStarted.Eagerly, SyncSettings())

    val overall = combine(items, sessions) { i, s -> Analytics.overall(i, s) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Analytics.overall(emptyList(), emptyList()))
    val itemStats = combine(items, sessions) { i, s -> i.associate { it.id to Analytics.itemStats(it, s) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    val recommendations = combine(items, sessions) { i, s -> Analytics.recommend(i, s) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val filter = MutableStateFlow(LibraryFilter())
    val filtered = combine(items, filter, itemStats) { list, f, stats ->
        val q = f.query.trim().lowercase()
        list.filter { it ->
            (q.isEmpty() || listOfNotNull(it.title, it.authors, it.genres, it.isbn13, it.isbn10, it.publisher)
                .any { s -> s.lowercase().contains(q) }) &&
                (f.kinds.isEmpty() || it.kind in f.kinds) &&
                (f.format == null || it.format == f.format) &&
                (f.ownership == null || it.ownership == f.ownership) &&
                (f.status == null || it.status == f.status) &&
                (f.genre == null || it.genreList.any { g -> g.equals(f.genre, true) }) &&
                (f.author == null || it.authorList.any { a -> a.equals(f.author, true) }) &&
                (f.tag == null || it.tagList.any { t -> t.equals(f.tag, true) }) &&
                (!f.lentOnly || it.lentTo != null)
        }.let { l ->
            when (f.sort) {
                SortBy.RECENTLY_ADDED -> l.sortedByDescending { it.addedAt }
                SortBy.RECENTLY_READ -> l.sortedByDescending { stats[it.id]?.lastReadAt ?: 0 }
                SortBy.MOST_READ -> l.sortedByDescending { stats[it.id]?.totalMinutes ?: 0 }
                SortBy.MOST_OFTEN -> l.sortedByDescending { stats[it.id]?.sessions ?: 0 }
                SortBy.MOST_VIEWED -> l.sortedByDescending { it.viewCount }
                SortBy.NEVER_TOUCHED -> l.sortedWith(compareBy<LibraryItem>(
                    { (stats[it.id]?.sessions ?: 0) + it.viewCount }, { it.addedAt }))
                SortBy.NEARLY_DONE -> l.sortedByDescending {
                    stats[it.id]?.progressPercent?.takeIf { p -> p < 100 && it.status != ReadStatus.FINISHED } ?: -1.0
                }
                SortBy.SERIES -> l.sortedWith(compareBy<LibraryItem>({ it.series?.lowercase() ?: "~" }, { it.seriesNumber ?: 999.0 }, { it.title.lowercase() }))
                SortBy.RATING -> l.sortedByDescending { it.rating ?: 0 }
                SortBy.TITLE -> l.sortedBy { it.title.lowercase() }
                SortBy.AUTHOR -> l.sortedBy { it.authorList.firstOrNull()?.lowercase() ?: "~" }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allGenres = items.map { l -> l.flatMap { it.genreList }.distinct().sorted() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val allTags = items.map { l -> l.flatMap { it.tagList }.distinct().sorted() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val allAuthors = items.map { l -> l.flatMap { it.authorList }.distinct().sorted() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // Online discovery based on the user's top genre.
    val discover = MutableStateFlow<List<MetadataCandidate>>(emptyList())
    fun loadDiscover() = viewModelScope.launch {
        val genre = overall.value.genreMinutes.firstOrNull()?.first
            ?: overall.value.genreCounts.firstOrNull()?.first ?: return@launch
        discover.value = MetadataService.discover(genre, items.value.map { it.title.lowercase() }.toSet()).take(10)
    }

    // Updates
    val update = MutableStateFlow<UpdateInfo?>(null)
    val message = MutableStateFlow<String?>(null)
    fun checkUpdate(manual: Boolean = false) = viewModelScope.launch {
        val s = settings.value.let { if (it.updateRepo.isBlank()) sl.settings.current() else it }
        val info = AppUpdater.check(s.updateRepo, s.token)
        update.value = info
        if (manual) message.value = if (info == null) "You're on the latest version" else "Version ${info.versionName} is available"
    }
    fun installUpdate() = viewModelScope.launch {
        val info = update.value ?: return@launch
        AppUpdater.downloadAndInstall(getApplication(), info, settings.value.token)
            .onFailure { message.value = it.message }
    }

    val importing = MutableStateFlow(false)
    fun import(kind: ImportKind, uri: android.net.Uri) = viewModelScope.launch {
        importing.value = true
        message.value = sl.importer.import(kind, uri).fold({ it }, { "Import failed: ${it.message}" })
        importing.value = false
    }

    fun saveSettings(s: SyncSettings) = viewModelScope.launch { sl.settings.save(s); message.value = "Saved" }
    fun syncNow() = viewModelScope.launch {
        message.value = "Syncing…"
        message.value = sl.sync.sync().fold({ "Synced: $it" }, { "Sync failed: ${it.message}" })
    }

    fun save(item: LibraryItem) = viewModelScope.launch { repo.save(item) }
    fun delete(item: LibraryItem) = viewModelScope.launch { repo.delete(item) }
    fun deleteSession(s: ReadingSession) = viewModelScope.launch { repo.deleteSession(s) }
    fun enrich(item: LibraryItem) = viewModelScope.launch { repo.enrich(item); message.value = "Details refreshed" }
    fun start(item: LibraryItem, page: Int?, pct: Double?) = viewModelScope.launch { repo.startSession(item, page, pct) }
    fun end(item: LibraryItem, page: Int?, pct: Double?) = viewModelScope.launch { repo.endSession(item, page, pct) }
    fun quickAdd(title: String, kind: ItemKind, onDone: (String) -> Unit) = viewModelScope.launch {
        onDone(repo.addByTitle(title, kind).id)
    }

    val quotes = repo.quotes.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun saveQuote(q: app.readshelf.data.db.Quote) = viewModelScope.launch { repo.saveQuote(q) }
    fun deleteQuote(q: app.readshelf.data.db.Quote) = viewModelScope.launch { repo.deleteQuote(q) }

    // ---------- AI summaries and Notion ----------
    val ai: StateFlow<app.readshelf.data.ai.AiSettings> = sl.aiNotion.store.flow
        .stateIn(viewModelScope, SharingStarted.Eagerly, app.readshelf.data.ai.AiSettings())
    val aiBusy = MutableStateFlow<Set<String>>(emptySet())
    val aiProgress = MutableStateFlow<String?>(null)
    val notionProgress = MutableStateFlow<String?>(null)
    private var aiJob: kotlinx.coroutines.Job? = null

    fun saveAi(s: app.readshelf.data.ai.AiSettings) = viewModelScope.launch { sl.aiNotion.store.save(s); message.value = "Saved" }

    fun summarise(id: String) = viewModelScope.launch {
        aiBusy.value = aiBusy.value + id
        sl.aiNotion.summarise(id).onFailure { message.value = "AI summary failed: ${it.message}" }
        aiBusy.value = aiBusy.value - id
    }

    fun summariseAll(onlyMissing: Boolean = true) {
        if (aiJob?.isActive == true) return
        aiJob = viewModelScope.launch {
            val r = runCatching { sl.aiNotion.summariseAll(onlyMissing) { i, n, t -> aiProgress.value = "Writing $i of $n: $t" } }
            aiProgress.value = null
            message.value = r.fold({ it }, { "AI summaries stopped: ${it.message}" })
        }
    }

    fun stopSummaries() { aiJob?.cancel(); aiProgress.value = null; message.value = "Stopped" }

    fun syncNotion(all: Boolean = false) = viewModelScope.launch {
        if (notionProgress.value != null) return@launch
        notionProgress.value = "Connecting to Notion…"
        val r = runCatching { sl.aiNotion.syncNotion(all) { i, n -> notionProgress.value = "Sending $i of $n to Notion…" } }
        notionProgress.value = null
        message.value = r.fold({ it }, { "Notion sync failed: ${it.message}" })
        val err = r.exceptionOrNull()
        if (err != null) runCatching { sl.aiNotion.store.recordNotion("Failed: ${err.message}") }
    }

    val coverProgress = MutableStateFlow<String?>(null)
    fun fixCovers() = viewModelScope.launch {
        val n = repo.fixMissingCovers { i, total -> coverProgress.value = "Checking covers $i of $total…" }
        coverProgress.value = null
        message.value = if (n == 0) "All covers checked, nothing new found" else "Found $n missing covers"
    }

    fun export(format: app.readshelf.data.external.FileFormat, uri: android.net.Uri) = viewModelScope.launch {
        message.value = sl.importer.export(format, uri).fold({ it }, { "Export failed: ${it.message}" })
    }
    fun importLibrary(format: app.readshelf.data.external.FileFormat, uri: android.net.Uri) = viewModelScope.launch {
        importing.value = true
        message.value = sl.importer.importLibrary(format, uri).fold({ it }, { "Import failed: ${it.message}" })
        importing.value = false
    }

    /** Scan a barcode from the library and add the book straight away. */
    fun addByIsbn(isbn: String, onDone: (String?) -> Unit) = viewModelScope.launch {
        val existing = items.value.firstOrNull { it.isbn13 == isbn || it.isbn10 == isbn }
        if (existing != null) { message.value = "Already in your library"; onDone(existing.id); return@launch }
        val c = MetadataService.byIsbn(isbn).firstOrNull()
        if (c == null) { message.value = "No book found for ISBN $isbn. Add it by title instead."; onDone(null); return@launch }
        val item = app.readshelf.data.LibraryRepository.newItem(c.title, ItemKind.BOOK).applyCandidate(c)
        repo.save(item)
        message.value = "Added ${item.title}"
        onDone(item.id)
    }

    init {
        checkUpdate()
        viewModelScope.launch { settings.collect { MetadataService.googleApiKey = it.googleBooksKey } }
    }
}
