package com.fishingapp.android.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.fishingapp.android.data.StationCard
import com.fishingapp.domain.*
import java.time.Instant
import kotlin.math.cos
import kotlin.math.floor

// Approximate town centers for orientation only. Gauge positions come from the source agencies.
private data class Town(val label: String, val lon: Double, val lat: Double)
private val towns = listOf(
    Town("Denver", -104.99, 39.74), Town("Durango", -107.88, 37.28),
    Town("Grand Junction", -108.55, 39.06), Town("Pueblo", -104.61, 38.25),
    Town("Steamboat Springs", -106.83, 40.48), Town("Sterling", -103.21, 40.63),
    Town("Gunnison", -106.93, 38.55), Town("Lamar", -102.62, 38.09),
    Town("Cheyenne", -104.82, 41.14), Town("Casper", -106.31, 42.85),
    Town("Jackson", -110.76, 43.48), Town("Cody", -109.06, 44.53),
    Town("Rock Springs", -109.22, 41.59), Town("Lander", -108.73, 42.83),
    Town("Gillette", -105.5, 44.29), Town("Laramie", -105.59, 41.31),
)

private data class Marker(val center: Offset, val cards: List<StationCard>)

@Composable
internal fun StationOverview(
    cards: List<StationCard>,
    region: LaunchState,
    metric: Measurement?,
    units: UnitSystem,
    now: Instant,
    onPreview: (StationCard) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val wy = region == LaunchState.WYOMING
    val west = if (wy) -111.05 else -109.05
    val south = if (wy) 41.0 else 37.0
    val ratio = cos(Math.toRadians(south + 2)).toFloat()
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var scale by rememberSaveable { mutableFloatStateOf(1f) }
    var dx by rememberSaveable { mutableFloatStateOf(0f) }
    var dy by rememberSaveable { mutableFloatStateOf(0f) }
    var group by remember { mutableStateOf<List<String>>(emptyList()) }
    val center = Offset(viewport.width / 2f, viewport.height / 2f)
    val base = minOf(viewport.width / (7 * ratio + 0.9f), viewport.height / 5.1f)
    val factor = base * scale
    fun project(lon: Double, lat: Double) = center + Offset(
        ((lon - west - 3.5) * ratio).toFloat() - dx,
        (south + 2 - lat).toFloat() - dy,
    ) * factor

    // Keep pan in geographic units, so rotation and density changes preserve the center.
    fun transform(focus: Offset, pan: Offset, zoom: Float) {
        if (base <= 0) return
        val target = (scale * zoom).coerceIn(1f, 48f)
        val delta = (focus - center) * ((1f / scale - 1f / target) / base) - pan / (base * target)
        dx = (dx + delta.x).coerceIn(-3.6f * ratio, 3.6f * ratio)
        dy = (dy + delta.y).coerceIn(-2.1f, 2.1f)
        scale = target
        if (scale == 1f) { dx = 0f; dy = 0f }
    }

    val markers = remember(cards, viewport, scale, dx, dy, density) {
        val grid = density * 38f
        cards.map { card ->
            val station = card.snapshot.station
            card to project(station.longitude, station.latitude)
        }.groupBy { (_, point) ->
            floor(point.x / grid) to floor(point.y / grid)
        }.values.map { bucket ->
            val anchor = bucket.fold(Offset.Zero) { sum, entry -> sum + entry.second } / bucket.size.toFloat()
            Marker(anchor, bucket.map { it.first })
        }
    }
    val label = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER } }
    val paintColors = colors
    Box(Modifier.fillMaxSize().background(colors.surfaceVariant)) {
        Canvas(
            Modifier.fillMaxSize().onSizeChanged { viewport = it }
                .semantics { contentDescription = "${region.displayName} station map. Explore lists the same stations." }
                .pointerInput(viewport) {
                    if (viewport != IntSize.Zero) detectTransformGestures { focus, pan, zoom, _ ->
                        transform(focus, pan, zoom)
                    }
                }
                .pointerInput(markers) {
                    detectTapGestures(
                        onDoubleTap = { transform(it, Offset.Zero, 2f) },
                        onTap = { touch ->
                            val hit = markers.minByOrNull { (it.center - touch).getDistance() }
                            if (hit != null && (hit.center - touch).getDistance() <= 24.dp.toPx()) {
                                if (hit.cards.size == 1) onPreview(hit.cards.first())
                                else group = hit.cards.map { it.snapshot.station.id }
                            }
                        },
                    )
                },
        ) {
            val origin = project(west, south + 4)
            val bounds = Size(7 * factor * ratio, 4 * factor)
            drawRect(paintColors.surface, origin, bounds)
            drawRect(paintColors.outline, origin, bounds, style = Stroke(1.dp.toPx()))
            for (i in 1..6) drawLine(paintColors.outlineVariant,
                project(west + i, south), project(west + i, south + 4))
            for (i in 1..3) drawLine(paintColors.outlineVariant,
                project(west, south + i), project(west + 7, south + i))
            label.textSize = 11.dp.toPx()
            label.color = paintColors.onSurfaceVariant.toArgb()
            label.isFakeBoldText = false
            towns.filter { it.lat in south..(south + 4) }.forEach { town ->
                val p = project(town.lon, town.lat)
                drawCircle(paintColors.onSurfaceVariant, 2.dp.toPx(), p)
                drawContext.canvas.nativeCanvas.drawText(town.label, p.x, p.y - 5.dp.toPx(), label)
            }
            label.isFakeBoldText = true
            markers.forEach { marker ->
                val p = marker.center
                if (p.x !in -50f..(size.width + 50) || p.y !in -50f..(size.height + 50)) return@forEach
                val count = marker.cards.size
                val radius = (if (count > 1) 15 else 8).dp.toPx()
                val saved = marker.cards.any { it.isFavorite }
                drawCircle(if (saved) Sun else paintColors.surface, radius + 2.5.dp.toPx(), p)
                drawCircle(RiverBlue, radius, p)
                if (count > 1) {
                    label.color = android.graphics.Color.WHITE
                    drawContext.canvas.nativeCanvas.drawText(count.toString(), p.x, p.y + 4.dp.toPx(), label)
                } else {
                    drawCircle(androidx.compose.ui.graphics.Color.White, 2.5.dp.toPx(), p)
                    if (scale >= 4f) {
                        val sample = marker.cards.single().snapshot.observations
                            .filter { it.measurement == (metric ?: Measurement.DISCHARGE) }
                            .maxByOrNull { it.observedAt }
                        val value = sample?.reading(units)
                        if (sample != null && value != null && classifyFreshness(sample, now) == Freshness.FRESH) {
                            label.color = paintColors.primary.toArgb()
                            drawContext.canvas.nativeCanvas.drawText(
                                "${value.value.compact()} ${value.unit}", p.x, p.y - 13.dp.toPx(), label,
                            )
                        }
                    }
                }
            }
        }
        Surface(Modifier.align(Alignment.TopEnd).padding(10.dp), RoundedCornerShape(16.dp), shadowElevation = 3.dp) {
            Column {
                IconButton(onClick = { transform(center, Offset.Zero, 2f) }, enabled = scale < 48f) {
                    Icon(Icons.Outlined.Add, "Zoom in")
                }
                IconButton(onClick = { transform(center, Offset.Zero, 0.5f) }, enabled = scale > 1f) {
                    Icon(Icons.Outlined.Remove, "Zoom out")
                }
                IconButton(onClick = { transform(center, Offset.Zero, 0f) }) {
                    Icon(Icons.Outlined.CenterFocusStrong, "Fit state")
                }
            }
        }
        Text(
            "USGS / DWR · Tap a marker or group · Gold ring = saved\nApproximate state outline · ${scale.toInt()}×",
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                .background(colors.surface.copy(alpha = 0.94f), RoundedCornerShape(8.dp)).padding(8.dp),
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
        )
    }
    if (group.isNotEmpty()) {
        val options = cards.filter { it.snapshot.station.id in group }
        AlertDialog(
            onDismissRequest = { group = emptyList() },
            title = { Text("Stations in this area") },
            text = {
                LazyColumn {
                    items(options, key = { it.snapshot.station.id }) { card ->
                        TextButton(
                            onClick = { group = emptyList(); onPreview(card) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("${card.snapshot.station.name}\n${card.snapshot.station.id}", Modifier.weight(1f))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { group = emptyList() }) { Text("Close") } },
        )
    }
}
