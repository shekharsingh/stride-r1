package app.readshelf.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.readshelf.data.db.ItemKind
import app.readshelf.data.db.LibraryItem
import coil.compose.SubcomposeAsyncImage

fun ItemKind.icon() = when (this) {
    ItemKind.BOOK -> Icons.AutoMirrored.Filled.MenuBook
    ItemKind.MAGAZINE -> Icons.Default.Newspaper
    ItemKind.GAME -> Icons.Default.SportsEsports
}

fun Enum<*>.label() = name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

@Composable
fun Cover(item: LibraryItem, width: Dp = 64.dp) = Cover(item.coverUrl, item.kind, width)

@Composable
fun Cover(url: String?, kind: ItemKind, width: Dp = 64.dp) {
    val mod = Modifier.width(width).height(width * 1.5f).clip(RoundedCornerShape(6.dp))
    val placeholder = @Composable {
        Box(mod.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(kind.icon(), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (url == null) placeholder() else SubcomposeAsyncImage(
        model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = mod,
        loading = { placeholder() }, error = { placeholder() },
    )
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, sub: String? = null) {
    Card(modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** Vertical bars, one per value. */
@Composable
fun BarChart(values: List<Long>, modifier: Modifier = Modifier.fillMaxWidth().height(120.dp)) {
    val color = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        if (values.isEmpty()) return@Canvas
        val maxV = (values.maxOrNull() ?: 0L).coerceAtLeast(1L).toFloat()
        val slot = size.width / values.size
        val barW = slot * 0.7f
        values.forEachIndexed { i, v ->
            val x = i * slot + (slot - barW) / 2
            drawRoundRect(track, Offset(x, 0f), Size(barW, size.height), CornerRadius(3f, 3f))
            val h = size.height * (v / maxV)
            if (v > 0) drawRoundRect(color, Offset(x, size.height - h), Size(barW, h), CornerRadius(3f, 3f))
        }
    }
}

/** Labelled horizontal bars, e.g. minutes per genre. */
@Composable
fun HBars(rows: List<Pair<String, Long>>, unit: String) {
    val maxV = rows.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    rows.forEach { (label, v) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.width(110.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { v.toFloat() / maxV }, modifier = Modifier.weight(1f).height(8.dp))
            Text(" $v $unit", Modifier.width(72.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun Dot(modifier: Modifier = Modifier) =
    Box(modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.tertiary))
