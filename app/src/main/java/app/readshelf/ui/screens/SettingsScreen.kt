package app.readshelf.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.material3.CircularProgressIndicator
import app.readshelf.data.external.FileFormat
import app.readshelf.data.external.ImportKind
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import app.readshelf.ui.theme.AppFont
import app.readshelf.ui.theme.AppTheme
import app.readshelf.ui.theme.DarkMode
import app.readshelf.ui.theme.LibraryView
import app.readshelf.ui.theme.TextSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.readshelf.BuildConfig
import app.readshelf.ui.AppViewModel
import app.readshelf.ui.SectionCard
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val saved by vm.settings.collectAsState()
    var s by remember { mutableStateOf(saved) }
    LaunchedEffect(saved.repo, saved.token, saved.path, saved.branch, saved.updateRepo) { s = saved.copy() }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        GoalsSection(vm)
        AppearanceSection(vm)
        DataSection(vm)
        ExternalSection(vm)
        AiSection(vm)
        NotionSection(vm)
        SectionCard("Sync with Rabbit R1") {
            Text("The R1 agent and this app share a reading log stored in a private GitHub repo. " +
                "Create a fine-grained token with Contents read and write access to that repo (and to the app repo for updates).",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(s.repo, { s = s.copy(repo = it) }, Modifier.fillMaxWidth(), label = { Text("Data repo (owner/name)") }, singleLine = true)
            OutlinedTextField(s.path, { s = s.copy(path = it) }, Modifier.fillMaxWidth(), label = { Text("File path") }, singleLine = true)
            OutlinedTextField(s.branch, { s = s.copy(branch = it) }, Modifier.fillMaxWidth(), label = { Text("Branch") }, singleLine = true)
            OutlinedTextField(s.token, { s = s.copy(token = it) }, Modifier.fillMaxWidth(), label = { Text("GitHub token") },
                singleLine = true, visualTransformation = PasswordVisualTransformation())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ vm.saveSettings(s) }) { Text("Save") }
                OutlinedButton({ vm.syncNow() }, enabled = saved.configured) { Text("Sync now") }
            }
            if (saved.lastSyncAt > 0) Text(
                "Last sync ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(saved.lastSyncAt))}: ${saved.lastSyncResult}",
                style = MaterialTheme.typography.labelSmall,
            )
            Text("Syncs automatically every 30 minutes when online.", style = MaterialTheme.typography.labelSmall)
        }
        SectionCard("Book lookups") {
            Text("Barcode and cover lookups use Google Books and Open Library. Google's free shared quota often runs out; " +
                "a free personal key (console.cloud.google.com → enable Books API → Credentials → API key) makes lookups reliable.",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(s.googleBooksKey, { s = s.copy(googleBooksKey = it) }, Modifier.fillMaxWidth(),
                label = { Text("Google Books API key (optional)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            Button({ vm.saveSettings(s) }) { Text("Save key") }
        }
        SectionCard("App updates") {
            Text("Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
            OutlinedTextField(s.updateRepo, { s = s.copy(updateRepo = it) }, Modifier.fillMaxWidth(),
                label = { Text("App repo (owner/name)") }, singleLine = true)
            Button({ vm.saveSettings(s); vm.checkUpdate(manual = true) }) { Text("Check for updates") }
            Text("New builds are published to GitHub Releases automatically; the app checks on launch.",
                style = MaterialTheme.typography.labelSmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceSection(vm: AppViewModel) {
    val a by vm.appearance.collectAsState()
    SectionCard("Appearance") {
        Text("Theme", style = MaterialTheme.typography.labelLarge)
        Text("Multi-colour themes (Sunset to Berry) colour every chart and tile differently.", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTheme.entries.forEach { t ->
                Column(Modifier.clickable { vm.setAppearance(a.copy(theme = t)) }.testTag("theme-${t.name}"),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(44.dp).clip(CircleShape)
                        .background(if (t.multi) Brush.sweepGradient(t.palette + t.palette.first()) else Brush.linearGradient(listOf(t.seed, t.accent)))
                        .border(if (a.theme == t) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape),
                        contentAlignment = Alignment.Center) {
                        if (a.theme == t) Icon(Icons.Default.Check, null, tint = Color.White)
                    }
                    Text(t.label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text("Light or dark", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DarkMode.entries.forEach { d -> FilterChip(a.dark == d, { vm.setAppearance(a.copy(dark = d)) }, { Text(d.label) }) }
        }
        Text("Font", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppFont.entries.forEach { f ->
                FilterChip(a.font == f, { vm.setAppearance(a.copy(font = f)) },
                    { Text(f.label, fontFamily = f.family) }, Modifier.testTag("font-${f.name}"))
            }
        }
        Text("Text size", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextSize.entries.forEach { z -> FilterChip(a.textSize == z, { vm.setAppearance(a.copy(textSize = z)) }, { Text(z.label) }) }
        }
        Text("Library view", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LibraryView.entries.forEach { v -> FilterChip(a.libraryView == v, { vm.setAppearance(a.copy(libraryView = v)) }, { Text(v.label) }) }
        }
    }
}

@Composable
private fun ExternalSection(vm: AppViewModel) {
    val busy by vm.importing.collectAsState()
    var pending by remember { mutableStateOf<ImportKind?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val k = pending
        if (uri != null && k != null) vm.import(k, uri)
        pending = null
    }
    fun pick(k: ImportKind) { pending = k; picker.launch(arrayOf("*/*")) }

    SectionCard("Kindle and Kobo") {
        Text("Neither Amazon nor Kobo lets other apps sign in to read your progress, so ReadShelf imports the files " +
            "they give you. Re-importing a newer file only adds what changed.", style = MaterialTheme.typography.bodySmall)

        Text("Kindle reading history", style = MaterialTheme.typography.labelLarge)
        Text("On amazon.com go to Account → Request your data, choose Kindle, and download the ZIP Amazon emails you " +
            "(it can take a few days). Pick that ZIP here. Each reading session comes in with its start and end time.",
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton({ pick(ImportKind.KINDLE_EXPORT) }, enabled = !busy) { Text("Import Amazon Kindle export") }

        Text("Kindle e-reader highlights", style = MaterialTheme.typography.labelLarge)
        Text("Plug your Kindle into the phone or a PC and copy documents/My Clippings.txt. It adds every book you've " +
            "highlighted, marked as reading.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton({ pick(ImportKind.KINDLE_CLIPPINGS) }, enabled = !busy) { Text("Import My Clippings.txt") }

        Text("Kobo e-reader", style = MaterialTheme.typography.labelLarge)
        Text("Plug your Kobo in, show hidden files, and copy .kobo/KoboReader.sqlite. It brings in every book with its " +
            "% read, finished status, last read date and time spent.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton({ pick(ImportKind.KOBO_DATABASE) }, enabled = !busy) { Text("Import KoboReader.sqlite") }

        Text("Goodreads or StoryGraph", style = MaterialTheme.typography.labelLarge)
        Text("Goodreads: My Books → Import and export → Export library. StoryGraph: Manage account → Export. " +
            "Brings in shelves, ratings, reviews and dates read.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton({ pick(ImportKind.GOODREADS_CSV) }, enabled = !busy) { Text("Import Goodreads / StoryGraph CSV") }

        if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text("  Importing and fetching covers…", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalsSection(vm: AppViewModel) {
    val a by vm.appearance.collectAsState()
    SectionCard("Reading goals") {
        Text("Books to finish this year: ${a.goalBooksPerYear}", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(6, 12, 24, 36, 52, 100).forEach { n ->
                FilterChip(a.goalBooksPerYear == n, { vm.setAppearance(a.copy(goalBooksPerYear = n)) }, { Text("$n") })
            }
        }
        Text("Minutes a day: ${a.goalMinutesPerDay}", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(10, 15, 20, 30, 45, 60).forEach { n ->
                FilterChip(a.goalMinutesPerDay == n, { vm.setAppearance(a.copy(goalMinutesPerDay = n)) }, { Text("$n") })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DataSection(vm: AppViewModel) {
    val busy by vm.importing.collectAsState()
    val covers by vm.coverProgress.collectAsState()
    var format by remember { mutableStateOf(FileFormat.EXCEL) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) vm.export(format, uri)
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importLibrary(format, uri)
    }
    SectionCard("Import and export") {
        Text("Choose a format", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FileFormat.entries.forEach { f ->
                FilterChip(format == f, { format = f }, { Text(f.label) }, Modifier.testTag("format-${f.name}"))
            }
        }
        Text(
            when (format) {
                FileFormat.EXCEL -> "A spreadsheet with your library and every reading session. Edit it in Excel or Google Sheets and import it back."
                FileFormat.CSV -> "Your library as plain rows. Same columns as Goodreads where possible."
                FileFormat.JSON -> "A full backup: library, reading sessions, quotes and notes."
                FileFormat.DATABASE -> "The app's own database file. A full backup you can restore on another phone."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ exporter.launch("readshelf-${java.time.LocalDate.now()}.${format.ext}") }, Modifier.testTag("export")) { Text("Export") }
            OutlinedButton({ importer.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Import") }
        }
        Text("Importing only adds or updates; it never deletes anything.", style = MaterialTheme.typography.labelSmall)
        OutlinedButton({ vm.fixCovers() }, enabled = covers == null) { Text("Find missing covers") }
        covers?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiSection(vm: AppViewModel) {
    val saved by vm.ai.collectAsState()
    var a by remember { mutableStateOf(saved) }
    LaunchedEffect(saved) { a = saved }
    val progress by vm.aiProgress.collectAsState()
    SectionCard("AI summaries (Claude or ChatGPT)") {
        Text("Writes a summary and key learnings for each book. Apps can't sign in with a claude.ai or ChatGPT " +
            "subscription, so this uses an API key, billed by Anthropic or OpenAI per use.", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            app.readshelf.data.ai.AiProvider.entries.forEach { p ->
                FilterChip(a.provider == p, { a = a.copy(provider = p) }, { Text(p.label) }, Modifier.testTag("ai-${p.name}"))
            }
        }
        if (a.provider == app.readshelf.data.ai.AiProvider.CLAUDE) {
            Text("Get a key at console.anthropic.com → API keys.", style = MaterialTheme.typography.labelSmall)
            OutlinedTextField(a.anthropicKey, { a = a.copy(anthropicKey = it) }, Modifier.fillMaxWidth().testTag("ai-key"),
                label = { Text("Anthropic API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                app.readshelf.data.ai.CLAUDE_MODELS.forEach { (id, label) ->
                    FilterChip(a.claudeModel == id, { a = a.copy(claudeModel = id) }, { Text(label) })
                }
            }
        } else {
            Text("Get a key at platform.openai.com → API keys.", style = MaterialTheme.typography.labelSmall)
            OutlinedTextField(a.openaiKey, { a = a.copy(openaiKey = it) }, Modifier.fillMaxWidth().testTag("ai-key"),
                label = { Text("OpenAI API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            OutlinedTextField(a.openaiModel, { a = a.copy(openaiModel = it) }, Modifier.fillMaxWidth(),
                label = { Text("Model") }, singleLine = true)
        }
        Button({ vm.saveAi(a) }, Modifier.testTag("ai-save")) { Text("Save") }
        if (progress != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("  " + progress!!, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton({ vm.stopSummaries() }) { Text("Stop") }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ vm.summariseAll(true) }, enabled = saved.aiConfigured) { Text("Summarise books without one") }
                OutlinedButton({ vm.summariseAll(false) }, enabled = saved.aiConfigured) { Text("Redo all") }
            }
            Text("Keep the app open while it runs. You can also summarise one book from its page.", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun NotionSection(vm: AppViewModel) {
    val saved by vm.ai.collectAsState()
    var a by remember { mutableStateOf(saved) }
    LaunchedEffect(saved) { a = saved }
    val progress by vm.notionProgress.collectAsState()
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    SectionCard("Notion") {
        Text("Keeps a ReadShelf page in your Notion with a Books database: every book, its AI summary, key learnings, quotes and progress.",
            style = MaterialTheme.typography.bodySmall)
        Text("1. notion.so/profile/integrations → New integration → copy the Internal Integration Secret.\n" +
            "2. Open the Notion page where ReadShelf should live (or the ReadShelf page itself) → ••• → Connections → add your integration.\n" +
            "3. Copy that page's link below.", style = MaterialTheme.typography.labelSmall)
        OutlinedTextField(a.notionToken, { a = a.copy(notionToken = it) }, Modifier.fillMaxWidth(),
            label = { Text("Notion integration secret") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        OutlinedTextField(a.notionParentUrl, { a = a.copy(notionParentUrl = it) }, Modifier.fillMaxWidth(),
            label = { Text("Notion page link") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ vm.saveAi(a) }) { Text("Save") }
            OutlinedButton({ vm.saveAi(a); vm.syncNotion() }, enabled = progress == null && a.notionToken.isNotBlank()) { Text("Sync now") }
        }
        progress?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (saved.notionRootUrl.isNotBlank()) TextButton({ runCatching { uri.openUri(saved.notionRootUrl) } }) { Text("Open ReadShelf in Notion") }
        if (saved.lastNotionResult.isNotBlank()) Text("Last sync: ${saved.lastNotionResult}", style = MaterialTheme.typography.labelSmall)
        if (saved.notionDbId.isNotBlank()) TextButton({ vm.syncNotion(all = true) }, enabled = progress == null) { Text("Re-send everything") }
    }
}
