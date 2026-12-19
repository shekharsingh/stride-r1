package app.readshelf.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.readshelf.ui.theme.LocalPalette

/** A card with an accent icon in the theme's palette colour [colorIndex]. */
@Composable
fun ColorCard(title: String, icon: ImageVector? = null, colorIndex: Int = 0, subtitle: String? = null,
              modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = LocalPalette.current[colorIndex]
    androidx.compose.material3.Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Box(Modifier.fillMaxWidth().height(4.dp).background(Brush.horizontalGradient(listOf(c, LocalPalette.current[colorIndex + 1]))))
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Box(Modifier.size(32.dp).clip(CircleShape).background(c.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                        Icon(icon, null, Modifier.size(18.dp), tint = c)
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            content()
        }
    }
}

/** Colourful tile with a gradient background, a big number and a label. */
@Composable
fun GradientTile(icon: ImageVector, value: String, label: String, colorIndex: Int, modifier: Modifier = Modifier, sub: String? = null) {
    val p = LocalPalette.current
    val a = p[colorIndex]; val b = p[colorIndex + 1]
    Box(modifier.clip(RoundedCornerShape(20.dp))
        .background(Brush.linearGradient(listOf(a, androidx.compose.ui.graphics.lerp(a, b, 0.65f))))
        .padding(14.dp)) {
        Column {
            Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(18.dp), tint = Color.White)
            }
            Spacer(Modifier.height(8.dp))
            Text(value, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(label, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.labelMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Smooth area chart with a gradient line and fill. */
@Composable
fun AreaChart(values: List<Long>, modifier: Modifier = Modifier.fillMaxWidth().height(130.dp)) {
    val p = LocalPalette.current
    val grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val maxV = values.max().coerceAtLeast(1L).toFloat()
        val dx = size.width / (values.size - 1)
        val pts = values.mapIndexed { i, v -> Offset(i * dx, size.height - 6f - (size.height - 12f) * (v / maxV)) }
        for (k in 1..3) drawLine(grid, Offset(0f, size.height * k / 4), Offset(size.width, size.height * k / 4), 1f)
        val line = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                val a = pts[i - 1]; val b = pts[i]; val mx = (a.x + b.x) / 2
                cubicTo(mx, a.y, mx, b.y, b.x, b.y)
            }
        }
        val fill = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(fill, Brush.verticalGradient(listOf(p[0].copy(alpha = 0.45f), p[1].copy(alpha = 0.05f))))
        drawPath(line, Brush.horizontalGradient(p.gradient.ifEmpty { listOf(p[0], p[1]) }), style = Stroke(5f, cap = StrokeCap.Round))
        val last = pts.last()
        drawCircle(p[0], 9f, last); drawCircle(Color.White, 4f, last)
    }
}

/** Vertical bars, each in its own palette colour, with optional labels under them. */
@Composable
fun ColorBars(values: List<Long>, labels: List<String>? = null, modifier: Modifier = Modifier.fillMaxWidth().height(110.dp),
              showValues: Boolean = false, singleColor: Boolean = false) {
    val p = LocalPalette.current
    val track = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    Column {
        if (showValues) Row(Modifier.fillMaxWidth()) {
            values.forEach { Text(if (it > 0) "$it" else "", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center, maxLines = 1) }
        }
        Canvas(modifier) {
            if (values.isEmpty()) return@Canvas
            val maxV = values.max().coerceAtLeast(1L).toFloat()
            val slot = size.width / values.size
            val barW = slot * 0.62f
            values.forEachIndexed { i, v ->
                val x = i * slot + (slot - barW) / 2
                drawRoundRect(track, Offset(x, 0f), Size(barW, size.height), CornerRadius(barW / 3))
                val h = size.height * (v / maxV)
                val c = if (singleColor) p[0] else p[i]
                val c2 = if (singleColor) p[1] else p[i + 1]
                if (v > 0) drawRoundRect(Brush.verticalGradient(listOf(c2, c), startY = size.height - h, endY = size.height),
                    Offset(x, size.height - h), Size(barW, h), CornerRadius(barW / 3))
            }
        }
        if (labels != null) Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            labels.forEach { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Clip, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** Horizontal bars with labels and values, one palette colour per row. */
@Composable
fun ColorHBars(rows: List<Pair<String, Long>>, unit: String = "") {
    val p = LocalPalette.current
    val maxV = rows.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    val track = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEachIndexed { i, (label, v) ->
            Column {
                Row {
                    Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    Text("$v$unit", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = p[i])
                }
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(track)) {
                    Box(Modifier.fillMaxWidth(v.toFloat() / maxV).height(8.dp).clip(RoundedCornerShape(4.dp))
                        .background(Brush.horizontalGradient(listOf(p[i], p[i + 1]))))
                }
            }
        }
    }
}

/** Donut in palette colours with a legend showing counts and percentages. */
@Composable
fun DonutWithLegend(rows: List<Pair<String, Long>>, center: String, centerSub: String, unit: String = "") {
    val p = LocalPalette.current
    val total = rows.sumOf { it.second }.coerceAtLeast(1)
    val track = MaterialTheme.colorScheme.surfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(124.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(124.dp)) {
                val stroke = size.minDimension * 0.17f
                val d = size.minDimension - stroke
                val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
                drawArc(track, 0f, 360f, false, tl, Size(d, d), style = Stroke(stroke))
                var start = -90f
                rows.forEachIndexed { i, (_, v) ->
                    val sweep = 360f * v / total
                    if (sweep > 0) drawArc(p[i], start, (sweep - 2f).coerceAtLeast(0.8f), false, tl, Size(d, d), style = Stroke(stroke))
                    start += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(center, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(centerSub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            rows.forEachIndexed { i, (label, v) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(p[i]))
                    Spacer(Modifier.width(6.dp))
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$v$unit · ${(v * 100 / total)}%", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** One bar split into coloured parts, e.g. physical vs digital. */
@Composable
fun SplitBar(parts: List<Pair<String, Int>>, offset: Int = 0) {
    val p = LocalPalette.current
    val total = parts.sumOf { it.second }
    if (total == 0) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
            parts.forEachIndexed { i, (_, v) -> if (v > 0) Box(Modifier.weight(v.toFloat()).height(14.dp).background(p[i + offset])) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            parts.forEachIndexed { i, (l, v) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(p[i + offset]))
                    Text(" $l $v", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/** A small fact: coloured value over a label. */
@Composable
fun FactChip(value: String, label: String, colorIndex: Int, modifier: Modifier = Modifier) {
    val c = LocalPalette.current[colorIndex]
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(c.copy(alpha = 0.14f)).padding(10.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = c, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
    }
}
