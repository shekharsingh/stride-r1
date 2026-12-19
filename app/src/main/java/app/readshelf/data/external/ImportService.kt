package app.readshelf.data.external

import android.content.Context
import android.net.Uri
import app.readshelf.data.LibraryRepository
import app.readshelf.data.db.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipInputStream

enum class ImportKind { KINDLE_EXPORT, KINDLE_CLIPPINGS, KOBO_DATABASE, GOODREADS_CSV }

class ImportService(private val context: Context, private val db: AppDatabase, private val repo: LibraryRepository) {

    suspend fun import(kind: ImportKind, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (kind == ImportKind.GOODREADS_CSV) {
                val plan = GoodreadsImport.plan(db.items().all(), readText(uri))
                if (plan.newItems.isEmpty() && plan.updatedItems.isEmpty()) error("No books found in that CSV.")
                plan.newItems.forEach { db.items().upsert(it) }
                plan.updatedItems.forEach { db.items().upsert(it) }
                plan.newItems.forEach { runCatching { repo.enrich(it) } }
                return@runCatching "Imported: ${plan.summary}."
            }
            val data = when (kind) {
                ImportKind.GOODREADS_CSV -> error("unreachable")
                ImportKind.KINDLE_EXPORT -> KindleParser.parseExport(readCsvs(uri))
                ImportKind.KINDLE_CLIPPINGS -> KindleParser.parseClippings(readText(uri))
                ImportKind.KOBO_DATABASE -> {
                    val f = File(context.cacheDir, "KoboReader.sqlite")
                    context.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
                    try { KoboParser.parse(f) } finally { f.delete() }
                }
            }
            if (data.books.isEmpty()) error(data.warnings.firstOrNull() ?: "No books found in that file.")
            val plan = ExternalImport.plan(db.items().all(), db.sessions().all(), data)
            plan.newItems.forEach { db.items().upsert(it) }
            plan.updatedItems.forEach { db.items().upsert(it) }
            plan.newSessions.forEach { db.sessions().upsert(it) }
            // Covers and genres for new titles (best effort, keeps going offline).
            plan.newItems.forEach { runCatching { repo.enrich(it) } }
            (listOf("Imported: ${plan.summary}.") + data.warnings).joinToString(" ")
        }
    }

    /** Exports the library in the chosen format. Excel/CSV are for people; JSON/DB are full backups. */
    suspend fun export(format: FileFormat, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val items = db.items().all()
            val sessions = db.sessions().all()
            val bytes: ByteArray = when (format) {
                FileFormat.CSV -> LibraryExport.csv(items).toByteArray()
                FileFormat.EXCEL -> Formats.xlsx(listOf(
                    "Library" to LibraryExport.rows(items),
                    "Reading sessions" to LibraryExport.sessionRows(sessions, items),
                ))
                FileFormat.JSON -> Formats.toJson(Backup(items = items, sessions = sessions, quotes = db.quotes().all()))
                    .toByteArray()
                FileFormat.DATABASE -> {
                    db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").use { it.moveToFirst() }
                    File(db.openHelper.readableDatabase.path!!).readBytes()
                }
            }
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
            "Exported ${items.size} items as ${format.label}"
        }
    }

    /** Imports a file the user picked, in the chosen format. Never deletes anything already in the library. */
    suspend fun importLibrary(format: FileFormat, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            when (format) {
                FileFormat.CSV, FileFormat.EXCEL -> {
                    val recs = if (format == FileFormat.CSV) Csv.records(readText(uri))
                        else Formats.recordsFromRows(Formats.readXlsx(readBytes(uri)))
                    if (recs.isEmpty()) error("No rows found. The first row must be column names such as Title and Author.")
                    val plan = GoodreadsImport.planRecords(db.items().all(), recs)
                    plan.newItems.forEach { db.items().upsert(it) }
                    plan.updatedItems.forEach { db.items().upsert(it) }
                    plan.newItems.filter { it.coverUrl == null }.forEach { runCatching { repo.enrich(it) } }
                    "Imported: ${plan.summary}."
                }
                FileFormat.JSON, FileFormat.DATABASE -> {
                    val backup = if (format == FileFormat.JSON) Formats.fromJson(readText(uri)) else {
                        val f = File(context.cacheDir, "import.db")
                        f.writeBytes(readBytes(uri))
                        try { Formats.readDb(f) } finally { f.delete() }
                    }
                    restore(backup)
                }
            }
        }
    }

    private suspend fun restore(b: Backup): String {
        val have = db.items().all().associateBy { it.id }
        var newItems = 0
        b.items.forEach { i ->
            val cur = have[i.id]
            if (cur == null || i.updatedAt > cur.updatedAt) { db.items().upsert(i); if (cur == null) newItems++ }
        }
        val ids = db.items().all().map { it.id }.toSet()
        val haveSessions = db.sessions().all().map { it.id }.toSet()
        val newSessions = b.sessions.filter { it.id !in haveSessions && it.itemId in ids }
        newSessions.forEach { db.sessions().upsert(it) }
        b.quotes.filter { it.itemId in ids }.forEach { db.quotes().upsert(it) }
        return "Restored $newItems new items and ${newSessions.size} reading sessions (${b.items.size} items in the backup)."
    }

    private fun readBytes(uri: Uri): ByteArray = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }

    private fun readText(uri: Uri): String =
        context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }

    /** A single CSV, or every CSV inside the Amazon export ZIP (including nested ZIPs). */
    private fun readCsvs(uri: Uri): Map<String, String> {
        val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val out = mutableMapOf<String, String>()
        fun walk(b: ByteArray, prefix: String) {
            if (b.size > 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()) {
                ZipInputStream(b.inputStream()).use { z ->
                    var e = z.nextEntry
                    while (e != null) {
                        val name = e.name
                        if (!e.isDirectory && (name.endsWith(".csv", true) || name.endsWith(".zip", true))) {
                            walk(z.readBytes(), "$prefix$name/")
                        }
                        e = z.nextEntry
                    }
                }
            } else out[prefix.trimEnd('/')] = b.toString(Charsets.UTF_8)
        }
        walk(bytes, "")
        return out
    }
}
