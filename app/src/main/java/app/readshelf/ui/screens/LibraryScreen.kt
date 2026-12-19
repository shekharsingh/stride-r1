package app.readshelf.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.readshelf.data.db.ItemFormat
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.LibraryItem
import app.readshelf.data.db.Ownership
import app.readshelf.data.db.ReadStatus
import app.readshelf.domain.ItemStats
import app.readshelf.ui.AppViewModel
import app.readshelf.ui.Cover
import app.readshelf.ui.LibraryFilter
import app.readshelf.ui.SortBy
import app.readshelf.ui.label
import app.readshelf.ui.theme.LibraryView

@Composable
fun LibraryScreen(vm: AppViewModel, open: (String) -> Unit, add: () -> Unit) {
    val f by vm.filter.collectAsState()
    val list by vm.filtered.collectAsState()
    val stats by vm.itemStats.collectAsState()
    val genres by vm.allGenres.collectAsState()
    val authors by vm.allAuthors.collectAsState()
    val tags by vm.allTags.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    fun scanAndAdd() {
        val opts = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_EAN_13,
                com.google.mlkit.vision.barcode.common.Barcode.FORMAT_UPC_A, com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE)
            .enableAutoZoom().build()
        com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(context, opts).startScan()
            .addOnSuccessListener { code ->
                val isbn = app.readshelf.data.remote.Isbn.extract(code.rawValue.orEmpty())
                if (isbn == null) vm.message.value = "That barcode isn't a book ISBN"
                else { vm.message.value = "Looking up $isbn…"; vm.addByIsbn(isbn) { id -> if (id != null) open(id) } }
            }
            .addOnFailureListener { vm.message.value = "Scanner unavailable: ${it.message}" }
    }
    val appearance by vm.appearance.collectAsState()
    val view = appearance.libraryView

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(f.query, { vm.filter.value = f.copy(query = it) }, Modifier.fillMaxWidth().testTag("search"),
                    leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(28.dp),
                    placeholder = { Text("Title, author, genre, ISBN") }, singleLine = true)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ItemKind.entries) { k ->
                        FilterChip(k in f.kinds, { vm.filter.value = f.copy(kinds = if (k in f.kinds) f.kinds - k else f.kinds + k) },
                            label = { Text(k.label() + "s") })
                    }
                    items(ItemFormat.entries) { x ->
                        FilterChip(f.format == x, { vm.filter.value = f.copy(format = if (f.format == x) null else x) }, label = { Text(x.label()) })
                    }
                    items(Ownership.entries) { x ->
                        FilterChip(f.ownership == x, { vm.filter.value = f.copy(ownership = if (f.ownership == x) null else x) }, label = { Text(x.label()) })
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { Picker("Status", f.status?.label(), ReadStatus.entries.map { it.label() }) { i -> vm.filter.value = f.copy(status = i?.let { ReadStatus.entries[it] }) } }
                    item { Picker("Genre", f.genre, genres) { i -> vm.filter.value = f.copy(genre = i?.let { genres[it] }) } }
                    item { Picker("Author", f.author, authors) { i -> vm.filter.value = f.copy(author = i?.let { authors[it] }) } }
                    if (tags.isNotEmpty()) item { Picker("Tag", f.tag, tags) { i -> vm.filter.value = f.copy(tag = i?.let { tags[it] }) } }
                    item { FilterChip(f.lentOnly, { vm.filter.value = f.copy(lentOnly = !f.lentOnly) }, label = { Text("Lent out") }) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Picker("Sort", f.sort.label, SortBy.entries.map { it.label }, allowClear = false, tag = "sort") { i ->
                        vm.filter.value = f.copy(sort = SortBy.entries[i ?: 0])
                    }
                    if (f != LibraryFilter(sort = f.sort)) TextButton({ vm.filter.value = LibraryFilter(sort = f.sort) }) { Text("Clear") }
                    Spacer(Modifier.weight(1f))
                    Text("${list.size}", style = MaterialTheme.typography.labelMedium)
                    LibraryView.entries.forEach { v ->
                        val icon = when (v) { LibraryView.LIST -> Icons.AutoMirrored.Filled.ViewList; LibraryView.GRID -> Icons.Default.GridView; LibraryView.CARDS -> Icons.Default.ViewCarousel }
                        IconButton({ vm.setAppearance(appearance.copy(libraryView = v)) }, Modifier.testTag("view-${v.name.lowercase()}")) {
                            Icon(icon, v.label, tint = if (v == view) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (list.isEmpty()) EmptyLibrary(add)
            else when (view) {
                LibraryView.LIST -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                    items(list, key = { it.id }) { item -> ListRow(item, stats[item.id]) { open(item.id) }; HorizontalDivider() }
                }
                LibraryView.GRID -> LazyVerticalGrid(GridCells.Adaptive(108.dp), Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 88.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(list, key = { it.id }) { item -> GridTile(item, stats[item.id]) { open(item.id) } }
                }
                LibraryView.CARDS -> CardsPager(list, stats, open)
            }
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            androidx.compose.material3.SmallFloatingActionButton(onClick = ::scanAndAdd, modifier = Modifier.testTag("scan")) {
                Icon(Icons.Default.QrCodeScanner, "Scan a barcode")
            }
            ExtendedFloatingActionButton(onClick = add, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add") },
                modifier = Modifier.testTag("add"))
        }
    }
}

@Composable
private fun EmptyLibrary(add: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Nothing here yet", style = MaterialTheme.typography.titleMedium)
        Text("Add a book, magazine or game by its title, or scan its barcode.", textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(add) { Text("Add your first item") }
    }
}

private fun subtitle(item: LibraryItem) =
    listOf(item.kind.label(), item.format.label(), item.ownership.label()).joinToString(" · ")

@Composable
private fun ListRow(item: LibraryItem, s: ItemStats?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Cover(item, 52.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            item.authors?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(subtitle(item) + " · " + item.status.label(), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            s?.progressPercent?.takeIf { item.status == ReadStatus.READING }?.let {
                LinearProgressIndicator(progress = { (it / 100).toFloat() }, Modifier.fillMaxWidth(0.6f).padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun GridTile(item: LibraryItem, s: ItemStats?, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box {
            Cover(item, 108.dp)
            if (item.ownership == Ownership.BORROWED) Text("Borrowed", Modifier.align(Alignment.TopStart).padding(4.dp)
                .background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                style = MaterialTheme.typography.labelSmall)
        }
        s?.progressPercent?.takeIf { item.status == ReadStatus.READING }?.let {
            LinearProgressIndicator(progress = { (it / 100).toFloat() }, Modifier.width(108.dp).padding(top = 4.dp))
        }
        Text(item.title, Modifier.width(108.dp).padding(top = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelLarge)
        item.authorList.firstOrNull()?.let { Text(it, Modifier.width(108.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** One item at a time, swipe left and right. */
@Composable
private fun CardsPager(list: List<LibraryItem>, stats: Map<String, ItemStats>, open: (String) -> Unit) {
    val pager = rememberPagerState { list.size }
    Column(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 40.dp), pageSpacing = 16.dp) { page ->
            val item = list[page]
            val s = stats[item.id]
            Card(Modifier.fillMaxSize().padding(vertical = 12.dp).clickable { open(item.id) },
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                elevation = CardDefaults.cardElevation(6.dp)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Cover(item, 120.dp)
                    Text(item.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    item.authors?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1) }
                    Text(subtitle(item), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    s?.progressPercent?.let {
                        LinearProgressIndicator(progress = { (it / 100).toFloat() }, Modifier.fillMaxWidth().height(6.dp))
                        Text("%.0f%% · %s".format(it, item.status.label()), style = MaterialTheme.typography.labelSmall)
                    } ?: Text(item.status.label(), style = MaterialTheme.typography.labelSmall)
                    s?.let {
                        val bits = buildList {
                            if (it.sessions > 0) add("${it.sessions} sessions")
                            if (it.totalMinutes > 0) add("${it.totalMinutes / 60}h ${it.totalMinutes % 60}m")
                            it.predictedFinish?.let { d -> add("done in ${it.predictedDaysLeft}d") }
                        }
                        if (bits.isNotEmpty()) Text(bits.joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        Text("${pager.currentPage + 1} / ${list.size}", Modifier.align(Alignment.CenterHorizontally).padding(bottom = 80.dp),
            style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun Picker(label: String, value: String?, options: List<String>, allowClear: Boolean = true, tag: String? = null, onPick: (Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(onClick = { open = true }, label = { Text(if (value == null) label else "$label: $value", maxLines = 1) },
            modifier = if (tag != null) Modifier.testTag(tag) else Modifier)
        DropdownMenu(open, { open = false }) {
            if (allowClear && value != null) DropdownMenuItem(text = { Text("Any") }, onClick = { onPick(null); open = false })
            options.forEachIndexed { i, o -> DropdownMenuItem(text = { Text(o) }, onClick = { onPick(i); open = false }) }
        }
    }
}
