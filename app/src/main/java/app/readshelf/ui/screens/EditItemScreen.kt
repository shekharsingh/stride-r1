package app.readshelf.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.core.content.FileProvider
import app.readshelf.data.remote.CoverPhoto
import app.readshelf.data.remote.Isbn
import app.readshelf.ui.StarRating
import java.io.File
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.readshelf.data.LibraryRepository
import app.readshelf.data.applyCandidate
import app.readshelf.data.db.ItemFormat
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.Ownership
import app.readshelf.data.db.ReadStatus
import app.readshelf.data.remote.MetadataCandidate
import app.readshelf.data.remote.MetadataService
import app.readshelf.ui.AppViewModel
import app.readshelf.ui.Cover
import app.readshelf.ui.label
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditItemScreen(vm: AppViewModel, id: String?, done: (String?) -> Unit) {
    val items by vm.items.collectAsState()
    val original = remember(id) { id?.let { i -> items.firstOrNull { it.id == i } } }
    var draft by remember(id) { mutableStateOf(original ?: LibraryRepository.newItem("", ItemKind.BOOK)) }
    var candidates by remember { mutableStateOf<List<MetadataCandidate>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val keyboard = LocalSoftwareKeyboardController.current
    fun lookup(byIsbn: String? = null) = scope.launch {
        keyboard?.hide()
        // Typing an ISBN in the title box works like scanning it.
        val isbn = byIsbn ?: draft.title.takeIf { Isbn.looksLikeIsbn(it) }?.let { Isbn.extract(it) }
        searching = true; status = if (isbn != null) "Looking up ISBN $isbn…" else null
        candidates = if (isbn != null) MetadataService.byIsbn(isbn) else MetadataService.search(draft.title, draft.kind)
        searching = false
        if (candidates.isEmpty()) {
            status = if (isbn != null) "No book found for ISBN $isbn. Type the title or take a photo of the cover instead."
                else "Nothing found online. You can fill the details in yourself."
            if (isbn != null && Isbn.looksLikeIsbn(draft.title)) draft = draft.copy(title = "")
        } else if (isbn != null) {
            val keepTitle = draft.title.isNotBlank() && !Isbn.looksLikeIsbn(draft.title)
            draft = draft.copy(title = if (keepTitle) draft.title else "").applyCandidate(candidates.first(), keepTitle = keepTitle)
            status = "Found from ${candidates.first().source}" + if (draft.coverUrl == null) " (no cover anywhere online yet)" else ""
            candidates = emptyList()
        }
    }

    // Photo of a cover or spine -> on-device text recognition -> online search.
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = photoUri
        if (ok && u != null) scope.launch {
            searching = true; status = "Reading the photo…"; candidates = emptyList()
            val pt = CoverPhoto.read(context, u)
            when {
                pt == null -> status = "Couldn't read any text. Try again closer, with the title filling the frame."
                pt.isbn != null -> { draft = draft.copy(isbn13 = pt.isbn); searching = false; lookup(pt.isbn); return@launch }
                else -> {
                    candidates = MetadataService.searchFreeText(pt.query, draft.kind)
                    status = if (candidates.isEmpty()) "Read “${pt.query}” but found nothing online. Edit the title and tap Find."
                        else "Read “${pt.query}” from the photo. Pick the right one:"
                    if (draft.title.isBlank()) draft = draft.copy(title = pt.query)
                }
            }
            searching = false
        }
    }
    fun photo() {
        val dir = File(context.cacheDir, "photos").apply { mkdirs() }
        val u = FileProvider.getUriForFile(context, "${context.packageName}.files", File(dir, "cover.jpg"))
        photoUri = u
        runCatching { takePhoto.launch(u) }.onFailure { status = "No camera app available" }
    }

    fun scan() {
        val opts = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_QR_CODE)
            .enableAutoZoom().build()
        GmsBarcodeScanning.getClient(context, opts).startScan()
            .addOnSuccessListener { code ->
                val raw = code.rawValue.orEmpty()
                val isbn = Isbn.extract(raw)
                if (isbn != null) {
                    draft = if (isbn.length == 13) draft.copy(isbn13 = isbn, isbn10 = Isbn.to10(isbn)) else draft.copy(isbn10 = isbn)
                    lookup(isbn)
                } else status = "That barcode ($raw) isn't a book ISBN. Books use the barcode starting 978 or 979."
            }
            .addOnFailureListener { status = "Scanner unavailable: ${it.message}" }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(if (original == null) "Add to library" else "Edit") },
            navigationIcon = { IconButton({ done(null) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
            actions = {
                TextButton(enabled = draft.title.isNotBlank(), onClick = { vm.save(draft); done(draft.id) }, modifier = Modifier.testTag("save")) { Text("Save") }
            },
        )
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ItemKind.entries.forEach { k -> FilterChip(draft.kind == k, { draft = draft.copy(kind = k) }, { Text(k.label()) }) }
            }
            OutlinedTextField(draft.title, { draft = draft.copy(title = it) }, Modifier.fillMaxWidth().testTag("title"),
                label = { Text("Title or ISBN") }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (draft.title.isNotBlank()) lookup() }),
                trailingIcon = { IconButton({ lookup() }, enabled = draft.title.isNotBlank()) { Icon(Icons.Default.Search, "Find online") } })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ lookup() }, Modifier.testTag("find"), enabled = draft.title.isNotBlank()) { Text("Find cover & details") }
                OutlinedButton(::photo, Modifier.testTag("photo")) {
                    Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(6.dp)); Text("Photo of cover")
                }
                if (draft.kind != ItemKind.GAME) OutlinedButton(::scan) {
                    Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(6.dp)); Text("Scan ISBN")
                }
            }
            if (searching) CircularProgressIndicator()
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            candidates.take(8).forEachIndexed { i, c ->
                Row(Modifier.fillMaxWidth().testTag("candidate-$i").clickable { draft = draft.applyCandidate(c); candidates = emptyList() }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Cover(c.coverUrl, draft.kind, 40.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(c.title, style = MaterialTheme.typography.titleSmall)
                        Text(listOfNotNull(c.authors.joinToString().ifEmpty { null }, c.publishedDate, c.source).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(draft, 72.dp)
                Spacer(Modifier.width(12.dp))
                OutlinedTextField(draft.coverUrl.orEmpty(), { draft = draft.copy(coverUrl = it.ifBlank { null }) },
                    Modifier.weight(1f), label = { Text("Cover image URL") }, singleLine = true)
            }
            Field("Subtitle", draft.subtitle) { draft = draft.copy(subtitle = it) }
            Field("Authors (comma separated)", draft.authors) { draft = draft.copy(authors = it) }
            Field("Genres (comma separated)", draft.genres) { draft = draft.copy(genres = it) }
            Field(if (draft.kind == ItemKind.GAME) "Platform" else "Edition / issue", draft.edition) { draft = draft.copy(edition = it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("ISBN-13", draft.isbn13, Modifier.weight(1f), KeyboardType.Number) { draft = draft.copy(isbn13 = it) }
                Field("Pages", draft.pageCount?.toString(), Modifier.weight(1f), KeyboardType.Number) {
                    draft = draft.copy(pageCount = it?.toIntOrNull())
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Publisher", draft.publisher, Modifier.weight(1f)) { draft = draft.copy(publisher = it) }
                Field("Published", draft.publishedDate, Modifier.weight(1f)) { draft = draft.copy(publishedDate = it) }
            }
            Text("Format", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ItemFormat.entries.forEach { x -> FilterChip(draft.format == x, { draft = draft.copy(format = x) }, { Text(x.label()) }) }
            }
            Text("Ownership", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Ownership.entries.forEach { x -> FilterChip(draft.ownership == x, { draft = draft.copy(ownership = x) }, { Text(x.label()) }) }
            }
            if (draft.ownership == Ownership.BORROWED) Field("Borrowed from", draft.borrowedFrom) { draft = draft.copy(borrowedFrom = it) }
            Text("Status", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ReadStatus.entries.forEach { x -> FilterChip(draft.status == x, { draft = draft.copy(status = x) }, { Text(x.label()) }) }
            }
            Field(if (draft.format == ItemFormat.DIGITAL) "Where (Kindle, app…)" else "Shelf / location", draft.location) { draft = draft.copy(location = it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Series", draft.series, Modifier.weight(2f)) { draft = draft.copy(series = it) }
                Field("No.", draft.seriesNumber?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() },
                    Modifier.weight(1f), KeyboardType.Decimal) { draft = draft.copy(seriesNumber = it?.toDoubleOrNull()) }
            }
            Field("Tags / shelves (comma separated)", draft.tags) { draft = draft.copy(tags = it) }
            if (draft.ownership == Ownership.OWNED) Field("Lent to (leave empty if it's home)", draft.lentTo) {
                draft = draft.copy(lentTo = it, lentAt = if (it != null) (draft.lentAt ?: System.currentTimeMillis()) else null)
            }
            Text("Your rating", style = MaterialTheme.typography.labelLarge)
            StarRating(draft.rating) { draft = draft.copy(rating = it) }
            Field("Your review", draft.review, singleLine = false) { draft = draft.copy(review = it) }
            Field("Notes", draft.notes, singleLine = false) { draft = draft.copy(notes = it) }
            Field("Description", draft.description, singleLine = false) { draft = draft.copy(description = it) }
            Spacer(Modifier.padding(24.dp))
        }
    }
}

@Composable
private fun Field(
    label: String, value: String?, modifier: Modifier = Modifier.fillMaxWidth(),
    keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true, onChange: (String?) -> Unit,
) = OutlinedTextField(value.orEmpty(), { onChange(it.ifBlank { null }) }, modifier, label = { Text(label) },
    singleLine = singleLine, keyboardOptions = KeyboardOptions(keyboardType = keyboard))
