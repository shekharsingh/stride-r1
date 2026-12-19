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
import app.readshelf.ui.Cover
import app.readshelf.ui.HBars
import app.readshelf.ui.Heatmap
import app.readshelf.ui.Ring
import app.readshelf.ui.SectionCard
import app.readshelf.ui.icon
import app.readshelf.ui.AreaChart
import app.readshelf.ui.ColorBars
import app.readshelf.ui.ColorCard
import app.readshelf.ui.ColorHBars
import app.readshelf.ui.DonutWithLegend
import app.readshelf.ui.FactChip
import app.readshelf.ui.GradientTile
import app.readshelf.ui.SplitBar
import app.readshelf.domain.Insights as LibInsights
import app.readshelf.domain.LibraryInsights
import app.readshelf.ui.theme.LocalPalette
import androidx.compose.runtime.remember
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.WbSunny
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
    val sessions by vm.sessions.collectAsState()
    val lib = remember(items, sessions) { LibInsights.compute(items, sessions) }
    val pal = LocalPalette.current
    LaunchedEffect(o.genreMinutes.firstOrNull()?.first, o.genreCounts.firstOrNull()?.first) { vm.loadDiscover() }

    val reading = items.filter { it.status == ReadStatus.READING }
        .sortedByDescending { stats[it.id]?.lastReadAt ?: 0 }

    LazyColumn(
        Modifier.fillMaxSize().testTag("dashboard"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { Hero(o, lib, add) }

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
                    GradientTile(Icons.AutoMirrored.Filled.LibraryBooks, "${o.totalItems}", "In your library", 0, Modifier.weight(1f),
                        sub = "+${lib.addedThisMonth} this month")
                    GradientTile(Icons.Default.TaskAlt, "${o.finished}", "Finished", 1, Modifier.weight(1f),
                        sub = "${o.finishedThisYear} this year")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GradientTile(Icons.Default.Schedule, "%.1f h".format(o.totalHours), "Total reading", 2, Modifier.weight(1f),
                        sub = "${o.sessionsLast30} sessions in 30 days")
                    GradientTile(Icons.Default.Speed, o.avgPagesPerHour?.let { "%.0f".format(it) } ?: "–", "Pages per hour", 3, Modifier.weight(1f),
                        sub = "Avg session ${o.avgSessionMinutes.toInt()} min")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GradientTile(Icons.Default.AutoStories, "%,d".format(lib.totalPages), "Pages on your shelf", 4, Modifier.weight(1f),
                        sub = lib.avgPages?.let { "Avg $it per book" })
                    GradientTile(Icons.Default.Flag, "${lib.unreadBooks}", "Still to read", 5, Modifier.weight(1f),
                        sub = "%,d pages".format(lib.unreadPages))
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                ColorCard("Goals", Icons.Default.EmojiEvents, 1) {
                    val year = java.time.LocalDate.now().year
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Ring(o.minutesToday.toFloat() / appearance.goalMinutesPerDay.coerceAtLeast(1),
                                "${o.minutesToday}", "of ${appearance.goalMinutesPerDay} min", color = pal[0])
                            Text("Today", style = MaterialTheme.typography.labelMedium)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Ring((o.minutesThisWeek.toFloat() / (appearance.goalMinutesPerDay * 7).coerceAtLeast(1)),
                                "${o.minutesThisWeek}", "of ${appearance.goalMinutesPerDay * 7} min", color = pal[2])
                            Text("This week", style = MaterialTheme.typography.labelMedium)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Ring(o.finishedThisYear.toFloat() / appearance.goalBooksPerYear.coerceAtLeast(1),
                                "${o.finishedThisYear}", "of ${appearance.goalBooksPerYear} books", color = pal[4])
                            Text("$year", style = MaterialTheme.typography.labelMedium)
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
                ColorCard("Last 30 days", Icons.Default.Insights, 0,
                    subtitle = "${o.dailyMinutes.sumOf { it.second }} min · ${o.dailyMinutes.count { it.second > 0 }} reading days") {
                    AreaChart(o.dailyMinutes.map { it.second })
                    Row { Text("30 days ago", style = MaterialTheme.typography.labelSmall); Spacer(Modifier.weight(1f)); Text("Today", style = MaterialTheme.typography.labelSmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FactChip("${o.minutesThisWeek}m", "this week", 0, Modifier.weight(1f))
                        FactChip("${o.minutesLastWeek}m", "last week", 1, Modifier.weight(1f))
                        FactChip("%.0f".format(o.pagesThisWeek), "pages this week", 2, Modifier.weight(1f))
                    }
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                ColorCard("Reading calendar", Icons.Default.CalendarMonth, 2, subtitle = "Last 26 weeks") {
                    Heatmap(o.heatmap)
                    Text("${o.heatmap.count { it.second > 0 }} reading days · current streak ${o.currentStreakDays} · longest ${o.longestStreakDays} days",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                ColorCard("When you read", Icons.Default.WbSunny, 3) {
                    Text("By weekday", style = MaterialTheme.typography.labelLarge)
                    ColorBars(DayOfWeek.entries.map { o.minutesByWeekday[it] ?: 0 },
                        DayOfWeek.entries.map { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }, Modifier.fillMaxWidth().height(80.dp))
                    Text("By time of day", style = MaterialTheme.typography.labelLarge)
                    val h = o.minutesByHour
                    fun sum(r: IntRange) = r.sumOf { h.getOrElse(it % 24) { 0 }.toLong() }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FactChip("${sum(5..11)}m", "Morning", 0, Modifier.weight(1f))
                        FactChip("${sum(12..16)}m", "Afternoon", 1, Modifier.weight(1f))
                        FactChip("${sum(17..20)}m", "Evening", 2, Modifier.weight(1f))
                        FactChip("${sum(21..28)}m", "Night", 3, Modifier.weight(1f))
                    }
                    Habit(o)
                }
            }
        }

        if (lib.statusCounts.isNotEmpty()) item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                ColorCard("Library at a glance", Icons.Default.PieChart, 4) {
                    DonutWithLegend(lib.statusCounts, "${o.totalItems}", "items")
                    SplitBar(listOf("Books" to lib.books, "Magazines" to lib.magazines, "Games" to lib.games).filter { it.second > 0 }, 0)
                    SplitBar(listOf("Physical" to lib.physical, "Digital" to lib.digital), 2)
                    SplitBar(listOf("Owned" to lib.owned, "Borrowed" to lib.borrowed), 4)
                }
            }
        }

        if (lib.genres.isNotEmpty() || o.genreMinutes.isNotEmpty()) item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                ColorCard("Genres", Icons.Default.Category, 5, subtitle = "What's on your shelf") {
                    if (lib.genres.isNotEmpty()) DonutWithLegend(lib.genres, "${lib.genres.size}", "top genres")
                    if (o.genreMinutes.isNotEmpty()) {
                        Text("Time spent by genre", style = MaterialTheme.typography.labelLarge)
                        ColorHBars(o.genreMinutes.take(5), " min")
                    }
                }
            }
        }

        if (lib.authors.isNotEmpty()) item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                ColorCard("Favourite authors", Icons.Default.Person, 0, subtitle = "Most books on your shelf") {
                    ColorHBars(lib.authors, " books")
                    if (o.topAuthors.isNotEmpty()) Text("Most read: " + o.topAuthors.take(3).joinToString { it.first },
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (lib.lengths.any { it.second > 0 }) item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                ColorCard("Book lengths", Icons.Default.Straighten, 1, subtitle = "Pages per book") {
                    ColorBars(lib.lengths.map { it.second }, lib.lengths.map { it.first }, showValues = true)
                }
            }
        }

        if (lib.decades.size > 1) item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                ColorCard("Publication years", Icons.Default.History, 2, subtitle = "Books per decade") {
                    ColorBars(lib.decades.map { it.second }, lib.decades.map { it.first }, showValues = true)
                }
            }
        }

        if (o.totalItems > 0) item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                ColorCard("Fun facts", Icons.Default.Lightbulb, 3) { FunFacts(lib, o) }
            }
        }

        if (lib.totalSessions > 0) item {
            Box(Modifier.padding(horizontal = 16.dp)) {
                ColorCard("Personal records", Icons.Default.EmojiEvents, 4) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FactChip("${lib.longestSessionMin}m", "longest session", 0, Modifier.weight(1f))
                        FactChip("${lib.bestDayMinutes}m", "best day", 1, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FactChip("${o.longestStreakDays}d", "longest streak", 2, Modifier.weight(1f))
                        FactChip("${lib.totalSessions}", "sessions logged", 3, Modifier.weight(1f))
                    }
                }
            }
        }

        if (lib.recentlyAdded.isNotEmpty()) {
            item { Header("Recently added", Icons.Default.NewReleases) }
            item {
                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(lib.recentlyAdded, key = { "new-" + it.id }) { item ->
                        Column(Modifier.width(88.dp).clickable { open(item.id) }) {
                            Cover(item, 88.dp)
                            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                        }
                    }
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
                ColorCard("${java.time.LocalDate.now().year} so far", Icons.Default.BarChart, 5) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        YearStat("${o.finishedThisYear}", "books", Modifier.weight(1f))
                        YearStat("%,.0f".format(o.pagesThisYear), "pages", Modifier.weight(1f))
                        YearStat("${o.minutesThisYear / 60}h", "reading", Modifier.weight(1f))
                        YearStat(o.avgRating?.let { "%.1f★".format(it) } ?: "–", "avg rating", Modifier.weight(1f))
                    }
                    if (o.pagesPerMonth.any { it.second > 0 }) {
                        Text("Pages per month", style = MaterialTheme.typography.labelLarge)
                        ColorBars(o.pagesPerMonth.map { it.second }, null, Modifier.fillMaxWidth().height(80.dp))
                        Row { o.pagesPerMonth.forEach { Text(java.time.Month.of(it.first.takeLast(2).toInt()).getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                            Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun Hero(o: OverallStats, lib: LibraryInsights, add: () -> Unit) {
    val p = LocalPalette.current
    val greeting = when (LocalTime.now().hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
    val delta = o.minutesThisWeek - o.minutesLastWeek
    val white = Color.White
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
            .background(Brush.linearGradient(p.gradient.ifEmpty { listOf(p[0], p[1]) }))
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f))))
            .padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 22.dp),
    ) {
        // Decorative circles
        Canvas(Modifier.matchParentSize()) {
            drawCircle(white.copy(alpha = 0.10f), size.minDimension * 0.42f, Offset(size.width * 0.95f, size.height * 0.1f))
            drawCircle(white.copy(alpha = 0.07f), size.minDimension * 0.25f, Offset(size.width * 0.78f, size.height * 0.62f))
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(greeting, color = white.copy(alpha = 0.9f), style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${o.minutesToday}", color = white, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
                Text(" min read today", color = white, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroPill(Icons.Default.LocalFireDepartment, "${o.currentStreakDays}-day streak")
                HeroPill(if (delta >= 0) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                    "${o.minutesThisWeek} min this week")
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(white.copy(alpha = 0.16f)).padding(vertical = 10.dp)) {
                HeroStat("${o.totalItems}", "items", Modifier.weight(1f))
                HeroStat(compact(lib.totalPages), "pages", Modifier.weight(1f))
                HeroStat("%.0f".format(o.totalHours), "hours", Modifier.weight(1f))
                HeroStat("${o.reading}", "reading", Modifier.weight(1f))
            }
            Text(
                when {
                    o.totalItems == 0 -> "Add your first book to start tracking."
                    o.minutesLastWeek == 0L && o.minutesThisWeek == 0L -> "Start a session here or on your R1."
                    delta >= 0 -> "Up ${delta} min on last week. Best streak: ${o.longestStreakDays} days."
                    else -> "${-delta} min behind last week. Best streak: ${o.longestStreakDays} days."
                },
                color = white.copy(alpha = 0.92f), style = MaterialTheme.typography.bodySmall,
            )
            FilledTonalButton(add, Modifier.testTag("hero-add")) {
                Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Add a book, magazine or game")
            }
        }
    }
}

private fun compact(n: Long): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0)
    n >= 10_000 -> "%.0fk".format(n / 1000.0)
    n >= 1_000 -> "%.1fk".format(n / 1000.0)
    else -> "$n"
}

