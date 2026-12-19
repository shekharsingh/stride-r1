package app.readshelf.data.external

import android.content.Context
import android.net.Uri
import app.readshelf.data.LibraryRepository
import app.readshelf.data.db.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipInputStream

enum class ImportKind { KINDLE_EXPORT, KINDLE_CLIPPINGS, KOBO_DATABASE }

class ImportService(private val context: Context, private val db: AppDatabase, private val repo: LibraryRepository) {

    suspend fun import(kind: ImportKind, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val data = when (kind) {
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
