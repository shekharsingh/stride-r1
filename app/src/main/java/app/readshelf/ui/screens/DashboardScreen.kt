package app.readshelf.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.ReadStatus
import app.readshelf.domain.OverallStats
import app.readshelf.ui.AppViewModel
import app.readshelf.ui.BarChart
import app.readshelf.ui.Cover
import app.readshelf.ui.HBars
import app.readshelf.ui.Heatmap
import app.readshelf.ui.Ring
import app.readshelf.ui.SectionCard
import app.readshelf.ui.icon
import app.readshelf.ui.label
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun DashboardScreen(vm: AppViewModel, open: (String) -> Unit, add: () -> Unit = {}) {
    val o by vm.overall.collectAsState()
    val items by vm.items.collectAsState()
    val stats by vm.itemStats.collectAsState()
    val recs by vm.recommendations.collectAsState()
    val discover by vm.discover.collectAsState()
    val update by vm.update.collectAsState()
    val appearance by vm.appearance.collectAsState()
    LaunchedEffect(o.genreMinutes.firstOrNull()?.first, o.genreCounts.firstOrNull()?.first) { vm.loadDiscover() }

    val reading = items.filter { it.status == ReadStatus.READING }
        .sortedByDescending { stats[it.id]?.lastReadAt ?: 0 }

    LazyColumn(
        Modifier.fillMaxSize().testTag("dashboard"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { Hero(o, add) }

        update?.let { u ->
            item {
                Card(Modifier.padding(horizontal = 16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Update ${u.versionName} is ready", Modifier.weight(1f))
                        Button(onClick = { vm.installUpdate() }) { Text("Update") }
                    }
                }
            }
        }

        if (reading.isNotEmpty()) {
            item { Header("Continue reading") }
            item {
                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(reading, key = { it.id }) { item ->
                        val s = stats[item.id]
                        Column(Modifier.width(128.dp).clickable { open(item.id) }) {
                            Box {
                                Cover(item, 128.dp)
                                val pct = ((s?.progressPercent ?: 0.0) / 100).toFloat()
                                Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(40.dp)
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(progress = { pct }, Modifier.size(34.dp), strokeWidth = 3.dp,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant)
                                    Text("${(pct * 100).toInt()}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                                if (s?.openSession != null) Text("● reading", Modifier.align(Alignment.TopStart).padding(6.dp)
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp),
                                    color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall)
                            }
                            Text(item.title, Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall)
                            Text(
                                s?.predictedFinish?.let { "Done by ${it.format(DateTimeFormatter.ofPattern("d MMM"))}" }
                                    ?: s?.daysSinceLast?.let { if (it == 0L) "Read today" else "${it}d ago" } ?: "Not started",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile(Icons.Default.Schedule, "%.1f h".format(o.totalHours), "Total reading", Modifier.weight(1f))
                    Tile(Icons.Default.Speed, o.avgPagesPerHour?.let { "%.0f".format(it) } ?: "–", "Pages / hour", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile(Icons.AutoMirrored.Filled.MenuBook, "${o.sessionsLast7}", "Sessions this week", Modifier.weight(1f))
                    Tile(Icons.Default.TaskAlt, "${o.finished}", "Finished", Modifier.weight(1f))
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                SectionCard("Goals") {
                    val year = java.time.LocalDate.now().year
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Ring(o.minutesToday.toFloat() / appearance.goalMinutesPerDay.coerceAtLeast(1),
                                "${o.minutesToday}", "of ${appearance.goalMinutesPerDay} min")
                            Text("Today", style = MaterialTheme.typography.labelMedium)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Ring(o.finishedThisYear.toFloat() / appearance.goalBooksPerYear.coerceAtLeast(1),
                                "${o.finishedThisYear}", "of ${appearance.goalBooksPerYear} books")
                            Text("$year challenge", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    val dayOfYear = java.time.LocalDate.now().dayOfYear
                    val expected = appearance.goalBooksPerYear * dayOfYear / 365.0
                    Text(
                        when {
                            o.finishedThisYear >= appearance.goalBooksPerYear -> "Challenge complete. Brilliant!"
                            o.finishedThisYear >= expected -> "On track: %.1f books ahead of schedule.".format(o.finishedThisYear - expected)
                            else -> "%.1f books behind schedule. Change goals in Settings.".format(expected - o.finishedThisYear)
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                SectionCard("Reading calendar (26 weeks)") {
                    Heatmap(o.heatmap)
                    Text("${o.heatmap.count { it.second > 0 }} reading days · longest streak ${o.longestStreakDays} days",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                SectionCard("Last 30 days") {
                    BarChart(o.dailyMinutes.map { it.second })
                    Row { Text("30 days ago", style = MaterialTheme.typography.labelSmall); Spacer(Modifier.weight(1f)); Text("Today", style = MaterialTheme.typography.labelSmall) }
                    Habit(o)
                }
            }
        }

        if (o.genreMinutes.isNotEmpty() || o.genreCounts.isNotEmpty()) item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                SectionCard("What you read") {
                    val rows = o.genreMinutes.ifEmpty { o.genreCounts.map { it.first to it.second.toLong() } }.take(5)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Donut(rows.map { it.second.toFloat() }, Modifier.size(110.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val colors = donutColors()
                            rows.forEachIndexed { i, (g, v) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(10.dp).clip(CircleShape).background(colors[i % colors.size]))
                                    Spacer(Modifier.width(6.dp))
                                    Text(g, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false))
                                    Text("  $v${if (o.genreMinutes.isNotEmpty()) "m" else ""}", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if (o.topAuthors.isNotEmpty()) Text("Top authors: " + o.topAuthors.joinToString { it.first },
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (recs.isNotEmpty()) {
            item { Header("Read next from your shelf") }
            items(recs, key = { "rec-" + it.item.id }) { r ->
                Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clickable { open(r.item.id) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(r.item, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(r.reason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        if (discover.isNotEmpty()) {
            item { Header("Discover", Icons.Default.AutoAwesome) }
            item {
                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(discover) { c ->
                        Column(Modifier.width(96.dp).clickable { vm.quickAdd(c.title, ItemKind.BOOK) { id -> open(id) } }) {
                            Cover(c.coverUrl, ItemKind.BOOK, 96.dp)
                            Text(c.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            item { Text("Tap a cover to add it to your want-to-read list.", Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }

        item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                SectionCard("${java.time.LocalDate.now().year} so far") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        YearStat("${o.finishedThisYear}", "books", Modifier.weight(1f))
                        YearStat("%,.0f".format(o.pagesThisYear), "pages", Modifier.weight(1f))
                        YearStat("${o.minutesThisYear / 60}h", "reading", Modifier.weight(1f))
                        YearStat(o.avgRating?.let { "%.1f★".format(it) } ?: "–", "avg rating", Modifier.weight(1f))
                    }
                    if (o.pagesPerMonth.any { it.second > 0 }) {
                        Text("Pages per month", style = MaterialTheme.typography.labelLarge)
                        BarChart(o.pagesPerMonth.map { it.second }, Modifier.fillMaxWidth().height(80.dp))
                        Row { o.pagesPerMonth.forEach { Text(java.time.Month.of(it.first.takeLast(2).toInt()).getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                            Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
                    }
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                SectionCard("Your library") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ItemKind.entries.forEach { k ->
                            Row(Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.secondaryContainer)
                                .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(k.icon(), null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("${o.byKind[k] ?: 0} ${k.label().lowercase()}s", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    Text("${o.physical} physical · ${o.digital} digital · ${o.owned} owned · ${o.borrowed} borrowed",
                        style = MaterialTheme.typography.bodySmall)
                    Text("${o.reading} reading · ${o.wantToRead} want to read · ${o.neverTouched} never touched",
                        style = MaterialTheme.typography.bodySmall)
                    if (o.finishedPerMonth.isNotEmpty()) {
                        Text("Finished per month", style = MaterialTheme.typography.labelLarge)
                        HBars(o.finishedPerMonth.map { it.first to it.second.toLong() }, "")
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun Hero(o: OverallStats, add: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val greeting = when (LocalTime.now().hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
    val delta = o.minutesThisWeek - o.minutesLastWeek
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
            .background(Brush.linearGradient(listOf(cs.primary, lerp(cs.primary, cs.tertiary, 0.6f))))
            .padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 22.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(greeting, color = cs.onPrimary.copy(alpha = 0.85f), style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${o.minutesToday}", color = cs.onPrimary, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
                Text(" min read today", color = cs.onPrimary, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroPill(Icons.Default.LocalFireDepartment, "${o.currentStreakDays}-day streak")
                HeroPill(if (delta >= 0) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                    "${o.minutesThisWeek} min this week")
            }
            Text(
                when {
                    o.totalItems == 0 -> "Add your first book to start tracking."
                    o.minutesLastWeek == 0L && o.minutesThisWeek == 0L -> "Start a session here or on your R1."
                    delta >= 0 -> "Up ${delta} min on last week. Best streak: ${o.longestStreakDays} days."
                    else -> "${-delta} min behind last week. Best streak: ${o.longestStreakDays} days."
                },
                color = cs.onPrimary.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall,
            )
            FilledTonalButton(add, Modifier.testTag("hero-add")) {
                Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Add a book, magazine or game")
            }
        }
    }
}

@Composable
private fun HeroPill(icon: ImageVector, text: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.clip(RoundedCornerShape(20.dp)).background(cs.onPrimary.copy(alpha = 0.18f))
        .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(16.dp), tint = cs.onPrimary)
        Spacer(Modifier.width(4.dp))
        Text(text, color = cs.onPrimary, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Header(text: String, icon: ImageVector? = null) {
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(6.dp)) }
        Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Tile(icon: ImageVector, value: String, label: String, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Habit(o: OverallStats) {
    val best = o.minutesByWeekday.maxByOrNull { it.value }
    val bestHour = o.minutesByHour.withIndex().maxByOrNull { it.value }
    if (best == null || best.value <= 0 || bestHour == null) return
    Text("Weekday rhythm", style = MaterialTheme.typography.labelLarge)
    BarChart(DayOfWeek.entries.map { o.minutesByWeekday[it] ?: 0 }, Modifier.fillMaxWidth().height(60.dp))
    Row { DayOfWeek.entries.forEach { Text(it.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f),
        style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
    Text("You read most on ${best.key.getDisplayName(TextStyle.FULL, Locale.getDefault())}s, usually around ${bestHour.index}:00. " +
        "Average session ${o.avgSessionMinutes.toInt()} min.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun donutColors(): List<Color> {
    val cs = MaterialTheme.colorScheme
    return listOf(cs.primary, cs.tertiary, cs.secondary, lerp(cs.primary, cs.surface, 0.5f), lerp(cs.tertiary, cs.surface, 0.5f))
}

@Composable
private fun Donut(values: List<Float>, modifier: Modifier) {
    val colors = donutColors()
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        val total = values.sum().coerceAtLeast(0.0001f)
        val stroke = size.minDimension * 0.18f
        val d = size.minDimension - stroke
        val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
        drawArc(track, 0f, 360f, false, tl, Size(d, d), style = Stroke(stroke))
        var start = -90f
        values.forEachIndexed { i, v ->
            val sweep = 360f * v / total
            drawArc(colors[i % colors.size], start, (sweep - 2f).coerceAtLeast(0.5f), false, tl, Size(d, d),
                style = Stroke(stroke, cap = StrokeCap.Butt))
            start += sweep
        }
    }
}

@Composable
private fun YearStat(value: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
