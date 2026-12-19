package app.readshelf.data.remote

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** What we could read off a photo of a cover or spine. */
data class PhotoText(val query: String, val isbn: String?, val allLines: List<String>)

/** Reads a cover photo on the phone (ML Kit, no upload) and turns it into a search query. */
object CoverPhoto {
    suspend fun read(context: Context, uri: Uri): PhotoText? {
        val image = runCatching { InputImage.fromFilePath(context, uri) }.getOrNull() ?: return null
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val text: Text? = suspendCancellableCoroutine { cont ->
            recognizer.process(image)
                .addOnSuccessListener { cont.resume(it) }
                .addOnFailureListener { cont.resume(null) }
        }
        recognizer.close()
        if (text == null) return null
        val lines = text.textBlocks.flatMap { it.lines }.map { (it.text to (it.boundingBox?.height() ?: 0)) }
        return fromLines(lines)
    }

    private val noise = Regex(
        "(?i)^(a novel|the|new york times|bestsell|winner|author of|international|#1|now a|soon a|copyright|isbn|\\$)",
    )

    /** Pure: picks the largest lines (title, then author) as the query. [lines] are text with pixel height. */
    fun fromLines(lines: List<Pair<String, Int>>): PhotoText? {
        val all = lines.map { it.first.trim() }.filter { it.isNotEmpty() }
        if (all.isEmpty()) return null
        val digits = all.joinToString(" ").filter { it.isDigit() || it == 'X' }
        val isbn = Regex("97[89]\\d{10}").find(digits)?.value
        val candidates = lines
            .map { it.first.trim() to it.second }
            .filter { (t, _) -> t.count { it.isLetter() } >= 2 && !noise.containsMatchIn(t) && t.length <= 60 }
            .sortedByDescending { it.second }
        val query = candidates.take(3).joinToString(" ") { it.first }.replace(Regex("\\s+"), " ").trim()
        return PhotoText(query.ifEmpty { all.first() }, isbn, all)
    }
}
