package app.readshelf.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import app.readshelf.data.db.Quote
import app.readshelf.data.db.ReadStatus
import app.readshelf.ui.StarRating
import kotlinx.coroutines.delay
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.LibraryItem
import app.readshelf.domain.Analytics
import app.readshelf.ui.AppViewModel
import app.readshelf.ui.Cover
import app.readshelf.ui.LibraryFilter
import app.readshelf.ui.SectionCard
import app.readshelf.ui.label
import java.text.DateFormat
import java.time.format.DateTimeFormatter
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemDetailScreen(vm: AppViewModel, id: String, back: () -> Unit, edit: () -> Unit, openFilter: (LibraryFilter) -> Unit) {
    val items by vm.items.collectAsState()
    val sessions by vm.sessions.collectAsState()
    val book = items.firstOrNull { it.id == id } ?: return
    val mine = sessions.filter { it.itemId == id }
    val s = remember(book, sessions) { Analytics.itemStats(book, sessions) }
    var progressDialog by remember { mutableStateOf<Boolean?>(null) } // true = start, false = end
    var confirmDelete by remember { mutableStateOf(false) }
    val verb = if (book.kind == ItemKind.GAME) "playing" else "reading"

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(book.kind.label()) },
            navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
            actions = {
                IconButton({ vm.enrich(book) }) { Icon(Icons.Default.Refresh, "Refresh details") }
                IconButton(edit) { Icon(Icons.Default.Edit, "Edit") }
                IconButton({ confirmDelete = true }) { Icon(Icons.Default.Delete, "Delete") }
            },
        )
        LazyColumn(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row {
                    Cover(book, 110.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(book.title, style = MaterialTheme.typography.titleLarge)
                        book.subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        Text(listOfNotNull(book.publisher, book.publishedDate, book.edition, book.pageCount?.let { "$it pages" }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall)
                        Text("${book.format.label()} · ${book.ownership.label()}" +
                            (book.borrowedFrom?.let { " from $it" } ?: "") + " · ${book.status.label()}",
                            style = MaterialTheme.typography.labelMedium)
                        (book.isbn13 ?: book.isbn10)?.let { Text("ISBN $it", style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
            if (book.authorList.isNotEmpty() || book.genreList.isNotEmpty()) item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    book.authorList.forEach { a -> AssistChip({ openFilter(LibraryFilter(author = a)) }, { Text(a) }) }
                    book.genreList.forEach { g -> FilterChip(false, { openFilter(LibraryFilter(genre = g)) }, { Text(g) }) }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.openSession == null) Button({ progressDialog = true }, Modifier.testTag("start")) { Text("Start $verb") }
                    else Button({ progressDialog = false }, Modifier.testTag("stop")) { Text("Stop $verb") }
                    s.openSession?.let { open -> LiveTimer(open.startedAt) }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StarRating(book.rating, 28.dp) { vm.save(book.copy(rating = it)) }
                    book.review?.let { Text("“$it”", style = MaterialTheme.typography.bodyMedium) }
                    if (book.lentTo != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Lent to ${book.lentTo}" + (book.lentAt?.let { " on ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it))}" } ?: ""),
                            Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                        TextButton({ vm.save(book.copy(lentTo = null, lentAt = null)) }) { Text("Returned") }
                    }
                    if (book.series != null) {
                        val inSeries = items.filter { it.series.equals(book.series, true) }.sortedBy { it.seriesNumber ?: 999.0 }
                        val next = inSeries.firstOrNull { (it.seriesNumber ?: 0.0) > (book.seriesNumber ?: 0.0) && it.status != ReadStatus.FINISHED }
                        Text("${book.series}" + (book.seriesNumber?.let { " · book ${if (it % 1.0 == 0.0) it.toInt() else it}" } ?: "") +
                            " · ${inSeries.count { it.status == ReadStatus.FINISHED }} of ${inSeries.size} read" +
                            (next?.let { " · next: ${it.title}" } ?: ""), style = MaterialTheme.typography.labelMedium)
                    }
                    if (book.tagList.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        book.tagList.forEach { t -> AssistChip({ openFilter(LibraryFilter(tag = t)) }, { Text("#$t") }) }
                    }
                }
            }
            item {
                SectionCard("Tracker") {
                    s.progressPercent?.let {
                        LinearProgressIndicator(progress = { (it / 100).toFloat() }, modifier = Modifier.fillMaxWidth())
                        Text("%.0f%% complete".format(it))
                    }
                    Text("${s.sessions} sessions · ${s.totalMinutes / 60}h ${s.totalMinutes % 60}m total · on ${s.distinctDays} days")
                    Text("About %.1f sessions per week".format(s.sessionsPerWeek))
                    s.pagesPerHour?.let { Text("Rate: %.0f pages/hour".format(it)) }
                        ?: s.percentPerHour?.let { Text("Rate: %.1f%% per hour".format(it)) }
                    s.daysSinceLast?.let { Text(if (it == 0L) "Last read today" else "Last read $it days ago") }
                    s.hoursLeft?.let { Text("About %.1f hours of reading left at your pace".format(it)) }
                    s.predictedFinish?.let {
                        Text("Predicted finish: ${it.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy"))} (${s.predictedDaysLeft} days)",
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            item { AiCard(vm, book) }
            book.description?.let { d -> item { SectionCard("About") { Text(d, style = MaterialTheme.typography.bodySmall) } } }
            book.notes?.let { n -> item { SectionCard("Notes") { Text(n) } } }
            item { QuotesSection(vm, book.id) }
            if (mine.isNotEmpty()) item { Text("Sessions", style = MaterialTheme.typography.titleMedium) }
            items(mine, key = { it.id }) { ss ->
                val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                Row {
                    Column(Modifier.weight(1f)) {
                        Text(df.format(Date(ss.startedAt)) + when (ss.source) { "r1" -> "  · via R1"; "kindle" -> "  · via Kindle"; "kobo" -> "  · via Kobo"; else -> "" }, style = MaterialTheme.typography.bodyMedium)
                        val from = ss.startPage?.let { "p.$it" } ?: ss.startPercent?.let { "%.0f%%".format(it) } ?: "?"
                        val to = ss.endPage?.let { "p.$it" } ?: ss.endPercent?.let { "%.0f%%".format(it) } ?: if (ss.isOpen) "…" else "?"
                        val mins = Analytics.durationMs(ss)?.let { " · ${it / 60000} min" } ?: " · in progress"
                        Text("$from → $to$mins", style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton({ vm.deleteSession(ss) }) { Icon(Icons.Default.Delete, "Delete session") }
                }
            }
            item { Spacer(Modifier.padding(16.dp)) }
        }
    }

    progressDialog?.let { starting ->
        ProgressDialog(book, starting, onDismiss = { progressDialog = null }) { page, pct ->
            if (starting) vm.start(book, page, pct) else vm.end(book, page, pct)
            progressDialog = null
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${book.title}?") },
        text = { Text("This removes it and its reading history from the library and the R1.") },
        confirmButton = { TextButton({ vm.delete(book); confirmDelete = false; back() }) { Text("Delete") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ProgressDialog(book: LibraryItem, starting: Boolean, onDismiss: () -> Unit, onSave: (Int?, Double?) -> Unit) {
    var byPercent by remember { mutableStateOf(book.pageCount == null) }
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = { Text(if (starting) "Where are you starting?" else "Where did you stop?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(!byPercent, { byPercent = false }, { Text("Page") })
                    FilterChip(byPercent, { byPercent = true }, { Text("Percent") })
                }
                OutlinedTextField(text, { text = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text(if (byPercent) "Percent complete" else "Page number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                    modifier = Modifier.testTag("progress-input"))
                Text("Leave empty if you don't know.", style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {
            TextButton({
                if (byPercent) onSave(null, text.toDoubleOrNull()?.coerceIn(0.0, 100.0))
                else onSave(text.toDoubleOrNull()?.toInt(), null)
            }, Modifier.testTag("progress-save")) { Text("Save") }
        },
        dismissButton = { OutlinedButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun LiveTimer(startedAt: Long) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAt) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val secs = ((now - startedAt) / 1000).coerceAtLeast(0)
    Text("⏱ %d:%02d:%02d".format(secs / 3600, secs / 60 % 60, secs % 60), Modifier.padding(top = 10.dp),
        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun QuotesSection(vm: AppViewModel, itemId: String) {
    val all by vm.quotes.collectAsState()
    val mine = all.filter { it.itemId == itemId }
    var adding by remember { mutableStateOf<String?>(null) }
    SectionCard("Quotes and notes") {
        mine.forEach { q ->
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(if (q.type == "quote") "“${q.text}”" else q.text, style = MaterialTheme.typography.bodyMedium)
                    q.page?.let { Text("page $it", style = MaterialTheme.typography.labelSmall) }
                }
                IconButton({ vm.deleteQuote(q) }) { Icon(Icons.Default.Delete, "Delete") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ adding = "quote" }) { Text("Add quote") }
            OutlinedButton({ adding = "note" }) { Text("Add note") }
        }
    }
    adding?.let { type ->
        var text by remember { mutableStateOf("") }
        var page by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = null },
            title = { Text(if (type == "quote") "Save a quote" else "Add a note") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3, label = { Text(if (type == "quote") "Quote" else "Note") })
                    OutlinedTextField(page, { page = it.filter(Char::isDigit) }, label = { Text("Page (optional)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            },
            confirmButton = {
                TextButton({
                    if (text.isNotBlank()) vm.saveQuote(Quote(java.util.UUID.randomUUID().toString(), itemId, text.trim(), page.toIntOrNull(), type))
                    adding = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton({ adding = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun AiCard(vm: AppViewModel, book: app.readshelf.data.db.LibraryItem) {
    val busy by vm.aiBusy.collectAsState()
    val ai by vm.ai.collectAsState()
    val working = book.id in busy
    SectionCard("AI summary") {
        if (!book.aiSummary.isNullOrBlank()) {
            Text(book.aiSummary, style = MaterialTheme.typography.bodyMedium)
            if (book.learningList.isNotEmpty()) {
                Text("Key learnings", style = MaterialTheme.typography.titleSmall)
                book.learningList.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
        } else {
            Text(if (ai.aiConfigured) "No AI summary yet." else "Add a Claude or ChatGPT API key in Settings to get a summary and key learnings.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (working) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
        else androidx.compose.material3.OutlinedButton({ vm.summarise(book.id) }, Modifier.testTag("ai-generate"), enabled = ai.aiConfigured) {
            Text(if (book.aiSummary.isNullOrBlank()) "Write with AI" else "Rewrite with AI")
        }
    }
}
