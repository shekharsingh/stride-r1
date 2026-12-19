package app.readshelf.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.ReadStatus
import app.readshelf.ui.AppViewModel
import app.readshelf.ui.BarChart
import app.readshelf.ui.Cover
import app.readshelf.ui.HBars
import app.readshelf.ui.SectionCard
import app.readshelf.ui.StatTile
import app.readshelf.ui.label
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun DashboardScreen(vm: AppViewModel, open: (String) -> Unit) {
    val o by vm.overall.collectAsState()
    val items by vm.items.collectAsState()
    val stats by vm.itemStats.collectAsState()
    val recs by vm.recommendations.collectAsState()
    val discover by vm.discover.collectAsState()
    val update by vm.update.collectAsState()
    LaunchedEffect(o.genreMinutes.firstOrNull()?.first, o.genreCounts.firstOrNull()?.first) { vm.loadDiscover() }

    val reading = items.filter { it.status == ReadStatus.READING }
        .sortedByDescending { stats[it.id]?.lastReadAt ?: 0 }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Your reading", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 16.dp)) }

        update?.let { u ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Update ${u.versionName} is ready", Modifier.weight(1f))
                        Button(onClick = { vm.installUpdate() }) { Text("Update") }
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Hours read", "%.1f".format(o.totalHours), Modifier.weight(1f))
                StatTile("Pages / hour", o.avgPagesPerHour?.let { "%.0f".format(it) } ?: "–", Modifier.weight(1f))
                StatTile("Streak", "${o.currentStreakDays}d", Modifier.weight(1f), sub = "best ${o.longestStreakDays}d")
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Sessions (7d)", "${o.sessionsLast7}", Modifier.weight(1f), sub = "${o.sessionsLast30} in 30d")
                StatTile("Avg session", "${o.avgSessionMinutes.toInt()}m", Modifier.weight(1f))
                StatTile("Finished", "${o.finished}", Modifier.weight(1f), sub = "${o.reading} in progress")
            }
        }

        if (reading.isNotEmpty()) item {
            SectionCard("Currently reading") {
                reading.forEach { item ->
                    val s = stats[item.id]
                    Row(Modifier.fillMaxWidth().clickable { open(item.id) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Cover(item, 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            LinearProgressIndicator(progress = { ((s?.progressPercent ?: 0.0) / 100).toFloat() },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                            val parts = buildList {
                                s?.progressPercent?.let { add("%.0f%%".format(it)) }
                                s?.predictedFinish?.let { add("done by ${it.format(DateTimeFormatter.ofPattern("d MMM"))} (${s.predictedDaysLeft}d)") }
                                if (s?.openSession != null) add("session open")
                                else s?.daysSinceLast?.let { add(if (it == 0L) "read today" else "${it}d ago") }
                            }
                            Text(parts.joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        item {
            SectionCard("Last 30 days (minutes per day)") {
                BarChart(o.dailyMinutes.map { it.second })
                val best = o.minutesByWeekday.maxByOrNull { it.value }
                val bestHour = o.minutesByHour.withIndex().maxByOrNull { it.value }
                if (best != null && best.value > 0 && bestHour != null) Text(
                    "You read most on ${best.key.getDisplayName(TextStyle.FULL, Locale.getDefault())}s, usually around ${bestHour.index}:00.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        if (o.genreMinutes.isNotEmpty() || o.genreCounts.isNotEmpty()) item {
            SectionCard("What you read") {
                if (o.genreMinutes.isNotEmpty()) {
                    Text("Time by genre", style = MaterialTheme.typography.labelLarge)
                    HBars(o.genreMinutes.take(6), "min")
                }
                if (o.genreCounts.isNotEmpty()) {
                    Text("Library by genre", style = MaterialTheme.typography.labelLarge)
                    HBars(o.genreCounts.take(6).map { it.first to it.second.toLong() }, "items")
                }
                if (o.topAuthors.isNotEmpty()) Text("Top authors: " + o.topAuthors.joinToString { it.first },
                    style = MaterialTheme.typography.bodySmall)
            }
        }

        item {
            SectionCard("Your library") {
                Text(ItemKind.entries.joinToString("  ·  ") { "${o.byKind[it] ?: 0} ${it.label().lowercase()}s" })
                Text("${o.physical} physical · ${o.digital} digital · ${o.owned} owned · ${o.borrowed} borrowed",
                    style = MaterialTheme.typography.bodySmall)
                if (o.finishedPerMonth.isNotEmpty()) {
                    Text("Finished per month", style = MaterialTheme.typography.labelLarge)
                    HBars(o.finishedPerMonth.map { it.first to it.second.toLong() }, "")
                }
            }
        }

        if (recs.isNotEmpty()) item {
            SectionCard("Read next from your shelf") {
                recs.forEach { r ->
                    Row(Modifier.fillMaxWidth().clickable { open(r.item.id) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Cover(r.item, 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column { Text(r.item.title, style = MaterialTheme.typography.titleSmall); Text(r.reason, style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
        }

        if (discover.isNotEmpty()) item {
            SectionCard("Discover (based on your top genre)") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(discover) { c ->
                        Column(Modifier.width(90.dp).clickable {
                            vm.quickAdd(c.title, ItemKind.BOOK) { id -> open(id) }
                        }) {
                            Cover(c.coverUrl, ItemKind.BOOK, 90.dp)
                            Text(c.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Text("Tap one to add it to your want-to-read list.", style = MaterialTheme.typography.labelSmall)
            }
        }
        item { Spacer(Modifier.padding(8.dp)) }
    }
}