@Composable
private fun HeroStat(value: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun FunFacts(lib: LibraryInsights, o: OverallStats) {
    val facts = buildList {
        if (lib.totalPages > 0) add("%.1f m".format(lib.stackCm / 100) to "Your books stacked up would stand this tall")
        lib.longest?.let { add("${it.pageCount} pages" to "Longest: ${it.title}") }
        lib.shortest?.let { add("${it.pageCount} pages" to "Shortest: ${it.title}") }
        lib.oldest?.let { add("${it.second}" to "Oldest: ${it.first.title}") }
        lib.newest?.let { add("${it.second}" to "Newest: ${it.first.title}") }
        if (lib.unreadPages > 0) {
            val pph = o.avgPagesPerHour ?: 30.0
            val hours = lib.unreadPages / pph
            val mins = o.avgSessionMinutes.takeIf { it > 0 } ?: 20.0
            add("%,.0f h".format(hours) to "To read everything left at %.0f pages/hour, about %,.0f days at %.0f min a day".format(pph, hours * 60 / mins, mins))
        }
        lib.publishers.firstOrNull()?.let { add(it.first to "Your most common publisher (${it.second} books)") }
        if (lib.withSeries > 0) add("${lib.withSeries}" to "Items that are part of a series")
        if (lib.lentOut > 0) add("${lib.lentOut}" to "Lent out right now")
        if (lib.missingCovers > 0) add("${lib.missingCovers}" to "Without a cover. Settings > Find missing covers can fix many.")
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        facts.chunked(2).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEachIndexed { c, (v, l) -> FactChip(v, l, r * 2 + c, Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun HeroPill(icon: ImageVector, text: String) {
    Row(Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.2f))
        .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(16.dp), tint = Color.White)
        Spacer(Modifier.width(4.dp))
        Text(text, color = Color.White, style = MaterialTheme.typography.labelMedium)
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
