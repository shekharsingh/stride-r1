package app.readshelf.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.readshelf.data.db.ItemFormat
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.Ownership
import app.readshelf.data.db.ReadStatus
import app.readshelf.ui.AppViewModel
import app.readshelf.ui.Cover
import app.readshelf.ui.SortBy
import app.readshelf.ui.label

@Composable
fun LibraryScreen(vm: AppViewModel, open: (String) -> Unit, add: () -> Unit) {
    val f by vm.filter.collectAsState()
    val list by vm.filtered.collectAsState()
    val stats by vm.itemStats.collectAsState()
    val genres by vm.allGenres.collectAsState()
    val authors by vm.allAuthors.collectAsState()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(f.query, { vm.filter.value = f.copy(query = it) }, Modifier.fillMaxWidth(),
                        leadingIcon = { Icon(Icons.Default.Search, null) },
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
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Picker("Status", f.status?.label(), ReadStatus.entries.map { it.label() }) { i ->
                            vm.filter.value = f.copy(status = i?.let { ReadStatus.entries[it] })
                        }
                        Picker("Genre", f.genre, genres) { i -> vm.filter.value = f.copy(genre = i?.let { genres[it] }) }
                        Picker("Author", f.author, authors) { i -> vm.filter.value = f.copy(author = i?.let { authors[it] }) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${list.size} items", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                        Picker("Sort", f.sort.label(), SortBy.entries.map { it.label() }, allowClear = false) { i ->
                            vm.filter.value = f.copy(sort = SortBy.entries[i ?: 0])
                        }
                        if (f != app.readshelf.ui.LibraryFilter(sort = f.sort)) TextButton({ vm.filter.value = app.readshelf.ui.LibraryFilter() }) { Text("Clear") }
                    }
                }
            }
            items(list, key = { it.id }) { item ->
                val s = stats[item.id]
                Row(Modifier.fillMaxWidth().clickable { open(item.id) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Cover(item, 48.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        item.authors?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        Text(
                            listOfNotNull(item.kind.label(), item.format.label(), item.ownership.label(), item.status.label(),
                                s?.progressPercent?.takeIf { item.status == ReadStatus.READING }?.let { "%.0f%%".format(it) })
                                .joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider()
            }
            item { Spacer(Modifier.padding(40.dp)) }
        }
        ExtendedFloatingActionButton(onClick = add, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp))
    }
}

@Composable
fun Picker(label: String, value: String?, options: List<String>, allowClear: Boolean = true, onPick: (Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(onClick = { open = true }, label = { Text(if (value == null) label else "$label: $value", maxLines = 1) })
        DropdownMenu(open, { open = false }) {
            if (allowClear && value != null) DropdownMenuItem(text = { Text("Any") }, onClick = { onPick(null); open = false })
            options.forEachIndexed { i, o -> DropdownMenuItem(text = { Text(o) }, onClick = { onPick(i); open = false }) }
        }
    }
}
