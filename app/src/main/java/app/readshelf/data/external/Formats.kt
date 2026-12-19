package app.readshelf.data.external

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.Quote
import app.readshelf.data.db.ReadingSession
import app.readshelf.data.remote.Http
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class FileFormat(val label: String, val ext: String, val mime: String) {
    EXCEL("Excel (.xlsx)", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    CSV("CSV (.csv)", "csv", "text/csv"),
    JSON("JSON backup (.json)", "json", "application/json"),
    DATABASE("Database (.db)", "db", "application/octet-stream"),
}

/** Full backup: everything needed to restore the library on another phone. */
@Serializable
data class Backup(
    val app: String = "ReadShelf",
    val version: Int = 1,
    val exportedAt: String = Instant.now().toString(),
    val items: List<LibraryItem> = emptyList(),
    val sessions: List<ReadingSession> = emptyList(),
    val quotes: List<Quote> = emptyList(),
)

object Formats {
    fun toJson(b: Backup): String = Http.json.encodeToString(Backup.serializer(), b)
    fun fromJson(text: String): Backup = Http.json.decodeFromString(Backup.serializer(), text)

    // ---------- Excel (.xlsx), written and read without extra libraries ----------

    private fun x(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        .filter { it == '\t' || it == '\n' || it == '\r' || it >= ' ' }

    private fun colName(i: Int): String { var n = i + 1; var s = ""; while (n > 0) { val r = (n - 1) % 26; s = ('A' + r) + s; n = (n - 1) / 26 }; return s }

    private fun sheetXml(rows: List<List<Any?>>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        rows.forEachIndexed { r, row ->
            append("<row r=\"${r + 1}\">")
            row.forEachIndexed { c, v ->
                val ref = colName(c) + (r + 1)
                when (v) {
                    null -> {}
                    is Number -> append("<c r=\"$ref\"><v>$v</v></c>")
                    else -> append("<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${x(v.toString())}</t></is></c>")
                }
            }
            append("</row>")
        }
        append("</sheetData></worksheet>")
    }

    /** Writes a workbook with one sheet per entry of [sheets] (name to rows, first row = header). */
    fun xlsx(sheets: List<Pair<String, List<List<Any?>>>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
                sheets.indices.joinToString("") { """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" } + "</Types>")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""" +
                sheets.mapIndexed { i, (n, _) -> """<sheet name="${x(n)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("") + "</sheets></workbook>")
            put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                sheets.indices.joinToString("") { """<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""" } + "</Relationships>")
            sheets.forEachIndexed { i, (_, rows) -> put("xl/worksheets/sheet${i + 1}.xml", sheetXml(rows)) }
        }
        return out.toByteArray()
    }

    private fun unx(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    /** Reads the first sheet of an .xlsx as rows of strings (handles shared and inline strings). */
    fun readXlsx(bytes: ByteArray): List<List<String>> {
        val files = mutableMapOf<String, String>()
        ZipInputStream(bytes.inputStream()).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (e.name == "xl/sharedStrings.xml" || e.name.startsWith("xl/worksheets/sheet")) files[e.name] = z.readBytes().toString(Charsets.UTF_8)
                e = z.nextEntry
            }
        }
        val shared = files["xl/sharedStrings.xml"]?.let { ss ->
            Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(ss).map { si ->
                Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(si.groupValues[1]).joinToString("") { unx(it.groupValues[1]) }
            }.toList()
        } ?: emptyList()
        val sheet = files["xl/worksheets/sheet1.xml"] ?: files.entries.firstOrNull { it.key.startsWith("xl/worksheets/") }?.value ?: return emptyList()
        return Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).map { row ->
            val cells = mutableMapOf<Int, String>()
            Regex("""<c ([^>]*?)(/>|>(.*?)</c>)""", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1]).forEach { c ->
                val attrs = c.groupValues[1]
                val ref = Regex("""r="([A-Z]+)\d+"""").find(attrs)?.groupValues?.get(1) ?: return@forEach
                val col = ref.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) } - 1
                val body = c.groupValues[3]
                val type = Regex("""t="(\w+)"""").find(attrs)?.groupValues?.get(1)
                val v = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1)
                cells[col] = when (type) {
                    "s" -> shared.getOrNull(v?.toIntOrNull() ?: -1) ?: ""
                    "inlineStr" -> Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(body).joinToString("") { unx(it.groupValues[1]) }
                    else -> unx(v ?: "")
                }
            }
            val max = cells.keys.maxOrNull() ?: -1
            (0..max).map { cells[it] ?: "" }
        }.filter { r -> r.any { it.isNotBlank() } }.toList()
    }

    fun recordsFromRows(rows: List<List<String>>): List<Map<String, String>> {
        if (rows.isEmpty()) return emptyList()
        val header = rows.first().map { it.trim().lowercase() }
        return rows.drop(1).map { r -> header.indices.associate { header[it] to (r.getOrNull(it)?.trim() ?: "") } }
    }

    // ---------- SQLite (.db) backup ----------

    private fun rowJson(c: Cursor): JsonObject = JsonObject((0 until c.columnCount).associate { i ->
        c.getColumnName(i) to when (c.getType(i)) {
            Cursor.FIELD_TYPE_NULL -> JsonNull
            Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(c.getLong(i))
            Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(c.getDouble(i))
            else -> JsonPrimitive(c.getString(i))
        }
    })

    /** Reads a ReadShelf database file (from Export → Database) into a backup. */
    fun readDb(file: File): Backup {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            fun <T> table(name: String, decode: (JsonObject) -> T?): List<T> = runCatching {
                db.rawQuery("SELECT * FROM $name", null).use { c ->
                    buildList { while (c.moveToNext()) decode(rowJson(c))?.let { add(it) } }
                }
            }.getOrDefault(emptyList())
            val items = table("items") { runCatching { Http.json.decodeFromJsonElement<LibraryItem>(it) }.getOrNull() }
            if (items.isEmpty()) error("That isn't a ReadShelf database.")
            return Backup(
                items = items,
                sessions = table("sessions") { runCatching { Http.json.decodeFromJsonElement<ReadingSession>(it) }.getOrNull() },
                quotes = table("quotes") { runCatching { Http.json.decodeFromJsonElement<Quote>(it) }.getOrNull() },
            )
        }
    }
}
